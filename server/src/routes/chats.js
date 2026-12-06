const crypto = require('crypto');
const express = require('express');
const mongoose = require('mongoose');
const { User, ChatThread, ChatMessage, serializeEntity } = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth } = require('../middleware/auth');
const { cleanString, cleanBoolean, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { chatMessageRateLimiter } = require('../middleware/rateLimiters');
const { sendPushToUsers } = require('../utils/pushNotifier');
const { getBlockedUserIdsFor, areUsersBlocked } = require('../utils/blocks');

const router = express.Router();

// GET /api/chats
router.get('/', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const blockedIds = await getBlockedUserIdsFor(req.userId);
    const docs = await ChatThread.find({ participantIds: req.userId })
      .sort({ updatedAt: -1 })
      .limit(50)
      .lean();
    const visibleDocs = docs.filter((thread) => {
      if (thread.isGroup) return true;
      const otherId = (thread.participantIds || []).find((id) => id !== req.userId);
      return !otherId || !blockedIds.has(otherId);
    });
    return res.json({
      chats: visibleDocs.map((d) => serializeEntity(d, (out) => { out.id = d.chatId; }))
    });
  } catch (err) {
    return next(err);
  }
});

// POST /api/chats/start
router.post('/start', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const uid = req.userId;
    const peerId = cleanString(req.body.peerId, 64);
    const peerName = cleanString(req.body.peerName, 50, 'WeApp User');
    if (!peerId || peerId === uid) {
      return res.status(400).json({ error: 'Select another registered user to chat with.' });
    }

    if (await areUsersBlocked(uid, peerId)) {
      return res.status(403).json({ error: 'Messaging is blocked between you and this user.' });
    }

    const peerUser = await User.findOne({ userId: peerId, accountStatus: { $ne: 'deleted' } })
      .select('userId displayName username')
      .lean();
    if (!peerUser) {
      return res.status(404).json({ error: 'Recipient account not found.' });
    }

    const ids = [uid, peerId].sort();
    const chatId = `${ids[0]}_${ids[1]}`;

    let thread = await ChatThread.findOne({ chatId }).lean();
    if (!thread) {
      const created = await ChatThread.create({
        chatId,
        participantIds: ids,
        creatorId: uid,
        creatorName: req.user.displayName || req.user.username,
        peerId,
        peerName: peerUser.displayName || peerUser.username || peerName,
        lastMessage: '',
        lastSenderId: uid,
        typingUserIds: []
      });
      thread = created.toObject();
    }

    return res.json({ chatId, chat: serializeEntity(thread, (out) => { out.id = thread.chatId; }) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/chats/group
router.post('/group', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['groupName'], routeName: 'chats/group' })) {
      return;
    }

    const uid = req.userId;
    const groupName = cleanString(req.body.groupName, 60);
    const blockedIds = await getBlockedUserIdsFor(uid);
    const rawIds = Array.isArray(req.body.participantIds) ? req.body.participantIds : [];
    const memberIds = Array.from(
      new Set(rawIds.map((id) => cleanString(id, 64)).filter((id) => id && id !== uid && !blockedIds.has(id)))
    ).slice(0, 25);

    if (!groupName) {
      return res.status(400).json({ error: 'Group name is required.' });
    }
    if (memberIds.length === 0) {
      return res.status(400).json({ error: 'Select at least one eligible member for the group chat.' });
    }

    const validUsers = await User.find({
      userId: { $in: memberIds },
      accountStatus: { $ne: 'deleted' }
    })
      .select('userId')
      .lean();
    const validIds = validUsers.map((u) => u.userId);
    if (validIds.length === 0) {
      return res.status(404).json({ error: 'No valid members found for this group.' });
    }

    const participantIds = [uid, ...validIds];
    const chatId = `grp_${crypto.randomBytes(10).toString('hex')}`;
    const created = await ChatThread.create({
      chatId,
      participantIds,
      creatorId: uid,
      creatorName: req.user.displayName || req.user.username,
      peerId: chatId,
      peerName: groupName,
      isGroup: true,
      groupName,
      lastMessage: `${req.user.displayName || req.user.username} created group "${groupName}"`,
      lastSenderId: uid,
      typingUserIds: []
    });
    const thread = created.toObject();
    return res.status(201).json({ chatId, chat: serializeEntity(thread, (out) => { out.id = thread.chatId; }) });
  } catch (err) {
    return next(err);
  }
});

// GET /api/chats/:chatId/messages
router.get('/:chatId/messages', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId }).lean();
    if (!thread) {
      return res.status(403).json({ error: 'Not authorized to view this conversation.' });
    }

    if (!thread.isGroup) {
      const peerId = (thread.participantIds || []).find((id) => id !== req.userId);
      if (peerId && (await areUsersBlocked(req.userId, peerId))) {
        return res.status(403).json({ error: 'This conversation is unavailable due to block settings.' });
      }
    }

    const blockedIds = Array.from(await getBlockedUserIdsFor(req.userId));
    const query = {
      chatId,
      deletedFor: { $ne: req.userId }
    };
    if (blockedIds.length > 0) {
      query.senderId = { $nin: blockedIds };
    }

    const msgs = await ChatMessage.find(query)
      .sort({ createdAt: 1 })
      .limit(200)
      .lean();
    return res.json({ messages: msgs.map((m) => serializeEntity(m)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/chats/:chatId/messages
router.post('/:chatId/messages', requireDatabase, requireAuth, chatMessageRateLimiter, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['text', 'replyToText', 'replyToSenderName'],
        routeName: 'chats/messages'
      })
    ) {
      return;
    }

    const chatId = cleanString(req.params.chatId, 140);
    const text = cleanString(req.body.text, 1000);
    if (!text) return res.status(400).json({ error: 'Message cannot be empty.' });

    const replyToMessageId = cleanString(req.body.replyToMessageId, 64, '');
    const replyToSenderName = cleanString(req.body.replyToSenderName, 60, '');
    const replyToText = cleanString(req.body.replyToText, 240, '');

    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId });
    if (!thread) {
      return res.status(403).json({ error: 'Not authorized to send messages in this conversation.' });
    }

    if (!thread.isGroup) {
      const peerId = (thread.participantIds || []).find((id) => id !== req.userId);
      if (peerId && (await areUsersBlocked(req.userId, peerId))) {
        return res.status(403).json({ error: 'You cannot message this user due to block settings.' });
      }
    }

    const msg = await ChatMessage.create({
      chatId,
      participantIds: thread.participantIds,
      senderId: req.userId,
      senderName: req.user.displayName || req.user.username,
      text,
      replyToMessageId,
      replyToSenderName,
      replyToText
    });

    thread.lastMessage = text.slice(0, 500);
    thread.lastSenderId = req.userId;
    thread.typingUserIds = [];
    await thread.save();

    sendPushToUsers(
      thread.participantIds,
      {
        type: 'chat_message',
        targetId: chatId,
        title: req.user.displayName || req.user.username || 'New Message',
        body: text.slice(0, 140)
      },
      req.userId
    );

    return res.status(201).json({ message: serializeEntity(msg.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/chats/:chatId/messages/:messageId/star
router.post('/:chatId/messages/:messageId/star', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const messageId = cleanString(req.params.messageId, 64);
    if (!mongoose.isValidObjectId(messageId)) return res.status(404).json({ error: 'Message not found.' });
    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId }).select('chatId').lean();
    if (!thread) return res.status(403).json({ error: 'Not authorized.' });

    await ChatMessage.updateOne(
      { _id: messageId, chatId },
      { $addToSet: { starredBy: req.userId } }
    );
    return res.json({ starred: true });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/chats/:chatId/messages/:messageId/star
router.delete('/:chatId/messages/:messageId/star', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const messageId = cleanString(req.params.messageId, 64);
    if (!mongoose.isValidObjectId(messageId)) return res.status(404).json({ error: 'Message not found.' });
    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId }).select('chatId').lean();
    if (!thread) return res.status(403).json({ error: 'Not authorized.' });

    await ChatMessage.updateOne(
      { _id: messageId, chatId },
      { $pull: { starredBy: req.userId } }
    );
    return res.json({ starred: false });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/chats/:chatId/messages/:messageId?scope=me|everyone
router.delete('/:chatId/messages/:messageId', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const messageId = cleanString(req.params.messageId, 64);
    const scope = cleanString(req.query.scope, 16, 'me').toLowerCase() === 'everyone' ? 'everyone' : 'me';
    if (!mongoose.isValidObjectId(messageId)) return res.status(404).json({ error: 'Message not found.' });

    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId });
    if (!thread) return res.status(403).json({ error: 'Not authorized.' });

    const msg = await ChatMessage.findOne({ _id: messageId, chatId });
    if (!msg) return res.status(404).json({ error: 'Message not found.' });

    if (scope === 'everyone') {
      if (msg.senderId !== req.userId) {
        return res.status(403).json({ error: 'Only the sender can delete a message for everyone.' });
      }
      msg.deletedForEveryone = true;
      msg.text = 'This message was deleted';
      msg.replyToMessageId = '';
      msg.replyToSenderName = '';
      msg.replyToText = '';
      msg.starredBy = [];
      await msg.save();

      const latest = await ChatMessage.findOne({ chatId }).sort({ createdAt: -1 }).select('_id').lean();
      if (latest && String(latest._id) === String(msg._id)) {
        thread.lastMessage = 'This message was deleted';
        await thread.save();
      }
      return res.json({ ok: true, scope: 'everyone', message: serializeEntity(msg.toObject()) });
    }

    await ChatMessage.updateOne(
      { _id: messageId, chatId },
      { $addToSet: { deletedFor: req.userId } }
    );
    return res.json({ ok: true, scope: 'me', deletedMessageId: messageId });
  } catch (err) {
    return next(err);
  }
});

// POST /api/chats/:chatId/typing
router.post('/:chatId/typing', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const typing = cleanBoolean(req.body.typing, false);
    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId });
    if (!thread) return res.status(403).json({ error: 'Not authorized.' });

    const op = typing
      ? { $addToSet: { typingUserIds: req.userId } }
      : { $pull: { typingUserIds: req.userId } };
    await ChatThread.updateOne({ chatId }, op);
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
