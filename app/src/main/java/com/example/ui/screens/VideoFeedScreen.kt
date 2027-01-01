package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.*
import com.example.localization.AppStrings
import com.example.media.ReelAudioLoopPlayer
import com.example.media.ReelFilter
import com.example.media.ReelMusicCatalog
import com.example.media.ReelMusicTrack
import com.example.ui.MainViewModel
import com.example.ui.UiState
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.EditTextItemDialog
import com.example.ui.components.ReelOptionsPinkSheet
import com.example.ui.components.ShareTargetPickerPinkSheet
import com.example.ui.components.MentionableText
import com.example.ui.components.UserAvatar
import com.example.ui.components.UserName
import com.example.ui.components.WeAppAvatar
import com.example.ui.components.WeAppEmptyState
import com.example.ui.components.WeAppOutlinedButton
import com.example.ui.components.rememberButtonTapLoader
import com.example.ui.components.shareTextOutsideWeApp
import com.example.ui.screens.reels.ReelCameraStudioScreen
import com.example.ui.screens.reels.ReelEditorPublishScreen
import com.example.ui.screens.reels.ReelVideoPlayerBox
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class ReelFeedTab {
    FOR_YOU,
    FOLLOWING
}

private sealed class ReelStudioStep {
    data class Camera(
        val reelMode: String = "normal",
        val sourceReel: VideoReel? = null
    ) : ReelStudioStep()

    data class Editor(
        val videoUri: Uri,
        val reelMode: String,
        val sourceReel: VideoReel?,
        val filter: ReelFilter,
        val music: ReelMusicTrack
    ) : ReelStudioStep()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoFeedScreen(
    currentUser: PrivateUser,
    videosState: UiState<List<VideoReel>>,
    likedVideoIds: Set<String>,
    savedReelIds: Set<String> = emptySet(),
    followingIds: Set<String>,
    safetyList: List<SafetyListEntry>,
    chatsState: UiState<List<ChatThread>> = UiState.Success(emptyList()),
    publicUsersState: UiState<List<PublicUser>> = UiState.Success(emptyList()),
    autoPlayVideos: Boolean,
    dataSaver: Boolean = false,
    batterySaver: Boolean = false,
    isOnWifi: Boolean = true,
    isTabVisible: Boolean = true,
    hasMoreVideos: Boolean = false,
    isLoadingMoreVideos: Boolean = false,
    isRefreshingVideos: Boolean = false,
    pendingNewReelsCount: Int = 0,
    onRefreshVideos: () -> Unit = {},
    onLoadMoreVideos: () -> Unit = {},
    activeCommentVideoId: String?,
    videoComments: List<Comment>,
    likedCommentIds: Set<String> = emptySet(),
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onOpenUserProfile: (String) -> Unit = {},
    onFetchTrendingSounds: suspend () -> Result<List<SoundTrack>> = { Result.success(emptyList()) },
    onSearchSounds: suspend (String) -> Result<List<SoundTrack>> = { Result.success(emptyList()) },
    onFetchForYouSounds: suspend () -> Result<List<SoundTrack>> = { Result.success(emptyList()) },
    onFetchSavedSounds: suspend () -> Result<List<SoundTrack>> = { Result.success(emptyList()) },
    onUseSound: suspend (SoundTrack) -> Result<SoundTrack?> = { Result.success(it) },
    onToggleSaveSound: suspend (SoundTrack) -> Result<SoundTrack?> = { Result.success(it) },
    onUploadCustomSound: suspend (title: String, artist: String, genre: String, streamUrl: String) -> Result<SoundTrack?> = { _, _, _, _ -> Result.success(null) },
    onCreateVideo: (
        title: String,
        caption: String,
        category: String,
        duration: String,
        theme: String,
        videoUrl: String?,
        musicId: String,
        musicName: String,
        filterType: String,
        reelMode: String,
        sourceVideoId: String,
        sourceVideoUrl: String,
        sourceAuthorName: String,
        onDone: (Boolean) -> Unit
    ) -> Unit,
    onToggleLikeVideo: (String) -> Unit,
    onToggleSaveReel: (String) -> Unit = {},
    onEditReelCaption: (reelId: String, newCaption: String, onDone: () -> Unit) -> Unit = { _, _, d -> d() },
    onDeleteReel: (String) -> Unit = {},
    onHideReel: (String) -> Unit = {},
    onOpenComments: (String?) -> Unit,
    onAddComment: (videoId: String, text: String, replyToCommentId: String, replyToAuthorName: String) -> Unit,
    onToggleLikeComment: (String) -> Unit = {},
    onEditComment: (commentId: String, newText: String, onDone: () -> Unit) -> Unit = { _, _, d -> d() },
    onReactComment: (commentId: String, emoji: String) -> Unit = { _, _ -> },
    onDeleteComment: (String) -> Unit = {},
    onReportComment: (commentId: String, reason: String, details: String) -> Unit = { _, _, _ -> },
    onShareVideo: (String) -> Unit,
    onShareReelToChat: (chatId: String?, peerId: String?, peerName: String?, reel: VideoReel, onDone: () -> Unit) -> Unit = { _, _, _, _, d -> d() },
    onReportReel: (reelId: String, reason: String, details: String) -> Unit = { _, _, _ -> },
    onBlockUser: (targetUserId: String, targetName: String) -> Unit = { _, _ -> },
    onToggleFollow: (targetUserId: String, targetName: String) -> Unit,
    onWatchVideoReward: (videoId: String, watchSeconds: Int) -> Unit = { _, _ -> },
    onRecordReelInteraction: (reelId: String, action: String, watchSeconds: Int, finished: Boolean, rewatch: Boolean, notInterested: Boolean) -> Unit = { _, _, _, _, _, _ -> },
    onShowMessage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val reduceAnimations = LocalReduceAnimations.current
    var isLifecycleResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var studioStep by remember { mutableStateOf<ReelStudioStep?>(null) }
    var selectedReelForMenu by remember { mutableStateOf<VideoReel?>(null) }
    var editingReel by remember { mutableStateOf<VideoReel?>(null) }
    var confirmDeleteReel by remember { mutableStateOf<VideoReel?>(null) }
    var confirmBlockReel by remember { mutableStateOf<VideoReel?>(null) }
    var sharingReelToChat by remember { mutableStateOf<VideoReel?>(null) }
    var reportingReelId by remember { mutableStateOf<String?>(null) }
    var isFeedMuted by remember { mutableStateOf(false) }
    var activeReelTab by remember { mutableStateOf(ReelFeedTab.FOR_YOU) }

    val canAutoPlay = EfficiencyPolicy.canAutoPlayReels(
        dataSaver = dataSaver,
        batterySaver = batterySaver,
        userAutoPlayPref = autoPlayVideos,
        isOnWifi = isOnWifi
    )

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

    val feedMusicPlayer = remember(context) { ReelAudioLoopPlayer(context) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isLifecycleResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isLifecycleResumed = false
                    feedMusicPlayer.syncTrack(null, null, shouldPlay = false)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            feedMusicPlayer.release()
        }
    }

    var scrollToFirstTrigger by remember { mutableIntStateOf(0) }

    PullToRefreshBox(
        isRefreshing = isRefreshingVideos,
        onRefresh = {
            onRefreshVideos()
            scrollToFirstTrigger += 1
        },
        modifier = Modifier
            .fillMaxSize()
            .background(WeMediaBgDark)
    ) {
        when (videosState) {
            is UiState.Loading -> {
                CircularProgressIndicator(
                    color = WePurple,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            is UiState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    WeAppEmptyState(
                        icon = Icons.Outlined.VideocamOff,
                        title = "Reels Unavailable",
                        subtitle = videosState.message,
                        actionLabel = "Retry",
                        onAction = onRefreshVideos
                    )
                }
            }

            is UiState.Success -> {
                val baseVideos = remember(videosState.data, blockedOrMutedIds, currentUser.userId) {
                    videosState.data.filter { reel ->
                        val allowedByPrivacy = when (reel.privacy) {
                            "Only Me" -> reel.authorId == currentUser.userId
                            else -> true
                        }
                        reel.authorId !in blockedOrMutedIds && allowedByPrivacy
                    }
                }
                val videos = remember(baseVideos, activeReelTab, followingIds, currentUser.userId) {
                    if (activeReelTab == ReelFeedTab.FOLLOWING) {
                        baseVideos.filter { it.authorId in followingIds || it.authorId == currentUser.userId }
                    } else {
                        baseVideos
                    }
                }
                if (videos.isEmpty()) {
                    LaunchedEffect(Unit) {
                        feedMusicPlayer.syncTrack(null, null, shouldPlay = false)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (activeReelTab == ReelFeedTab.FOLLOWING && baseVideos.isNotEmpty()) {
                            Box(modifier = Modifier.testTag("reels_switch_for_you_button")) {
                                WeAppEmptyState(
                                    icon = Icons.Outlined.PeopleOutline,
                                    title = "No Following Reels Yet",
                                    subtitle = "Follow creators to see their latest reels right here.",
                                    actionLabel = "Switch to For You",
                                    onAction = { activeReelTab = ReelFeedTab.FOR_YOU }
                                )
                            }
                        } else {
                            WeAppEmptyState(
                                icon = Icons.Filled.VideoLibrary,
                                title = strings.noVideosYet,
                                subtitle = "Record or pick a video with music and filters.",
                                actionLabel = strings.uploadReel,
                                onAction = { studioStep = ReelStudioStep.Camera() }
                            )
                        }
                    }
                } else {
                    val isOverlayOpen = activeCommentVideoId != null ||
                        selectedReelForMenu != null ||
                        editingReel != null ||
                        confirmDeleteReel != null ||
                        confirmBlockReel != null ||
                        sharingReelToChat != null ||
                        reportingReelId != null

                    var rewardedWatchVideoIds by remember(currentUser.userId) {
                        mutableStateOf(emptySet<String>())
                    }
                    var trackedViewReelIds by remember(currentUser.userId) {
                        mutableStateOf(emptySet<String>())
                    }

                    key(activeReelTab) {
                    val pagerState = rememberPagerState(pageCount = { videos.size })
                    var pausedReelId by remember { mutableStateOf<String?>(null) }
                    var manualPlayReelId by remember { mutableStateOf<String?>(null) }

                    LaunchedEffect(scrollToFirstTrigger) {
                        if (scrollToFirstTrigger > 0 && videos.isNotEmpty()) {
                            pagerState.animateScrollToPage(0)
                        }
                    }

                    LaunchedEffect(pagerState.currentPage, videos.size, hasMoreVideos, isLoadingMoreVideos) {
                        manualPlayReelId = null
                        if (hasMoreVideos && !isLoadingMoreVideos && pagerState.currentPage >= (videos.size - 3).coerceAtLeast(0)) {
                            onLoadMoreVideos()
                        }
                    }

                    // Sync background music track strictly for currently active reel when playing
                    val activeReel = videos.getOrNull(pagerState.currentPage)
                    val activeTrack = ReelMusicCatalog.byId(activeReel?.musicId)
                    val activeAllowedByTapOrAuto = activeReel != null && if (canAutoPlay) {
                        pausedReelId != activeReel.id
                    } else {
                        manualPlayReelId == activeReel.id
                    }
                    val activeIsPlaying = activeAllowedByTapOrAuto &&
                        isLifecycleResumed &&
                        isTabVisible &&
                        studioStep == null &&
                        !isOverlayOpen

                    LaunchedEffect(activeReel?.id, activeTrack?.rawResId, activeTrack?.streamUrl, activeIsPlaying, isFeedMuted) {
                        feedMusicPlayer.syncTrack(
                            rawResId = activeTrack?.rawResId,
                            streamUrl = activeTrack?.streamUrl,
                            shouldPlay = activeIsPlaying,
                            muted = isFeedMuted
                        )
                    }

                    LaunchedEffect(activeReel?.id, activeIsPlaying) {
                        val reel = activeReel ?: return@LaunchedEffect
                        if (!activeIsPlaying) return@LaunchedEffect
                        val startMs = System.currentTimeMillis()
                        var watchedSeconds = 0
                        try {
                            while (watchedSeconds < 10) {
                                delay(1_000L)
                                watchedSeconds += 1
                                if (watchedSeconds == 3 &&
                                    reel.authorId != currentUser.userId &&
                                    reel.id !in trackedViewReelIds
                                ) {
                                    trackedViewReelIds = trackedViewReelIds + reel.id
                                    onRecordReelInteraction(reel.id, "watch", 3, false, false, false)
                                }
                            }
                            if (reel.authorId != currentUser.userId && reel.id !in rewardedWatchVideoIds) {
                                rewardedWatchVideoIds = rewardedWatchVideoIds + reel.id
                                onWatchVideoReward(reel.id, watchedSeconds)
                                onRecordReelInteraction(reel.id, "finish", watchedSeconds, true, false, false)
                            }
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            val elapsed = ((System.currentTimeMillis() - startMs) / 1000L).toInt()
                            if (elapsed in 1..1 && reel.authorId != currentUser.userId) {
                                onRecordReelInteraction(reel.id, "skip", elapsed, false, false, false)
                            }
                            throw ce
                        }
                    }

                    VerticalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        key = { page -> videos.getOrNull(page)?.id ?: "empty_$page" },
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        val reel = videos.getOrNull(page) ?: return@VerticalPager
                        val isCurrentPage = pagerState.currentPage == page &&
                            isTabVisible &&
                            isLifecycleResumed &&
                            studioStep == null &&
                            !isOverlayOpen
                        val isPreloadNextPage = page == pagerState.currentPage + 1 &&
                            canAutoPlay &&
                            isTabVisible &&
                            isLifecycleResumed &&
                            studioStep == null &&
                            !isOverlayOpen
                        val isLiked = reel.id in likedVideoIds
                        val isSaved = reel.id in savedReelIds
                        val isFollowing = reel.authorId in followingIds
                        val shouldPlayThisPage = isCurrentPage && if (canAutoPlay) {
                            pausedReelId != reel.id
                        } else {
                            manualPlayReelId == reel.id
                        }
                        val optimizedVideoUrl = remember(reel.videoUrl, dataSaver, batterySaver) {
                            reel.videoUrl?.let { CloudinaryUrlOptimizer.optimizeVideoUrl(it, dataSaver, batterySaver) }
                        }
                        var showHeartBurst by remember(reel.id) { mutableStateOf(false) }
                        var showPlayPausePulse by remember(reel.id) { mutableStateOf(false) }
                        var captionExpanded by remember(reel.id) { mutableStateOf(false) }
                        var videoProgress by remember(reel.id) { mutableFloatStateOf(0f) }

                        LaunchedEffect(showHeartBurst) {
                            if (showHeartBurst) {
                                delay(if (reduceAnimations) 200 else 650)
                                showHeartBurst = false
                            }
                        }

                        LaunchedEffect(showPlayPausePulse) {
                            if (showPlayPausePulse) {
                                delay(if (reduceAnimations) 200 else 750)
                                showPlayPausePulse = false
                            }
                        }

                        val reelHaptic = LocalHapticFeedback.current
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(reel.id, isLiked, canAutoPlay, shouldPlayThisPage) {
                                    detectTapGestures(
                                        onTap = {
                                            if (canAutoPlay) {
                                                pausedReelId = if (pausedReelId == reel.id) null else reel.id
                                            } else {
                                                manualPlayReelId = if (manualPlayReelId == reel.id) null else reel.id
                                            }
                                            showPlayPausePulse = true
                                        },
                                        onDoubleTap = {
                                            reelHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            showHeartBurst = true
                                            if (!isLiked) onToggleLikeVideo(reel.id)
                                        },
                                        onLongPress = {
                                            selectedReelForMenu = reel
                                        }
                                    )
                                }
                        ) {
                            // Full-screen Media3 ExoPlayer (supports Normal, Duet side-by-side, Stitch 5s+yours, & Filter effects)
                            ReelVideoPlayerBox(
                                videoUrl = optimizedVideoUrl,
                                sourceVideoUrl = reel.sourceVideoUrl,
                                sourceAuthorName = reel.sourceAuthorName,
                                reelMode = reel.reelMode,
                                filter = ReelFilter.fromCode(reel.filterType),
                                isPlaying = shouldPlayThisPage,
                                isMuted = isFeedMuted,
                                allowAutoPreload = isPreloadNextPage,
                                accentTheme = reel.accentTheme,
                                modifier = Modifier.fillMaxSize(),
                                onProgressUpdate = { p -> videoProgress = p }
                            )

                            // Bottom dark gradient scrim for crisp white TikTok captions
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight(0.45f)
                                    .align(Alignment.BottomCenter)
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                                        )
                                    )
                            )

                            // Center Title fallback for legacy reels with no videoUrl
                            if (reel.videoUrl.isNullOrBlank()) {
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .padding(horizontal = 32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = reel.title,
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            // Play / Pause feedback icon when user taps or auto-play is disabled on mobile data/saver
                            if (!shouldPlayThisPage || showPlayPausePulse) {
                                Column(
                                    modifier = Modifier.align(Alignment.Center),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(72.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.55f))
                                            .testTag("reel_play_pause_indicator_${reel.id}"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (shouldPlayThisPage) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                            contentDescription = if (shouldPlayThisPage) "Playing" else "Tap to play Reel",
                                            tint = Color.White.copy(alpha = 0.94f),
                                            modifier = Modifier.size(42.dp)
                                        )
                                    }
                                    if (!shouldPlayThisPage && !canAutoPlay && !reel.videoUrl.isNullOrBlank()) {
                                        val hintLabel = when {
                                            dataSaver && batterySaver -> "Data & Battery Saver • Tap to play"
                                            dataSaver -> "Data Saver • Tap to play"
                                            batterySaver -> "Battery Saver • Tap to play"
                                            !isOnWifi -> "Mobile Data • Tap to play"
                                            else -> "Auto-Play Off • Tap to play"
                                        }
                                        Surface(
                                            color = Color.Black.copy(alpha = 0.7f),
                                            shape = RoundedCornerShape(999.dp),
                                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                                        ) {
                                            Text(
                                                text = hintLabel,
                                                color = Color.White,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // Double-tap heart burst animation
                            AnimatedVisibility(
                                visible = showHeartBurst,
                                enter = if (reduceAnimations) fadeIn(tween(80)) else scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) + fadeIn(),
                                exit = if (reduceAnimations) fadeOut(tween(80)) else scaleOut() + fadeOut(),
                                modifier = Modifier.align(Alignment.Center)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Favorite,
                                    contentDescription = null,
                                    tint = WePink,
                                    modifier = Modifier.size(116.dp)
                                )
                            }

                            // Right-Side Facebook Reels Action Rail: Avatar+Follow, Like, Comment, Share, Save, More, Spinning Disc
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 12.dp, bottom = 26.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // Creator Avatar with quick Follow + / check badge
                                Box(
                                    modifier = Modifier.size(54.dp),
                                    contentAlignment = Alignment.TopCenter
                                ) {
                                    UserAvatar(
                                        userId = reel.authorId,
                                        name = reel.authorName,
                                        size = 48.dp,
                                        highlightBorder = true,
                                        photoUrl = reel.authorPhotoUrl,
                                        onOpenProfile = onOpenUserProfile
                                    )
                                    if (reel.authorId != currentUser.userId) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(if (isFollowing) WeEmerald else WePink)
                                                .border(1.5.dp, Color.White, CircleShape)
                                                .testTag("video_avatar_follow_${reel.id}")
                                                .clickable { onToggleFollow(reel.authorId, reel.authorName) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (isFollowing) Icons.Filled.Check else Icons.Filled.Add,
                                                contentDescription = if (isFollowing) strings.following else strings.follow,
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }

                                VideoActionButton(
                                    icon = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                    tint = if (isLiked) WePink else Color.White,
                                    count = formatCompactReelCount(reel.likesCount),
                                    label = strings.like,
                                    isLoading = "like_video_${reel.id}" in loadingActions,
                                    testTag = "video_like_${reel.id}",
                                    onClick = { onToggleLikeVideo(reel.id) }
                                )

                                VideoActionButton(
                                    icon = Icons.Filled.ChatBubble,
                                    tint = Color.White,
                                    count = formatCompactReelCount(reel.commentsCount),
                                    label = strings.comment,
                                    isLoading = false,
                                    testTag = "video_comment_${reel.id}",
                                    onClick = { onOpenComments(reel.id) }
                                )

                                VideoActionButton(
                                    icon = Icons.Filled.Share,
                                    tint = Color.White,
                                    count = formatCompactReelCount(reel.sharesCount),
                                    label = strings.share,
                                    isLoading = "share_video_${reel.id}" in loadingActions,
                                    testTag = "video_share_${reel.id}",
                                    onClick = {
                                        onShareVideo(reel.id)
                                        val shareBody = buildString {
                                            append("Watch '${reel.title}' by @${reel.authorName} on WeApp!")
                                            if (!reel.videoUrl.isNullOrBlank()) {
                                                append("\n${reel.videoUrl}")
                                            }
                                        }
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, shareBody)
                                        }
                                        runCatching { context.startActivity(Intent.createChooser(intent, strings.share)) }
                                    }
                                )

                                VideoActionButton(
                                    icon = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                    tint = if (isSaved) WePinkLight else Color.White,
                                    count = if (isSaved) "Saved" else "Save",
                                    label = if (isSaved) "Remove saved reel" else "Save reel",
                                    isLoading = false,
                                    testTag = "video_save_${reel.id}",
                                    onClick = { onToggleSaveReel(reel.id) }
                                )

                                VideoActionButton(
                                    icon = Icons.Filled.MoreVert,
                                    tint = Color.White,
                                    count = "More",
                                    label = "Reel options",
                                    isLoading = false,
                                    testTag = "video_more_${reel.id}",
                                    onClick = { selectedReelForMenu = reel }
                                )

                                SpinningMusicDisc(
                                    isSpinning = shouldPlayThisPage,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }

                            // Bottom-Left Facebook Reels Info Overlay: Mode badge, @username + Follow, views/privacy, Caption, Audio Pill
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth(0.77f)
                                    .padding(start = 16.dp, bottom = 26.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (reel.reelMode == "duet" || reel.reelMode == "stitch") {
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.55f),
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(1.dp, WePurpleLight.copy(alpha = 0.6f))
                                    ) {
                                        Text(
                                            text = if (reel.reelMode == "duet") {
                                                "Duet with @${reel.sourceAuthorName.ifBlank { "creator" }}"
                                            } else {
                                                "Stitched with @${reel.sourceAuthorName.ifBlank { "creator" }}"
                                            },
                                            color = WePurpleLight,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f, fill = false)
                                    ) {
                                        UserAvatar(
                                            userId = reel.authorId,
                                            name = reel.authorName,
                                            size = 32.dp,
                                            photoUrl = reel.authorPhotoUrl,
                                            onOpenProfile = onOpenUserProfile
                                        )
                                        UserName(
                                            userId = reel.authorId,
                                            name = reel.authorName,
                                            prefix = "@",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            onOpenProfile = onOpenUserProfile
                                        )
                                    }
                                    if (reel.authorId != currentUser.userId) {
                                        if (isFollowing) {
                                            WeAppOutlinedButton(
                                                onClick = { onToggleFollow(reel.authorId, reel.authorName) },
                                                isLoading = "follow_${reel.authorId}" in loadingActions,
                                                spinnerColor = Color.White,
                                                shape = RoundedCornerShape(8.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.65f))
                                            ) {
                                                Text(
                                                    text = strings.following,
                                                    color = Color.White,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        } else {
                                            Surface(
                                                color = WePink,
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable(enabled = "follow_${reel.authorId}" !in loadingActions) {
                                                        onToggleFollow(reel.authorId, reel.authorName)
                                                    }
                                            ) {
                                                Box(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    if ("follow_${reel.authorId}" in loadingActions) {
                                                        CircularProgressIndicator(
                                                            modifier = Modifier.size(14.dp),
                                                            color = Color.White,
                                                            strokeWidth = 2.dp
                                                        )
                                                    } else {
                                                        Text(
                                                            text = strings.follow,
                                                            color = Color.White,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // Views & Privacy meta row (Facebook Reels style)
                                val privacyLabel = when (reel.privacy) {
                                    "Only Me" -> "Only Me"
                                    "Friends Only", "Friends" -> "Friends"
                                    "Friends of Friends" -> "Friends of Friends"
                                    else -> "Public"
                                }
                                val privacyIcon = when (reel.privacy) {
                                    "Only Me" -> Icons.Outlined.Lock
                                    "Friends Only", "Friends", "Friends of Friends" -> Icons.Outlined.Group
                                    else -> Icons.Outlined.Public
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (reel.views > 0L) {
                                        Text(
                                            text = "${formatCompactReelCount(reel.views)} views •",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.85f),
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Icon(
                                        imageVector = privacyIcon,
                                        contentDescription = "Audience: $privacyLabel",
                                        tint = Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = privacyLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.85f),
                                        fontWeight = FontWeight.Medium
                                    )
                                }

                                val displayCaption = buildString {
                                    append(reel.caption.ifBlank { reel.title })
                                    if (reel.isEdited) append(" (${strings.edited})")
                                }
                                val isLongCaption = displayCaption.length > 85 || displayCaption.contains('\n')
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    MentionableText(
                                        text = displayCaption,
                                        publicUsers = (publicUsersState as? UiState.Success)?.data ?: emptyList(),
                                        currentUserId = currentUser.userId,
                                        currentUsername = currentUser.username,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White.copy(alpha = 0.95f),
                                        mentionColor = WePurpleLight,
                                        maxLines = if (captionExpanded) 8 else 2,
                                        overflow = TextOverflow.Ellipsis,
                                        onOpenProfile = onOpenUserProfile,
                                        onNonMentionClick = {
                                            if (isLongCaption) captionExpanded = !captionExpanded
                                        }
                                    )
                                    if (isLongCaption) {
                                        Text(
                                            text = if (captionExpanded) "See less" else "See more",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.82f),
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clickable { captionExpanded = !captionExpanded }
                                        )
                                    }
                                }

                                // Translucent Audio Pill (Facebook Reels style)
                                Surface(
                                    color = Color.Black.copy(alpha = 0.42f),
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.2f))
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.MusicNote,
                                            contentDescription = "Music",
                                            tint = WePinkLight,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = reel.musicName.ifBlank { "Original audio • @${reel.authorName}" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // Thin Facebook Reels bottom playback progress bar (real ExoPlayer progress)
                            ReelBottomProgressBar(
                                isPlaying = shouldPlayThisPage,
                                realProgress = if (!reel.videoUrl.isNullOrBlank()) videoProgress else null,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .padding(bottom = 2.dp)
                            )
                        }
                    }
                    }
                }
            }
        }

        // Top Bar: Facebook Reels Tabs (For You | Following), Sound Mute Toggle, and Camera Create Button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ReelHeaderTab(
                    label = "For You",
                    selected = activeReelTab == ReelFeedTab.FOR_YOU,
                    testTag = "reels_tab_for_you",
                    onClick = { activeReelTab = ReelFeedTab.FOR_YOU }
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(14.dp)
                        .background(Color.White.copy(alpha = 0.35f))
                )
                ReelHeaderTab(
                    label = "Following",
                    selected = activeReelTab == ReelFeedTab.FOLLOWING,
                    testTag = "reels_tab_following",
                    onClick = { activeReelTab = ReelFeedTab.FOLLOWING }
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { isFeedMuted = !isFeedMuted },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .testTag("reels_mute_toggle_button")
                ) {
                    Icon(
                        imageVector = if (isFeedMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                        contentDescription = if (isFeedMuted) "Unmute Reels" else "Mute Reels",
                        tint = Color.White
                    )
                }

                val (fabLoading, handleCreateClick) = rememberButtonTapLoader(
                    isLoading = MainViewModel.ACTION_CREATE_VIDEO in loadingActions,
                    autoTapLoading = true,
                    onClick = { studioStep = ReelStudioStep.Camera() }
                )
                FloatingActionButton(
                    onClick = handleCreateClick,
                    containerColor = WePink,
                    contentColor = Color.White,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("upload_video_fab")
                ) {
                    if (fabLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Filled.VideoCall, contentDescription = strings.uploadReel)
                    }
                }
            }
        }

        // Floating pill when new reels arrive while already viewing Video tab
        if (pendingNewReelsCount > 0) {
            val pillLabel = if (pendingNewReelsCount == 1) "1 new reel" else "$pendingNewReelsCount new reels"
            Surface(
                color = WePurple,
                contentColor = Color.White,
                shape = RoundedCornerShape(999.dp),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 68.dp)
                    .testTag("video_new_reels_pill")
                    .minimumInteractiveComponentSize()
                    .clickable {
                        onRefreshVideos()
                        scrollToFirstTrigger += 1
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
    }

    if (studioStep != null) {
        Dialog(
            onDismissRequest = { studioStep = null },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color.Black
            ) {
                when (val step = studioStep!!) {
                    is ReelStudioStep.Camera -> {
                        ReelCameraStudioScreen(
                            reelMode = step.reelMode,
                            sourceReel = step.sourceReel,
                            onFetchTrendingSounds = onFetchTrendingSounds,
                            onSearchSounds = onSearchSounds,
                            onFetchForYouSounds = onFetchForYouSounds,
                            onFetchSavedSounds = onFetchSavedSounds,
                            onUseSound = onUseSound,
                            onToggleSaveSound = onToggleSaveSound,
                            onUploadCustomSound = onUploadCustomSound,
                            onClose = { studioStep = null },
                            onVideoReady = { uri, filter, music, _ ->
                                studioStep = ReelStudioStep.Editor(
                                    videoUri = uri,
                                    reelMode = step.reelMode,
                                    sourceReel = step.sourceReel,
                                    filter = filter,
                                    music = music
                                )
                            }
                        )
                    }

                    is ReelStudioStep.Editor -> {
                        ReelEditorPublishScreen(
                            videoUri = step.videoUri,
                            reelMode = step.reelMode,
                            sourceReel = step.sourceReel,
                            initialFilter = step.filter,
                            initialMusic = step.music,
                            dataSaver = dataSaver,
                            batterySaver = batterySaver,
                            onFetchTrendingSounds = onFetchTrendingSounds,
                            onSearchSounds = onSearchSounds,
                            onFetchForYouSounds = onFetchForYouSounds,
                            onFetchSavedSounds = onFetchSavedSounds,
                            onUseSound = onUseSound,
                            onToggleSaveSound = onToggleSaveSound,
                            onUploadCustomSound = onUploadCustomSound,
                            onBack = {
                                studioStep = ReelStudioStep.Camera(
                                    reelMode = step.reelMode,
                                    sourceReel = step.sourceReel
                                )
                            },
                            onPublishReel = { title, caption, cat, dur, theme, videoUrl, musicId, musicName, filterType, reelMode, srcId, srcUrl, srcAuthor, onDone ->
                                onCreateVideo(
                                    title, caption, cat, dur, theme, videoUrl,
                                    musicId, musicName, filterType, reelMode,
                                    srcId, srcUrl, srcAuthor
                                ) { success ->
                                    onDone(success)
                                    if (success) {
                                        studioStep = null
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    selectedReelForMenu?.let { reel ->
        ReelOptionsPinkSheet(
            reel = reel,
            isSelf = reel.authorId == currentUser.userId,
            isSaved = reel.id in savedReelIds,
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
                    if (!reel.videoUrl.isNullOrBlank()) {
                        append("\n${reel.videoUrl}")
                    }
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
            testTagPrefix = "edit_reel_${reel.id}",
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
            testTagPrefix = "delete_reel_${reel.id}",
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
            testTagPrefix = "block_reel_user_${reel.id}",
            onDismiss = { confirmBlockReel = null },
            onConfirm = { onBlockUser(reel.authorId, reel.authorName) }
        )
    }

    sharingReelToChat?.let { reel ->
        ShareTargetPickerPinkSheet(
            title = strings.shareToChat,
            subtitle = "Reel by @${reel.authorName}",
            currentUserId = currentUser.userId,
            chats = ((chatsState as? UiState.Success)?.data ?: emptyList())
                .filter { thread -> thread.isGroup || thread.peerId !in blockedIds },
            publicUsers = ((publicUsersState as? UiState.Success)?.data ?: emptyList())
                .filter { it.userId !in blockedIds },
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

    if (activeCommentVideoId != null) {
        key(activeCommentVideoId) {
            val targetVideo = ((videosState as? UiState.Success)?.data ?: emptyList())
                .firstOrNull { it.id == activeCommentVideoId }
            val scopedComments = remember(videoComments, activeCommentVideoId) {
                videoComments.filter {
                    (it.parentType == "video" || it.parentType == "reel") && it.parentId == activeCommentVideoId
                }
            }
            CommentsBottomSheet(
                title = strings.commentsTitle,
                comments = scopedComments,
                placeholder = strings.writeComment,
                sendLabel = strings.send,
                currentUserId = currentUser.userId,
                parentAuthorId = targetVideo?.authorId.orEmpty(),
                likedCommentIds = likedCommentIds,
                strings = strings,
                loadingActions = loadingActions,
                onDismiss = { onOpenComments(null) },
                onSend = { text, replyToId, replyToAuthor ->
                    onAddComment(activeCommentVideoId, text, replyToId, replyToAuthor)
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
}

@Composable
private fun SpinningMusicDisc(
    isSpinning: Boolean,
    modifier: Modifier = Modifier
) {
    val reduceAnimations = LocalReduceAnimations.current
    val rotation = if (isSpinning && !reduceAnimations) {
        val infiniteTransition = rememberInfiniteTransition(label = "music_disc")
        val animated by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "disc_rotation"
        )
        animated
    } else {
        0f
    }
    Box(
        modifier = modifier
            .size(40.dp)
            .rotate(rotation)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(WePurple, WeGray800, Color.Black)
                )
            )
            .border(2.dp, Color.White.copy(alpha = 0.65f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.MusicNote,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun VideoActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    count: String,
    label: String,
    isLoading: Boolean = false,
    testTag: String,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val reduceAnimations = LocalReduceAnimations.current
    var popTrigger by remember { mutableIntStateOf(0) }
    var popActive by remember { mutableStateOf(false) }
    LaunchedEffect(popTrigger) {
        if (popTrigger > 0) {
            popActive = true
            delay(if (reduceAnimations) 80L else 170L)
            popActive = false
        }
    }
    val iconScale by if (reduceAnimations) {
        remember { mutableFloatStateOf(1f) }
    } else {
        animateFloatAsState(
            targetValue = if (popActive) 1.28f else 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            ),
            label = "video_action_scale"
        )
    }
    val (effectiveLoading, handleClick) = rememberButtonTapLoader(
        isLoading = isLoading,
        autoTapLoading = true,
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            popTrigger += 1
            onClick()
        }
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .testTag(testTag)
            .minimumInteractiveComponentSize()
            .clickable(enabled = !effectiveLoading, onClick = handleClick)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center
        ) {
            if (effectiveLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = tint,
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier
                        .size(26.dp)
                        .scale(iconScale)
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(text = count, color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ReelHeaderTab(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .testTag(testTag)
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.72f),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
        )
        Spacer(Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .width(if (selected) 32.dp else 0.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(WeBrandGradient)
        )
    }
}

@Composable
private fun ReelBottomProgressBar(
    isPlaying: Boolean,
    realProgress: Float? = null,
    modifier: Modifier = Modifier
) {
    val reduceAnimations = LocalReduceAnimations.current
    val progress = when {
        realProgress != null -> realProgress.coerceIn(0f, 1f)
        isPlaying && !reduceAnimations -> {
            val infiniteTransition = rememberInfiniteTransition(label = "reel_progress")
            val animated by infiniteTransition.animateFloat(
                initialValue = 0.04f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 15_000, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "reel_progress_sweep"
            )
            animated
        }
        isPlaying -> 0.5f
        else -> 0.28f
    }

    Box(
        modifier = modifier
            .height(2.5.dp)
            .background(Color.White.copy(alpha = 0.22f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .background(WeBrandGradient)
        )
    }
}

private fun formatCompactReelCount(count: Long): String {
    return when {
        count >= 1_000_000L -> String.format(java.util.Locale.US, "%.1fM", count / 1_000_000.0).replace(".0M", "M")
        count >= 1_000L -> String.format(java.util.Locale.US, "%.1fK", count / 1_000.0).replace(".0K", "K")
        else -> count.coerceAtLeast(0L).toString()
    }
}

