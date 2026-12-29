package com.example.calls

enum class CallPhase {
    IDLE,
    OUTGOING_CALLING,
    OUTGOING_RINGING,
    INCOMING,
    CONNECTING,
    CONNECTED,
    ENDED
}

data class CallUiState(
    val callId: String = "",
    val chatId: String = "",
    val peerUserId: String = "",
    val peerName: String = "",
    val peerPhotoUrl: String = "",
    val callType: String = "voice", // voice | video
    val isOutgoing: Boolean = true,
    val phase: CallPhase = CallPhase.IDLE,
    val secondsElapsed: Int = 0,
    val micMuted: Boolean = false,
    val speakerOn: Boolean = false,
    val cameraOff: Boolean = true,
    val usingFrontCamera: Boolean = true,
    val statusHint: String = "",
    val endReason: String = "",
    val iceCandidateType: String = "",
    val turnEnabled: Boolean = false
) {
    val isVideoCall: Boolean get() = callType.equals("video", ignoreCase = true)
    val isActive: Boolean get() = phase != CallPhase.IDLE && phase != CallPhase.ENDED
}
