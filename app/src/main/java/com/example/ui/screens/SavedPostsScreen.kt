package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.localization.AppStrings
import com.example.ui.UiState
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun SavedPostsScreen(
    currentUser: PrivateUser,
    savedPostsState: UiState<List<Post>>,
    likedPostIds: Set<String>,
    savedPostIds: Set<String>,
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
    onAddComment: (postId: String, text: String) -> Unit,
    onToggleLikeComment: (String) -> Unit,
    onDeleteComment: (String) -> Unit,
    onReportComment: (commentId: String, reason: String, details: String) -> Unit,
    onSharePost: (String) -> Unit,
    onSharePostToChat: (chatId: String?, peerId: String?, peerName: String?, post: Post, onDone: () -> Unit) -> Unit,
    onToggleFollow: (targetUserId: String, targetName: String) -> Unit,
    onHidePost: (String) -> Unit,
    onReportPost: (postId: String, reason: String, details: String) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var editingPost by remember { mutableStateOf<Post?>(null) }
    var sharingPostToChat by remember { mutableStateOf<Post?>(null) }
    var reportingPostId by remember { mutableStateOf<String?>(null) }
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
                            tint = WePink
                        )
                    }
                    Surface(
                        color = WePink.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Bookmark,
                            contentDescription = "Saved Posts",
                            tint = WePink,
                            modifier = Modifier.padding(7.dp).size(18.dp)
                        )
                    }
                    Text(
                        text = "Saved Posts",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = WePink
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
                        contentDescription = "Refresh Saved Posts",
                        tint = WePink
                    )
                }
            }
        }

        when (savedPostsState) {
            is UiState.Loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = WePink)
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
                val savedPosts = savedPostsState.data
                if (savedPosts.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(20.dp)) {
                        WeAppEmptyState(
                            icon = Icons.Outlined.BookmarkBorder,
                            title = "No Saved Posts Yet",
                            subtitle = "Tap the 3 dots menu on any post and pick Save Post to keep it here."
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
                                color = WePink.copy(alpha = 0.10f),
                                border = BorderStroke(1.dp, WePink.copy(alpha = 0.25f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "${savedPosts.size} saved ${if (savedPosts.size == 1) "post" else "posts"} synced with your account",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = WePink,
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
                                onCopyLink = {
                                    clipboard.setText(AnnotatedString("https://weapp-ynwd.onrender.com/post/${post.id}"))
                                    onShowMessage("Post link copied")
                                },
                                onShareToChat = { sharingPostToChat = post },
                                onShareToWhatsApp = {
                                    onSharePost(post.id)
                                    sharePostToWhatsApp(context, post)
                                },
                                onHide = { onHidePost(post.id) },
                                onReport = { reportingPostId = post.id }
                            )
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
            title = "Share Post to Chat",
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

    if (activeCommentPostId != null) {
        val targetPost = ((savedPostsState as? UiState.Success)?.data ?: emptyList())
            .firstOrNull { it.id == activeCommentPostId }
        CommentsBottomSheet(
            title = strings.commentsTitle,
            comments = postComments,
            placeholder = strings.writeComment,
            sendLabel = strings.send,
            currentUserId = currentUser.userId,
            parentAuthorId = targetPost?.authorId.orEmpty(),
            likedCommentIds = likedCommentIds,
            onDismiss = { onOpenComments(null) },
            onSend = { text -> onAddComment(activeCommentPostId, text) },
            onToggleLikeComment = onToggleLikeComment,
            onDeleteComment = onDeleteComment,
            onReportComment = onReportComment
        )
    }
}
