const express = require('express');
const mongoose = require('mongoose');
const { User, GameChallenge, WalletTransaction, serializeEntity } = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth } = require('../middleware/auth');
const { cleanString, cleanInt } = require('../middleware/sanitize');

const router = express.Router();
const SUPPORTED_GAMES = ['Free Fire', 'PUBG', 'EA FC', 'COD', 'eFootball'];

// GET /api/games/challenges
router.get('/challenges', requireDatabase, requireAuth, async (_req, res, next) => {
  try {
    const docs = await GameChallenge.find({ visibility: 'public' }).sort({ createdAt: -1 }).limit(50).lean();
    return res.json({ challenges: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/games/challenges
router.post('/challenges', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const gameName = SUPPORTED_GAMES.includes(req.body.gameName) ? req.body.gameName : 'Free Fire';
    const mode = ['Challenge', 'Find Team'].includes(req.body.mode) ? req.body.mode : 'Challenge';
    const stakeCoins = cleanInt(req.body.stakeCoins, 0, 50000, 0);
    const note = cleanString(req.body.note, 200);

    const doc = await GameChallenge.create({
      gameName,
      mode,
      creatorId: req.userId,
      creatorName: req.user.displayName || req.user.username,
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
    const challenge = await GameChallenge.findById(challengeId);
    if (!challenge) return res.status(404).json({ error: 'Challenge not found.' });
    if (challenge.creatorId === req.userId) {
      return res.status(400).json({ error: 'You cannot accept your own challenge.' });
    }
    if (challenge.status !== 'open') {
      return res.status(400).json({ error: 'This challenge is no longer open.' });
    }

    challenge.status = 'accepted';
    challenge.opponentId = req.userId;
    challenge.opponentName = req.user.displayName || req.user.username;
    await challenge.save();
    return res.json({ challenge: serializeEntity(challenge.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/games/challenges/:challengeId/complete
router.post('/challenges/:challengeId/complete', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const challengeId = cleanString(req.params.challengeId, 64);
    if (!mongoose.isValidObjectId(challengeId)) return res.status(404).json({ error: 'Challenge not found.' });
    const challenge = await GameChallenge.findById(challengeId);
    if (!challenge) return res.status(404).json({ error: 'Challenge not found.' });
    if (challenge.creatorId !== req.userId && challenge.opponentId !== req.userId) {
      return res.status(403).json({ error: 'Only match participants can complete this challenge.' });
    }
    if (challenge.status === 'completed') {
      return res.status(400).json({ error: 'Challenge is already completed.' });
    }

    challenge.status = 'completed';
    challenge.winnerId = req.userId;
    await challenge.save();

    await Promise.all([
      User.updateOne({ userId: req.userId }, { $inc: { coins: 50, rankPoints: 25 } }),
      WalletTransaction.create({
        userId: req.userId,
        title: 'Arena Victory Reward (+50)',
        txType: 'earn',
        amount: 50
      })
    ]);

    return res.json({ challenge: serializeEntity(challenge.toObject()) });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
