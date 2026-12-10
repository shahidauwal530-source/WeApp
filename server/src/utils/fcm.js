const { User, Notification } = require('../models');
const { admin, hasServiceAccount } = require('../config/firebase');
const { areUsersBlocked } = require('./blocks');

function stringifyDataMap(data = {}) {
  const out = {};
  if (!data || typeof data !== 'object') return out;
  for (const [k, v] of Object.entries(data)) {
    if (v !== undefined && v !== null) {
      out[String(k)] = String(v);
    }
  }
  return out;
}

/**
 * Saves an in-app Notification record in MongoDB and sends an FCM push notification
 * via firebase-admin (or legacy FCM_SERVER_KEY if serviceAccountKey is unavailable).
 * Never throws so caller routes remain resilient.
 */
async function sendFCM(receiverUid, title, body, data = {}) {
  try {
    const cleanReceiver = typeof receiverUid === 'string' ? receiverUid.trim() : '';
    if (!cleanReceiver) return { sent: false, reason: 'Missing receiverUid' };

    const senderUid = typeof data.senderUid === 'string' ? data.senderUid.trim() : '';
    if (senderUid && senderUid === cleanReceiver) {
      return { sent: false, skipped: true };
    }

    if (senderUid && (await areUsersBlocked(cleanReceiver, senderUid))) {
      return { sent: false, blocked: true };
    }

    const receiver = await User.findOne({
      $or: [{ firebaseUid: cleanReceiver }, { userId: cleanReceiver }],
      accountStatus: { $ne: 'deleted' }
    })
      .select('userId firebaseUid fcmToken notifPush mutedUsers')
      .lean();

    if (!receiver) {
      return { sent: false, reason: 'Receiver not found' };
    }

    const canonicalReceiverId = receiver.firebaseUid || receiver.userId || cleanReceiver;
    const isMuted = senderUid && Array.isArray(receiver.mutedUsers) && receiver.mutedUsers.includes(senderUid);

    const notifType = String(data.type || 'system');
    const postId = String(data.postId || data.targetId || '');
    const actorName = String(data.senderName || 'WeApp');

    const notificationDoc = await Notification.create({
      receiverUid: canonicalReceiverId,
      userId: receiver.userId || canonicalReceiverId,
      senderUid: senderUid || canonicalReceiverId,
      actorId: senderUid || canonicalReceiverId,
      actorName,
      type: notifType,
      notifType,
      title: String(title || 'WeApp'),
      body: String(body || 'New activity on WeApp'),
      postId,
      isRead: false,
      readFlag: false
    });

    if (isMuted || receiver.notifPush === false) {
      return { sent: false, notificationId: String(notificationDoc._id), pushSkipped: true };
    }

    const fcmToken = (receiver.fcmToken || '').trim();
    if (!fcmToken) {
      return { sent: false, notificationId: String(notificationDoc._id), reason: 'No FCM token registered' };
    }

    const stringData = stringifyDataMap({
      ...data,
      title: String(title || 'WeApp'),
      body: String(body || ''),
      notificationId: String(notificationDoc._id)
    });

    if (hasServiceAccount) {
      await admin.messaging().send({
        token: fcmToken,
        notification: {
          title: String(title || 'WeApp'),
          body: String(body || '')
        },
        data: stringData,
        android: {
          priority: 'high'
        }
      });
      return { sent: true, provider: 'firebase-admin', notificationId: String(notificationDoc._id) };
    }

    const legacyKey = (process.env.FCM_SERVER_KEY || '').trim();
    if (legacyKey && typeof fetch === 'function') {
      const resp = await fetch('https://fcm.googleapis.com/fcm/send', {
        method: 'POST',
        signal: AbortSignal.timeout(10000),
        headers: {
          'Content-Type': 'application/json',
          Authorization: `key=${legacyKey}`
        },
        body: JSON.stringify({
          to: fcmToken,
          priority: 'high',
          notification: {
            title: String(title || 'WeApp'),
            body: String(body || '')
          },
          data: stringData
        })
      });
      return { sent: resp.ok, provider: 'fcm-legacy', notificationId: String(notificationDoc._id) };
    }

    return { sent: false, notificationId: String(notificationDoc._id), reason: 'FCM credentials not configured' };
  } catch (err) {
    console.warn('[FCM] Notification send skipped:', err?.message || err);
    return { sent: false, reason: err?.message || 'FCM send error' };
  }
}

module.exports = { sendFCM };
