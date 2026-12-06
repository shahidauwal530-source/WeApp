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

// Max 10 posts / reels / stories per hour per user
const postRateLimiter = createUserRateLimiter({
  windowMs: 60 * 60 * 1000,
  max: 10,
  action: 'RATE_LIMIT_POSTS_EXCEEDED',
  message: 'Post limit reached (max 10 posts per hour). Please wait before posting again.'
});

// Max 50 comments per hour per user
const commentRateLimiter = createUserRateLimiter({
  windowMs: 60 * 60 * 1000,
  max: 50,
  action: 'RATE_LIMIT_COMMENTS_EXCEEDED',
  message: 'Comment limit reached (max 50 comments per hour). Please slow down.'
});

// Max 20 chat messages per minute per user
const chatMessageRateLimiter = createUserRateLimiter({
  windowMs: 60 * 1000,
  max: 20,
  action: 'RATE_LIMIT_MESSAGES_EXCEEDED',
  message: 'Message rate limit reached (max 20 messages per minute). Please slow down.'
});

// Max 5 withdrawal attempts per 15 minutes per user
const withdrawRateLimiter = createUserRateLimiter({
  windowMs: 15 * 60 * 1000,
  max: 5,
  action: 'RATE_LIMIT_WITHDRAW_EXCEEDED',
  message: 'Too many withdrawal attempts. Please wait 15 minutes and try again.'
});

module.exports = {
  postRateLimiter,
  commentRateLimiter,
  chatMessageRateLimiter,
  withdrawRateLimiter
};
