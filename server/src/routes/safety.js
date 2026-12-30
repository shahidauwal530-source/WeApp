const express = require('express');
const {
  User,
  Post,
  SafetyListEntry,
  ContentReport,
  UserNotification,
  serializeEntity
} = require('../models');
const { requireAuth } = require('../middleware/auth');
const { cleanString, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedUserIdsFor } = require('../utils/blocks');
const { cleanupRelationshipsOnBlock } = require('../utils/privacy');

const router = express.Router();

router.get('/list', requireAuth, async (req, res, next) => {
  try {
    const docs = await SafetyListEntry.find({ userId: req.userId }).sort({ updatedAt: -1 }).lean();
    return res.json({ safetyList: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

router.put('/list/:targetUserId', requireAuth, async (req, res, next) => {
  try {
    const rawTargetId = cleanString(req.params.targetUserId, 80);
    if (!rawTargetId || rawTargetId === req.userId) {
      return res.status(400).json({ error: 'Invalid target user.' });
    }
    const listType = ['blocked', 'muted', 'restricted'].includes(req.body.listType)
      ? req.body.listType
      : 'blocked';
    const targetName = cleanString(req.body.targetName, 60, 'WeApp User');

    const target = await User.findOne({ $or: [{ userId: rawTargetId }, { firebaseUid: rawTargetId }] })
      .select('userId')
      .lean();
    const targetUserId = target?.userId || rawTargetId;

    await SafetyListEntry.findOneAndUpdate(
      { userId: req.userId, targetUserId },
      { $set: { targetName, listType } },
      { upsert: true }
    );

    if (listType === 'blocked') {
      await cleanupRelationshipsOnBlock(req.userId, targetUserId);
    } else if (listType === 'muted') {
      await User.updateOne(
        { userId: req.userId },
        { $addToSet: { mutedUsers: targetUserId }, $pull: { blockedUsers: targetUserId } }
      );
    }

    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.delete('/list/:targetUserId', requireAuth, async (req, res, next) => {
  try {
    const rawTargetId = cleanString(req.params.targetUserId, 80);
    const target = await User.findOne({ $or: [{ userId: rawTargetId }, { firebaseUid: rawTargetId }] })
      .select('userId')
      .lean();
    const targetUserId = target?.userId || rawTargetId;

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

router.post('/reports', requireAuth, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['targetType', 'targetId', 'reason', 'details'],
        routeName: 'submit_report'
      })
    ) {
      return;
    }
    const targetType = ['post', 'user', 'comment', 'reel', 'message'].includes(req.body.targetType)
      ? req.body.targetType
      : 'post';
    const targetId = cleanString(req.body.targetId, 80);
    const reason = cleanString(req.body.reason, 80, 'Spam');
    const details = cleanString(req.body.details, 500, '');
    if (!targetId) return res.status(400).json({ error: 'targetId is required.' });

    await ContentReport.create({
      reporterId: req.userId,
      targetType,
      targetId,
      reason,
      details
    });

    if (targetType === 'post') {
      const updatedPost = await Post.findOneAndUpdate(
        { _id: targetId, reportedBy: { $ne: req.userId } },
        {
          $addToSet: { reportedBy: req.userId },
          $inc: { reportCount: 1 }
        },
        { new: true }
      );
      if (updatedPost && Number(updatedPost.reportCount || 0) >= 3) {
        updatedPost.moderationStatus = 'hidden_reports';
        updatedPost.visibility = 'hidden';
        updatedPost.moderationReason = 'Auto-hidden after 3+ user reports';
        await updatedPost.save();
      }
    }

    return res.status(201).json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.get('/notifications', requireAuth, async (req, res, next) => {
  try {
    const [blockedIds, docs] = await Promise.all([
      getBlockedUserIdsFor(req.userId),
      UserNotification.find({ userId: req.userId })
        .sort({ createdAt: -1 })
        .limit(100)
        .lean()
    ]);
    return res.json({
      notifications: docs
        .filter((n) => !n.actorId || !blockedIds.has(n.actorId))
        .map((n) => serializeEntity(n))
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/notifications/read-all', requireAuth, async (req, res, next) => {
  try {
    await UserNotification.updateMany(
      { userId: req.userId, readFlag: false },
      { $set: { readFlag: true, isRead: true } }
    );
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

const crypto = require('crypto');
const { admin, hasServiceAccount } = require('../config/firebase');

function tokenDocId(fcmToken) {
  return crypto.createHash('sha256').update(String(fcmToken)).digest('hex').slice(0, 32);
}

async function mirrorTokenToFirestore(userId, fcmToken, op) {
  if (!hasServiceAccount || !fcmToken) return;
  try {
    const userDoc = await User.findOne({ userId }).select('firebaseUid userId').lean();
    const targetUid = String(userDoc?.firebaseUid || userId || '').trim();
    if (!targetUid) return;
    const ref = admin.firestore().collection('users').doc(targetUid).collection('fcmTokens').doc(tokenDocId(fcmToken));
    if (op === 'set') {
      await ref.set({ token: fcmToken, platform: 'android', updatedAt: Date.now() }, { merge: true });
    } else if (op === 'delete') {
      await ref.delete();
    }
  } catch (err) {
    console.warn('[PUSH_TOKEN] Firestore mirror skipped:', err?.message || err);
  }
}

async function registerDevicePushToken(userId, fcmToken) {
  if (!fcmToken) return;
  await User.updateMany(
    { userId: { $ne: userId }, $or: [{ fcmTokens: fcmToken }, { fcmToken }] },
    { $pull: { fcmTokens: fcmToken } }
  );
  await User.updateMany(
    { userId: { $ne: userId }, fcmToken },
    { $set: { fcmToken: '' } }
  );
  await User.updateOne(
    { userId },
    {
      $set: { fcmToken },
      $addToSet: { fcmTokens: fcmToken }
    }
  );
  mirrorTokenToFirestore(userId, fcmToken, 'set').catch(() => {});
}

router.put('/push-token', requireAuth, async (req, res, next) => {
  try {
    const fcmToken = cleanString(req.body.fcmToken, 512);
    if (!fcmToken) return res.status(400).json({ error: 'fcmToken is required.' });
    await registerDevicePushToken(req.userId, fcmToken);
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/push-token', requireAuth, async (req, res, next) => {
  try {
    const fcmToken = cleanString(req.body.fcmToken, 512);
    if (!fcmToken) return res.status(400).json({ error: 'fcmToken is required.' });
    await registerDevicePushToken(req.userId, fcmToken);
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.delete('/push-token', requireAuth, async (req, res, next) => {
  try {
    const fcmToken = cleanString(req.body?.fcmToken || req.query?.fcmToken, 512);
    if (!fcmToken) return res.json({ ok: true });
    await User.updateOne(
      { userId: req.userId },
      { $pull: { fcmTokens: fcmToken } }
    );
    await User.updateOne(
      { userId: req.userId, fcmToken },
      { $set: { fcmToken: '' } }
    );
    mirrorTokenToFirestore(req.userId, fcmToken, 'delete').catch(() => {});
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
