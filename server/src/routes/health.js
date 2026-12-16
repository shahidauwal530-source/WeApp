const express = require('express');
const { getDbStatus } = require('../config/db');
const { isCloudinaryConfigured } = require('../config/cloudinary');
const { getIo } = require('../realtime/socketServer');

const router = express.Router();

router.get('/', (_req, res) => {
  const dbStatus = getDbStatus();
  const io = getIo();
  res.json({
    ok: true,
    status: 'ok',
    server: 'WeApp API v2',
    service: 'WeApp Backend (MongoDB + Cloudinary + Socket.IO + Google Auth)',
    database: dbStatus,
    realtime: io ? 'socket.io' : 'initializing',
    cloudinaryConfigured: isCloudinaryConfigured(),
    timestampMillis: Date.now()
  });
});

module.exports = router;
