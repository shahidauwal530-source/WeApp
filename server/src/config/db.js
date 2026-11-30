const mongoose = require('mongoose');

let isConnected = false;

async function connectDatabase() {
  const uri = (process.env.MONGODB_URI || '').trim();
  if (!uri) {
    console.warn('[DB] MONGODB_URI is not set. Waiting for environment configuration before DB operations.');
    return false;
  }

  if (isConnected && mongoose.connection.readyState === 1) {
    return true;
  }

  mongoose.set('strictQuery', true);
  await mongoose.connect(uri, {
    serverSelectionTimeoutMS: 10000,
    maxPoolSize: 15
  });

  isConnected = true;
  console.log('[DB] Connected to MongoDB Atlas successfully.');
  return true;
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
      error: 'MongoDB Atlas is not connected. Set MONGODB_URI in the server environment.'
    });
  }
  return next();
}

module.exports = {
  connectDatabase,
  getDbStatus,
  requireDatabase
};
