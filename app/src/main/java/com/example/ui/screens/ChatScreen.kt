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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    currentUser: PrivateUser,
    chatsState: UiState<List<ChatThread>>,
    publicUsersState: UiState<List<PublicUser>>,
    activeChatId: String?,
    activeMessages: List<ChatMessage>,
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onOpenChat: (String?) -> Unit,
    onStartChatWith: (peerId: String, peerName: String) -> Unit,
    onCreateGroupChat: (groupName: String, participantIds: List<String>) -> Unit,
    onSendMessage: (chatId: String, participantIds: List<String>, text: String) -> Unit,
    onSetTyping: (chatId: String, typing: Boolean) -> Unit
) {
    val chats = (chatsState as? UiState.Success)?.data ?: emptyList()
    val activeThread = chats.firstOrNull { it.id == activeChatId }

    if (activeChatId != null && activeThread != null) {
        BackHandler {
            onSetTyping(activeChatId, false)
            onOpenChat(null)
        }
        ChatDetailView(
            currentUserId = currentUser.userId,
            thread = activeThread,
            messages = activeMessages,
            isSending = MainViewModel.ACTION_SEND_CHAT in loadingActions,
            strings = strings,
            onBack = {
                onSetTyping(activeChatId, false)
                onOpenChat(null)
            },
            onTypingChanged = { typing -> onSetTyping(activeChatId, typing) },
            onSend = { text -> onSendMessage(activeThread.id, activeThread.participantIds, text) }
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
                                    WeAppAvatar(name = threadTitle, size = 48.dp)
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
            .filter { it.userId != currentUser.userId }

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
                                WeAppAvatar(name = user.displayName.ifBlank { user.username }, size = 38.dp)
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
            .filter { it.userId != currentUser.userId }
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
                                    WeAppAvatar(name = user.displayName.ifBlank { user.username }, size = 34.dp)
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

@Composable
private fun ChatDetailView(
    currentUserId: String,
    thread: ChatThread,
    messages: List<ChatMessage>,
    isSending: Boolean = false,
    strings: AppStrings,
    onBack: () -> Unit,
    onTypingChanged: (Boolean) -> Unit,
    onSend: (String) -> Unit
) {
    val chatTitle = if (thread.isGroup) {
        thread.groupName.ifBlank { "Group Chat" }
    } else if (thread.creatorId == currentUserId) {
        thread.peerName
    } else {
        thread.creatorName
    }
    val isPeerTyping = thread.typingUserIds.any { it != currentUserId }
    var draft by remember { mutableStateOf("") }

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
                WeAppAvatar(name = chatTitle, size = 38.dp)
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
                    } else if (thread.isGroup) {
                        Text(
                            text = "${thread.participantIds.size} members",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
            items(messages, key = { it.id }) { msg ->
                val isMine = msg.senderId == currentUserId
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 280.dp)
                            .clip(
                                RoundedCornerShape(
                                    topStart = 18.dp,
                                    topEnd = 18.dp,
                                    bottomStart = if (isMine) 18.dp else 4.dp,
                                    bottomEnd = if (isMine) 4.dp else 18.dp
                                )
                            )
                            .background(
                                if (isMine) WeBrandGradient
                                else androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.surfaceVariant)
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (!isMine && thread.isGroup && msg.senderName.isNotBlank()) {
                                Text(
                                    text = msg.senderName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = msg.text,
                                color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }
            }
        }

        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 6.dp) {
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
                            onSend(draft)
                            draft = ""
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
