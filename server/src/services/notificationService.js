const { User, UserFollow, UserNotification, serializeEntity } = require('../models');
const { admin, hasServiceAccount } = require('../config/firebase');
const { areUsersBlocked } = require('../utils/blocks');
const { emitToUser, isUserViewingChat } = require('../realtime/socketServer');

const ANDROID_ACCENT_COLOR = '#7B2FF7';

const CHANNEL_MESSAGES = 'weapp_messages';
const CHANNEL_CALLS = 'weapp_calls';
const CHANNEL_LIKES_COMMENTS = 'weapp_likes_comments';
const CHANNEL_FOLLOWS = 'weapp_follows';
const GROUP_CHATS = 'weapp_chats';
const GROUP_SOCIAL = 'weapp_social';

function resolveChannelId(notifType) {
  if (notifType === 'chat_message' || notifType === 'chat') return CHANNEL_MESSAGES;
  if (notifType === 'follow' || notifType === 'friend_request' || notifType === 'friend_accepted') {
    return CHANNEL_FOLLOWS;
  }
  return CHANNEL_LIKES_COMMENTS;
}

function resolvePayloadType(notifType) {
  if (notifType === 'chat_message' || notifType === 'chat') return 'chat';
  if (notifType === 'reel_like' || notifType === 'reel_comment' || notifType === 'following_reel') return 'reel';
  if (notifType === 'like' || notifType === 'comment' || notifType === 'following_post') return 'post';
  if (notifType === 'follow' || notifType === 'friend_request' || notifType === 'friend_accepted') return 'profile';
  return String(notifType || 'general');
}

function resolveNotificationGroup(payloadType, notifType) {
  if (payloadType === 'chat' || notifType === 'chat_message' || notifType === 'chat') {
    return GROUP_CHATS;
  }
  if (
    payloadType === 'post' ||
    payloadType === 'reel' ||
    payloadType === 'profile' ||
    [
      'like',
      'comment',
      'follow',
      'reel_like',
      'reel_comment',
      'following_post',
      'following_reel',
      'friend_request',
      'friend_accepted'
    ].includes(notifType)
  ) {
    return GROUP_SOCIAL;
  }
  return '';
}

function shouldDeliverCategory(user, notifType) {
  if (!user) return true;
  if (notifType === 'like' || notifType === 'reel_like') return user.notifLikes !== false;
  if (notifType === 'comment' || notifType === 'reel_comment') return user.notifComments !== false;
  if (notifType === 'follow') return user.notifFollows !== false;
  if (notifType === 'following_post' || notifType === 'following_reel') return Boolean(user.notifFollowingPosts);
  if (notifType === 'chat_message' || notifType === 'chat') return user.notifMessages !== false;
  if (notifType === 'challenge') return user.notifChallenges !== false;
  if (notifType === 'live') return user.notifLive !== false;
  if (notifType === 'friend_request' || notifType === 'friend_accepted') return user.notifFriendRequests !== false;
  return true;
}

function isInvalidFcmTokenError(err) {
  const code = String(err?.code || err?.errorInfo?.code || '').toLowerCase();
  const msg = String(err?.message || '').toLowerCase();
  return (
    code.includes('registration-token-not-registered') ||
    code.includes('invalid-registration-token') ||
    code.includes('invalid-argument') && msg.includes('registration token') ||
    msg.includes('requested entity was not found') ||
    msg.includes('notregistered')
  );
}

async function removeInvalidFcmToken(userId, badToken) {
  if (!userId || !badToken) return;
  try {
    await User.updateOne({ userId }, { $pull: { fcmTokens: badToken } });
    await User.updateOne({ userId, fcmToken: badToken }, { $set: { fcmToken: '' } });
  } catch (err) {
    console.warn('[PUSH_FCM] Failed cleaning invalid token:', err?.message || err);
  }
}

function collectUniqueTokens(user) {
  const out = new Set();
  if (Array.isArray(user?.fcmTokens)) {
    for (const t of user.fcmTokens) {
      const clean = String(t || '').trim();
      if (clean) out.add(clean);
    }
  }
  const legacy = String(user?.fcmToken || '').trim();
  if (legacy) out.add(legacy);
  return Array.from(out);
}

function buildFcmDataMap({
  payloadType,
  notifType,
  targetId,
  notificationId,
  title,
  body,
  actorId = '',
  actorName = '',
  avatarUrl,
  badge,
  isMuted,
  soundEnabled = true,
  vibrationEnabled = true,
  channelId,
  chatMeta = null
}) {
  const group = resolveNotificationGroup(payloadType, notifType);
  const data = {
    type: String(payloadType || 'general'),
    notifType: String(notifType || 'system'),
    id: String(targetId || ''),
    targetId: String(targetId || ''),
    notificationId: String(notificationId || ''),
    title: String(title || 'WeApp'),
    body: String(body || ''),
    avatarUrl: String(avatarUrl || ''),
    actorId: String(actorId || ''),
    actorName: String(actorName || ''),
    badge: String(Number.isFinite(badge) ? Math.max(0, Math.floor(badge)) : 0),
    muted: isMuted ? 'true' : 'false',
    sound: soundEnabled ? 'true' : 'false',
    vibration: vibrationEnabled ? 'true' : 'false',
    channelId: String(channelId || CHANNEL_LIKES_COMMENTS),
    group: String(group || '')
  };
  if (payloadType === 'chat' && targetId) {
    const safeChatId = String(chatMeta?.chatId || targetId);
    const safeSenderUid = String(chatMeta?.senderUid || actorId || '');
    const safeSenderName = String(chatMeta?.senderName || actorName || '');
    const safeSenderPhoto = String(chatMeta?.senderPhoto ?? avatarUrl ?? '');
    const safeMessageType = String(chatMeta?.messageType || 'text');
    const safeImageUrl = safeMessageType === 'image' ? String(chatMeta?.imageUrl || '') : '';
    const safeVoiceDuration = Number.isFinite(Number(chatMeta?.voiceDuration))
      ? Math.max(0, Math.floor(Number(chatMeta.voiceDuration)))
      : 0;
    const safeSentAt = Number.isFinite(Number(chatMeta?.sentAt))
      ? Math.floor(Number(chatMeta.sentAt))
      : Date.now();
    data.chatId = safeChatId;
    data.conversationId = safeChatId;
    data.messageId = String(chatMeta?.messageId || notificationId || '');
    data.senderUid = safeSenderUid;
    data.senderName = safeSenderName;
    data.senderPhoto = safeSenderPhoto;
    data.messageText = String(chatMeta?.messageText ?? body ?? '');
    data.messageType = safeMessageType;
    data.imageUrl = safeImageUrl;
    data.voiceDuration = String(safeVoiceDuration);
    data.sentAt = String(safeSentAt);
    data.isGroup = chatMeta?.isGroup ? 'true' : 'false';
    data.groupName = String(chatMeta?.groupName || '');
  }
  if (payloadType === 'post' && targetId) data.postId = String(targetId);
  if (payloadType === 'reel' && targetId) data.reelId = String(targetId);
  if (payloadType === 'profile' && targetId) data.userId = String(targetId);
  return data;
}

async function sendFcmToUserTokens({
  receiverId,
  tokens,
  title,
  body,
  dataMap,
  channelId,
  badge = 0,
  soundEnabled = true,
  vibrationEnabled = true,
  isMuted = false,
  avatarUrl = ''
}) {
  if (!Array.isArray(tokens) || tokens.length === 0) return { sent: 0 };
  if (!hasServiceAccount) {
    return { sent: 0, skipped: 'missing_service_account' };
  }

  const safeBadge = Number.isFinite(badge) ? Math.max(0, Math.floor(badge)) : 0;
  // Data-only on Android for chats and social alerts so WeAppFirebaseMessagingService.onMessageReceived
  // always executes (even when the app is killed) to persist unread rows, build MessagingStyle, attach
  // Reply / Mark-as-Read actions, and compute real group summaries.
  const androidDataOnly =
    dataMap?.type === 'chat' ||
    dataMap?.type === 'call' ||
    dataMap?.type === 'call_end' ||
    dataMap?.group === GROUP_SOCIAL;
  let sentCount = 0;

  await Promise.all(
    tokens.map(async (token) => {
      try {
        const message = {
          token,
          data: dataMap,
          android: {
            priority: 'high'
          },
          apns: {
            headers: {
              'apns-priority': isMuted ? '5' : '10'
            },
            payload: {
              aps: {
                badge: safeBadge,
                ...(isMuted
                  ? { 'content-available': 1 }
                  : {
                      alert: { title, body },
                      ...(soundEnabled ? { sound: 'default' } : {})
                    })
              }
            }
          }
        };

        if (!isMuted && !androidDataOnly) {
          message.notification = {
            title,
            body,
            ...(avatarUrl ? { imageUrl: avatarUrl } : {})
          };
          message.android.notification = {
            channelId,
            color: ANDROID_ACCENT_COLOR,
            notificationCount: safeBadge > 0 ? safeBadge : undefined,
            ...(soundEnabled ? { sound: 'default' } : {}),
            ...(vibrationEnabled ? { defaultVibrateTimings: true } : {}),
            ...(avatarUrl ? { imageUrl: avatarUrl } : {})
          };
        }

        await admin.messaging().send(message);
        sentCount += 1;
      } catch (err) {
        if (isInvalidFcmTokenError(err)) {
          await removeInvalidFcmToken(receiverId, token);
        } else {
          console.warn('[PUSH_FCM] Delivery error:', err?.code || '', err?.message || err);
        }
      }
    })
  );

  return { sent: sentCount, provider: 'firebase-admin' };
}

/**
 * Persists a notification in MongoDB, emits real-time Socket.IO `notification:push`
 * to active sockets, and delivers FCM push to all registered device tokens via firebase-admin.
 */
async function notifyUser({
  receiverId,
  actorId,
  actorName = 'WeApp',
  avatarUrl = '',
  notifType = 'system',
  title = 'WeApp',
  body = 'New activity on WeApp',
  targetId = '',
  badge = null,
  isChatMuted = false,
  skipIfViewingChat = true,
  persistNotification = true,
  chatMeta = null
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
      .select('userId firebaseUid fcmToken fcmTokens notifPush notifSound notifVibration mutedUsers notifLikes notifComments notifFollows notifFollowingPosts notifMessages notifGroupMessages notifChallenges notifLive notifFriendRequests')
      .lean();

    if (!receiver) return { ok: false, skipped: true };

    const canonicalReceiverId = receiver.userId || cleanReceiver;
    if (cleanActor && cleanActor === canonicalReceiverId && !['system', 'security', 'wallet', 'plan'].includes(notifType)) {
      return { ok: false, skipped: true };
    }

    const isUserMuted = cleanActor && Array.isArray(receiver.mutedUsers) && receiver.mutedUsers.includes(cleanActor);
    const isGroupMutedGlobal = Boolean(chatMeta?.isGroup) && receiver.notifGroupMessages === false;
    if (isUserMuted || isGroupMutedGlobal || !shouldDeliverCategory(receiver, notifType)) {
      return { ok: false, mutedOrDisabled: true };
    }

    const payloadType = resolvePayloadType(notifType);
    const channelId = resolveChannelId(notifType);
    const isViewingThisChat =
      skipIfViewingChat && payloadType === 'chat' && targetId && isUserViewingChat(canonicalReceiverId, targetId);

    let serialized = {
      id: `notif_${Date.now()}`,
      userId: canonicalReceiverId,
      actorId: cleanActor || canonicalReceiverId,
      actorName: String(actorName || 'WeApp'),
      avatarUrl: String(avatarUrl || ''),
      notifType: String(notifType || 'system'),
      title: String(title || 'WeApp'),
      body: String(body || ''),
      targetId: String(targetId || ''),
      readFlag: Boolean(isViewingThisChat),
      createdAt: Date.now()
    };

    if (persistNotification && !isViewingThisChat) {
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
      serialized = {
        ...serializeEntity(doc.toObject()),
        avatarUrl: String(avatarUrl || '')
      };
    }

    // Never push or show banner for a chat the recipient is currently viewing
    if (isViewingThisChat) {
      return { ok: true, skippedViewingChat: true };
    }

    const roomIds = [canonicalReceiverId, receiver.firebaseUid].filter(Boolean);
    const pushEnabled = receiver.notifPush !== false;
    const soundEnabled = receiver.notifSound !== false && !isChatMuted;
    const vibrationEnabled = receiver.notifVibration !== false && !isChatMuted;

    const dataMap = buildFcmDataMap({
      payloadType,
      notifType: serialized.notifType,
      targetId: serialized.targetId,
      notificationId: String(serialized.id || ''),
      title: serialized.title,
      body: serialized.body,
      actorId: serialized.actorId,
      actorName: serialized.actorName,
      avatarUrl,
      badge: badge ?? 0,
      isMuted: isChatMuted,
      soundEnabled,
      vibrationEnabled,
      channelId,
      chatMeta
    });

    // Real-time Socket.IO notification event (skip banner if muted)
    if (pushEnabled && !isChatMuted) {
      emitToUser(roomIds, 'notification:push', {
        ...serialized,
        ...dataMap,
        type: payloadType
      });
    }

    const tokens = collectUniqueTokens(receiver);
    if (pushEnabled && tokens.length > 0) {
      await sendFcmToUserTokens({
        receiverId: canonicalReceiverId,
        tokens,
        title: serialized.title,
        body: serialized.body,
        dataMap,
        channelId,
        badge: badge ?? 0,
        soundEnabled,
        vibrationEnabled,
        isMuted: isChatMuted,
        avatarUrl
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
        avatarUrl: payload.avatarUrl || '',
        notifType: payload.notifType || payload.type || 'system',
        title: payload.title,
        body: payload.body,
        targetId: payload.targetId || '',
        badge: typeof payload.getBadge === 'function' ? payload.getBadge(receiverId) : payload.badge,
        isChatMuted: typeof payload.isMutedFor === 'function' ? payload.isMutedFor(receiverId) : Boolean(payload.isChatMuted),
        skipIfViewingChat: payload.skipIfViewingChat !== false,
        persistNotification: payload.persistNotification !== false,
        chatMeta: payload.chatMeta || null
      })
    )
  );
}

/**
 * Sends push ONLY to followers who explicitly enabled `notifFollowingPosts`.
 * Everyone else gets silent badge updates via `feed:new_post` / `feed:new_reel`.
 */
async function notifyFollowersOfNewContent({
  authorId,
  authorName,
  avatarUrl = '',
  kind = 'post', // 'post' | 'reel'
  targetId,
  previewText = '',
  allowedReceiverIds = null
}) {
  try {
    if (!authorId || !targetId) return { ok: false, skipped: true };
    const followRows = await UserFollow.find({ targetUserId: authorId }).select('userId').limit(500).lean();
    const allowedSet = allowedReceiverIds
      ? (allowedReceiverIds instanceof Set ? allowedReceiverIds : new Set(allowedReceiverIds))
      : null;
    const followerIds = followRows
      .map((r) => String(r.userId || '').trim())
      .filter((id) => id && id !== authorId && (!allowedSet || allowedSet.has(id)));
    if (followerIds.length === 0) return { ok: true, notified: 0 };

    const optedInUsers = await User.find({
      userId: { $in: followerIds },
      notifFollowingPosts: true,
      notifPush: { $ne: false },
      accountStatus: { $ne: 'deleted' }
    })
      .select('userId')
      .lean();

    if (optedInUsers.length === 0) return { ok: true, notified: 0 };

    const notifType = kind === 'reel' ? 'following_reel' : 'following_post';
    const title = kind === 'reel' ? `${authorName} posted a new reel` : `${authorName} shared a new post`;
    const body = String(previewText || (kind === 'reel' ? 'Tap to watch on WeApp' : 'Tap to read on WeApp')).slice(0, 120);

    await Promise.all(
      optedInUsers.map((u) =>
        notifyUser({
          receiverId: u.userId,
          actorId: authorId,
          actorName: authorName,
          avatarUrl,
          notifType,
          title,
          body,
          targetId,
          persistNotification: true
        })
      )
    );
    return { ok: true, notified: optedInUsers.length };
  } catch (err) {
    console.warn('[PUSH_FOLLOWERS] Error:', err?.message || err);
    return { ok: false, error: err?.message };
  }
}

async function sendIncomingCallPush({
  receiverId,
  callerId,
  callerName,
  callerPhoto = '',
  chatId,
  callId,
  callType = 'voice'
}) {
  try {
    const cleanReceiver = String(receiverId || '').trim();
    if (!cleanReceiver || !callId || !callerId) return { sent: 0, skipped: true };
    if (await areUsersBlocked(cleanReceiver, callerId)) return { sent: 0, blocked: true };

    const receiver = await User.findOne({ userId: cleanReceiver })
      .select('userId fcmToken fcmTokens')
      .lean();
    const tokens = collectUniqueTokens(receiver);
    if (tokens.length === 0) return { sent: 0, skipped: 'no_tokens' };

    const safeType = callType === 'video' ? 'video' : 'voice';
    const dataMap = {
      type: 'call',
      callId: String(callId),
      chatId: String(chatId || ''),
      callType: safeType,
      callerId: String(callerId),
      callerName: String(callerName || 'WeApp User'),
      callerPhoto: String(callerPhoto || ''),
      channelId: CHANNEL_CALLS,
      sentAt: String(Date.now())
    };
    const title = String(callerName || 'WeApp User');
    const body = safeType === 'video' ? 'Incoming video call' : 'Incoming voice call';

    return await sendFcmToUserTokens({
      receiverId: cleanReceiver,
      tokens,
      title,
      body,
      dataMap,
      channelId: CHANNEL_CALLS,
      badge: 0,
      soundEnabled: true,
      vibrationEnabled: true,
      isMuted: false,
      avatarUrl: String(callerPhoto || '')
    });
  } catch (err) {
    console.warn('[CALL_FCM] Incoming call push failed:', err?.message || err);
    return { sent: 0, error: err?.message || 'push_failed' };
  }
}

async function sendCallEndedPush({ receiverId, callId, reason = 'ended' }) {
  try {
    const cleanReceiver = String(receiverId || '').trim();
    if (!cleanReceiver || !callId) return { sent: 0, skipped: true };
    const receiver = await User.findOne({ userId: cleanReceiver })
      .select('userId fcmToken fcmTokens')
      .lean();
    const tokens = collectUniqueTokens(receiver);
    if (tokens.length === 0) return { sent: 0 };

    return await sendFcmToUserTokens({
      receiverId: cleanReceiver,
      tokens,
      title: '',
      body: '',
      dataMap: {
        type: 'call_end',
        callId: String(callId),
        reason: String(reason || 'ended'),
        sentAt: String(Date.now())
      },
      channelId: CHANNEL_CALLS,
      badge: 0,
      soundEnabled: false,
      vibrationEnabled: false,
      isMuted: true
    });
  } catch (err) {
    console.warn('[CALL_FCM] Call end push failed:', err?.message || err);
    return { sent: 0 };
  }
}

module.exports = {
  notifyUser,
  notifyUsers,
  notifyFollowersOfNewContent,
  sendIncomingCallPush,
  sendCallEndedPush,
  isInvalidFcmTokenError,
  removeInvalidFcmToken,
  resolveChannelId,
  resolvePayloadType,
  resolveNotificationGroup,
  buildFcmDataMap,
  shouldDeliverCategory,
  CHANNEL_MESSAGES,
  CHANNEL_CALLS,
  CHANNEL_LIKES_COMMENTS,
  CHANNEL_FOLLOWS,
  GROUP_CHATS,
  GROUP_SOCIAL,
  ANDROID_ACCENT_COLOR
};
