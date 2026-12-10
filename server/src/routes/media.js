const express = require('express');
const {
  cloudinary,
  CLOUDINARY_CLOUD_NAME,
  CLOUDINARY_UPLOAD_PRESET,
  configureCloudinary,
  hasCloudinarySigningCredentials,
  destroyCloudinaryMedia
} = require('../config/cloudinary');
const { verifyFirebaseToken } = require('../middleware/auth');
const { cleanString, rejectSuspiciousPayload } = require('../middleware/sanitize');

const router = express.Router();

// POST /api/media/signature
router.post('/signature', verifyFirebaseToken, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['folder', 'resourceType', 'publicId', 'uploadPreset'],
        routeName: 'media/signature'
      })
    ) {
      return;
    }

    if (!hasCloudinarySigningCredentials()) {
      return res.status(503).json({
        error: 'Cloudinary API credentials are not configured on the server.'
      });
    }

    configureCloudinary();
    const apiKey = (process.env.CLOUDINARY_API_KEY || '').trim();
    const apiSecret = (process.env.CLOUDINARY_API_SECRET || '').trim();

    const rawFolder = cleanString(req.body?.folder, 40, 'posts')
      .replace(/[^a-zA-Z0-9_-]/g, '_')
      .replace(/^_+|_+$/g, '') || 'posts';
    const safeUid = String(req.user.uid || 'user').replace(/[^a-zA-Z0-9_-]/g, '');
    const folder = `weapp/${safeUid}/${rawFolder}`;

    const resourceType = req.body?.resourceType === 'video' ? 'video' : 'image';
    const timestamp = Math.floor(Date.now() / 1000);

    const paramsToSign = {
      timestamp,
      folder
    };

    const requestedPreset = cleanString(req.body?.uploadPreset ?? req.body?.upload_preset, 80);
    if (requestedPreset) {
      paramsToSign.upload_preset = requestedPreset;
    }

    const requestedPublicId = cleanString(req.body?.publicId ?? req.body?.public_id, 80);
    if (requestedPublicId) {
      const cleanPublicId = requestedPublicId.replace(/[^a-zA-Z0-9_-]/g, '');
      if (cleanPublicId) {
        paramsToSign.public_id = cleanPublicId;
      }
    }

    const signature = cloudinary.utils.api_sign_request(paramsToSign, apiSecret);

    return res.json({
      signature,
      timestamp,
      apiKey,
      cloudName: CLOUDINARY_CLOUD_NAME,
      uploadPreset: requestedPreset || CLOUDINARY_UPLOAD_PRESET,
      folder,
      resourceType
    });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/media/delete
router.delete('/delete', verifyFirebaseToken, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['public_id', 'publicId', 'resourceType', 'resource_type'],
        routeName: 'media/delete'
      })
    ) {
      return;
    }

    const publicId = cleanString(req.body?.public_id ?? req.body?.publicId, 255);
    if (!publicId || publicId.includes('..') || !/^[a-zA-Z0-9_\/.-]+$/.test(publicId)) {
      return res.status(400).json({ error: 'Valid Cloudinary public_id is required.' });
    }

    const safeUid = String(req.user.uid || '').replace(/[^a-zA-Z0-9_-]/g, '');
    if (publicId.startsWith('weapp/')) {
      const parts = publicId.split('/');
      if (parts[1] && parts[1] !== safeUid) {
        return res.status(403).json({ error: 'Not authorized to delete another user\'s media.' });
      }
    }

    if (!hasCloudinarySigningCredentials()) {
      return res.status(503).json({
        error: 'Cloudinary API credentials are not configured on the server.'
      });
    }

    const resourceType =
      req.body?.resourceType === 'video' || req.body?.resource_type === 'video' ? 'video' : 'image';

    const outcome = await destroyCloudinaryMedia(publicId, resourceType);
    if (outcome.error) {
      return res.status(502).json({ error: outcome.error });
    }

    return res.json({
      ok: Boolean(outcome.deleted),
      deleted: Boolean(outcome.deleted),
      result: outcome.result || 'unknown',
      public_id: publicId
    });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
