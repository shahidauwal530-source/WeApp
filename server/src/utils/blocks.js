const { User, SafetyListEntry } = require('../models');

/**
 * Returns a Set of all userIds/firebaseUids where either `userId` blocked them OR they blocked `userId`.
 */
async function getBlockedUserIdsFor(userId) {
  if (!userId) return new Set();
  const [entries, caller, reverseBlockers] = await Promise.all([
    SafetyListEntry.find({
      listType: 'blocked',
      $or: [{ userId }, { targetUserId: userId }]
    })
      .select('userId targetUserId')
      .lean(),
    User.findOne({ $or: [{ userId }, { firebaseUid: userId }] })
      .select('blockedUsers')
      .lean(),
    User.find({ blockedUsers: userId })
      .select('userId firebaseUid')
      .lean()
  ]);

  const blocked = new Set();
  for (const entry of entries) {
    if (entry.userId === userId && entry.targetUserId) {
      blocked.add(entry.targetUserId);
    } else if (entry.targetUserId === userId && entry.userId) {
      blocked.add(entry.userId);
    }
  }
  if (caller && Array.isArray(caller.blockedUsers)) {
    for (const id of caller.blockedUsers) {
      if (id) blocked.add(id);
    }
  }
  for (const u of reverseBlockers) {
    if (u.userId) blocked.add(u.userId);
    if (u.firebaseUid) blocked.add(u.firebaseUid);
  }
  return blocked;
}

/**
 * Returns a Set of userIds/firebaseUids that should be excluded from feeds (blocked both ways + caller's muted users).
 */
async function getBlockedAndMutedUserIdsFor(userId) {
  if (!userId) return new Set();
  const [blocked, safetyMuted, caller] = await Promise.all([
    getBlockedUserIdsFor(userId),
    SafetyListEntry.find({ userId, listType: 'muted' }).select('targetUserId').lean(),
    User.findOne({ $or: [{ userId }, { firebaseUid: userId }] }).select('mutedUsers').lean()
  ]);
  for (const m of safetyMuted) {
    if (m.targetUserId) blocked.add(m.targetUserId);
  }
  if (caller && Array.isArray(caller.mutedUsers)) {
    for (const id of caller.mutedUsers) {
      if (id) blocked.add(id);
    }
  }
  return blocked;
}

/**
 * Checks whether either userA or userB has blocked the other.
 */
async function areUsersBlocked(userA, userB) {
  if (!userA || !userB || userA === userB) return false;
  const [safetyHit, userHit] = await Promise.all([
    SafetyListEntry.exists({
      listType: 'blocked',
      $or: [
        { userId: userA, targetUserId: userB },
        { userId: userB, targetUserId: userA }
      ]
    }),
    User.exists({
      $or: [
        { $or: [{ userId: userA }, { firebaseUid: userA }], blockedUsers: userB },
        { $or: [{ userId: userB }, { firebaseUid: userB }], blockedUsers: userA }
      ]
    })
  ]);
  return Boolean(safetyHit || userHit);
}

module.exports = {
  getBlockedUserIdsFor,
  getBlockedAndMutedUserIdsFor,
  areUsersBlocked
};
