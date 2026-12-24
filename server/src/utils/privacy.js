const { User, UserFollow, Friendship, FriendRequest } = require('../models');
const { areUsersBlocked } = require('./blocks');

function buildPairKey(a, b) {
  return [String(a || ''), String(b || '')].sort().join('::');
}

function normalizePostPrivacy(raw) {
  const val = String(raw || '').trim().toLowerCase();
  if (val === 'friends of friends' || val === 'fof') return 'Friends of Friends';
  if (val === 'friends only' || val === 'friends') return 'Friends Only';
  if (val === 'only me' || val === 'private') return 'Only Me';
  return 'Public';
}

function resolveUserPrivacyPosts(user) {
  const raw = user?.privacy?.whoCanSeePosts || user?.privacyPosts || 'Everyone';
  return normalizePostPrivacy(raw);
}

function resolveUserPrivacyMessage(user) {
  const raw = String(user?.privacy?.whoCanMessage || user?.privacyMessage || 'Everyone').trim();
  if (raw === 'No One' || raw === 'Friends' || raw === 'Everyone') return raw;
  return 'Everyone';
}

function resolveUserPrivacyFollow(user) {
  const raw = String(user?.privacyFollow || 'Everyone').trim();
  if (raw === 'Friends of Friends' || raw === 'Everyone') return raw;
  return 'Everyone';
}

function resolveUserPrivacyFriends(user) {
  const raw = String(user?.privacyFriends || 'Everyone').trim();
  if (raw === 'Only Me' || raw === 'Friends' || raw === 'Everyone') return raw;
  return 'Everyone';
}

async function getFriendIdsFor(userId) {
  const friendIds = new Set();
  if (!userId) return friendIds;
  const rows = await Friendship.find({ userIds: userId }).select('userIds').lean();
  for (const fs of rows) {
    for (const id of fs.userIds || []) {
      if (id && id !== userId) friendIds.add(id);
    }
  }
  return friendIds;
}

async function areUsersFriends(userA, userB) {
  if (!userA || !userB || userA === userB) return false;
  const exists = await Friendship.exists({ pairKey: buildPairKey(userA, userB) });
  return Boolean(exists);
}

async function getFriendsOfFriendsIdsFor(userId, directFriendIds = null) {
  const fofIds = new Set();
  if (!userId) return fofIds;
  const direct = directFriendIds || (await getFriendIdsFor(userId));
  if (!direct || direct.size === 0) return fofIds;
  const rows = await Friendship.find({ userIds: { $in: Array.from(direct) } })
    .select('userIds')
    .limit(2000)
    .lean();
  for (const fs of rows) {
    for (const id of fs.userIds || []) {
      if (id && id !== userId && !direct.has(id)) {
        fofIds.add(id);
      }
    }
  }
  return fofIds;
}

async function hasMutualFriend(userA, userB, friendIdsA = null) {
  if (!userA || !userB || userA === userB) return false;
  const [setA, setB] = await Promise.all([
    friendIdsA ? Promise.resolve(friendIdsA) : getFriendIdsFor(userA),
    getFriendIdsFor(userB)
  ]);
  if (!setA || setA.size === 0 || !setB || setB.size === 0) return false;
  for (const id of setA) {
    if (setB.has(id)) return true;
  }
  return false;
}

function canViewPostByPrivacy(post, viewerId, friendIds = new Set(), friendsOfFriendsIds = new Set()) {
  if (!post || post.isDeleted) return false;
  if (post.authorId === viewerId) return true;
  if (post.moderationStatus && post.moderationStatus !== 'active') return false;
  if (post.visibility && post.visibility !== 'public') return false;

  const privacy = normalizePostPrivacy(post.privacy || post.postPrivacy || 'Public');
  if (privacy === 'Only Me') return false;
  if (privacy === 'Friends Only') return friendIds.has(post.authorId);
  if (privacy === 'Friends of Friends') {
    return friendIds.has(post.authorId) || friendsOfFriendsIds.has(post.authorId);
  }
  return true;
}

async function canViewerAccessPost(post, viewerId) {
  if (!post || post.isDeleted) return { allowed: false, reason: 'Post not found.' };
  if (post.authorId === viewerId) return { allowed: true };
  if (post.moderationStatus && post.moderationStatus !== 'active') {
    return { allowed: false, reason: 'Post unavailable.' };
  }
  if (post.visibility && post.visibility !== 'public') {
    return { allowed: false, reason: 'Post unavailable.' };
  }
  if (await areUsersBlocked(viewerId, post.authorId)) {
    return { allowed: false, reason: 'Cannot access content from a blocked user.' };
  }
  const privacy = normalizePostPrivacy(post.privacy || post.postPrivacy || 'Public');
  if (privacy === 'Only Me') {
    return { allowed: false, reason: 'This post is private.' };
  }
  if (privacy === 'Friends Only') {
    const friends = await areUsersFriends(viewerId, post.authorId);
    if (!friends) return { allowed: false, reason: 'This post is only visible to friends.' };
    return { allowed: true };
  }
  if (privacy === 'Friends of Friends') {
    const friends = await areUsersFriends(viewerId, post.authorId);
    if (friends) return { allowed: true };
    const mutual = await hasMutualFriend(viewerId, post.authorId);
    if (!mutual) {
      return { allowed: false, reason: 'This post is only visible to friends of friends.' };
    }
    return { allowed: true };
  }
  return { allowed: true };
}

async function canMessageUser(senderId, targetUser, options = {}) {
  if (!senderId || !targetUser) return { allowed: false, reason: 'User not found.' };
  const targetId = targetUser.userId || targetUser.id;
  if (senderId === targetId) return { allowed: true };

  if (!options.skipBlockCheck && (await areUsersBlocked(senderId, targetId))) {
    return { allowed: false, reason: 'Cannot message a blocked user.' };
  }

  const setting = resolveUserPrivacyMessage(targetUser);
  if (setting === 'No One') {
    return { allowed: false, reason: 'This user is not accepting messages right now.' };
  }
  if (setting === 'Friends') {
    const isFriend = options.isFriend !== undefined
      ? Boolean(options.isFriend)
      : await areUsersFriends(senderId, targetId);
    if (!isFriend) {
      return { allowed: false, reason: 'Only friends can message this user.' };
    }
  }
  return { allowed: true };
}

async function canSendFriendRequestOrFollow(senderId, targetUser, options = {}) {
  if (!senderId || !targetUser) return { allowed: false, reason: 'User not found.' };
  const targetId = targetUser.userId || targetUser.id;
  if (senderId === targetId) return { allowed: false, reason: 'Cannot target yourself.' };

  if (!options.skipBlockCheck && (await areUsersBlocked(senderId, targetId))) {
    return { allowed: false, reason: 'Action blocked by safety settings.' };
  }

  const setting = resolveUserPrivacyFollow(targetUser);
  if (setting === 'Friends of Friends') {
    const isFriend = options.isFriend !== undefined
      ? Boolean(options.isFriend)
      : await areUsersFriends(senderId, targetId);
    if (isFriend) return { allowed: true };
    const mutual = options.hasMutual !== undefined
      ? Boolean(options.hasMutual)
      : await hasMutualFriend(senderId, targetId);
    if (!mutual) {
      return {
        allowed: false,
        reason: 'This user only accepts requests and follows from friends of friends.'
      };
    }
  }
  return { allowed: true };
}

async function canViewFriendsList(viewerId, targetUser, options = {}) {
  if (!viewerId || !targetUser) return false;
  const targetId = targetUser.userId || targetUser.id;
  if (viewerId === targetId) return true;
  if (!options.skipBlockCheck && (await areUsersBlocked(viewerId, targetId))) return false;

  const setting = resolveUserPrivacyFriends(targetUser);
  if (setting === 'Only Me') return false;
  if (setting === 'Friends') {
    return options.isFriend !== undefined
      ? Boolean(options.isFriend)
      : areUsersFriends(viewerId, targetId);
  }
  return true;
}

async function cleanupRelationshipsOnBlock(blockerId, targetUserId) {
  if (!blockerId || !targetUserId || blockerId === targetUserId) return;
  const pairKey = buildPairKey(blockerId, targetUserId);
  const [delFollowAB, delFollowBA] = await Promise.all([
    UserFollow.findOneAndDelete({ userId: blockerId, targetUserId }),
    UserFollow.findOneAndDelete({ userId: targetUserId, targetUserId: blockerId }),
    Friendship.deleteOne({ pairKey }),
    FriendRequest.deleteMany({
      $or: [
        { senderId: blockerId, receiverId: targetUserId },
        { senderId: targetUserId, receiverId: blockerId }
      ]
    })
  ]);

  const userUpdates = [
    User.updateOne(
      { userId: blockerId },
      {
        $addToSet: { blockedUsers: targetUserId },
        $pull: { mutedUsers: targetUserId, following: targetUserId, followers: targetUserId }
      }
    ),
    User.updateOne(
      { userId: targetUserId },
      {
        $pull: { following: blockerId, followers: blockerId }
      }
    )
  ];

  if (delFollowAB) {
    userUpdates.push(
      User.updateOne({ userId: blockerId, followingCount: { $gt: 0 } }, { $inc: { followingCount: -1 } }),
      User.updateOne({ userId: targetUserId, followersCount: { $gt: 0 } }, { $inc: { followersCount: -1 } })
    );
  }
  if (delFollowBA) {
    userUpdates.push(
      User.updateOne({ userId: targetUserId, followingCount: { $gt: 0 } }, { $inc: { followingCount: -1 } }),
      User.updateOne({ userId: blockerId, followersCount: { $gt: 0 } }, { $inc: { followersCount: -1 } })
    );
  }
  await Promise.all(userUpdates);
}

module.exports = {
  buildPairKey,
  normalizePostPrivacy,
  resolveUserPrivacyPosts,
  resolveUserPrivacyMessage,
  resolveUserPrivacyFollow,
  resolveUserPrivacyFriends,
  getFriendIdsFor,
  areUsersFriends,
  getFriendsOfFriendsIdsFor,
  hasMutualFriend,
  canViewPostByPrivacy,
  canViewerAccessPost,
  canMessageUser,
  canSendFriendRequestOrFollow,
  canViewFriendsList,
  cleanupRelationshipsOnBlock
};
