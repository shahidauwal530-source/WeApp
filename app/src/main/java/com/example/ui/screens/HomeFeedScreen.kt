package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import com.example.ui.components.WeAppFullScreenOverlay
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.example.localization.stringsFor
import com.example.ui.MainViewModel
import com.example.ui.UiState
import com.example.ui.components.*
import com.example.ui.screens.reels.ReelVideoPlayerBox
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeFeedScreen(
    currentUser: PrivateUser,
    statusesState: UiState<List<StatusItem>>,
    postsState: UiState<List<Post>>,
    feedFilter: GlobalFeedFilter,
    likedPostIds: Set<String>,
    savedPostIds: Set<String> = emptySet(),
    likedCommentIds: Set<String> = emptySet(),
    hiddenPostIds: Set<String>,
    followingIds: Set<String>,
    safetyList: List<SafetyListEntry>,
    publicUsersState: UiState<List<PublicUser>> = UiState.Success(emptyList()),
    chatsState: UiState<List<ChatThread>> = UiState.Success(emptyList()),
    unreadNotificationsCount: Int,
    showFewerAds: Boolean,
    activeCommentPostId: String?,
    postComments: List<Comment>,
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    hasMorePosts: Boolean = false,
    isLoadingMorePosts: Boolean = false,
    isRefreshingHome: Boolean = false,
    pendingNewPostsCount: Int = 0,
    onRefreshHome: () -> Unit = {},
    onLoadMorePosts: () -> Unit = {},
    onSelectFeedFilter: (GlobalFeedFilter) -> Unit,
    onCreateStatus: (mediaType: String, mediaUrl: String, text: String, backgroundColor: String, onDone: () -> Unit) -> Unit = { _, _, _, _, d -> d() },
    onMarkStatusViewed: (String) -> Unit = {},
    onDeleteStatus: (String) -> Unit = {},
    onReplyToStatus: (authorId: String, authorName: String, replyText: String) -> Unit = { _, _, _ -> },
    onCreatePost: (content: String, category: String, mediaUrl: String, mediaType: String, privacy: String) -> Unit,
    onRetryOutboxItem: (String) -> Unit = {},
    onDeleteOutboxItem: (String) -> Unit = {},
    onToggleLike: (String) -> Unit,
    onToggleSavePost: (String) -> Unit = {},
    onEditPostCaption: (postId: String, newCaption: String, onDone: () -> Unit) -> Unit = { _, _, d -> d() },
    onDeletePost: (String) -> Unit = {},
    onOpenComments: (String?) -> Unit,
    onAddComment: (postId: String, text: String, replyToCommentId: String, replyToAuthorName: String) -> Unit,
    onToggleLikeComment: (String) -> Unit = {},
    onEditComment: (commentId: String, newText: String, onDone: () -> Unit) -> Unit = { _, _, d -> d() },
    onReactComment: (commentId: String, emoji: String) -> Unit = { _, _ -> },
    onDeleteComment: (String) -> Unit = {},
    onReportComment: (commentId: String, reason: String, details: String) -> Unit = { _, _, _ -> },
    onSharePost: (String) -> Unit,
    onSharePostToChat: (chatId: String?, peerId: String?, peerName: String?, post: Post, onDone: () -> Unit) -> Unit = { _, _, _, _, d -> d() },
    onToggleFollow: (targetUserId: String, targetName: String) -> Unit,
    onStartChatWith: (peerId: String, peerName: String) -> Unit = { _, _ -> },
    onOpenUserProfile: (String) -> Unit = {},
    onHidePost: (String) -> Unit,
    onMuteUser: (targetUserId: String, targetName: String) -> Unit,
    onUnmuteUser: (targetUserId: String, targetName: String) -> Unit = { _, _ -> },
    onBlockUser: (targetUserId: String, targetName: String) -> Unit,
    onUnblockUser: (targetUserId: String, targetName: String) -> Unit = { _, _ -> },
    onReportUser: (targetUserId: String, reason: String, details: String) -> Unit = { _, _, _ -> },
    onReportPost: (postId: String, reason: String, details: String) -> Unit,
    onShowMessage: (String) -> Unit = {},
    onOpenFriends: () -> Unit = {},
    onOpenSearch: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenLive: () -> Unit,
    onOpenMarketplace: () -> Unit,
    onOpenWallet: () -> Unit,
    onOpenSubscription: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val feedListState = rememberLazyListState()
    var postText by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("Social") }
    val defaultPostPrivacy = remember(currentUser.privacyPosts) {
        when (currentUser.privacyPosts) {
            "Friends", "Friends Only" -> "Friends Only"
            "Friends of Friends" -> "Friends of Friends"
            "Only Me" -> "Only Me"
            else -> "Public"
        }
    }
    var selectedPrivacy by remember(currentUser.userId, defaultPostPrivacy) { mutableStateOf(defaultPostPrivacy) }
    var postLocation by remember(currentUser.city) { mutableStateOf(currentUser.city) }
    var showLocationInput by remember { mutableStateOf(false) }
    var showCreatePostScreen by remember { mutableStateOf(false) }
    var showHomeMoreMenu by remember { mutableStateOf(false) }
    var selectedMediaUrl by remember { mutableStateOf("") }
    var selectedMediaType by remember { mutableStateOf("none") }
    var previewVideoUri by remember { mutableStateOf<String?>(null) }
    var isProcessingMedia by remember { mutableStateOf(false) }
    var videoUploadProgress by remember { mutableFloatStateOf(0f) }
    var showVideoPickerSheet by remember { mutableStateOf(false) }
    var pendingCameraVideoUri by remember { mutableStateOf<Uri?>(null) }
    var showStatusComposer by remember { mutableStateOf(false) }
    var viewerStatuses by remember { mutableStateOf<List<StatusItem>?>(null) }
    var viewerInitialIndex by remember { mutableIntStateOf(0) }
    var reportingPostId by remember { mutableStateOf<String?>(null) }
    var editingPost by remember { mutableStateOf<Post?>(null) }
    var sharingPostToChat by remember { mutableStateOf<Post?>(null) }

    val shouldTriggerLoadMore by remember(hasMorePosts, isLoadingMorePosts) {
        derivedStateOf {
            val layoutInfo = feedListState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            hasMorePosts && !isLoadingMorePosts && totalItems > 0 && lastVisible >= totalItems - 3
        }
    }

    LaunchedEffect(shouldTriggerLoadMore) {
        if (shouldTriggerLoadMore) {
            onLoadMorePosts()
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            isProcessingMedia = false
            videoUploadProgress = 0f
            previewVideoUri = null
            selectedMediaUrl = uri.toString()
            selectedMediaType = "image"
        }
    }

    fun uploadSelectedVideo(uri: Uri) {
        showVideoPickerSheet = false
        isProcessingMedia = false
        previewVideoUri = uri.toString()
        selectedMediaUrl = uri.toString()
        selectedMediaType = "video"
        videoUploadProgress = 0f
    }

    val videoGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) uploadSelectedVideo(uri)
    }

    val captureVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        val uri = pendingCameraVideoUri
        if (success && uri != null) {
            uploadSelectedVideo(uri)
        }
    }

    fun launchVideoCamera() {
        val file = File(context.cacheDir, "weapp_post_video_${System.currentTimeMillis()}.mp4")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        pendingCameraVideoUri = uri
        captureVideoLauncher.launch(uri)
    }

    val videoCameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchVideoCamera()
        } else {
            onShowMessage("Camera permission is required to record video.")
        }
    }

    val categories = listOf("Social", "Gaming", "Music", "Tech", "Global")
    val blockedIds = remember(safetyList) {
        safetyList.filter { it.listType == "blocked" }
            .map { it.targetUserId }
            .toSet()
    }
    val blockedOrMutedIds = remember(safetyList) {
        safetyList.filter { it.listType == "blocked" || it.listType == "muted" }
            .map { it.targetUserId }
            .toSet()
    }
    val userPhotoById = remember(publicUsersState, currentUser.userId, currentUser.photoUrl) {
        val map = mutableMapOf<String, String>()
        (publicUsersState as? UiState.Success)?.data?.forEach { user ->
            if (user.photoUrl.isNotBlank()) map[user.userId] = user.photoUrl
        }
        if (currentUser.photoUrl.isNotBlank()) {
            map[currentUser.userId] = currentUser.photoUrl
        }
        map
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top Header Bar — 4 labeled actions on the right, fits cleanly at 360dp with no clipping
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            tonalElevation = 4.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = strings.appName,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp),
                        color = WeEmerald,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = currentUser.countryFlag,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1
                    )
                    if (!currentUser.plan.equals("FREE", ignoreCase = true)) {
                        Icon(
                            imageVector = Icons.Filled.Verified,
                            contentDescription = "PRO Active",
                            tint = WePurple,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // Strictly 4 items on top right: Search, Notifications (badge), Coins, Settings
                Row(
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HomeTopBarAction(
                        label = "Search",
                        testTag = "home_search_button",
                        onClick = onOpenSearch
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = strings.searchTitle,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    HomeTopBarAction(
                        label = "Alerts",
                        testTag = "home_notifications_button",
                        onClick = onOpenNotifications
                    ) {
                        BadgedBox(
                            badge = {
                                if (unreadNotificationsCount > 0) {
                                    Badge(containerColor = WeRose) {
                                        Text(
                                            text = unreadNotificationsCount.coerceAtMost(99).toString(),
                                            color = Color.White,
                                            fontSize = 9.sp,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Notifications,
                                contentDescription = strings.notificationsTitle,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }

                    val (walletLoading, handleWalletClick) = rememberButtonTapLoader(
                        isLoading = false,
                        autoTapLoading = true,
                        onClick = onOpenWallet
                    )
                    HomeTopBarAction(
                        label = "Coins",
                        testTag = "home_wallet_chip",
                        enabled = !walletLoading,
                        onClick = handleWalletClick
                    ) {
                        if (walletLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = WeGold,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MonetizationOn,
                                    contentDescription = strings.walletTitle,
                                    tint = WeGold,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = formatCompactCoins(currentUser.coins),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = WeGold,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    HomeTopBarAction(
                        label = "Settings",
                        testTag = "home_settings_button",
                        onClick = onOpenSettings
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = strings.settingsTitle,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        }

        // Top Feed Tabs ONLY: For You, Following, Near Me, Trending (no category chips on Home)
        Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val filterItems = listOf(
                    GlobalFeedFilter.FOR_YOU to strings.feedForYou,
                    GlobalFeedFilter.FOLLOWING to strings.feedFollowing,
                    GlobalFeedFilter.NEAR_ME to "${currentUser.countryFlag} ${strings.feedNearMe}",
                    GlobalFeedFilter.TRENDING to "🔥 ${strings.feedTrending}"
                )
                items(filterItems) { (filter, label) ->
                    val isSelected = feedFilter == filter
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectFeedFilter(filter) },
                        label = {
                            Text(
                                text = label,
                                maxLines = 1,
                                softWrap = false,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = WeEmerald,
                            selectedLabelColor = Color.White
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            selectedBorderColor = WeEmerald
                        ),
                        modifier = Modifier.testTag("feed_filter_${filter.name.lowercase()}")
                    )
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = isRefreshingHome,
            onRefresh = onRefreshHome,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            LazyColumn(
                state = feedListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
            // WhatsApp-style Status Row (My Status + Friends, 24h expiry) + More menu for moved features
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Status",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold
                    )
                    Box {
                        WeAppTextButton(
                            onClick = { showHomeMoreMenu = true },
                            modifier = Modifier.testTag("home_more_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GridView,
                                contentDescription = "More features",
                                modifier = Modifier.size(16.dp),
                                tint = WeEmerald
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("More", color = WeEmerald, maxLines = 1, softWrap = false)
                        }
                        DropdownMenu(
                            expanded = showHomeMoreMenu,
                            onDismissRequest = { showHomeMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Friends") },
                                leadingIcon = {
                                    Icon(Icons.Filled.People, contentDescription = null, tint = WePurple)
                                },
                                onClick = {
                                    showHomeMoreMenu = false
                                    onOpenFriends()
                                },
                                modifier = Modifier.testTag("home_friends_button")
                            )
                            DropdownMenuItem(
                                text = { Text(strings.liveTitle) },
                                leadingIcon = {
                                    Icon(Icons.Filled.LiveTv, contentDescription = null, tint = WeRose)
                                },
                                onClick = {
                                    showHomeMoreMenu = false
                                    onOpenLive()
                                },
                                modifier = Modifier.testTag("home_live_button")
                            )
                            DropdownMenuItem(
                                text = { Text(strings.marketplaceTitle) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Storefront, contentDescription = null, tint = WePurple)
                                },
                                onClick = {
                                    showHomeMoreMenu = false
                                    onOpenMarketplace()
                                }
                            )
                        }
                    }
                }
                val nowMs = System.currentTimeMillis()
                val activeStatuses = ((statusesState as? UiState.Success)?.data ?: emptyList())
                    .filter { st ->
                        st.authorId !in blockedOrMutedIds &&
                            (st.expiresAtMillis <= 0L || st.expiresAtMillis > nowMs)
                    }
                val myStatuses = activeStatuses.filter { it.authorId == currentUser.userId }
                val friendGroups = activeStatuses
                    .filter { it.authorId != currentUser.userId }
                    .groupBy { it.authorId }
                    .values
                    .toList()
                val orderedStatuses = myStatuses + friendGroups.flatten()

                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    item(key = "my_status_circle") {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .testTag("add_status_button")
                                .width(72.dp)
                                .clickable {
                                    if (myStatuses.isNotEmpty()) {
                                        viewerStatuses = orderedStatuses
                                        viewerInitialIndex = 0
                                    } else {
                                        showStatusComposer = true
                                    }
                                }
                        ) {
                            Box(modifier = Modifier.size(64.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(62.dp)
                                        .clip(CircleShape)
                                        .border(
                                            width = 2.5.dp,
                                            color = if (myStatuses.isNotEmpty()) WePink else MaterialTheme.colorScheme.outline,
                                            shape = CircleShape
                                        )
                                        .padding(3.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    WeAppAvatar(
                                        name = currentUser.displayName.ifBlank { currentUser.username },
                                        size = 54.dp,
                                        photoUrl = currentUser.photoUrl
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(WePink)
                                        .border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
                                        .clickable { showStatusComposer = true }
                                        .testTag("my_status_plus_badge"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = "Add Status",
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "My Status",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onOpenUserProfile(currentUser.userId) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                                    .testTag("my_status_profile_label")
                            )
                        }
                    }
                    items(friendGroups, key = { it.first().authorId }) { group ->
                        val firstStatus = group.first()
                        val hasUnviewed = group.any { !it.viewedByMe }
                        val targetIndex = orderedStatuses.indexOfFirst {
                            it.id == (group.firstOrNull { st -> !st.viewedByMe } ?: firstStatus).id
                        }.coerceAtLeast(0)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(72.dp)
                                .testTag("friend_status_${firstStatus.authorId}")
                                .clickable {
                                    viewerStatuses = orderedStatuses
                                    viewerInitialIndex = targetIndex
                                }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(CircleShape)
                                    .border(
                                        width = 2.5.dp,
                                        color = if (hasUnviewed) WePink else MaterialTheme.colorScheme.outlineVariant,
                                        shape = CircleShape
                                    )
                                    .padding(3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                WeAppAvatar(
                                    name = firstStatus.authorName,
                                    size = 54.dp,
                                    photoUrl = firstStatus.authorPhotoUrl.ifBlank { userPhotoById[firstStatus.authorId].orEmpty() }
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = firstStatus.authorName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (hasUnviewed) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Slim 1-line Composer Row (~56dp high) — taps open full Create Post screen & preserve draft
            item {
                val hasDraft = postText.isNotBlank() || selectedMediaUrl.isNotBlank()
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (hasDraft) WeEmerald.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag("slim_composer_row")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        UserAvatar(
                            userId = currentUser.userId,
                            name = currentUser.displayName.ifBlank { currentUser.username },
                            size = 38.dp,
                            photoUrl = currentUser.photoUrl,
                            onOpenProfile = onOpenUserProfile
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .clickable { showCreatePostScreen = true }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag("open_create_post_field"),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = when {
                                    postText.isNotBlank() -> postText.trim()
                                    selectedMediaUrl.isNotBlank() -> "Draft: ${if (selectedMediaType == "video") "Video" else "Photo"} ready"
                                    else -> "Me kake tunani?"
                                },
                                color = if (hasDraft) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = {
                                showCreatePostScreen = true
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("slim_composer_photo_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PhotoLibrary,
                                contentDescription = "Add Photo",
                                tint = WeEmerald,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                showCreatePostScreen = true
                                showVideoPickerSheet = true
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("slim_composer_video_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Videocam,
                                contentDescription = "Add Video",
                                tint = WePurple,
                                modifier = Modifier.size(22.dp)
                            )
                        }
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
                    items(3, key = { "post_skeleton_$it" }) {
                        HomePostSkeletonCard()
                    }
                }
                is UiState.Error -> {
                    item {
                        WeAppEmptyState(
                            icon = Icons.Outlined.CloudOff,
                            title = "Feed Unavailable",
                            subtitle = postsState.message,
                            actionLabel = "Retry",
                            onAction = onRefreshHome
                        )
                    }
                }
                is UiState.Success -> {
                    val basePosts = postsState.data.filter { post ->
                        val isSelf = post.authorId == currentUser.userId
                        val allowedByPrivacy = when (post.postPrivacy) {
                            "Only Me" -> isSelf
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
                                authorPhotoUrl = userPhotoById[post.authorId].orEmpty(),
                                publicUsers = (publicUsersState as? UiState.Success)?.data ?: emptyList(),
                                currentUserId = currentUser.userId,
                                currentUsername = currentUser.username,
                                isSelf = post.authorId == currentUser.userId,
                                isLiked = post.id in likedPostIds,
                                isSaved = post.id in savedPostIds,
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
                                        putExtra(
                                            Intent.EXTRA_TEXT,
                                            "${post.authorName} on WeApp: ${post.content}\nhttps://weapp-ynwd.onrender.com/post/${post.id}"
                                        )
                                    }
                                    runCatching { context.startActivity(Intent.createChooser(shareIntent, strings.share)) }
                                },
                                onFollow = { onToggleFollow(post.authorId, post.authorName) },
                                onSaveToggle = { onToggleSavePost(post.id) },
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
                                onBlockUser = { onBlockUser(post.authorId, post.authorName) },
                                onAuthorClick = { onOpenUserProfile(post.authorId) },
                                onOpenUserProfile = onOpenUserProfile,
                                onRetryUpload = { onRetryOutboxItem(post.clientPostId.ifBlank { post.id }) },
                                onDeleteFailedUpload = { onDeleteOutboxItem(post.clientPostId.ifBlank { post.id }) }
                            )
                        }
                        item(key = "feed_pagination_footer") {
                            when {
                                isLoadingMorePosts -> {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 12.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            color = WePurple,
                                            strokeWidth = 2.2.dp
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = "Loading next 10 posts...",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                hasMorePosts -> {
                                    Box(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        WeAppOutlinedButton(
                                            onClick = onLoadMorePosts,
                                            modifier = Modifier.testTag("load_more_posts_button")
                                        ) {
                                            Text("Load More Posts")
                                        }
                                    }
                                }
                                else -> {
                                    Text(
                                        text = "You're all caught up",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp)
                                            .wrapContentWidth(Alignment.CenterHorizontally)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

            if (pendingNewPostsCount > 0) {
                val pillLabel = if (pendingNewPostsCount == 1) "1 new post" else "$pendingNewPostsCount new posts"
                Surface(
                    color = WePurple,
                    contentColor = Color.White,
                    shape = RoundedCornerShape(999.dp),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .testTag("home_new_posts_pill")
                        .minimumInteractiveComponentSize()
                        .clickable {
                            onRefreshHome()
                            scope.launch { feedListState.animateScrollToItem(0) }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ArrowUpward,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = pillLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            val showBackToTop by remember {
                derivedStateOf { feedListState.firstVisibleItemIndex >= 6 }
            }
            val homeHaptic = LocalHapticFeedback.current
            val reduceHomeAnimations = LocalReduceAnimations.current
            androidx.compose.animation.AnimatedVisibility(
                visible = showBackToTop && pendingNewPostsCount == 0,
                enter = if (reduceHomeAnimations) fadeIn(tween(120)) else fadeIn(tween(180)) + slideInVertically { -it / 2 },
                exit = if (reduceHomeAnimations) fadeOut(tween(100)) else fadeOut(tween(150)) + slideOutVertically { -it / 2 },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    contentColor = WePurple,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, WePurple.copy(alpha = 0.28f)),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .testTag("home_back_to_top_pill")
                        .minimumInteractiveComponentSize()
                        .clickable {
                            homeHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { feedListState.animateScrollToItem(0) }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowUp,
                            contentDescription = "Back to top",
                            tint = WePurple,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Top",
                            style = MaterialTheme.typography.labelLarge,
                            color = WePurple,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    if (showCreatePostScreen) {
        Dialog(
            onDismissRequest = { showCreatePostScreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding()
                ) {
                    // Create Post Top Bar
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(
                                    onClick = { showCreatePostScreen = false },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("close_create_post_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Back (keeps draft)"
                                    )
                                }
                                Text(
                                    text = "Create Post",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            WeAppGradientButton(
                                text = strings.postBtn,
                                icon = Icons.Filled.Send,
                                enabled = (postText.isNotBlank() || selectedMediaUrl.isNotBlank()) && !isProcessingMedia,
                                isLoading = MainViewModel.ACTION_CREATE_POST in loadingActions,
                                testTag = "publish_post_button",
                                onClick = {
                                    if (!currentUser.emailVerified && !currentUser.phoneVerified) {
                                        onShowMessage("Please verify your email or phone in Account settings before posting.")
                                        return@WeAppGradientButton
                                    }
                                    onCreatePost(
                                        postText.trim(),
                                        selectedCategory,
                                        selectedMediaUrl,
                                        selectedMediaType,
                                        selectedPrivacy
                                    )
                                    postText = ""
                                    selectedMediaUrl = ""
                                    selectedMediaType = "none"
                                    previewVideoUri = null
                                    selectedCategory = "Social"
                                    selectedPrivacy = defaultPostPrivacy
                                    showLocationInput = false
                                    showCreatePostScreen = false
                                }
                            )
                        }
                    }

                    // Scrollable Composer Body
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Author + location/audience summary
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            WeAppAvatar(
                                name = currentUser.displayName.ifBlank { currentUser.username },
                                size = 44.dp,
                                photoUrl = currentUser.photoUrl
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = currentUser.displayName.ifBlank { currentUser.username },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${currentUser.countryFlag} ${postLocation.ifBlank { currentUser.city }} • $selectedPrivacy",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Large multi-line text area
                        OutlinedTextField(
                            value = postText,
                            onValueChange = { postText = it.take(5000) },
                            placeholder = { Text("Me kake tunani?") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 140.dp)
                                .testTag("create_post_input"),
                            shape = RoundedCornerShape(16.dp),
                            maxLines = 12
                        )

                        // Audience Selector: Public | Friends of Friends | Friends Only | Only Me
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Audience",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val privacyOptions = listOf(
                                    Triple("Public", Icons.Outlined.Public, "privacy_public"),
                                    Triple("Friends of Friends", Icons.Outlined.Groups, "privacy_fof"),
                                    Triple("Friends Only", Icons.Outlined.Group, "privacy_friends"),
                                    Triple("Only Me", Icons.Outlined.Lock, "privacy_only_me")
                                )
                                items(privacyOptions) { (privacyOption, icon, tag) ->
                                    val selected = selectedPrivacy == privacyOption
                                    FilterChip(
                                        selected = selected,
                                        onClick = { selectedPrivacy = privacyOption },
                                        leadingIcon = {
                                            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        label = { Text(privacyOption, maxLines = 1, softWrap = false) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = WeEmerald,
                                            selectedLabelColor = Color.White,
                                            selectedLeadingIconColor = Color.White
                                        ),
                                        modifier = Modifier.testTag(tag)
                                    )
                                }
                            }
                        }

                        // Category Selector: Social, Gaming, Music, Tech, Global
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Category",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(categories) { cat ->
                                    val selected = selectedCategory == cat
                                    FilterChip(
                                        selected = selected,
                                        onClick = { selectedCategory = cat },
                                        label = { Text(cat, maxLines = 1, softWrap = false) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = WeEmerald,
                                            selectedLabelColor = Color.White
                                        ),
                                        modifier = Modifier.testTag("post_category_${cat.lowercase()}")
                                    )
                                }
                            }
                        }

                        // Optional Location Editor
                        if (showLocationInput) {
                            OutlinedTextField(
                                value = postLocation,
                                onValueChange = { postLocation = it.take(60) },
                                label = { Text("Location") },
                                leadingIcon = {
                                    Icon(Icons.Outlined.LocationOn, contentDescription = null, tint = WeEmerald)
                                },
                                trailingIcon = {
                                    if (postLocation.isNotEmpty()) {
                                        IconButton(onClick = { postLocation = "" }) {
                                            Icon(Icons.Filled.Close, contentDescription = "Clear location")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("create_post_location_input")
                            )
                        }

                        // Media upload progress or preview
                        if (isProcessingMedia) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!previewVideoUri.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(190.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(Color.Black)
                                    ) {
                                        ReelVideoPlayerBox(
                                            videoUrl = previewVideoUri,
                                            isPlaying = false,
                                            isMuted = true,
                                            allowAutoPreload = false,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { videoUploadProgress.coerceIn(0.05f, 1f) },
                                        color = WeEmerald,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = "Uploading video... ${(videoUploadProgress * 100).toInt().coerceIn(5, 100)}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = WeEmerald
                                    )
                                } else {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(vertical = 4.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            color = WeEmerald,
                                            strokeWidth = 2.dp
                                        )
                                        Text(
                                            text = "Uploading photo...",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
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
                                            .heightIn(min = 160.dp, max = 260.dp),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(210.dp)
                                            .background(Color.Black)
                                    ) {
                                        ReelVideoPlayerBox(
                                            videoUrl = selectedMediaUrl,
                                            isPlaying = true,
                                            isMuted = true,
                                            allowAutoPreload = true,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        Surface(
                                            color = WeEmerald.copy(alpha = 0.88f),
                                            shape = RoundedCornerShape(999.dp),
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(8.dp)
                                        ) {
                                            Text(
                                                text = "Video Ready",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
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
                    }

                    // Bottom Action Bar: Photo | Video | Location
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 4.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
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
                                    .weight(1f)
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
                                Text("Photo", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = { showVideoPickerSheet = true },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("add_post_video_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Videocam,
                                    contentDescription = "Add Video",
                                    tint = WePurple,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Video", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = { showLocationInput = !showLocationInput },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("toggle_post_location_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.LocationOn,
                                    contentDescription = "Set Location",
                                    tint = WePurple,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Place", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showVideoPickerSheet) {
        ModalBottomSheet(onDismissRequest = { showVideoPickerSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Add Video to Post",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = WePurple
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            showVideoPickerSheet = false
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) launchVideoCamera()
                            else videoCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("video_picker_camera_button")
                    ) {
                        Icon(Icons.Filled.Videocam, contentDescription = null, tint = WePurple)
                        Spacer(Modifier.width(8.dp))
                        Text("Camera")
                    }
                    WeAppButton(
                        onClick = {
                            showVideoPickerSheet = false
                            videoGalleryLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("video_picker_gallery_button")
                    ) {
                        Icon(Icons.Filled.VideoLibrary, contentDescription = null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text("Gallery", color = Color.White)
                    }
                }
            }
        }
    }

    if (showStatusComposer) {
        AddStatusComposerModal(
            onDismiss = { showStatusComposer = false },
            onPublishStatus = { mediaType, mediaUrl, text, backgroundColor, onDone ->
                onCreateStatus(mediaType, mediaUrl, text, backgroundColor, onDone)
            }
        )
    }

    viewerStatuses?.let { list ->
        WhatsAppStatusViewerOverlay(
            statuses = list,
            initialIndex = viewerInitialIndex,
            currentUserId = currentUser.userId,
            onDismiss = { viewerStatuses = null },
            onMarkViewed = onMarkStatusViewed,
            onDeleteStatus = { id ->
                onDeleteStatus(id)
                viewerStatuses = list.filterNot { it.id == id }.takeIf { it.isNotEmpty() }
            },
            onSendReply = onReplyToStatus,
            onOpenUserProfile = onOpenUserProfile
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

    sharingPostToChat?.let { post ->
        ShareTargetPickerPinkSheet(
            title = "Share Post to Chat",
            subtitle = "Post by @${post.authorName}",
            currentUserId = currentUser.userId,
            chats = ((chatsState as? UiState.Success)?.data ?: emptyList())
                .filter { thread -> thread.isGroup || thread.peerId !in blockedIds },
            publicUsers = ((publicUsersState as? UiState.Success)?.data ?: emptyList())
                .filter { it.userId !in blockedIds },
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
        val targetPost = ((postsState as? UiState.Success)?.data ?: emptyList())
            .firstOrNull { it.id == activeCommentPostId }
        CommentsBottomSheet(
            title = strings.commentsTitle,
            comments = postComments,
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
            onShowMessage = onShowMessage,
            publicUsers = (publicUsersState as? UiState.Success)?.data ?: emptyList(),
            currentUsername = currentUser.username,
            onOpenUserProfile = onOpenUserProfile
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PostCard(
    post: Post,
    authorPhotoUrl: String = "",
    publicUsers: List<PublicUser> = emptyList(),
    currentUserId: String = "",
    currentUsername: String = "",
    isSelf: Boolean,
    isLiked: Boolean,
    isSaved: Boolean = false,
    isFollowing: Boolean,
    isLikeLoading: Boolean = false,
    isShareLoading: Boolean = false,
    isFollowLoading: Boolean = false,
    strings: AppStrings,
    onLike: () -> Unit,
    onComment: () -> Unit,
    onShare: () -> Unit,
    onFollow: () -> Unit,
    onSaveToggle: () -> Unit = {},
    onEditCaption: () -> Unit = {},
    onDeletePost: () -> Unit = {},
    onCopyCaption: () -> Unit = {},
    onShareToChat: () -> Unit = {},
    onShareOutsideWeApp: () -> Unit = {},
    onHide: () -> Unit = {},
    onReport: () -> Unit = {},
    onBlockUser: () -> Unit = {},
    onAuthorClick: () -> Unit = {},
    onOpenUserProfile: (String) -> Unit = { _ -> onAuthorClick() },
    onRetryUpload: () -> Unit = {},
    onDeleteFailedUpload: () -> Unit = {}
) {
    val timeLabel = remember(post.createdAt) { GlobalFormatters.formatRelativeTime(post.createdAt) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    var confirmDeletePost by remember { mutableStateOf(false) }
    var confirmBlockUser by remember { mutableStateOf(false) }
    var showHeartBurst by remember(post.id) { mutableStateOf(false) }
    var likePopTrigger by remember(post.id) { mutableIntStateOf(0) }
    val haptic = LocalHapticFeedback.current
    val reduceAnimations = LocalReduceAnimations.current
    LaunchedEffect(showHeartBurst) {
        if (showHeartBurst) {
            delay(if (reduceAnimations) 200L else 650L)
            showHeartBurst = false
        }
    }
    var likePopActive by remember(post.id) { mutableStateOf(false) }
    LaunchedEffect(likePopTrigger) {
        if (likePopTrigger > 0) {
            likePopActive = true
            delay(if (reduceAnimations) 80L else 170L)
            likePopActive = false
        }
    }
    val likeIconScale by if (reduceAnimations) {
        remember { mutableFloatStateOf(1f) }
    } else {
        animateFloatAsState(
            targetValue = if (likePopActive) 1.32f else 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            ),
            label = "post_like_scale"
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(
                onClick = {},
                onLongClick = { showOptionsSheet = true }
            )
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
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onAuthorClick)
                        .padding(vertical = 2.dp)
                ) {
                    UserAvatar(
                        userId = post.authorId,
                        name = post.authorName,
                        size = 42.dp,
                        photoUrl = authorPhotoUrl,
                        onOpenProfile = { onAuthorClick() }
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            UserName(
                                userId = post.authorId,
                                name = post.authorName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                onOpenProfile = { onAuthorClick() }
                            )
                            PlanBadge(post.authorPlan)
                        }
                        Text(
                            text = buildString {
                                append("${post.authorCountryFlag} ${post.authorCity} • $timeLabel")
                                if (post.isEdited) append(" • ${strings.edited}")
                            },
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
                    if (isSaved) {
                        Icon(
                            imageVector = Icons.Filled.Bookmark,
                            contentDescription = "Saved post",
                            tint = WePurple,
                            modifier = Modifier
                                .padding(start = 6.dp)
                                .size(18.dp)
                        )
                    }
                    WeAppIconButton(
                        onClick = { showOptionsSheet = true },
                        modifier = Modifier.testTag("post_more_button_${post.id}")
                    ) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Post options", tint = WePurple)
                    }
                }
            }

            if (showOptionsSheet) {
                PostOptionsPinkSheet(
                    post = post,
                    isSelf = isSelf,
                    isSaved = isSaved,
                    s = strings,
                    onDismiss = { showOptionsSheet = false },
                    onCopyCaption = onCopyCaption,
                    onSaveToggle = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSaveToggle()
                    },
                    onEditCaption = onEditCaption,
                    onDeletePost = { confirmDeletePost = true },
                    onShareToChat = onShareToChat,
                    onShareOutsideWeApp = onShareOutsideWeApp,
                    onHidePost = onHide,
                    onReportPost = onReport,
                    onBlockUser = { confirmBlockUser = true }
                )
            }

            if (confirmDeletePost) {
                ConfirmActionDialog(
                    title = strings.deletePost,
                    message = strings.deletePostWarning,
                    confirmLabel = strings.confirm,
                    cancelLabel = strings.cancel,
                    isDestructive = true,
                    testTagPrefix = "delete_post_${post.id}",
                    onDismiss = { confirmDeletePost = false },
                    onConfirm = onDeletePost
                )
            }

            if (confirmBlockUser) {
                ConfirmActionDialog(
                    title = strings.blockUser,
                    message = strings.blockUserWarning,
                    confirmLabel = strings.blockUser,
                    cancelLabel = strings.cancel,
                    isDestructive = true,
                    testTagPrefix = "block_post_user_${post.id}",
                    onDismiss = { confirmBlockUser = false },
                    onConfirm = onBlockUser
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = {},
                    label = { Text(post.category, style = MaterialTheme.typography.labelSmall) }
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = when (post.postPrivacy) {
                                "Only Me" -> Icons.Outlined.Lock
                                "Friends Only", "Friends" -> Icons.Outlined.Group
                                else -> Icons.Outlined.Public
                            },
                            contentDescription = post.postPrivacy,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = post.postPrivacy,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (post.content.isNotBlank()) {
                MentionableText(
                    text = post.content,
                    publicUsers = publicUsers,
                    currentUserId = currentUserId,
                    currentUsername = currentUsername,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    onOpenProfile = onOpenUserProfile
                )
            }

            if (post.localSyncState == "posting" || post.localSyncState == "sending") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Schedule,
                            contentDescription = "Posting",
                            tint = WeEmerald,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Posting...",
                            style = MaterialTheme.typography.labelSmall,
                            color = WeEmerald,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (post.uploadProgress > 0f && post.mediaType != "none") {
                        LinearProgressIndicator(
                            progress = { post.uploadProgress.coerceIn(0.05f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = WeEmerald,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
            } else if (post.localSyncState == "failed") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = "Upload failed",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = post.localError.ifBlank { "Upload failed" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = onRetryUpload,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("retry_post_${post.id}")
                            ) {
                                Text("Retry", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                            TextButton(
                                onClick = onDeleteFailedUpload,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("delete_failed_post_${post.id}")
                            ) {
                                Text("Delete", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            if (post.mediaType == "image" && post.mediaUrl.isNotBlank()) {
                val autoDownloadEnabled = LocalAutoDownloadEnabled.current
                var manualImageLoad by remember(post.id, post.mediaUrl) { mutableStateOf(false) }
                var cacheMissedUnderSaver by remember(post.id, post.mediaUrl, autoDownloadEnabled) {
                    mutableStateOf(false)
                }
                val isRemoteHttp = post.mediaUrl.startsWith("http", ignoreCase = true)

                if (!autoDownloadEnabled && !manualImageLoad && cacheMissedUnderSaver && isRemoteHttp) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp)
                            .testTag("load_post_image_${post.id}")
                            .clickable {
                                manualImageLoad = true
                                cacheMissedUnderSaver = false
                            }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Image,
                                contentDescription = "Tap to load photo",
                                tint = WePurple,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = "Data / Battery Saver active",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Tap to load image",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    val imageRequest = rememberWeAppImageRequest(
                        rawUrl = post.mediaUrl,
                        manualLoadOverride = manualImageLoad,
                        thumbnailUrl = post.thumbnailUrl
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .pointerInput(post.id, isLiked) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        showHeartBurst = true
                                        likePopTrigger += 1
                                        if (!isLiked) onLike()
                                    }
                                )
                            }
                    ) {
                        AsyncImage(
                            model = imageRequest,
                            contentDescription = "Post photo by ${post.authorName}",
                            onSuccess = { cacheMissedUnderSaver = false },
                            onError = {
                                if (!autoDownloadEnabled && !manualImageLoad && isRemoteHttp) {
                                    cacheMissedUnderSaver = true
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 180.dp, max = 320.dp)
                                .clip(RoundedCornerShape(14.dp)),
                            contentScale = ContentScale.Crop
                        )
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showHeartBurst,
                            enter = if (reduceAnimations) fadeIn(tween(80)) else scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) + fadeIn(),
                            exit = if (reduceAnimations) fadeOut(tween(80)) else scaleOut() + fadeOut(),
                            modifier = Modifier.align(Alignment.Center)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Favorite,
                                contentDescription = null,
                                tint = WeRose.copy(alpha = 0.96f),
                                modifier = Modifier.size(92.dp)
                            )
                        }
                    }
                }
            } else if (post.mediaType == "video" && post.mediaUrl.isNotBlank()) {
                var isVideoPlaying by remember(post.id) { mutableStateOf(false) }
                var isVideoMuted by remember(post.id) { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black)
                        .pointerInput(post.id, isLiked) {
                            detectTapGestures(
                                onTap = { isVideoPlaying = !isVideoPlaying },
                                onDoubleTap = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    showHeartBurst = true
                                    likePopTrigger += 1
                                    if (!isLiked) onLike()
                                }
                            )
                        }
                        .testTag("inline_post_video_${post.id}")
                ) {
                    ReelVideoPlayerBox(
                        videoUrl = post.mediaUrl,
                        isPlaying = isVideoPlaying,
                        isMuted = isVideoMuted,
                        allowAutoPreload = false,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (!isVideoPlaying) {
                        if (post.thumbnailUrl.isNotBlank()) {
                            val posterRequest = rememberWeAppImageRequest(rawUrl = post.thumbnailUrl)
                            AsyncImage(
                                model = posterRequest,
                                contentDescription = "Video thumbnail for post by ${post.authorName}",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = WePurple.copy(alpha = 0.88f),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(56.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Play video",
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showHeartBurst,
                        enter = if (reduceAnimations) fadeIn(tween(80)) else scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) + fadeIn(),
                        exit = if (reduceAnimations) fadeOut(tween(80)) else scaleOut() + fadeOut(),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = null,
                            tint = WeRose.copy(alpha = 0.96f),
                            modifier = Modifier.size(92.dp)
                        )
                    }
                    IconButton(
                        onClick = { isVideoMuted = !isVideoMuted },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .size(48.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.6f)
                        ) {
                            Icon(
                                imageVector = if (isVideoMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                                contentDescription = if (isVideoMuted) "Unmute video" else "Mute video",
                                tint = Color.White,
                                modifier = Modifier.padding(8.dp).size(18.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                WeAppTextButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        likePopTrigger += 1
                        onLike()
                    },
                    isLoading = isLikeLoading,
                    spinnerColor = if (isLiked) WeRose else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("like_post_${post.id}")
                ) {
                    Icon(
                        imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = strings.like,
                        tint = if (isLiked) WeRose else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(20.dp)
                            .scale(likeIconScale)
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

    WeAppFullScreenOverlay(
        title = title,
        subtitle = "Help keep WeApp safe",
        onDismiss = onDismiss,
        backTestTag = "report_back_button",
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                WeAppOutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) { Text("Cancel") }
                WeAppButton(
                    onClick = { onSubmit(selectedReason, details) },
                    colors = ButtonDefaults.buttonColors(containerColor = WeRose),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("submit_report_button")
                ) {
                    Text("Submit Report", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Select a reason",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ReportReasons.all.forEach { reason ->
                    val selected = selectedReason == reason
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) WePurple.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) WePurple else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { selectedReason = reason }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = reason,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) WePurple else MaterialTheme.colorScheme.onSurface
                            )
                            if (selected) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = "Selected", tint = WePurple)
                            }
                        }
                    }
                }
            }
            OutlinedTextField(
                value = details,
                onValueChange = { details = it.take(500) },
                label = { Text("Additional details (optional)") },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CommentsBottomSheet(
    title: String,
    comments: List<Comment>,
    placeholder: String,
    sendLabel: String,
    currentUserId: String = "",
    parentAuthorId: String = "",
    likedCommentIds: Set<String> = emptySet(),
    strings: AppStrings = stringsFor("en"),
    loadingActions: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onSend: (text: String, replyToCommentId: String, replyToAuthorName: String) -> Unit,
    onToggleLikeComment: (String) -> Unit = {},
    onEditComment: (commentId: String, newText: String, onDone: () -> Unit) -> Unit = { _, _, d -> d() },
    onReactComment: (commentId: String, emoji: String) -> Unit = { _, _ -> },
    onDeleteComment: (String) -> Unit = {},
    onReportComment: (commentId: String, reason: String, details: String) -> Unit = { _, _, _ -> },
    onBlockUser: (targetUserId: String, targetName: String) -> Unit = { _, _ -> },
    onShowMessage: (String) -> Unit = {},
    publicUsers: List<PublicUser> = emptyList(),
    currentUsername: String = "",
    onOpenUserProfile: (String) -> Unit = {}
) {
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf("") }
    var replyingToComment by remember { mutableStateOf<Comment?>(null) }
    var selectedCommentForMenu by remember { mutableStateOf<Comment?>(null) }
    var editingComment by remember { mutableStateOf<Comment?>(null) }
    var confirmDeleteComment by remember { mutableStateOf<Comment?>(null) }
    var confirmBlockCommentUser by remember { mutableStateOf<Comment?>(null) }
    var reportingComment by remember { mutableStateOf<Comment?>(null) }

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
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(comments, key = { it.id }) { comment ->
                        val isLiked = comment.id in likedCommentIds
                        val groupedReactions = remember(comment.reactions) {
                            comment.reactions.groupBy { it.emoji }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = { selectedCommentForMenu = comment }
                                )
                                .padding(vertical = 4.dp)
                                .testTag("comment_row_${comment.id}")
                        ) {
                            val openCommentAuthor: (String) -> Unit = { uid ->
                                if (uid.isNotBlank()) {
                                    onDismiss()
                                    onOpenUserProfile(uid)
                                }
                            }
                            val commentPhotoUrl = remember(publicUsers, comment.authorId) {
                                publicUsers.firstOrNull { it.userId == comment.authorId }?.photoUrl.orEmpty()
                            }
                            UserAvatar(
                                userId = comment.authorId,
                                name = comment.authorName,
                                size = 34.dp,
                                photoUrl = commentPhotoUrl,
                                onOpenProfile = openCommentAuthor
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                UserName(
                                    userId = comment.authorId,
                                    name = comment.authorName,
                                    style = MaterialTheme.typography.labelLarge,
                                    onOpenProfile = openCommentAuthor
                                )
                                if (comment.replyToAuthorName.isNotBlank()) {
                                    val replyTargetId = remember(publicUsers, comment.replyToAuthorName) {
                                        val handle = comment.replyToAuthorName.trim().lowercase()
                                        publicUsers.firstOrNull {
                                            it.username.trim().lowercase() == handle ||
                                                it.displayName.trim().lowercase() == handle
                                        }?.userId.orEmpty()
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = WePurple.copy(alpha = 0.08f)
                                    ) {
                                        UserName(
                                            userId = replyTargetId,
                                            name = "${strings.replyingToLabel} @${comment.replyToAuthorName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = WePurple,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            onOpenProfile = if (replyTargetId.isNotBlank()) openCommentAuthor else null
                                        )
                                    }
                                }
                                MentionableText(
                                    text = comment.text,
                                    publicUsers = publicUsers,
                                    currentUserId = currentUserId,
                                    currentUsername = currentUsername,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    onOpenProfile = openCommentAuthor
                                )
                                Text(
                                    text = buildString {
                                        if (comment.localSyncState == "sending") {
                                            append("Sending...")
                                        } else {
                                            append(GlobalFormatters.formatRelativeTime(comment.createdAt))
                                            if (comment.isEdited) append(" • ${strings.edited}")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (comment.localSyncState == "sending") WeEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (groupedReactions.isNotEmpty()) {
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(top = 2.dp)
                                    ) {
                                        items(groupedReactions.entries.toList(), key = { it.key }) { (emoji, list) ->
                                            val reactedByMe = list.any { it.userId == currentUserId }
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = if (reactedByMe) WePink.copy(alpha = 0.16f)
                                                else MaterialTheme.colorScheme.surfaceVariant,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (reactedByMe) WePink else MaterialTheme.colorScheme.outlineVariant
                                                ),
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .clickable { onReactComment(comment.id, emoji) }
                                            ) {
                                                Text(
                                                    text = if (list.size > 1) "$emoji ${list.size}" else emoji,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onToggleLikeComment(comment.id) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("like_comment_button_${comment.id}")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                            contentDescription = if (isLiked) "Unlike comment" else "Like comment",
                                            tint = if (isLiked) WePink else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        if (comment.likesCount > 0L) {
                                            Text(
                                                text = comment.likesCount.toString(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isLiked) WePink else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = { selectedCommentForMenu = comment },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("comment_options_button_${comment.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.MoreVert,
                                        contentDescription = "Comment options",
                                        tint = WePurple,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            replyingToComment?.let { replyTarget ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = WePurple.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, WePurple.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${strings.replyingToLabel} @${replyTarget.authorName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = WePurple,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = replyTarget.text,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { replyingToComment = null },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = strings.cancel, tint = WePurple)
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
                    onValueChange = { text = it.take(1000) },
                    placeholder = { Text(placeholder) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                )
                WeAppIconButton(
                    onClick = {
                        if (text.isNotBlank()) {
                            onSend(
                                text,
                                replyingToComment?.id.orEmpty(),
                                replyingToComment?.authorName.orEmpty()
                            )
                            text = ""
                            replyingToComment = null
                        }
                    },
                    enabled = text.isNotBlank()
                ) {
                    Icon(Icons.Filled.Send, contentDescription = sendLabel, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }

    selectedCommentForMenu?.let { comment ->
        val isSelfComment = currentUserId.isNotBlank() && comment.authorId == currentUserId
        val canDelete = currentUserId.isNotBlank() &&
            (comment.authorId == currentUserId || (parentAuthorId.isNotBlank() && parentAuthorId == currentUserId))
        CommentOptionsPinkSheet(
            comment = comment,
            currentUserId = currentUserId,
            isLiked = comment.id in likedCommentIds,
            canDelete = canDelete,
            isSelfComment = isSelfComment,
            s = strings,
            onDismiss = { selectedCommentForMenu = null },
            onReply = { replyingToComment = comment },
            onCopyComment = {
                clipboard.setText(AnnotatedString(comment.text))
                onShowMessage(strings.copied)
            },
            onReact = { emoji -> onReactComment(comment.id, emoji) },
            onToggleLike = { onToggleLikeComment(comment.id) },
            onEditComment = { editingComment = comment },
            onDeleteComment = { confirmDeleteComment = comment },
            onReportComment = { reportingComment = comment },
            onBlockUser = { confirmBlockCommentUser = comment }
        )
    }

    editingComment?.let { target ->
        EditTextItemDialog(
            title = strings.editComment,
            initialText = target.text,
            placeholder = strings.writeComment,
            isLoading = "edit_comment_${target.id}" in loadingActions,
            allowEmpty = false,
            maxChars = 1000,
            testTagPrefix = "edit_comment_${target.id}",
            onDismiss = { editingComment = null },
            onSave = { updated ->
                onEditComment(target.id, updated) {
                    editingComment = null
                }
            }
        )
    }

    confirmDeleteComment?.let { target ->
        ConfirmActionDialog(
            title = strings.deleteComment,
            message = strings.deleteCommentWarning,
            confirmLabel = strings.confirm,
            cancelLabel = strings.cancel,
            isDestructive = true,
            testTagPrefix = "delete_comment_${target.id}",
            onDismiss = { confirmDeleteComment = null },
            onConfirm = { onDeleteComment(target.id) }
        )
    }

    confirmBlockCommentUser?.let { target ->
        ConfirmActionDialog(
            title = strings.blockUser,
            message = strings.blockUserWarning,
            confirmLabel = strings.blockUser,
            cancelLabel = strings.cancel,
            isDestructive = true,
            testTagPrefix = "block_comment_user_${target.id}",
            onDismiss = { confirmBlockCommentUser = null },
            onConfirm = { onBlockUser(target.authorId, target.authorName) }
        )
    }

    reportingComment?.let { targetComment ->
        ReportContentDialog(
            title = "Report Comment",
            onDismiss = { reportingComment = null },
            onSubmit = { reason, details ->
                onReportComment(targetComment.id, reason, details)
                reportingComment = null
            }
        )
    }
}

@Composable
private fun HomePostSkeletonCard() {
    val barColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_post_skeleton_card"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(barColor)
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .width(140.dp)
                            .height(12.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(barColor)
                    )
                    Box(
                        modifier = Modifier
                            .width(90.dp)
                            .height(10.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(barColor.copy(alpha = 0.55f))
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(barColor)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(barColor.copy(alpha = 0.65f))
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(barColor.copy(alpha = 0.45f))
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .width(68.dp)
                            .height(18.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(barColor.copy(alpha = 0.5f))
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeTopBarAction(
    label: String,
    testTag: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .widthIn(min = 48.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 3.dp, vertical = 2.dp)
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.height(22.dp)
        ) {
            icon()
        }
        Spacer(Modifier.height(1.dp))
        Text(
            text = label,
            fontSize = 9.5.sp,
            lineHeight = 11.sp,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatCompactCoins(coins: Long): String {
    return when {
        coins >= 1_000_000L -> {
            val tenths = coins / 100_000L
            val whole = tenths / 10L
            val rem = tenths % 10L
            if (rem == 0L) "${whole}m" else "${whole}.${rem}m"
        }
        coins >= 1_000L -> {
            val tenths = coins / 100L
            val whole = tenths / 10L
            val rem = tenths % 10L
            if (rem == 0L) "${whole}k" else "${whole}.${rem}k"
        }
        else -> coins.toString()
    }
}

