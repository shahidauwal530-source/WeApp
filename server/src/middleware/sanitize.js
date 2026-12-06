const { logSecurityEvent } = require('../utils/securityAudit');

const FORBIDDEN_EXTENSIONS_REGEX = /\.(exe|js|mjs|cjs|html|htm|svg|php|py|rb|sh|bat|cmd|ps1|dll|msi|apk)(\?.*)?$/i;
const SAFE_DATA_IMAGE_REGEX = /^data:image\/(jpeg|jpg|png|webp);base64,([A-Za-z0-9+/=]+)$/i;
const MAX_IMAGE_BYTES = 5 * 1024 * 1024; // 5MB

const ATTACK_PATTERNS = [
  /<\s*script\b/i,
  /<\/\s*script\s*>/i,
  /<\s*iframe\b/i,
  /<\s*object\b/i,
  /<\s*embed\b/i,
  /<\s*svg\b[^>]*on\w+\s*=/i,
  /\bon(?:error|load|click|mouseover|focus|blur|submit)\s*=/i,
  /\b(?:javascript|vbscript)\s*:/i,
  /data\s*:\s*text\/html/i,
  /(?:\bunion\b\s+(?:\ball\b\s+)?\bselect\b|\bdrop\b\s+\btable\b|\bdelete\b\s+\bfrom\b|\binsert\b\s+\binto\b|'\s*or\s*'?\d+'\s*=\s*'?\d+|"\s*or\s*"?\d+"\s*=\s*"?\d+|;\s*(?:drop|delete|alter|truncate)\b)/i
];

function hasUnsafeKey(key) {
  return (
    key === '__proto__' ||
    key === 'constructor' ||
    key === 'prototype' ||
    key.startsWith('$') ||
    key.includes('.')
  );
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

function hasAttackSignature(value) {
  if (typeof value !== 'string' || !value) return false;
  return ATTACK_PATTERNS.some((rx) => rx.test(value));
}

function stripUnsafeMarkup(value) {
  if (typeof value !== 'string') return '';
  return value
    .replace(/<\s*script\b[^>]*>[\s\S]*?<\/\s*script\s*>/gi, '')
    .replace(/<\s*\/?(?:script|iframe|object|embed|svg|style|link|meta|form)[^>]*>/gi, '')
    .replace(/<[^>]+>/g, '')
    .replace(/\b(?:javascript|vbscript)\s*:/gi, '')
    .replace(/data\s*:\s*text\/html/gi, '')
    .replace(/\bon\w+\s*=/gi, '')
    .replace(/\u0000/g, '');
}

function cleanString(value, maxLen = 200, fallback = '') {
  if (typeof value !== 'string') return fallback;
  const cleaned = stripUnsafeMarkup(value).trim();
  if (!cleaned && fallback) return fallback;
  return cleaned.slice(0, maxLen);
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

function estimateBase64Bytes(b64) {
  const clean = b64.replace(/=+$/, '');
  return Math.floor((clean.length * 3) / 4);
}

function sanitizeHttpsMediaUrl(raw, { allowDataImage = false, maxLen = 2000 } = {}) {
  if (typeof raw !== 'string') return '';
  const trimmed = raw.trim();
  if (!trimmed || hasAttackSignature(trimmed)) return '';

  if (allowDataImage && trimmed.startsWith('data:image/')) {
    const match = trimmed.match(SAFE_DATA_IMAGE_REGEX);
    if (!match) return '';
    const byteLen = estimateBase64Bytes(match[2]);
    if (byteLen <= 0 || byteLen > MAX_IMAGE_BYTES) return '';
    return trimmed;
  }

  if (trimmed.length > maxLen) return '';
  if (!trimmed.startsWith('https://')) return '';
  if (FORBIDDEN_EXTENSIONS_REGEX.test(trimmed)) return '';

  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol !== 'https:' || !parsed.hostname) return '';
    if (FORBIDDEN_EXTENSIONS_REGEX.test(parsed.pathname)) return '';
    return parsed.toString();
  } catch (_) {
    return '';
  }
}

const TAMPERED_BALANCE_FIELDS = ['coins', 'addCoins', 'walletBalance', 'rankPoints', 'emailVerified', 'planBonus'];

async function rejectSuspiciousPayload(req, res, { fields = [], routeName = 'api' } = {}) {
  if (!req.body || typeof req.body !== 'object') return false;

  for (const field of TAMPERED_BALANCE_FIELDS) {
    if (Object.prototype.hasOwnProperty.call(req.body, field)) {
      await logSecurityEvent({
        userId: req.userId || 'anonymous',
        action: 'CLIENT_TAMPERING_REJECTED',
        severity: 'critical',
        req,
        details: { route: routeName, field }
      });
      res.status(400).json({ error: `Field "${field}" is server-managed and cannot be modified by client.` });
      return true;
    }
  }

  for (const field of fields) {
    const val = req.body[field];
    if (typeof val === 'string' && hasAttackSignature(val)) {
      await logSecurityEvent({
        userId: req.userId || 'anonymous',
        action: 'XSS_OR_INJECTION_BLOCKED',
        severity: 'warn',
        req,
        details: { route: routeName, field }
      });
      res.status(400).json({ error: 'Input contains disallowed scripts or unsafe characters.' });
      return true;
    }
  }

  return false;
}

module.exports = {
  MAX_IMAGE_BYTES,
  FORBIDDEN_EXTENSIONS_REGEX,
  sanitizeInputs,
  hasAttackSignature,
  stripUnsafeMarkup,
  cleanString,
  cleanBoolean,
  cleanInt,
  sanitizeHttpsMediaUrl,
  rejectSuspiciousPayload
};
