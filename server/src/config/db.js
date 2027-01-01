const mongoose = require('mongoose');

let isConnected = false;
let indexHealPromise = null;
let indexHealCompleted = false;

async function ensureCleanIndexes({ force = false } = {}) {
  if (mongoose.connection.readyState !== 1) {
    return { healed: false, reason: 'not_connected' };
  }
  if (indexHealCompleted && !force) {
    return { healed: true, cached: true };
  }
  if (indexHealPromise) {
    return indexHealPromise;
  }

  indexHealPromise = (async () => {
    const db = mongoose.connection.db;
    if (!db) {
      return { healed: false, reason: 'no_db_handle' };
    }

    const { User, WalletTransaction } = require('../models');
    const sparseUserFields = new Set(['firebaseUid', 'googleId', 'email', 'phone']);
    const allowedUniqueUserFields = new Set(['firebaseUid', 'userId', 'googleId', 'username', 'email', 'phone']);

    try {
      const usersCol = db.collection('users');
      for (const field of sparseUserFields) {
        await usersCol.updateMany(
          { [field]: { $in: [null, ''] } },
          { $unset: { [field]: '' } }
        );
      }

      const existingUserIndexes = await usersCol.indexes().catch(() => []);
      for (const idx of existingUserIndexes) {
        if (!idx || idx.name === '_id_' || !idx.unique) continue;
        const keys = Object.keys(idx.key || {});
        if (keys.length === 1) {
          const field = keys[0];
          const isLegacyUnknown = !allowedUniqueUserFields.has(field);
          const isNonSparseOptional = sparseUserFields.has(field) && !idx.sparse;
          if (isLegacyUnknown || isNonSparseOptional) {
            console.warn(`[DB_INDEX_HEAL] Dropping stale users index ${idx.name}`);
            await usersCol.dropIndex(idx.name).catch(() => {});
          }
        }
      }

      await User.syncIndexes().catch((err) => {
        console.warn('[DB_INDEX_HEAL] User.syncIndexes warning:', err?.message || err);
      });
    } catch (err) {
      console.warn('[DB_INDEX_HEAL] users cleanup warning:', err?.message || err);
    }

    try {
      const walletCol = db.collection('wallettransactions');
      const existingWalletIndexes = await walletCol.indexes().catch(() => []);
      let hasLegacyWalletIndex = false;
      for (const idx of existingWalletIndexes) {
        if (!idx || idx.name === '_id_' || !idx.unique) continue;
        const keys = Object.keys(idx.key || {});
        const isStandaloneIdempotency = keys.length === 1 && keys[0] === 'idempotencyKey';
        const isCompoundIdempotency = keys.length === 2 && keys.includes('userId') && keys.includes('idempotencyKey');
        const hasStringPartial =
          idx.partialFilterExpression &&
          idx.partialFilterExpression.idempotencyKey &&
          idx.partialFilterExpression.idempotencyKey.$type === 'string';
        if (isStandaloneIdempotency || (isCompoundIdempotency && !hasStringPartial)) {
          hasLegacyWalletIndex = true;
          console.warn(
            `[DB_INDEX_WARN] Legacy wallettransactions index "${idx.name}" detected. Run manually in mongosh: db.wallettransactions.dropIndex("${idx.name}")`
          );
        }
      }

      if (!hasLegacyWalletIndex) {
        await WalletTransaction.createIndexes().catch((err) => {
          console.warn('[DB_INDEX_HEAL] WalletTransaction.createIndexes warning:', err?.message || err);
        });
      }
    } catch (err) {
      console.warn('[DB_INDEX_HEAL] wallettransactions check warning:', err?.message || err);
    }

    indexHealCompleted = true;
    return { healed: true };
  })().finally(() => {
    indexHealPromise = null;
  });

  return indexHealPromise;
}

let listenersAttached = false;

function attachConnectionListeners() {
  if (listenersAttached || !mongoose.connection || typeof mongoose.connection.on !== 'function') {
    return;
  }
  listenersAttached = true;
  mongoose.connection.on('connected', () => {
    isConnected = true;
  });
  mongoose.connection.on('reconnected', () => {
    isConnected = true;
    console.log('[DB] Reconnected to MongoDB.');
  });
  mongoose.connection.on('disconnected', () => {
    isConnected = false;
    console.warn('[DB] MongoDB disconnected.');
  });
  mongoose.connection.on('error', (err) => {
    console.error('[DB] MongoDB connection error:', err?.message || err);
  });
}

async function connectDatabase() {
  const uri = (process.env.MONGODB_URI || '').trim();
  if (!uri) {
    console.warn('[DB] MONGODB_URI is not set. Waiting for environment configuration.');
    return false;
  }

  attachConnectionListeners();

  if (isConnected && mongoose.connection.readyState === 1) {
    return true;
  }

  mongoose.set('strictQuery', true);
  await mongoose.connect(uri, {
    serverSelectionTimeoutMS: 10000,
    maxPoolSize: 20
  });

  isConnected = true;
  console.log('[DB] Connected to MongoDB successfully.');
  await ensureCleanIndexes().catch((err) => {
    console.warn('[DB_INDEX_HEAL] Initial check warning:', err?.message || err);
  });
  return true;
}

async function disconnectDatabase() {
  if (mongoose.connection && mongoose.connection.readyState !== 0 && typeof mongoose.disconnect === 'function') {
    await mongoose.disconnect().catch(() => {});
  }
  isConnected = false;
}

function getDbStatus() {
  const states = {
    0: 'disconnected',
    1: 'connected',
    2: 'connecting',
    3: 'disconnecting'
  };
  return states[mongoose.connection.readyState] || 'disconnected';
}

function requireDatabase(_req, res, next) {
  if (mongoose.connection.readyState !== 1) {
    return res.status(503).json({
      error: 'MongoDB database is not connected. Set MONGODB_URI in the server environment.'
    });
  }
  return next();
}

module.exports = {
  connectDatabase,
  disconnectDatabase,
  ensureCleanIndexes,
  getDbStatus,
  requireDatabase
};
