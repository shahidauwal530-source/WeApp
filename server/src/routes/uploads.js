const crypto = require('crypto');
const express = require('express');
const { requireAuth } = require('../middleware/auth');
const {
  MAX_IMAGE_BYTES,
  FORBIDDEN_EXTENSIONS_REGEX,
  cleanString,
  hasAttackSignature,
  sanitizeHttpsMediaUrl
} = require('../middleware/sanitize');
const { logSecurityEvent } = require('../utils/securityAudit');

const router = express.Router();

const MAX_VIDEO_BYTES = 50 * 1024 * 1024; // 50MB
const ALLOWED_MIME_TO_EXT = {
  'image/jpeg': 'jpg',
  'image/jpg': 'jpg',
  'image/png': 'png',
  'image/webp': 'webp',
  'video/mp4': 'mp4'
};
const ALLOWED_EXTENSIONS = new Set(['jpg', 'jpeg', 'png', 'webp', 'mp4']);

function extractFileExtension(fileName) {
  const clean = String(fileName || '').trim().toLowerCase();
  const idx = clean.lastIndexOf('.');
  if (idx < 0 || idx === clean.length - 1) return '';
  return clean.slice(idx + 1).replace(/[^a-z0-9]/g, '');
}

function isAllowedUploadExtension(fileName) {
  if (!fileName || FORBIDDEN_EXTENSIONS_REGEX.test(String(fileName).trim())) {
    return false;
  }
  const ext = extractFileExtension(fileName);
  return ALLOWED_EXTENSIONS.has(ext);
}

function detectMagicMime(buffer) {
  if (!Buffer.isBuffer(buffer) || buffer.length < 12) return '';
  // JPEG: FF D8 FF
  if (buffer[0] === 0xff && buffer[1] === 0xd8 && buffer[2] === 0xff) {
    return 'image/jpeg';
  }
  // PNG: 89 50 4E 47 0D 0A 1A 0A
  if (
    buffer[0] === 0x89 &&
    buffer[1] === 0x50 &&
    buffer[2] === 0x4e &&
    buffer[3] === 0x47 &&
    buffer[4] === 0x0d &&
    buffer[5] === 0x0a &&
    buffer[6] === 0x1a &&
    buffer[7] === 0x0a
  ) {
    return 'image/png';
  }
  // WebP: RIFF....WEBP
  if (
    buffer.subarray(0, 4).toString('ascii') === 'RIFF' &&
    buffer.subarray(8, 12).toString('ascii') === 'WEBP'
  ) {
    return 'image/webp';
  }
  // MP4: 'ftyp' at bytes 4..7
  if (buffer.subarray(4, 8).toString('ascii') === 'ftyp') {
    return 'video/mp4';
  }
  return '';
}

function buildRandomFileName(ext) {
  const safeExt = ALLOWED_EXTENSIONS.has(ext) ? (ext === 'jpeg' ? 'jpg' : ext) : 'bin';
  return `weapp_${crypto.randomUUID()}.${safeExt}`;
}

function validateMediaUploadBuffer({ fileName = '', mimeType = '', buffer }) {
  if (!Buffer.isBuffer(buffer) || buffer.length === 0) {
    return { ok: false, error: 'Empty upload payload.' };
  }

  if (fileName && !isAllowedUploadExtension(fileName)) {
    return { ok: false, error: 'File type not allowed. Only JPG, PNG, WebP, and MP4 files are accepted.' };
  }

  const detectedMime = detectMagicMime(buffer);
  if (!detectedMime) {
    return { ok: false, error: 'Invalid or unsupported binary signature. Only JPG, PNG, WebP, and MP4 are allowed.' };
  }

  const normalizedDeclared = String(mimeType || '').trim().toLowerCase();
  if (normalizedDeclared) {
    const mappedDeclared = normalizedDeclared === 'image/jpg' ? 'image/jpeg' : normalizedDeclared;
    if (!Object.prototype.hasOwnProperty.call(ALLOWED_MIME_TO_EXT, normalizedDeclared)) {
      return { ok: false, error: 'MIME type not allowed. Only JPG, PNG, WebP, and MP4 are accepted.' };
    }
    if (mappedDeclared !== detectedMime) {
      return { ok: false, error: 'File contents do not match declared media type.' };
    }
  }

  const isVideo = detectedMime === 'video/mp4';
  const maxAllowed = isVideo ? MAX_VIDEO_BYTES : MAX_IMAGE_BYTES;
  if (buffer.length > maxAllowed) {
    return {
      ok: false,
      error: isVideo
        ? 'Video exceeds maximum allowed size.'
        : 'Image exceeds 5MB maximum allowed size.'
    };
  }

  const ext = ALLOWED_MIME_TO_EXT[detectedMime];
  return {
    ok: true,
    mimeType: detectedMime,
    ext,
    randomFileName: buildRandomFileName(ext),
    sizeBytes: buffer.length
  };
}

async function uploadBufferToCloudinary({ buffer, mimeType, randomFileName }) {
  const cloudName = (process.env.CLOUDINARY_CLOUD_NAME || '').trim();
  const apiKey = (process.env.CLOUDINARY_API_KEY || '').trim();
  const apiSecret = (process.env.CLOUDINARY_API_SECRET || '').trim();
  if (!cloudName || !apiKey || !apiSecret) {
    return null;
  }

  const timestamp = Math.floor(Date.now() / 1000);
  const publicId = `weapp_uploads/${randomFileName.replace(/\.[^.]+$/, '')}`;
  const paramsToSign = `public_id=${publicId}&timestamp=${timestamp}${apiSecret}`;
  const signature = crypto.createHash('sha1').update(paramsToSign).digest('hex');

  const resourceType = mimeType === 'video/mp4' ? 'video' : 'image';
  const form = new FormData();
  const blob = new Blob([buffer], { type: mimeType });
  form.append('file', blob, randomFileName);
  form.append('public_id', publicId);
  form.append('timestamp', String(timestamp));
  form.append('api_key', apiKey);
  form.append('signature', signature);

  const resp = await fetch(`https://api.cloudinary.com/v1_1/${encodeURIComponent(cloudName)}/${resourceType}/upload`, {
    method: 'POST',
    body: form
  });
  const body = await resp.json().catch(() => ({}));
  if (!resp.ok || !body.secure_url) {
    throw new Error(body?.error?.message || 'Cloudinary upload failed.');
  }
  return body.secure_url;
}

// POST /api/upload
router.post('/', requireAuth, async (req, res, next) => {
  try {
    const fileName = cleanString(req.body.fileName, 160);
    const mimeType = cleanString(req.body.mimeType, 60).toLowerCase();
    const rawBase64 = typeof req.body.base64Data === 'string' ? req.body.base64Data.trim() : '';

    if (!rawBase64) {
      return res.status(400).json({ error: 'Media payload (base64Data) is required.' });
    }

    const strippedB64 = rawBase64.replace(/^data:[^;]+;base64,/i, '');
    const buffer = Buffer.from(strippedB64, 'base64');

    const validation = validateMediaUploadBuffer({ fileName, mimeType, buffer });
    if (!validation.ok) {
      await logSecurityEvent({
        userId: req.userId,
        action: 'UPLOAD_BLOCKED_FILE',
        severity: 'warn',
        req,
        details: { fileName, mimeType, reason: validation.error }
      });
      return res.status(400).json({ error: validation.error });
    }

    let secureUrl = '';
    try {
      const uploadedUrl = await uploadBufferToCloudinary({
        buffer,
        mimeType: validation.mimeType,
        randomFileName: validation.randomFileName
      });
      if (uploadedUrl && uploadedUrl.startsWith('https://')) {
        secureUrl = uploadedUrl;
      }
    } catch (uploadErr) {
      return res.status(502).json({ error: uploadErr.message || 'Cloud storage upload failed.' });
    }

    const dataUrl = !secureUrl && validation.mimeType !== 'video/mp4'
      ? `data:${validation.mimeType};base64,${buffer.toString('base64')}`
      : '';

    return res.status(201).json({
      ok: true,
      fileName: validation.randomFileName,
      mimeType: validation.mimeType,
      sizeBytes: validation.sizeBytes,
      secureUrl: secureUrl || dataUrl
    });
  } catch (err) {
    return next(err);
  }
});

// POST /api/upload/validate-url
router.post('/validate-url', requireAuth, async (req, res) => {
  const rawUrl = typeof req.body.url === 'string' ? req.body.url.trim() : '';
  if (!rawUrl || hasAttackSignature(rawUrl)) {
    await logSecurityEvent({
      userId: req.userId,
      action: 'UPLOAD_UNSAFE_URL_BLOCKED',
      severity: 'warn',
      req,
      details: { urlPreview: rawUrl.slice(0, 120) }
    });
    return res.status(400).json({ ok: false, error: 'Unsafe or invalid URL.' });
  }

  const safe = sanitizeHttpsMediaUrl(rawUrl, { allowDataImage: true, maxLen: 2000 });
  if (!safe) {
    await logSecurityEvent({
      userId: req.userId,
      action: 'UPLOAD_URL_POLICY_REJECTED',
      severity: 'warn',
      req,
      details: { urlPreview: rawUrl.slice(0, 120) }
    });
    return res.status(400).json({
      ok: false,
      error: 'Only HTTPS JPG, PNG, or MP4 media URLs (max 5MB for embedded images) are allowed.'
    });
  }

  return res.json({ ok: true, secureUrl: safe });
});

router.validateMediaUploadBuffer = validateMediaUploadBuffer;
router.buildRandomFileName = buildRandomFileName;
router.isAllowedUploadExtension = isAllowedUploadExtension;

module.exports = router;
