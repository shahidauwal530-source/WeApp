const crypto = require('crypto');
const express = require('express');
const { User, ChatThread, ChatMessage, serializeEntity } = require('../models');
const { requireAuth } = require('../middleware/auth');
const { chatMessageRateLimiter } = require('../middleware/rateLimiters');
const { cleanString, cleanInt, cleanBoolean, sanitizeHttpsMediaUrl, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const { canMessageUser } = require('../utils/privacy');
const { emitToChat, emitToUser, isUserOnline } = require('../realtime/socketServer');
const { notifyUsers } = require('../services/notificationService');
const {
  toDateOrNull,
  getMemberState,
  computeUnreadCountForThread,
  computeTotalUnreadForUser,
  upsertMemberState,
  unarchiveReceiversOnNewMessage,
  emitUnreadCountsToParticipants
} = require('../utils/chatUnread');

const router = express.Router();

const DELETED_FOR_EVERYONE_TEXT = 'An goge wannan sakon';

function serializeThread(doc, extras = {}) {
  return serializeEntity(doc, (base, raw) => {
    base.id = raw.chatId || base.id;
    const msgAt = toDateOrNull(raw.lastMessageAt)?.getTime() || toDateOrNull(raw.updatedAt)?.getTime() || toDateOrNull(raw.createdAt)?.getTime() || null;
    base.lastMessageAt = msgAt;
    base.unreadCount = typeof extras.unreadCount === 'number' ? extras.unreadCount : 0;
    base.isMuted = Boolean(extras.isMuted);
    base.isArchived = Boolean(extras.isArchived);
    if (typeof extras.peerIsOnline === 'boolean') base.peerIsOnline = extras.peerIsOnline;
    if (extras.peerLastSeenAt !== undefined) base.peerLastSeenAt = extras.peerLastSeenAt;
    if (extras.peerPhotoUrl !== undefined) base.peerPhotoUrl = extras.peerPhotoUrl;
    delete base.memberStates;
  });
}

function serializeMessage(doc) {
  return serializeEntity(doc, (base, raw) => {
    base.clientMessageId = raw.clientMessageId || '';
    if (raw.deletedForEveryone) {
      base.text = DELETED_FOR_EVERYONE_TEXT;
      base.mediaUrl = '';
      base.fileName = '';
      base.mimeType = '';
      base.messageType = 'text';
      base.audioDurationSec = 0;
      base.waveform = [];
    }
  });
}

function directChatKey(uidA, uidB) {
  return `dm_${[uidA, uidB].sort().join('__')}`;
}

router.get('/', requireAuth, async (req, res, next) => {
  try {
    const blocked = await getBlockedUserIdsFor(req.userId);
    const docs = await ChatThread.find({ participantIds: req.userId })
      .sort({ lastMessageAt: -1, updatedAt: -1 })
      .limit(100)
      .lean();

    const visibleDocs = docs.filter((t) => {
      if (t.isGroup) return true;
      const peer = (t.participantIds || []).find((p) => p !== req.userId);
      return !peer || !blocked.has(peer);
    });

    const peerIds = Array.from(
      new Set(
        visibleDocs
          .filter((t) => !t.isGroup)
          .map((t) => (t.participantIds || []).find((p) => p !== req.userId))
          .filter(Boolean)
      )
    );
    const peerUsers = peerIds.length
      ? await User.find({ userId: { $in: peerIds } })
          .select('userId lastSeenAt photoURL photoUrl')
          .lean()
      : [];
    const peerById = new Map(peerUsers.map((u) => [u.userId, u]));

    let totalUnreadCount = 0;
    const chats = [];
    for (const t of visibleDocs) {
      const mState = getMemberState(t, req.userId);
      const unreadCount = await computeUnreadCountForThread(t, req.userId);
      if (!mState.isArchived) {
        totalUnreadCount += unreadCount;
      }
      const peerId = t.isGroup ? '' : (t.participantIds || []).find((p) => p !== req.userId) || '';
      const peerDoc = peerId ? peerById.get(peerId) : null;
      chats.push(
        serializeThread(t, {
          unreadCount,
          isMuted: mState.isMuted,
          isArchived: mState.isArchived,
          peerIsOnline: peerId ? isUserOnline(peerId) : false,
          peerLastSeenAt: peerDoc ? toDateOrNull(peerDoc.lastSeenAt)?.getTime() || null : null,
          peerPhotoUrl: peerDoc ? peerDoc.photoURL || peerDoc.photoUrl || '' : ''
        })
      );
    }

    chats.sort((a, b) => (b.lastMessageAt || 0) - (a.lastMessageAt || 0));

    return res.json({ chats, totalUnreadCount });
  } catch (err) {
    return next(err);
  }
});

router.post('/start', requireAuth, async (req, res, next) => {
  try {
    const rawPeerId = cleanString(req.body.peerId, 80);
    if (!rawPeerId || rawPeerId === req.userId) {
      return res.status(400).json({ error: 'Valid peer user is required.' });
    }

    const peerUser = await User.findOne({
      $or: [{ userId: rawPeerId }, { firebaseUid: rawPeerId }],
      accountStatus: { $ne: 'deleted' }
    }).lean();
    if (!peerUser) {
      return res.status(404).json({ error: 'User not found.' });
    }
    const peerId = peerUser.userId;
    const peerName = cleanString(req.body.peerName, 60, peerUser.displayName || 'WeApp User');

    const msgCheck = await canMessageUser(req.userId, peerUser);
    if (!msgCheck.allowed) {
      return res.status(403).json({ error: msgCheck.reason || 'Cannot message this user.' });
    }

    const chatId = directChatKey(req.userId, peerId);
    let thread = await ChatThread.findOne({ chatId }).lean();
    if (!thread) {
      const created = await ChatThread.create({
        chatId,
        participantIds: [req.userId, peerId].sort(),
        creatorId: req.userId,
        creatorName: req.user.displayName,
        peerId,
        peerName,
        isGroup: false
      });
      thread = created.toObject();
    }

    return res.json({
      chatId: thread.chatId,
      chat: serializeThread(thread)
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/group', requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['groupName'], routeName: 'create_group_chat' })) {
      return;
    }
    const groupName = cleanString(req.body.groupName, 60);
    if (!groupName) return res.status(400).json({ error: 'Group name is required.' });

    const rawParticipants = Array.isArray(req.body.participantIds) ? req.body.participantIds : [];
    const blocked = await getBlockedUserIdsFor(req.userId);
    const cleaned = Array.from(
      new Set([
        req.userId,
        ...rawParticipants.map((id) => cleanString(id, 80)).filter((id) => id && !blocked.has(id))
      ])
    ).slice(0, 50);

    if (cleaned.length < 2) {
      return res.status(400).json({ error: 'Select at least one member for the group chat.' });
    }

    const now = new Date();
    const chatId = `grp_${crypto.randomUUID()}`;
    const created = await ChatThread.create({
      chatId,
      participantIds: cleaned,
      creatorId: req.userId,
      creatorName: req.user.displayName,
      peerId: chatId,
      peerName: groupName,
      isGroup: true,
      groupName,
      lastMessage: `${req.user.displayName} created "${groupName}"`,
      lastSenderId: req.userId,
      lastMessageAt: now,
      memberStates: cleaned.map((pid) => ({
        userId: pid,
        lastReadAt: pid === req.userId ? now : null,
        isMuted: false,
        isArchived: false,
        clearedAt: null
      }))
    });

    // System message: never counted in unreadCount
    await ChatMessage.create({
      chatId,
      participantIds: cleaned,
      senderId: req.userId,
      senderName: req.user.displayName,
      text: `${req.user.displayName} created "${groupName}"`,
      messageType: 'system'
    });

    emitToChat(chatId, cleaned, 'chat:thread_updated', { chatId });

    return res.status(201).json({
      chatId,
      chat: serializeThread(created.toObject(), { unreadCount: 0, isMuted: false, isArchived: false })
    });
  } catch (err) {
    return next(err);
  }
});

router.patch('/:chatId/read', requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId });
    if (!thread) return res.status(404).json({ error: 'Conversation not found or access denied.' });

    const now = new Date();
    await upsertMemberState(chatId, req.userId, { lastReadAt: now }).catch((err) => {
      console.warn('[CHAT_READ] Non-fatal upsertMemberState warning:', err?.message || err);
      return null;
    });

    const readResult = await ChatMessage.updateMany(
      {
        chatId,
        participantIds: req.userId,
        senderId: { $ne: req.userId },
        readAt: null
      },
      { $set: { readAt: now, deliveredAt: now } }
    );

    const totalUnreadCount = await computeTotalUnreadForUser(req.userId);
    const readTimestamp = now.getTime();

    // Clear badges on my other devices
    emitToUser(req.userId, 'conversation:read', {
      conversationId: chatId,
      chatId,
      userId: req.userId,
      unreadCount: 0,
      totalUnreadCount,
      lastReadAt: readTimestamp
    });

    // Turn ticks blue for other chat members
    const otherMembers = (thread.participantIds || []).filter((id) => id !== req.userId);
    if (otherMembers.length > 0 && ((readResult?.modifiedCount || 0) > 0 || !thread.isGroup)) {
      emitToUser(otherMembers, 'messages:read', {
        conversationId: chatId,
        chatId,
        readerId: req.userId,
        readAt: readTimestamp
      });
    }

    return res.json({
      ok: true,
      conversationId: chatId,
      chatId,
      unreadCount: 0,
      totalUnreadCount,
      lastReadAt: readTimestamp
    });
  } catch (err) {
    return next(err);
  }
});

router.patch('/:chatId/mute', requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const muted = cleanBoolean(req.body?.muted, false);
    const updated = await upsertMemberState(chatId, req.userId, { isMuted: muted });
    if (!updated) return res.status(404).json({ error: 'Conversation not found or access denied.' });
    return res.json({ ok: true, chatId, isMuted: muted });
  } catch (err) {
    return next(err);
  }
});

router.patch('/:chatId/archive', requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const archived = cleanBoolean(req.body?.archived, false);
    const updated = await upsertMemberState(chatId, req.userId, { isArchived: archived });
    if (!updated) return res.status(404).json({ error: 'Conversation not found or access denied.' });
    const totalUnreadCount = await computeTotalUnreadForUser(req.userId);
    const updatedObj = typeof updated.toObject === 'function' ? updated.toObject() : updated;
    emitToUser(req.userId, 'conversation:unread_updated', {
      conversationId: chatId,
      chatId,
      unreadCount: await computeUnreadCountForThread(updatedObj, req.userId),
      totalUnreadCount,
      isArchived: archived
    });
    return res.json({ ok: true, chatId, isArchived: archived, totalUnreadCount });
  } catch (err) {
    return next(err);
  }
});

router.post('/:chatId/clear', requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const now = new Date();
    const updated = await upsertMemberState(chatId, req.userId, { clearedAt: now, lastReadAt: now });
    if (!updated) return res.status(404).json({ error: 'Conversation not found or access denied.' });
    const totalUnreadCount = await computeTotalUnreadForUser(req.userId);
    emitToUser(req.userId, 'conversation:read', {
      conversationId: chatId,
      chatId,
      userId: req.userId,
      unreadCount: 0,
      totalUnreadCount,
      lastReadAt: now.getTime()
    });
    return res.json({ ok: true, chatId, unreadCount: 0, totalUnreadCount });
  } catch (err) {
    return next(err);
  }
});

router.get('/:chatId/messages', requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId }).lean();
    if (!thread) return res.status(404).json({ error: 'Chat thread not found or access denied.' });

    if (!thread.isGroup) {
      const peerId = (thread.participantIds || []).find((p) => p !== req.userId);
      if (peerId && (await areUsersBlocked(req.userId, peerId))) {
        return res.status(403).json({ error: 'Chat unavailable due to block settings.' });
      }
    }

    const now = new Date();
    const mState = getMemberState(thread, req.userId);

    const [, readUpdate] = await Promise.all([
      ChatMessage.updateMany(
        { chatId, participantIds: req.userId, senderId: { $ne: req.userId }, deliveredAt: null },
        { $set: { deliveredAt: now } }
      ),
      ChatMessage.updateMany(
        { chatId, participantIds: req.userId, senderId: { $ne: req.userId }, readAt: null },
        { $set: { readAt: now } }
      ),
      upsertMemberState(chatId, req.userId, { lastReadAt: now }).catch((err) => {
        console.warn('[CHAT_MESSAGES] Non-fatal mark-read warning:', err?.message || err);
        return null;
      })
    ]);

    const otherMembers = (thread.participantIds || []).filter((id) => id !== req.userId);
    if (otherMembers.length > 0 && (readUpdate?.modifiedCount || 0) > 0) {
      emitToUser(otherMembers, 'messages:read', {
        conversationId: chatId,
        chatId,
        readerId: req.userId,
        readAt: now.getTime()
      });
    }

    const msgQuery = {
      chatId,
      deletedFor: { $ne: req.userId }
    };
    if (mState.clearedAt) {
      msgQuery.createdAt = { $gt: mState.clearedAt };
    }

    const docs = await ChatMessage.find(msgQuery)
      .sort({ createdAt: 1 })
      .limit(250)
      .lean();

    const messages = docs.map(serializeMessage);
    return res.json({ messages });
  } catch (err) {
    return next(err);
  }
});

router.post('/:chatId/messages', requireAuth, chatMessageRateLimiter, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['text', 'replyToSenderName', 'replyToText'],
        routeName: 'send_chat_message'
      })
    ) {
      return;
    }

    const chatId = cleanString(req.params.chatId, 140);
    const allowedTypes = ['text', 'audio', 'image', 'video', 'document', 'location', 'contact'];
    const messageType = allowedTypes.includes(req.body.messageType)
      ? req.body.messageType
      : 'text';
    const requiresMediaUrl = ['audio', 'image', 'video', 'document'].includes(messageType);
    const mediaUrl = requiresMediaUrl
      ? sanitizeHttpsMediaUrl(req.body.mediaUrl, { allowDataImage: false, maxLen: 2000 })
      : sanitizeHttpsMediaUrl(req.body.mediaUrl || '', { allowDataImage: false, maxLen: 2000 }) || '';
    const rawText = cleanString(req.body.text, 1000);
    const fileName = cleanString(req.body.fileName, 140, '');
    const mimeType = cleanString(req.body.mimeType, 80, '');
    const audioDurationSec = cleanInt(req.body.audioDurationSec, 0, 600, 0);
    const waveform = Array.isArray(req.body.waveform)
      ? req.body.waveform.slice(0, 48).map((v) => cleanInt(v, 5, 100, 35))
      : [];

    if (requiresMediaUrl && !mediaUrl) {
      return res.status(400).json({ error: 'Valid HTTPS URL is required for media, audio, or document messages.' });
    }
    const text =
      rawText ||
      (messageType === 'audio'
        ? (audioDurationSec > 0 ? `Sent a voice message (${Math.floor(audioDurationSec / 60)}:${String(audioDurationSec % 60).padStart(2, '0')})` : 'Sent a voice message')
        : messageType === 'image'
          ? 'Sent a photo'
          : messageType === 'video'
                ? 'Sent a video'
                : messageType === 'document'
                  ? (fileName || 'Sent a document')
                  : messageType === 'location'
                    ? 'Shared a location'
                    : messageType === 'contact'
                      ? 'Shared a contact'
                      : '');
    if (!text) return res.status(400).json({ error: 'Message text cannot be empty.' });

    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId });
    if (!thread) return res.status(404).json({ error: 'Chat thread not found.' });

    if (!thread.isGroup) {
      const peerId = (thread.participantIds || []).find((p) => p !== req.userId);
      if (peerId) {
        const peerUser = await User.findOne({
          $or: [{ userId: peerId }, { firebaseUid: peerId }],
          accountStatus: { $ne: 'deleted' }
        }).lean();
        if (!peerUser) {
          return res.status(404).json({ error: 'Recipient account is no longer available.' });
        }
        const msgCheck = await canMessageUser(req.userId, peerUser);
        if (!msgCheck.allowed) {
          return res.status(403).json({ error: msgCheck.reason || 'Cannot send message to this user.' });
        }
      }
    }

    const clientMessageId = cleanString(req.body.clientMessageId, 120, '');
    if (clientMessageId) {
      const existingMsg = await ChatMessage.findOne({ senderId: req.userId, clientMessageId }).lean();
      if (existingMsg) {
        return res.status(200).json({ ok: true, message: serializeMessage(existingMsg), deduplicated: true });
      }
    }

    const now = new Date();
    const anyReceiverOnline = (thread.participantIds || []).some((pid) => pid !== req.userId && isUserOnline(pid));
    let created;
    try {
      created = await ChatMessage.create({
        chatId,
        participantIds: thread.participantIds,
        senderId: req.userId,
        senderName: req.user.displayName,
        text,
        messageType,
        mediaUrl,
        fileName,
        mimeType,
        audioDurationSec,
        waveform,
        replyToMessageId: cleanString(req.body.replyToMessageId, 64, ''),
        replyToSenderName: cleanString(req.body.replyToSenderName, 60, ''),
        replyToText: cleanString(req.body.replyToText, 300, ''),
        deliveredAt: anyReceiverOnline ? now : null,
        ...(clientMessageId ? { clientMessageId } : {})
      });
    } catch (dupErr) {
      if (dupErr && dupErr.code === 11000 && clientMessageId) {
        const existingMsg = await ChatMessage.findOne({ senderId: req.userId, clientMessageId }).lean();
        if (existingMsg) {
          return res.status(200).json({ ok: true, message: serializeMessage(existingMsg), deduplicated: true });
        }
      }
      throw dupErr;
    }

    const lastMessagePreview = text.slice(0, 140);
    await ChatThread.findOneAndUpdate(
      { chatId, participantIds: req.userId },
      {
        $set: {
          lastMessage: lastMessagePreview,
          lastSenderId: req.userId,
          lastMessageAt: now
        },
        $pull: { typingUserIds: req.userId }
      },
      { returnDocument: 'after' }
    );
    const receiverIdsForUnarchive = (thread.participantIds || []).filter((pid) => pid && pid !== req.userId);
    if (receiverIdsForUnarchive.length > 0) {
      await ChatThread.updateOne(
        { chatId, 'memberStates.userId': { $in: receiverIdsForUnarchive }, 'memberStates.isArchived': true },
        { $set: { 'memberStates.$[r].isArchived': false } },
        { arrayFilters: [{ 'r.userId': { $in: receiverIdsForUnarchive }, 'r.isArchived': true }] }
      ).catch(() => {});
    }
    // Keep sender's own lastReadAt up to date atomically so their own message never shows unread
    const updatedThreadDoc = await upsertMemberState(chatId, req.userId, { lastReadAt: now }).catch(() => null);
    const threadSnapshot = updatedThreadDoc
      ? (typeof updatedThreadDoc.toObject === 'function' ? updatedThreadDoc.toObject() : updatedThreadDoc)
      : {
          ...(typeof thread.toObject === 'function' ? thread.toObject() : thread),
          lastMessage: lastMessagePreview,
          lastSenderId: req.userId,
          lastMessageAt: now
        };

    const serializedMsg = serializeMessage(created.toObject());
    emitToChat(chatId, thread.participantIds, 'chat:message', serializedMsg);
    emitToChat(chatId, thread.participantIds, 'chat:thread_updated', {
      chatId,
      conversationId: chatId,
      lastMessage: lastMessagePreview,
      lastMessageAt: now.getTime(),
      lastSenderId: req.userId
    });
    // Emit accurate per-receiver unreadCount & totalUnreadCount
    await emitUnreadCountsToParticipants(threadSnapshot, { excludeUserId: req.userId });

    const recipientIds = (thread.participantIds || []).filter((pid) => pid && pid !== req.userId);
    if (recipientIds.length > 0) {
      const senderAvatar = req.user.photoUrl || req.user.photoURL || '';
      const messageTitle = thread.isGroup ? (thread.groupName || 'Group Chat') : req.user.displayName;
      const messageBody = thread.isGroup
        ? `${req.user.displayName}: ${text.slice(0, 120)}`
        : text.slice(0, 120);
      Promise.all(
        recipientIds.map(async (pid) => {
          const totalUnread = await computeTotalUnreadForUser(pid).catch(() => 0);
          const isChatMuted = Boolean(getMemberState(thread, pid).isMuted);
          return notifyUsers(
            [pid],
            {
              actorId: req.userId,
              actorName: req.user.displayName,
              avatarUrl: senderAvatar,
              notifType: 'chat_message',
              title: messageTitle,
              body: messageBody,
              targetId: chatId,
              badge: totalUnread,
              isChatMuted,
              skipIfViewingChat: true,
              persistNotification: !isChatMuted,
              chatMeta: {
                chatId,
                messageId: String(created._id),
                senderUid: req.userId,
                senderName: req.user.displayName,
                senderPhoto: senderAvatar,
                messageText: text,
                messageType,
                imageUrl: messageType === 'image' ? mediaUrl : '',
                voiceDuration: messageType === 'audio' ? audioDurationSec : 0,
                sentAt: now.getTime(),
                isGroup: Boolean(thread.isGroup),
                groupName: thread.groupName || ''
              }
            },
            req.userId
          );
        })
      ).catch(() => {});
    }

    return res.status(201).json({ ok: true, message: serializedMsg });
  } catch (err) {
    return next(err);
  }
});

router.post('/:chatId/messages/:messageId/star', requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const messageId = cleanString(req.params.messageId, 64);
    const msg = await ChatMessage.findOneAndUpdate(
      { _id: messageId, chatId, participantIds: req.userId },
      { $addToSet: { starredBy: req.userId } },
      { new: true }
    );
    if (!msg) return res.status(404).json({ error: 'Message not found.' });
    return res.json({ starred: true });
  } catch (err) {
    return next(err);
  }
});

router.delete('/:chatId/messages/:messageId/star', requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const messageId = cleanString(req.params.messageId, 64);
    const msg = await ChatMessage.findOneAndUpdate(
      { _id: messageId, chatId, participantIds: req.userId },
      { $pull: { starredBy: req.userId } },
      { new: true }
    );
    if (!msg) return res.status(404).json({ error: 'Message not found.' });
    return res.json({ starred: false });
  } catch (err) {
    return next(err);
  }
});

router.delete('/:chatId/messages/:messageId', requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const messageId = cleanString(req.params.messageId, 64);
    const scope = cleanString(req.query.mode || req.query.scope, 16, 'me');

    const msg = await ChatMessage.findOne({ _id: messageId, chatId, participantIds: req.userId });
    if (!msg) return res.status(404).json({ error: 'Message not found.' });

    if (scope === 'everyone') {
      if (msg.senderId !== req.userId) {
        return res.status(403).json({ error: 'Only the sender can delete a message for everyone.' });
      }
      msg.deletedForEveryone = true;
      msg.deletedAt = new Date();
      msg.text = DELETED_FOR_EVERYONE_TEXT;
      msg.mediaUrl = '';
      msg.fileName = '';
      msg.mimeType = '';
      msg.audioDurationSec = 0;
      msg.waveform = [];
      await msg.save();

      const deletedPayload = {
        chatId,
        messageId,
        mode: 'everyone',
        scope: 'everyone',
        text: DELETED_FOR_EVERYONE_TEXT,
        deletedAt: msg.deletedAt.getTime()
      };
      emitToChat(chatId, msg.participantIds, 'chat:message:deleted', deletedPayload);
      emitToChat(chatId, msg.participantIds, 'message:deleted', deletedPayload);
      const threadDoc = await ChatThread.findOne({ chatId }).lean();
      if (threadDoc) {
        await emitUnreadCountsToParticipants(threadDoc);
      }
    } else {
      await ChatMessage.updateOne({ _id: msg._id }, { $addToSet: { deletedFor: req.userId } });
      const threadDoc = await ChatThread.findOne({ chatId }).lean();
      if (threadDoc) {
        const [unreadCount, totalUnreadCount] = await Promise.all([
          computeUnreadCountForThread(threadDoc, req.userId),
          computeTotalUnreadForUser(req.userId)
        ]);
        emitToUser(req.userId, 'conversation:unread_updated', {
          conversationId: chatId,
          chatId,
          unreadCount,
          totalUnreadCount
        });
      }
    }
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/:chatId/typing', requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const typing = cleanBoolean(req.body?.typing, false);
    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId });
    if (!thread) return res.status(404).json({ error: 'Chat thread not found.' });

    await ChatThread.updateOne(
      { chatId },
      typing ? { $addToSet: { typingUserIds: req.userId } } : { $pull: { typingUserIds: req.userId } }
    );

    emitToChat(chatId, thread.participantIds, 'chat:typing', {
      chatId,
      userId: req.userId,
      typing,
      timestampMillis: Date.now()
    });

    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
