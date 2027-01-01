const express = require('express');
const mongoose = require('mongoose');
const {
  User,
  VideoReel,
  Comment,
  UserLike,
  UserFollow,
  AminciSignal,
  UserInteraction,
  serializeEntity
} = require('../models');
const { requireAuth, requireEmailVerified } = require('../middleware/auth');
const { postRateLimiter, commentRateLimiter } = require('../middleware/rateLimiters');
const { cleanString, cleanInt, cleanBoolean, sanitizeHttpsMediaUrl, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedAndMutedUserIdsFor } = require('../utils/blocks');
const {
  canView,
  canViewPostByPrivacy,
  normalizePostPrivacy,
  resolveUserPrivacyReels,
  stricterPrivacy,
  loadAuthorMap,
  getFriendIdsFor,
  getFriendsOfFriendsIdsFor
} = require('../utils/privacy');
const { notifyUser, notifyFollowersOfNewContent } = require('../services/notificationService');
const { emitBroadcast, emitToUser } = require('../realtime/socketServer');
const { buildThumbnailUrl } = require('../utils/mediaUrls');

const router = express.Router();

const REELS_FORMULA = Object.freeze({
  friendBoost: 22,
  followedBoost: 18,
  creatorAffinityUnit: 6,
  creatorAffinityCap: 24,
  completionRateMax: 25,
  freshnessMax: 20,
  freshnessHalfLifeHours: 36,
  fastSkipPenaltyUnit: 15,
  fastSkipPenaltyCap: 45,
  alreadyWatchedPenalty: 35,
  negativeSignalPenalty: 50,
  engagedMixRatio: 0.7
});

function toDayKey(date = new Date()) {
  return date.toISOString().slice(0, 10);
}

function scoreReelForViewer(reel, ctx = {}) {
  const {
    friendIds = new Set(),
    followingIds = new Set(),
    affinityByCreator = new Map(),
    skipsByCreator = new Map(),
    completionRateByReel = new Map(),
    watchedReelIds = new Set(),
    negativeAuthors = new Set(),
    negativeCats = new Set(),
    nowMs = Date.now()
  } = ctx;

  const authorId = reel.authorId || '';
  const reelId = String(reel._id || reel.id || '');
  const createdMs = reel.createdAt ? new Date(reel.createdAt).getTime() : nowMs;
  const ageHours = Math.max(0, (nowMs - createdMs) / (1000 * 60 * 60));

  let creatorHistory = 0;
  if (friendIds.has(authorId)) creatorHistory += REELS_FORMULA.friendBoost;
  if (followingIds.has(authorId)) creatorHistory += REELS_FORMULA.followedBoost;
  const rawAffinity = Number(affinityByCreator.get(authorId) || 0);
  creatorHistory += Math.min(REELS_FORMULA.creatorAffinityCap, rawAffinity * REELS_FORMULA.creatorAffinityUnit);

  const completionRate = Math.max(0, Math.min(1, Number(completionRateByReel.get(reelId) || 0)));
  const completionScore = completionRate * REELS_FORMULA.completionRateMax;
  const freshness = REELS_FORMULA.freshnessMax * Math.exp(-ageHours / REELS_FORMULA.freshnessHalfLifeHours);

  const skipCount = Number(skipsByCreator.get(authorId) || 0);
  const fastSkipPenalty = Math.min(REELS_FORMULA.fastSkipPenaltyCap, skipCount * REELS_FORMULA.fastSkipPenaltyUnit);
  const alreadyWatchedPenalty = watchedReelIds.has(reelId) ? REELS_FORMULA.alreadyWatchedPenalty : 0;
  const isNegative =
    negativeAuthors.has(authorId) ||
    (reel.category && negativeCats.has(String(reel.category).toLowerCase()));
  const negativePenalty = isNegative ? REELS_FORMULA.negativeSignalPenalty : 0;

  const score = creatorHistory + completionScore + freshness - fastSkipPenalty - alreadyWatchedPenalty - negativePenalty;
  return {
    score: Number(score.toFixed(3)),
    isEngagedCreator: friendIds.has(authorId) || followingIds.has(authorId) || rawAffinity > 0,
    breakdown: {
      creatorHistory: Number(creatorHistory.toFixed(3)),
      completionScore: Number(completionScore.toFixed(3)),
      freshness: Number(freshness.toFixed(3)),
      fastSkipPenalty,
      alreadyWatchedPenalty,
      negativePenalty
    }
  };
}

function rankForYouReels(visibleReels, ctx = {}) {
  const scored = visibleReels.map((reel) => {
    const res = scoreReelForViewer(reel, ctx);
    return { reel, ...res };
  });

  const engagedBucket = scored.filter((s) => s.isEngagedCreator && s.breakdown.negativePenalty === 0).sort((a, b) => b.score - a.score);
  const newBucket = scored.filter((s) => !s.isEngagedCreator && s.breakdown.negativePenalty === 0).sort((a, b) => b.score - a.score);
  const downrankedBucket = scored.filter((s) => s.breakdown.negativePenalty > 0).sort((a, b) => b.score - a.score);

  // Mix 70% engaged/followed creators and 30% new creators (7:3 cycle), no duplicates
  const mixed = [];
  let eIdx = 0;
  let nIdx = 0;
  while (eIdx < engagedBucket.length || nIdx < newBucket.length) {
    for (let i = 0; i < 7 && eIdx < engagedBucket.length; i += 1) {
      mixed.push(engagedBucket[eIdx++]);
    }
    for (let i = 0; i < 3 && nIdx < newBucket.length; i += 1) {
      mixed.push(newBucket[nIdx++]);
    }
  }
  return [...mixed, ...downrankedBucket];
}

async function handleForYouReels(req, res, next) {
  try {
    const limit = cleanInt(req.query.limit, 1, 40, 10);
    const includeScores = String(req.query.includeScores) === 'true';
    const excludeIds = new Set(
      String(req.query.excludeIds || '')
        .split(',')
        .map((s) => s.trim())
        .filter(Boolean)
    );

    const [blockedOrMuted, negativeSignals, friendIds, follows, interactions, reelStats] = await Promise.all([
      getBlockedAndMutedUserIdsFor(req.userId),
      AminciSignal.find({ userId: req.userId, targetType: 'reel', signal: 'negative' }).lean(),
      getFriendIdsFor(req.userId),
      UserFollow.find({ userId: req.userId }).select('targetUserId').lean().catch(() => []),
      UserInteraction && typeof UserInteraction.find === 'function'
        ? UserInteraction.find({ userId: req.userId, contentType: 'reel' })
            .select('targetUserId contentId action watchSeconds finished rewatch')
            .limit(600)
            .lean()
            .catch(() => [])
        : Promise.resolve([]),
      UserInteraction && typeof UserInteraction.find === 'function'
        ? UserInteraction.find({ contentType: 'reel', action: { $in: ['watch', 'finish', 'skip', 'rewatch'] } })
            .select('contentId action finished')
            .limit(1000)
            .lean()
            .catch(() => [])
        : Promise.resolve([])
    ]);

    const fofIds = await getFriendsOfFriendsIdsFor(req.userId, friendIds);
    const followingIds = new Set((follows || []).map((f) => f.targetUserId).filter(Boolean));
    const negativeAuthors = new Set(negativeSignals.map((s) => s.authorId).filter(Boolean));
    const negativeCats = new Set(negativeSignals.map((s) => String(s.category || '').toLowerCase()).filter(Boolean));

    const affinityByCreator = new Map();
    const skipsByCreator = new Map();
    const watchedReelIds = new Set();
    for (const ev of interactions || []) {
      const creatorId = ev.targetUserId || '';
      if (ev.action === 'skip' && creatorId) {
        skipsByCreator.set(creatorId, (skipsByCreator.get(creatorId) || 0) + 1);
      } else if (ev.action === 'hide' && creatorId) {
        negativeAuthors.add(creatorId);
      } else if (['like', 'comment', 'share', 'follow', 'finish', 'rewatch'].includes(ev.action) && creatorId) {
        const boost = ev.action === 'finish' || ev.action === 'rewatch' ? 2 : 1;
        affinityByCreator.set(creatorId, (affinityByCreator.get(creatorId) || 0) + boost);
      }
      if ((ev.action === 'watch' || ev.action === 'finish' || ev.action === 'view') && ev.contentId) {
        watchedReelIds.add(ev.contentId);
      }
    }

    const reelTotals = new Map();
    const reelFinishes = new Map();
    for (const st of reelStats || []) {
      if (!st.contentId) continue;
      reelTotals.set(st.contentId, (reelTotals.get(st.contentId) || 0) + 1);
      if (st.action === 'finish' || st.finished) {
        reelFinishes.set(st.contentId, (reelFinishes.get(st.contentId) || 0) + 1);
      }
    }
    const completionRateByReel = new Map();
    for (const [rid, total] of reelTotals.entries()) {
      completionRateByReel.set(rid, total > 0 ? (reelFinishes.get(rid) || 0) / total : 0);
    }

    const docs = await VideoReel.find({
      visibility: 'public',
      isDeleted: { $ne: true },
      hiddenBy: { $ne: req.userId },
      moderationStatus: { $in: ['active', undefined, null] }
    })
      .sort({ createdAt: -1 })
      .limit(200)
      .lean();

    const candidateDocs = docs.filter((v) => {
      const id = String(v._id || '');
      if (excludeIds.has(id)) return false;
      if (v.authorId !== req.userId && blockedOrMuted.has(v.authorId)) return false;
      return true;
    });

    const authorIds = Array.from(new Set(candidateDocs.map((v) => v.authorId).filter(Boolean)));
    const authorMap = await loadAuthorMap(authorIds, 'userId firebaseUid privacyReels');

    const visibleReels = [];
    for (const v of candidateDocs) {
      if (v.authorId === req.userId) {
        visibleReels.push(v);
        continue;
      }
      const owner = authorMap.get(v.authorId);
      if (!owner) {
        if (canViewPostByPrivacy(v, req.userId, friendIds, fofIds)) visibleReels.push(v);
        continue;
      }
      const allowed = await canView(req.userId, v.authorId, 'reels', {
        owner,
        friendIds,
        fofIds,
        skipBlockCheck: true,
        itemPrivacy: v.privacy || 'Public'
      });
      if (allowed) visibleReels.push(v);
    }

    const ranked = rankForYouReels(visibleReels, {
      friendIds,
      followingIds,
      affinityByCreator,
      skipsByCreator,
      completionRateByReel,
      watchedReelIds,
      negativeAuthors,
      negativeCats
    });

    const slice = ranked.slice(0, limit);
    const videos = slice.map((item) => {
      const serialized = serializeReel(item.reel);
      if (includeScores) {
        serialized.rankingScore = item.score;
        serialized.rankingBreakdown = item.breakdown;
        serialized.bucket = item.isEngagedCreator ? 'engaged' : 'new';
      }
      return serialized;
    });

    return res.json({
      videos,
      hasMore: ranked.length > slice.length,
      ...(includeScores ? { formula: REELS_FORMULA } : {})
    });
  } catch (err) {
    return next(err);
  }
}

function isHexObjectId(rawId) {
  const clean = String(rawId || '').trim();
  if (!/^[0-9a-fA-F]{24}$/.test(clean)) return false;
  return typeof mongoose.isValidObjectId === 'function' ? mongoose.isValidObjectId(clean) : true;
}

function buildReelIdFilter(rawId) {
  const clean = cleanString(rawId, 120, '');
  if (!clean) return null;
  if (isHexObjectId(clean)) {
    return { _id: clean };
  }
  return { clientReelId: clean };
}

async function findReelByAnyId(rawId, { lean = true, select = '' } = {}) {
  const filter = buildReelIdFilter(rawId);
  if (!filter) return null;
  let query = VideoReel.findOne(filter);
  if (select && query && typeof query.select === 'function') {
    query = query.select(select);
  }
  if (lean && query && typeof query.lean === 'function') {
    query = query.lean();
  }
  return query;
}

async function handleReelInteraction(req, res, next) {
  try {
    const rawVideoId = cleanString(req.params.videoId || req.params.id, 120);
    const reel = await findReelByAnyId(rawVideoId, { lean: true });
    if (!reel || reel.isDeleted) return res.status(404).json({ error: 'Video reel not found.' });
    const videoId = String(reel._id);
    if (reel.authorId !== req.userId) {
      const allowed = await canView(req.userId, reel.authorId, 'reels', { itemPrivacy: reel.privacy || 'Public' });
      if (!allowed) return res.status(403).json({ error: 'Reel unavailable due to privacy or block settings.' });
    }

    const watchSeconds = Math.max(0, Math.min(600, Number(req.body?.watchSeconds || 0)));
    const finished = cleanBoolean(req.body?.finished, false);
    const rewatch = cleanBoolean(req.body?.rewatch, false);
    const notInterested = cleanBoolean(req.body?.notInterested, false);
    let action = cleanString(req.body?.action, 24, '').toLowerCase();

    if (notInterested || action === 'not_interested') action = 'hide';
    if (!action) {
      if (rewatch) action = 'rewatch';
      else if (finished) action = 'finish';
      else if (watchSeconds > 0 && watchSeconds < 2) action = 'skip';
      else action = 'watch';
    }

    const allowedActions = ['view', 'watch', 'skip', 'finish', 'rewatch', 'like', 'comment', 'share', 'follow', 'hide'];
    if (!allowedActions.includes(action)) {
      return res.status(400).json({ error: 'Invalid reel interaction action.' });
    }

    const dayKey = toDayKey();
    await UserInteraction.create({
      userId: req.userId,
      targetUserId: reel.authorId,
      contentType: 'reel',
      contentId: videoId,
      action,
      watchSeconds,
      finished,
      rewatch,
      dayKey
    }).catch(() => {});

    if (action === 'hide') {
      await Promise.all([
        VideoReel.updateOne({ _id: reel._id }, { $addToSet: { hiddenBy: req.userId } }),
        AminciSignal.findOneAndUpdate(
          { userId: req.userId, targetType: 'reel', targetId: videoId },
          {
            $set: {
              authorId: reel.authorId || '',
              category: reel.category || 'Trending',
              signal: 'negative',
              weight: 1
            }
          },
          { upsert: true }
        )
      ]);
    }

    // View count rule: play >= 3s, once per user per day, never owner's own views
    let viewCounted = false;
    if (watchSeconds >= 3 && reel.authorId !== req.userId) {
      const existingView = await UserInteraction.exists({
        userId: req.userId,
        contentType: 'reel',
        contentId: videoId,
        action: 'view',
        dayKey
      });
      if (!existingView) {
        await Promise.all([
          UserInteraction.create({
            userId: req.userId,
            targetUserId: reel.authorId,
            contentType: 'reel',
            contentId: videoId,
            action: 'view',
            watchSeconds,
            dayKey
          }),
          VideoReel.updateOne({ _id: reel._id }, { $inc: { views: 1 } })
        ]);
        viewCounted = true;
      }
    }

    return res.json({ ok: true, action, viewCounted });
  } catch (err) {
    return next(err);
  }
}

function serializeReel(doc) {
  return serializeEntity(doc, (base, raw) => {
    const vid = raw.videoUrl || '';
    base.thumbnailUrl = vid ? buildThumbnailUrl(vid, 'video', raw.thumbnailUrl || '') : (raw.thumbnailUrl || '');
    base.clientReelId = raw.clientReelId || '';
    base.privacy = normalizePostPrivacy(raw.privacy || 'Public');
  });
}

router.get('/for-you', requireAuth, handleForYouReels);
router.post('/:videoId/interaction', requireAuth, handleReelInteraction);

router.get('/', requireAuth, async (req, res, next) => {
  try {
    const page = cleanInt(req.query.page, 1, 500, 1);
    const limit = cleanInt(req.query.limit, 1, 50, 10);
    const skip = (page - 1) * limit;

    const [blockedOrMuted, negativeSignals, friendIds] = await Promise.all([
      getBlockedAndMutedUserIdsFor(req.userId),
      AminciSignal.find({ userId: req.userId, targetType: 'reel', signal: 'negative' }).lean(),
      getFriendIdsFor(req.userId)
    ]);
    const fofIds = await getFriendsOfFriendsIdsFor(req.userId, friendIds);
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

    const nonBlockedDocs = docs.filter((v) => !blockedOrMuted.has(v.authorId));
    const authorIds = Array.from(new Set(nonBlockedDocs.map((v) => v.authorId).filter(Boolean)));
    const authorMap = await loadAuthorMap(authorIds, 'userId firebaseUid privacyReels');

    const filtered = [];
    for (const v of nonBlockedDocs) {
      if (v.authorId === req.userId) {
        filtered.push(v);
        continue;
      }
      const owner = authorMap.get(v.authorId);
      if (!owner) {
        if (canViewPostByPrivacy(v, req.userId, friendIds, fofIds)) filtered.push(v);
        continue;
      }
      const allowed = await canView(req.userId, v.authorId, 'reels', {
        owner,
        friendIds,
        fofIds,
        skipBlockCheck: true,
        itemPrivacy: v.privacy || 'Public'
      });
      if (allowed) filtered.push(v);
    }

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
    const privacy = normalizePostPrivacy(req.body.privacy || req.body.postPrivacy || req.user.privacyReels || 'Public');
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
        privacy,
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

    const effectiveBroadcastPrivacy = stricterPrivacy(privacy, resolveUserPrivacyReels(req.user));
    if (effectiveBroadcastPrivacy === 'Public') {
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
    } else if (effectiveBroadcastPrivacy === 'Friends Only' || effectiveBroadcastPrivacy === 'Friends of Friends') {
      const friendIds = await getFriendIdsFor(req.userId);
      const audienceIds = effectiveBroadcastPrivacy === 'Friends of Friends'
        ? new Set([...friendIds, ...(await getFriendsOfFriendsIdsFor(req.userId, friendIds))])
        : friendIds;
      const audienceList = Array.from(audienceIds);
      if (audienceList.length > 0) {
        emitToUser(audienceList, 'feed:new_reel', {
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
          previewText: cleanString(req.body.caption, 120, '') || title,
          allowedReceiverIds: audienceIds
        }).catch(() => {});
      }
    }

    return res.status(201).json({ ok: true, video: serializeReel(created.toObject()) });
  } catch (err) {
    return next(err);
  }
});

router.post('/:videoId/like', requireAuth, async (req, res, next) => {
  try {
    const rawVideoId = cleanString(req.params.videoId, 120);
    const video = await findReelByAnyId(rawVideoId, { lean: true });
    if (!video || video.isDeleted) return res.status(404).json({ error: 'Video reel not found.' });
    const videoId = String(video._id);
    if (!(await canView(req.userId, video.authorId, 'reels', { itemPrivacy: video.privacy || 'Public' }))) {
      return res.status(403).json({ error: 'Cannot interact with this reel due to privacy or block settings.' });
    }

    const inserted = await UserLike.updateOne(
      { userId: req.userId, targetType: 'video', targetId: videoId },
      { $setOnInsert: { userId: req.userId, targetType: 'video', targetId: videoId } },
      { upsert: true }
    );
    if (inserted.upsertedCount > 0) {
      await VideoReel.updateOne({ _id: video._id }, { $inc: { likesCount: 1 } });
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
    const rawVideoId = cleanString(req.params.videoId, 120);
    const video = await findReelByAnyId(rawVideoId, { lean: true });
    if (!video || video.isDeleted) return res.status(404).json({ error: 'Video reel not found.' });
    const videoId = String(video._id);
    const deleted = await UserLike.findOneAndDelete({ userId: req.userId, targetType: 'video', targetId: videoId });
    if (deleted) {
      await VideoReel.updateOne({ _id: video._id, likesCount: { $gt: 0 } }, { $inc: { likesCount: -1 } });
    }
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.get('/:videoId/comments', requireAuth, async (req, res, next) => {
  try {
    const rawVideoId = cleanString(req.params.videoId, 120);
    const video = await findReelByAnyId(rawVideoId, { lean: true });
    if (!video || video.isDeleted) return res.status(404).json({ error: 'Video reel not found.' });
    const videoId = String(video._id);
    if (!(await canView(req.userId, video.authorId, 'reels', { itemPrivacy: video.privacy || 'Public' }))) {
      return res.status(403).json({ error: 'Comments unavailable due to privacy or block settings.' });
    }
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
    const rawVideoId = cleanString(req.params.videoId, 120);
    const text = cleanString(req.body.text, 1000);
    if (!text) return res.status(400).json({ error: 'Comment text is required.' });

    const video = await findReelByAnyId(rawVideoId, { lean: true });
    if (!video || video.isDeleted) return res.status(404).json({ error: 'Video reel not found.' });
    const videoId = String(video._id);
    if (!(await canView(req.userId, video.authorId, 'reels', { itemPrivacy: video.privacy || 'Public' }))) {
      return res.status(403).json({ error: 'Cannot comment on this reel due to privacy or block settings.' });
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
    await VideoReel.updateOne({ _id: video._id }, { $inc: { commentsCount: 1 } });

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
    const rawVideoId = cleanString(req.params.videoId, 120);
    const existing = await findReelByAnyId(rawVideoId, { lean: true });
    if (!existing || existing.isDeleted) return res.status(404).json({ error: 'Video reel not found.' });
    if (!(await canView(req.userId, existing.authorId, 'reels', { itemPrivacy: existing.privacy || 'Public' }))) {
      return res.status(403).json({ error: 'Cannot interact with this reel due to privacy or block settings.' });
    }
    await VideoReel.updateOne({ _id: existing._id }, { $inc: { sharesCount: 1 } });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.get('/:videoId', requireAuth, async (req, res, next) => {
  try {
    const rawVideoId = cleanString(req.params.videoId, 120);
    const video = await findReelByAnyId(rawVideoId, { lean: true });
    if (!video || video.isDeleted) return res.status(404).json({ error: 'Video reel not found.' });
    if (video.authorId !== req.userId) {
      const allowed = await canView(req.userId, video.authorId, 'reels', { itemPrivacy: video.privacy || 'Public' });
      if (!allowed) {
        return res.status(403).json({ error: 'Reel unavailable due to privacy or block settings.' });
      }
    }
    return res.json({ ok: true, video: serializeReel(video) });
  } catch (err) {
    return next(err);
  }
});

router.isHexObjectId = isHexObjectId;
router.buildReelIdFilter = buildReelIdFilter;
router.findReelByAnyId = findReelByAnyId;
router.scoreReelForViewer = scoreReelForViewer;
router.rankForYouReels = rankForYouReels;
router.handleForYouReels = handleForYouReels;
router.handleReelInteraction = handleReelInteraction;
router.REELS_FORMULA = REELS_FORMULA;

module.exports = router;
