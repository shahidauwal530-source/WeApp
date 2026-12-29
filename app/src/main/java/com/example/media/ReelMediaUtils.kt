package com.example.media

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import androidx.annotation.OptIn
import androidx.annotation.RawRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.RgbMatrix
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.example.R
import java.net.URLEncoder
import com.example.data.EfficiencyPolicy
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.cos
import kotlin.math.sin

enum class ReelFilter(
    val code: String,
    val label: String,
    val shortHint: String
) {
    NORMAL("normal", "Normal", "Original"),
    BEAUTY("beauty", "Beauty", "Glow & Bright"),
    BW("bw", "B&W", "Monochrome"),
    VINTAGE("vintage", "Vintage", "Warm Retro"),
    FUNNY("funny", "Funny Face", "Comic FX");

    fun toAndroidColorMatrix(): ColorMatrix? = when (this) {
        NORMAL -> null
        // Bright luminous skin glow ("fatar ta yi haske") + gentle warmth
        BEAUTY -> ColorMatrix(
            floatArrayOf(
                1.14f, 0.03f, 0.0f, 0f, 18f,
                0.02f, 1.12f, 0.02f, 0f, 16f,
                0.0f, 0.02f, 1.08f, 0f, 12f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        BW -> ColorMatrix().apply { setSaturation(0f) }
        VINTAGE -> ColorMatrix(
            floatArrayOf(
                0.98f, 0.28f, 0.08f, 0f, 12f,
                0.10f, 0.88f, 0.08f, 0f, 8f,
                0.04f, 0.14f, 0.68f, 0f, -6f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        FUNNY -> ColorMatrix(
            floatArrayOf(
                1.22f, -0.05f, 0.08f, 0f, 10f,
                -0.04f, 1.18f, 0.05f, 0f, 8f,
                0.08f, -0.04f, 1.24f, 0f, 10f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    fun toColorMatrixColorFilter(): ColorMatrixColorFilter? =
        toAndroidColorMatrix()?.let { ColorMatrixColorFilter(it) }

    @OptIn(UnstableApi::class)
    fun toMedia3Effects(): List<Effect> = when (this) {
        NORMAL -> emptyList()
        BW -> listOf(RgbFilter.createGrayscaleFilter())
        BEAUTY -> listOf(
            RgbMatrix { _, _ ->
                // Column-major 4x4 RGBA matrix for warm brightened Beauty glow
                floatArrayOf(
                    1.14f, 0.02f, 0.00f, 0f,
                    0.03f, 1.12f, 0.02f, 0f,
                    0.00f, 0.02f, 1.08f, 0f,
                    0.06f, 0.055f, 0.04f, 1f
                )
            }
        )
        VINTAGE -> listOf(
            RgbMatrix { _, _ ->
                floatArrayOf(
                    0.96f, 0.10f, 0.04f, 0f,
                    0.26f, 0.88f, 0.12f, 0f,
                    0.08f, 0.08f, 0.68f, 0f,
                    0.04f, 0.02f, -0.02f, 1f
                )
            }
        )
        FUNNY -> listOf(
            RgbMatrix { _, _ ->
                floatArrayOf(
                    1.20f, -0.03f, 0.06f, 0f,
                    -0.04f, 1.16f, 0.04f, 0f,
                    0.06f, -0.03f, 1.22f, 0f,
                    0.03f, 0.02f, 0.03f, 1f
                )
            }
        )
    }

    companion object {
        fun fromCode(code: String?): ReelFilter =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: NORMAL
    }
}

data class ReelMusicTrack(
    val id: String,
    val title: String,
    val artist: String,
    val durationLabel: String,
    @RawRes val rawResId: Int?,
    val streamUrl: String = ""
)

object ReelMusicCatalog {
    val ORIGINAL = ReelMusicTrack(
        id = "",
        title = "Original Sound",
        artist = "Camera / Video Audio",
        durationLabel = "Auto",
        rawResId = null,
        streamUrl = ""
    )

    val tracks: List<ReelMusicTrack> = listOf(
        ORIGINAL,
        ReelMusicTrack(
            id = "afrobeat_pulse",
            title = "Afrobeat Pulse",
            artist = "WeApp Sounds",
            durationLabel = "0:08 Loop",
            rawResId = R.raw.reel_beat_afrobeat
        ),
        ReelMusicTrack(
            id = "arewa_groove",
            title = "Arewa Kalangu Groove",
            artist = "WeApp Sounds",
            durationLabel = "0:08 Loop",
            rawResId = R.raw.reel_beat_hausa
        ),
        ReelMusicTrack(
            id = "trap_hiphop",
            title = "Street Trap Beat",
            artist = "WeApp Sounds",
            durationLabel = "0:08 Loop",
            rawResId = R.raw.reel_beat_hiphop
        ),
        ReelMusicTrack(
            id = "lofi_chill",
            title = "Lo-Fi Night Chill",
            artist = "WeApp Sounds",
            durationLabel = "0:08 Loop",
            rawResId = R.raw.reel_beat_lofi
        ),
        ReelMusicTrack(
            id = "dance_pop",
            title = "Dance Pop Energy",
            artist = "WeApp Sounds",
            durationLabel = "0:08 Loop",
            rawResId = R.raw.reel_beat_pop
        )
    )

    fun byId(id: String?): ReelMusicTrack? {
        if (id.isNullOrBlank()) return null
        val local = tracks.firstOrNull { it.id == id }
        if (local != null) return local
        if (id.startsWith("audius_")) {
            val rawId = id.removePrefix("audius_").trim()
            if (rawId.isNotEmpty()) {
                val encoded = runCatching { URLEncoder.encode(rawId, "UTF-8") }.getOrDefault(rawId)
                return ReelMusicTrack(
                    id = id,
                    title = "Audius Track",
                    artist = "Audius",
                    durationLabel = "Audio",
                    rawResId = null,
                    streamUrl = "https://api.audius.co/v1/tracks/$encoded/stream?app_name=WeApp"
                )
            }
        }
        return null
    }
}

@OptIn(UnstableApi::class)
class ReelAudioLoopPlayer(
    private val context: Context,
    private val onStateChanged: ((isBuffering: Boolean, isPlaying: Boolean) -> Unit)? = null,
    private val onError: ((String) -> Unit)? = null
) {
    private var mediaPlayer: MediaPlayer? = null
    private var exoPlayer: ExoPlayer? = null
    private var currentRawRes: Int? = null
    private var currentStreamUrl: String? = null
    private var isPreparedStream: Boolean = false
    private var desiredPlay: Boolean = false
    private var desiredMuted: Boolean = false

    private val exoListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            val playing = exoPlayer?.isPlaying == true || (playbackState == Player.STATE_READY && desiredPlay)
            onStateChanged?.invoke(buffering, playing)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val buffering = exoPlayer?.playbackState == Player.STATE_BUFFERING
            onStateChanged?.invoke(buffering, isPlaying)
        }

        override fun onPlayerError(error: PlaybackException) {
            isPreparedStream = false
            onStateChanged?.invoke(false, false)
            onError?.invoke(error.localizedMessage ?: "Unable to stream this track. Try another one.")
        }
    }

    fun sync(rawResId: Int?, shouldPlay: Boolean, muted: Boolean = false) {
        syncTrack(rawResId = rawResId, streamUrl = null, shouldPlay = shouldPlay, muted = muted)
    }

    fun syncTrack(rawResId: Int?, streamUrl: String?, shouldPlay: Boolean, muted: Boolean = false) {
        val cleanStream = streamUrl?.trim().orEmpty()
        desiredPlay = shouldPlay
        desiredMuted = muted

        if ((rawResId == null && cleanStream.isEmpty()) || !shouldPlay) {
            if (rawResId == null && cleanStream.isEmpty()) {
                release()
            } else {
                runCatching {
                    if (mediaPlayer?.isPlaying == true) mediaPlayer?.pause()
                }
                runCatching {
                    exoPlayer?.playWhenReady = false
                    exoPlayer?.pause()
                }
                onStateChanged?.invoke(false, false)
            }
            return
        }

        if (rawResId != null) {
            if (currentRawRes != rawResId || mediaPlayer == null) {
                release()
                runCatching {
                    val mp = MediaPlayer.create(context, rawResId)
                    if (mp != null) {
                        mp.isLooping = true
                        val vol = if (muted) 0f else 0.85f
                        mp.setVolume(vol, vol)
                        mp.start()
                        mediaPlayer = mp
                        currentRawRes = rawResId
                        currentStreamUrl = null
                        isPreparedStream = true
                        onStateChanged?.invoke(false, true)
                    } else {
                        onError?.invoke("Unable to play local beat.")
                    }
                }.onFailure {
                    onError?.invoke(it.localizedMessage ?: "Unable to play local beat.")
                }
            } else {
                runCatching {
                    val vol = if (muted) 0f else 0.85f
                    mediaPlayer?.setVolume(vol, vol)
                    if (mediaPlayer?.isPlaying != true) mediaPlayer?.start()
                    onStateChanged?.invoke(false, true)
                }
            }
            return
        }

        // Stream URL (Audius or custom uploaded MP3/M4A) via Media3 ExoPlayer
        // Handles HTTP 302 cross-host redirects & chunked streams reliably on Android.
        val normalizedStream = if (cleanStream.startsWith("http://")) {
            cleanStream.replaceFirst("http://", "https://")
        } else {
            cleanStream
        }
        if (currentStreamUrl != normalizedStream || exoPlayer == null) {
            release()
            isPreparedStream = false
            onStateChanged?.invoke(true, false)
            runCatching {
                val httpFactory = DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(10_000)
                    .setReadTimeoutMs(15_000)
                    .setUserAgent("WeApp-Android/1.0")
                val audioAttrs = AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build()
                val player = ExoPlayer.Builder(context)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
                    .setAudioAttributes(audioAttrs, false)
                    .build()
                player.repeatMode = Player.REPEAT_MODE_ONE
                player.volume = if (desiredMuted) 0f else 0.90f
                player.addListener(exoListener)
                player.setMediaItem(MediaItem.fromUri(Uri.parse(normalizedStream)))
                player.playWhenReady = desiredPlay
                player.prepare()
                exoPlayer = player
                currentStreamUrl = normalizedStream
                currentRawRes = null
                isPreparedStream = true
            }.onFailure { err ->
                onStateChanged?.invoke(false, false)
                onError?.invoke(err.localizedMessage ?: "Unable to stream this track.")
            }
        } else {
            runCatching {
                val player = exoPlayer ?: return
                player.volume = if (muted) 0f else 0.90f
                player.playWhenReady = true
                if (!player.isPlaying) player.play()
                onStateChanged?.invoke(player.playbackState == Player.STATE_BUFFERING, player.isPlaying)
            }
        }
    }

    fun release() {
        runCatching {
            exoPlayer?.removeListener(exoListener)
            exoPlayer?.release()
        }
        exoPlayer = null
        runCatching {
            if (isPreparedStream) mediaPlayer?.stop()
        }
        runCatching {
            mediaPlayer?.release()
        }
        mediaPlayer = null
        currentRawRes = null
        currentStreamUrl = null
        isPreparedStream = false
    }
}

@Composable
fun ReelFilterOverlayCanvas(
    filter: ReelFilter,
    modifier: Modifier = Modifier,
    animateFx: Boolean = true
) {
    if (filter == ReelFilter.NORMAL || filter == ReelFilter.BW) return

    val reduceAnimations = com.example.ui.theme.LocalReduceAnimations.current
    val shouldAnimate = animateFx && !reduceAnimations
    val pulse = if (shouldAnimate) {
        val infiniteTransition = rememberInfiniteTransition(label = "reel_filter_fx")
        val animated by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1800, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulse"
        )
        animated
    } else {
        0.5f
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        when (filter) {
            ReelFilter.BEAUTY -> {
                // Soft warm radial skin illumination glow ("fatar ta yi haske")
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0x28FFF3E0),
                            Color(0x16FFE0B2),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.42f),
                        radius = size.minDimension * 0.72f
                    )
                )
            }
            ReelFilter.VINTAGE -> {
                // Warm sepia haze + classic film corner vignette
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0x3378461E),
                            Color(0x661C0D04)
                        ),
                        center = center,
                        radius = size.maxDimension * 0.68f
                    )
                )
            }
            ReelFilter.FUNNY -> {
                // Funny comic face filter: neon shades, golden crown & floating sparkles around center face zone
                val cx = size.width * 0.5f
                val eyeY = size.height * 0.40f
                val lensW = size.minDimension * 0.17f
                val lensH = lensW * 0.62f
                val gap = size.minDimension * 0.045f

                // Golden crown bobbing above forehead
                val bob = (pulse - 0.5f) * 14f
                val crownTopY = eyeY - size.minDimension * 0.22f + bob
                val crownW = size.minDimension * 0.26f
                val crownH = crownW * 0.55f
                val crownPath = Path().apply {
                    moveTo(cx - crownW / 2f, crownTopY + crownH)
                    lineTo(cx - crownW / 2f, crownTopY + crownH * 0.25f)
                    lineTo(cx - crownW * 0.22f, crownTopY + crownH * 0.58f)
                    lineTo(cx, crownTopY)
                    lineTo(cx + crownW * 0.22f, crownTopY + crownH * 0.58f)
                    lineTo(cx + crownW / 2f, crownTopY + crownH * 0.25f)
                    lineTo(cx + crownW / 2f, crownTopY + crownH)
                    close()
                }
                drawPath(
                    path = crownPath,
                    color = Color(0xFFFFD54F).copy(alpha = 0.88f)
                )
                drawPath(
                    path = crownPath,
                    color = Color(0xFFFF8F00),
                    style = Stroke(width = 4f)
                )

                // Neon cool party sunglasses over eye zone
                val leftLensX = cx - gap / 2f - lensW
                val rightLensX = cx + gap / 2f
                drawRoundRect(
                    color = Color(0xCC111827),
                    topLeft = Offset(leftLensX, eyeY - lensH / 2f),
                    size = Size(lensW, lensH),
                    cornerRadius = CornerRadius(14f, 14f)
                )
                drawRoundRect(
                    color = Color(0xFF00E5FF),
                    topLeft = Offset(leftLensX, eyeY - lensH / 2f),
                    size = Size(lensW, lensH),
                    cornerRadius = CornerRadius(14f, 14f),
                    style = Stroke(width = 5f)
                )
                drawRoundRect(
                    color = Color(0xCC111827),
                    topLeft = Offset(rightLensX, eyeY - lensH / 2f),
                    size = Size(lensW, lensH),
                    cornerRadius = CornerRadius(14f, 14f)
                )
                drawRoundRect(
                    color = Color(0xFFFF4081),
                    topLeft = Offset(rightLensX, eyeY - lensH / 2f),
                    size = Size(lensW, lensH),
                    cornerRadius = CornerRadius(14f, 14f),
                    style = Stroke(width = 5f)
                )
                drawLine(
                    color = Color.White,
                    start = Offset(leftLensX + lensW, eyeY - lensH * 0.1f),
                    end = Offset(rightLensX, eyeY - lensH * 0.1f),
                    strokeWidth = 5f,
                    cap = StrokeCap.Round
                )

                // Orbiting sparkles
                for (i in 0 until 6) {
                    val angle = i * (Math.PI / 3.0) + pulse * Math.PI * 0.6
                    val rx = size.minDimension * 0.34f
                    val ry = size.minDimension * 0.25f
                    val sx = cx + (cos(angle) * rx).toFloat()
                    val sy = eyeY + (sin(angle) * ry).toFloat()
                    drawCircle(
                        color = if (i % 2 == 0) Color(0xFFFFEA00) else Color(0xFF00E5FF),
                        radius = 6f + pulse * 4f,
                        center = Offset(sx, sy),
                        alpha = 0.78f
                    )
                }
            }
            else -> Unit
        }
    }
}

suspend fun probeVideoDurationMs(context: Context, uri: Uri): Long = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
        if (uri.scheme == "file") {
            retriever.setDataSource(uri.path)
        } else {
            retriever.setDataSource(context, uri)
        }
        val raw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
        raw?.toLongOrNull()?.coerceAtLeast(1000L) ?: 15_000L
    } catch (_: Exception) {
        15_000L
    } finally {
        runCatching { retriever.release() }
    }
}

fun formatDurationLabel(durationMs: Long): String {
    val totalSecs = (durationMs.coerceAtLeast(1000L) / 1000L).toInt()
    val mins = totalSecs / 60
    val secs = totalSecs % 60
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

data class VideoProbeMetadata(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val bitrateBps: Int
)

suspend fun probeVideoMetadata(context: Context, uri: Uri): VideoProbeMetadata = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
        if (uri.scheme == "file") {
            retriever.setDataSource(uri.path)
        } else {
            retriever.setDataSource(context, uri)
        }
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull()?.coerceAtLeast(1000L) ?: 15_000L
        val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            ?.toIntOrNull() ?: 0
        val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            ?.toIntOrNull() ?: 0
        val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
            ?.toIntOrNull() ?: 0
        VideoProbeMetadata(durationMs = duration, width = width, height = height, bitrateBps = bitrate)
    } catch (_: Exception) {
        VideoProbeMetadata(durationMs = 15_000L, width = 0, height = 0, bitrateBps = 0)
    } finally {
        runCatching { retriever.release() }
    }
}

@OptIn(UnstableApi::class)
suspend fun exportEditedReelVideo(
    context: Context,
    sourceUri: Uri,
    trimStartMs: Long,
    trimEndMs: Long,
    totalDurationMs: Long,
    filter: ReelFilter,
    lowBitrateMode: Boolean = false,
    lowestMode: Boolean = false,
    onProgress: (Float) -> Unit = {}
): Result<Uri> {
    val metadata = probeVideoMetadata(context, sourceUri)
    val shortSide = minOf(metadata.width, metadata.height)
    val targetBitrate = when {
        lowestMode -> EfficiencyPolicy.REEL_LOWEST_BITRATE_BPS
        lowBitrateMode -> EfficiencyPolicy.REEL_SAVER_BITRATE_BPS
        else -> EfficiencyPolicy.REEL_STANDARD_LOW_BITRATE_BPS
    }
    val needsResolutionDownscale = shortSide > EfficiencyPolicy.REEL_MAX_SHORT_SIDE_PX
    val needsBitrateCompress = metadata.bitrateBps <= 0 || metadata.bitrateBps > (targetBitrate * 115 / 100)
    val needsTrim = trimStartMs > 250L || (totalDurationMs > 0L && trimEndMs < totalDurationMs - 400L)
    val filterEffects = filter.toMedia3Effects()

    if (!needsTrim && filterEffects.isEmpty() && !needsResolutionDownscale && !needsBitrateCompress) {
        onProgress(1f)
        return Result.success(sourceUri)
    }

    val outputFile = File(context.cacheDir, "weapp_export_${System.currentTimeMillis()}.mp4")
    if (outputFile.exists()) outputFile.delete()

    val mediaItemBuilder = MediaItem.Builder().setUri(sourceUri)
    if (needsTrim) {
        mediaItemBuilder.setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(trimStartMs.coerceAtLeast(0L))
                .setEndPositionMs(trimEndMs.coerceAtLeast(trimStartMs + 1000L))
                .build()
        )
    }

    val maxShortSide = if (lowestMode) 480 else EfficiencyPolicy.REEL_MAX_SHORT_SIDE_PX
    val targetHeight = if (metadata.width > 0 && metadata.height > metadata.width) {
        val scaled = ((metadata.height.toFloat() / metadata.width.toFloat()) * maxShortSide)
            .toInt()
            .coerceIn(maxShortSide, 1280)
        (scaled / 2) * 2
    } else {
        maxShortSide
    }
    val videoEffects = buildList<Effect> {
        addAll(filterEffects)
        if (shortSide <= 0 || shortSide > maxShortSide) {
            add(Presentation.createForHeight(targetHeight))
        }
    }

    val editedItem = EditedMediaItem.Builder(mediaItemBuilder.build())
        .setEffects(Effects(emptyList(), videoEffects))
        .build()

    return withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont: CancellableContinuation<Result<Uri>> ->
            var progressJob: Job? = null
            val listener = object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    progressJob?.cancel()
                    onProgress(1f)
                    if (cont.isActive) {
                        cont.resume(Result.success(Uri.fromFile(outputFile)))
                    }
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    progressJob?.cancel()
                    if (outputFile.exists()) outputFile.delete()
                    if (cont.isActive) {
                        // If compression-only failed on a strict OEM codec without edits, fall back cleanly
                        if (!needsTrim && filterEffects.isEmpty()) {
                            onProgress(1f)
                            cont.resume(Result.success(sourceUri))
                        } else {
                            cont.resume(Result.failure(exportException))
                        }
                    }
                }
            }

            val encoderFactory = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(
                    VideoEncoderSettings.Builder()
                        .setBitrate(targetBitrate)
                        .build()
                )
                .build()

            val transformer = Transformer.Builder(context)
                .setEncoderFactory(encoderFactory)
                .addListener(listener)
                .build()

            try {
                transformer.start(editedItem, outputFile.absolutePath)
                val progressHolder = ProgressHolder()
                progressJob = CoroutineScope(Dispatchers.Main).launch {
                    while (isActive && cont.isActive) {
                        val state = transformer.getProgress(progressHolder)
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress((progressHolder.progress / 100f).coerceIn(0f, 0.99f))
                        }
                        delay(200)
                    }
                }
            } catch (e: Exception) {
                progressJob?.cancel()
                if (cont.isActive) {
                    cont.resume(Result.failure(e))
                }
            }

            cont.invokeOnCancellation {
                progressJob?.cancel()
                runCatching { transformer.cancel() }
                if (outputFile.exists()) outputFile.delete()
            }
        }
    }
}
