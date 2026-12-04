const express = require('express');
const mongoose = require('mongoose');
const {
  User,
  Story,
  Post,
  Comment,
  UserLike,
  UserFollow,
  HiddenPost,
  WalletTransaction,
  serializeEntity
} = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth } = require('../middleware/auth');
const { cleanString } = require('../middleware/sanitize');

const router = express.Router();

// GET /api/feed/stories
router.get('/stories', requireDatabase, requireAuth, async (_req, res, next) => {
  try {
    const docs = await Story.find({ visibility: 'public' }).sort({ createdAt: -1 }).limit(30).lean();
    return res.json({ stories: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/feed/stories
router.post('/stories', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const caption = cleanString(req.body.caption, 120);
    if (!caption) return res.status(400).json({ error: 'Story caption cannot be empty.' });
    const accentStyle = ['purple', 'blue', 'sunset', 'emerald'].includes(req.body.accentStyle)
      ? req.body.accentStyle
      : 'purple';

    const doc = await Story.create({
      authorId: req.userId,
      authorName: req.user.displayName || req.user.username,
      authorCity: req.user.city || 'Global',
      caption,
      accentStyle,
      visibility: 'public'
    });
    return res.status(201).json({ story: serializeEntity(doc.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// GET /api/feed/posts
router.get('/posts', requireDatabase, requireAuth, async (_req, res, next) => {
  try {
    const docs = await Post.find({ visibility: 'public' }).sort({ createdAt: -1 }).limit(60).lean();
    return res.json({ posts: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/feed/posts
router.post('/posts', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const content = cleanString(req.body.content, 1000);
    const category = cleanString(req.body.category, 40, 'Social') || 'Social';
    const rawMediaUrl = typeof req.body.mediaUrl === 'string' ? req.body.mediaUrl.trim() : '';
    const mediaType = ['image', 'video'].includes(req.body.mediaType) ? req.body.mediaType : 'none';
    const safeMediaUrl =
      mediaType !== 'none' &&
      rawMediaUrl.length <= 2_500_000 &&
      (rawMediaUrl.startsWith('https://') ||
        rawMediaUrl.startsWith('http://') ||
        rawMediaUrl.startsWith('data:image/') ||
        rawMediaUrl.startsWith('content://'))
        ? rawMediaUrl
        : '';
    const effectiveMediaType = safeMediaUrl ? mediaType : 'none';

    if (!content && !safeMediaUrl) {
      return res.status(400).json({ error: 'Post content or media cannot be empty.' });
    }

    const doc = await Post.create({
      authorId: req.userId,
      authorName: req.user.displayName || req.user.username,
      authorCity: req.user.city || 'Global',
      authorCountryCode: req.user.countryCode || 'US',
      authorCountryFlag: req.user.countryFlag || '🇺🇸',
      authorPlan: req.user.plan || 'FREE',
      content,
      mediaUrl: safeMediaUrl,
      mediaType: effectiveMediaType,
      category,
      postPrivacy: req.user.privacyPosts || 'Everyone',
      visibility: 'public'
    });

    await Promise.all([
      User.updateOne(
        { userId: req.userId },
        { $inc: { postsCount: 1, coins: 10, rankPoints: 5 } }
      ),
      WalletTransaction.create({
        userId: req.userId,
        title: 'Created a Post (+10)',
        txType: 'earn',
        amount: 10
      })
    ]);

    return res.status(201).json({ post: serializeEntity(doc.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/feed/posts/:postId/like
router.post('/posts/:postId/like', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    if (!mongoose.isValidObjectId(postId)) return res.status(404).json({ error: 'Post not found.' });
    const existing = await UserLike.findOne({ userId: req.userId, targetType: 'post', targetId: postId });
    if (!existing) {
      await UserLike.create({ userId: req.userId, targetType: 'post', targetId: postId });
      await Post.updateOne({ _id: postId }, { $inc: { likesCount: 1 } });
    }
    return res.json({ liked: true });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/feed/posts/:postId/like
router.delete('/posts/:postId/like', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    if (!mongoose.isValidObjectId(postId)) return res.status(404).json({ error: 'Post not found.' });
    const deleted = await UserLike.findOneAndDelete({ userId: req.userId, targetType: 'post', targetId: postId });
    if (deleted) {
      await Post.updateOne({ _id: postId, likesCount: { $gt: 0 } }, { $inc: { likesCount: -1 } });
    }
    return res.json({ liked: false });
  } catch (err) {
    return next(err);
  }
});

// GET /api/feed/posts/:postId/comments
router.get('/posts/:postId/comments', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    const docs = await Comment.find({ parentType: 'post', parentId: postId, visibility: 'public' })
      .sort({ createdAt: 1 })
      .limit(100)
      .lean();
    return res.json({ comments: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/feed/posts/:postId/comments
router.post('/posts/:postId/comments', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    if (!mongoose.isValidObjectId(postId)) return res.status(404).json({ error: 'Post not found.' });
    const text = cleanString(req.body.text, 400);
    if (!text) return res.status(400).json({ error: 'Comment cannot be empty.' });

    const doc = await Comment.create({
      parentType: 'post',
      parentId: postId,
      authorId: req.userId,
      authorName: req.user.displayName || req.user.username,
      text,
      visibility: 'public'
    });
    await Post.updateOne({ _id: postId }, { $inc: { commentsCount: 1 } });
    return res.status(201).json({ comment: serializeEntity(doc.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/feed/posts/:postId/share
router.post('/posts/:postId/share', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    if (!mongoose.isValidObjectId(postId)) return res.status(404).json({ error: 'Post not found.' });
    await Post.updateOne({ _id: postId }, { $inc: { sharesCount: 1 } });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

// POST /api/feed/posts/:postId/hide
router.post('/posts/:postId/hide', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    await HiddenPost.findOneAndUpdate(
      { userId: req.userId, targetId: postId },
      { $setOnInsert: { userId: req.userId, targetId: postId } },
      { upsert: true }
    );
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

// GET /api/feed/me/preferences
router.get('/me/preferences', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const [likes, hidden, follows] = await Promise.all([
      UserLike.find({ userId: req.userId }).select('targetType targetId').lean(),
      HiddenPost.find({ userId: req.userId }).select('targetId').lean(),
      UserFollow.find({ userId: req.userId }).select('targetUserId').lean()
    ]);
    return res.json({
      likedPostIds: likes.filter((l) => l.targetType === 'post').map((l) => l.targetId),
      likedVideoIds: likes.filter((l) => l.targetType === 'video').map((l) => l.targetId),
      hiddenPostIds: hidden.map((h) => h.targetId),
      followingIds: follows.map((f) => f.targetUserId)
    });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
