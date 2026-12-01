package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.*
import com.example.localization.AppStrings
import com.example.ui.MainViewModel
import com.example.ui.UiState
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeFeedScreen(
    currentUser: PrivateUser,
    storiesState: UiState<List<Story>>,
    postsState: UiState<List<Post>>,
    feedFilter: GlobalFeedFilter,
    likedPostIds: Set<String>,
    hiddenPostIds: Set<String>,
    followingIds: Set<String>,
    safetyList: List<SafetyListEntry>,
    unreadNotificationsCount: Int,
    showFewerAds: Boolean,
    activeCommentPostId: String?,
    postComments: List<Comment>,
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onSelectFeedFilter: (GlobalFeedFilter) -> Unit,
    onCreateStory: (caption: String, accentStyle: String) -> Unit,
    onCreatePost: (content: String, category: String, mediaUrl: String, mediaType: String) -> Unit,
    onToggleLike: (String) -> Unit,
    onOpenComments: (String?) -> Unit,
    onAddComment: (postId: String, text: String) -> Unit,
    onSharePost: (String) -> Unit,
    onToggleFollow: (targetUserId: String, targetName: String) -> Unit,
    onHidePost: (String) -> Unit,
    onMuteUser: (targetUserId: String, targetName: String) -> Unit,
    onBlockUser: (targetUserId: String, targetName: String) -> Unit,
    onReportPost: (postId: String, reason: String, details: String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenLive: () -> Unit,
    onOpenMarketplace: () -> Unit,
    onOpenWallet: () -> Unit,
    onOpenSubscription: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var postText by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("Social") }
    var selectedMediaUrl by remember { mutableStateOf("") }
    var selectedMediaType by remember { mutableStateOf("none") }
    var isProcessingMedia by remember { mutableStateOf(false) }
    var showVideoLinkDialog by remember { mutableStateOf(false) }
    var showStoryDialog by remember { mutableStateOf(false) }
    var viewingStory by remember { mutableStateOf<Story?>(null) }
    var reportingPostId by remember { mutableStateOf<String?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            isProcessingMedia = true
            scope.launch {
                val encoded = encodeResizedImageDataUri(context, uri)
                isProcessingMedia = false
                if (!encoded.isNullOrBlank()) {
                    selectedMediaUrl = encoded
                    selectedMediaType = "image"
                }
            }
        }
    }

    val categories = listOf("Social", "Gaming", "Music", "Tech", "Global")
    val blockedOrMutedIds = remember(safetyList) {
        safetyList.filter { it.listType == "blocked" || it.listType == "muted" }
            .map { it.targetUserId }
            .toSet()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top Header Bar
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            tonalElevation = 4.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = strings.appName,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(currentUser.countryFlag, style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = strings.tagline,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WeAppIconButton(
                        onClick = onOpenSearch,
                        modifier = Modifier.testTag("home_search_button")
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = strings.searchTitle)
                    }
                    WeAppIconButton(
                        onClick = onOpenNotifications,
                        modifier = Modifier.testTag("home_notifications_button")
                    ) {
                        BadgedBox(
                            badge = {
                                if (unreadNotificationsCount > 0) {
                                    Badge(containerColor = WeRose) {
                                        Text(
                                            text = unreadNotificationsCount.coerceAtMost(99).toString(),
                                            color = Color.White
                                        )
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.Notifications, contentDescription = strings.notificationsTitle)
                        }
                    }
                    WeAppIconButton(
                        onClick = onOpenLive,
                        modifier = Modifier.testTag("home_live_button")
                    ) {
                        Icon(Icons.Filled.LiveTv, contentDescription = strings.liveTitle, tint = WeRose)
                    }
                    val (walletLoading, handleWalletClick) = rememberButtonTapLoader(
                        isLoading = false,
                        autoTapLoading = true,
                        onClick = onOpenWallet
                    )
                    Surface(
                        color = WeGold.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .testTag("home_wallet_chip")
                            .clickable(enabled = !walletLoading, onClick = handleWalletClick)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (walletLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    color = WeGold,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Filled.MonetizationOn, contentDescription = strings.walletTitle, tint = WeGold, modifier = Modifier.size(16.dp))
                                Text(
                                    text = currentUser.coins.toString(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = WeGold,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    WeAppIconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("home_settings_button")
                    ) {
                        Icon(Icons.Outlined.Settings, contentDescription = strings.settingsTitle)
                    }
                }
            }
        }

        // Global Feed Filter Pills (For You, Following, Near Me, Trending)
        Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val filterItems = listOf(
                    GlobalFeedFilter.FOR_YOU to strings.feedForYou,
                    GlobalFeedFilter.FOLLOWING to strings.feedFollowing,
                    GlobalFeedFilter.NEAR_ME to "${currentUser.countryFlag} ${strings.feedNearMe}",
                    GlobalFeedFilter.TRENDING to "🔥 ${strings.feedTrending}"
                )
                items(filterItems) { (filter, label) ->
                    FilterChip(
                        selected = feedFilter == filter,
                        onClick = { onSelectFeedFilter(filter) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("feed_filter_${filter.name.lowercase()}")
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Stories Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.storiesTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    WeAppTextButton(onClick = onOpenMarketplace) {
                        Icon(Icons.Filled.Storefront, contentDescription = null, modifier = Modifier.size(16.dp), tint = WeBlue)
                        Spacer(Modifier.width(4.dp))
                        Text(strings.marketplaceTitle, color = WeBlue)
                    }
                }
                val stories = ((storiesState as? UiState.Success)?.data ?: emptyList())
                    .filter { it.authorId !in blockedOrMutedIds }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .testTag("add_story_button")
                                .width(72.dp)
                                .clickable { showStoryDialog = true }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .border(2.dp, WeBrandGradient, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = strings.addStory, tint = MaterialTheme.colorScheme.primary)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = strings.addStory,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    items(stories, key = { it.id }) { story ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(72.dp)
                                .clickable { viewingStory = story }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(CircleShape)
                                    .border(2.5.dp, WeBrandGradient, CircleShape)
                                    .padding(3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                WeAppAvatar(name = story.authorName, size = 54.dp)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = story.authorName,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Create Post Box
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            WeAppAvatar(
                                name = currentUser.displayName.ifBlank { currentUser.username },
                                size = 40.dp,
                                photoUrl = currentUser.photoUrl
                            )
                            OutlinedTextField(
                                value = postText,
                                onValueChange = { postText = it.take(1000) },
                                placeholder = { Text(strings.whatsOnYourMind) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("create_post_input"),
                                shape = RoundedCornerShape(16.dp),
                                maxLines = 4
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(categories) { cat ->
                                FilterChip(
                                    selected = selectedCategory == cat,
                                    onClick = { selectedCategory = cat },
                                    label = { Text(cat) }
                                )
                            }
                        }

                        if (isProcessingMedia) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(vertical = 4.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = WePurple,
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = "Preparing photo...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else if (selectedMediaUrl.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                            ) {
                                if (selectedMediaType == "image") {
                                    AsyncImage(
                                        model = selectedMediaUrl,
                                        contentDescription = "Selected post photo",
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 140.dp, max = 220.dp),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.PlayCircle,
                                            contentDescription = "Video attachment",
                                            tint = WePink,
                                            modifier = Modifier.size(28.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Video Attached",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = selectedMediaUrl,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        selectedMediaUrl = ""
                                        selectedMediaType = "none"
                                    },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(48.dp)
                                        .testTag("remove_post_media_button")
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = Color.Black.copy(alpha = 0.65f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Remove attachment",
                                            tint = Color.White,
                                            modifier = Modifier.padding(6.dp).size(18.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("pick_post_photo_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PhotoLibrary,
                                    contentDescription = "Add Photo",
                                    tint = WeEmerald,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Photo", style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = { showVideoLinkDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("add_post_video_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Videocam,
                                    contentDescription = "Add Video",
                                    tint = WePink,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Video", style = MaterialTheme.typography.labelMedium)
                            }
                            Spacer(Modifier.weight(1f))
                            WeAppGradientButton(
                                text = strings.postBtn,
                                icon = Icons.Filled.Send,
                                enabled = (postText.isNotBlank() || selectedMediaUrl.isNotBlank()) && !isProcessingMedia,
                                isLoading = MainViewModel.ACTION_CREATE_POST in loadingActions,
                                testTag = "publish_post_button",
                                onClick = {
                                    onCreatePost(postText.trim(), selectedCategory, selectedMediaUrl, selectedMediaType)
                                    postText = ""
                                    selectedMediaUrl = ""
                                    selectedMediaType = "none"
                                }
                            )
                        }
                        Text(
                            text = "${currentUser.countryFlag} ${currentUser.city} • ${currentUser.privacyPosts}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Subtle Free-Tier Promo Banner (Hidden automatically for PRO/VIP or Show Fewer Ads)
            if (currentUser.plan == "FREE" && !showFewerAds) {
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = WePurple.copy(alpha = 0.10f)),
                        border = BorderStroke(1.dp, WePurple.copy(alpha = 0.35f)),
                        modifier = Modifier.clickable(onClick = onOpenSubscription)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("WeApp PRO / VIP • Ad-Free", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                Text("Unlock bonus WeCoins, zero ads & global priority badge.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            WeAppOutlinedButton(
                                onClick = onOpenSubscription,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text(strings.upgradeBtn, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Posts Feed
            when (postsState) {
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
                            icon = Icons.Outlined.CloudOff,
                            title = "Feed Unavailable",
                            subtitle = postsState.message
                        )
                    }
                }
                is UiState.Success -> {
                    val basePosts = postsState.data.filter { post ->
                        val isSelf = post.authorId == currentUser.userId
                        val allowedByPrivacy = when (post.postPrivacy) {
                            "Only Me" -> isSelf
                            "Friends" -> isSelf || post.authorId in followingIds
                            else -> true
                        }
                        post.id !in hiddenPostIds &&
                            post.authorId !in blockedOrMutedIds &&
                            allowedByPrivacy
                    }
                    val posts = when (feedFilter) {
                        GlobalFeedFilter.FOR_YOU -> basePosts
                        GlobalFeedFilter.FOLLOWING -> basePosts.filter { it.authorId in followingIds || it.authorId == currentUser.userId }
                        GlobalFeedFilter.NEAR_ME -> basePosts.filter {
                            it.authorCountryCode.equals(currentUser.countryCode, ignoreCase = true) ||
                                it.authorCity.equals(currentUser.city, ignoreCase = true)
                        }
                        GlobalFeedFilter.TRENDING -> basePosts.sortedByDescending {
                            it.likesCount + (it.commentsCount * 2L) + (it.sharesCount * 3L)
                        }
                    }
                    if (posts.isEmpty()) {
                        item {
                            WeAppEmptyState(
                                icon = Icons.Outlined.DynamicFeed,
                                title = strings.noPostsYet,
                                subtitle = strings.whatsOnYourMind
                            )
                        }
                    } else {
                        items(posts, key = { it.id }) { post ->
                            PostCard(
                                post = post,
                                isSelf = post.authorId == currentUser.userId,
                                isLiked = post.id in likedPostIds,
                                isFollowing = post.authorId in followingIds,
                                isLikeLoading = "like_post_${post.id}" in loadingActions,
                                isShareLoading = "share_post_${post.id}" in loadingActions,
                                isFollowLoading = "follow_${post.authorId}" in loadingActions,
                                strings = strings,
                                onLike = { onToggleLike(post.id) },
                                onComment = { onOpenComments(post.id) },
                                onShare = {
                                    onSharePost(post.id)
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "${post.authorName} on WeApp: ${post.content}")
                                    }
                                    runCatching { context.startActivity(Intent.createChooser(shareIntent, strings.share)) }
                                },
                                onFollow = { onToggleFollow(post.authorId, post.authorName) },
                                onHide = { onHidePost(post.id) },
                                onMuteAuthor = { onMuteUser(post.authorId, post.authorName) },
                                onBlockAuthor = { onBlockUser(post.authorId, post.authorName) },
                                onReport = { reportingPostId = post.id }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showVideoLinkDialog) {
        var videoUrlInput by remember { mutableStateOf(if (selectedMediaType == "video") selectedMediaUrl else "") }
        AlertDialog(
            onDismissRequest = { showVideoLinkDialog = false },
            title = { Text("Attach Video Link") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Paste a video link (MP4 or streaming URL) to include in your post.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = videoUrlInput,
                        onValueChange = { videoUrlInput = it.take(500) },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("post_video_url_input")
                    )
                }
            },
            confirmButton = {
                WeAppButton(
                    onClick = {
                        val trimmed = videoUrlInput.trim()
                        if (trimmed.startsWith("http://", ignoreCase = true) ||
                            trimmed.startsWith("https://", ignoreCase = true)
                        ) {
                            selectedMediaUrl = trimmed
                            selectedMediaType = "video"
                            showVideoLinkDialog = false
                        }
                    },
                    enabled = videoUrlInput.trim().startsWith("http://", ignoreCase = true) ||
                        videoUrlInput.trim().startsWith("https://", ignoreCase = true)
                ) {
                    Text("Attach")
                }
            },
            dismissButton = {
                WeAppTextButton(onClick = { showVideoLinkDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showStoryDialog) {
        CreateStoryDialog(
            strings = strings,
            isLoading = MainViewModel.ACTION_CREATE_STORY in loadingActions,
            onDismiss = { showStoryDialog = false },
            onPublish = { caption, style ->
                onCreateStory(caption, style)
                showStoryDialog = false
            }
        )
    }

    viewingStory?.let { story ->
        AlertDialog(
            onDismissRequest = { viewingStory = null },
            confirmButton = {
                WeAppTextButton(onClick = { viewingStory = null }) { Text("Close") }
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WeAppAvatar(name = story.authorName, size = 36.dp)
                    Column {
                        Text(story.authorName, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${story.authorCity} • ${GlobalFormatters.formatRelativeTime(story.createdAt)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            text = {
                val bgColors = when (story.accentStyle) {
                    "blue" -> listOf(WeBlue, WeCyan)
                    "sunset" -> listOf(WeRose, WeGold)
                    "emerald" -> listOf(WeEmerald, WeBlue)
                    else -> listOf(WePurple, WeBlue)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Brush.linearGradient(bgColors))
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = story.caption,
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White
                    )
                }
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
        CommentsBottomSheet(
            title = strings.commentsTitle,
            comments = postComments,
            placeholder = strings.writeComment,
            sendLabel = strings.send,
            onDismiss = { onOpenComments(null) },
            onSend = { text -> onAddComment(activeCommentPostId, text) }
        )
    }
}

@Composable
fun PostCard(
    post: Post,
    isSelf: Boolean,
    isLiked: Boolean,
    isFollowing: Boolean,
    isLikeLoading: Boolean = false,
    isShareLoading: Boolean = false,
    isFollowLoading: Boolean = false,
    strings: AppStrings,
    onLike: () -> Unit,
    onComment: () -> Unit,
    onShare: () -> Unit,
    onFollow: () -> Unit,
    onHide: () -> Unit,
    onMuteAuthor: () -> Unit,
    onBlockAuthor: () -> Unit,
    onReport: () -> Unit
) {
    val timeLabel = remember(post.createdAt) { GlobalFormatters.formatRelativeTime(post.createdAt) }
    var menuExpanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("post_card_${post.id}"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    WeAppAvatar(name = post.authorName, size = 42.dp)
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = post.authorName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            PlanBadge(post.authorPlan)
                        }
                        Text(
                            text = "${post.authorCountryFlag} ${post.authorCity} • $timeLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!isSelf) {
                        WeAppOutlinedButton(
                            onClick = onFollow,
                            isLoading = isFollowLoading,
                            spinnerColor = if (isFollowing) WeEmerald else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("follow_button_${post.authorId}"),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, if (isFollowing) WeEmerald else WePurple)
                        ) {
                            Text(
                                text = if (isFollowing) strings.following else strings.follow,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isFollowing) WeEmerald else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Box {
                        WeAppIconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Post options")
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Hide Post") },
                                leadingIcon = { Icon(Icons.Outlined.VisibilityOff, null) },
                                onClick = {
                                    menuExpanded = false
                                    onHide()
                                }
                            )
                            if (!isSelf) {
                                DropdownMenuItem(
                                    text = { Text("Mute ${post.authorName}") },
                                    leadingIcon = { Icon(Icons.Outlined.VolumeOff, null) },
                                    onClick = {
                                        menuExpanded = false
                                        onMuteAuthor()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Block ${post.authorName}") },
                                    leadingIcon = { Icon(Icons.Outlined.Block, null, tint = WeRose) },
                                    onClick = {
                                        menuExpanded = false
                                        onBlockAuthor()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Report Post") },
                                    leadingIcon = { Icon(Icons.Outlined.Flag, null, tint = WeRose) },
                                    onClick = {
                                        menuExpanded = false
                                        onReport()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            AssistChip(
                onClick = {},
                label = { Text(post.category, style = MaterialTheme.typography.labelSmall) }
            )

            if (post.content.isNotBlank()) {
                Text(
                    text = post.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (post.mediaType == "image" && post.mediaUrl.isNotBlank()) {
                AsyncImage(
                    model = post.mediaUrl,
                    contentDescription = "Post photo by ${post.authorName}",
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 320.dp)
                        .clip(RoundedCornerShape(14.dp)),
                    contentScale = ContentScale.Crop
                )
            } else if (post.mediaType == "video" && post.mediaUrl.isNotBlank()) {
                val postContext = LocalContext.current
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            runCatching {
                                postContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(post.mediaUrl)))
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(WeBrandGradient),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = "Watch video",
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Watch Video Attachment",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = post.mediaUrl,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.OpenInNew,
                            contentDescription = "Open video",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                WeAppTextButton(
                    onClick = onLike,
                    isLoading = isLikeLoading,
                    spinnerColor = if (isLiked) WeRose else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("like_post_${post.id}")
                ) {
                    Icon(
                        imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = strings.like,
                        tint = if (isLiked) WeRose else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${post.likesCount}",
                        color = if (isLiked) WeRose else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                WeAppTextButton(
                    onClick = onComment,
                    modifier = Modifier.testTag("comment_post_${post.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ChatBubbleOutline,
                        contentDescription = strings.comment,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${post.commentsCount}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                WeAppTextButton(
                    onClick = onShare,
                    isLoading = isShareLoading,
                    modifier = Modifier.testTag("share_post_${post.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = strings.share,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${post.sharesCount}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun ReportContentDialog(
    title: String,
    onDismiss: () -> Unit,
    onSubmit: (reason: String, details: String) -> Unit
) {
    var selectedReason by remember { mutableStateOf(ReportReasons.all.first()) }
    var details by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Select reason:", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ReportReasons.all) { reason ->
                        FilterChip(
                            selected = selectedReason == reason,
                            onClick = { selectedReason = reason },
                            label = { Text(reason) }
                        )
                    }
                }
                OutlinedTextField(
                    value = details,
                    onValueChange = { details = it.take(500) },
                    label = { Text("Additional details (optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            WeAppButton(
                onClick = { onSubmit(selectedReason, details) },
                colors = ButtonDefaults.buttonColors(containerColor = WeRose)
            ) {
                Text("Submit Report", color = Color.White)
            }
        },
        dismissButton = { WeAppTextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun CreateStoryDialog(
    strings: AppStrings,
    isLoading: Boolean = false,
    onDismiss: () -> Unit,
    onPublish: (caption: String, style: String) -> Unit
) {
    var caption by remember { mutableStateOf("") }
    var style by remember { mutableStateOf("purple") }
    val styles = listOf("purple", "blue", "sunset", "emerald")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.addStory) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it.take(120) },
                    placeholder = { Text(strings.whatsOnYourMind) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    styles.forEach { s ->
                        FilterChip(
                            selected = style == s,
                            onClick = { style = s },
                            label = { Text(s.replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            WeAppButton(
                onClick = { if (caption.isNotBlank()) onPublish(caption, style) },
                enabled = caption.isNotBlank(),
                isLoading = isLoading
            ) {
                Text(strings.postBtn)
            }
        },
        dismissButton = {
            WeAppTextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsBottomSheet(
    title: String,
    comments: List<Comment>,
    placeholder: String,
    sendLabel: String,
    onDismiss: () -> Unit,
    onSend: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (comments.isEmpty()) {
                Text(
                    text = "No comments yet. Start the conversation!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(comments, key = { it.id }) { comment ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            WeAppAvatar(name = comment.authorName, size = 32.dp)
                            Column {
                                Text(comment.authorName, style = MaterialTheme.typography.labelLarge)
                                Text(comment.text, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(400) },
                    placeholder = { Text(placeholder) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                )
                WeAppIconButton(
                    onClick = {
                        if (text.isNotBlank()) {
                            onSend(text)
                            text = ""
                        }
                    },
                    enabled = text.isNotBlank()
                ) {
                    Icon(Icons.Filled.Send, contentDescription = sendLabel, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

private suspend fun encodeResizedImageDataUri(context: Context, uri: Uri): String? =
    withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@runCatching null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val maxDim = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sampleSize = 1
            while (maxDim / sampleSize > 1200) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
                ?: return@runCatching null
            val scale = 800f / max(decoded.width, decoded.height).coerceAtLeast(1)
            val finalBitmap = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * scale).roundToInt().coerceAtLeast(1),
                    (decoded.height * scale).roundToInt().coerceAtLeast(1),
                    true
                )
            } else {
                decoded
            }
            val out = ByteArrayOutputStream()
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, 78, out)
            if (finalBitmap !== decoded) decoded.recycle()
            finalBitmap.recycle()
            val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            "data:image/jpeg;base64,$b64"
        }.getOrNull()
    }
