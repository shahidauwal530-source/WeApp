package com.example.ui.screens.reels

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Paint
import android.net.Uri
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.SoundTrack
import com.example.data.VideoReel
import com.example.media.ReelAudioLoopPlayer
import com.example.media.ReelFilter
import com.example.media.ReelFilterOverlayCanvas
import com.example.media.ReelMusicCatalog
import com.example.media.ReelMusicTrack
import com.example.ui.theme.WePurple
import com.example.ui.theme.WePurpleLight
import com.example.ui.theme.WeRose
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

@Composable
fun ReelCameraStudioScreen(
    reelMode: String, // "normal", "duet", "stitch"
    sourceReel: VideoReel?,
    initialFilter: ReelFilter = ReelFilter.NORMAL,
    initialMusic: ReelMusicTrack = ReelMusicCatalog.ORIGINAL,
    onFetchTrendingSounds: suspend () -> Result<List<SoundTrack>> = { Result.success(emptyList()) },
    onSearchSounds: suspend (String) -> Result<List<SoundTrack>> = { Result.success(emptyList()) },
    onFetchForYouSounds: suspend () -> Result<List<SoundTrack>> = { Result.success(emptyList()) },
    onFetchSavedSounds: suspend () -> Result<List<SoundTrack>> = { Result.success(emptyList()) },
    onUseSound: suspend (SoundTrack) -> Result<SoundTrack?> = { Result.success(it) },
    onToggleSaveSound: suspend (SoundTrack) -> Result<SoundTrack?> = { Result.success(it) },
    onUploadCustomSound: suspend (title: String, artist: String, genre: String, streamUrl: String) -> Result<SoundTrack?> = { _, _, _, _ -> Result.success(null) },
    onClose: () -> Unit,
    onVideoReady: (videoUri: Uri, filter: ReelFilter, music: ReelMusicTrack, fromGallery: Boolean) -> Unit
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCameraPermission = results[Manifest.permission.CAMERA] ?: hasCameraPermission
        hasAudioPermission = results[Manifest.permission.RECORD_AUDIO] ?: hasAudioPermission
    }

    LaunchedEffect(Unit) {
        val needed = buildList {
            if (!hasCameraPermission) add(Manifest.permission.CAMERA)
            if (!hasAudioPermission) add(Manifest.permission.RECORD_AUDIO)
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    var useFrontCamera by remember { mutableStateOf(false) }
    var flashOn by remember { mutableStateOf(false) }
    var timerSeconds by remember { mutableIntStateOf(0) } // 0, 3, 10
    var maxDurationSeconds by remember { mutableIntStateOf(15) } // 15, 30, 60
    var countdownRemaining by remember { mutableIntStateOf(0) }
    var isRecording by remember { mutableStateOf(false) }
    var recordedMillis by remember { mutableLongStateOf(0L) }
    var showFilterTray by remember { mutableStateOf(true) }
    var showMusicPicker by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf(initialFilter) }
    var selectedMusic by remember { mutableStateOf(initialMusic) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    var activeCamera by remember { mutableStateOf<Camera?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }

    var isLifecycleActive by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    val studioAudioPlayer = remember(context) { ReelAudioLoopPlayer(context) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isLifecycleActive = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isLifecycleActive = false
                    countdownRemaining = 0
                    flashOn = false
                    if (isRecording) {
                        runCatching { activeRecording?.stop() }
                    }
                    runCatching { activeCamera?.cameraControl?.enableTorch(false) }
                    studioAudioPlayer.syncTrack(null, null, shouldPlay = false)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { activeRecording?.stop() }
            runCatching { activeCamera?.cameraControl?.enableTorch(false) }
            studioAudioPlayer.release()
        }
    }

    LaunchedEffect(isRecording, selectedMusic) {
        studioAudioPlayer.syncTrack(
            rawResId = selectedMusic.rawResId,
            streamUrl = selectedMusic.streamUrl,
            shouldPlay = isRecording,
            muted = false
        )
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            onVideoReady(uri, selectedFilter, selectedMusic, true)
        }
    }

    @SuppressLint("MissingPermission")
    fun beginActualRecording() {
        val capture = videoCapture ?: return
        val outFile = File(context.cacheDir, "weapp_cam_${System.currentTimeMillis()}.mp4")
        val outputOptions = FileOutputOptions.Builder(outFile).build()
        var pending = capture.output.prepareRecording(context, outputOptions)
        if (hasAudioPermission) {
            pending = pending.withAudioEnabled()
        }
        recordedMillis = 0L
        isRecording = true
        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Status -> {
                    recordedMillis = event.recordingStats.recordedDurationNanos / 1_000_000L
                }
                is VideoRecordEvent.Finalize -> {
                    isRecording = false
                    activeRecording = null
                    if (!event.hasError()) {
                        onVideoReady(Uri.fromFile(outFile), selectedFilter, selectedMusic, false)
                    } else {
                        outFile.delete()
                        cameraError = "Recording failed (${event.error}). Try again or pick from Gallery."
                    }
                }
            }
        }
    }

    LaunchedEffect(countdownRemaining) {
        if (countdownRemaining > 0) {
            delay(1000L)
            if (countdownRemaining == 1) {
                countdownRemaining = 0
                beginActualRecording()
            } else {
                countdownRemaining -= 1
            }
        }
    }

    LaunchedEffect(isRecording, maxDurationSeconds) {
        if (isRecording) {
            val maxMs = maxDurationSeconds * 1000L
            while (isRecording && recordedMillis < maxMs) {
                delay(100L)
                recordedMillis += 100L
            }
            if (isRecording && recordedMillis >= maxMs) {
                runCatching { activeRecording?.stop() }
            }
        }
    }

    LaunchedEffect(flashOn, useFrontCamera, activeCamera) {
        val cam = activeCamera ?: return@LaunchedEffect
        val canFlash = !useFrontCamera && cam.cameraInfo.hasFlashUnit()
        runCatching { cam.cameraControl.enableTorch(flashOn && canFlash) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (!hasCameraPermission) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Filled.Videocam,
                    contentDescription = null,
                    tint = WePurpleLight,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Camera & Mic Permission Needed",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Allow Camera and Microphone to record TikTok-style Reels, or pick an existing video from your Gallery.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.78f),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        permissionLauncher.launch(
                            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WePurple),
                    modifier = Modifier.testTag("grant_camera_permission_btn")
                ) {
                    Text("Allow Camera & Mic")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        galleryLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                        )
                    },
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
                    modifier = Modifier.testTag("pick_gallery_permission_fallback_btn")
                ) {
                    Text("Pick from Gallery", color = Color.White)
                }
            }
        } else {
            // Camera Preview (Full Screen, or Right Half in Duet Side-by-Side)
            val cameraAreaModifier = Modifier.fillMaxSize()
            if (reelMode == "duet" && sourceReel?.videoUrl?.isNotBlank() == true) {
                Row(modifier = cameraAreaModifier) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        ReelVideoPlayerBox(
                            videoUrl = sourceReel.videoUrl,
                            sourceAuthorName = sourceReel.authorName,
                            isPlaying = isRecording,
                            isMuted = false,
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "Original • @${sourceReel.authorName}",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        CameraPreviewSurface(
                            useFrontCamera = useFrontCamera,
                            filter = selectedFilter,
                            lifecycleOwner = lifecycleOwner,
                            isLifecycleActive = isLifecycleActive,
                            onCameraBound = { cam, vc ->
                                activeCamera = cam
                                videoCapture = vc
                                cameraError = null
                            },
                            onError = { cameraError = it }
                        )
                        ReelFilterOverlayCanvas(
                            filter = selectedFilter,
                            animateFx = isLifecycleActive,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            } else {
                Box(modifier = cameraAreaModifier) {
                    CameraPreviewSurface(
                        useFrontCamera = useFrontCamera,
                        filter = selectedFilter,
                        lifecycleOwner = lifecycleOwner,
                        isLifecycleActive = isLifecycleActive,
                        onCameraBound = { cam, vc ->
                            activeCamera = cam
                            videoCapture = vc
                            cameraError = null
                        },
                        onError = { cameraError = it }
                    )
                    ReelFilterOverlayCanvas(
                        filter = selectedFilter,
                        animateFx = isLifecycleActive,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (reelMode == "stitch" && sourceReel?.videoUrl?.isNotBlank() == true) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .statusBarsPadding()
                                .padding(top = 64.dp, start = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color.Black.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, WeRose)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(96.dp)
                                        .height(140.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                ) {
                                    ReelVideoPlayerBox(
                                        videoUrl = sourceReel.videoUrl,
                                        isPlaying = !isRecording,
                                        isMuted = true,
                                        trimStartMs = 0L,
                                        trimEndMs = 5_000L,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Surface(
                                        color = WeRose,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(6.dp)
                                    ) {
                                        Text(
                                            text = "5s Stitch",
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Top Bar: Close + Sound Picker
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = {
                    if (isRecording) runCatching { activeRecording?.stop() }
                    onClose()
                },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .testTag("camera_close_button")
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Close Camera", tint = Color.White)
            }

            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(horizontal = 12.dp)
                    .testTag("camera_pick_sound_button")
                    .clickable(enabled = !isRecording) { showMusicPicker = true }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.MusicNote,
                        contentDescription = "Add Sound",
                        tint = WePurpleLight,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (selectedMusic.id.isBlank()) "Add Sound" else selectedMusic.title,
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.size(48.dp))
        }

        // Recording progress bar across top
        if (isRecording) {
            val progress = (recordedMillis.toFloat() / (maxDurationSeconds * 1000f)).coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { progress },
                color = WeRose,
                trackColor = Color.White.copy(alpha = 0.25f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
            )
        }

        // Right-side Camera Tools: Flip, Flash, Timer, Filters
        if (hasCameraPermission) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 66.dp, end = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                CameraToolButton(
                    icon = Icons.Filled.Cameraswitch,
                    label = "Flip",
                    enabled = !isRecording,
                    testTag = "camera_flip_button",
                    onClick = { useFrontCamera = !useFrontCamera }
                )
                CameraToolButton(
                    icon = if (flashOn && !useFrontCamera) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                    label = "Flash",
                    active = flashOn && !useFrontCamera,
                    enabled = !useFrontCamera,
                    testTag = "camera_flash_button",
                    onClick = { flashOn = !flashOn }
                )
                CameraToolButton(
                    icon = Icons.Filled.Timer,
                    label = if (timerSeconds == 0) "Timer" else "${timerSeconds}s",
                    active = timerSeconds > 0,
                    enabled = !isRecording,
                    testTag = "camera_timer_button",
                    onClick = {
                        timerSeconds = when (timerSeconds) {
                            0 -> 3
                            3 -> 10
                            else -> 0
                        }
                    }
                )
                CameraToolButton(
                    icon = Icons.Filled.AutoAwesome,
                    label = "Effects",
                    active = showFilterTray || selectedFilter != ReelFilter.NORMAL,
                    enabled = true,
                    testTag = "camera_filters_toggle_button",
                    onClick = { showFilterTray = !showFilterTray }
                )
            }
        }

        // Countdown overlay (3s / 10s Timer)
        if (countdownRemaining > 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
                    .clickable { countdownRemaining = 0 },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = countdownRemaining.toString(),
                    fontSize = 96.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White
                )
            }
        }

        if (cameraError != null) {
            Surface(
                color = WeRose.copy(alpha = 0.9f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
            ) {
                Text(
                    text = cameraError.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        // Bottom Studio Controls: Filters Tray, Duration Selector (15s/30s/60s), Record + Gallery
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (showFilterTray) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(ReelFilter.entries) { filter ->
                        val active = filter == selectedFilter
                        Surface(
                            color = if (active) WePurple else Color.Black.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, if (active) WePurpleLight else Color.White.copy(alpha = 0.25f)),
                            modifier = Modifier
                                .testTag("camera_filter_${filter.code}")
                                .clickable { selectedFilter = filter }
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = filter.label,
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            // Duration Selector: 15s / 30s / 60s
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(15, 30, 60).forEach { secs ->
                    val selected = maxDurationSeconds == secs
                    Surface(
                        color = if (selected) Color.White else Color.Black.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .testTag("camera_duration_${secs}s")
                            .clickable(enabled = !isRecording) { maxDurationSeconds = secs }
                    ) {
                        Text(
                            text = "${secs}s",
                            color = if (selected) Color.Black else Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Main Record Row: Sound / Record / Gallery
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Effects/Mode label or Timer elapsed
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(68.dp)
                ) {
                    if (isRecording) {
                        val secs = (recordedMillis / 1000L).toInt()
                        Text(
                            text = String.format(Locale.US, "%02d:%02d", secs / 60, secs % 60),
                            color = WeRose,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall
                        )
                    } else {
                        Text(
                            text = reelMode.uppercase(Locale.US),
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Record Button with Circular Progress Arc
                Box(
                    modifier = Modifier
                        .size(86.dp)
                        .testTag("camera_record_button")
                        .clickable(enabled = hasCameraPermission) {
                            if (isRecording) {
                                runCatching { activeRecording?.stop() }
                            } else if (countdownRemaining > 0) {
                                countdownRemaining = 0
                            } else if (timerSeconds > 0) {
                                countdownRemaining = timerSeconds
                            } else {
                                beginActualRecording()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val progress = (recordedMillis.toFloat() / (maxDurationSeconds * 1000f)).coerceIn(0f, 1f)
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(
                            color = Color.White.copy(alpha = 0.35f),
                            style = Stroke(width = 6.dp.toPx())
                        )
                        if (isRecording) {
                            drawArc(
                                color = WeRose,
                                startAngle = -90f,
                                sweepAngle = progress * 360f,
                                useCenter = false,
                                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(if (isRecording) 34.dp else 64.dp)
                            .clip(if (isRecording) RoundedCornerShape(8.dp) else CircleShape)
                            .background(WeRose)
                    )
                }

                // Gallery Video Picker
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(68.dp)
                        .testTag("camera_gallery_button")
                        .clickable(enabled = !isRecording) {
                            galleryLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.16f))
                            .border(1.5.dp, Color.White, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PhotoLibrary,
                            contentDescription = "Pick video from gallery",
                            tint = Color.White
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Gallery",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }

    if (showMusicPicker) {
        SoundPickerScreen(
            selectedTrack = selectedMusic,
            onFetchTrendingSounds = onFetchTrendingSounds,
            onSearchSounds = onSearchSounds,
            onFetchForYouSounds = onFetchForYouSounds,
            onFetchSavedSounds = onFetchSavedSounds,
            onUseSound = onUseSound,
            onToggleSaveSound = onToggleSaveSound,
            onUploadCustomSound = onUploadCustomSound,
            onSelectTrack = { selectedMusic = it },
            onDismiss = { showMusicPicker = false }
        )
    }
}

@Composable
private fun CameraPreviewSurface(
    useFrontCamera: Boolean,
    filter: ReelFilter,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    isLifecycleActive: Boolean,
    onCameraBound: (Camera, VideoCapture<Recorder>) -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    LaunchedEffect(filter, previewView, isLifecycleActive) {
        val colorFilter = if (isLifecycleActive) filter.toColorMatrixColorFilter() else null
        if (colorFilter == null) {
            previewView.setLayerType(View.LAYER_TYPE_NONE, null)
        } else {
            val paint = Paint().apply { this.colorFilter = colorFilter }
            previewView.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
        }
    }

    DisposableEffect(useFrontCamera, lifecycleOwner, isLifecycleActive) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        var providerRef: ProcessCameraProvider? = null
        if (!isLifecycleActive) {
            cameraProviderFuture.addListener({
                runCatching { cameraProviderFuture.get().unbindAll() }
            }, executor)
            return@DisposableEffect onDispose {
                runCatching { providerRef?.unbindAll() }
            }
        }
        cameraProviderFuture.addListener({
            runCatching {
                val provider = cameraProviderFuture.get()
                providerRef = provider
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val qualitySelector = QualitySelector.fromOrderedList(
                    listOf(Quality.HD, Quality.SD, Quality.FHD),
                    FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                )
                val recorder = Recorder.Builder()
                    .setQualitySelector(qualitySelector)
                    .build()
                val capture = VideoCapture.withOutput(recorder)
                val selector = if (useFrontCamera) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                provider.unbindAll()
                val camera = provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                onCameraBound(camera, capture)
            }.onFailure { err ->
                onError(err.localizedMessage ?: "Camera unavailable")
            }
        }, executor)

        onDispose {
            runCatching { providerRef?.unbindAll() }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun CameraToolButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean = false,
    enabled: Boolean = true,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .testTag(testTag)
            .minimumInteractiveComponentSize()
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (active) WePurple else Color.Black.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (enabled) Color.White else Color.White.copy(alpha = 0.38f),
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall
        )
    }
}
