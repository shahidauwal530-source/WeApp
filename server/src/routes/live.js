const express = require('express');
const { LiveRoom, LiveMessage, serializeEntity } = require('../models');
const { requireAuth } = require('../middleware/auth');
const { chatMessageRateLimiter } = require('../middleware/rateLimiters');
const { cleanString, cleanInt, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedAndMutedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const { emitToLiveRoom } = require('../realtime/socketServer');

const router = express.Router();

router.get('/', requireAuth, async (req, res, next) => {
  try {
    const blocked = await getBlockedAndMutedUserIdsFor(req.userId);
    const docs = await LiveRoom.find({ status: 'live', visibility: 'public' })
      .sort({ createdAt: -1 })
      .limit(60)
      .lean();
    const rooms = docs.filter((r) => !blocked.has(r.hostId)).map((r) => serializeEntity(r));
    return res.json({ rooms });
  } catch (err) {
    return next(err);
  }
});

router.post('/', requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['title', 'topic'], routeName: 'create_live_room' })) {
      return;
    }
    const title = cleanString(req.body.title, 100);
    if (!title) return res.status(400).json({ error: 'Live room title is required.' });
    const topic = cleanString(req.body.topic, 50, 'General');

    const created = await LiveRoom.create({
      hostId: req.userId,
      hostName: req.user.displayName,
      title,
      topic,
      status: 'live',
      viewerCount: 1
    });
    return res.status(201).json({ room: serializeEntity(created.toObject()) });
  } catch (err) {
    return next(err);
  }
});

router.post('/:roomId/viewer', requireAuth, async (req, res, next) => {
  try {
    const roomId = cleanString(req.params.roomId, 64);
    const delta = cleanInt(req.body.delta, -1, 1, 0);
    if (!delta) return res.json({ ok: true });
    const room = await LiveRoom.findById(roomId);
    if (!room) return res.status(404).json({ error: 'Live room not found.' });
    if (await areUsersBlocked(req.userId, room.hostId)) {
      return res.status(403).json({ error: 'Action blocked by safety settings.' });
    }
    room.viewerCount = Math.max(0, Number(room.viewerCount || 0) + delta);
    await room.save();
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.get('/:roomId/messages', requireAuth, async (req, res, next) => {
  try {
    const roomId = cleanString(req.params.roomId, 64);
    const blocked = await getBlockedAndMutedUserIdsFor(req.userId);
    const docs = await LiveMessage.find({ roomId }).sort({ createdAt: 1 }).limit(150).lean();
    const messages = docs.filter((m) => !blocked.has(m.senderId)).map((m) => serializeEntity(m));
    return res.json({ messages });
  } catch (err) {
    return next(err);
  }
});

router.post('/:roomId/messages', requireAuth, chatMessageRateLimiter, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['text'], routeName: 'live_message' })) {
      return;
    }
    const roomId = cleanString(req.params.roomId, 64);
    const text = cleanString(req.body.text, 300);
    if (!text) return res.status(400).json({ error: 'Live message text is required.' });

    const room = await LiveRoom.findById(roomId).lean();
    if (!room || room.status !== 'live') {
      return res.status(404).json({ error: 'Live stream is no longer active.' });
    }
    if (await areUsersBlocked(req.userId, room.hostId)) {
      return res.status(403).json({ error: 'Cannot chat in this live room.' });
    }

    const created = await LiveMessage.create({
      roomId,
      senderId: req.userId,
      senderName: req.user.displayName,
      text
    });

    emitToLiveRoom(roomId, 'live:message', serializeEntity(created.toObject()));
    return res.status(201).json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/:roomId/end', requireAuth, async (req, res, next) => {
  try {
    const roomId = cleanString(req.params.roomId, 64);
    const room = await LiveRoom.findById(roomId);
    if (!room) return res.status(404).json({ error: 'Live room not found.' });
    if (room.hostId !== req.userId) {
      return res.status(403).json({ error: 'Only the host can end this live stream.' });
    }
    room.status = 'ended';
    await room.save();
    emitToLiveRoom(roomId, 'live:ended', { roomId });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
