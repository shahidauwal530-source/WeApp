const express = require('express');
const { User, WalletTransaction, WithdrawRecord, toPrivateUser, serializeEntity } = require('../models');
const { requireAuth, requireEmailVerified } = require('../middleware/auth');
const { withdrawRateLimiter } = require('../middleware/rateLimiters');
const { cleanString, cleanInt, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { logSecurityEvent, getClientIp, getDeviceKey } = require('../utils/securityAudit');
const { notifyUser } = require('../services/notificationService');
const { createIdempotentWalletTransaction } = require('../utils/walletTx');

const router = express.Router();

const DAILY_BONUS_COINS = 25;
const MIN_WITHDRAW_COINS = 1000;
const MIN_ACCOUNT_AGE_HOURS_FOR_WITHDRAW = 24;

function maskDestination(raw) {
  const clean = cleanString(raw, 120);
  if (clean.length <= 4) return '****';
  return `${'*'.repeat(Math.max(4, clean.length - 4))}${clean.slice(-4)}`;
}

async function verifyPaystackPayment(reference, expectedNgn) {
  const secretKey = (process.env.PAYSTACK_SECRET_KEY || '').trim();
  if (!secretKey) {
    return {
      verified: false,
      statusCode: 503,
      error: 'Payment gateway verification is not configured on the server.'
    };
  }
  const cleanRef = cleanString(reference, 120);
  if (!cleanRef) {
    return { verified: false, statusCode: 400, error: 'Payment reference is required.' };
  }
  const resp = await fetch(`https://api.paystack.co/transaction/verify/${encodeURIComponent(cleanRef)}`, {
    method: 'GET',
    signal: AbortSignal.timeout(12000),
    headers: { Authorization: `Bearer ${secretKey}` }
  });
  const body = await resp.json().catch(() => ({}));
  if (!resp.ok || !body?.status || body?.data?.status !== 'success') {
    return { verified: false, statusCode: 402, error: 'Paystack payment verification failed.' };
  }
  const paidNgn = Number(body.data.amount || 0) / 100;
  if (paidNgn < expectedNgn) {
    return { verified: false, statusCode: 402, error: 'Paid amount is lower than required plan price.' };
  }
  return { verified: true, cleanRef };
}

router.get('/transactions', requireAuth, async (req, res, next) => {
  try {
    const docs = await WalletTransaction.find({ userId: req.userId }).sort({ createdAt: -1 }).limit(100).lean();
    return res.json({ transactions: docs.map((t) => serializeEntity(t)) });
  } catch (err) {
    return next(err);
  }
});

router.get('/withdrawals', requireAuth, async (req, res, next) => {
  try {
    const docs = await WithdrawRecord.find({ userId: req.userId }).sort({ createdAt: -1 }).limit(50).lean();
    return res.json({ withdrawals: docs.map((w) => serializeEntity(w)) });
  } catch (err) {
    return next(err);
  }
});

router.post('/claim-daily', requireAuth, async (req, res, next) => {
  try {
    const cutoff = new Date(Date.now() - 24 * 60 * 60 * 1000);
    const updated = await User.findOneAndUpdate(
      {
        userId: req.userId,
        $or: [{ lastDailyClaimAt: null }, { lastDailyClaimAt: { $lte: cutoff } }]
      },
      {
        $inc: { coins: DAILY_BONUS_COINS, rankPoints: 5 },
        $set: { lastDailyClaimAt: new Date() }
      },
      { new: true }
    ).lean();

    if (!updated) {
      return res.status(429).json({ error: 'Daily bonus already claimed. Please come back in 24 hours.' });
    }

    await createIdempotentWalletTransaction(WalletTransaction, {
      userId: req.userId,
      title: 'Daily Check-In Bonus',
      txType: 'earn',
      amount: DAILY_BONUS_COINS,
      idempotencyKey: cleanString(req.body?.idempotencyKey, 120, '') || undefined
    });

    notifyUser({
      receiverId: req.userId,
      actorId: req.userId,
      actorName: 'WeApp Wallet',
      notifType: 'wallet',
      title: 'Daily Bonus Claimed',
      body: `+${DAILY_BONUS_COINS} WeCoins added to your wallet.`
    }).catch(() => {});

    return res.json({ user: toPrivateUser(updated) });
  } catch (err) {
    return next(err);
  }
});

router.post('/watch-video', requireAuth, async (req, res, next) => {
  try {
    const videoId = cleanString(req.body.videoId, 64);
    const watchSeconds = cleanInt(req.body.watchSeconds, 0, 3600, 0);
    if (!videoId || watchSeconds < 10) {
      return res.status(400).json({ error: 'Watch at least 10 seconds to earn WeCoins.' });
    }

    const idempotencyKey = `watch_${videoId}`;
    const existing = await WalletTransaction.exists({ userId: req.userId, idempotencyKey });
    if (existing) {
      return res.json({ user: toPrivateUser(req.user), awardedCoins: 0 });
    }

    const awardedCoins = 10;
    const txRes = await createIdempotentWalletTransaction(WalletTransaction, {
      userId: req.userId,
      title: 'Video Reel Watch Reward',
      txType: 'earn',
      amount: awardedCoins,
      idempotencyKey
    });
    if (txRes.duplicate) {
      return res.json({ user: toPrivateUser(req.user), awardedCoins: 0 });
    }

    const updated = await User.findOneAndUpdate(
      { userId: req.userId },
      { $inc: { coins: awardedCoins } },
      { new: true }
    ).lean();

    return res.json({ user: toPrivateUser(updated), awardedCoins });
  } catch (err) {
    if (err && err.code === 11000) {
      return res.json({ user: toPrivateUser(req.user), awardedCoins: 0 });
    }
    return next(err);
  }
});

router.post('/upgrade-plan', requireAuth, async (req, res, next) => {
  try {
    const plan = cleanString(req.body.plan, 10).toUpperCase();
    if (!['PRO', 'VIP'].includes(plan)) {
      return res.status(400).json({ error: 'Select PRO or VIP plan.' });
    }
    const priceNgn = plan === 'VIP' ? 3000 : 1500;
    const bonusCoins = plan === 'VIP' ? 1000 : 300;
    const cleanRef = cleanString(req.body.paystackReference, 120);
    if (!cleanRef) {
      return res.status(400).json({ error: 'Payment reference is required.' });
    }

    const paystackIdempotencyKey = `paystack_${cleanRef}`;
    const alreadyUsed = await WalletTransaction.exists({ idempotencyKey: paystackIdempotencyKey });
    if (alreadyUsed) {
      return res.status(409).json({ error: 'This payment reference has already been redeemed.' });
    }

    const payment = await verifyPaystackPayment(cleanRef, priceNgn);
    if (!payment.verified) {
      return res.status(payment.statusCode || 402).json({ error: payment.error });
    }

    const planTx = await createIdempotentWalletTransaction(WalletTransaction, {
      userId: req.userId,
      title: `${plan} Plan Bonus`,
      txType: 'earn',
      amount: bonusCoins,
      idempotencyKey: paystackIdempotencyKey
    });
    if (planTx.duplicate) {
      return res.status(409).json({ error: 'This payment reference has already been redeemed.' });
    }

    const updated = await User.findOneAndUpdate(
      { userId: req.userId },
      {
        $set: { plan, isPRO: true },
        $inc: { coins: bonusCoins, rankPoints: 50 }
      },
      { new: true }
    ).lean();

    notifyUser({
      receiverId: req.userId,
      actorId: req.userId,
      actorName: 'WeApp Membership',
      notifType: 'plan',
      title: `Welcome to WeApp ${plan}`,
      body: `Your ${plan} membership and +${bonusCoins} WeCoins are now active.`
    }).catch(() => {});

    return res.json({ user: toPrivateUser(updated) });
  } catch (err) {
    return next(err);
  }
});

router.post('/withdraw', requireAuth, requireEmailVerified, withdrawRateLimiter, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['payoutMethod', 'destination', 'idempotencyKey'],
        routeName: 'wallet_withdraw'
      })
    ) {
      return;
    }

    const amountCoins = cleanInt(req.body.amountCoins, 0, 10000000, 0);
    const payoutMethod = cleanString(req.body.payoutMethod, 40, 'bank_transfer');
    const destination = cleanString(req.body.destination, 120);
    const idempotencyKey = cleanString(req.body.idempotencyKey, 100);

    if (!idempotencyKey) {
      return res.status(400).json({ error: 'idempotencyKey is required.' });
    }
    if (amountCoins < MIN_WITHDRAW_COINS) {
      return res.status(400).json({ error: `Minimum withdrawal is ${MIN_WITHDRAW_COINS} WeCoins.` });
    }
    if (!destination) {
      return res.status(400).json({ error: 'Destination account or wallet is required.' });
    }

    const replay = await WithdrawRecord.findOne({ userId: req.userId, idempotencyKey }).lean();
    if (replay) {
      return res.json({
        user: toPrivateUser(req.user),
        withdraw: serializeEntity(replay),
        idempotentReplay: true
      });
    }

    const createdAtMs = req.user.createdAt ? new Date(req.user.createdAt).getTime() : Date.now();
    const accountAgeHours = Math.max(0, Math.floor((Date.now() - createdAtMs) / (60 * 60 * 1000)));
    if (accountAgeHours < MIN_ACCOUNT_AGE_HOURS_FOR_WITHDRAW) {
      await logSecurityEvent({
        userId: req.userId,
        action: 'WITHDRAW_BLOCKED_NEW_ACCOUNT',
        severity: 'info',
        req,
        details: { accountAgeHours }
      });
      return res.status(403).json({
        error: `New accounts must wait ${MIN_ACCOUNT_AGE_HOURS_FOR_WITHDRAW} hours before requesting a withdrawal.`
      });
    }

    const updatedUser = await User.findOneAndUpdate(
      { userId: req.userId, coins: { $gte: amountCoins } },
      { $inc: { coins: -amountCoins } },
      { new: true }
    ).lean();

    if (!updatedUser) {
      return res.status(400).json({ error: 'Insufficient WeCoins balance.' });
    }

    const destinationMasked = maskDestination(destination);
    const record = await WithdrawRecord.create({
      userId: req.userId,
      amountCoins,
      payoutMethod,
      destinationMasked,
      status: 'pending',
      ip: getClientIp(req),
      deviceKey: getDeviceKey(req),
      accountAgeHours,
      idempotencyKey
    });

    await createIdempotentWalletTransaction(WalletTransaction, {
      userId: req.userId,
      title: `Withdrawal (${payoutMethod})`,
      txType: 'withdraw',
      amount: -amountCoins,
      idempotencyKey: `wd_${idempotencyKey}`
    });

    notifyUser({
      receiverId: req.userId,
      actorId: req.userId,
      actorName: 'WeApp Wallet',
      notifType: 'wallet',
      title: 'Withdrawal Submitted',
      body: `${amountCoins} WeCoins withdrawal to ${destinationMasked} is pending.`
    }).catch(() => {});

    return res.status(201).json({
      user: toPrivateUser(updatedUser),
      withdraw: serializeEntity(record.toObject()),
      idempotentReplay: false
    });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
