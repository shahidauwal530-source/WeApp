const { ChatThread, ChatMessage } = require('../models');
const { getBlockedUserIdsFor } = require('./blocks');
const { emitToUser } = require('../realtime/socketServer');

function toDateOrNull(value) {
  if (!value) return null;
  const d = value instanceof Date ? value : new Date(value);
  return Number.isFinite(d.getTime()) ? d : null;
}

function getMemberState(thread, userId) {
  const states = Array.isArray(thread?.memberStates) ? thread.memberStates : [];
  const found = states.find((s) => s && s.userId === userId);
  if (found) {
    return {
      userId,
      lastReadAt: toDateOrNull(found.lastReadAt),
      isMuted: Boolean(found.isMuted),
      isArchived: Boolean(found.isArchived),
      clearedAt: toDateOrNull(found.clearedAt)
    };
  }
  return {
    userId,
    lastReadAt: null,
    isMuted: false,
    isArchived: false,
    clearedAt: null
  };
}

function getEffectiveAfterDate(memberState) {
  const lastRead = toDateOrNull(memberState?.lastReadAt);
  const cleared = toDateOrNull(memberState?.clearedAt);
  if (lastRead && cleared) {
    return lastRead.getTime() >= cleared.getTime() ? lastRead : cleared;
  }
  return lastRead || cleared || null;
}

function buildUnreadQuery(chatId, userId, memberState) {
  const query = {
    chatId,
    senderId: { $ne: userId },
    messageType: { $ne: 'system' },
    deletedForEveryone: { $ne: true },
    deletedFor: { $ne: userId }
  };
  const after = getEffectiveAfterDate(memberState);
  if (after) {
    query.createdAt = { $gt: after };
  }
  return query;
}

async function computeUnreadCountForThread(thread, userId) {
  if (!thread || !thread.chatId || !userId) return 0;
  const state = getMemberState(thread, userId);
  return ChatMessage.countDocuments(buildUnreadQuery(thread.chatId, userId, state));
}

async function computeTotalUnreadForUser(userId, options = {}) {
  const blocked = options.blockedSet || (await getBlockedUserIdsFor(userId));
  const threads = options.threads || (await ChatThread.find({ participantIds: userId }).lean());
  let total = 0;
  for (const t of threads) {
    if (!t.isGroup) {
      const peer = (t.participantIds || []).find((p) => p !== userId);
      if (peer && blocked.has(peer)) continue;
    }
    const state = getMemberState(t, userId);
    if (state.isArchived) continue;
    const count = await computeUnreadCountForThread(t, userId);
    total += count;
  }
  return total;
}

async function upsertMemberState(chatId, userId, patch = {}) {
  if (!chatId || !userId) return null;

  const setFields = {};
  const newEntry = {
    userId,
    lastReadAt: null,
    isMuted: false,
    isArchived: false,
    clearedAt: null
  };

  if (Object.prototype.hasOwnProperty.call(patch, 'lastReadAt')) {
    setFields['memberStates.$[m].lastReadAt'] = patch.lastReadAt;
    newEntry.lastReadAt = patch.lastReadAt;
  }
  if (Object.prototype.hasOwnProperty.call(patch, 'isMuted')) {
    const val = Boolean(patch.isMuted);
    setFields['memberStates.$[m].isMuted'] = val;
    newEntry.isMuted = val;
  }
  if (Object.prototype.hasOwnProperty.call(patch, 'isArchived')) {
    const val = Boolean(patch.isArchived);
    setFields['memberStates.$[m].isArchived'] = val;
    newEntry.isArchived = val;
  }
  if (Object.prototype.hasOwnProperty.call(patch, 'clearedAt')) {
    setFields['memberStates.$[m].clearedAt'] = patch.clearedAt;
    newEntry.clearedAt = patch.clearedAt;
  }

  const updateExisting = () => {
    if (Object.keys(setFields).length === 0) {
      return ChatThread.findOne({ chatId, participantIds: userId, 'memberStates.userId': userId });
    }
    return ChatThread.findOneAndUpdate(
      { chatId, participantIds: userId, 'memberStates.userId': userId },
      { $set: setFields },
      { arrayFilters: [{ 'm.userId': userId }], returnDocument: 'after' }
    );
  };

  // 1) Fast atomic update when member state already exists
  const updated = await updateExisting();
  if (updated) return updated;

  // 2) Atomically push member state only if still absent (handles concurrent inserts)
  const pushed = await ChatThread.findOneAndUpdate(
    { chatId, participantIds: userId, 'memberStates.userId': { $ne: userId } },
    { $push: { memberStates: newEntry } },
    { returnDocument: 'after' }
  );
  if (pushed) return pushed;

  // 3) Race recovery: another concurrent request pushed the entry right before step 2
  return updateExisting();
}

async function unarchiveReceiversOnNewMessage(thread, senderId) {
  if (!thread) return;
  const list = Array.isArray(thread.memberStates) ? thread.memberStates : [];
  let changed = false;
  for (const pid of thread.participantIds || []) {
    if (pid === senderId) continue;
    const entry = list.find((s) => s.userId === pid);
    if (entry && entry.isArchived) {
      entry.isArchived = false;
      changed = true;
    }
  }
  if (changed) {
    thread.memberStates = list;
    thread.markModified('memberStates');
  }
}

async function emitUnreadCountsToParticipants(thread, options = {}) {
  if (!thread || !thread.chatId) return;
  const excludeSenderId = options.excludeUserId || '';
  const extraPayload = options.extraPayload || {};
  const lastMessageAtMs = toDateOrNull(thread.lastMessageAt)?.getTime() || toDateOrNull(thread.updatedAt)?.getTime() || Date.now();

  for (const pid of thread.participantIds || []) {
    if (!pid || pid === excludeSenderId) continue;
    try {
      const [unreadCount, totalUnreadCount] = await Promise.all([
        computeUnreadCountForThread(thread, pid),
        computeTotalUnreadForUser(pid)
      ]);
      emitToUser(pid, 'conversation:unread_updated', {
        conversationId: thread.chatId,
        chatId: thread.chatId,
        unreadCount,
        totalUnreadCount,
        lastMessage: thread.lastMessage || '',
        lastMessageAt: lastMessageAtMs,
        lastSenderId: thread.lastSenderId || '',
        isArchived: getMemberState(thread, pid).isArchived,
        isMuted: getMemberState(thread, pid).isMuted,
        ...extraPayload
      });
    } catch (_) {
      // Do not fail message send if realtime unread emit fails for a single member
    }
  }
}

module.exports = {
  toDateOrNull,
  getMemberState,
  getEffectiveAfterDate,
  computeUnreadCountForThread,
  computeTotalUnreadForUser,
  upsertMemberState,
  unarchiveReceiversOnNewMessage,
  emitUnreadCountsToParticipants
};
