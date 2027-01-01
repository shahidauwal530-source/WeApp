package com.example.data.remote

import android.content.Context
import com.example.data.AppEfficiencyState
import com.example.data.PushSyncBus
import com.example.data.normalizeApiBaseUrl
import com.example.data.local.UnreadNotificationEntity
import com.example.notifications.InAppNotificationBus
import com.example.notifications.InAppPushBanner
import com.example.notifications.PushDeepLink
import com.example.notifications.WeAppFirebaseMessagingService
import com.squareup.moshi.Types
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * Lightweight Engine.IO v4 / Socket.IO v4 WebSocket manager powered by OkHttp + Moshi.
 * Handles real-time chat messages, live room chat, typing indicators, and Socket.IO push notifications.
 */
object WeAppSocketManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val mapAdapter = ApiClient.moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )
    private val listAdapter = ApiClient.moshi.adapter<List<Any?>>(
        Types.newParameterizedType(List::class.java, Any::class.java)
    )

    private val wsClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var currentUserId: String = ""

    @Volatile
    private var currentBaseUrl: String = ""

    @Volatile
    private var currentToken: String = ""

    @Volatile
    private var shouldStayConnected: Boolean = false

    @Volatile
    private var socketConnected: Boolean = false

    @Volatile
    private var activeWebSocket: WebSocket? = null

    @Volatile
    private var activeChatRoom: String? = null

    @Volatile
    private var activeLiveRoom: String? = null

    private var reconnectJob: Job? = null
    private var reconnectAttempt: Int = 0

    private val _typingByChatId = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val typingByChatId: StateFlow<Map<String, Set<String>>> = _typingByChatId.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _callSignalEvents = MutableSharedFlow<Map<String, Any?>>(extraBufferCapacity = 8)
    val callSignalEvents: SharedFlow<Map<String, Any?>> = _callSignalEvents.asSharedFlow()

    data class SocketCallEvent(
        val eventName: String,
        val payload: Map<String, Any?>
    )

    private val _callEvents = MutableSharedFlow<SocketCallEvent>(extraBufferCapacity = 64)
    val callEvents: SharedFlow<SocketCallEvent> = _callEvents.asSharedFlow()

    data class SocketActionEvent(
        val eventName: String,
        val payload: Map<String, Any?>
    )

    private val _actionEvents = MutableSharedFlow<SocketActionEvent>(extraBufferCapacity = 32)
    val actionEvents: SharedFlow<SocketActionEvent> = _actionEvents.asSharedFlow()

    private val _reconnectEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val reconnectEvents: SharedFlow<Unit> = _reconnectEvents.asSharedFlow()

    @Volatile
    private var hasConnectedOnce: Boolean = false

    fun buildSocketWsUrl(baseUrl: String): String {
        val normalized = normalizeApiBaseUrl(baseUrl).trimEnd('/')
        val wsBase = when {
            normalized.startsWith("https://") -> "wss://" + normalized.removePrefix("https://")
            normalized.startsWith("http://") -> "ws://" + normalized.removePrefix("http://")
            else -> "wss://$normalized"
        }
        return "$wsBase/socket.io/?EIO=4&transport=websocket"
    }

    @Suppress("UNCHECKED_CAST")
    fun parseSocketIoEventFrame(rawFrame: String): Pair<String, Map<String, Any?>?>? {
        if (!rawFrame.startsWith("42")) return null
        val bracketIdx = rawFrame.indexOf('[')
        if (bracketIdx < 2) return null
        val arrayText = rawFrame.substring(bracketIdx)
        return runCatching {
            val arr = listAdapter.fromJson(arrayText) ?: return null
            if (arr.isEmpty()) return null
            val eventName = (arr[0] as? String)?.trim().orEmpty()
            if (eventName.isEmpty()) return null
            val payload = arr.getOrNull(1) as? Map<String, Any?>
            eventName to payload
        }.getOrNull()
    }

    @Synchronized
    fun connect(
        context: Context,
        baseUrl: String,
        authToken: String,
        userId: String = ""
    ) {
        val cleanToken = authToken.trim()
        if (cleanToken.isBlank()) {
            disconnect()
            return
        }
        appContext = context.applicationContext
        currentUserId = userId.trim()
        val sameTarget = shouldStayConnected &&
            currentBaseUrl == normalizeApiBaseUrl(baseUrl) &&
            currentToken == cleanToken &&
            activeWebSocket != null
        currentBaseUrl = normalizeApiBaseUrl(baseUrl)
        currentToken = cleanToken
        shouldStayConnected = true

        if (sameTarget) return

        reconnectJob?.cancel()
        reconnectAttempt = 0
        openWebSocketInternal()
    }

    @Synchronized
    fun disconnect() {
        shouldStayConnected = false
        socketConnected = false
        _isConnected.value = false
        reconnectJob?.cancel()
        reconnectJob = null
        activeChatRoom = null
        activeLiveRoom = null
        hasConnectedOnce = false
        _typingByChatId.value = emptyMap()
        runCatching { activeWebSocket?.close(1000, "User signed out") }
        activeWebSocket = null
    }

    fun joinChat(chatId: String?) {
        val prev = activeChatRoom
        if (prev != null && prev != chatId) {
            emitEvent("chat:leave", mapOf("chatId" to prev))
        }
        activeChatRoom = chatId
        if (!chatId.isNullOrBlank()) {
            emitEvent("chat:join", mapOf("chatId" to chatId))
        }
    }

    fun joinLiveRoom(roomId: String?) {
        val prev = activeLiveRoom
        if (prev != null && prev != roomId) {
            emitEvent("live:leave", mapOf("roomId" to prev))
        }
        activeLiveRoom = roomId
        if (!roomId.isNullOrBlank()) {
            emitEvent("live:join", mapOf("roomId" to roomId))
        }
    }

    fun sendTyping(chatId: String, typing: Boolean) {
        if (chatId.isBlank() || !socketConnected) return
        emitEvent("chat:typing", mapOf("chatId" to chatId, "typing" to typing))
    }

    fun sendCallInvite(
        callId: String,
        chatId: String,
        targetUserId: String,
        callType: String
    ): Boolean {
        if (!socketConnected || callId.isBlank() || chatId.isBlank() || targetUserId.isBlank()) return false
        emitEvent(
            "call:invite",
            mapOf(
                "callId" to callId,
                "chatId" to chatId,
                "targetUserId" to targetUserId,
                "callType" to callType
            )
        )
        return true
    }

    fun sendCallRinging(callId: String, chatId: String, targetUserId: String) {
        if (!socketConnected || callId.isBlank()) return
        emitEvent(
            "call:ringing",
            mapOf(
                "callId" to callId,
                "chatId" to chatId,
                "targetUserId" to targetUserId
            )
        )
    }

    fun sendCallAccept(callId: String, chatId: String, targetUserId: String) {
        if (!socketConnected || callId.isBlank()) return
        emitEvent(
            "call:accept",
            mapOf(
                "callId" to callId,
                "chatId" to chatId,
                "targetUserId" to targetUserId
            )
        )
    }

    fun sendCallReject(
        callId: String,
        chatId: String,
        targetUserId: String,
        reason: String = "rejected"
    ) {
        if (!socketConnected || callId.isBlank()) return
        emitEvent(
            "call:reject",
            mapOf(
                "callId" to callId,
                "chatId" to chatId,
                "targetUserId" to targetUserId,
                "reason" to reason
            )
        )
    }

    fun sendCallBusy(callId: String, chatId: String, targetUserId: String) {
        if (!socketConnected || callId.isBlank()) return
        emitEvent(
            "call:busy",
            mapOf(
                "callId" to callId,
                "chatId" to chatId,
                "targetUserId" to targetUserId
            )
        )
    }

    fun sendCallEnd(
        callId: String,
        chatId: String,
        targetUserId: String,
        reason: String = "ended",
        durationSec: Int = 0
    ) {
        if (!socketConnected || callId.isBlank()) return
        emitEvent(
            "call:end",
            mapOf(
                "callId" to callId,
                "chatId" to chatId,
                "targetUserId" to targetUserId,
                "reason" to reason,
                "durationSec" to durationSec
            )
        )
    }

    fun sendWebRtcOffer(
        callId: String,
        chatId: String,
        targetUserId: String,
        sdp: String,
        type: String = "offer"
    ) {
        if (!socketConnected || callId.isBlank() || sdp.isBlank()) return
        emitEvent(
            "webrtc:offer",
            mapOf(
                "callId" to callId,
                "chatId" to chatId,
                "targetUserId" to targetUserId,
                "sdp" to mapOf("type" to type, "sdp" to sdp)
            )
        )
    }

    fun sendWebRtcAnswer(
        callId: String,
        chatId: String,
        targetUserId: String,
        sdp: String,
        type: String = "answer"
    ) {
        if (!socketConnected || callId.isBlank() || sdp.isBlank()) return
        emitEvent(
            "webrtc:answer",
            mapOf(
                "callId" to callId,
                "chatId" to chatId,
                "targetUserId" to targetUserId,
                "sdp" to mapOf("type" to type, "sdp" to sdp)
            )
        )
    }

    fun sendWebRtcIceCandidate(
        callId: String,
        chatId: String,
        targetUserId: String,
        sdpMid: String?,
        sdpMLineIndex: Int,
        candidate: String
    ) {
        if (!socketConnected || callId.isBlank() || candidate.isBlank()) return
        emitEvent(
            "webrtc:ice-candidate",
            mapOf(
                "callId" to callId,
                "chatId" to chatId,
                "targetUserId" to targetUserId,
                "candidate" to mapOf(
                    "sdpMid" to sdpMid,
                    "sdpMLineIndex" to sdpMLineIndex,
                    "candidate" to candidate
                )
            )
        )
    }

    @Deprecated("Use sendCallInvite / sendCallEnd / sendWebRtc* instead")
    fun sendCallSignal(
        targetUserId: String,
        chatId: String,
        callType: String,
        action: String
    ) {
        if (!socketConnected || chatId.isBlank()) return
        emitEvent(
            "call:signal",
            mapOf(
                "targetUserId" to targetUserId,
                "chatId" to chatId,
                "callType" to callType,
                "action" to action
            )
        )
    }

    private fun emitEvent(eventName: String, payload: Map<String, Any?>) {
        val ws = activeWebSocket ?: return
        if (!socketConnected) return
        val frame = listAdapter.toJson(listOf(eventName, payload))
        runCatching { ws.send("42$frame") }
    }

    @Synchronized
    private fun openWebSocketInternal() {
        runCatching { activeWebSocket?.close(1000, "Reconnecting") }
        activeWebSocket = null
        socketConnected = false
        _isConnected.value = false

        val wsUrl = buildSocketWsUrl(currentBaseUrl)
        val tokenSnapshot = currentToken
        val request = Request.Builder()
            .url(wsUrl)
            .header("Authorization", "Bearer $tokenSnapshot")
            .build()

        activeWebSocket = wsClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (webSocket !== activeWebSocket) return
                    handleEngineMessage(webSocket, text, tokenSnapshot)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    if (webSocket !== activeWebSocket) return
                    webSocket.close(code, reason)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (webSocket !== activeWebSocket) return
                    socketConnected = false
                    _isConnected.value = false
                    scheduleReconnect()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (webSocket !== activeWebSocket) return
                    socketConnected = false
                    _isConnected.value = false
                    scheduleReconnect()
                }
            }
        )
    }

    private fun handleEngineMessage(ws: WebSocket, raw: String, tokenSnapshot: String) {
        when {
            raw.startsWith("0") -> {
                val authPayload = mapAdapter.toJson(mapOf("token" to tokenSnapshot))
                ws.send("40$authPayload")
            }
            raw == "2" -> {
                ws.send("3")
            }
            raw.startsWith("40") -> {
                val isReconnect = hasConnectedOnce
                hasConnectedOnce = true
                socketConnected = true
                reconnectAttempt = 0
                _isConnected.value = true
                activeChatRoom?.takeIf { it.isNotBlank() }?.let { cid ->
                    emitEvent("chat:join", mapOf("chatId" to cid))
                }
                activeLiveRoom?.takeIf { it.isNotBlank() }?.let { rid ->
                    emitEvent("live:join", mapOf("roomId" to rid))
                }
                if (isReconnect) {
                    _reconnectEvents.tryEmit(Unit)
                }
            }
            raw.startsWith("41") -> {
                socketConnected = false
                _isConnected.value = false
                scheduleReconnect()
            }
            raw.startsWith("44") -> {
                socketConnected = false
                _isConnected.value = false
            }
            raw.startsWith("42") -> {
                val parsed = parseSocketIoEventFrame(raw) ?: return
                handleSocketIoEvent(parsed.first, parsed.second)
            }
        }
    }

    private fun handleSocketIoEvent(eventName: String, payload: Map<String, Any?>?) {
        when (eventName) {
            "chat:typing" -> {
                val chatId = (payload?.get("chatId") as? String).orEmpty()
                val userId = (payload?.get("userId") as? String).orEmpty()
                val typing = (payload?.get("typing") as? Boolean) ?: false
                if (chatId.isNotBlank() && userId.isNotBlank() && userId != currentUserId) {
                    val currentMap = _typingByChatId.value.toMutableMap()
                    val set = currentMap[chatId].orEmpty().toMutableSet()
                    if (typing) set.add(userId) else set.remove(userId)
                    if (set.isEmpty()) currentMap.remove(chatId) else currentMap[chatId] = set
                    _typingByChatId.value = currentMap
                }
                PushSyncBus.emitPushEvent(eventName)
            }
            "chat:message" -> {
                if (payload != null) {
                    _actionEvents.tryEmit(SocketActionEvent(eventName, payload))
                }
                PushSyncBus.emitPushEvent(eventName)
                val chatId = (payload?.get("chatId") as? String).orEmpty()
                    .ifBlank { (payload?.get("conversationId") as? String).orEmpty() }
                val senderId = (payload?.get("senderId") as? String).orEmpty()
                val senderName = (payload?.get("senderName") as? String).orEmpty().ifBlank { "New Message" }
                val avatarUrl = (payload?.get("senderAvatar") as? String).orEmpty()
                    .ifBlank { (payload?.get("avatarUrl") as? String).orEmpty() }
                val text = (payload?.get("text") as? String).orEmpty()
                val isMuted = (payload?.get("isMuted") as? Boolean) == true ||
                    (payload?.get("muted") as? Boolean) == true
                val ctx = appContext
                val viewingThisChat = chatId.isNotBlank() && chatId == InAppNotificationBus.activeChatId
                if (ctx != null &&
                    senderId.isNotBlank() &&
                    senderId != currentUserId &&
                    text.isNotBlank() &&
                    !viewingThisChat &&
                    !isMuted
                ) {
                    val deepLink = if (chatId.isNotBlank()) {
                        PushDeepLink(type = "chat", id = chatId, conversationId = chatId)
                    } else null
                    if (AppEfficiencyState.isAppInForeground.value) {
                        if (deepLink != null) {
                            InAppNotificationBus.emitBanner(
                                InAppPushBanner(
                                    title = senderName,
                                    body = text,
                                    avatarUrl = avatarUrl,
                                    deepLink = deepLink
                                )
                            )
                        }
                    } else if (chatId.isNotBlank()) {
                        val msgId = (payload?.get("id") as? String).orEmpty()
                            .ifBlank { (payload?.get("_id") as? String).orEmpty() }
                            .ifBlank { "${chatId}_${senderId}_${System.currentTimeMillis()}" }
                        val msgType = (payload?.get("messageType") as? String).orEmpty().ifBlank { "text" }
                        val mediaUrl = (payload?.get("mediaUrl") as? String).orEmpty()
                        val audioDurationSec = (payload?.get("audioDurationSec") as? Number)?.toInt() ?: 0
                        val sentAt = (payload?.get("createdAt") as? Number)?.toLong() ?: System.currentTimeMillis()
                        scope.launch {
                            WeAppFirebaseMessagingService.handleIncomingChatNotification(
                                ctx,
                                UnreadNotificationEntity(
                                    messageId = msgId,
                                    chatId = chatId,
                                    senderUid = senderId,
                                    senderName = senderName,
                                    senderPhoto = avatarUrl,
                                    messageText = text,
                                    messageType = msgType,
                                    imageUrl = if (msgType.equals("image", ignoreCase = true)) mediaUrl else "",
                                    voiceDuration = if (msgType.equals("audio", ignoreCase = true)) audioDurationSec else 0,
                                    sentAt = sentAt
                                )
                            )
                        }
                    }
                }
            }
            "notification:push" -> {
                PushSyncBus.emitPushEvent(eventName)
                val isMuted = (payload?.get("muted") as? Boolean) == true
                if (isMuted) return
                val title = (payload?.get("title") as? String).orEmpty().ifBlank { "WeApp" }
                val body = (payload?.get("body") as? String).orEmpty()
                val avatarUrl = (payload?.get("avatarUrl") as? String).orEmpty()
                val dataMap = buildMap<String, String> {
                    (payload?.get("type") as? String)?.takeIf { it.isNotBlank() }?.let { put("type", it) }
                    (payload?.get("notifType") as? String)?.takeIf { it.isNotBlank() }?.let { put("notifType", it) }
                    (payload?.get("targetId") as? String)?.takeIf { it.isNotBlank() }?.let { put("targetId", it) }
                    (payload?.get("id") as? String)?.takeIf { it.isNotBlank() }?.let { put("id", it) }
                    (payload?.get("conversationId") as? String)?.takeIf { it.isNotBlank() }?.let { put("conversationId", it) }
                    (payload?.get("postId") as? String)?.takeIf { it.isNotBlank() }?.let { put("postId", it) }
                    (payload?.get("reelId") as? String)?.takeIf { it.isNotBlank() }?.let { put("reelId", it) }
                    (payload?.get("userId") as? String)?.takeIf { it.isNotBlank() }?.let { put("userId", it) }
                }
                val deepLink = WeAppFirebaseMessagingService.parseDeepLinkFromMap(dataMap)
                val viewingSameChat = deepLink != null &&
                    deepLink.type == "chat" &&
                    deepLink.resolvedId == InAppNotificationBus.activeChatId
                if (viewingSameChat) return
                val channelId = WeAppFirebaseMessagingService.resolveChannelId(
                    dataMap["type"].orEmpty(),
                    dataMap["notifType"].orEmpty()
                )
                val ctx = appContext
                if (ctx != null && body.isNotBlank()) {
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
                    } else if (deepLink?.type != "chat") {
                        WeAppFirebaseMessagingService.showPushNotification(
                            context = ctx,
                            title = title,
                            body = body,
                            channelId = channelId,
                            deepLink = deepLink,
                            avatarUrl = avatarUrl
                        )
                    }
                }
            }
            "user:plan_updated" -> {
                PushSyncBus.emitPushEvent(eventName)
            }
            "call:invite",
            "call:ringing",
            "call:accept",
            "call:reject",
            "call:end",
            "call:busy",
            "webrtc:offer",
            "webrtc:answer",
            "webrtc:ice-candidate" -> {
                if (payload != null) {
                    _callEvents.tryEmit(SocketCallEvent(eventName, payload))
                }
            }
            "call:signal" -> {
                if (payload != null) {
                    _callSignalEvents.tryEmit(payload)
                }
            }
            "conversation:unread_updated",
            "conversation:read",
            "messages:read",
            "user:presence",
            "feed:new_post",
            "feed:new_reel",
            "status:new" -> {
                _actionEvents.tryEmit(SocketActionEvent(eventName, payload.orEmpty()))
            }
            "message:edited",
            "message:deleted",
            "message:reaction",
            "message:pinned",
            "post:deleted",
            "reel:deleted",
            "status:deleted",
            "comment:deleted" -> {
                _actionEvents.tryEmit(SocketActionEvent(eventName, payload.orEmpty()))
                PushSyncBus.emitPushEvent(eventName)
            }
            "chat:message:deleted",
            "chat:thread_updated",
            "live:message",
            "live:ended" -> {
                if (eventName == "chat:message:deleted") {
                    _actionEvents.tryEmit(SocketActionEvent("message:deleted", payload.orEmpty()))
                }
                if (eventName == "chat:thread_updated" && payload != null) {
                    _actionEvents.tryEmit(SocketActionEvent(eventName, payload))
                }
                PushSyncBus.emitPushEvent(eventName)
            }
        }
    }

    private fun scheduleReconnect() {
        if (!shouldStayConnected || currentToken.isBlank()) return
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            val backoffMs = when (reconnectAttempt) {
                0 -> 2_000L
                1 -> 4_000L
                2 -> 8_000L
                else -> 15_000L
            }
            reconnectAttempt += 1
            delay(backoffMs)
            if (shouldStayConnected && currentToken.isNotBlank()) {
                openWebSocketInternal()
            }
        }
    }
}
