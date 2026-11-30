const express = require('express');
const { SafetyListEntry, ContentReport, UserNotification, serializeEntity } = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth } = require('../middleware/auth');
const { cleanString } = require('../middleware/sanitize');

const router = express.Router();

// GET /api/safety/list
router.get('/list', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const docs = await SafetyListEntry.find({ userId: req.userId }).sort({ createdAt: -1 }).lean();
    return res.json({ safetyList: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// PUT /api/safety/list/:targetUserId
router.put('/list/:targetUserId', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const targetUserId = cleanString(req.params.targetUserId, 64);
    if (!targetUserId || targetUserId === req.userId) return res.json({ ok: true });
    const listType = ['blocked', 'muted', 'restricted'].includes(req.body.listType)
      ? req.body.listType
      : 'blocked';
    const targetName = cleanString(req.body.targetName, 50, 'WeApp User') || 'WeApp User';

    await SafetyListEntry.findOneAndUpdate(
      { userId: req.userId, targetUserId },
      { $set: { targetName, listType } },
      { upsert: true }
    );
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/safety/list/:targetUserId
router.delete('/list/:targetUserId', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const targetUserId = cleanString(req.params.targetUserId, 64);
    await SafetyListEntry.deleteOne({ userId: req.userId, targetUserId });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

// POST /api/safety/reports
router.post('/reports', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const targetType = ['post', 'user', 'comment'].includes(req.body.targetType) ? req.body.targetType : 'post';
    const targetId = cleanString(req.body.targetId, 64);
    const reason = ['Spam', 'Harassment', 'Fake', 'Violence'].includes(req.body.reason) ? req.body.reason : 'Spam';
    const details = cleanString(req.body.details, 500);
    if (!targetId) return res.status(400).json({ error: 'Target ID required.' });

    await ContentReport.create({
      reporterId: req.userId,
      targetType,
      targetId,
      reason,
      details
    });
    return res.status(201).json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

// GET /api/safety/notifications
router.get('/notifications', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const docs = await UserNotification.find({ userId: req.userId })
      .sort({ createdAt: -1 })
      .limit(40)
      .lean();
    return res.json({ notifications: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/safety/notifications/read-all
router.post('/notifications/read-all', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    await UserNotification.updateMany({ userId: req.userId, readFlag: false }, { $set: { readFlag: true } });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
