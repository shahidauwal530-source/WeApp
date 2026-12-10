const { User, SafetyListEntry } = require('../models');
const { admin, hasServiceAccount } = require('../config/firebase');

/**
 * Sends a push notification to multiple users via firebase-admin (or legacy FCM_SERVER_KEY).
 * Never throws or fails the caller API request.
 */
async function sendPushToUsers(userIds, payload, excludeUserId = '') {
  try {
    if (!Array.isArray(userIds) || userIds.length === 0) return;
    const legacyKey = (process.env.FCM_SERVER_KEY || '').trim();
    if (!hasServiceAccount && !legacyKey) return;

    const recipients = Array.from(
      new Set(userIds.filter((id) => typeof id === 'string' && id.trim() && id !== excludeUserId))
    );
    if (recipients.length === 0) return;

    const blockedOrMuted = excludeUserId
      ? await SafetyListEntry.find({
          userId: { $in: recipients },
          targetUserId: excludeUserId
        })
          .select('userId')
          .lean()
      : [];
    const suppressedSet = new Set(blockedOrMuted.map((b) => b.userId));
    const eligibleIds = recipients.filter((id) => !suppressedSet.has(id));
    if (eligibleIds.length === 0) return;

    const users = await User.find({
      $or: [{ userId: { $in: eligibleIds } }, { firebaseUid: { $in: eligibleIds } }],
      notifPush: { $ne: false },
      fcmToken: { $ne: '' }
    })
      .select('fcmToken blockedUsers mutedUsers')
      .lean();

    const tokens = users
      .filter((u) => {
        if (!excludeUserId) return true;
        const blocked = Array.isArray(u.blockedUsers) && u.blockedUsers.includes(excludeUserId);
        const muted = Array.isArray(u.mutedUsers) && u.mutedUsers.includes(excludeUserId);
        return !blocked && !muted;
      })
      .map((u) => (u.fcmToken || '').trim())
      .filter(Boolean);

    if (tokens.length === 0) return;

    const title = String(payload?.title || 'WeApp');
    const body = String(payload?.body || 'New activity on WeApp');
    const data = {
      type: String(payload?.type || 'sync'),
      targetId: String(payload?.targetId || ''),
      title,
      body
    };

    if (hasServiceAccount) {
      await Promise.allSettled(
        tokens.map((token) =>
          admin.messaging().send({
            token,
            notification: { title, body },
            data,
            android: { priority: 'high' }
          })
        )
      );
      return;
    }

    if (legacyKey && typeof fetch === 'function') {
      await Promise.allSettled(
        tokens.map((token) =>
          fetch('https://fcm.googleapis.com/fcm/send', {
            method: 'POST',
            signal: AbortSignal.timeout(10000),
            headers: {
              'Content-Type': 'application/json',
              Authorization: `key=${legacyKey}`
            },
            body: JSON.stringify({
              to: token,
              priority: 'high',
              notification: { title, body },
              data
            })
          })
        )
      );
    }
  } catch (err) {
    console.warn('[WeApp] Push notification skipped:', err?.message || err);
  }
}

module.exports = { sendPushToUsers };
