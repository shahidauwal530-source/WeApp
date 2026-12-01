const crypto = require('crypto');
const express = require('express');
const bcrypt = require('bcryptjs');
const rateLimit = require('express-rate-limit');
const {
  User,
  WalletTransaction,
  UserNotification,
  LoginSession,
  VerificationCode,
  toPrivateUser
} = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth, signAuthToken } = require('../middleware/auth');
const { cleanString, cleanBoolean } = require('../middleware/sanitize');

const router = express.Router();

const authLimiter = rateLimit({
  windowMs: 10 * 60 * 1000,
  max: 30,
  standardHeaders: true,
  legacyHeaders: false,
  message: { error: 'Too many authentication attempts. Please wait a few minutes.' }
});

const EMAIL_REGEX = /^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$/;
const USERNAME_REGEX = /^[a-z0-9_]{3,30}$/;

const E164_PHONE_REGEX = /^\+[1-9]\d{6,14}$/;

function isValidStrongPassword(pwd) {
  if (typeof pwd !== 'string' || pwd.length < 8 || pwd.length > 128) return false;
  return /[A-Za-z]/.test(pwd) && /[0-9]/.test(pwd);
}

function normalizePhone(rawPhone) {
  const trimmed = cleanString(rawPhone, 25);
  const digits = trimmed.replace(/\D/g, '');
  if (digits.length < 7 || digits.length > 15) return '';
  return `+${digits}`;
}

async function generateUniqueUsername(seed) {
  const cleanedBase = cleanString(seed, 20)
    .toLowerCase()
    .replace(/[^a-z0-9_]/g, '_')
    .replace(/_+/g, '_')
    .replace(/^_+|_+$/g, '');
  const base = cleanedBase.length >= 3 ? cleanedBase : `weapp_${crypto.randomBytes(3).toString('hex')}`;
  if (!(await User.exists({ username: base }))) return base;
  for (let i = 0; i < 6; i += 1) {
    const candidate = `${base.slice(0, 22)}_${crypto.randomInt(1000, 9999)}`;
    if (!(await User.exists({ username: candidate }))) return candidate;
  }
  return `weapp_${crypto.randomBytes(5).toString('hex')}`;
}

async function verifyGoogleIdToken(idToken) {
  const token = typeof idToken === 'string' ? idToken.trim() : '';
  if (!token) {
    return { ok: false, error: 'Google ID token is required.' };
  }

  const configuredClientIds = (process.env.GOOGLE_CLIENT_ID || '')
    .split(',')
    .map((s) => s.trim())
    .filter((s) => s && !s.startsWith('YOUR_') && !s.startsWith('MY_'));

  const resp = await fetch(`https://oauth2.googleapis.com/tokeninfo?id_token=${encodeURIComponent(token)}`);
  if (!resp.ok) {
    return { ok: false, error: 'Invalid or expired Google credential. Please try again.' };
  }

  const payload = await resp.json();
  const validIssuer = payload.iss === 'accounts.google.com' || payload.iss === 'https://accounts.google.com';
  const emailVerified = payload.email_verified === true || payload.email_verified === 'true';
  const notExpired = Number(payload.exp || 0) * 1000 > Date.now();

  if (!validIssuer || !notExpired || !payload.sub || !payload.email || !emailVerified) {
    return { ok: false, error: 'Google account could not be verified.' };
  }

  if (configuredClientIds.length > 0 && !configuredClientIds.includes(payload.aud)) {
    return { ok: false, error: 'Google OAuth client ID mismatch. Check GOOGLE_CLIENT_ID on the server.' };
  }

  return {
    ok: true,
    googleId: String(payload.sub),
    email: String(payload.email).toLowerCase(),
    displayName: cleanString(payload.name || payload.given_name || 'WeApp User', 50) || 'WeApp User',
    photoUrl: cleanString(payload.picture || '', 500)
  };
}

async function sendTwilioSmsOtp(toPhone, code) {
  const accountSid = (process.env.TWILIO_ACCOUNT_SID || '').trim();
  const authToken = (process.env.TWILIO_AUTH_TOKEN || '').trim();
  const fromPhone = (process.env.TWILIO_PHONE_NUMBER || '').trim();

  if (
    !accountSid ||
    !authToken ||
    !fromPhone ||
    accountSid.startsWith('YOUR_') ||
    authToken.startsWith('YOUR_')
  ) {
    return {
      sent: false,
      reason: 'Twilio SMS is not configured on the server. Set TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN, and TWILIO_PHONE_NUMBER.'
    };
  }

  const params = new URLSearchParams({
    To: toPhone,
    From: fromPhone,
    Body: `Your WeApp verification code is ${code}. Valid for 5 minutes. Never share this code.`
  });

  const authHeader = Buffer.from(`${accountSid}:${authToken}`).toString('base64');
  const resp = await fetch(
    `https://api.twilio.com/2010-04-01/Accounts/${encodeURIComponent(accountSid)}/Messages.json`,
    {
      method: 'POST',
      headers: {
        Authorization: `Basic ${authHeader}`,
        'Content-Type': 'application/x-www-form-urlencoded'
      },
      body: params.toString()
    }
  );

  if (!resp.ok) {
    const errBody = await resp.json().catch(() => null);
    const errMsg = errBody && errBody.message ? errBody.message : `Twilio SMS failed (${resp.status}).`;
    return { sent: false, reason: errMsg };
  }
  return { sent: true };
}

async function sendResendEmailOtp(toEmail, code, purpose, language) {
  const apiKey = (process.env.RESEND_API_KEY || '').trim();
  if (!apiKey || apiKey.startsWith('YOUR_') || apiKey.startsWith('MY_')) {
    return { sent: false, reason: 'RESEND_API_KEY is not configured on the server.' };
  }
  const fromEmail = (process.env.RESEND_FROM_EMAIL || '').trim() || 'onboarding@resend.dev';
  const subject = purpose === 'reset_password'
    ? (language === 'ha' ? `Lambar Sake Saita Kalmar Sirri: ${code}` : `WeApp Password Reset Code: ${code}`)
    : (language === 'ha' ? `Lambar Tabbatarwa ta WeApp: ${code}` : `Your WeApp Verification Code: ${code}`);

  const resp = await fetch('https://api.resend.com/emails', {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${apiKey}`,
      'Content-Type': 'application/json'
    },
    body: JSON.stringify({
      from: `WeApp Security <${fromEmail}>`,
      to: [toEmail],
      subject,
      html: `<div style="font-family:Arial,sans-serif;max-width:480px;margin:0 auto;padding:24px;background:#ffffff;color:#0f172a;border:1px solid #e2e8f0;border-radius:16px;"><h2 style="color:#7C3AED;margin-top:0;">WeApp Security</h2><p>Your 6-digit verification code:</p><div style="font-size:32px;font-weight:bold;letter-spacing:8px;padding:16px;background:#f8fafc;border-radius:12px;text-align:center;color:#7C3AED;">${code}</div><p style="font-size:13px;color:#475569;margin-bottom:0;">Expires in 10 minutes. Never share this code with anyone.</p></div>`,
      text: `Your WeApp verification code is ${code}. It expires in 10 minutes.`
    })
  });

  if (!resp.ok) {
    const errText = await resp.text().catch(() => '');
    return { sent: false, reason: `Email delivery failed (${resp.status}). ${errText.slice(0, 120)}` };
  }
  return { sent: true };
}

// GET /api/auth/check-username/:username
router.get('/check-username/:username', requireDatabase, async (req, res, next) => {
  try {
    const clean = cleanString(req.params.username, 30).toLowerCase().replace(/^@/, '');
    if (!USERNAME_REGEX.test(clean)) {
      return res.json({ available: false });
    }
    const excludeId = cleanString(req.query.excludeUserId, 64);
    const existing = await User.findOne({ username: clean }).select('userId').lean();
    const available = !existing || (excludeId && existing.userId === excludeId);
    return res.json({ available });
  } catch (err) {
    return next(err);
  }
});

// POST /api/auth/register
router.post('/register', requireDatabase, authLimiter, async (req, res, next) => {
  try {
    const username = cleanString(req.body.username, 30).toLowerCase().replace(/^@/, '');
    const displayName = cleanString(req.body.displayName, 50);
    const email = cleanString(req.body.email, 120).toLowerCase();
    const phone = normalizePhone(req.body.phone);
    const password = typeof req.body.password === 'string' ? req.body.password : '';
    const countryCode = cleanString(req.body.countryCode, 5, 'US').toUpperCase();
    const countryName = cleanString(req.body.countryName, 60, 'United States');
    const countryFlag = cleanString(req.body.countryFlag, 12, '🇺🇸');
    const state = cleanString(req.body.state, 60);
    const city = cleanString(req.body.city, 60, 'New York');
    const currencyCode = cleanString(req.body.currencyCode, 6, 'USD').toUpperCase();
    const bio = cleanString(req.body.bio, 200);
    const dateOfBirth = cleanString(req.body.dateOfBirth, 30);
    const gender = cleanString(req.body.gender, 30, 'Prefer not to say');
    const photoUrl = cleanString(req.body.photoUrl, 500);
    const themeMode = ['dark', 'light', 'system'].includes(req.body.themeMode) ? req.body.themeMode : 'light';
    const language = cleanString(req.body.language, 10, 'en');
    const passwordLockEnabled = cleanBoolean(req.body.passwordLockEnabled, false);
    const deviceName = cleanString(req.body.deviceName, 80, 'Android Device');

    if (!USERNAME_REGEX.test(username)) {
      return res.status(400).json({ error: 'Username must be 3-30 characters (letters, numbers, underscores).' });
    }
    if (!displayName) {
      return res.status(400).json({ error: 'Full name is required.' });
    }
    if (!EMAIL_REGEX.test(email)) {
      return res.status(400).json({ error: 'Please enter a valid email address.' });
    }
    if (phone.length < 8) {
      return res.status(400).json({ error: 'Please enter a valid international phone number.' });
    }
    if (!isValidStrongPassword(password)) {
      return res.status(400).json({ error: 'Password must be 8+ characters and contain letters and numbers.' });
    }

    const conflict = await User.findOne({
      $or: [{ username }, { email }, { phone }]
    }).select('username email phone').lean();

    if (conflict) {
      if (conflict.username === username) {
        return res.status(409).json({ error: `Username @${username} is already taken.` });
      }
      if (conflict.email === email) {
        return res.status(409).json({ error: 'An account with this email already exists. Please Sign In.' });
      }
      return res.status(409).json({ error: 'An account with this phone number already exists.' });
    }

    const userId = `u_${crypto.randomBytes(12).toString('hex')}`;
    const passwordHash = await bcrypt.hash(password, 10);

    const createdUser = await User.create({
      userId,
      username,
      displayName,
      email,
      emailVerified: false,
      phone,
      countryCode,
      countryName,
      countryFlag,
      state,
      city,
      currencyCode,
      bio,
      dateOfBirth,
      gender,
      photoUrl,
      plan: 'FREE',
      coins: 100,
      rankPoints: 10,
      darkMode: themeMode === 'dark',
      themeMode,
      fontSize: 'medium',
      language,
      passwordLockEnabled,
      passwordHash,
      passwordUpdatedAt: new Date(),
      accountStatus: 'active'
    });

    const locationSummary = [city, state, countryName].filter(Boolean).join(', ');
    await Promise.all([
      WalletTransaction.create({
        userId,
        title: 'Welcome to WeApp Bonus',
        txType: 'earn',
        amount: 100
      }),
      UserNotification.create({
        userId,
        actorId: userId,
        actorName: 'WeApp Global',
        notifType: 'system',
        title: `Welcome to WeApp ${countryFlag}`,
        body: `Your global account is live in ${locationSummary}. +100 WeCoins added!`,
        readFlag: false
      }),
      LoginSession.create({
        userId,
        deviceKey: cleanString(req.body.deviceKey, 80) || deviceName,
        deviceName,
        city,
        countryName,
        activeFlag: true
      })
    ]);

    const token = signAuthToken(userId);
    return res.status(201).json({ token, user: toPrivateUser(createdUser.toObject()) });
  } catch (err) {
    if (err && err.code === 11000) {
      return res.status(409).json({ error: 'Username, email, or phone number is already registered.' });
    }
    return next(err);
  }
});

// POST /api/auth/login
router.post('/login', requireDatabase, authLimiter, async (req, res, next) => {
  try {
    const identifier = cleanString(req.body.identifier, 120);
    const phone = cleanString(req.body.phone, 25);
    const password = typeof req.body.password === 'string' ? req.body.password : '';
    const deviceName = cleanString(req.body.deviceName, 80, 'Android Device');
    const deviceKey = cleanString(req.body.deviceKey, 80) || deviceName;

    if (!password) {
      return res.status(400).json({ error: 'Please enter your password.' });
    }

    let query = null;
    if (phone) {
      const normalized = normalizePhone(phone);
      const digitsOnly = normalized.replace(/\D/g, '');
      const lastDigits = digitsOnly.slice(-7);
      query = lastDigits.length >= 7
        ? { phone: { $in: [normalized, digitsOnly] } }
        : { phone: normalized };
    } else if (identifier) {
      const lower = identifier.toLowerCase();
      const looksLikePhone =
        (identifier.startsWith('+') && identifier.replace(/\D/g, '').length >= 7) ||
        (!identifier.includes('@') && !/[a-zA-Z]/.test(identifier) && identifier.replace(/\D/g, '').length >= 7);
      if (looksLikePhone) {
        const normalized = normalizePhone(identifier);
        const digitsOnly = normalized.replace(/\D/g, '');
        query = { phone: { $in: [normalized, digitsOnly] } };
      } else if (lower.includes('@') && !lower.startsWith('@')) {
        query = { email: lower };
      } else {
        query = { username: lower.replace(/^@/, '') };
      }
    } else {
      return res.status(400).json({ error: 'Please enter your email, @username, or phone number.' });
    }

    const user = await User.findOne(query);
    if (!user || user.accountStatus === 'deleted') {
      return res.status(401).json({ error: 'Invalid credentials. Please check your details and try again.' });
    }

    const valid = user.passwordHash ? await bcrypt.compare(password, user.passwordHash) : false;
    if (!valid) {
      return res.status(401).json({ error: 'Incorrect password. Please try again.' });
    }

    if (user.accountStatus === 'deactivated') {
      user.accountStatus = 'active';
      await user.save();
    }

    await LoginSession.findOneAndUpdate(
      { userId: user.userId, deviceKey },
      {
        $set: {
          deviceName,
          city: user.city || 'Global',
          countryName: user.countryName || 'Global',
          activeFlag: true
        }
      },
      { upsert: true, new: true }
    );

    const token = signAuthToken(user.userId);
    return res.json({ token, user: toPrivateUser(user.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// GET /api/auth/me
router.get('/me', requireDatabase, requireAuth, async (req, res) => {
  return res.json({ user: toPrivateUser(req.user) });
});

// POST /api/auth/verify-password
router.post('/verify-password', requireDatabase, requireAuth, async (req, res) => {
  const password = typeof req.body.password === 'string' ? req.body.password : '';
  if (!password || !req.user.passwordHash) {
    return res.status(400).json({ valid: false, error: 'Password is required.' });
  }
  const ok = await bcrypt.compare(password, req.user.passwordHash);
  if (!ok) {
    return res.status(401).json({ valid: false, error: 'Incorrect WeApp password.' });
  }
  return res.json({ valid: true });
});

// PUT /api/auth/password
router.put('/password', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const currentPassword = typeof req.body.currentPassword === 'string' ? req.body.currentPassword : '';
    const newPassword = typeof req.body.newPassword === 'string' ? req.body.newPassword : '';
    const confirmPassword = typeof req.body.confirmPassword === 'string' ? req.body.confirmPassword : '';

    if (newPassword !== confirmPassword) {
      return res.status(400).json({ error: 'Passwords do not match.' });
    }
    if (!isValidStrongPassword(newPassword)) {
      return res.status(400).json({ error: 'Password must be 8+ characters with letters and numbers.' });
    }

    if (req.user.passwordHash) {
      const ok = await bcrypt.compare(currentPassword, req.user.passwordHash);
      if (!ok) {
        return res.status(400).json({ error: 'Current password is incorrect.' });
      }
    }

    const nextHash = await bcrypt.hash(newPassword, 10);
    await User.updateOne(
      { userId: req.userId },
      { $set: { passwordHash: nextHash, passwordUpdatedAt: new Date() } }
    );

    if (req.user.loginAlertsEnabled !== false) {
      await UserNotification.create({
        userId: req.userId,
        actorId: req.userId,
        actorName: 'WeApp Security',
        notifType: 'security',
        title: 'Password Updated',
        body: 'Your WeApp account password was updated securely.',
        readFlag: false
      });
    }

    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

// POST /api/auth/google
router.post('/google', requireDatabase, authLimiter, async (req, res, next) => {
  try {
    const verification = await verifyGoogleIdToken(req.body.idToken);
    if (!verification.ok) {
      return res.status(401).json({ error: verification.error });
    }

    const countryCode = cleanString(req.body.countryCode, 5, 'US').toUpperCase();
    const countryName = cleanString(req.body.countryName, 60, 'United States');
    const countryFlag = cleanString(req.body.countryFlag, 12, '🇺🇸');
    const state = cleanString(req.body.state, 60);
    const city = cleanString(req.body.city, 60, 'New York');
    const currencyCode = cleanString(req.body.currencyCode, 6, 'USD').toUpperCase();
    const language = cleanString(req.body.language, 10, 'en');
    const deviceName = cleanString(req.body.deviceName, 80, 'Android Device');
    const deviceKey = cleanString(req.body.deviceKey, 80) || deviceName;

    let user = await User.findOne({
      $or: [{ googleId: verification.googleId }, { email: verification.email }]
    });

    if (user && user.accountStatus === 'deleted') {
      return res.status(401).json({ error: 'This account has been deleted.' });
    }

    let isNewUser = false;
    if (!user) {
      isNewUser = true;
      const userId = `u_${crypto.randomBytes(12).toString('hex')}`;
      const usernameSeed = verification.email.split('@')[0] || verification.displayName;
      const username = await generateUniqueUsername(usernameSeed);

      user = await User.create({
        userId,
        googleId: verification.googleId,
        username,
        displayName: verification.displayName,
        email: verification.email,
        emailVerified: true,
        emailVerifiedAt: new Date(),
        countryCode,
        countryName,
        countryFlag,
        state,
        city,
        currencyCode,
        photoUrl: verification.photoUrl,
        plan: 'FREE',
        coins: 100,
        rankPoints: 10,
        darkMode: false,
        themeMode: 'light',
        fontSize: 'medium',
        language,
        passwordLockEnabled: false,
        accountStatus: 'active'
      });

      const locationSummary = [city, state, countryName].filter(Boolean).join(', ');
      await Promise.all([
        WalletTransaction.create({
          userId,
          title: 'Welcome to WeApp Bonus',
          txType: 'earn',
          amount: 100
        }),
        UserNotification.create({
          userId,
          actorId: userId,
          actorName: 'WeApp Global',
          notifType: 'system',
          title: `Welcome to WeApp ${countryFlag}`,
          body: `Your Google account is connected in ${locationSummary}. +100 WeCoins added!`,
          readFlag: false
        })
      ]);
    } else {
      let changed = false;
      if (!user.googleId) {
        user.googleId = verification.googleId;
        changed = true;
      }
      if (!user.emailVerified) {
        user.emailVerified = true;
        user.emailVerifiedAt = new Date();
        changed = true;
      }
      if (!user.photoUrl && verification.photoUrl) {
        user.photoUrl = verification.photoUrl;
        changed = true;
      }
      if (user.accountStatus === 'deactivated') {
        user.accountStatus = 'active';
        changed = true;
      }
      if (changed) await user.save();
    }

    await LoginSession.findOneAndUpdate(
      { userId: user.userId, deviceKey },
      {
        $set: {
          deviceName,
          city: user.city || city,
          countryName: user.countryName || countryName,
          activeFlag: true
        }
      },
      { upsert: true, new: true }
    );

    const token = signAuthToken(user.userId);
    return res.status(isNewUser ? 201 : 200).json({
      token,
      user: toPrivateUser(user.toObject()),
      isNewUser
    });
  } catch (err) {
    return next(err);
  }
});

// POST /api/auth/send-phone-otp
router.post('/send-phone-otp', requireDatabase, authLimiter, async (req, res, next) => {
  try {
    const phone = normalizePhone(req.body.phone);
    if (!E164_PHONE_REGEX.test(phone)) {
      return res.status(400).json({ error: 'Enter a valid international phone number (e.g. +2348012345678).' });
    }

    const existing = await VerificationCode.findOne({ target: phone, purpose: 'phone_auth' });
    if (existing) {
      const elapsedMs = Date.now() - existing.lastSentAt.getTime();
      if (elapsedMs < 60_000) {
        const remaining = Math.ceil((60_000 - elapsedMs) / 1000);
        return res.status(429).json({
          error: `Please wait ${remaining}s before requesting another SMS code.`,
          cooldownRemainingSeconds: remaining
        });
      }
    }

    const code = String(crypto.randomInt(100000, 1000000));
    const codeHash = await bcrypt.hash(`${phone}:${code}`, 10);
    const expiresAt = new Date(Date.now() + 5 * 60 * 1000);

    const delivery = await sendTwilioSmsOtp(phone, code);
    if (!delivery.sent) {
      return res.status(503).json({
        error: delivery.reason || 'SMS delivery is unavailable right now.'
      });
    }

    await VerificationCode.findOneAndUpdate(
      { target: phone, purpose: 'phone_auth' },
      { $set: { codeHash, attemptsLeft: 5, expiresAt, lastSentAt: new Date() } },
      { upsert: true, new: true }
    );

    return res.json({ sent: true, cooldownSeconds: 60, expiresMinutes: 5 });
  } catch (err) {
    return next(err);
  }
});

// POST /api/auth/verify-phone-otp
router.post('/verify-phone-otp', requireDatabase, authLimiter, async (req, res, next) => {
  try {
    const phone = normalizePhone(req.body.phone);
    const code = cleanString(req.body.code, 10);
    if (!E164_PHONE_REGEX.test(phone) || !/^\d{6}$/.test(code)) {
      return res.status(400).json({ error: 'Enter a valid phone number and 6-digit SMS code.' });
    }

    const challenge = await VerificationCode.findOne({ target: phone, purpose: 'phone_auth' });
    if (!challenge) {
      return res.status(400).json({ error: 'No active SMS code found. Please request a new code.' });
    }
    if (challenge.expiresAt.getTime() < Date.now()) {
      await challenge.deleteOne();
      return res.status(400).json({ error: 'SMS verification code expired. Please request a new code.' });
    }
    if (challenge.attemptsLeft <= 0) {
      await challenge.deleteOne();
      return res.status(400).json({ error: 'Too many incorrect attempts. Please request a new SMS code.' });
    }

    const matches = await bcrypt.compare(`${phone}:${code}`, challenge.codeHash);
    if (!matches) {
      const remaining = challenge.attemptsLeft - 1;
      if (remaining <= 0) {
        await challenge.deleteOne();
      } else {
        challenge.attemptsLeft = remaining;
        await challenge.save();
      }
      return res.status(400).json({
        error: remaining <= 0
          ? 'Incorrect SMS code. Maximum attempts reached; request a new code.'
          : `Incorrect SMS code. ${remaining} attempt(s) left.`
      });
    }

    await challenge.deleteOne();

    const countryCode = cleanString(req.body.countryCode, 5, 'US').toUpperCase();
    const countryName = cleanString(req.body.countryName, 60, 'United States');
    const countryFlag = cleanString(req.body.countryFlag, 12, '🇺🇸');
    const state = cleanString(req.body.state, 60);
    const city = cleanString(req.body.city, 60, 'New York');
    const currencyCode = cleanString(req.body.currencyCode, 6, 'USD').toUpperCase();
    const language = cleanString(req.body.language, 10, 'en');
    const displayNameInput = cleanString(req.body.displayName, 50);
    const deviceName = cleanString(req.body.deviceName, 80, 'Android Device');
    const deviceKey = cleanString(req.body.deviceKey, 80) || deviceName;

    const digitsOnly = phone.replace(/\D/g, '');
    let user = await User.findOne({ phone: { $in: [phone, digitsOnly] } });

    if (user && user.accountStatus === 'deleted') {
      return res.status(401).json({ error: 'This account has been deleted.' });
    }

    let isNewUser = false;
    if (!user) {
      isNewUser = true;
      const userId = `u_${crypto.randomBytes(12).toString('hex')}`;
      const username = await generateUniqueUsername(`user_${digitsOnly.slice(-6)}`);
      const resolvedName = displayNameInput || `WeApp ${digitsOnly.slice(-4)}`;

      user = await User.create({
        userId,
        username,
        displayName: resolvedName,
        phone,
        phoneVerified: true,
        countryCode,
        countryName,
        countryFlag,
        state,
        city,
        currencyCode,
        plan: 'FREE',
        coins: 100,
        rankPoints: 10,
        darkMode: false,
        themeMode: 'light',
        fontSize: 'medium',
        language,
        passwordLockEnabled: false,
        accountStatus: 'active'
      });

      const locationSummary = [city, state, countryName].filter(Boolean).join(', ');
      await Promise.all([
        WalletTransaction.create({
          userId,
          title: 'Welcome to WeApp Bonus',
          txType: 'earn',
          amount: 100
        }),
        UserNotification.create({
          userId,
          actorId: userId,
          actorName: 'WeApp Global',
          notifType: 'system',
          title: `Welcome to WeApp ${countryFlag}`,
          body: `Your phone account is verified in ${locationSummary}. +100 WeCoins added!`,
          readFlag: false
        })
      ]);
    } else {
      let changed = false;
      if (!user.phoneVerified) {
        user.phoneVerified = true;
        changed = true;
      }
      if (user.accountStatus === 'deactivated') {
        user.accountStatus = 'active';
        changed = true;
      }
      if (changed) await user.save();
    }

    await LoginSession.findOneAndUpdate(
      { userId: user.userId, deviceKey },
      {
        $set: {
          deviceName,
          city: user.city || city,
          countryName: user.countryName || countryName,
          activeFlag: true
        }
      },
      { upsert: true, new: true }
    );

    const token = signAuthToken(user.userId);
    return res.status(isNewUser ? 201 : 200).json({
      token,
      user: toPrivateUser(user.toObject()),
      isNewUser
    });
  } catch (err) {
    return next(err);
  }
});

// POST /api/auth/send-email-otp
router.post('/send-email-otp', requireDatabase, authLimiter, async (req, res, next) => {
  try {
    const email = cleanString(req.body.email, 120).toLowerCase();
    const purpose = req.body.purpose === 'reset_password' ? 'reset_password' : 'verify_email';
    const language = cleanString(req.body.language, 10, 'en');

    if (!EMAIL_REGEX.test(email)) {
      return res.status(400).json({ error: 'Please enter a valid email address.' });
    }

    const existing = await VerificationCode.findOne({ target: email, purpose });
    if (existing) {
      const elapsedMs = Date.now() - existing.lastSentAt.getTime();
      if (elapsedMs < 60_000) {
        const remaining = Math.ceil((60_000 - elapsedMs) / 1000);
        return res.status(429).json({
          error: `Please wait ${remaining}s before requesting a new verification code.`,
          cooldownRemainingSeconds: remaining
        });
      }
    }

    if (purpose === 'reset_password') {
      const account = await User.findOne({ email }).select('userId').lean();
      if (!account) {
        return res.json({ sent: true, cooldownSeconds: 60, expiresMinutes: 10 });
      }
    }

    const code = String(crypto.randomInt(100000, 1000000));
    const codeHash = await bcrypt.hash(`${email}:${code}`, 10);
    const expiresAt = new Date(Date.now() + 10 * 60 * 1000);

    const delivery = await sendResendEmailOtp(email, code, purpose, language);
    if (!delivery.sent) {
      return res.status(503).json({
        error: delivery.reason || 'Email delivery is not configured on the server.'
      });
    }

    await VerificationCode.findOneAndUpdate(
      { target: email, purpose },
      { $set: { codeHash, attemptsLeft: 5, expiresAt, lastSentAt: new Date() } },
      { upsert: true, new: true }
    );

    return res.json({ sent: true, cooldownSeconds: 60, expiresMinutes: 10 });
  } catch (err) {
    return next(err);
  }
});

// POST /api/auth/verify-email-otp
router.post('/verify-email-otp', requireDatabase, authLimiter, async (req, res, next) => {
  try {
    const email = cleanString(req.body.email, 120).toLowerCase();
    const code = cleanString(req.body.code, 10);

    if (!EMAIL_REGEX.test(email) || !/^\d{6}$/.test(code)) {
      return res.status(400).json({ error: 'Enter a valid email and 6-digit verification code.' });
    }

    const challenge = await VerificationCode.findOne({ target: email, purpose: 'verify_email' });
    if (!challenge) {
      return res.status(400).json({ error: 'No active verification code found. Request a new code.' });
    }
    if (challenge.expiresAt.getTime() < Date.now()) {
      await challenge.deleteOne();
      return res.status(400).json({ error: 'Verification code expired. Please request a new code.' });
    }
    if (challenge.attemptsLeft <= 0) {
      await challenge.deleteOne();
      return res.status(400).json({ error: 'Too many incorrect attempts. Please request a new code.' });
    }

    const matches = await bcrypt.compare(`${email}:${code}`, challenge.codeHash);
    if (!matches) {
      const remaining = challenge.attemptsLeft - 1;
      if (remaining <= 0) {
        await challenge.deleteOne();
      } else {
        challenge.attemptsLeft = remaining;
        await challenge.save();
      }
      return res.status(400).json({
        error: remaining <= 0
          ? 'Incorrect code. Maximum attempts reached; request a new code.'
          : `Incorrect verification code. ${remaining} attempt(s) left.`
      });
    }

    await challenge.deleteOne();

    const header = req.headers.authorization || '';
    if (header.startsWith('Bearer ')) {
      try {
        const jwt = require('jsonwebtoken');
        const decoded = jwt.decode(header.slice(7).trim());
        if (decoded && decoded.sub) {
          await User.updateOne(
            { userId: String(decoded.sub), email },
            { $set: { emailVerified: true, emailVerifiedAt: new Date() } }
          );
        }
      } catch (_) {
        // Ignore optional token update error
      }
    }

    return res.json({ verified: true, email });
  } catch (err) {
    return next(err);
  }
});

// POST /api/auth/forgot-password/reset
router.post('/forgot-password/reset', requireDatabase, authLimiter, async (req, res, next) => {
  try {
    const email = cleanString(req.body.email, 120).toLowerCase();
    const code = cleanString(req.body.code, 10);
    const newPassword = typeof req.body.newPassword === 'string' ? req.body.newPassword : '';
    const confirmPassword = typeof req.body.confirmPassword === 'string' ? req.body.confirmPassword : '';

    if (!EMAIL_REGEX.test(email) || !/^\d{6}$/.test(code)) {
      return res.status(400).json({ error: 'Enter a valid email and 6-digit code.' });
    }
    if (newPassword !== confirmPassword || !isValidStrongPassword(newPassword)) {
      return res.status(400).json({ error: 'Passwords must match and be 8+ characters with letters and numbers.' });
    }

    const challenge = await VerificationCode.findOne({ target: email, purpose: 'reset_password' });
    if (!challenge || challenge.expiresAt.getTime() < Date.now() || challenge.attemptsLeft <= 0) {
      if (challenge) await challenge.deleteOne();
      return res.status(400).json({ error: 'Reset code is invalid or expired. Request a new code.' });
    }

    const matches = await bcrypt.compare(`${email}:${code}`, challenge.codeHash);
    if (!matches) {
      challenge.attemptsLeft -= 1;
      await challenge.save();
      return res.status(400).json({ error: 'Incorrect reset code.' });
    }

    await challenge.deleteOne();
    const passwordHash = await bcrypt.hash(newPassword, 10);
    await User.updateOne(
      { email },
      { $set: { passwordHash, passwordUpdatedAt: new Date() } }
    );

    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
