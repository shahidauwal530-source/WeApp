const express = require('express');
const {
  User,
  GameChallenge,
  WalletTransaction,
  Match,
  MatchResult,
  GameRating,
  Presence,
  Friendship,
  serializeEntity
} = require('../models');
const { requireAuth } = require('../middleware/auth');
const { cleanString, cleanInt, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const { canView, getFriendIdsFor } = require('../utils/privacy');
const { getClientIp, getDeviceKey } = require('../utils/securityAudit');
const { notifyUser } = require('../services/notificationService');
const { createIdempotentWalletTransaction } = require('../utils/walletTx');

const router = express.Router();

const ELO_CONFIG = Object.freeze({
  startingRating: 1000,
  kFactor: 32
});

function getIsoWeekKey(date = new Date()) {
  const utc = new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth(), date.getUTCDate()));
  const dayNum = utc.getUTCDay() || 7;
  utc.setUTCDate(utc.getUTCDate() + 4 - dayNum);
  const yearStart = new Date(Date.UTC(utc.getUTCFullYear(), 0, 1));
  const weekNo = Math.ceil(((utc - yearStart) / 86400000 + 1) / 7);
  return `${utc.getUTCFullYear()}-W${String(weekNo).padStart(2, '0')}`;
}

function getMonthKey(date = new Date()) {
  return date.toISOString().slice(0, 7);
}

/**
 * Standard Elo formula:
 *   expectedA = 1 / (1 + 10 ^ ((ratingB - ratingA) / 400))
 *   deltaA    = round(K * (scoreA - expectedA))
 *   newA      = max(0, ratingA + deltaA)
 */
function calculateElo(ratingA, ratingB, scoreA, kFactor = ELO_CONFIG.kFactor) {
  const rA = Number.isFinite(Number(ratingA)) ? Number(ratingA) : ELO_CONFIG.startingRating;
  const rB = Number.isFinite(Number(ratingB)) ? Number(ratingB) : ELO_CONFIG.startingRating;
  const expectedA = 1 / (1 + Math.pow(10, (rB - rA) / 400));
  const deltaA = Math.round(kFactor * (scoreA - expectedA));
  return {
    ratingBefore: rA,
    ratingAfter: Math.max(0, rA + deltaA),
    delta: deltaA,
    expectedScore: Number(expectedA.toFixed(4))
  };
}

function shortenName(name, maxLen = 18) {
  const s = String(name || '').trim();
  if (s.length <= maxLen) return s;
  return `${s.slice(0, maxLen - 1).trim()}…`;
}

async function applyEloForMatch({ matchId, winnerId, loserId, gameName }) {
  const now = new Date();
  const weekKey = getIsoWeekKey(now);
  const monthKey = getMonthKey(now);
  const safeGame = gameName || 'ALL';

  const scopes = safeGame === 'ALL' ? ['ALL'] : ['ALL', safeGame];
  let primarySummary = null;

  for (const scopeGame of scopes) {
    const [winnerDoc, loserDoc] = await Promise.all([
      GameRating.findOne({ userId: winnerId, gameName: scopeGame }).lean().catch(() => null),
      GameRating.findOne({ userId: loserId, gameName: scopeGame }).lean().catch(() => null)
    ]);

    const winnerBefore = winnerDoc ? Number(winnerDoc.rating ?? ELO_CONFIG.startingRating) : ELO_CONFIG.startingRating;
    const loserBefore = loserDoc ? Number(loserDoc.rating ?? ELO_CONFIG.startingRating) : ELO_CONFIG.startingRating;

    const winnerElo = calculateElo(winnerBefore, loserBefore, 1);
    const loserElo = calculateElo(loserBefore, winnerBefore, 0);

    const winnerWeekly = winnerDoc && winnerDoc.weekKey === weekKey ? Number(winnerDoc.weeklyPoints || 0) : 0;
    const winnerMonthly = winnerDoc && winnerDoc.monthKey === monthKey ? Number(winnerDoc.monthlyPoints || 0) : 0;
    const loserWeekly = loserDoc && loserDoc.weekKey === weekKey ? Number(loserDoc.weeklyPoints || 0) : 0;
    const loserMonthly = loserDoc && loserDoc.monthKey === monthKey ? Number(loserDoc.monthlyPoints || 0) : 0;

    await Promise.all([
      GameRating.findOneAndUpdate(
        { userId: winnerId, gameName: scopeGame },
        {
          $set: {
            rating: winnerElo.ratingAfter,
            weeklyPoints: Math.max(0, winnerWeekly + Math.max(1, winnerElo.delta)),
            monthlyPoints: Math.max(0, winnerMonthly + Math.max(1, winnerElo.delta)),
            weekKey,
            monthKey,
            lastMatchAt: now
          },
          $inc: { matchesPlayed: 1, wins: 1 }
        },
        { upsert: true, new: true }
      ).catch(() => {}),
      GameRating.findOneAndUpdate(
        { userId: loserId, gameName: scopeGame },
        {
          $set: {
            rating: loserElo.ratingAfter,
            weeklyPoints: Math.max(0, loserWeekly + loserElo.delta),
            monthlyPoints: Math.max(0, loserMonthly + loserElo.delta),
            weekKey,
            monthKey,
            lastMatchAt: now
          },
          $inc: { matchesPlayed: 1, losses: 1 }
        },
        { upsert: true, new: true }
      ).catch(() => {})
    ]);

    if (scopeGame === 'ALL') {
      primarySummary = { winner: winnerElo, loser: loserElo, weekKey, monthKey };
      if (matchId && MatchResult && typeof MatchResult.create === 'function') {
        await Promise.all([
          MatchResult.create({
            matchId: String(matchId),
            userId: winnerId,
            opponentId: loserId,
            gameName: safeGame,
            outcome: 'win',
            pointsBefore: winnerElo.ratingBefore,
            pointsAfter: winnerElo.ratingAfter,
            delta: winnerElo.delta,
            weekKey,
            monthKey
          }).catch(() => {}),
          MatchResult.create({
            matchId: String(matchId),
            userId: loserId,
            opponentId: winnerId,
            gameName: safeGame,
            outcome: 'loss',
            pointsBefore: loserElo.ratingBefore,
            pointsAfter: loserElo.ratingAfter,
            delta: loserElo.delta,
            weekKey,
            monthKey
          }).catch(() => {})
        ]);
      }
      await User.updateOne({ userId: winnerId }, { $set: { rankPoints: winnerElo.ratingAfter } }).catch(() => {});
      await User.updateOne({ userId: loserId }, { $set: { rankPoints: loserElo.ratingAfter } }).catch(() => {});
    }
  }

  return primarySummary;
}

router.get('/leaderboard', requireAuth, async (req, res, next) => {
  try {
    const scope = ['friends', 'city', 'global'].includes(String(req.query.scope || '').toLowerCase())
      ? String(req.query.scope).toLowerCase()
      : 'friends';
    const period = ['week', 'month', 'all'].includes(String(req.query.period || '').toLowerCase())
      ? String(req.query.period).toLowerCase()
      : 'week';
    const game = cleanString(req.query.game, 40, 'ALL') || 'ALL';
    const weekKey = getIsoWeekKey();
    const monthKey = getMonthKey();

    const [blocked, friendIds, viewerRatingDoc] = await Promise.all([
      getBlockedUserIdsFor(req.userId),
      getFriendIdsFor(req.userId),
      GameRating.findOne({ userId: req.userId, gameName: game }).lean().catch(() => null)
    ]);

    const viewerMatchesPlayed = Number(viewerRatingDoc?.matchesPlayed || 0);
    const queryFilter = { gameName: game, matchesPlayed: { $gte: 1 } };
    if (period === 'week') queryFilter.weekKey = weekKey;
    if (period === 'month') queryFilter.monthKey = monthKey;

    const ratingDocs = await GameRating.find(queryFilter).limit(400).lean();
    if (!ratingDocs || ratingDocs.length === 0) {
      return res.json({
        scope,
        period,
        game,
        entries: [],
        viewerRank: null,
        notRanked: viewerMatchesPlayed < 1,
        viewerMatchesPlayed,
        formula: ELO_CONFIG
      });
    }

    const dedupMap = new Map();
    for (const r of ratingDocs) {
      if (!r.userId || blocked.has(r.userId)) continue;
      const pts =
        period === 'week'
          ? Number(r.weeklyPoints || 0)
          : period === 'month'
          ? Number(r.monthlyPoints || 0)
          : Number(r.rating || 0);
      if (pts <= 0 && period !== 'all') continue;
      const existing = dedupMap.get(r.userId);
      if (!existing || pts > existing.points) {
        dedupMap.set(r.userId, { ...r, points: pts });
      }
    }

    const userIds = Array.from(dedupMap.keys());
    const userDocs = userIds.length > 0
      ? await User.find({
          userId: { $in: userIds },
          accountStatus: { $nin: ['deleted', 'deactivated'] }
        })
          .select('userId username displayName photoUrl photoURL city privacyLeaderboard privacyProfileInfo')
          .lean()
      : [];
    const userMap = new Map(userDocs.map((u) => [u.userId, u]));
    const viewerCity = String(req.user?.city || '').trim().toLowerCase();

    const eligible = [];
    for (const [uid, ratingDoc] of dedupMap.entries()) {
      const owner = userMap.get(uid);
      if (!owner) continue;

      if (scope === 'friends' && uid !== req.userId && !friendIds.has(uid)) continue;
      if (scope === 'city') {
        const ownerCity = String(owner.city || '').trim().toLowerCase();
        if (!viewerCity || !ownerCity || ownerCity !== viewerCity) continue;
      }

      if (uid !== req.userId) {
        const allowed = await canView(req.userId, uid, 'leaderboard', {
          owner,
          isFriend: friendIds.has(uid),
          skipBlockCheck: true
        });
        if (!allowed) continue;
      }

      const canSeeCity =
        uid === req.userId ||
        (await canView(req.userId, uid, 'profileInfo', {
          owner,
          isFriend: friendIds.has(uid),
          skipBlockCheck: true
        }));

      eligible.push({
        userId: uid,
        username: owner.username || '',
        displayName: shortenName(owner.displayName || owner.username || 'Player'),
        photoUrl: owner.photoUrl || owner.photoURL || '',
        city: canSeeCity ? owner.city || '' : '',
        rating: Number(ratingDoc.rating || ELO_CONFIG.startingRating),
        points: Number(ratingDoc.points || 0),
        wins: Number(ratingDoc.wins || 0),
        losses: Number(ratingDoc.losses || 0),
        matchesPlayed: Number(ratingDoc.matchesPlayed || 0),
        canChallenge: uid !== req.userId
      });
    }

    eligible.sort((a, b) => b.points - a.points || b.wins - a.wins);
    const ranked = eligible.slice(0, 100).map((entry, idx) => ({ ...entry, rank: idx + 1 }));
    const viewerEntry = ranked.find((e) => e.userId === req.userId);

    return res.json({
      scope,
      period,
      game,
      weekKey,
      monthKey,
      entries: ranked,
      viewerRank: viewerEntry ? viewerEntry.rank : null,
      notRanked: viewerMatchesPlayed < 1 || !viewerEntry,
      viewerMatchesPlayed,
      formula: ELO_CONFIG
    });
  } catch (err) {
    return next(err);
  }
});

router.get('/matchmaking', requireAuth, async (req, res, next) => {
  try {
    const gameName = cleanString(req.query.gameName, 40, 'ALL') || 'ALL';
    const waitSeconds = cleanInt(req.query.waitSeconds, 0, 300, 0);
    const maxDiff = waitSeconds >= 20 ? 500 : waitSeconds >= 10 ? 250 : 100;

    const [blocked, friendIds, viewerRatingDoc, allRatings, onlineDocs] = await Promise.all([
      getBlockedUserIdsFor(req.userId),
      getFriendIdsFor(req.userId),
      GameRating.findOne({ userId: req.userId, gameName }).lean().catch(() => null),
      GameRating.find({ gameName }).limit(200).lean().catch(() => []),
      Presence && typeof Presence.find === 'function'
        ? Presence.find({ isOnline: true }).select('userId').lean().catch(() => [])
        : Promise.resolve([])
    ]);

    const viewerRating = Number(viewerRatingDoc?.rating ?? ELO_CONFIG.startingRating);
    const onlineSet = new Set((onlineDocs || []).map((p) => p.userId).filter(Boolean));
    const ratingByUser = new Map();
    for (const r of allRatings || []) {
      if (r.userId && r.userId !== req.userId) ratingByUser.set(r.userId, r);
    }

    const candidateUsers = await User.find({
      userId: { $ne: req.userId },
      accountStatus: { $nin: ['deleted', 'deactivated'] }
    })
      .select('userId username displayName photoUrl photoURL city privacyLeaderboard privacyProfileInfo')
      .limit(200)
      .lean();

    const viewerCity = String(req.user?.city || '').trim().toLowerCase();
    const matches = [];

    for (const owner of candidateUsers) {
      if (blocked.has(owner.userId)) continue;
      if (owner.privacyLeaderboard === 'Nobody') continue;
      const allowed = await canView(req.userId, owner.userId, 'leaderboard', {
        owner,
        isFriend: friendIds.has(owner.userId),
        skipBlockCheck: true
      });
      if (!allowed) continue;

      const rDoc = ratingByUser.get(owner.userId);
      const oppRating = Number(rDoc?.rating ?? ELO_CONFIG.startingRating);
      const diff = Math.abs(oppRating - viewerRating);
      if (diff > maxDiff) continue;

      const sameCity = Boolean(viewerCity && owner.city && String(owner.city).trim().toLowerCase() === viewerCity);
      const isOnline = onlineSet.has(owner.userId);
      const score = (isOnline ? 40 : 0) + (sameCity ? 25 : 0) - diff * 0.05;

      const canSeeCity = await canView(req.userId, owner.userId, 'profileInfo', {
        owner,
        isFriend: friendIds.has(owner.userId),
        skipBlockCheck: true
      });

      matches.push({
        userId: owner.userId,
        username: owner.username || '',
        displayName: shortenName(owner.displayName || owner.username || 'Player'),
        photoUrl: owner.photoUrl || owner.photoURL || '',
        city: canSeeCity ? owner.city || '' : '',
        rating: oppRating,
        ratingDiff: diff,
        sameCity,
        isOnline,
        isBot: false,
        matchScore: Number(score.toFixed(2))
      });
    }

    matches.sort((a, b) => b.matchScore - a.matchScore || a.ratingDiff - b.ratingDiff);
    return res.json({
      gameName,
      viewerRating,
      waitSeconds,
      ratingRange: maxDiff,
      opponents: matches.slice(0, 20)
    });
  } catch (err) {
    return next(err);
  }
});

router.get('/find-team', requireAuth, async (req, res, next) => {
  try {
    const gameName = cleanString(req.query.gameName, 40, 'ALL') || 'ALL';
    const [blocked, friendIds, viewerRatingDoc, allRatings, onlineDocs, allFriendships] = await Promise.all([
      getBlockedUserIdsFor(req.userId),
      getFriendIdsFor(req.userId),
      GameRating.findOne({ userId: req.userId, gameName }).lean().catch(() => null),
      GameRating.find({ gameName }).limit(200).lean().catch(() => []),
      Presence && typeof Presence.find === 'function'
        ? Presence.find({ isOnline: true }).select('userId').lean().catch(() => [])
        : Promise.resolve([]),
      Friendship.find({}).select('userIds').limit(1000).lean().catch(() => [])
    ]);

    const viewerRating = Number(viewerRatingDoc?.rating ?? ELO_CONFIG.startingRating);
    const onlineSet = new Set((onlineDocs || []).map((p) => p.userId).filter(Boolean));
    const ratingMap = new Map((allRatings || []).map((r) => [r.userId, Number(r.rating ?? ELO_CONFIG.startingRating)]));

    const friendsByUser = new Map();
    for (const fs of allFriendships || []) {
      const [u1, u2] = fs.userIds || [];
      if (!u1 || !u2) continue;
      if (!friendsByUser.has(u1)) friendsByUser.set(u1, new Set());
      if (!friendsByUser.has(u2)) friendsByUser.set(u2, new Set());
      friendsByUser.get(u1).add(u2);
      friendsByUser.get(u2).add(u1);
    }

    const candidates = await User.find({
      userId: { $ne: req.userId },
      accountStatus: { $nin: ['deleted', 'deactivated'] }
    })
      .select('userId username displayName photoUrl photoURL city privacyLeaderboard privacyProfileInfo')
      .limit(200)
      .lean();

    const viewerCity = String(req.user?.city || '').trim().toLowerCase();
    const teammates = [];
    for (const owner of candidates) {
      if (blocked.has(owner.userId) || owner.privacyLeaderboard === 'Nobody') continue;
      const allowed = await canView(req.userId, owner.userId, 'leaderboard', {
        owner,
        isFriend: friendIds.has(owner.userId),
        skipBlockCheck: true
      });
      if (!allowed) continue;

      let mutualFriendsCount = 0;
      const otherSet = friendsByUser.get(owner.userId);
      if (otherSet && friendIds.size > 0) {
        for (const fid of friendIds) {
          if (otherSet.has(fid)) mutualFriendsCount += 1;
        }
      }
      const sameCity = Boolean(viewerCity && owner.city && String(owner.city).trim().toLowerCase() === viewerCity);
      const rating = ratingMap.get(owner.userId) ?? ELO_CONFIG.startingRating;
      const ratingDiff = Math.abs(rating - viewerRating);
      const isOnline = onlineSet.has(owner.userId);
      const score = mutualFriendsCount * 15 + (sameCity ? 20 : 0) + (isOnline ? 15 : 0) + Math.max(0, 20 - ratingDiff / 25);

      teammates.push({
        userId: owner.userId,
        username: owner.username || '',
        displayName: shortenName(owner.displayName || owner.username || 'Player'),
        photoUrl: owner.photoUrl || owner.photoURL || '',
        city: sameCity ? owner.city || '' : '',
        rating,
        mutualFriendsCount,
        sameCity,
        isOnline,
        score: Number(score.toFixed(2))
      });
    }

    teammates.sort((a, b) => b.score - a.score);
    return res.json({ gameName, teammates: teammates.slice(0, 30) });
  } catch (err) {
    return next(err);
  }
});

router.get('/live-matches', requireAuth, async (req, res, next) => {
  try {
    const blocked = await getBlockedUserIdsFor(req.userId);
    const activeChallenges = await GameChallenge.find({ status: 'accepted', visibility: 'public' })
      .sort({ updatedAt: -1 })
      .limit(50)
      .lean();
    const matches = activeChallenges
      .filter((c) => !blocked.has(c.creatorId) && !(c.opponentId && blocked.has(c.opponentId)))
      .map((c) => serializeEntity(c));
    return res.json({ matches });
  } catch (err) {
    return next(err);
  }
});

router.get('/challenges', requireAuth, async (req, res, next) => {
  try {
    const [blocked, friendIds] = await Promise.all([
      getBlockedUserIdsFor(req.userId),
      getFriendIdsFor(req.userId)
    ]);
    const docs = await GameChallenge.find({ visibility: 'public' }).sort({ createdAt: -1 }).limit(80).lean();
    const nonBlocked = docs.filter((c) => !blocked.has(c.creatorId) && !(c.opponentId && blocked.has(c.opponentId)));
    const creatorIds = Array.from(new Set(nonBlocked.map((c) => c.creatorId).filter(Boolean)));
    const creators = creatorIds.length > 0
      ? await User.find({ userId: { $in: creatorIds } }).select('userId privacyLeaderboard').lean()
      : [];
    const creatorMap = new Map(creators.map((u) => [u.userId, u]));
    const challenges = [];
    for (const c of nonBlocked) {
      if (c.creatorId === req.userId || c.opponentId === req.userId) {
        challenges.push(serializeEntity(c));
        continue;
      }
      const owner = creatorMap.get(c.creatorId);
      if (!owner) continue;
      const allowed = await canView(req.userId, c.creatorId, 'leaderboard', {
        owner,
        isFriend: friendIds.has(c.creatorId),
        skipBlockCheck: true
      });
      if (allowed) challenges.push(serializeEntity(c));
    }
    return res.json({ challenges });
  } catch (err) {
    return next(err);
  }
});

router.post('/challenges', requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['gameName', 'mode', 'note'], routeName: 'create_challenge' })) {
      return;
    }

    const rawGame = cleanString(req.body.gameName, 40, 'Free Fire');
    const gameName = rawGame.toUpperCase() === 'COD' || rawGame.toUpperCase() === 'CO' ? 'CODM' : rawGame;

    const stakeCoins = cleanInt(req.body.stakeCoins, 0, 50000, 0);
    if (stakeCoins > 0) {
      const debited = await User.findOneAndUpdate(
        { userId: req.userId, coins: { $gte: stakeCoins } },
        { $inc: { coins: -stakeCoins } },
        { new: true }
      );
      if (!debited) {
        return res.status(400).json({ error: 'Insufficient WeCoins for this challenge stake.' });
      }
      await createIdempotentWalletTransaction(WalletTransaction, {
        userId: req.userId,
        title: `Game Challenge Stake (${gameName})`,
        txType: 'spend',
        amount: -stakeCoins,
        idempotencyKey: cleanString(req.body?.idempotencyKey, 120, '') || undefined
      });
    }

    let opponentId = null;
    let opponentName = null;
    const rawOpponentId = cleanString(req.body.opponentId, 80, '');
    if (rawOpponentId) {
      const oppUser = await User.findOne({
        $or: [{ userId: rawOpponentId }, { firebaseUid: rawOpponentId }],
        accountStatus: { $nin: ['deleted', 'deactivated'] }
      }).select('userId displayName username').lean();
      if (!oppUser) {
        return res.status(404).json({ error: 'Opponent not found.' });
      }
      if (oppUser.userId === req.userId) {
        return res.status(400).json({ error: 'You cannot challenge yourself.' });
      }
      if (await areUsersBlocked(req.userId, oppUser.userId)) {
        return res.status(403).json({ error: 'Cannot challenge a blocked user.' });
      }
      if (!(await canView(req.userId, oppUser.userId, 'leaderboard', { skipBlockCheck: true }))) {
        return res.status(403).json({ error: 'This player is not accepting challenges right now.' });
      }
      opponentId = oppUser.userId;
      opponentName = oppUser.displayName || oppUser.username || 'Player';
    }

    const created = await GameChallenge.create({
      gameName,
      mode: cleanString(req.body.mode, 30, '1v1'),
      creatorId: req.userId,
      creatorName: req.user.displayName,
      creatorIp: getClientIp(req),
      creatorDeviceKey: getDeviceKey(req),
      ...(opponentId ? { opponentId, opponentName } : {}),
      city: req.user.city || 'Global',
      note: cleanString(req.body.note, 200, ''),
      stakeCoins,
      status: 'open'
    });

    if (opponentId) {
      notifyUser({
        receiverId: opponentId,
        actorId: req.userId,
        actorName: req.user.displayName,
        avatarUrl: req.user.photoUrl || req.user.photoURL || '',
        notifType: 'challenge',
        title: `New ${gameName} Challenge!`,
        body: `${req.user.displayName} challenged you in ${gameName}.`,
        targetId: String(created._id)
      }).catch(() => {});
    }

    return res.status(201).json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/invite', requireAuth, async (req, res, next) => {
  try {
    const rawTarget = cleanString(req.body.targetUserId, 80, '');
    const rawGame = cleanString(req.body.gameName, 40, 'Free Fire');
    const gameName = rawGame.toUpperCase() === 'COD' || rawGame.toUpperCase() === 'CO' ? 'CODM' : rawGame;
    if (!rawTarget || rawTarget === req.userId) {
      return res.status(400).json({ error: 'Invalid player to invite.' });
    }
    const targetUser = await User.findOne({
      $or: [{ userId: rawTarget }, { firebaseUid: rawTarget }],
      accountStatus: { $nin: ['deleted', 'deactivated'] }
    }).select('userId displayName').lean();
    if (!targetUser) {
      return res.status(404).json({ error: 'Player not found.' });
    }
    if (targetUser.userId === req.userId) {
      return res.status(400).json({ error: 'You cannot invite yourself.' });
    }
    if (await areUsersBlocked(req.userId, targetUser.userId)) {
      return res.status(403).json({ error: 'Cannot invite a blocked user.' });
    }
    if (!(await canView(req.userId, targetUser.userId, 'leaderboard', { skipBlockCheck: true }))) {
      return res.status(403).json({ error: 'This player is not accepting team invites right now.' });
    }

    await notifyUser({
      receiverId: targetUser.userId,
      actorId: req.userId,
      actorName: req.user.displayName,
      avatarUrl: req.user.photoUrl || req.user.photoURL || '',
      notifType: 'challenge',
      title: `${gameName} Team Invite`,
      body: `${req.user.displayName} invited you to join their ${gameName} team!`,
      targetId: req.userId
    });

    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/challenges/:challengeId/accept', requireAuth, async (req, res, next) => {
  try {
    const challengeId = cleanString(req.params.challengeId, 64);
    const challenge = await GameChallenge.findById(challengeId);
    if (!challenge) return res.status(404).json({ error: 'Challenge not found.' });
    if (challenge.status !== 'open') return res.status(400).json({ error: 'Challenge is no longer open.' });
    if (challenge.creatorId === req.userId) {
      return res.status(400).json({ error: 'You cannot accept your own challenge.' });
    }
    if (await areUsersBlocked(req.userId, challenge.creatorId)) {
      return res.status(403).json({ error: 'Cannot accept challenge from blocked user.' });
    }
    if (!(await canView(req.userId, challenge.creatorId, 'leaderboard', { skipBlockCheck: true }))) {
      return res.status(403).json({ error: 'This challenge is not available due to privacy settings.' });
    }
    const oppDeviceKey = getDeviceKey(req);
    if (challenge.creatorDeviceKey && oppDeviceKey && challenge.creatorDeviceKey === oppDeviceKey) {
      return res.status(403).json({ error: 'Challenges cannot be accepted from the same device.' });
    }

    const stake = Number(challenge.stakeCoins || 0);
    if (stake > 0) {
      const debited = await User.findOneAndUpdate(
        { userId: req.userId, coins: { $gte: stake } },
        { $inc: { coins: -stake } },
        { new: true }
      );
      if (!debited) {
        return res.status(400).json({ error: 'Insufficient WeCoins to match this stake.' });
      }
      await createIdempotentWalletTransaction(WalletTransaction, {
        userId: req.userId,
        title: `Matched Stake: ${challenge.gameName}`,
        txType: 'spend',
        amount: -stake,
        idempotencyKey: cleanString(req.body?.idempotencyKey, 120, '') || `accept_stake_${challengeId}_${req.userId}`
      });
    }

    challenge.status = 'accepted';
    challenge.opponentId = req.userId;
    challenge.opponentName = req.user.displayName;
    challenge.opponentIp = getClientIp(req);
    challenge.opponentDeviceKey = getDeviceKey(req);
    await challenge.save();

    await notifyUser({
      receiverId: challenge.creatorId,
      actorId: req.userId,
      actorName: req.user.displayName,
      notifType: 'challenge',
      title: 'Challenge Accepted',
      body: `${req.user.displayName} accepted your ${challenge.gameName} challenge.`,
      targetId: challengeId
    });

    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/challenges/:challengeId/complete', requireAuth, async (req, res, next) => {
  try {
    const challengeId = cleanString(req.params.challengeId, 64);
    const challenge = await GameChallenge.findById(challengeId);
    if (!challenge) return res.status(404).json({ error: 'Challenge not found.' });
    if (challenge.status !== 'accepted') {
      return res.status(400).json({ error: 'Challenge must be accepted before completing.' });
    }
    if (challenge.creatorId !== req.userId && challenge.opponentId !== req.userId) {
      return res.status(403).json({ error: 'Only challenge participants can complete this match.' });
    }

    const requestedWinner = cleanString(req.body?.winnerId, 80, req.userId);
    if (requestedWinner !== challenge.creatorId && requestedWinner !== challenge.opponentId) {
      return res.status(400).json({ error: 'Winner must be one of the match participants.' });
    }

    const isCreator = challenge.creatorId === req.userId;
    if (isCreator) {
      challenge.creatorConfirmedWinnerId = requestedWinner;
    } else {
      challenge.opponentConfirmedWinnerId = requestedWinner;
    }

    const creatorPick = challenge.creatorConfirmedWinnerId || '';
    const opponentPick = challenge.opponentConfirmedWinnerId || '';
    if (!creatorPick || !opponentPick) {
      await challenge.save();
      const otherId = isCreator ? challenge.opponentId : challenge.creatorId;
      if (otherId) {
        notifyUser({
          receiverId: otherId,
          actorId: req.userId,
          actorName: req.user.displayName,
          notifType: 'challenge',
          title: `Confirm ${challenge.gameName} Result`,
          body: `${req.user.displayName} submitted the match result. Please confirm the winner.`,
          targetId: challengeId
        }).catch(() => {});
      }
      return res.json({ ok: true, pendingConfirmation: true, winnerId: requestedWinner });
    }
    if (creatorPick !== opponentPick) {
      await challenge.save();
      return res.status(409).json({
        error: 'Both players reported different winners. Please agree on the result before completing.',
        disputed: true
      });
    }

    const winnerId = creatorPick;
    const loserId = challenge.creatorId === winnerId ? challenge.opponentId : challenge.creatorId;
    const updated = await GameChallenge.findOneAndUpdate(
      { _id: challengeId, status: 'accepted' },
      { $set: { status: 'completed', winnerId, creatorConfirmedWinnerId: creatorPick, opponentConfirmedWinnerId: opponentPick } },
      { new: true }
    );
    if (!updated) {
      return res.status(409).json({ error: 'Challenge was already completed.' });
    }

    const prizeCoins = Math.max(0, Number(challenge.stakeCoins || 0) * 2) + 20;
    await User.updateOne({ userId: winnerId }, { $inc: { coins: prizeCoins } });
    await createIdempotentWalletTransaction(WalletTransaction, {
      userId: winnerId,
      title: `Won ${challenge.gameName} Challenge`,
      txType: 'earn',
      amount: prizeCoins,
      idempotencyKey: `match_prize_${challengeId}_${winnerId}`
    });

    if (Match && typeof Match.create === 'function' && loserId) {
      await Match.create({
        gameName: challenge.gameName || 'ALL',
        mode: challenge.mode || '1v1',
        player1Id: challenge.creatorId,
        player2Id: challenge.opponentId,
        player1ConfirmedWinnerId: creatorPick,
        player2ConfirmedWinnerId: opponentPick,
        winnerId,
        status: 'completed',
        stakeCoins: Number(challenge.stakeCoins || 0),
        completedAt: new Date()
      }).catch(() => {});
    }

    const elo = loserId
      ? await applyEloForMatch({
          matchId: challengeId,
          winnerId,
          loserId,
          gameName: challenge.gameName || 'ALL'
        })
      : null;

    if (loserId) {
      notifyUser({
        receiverId: loserId,
        actorId: winnerId,
        actorName: req.user.displayName,
        notifType: 'challenge',
        title: `${challenge.gameName} Result`,
        body: `Match confirmed! Winner earned ${prizeCoins} WeCoins.`,
        targetId: challengeId
      }).catch(() => {});
    }

    return res.json({ ok: true, winnerId, elo });
  } catch (err) {
    return next(err);
  }
});

router.calculateElo = calculateElo;
router.getIsoWeekKey = getIsoWeekKey;
router.getMonthKey = getMonthKey;
router.ELO_CONFIG = ELO_CONFIG;

module.exports = router;
