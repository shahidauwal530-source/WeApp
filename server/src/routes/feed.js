const crypto = require('crypto');
const express = require('express');
const mongoose = require('mongoose');
const {
  User,
  Story,
  Post,
  VideoReel,
  Comment,
  UserLike,
  UserFollow,
  HiddenPost,
  SavedPost,
  WalletTransaction,
  serializeEntity
} = require('../models');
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
const { destroyCloudinaryMedia } = require('../config/cloudinary');
const { sendFCM } = require('../utils/fcm');
const { destroyCloudinaryMedia } = require('../config/cloudinary');

const router = express.Router();

// GET /api/feed/stories
router.get('/stories', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const blockedIds = Array.from(await getBlockedUserIdsFor(req.userId));
    const query = { visibility: 'public' };
    if (blockedIds.length > 0) query.authorId = { $nin: blockedIds };
    const docs = await Story.find(query).sort({ createdAt: -1 }).limit(30).lean();
    return res.json({ stories: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/feed/stories
router.post('/stories', requireDatabase, requireAuth, requireEmailVerified, postRateLimiter, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['caption'], routeName: 'feed/stories' })) {
      return;
    }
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

// GET /api/feed/posts?page=1&limit=10
router.get('/posts', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const rawPage = Number.parseInt(String(req.query.page || '1'), 10);
    const rawLimit = Number.parseInt(String(req.query.limit || '10'), 10);
    const page = Number.isFinite(rawPage) && rawPage > 0 ? rawPage : 1;
    const limit = Number.isFinite(rawLimit) ? Math.min(Math.max(rawLimit, 1), 50) : 10;
    const skip = (page - 1) * limit;

    const blockedIds = Array.from(await getBlockedUserIdsFor(req.userId));
    const query = { visibility: 'public' };
    if (blockedIds.length > 0) query.authorId = { $nin: blockedIds };

    const docs = await Post.find(query)
      .sort({ createdAt: -1 })
      .skip(skip)
      .limit(limit + 1)
      .lean();
    const hasMore = docs.length > limit;
    const pageDocs = hasMore ? docs.slice(0, limit) : docs;

    return res.json({
      posts: pageDocs.map((d) => serializeEntity(d)),
      page,
      limit,
      hasMore
    });
  } catch (err) {
    return next(err);
  }
});

// POST /api/feed/posts
router.post('/posts', requireDatabase, requireAuth, requireEmailVerified, postRateLimiter, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['content', 'category', 'mediaUrl'],
        routeName: 'feed/posts'
      })
    ) {
      return;
    }

    const content = cleanString(req.body.content, 5000);
    const category = cleanString(req.body.category, 40, 'Social') || 'Social';
    const mediaType = ['image', 'video'].includes(req.body.mediaType) ? req.body.mediaType : 'none';
    const safeMediaUrl =
      mediaType !== 'none'
        ? sanitizeHttpsMediaUrl(req.body.mediaUrl, { allowDataImage: mediaType === 'image', maxLen: 2000 })
        : '';
    if (mediaType !== 'none' && req.body.mediaUrl && !safeMediaUrl) {
      return res.status(400).json({
        error: 'Media must be a valid HTTPS URL (JPG, PNG, MP4) or an image under 5MB.'
      });
    }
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

    const rawIdemKey = cleanString(req.headers['idempotency-key'] || req.body.idempotencyKey, 80);
    const idempotencyKey = rawIdemKey ? `post_create_${rawIdemKey}` : `post_create_${String(doc._id)}_${crypto.randomUUID()}`;

    try {
      await WalletTransaction.create({
        userId: req.userId,
        title: 'Created a Post (+10)',
        txType: 'earn',
        amount: 10,
        idempotencyKey
      });
      await User.updateOne(
        { userId: req.userId },
        { $inc: { postsCount: 1, coins: 10, rankPoints: 5 } }
      );
    } catch (txErr) {
      if (txErr && txErr.code === 11000) {
        await User.updateOne({ userId: req.userId }, { $inc: { postsCount: 1 } });
      } else {
        throw txErr;
      }
    }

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
    const post = await Post.findOne({ _id: postId, visibility: 'public' }).select('authorId').lean();
    if (!post) return res.status(404).json({ error: 'Post not found.' });
    if (await areUsersBlocked(req.userId, post.authorId)) {
      return res.status(403).json({ error: 'Action not allowed.' });
    }
    const existing = await UserLike.findOne({ userId: req.userId, targetType: 'post', targetId: postId });
    if (!existing) {
      await UserLike.create({ userId: req.userId, targetType: 'post', targetId: postId });
      await Post.updateOne({ _id: postId }, { $inc: { likesCount: 1 } });
      const callerName = req.user.displayName || req.user.name || req.user.username || 'Someone';
      await sendFCM(post.authorId, 'New Like', `${callerName} liked your post`, {
        type: 'like',
        postId,
        senderUid: req.userId,
        senderName: callerName
      });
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
    if (!mongoose.isValidObjectId(postId)) return res.status(404).json({ error: 'Post not found.' });
    const post = await Post.findOne({ _id: postId, visibility: 'public' }).select('authorId').lean();
    if (!post) return res.status(404).json({ error: 'Post not found.' });
    if (await areUsersBlocked(req.userId, post.authorId)) {
      return res.status(403).json({ error: 'Not authorized to view this post.' });
    }
    const blockedIds = Array.from(await getBlockedUserIdsFor(req.userId));
    const query = { parentType: 'post', parentId: postId, visibility: 'public' };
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

// POST /api/feed/posts/:postId/comments
router.post('/posts/:postId/comments', requireDatabase, requireAuth, commentRateLimiter, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['text'], routeName: 'feed/comments' })) {
      return;
    }
    const postId = cleanString(req.params.postId, 64);
    if (!mongoose.isValidObjectId(postId)) return res.status(404).json({ error: 'Post not found.' });
    const post = await Post.findOne({ _id: postId, visibility: 'public' }).select('authorId').lean();
    if (!post) return res.status(404).json({ error: 'Post not found.' });
    if (await areUsersBlocked(req.userId, post.authorId)) {
      return res.status(403).json({ error: 'You cannot comment on this post.' });
    }

    const text = cleanString(req.body.text, 1000);
    if (!text) return res.status(400).json({ error: 'Comment cannot be empty.' });

    const callerName = req.user.displayName || req.user.name || req.user.username || 'Someone';
    const doc = await Comment.create({
      parentType: 'post',
      parentId: postId,
      authorId: req.userId,
      authorName: callerName,
      text,
      visibility: 'public'
    });
    await Post.updateOne({ _id: postId }, { $inc: { commentsCount: 1 } });
    await sendFCM(post.authorId, 'New Comment', `${callerName}: ${text.slice(0, 100)}`, {
      type: 'comment',
      postId,
      senderUid: req.userId,
      senderName: callerName
    });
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
    const post = await Post.findOne({ _id: postId, visibility: 'public' }).select('authorId').lean();
    if (!post) return res.status(404).json({ error: 'Post not found.' });
    if (await areUsersBlocked(req.userId, post.authorId)) {
      return res.status(403).json({ error: 'Action not allowed.' });
    }
    await Post.updateOne({ _id: postId }, { $inc: { sharesCount: 1 } });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

// PUT /api/feed/posts/:postId
router.put('/posts/:postId', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['content'], routeName: 'feed/posts/edit' })) {
      return;
    }
    const postId = cleanString(req.params.postId, 64);
    if (!mongoose.isValidObjectId(postId)) return res.status(404).json({ error: 'Post not found.' });
    const post = await Post.findOne({ _id: postId, visibility: 'public' });
    if (!post) return res.status(404).json({ error: 'Post not found.' });
    if (post.authorId !== req.userId) {
      return res.status(403).json({ error: 'You can only edit your own posts.' });
    }
    const content = cleanString(req.body.content, 5000);
    if (!content && !post.mediaUrl) {
      return res.status(400).json({ error: 'Post caption cannot be empty.' });
    }
    post.content = content;
    await post.save();
    return res.json({ post: serializeEntity(post.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/feed/posts/:postId
router.delete('/posts/:postId', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    if (!mongoose.isValidObjectId(postId)) return res.status(404).json({ error: 'Post not found.' });
    const post = await Post.findOne({ _id: postId });
    if (!post) return res.status(404).json({ error: 'Post not found.' });
    if (post.authorId !== req.userId) {
      return res.status(403).json({ error: 'You can only delete your own posts.' });
    }

    await Promise.all([
      Post.deleteOne({ _id: postId }),
      SavedPost.deleteMany({ postId }),
      HiddenPost.deleteMany({ targetId: postId }),
      UserLike.deleteMany({ targetType: 'post', targetId: postId }),
      Comment.deleteMany({ parentType: 'post', parentId: postId }),
      User.updateOne({ userId: req.userId, postsCount: { $gt: 0 } }, { $inc: { postsCount: -1 } }),
      post.mediaUrl
        ? destroyCloudinaryMedia(post.mediaUrl, post.mediaType === 'video' ? 'video' : 'image')
        : Promise.resolve(),
      ...(Array.isArray(post.images)
        ? post.images.map((url) => destroyCloudinaryMedia(url, 'image'))
        : [])
    ]);

    return res.json({ ok: true, deletedPostId: postId });
  } catch (err) {
    return next(err);
  }
});

// POST /api/feed/posts/:postId/save
router.post('/posts/:postId/save', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    if (!mongoose.isValidObjectId(postId)) return res.status(404).json({ error: 'Post not found.' });
    const post = await Post.findOne({ _id: postId, visibility: 'public' }).select('authorId').lean();
    if (!post) return res.status(404).json({ error: 'Post not found.' });
    if (await areUsersBlocked(req.userId, post.authorId)) {
      return res.status(403).json({ error: 'Action not allowed.' });
    }
    await SavedPost.findOneAndUpdate(
      { userId: req.userId, postId },
      { $setOnInsert: { userId: req.userId, postId } },
      { upsert: true }
    );
    return res.json({ saved: true });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/feed/posts/:postId/save
router.delete('/posts/:postId/save', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    await SavedPost.deleteOne({ userId: req.userId, postId });
    return res.json({ saved: false });
  } catch (err) {
    return next(err);
  }
});

// GET /api/feed/saved
router.get('/saved', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const blockedIds = await getBlockedUserIdsFor(req.userId);
    const savedDocs = await SavedPost.find({ userId: req.userId })
      .sort({ createdAt: -1 })
      .limit(100)
      .lean();
    const validIds = savedDocs.map((s) => s.postId).filter((id) => mongoose.isValidObjectId(id));
    if (validIds.length === 0) {
      return res.json({ posts: [] });
    }
    const postDocs = await Post.find({ _id: { $in: validIds }, visibility: 'public' }).lean();
    const postMap = new Map(
      postDocs
        .filter((p) => !blockedIds.has(p.authorId))
        .map((p) => [String(p._id), serializeEntity(p)])
    );
    const orderedPosts = validIds.map((id) => postMap.get(id)).filter(Boolean);
    return res.json({ posts: orderedPosts });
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

// POST /api/feed/comments/:commentId/like
router.post('/comments/:commentId/like', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const commentId = cleanString(req.params.commentId, 64);
    if (!mongoose.isValidObjectId(commentId)) return res.status(404).json({ error: 'Comment not found.' });
    const comment = await Comment.findOne({ _id: commentId, visibility: 'public' }).select('_id authorId').lean();
    if (!comment) return res.status(404).json({ error: 'Comment not found.' });
    if (await areUsersBlocked(req.userId, comment.authorId)) {
      return res.status(403).json({ error: 'Action not allowed.' });
    }
    const existing = await UserLike.findOne({ userId: req.userId, targetType: 'comment', targetId: commentId });
    if (!existing) {
      await UserLike.create({ userId: req.userId, targetType: 'comment', targetId: commentId });
      await Comment.updateOne({ _id: commentId }, { $inc: { likesCount: 1 } });
    }
    return res.json({ liked: true });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/feed/comments/:commentId/like
router.delete('/comments/:commentId/like', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const commentId = cleanString(req.params.commentId, 64);
    if (!mongoose.isValidObjectId(commentId)) return res.status(404).json({ error: 'Comment not found.' });
    const deleted = await UserLike.findOneAndDelete({
      userId: req.userId,
      targetType: 'comment',
      targetId: commentId
    });
    if (deleted) {
      await Comment.updateOne({ _id: commentId, likesCount: { $gt: 0 } }, { $inc: { likesCount: -1 } });
    }
    return res.json({ liked: false });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/feed/comments/:commentId
router.delete('/comments/:commentId', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const commentId = cleanString(req.params.commentId, 64);
    if (!mongoose.isValidObjectId(commentId)) return res.status(404).json({ error: 'Comment not found.' });
    const comment = await Comment.findOne({ _id: commentId }).lean();
    if (!comment) return res.status(404).json({ error: 'Comment not found.' });

    let isParentOwner = false;
    if (comment.authorId !== req.userId && mongoose.isValidObjectId(comment.parentId)) {
      if (comment.parentType === 'post') {
        const parentPost = await Post.findOne({ _id: comment.parentId }).select('authorId').lean();
        isParentOwner = Boolean(parentPost && parentPost.authorId === req.userId);
      } else if (comment.parentType === 'video') {
        const parentVideo = await VideoReel.findOne({ _id: comment.parentId }).select('authorId').lean();
        isParentOwner = Boolean(parentVideo && parentVideo.authorId === req.userId);
      }
    }

    if (comment.authorId !== req.userId && !isParentOwner) {
      return res.status(403).json({ error: 'You can only delete your own comments.' });
    }

    const parentDecrement =
      comment.parentType === 'video' && mongoose.isValidObjectId(comment.parentId)
        ? VideoReel.updateOne({ _id: comment.parentId, commentsCount: { $gt: 0 } }, { $inc: { commentsCount: -1 } })
        : mongoose.isValidObjectId(comment.parentId)
          ? Post.updateOne({ _id: comment.parentId, commentsCount: { $gt: 0 } }, { $inc: { commentsCount: -1 } })
          : Promise.resolve();

    await Promise.all([
      Comment.deleteOne({ _id: commentId }),
      UserLike.deleteMany({ targetType: 'comment', targetId: commentId }),
      parentDecrement
    ]);

    return res.json({ ok: true, deletedCommentId: commentId });
  } catch (err) {
    return next(err);
  }
});

// GET /api/feed/me/preferences
router.get('/me/preferences', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const [likes, hidden, follows, saved] = await Promise.all([
      UserLike.find({ userId: req.userId }).select('targetType targetId').lean(),
      HiddenPost.find({ userId: req.userId }).select('targetId').lean(),
      UserFollow.find({ userId: req.userId }).select('targetUserId').lean(),
      SavedPost.find({ userId: req.userId }).select('postId').lean()
    ]);
    return res.json({
      likedPostIds: likes.filter((l) => l.targetType === 'post').map((l) => l.targetId),
      likedVideoIds: likes.filter((l) => l.targetType === 'video').map((l) => l.targetId),
      likedCommentIds: likes.filter((l) => l.targetType === 'comment').map((l) => l.targetId),
      hiddenPostIds: hidden.map((h) => h.targetId),
      savedPostIds: saved.map((s) => s.postId),
      followingIds: follows.map((f) => f.targetUserId)
    });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
