package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import com.example.ui.components.WeAppFullScreenOverlay
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.data.*
import com.example.localization.AppStrings
import com.example.ui.MainViewModel
import com.example.ui.UiState
import com.example.ui.components.ChatMessageOptionsPinkSheet
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.EditTextItemDialog
import com.example.ui.components.MessageInfoDialog
import com.example.ui.components.MultiSelectForwardSheet
import com.example.ui.components.ProfileOptionsPinkSheet
import androidx.compose.ui.text.TextStyle
import com.example.ui.components.MentionableText
import com.example.ui.components.UserAvatar
import com.example.ui.components.UserName
import com.example.ui.components.WeAppAvatar
import com.example.ui.components.WeAppEmptyState
import com.example.ui.components.WeAppGradientButton
import com.example.ui.components.WeAppIconButton
import com.example.ui.components.WeAppOutlinedButton
import com.example.ui.components.VoiceNoteBubbleContent
import com.example.ui.components.WeAppTextButton
import com.example.ui.components.rememberButtonTapLoader
import com.example.ui.screens.reels.ReelVideoPlayerBox
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private sealed class ChatTimelineEntry {
    data class DatePill(val key: String, val label: String) : ChatTimelineEntry()
    data class MessageRow(val message: ChatMessage) : ChatTimelineEntry()
}

private fun formatMessageDatePill(timestampMs: Long?): String {
    if (timestampMs == null || timestampMs <= 0L) return "TODAY"
    val calNow = Calendar.getInstance()
    val calMsg = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val sameYear = calNow.get(Calendar.YEAR) == calMsg.get(Calendar.YEAR)
    val dayDiff = calNow.get(Calendar.DAY_OF_YEAR) - calMsg.get(Calendar.DAY_OF_YEAR)
    return when {
        sameYear && dayDiff == 0 -> "TODAY"
        sameYear && dayDiff == 1 -> "YESTERDAY"
        else -> SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(timestampMs)).uppercase(Locale.getDefault())
    }
}

private fun formatMessageClock(timestampMs: Long?): String {
    if (timestampMs == null || timestampMs <= 0L) return ""
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestampMs))
}

private fun formatChatListTime(timestampMs: Long?): String {
    if (timestampMs == null || timestampMs <= 0L) return ""
    val calNow = Calendar.getInstance()
    val calMsg = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val sameYear = calNow.get(Calendar.YEAR) == calMsg.get(Calendar.YEAR)
    val dayDiff = calNow.get(Calendar.DAY_OF_YEAR) - calMsg.get(Calendar.DAY_OF_YEAR)
    return when {
        sameYear && dayDiff == 0 -> SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestampMs))
        sameYear && dayDiff == 1 -> "Yesterday"
        else -> SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(timestampMs))
    }
}

private fun formatLastSeenStatus(isOnline: Boolean, lastSeenAt: Long?): String {
    if (isOnline) return "Online"
    if (lastSeenAt == null || lastSeenAt <= 0L) return "Offline"
    val calNow = Calendar.getInstance()
    val calSeen = Calendar.getInstance().apply { timeInMillis = lastSeenAt }
    val sameYear = calNow.get(Calendar.YEAR) == calSeen.get(Calendar.YEAR)
    val dayDiff = calNow.get(Calendar.DAY_OF_YEAR) - calSeen.get(Calendar.DAY_OF_YEAR)
    val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(lastSeenAt))
    return when {
        sameYear && dayDiff == 0 -> "last seen $timeStr"
        sameYear && dayDiff == 1 -> "last seen yesterday $timeStr"
        else -> "last seen ${SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(lastSeenAt))}"
    }
}

private fun computeChatInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "W"
        parts.size == 1 -> parts[0].take(2).uppercase(Locale.getDefault())
        else -> "${parts[0].first()}${parts[1].first()}".uppercase(Locale.getDefault())
    }
}

@Composable
private fun ChatGradientAvatar(
    name: String,
    size: Dp,
    photoUrl: String = ""
) {
    val cleanPhoto = photoUrl.trim()
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(ChatAvatarGradient),
        contentAlignment = Alignment.Center
    ) {
        if (cleanPhoto.startsWith("https://") || cleanPhoto.startsWith("http://")) {
            val req = rememberWeAppImageRequest(cleanPhoto)
            AsyncImage(
                model = req,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = computeChatInitials(name),
                fontFamily = PoppinsFamily,
                fontSize = (size.value * 0.36f).sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    currentUser: PrivateUser,
    chatsState: UiState<List<ChatThread>>,
    publicUsersState: UiState<List<PublicUser>>,
    safetyList: List<SafetyListEntry> = emptyList(),
    activeChatId: String?,
    activeMessages: List<ChatMessage>,
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onOpenChat: (String?) -> Unit,
    onStartChatWith: (peerId: String, peerName: String) -> Unit,
    onCreateGroupChat: (groupName: String, participantIds: List<String>) -> Unit,
    onSendMessage: (
        chatId: String,
        participantIds: List<String>,
        text: String,
        messageType: String,
        mediaUrl: String,
        fileName: String,
        mimeType: String,
        audioDurationSec: Int,
        waveform: List<Int>,
        replyToMessageId: String,
        replyToSenderName: String,
        replyToText: String
    ) -> Unit,
    onEditMessage: (chatId: String, messageId: String, newText: String, onDone: () -> Unit) -> Unit = { _, _, _, d -> d() },
    onReactMessage: (messageId: String, emoji: String) -> Unit = { _, _ -> },
    onPinMessage: (chatId: String, messageId: String, pinned: Boolean?) -> Unit = { _, _, _ -> },
    onToggleStarMessage: (chatId: String, messageId: String, currentlyStarred: Boolean) -> Unit = { _, _, _ -> },
    onDeleteMessage: (chatId: String, messageId: String, deleteForEveryone: Boolean) -> Unit = { _, _, _ -> },
    onRetryMessage: (String) -> Unit = {},
    onDeleteFailedMessage: (String) -> Unit = {},
    onForwardMessageMulti: (messageId: String, targetChatIds: List<String>, targetUserIds: List<String>, onDone: () -> Unit) -> Unit = { _, _, _, d -> d() },
    onReportMessage: (messageId: String, reason: String, details: String) -> Unit = { _, _, _ -> },
    onSetSafety: (targetUserId: String, targetName: String, listType: String) -> Unit = { _, _, _ -> },
    onRemoveSafety: (targetUserId: String, targetName: String) -> Unit = { _, _ -> },
    onReportUser: (targetUserId: String, reason: String, details: String) -> Unit = { _, _, _ -> },
    onOpenUserProfile: (String) -> Unit = {},
    onSendCallSignal: (targetUserId: String, chatId: String, callType: String, action: String) -> Unit = { _, _, _, _ -> },
    onStartCall: (targetUserId: String, chatId: String, peerName: String, peerPhotoUrl: String, callType: String) -> Unit = { _, _, _, _, _ -> },
    onToggleMuteChat: (chatId: String, muted: Boolean) -> Unit = { _, _ -> },
    onToggleArchiveChat: (chatId: String, archived: Boolean) -> Unit = { _, _ -> },
    onClearChatHistory: (chatId: String) -> Unit = {},
    onMarkChatRead: (chatId: String) -> Unit = {},
    onShowMessage: (String) -> Unit = {},
    onSetTyping: (chatId: String, typing: Boolean) -> Unit
) {
    val rawChats = (chatsState as? UiState.Success)?.data ?: emptyList()
    val chats = remember(rawChats) {
        rawChats.sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: 0L }
    }
    val activeThread = chats.firstOrNull { it.id == activeChatId }
    val blockedIds = remember(safetyList) {
        safetyList.filter { it.listType == "blocked" }.map { it.targetUserId }.toSet()
    }
    val userPhotoById = remember(publicUsersState, currentUser.userId, currentUser.photoUrl) {
        buildMap {
            ((publicUsersState as? UiState.Success)?.data ?: emptyList()).forEach { u ->
                if (u.photoUrl.isNotBlank()) put(u.userId, u.photoUrl)
            }
            if (currentUser.photoUrl.isNotBlank()) put(currentUser.userId, currentUser.photoUrl)
        }
    }

    if (activeChatId != null && activeThread != null) {
        BackHandler {
            onSetTyping(activeChatId, false)
            onOpenChat(null)
        }
        ChatDetailView(
            currentUser = currentUser,
            currentUserId = currentUser.userId,
            thread = activeThread,
            messages = activeMessages,
            allChats = chats,
            publicUsers = (publicUsersState as? UiState.Success)?.data ?: emptyList(),
            safetyList = safetyList,
            loadingActions = loadingActions,
            isSending = MainViewModel.ACTION_SEND_CHAT in loadingActions,
            strings = strings,
            onBack = {
                onSetTyping(activeChatId, false)
                onOpenChat(null)
            },
            onTypingChanged = { typing -> onSetTyping(activeChatId, typing) },
            onSend = { text, messageType, mediaUrl, fileName, mimeType, audioDurationSec, waveform, replyId, replySender, replyText ->
                onSendMessage(
                    activeThread.id,
                    activeThread.participantIds,
                    text,
                    messageType,
                    mediaUrl,
                    fileName,
                    mimeType,
                    audioDurationSec,
                    waveform,
                    replyId,
                    replySender,
                    replyText
                )
            },
            onEditMessage = { messageId, newText, onDone ->
                onEditMessage(activeThread.id, messageId, newText, onDone)
            },
            onReactMessage = onReactMessage,
            onPinMessage = { messageId, pinned ->
                onPinMessage(activeThread.id, messageId, pinned)
            },
            onToggleStar = { messageId, currentlyStarred ->
                onToggleStarMessage(activeThread.id, messageId, currentlyStarred)
            },
            onDeleteMessage = { messageId, deleteForEveryone ->
                onDeleteMessage(activeThread.id, messageId, deleteForEveryone)
            },
            onRetryMessage = onRetryMessage,
            onDeleteFailedMessage = onDeleteFailedMessage,
            onForwardMessageMulti = onForwardMessageMulti,
            onReportMessage = onReportMessage,
            onSetSafety = onSetSafety,
            onRemoveSafety = onRemoveSafety,
            onReportUser = onReportUser,
            onOpenUserProfile = onOpenUserProfile,
            onSendCallSignal = onSendCallSignal,
            onStartCall = onStartCall,
            onToggleMute = { muted -> onToggleMuteChat(activeThread.id, muted) },
            onClearChat = { onClearChatHistory(activeThread.id) },
            onShowMessage = onShowMessage
        )
        return
    }

    var showNewChatDialog by remember { mutableStateOf(false) }
    var showNewGroupDialog by remember { mutableStateOf(false) }

    var threadForOptions by remember { mutableStateOf<ChatThread?>(null) }
    val isDarkList = MaterialTheme.colorScheme.background == DarkBackground

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isDarkList) ChatBackgroundDark else ChatBackgroundLight)
            .statusBarsPadding()
    ) {
        Surface(
            color = Color.Transparent,
            shadowElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ChatHeaderGradient)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.chatsTitle,
                    fontFamily = PoppinsFamily,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = Color.White.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { showNewGroupDialog = true }
                            .testTag("new_group_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GroupAdd,
                                contentDescription = "New Group",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Group",
                                fontFamily = PoppinsFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(999.dp),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { showNewChatDialog = true }
                            .testTag("new_chat_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AddComment,
                                contentDescription = strings.newChat,
                                tint = ChatGradientStart,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = strings.newChat,
                                fontFamily = PoppinsFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ChatGradientStart
                            )
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (chatsState) {
                is UiState.Loading -> {
                    item {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = ChatGradientStart)
                        }
                    }
                }
                is UiState.Error -> {
                    item {
                        WeAppEmptyState(
                            icon = Icons.Outlined.ChatBubbleOutline,
                            title = "Chats Unavailable",
                            subtitle = chatsState.message
                        )
                    }
                }
                is UiState.Success -> {
                    if (chats.isEmpty()) {
                        item {
                            WeAppEmptyState(
                                icon = Icons.Outlined.ChatBubbleOutline,
                                title = strings.noChatsYet,
                                subtitle = strings.newChat,
                                actionLabel = strings.newChat,
                                onAction = { showNewChatDialog = true }
                            )
                        }
                    } else {
                        items(chats, key = { it.id }) { thread ->
                            val threadTitle = if (thread.isGroup) {
                                thread.groupName.ifBlank { "Group Chat" }
                            } else if (thread.creatorId == currentUser.userId) {
                                thread.peerName
                            } else {
                                thread.creatorName
                            }
                            val isOtherTyping = thread.typingUserIds.any { it != currentUser.userId }
                            val hasUnread = thread.unreadCount > 0
                            val timeLabel = formatChatListTime(thread.lastMessageAt ?: thread.updatedAt)
                            val (threadLoading, handleThreadClick) = rememberButtonTapLoader(
                                isLoading = false,
                                autoTapLoading = true,
                                onClick = { onOpenChat(thread.id) }
                            )
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .shadow(
                                        elevation = if (isDarkList) 0.dp else 4.dp,
                                        shape = RoundedCornerShape(20.dp),
                                        ambientColor = ChatGradientStart.copy(alpha = 0.08f),
                                        spotColor = ChatGradientStart.copy(alpha = 0.08f)
                                    )
                                    .clip(RoundedCornerShape(20.dp))
                                    .combinedClickable(
                                        enabled = !threadLoading,
                                        onClick = handleThreadClick,
                                        onLongClick = { threadForOptions = thread }
                                    )
                                    .testTag("chat_thread_row_${thread.id}"),
                                shape = RoundedCornerShape(20.dp),
                                color = if (isDarkList) ChatBubbleDark else Color.White
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    val peerId = if (thread.isGroup) "" else {
                                        thread.participantIds.firstOrNull { it != currentUser.userId }
                                            ?: if (thread.creatorId == currentUser.userId) thread.peerId else thread.creatorId
                                    }
                                    val openPeerProfile: ((String) -> Unit)? =
                                        if (!thread.isGroup && peerId.isNotBlank()) onOpenUserProfile else null
                                    Box(contentAlignment = Alignment.BottomEnd) {
                                        UserAvatar(
                                            userId = peerId,
                                            name = threadTitle,
                                            size = 48.dp,
                                            highlightBorder = true,
                                            photoUrl = thread.peerPhotoUrl.ifBlank { userPhotoById[peerId].orEmpty() },
                                            onOpenProfile = openPeerProfile
                                        )
                                        if (!thread.isGroup && thread.peerIsOnline) {
                                            Box(
                                                modifier = Modifier
                                                    .size(13.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.White)
                                                    .padding(2.dp)
                                                    .clip(CircleShape)
                                                    .background(ChatUnreadGreen)
                                            )
                                        }
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            UserName(
                                                userId = peerId,
                                                name = threadTitle,
                                                style = TextStyle(
                                                    fontFamily = PoppinsFamily,
                                                    fontSize = 16.sp,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = if (isDarkList) Color.White else ChatTextPrimaryLight,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                                onOpenProfile = openPeerProfile
                                            )
                                            if (thread.isMuted) {
                                                Icon(
                                                    imageVector = Icons.Filled.NotificationsOff,
                                                    contentDescription = "Muted",
                                                    tint = WeGray400,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                            if (thread.isArchived) {
                                                Surface(
                                                    color = ChatGradientStart.copy(alpha = 0.12f),
                                                    shape = RoundedCornerShape(999.dp)
                                                ) {
                                                    Text(
                                                        text = "Archived",
                                                        fontFamily = PoppinsFamily,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = ChatGradientStart,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                    )
                                                }
                                            } else if (thread.isGroup) {
                                                Surface(
                                                    color = ChatGradientStart.copy(alpha = 0.12f),
                                                    shape = RoundedCornerShape(999.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Filled.Groups,
                                                            contentDescription = "Group",
                                                            tint = ChatGradientStart,
                                                            modifier = Modifier.size(11.dp)
                                                        )
                                                        Text(
                                                            text = "${thread.participantIds.size}",
                                                            fontFamily = PoppinsFamily,
                                                            fontSize = 10.sp,
                                                            color = ChatGradientStart,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        Text(
                                            text = if (isOtherTyping) "typing..." else thread.lastMessage.ifBlank { "Tap to chat" },
                                            fontFamily = PoppinsFamily,
                                            fontSize = 14.sp,
                                            fontWeight = if (hasUnread || isOtherTyping) FontWeight.Bold else FontWeight.Normal,
                                            color = when {
                                                isOtherTyping -> ChatGradientStart
                                                hasUnread && isDarkList -> Color.White
                                                hasUnread -> WeGray900
                                                else -> WeGray500
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    // Right column: Time (green if unread, grey if 0) + Green circular badge (uncapped)
                                    Column(
                                        horizontalAlignment = Alignment.End,
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        if (timeLabel.isNotBlank()) {
                                            Text(
                                                text = timeLabel,
                                                fontFamily = PoppinsFamily,
                                                fontSize = 12.sp,
                                                fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (hasUnread) ChatUnreadGreen else WeGray400,
                                                maxLines = 1
                                            )
                                        }
                                        if (threadLoading) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                color = ChatGradientStart,
                                                strokeWidth = 2.dp
                                            )
                                        } else if (hasUnread) {
                                            Box(
                                                modifier = Modifier
                                                    .heightIn(min = 22.dp)
                                                    .widthIn(min = 22.dp)
                                                    .clip(CircleShape)
                                                    .background(ChatUnreadGreen)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    .testTag("chat_unread_badge_${thread.id}"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = thread.unreadCount.toString(),
                                                    fontFamily = PoppinsFamily,
                                                    fontSize = 11.sp,
                                                    lineHeight = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        } else {
                                            Spacer(Modifier.height(22.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    threadForOptions?.let { targetThread ->
        ModalBottomSheet(onDismissRequest = { threadForOptions = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (targetThread.isGroup) targetThread.groupName else if (targetThread.creatorId == currentUser.userId) targetThread.peerName else targetThread.creatorName,
                    fontFamily = PoppinsFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = ChatGradientStart,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
                ListItem(
                    headlineContent = { Text(if (targetThread.isMuted) "Unmute notifications" else "Mute notifications", fontFamily = PoppinsFamily) },
                    leadingContent = {
                        Icon(
                            if (targetThread.isMuted) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsOff,
                            contentDescription = null,
                            tint = ChatGradientStart
                        )
                    },
                    modifier = Modifier.clickable {
                        val nextMuted = !targetThread.isMuted
                        threadForOptions = null
                        onToggleMuteChat(targetThread.id, nextMuted)
                    }
                )
                ListItem(
                    headlineContent = { Text(if (targetThread.isArchived) "Unarchive chat" else "Archive chat", fontFamily = PoppinsFamily) },
                    leadingContent = {
                        Icon(
                            if (targetThread.isArchived) Icons.Filled.Unarchive else Icons.Filled.Archive,
                            contentDescription = null,
                            tint = ChatGradientStart
                        )
                    },
                    modifier = Modifier.clickable {
                        val nextArchived = !targetThread.isArchived
                        threadForOptions = null
                        onToggleArchiveChat(targetThread.id, nextArchived)
                    }
                )
                if (targetThread.unreadCount > 0) {
                    ListItem(
                        headlineContent = { Text("Mark as read", fontFamily = PoppinsFamily) },
                        leadingContent = { Icon(Icons.Filled.DoneAll, contentDescription = null, tint = ChatUnreadGreen) },
                        modifier = Modifier.clickable {
                            threadForOptions = null
                            onMarkChatRead(targetThread.id)
                        }
                    )
                }
                ListItem(
                    headlineContent = { Text("Clear chat", fontFamily = PoppinsFamily, color = WeRose) },
                    leadingContent = { Icon(Icons.Filled.DeleteSweep, contentDescription = null, tint = WeRose) },
                    modifier = Modifier.clickable {
                        threadForOptions = null
                        onClearChatHistory(targetThread.id)
                    }
                )
            }
        }
    }

    if (showNewChatDialog) {
        NewChatFullScreen(
            currentUserId = currentUser.userId,
            publicUsersState = publicUsersState,
            blockedIds = blockedIds,
            loadingActions = loadingActions,
            onBack = { showNewChatDialog = false },
            onOpenNewGroup = {
                showNewChatDialog = false
                showNewGroupDialog = true
            },
            onSelectUser = { userId, displayName ->
                showNewChatDialog = false
                onStartChatWith(userId, displayName)
            }
        )
    }

    if (showNewGroupDialog) {
        CreateGroupFullScreen(
            currentUserId = currentUser.userId,
            publicUsersState = publicUsersState,
            blockedIds = blockedIds,
            isCreating = MainViewModel.ACTION_CREATE_GROUP_CHAT in loadingActions,
            onBack = { showNewGroupDialog = false },
            onCreateGroup = { groupName, memberIds ->
                onCreateGroupChat(groupName, memberIds)
                showNewGroupDialog = false
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ChatDetailView(
    currentUser: PrivateUser,
    currentUserId: String,
    thread: ChatThread,
    messages: List<ChatMessage>,
    allChats: List<ChatThread>,
    publicUsers: List<PublicUser>,
    safetyList: List<SafetyListEntry>,
    loadingActions: Set<String> = emptySet(),
    isSending: Boolean = false,
    strings: AppStrings,
    onBack: () -> Unit,
    onTypingChanged: (Boolean) -> Unit,
    onSend: (
        text: String,
        messageType: String,
        mediaUrl: String,
        fileName: String,
        mimeType: String,
        audioDurationSec: Int,
        waveform: List<Int>,
        replyToMessageId: String,
        replyToSenderName: String,
        replyToText: String
    ) -> Unit,
    onEditMessage: (messageId: String, newText: String, onDone: () -> Unit) -> Unit,
    onReactMessage: (messageId: String, emoji: String) -> Unit,
    onPinMessage: (messageId: String, pinned: Boolean?) -> Unit,
    onToggleStar: (messageId: String, currentlyStarred: Boolean) -> Unit,
    onDeleteMessage: (messageId: String, deleteForEveryone: Boolean) -> Unit,
    onRetryMessage: (String) -> Unit = {},
    onDeleteFailedMessage: (String) -> Unit = {},
    onForwardMessageMulti: (messageId: String, targetChatIds: List<String>, targetUserIds: List<String>, onDone: () -> Unit) -> Unit,
    onReportMessage: (messageId: String, reason: String, details: String) -> Unit,
    onSetSafety: (targetUserId: String, targetName: String, listType: String) -> Unit,
    onRemoveSafety: (targetUserId: String, targetName: String) -> Unit,
    onReportUser: (targetUserId: String, reason: String, details: String) -> Unit,
    onOpenUserProfile: (String) -> Unit,
    onSendCallSignal: (targetUserId: String, chatId: String, callType: String, action: String) -> Unit,
    onStartCall: (targetUserId: String, chatId: String, peerName: String, peerPhotoUrl: String, callType: String) -> Unit,
    onToggleMute: (Boolean) -> Unit,
    onClearChat: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val density = LocalDensity.current
    val hapticFeedback = LocalHapticFeedback.current
    val isDark = MaterialTheme.colorScheme.background == DarkBackground

    val chatTitle = if (thread.isGroup) {
        thread.groupName.ifBlank { "Group Chat" }
    } else if (thread.creatorId == currentUserId) {
        thread.peerName
    } else {
        thread.creatorName
    }
    val peerUserId = remember(thread, currentUserId) {
        if (thread.isGroup) ""
        else thread.participantIds.firstOrNull { it != currentUserId }
            ?: if (thread.creatorId == currentUserId) thread.peerId else thread.creatorId
    }
    val peerPhotoUrl = remember(peerUserId, publicUsers, thread.peerPhotoUrl) {
        if (peerUserId.isBlank()) ""
        else thread.peerPhotoUrl.ifBlank {
            publicUsers.firstOrNull { it.userId == peerUserId }?.photoUrl.orEmpty()
        }
    }
    val isPeerBlocked = safetyList.any { it.targetUserId == peerUserId && it.listType == "blocked" }
    val isPeerMuted = safetyList.any { it.targetUserId == peerUserId && it.listType == "muted" }
    val isPeerTyping = thread.typingUserIds.any { it != currentUserId }

    var draft by remember { mutableStateOf("") }
    var showStarredOnly by remember { mutableStateOf(false) }
    var showStarredScreen by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showEmojiBar by remember { mutableStateOf(false) }
    var showAttachPickerSheet by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showBlockConfirm by remember { mutableStateOf(false) }
    var showLocationDialog by remember { mutableStateOf(false) }
    var showContactPickerDialog by remember { mutableStateOf(false) }
    var replyingToMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var selectedMessageForMenu by remember { mutableStateOf<ChatMessage?>(null) }
    var forwardingMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var editingMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var deletingMessageConfirm by remember { mutableStateOf<Pair<ChatMessage, Boolean>?>(null) }
    var infoMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var reportingMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showProfileOptions by remember { mutableStateOf(false) }
    var showReportPeerDialog by remember { mutableStateOf(false) }
    var previewImageUrl by remember { mutableStateOf<String?>(null) }
    var isUploadingMedia by remember { mutableStateOf(false) }
    var micDragCancelPx by remember { mutableFloatStateOf(0f) }
    var isVoiceCancelledBySlide by remember { mutableStateOf(false) }

    // Voice note recording state (real MediaRecorder AAC .m4a + live amplitude waveform)
    var isRecordingVoice by remember { mutableStateOf(false) }
    var recordedSeconds by remember { mutableIntStateOf(0) }
    var recordedWaveform by remember { mutableStateOf<List<Int>>(emptyList()) }
    var voiceRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var voiceOutputFile by remember { mutableStateOf<File?>(null) }
    var voiceRecordStartMs by remember { mutableLongStateOf(0L) }

    // Voice note instant-send duplicate guard + real MediaPlayer playback state
    var isCreatingVoiceBubble by remember { mutableStateOf(false) }
    var voiceSendBaselineCount by remember { mutableIntStateOf(0) }
    var activeAudioTrackId by remember { mutableStateOf<String?>(null) }
    var isAudioPlaying by remember { mutableStateOf(false) }
    var audioPositionMs by remember { mutableIntStateOf(0) }
    var audioDurationMs by remember { mutableIntStateOf(0) }
    var audioPlaybackSpeed by remember { mutableFloatStateOf(1f) }
    val audioPlayer = remember { MediaPlayer() }

    LaunchedEffect(isCreatingVoiceBubble, messages.size) {
        if (isCreatingVoiceBubble) {
            if (messages.size > voiceSendBaselineCount) {
                isCreatingVoiceBubble = false
            } else {
                delay(700L)
                isCreatingVoiceBubble = false
            }
        }
    }

    LaunchedEffect(isAudioPlaying, activeAudioTrackId) {
        while (isAudioPlaying && activeAudioTrackId != null) {
            val pos = runCatching { audioPlayer.currentPosition }.getOrDefault(audioPositionMs)
            val dur = runCatching { audioPlayer.duration }.getOrDefault(audioDurationMs)
            if (dur > 0) audioDurationMs = dur
            audioPositionMs = pos.coerceAtLeast(0)
            delay(60L)
        }
    }

    fun applyPlaybackSpeedIfPlaying(speed: Float) {
        runCatching {
            if (audioPlayer.isPlaying) {
                audioPlayer.playbackParams = PlaybackParams().setSpeed(speed)
            }
        }
    }

    fun toggleVoicePlayback(msg: ChatMessage) {
        if (msg.mediaUrl.isBlank()) return
        if (activeAudioTrackId == msg.id) {
            if (isAudioPlaying) {
                runCatching { audioPlayer.pause() }
                audioPositionMs = runCatching { audioPlayer.currentPosition }.getOrDefault(audioPositionMs)
                isAudioPlaying = false
            } else {
                runCatching {
                    audioPlayer.start()
                    audioPlayer.playbackParams = PlaybackParams().setSpeed(audioPlaybackSpeed)
                    isAudioPlaying = true
                }.onFailure {
                    isAudioPlaying = false
                    activeAudioTrackId = null
                    audioPositionMs = 0
                    audioDurationMs = 0
                    onShowMessage("Unable to play voice note")
                }
            }
            return
        }

        activeAudioTrackId = msg.id
        isAudioPlaying = false
        audioPositionMs = 0
        audioDurationMs = msg.audioDurationSec.coerceAtLeast(1) * 1000
        runCatching {
            audioPlayer.reset()
            audioPlayer.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            audioPlayer.setDataSource(msg.mediaUrl)
            audioPlayer.setOnPreparedListener { mp ->
                if (activeAudioTrackId == msg.id) {
                    if (mp.duration > 0) audioDurationMs = mp.duration
                    mp.start()
                    runCatching {
                        mp.playbackParams = PlaybackParams().setSpeed(audioPlaybackSpeed)
                    }
                    isAudioPlaying = true
                }
            }
            audioPlayer.setOnCompletionListener {
                if (activeAudioTrackId == msg.id) {
                    isAudioPlaying = false
                    audioPositionMs = 0
                }
            }
            audioPlayer.setOnErrorListener { _, _, _ ->
                if (activeAudioTrackId == msg.id) {
                    isAudioPlaying = false
                    activeAudioTrackId = null
                    audioPositionMs = 0
                    audioDurationMs = 0
                    onShowMessage("Unable to play voice note")
                }
                true
            }
            audioPlayer.prepareAsync()
        }.onFailure {
            isAudioPlaying = false
            activeAudioTrackId = null
            audioPositionMs = 0
            audioDurationMs = 0
            onShowMessage("Unable to play voice note")
        }
    }

    fun seekVoiceTrack(msg: ChatMessage, fraction: Float) {
        if (activeAudioTrackId != msg.id) return
        val dur = audioDurationMs.takeIf { it > 0 } ?: (msg.audioDurationSec.coerceAtLeast(1) * 1000)
        val targetMs = (fraction.coerceIn(0f, 1f) * dur).toInt().coerceIn(0, dur)
        runCatching {
            audioPlayer.seekTo(targetMs)
            audioPositionMs = targetMs
        }
    }

    fun cycleVoiceSpeed() {
        val next = when {
            audioPlaybackSpeed < 1.25f -> 1.5f
            audioPlaybackSpeed < 1.75f -> 2.0f
            else -> 1.0f
        }
        audioPlaybackSpeed = next
        applyPlaybackSpeedIfPlaying(next)
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { voiceRecorder?.stop() }
            runCatching { voiceRecorder?.release() }
            runCatching {
                if (audioPlayer.isPlaying) audioPlayer.stop()
                audioPlayer.release()
            }
        }
    }

    LaunchedEffect(isRecordingVoice) {
        if (isRecordingVoice) {
            recordedSeconds = 0
            recordedWaveform = emptyList()
            val startMs = System.currentTimeMillis()
            while (isRecordingVoice) {
                delay(140L)
                recordedSeconds = ((System.currentTimeMillis() - startMs) / 1000L).toInt()
                val amp = runCatching { voiceRecorder?.maxAmplitude ?: 0 }.getOrDefault(0)
                val bar = ((amp / 32767f) * 100f).roundToInt().coerceIn(14, 100)
                recordedWaveform = (recordedWaveform + bar).takeLast(32)
            }
        }
    }

    fun startVoiceRecording() {
        // Prune stale temp voice recordings older than 5 minutes so cache stays small
        runCatching {
            val cutoff = System.currentTimeMillis() - 5 * 60 * 1000L
            context.cacheDir.listFiles { f ->
                f.name.startsWith("weapp_voice_") && f.name.endsWith(".m4a") && f.lastModified() < cutoff
            }?.forEach { it.delete() }
        }
        val outFile = File(context.cacheDir, "weapp_voice_${System.currentTimeMillis()}.m4a")
        val started = runCatching {
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioEncodingBitRate(96_000)
            rec.setAudioSamplingRate(44_100)
            rec.setOutputFile(outFile.absolutePath)
            rec.prepare()
            rec.start()
            voiceRecorder = rec
            voiceOutputFile = outFile
            voiceRecordStartMs = System.currentTimeMillis()
            true
        }.getOrElse { err ->
            onShowMessage(err.localizedMessage ?: "Microphone unavailable")
            outFile.delete()
            false
        }
        if (started) {
            isRecordingVoice = true
        }
    }

    fun finishVoiceRecording(sendNote: Boolean) {
        if (sendNote && isCreatingVoiceBubble) return
        val rec = voiceRecorder
        val file = voiceOutputFile
        val elapsedSec = if (voiceRecordStartMs > 0L) {
            ((System.currentTimeMillis() - voiceRecordStartMs) / 1000L).toInt()
        } else {
            recordedSeconds
        }
        val duration = maxOf(elapsedSec, recordedSeconds).coerceAtLeast(1)
        val wave = recordedWaveform.ifEmpty { listOf(28, 52, 74, 42, 68, 90, 56, 38, 62, 48) }
        voiceRecorder = null
        voiceOutputFile = null
        voiceRecordStartMs = 0L
        isRecordingVoice = false

        val stopOk = runCatching { rec?.stop(); true }.getOrDefault(false)
        runCatching { rec?.release() }

        if (!sendNote || file == null || !file.exists()) {
            file?.delete()
            return
        }
        if (!stopOk || file.length() < 256L) {
            file.delete()
            onShowMessage("Hold longer to record a voice message")
            return
        }

        // Prevent duplicate send until optimistic bubble is added; queue straight into outbox (no blocking spinner)
        voiceSendBaselineCount = messages.size
        isCreatingVoiceBubble = true
        val r = replyingToMessage
        onSend(
            "🎤 Voice message (${duration}s)",
            "audio",
            Uri.fromFile(file).toString(),
            "voice_${duration}s.m4a",
            "audio/mp4",
            duration,
            wave,
            r?.id.orEmpty(),
            r?.senderName.orEmpty(),
            r?.text.orEmpty()
        )
        replyingToMessage = null
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoiceRecording()
        else onShowMessage("Allow Microphone permission to record voice notes")
    }

    fun uploadChatMedia(uri: Uri, isVideo: Boolean) {
        val r = replyingToMessage
        val label = if (isVideo) "🎥 Video" else "📷 Photo"
        val resolvedMime = context.contentResolver.getType(uri)?.trim().orEmpty().ifBlank {
            if (isVideo) "video/mp4" else "image/jpeg"
        }
        var resolvedName = ""
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) resolvedName = c.getString(idx).orEmpty()
                }
            }
        }
        onSend(
            label,
            if (isVideo) "video" else "image",
            uri.toString(),
            resolvedName,
            resolvedMime,
            0,
            emptyList(),
            r?.id.orEmpty(),
            r?.senderName.orEmpty(),
            r?.text.orEmpty()
        )
        replyingToMessage = null
    }

    fun uploadChatDocument(uri: Uri) {
        val resolvedMime = context.contentResolver.getType(uri).orEmpty().ifBlank { "application/pdf" }
        var resolvedName = "document"
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) resolvedName = c.getString(idx).orEmpty().ifBlank { "document" }
                }
            }
        }
        isUploadingMedia = true
        scope.launch {
            val res = CloudinaryUploader.uploadDocumentWithBackendFallback(
                context = context,
                docUri = uri,
                cloudName = BuildConfig.CLOUDINARY_CLOUD_NAME,
                uploadPreset = BuildConfig.CLOUDINARY_UPLOAD_PRESET
            )
            isUploadingMedia = false
            res.fold(
                onSuccess = { (url, uploadedName, uploadedMime) ->
                    val finalName = uploadedName.ifBlank { resolvedName }
                    val finalMime = uploadedMime.ifBlank { resolvedMime }
                    val r = replyingToMessage
                    onSend(
                        "📄 $finalName",
                        "document",
                        url,
                        finalName,
                        finalMime,
                        0,
                        emptyList(),
                        r?.id.orEmpty(),
                        r?.senderName.orEmpty(),
                        r?.text.orEmpty()
                    )
                    replyingToMessage = null
                },
                onFailure = { err ->
                    onShowMessage(err.localizedMessage ?: "Failed to upload document")
                }
            )
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            uploadChatDocument(uri)
        }
    }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri).orEmpty()
            uploadChatMedia(uri, isVideo = mime.startsWith("video/"))
        }
    }

    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    val cameraPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            uploadChatMedia(uri, isVideo = false)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val f = File(context.cacheDir, "chat_cam_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
            pendingCameraUri = uri
            cameraPhotoLauncher.launch(uri)
        } else {
            onShowMessage("Camera permission required to take photos")
        }
    }

    val displayedMessages = remember(messages, showStarredOnly, searchQuery, currentUserId) {
        val base = if (showStarredOnly) messages.filter { currentUserId in it.starredBy } else messages
        val q = searchQuery.trim()
        if (q.isBlank()) base
        else base.filter {
            it.text.contains(q, ignoreCase = true) ||
                it.senderName.contains(q, ignoreCase = true) ||
                it.fileName.contains(q, ignoreCase = true)
        }
    }

    val timelineEntries = remember(displayedMessages) {
        buildList<ChatTimelineEntry> {
            var lastDatePill = ""
            displayedMessages.forEach { msg ->
                val pill = formatMessageDatePill(msg.createdAt)
                if (pill != lastDatePill) {
                    lastDatePill = pill
                    add(ChatTimelineEntry.DatePill(key = "pill_${msg.id}_$pill", label = pill))
                }
                add(ChatTimelineEntry.MessageRow(msg))
            }
        }
    }

    val listState = rememberLazyListState()
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    LaunchedEffect(displayedMessages.size, imeBottomPx > 0) {
        if (timelineEntries.isNotEmpty()) {
            listState.animateScrollToItem(timelineEntries.lastIndex)
        }
    }

    val chatFeedBackground = if (isDark) ChatBackgroundDark else ChatBackgroundLight

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(chatFeedBackground)
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Full-width purple gradient header bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(elevation = 6.dp)
                .background(ChatHeaderGradient)
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("chat_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = !thread.isGroup && peerUserId.isNotBlank()) {
                            onOpenUserProfile(peerUserId)
                        }
                        .padding(vertical = 4.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val openHeaderPeer: ((String) -> Unit)? =
                        if (!thread.isGroup && peerUserId.isNotBlank()) onOpenUserProfile else null
                    UserAvatar(
                        userId = peerUserId,
                        name = chatTitle,
                        size = 44.dp,
                        highlightBorder = true,
                        photoUrl = peerPhotoUrl,
                        onOpenProfile = openHeaderPeer
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        UserName(
                            userId = peerUserId,
                            name = chatTitle,
                            style = TextStyle(
                                fontFamily = PoppinsFamily,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            onOpenProfile = openHeaderPeer
                        )
                        val subtitleText = when {
                            isPeerTyping -> "typing..."
                            showStarredOnly -> "Starred messages"
                            thread.isGroup -> "${thread.participantIds.size} members"
                            else -> formatLastSeenStatus(thread.peerIsOnline, thread.peerLastSeenAt)
                        }
                        Text(
                            text = subtitleText,
                            fontFamily = PoppinsFamily,
                            fontSize = 13.sp,
                            color = Color.White.copy(alpha = 0.80f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    IconButton(
                        onClick = {
                            if (thread.isGroup || peerUserId.isBlank()) {
                                onShowMessage("Group calling is not available yet")
                            } else {
                                onStartCall(peerUserId, thread.id, chatTitle, peerPhotoUrl, "video")
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("chat_video_call_button")
                    ) {
                        Icon(Icons.Filled.Videocam, contentDescription = "Video Call", tint = Color.White)
                    }

                    IconButton(
                        onClick = {
                            if (thread.isGroup || peerUserId.isBlank()) {
                                onShowMessage("Group calling is not available yet")
                            } else {
                                onStartCall(peerUserId, thread.id, chatTitle, peerPhotoUrl, "voice")
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("chat_voice_call_button")
                    ) {
                        Icon(Icons.Filled.Call, contentDescription = "Voice Call", tint = Color.White)
                    }

                    Box {
                        IconButton(
                            onClick = { showMoreMenu = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("chat_profile_options_button")
                        ) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Chat Options", tint = Color.White)
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            if (!thread.isGroup && peerUserId.isNotBlank()) {
                                DropdownMenuItem(
                                    text = { Text("View profile", fontFamily = PoppinsFamily) },
                                    leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        onOpenUserProfile(peerUserId)
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Search", fontFamily = PoppinsFamily) },
                                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    showSearchBar = !showSearchBar
                                    if (!showSearchBar) searchQuery = ""
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (thread.isMuted) "Unmute notifications" else "Mute notifications",
                                        fontFamily = PoppinsFamily
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (thread.isMuted) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsOff,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onToggleMute(!thread.isMuted)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(strings.starredMessagesTitle, fontFamily = PoppinsFamily) },
                                leadingIcon = { Icon(Icons.Filled.Star, contentDescription = null, tint = WeGold) },
                                onClick = {
                                    showMoreMenu = false
                                    showStarredScreen = true
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (showStarredOnly) "Show all messages" else "Filter starred",
                                        fontFamily = PoppinsFamily
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (showStarredOnly) Icons.Filled.Chat else Icons.Filled.FilterList,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    showStarredOnly = !showStarredOnly
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Clear chat", fontFamily = PoppinsFamily) },
                                leadingIcon = { Icon(Icons.Filled.DeleteSweep, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    showClearConfirm = true
                                }
                            )
                            if (!thread.isGroup && peerUserId.isNotBlank()) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (isPeerBlocked) "Unblock" else "Block",
                                            fontFamily = PoppinsFamily,
                                            color = if (isPeerBlocked) MaterialTheme.colorScheme.onSurface else WeRose
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.Block,
                                            contentDescription = null,
                                            tint = if (isPeerBlocked) MaterialTheme.colorScheme.onSurface else WeRose
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        if (isPeerBlocked) {
                                            onRemoveSafety(peerUserId, chatTitle)
                                        } else {
                                            showBlockConfirm = true
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Report user", fontFamily = PoppinsFamily) },
                                    leadingIcon = { Icon(Icons.Filled.Flag, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showReportPeerDialog = true
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Inline collapsible search bar
        if (showSearchBar) {
            Surface(
                color = if (isDark) ChatBubbleDark else Color.White,
                shape = RoundedCornerShape(24.dp),
                shadowElevation = 3.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = ChatGradientStart
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 10.dp)
                    ) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search messages...",
                                fontFamily = PoppinsFamily,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = PoppinsFamily,
                                fontSize = 14.sp,
                                color = if (isDark) Color.White else ChatTextPrimaryLight
                            ),
                            cursorBrush = SolidColor(ChatGradientStart),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("chat_search_input")
                        )
                    }
                    IconButton(
                        onClick = {
                            if (searchQuery.isNotEmpty()) {
                                searchQuery = ""
                            } else {
                                showSearchBar = false
                            }
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close search",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Pinned Message Bar (tap to scroll to pinned message)
        if (thread.pinnedMessageId.isNotBlank()) {
            Surface(
                color = WePurple.copy(alpha = 0.11f),
                border = BorderStroke(1.dp, WePurple.copy(alpha = 0.25f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val targetIndex = timelineEntries.indexOfFirst { entry ->
                            entry is ChatTimelineEntry.MessageRow && entry.message.id == thread.pinnedMessageId
                        }
                        if (targetIndex >= 0) {
                            scope.launch { listState.animateScrollToItem(targetIndex) }
                        } else {
                            onShowMessage(strings.pinnedMessageLabel)
                        }
                    }
                    .testTag("pinned_message_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.PushPin,
                        contentDescription = strings.pinnedMessageLabel,
                        tint = WePurple,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (thread.pinnedMessageSender.isNotBlank()) {
                                "${strings.pinnedMessageLabel} • ${thread.pinnedMessageSender}"
                            } else strings.pinnedMessageLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = WePurple,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = thread.pinnedMessageText.ifBlank { "..." },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { onPinMessage(thread.pinnedMessageId, false) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("unpin_bar_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = strings.unpinMessage,
                            tint = WePurple,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Messages List or Empty State
        if (timelineEntries.isEmpty()) {
            val firstName = chatTitle.trim().substringBefore(" ").ifBlank { chatTitle }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .shadow(elevation = 4.dp, shape = CircleShape)
                            .clip(CircleShape)
                            .background(if (isDark) ChatBubbleDark else Color.White),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WavingHand,
                            contentDescription = null,
                            tint = ChatGradientStart,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Text(
                        text = if (searchQuery.isNotBlank()) "No messages found"
                        else if (showStarredOnly) strings.noStarredMessages
                        else "Say hi to $firstName",
                        fontFamily = PoppinsFamily,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) Color.White else ChatTextPrimaryLight
                    )
                    if (searchQuery.isBlank() && !showStarredOnly) {
                        Box(
                            modifier = Modifier
                                .shadow(elevation = 4.dp, shape = RoundedCornerShape(999.dp))
                                .clip(RoundedCornerShape(999.dp))
                                .background(ChatBubbleMineGradient)
                                .clickable(enabled = !isSending) {
                                    onSend(
                                        "Hi \uD83D\uDC4B",
                                        "text",
                                        "",
                                        "",
                                        "",
                                        0,
                                        emptyList(),
                                        "",
                                        "",
                                        ""
                                    )
                                }
                                .padding(horizontal = 24.dp, vertical = 12.dp)
                                .testTag("chat_say_hi_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "\uD83D\uDC4B  Say Hi",
                                fontFamily = PoppinsFamily,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val maxBubbleWidth = maxWidth * 0.75f
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                ) {
                    itemsIndexed(
                        items = timelineEntries,
                        key = { _, entry ->
                            when (entry) {
                                is ChatTimelineEntry.DatePill -> entry.key
                                is ChatTimelineEntry.MessageRow -> entry.message.id
                            }
                        }
                    ) { index, entry ->
                        val prevEntry = timelineEntries.getOrNull(index - 1)
                        val topGap = when {
                            index == 0 -> 0.dp
                            entry is ChatTimelineEntry.DatePill -> 12.dp
                            prevEntry is ChatTimelineEntry.DatePill -> 8.dp
                            entry is ChatTimelineEntry.MessageRow && prevEntry is ChatTimelineEntry.MessageRow &&
                                entry.message.senderId == prevEntry.message.senderId &&
                                entry.message.messageType != "system" &&
                                prevEntry.message.messageType != "system" -> 4.dp
                            else -> 12.dp
                        }

                        if (topGap > 0.dp) {
                            Spacer(modifier = Modifier.height(topGap))
                        }

                        when (entry) {
                            is ChatTimelineEntry.DatePill -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Surface(
                                        color = if (isDark) ChatBubbleDark else Color.White,
                                        shape = RoundedCornerShape(999.dp),
                                        shadowElevation = 3.dp
                                    ) {
                                        Text(
                                            text = entry.label,
                                            fontFamily = PoppinsFamily,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 1.4.sp,
                                            color = ChatGradientStart,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }

                            is ChatTimelineEntry.MessageRow -> {
                                val msg = entry.message
                                if (msg.messageType == "system") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Surface(
                                            color = if (isDark) ChatBubbleDark.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.85f),
                                            shape = RoundedCornerShape(999.dp),
                                            shadowElevation = 1.dp
                                        ) {
                                            Text(
                                                text = msg.text,
                                                fontFamily = PoppinsFamily,
                                                fontSize = 12.sp,
                                                color = if (isDark) Color.White.copy(alpha = 0.8f) else ChatTextSecondaryLight,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                } else {
                                    val isMine = msg.senderId == currentUserId
                                    val isStarred = currentUserId in msg.starredBy
                                    val isActiveVoiceTrack = activeAudioTrackId == msg.id
                                    val isPlayingThisVoice = isActiveVoiceTrack && isAudioPlaying
                                    var swipeOffsetPx by remember(msg.id) { mutableFloatStateOf(0f) }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .offset { IntOffset(swipeOffsetPx.roundToInt(), 0) }
                                            .pointerInput(msg.id, msg.deletedForEveryone) {
                                                if (msg.deletedForEveryone) return@pointerInput
                                                detectHorizontalDragGestures(
                                                    onDragEnd = {
                                                        if (swipeOffsetPx >= 80f) {
                                                            replyingToMessage = msg
                                                        }
                                                        swipeOffsetPx = 0f
                                                    },
                                                    onDragCancel = { swipeOffsetPx = 0f },
                                                    onHorizontalDrag = { _, dragAmount ->
                                                        swipeOffsetPx = (swipeOffsetPx + dragAmount).coerceIn(0f, 120f)
                                                    }
                                                )
                                            },
                                        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
                                    ) {
                                        val textColor = when {
                                            msg.deletedForEveryone -> MaterialTheme.colorScheme.onSurfaceVariant
                                            isMine -> Color.White
                                            isDark -> Color.White
                                            else -> ChatTextPrimaryLight
                                        }
                                        val bubbleShape = RoundedCornerShape(
                                            topStart = 20.dp,
                                            topEnd = 20.dp,
                                            bottomStart = if (isMine) 20.dp else 6.dp,
                                            bottomEnd = if (isMine) 6.dp else 20.dp
                                        )
                                        val useMineGradient = isMine && !msg.deletedForEveryone
                                        val bubbleBoxModifier = Modifier
                                            .widthIn(max = maxBubbleWidth)
                                            .shadow(elevation = if (msg.deletedForEveryone) 0.dp else 3.dp, shape = bubbleShape)
                                            .clip(bubbleShape)
                                            .then(
                                                if (useMineGradient) {
                                                    Modifier.background(ChatBubbleMineGradient)
                                                } else {
                                                    Modifier.background(
                                                        when {
                                                            msg.deletedForEveryone -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                                            isDark -> ChatBubbleDark
                                                            else -> Color.White
                                                        }
                                                    )
                                                }
                                            )
                                            .combinedClickable(
                                                onClick = {},
                                                onLongClick = { selectedMessageForMenu = msg }
                                            )
                                            .testTag("chat_message_bubble_${msg.id}")

                                        Box(modifier = bubbleBoxModifier) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                                verticalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                if (!isMine && thread.isGroup && msg.senderName.isNotBlank()) {
                                                    UserName(
                                                        userId = msg.senderId,
                                                        name = msg.senderName,
                                                        style = TextStyle(
                                                            fontFamily = PoppinsFamily,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold
                                                        ),
                                                        color = ChatGradientStart,
                                                        onOpenProfile = if (msg.senderId.isNotBlank()) onOpenUserProfile else null
                                                    )
                                                }

                                                if (msg.isForwarded && !msg.deletedForEveryone) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.AutoMirrored.Filled.Forward,
                                                            contentDescription = strings.forwarded,
                                                            tint = textColor.copy(alpha = 0.75f),
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                        Text(
                                                            text = strings.forwarded,
                                                            fontFamily = PoppinsFamily,
                                                            fontSize = 11.sp,
                                                            fontStyle = FontStyle.Italic,
                                                            color = textColor.copy(alpha = 0.75f)
                                                        )
                                                    }
                                                }

                                                // Quoted Reply Banner
                                                if (msg.replyToText.isNotBlank() && !msg.deletedForEveryone) {
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(
                                                                if (isMine) Color.Black.copy(alpha = 0.20f)
                                                                else ChatGradientStart.copy(alpha = 0.10f)
                                                            )
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .width(3.dp)
                                                                .height(36.dp)
                                                                .background(if (isMine) Color.White else ChatGradientStart)
                                                        )
                                                        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                                                            Text(
                                                                text = msg.replyToSenderName.ifBlank { "Reply" },
                                                                fontFamily = PoppinsFamily,
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = if (isMine) Color.White else ChatGradientStart
                                                            )
                                                            Text(
                                                                text = msg.replyToText,
                                                                fontFamily = PoppinsFamily,
                                                                fontSize = 12.sp,
                                                                color = textColor.copy(alpha = 0.85f),
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                }

                                                // Media / Voice / Document / Location / Contact Message Rendering
                                                if (!msg.deletedForEveryone && msg.messageType == "image" && msg.mediaUrl.isNotBlank()) {
                                                    val imgReq = rememberWeAppImageRequest(msg.mediaUrl)
                                                    AsyncImage(
                                                        model = imgReq,
                                                        contentDescription = "Photo message",
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(190.dp)
                                                            .clip(RoundedCornerShape(14.dp))
                                                            .clickable { previewImageUrl = msg.mediaUrl }
                                                    )
                                                } else if (!msg.deletedForEveryone && msg.messageType == "video" && msg.mediaUrl.isNotBlank()) {
                                                    var inlinePlaying by remember(msg.id) { mutableStateOf(false) }
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(190.dp)
                                                            .clip(RoundedCornerShape(14.dp))
                                                            .clickable { inlinePlaying = !inlinePlaying }
                                                    ) {
                                                        ReelVideoPlayerBox(
                                                            videoUrl = msg.mediaUrl,
                                                            isPlaying = inlinePlaying,
                                                            isMuted = false,
                                                            allowAutoPreload = false,
                                                            modifier = Modifier.fillMaxSize()
                                                        )
                                                        if (!inlinePlaying) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(48.dp)
                                                                    .align(Alignment.Center)
                                                                    .clip(CircleShape)
                                                                    .background(ChatGradientStart.copy(alpha = 0.88f)),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Icon(Icons.Filled.PlayArrow, contentDescription = "Play video", tint = Color.White)
                                                            }
                                                        }
                                                    }
                                                } else if (!msg.deletedForEveryone && msg.messageType == "location") {
                                                    Surface(
                                                        shape = RoundedCornerShape(14.dp),
                                                        color = if (isMine) Color.Black.copy(alpha = 0.18f) else ChatGradientStart.copy(alpha = 0.10f),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.padding(10.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                        ) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(38.dp)
                                                                    .clip(CircleShape)
                                                                    .background(if (isMine) Color.White.copy(alpha = 0.22f) else ChatGradientStart.copy(alpha = 0.16f)),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Icon(
                                                                    imageVector = Icons.Filled.LocationOn,
                                                                    contentDescription = "Location",
                                                                    tint = if (isMine) Color.White else ChatGradientStart
                                                                )
                                                            }
                                                            Column(modifier = Modifier.weight(1f)) {
                                                                Text(
                                                                    text = "Shared Location",
                                                                    fontFamily = PoppinsFamily,
                                                                    fontSize = 12.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = textColor
                                                                )
                                                                Text(
                                                                    text = msg.text.removePrefix("Location: ").ifBlank { "Location" },
                                                                    fontFamily = PoppinsFamily,
                                                                    fontSize = 14.sp,
                                                                    color = textColor.copy(alpha = 0.9f),
                                                                    maxLines = 2,
                                                                    overflow = TextOverflow.Ellipsis
                                                                )
                                                            }
                                                        }
                                                    }
                                                } else if (!msg.deletedForEveryone && msg.messageType == "contact") {
                                                    Surface(
                                                        shape = RoundedCornerShape(14.dp),
                                                        color = if (isMine) Color.Black.copy(alpha = 0.18f) else ChatGradientStart.copy(alpha = 0.10f),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.padding(10.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                        ) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(38.dp)
                                                                    .clip(CircleShape)
                                                                    .background(if (isMine) Color.White.copy(alpha = 0.22f) else ChatGradientStart.copy(alpha = 0.16f)),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Icon(
                                                                    imageVector = Icons.Filled.Person,
                                                                    contentDescription = "Contact",
                                                                    tint = if (isMine) Color.White else ChatGradientStart
                                                                )
                                                            }
                                                            Column(modifier = Modifier.weight(1f)) {
                                                                Text(
                                                                    text = "Contact Card",
                                                                    fontFamily = PoppinsFamily,
                                                                    fontSize = 11.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = textColor.copy(alpha = 0.78f)
                                                                )
                                                                Text(
                                                                    text = msg.text.removePrefix("Contact: ").ifBlank { msg.fileName.ifBlank { "WeApp Contact" } },
                                                                    fontFamily = PoppinsFamily,
                                                                    fontSize = 14.sp,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    color = textColor,
                                                                    maxLines = 2,
                                                                    overflow = TextOverflow.Ellipsis
                                                                )
                                                            }
                                                        }
                                                    }
                                                } else if (!msg.deletedForEveryone && msg.messageType == "call") {
                                                    val meta = msg.callMeta
                                                    val isVideoLog = meta?.callType.equals("video", ignoreCase = true) ||
                                                        msg.text.contains("video", ignoreCase = true)
                                                    val callStatus = meta?.status.orEmpty().lowercase()
                                                    val isMissedOrRejected = callStatus in setOf("missed", "rejected", "busy", "cancelled") ||
                                                        msg.text.contains("missed", ignoreCase = true) ||
                                                        msg.text.contains("declined", ignoreCase = true) ||
                                                        msg.text.contains("rejected", ignoreCase = true) ||
                                                        msg.text.contains("busy", ignoreCase = true)
                                                    val callAccent = if (isMissedOrRejected) {
                                                        if (isMine) Color(0xFFFFB4AB) else WeRose
                                                    } else {
                                                        if (isMine) Color.White else WeEmerald
                                                    }
                                                    val durSec = meta?.durationSec ?: msg.audioDurationSec
                                                    val callLabel = msg.text.ifBlank {
                                                        val kind = if (isVideoLog) "Video call" else "Voice call"
                                                        when {
                                                            callStatus == "missed" -> "Missed ${kind.lowercase()}"
                                                            callStatus == "rejected" -> "$kind declined"
                                                            callStatus == "busy" -> "$kind • Busy"
                                                            durSec > 0 -> "$kind • ${String.format(Locale.US, "%02d:%02d", durSec / 60, durSec % 60)}"
                                                            else -> kind
                                                        }
                                                    }
                                                    Surface(
                                                        shape = RoundedCornerShape(14.dp),
                                                        color = if (isMine) Color.Black.copy(alpha = 0.20f) else callAccent.copy(alpha = 0.12f),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clickable(enabled = !thread.isGroup && peerUserId.isNotBlank()) {
                                                                onStartCall(
                                                                    peerUserId,
                                                                    thread.id,
                                                                    chatTitle,
                                                                    peerPhotoUrl,
                                                                    if (isVideoLog) "video" else "voice"
                                                                )
                                                            }
                                                            .testTag("chat_call_log_${msg.id}")
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                        ) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(36.dp)
                                                                    .clip(CircleShape)
                                                                    .background(callAccent.copy(alpha = if (isMine) 0.24f else 0.16f)),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Icon(
                                                                    imageVector = if (isVideoLog) Icons.Filled.Videocam else Icons.Filled.Call,
                                                                    contentDescription = callLabel,
                                                                    tint = callAccent,
                                                                    modifier = Modifier.size(18.dp)
                                                                )
                                                            }
                                                            Column(modifier = Modifier.weight(1f)) {
                                                                Text(
                                                                    text = callLabel,
                                                                    fontFamily = PoppinsFamily,
                                                                    fontSize = 14.sp,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    color = textColor,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis
                                                                )
                                                                Text(
                                                                    text = "Tap to call back",
                                                                    fontFamily = PoppinsFamily,
                                                                    fontSize = 11.sp,
                                                                    color = textColor.copy(alpha = 0.72f)
                                                                )
                                                            }
                                                        }
                                                    }
                                                } else if (!msg.deletedForEveryone && msg.messageType == "document" && msg.mediaUrl.isNotBlank()) {
                                                    Surface(
                                                        shape = RoundedCornerShape(14.dp),
                                                        color = if (isMine) Color.Black.copy(alpha = 0.20f) else ChatGradientStart.copy(alpha = 0.10f),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clickable {
                                                                scope.launch {
                                                                    val saveRes = MediaSaveUtils.saveMediaToPhone(
                                                                        context = context,
                                                                        mediaUrl = msg.mediaUrl,
                                                                        mediaType = "document",
                                                                        fileNameHint = msg.fileName.ifBlank { "document.pdf" }
                                                                    )
                                                                    saveRes.fold(
                                                                        onSuccess = { savedName -> onShowMessage("Saved $savedName to Downloads") },
                                                                        onFailure = { err -> onShowMessage(err.localizedMessage ?: "Failed to save document") }
                                                                    )
                                                                }
                                                            }
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.padding(10.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Filled.Description,
                                                                contentDescription = "Document",
                                                                tint = if (isMine) Color.White else ChatGradientStart,
                                                                modifier = Modifier.size(28.dp)
                                                            )
                                                            Column(modifier = Modifier.weight(1f)) {
                                                                Text(
                                                                    text = msg.fileName.ifBlank { msg.text },
                                                                    fontFamily = PoppinsFamily,
                                                                    fontSize = 14.sp,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    color = textColor,
                                                                    maxLines = 2,
                                                                    overflow = TextOverflow.Ellipsis
                                                                )
                                                                Text(
                                                                    text = msg.mimeType.ifBlank { "Document" },
                                                                    fontFamily = PoppinsFamily,
                                                                    fontSize = 11.sp,
                                                                    color = textColor.copy(alpha = 0.72f)
                                                                )
                                                            }
                                                            Icon(
                                                                imageVector = Icons.Filled.Download,
                                                                contentDescription = strings.saveToPhone,
                                                                tint = if (isMine) Color.White else ChatGradientStart,
                                                                modifier = Modifier.size(20.dp)
                                                            )
                                                        }
                                                    }
                                                } else if (!msg.deletedForEveryone && msg.messageType == "audio") {
                                                    val failedId = msg.clientMessageId.ifBlank { msg.id }
                                                    VoiceNoteBubbleContent(
                                                        message = msg,
                                                        isMine = isMine,
                                                        textColor = textColor,
                                                        isPlaying = isPlayingThisVoice,
                                                        playbackPositionMs = if (isActiveVoiceTrack) audioPositionMs else 0,
                                                        playbackDurationMs = if (isActiveVoiceTrack) audioDurationMs else 0,
                                                        playbackSpeed = audioPlaybackSpeed,
                                                        hasActiveTrack = isActiveVoiceTrack,
                                                        onPlayPause = { toggleVoicePlayback(msg) },
                                                        onSeekFraction = { frac -> seekVoiceTrack(msg, frac) },
                                                        onCycleSpeed = { cycleVoiceSpeed() },
                                                        onRetry = { onRetryMessage(failedId) }
                                                    )
                                                }

                                                if (msg.messageType == "text" || msg.deletedForEveryone) {
                                                    if (msg.deletedForEveryone) {
                                                        Text(
                                                            text = strings.deletedMessageText,
                                                            fontFamily = PoppinsFamily,
                                                            fontSize = 16.sp,
                                                            lineHeight = 22.sp,
                                                            color = textColor,
                                                            fontStyle = FontStyle.Italic
                                                        )
                                                    } else {
                                                        MentionableText(
                                                            text = msg.text,
                                                            publicUsers = publicUsers,
                                                            currentUserId = currentUser.userId,
                                                            currentUsername = currentUser.username,
                                                            style = TextStyle(
                                                                fontFamily = PoppinsFamily,
                                                                fontSize = 16.sp,
                                                                lineHeight = 22.sp
                                                            ),
                                                            color = textColor,
                                                            mentionColor = if (isMine) Color.White else ChatGradientStart,
                                                            onOpenProfile = onOpenUserProfile
                                                        )
                                                    }
                                                }

                                                // Reactions Strip inside/below message bubble
                                                if (!msg.deletedForEveryone && msg.reactions.isNotEmpty()) {
                                                    val grouped = msg.reactions.groupBy { it.emoji }
                                                    Row(
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        grouped.forEach { (emoji, list) ->
                                                            val myReact = list.any { it.userId == currentUserId }
                                                            Surface(
                                                                shape = RoundedCornerShape(999.dp),
                                                                color = when {
                                                                    isMine && myReact -> Color.White.copy(alpha = 0.28f)
                                                                    isMine -> Color.Black.copy(alpha = 0.18f)
                                                                    myReact -> ChatGradientStart.copy(alpha = 0.18f)
                                                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                                                },
                                                                modifier = Modifier
                                                                    .clip(RoundedCornerShape(999.dp))
                                                                    .clickable {
                                                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                        onReactMessage(msg.id, emoji)
                                                                    }
                                                            ) {
                                                                Text(
                                                                    text = if (list.size > 1) "$emoji ${list.size}" else emoji,
                                                                    fontFamily = PoppinsFamily,
                                                                    fontSize = 12.sp,
                                                                    color = textColor,
                                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                                )
                                                            }
                                                        }
                                                    }
                                                }

                                                // Timestamp + Edited + Starred + Sent/Delivered/Read Ticks
                                                Row(
                                                    modifier = Modifier.align(Alignment.End),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    if (msg.isEdited && !msg.deletedForEveryone) {
                                                        Text(
                                                            text = strings.edited,
                                                            fontFamily = PoppinsFamily,
                                                            fontSize = 11.sp,
                                                            fontStyle = FontStyle.Italic,
                                                            color = textColor.copy(alpha = 0.70f)
                                                        )
                                                    }
                                                    if (isStarred && !msg.deletedForEveryone) {
                                                        Icon(
                                                            imageVector = Icons.Filled.Star,
                                                            contentDescription = "Starred",
                                                            tint = if (isMine) WeGold else ChatGradientStart,
                                                            modifier = Modifier.size(12.dp)
                                                        )
                                                    }
                                                    Text(
                                                        text = formatMessageClock(msg.createdAt),
                                                        fontFamily = PoppinsFamily,
                                                        fontSize = 11.sp,
                                                        color = textColor.copy(alpha = 0.70f)
                                                    )
                                                    if (isMine && !msg.deletedForEveryone) {
                                                        when (msg.localSyncState) {
                                                            "sending", "posting" -> Icon(
                                                                imageVector = Icons.Filled.Schedule,
                                                                contentDescription = "Sending",
                                                                tint = Color.White.copy(alpha = 0.70f),
                                                                modifier = Modifier.size(14.dp)
                                                            )
                                                            "failed" -> Icon(
                                                                imageVector = if (msg.messageType == "audio") Icons.Filled.Schedule else Icons.Filled.ErrorOutline,
                                                                contentDescription = "Failed to send",
                                                                tint = if (msg.messageType == "audio") Color.White.copy(alpha = 0.72f) else WeErrorSoft,
                                                                modifier = Modifier.size(15.dp)
                                                            )
                                                            else -> {
                                                                val isRead = (msg.readAt ?: 0L) > 0L
                                                                val isDelivered = isRead || (msg.deliveredAt ?: 0L) > 0L
                                                                Icon(
                                                                    imageVector = if (isDelivered) Icons.Filled.DoneAll else Icons.Filled.Done,
                                                                    contentDescription = when {
                                                                        isRead -> "Read"
                                                                        isDelivered -> "Delivered"
                                                                        else -> "Sent"
                                                                    },
                                                                    tint = if (isRead) ChatTickRead else Color.White.copy(alpha = 0.70f),
                                                                    modifier = Modifier.size(15.dp)
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                if (isMine && !msg.deletedForEveryone && msg.localSyncState == "failed" && msg.messageType != "audio") {
                                                    val failedId = msg.clientMessageId.ifBlank { msg.id }
                                                    Row(
                                                        modifier = Modifier.align(Alignment.End),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                                    ) {
                                                        IconButton(
                                                            onClick = { onRetryMessage(failedId) },
                                                            modifier = Modifier.testTag("chat_retry_message_$failedId")
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Filled.Refresh,
                                                                contentDescription = "Retry sending message",
                                                                tint = Color.White,
                                                                modifier = Modifier.size(20.dp)
                                                            )
                                                        }
                                                        IconButton(
                                                            onClick = { onDeleteFailedMessage(failedId) },
                                                            modifier = Modifier.testTag("chat_delete_failed_message_$failedId")
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Filled.DeleteOutline,
                                                                contentDescription = "Delete failed message",
                                                                tint = WeErrorSoftLight,
                                                                modifier = Modifier.size(20.dp)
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
                    }
                }
            }
        }

        // Upload progress indicator for attachments or voice notes
        if (isUploadingMedia) {
            LinearProgressIndicator(
                color = WePurple,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Message Input Area directly on light lavender background
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(chatFeedBackground)
        ) {
            // Replying banner
            replyingToMessage?.let { reply ->
                Surface(
                    color = if (isDark) ChatBubbleDark else Color.White,
                    shape = RoundedCornerShape(16.dp),
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(ChatGradientStart)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Replying to ${reply.senderName}",
                                    fontFamily = PoppinsFamily,
                                    fontSize = 12.sp,
                                    color = ChatGradientStart,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = reply.text,
                                    fontFamily = PoppinsFamily,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(
                            onClick = { replyingToMessage = null },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Cancel reply", tint = ChatGradientStart)
                        }
                    }
                }
            }

            // Quick Emoji Strip
            if (showEmojiBar) {
                val quickEmojis = listOf("❤️", "😂", "🔥", "👍", "😍", "🙏", "👏", "🎉", "😎", "🤩", "💯", "🙌")
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(quickEmojis) { emoji ->
                        Surface(
                            shape = CircleShape,
                            color = if (isDark) ChatBubbleDark else Color.White,
                            shadowElevation = 2.dp,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    draft = (draft + emoji).take(1000)
                                    onTypingChanged(true)
                                }
                        ) {
                            Text(
                                text = emoji,
                                fontSize = 18.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            val cancelThresholdPx = with(density) { 90.dp.toPx() }
            val hasDraft = draft.isNotBlank()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isRecordingVoice) {
                    IconButton(
                        onClick = {
                            micDragCancelPx = 0f
                            isVoiceCancelledBySlide = false
                            finishVoiceRecording(sendNote = false)
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = "Cancel voice recording", tint = WeRose)
                    }
                    Surface(
                        color = if (isDark) ChatBubbleDark else Color.White,
                        shape = RoundedCornerShape(26.dp),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(WeRose)
                                )
                                Text(
                                    text = String.format(Locale.US, "%d:%02d", recordedSeconds / 60, recordedSeconds % 60),
                                    fontFamily = PoppinsFamily,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isVoiceCancelledBySlide) WeRose else ChatGradientStart
                                )
                            }
                            Text(
                                text = if (isVoiceCancelledBySlide) "Release to cancel" else "< Slide left to cancel",
                                fontFamily = PoppinsFamily,
                                fontSize = 12.sp,
                                color = if (isVoiceCancelledBySlide) WeRose else ChatVoiceCancelMuted
                            )
                        }
                    }
                } else {
                    // Long white pill input bar (min 52dp, fully rounded, soft shadow, no border)
                    Surface(
                        color = if (isDark) ChatBubbleDark else Color.White,
                        shape = RoundedCornerShape(26.dp),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            IconButton(
                                onClick = { showEmojiBar = !showEmojiBar },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.EmojiEmotions,
                                    contentDescription = "Emoji",
                                    tint = if (showEmojiBar) ChatGradientStart else ChatMutedIcon
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .padding(vertical = 13.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (draft.isEmpty()) {
                                    Text(
                                        text = "Message...",
                                        fontFamily = PoppinsFamily,
                                        fontSize = 15.sp,
                                        color = ChatHintMuted
                                    )
                                }
                                BasicTextField(
                                    value = draft,
                                    onValueChange = { newText ->
                                        val wasBlank = draft.isBlank()
                                        draft = newText.take(1000)
                                        if (wasBlank && draft.isNotBlank()) onTypingChanged(true)
                                        else if (!wasBlank && draft.isBlank()) onTypingChanged(false)
                                    },
                                    textStyle = LocalTextStyle.current.copy(
                                        fontFamily = PoppinsFamily,
                                        fontSize = 15.sp,
                                        color = if (isDark) Color.White else ChatTextPrimaryLight
                                    ),
                                    cursorBrush = SolidColor(ChatGradientStart),
                                    maxLines = 5,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("chat_message_input")
                                )
                            }

                            IconButton(
                                onClick = { showAttachPickerSheet = true },
                                enabled = !isUploadingMedia,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("chat_attach_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AttachFile,
                                    contentDescription = "Attach media or document",
                                    tint = ChatMutedIcon
                                )
                            }

                            IconButton(
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.CAMERA
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        val f = File(context.cacheDir, "chat_cam_${System.currentTimeMillis()}.jpg")
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                                        pendingCameraUri = uri
                                        cameraPhotoLauncher.launch(uri)
                                    } else {
                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                },
                                enabled = !isUploadingMedia,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("chat_camera_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PhotoCamera,
                                    contentDescription = "Take photo",
                                    tint = ChatMutedIcon
                                )
                            }
                        }
                    }
                }

                // 52dp Gradient Circle Button: smooth Mic <-> Send transition; hold-to-record + slide left to cancel
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .shadow(elevation = 4.dp, shape = CircleShape)
                        .clip(CircleShape)
                        .background(ChatBubbleMineGradient)
                        .pointerInput(hasDraft, isRecordingVoice, isSending, isUploadingMedia, isCreatingVoiceBubble) {
                            if (hasDraft || isSending || isUploadingMedia || isCreatingVoiceBubble) return@pointerInput
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val downX = down.position.x
                                val downTime = System.currentTimeMillis()
                                val micGranted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (!micGranted) {
                                    var up = false
                                    while (!up) {
                                        val event = awaitPointerEvent()
                                        if (event.changes.all { !it.pressed }) up = true
                                    }
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    return@awaitEachGesture
                                }

                                if (isRecordingVoice) {
                                    var up = false
                                    while (!up) {
                                        val event = awaitPointerEvent()
                                        if (event.changes.all { !it.pressed }) up = true
                                    }
                                    micDragCancelPx = 0f
                                    isVoiceCancelledBySlide = false
                                    finishVoiceRecording(sendNote = true)
                                    return@awaitEachGesture
                                }

                                micDragCancelPx = 0f
                                isVoiceCancelledBySlide = false
                                startVoiceRecording()

                                var cancelled = false
                                var released = false
                                while (!released) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                    if (change == null || !change.pressed) {
                                        released = true
                                    } else {
                                        val deltaLeft = (downX - change.position.x).coerceAtLeast(0f)
                                        micDragCancelPx = deltaLeft
                                        cancelled = deltaLeft >= cancelThresholdPx
                                        isVoiceCancelledBySlide = cancelled
                                    }
                                }
                                val heldMs = System.currentTimeMillis() - downTime
                                micDragCancelPx = 0f
                                isVoiceCancelledBySlide = false
                                when {
                                    cancelled -> {
                                        finishVoiceRecording(sendNote = false)
                                        onShowMessage("Voice message cancelled")
                                    }
                                    heldMs >= 450L -> finishVoiceRecording(sendNote = true)
                                    else -> {
                                        // Keep recording active for tap-to-record ergonomics on touch/mouse
                                        onShowMessage("Recording... tap send or trash to finish")
                                    }
                                }
                            }
                        }
                        .then(
                            if (hasDraft) {
                                Modifier.clickable(enabled = !isSending && !isUploadingMedia && !isCreatingVoiceBubble) {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val r = replyingToMessage
                                    onSend(
                                        draft,
                                        "text",
                                        "",
                                        "",
                                        "",
                                        0,
                                        emptyList(),
                                        r?.id.orEmpty(),
                                        r?.senderName.orEmpty(),
                                        r?.text.orEmpty()
                                    )
                                    draft = ""
                                    replyingToMessage = null
                                    onTypingChanged(false)
                                }
                            } else Modifier
                        )
                        .testTag(if (hasDraft || isRecordingVoice) "chat_send_button" else "chat_mic_button"),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        AnimatedContent(
                            targetState = hasDraft || isRecordingVoice,
                            transitionSpec = {
                                (fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.72f)) togetherWith
                                    (fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.72f))
                            },
                            label = "mic_send_toggle"
                        ) { showSend ->
                            Icon(
                                imageVector = if (showSend) Icons.AutoMirrored.Filled.Send else Icons.Filled.Mic,
                                contentDescription = if (showSend) strings.send else "Hold to record voice message",
                                tint = Color.White
                            )
                        }
                    }
                }
            }
        }
    }

    // Real WebRTC calls are hosted globally in MainActivity via WeAppCallScreen.

    // Full-screen photo preview inside app
    previewImageUrl?.let { imgUrl ->
        Dialog(
            onDismissRequest = { previewImageUrl = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable { previewImageUrl = null }
            ) {
                val imgReq = rememberWeAppImageRequest(imgUrl)
                AsyncImage(
                    model = imgReq,
                    contentDescription = "Full image preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                IconButton(
                    onClick = { previewImageUrl = null },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(16.dp)
                        .size(48.dp)
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close preview", tint = Color.White)
                }
            }
        }
    }

    selectedMessageForMenu?.let { msg ->
        val isMine = msg.senderId == currentUserId
        val isStarred = currentUserId in msg.starredBy
        val isPinned = thread.pinnedMessageId == msg.id
        ChatMessageOptionsPinkSheet(
            message = msg,
            currentUserId = currentUserId,
            isMine = isMine,
            isStarred = isStarred,
            isPinned = isPinned,
            s = strings,
            onDismiss = { selectedMessageForMenu = null },
            onReact = { emoji -> onReactMessage(msg.id, emoji) },
            onReply = { replyingToMessage = msg },
            onCopy = {
                clipboard.setText(AnnotatedString(msg.text))
                onShowMessage(strings.copied)
            },
            onForward = { forwardingMessage = msg },
            onTogglePin = { onPinMessage(msg.id, !isPinned) },
            onToggleStar = { onToggleStar(msg.id, isStarred) },
            onEdit = { editingMessage = msg },
            onSaveToPhone = {
                scope.launch {
                    val res = MediaSaveUtils.saveMediaToPhone(
                        context = context,
                        mediaUrl = msg.mediaUrl,
                        mediaType = msg.messageType,
                        fileNameHint = msg.fileName
                    )
                    res.fold(
                        onSuccess = { name -> onShowMessage("Saved $name to phone") },
                        onFailure = { err -> onShowMessage(err.localizedMessage ?: "Failed to save media") }
                    )
                }
            },
            onDeleteForMe = { deletingMessageConfirm = msg to false },
            onDeleteForEveryone = { deletingMessageConfirm = msg to true },
            onReport = { reportingMessage = msg },
            onMessageInfo = { infoMessage = msg }
        )
    }

    deletingMessageConfirm?.let { (targetMsg, forEveryone) ->
        ConfirmActionDialog(
            title = if (forEveryone) strings.deleteForEveryone else strings.deleteForMe,
            message = if (forEveryone) strings.deleteForEveryoneWarning else strings.deleteForMeWarning,
            confirmLabel = strings.confirm,
            cancelLabel = strings.cancel,
            isDestructive = true,
            testTagPrefix = "confirm_delete_msg",
            onDismiss = { deletingMessageConfirm = null },
            onConfirm = { onDeleteMessage(targetMsg.id, forEveryone) }
        )
    }

    editingMessage?.let { msg ->
        EditTextItemDialog(
            title = strings.edit,
            initialText = msg.text,
            placeholder = strings.typeMessage,
            isLoading = "edit_msg_${msg.id}" in loadingActions,
            maxChars = 1000,
            testTagPrefix = "edit_chat_msg",
            onDismiss = { editingMessage = null },
            onSave = { updated ->
                onEditMessage(msg.id, updated) {
                    editingMessage = null
                }
            }
        )
    }

    infoMessage?.let { msg ->
        MessageInfoDialog(
            message = msg,
            s = strings,
            onDismiss = { infoMessage = null }
        )
    }

    reportingMessage?.let { targetMsg ->
        ReportContentDialog(
            title = strings.report,
            onDismiss = { reportingMessage = null },
            onSubmit = { reason, details ->
                onReportMessage(targetMsg.id, reason, details)
                reportingMessage = null
            }
        )
    }

    if (showAttachPickerSheet) {
        ModalBottomSheet(onDismissRequest = { showAttachPickerSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Share in Chat",
                    fontFamily = PoppinsFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = ChatGradientStart
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    ChatAttachOption(
                        icon = Icons.Filled.PhotoLibrary,
                        label = "Gallery",
                        tint = ChatGradientStart,
                        testTag = "chat_attach_gallery_button",
                        onClick = {
                            showAttachPickerSheet = false
                            mediaPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        }
                    )
                    ChatAttachOption(
                        icon = Icons.Filled.PhotoCamera,
                        label = "Camera",
                        tint = ChatAccentPink,
                        testTag = "chat_attach_camera_button",
                        onClick = {
                            showAttachPickerSheet = false
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                val f = File(context.cacheDir, "chat_cam_${System.currentTimeMillis()}.jpg")
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                                pendingCameraUri = uri
                                cameraPhotoLauncher.launch(uri)
                            } else {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        }
                    )
                    ChatAttachOption(
                        icon = Icons.Filled.Description,
                        label = "Document",
                        tint = WePurple,
                        testTag = "chat_attach_document_button",
                        onClick = {
                            showAttachPickerSheet = false
                            documentPickerLauncher.launch(arrayOf("application/pdf", "text/plain"))
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    ChatAttachOption(
                        icon = Icons.Filled.LocationOn,
                        label = "Location",
                        tint = WeEmerald,
                        testTag = "chat_attach_location_button",
                        onClick = {
                            showAttachPickerSheet = false
                            showLocationDialog = true
                        }
                    )
                    ChatAttachOption(
                        icon = Icons.Filled.Person,
                        label = "Contact",
                        tint = WeGold,
                        testTag = "chat_attach_contact_button",
                        onClick = {
                            showAttachPickerSheet = false
                            showContactPickerDialog = true
                        }
                    )
                    Spacer(modifier = Modifier.width(64.dp))
                }
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }

    if (showClearConfirm) {
        ConfirmActionDialog(
            title = "Clear chat?",
            message = "This will clear messages in this conversation for you only.",
            confirmLabel = "Clear",
            cancelLabel = strings.cancel,
            isDestructive = true,
            testTagPrefix = "confirm_clear_chat",
            onDismiss = { showClearConfirm = false },
            onConfirm = { onClearChat() }
        )
    }

    if (showBlockConfirm && peerUserId.isNotBlank()) {
        ConfirmActionDialog(
            title = "Block $chatTitle?",
            message = "Blocked users cannot send you messages or see your updates.",
            confirmLabel = "Block",
            cancelLabel = strings.cancel,
            isDestructive = true,
            testTagPrefix = "confirm_block_user",
            onDismiss = { showBlockConfirm = false },
            onConfirm = { onSetSafety(peerUserId, chatTitle, "blocked") }
        )
    }

    if (showLocationDialog) {
        val defaultPlace = listOf(currentUser.city, currentUser.countryName)
            .filter { it.isNotBlank() }
            .joinToString(", ")
        var placeText by remember { mutableStateOf(defaultPlace) }
        WeAppFullScreenOverlay(
            title = "Share Location",
            subtitle = "Send a place in this chat",
            onDismiss = { showLocationDialog = false },
            backTestTag = "chat_location_back_button",
            bottomBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WeAppOutlinedButton(
                        onClick = { showLocationDialog = false },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text(strings.cancel) }
                    WeAppGradientButton(
                        text = "Send Location",
                        enabled = placeText.trim().isNotEmpty(),
                        testTag = "chat_send_location_button",
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        onClick = {
                            val r = replyingToMessage
                            onSend(
                                "Location: ${placeText.trim()}",
                                "location",
                                "",
                                placeText.trim(),
                                "",
                                0,
                                emptyList(),
                                r?.id.orEmpty(),
                                r?.senderName.orEmpty(),
                                r?.text.orEmpty()
                            )
                            replyingToMessage = null
                            showLocationDialog = false
                        }
                    )
                }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Enter a place, city, or landmark to send in this chat.",
                    fontFamily = PoppinsFamily,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = placeText,
                    onValueChange = { placeText = it.take(120) },
                    label = { Text("Place / Address") },
                    leadingIcon = { Icon(Icons.Filled.LocationOn, contentDescription = null, tint = WePurple) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_location_input")
                )
            }
        }
    }

    if (showContactPickerDialog) {
        var contactQuery by remember { mutableStateOf("") }
        val candidates = remember(publicUsers, contactQuery, currentUserId) {
            val q = contactQuery.trim()
            publicUsers.filter { u ->
                u.userId != currentUserId &&
                    (q.isBlank() ||
                        u.displayName.contains(q, ignoreCase = true) ||
                        u.username.contains(q, ignoreCase = true))
            }
        }
        WeAppFullScreenOverlay(
            title = "Share Contact",
            subtitle = "Choose a contact to send",
            onDismiss = { showContactPickerDialog = false },
            backTestTag = "chat_contact_back_button"
        ) {
            OutlinedTextField(
                value = contactQuery,
                onValueChange = { contactQuery = it },
                placeholder = { Text("Search name or username...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = WePurple) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("chat_contact_search_input")
            )
            if (candidates.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No matching contacts found.",
                        fontFamily = PoppinsFamily,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(candidates, key = { "contact_${it.userId}" }) { user ->
                        val label = user.displayName.ifBlank { user.username }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    val r = replyingToMessage
                                    val handle = if (user.username.isNotBlank()) " (@${user.username})" else ""
                                    onSend(
                                        "Contact: $label$handle",
                                        "contact",
                                        "",
                                        label,
                                        "",
                                        0,
                                        emptyList(),
                                        r?.id.orEmpty(),
                                        r?.senderName.orEmpty(),
                                        r?.text.orEmpty()
                                    )
                                    replyingToMessage = null
                                    showContactPickerDialog = false
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ChatGradientAvatar(name = label, size = 44.dp, photoUrl = user.photoUrl)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = label,
                                    fontFamily = PoppinsFamily,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "@${user.username}",
                                    fontFamily = PoppinsFamily,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showStarredScreen) {
        val starredList = remember(messages, currentUserId) {
            messages.filter { !it.deletedForEveryone && currentUserId in it.starredBy }
        }
        Dialog(
            onDismissRequest = { showStarredScreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                ) {
                    Surface(color = WePurple, contentColor = Color.White, shadowElevation = 4.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconButton(
                                onClick = { showStarredScreen = false },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                            }
                            Text(
                                text = strings.starredMessagesTitle,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (starredList.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            WeAppEmptyState(
                                icon = Icons.Filled.Star,
                                title = strings.starredMessagesTitle,
                                subtitle = strings.noStarredMessages
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(starredList, key = { "starred_${it.id}" }) { starredMsg ->
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.dp, WePurple.copy(alpha = 0.25f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            showStarredScreen = false
                                            val idx = timelineEntries.indexOfFirst {
                                                it is ChatTimelineEntry.MessageRow && it.message.id == starredMsg.id
                                            }
                                            if (idx >= 0) {
                                                scope.launch { listState.animateScrollToItem(idx) }
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${starredMsg.senderName} • ${formatMessageClock(starredMsg.createdAt)}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = WePurple,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = starredMsg.text,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                        }
                                        IconButton(
                                            onClick = { onToggleStar(starredMsg.id, true) },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Filled.Star, contentDescription = strings.unstarMessage, tint = WeGold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    forwardingMessage?.let { msg ->
        val blockedSet = remember(safetyList) {
            safetyList.filter { it.listType == "blocked" }.map { it.targetUserId }.toSet()
        }
        val filteredChats = remember(allChats, blockedSet, currentUserId) {
            allChats.filter { th ->
                th.isGroup || th.participantIds.none { it != currentUserId && it in blockedSet }
            }
        }
        val filteredUsers = remember(publicUsers, blockedSet) {
            publicUsers.filter { it.userId !in blockedSet }
        }
        MultiSelectForwardSheet(
            title = strings.forward,
            subtitle = msg.text.take(48),
            currentUserId = currentUserId,
            chats = filteredChats,
            publicUsers = filteredUsers,
            isSubmitting = "forward_multi_${msg.id}" in loadingActions,
            onDismiss = { forwardingMessage = null },
            onConfirmForward = { targetChatIds, targetUserIds ->
                onForwardMessageMulti(msg.id, targetChatIds, targetUserIds) {
                    forwardingMessage = null
                }
            }
        )
    }

    if (showProfileOptions && peerUserId.isNotBlank()) {
        ProfileOptionsPinkSheet(
            targetName = chatTitle,
            isBlocked = isPeerBlocked,
            isMuted = isPeerMuted,
            onDismiss = { showProfileOptions = false },
            onBlock = { onSetSafety(peerUserId, chatTitle, "blocked") },
            onUnblock = { onRemoveSafety(peerUserId, chatTitle) },
            onMuteToggle = {
                if (isPeerMuted) onRemoveSafety(peerUserId, chatTitle)
                else onSetSafety(peerUserId, chatTitle, "muted")
            },
            onReport = { showReportPeerDialog = true }
        )
    }

    if (showReportPeerDialog && peerUserId.isNotBlank()) {
        ReportContentDialog(
            title = "Report $chatTitle",
            onDismiss = { showReportPeerDialog = false },
            onSubmit = { reason, details ->
                onReportUser(peerUserId, reason, details)
                showReportPeerDialog = false
            }
        )
    }
}

@Composable
private fun ChatAttachOption(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(8.dp)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(26.dp)
            )
        }
        Text(
            text = label,
            fontFamily = PoppinsFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
