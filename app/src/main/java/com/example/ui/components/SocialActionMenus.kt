package com.example.ui.components

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.theme.*

data class WeAppPinkMenuItem(
    val title: String,
    val subtitle: String = "",
    val icon: ImageVector,
    val isDestructive: Boolean = false,
    val isActive: Boolean = false,
    val testTag: String = "",
    val onClick: () -> Unit
)

@Composable
private fun pinkMenuContainerColor(): Color {
    val surface = MaterialTheme.colorScheme.surface
    return lerp(surface, WePink, 0.06f)
}

@Composable
private fun pinkMenuCardColor(isDestructive: Boolean, isActive: Boolean): Color {
    val surface = MaterialTheme.colorScheme.surface
    return when {
        isDestructive -> lerp(surface, WeRose, 0.08f)
        isActive -> lerp(surface, WePink, 0.14f)
        else -> lerp(surface, WePink, 0.04f)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeAppPinkMenuSheet(
    title: String,
    subtitle: String = "",
    headerIcon: ImageVector,
    items: List<WeAppPinkMenuItem>,
    onDismiss: () -> Unit
) {
    val sheetContainer = pinkMenuContainerColor()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = sheetContainer,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(44.dp)
                    .height(5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(WePink.copy(alpha = 0.65f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // WeApp Pink Header
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = WePink.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, WePink.copy(alpha = 0.30f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(listOf(WePink, WePinkLight))
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = headerIcon,
                            contentDescription = title,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = WePink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("pink_menu_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close menu",
                            tint = WePink
                        )
                    }
                }
            }

            // Action Cards
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items.forEach { item ->
                    val accent = if (item.isDestructive) WeRose else WePink
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = pinkMenuCardColor(item.isDestructive, item.isActive),
                        border = BorderStroke(
                            1.dp,
                            if (item.isActive || item.isDestructive) accent.copy(alpha = 0.35f)
                            else WePink.copy(alpha = 0.16f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .then(
                                if (item.testTag.isNotBlank()) Modifier.testTag(item.testTag)
                                else Modifier
                            )
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                onDismiss()
                                item.onClick()
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(accent.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = item.title,
                                    tint = accent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (item.isDestructive) WeRose else MaterialTheme.colorScheme.onSurface
                                )
                                if (item.subtitle.isNotBlank()) {
                                    Text(
                                        text = item.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (item.isActive) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "Active",
                                    tint = WePink,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.ChevronRight,
                                    contentDescription = null,
                                    tint = accent.copy(alpha = 0.65f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PostOptionsPinkSheet(
    post: Post,
    isSelf: Boolean,
    isSaved: Boolean,
    onDismiss: () -> Unit,
    onSaveToggle: () -> Unit,
    onEditCaption: () -> Unit,
    onDeletePost: () -> Unit,
    onCopyLink: () -> Unit,
    onShareToChat: () -> Unit,
    onShareToWhatsApp: () -> Unit,
    onHidePost: () -> Unit,
    onReportPost: () -> Unit
) {
    val items = buildList {
        add(
            WeAppPinkMenuItem(
                title = if (isSaved) "Unsave Post" else "Save Post",
                subtitle = if (isSaved) "Remove from your Saved collection" else "Save to view later in Profile",
                icon = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                isActive = isSaved,
                testTag = "post_option_save_${post.id}",
                onClick = onSaveToggle
            )
        )
        if (isSelf) {
            add(
                WeAppPinkMenuItem(
                    title = "Edit Caption",
                    subtitle = "Update your post text",
                    icon = Icons.Outlined.Edit,
                    testTag = "post_option_edit_${post.id}",
                    onClick = onEditCaption
                )
            )
            add(
                WeAppPinkMenuItem(
                    title = "Delete Post",
                    subtitle = "Permanently remove for everyone",
                    icon = Icons.Outlined.Delete,
                    isDestructive = true,
                    testTag = "post_option_delete_${post.id}",
                    onClick = onDeletePost
                )
            )
        }
        add(
            WeAppPinkMenuItem(
                title = "Copy Link",
                subtitle = "Copy post link to clipboard",
                icon = Icons.Outlined.Link,
                testTag = "post_option_copy_link_${post.id}",
                onClick = onCopyLink
            )
        )
        add(
            WeAppPinkMenuItem(
                title = "Share to Chat",
                subtitle = "Send directly to a WeApp chat or friend",
                icon = Icons.AutoMirrored.Filled.Send,
                testTag = "post_option_share_chat_${post.id}",
                onClick = onShareToChat
            )
        )
        add(
            WeAppPinkMenuItem(
                title = "Share to WhatsApp",
                subtitle = "Share post with contacts on WhatsApp",
                icon = Icons.Filled.Share,
                testTag = "post_option_share_whatsapp_${post.id}",
                onClick = onShareToWhatsApp
            )
        )
        add(
            WeAppPinkMenuItem(
                title = "Hide Post",
                subtitle = "See fewer posts like this in your feed",
                icon = Icons.Outlined.VisibilityOff,
                testTag = "post_option_hide_${post.id}",
                onClick = onHidePost
            )
        )
        if (!isSelf) {
            add(
                WeAppPinkMenuItem(
                    title = "Report Post",
                    subtitle = "Flag harmful or misleading content",
                    icon = Icons.Outlined.Flag,
                    isDestructive = true,
                    testTag = "post_option_report_${post.id}",
                    onClick = onReportPost
                )
            )
        }
    }

    WeAppPinkMenuSheet(
        title = "Post Options",
        subtitle = "Post by @${post.authorName}",
        headerIcon = Icons.Filled.AutoAwesome,
        items = items,
        onDismiss = onDismiss
    )
}

@Composable
fun ChatMessageOptionsPinkSheet(
    message: ChatMessage,
    isMine: Boolean,
    isStarred: Boolean,
    onDismiss: () -> Unit,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onForward: () -> Unit,
    onToggleStar: () -> Unit,
    onDeleteForMe: () -> Unit,
    onDeleteForEveryone: () -> Unit
) {
    val items = buildList {
        if (!message.deletedForEveryone) {
            add(
                WeAppPinkMenuItem(
                    title = "Reply",
                    subtitle = "Quote and reply to ${message.senderName}",
                    icon = Icons.AutoMirrored.Filled.Reply,
                    testTag = "msg_option_reply",
                    onClick = onReply
                )
            )
            add(
                WeAppPinkMenuItem(
                    title = "Copy",
                    subtitle = "Copy message text",
                    icon = Icons.Outlined.ContentCopy,
                    testTag = "msg_option_copy",
                    onClick = onCopy
                )
            )
            add(
                WeAppPinkMenuItem(
                    title = "Forward",
                    subtitle = "Send to another WeApp chat or user",
                    icon = Icons.AutoMirrored.Filled.Forward,
                    testTag = "msg_option_forward",
                    onClick = onForward
                )
            )
            add(
                WeAppPinkMenuItem(
                    title = if (isStarred) "Unstar Message" else "Star / Save Message",
                    subtitle = if (isStarred) "Remove star mark" else "Highlight this message as important",
                    icon = if (isStarred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    isActive = isStarred,
                    testTag = "msg_option_star",
                    onClick = onToggleStar
                )
            )
        }
        add(
            WeAppPinkMenuItem(
                title = "Delete for Me",
                subtitle = "Remove this message from your view only",
                icon = Icons.Outlined.DeleteOutline,
                isDestructive = true,
                testTag = "msg_option_delete_me",
                onClick = onDeleteForMe
            )
        )
        if (isMine && !message.deletedForEveryone) {
            add(
                WeAppPinkMenuItem(
                    title = "Delete for Everyone",
                    subtitle = "Delete this message for all participants",
                    icon = Icons.Filled.DeleteForever,
                    isDestructive = true,
                    testTag = "msg_option_delete_everyone",
                    onClick = onDeleteForEveryone
                )
            )
        }
    }

    WeAppPinkMenuSheet(
        title = "Message Options",
        subtitle = if (message.deletedForEveryone) "Deleted message" else message.text.take(48),
        headerIcon = Icons.Filled.ChatBubble,
        items = items,
        onDismiss = onDismiss
    )
}

@Composable
fun ProfileOptionsPinkSheet(
    targetName: String,
    isBlocked: Boolean,
    isMuted: Boolean,
    onDismiss: () -> Unit,
    onBlock: () -> Unit,
    onUnblock: () -> Unit,
    onMuteToggle: () -> Unit,
    onReport: () -> Unit
) {
    val items = buildList {
        if (isBlocked) {
            add(
                WeAppPinkMenuItem(
                    title = "Unblock User",
                    subtitle = "Allow $targetName to interact with you again",
                    icon = Icons.Outlined.CheckCircle,
                    isActive = true,
                    testTag = "profile_option_unblock",
                    onClick = onUnblock
                )
            )
        } else {
            add(
                WeAppPinkMenuItem(
                    title = "Block User",
                    subtitle = "Hide posts and stop messages from $targetName",
                    icon = Icons.Outlined.Block,
                    isDestructive = true,
                    testTag = "profile_option_block",
                    onClick = onBlock
                )
            )
        }
        add(
            WeAppPinkMenuItem(
                title = if (isMuted) "Unmute User" else "Mute User",
                subtitle = if (isMuted) "Show $targetName's posts again" else "Hide $targetName's posts without blocking",
                icon = if (isMuted) Icons.Outlined.VolumeUp else Icons.Outlined.VolumeOff,
                isActive = isMuted,
                testTag = "profile_option_mute",
                onClick = onMuteToggle
            )
        )
        add(
            WeAppPinkMenuItem(
                title = "Report User",
                subtitle = "Report spam, harassment, or fake profile",
                icon = Icons.Outlined.Flag,
                isDestructive = true,
                testTag = "profile_option_report",
                onClick = onReport
            )
        )
    }

    WeAppPinkMenuSheet(
        title = "Profile Options",
        subtitle = targetName,
        headerIcon = Icons.Filled.ManageAccounts,
        items = items,
        onDismiss = onDismiss
    )
}

@Composable
fun CommentOptionsPinkSheet(
    comment: Comment,
    isLiked: Boolean,
    canDelete: Boolean,
    isSelfComment: Boolean,
    onDismiss: () -> Unit,
    onToggleLike: () -> Unit,
    onDeleteComment: () -> Unit,
    onReportComment: () -> Unit
) {
    val items = buildList {
        add(
            WeAppPinkMenuItem(
                title = if (isLiked) "Unlike Comment" else "Like Comment",
                subtitle = "${comment.likesCount} likes",
                icon = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                isActive = isLiked,
                testTag = "comment_option_like_${comment.id}",
                onClick = onToggleLike
            )
        )
        if (canDelete) {
            add(
                WeAppPinkMenuItem(
                    title = "Delete Comment",
                    subtitle = "Remove this comment permanently",
                    icon = Icons.Outlined.Delete,
                    isDestructive = true,
                    testTag = "comment_option_delete_${comment.id}",
                    onClick = onDeleteComment
                )
            )
        }
        if (!isSelfComment) {
            add(
                WeAppPinkMenuItem(
                    title = "Report Comment",
                    subtitle = "Report abusive or spam comment",
                    icon = Icons.Outlined.Flag,
                    isDestructive = true,
                    testTag = "comment_option_report_${comment.id}",
                    onClick = onReportComment
                )
            )
        }
    }

    WeAppPinkMenuSheet(
        title = "Comment Options",
        subtitle = "${comment.authorName}: ${comment.text.take(40)}",
        headerIcon = Icons.Filled.Forum,
        items = items,
        onDismiss = onDismiss
    )
}

@Composable
fun EditPostCaptionDialog(
    initialCaption: String,
    isLoading: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var caption by remember(initialCaption) { mutableStateOf(initialCaption) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = pinkMenuContainerColor(),
        icon = {
            Icon(Icons.Outlined.Edit, contentDescription = null, tint = WePink)
        },
        title = {
            Text(
                text = "Edit Caption",
                color = WePink,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            OutlinedTextField(
                value = caption,
                onValueChange = { caption = it.take(5000) },
                placeholder = { Text("Write updated caption...") },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_post_caption_input")
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(caption.trim()) },
                enabled = !isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = WePink),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_edit_caption_button")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Save Changes", color = Color.White)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel", color = WePink)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareTargetPickerPinkSheet(
    title: String,
    subtitle: String,
    currentUserId: String,
    chats: List<ChatThread>,
    publicUsers: List<PublicUser>,
    onDismiss: () -> Unit,
    onSelectChat: (chatId: String) -> Unit,
    onSelectUser: (peerId: String, peerName: String) -> Unit
) {
    var search by remember { mutableStateOf("") }
    val filteredChats = remember(chats, search) {
        if (search.isBlank()) chats
        else chats.filter {
            val label = if (it.isGroup) it.groupName else if (it.creatorId == currentUserId) it.peerName else it.creatorName
            label.contains(search, ignoreCase = true)
        }
    }
    val filteredUsers = remember(publicUsers, search, currentUserId) {
        publicUsers.filter { u ->
            u.userId != currentUserId &&
                (search.isBlank() ||
                    u.displayName.contains(search, ignoreCase = true) ||
                    u.username.contains(search, ignoreCase = true))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = pinkMenuContainerColor(),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(44.dp)
                    .height(5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(WePink.copy(alpha = 0.65f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = WePink
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = WePink)
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it.take(50) },
                placeholder = { Text("Search chats or friends...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = WePink) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("share_target_search_input")
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (filteredChats.isNotEmpty()) {
                    item {
                        Text(
                            text = "Recent Chats",
                            style = MaterialTheme.typography.labelLarge,
                            color = WePink,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    items(filteredChats, key = { "chat_${it.id}" }) { thread ->
                        val label = if (thread.isGroup) {
                            thread.groupName.ifBlank { "Group Chat" }
                        } else if (thread.creatorId == currentUserId) {
                            thread.peerName
                        } else {
                            thread.creatorName
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = pinkMenuCardColor(isDestructive = false, isActive = false),
                            border = BorderStroke(1.dp, WePink.copy(alpha = 0.2f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onDismiss()
                                    onSelectChat(thread.id)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                WeAppAvatar(name = label, size = 38.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = thread.lastMessage.ifBlank { "Open conversation" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = WePink, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (filteredUsers.isNotEmpty()) {
                    item {
                        Text(
                            text = "People on WeApp",
                            style = MaterialTheme.typography.labelLarge,
                            color = WePink,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(filteredUsers, key = { "user_${it.userId}" }) { user ->
                        val label = user.displayName.ifBlank { user.username }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = pinkMenuCardColor(isDestructive = false, isActive = false),
                            border = BorderStroke(1.dp, WePink.copy(alpha = 0.2f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onDismiss()
                                    onSelectUser(user.userId, label)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                WeAppAvatar(name = label, size = 38.dp, photoUrl = user.photoUrl)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text("@${user.username} • ${user.city}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = WePink, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (filteredChats.isEmpty() && filteredUsers.isEmpty()) {
                    item {
                        Text(
                            text = "No matching chats or users found.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PublicUserProfilePinkSheet(
    userId: String,
    displayName: String,
    username: String,
    bio: String,
    city: String,
    countryFlag: String,
    photoUrl: String,
    followersCount: Long,
    isSelf: Boolean,
    isFollowing: Boolean,
    isBlocked: Boolean,
    isMuted: Boolean,
    onDismiss: () -> Unit,
    onToggleFollow: () -> Unit,
    onMessage: () -> Unit,
    onBlock: () -> Unit,
    onUnblock: () -> Unit,
    onMuteToggle: () -> Unit,
    onReport: () -> Unit
) {
    var showProfileOptions by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = pinkMenuContainerColor(),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(44.dp)
                    .height(5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(WePink.copy(alpha = 0.65f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                WeAppAvatar(name = displayName, size = 56.dp, highlightBorder = true, photoUrl = photoUrl)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    if (username.isNotBlank()) {
                        Text(
                            text = "@$username • $countryFlag $city",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "$countryFlag $city",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (followersCount > 0L) {
                        Text(
                            text = "$followersCount followers",
                            style = MaterialTheme.typography.labelSmall,
                            color = WePink,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                if (!isSelf) {
                    IconButton(
                        onClick = { showProfileOptions = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("user_sheet_options_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Profile Options",
                            tint = WePink
                        )
                    }
                }
            }

            if (bio.isNotBlank()) {
                Text(
                    text = bio,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (!isSelf) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onToggleFollow,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isFollowing) WeEmerald else WePink
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("user_sheet_follow_button")
                    ) {
                        Icon(
                            imageVector = if (isFollowing) Icons.Filled.Check else Icons.Filled.PersonAdd,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (isFollowing) "Following" else "Follow", color = Color.White)
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onMessage()
                        },
                        enabled = !isBlocked,
                        border = BorderStroke(1.dp, WePink),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("user_sheet_message_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ChatBubbleOutline,
                            contentDescription = null,
                            tint = WePink,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Message", color = WePink)
                    }
                }

                // Quick Profile Safety Actions Pill
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = WePink.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, WePink.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { showProfileOptions = true }
                        .testTag("user_sheet_open_pink_options")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Shield, contentDescription = null, tint = WePink, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Profile Options (Block, Unblock, Mute, Report)",
                                style = MaterialTheme.typography.labelLarge,
                                color = WePink,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = WePink)
                    }
                }
            }
        }
    }

    if (showProfileOptions) {
        ProfileOptionsPinkSheet(
            targetName = displayName,
            isBlocked = isBlocked,
            isMuted = isMuted,
            onDismiss = { showProfileOptions = false },
            onBlock = {
                onBlock()
                onDismiss()
            },
            onUnblock = {
                onUnblock()
                onDismiss()
            },
            onMuteToggle = {
                onMuteToggle()
                onDismiss()
            },
            onReport = {
                onReport()
            }
        )
    }
}

fun sharePostToWhatsApp(context: Context, post: Post) {
    val shareText = buildString {
        append("${post.authorName} on WeApp")
        if (post.content.isNotBlank()) {
            append(":\n\"${post.content}\"")
        }
        append("\nhttps://weapp-ynwd.onrender.com/post/${post.id}")
    }
    val whatsappIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        setPackage("com.whatsapp")
        putExtra(Intent.EXTRA_TEXT, shareText)
    }
    runCatching {
        context.startActivity(whatsappIntent)
    }.onFailure {
        val fallback = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        runCatching {
            context.startActivity(Intent.createChooser(fallback, "Share via WhatsApp"))
        }
    }
}
