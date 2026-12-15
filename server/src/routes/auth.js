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
const { requireDatabase, ensureCleanIndexes } = require('../config/db');
const { admin, hasServiceAccount, verifyFirebaseIdTokenStrict } = require('../config/firebase');
const {
  requireAuth,
  verifyFirebaseToken,
  signAuthToken,
  signChallengeToken,
  verifyChallengeToken,
  verifyAuthTokenFull,
  revokeJwtToken
} = require('../middleware/auth');
const { RevokedToken } = require('../models');
const {
  cleanString,
  cleanBoolean,
  sanitizeHttpsMediaUrl,
  rejectSuspiciousPayload
} = require('../middleware/sanitize');
const { sendEmailOtpMessage } = require('../utils/emailSender');
const { getClientIp, getDeviceKey, logSecurityEvent } = require('../utils/securityAudit');

const router = express.Router();

const authLimiter = rateLimit({
  windowMs: 10 * 60 * 1000,
  max: 30,
  standardHeaders: true,
  legacyHeaders: false,
  keyGenerator: (req) => getClientIp(req) || req.ip || 'unknown',
  message: { error: 'Too many authentication attempts. Please wait a few minutes.' }
});

const EMAIL_REGEX = /^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$/;
const USERNAME_REGEX = /^[a-z0-9_]{3,30}$/;
const E164_PHONE_REGEX = /^\+[1-9]\d{6,14}$/;
const MAX_FAILED_LOGINS = 5;
const LOCK_DURATION_MS = 15 * 60 * 1000;

function isValidStrongPassword(pwd) {
  if (typeof pwd !== 'string' || pwd.length < 8 || pwd.length > 128) return false;
  return /[A-Z]/.test(pwd) && /[0-9]/.test(pwd);
}

function maskEmail(email) {
  const parts = String(email || '').split('@');
  if (parts.length !== 2) return '***';
  const local = parts[0];
  const visible = local.length <= 2 ? local.slice(0, 1) : local.slice(0, 2);
  return `${visible}***@${parts[1]}`;
}

function normalizePhone(rawPhone) {
  const trimmed = cleanString(rawPhone, 25);
  const digits = trimmed.replace(/\D/g, '').replace(/^0+/, '');
  if (digits.length < 7 || digits.length > 15) return '';
  return `+${digits}`;
}

function buildPhoneCandidates(rawPhone) {
  const trimmed = cleanString(rawPhone, 25);
  const digits = trimmed.replace(/\D/g, '');
  if (digits.length < 7 || digits.length > 15) return [];
  const stripped = digits.replace(/^0+/, '');
  const out = new Set([`+${digits}`, digits]);
  if (stripped.length >= 7) {
    out.add(`+${stripped}`);
    out.add(stripped);
  }
  return Array.from(out);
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

const INTERNAL_OR_LEGACY_DUP_FIELDS = new Set([
  'firebaseUid',
  'uid',
  'id',
  'userId',
  'idempotencyKey',
  'mobile',
  'phoneNumber'
]);

function extractDuplicateKeyInfo(err) {
  const fields = [];
  const values = {};

  if (err && err.keyPattern && typeof err.keyPattern === 'object') {
    for (const k of Object.keys(err.keyPattern)) {
      if (k && !fields.includes(k)) fields.push(k);
    }
  }
  if (err && err.keyValue && typeof err.keyValue === 'object') {
    for (const [k, v] of Object.entries(err.keyValue)) {
      if (k && !fields.includes(k)) fields.push(k);
      values[k] = v;
    }
  }

  const msg = String((err && err.message) || '');
  if (fields.length === 0) {
    const dupKeyBlock = msg.match(/dup key:\s*\{([^}]+)\}/i);
    if (dupKeyBlock && dupKeyBlock[1]) {
      const pairs = dupKeyBlock[1].split(',');
      for (const pair of pairs) {
        const idx = pair.indexOf(':');
        if (idx > 0) {
          const k = pair.slice(0, idx).trim().replace(/^["']|["']$/g, '');
          const rawVal = pair.slice(idx + 1).trim();
          if (k && !fields.includes(k)) fields.push(k);
          if (rawVal === 'null') values[k] = null;
          else if (rawVal === '""' || rawVal === "''") values[k] = '';
          else values[k] = rawVal.replace(/^["']|["']$/g, '');
        }
      }
    }
  }
  if (fields.length === 0) {
    const indexMatch = msg.match(/index:\s*([A-Za-z0-9_.-]+)/i);
    if (indexMatch && indexMatch[1]) {
      const stripped = indexMatch[1].replace(/_-?1$/, '').trim();
      if (stripped) fields.push(stripped);
    }
  }

  return { fields, values };
}

function classifyDuplicateKeyError(err, candidate = {}) {
  const { fields, values } = extractDuplicateKeyInfo(err);

  for (const field of fields) {
    const hasKeyValue = Object.prototype.hasOwnProperty.call(values, field);
    const val = values[field];
    if (INTERNAL_OR_LEGACY_DUP_FIELDS.has(field)) {
      return { kind: 'stale_or_internal', field, fields };
    }
    if (
      (field === 'email' || field === 'phone' || field === 'googleId') &&
      hasKeyValue &&
      (val === null || val === '')
    ) {
      return { kind: 'stale_or_internal', field, fields };
    }
  }

  if (fields.includes('username')) {
    const uname = cleanString(candidate.username || values.username, 30);
    return {
      kind: 'conflict',
      field: 'username',
      fields,
      message: uname ? `Username @${uname} is already taken.` : 'This username is already taken.'
    };
  }
  if (fields.includes('email')) {
    return {
      kind: 'conflict',
      field: 'email',
      fields,
      message: 'An account with this email already exists. Please Sign In.'
    };
  }
  if (fields.includes('phone')) {
    return {
      kind: 'conflict',
      field: 'phone',
      fields,
      message: 'An account with this phone number already exists.'
    };
  }
  if (fields.includes('googleId')) {
    return {
      kind: 'conflict',
      field: 'googleId',
      fields,
      message: 'This Google account is already linked to another WeApp account.'
    };
  }

  return {
    kind: 'stale_or_internal',
    field: fields[0] || 'unknown',
    fields
  };
}

async function createUserWithIndexHeal(buildPayload, candidate = {}) {
  try {
    return await User.create(buildPayload(false));
  } catch (err) {
    if (err && err.code === 11000) {
      const info = classifyDuplicateKeyError(err, candidate);
      if (info.kind === 'stale_or_internal') {
        console.warn(`[AUTH_INDEX_HEAL] Retrying User.create after 11000 on ${info.field}: ${err.message}`);
        await ensureCleanIndexes({ force: true }).catch(() => {});
        return await User.create(buildPayload(info.field === 'userId'));
      }
    }
    throw err;
  }
}

async function recordLoginSession({ userId, deviceKey, deviceName, city, countryName }) {
  try {
    await LoginSession.findOneAndUpdate(
      { userId, deviceKey },
      {
        $set: {
          deviceName,
          city: city || 'Global',
          countryName: countryName || 'Global',
          activeFlag: true
        }
      },
      { upsert: true, new: true }
    );
  } catch (err) {
    console.warn('[AUTH_SESSION_WARN]', err && err.message ? err.message : err);
  }
}

async function recordPostSignupSideEffects({
  userId,
  deviceKey,
  deviceName,
  city,
  countryName,
  countryFlag,
  notifBody,
  includeSession = false
}) {
  try {
    const tasks = [
      WalletTransaction.findOneAndUpdate(
        { userId, idempotencyKey: 'welcome_bonus' },
        {
          $setOnInsert: {
            userId,
            title: 'Welcome to WeApp Bonus',
            txType: 'earn',
            amount: 100,
            idempotencyKey: 'welcome_bonus'
          }
        },
        { upsert: true, new: true }
      ),
      UserNotification.create({
        userId,
        actorId: userId,
        actorName: 'WeApp Global',
        notifType: 'system',
        title: `Welcome to WeApp ${countryFlag}`,
        body: notifBody,
        readFlag: false
      })
    ];
    if (includeSession) {
      tasks.push(
        LoginSession.findOneAndUpdate(
          { userId, deviceKey },
          {
            $set: {
              deviceName,
              city: city || 'Global',
              countryName: countryName || 'Global',
              activeFlag: true
            }
          },
          { upsert: true, new: true }
        )
      );
    }
    await Promise.all(tasks);
  } catch (err) {
    console.warn('[AUTH_POST_SIGNUP_WARN]', err && err.message ? err.message : err);
  }
}

const WEAPP_DEFAULT_GOOGLE_CLIENT_IDS = [
  '492612351171-o7qugtl16qmh5cfc5i5uvp3jlmmj13nh.apps.googleusercontent.com',
  '492612351171-um3fb8330fhudk56pdi2ef2o5uclisl1.apps.googleusercontent.com'
];

async function verifyGoogleIdToken(idToken) {
  const token = typeof idToken === 'string' ? idToken.trim() : '';
  if (!token) {
    return { ok: false, error: 'Google ID token is required.' };
  }

  const configuredClientIds = (process.env.GOOGLE_CLIENT_ID || '')
    .split(',')
    .map((s) => s.trim())
    .filter((s) => s && !s.startsWith('YOUR_') && !s.startsWith('MY_'));
  const allowedClientIds = Array.from(
    new Set([...configuredClientIds, ...WEAPP_DEFAULT_GOOGLE_CLIENT_IDS])
  );

  let resp;
  try {
    resp = await fetch(
      `https://oauth2.googleapis.com/tokeninfo?id_token=${encodeURIComponent(token)}`,
      { signal: AbortSignal.timeout(12000) }
    );
  } catch (_) {
    return { ok: false, error: 'Unable to reach Google authentication servers. Please try again.' };
  }

  if (!resp.ok) {
    return { ok: false, error: 'Invalid or expired Google credential. Please try again.' };
  }

  let payload;
  try {
    payload = await resp.json();
  } catch (_) {
    return { ok: false, error: 'Invalid response from Google authentication servers.' };
  }

  const validIssuer = payload.iss === 'accounts.google.com' || payload.iss === 'https://accounts.google.com';
  const emailVerified = payload.email_verified === true || payload.email_verified === 'true';
  const notExpired = Number(payload.exp || 0) * 1000 > Date.now();

  if (!validIssuer || !notExpired || !payload.sub || !payload.email || !emailVerified) {
    return { ok: false, error: 'Google account could not be verified.' };
  }

  const audMatches = allowedClientIds.includes(payload.aud);
  const azpMatches = Boolean(payload.azp && allowedClientIds.includes(payload.azp));
  if (!audMatches && !azpMatches) {
    console.warn(`[GOOGLE_AUTH_CLIENT_MISMATCH] aud=${payload.aud || 'none'} azp=${payload.azp || 'none'}`);
    return { ok: false, error: 'Google OAuth client ID mismatch. Check GOOGLE_CLIENT_ID on the server.' };
  }

  const safePhoto = sanitizeHttpsMediaUrl(String(payload.picture || ''), { allowDataImage: false, maxLen: 500 });

  return {
    ok: true,
    googleId: String(payload.sub),
    email: String(payload.email).toLowerCase(),
    displayName: cleanString(payload.name || payload.given_name || 'WeApp User', 50) || 'WeApp User',
    photoUrl: safePhoto
  };
}

let cachedFirebaseCerts = { certs: null, expiresAt: 0 };

async function getFirebasePublicCerts() {
  if (cachedFirebaseCerts.certs && Date.now() < cachedFirebaseCerts.expiresAt) {
    return cachedFirebaseCerts.certs;
  }
  const resp = await fetch('https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com');
  if (!resp.ok) {
    throw new Error('Unable to fetch Firebase verification certificates.');
  }
  const certs = await resp.json();
  const cacheControl = resp.headers.get('cache-control') || '';
  const maxAgeMatch = cacheControl.match(/max-age=(\d+)/i);
  const ttlMs = (maxAgeMatch ? Number(maxAgeMatch[1]) : 3600) * 1000;
  cachedFirebaseCerts = { certs, expiresAt: Date.now() + ttlMs };
  return certs;
}

function decodeBase64UrlJson(segment) {
  const padded = segment.replace(/-/g, '+').replace(/_/g, '/').padEnd(Math.ceil(segment.length / 4) * 4, '=');
  return JSON.parse(Buffer.from(padded, 'base64').toString('utf8'));
}

async function verifyFirebasePhoneIdToken(idToken) {
  const token = typeof idToken === 'string' ? idToken.trim() : '';
  if (!token) {
    return { ok: false, error: 'Firebase verification token is required.' };
  }
  const parts = token.split('.');
  if (parts.length !== 3) {
    return { ok: false, error: 'Invalid Firebase token format.' };
  }

  let header;
  let payload;
  try {
    header = decodeBase64UrlJson(parts[0]);
    payload = decodeBase64UrlJson(parts[1]);
  } catch (_) {
    return { ok: false, error: 'Malformed Firebase authentication token.' };
  }

  if (header.alg !== 'RS256' || !header.kid) {
    return { ok: false, error: 'Unsupported Firebase token algorithm.' };
  }

  const certs = await getFirebasePublicCerts();
  const certPem = certs[header.kid];
  if (!certPem) {
    return { ok: false, error: 'Firebase signing certificate not found.' };
  }

  const sigBuf = Buffer.from(
    parts[2].replace(/-/g, '+').replace(/_/g, '/').padEnd(Math.ceil(parts[2].length / 4) * 4, '='),
    'base64'
  );
  const verifier = crypto.createVerify('RSA-SHA256');
  verifier.update(`${parts[0]}.${parts[1]}`);
  if (!verifier.verify(certPem, sigBuf)) {
    return { ok: false, error: 'Invalid Firebase token signature.' };
  }

  const allowedProjects = (process.env.FIREBASE_PROJECT_ID || 'weapp-33ef6')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);

  const nowMs = Date.now();
  const expMs = Number(payload.exp || 0) * 1000;
  const iatMs = Number(payload.iat || 0) * 1000;
  const projectMatched = allowedProjects.some(
    (pid) => payload.aud === pid && payload.iss === `https://securetoken.google.com/${pid}`
  );

  if (!projectMatched || expMs <= nowMs || iatMs > nowMs + 60_000 || !payload.sub) {
    return { ok: false, error: 'Expired or invalid Firebase authentication session.' };
  }

  const verifiedPhone = normalizePhone(payload.phone_number);
  if (!E164_PHONE_REGEX.test(verifiedPhone)) {
    return { ok: false, error: 'Firebase account does not contain a verified phone number.' };
  }

  return { ok: true, phone: verifiedPhone, uid: String(payload.sub) };
}

async function resolveOptionalFirebaseUid(rawFirebaseIdToken, expectedEmail = '') {
  const token = typeof rawFirebaseIdToken === 'string' ? rawFirebaseIdToken.trim() : '';
  if (!token) return '';
  try {
    const decoded = await verifyFirebaseIdTokenStrict(token);
    const uid = typeof decoded?.uid === 'string' ? decoded.uid : String(decoded?.sub || '');
    if (!uid) return '';
    const tokenEmail = typeof decoded?.email === 'string' ? decoded.email.trim().toLowerCase() : '';
    const cleanExpected = String(expectedEmail || '').trim().toLowerCase();
    if (cleanExpected && tokenEmail && tokenEmail !== cleanExpected) {
      return '';
    }
    const existingOwner = await User.findOne({ firebaseUid: uid, accountStatus: { $ne: 'deleted' } })
      .select('userId email')
      .lean();
    if (existingOwner && cleanExpected && existingOwner.email && existingOwner.email !== cleanExpected) {
      return '';
    }
    return uid;
  } catch (_) {
    return '';
  }
}

async function mintOptionalFirebaseCustomToken(uid) {
  if (!hasServiceAccount || !uid) return '';
  try {
    return await admin.auth().createCustomToken(String(uid));
  } catch (_) {
    return '';
  }
}

async function sendEmailOtp(toEmail, code, purpose, language) {
  return sendEmailOtpMessage(toEmail, code, purpose, language);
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
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['username', 'displayName', 'bio', 'state', 'city', 'email'],
        routeName: 'auth/register'
      })
    ) {
      return;
    }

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
    const photoUrl = sanitizeHttpsMediaUrl(req.body.photoUrl, { allowDataImage: true, maxLen: 1500 });
    const themeMode = ['dark', 'light', 'system'].includes(req.body.themeMode) ? req.body.themeMode : 'light';
    const language = cleanString(req.body.language, 10, 'en');
    const passwordLockEnabled = cleanBoolean(req.body.passwordLockEnabled, false);
    const deviceName = cleanString(req.body.deviceName, 80, 'Android Device');
    const deviceKey = cleanString(req.body.deviceKey, 80) || getDeviceKey(req) || deviceName;
    const clientIp = getClientIp(req);

    if (!USERNAME_REGEX.test(username)) {
      return res.status(400).json({ error: 'Username must be 3-30 characters (letters, numbers, underscores).' });
    }
    if (!displayName) {
      return res.status(400).json({ error: 'Full name is required.' });
    }
    if (!EMAIL_REGEX.test(email)) {
      return res.status(400).json({ error: 'Please enter a valid email address.' });
    }
    if (!E164_PHONE_REGEX.test(phone)) {
      return res.status(400).json({ error: 'Please enter a valid international phone number.' });
    }
    if (!isValidStrongPassword(password)) {
      return res.status(400).json({
        error: 'Password must be at least 8 characters and include 1 capital letter and 1 number.'
      });
    }

    const conflict = await User.findOne({
      $or: [{ username }, { email }, { phone }]
    })
      .select('+passwordHash username email phone emailVerified phoneVerified accountStatus userId tokenVersion')
      .lean();

    if (conflict) {
      const isSameUnverifiedRetry =
        conflict.accountStatus !== 'deleted' &&
        !conflict.emailVerified &&
        !conflict.phoneVerified &&
        conflict.username === username &&
        conflict.email === email &&
        conflict.phone === phone &&
        Boolean(conflict.passwordHash) &&
        (await bcrypt.compare(password, conflict.passwordHash));

      if (isSameUnverifiedRetry) {
        const existingFull = await User.findOneAndUpdate(
          { userId: conflict.userId },
          {
            $set: {
              lastIp: clientIp,
              lastDeviceKey: deviceKey,
              accountStatus: 'active'
            }
          },
          { new: true }
        ).lean();
        if (existingFull) {
          const retryToken = signAuthToken(existingFull.userId, existingFull.tokenVersion || 0);
          return res.status(200).json({ token: retryToken, user: toPrivateUser(existingFull) });
        }
      }

      if (conflict.username === username) {
        return res.status(409).json({ error: `Username @${username} is already taken.` });
      }
      if (conflict.email === email) {
        return res.status(409).json({ error: 'An account with this email already exists. Please Sign In.' });
      }
      return res.status(409).json({ error: 'An account with this phone number already exists.' });
    }

    let userId = `u_${crypto.randomBytes(12).toString('hex')}`;
    const optionalFirebaseUid = await resolveOptionalFirebaseUid(req.body.firebaseIdToken, email);
    const passwordHash = await bcrypt.hash(password, 12);

    const createdUser = await createUserWithIndexHeal(
      (regenerateUserId) => {
        if (regenerateUserId) {
          userId = `u_${crypto.randomBytes(12).toString('hex')}`;
        }
        return {
          firebaseUid: optionalFirebaseUid || undefined,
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
          registrationIp: clientIp,
          lastIp: clientIp,
          lastDeviceKey: deviceKey,
          tokenVersion: 0,
          accountStatus: 'active'
        };
      },
      { username, email, phone }
    );

    const locationSummary = [city, state, countryName].filter(Boolean).join(', ');
    await recordPostSignupSideEffects({
      userId: createdUser.userId,
      deviceKey,
      deviceName,
      city,
      countryName,
      countryFlag,
      notifBody: `Your global account is live in ${locationSummary}. +100 WeCoins added!`,
      includeSession: true
    });

    const token = signAuthToken(createdUser.userId, 0);
    const firebaseCustomToken = await mintOptionalFirebaseCustomToken(createdUser.firebaseUid);
    return res.status(201).json({
      token,
      firebaseCustomToken,
      user: toPrivateUser(createdUser.toObject())
    });
  } catch (err) {
    if (err && err.code === 11000) {
      const info = classifyDuplicateKeyError(err, {
        username: cleanString(req.body?.username, 30).toLowerCase().replace(/^@/, '')
      });
      if (info.kind === 'conflict' && info.message) {
        return res.status(409).json({ error: info.message });
      }
      return res.status(503).json({ error: 'Registration service is updating database indexes. Please tap Create Account again.' });
    }
    return next(err);
  }
});

// POST /api/auth/login
router.post('/login', requireDatabase, authLimiter, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['identifier', 'phone'],
        routeName: 'auth/login'
      })
    ) {
      return;
    }

    const identifier = cleanString(req.body.identifier, 120);
    const phone = cleanString(req.body.phone, 25);
    const password = typeof req.body.password === 'string' ? req.body.password : '';
    const deviceName = cleanString(req.body.deviceName, 80, 'Android Device');
    const deviceKey = cleanString(req.body.deviceKey, 80) || getDeviceKey(req) || deviceName;
    const clientIp = getClientIp(req);

    if (!password) {
      return res.status(400).json({ error: 'Please enter your password.' });
    }

    let query = null;
    if (phone) {
      const candidates = buildPhoneCandidates(phone);
      if (candidates.length === 0) {
        return res.status(400).json({ error: 'Please enter a valid phone number.' });
      }
      query = { phone: { $in: candidates } };
    } else if (identifier) {
      const lower = identifier.toLowerCase();
      const looksLikePhone =
        (identifier.startsWith('+') && identifier.replace(/\D/g, '').length >= 7) ||
        (!identifier.includes('@') && !/[a-zA-Z]/.test(identifier) && identifier.replace(/\D/g, '').length >= 7);
      if (looksLikePhone) {
        const candidates = buildPhoneCandidates(identifier);
        query = candidates.length > 0
          ? { $or: [{ phone: { $in: candidates } }, { username: lower.replace(/^@/, '') }] }
          : { username: lower.replace(/^@/, '') };
      } else if (lower.includes('@') && !lower.startsWith('@')) {
        query = { email: lower };
      } else {
        query = { username: lower.replace(/^@/, '') };
      }
    } else {
      return res.status(400).json({ error: 'Please enter your email, @username, or phone number.' });
    }

    let user = await User.findOne(query).select('+passwordHash');

    // If user entered a local phone number without country code (e.g. 08012345678),
    // match only when there is a single unambiguous active user ending with those local digits.
    const rawLoginPhoneInput = phone || identifier;
    const isUnprefixedPhoneAttempt =
      !user &&
      rawLoginPhoneInput &&
      !rawLoginPhoneInput.startsWith('+') &&
      !rawLoginPhoneInput.includes('@') &&
      !/[a-zA-Z]/.test(rawLoginPhoneInput);
    if (isUnprefixedPhoneAttempt) {
      const strippedLocal = rawLoginPhoneInput.replace(/\D/g, '').replace(/^0+/, '');
      if (/^\d{7,11}$/.test(strippedLocal)) {
        const suffixMatches = await User.find({
          phone: { $regex: new RegExp(`^\\+\\d{1,4}${strippedLocal}$`) },
          accountStatus: { $ne: 'deleted' }
        })
          .select('+passwordHash')
          .limit(2);
        if (suffixMatches.length === 1) {
          user = suffixMatches[0];
        }
      }
    }

    if (!user || user.accountStatus === 'deleted') {
      await logSecurityEvent({
        userId: 'anonymous',
        action: 'LOGIN_UNKNOWN_USER',
        severity: 'info',
        req,
        details: { identifierPreview: (identifier || phone).slice(0, 32) }
      });
      return res.status(401).json({ error: 'Invalid credentials. Please check your details and try again.' });
    }

    if (user.loginLockedUntil && user.loginLockedUntil.getTime() > Date.now()) {
      await logSecurityEvent({
        userId: user.userId,
        action: 'LOGIN_LOCKED_ATTEMPT',
        severity: 'warn',
        req,
        details: { lockedUntil: user.loginLockedUntil.toISOString() }
      });
      return res.status(429).json({ error: 'Too many attempts, try again later' });
    }

    if (!user.passwordHash) {
      await logSecurityEvent({
        userId: user.userId,
        action: 'LOGIN_NO_PASSWORD_METHOD',
        severity: 'info',
        req
      });
      return res.status(400).json({
        error: 'This account uses Google or Phone OTP sign-in (no password set). Continue with Google/Phone or use Forgot Password to create a password.'
      });
    }

    const valid = await bcrypt.compare(password, user.passwordHash);
    if (!valid) {
      const expiredLockWindow = user.loginLockedUntil && user.loginLockedUntil.getTime() <= Date.now();
      const currentFails = expiredLockWindow ? 0 : Number(user.failedLoginAttempts || 0);
      const nextFails = currentFails + 1;

      if (nextFails >= MAX_FAILED_LOGINS) {
        user.failedLoginAttempts = nextFails;
        user.loginLockedUntil = new Date(Date.now() + LOCK_DURATION_MS);
        await user.save();
        await logSecurityEvent({
          userId: user.userId,
          action: 'ACCOUNT_LOCKED_15M',
          severity: 'critical',
          req,
          details: { failedAttempts: nextFails }
        });
        return res.status(429).json({ error: 'Too many attempts, try again later' });
      }

      user.failedLoginAttempts = nextFails;
      user.loginLockedUntil = null;
      await user.save();

      await logSecurityEvent({
        userId: user.userId,
        action: 'LOGIN_FAILED_PASSWORD',
        severity: 'warn',
        req,
        details: { failedAttempts: nextFails }
      });
      return res.status(401).json({ error: 'Incorrect password. Please try again.' });
    }

    // Successful password check: reset lockout counters
    user.failedLoginAttempts = 0;
    user.loginLockedUntil = null;
    user.lastIp = clientIp;
    user.lastDeviceKey = deviceKey;
    if (user.accountStatus === 'deactivated') {
      user.accountStatus = 'active';
    }
    const optionalFirebaseUid = !user.firebaseUid
      ? await resolveOptionalFirebaseUid(req.body.firebaseIdToken, user.email || '')
      : '';
    if (optionalFirebaseUid) {
      user.firebaseUid = optionalFirebaseUid;
    }
    await user.save();

    if (user.twoFactorEnabled && user.email) {
      const code = String(crypto.randomInt(100000, 1000000));
      const codeHash = await bcrypt.hash(`${user.email}:2fa:${code}`, 10);
      const expiresAt = new Date(Date.now() + 10 * 60 * 1000);
      const delivery = await sendEmailOtp(user.email, code, '2fa_login', user.language || 'en');
      if (!delivery.sent) {
        return res.status(503).json({
          error: delivery.reason || '2FA verification email service is temporarily unavailable.'
        });
      }

      await VerificationCode.findOneAndUpdate(
        { target: user.email, purpose: '2fa_login' },
        { $set: { codeHash, attemptsLeft: 5, expiresAt, lastSentAt: new Date() } },
        { upsert: true, new: true }
      );

      const challengeToken = signChallengeToken(
        {
          sub: user.userId,
          email: user.email,
          deviceName,
          deviceKey,
          purpose: '2fa_login'
        },
        '5m'
      );

      return res.json({
        requiresTwoFactor: true,
        challengeToken,
        twoFactorEmailMasked: maskEmail(user.email),
        userId: user.userId
      });
    }

    await recordLoginSession({
      userId: user.userId,
      deviceKey,
      deviceName,
      city: user.city || 'Global',
      countryName: user.countryName || 'Global'
    });

    const token = signAuthToken(user.userId, user.tokenVersion || 0);
    const firebaseCustomToken = await mintOptionalFirebaseCustomToken(user.firebaseUid);
    return res.json({ token, firebaseCustomToken, user: toPrivateUser(user.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/auth/login/verify-2fa
router.post('/login/verify-2fa', requireDatabase, authLimiter, async (req, res, next) => {
  try {
    const challengeToken = typeof req.body.challengeToken === 'string' ? req.body.challengeToken.trim() : '';
    const code = cleanString(req.body.code, 10);
    const deviceName = cleanString(req.body.deviceName, 80, 'Android Device');
    const deviceKey = cleanString(req.body.deviceKey, 80) || getDeviceKey(req) || deviceName;

    if (!challengeToken || !/^\d{6}$/.test(code)) {
      return res.status(400).json({ error: 'Valid 2FA challenge token and 6-digit code are required.' });
    }

    let decoded;
    try {
      decoded = verifyChallengeToken(challengeToken, '2fa_login');
    } catch (_) {
      return res.status(401).json({ error: '2FA session expired. Please sign in again.' });
    }

    const user = await User.findOne({ userId: decoded.sub });
    if (!user || user.accountStatus === 'deleted' || !user.email) {
      return res.status(401).json({ error: 'Account not available.' });
    }

    const challenge = await VerificationCode.findOne({ target: user.email, purpose: '2fa_login' });
    if (!challenge || challenge.expiresAt.getTime() < Date.now() || challenge.attemptsLeft <= 0) {
      if (challenge) await challenge.deleteOne();
      return res.status(400).json({ error: '2FA code expired or invalid. Please sign in again.' });
    }

    const matches = await bcrypt.compare(`${user.email}:2fa:${code}`, challenge.codeHash);
    if (!matches) {
      challenge.attemptsLeft -= 1;
      if (challenge.attemptsLeft <= 0) {
        await challenge.deleteOne();
      } else {
        await challenge.save();
      }
      await logSecurityEvent({
        userId: user.userId,
        action: 'TWO_FACTOR_FAILED',
        severity: 'warn',
        req
      });
      return res.status(401).json({ error: 'Incorrect 2FA verification code.' });
    }

    await challenge.deleteOne();

    const effectiveDeviceKey = decoded.deviceKey || deviceKey;
    const effectiveDeviceName = decoded.deviceName || deviceName;

    await recordLoginSession({
      userId: user.userId,
      deviceKey: effectiveDeviceKey,
      deviceName: effectiveDeviceName,
      city: user.city || 'Global',
      countryName: user.countryName || 'Global'
    });

    const token = signAuthToken(user.userId, user.tokenVersion || 0);
    const firebaseCustomToken = await mintOptionalFirebaseCustomToken(user.firebaseUid);
    return res.json({ token, firebaseCustomToken, user: toPrivateUser(user.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/auth/logout
router.post('/logout', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const allDevices = cleanBoolean(req.body?.allDevices, false);
    const deviceKey = cleanString(req.body?.deviceKey, 80) || req.clientDeviceKey;

    await revokeJwtToken(req.authTokenPayload);

    if (allDevices) {
      await Promise.all([
        User.updateOne({ userId: req.userId }, { $inc: { tokenVersion: 1 }, $set: { fcmToken: '' } }),
        LoginSession.updateMany({ userId: req.userId }, { $set: { activeFlag: false } })
      ]);
    } else {
      await Promise.all([
        User.updateOne({ userId: req.userId }, { $set: { fcmToken: '' } }),
        deviceKey
          ? LoginSession.updateMany({ userId: req.userId, deviceKey }, { $set: { activeFlag: false } })
          : Promise.resolve()
      ]);
    }

    await logSecurityEvent({
      userId: req.userId,
      action: 'USER_LOGOUT',
      severity: 'info',
      req,
      details: { allDevices }
    });

    return res.json({ ok: true });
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
  const userWithPwd = await User.findOne({ userId: req.userId }).select('+passwordHash').lean();
  if (!password || !userWithPwd || !userWithPwd.passwordHash) {
    return res.status(400).json({ valid: false, error: 'Password is required.' });
  }
  const ok = await bcrypt.compare(password, userWithPwd.passwordHash);
  if (!ok) {
    await logSecurityEvent({
      userId: req.userId,
      action: 'VERIFY_PASSWORD_FAILED',
      severity: 'warn',
      req
    });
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
      return res.status(400).json({
        error: 'Password must be at least 8 characters with 1 capital letter and 1 number.'
      });
    }

    const userWithPwd = await User.findOne({ userId: req.userId }).select('+passwordHash').lean();
    if (userWithPwd && userWithPwd.passwordHash) {
      const ok = await bcrypt.compare(currentPassword, userWithPwd.passwordHash);
      if (!ok) {
        return res.status(400).json({ error: 'Current password is incorrect.' });
      }
    }

    const nextHash = await bcrypt.hash(newPassword, 12);
    const updatedUser = await User.findOneAndUpdate(
      { userId: req.userId },
      {
        $set: {
          passwordHash: nextHash,
          passwordUpdatedAt: new Date(),
          failedLoginAttempts: 0,
          loginLockedUntil: null
        },
        $inc: { tokenVersion: 1 }
      },
      { new: true }
    ).lean();

    await revokeJwtToken(req.authTokenPayload);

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

    await logSecurityEvent({
      userId: req.userId,
      action: 'PASSWORD_UPDATED',
      severity: 'info',
      req
    });

    const freshToken = signAuthToken(req.userId, Number(updatedUser?.tokenVersion || 1));
    return res.json({ ok: true, token: freshToken });
  } catch (err) {
    return next(err);
  }
});

// POST /api/auth/google
router.post('/google', requireDatabase, authLimiter, async (req, res, next) => {
  try {
    const verification = await verifyGoogleIdToken(req.body.idToken);
    if (!verification.ok) {
      await logSecurityEvent({
        userId: 'anonymous',
        action: 'GOOGLE_AUTH_FAILED',
        severity: 'warn',
        req,
        details: { reason: verification.error }
      });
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
    const deviceKey = cleanString(req.body.deviceKey, 80) || getDeviceKey(req) || deviceName;
    const clientIp = getClientIp(req);

    let user = await User.findOne({
      $or: [{ googleId: verification.googleId }, { email: verification.email }]
    });

    if (user && user.accountStatus === 'deleted') {
      return res.status(401).json({ error: 'This account has been deleted.' });
    }

    const optionalFirebaseUid = !user?.firebaseUid
      ? await resolveOptionalFirebaseUid(req.body.firebaseIdToken, verification.email)
      : '';

    let isNewUser = false;
    if (!user) {
      isNewUser = true;
      let userId = `u_${crypto.randomBytes(12).toString('hex')}`;
      const usernameSeed = verification.email.split('@')[0] || verification.displayName;
      const username = await generateUniqueUsername(usernameSeed);

      user = await createUserWithIndexHeal(
        (regenerateUserId) => {
          if (regenerateUserId) {
            userId = `u_${crypto.randomBytes(12).toString('hex')}`;
          }
          return {
            firebaseUid: optionalFirebaseUid || undefined,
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
            registrationIp: clientIp,
            lastIp: clientIp,
            lastDeviceKey: deviceKey,
            tokenVersion: 0,
            accountStatus: 'active'
          };
        },
        { username, email: verification.email }
      );

      const locationSummary = [city, state, countryName].filter(Boolean).join(', ');
      await recordPostSignupSideEffects({
        userId: user.userId,
        deviceKey,
        deviceName,
        city,
        countryName,
        countryFlag,
        notifBody: `Your Google account is connected in ${locationSummary}. +100 WeCoins added!`,
        includeSession: false
      });
    } else {
      let changed = false;
      if (!user.firebaseUid && optionalFirebaseUid) {
        user.firebaseUid = optionalFirebaseUid;
        changed = true;
      }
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
      user.failedLoginAttempts = 0;
      user.loginLockedUntil = null;
      user.lastIp = clientIp;
      user.lastDeviceKey = deviceKey;
      changed = true;
      if (changed) await user.save();
    }

    await recordLoginSession({
      userId: user.userId,
      deviceKey,
      deviceName,
      city: user.city || city,
      countryName: user.countryName || countryName
    });

    const token = signAuthToken(user.userId, user.tokenVersion || 0);
    const firebaseCustomToken = await mintOptionalFirebaseCustomToken(user.firebaseUid);
    return res.status(isNewUser ? 201 : 200).json({
      token,
      firebaseCustomToken,
      user: toPrivateUser(user.toObject()),
      isNewUser
    });
  } catch (err) {
    if (err && err.code === 11000) {
      const info = classifyDuplicateKeyError(err);
      if (info.kind === 'conflict' && info.message) {
        return res.status(409).json({ error: info.message });
      }
      return res.status(503).json({ error: 'Google sign-in is updating database indexes. Please try again.' });
    }
    return next(err);
  }
});

// POST /api/auth/send-phone-otp
router.post('/send-phone-otp', authLimiter, (_req, res) => {
  return res.status(410).json({
    error: 'Phone SMS OTP is handled directly via Firebase Authentication.'
  });
});

// POST /api/auth/verify-phone-otp
router.post('/verify-phone-otp', requireDatabase, authLimiter, async (req, res, next) => {
  try {
    const firebaseVerification = await verifyFirebasePhoneIdToken(req.body.firebaseIdToken);
    if (!firebaseVerification.ok) {
      await logSecurityEvent({
        userId: 'anonymous',
        action: 'PHONE_FIREBASE_AUTH_FAILED',
        severity: 'warn',
        req,
        details: { reason: firebaseVerification.error }
      });
      return res.status(401).json({ error: firebaseVerification.error });
    }

    const requestedPhone = normalizePhone(req.body.phone);
    if (requestedPhone && requestedPhone !== firebaseVerification.phone) {
      return res.status(400).json({ error: 'Verified phone number does not match request.' });
    }
    const phone = firebaseVerification.phone;

    const countryCode = cleanString(req.body.countryCode, 5, 'US').toUpperCase();
    const countryName = cleanString(req.body.countryName, 60, 'United States');
    const countryFlag = cleanString(req.body.countryFlag, 12, '🇺🇸');
    const state = cleanString(req.body.state, 60);
    const city = cleanString(req.body.city, 60, 'New York');
    const currencyCode = cleanString(req.body.currencyCode, 6, 'USD').toUpperCase();
    const language = cleanString(req.body.language, 10, 'en');
    const displayNameInput = cleanString(req.body.displayName, 50);
    const deviceName = cleanString(req.body.deviceName, 80, 'Android Device');
    const deviceKey = cleanString(req.body.deviceKey, 80) || getDeviceKey(req) || deviceName;
    const clientIp = getClientIp(req);

    const digitsOnly = phone.replace(/\D/g, '');
    let authenticatedUserId = '';
    const authHeader = req.headers.authorization || '';
    if (authHeader.startsWith('Bearer ')) {
      try {
        const decoded = verifyAuthTokenFull(authHeader.slice(7).trim());
        const uidCandidate = decoded && decoded.sub ? decoded.sub : '';
        const isRevoked = decoded?.jti ? await RevokedToken.exists({ jti: decoded.jti }) : false;
        if (uidCandidate && !isRevoked) {
          const existingAuthUser = await User.findOne({ userId: uidCandidate }).select('tokenVersion accountStatus').lean();
          if (
            existingAuthUser &&
            existingAuthUser.accountStatus !== 'deleted' &&
            Number(decoded.tv || 0) === Number(existingAuthUser.tokenVersion || 0)
          ) {
            authenticatedUserId = uidCandidate;
          }
        }
      } catch (_) {
        authenticatedUserId = '';
      }
    }

    let user = null;
    if (authenticatedUserId) {
      const phoneConflict = await User.findOne({
        userId: { $ne: authenticatedUserId },
        phone: { $in: [phone, digitsOnly] },
        accountStatus: { $ne: 'deleted' }
      }).select('userId').lean();
      if (phoneConflict) {
        return res.status(409).json({ error: 'This phone number is already linked to another WeApp account.' });
      }
      user = await User.findOne({ userId: authenticatedUserId });
    } else {
      user = await User.findOne({ phone: { $in: [phone, digitsOnly] } });
    }

    if (user && user.accountStatus === 'deleted') {
      return res.status(401).json({ error: 'This account has been deleted.' });
    }

    let isNewUser = false;
    if (!user) {
      isNewUser = true;
      let userId = `u_${crypto.randomBytes(12).toString('hex')}`;
      const username = await generateUniqueUsername(`user_${digitsOnly.slice(-6)}`);
      const resolvedName = displayNameInput || `WeApp ${digitsOnly.slice(-4)}`;

      user = await createUserWithIndexHeal(
        (regenerateUserId) => {
          if (regenerateUserId) {
            userId = `u_${crypto.randomBytes(12).toString('hex')}`;
          }
          return {
            firebaseUid: firebaseVerification.uid || undefined,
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
            registrationIp: clientIp,
            lastIp: clientIp,
            lastDeviceKey: deviceKey,
            tokenVersion: 0,
            accountStatus: 'active'
          };
        },
        { username, phone }
      );

      const locationSummary = [city, state, countryName].filter(Boolean).join(', ');
      await recordPostSignupSideEffects({
        userId: user.userId,
        deviceKey,
        deviceName,
        city,
        countryName,
        countryFlag,
        notifBody: `Your phone account is verified in ${locationSummary}. +100 WeCoins added!`,
        includeSession: false
      });
    } else {
      if (!user.firebaseUid && firebaseVerification.uid) {
        const owner = await User.exists({ userId: { $ne: user.userId }, firebaseUid: firebaseVerification.uid });
        if (!owner) {
          user.firebaseUid = firebaseVerification.uid;
        }
      }
      user.phone = phone;
      user.phoneVerified = true;
      user.failedLoginAttempts = 0;
      user.loginLockedUntil = null;
      if (user.accountStatus === 'deactivated') {
        user.accountStatus = 'active';
      }
      user.lastIp = clientIp;
      user.lastDeviceKey = deviceKey;
      await user.save();
    }

    await recordLoginSession({
      userId: user.userId,
      deviceKey,
      deviceName,
      city: user.city || city,
      countryName: user.countryName || countryName
    });

    const token = signAuthToken(user.userId, user.tokenVersion || 0);
    const firebaseCustomToken = await mintOptionalFirebaseCustomToken(user.firebaseUid);
    return res.status(isNewUser ? 201 : 200).json({
      token,
      firebaseCustomToken,
      user: toPrivateUser(user.toObject()),
      isNewUser
    });
  } catch (err) {
    if (err && err.code === 11000) {
      const info = classifyDuplicateKeyError(err);
      if (info.kind === 'conflict' && info.message) {
        return res.status(409).json({ error: info.message });
      }
      return res.status(503).json({ error: 'Phone verification is updating database indexes. Please try again.' });
    }
    return next(err);
  }
});

// POST /api/auth/send-email-otp
router.post('/send-email-otp', requireDatabase, authLimiter, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['email', 'purpose'], routeName: 'auth/send-email-otp' })) {
      return;
    }

    let email = cleanString(req.body.email, 120).toLowerCase();
    let purpose = 'verify_email';
    if (req.body.purpose === 'reset_password') {
      purpose = 'reset_password';
    } else if (req.body.purpose === '2fa_login') {
      purpose = '2fa_login';
      const challengeToken = typeof req.body.challengeToken === 'string' ? req.body.challengeToken.trim() : '';
      try {
        const decoded = verifyChallengeToken(challengeToken, '2fa_login');
        email = String(decoded.email || '').toLowerCase();
      } catch (_) {
        return res.status(401).json({ error: 'Valid 2FA challenge session is required to resend code.' });
      }
    }
    const language = cleanString(req.body.language, 10, 'en');

    if (!EMAIL_REGEX.test(email)) {
      return res.status(400).json({ error: 'Please enter a valid email address.' });
    }

    const existing = await VerificationCode.findOne({ target: email, purpose });
    if (existing && existing.lastSentAt) {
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
    const secretPayload = purpose === '2fa_login' ? `${email}:2fa:${code}` : `${email}:${code}`;
    const codeHash = await bcrypt.hash(secretPayload, 10);
    const expiresAt = new Date(Date.now() + 10 * 60 * 1000);

    const delivery = await sendEmailOtp(email, code, purpose, language);
    if (!delivery.sent) {
      console.error(`[OTP_EMAIL_FAILED] target=${maskEmail(email)} purpose=${purpose} reason=${delivery.reason}`);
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
        const decoded = verifyAuthTokenFull(header.slice(7).trim());
        const verifiedUid = decoded && decoded.sub ? decoded.sub : '';
        const revoked = decoded?.jti ? await RevokedToken.exists({ jti: decoded.jti }) : false;
        if (verifiedUid && !revoked) {
          const authUser = await User.findOne({ userId: verifiedUid }).select('tokenVersion').lean();
          if (authUser && Number(decoded.tv || 0) === Number(authUser.tokenVersion || 0)) {
            const emailTaken = await User.exists({ userId: { $ne: verifiedUid }, email });
            if (!emailTaken) {
              await User.updateOne(
                { userId: verifiedUid },
                { $set: { email, emailVerified: true, emailVerifiedAt: new Date() } }
              );
            }
          }
        }
      } catch (_) {
        // Ignore optional unauthenticated token update error
      }
    }

    const verificationProof = signChallengeToken({ email, purpose: 'email_verified_proof' }, '15m');
    return res.json({ verified: true, email, verificationProof });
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
      return res.status(400).json({
        error: 'Passwords must match and be at least 8 characters with 1 capital letter and 1 number.'
      });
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
      await logSecurityEvent({
        userId: 'anonymous',
        action: 'RESET_PASSWORD_WRONG_OTP',
        severity: 'warn',
        req,
        details: { targetEmail: maskEmail(email) }
      });
      return res.status(400).json({ error: 'Incorrect reset code.' });
    }

    await challenge.deleteOne();
    const passwordHash = await bcrypt.hash(newPassword, 12);
    await User.updateOne(
      { email },
      {
        $set: {
          passwordHash,
          passwordUpdatedAt: new Date(),
          failedLoginAttempts: 0,
          loginLockedUntil: null
        },
        $inc: { tokenVersion: 1 }
      }
    );

    await logSecurityEvent({
      userId: 'anonymous',
      action: 'PASSWORD_RESET_SUCCESS',
      severity: 'info',
      req,
      details: { targetEmail: maskEmail(email) }
    });

    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

// POST /api/auth/sync-user
router.post('/sync-user', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['name', 'username', 'country', 'city', 'language', 'currency'],
        routeName: 'auth/sync-user'
      })
    ) {
      return;
    }

    const uid = req.user.uid;
    const tokenEmail = (req.user.email || '').toLowerCase();
    const tokenName = cleanString(req.user.name, 50);
    const tokenPicture = sanitizeHttpsMediaUrl(req.user.picture, { allowDataImage: false, maxLen: 1500 });

    const bodyName = cleanString(req.body.name || req.body.displayName, 50);
    const requestedUsername = cleanString(req.body.username, 30).toLowerCase().replace(/^@/, '');
    const bodyPhoto = sanitizeHttpsMediaUrl(req.body.photoURL || req.body.photoUrl, { allowDataImage: false, maxLen: 1500 });
    const country = cleanString(req.body.country || req.body.countryName, 60, 'United States');
    const countryCode = cleanString(req.body.countryCode, 5, 'US').toUpperCase();
    const countryFlag = cleanString(req.body.countryFlag, 12, '🇺🇸');
    const city = cleanString(req.body.city, 60, 'New York');
    const language = cleanString(req.body.language, 10, 'en');
    const currency = cleanString(req.body.currency || req.body.currencyCode, 6, 'USD').toUpperCase();
    const fcmToken = cleanString(req.body.fcmToken, 512);
    const clientIp = getClientIp(req);

    const lookupOr = [{ firebaseUid: uid }, { userId: uid }];
    if (tokenEmail) lookupOr.push({ email: tokenEmail });

    let user = await User.findOne({ $or: lookupOr });
    if (user && user.accountStatus === 'deleted') {
      return res.status(401).json({ error: 'This account has been deleted.' });
    }

    let isNewUser = false;
    const firebaseEmailVerified = Boolean(req.firebaseUser?.emailVerified);
    if (!user) {
      isNewUser = true;
      const resolvedName = bodyName || tokenName || (tokenEmail ? tokenEmail.split('@')[0] : 'WeApp User');
      const usernameSeed =
        USERNAME_REGEX.test(requestedUsername) && !(await User.exists({ username: requestedUsername }))
          ? requestedUsername
          : await generateUniqueUsername(requestedUsername || (tokenEmail ? tokenEmail.split('@')[0] : resolvedName));
      const resolvedPhoto = bodyPhoto || tokenPicture || '';

      user = await createUserWithIndexHeal(
        () => ({
          firebaseUid: uid,
          userId: uid,
          username: usernameSeed,
          name: resolvedName,
          displayName: resolvedName,
          email: tokenEmail || undefined,
          emailVerified: firebaseEmailVerified,
          emailVerifiedAt: firebaseEmailVerified ? new Date() : null,
          photoURL: resolvedPhoto,
          photoUrl: resolvedPhoto,
          country,
          countryCode,
          countryName: country,
          countryFlag,
          city,
          language,
          currency,
          currencyCode: currency,
          coins: 100,
          rankPoints: 10,
          isPRO: false,
          plan: 'FREE',
          fcmToken,
          privacy: {
            whoCanSeePosts: 'Everyone',
            whoCanMessage: 'Everyone'
          },
          registrationIp: clientIp,
          lastIp: clientIp,
          accountStatus: 'active'
        }),
        { username: usernameSeed, email: tokenEmail }
      );
    } else {
      let changed = false;
      if (!user.firebaseUid) {
        const existingOwner = await User.exists({ userId: { $ne: user.userId }, firebaseUid: uid });
        if (!existingOwner) {
          user.firebaseUid = uid;
          changed = true;
        }
      }
      if (!user.emailVerified && firebaseEmailVerified) {
        user.emailVerified = true;
        user.emailVerifiedAt = new Date();
        changed = true;
      }
      if (fcmToken && fcmToken !== user.fcmToken) {
        user.fcmToken = fcmToken;
        changed = true;
      }
      if (!user.name && (bodyName || tokenName)) {
        user.name = bodyName || tokenName;
        changed = true;
      }
      if (!user.photoURL && (bodyPhoto || tokenPicture)) {
        user.photoURL = bodyPhoto || tokenPicture;
        user.photoUrl = user.photoURL;
        changed = true;
      }
      if (user.accountStatus === 'deactivated') {
        user.accountStatus = 'active';
        changed = true;
      }
      if (clientIp && clientIp !== user.lastIp) {
        user.lastIp = clientIp;
        changed = true;
      }
      if (changed) {
        await user.save();
      }
    }

    const token = signAuthToken(user.userId, user.tokenVersion || 0);
    return res.status(isNewUser ? 201 : 200).json({
      token,
      user: toPrivateUser(user.toObject()),
      isNewUser
    });
  } catch (err) {
    if (err && err.code === 11000) {
      const info = classifyDuplicateKeyError(err);
      if (info.kind === 'conflict' && info.message) {
        return res.status(409).json({ error: info.message });
      }
      return res.status(409).json({ error: 'Account conflict while syncing user profile.' });
    }
    return next(err);
  }
});

router.isValidStrongPassword = isValidStrongPassword;
router.classifyDuplicateKeyError = classifyDuplicateKeyError;
module.exports = router;
