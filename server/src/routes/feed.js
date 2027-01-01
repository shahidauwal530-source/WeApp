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
  AminciSignal,
  VideoReel,
  UserInteraction,
  ChatThread,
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
const { detectBadLanguage } = require('../utils/moderation');
const {
  normalizePostPrivacy,
  resolveUserPrivacyPosts,
  stricterPrivacy,
  loadAuthorMap,
  getFriendIdsFor,
  getFriendsOfFriendsIdsFor,
  canView,
  canViewPostByPrivacy,
  canViewerAccessPost
} = require('../utils/privacy');
const { destroyCloudinaryMedia } = require('../config/cloudinary');
const { notifyUser, notifyFollowersOfNewContent } = require('../services/notificationService');
const { emitBroadcast, emitToUser } = require('../realtime/socketServer');
const { buildThumbnailUrl } = require('../utils/mediaUrls');

const router = express.Router();

const FEED_FORMULA = Object.freeze({
  friendCloseness: 30,
  followingCloseness: 12,
  recentChatCloseness: 18,
  recentInteractionUnit: 6,
  recentInteractionCap: 24,
  sameCityBoost: 6,
  coldStartCityBoost: 14,
  freshnessMax: 25,
  freshnessHalfLifeHours: 24,
  shareWeight: 3,
  commentWeight: 2,
  likeWeight: 1,
  engagementMultiplier: 4,
  alreadySeenPenalty: 18,
  sameAuthorRepeatPenalty: 10,
  negativeSignalPenalty: 40
});

function toDayKey(date = new Date()) {
  return date.toISOString().slice(0, 10);
}

function encodeCursor(offset) {
  return Buffer.from(JSON.stringify({ offset: Math.max(0, Number(offset) || 0) }), 'utf8').toString('base64url');
}

function decodeCursor(raw) {
  if (!raw) return 0;
  try {
    const parsed = JSON.parse(Buffer.from(String(raw), 'base64url').toString('utf8'));
    const offset = Number(parsed?.offset);
    return Number.isFinite(offset) && offset >= 0 ? Math.floor(offset) : 0;
  } catch (_) {
    const numeric = Number(raw);
    return Number.isFinite(numeric) && numeric >= 0 ? Math.floor(numeric) : 0;
  }
}

async function recordFeedInteraction({ userId, targetUserId = '', contentId = '', action, contentType = 'post' }) {
  if (!userId || !action) return;
  await UserInteraction.create({
    userId,
    targetUserId: targetUserId || '',
    contentType,
    contentId: contentId || '',
    action,
    dayKey: toDayKey()
  }).catch(() => {});
}

function serializePost(doc) {
  return serializeEntity(doc, (base, raw) => {
    base.content = raw.content || raw.text || '';
    base.mediaUrl = raw.mediaUrl || (Array.isArray(raw.images) && raw.images[0]) || '';
    base.mediaType = raw.mediaType || (base.mediaUrl ? 'image' : 'none');
    base.thumbnailUrl =
      base.mediaType === 'none'
        ? ''
        : buildThumbnailUrl(base.mediaUrl, base.mediaType, raw.thumbnailUrl || '');
    base.clientPostId = raw.clientPostId || '';
    base.postPrivacy = normalizePostPrivacy(raw.privacy || raw.postPrivacy || 'Public');
    base.privacy = base.postPrivacy;
  });
}

function canUserViewPost(post, viewerId, friendIds, friendsOfFriendsIds = new Set()) {
  return canViewPostByPrivacy(post, viewerId, friendIds, friendsOfFriendsIds);
}

function scorePostForViewer(post, ctx = {}) {
  const {
    friendIds = new Set(),
    followingIds = new Set(),
    recentChatUserIds = new Set(),
    interactionCountsByAuthor = new Map(),
    seenPostIds = new Set(),
    negativeAuthorIds = new Set(),
    negativeCategories = new Set(),
    viewerCity = '',
    isColdStart = false,
    nowMs = Date.now()
  } = ctx;

  const authorId = post.authorId || '';
  const postId = String(post._id || post.id || '');
  const createdMs = post.createdAt ? new Date(post.createdAt).getTime() : nowMs;
  const ageHours = Math.max(0, (nowMs - createdMs) / (1000 * 60 * 60));

  let closeness = 0;
  if (friendIds.has(authorId)) closeness += FEED_FORMULA.friendCloseness;
  if (followingIds.has(authorId)) closeness += FEED_FORMULA.followingCloseness;
  if (recentChatUserIds.has(authorId)) closeness += FEED_FORMULA.recentChatCloseness;
  const authorInteractions = Number(interactionCountsByAuthor.get(authorId) || 0);
  closeness += Math.min(FEED_FORMULA.recentInteractionCap, authorInteractions * FEED_FORMULA.recentInteractionUnit);

  const postCity = String(post.authorCity || '').trim().toLowerCase();
  const normalizedViewerCity = String(viewerCity || '').trim().toLowerCase();
  const sameCity = Boolean(postCity && normalizedViewerCity && postCity === normalizedViewerCity);
  if (sameCity) {
    closeness += isColdStart ? FEED_FORMULA.coldStartCityBoost : FEED_FORMULA.sameCityBoost;
  }

  const freshness = FEED_FORMULA.freshnessMax * Math.exp(-ageHours / FEED_FORMULA.freshnessHalfLifeHours);
  const rawEngagement =
    Number(post.sharesCount || 0) * FEED_FORMULA.shareWeight +
    Number(post.commentsCount || 0) * FEED_FORMULA.commentWeight +
    Number(post.likesCount || 0) * FEED_FORMULA.likeWeight;
  const engagement = Math.log1p(Math.max(0, rawEngagement)) * FEED_FORMULA.engagementMultiplier;

  const alreadySeen = seenPostIds.has(postId) ? FEED_FORMULA.alreadySeenPenalty : 0;
  const isNegative =
    negativeAuthorIds.has(authorId) ||
    (post.category && negativeCategories.has(String(post.category).toLowerCase()));
  const negativePenalty = isNegative ? FEED_FORMULA.negativeSignalPenalty : 0;

  const baseScore = closeness + freshness + engagement - alreadySeen - negativePenalty;
  return {
    score: Number(baseScore.toFixed(3)),
    breakdown: {
      closeness: Number(closeness.toFixed(3)),
      freshness: Number(freshness.toFixed(3)),
      engagement: Number(engagement.toFixed(3)),
      alreadySeenPenalty: alreadySeen,
      negativePenalty
    }
  };
}

function rankFeedPosts(visiblePosts, ctx = {}) {
  const scored = visiblePosts.map((post) => {
    const result = scorePostForViewer(post, ctx);
    return {
      post,
      baseScore: result.score,
      breakdown: result.breakdown
    };
  });

  // Sort initially by base score, then greedily apply same-author repeat penalty
  const remaining = [...scored].sort((a, b) => b.baseScore - a.baseScore);
  const ordered = [];
  const authorCounts = new Map();

  while (remaining.length > 0) {
    let bestIdx = 0;
    let bestEffective = -Infinity;
    for (let i = 0; i < remaining.length; i += 1) {
      const item = remaining[i];
      const prior = authorCounts.get(item.post.authorId) || 0;
      const effective = item.baseScore - prior * FEED_FORMULA.sameAuthorRepeatPenalty;
      if (effective > bestEffective) {
        bestEffective = effective;
        bestIdx = i;
      }
    }
    const [picked] = remaining.splice(bestIdx, 1);
    const repeatCount = authorCounts.get(picked.post.authorId) || 0;
    authorCounts.set(picked.post.authorId, repeatCount + 1);
    ordered.push({
      post: picked.post,
      score: Number(bestEffective.toFixed(3)),
      breakdown: {
        ...picked.breakdown,
        sameAuthorRepeatPenalty: repeatCount * FEED_FORMULA.sameAuthorRepeatPenalty
      }
    });
  }

  return ordered;
}

function buildWeightedFeed(visiblePosts, friendIds, followingIds, negativeAuthorIds = new Set(), negativeCategories = new Set()) {
  return rankFeedPosts(visiblePosts, {
    friendIds,
    followingIds,
    negativeAuthorIds,
    negativeCategories
  }).map((item) => item.post);
}

router.get('/stories', requireAuth, async (req, res, next) => {
  try {
    const [blockedOrMuted, friendIds] = await Promise.all([
      getBlockedAndMutedUserIdsFor(req.userId),
      getFriendIdsFor(req.userId)
    ]);
    const fofIds = await getFriendsOfFriendsIdsFor(req.userId, friendIds);
    const docs = await Story.find({ visibility: 'public' }).sort({ createdAt: -1 }).limit(60).lean();
    const candidates = docs.filter((s) => !blockedOrMuted.has(s.authorId));
    const authorIds = Array.from(new Set(candidates.map((s) => s.authorId).filter(Boolean)));
    const authorDocs = authorIds.length > 0
      ? await User.find({ userId: { $in: authorIds } }).select('userId privacy privacyStatus').lean()
      : [];
    const authorMap = new Map(authorDocs.map((u) => [u.userId, u]));
    const stories = [];
    for (const s of candidates) {
      if (s.authorId === req.userId) {
        stories.push(serializeEntity(s));
        continue;
      }
      const owner = authorMap.get(s.authorId);
      if (!owner) continue;
      const allowed = await canView(req.userId, s.authorId, 'status', {
        owner,
        friendIds,
        fofIds,
        skipBlockCheck: true,
        itemPrivacy: s.privacy || 'Public'
      });
      if (allowed) stories.push(serializeEntity(s));
    }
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

async function loadRankedFeedForUser(req, { offset = 0, limit = 10, includeScores = false } = {}) {
  const recentCutoff = new Date(Date.now() - 48 * 60 * 60 * 1000);
  const chatCutoff = new Date(Date.now() - 14 * 24 * 60 * 60 * 1000);

  const [blockedOrMuted, hiddenDocs, friendships, follows, negativeSignals, interactions, recentChats] =
    await Promise.all([
      getBlockedAndMutedUserIdsFor(req.userId),
      HiddenPost.find({ userId: req.userId }).select('targetId').lean(),
      Friendship.find({ userIds: req.userId }).select('userIds').lean(),
      UserFollow.find({ userId: req.userId }).select('targetUserId').lean(),
      AminciSignal.find({ userId: req.userId, targetType: 'post', signal: 'negative' }).lean(),
      UserInteraction && typeof UserInteraction.find === 'function'
        ? UserInteraction.find({ userId: req.userId, createdAt: { $gte: recentCutoff } })
            .select('targetUserId contentId contentType action')
            .limit(400)
            .lean()
            .catch(() => [])
        : Promise.resolve([]),
      ChatThread && typeof ChatThread.find === 'function'
        ? ChatThread.find({ participantIds: req.userId, lastMessageAt: { $gte: chatCutoff } })
            .select('participantIds')
            .limit(100)
            .lean()
            .catch(() => [])
        : Promise.resolve([])
    ]);

  const friendIds = new Set();
  for (const fs of friendships) {
    for (const id of fs.userIds || []) {
      if (id && id !== req.userId) friendIds.add(id);
    }
  }
  const friendsOfFriendsIds = await getFriendsOfFriendsIdsFor(req.userId, friendIds);
  const followingIds = new Set(follows.map((f) => f.targetUserId).filter(Boolean));
  const negativeAuthorIds = new Set(negativeSignals.map((s) => s.authorId).filter(Boolean));
  const negativeCategories = new Set(
    negativeSignals.map((s) => String(s.category || '').toLowerCase()).filter(Boolean)
  );
  const recentChatUserIds = new Set();
  for (const thread of recentChats || []) {
    for (const pid of thread.participantIds || []) {
      if (pid && pid !== req.userId) recentChatUserIds.add(pid);
    }
  }
  const seenPostIds = new Set();
  const interactionCountsByAuthor = new Map();
  for (const ev of interactions || []) {
    if (ev.contentType === 'post' && ev.action === 'view' && ev.contentId) {
      seenPostIds.add(ev.contentId);
    }
    if (ev.action === 'hide' && ev.targetUserId) {
      negativeAuthorIds.add(ev.targetUserId);
    }
    if (['like', 'comment', 'share', 'profile_tap'].includes(ev.action) && ev.targetUserId) {
      interactionCountsByAuthor.set(ev.targetUserId, (interactionCountsByAuthor.get(ev.targetUserId) || 0) + 1);
    }
  }

  const excludedAuthors = Array.from(blockedOrMuted);
  const hiddenIds = hiddenDocs.map((h) => h.targetId).filter(Boolean);

  const filter = {
    visibility: 'public',
    isDeleted: { $ne: true },
    hiddenBy: { $ne: req.userId },
    moderationStatus: { $in: ['active', undefined, null] },
    ...(excludedAuthors.length > 0 ? { authorId: { $nin: excludedAuthors } } : {}),
    ...(hiddenIds.length > 0 ? { _id: { $nin: hiddenIds } } : {})
  };

  const candidateDocs = await Post.find(filter)
    .sort({ createdAt: -1 })
    .limit(250)
    .lean();

  const authorIds = Array.from(new Set(candidateDocs.map((p) => p.authorId).filter(Boolean)));
  const authorMap = await loadAuthorMap(authorIds, 'userId firebaseUid privacy privacyPosts');

  const visibleDocs = [];
  for (const p of candidateDocs) {
    if (p.authorId === req.userId) {
      visibleDocs.push(p);
      continue;
    }
    const owner = authorMap.get(p.authorId);
    if (!owner) {
      // Fall back to post-level privacy check only if owner record isn't returned (e.g., partial mock)
      if (canUserViewPost(p, req.userId, friendIds, friendsOfFriendsIds)) visibleDocs.push(p);
      continue;
    }
    const allowed = await canView(req.userId, p.authorId, 'posts', {
      owner,
      friendIds,
      fofIds: friendsOfFriendsIds,
      skipBlockCheck: true,
      itemPrivacy: p.privacy || p.postPrivacy || 'Public'
    });
    if (allowed) visibleDocs.push(p);
  }

  const isColdStart = friendIds.size === 0 && followingIds.size === 0 && interactionCountsByAuthor.size === 0;
  const rankedItems = rankFeedPosts(visibleDocs, {
    friendIds,
    followingIds,
    recentChatUserIds,
    interactionCountsByAuthor,
    seenPostIds,
    negativeAuthorIds,
    negativeCategories,
    viewerCity: req.user?.city || '',
    isColdStart
  });

  const pageSlice = rankedItems.slice(offset, offset + limit);
  const nextOffset = offset + pageSlice.length;
  const hasMore = rankedItems.length > nextOffset;

  const posts = pageSlice.map((item) => {
    const serialized = serializePost(item.post);
    if (includeScores) {
      serialized.rankingScore = item.score;
      serialized.rankingBreakdown = item.breakdown;
    }
    return serialized;
  });

  return {
    posts,
    hasMore,
    nextCursor: hasMore ? encodeCursor(nextOffset) : null,
    isColdStart
  };
}

router.get('/', requireAuth, async (req, res, next) => {
  try {
    const limit = cleanInt(req.query.limit, 1, 50, 10);
    const offset = req.query.cursor ? decodeCursor(req.query.cursor) : (cleanInt(req.query.page, 1, 500, 1) - 1) * limit;
    const includeScores = String(req.query.includeScores) === 'true';

    const result = await loadRankedFeedForUser(req, { offset, limit, includeScores });
    if (offset === 0 && String(req.query.markSeen) === 'true') {
      await User.updateOne({ userId: req.userId }, { $set: { lastSeenHomeAt: new Date() } }).catch(() => {});
    }

    return res.json({
      posts: result.posts,
      nextCursor: result.nextCursor,
      hasMore: result.hasMore,
      isColdStart: result.isColdStart,
      ...(includeScores ? { formula: FEED_FORMULA } : {})
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/interactions', requireAuth, async (req, res, next) => {
  try {
    const action = cleanString(req.body?.action, 24, '').toLowerCase();
    const allowedActions = ['view', 'like', 'comment', 'share', 'profile_tap', 'hide'];
    if (!allowedActions.includes(action)) {
      return res.status(400).json({ error: 'Invalid interaction action.' });
    }
    const contentType = ['post', 'reel', 'status', 'profile', 'game'].includes(req.body?.contentType)
      ? req.body.contentType
      : 'post';
    const contentId = cleanString(req.body?.contentId, 80, '');
    const targetUserId = cleanString(req.body?.targetUserId, 80, '');
    if (!contentId && !targetUserId) {
      return res.status(400).json({ error: 'contentId or targetUserId is required.' });
    }
    await recordFeedInteraction({ userId: req.userId, targetUserId, contentId, contentType, action });
    return res.status(201).json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.get('/posts', requireAuth, async (req, res, next) => {
  try {
    const page = cleanInt(req.query.page, 1, 500, 1);
    const limit = cleanInt(req.query.limit, 1, 50, 10);
    const offset = req.query.cursor ? decodeCursor(req.query.cursor) : (page - 1) * limit;
    const includeScores = String(req.query.includeScores) === 'true';

    const result = await loadRankedFeedForUser(req, { offset, limit, includeScores });

    if (page === 1 && offset === 0 && String(req.query.markSeen) === 'true') {
      const now = new Date();
      await User.updateOne({ userId: req.userId }, { $set: { lastSeenHomeAt: now } }).catch(() => {});
    }

    return res.json({
      posts: result.posts,
      page,
      limit,
      hasMore: result.hasMore,
      nextCursor: result.nextCursor,
      ...(includeScores ? { formula: FEED_FORMULA } : {})
    });
  } catch (err) {
    return next(err);
  }
});

function parseTimestampQuery(raw) {
  if (raw === undefined || raw === null || raw === '') return null;
  const asNum = Number(raw);
  if (Number.isFinite(asNum) && asNum > 0) {
    const d = new Date(asNum);
    return Number.isFinite(d.getTime()) ? d : null;
  }
  const d = new Date(String(raw));
  return Number.isFinite(d.getTime()) ? d : null;
}

router.get('/new-counts', requireAuth, async (req, res, next) => {
  try {
    const querySince = parseTimestampQuery(req.query.since);
    const homeSince = req.user.lastSeenHomeAt || querySince || req.user.createdAt || null;
    const videoSince = req.user.lastSeenVideoAt || querySince || req.user.createdAt || null;

    const [blockedOrMuted, friendships] = await Promise.all([
      getBlockedAndMutedUserIdsFor(req.userId),
      Friendship.find({ userIds: req.userId }).select('userIds').lean()
    ]);

    const friendIdSet = new Set();
    for (const fs of friendships) {
      for (const id of fs.userIds || []) {
        if (id && id !== req.userId) friendIdSet.add(id);
      }
    }
    const fofIds = await getFriendsOfFriendsIdsFor(req.userId, friendIdSet);
    const excludedAuthors = Array.from(new Set([...blockedOrMuted, req.userId]));

    const postFilter = {
      visibility: 'public',
      isDeleted: { $ne: true },
      hiddenBy: { $ne: req.userId },
      moderationStatus: { $in: ['active', undefined, null] },
      authorId: { $nin: excludedAuthors },
      ...(homeSince ? { createdAt: { $gt: homeSince } } : {})
    };

    const reelFilter = {
      visibility: 'public',
      isDeleted: { $ne: true },
      hiddenBy: { $ne: req.userId },
      moderationStatus: { $in: ['active', undefined, null] },
      authorId: { $nin: excludedAuthors },
      ...(videoSince ? { createdAt: { $gt: videoSince } } : {})
    };

    const [candidatePosts, candidateReels] = await Promise.all([
      Post.find(postFilter).select('authorId privacy postPrivacy').sort({ createdAt: -1 }).limit(300).lean(),
      VideoReel.find(reelFilter).select('authorId privacy').sort({ createdAt: -1 }).limit(300).lean()
    ]);

    const authorIds = Array.from(new Set([
      ...candidatePosts.map((p) => p.authorId),
      ...candidateReels.map((r) => r.authorId)
    ].filter(Boolean)));
    const authorMap = await loadAuthorMap(authorIds, 'userId firebaseUid privacy privacyPosts privacyReels');

    let newPosts = 0;
    for (const p of candidatePosts) {
      const owner = authorMap.get(p.authorId);
      if (!owner) {
        if (canUserViewPost(p, req.userId, friendIdSet, fofIds)) newPosts += 1;
        continue;
      }
      const allowed = await canView(req.userId, p.authorId, 'posts', {
        owner,
        friendIds: friendIdSet,
        fofIds,
        skipBlockCheck: true,
        itemPrivacy: p.privacy || p.postPrivacy || 'Public'
      });
      if (allowed) newPosts += 1;
    }

    let newReels = 0;
    for (const r of candidateReels) {
      const owner = authorMap.get(r.authorId);
      if (!owner) {
        if (canViewPostByPrivacy(r, req.userId, friendIdSet, fofIds)) newReels += 1;
        continue;
      }
      const allowed = await canView(req.userId, r.authorId, 'reels', {
        owner,
        friendIds: friendIdSet,
        fofIds,
        skipBlockCheck: true,
        itemPrivacy: r.privacy || 'Public'
      });
      if (allowed) newReels += 1;
    }

    return res.json({ newPosts, newReels });
  } catch (err) {
    return next(err);
  }
});

router.patch('/last-seen', requireAuth, async (req, res, next) => {
  try {
    const tab = cleanString(req.body?.tab, 20, '').toLowerCase();
    if (tab !== 'home' && tab !== 'video') {
      return res.status(400).json({ error: 'tab must be "home" or "video".' });
    }
    const now = new Date();
    const update = tab === 'home' ? { lastSeenHomeAt: now } : { lastSeenVideoAt: now };
    await User.updateOne({ userId: req.userId }, { $set: update });
    return res.json({
      ok: true,
      lastSeenHomeAt: tab === 'home' ? now.getTime() : (req.user.lastSeenHomeAt ? new Date(req.user.lastSeenHomeAt).getTime() : null),
      lastSeenVideoAt: tab === 'video' ? now.getTime() : (req.user.lastSeenVideoAt ? new Date(req.user.lastSeenVideoAt).getTime() : null)
    });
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

    const clientPostId = cleanString(req.body.clientPostId, 120, '');
    if (clientPostId) {
      const existing = await Post.findOne({ authorId: req.userId, clientPostId }).lean();
      if (existing) {
        return res.status(200).json({ post: serializePost(existing), deduplicated: true });
      }
    }

    const privacy = normalizePostPrivacy(req.body.privacy || req.body.postPrivacy || req.user.privacyPosts || 'Public');
    const modCheck = detectBadLanguage(content);
    const thumbnailUrl =
      mediaType === 'none'
        ? ''
        : buildThumbnailUrl(mediaUrl, mediaType, sanitizeHttpsMediaUrl(req.body.thumbnailUrl || '', { allowDataImage: false, maxLen: 2000 }) || '');

    let created;
    try {
      created = await Post.create({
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
        thumbnailUrl,
        ...(clientPostId ? { clientPostId } : {}),
        mediaType,
        category: cleanString(req.body.category, 40, 'Social'),
        postPrivacy: privacy,
        privacy,
        visibility: modCheck.flagged ? 'hidden' : 'public',
        moderationStatus: modCheck.flagged ? 'hidden_moderation' : 'active',
        moderationReason: modCheck.flagged ? `Flagged terms: ${modCheck.matchedTerms.join(', ')}` : ''
      });
    } catch (dupErr) {
      if (dupErr && dupErr.code === 11000 && clientPostId) {
        const existing = await Post.findOne({ authorId: req.userId, clientPostId }).lean();
        if (existing) {
          return res.status(200).json({ post: serializePost(existing), deduplicated: true });
        }
      }
      throw dupErr;
    }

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

    const effectiveBroadcastPrivacy = stricterPrivacy(privacy, resolveUserPrivacyPosts(req.user));
    if (effectiveBroadcastPrivacy === 'Public') {
      emitBroadcast('feed:new_post', {
        postId: String(created._id),
        authorId: req.userId,
        createdAt: Date.now()
      });
      notifyFollowersOfNewContent({
        authorId: req.userId,
        authorName: req.user.displayName,
        avatarUrl: req.user.photoUrl || req.user.photoURL || '',
        kind: 'post',
        targetId: String(created._id),
        previewText: content || 'Shared a new photo or video'
      }).catch(() => {});
    } else if (effectiveBroadcastPrivacy === 'Friends Only' || effectiveBroadcastPrivacy === 'Friends of Friends') {
      const friendIds = await getFriendIdsFor(req.userId);
      const audienceIds = effectiveBroadcastPrivacy === 'Friends of Friends'
        ? new Set([...friendIds, ...(await getFriendsOfFriendsIdsFor(req.userId, friendIds))])
        : friendIds;
      const audienceList = Array.from(audienceIds);
      if (audienceList.length > 0) {
        emitToUser(audienceList, 'feed:new_post', {
          postId: String(created._id),
          authorId: req.userId,
          createdAt: Date.now()
        });
        notifyFollowersOfNewContent({
          authorId: req.userId,
          authorName: req.user.displayName,
          avatarUrl: req.user.photoUrl || req.user.photoURL || '',
          kind: 'post',
          targetId: String(created._id),
          previewText: content || 'Shared a new photo or video',
          allowedReceiverIds: audienceIds
        }).catch(() => {});
      }
    }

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
    post.isEdited = true;
    post.editedAt = new Date();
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
    if (!post || post.isDeleted) return res.status(404).json({ error: 'Post not found.' });
    if (post.authorId !== req.userId) {
      return res.status(403).json({ error: 'You can only delete your own posts.' });
    }

    post.isDeleted = true;
    post.deletedAt = new Date();
    post.visibility = 'deleted';
    await Promise.all([
      post.save(),
      SavedPost.deleteMany({ postId }),
      User.updateOne({ userId: req.userId, postsCount: { $gt: 0 } }, { $inc: { postsCount: -1 } })
    ]);

    emitBroadcast('post:deleted', { postId });

    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/posts/:postId/save', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    const post = await Post.findById(postId).lean();
    if (!post || post.isDeleted) return res.status(404).json({ error: 'Post not found.' });
    const access = await canViewerAccessPost(post, req.userId);
    if (!access.allowed) return res.status(403).json({ error: access.reason || 'Post unavailable.' });
    await Promise.all([
      Post.updateOne({ _id: postId }, { $addToSet: { savedBy: req.userId } }),
      SavedPost.findOneAndUpdate(
        { userId: req.userId, postId },
        { $setOnInsert: { userId: req.userId, postId } },
        { upsert: true }
      )
    ]);
    return res.json({ saved: true });
  } catch (err) {
    return next(err);
  }
});

router.delete('/posts/:postId/save', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    await Promise.all([
      Post.updateOne({ _id: postId }, { $pull: { savedBy: req.userId } }),
      SavedPost.deleteOne({ userId: req.userId, postId })
    ]);
    return res.json({ saved: false });
  } catch (err) {
    return next(err);
  }
});

router.get('/saved', requireAuth, async (req, res, next) => {
  try {
    const savedDocs = await SavedPost.find({ userId: req.userId }).sort({ createdAt: -1 }).limit(100).lean();
    const ids = savedDocs.map((s) => s.postId).filter(Boolean);
    const [blockedOrMuted, friendIds] = await Promise.all([
      getBlockedAndMutedUserIdsFor(req.userId),
      getFriendIdsFor(req.userId)
    ]);
    const fofIds = await getFriendsOfFriendsIdsFor(req.userId, friendIds);
    const docs = await Post.find({
      $or: [
        ...(ids.length > 0 ? [{ _id: { $in: ids } }] : []),
        { savedBy: req.userId }
      ],
      visibility: 'public',
      isDeleted: { $ne: true }
    }).lean();
    const byId = new Map(docs.map((d) => [String(d._id), d]));
    const orderedIds = Array.from(new Set([...ids, ...docs.map((d) => String(d._id))]));
    const authorIds = Array.from(new Set(docs.map((d) => d.authorId).filter(Boolean)));
    const authorMap = await loadAuthorMap(authorIds, 'userId firebaseUid privacy privacyPosts');
    const posts = [];
    for (const id of orderedIds) {
      const d = byId.get(id);
      if (!d || blockedOrMuted.has(d.authorId)) continue;
      if (d.authorId === req.userId) {
        posts.push(serializePost(d));
        continue;
      }
      const owner = authorMap.get(d.authorId);
      if (!owner) {
        if (canViewPostByPrivacy(d, req.userId, friendIds, fofIds)) posts.push(serializePost(d));
        continue;
      }
      const allowed = await canView(req.userId, d.authorId, 'posts', {
        owner,
        friendIds,
        fofIds,
        skipBlockCheck: true,
        itemPrivacy: d.privacy || d.postPrivacy || 'Public'
      });
      if (allowed) posts.push(serializePost(d));
    }
    return res.json({ posts });
  } catch (err) {
    return next(err);
  }
});

router.post('/posts/:postId/like', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    const post = await Post.findById(postId).lean();
    if (!post || post.isDeleted) return res.status(404).json({ error: 'Post not found.' });
    const access = await canViewerAccessPost(post, req.userId);
    if (!access.allowed) {
      return res.status(403).json({ error: access.reason || 'Cannot interact with this post.' });
    }

    const inserted = await UserLike.updateOne(
      { userId: req.userId, targetType: 'post', targetId: postId },
      { $setOnInsert: { userId: req.userId, targetType: 'post', targetId: postId } },
      { upsert: true }
    );

    if (inserted.upsertedCount > 0) {
      await Post.updateOne({ _id: postId }, { $inc: { likesCount: 1 } });
      recordFeedInteraction({ userId: req.userId, targetUserId: post.authorId, contentId: postId, action: 'like' });
      await notifyUser({
        receiverId: post.authorId,
        actorId: req.userId,
        actorName: req.user.displayName,
        avatarUrl: req.user.photoUrl || req.user.photoURL || '',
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
    const post = await Post.findById(postId).lean();
    if (!post || post.isDeleted) return res.status(404).json({ error: 'Post not found.' });
    const access = await canViewerAccessPost(post, req.userId);
    if (!access.allowed) {
      return res.status(403).json({ error: access.reason || 'Comments unavailable.' });
    }
    const blockedOrMuted = await getBlockedAndMutedUserIdsFor(req.userId);
    const docs = await Comment.find({
      parentType: 'post',
      parentId: postId,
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

router.post('/posts/:postId/comments', requireAuth, commentRateLimiter, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['text', 'replyToAuthorName'], routeName: 'post_comment' })) {
      return;
    }
    const postId = cleanString(req.params.postId, 64);
    const text = cleanString(req.body.text, 1000);
    if (!text) return res.status(400).json({ error: 'Comment text is required.' });

    const post = await Post.findById(postId).lean();
    if (!post || post.isDeleted) return res.status(404).json({ error: 'Post not found.' });
    const access = await canViewerAccessPost(post, req.userId);
    if (!access.allowed) {
      return res.status(403).json({ error: access.reason || 'Cannot comment on this post.' });
    }

    const clientCommentId = cleanString(req.body.clientCommentId, 120, '');
    if (clientCommentId) {
      const existing = await Comment.findOne({ authorId: req.userId, clientCommentId }).lean();
      if (existing) {
        return res.status(200).json({ comment: serializeEntity(existing), deduplicated: true });
      }
    }

    let created;
    try {
      created = await Comment.create({
        parentType: 'post',
        parentId: postId,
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
          return res.status(200).json({ comment: serializeEntity(existing), deduplicated: true });
        }
      }
      throw dupErr;
    }
    await Post.updateOne({ _id: postId }, { $inc: { commentsCount: 1 } });
    recordFeedInteraction({ userId: req.userId, targetUserId: post.authorId, contentId: postId, action: 'comment' });

    await notifyUser({
      receiverId: post.authorId,
      actorId: req.userId,
      actorName: req.user.displayName,
      avatarUrl: req.user.photoUrl || req.user.photoURL || '',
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
    if (!comment || comment.isDeleted) return res.status(404).json({ error: 'Comment not found.' });
    if (await areUsersBlocked(req.userId, comment.authorId)) {
      return res.status(403).json({ error: 'Cannot interact with blocked user content.' });
    }
    if (comment.parentType === 'post') {
      const parentPost = await Post.findById(comment.parentId).lean();
      if (parentPost) {
        const access = await canViewerAccessPost(parentPost, req.userId);
        if (!access.allowed) {
          return res.status(403).json({ error: access.reason || 'Post unavailable.' });
        }
      }
    } else if (comment.parentType === 'video' || comment.parentType === 'reel') {
      const reelFilter = /^[0-9a-fA-F]{24}$/.test(String(comment.parentId || ''))
        ? { _id: comment.parentId }
        : { clientReelId: String(comment.parentId || '') };
      const parentReel = await VideoReel.findOne(reelFilter).select('authorId privacy isDeleted').lean();
      if (parentReel && !parentReel.isDeleted && parentReel.authorId !== req.userId) {
        const allowed = await canView(req.userId, parentReel.authorId, 'reels', {
          itemPrivacy: parentReel.privacy || 'Public'
        });
        if (!allowed) {
          return res.status(403).json({ error: 'Reel unavailable due to privacy or block settings.' });
        }
      }
    }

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
    if (!comment || comment.isDeleted) return res.status(404).json({ error: 'Comment not found.' });

    let isParentOwner = false;
    if (comment.authorId !== req.userId) {
      if (comment.parentType === 'post') {
        const parentPost = await Post.findById(comment.parentId).select('authorId').lean();
        isParentOwner = Boolean(parentPost && parentPost.authorId === req.userId);
      } else if (comment.parentType === 'video' || comment.parentType === 'reel') {
        const reelFilter = /^[0-9a-fA-F]{24}$/.test(String(comment.parentId || ''))
          ? { _id: comment.parentId }
          : { clientReelId: String(comment.parentId || '') };
        const parentReel = await VideoReel.findOne(reelFilter).select('authorId').lean();
        isParentOwner = Boolean(parentReel && parentReel.authorId === req.userId);
      }
      if (!isParentOwner) {
        return res.status(403).json({ error: 'You can only delete your own comments.' });
      }
    }

    comment.isDeleted = true;
    comment.deletedAt = new Date();
    comment.visibility = 'deleted';
    await comment.save();
    await UserLike.deleteMany({ targetType: 'comment', targetId: commentId });

    let updatedCount = 0;
    if (comment.parentType === 'post') {
      const updatedPost = await Post.findOneAndUpdate(
        { _id: comment.parentId, commentsCount: { $gt: 0 } },
        { $inc: { commentsCount: -1 } },
        { returnDocument: 'after' }
      )
        .select('commentsCount')
        .lean();
      updatedCount = updatedPost?.commentsCount || 0;
    } else if (comment.parentType === 'video' || comment.parentType === 'reel') {
      const reelFilter = /^[0-9a-fA-F]{24}$/.test(String(comment.parentId || ''))
        ? { _id: comment.parentId, commentsCount: { $gt: 0 } }
        : { clientReelId: String(comment.parentId || ''), commentsCount: { $gt: 0 } };
      const updatedReel = await VideoReel.findOneAndUpdate(
        reelFilter,
        { $inc: { commentsCount: -1 } },
        { returnDocument: 'after' }
      )
        .select('commentsCount')
        .lean();
      updatedCount = updatedReel?.commentsCount || 0;
    }

    emitBroadcast('comment:deleted', {
      commentId,
      parentType: comment.parentType,
      parentId: comment.parentId,
      commentsCount: updatedCount
    });
    return res.json({ ok: true, commentsCount: updatedCount });
  } catch (err) {
    return next(err);
  }
});

router.post('/posts/:postId/share', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    const existingPost = await Post.findById(postId).lean();
    if (!existingPost || existingPost.isDeleted) return res.status(404).json({ error: 'Post not found.' });
    const access = await canViewerAccessPost(existingPost, req.userId);
    if (!access.allowed) {
      return res.status(403).json({ error: access.reason || 'Cannot share this post.' });
    }
    await Post.updateOne({ _id: postId }, { $inc: { sharesCount: 1 } });
    recordFeedInteraction({ userId: req.userId, targetUserId: existingPost.authorId, contentId: postId, action: 'share' });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/posts/:postId/hide', requireAuth, async (req, res, next) => {
  try {
    const postId = cleanString(req.params.postId, 64);
    const post = await Post.findById(postId).lean();
    await Promise.all([
      Post.updateOne({ _id: postId }, { $addToSet: { hiddenBy: req.userId } }),
      HiddenPost.findOneAndUpdate(
        { userId: req.userId, targetId: postId },
        { $setOnInsert: { userId: req.userId, targetId: postId } },
        { upsert: true }
      ),
      post
        ? AminciSignal.findOneAndUpdate(
            { userId: req.userId, targetType: 'post', targetId: postId },
            {
              $set: {
                authorId: post.authorId || '',
                category: post.category || 'Social',
                signal: 'negative',
                weight: 1
              }
            },
            { upsert: true }
          )
        : Promise.resolve()
    ]);
    if (post) {
      recordFeedInteraction({ userId: req.userId, targetUserId: post.authorId, contentId: postId, action: 'hide' });
    }
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.get('/me/preferences', requireAuth, async (req, res, next) => {
  try {
    const [likes, hidden, saved, savedReels, following] = await Promise.all([
      UserLike.find({ userId: req.userId }).select('targetType targetId').lean(),
      HiddenPost.find({ userId: req.userId }).select('targetId').lean(),
      SavedPost.find({ userId: req.userId }).select('postId').lean(),
      VideoReel.find({ savedBy: req.userId, isDeleted: { $ne: true } }).select('_id').lean(),
      UserFollow.find({ userId: req.userId }).select('targetUserId').lean()
    ]);

    return res.json({
      likedPostIds: likes.filter((l) => l.targetType === 'post').map((l) => l.targetId),
      likedVideoIds: likes.filter((l) => l.targetType === 'video').map((l) => l.targetId),
      likedCommentIds: likes.filter((l) => l.targetType === 'comment').map((l) => l.targetId),
      hiddenPostIds: hidden.map((h) => h.targetId),
      savedPostIds: saved.map((s) => s.postId),
      savedReelIds: savedReels.map((r) => String(r._id)),
      followingIds: following.map((f) => f.targetUserId)
    });
  } catch (err) {
    return next(err);
  }
});

router.scorePostForViewer = scorePostForViewer;
router.rankFeedPosts = rankFeedPosts;
router.FEED_FORMULA = FEED_FORMULA;

module.exports = router;
