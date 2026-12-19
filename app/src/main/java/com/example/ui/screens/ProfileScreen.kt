package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.*
import com.example.localization.AppStrings
import com.example.ui.UiState
import com.example.ui.components.PlanBadge
import com.example.ui.components.WeAppAvatar
import com.example.ui.components.WeAppEmptyState
import com.example.ui.components.WeAppIconButton
import com.example.ui.components.rememberButtonTapLoader
import com.example.ui.theme.*

import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import com.example.ui.components.EditPostCaptionDialog
import com.example.ui.components.PostOptionsPinkSheet
import com.example.ui.components.ShareTargetPickerPinkSheet
import com.example.ui.components.sharePostToWhatsApp
import com.example.ui.screens.reels.ReelVideoPlayerBox

@Composable
fun ProfileScreen(
    currentUser: PrivateUser,
    postsState: UiState<List<Post>>,
    savedPostIds: Set<String> = emptySet(),
    safetyList: List<SafetyListEntry> = emptyList(),
    chatsState: UiState<List<ChatThread>> = UiState.Success(emptyList()),
    publicUsersState: UiState<List<PublicUser>> = UiState.Success(emptyList()),
    loadingActions: Set<String> = emptySet(),
    strings: AppStrings,
    onOpenEditProfile: () -> Unit,
    onOpenSavedPosts: () -> Unit = {},
    onOpenWallet: () -> Unit,
    onOpenMarketplace: () -> Unit,
    onOpenLive: () -> Unit,
    onOpenSubscription: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleSavePost: (String) -> Unit = {},
    onEditPostCaption: (postId: String, newCaption: String, onDone: () -> Unit) -> Unit = { _, _, d -> d() },
    onDeletePost: (String) -> Unit = {},
    onSharePost: (String) -> Unit = {},
    onSharePostToChat: (chatId: String?, peerId: String?, peerName: String?, post: Post, onDone: () -> Unit) -> Unit = { _, _, _, _, d -> d() },
    onHidePost: (String) -> Unit = {},
    onShowMessage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var selectedPostForOptions by remember { mutableStateOf<Post?>(null) }
    var editingPost by remember { mutableStateOf<Post?>(null) }
    var sharingPostToChat by remember { mutableStateOf<Post?>(null) }

    val myPosts = remember(postsState, currentUser.userId) {
        ((postsState as? UiState.Success)?.data ?: emptyList())
            .filter { it.authorId == currentUser.userId }
    }
    val country = remember(currentUser.countryCode) { GlobalCountries.byCode(currentUser.countryCode) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Cover Photo + Profile Header
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WeBrandGradient)
            ) {
                if (currentUser.coverPhotoUrl.isNotBlank()) {
                    val coverRequest = rememberWeAppImageRequest(currentUser.coverPhotoUrl)
                    AsyncImage(
                        model = coverRequest,
                        contentDescription = "Cover photo",
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(0.35f), Color.Black.copy(0.75f))
                                )
                            )
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        WeAppIconButton(
                            onClick = onOpenEditProfile,
                            spinnerColor = Color.White,
                            modifier = Modifier.testTag("profile_edit_button")
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = strings.editProfile, tint = Color.White)
                        }
                        WeAppIconButton(
                            onClick = onOpenSettings,
                            spinnerColor = Color.White,
                            modifier = Modifier.testTag("profile_settings_button")
                        ) {
                            Icon(Icons.Filled.Settings, contentDescription = strings.settingsTitle, tint = Color.White)
                        }
                    }

                    WeAppAvatar(
                        name = currentUser.displayName.ifBlank { currentUser.username },
                        size = 86.dp,
                        highlightBorder = true,
                        photoUrl = currentUser.photoUrl
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = currentUser.displayName.ifBlank { currentUser.username },
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        PlanBadge(currentUser.plan)
                    }

                    Text(
                        text = "@${currentUser.username} • ${currentUser.countryFlag} ${currentUser.city}, ${currentUser.countryName}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.9f)
                    )

                    if (currentUser.bio.isNotBlank()) {
                        Text(
                            text = currentUser.bio,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.92f)
                        )
                    }

                    // Work, Education, Website, Relationship Status details
                    val metaLines = listOfNotNull(
                        currentUser.work.takeIf { it.isNotBlank() }?.let { "💼 $it" },
                        currentUser.education.takeIf { it.isNotBlank() }?.let { "🎓 $it" },
                        currentUser.relationshipStatus.takeIf { it.isNotBlank() }?.let { "❤️ $it" },
                        currentUser.website.takeIf { it.isNotBlank() }?.let { "🔗 $it" }
                    )
                    if (metaLines.isNotEmpty()) {
                        Text(
                            text = metaLines.joinToString("  •  "),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    Surface(
                        color = Color.Black.copy(alpha = 0.30f),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            ProfileStat(value = currentUser.followersCount.toString(), label = strings.followersLabel)
                            ProfileStat(value = currentUser.postsCount.toString(), label = strings.postsLabel)
                            ProfileStat(value = currentUser.coins.toString(), label = strings.coinsLabel)
                        }
                    }
                }
            }
        }

        // Hub Shortcuts (Wallet, Marketplace, Live, Subscription)
        item {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ProfileActionCard(
                        icon = Icons.Filled.AccountBalanceWallet,
                        title = strings.walletTitle,
                        subtitle = GlobalFormatters.formatCoinsValue(currentUser.coins, country),
                        accent = Color(0xFFD97706),
                        modifier = Modifier.weight(1f),
                        testTag = "profile_wallet_card",
                        onClick = onOpenWallet
                    )
                    ProfileActionCard(
                        icon = Icons.Filled.WorkspacePremium,
                        title = strings.subscriptionTitle,
                        subtitle = if (currentUser.plan.equals("FREE", ignoreCase = true)) currentUser.plan else "PRO Active",
                        accent = WePurple,
                        modifier = Modifier.weight(1f),
                        testTag = "profile_subscription_card",
                        onClick = onOpenSubscription
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ProfileActionCard(
                        icon = Icons.Filled.Storefront,
                        title = strings.marketplaceTitle,
                        subtitle = country.currencyCode,
                        accent = WeBlue,
                        modifier = Modifier.weight(1f),
                        testTag = "profile_marketplace_card",
                        onClick = onOpenMarketplace
                    )
                    ProfileActionCard(
                        icon = Icons.Filled.LiveTv,
                        title = strings.liveTitle,
                        subtitle = "Global Live",
                        accent = WeRose,
                        modifier = Modifier.weight(1f),
                        testTag = "profile_live_card",
                        onClick = onOpenLive
                    )
                }
                ProfileActionCard(
                    icon = Icons.Filled.Bookmark,
                    title = "Saved Posts",
                    subtitle = if (savedPostIds.isEmpty()) "Bookmarks & saved" else "${savedPostIds.size} saved",
                    accent = WePink,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "profile_saved_card",
                    onClick = onOpenSavedPosts
                )
            }
        }

        item {
            Text(
                text = strings.postsLabel,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        if (myPosts.isEmpty()) {
            item {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    WeAppEmptyState(
                        icon = Icons.Filled.Article,
                        title = strings.noPostsYet,
                        subtitle = strings.whatsOnYourMind
                    )
                }
            }
        } else {
            items(myPosts, key = { it.id }) { post ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${post.category} • ${GlobalFormatters.formatRelativeTime(post.createdAt)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            IconButton(
                                onClick = { selectedPostForOptions = post },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("profile_post_more_${post.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MoreVert,
                                    contentDescription = "Post options",
                                    tint = WePink
                                )
                            }
                        }
                        if (post.content.isNotBlank()) {
                            Text(post.content, style = MaterialTheme.typography.bodyLarge)
                        }
                        if (post.mediaType == "image" && post.mediaUrl.isNotBlank()) {
                            val postImgReq = rememberWeAppImageRequest(post.mediaUrl)
                            AsyncImage(
                                model = postImgReq,
                                contentDescription = "Post photo",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 140.dp, max = 240.dp)
                                    .clip(RoundedCornerShape(12.dp)),
                                contentScale = ContentScale.Crop
                            )
                        } else if (post.mediaType == "video" && post.mediaUrl.isNotBlank()) {
                            var isPlaying by remember(post.id) { mutableStateOf(false) }
                            var isMuted by remember(post.id) { mutableStateOf(false) }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(220.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.Black)
                                    .clickable { isPlaying = !isPlaying }
                            ) {
                                ReelVideoPlayerBox(
                                    videoUrl = post.mediaUrl,
                                    isPlaying = isPlaying,
                                    isMuted = isMuted,
                                    allowAutoPreload = false,
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (!isPlaying) {
                                    Surface(
                                        shape = androidx.compose.foundation.shape.CircleShape,
                                        color = WePurple.copy(alpha = 0.88f),
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .size(54.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.Filled.PlayArrow, contentDescription = "Play video", tint = Color.White, modifier = Modifier.size(30.dp))
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = { isMuted = !isMuted },
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                                        contentDescription = "Toggle mute",
                                        tint = Color.White
                                    )
                                }
                            }
                        }
                        Text(
                            text = "❤️ ${post.likesCount}  •  💬 ${post.commentsCount}  •  ↗ ${post.sharesCount}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    selectedPostForOptions?.let { post ->
        PostOptionsPinkSheet(
            post = post,
            isSelf = true,
            isSaved = post.id in savedPostIds,
            onDismiss = { selectedPostForOptions = null },
            onSaveToggle = { onToggleSavePost(post.id) },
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
            onHidePost = { onHidePost(post.id) },
            onReportPost = {}
        )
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

    val blockedIds = remember(safetyList) {
        safetyList.filter { it.listType == "blocked" }.map { it.targetUserId }.toSet()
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
}

@Composable
private fun ProfileStat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
    }
}

@Composable
private fun ProfileActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier,
    testTag: String,
    onClick: () -> Unit
) {
    val (isLoading, handleClick) = rememberButtonTapLoader(
        isLoading = false,
        autoTapLoading = true,
        onClick = onClick
    )
    Card(
        modifier = modifier
            .testTag(testTag)
            .clip(RoundedCornerShape(18.dp))
            .clickable(enabled = !isLoading, onClick = handleClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = accent,
                    strokeWidth = 2.2.dp
                )
            } else {
                Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(24.dp))
            }
            Column {
                Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = accent, maxLines = 1)
            }
        }
    }
}
