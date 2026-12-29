const crypto = require('crypto');
const jwt = require('jsonwebtoken');
const { User, RevokedToken, RefreshToken } = require('../models');
const { verifyFirebaseIdTokenStrict } = require('../config/firebase');
const { getClientIp, getDeviceKey, logSecurityEvent } = require('../utils/securityAudit');

const ACCESS_PAIR_TTL = '7d';
const ACCESS_PAIR_SECONDS = 7 * 24 * 3600;
const REFRESH_TOKEN_TTL = '90d';
const REFRESH_TOKEN_SECONDS = 90 * 24 * 3600;
const REFRESH_TOKEN_MS = REFRESH_TOKEN_SECONDS * 1000;

let resolvedSecret = (process.env.JWT_SECRET || '').trim();
if (!resolvedSecret) {
  console.warn('[AUTH] JWT_SECRET not set in env; using ephemeral per-process runtime secret.');
  resolvedSecret = crypto.randomBytes(48).toString('hex');
}

function hashToken(rawToken) {
  return crypto.createHash('sha256').update(String(rawToken || '')).digest('hex');
}

function signAuthToken(userId, tokenVersion = 0, expiresIn = '30d') {
  const jti = crypto.randomUUID();
  return jwt.sign(
    { sub: userId, jti, tv: Number(tokenVersion || 0), purpose: 'access' },
    resolvedSecret,
    { algorithm: 'HS256', expiresIn }
  );
}

function signRefreshToken(userId, tokenVersion = 0, jti = crypto.randomUUID()) {
  return {
    jti,
    token: jwt.sign(
      { sub: userId, jti, tv: Number(tokenVersion || 0), purpose: 'refresh' },
      resolvedSecret,
      { algorithm: 'HS256', expiresIn: REFRESH_TOKEN_TTL }
    ),
    expiresAt: new Date(Date.now() + REFRESH_TOKEN_MS)
  };
}

async function issueTokenPair(userId, tokenVersion = 0, deviceKey = '') {
  const accessToken = signAuthToken(userId, tokenVersion, ACCESS_PAIR_TTL);
  const refresh = signRefreshToken(userId, tokenVersion);
  await RefreshToken.create({
    tokenHash: hashToken(refresh.token),
    jti: refresh.jti,
    userId,
    tokenVersion: Number(tokenVersion || 0),
    deviceKey: String(deviceKey || '').slice(0, 80),
    expiresAt: refresh.expiresAt
  });
  return {
    token: accessToken,
    accessToken,
    refreshToken: refresh.token,
    refreshJti: refresh.jti,
    expiresIn: ACCESS_PAIR_SECONDS,
    refreshExpiresIn: REFRESH_TOKEN_SECONDS
  };
}

function signChallengeToken(payload, expiresIn = '5m') {
  return jwt.sign(
    { ...payload, jti: crypto.randomUUID() },
    resolvedSecret,
    { algorithm: 'HS256', expiresIn }
  );
}

function verifyChallengeToken(token, expectedPurpose) {
  const decoded = jwt.verify(token, resolvedSecret, { algorithms: ['HS256'] });
  if (expectedPurpose && decoded.purpose !== expectedPurpose) {
    throw new Error('Invalid challenge token purpose.');
  }
  return decoded;
}

function verifyAuthTokenFull(token) {
  const decoded = jwt.verify(token, resolvedSecret, { algorithms: ['HS256'] });
  if (decoded.purpose && decoded.purpose !== 'access') {
    throw new Error('Invalid token purpose.');
  }
  return decoded;
}

function verifyRefreshTokenFull(token) {
  const decoded = jwt.verify(token, resolvedSecret, { algorithms: ['HS256'] });
  if (decoded.purpose !== 'refresh' || !decoded.sub || !decoded.jti) {
    throw new Error('Invalid refresh token purpose.');
  }
  return decoded;
}

async function revokeJwtToken(decoded) {
  if (!decoded || !decoded.jti || !decoded.sub) return;
  const expiresAt = decoded.exp ? new Date(decoded.exp * 1000) : new Date(Date.now() + 30 * 24 * 3600 * 1000);
  await RevokedToken.findOneAndUpdate(
    { jti: decoded.jti },
    { $setOnInsert: { jti: decoded.jti, userId: decoded.sub, expiresAt } },
    { upsert: true }
  );
}

async function revokeRefreshToken(rawToken) {
  const clean = typeof rawToken === 'string' ? rawToken.trim() : '';
  if (!clean) return;
  await RefreshToken.updateOne(
    { tokenHash: hashToken(clean), revokedAt: null },
    { $set: { revokedAt: new Date() } }
  );
}

async function revokeAllUserRefreshTokens(userId) {
  if (!userId) return;
  await RefreshToken.updateMany(
    { userId, revokedAt: null },
    { $set: { revokedAt: new Date() } }
  );
}

function extractBearerToken(req) {
  const header = (req && req.headers && req.headers.authorization) || '';
  if (!header.startsWith('Bearer ')) return '';
  return header.slice(7).trim();
}

function peekJwtAlgorithm(token) {
  try {
    const headerSegment = String(token || '').split('.')[0];
    if (!headerSegment) return '';
    const padded = headerSegment.replace(/-/g, '+').replace(/_/g, '/').padEnd(Math.ceil(headerSegment.length / 4) * 4, '=');
    const parsed = JSON.parse(Buffer.from(padded, 'base64').toString('utf8'));
    return String(parsed?.alg || '');
  } catch (_) {
    return '';
  }
}

/**
 * Shared authentication resolver for both Express HTTP routes and Socket.IO handshakes.
 */
async function authenticateTokenString(rawToken) {
  const token = typeof rawToken === 'string' ? rawToken.trim().replace(/^Bearer\s+/i, '') : '';
  if (!token) {
    return { ok: false, status: 401, error: 'Authentication required. Please sign in.' };
  }

  const alg = peekJwtAlgorithm(token);
  if (alg === 'RS256') {
    let decoded;
    try {
      decoded = await verifyFirebaseIdTokenStrict(token);
    } catch (_) {
      return { ok: false, status: 401, error: 'Invalid or expired Firebase ID token.' };
    }
    const fbUid = typeof decoded.uid === 'string' ? decoded.uid : String(decoded.sub || '');
    if (!fbUid) {
      return { ok: false, status: 401, error: 'Invalid Firebase ID token.' };
    }
    const user = await User.findOne({ $or: [{ firebaseUid: fbUid }, { userId: fbUid }] }).lean();
    if (!user || user.accountStatus === 'deleted') {
      return { ok: false, status: 401, error: 'User profile not synced. Please sign in again.' };
    }
    return {
      ok: true,
      user,
      userId: user.userId || fbUid,
      firebaseUser: {
        uid: fbUid,
        email: typeof decoded.email === 'string' ? decoded.email.toLowerCase() : '',
        emailVerified: Boolean(decoded.email_verified),
        name: typeof decoded.name === 'string' ? decoded.name : '',
        picture: typeof decoded.picture === 'string' ? decoded.picture : ''
      }
    };
  }

  let decoded;
  try {
    decoded = verifyAuthTokenFull(token);
  } catch (_) {
    return { ok: false, status: 401, error: 'Session expired or invalid. Please sign in again.' };
  }

  const uid = typeof decoded.sub === 'string' ? decoded.sub : '';
  if (!uid) {
    return { ok: false, status: 401, error: 'Invalid session token.' };
  }

  if (decoded.jti) {
    const revoked = await RevokedToken.exists({ jti: decoded.jti });
    if (revoked) {
      return { ok: false, status: 401, error: 'Session has been logged out. Please sign in again.' };
    }
  }

  const user = await User.findOne({ $or: [{ userId: uid }, { firebaseUid: uid }] }).lean();
  if (!user || user.accountStatus === 'deleted') {
    return { ok: false, status: 401, error: 'Account no longer active. Please sign in again.' };
  }

  if (Number(decoded.tv || 0) !== Number(user.tokenVersion || 0)) {
    return { ok: false, status: 401, error: 'Session invalidated. Please sign in again.' };
  }

  return {
    ok: true,
    user,
    userId: user.userId || uid,
    authTokenPayload: decoded
  };
}

async function verifyFirebaseToken(req, res, next) {
  try {
    const token = extractBearerToken(req);
    if (!token) {
      return res.status(401).json({ error: 'Authorization Bearer Firebase ID token is required.' });
    }
    const decoded = await verifyFirebaseIdTokenStrict(token);
    const uid = typeof decoded.uid === 'string' ? decoded.uid : typeof decoded.sub === 'string' ? decoded.sub : '';
    if (!uid) {
      return res.status(401).json({ error: 'Invalid Firebase ID token.' });
    }
    req.firebaseUser = {
      uid,
      email: typeof decoded.email === 'string' ? decoded.email.toLowerCase() : '',
      emailVerified: Boolean(decoded.email_verified),
      name: typeof decoded.name === 'string' ? decoded.name : '',
      picture: typeof decoded.picture === 'string' ? decoded.picture : ''
    };
    req.user = { ...req.firebaseUser };
    req.userId = uid;
    req.clientIp = getClientIp(req);
    req.clientDeviceKey = getDeviceKey(req);
    return next();
  } catch (_) {
    return res.status(401).json({ error: 'Invalid or expired Firebase token. Please sign in again.' });
  }
}

async function requireAuth(req, res, next) {
  try {
    const result = await authenticateTokenString(extractBearerToken(req));
    if (!result.ok) {
      return res.status(result.status || 401).json({ error: result.error });
    }
    req.user = result.user;
    req.userId = result.userId;
    req.firebaseUser = result.firebaseUser;
    req.authTokenPayload = result.authTokenPayload;
    req.clientIp = getClientIp(req);
    req.clientDeviceKey = getDeviceKey(req);
    return next();
  } catch (err) {
    return next(err);
  }
}

async function requireEmailVerified(req, res, next) {
  if (!req.user || (!req.user.emailVerified && !req.user.phoneVerified)) {
    await logSecurityEvent({
      userId: req.userId || 'anonymous',
      action: 'UNVERIFIED_ACCOUNT_ACTION_BLOCKED',
      severity: 'info',
      req,
      details: { path: req.originalUrl }
    });
    return res.status(403).json({
      error: 'Please verify your email address or phone number before posting or withdrawing.',
      code: 'EMAIL_VERIFICATION_REQUIRED'
    });
  }
  return next();
}

module.exports = {
  hashToken,
  signAuthToken,
  signRefreshToken,
  issueTokenPair,
  signChallengeToken,
  verifyChallengeToken,
  verifyAuthTokenFull,
  verifyRefreshTokenFull,
  revokeJwtToken,
  revokeRefreshToken,
  revokeAllUserRefreshTokens,
  authenticateTokenString,
  verifyFirebaseToken,
  requireAuth,
  requireEmailVerified,
  REFRESH_TOKEN_SECONDS
};
