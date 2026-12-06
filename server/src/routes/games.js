const express = require('express');
const mongoose = require('mongoose');
const { User, GameChallenge, WalletTransaction, serializeEntity } = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth } = require('../middleware/auth');
const { cleanString, cleanInt, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const { getDeviceKey, logSecurityEvent } = require('../utils/securityAudit');

const router = express.Router();
const SUPPORTED_GAMES = ['Free Fire', 'PUBG', 'EA FC', 'COD', 'eFootball'];

// GET /api/games/challenges
router.get('/challenges', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const blockedIds = Array.from(await getBlockedUserIdsFor(req.userId));
    const query = { visibility: 'public' };
    if (blockedIds.length > 0) query.creatorId = { $nin: blockedIds };
    const docs = await GameChallenge.find(query).sort({ createdAt: -1 }).limit(50).lean();
    return res.json({ challenges: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/games/challenges
router.post('/challenges', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['note', 'gameName'], routeName: 'games/challenges' })) {
      return;
    }

    const gameName = SUPPORTED_GAMES.includes(req.body.gameName) ? req.body.gameName : 'Free Fire';
    const mode = ['Challenge', 'Find Team'].includes(req.body.mode) ? req.body.mode : 'Challenge';
    const stakeCoins = cleanInt(req.body.stakeCoins, 0, 50000, 0);
    const note = cleanString(req.body.note, 200);

    if (stakeCoins > Number(req.user.coins || 0)) {
      return res.status(400).json({ error: 'Insufficient WeCoins for this challenge stake.' });
    }

    const doc = await GameChallenge.create({
      gameName,
      mode,
      creatorId: req.userId,
      creatorName: req.user.displayName || req.user.username,
      creatorIp: req.clientIp || '',
      creatorDeviceKey: req.clientDeviceKey || getDeviceKey(req) || '',
      city: `${req.user.countryFlag || '🌐'} ${req.user.city || 'Global'}`.slice(0, 60),
      note,
      stakeCoins,
      status: 'open',
      visibility: 'public'
    });
    return res.status(201).json({ challenge: serializeEntity(doc.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/games/challenges/:challengeId/accept
router.post('/challenges/:challengeId/accept', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const challengeId = cleanString(req.params.challengeId, 64);
    if (!mongoose.isValidObjectId(challengeId)) return res.status(404).json({ error: 'Challenge not found.' });

    const existing = await GameChallenge.findById(challengeId).lean();
    if (!existing) return res.status(404).json({ error: 'Challenge not found.' });
    if (existing.status !== 'open') {
      return res.status(400).json({ error: 'This challenge is no longer open.' });
    }
    if (existing.creatorId === req.userId) {
      return res.status(400).json({ error: 'You cannot accept your own challenge.' });
    }
    if (await areUsersBlocked(req.userId, existing.creatorId)) {
      return res.status(403).json({ error: 'Cannot accept challenge due to block settings.' });
    }

    const acceptorIp = req.clientIp || '';
    const acceptorDeviceKey = req.clientDeviceKey || getDeviceKey(req) || '';
    const sameIp = Boolean(existing.creatorIp && acceptorIp && existing.creatorIp === acceptorIp);
    const sameDevice = Boolean(existing.creatorDeviceKey && acceptorDeviceKey && existing.creatorDeviceKey === acceptorDeviceKey);

    if (sameIp || sameDevice) {
      await logSecurityEvent({
        userId: req.userId,
        action: 'SELF_CHALLENGE_BLOCKED',
        severity: 'critical',
        req,
        details: { challengeId, creatorId: existing.creatorId, sameIp, sameDevice }
      });
      return res.status(403).json({
        error: 'Self-challenges from the same device or network are blocked.'
      });
    }

    const updated = await GameChallenge.findOneAndUpdate(
      { _id: challengeId, status: 'open', creatorId: { $ne: req.userId } },
      {
        $set: {
          status: 'accepted',
          opponentId: req.userId,
          opponentName: req.user.displayName || req.user.username,
          opponentIp: acceptorIp,
          opponentDeviceKey: acceptorDeviceKey
        }
      },
      { new: true }
    ).lean();

    if (!updated) {
      return res.status(400).json({ error: 'This challenge is no longer open.' });
    }

    return res.json({ challenge: serializeEntity(updated) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/games/challenges/:challengeId/complete
router.post('/challenges/:challengeId/complete', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const challengeId = cleanString(req.params.challengeId, 64);
    if (!mongoose.isValidObjectId(challengeId)) return res.status(404).json({ error: 'Challenge not found.' });

    const existing = await GameChallenge.findById(challengeId).lean();
    if (!existing) return res.status(404).json({ error: 'Challenge not found.' });
    if (existing.creatorId !== req.userId && existing.opponentId !== req.userId) {
      return res.status(403).json({ error: 'Only match participants can complete this challenge.' });
    }
    if (existing.status === 'open' || !existing.opponentId || existing.opponentId === existing.creatorId) {
      return res.status(400).json({ error: 'Challenge must be accepted by another player before completion.' });
    }
    if (existing.status === 'completed') {
      return res.status(400).json({ error: 'Challenge is already completed.' });
    }

    const sameIp = Boolean(existing.creatorIp && existing.opponentIp && existing.creatorIp === existing.opponentIp);
    const sameDevice = Boolean(
      existing.creatorDeviceKey && existing.opponentDeviceKey && existing.creatorDeviceKey === existing.opponentDeviceKey
    );
    if (sameIp || sameDevice) {
      await logSecurityEvent({
        userId: req.userId,
        action: 'SELF_CHALLENGE_COMPLETION_BLOCKED',
        severity: 'critical',
        req,
        details: { challengeId }
      });
      return res.status(403).json({ error: 'Match reward rejected due to same-device/same-IP policy.' });
    }

    const updated = await GameChallenge.findOneAndUpdate(
      {
        _id: challengeId,
        status: 'accepted',
        opponentId: { $ne: null },
        $or: [{ creatorId: req.userId }, { opponentId: req.userId }]
      },
      {
        $set: {
          status: 'completed',
          winnerId: req.userId,
          completionIdempotencyKey: `challenge_win_${challengeId}`
        }
      },
      { new: true }
    ).lean();

    if (!updated) {
      return res.status(400).json({ error: 'Challenge is already completed or unavailable.' });
    }

    try {
      await WalletTransaction.create({
        userId: req.userId,
        title: 'Arena Victory Reward (+50)',
        txType: 'earn',
        amount: 50,
        idempotencyKey: `challenge_win_${challengeId}`
      });
      await User.updateOne({ userId: req.userId }, { $inc: { coins: 50, rankPoints: 25 } });
    } catch (txErr) {
      if (!txErr || txErr.code !== 11000) throw txErr;
    }

    return res.json({ challenge: serializeEntity(updated) });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
