package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.localization.AppStrings
import com.example.ui.UiState
import com.example.ui.components.*
import com.example.ui.screens.reels.ReelVideoPlayerBox
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SavedPostsScreen(
    currentUser: PrivateUser,
    savedPostsState: UiState<List<Post>>,
    savedReelsState: UiState<List<VideoReel>> = UiState.Success(emptyList()),
    likedPostIds: Set<String>,
    savedPostIds: Set<String>,
    likedVideoIds: Set<String> = emptySet(),
    savedReelIds: Set<String> = emptySet(),
    followingIds: Set<String>,
    safetyList: List<SafetyListEntry> = emptyList(),
    chatsState: UiState<List<ChatThread>>,
    publicUsersState: UiState<List<PublicUser>>,
    activeCommentPostId: String?,
    postComments: List<Comment>,
    likedCommentIds: Set<String>,
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onRefresh: () -> Unit,
    onToggleLike: (String) -> Unit,
    onToggleSave: (String) -> Unit,
    onEditPostCaption: (postId: String, newCaption: String, onDone: () -> Unit) -> Unit,
    onDeletePost: (String) -> Unit,
    onOpenComments: (String?) -> Unit,
    onAddComment: (postId: String, text: String, replyToCommentId: String, replyToAuthorName: String) -> Unit,
    onToggleLikeComment: (String) -> Unit,
    onEditComment: (commentId: String, newText: String, onDone: () -> Unit) -> Unit = { _, _, d -> d() },
    onReactComment: (commentId: String, emoji: String) -> Unit = { _, _ -> },
    onDeleteComment: (String) -> Unit,
    onReportComment: (commentId: String, reason: String, details: String) -> Unit,
    onSharePost: (String) -> Unit,
    onSharePostToChat: (chatId: String?, peerId: String?, peerName: String?, post: Post, onDone: () -> Unit) -> Unit,
    onToggleFollow: (targetUserId: String, targetName: String) -> Unit,
    onHidePost: (String) -> Unit,
    onReportPost: (postId: String, reason: String, details: String) -> Unit,
    onBlockUser: (targetUserId: String, targetName: String) -> Unit = { _, _ -> },
    onToggleLikeVideo: (String) -> Unit = {},
    onToggleSaveReel: (String) -> Unit = {},
    onEditReelCaption: (reelId: String, newCaption: String, onDone: () -> Unit) -> Unit = { _, _, d -> d() },
    onDeleteReel: (String) -> Unit = {},
    onHideReel: (String) -> Unit = {},
    onShareVideo: (String) -> Unit = {},
    onShareReelToChat: (chatId: String?, peerId: String?, peerName: String?, reel: VideoReel, onDone: () -> Unit) -> Unit = { _, _, _, _, d -> d() },
    onReportReel: (reelId: String, reason: String, details: String) -> Unit = { _, _, _ -> },
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Saved Posts, 1 = Saved Reels
    var editingPost by remember { mutableStateOf<Post?>(null) }
    var sharingPostToChat by remember { mutableStateOf<Post?>(null) }
    var reportingPostId by remember { mutableStateOf<String?>(null) }
    var selectedReelForMenu by remember { mutableStateOf<VideoReel?>(null) }
    var editingReel by remember { mutableStateOf<VideoReel?>(null) }
    var confirmDeleteReel by remember { mutableStateOf<VideoReel?>(null) }
    var confirmBlockReel by remember { mutableStateOf<VideoReel?>(null) }
    var sharingReelToChat by remember { mutableStateOf<VideoReel?>(null) }
    var reportingReelId by remember { mutableStateOf<String?>(null) }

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("saved_posts_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = WePurple
                            )
                        }
                        Surface(
                            color = WePurple.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Bookmark,
                                contentDescription = "Saved",
                                tint = WePurple,
                                modifier = Modifier.padding(7.dp).size(18.dp)
                            )
                        }
                        Text(
                            text = "${strings.savedPostsTab} & ${strings.savedReelsTab}",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = WePurple
                        )
                    }

                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("refresh_saved_posts_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Refresh Saved Items",
                            tint = WePurple
                        )
                    }
                }

                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = WePurple
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.testTag("saved_tab_posts"),
                        text = {
                            Text(
                                text = strings.savedPostsTab,
                                fontWeight = if (selectedTab == 0) FontWeight.Bold else FontWeight.Normal,
                                color = if (selectedTab == 0) WePurple else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        modifier = Modifier.testTag("saved_tab_reels"),
                        text = {
                            Text(
                                text = strings.savedReelsTab,
                                fontWeight = if (selectedTab == 1) FontWeight.Bold else FontWeight.Normal,
                                color = if (selectedTab == 1) WePurple else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )
                }
            }
        }

        if (selectedTab == 0) {
            when (savedPostsState) {
                is UiState.Loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = WePurple)
                    }
                }
                is UiState.Error -> {
                    Box(Modifier.fillMaxSize().padding(16.dp)) {
                        WeAppEmptyState(
                            icon = Icons.Outlined.BookmarkBorder,
                            title = "Unable to Load Saved Posts",
                            subtitle = savedPostsState.message,
                            actionLabel = "Retry",
                            onAction = onRefresh
                        )
                    }
                }
                is UiState.Success -> {
                    val savedPosts = savedPostsState.data.filter { it.authorId !in blockedIds }
                    if (savedPosts.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(20.dp)) {
                            WeAppEmptyState(
                                icon = Icons.Outlined.BookmarkBorder,
                                title = "No Saved Posts Yet",
                                subtitle = "Tap the 3 dots menu on any post and pick Save to keep it here."
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = WePurple.copy(alpha = 0.10f),
                                    border = BorderStroke(1.dp, WePurple.copy(alpha = 0.25f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "${savedPosts.size} saved ${if (savedPosts.size == 1) "post" else "posts"} synced with your account",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = WePurple,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                            }

                            items(savedPosts, key = { it.id }) { post ->
                                PostCard(
                                    post = post,
                                    authorPhotoUrl = userPhotoById[post.authorId].orEmpty(),
                                    isSelf = post.authorId == currentUser.userId,
                                    isLiked = post.id in likedPostIds,
                                    isSaved = post.id in savedPostIds || true,
                                    isFollowing = post.authorId in followingIds,
                                    isLikeLoading = "like_post_${post.id}" in loadingActions,
                                    isShareLoading = "share_post_${post.id}" in loadingActions,
                                    isFollowLoading = "follow_${post.authorId}" in loadingActions,
                                    strings = strings,
                                    onLike = { onToggleLike(post.id) },
                                    onComment = { onOpenComments(post.id) },
                                    onShare = {
                                        onSharePost(post.id)
                                        sharePostToWhatsApp(context, post)
                                    },
                                    onFollow = { onToggleFollow(post.authorId, post.authorName) },
                                    onSaveToggle = { onToggleSave(post.id) },
                                    onEditCaption = { editingPost = post },
                                    onDeletePost = { onDeletePost(post.id) },
                                    onCopyCaption = {
                                        clipboard.setText(AnnotatedString(post.content))
                                        onShowMessage(strings.copied)
                                    },
                                    onShareToChat = { sharingPostToChat = post },
                                    onShareOutsideWeApp = {
                                        onSharePost(post.id)
                                        sharePostToWhatsApp(context, post)
                                    },
                                    onHide = { onHidePost(post.id) },
                                    onReport = { reportingPostId = post.id },
                                    onBlockUser = { onBlockUser(post.authorId, post.authorName) }
                                )
                            }
                        }
                    }
                }
            }
        } else {
            when (savedReelsState) {
                is UiState.Loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = WePurple)
                    }
                }
                is UiState.Error -> {
                    Box(Modifier.fillMaxSize().padding(16.dp)) {
                        WeAppEmptyState(
                            icon = Icons.Outlined.VideoLibrary,
                            title = "Unable to Load Saved Reels",
                            subtitle = savedReelsState.message,
                            actionLabel = "Retry",
                            onAction = onRefresh
                        )
                    }
                }
                is UiState.Success -> {
                    val savedReels = savedReelsState.data.filter { it.authorId !in blockedIds }
                    if (savedReels.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(20.dp)) {
                            WeAppEmptyState(
                                icon = Icons.Outlined.VideoLibrary,
                                title = "No Saved Reels Yet",
                                subtitle = "Long-press any Reel or tap More -> Save to collect it here."
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = WePurple.copy(alpha = 0.10f),
                                    border = BorderStroke(1.dp, WePurple.copy(alpha = 0.25f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "${savedReels.size} saved ${if (savedReels.size == 1) "reel" else "reels"} synced with your account",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = WePurple,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                            }

                            items(savedReels, key = { it.id }) { reel ->
                                SavedReelCard(
                                    reel = reel,
                                    isLiked = reel.id in likedVideoIds,
                                    strings = strings,
                                    onLike = { onToggleLikeVideo(reel.id) },
                                    onShare = {
                                        onShareVideo(reel.id)
                                        val shareBody = buildString {
                                            append("Watch '${reel.title}' by @${reel.authorName} on WeApp!")
                                            if (!reel.videoUrl.isNullOrBlank()) append("\n${reel.videoUrl}")
                                        }
                                        shareTextOutsideWeApp(context, shareBody, strings.share)
                                    },
                                    onUnsave = { onToggleSaveReel(reel.id) },
                                    onMore = { selectedReelForMenu = reel }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    editingPost?.let { post ->
        EditPostCaptionDialog(
            initialCaption = post.content,
            isLoading = "edit_post_${post.id}" in loadingActions,
            onDismiss = { editingPost = null },
            onSave = { updated ->
                onEditPostCaption(post.id, updated) {
                    editingPost = null
                }
            }
        )
    }

    sharingPostToChat?.let { post ->
        val filteredChats = ((chatsState as? UiState.Success)?.data ?: emptyList()).filter { thread ->
            thread.isGroup || thread.participantIds.none { it != currentUser.userId && it in blockedIds }
        }
        val filteredUsers = ((publicUsersState as? UiState.Success)?.data ?: emptyList()).filter {
            it.userId !in blockedIds
        }
        ShareTargetPickerPinkSheet(
            title = strings.shareToChat,
            subtitle = "Post by @${post.authorName}",
            currentUserId = currentUser.userId,
            chats = filteredChats,
            publicUsers = filteredUsers,
            onDismiss = { sharingPostToChat = null },
            onSelectChat = { chatId ->
                onSharePostToChat(chatId, null, null, post) {}
            },
            onSelectUser = { peerId, peerName ->
                onSharePostToChat(null, peerId, peerName, post) {}
            }
        )
    }

    reportingPostId?.let { targetPostId ->
        ReportContentDialog(
            title = "Report Post",
            onDismiss = { reportingPostId = null },
            onSubmit = { reason, details ->
                onReportPost(targetPostId, reason, details)
                reportingPostId = null
            }
        )
    }

    selectedReelForMenu?.let { reel ->
        ReelOptionsPinkSheet(
            reel = reel,
            isSelf = reel.authorId == currentUser.userId,
            isSaved = reel.id in savedReelIds || true,
            s = strings,
            onDismiss = { selectedReelForMenu = null },
            onCopyCaption = {
                clipboard.setText(AnnotatedString(reel.caption.ifBlank { reel.title }))
                onShowMessage(strings.copied)
            },
            onSaveToggle = { onToggleSaveReel(reel.id) },
            onShareToChat = { sharingReelToChat = reel },
            onShareOutsideWeApp = {
                onShareVideo(reel.id)
                val shareBody = buildString {
                    append("Watch '${reel.title}' by @${reel.authorName} on WeApp!")
                    if (!reel.videoUrl.isNullOrBlank()) append("\n${reel.videoUrl}")
                }
                shareTextOutsideWeApp(context, shareBody, strings.share)
            },
            onDownloadReel = {
                val url = reel.videoUrl.orEmpty()
                if (url.isNotBlank()) {
                    scope.launch {
                        MediaSaveUtils.saveMediaToPhone(
                            context = context,
                            mediaUrl = url,
                            mediaType = "video",
                            fileNameHint = "WeApp_Reel_${reel.id}.mp4"
                        ).fold(
                            onSuccess = { savedName -> onShowMessage("Saved: $savedName") },
                            onFailure = { e -> onShowMessage(e.localizedMessage ?: "Failed to download reel") }
                        )
                    }
                }
            },
            onEditCaption = { editingReel = reel },
            onDeleteReel = { confirmDeleteReel = reel },
            onNotInterested = { onHideReel(reel.id) },
            onReportReel = { reportingReelId = reel.id },
            onBlockUser = { confirmBlockReel = reel }
        )
    }

    editingReel?.let { reel ->
        EditTextItemDialog(
            title = strings.editCaption,
            initialText = reel.caption.ifBlank { reel.title },
            placeholder = "Write updated reel caption...",
            isLoading = "edit_reel_${reel.id}" in loadingActions,
            allowEmpty = false,
            maxChars = 2000,
            testTagPrefix = "saved_edit_reel_${reel.id}",
            onDismiss = { editingReel = null },
            onSave = { updated ->
                onEditReelCaption(reel.id, updated) {
                    editingReel = null
                }
            }
        )
    }

    confirmDeleteReel?.let { reel ->
        ConfirmActionDialog(
            title = strings.deleteReel,
            message = strings.deleteReelWarning,
            confirmLabel = strings.confirm,
            cancelLabel = strings.cancel,
            isDestructive = true,
            testTagPrefix = "saved_delete_reel_${reel.id}",
            onDismiss = { confirmDeleteReel = null },
            onConfirm = { onDeleteReel(reel.id) }
        )
    }

    confirmBlockReel?.let { reel ->
        ConfirmActionDialog(
            title = strings.blockUser,
            message = strings.blockUserWarning,
            confirmLabel = strings.blockUser,
            cancelLabel = strings.cancel,
            isDestructive = true,
            testTagPrefix = "saved_block_reel_${reel.id}",
            onDismiss = { confirmBlockReel = null },
            onConfirm = { onBlockUser(reel.authorId, reel.authorName) }
        )
    }

    sharingReelToChat?.let { reel ->
        val filteredChats = ((chatsState as? UiState.Success)?.data ?: emptyList()).filter { thread ->
            thread.isGroup || thread.participantIds.none { it != currentUser.userId && it in blockedIds }
        }
        val filteredUsers = ((publicUsersState as? UiState.Success)?.data ?: emptyList()).filter {
            it.userId !in blockedIds
        }
        ShareTargetPickerPinkSheet(
            title = strings.shareToChat,
            subtitle = "Reel by @${reel.authorName}",
            currentUserId = currentUser.userId,
            chats = filteredChats,
            publicUsers = filteredUsers,
            onDismiss = { sharingReelToChat = null },
            onSelectChat = { chatId ->
                onShareReelToChat(chatId, null, null, reel) {}
            },
            onSelectUser = { peerId, peerName ->
                onShareReelToChat(null, peerId, peerName, reel) {}
            }
        )
    }

    reportingReelId?.let { targetReelId ->
        ReportContentDialog(
            title = "Report Reel",
            onDismiss = { reportingReelId = null },
            onSubmit = { reason, details ->
                onReportReel(targetReelId, reason, details)
                reportingReelId = null
            }
        )
    }

    if (activeCommentPostId != null) {
        key(activeCommentPostId) {
            val targetPost = ((savedPostsState as? UiState.Success)?.data ?: emptyList())
                .firstOrNull { it.id == activeCommentPostId }
            val scopedComments = remember(postComments, activeCommentPostId) {
                postComments.filter { it.parentType == "post" && it.parentId == activeCommentPostId }
            }
            CommentsBottomSheet(
                title = strings.commentsTitle,
                comments = scopedComments,
                placeholder = strings.writeComment,
                sendLabel = strings.send,
                currentUserId = currentUser.userId,
                parentAuthorId = targetPost?.authorId.orEmpty(),
                likedCommentIds = likedCommentIds,
                strings = strings,
                loadingActions = loadingActions,
                onDismiss = { onOpenComments(null) },
                onSend = { text, replyToId, replyToAuthor ->
                    onAddComment(activeCommentPostId, text, replyToId, replyToAuthor)
                },
                onToggleLikeComment = onToggleLikeComment,
                onEditComment = onEditComment,
                onReactComment = onReactComment,
                onDeleteComment = onDeleteComment,
                onReportComment = onReportComment,
                onBlockUser = onBlockUser,
                onShowMessage = onShowMessage
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedReelCard(
    reel: VideoReel,
    isLiked: Boolean,
    strings: AppStrings,
    onLike: () -> Unit,
    onShare: () -> Unit,
    onUnsave: () -> Unit,
    onMore: () -> Unit
) {
    var isPlaying by remember(reel.id) { mutableStateOf(false) }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(onClick = {}, onLongClick = onMore)
            .testTag("saved_reel_card_${reel.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    WeAppAvatar(name = reel.authorName, size = 38.dp, photoUrl = reel.authorPhotoUrl)
                    Column {
                        Text(
                            text = "@${reel.authorName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = buildString {
                                append(reel.category.ifBlank { "Reel" })
                                if (reel.isEdited) append(" • ${strings.edited}")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onUnsave, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Bookmark, contentDescription = strings.unsave, tint = WePurple)
                    }
                    IconButton(onClick = onMore, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Reel options", tint = WePurple)
                    }
                }
            }

            val captionText = reel.caption.ifBlank { reel.title }
            if (captionText.isNotBlank()) {
                Text(
                    text = captionText,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!reel.videoUrl.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black)
                        .clickable { isPlaying = !isPlaying }
                ) {
                    ReelVideoPlayerBox(
                        videoUrl = reel.videoUrl,
                        isPlaying = isPlaying,
                        isMuted = false,
                        allowAutoPreload = false,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (!isPlaying) {
                        Surface(
                            shape = CircleShape,
                            color = WePurple.copy(alpha = 0.88f),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(54.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(30.dp))
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = onLike, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(
                        imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = strings.like,
                        tint = if (isLiked) WeRose else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("${reel.likesCount}")
                }
                TextButton(onClick = onShare, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.Share, contentDescription = strings.share)
                    Spacer(Modifier.width(6.dp))
                    Text(strings.share)
                }
            }
        }
    }
}
