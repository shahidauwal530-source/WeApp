const express = require('express');
const { User, SafetyListEntry, ContentReport, UserNotification, serializeEntity } = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth } = require('../middleware/auth');
const { cleanString, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { logSecurityEvent } = require('../utils/securityAudit');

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
    if (await rejectSuspiciousPayload(req, res, { fields: ['targetName'], routeName: 'safety/list' })) {
      return;
    }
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
    await logSecurityEvent({
      userId: req.userId,
      action: `SAFETY_${listType.toUpperCase()}`,
      severity: 'info',
      req,
      details: { targetUserId }
    });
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
    if (await rejectSuspiciousPayload(req, res, { fields: ['details', 'targetId'], routeName: 'safety/reports' })) {
      return;
    }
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

// PUT /api/safety/push-token
router.put('/push-token', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const fcmToken = cleanString(req.body.fcmToken, 512);
    if (!fcmToken) return res.status(400).json({ error: 'FCM token is required.' });
    await User.updateOne({ userId: req.userId }, { $set: { fcmToken } });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
