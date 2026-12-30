package com.example.ui.components

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.localization.AppStrings
import com.example.localization.stringsFor
import com.example.ui.theme.*
import java.text.DateFormat
import java.util.Date

val WEAPP_REACTION_EMOJIS = listOf("❤️", "😂", "😮", "😢", "👍", "🙏")
const val CHAT_EDIT_WINDOW_MS = 15L * 60L * 1000L

fun canEditChatMessage(
    message: ChatMessage,
    currentUserId: String,
    nowMs: Long = System.currentTimeMillis()
): Boolean {
    if (message.senderId != currentUserId) return false
    if (message.deletedForEveryone) return false
    if (message.messageType != "text") return false
    val createdAt = message.createdAt ?: 0L
    if (createdAt <= 0L) return false
    return (nowMs - createdAt) in 0L..CHAT_EDIT_WINDOW_MS
}

fun canSaveMessageMediaToPhone(message: ChatMessage): Boolean {
    if (message.deletedForEveryone) return false
    if (message.mediaUrl.isBlank()) return false
    return message.messageType in listOf("image", "video", "audio", "document")
}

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
        isActive -> lerp(surface, WePurple, 0.14f)
        else -> lerp(surface, WePurple, 0.04f)
    }
}

@Composable
fun EmojiReactionBar(
    selectedEmoji: String?,
    onSelectEmoji: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = WePurple.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, WePurple.copy(alpha = 0.25f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            WEAPP_REACTION_EMOJIS.forEach { emoji ->
                val isSelected = selectedEmoji == emoji
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (isSelected) WePink.copy(alpha = 0.20f)
                            else Color.Transparent
                        )
                        .then(
                            if (isSelected) Modifier.border(1.5.dp, WePink, CircleShape)
                            else Modifier
                        )
                        .clickable { onSelectEmoji(emoji) }
                        .testTag("reaction_emoji_$emoji"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = emoji,
                        fontSize = 22.sp
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeAppPinkMenuSheet(
    title: String,
    subtitle: String = "",
    headerIcon: ImageVector,
    items: List<WeAppPinkMenuItem>,
    selectedReaction: String? = null,
    showReactionBar: Boolean = false,
    onSelectReaction: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sheetContainer = pinkMenuContainerColor()
    val scrollState = rememberScrollState()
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
                    .background(WePurple.copy(alpha = 0.65f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (showReactionBar && onSelectReaction != null) {
                EmojiReactionBar(
                    selectedEmoji = selectedReaction,
                    onSelectEmoji = { emoji ->
                        onDismiss()
                        onSelectReaction(emoji)
                    }
                )
            }

            // WeApp Pink Header
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = WePurple.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, WePurple.copy(alpha = 0.30f)),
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
                                Brush.linearGradient(listOf(WePurple, WePink))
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
                            color = WePurple,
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
                            tint = WePurple
                        )
                    }
                }
            }

            // Action Cards
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items.forEach { item ->
                    val accent = if (item.isDestructive) WeRose else WePurple
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = pinkMenuCardColor(item.isDestructive, item.isActive),
                        border = BorderStroke(
                            1.dp,
                            if (item.isActive || item.isDestructive) accent.copy(alpha = 0.35f)
                            else WePurple.copy(alpha = 0.16f)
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
                                    tint = WePurple,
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
    s: AppStrings = stringsFor("en"),
    onDismiss: () -> Unit,
    onCopyCaption: () -> Unit = {},
    onSaveToggle: () -> Unit,
    onEditCaption: () -> Unit,
    onDeletePost: () -> Unit,
    onShareToChat: () -> Unit,
    onShareOutsideWeApp: () -> Unit = {},
    onHidePost: () -> Unit,
    onReportPost: () -> Unit,
    onBlockUser: () -> Unit = {}
) {
    val items = buildList {
        if (post.content.isNotBlank()) {
            add(
                WeAppPinkMenuItem(
                    title = s.copyCaption,
                    subtitle = post.content.take(44),
                    icon = Icons.Outlined.ContentCopy,
                    testTag = "post_option_copy_caption_${post.id}",
                    onClick = onCopyCaption
                )
            )
        }
        add(
            WeAppPinkMenuItem(
                title = if (isSaved) s.unsave else s.save,
                subtitle = if (isSaved) "Remove from Saved collection" else "Save post to Profile",
                icon = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                isActive = isSaved,
                testTag = "post_option_save_${post.id}",
                onClick = onSaveToggle
            )
        )
        add(
            WeAppPinkMenuItem(
                title = s.shareToChat,
                subtitle = "Send to a WeApp chat or friend",
                icon = Icons.AutoMirrored.Filled.Send,
                testTag = "post_option_share_chat_${post.id}",
                onClick = onShareToChat
            )
        )
        add(
            WeAppPinkMenuItem(
                title = s.shareOutsideWeApp,
                subtitle = "Open Android share sheet",
                icon = Icons.Filled.Share,
                testTag = "post_option_share_external_${post.id}",
                onClick = onShareOutsideWeApp
            )
        )
        if (isSelf) {
            add(
                WeAppPinkMenuItem(
                    title = s.editPost,
                    subtitle = "Update your post caption",
                    icon = Icons.Outlined.Edit,
                    testTag = "post_option_edit_${post.id}",
                    onClick = onEditCaption
                )
            )
            add(
                WeAppPinkMenuItem(
                    title = s.deletePost,
                    subtitle = "Remove post for everyone",
                    icon = Icons.Outlined.Delete,
                    isDestructive = true,
                    testTag = "post_option_delete_${post.id}",
                    onClick = onDeletePost
                )
            )
        } else {
            add(
                WeAppPinkMenuItem(
                    title = s.hidePost,
                    subtitle = "See fewer posts like this",
                    icon = Icons.Outlined.VisibilityOff,
                    testTag = "post_option_hide_${post.id}",
                    onClick = onHidePost
                )
            )
            add(
                WeAppPinkMenuItem(
                    title = s.report,
                    subtitle = "Flag harmful or misleading post",
                    icon = Icons.Outlined.Flag,
                    isDestructive = true,
                    testTag = "post_option_report_${post.id}",
                    onClick = onReportPost
                )
            )
            add(
                WeAppPinkMenuItem(
                    title = s.blockUser,
                    subtitle = "Block @${post.authorName}",
                    icon = Icons.Outlined.Block,
                    isDestructive = true,
                    testTag = "post_option_block_${post.id}",
                    onClick = onBlockUser
                )
            )
        }
    }

    WeAppPinkMenuSheet(
        title = "Post Options",
        subtitle = "@${post.authorName}",
        headerIcon = Icons.Filled.AutoAwesome,
        items = items,
        onDismiss = onDismiss
    )
}

@Composable
fun ReelOptionsPinkSheet(
    reel: VideoReel,
    isSelf: Boolean,
    isSaved: Boolean,
    s: AppStrings = stringsFor("en"),
    onDismiss: () -> Unit,
    onCopyCaption: () -> Unit,
    onSaveToggle: () -> Unit,
    onShareToChat: () -> Unit,
    onShareOutsideWeApp: () -> Unit,
    onDownloadReel: () -> Unit,
    onEditCaption: () -> Unit,
    onDeleteReel: () -> Unit,
    onNotInterested: () -> Unit,
    onReportReel: () -> Unit,
    onBlockUser: () -> Unit
) {
    val captionText = reel.caption.ifBlank { reel.title }
    val items = buildList {
        if (captionText.isNotBlank()) {
            add(
                WeAppPinkMenuItem(
                    title = s.copyCaption,
                    subtitle = captionText.take(44),
                    icon = Icons.Outlined.ContentCopy,
                    testTag = "reel_option_copy_caption_${reel.id}",
                    onClick = onCopyCaption
                )
            )
        }
        add(
            WeAppPinkMenuItem(
                title = if (isSaved) s.unsave else s.save,
                subtitle = if (isSaved) "Remove from Saved Reels" else "Save reel to view later",
                icon = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                isActive = isSaved,
                testTag = "reel_option_save_${reel.id}",
                onClick = onSaveToggle
            )
        )
        add(
            WeAppPinkMenuItem(
                title = s.shareToChat,
                subtitle = "Send reel to a WeApp chat or group",
                icon = Icons.AutoMirrored.Filled.Send,
                testTag = "reel_option_share_chat_${reel.id}",
                onClick = onShareToChat
            )
        )
        add(
            WeAppPinkMenuItem(
                title = s.shareOutsideWeApp,
                subtitle = "Share reel link outside WeApp",
                icon = Icons.Filled.Share,
                testTag = "reel_option_share_external_${reel.id}",
                onClick = onShareOutsideWeApp
            )
        )
        if (reel.allowDownload && !reel.videoUrl.isNullOrBlank()) {
            add(
                WeAppPinkMenuItem(
                    title = s.download,
                    subtitle = s.saveToPhone,
                    icon = Icons.Outlined.Download,
                    testTag = "reel_option_download_${reel.id}",
                    onClick = onDownloadReel
                )
            )
        }
        if (isSelf) {
            add(
                WeAppPinkMenuItem(
                    title = s.editCaption,
                    subtitle = "Update your reel caption",
                    icon = Icons.Outlined.Edit,
                    testTag = "reel_option_edit_${reel.id}",
                    onClick = onEditCaption
                )
            )
            add(
                WeAppPinkMenuItem(
                    title = s.deleteReel,
                    subtitle = "Remove reel permanently",
                    icon = Icons.Outlined.Delete,
                    isDestructive = true,
                    testTag = "reel_option_delete_${reel.id}",
                    onClick = onDeleteReel
                )
            )
        } else {
            add(
                WeAppPinkMenuItem(
                    title = s.notInterested,
                    subtitle = "Show fewer reels like this",
                    icon = Icons.Outlined.VisibilityOff,
                    testTag = "reel_option_hide_${reel.id}",
                    onClick = onNotInterested
                )
            )
            add(
                WeAppPinkMenuItem(
                    title = s.report,
                    subtitle = "Report inappropriate or spam reel",
                    icon = Icons.Outlined.Flag,
                    isDestructive = true,
                    testTag = "reel_option_report_${reel.id}",
                    onClick = onReportReel
                )
            )
            add(
                WeAppPinkMenuItem(
                    title = s.blockUser,
                    subtitle = "Block @${reel.authorName}",
                    icon = Icons.Outlined.Block,
                    isDestructive = true,
                    testTag = "reel_option_block_${reel.id}",
                    onClick = onBlockUser
                )
            )
        }
    }

    WeAppPinkMenuSheet(
        title = "Reel Options",
        subtitle = "@${reel.authorName} • ${reel.title.take(32)}",
        headerIcon = Icons.Filled.PlayCircle,
        items = items,
        onDismiss = onDismiss
    )
}

@Composable
fun ChatMessageOptionsPinkSheet(
    message: ChatMessage,
    currentUserId: String,
    isMine: Boolean,
    isStarred: Boolean,
    isPinned: Boolean = false,
    s: AppStrings = stringsFor("en"),
    onDismiss: () -> Unit,
    onReact: (String) -> Unit = {},
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onForward: () -> Unit,
    onTogglePin: () -> Unit = {},
    onToggleStar: () -> Unit,
    onEdit: () -> Unit = {},
    onSaveToPhone: () -> Unit = {},
    onDeleteForMe: () -> Unit,
    onDeleteForEveryone: () -> Unit,
    onReport: () -> Unit = {},
    onMessageInfo: () -> Unit = {}
) {
    val myReaction = message.reactions.firstOrNull { it.userId == currentUserId }?.emoji
    val allowEdit = canEditChatMessage(message, currentUserId)
    val allowCopy = !message.deletedForEveryone && message.messageType == "text" && message.text.isNotBlank()
    val allowSaveMedia = canSaveMessageMediaToPhone(message)

    val items = buildList {
        if (!message.deletedForEveryone) {
            add(
                WeAppPinkMenuItem(
                    title = s.reply,
                    subtitle = message.senderName,
                    icon = Icons.AutoMirrored.Filled.Reply,
                    testTag = "msg_option_reply",
                    onClick = onReply
                )
            )
            if (allowCopy) {
                add(
                    WeAppPinkMenuItem(
                        title = s.copy,
                        subtitle = message.text.take(40),
                        icon = Icons.Outlined.ContentCopy,
                        testTag = "msg_option_copy",
                        onClick = onCopy
                    )
                )
            }
            add(
                WeAppPinkMenuItem(
                    title = s.forward,
                    subtitle = "Select one or more chats",
                    icon = Icons.AutoMirrored.Filled.Forward,
                    testTag = "msg_option_forward",
                    onClick = onForward
                )
            )
            add(
                WeAppPinkMenuItem(
                    title = if (isPinned) s.unpinMessage else s.pinMessage,
                    subtitle = if (isPinned) "Remove from top of chat" else "Pin at top of this chat",
                    icon = if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    isActive = isPinned,
                    testTag = "msg_option_pin",
                    onClick = onTogglePin
                )
            )
            add(
                WeAppPinkMenuItem(
                    title = if (isStarred) s.unstarMessage else s.starMessage,
                    subtitle = if (isStarred) "Remove from Starred Messages" else "Save to Starred Messages",
                    icon = if (isStarred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    isActive = isStarred,
                    testTag = "msg_option_star",
                    onClick = onToggleStar
                )
            )
            if (allowEdit) {
                add(
                    WeAppPinkMenuItem(
                        title = s.edit,
                        subtitle = "Available within 15 minutes",
                        icon = Icons.Outlined.Edit,
                        testTag = "msg_option_edit",
                        onClick = onEdit
                    )
                )
            }
            if (allowSaveMedia) {
                add(
                    WeAppPinkMenuItem(
                        title = s.saveToPhone,
                        subtitle = message.fileName.ifBlank { message.messageType.replaceFirstChar { it.uppercase() } },
                        icon = Icons.Outlined.Download,
                        testTag = "msg_option_save_phone",
                        onClick = onSaveToPhone
                    )
                )
            }
        }
        add(
            WeAppPinkMenuItem(
                title = s.messageInfo,
                subtitle = "${s.sentTimeLabel}, ${s.deliveredTimeLabel}, ${s.readTimeLabel}",
                icon = Icons.Outlined.Info,
                testTag = "msg_option_info",
                onClick = onMessageInfo
            )
        )
        add(
            WeAppPinkMenuItem(
                title = s.deleteForMe,
                subtitle = "Hide from your chat view",
                icon = Icons.Outlined.DeleteOutline,
                isDestructive = true,
                testTag = "msg_option_delete_me",
                onClick = onDeleteForMe
            )
        )
        if (isMine && !message.deletedForEveryone) {
            add(
                WeAppPinkMenuItem(
                    title = s.deleteForEveryone,
                    subtitle = "Remove for all participants",
                    icon = Icons.Filled.DeleteForever,
                    isDestructive = true,
                    testTag = "msg_option_delete_everyone",
                    onClick = onDeleteForEveryone
                )
            )
        }
        if (!isMine) {
            add(
                WeAppPinkMenuItem(
                    title = s.report,
                    subtitle = "Flag message for moderation",
                    icon = Icons.Outlined.Flag,
                    isDestructive = true,
                    testTag = "msg_option_report",
                    onClick = onReport
                )
            )
        }
    }

    WeAppPinkMenuSheet(
        title = "Message Options",
        subtitle = if (message.deletedForEveryone) s.deletedMessageText else message.text.take(48),
        headerIcon = Icons.Filled.ChatBubble,
        items = items,
        selectedReaction = myReaction,
        showReactionBar = !message.deletedForEveryone,
        onSelectReaction = onReact,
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
    currentUserId: String = "",
    isLiked: Boolean,
    canDelete: Boolean,
    isSelfComment: Boolean,
    s: AppStrings = stringsFor("en"),
    onDismiss: () -> Unit,
    onReply: () -> Unit = {},
    onCopyComment: () -> Unit = {},
    onReact: (String) -> Unit = {},
    onToggleLike: () -> Unit,
    onEditComment: () -> Unit = {},
    onDeleteComment: () -> Unit,
    onReportComment: () -> Unit,
    onBlockUser: () -> Unit = {}
) {
    val myReaction = comment.reactions.firstOrNull { it.userId == currentUserId }?.emoji
    val items = buildList {
        add(
            WeAppPinkMenuItem(
                title = s.reply,
                subtitle = "@${comment.authorName}",
                icon = Icons.AutoMirrored.Filled.Reply,
                testTag = "comment_option_reply_${comment.id}",
                onClick = onReply
            )
        )
        add(
            WeAppPinkMenuItem(
                title = s.copyComment,
                subtitle = comment.text.take(40),
                icon = Icons.Outlined.ContentCopy,
                testTag = "comment_option_copy_${comment.id}",
                onClick = onCopyComment
            )
        )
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
        if (isSelfComment) {
            add(
                WeAppPinkMenuItem(
                    title = s.editComment,
                    subtitle = "Update your comment",
                    icon = Icons.Outlined.Edit,
                    testTag = "comment_option_edit_${comment.id}",
                    onClick = onEditComment
                )
            )
        }
        if (canDelete) {
            add(
                WeAppPinkMenuItem(
                    title = s.deleteComment,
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
                    title = s.report,
                    subtitle = "Report abusive or spam comment",
                    icon = Icons.Outlined.Flag,
                    isDestructive = true,
                    testTag = "comment_option_report_${comment.id}",
                    onClick = onReportComment
                )
            )
            add(
                WeAppPinkMenuItem(
                    title = s.blockUser,
                    subtitle = "Block @${comment.authorName}",
                    icon = Icons.Outlined.Block,
                    isDestructive = true,
                    testTag = "comment_option_block_${comment.id}",
                    onClick = onBlockUser
                )
            )
        }
    }

    WeAppPinkMenuSheet(
        title = "Comment Options",
        subtitle = "${comment.authorName}: ${comment.text.take(40)}",
        headerIcon = Icons.Filled.Forum,
        items = items,
        selectedReaction = myReaction,
        showReactionBar = true,
        onSelectReaction = onReact,
        onDismiss = onDismiss
    )
}

@Composable
fun ConfirmActionDialog(
    title: String,
    message: String,
    confirmLabel: String = "Confirm",
    cancelLabel: String = "Cancel",
    isDestructive: Boolean = true,
    testTagPrefix: String = "confirm_action",
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = pinkMenuContainerColor(),
        icon = {
            Icon(
                imageVector = if (isDestructive) Icons.Outlined.WarningAmber else Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = if (isDestructive) WeRose else WePurple
            )
        },
        title = {
            Text(
                text = title,
                color = if (isDestructive) WeRose else WePurple,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDestructive) WeRose else WePurple
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("${testTagPrefix}_confirm_button")
            ) {
                Text(confirmLabel, color = Color.White)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("${testTagPrefix}_cancel_button")
            ) {
                Text(cancelLabel, color = WePurple)
            }
        }
    )
}

@Composable
fun EditTextItemDialog(
    title: String,
    initialText: String,
    placeholder: String = "Write updated text...",
    isLoading: Boolean = false,
    allowEmpty: Boolean = false,
    maxChars: Int = 5000,
    testTagPrefix: String = "edit_text",
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var value by remember(initialText) { mutableStateOf(initialText) }
    val trimmed = value.trim()
    WeAppFullScreenOverlay(
        title = title,
        onDismiss = onDismiss,
        containerColor = pinkMenuContainerColor(),
        topBarColor = pinkMenuContainerColor(),
        titleColor = WePurple,
        backIconTint = WePurple,
        backTestTag = "${testTagPrefix}_back_button",
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = WePurple, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = { onSave(trimmed) },
                    enabled = !isLoading && (allowEmpty || trimmed.isNotEmpty()),
                    colors = ButtonDefaults.buttonColors(containerColor = WePurple),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("${testTagPrefix}_save_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("Save Changes", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it.take(maxChars) },
                placeholder = { Text(placeholder) },
                minLines = 5,
                maxLines = 14,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = WePurple),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${testTagPrefix}_input")
            )
            Text(
                text = "${value.length} / $maxChars",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.End)
            )
        }
    }
}

@Composable
fun EditPostCaptionDialog(
    initialCaption: String,
    isLoading: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    EditTextItemDialog(
        title = "Edit Caption",
        initialText = initialCaption,
        placeholder = "Write updated caption...",
        isLoading = isLoading,
        allowEmpty = false,
        maxChars = 5000,
        testTagPrefix = "edit_post_caption",
        onDismiss = onDismiss,
        onSave = onSave
    )
}

@Composable
fun MessageInfoDialog(
    message: ChatMessage,
    s: AppStrings = stringsFor("en"),
    onDismiss: () -> Unit
) {
    val formatter = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val createdAt = message.createdAt ?: 0L
    val deliveredAt = message.deliveredAt ?: 0L
    val readAt = message.readAt ?: 0L
    val sentStr = if (createdAt > 0L) formatter.format(Date(createdAt)) else s.notAvailableYet
    val deliveredStr = if (deliveredAt > 0L) formatter.format(Date(deliveredAt)) else sentStr
    val readStr = if (readAt > 0L) formatter.format(Date(readAt)) else s.notAvailableYet

    WeAppFullScreenOverlay(
        title = s.messageInfo,
        onDismiss = onDismiss,
        containerColor = pinkMenuContainerColor(),
        topBarColor = pinkMenuContainerColor(),
        titleColor = WePurple,
        backIconTint = WePurple,
        backTestTag = "message_info_back_button"
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = WePurple.copy(alpha = 0.1f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (message.deletedForEveryone) s.deletedMessageText else message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(16.dp)
                )
            }
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    MessageInfoRow(label = s.sentTimeLabel, value = sentStr, icon = Icons.Filled.Done)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    MessageInfoRow(label = s.deliveredTimeLabel, value = deliveredStr, icon = Icons.Filled.DoneAll)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    MessageInfoRow(
                        label = s.readTimeLabel,
                        value = readStr,
                        icon = Icons.Filled.DoneAll,
                        highlight = readAt > 0L
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageInfoRow(
    label: String,
    value: String,
    icon: ImageVector,
    highlight: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (highlight) WePurple else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiSelectForwardSheet(
    title: String,
    subtitle: String,
    currentUserId: String,
    chats: List<ChatThread>,
    publicUsers: List<PublicUser>,
    isSubmitting: Boolean = false,
    onDismiss: () -> Unit,
    onConfirmForward: (selectedChatIds: List<String>, selectedUserIds: List<String>) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selectedChatIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedUserIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val totalSelected = selectedChatIds.size + selectedUserIds.size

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
                    .background(WePurple.copy(alpha = 0.65f))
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
                        color = WePurple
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
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = WePurple)
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it.take(50) },
                placeholder = { Text("Search chats, groups, or people...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = WePurple) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("forward_multi_search_input")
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
                            text = "Chats & Groups",
                            style = MaterialTheme.typography.labelLarge,
                            color = WePurple,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    items(filteredChats, key = { "fwd_chat_${it.id}" }) { thread ->
                        val label = if (thread.isGroup) {
                            thread.groupName.ifBlank { "Group Chat" }
                        } else if (thread.creatorId == currentUserId) {
                            thread.peerName
                        } else {
                            thread.creatorName
                        }
                        val checked = thread.id in selectedChatIds
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = pinkMenuCardColor(isDestructive = false, isActive = checked),
                            border = BorderStroke(1.dp, if (checked) WePurple else WePurple.copy(alpha = 0.2f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    selectedChatIds = if (checked) selectedChatIds - thread.id else selectedChatIds + thread.id
                                }
                                .testTag("forward_chat_${thread.id}")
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
                                        text = if (thread.isGroup) "Group • ${thread.participantIds.size} members" else thread.lastMessage.ifBlank { "Direct chat" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = null,
                                    colors = CheckboxDefaults.colors(checkedColor = WePurple)
                                )
                            }
                        }
                    }
                }
                if (filteredUsers.isNotEmpty()) {
                    item {
                        Text(
                            text = "People on WeApp",
                            style = MaterialTheme.typography.labelLarge,
                            color = WePurple,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(filteredUsers, key = { "fwd_user_${it.userId}" }) { user ->
                        val label = user.displayName.ifBlank { user.username }
                        val checked = user.userId in selectedUserIds
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = pinkMenuCardColor(isDestructive = false, isActive = checked),
                            border = BorderStroke(1.dp, if (checked) WePurple else WePurple.copy(alpha = 0.2f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    selectedUserIds = if (checked) selectedUserIds - user.userId else selectedUserIds + user.userId
                                }
                                .testTag("forward_user_${user.userId}")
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
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = null,
                                    colors = CheckboxDefaults.colors(checkedColor = WePurple)
                                )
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

            Button(
                onClick = { onConfirmForward(selectedChatIds.toList(), selectedUserIds.toList()) },
                enabled = totalSelected > 0 && !isSubmitting,
                colors = ButtonDefaults.buttonColors(containerColor = WePurple),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("forward_multi_send_button")
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.AutoMirrored.Filled.Forward, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (totalSelected > 0) "Forward ($totalSelected)" else "Select chats to forward",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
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
                    .background(WePurple.copy(alpha = 0.65f))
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
                        color = WePurple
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
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = WePurple)
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it.take(50) },
                placeholder = { Text("Search chats or friends...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = WePurple) },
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
                            color = WePurple,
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
                            border = BorderStroke(1.dp, WePurple.copy(alpha = 0.2f)),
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
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = WePurple, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (filteredUsers.isNotEmpty()) {
                    item {
                        Text(
                            text = "People on WeApp",
                            style = MaterialTheme.typography.labelLarge,
                            color = WePurple,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(filteredUsers, key = { "user_${it.userId}" }) { user ->
                        val label = user.displayName.ifBlank { user.username }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = pinkMenuCardColor(isDestructive = false, isActive = false),
                            border = BorderStroke(1.dp, WePurple.copy(alpha = 0.2f)),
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
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = WePurple, modifier = Modifier.size(18.dp))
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
                    .background(WePurple.copy(alpha = 0.65f))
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
                            color = WePurple,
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
                            tint = WePurple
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
                            containerColor = if (isFollowing) WeEmerald else WePurple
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
                        border = BorderStroke(1.dp, WePurple),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("user_sheet_message_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ChatBubbleOutline,
                            contentDescription = null,
                            tint = WePurple,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Message", color = WePurple)
                    }
                }

                // Quick Profile Safety Actions Pill
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = WePurple.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, WePurple.copy(alpha = 0.25f)),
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
                            Icon(Icons.Filled.Shield, contentDescription = null, tint = WePurple, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Profile Options (Block, Unblock, Mute, Report)",
                                style = MaterialTheme.typography.labelLarge,
                                color = WePurple,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = WePurple)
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

fun shareTextOutsideWeApp(context: Context, text: String, chooserTitle: String = "Share via") {
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(shareIntent, chooserTitle))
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
    shareTextOutsideWeApp(context, shareText, "Share post via")
}
