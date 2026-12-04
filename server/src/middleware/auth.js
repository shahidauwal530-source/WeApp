const crypto = require('crypto');
const jwt = require('jsonwebtoken');
const { User } = require('../models');

// Resolve JWT secret from environment or generate an ephemeral per-process secret in dev
let resolvedSecret = (process.env.JWT_SECRET || '').trim();
if (!resolvedSecret) {
  if (process.env.NODE_ENV === 'production') {
    console.warn('[AUTH] WARNING: JWT_SECRET is not set in production! Using temporary runtime secret.');
  } else {
    console.warn('[AUTH] JWT_SECRET not set; generated temporary runtime secret for this process.');
  }
  resolvedSecret = crypto.randomBytes(48).toString('hex');
}

function signAuthToken(userId) {
  return jwt.sign({ sub: userId }, resolvedSecret, {
    algorithm: 'HS256',
    expiresIn: '30d'
  });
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

    const decoded = jwt.verify(token, resolvedSecret, { algorithms: ['HS256'] });
    const uid = typeof decoded.sub === 'string' ? decoded.sub : '';
    if (!uid) {
      return res.status(401).json({ error: 'Invalid session token.' });
    }

    const user = await User.findOne({ userId: uid }).lean();
    if (!user || user.accountStatus === 'deleted') {
      return res.status(401).json({ error: 'Account no longer active. Please sign in again.' });
    }

    req.user = user;
    req.userId = uid;
    return next();
  } catch (err) {
    if (err && (err.name === 'TokenExpiredError' || err.name === 'JsonWebTokenError')) {
      return res.status(401).json({ error: 'Session expired or invalid. Please sign in again.' });
    }
    return next(err);
  }
}

function verifyAuthToken(token) {
  const decoded = jwt.verify(token, resolvedSecret, { algorithms: ['HS256'] });
  return typeof decoded.sub === 'string' ? decoded.sub : '';
}

module.exports = {
  signAuthToken,
  verifyAuthToken,
  requireAuth
};
