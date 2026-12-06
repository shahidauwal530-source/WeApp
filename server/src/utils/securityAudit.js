const { SecurityAuditLog } = require('../models');

function getClientIp(req) {
  if (!req) return '';
  const xff = req.headers && req.headers['x-forwarded-for'];
  if (typeof xff === 'string' && xff.trim()) {
    return xff.split(',')[0].trim().slice(0, 80);
  }
  const raw = req.ip || (req.socket && req.socket.remoteAddress) || '';
  return String(raw).replace(/^::ffff:/, '').trim().slice(0, 80);
}

function getDeviceKey(req) {
  if (!req) return '';
  const bodyKey = req.body && typeof req.body.deviceKey === 'string' ? req.body.deviceKey : '';
  const headerKey = req.headers && typeof req.headers['x-device-key'] === 'string' ? req.headers['x-device-key'] : '';
  return String(bodyKey || headerKey || '').trim().slice(0, 80);
}

async function logSecurityEvent({
  userId = 'anonymous',
  action,
  severity = 'warn',
  req = null,
  ip = '',
  deviceKey = '',
  details = {}
}) {
  const resolvedIp = ip || getClientIp(req);
  const resolvedDevice = deviceKey || getDeviceKey(req);
  const safeDetails = details && typeof details === 'object' ? { ...details } : {};
  delete safeDetails.password;
  delete safeDetails.token;
  delete safeDetails.idToken;
  delete safeDetails.secret;

  console.warn(
    `[SECURITY_AUDIT] action=${action} severity=${severity} userId=${userId} ip=${resolvedIp || 'unknown'}`
  );

  try {
    if (SecurityAuditLog && SecurityAuditLog.db && SecurityAuditLog.db.readyState === 1) {
      await SecurityAuditLog.create({
        userId: String(userId || 'anonymous').slice(0, 64),
        action: String(action || 'UNKNOWN_EVENT').slice(0, 80),
        severity: ['info', 'warn', 'critical'].includes(severity) ? severity : 'warn',
        ip: resolvedIp,
        deviceKey: resolvedDevice,
        details: safeDetails
      });
    }
  } catch (_) {
    // Never crash business request if audit write fails
  }
}

module.exports = {
  getClientIp,
  getDeviceKey,
  logSecurityEvent
};
