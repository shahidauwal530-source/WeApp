const express = require('express');
const mongoose = require('mongoose');
const { LiveRoom, LiveMessage, serializeEntity } = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth } = require('../middleware/auth');
const { cleanString, cleanInt, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedUserIdsFor, areUsersBlocked } = require('../utils/blocks');

const router = express.Router();

// GET /api/live
router.get('/', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const blockedIds = Array.from(await getBlockedUserIdsFor(req.userId));
    const query = { visibility: 'public' };
    if (blockedIds.length > 0) query.hostId = { $nin: blockedIds };
    const docs = await LiveRoom.find(query).sort({ createdAt: -1 }).limit(30).lean();
    return res.json({ rooms: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/live
router.post('/', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['title', 'topic'], routeName: 'live/create' })) {
      return;
    }
    const title = cleanString(req.body.title, 100);
    if (!title) return res.status(400).json({ error: 'Live room title is required.' });
    const doc = await LiveRoom.create({
      hostId: req.userId,
      hostName: req.user.displayName || req.user.username,
      title,
      topic: cleanString(req.body.topic, 50, 'Hangout') || 'Hangout',
      status: 'live',
      viewerCount: 1,
      visibility: 'public'
    });
    return res.status(201).json({ room: serializeEntity(doc.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/live/:roomId/viewer
router.post('/:roomId/viewer', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const roomId = cleanString(req.params.roomId, 64);
    if (!mongoose.isValidObjectId(roomId)) return res.status(404).json({ error: 'Live room not found.' });
    const delta = cleanInt(req.body.delta, -1, 1, 0);
    if (delta === -1) {
      await LiveRoom.updateOne({ _id: roomId, viewerCount: { $gt: 0 } }, { $inc: { viewerCount: -1 } });
    } else if (delta === 1) {
      await LiveRoom.updateOne({ _id: roomId }, { $inc: { viewerCount: 1 } });
    }
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

// GET /api/live/:roomId/messages
router.get('/:roomId/messages', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const roomId = cleanString(req.params.roomId, 64);
    const blockedIds = Array.from(await getBlockedUserIdsFor(req.userId));
    const query = { roomId, visibility: 'public' };
    if (blockedIds.length > 0) query.senderId = { $nin: blockedIds };
    const docs = await LiveMessage.find(query).sort({ createdAt: 1 }).limit(120).lean();
    return res.json({ messages: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/live/:roomId/messages
router.post('/:roomId/messages', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['text'], routeName: 'live/messages' })) {
      return;
    }
    const roomId = cleanString(req.params.roomId, 64);
    if (mongoose.isValidObjectId(roomId)) {
      const room = await LiveRoom.findById(roomId).select('hostId').lean();
      if (room && (await areUsersBlocked(req.userId, room.hostId))) {
        return res.status(403).json({ error: 'Cannot message in this live room.' });
      }
    }
    const text = cleanString(req.body.text, 300);
    if (!text) return res.status(400).json({ error: 'Message cannot be empty.' });
    const doc = await LiveMessage.create({
      roomId,
      senderId: req.userId,
      senderName: req.user.displayName || req.user.username,
      text,
      visibility: 'public'
    });
    return res.status(201).json({ message: serializeEntity(doc.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/live/:roomId/end
router.post('/:roomId/end', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const roomId = cleanString(req.params.roomId, 64);
    if (!mongoose.isValidObjectId(roomId)) return res.status(404).json({ error: 'Live room not found.' });
    const room = await LiveRoom.findById(roomId);
    if (!room) return res.status(404).json({ error: 'Live room not found.' });
    if (room.hostId !== req.userId) {
      return res.status(403).json({ error: 'Only the host can end this live stream.' });
    }
    room.status = 'ended';
    await room.save();
    return res.json({ room: serializeEntity(room.toObject()) });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
