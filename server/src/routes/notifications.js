const express = require('express');
const mongoose = require('mongoose');
const { User, Notification, serializeEntity } = require('../models');
const { requireDatabase } = require('../config/db');
const { verifyFirebaseToken } = require('../middleware/auth');
const { cleanString, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { sendFCM } = require('../utils/fcm');

const router = express.Router();

async function resolveUserIdentifiers(uid) {
  const user = await User.findOne({
    $or: [{ firebaseUid: uid }, { userId: uid }],
    accountStatus: { $ne: 'deleted' }
  })
    .select('userId firebaseUid name displayName username')
    .lean();

  const ids = Array.from(new Set([uid, user?.userId, user?.firebaseUid].filter(Boolean)));
  return { user, ids };
}

// GET /api/notifications
router.get('/', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const { ids } = await resolveUserIdentifiers(req.user.uid);
    const docs = await Notification.find({
      $or: [{ receiverUid: { $in: ids } }, { userId: { $in: ids } }]
    })
      .sort({ createdAt: -1 })
      .limit(50)
      .lean();

    return res.json({
      notifications: docs.map((d) => serializeEntity(d))
    });
  } catch (err) {
    return next(err);
  }
});

// PUT /api/notifications/:id/read
router.put('/:id/read', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) {
      return res.status(404).json({ error: 'Notification not found.' });
    }

    const { ids } = await resolveUserIdentifiers(req.user.uid);
    const updated = await Notification.findOneAndUpdate(
      {
        _id: id,
        $or: [{ receiverUid: { $in: ids } }, { userId: { $in: ids } }]
      },
      {
        $set: { isRead: true, readFlag: true }
      },
      { new: true }
    ).lean();

    if (!updated) {
      return res.status(404).json({ error: 'Notification not found.' });
    }

    return res.json({
      ok: true,
      notification: serializeEntity(updated)
    });
  } catch (err) {
    return next(err);
  }
});

// POST /api/notifications/send
router.post('/send', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['receiverUid', 'title', 'body', 'type', 'postId'],
        routeName: 'notifications/send'
      })
    ) {
      return;
    }

    const receiverUid = cleanString(req.body?.receiverUid, 128);
    const title = cleanString(req.body?.title, 120);
    const body = cleanString(req.body?.body, 500);
    const type = cleanString(req.body?.type, 40, 'chat') || 'chat';
    const postId = cleanString(req.body?.postId, 128);

    if (!receiverUid || !title || !body) {
      return res.status(400).json({ error: 'receiverUid, title, and body are required.' });
    }

    const { user: caller } = await resolveUserIdentifiers(req.user.uid);
    const senderName =
      caller?.name || caller?.displayName || caller?.username || req.user.name || 'WeApp User';

    const extraData = {};
    if (req.body?.data && typeof req.body.data === 'object' && !Array.isArray(req.body.data)) {
      let count = 0;
      for (const [k, v] of Object.entries(req.body.data)) {
        if (count >= 10) break;
        const cleanKey = cleanString(k, 40);
        if (cleanKey && (typeof v === 'string' || typeof v === 'number' || typeof v === 'boolean')) {
          extraData[cleanKey] = String(v).slice(0, 250);
          count += 1;
        }
      }
    }

    const result = await sendFCM(receiverUid, title, body, {
      ...extraData,
      type,
      postId,
      senderUid: caller?.firebaseUid || req.user.uid,
      senderName
    });

    if (result.blocked) {
      return res.status(403).json({ error: 'Cannot send notification to this user.' });
    }

    return res.json(result);
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
