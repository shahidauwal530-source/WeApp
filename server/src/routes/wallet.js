const express = require('express');
const { User, WalletTransaction, UserNotification, toPrivateUser, serializeEntity } = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth } = require('../middleware/auth');
const { cleanString } = require('../middleware/sanitize');

const router = express.Router();

const PLAN_BONUSES = {
  FREE: 0,
  PRO: 300,
  VIP: 1000
};

// GET /api/wallet/transactions
router.get('/transactions', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const docs = await WalletTransaction.find({ userId: req.userId })
      .sort({ createdAt: -1 })
      .limit(50)
      .lean();
    return res.json({ transactions: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/wallet/claim-daily
router.post('/claim-daily', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const uid = req.userId;
    const now = new Date();
    const cooldownMs = 24 * 60 * 60 * 1000;
    const cutoff = new Date(now.getTime() - cooldownMs);

    const updatedUser = await User.findOneAndUpdate(
      {
        userId: uid,
        $or: [
          { lastDailyClaimAt: null },
          { lastDailyClaimAt: { $exists: false } },
          { lastDailyClaimAt: { $lte: cutoff } }
        ]
      },
      {
        $inc: { coins: 25, rankPoints: 5 },
        $set: { lastDailyClaimAt: now }
      },
      { new: true }
    ).lean();

    if (!updatedUser) {
      const current = await User.findOne({ userId: uid }).select('lastDailyClaimAt').lean();
      const lastMs = current?.lastDailyClaimAt ? new Date(current.lastDailyClaimAt).getTime() : now.getTime();
      const remainingMs = Math.max(60_000, lastMs + cooldownMs - now.getTime());
      const hours = Math.floor(remainingMs / (60 * 60 * 1000));
      const mins = Math.ceil((remainingMs % (60 * 60 * 1000)) / (60 * 1000));
      return res.status(429).json({
        error: `Daily reward already claimed. Next check-in in ${hours}h ${mins}m.`
      });
    }

    await Promise.all([
      WalletTransaction.create({
        userId: uid,
        title: 'Daily Check-In Reward',
        txType: 'earn',
        amount: 25
      }),
      UserNotification.create({
        userId: uid,
        actorId: uid,
        actorName: 'WeCoins',
        notifType: 'wallet',
        title: '+25 WeCoins Earned',
        body: 'Daily check-in reward credited to your wallet.',
        readFlag: false
      })
    ]);

    return res.json({ user: toPrivateUser(updatedUser) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/wallet/upgrade-plan
router.post('/upgrade-plan', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const plan = cleanString(req.body.plan, 10).toUpperCase();
    if (!Object.prototype.hasOwnProperty.call(PLAN_BONUSES, plan)) {
      return res.status(400).json({ error: 'Invalid subscription plan.' });
    }
    const bonusCoins = PLAN_BONUSES[plan];
    const uid = req.userId;

    const updateQuery = bonusCoins > 0
      ? { $set: { plan }, $inc: { coins: bonusCoins } }
      : { $set: { plan } };

    const updatedUser = await User.findOneAndUpdate({ userId: uid }, updateQuery, { new: true }).lean();

    const tasks = [
      UserNotification.create({
        userId: uid,
        actorId: uid,
        actorName: `WeApp ${plan}`,
        notifType: 'plan',
        title: `Plan Updated: ${plan}`,
        body: `Your WeApp plan is now ${plan}.`,
        readFlag: false
      })
    ];
    if (bonusCoins > 0) {
      tasks.push(
        WalletTransaction.create({
          userId: uid,
          title: `${plan} Plan Bonus`,
          txType: 'earn',
          amount: bonusCoins
        })
      );
    }
    await Promise.all(tasks);

    return res.json({ user: toPrivateUser(updatedUser) });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
