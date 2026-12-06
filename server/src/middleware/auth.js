const crypto = require('crypto');
const jwt = require('jsonwebtoken');
const { User, RevokedToken } = require('../models');
const { getClientIp, getDeviceKey, logSecurityEvent } = require('../utils/securityAudit');

// Resolve JWT secret from environment or generate an ephemeral per-process secret when unset
let resolvedSecret = (process.env.JWT_SECRET || '').trim();
if (!resolvedSecret) {
  if (process.env.NODE_ENV === 'production') {
    console.warn('[AUTH] WARNING: JWT_SECRET is not set in production! Using temporary runtime secret.');
  } else {
    console.warn('[AUTH] JWT_SECRET not set; generated temporary runtime secret for this process.');
  }
  resolvedSecret = crypto.randomBytes(48).toString('hex');
}

function signAuthToken(userId, tokenVersion = 0) {
  const jti = crypto.randomUUID();
  return jwt.sign(
    { sub: userId, jti, tv: Number(tokenVersion || 0), purpose: 'access' },
    resolvedSecret,
    {
      algorithm: 'HS256',
      expiresIn: '30d'
    }
  );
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

function verifyAuthToken(token) {
  const decoded = jwt.verify(token, resolvedSecret, { algorithms: ['HS256'] });
  if (decoded.purpose && decoded.purpose !== 'access') {
    return '';
  }
  return typeof decoded.sub === 'string' ? decoded.sub : '';
}

function verifyAuthTokenFull(token) {
  const decoded = jwt.verify(token, resolvedSecret, { algorithms: ['HS256'] });
  if (decoded.purpose && decoded.purpose !== 'access') {
    throw new Error('Invalid token purpose.');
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

async function requireAuth(req, res, next) {
  try {
    const header = req.headers.authorization || '';
    if (!header.startsWith('Bearer ')) {
      return res.status(401).json({ error: 'Authentication required. Please sign in.' });
    }
    const token = header.slice(7).trim();
    if (!token) {
      return res.status(401).json({ error: 'Missing authentication token.' });
    }

    const decoded = verifyAuthTokenFull(token);
    const uid = typeof decoded.sub === 'string' ? decoded.sub : '';
    if (!uid) {
      return res.status(401).json({ error: 'Invalid session token.' });
    }

    if (decoded.jti) {
      const revoked = await RevokedToken.exists({ jti: decoded.jti });
      if (revoked) {
        return res.status(401).json({ error: 'Session has been logged out. Please sign in again.' });
      }
    }

    const user = await User.findOne({ userId: uid }).lean();
    if (!user || user.accountStatus === 'deleted') {
      return res.status(401).json({ error: 'Account no longer active. Please sign in again.' });
    }

    if (Number(decoded.tv || 0) !== Number(user.tokenVersion || 0)) {
      return res.status(401).json({ error: 'Session invalidated. Please sign in again.' });
    }

    req.user = user;
    req.userId = uid;
    req.authTokenPayload = decoded;
    req.clientIp = getClientIp(req);
    req.clientDeviceKey = getDeviceKey(req);
    return next();
  } catch (err) {
    if (err && (err.name === 'TokenExpiredError' || err.name === 'JsonWebTokenError' || err.message === 'Invalid token purpose.')) {
      return res.status(401).json({ error: 'Session expired or invalid. Please sign in again.' });
    }
    return next(err);
  }
}

async function requireEmailVerified(req, res, next) {
  if (!req.user || !req.user.emailVerified) {
    await logSecurityEvent({
      userId: req.userId || 'anonymous',
      action: 'UNVERIFIED_EMAIL_ACTION_BLOCKED',
      severity: 'info',
      req,
      details: { path: req.originalUrl }
    });
    return res.status(403).json({
      error: 'Please verify your email address before posting or withdrawing.',
      code: 'EMAIL_VERIFICATION_REQUIRED'
    });
  }
  return next();
}

module.exports = {
  signAuthToken,
  signChallengeToken,
  verifyChallengeToken,
  verifyAuthToken,
  verifyAuthTokenFull,
  revokeJwtToken,
  requireAuth,
  requireEmailVerified
};
