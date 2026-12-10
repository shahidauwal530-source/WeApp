const express = require('express');
const mongoose = require('mongoose');
const {
  User,
  Post,
  Reel,
  Comment,
  Report,
  UserLike,
  HiddenPost,
  SavedPost,
  serializeEntity
} = require('../models');
const { requireDatabase } = require('../config/db');
const { destroyCloudinaryMedia } = require('../config/cloudinary');
const { verifyFirebaseToken } = require('../middleware/auth');
const {
  cleanString,
  sanitizeHttpsMediaUrl,
  rejectSuspiciousPayload
} = require('../middleware/sanitize');
const { postRateLimiter, commentRateLimiter } = require('../middleware/rateLimiters');
const { getBlockedAndMutedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const { sendFCM } = require('../utils/fcm');

const router = express.Router();
const commentsRouter = express.Router();

async function resolveCallerProfile(uid) {
  return User.findOne({
    $or: [{ firebaseUid: uid }, { userId: uid }],
    accountStatus: { $ne: 'deleted' }
  }).lean();
}

function getPostAuthorUid(post) {
  return post.authorUid || post.authorId || '';
}

function formatPost(doc) {
  const out = serializeEntity(doc);
  out.authorUid = out.authorUid || out.authorId || '';
  out.text = out.text || out.content || '';
  out.content = out.content || out.text || '';
  if (!Array.isArray(out.images) || out.images.length === 0) {
    out.images = out.mediaUrl ? [out.mediaUrl] : [];
  }
  if (!Array.isArray(out.likes)) out.likes = [];
  return out;
}

// POST /api/posts
router.post('/', requireDatabase, verifyFirebaseToken, postRateLimiter, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['text', 'content', 'category'],
        routeName: 'posts/create'
      })
    ) {
      return;
    }

    const uid = req.user.uid;
    const caller = await resolveCallerProfile(uid);
    const text = cleanString(req.body.text ?? req.body.content, 5000);
    const rawImages = Array.isArray(req.body.images) ? req.body.images.slice(0, 10) : [];
    const images = [];
    for (const rawUrl of rawImages) {
      const safe = sanitizeHttpsMediaUrl(rawUrl, { allowDataImage: true, maxLen: 2000 });
      if (!safe) {
        return res.status(400).json({ error: 'All post images must be valid HTTPS Cloudinary or image URLs.' });
      }
      images.push(safe);
    }

    if (!text && images.length === 0) {
      return res.status(400).json({ error: 'Post text or at least one image is required.' });
    }

    const authorName =
      caller?.name || caller?.displayName || caller?.username || req.user.name || 'WeApp User';
    const doc = await Post.create({
      authorUid: caller?.firebaseUid || uid,
      authorId: caller?.userId || uid,
      authorName,
      authorCity: caller?.city || 'Global',
      authorCountryCode: caller?.countryCode || 'US',
      authorCountryFlag: caller?.countryFlag || '🇺🇸',
      authorPlan: caller?.plan || (caller?.isPRO ? 'PRO' : 'FREE'),
      text,
      content: text,
      images,
      mediaUrl: images[0] || '',
      mediaType: images.length > 0 ? 'image' : 'none',
      category: cleanString(req.body.category, 40, 'Social') || 'Social',
      postPrivacy: caller?.privacy?.whoCanSeePosts || caller?.privacyPosts || 'Everyone',
      visibility: 'public',
      likes: [],
      likesCount: 0,
      commentsCount: 0
    });

    if (caller) {
      await User.updateOne({ _id: caller._id }, { $inc: { postsCount: 1 } });
    }

    return res.status(201).json({ post: formatPost(doc.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// GET /api/posts/feed
router.get('/feed', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const uid = req.user.uid;
    const rawPage = Number.parseInt(String(req.query.page || '1'), 10);
    const rawLimit = Number.parseInt(String(req.query.limit || '15'), 10);
    const page = Number.isFinite(rawPage) && rawPage > 0 ? rawPage : 1;
    const limit = Number.isFinite(rawLimit) ? Math.min(Math.max(rawLimit, 1), 50) : 15;
    const skip = (page - 1) * limit;
    const countryFilter = cleanString(req.query.country, 60);

    const [excludedUsers, caller, hiddenDocs] = await Promise.all([
      getBlockedAndMutedUserIdsFor(uid),
      resolveCallerProfile(uid),
      HiddenPost.find({ userId: uid }).select('targetId').lean()
    ]);

    const excludedList = Array.from(excludedUsers);
    const hiddenIds = new Set([
      ...(Array.isArray(caller?.hiddenPosts) ? caller.hiddenPosts : []),
      ...hiddenDocs.map((h) => h.targetId)
    ]);

    const query = { visibility: 'public' };
    if (excludedList.length > 0) {
      query.$and = [
        { authorUid: { $nin: excludedList } },
        { authorId: { $nin: excludedList } }
      ];
    }
    const validHiddenObjIds = Array.from(hiddenIds).filter((id) => mongoose.isValidObjectId(id));
    if (validHiddenObjIds.length > 0) {
      query._id = { $nin: validHiddenObjIds };
    }
    if (countryFilter) {
      query.$or = [
        { authorCountryCode: countryFilter.toUpperCase() },
        { authorCity: countryFilter }
      ];
    }

    const docs = await Post.find(query)
      .sort({ createdAt: -1 })
      .skip(skip)
      .limit(limit + 1)
      .lean();
    const hasMore = docs.length > limit;
    const pageDocs = hasMore ? docs.slice(0, limit) : docs;

    return res.json({
      posts: pageDocs.map(formatPost),
      page,
      limit,
      hasMore
    });
  } catch (err) {
    return next(err);
  }
});

// GET /api/posts/:id
router.get('/:id', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Post not found.' });
    const post = await Post.findOne({ _id: id, visibility: 'public' }).lean();
    if (!post) return res.status(404).json({ error: 'Post not found.' });
    if (await areUsersBlocked(req.user.uid, getPostAuthorUid(post))) {
      return res.status(403).json({ error: 'Not authorized to view this post.' });
    }
    return res.json({ post: formatPost(post) });
  } catch (err) {
    return next(err);
  }
});

// PUT /api/posts/:id
router.put('/:id', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['text', 'content'],
        routeName: 'posts/update'
      })
    ) {
      return;
    }
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Post not found.' });
    const post = await Post.findOne({ _id: id, visibility: 'public' });
    if (!post) return res.status(404).json({ error: 'Post not found.' });

    const caller = await resolveCallerProfile(req.user.uid);
    const callerIds = new Set([req.user.uid, caller?.userId, caller?.firebaseUid].filter(Boolean));
    if (!callerIds.has(post.authorUid) && !callerIds.has(post.authorId)) {
      return res.status(403).json({ error: 'Only the author can edit this post.' });
    }

    const nextText = cleanString(req.body.text ?? req.body.content, 5000);
    const hasMedia = (Array.isArray(post.images) && post.images.length > 0) || Boolean(post.mediaUrl);
    if (!nextText && !hasMedia) {
      return res.status(400).json({ error: 'Post caption cannot be empty.' });
    }

    post.text = nextText;
    post.content = nextText;
    await post.save();
    return res.json({ post: formatPost(post.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/posts/:id
router.delete('/:id', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Post not found.' });
    const post = await Post.findOne({ _id: id });
    if (!post) return res.status(404).json({ error: 'Post not found.' });

    const caller = await resolveCallerProfile(req.user.uid);
    const callerIds = new Set([req.user.uid, caller?.userId, caller?.firebaseUid].filter(Boolean));
    if (!callerIds.has(post.authorUid) && !callerIds.has(post.authorId)) {
      return res.status(403).json({ error: 'Only the author can delete this post.' });
    }

    const mediaUrls = Array.from(
      new Set([
        ...(Array.isArray(post.images) ? post.images : []),
        ...(post.mediaUrl ? [post.mediaUrl] : [])
      ])
    );

    await Promise.all([
      Post.deleteOne({ _id: id }),
      Comment.deleteMany({ $or: [{ postId: id }, { parentType: 'post', parentId: id }] }),
      UserLike.deleteMany({ targetType: 'post', targetId: id }),
      SavedPost.deleteMany({ postId: id }),
      HiddenPost.deleteMany({ targetId: id }),
      ...(caller ? [User.updateOne({ _id: caller._id, postsCount: { $gt: 0 } }, { $inc: { postsCount: -1 } })] : []),
      ...mediaUrls.map((url) => destroyCloudinaryMedia(url, post.mediaType === 'video' ? 'video' : 'image'))
    ]);

    return res.json({ ok: true, deletedPostId: id });
  } catch (err) {
    return next(err);
  }
});

// POST /api/posts/:id/like (toggle)
router.post('/:id/like', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Post not found.' });
    const post = await Post.findOne({ _id: id, visibility: 'public' });
    if (!post) return res.status(404).json({ error: 'Post not found.' });

    const uid = req.user.uid;
    const authorUid = getPostAuthorUid(post);
    if (await areUsersBlocked(uid, authorUid)) {
      return res.status(403).json({ error: 'Action not allowed.' });
    }

    const likes = Array.isArray(post.likes) ? post.likes : [];
    const alreadyLiked = likes.includes(uid);

    if (alreadyLiked) {
      await Promise.all([
        Post.updateOne(
          { _id: id },
          { $pull: { likes: uid }, $inc: { likesCount: -1 } }
        ),
        UserLike.deleteOne({ userId: uid, targetType: 'post', targetId: id })
      ]);
      await Post.updateOne({ _id: id, likesCount: { $lt: 0 } }, { $set: { likesCount: 0 } });
      return res.json({ liked: false });
    }

    await Promise.all([
      Post.updateOne(
        { _id: id },
        { $addToSet: { likes: uid }, $inc: { likesCount: 1 } }
      ),
      UserLike.findOneAndUpdate(
        { userId: uid, targetType: 'post', targetId: id },
        { $setOnInsert: { userId: uid, targetType: 'post', targetId: id } },
        { upsert: true }
      )
    ]);

    const caller = await resolveCallerProfile(uid);
    const actorName = caller?.name || caller?.displayName || caller?.username || req.user.name || 'Someone';
    await sendFCM(authorUid, 'New Like', `${actorName} ya yi Like`, {
      type: 'like',
      postId: id,
      senderUid: uid,
      senderName: actorName
    });

    return res.json({ liked: true });
  } catch (err) {
    return next(err);
  }
});

// POST /api/posts/:id/save (toggle)
router.post('/:id/save', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Post not found.' });
    const post = await Post.findOne({ _id: id, visibility: 'public' }).select('authorUid authorId').lean();
    if (!post) return res.status(404).json({ error: 'Post not found.' });

    const uid = req.user.uid;
    if (await areUsersBlocked(uid, getPostAuthorUid(post))) {
      return res.status(403).json({ error: 'Action not allowed.' });
    }

    const caller = await resolveCallerProfile(uid);
    const isSaved = caller && Array.isArray(caller.savedPosts) && caller.savedPosts.some((p) => String(p) === id);

    if (isSaved) {
      await Promise.all([
        caller ? User.updateOne({ _id: caller._id }, { $pull: { savedPosts: post._id || id } }) : Promise.resolve(),
        SavedPost.deleteOne({ userId: caller?.userId || uid, postId: id })
      ]);
      return res.json({ saved: false });
    }

    await Promise.all([
      caller ? User.updateOne({ _id: caller._id }, { $addToSet: { savedPosts: id } }) : Promise.resolve(),
      SavedPost.findOneAndUpdate(
        { userId: caller?.userId || uid, postId: id },
        { $setOnInsert: { userId: caller?.userId || uid, postId: id } },
        { upsert: true }
      )
    ]);

    return res.json({ saved: true });
  } catch (err) {
    return next(err);
  }
});

// POST /api/posts/:id/hide
router.post('/:id/hide', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Post not found.' });
    const uid = req.user.uid;
    const caller = await resolveCallerProfile(uid);

    await Promise.all([
      caller ? User.updateOne({ _id: caller._id }, { $addToSet: { hiddenPosts: id } }) : Promise.resolve(),
      HiddenPost.findOneAndUpdate(
        { userId: uid, targetId: id },
        { $setOnInsert: { userId: uid, targetId: id } },
        { upsert: true }
      )
    ]);

    return res.json({ hidden: true, postId: id });
  } catch (err) {
    return next(err);
  }
});

// POST /api/posts/:id/report
router.post('/:id/report', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['reason', 'details'],
        routeName: 'posts/report'
      })
    ) {
      return;
    }
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Post not found.' });
    const post = await Post.findOne({ _id: id }).select('authorUid authorId').lean();
    if (!post) return res.status(404).json({ error: 'Post not found.' });

    const reason = cleanString(req.body.reason, 120, 'Spam') || 'Spam';
    const details = cleanString(req.body.details, 500);

    const report = await Report.create({
      reporterUid: req.user.uid,
      reporterId: req.user.uid,
      reportedUid: getPostAuthorUid(post),
      postId: id,
      targetType: 'post',
      targetId: id,
      type: 'post',
      reason,
      details
    });

    return res.status(201).json({ ok: true, reportId: String(report._id) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/posts/:id/comment
router.post('/:id/comment', requireDatabase, verifyFirebaseToken, commentRateLimiter, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['text'], routeName: 'posts/comment' })) {
      return;
    }
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Post not found.' });
    const post = await Post.findOne({ _id: id, visibility: 'public' }).select('authorUid authorId').lean();
    if (!post) return res.status(404).json({ error: 'Post not found.' });

    const uid = req.user.uid;
    const authorUid = getPostAuthorUid(post);
    if (await areUsersBlocked(uid, authorUid)) {
      return res.status(403).json({ error: 'You cannot comment on this post.' });
    }

    const text = cleanString(req.body.text, 1000);
    if (!text) return res.status(400).json({ error: 'Comment text is required.' });

    const caller = await resolveCallerProfile(uid);
    const actorName = caller?.name || caller?.displayName || caller?.username || req.user.name || 'Someone';

    const doc = await Comment.create({
      postId: id,
      parentType: 'post',
      parentId: id,
      authorUid: caller?.firebaseUid || uid,
      authorId: caller?.userId || uid,
      authorName: actorName,
      text,
      likes: [],
      likesCount: 0,
      visibility: 'public'
    });
    await Post.updateOne({ _id: id }, { $inc: { commentsCount: 1 } });

    await sendFCM(authorUid, 'New Comment', `${actorName} ya yi Comment`, {
      type: 'comment',
      postId: id,
      senderUid: uid,
      senderName: actorName
    });

    return res.status(201).json({ comment: serializeEntity(doc.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// GET /api/posts/:id/comments
router.get('/:id/comments', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Post not found.' });
    const post = await Post.findOne({ _id: id, visibility: 'public' }).select('authorUid authorId').lean();
    if (!post) return res.status(404).json({ error: 'Post not found.' });
    if (await areUsersBlocked(req.user.uid, getPostAuthorUid(post))) {
      return res.status(403).json({ error: 'Not authorized to view this post.' });
    }

    const excludedUsers = Array.from(await getBlockedAndMutedUserIdsFor(req.user.uid));
    const query = {
      $or: [{ postId: id }, { parentType: 'post', parentId: id }],
      visibility: 'public'
    };
    if (excludedUsers.length > 0) {
      query.$and = [
        { authorUid: { $nin: excludedUsers } },
        { authorId: { $nin: excludedUsers } }
      ];
    }

    const docs = await Comment.find(query).sort({ createdAt: 1 }).limit(100).lean();
    return res.json({ comments: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/comments/:id
commentsRouter.delete('/:id', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Comment not found.' });
    const comment = await Comment.findOne({ _id: id }).lean();
    if (!comment) return res.status(404).json({ error: 'Comment not found.' });

    const caller = await resolveCallerProfile(req.user.uid);
    const callerIds = new Set([req.user.uid, caller?.userId, caller?.firebaseUid].filter(Boolean));
    let isAuthorized = callerIds.has(comment.authorUid) || callerIds.has(comment.authorId);

    const parentId = comment.postId || comment.reelId || comment.parentId;
    const isReel = comment.parentType === 'video' || comment.parentType === 'reel' || Boolean(comment.reelId);

    if (!isAuthorized && mongoose.isValidObjectId(parentId)) {
      if (isReel) {
        const reel = await Reel.findOne({ _id: parentId }).select('authorUid authorId').lean();
        isAuthorized = Boolean(reel && (callerIds.has(reel.authorUid) || callerIds.has(reel.authorId)));
      } else {
        const post = await Post.findOne({ _id: parentId }).select('authorUid authorId').lean();
        isAuthorized = Boolean(post && (callerIds.has(post.authorUid) || callerIds.has(post.authorId)));
      }
    }

    if (!isAuthorized) {
      return res.status(403).json({ error: 'Only the comment author or post owner can delete this comment.' });
    }

    const decParent = mongoose.isValidObjectId(parentId)
      ? isReel
        ? Reel.updateOne({ _id: parentId, commentsCount: { $gt: 0 } }, { $inc: { commentsCount: -1 } })
        : Post.updateOne({ _id: parentId, commentsCount: { $gt: 0 } }, { $inc: { commentsCount: -1 } })
      : Promise.resolve();

    await Promise.all([
      Comment.deleteOne({ _id: id }),
      UserLike.deleteMany({ targetType: 'comment', targetId: id }),
      decParent
    ]);

    return res.json({ ok: true, deletedCommentId: id });
  } catch (err) {
    return next(err);
  }
});

// POST /api/comments/:id/like (toggle)
commentsRouter.post('/:id/like', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Comment not found.' });
    const comment = await Comment.findOne({ _id: id, visibility: 'public' });
    if (!comment) return res.status(404).json({ error: 'Comment not found.' });

    const uid = req.user.uid;
    if (await areUsersBlocked(uid, comment.authorUid || comment.authorId)) {
      return res.status(403).json({ error: 'Action not allowed.' });
    }

    const alreadyLiked = Array.isArray(comment.likes) && comment.likes.includes(uid);
    if (alreadyLiked) {
      await Promise.all([
        Comment.updateOne({ _id: id }, { $pull: { likes: uid }, $inc: { likesCount: -1 } }),
        UserLike.deleteOne({ userId: uid, targetType: 'comment', targetId: id })
      ]);
      await Comment.updateOne({ _id: id, likesCount: { $lt: 0 } }, { $set: { likesCount: 0 } });
      return res.json({ liked: false });
    }

    await Promise.all([
      Comment.updateOne({ _id: id }, { $addToSet: { likes: uid }, $inc: { likesCount: 1 } }),
      UserLike.findOneAndUpdate(
        { userId: uid, targetType: 'comment', targetId: id },
        { $setOnInsert: { userId: uid, targetType: 'comment', targetId: id } },
        { upsert: true }
      )
    ]);

    return res.json({ liked: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
module.exports.commentsRouter = commentsRouter;
