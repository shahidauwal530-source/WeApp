const express = require('express');
const { User, ChatThread, ChatMessage, ContentReport, serializeEntity } = require('../models');
const { requireAuth } = require('../middleware/auth');
const { cleanString, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { areUsersBlocked } = require('../utils/blocks');
const { canMessageUser } = require('../utils/privacy');
const { emitToChat, emitToUser, isUserOnline } = require('../realtime/socketServer');
const { notifyUsers } = require('../services/notificationService');
const {
  getMemberState,
  computeUnreadCountForThread,
  computeTotalUnreadForUser,
  unarchiveReceiversOnNewMessage,
  emitUnreadCountsToParticipants
} = require('../utils/chatUnread');

const router = express.Router();

const ALLOWED_MESSAGE_REACTIONS = new Set(['❤️', '😂', '😮', '😢', '👍', '🙏']);
const EDIT_WINDOW_MS = 15 * 60 * 1000;
const DELETED_FOR_EVERYONE_TEXT = 'An goge wannan sakon';

function serializeMessage(doc) {
  return serializeEntity(doc, (base, raw) => {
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

async function syncThreadLastMessageAfterChange(chatId, messageId, replacementText) {
  const latest = await ChatMessage.findOne({ chatId }).sort({ createdAt: -1 }).select('_id').lean();
  if (latest && String(latest._id) === String(messageId)) {
    await ChatThread.updateOne({ chatId }, { $set: { lastMessage: String(replacementText || '').slice(0, 140) } });
  }
}

router.patch('/:id', requireAuth, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['text'],
        routeName: 'edit_chat_message'
      })
    ) {
      return;
    }

    const messageId = cleanString(req.params.id, 64);
    const nextText = cleanString(req.body.text, 1000);
    if (!nextText) {
      return res.status(400).json({ error: 'Edited message text cannot be empty.' });
    }

    const msg = await ChatMessage.findOne({ _id: messageId, participantIds: req.userId });
    if (!msg) return res.status(404).json({ error: 'Message not found.' });
    if (msg.senderId !== req.userId) {
      return res.status(403).json({ error: 'Only the sender can edit this message.' });
    }
    if (msg.deletedForEveryone) {
      return res.status(400).json({ error: 'Deleted messages cannot be edited.' });
    }
    if (msg.messageType !== 'text') {
      return res.status(400).json({ error: 'Only text messages can be edited.' });
    }

    const ageMs = Date.now() - new Date(msg.createdAt || Date.now()).getTime();
    if (ageMs > EDIT_WINDOW_MS) {
      return res.status(400).json({ error: 'Messages can only be edited within 15 minutes of sending.' });
    }

    msg.text = nextText;
    msg.isEdited = true;
    msg.editedAt = new Date();
    await msg.save();

    await syncThreadLastMessageAfterChange(msg.chatId, msg._id, nextText);

    const payload = {
      chatId: msg.chatId,
      messageId: String(msg._id),
      text: msg.text,
      isEdited: true,
      editedAt: msg.editedAt.getTime()
    };
    emitToChat(msg.chatId, msg.participantIds, 'message:edited', payload);

    return res.json({ ok: true, message: serializeMessage(msg.toObject()) });
  } catch (err) {
    return next(err);
  }
});

router.delete('/:id', requireAuth, async (req, res, next) => {
  try {
    const messageId = cleanString(req.params.id, 64);
    const mode = cleanString(req.query.mode || req.query.scope || req.body?.mode || req.body?.scope, 16, 'me');

    const msg = await ChatMessage.findOne({ _id: messageId, participantIds: req.userId });
    if (!msg) return res.status(404).json({ error: 'Message not found.' });

    if (mode === 'everyone') {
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

      await syncThreadLastMessageAfterChange(msg.chatId, msg._id, DELETED_FOR_EVERYONE_TEXT);
      await ChatThread.updateOne(
        { chatId: msg.chatId, pinnedMessageId: String(msg._id) },
        { $set: { pinnedMessageId: '', pinnedMessageText: '', pinnedMessageSender: '' } }
      );

      const deletedPayload = {
        chatId: msg.chatId,
        messageId: String(msg._id),
        mode: 'everyone',
        scope: 'everyone',
        text: DELETED_FOR_EVERYONE_TEXT,
        deletedAt: msg.deletedAt.getTime()
      };
      emitToChat(msg.chatId, msg.participantIds, 'message:deleted', deletedPayload);
      emitToChat(msg.chatId, msg.participantIds, 'chat:message:deleted', deletedPayload);
      const threadDoc = await ChatThread.findOne({ chatId: msg.chatId }).lean();
      if (threadDoc) {
        await emitUnreadCountsToParticipants(threadDoc);
      }
    } else {
      await ChatMessage.updateOne({ _id: msg._id }, { $addToSet: { deletedFor: req.userId } });
      const threadDoc = await ChatThread.findOne({ chatId: msg.chatId }).lean();
      if (threadDoc) {
        const [unreadCount, totalUnreadCount] = await Promise.all([
          computeUnreadCountForThread(threadDoc, req.userId),
          computeTotalUnreadForUser(req.userId)
        ]);
        emitToUser(req.userId, 'conversation:unread_updated', {
          conversationId: msg.chatId,
          chatId: msg.chatId,
          unreadCount,
          totalUnreadCount
        });
      }
    }

    return res.json({ ok: true, mode, message: serializeMessage(msg.toObject()) });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/forward', requireAuth, async (req, res, next) => {
  try {
    const messageId = cleanString(req.params.id, 64);
    const sourceMsg = await ChatMessage.findOne({ _id: messageId, participantIds: req.userId }).lean();
    if (!sourceMsg) return res.status(404).json({ error: 'Message not found.' });
    if (sourceMsg.deletedForEveryone || (sourceMsg.deletedFor || []).includes(req.userId)) {
      return res.status(400).json({ error: 'Cannot forward a deleted message.' });
    }

    const rawChatIds = Array.isArray(req.body.targetChatIds) ? req.body.targetChatIds : [];
    const rawUserIds = Array.isArray(req.body.targetUserIds) ? req.body.targetUserIds : [];
    const targetChatIds = Array.from(new Set(rawChatIds.map((c) => cleanString(c, 140)).filter(Boolean))).slice(0, 20);
    const targetUserIds = Array.from(
      new Set(rawUserIds.map((u) => cleanString(u, 80)).filter((u) => u && u !== req.userId))
    ).slice(0, 20);

    if (targetChatIds.length === 0 && targetUserIds.length === 0) {
      return res.status(400).json({ error: 'Select at least one chat or user to forward to.' });
    }

    const targetThreads = new Map();

    for (const chatId of targetChatIds) {
      const thread = await ChatThread.findOne({ chatId, participantIds: req.userId });
      if (!thread) continue;
      if (!thread.isGroup) {
        const peerId = (thread.participantIds || []).find((p) => p !== req.userId);
        if (peerId) {
          const peerUser = await User.findOne({
            $or: [{ userId: peerId }, { firebaseUid: peerId }],
            accountStatus: { $ne: 'deleted' }
          }).lean();
          if (!peerUser) continue;
          const msgCheck = await canMessageUser(req.userId, peerUser);
          if (!msgCheck.allowed) continue;
        }
      }
      targetThreads.set(thread.chatId, thread);
    }

    for (const rawPeerId of targetUserIds) {
      const peerUser = await User.findOne({
        $or: [{ userId: rawPeerId }, { firebaseUid: rawPeerId }],
        accountStatus: { $ne: 'deleted' }
      }).lean();
      if (!peerUser) continue;
      const peerId = peerUser.userId;
      if (!peerId || peerId === req.userId) continue;
      const msgCheck = await canMessageUser(req.userId, peerUser);
      if (!msgCheck.allowed) continue;

      const chatId = directChatKey(req.userId, peerId);
      if (targetThreads.has(chatId)) continue;

      let thread = await ChatThread.findOne({ chatId });
      if (!thread) {
        thread = await ChatThread.create({
          chatId,
          participantIds: [req.userId, peerId].sort(),
          creatorId: req.userId,
          creatorName: req.user.displayName,
          peerId,
          peerName: peerUser?.displayName || 'WeApp User',
          isGroup: false
        });
      }
      targetThreads.set(chatId, thread);
    }

    if (targetThreads.size === 0) {
      return res.status(403).json({ error: 'No eligible recipients available to forward this message.' });
    }

    const forwardedMessages = [];
    for (const thread of targetThreads.values()) {
      const now = new Date();
      const anyReceiverOnline = (thread.participantIds || []).some((pid) => pid !== req.userId && isUserOnline(pid));
      const created = await ChatMessage.create({
        chatId: thread.chatId,
        participantIds: thread.participantIds,
        senderId: req.userId,
        senderName: req.user.displayName,
        text: sourceMsg.text,
        messageType: sourceMsg.messageType || 'text',
        mediaUrl: sourceMsg.mediaUrl || '',
        fileName: sourceMsg.fileName || '',
        mimeType: sourceMsg.mimeType || '',
        audioDurationSec: sourceMsg.audioDurationSec || 0,
        waveform: Array.isArray(sourceMsg.waveform) ? sourceMsg.waveform : [],
        isForwarded: true,
        forwardedFrom: sourceMsg.senderName || '',
        deliveredAt: anyReceiverOnline ? now : null
      });

      thread.lastMessage = String(sourceMsg.text || '').slice(0, 140);
      thread.lastSenderId = req.userId;
      thread.lastMessageAt = now;
      await unarchiveReceiversOnNewMessage(thread, req.userId);
      await thread.save();

      const serialized = serializeMessage(created.toObject());
      forwardedMessages.push(serialized);

      emitToChat(thread.chatId, thread.participantIds, 'chat:message', serialized);
      emitToChat(thread.chatId, thread.participantIds, 'chat:thread_updated', {
        chatId: thread.chatId,
        conversationId: thread.chatId,
        lastMessage: thread.lastMessage,
        lastMessageAt: now.getTime(),
        lastSenderId: req.userId
      });
      await emitUnreadCountsToParticipants(thread.toObject(), { excludeUserId: req.userId });

      const unmutedRecipients = (thread.participantIds || []).filter((pid) => {
        if (pid === req.userId) return false;
        return !getMemberState(thread, pid).isMuted;
      });
      if (unmutedRecipients.length > 0) {
        const senderAvatar = req.user.photoUrl || req.user.photoURL || '';
        const fwdType = sourceMsg.messageType || 'text';
        notifyUsers(
          unmutedRecipients,
          {
            actorId: req.userId,
            actorName: req.user.displayName,
            avatarUrl: senderAvatar,
            notifType: 'chat_message',
            title: thread.isGroup ? `${req.user.displayName} in ${thread.groupName || 'Group'}` : req.user.displayName,
            body: `Forwarded: ${String(sourceMsg.text || '').slice(0, 90)}`,
            targetId: thread.chatId,
            chatMeta: {
              chatId: thread.chatId,
              messageId: String(created._id),
              senderUid: req.userId,
              senderName: req.user.displayName,
              senderPhoto: senderAvatar,
              messageText: String(sourceMsg.text || ''),
              messageType: fwdType,
              imageUrl: fwdType === 'image' ? String(sourceMsg.mediaUrl || '') : '',
              voiceDuration: fwdType === 'audio' ? Number(sourceMsg.audioDurationSec || 0) : 0,
              sentAt: now.getTime(),
              isGroup: Boolean(thread.isGroup),
              groupName: thread.groupName || ''
            }
          },
          req.userId
        ).catch(() => {});
      }
    }

    return res.status(201).json({
      ok: true,
      forwardedCount: forwardedMessages.length,
      messages: forwardedMessages
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/react', requireAuth, async (req, res, next) => {
  try {
    const messageId = cleanString(req.params.id, 64);
    const emoji = cleanString(req.body.emoji, 16);
    if (!ALLOWED_MESSAGE_REACTIONS.has(emoji)) {
      return res.status(400).json({ error: 'Unsupported reaction emoji.' });
    }

    const msg = await ChatMessage.findOne({ _id: messageId, participantIds: req.userId });
    if (!msg) return res.status(404).json({ error: 'Message not found.' });
    if (msg.deletedForEveryone) {
      return res.status(400).json({ error: 'Cannot react to a deleted message.' });
    }

    const current = Array.isArray(msg.reactions) ? msg.reactions : [];
    const existing = current.find((r) => r.userId === req.userId);
    if (existing && existing.emoji === emoji) {
      msg.reactions = current.filter((r) => r.userId !== req.userId);
    } else {
      msg.reactions = [
        ...current.filter((r) => r.userId !== req.userId),
        { userId: req.userId, emoji, createdAt: Date.now() }
      ];
    }
    await msg.save();

    emitToChat(msg.chatId, msg.participantIds, 'message:reaction', {
      chatId: msg.chatId,
      messageId: String(msg._id),
      reactions: msg.reactions
    });

    return res.json({
      ok: true,
      reactions: msg.reactions,
      message: serializeMessage(msg.toObject())
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/pin', requireAuth, async (req, res, next) => {
  try {
    const messageId = cleanString(req.params.id, 64);
    const msg = await ChatMessage.findOne({ _id: messageId, participantIds: req.userId });
    if (!msg) return res.status(404).json({ error: 'Message not found.' });
    if (msg.deletedForEveryone) {
      return res.status(400).json({ error: 'Cannot pin a deleted message.' });
    }

    const thread = await ChatThread.findOne({ chatId: msg.chatId, participantIds: req.userId });
    if (!thread) return res.status(404).json({ error: 'Chat thread not found.' });

    const currentlyPinned = thread.pinnedMessageId === String(msg._id);
    const shouldPin = typeof req.body.pinned === 'boolean' ? req.body.pinned : !currentlyPinned;

    if (shouldPin) {
      await ChatMessage.updateMany(
        { chatId: msg.chatId, _id: { $ne: msg._id }, pinnedAt: { $ne: null } },
        { $set: { pinnedBy: '', pinnedAt: null } }
      );
      msg.pinnedBy = req.userId;
      msg.pinnedAt = new Date();
      thread.pinnedMessageId = String(msg._id);
      thread.pinnedMessageText = String(msg.text || '').slice(0, 140);
      thread.pinnedMessageSender = msg.senderName || '';
    } else {
      msg.pinnedBy = '';
      msg.pinnedAt = null;
      if (thread.pinnedMessageId === String(msg._id)) {
        thread.pinnedMessageId = '';
        thread.pinnedMessageText = '';
        thread.pinnedMessageSender = '';
      }
    }

    await Promise.all([msg.save(), thread.save()]);

    emitToChat(msg.chatId, msg.participantIds, 'message:pinned', {
      chatId: msg.chatId,
      messageId: String(msg._id),
      pinned: shouldPin,
      pinnedMessageId: thread.pinnedMessageId,
      pinnedMessageText: thread.pinnedMessageText,
      pinnedMessageSender: thread.pinnedMessageSender
    });

    return res.json({
      ok: true,
      pinned: shouldPin,
      pinnedMessageId: thread.pinnedMessageId,
      pinnedMessageText: thread.pinnedMessageText,
      pinnedMessageSender: thread.pinnedMessageSender
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/star', requireAuth, async (req, res, next) => {
  try {
    const messageId = cleanString(req.params.id, 64);
    const msg = await ChatMessage.findOne({ _id: messageId, participantIds: req.userId });
    if (!msg) return res.status(404).json({ error: 'Message not found.' });

    const currentlyStarred = Array.isArray(msg.starredBy) && msg.starredBy.includes(req.userId);
    const shouldStar = typeof req.body.starred === 'boolean' ? req.body.starred : !currentlyStarred;

    const updated = await ChatMessage.findOneAndUpdate(
      { _id: messageId, participantIds: req.userId },
      shouldStar ? { $addToSet: { starredBy: req.userId } } : { $pull: { starredBy: req.userId } },
      { new: true }
    ).lean();

    return res.json({
      ok: true,
      starred: shouldStar,
      starredBy: updated?.starredBy || []
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/report', requireAuth, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['reason', 'details'],
        routeName: 'report_chat_message'
      })
    ) {
      return;
    }

    const messageId = cleanString(req.params.id, 64);
    const msg = await ChatMessage.findOne({ _id: messageId, participantIds: req.userId }).lean();
    if (!msg) return res.status(404).json({ error: 'Message not found.' });
    if (msg.senderId === req.userId) {
      return res.status(400).json({ error: 'You cannot report your own message.' });
    }

    const reason = cleanString(req.body.reason, 80, 'Harassment');
    const details = cleanString(req.body.details, 500, '');

    await ContentReport.create({
      reporterId: req.userId,
      targetType: 'message',
      targetId: String(msg._id),
      reason,
      details
    });

    return res.status(201).json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
