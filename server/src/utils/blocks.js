const { SafetyListEntry } = require('../models');

/**
 * Returns a Set of all userIds where either `userId` blocked them OR they blocked `userId`.
 */
async function getBlockedUserIdsFor(userId) {
  if (!userId) return new Set();
  const entries = await SafetyListEntry.find({
    listType: 'blocked',
    $or: [{ userId }, { targetUserId: userId }]
  })
    .select('userId targetUserId')
    .lean();

  const blocked = new Set();
  for (const entry of entries) {
    if (entry.userId === userId && entry.targetUserId) {
      blocked.add(entry.targetUserId);
    } else if (entry.targetUserId === userId && entry.userId) {
      blocked.add(entry.userId);
    }
  }
  return blocked;
}

/**
 * Checks whether either userA or userB has blocked the other.
 */
async function areUsersBlocked(userA, userB) {
  if (!userA || !userB || userA === userB) return false;
  const hit = await SafetyListEntry.exists({
    listType: 'blocked',
    $or: [
      { userId: userA, targetUserId: userB },
      { userId: userB, targetUserId: userA }
    ]
  });
  return Boolean(hit);
}

module.exports = {
  getBlockedUserIdsFor,
  areUsersBlocked
};
