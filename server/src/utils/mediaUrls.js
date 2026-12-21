function injectCloudinaryTransform(rawUrl, marker, transform, forceExt = '') {
  const url = String(rawUrl || '').trim();
  if (!url || !/res\.cloudinary\.com/i.test(url) || !url.includes(marker)) {
    return url;
  }
  const idx = url.indexOf(marker);
  const prefix = url.slice(0, idx + marker.length);
  const suffix = url.slice(idx + marker.length);
  if (!suffix) return url;

  const firstSlash = suffix.indexOf('/');
  const firstSegment = firstSlash > 0 ? suffix.slice(0, firstSlash) : '';
  const isTransform =
    firstSegment &&
    !/^v\d+$/.test(firstSegment) &&
    (firstSegment.includes(',') ||
      firstSegment.startsWith('f_') ||
      firstSegment.startsWith('q_') ||
      firstSegment.startsWith('w_') ||
      firstSegment.startsWith('c_') ||
      firstSegment.startsWith('so_'));

  let cleanedSuffix = isTransform && firstSlash > 0 ? suffix.slice(firstSlash + 1) : suffix;
  if (forceExt) {
    cleanedSuffix = cleanedSuffix.replace(/\.(mp4|mov|webm|m4v)(\?.*)?$/i, `.${forceExt}$2`);
  }
  return `${prefix}${transform}/${cleanedSuffix}`;
}

function buildThumbnailUrl(rawUrl, mediaType = 'image', explicitThumb = '') {
  const explicit = String(explicitThumb || '').trim();
  if (explicit) return explicit;
  const url = String(rawUrl || '').trim();
  if (!url) return '';
  if (mediaType === 'video') {
    return injectCloudinaryTransform(url, '/video/upload/', 'so_0,f_jpg,q_auto:eco,w_480,c_limit', 'jpg');
  }
  return injectCloudinaryTransform(url, '/image/upload/', 'f_auto,q_auto:eco,w_480,c_limit');
}

function buildOptimizedFeedMediaUrl(rawUrl, mediaType = 'image') {
  const url = String(rawUrl || '').trim();
  if (!url) return '';
  if (mediaType === 'video') {
    return injectCloudinaryTransform(url, '/video/upload/', 'f_mp4,q_auto,w_720,c_limit');
  }
  if (mediaType === 'image') {
    return injectCloudinaryTransform(url, '/image/upload/', 'f_auto,q_auto:good,w_1200,c_limit');
  }
  return url;
}

module.exports = {
  buildThumbnailUrl,
  buildOptimizedFeedMediaUrl
};
