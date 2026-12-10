const crypto = require('crypto');
const express = require('express');
const mongoose = require('mongoose');
const { User, VideoReel, Comment, UserLike, WalletTransaction, serializeEntity } = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth, requireEmailVerified } = require('../middleware/auth');
const {
  cleanString,
  sanitizeHttpsMediaUrl,
  rejectSuspiciousPayload
} = require('../middleware/sanitize');
const { postRateLimiter, commentRateLimiter } = require('../middleware/rateLimiters');
const { getBlockedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const { sendFCM } = require('../utils/fcm');
const { sendFCM } = require('../utils/fcm');

const router = express.Router();

// GET /api/videos
router.get('/', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const blockedIds = Array.from(await getBlockedUserIdsFor(req.userId));
    const query = { visibility: 'public' };
    if (blockedIds.length > 0) query.authorId = { $nin: blockedIds };

    const docs = await VideoReel.find(query).sort({ createdAt: -1 }).limit(50).lean();
    const authorIds = [...new Set(docs.map((d) => d.authorId).filter(Boolean))];
    const authors = authorIds.length
      ? await User.find({ userId: { $in: authorIds } }).select('userId photoUrl').lean()
      : [];
    const photoMap = new Map(authors.map((u) => [u.userId, u.photoUrl || '']));
    return res.json({
      videos: docs.map((d) => {
        const serialized = serializeEntity(d);
        if (!serialized.authorPhotoUrl) {
          serialized.authorPhotoUrl = photoMap.get(serialized.authorId) || '';
        }
        return serialized;
      })
    });
  } catch (err) {
    return next(err);
  }
});

// POST /api/videos
router.post('/', requireDatabase, requireAuth, requireEmailVerified, postRateLimiter, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['caption', 'title', 'category', 'musicName', 'videoUrl', 'sourceVideoUrl'],
        routeName: 'videos/create'
      })
    ) {
      return;
    }

    const caption = cleanString(req.body.caption, 5000);
    const rawTitle = cleanString(req.body.title, 120);
    const videoUrl = sanitizeHttpsMediaUrl(req.body.videoUrl, { allowDataImage: false, maxLen: 1500 });
    if (req.body.videoUrl && !videoUrl) {
      return res.status(400).json({ error: 'Video URL must use HTTPS and an allowed media format.' });
    }
    const sourceVideoUrl = sanitizeHttpsMediaUrl(req.body.sourceVideoUrl, { allowDataImage: false, maxLen: 1500 });
    const title = rawTitle || (caption ? caption.slice(0, 80) : videoUrl ? 'WeApp Reel' : '');
    if (!title) return res.status(400).json({ error: 'Reel caption or title is required.' });

    const allowedFilters = new Set(['normal', 'beauty', 'bw', 'vintage', 'funny']);
    const rawFilter = cleanString(req.body.filterType, 24, 'normal').toLowerCase();
    const filterType = allowedFilters.has(rawFilter) ? rawFilter : 'normal';

    const allowedModes = new Set(['normal', 'duet', 'stitch']);
    const rawMode = cleanString(req.body.reelMode, 20, 'normal').toLowerCase();
    const reelMode = allowedModes.has(rawMode) ? rawMode : 'normal';

    const doc = await VideoReel.create({
      authorId: req.userId,
      authorName: req.user.displayName || req.user.username,
      authorPhotoUrl: req.user.photoUrl || '',
      authorCity: req.user.city || 'Global',
      authorCountryCode: req.user.countryCode || 'US',
      authorCountryFlag: req.user.countryFlag || '🇺🇸',
      title,
      caption,
      category: cleanString(req.body.category, 40, 'Trending') || 'Trending',
      durationLabel: cleanString(req.body.durationLabel, 15, '0:30') || '0:30',
      videoUrl: videoUrl || null,
      musicId: cleanString(req.body.musicId, 64, ''),
      musicName: cleanString(req.body.musicName, 120, ''),
      filterType,
      reelMode,
      sourceVideoId: cleanString(req.body.sourceVideoId, 64, ''),
      sourceVideoUrl,
      sourceAuthorName: cleanString(req.body.sourceAuthorName, 80, ''),
      accentTheme: cleanString(req.body.accentTheme, 30, 'purple_blue') || 'purple_blue',
      visibility: 'public'
    });

    const rawIdemKey = cleanString(req.headers['idempotency-key'] || req.body.idempotencyKey, 80);
    const idempotencyKey = rawIdemKey ? `video_create_${rawIdemKey}` : `video_create_${String(doc._id)}_${crypto.randomUUID()}`;

    try {
      await WalletTransaction.create({
        userId: req.userId,
        title: 'Uploaded Video Reel (+15)',
        txType: 'earn',
        amount: 15,
        idempotencyKey
      });
      await User.updateOne({ userId: req.userId }, { $inc: { coins: 15, rankPoints: 10 } });
    } catch (txErr) {
      if (!txErr || txErr.code !== 11000) throw txErr;
    }

    return res.status(201).json({ video: serializeEntity(doc.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/videos/:videoId/like
router.post('/:videoId/like', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const videoId = cleanString(req.params.videoId, 64);
    if (!mongoose.isValidObjectId(videoId)) return res.status(404).json({ error: 'Video not found.' });
    const reel = await VideoReel.findOne({ _id: videoId, visibility: 'public' }).select('authorId').lean();
    if (!reel) return res.status(404).json({ error: 'Video not found.' });
    if (await areUsersBlocked(req.userId, reel.authorId)) {
      return res.status(403).json({ error: 'Action not allowed.' });
    }
    const existing = await UserLike.findOne({ userId: req.userId, targetType: 'video', targetId: videoId });
    if (!existing) {
      await UserLike.create({ userId: req.userId, targetType: 'video', targetId: videoId });
      await VideoReel.updateOne({ _id: videoId }, { $inc: { likesCount: 1 } });
      const callerName = req.user.displayName || req.user.name || req.user.username || 'Someone';
      await sendFCM(reel.authorId, 'New Reel Like', `${callerName} liked your reel`, {
        type: 'reel_like',
        postId: videoId,
        senderUid: req.userId,
        senderName: callerName
      });
    }
    return res.json({ liked: true });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/videos/:videoId/like
router.delete('/:videoId/like', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const videoId = cleanString(req.params.videoId, 64);
    if (!mongoose.isValidObjectId(videoId)) return res.status(404).json({ error: 'Video not found.' });
    const deleted = await UserLike.findOneAndDelete({ userId: req.userId, targetType: 'video', targetId: videoId });
    if (deleted) {
      await VideoReel.updateOne({ _id: videoId, likesCount: { $gt: 0 } }, { $inc: { likesCount: -1 } });
    }
    return res.json({ liked: false });
  } catch (err) {
    return next(err);
  }
});

// GET /api/videos/:videoId/comments
router.get('/:videoId/comments', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const videoId = cleanString(req.params.videoId, 64);
    if (!mongoose.isValidObjectId(videoId)) return res.status(404).json({ error: 'Video not found.' });
    const reel = await VideoReel.findOne({ _id: videoId, visibility: 'public' }).select('authorId').lean();
    if (!reel) return res.status(404).json({ error: 'Video not found.' });
    if (await areUsersBlocked(req.userId, reel.authorId)) {
      return res.status(403).json({ error: 'Not authorized to view this video.' });
    }
    const blockedIds = Array.from(await getBlockedUserIdsFor(req.userId));
    const query = { parentType: 'video', parentId: videoId, visibility: 'public' };
    if (blockedIds.length > 0) query.authorId = { $nin: blockedIds };

    const docs = await Comment.find(query)
      .sort({ createdAt: 1 })
      .limit(100)
      .lean();
    return res.json({ comments: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/videos/:videoId/comments
router.post('/:videoId/comments', requireDatabase, requireAuth, commentRateLimiter, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['text'], routeName: 'videos/comments' })) {
      return;
    }
    const videoId = cleanString(req.params.videoId, 64);
    if (!mongoose.isValidObjectId(videoId)) return res.status(404).json({ error: 'Video not found.' });
    const reel = await VideoReel.findOne({ _id: videoId, visibility: 'public' }).select('authorId').lean();
    if (!reel) return res.status(404).json({ error: 'Video not found.' });
    if (await areUsersBlocked(req.userId, reel.authorId)) {
      return res.status(403).json({ error: 'You cannot comment on this video.' });
    }

    const text = cleanString(req.body.text, 1000);
    if (!text) return res.status(400).json({ error: 'Comment cannot be empty.' });
    const callerName = req.user.displayName || req.user.name || req.user.username || 'Someone';
    const doc = await Comment.create({
      parentType: 'video',
      parentId: videoId,
      authorId: req.userId,
      authorName: callerName,
      text,
      visibility: 'public'
    });
    await VideoReel.updateOne({ _id: videoId }, { $inc: { commentsCount: 1 } });
    await sendFCM(reel.authorId, 'New Reel Comment', `${callerName}: ${text.slice(0, 100)}`, {
      type: 'reel_comment',
      postId: videoId,
      senderUid: req.userId,
      senderName: callerName
    });
    return res.status(201).json({ comment: serializeEntity(doc.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/videos/:videoId/share
router.post('/:videoId/share', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const videoId = cleanString(req.params.videoId, 64);
    if (!mongoose.isValidObjectId(videoId)) return res.status(404).json({ error: 'Video not found.' });
    const reel = await VideoReel.findOne({ _id: videoId, visibility: 'public' }).select('authorId').lean();
    if (!reel) return res.status(404).json({ error: 'Video not found.' });
    if (await areUsersBlocked(req.userId, reel.authorId)) {
      return res.status(403).json({ error: 'Action not allowed.' });
    }
    await VideoReel.updateOne({ _id: videoId }, { $inc: { sharesCount: 1 } });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
