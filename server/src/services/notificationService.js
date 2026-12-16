const { User, UserNotification, serializeEntity } = require('../models');
const { admin, hasServiceAccount } = require('../config/firebase');
const { areUsersBlocked } = require('../utils/blocks');
const { emitToUser } = require('../realtime/socketServer');

function shouldDeliverCategory(user, notifType) {
  if (!user) return true;
  if (notifType === 'like' || notifType === 'reel_like') return user.notifLikes !== false;
  if (notifType === 'comment' || notifType === 'reel_comment') return user.notifComments !== false;
  if (notifType === 'follow') return user.notifFollows !== false;
  if (notifType === 'chat_message' || notifType === 'chat') return user.notifMessages !== false;
  if (notifType === 'challenge') return user.notifChallenges !== false;
  if (notifType === 'live') return user.notifLive !== false;
  if (notifType === 'friend_request' || notifType === 'friend_accepted') return user.notifFriendRequests !== false;
  return true;
}

async function sendOptionalFcm(fcmToken, title, body, dataMap) {
  if (!fcmToken) return { sent: false };
  try {
    if (hasServiceAccount) {
      await admin.messaging().send({
        token: fcmToken,
        notification: { title, body },
        data: dataMap,
        android: { priority: 'high' }
      });
      return { sent: true, provider: 'firebase-admin' };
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
          notification: { title, body },
          data: dataMap
        })
      });
      return { sent: resp.ok, provider: 'fcm-legacy' };
    }
  } catch (err) {
    console.warn('[PUSH_FCM] Skipped:', err?.message || err);
  }
  return { sent: false };
}

/**
 * Persists a notification in MongoDB, emits a real-time Socket.IO `notification:push`
 * to the recipient's active sockets, and triggers optional FCM push when offline.
 */
async function notifyUser({
  receiverId,
  actorId,
  actorName = 'WeApp',
  notifType = 'system',
  title = 'WeApp',
  body = 'New activity on WeApp',
  targetId = '',
  persistNotification = true
}) {
  try {
    const cleanReceiver = String(receiverId || '').trim();
    const cleanActor = String(actorId || '').trim();
    if (!cleanReceiver) return { ok: false, skipped: true };
    if (cleanActor && cleanActor === cleanReceiver && !['system', 'security', 'wallet', 'plan'].includes(notifType)) {
      return { ok: false, skipped: true };
    }

    if (cleanActor && cleanActor !== cleanReceiver && (await areUsersBlocked(cleanReceiver, cleanActor))) {
      return { ok: false, blocked: true };
    }

    const receiver = await User.findOne({
      $or: [{ userId: cleanReceiver }, { firebaseUid: cleanReceiver }],
      accountStatus: { $ne: 'deleted' }
    })
      .select('userId firebaseUid fcmToken notifPush mutedUsers notifLikes notifComments notifFollows notifMessages notifChallenges notifLive notifFriendRequests')
      .lean();

    if (!receiver) return { ok: false, skipped: true };

    const canonicalReceiverId = receiver.userId || cleanReceiver;
    if (cleanActor && cleanActor === canonicalReceiverId && !['system', 'security', 'wallet', 'plan'].includes(notifType)) {
      return { ok: false, skipped: true };
    }

    const isMuted = cleanActor && Array.isArray(receiver.mutedUsers) && receiver.mutedUsers.includes(cleanActor);
    if (isMuted || !shouldDeliverCategory(receiver, notifType)) {
      return { ok: false, mutedOrDisabled: true };
    }

    let serialized = {
      id: `notif_${Date.now()}`,
      userId: canonicalReceiverId,
      actorId: cleanActor || canonicalReceiverId,
      actorName: String(actorName || 'WeApp'),
      notifType: String(notifType || 'system'),
      title: String(title || 'WeApp'),
      body: String(body || ''),
      targetId: String(targetId || ''),
      readFlag: false,
      createdAt: Date.now()
    };

    if (persistNotification) {
      const doc = await UserNotification.create({
        receiverUid: receiver.firebaseUid || canonicalReceiverId,
        userId: canonicalReceiverId,
        senderUid: cleanActor || canonicalReceiverId,
        actorId: cleanActor || canonicalReceiverId,
        actorName: serialized.actorName,
        type: serialized.notifType,
        notifType: serialized.notifType,
        title: serialized.title,
        body: serialized.body,
        targetId: serialized.targetId,
        postId: serialized.targetId,
        isRead: false,
        readFlag: false
      });
      serialized = serializeEntity(doc.toObject());
    }

    const roomIds = [canonicalReceiverId, receiver.firebaseUid].filter(Boolean);
    const pushEnabled = receiver.notifPush !== false;

    // Real-time Socket.IO push notification delivery
    if (pushEnabled) {
      emitToUser(roomIds, 'notification:push', {
        ...serialized,
        type: serialized.notifType
      });
    }

    if (pushEnabled && receiver.fcmToken) {
      await sendOptionalFcm(receiver.fcmToken.trim(), serialized.title, serialized.body, {
        type: serialized.notifType,
        targetId: serialized.targetId,
        notificationId: String(serialized.id || ''),
        title: serialized.title,
        body: serialized.body
      });
    }

    return { ok: true, notification: serialized };
  } catch (err) {
    console.warn('[NOTIFICATION_SERVICE] Error:', err?.message || err);
    return { ok: false, error: err?.message };
  }
}

async function notifyUsers(recipientIds, payload, excludeUserId = '') {
  if (!Array.isArray(recipientIds) || recipientIds.length === 0) return [];
  const uniqueIds = Array.from(
    new Set(recipientIds.map((id) => String(id || '').trim()).filter((id) => id && id !== excludeUserId))
  );
  return Promise.all(
    uniqueIds.map((receiverId) =>
      notifyUser({
        receiverId,
        actorId: payload.actorId || excludeUserId,
        actorName: payload.actorName,
        notifType: payload.notifType || payload.type || 'system',
        title: payload.title,
        body: payload.body,
        targetId: payload.targetId || '',
        persistNotification: payload.persistNotification !== false
      })
    )
  );
}

module.exports = {
  notifyUser,
  notifyUsers
};
