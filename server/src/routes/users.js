const express = require('express');
const bcrypt = require('bcryptjs');
const {
  User,
  Post,
  Story,
  VideoReel,
  MarketplaceListing,
  LoginSession,
  WalletTransaction,
  WithdrawRecord,
  UserNotification,
  SafetyListEntry,
  UserLike,
  UserFollow,
  HiddenPost,
  SavedPost,
  ContentReport,
  Comment,
  GameChallenge,
  LiveRoom,
  LiveMessage,
  ChatThread,
  ChatMessage,
  FriendRequest,
  Friendship,
  VerificationCode,
  toPrivateUser,
  toPublicUser,
  serializeEntity
} = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth, signAuthToken, verifyChallengeToken, revokeJwtToken } = require('../middleware/auth');
const {
  cleanString,
  cleanBoolean,
  sanitizeHttpsMediaUrl,
  rejectSuspiciousPayload
} = require('../middleware/sanitize');
const { getBlockedUserIdsFor, areUsersBlocked } = require('../utils/blocks');
const { sendFCM } = require('../utils/fcm');
const { logSecurityEvent } = require('../utils/securityAudit');

const router = express.Router();

// GET /api/users/public
router.get('/public', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const blockedIds = await getBlockedUserIdsFor(req.userId);
    const excludeIds = Array.from(blockedIds);
    const query = {
      visibility: 'public',
      accountStatus: { $ne: 'deleted' }
    };
    if (excludeIds.length > 0) {
      query.userId = { $nin: excludeIds };
    }
    const docs = await User.find(query)
      .sort({ rankPoints: -1 })
      .limit(100)
      .lean();
    return res.json({ users: docs.map(toPublicUser) });
  } catch (err) {
    return next(err);
  }
});

// PUT /api/users/me (account profile update)
router.put('/me', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    if (
      await rejectSuspiciousPayload(req, res, {
        fields: [
          'displayName',
          'username',
          'bio',
          'website',
          'work',
          'education',
          'relationshipStatus',
          'city',
          'state'
        ],
        routeName: 'users/me'
      })
    ) {
      return;
    }

    const uid = req.userId;
    const displayName = cleanString(req.body.displayName, 50);
    const username = cleanString(req.body.username, 30).toLowerCase().replace(/^@/, '');
    const email = cleanString(req.body.email, 120).toLowerCase();
    const phone = cleanString(req.body.phone, 25);

    if (!displayName) return res.status(400).json({ error: 'Full name is required.' });
    if (!/^[a-z0-9_]{3,30}$/.test(username)) return res.status(400).json({ error: 'Invalid username format.' });
    if (email && !email.includes('@')) return res.status(400).json({ error: 'Valid email is required.' });
    if (phone && phone.length < 7) return res.status(400).json({ error: 'Valid phone is required.' });

    const orClauses = [{ username }];
    if (email) orClauses.push({ email });
    if (phone) orClauses.push({ phone });

    const conflict = await User.findOne({
      userId: { $ne: uid },
      $or: orClauses
    }).select('username email phone').lean();
    if (conflict) {
      return res.status(409).json({
        error: conflict.username === username
          ? `Username @${username} is already taken.`
          : conflict.email === email
            ? 'Email is already in use.'
            : 'Phone number is already in use.'
      });
    }

    const safePhotoUrl = req.body.photoUrl
      ? sanitizeHttpsMediaUrl(req.body.photoUrl, { allowDataImage: true, maxLen: 1500 })
      : '';
    const safeCoverUrl = req.body.coverPhotoUrl
      ? sanitizeHttpsMediaUrl(req.body.coverPhotoUrl, { allowDataImage: true, maxLen: 1500 })
      : '';

    const resolvedCountryName = cleanString(req.body.countryName, 60, req.user.countryName || req.user.country);
    const resolvedCurrencyCode = cleanString(req.body.currencyCode, 6, req.user.currencyCode || req.user.currency);
    const resolvedPhoto = safePhotoUrl || req.user.photoURL || req.user.photoUrl || '';
    const resolvedCover = safeCoverUrl || req.user.coverPhoto || req.user.coverPhotoUrl || '';

    const updates = {
      name: displayName,
      displayName,
      username,
      dateOfBirth: cleanString(req.body.dateOfBirth, 30),
      gender: cleanString(req.body.gender, 30),
      countryCode: cleanString(req.body.countryCode, 5, req.user.countryCode),
      country: resolvedCountryName,
      countryName: resolvedCountryName,
      countryFlag: cleanString(req.body.countryFlag, 12, req.user.countryFlag),
      currency: resolvedCurrencyCode,
      currencyCode: resolvedCurrencyCode,
      state: cleanString(req.body.state, 60),
      city: cleanString(req.body.city, 60, req.user.city),
      bio: cleanString(req.body.bio, 200),
      website: sanitizeHttpsMediaUrl(req.body.website, { allowDataImage: false, maxLen: 150 }),
      work: cleanString(req.body.work, 100),
      education: cleanString(req.body.education, 100),
      relationshipStatus: cleanString(req.body.relationshipStatus, 40),
      photoURL: resolvedPhoto,
      photoUrl: resolvedPhoto,
      coverPhoto: resolvedCover,
      coverPhotoUrl: resolvedCover,
      accountStatus: 'active'
    };

    if (email && email !== (req.user.email || '').toLowerCase()) {
      updates.email = email;
      updates.emailVerified = false;
      updates.emailVerifiedAt = null;
    }
    if (phone && phone !== (req.user.phone || '')) {
      updates.phone = phone;
      updates.phoneVerified = false;
    }

    const updated = await User.findOneAndUpdate(
      { userId: uid },
      { $set: updates },
      { new: true }
    ).lean();

    return res.json({ user: toPrivateUser(updated) });
  } catch (err) {
    return next(err);
  }
});

// PUT /api/users/me/email-verified
router.put('/me/email-verified', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const email = cleanString(req.body.email, 120).toLowerCase();
    const verificationProof = typeof req.body.verificationProof === 'string' ? req.body.verificationProof.trim() : '';
    const code = cleanString(req.body.code, 10);

    if (!email.includes('@')) {
      return res.status(400).json({ error: 'Valid email is required.' });
    }

    let verified = false;

    if (verificationProof) {
      try {
        const decoded = verifyChallengeToken(verificationProof, 'email_verified_proof');
        if (String(decoded.email || '').toLowerCase() === email) {
          verified = true;
        }
      } catch (_) {
        verified = false;
      }
    } else if (/^\d{6}$/.test(code)) {
      const challenge = await VerificationCode.findOne({ target: email, purpose: 'verify_email' });
      if (challenge && challenge.expiresAt.getTime() >= Date.now() && challenge.attemptsLeft > 0) {
        const matches = await bcrypt.compare(`${email}:${code}`, challenge.codeHash);
        if (matches) {
          await challenge.deleteOne();
          verified = true;
        }
      }
    }

    if (!verified) {
      await logSecurityEvent({
        userId: req.userId,
        action: 'EMAIL_VERIFICATION_BYPASS_ATTEMPT',
        severity: 'critical',
        req,
        details: { emailPreview: email.slice(0, 64) }
      });
      return res.status(403).json({
        error: 'Email verification requires a valid OTP confirmation.'
      });
    }

    const emailConflict = await User.exists({ userId: { $ne: req.userId }, email });
    if (emailConflict) {
      return res.status(409).json({ error: 'This email address is already linked to another WeApp account.' });
    }

    const updated = await User.findOneAndUpdate(
      { userId: req.userId },
      { $set: { email, emailVerified: true, emailVerifiedAt: new Date() } },
      { new: true }
    ).lean();
    return res.json({ user: toPrivateUser(updated) });
  } catch (err) {
    return next(err);
  }
});

// PUT /api/users/me/privacy
router.put('/me/privacy', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const pick = (v, allowed, fb) => (allowed.includes(v) ? v : fb);
    const updated = await User.findOneAndUpdate(
      { userId: req.userId },
      {
        $set: {
          privacyPosts: pick(req.body.privacyPosts, ['Everyone', 'Friends', 'Friends of Friends', 'Only Me'], 'Everyone'),
          privacyFollow: pick(req.body.privacyFollow, ['Everyone', 'Friends of Friends'], 'Everyone'),
          privacyMessage: pick(req.body.privacyMessage, ['Everyone', 'Friends', 'No One'], 'Everyone'),
          privacyFriends: pick(req.body.privacyFriends, ['Everyone', 'Friends', 'Only Me'], 'Everyone'),
          privacyTag: pick(req.body.privacyTag, ['Everyone', 'Friends', 'No One'], 'Everyone'),
          privacyContact: pick(req.body.privacyContact, ['Only Me', 'Friends'], 'Only Me'),
          privacyBirthday: pick(req.body.privacyBirthday, ['Everyone', 'Friends', 'Only Me'], 'Friends'),
          searchableByEmail: cleanBoolean(req.body.searchableByEmail, true),
          searchableByPhone: cleanBoolean(req.body.searchableByPhone, true),
          searchableByUsername: cleanBoolean(req.body.searchableByUsername, true)
        }
      },
      { new: true }
    ).lean();
    return res.json({ user: toPrivateUser(updated) });
  } catch (err) {
    return next(err);
  }
});

// PUT /api/users/me/notifications
router.put('/me/notifications', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const updated = await User.findOneAndUpdate(
      { userId: req.userId },
      {
        $set: {
          notifLikes: cleanBoolean(req.body.notifLikes, true),
          notifComments: cleanBoolean(req.body.notifComments, true),
          notifFollows: cleanBoolean(req.body.notifFollows, true),
          notifMessages: cleanBoolean(req.body.notifMessages, true),
          notifChallenges: cleanBoolean(req.body.notifChallenges, true),
          notifLive: cleanBoolean(req.body.notifLive, true),
          notifFriendRequests: cleanBoolean(req.body.notifFriendRequests, true),
          notifPush: cleanBoolean(req.body.notifPush, true),
          notifSound: cleanBoolean(req.body.notifSound, true),
          notifVibration: cleanBoolean(req.body.notifVibration, true),
          notifEmail: cleanBoolean(req.body.notifEmail, false)
        }
      },
      { new: true }
    ).lean();
    return res.json({ user: toPrivateUser(updated) });
  } catch (err) {
    return next(err);
  }
});

// PUT /api/users/me/security
router.put('/me/security', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const wantTwoFactor = cleanBoolean(req.body.twoFactorEnabled, false);
    const wantPasswordLock = cleanBoolean(req.body.passwordLockEnabled, false);
    if (wantTwoFactor && (!req.user.email || !req.user.emailVerified)) {
      return res.status(400).json({ error: 'Add and verify an email address before enabling 2FA.' });
    }
    if (wantPasswordLock && !req.user.passwordHash) {
      return res.status(400).json({ error: 'Set an account password first before enabling Password Lock.' });
    }
    const updated = await User.findOneAndUpdate(
      { userId: req.userId },
      {
        $set: {
          twoFactorEnabled: wantTwoFactor,
          loginAlertsEnabled: cleanBoolean(req.body.loginAlertsEnabled, true),
          passwordLockEnabled: wantPasswordLock
        }
      },
      { new: true }
    ).lean();
    return res.json({ user: toPrivateUser(updated) });
  } catch (err) {
    return next(err);
  }
});

// PUT /api/users/me/appearance
router.put('/me/appearance', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const themeMode = ['dark', 'light', 'system'].includes(req.body.themeMode) ? req.body.themeMode : 'light';
    const fontSize = ['small', 'medium', 'large'].includes(req.body.fontSize) ? req.body.fontSize : 'medium';
    const language = cleanString(req.body.language, 10, 'en');
    const updated = await User.findOneAndUpdate(
      { userId: req.userId },
      {
        $set: {
          darkMode: themeMode === 'dark',
          themeMode,
          fontSize,
          language,
          dataSaver: cleanBoolean(req.body.dataSaver, false),
          batterySaver: cleanBoolean(req.body.batterySaver, false),
          autoPlayVideos: cleanBoolean(req.body.autoPlayVideos, true),
          showFewerAds: cleanBoolean(req.body.showFewerAds, false)
        }
      },
      { new: true }
    ).lean();
    return res.json({ user: toPrivateUser(updated) });
  } catch (err) {
    return next(err);
  }
});

// GET /api/users/me/sessions
router.get('/me/sessions', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const sessions = await LoginSession.find({ userId: req.userId }).sort({ updatedAt: -1 }).lean();
    return res.json({ sessions: sessions.map((s) => serializeEntity(s)) });
  } catch (err) {
    return next(err);
  }
});

// POST /api/users/me/sessions
router.post('/me/sessions', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const deviceName = cleanString(req.body.deviceName, 80, 'Android Device');
    const deviceKey = cleanString(req.body.deviceKey, 80) || deviceName;
    const city = cleanString(req.body.city, 60, 'Global');
    const countryName = cleanString(req.body.countryName, 60, 'Global');
    const doc = await LoginSession.findOneAndUpdate(
      { userId: req.userId, deviceKey },
      { $set: { deviceName, city, countryName, activeFlag: true } },
      { upsert: true, new: true }
    ).lean();
    return res.json({ session: serializeEntity(doc) });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/users/me/sessions/others
router.delete('/me/sessions/others', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const currentKey = cleanString(req.query.deviceKey || req.body?.deviceKey, 80);
    const filter = currentKey ? { userId: req.userId, deviceKey: { $ne: currentKey } } : { userId: req.userId };
    const [, updatedUser] = await Promise.all([
      LoginSession.deleteMany(filter),
      User.findOneAndUpdate({ userId: req.userId }, { $inc: { tokenVersion: 1 } }, { new: true }).lean(),
      revokeJwtToken(req.authTokenPayload)
    ]);
    const freshToken = signAuthToken(req.userId, Number(updatedUser?.tokenVersion || 1));
    return res.json({ ok: true, token: freshToken });
  } catch (err) {
    return next(err);
  }
});

// POST /api/users/me/deactivate
router.post('/me/deactivate', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    await User.updateOne({ userId: req.userId }, { $set: { accountStatus: 'deactivated' } });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

// DELETE /api/users/me
router.delete('/me', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const uid = req.userId;
    const tasks = [
      Post.deleteMany({ authorId: uid }),
      Story.deleteMany({ authorId: uid }),
      VideoReel.deleteMany({ authorId: uid }),
      Comment.deleteMany({ authorId: uid }),
      GameChallenge.deleteMany({ creatorId: uid }),
      LiveRoom.deleteMany({ hostId: uid }),
      LiveMessage.deleteMany({ senderId: uid }),
      ChatThread.deleteMany({ participantIds: uid, isGroup: false }),
      ChatMessage.deleteMany({ senderId: uid }),
      MarketplaceListing.deleteMany({ sellerId: uid }),
      WalletTransaction.deleteMany({ userId: uid }),
      WithdrawRecord.deleteMany({ userId: uid }),
      UserNotification.deleteMany({ userId: uid }),
      LoginSession.deleteMany({ userId: uid }),
      SafetyListEntry.deleteMany({ $or: [{ userId: uid }, { targetUserId: uid }] }),
      UserLike.deleteMany({ userId: uid }),
      UserFollow.deleteMany({ $or: [{ userId: uid }, { targetUserId: uid }] }),
      HiddenPost.deleteMany({ userId: uid }),
      SavedPost.deleteMany({ userId: uid }),
      FriendRequest.deleteMany({ $or: [{ senderId: uid }, { receiverId: uid }] }),
      Friendship.deleteMany({ userIds: uid }),
      ContentReport.deleteMany({ reporterId: uid }),
      User.deleteOne({ userId: uid }),
      revokeJwtToken(req.authTokenPayload)
    ];
    if (req.user && req.user.email) {
      tasks.push(VerificationCode.deleteMany({ target: req.user.email }));
    }
    await Promise.all(tasks);
    await logSecurityEvent({
      userId: uid,
      action: 'ACCOUNT_PERMANENTLY_DELETED',
      severity: 'info',
      req
    });
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

// GET /api/users/me/export
router.get('/me/export', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const uid = req.userId;
    const [posts, videos, comments, messages, transactions, withdrawals, safetyList] = await Promise.all([
      Post.find({ authorId: uid }).lean(),
      VideoReel.find({ authorId: uid }).lean(),
      Comment.find({ authorId: uid }).lean(),
      ChatMessage.find({ senderId: uid }).lean(),
      WalletTransaction.find({ userId: uid }).lean(),
      WithdrawRecord.find({ userId: uid }).select('-ip -deviceKey').lean(),
      SafetyListEntry.find({ userId: uid }).lean()
    ]);
    return res.json({
      app: 'WeApp',
      exportedAtMillis: Date.now(),
      profile: toPrivateUser(req.user),
      posts: posts.map((p) => serializeEntity(p)),
      videos: videos.map((v) => serializeEntity(v)),
      comments: comments.map((c) => serializeEntity(c)),
      chatMessages: messages.map((m) => serializeEntity(m)),
      walletTransactions: transactions.map((t) => serializeEntity(t)),
      withdrawals: withdrawals.map((w) => serializeEntity(w)),
      safetyList: safetyList.map((s) => serializeEntity(s))
    });
  } catch (err) {
    return next(err);
  }
});

// POST /api/users/:targetId/follow & DELETE /api/users/:targetId/follow
router.post('/:targetId/follow', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const uid = req.userId;
    const targetUserId = cleanString(req.params.targetId, 64);
    const targetName = cleanString(req.body.targetName, 50, 'WeApp User');
    if (!targetUserId || targetUserId === uid) {
      return res.json({ ok: true });
    }
    if (await areUsersBlocked(uid, targetUserId)) {
      return res.status(403).json({ error: 'Cannot follow this user due to block settings.' });
    }
    const existing = await UserFollow.findOne({ userId: uid, targetUserId });
    if (!existing) {
      await UserFollow.create({ userId: uid, targetUserId, targetName });
      const callerName = req.user.displayName || req.user.name || req.user.username || 'Someone';
      await Promise.all([
        User.updateOne(
          { userId: uid },
          { $inc: { followingCount: 1 }, $addToSet: { following: targetUserId } }
        ),
        User.updateOne(
          { $or: [{ userId: targetUserId }, { firebaseUid: targetUserId }] },
          { $inc: { followersCount: 1 }, $addToSet: { followers: uid } }
        ),
        sendFCM(targetUserId, 'New Follower', `${callerName} started following you`, {
          type: 'follow',
          senderUid: uid,
          senderName: callerName
        })
      ]);
    }
    return res.json({ following: true });
  } catch (err) {
    return next(err);
  }
});

router.delete('/:targetId/follow', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const uid = req.userId;
    const targetUserId = cleanString(req.params.targetId, 64);
    const deleted = await UserFollow.findOneAndDelete({ userId: uid, targetUserId });
    if (deleted) {
      await Promise.all([
        User.updateOne(
          { userId: uid },
          { $inc: { followingCount: -1 }, $pull: { following: targetUserId } }
        ),
        User.updateOne(
          { $or: [{ userId: targetUserId }, { firebaseUid: targetUserId }] },
          { $inc: { followersCount: -1 }, $pull: { followers: uid } }
        ),
        User.updateOne({ userId: uid, followingCount: { $lt: 0 } }, { $set: { followingCount: 0 } }),
        User.updateOne(
          { $or: [{ userId: targetUserId }, { firebaseUid: targetUserId }], followersCount: { $lt: 0 } },
          { $set: { followersCount: 0 } }
        )
      ]);
    }
    return res.json({ following: false });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
