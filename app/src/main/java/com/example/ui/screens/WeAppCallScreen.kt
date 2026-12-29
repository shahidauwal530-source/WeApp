package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.calls.CallPhase
import com.example.calls.CallUiState
import com.example.calls.WeAppCallManager
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

private val CallBgTop = Color(0xFF0E131D)
private val CallBgBottom = Color(0xFF070A0F)
private val CallAcceptGreen = Color(0xFF16A34A)
private val CallEndRed = Color(0xFFDC2626)
private val CallControlSurface = Color(0x33FFFFFF)
private val CallControlActiveSurface = Color(0xFFFFFFFF)

@Composable
fun WeAppCallScreen(
    state: CallUiState,
    localVideoTrack: VideoTrack?,
    remoteVideoTrack: VideoTrack?,
    eglBaseContext: EglBase.Context?,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onEnd: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    modifier: Modifier = Modifier
) {
    val showRemoteVideo = remoteVideoTrack != null && state.phase == CallPhase.CONNECTED
    val showLocalPip = localVideoTrack != null && !state.cameraOff && eglBaseContext != null

    val statusText = when (state.phase) {
        CallPhase.OUTGOING_CALLING -> state.statusHint.ifBlank { "Calling..." }
        CallPhase.OUTGOING_RINGING -> state.statusHint.ifBlank { "Ringing..." }
        CallPhase.INCOMING -> if (state.isVideoCall) "Incoming video call" else "Incoming voice call"
        CallPhase.CONNECTING -> state.statusHint.ifBlank { "Connecting..." }
        CallPhase.CONNECTED -> WeAppCallManager.formatDuration(state.secondsElapsed)
        CallPhase.ENDED -> state.statusHint.ifBlank { "Call ended" }
        CallPhase.IDLE -> ""
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(CallBgTop, CallBgBottom))
            )
            .testTag("weapp_call_screen")
    ) {
        // Remote full-screen video
        if (showRemoteVideo && eglBaseContext != null) {
            WebRtcVideoSurface(
                track = remoteVideoTrack,
                eglBaseContext = eglBaseContext,
                mirror = false,
                isOverlay = false,
                modifier = Modifier.fillMaxSize()
            )
            // Subtle top & bottom scrims for legibility over live video
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))
                    )
            )
        } else {
            // Voice call / ringing / pre-video atmospheric layout
            CallAvatarStage(
                peerName = state.peerName,
                peerPhotoUrl = state.peerPhotoUrl,
                statusText = statusText,
                callType = state.callType,
                pulsing = state.phase in setOf(
                    CallPhase.OUTGOING_CALLING,
                    CallPhase.OUTGOING_RINGING,
                    CallPhase.INCOMING,
                    CallPhase.CONNECTING
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .padding(bottom = 96.dp)
            )
        }

        // Top header bar (shown compactly over remote video or as call type badge)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                color = Color(0x55000000),
                shape = RoundedCornerShape(999.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (state.isVideoCall) Icons.Filled.Videocam else Icons.Filled.Call,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (showRemoteVideo) {
                            "${state.peerName} • $statusText"
                        } else if (state.isVideoCall) {
                            "WeApp Video Call"
                        } else {
                            "WeApp Voice Call"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (state.iceCandidateType.isNotBlank() && state.phase == CallPhase.CONNECTED) {
                Surface(
                    color = if (state.iceCandidateType == "relay") Color(0xAA0D9488) else Color(0x55000000),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = if (state.iceCandidateType == "relay") "TURN" else state.iceCandidateType.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // Local video PiP preview
        if (showLocalPip && localVideoTrack != null && eglBaseContext != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 68.dp, end = 16.dp)
                    .size(width = 108.dp, height = 152.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.5.dp, Color(0x88FFFFFF), RoundedCornerShape(18.dp))
                    .background(Color.Black)
                    .testTag("call_local_pip")
            ) {
                WebRtcVideoSurface(
                    track = localVideoTrack,
                    eglBaseContext = eglBaseContext,
                    mirror = state.usingFrontCamera,
                    isOverlay = true,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Bottom controls
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (state.phase == CallPhase.INCOMING) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CallRoundAction(
                        icon = Icons.Filled.CallEnd,
                        label = "Decline",
                        containerColor = CallEndRed,
                        iconTint = Color.White,
                        sizeDp = 68,
                        testTag = "call_reject_button",
                        onClick = onReject
                    )
                    CallRoundAction(
                        icon = if (state.isVideoCall) Icons.Filled.Videocam else Icons.Filled.Call,
                        label = "Accept",
                        containerColor = CallAcceptGreen,
                        iconTint = Color.White,
                        sizeDp = 68,
                        testTag = "call_accept_button",
                        onClick = onAccept
                    )
                }
            } else if (state.phase != CallPhase.ENDED) {
                Surface(
                    color = Color(0x66111827),
                    shape = RoundedCornerShape(32.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CallToggleControl(
                            icon = if (state.micMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                            label = if (state.micMuted) "Unmute" else "Mute",
                            active = state.micMuted,
                            testTag = "call_mute_button",
                            onClick = onToggleMute
                        )
                        CallToggleControl(
                            icon = Icons.AutoMirrored.Filled.VolumeUp,
                            label = "Speaker",
                            active = state.speakerOn,
                            testTag = "call_speaker_button",
                            onClick = onToggleSpeaker
                        )
                        CallToggleControl(
                            icon = if (state.cameraOff) Icons.Filled.VideocamOff else Icons.Filled.Videocam,
                            label = if (state.cameraOff) "Cam Off" else "Camera",
                            active = !state.cameraOff,
                            testTag = "call_camera_button",
                            onClick = onToggleCamera
                        )
                        if (!state.cameraOff && localVideoTrack != null) {
                            CallToggleControl(
                                icon = Icons.Filled.Cameraswitch,
                                label = "Flip",
                                active = false,
                                testTag = "call_switch_camera_button",
                                onClick = onSwitchCamera
                            )
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            IconButton(
                                onClick = onEnd,
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(CallEndRed)
                                    .testTag("call_end_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CallEnd,
                                    contentDescription = "End call",
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "End",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.9f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CallAvatarStage(
    peerName: String,
    peerPhotoUrl: String,
    statusText: String,
    callType: String,
    pulsing: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "call_pulse")
    val ringScale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ring_scale"
    )
    val ringAlpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ring_alpha"
    )

    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(180.dp)
        ) {
            if (pulsing) {
                Box(
                    modifier = Modifier
                        .size(144.dp)
                        .scale(ringScale)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = ringAlpha))
                )
            }
            Box(
                modifier = Modifier
                    .size(124.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
                    .border(2.dp, Color(0x66FFFFFF), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (peerPhotoUrl.startsWith("http")) {
                    AsyncImage(
                        model = peerPhotoUrl,
                        contentDescription = peerName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = peerName,
                        tint = Color.White,
                        modifier = Modifier.size(56.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = peerName.ifBlank { "WeApp User" },
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = statusText.ifBlank {
                if (callType.equals("video", ignoreCase = true)) "Video call" else "Voice call"
            },
            color = Color.White.copy(alpha = 0.82f),
            style = MaterialTheme.typography.titleMedium
        )
    }
}

@Composable
private fun CallToggleControl(
    icon: ImageVector,
    label: String,
    active: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(62.dp)
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(50.dp)
                .clip(CircleShape)
                .background(if (active) CallControlActiveSurface else CallControlSurface)
                .testTag(testTag)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) Color(0xFF0F172A) else Color.White,
                modifier = Modifier.size(23.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.88f),
            maxLines = 1
        )
    }
}

@Composable
private fun CallRoundAction(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    iconTint: Color,
    sizeDp: Int,
    testTag: String,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .background(containerColor)
                .testTag(testTag)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = iconTint,
                modifier = Modifier.size(30.dp)
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
private fun WebRtcVideoSurface(
    track: VideoTrack,
    eglBaseContext: EglBase.Context,
    mirror: Boolean,
    isOverlay: Boolean,
    modifier: Modifier = Modifier
) {
    val rendererHolder = remember { arrayOfNulls<SurfaceViewRenderer>(1) }

    DisposableEffect(track, eglBaseContext, mirror) {
        val renderer = rendererHolder[0]
        if (renderer != null) {
            runCatching { renderer.setMirror(mirror) }
            runCatching { track.addSink(renderer) }
        }
        onDispose {
            val r = rendererHolder[0]
            if (r != null) {
                runCatching { track.removeSink(r) }
            }
        }
    }

    AndroidView(
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                init(eglBaseContext, null)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setEnableHardwareScaler(true)
                setMirror(mirror)
                setZOrderMediaOverlay(isOverlay)
                rendererHolder[0] = this
                runCatching { track.addSink(this) }
            }
        },
        update = { view ->
            rendererHolder[0] = view
            runCatching { view.setMirror(mirror) }
        },
        onRelease = { view ->
            runCatching { track.removeSink(view) }
            runCatching { view.release() }
            rendererHolder[0] = null
        },
        modifier = modifier
    )
}
