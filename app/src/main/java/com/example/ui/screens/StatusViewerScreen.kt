package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.data.CloudinaryUploader
import com.example.data.GlobalFormatters
import com.example.data.StatusItem
import com.example.data.rememberWeAppImageRequest
import com.example.ui.components.UserAvatar
import com.example.ui.components.UserName
import com.example.ui.components.WeAppAvatar
import com.example.ui.components.WeAppButton
import com.example.ui.components.WeAppTextButton
import com.example.ui.screens.reels.ReelVideoPlayerBox
import com.example.ui.theme.WeBlue
import com.example.ui.theme.WeEmerald
import com.example.ui.theme.WePink
import com.example.ui.theme.WePurple
import com.example.ui.theme.WeRose
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private fun parseSafeHexColor(hex: String?, fallback: Color = WePurple): Color {
    val clean = hex?.trim().orEmpty()
    if (!clean.matches(Regex("^#[0-9A-Fa-f]{6}$"))) return fallback
    return runCatching { Color(android.graphics.Color.parseColor(clean)) }.getOrDefault(fallback)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsAppStatusViewerOverlay(
    statuses: List<StatusItem>,
    initialIndex: Int,
    currentUserId: String,
    onDismiss: () -> Unit,
    onMarkViewed: (String) -> Unit,
    onDeleteStatus: (String) -> Unit,
    onSendReply: (authorId: String, authorName: String, replyText: String) -> Unit,
    onOpenUserProfile: (String) -> Unit = {}
) {
    if (statuses.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    var currentIndex by remember(statuses.size, initialIndex) {
        mutableIntStateOf(initialIndex.coerceIn(0, statuses.lastIndex))
    }
    var isPaused by remember { mutableStateOf(false) }
    var progress by remember(currentIndex) { mutableFloatStateOf(0f) }
    var replyDraft by remember { mutableStateOf("") }
    var showViewersSheet by remember { mutableStateOf(false) }

    val currentStatus = statuses.getOrElse(currentIndex) { statuses.last() }
    val isMine = currentStatus.authorId == currentUserId

    LaunchedEffect(currentStatus.id) {
        progress = 0f
        if (!isMine) {
            onMarkViewed(currentStatus.id)
        }
    }

    LaunchedEffect(currentStatus.id, isPaused, showViewersSheet, replyDraft.isNotBlank()) {
        val durationMs = if (currentStatus.mediaType == "video") 12_000L else 5_000L
        val tickMs = 50L
        while (progress < 1f) {
            delay(tickMs)
            val holdPaused = isPaused || showViewersSheet || replyDraft.isNotBlank()
            if (!holdPaused) {
                progress = (progress + (tickMs.toFloat() / durationMs.toFloat())).coerceAtMost(1f)
            }
        }
        if (currentIndex < statuses.lastIndex) {
            currentIndex += 1
        } else {
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(onBack = onDismiss)

        var dragAccumulated by remember { mutableFloatStateOf(0f) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(currentIndex, statuses.size) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            dragAccumulated = 0f
                            isPaused = true
                        },
                        onDragCancel = { isPaused = false },
                        onDragEnd = {
                            isPaused = false
                            if (dragAccumulated < -90f) {
                                if (currentIndex < statuses.lastIndex) currentIndex += 1 else onDismiss()
                            } else if (dragAccumulated > 90f) {
                                if (currentIndex > 0) currentIndex -= 1
                            }
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            dragAccumulated += dragAmount
                        }
                    )
                }
                .pointerInput(currentIndex, statuses.size) {
                    detectTapGestures(
                        onPress = {
                            isPaused = true
                            tryAwaitRelease()
                            isPaused = false
                        },
                        onTap = { offset ->
                            if (offset.x < size.width * 0.30f) {
                                if (currentIndex > 0) currentIndex -= 1 else progress = 0f
                            } else {
                                if (currentIndex < statuses.lastIndex) currentIndex += 1 else onDismiss()
                            }
                        }
                    )
                }
        ) {
            // Content Canvas
            when (currentStatus.mediaType) {
                "image" -> {
                    val imgReq = rememberWeAppImageRequest(currentStatus.mediaUrl)
                    AsyncImage(
                        model = imgReq,
                        contentDescription = "Status photo by ${currentStatus.authorName}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                "video" -> {
                    ReelVideoPlayerBox(
                        videoUrl = currentStatus.mediaUrl,
                        isPlaying = !isPaused && !showViewersSheet,
                        isMuted = false,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                else -> {
                    val bgColor = parseSafeHexColor(currentStatus.backgroundColor, WePurple)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(bgColor, bgColor.copy(alpha = 0.82f), Color(0xFF1F103F))
                                )
                            )
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = currentStatus.text,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Caption overlay for photo/video statuses with text
            if (currentStatus.mediaType != "text" && currentStatus.text.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = if (isMine) 84.dp else 96.dp, start = 20.dp, end = 20.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = currentStatus.text,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Top Segmented Progress Bars + Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    statuses.forEachIndexed { idx, _ ->
                        val barValue = when {
                            idx < currentIndex -> 1f
                            idx == currentIndex -> progress
                            else -> 0f
                        }
                        LinearProgressIndicator(
                            progress = { barValue },
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.35f),
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val openAuthorProfile: (String) -> Unit = { uid ->
                        if (uid.isNotBlank()) {
                            onDismiss()
                            onOpenUserProfile(uid)
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = currentStatus.authorId.isNotBlank()) {
                                openAuthorProfile(currentStatus.authorId)
                            }
                            .padding(vertical = 4.dp, horizontal = 2.dp)
                            .testTag("status_viewer_author_header")
                    ) {
                        UserAvatar(
                            userId = currentStatus.authorId,
                            name = currentStatus.authorName,
                            size = 40.dp,
                            highlightBorder = true,
                            photoUrl = currentStatus.authorPhotoUrl,
                            onOpenProfile = openAuthorProfile
                        )
                        Column {
                            UserName(
                                userId = currentStatus.authorId,
                                name = if (isMine) "My Status" else currentStatus.authorName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                onOpenProfile = openAuthorProfile
                            )
                            Text(
                                text = GlobalFormatters.formatRelativeTime(currentStatus.createdAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.8f)
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isMine) {
                            IconButton(
                                onClick = {
                                    onDeleteStatus(currentStatus.id)
                                    if (statuses.size <= 1) {
                                        onDismiss()
                                    } else if (currentIndex >= statuses.lastIndex) {
                                        currentIndex = (currentIndex - 1).coerceAtLeast(0)
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("delete_status_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Delete status",
                                    tint = Color.White
                                )
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("close_status_viewer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close status",
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            // Bottom Bar: Viewers count (for own status) OR Reply box (for friends)
            if (isMine) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 18.dp)
                        .clickable { showViewersSheet = true }
                        .testTag("status_views_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Visibility,
                            contentDescription = "Views",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "${currentStatus.viewsCount} views",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                            )
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = replyDraft,
                        onValueChange = { replyDraft = it.take(400) },
                        placeholder = {
                            Text(
                                "Reply to ${currentStatus.authorName}...",
                                color = Color.White.copy(alpha = 0.7f)
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(999.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = WePurple,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.45f),
                            focusedContainerColor = Color.Black.copy(alpha = 0.45f),
                            unfocusedContainerColor = Color.Black.copy(alpha = 0.45f),
                            cursorColor = WePurple
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("status_reply_input")
                    )
                    IconButton(
                        onClick = {
                            val clean = replyDraft.trim()
                            if (clean.isNotEmpty()) {
                                onSendReply(currentStatus.authorId, currentStatus.authorName, clean)
                                replyDraft = ""
                            }
                        },
                        enabled = replyDraft.isNotBlank(),
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (replyDraft.isNotBlank()) WePurple else Color.White.copy(alpha = 0.25f))
                            .testTag("status_reply_send_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send status reply",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }

    if (showViewersSheet && isMine) {
        ModalBottomSheet(onDismissRequest = { showViewersSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Viewed by ${currentStatus.viewsCount}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (currentStatus.viewers.isEmpty()) {
                    Text(
                        text = "No one has viewed this status yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 16.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(currentStatus.viewers, key = { it.userId }) { viewer ->
                            val openViewerProfile: (String) -> Unit = { uid ->
                                if (uid.isNotBlank()) {
                                    showViewersSheet = false
                                    onDismiss()
                                    onOpenUserProfile(uid)
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = viewer.userId.isNotBlank()) {
                                        openViewerProfile(viewer.userId)
                                    }
                                    .padding(vertical = 4.dp)
                            ) {
                                UserAvatar(
                                    userId = viewer.userId,
                                    name = viewer.name.ifBlank { "Friend" },
                                    size = 38.dp,
                                    photoUrl = viewer.photoUrl,
                                    onOpenProfile = openViewerProfile
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    UserName(
                                        userId = viewer.userId,
                                        name = viewer.name.ifBlank { "WeApp User" },
                                        fontWeight = FontWeight.SemiBold,
                                        onOpenProfile = openViewerProfile
                                    )
                                    Text(
                                        GlobalFormatters.formatRelativeTime(viewer.viewedAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddStatusComposerModal(
    onDismiss: () -> Unit,
    onPublishStatus: (mediaType: String, mediaUrl: String, text: String, backgroundColor: String, onDone: () -> Unit) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var composerTab by remember { mutableStateOf("menu") } // menu | text
    var statusText by remember { mutableStateOf("") }
    var selectedHex by remember { mutableStateOf("#7C3AED") }
    var isUploading by remember { mutableStateOf(false) }
    var uploadProgress by remember { mutableFloatStateOf(0f) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val colorChoices = listOf(
        "#7C3AED" to WePurple,
        "#2563EB" to WeBlue,
        "#DB2777" to WePink,
        "#10B981" to WeEmerald,
        "#F43F5E" to WeRose
    )

    fun handleMediaUri(uri: Uri, isVideoHint: Boolean) {
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
        val isVideo = isVideoHint || mime.startsWith("video/")
        errorMsg = null
        isUploading = false
        onPublishStatus(
            if (isVideo) "video" else "image",
            uri.toString(),
            "",
            "#7C3AED"
        ) {
            onDismiss()
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            handleMediaUri(uri, isVideoHint = false)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val file = File(context.cacheDir, "weapp_status_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        } else {
            errorMsg = "Camera permission is required to capture a status photo."
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
            handleMediaUri(uri, isVideoHint = mime.startsWith("video/"))
        }
    }

    ModalBottomSheet(onDismissRequest = { if (!isUploading) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (composerTab == "text") "New Text Status" else "Add to My Status",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = WePurple
                )
                IconButton(
                    onClick = { if (!isUploading) onDismiss() },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = WePurple)
                }
            }

            if (isUploading) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(
                        progress = { uploadProgress.coerceIn(0.05f, 1f) },
                        color = WePurple,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                    Text(
                        text = "Uploading status (${(uploadProgress * 100).toInt()}%)...",
                        style = MaterialTheme.typography.labelMedium,
                        color = WePurple
                    )
                }
            }

            if (errorMsg != null) {
                Text(
                    text = errorMsg.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = WeRose
                )
            }

            if (composerTab == "menu") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatusOptionTile(
                        icon = Icons.Filled.CameraAlt,
                        label = "Camera",
                        accent = WePurple,
                        enabled = !isUploading,
                        testTag = "status_option_camera",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                val file = File(context.cacheDir, "weapp_status_${System.currentTimeMillis()}.jpg")
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                pendingCameraUri = uri
                                takePictureLauncher.launch(uri)
                            } else {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        }
                    )
                    StatusOptionTile(
                        icon = Icons.Filled.PhotoLibrary,
                        label = "Gallery",
                        accent = WePurple,
                        enabled = !isUploading,
                        testTag = "status_option_gallery",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            galleryLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        }
                    )
                    StatusOptionTile(
                        icon = Icons.Filled.EditNote,
                        label = "Text",
                        accent = WePurple,
                        enabled = !isUploading,
                        testTag = "status_option_text",
                        modifier = Modifier.weight(1f),
                        onClick = { composerTab = "text" }
                    )
                }
            } else {
                val activeColor = parseSafeHexColor(selectedHex, WePurple)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(activeColor)
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    OutlinedTextField(
                        value = statusText,
                        onValueChange = { statusText = it.take(300) },
                        placeholder = {
                            Text(
                                "Type a status (disappears in 24h)...",
                                color = Color.White.copy(alpha = 0.75f),
                                textAlign = TextAlign.Center
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            cursorColor = Color.White
                        ),
                        textStyle = MaterialTheme.typography.titleLarge.copy(
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("status_text_input")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Color:", style = MaterialTheme.typography.labelLarge)
                    colorChoices.forEach { (hex, color) ->
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (selectedHex == hex) 3.dp else 1.dp,
                                    color = if (selectedHex == hex) MaterialTheme.colorScheme.onSurface else Color.White.copy(alpha = 0.5f),
                                    shape = CircleShape
                                )
                                .clickable { selectedHex = hex }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WeAppTextButton(
                        onClick = { composerTab = "menu" },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Back")
                    }
                    WeAppButton(
                        onClick = {
                            val clean = statusText.trim()
                            if (clean.isNotEmpty() && !isUploading) {
                                isUploading = true
                                onPublishStatus("text", "", clean, selectedHex) {
                                    isUploading = false
                                    onDismiss()
                                }
                            }
                        },
                        enabled = statusText.isNotBlank() && !isUploading,
                        isLoading = isUploading,
                        modifier = Modifier
                            .weight(2f)
                            .testTag("publish_text_status_button")
                    ) {
                        Text("Share Status (24h)", color = Color.White)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun StatusOptionTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accent: Color,
    enabled: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier
            .heightIn(min = 92.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(30.dp))
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = accent)
        }
    }
}
