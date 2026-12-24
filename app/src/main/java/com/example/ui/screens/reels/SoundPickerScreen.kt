package com.example.ui.screens.reels

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.data.CloudinaryUploader
import com.example.data.SoundTrack
import com.example.data.rememberWeAppImageRequest
import com.example.media.ReelAudioLoopPlayer
import com.example.media.ReelMusicCatalog
import com.example.media.ReelMusicTrack
import com.example.ui.components.WeAppFullScreenOverlay
import com.example.ui.theme.WeCyan
import com.example.ui.theme.WePurple
import com.example.ui.theme.WeRose
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SoundPickerScreen(
    selectedTrack: ReelMusicTrack,
    onFetchTrendingSounds: suspend () -> Result<List<SoundTrack>>,
    onSearchSounds: suspend (String) -> Result<List<SoundTrack>>,
    onFetchForYouSounds: suspend () -> Result<List<SoundTrack>>,
    onFetchSavedSounds: suspend () -> Result<List<SoundTrack>>,
    onUseSound: suspend (SoundTrack) -> Result<SoundTrack?>,
    onToggleSaveSound: suspend (SoundTrack) -> Result<SoundTrack?>,
    onUploadCustomSound: suspend (title: String, artist: String, genre: String, streamUrl: String) -> Result<SoundTrack?>,
    onSelectTrack: (ReelMusicTrack) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler {
        onDismiss()
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeTab by remember { mutableStateOf("trending") } // for_you | trending | saved
    var searchQuery by remember { mutableStateOf("") }
    var sounds by remember { mutableStateOf<List<SoundTrack>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var previewingId by remember { mutableStateOf<String?>(null) }
    var isPreviewBuffering by remember { mutableStateOf(false) }
    var isPreviewPlaying by remember { mutableStateOf(false) }
    var previewRemainingSec by remember { mutableIntStateOf(30) }

    val previewPlayer = remember(context) {
        ReelAudioLoopPlayer(
            context = context,
            onStateChanged = { buffering, playing ->
                isPreviewBuffering = buffering
                isPreviewPlaying = playing
            },
            onError = { msg ->
                isPreviewBuffering = false
                isPreviewPlaying = false
                previewingId = null
                errorMsg = msg
            }
        )
    }

    var pendingAudioUri by remember { mutableStateOf<Uri?>(null) }
    var showUploadDialog by remember { mutableStateOf(false) }
    var isUploadingAudio by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { previewPlayer.release() }
    }

    // Enforce 30s preview auto-stop (only count down once actually playing)
    LaunchedEffect(previewingId, isPreviewPlaying) {
        if (previewingId != null && isPreviewPlaying) {
            previewRemainingSec = 30
            while (previewingId != null && isPreviewPlaying && previewRemainingSec > 0) {
                delay(1000L)
                previewRemainingSec -= 1
            }
            if (previewingId != null && previewRemainingSec <= 0) {
                previewingId = null
                isPreviewBuffering = false
                isPreviewPlaying = false
                previewPlayer.syncTrack(null, null, shouldPlay = false)
            }
        }
    }

    LaunchedEffect(activeTab, searchQuery) {
        val cleanQ = searchQuery.trim()
        if (cleanQ.isNotEmpty()) {
            delay(320L)
            isLoading = true
            errorMsg = null
            onSearchSounds(cleanQ).fold(
                onSuccess = { sounds = it },
                onFailure = { errorMsg = it.localizedMessage ?: "Search failed" }
            )
            isLoading = false
        } else {
            isLoading = true
            errorMsg = null
            val res = when (activeTab) {
                "for_you" -> onFetchForYouSounds()
                "saved" -> onFetchSavedSounds()
                else -> onFetchTrendingSounds()
            }
            res.fold(
                onSuccess = { sounds = it },
                onFailure = { errorMsg = it.localizedMessage ?: "Unable to load sounds" }
            )
            isLoading = false
        }
    }

    val mp3PickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingAudioUri = uri
            showUploadDialog = true
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF0E0C1A)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            previewPlayer.release()
                            onDismiss()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("sound_picker_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                    Text(
                        text = "Add Sound",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                Button(
                    onClick = {
                        mp3PickerLauncher.launch(arrayOf("audio/*"))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WePurple),
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 42.dp)
                        .testTag("upload_my_sound_button")
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text("Upload My Sound", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }

            // Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it.take(80) },
                placeholder = { Text("Search songs, artists, Audius tracks...", color = Color.White.copy(alpha = 0.55f)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search", tint = WePurple) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = Color.White.copy(alpha = 0.7f))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(999.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = WePurple,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                    focusedContainerColor = Color(0xFF1A172B),
                    unfocusedContainerColor = Color(0xFF1A172B),
                    cursorColor = WePurple
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("sound_search_input")
            )

            // Tabs: [For You] [Trending] [Saved]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SoundCategoryTab(
                    label = "For You",
                    selected = activeTab == "for_you" && searchQuery.isBlank(),
                    testTag = "sound_tab_foryou",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        searchQuery = ""
                        activeTab = "for_you"
                    }
                )
                SoundCategoryTab(
                    label = "Trending",
                    selected = activeTab == "trending" && searchQuery.isBlank(),
                    testTag = "sound_tab_trending",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        searchQuery = ""
                        activeTab = "trending"
                    }
                )
                SoundCategoryTab(
                    label = "Saved",
                    selected = activeTab == "saved" && searchQuery.isBlank(),
                    testTag = "sound_tab_saved",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        searchQuery = ""
                        activeTab = "saved"
                    }
                )
            }

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = WePurple)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (errorMsg != null) {
                        item {
                            Text(
                                text = errorMsg.orEmpty(),
                                color = WeRose,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    if (sounds.isEmpty() && searchQuery.isBlank()) {
                        item {
                            Text(
                                text = if (activeTab == "saved") {
                                    "No saved sounds yet. Bookmark any track to save it here."
                                } else {
                                    "WeApp Studio Beats (Offline Ready)"
                                },
                                color = Color.White.copy(alpha = 0.7f),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    items(sounds, key = { it.soundId.ifBlank { it.id } }) { track ->
                        val trackKey = track.soundId.ifBlank { track.id }
                        val isPreviewing = previewingId == trackKey
                        val isSelected = selectedTrack.id == trackKey
                        Surface(
                            color = if (isSelected) WePurple.copy(alpha = 0.25f) else Color(0xFF19162B),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, if (isSelected) WePurple else Color.White.copy(alpha = 0.12f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("audius_sound_row_$trackKey")
                                .clickable {
                                    previewPlayer.release()
                                    scope.launch {
                                        onUseSound(track)
                                    }
                                    val sec = track.durationSec.coerceIn(10, 180)
                                    val label = "%d:%02d".format(sec / 60, sec % 60)
                                    onSelectTrack(
                                        ReelMusicTrack(
                                            id = trackKey,
                                            title = track.title,
                                            artist = track.artist,
                                            durationLabel = label,
                                            rawResId = null,
                                            streamUrl = track.streamUrl
                                        )
                                    )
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
                                // Artwork + 30s Preview Play Button
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(WePurple.copy(alpha = 0.4f))
                                        .clickable {
                                            if (isPreviewing) {
                                                previewingId = null
                                                isPreviewBuffering = false
                                                isPreviewPlaying = false
                                                previewPlayer.syncTrack(null, null, shouldPlay = false)
                                            } else if (track.streamUrl.isNotBlank()) {
                                                errorMsg = null
                                                previewingId = trackKey
                                                isPreviewBuffering = true
                                                isPreviewPlaying = false
                                                previewPlayer.syncTrack(
                                                    rawResId = null,
                                                    streamUrl = track.streamUrl,
                                                    shouldPlay = true
                                                )
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (track.artworkUrl.isNotBlank()) {
                                        val artReq = rememberWeAppImageRequest(track.artworkUrl)
                                        AsyncImage(
                                            model = artReq,
                                            contentDescription = track.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.35f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isPreviewing && isPreviewBuffering) {
                                            CircularProgressIndicator(
                                                color = Color.White,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = if (isPreviewing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                                contentDescription = if (isPreviewing) "Pause 30s preview" else "Preview ${track.title}",
                                                tint = Color.White,
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${track.artist} • ${track.viewsCount + track.usesCount} plays",
                                        color = Color.White.copy(alpha = 0.72f),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isPreviewing) {
                                        Text(
                                            text = if (isPreviewBuffering) {
                                                "Buffering audio..."
                                            } else {
                                                "Previewing 30s (${previewRemainingSec}s left)"
                                            },
                                            color = WeCyan,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            onToggleSaveSound(track).onSuccess { updated ->
                                                if (updated != null) {
                                                    sounds = sounds.map { item ->
                                                        if (item.soundId == updated.soundId || item.id == updated.id) updated else item
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = if (track.isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                        contentDescription = if (track.isSaved) "Unsave sound" else "Save sound",
                                        tint = if (track.isSaved) WePurple else Color.White.copy(alpha = 0.75f)
                                    )
                                }
                            }
                        }
                    }

                    // Built-in WeApp Studio Beats fallback + Original Sound
                    if (searchQuery.isBlank() && activeTab != "saved") {
                        item {
                            Text(
                                text = "WeApp Studio Beats & Original",
                                color = Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        items(ReelMusicCatalog.tracks, key = { "local_${it.id.ifBlank { "original" }}" }) { beat ->
                            val isSelected = beat.id == selectedTrack.id
                            val isPreviewing = previewingId == "local_${beat.id}"
                            Surface(
                                color = if (isSelected) WePurple.copy(alpha = 0.28f) else Color(0xFF19162B),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, if (isSelected) WePurple else Color.White.copy(alpha = 0.12f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        previewPlayer.release()
                                        onSelectTrack(beat)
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
                                            .background(if (beat.rawResId == null) Color(0xFF334155) else WePurple)
                                            .clickable(enabled = beat.rawResId != null) {
                                                if (isPreviewing) {
                                                    previewingId = null
                                                    previewPlayer.syncTrack(null, null, shouldPlay = false)
                                                } else {
                                                    previewingId = "local_${beat.id}"
                                                    previewPlayer.syncTrack(beat.rawResId, null, shouldPlay = true)
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = when {
                                                beat.rawResId == null -> Icons.Filled.Mic
                                                isPreviewing -> Icons.Filled.Pause
                                                else -> Icons.Filled.PlayArrow
                                            },
                                            contentDescription = beat.title,
                                            tint = Color.White
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(beat.title, color = Color.White, fontWeight = FontWeight.SemiBold)
                                        Text("${beat.artist} • ${beat.durationLabel}", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                                    }
                                    Text(
                                        text = if (isSelected) "Selected" else "Use",
                                        color = WePurple,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showUploadDialog && pendingAudioUri != null) {
        var titleInput by remember { mutableStateOf("") }
        var artistInput by remember { mutableStateOf("") }
        var uploadError by remember { mutableStateOf<String?>(null) }

        WeAppFullScreenOverlay(
            title = "Upload My Sound",
            subtitle = "MP3 / M4A audio",
            onDismiss = { if (!isUploadingAudio) showUploadDialog = false },
            backTestTag = "upload_sound_back_button",
            bottomBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { if (!isUploadingAudio) showUploadDialog = false },
                        enabled = !isUploadingAudio,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("Cancel") }
                    Button(
                        onClick = {
                            val uri = pendingAudioUri ?: return@Button
                            val cleanTitle = titleInput.trim()
                            if (cleanTitle.isEmpty()) {
                                uploadError = "Please enter a title for your sound."
                                return@Button
                            }
                            isUploadingAudio = true
                            uploadError = null
                            scope.launch {
                                val uploadRes = CloudinaryUploader.uploadAudioWithBackendFallback(
                                    context = context,
                                    audioUri = uri,
                                    fileNameHint = "${cleanTitle.replace(" ", "_")}.mp3",
                                    cloudName = BuildConfig.CLOUDINARY_CLOUD_NAME,
                                    uploadPreset = BuildConfig.CLOUDINARY_UPLOAD_PRESET
                                )
                                uploadRes.fold(
                                    onSuccess = { url ->
                                        onUploadCustomSound(
                                            cleanTitle,
                                            artistInput.trim().ifBlank { "WeApp Creator" },
                                            "Custom",
                                            url
                                        ).fold(
                                            onSuccess = { created ->
                                                isUploadingAudio = false
                                                showUploadDialog = false
                                                if (created != null) {
                                                    val key = created.soundId.ifBlank { created.id }
                                                    onSelectTrack(
                                                        ReelMusicTrack(
                                                            id = key,
                                                            title = created.title,
                                                            artist = created.artist,
                                                            durationLabel = "0:30",
                                                            rawResId = null,
                                                            streamUrl = created.streamUrl
                                                        )
                                                    )
                                                    onDismiss()
                                                }
                                            },
                                            onFailure = { err ->
                                                isUploadingAudio = false
                                                uploadError = err.localizedMessage ?: "Failed to save sound"
                                            }
                                        )
                                    },
                                    onFailure = { err ->
                                        isUploadingAudio = false
                                        uploadError = err.localizedMessage ?: "Audio upload failed"
                                    }
                                )
                            }
                        },
                        enabled = !isUploadingAudio && titleInput.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = WePurple),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text("Upload & Use", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it.take(80) },
                    label = { Text("Sound Title") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("custom_sound_title_input")
                )
                OutlinedTextField(
                    value = artistInput,
                    onValueChange = { artistInput = it.take(60) },
                    label = { Text("Artist Name (optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                if (isUploadingAudio) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = WePurple)
                }
                if (uploadError != null) {
                    Text(uploadError.orEmpty(), color = WeRose, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun SoundCategoryTab(
    label: String,
    selected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) WePurple else Color(0xFF1A172B),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, if (selected) WePurple else Color.White.copy(alpha = 0.16f)),
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
