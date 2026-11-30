const express = require('express');
const { User, ChatThread, ChatMessage, serializeEntity } = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth } = require('../middleware/auth');
const { cleanString, cleanBoolean } = require('../middleware/sanitize');

const router = express.Router();

// GET /api/chats
router.get('/', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const docs = await ChatThread.find({ participantIds: req.userId })
      .sort({ updatedAt: -1 })
      .limit(50)
      .lean();
    return res.json({
      chats: docs.map((d) => serializeEntity(d, (out) => { out.id = d.chatId; }))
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

// GET /api/chats/:chatId/messages
router.get('/:chatId/messages', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId }).lean();
    if (!thread) {
      return res.status(403).json({ error: 'Not authorized to view this conversation.' });
    }
    const msgs = await ChatMessage.find({ chatId }).sort({ createdAt: 1 }).limit(200).lean();
    return res.json({ messages: msgs.map((m) => serializeEntity(m)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/chats/:chatId/messages
router.post('/:chatId/messages', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const chatId = cleanString(req.params.chatId, 140);
    const text = cleanString(req.body.text, 1000);
    if (!text) return res.status(400).json({ error: 'Message cannot be empty.' });

    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId });
    if (!thread) {
      return res.status(403).json({ error: 'Not authorized to send messages in this conversation.' });
    }

    const msg = await ChatMessage.create({
      chatId,
      participantIds: thread.participantIds,
      senderId: req.userId,
      senderName: req.user.displayName || req.user.username,
      text
    });

    thread.lastMessage = text.slice(0, 500);
    thread.lastSenderId = req.userId;
    thread.typingUserIds = [];
    await thread.save();

    return res.status(201).json({ message: serializeEntity(msg.toObject()) });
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
