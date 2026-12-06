const { User, SafetyListEntry } = require('../models');

/**
 * Sends a lightweight FCM push notification when FCM_SERVER_KEY is configured.
 * If FCM_SERVER_KEY is absent, safely no-ops without failing the API request.
 */
async function sendPushToUsers(userIds, payload, excludeUserId = '') {
  try {
    const serverKey = (process.env.FCM_SERVER_KEY || '').trim();
    if (!serverKey || !Array.isArray(userIds) || userIds.length === 0) return;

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
      userId: { $in: eligibleIds },
      notifPush: { $ne: false },
      fcmToken: { $ne: '' }
    })
      .select('fcmToken')
      .lean();

    const tokens = users.map((u) => (u.fcmToken || '').trim()).filter(Boolean);
    if (tokens.length === 0 || typeof fetch !== 'function') return;

    await Promise.allSettled(
      tokens.map((token) =>
        fetch('https://fcm.googleapis.com/fcm/send', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Authorization: `key=${serverKey}`
          },
          body: JSON.stringify({
            to: token,
            priority: 'high',
            notification: {
              title: String(payload?.title || 'WeApp'),
              body: String(payload?.body || 'New activity on WeApp')
            },
            data: {
              type: String(payload?.type || 'sync'),
              targetId: String(payload?.targetId || ''),
              title: String(payload?.title || 'WeApp'),
              body: String(payload?.body || '')
            }
          })
        })
      )
    );
  } catch (err) {
    console.warn('[WeApp] Push notification skipped:', err?.message || err);
  }
}

module.exports = { sendPushToUsers };
