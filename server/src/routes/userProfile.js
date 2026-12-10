const express = require('express');
const {
  User,
  Post,
  Reel,
  Comment,
  Report,
  Notification,
  SafetyListEntry,
  UserFollow,
  UserLike,
  HiddenPost,
  SavedPost,
  WalletTransaction,
  WithdrawRecord,
  LoginSession,
  toPrivateUser,
  toPublicUser
} = require('../models');
const { requireDatabase } = require('../config/db');
const { admin, hasServiceAccount } = require('../config/firebase');
const { verifyFirebaseToken } = require('../middleware/auth');
const {
  cleanString,
  sanitizeHttpsMediaUrl,
  rejectSuspiciousPayload
} = require('../middleware/sanitize');
const { areUsersBlocked } = require('../utils/blocks');
const { sendFCM } = require('../utils/fcm');
const { logSecurityEvent } = require('../utils/securityAudit');

const router = express.Router();

async function findUserByUid(uid) {
  return User.findOne({
    $or: [{ firebaseUid: uid }, { userId: uid }],
    accountStatus: { $ne: 'deleted' }
  });
}

// GET /api/user/me
router.get('/me', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const user = await findUserByUid(req.user.uid).lean();
    if (!user) {
      return res.status(404).json({ error: 'User profile not found. Call POST /api/auth/sync-user first.' });
    }
    return res.json({ user: toPrivateUser(user) });
  } catch (err) {
    return next(err);
  }
});

// PUT /api/user/update
router.put('/update', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['bio', 'country', 'city', 'name', 'displayName', 'language', 'currency'],
        routeName: 'user/update'
      })
    ) {
      return;
    }

    const user = await findUserByUid(req.user.uid);
    if (!user) {
      return res.status(404).json({ error: 'User profile not found.' });
    }

    if (typeof req.body.bio === 'string') {
      user.bio = cleanString(req.body.bio, 300);
    }
    if (typeof req.body.country === 'string') {
      const cleanCountry = cleanString(req.body.country, 60);
      if (cleanCountry) {
        user.country = cleanCountry;
        user.countryName = cleanCountry;
      }
    }
    if (typeof req.body.countryCode === 'string') {
      const code = cleanString(req.body.countryCode, 5).toUpperCase();
      if (code) user.countryCode = code;
    }
    if (typeof req.body.city === 'string') {
      const cleanCity = cleanString(req.body.city, 60);
      if (cleanCity) user.city = cleanCity;
    }
    if (typeof req.body.name === 'string' || typeof req.body.displayName === 'string') {
      const cleanName = cleanString(req.body.name || req.body.displayName, 50);
      if (cleanName) {
        user.name = cleanName;
        user.displayName = cleanName;
      }
    }
    if (typeof req.body.language === 'string') {
      const cleanLang = cleanString(req.body.language, 10);
      if (cleanLang) user.language = cleanLang;
    }
    if (typeof req.body.currency === 'string') {
      const cleanCur = cleanString(req.body.currency, 6).toUpperCase();
      if (cleanCur) {
        user.currency = cleanCur;
        user.currencyCode = cleanCur;
      }
    }
    if (typeof req.body.coverPhoto === 'string' || typeof req.body.coverPhotoUrl === 'string') {
      const rawCover = req.body.coverPhoto ?? req.body.coverPhotoUrl;
      if (!rawCover) {
        user.coverPhoto = '';
        user.coverPhotoUrl = '';
      } else {
        const safeCover = sanitizeHttpsMediaUrl(rawCover, { allowDataImage: true, maxLen: 1500 });
        if (!safeCover) {
          return res.status(400).json({ error: 'Cover photo must be a valid HTTPS image URL.' });
        }
        user.coverPhoto = safeCover;
        user.coverPhotoUrl = safeCover;
      }
    }
    if (typeof req.body.photoURL === 'string' || typeof req.body.photoUrl === 'string') {
      const rawPhoto = req.body.photoURL ?? req.body.photoUrl;
      if (rawPhoto) {
        const safePhoto = sanitizeHttpsMediaUrl(rawPhoto, { allowDataImage: true, maxLen: 1500 });
        if (!safePhoto) {
          return res.status(400).json({ error: 'Profile photo must be a valid HTTPS image URL.' });
        }
        user.photoURL = safePhoto;
        user.photoUrl = safePhoto;
      }
    }

    if (req.body.privacy && typeof req.body.privacy === 'object') {
      const allowedPosts = ['Everyone', 'Friends', 'Friends of Friends', 'Only Me'];
      const allowedMsg = ['Everyone', 'Friends', 'No One'];
      const nextSeePosts = allowedPosts.includes(req.body.privacy.whoCanSeePosts)
        ? req.body.privacy.whoCanSeePosts
        : user.privacy?.whoCanSeePosts || user.privacyPosts || 'Everyone';
      const nextMsg = allowedMsg.includes(req.body.privacy.whoCanMessage)
        ? req.body.privacy.whoCanMessage
        : user.privacy?.whoCanMessage || user.privacyMessage || 'Everyone';
      user.privacy = {
        whoCanSeePosts: nextSeePosts,
        whoCanMessage: nextMsg
      };
      user.privacyPosts = nextSeePosts;
      user.privacyMessage = nextMsg;
    }

    await user.save();
    return res.json({ user: toPrivateUser(user.toObject()) });
  } catch (err) {
    return next(err);
  }
});

// PUT /api/user/fcm-token
router.put('/fcm-token', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const fcmToken = cleanString(req.body.fcmToken, 512);
    if (!fcmToken) {
      return res.status(400).json({ error: 'fcmToken is required.' });
    }
    const updated = await User.findOneAndUpdate(
      { $or: [{ firebaseUid: req.user.uid }, { userId: req.user.uid }], accountStatus: { $ne: 'deleted' } },
      { $set: { fcmToken } },
      { new: true }
    ).lean();
    if (!updated) {
      return res.status(404).json({ error: 'User profile not found.' });
    }
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

// POST /api/user/follow
router.post('/follow', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const targetUid = cleanString(req.body.targetUid || req.body.targetUserId || req.body.uid, 64);
    if (!targetUid || targetUid === req.user.uid) {
      return res.status(400).json({ error: 'Valid targetUid is required.' });
    }

    const [caller, target] = await Promise.all([findUserByUid(req.user.uid), findUserByUid(targetUid)]);
    if (!caller || !target) {
      return res.status(404).json({ error: 'User not found.' });
    }

    const callerId = caller.userId;
    const callerFbUid = caller.firebaseUid || caller.userId;
    const targetId = target.userId;
    const targetFbUid = target.firebaseUid || target.userId;

    if (
      (await areUsersBlocked(callerId, targetId)) ||
      (await areUsersBlocked(callerFbUid, targetFbUid))
    ) {
      return res.status(403).json({ error: 'Cannot follow this user due to block settings.' });
    }

    const alreadyFollowing =
      (Array.isArray(caller.following) && caller.following.includes(targetFbUid)) ||
      Boolean(await UserFollow.exists({ userId: callerId, targetUserId: targetId }));

    if (!alreadyFollowing) {
      const actorName = caller.name || caller.displayName || caller.username || 'Someone';
      await Promise.all([
        User.updateOne(
          { _id: caller._id },
          { $addToSet: { following: targetFbUid }, $inc: { followingCount: 1 } }
        ),
        User.updateOne(
          { _id: target._id },
          { $addToSet: { followers: callerFbUid }, $inc: { followersCount: 1 } }
        ),
        UserFollow.findOneAndUpdate(
          { userId: callerId, targetUserId: targetId },
          { $setOnInsert: { userId: callerId, targetUserId: targetId, targetName: target.displayName || target.name || 'WeApp User' } },
          { upsert: true }
        )
      ]);

      await sendFCM(targetFbUid, 'New Follower', `${actorName} ya biyo ka`, {
        type: 'follow',
        senderUid: callerFbUid,
        senderName: actorName
      });
    }

    return res.json({ following: true, targetUid: targetFbUid });
  } catch (err) {
    return next(err);
  }
});

// POST /api/user/unfollow
router.post('/unfollow', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const targetUid = cleanString(req.body.targetUid || req.body.targetUserId || req.body.uid, 64);
    if (!targetUid || targetUid === req.user.uid) {
      return res.status(400).json({ error: 'Valid targetUid is required.' });
    }

    const [caller, target] = await Promise.all([findUserByUid(req.user.uid), findUserByUid(targetUid)]);
    if (!caller || !target) {
      return res.json({ following: false });
    }

    const callerFbUid = caller.firebaseUid || caller.userId;
    const targetFbUid = target.firebaseUid || target.userId;

    const deletedFollow = await UserFollow.findOneAndDelete({
      userId: caller.userId,
      targetUserId: target.userId
    });
    const hadInArray = Array.isArray(caller.following) && caller.following.includes(targetFbUid);

    await Promise.all([
      User.updateOne(
        { _id: caller._id },
        {
          $pull: { following: { $in: [targetFbUid, target.userId] } },
          ...(deletedFollow || hadInArray ? { $inc: { followingCount: -1 } } : {})
        }
      ),
      User.updateOne(
        { _id: target._id },
        {
          $pull: { followers: { $in: [callerFbUid, caller.userId] } },
          ...(deletedFollow || hadInArray ? { $inc: { followersCount: -1 } } : {})
        }
      )
    ]);

    await Promise.all([
      User.updateOne({ _id: caller._id, followingCount: { $lt: 0 } }, { $set: { followingCount: 0 } }),
      User.updateOne({ _id: target._id, followersCount: { $lt: 0 } }, { $set: { followersCount: 0 } })
    ]);

    return res.json({ following: false, targetUid: targetFbUid });
  } catch (err) {
    return next(err);
  }
});

// POST /api/user/block
router.post('/block', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const targetUid = cleanString(req.body.targetUid || req.body.targetUserId || req.body.uid, 64);
    if (!targetUid || targetUid === req.user.uid) {
      return res.status(400).json({ error: 'Valid targetUid is required.' });
    }

    const [caller, target] = await Promise.all([findUserByUid(req.user.uid), findUserByUid(targetUid)]);
    if (!caller) return res.status(404).json({ error: 'Caller profile not found.' });

    const targetCanonical = target ? target.firebaseUid || target.userId : targetUid;
    const targetUserId = target ? target.userId : targetUid;
    const targetName = target ? target.displayName || target.name || 'WeApp User' : 'WeApp User';

    await Promise.all([
      User.updateOne({ _id: caller._id }, { $addToSet: { blockedUsers: targetCanonical } }),
      SafetyListEntry.findOneAndUpdate(
        { userId: caller.userId, targetUserId },
        { $set: { targetName, listType: 'blocked' } },
        { upsert: true }
      ),
      UserFollow.deleteMany({
        $or: [
          { userId: caller.userId, targetUserId },
          { userId: targetUserId, targetUserId: caller.userId }
        ]
      })
    ]);

    return res.json({ blocked: true, targetUid: targetCanonical });
  } catch (err) {
    return next(err);
  }
});

// POST /api/user/unblock
router.post('/unblock', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const targetUid = cleanString(req.body.targetUid || req.body.targetUserId || req.body.uid, 64);
    if (!targetUid) return res.status(400).json({ error: 'targetUid is required.' });

    const [caller, target] = await Promise.all([findUserByUid(req.user.uid), findUserByUid(targetUid)]);
    if (!caller) return res.status(404).json({ error: 'Caller profile not found.' });

    const candidates = [targetUid];
    if (target) {
      candidates.push(target.userId);
      if (target.firebaseUid) candidates.push(target.firebaseUid);
    }

    await Promise.all([
      User.updateOne({ _id: caller._id }, { $pull: { blockedUsers: { $in: candidates } } }),
      SafetyListEntry.deleteMany({ userId: caller.userId, targetUserId: { $in: candidates }, listType: 'blocked' })
    ]);

    return res.json({ blocked: false, targetUid });
  } catch (err) {
    return next(err);
  }
});

// POST /api/user/mute
router.post('/mute', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const targetUid = cleanString(req.body.targetUid || req.body.targetUserId || req.body.uid, 64);
    if (!targetUid || targetUid === req.user.uid) {
      return res.status(400).json({ error: 'Valid targetUid is required.' });
    }

    const [caller, target] = await Promise.all([findUserByUid(req.user.uid), findUserByUid(targetUid)]);
    if (!caller) return res.status(404).json({ error: 'Caller profile not found.' });

    const targetCanonical = target ? target.firebaseUid || target.userId : targetUid;
    const targetUserId = target ? target.userId : targetUid;
    const targetName = target ? target.displayName || target.name || 'WeApp User' : 'WeApp User';

    await Promise.all([
      User.updateOne({ _id: caller._id }, { $addToSet: { mutedUsers: targetCanonical } }),
      SafetyListEntry.findOneAndUpdate(
        { userId: caller.userId, targetUserId },
        { $set: { targetName, listType: 'muted' } },
        { upsert: true }
      )
    ]);

    return res.json({ muted: true, targetUid: targetCanonical });
  } catch (err) {
    return next(err);
  }
});

// POST /api/user/unmute
router.post('/unmute', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const targetUid = cleanString(req.body.targetUid || req.body.targetUserId || req.body.uid, 64);
    if (!targetUid) return res.status(400).json({ error: 'targetUid is required.' });

    const [caller, target] = await Promise.all([findUserByUid(req.user.uid), findUserByUid(targetUid)]);
    if (!caller) return res.status(404).json({ error: 'Caller profile not found.' });

    const candidates = [targetUid];
    if (target) {
      candidates.push(target.userId);
      if (target.firebaseUid) candidates.push(target.firebaseUid);
    }

    await Promise.all([
      User.updateOne({ _id: caller._id }, { $pull: { mutedUsers: { $in: candidates } } }),
      SafetyListEntry.deleteMany({ userId: caller.userId, targetUserId: { $in: candidates }, listType: 'muted' })
    ]);

    return res.json({ muted: false, targetUid });
  } catch (err) {
    return next(err);
  }
});

// POST /api/user/report
router.post('/report', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['reason', 'details', 'reportedUid', 'postId'],
        routeName: 'user/report'
      })
    ) {
      return;
    }
    const reportedUid = cleanString(req.body.reportedUid || req.body.targetUid, 64);
    const postId = cleanString(req.body.postId, 64);
    const type = ['post', 'user', 'comment', 'reel'].includes(req.body.type) ? req.body.type : postId ? 'post' : 'user';
    const reason = cleanString(req.body.reason, 120, 'Spam') || 'Spam';
    const details = cleanString(req.body.details, 500);

    const targetId = postId || reportedUid;
    if (!targetId) {
      return res.status(400).json({ error: 'reportedUid or postId is required.' });
    }

    const report = await Report.create({
      reporterUid: req.user.uid,
      reporterId: req.user.uid,
      reportedUid,
      postId,
      targetType: type,
      targetId,
      type,
      reason,
      details
    });

    return res.status(201).json({ ok: true, reportId: String(report._id) });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/user/delete-account
router.delete('/delete-account', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const uid = req.user.uid;
    const existing = await findUserByUid(uid).lean();
    const idCandidates = Array.from(new Set([uid, existing?.userId, existing?.firebaseUid].filter(Boolean)));

    await Promise.all([
      Post.deleteMany({ $or: [{ authorUid: { $in: idCandidates } }, { authorId: { $in: idCandidates } }] }),
      Reel.deleteMany({ $or: [{ authorUid: { $in: idCandidates } }, { authorId: { $in: idCandidates } }] }),
      Comment.deleteMany({ $or: [{ authorUid: { $in: idCandidates } }, { authorId: { $in: idCandidates } }] }),
      Notification.deleteMany({
        $or: [
          { receiverUid: { $in: idCandidates } },
          { userId: { $in: idCandidates } },
          { senderUid: { $in: idCandidates } }
        ]
      }),
      SafetyListEntry.deleteMany({
        $or: [{ userId: { $in: idCandidates } }, { targetUserId: { $in: idCandidates } }]
      }),
      UserFollow.deleteMany({
        $or: [{ userId: { $in: idCandidates } }, { targetUserId: { $in: idCandidates } }]
      }),
      UserLike.deleteMany({ userId: { $in: idCandidates } }),
      HiddenPost.deleteMany({ userId: { $in: idCandidates } }),
      SavedPost.deleteMany({ userId: { $in: idCandidates } }),
      Report.deleteMany({
        $or: [{ reporterUid: { $in: idCandidates } }, { reporterId: { $in: idCandidates } }]
      }),
      WalletTransaction.deleteMany({ userId: { $in: idCandidates } }),
      WithdrawRecord.deleteMany({ userId: { $in: idCandidates } }),
      LoginSession.deleteMany({ userId: { $in: idCandidates } }),
      User.deleteMany({ $or: [{ firebaseUid: uid }, { userId: { $in: idCandidates } }] })
    ]);

    if (hasServiceAccount) {
      try {
        await admin.auth().deleteUser(uid);
      } catch (fbErr) {
        if (fbErr?.code !== 'auth/user-not-found') {
          console.warn('[FIREBASE] Failed deleting Firebase Auth user:', fbErr?.message || fbErr);
        }
      }
    }

    await logSecurityEvent({
      userId: uid,
      action: 'FIREBASE_ACCOUNT_DELETED',
      severity: 'info',
      req
    });

    return res.json({ ok: true, deletedUid: uid });
  } catch (err) {
    return next(err);
  }
});

// GET /api/user/:uid (Must come after static /me, /update, etc.)
router.get('/:uid', requireDatabase, verifyFirebaseToken, async (req, res, next) => {
  try {
    const targetUid = cleanString(req.params.uid, 64);
    if (!targetUid) {
      return res.status(400).json({ error: 'User UID is required.' });
    }
    const target = await findUserByUid(targetUid).lean();
    if (!target) {
      return res.status(404).json({ error: 'User not found.' });
    }

    const blocked =
      (await areUsersBlocked(req.user.uid, target.firebaseUid || target.userId)) ||
      (await areUsersBlocked(req.user.uid, target.userId));
    if (blocked) {
      return res.status(403).json({ error: 'This profile is unavailable due to block settings.' });
    }

    return res.json({ user: toPublicUser(target) });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
