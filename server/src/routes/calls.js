const crypto = require('crypto');
const express = require('express');
const rateLimit = require('express-rate-limit');
const { requireAuth } = require('../middleware/auth');
const { cleanString } = require('../middleware/sanitize');
const { ChatThread, ChatMessage, User, serializeEntity } = require('../models');
const { areUsersBlocked } = require('../utils/blocks');
const { emitToChat, emitToUser } = require('../realtime/socketServer');
const { sendIncomingCallPush, sendCallEndedPush } = require('../services/notificationService');

const router = express.Router();

const FALLBACK_STUN_SERVERS = [
  { urls: ['stun:stun.l.google.com:19302', 'stun:stun1.l.google.com:19302'] }
];

const ICE_CACHE_TTL_MS = 15 * 60 * 1000;
let cachedTurnEntry = null;

const iceLimiter = rateLimit({
  windowMs: 5 * 60 * 1000,
  max: 60,
  standardHeaders: true,
  legacyHeaders: false,
  message: { error: 'Too many call setup requests. Please wait a moment.' }
});

function sanitizeIceServers(rawList) {
  if (!Array.isArray(rawList)) return [];
  const cleaned = [];
  for (const item of rawList) {
    if (!item || typeof item !== 'object') continue;
    const rawUrls = item.urls || item.url;
    const urls = Array.isArray(rawUrls)
      ? rawUrls.filter((u) => typeof u === 'string' && /^(stuns?|turns?):/i.test(u.trim())).map((u) => u.trim())
      : typeof rawUrls === 'string' && /^(stuns?|turns?):/i.test(rawUrls.trim())
        ? [rawUrls.trim()]
        : [];
    if (urls.length === 0) continue;
    const entry = { urls };
    if (typeof item.username === 'string' && item.username.trim()) {
      entry.username = item.username.trim();
    }
    if (typeof item.credential === 'string' && item.credential.trim()) {
      entry.credential = item.credential.trim();
    }
    cleaned.push(entry);
  }
  return cleaned;
}

function buildMeteredCredentialsUrl() {
  const apiKey = (process.env.METERED_TURN_API_KEY || '').trim();
  if (!apiKey) return '';
  const explicitUrl = (process.env.METERED_TURN_URL || '').trim();
  if (explicitUrl) {
    const sep = explicitUrl.includes('?') ? '&' : '?';
    return explicitUrl.includes('apiKey=') ? explicitUrl : `${explicitUrl}${sep}apiKey=${encodeURIComponent(apiKey)}`;
  }
  const domain = (process.env.METERED_TURN_DOMAIN || 'weapp.metered.live').trim()
    .replace(/^https?:\/\//i, '')
    .replace(/\/+$/, '');
  return `https://${domain}/api/v1/turn/credentials?apiKey=${encodeURIComponent(apiKey)}`;
}

async function fetchIceServers({ fetchFn = globalThis.fetch } = {}) {
  const now = Date.now();
  if (cachedTurnEntry && cachedTurnEntry.expiresAt > now) {
    return {
      iceServers: cachedTurnEntry.iceServers,
      turnEnabled: cachedTurnEntry.turnEnabled,
      source: cachedTurnEntry.source,
      cached: true
    };
  }

  const meteredUrl = buildMeteredCredentialsUrl();
  if (!meteredUrl) {
    return {
      iceServers: FALLBACK_STUN_SERVERS,
      turnEnabled: false,
      source: 'stun-fallback',
      cached: false
    };
  }

  try {
    const resp = await fetchFn(meteredUrl, {
      method: 'GET',
      headers: { Accept: 'application/json' },
      signal: AbortSignal.timeout(5000)
    });
    if (!resp.ok) {
      throw new Error(`Metered API returned HTTP ${resp.status}`);
    }
    const json = await resp.json();
    const rawList = Array.isArray(json) ? json : Array.isArray(json?.iceServers) ? json.iceServers : [];
    const cleaned = sanitizeIceServers(rawList);
    if (cleaned.length === 0) {
      throw new Error('Metered API returned empty iceServers list');
    }
    const hasTurn = cleaned.some((s) =>
      Array.isArray(s.urls) && s.urls.some((u) => /^turns?:/i.test(u))
    );
    cachedTurnEntry = {
      iceServers: cleaned,
      turnEnabled: hasTurn,
      source: 'metered-open-relay',
      expiresAt: now + ICE_CACHE_TTL_MS
    };
    return {
      iceServers: cleaned,
      turnEnabled: hasTurn,
      source: 'metered-open-relay',
      cached: false
    };
  } catch (err) {
    console.warn('[CALLS_ICE] Metered TURN fetch failed, falling back to Google STUN:', err?.message || err);
    return {
      iceServers: FALLBACK_STUN_SERVERS,
      turnEnabled: false,
      source: 'stun-fallback',
      cached: false
    };
  }
}

function clearIceCacheForTest() {
  cachedTurnEntry = null;
}

function formatCallLogText(callType, status, durationSec = 0) {
  const label = callType === 'video' ? 'Video call' : 'Voice call';
  if (status === 'completed' && durationSec > 0) {
    const mins = Math.floor(durationSec / 60);
    const secs = Math.floor(durationSec % 60);
    return `${label} • ${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
  }
  if (status === 'missed') return `Missed ${callType === 'video' ? 'video' : 'voice'} call`;
  if (status === 'rejected') return `${label} declined`;
  if (status === 'busy') return `${label} • Busy`;
  if (status === 'cancelled') return `Cancelled ${callType === 'video' ? 'video' : 'voice'} call`;
  return label;
}

async function saveCallLogMessage({
  callId,
  chatId,
  callerId,
  calleeId,
  callType = 'voice',
  status = 'missed',
  durationSec = 0
}) {
  try {
    const cleanChatId = cleanString(chatId, 140);
    const cleanCallId = cleanString(callId, 100) || crypto.randomUUID();
    if (!cleanChatId || !callerId) return null;

    const clientMessageId = `call_${cleanCallId}`;
    const existing = await ChatMessage.findOne({ senderId: callerId, clientMessageId }).lean();
    if (existing) return existing;

    const thread = await ChatThread.findOne({ chatId: cleanChatId }).lean();
    if (!thread) return null;

    const caller = await User.findOne({ userId: callerId }).select('displayName name username').lean();
    const callerName = cleanString(caller?.displayName || caller?.name || caller?.username, 60, 'WeApp User');
    const safeType = callType === 'video' ? 'video' : 'voice';
    const safeStatus = ['completed', 'missed', 'rejected', 'busy', 'cancelled'].includes(status)
      ? status
      : 'missed';
    const safeDuration = Math.max(0, Math.floor(Number(durationSec) || 0));
    const text = formatCallLogText(safeType, safeStatus, safeDuration);
    const participantIds = Array.isArray(thread.participantIds) && thread.participantIds.length > 0
      ? thread.participantIds
      : [callerId, calleeId].filter(Boolean);

    const created = await ChatMessage.create({
      chatId: cleanChatId,
      participantIds,
      senderId: callerId,
      senderName: callerName,
      text,
      messageType: 'call',
      callMeta: {
        callId: cleanCallId,
        callType: safeType,
        status: safeStatus,
        durationSec: safeDuration
      },
      audioDurationSec: safeDuration,
      clientMessageId
    });

    await ChatThread.updateOne(
      { chatId: cleanChatId },
      {
        $set: {
          lastMessage: text,
          lastSenderId: callerId,
          lastMessageAt: created.createdAt || new Date()
        }
      }
    );

    const serialized = serializeEntity(created.toObject());
    emitToChat(cleanChatId, participantIds, 'chat:message', {
      chatId: cleanChatId,
      conversationId: cleanChatId,
      ...serialized
    });
    return serialized;
  } catch (err) {
    if (err?.code === 11000) return null;
    console.warn('[CALL_LOG] Failed saving call log:', err?.message || err);
    return null;
  }
}

router.get('/ice-servers', requireAuth, iceLimiter, async (_req, res, next) => {
  try {
    const result = await fetchIceServers();
    return res.json(result);
  } catch (err) {
    return next(err);
  }
});

// Fallback HTTP invite trigger for callers whose Socket.IO momentarily dropped
router.post('/invite', requireAuth, iceLimiter, async (req, res, next) => {
  try {
    const targetUserId = cleanString(req.body?.targetUserId, 100);
    const chatId = cleanString(req.body?.chatId, 140);
    const callId = cleanString(req.body?.callId, 100) || crypto.randomUUID();
    const callType = req.body?.callType === 'video' ? 'video' : 'voice';
    if (!targetUserId || !chatId) {
      return res.status(400).json({ error: 'targetUserId and chatId are required.' });
    }
    if (await areUsersBlocked(req.userId, targetUserId)) {
      return res.status(403).json({ error: 'Cannot call this user.' });
    }
    const caller = await User.findOne({ userId: req.userId }).select('displayName name username photoUrl photoURL').lean();
    const callerName = cleanString(caller?.displayName || caller?.name || caller?.username, 60, 'WeApp User');
    const callerPhoto = cleanString(caller?.photoUrl || caller?.photoURL, 1500, '');

    await sendIncomingCallPush({
      receiverId: targetUserId,
      callerId: req.userId,
      callerName,
      callerPhoto,
      chatId,
      callId,
      callType
    });
    emitToUser(targetUserId, 'call:invite', {
      callId,
      chatId,
      callType,
      callerId: req.userId,
      callerName,
      callerPhoto,
      sentAt: Date.now()
    });
    return res.json({ ok: true, callId });
  } catch (err) {
    return next(err);
  }
});

// Allows declining a call straight from the Android notification action button even when app UI is closed
router.post('/reject', requireAuth, async (req, res, next) => {
  try {
    const targetUserId = cleanString(req.body?.targetUserId, 100);
    const callId = cleanString(req.body?.callId, 100);
    const chatId = cleanString(req.body?.chatId, 140);
    const callType = req.body?.callType === 'video' ? 'video' : 'voice';
    if (!callId || !targetUserId) {
      return res.status(400).json({ error: 'callId and targetUserId are required.' });
    }
    emitToUser(targetUserId, 'call:reject', {
      callId,
      chatId,
      fromUserId: req.userId,
      reason: 'rejected'
    });
    await saveCallLogMessage({
      callId,
      chatId,
      callerId: targetUserId,
      calleeId: req.userId,
      callType,
      status: 'rejected',
      durationSec: 0
    });
    sendCallEndedPush({ receiverId: req.userId, callId, reason: 'rejected' }).catch(() => {});
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/log', requireAuth, async (req, res, next) => {
  try {
    const callId = cleanString(req.body?.callId, 100);
    const chatId = cleanString(req.body?.chatId, 140);
    const peerUserId = cleanString(req.body?.peerUserId, 100);
    const callType = req.body?.callType === 'video' ? 'video' : 'voice';
    const status = cleanString(req.body?.status, 24, 'completed');
    const durationSec = Math.max(0, Math.floor(Number(req.body?.durationSec) || 0));
    if (!chatId || !callId) {
      return res.status(400).json({ error: 'chatId and callId are required.' });
    }
    const thread = await ChatThread.findOne({ chatId, participantIds: req.userId }).lean();
    if (!thread) return res.status(403).json({ error: 'Not authorized for this chat.' });

    const saved = await saveCallLogMessage({
      callId,
      chatId,
      callerId: req.userId,
      calleeId: peerUserId,
      callType,
      status,
      durationSec
    });
    return res.json({ ok: true, message: saved });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
module.exports.fetchIceServers = fetchIceServers;
module.exports.sanitizeIceServers = sanitizeIceServers;
module.exports.clearIceCacheForTest = clearIceCacheForTest;
module.exports.saveCallLogMessage = saveCallLogMessage;
module.exports.formatCallLogText = formatCallLogText;
module.exports.FALLBACK_STUN_SERVERS = FALLBACK_STUN_SERVERS;
