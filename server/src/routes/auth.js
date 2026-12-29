const crypto = require('crypto');
const express = require('express');
const bcrypt = require('bcryptjs');
const rateLimit = require('express-rate-limit');
const {
  User,
  LoginSession,
  VerificationCode,
  RefreshToken,
  toPrivateUser
} = require('../models');
const {
  requireAuth,
  verifyFirebaseToken,
  hashToken,
  issueTokenPair,
  signChallengeToken,
  verifyChallengeToken,
  verifyRefreshTokenFull,
  authenticateTokenString,
  revokeJwtToken,
  revokeRefreshToken,
  revokeAllUserRefreshTokens
} = require('../middleware/auth');
const { verifyFirebaseIdTokenStrict } = require('../config/firebase');
const { sendEmailOtpMessage } = require('../services/emailService');
const { notifyUser } = require('../services/notificationService');
const { getClientIp, getDeviceKey, logSecurityEvent } = require('../utils/securityAudit');
const { cleanString, sanitizeHttpsMediaUrl, rejectSuspiciousPayload } = require('../middleware/sanitize');

const router = express.Router();

const AUTH_MAX_FAILED_ATTEMPTS = 5;
const AUTH_LOCKOUT_MS = 15 * 60 * 1000;
const OTP_TTL_MS = 10 * 60 * 1000;
const OTP_RESEND_COOLDOWN_MS = 60 * 1000;

const DEFAULT_GOOGLE_CLIENT_IDS = [
  '492612351171-o7qugtl16qmh5cfc5i5uvp3jlmmj13nh.apps.googleusercontent.com',
  '492612351171-um3fb8330fhudk56pdi2ef2o5uclisl1.apps.googleusercontent.com'
];

function getAllowedGoogleClientIds() {
  const configured = (process.env.GOOGLE_CLIENT_ID || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);
  return new Set([...configured, ...DEFAULT_GOOGLE_CLIENT_IDS]);
}

const authLimiter = rateLimit({
  windowMs: 15 * 60 * 1000,
  max: 30,
  standardHeaders: true,
  legacyHeaders: false,
  message: { error: 'Too many authentication attempts. Please wait 15 minutes and try again.' }
});

const otpLimiter = rateLimit({
  windowMs: 10 * 60 * 1000,
  max: 10,
  standardHeaders: true,
  legacyHeaders: false,
  message: { error: 'Too many OTP requests. Please wait a few minutes before retrying.' }
});

const refreshLimiter = rateLimit({
  windowMs: 15 * 60 * 1000,
  max: 60,
  standardHeaders: true,
  legacyHeaders: false,
  message: { error: 'Too many session refresh requests. Please try again shortly.' }
});

function isValidStrongPassword(password) {
  if (typeof password !== 'string') return false;
  if (password.length < 8 || password.length > 128) return false;
  return /[A-Za-z]/.test(password) && /\d/.test(password);
}

function normalizeEmail(raw) {
  return cleanString(raw, 120).toLowerCase();
}

function normalizePhone(raw) {
  return cleanString(raw, 25).replace(/[\s()-]/g, '');
}

function normalizeUsername(raw) {
  return cleanString(raw, 30)
    .toLowerCase()
    .replace(/^@+/, '')
    .replace(/[^a-z0-9_]/g, '');
}

function maskEmailAddress(email) {
  const clean = normalizeEmail(email);
  const parts = clean.split('@');
  if (parts.length !== 2) return '***';
  const [local, domain] = parts;
  const visible = local.slice(0, Math.min(2, local.length));
  return `${visible}${'*'.repeat(Math.max(2, local.length - visible.length))}@${domain}`;
}

async function generateUniqueUsername(seedText) {
  const base = normalizeUsername(seedText || 'weappuser').slice(0, 20) || 'weappuser';
  const safeBase = base.length >= 3 ? base : `we_${base}`.slice(0, 20);
  const directMatch = await User.exists({ username: safeBase });
  if (!directMatch) return safeBase;
  for (let i = 0; i < 8; i += 1) {
    const suffix = Math.floor(100 + Math.random() * 9000);
    const candidate = `${safeBase.slice(0, 24)}_${suffix}`;
    if (!(await User.exists({ username: candidate }))) return candidate;
  }
  return `weapp_${Date.now().toString(36)}`;
}

function classifyDuplicateKeyError(err) {
  if (!err || err.code !== 11000) return null;
  const key = Object.keys(err.keyPattern || err.keyValue || {})[0] || '';
  if (key === 'email') return 'An account with this email already exists.';
  if (key === 'phone') return 'An account with this phone number already exists.';
  if (key === 'username') return 'This username is already taken.';
  if (key === 'firebaseUid' || key === 'googleId') return 'This account is already registered. Please sign in.';
  return 'Account details already exist.';
}

async function upsertLoginSession(userId, req, userDoc) {
  const deviceKey = getDeviceKey(req) || `dev_${crypto.randomBytes(6).toString('hex')}`;
  const deviceName = cleanString(req.body?.deviceName, 80, 'Android Device');
  const city = cleanString(req.body?.city || userDoc?.city, 60, 'Global');
  const countryName = cleanString(req.body?.countryName || userDoc?.countryName, 60, 'Global');
  await LoginSession.findOneAndUpdate(
    { userId, deviceKey },
    {
      $set: {
        deviceName,
        city,
        countryName,
        activeFlag: true
      }
    },
    { upsert: true, new: true }
  );
  return deviceKey;
}

async function verifyGoogleIdToken(idToken) {
  const clean = cleanString(idToken, 4096);
  if (!clean) throw new Error('Google ID token is required.');
  const resp = await fetch(`https://oauth2.googleapis.com/tokeninfo?id_token=${encodeURIComponent(clean)}`, {
    signal: AbortSignal.timeout(10000)
  });
  if (!resp.ok) {
    throw new Error('Invalid or expired Google sign-in token.');
  }
  const info = await resp.json();
  const allowedAudiences = getAllowedGoogleClientIds();
  if (!info || !info.sub || !info.email) {
    throw new Error('Google account email is missing.');
  }
  const audOk = typeof info.aud === 'string' && allowedAudiences.has(info.aud);
  const azpOk = typeof info.azp === 'string' && allowedAudiences.has(info.azp);
  if (!audOk && !azpOk) {
    throw new Error('Google token audience does not match WeApp.');
  }
  if (!(info.email_verified === true || info.email_verified === 'true')) {
    throw new Error('Google account email must be verified.');
  }
  return info;
}

router.get('/check-username/:username', async (req, res, next) => {
  try {
    const clean = normalizeUsername(req.params.username);
    if (clean.length < 3) return res.json({ available: false });
    const excludeUserId = cleanString(req.query.excludeUserId, 80);
    const query = { username: clean };
    if (excludeUserId) {
      query.userId = { $ne: excludeUserId };
    }
    const exists = await User.exists(query);
    return res.json({ available: !exists });
  } catch (err) {
    return next(err);
  }
});

router.post('/register', authLimiter, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['username', 'displayName', 'email', 'bio'], routeName: 'register' })) {
      return;
    }

    const username = normalizeUsername(req.body.username);
    const displayName = cleanString(req.body.displayName, 60);
    const email = normalizeEmail(req.body.email);
    const phone = normalizePhone(req.body.phone);
    const password = typeof req.body.password === 'string' ? req.body.password : '';

    if (!displayName) return res.status(400).json({ error: 'Full name is required.' });
    if (username.length < 3) return res.status(400).json({ error: 'Username must be at least 3 characters (letters, numbers, underscore).' });
    if (!email && !phone) return res.status(400).json({ error: 'Email or phone number is required.' });
    if (email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
      return res.status(400).json({ error: 'Please enter a valid email address.' });
    }
    if (!isValidStrongPassword(password)) {
      return res.status(400).json({ error: 'Password must be at least 8 characters and include letters and numbers.' });
    }

    let firebaseUid;
    let firebaseEmailVerified = false;
    const rawFirebaseToken = cleanString(req.body.firebaseIdToken, 4096);
    if (rawFirebaseToken) {
      try {
        const decodedFb = await verifyFirebaseIdTokenStrict(rawFirebaseToken);
        firebaseUid = decodedFb.uid;
        firebaseEmailVerified = Boolean(decodedFb.email_verified && decodedFb.email && decodedFb.email.toLowerCase() === email);
      } catch (_) {
        firebaseUid = undefined;
      }
    }

    const existing = await User.findOne({
      $or: [
        { username },
        ...(email ? [{ email }] : []),
        ...(phone ? [{ phone }] : []),
        ...(firebaseUid ? [{ firebaseUid }] : [])
      ]
    }).lean();

    if (existing) {
      if (existing.username === username) return res.status(409).json({ error: 'This username is already taken.' });
      if (email && existing.email === email) return res.status(409).json({ error: 'An account with this email already exists.' });
      if (phone && existing.phone === phone) return res.status(409).json({ error: 'An account with this phone number already exists.' });
      return res.status(409).json({ error: 'Account already exists. Please sign in.' });
    }

    const passwordHash = await bcrypt.hash(password, 12);
    const userId = firebaseUid || `u_${crypto.randomUUID()}`;
    const countryName = cleanString(req.body.countryName, 60, 'United States');
    const currencyCode = cleanString(req.body.currencyCode, 10, 'USD');
    const photoUrl = sanitizeHttpsMediaUrl(req.body.photoUrl, { allowDataImage: false, maxLen: 2000 }) || '';

    const created = await User.create({
      userId,
      firebaseUid: firebaseUid || undefined,
      username,
      name: displayName,
      displayName,
      email: email || undefined,
      emailVerified: firebaseEmailVerified,
      emailVerifiedAt: firebaseEmailVerified ? new Date() : null,
      phone: phone || undefined,
      country: countryName,
      countryName,
      countryCode: cleanString(req.body.countryCode, 8, 'US'),
      countryFlag: cleanString(req.body.countryFlag, 12, '🇺🇸'),
      state: cleanString(req.body.state, 60, ''),
      city: cleanString(req.body.city, 60, 'New York'),
      currency: currencyCode,
      currencyCode,
      bio: cleanString(req.body.bio, 300, ''),
      dateOfBirth: cleanString(req.body.dateOfBirth, 30, ''),
      gender: cleanString(req.body.gender, 30, ''),
      photoURL: photoUrl,
      photoUrl,
      themeMode: ['light', 'dark', 'system'].includes(req.body.themeMode) ? req.body.themeMode : 'light',
      language: ['en', 'ha'].includes(req.body.language) ? req.body.language : 'en',
      passwordLockEnabled: Boolean(req.body.passwordLockEnabled),
      passwordHash,
      passwordUpdatedAt: new Date(),
      registrationIp: getClientIp(req),
      lastIp: getClientIp(req),
      lastDeviceKey: getDeviceKey(req),
      coins: 50,
      rankPoints: 0
    });

    const deviceKey = await upsertLoginSession(userId, req, created);
    const pair = await issueTokenPair(userId, created.tokenVersion || 0, deviceKey);

    return res.status(201).json({
      token: pair.token,
      accessToken: pair.accessToken,
      refreshToken: pair.refreshToken,
      expiresIn: pair.expiresIn,
      refreshExpiresIn: pair.refreshExpiresIn,
      user: toPrivateUser(created.toObject()),
      isNewUser: true,
      userId
    });
  } catch (err) {
    const dupMsg = classifyDuplicateKeyError(err);
    if (dupMsg) return res.status(409).json({ error: dupMsg });
    return next(err);
  }
});

router.post('/login', authLimiter, async (req, res, next) => {
  try {
    const rawIdentifier = cleanString(req.body.identifier, 120);
    const rawPhone = normalizePhone(req.body.phone);
    const password = typeof req.body.password === 'string' ? req.body.password : '';
    const identifier = rawIdentifier.toLowerCase();

    if (!identifier && !rawPhone) {
      return res.status(400).json({ error: 'Email, username, or phone number is required.' });
    }
    if (!password) {
      return res.status(400).json({ error: 'Password is required.' });
    }

    const searchClauses = [];
    if (identifier) {
      const cleanUser = identifier.replace(/^@+/, '');
      searchClauses.push({ email: identifier }, { username: cleanUser }, { phone: normalizePhone(rawIdentifier) });
    }
    if (rawPhone) {
      searchClauses.push({ phone: rawPhone });
    }

    const user = await User.findOne({ $or: searchClauses }).select('+passwordHash');
    if (!user || user.accountStatus === 'deleted') {
      return res.status(401).json({ error: 'Invalid credentials. Please check your details and try again.' });
    }

    if (user.loginLockedUntil && user.loginLockedUntil.getTime() > Date.now()) {
      const minutesLeft = Math.ceil((user.loginLockedUntil.getTime() - Date.now()) / 60000);
      return res.status(429).json({
        error: `Account temporarily locked after failed attempts. Try again in ${minutesLeft} minute(s).`
      });
    }

    let passwordMatched = false;
    if (user.passwordHash) {
      passwordMatched = await bcrypt.compare(password, user.passwordHash);
    }

    const rawFirebaseToken = cleanString(req.body.firebaseIdToken, 4096);
    if (!passwordMatched && rawFirebaseToken) {
      try {
        const fbDecoded = await verifyFirebaseIdTokenStrict(rawFirebaseToken);
        if (
          fbDecoded.uid &&
          ((user.firebaseUid && user.firebaseUid === fbDecoded.uid) ||
            (user.email &&
              fbDecoded.email &&
              fbDecoded.email_verified &&
              user.email === fbDecoded.email.toLowerCase()))
        ) {
          passwordMatched = true;
          if (!user.firebaseUid) user.firebaseUid = fbDecoded.uid;
          if (!user.passwordHash) {
            user.passwordHash = await bcrypt.hash(password, 12);
          }
        }
      } catch (_) {
        // Ignore invalid Firebase fallback token
      }
    }

    if (!passwordMatched) {
      const nextFailed = Number(user.failedLoginAttempts || 0) + 1;
      const updates = { failedLoginAttempts: nextFailed };
      if (nextFailed >= AUTH_MAX_FAILED_ATTEMPTS) {
        updates.loginLockedUntil = new Date(Date.now() + AUTH_LOCKOUT_MS);
        updates.failedLoginAttempts = 0;
      }
      await User.updateOne({ _id: user._id }, { $set: updates });
      await logSecurityEvent({
        userId: user.userId,
        action: 'FAILED_LOGIN',
        severity: 'warn',
        req,
        details: { attempts: nextFailed }
      });
      return res.status(401).json({ error: 'Incorrect password. Please try again.' });
    }

    if (user.accountStatus === 'deactivated') {
      user.accountStatus = 'active';
    }
    user.failedLoginAttempts = 0;
    user.loginLockedUntil = null;
    user.lastIp = getClientIp(req);
    user.lastDeviceKey = getDeviceKey(req);
    await user.save();

    if (user.twoFactorEnabled && user.email) {
      const code = String(crypto.randomInt(100000, 999999));
      const codeHash = await bcrypt.hash(code, 10);
      await VerificationCode.findOneAndUpdate(
        { target: user.email, purpose: '2fa_login' },
        {
          $set: {
            codeHash,
            attemptsLeft: 5,
            expiresAt: new Date(Date.now() + OTP_TTL_MS),
            lastSentAt: new Date()
          }
        },
        { upsert: true }
      );
      await sendEmailOtpMessage(user.email, code, '2fa_login', user.language || 'en');
      const challengeToken = signChallengeToken(
        { sub: user.userId, email: user.email, purpose: '2fa_login' },
        '10m'
      );
      return res.json({
        requiresTwoFactor: true,
        challengeToken,
        twoFactorEmailMasked: maskEmailAddress(user.email),
        userId: user.userId
      });
    }

    const deviceKey = await upsertLoginSession(user.userId, req, user);
    if (user.loginAlertsEnabled !== false) {
      notifyUser({
        receiverId: user.userId,
        actorId: user.userId,
        actorName: 'WeApp Security',
        notifType: 'security',
        title: 'New Sign-In Detected',
        body: `Signed in from ${cleanString(req.body.deviceName, 60, 'Android Device')}.`
      }).catch(() => {});
    }

    const pair = await issueTokenPair(user.userId, user.tokenVersion || 0, deviceKey);
    return res.json({
      token: pair.token,
      accessToken: pair.accessToken,
      refreshToken: pair.refreshToken,
      expiresIn: pair.expiresIn,
      refreshExpiresIn: pair.refreshExpiresIn,
      user: toPrivateUser(user.toObject()),
      isNewUser: false,
      userId: user.userId
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/login/verify-2fa', authLimiter, async (req, res, next) => {
  try {
    const challengeToken = cleanString(req.body.challengeToken, 2048);
    const code = cleanString(req.body.code, 12);
    if (!challengeToken || !code) {
      return res.status(400).json({ error: 'Verification code and challenge token are required.' });
    }
    let decoded;
    try {
      decoded = verifyChallengeToken(challengeToken, '2fa_login');
    } catch (_) {
      return res.status(401).json({ error: 'Two-factor challenge expired. Please sign in again.' });
    }

    const record = await VerificationCode.findOne({ target: decoded.email, purpose: '2fa_login' });
    if (!record || record.expiresAt.getTime() < Date.now()) {
      return res.status(400).json({ error: 'Verification code expired. Please sign in again.' });
    }
    if (record.attemptsLeft <= 0) {
      return res.status(429).json({ error: 'Too many invalid 2FA attempts. Please sign in again.' });
    }

    const matched = await bcrypt.compare(code, record.codeHash);
    if (!matched) {
      record.attemptsLeft -= 1;
      await record.save();
      return res.status(400).json({ error: 'Invalid 2FA verification code.' });
    }
    await VerificationCode.deleteOne({ _id: record._id });

    const user = await User.findOne({ userId: decoded.sub });
    if (!user || user.accountStatus === 'deleted') {
      return res.status(404).json({ error: 'Account not found.' });
    }
    const deviceKey = await upsertLoginSession(user.userId, req, user);
    const pair = await issueTokenPair(user.userId, user.tokenVersion || 0, deviceKey);
    return res.json({
      token: pair.token,
      accessToken: pair.accessToken,
      refreshToken: pair.refreshToken,
      expiresIn: pair.expiresIn,
      refreshExpiresIn: pair.refreshExpiresIn,
      user: toPrivateUser(user.toObject()),
      isNewUser: false,
      userId: user.userId
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/google', authLimiter, async (req, res, next) => {
  try {
    const googleIdToken = cleanString(req.body.idToken, 4096);
    const firebaseIdToken = cleanString(req.body.firebaseIdToken, 4096);

    let tokenInfo = null;
    let googleVerifyErr = null;
    if (googleIdToken) {
      try {
        tokenInfo = await verifyGoogleIdToken(googleIdToken);
      } catch (err) {
        googleVerifyErr = err;
        console.warn('[GOOGLE_AUTH] Direct Google ID token check failed:', err?.message || err);
      }
    }

    let fbDecoded = null;
    if (firebaseIdToken) {
      fbDecoded = await verifyFirebaseIdTokenStrict(firebaseIdToken).catch(() => null);
    }

    if (!tokenInfo && !fbDecoded) {
      return res.status(401).json({
        error: googleVerifyErr?.message || 'Valid Google sign-in credentials are required.'
      });
    }

    const googleSub = tokenInfo?.sub ? String(tokenInfo.sub) : '';
    const firebaseUid = fbDecoded?.uid ? String(fbDecoded.uid) : '';
    const email = normalizeEmail(tokenInfo?.email || fbDecoded?.email || '');
    const emailVerified = Boolean(
      tokenInfo?.email_verified === true ||
        tokenInfo?.email_verified === 'true' ||
        fbDecoded?.email_verified
    );
    const displayName = cleanString(
      tokenInfo?.name || fbDecoded?.name || email.split('@')[0] || 'WeApp User',
      60,
      'WeApp User'
    );
    const rawPicture = cleanString(tokenInfo?.picture || fbDecoded?.picture || '', 1500);
    const photoUrl = sanitizeHttpsMediaUrl(rawPicture, { maxLen: 1500 });

    if (!emailVerified) {
      return res.status(401).json({ error: 'Verified Google email is required to continue.' });
    }

    const orQueries = [];
    if (googleSub) orQueries.push({ googleId: googleSub });
    if (firebaseUid) orQueries.push({ firebaseUid }, { userId: firebaseUid });
    if (email && emailVerified) orQueries.push({ email });

    let user = await User.findOne({ $or: orQueries });
    let isNewUser = false;

    if (!user) {
      isNewUser = true;
      const username = await generateUniqueUsername(displayName || email.split('@')[0]);
      const userId = firebaseUid || `g_${crypto.randomUUID()}`;
      const countryName = cleanString(req.body.countryName, 60, 'United States');
      const currencyCode = cleanString(req.body.currencyCode, 10, 'USD');

      user = await User.create({
        userId,
        firebaseUid: firebaseUid || undefined,
        googleId: googleSub || undefined,
        username,
        name: displayName,
        displayName,
        email: email || undefined,
        emailVerified,
        emailVerifiedAt: emailVerified ? new Date() : null,
        country: countryName,
        countryName,
        countryCode: cleanString(req.body.countryCode, 8, 'US'),
        countryFlag: cleanString(req.body.countryFlag, 12, '🇺🇸'),
        state: cleanString(req.body.state, 60, ''),
        city: cleanString(req.body.city, 60, 'New York'),
        currency: currencyCode,
        currencyCode,
        photoURL: photoUrl,
        photoUrl,
        language: ['en', 'ha'].includes(req.body.language) ? req.body.language : 'en',
        registrationIp: getClientIp(req),
        lastIp: getClientIp(req),
        lastDeviceKey: getDeviceKey(req),
        coins: 50,
        rankPoints: 10
      });
    } else {
      if (user.accountStatus === 'deleted') {
        return res.status(403).json({ error: 'This account has been permanently deleted.' });
      }
      if (user.accountStatus === 'deactivated') {
        user.accountStatus = 'active';
      }
      if (googleSub && !user.googleId) user.googleId = googleSub;
      if (firebaseUid && !user.firebaseUid) user.firebaseUid = firebaseUid;
      if (email && !user.email) user.email = email;
      if (emailVerified && !user.emailVerified) {
        user.emailVerified = true;
        user.emailVerifiedAt = new Date();
      }
      if (photoUrl && !user.photoUrl) {
        user.photoUrl = photoUrl;
        user.photoURL = photoUrl;
      }
      user.lastIp = getClientIp(req);
      user.lastDeviceKey = getDeviceKey(req);
      await user.save();
    }

    const deviceKey = await upsertLoginSession(user.userId, req, user);
    const pair = await issueTokenPair(user.userId, user.tokenVersion || 0, deviceKey);

    return res.json({
      token: pair.token,
      accessToken: pair.accessToken,
      refreshToken: pair.refreshToken,
      expiresIn: pair.expiresIn,
      refreshExpiresIn: pair.refreshExpiresIn,
      user: toPrivateUser(user.toObject()),
      isNewUser,
      userId: user.userId
    });
  } catch (err) {
    const dupMsg = classifyDuplicateKeyError(err);
    if (dupMsg) return res.status(409).json({ error: dupMsg });
    if (/google|token/i.test(err?.message || '')) {
      return res.status(401).json({ error: err.message });
    }
    return next(err);
  }
});

router.post('/send-phone-otp', otpLimiter, async (req, res, next) => {
  try {
    const phone = normalizePhone(req.body.phone);
    if (!phone || phone.length < 7) {
      return res.status(400).json({ error: 'Please provide a valid phone number.' });
    }
    const existing = await VerificationCode.findOne({ target: phone, purpose: 'phone_auth' });
    if (existing && Date.now() - existing.lastSentAt.getTime() < OTP_RESEND_COOLDOWN_MS) {
      const cooldownRemainingSeconds = Math.ceil(
        (OTP_RESEND_COOLDOWN_MS - (Date.now() - existing.lastSentAt.getTime())) / 1000
      );
      return res.status(429).json({
        error: `Please wait ${cooldownRemainingSeconds}s before requesting another code.`,
        cooldownRemainingSeconds
      });
    }

    const code = String(crypto.randomInt(100000, 999999));
    const codeHash = await bcrypt.hash(code, 10);
    await VerificationCode.findOneAndUpdate(
      { target: phone, purpose: 'phone_auth' },
      {
        $set: {
          codeHash,
          attemptsLeft: 5,
          expiresAt: new Date(Date.now() + 5 * 60 * 1000),
          lastSentAt: new Date()
        }
      },
      { upsert: true }
    );

    return res.json({ sent: true, cooldownSeconds: 60, expiresMinutes: 5 });
  } catch (err) {
    return next(err);
  }
});

router.post('/verify-phone-otp', authLimiter, async (req, res, next) => {
  try {
    const phone = normalizePhone(req.body.phone);
    const code = cleanString(req.body.code, 12);
    const firebaseIdToken = cleanString(req.body.firebaseIdToken, 4096);

    if (!phone || phone.length < 7) {
      return res.status(400).json({ error: 'Valid phone number is required.' });
    }

    let firebaseUid = '';
    let verified = false;

    if (firebaseIdToken) {
      const decoded = await verifyFirebaseIdTokenStrict(firebaseIdToken).catch(() => null);
      const tokenPhone = normalizePhone(decoded?.phone_number || '');
      if (decoded && decoded.uid && tokenPhone && tokenPhone === phone) {
        firebaseUid = decoded.uid;
        verified = true;
      }
    }

    if (!verified && code) {
      const record = await VerificationCode.findOne({ target: phone, purpose: 'phone_auth' });
      if (!record || record.expiresAt.getTime() < Date.now()) {
        return res.status(400).json({ error: 'Phone verification code expired.' });
      }
      if (record.attemptsLeft <= 0) {
        return res.status(429).json({ error: 'Too many invalid attempts.' });
      }
      const matched = await bcrypt.compare(code, record.codeHash);
      if (!matched) {
        record.attemptsLeft -= 1;
        await record.save();
        return res.status(400).json({ error: 'Invalid verification code.' });
      }
      await VerificationCode.deleteOne({ _id: record._id });
      verified = true;
    }

    if (!verified) {
      return res.status(401).json({ error: 'Phone verification failed.' });
    }

    let user = await User.findOne({
      $or: [{ phone }, ...(firebaseUid ? [{ firebaseUid }, { userId: firebaseUid }] : [])]
    });
    let isNewUser = false;

    if (!user) {
      isNewUser = true;
      const displayName = cleanString(req.body.displayName, 60, 'WeApp User');
      const username = await generateUniqueUsername(`${displayName}_${phone.slice(-4)}`);
      const userId = firebaseUid || `p_${crypto.randomUUID()}`;
      const countryName = cleanString(req.body.countryName, 60, 'United States');
      const currencyCode = cleanString(req.body.currencyCode, 10, 'USD');

      user = await User.create({
        userId,
        firebaseUid: firebaseUid || undefined,
        username,
        name: displayName,
        displayName,
        phone,
        phoneVerified: true,
        country: countryName,
        countryName,
        countryCode: cleanString(req.body.countryCode, 8, 'US'),
        countryFlag: cleanString(req.body.countryFlag, 12, '🇺🇸'),
        state: cleanString(req.body.state, 60, ''),
        city: cleanString(req.body.city, 60, 'New York'),
        currency: currencyCode,
        currencyCode,
        language: ['en', 'ha'].includes(req.body.language) ? req.body.language : 'en',
        registrationIp: getClientIp(req),
        lastIp: getClientIp(req),
        lastDeviceKey: getDeviceKey(req),
        coins: 50,
        rankPoints: 10
      });
    } else {
      if (user.accountStatus === 'deleted') {
        return res.status(403).json({ error: 'This account has been permanently deleted.' });
      }
      if (user.accountStatus === 'deactivated') {
        user.accountStatus = 'active';
      }
      user.phoneVerified = true;
      if (firebaseUid && !user.firebaseUid) user.firebaseUid = firebaseUid;
      user.lastIp = getClientIp(req);
      user.lastDeviceKey = getDeviceKey(req);
      await user.save();
    }

    const deviceKey = await upsertLoginSession(user.userId, req, user);
    const pair = await issueTokenPair(user.userId, user.tokenVersion || 0, deviceKey);
    return res.json({
      token: pair.token,
      accessToken: pair.accessToken,
      refreshToken: pair.refreshToken,
      expiresIn: pair.expiresIn,
      refreshExpiresIn: pair.refreshExpiresIn,
      user: toPrivateUser(user.toObject()),
      isNewUser,
      userId: user.userId
    });
  } catch (err) {
    const dupMsg = classifyDuplicateKeyError(err);
    if (dupMsg) return res.status(409).json({ error: dupMsg });
    return next(err);
  }
});

router.post('/sync-user', verifyFirebaseToken, async (req, res, next) => {
  try {
    const fb = req.firebaseUser;
    let user = await User.findOne({
      $or: [{ firebaseUid: fb.uid }, { userId: fb.uid }, ...(fb.email ? [{ email: fb.email }] : [])]
    });
    let isNewUser = false;

    const cleanName = cleanString(req.body.displayName || req.body.name || fb.name, 60, 'WeApp User');
    const photoUrl = sanitizeHttpsMediaUrl(req.body.photoUrl || fb.picture, { maxLen: 1500 });
    const countryName = cleanString(req.body.countryName || req.body.country, 60, 'United States');
    const currencyCode = cleanString(req.body.currencyCode || req.body.currency, 10, 'USD');

    if (!user) {
      isNewUser = true;
      const username = await generateUniqueUsername(req.body.username || cleanName || fb.email.split('@')[0]);
      user = await User.create({
        userId: fb.uid,
        firebaseUid: fb.uid,
        username,
        name: cleanName,
        displayName: cleanName,
        email: fb.email || undefined,
        emailVerified: fb.emailVerified,
        emailVerifiedAt: fb.emailVerified ? new Date() : null,
        country: countryName,
        countryName,
        countryCode: cleanString(req.body.countryCode, 8, 'US'),
        countryFlag: cleanString(req.body.countryFlag, 12, '🇺🇸'),
        city: cleanString(req.body.city, 60, 'New York'),
        currency: currencyCode,
        currencyCode,
        photoURL: photoUrl,
        photoUrl,
        language: ['en', 'ha'].includes(req.body.language) ? req.body.language : 'en',
        fcmToken: cleanString(req.body.fcmToken, 512, ''),
        fcmTokens: req.body.fcmToken ? [cleanString(req.body.fcmToken, 512, '')].filter(Boolean) : [],
        registrationIp: getClientIp(req),
        lastIp: getClientIp(req),
        coins: 50,
        rankPoints: 10
      });
    } else {
      if (!user.firebaseUid) user.firebaseUid = fb.uid;
      if (fb.emailVerified && !user.emailVerified) {
        user.emailVerified = true;
        user.emailVerifiedAt = new Date();
      }
      if (photoUrl && !user.photoUrl) {
        user.photoUrl = photoUrl;
        user.photoURL = photoUrl;
      }
      if (req.body.fcmToken) {
        const cleanTok = cleanString(req.body.fcmToken, 512, '');
        if (cleanTok) {
          user.fcmToken = cleanTok;
          const prev = Array.isArray(user.fcmTokens) ? user.fcmTokens : [];
          if (!prev.includes(cleanTok)) user.fcmTokens = [...prev, cleanTok];
          await User.updateMany(
            { userId: { $ne: user.userId }, fcmTokens: cleanTok },
            { $pull: { fcmTokens: cleanTok } }
          ).catch(() => {});
          await User.updateMany(
            { userId: { $ne: user.userId }, fcmToken: cleanTok },
            { $set: { fcmToken: '' } }
          ).catch(() => {});
        }
      }
      user.lastIp = getClientIp(req);
      await user.save();
    }

    const deviceKey = await upsertLoginSession(user.userId, req, user);
    const pair = await issueTokenPair(user.userId, user.tokenVersion || 0, deviceKey);
    return res.json({
      token: pair.token,
      accessToken: pair.accessToken,
      refreshToken: pair.refreshToken,
      expiresIn: pair.expiresIn,
      refreshExpiresIn: pair.refreshExpiresIn,
      user: toPrivateUser(user.toObject()),
      isNewUser,
      userId: user.userId
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/refresh', refreshLimiter, async (req, res, next) => {
  try {
    const rawRefreshToken = cleanString(req.body?.refreshToken, 4096);
    if (!rawRefreshToken) {
      return res.status(401).json({ error: 'Refresh token is required.' });
    }

    let decoded;
    try {
      decoded = verifyRefreshTokenFull(rawRefreshToken);
    } catch (_) {
      return res.status(401).json({ error: 'Session expired. Please sign in again.' });
    }

    const tokenHash = hashToken(rawRefreshToken);
    const stored = await RefreshToken.findOne({ tokenHash }).lean();
    if (!stored || !stored.expiresAt || new Date(stored.expiresAt).getTime() <= Date.now()) {
      return res.status(401).json({ error: 'Session expired. Please sign in again.' });
    }

    if (stored.revokedAt) {
      await revokeAllUserRefreshTokens(stored.userId);
      await logSecurityEvent({
        userId: stored.userId,
        action: 'REFRESH_TOKEN_REUSE',
        severity: 'critical',
        req,
        details: { jti: stored.jti }
      });
      return res.status(401).json({ error: 'Session was revoked for security. Please sign in again.' });
    }

    const user = await User.findOne({
      $or: [{ userId: decoded.sub }, { firebaseUid: decoded.sub }]
    }).lean();
    if (!user || user.accountStatus === 'deleted') {
      await RefreshToken.updateOne({ _id: stored._id }, { $set: { revokedAt: new Date() } });
      return res.status(401).json({ error: 'Account no longer active. Please sign in again.' });
    }

    if (Number(decoded.tv || 0) !== Number(user.tokenVersion || 0)) {
      await RefreshToken.updateOne({ _id: stored._id }, { $set: { revokedAt: new Date() } });
      return res.status(401).json({ error: 'Session invalidated. Please sign in again.' });
    }

    const deviceKey = cleanString(req.body?.deviceKey || getDeviceKey(req) || stored.deviceKey, 80);
    const nextPair = await issueTokenPair(user.userId, user.tokenVersion || 0, deviceKey);
    const rotated = await RefreshToken.findOneAndUpdate(
      { _id: stored._id, revokedAt: null },
      { $set: { revokedAt: new Date(), replacedByJti: nextPair.refreshJti } },
      { new: true }
    );

    if (!rotated) {
      await RefreshToken.deleteOne({ jti: nextPair.refreshJti }).catch(() => {});
      return res.status(401).json({ error: 'Session already refreshed. Please retry.' });
    }

    return res.json({
      token: nextPair.token,
      accessToken: nextPair.accessToken,
      refreshToken: nextPair.refreshToken,
      expiresIn: nextPair.expiresIn,
      refreshExpiresIn: nextPair.refreshExpiresIn,
      user: toPrivateUser(user),
      userId: user.userId
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/logout', async (req, res, next) => {
  try {
    const allDevices = Boolean(req.body?.allDevices);
    const deviceKey = cleanString(req.body?.deviceKey || getDeviceKey(req), 80);
    const fcmToken = cleanString(req.body?.fcmToken, 512, '');
    const rawRefreshToken = cleanString(req.body?.refreshToken, 4096);

    const authHeader = (req.headers && req.headers.authorization) || '';
    const bearerToken = authHeader.startsWith('Bearer ') ? authHeader.slice(7).trim() : '';

    let userId = '';
    if (bearerToken) {
      const authResult = await authenticateTokenString(bearerToken);
      if (authResult.ok) {
        userId = authResult.userId;
        if (authResult.authTokenPayload) {
          await revokeJwtToken(authResult.authTokenPayload);
        }
      }
    }

    if (rawRefreshToken) {
      try {
        const decodedRefresh = verifyRefreshTokenFull(rawRefreshToken);
        if (!userId) userId = decodedRefresh.sub;
      } catch (_) {
        // Proceed with hash revocation even if JWT expired
      }
      await revokeRefreshToken(rawRefreshToken);
    }

    if (userId) {
      if (allDevices) {
        await User.updateOne(
          { userId },
          { $inc: { tokenVersion: 1 }, $set: { fcmToken: '', fcmTokens: [] } }
        );
        await revokeAllUserRefreshTokens(userId);
        await LoginSession.updateMany({ userId }, { $set: { activeFlag: false } });
      } else {
        if (fcmToken) {
          await User.updateOne({ userId }, { $pull: { fcmTokens: fcmToken } });
          await User.updateOne({ userId, fcmToken }, { $set: { fcmToken: '' } });
        }
        if (deviceKey) {
          await LoginSession.updateMany({ userId, deviceKey }, { $set: { activeFlag: false } });
        }
      }
    }

    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.get('/me', requireAuth, async (req, res, next) => {
  try {
    const fresh = await User.findOne({ userId: req.userId }).lean();
    if (!fresh || fresh.accountStatus === 'deleted') {
      return res.status(404).json({ error: 'Account not found.' });
    }
    return res.json({ user: toPrivateUser(fresh) });
  } catch (err) {
    return next(err);
  }
});

router.post('/verify-password', requireAuth, async (req, res, next) => {
  try {
    const password = typeof req.body.password === 'string' ? req.body.password : '';
    const user = await User.findOne({ userId: req.userId }).select('+passwordHash').lean();
    if (!user || !user.passwordHash) {
      return res.json({ valid: false });
    }
    const valid = await bcrypt.compare(password, user.passwordHash);
    return res.json({ valid });
  } catch (err) {
    return next(err);
  }
});

router.put('/password', requireAuth, async (req, res, next) => {
  try {
    const currentPassword = typeof req.body.currentPassword === 'string' ? req.body.currentPassword : '';
    const newPassword = typeof req.body.newPassword === 'string' ? req.body.newPassword : '';
    const confirmPassword = typeof req.body.confirmPassword === 'string' ? req.body.confirmPassword : '';

    if (newPassword !== confirmPassword) {
      return res.status(400).json({ error: 'New passwords do not match.' });
    }
    if (!isValidStrongPassword(newPassword)) {
      return res.status(400).json({ error: 'New password must be at least 8 characters with letters and numbers.' });
    }

    const user = await User.findOne({ userId: req.userId }).select('+passwordHash');
    if (!user) return res.status(404).json({ error: 'User not found.' });

    if (user.passwordHash) {
      const ok = await bcrypt.compare(currentPassword, user.passwordHash);
      if (!ok) return res.status(401).json({ error: 'Current password is incorrect.' });
    }

    user.passwordHash = await bcrypt.hash(newPassword, 12);
    user.passwordUpdatedAt = new Date();
    user.tokenVersion = Number(user.tokenVersion || 0) + 1;
    await user.save();

    await revokeAllUserRefreshTokens(user.userId);
    const pair = await issueTokenPair(user.userId, user.tokenVersion, getDeviceKey(req));
    return res.json({
      ok: true,
      token: pair.token,
      accessToken: pair.accessToken,
      refreshToken: pair.refreshToken
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/send-email-otp', otpLimiter, async (req, res, next) => {
  try {
    let email = normalizeEmail(req.body.email);
    const purpose = ['verify_email', 'reset_password', '2fa_login'].includes(req.body.purpose)
      ? req.body.purpose
      : 'verify_email';
    const language = ['en', 'ha'].includes(req.body.language) ? req.body.language : 'en';
    const challengeToken = cleanString(req.body.challengeToken, 2048);

    if (purpose === '2fa_login' && !email && challengeToken) {
      let decoded;
      try {
        decoded = verifyChallengeToken(challengeToken, '2fa_login');
      } catch (_) {
        return res.status(401).json({ error: 'Two-factor challenge expired. Please sign in again.' });
      }
      email = normalizeEmail(decoded?.email);
    }

    if (!email || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
      return res.status(400).json({ error: 'Valid email address is required.' });
    }

    if (purpose === 'reset_password') {
      const account = await User.findOne({ email }).select('userId accountStatus').lean();
      if (!account || account.accountStatus === 'deleted') {
        return res.status(404).json({ error: 'No WeApp account was found with this email.' });
      }
    }

    const existing = await VerificationCode.findOne({ target: email, purpose });
    if (existing && Date.now() - existing.lastSentAt.getTime() < OTP_RESEND_COOLDOWN_MS) {
      const cooldownRemainingSeconds = Math.ceil(
        (OTP_RESEND_COOLDOWN_MS - (Date.now() - existing.lastSentAt.getTime())) / 1000
      );
      return res.status(429).json({
        error: `Please wait ${cooldownRemainingSeconds}s before requesting another email code.`,
        cooldownRemainingSeconds
      });
    }

    const code = String(crypto.randomInt(100000, 999999));
    const codeHash = await bcrypt.hash(code, 10);
    await VerificationCode.findOneAndUpdate(
      { target: email, purpose },
      {
        $set: {
          codeHash,
          attemptsLeft: 5,
          expiresAt: new Date(Date.now() + OTP_TTL_MS),
          lastSentAt: new Date()
        }
      },
      { upsert: true }
    );

    const delivery = await sendEmailOtpMessage(email, code, purpose, language);
    if (!delivery.sent) {
      await VerificationCode.deleteOne({ target: email, purpose });
      return res.status(503).json({
        error: delivery.reason || 'Email delivery provider is not configured on the server.'
      });
    }

    return res.json({ sent: true, cooldownSeconds: 60, expiresMinutes: 10 });
  } catch (err) {
    return next(err);
  }
});

router.post('/verify-email-otp', otpLimiter, async (req, res, next) => {
  try {
    const email = normalizeEmail(req.body.email);
    const code = cleanString(req.body.code, 12);
    if (!email || !code) {
      return res.status(400).json({ error: 'Email and 6-digit code are required.' });
    }

    const record = await VerificationCode.findOne({ target: email, purpose: 'verify_email' });
    if (!record || record.expiresAt.getTime() < Date.now()) {
      return res.status(400).json({ error: 'Verification code expired. Please request a new code.' });
    }
    if (record.attemptsLeft <= 0) {
      return res.status(429).json({ error: 'Too many incorrect attempts. Please request a new code.' });
    }

    const matched = await bcrypt.compare(code, record.codeHash);
    if (!matched) {
      record.attemptsLeft -= 1;
      await record.save();
      return res.status(400).json({ error: 'Incorrect verification code.' });
    }

    await VerificationCode.deleteOne({ _id: record._id });
    const verificationProof = signChallengeToken({ sub: email, purpose: 'email_verified' }, '15m');

    return res.json({
      verified: true,
      email,
      verificationProof
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/forgot-password/reset', authLimiter, async (req, res, next) => {
  try {
    const email = normalizeEmail(req.body.email);
    const code = cleanString(req.body.code, 12);
    const newPassword = typeof req.body.newPassword === 'string' ? req.body.newPassword : '';
    const confirmPassword = typeof req.body.confirmPassword === 'string' ? req.body.confirmPassword : '';

    if (!email || !code) {
      return res.status(400).json({ error: 'Email and reset code are required.' });
    }
    if (newPassword !== confirmPassword) {
      return res.status(400).json({ error: 'Passwords do not match.' });
    }
    if (!isValidStrongPassword(newPassword)) {
      return res.status(400).json({ error: 'Password must be at least 8 characters with letters and numbers.' });
    }

    const record = await VerificationCode.findOne({ target: email, purpose: 'reset_password' });
    if (!record || record.expiresAt.getTime() < Date.now()) {
      return res.status(400).json({ error: 'Reset code expired. Please request a new one.' });
    }
    if (record.attemptsLeft <= 0) {
      return res.status(429).json({ error: 'Too many invalid attempts. Request a new code.' });
    }

    const matched = await bcrypt.compare(code, record.codeHash);
    if (!matched) {
      record.attemptsLeft -= 1;
      await record.save();
      return res.status(400).json({ error: 'Invalid password reset code.' });
    }
    await VerificationCode.deleteOne({ _id: record._id });

    const passwordHash = await bcrypt.hash(newPassword, 12);
    const user = await User.findOneAndUpdate(
      { email, accountStatus: { $ne: 'deleted' } },
      {
        $set: {
          passwordHash,
          passwordUpdatedAt: new Date(),
          failedLoginAttempts: 0,
          loginLockedUntil: null
        },
        $inc: { tokenVersion: 1 }
      },
      { new: true }
    );
    if (!user) return res.status(404).json({ error: 'Account not found.' });
    await revokeAllUserRefreshTokens(user.userId);
    await LoginSession.updateMany({ userId: user.userId }, { $set: { activeFlag: false } });

    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
module.exports.isValidStrongPassword = isValidStrongPassword;
module.exports.classifyDuplicateKeyError = classifyDuplicateKeyError;
