const express = require('express');
const { User, VideoReel, Comment, UserLike, AminciSignal, serializeEntity } = require('../models');
const { requireAuth, requireEmailVerified } = require('../middleware/auth');
const { postRateLimiter, commentRateLimiter } = require('../middleware/rateLimiters');
const { cleanString, cleanInt, cleanBoolean, sanitizeHttpsMediaUrl, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedAndMutedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const { notifyUser, notifyFollowersOfNewContent } = require('../services/notificationService');
const { emitBroadcast } = require('../realtime/socketServer');
const { buildThumbnailUrl } = require('../utils/mediaUrls');

const router = express.Router();

function serializeReel(doc) {
  return serializeEntity(doc, (base, raw) => {
    const vid = raw.videoUrl || '';
    base.thumbnailUrl = vid ? buildThumbnailUrl(vid, 'video', raw.thumbnailUrl || '') : (raw.thumbnailUrl || '');
    base.clientReelId = raw.clientReelId || '';
  });
}

router.get('/', requireAuth, async (req, res, next) => {
  try {
    const page = cleanInt(req.query.page, 1, 500, 1);
    const limit = cleanInt(req.query.limit, 1, 50, 10);
    const skip = (page - 1) * limit;

    const [blockedOrMuted, negativeSignals] = await Promise.all([
      getBlockedAndMutedUserIdsFor(req.userId),
      AminciSignal.find({ userId: req.userId, targetType: 'reel', signal: 'negative' }).lean()
    ]);
    const negativeAuthors = new Set(negativeSignals.map((s) => s.authorId).filter(Boolean));
    const negativeCats = new Set(negativeSignals.map((s) => String(s.category || '').toLowerCase()).filter(Boolean));

    const docs = await VideoReel.find({
      visibility: 'public',
      isDeleted: { $ne: true },
      hiddenBy: { $ne: req.userId },
      moderationStatus: { $in: ['active', undefined, null] }
    })
      .sort({ createdAt: -1 })
      .limit(200)
      .lean();

    const filtered = docs.filter((v) => !blockedOrMuted.has(v.authorId));
    const preferred = [];
    const downranked = [];
    for (const v of filtered) {
      if (negativeAuthors.has(v.authorId) || (v.category && negativeCats.has(String(v.category).toLowerCase()))) {
        downranked.push(v);
      } else {
        preferred.push(v);
      }
    }
    const ranked = [...preferred, ...downranked];
    const pageSlice = ranked.slice(skip, skip + limit);
    const hasMore = ranked.length > skip + limit;

    if (page === 1 && String(req.query.markSeen) === 'true') {
      await User.updateOne({ userId: req.userId }, { $set: { lastSeenVideoAt: new Date() } }).catch(() => {});
    }

    return res.json({ videos: pageSlice.map(serializeReel), page, limit, hasMore });
  } catch (err) {
    return next(err);
  }
});

router.post('/', requireAuth, requireEmailVerified, postRateLimiter, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['title', 'caption', 'category', 'musicName', 'sourceAuthorName'],
        routeName: 'create_video'
      })
    ) {
      return;
    }

    const title = cleanString(req.body.title, 120);
    if (!title) return res.status(400).json({ error: 'Reel title is required.' });

    const videoUrl = sanitizeHttpsMediaUrl(req.body.videoUrl, { allowDataImage: false, maxLen: 2000 });
    const sourceVideoUrl = sanitizeHttpsMediaUrl(req.body.sourceVideoUrl, { allowDataImage: false, maxLen: 2000 });

    if (req.body.videoUrl && !videoUrl) {
      return res.status(400).json({ error: 'Video must be uploaded via Cloudinary (valid HTTPS URL required).' });
    }

    const clientReelId = cleanString(req.body.clientReelId, 120, '');
    if (clientReelId) {
      const existing = await VideoReel.findOne({ authorId: req.userId, clientReelId }).lean();
      if (existing) {
        return res.status(200).json({ ok: true, video: serializeReel(existing), deduplicated: true });
      }
    }

    const reelMode = ['normal', 'duet', 'stitch'].includes(req.body.reelMode) ? req.body.reelMode : 'normal';
    const thumbnailUrl = videoUrl
      ? buildThumbnailUrl(videoUrl, 'video', sanitizeHttpsMediaUrl(req.body.thumbnailUrl || '', { allowDataImage: false, maxLen: 2000 }) || '')
      : '';

    let created;
    try {
      created = await VideoReel.create({
        authorUid: req.user.firebaseUid || req.userId,
        authorId: req.userId,
        authorName: req.user.displayName,
        authorPhotoUrl: req.user.photoUrl || req.user.photoURL || '',
        authorCity: req.user.city || 'Global',
        authorCountryCode: req.user.countryCode || 'US',
        authorCountryFlag: req.user.countryFlag || '🇺🇸',
        title,
        caption: cleanString(req.body.caption, 5000, ''),
        category: cleanString(req.body.category, 40, 'Trending'),
        durationLabel: cleanString(req.body.durationLabel, 16, '0:30'),
        accentTheme: cleanString(req.body.accentTheme, 40, 'purple_blue'),
        videoUrl: videoUrl || null,
        thumbnailUrl,
        ...(clientReelId ? { clientReelId } : {}),
        musicId: cleanString(req.body.musicId, 80, ''),
        musicName: cleanString(req.body.musicName, 100, ''),
        filterType: cleanString(req.body.filterType, 40, 'normal'),
        reelMode,
        sourceVideoId: cleanString(req.body.sourceVideoId, 64, ''),
        sourceVideoUrl,
        sourceAuthorName: cleanString(req.body.sourceAuthorName, 60, ''),
        allowDownload: cleanBoolean(req.body.allowDownload, true),
        visibility: 'public'
      });
    } catch (dupErr) {
      if (dupErr && dupErr.code === 11000 && clientReelId) {
        const existing = await VideoReel.findOne({ authorId: req.userId, clientReelId }).lean();
        if (existing) {
          return res.status(200).json({ ok: true, video: serializeReel(existing), deduplicated: true });
        }
      }
      throw dupErr;
    }

    emitBroadcast('feed:new_reel', {
      reelId: String(created._id),
      authorId: req.userId,
      createdAt: Date.now()
    });
    notifyFollowersOfNewContent({
      authorId: req.userId,
      authorName: req.user.displayName,
      avatarUrl: req.user.photoUrl || req.user.photoURL || '',
      kind: 'reel',
      targetId: String(created._id),
      previewText: cleanString(req.body.caption, 120, '') || title
    }).catch(() => {});

    return res.status(201).json({ ok: true, video: serializeReel(created.toObject()) });
  } catch (err) {
    return next(err);
  }
});

router.post('/:videoId/like', requireAuth, async (req, res, next) => {
  try {
    const videoId = cleanString(req.params.videoId, 64);
    const video = await VideoReel.findById(videoId).lean();
    if (!video) return res.status(404).json({ error: 'Video reel not found.' });
    if (await areUsersBlocked(req.userId, video.authorId)) {
      return res.status(403).json({ error: 'Cannot interact with blocked user content.' });
    }

    const inserted = await UserLike.updateOne(
      { userId: req.userId, targetType: 'video', targetId: videoId },
      { $setOnInsert: { userId: req.userId, targetType: 'video', targetId: videoId } },
      { upsert: true }
    );
    if (inserted.upsertedCount > 0) {
      await VideoReel.updateOne({ _id: videoId }, { $inc: { likesCount: 1 } });
      await notifyUser({
        receiverId: video.authorId,
        actorId: req.userId,
        actorName: req.user.displayName,
        avatarUrl: req.user.photoUrl || req.user.photoURL || '',
        notifType: 'reel_like',
        title: `${req.user.displayName} liked your reel`,
        body: video.title,
        targetId: videoId
      });
    }
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.delete('/:videoId/like', requireAuth, async (req, res, next) => {
  try {
    const videoId = cleanString(req.params.videoId, 64);
    const deleted = await UserLike.findOneAndDelete({ userId: req.userId, targetType: 'video', targetId: videoId });
    if (deleted) {
      await VideoReel.updateOne({ _id: videoId, likesCount: { $gt: 0 } }, { $inc: { likesCount: -1 } });
    }
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.get('/:videoId/comments', requireAuth, async (req, res, next) => {
  try {
    const videoId = cleanString(req.params.videoId, 64);
    const blockedOrMuted = await getBlockedAndMutedUserIdsFor(req.userId);
    const docs = await Comment.find({
      parentType: { $in: ['video', 'reel'] },
      parentId: videoId,
      isDeleted: { $ne: true }
    })
      .sort({ createdAt: 1 })
      .limit(200)
      .lean();
    const comments = docs.filter((c) => !blockedOrMuted.has(c.authorId)).map((c) => serializeEntity(c));
    return res.json({ comments });
  } catch (err) {
    return next(err);
  }
});

router.post('/:videoId/comments', requireAuth, commentRateLimiter, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['text', 'replyToAuthorName'], routeName: 'video_comment' })) {
      return;
    }
    const videoId = cleanString(req.params.videoId, 64);
    const text = cleanString(req.body.text, 1000);
    if (!text) return res.status(400).json({ error: 'Comment text is required.' });

    const video = await VideoReel.findById(videoId).lean();
    if (!video || video.isDeleted) return res.status(404).json({ error: 'Video reel not found.' });
    if (await areUsersBlocked(req.userId, video.authorId)) {
      return res.status(403).json({ error: 'Cannot comment on blocked user reel.' });
    }

    const clientCommentId = cleanString(req.body.clientCommentId, 120, '');
    if (clientCommentId) {
      const existing = await Comment.findOne({ authorId: req.userId, clientCommentId }).lean();
      if (existing) {
        return res.status(200).json({ ok: true, comment: serializeEntity(existing), deduplicated: true });
      }
    }

    let created;
    try {
      created = await Comment.create({
        parentType: 'video',
        parentId: videoId,
        authorId: req.userId,
        authorName: req.user.displayName,
        text,
        replyToCommentId: cleanString(req.body.replyToCommentId, 64, ''),
        replyToAuthorName: cleanString(req.body.replyToAuthorName, 60, ''),
        ...(clientCommentId ? { clientCommentId } : {})
      });
    } catch (dupErr) {
      if (dupErr && dupErr.code === 11000 && clientCommentId) {
        const existing = await Comment.findOne({ authorId: req.userId, clientCommentId }).lean();
        if (existing) {
          return res.status(200).json({ ok: true, comment: serializeEntity(existing), deduplicated: true });
        }
      }
      throw dupErr;
    }
    await VideoReel.updateOne({ _id: videoId }, { $inc: { commentsCount: 1 } });

    await notifyUser({
      receiverId: video.authorId,
      actorId: req.userId,
      actorName: req.user.displayName,
      avatarUrl: req.user.photoUrl || req.user.photoURL || '',
      notifType: 'reel_comment',
      title: `${req.user.displayName} commented on your reel`,
      body: text.slice(0, 90),
      targetId: videoId
    });

    return res.status(201).json({ ok: true, comment: serializeEntity(created.toObject()) });
  } catch (err) {
    return next(err);
  }
});

router.post('/:videoId/share', requireAuth, async (req, res, next) => {
  try {
    const videoId = cleanString(req.params.videoId, 64);
    const existing = await VideoReel.findById(videoId).lean();
    if (!existing || existing.isDeleted) return res.status(404).json({ error: 'Video reel not found.' });
    if (await areUsersBlocked(req.userId, existing.authorId)) {
      return res.status(403).json({ error: 'Cannot interact with blocked user content.' });
    }
    await VideoReel.updateOne({ _id: videoId }, { $inc: { sharesCount: 1 } });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
