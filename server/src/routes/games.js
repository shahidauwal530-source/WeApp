const express = require('express');
const { User, GameChallenge, WalletTransaction, serializeEntity } = require('../models');
const { requireAuth } = require('../middleware/auth');
const { cleanString, cleanInt, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const { getClientIp, getDeviceKey } = require('../utils/securityAudit');
const { notifyUser } = require('../services/notificationService');

const router = express.Router();

router.get('/challenges', requireAuth, async (req, res, next) => {
  try {
    const blocked = await getBlockedUserIdsFor(req.userId);
    const docs = await GameChallenge.find({ visibility: 'public' }).sort({ createdAt: -1 }).limit(80).lean();
    const challenges = docs
      .filter((c) => !blocked.has(c.creatorId) && !(c.opponentId && blocked.has(c.opponentId)))
      .map((c) => serializeEntity(c));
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
      await WalletTransaction.create({
        userId: req.userId,
        title: `Game Challenge Stake (${gameName})`,
        txType: 'spend',
        amount: -stakeCoins
      });
    }

    await GameChallenge.create({
      gameName,
      mode: cleanString(req.body.mode, 30, '1v1'),
      creatorId: req.userId,
      creatorName: req.user.displayName,
      creatorIp: getClientIp(req),
      creatorDeviceKey: getDeviceKey(req),
      city: req.user.city || 'Global',
      note: cleanString(req.body.note, 200, ''),
      stakeCoins,
      status: 'open'
    });

    return res.status(201).json({ ok: true });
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
      await WalletTransaction.create({
        userId: req.userId,
        title: `Matched Stake: ${challenge.gameName}`,
        txType: 'spend',
        amount: -stake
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

    const winnerId = req.userId;
    const updated = await GameChallenge.findOneAndUpdate(
      { _id: challengeId, status: 'accepted' },
      { $set: { status: 'completed', winnerId } },
      { new: true }
    );
    if (!updated) {
      return res.status(409).json({ error: 'Challenge was already completed.' });
    }

    const prizeCoins = Math.max(0, Number(challenge.stakeCoins || 0) * 2) + 20;
    await User.updateOne({ userId: winnerId }, { $inc: { coins: prizeCoins, rankPoints: 15 } });
    await WalletTransaction.create({
      userId: winnerId,
      title: `Won ${challenge.gameName} Challenge`,
      txType: 'earn',
      amount: prizeCoins
    });

    const otherParticipant = challenge.creatorId === winnerId ? challenge.opponentId : challenge.creatorId;
    if (otherParticipant) {
      notifyUser({
        receiverId: otherParticipant,
        actorId: winnerId,
        actorName: req.user.displayName,
        notifType: 'challenge',
        title: `${challenge.gameName} Result`,
        body: `${req.user.displayName} claimed victory (${prizeCoins} WeCoins).`,
        targetId: challengeId
      }).catch(() => {});
    }

    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
