require('dotenv').config();

const http = require('http');
const express = require('express');
const helmet = require('helmet');
const cors = require('cors');
const rateLimit = require('express-rate-limit');

const { connectDatabase, disconnectDatabase, getDbStatus, requireDatabase } = require('./config/db');
const { sanitizeInputs } = require('./middleware/sanitize');
const { attachSocketServer } = require('./realtime/socketServer');
const { logSecurityEvent } = require('./utils/securityAudit');

const healthRoutes = require('./routes/health');
const authRoutes = require('./routes/auth');
const userRoutes = require('./routes/users');
const friendRoutes = require('./routes/friends');
const feedRoutes = require('./routes/feed');
const videoRoutes = require('./routes/videos');
const chatRoutes = require('./routes/chats');
const gameRoutes = require('./routes/games');
const marketplaceRoutes = require('./routes/marketplace');
const liveRoutes = require('./routes/live');
const walletRoutes = require('./routes/wallet');
const safetyRoutes = require('./routes/safety');
const uploadRoutes = require('./routes/uploads');
const statusRoutes = require('./routes/status');
const paymentRoutes = require('./routes/payments');
const soundRoutes = require('./routes/sounds');
const messageRoutes = require('./routes/messages');
const postRoutes = require('./routes/posts');
const reelRoutes = require('./routes/reels');
const commentRoutes = require('./routes/comments');
const callsRoutes = require('./routes/calls');

const app = express();
const server = http.createServer(app);
const io = attachSocketServer(server);

const PORT = Number(process.env.PORT) || 5000;
const IS_PRODUCTION = process.env.NODE_ENV === 'production';

app.set('trust proxy', 1);
app.disable('x-powered-by');

app.use(
  helmet({
    crossOriginResourcePolicy: false
  })
);

if (IS_PRODUCTION && process.env.ENFORCE_HTTPS !== 'false') {
  app.use((req, res, next) => {
    const proto = req.headers['x-forwarded-proto'];
    if (proto && proto !== 'https') {
      return res.redirect(301, `https://${req.headers.host}${req.originalUrl}`);
    }
    return next();
  });
}

const allowedOrigins = (process.env.CORS_ORIGIN || '')
  .split(',')
  .map((s) => s.trim())
  .filter(Boolean);

app.use(
  cors({
    origin(origin, callback) {
      if (!origin) return callback(null, true);
      if (allowedOrigins.includes(origin)) return callback(null, true);
      return callback(new Error('Origin not allowed by CORS policy'));
    },
    methods: ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS'],
    allowedHeaders: ['Content-Type', 'Authorization', 'X-Device-Key'],
    credentials: false
  })
);

const globalApiLimiter = rateLimit({
  windowMs: 15 * 60 * 1000,
  max: 450,
  standardHeaders: true,
  legacyHeaders: false,
  message: { error: 'Too many requests from this IP. Please slow down.' }
});
app.use('/api/', globalApiLimiter);

app.use(
  express.json({
    limit: '6mb',
    verify: (req, _res, buf) => {
      req.rawBody = buf;
    }
  })
);
app.use(express.urlencoded({ extended: true, limit: '6mb' }));
app.use(sanitizeInputs);

app.use('/health', healthRoutes);
app.use('/api/health', healthRoutes);

app.use('/api', requireDatabase);
app.use('/api/auth', authRoutes);
app.use('/api/users', userRoutes);
app.use('/api/friends', friendRoutes);
app.use('/api/feed', feedRoutes);
app.use('/api/status', statusRoutes);
app.use('/api/sounds', soundRoutes);
app.use('/api/videos', videoRoutes);
app.use('/api/chats', chatRoutes);
app.use('/api/conversations', chatRoutes);
app.use('/api/messages', messageRoutes);
app.use('/api/posts', postRoutes);
app.use('/api/reels', reelRoutes);
app.use('/api/comments', commentRoutes);
app.use('/api/games', gameRoutes);
app.use('/api/marketplace', marketplaceRoutes);
app.use('/api/live', liveRoutes);
app.use('/api/wallet', walletRoutes);
app.use('/api/payments', paymentRoutes);
app.use('/api/safety', safetyRoutes);
app.use('/api/upload', uploadRoutes);
app.use('/api/uploads', uploadRoutes);
app.use('/api/calls', callsRoutes);

app.get('/', (_req, res) => {
  res.json({
    ok: true,
    service: 'WeApp API v2',
    database: 'MongoDB',
    media: 'Cloudinary',
    realtime: 'Socket.IO',
    auth: 'Google OAuth + Email/Phone + JWT'
  });
});

app.use((_req, res) => {
  res.status(404).json({ error: 'API endpoint not found.' });
});

app.use(async (err, req, res, _next) => {
  if (err && /CORS policy/i.test(err.message || '')) {
    return res.status(403).json({ error: 'CORS origin not permitted.' });
  }
  if (err && err.type === 'entity.too.large') {
    return res.status(413).json({ error: 'Uploaded payload is too large. Please choose a smaller file.' });
  }
  if (err && err.type === 'entity.parse.failed') {
    return res.status(400).json({ error: 'Malformed JSON request body.' });
  }
  if (err && err.name === 'CastError') {
    return res.status(400).json({ error: 'Invalid resource ID format.' });
  }
  const status = err && err.status ? err.status : 500;
  if (status >= 500) {
    console.error('[SERVER_ERROR]', err);
    await logSecurityEvent({
      userId: req?.userId || 'anonymous',
      action: 'UNHANDLED_SERVER_ERROR',
      severity: 'critical',
      req,
      details: { message: err?.message || 'Internal error', path: req?.originalUrl }
    }).catch(() => {});
  }
  return res.status(status).json({
    error: status >= 500 ? 'Internal server error. Please try again.' : err.message || 'Request failed.'
  });
});

let statusCleanupTimer = null;
let isShuttingDown = false;

async function shutdown(signal) {
  if (isShuttingDown) return;
  isShuttingDown = true;
  console.log(`[WeApp API v2] Received ${signal}. Starting graceful shutdown...`);
  if (statusCleanupTimer) {
    clearInterval(statusCleanupTimer);
    statusCleanupTimer = null;
  }
  const forceTimer = setTimeout(() => {
    console.warn('[WeApp API v2] Forced exit after shutdown timeout.');
    process.exit(1);
  }, 10000);
  if (typeof forceTimer.unref === 'function') forceTimer.unref();

  try {
    if (io && typeof io.close === 'function') {
      await new Promise((resolve) => io.close(() => resolve()));
    }
    if (server.listening) {
      await new Promise((resolve) => server.close(() => resolve()));
    }
    await disconnectDatabase();
    clearTimeout(forceTimer);
    console.log('[WeApp API v2] Shutdown complete.');
    process.exit(0);
  } catch (err) {
    console.error('[WeApp API v2] Error during shutdown:', err?.message || err);
    process.exit(1);
  }
}

async function start() {
  const connected = await connectDatabase().catch((err) => {
    console.error('[DB] Initial MongoDB connection failed:', err?.message || err);
    return false;
  });

  if (typeof statusRoutes.cleanupExpiredStatuses === 'function') {
    if (connected) {
      statusRoutes.cleanupExpiredStatuses().catch(() => {});
    }
    statusCleanupTimer = setInterval(() => {
      if (getDbStatus() === 'connected') {
        statusRoutes.cleanupExpiredStatuses().catch(() => {});
      }
    }, 10 * 60 * 1000);
    if (typeof statusCleanupTimer.unref === 'function') {
      statusCleanupTimer.unref();
    }
  }

  // Keep-alive slightly above standard proxy idle timeout (60s) to avoid intermittent 502 resets
  server.keepAliveTimeout = 65000;
  server.headersTimeout = 66000;

  process.once('SIGTERM', () => shutdown('SIGTERM'));
  process.once('SIGINT', () => shutdown('SIGINT'));
  process.on('unhandledRejection', (reason) => {
    console.error('[PROCESS] Unhandled promise rejection:', reason);
  });
  process.on('uncaughtException', (err) => {
    console.error('[PROCESS] Uncaught exception:', err);
  });

  server.listen(PORT, '0.0.0.0', () => {
    console.log(`[WeApp API v2] Listening on port ${PORT} (MongoDB + Cloudinary + Socket.IO)`);
  });
}

if (require.main === module) {
  start();
}

module.exports = { app, server, io, start, shutdown };
