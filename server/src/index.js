require('dotenv').config();
const express = require('express');
const cors = require('cors');
const helmet = require('helmet');
const { connectDatabase, getDbStatus } = require('./config/db');
const { sanitizeInputs } = require('./middleware/sanitize');

const authRoutes = require('./routes/auth');
const userRoutes = require('./routes/users');
const feedRoutes = require('./routes/feed');
const videoRoutes = require('./routes/videos');
const gameRoutes = require('./routes/games');
const chatRoutes = require('./routes/chats');
const marketplaceRoutes = require('./routes/marketplace');
const liveRoutes = require('./routes/live');
const walletRoutes = require('./routes/wallet');
const safetyRoutes = require('./routes/safety');

const app = express();
const PORT = Number(process.env.PORT) || 5000;

app.set('trust proxy', 1);
app.use(helmet());

const allowedOrigins = (process.env.CORS_ORIGIN || '')
  .split(',')
  .map((s) => s.trim())
  .filter(Boolean);

app.use(
  cors({
    origin(origin, callback) {
      // Allow native Android / curl clients with no Origin header, or explicitly configured browser origins
      if (!origin || allowedOrigins.includes(origin)) {
        return callback(null, true);
      }
      return callback(new Error('Origin not allowed by CORS policy'));
    },
    credentials: false
  })
);

app.use(express.json({ limit: '1mb' }));
app.use(sanitizeInputs);

app.get('/api/health', (_req, res) => {
  res.json({
    ok: true,
    server: 'WeApp Node.js + MongoDB Atlas API',
    database: getDbStatus(),
    timestampMillis: Date.now()
  });
});

app.use('/api/auth', authRoutes);
app.use('/api/users', userRoutes);
app.use('/api/feed', feedRoutes);
app.use('/api/videos', videoRoutes);
app.use('/api/games', gameRoutes);
app.use('/api/chats', chatRoutes);
app.use('/api/marketplace', marketplaceRoutes);
app.use('/api/live', liveRoutes);
app.use('/api/wallet', walletRoutes);
app.use('/api/safety', safetyRoutes);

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
    console.log(`[SERVER] WeApp API listening on http://0.0.0.0:${PORT}`);
  });
}

start();
