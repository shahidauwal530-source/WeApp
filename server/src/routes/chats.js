const crypto = require('crypto');
const express = require('express');
const { User, ChatThread, ChatMessage, serializeEntity } = require('../models');
const { requireAuth } = require('../middleware/auth');
const { chatMessageRateLimiter } = require('../middleware/rateLimiters');
const { cleanString, cleanInt, cleanBoolean, sanitizeHttpsMediaUrl, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const { emitToChat } = require('../realtime/socketServer');
const { notifyUsers } = require('../services/notificationService');

const router = express.Router();

const DELETED_FOR_EVERYONE_TEXT = 'An goge wannan sakon';

function serializeThread(doc) {
  return serializeEntity(doc, (base, raw) => {
    base.id = raw.chatId || base.id;
  });
}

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

router.get('/', requireAuth, async (req, res, next) => {
  try {
    const blocked = await getBlockedUserIdsFor(req.userId);
    const docs = await ChatThread.find({ participantIds: req.userId }).sort({ updatedAt: -1 }).limit(100).lean();
    const chats = docs
      .filter((t) => {
        if (t.isGroup) return true;
        const peer = (t.participantIds || []).find((p) => p !== req.userId);
        return !peer || !blocked.has(peer);
      })
      .map(serializeThread);
    return res.json({ chats });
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
    const peerId = peerUser?.userId || rawPeerId;
    const peerName = cleanString(req.body.peerName, 60, peerUser?.displayName || 'WeApp User');

    if (await areUsersBlocked(req.userId, peerId)) {
      return res.status(403).json({ error: 'Cannot message a blocked user.' });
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

    const chatId = `grp_${crypto.randomUUID()}`;
    const created = await ChatThread.create({
      chatId,
      participantIds: cleaned,
      creatorId: req.userId,
      creatorName: req.user.displayName,
      peerId: chatId,
      peerName: groupName,
      isGroup: true,
      groupName
    });

    emitToChat(chatId, cleaned, 'chat:thread_updated', { chatId });

    return res.status(201).json({
      chatId,
      chat: serializeThread(created.toObject())
    });
  } catch (err) {
    return next(err);
  }
});

router.get('/:chatId/messages', requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId }).lean();
    if (!thread) return res.status(404).json({ error: 'Chat thread not found or access denied.' });

    const now = new Date();
    await Promise.all([
      ChatMessage.updateMany(
        { chatId, participantIds: req.userId, senderId: { $ne: req.userId }, deliveredAt: null },
        { $set: { deliveredAt: now } }
      ),
      ChatMessage.updateMany(
        { chatId, participantIds: req.userId, senderId: { $ne: req.userId }, readAt: null },
        { $set: { readAt: now } }
      )
    ]);

    const docs = await ChatMessage.find({
      chatId,
      deletedFor: { $ne: req.userId }
    })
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
    const messageType = ['text', 'audio', 'image', 'video', 'document'].includes(req.body.messageType)
      ? req.body.messageType
      : 'text';
    const mediaUrl =
      messageType === 'text'
        ? ''
        : sanitizeHttpsMediaUrl(req.body.mediaUrl, { allowDataImage: false, maxLen: 2000 });
    const rawText = cleanString(req.body.text, 1000);
    const fileName = cleanString(req.body.fileName, 140, '');
    const mimeType = cleanString(req.body.mimeType, 80, '');
    const audioDurationSec = cleanInt(req.body.audioDurationSec, 0, 600, 0);
    const waveform = Array.isArray(req.body.waveform)
      ? req.body.waveform.slice(0, 48).map((v) => cleanInt(v, 5, 100, 35))
      : [];

    if (messageType !== 'text' && !mediaUrl) {
      return res.status(400).json({ error: 'Valid HTTPS Cloudinary URL is required for media, audio, or document messages.' });
    }
    const text =
      rawText ||
      (messageType === 'audio'
        ? '🎤 Voice message'
        : messageType === 'image'
          ? '📷 Photo'
          : messageType === 'video'
            ? '🎬 Video'
            : messageType === 'document'
              ? (fileName || '📄 Document')
              : '');
    if (!text) return res.status(400).json({ error: 'Message text cannot be empty.' });

    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId });
    if (!thread) return res.status(404).json({ error: 'Chat thread not found.' });

    if (!thread.isGroup) {
      const peerId = (thread.participantIds || []).find((p) => p !== req.userId);
      if (peerId && (await areUsersBlocked(req.userId, peerId))) {
        return res.status(403).json({ error: 'Cannot send message to blocked user.' });
      }
    }

    const created = await ChatMessage.create({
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
      replyToText: cleanString(req.body.replyToText, 300, '')
    });

    thread.lastMessage = text.slice(0, 140);
    thread.lastSenderId = req.userId;
    thread.typingUserIds = (thread.typingUserIds || []).filter((id) => id !== req.userId);
    await thread.save();

    const serializedMsg = serializeMessage(created.toObject());
    emitToChat(chatId, thread.participantIds, 'chat:message', serializedMsg);
    emitToChat(chatId, thread.participantIds, 'chat:thread_updated', {
      chatId,
      lastMessage: thread.lastMessage,
      lastSenderId: req.userId
    });

    notifyUsers(
      thread.participantIds,
      {
        actorId: req.userId,
        actorName: req.user.displayName,
        notifType: 'chat_message',
        title: thread.isGroup ? `${req.user.displayName} in ${thread.groupName || 'Group'}` : req.user.displayName,
        body: text.slice(0, 120),
        targetId: chatId
      },
      req.userId
    ).catch(() => {});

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
    } else {
      await ChatMessage.updateOne({ _id: msg._id }, { $addToSet: { deletedFor: req.userId } });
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
