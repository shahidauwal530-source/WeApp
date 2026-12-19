const express = require('express');
const {
  User,
  Story,
  Post,
  Comment,
  UserLike,
  UserFollow,
  HiddenPost,
  SavedPost,
  Friendship,
  ContentReport,
  serializeEntity
} = require('../models');
const { requireAuth, requireEmailVerified } = require('../middleware/auth');
const { postRateLimiter, commentRateLimiter } = require('../middleware/rateLimiters');
const {
  cleanString,
  cleanInt,
  sanitizeHttpsMediaUrl,
  rejectSuspiciousPayload
} = require('../middleware/sanitize');
const { getBlockedAndMutedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const { detectBadLanguage, normalizePostPrivacy } = require('../utils/moderation');
const { destroyCloudinaryMedia } = require('../config/cloudinary');
const { notifyUser } = require('../services/notificationService');

const router = express.Router();

function serializePost(doc) {
  return serializeEntity(doc, (base, raw) => {
    base.content = raw.content || raw.text || '';
    base.mediaUrl = raw.mediaUrl || (Array.isArray(raw.images) && raw.images[0]) || '';
    base.mediaType = raw.mediaType || (base.mediaUrl ? 'image' : 'none');
    base.postPrivacy = normalizePostPrivacy(raw.privacy || raw.postPrivacy || 'Public');
    base.privacy = base.postPrivacy;
  });
}

function canUserViewPost(post, viewerId, friendIds) {
  if (!post) return false;
  if (post.authorId === viewerId) return true;
  if (post.moderationStatus && post.moderationStatus !== 'active') return false;
  if (post.visibility && post.visibility !== 'public') return false;

  const privacy = normalizePostPrivacy(post.privacy || post.postPrivacy || 'Public');
  if (privacy === 'Only Me') return false;
  if (privacy === 'Friends Only') return friendIds.has(post.authorId);
  return true;
}

function buildWeightedFeed(visiblePosts, friendIds, followingIds) {
  const friendsBucket = [];
  const followedBucket = [];
  const otherBucket = [];

  for (const post of visiblePosts) {
    if (friendIds.has(post.authorId)) {
      friendsBucket.push(post);
    } else if (followingIds.has(post.authorId)) {
      followedBucket.push(post);
    } else {
      otherBucket.push(post);
    }
  }

  const trendingBucket = [...visiblePosts].sort((a, b) => {
    const scoreA = (a.likesCount || 0) + (a.commentsCount || 0) * 2 + (a.sharesCount || 0) * 3;
    const scoreB = (b.likesCount || 0) + (b.commentsCount || 0) * 2 + (b.sharesCount || 0) * 3;
    return scoreB - scoreA;
  });

  // 70% Friends, 20% Followed/Interested, 10% Trending weighted cadence (7-2-1 cycle)
  const ordered = [];
  const seen = new Set();
  let fi = 0;
  let fli = 0;
  let ti = 0;
  let oi = 0;

  const takeNext = (list, idxObj) => {
    while (idxObj.i < list.length) {
      const candidate = list[idxObj.i++];
      const id = String(candidate._id || candidate.id || '');
      if (id && !seen.has(id)) {
        seen.add(id);
        ordered.push(candidate);
        return true;
      }
    }
    return false;
  };

  const fIdx = { i: fi };
  const flIdx = { i: fli };
  const tIdx = { i: ti };
  const oIdx = { i: oi };

  while (seen.size < visiblePosts.length) {
    let addedInCycle = false;
    for (let c = 0; c < 7; c++) {
      if (takeNext(friendsBucket, fIdx)) addedInCycle = true;
    }
    for (let c = 0; c < 2; c++) {
      if (takeNext(followedBucket, flIdx)) addedInCycle = true;
    }
    if (takeNext(trendingBucket, tIdx)) addedInCycle = true;

    if (!addedInCycle) {
      if (!takeNext(otherBucket, oIdx) && !takeNext(friendsBucket, fIdx) && !takeNext(followedBucket, flIdx)) {
        break;
      }
    }
  }

  return ordered;
}

router.get('/stories', requireAuth, async (req, res, next) => {
  try {
    const blockedOrMuted = await getBlockedAndMutedUserIdsFor(req.userId);
    const docs = await Story.find({ visibility: 'public' }).sort({ createdAt: -1 }).limit(60).lean();
    const stories = docs.filter((s) => !blockedOrMuted.has(s.authorId)).map((s) => serializeEntity(s));
    return res.json({ stories });
  } catch (err) {
    return next(err);
  }
});

router.post('/stories', requireAuth, requireEmailVerified, postRateLimiter, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['caption'], routeName: 'create_story' })) {
      return;
    }
    const caption = cleanString(req.body.caption, 200);
    if (!caption) return res.status(400).json({ error: 'Story caption is required.' });
    const accentStyle = cleanString(req.body.accentStyle, 30, 'purple');

    const created = await Story.create({
      authorId: req.userId,
      authorName: req.user.displayName,
      authorCity: req.user.city || 'Global',
      caption,
      accentStyle,
      visibility: 'public'
    });
    return res.status(201).json({ story: serializeEntity(created.toObject()) });
  } catch (err) {
    return next(err);
  }
});

router.get('/posts', requireAuth, async (req, res, next) => {
  try {
    const page = cleanInt(req.query.page, 1, 500, 1);
    const limit = cleanInt(req.query.limit, 1, 50, 10);
    const skip = (page - 1) * limit;

    const [blockedOrMuted, hiddenDocs, friendships, follows] = await Promise.all([
      getBlockedAndMutedUserIdsFor(req.userId),
      HiddenPost.find({ userId: req.userId }).select('targetId').lean(),
      Friendship.find({ userIds: req.userId }).select('userIds').lean(),
      UserFollow.find({ userId: req.userId }).select('targetUserId').lean()
    ]);

    const friendIds = new Set();
    for (const fs of friendships) {
      for (const id of fs.userIds || []) {
        if (id && id !== req.userId) friendIds.add(id);
      }
    }
    const followingIds = new Set(follows.map((f) => f.targetUserId).filter(Boolean));
    const excludedAuthors = Array.from(blockedOrMuted);
    const hiddenIds = hiddenDocs.map((h) => h.targetId).filter(Boolean);

    const filter = {
      visibility: 'public',
      moderationStatus: { $in: ['active', undefined, null] },
      ...(excludedAuthors.length > 0 ? { authorId: { $nin: excludedAuthors } } : {}),
      ...(hiddenIds.length > 0 ? { _id: { $nin: hiddenIds } } : {})
    };

    const candidateDocs = await Post.find(filter)
      .sort({ createdAt: -1 })
      .limit(200)
      .lean();

    const visibleDocs = candidateDocs.filter((p) => canUserViewPost(p, req.userId, friendIds));
    const rankedDocs = buildWeightedFeed(visibleDocs, friendIds, followingIds);
    const pageSlice = rankedDocs.slice(skip, skip + limit);
    const hasMore = rankedDocs.length > skip + limit;

    return res.json({ posts: pageSlice.map(serializePost), page, limit, hasMore });
  } catch (err) {
    return next(err);
  }
});

router.post('/posts', requireAuth, requireEmailVerified, postRateLimiter, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['content', 'category'], routeName: 'create_post' })) {
      return;
    }

    // Rate Limit: New accounts (< 24 hours old) max 5 posts per day
    const createdAtMs = req.user.createdAt ? new Date(req.user.createdAt).getTime() : 0;
    const isNewAccount = createdAtMs > 0 && Date.now() - createdAtMs < 24 * 60 * 60 * 1000;
    if (isNewAccount) {
      const dayCutoff = new Date(Date.now() - 24 * 60 * 60 * 1000);
      const recentCount = await Post.countDocuments({
        authorId: req.userId,
        createdAt: { $gte: dayCutoff }
      });
      if (recentCount >= 5) {
        return res.status(429).json({
          error: 'New accounts are limited to 5 posts per day. Please try again tomorrow.'
        });
      }
    }

    const content = cleanString(req.body.content, 5000);
    const mediaType = ['none', 'image', 'video'].includes(req.body.mediaType) ? req.body.mediaType : 'none';
    const mediaUrl =
      mediaType === 'none'
        ? ''
        : sanitizeHttpsMediaUrl(req.body.mediaUrl, { allowDataImage: false, maxLen: 2000 });

    if (mediaType !== 'none' && !mediaUrl) {
      return res.status(400).json({ error: 'Media must be uploaded to Cloudinary before creating post.' });
    }
    if (!content && !mediaUrl) {
      return res.status(400).json({ error: 'Post content or media is required.' });
    }

    const privacy = normalizePostPrivacy(req.body.privacy || req.body.postPrivacy || req.user.privacyPosts || 'Public');
    const modCheck = detectBadLanguage(content);

    const created = await Post.create({
      authorUid: req.user.firebaseUid || req.userId,
      authorId: req.userId,
      authorName: req.user.displayName,
      authorPhotoUrl: req.user.photoUrl || req.user.photoURL || '',
      authorCity: req.user.city || 'Global',
      authorCountryCode: req.user.countryCode || 'US',
      authorCountryFlag: req.user.countryFlag || '🇺🇸',
      authorPlan: req.user.plan || 'FREE',
      text: content,
      content,
      images: mediaType === 'image' && mediaUrl ? [mediaUrl] : [],
      mediaUrl,
      mediaType,
      category: cleanString(req.body.category, 40, 'Social'),
      postPrivacy: privacy,
      privacy,
      visibility: modCheck.flagged ? 'hidden' : 'public',
      moderationStatus: modCheck.flagged ? 'hidden_moderation' : 'active',
      moderationReason: modCheck.flagged ? `Flagged terms: ${modCheck.matchedTerms.join(', ')}` : ''
    });

    if (modCheck.flagged) {
      await ContentReport.create({
        reporterId: 'system_moderator',
        targetType: 'post',
        targetId: String(created._id),
        reason: 'Prohibited Language (Hausa/English Filter)',
        details: `Auto-hidden post by ${req.user.username || req.userId}. Matched: ${modCheck.matchedTerms.join(', ')}`
      }).catch(() => {});
      return res.status(201).json({
        post: serializePost(created.toObject()),
        moderated: true,
        message: 'Post held for moderation review.'
      });
    }

    await User.updateOne({ userId: req.userId }, { $inc: { postsCount: 1, rankPoints: 2 } });

    return res.status(201).json({ post: serializePost(created.toObject()) });
  } catch (err) {
    return next(err);
  }
});

router.put('/posts/:postId', requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['content'], routeName: 'update_post' })) {
      return;
    }
    const postId = cleanString(req.params.postId, 64);
    const content = cleanString(req.body.content, 5000);
    if (!content) return res.status(400).json({ error: 'Post content cannot be empty.' });

    const post = await Post.findById(postId);
    if (!post) return res.status(404).json({ error: 'Post not found.' });
    if (post.authorId !== req.userId) {
      return res.status(403).json({ error: 'You can only edit your own posts.' });
    }

    post.content = content;
    post.text = content;
    if (req.body.privacy || req.body.postPrivacy) {
      const nextPrivacy = normalizePostPrivacy(req.body.privacy || req.body.postPrivacy);
      post.privacy = nextPrivacy;
      post.postPrivacy = nextPrivacy;
    }
    await post.save();
    return res.json({ post: serializePost(post.toObject()) });
  } catch (err) {
    return next(err);
  }
});

router.delete('/posts/:postId', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    const post = await Post.findById(postId);
    if (!post) return res.status(404).json({ error: 'Post not found.' });
    if (post.authorId !== req.userId) {
      return res.status(403).json({ error: 'You can only delete your own posts.' });
    }

    if (post.mediaUrl) {
      destroyCloudinaryMedia(post.mediaUrl, post.mediaType === 'video' ? 'video' : 'image').catch(() => {});
    }

    await Promise.all([
      Post.deleteOne({ _id: post._id }),
      Comment.deleteMany({ parentType: 'post', parentId: postId }),
      UserLike.deleteMany({ targetType: 'post', targetId: postId }),
      SavedPost.deleteMany({ postId }),
      User.updateOne({ userId: req.userId, postsCount: { $gt: 0 } }, { $inc: { postsCount: -1 } })
    ]);

    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/posts/:postId/save', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    const exists = await Post.exists({ _id: postId });
    if (!exists) return res.status(404).json({ error: 'Post not found.' });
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

router.delete('/posts/:postId/save', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    await SavedPost.deleteOne({ userId: req.userId, postId });
    return res.json({ saved: false });
  } catch (err) {
    return next(err);
  }
});

router.get('/saved', requireAuth, async (req, res, next) => {
  try {
    const savedDocs = await SavedPost.find({ userId: req.userId }).sort({ createdAt: -1 }).limit(100).lean();
    const ids = savedDocs.map((s) => s.postId).filter(Boolean);
    if (ids.length === 0) return res.json({ posts: [] });
    const blockedOrMuted = await getBlockedAndMutedUserIdsFor(req.userId);
    const docs = await Post.find({ _id: { $in: ids }, visibility: 'public' }).lean();
    const byId = new Map(docs.map((d) => [String(d._id), d]));
    const posts = ids
      .map((id) => byId.get(id))
      .filter((d) => d && !blockedOrMuted.has(d.authorId))
      .map(serializePost);
    return res.json({ posts });
  } catch (err) {
    return next(err);
  }
});

router.post('/posts/:postId/like', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    const post = await Post.findById(postId).lean();
    if (!post) return res.status(404).json({ error: 'Post not found.' });
    if (await areUsersBlocked(req.userId, post.authorId)) {
      return res.status(403).json({ error: 'Cannot interact with blocked user content.' });
    }

    const inserted = await UserLike.updateOne(
      { userId: req.userId, targetType: 'post', targetId: postId },
      { $setOnInsert: { userId: req.userId, targetType: 'post', targetId: postId } },
      { upsert: true }
    );

    if (inserted.upsertedCount > 0) {
      await Post.updateOne({ _id: postId }, { $inc: { likesCount: 1 } });
      await notifyUser({
        receiverId: post.authorId,
        actorId: req.userId,
        actorName: req.user.displayName,
        notifType: 'like',
        title: `${req.user.displayName} liked your post`,
        body: (post.content || 'View your post on WeApp').slice(0, 80),
        targetId: postId
      });
    }
    return res.json({ liked: true });
  } catch (err) {
    return next(err);
  }
});

router.delete('/posts/:postId/like', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    const deleted = await UserLike.findOneAndDelete({ userId: req.userId, targetType: 'post', targetId: postId });
    if (deleted) {
      await Post.updateOne({ _id: postId, likesCount: { $gt: 0 } }, { $inc: { likesCount: -1 } });
    }
    return res.json({ liked: false });
  } catch (err) {
    return next(err);
  }
});

router.get('/posts/:postId/comments', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    const blockedOrMuted = await getBlockedAndMutedUserIdsFor(req.userId);
    const docs = await Comment.find({ parentType: 'post', parentId: postId })
      .sort({ createdAt: 1 })
      .limit(200)
      .lean();
    const comments = docs.filter((c) => !blockedOrMuted.has(c.authorId)).map((c) => serializeEntity(c));
    return res.json({ comments });
  } catch (err) {
    return next(err);
  }
});

router.post('/posts/:postId/comments', requireAuth, commentRateLimiter, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['text'], routeName: 'post_comment' })) {
      return;
    }
    const postId = cleanString(req.params.postId, 64);
    const text = cleanString(req.body.text, 1000);
    if (!text) return res.status(400).json({ error: 'Comment text is required.' });

    const post = await Post.findById(postId).lean();
    if (!post) return res.status(404).json({ error: 'Post not found.' });
    if (await areUsersBlocked(req.userId, post.authorId)) {
      return res.status(403).json({ error: 'Cannot comment on blocked user post.' });
    }

    const created = await Comment.create({
      parentType: 'post',
      parentId: postId,
      authorId: req.userId,
      authorName: req.user.displayName,
      text
    });
    await Post.updateOne({ _id: postId }, { $inc: { commentsCount: 1 } });

    await notifyUser({
      receiverId: post.authorId,
      actorId: req.userId,
      actorName: req.user.displayName,
      notifType: 'comment',
      title: `${req.user.displayName} commented on your post`,
      body: text.slice(0, 90),
      targetId: postId
    });

    return res.status(201).json({ comment: serializeEntity(created.toObject()) });
  } catch (err) {
    return next(err);
  }
});

router.post('/comments/:commentId/like', requireAuth, async (req, res, next) => {
  try {
    const commentId = cleanString(req.params.commentId, 64);
    const comment = await Comment.findById(commentId).lean();
    if (!comment) return res.status(404).json({ error: 'Comment not found.' });

    const inserted = await UserLike.updateOne(
      { userId: req.userId, targetType: 'comment', targetId: commentId },
      { $setOnInsert: { userId: req.userId, targetType: 'comment', targetId: commentId } },
      { upsert: true }
    );
    if (inserted.upsertedCount > 0) {
      await Comment.updateOne({ _id: commentId }, { $inc: { likesCount: 1 } });
    }
    return res.json({ liked: true });
  } catch (err) {
    return next(err);
  }
});

router.delete('/comments/:commentId/like', requireAuth, async (req, res, next) => {
  try {
    const commentId = cleanString(req.params.commentId, 64);
    const deleted = await UserLike.findOneAndDelete({ userId: req.userId, targetType: 'comment', targetId: commentId });
    if (deleted) {
      await Comment.updateOne({ _id: commentId, likesCount: { $gt: 0 } }, { $inc: { likesCount: -1 } });
    }
    return res.json({ liked: false });
  } catch (err) {
    return next(err);
  }
});

router.delete('/comments/:commentId', requireAuth, async (req, res, next) => {
  try {
    const commentId = cleanString(req.params.commentId, 64);
    const comment = await Comment.findById(commentId);
    if (!comment) return res.status(404).json({ error: 'Comment not found.' });
    if (comment.authorId !== req.userId) {
      return res.status(403).json({ error: 'You can only delete your own comments.' });
    }
    await Promise.all([
      Comment.deleteOne({ _id: comment._id }),
      UserLike.deleteMany({ targetType: 'comment', targetId: commentId }),
      comment.parentType === 'post'
        ? Post.updateOne({ _id: comment.parentId, commentsCount: { $gt: 0 } }, { $inc: { commentsCount: -1 } })
        : Promise.resolve()
    ]);
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/posts/:postId/share', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    const post = await Post.findByIdAndUpdate(postId, { $inc: { sharesCount: 1 } }, { new: true }).lean();
    if (!post) return res.status(404).json({ error: 'Post not found.' });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/posts/:postId/hide', requireAuth, async (req, res, next) => {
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

router.get('/me/preferences', requireAuth, async (req, res, next) => {
  try {
    const [likes, hidden, saved, following] = await Promise.all([
      UserLike.find({ userId: req.userId }).select('targetType targetId').lean(),
      HiddenPost.find({ userId: req.userId }).select('targetId').lean(),
      SavedPost.find({ userId: req.userId }).select('postId').lean(),
      UserFollow.find({ userId: req.userId }).select('targetUserId').lean()
    ]);

    return res.json({
      likedPostIds: likes.filter((l) => l.targetType === 'post').map((l) => l.targetId),
      likedVideoIds: likes.filter((l) => l.targetType === 'video').map((l) => l.targetId),
      likedCommentIds: likes.filter((l) => l.targetType === 'comment').map((l) => l.targetId),
      hiddenPostIds: hidden.map((h) => h.targetId),
      savedPostIds: saved.map((s) => s.postId),
      followingIds: following.map((f) => f.targetUserId)
    });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
