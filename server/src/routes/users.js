const express = require('express');
const {
  User,
  Post,
  Story,
  VideoReel,
  MarketplaceListing,
  LoginSession,
  WalletTransaction,
  UserNotification,
  SafetyListEntry,
  UserLike,
  UserFollow,
  HiddenPost,
  Comment,
  GameChallenge,
  LiveRoom,
  ChatThread,
  VerificationCode,
  toPrivateUser,
  toPublicUser,
  serializeEntity
} = require('../models');
const { requireDatabase } = require('../config/db');
const { requireAuth } = require('../middleware/auth');
const { cleanString, cleanBoolean } = require('../middleware/sanitize');

const router = express.Router();

// GET /api/users/public
router.get('/public', requireDatabase, requireAuth, async (_req, res, next) => {
  try {
    const docs = await User.find({ visibility: 'public', accountStatus: { $ne: 'deleted' } })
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

    const updates = {
      displayName,
      username,
      dateOfBirth: cleanString(req.body.dateOfBirth, 30),
      gender: cleanString(req.body.gender, 30),
      countryCode: cleanString(req.body.countryCode, 5, req.user.countryCode),
      countryName: cleanString(req.body.countryName, 60, req.user.countryName),
      countryFlag: cleanString(req.body.countryFlag, 12, req.user.countryFlag),
      currencyCode: cleanString(req.body.currencyCode, 6, req.user.currencyCode),
      state: cleanString(req.body.state, 60),
      city: cleanString(req.body.city, 60, req.user.city),
      bio: cleanString(req.body.bio, 200),
      website: cleanString(req.body.website, 150),
      work: cleanString(req.body.work, 100),
      education: cleanString(req.body.education, 100),
      relationshipStatus: cleanString(req.body.relationshipStatus, 40),
      photoUrl: cleanString(req.body.photoUrl, 500),
      coverPhotoUrl: cleanString(req.body.coverPhotoUrl, 500),
      accountStatus: 'active'
    };

    if (email) updates.email = email;
    if (phone) updates.phone = phone;

    if (typeof req.body.emailVerified === 'boolean') {
      updates.emailVerified = req.body.emailVerified;
      if (req.body.emailVerified) {
        updates.emailVerifiedAt = new Date();
      }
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
    if (!email.includes('@')) return res.status(400).json({ error: 'Valid email is required.' });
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
    const updated = await User.findOneAndUpdate(
      { userId: req.userId },
      {
        $set: {
          twoFactorEnabled: cleanBoolean(req.body.twoFactorEnabled, false),
          loginAlertsEnabled: cleanBoolean(req.body.loginAlertsEnabled, true),
          passwordLockEnabled: cleanBoolean(req.body.passwordLockEnabled, false)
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
    const themeMode = ['dark', 'light', 'system'].includes(req.body.themeMode) ? req.body.themeMode : 'dark';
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
    await LoginSession.deleteMany(filter);
    return res.json({ ok: true });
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
      GameChallenge.deleteMany({ creatorId: uid, status: 'open' }),
      LiveRoom.deleteMany({ hostId: uid }),
      ChatThread.deleteMany({ participantIds: uid, isGroup: false }),
      MarketplaceListing.deleteMany({ sellerId: uid }),
      WalletTransaction.deleteMany({ userId: uid }),
      UserNotification.deleteMany({ userId: uid }),
      LoginSession.deleteMany({ userId: uid }),
      SafetyListEntry.deleteMany({ $or: [{ userId: uid }, { targetUserId: uid }] }),
      UserLike.deleteMany({ userId: uid }),
      UserFollow.deleteMany({ $or: [{ userId: uid }, { targetUserId: uid }] }),
      HiddenPost.deleteMany({ userId: uid }),
      User.deleteOne({ userId: uid })
    ];
    if (req.user && req.user.email) {
      tasks.push(VerificationCode.deleteMany({ target: req.user.email }));
    }
    await Promise.all(tasks);
    return res.json({ ok: true });
  } catch (err) {
    return next(err);
  }
});

// GET /api/users/me/export
router.get('/me/export', requireDatabase, requireAuth, async (req, res, next) => {
  try {
    const uid = req.userId;
    const [posts, transactions] = await Promise.all([
      Post.find({ authorId: uid }).lean(),
      WalletTransaction.find({ userId: uid }).lean()
    ]);
    return res.json({
      app: 'WeApp',
      exportedAtMillis: Date.now(),
      profile: toPrivateUser(req.user),
      posts: posts.map((p) => serializeEntity(p)),
      walletTransactions: transactions.map((t) => serializeEntity(t))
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
    const existing = await UserFollow.findOne({ userId: uid, targetUserId });
    if (!existing) {
      await UserFollow.create({ userId: uid, targetUserId, targetName });
      await Promise.all([
        User.updateOne({ userId: uid }, { $inc: { followingCount: 1 } }),
        User.updateOne({ userId: targetUserId }, { $inc: { followersCount: 1 } }),
        UserNotification.create({
          userId: uid,
          actorId: uid,
          actorName: targetName,
          notifType: 'follow',
          title: `Followed ${targetName}`,
          body: `You are now following ${targetName} on WeApp.`,
          readFlag: false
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
        User.updateOne({ userId: uid, followingCount: { $gt: 0 } }, { $inc: { followingCount: -1 } }),
        User.updateOne({ userId: targetUserId, followersCount: { $gt: 0 } }, { $inc: { followersCount: -1 } })
      ]);
    }
    return res.json({ following: false });
  } catch (err) {
    return next(err);
  }
});

module.exports = router;
