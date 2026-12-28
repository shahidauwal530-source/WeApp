const express = require('express');
const {
  User,
  FriendRequest,
  Friendship,
  serializeEntity
} = require('../models');
const { requireAuth } = require('../middleware/auth');
const { cleanString } = require('../middleware/sanitize');
const { getBlockedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const { canSendFriendRequestOrFollow } = require('../utils/privacy');
const { notifyUser } = require('../services/notificationService');

const router = express.Router();

function buildPairKey(a, b) {
  return [a, b].sort().join('::');
}

router.get('/state', requireAuth, async (req, res, next) => {
  try {
    const blocked = await getBlockedUserIdsFor(req.userId);
    const [friendships, incomingDocs, outgoingDocs, allFriendships] = await Promise.all([
      Friendship.find({ userIds: req.userId }).lean(),
      FriendRequest.find({ receiverId: req.userId, status: 'pending' }).sort({ createdAt: -1 }).lean(),
      FriendRequest.find({ senderId: req.userId, status: 'pending' }).lean(),
      Friendship.find({}).select('userIds').limit(1000).lean()
    ]);

    const confirmedFriendSet = new Set();
    for (const fs of friendships) {
      for (const id of fs.userIds || []) {
        if (id && id !== req.userId && !blocked.has(id)) {
          confirmedFriendSet.add(id);
        }
      }
    }

    const friendsByUser = new Map();
    for (const fs of allFriendships) {
      const [u1, u2] = fs.userIds || [];
      if (!u1 || !u2) continue;
      if (!friendsByUser.has(u1)) friendsByUser.set(u1, new Set());
      if (!friendsByUser.has(u2)) friendsByUser.set(u2, new Set());
      friendsByUser.get(u1).add(u2);
      friendsByUser.get(u2).add(u1);
    }

    function countMutual(otherId) {
      const otherSet = friendsByUser.get(otherId);
      if (!otherSet || confirmedFriendSet.size === 0) return 0;
      let count = 0;
      for (const fid of confirmedFriendSet) {
        if (otherSet.has(fid)) count += 1;
      }
      return count;
    }

    const mutualCountsByUser = {};
    for (const uid of friendsByUser.keys()) {
      if (uid !== req.userId && !blocked.has(uid)) {
        const cnt = countMutual(uid);
        if (cnt > 0) mutualCountsByUser[uid] = cnt;
      }
    }

    const incomingRequests = incomingDocs
      .filter((r) => !blocked.has(r.senderId))
      .map((r) =>
        serializeEntity(r, (base) => {
          base.mutualFriendsCount = countMutual(r.senderId);
        })
      );

    const outgoingRequestUserIds = outgoingDocs
      .map((r) => r.receiverId)
      .filter((id) => id && !blocked.has(id));

    return res.json({
      confirmedFriendIds: Array.from(confirmedFriendSet),
      incomingRequests,
      outgoingRequestUserIds,
      mutualCountsByUser
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/requests', requireAuth, async (req, res, next) => {
  try {
    const rawTarget = cleanString(req.body.targetUserId, 80);
    if (!rawTarget || rawTarget === req.userId) {
      return res.status(400).json({ error: 'Invalid friend request target.' });
    }
    const targetUser = await User.findOne({
      $or: [{ userId: rawTarget }, { firebaseUid: rawTarget }],
      accountStatus: { $nin: ['deleted', 'deactivated'] }
    }).lean();
    if (!targetUser) {
      return res.status(404).json({ error: 'User not found.' });
    }

    const targetId = targetUser.userId;
    if (targetId === req.userId) {
      return res.status(400).json({ error: 'You cannot send a friend request to yourself.' });
    }
    if (await areUsersBlocked(req.userId, targetId)) {
      return res.status(403).json({ error: 'Action blocked by safety settings.' });
    }

    const pairKey = buildPairKey(req.userId, targetId);
    const alreadyFriends = await Friendship.exists({ pairKey });
    if (alreadyFriends) {
      return res.json({ ok: true, alreadyFriends: true });
    }

    const requestCheck = await canSendFriendRequestOrFollow(req.userId, targetUser, { isFriend: false, skipBlockCheck: true });
    if (!requestCheck.allowed) {
      return res.status(403).json({ error: requestCheck.reason || 'Friend request restricted by privacy settings.' });
    }

    // Check if target already sent a pending request to caller -> auto-confirm
    const reversePending = await FriendRequest.findOne({
      senderId: targetId,
      receiverId: req.userId,
      status: 'pending'
    });
    if (reversePending) {
      reversePending.status = 'accepted';
      await reversePending.save();
      await Friendship.findOneAndUpdate(
        { pairKey },
        {
          $setOnInsert: {
            pairKey,
            userIds: [req.userId, targetId].sort(),
            user1Id: [req.userId, targetId].sort()[0],
            user2Id: [req.userId, targetId].sort()[1]
          }
        },
        { upsert: true }
      );
      await notifyUser({
        receiverId: targetId,
        actorId: req.userId,
        actorName: req.user.displayName,
        avatarUrl: req.user.photoUrl || req.user.photoURL || '',
        notifType: 'friend_accepted',
        title: `${req.user.displayName} accepted your friend request`,
        body: `You and ${req.user.displayName} are now friends.`,
        targetId: req.userId
      });
      return res.json({ ok: true, alreadyFriends: true, request: serializeEntity(reversePending.toObject()) });
    }

    const doc = await FriendRequest.findOneAndUpdate(
      { senderId: req.userId, receiverId: targetId },
      {
        $set: {
          status: 'pending',
          senderName: req.user.displayName,
          senderPhotoUrl: req.user.photoUrl || req.user.photoURL || '',
          receiverName: targetUser.displayName,
          receiverPhotoUrl: targetUser.photoUrl || targetUser.photoURL || ''
        }
      },
      { upsert: true, new: true }
    );

    await notifyUser({
      receiverId: targetId,
      actorId: req.userId,
      actorName: req.user.displayName,
      avatarUrl: req.user.photoUrl || req.user.photoURL || '',
      notifType: 'friend_request',
      title: 'New Friend Request',
      body: `${req.user.displayName} sent you a friend request.`,
      targetId: String(doc._id)
    });

    return res.json({
      ok: true,
      alreadyFriends: false,
      request: serializeEntity(doc.toObject())
    });
  } catch (err) {
    return next(err);
  }
});

router.delete('/requests/:targetUserId', requireAuth, async (req, res, next) => {
  try {
    const rawTarget = cleanString(req.params.targetUserId, 80);
    const targetUser = await User.findOne({ $or: [{ userId: rawTarget }, { firebaseUid: rawTarget }] })
      .select('userId')
      .lean();
    const targetId = targetUser?.userId || rawTarget;
    await FriendRequest.deleteMany({
      senderId: req.userId,
      receiverId: targetId,
      status: 'pending'
    });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/requests/:requestId/confirm', requireAuth, async (req, res, next) => {
  try {
    const requestId = cleanString(req.params.requestId, 64);
    const requestDoc = await FriendRequest.findById(requestId);
    if (!requestDoc) {
      return res.status(404).json({ error: 'Friend request not found.' });
    }
    if (requestDoc.receiverId !== req.userId) {
      return res.status(403).json({ error: 'You are not authorized to confirm this friend request.' });
    }
    if (await areUsersBlocked(req.userId, requestDoc.senderId)) {
      return res.status(403).json({ error: 'Action blocked by safety settings.' });
    }

    requestDoc.status = 'accepted';
    await requestDoc.save();

    const pairKey = buildPairKey(requestDoc.senderId, requestDoc.receiverId);
    const sorted = [requestDoc.senderId, requestDoc.receiverId].sort();
    await Friendship.findOneAndUpdate(
      { pairKey },
      { $setOnInsert: { pairKey, userIds: sorted, user1Id: sorted[0], user2Id: sorted[1] } },
      { upsert: true }
    );

    await notifyUser({
      receiverId: requestDoc.senderId,
      actorId: req.userId,
      actorName: req.user.displayName,
      avatarUrl: req.user.photoUrl || req.user.photoURL || '',
      notifType: 'friend_accepted',
      title: 'Friend Request Accepted',
      body: `${req.user.displayName} confirmed your friend request.`,
      targetId: req.userId
    });

    return res.json({
      ok: true,
      alreadyFriends: true,
      request: serializeEntity(requestDoc.toObject())
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/requests/:requestId/reject', requireAuth, async (req, res, next) => {
  try {
    const requestId = cleanString(req.params.requestId, 64);
    const requestDoc = await FriendRequest.findById(requestId);
    if (!requestDoc) {
      return res.status(404).json({ error: 'Friend request not found.' });
    }
    if (requestDoc.receiverId !== req.userId && requestDoc.senderId !== req.userId) {
      return res.status(403).json({ error: 'You are not authorized to reject this friend request.' });
    }
    requestDoc.status = 'rejected';
    await requestDoc.save();
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.post('/add', requireAuth, async (req, res, next) => {
  try {
    const rawTarget = cleanString(req.body.targetUserId, 80);
    if (!rawTarget || rawTarget === req.userId) {
      return res.status(400).json({ error: 'Invalid target user.' });
    }
    const targetUser = await User.findOne({
      $or: [{ userId: rawTarget }, { firebaseUid: rawTarget }],
      accountStatus: { $nin: ['deleted', 'deactivated'] }
    }).lean();
    if (!targetUser) return res.status(404).json({ error: 'User not found.' });

    const targetId = targetUser.userId;
    if (await areUsersBlocked(req.userId, targetId)) {
      return res.status(403).json({ error: 'Action blocked by safety settings.' });
    }

    const pairKey = buildPairKey(req.userId, targetId);
    const alreadyFriends = await Friendship.exists({ pairKey });
    if (alreadyFriends) {
      return res.json({ ok: true, alreadyFriends: true, status: 'friends' });
    }

    const requestCheck = await canSendFriendRequestOrFollow(req.userId, targetUser, { isFriend: false, skipBlockCheck: true });
    if (!requestCheck.allowed) {
      return res.status(403).json({ error: requestCheck.reason || 'Friend request restricted by privacy settings.' });
    }

    const reversePending = await FriendRequest.findOne({
      senderId: targetId,
      receiverId: req.userId,
      status: 'pending'
    });
    if (reversePending) {
      reversePending.status = 'accepted';
      await reversePending.save();
      const sorted = [req.userId, targetId].sort();
      await Friendship.findOneAndUpdate(
        { pairKey },
        { $setOnInsert: { pairKey, userIds: sorted, user1Id: sorted[0], user2Id: sorted[1] } },
        { upsert: true }
      );
      return res.json({ ok: true, alreadyFriends: true, status: 'friends' });
    }

    const doc = await FriendRequest.findOneAndUpdate(
      { senderId: req.userId, receiverId: targetId },
      {
        $set: {
          status: 'pending',
          senderName: req.user.displayName,
          senderPhotoUrl: req.user.photoUrl || req.user.photoURL || '',
          receiverName: targetUser.displayName,
          receiverPhotoUrl: targetUser.photoUrl || targetUser.photoURL || ''
        }
      },
      { upsert: true, new: true }
    );

    await notifyUser({
      receiverId: targetId,
      actorId: req.userId,
      actorName: req.user.displayName,
      avatarUrl: req.user.photoUrl || req.user.photoURL || '',
      notifType: 'friend_request',
      title: 'New Friend Request',
      body: `${req.user.displayName} sent you a friend request.`,
      targetId: String(doc._id)
    });

    return res.json({ ok: true, alreadyFriends: false, status: 'pending_sent' });
  } catch (err) {
    return next(err);
  }
});

router.post('/unfriend', requireAuth, async (req, res, next) => {
  try {
    const rawTarget = cleanString(req.body.targetUserId, 80);
    if (!rawTarget) return res.status(400).json({ error: 'targetUserId is required.' });

    const targetUser = await User.findOne({
      $or: [{ userId: rawTarget }, { firebaseUid: rawTarget }]
    }).select('userId').lean();
    const targetId = targetUser?.userId || rawTarget;
    const pairKey = buildPairKey(req.userId, targetId);

    await Promise.all([
      Friendship.deleteOne({ pairKey }),
      FriendRequest.deleteMany({
        $or: [
          { senderId: req.userId, receiverId: targetId },
          { senderId: targetId, receiverId: req.userId }
        ]
      })
    ]);

    return res.json({ ok: true, status: 'none' });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
