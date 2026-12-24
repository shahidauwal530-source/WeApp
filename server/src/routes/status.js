const express = require('express');
const { Status, Friendship, serializeEntity } = require('../models');
const { requireAuth } = require('../middleware/auth');
const { cleanString, sanitizeHttpsMediaUrl, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedAndMutedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const { areUsersFriends } = require('../utils/privacy');
const { destroyCloudinaryMedia } = require('../config/cloudinary');
const { buildThumbnailUrl } = require('../utils/mediaUrls');

const router = express.Router();
const TWENTY_FOUR_HOURS_MS = 24 * 60 * 60 * 1000;

function serializeStatus(doc, currentUserId) {
  return serializeEntity(doc, (base, raw) => {
    const viewers = Array.isArray(raw.viewers) ? raw.viewers : [];
    base.thumbnailUrl =
      raw.mediaType === 'text' || !raw.mediaUrl
        ? ''
        : buildThumbnailUrl(raw.mediaUrl, raw.mediaType, raw.thumbnailUrl || '');
    base.clientStatusId = raw.clientStatusId || '';
    base.viewers = viewers;
    base.viewsCount = Number(raw.viewsCount || viewers.length || 0);
    base.viewedByMe = viewers.some((v) => v && v.userId === currentUserId);
    base.expiresAtMillis = raw.expiresAt ? new Date(raw.expiresAt).getTime() : Date.now() + TWENTY_FOUR_HOURS_MS;
  });
}

router.get('/feed', requireAuth, async (req, res, next) => {
  try {
    const [blockedOrMuted, friendships] = await Promise.all([
      getBlockedAndMutedUserIdsFor(req.userId),
      Friendship.find({ userIds: req.userId }).select('userIds').lean()
    ]);

    const friendIds = new Set([req.userId]);
    for (const fs of friendships) {
      for (const id of fs.userIds || []) {
        if (id) friendIds.add(id);
      }
    }

    const now = new Date();
    const docs = await Status.find({ expiresAt: { $gt: now } })
      .sort({ createdAt: -1 })
      .limit(120)
      .lean();

    const statuses = docs
      .filter((s) => !blockedOrMuted.has(s.authorId))
      .filter((s) => friendIds.has(s.authorId) || s.authorId === req.userId || s.visibility === 'public')
      .map((s) => serializeStatus(s, req.userId));

    return res.json({ statuses });
  } catch (err) {
    return next(err);
  }
});

router.post('/', requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['text', 'backgroundColor'], routeName: 'create_status' })) {
      return;
    }

    const mediaType = ['image', 'video', 'text'].includes(req.body.mediaType) ? req.body.mediaType : 'text';
    const text = cleanString(req.body.text, 500, '');
    const backgroundColor = cleanString(req.body.backgroundColor, 24, '#7C3AED');
    const mediaUrl =
      mediaType === 'text'
        ? ''
        : sanitizeHttpsMediaUrl(req.body.mediaUrl, { allowDataImage: false, maxLen: 2000 });

    if (mediaType !== 'text' && !mediaUrl) {
      return res.status(400).json({ error: 'Valid HTTPS Cloudinary media URL is required for photo/video status.' });
    }
    if (mediaType === 'text' && !text) {
      return res.status(400).json({ error: 'Status text cannot be empty.' });
    }

    const clientStatusId = cleanString(req.body.clientStatusId, 120, '');
    if (clientStatusId) {
      const existing = await Status.findOne({ authorId: req.userId, clientStatusId }).lean();
      if (existing) {
        return res.status(200).json({ status: serializeStatus(existing, req.userId), deduplicated: true });
      }
    }

    const thumbnailUrl =
      mediaType === 'text' || !mediaUrl
        ? ''
        : buildThumbnailUrl(mediaUrl, mediaType, sanitizeHttpsMediaUrl(req.body.thumbnailUrl || '', { allowDataImage: false, maxLen: 2000 }) || '');
    const expiresAt = new Date(Date.now() + TWENTY_FOUR_HOURS_MS);
    let created;
    try {
      created = await Status.create({
        authorId: req.userId,
        authorName: req.user.displayName,
        authorPhotoUrl: req.user.photoUrl || req.user.photoURL || '',
        mediaType,
        mediaUrl,
        thumbnailUrl,
        ...(clientStatusId ? { clientStatusId } : {}),
        text,
        backgroundColor: /^#[0-9a-fA-F]{6,8}$/.test(backgroundColor) ? backgroundColor : '#7C3AED',
        viewers: [],
        viewsCount: 0,
        expiresAt
      });
    } catch (dupErr) {
      if (dupErr && dupErr.code === 11000 && clientStatusId) {
        const existing = await Status.findOne({ authorId: req.userId, clientStatusId }).lean();
        if (existing) {
          return res.status(200).json({ status: serializeStatus(existing, req.userId), deduplicated: true });
        }
      }
      throw dupErr;
    }

    return res.status(201).json({ status: serializeStatus(created.toObject(), req.userId) });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/view', requireAuth, async (req, res, next) => {
  try {
    const id = cleanString(req.params.id, 64);
    const doc = await Status.findById(id);
    if (!doc || (doc.expiresAt && new Date(doc.expiresAt).getTime() <= Date.now())) {
      return res.status(404).json({ error: 'Status not found or expired.' });
    }
    if (doc.authorId !== req.userId) {
      if (await areUsersBlocked(req.userId, doc.authorId)) {
        return res.status(403).json({ error: 'Status unavailable due to block settings.' });
      }
      if (doc.visibility && doc.visibility !== 'public') {
        const isFriend = await areUsersFriends(req.userId, doc.authorId);
        if (!isFriend) {
          return res.status(403).json({ error: 'This status is only visible to friends.' });
        }
      }
    }

    const existing = Array.isArray(doc.viewers) ? doc.viewers : [];
    const alreadyViewed = existing.some((v) => v && v.userId === req.userId);
    if (!alreadyViewed) {
      doc.viewers.push({
        userId: req.userId,
        name: req.user.displayName,
        photoUrl: req.user.photoUrl || req.user.photoURL || '',
        viewedAt: Date.now()
      });
      doc.viewsCount = doc.viewers.length;
      await doc.save();
    }

    return res.json({
      ok: true,
      viewsCount: doc.viewsCount,
      status: serializeStatus(doc.toObject(), req.userId)
    });
  } catch (err) {
    return next(err);
  }
});

router.delete('/:id', requireAuth, async (req, res, next) => {
  try {
    const id = cleanString(req.params.id, 64);
    const doc = await Status.findById(id);
    if (!doc) return res.status(404).json({ error: 'Status not found.' });
    if (doc.authorId !== req.userId) {
      return res.status(403).json({ error: 'You can only delete your own status.' });
    }
    if (doc.mediaUrl) {
      destroyCloudinaryMedia(doc.mediaUrl, doc.mediaType === 'video' ? 'video' : 'image').catch(() => {});
    }
    await Status.deleteOne({ _id: doc._id });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
