package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.example.data.*
import com.example.localization.AppStrings
import com.example.ui.UiState
import com.example.ui.components.*
import com.example.ui.screens.reels.ReelVideoPlayerBox
import com.example.ui.theme.*
import java.util.Locale

private fun formatCompactMetric(value: Long): String {
    return when {
        value >= 1_000_000L -> String.format(Locale.US, "%.1fM", value / 1_000_000.0).replace(".0M", "M")
        value >= 1_000L -> String.format(Locale.US, "%.1fK", value / 1_000.0).replace(".0K", "K")
        else -> value.toString()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    currentUser: PrivateUser,
    postsState: UiState<List<Post>>,
    savedPostIds: Set<String> = emptySet(),
    savedReelIds: Set<String> = emptySet(),
    likedPostIds: Set<String> = emptySet(),
    likedCommentIds: Set<String> = emptySet(),
    activeCommentPostId: String? = null,
    postComments: List<Comment> = emptyList(),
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
    onOpenFriends: () -> Unit = {},
    onOpenSubscription: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleLikePost: (String) -> Unit = {},
    onOpenComments: (String?) -> Unit = {},
    onAddComment: (postId: String, text: String, replyToCommentId: String, replyToAuthorName: String) -> Unit = { _, _, _, _ -> },
    onToggleLikeComment: (String) -> Unit = {},
    onEditComment: (commentId: String, newText: String, onDone: () -> Unit) -> Unit = { _, _, d -> d() },
    onReactComment: (commentId: String, emoji: String) -> Unit = { _, _ -> },
    onDeleteComment: (String) -> Unit = {},
    onReportComment: (commentId: String, reason: String, details: String) -> Unit = { _, _, _ -> },
    onToggleSavePost: (String) -> Unit = {},
    onEditPostCaption: (postId: String, newCaption: String, onDone: () -> Unit) -> Unit = { _, _, d -> d() },
    onDeletePost: (String) -> Unit = {},
    onSharePost: (String) -> Unit = {},
    onSharePostToChat: (chatId: String?, peerId: String?, peerName: String?, post: Post, onDone: () -> Unit) -> Unit = { _, _, _, _, d -> d() },
    onHidePost: (String) -> Unit = {},
    onOpenUserProfile: (String) -> Unit = {},
    onShowMessage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Posts, 1=Dashboard, 2=Photos, 3=About
    var selectedPostForOptions by remember { mutableStateOf<Post?>(null) }
    var editingPost by remember { mutableStateOf<Post?>(null) }
    var confirmDeletePost by remember { mutableStateOf<Post?>(null) }
    var sharingPostToChat by remember { mutableStateOf<Post?>(null) }
    var showMoreOptionsSheet by remember { mutableStateOf(false) }
    var previewPhotoUrl by remember { mutableStateOf<String?>(null) }

    val myPosts = remember(postsState, currentUser.userId) {
        ((postsState as? UiState.Success)?.data ?: emptyList())
            .filter { it.authorId == currentUser.userId }
    }
    val photoPosts = remember(myPosts) {
        myPosts.filter { it.mediaType == "image" && it.mediaUrl.isNotBlank() }
    }
    val country = remember(currentUser.countryCode) { GlobalCountries.byCode(currentUser.countryCode) }
    val displayName = currentUser.displayName.ifBlank { currentUser.username.ifBlank { "WeApp Creator" } }
    val creatorCategory = remember(currentUser.work) {
        currentUser.work.takeIf { it.isNotBlank() } ?: "Digital creator"
    }
    val totalLikes = remember(myPosts) { myPosts.sumOf { it.likesCount } }
    val totalComments = remember(myPosts) { myPosts.sumOf { it.commentsCount } }
    val totalShares = remember(myPosts) { myPosts.sumOf { it.sharesCount } }
    val totalEngagement = totalLikes + totalComments + totalShares
    val isProOrVip = !currentUser.plan.equals("FREE", ignoreCase = true)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // 1. Facebook Cover Photo + Bottom-Left Overlapping Avatar + Top Bar Controls
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(188.dp)
                        .background(WeBrandGradient)
                        .clickable { onOpenEditProfile() }
                ) {
                    if (currentUser.coverPhotoUrl.isNotBlank()) {
                        val coverRequest = rememberWeAppImageRequest(currentUser.coverPhotoUrl)
                        AsyncImage(
                            model = coverRequest,
                            contentDescription = "Cover photo",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)
                                )
                            )
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.42f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    tint = WePurpleLight,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Professional Profile",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Surface(
                            color = Color.Black.copy(alpha = 0.42f),
                            shape = CircleShape
                        ) {
                            WeAppIconButton(
                                onClick = onOpenSettings,
                                spinnerColor = Color.White,
                                modifier = Modifier.testTag("profile_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = strings.settingsTitle,
                                    tint = Color.White
                                )
                            }
                        }
                    }

                    // Bottom-right cover edit camera pill (Facebook style)
                    Surface(
                        color = Color.Black.copy(alpha = 0.56f),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 14.dp, bottom = 12.dp)
                            .minimumInteractiveComponentSize()
                            .clickable { onOpenEditProfile() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PhotoCamera,
                                contentDescription = "Change cover photo",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Edit cover",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Bottom-Left Overlapping Profile Photo with cutout ring + camera badge
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 16.dp)
                        .size(112.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.background)
                            .padding(4.dp)
                            .clickable { onOpenEditProfile() }
                    ) {
                        WeAppAvatar(
                            name = displayName,
                            size = 104.dp,
                            highlightBorder = true,
                            photoUrl = currentUser.photoUrl
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = WePurple,
                        border = BorderStroke(2.dp, MaterialTheme.colorScheme.background),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(34.dp)
                            .clickable { onOpenEditProfile() }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.PhotoCamera,
                                contentDescription = "Change profile photo",
                                tint = Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
        }

        // 2. Facebook Professional Identity Header (Name, Verified/PRO, Category, Followers/Following, Bio)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isProOrVip || currentUser.emailVerified) {
                        Icon(
                            imageVector = Icons.Filled.Verified,
                            contentDescription = "Verified creator",
                            tint = WePurple,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    PlanBadge(currentUser.plan)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "@${currentUser.username}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium
                    )
                    Text("•", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(
                        color = WePurple.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = creatorCategory,
                            style = MaterialTheme.typography.labelMedium,
                            color = WePurple,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (isProOrVip) {
                        Surface(
                            color = WeEmerald.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "PRO Active",
                                style = MaterialTheme.typography.labelSmall,
                                color = WeEmerald,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                // Bold Facebook Followers • Following • Posts summary
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)) {
                            append(formatCompactMetric(currentUser.followersCount))
                        }
                        append(" ${strings.followersLabel.lowercase(Locale.getDefault())}  •  ")
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)) {
                            append(formatCompactMetric(currentUser.followingCount))
                        }
                        append(" following  •  ")
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)) {
                            append(formatCompactMetric(currentUser.postsCount.coerceAtLeast(myPosts.size.toLong())))
                        }
                        append(" ${strings.postsLabel.lowercase(Locale.getDefault())}")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable { selectedTab = 1 }
                )

                if (currentUser.bio.isNotBlank()) {
                    Text(
                        text = currentUser.bio,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // 3. Facebook Professional Action Buttons Row: [See dashboard] [Edit profile] [...]
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WeAppButton(
                    onClick = { selectedTab = if (selectedTab == 1) 0 else 1 },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1.15f)
                        .testTag("profile_dashboard_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Insights,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (selectedTab == 1) "View posts" else "See dashboard",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FilledTonalButton(
                    onClick = onOpenEditProfile,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("profile_edit_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Edit profile",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FilledTonalIconButton(
                    onClick = { showMoreOptionsSheet = true },
                    shape = RoundedCornerShape(12.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("profile_more_options_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreHoriz,
                        contentDescription = "More profile options"
                    )
                }
            }
        }

        // 4. Facebook Profile Navigation Tabs: Posts | Dashboard | Photos | About
        item {
            Spacer(Modifier.height(6.dp))
            val tabs = listOf("Posts", "Dashboard", "Photos", "About")
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = WePurple
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        modifier = Modifier.testTag("profile_tab_${title.lowercase(Locale.US)}"),
                        text = {
                            Text(
                                text = title,
                                fontWeight = if (selectedTab == index) FontWeight.Bold else FontWeight.Medium,
                                color = if (selectedTab == index) WePurple else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        }

        // 5. Tab Content
        when (selectedTab) {
            0 -> {
                // Compact Professional Dashboard Insight Card (Facebook Professional Mode)
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .clickable { selectedTab = 1 },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, WePurple.copy(alpha = 0.25f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(WePurple.copy(alpha = 0.09f), WePink.copy(alpha = 0.07f))
                                    )
                                )
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = WePurple.copy(alpha = 0.16f),
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Filled.BarChart,
                                                contentDescription = null,
                                                tint = WePurple,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    Column {
                                        Text(
                                            text = "Professional dashboard",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Insights, monetization & creator tools",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Filled.ChevronRight,
                                    contentDescription = "Open dashboard",
                                    tint = WePurple
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                MiniDashboardStat(
                                    label = "Engagement",
                                    value = formatCompactMetric(totalEngagement),
                                    modifier = Modifier.weight(1f)
                                )
                                MiniDashboardStat(
                                    label = "Followers",
                                    value = formatCompactMetric(currentUser.followersCount),
                                    modifier = Modifier.weight(1f)
                                )
                                MiniDashboardStat(
                                    label = "WeCoins",
                                    value = formatCompactMetric(currentUser.coins),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Details (Facebook Intro Card)
                item {
                    FacebookDetailsCard(
                        currentUser = currentUser,
                        creatorCategory = creatorCategory,
                        onEditDetails = onOpenEditProfile
                    )
                }

                // Posts Section Header
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Posts",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${myPosts.size} ${if (myPosts.size == 1) "post" else "posts"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (myPosts.isEmpty()) {
                    item {
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            WeAppEmptyState(
                                icon = Icons.Filled.Article,
                                title = strings.noPostsYet,
                                subtitle = strings.whatsOnYourMind
                            )
                        }
                    }
                } else {
                    items(myPosts, key = { it.id }) { post ->
                        FacebookStyleProfilePostCard(
                            post = post,
                            authorName = displayName,
                            authorPhotoUrl = currentUser.photoUrl,
                            authorPlan = currentUser.plan,
                            isLiked = post.id in likedPostIds,
                            onLikeClick = { onToggleLikePost(post.id) },
                            onCommentClick = { onOpenComments(post.id) },
                            onShareClick = { sharingPostToChat = post },
                            onMoreClick = { selectedPostForOptions = post },
                            onPhotoClick = { previewPhotoUrl = post.mediaUrl }
                        )
                    }
                }
            }

            1 -> {
                // Tab 1: Full Facebook Professional Dashboard
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = WePurple.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, WePurple.copy(alpha = 0.28f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = WePurple,
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.Insights,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Professional dashboard",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "$creatorCategory • Performance & creator tools",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Text(
                            text = "Performance",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            DashboardMetricCard(
                                title = "Post engagement",
                                value = formatCompactMetric(totalEngagement),
                                footnote = "${formatCompactMetric(totalLikes)} likes • ${formatCompactMetric(totalComments)} comments",
                                icon = Icons.Filled.TrendingUp,
                                accent = WePurple,
                                modifier = Modifier.weight(1f)
                            )
                            DashboardMetricCard(
                                title = "Followers",
                                value = formatCompactMetric(currentUser.followersCount),
                                footnote = "Following ${formatCompactMetric(currentUser.followingCount)}",
                                icon = Icons.Filled.People,
                                accent = WePurple,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            DashboardMetricCard(
                                title = "Content shared",
                                value = formatCompactMetric(myPosts.size.toLong()),
                                footnote = "${formatCompactMetric(totalShares)} total shares",
                                icon = Icons.Filled.DynamicFeed,
                                accent = WePurple,
                                modifier = Modifier.weight(1f)
                            )
                            DashboardMetricCard(
                                title = "WeCoins balance",
                                value = GlobalFormatters.formatCoinsValue(currentUser.coins, country),
                                footnote = "${currentUser.rankPoints} rank points",
                                icon = Icons.Filled.MonetizationOn,
                                accent = Color(0xFFD97706),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Text(
                            text = "Creator Tools & Monetization",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )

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
                                subtitle = if (isProOrVip) "PRO Active" else currentUser.plan,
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
                                accent = WePurple,
                                modifier = Modifier.weight(1f),
                                testTag = "profile_marketplace_card",
                                onClick = onOpenMarketplace
                            )
                            ProfileActionCard(
                                icon = Icons.Filled.LiveTv,
                                title = strings.liveTitle,
                                subtitle = "Creator Studio",
                                accent = WeRose,
                                modifier = Modifier.weight(1f),
                                testTag = "profile_live_card",
                                onClick = onOpenLive
                            )
                        }

                        val totalSaved = savedPostIds.size + savedReelIds.size
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ProfileActionCard(
                                icon = Icons.Filled.People,
                                title = "Find Friends",
                                subtitle = "People & requests",
                                accent = WePurple,
                                modifier = Modifier.weight(1f),
                                testTag = "profile_friends_card",
                                onClick = onOpenFriends
                            )
                            ProfileActionCard(
                                icon = Icons.Filled.Bookmark,
                                title = "Saved",
                                subtitle = if (totalSaved == 0) "Bookmarks" else "$totalSaved saved",
                                accent = WePurple,
                                modifier = Modifier.weight(1f),
                                testTag = "profile_saved_card",
                                onClick = onOpenSavedPosts
                            )
                        }
                    }
                }
            }

            2 -> {
                // Tab 2: Photos 3x3 Grid
                if (photoPosts.isEmpty()) {
                    item {
                        Box(Modifier.padding(16.dp)) {
                            WeAppEmptyState(
                                icon = Icons.Outlined.PhotoLibrary,
                                title = "No Photos Yet",
                                subtitle = "Photos from your posts will appear here."
                            )
                        }
                    }
                } else {
                    val rows = photoPosts.chunked(3)
                    item { Spacer(Modifier.height(10.dp)) }
                    items(rows) { rowPosts ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            rowPosts.forEach { post ->
                                val req = rememberWeAppImageRequest(post.mediaUrl)
                                AsyncImage(
                                    model = req,
                                    contentDescription = "Profile photo item",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { previewPhotoUrl = post.mediaUrl }
                                )
                            }
                            repeat(3 - rowPosts.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            3 -> {
                // Tab 3: About
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "About",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                AboutDetailRow(
                                    icon = Icons.Filled.Info,
                                    title = "Category",
                                    value = creatorCategory
                                )
                                if (currentUser.work.isNotBlank()) {
                                    AboutDetailRow(
                                        icon = Icons.Filled.Work,
                                        title = "Work",
                                        value = currentUser.work
                                    )
                                }
                                if (currentUser.education.isNotBlank()) {
                                    AboutDetailRow(
                                        icon = Icons.Filled.School,
                                        title = "Education",
                                        value = currentUser.education
                                    )
                                }
                                AboutDetailRow(
                                    icon = Icons.Filled.LocationOn,
                                    title = "Lives in",
                                    value = "${currentUser.countryFlag} ${currentUser.city.ifBlank { currentUser.countryName }}, ${currentUser.countryName}"
                                )
                                if (currentUser.relationshipStatus.isNotBlank()) {
                                    AboutDetailRow(
                                        icon = Icons.Filled.Favorite,
                                        title = "Relationship",
                                        value = currentUser.relationshipStatus
                                    )
                                }
                                if (currentUser.website.isNotBlank()) {
                                    AboutDetailRow(
                                        icon = Icons.Filled.Link,
                                        title = "Website",
                                        value = currentUser.website
                                    )
                                }
                                AboutDetailRow(
                                    icon = Icons.Filled.WorkspacePremium,
                                    title = "Creator Plan",
                                    value = if (isProOrVip) "PRO Active (${currentUser.plan})" else "Standard (FREE)"
                                )

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                FilledTonalButton(
                                    onClick = onOpenEditProfile,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = WePurple.copy(alpha = 0.12f),
                                        contentColor = WePurple
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Edit public details", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // More Profile Options Sheet
    if (showMoreOptionsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMoreOptionsSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Profile & Creator Tools",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                ProfileSheetOption(
                    icon = Icons.Filled.Insights,
                    label = "Professional Dashboard",
                    tint = WePurple,
                    onClick = {
                        showMoreOptionsSheet = false
                        selectedTab = 1
                    }
                )
                ProfileSheetOption(
                    icon = Icons.Filled.Bookmark,
                    label = "Saved (${savedPostIds.size + savedReelIds.size})",
                    tint = WePurple,
                    onClick = {
                        showMoreOptionsSheet = false
                        onOpenSavedPosts()
                    }
                )
                ProfileSheetOption(
                    icon = Icons.Filled.AccountBalanceWallet,
                    label = "${strings.walletTitle} (${GlobalFormatters.formatCoinsValue(currentUser.coins, country)})",
                    tint = Color(0xFFD97706),
                    onClick = {
                        showMoreOptionsSheet = false
                        onOpenWallet()
                    }
                )
                ProfileSheetOption(
                    icon = Icons.Filled.WorkspacePremium,
                    label = if (isProOrVip) "PRO Active • Manage Plan" else "Upgrade to PRO",
                    tint = WePurple,
                    onClick = {
                        showMoreOptionsSheet = false
                        onOpenSubscription()
                    }
                )
                ProfileSheetOption(
                    icon = Icons.Filled.Storefront,
                    label = strings.marketplaceTitle,
                    tint = WePurple,
                    onClick = {
                        showMoreOptionsSheet = false
                        onOpenMarketplace()
                    }
                )
                ProfileSheetOption(
                    icon = Icons.Filled.People,
                    label = "Find Friends",
                    tint = WePurple,
                    onClick = {
                        showMoreOptionsSheet = false
                        onOpenFriends()
                    }
                )
                ProfileSheetOption(
                    icon = Icons.Filled.LiveTv,
                    label = "${strings.liveTitle} Studio",
                    tint = WeRose,
                    onClick = {
                        showMoreOptionsSheet = false
                        onOpenLive()
                    }
                )
                ProfileSheetOption(
                    icon = Icons.Filled.Link,
                    label = "Copy Profile Link",
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        clipboard.setText(AnnotatedString("https://weapp-ynwd.onrender.com/user/${currentUser.username}"))
                        showMoreOptionsSheet = false
                        onShowMessage("Profile link copied")
                    }
                )
                ProfileSheetOption(
                    icon = Icons.Filled.Settings,
                    label = strings.settingsTitle,
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        showMoreOptionsSheet = false
                        onOpenSettings()
                    }
                )
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    // Fullscreen Photo Preview Dialog
    previewPhotoUrl?.let { imgUrl ->
        Dialog(onDismissRequest = { previewPhotoUrl = null }) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black)
            ) {
                val req = rememberWeAppImageRequest(imgUrl)
                AsyncImage(
                    model = req,
                    contentDescription = "Full photo preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 240.dp, max = 520.dp)
                )
                IconButton(
                    onClick = { previewPhotoUrl = null },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(48.dp)
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close preview", tint = Color.White)
                }
            }
        }
    }

    selectedPostForOptions?.let { post ->
        PostOptionsPinkSheet(
            post = post,
            isSelf = true,
            isSaved = post.id in savedPostIds,
            s = strings,
            onDismiss = { selectedPostForOptions = null },
            onCopyCaption = {
                clipboard.setText(AnnotatedString(post.content))
                onShowMessage(strings.copied)
            },
            onSaveToggle = { onToggleSavePost(post.id) },
            onEditCaption = { editingPost = post },
            onDeletePost = { confirmDeletePost = post },
            onShareToChat = { sharingPostToChat = post },
            onShareOutsideWeApp = {
                onSharePost(post.id)
                sharePostToWhatsApp(context, post)
            },
            onHidePost = { onHidePost(post.id) },
            onReportPost = {},
            onBlockUser = {}
        )
    }

    confirmDeletePost?.let { post ->
        ConfirmActionDialog(
            title = strings.deletePost,
            message = strings.deletePostWarning,
            confirmLabel = strings.confirm,
            cancelLabel = strings.cancel,
            isDestructive = true,
            testTagPrefix = "profile_delete_post_${post.id}",
            onDismiss = { confirmDeletePost = null },
            onConfirm = { onDeletePost(post.id) }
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

    if (activeCommentPostId != null) {
        key(activeCommentPostId) {
            val targetPost = myPosts.firstOrNull { it.id == activeCommentPostId }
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
                onShowMessage = onShowMessage,
                publicUsers = (publicUsersState as? UiState.Success)?.data ?: emptyList(),
                currentUsername = currentUser.username,
                onOpenUserProfile = onOpenUserProfile
            )
        }
    }
}

@Composable
private fun MiniDashboardStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold,
            color = WePurple
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FacebookDetailsCard(
    currentUser: PrivateUser,
    creatorCategory: String,
    onEditDetails: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Details",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            DetailIntroLine(
                icon = Icons.Filled.Info,
                text = "Profile • $creatorCategory",
                highlight = true
            )
            if (currentUser.work.isNotBlank()) {
                DetailIntroLine(icon = Icons.Filled.Work, text = "Works as ${currentUser.work}")
            }
            if (currentUser.education.isNotBlank()) {
                DetailIntroLine(icon = Icons.Filled.School, text = "Studied at ${currentUser.education}")
            }
            DetailIntroLine(
                icon = Icons.Filled.LocationOn,
                text = "Lives in ${currentUser.city.ifBlank { currentUser.countryName }}, ${currentUser.countryName}"
            )
            if (currentUser.relationshipStatus.isNotBlank()) {
                DetailIntroLine(icon = Icons.Filled.Favorite, text = currentUser.relationshipStatus)
            }
            if (currentUser.website.isNotBlank()) {
                DetailIntroLine(icon = Icons.Filled.Link, text = currentUser.website)
            }

            FilledTonalButton(
                onClick = onEditDetails,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = WePurple.copy(alpha = 0.10f),
                    contentColor = WePurple
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text("Edit public details", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun DetailIntroLine(
    icon: ImageVector,
    text: String,
    highlight: Boolean = false
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (highlight) WePurple else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun AboutDetailRow(
    icon: ImageVector,
    title: String,
    value: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = WePurple.copy(alpha = 0.10f),
            modifier = Modifier.size(36.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = WePurple, modifier = Modifier.size(18.dp))
            }
        }
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun DashboardMetricCard(
    title: String,
    value: String,
    footnote: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(18.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = footnote,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FacebookStyleProfilePostCard(
    post: Post,
    authorName: String,
    authorPhotoUrl: String,
    authorPlan: String,
    isLiked: Boolean,
    onLikeClick: () -> Unit,
    onCommentClick: () -> Unit,
    onShareClick: () -> Unit,
    onMoreClick: () -> Unit,
    onPhotoClick: () -> Unit
) {
    val privacyIcon = when (post.postPrivacy) {
        "Only Me" -> Icons.Filled.Lock
        "Friends Only" -> Icons.Filled.Group
        else -> Icons.Filled.Public
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = {},
                onLongClick = onMoreClick
            ),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                WeAppAvatar(name = authorName, size = 40.dp, photoUrl = authorPhotoUrl)
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = authorName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        PlanBadge(authorPlan)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = buildString {
                                append("${GlobalFormatters.formatRelativeTime(post.createdAt)} • ${post.category}")
                                if (post.isEdited) append(" • Edited")
                                append(" •")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            imageVector = privacyIcon,
                            contentDescription = post.postPrivacy,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onMoreClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("profile_post_more_${post.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreHoriz,
                        contentDescription = "Post options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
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
                        .heightIn(min = 160.dp, max = 260.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onPhotoClick() },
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
                            shape = CircleShape,
                            color = WePurple.copy(alpha = 0.88f),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(54.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Play video",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${post.likesCount} likes",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${post.commentsCount} comments  •  ${post.sharesCount} shares",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                PostFooterButton(
                    icon = if (isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                    label = "Like",
                    tint = if (isLiked) WePink else MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onLikeClick,
                    modifier = Modifier.weight(1f)
                )
                PostFooterButton(
                    icon = Icons.Outlined.ChatBubbleOutline,
                    label = "Comment",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onCommentClick,
                    modifier = Modifier.weight(1f)
                )
                PostFooterButton(
                    icon = Icons.Outlined.Share,
                    label = "Share",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onShareClick,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun PostFooterButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = tint
        )
    }
}

@Composable
private fun ProfileSheetOption(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium
        )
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
                Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
