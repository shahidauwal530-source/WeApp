const crypto = require('crypto');
const express = require('express');
const { requireAuth } = require('../middleware/auth');
const { uploadSignatureRateLimiter } = require('../middleware/rateLimiters');
const { getCloudinaryConfig } = require('../config/cloudinary');
const { MediaUpload } = require('../models');
const {
  validateMediaUploadBuffer,
  uploadBufferToCloudinary
} = require('../services/cloudinaryService');
const { cleanString, cleanInt, sanitizeHttpsMediaUrl } = require('../middleware/sanitize');

const router = express.Router();

const ALLOWED_UPLOAD_TYPES = new Map([
  ['profile', { resourceType: 'image', maxBytes: 5 * 1024 * 1024, maxDurationSec: 0 }],
  ['cover', { resourceType: 'image', maxBytes: 5 * 1024 * 1024, maxDurationSec: 0 }],
  ['post', { resourceType: 'auto', maxBytes: 50 * 1024 * 1024, maxDurationSec: 60 }],
  ['status', { resourceType: 'auto', maxBytes: 50 * 1024 * 1024, maxDurationSec: 60 }],
  ['reel', { resourceType: 'video', maxBytes: 50 * 1024 * 1024, maxDurationSec: 60 }],
  ['chat', { resourceType: 'auto', maxBytes: 50 * 1024 * 1024, maxDurationSec: 120 }],
  ['voice', { resourceType: 'video', maxBytes: 20 * 1024 * 1024, maxDurationSec: 120 }],
  ['document', { resourceType: 'raw', maxBytes: 10 * 1024 * 1024, maxDurationSec: 0 }]
]);

router.post('/signature', requireAuth, uploadSignatureRateLimiter, async (req, res, next) => {
  try {
    const rawType = cleanString(req.body?.type, 24, '').toLowerCase();
    const policy = ALLOWED_UPLOAD_TYPES.get(rawType);
    if (!policy) {
      return res.status(400).json({ error: 'Invalid upload type. Allowed: profile, cover, post, status, reel, chat, voice, document.' });
    }

    const declaredResource = cleanString(req.body?.resourceType, 16, '').toLowerCase();
    const resourceType =
      policy.resourceType === 'auto'
        ? (declaredResource === 'video' ? 'video' : declaredResource === 'raw' ? 'raw' : 'image')
        : policy.resourceType;

    const declaredBytes = cleanInt(req.body?.sizeBytes, 0, 1024 * 1024 * 1024, 0);
    if (declaredBytes > policy.maxBytes) {
      const mb = Math.round(policy.maxBytes / (1024 * 1024));
      return res.status(400).json({ error: `File is too large for ${rawType} upload. Maximum allowed is ${mb}MB.` });
    }

    const declaredDuration = cleanInt(req.body?.durationSec, 0, 36000, 0);
    if (policy.maxDurationSec > 0 && declaredDuration > policy.maxDurationSec) {
      return res.status(400).json({
        error: `${rawType} duration exceeds the ${policy.maxDurationSec}-second limit.`
      });
    }

    const { cloudName, apiKey, apiSecret } = getCloudinaryConfig();
    if (!cloudName || !apiKey || !apiSecret) {
      return res.status(503).json({
        error: 'Signed media uploads are not configured on the server right now.'
      });
    }

    const folder = `weapp/users/${req.userId}/${rawType}`;
    const publicId = `weapp_${crypto.randomUUID()}`;
    const timestamp = Math.floor(Date.now() / 1000);
    const paramsToSign = `folder=${folder}&public_id=${publicId}&timestamp=${timestamp}${apiSecret}`;
    const signature = crypto.createHash('sha1').update(paramsToSign).digest('hex');

    await MediaUpload.create({
      userId: req.userId,
      uploadType: rawType,
      folder,
      publicId: `${folder}/${publicId}`,
      resourceType,
      status: 'pending',
      sizeBytes: declaredBytes,
      durationSec: declaredDuration
    });

    return res.json({
      signature,
      timestamp,
      api_key: apiKey,
      cloud_name: cloudName,
      folder,
      public_id: publicId,
      resource_type: resourceType
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/complete', requireAuth, async (req, res, next) => {
  try {
    const rawPublicId = cleanString(req.body?.public_id || req.body?.publicId, 240, '');
    const rawFileUrl = sanitizeHttpsMediaUrl(req.body?.file_url || req.body?.fileUrl, { allowDataImage: false, maxLen: 2000 });
    const rawThumbUrl = sanitizeHttpsMediaUrl(req.body?.thumbnail_url || req.body?.thumbnailUrl || '', {
      allowDataImage: false,
      maxLen: 2000
    });
    const mimeType = cleanString(req.body?.mimeType || req.body?.type, 80, '');
    const sizeBytes = cleanInt(req.body?.sizeBytes || req.body?.size, 0, 50 * 1024 * 1024, 0);
    const durationSec = cleanInt(req.body?.durationSec || req.body?.duration, 0, 120, 0);

    if (!rawPublicId || !rawFileUrl) {
      return res.status(400).json({ error: 'public_id and HTTPS file_url are required.' });
    }
    const expectedPrefix = `weapp/users/${req.userId}/`;
    if (!rawPublicId.startsWith(expectedPrefix) || rawPublicId.includes('..')) {
      return res.status(403).json({ error: 'Upload ownership verification failed.' });
    }
    let parsedUrl;
    try {
      parsedUrl = new URL(rawFileUrl);
    } catch (_) {
      return res.status(400).json({ error: 'Invalid upload URL.' });
    }
    if (!parsedUrl.hostname.endsWith('cloudinary.com')) {
      return res.status(400).json({ error: 'Only verified Cloudinary URLs are accepted.' });
    }

    const record = await MediaUpload.findOne({ publicId: rawPublicId });
    if (!record) {
      return res.status(404).json({ error: 'Upload session not found. Please request a new upload signature.' });
    }
    if (record.userId !== req.userId) {
      return res.status(403).json({ error: 'You do not own this upload.' });
    }

    record.fileUrl = rawFileUrl;
    record.thumbnailUrl = rawThumbUrl || '';
    record.mimeType = mimeType;
    record.sizeBytes = sizeBytes;
    record.durationSec = durationSec;
    record.status = 'completed';
    record.completedAt = new Date();
    await record.save();

    return res.json({
      ok: true,
      upload: {
        id: String(record._id),
        public_id: record.publicId,
        file_url: record.fileUrl,
        thumbnail_url: record.thumbnailUrl,
        resource_type: record.resourceType,
        type: record.uploadType,
        mimeType: record.mimeType,
        sizeBytes: record.sizeBytes,
        durationSec: record.durationSec
      }
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/', requireAuth, async (req, res, next) => {
  try {
    const fileName = cleanString(req.body.fileName, 140, 'upload.bin');
    const mimeType = cleanString(req.body.mimeType, 80, '');
    const rawBase64 = typeof req.body.base64Data === 'string' ? req.body.base64Data.trim() : '';
    if (!rawBase64) {
      return res.status(400).json({ error: 'base64Data is required for media upload.' });
    }

    const normalizedBase64 = rawBase64.replace(/^data:[^;]+;base64,/i, '');
    const buffer = Buffer.from(normalizedBase64, 'base64');

    const validation = validateMediaUploadBuffer({ fileName, mimeType, buffer });
    if (!validation.ok) {
      return res.status(400).json({ error: validation.error });
    }

    const uploaded = await uploadBufferToCloudinary({
      buffer,
      mimeType: validation.mimeType,
      randomFileName: validation.randomFileName
    });

    return res.json({
      ok: true,
      fileName: validation.randomFileName,
      mimeType: validation.mimeType,
      sizeBytes: validation.sizeBytes,
      secureUrl: uploaded.secureUrl,
      publicId: uploaded.publicId
    });
  } catch (err) {
    if (err && err.status) {
      return res.status(err.status).json({ error: err.message });
    }
    return next(err);
  }
});

router.post('/validate-url', requireAuth, async (req, res) => {
  const url = sanitizeHttpsMediaUrl(req.body?.url, { maxLen: 2000 });
  if (!url) {
    return res.status(400).json({ valid: false, error: 'Only clean HTTPS media URLs are permitted.' });
  }
  return res.json({ valid: true, secureUrl: url });
});

module.exports = router;
