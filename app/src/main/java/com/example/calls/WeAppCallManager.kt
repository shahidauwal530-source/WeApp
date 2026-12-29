package com.example.calls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.PushSyncBus
import com.example.data.remote.ApiClient
import com.example.data.remote.CallInviteRequest
import com.example.data.remote.CallLogRequest
import com.example.data.remote.WeAppSocketManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.UUID

/**
 * Real WebRTC voice & video call engine backed by Socket.IO signaling and Metered Open Relay TURN
 * credentials fetched from the authenticated WeApp backend (`GET /api/calls/ice-servers`).
 *
 * Logs ICE states and chosen candidate types (`host` / `srflx` / `relay`) with tag `WEAPP_CALL`.
 */
object WeAppCallManager {

    const val LOG_TAG = "WEAPP_CALL"
    private const val CALL_RING_TIMEOUT_MS = 45_000L
    private const val ENDED_BANNER_DURATION_MS = 2_400L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(CallUiState())
    val state: StateFlow<CallUiState> = _state.asStateFlow()

    private val _localVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val localVideoTrack: StateFlow<VideoTrack?> = _localVideoTrack.asStateFlow()

    private val _remoteVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val remoteVideoTrack: StateFlow<VideoTrack?> = _remoteVideoTrack.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var listeningJob: Job? = null

    private var timerJob: Job? = null
    private var ringTimeoutJob: Job? = null
    private var endedResetJob: Job? = null
    private var statsJob: Job? = null

    private var eglBase: EglBase? = null
    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrackInternal: VideoTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    private val pendingRemoteIceCandidates = mutableListOf<IceCandidate>()
    private var remoteDescriptionSet = false
    private var pendingOfferSdp: SessionDescription? = null
    private var pendingAcceptReceived = false
    private var hasCreatedOffer = false
    private var connectedAtMillis: Long = 0L
    private var prevAudioMode: Int = AudioManager.MODE_NORMAL
    private var prevSpeakerphoneOn: Boolean = false
    private var callAudioConfigured: Boolean = false
    private var activeRingtone: Ringtone? = null
    private var activeVibrator: Vibrator? = null
    private var lastLoggedLocalCandidateType: String = ""
    private var activeIceTurnEnabled: Boolean = false

    val eglBaseContext: EglBase.Context?
        get() {
            ensureEglBase()
            return eglBase?.eglBaseContext
        }

    fun startListening(context: Context) {
        appContext = context.applicationContext
        if (listeningJob?.isActive == true) return
        listeningJob = scope.launch {
            WeAppSocketManager.callEvents.collect { event ->
                handleSocketCallEvent(event.eventName, event.payload)
            }
        }
    }

    fun stopListening() {
        listeningJob?.cancel()
        listeningJob = null
        if (_state.value.isActive) {
            endCall(reason = "ended")
        }
    }

    fun stopIncomingAlerts() {
        runCatching { activeRingtone?.stop() }
        activeRingtone = null
        runCatching { activeVibrator?.cancel() }
        activeVibrator = null
    }

    private fun startIncomingAlerts(context: Context) {
        stopIncomingAlerts()
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val ringtone = RingtoneManager.getRingtone(context, uri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                ringtone?.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ringtone?.isLooping = true
            }
            ringtone?.play()
            activeRingtone = ringtone
        }
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator != null && vibrator.hasVibrator()) {
                val pattern = longArrayOf(0, 700, 600, 700, 600)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(pattern, 0)
                }
                activeVibrator = vibrator
            }
        }
    }

    private fun ensureEglBase() {
        if (eglBase == null) {
            eglBase = EglBase.create()
        }
    }

    private fun ensureFactory(context: Context): PeerConnectionFactory {
        peerConnectionFactory?.let { return it }
        ensureEglBase()
        val initOptions = PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
            .setEnableInternalTracer(false)
            .createInitializationOptions()
        PeerConnectionFactory.initialize(initOptions)

        val eglCtx = eglBase!!.eglBaseContext
        val encoderFactory = DefaultVideoEncoderFactory(eglCtx, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(eglCtx)
        val audioDeviceModule = JavaAudioDeviceModule.builder(context.applicationContext)
            .createAudioDeviceModule()

        val factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioDeviceModule)
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()
        audioDeviceModule.release()
        peerConnectionFactory = factory
        return factory
    }

    private fun googleFallbackIceServers(): List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
    )

    private suspend fun fetchIceServers(): Pair<List<PeerConnection.IceServer>, Boolean> {
        return try {
            val response = ApiClient.service().getCallIceServers()
            val mapped = response.iceServers.mapNotNull { dto ->
                val validUrls = dto.urls.map { it.trim() }.filter { it.isNotEmpty() }
                if (validUrls.isEmpty()) return@mapNotNull null
                val builder = PeerConnection.IceServer.builder(validUrls)
                if (!dto.username.isNullOrBlank()) builder.setUsername(dto.username)
                if (!dto.credential.isNullOrBlank()) builder.setPassword(dto.credential)
                builder.createIceServer()
            }
            if (mapped.isNotEmpty()) {
                Log.i(
                    LOG_TAG,
                    "Fetched ${mapped.size} ICE server entries (source=${response.source}, turnEnabled=${response.turnEnabled}, cached=${response.cached})"
                )
                mapped to response.turnEnabled
            } else {
                Log.w(LOG_TAG, "ICE servers response empty; falling back to Google STUN only")
                googleFallbackIceServers() to false
            }
        } catch (err: Exception) {
            Log.w(
                LOG_TAG,
                "Failed to fetch ICE servers (${err.message}); falling back to Google STUN stun:stun.l.google.com:19302"
            )
            googleFallbackIceServers() to false
        }
    }

    private fun hasMicPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasCameraPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    fun startOutgoingCall(
        context: Context,
        chatId: String,
        peerUserId: String,
        peerName: String,
        peerPhotoUrl: String,
        callType: String
    ) {
        val ctx = context.applicationContext
        appContext = ctx
        startListening(ctx)

        if (chatId.isBlank() || peerUserId.isBlank()) {
            Log.w(LOG_TAG, "Cannot start call: missing chatId or peerUserId")
            return
        }
        if (_state.value.isActive) {
            Log.w(LOG_TAG, "Ignoring outgoing call request: another call is already active")
            return
        }
        if (!hasMicPermission(ctx)) {
            Log.w(LOG_TAG, "Cannot start call: RECORD_AUDIO permission missing")
            return
        }

        val normalizedType = if (callType.equals("video", ignoreCase = true)) "video" else "voice"
        val cameraAllowed = normalizedType == "video" && hasCameraPermission(ctx)
        val callId = "call_${UUID.randomUUID().toString().replace("-", "").take(18)}"

        endedResetJob?.cancel()
        resetCallInternals()

        _state.value = CallUiState(
            callId = callId,
            chatId = chatId,
            peerUserId = peerUserId,
            peerName = peerName.ifBlank { "WeApp User" },
            peerPhotoUrl = peerPhotoUrl,
            callType = normalizedType,
            isOutgoing = true,
            phase = CallPhase.OUTGOING_CALLING,
            speakerOn = normalizedType == "video",
            cameraOff = !cameraAllowed,
            usingFrontCamera = true,
            statusHint = "Calling..."
        )

        Log.i(LOG_TAG, "Starting outgoing $normalizedType call id=$callId chat=$chatId peer=$peerUserId")

        configureCallAudio(ctx, speakerOn = normalizedType == "video")
        startRingTimeout(isOutgoing = true, callId = callId)

        scope.launch {
            val (iceServers, turnEnabled) = fetchIceServers()
            activeIceTurnEnabled = turnEnabled
            if (_state.value.callId != callId || !_state.value.isActive) return@launch
            _state.update { it.copy(turnEnabled = turnEnabled) }

            val pcReady = createPeerConnection(
                context = ctx,
                iceServers = iceServers,
                startWithVideo = cameraAllowed
            )
            if (!pcReady) {
                finishCallLocally(reason = "failed", hint = "Unable to start call", sendLog = true)
                return@launch
            }

            val sentOverSocket = WeAppSocketManager.sendCallInvite(
                callId = callId,
                chatId = chatId,
                targetUserId = peerUserId,
                callType = normalizedType
            )
            if (!sentOverSocket) {
                Log.i(LOG_TAG, "Socket disconnected during invite; sending HTTP fallback invite")
                runCatching {
                    val res = ApiClient.service().sendCallInviteHttp(
                        CallInviteRequest(
                            callId = callId,
                            chatId = chatId,
                            targetUserId = peerUserId,
                            callType = normalizedType
                        )
                    )
                    if (res.busy && _state.value.callId == callId) {
                        finishCallLocally(reason = "busy", hint = "User is busy", sendLog = false)
                    }
                }.onFailure { err ->
                    Log.w(LOG_TAG, "HTTP invite fallback failed: ${err.message}")
                }
            }

            // If recipient already accepted while we were fetching ICE servers
            if (pendingAcceptReceived && _state.value.callId == callId && !hasCreatedOffer) {
                createAndSendOffer(callId, chatId, peerUserId)
            }
        }
    }

    fun onIncomingCallFromPush(
        context: Context,
        callId: String,
        chatId: String,
        callerId: String,
        callerName: String,
        callerPhotoUrl: String,
        callType: String,
        autoAccept: Boolean = false
    ) {
        val ctx = context.applicationContext
        appContext = ctx
        startListening(ctx)
        if (callId.isBlank() || callerId.isBlank()) return

        val current = _state.value
        if (current.callId == callId && current.isActive) {
            if (autoAccept && current.phase == CallPhase.INCOMING) {
                acceptIncomingCall(ctx)
            }
            return
        }
        if (current.isActive) {
            WeAppSocketManager.sendCallBusy(callId, chatId, callerId)
            return
        }

        val normalizedType = if (callType.equals("video", ignoreCase = true)) "video" else "voice"
        endedResetJob?.cancel()
        resetCallInternals()

        _state.value = CallUiState(
            callId = callId,
            chatId = chatId,
            peerUserId = callerId,
            peerName = callerName.ifBlank { "WeApp User" },
            peerPhotoUrl = callerPhotoUrl,
            callType = normalizedType,
            isOutgoing = false,
            phase = CallPhase.INCOMING,
            speakerOn = normalizedType == "video",
            cameraOff = normalizedType != "video",
            usingFrontCamera = true,
            statusHint = if (normalizedType == "video") "Incoming video call" else "Incoming voice call"
        )

        Log.i(LOG_TAG, "Incoming $normalizedType call id=$callId from=$callerId ($callerName)")
        WeAppSocketManager.sendCallRinging(callId, chatId, callerId)
        startRingTimeout(isOutgoing = false, callId = callId)

        if (autoAccept) {
            acceptIncomingCall(ctx)
        } else {
            startIncomingAlerts(ctx)
        }
    }

    fun acceptIncomingCall(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val current = _state.value
        if (current.phase != CallPhase.INCOMING || current.callId.isBlank()) return

        if (!hasMicPermission(ctx)) {
            Log.w(LOG_TAG, "Cannot accept call: RECORD_AUDIO permission missing")
            return
        }

        stopIncomingAlerts()
        ringTimeoutJob?.cancel()
        ringTimeoutJob = null

        val enableVideo = current.isVideoCall && hasCameraPermission(ctx)
        _state.update {
            it.copy(
                phase = CallPhase.CONNECTING,
                cameraOff = !enableVideo,
                speakerOn = current.isVideoCall,
                statusHint = "Connecting..."
            )
        }

        configureCallAudio(ctx, speakerOn = current.isVideoCall)

        scope.launch {
            val (iceServers, turnEnabled) = fetchIceServers()
            activeIceTurnEnabled = turnEnabled
            if (_state.value.callId != current.callId || !_state.value.isActive) return@launch
            _state.update { it.copy(turnEnabled = turnEnabled) }

            val pcReady = createPeerConnection(
                context = ctx,
                iceServers = iceServers,
                startWithVideo = enableVideo
            )
            if (!pcReady) {
                finishCallLocally(reason = "failed", hint = "Unable to connect", sendLog = false)
                return@launch
            }

            WeAppSocketManager.sendCallAccept(current.callId, current.chatId, current.peerUserId)

            val queuedOffer = pendingOfferSdp
            if (queuedOffer != null) {
                pendingOfferSdp = null
                applyRemoteOfferAndAnswer(current.callId, current.chatId, current.peerUserId, queuedOffer)
            }
        }
    }

    fun rejectIncomingCall() {
        val current = _state.value
        if (current.callId.isBlank()) return
        stopIncomingAlerts()
        Log.i(LOG_TAG, "Rejecting incoming call id=${current.callId}")
        WeAppSocketManager.sendCallReject(
            callId = current.callId,
            chatId = current.chatId,
            targetUserId = current.peerUserId,
            reason = "rejected"
        )
        finishCallLocally(reason = "rejected", hint = "Call declined", sendLog = false)
    }

    fun endCall(reason: String = "ended") {
        val current = _state.value
        if (!current.isActive) return
        stopIncomingAlerts()
        val duration = if (connectedAtMillis > 0L) {
            ((System.currentTimeMillis() - connectedAtMillis) / 1000L).toInt().coerceAtLeast(1)
        } else {
            0
        }
        val effectiveReason = if (current.phase == CallPhase.OUTGOING_CALLING || current.phase == CallPhase.OUTGOING_RINGING) {
            if (reason == "missed") "missed" else "cancelled"
        } else {
            reason
        }
        Log.i(LOG_TAG, "Ending call id=${current.callId} reason=$effectiveReason duration=${duration}s")
        WeAppSocketManager.sendCallEnd(
            callId = current.callId,
            chatId = current.chatId,
            targetUserId = current.peerUserId,
            reason = effectiveReason,
            durationSec = duration
        )
        val hint = when (effectiveReason) {
            "missed" -> "No answer"
            "rejected" -> "Call declined"
            "busy" -> "User is busy"
            "cancelled" -> "Call cancelled"
            else -> if (duration > 0) "Call ended • ${formatDuration(duration)}" else "Call ended"
        }
        finishCallLocally(reason = effectiveReason, hint = hint, sendLog = false)
    }

    fun toggleMute() {
        val next = !_state.value.micMuted
        runCatching { localAudioTrack?.setEnabled(!next) }
        _state.update { it.copy(micMuted = next) }
        Log.i(LOG_TAG, "Mic muted=$next")
    }

    fun toggleSpeaker() {
        val next = !_state.value.speakerOn
        val ctx = appContext
        if (ctx != null) {
            applySpeakerRouting(ctx, next)
        }
        _state.update { it.copy(speakerOn = next) }
        Log.i(LOG_TAG, "Speaker=$next")
    }

    fun toggleCamera() {
        val ctx = appContext ?: return
        val current = _state.value
        if (!current.isActive) return

        val wantCameraOn = current.cameraOff
        if (wantCameraOn && !hasCameraPermission(ctx)) {
            Log.w(LOG_TAG, "Cannot enable camera: CAMERA permission not granted")
            return
        }

        if (wantCameraOn) {
            if (localVideoTrackInternal == null) {
                // Upgrade voice call to send video lazily without opening camera beforehand
                startCameraCapture(ctx)
                val track = localVideoTrackInternal
                val pc = peerConnection
                if (track != null && pc != null) {
                    runCatching { pc.addTrack(track, listOf("weapp_stream")) }
                    if (current.phase == CallPhase.CONNECTED) {
                        renegotiateOffer(current)
                    }
                }
            } else {
                localVideoTrackInternal?.setEnabled(true)
                runCatching { videoCapturer?.startCapture(720, 1280, 24) }
            }
            _state.update {
                it.copy(
                    cameraOff = false,
                    callType = if (it.isVideoCall) it.callType else "video"
                )
            }
        } else {
            localVideoTrackInternal?.setEnabled(false)
            runCatching { videoCapturer?.stopCapture() }
            _state.update { it.copy(cameraOff = true) }
        }
        Log.i(LOG_TAG, "Camera enabled=$wantCameraOn")
    }

    fun switchCamera() {
        val capturer = videoCapturer ?: return
        capturer.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                scope.launch {
                    _state.update { it.copy(usingFrontCamera = isFrontCamera) }
                    Log.i(LOG_TAG, "Switched camera: front=$isFrontCamera")
                }
            }

            override fun onCameraSwitchError(errorDescription: String?) {
                Log.w(LOG_TAG, "Camera switch error: $errorDescription")
            }
        })
    }

    fun clearEndedBanner() {
        endedResetJob?.cancel()
        endedResetJob = null
        if (_state.value.phase == CallPhase.ENDED) {
            _state.value = CallUiState()
        }
    }

    private fun handleSocketCallEvent(eventName: String, payload: Map<String, Any?>) {
        val callId = (payload["callId"] as? String).orEmpty().trim()
        val chatId = (payload["chatId"] as? String).orEmpty().trim()
        val current = _state.value

        when (eventName) {
            "call:invite" -> {
                val callerId = (payload["callerId"] as? String).orEmpty().trim()
                val callerName = (payload["callerName"] as? String).orEmpty().ifBlank { "WeApp User" }
                val callerPhoto = (payload["callerPhoto"] as? String).orEmpty()
                val callType = (payload["callType"] as? String).orEmpty().ifBlank { "voice" }
                val ctx = appContext ?: return
                onIncomingCallFromPush(
                    context = ctx,
                    callId = callId,
                    chatId = chatId,
                    callerId = callerId,
                    callerName = callerName,
                    callerPhotoUrl = callerPhoto,
                    callType = callType,
                    autoAccept = false
                )
            }
            "call:ringing" -> {
                if (callId == current.callId && current.isOutgoing && current.phase == CallPhase.OUTGOING_CALLING) {
                    Log.i(LOG_TAG, "Remote phone is ringing for call=$callId")
                    _state.update {
                        it.copy(phase = CallPhase.OUTGOING_RINGING, statusHint = "Ringing...")
                    }
                }
            }
            "call:accept" -> {
                if (callId == current.callId && current.isOutgoing) {
                    Log.i(LOG_TAG, "Call accepted by remote peer call=$callId")
                    ringTimeoutJob?.cancel()
                    ringTimeoutJob = null
                    pendingAcceptReceived = true
                    _state.update {
                        it.copy(phase = CallPhase.CONNECTING, statusHint = "Connecting...")
                    }
                    if (peerConnection != null && !hasCreatedOffer) {
                        createAndSendOffer(callId, current.chatId, current.peerUserId)
                    }
                }
            }
            "call:reject" -> {
                if (callId == current.callId && current.isActive) {
                    Log.i(LOG_TAG, "Call rejected by peer call=$callId")
                    stopIncomingAlerts()
                    finishCallLocally(reason = "rejected", hint = "Call declined", sendLog = false)
                }
            }
            "call:busy" -> {
                if (callId == current.callId && current.isActive) {
                    Log.i(LOG_TAG, "Remote peer is busy call=$callId")
                    stopIncomingAlerts()
                    finishCallLocally(reason = "busy", hint = "Line busy", sendLog = false)
                }
            }
            "call:end" -> {
                if (callId == current.callId && current.isActive) {
                    val reason = (payload["reason"] as? String).orEmpty().ifBlank { "ended" }
                    val dur = (payload["durationSec"] as? Number)?.toInt() ?: 0
                    Log.i(LOG_TAG, "Call ended by remote/server call=$callId reason=$reason dur=${dur}s")
                    stopIncomingAlerts()
                    val hint = when (reason) {
                        "missed" -> "Missed call"
                        "rejected" -> "Call declined"
                        "busy" -> "Line busy"
                        "cancelled" -> "Call cancelled"
                        else -> if (dur > 0) "Call ended • ${formatDuration(dur)}" else "Call ended"
                    }
                    finishCallLocally(reason = reason, hint = hint, sendLog = false)
                }
            }
            "webrtc:offer" -> {
                if (callId != current.callId || !current.isActive) return
                val sdpMap = payload["sdp"] as? Map<*, *> ?: return
                val sdpText = sdpMap["sdp"] as? String ?: return
                val offer = SessionDescription(SessionDescription.Type.OFFER, sdpText)
                if (peerConnection == null) {
                    pendingOfferSdp = offer
                } else {
                    applyRemoteOfferAndAnswer(callId, current.chatId, current.peerUserId, offer)
                }
            }
            "webrtc:answer" -> {
                if (callId != current.callId || !current.isActive) return
                val sdpMap = payload["sdp"] as? Map<*, *> ?: return
                val sdpText = sdpMap["sdp"] as? String ?: return
                val answer = SessionDescription(SessionDescription.Type.ANSWER, sdpText)
                val pc = peerConnection ?: return
                pc.setRemoteDescription(object : SimpleSdpObserver("setRemoteAnswer") {
                    override fun onSetSuccess() {
                        scope.launch {
                            remoteDescriptionSet = true
                            flushPendingRemoteCandidates()
                        }
                    }
                }, answer)
            }
            "webrtc:ice-candidate" -> {
                if (callId != current.callId || !current.isActive) return
                val candMap = payload["candidate"] as? Map<*, *> ?: return
                val candStr = candMap["candidate"] as? String ?: return
                val sdpMid = candMap["sdpMid"] as? String
                val sdpMLineIndex = (candMap["sdpMLineIndex"] as? Number)?.toInt() ?: 0
                val ice = IceCandidate(sdpMid, sdpMLineIndex, candStr)
                if (remoteDescriptionSet && peerConnection != null) {
                    peerConnection?.addIceCandidate(ice)
                } else {
                    pendingRemoteIceCandidates.add(ice)
                }
            }
        }
    }

    private fun createPeerConnection(
        context: Context,
        iceServers: List<PeerConnection.IceServer>,
        startWithVideo: Boolean
    ): Boolean {
        return try {
            val factory = ensureFactory(context)
            val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
                iceCandidatePoolSize = 2
            }

            val pc = factory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
                override fun onSignalingChange(newState: PeerConnection.SignalingState?) {
                    Log.i(LOG_TAG, "SignalingState=$newState")
                }

                override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                    Log.i(LOG_TAG, "IceConnectionState=$newState")
                    scope.launch {
                        when (newState) {
                            PeerConnection.IceConnectionState.CONNECTED,
                            PeerConnection.IceConnectionState.COMPLETED -> {
                                markCallConnected()
                                pollSelectedIceCandidatePair()
                            }
                            PeerConnection.IceConnectionState.DISCONNECTED -> {
                                if (_state.value.phase == CallPhase.CONNECTED) {
                                    _state.update { it.copy(statusHint = "Reconnecting...") }
                                }
                            }
                            PeerConnection.IceConnectionState.FAILED -> {
                                Log.w(LOG_TAG, "ICE connection FAILED (turnEnabled=$activeIceTurnEnabled)")
                                if (_state.value.isActive) {
                                    endCall(reason = "ended")
                                }
                            }
                            else -> Unit
                        }
                    }
                }

                override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                    Log.i(LOG_TAG, "PeerConnectionState=$newState")
                    if (newState == PeerConnection.PeerConnectionState.CONNECTED) {
                        scope.launch {
                            markCallConnected()
                            pollSelectedIceCandidatePair()
                        }
                    }
                }

                override fun onIceConnectionReceivingChange(receiving: Boolean) {
                    Log.i(LOG_TAG, "IceConnectionReceiving=$receiving")
                }

                override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) {
                    Log.i(LOG_TAG, "IceGatheringState=$newState")
                }

                override fun onIceCandidate(candidate: IceCandidate?) {
                    candidate ?: return
                    val candType = extractCandidateType(candidate.sdp)
                    if (candType.isNotEmpty()) {
                        lastLoggedLocalCandidateType = candType
                        Log.i(LOG_TAG, "Gathered local ICE candidate type=$candType mid=${candidate.sdpMid}")
                    }
                    val current = _state.value
                    if (current.isActive) {
                        WeAppSocketManager.sendWebRtcIceCandidate(
                            callId = current.callId,
                            chatId = current.chatId,
                            targetUserId = current.peerUserId,
                            sdpMid = candidate.sdpMid,
                            sdpMLineIndex = candidate.sdpMLineIndex,
                            candidate = candidate.sdp
                        )
                    }
                }

                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit

                override fun onAddStream(stream: MediaStream?) {
                    val track = stream?.videoTracks?.firstOrNull()
                    if (track != null) {
                        Log.i(LOG_TAG, "Remote video track added via stream")
                        _remoteVideoTrack.value = track
                    }
                }

                override fun onRemoveStream(stream: MediaStream?) = Unit
                override fun onDataChannel(dataChannel: DataChannel?) = Unit
                override fun onRenegotiationNeeded() = Unit

                override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                    val track = receiver?.track()
                    if (track is VideoTrack) {
                        Log.i(LOG_TAG, "Remote video track added via onAddTrack")
                        _remoteVideoTrack.value = track
                    }
                }

                override fun onTrack(transceiver: RtpTransceiver?) {
                    val track = transceiver?.receiver?.track()
                    if (track is VideoTrack) {
                        Log.i(LOG_TAG, "Remote video track added via onTrack")
                        _remoteVideoTrack.value = track
                    }
                }
            }) ?: return false

            peerConnection = pc

            // Audio track (always enabled on voice & video calls unless user mutes)
            val audioConstraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
            }
            val aSource = factory.createAudioSource(audioConstraints)
            val aTrack = factory.createAudioTrack("weapp_audio_0", aSource)
            aTrack.setEnabled(!_state.value.micMuted)
            audioSource = aSource
            localAudioTrack = aTrack
            pc.addTrack(aTrack, listOf("weapp_stream"))

            // Camera stays completely OFF on voice calls until user explicitly enables it
            if (startWithVideo) {
                startCameraCapture(context)
                localVideoTrackInternal?.let { vTrack ->
                    pc.addTrack(vTrack, listOf("weapp_stream"))
                }
            }
            true
        } catch (err: Exception) {
            Log.e(LOG_TAG, "Failed to create PeerConnection: ${err.message}", err)
            false
        }
    }

    private fun startCameraCapture(context: Context) {
        if (videoCapturer != null) return
        val factory = ensureFactory(context)
        ensureEglBase()
        val enumerator = Camera2Enumerator(context)
        val deviceName = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
            ?: enumerator.deviceNames.firstOrNull()
        if (deviceName == null) {
            Log.w(LOG_TAG, "No camera device found on this device")
            return
        }
        val capturer = enumerator.createCapturer(deviceName, null) ?: return
        val textureHelper = SurfaceTextureHelper.create("WeAppCaptureThread", eglBase!!.eglBaseContext)
        val vSource = factory.createVideoSource(capturer.isScreencast)
        capturer.initialize(textureHelper, context.applicationContext, vSource.capturerObserver)
        runCatching { capturer.startCapture(720, 1280, 24) }
            .onFailure { Log.w(LOG_TAG, "Camera startCapture failed: ${it.message}") }

        val vTrack = factory.createVideoTrack("weapp_video_0", vSource)
        vTrack.setEnabled(true)

        videoCapturer = capturer
        surfaceTextureHelper = textureHelper
        videoSource = vSource
        localVideoTrackInternal = vTrack
        _localVideoTrack.value = vTrack
        _state.update { it.copy(usingFrontCamera = enumerator.isFrontFacing(deviceName)) }
    }

    private fun createAndSendOffer(callId: String, chatId: String, peerUserId: String) {
        val pc = peerConnection ?: return
        hasCreatedOffer = true
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (_state.value.isVideoCall) "true" else "false"))
        }
        pc.createOffer(object : SimpleSdpObserver("createOffer") {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                sdp ?: return
                pc.setLocalDescription(object : SimpleSdpObserver("setLocalOffer") {
                    override fun onSetSuccess() {
                        Log.i(LOG_TAG, "Sending WebRTC offer for call=$callId")
                        WeAppSocketManager.sendWebRtcOffer(
                            callId = callId,
                            chatId = chatId,
                            targetUserId = peerUserId,
                            sdp = sdp.description,
                            type = "offer"
                        )
                    }
                }, sdp)
            }
        }, constraints)
    }

    private fun renegotiateOffer(current: CallUiState) {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }
        pc.createOffer(object : SimpleSdpObserver("renegotiateOffer") {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                sdp ?: return
                pc.setLocalDescription(object : SimpleSdpObserver("setLocalRenegOffer") {
                    override fun onSetSuccess() {
                        WeAppSocketManager.sendWebRtcOffer(
                            callId = current.callId,
                            chatId = current.chatId,
                            targetUserId = current.peerUserId,
                            sdp = sdp.description,
                            type = "offer"
                        )
                    }
                }, sdp)
            }
        }, constraints)
    }

    private fun applyRemoteOfferAndAnswer(
        callId: String,
        chatId: String,
        peerUserId: String,
        offer: SessionDescription
    ) {
        val pc = peerConnection ?: return
        pc.setRemoteDescription(object : SimpleSdpObserver("setRemoteOffer") {
            override fun onSetSuccess() {
                scope.launch {
                    remoteDescriptionSet = true
                    flushPendingRemoteCandidates()
                    val constraints = MediaConstraints().apply {
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (_state.value.isVideoCall) "true" else "false"))
                    }
                    pc.createAnswer(object : SimpleSdpObserver("createAnswer") {
                        override fun onCreateSuccess(answer: SessionDescription?) {
                            answer ?: return
                            pc.setLocalDescription(object : SimpleSdpObserver("setLocalAnswer") {
                                override fun onSetSuccess() {
                                    Log.i(LOG_TAG, "Sending WebRTC answer for call=$callId")
                                    WeAppSocketManager.sendWebRtcAnswer(
                                        callId = callId,
                                        chatId = chatId,
                                        targetUserId = peerUserId,
                                        sdp = answer.description,
                                        type = "answer"
                                    )
                                }
                            }, answer)
                        }
                    }, constraints)
                }
            }
        }, offer)
    }

    private fun flushPendingRemoteCandidates() {
        val pc = peerConnection ?: return
        if (pendingRemoteIceCandidates.isEmpty()) return
        val copy = pendingRemoteIceCandidates.toList()
        pendingRemoteIceCandidates.clear()
        copy.forEach { pc.addIceCandidate(it) }
    }

    private fun markCallConnected() {
        if (_state.value.phase == CallPhase.CONNECTED) return
        stopIncomingAlerts()
        ringTimeoutJob?.cancel()
        ringTimeoutJob = null
        connectedAtMillis = System.currentTimeMillis()
        _state.update {
            it.copy(
                phase = CallPhase.CONNECTED,
                statusHint = "Connected"
            )
        }
        Log.i(LOG_TAG, "Call CONNECTED id=${_state.value.callId}")
        timerJob?.cancel()
        timerJob = scope.launch {
            while (_state.value.phase == CallPhase.CONNECTED) {
                val secs = ((System.currentTimeMillis() - connectedAtMillis) / 1000L).toInt().coerceAtLeast(0)
                _state.update { it.copy(secondsElapsed = secs) }
                delay(1_000L)
            }
        }
    }

    private fun pollSelectedIceCandidatePair() {
        statsJob?.cancel()
        statsJob = scope.launch {
            delay(500L)
            val pc = peerConnection ?: return@launch
            pc.getStats { report ->
                val statsMap = report.statsMap
                val succeededPair = statsMap.values.firstOrNull { stat ->
                    stat.type == "candidate-pair" &&
                        stat.members["state"] == "succeeded" &&
                        (stat.members["nominated"] == true || stat.members["selected"] == true)
                } ?: statsMap.values.firstOrNull { stat ->
                    stat.type == "candidate-pair" && stat.members["state"] == "succeeded"
                }

                if (succeededPair != null) {
                    val localId = succeededPair.members["localCandidateId"] as? String
                    val remoteId = succeededPair.members["remoteCandidateId"] as? String
                    val localCand = localId?.let { statsMap[it] }
                    val remoteCand = remoteId?.let { statsMap[it] }
                    val localType = (localCand?.members?.get("candidateType") as? String)
                        ?: lastLoggedLocalCandidateType
                    val remoteType = (remoteCand?.members?.get("candidateType") as? String).orEmpty()
                    val protocol = (localCand?.members?.get("protocol") as? String).orEmpty()
                    val relayUsed = localType == "relay" || remoteType == "relay"
                    Log.i(
                        LOG_TAG,
                        "ICE candidate chosen: local=$localType remote=$remoteType protocol=$protocol relayUsed=$relayUsed"
                    )
                    scope.launch {
                        _state.update { it.copy(iceCandidateType = localType.ifBlank { remoteType }) }
                    }
                } else if (lastLoggedLocalCandidateType.isNotEmpty()) {
                    Log.i(LOG_TAG, "ICE candidate pair pending; last gathered local=$lastLoggedLocalCandidateType")
                }
            }
        }
    }

    private fun startRingTimeout(isOutgoing: Boolean, callId: String) {
        ringTimeoutJob?.cancel()
        ringTimeoutJob = scope.launch {
            delay(CALL_RING_TIMEOUT_MS)
            val current = _state.value
            if (current.callId == callId &&
                current.phase in setOf(CallPhase.OUTGOING_CALLING, CallPhase.OUTGOING_RINGING, CallPhase.INCOMING)
            ) {
                Log.i(LOG_TAG, "Call timed out after 45s id=$callId (missed)")
                stopIncomingAlerts()
                if (isOutgoing) {
                    endCall(reason = "missed")
                } else {
                    finishCallLocally(reason = "missed", hint = "Missed call", sendLog = false)
                }
            }
        }
    }

    private fun finishCallLocally(reason: String, hint: String, sendLog: Boolean) {
        val prev = _state.value
        val dur = if (connectedAtMillis > 0L) {
            ((System.currentTimeMillis() - connectedAtMillis) / 1000L).toInt().coerceAtLeast(0)
        } else {
            0
        }
        if (sendLog && prev.callId.isNotBlank() && prev.chatId.isNotBlank()) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    ApiClient.service().saveCallLogHttp(
                        CallLogRequest(
                            callId = prev.callId,
                            chatId = prev.chatId,
                            callType = prev.callType,
                            status = if (dur > 0) "completed" else reason,
                            durationSec = dur
                        )
                    )
                }
            }
        }
        resetCallInternals()
        restoreAudio()
        PushSyncBus.emitPushEvent("chat:message")

        _state.value = prev.copy(
            phase = CallPhase.ENDED,
            endReason = reason,
            statusHint = hint
        )

        endedResetJob?.cancel()
        endedResetJob = scope.launch {
            delay(ENDED_BANNER_DURATION_MS)
            if (_state.value.phase == CallPhase.ENDED) {
                _state.value = CallUiState()
            }
        }
    }

    private fun resetCallInternals() {
        stopIncomingAlerts()
        timerJob?.cancel()
        timerJob = null
        ringTimeoutJob?.cancel()
        ringTimeoutJob = null
        statsJob?.cancel()
        statsJob = null

        pendingRemoteIceCandidates.clear()
        pendingOfferSdp = null
        remoteDescriptionSet = false
        pendingAcceptReceived = false
        hasCreatedOffer = false
        connectedAtMillis = 0L
        lastLoggedLocalCandidateType = ""

        _localVideoTrack.value = null
        _remoteVideoTrack.value = null

        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        videoCapturer = null

        runCatching { surfaceTextureHelper?.dispose() }
        surfaceTextureHelper = null

        runCatching { localVideoTrackInternal?.dispose() }
        localVideoTrackInternal = null

        runCatching { videoSource?.dispose() }
        videoSource = null

        runCatching { localAudioTrack?.dispose() }
        localAudioTrack = null

        runCatching { audioSource?.dispose() }
        audioSource = null

        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
    }

    private fun configureCallAudio(context: Context, speakerOn: Boolean) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (!callAudioConfigured) {
            prevAudioMode = audioManager.mode
            @Suppress("DEPRECATION")
            prevSpeakerphoneOn = audioManager.isSpeakerphoneOn
            callAudioConfigured = true
        }
        runCatching { audioManager.mode = AudioManager.MODE_IN_COMMUNICATION }
        applySpeakerRouting(context, speakerOn)
    }

    private fun applySpeakerRouting(context: Context, speakerOn: Boolean) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = audioManager.availableCommunicationDevices
            val target = if (speakerOn) {
                devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            } else {
                devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                    ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET }
            }
            if (target != null) {
                runCatching { audioManager.setCommunicationDevice(target) }
            } else if (!speakerOn) {
                runCatching { audioManager.clearCommunicationDevice() }
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching { audioManager.isSpeakerphoneOn = speakerOn }
        }
    }

    private fun restoreAudio() {
        val ctx = appContext ?: return
        if (!callAudioConfigured) return
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = prevSpeakerphoneOn
            }
            audioManager.mode = prevAudioMode
        }
        callAudioConfigured = false
    }

    private fun extractCandidateType(candidateSdp: String): String {
        val tokens = candidateSdp.split(" ")
        val idx = tokens.indexOf("typ")
        return if (idx >= 0 && idx + 1 < tokens.size) tokens[idx + 1].lowercase() else ""
    }

    fun formatDuration(seconds: Int): String {
        val mins = seconds / 60
        val secs = seconds % 60
        return "%02d:%02d".format(mins, secs)
    }

    private open class SimpleSdpObserver(private val tag: String) : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) {
            Log.w(LOG_TAG, "$tag createFailure: $error")
        }

        override fun onSetFailure(error: String?) {
            Log.w(LOG_TAG, "$tag setFailure: $error")
        }
    }
}
