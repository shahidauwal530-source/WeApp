const crypto = require('crypto');
const express = require('express');
const mongoose = require('mongoose');
const {
  User,
  VideoReel,
  WalletTransaction,
  WithdrawRecord,
  UserNotification,
  toPrivateUser,
  serializeEntity
} = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth, requireEmailVerified, verifyFirebaseToken } = require('../middleware/auth');
const { cleanString, cleanInt, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { withdrawRateLimiter } = require('../middleware/rateLimiters');
const { logSecurityEvent } = require('../utils/securityAudit');

const router = express.Router();

const PLAN_BONUSES = {
  FREE: 0,
  PRO: 300,
  VIP: 1000
};

const MIN_WITHDRAW_COINS = 1000;
const MIN_ACCOUNT_AGE_MS = 24 * 60 * 60 * 1000;
const WATCH_VIDEO_COINS = 5;

function maskDestination(dest) {
  const clean = String(dest || '').trim();
  if (clean.length <= 4) return '****';
  return `${clean.slice(0, 2)}***${clean.slice(-3)}`;
}

async function verifyPaystackTransaction(reference) {
  const secretKey = (process.env.PAYSTACK_SECRET_KEY || '').trim();
  if (!secretKey || !reference) {
    return { ok: false, reason: 'Payment gateway verification is not configured on the server.' };
  }
  const resp = await fetch(`https://api.paystack.co/transaction/verify/${encodeURIComponent(reference)}`, {
    headers: {
      Authorization: `Bearer ${secretKey}`
    }
  });
  const body = await resp.json().catch(() => ({}));
  if (!resp.ok || !body.status || body?.data?.status !== 'success') {
    return { ok: false, reason: body?.message || 'Payment reference could not be verified.' };
  }
  return { ok: true, data: body.data };
}

// GET /api/wallet/balance
router.get('/balance', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const uid = req.user.uid;
    const user = await User.findOne({
      $or: [{ firebaseUid: uid }, { userId: uid }],
      accountStatus: { $ne: 'deleted' }
    })
      .select('coins isPRO plan currency currencyCode')
      .lean();

    if (!user) {
      return res.status(404).json({ error: 'User not found.' });
    }

    const plan = user.plan || (user.isPRO ? 'PRO' : 'FREE');
    return res.json({
      coins: Number(user.coins || 0),
      isPRO: Boolean(user.isPRO || plan === 'PRO' || plan === 'VIP'),
      plan,
      currency: user.currency || user.currencyCode || 'USD'
    });
  } catch (err) {
    return next(err);
  }
});

// POST /api/wallet/add-coins
router.post('/add-coins', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['reason', 'idempotencyKey'],
        routeName: 'wallet/add-coins'
      })
    ) {
      return;
    }

    const amount = cleanInt(req.body?.amount, 1, 1000, 0);
    const reason = cleanString(req.body?.reason, 120);
    const idempotencyKey = cleanString(
      req.headers['idempotency-key'] || req.body?.idempotencyKey,
      80
    );

    if (amount <= 0) {
      return res.status(400).json({ error: 'Amount must be between 1 and 1000 coins.' });
    }
    if (!reason) {
      return res.status(400).json({ error: 'Reason is required.' });
    }

    const uid = req.user.uid;
    const user = await User.findOne({
      $or: [{ firebaseUid: uid }, { userId: uid }],
      accountStatus: { $ne: 'deleted' }
    }).lean();

    if (!user) {
      return res.status(404).json({ error: 'User not found.' });
    }

    const canonicalUserId = user.userId || uid;
    if (idempotencyKey) {
      const existing = await WalletTransaction.findOne({
        userId: canonicalUserId,
        idempotencyKey
      }).lean();
      if (existing) {
        return res.json({
          ok: true,
          coins: Number(user.coins || 0),
          awarded: 0,
          reason,
          idempotentReplay: true
        });
      }
    }

    try {
      await WalletTransaction.create({
        userId: canonicalUserId,
        title: reason,
        txType: 'earn',
        amount,
        idempotencyKey: idempotencyKey || undefined
      });
    } catch (txErr) {
      if (txErr && txErr.code === 11000) {
        return res.json({
          ok: true,
          coins: Number(user.coins || 0),
          awarded: 0,
          reason,
          idempotentReplay: true
        });
      }
      throw txErr;
    }

    const updatedUser = await User.findOneAndUpdate(
      { _id: user._id },
      { $inc: { coins: amount } },
      { new: true }
    )
      .select('coins isPRO plan')
      .lean();

    return res.json({
      ok: true,
      coins: Number(updatedUser?.coins || 0),
      awarded: amount,
      reason
    });
  } catch (err) {
    return next(err);
  }
});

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

// GET /api/wallet/withdrawals
router.get('/withdrawals', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const docs = await WithdrawRecord.find({ userId: req.userId })
      .select('-ip -deviceKey')
      .sort({ createdAt: -1 })
      .limit(50)
      .lean();
    return res.json({ withdrawals: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/wallet/claim-daily
router.post('/claim-daily', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { routeName: 'wallet/claim-daily' })) {
      return;
    }

    const uid = req.userId;
    const now = new Date();
    const cooldownMs = 24 * 60 * 60 * 1000;
    const cutoff = new Date(now.getTime() - cooldownMs);
    const dayBucket = now.toISOString().slice(0, 10);
    const idempotencyKey = `daily_claim_${dayBucket}`;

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

    try {
      await Promise.all([
        WalletTransaction.create({
          userId: uid,
          title: 'Daily Check-In Reward',
          txType: 'earn',
          amount: 25,
          idempotencyKey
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
    } catch (txErr) {
      if (txErr && txErr.code === 11000) {
        // Idempotent duplicate ignored; roll back duplicate increment defensively
        await User.updateOne({ userId: uid, coins: { $gte: 25 } }, { $inc: { coins: -25, rankPoints: -5 } });
      } else {
        throw txErr;
      }
    }

    return res.json({ user: toPrivateUser(updatedUser) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/wallet/watch-video
router.post('/watch-video', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['videoId'], routeName: 'wallet/watch-video' })) {
      return;
    }

    const videoId = cleanString(req.body.videoId, 64);
    const watchSeconds = cleanInt(req.body.watchSeconds, 0, 3600, 0);
    if (!mongoose.isValidObjectId(videoId)) {
      return res.status(404).json({ error: 'Video not found.' });
    }
    if (watchSeconds < 10) {
      return res.status(400).json({ error: 'Watch at least 10 seconds to earn reward.' });
    }

    const reel = await VideoReel.findOne({ _id: videoId, visibility: 'public' }).select('authorId').lean();
    if (!reel) {
      return res.status(404).json({ error: 'Video not found.' });
    }
    if (reel.authorId === req.userId) {
      return res.status(400).json({ error: 'Cannot claim watch reward on your own reel.' });
    }

    const idempotencyKey = `watch_video_${videoId}`;
    try {
      await WalletTransaction.create({
        userId: req.userId,
        title: 'Watched Video Reel (+5)',
        txType: 'earn',
        amount: WATCH_VIDEO_COINS,
        idempotencyKey
      });
    } catch (txErr) {
      if (txErr && txErr.code === 11000) {
        return res.status(409).json({ error: 'Watch reward already claimed for this video.' });
      }
      throw txErr;
    }

    const updatedUser = await User.findOneAndUpdate(
      { userId: req.userId },
      { $inc: { coins: WATCH_VIDEO_COINS, rankPoints: 2 } },
      { new: true }
    ).lean();

    return res.json({ user: toPrivateUser(updatedUser), awardedCoins: WATCH_VIDEO_COINS });
  } catch (err) {
    return next(err);
  }
});

// POST /api/wallet/upgrade-plan
router.post('/upgrade-plan', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['plan', 'paystackReference'], routeName: 'wallet/upgrade-plan' })) {
      return;
    }

    const plan = cleanString(req.body.plan, 10).toUpperCase();
    const paystackReference = cleanString(req.body.paystackReference, 120);
    if (!Object.prototype.hasOwnProperty.call(PLAN_BONUSES, plan)) {
      return res.status(400).json({ error: 'Invalid subscription plan.' });
    }

    const uid = req.userId;
    if (plan === 'FREE') {
      const updatedUser = await User.findOneAndUpdate(
        { userId: uid },
        { $set: { plan: 'FREE' } },
        { new: true }
      ).lean();
      return res.json({ user: toPrivateUser(updatedUser) });
    }

    if (!paystackReference) {
      await logSecurityEvent({
        userId: uid,
        action: 'UNVERIFIED_PLAN_UPGRADE_ATTEMPT',
        severity: 'critical',
        req,
        details: { attemptedPlan: plan }
      });
      return res.status(402).json({
        error: 'Verified Paystack payment reference is required to upgrade to PRO or VIP.'
      });
    }

    const paymentCheck = await verifyPaystackTransaction(paystackReference);
    if (!paymentCheck.ok) {
      await logSecurityEvent({
        userId: uid,
        action: 'INVALID_PAYMENT_REFERENCE_UPGRADE',
        severity: 'critical',
        req,
        details: { attemptedPlan: plan, paystackReference, reason: paymentCheck.reason }
      });
      return res.status(402).json({ error: paymentCheck.reason });
    }

    const bonusCoins = PLAN_BONUSES[plan];
    const idempotencyKey = `plan_upgrade_${paystackReference}`;

    try {
      await WalletTransaction.create({
        userId: uid,
        title: `${plan} Plan Bonus`,
        txType: 'earn',
        amount: bonusCoins,
        idempotencyKey
      });
    } catch (txErr) {
      if (txErr && txErr.code === 11000) {
        return res.status(409).json({ error: 'This payment reference has already been claimed.' });
      }
      throw txErr;
    }

    const updatedUser = await User.findOneAndUpdate(
      { userId: uid },
      { $set: { plan }, $inc: { coins: bonusCoins } },
      { new: true }
    ).lean();

    await UserNotification.create({
      userId: uid,
      actorId: uid,
      actorName: `WeApp ${plan}`,
      notifType: 'plan',
      title: `Plan Updated: ${plan}`,
      body: `Your WeApp plan is now ${plan}. +${bonusCoins} WeCoins credited.`,
      readFlag: false
    });

    return res.json({ user: toPrivateUser(updatedUser) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/wallet/withdraw
router.post('/withdraw', requireDatabase, requireAuth, requireEmailVerified, withdrawRateLimiter, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['payoutMethod', 'destination', 'idempotencyKey'],
        routeName: 'wallet/withdraw'
      })
    ) {
      return;
    }

    const uid = req.userId;
    const amountCoins = cleanInt(req.body.amountCoins, 1, 1_000_000, 0);
    const payoutMethod = ['bank_transfer', 'mobile_money'].includes(req.body.payoutMethod)
      ? req.body.payoutMethod
      : 'bank_transfer';
    const destination = cleanString(req.body.destination, 120);
    const rawIdemKey = cleanString(req.headers['idempotency-key'] || req.body.idempotencyKey, 80);
    const idempotencyKey = rawIdemKey || crypto.randomUUID();

    if (amountCoins < MIN_WITHDRAW_COINS) {
      await logSecurityEvent({
        userId: uid,
        action: 'WITHDRAW_BELOW_MINIMUM',
        severity: 'warn',
        req,
        details: { amountCoins }
      });
      return res.status(400).json({ error: `Minimum withdrawal is ${MIN_WITHDRAW_COINS} WeCoins.` });
    }
    if (!destination || destination.length < 4) {
      return res.status(400).json({ error: 'Valid payout destination is required.' });
    }

    const createdAtMs = req.user.createdAt ? new Date(req.user.createdAt).getTime() : Date.now();
    const accountAgeMs = Date.now() - createdAtMs;
    const accountAgeHours = Math.floor(accountAgeMs / (60 * 60 * 1000));
    if (accountAgeMs < MIN_ACCOUNT_AGE_MS) {
      await logSecurityEvent({
        userId: uid,
        action: 'WITHDRAW_NEW_ACCOUNT_BLOCKED',
        severity: 'warn',
        req,
        details: { amountCoins, accountAgeHours }
      });
      return res.status(403).json({
        error: 'Account must be at least 24 hours old before making a withdrawal.'
      });
    }

    const existingWithdraw = await WithdrawRecord.findOne({ userId: uid, idempotencyKey })
      .select('-ip -deviceKey')
      .lean();
    if (existingWithdraw) {
      return res.status(200).json({
        user: toPrivateUser(req.user),
        withdraw: serializeEntity(existingWithdraw),
        idempotentReplay: true
      });
    }

    // Re-check and deduct balance atomically on the server right before creating payout record
    const updatedUser = await User.findOneAndUpdate(
      {
        userId: uid,
        $or: [{ emailVerified: true }, { phoneVerified: true }],
        coins: { $gte: amountCoins }
      },
      {
        $inc: { coins: -amountCoins }
      },
      { new: true }
    ).lean();

    if (!updatedUser) {
      await logSecurityEvent({
        userId: uid,
        action: 'WITHDRAW_INSUFFICIENT_FUNDS',
        severity: 'warn',
        req,
        details: { requestedAmount: amountCoins, actualCoins: Number(req.user.coins || 0) }
      });
      return res.status(400).json({ error: 'Insufficient WeCoins balance for this withdrawal.' });
    }

    let withdrawDoc;
    try {
      withdrawDoc = await WithdrawRecord.create({
        userId: uid,
        amountCoins,
        payoutMethod,
        destinationMasked: maskDestination(destination),
        status: 'pending',
        ip: req.clientIp,
        deviceKey: req.clientDeviceKey,
        accountAgeHours,
        idempotencyKey
      });
    } catch (wErr) {
      // Refund coins on duplicate idempotency race or write error
      await User.updateOne({ userId: uid }, { $inc: { coins: amountCoins } });
      if (wErr && wErr.code === 11000) {
        const dup = await WithdrawRecord.findOne({ userId: uid, idempotencyKey }).select('-ip -deviceKey').lean();
        const latestUser = await User.findOne({ userId: uid }).lean();
        return res.status(200).json({
          user: toPrivateUser(latestUser),
          withdraw: serializeEntity(dup),
          idempotentReplay: true
        });
      }
      throw wErr;
    }

    await Promise.all([
      WalletTransaction.create({
        userId: uid,
        title: `Withdrawal Request (-${amountCoins})`,
        txType: 'withdraw',
        amount: amountCoins,
        idempotencyKey: `withdraw_${idempotencyKey}`
      }),
      UserNotification.create({
        userId: uid,
        actorId: uid,
        actorName: 'WeCoins Payouts',
        notifType: 'wallet',
        title: 'Withdrawal Submitted',
        body: `Your withdrawal of ${amountCoins} WeCoins has been logged securely.`,
        readFlag: false
      }),
      logSecurityEvent({
        userId: uid,
        action: 'WITHDRAW_SUBMITTED',
        severity: 'info',
        req,
        details: { amountCoins, withdrawId: String(withdrawDoc._id), accountAgeHours }
      })
    ]);

    const safeWithdraw = withdrawDoc.toObject();
    delete safeWithdraw.ip;
    delete safeWithdraw.deviceKey;

    return res.status(201).json({
      user: toPrivateUser(updatedUser),
      withdraw: serializeEntity(safeWithdraw)
    });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
