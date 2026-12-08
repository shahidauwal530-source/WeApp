package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ChatMessage
import com.example.data.ChatThread
import com.example.data.PrivateUser
import com.example.data.PublicUser
import com.example.localization.AppStrings
import com.example.ui.MainViewModel
import com.example.ui.UiState
import com.example.ui.components.WeAppAvatar
import com.example.ui.components.WeAppEmptyState
import com.example.ui.components.WeAppGradientButton
import com.example.ui.components.WeAppIconButton
import com.example.ui.components.WeAppOutlinedButton
import com.example.ui.components.WeAppTextButton
import com.example.ui.components.rememberButtonTapLoader
import com.example.ui.theme.*

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import com.example.data.SafetyListEntry
import com.example.ui.components.ChatMessageOptionsPinkSheet
import com.example.ui.components.ProfileOptionsPinkSheet
import com.example.ui.components.ShareTargetPickerPinkSheet

@OptIn(ExperimentalMaterial3Api::class)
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
        replyToMessageId: String,
        replyToSenderName: String,
        replyToText: String
    ) -> Unit,
    onToggleStarMessage: (chatId: String, messageId: String, currentlyStarred: Boolean) -> Unit = { _, _, _ -> },
    onDeleteMessage: (chatId: String, messageId: String, deleteForEveryone: Boolean) -> Unit = { _, _, _ -> },
    onForwardMessage: (chatId: String?, peerId: String?, peerName: String?, text: String, onDone: () -> Unit) -> Unit = { _, _, _, _, d -> d() },
    onSetSafety: (targetUserId: String, targetName: String, listType: String) -> Unit = { _, _, _ -> },
    onRemoveSafety: (targetUserId: String, targetName: String) -> Unit = { _, _ -> },
    onReportUser: (targetUserId: String, reason: String, details: String) -> Unit = { _, _, _ -> },
    onShowMessage: (String) -> Unit = {},
    onSetTyping: (chatId: String, typing: Boolean) -> Unit
) {
    val chats = (chatsState as? UiState.Success)?.data ?: emptyList()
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
            currentUserId = currentUser.userId,
            thread = activeThread,
            messages = activeMessages,
            allChats = chats,
            publicUsers = (publicUsersState as? UiState.Success)?.data ?: emptyList(),
            safetyList = safetyList,
            isSending = MainViewModel.ACTION_SEND_CHAT in loadingActions,
            strings = strings,
            onBack = {
                onSetTyping(activeChatId, false)
                onOpenChat(null)
            },
            onTypingChanged = { typing -> onSetTyping(activeChatId, typing) },
            onSend = { text, replyId, replySender, replyText ->
                onSendMessage(activeThread.id, activeThread.participantIds, text, replyId, replySender, replyText)
            },
            onToggleStar = { messageId, currentlyStarred ->
                onToggleStarMessage(activeThread.id, messageId, currentlyStarred)
            },
            onDeleteMessage = { messageId, deleteForEveryone ->
                onDeleteMessage(activeThread.id, messageId, deleteForEveryone)
            },
            onForwardMessage = onForwardMessage,
            onSetSafety = onSetSafety,
            onRemoveSafety = onRemoveSafety,
            onReportUser = onReportUser,
            onShowMessage = onShowMessage
        )
        return
    }

    var showNewChatDialog by remember { mutableStateOf(false) }
    var showNewGroupDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.chatsTitle,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WeAppOutlinedButton(
                    onClick = { showNewGroupDialog = true },
                    modifier = Modifier.testTag("new_group_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                ) {
                    Icon(
                        imageVector = Icons.Filled.GroupAdd,
                        contentDescription = "New Group",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Group", color = MaterialTheme.colorScheme.primary)
                }
                WeAppGradientButton(
                    text = strings.newChat,
                    icon = Icons.Filled.AddComment,
                    testTag = "new_chat_button",
                    onClick = { showNewChatDialog = true }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (chatsState) {
                is UiState.Loading -> {
                    item {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = WePurple)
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
                            val (threadLoading, handleThreadClick) = rememberButtonTapLoader(
                                isLoading = false,
                                autoTapLoading = true,
                                onClick = { onOpenChat(thread.id) }
                            )
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !threadLoading, onClick = handleThreadClick),
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    val peerId = if (thread.isGroup) "" else {
                                        thread.participantIds.firstOrNull { it != currentUser.userId }
                                            ?: if (thread.creatorId == currentUser.userId) thread.peerId else thread.creatorId
                                    }
                                    WeAppAvatar(
                                        name = threadTitle,
                                        size = 48.dp,
                                        photoUrl = userPhotoById[peerId].orEmpty()
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = threadTitle,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (thread.isGroup) {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                                    shape = RoundedCornerShape(999.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Filled.Groups,
                                                            contentDescription = "Group",
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(12.dp)
                                                        )
                                                        Text(
                                                            text = "${thread.participantIds.size}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.primary,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        Text(
                                            text = if (isOtherTyping) "$threadTitle ${strings.typingIndicator}" else thread.lastMessage.ifBlank { "Tap to chat" },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (isOtherTyping) WeEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (threadLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            color = MaterialTheme.colorScheme.primary,
                                            strokeWidth = 2.dp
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

    if (showNewChatDialog) {
        val creators = ((publicUsersState as? UiState.Success)?.data ?: emptyList())
            .filter { it.userId != currentUser.userId && it.userId !in blockedIds }

        AlertDialog(
            onDismissRequest = { showNewChatDialog = false },
            title = { Text(strings.newChat) },
            text = {
                if (creators.isEmpty()) {
                    Text("No other registered WeApp users found yet.")
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(creators, key = { it.userId }) { user ->
                            val startingChat = "start_chat_${user.userId}" in loadingActions
                            val (rowLoading, handleRowClick) = rememberButtonTapLoader(
                                isLoading = startingChat,
                                autoTapLoading = true,
                                onClick = {
                                    showNewChatDialog = false
                                    onStartChatWith(user.userId, user.displayName.ifBlank { user.username })
                                }
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !rowLoading, onClick = handleRowClick)
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                WeAppAvatar(
                                    name = user.displayName.ifBlank { user.username },
                                    size = 38.dp,
                                    photoUrl = user.photoUrl
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(user.displayName.ifBlank { user.username }, style = MaterialTheme.typography.titleMedium)
                                    Text("@${user.username} • ${user.city}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (rowLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        strokeWidth = 2.dp
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                WeAppTextButton(onClick = { showNewChatDialog = false }) { Text("Close") }
            }
        )
    }

    if (showNewGroupDialog) {
        val creators = ((publicUsersState as? UiState.Success)?.data ?: emptyList())
            .filter { it.userId != currentUser.userId && it.userId !in blockedIds }
        var groupName by remember { mutableStateOf("") }
        var selectedIds by remember { mutableStateOf(setOf<String>()) }
        val creatingGroup = MainViewModel.ACTION_CREATE_GROUP_CHAT in loadingActions

        AlertDialog(
            onDismissRequest = { showNewGroupDialog = false },
            title = { Text("Create Group Chat") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = groupName,
                        onValueChange = { groupName = it.take(60) },
                        label = { Text("Group Name") },
                        placeholder = { Text("e.g., Lagos Creators") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("group_name_input")
                    )
                    Text(
                        text = "Select Members (${selectedIds.size})",
                        style = MaterialTheme.typography.labelLarge
                    )
                    if (creators.isEmpty()) {
                        Text("No other registered WeApp users found yet.")
                    } else {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 220.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(creators, key = { it.userId }) { user ->
                                val isChecked = user.userId in selectedIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            selectedIds = if (isChecked) selectedIds - user.userId
                                            else selectedIds + user.userId
                                        }
                                        .padding(horizontal = 6.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            selectedIds = if (checked) selectedIds + user.userId
                                            else selectedIds - user.userId
                                        }
                                    )
                                    WeAppAvatar(
                                        name = user.displayName.ifBlank { user.username },
                                        size = 34.dp,
                                        photoUrl = user.photoUrl
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = user.displayName.ifBlank { user.username },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "@${user.username}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                WeAppGradientButton(
                    text = "Create Group",
                    enabled = groupName.trim().isNotEmpty() && selectedIds.isNotEmpty(),
                    isLoading = creatingGroup,
                    testTag = "create_group_confirm_button",
                    onClick = {
                        onCreateGroupChat(groupName.trim(), selectedIds.toList())
                        showNewGroupDialog = false
                    }
                )
            },
            dismissButton = {
                WeAppTextButton(onClick = { showNewGroupDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatDetailView(
    currentUserId: String,
    thread: ChatThread,
    messages: List<ChatMessage>,
    allChats: List<ChatThread>,
    publicUsers: List<PublicUser>,
    safetyList: List<SafetyListEntry>,
    isSending: Boolean = false,
    strings: AppStrings,
    onBack: () -> Unit,
    onTypingChanged: (Boolean) -> Unit,
    onSend: (text: String, replyToMessageId: String, replyToSenderName: String, replyToText: String) -> Unit,
    onToggleStar: (messageId: String, currentlyStarred: Boolean) -> Unit,
    onDeleteMessage: (messageId: String, deleteForEveryone: Boolean) -> Unit,
    onForwardMessage: (chatId: String?, peerId: String?, peerName: String?, text: String, onDone: () -> Unit) -> Unit,
    onSetSafety: (targetUserId: String, targetName: String, listType: String) -> Unit,
    onRemoveSafety: (targetUserId: String, targetName: String) -> Unit,
    onReportUser: (targetUserId: String, reason: String, details: String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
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
    val isPeerBlocked = safetyList.any { it.targetUserId == peerUserId && it.listType == "blocked" }
    val isPeerMuted = safetyList.any { it.targetUserId == peerUserId && it.listType == "muted" }

    val isPeerTyping = thread.typingUserIds.any { it != currentUserId }
    var draft by remember { mutableStateOf("") }
    var showStarredOnly by remember { mutableStateOf(false) }
    var replyingToMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var selectedMessageForMenu by remember { mutableStateOf<ChatMessage?>(null) }
    var forwardingMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var showProfileOptions by remember { mutableStateOf(false) }
    var showReportPeerDialog by remember { mutableStateOf(false) }

    val displayedMessages = remember(messages, showStarredOnly, currentUserId) {
        if (showStarredOnly) messages.filter { currentUserId in it.starredBy } else messages
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 4.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WeAppIconButton(onClick = onBack, modifier = Modifier.testTag("chat_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                val peerPhotoUrl = remember(peerUserId, publicUsers) {
                    if (peerUserId.isBlank()) "" else publicUsers.firstOrNull { it.userId == peerUserId }?.photoUrl.orEmpty()
                }
                WeAppAvatar(name = chatTitle, size = 38.dp, photoUrl = peerPhotoUrl)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = chatTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isPeerTyping) {
                        Text(
                            text = strings.typingIndicator,
                            style = MaterialTheme.typography.labelSmall,
                            color = WeEmerald
                        )
                    } else if (showStarredOnly) {
                        Text(
                            text = "Showing starred messages",
                            style = MaterialTheme.typography.labelSmall,
                            color = WePink
                        )
                    } else if (thread.isGroup) {
                        Text(
                            text = "${thread.participantIds.size} members",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                WeAppIconButton(
                    onClick = { showStarredOnly = !showStarredOnly },
                    modifier = Modifier.testTag("chat_filter_starred_button")
                ) {
                    Icon(
                        imageVector = if (showStarredOnly) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (showStarredOnly) "Show all messages" else "Show starred messages",
                        tint = WePink
                    )
                }
                if (!thread.isGroup && peerUserId.isNotBlank()) {
                    WeAppIconButton(
                        onClick = { showProfileOptions = true },
                        modifier = Modifier.testTag("chat_profile_options_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Profile Options",
                            tint = WePink
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(displayedMessages, key = { it.id }) { msg ->
                val isMine = msg.senderId == currentUserId
                val isStarred = currentUserId in msg.starredBy
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 285.dp)
                            .clip(
                                RoundedCornerShape(
                                    topStart = 18.dp,
                                    topEnd = 18.dp,
                                    bottomStart = if (isMine) 18.dp else 4.dp,
                                    bottomEnd = if (isMine) 4.dp else 18.dp
                                )
                            )
                            .background(
                                when {
                                    msg.deletedForEveryone -> androidx.compose.ui.graphics.SolidColor(
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                    )
                                    isMine -> WeBrandGradient
                                    else -> androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.surfaceVariant)
                                }
                            )
                            .combinedClickable(
                                onClick = {},
                                onLongClick = { selectedMessageForMenu = msg }
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("chat_message_bubble_${msg.id}")
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (!isMine && thread.isGroup && msg.senderName.isNotBlank()) {
                                Text(
                                    text = msg.senderName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (msg.replyToText.isNotBlank() && !msg.deletedForEveryone) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isMine) Color.Black.copy(alpha = 0.22f)
                                    else WePink.copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, WePink.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                        Text(
                                            text = msg.replyToSenderName.ifBlank { "Reply" },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isMine) WePinkLight else WePink
                                        )
                                        Text(
                                            text = msg.replyToText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (isMine) Color.White.copy(alpha = 0.9f)
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            Text(
                                text = msg.text,
                                color = when {
                                    msg.deletedForEveryone -> MaterialTheme.colorScheme.onSurfaceVariant
                                    isMine -> Color.White
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                fontStyle = if (msg.deletedForEveryone) FontStyle.Italic else FontStyle.Normal,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            if (isStarred && !msg.deletedForEveryone) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Star,
                                        contentDescription = "Starred message",
                                        tint = if (isMine) WeGold else WePink,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "Starred",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isMine) Color.White.copy(alpha = 0.85f) else WePink
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 6.dp) {
            Column(modifier = Modifier.fillMaxWidth()) {
                replyingToMessage?.let { reply ->
                    Surface(
                        color = WePink.copy(alpha = 0.10f),
                        border = BorderStroke(1.dp, WePink.copy(alpha = 0.30f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Replying to ${reply.senderName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = WePink,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = reply.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { replyingToMessage = null },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Cancel reply", tint = WePink)
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { newText ->
                            val wasBlank = draft.isBlank()
                            draft = newText.take(1000)
                            if (wasBlank && draft.isNotBlank()) onTypingChanged(true)
                            else if (!wasBlank && draft.isBlank()) onTypingChanged(false)
                        },
                        placeholder = { Text(strings.typeMessage) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_message_input"),
                        shape = RoundedCornerShape(20.dp),
                        maxLines = 3
                    )
                    WeAppIconButton(
                        onClick = {
                            if (draft.isNotBlank()) {
                                val r = replyingToMessage
                                onSend(
                                    draft,
                                    r?.id.orEmpty(),
                                    r?.senderName.orEmpty(),
                                    r?.text.orEmpty()
                                )
                                draft = ""
                                replyingToMessage = null
                            }
                        },
                        enabled = draft.isNotBlank(),
                        isLoading = isSending,
                        modifier = Modifier.testTag("chat_send_button")
                    ) {
                        Icon(Icons.Filled.Send, contentDescription = strings.send, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }

    selectedMessageForMenu?.let { msg ->
        val isMine = msg.senderId == currentUserId
        val isStarred = currentUserId in msg.starredBy
        ChatMessageOptionsPinkSheet(
            message = msg,
            isMine = isMine,
            isStarred = isStarred,
            onDismiss = { selectedMessageForMenu = null },
            onReply = { replyingToMessage = msg },
            onCopy = {
                clipboard.setText(AnnotatedString(msg.text))
                onShowMessage("Message copied")
            },
            onForward = { forwardingMessage = msg },
            onToggleStar = { onToggleStar(msg.id, isStarred) },
            onDeleteForMe = { onDeleteMessage(msg.id, false) },
            onDeleteForEveryone = { onDeleteMessage(msg.id, true) }
        )
    }

    forwardingMessage?.let { msg ->
        val blockedSet = remember(safetyList) {
            safetyList.filter { it.listType == "blocked" }.map { it.targetUserId }.toSet()
        }
        val filteredChats = remember(allChats, blockedSet, currentUserId) {
            allChats.filter { thread ->
                thread.isGroup || thread.participantIds.none { it != currentUserId && it in blockedSet }
            }
        }
        val filteredUsers = remember(publicUsers, blockedSet) {
            publicUsers.filter { it.userId !in blockedSet }
        }
        ShareTargetPickerPinkSheet(
            title = "Forward Message",
            subtitle = msg.text.take(48),
            currentUserId = currentUserId,
            chats = filteredChats,
            publicUsers = filteredUsers,
            onDismiss = { forwardingMessage = null },
            onSelectChat = { targetChatId ->
                onForwardMessage(targetChatId, null, null, msg.text) {}
            },
            onSelectUser = { peerId, peerName ->
                onForwardMessage(null, peerId, peerName, msg.text) {}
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
