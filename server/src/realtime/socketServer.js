const { Server } = require('socket.io');
const { authenticateTokenString } = require('../middleware/auth');
const { cleanString, cleanBoolean } = require('../middleware/sanitize');
const { ChatThread, LiveRoom, User, Presence } = require('../models');
const { areUsersBlocked, getBlockedUserIdsFor } = require('../utils/blocks');
const { canView, getFriendIdsFor } = require('../utils/privacy');

let ioInstance = null;
const onlineSocketsByUser = new Map();
const activeChatBySocket = new Map();
const activeCallsById = new Map(); // callId -> { callId, chatId, callerId, calleeId, callType, status, startedAt, connectedAt, timeoutHandle }
const activeCallIdByUser = new Map(); // userId -> callId
const CALL_RING_TIMEOUT_MS = 45 * 1000;

function clearActiveCall(callId) {
  const session = activeCallsById.get(callId);
  if (!session) return null;
  if (session.timeoutHandle) {
    clearTimeout(session.timeoutHandle);
    session.timeoutHandle = null;
  }
  activeCallsById.delete(callId);
  if (activeCallIdByUser.get(session.callerId) === callId) activeCallIdByUser.delete(session.callerId);
  if (activeCallIdByUser.get(session.calleeId) === callId) activeCallIdByUser.delete(session.calleeId);
  return session;
}

function isUserOnline(userId) {
  if (!userId) return false;
  const set = onlineSocketsByUser.get(String(userId));
  return Boolean(set && set.size > 0);
}

function isUserViewingChat(userId, chatId) {
  if (!userId || !chatId) return false;
  const set = onlineSocketsByUser.get(String(userId));
  if (!set || set.size === 0) return false;
  const target = String(chatId);
  for (const socketId of set) {
    if (activeChatBySocket.get(socketId) === target) return true;
  }
  return false;
}

function getOnlineUserIds() {
  return Array.from(onlineSocketsByUser.keys()).filter((uid) => {
    const s = onlineSocketsByUser.get(uid);
    return s && s.size > 0;
  });
}

function buildSocketAllowedOrigins() {
  const configured = (process.env.CORS_ORIGIN || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);
  return function corsOriginValidator(origin, callback) {
    if (!origin) return callback(null, true);
    if (configured.includes(origin)) return callback(null, true);
    return callback(new Error('Origin not allowed by Socket.IO CORS policy'));
  };
}

function getUserRoomNames(userId, firebaseUid = '') {
  const rooms = [];
  if (userId) rooms.push(`user:${userId}`);
  if (firebaseUid && firebaseUid !== userId) rooms.push(`user:${firebaseUid}`);
  return rooms;
}

function attachSocketServer(httpServer) {
  const io = new Server(httpServer, {
    path: '/socket.io/',
    cors: {
      origin: buildSocketAllowedOrigins(),
      methods: ['GET', 'POST'],
      credentials: false
    },
    pingInterval: 25000,
    pingTimeout: 20000,
    maxHttpBufferSize: 1e6
  });

  io.use(async (socket, next) => {
    try {
      const authToken =
        (socket.handshake.auth && socket.handshake.auth.token) ||
        socket.handshake.headers?.authorization ||
        socket.handshake.query?.token ||
        '';
      const result = await authenticateTokenString(String(authToken || ''));
      if (!result.ok) {
        return next(new Error(result.error || 'Unauthorized socket connection'));
      }
      socket.data.user = result.user;
      socket.data.userId = result.userId;
      socket.data.firebaseUid = result.user.firebaseUid || '';
      return next();
    } catch (err) {
      return next(new Error('Socket authentication error'));
    }
  });

  async function emitPresenceToAllowedUsers(targetUserId, payload) {
    if (!targetUserId) return;
    try {
      const [blockedIds, friendIds, owner] = await Promise.all([
        getBlockedUserIdsFor(targetUserId),
        getFriendIdsFor(targetUserId),
        User.findOne({ userId: targetUserId }).select('userId privacyLastSeen').lean()
      ]);
      if (!owner) return;
      const candidateIds = Array.from(onlineSocketsByUser.keys()).filter((otherUid) => {
        if (!otherUid || otherUid === targetUserId || blockedIds.has(otherUid)) return false;
        const sockets = onlineSocketsByUser.get(otherUid);
        return Boolean(sockets && sockets.size > 0);
      });
      if (candidateIds.length === 0) return;

      const viewers = await User.find({ userId: { $in: candidateIds } }).select('userId privacyLastSeen').lean();
      const viewerMap = new Map(viewers.map((u) => [u.userId, u]));
      const recipients = [];
      for (const otherUid of candidateIds) {
        const viewer = viewerMap.get(otherUid);
        if (!viewer) continue;
        const allowed = await canView(otherUid, targetUserId, 'lastSeen', {
          owner,
          viewer,
          isFriend: friendIds.has(otherUid),
          skipBlockCheck: true
        });
        if (allowed) recipients.push(`user:${otherUid}`);
      }
      if (recipients.length === 0) return;
      let emitter = io;
      for (const room of recipients) {
        emitter = emitter.to(room);
      }
      emitter.emit('user:presence', payload);
    } catch (_) {
      // Fail closed: never broadcast presence globally if privacy lookup fails
    }
  }

  io.on('connection', (socket) => {
    const uid = socket.data.userId;
    const fbUid = socket.data.firebaseUid;
    for (const room of getUserRoomNames(uid, fbUid)) {
      socket.join(room);
    }

    if (uid) {
      const existing = onlineSocketsByUser.get(uid) || new Set();
      const wasOffline = existing.size === 0;
      existing.add(socket.id);
      onlineSocketsByUser.set(uid, existing);
      if (wasOffline) {
        const now = new Date();
        User.updateOne({ userId: uid }, { $set: { lastSeenAt: now } }).catch(() => {});
        if (Presence && typeof Presence.updateOne === 'function') {
          Presence.updateOne({ userId: uid }, { $set: { isOnline: true, lastSeenAt: now } }, { upsert: true }).catch(() => {});
        }
        emitPresenceToAllowedUsers(uid, {
          userId: uid,
          isOnline: true,
          lastSeenAt: now.getTime()
        });
      }
    }

    socket.on('disconnect', () => {
      activeChatBySocket.delete(socket.id);
      if (!uid) return;
      const set = onlineSocketsByUser.get(uid);
      if (set) {
        set.delete(socket.id);
        if (set.size === 0) {
          onlineSocketsByUser.delete(uid);
          const now = new Date();
          User.updateOne({ userId: uid }, { $set: { lastSeenAt: now } }).catch(() => {});
          if (Presence && typeof Presence.updateOne === 'function') {
            Presence.updateOne({ userId: uid }, { $set: { isOnline: false, lastSeenAt: now, activeChatId: '' } }, { upsert: true }).catch(() => {});
          }
          emitPresenceToAllowedUsers(uid, {
            userId: uid,
            isOnline: false,
            lastSeenAt: now.getTime()
          });
          // Clean up any active call owned by this disconnected user (after a short grace window)
          const activeCallId = activeCallIdByUser.get(uid);
          if (activeCallId) {
            setTimeout(async () => {
              if (isUserOnline(uid)) return;
              const session = activeCallsById.get(activeCallId);
              if (!session) return;
              if (session.status !== 'connected') return;
              const ended = clearActiveCall(activeCallId);
              if (!ended) return;
              const peerId = ended.callerId === uid ? ended.calleeId : ended.callerId;
              const durationSec = ended.connectedAt
                ? Math.max(0, Math.floor((Date.now() - ended.connectedAt) / 1000))
                : 0;
              emitToUser(peerId, 'call:end', {
                callId: ended.callId,
                chatId: ended.chatId,
                fromUserId: uid,
                reason: 'disconnected',
                durationSec
              });
              try {
                const { saveCallLogMessage } = require('../routes/calls');
                await saveCallLogMessage({
                  callId: ended.callId,
                  chatId: ended.chatId,
                  callerId: ended.callerId,
                  calleeId: ended.calleeId,
                  callType: ended.callType,
                  status: 'completed',
                  durationSec
                });
              } catch (_) {}
            }, 6000);
          }
        }
      }
    });

    socket.emit('socket:ready', {
      userId: uid,
      connectedAtMillis: Date.now()
    });

    socket.on('chat:join', async (payload = {}, ack) => {
      try {
        const chatId = cleanString(payload?.chatId, 140);
        if (!chatId) return ack?.({ ok: false, error: 'chatId required' });
        const thread = await ChatThread.findOne({ chatId, participantIds: uid }).select('chatId participantIds isGroup').lean();
        if (!thread) return ack?.({ ok: false, error: 'Not authorized for chat room' });
        if (!thread.isGroup) {
          const peerId = (thread.participantIds || []).find((id) => id !== uid);
          if (peerId && (await areUsersBlocked(uid, peerId))) {
            return ack?.({ ok: false, error: 'Chat unavailable due to block settings' });
          }
        }
        await socket.join(`chat:${chatId}`);
        activeChatBySocket.set(socket.id, chatId);
        return ack?.({ ok: true, chatId });
      } catch (_) {
        return ack?.({ ok: false, error: 'Unable to join chat room' });
      }
    });

    socket.on('chat:leave', async (payload = {}) => {
      const chatId = cleanString(payload?.chatId, 140);
      if (!chatId || activeChatBySocket.get(socket.id) === chatId) {
        activeChatBySocket.delete(socket.id);
      }
      if (chatId) await socket.leave(`chat:${chatId}`);
    });

    socket.on('chat:typing', async (payload = {}) => {
      try {
        const chatId = cleanString(payload?.chatId, 140);
        const typing = cleanBoolean(payload?.typing, false);
        if (!chatId) return;
        const thread = await ChatThread.findOne({ chatId, participantIds: uid }).select('participantIds').lean();
        if (!thread) return;
        const op = typing
          ? { $addToSet: { typingUserIds: uid } }
          : { $pull: { typingUserIds: uid } };
        await ChatThread.updateOne({ chatId }, op);
        emitToChat(chatId, thread.participantIds, 'chat:typing', {
          chatId,
          userId: uid,
          typing,
          timestampMillis: Date.now()
        });
      } catch (_) {
        // Ignore transient typing errors
      }
    });

    socket.on('live:join', async (payload = {}, ack) => {
      try {
        const roomId = cleanString(payload?.roomId, 64);
        if (!roomId) return ack?.({ ok: false, error: 'roomId required' });
        const room = await LiveRoom.findById(roomId).select('hostId').lean().catch(() => null);
        if (room && (await areUsersBlocked(uid, room.hostId))) {
          return ack?.({ ok: false, error: 'Blocked from this live room' });
        }
        await socket.join(`live:${roomId}`);
        return ack?.({ ok: true, roomId });
      } catch (_) {
        return ack?.({ ok: false, error: 'Unable to join live room' });
      }
    });

    socket.on('live:leave', async (payload = {}) => {
      const roomId = cleanString(payload?.roomId, 64);
      if (roomId) await socket.leave(`live:${roomId}`);
    });

    // --- Real-time WebRTC Voice & Video Call Signaling ---

    socket.on('call:invite', async (payload = {}, ack) => {
      try {
        const targetUserId = cleanString(payload?.targetUserId, 100);
        const chatId = cleanString(payload?.chatId, 140);
        const callId = cleanString(payload?.callId, 100) || require('crypto').randomUUID();
        const callType = payload?.callType === 'video' ? 'video' : 'voice';

        if (!uid || !targetUserId || !chatId) {
          return ack?.({ ok: false, error: 'Missing targetUserId or chatId.' });
        }
        if (targetUserId === uid) {
          return ack?.({ ok: false, error: 'Cannot call yourself.' });
        }
        if (await areUsersBlocked(uid, targetUserId)) {
          return ack?.({ ok: false, error: 'Unable to call this user due to block settings.' });
        }

        // Reject if either side is already on another active call
        const calleeBusyCallId = activeCallIdByUser.get(targetUserId);
        if (calleeBusyCallId && calleeBusyCallId !== callId && activeCallsById.has(calleeBusyCallId)) {
          socket.emit('call:busy', { callId, chatId, fromUserId: targetUserId });
          try {
            const { saveCallLogMessage } = require('../routes/calls');
            await saveCallLogMessage({
              callId,
              chatId,
              callerId: uid,
              calleeId: targetUserId,
              callType,
              status: 'busy',
              durationSec: 0
            });
          } catch (_) {}
          return ack?.({ ok: false, busy: true });
        }

        const callerDoc = await User.findOne({ userId: uid })
          .select('displayName name username photoUrl photoURL')
          .lean()
          .catch(() => null);
        const callerName = cleanString(
          callerDoc?.displayName || callerDoc?.name || callerDoc?.username || payload?.callerName,
          60,
          'WeApp User'
        );
        const callerPhoto = cleanString(
          callerDoc?.photoUrl || callerDoc?.photoURL || payload?.callerPhoto,
          1500,
          ''
        );

        const prevCallerCallId = activeCallIdByUser.get(uid);
        if (prevCallerCallId && prevCallerCallId !== callId) {
          clearActiveCall(prevCallerCallId);
        }

        const timeoutHandle = setTimeout(async () => {
          const current = activeCallsById.get(callId);
          if (!current || current.status === 'connected') return;
          clearActiveCall(callId);
          emitToUser([uid, targetUserId], 'call:end', {
            callId,
            chatId,
            fromUserId: uid,
            reason: 'missed',
            durationSec: 0
          });
          try {
            const { saveCallLogMessage } = require('../routes/calls');
            await saveCallLogMessage({
              callId,
              chatId,
              callerId: uid,
              calleeId: targetUserId,
              callType,
              status: 'missed',
              durationSec: 0
            });
          } catch (_) {}
          try {
            const { sendCallEndedPush } = require('../services/notificationService');
            sendCallEndedPush({ receiverId: targetUserId, callId, reason: 'missed' }).catch(() => {});
          } catch (_) {}
        }, CALL_RING_TIMEOUT_MS);
        if (typeof timeoutHandle.unref === 'function') timeoutHandle.unref();

        const session = {
          callId,
          chatId,
          callerId: uid,
          calleeId: targetUserId,
          callType,
          status: 'ringing',
          startedAt: Date.now(),
          connectedAt: 0,
          timeoutHandle
        };
        activeCallsById.set(callId, session);
        activeCallIdByUser.set(uid, callId);
        activeCallIdByUser.set(targetUserId, callId);

        const invitePayload = {
          callId,
          chatId,
          callType,
          callerId: uid,
          callerName,
          callerPhoto,
          targetUserId,
          sentAt: Date.now()
        };
        emitToUser(targetUserId, 'call:invite', invitePayload);

        // Always send high-priority FCM data push so killed/backgrounded devices wake and ring
        try {
          const { sendIncomingCallPush } = require('../services/notificationService');
          sendIncomingCallPush({
            receiverId: targetUserId,
            callerId: uid,
            callerName,
            callerPhoto,
            chatId,
            callId,
            callType
          }).catch(() => {});
        } catch (_) {}

        return ack?.({ ok: true, callId, calleeOnline: isUserOnline(targetUserId) });
      } catch (err) {
        console.warn('[CALL_SOCKET] invite error:', err?.message || err);
        return ack?.({ ok: false, error: 'Failed to place call.' });
      }
    });

    socket.on('call:ringing', (payload = {}) => {
      const callId = cleanString(payload?.callId, 100);
      const targetUserId = cleanString(payload?.targetUserId, 100);
      if (!callId || !targetUserId) return;
      emitToUser(targetUserId, 'call:ringing', {
        callId,
        chatId: cleanString(payload?.chatId, 140),
        fromUserId: uid
      });
    });

    socket.on('call:accept', (payload = {}) => {
      const callId = cleanString(payload?.callId, 100);
      const targetUserId = cleanString(payload?.targetUserId, 100);
      if (!callId) return;
      const session = activeCallsById.get(callId);
      if (session) {
        if (session.callerId !== uid && session.calleeId !== uid) return;
        if (session.timeoutHandle) {
          clearTimeout(session.timeoutHandle);
          session.timeoutHandle = null;
        }
        session.status = 'connected';
        session.connectedAt = Date.now();
        const peerId = session.callerId === uid ? session.calleeId : session.callerId;
        emitToUser(peerId, 'call:accept', {
          callId,
          chatId: session.chatId,
          callType: session.callType,
          fromUserId: uid
        });
      } else if (targetUserId) {
        emitToUser(targetUserId, 'call:accept', {
          callId,
          chatId: cleanString(payload?.chatId, 140),
          callType: payload?.callType === 'video' ? 'video' : 'voice',
          fromUserId: uid
        });
      }
    });

    socket.on('call:reject', async (payload = {}) => {
      const callId = cleanString(payload?.callId, 100);
      const targetUserId = cleanString(payload?.targetUserId, 100);
      if (!callId) return;
      const session = clearActiveCall(callId);
      const peerId = session ? (session.callerId === uid ? session.calleeId : session.callerId) : targetUserId;
      const chatId = session?.chatId || cleanString(payload?.chatId, 140);
      const callType = session?.callType || (payload?.callType === 'video' ? 'video' : 'voice');
      const callerId = session?.callerId || peerId;
      const calleeId = session?.calleeId || uid;
      if (peerId) {
        emitToUser(peerId, 'call:reject', {
          callId,
          chatId,
          fromUserId: uid,
          reason: 'rejected'
        });
      }
      try {
        const { saveCallLogMessage } = require('../routes/calls');
        await saveCallLogMessage({
          callId,
          chatId,
          callerId,
          calleeId,
          callType,
          status: 'rejected',
          durationSec: 0
        });
      } catch (_) {}
      try {
        const { sendCallEndedPush } = require('../services/notificationService');
        sendCallEndedPush({ receiverId: calleeId, callId, reason: 'rejected' }).catch(() => {});
      } catch (_) {}
    });

    socket.on('call:busy', async (payload = {}) => {
      const callId = cleanString(payload?.callId, 100);
      const targetUserId = cleanString(payload?.targetUserId, 100);
      if (!callId) return;
      const session = clearActiveCall(callId);
      const peerId = session ? (session.callerId === uid ? session.calleeId : session.callerId) : targetUserId;
      if (peerId) {
        emitToUser(peerId, 'call:busy', { callId, chatId: session?.chatId || cleanString(payload?.chatId, 140), fromUserId: uid });
      }
    });

    socket.on('call:end', async (payload = {}) => {
      const callId = cleanString(payload?.callId, 100);
      const targetUserId = cleanString(payload?.targetUserId, 100);
      const rawReason = cleanString(payload?.reason, 24, 'ended');
      if (!callId) return;

      const session = clearActiveCall(callId);
      const peerId = session ? (session.callerId === uid ? session.calleeId : session.callerId) : targetUserId;
      const chatId = session?.chatId || cleanString(payload?.chatId, 140);
      const callType = session?.callType || (payload?.callType === 'video' ? 'video' : 'voice');
      const callerId = session?.callerId || uid;
      const calleeId = session?.calleeId || peerId;
      const serverDuration = session?.connectedAt
        ? Math.max(0, Math.floor((Date.now() - session.connectedAt) / 1000))
        : 0;
      const clientDuration = Math.max(0, Math.floor(Number(payload?.durationSec) || 0));
      const durationSec = serverDuration > 0 ? serverDuration : clientDuration;
      const wasConnected = Boolean(session?.connectedAt) || durationSec > 0;
      const finalStatus = wasConnected
        ? 'completed'
        : rawReason === 'missed'
          ? 'missed'
          : rawReason === 'rejected'
            ? 'rejected'
            : rawReason === 'busy'
              ? 'busy'
              : 'missed';

      if (peerId) {
        emitToUser(peerId, 'call:end', {
          callId,
          chatId,
          fromUserId: uid,
          reason: wasConnected ? 'ended' : finalStatus,
          durationSec
        });
      }
      if (chatId) {
        try {
          const { saveCallLogMessage } = require('../routes/calls');
          await saveCallLogMessage({
            callId,
            chatId,
            callerId,
            calleeId,
            callType,
            status: finalStatus,
            durationSec
          });
        } catch (_) {}
      }
      try {
        const { sendCallEndedPush } = require('../services/notificationService');
        if (calleeId) sendCallEndedPush({ receiverId: calleeId, callId, reason: finalStatus }).catch(() => {});
      } catch (_) {}
    });

    const relayWebRtcEvent = (eventName, payload = {}) => {
      const callId = cleanString(payload?.callId, 100);
      const targetUserId = cleanString(payload?.targetUserId, 100);
      if (!callId || !targetUserId) return;
      const session = activeCallsById.get(callId);
      if (session && session.callerId !== uid && session.calleeId !== uid) return;
      emitToUser(targetUserId, eventName, {
        ...payload,
        callId,
        fromUserId: uid
      });
    };

    socket.on('webrtc:offer', (payload = {}) => relayWebRtcEvent('webrtc:offer', payload));
    socket.on('webrtc:answer', (payload = {}) => relayWebRtcEvent('webrtc:answer', payload));
    socket.on('webrtc:ice-candidate', (payload = {}) => relayWebRtcEvent('webrtc:ice-candidate', payload));
  });

  ioInstance = io;
  return io;
}

function getIo() {
  return ioInstance;
}

function emitToUser(targetUserIds, eventName, payload) {
  if (!ioInstance) return false;
  const ids = Array.isArray(targetUserIds) ? targetUserIds : [targetUserIds];
  const rooms = Array.from(new Set(ids.filter((id) => typeof id === 'string' && id.trim()).map((id) => `user:${id.trim()}`)));
  if (rooms.length === 0) return false;
  let emitter = ioInstance;
  for (const room of rooms) {
    emitter = emitter.to(room);
  }
  emitter.emit(eventName, payload);
  return true;
}

function emitToChat(chatId, participantIds, eventName, payload) {
  if (!ioInstance) return false;
  const rooms = new Set();
  if (chatId) rooms.add(`chat:${chatId}`);
  if (Array.isArray(participantIds)) {
    for (const pid of participantIds) {
      if (typeof pid === 'string' && pid.trim()) {
        rooms.add(`user:${pid.trim()}`);
      }
    }
  }
  if (rooms.size === 0) return false;
  let emitter = ioInstance;
  for (const room of rooms) {
    emitter = emitter.to(room);
  }
  emitter.emit(eventName, payload);
  return true;
}

function emitToLiveRoom(roomId, eventName, payload) {
  if (!ioInstance || !roomId) return false;
  ioInstance.to(`live:${roomId}`).emit(eventName, payload);
  return true;
}

function emitBroadcast(eventName, payload) {
  if (!ioInstance) return false;
  ioInstance.emit(eventName, payload);
  return true;
}

module.exports = {
  attachSocketServer,
  getIo,
  isUserOnline,
  isUserViewingChat,
  getOnlineUserIds,
  emitToUser,
  emitToChat,
  emitToLiveRoom,
  emitBroadcast
};
