const express = require('express');
const mongoose = require('mongoose');
const { User, Reel, Comment, UserLike, serializeEntity } = require('../models');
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

async function resolveCallerProfile(uid) {
  return User.findOne({
    $or: [{ firebaseUid: uid }, { userId: uid }],
    accountStatus: { $ne: 'deleted' }
  }).lean();
}

function getReelAuthorUid(reel) {
  return reel.authorUid || reel.authorId || '';
}

function formatReel(doc) {
  const out = serializeEntity(doc);
  out.authorUid = out.authorUid || out.authorId || '';
  if (!Array.isArray(out.likes)) out.likes = [];
  out.views = Number(out.views || 0);
  return out;
}

// POST /api/reels
router.post('/', requireDatabase, verifyFirebaseToken, postRateLimiter, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['caption', 'title', 'videoUrl', 'thumbnailUrl'],
        routeName: 'reels/create'
      })
    ) {
      return;
    }

    const uid = req.user.uid;
    const videoUrl = sanitizeHttpsMediaUrl(req.body.videoUrl, { allowDataImage: false, maxLen: 1500 });
    if (!videoUrl) {
      return res.status(400).json({ error: 'Valid HTTPS videoUrl is required.' });
    }
    const thumbnailUrl = req.body.thumbnailUrl
      ? sanitizeHttpsMediaUrl(req.body.thumbnailUrl, { allowDataImage: false, maxLen: 1500 })
      : '';
    if (req.body.thumbnailUrl && !thumbnailUrl) {
      return res.status(400).json({ error: 'thumbnailUrl must be a valid HTTPS URL.' });
    }

    const caption = cleanString(req.body.caption, 5000);
    const title = cleanString(req.body.title, 120) || (caption ? caption.slice(0, 80) : 'WeApp Reel');
    const caller = await resolveCallerProfile(uid);
    const authorName =
      caller?.name || caller?.displayName || caller?.username || req.user.name || 'WeApp Creator';

    const doc = await Reel.create({
      authorUid: caller?.firebaseUid || uid,
      authorId: caller?.userId || uid,
      authorName,
      authorPhotoUrl: caller?.photoURL || caller?.photoUrl || req.user.picture || '',
      authorCity: caller?.city || 'Global',
      authorCountryCode: caller?.countryCode || 'US',
      authorCountryFlag: caller?.countryFlag || '🇺🇸',
      title,
      caption,
      videoUrl,
      thumbnailUrl,
      likes: [],
      likesCount: 0,
      commentsCount: 0,
      views: 0,
      visibility: 'public'
    });

    return res.status(201).json({ reel: formatReel(doc.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// GET /api/reels/feed
router.get('/feed', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const uid = req.user.uid;
    const rawPage = Number.parseInt(String(req.query.page || '1'), 10);
    const rawLimit = Number.parseInt(String(req.query.limit || '15'), 10);
    const page = Number.isFinite(rawPage) && rawPage > 0 ? rawPage : 1;
    const limit = Number.isFinite(rawLimit) ? Math.min(Math.max(rawLimit, 1), 50) : 15;
    const skip = (page - 1) * limit;

    const excludedUsers = Array.from(await getBlockedAndMutedUserIdsFor(uid));
    const query = { visibility: 'public' };
    if (excludedUsers.length > 0) {
      query.$and = [
        { authorUid: { $nin: excludedUsers } },
        { authorId: { $nin: excludedUsers } }
      ];
    }

    const docs = await Reel.find(query)
      .sort({ createdAt: -1 })
      .skip(skip)
      .limit(limit + 1)
      .lean();
    const hasMore = docs.length > limit;
    const pageDocs = hasMore ? docs.slice(0, limit) : docs;

    return res.json({
      reels: pageDocs.map(formatReel),
      page,
      limit,
      hasMore
    });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/reels/:id
router.delete('/:id', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Reel not found.' });
    const reel = await Reel.findOne({ _id: id });
    if (!reel) return res.status(404).json({ error: 'Reel not found.' });

    const caller = await resolveCallerProfile(req.user.uid);
    const callerIds = new Set([req.user.uid, caller?.userId, caller?.firebaseUid].filter(Boolean));
    if (!callerIds.has(reel.authorUid) && !callerIds.has(reel.authorId)) {
      return res.status(403).json({ error: 'Only the author can delete this reel.' });
    }

    await Promise.all([
      Reel.deleteOne({ _id: id }),
      Comment.deleteMany({ $or: [{ reelId: id }, { parentType: { $in: ['video', 'reel'] }, parentId: id }] }),
      UserLike.deleteMany({ targetType: 'video', targetId: id }),
      ...(reel.videoUrl ? [destroyCloudinaryMedia(reel.videoUrl, 'video')] : []),
      ...(reel.thumbnailUrl ? [destroyCloudinaryMedia(reel.thumbnailUrl, 'image')] : [])
    ]);

    return res.json({ ok: true, deletedReelId: id });
  } catch (err) {
    return next(err);
  }
});

// POST /api/reels/:id/like (toggle)
router.post('/:id/like', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Reel not found.' });
    const reel = await Reel.findOne({ _id: id, visibility: 'public' });
    if (!reel) return res.status(404).json({ error: 'Reel not found.' });

    const uid = req.user.uid;
    const authorUid = getReelAuthorUid(reel);
    if (await areUsersBlocked(uid, authorUid)) {
      return res.status(403).json({ error: 'Action not allowed.' });
    }

    const alreadyLiked = Array.isArray(reel.likes) && reel.likes.includes(uid);
    if (alreadyLiked) {
      await Promise.all([
        Reel.updateOne({ _id: id }, { $pull: { likes: uid }, $inc: { likesCount: -1 } }),
        UserLike.deleteOne({ userId: uid, targetType: 'video', targetId: id })
      ]);
      await Reel.updateOne({ _id: id, likesCount: { $lt: 0 } }, { $set: { likesCount: 0 } });
      return res.json({ liked: false });
    }

    await Promise.all([
      Reel.updateOne({ _id: id }, { $addToSet: { likes: uid }, $inc: { likesCount: 1 } }),
      UserLike.findOneAndUpdate(
        { userId: uid, targetType: 'video', targetId: id },
        { $setOnInsert: { userId: uid, targetType: 'video', targetId: id } },
        { upsert: true }
      )
    ]);

    const caller = await resolveCallerProfile(uid);
    const actorName = caller?.name || caller?.displayName || caller?.username || req.user.name || 'Someone';
    await sendFCM(authorUid, 'Reel Liked', `${actorName} ya yi Like`, {
      type: 'reel_like',
      reelId: id,
      postId: id,
      senderUid: uid,
      senderName: actorName
    });

    return res.json({ liked: true });
  } catch (err) {
    return next(err);
  }
});

// POST /api/reels/:id/comment
router.post('/:id/comment', requireDatabase, verifyFirebaseToken, commentRateLimiter, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['text'], routeName: 'reels/comment' })) {
      return;
    }
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Reel not found.' });
    const reel = await Reel.findOne({ _id: id, visibility: 'public' }).select('authorUid authorId').lean();
    if (!reel) return res.status(404).json({ error: 'Reel not found.' });

    const uid = req.user.uid;
    const authorUid = getReelAuthorUid(reel);
    if (await areUsersBlocked(uid, authorUid)) {
      return res.status(403).json({ error: 'You cannot comment on this reel.' });
    }

    const text = cleanString(req.body.text, 1000);
    if (!text) return res.status(400).json({ error: 'Comment text is required.' });

    const caller = await resolveCallerProfile(uid);
    const actorName = caller?.name || caller?.displayName || caller?.username || req.user.name || 'Someone';

    const doc = await Comment.create({
      reelId: id,
      parentType: 'video',
      parentId: id,
      authorUid: caller?.firebaseUid || uid,
      authorId: caller?.userId || uid,
      authorName: actorName,
      text,
      likes: [],
      likesCount: 0,
      visibility: 'public'
    });
    await Reel.updateOne({ _id: id }, { $inc: { commentsCount: 1 } });

    await sendFCM(authorUid, 'New Reel Comment', `${actorName} ya yi Comment`, {
      type: 'reel_comment',
      reelId: id,
      postId: id,
      senderUid: uid,
      senderName: actorName
    });

    return res.status(201).json({ comment: serializeEntity(doc.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// GET /api/reels/:id/comments
router.get('/:id/comments', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const id = cleanString(req.params.id, 64);
    if (!mongoose.isValidObjectId(id)) return res.status(404).json({ error: 'Reel not found.' });
    const reel = await Reel.findOne({ _id: id, visibility: 'public' }).select('authorUid authorId').lean();
    if (!reel) return res.status(404).json({ error: 'Reel not found.' });
    if (await areUsersBlocked(req.user.uid, getReelAuthorUid(reel))) {
      return res.status(403).json({ error: 'Not authorized to view this reel.' });
    }

    const excludedUsers = Array.from(await getBlockedAndMutedUserIdsFor(req.user.uid));
    const query = {
      $or: [{ reelId: id }, { parentType: { $in: ['video', 'reel'] }, parentId: id }],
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

module.exports = router;
