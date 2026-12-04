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

    const updated = await GameChallenge.findOneAndUpdate(
      { _id: challengeId, status: 'open', creatorId: { $ne: req.userId } },
      {
        $set: {
          status: 'accepted',
          opponentId: req.userId,
          opponentName: req.user.displayName || req.user.username
        }
      },
      { new: true }
    ).lean();

    if (!updated) {
      const existing = await GameChallenge.findById(challengeId).select('creatorId status').lean();
      if (!existing) return res.status(404).json({ error: 'Challenge not found.' });
      if (existing.creatorId === req.userId) {
        return res.status(400).json({ error: 'You cannot accept your own challenge.' });
      }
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

    const updated = await GameChallenge.findOneAndUpdate(
      {
        _id: challengeId,
        status: { $ne: 'completed' },
        $or: [{ creatorId: req.userId }, { opponentId: req.userId }]
      },
      {
        $set: {
          status: 'completed',
          winnerId: req.userId
        }
      },
      { new: true }
    ).lean();

    if (!updated) {
      const existing = await GameChallenge.findById(challengeId).select('creatorId opponentId status').lean();
      if (!existing) return res.status(404).json({ error: 'Challenge not found.' });
      if (existing.creatorId !== req.userId && existing.opponentId !== req.userId) {
        return res.status(403).json({ error: 'Only match participants can complete this challenge.' });
      }
      return res.status(400).json({ error: 'Challenge is already completed.' });
    }

    await Promise.all([
      User.updateOne({ userId: req.userId }, { $inc: { coins: 50, rankPoints: 25 } }),
      WalletTransaction.create({
        userId: req.userId,
        title: 'Arena Victory Reward (+50)',
        txType: 'earn',
        amount: 50
      })
    ]);

    return res.json({ challenge: serializeEntity(updated) });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
