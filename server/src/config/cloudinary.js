const { v2: cloudinary } = require('cloudinary');

const CLOUDINARY_CLOUD_NAME = (process.env.CLOUDINARY_CLOUD_NAME || 'tocubx11').trim() || 'tocubx11';
const CLOUDINARY_UPLOAD_PRESET = (process.env.CLOUDINARY_UPLOAD_PRESET || 'weapp_preset').trim() || 'weapp_preset';

function configureCloudinary() {
  const apiKey = (process.env.CLOUDINARY_API_KEY || '').trim();
  const apiSecret = (process.env.CLOUDINARY_API_SECRET || '').trim();
  cloudinary.config({
    cloud_name: CLOUDINARY_CLOUD_NAME,
    api_key: apiKey || undefined,
    api_secret: apiSecret || undefined,
    secure: true
  });
}

configureCloudinary();

function hasCloudinarySigningCredentials() {
  return Boolean(
    CLOUDINARY_CLOUD_NAME &&
      (process.env.CLOUDINARY_API_KEY || '').trim() &&
      (process.env.CLOUDINARY_API_SECRET || '').trim()
  );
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
    const result = await cloudinary.uploader.destroy(publicId, {
      resource_type: resourceType === 'video' ? 'video' : 'image',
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
  CLOUDINARY_CLOUD_NAME,
  CLOUDINARY_UPLOAD_PRESET,
  configureCloudinary,
  hasCloudinarySigningCredentials,
  extractCloudinaryPublicId,
  destroyCloudinaryMedia
};
