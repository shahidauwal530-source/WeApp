const { v2: cloudinary } = require('cloudinary');

function getCloudinaryConfig() {
  const cloudName = (process.env.CLOUDINARY_CLOUD_NAME || '').trim();
  const uploadPreset = (process.env.CLOUDINARY_UPLOAD_PRESET || '').trim();
  const apiKey = (process.env.CLOUDINARY_API_KEY || '').trim();
  const apiSecret = (process.env.CLOUDINARY_API_SECRET || '').trim();
  return { cloudName, uploadPreset, apiKey, apiSecret };
}

function configureCloudinary() {
  const { cloudName, apiKey, apiSecret } = getCloudinaryConfig();
  if (cloudName) {
    cloudinary.config({
      cloud_name: cloudName,
      api_key: apiKey || undefined,
      api_secret: apiSecret || undefined,
      secure: true
    });
  }
}

configureCloudinary();

function hasCloudinarySigningCredentials() {
  const { cloudName, apiKey, apiSecret } = getCloudinaryConfig();
  return Boolean(cloudName && apiKey && apiSecret);
}

function hasCloudinaryUnsignedPreset() {
  const { cloudName, uploadPreset } = getCloudinaryConfig();
  return Boolean(cloudName && uploadPreset);
}

function isCloudinaryConfigured() {
  return hasCloudinarySigningCredentials() || hasCloudinaryUnsignedPreset();
}

function extractCloudinaryPublicId(mediaUrl) {
  if (typeof mediaUrl !== 'string' || !mediaUrl.includes('res.cloudinary.com')) return '';
  try {
    const parsed = new URL(mediaUrl);
    if (!parsed.hostname.endsWith('cloudinary.com')) return '';
    const uploadIdx = parsed.pathname.indexOf('/upload/');
    if (uploadIdx === -1) return '';
    let rest = parsed.pathname.slice(uploadIdx + '/upload/'.length);
    rest = rest.replace(/^v\d+\//, '');
    const lastDot = rest.lastIndexOf('.');
    if (lastDot > 0) rest = rest.slice(0, lastDot);
    return rest.replace(/^\/+|\/+$/g, '');
  } catch (_) {
    return '';
  }
}

async function destroyCloudinaryMedia(publicIdOrUrl, resourceType = 'image') {
  try {
    if (!hasCloudinarySigningCredentials()) return { deleted: false, skipped: true };
    const publicId = String(publicIdOrUrl || '').startsWith('http')
      ? extractCloudinaryPublicId(publicIdOrUrl)
      : String(publicIdOrUrl || '').trim();
    if (!publicId || publicId.includes('..')) return { deleted: false, skipped: true };
    configureCloudinary();
    const safeResourceType = resourceType === 'video' ? 'video' : resourceType === 'raw' ? 'raw' : 'image';
    const result = await cloudinary.uploader.destroy(publicId, {
      resource_type: safeResourceType,
      invalidate: true
    });
    return { deleted: result?.result === 'ok', result: result?.result || 'unknown' };
  } catch (err) {
    console.warn('[CLOUDINARY] Cleanup skipped:', err?.message || err);
    return { deleted: false, error: err?.message || 'Cloudinary delete failed' };
  }
}

module.exports = {
  cloudinary,
  getCloudinaryConfig,
  configureCloudinary,
  hasCloudinarySigningCredentials,
  hasCloudinaryUnsignedPreset,
  isCloudinaryConfigured,
  extractCloudinaryPublicId,
  destroyCloudinaryMedia
};
