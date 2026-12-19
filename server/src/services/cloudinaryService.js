const crypto = require('crypto');
const { getCloudinaryConfig } = require('../config/cloudinary');
const { MAX_IMAGE_BYTES, FORBIDDEN_EXTENSIONS_REGEX } = require('../middleware/sanitize');

const MAX_VIDEO_BYTES = 50 * 1024 * 1024; // 50MB
const MAX_AUDIO_BYTES = 20 * 1024 * 1024; // 20MB
const MAX_DOCUMENT_BYTES = 10 * 1024 * 1024; // 10MB
const ALLOWED_MIME_TO_EXT = {
  'image/jpeg': 'jpg',
  'image/jpg': 'jpg',
  'image/png': 'png',
  'image/webp': 'webp',
  'video/mp4': 'mp4',
  'audio/mpeg': 'mp3',
  'audio/mp3': 'mp3',
  'audio/mp4': 'm4a',
  'audio/m4a': 'm4a',
  'audio/x-m4a': 'm4a',
  'audio/aac': 'aac',
  'audio/ogg': 'ogg',
  'application/pdf': 'pdf',
  'text/plain': 'txt'
};
const ALLOWED_EXTENSIONS = new Set(['jpg', 'jpeg', 'png', 'webp', 'mp4', 'mp3', 'm4a', 'aac', 'ogg', 'pdf', 'txt']);
const AUDIO_MIMES = new Set(['audio/mpeg', 'audio/mp3', 'audio/mp4', 'audio/m4a', 'audio/x-m4a', 'audio/aac', 'audio/ogg']);
const DOCUMENT_MIMES = new Set(['application/pdf', 'text/plain']);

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
  return ALLOWED_EXTENSIONS.has(extractFileExtension(fileName));
}

function detectMagicMime(buffer, declaredMime = '') {
  if (!Buffer.isBuffer(buffer) || buffer.length < 4) return '';
  if (buffer.length >= 3 && buffer[0] === 0xff && buffer[1] === 0xd8 && buffer[2] === 0xff) return 'image/jpeg';
  if (
    buffer.length >= 8 &&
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
  if (
    buffer.length >= 12 &&
    buffer.subarray(0, 4).toString('ascii') === 'RIFF' &&
    buffer.subarray(8, 12).toString('ascii') === 'WEBP'
  ) {
    return 'image/webp';
  }
  if (buffer.length >= 12 && buffer.subarray(4, 8).toString('ascii') === 'ftyp') {
    const cleanDeclared = String(declaredMime || '').trim().toLowerCase();
    if (cleanDeclared === 'audio/mp4' || cleanDeclared === 'audio/m4a' || cleanDeclared === 'audio/x-m4a') {
      return 'audio/mp4';
    }
    return 'video/mp4';
  }
  if (
    (buffer.subarray(0, 3).toString('ascii') === 'ID3') ||
    (buffer[0] === 0xff && (buffer[1] === 0xfb || buffer[1] === 0xf3 || buffer[1] === 0xf2 || buffer[1] === 0xfa))
  ) {
    return 'audio/mpeg';
  }
  if (buffer[0] === 0xff && (buffer[1] === 0xf1 || buffer[1] === 0xf9)) {
    return 'audio/aac';
  }
  if (buffer.subarray(0, 4).toString('ascii') === 'OggS') {
    return 'audio/ogg';
  }
  if (buffer.length >= 5 && buffer.subarray(0, 5).toString('ascii') === '%PDF-') {
    return 'application/pdf';
  }
  if (String(declaredMime || '').trim().toLowerCase() === 'text/plain') {
    const sample = buffer.subarray(0, Math.min(buffer.length, 4096)).toString('utf8');
    if (!/<(script|html|iframe|svg)\b/i.test(sample) && !buffer.includes(0)) {
      return 'text/plain';
    }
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
    return {
      ok: false,
      error: 'File type not allowed. Only JPG, PNG, WebP, MP4, MP3, M4A, AAC, and OGG files are accepted.'
    };
  }
  const normalizedDeclared = String(mimeType || '').trim().toLowerCase();
  const detectedMime = detectMagicMime(buffer, normalizedDeclared);
  if (!detectedMime) {
    return { ok: false, error: 'Invalid binary signature. Only JPG, PNG, WebP, MP4, and audio files are allowed.' };
  }
  if (normalizedDeclared) {
    let mappedDeclared = normalizedDeclared;
    if (mappedDeclared === 'image/jpg') mappedDeclared = 'image/jpeg';
    if (mappedDeclared === 'audio/mp3') mappedDeclared = 'audio/mpeg';
    if (mappedDeclared === 'audio/m4a' || mappedDeclared === 'audio/x-m4a') mappedDeclared = 'audio/mp4';

    if (!Object.prototype.hasOwnProperty.call(ALLOWED_MIME_TO_EXT, normalizedDeclared)) {
      return {
        ok: false,
        error: 'MIME type not allowed. Only JPG, PNG, WebP, MP4, MP3, M4A, AAC, and OGG files are accepted.'
      };
    }
    if (mappedDeclared !== detectedMime) {
      return { ok: false, error: 'File contents do not match declared media type.' };
    }
  }
  const isVideo = detectedMime === 'video/mp4';
  const isAudio = AUDIO_MIMES.has(detectedMime);
  const isDocument = DOCUMENT_MIMES.has(detectedMime);
  const maxAllowed = isVideo
    ? MAX_VIDEO_BYTES
    : isAudio
      ? MAX_AUDIO_BYTES
      : isDocument
        ? MAX_DOCUMENT_BYTES
        : MAX_IMAGE_BYTES;
  if (buffer.length > maxAllowed) {
    return {
      ok: false,
      error: isVideo
        ? 'Video exceeds 50MB maximum allowed size.'
        : isAudio
          ? 'Audio exceeds 20MB maximum allowed size.'
          : isDocument
            ? 'Document exceeds 10MB maximum allowed size.'
            : 'Image exceeds 5MB maximum allowed size.'
    };
  }
  const ext = ALLOWED_MIME_TO_EXT[detectedMime];
  return {
    ok: true,
    mimeType: detectedMime,
    resourceType: isVideo || isAudio ? 'video' : isDocument ? 'raw' : 'image',
    ext,
    randomFileName: buildRandomFileName(ext),
    sizeBytes: buffer.length
  };
}

async function uploadBufferToCloudinary({ buffer, mimeType, randomFileName }) {
  const { cloudName, uploadPreset, apiKey, apiSecret } = getCloudinaryConfig();
  if (!cloudName) {
    const err = new Error('CLOUDINARY_CLOUD_NAME is not configured on the server.');
    err.status = 503;
    throw err;
  }

  const hasSigned = Boolean(apiKey && apiSecret);
  const hasUnsigned = Boolean(uploadPreset);
  if (!hasSigned && !hasUnsigned) {
    const err = new Error('Cloudinary upload credentials (API key/secret or upload preset) are not configured on the server.');
    err.status = 503;
    throw err;
  }

  const cleanMime = String(mimeType || '').toLowerCase();
  const resourceType =
    cleanMime === 'video/mp4' || cleanMime.startsWith('audio/')
      ? 'video'
      : DOCUMENT_MIMES.has(cleanMime)
        ? 'raw'
        : 'image';
  const publicId = `weapp_uploads/${randomFileName.replace(/\.[^.]+$/, '')}`;
  const form = new FormData();
  const blob = new Blob([buffer], { type: mimeType });
  form.append('file', blob, randomFileName);

  if (hasSigned) {
    const timestamp = Math.floor(Date.now() / 1000);
    const folder = 'weapp_uploads';
    const cleanPublicId = randomFileName.replace(/\.[^.]+$/, '');
    const paramsToSign = `folder=${folder}&public_id=${cleanPublicId}&timestamp=${timestamp}${apiSecret}`;
    const signature = crypto.createHash('sha1').update(paramsToSign).digest('hex');
    form.append('folder', folder);
    form.append('public_id', cleanPublicId);
    form.append('timestamp', String(timestamp));
    form.append('api_key', apiKey);
    form.append('signature', signature);
  } else {
    form.append('upload_preset', uploadPreset);
    form.append('public_id', publicId);
  }

  const endpoint = `https://api.cloudinary.com/v1_1/${encodeURIComponent(cloudName)}/${resourceType}/upload`;
  const resp = await fetch(endpoint, {
    method: 'POST',
    signal: AbortSignal.timeout(45000),
    body: form
  });
  const body = await resp.json().catch(() => ({}));
  if (!resp.ok || !body.secure_url || !String(body.secure_url).startsWith('https://')) {
    const err = new Error(body?.error?.message || 'Cloudinary upload failed.');
    err.status = 502;
    throw err;
  }
  return {
    secureUrl: body.secure_url,
    publicId: body.public_id || publicId,
    resourceType
  };
}

module.exports = {
  MAX_VIDEO_BYTES,
  MAX_AUDIO_BYTES,
  validateMediaUploadBuffer,
  uploadBufferToCloudinary,
  buildRandomFileName,
  isAllowedUploadExtension
};
