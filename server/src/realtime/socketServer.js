const { Server } = require('socket.io');
const { authenticateTokenString } = require('../middleware/auth');
const { cleanString, cleanBoolean } = require('../middleware/sanitize');
const { ChatThread, LiveRoom, User, Presence } = require('../models');
const { areUsersBlocked, getBlockedUserIdsFor } = require('../utils/blocks');
const { canView, getFriendIdsFor } = require('../utils/privacy');

let ioInstance = null;
const onlineSocketsByUser = new Map();
const activeChatBySocket = new Map();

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
