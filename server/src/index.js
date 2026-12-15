require('dotenv').config();
const express = require('express');
const cors = require('cors');
const helmet = require('helmet');
const rateLimit = require('express-rate-limit');
const { connectDatabase, getDbStatus } = require('./config/db');
require('./config/firebase');
require('./config/cloudinary');
const { sanitizeInputs } = require('./middleware/sanitize');

const authRoutes = require('./routes/auth');
const userProfileRoutes = require('./routes/userProfile');
const userRoutes = require('./routes/users');
const postsRoutes = require('./routes/posts');
const feedRoutes = require('./routes/feed');
const reelsRoutes = require('./routes/reels');
const videoRoutes = require('./routes/videos');
const mediaRoutes = require('./routes/media');
const notificationRoutes = require('./routes/notifications');
const gameRoutes = require('./routes/games');
const chatRoutes = require('./routes/chats');
const marketplaceRoutes = require('./routes/marketplace');
const liveRoutes = require('./routes/live');
const walletRoutes = require('./routes/wallet');
const safetyRoutes = require('./routes/safety');
const friendRoutes = require('./routes/friends');
const uploadRoutes = require('./routes/uploads');

const app = express();
const PORT = Number(process.env.PORT) || 5000;

app.set('trust proxy', 1);
app.use(
  helmet({
    hsts: { maxAge: 31536000, includeSubDomains: true, preload: true },
    referrerPolicy: { policy: 'no-referrer' }
  })
);

// Enforce HTTPS in production environments (or when ENFORCE_HTTPS=true)
const enforceHttps = process.env.NODE_ENV === 'production' || process.env.ENFORCE_HTTPS === 'true';
app.use((req, res, next) => {
  if (!enforceHttps) return next();
  const forwardedProto = String(req.headers['x-forwarded-proto'] || '').split(',')[0].trim().toLowerCase();
  const isSecure = req.secure || forwardedProto === 'https';
  if (!isSecure) {
    return res.status(403).json({ error: 'HTTPS is required for all WeApp API requests.' });
  }
  return next();
});

const allowedOrigins = (process.env.CORS_ORIGIN || '')
  .split(',')
  .map((s) => s.trim())
  .filter(Boolean);

app.use(
  cors({
    origin(origin, callback) {
      // Allow native mobile clients without an Origin header, or explicitly configured WeApp origins
      if (!origin) {
        return callback(null, true);
      }
      if (allowedOrigins.includes(origin)) {
        return callback(null, true);
      }
      return callback(new Error('Origin not allowed by CORS policy'));
    },
    methods: ['GET', 'POST', 'PUT', 'DELETE'],
    allowedHeaders: ['Content-Type', 'Authorization', 'Idempotency-Key', 'X-Device-Key'],
    credentials: false
  })
);

const globalLimiter = rateLimit({
  windowMs: 60 * 1000,
  max: 120,
  standardHeaders: true,
  legacyHeaders: false,
  message: { error: 'Too many requests. Please slow down.' }
});
app.use('/api/', globalLimiter);

app.use(express.json({ limit: '6mb' }));
app.use(sanitizeInputs);

const handleHealthCheck = (_req, res) => {
  res.json({
    status: 'ok',
    ok: true,
    server: 'WeApp API',
    database: getDbStatus(),
    httpsEnforced: enforceHttps,
    timestampMillis: Date.now()
  });
};

app.get('/health', handleHealthCheck);
app.get('/api/health', handleHealthCheck);

app.use('/api/auth', authRoutes);
app.use('/api/user', userProfileRoutes);
app.use('/api/users', userRoutes);
app.use('/api/posts', postsRoutes);
app.use('/api/comments', postsRoutes.commentsRouter);
app.use('/api/feed', feedRoutes);
app.use('/api/reels', reelsRoutes);
app.use('/api/videos', videoRoutes);
app.use('/api/media', mediaRoutes);
app.use('/api/notifications', notificationRoutes);
app.use('/api/games', gameRoutes);
app.use('/api/chats', chatRoutes);
app.use('/api/marketplace', marketplaceRoutes);
app.use('/api/live', liveRoutes);
app.use('/api/wallet', walletRoutes);
app.use('/api/safety', safetyRoutes);
app.use('/api/friends', friendRoutes);
app.use('/api/upload', uploadRoutes);
app.use('/api/uploads', uploadRoutes);

app.use((_req, res) => {
  res.status(404).json({ error: 'Endpoint not found.' });
});

app.use((err, _req, res, _next) => {
  console.error('[SERVER_ERROR]', err && err.message ? err.message : err);
  if (err && err.message === 'Origin not allowed by CORS policy') {
    return res.status(403).json({ error: 'CORS origin forbidden.' });
  }
  const status = err && typeof err.status === 'number' ? err.status : 500;
  return res.status(status).json({
    error: status >= 500 ? 'Internal server error. Please try again.' : err.message
  });
});

async function start() {
  try {
    await connectDatabase();
  } catch (err) {
    console.error('[DB] Initial MongoDB Atlas connection failed:', err.message);
  }
  app.listen(PORT, '0.0.0.0', () => {
    console.log(`[SERVER] WeApp API listening on port ${PORT}`);
  });
}

if (require.main === module) {
  start();
}

module.exports = { app, start };
