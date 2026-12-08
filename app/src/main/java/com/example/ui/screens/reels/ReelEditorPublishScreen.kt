package com.example.ui.screens.reels

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.CloudinaryUploader
import com.example.data.VideoReel
import com.example.media.ReelAudioLoopPlayer
import com.example.media.ReelFilter
import com.example.media.ReelMusicCatalog
import com.example.media.ReelMusicTrack
import com.example.media.exportEditedReelVideo
import com.example.media.formatDurationLabel
import com.example.media.probeVideoDurationMs
import com.example.ui.theme.WeCyan
import com.example.ui.theme.WePurple
import com.example.ui.theme.WeRose
import kotlinx.coroutines.launch

@Composable
fun ReelEditorPublishScreen(
    videoUri: Uri,
    reelMode: String,
    sourceReel: VideoReel?,
    initialFilter: ReelFilter,
    initialMusic: ReelMusicTrack,
    cloudinaryCloudName: String,
    cloudinaryUploadPreset: String,
    dataSaver: Boolean = false,
    batterySaver: Boolean = false,
    onSaveCloudinaryConfig: (cloudName: String, uploadPreset: String) -> Unit,
    onBack: () -> Unit,
    onPublishReel: (
        title: String,
        caption: String,
        category: String,
        durationLabel: String,
        accentTheme: String,
        videoUrl: String,
        musicId: String,
        musicName: String,
        filterType: String,
        reelMode: String,
        sourceVideoId: String,
        sourceVideoUrl: String,
        sourceAuthorName: String,
        onDone: (Boolean) -> Unit
    ) -> Unit
) {
    BackHandler(enabled = true, onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedFilter by remember { mutableStateOf(initialFilter) }
    var selectedMusic by remember { mutableStateOf(initialMusic) }
    var caption by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Trending") }
    var isPreviewPlaying by remember { mutableStateOf(true) }
    var isPreviewMuted by remember { mutableStateOf(false) }
    var showMusicSheet by remember { mutableStateOf(false) }

    var totalDurationMs by remember { mutableLongStateOf(15_000L) }
    var trimStartMs by remember { mutableLongStateOf(0L) }
    var trimEndMs by remember { mutableLongStateOf(15_000L) }

    var isUploading by remember { mutableStateOf(false) }
    var uploadStatusText by remember { mutableStateOf("") }
    var uploadProgress by remember { mutableFloatStateOf(0f) }
    var uploadError by remember { mutableStateOf<String?>(null) }
    var showCloudinarySetupDialog by remember { mutableStateOf(false) }

    val audioLoopPlayer = remember(context) { ReelAudioLoopPlayer(context) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE ||
                event == androidx.lifecycle.Lifecycle.Event.ON_STOP
            ) {
                isPreviewPlaying = false
                audioLoopPlayer.sync(null, shouldPlay = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            audioLoopPlayer.release()
        }
    }

    LaunchedEffect(videoUri) {
        val probed = probeVideoDurationMs(context, videoUri).coerceAtLeast(1000L)
        totalDurationMs = probed
        trimStartMs = 0L
        trimEndMs = probed.coerceAtMost(60_000L)
    }

    LaunchedEffect(isPreviewPlaying, isPreviewMuted, selectedMusic, isUploading) {
        audioLoopPlayer.sync(
            rawResId = selectedMusic.rawResId,
            shouldPlay = isPreviewPlaying && !isUploading,
            muted = isPreviewMuted
        )
    }

    fun startUploadAndPublish(cloudName: String, preset: String) {
        if (isUploading) return
        uploadError = null
        isUploading = true
        isPreviewPlaying = false
        uploadProgress = 0.05f
        uploadStatusText = "Processing video..."

        scope.launch {
            val exportedResult = exportEditedReelVideo(
                context = context,
                sourceUri = videoUri,
                trimStartMs = trimStartMs,
                trimEndMs = trimEndMs,
                totalDurationMs = totalDurationMs,
                filter = selectedFilter,
                lowBitrateMode = dataSaver || batterySaver,
                lowestMode = dataSaver && batterySaver,
                onProgress = { p ->
                    uploadProgress = (p * 0.35f).coerceIn(0.05f, 0.35f)
                    uploadStatusText = "Compressing 720p & effects (${(p * 100).toInt()}%)..."
                }
            )

            // Fallback to sourceUri if device lacks hardware Media3 encoder for Transformer
            val uploadTargetUri = exportedResult.getOrNull() ?: videoUri

            uploadStatusText = "Uploading video to Cloudinary..."
            val cloudRes = CloudinaryUploader.uploadVideo(
                context = context,
                videoUri = uploadTargetUri,
                cloudName = cloudName,
                uploadPreset = preset,
                onProgress = { p ->
                    uploadProgress = 0.35f + p * 0.55f
                    uploadStatusText = "Uploading to Cloudinary (${(p * 100).toInt()}%)..."
                }
            )

            cloudRes.fold(
                onSuccess = { secureUrl ->
                    uploadProgress = 0.94f
                    uploadStatusText = "Saving Reel..."
                    val clippedMs = (trimEndMs - trimStartMs).coerceAtLeast(1000L)
                    val cleanCaption = caption.trim()
                    val generatedTitle = cleanCaption.take(60).ifBlank {
                        when (reelMode) {
                            "duet" -> "Duet with @${sourceReel?.authorName.orEmpty()}"
                            "stitch" -> "Stitch with @${sourceReel?.authorName.orEmpty()}"
                            else -> "WeApp Reel"
                        }
                    }
                    val musicName = if (selectedMusic.rawResId != null) {
                        "${selectedMusic.title} • ${selectedMusic.artist}"
                    } else {
                        "Original Sound"
                    }

                    onPublishReel(
                        generatedTitle,
                        cleanCaption,
                        category,
                        formatDurationLabel(clippedMs),
                        "purple_blue",
                        secureUrl,
                        selectedMusic.id,
                        musicName,
                        selectedFilter.code,
                        reelMode,
                        sourceReel?.id.orEmpty(),
                        sourceReel?.videoUrl.orEmpty(),
                        sourceReel?.authorName.orEmpty()
                    ) { success ->
                        isUploading = false
                        if (!success) {
                            uploadError = "Could not save reel to server. Try again."
                        }
                    }
                },
                onFailure = { err ->
                    isUploading = false
                    uploadError = err.localizedMessage ?: "Cloudinary upload failed"
                }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0912))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = { if (!isUploading) onBack() },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("editor_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                text = when (reelMode) {
                    "duet" -> "Edit Duet Reel"
                    "stitch" -> "Edit Stitch Reel"
                    else -> "Edit & Post Reel"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Surface(
                color = Color(0xFF1E1B2E),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .testTag("editor_music_button")
                    .clickable(enabled = !isUploading) { showMusicSheet = true }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Filled.MusicNote, contentDescription = "Sound", tint = WeCyan, modifier = Modifier.size(16.dp))
                    Text(
                        text = if (selectedMusic.rawResId == null) "Sound" else selectedMusic.title,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 96.dp)
                    )
                }
            }
        }

        // Video Preview Box
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.Black)
                .clickable(enabled = !isUploading) { isPreviewPlaying = !isPreviewPlaying }
        ) {
            ReelVideoPlayerBox(
                videoUrl = videoUri.toString(),
                sourceVideoUrl = sourceReel?.videoUrl.orEmpty(),
                sourceAuthorName = sourceReel?.authorName.orEmpty(),
                reelMode = reelMode,
                filter = selectedFilter,
                isPlaying = isPreviewPlaying,
                isMuted = isPreviewMuted,
                trimStartMs = trimStartMs,
                trimEndMs = trimEndMs,
                modifier = Modifier.fillMaxSize()
            )

            // Play/Pause indicator if paused
            if (!isPreviewPlaying && !isUploading) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .align(Alignment.Center)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(38.dp))
                }
            }

            IconButton(
                onClick = { isPreviewMuted = !isPreviewMuted },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f))
            ) {
                Icon(
                    imageVector = if (isPreviewMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                    contentDescription = if (isPreviewMuted) "Unmute" else "Mute",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Editor Controls Panel
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Trim / Cut Slider
            if (totalDurationMs > 1500L) {
                val maxFloat = totalDurationMs.toFloat().coerceAtLeast(2000f)
                val selectedSec = ((trimEndMs - trimStartMs) / 1000L).coerceAtLeast(1L)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Trim Video (${formatDurationLabel(trimStartMs)} - ${formatDurationLabel(trimEndMs)})",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${selectedSec}s clip",
                            color = WeCyan,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    RangeSlider(
                        value = trimStartMs.toFloat()..trimEndMs.toFloat(),
                        onValueChange = { range ->
                            val start = range.start.toLong().coerceAtLeast(0L)
                            var end = range.endInclusive.toLong().coerceAtMost(totalDurationMs)
                            if (end - start < 1000L) {
                                end = (start + 1000L).coerceAtMost(totalDurationMs)
                            }
                            trimStartMs = start
                            trimEndMs = end
                        },
                        valueRange = 0f..maxFloat,
                        enabled = !isUploading,
                        colors = SliderDefaults.colors(
                            thumbColor = WeCyan,
                            activeTrackColor = WePurple,
                            inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                        ),
                        modifier = Modifier.testTag("editor_trim_slider")
                    )
                }
            }

            // Filter Selector (Choose/change filter after picking from gallery or recording)
            Text(
                text = "Filters & Effects",
                color = Color.White.copy(alpha = 0.85f),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ReelFilter.entries) { filter ->
                    val active = filter == selectedFilter
                    Surface(
                        color = if (active) WePurple else Color(0xFF1A1828),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (active) WeCyan else Color.White.copy(alpha = 0.16f)),
                        modifier = Modifier
                            .testTag("editor_filter_${filter.code}")
                            .clickable(enabled = !isUploading) { selectedFilter = filter }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = filter.label,
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            )
                            Text(
                                text = filter.shortHint,
                                color = Color.White.copy(alpha = 0.65f),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            // Caption Input
            OutlinedTextField(
                value = caption,
                onValueChange = { caption = it.take(5000) },
                label = { Text("Write a caption & #hashtags...", color = Color.White.copy(alpha = 0.7f)) },
                maxLines = 3,
                enabled = !isUploading,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = WeCyan,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                    cursorColor = WeCyan
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_caption_input")
            )

            // Categories
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf("Trending", "Comedy", "Music", "Dance", "Gaming", "Vlog")) { cat ->
                    val selected = category == cat
                    FilterChip(
                        selected = selected,
                        onClick = { if (!isUploading) category = cat },
                        label = { Text(cat) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = WePurple,
                            selectedLabelColor = Color.White,
                            labelColor = Color.White.copy(alpha = 0.8f)
                        )
                    )
                }
            }

            if (uploadError != null) {
                Text(
                    text = uploadError.orEmpty(),
                    color = WeRose,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (isUploading) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = { uploadProgress },
                        color = WeCyan,
                        trackColor = Color.White.copy(alpha = 0.2f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                    Text(
                        text = uploadStatusText,
                        color = WeCyan,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            Button(
                onClick = {
                    if (cloudinaryCloudName.isBlank() || cloudinaryUploadPreset.isBlank()) {
                        showCloudinarySetupDialog = true
                    } else {
                        startUploadAndPublish(cloudinaryCloudName, cloudinaryUploadPreset)
                    }
                },
                enabled = !isUploading,
                colors = ButtonDefaults.buttonColors(containerColor = WeRose),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("editor_post_reel_button")
            ) {
                if (isUploading) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Uploading Reel...", color = Color.White, fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Filled.CloudUpload, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text("Post Reel", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showMusicSheet) {
        ReelMusicPickerSheet(
            selectedTrack = selectedMusic,
            onSelectTrack = { selectedMusic = it },
            onDismiss = { showMusicSheet = false }
        )
    }

    if (showCloudinarySetupDialog) {
        var cloudInput by remember { mutableStateOf(cloudinaryCloudName) }
        var presetInput by remember { mutableStateOf(cloudinaryUploadPreset.ifBlank { "weapp_upload" }) }
        AlertDialog(
            onDismissRequest = { showCloudinarySetupDialog = false },
            title = { Text("Cloudinary Video Upload Setup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter your Cloudinary Cloud Name and Unsigned Upload Preset to upload Reels videos.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = cloudInput,
                        onValueChange = { cloudInput = it },
                        label = { Text("Cloudinary Cloud Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cloudinary_cloud_input")
                    )
                    OutlinedTextField(
                        value = presetInput,
                        onValueChange = { presetInput = it },
                        label = { Text("Unsigned Upload Preset") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cloudinary_preset_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val c = cloudInput.trim()
                        val p = presetInput.trim()
                        if (c.isNotEmpty() && p.isNotEmpty()) {
                            onSaveCloudinaryConfig(c, p)
                            showCloudinarySetupDialog = false
                            startUploadAndPublish(c, p)
                        }
                    },
                    enabled = cloudInput.isNotBlank() && presetInput.isNotBlank()
                ) {
                    Text("Save & Upload")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCloudinarySetupDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
