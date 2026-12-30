package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ChatMessage
import com.example.data.local.LocalSyncState
import com.example.ui.theme.ChatGradientStart
import com.example.ui.theme.PoppinsFamily
import java.util.Locale
import kotlin.math.ceil

private val DEFAULT_WAVEFORM_BARS = listOf(
    28, 52, 78, 42, 68, 90, 62, 38, 74, 50,
    34, 66, 84, 48, 70, 56, 40, 82, 60, 44
)

@Composable
fun VoiceNoteBubbleContent(
    message: ChatMessage,
    isMine: Boolean,
    textColor: Color,
    isPlaying: Boolean,
    playbackPositionMs: Int,
    playbackDurationMs: Int,
    playbackSpeed: Float,
    hasActiveTrack: Boolean,
    onPlayPause: () -> Unit,
    onSeekFraction: (Float) -> Unit,
    onCycleSpeed: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUploading = isMine && (
        message.localSyncState == LocalSyncState.SENDING ||
            message.localSyncState == LocalSyncState.POSTING
        )
    val isFailed = isMine && message.localSyncState == LocalSyncState.FAILED
    val canPlay = !isUploading && !isFailed && message.mediaUrl.isNotBlank()

    val bars = if (message.waveform.isNotEmpty()) message.waveform else DEFAULT_WAVEFORM_BARS
    val fallbackDurationSec = message.audioDurationSec.coerceAtLeast(1)
    val effectiveDurationMs = if (hasActiveTrack && playbackDurationMs > 0) {
        playbackDurationMs
    } else {
        fallbackDurationSec * 1000
    }
    val clampedPosMs = if (hasActiveTrack) playbackPositionMs.coerceIn(0, effectiveDurationMs) else 0
    val playbackFraction = if (hasActiveTrack && effectiveDurationMs > 0) {
        (clampedPosMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val displayedSec = if (isPlaying || (hasActiveTrack && clampedPosMs > 0)) {
        ceil((effectiveDurationMs - clampedPosMs).coerceAtLeast(0) / 1000.0).toInt()
    } else {
        fallbackDurationSec
    }
    val timerLabel = String.format(Locale.US, "%d:%02d", displayedSec / 60, displayedSec % 60)

    val animatedProgress by animateFloatAsState(
        targetValue = message.uploadProgress.coerceIn(0.08f, 0.96f),
        animationSpec = tween(durationMillis = 220),
        label = "voice_upload_progress"
    )

    val accentColor = if (isMine) Color.White else ChatGradientStart
    val buttonBg = if (isMine) Color.White.copy(alpha = 0.20f) else ChatGradientStart.copy(alpha = 0.14f)
    val activeBarColor = if (isMine) Color.White else ChatGradientStart
    val inactiveBarColor = if (isMine) Color.White.copy(alpha = 0.36f) else ChatGradientStart.copy(alpha = 0.28f)
    val speedLabel = when {
        playbackSpeed >= 1.9f -> "2x"
        playbackSpeed >= 1.4f -> "1.5x"
        else -> "1x"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(min = 216.dp)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 48dp circular action slot: Play/Pause, thin upload ring, or compact Retry icon (never red)
        Box(
            modifier = Modifier.size(48.dp),
            contentAlignment = Alignment.Center
        ) {
            when {
                isUploading -> {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(buttonBg)
                            .testTag("voice_uploading_${message.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier.size(34.dp),
                            color = accentColor,
                            trackColor = accentColor.copy(alpha = 0.22f),
                            strokeWidth = 2.dp,
                            strokeCap = StrokeCap.Round
                        )
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Uploading voice message",
                            tint = accentColor.copy(alpha = 0.65f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                isFailed -> {
                    IconButton(
                        onClick = onRetry,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(buttonBg)
                            .testTag("voice_retry_${message.clientMessageId.ifBlank { message.id }}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Retry sending voice message",
                            tint = accentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                else -> {
                    IconButton(
                        onClick = onPlayPause,
                        enabled = canPlay,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(buttonBg)
                            .testTag("voice_play_${message.id}")
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "Pause voice message" else "Play voice message",
                            tint = if (canPlay) accentColor else accentColor.copy(alpha = 0.5f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .pointerInput(message.id, canPlay) {
                        if (!canPlay) return@pointerInput
                        detectTapGestures { offset ->
                            if (size.width > 0) {
                                onSeekFraction((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                    .pointerInput(message.id, canPlay) {
                        if (!canPlay) return@pointerInput
                        detectHorizontalDragGestures { change, _ ->
                            if (size.width > 0) {
                                change.consume()
                                onSeekFraction((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                    .testTag("voice_waveform_${message.id}")
            ) {
                val barCount = bars.size.coerceAtLeast(1)
                val step = size.width / barCount
                val barWidth = (step * 0.56f).coerceAtLeast(2.5f)
                val playedThreshold = playbackFraction * barCount

                bars.forEachIndexed { idx, amp ->
                    val normalized = (amp / 100f).coerceIn(0.18f, 1f)
                    val h = normalized * (size.height * 0.88f)
                    val x = idx * step + (step - barWidth) / 2f
                    val y = (size.height - h) / 2f
                    val isBarPlayed = hasActiveTrack && (idx + 0.35f) <= playedThreshold
                    drawRoundRect(
                        color = if (isBarPlayed || (!hasActiveTrack && !isUploading && !isFailed && isMine)) {
                            if (hasActiveTrack) activeBarColor else inactiveBarColor.copy(alpha = 0.75f)
                        } else {
                            inactiveBarColor
                        },
                        topLeft = Offset(x, y),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }

                // Scrubber thumb visible while actively playing or paused mid-track
                if (hasActiveTrack && (isPlaying || clampedPosMs > 0)) {
                    val thumbX = (playbackFraction * size.width).coerceIn(6f, size.width - 6f)
                    drawCircle(
                        color = activeBarColor,
                        radius = 5.dp.toPx(),
                        center = Offset(thumbX, size.height / 2f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isFailed) "$timerLabel • Tap retry" else timerLabel,
                    fontFamily = PoppinsFamily,
                    fontSize = 11.sp,
                    color = textColor.copy(alpha = 0.82f),
                    maxLines = 1
                )

                if (canPlay && (isPlaying || (hasActiveTrack && clampedPosMs > 0))) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isMine) Color.White.copy(alpha = 0.24f) else ChatGradientStart.copy(alpha = 0.14f),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onCycleSpeed)
                            .testTag("voice_speed_${message.id}")
                    ) {
                        Text(
                            text = speedLabel,
                            fontFamily = PoppinsFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = accentColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}
