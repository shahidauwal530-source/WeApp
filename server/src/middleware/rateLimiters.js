const rateLimit = require('express-rate-limit');
const { getClientIp, logSecurityEvent } = require('../utils/securityAudit');

function userOrIpKey(req) {
  if (req && req.userId) return `user:${req.userId}`;
  return `ip:${getClientIp(req) || 'unknown'}`;
}

function createUserRateLimiter({ windowMs, max, action, message }) {
  return rateLimit({
    windowMs,
    max,
    standardHeaders: true,
    legacyHeaders: false,
    keyGenerator: userOrIpKey,
    handler: async (req, res) => {
      await logSecurityEvent({
        userId: req.userId || 'anonymous',
        action,
        severity: 'warn',
        req,
        details: { limit: max, windowMs }
      });
      res.status(429).json({ error: message });
    }
  });
}

const postRateLimiter = createUserRateLimiter({
  windowMs: 60 * 60 * 1000,
  max: 15,
  action: 'RATE_LIMIT_POSTS_EXCEEDED',
  message: 'Post limit reached (max 15 posts per hour). Please wait before posting again.'
});

const commentRateLimiter = createUserRateLimiter({
  windowMs: 60 * 60 * 1000,
  max: 60,
  action: 'RATE_LIMIT_COMMENTS_EXCEEDED',
  message: 'Comment limit reached (max 60 comments per hour). Please slow down.'
});

const chatMessageRateLimiter = createUserRateLimiter({
  windowMs: 60 * 1000,
  max: 30,
  action: 'RATE_LIMIT_MESSAGES_EXCEEDED',
  message: 'Message rate limit reached (max 30 messages per minute). Please slow down.'
});

const withdrawRateLimiter = createUserRateLimiter({
  windowMs: 15 * 60 * 1000,
  max: 5,
  action: 'RATE_LIMIT_WITHDRAW_EXCEEDED',
  message: 'Too many withdrawal attempts. Please wait 15 minutes and try again.'
});

const uploadSignatureRateLimiter = createUserRateLimiter({
  windowMs: 15 * 60 * 1000,
  max: 30,
  action: 'RATE_LIMIT_UPLOAD_SIGNATURE_EXCEEDED',
  message: 'Upload limit reached (max 30 uploads per 15 minutes). Please slow down.'
});

module.exports = {
  postRateLimiter,
  commentRateLimiter,
  chatMessageRateLimiter,
  withdrawRateLimiter,
  uploadSignatureRateLimiter
};
