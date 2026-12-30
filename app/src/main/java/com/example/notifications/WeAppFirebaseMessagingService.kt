package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import com.example.R
import com.example.calls.WeAppCallManager
import com.example.data.AppEfficiencyState
import com.example.data.PushSyncBus
import com.example.data.UserPreferencesDataStore
import com.example.data.local.UnreadNotificationEntity
import com.example.data.local.WeAppDatabase
import com.example.data.remote.ApiClient
import com.example.data.remote.RegisterPushTokenRequest
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class PushDeepLink(
    val type: String,
    val id: String,
    val conversationId: String = "",
    val postId: String = "",
    val reelId: String = "",
    val userId: String = ""
) {
    val isValid: Boolean get() = type.isNotBlank() && resolvedId.isNotBlank()

    val resolvedId: String
        get() = when (type) {
            "chat", "message" -> conversationId.ifBlank { id }
            "post", "like_post", "comment_post", "following_post" -> postId.ifBlank { id }
            "reel", "video", "like_reel", "comment_reel", "following_reel" -> reelId.ifBlank { id }
            "profile", "follow" -> userId.ifBlank { id }
            else -> id
        }
}

data class InAppPushBanner(
    val id: Long = System.currentTimeMillis(),
    val title: String,
    val body: String,
    val avatarUrl: String = "",
    val deepLink: PushDeepLink
)

object InAppNotificationBus {
    @Volatile
    var activeChatId: String? = null

    private val _banners = MutableSharedFlow<InAppPushBanner>(extraBufferCapacity = 16)
    val banners: SharedFlow<InAppPushBanner> = _banners.asSharedFlow()

    private val _pendingDeepLink = MutableStateFlow<PushDeepLink?>(null)
    val pendingDeepLink: StateFlow<PushDeepLink?> = _pendingDeepLink.asStateFlow()

    fun emitBanner(banner: InAppPushBanner) {
        _banners.tryEmit(banner)
    }

    fun emitDeepLink(deepLink: PushDeepLink?) {
        if (deepLink != null && deepLink.isValid) {
            _pendingDeepLink.value = deepLink
        }
    }

    fun consumeDeepLink() {
        _pendingDeepLink.value = null
    }
}

class WeAppFirebaseMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val clean = token.trim()
        if (clean.isEmpty()) return
        serviceScope.launch {
            val store = UserPreferencesDataStore(applicationContext)
            runCatching { store.setFcmToken(clean) }
            val prefs = runCatching { store.prefsFlow.first() }.getOrNull() ?: return@launch
            val access = prefs.authToken.trim()
            val refresh = prefs.refreshToken.trim()
            if (access.isEmpty() && refresh.isEmpty()) return@launch
            ApiClient.onTokensRotated = { newAccess, newRefresh ->
                kotlinx.coroutines.runBlocking {
                    runCatching { store.updateTokens(newAccess, newRefresh) }
                }
            }
            ApiClient.configure(prefs.apiBaseUrl, access, refresh)
            runCatching {
                ApiClient.service().registerPushToken(RegisterPushTokenRequest(clean))
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val notifType = data["notifType"].orEmpty().ifBlank { data["type"].orEmpty() }
        val payloadType = data["type"].orEmpty().ifBlank { "sync" }

        // Incoming WebRTC call or call cancellation must be handled before chat notification logic
        if (payloadType.equals("call", ignoreCase = true) || notifType.equals("incoming_call", ignoreCase = true)) {
            val callId = data["callId"].orEmpty().trim()
            val chatId = data["chatId"].orEmpty().trim()
            val callerId = data["callerId"].orEmpty().ifBlank { data["senderUid"].orEmpty() }.trim()
            val callerName = data["callerName"].orEmpty().ifBlank { data["senderName"].orEmpty() }.ifBlank { "WeApp User" }
            val callerPhoto = data["callerPhoto"].orEmpty().ifBlank { data["senderPhoto"].orEmpty() }.trim()
            val callType = data["callType"].orEmpty().ifBlank { "voice" }.lowercase()
            if (callId.isBlank() || callerId.isBlank()) return

            if (AppEfficiencyState.isAppInForeground.value) {
                WeAppCallManager.onIncomingCallFromPush(
                    context = applicationContext,
                    callId = callId,
                    chatId = chatId,
                    callerId = callerId,
                    callerName = callerName,
                    callerPhotoUrl = callerPhoto,
                    callType = callType,
                    autoAccept = false
                )
            } else {
                runBlocking(Dispatchers.IO) {
                    showIncomingCallNotification(
                        context = applicationContext,
                        callId = callId,
                        chatId = chatId,
                        callerId = callerId,
                        callerName = callerName,
                        callerPhoto = callerPhoto,
                        callType = callType
                    )
                }
            }
            return
        }

        if (payloadType.equals("call_end", ignoreCase = true) || notifType.equals("call_end", ignoreCase = true)) {
            val callId = data["callId"].orEmpty().trim()
            if (callId.isNotBlank()) {
                cancelCallNotification(applicationContext, callId)
                WeAppCallManager.stopIncomingAlerts()
            }
            PushSyncBus.emitPushEvent("chat:message")
            return
        }

        val isChatMessage = payloadType.equals("chat", ignoreCase = true) ||
            payloadType.equals("message", ignoreCase = true) ||
            notifType.equals("chat_message", ignoreCase = true) ||
            notifType.equals("chat", ignoreCase = true) ||
            !data["chatId"].isNullOrBlank()

        PushSyncBus.emitPushEvent(if (isChatMessage) "chat:message" else notifType.ifBlank { payloadType })

        val isMuted = data["muted"].equals("true", ignoreCase = true)
        val deepLink = parseDeepLinkFromMap(data)

        if (isChatMessage) {
            val chatId = data["chatId"].orEmpty()
                .ifBlank { data["conversationId"].orEmpty() }
                .ifBlank { deepLink?.resolvedId.orEmpty() }
                .trim()
            if (chatId.isBlank()) return

            // Never notify for the chat the user is currently viewing; keep its unread cleared
            if (chatId == InAppNotificationBus.activeChatId) {
                runBlocking(Dispatchers.IO) {
                    clearChatNotifications(applicationContext, chatId)
                }
                return
            }

            // Muted chats do not produce sound, banner, or tray alert
            if (isMuted) return

            val senderUid = data["senderUid"].orEmpty().ifBlank { data["actorId"].orEmpty() }
            val senderName = data["senderName"].orEmpty()
                .ifBlank { data["actorName"].orEmpty() }
                .ifBlank { data["title"].orEmpty() }
                .ifBlank { message.notification?.title.orEmpty() }
                .ifBlank { "WeApp" }
            val senderPhoto = data["senderPhoto"].orEmpty()
                .ifBlank { data["avatarUrl"].orEmpty() }
                .trim()
            val messageType = data["messageType"].orEmpty().ifBlank { "text" }.lowercase()
            val rawMessageText = data["messageText"].orEmpty()
                .ifBlank { data["body"].orEmpty() }
                .ifBlank { message.notification?.body.orEmpty() }
            val imageUrl = data["imageUrl"].orEmpty().trim()
            val voiceDuration = data["voiceDuration"]?.toIntOrNull() ?: 0
            val sentAt = data["sentAt"]?.toLongOrNull() ?: System.currentTimeMillis()
            val isGroup = data["isGroup"].equals("true", ignoreCase = true)
            val groupName = data["groupName"].orEmpty().trim()
            val messageId = data["messageId"].orEmpty()
                .ifBlank { data["notificationId"].orEmpty() }
                .ifBlank { "${chatId}_${senderUid}_${sentAt}" }

            val formattedPreview = formatChatPreviewText(messageType, rawMessageText, voiceDuration)
            val bannerTitle = if (isGroup && groupName.isNotBlank()) groupName else senderName
            val bannerBody = if (isGroup && groupName.isNotBlank()) "$senderName: $formattedPreview" else formattedPreview
            val chatDeepLink = PushDeepLink(type = "chat", id = chatId, conversationId = chatId)

            if (AppEfficiencyState.isAppInForeground.value) {
                InAppNotificationBus.emitBanner(
                    InAppPushBanner(
                        title = bannerTitle,
                        body = bannerBody,
                        avatarUrl = senderPhoto,
                        deepLink = chatDeepLink
                    )
                )
            } else {
                val entity = UnreadNotificationEntity(
                    messageId = messageId,
                    chatId = chatId,
                    senderUid = senderUid,
                    senderName = senderName,
                    senderPhoto = senderPhoto,
                    messageText = rawMessageText,
                    messageType = messageType,
                    imageUrl = imageUrl,
                    voiceDuration = voiceDuration,
                    isGroup = isGroup,
                    groupName = groupName,
                    sentAt = sentAt
                )
                val soundEnabled = !data["sound"].equals("false", ignoreCase = true)
                val vibrationEnabled = !data["vibration"].equals("false", ignoreCase = true)
                runBlocking(Dispatchers.IO) {
                    handleIncomingChatNotification(
                        context = applicationContext,
                        incoming = entity,
                        soundEnabled = soundEnabled,
                        vibrationEnabled = vibrationEnabled
                    )
                }
            }
            return
        }

        // Social & other notifications
        if (isMuted) return

        val title = data["actorName"].orEmpty()
            .ifBlank { data["title"].orEmpty() }
            .ifBlank { message.notification?.title.orEmpty() }
            .ifBlank { "WeApp" }
        val body = data["body"].orEmpty()
            .ifBlank { message.notification?.body.orEmpty() }
            .trim()
        if (body.isEmpty()) return

        val displayTitle = data["title"].orEmpty().ifBlank { title }
        val avatarUrl = data["senderPhoto"].orEmpty()
            .ifBlank { data["avatarUrl"].orEmpty() }
            .trim()
        val channelId = data["channelId"].orEmpty().ifBlank { resolveChannelId(payloadType, notifType) }
        val badgeCount = data["badge"]?.toIntOrNull() ?: 0
        val groupKey = data["group"].orEmpty().ifBlank {
            if (isSocialNotification(payloadType, notifType)) GROUP_SOCIAL else ""
        }

        if (AppEfficiencyState.isAppInForeground.value) {
            if (deepLink != null) {
                InAppNotificationBus.emitBanner(
                    InAppPushBanner(
                        title = displayTitle,
                        body = body,
                        avatarUrl = avatarUrl,
                        deepLink = deepLink
                    )
                )
            }
        } else {
            runBlocking(Dispatchers.IO) {
                val largeIcon = if (avatarUrl.startsWith("http")) {
                    loadCircularAvatarBitmap(avatarUrl)
                } else {
                    null
                }
                val soundEnabled = !data["sound"].equals("false", ignoreCase = true)
                val vibrationEnabled = !data["vibration"].equals("false", ignoreCase = true)
                showSocialNotification(
                    context = applicationContext,
                    title = displayTitle,
                    body = body,
                    channelId = channelId,
                    groupKey = groupKey,
                    deepLink = deepLink,
                    largeIcon = largeIcon,
                    badgeCount = badgeCount,
                    soundEnabled = soundEnabled,
                    vibrationEnabled = vibrationEnabled
                )
            }
        }
    }

    companion object {
        const val CHANNEL_MESSAGES = "weapp_messages"
        const val CHANNEL_MESSAGES_SILENT = "weapp_messages_silent"
        const val CHANNEL_CALLS = "weapp_calls"
        const val CHANNEL_LIKES_COMMENTS = "weapp_likes_comments"
        const val CHANNEL_FOLLOWS = "weapp_follows"
        const val GROUP_CHATS = "weapp_chats"
        const val GROUP_SOCIAL = "weapp_social"
        const val SUMMARY_CHAT_NOTIFICATION_ID = 0x57454150
        const val SUMMARY_SOCIAL_NOTIFICATION_ID = 0x5745534F
        const val ACCENT_COLOR_INT = 0xFF7C3AED.toInt()

        const val EXTRA_TYPE = "push_type"
        const val EXTRA_ID = "push_id"
        const val EXTRA_CONVERSATION_ID = "conversationId"
        const val EXTRA_POST_ID = "postId"
        const val EXTRA_REEL_ID = "reelId"
        const val EXTRA_USER_ID = "userId"

        fun isSocialNotification(type: String, notifType: String): Boolean {
            val t = type.lowercase()
            val n = notifType.lowercase()
            return t in setOf("post", "reel", "video", "profile", "follow") ||
                n in setOf(
                    "like",
                    "comment",
                    "follow",
                    "reel_like",
                    "reel_comment",
                    "following_post",
                    "following_reel",
                    "friend_request",
                    "friend_accepted"
                )
        }

        fun formatVoiceDuration(durationSec: Int): String {
            if (durationSec <= 0) return ""
            val mins = durationSec / 60
            val secs = durationSec % 60
            return "$mins:${secs.toString().padStart(2, '0')}"
        }

        fun formatChatPreviewText(messageType: String, rawText: String, voiceDuration: Int): String {
            return when (messageType.lowercase()) {
                "audio", "voice" -> {
                    val formattedDur = formatVoiceDuration(voiceDuration)
                    if (formattedDur.isNotEmpty()) {
                        "Sent a voice message ($formattedDur)"
                    } else {
                        "Sent a voice message"
                    }
                }
                "image", "photo" -> rawText.trim().ifBlank { "Sent a photo" }
                "video" -> rawText.trim().ifBlank { "Sent a video" }
                "document" -> rawText.trim().ifBlank { "Sent a document" }
                "location" -> rawText.trim().ifBlank { "Shared a location" }
                "contact" -> rawText.trim().ifBlank { "Shared a contact" }
                else -> rawText.trim()
            }
        }

        fun resolveChannelId(type: String, notifType: String = ""): String {
            val raw = notifType.lowercase().ifBlank { type.lowercase() }
            return when {
                raw.contains("chat") || raw.contains("message") -> CHANNEL_MESSAGES
                raw.contains("follow") || raw.contains("friend") -> CHANNEL_FOLLOWS
                else -> CHANNEL_LIKES_COMMENTS
            }
        }

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return

            val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val messagesChannel = NotificationChannel(
                CHANNEL_MESSAGES,
                "Messages",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "New chat messages and direct replies"
                enableVibration(true)
                enableLights(true)
                lightColor = ACCENT_COLOR_INT
                setShowBadge(true)
                setSound(defaultSoundUri, audioAttrs)
            }

            val silentMessagesChannel = NotificationChannel(
                CHANNEL_MESSAGES_SILENT,
                "Messages (Silent)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Chat messages when notification sound is turned off"
                enableVibration(false)
                enableLights(true)
                lightColor = ACCENT_COLOR_INT
                setShowBadge(true)
                setSound(null, null)
            }

            val likesCommentsChannel = NotificationChannel(
                CHANNEL_LIKES_COMMENTS,
                "Likes and Comments",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Likes, comments, and activity on your posts and reels"
                enableVibration(true)
                setShowBadge(true)
            }

            val followsChannel = NotificationChannel(
                CHANNEL_FOLLOWS,
                "Follows",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "New followers and profile activity"
                enableVibration(true)
                setShowBadge(true)
            }

            val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: defaultSoundUri
            val ringtoneAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val callsChannel = NotificationChannel(
                CHANNEL_CALLS,
                "Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Incoming voice and video calls"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 700, 500, 700, 500)
                enableLights(true)
                lightColor = ACCENT_COLOR_INT
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                setSound(ringtoneUri, ringtoneAttrs)
            }

            manager.createNotificationChannels(
                listOf(messagesChannel, silentMessagesChannel, callsChannel, likesCommentsChannel, followsChannel)
            )
        }

        fun cancelCallNotification(context: Context, callId: String) {
            if (callId.isBlank()) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            manager.cancel(callId.hashCode())
        }

        fun showIncomingCallNotification(
            context: Context,
            callId: String,
            chatId: String,
            callerId: String,
            callerName: String,
            callerPhoto: String,
            callType: String
        ) {
            if (!hasNotificationPermission(context)) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            ensureChannels(context)

            val isVideo = callType.equals("video", ignoreCase = true)
            val fullScreenIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(CallNotificationActionReceiver.EXTRA_CALL_ID, callId)
                putExtra(CallNotificationActionReceiver.EXTRA_CALL_CHAT_ID, chatId)
                putExtra(CallNotificationActionReceiver.EXTRA_CALL_TYPE, callType)
                putExtra(CallNotificationActionReceiver.EXTRA_CALLER_ID, callerId)
                putExtra(CallNotificationActionReceiver.EXTRA_CALLER_NAME, callerName)
                putExtra(CallNotificationActionReceiver.EXTRA_CALLER_PHOTO, callerPhoto)
                putExtra(CallNotificationActionReceiver.EXTRA_CALL_ACTION, "show")
            }
            val fullScreenPendingIntent = PendingIntent.getActivity(
                context,
                ("call_fs_$callId").hashCode(),
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val acceptIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(CallNotificationActionReceiver.EXTRA_CALL_ID, callId)
                putExtra(CallNotificationActionReceiver.EXTRA_CALL_CHAT_ID, chatId)
                putExtra(CallNotificationActionReceiver.EXTRA_CALL_TYPE, callType)
                putExtra(CallNotificationActionReceiver.EXTRA_CALLER_ID, callerId)
                putExtra(CallNotificationActionReceiver.EXTRA_CALLER_NAME, callerName)
                putExtra(CallNotificationActionReceiver.EXTRA_CALLER_PHOTO, callerPhoto)
                putExtra(CallNotificationActionReceiver.EXTRA_CALL_ACTION, "accept")
            }
            val acceptPendingIntent = PendingIntent.getActivity(
                context,
                ("call_accept_$callId").hashCode(),
                acceptIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val declineIntent = Intent(context, CallNotificationActionReceiver::class.java).apply {
                action = CallNotificationActionReceiver.ACTION_DECLINE_CALL
                putExtra(CallNotificationActionReceiver.EXTRA_CALL_ID, callId)
                putExtra(CallNotificationActionReceiver.EXTRA_CALL_CHAT_ID, chatId)
                putExtra(CallNotificationActionReceiver.EXTRA_CALL_TYPE, callType)
                putExtra(CallNotificationActionReceiver.EXTRA_CALLER_ID, callerId)
            }
            val declinePendingIntent = PendingIntent.getBroadcast(
                context,
                ("call_decline_$callId").hashCode(),
                declineIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val avatarBitmap = if (callerPhoto.startsWith("http")) {
                loadCircularAvatarBitmap(callerPhoto)
            } else {
                null
            }

            val notification = NotificationCompat.Builder(context, CHANNEL_CALLS)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setColor(ACCENT_COLOR_INT)
                .setContentTitle(callerName.ifBlank { "WeApp User" })
                .setContentText(if (isVideo) "Incoming video call" else "Incoming voice call")
                .setLargeIcon(avatarBitmap)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setTimeoutAfter(45_000L)
                .setContentIntent(fullScreenPendingIntent)
                .setFullScreenIntent(fullScreenPendingIntent, true)
                .addAction(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    "Decline",
                    declinePendingIntent
                )
                .addAction(
                    if (isVideo) android.R.drawable.presence_video_online else android.R.drawable.ic_menu_call,
                    "Accept",
                    acceptPendingIntent
                )
                .build()

            notification.flags = notification.flags or android.app.Notification.FLAG_INSISTENT
            manager.notify(callId.hashCode(), notification)
        }

        fun parseDeepLinkFromMap(data: Map<String, String>): PushDeepLink? {
            val type = data["type"].orEmpty().trim().lowercase()
            val notifType = data["notifType"].orEmpty().trim().lowercase()
            val conversationId = data["conversationId"].orEmpty().ifBlank { data["chatId"].orEmpty() }.trim()
            val postId = data["postId"].orEmpty().trim()
            val reelId = data["reelId"].orEmpty().trim()
            val userId = data["userId"].orEmpty().trim()
            val rawId = data["id"].orEmpty().ifBlank { data["targetId"].orEmpty() }.trim()

            val normalizedType = when {
                type == "chat" || type == "message" || conversationId.isNotBlank() -> "chat"
                type == "reel" || type == "video" || reelId.isNotBlank() -> "reel"
                type == "post" || postId.isNotBlank() -> "post"
                type == "profile" || type == "follow" || notifType.contains("follow") -> "profile"
                type.isNotBlank() -> type
                else -> return null
            }

            val resolved = when (normalizedType) {
                "chat" -> conversationId.ifBlank { rawId }
                "reel" -> reelId.ifBlank { rawId }
                "post" -> postId.ifBlank { rawId }
                "profile" -> userId.ifBlank { rawId }
                else -> rawId
            }
            if (resolved.isBlank()) return null

            return PushDeepLink(
                type = normalizedType,
                id = resolved,
                conversationId = conversationId,
                postId = postId,
                reelId = reelId,
                userId = userId
            )
        }

        fun parseDeepLink(intent: Intent?): PushDeepLink? {
            val extras = intent?.extras ?: return null
            val map = buildMap<String, String> {
                val type = extras.getString(EXTRA_TYPE) ?: extras.getString("type")
                val notifType = extras.getString("notifType")
                val id = extras.getString(EXTRA_ID) ?: extras.getString("id") ?: extras.getString("targetId")
                val conversationId = extras.getString(EXTRA_CONVERSATION_ID) ?: extras.getString("chatId")
                val postId = extras.getString(EXTRA_POST_ID)
                val reelId = extras.getString(EXTRA_REEL_ID)
                val userId = extras.getString(EXTRA_USER_ID)
                if (!type.isNullOrBlank()) put("type", type)
                if (!notifType.isNullOrBlank()) put("notifType", notifType)
                if (!id.isNullOrBlank()) put("id", id)
                if (!conversationId.isNullOrBlank()) put("conversationId", conversationId)
                if (!postId.isNullOrBlank()) put("postId", postId)
                if (!reelId.isNullOrBlank()) put("reelId", reelId)
                if (!userId.isNullOrBlank()) put("userId", userId)
            }
            return parseDeepLinkFromMap(map)
        }

        private fun hasNotificationPermission(context: Context): Boolean {
            return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        }

        suspend fun handleIncomingChatNotification(
            context: Context,
            incoming: UnreadNotificationEntity,
            soundEnabled: Boolean = true,
            vibrationEnabled: Boolean = true
        ) = withContext(Dispatchers.IO) {
            val dao = WeAppDatabase.get(context).unreadNotificationDao()
            dao.upsert(incoming)
            postChatNotificationFromStore(
                context = context,
                chatId = incoming.chatId,
                alertUser = true,
                soundEnabled = soundEnabled,
                vibrationEnabled = vibrationEnabled
            )
        }

        suspend fun refreshChatNotificationFromStore(
            context: Context,
            chatId: String
        ) = withContext(Dispatchers.IO) {
            postChatNotificationFromStore(context, chatId, alertUser = false)
        }

        private suspend fun postChatNotificationFromStore(
            context: Context,
            chatId: String,
            alertUser: Boolean,
            soundEnabled: Boolean = true,
            vibrationEnabled: Boolean = true
        ) {
            if (!hasNotificationPermission(context)) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            ensureChannels(context)

            val dao = WeAppDatabase.get(context).unreadNotificationDao()
            val chatMessages = dao.getByChatId(chatId)
            if (chatMessages.isEmpty()) {
                manager.cancel(chatId.hashCode())
                updateChatSummaryNotification(context)
                return
            }

            val latest = chatMessages.last()
            val isGroup = chatMessages.any { it.isGroup }
            val groupName = chatMessages.lastOrNull { it.groupName.isNotBlank() }?.groupName.orEmpty()

            // Cache circle-cropped sender avatars by senderUid so multi-sender groups reuse bitmaps
            val personByUid = mutableMapOf<String, Person>()
            val avatarBitmapByUid = mutableMapOf<String, Bitmap?>()
            for (msg in chatMessages) {
                val key = msg.senderUid.ifBlank { msg.senderName }
                if (key !in personByUid) {
                    val bmp = if (msg.senderPhoto.startsWith("http")) {
                        loadCircularAvatarBitmap(msg.senderPhoto)
                    } else {
                        null
                    }
                    avatarBitmapByUid[key] = bmp
                    val icon = if (bmp != null) {
                        IconCompat.createWithBitmap(bmp)
                    } else {
                        IconCompat.createWithResource(context, R.mipmap.ic_launcher)
                    }
                    personByUid[key] = Person.Builder()
                        .setName(msg.senderName.ifBlank { "WeApp" })
                        .setKey(key)
                        .setIcon(icon)
                        .build()
                }
            }

            val mePerson = Person.Builder()
                .setName("You")
                .setKey("weapp_self")
                .build()
            val messagingStyle = NotificationCompat.MessagingStyle(mePerson)
                .setGroupConversation(isGroup && groupName.isNotBlank())
            if (isGroup && groupName.isNotBlank()) {
                messagingStyle.setConversationTitle(groupName)
            }

            var latestImageThumb: Bitmap? = null
            for (msg in chatMessages) {
                val key = msg.senderUid.ifBlank { msg.senderName }
                val senderPerson = personByUid[key]
                val preview = formatChatPreviewText(msg.messageType, msg.messageText, msg.voiceDuration)
                val styleMessage = NotificationCompat.MessagingStyle.Message(preview, msg.sentAt, senderPerson)

                if (msg.messageType.equals("image", ignoreCase = true) && msg.imageUrl.startsWith("http")) {
                    val imgInfo = downloadImageToCacheUri(context, msg.messageId, msg.imageUrl)
                    if (imgInfo != null) {
                        runCatching {
                            context.grantUriPermission(
                                "com.android.systemui",
                                imgInfo.uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        }
                        styleMessage.setData("image/jpeg", imgInfo.uri)
                        latestImageThumb = imgInfo.bitmap
                    }
                }
                messagingStyle.addMessage(styleMessage)
            }

            val latestKey = latest.senderUid.ifBlank { latest.senderName }
            val latestAvatar = latestImageThumb ?: avatarBitmapByUid[latestKey]
            val notificationId = chatId.hashCode()

            // Tap opens exact chatId
            val openChatIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_TYPE, "chat")
                putExtra("type", "chat")
                putExtra(EXTRA_ID, chatId)
                putExtra("id", chatId)
                putExtra(EXTRA_CONVERSATION_ID, chatId)
            }
            val openPendingIntent = PendingIntent.getActivity(
                context,
                ("open_$chatId").hashCode(),
                openChatIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            // Inline Reply action (FLAG_MUTABLE required by Android 12+ for RemoteInput)
            val remoteInput = RemoteInput.Builder(ChatNotificationActionReceiver.KEY_TEXT_REPLY)
                .setLabel("Reply")
                .build()
            val replyIntent = Intent(context, ChatNotificationActionReceiver::class.java).apply {
                action = ChatNotificationActionReceiver.ACTION_REPLY
                putExtra(ChatNotificationActionReceiver.EXTRA_CHAT_ID, chatId)
            }
            val replyPendingIntent = PendingIntent.getBroadcast(
                context,
                ("reply_$chatId").hashCode(),
                replyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            val replyAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_send,
                "Reply",
                replyPendingIntent
            )
                .addRemoteInput(remoteInput)
                .setAllowGeneratedReplies(true)
                .build()

            // Mark as Read action
            val markReadIntent = Intent(context, ChatNotificationActionReceiver::class.java).apply {
                action = ChatNotificationActionReceiver.ACTION_MARK_READ
                putExtra(ChatNotificationActionReceiver.EXTRA_CHAT_ID, chatId)
            }
            val markReadPendingIntent = PendingIntent.getBroadcast(
                context,
                ("read_$chatId").hashCode(),
                markReadIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val markReadAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_view,
                "Mark as read",
                markReadPendingIntent
            ).build()

            val targetChannel = if (soundEnabled) CHANNEL_MESSAGES else CHANNEL_MESSAGES_SILENT
            val defaults = (if (alertUser && soundEnabled) NotificationCompat.DEFAULT_SOUND else 0) or
                (if (alertUser && vibrationEnabled) NotificationCompat.DEFAULT_VIBRATE else 0)

            val builder = NotificationCompat.Builder(context, targetChannel)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setColor(ACCENT_COLOR_INT)
                .setStyle(messagingStyle)
                .setContentTitle(if (isGroup && groupName.isNotBlank()) groupName else latest.senderName)
                .setContentText(formatChatPreviewText(latest.messageType, latest.messageText, latest.voiceDuration))
                .setWhen(latest.sentAt)
                .setShowWhen(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setOnlyAlertOnce(!alertUser)
                .setDefaults(defaults)
                .setContentIntent(openPendingIntent)
                .addAction(replyAction)
                .addAction(markReadAction)
                .setGroup(GROUP_CHATS)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setNumber(chatMessages.size)

            if (!soundEnabled && !vibrationEnabled) {
                builder.setSilent(true)
            } else if (!vibrationEnabled) {
                builder.setVibrate(longArrayOf(0L))
            }

            if (latestAvatar != null) {
                builder.setLargeIcon(latestAvatar)
            }

            manager.notify(notificationId, builder.build())
            updateChatSummaryNotification(context)
        }

        suspend fun updateChatSummaryNotification(context: Context) = withContext(Dispatchers.IO) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return@withContext
            val dao = WeAppDatabase.get(context).unreadNotificationDao()
            val allUnread = dao.getAllUnread()

            val totalMessages = allUnread.size
            val groupedByChat = allUnread.groupBy { it.chatId }
            val totalChats = groupedByChat.size

            if (totalMessages == 0 || totalChats == 0) {
                manager.cancel(SUMMARY_CHAT_NOTIFICATION_ID)
                return@withContext
            }
            if (!hasNotificationPermission(context)) return@withContext

            ensureChannels(context)

            val msgLabel = if (totalMessages == 1) "message" else "messages"
            val chatLabel = if (totalChats == 1) "chat" else "chats"
            val summaryText = "$totalMessages $msgLabel from $totalChats $chatLabel"

            val inboxStyle = NotificationCompat.InboxStyle()
                .setBigContentTitle("WeApp")
                .setSummaryText(summaryText)
            for ((_, msgs) in groupedByChat.entries.sortedByDescending { it.value.last().sentAt }.take(6)) {
                val last = msgs.last()
                val label = if (last.isGroup && last.groupName.isNotBlank()) {
                    "${last.groupName} (${last.senderName})"
                } else {
                    last.senderName
                }
                val preview = formatChatPreviewText(last.messageType, last.messageText, last.voiceDuration)
                inboxStyle.addLine("$label: $preview")
            }

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (totalChats == 1) {
                    val onlyChatId = groupedByChat.keys.first()
                    putExtra(EXTRA_TYPE, "chat")
                    putExtra("type", "chat")
                    putExtra(EXTRA_ID, onlyChatId)
                    putExtra("id", onlyChatId)
                    putExtra(EXTRA_CONVERSATION_ID, onlyChatId)
                }
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                SUMMARY_CHAT_NOTIFICATION_ID,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val summary = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setColor(ACCENT_COLOR_INT)
                .setContentTitle("WeApp")
                .setContentText(summaryText)
                .setSubText(summaryText)
                .setStyle(inboxStyle)
                .setGroup(GROUP_CHATS)
                .setGroupSummary(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setAutoCancel(true)
                .setContentIntent(openAppPendingIntent)
                .setNumber(totalMessages)
                .build()

            manager.notify(SUMMARY_CHAT_NOTIFICATION_ID, summary)
        }

        suspend fun clearChatNotifications(context: Context, chatId: String) = withContext(Dispatchers.IO) {
            val clean = chatId.trim()
            if (clean.isEmpty()) return@withContext
            runCatching {
                WeAppDatabase.get(context).unreadNotificationDao().deleteByChatId(clean)
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.cancel(clean.hashCode())
            updateChatSummaryNotification(context)
        }

        fun showPushNotification(
            context: Context,
            title: String,
            body: String,
            channelId: String = CHANNEL_MESSAGES,
            deepLink: PushDeepLink? = null,
            avatarUrl: String = "",
            badgeCount: Int = 0
        ) {
            val isSocial = deepLink != null && isSocialNotification(deepLink.type, "")
            val groupKey = if (deepLink?.type == "chat") GROUP_CHATS else if (isSocial) GROUP_SOCIAL else ""
            val largeIcon = if (avatarUrl.startsWith("http")) {
                loadCircularAvatarBitmap(avatarUrl)
            } else {
                null
            }
            showSocialNotification(
                context = context,
                title = title,
                body = body,
                channelId = channelId,
                groupKey = groupKey,
                deepLink = deepLink,
                largeIcon = largeIcon,
                badgeCount = badgeCount
            )
        }

        private fun showSocialNotification(
            context: Context,
            title: String,
            body: String,
            channelId: String,
            groupKey: String,
            deepLink: PushDeepLink?,
            largeIcon: Bitmap?,
            badgeCount: Int,
            soundEnabled: Boolean = true,
            vibrationEnabled: Boolean = true
        ) {
            if (!hasNotificationPermission(context)) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            ensureChannels(context)

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (deepLink != null && deepLink.isValid) {
                    putExtra(EXTRA_TYPE, deepLink.type)
                    putExtra("type", deepLink.type)
                    putExtra(EXTRA_ID, deepLink.resolvedId)
                    putExtra("id", deepLink.resolvedId)
                    if (deepLink.conversationId.isNotBlank()) putExtra(EXTRA_CONVERSATION_ID, deepLink.conversationId)
                    if (deepLink.postId.isNotBlank()) putExtra(EXTRA_POST_ID, deepLink.postId)
                    if (deepLink.reelId.isNotBlank()) putExtra(EXTRA_REEL_ID, deepLink.reelId)
                    if (deepLink.userId.isNotBlank()) putExtra(EXTRA_USER_ID, deepLink.userId)
                }
            }

            val requestCode = ((deepLink?.type ?: "soc") + "_" + (deepLink?.resolvedId ?: title) + "_" + System.currentTimeMillis()).hashCode()
            val pendingIntent = PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val fallbackIcon = largeIcon ?: BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher)
            val targetChannel = if (channelId == CHANNEL_MESSAGES && !soundEnabled) CHANNEL_MESSAGES_SILENT else channelId
            val defaults = (if (soundEnabled) NotificationCompat.DEFAULT_SOUND else 0) or
                (if (vibrationEnabled) NotificationCompat.DEFAULT_VIBRATE else 0)

            val builder = NotificationCompat.Builder(context, targetChannel)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setColor(ACCENT_COLOR_INT)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                .setAutoCancel(true)
                .setDefaults(defaults)
                .setContentIntent(pendingIntent)

            if (!soundEnabled && !vibrationEnabled) {
                builder.setSilent(true)
            } else if (!vibrationEnabled) {
                builder.setVibrate(longArrayOf(0L))
            }

            if (fallbackIcon != null) {
                builder.setLargeIcon(fallbackIcon)
            }
            if (groupKey.isNotBlank()) {
                builder.setGroup(groupKey)
            }
            if (badgeCount > 0) {
                builder.setNumber(badgeCount)
            }

            val notificationId = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
            manager.notify(notificationId, builder.build())

            if (groupKey == GROUP_SOCIAL) {
                updateSocialSummaryNotification(context, manager, channelId)
            }
        }

        private fun updateSocialSummaryNotification(
            context: Context,
            manager: NotificationManager,
            channelId: String
        ) {
            val activeSocialCount = manager.activeNotifications.count {
                it.id != SUMMARY_SOCIAL_NOTIFICATION_ID && it.notification.group == GROUP_SOCIAL
            }
            if (activeSocialCount <= 0) {
                manager.cancel(SUMMARY_SOCIAL_NOTIFICATION_ID)
                return
            }
            val label = if (activeSocialCount == 1) "notification" else "notifications"
            val summaryText = "$activeSocialCount new $label"

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                SUMMARY_SOCIAL_NOTIFICATION_ID,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val summary = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setColor(ACCENT_COLOR_INT)
                .setContentTitle("WeApp")
                .setContentText(summaryText)
                .setSubText(summaryText)
                .setGroup(GROUP_SOCIAL)
                .setGroupSummary(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setNumber(activeSocialCount)
                .build()

            manager.notify(SUMMARY_SOCIAL_NOTIFICATION_ID, summary)
        }

        private data class CachedImage(val uri: Uri, val bitmap: Bitmap)

        private fun downloadImageToCacheUri(context: Context, messageId: String, urlStr: String): CachedImage? {
            return runCatching {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3500
                    readTimeout = 3500
                    doInput = true
                }
                conn.connect()
                val raw = conn.inputStream.use { BitmapFactory.decodeStream(it) } ?: return null
                val maxSide = 720
                val scale = minOf(maxSide.toFloat() / raw.width, maxSide.toFloat() / raw.height, 1f)
                val targetW = (raw.width * scale).toInt().coerceAtLeast(1)
                val targetH = (raw.height * scale).toInt().coerceAtLeast(1)
                val resized = Bitmap.createScaledBitmap(raw, targetW, targetH, true)

                val dir = File(context.cacheDir, "notif_images").apply { mkdirs() }
                // Clean old cached notification images so cache stays tiny
                dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24L * 60 * 60 * 1000 }
                    ?.forEach { it.delete() }

                val safeName = messageId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
                val file = File(dir, "img_$safeName.jpg")
                FileOutputStream(file).use { out ->
                    resized.compress(Bitmap.CompressFormat.JPEG, 82, out)
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                CachedImage(uri, resized)
            }.getOrNull()
        }

        private fun loadCircularAvatarBitmap(urlStr: String): Bitmap? {
            return runCatching {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3000
                    readTimeout = 3000
                    doInput = true
                }
                conn.connect()
                val raw = conn.inputStream.use { BitmapFactory.decodeStream(it) } ?: return null
                val size = 128
                val scaled = Bitmap.createScaledBitmap(raw, size, size, true)
                val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(output)
                val paint = Paint().apply { isAntiAlias = true }
                val rect = Rect(0, 0, size, size)
                canvas.drawARGB(0, 0, 0, 0)
                canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
                paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
                canvas.drawBitmap(scaled, rect, rect, paint)
                output
            }.getOrNull()
        }
    }
}

object FcmTokenRegistrar {
    fun ensureChannels(context: Context) {
        runCatching { WeAppFirebaseMessagingService.ensureChannels(context) }
    }

    fun registerIfFirebaseAvailable(
        context: Context,
        prefsStore: UserPreferencesDataStore,
        scope: CoroutineScope
    ) {
        ensureChannels(context)
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) return
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                val clean = token?.trim().orEmpty()
                if (clean.isNotEmpty()) {
                    scope.launch(Dispatchers.IO) {
                        runCatching { prefsStore.setFcmToken(clean) }
                        runCatching {
                            ApiClient.service().registerPushToken(RegisterPushTokenRequest(clean))
                        }
                    }
                }
            }
        }
    }

    suspend fun unregisterCurrentToken(
        context: Context,
        prefsStore: UserPreferencesDataStore,
        knownToken: String
    ) = withContext(Dispatchers.IO) {
        val token = knownToken.trim()
        if (token.isNotEmpty()) {
            runCatching {
                ApiClient.service().removePushToken(RegisterPushTokenRequest(token))
            }
        }
        runCatching {
            prefsStore.setFcmToken("")
        }
        runCatching {
            if (FirebaseApp.getApps(context).isNotEmpty()) {
                FirebaseMessaging.getInstance().deleteToken()
            }
        }
    }
}
