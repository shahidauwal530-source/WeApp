package com.example.ui.screens.reels

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.VideoReel
import com.example.media.ReelAudioLoopPlayer
import com.example.media.ReelFilter
import com.example.media.ReelFilterOverlayCanvas
import com.example.media.ReelMusicCatalog
import com.example.media.ReelMusicTrack
import com.example.ui.theme.*

@Composable
fun ReelVideoPlayerBox(
    videoUrl: String?,
    sourceVideoUrl: String = "",
    sourceAuthorName: String = "",
    reelMode: String = "normal",
    filter: ReelFilter = ReelFilter.NORMAL,
    isPlaying: Boolean,
    isMuted: Boolean,
    allowAutoPreload: Boolean = true,
    trimStartMs: Long? = null,
    trimEndMs: Long? = null,
    accentTheme: String = "purple_blue",
    modifier: Modifier = Modifier,
    onProgressUpdate: ((Float) -> Unit)? = null
) {
    val cleanVideo = videoUrl?.trim().orEmpty()
    val cleanSource = sourceVideoUrl.trim()
    val shouldLoadStream = isPlaying || allowAutoPreload || !cleanVideo.startsWith("http", ignoreCase = true)

    if (cleanVideo.isEmpty()) {
        val bgGradient = when (accentTheme) {
            "neon_cyan" -> listOf(Color(0xFF0A192F), Color(0xFF0E7490), Color(0xFF2563EB))
            "sunset_fire" -> listOf(Color(0xFF2D0A1B), Color(0xFF9F1239), Color(0xFF7C3AED))
            "emerald_pulse" -> listOf(Color(0xFF052E16), Color(0xFF047857), Color(0xFF2563EB))
            else -> listOf(WeMediaSurfaceCard, WePurpleDark, WePink)
        }
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(bgGradient))
        ) {
            ReelFilterOverlayCanvas(
                filter = filter,
                animateFx = isPlaying,
                modifier = Modifier.fillMaxSize()
            )
        }
        return
    }

    if (reelMode.equals("duet", ignoreCase = true) && cleanSource.isNotEmpty()) {
        Row(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                SingleExoPlayerSurface(
                    mediaItems = listOf(MediaItem.fromUri(cleanSource)),
                    filter = ReelFilter.NORMAL,
                    isPlaying = isPlaying,
                    isMuted = isMuted,
                    shouldLoadStream = shouldLoadStream,
                    label = if (sourceAuthorName.isNotBlank()) "@$sourceAuthorName" else "Original",
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(Color.White.copy(alpha = 0.25f))
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                SingleExoPlayerSurface(
                    mediaItems = listOf(MediaItem.fromUri(cleanVideo)),
                    filter = filter,
                    isPlaying = isPlaying,
                    isMuted = isMuted,
                    shouldLoadStream = shouldLoadStream,
                    label = "Duet",
                    modifier = Modifier.fillMaxSize(),
                    onProgressUpdate = onProgressUpdate
                )
                ReelFilterOverlayCanvas(
                    filter = filter,
                    animateFx = isPlaying,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    } else if (reelMode.equals("stitch", ignoreCase = true) && cleanSource.isNotEmpty()) {
        val stitchOriginal = remember(cleanSource) {
            MediaItem.Builder()
                .setUri(cleanSource)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(0L)
                        .setEndPositionMs(5_000L)
                        .build()
                )
                .build()
        }
        val stitchUser = remember(cleanVideo, trimStartMs, trimEndMs) {
            buildClippedOrPlainItem(cleanVideo, trimStartMs, trimEndMs)
        }
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            SingleExoPlayerSurface(
                mediaItems = listOf(stitchOriginal, stitchUser),
                filter = filter,
                isPlaying = isPlaying,
                isMuted = isMuted,
                shouldLoadStream = shouldLoadStream,
                label = null,
                modifier = Modifier.fillMaxSize(),
                onProgressUpdate = onProgressUpdate
            )
            ReelFilterOverlayCanvas(
                filter = filter,
                animateFx = isPlaying,
                modifier = Modifier.fillMaxSize()
            )
        }
    } else {
        val item = remember(cleanVideo, trimStartMs, trimEndMs) {
            buildClippedOrPlainItem(cleanVideo, trimStartMs, trimEndMs)
        }
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            SingleExoPlayerSurface(
                mediaItems = listOf(item),
                filter = filter,
                isPlaying = isPlaying,
                isMuted = isMuted,
                shouldLoadStream = shouldLoadStream,
                label = null,
                modifier = Modifier.fillMaxSize(),
                onProgressUpdate = onProgressUpdate
            )
            ReelFilterOverlayCanvas(
                filter = filter,
                animateFx = isPlaying,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private fun buildClippedOrPlainItem(
    uri: String,
    trimStartMs: Long?,
    trimEndMs: Long?
): MediaItem {
    val builder = MediaItem.Builder().setUri(uri)
    if (trimStartMs != null && trimEndMs != null && trimEndMs > trimStartMs + 300L) {
        builder.setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(trimStartMs.coerceAtLeast(0L))
                .setEndPositionMs(trimEndMs)
                .build()
        )
    }
    return builder.build()
}

@OptIn(UnstableApi::class)
@Composable
private fun SingleExoPlayerSurface(
    mediaItems: List<MediaItem>,
    filter: ReelFilter,
    isPlaying: Boolean,
    isMuted: Boolean,
    shouldLoadStream: Boolean,
    label: String?,
    modifier: Modifier = Modifier,
    onProgressUpdate: ((Float) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isBuffering by remember { mutableStateOf(false) }
    var hasError by remember { mutableStateOf(false) }
    var hasPreparedCurrentItems by remember(mediaItems) { mutableStateOf(false) }
    var lifecycleResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
        }
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> lifecycleResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    lifecycleResumed = false
                    exoPlayer.playWhenReady = false
                    exoPlayer.pause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(exoPlayer, mediaItems, filter, shouldLoadStream) {
        hasError = false
        if (!shouldLoadStream) {
            isBuffering = false
            exoPlayer.playWhenReady = false
            if (hasPreparedCurrentItems) {
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
                hasPreparedCurrentItems = false
            }
            return@LaunchedEffect
        }
        isBuffering = true
        runCatching {
            exoPlayer.setVideoEffects(filter.toMedia3Effects())
        }
        if (!hasPreparedCurrentItems) {
            exoPlayer.setMediaItems(mediaItems, true)
            exoPlayer.prepare()
            hasPreparedCurrentItems = true
        }
    }

    LaunchedEffect(exoPlayer, isPlaying, lifecycleResumed, hasPreparedCurrentItems) {
        if (!hasPreparedCurrentItems) {
            exoPlayer.playWhenReady = false
        } else {
            val active = isPlaying && lifecycleResumed
            exoPlayer.playWhenReady = active
            if (!active) {
                exoPlayer.pause()
            }
        }
    }

    LaunchedEffect(exoPlayer, isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(exoPlayer, isPlaying, lifecycleResumed, hasPreparedCurrentItems, onProgressUpdate) {
        val callback = onProgressUpdate ?: return@LaunchedEffect
        while (isPlaying && lifecycleResumed && hasPreparedCurrentItems) {
            val dur = exoPlayer.duration
            val pos = exoPlayer.currentPosition
            if (dur > 0L) {
                callback((pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f))
            }
            kotlinx.coroutines.delay(100L)
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = hasPreparedCurrentItems &&
                    (playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE)
            }

            override fun onPlayerError(error: PlaybackException) {
                hasError = true
                isBuffering = false
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    Box(modifier = modifier) {
        if (!hasPreparedCurrentItems) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF100B22), Color(0xFF1E1438), Color(0xFF000000))
                        )
                    )
            )
        } else {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        player = exoPlayer
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                },
                onRelease = { view ->
                    view.player = null
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (isBuffering && !hasError && hasPreparedCurrentItems) {
            CircularProgressIndicator(
                color = Color.White.copy(alpha = 0.85f),
                strokeWidth = 2.5.dp,
                modifier = Modifier
                    .size(34.dp)
                    .align(Alignment.Center)
            )
        }

        if (hasError) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.VideocamOff,
                    contentDescription = "Video playback error",
                    tint = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(36.dp)
                )
                Text(
                    text = "Unable to stream video",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        if (!label.isNullOrBlank()) {
            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 72.dp)
            ) {
                Text(
                    text = label,
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReelMusicPickerSheet(
    selectedTrack: ReelMusicTrack,
    onSelectTrack: (ReelMusicTrack) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val previewPlayer = remember(context) { ReelAudioLoopPlayer(context) }
    var previewingId by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { previewPlayer.release() }
    }

    ModalBottomSheet(
        onDismissRequest = {
            previewPlayer.release()
            onDismiss()
        },
        containerColor = WeMediaSurfaceCard,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.MusicNote, contentDescription = null, tint = WePurpleLight)
                    Text(
                        text = "Pick Reel Sound",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                TextButton(onClick = {
                    previewPlayer.release()
                    onDismiss()
                }) {
                    Text("Close", color = WePurpleLight)
                }
            }

            LazyColumn(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ReelMusicCatalog.tracks, key = { it.id.ifBlank { "original" } }) { track ->
                    val isSelected = track.id == selectedTrack.id
                    val isPreviewing = previewingId == track.id && track.rawResId != null
                    Surface(
                        color = if (isSelected) WePink.copy(alpha = 0.28f) else WeMediaSurfaceAlt,
                        shape = RoundedCornerShape(14.dp),
                        border = if (isSelected) BorderStroke(1.5.dp, WePurpleLight) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("music_track_${track.id.ifBlank { "original" }}")
                            .clickable {
                                previewPlayer.release()
                                onSelectTrack(track)
                                onDismiss()
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(if (track.rawResId == null) WeSlate700 else WePink)
                                    .clickable(enabled = track.rawResId != null) {
                                        if (isPreviewing) {
                                            previewingId = null
                                            previewPlayer.sync(null, shouldPlay = false)
                                        } else {
                                            previewingId = track.id
                                            previewPlayer.sync(track.rawResId, shouldPlay = true)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = when {
                                        track.rawResId == null -> Icons.Filled.Mic
                                        isPreviewing -> Icons.Filled.Pause
                                        else -> Icons.Filled.PlayArrow
                                    },
                                    contentDescription = if (isPreviewing) "Pause preview" else "Preview ${track.title}",
                                    tint = Color.White
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${track.artist} • ${track.durationLabel}",
                                    color = Color.White.copy(alpha = 0.7f),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = WePurpleLight
                                )
                            } else {
                                Text(
                                    text = "Use",
                                    color = WePurpleLight,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuetStitchOptionSheet(
    sourceReel: VideoReel,
    onStartDuet: () -> Unit,
    onStartStitch: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = WeMediaSurfaceCard,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Create with @${sourceReel.authorName}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            Surface(
                color = WeMediaSurfaceAlt,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("choose_duet_mode")
                    .clickable {
                        onDismiss()
                        onStartDuet()
                    }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(WePink),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Splitscreen, contentDescription = "Duet", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Duet (Side-by-Side)",
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Original video on the left, your new video on the right.",
                            color = Color.White.copy(alpha = 0.72f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Color.White.copy(alpha = 0.6f))
                }
            }

            Surface(
                color = WeMediaSurfaceAlt,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("choose_stitch_mode")
                    .clickable {
                        onDismiss()
                        onStartStitch()
                    }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(WeRose),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.ContentCut, contentDescription = "Stitch", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Stitch (First 5s + Yours)",
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Plays the first 5 seconds of @${sourceReel.authorName}'s reel, then continues with yours.",
                            color = Color.White.copy(alpha = 0.72f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Color.White.copy(alpha = 0.6f))
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}
