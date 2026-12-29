const crypto = require('crypto');
const express = require('express');
const {
  User,
  WalletTransaction,
  PaymentTransaction,
  toPrivateUser
} = require('../models');
const { requireAuth } = require('../middleware/auth');
const { cleanString } = require('../middleware/sanitize');
const { notifyUser } = require('../services/notificationService');
const { emitToUser } = require('../realtime/socketServer');
const { createIdempotentWalletTransaction } = require('../utils/walletTx');

const router = express.Router();

const PLAN_CONFIG = {
  PRO: { amountNgn: 1500, bonusCoins: 300 },
  VIP: { amountNgn: 3000, bonusCoins: 1000 }
};

function getPaystackSecretKey() {
  return (process.env.PAYSTACK_SECRET_KEY || '').trim();
}

function constantTimeHexEqual(a, b) {
  const bufA = Buffer.from(String(a || ''), 'utf8');
  const bufB = Buffer.from(String(b || ''), 'utf8');
  if (bufA.length === 0 || bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

async function applySuccessfulPlanUpgrade({ reference, userId, plan, amountKobo }) {
  const cleanRef = cleanString(reference, 120);
  const safePlan = PLAN_CONFIG[plan] ? plan : 'PRO';
  const cfg = PLAN_CONFIG[safePlan];

  if (typeof amountKobo === 'number' && amountKobo > 0 && amountKobo < cfg.amountNgn * 100) {
    return { ok: false, reason: 'Paid amount is lower than required plan price.' };
  }

  const paystackIdempotencyKey = `paystack_${cleanRef}`;
  const alreadyAwarded = await WalletTransaction.exists({ idempotencyKey: paystackIdempotencyKey });
  if (alreadyAwarded) {
    await PaymentTransaction.updateOne(
      { reference: cleanRef },
      { $set: { status: 'success', paidAt: new Date() } }
    ).catch(() => {});
    const currentUser = await User.findOne({ userId }).lean();
    return { ok: true, alreadyProcessed: true, user: currentUser ? toPrivateUser(currentUser) : null };
  }

  await PaymentTransaction.findOneAndUpdate(
    { reference: cleanRef },
    {
      $set: {
        status: 'success',
        paidAt: new Date(),
        plan: safePlan,
        amountNgn: cfg.amountNgn,
        bonusCoins: cfg.bonusCoins
      }
    },
    { upsert: true }
  );

  const txRes = await createIdempotentWalletTransaction(WalletTransaction, {
    userId,
    title: `${safePlan} Plan Bonus`,
    txType: 'earn',
    amount: cfg.bonusCoins,
    idempotencyKey: paystackIdempotencyKey
  });
  if (txRes.duplicate) {
    const currentUser = await User.findOne({ userId }).lean();
    return { ok: true, alreadyProcessed: true, user: currentUser ? toPrivateUser(currentUser) : null };
  }

  const updated = await User.findOneAndUpdate(
    { userId },
    {
      $set: { plan: safePlan, isPRO: true },
      $inc: { coins: cfg.bonusCoins, rankPoints: 50 }
    },
    { new: true }
  ).lean();

  const privateUser = updated ? toPrivateUser(updated) : null;

  emitToUser([userId], 'user:plan_updated', {
    plan: safePlan,
    bonusCoins: cfg.bonusCoins,
    reference: cleanRef,
    user: privateUser
  });

  notifyUser({
    receiverId: userId,
    actorId: userId,
    actorName: 'WeApp Membership',
    notifType: 'plan',
    title: `PRO Active • WeApp ${safePlan}`,
    body: `Your ${safePlan} plan and +${cfg.bonusCoins} WeCoins are now active.`
  }).catch(() => {});

  return { ok: true, alreadyProcessed: false, user: privateUser };
}

router.post('/initialize', requireAuth, async (req, res, next) => {
  try {
    const secretKey = getPaystackSecretKey();
    if (!secretKey) {
      return res.status(503).json({ error: 'Payment gateway verification is not configured on the server.' });
    }

    const plan = cleanString(req.body.plan, 10, 'PRO').toUpperCase();
    if (!PLAN_CONFIG[plan]) {
      return res.status(400).json({ error: 'Select PRO or VIP plan.' });
    }

    const cfg = PLAN_CONFIG[plan];
    const email = (req.user.email || `${req.user.username || req.userId}@weapp.local`).trim().toLowerCase();
    const reference = `weapp_${plan.toLowerCase()}_${crypto.randomUUID().replace(/-/g, '').slice(0, 16)}`;
    const callbackUrl = (process.env.PAYSTACK_CALLBACK_URL || 'https://weapp-ynwd.onrender.com/api/payments/callback').trim();

    const paystackResp = await fetch('https://api.paystack.co/transaction/initialize', {
      method: 'POST',
      signal: AbortSignal.timeout(15000),
      headers: {
        Authorization: `Bearer ${secretKey}`,
        'Content-Type': 'application/json'
      },
      body: JSON.stringify({
        email,
        amount: cfg.amountNgn * 100,
        currency: 'NGN',
        reference,
        callback_url: callbackUrl,
        metadata: {
          userId: req.userId,
          plan,
          bonusCoins: cfg.bonusCoins
        }
      })
    });

    const paystackBody = await paystackResp.json().catch(() => ({}));
    if (!paystackResp.ok || !paystackBody?.status || !paystackBody?.data?.authorization_url) {
      return res.status(502).json({
        error: paystackBody?.message || 'Unable to initialize Paystack checkout.'
      });
    }

    const authorizationUrl = String(paystackBody.data.authorization_url);
    await PaymentTransaction.create({
      reference,
      userId: req.userId,
      email,
      plan,
      amountNgn: cfg.amountNgn,
      bonusCoins: cfg.bonusCoins,
      status: 'pending',
      authorizationUrl
    });

    return res.status(201).json({
      authorizationUrl,
      reference,
      plan,
      amountNgn: cfg.amountNgn,
      bonusCoins: cfg.bonusCoins
    });
  } catch (err) {
    return next(err);
  }
});

router.get('/verify/:reference', requireAuth, async (req, res, next) => {
  try {
    const secretKey = getPaystackSecretKey();
    if (!secretKey) {
      return res.status(503).json({ error: 'Payment gateway verification is not configured on the server.' });
    }
    const cleanRef = cleanString(req.params.reference, 120);
    if (!cleanRef) return res.status(400).json({ error: 'Payment reference is required.' });

    const txRecord = await PaymentTransaction.findOne({ reference: cleanRef }).lean();
    if (txRecord && txRecord.userId !== req.userId) {
      return res.status(403).json({ error: 'Not authorized to verify this payment.' });
    }

    const resp = await fetch(`https://api.paystack.co/transaction/verify/${encodeURIComponent(cleanRef)}`, {
      method: 'GET',
      signal: AbortSignal.timeout(12000),
      headers: { Authorization: `Bearer ${secretKey}` }
    });
    const body = await resp.json().catch(() => ({}));
    if (!resp.ok || !body?.status || body?.data?.status !== 'success') {
      return res.json({ verified: false, status: body?.data?.status || 'pending', user: toPrivateUser(req.user) });
    }

    const metaPlan = cleanString(body?.data?.metadata?.plan || txRecord?.plan || 'PRO', 10).toUpperCase();
    const result = await applySuccessfulPlanUpgrade({
      reference: cleanRef,
      userId: req.userId,
      plan: PLAN_CONFIG[metaPlan] ? metaPlan : 'PRO',
      amountKobo: Number(body.data.amount || 0)
    });

    if (!result.ok) {
      return res.status(402).json({ error: result.reason });
    }
    return res.json({ verified: true, status: 'success', user: result.user });
  } catch (err) {
    return next(err);
  }
});

router.get('/callback', (_req, res) => {
  res.setHeader('Content-Type', 'text/html; charset=utf-8');
  res.send(
    '<!doctype html><html><body style="font-family:sans-serif;text-align:center;padding:48px;background:#7C3AED;color:#fff;">' +
      '<h2>WeApp PRO Payment Received</h2>' +
      '<p>Return to the WeApp app — your PRO status updates automatically.</p>' +
      '</body></html>'
  );
});

router.post('/webhook', async (req, res, next) => {
  try {
    const secretKey = getPaystackSecretKey();
    if (!secretKey) {
      return res.status(503).json({ error: 'Payment gateway verification is not configured on the server.' });
    }

    const signature = String(req.headers['x-paystack-signature'] || '').trim();
    const rawPayload = Buffer.isBuffer(req.rawBody)
      ? req.rawBody
      : Buffer.from(JSON.stringify(req.body || {}), 'utf8');
    const expectedHash = crypto.createHmac('sha512', secretKey).update(rawPayload).digest('hex');

    if (!constantTimeHexEqual(signature, expectedHash)) {
      return res.status(401).json({ error: 'Invalid Paystack webhook signature.' });
    }

    const event = req.body || {};
    if (event.event === 'charge.success' && event.data && event.data.status === 'success') {
      const reference = cleanString(event.data.reference, 120);
      if (reference) {
        const tx = await PaymentTransaction.findOne({ reference }).lean();
        const userId = cleanString(event.data?.metadata?.userId || tx?.userId || '', 80);
        const plan = cleanString(event.data?.metadata?.plan || tx?.plan || 'PRO', 10).toUpperCase();
        if (userId) {
          await applySuccessfulPlanUpgrade({
            reference,
            userId,
            plan: PLAN_CONFIG[plan] ? plan : 'PRO',
            amountKobo: Number(event.data.amount || 0)
          });
        }
      }
    }

    return res.status(200).json({ received: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
