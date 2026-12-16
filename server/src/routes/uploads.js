const express = require('express');
const { requireAuth } = require('../middleware/auth');
const {
  validateMediaUploadBuffer,
  uploadBufferToCloudinary
} = require('../services/cloudinaryService');
const { cleanString, sanitizeHttpsMediaUrl } = require('../middleware/sanitize');

const router = express.Router();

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
