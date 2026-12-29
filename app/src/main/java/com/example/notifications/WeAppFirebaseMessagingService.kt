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
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AppEfficiencyState
import com.example.data.PushSyncBus
import com.example.data.UserPreferencesDataStore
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
            runCatching {
                UserPreferencesDataStore(applicationContext).setFcmToken(clean)
            }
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
        PushSyncBus.emitPushEvent(if (payloadType == "chat") "chat:message" else notifType.ifBlank { payloadType })

        val isMuted = data["muted"].equals("true", ignoreCase = true)
        val deepLink = parseDeepLinkFromMap(data)

        // Never notify for the chat the user is currently viewing
        if (deepLink != null &&
            (deepLink.type == "chat" || deepLink.type == "message") &&
            deepLink.resolvedId.isNotBlank() &&
            deepLink.resolvedId == InAppNotificationBus.activeChatId
        ) {
            return
        }

        // Muted chats update unread badges silently with no banner or sound
        if (isMuted) return

        val title = message.notification?.title ?: data["title"] ?: "WeApp"
        val body = message.notification?.body ?: data["body"] ?: return
        val avatarUrl = data["avatarUrl"].orEmpty()
        val channelId = data["channelId"].orEmpty().ifBlank { resolveChannelId(payloadType, notifType) }
        val badgeCount = data["badge"]?.toIntOrNull() ?: 0

        if (AppEfficiencyState.isAppInForeground.value) {
            if (deepLink != null) {
                InAppNotificationBus.emitBanner(
                    InAppPushBanner(
                        title = title,
                        body = body,
                        avatarUrl = avatarUrl,
                        deepLink = deepLink
                    )
                )
            }
        } else {
            val largeIcon = if (avatarUrl.startsWith("http")) {
                loadCircularAvatarBitmap(avatarUrl)
            } else {
                null
            }
            showPushNotification(
                context = applicationContext,
                title = title,
                body = body,
                channelId = channelId,
                deepLink = deepLink,
                largeIcon = largeIcon,
                badgeCount = badgeCount
            )
        }
    }

    companion object {
        const val CHANNEL_MESSAGES = "weapp_messages"
        const val CHANNEL_LIKES_COMMENTS = "weapp_likes_comments"
        const val CHANNEL_FOLLOWS = "weapp_follows"
        const val ACCENT_COLOR_INT = 0xFF7B2FF7.toInt()

        const val EXTRA_TYPE = "push_type"
        const val EXTRA_ID = "push_id"
        const val EXTRA_CONVERSATION_ID = "conversationId"
        const val EXTRA_POST_ID = "postId"
        const val EXTRA_REEL_ID = "reelId"
        const val EXTRA_USER_ID = "userId"

        fun resolveChannelId(type: String, notifType: String = ""): String {
            val raw = notifType.lowercase().ifBlank { type.lowercase() }
            return when {
                raw.contains("chat") || raw.contains("message") -> CHANNEL_MESSAGES
                raw.contains("follow") -> CHANNEL_FOLLOWS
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

            manager.createNotificationChannels(
                listOf(messagesChannel, likesCommentsChannel, followsChannel)
            )
        }

        fun parseDeepLinkFromMap(data: Map<String, String>): PushDeepLink? {
            val type = data["type"].orEmpty().trim().lowercase()
            val notifType = data["notifType"].orEmpty().trim().lowercase()
            val conversationId = data["conversationId"].orEmpty().trim()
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
                val conversationId = extras.getString(EXTRA_CONVERSATION_ID)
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

        fun showPushNotification(
            context: Context,
            title: String,
            body: String,
            channelId: String = CHANNEL_MESSAGES,
            deepLink: PushDeepLink? = null,
            largeIcon: Bitmap? = null,
            badgeCount: Int = 0
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return
            }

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

            val requestCode = ((deepLink?.type ?: "gen") + "_" + (deepLink?.resolvedId ?: title)).hashCode()
            val pendingIntent = PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val priority = if (channelId == CHANNEL_MESSAGES) {
                NotificationCompat.PRIORITY_HIGH
            } else {
                NotificationCompat.PRIORITY_DEFAULT
            }

            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setColor(ACCENT_COLOR_INT)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(priority)
                .setCategory(
                    if (channelId == CHANNEL_MESSAGES) NotificationCompat.CATEGORY_MESSAGE
                    else NotificationCompat.CATEGORY_SOCIAL
                )
                .setAutoCancel(true)
                .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
                .setContentIntent(pendingIntent)

            if (largeIcon != null) {
                builder.setLargeIcon(largeIcon)
            }
            if (badgeCount > 0) {
                builder.setNumber(badgeCount)
            }

            val notificationId = if (deepLink != null && deepLink.type == "chat") {
                deepLink.resolvedId.hashCode()
            } else {
                (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
            }
            manager.notify(notificationId, builder.build())
        }

        private fun loadCircularAvatarBitmap(urlStr: String): Bitmap? {
            return runCatching {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 2500
                    readTimeout = 2500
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
