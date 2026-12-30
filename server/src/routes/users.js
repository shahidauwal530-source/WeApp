const express = require('express');
const bcrypt = require('bcryptjs');
const {
  User,
  Post,
  Story,
  VideoReel,
  Comment,
  UserFollow,
  UserNotification,
  LoginSession,
  SafetyListEntry,
  WalletTransaction,
  VerificationCode,
  FriendRequest,
  Friendship,
  toPrivateUser,
  toPublicUser,
  serializeEntity
} = require('../models');
const {
  requireAuth,
  verifyChallengeToken,
  issueTokenPair,
  revokeAllUserRefreshTokens
} = require('../middleware/auth');
const { cleanString, cleanBoolean, sanitizeHttpsMediaUrl, rejectSuspiciousPayload } = require('../middleware/sanitize');
const { getBlockedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const {
  buildPairKey,
  normalizePostPrivacy,
  resolveUserPrivacyPosts,
  stricterPrivacy,
  hasMutualFriend,
  canViewPostByPrivacy,
  canMessageUser,
  canSendFriendRequestOrFollow,
  canViewFriendsList,
  cleanupRelationshipsOnBlock
} = require('../utils/privacy');
const { destroyCloudinaryMedia } = require('../config/cloudinary');
const { notifyUser } = require('../services/notificationService');
const { isUserOnline } = require('../realtime/socketServer');
const { canView, getFriendIdsFor } = require('../utils/privacy');

const router = express.Router();

router.get('/public', requireAuth, async (req, res, next) => {
  try {
    const [blockedIds, friendIds] = await Promise.all([
      getBlockedUserIdsFor(req.userId),
      getFriendIdsFor(req.userId)
    ]);
    const docs = await User.find({
      accountStatus: { $nin: ['deleted', 'deactivated'] }
    })
      .sort({ createdAt: -1 })
      .limit(250)
      .lean();

    const filtered = docs
      .filter((u) => !blockedIds.has(u.userId) && !(u.firebaseUid && blockedIds.has(u.firebaseUid)))
      .filter((u) => u.userId === req.userId || u.searchableByUsername !== false);

    const users = [];
    for (const u of filtered) {
      const onlineVisible =
        u.userId === req.userId ||
        (await canView(req.userId, u.userId, 'lastSeen', {
          owner: u,
          viewer: req.user,
          isFriend: friendIds.has(u.userId),
          skipBlockCheck: true
        }));
      users.push({
        ...toPublicUser(u),
        isOnline: onlineVisible ? isUserOnline(u.userId) : false
      });
    }

    return res.json({ users });
  } catch (err) {
    return next(err);
  }
});

router.put('/me', requireAuth, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: ['displayName', 'username', 'email', 'bio', 'website', 'work', 'education'],
        routeName: 'users_update_me'
      })
    ) {
      return;
    }

    const user = await User.findOne({ userId: req.userId });
    if (!user || user.accountStatus === 'deleted') {
      return res.status(404).json({ error: 'Account not found.' });
    }

    const displayName = cleanString(req.body.displayName, 60, user.displayName);
    const username = cleanString(req.body.username, 30, user.username)
      .toLowerCase()
      .replace(/^@+/, '')
      .replace(/[^a-z0-9_]/g, '');
    if (username.length < 3) {
      return res.status(400).json({ error: 'Username must be at least 3 characters.' });
    }

    if (username !== user.username) {
      const taken = await User.exists({ username, userId: { $ne: req.userId } });
      if (taken) return res.status(409).json({ error: 'This username is already taken.' });
    }

    const email = cleanString(req.body.email, 120).toLowerCase();
    const phone = cleanString(req.body.phone, 25).replace(/[\s()-]/g, '');
    if (!email && !phone) {
      return res.status(400).json({ error: 'At least an email or phone number is required.' });
    }
    if (email && email !== (user.email || '')) {
      const takenEmail = await User.exists({ email, userId: { $ne: req.userId } });
      if (takenEmail) return res.status(409).json({ error: 'Email already used by another account.' });
      user.email = email;
      user.emailVerified = false;
      user.emailVerifiedAt = null;
    }
    if (phone && phone !== (user.phone || '')) {
      const takenPhone = await User.exists({ phone, userId: { $ne: req.userId } });
      if (takenPhone) return res.status(409).json({ error: 'Phone number already used by another account.' });
      user.phone = phone;
    }

    const countryName = cleanString(req.body.countryName, 60, user.countryName);
    const currencyCode = cleanString(req.body.currencyCode, 10, user.currencyCode);
    const nextPhoto = sanitizeHttpsMediaUrl(req.body.photoUrl, { allowDataImage: false, maxLen: 2000 });
    const nextCover = sanitizeHttpsMediaUrl(req.body.coverPhotoUrl, { allowDataImage: false, maxLen: 2000 });

    if (req.body.photoUrl !== undefined && nextPhoto && user.photoUrl && user.photoUrl !== nextPhoto) {
      destroyCloudinaryMedia(user.photoUrl, 'image').catch(() => {});
    }
    if (req.body.coverPhotoUrl !== undefined && nextCover && user.coverPhotoUrl && user.coverPhotoUrl !== nextCover) {
      destroyCloudinaryMedia(user.coverPhotoUrl, 'image').catch(() => {});
    }

    user.displayName = displayName;
    user.name = displayName;
    user.username = username;
    user.dateOfBirth = cleanString(req.body.dateOfBirth, 30, user.dateOfBirth);
    user.gender = cleanString(req.body.gender, 30, user.gender);
    user.countryCode = cleanString(req.body.countryCode, 8, user.countryCode);
    user.countryName = countryName;
    user.country = countryName;
    user.countryFlag = cleanString(req.body.countryFlag, 12, user.countryFlag);
    user.currencyCode = currencyCode;
    user.currency = currencyCode;
    user.state = cleanString(req.body.state, 60, user.state);
    user.city = cleanString(req.body.city, 60, user.city);
    user.bio = cleanString(req.body.bio, 300, '');
    user.website = cleanString(req.body.website, 200, '');
    user.work = cleanString(req.body.work, 120, '');
    user.education = cleanString(req.body.education, 120, '');
    user.relationshipStatus = cleanString(req.body.relationshipStatus, 40, '');
    if (req.body.photoUrl === '') {
      user.photoUrl = '';
      user.photoURL = '';
    } else if (nextPhoto) {
      user.photoUrl = nextPhoto;
      user.photoURL = nextPhoto;
    }
    if (req.body.coverPhotoUrl === '') {
      user.coverPhotoUrl = '';
      user.coverPhoto = '';
    } else if (nextCover) {
      user.coverPhotoUrl = nextCover;
      user.coverPhoto = nextCover;
    }

    await user.save();
    return res.json({ user: toPrivateUser(user.toObject()) });
  } catch (err) {
    return next(err);
  }
});

router.put('/me/email-verified', requireAuth, async (req, res, next) => {
  try {
    const email = cleanString(req.body.email, 120).toLowerCase();
    const proof = cleanString(req.body.verificationProof, 2048);
    const code = cleanString(req.body.code, 12);

    if (!email) return res.status(400).json({ error: 'Email is required.' });

    let verified = false;
    if (proof) {
      try {
        const decoded = verifyChallengeToken(proof, 'email_verified');
        if (decoded.sub === email) verified = true;
      } catch (_) {
        verified = false;
      }
    }

    if (!verified && code) {
      const record = await VerificationCode.findOne({ target: email, purpose: 'verify_email' });
      if (record && record.expiresAt.getTime() >= Date.now() && record.attemptsLeft > 0) {
        const matched = await bcrypt.compare(code, record.codeHash);
        if (matched) {
          verified = true;
          await VerificationCode.deleteOne({ _id: record._id });
        }
      }
    }

    if (!verified) {
      return res.status(400).json({ error: 'Valid email verification proof or OTP code is required.' });
    }

    const taken = await User.exists({ email, userId: { $ne: req.userId } });
    if (taken) return res.status(409).json({ error: 'This email is already verified on another account.' });

    const user = await User.findOneAndUpdate(
      { userId: req.userId },
      { $set: { email, emailVerified: true, emailVerifiedAt: new Date() } },
      { new: true }
    ).lean();

    return res.json({ user: toPrivateUser(user) });
  } catch (err) {
    return next(err);
  }
});

router.put('/me/privacy', requireAuth, async (req, res, next) => {
  try {
    const pick = (v, allowedList, fallback) => (allowedList.includes(v) ? v : fallback);
    const privacyPosts = pick(
      req.body.privacyPosts,
      ['Everyone', 'Friends', 'Friends of Friends', 'Only Me'],
      req.user.privacyPosts || 'Everyone'
    );
    const privacyMessage = pick(
      req.body.privacyMessage,
      ['Everyone', 'Friends', 'No One'],
      req.user.privacyMessage || 'Everyone'
    );

    const updated = await User.findOneAndUpdate(
      { userId: req.userId },
      {
        $set: {
          privacy: { whoCanSeePosts: privacyPosts, whoCanMessage: privacyMessage },
          privacyPosts,
          privacyReels: pick(
            req.body.privacyReels,
            ['Everyone', 'Friends', 'Friends of Friends', 'Only Me'],
            req.user.privacyReels || 'Everyone'
          ),
          privacyStatus: pick(
            req.body.privacyStatus,
            ['Everyone', 'Friends', 'Friends of Friends', 'Only Me'],
            req.user.privacyStatus || 'Everyone'
          ),
          privacyFollow: pick(
            req.body.privacyFollow,
            ['Everyone', 'Friends of Friends'],
            req.user.privacyFollow || 'Everyone'
          ),
          privacyMessage,
          privacyFriends: pick(
            req.body.privacyFriends,
            ['Everyone', 'Friends', 'Only Me'],
            req.user.privacyFriends || 'Everyone'
          ),
          privacyLastSeen: pick(
            req.body.privacyLastSeen,
            ['Everyone', 'Friends', 'Nobody'],
            req.user.privacyLastSeen || 'Everyone'
          ),
          privacyLeaderboard: pick(
            req.body.privacyLeaderboard,
            ['Everyone', 'Friends', 'Nobody'],
            req.user.privacyLeaderboard || 'Everyone'
          ),
          privacyProfileInfo: pick(
            req.body.privacyProfileInfo,
            ['Everyone', 'Friends'],
            req.user.privacyProfileInfo || 'Everyone'
          ),
          privacyTag: pick(
            req.body.privacyTag,
            ['Everyone', 'Friends', 'No One'],
            req.user.privacyTag || 'Everyone'
          ),
          privacyContact: pick(
            req.body.privacyContact,
            ['Only Me', 'Friends'],
            req.user.privacyContact || 'Only Me'
          ),
          privacyBirthday: pick(
            req.body.privacyBirthday,
            ['Everyone', 'Friends', 'Only Me'],
            req.user.privacyBirthday || 'Friends'
          ),
          searchableByEmail: cleanBoolean(req.body.searchableByEmail, req.user.searchableByEmail !== false),
          searchableByPhone: cleanBoolean(req.body.searchableByPhone, req.user.searchableByPhone !== false),
          searchableByUsername: cleanBoolean(req.body.searchableByUsername, req.user.searchableByUsername !== false)
        }
      },
      { new: true }
    ).lean();

    return res.json({ user: toPrivateUser(updated) });
  } catch (err) {
    return next(err);
  }
});

router.put('/me/notifications', requireAuth, async (req, res, next) => {
  try {
    const updated = await User.findOneAndUpdate(
      { userId: req.userId },
      {
        $set: {
          notifLikes: cleanBoolean(req.body.notifLikes, req.user.notifLikes !== false),
          notifComments: cleanBoolean(req.body.notifComments, req.user.notifComments !== false),
          notifFollows: cleanBoolean(req.body.notifFollows, req.user.notifFollows !== false),
          notifFollowingPosts: cleanBoolean(req.body.notifFollowingPosts, Boolean(req.user.notifFollowingPosts)),
          notifMessages: cleanBoolean(req.body.notifMessages, req.user.notifMessages !== false),
          notifGroupMessages: cleanBoolean(req.body.notifGroupMessages, req.user.notifGroupMessages !== false),
          notifChallenges: cleanBoolean(req.body.notifChallenges, req.user.notifChallenges !== false),
          notifLive: cleanBoolean(req.body.notifLive, req.user.notifLive !== false),
          notifFriendRequests: cleanBoolean(req.body.notifFriendRequests, req.user.notifFriendRequests !== false),
          notifPush: cleanBoolean(req.body.notifPush, req.user.notifPush !== false),
          notifSound: cleanBoolean(req.body.notifSound, req.user.notifSound !== false),
          notifVibration: cleanBoolean(req.body.notifVibration, req.user.notifVibration !== false),
          notifEmail: cleanBoolean(req.body.notifEmail, Boolean(req.user.notifEmail))
        }
      },
      { new: true }
    ).lean();

    return res.json({ user: toPrivateUser(updated) });
  } catch (err) {
    return next(err);
  }
});

router.put('/me/security', requireAuth, async (req, res, next) => {
  try {
    const twoFactorEnabled = cleanBoolean(req.body.twoFactorEnabled, Boolean(req.user.twoFactorEnabled));
    if (twoFactorEnabled && !req.user.emailVerified) {
      return res.status(400).json({ error: 'Verify your email address before enabling Two-Factor Authentication.' });
    }
    const updated = await User.findOneAndUpdate(
      { userId: req.userId },
      {
        $set: {
          twoFactorEnabled,
          loginAlertsEnabled: cleanBoolean(req.body.loginAlertsEnabled, req.user.loginAlertsEnabled !== false),
          passwordLockEnabled: cleanBoolean(req.body.passwordLockEnabled, Boolean(req.user.passwordLockEnabled))
        }
      },
      { new: true }
    ).lean();

    return res.json({ user: toPrivateUser(updated) });
  } catch (err) {
    return next(err);
  }
});

router.put('/me/appearance', requireAuth, async (req, res, next) => {
  try {
    const themeMode = ['light', 'dark', 'system'].includes(req.body.themeMode) ? req.body.themeMode : 'light';
    const fontSize = ['small', 'medium', 'large'].includes(req.body.fontSize) ? req.body.fontSize : 'medium';
    const language = ['en', 'ha'].includes(req.body.language) ? req.body.language : 'en';

    const updated = await User.findOneAndUpdate(
      { userId: req.userId },
      {
        $set: {
          themeMode,
          darkMode: themeMode === 'dark',
          fontSize,
          language,
          dataSaver: cleanBoolean(req.body.dataSaver, Boolean(req.user.dataSaver)),
          batterySaver: cleanBoolean(req.body.batterySaver, Boolean(req.user.batterySaver)),
          autoPlayVideos: cleanBoolean(req.body.autoPlayVideos, req.user.autoPlayVideos !== false),
          showFewerAds: cleanBoolean(req.body.showFewerAds, Boolean(req.user.showFewerAds))
        }
      },
      { new: true }
    ).lean();

    return res.json({ user: toPrivateUser(updated) });
  } catch (err) {
    return next(err);
  }
});

router.get('/me/sessions', requireAuth, async (req, res, next) => {
  try {
    const docs = await LoginSession.find({ userId: req.userId, activeFlag: true }).sort({ updatedAt: -1 }).lean();
    return res.json({ sessions: docs.map((d) => serializeEntity(d)) });
  } catch (err) {
    return next(err);
  }
});

router.post('/me/sessions', requireAuth, async (req, res, next) => {
  try {
    const deviceKey = cleanString(req.body.deviceKey || req.clientDeviceKey, 80);
    if (!deviceKey) return res.status(400).json({ error: 'deviceKey is required.' });
    await LoginSession.findOneAndUpdate(
      { userId: req.userId, deviceKey },
      {
        $set: {
          deviceName: cleanString(req.body.deviceName, 80, 'Android Device'),
          city: cleanString(req.body.city, 60, req.user.city || 'Global'),
          countryName: cleanString(req.body.countryName, 60, req.user.countryName || 'Global'),
          activeFlag: true
        }
      },
      { upsert: true }
    );
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.delete('/me/sessions/others', requireAuth, async (req, res, next) => {
  try {
    const currentDeviceKey = cleanString(req.query.deviceKey || req.clientDeviceKey, 80);
    await LoginSession.updateMany(
      { userId: req.userId, ...(currentDeviceKey ? { deviceKey: { $ne: currentDeviceKey } } : {}) },
      { $set: { activeFlag: false } }
    );
    const updated = await User.findOneAndUpdate(
      { userId: req.userId },
      { $inc: { tokenVersion: 1 } },
      { new: true }
    ).lean();
    await revokeAllUserRefreshTokens(req.userId);
    const pair = await issueTokenPair(req.userId, updated?.tokenVersion || 0, currentDeviceKey);
    return res.json({
      ok: true,
      token: pair.token,
      accessToken: pair.accessToken,
      refreshToken: pair.refreshToken
    });
  } catch (err) {
    return next(err);
  }
});

router.post('/me/deactivate', requireAuth, async (req, res, next) => {
  try {
    await User.updateOne(
      { userId: req.userId },
      { $set: { accountStatus: 'deactivated' }, $inc: { tokenVersion: 1 } }
    );
    await revokeAllUserRefreshTokens(req.userId);
    await LoginSession.updateMany({ userId: req.userId }, { $set: { activeFlag: false } });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.delete('/me', requireAuth, async (req, res, next) => {
  try {
    if (req.user.photoUrl) destroyCloudinaryMedia(req.user.photoUrl, 'image').catch(() => {});
    if (req.user.coverPhotoUrl) destroyCloudinaryMedia(req.user.coverPhotoUrl, 'image').catch(() => {});

    await Promise.all([
      User.updateOne(
        { userId: req.userId },
        {
          $set: {
            accountStatus: 'deleted',
            fcmToken: '',
            photoUrl: '',
            photoURL: '',
            coverPhotoUrl: '',
            coverPhoto: '',
            bio: ''
          },
          $unset: { email: '', phone: '', googleId: '', firebaseUid: '' },
          $inc: { tokenVersion: 1 }
        }
      ),
      Post.deleteMany({ authorId: req.userId }),
      Story.deleteMany({ authorId: req.userId }),
      VideoReel.deleteMany({ authorId: req.userId }),
      Comment.deleteMany({ authorId: req.userId }),
      LoginSession.deleteMany({ userId: req.userId }),
      revokeAllUserRefreshTokens(req.userId),
      SafetyListEntry.deleteMany({ $or: [{ userId: req.userId }, { targetUserId: req.userId }] }),
      UserFollow.deleteMany({ $or: [{ userId: req.userId }, { targetUserId: req.userId }] })
    ]);
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.get('/me/export', requireAuth, async (req, res, next) => {
  try {
    const [posts, transactions, notifications] = await Promise.all([
      Post.find({ authorId: req.userId }).sort({ createdAt: -1 }).lean(),
      WalletTransaction.find({ userId: req.userId }).sort({ createdAt: -1 }).lean(),
      UserNotification.find({ userId: req.userId }).sort({ createdAt: -1 }).limit(100).lean()
    ]);

    const payload = {
      exportedAt: new Date().toISOString(),
      account: toPrivateUser(req.user),
      posts: posts.map((p) => serializeEntity(p)),
      walletTransactions: transactions.map((t) => serializeEntity(t)),
      notifications: notifications.map((n) => serializeEntity(n))
    };

    res.setHeader('Content-Type', 'application/json; charset=utf-8');
    res.setHeader('Content-Disposition', `attachment; filename="weapp_export_${req.userId}.json"`);
    return res.send(JSON.stringify(payload, null, 2));
  } catch (err) {
    return next(err);
  }
});

router.post('/:targetId/follow', requireAuth, async (req, res, next) => {
  try {
    const targetId = cleanString(req.params.targetId, 80);
    if (!targetId || targetId === req.userId) {
      return res.status(400).json({ error: 'Invalid follow target.' });
    }
    if (await areUsersBlocked(req.userId, targetId)) {
      return res.status(403).json({ error: 'Cannot follow blocked user.' });
    }
    const target = await User.findOne({ $or: [{ userId: targetId }, { firebaseUid: targetId }], accountStatus: { $ne: 'deleted' } });
    if (!target) return res.status(404).json({ error: 'User not found.' });

    const followCheck = await canSendFriendRequestOrFollow(req.userId, target);
    if (!followCheck.allowed) {
      return res.status(403).json({ error: followCheck.reason || 'Follow restricted by privacy settings.' });
    }

    const canonicalTargetId = target.userId;
    const targetName = cleanString(req.body.targetName, 60, target.displayName);

    const existing = await UserFollow.findOne({ userId: req.userId, targetUserId: canonicalTargetId });
    if (!existing) {
      await UserFollow.create({ userId: req.userId, targetUserId: canonicalTargetId, targetName });
      await Promise.all([
        User.updateOne(
          { userId: req.userId },
          { $addToSet: { following: canonicalTargetId }, $inc: { followingCount: 1 } }
        ),
        User.updateOne(
          { userId: canonicalTargetId },
          { $addToSet: { followers: req.userId }, $inc: { followersCount: 1 } }
        )
      ]);
      await notifyUser({
        receiverId: canonicalTargetId,
        actorId: req.userId,
        actorName: req.user.displayName,
        avatarUrl: req.user.photoUrl || req.user.photoURL || '',
        notifType: 'follow',
        title: `${req.user.displayName} followed you`,
        body: `${req.user.displayName} started following you on WeApp.`,
        targetId: req.userId
      });
    }

    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.delete('/:targetId/follow', requireAuth, async (req, res, next) => {
  try {
    const targetId = cleanString(req.params.targetId, 80);
    const target = await User.findOne({ $or: [{ userId: targetId }, { firebaseUid: targetId }] }).select('userId').lean();
    const canonicalTargetId = target?.userId || targetId;

    const deleted = await UserFollow.findOneAndDelete({ userId: req.userId, targetUserId: canonicalTargetId });
    if (deleted) {
      await Promise.all([
        User.updateOne(
          { userId: req.userId, followingCount: { $gt: 0 } },
          { $pull: { following: canonicalTargetId }, $inc: { followingCount: -1 } }
        ),
        User.updateOne(
          { userId: canonicalTargetId, followersCount: { $gt: 0 } },
          { $pull: { followers: req.userId }, $inc: { followersCount: -1 } }
        )
      ]);
    }
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

router.get('/:userId/profile', requireAuth, async (req, res, next) => {
  try {
    const rawTarget = cleanString(req.params.userId, 80);
    if (!rawTarget) return res.status(400).json({ error: 'User ID is required.' });

    const targetUser = await User.findOne({
      $or: [{ userId: rawTarget }, { firebaseUid: rawTarget }],
      accountStatus: { $nin: ['deleted', 'deactivated'] }
    }).lean();

    if (!targetUser) return res.status(404).json({ error: 'User not found.' });
    const targetId = targetUser.userId;

    if (targetId !== req.userId && (await areUsersBlocked(req.userId, targetId))) {
      return res.status(403).json({ error: 'Profile unavailable due to privacy or block settings.' });
    }

    const pairKey = buildPairKey(req.userId, targetId);
    const [friendshipDoc, outgoingReq, incomingReq, targetFriendships, rawPosts] = await Promise.all([
      targetId === req.userId ? Promise.resolve(null) : Friendship.findOne({ pairKey }).lean(),
      targetId === req.userId ? Promise.resolve(null) : FriendRequest.findOne({ senderId: req.userId, receiverId: targetId, status: 'pending' }).lean(),
      targetId === req.userId ? Promise.resolve(null) : FriendRequest.findOne({ senderId: targetId, receiverId: req.userId, status: 'pending' }).lean(),
      Friendship.find({ userIds: targetId }).limit(500).lean(),
      Post.find({
        authorId: targetId,
        visibility: 'public',
        isDeleted: { $ne: true },
        hiddenBy: { $ne: req.userId },
        moderationStatus: { $in: ['active', undefined, null] }
      })
        .sort({ createdAt: -1 })
        .limit(60)
        .lean()
    ]);

    const friendIdList = [];
    for (const fs of targetFriendships) {
      for (const id of fs.userIds || []) {
        if (id && id !== targetId) friendIdList.push(id);
      }
    }
    const uniqueFriendIds = Array.from(new Set(friendIdList));
    const isSelf = targetId === req.userId;
    const isFriend = Boolean(friendshipDoc);
    const hasMutual = !isSelf && !isFriend ? await hasMutualFriend(req.userId, targetId) : false;

    const [canSeeFriendsList, msgCheck, followCheck] = await Promise.all([
      canViewFriendsList(req.userId, targetUser, { isFriend, skipBlockCheck: true }),
      canMessageUser(req.userId, targetUser, { isFriend, skipBlockCheck: true }),
      canSendFriendRequestOrFollow(req.userId, targetUser, { isFriend, hasMutual, skipBlockCheck: true })
    ]);

    const previewUsers = canSeeFriendsList && uniqueFriendIds.length > 0
      ? await User.find({ userId: { $in: uniqueFriendIds.slice(0, 3) }, accountStatus: { $nin: ['deleted', 'deactivated'] } })
          .select('userId username displayName photoUrl photoURL city')
          .lean()
      : [];

    const canSeeFriendsOnlyPosts = isSelf || isFriend;
    const friendSet = isFriend ? new Set([targetId]) : new Set();
    const fofSet = hasMutual ? new Set([targetId]) : new Set();

    let friendshipStatus = 'none';
    if (isSelf) friendshipStatus = 'self';
    else if (isFriend) friendshipStatus = 'friends';
    else if (outgoingReq) friendshipStatus = 'pending_sent';
    else if (incomingReq) friendshipStatus = 'pending_received';

    let hiddenFriendsOnlyCount = 0;
    const ownerPrivacyPosts = resolveUserPrivacyPosts(targetUser);
    const visiblePosts = [];
    for (const p of rawPosts) {
      const itemPrivacy = normalizePostPrivacy(p.privacy || p.postPrivacy || 'Public');
      const effectivePrivacy = isSelf ? itemPrivacy : stricterPrivacy(itemPrivacy, ownerPrivacyPosts);
      const checkedPost = { ...p, privacy: effectivePrivacy, postPrivacy: effectivePrivacy };
      if (!canViewPostByPrivacy(checkedPost, req.userId, friendSet, fofSet)) {
        if (effectivePrivacy === 'Friends Only' || effectivePrivacy === 'Friends of Friends') {
          hiddenFriendsOnlyCount += 1;
        }
        continue;
      }
      visiblePosts.push(
        serializeEntity(p, (base, raw) => {
          base.content = raw.content || raw.text || '';
          base.mediaUrl = raw.mediaUrl || (Array.isArray(raw.images) && raw.images[0]) || '';
          base.mediaType = raw.mediaType || (base.mediaUrl ? 'image' : 'none');
          base.postPrivacy = itemPrivacy;
          base.privacy = itemPrivacy;
        })
      );
    }

    const photos = [];
    for (const vp of visiblePosts) {
      if (vp.mediaType === 'image' && vp.mediaUrl) {
        photos.push(vp.mediaUrl);
      }
    }

    const canSeeProfileInfo = isSelf || (await canView(req.userId, targetId, 'profileInfo', {
      owner: targetUser,
      isFriend,
      skipBlockCheck: true
    }));
    const publicProfile = toPublicUser(targetUser);
    if (!canSeeProfileInfo) {
      publicProfile.bio = '';
      publicProfile.city = '';
    }

    return res.json({
      user: publicProfile,
      friendsCount: canSeeFriendsList ? uniqueFriendIds.length : 0,
      previewFriends: canSeeFriendsList ? previewUsers.map(toPublicUser) : [],
      friendshipStatus,
      pendingRequestId: incomingReq ? String(incomingReq._id) : '',
      canSeeFriendsOnlyPosts,
      canSeeFriendsList,
      canMessage: msgCheck.allowed,
      canFollow: followCheck.allowed,
      hiddenFriendsOnlyCount: isSelf ? hiddenFriendsOnlyCount : 0,
      posts: visiblePosts,
      photos
    });
  } catch (err) {
    return next(err);
  }
});

router.get('/:userId/friends', requireAuth, async (req, res, next) => {
  try {
    const rawTarget = cleanString(req.params.userId, 80);
    const targetUser = await User.findOne({
      $or: [{ userId: rawTarget }, { firebaseUid: rawTarget }],
      accountStatus: { $nin: ['deleted', 'deactivated'] }
    }).select('userId privacyFriends').lean();

    if (!targetUser) return res.status(404).json({ error: 'User not found.' });
    const targetId = targetUser.userId;

    if (!(await canViewFriendsList(req.userId, targetUser))) {
      return res.status(403).json({ error: 'Friends list is private.' });
    }

    const friendships = await Friendship.find({ userIds: targetId }).limit(500).lean();
    const blocked = await getBlockedUserIdsFor(req.userId);
    const friendIds = Array.from(
      new Set(
        friendships
          .flatMap((fs) => fs.userIds || [])
          .filter((id) => id && id !== targetId && !blocked.has(id))
      )
    );

    const docs = friendIds.length > 0
      ? await User.find({ userId: { $in: friendIds }, accountStatus: { $nin: ['deleted', 'deactivated'] } })
          .limit(200)
          .lean()
      : [];

    return res.json({ friends: docs.map(toPublicUser) });
  } catch (err) {
    return next(err);
  }
});

router.post('/:id/block', requireAuth, async (req, res, next) => {
  try {
    const rawTargetId = cleanString(req.params.id, 80);
    if (!rawTargetId || rawTargetId === req.userId) {
      return res.status(400).json({ error: 'Cannot block yourself or invalid user.' });
    }
    const target = await User.findOne({ $or: [{ userId: rawTargetId }, { firebaseUid: rawTargetId }] })
      .select('userId displayName')
      .lean();
    const targetUserId = target?.userId || rawTargetId;
    if (targetUserId === req.userId) {
      return res.status(400).json({ error: 'Cannot block yourself.' });
    }
    const targetName = cleanString(req.body?.targetName, 60, target?.displayName || 'WeApp User');

    await Promise.all([
      SafetyListEntry.findOneAndUpdate(
        { userId: req.userId, targetUserId },
        { $set: { targetName, listType: 'blocked' } },
        { upsert: true }
      ),
      cleanupRelationshipsOnBlock(req.userId, targetUserId)
    ]);

    return res.json({ ok: true, blocked: true, targetUserId });
  } catch (err) {
    return next(err);
  }
});

router.delete('/:id/block', requireAuth, async (req, res, next) => {
  try {
    const rawTargetId = cleanString(req.params.id, 80);
    const target = await User.findOne({ $or: [{ userId: rawTargetId }, { firebaseUid: rawTargetId }] })
      .select('userId')
      .lean();
    const targetUserId = target?.userId || rawTargetId;

    await Promise.all([
      SafetyListEntry.deleteOne({ userId: req.userId, targetUserId }),
      User.updateOne(
        { userId: req.userId },
        { $pull: { blockedUsers: targetUserId } }
      )
    ]);

    return res.json({ ok: true, blocked: false, targetUserId });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
