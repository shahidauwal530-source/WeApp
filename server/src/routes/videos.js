const express = require('express');
const mongoose = require('mongoose');
const { User, VideoReel, Comment, UserLike, WalletTransaction, serializeEntity } = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth } = require('../middleware/auth');
const { cleanString } = require('../middleware/sanitize');

const router = express.Router();

// GET /api/videos
router.get('/', requireDatabase, requireAuth, async (_req, res, next) => {
  try {
    const docs = await VideoReel.find({ visibility: 'public' }).sort({ createdAt: -1 }).limit(50).lean();
    return res.json({ videos: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/videos
router.post('/', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const title = cleanString(req.body.title, 120);
    if (!title) return res.status(400).json({ error: 'Reel title is required.' });
    const doc = await VideoReel.create({
      authorId: req.userId,
      authorName: req.user.displayName || req.user.username,
      authorCity: req.user.city || 'Global',
      authorCountryCode: req.user.countryCode || 'US',
      authorCountryFlag: req.user.countryFlag || '🇺🇸',
      title,
      caption: cleanString(req.body.caption, 400),
      category: cleanString(req.body.category, 40, 'Trending') || 'Trending',
      durationLabel: cleanString(req.body.durationLabel, 15, '0:30') || '0:30',
      accentTheme: cleanString(req.body.accentTheme, 30, 'purple_blue') || 'purple_blue',
      visibility: 'public'
    });

    await Promise.all([
      User.updateOne({ userId: req.userId }, { $inc: { coins: 15, rankPoints: 10 } }),
      WalletTransaction.create({
        userId: req.userId,
        title: 'Uploaded Video Reel (+15)',
        txType: 'earn',
        amount: 15
      })
    ]);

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
    const existing = await UserLike.findOne({ userId: req.userId, targetType: 'video', targetId: videoId });
    if (!existing) {
      await UserLike.create({ userId: req.userId, targetType: 'video', targetId: videoId });
      await VideoReel.updateOne({ _id: videoId }, { $inc: { likesCount: 1 } });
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
    const docs = await Comment.find({ parentType: 'video', parentId: videoId, visibility: 'public' })
      .sort({ createdAt: 1 })
      .limit(100)
      .lean();
    return res.json({ comments: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/videos/:videoId/comments
router.post('/:videoId/comments', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const videoId = cleanString(req.params.videoId, 64);
    if (!mongoose.isValidObjectId(videoId)) return res.status(404).json({ error: 'Video not found.' });
    const text = cleanString(req.body.text, 400);
    if (!text) return res.status(400).json({ error: 'Comment cannot be empty.' });
    const doc = await Comment.create({
      parentType: 'video',
      parentId: videoId,
      authorId: req.userId,
      authorName: req.user.displayName || req.user.username,
      text,
      visibility: 'public'
    });
    await VideoReel.updateOne({ _id: videoId }, { $inc: { commentsCount: 1 } });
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
    await VideoReel.updateOne({ _id: videoId }, { $inc: { sharesCount: 1 } });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
