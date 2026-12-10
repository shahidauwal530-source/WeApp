const express = require('express');
const { User, SafetyListEntry, ContentReport, UserNotification, UserFollow, serializeEntity } = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth } = require('../middleware/auth');
const { cleanString, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { logSecurityEvent } = require('../utils/securityAudit');

const router = express.Router();

function getCallerNotificationIds(req) {
  return Array.from(new Set([req.userId, req.user?.firebaseUid].filter(Boolean)));
}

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

    if (listType === 'blocked') {
      await Promise.all([
        User.updateOne(
          { userId: req.userId },
          {
            $addToSet: { blockedUsers: targetUserId },
            $pull: { mutedUsers: targetUserId, following: targetUserId, followers: targetUserId }
          }
        ),
        User.updateOne(
          { $or: [{ userId: targetUserId }, { firebaseUid: targetUserId }] },
          { $pull: { following: req.userId, followers: req.userId } }
        ),
        UserFollow.deleteMany({
          $or: [
            { userId: req.userId, targetUserId },
            { userId: targetUserId, targetUserId: req.userId }
          ]
        })
      ]);
    } else if (listType === 'muted') {
      await User.updateOne(
        { userId: req.userId },
        { $addToSet: { mutedUsers: targetUserId } }
      );
    }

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
    await Promise.all([
      SafetyListEntry.deleteOne({ userId: req.userId, targetUserId }),
      User.updateOne(
        { userId: req.userId },
        { $pull: { blockedUsers: targetUserId, mutedUsers: targetUserId } }
      )
    ]);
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
    const ids = getCallerNotificationIds(req);
    const docs = await UserNotification.find({
      $or: [{ userId: { $in: ids } }, { receiverUid: { $in: ids } }]
    })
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
    const ids = getCallerNotificationIds(req);
    await UserNotification.updateMany(
      {
        $and: [
          { $or: [{ userId: { $in: ids } }, { receiverUid: { $in: ids } }] },
          { $or: [{ readFlag: false }, { isRead: false }] }
        ]
      },
      { $set: { readFlag: true, isRead: true } }
    );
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
    const ids = getCallerNotificationIds(req);
    await User.updateOne(
      { $or: [{ userId: { $in: ids } }, { firebaseUid: { $in: ids } }] },
      { $set: { fcmToken } }
    );
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
