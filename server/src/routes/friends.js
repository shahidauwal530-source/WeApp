const express = require('express');
const mongoose = require('mongoose');
const {
  User,
  FriendRequest,
  Friendship,
  serializeEntity
} = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth } = require('../middleware/auth');
const { cleanString, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const { sendFCM } = require('../utils/fcm');

const router = express.Router();

function makePairKey(userA, userB) {
  const sorted = [String(userA || '').trim(), String(userB || '').trim()].sort();
  return {
    pairKey: `${sorted[0]}_${sorted[1]}`,
    userIds: sorted,
    user1Id: sorted[0],
    user2Id: sorted[1]
  };
}

// GET /api/friends/state
router.get('/state', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const uid = req.userId;
    const blockedIds = await getBlockedUserIdsFor(uid);

    const [myFriendships, incomingDocs, outgoingDocs] = await Promise.all([
      Friendship.find({ userIds: uid }).lean(),
      FriendRequest.find({ receiverId: uid, status: 'pending' }).sort({ updatedAt: -1 }).limit(100).lean(),
      FriendRequest.find({ senderId: uid, status: 'pending' }).select('receiverId').lean()
    ]);

    const confirmedFriendIds = [];
    const myFriendSet = new Set();
    for (const f of myFriendships) {
      for (const memberId of f.userIds || []) {
        if (memberId && memberId !== uid && !blockedIds.has(memberId) && !myFriendSet.has(memberId)) {
          myFriendSet.add(memberId);
          confirmedFriendIds.push(memberId);
        }
      }
    }

    const filteredIncoming = incomingDocs.filter(
      (doc) => doc.senderId && !blockedIds.has(doc.senderId) && !myFriendSet.has(doc.senderId)
    );
    const outgoingRequestUserIds = outgoingDocs
      .map((doc) => doc.receiverId)
      .filter((id) => id && id !== uid && !blockedIds.has(id) && !myFriendSet.has(id));

    const senderIds = filteredIncoming.map((d) => d.senderId);
    const [senderUsers, friendOfFriendsDocs] = await Promise.all([
      senderIds.length > 0
        ? User.find({ userId: { $in: senderIds }, accountStatus: { $ne: 'deleted' } })
            .select('userId displayName username photoUrl')
            .lean()
        : Promise.resolve([]),
      myFriendSet.size > 0
        ? Friendship.find({ userIds: { $in: Array.from(myFriendSet) } }).limit(500).lean()
        : Promise.resolve([])
    ]);

    const senderUserMap = new Map(senderUsers.map((u) => [u.userId, u]));
    const mutualCountsByUser = {};
    for (const f of friendOfFriendsDocs) {
      const members = Array.isArray(f.userIds) ? f.userIds : [];
      if (members.length < 2) continue;
      const [u1, u2] = members;
      if (u1 === uid || u2 === uid) continue;
      if (myFriendSet.has(u1) && !myFriendSet.has(u2) && !blockedIds.has(u2)) {
        mutualCountsByUser[u2] = (mutualCountsByUser[u2] || 0) + 1;
      }
      if (myFriendSet.has(u2) && !myFriendSet.has(u1) && !blockedIds.has(u1)) {
        mutualCountsByUser[u1] = (mutualCountsByUser[u1] || 0) + 1;
      }
    }

    const incomingRequests = filteredIncoming.map((doc) => {
      const sender = senderUserMap.get(doc.senderId);
      const base = serializeEntity(doc);
      base.senderName = sender?.displayName || doc.senderName || sender?.username || 'WeApp User';
      base.senderPhotoUrl = sender?.photoUrl || doc.senderPhotoUrl || '';
      base.mutualFriendsCount = mutualCountsByUser[doc.senderId] || 0;
      return base;
    });

    return res.json({
      confirmedFriendIds,
      incomingRequests,
      outgoingRequestUserIds,
      mutualCountsByUser
    });
  } catch (err) {
    return next(err);
  }
});

// POST /api/friends/requests
router.post('/requests', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    if (await rejectSuspiciousPayload(req, res, { fields: ['targetUserId'], routeName: 'friends/requests' })) {
      return;
    }

    const uid = req.userId;
    const targetUserId = cleanString(req.body.targetUserId, 64);
    if (!targetUserId || targetUserId === uid) {
      return res.status(400).json({ error: 'Valid target user is required.' });
    }

    if (await areUsersBlocked(uid, targetUserId)) {
      return res.status(403).json({ error: 'Cannot send friend request due to block settings.' });
    }

    const targetUser = await User.findOne({
      userId: targetUserId,
      accountStatus: { $nin: ['deleted', 'deactivated'] }
    })
      .select('userId displayName username photoUrl')
      .lean();
    if (!targetUser) {
      return res.status(404).json({ error: 'User not found.' });
    }

    const pair = makePairKey(uid, targetUserId);
    const alreadyFriends = await Friendship.exists({ pairKey: pair.pairKey });
    if (alreadyFriends) {
      return res.json({ ok: true, alreadyFriends: true });
    }

    const senderName = req.user.displayName || req.user.name || req.user.username || 'WeApp User';
    const senderPhotoUrl = req.user.photoUrl || req.user.photoURL || '';
    const receiverName = targetUser.displayName || targetUser.username || 'WeApp User';
    const receiverPhotoUrl = targetUser.photoUrl || '';

    const doc = await FriendRequest.findOneAndUpdate(
      { senderId: uid, receiverId: targetUserId },
      {
        $set: {
          status: 'pending',
          senderName,
          senderPhotoUrl,
          receiverName,
          receiverPhotoUrl
        }
      },
      { upsert: true, new: true }
    ).lean();

    await sendFCM(targetUserId, 'New Friend Request', `${senderName} sent you a friend request`, {
      type: 'friend_request',
      senderUid: uid,
      senderName
    });

    return res.status(201).json({ ok: true, request: serializeEntity(doc) });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/friends/requests/:targetUserId
router.delete('/requests/:targetUserId', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const uid = req.userId;
    const targetUserId = cleanString(req.params.targetUserId, 64);
    if (!targetUserId) {
      return res.status(400).json({ error: 'Target user ID is required.' });
    }
    await FriendRequest.deleteOne({ senderId: uid, receiverId: targetUserId, status: 'pending' });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

// POST /api/friends/requests/:requestId/confirm
router.post('/requests/:requestId/confirm', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const uid = req.userId;
    const requestId = cleanString(req.params.requestId, 64);

    let reqDoc = null;
    if (mongoose.isValidObjectId(requestId)) {
      reqDoc = await FriendRequest.findOne({ _id: requestId, receiverId: uid });
    } else if (requestId) {
      reqDoc = await FriendRequest.findOne({ senderId: requestId, receiverId: uid });
    }

    if (!reqDoc) {
      return res.status(404).json({ error: 'Friend request not found.' });
    }

    if (await areUsersBlocked(uid, reqDoc.senderId)) {
      return res.status(403).json({ error: 'Cannot accept friend request due to block settings.' });
    }

    reqDoc.status = 'accepted';
    await reqDoc.save();

    const pair = makePairKey(reqDoc.senderId, uid);
    await Friendship.findOneAndUpdate(
      { pairKey: pair.pairKey },
      {
        $setOnInsert: {
          pairKey: pair.pairKey,
          userIds: pair.userIds,
          user1Id: pair.user1Id,
          user2Id: pair.user2Id
        }
      },
      { upsert: true, new: true }
    );

    const callerName = req.user.displayName || req.user.name || req.user.username || 'Someone';
    await sendFCM(reqDoc.senderId, 'Friend Request Accepted', `${callerName} accepted your friend request`, {
      type: 'friend_accepted',
      senderUid: uid,
      senderName: callerName
    });

    return res.json({ ok: true, request: serializeEntity(reqDoc.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/friends/requests/:requestId/reject
router.post('/requests/:requestId/reject', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const uid = req.userId;
    const requestId = cleanString(req.params.requestId, 64);

    let reqDoc = null;
    if (mongoose.isValidObjectId(requestId)) {
      reqDoc = await FriendRequest.findOne({ _id: requestId, receiverId: uid });
    } else if (requestId) {
      reqDoc = await FriendRequest.findOne({ senderId: requestId, receiverId: uid });
    }

    if (!reqDoc) {
      return res.status(404).json({ error: 'Friend request not found.' });
    }

    reqDoc.status = 'rejected';
    await reqDoc.save();
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.makePairKey = makePairKey;
module.exports = router;
