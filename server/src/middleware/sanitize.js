function hasUnsafeKey(key) {
  return key.startsWith('$') || key.includes('.');
}

function sanitizeValue(value) {
  if (Array.isArray(value)) {
    return value.map(sanitizeValue);
  }
  if (value && typeof value === 'object') {
    const clean = {};
    for (const [k, v] of Object.entries(value)) {
      if (hasUnsafeKey(k)) {
        continue;
      }
      clean[k] = sanitizeValue(v);
    }
    return clean;
  }
  return value;
}

function sanitizeInputs(req, _res, next) {
  if (req.body && typeof req.body === 'object') {
    req.body = sanitizeValue(req.body);
  }
  if (req.query && typeof req.query === 'object') {
    req.query = sanitizeValue(req.query);
  }
  if (req.params && typeof req.params === 'object') {
    req.params = sanitizeValue(req.params);
  }
  next();
}

function cleanString(value, maxLen = 200, fallback = '') {
  if (typeof value !== 'string') return fallback;
  return value.trim().slice(0, maxLen);
}

function cleanBoolean(value, fallback = false) {
  if (typeof value === 'boolean') return value;
  return fallback;
}

function cleanInt(value, min = 0, max = Number.MAX_SAFE_INTEGER, fallback = 0) {
  const num = Number(value);
  if (!Number.isFinite(num)) return fallback;
  const rounded = Math.trunc(num);
  return Math.min(max, Math.max(min, rounded));
}

module.exports = {
  sanitizeInputs,
  cleanString,
  cleanBoolean,
  cleanInt
};
