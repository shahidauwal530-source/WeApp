package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.example.data.local.*
import com.example.data.remote.*
import com.example.security.FirebaseAuthSyncService
import com.example.ui.UiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import retrofit2.HttpException
import java.util.UUID

class WeAppRepository(
    private val userId: String,
    initialUser: PrivateUser? = null,
    private val onAuthTokenRotated: suspend (String) -> Unit = {},
    private val appContext: Context? = null
) {
    private val localCache: LocalCacheStore? = appContext?.let { LocalCacheStore(it.applicationContext) }
    private val postPayloadAdapter by lazy { ApiClient.moshi.adapter(PostOutboxPayload::class.java) }
    private val reelPayloadAdapter by lazy { ApiClient.moshi.adapter(ReelOutboxPayload::class.java) }
    private val statusPayloadAdapter by lazy { ApiClient.moshi.adapter(StatusOutboxPayload::class.java) }
    private val messagePayloadAdapter by lazy { ApiClient.moshi.adapter(MessageOutboxPayload::class.java) }
    private val photoPayloadAdapter by lazy { ApiClient.moshi.adapter(PhotoUpdateOutboxPayload::class.java) }
    @Volatile private var cacheHydrated = false
    private val hiddenStarterIds = mutableSetOf<String>()
    private val starterPostComments = mutableMapOf<String, List<Comment>>()
    private val starterVideoComments = mutableMapOf<String, List<Comment>>()
    private val seenServerPostClientIds = mutableSetOf<String>()
    private val seenServerReelClientIds = mutableSetOf<String>()
    private val forYouExcludedReelIds = mutableSetOf<String>()
    private var useLegacyVideosFeed = false

    private fun api(): WeAppApiService = ApiClient.service()

    private fun isLocalUriString(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.startsWith("content://") || trimmed.startsWith("file://") || trimmed.startsWith("/")
    }

    private fun parseLocalUri(value: String): Uri {
        val trimmed = value.trim()
        return if (trimmed.startsWith("/")) Uri.fromFile(java.io.File(trimmed)) else Uri.parse(trimmed)
    }

    private fun mergeUnsyncedPosts(serverPosts: List<Post>): List<Post> {
        val serverClientIds = serverPosts.mapNotNull { it.clientPostId.takeIf(String::isNotBlank) }.toSet()
        val serverIds = serverPosts.map { it.id }.toSet()
        val pendingLocal = _posts.value.filter { local ->
            local.localSyncState != LocalSyncState.SYNCED &&
                local.id !in serverIds &&
                (local.clientPostId.isBlank() || local.clientPostId !in serverClientIds)
        }
        return pendingLocal + serverPosts
    }

    private fun mergeUnsyncedReels(serverReels: List<VideoReel>): List<VideoReel> {
        val serverClientIds = serverReels.mapNotNull { it.clientReelId.takeIf(String::isNotBlank) }.toSet()
        val serverIds = serverReels.map { it.id }.toSet()
        val pendingLocal = _videos.value.filter { local ->
            local.localSyncState != LocalSyncState.SYNCED &&
                local.id !in serverIds &&
                (local.clientReelId.isBlank() || local.clientReelId !in serverClientIds)
        }
        return pendingLocal + serverReels
    }

    private fun mergeUnsyncedStatuses(serverStatuses: List<StatusItem>): List<StatusItem> {
        val serverClientIds = serverStatuses.mapNotNull { it.clientStatusId.takeIf(String::isNotBlank) }.toSet()
        val serverIds = serverStatuses.map { it.id }.toSet()
        val pendingLocal = _statuses.value.filter { local ->
            local.localSyncState != LocalSyncState.SYNCED &&
                local.id !in serverIds &&
                (local.clientStatusId.isBlank() || local.clientStatusId !in serverClientIds)
        }
        return pendingLocal + serverStatuses
    }

    private fun mergeUnsyncedMessages(chatId: String, serverMessages: List<ChatMessage>): List<ChatMessage> {
        val serverClientIds = serverMessages.mapNotNull { it.clientMessageId.takeIf(String::isNotBlank) }.toSet()
        val serverIds = serverMessages.map { it.id }.toSet()
        val currentForChat = if (_activeChatMessagesChatId.value == chatId) _activeChatMessages.value else emptyList()
        val pendingLocal = currentForChat.filter { local ->
            local.localSyncState != LocalSyncState.SYNCED &&
                local.id !in serverIds &&
                (local.clientMessageId.isBlank() || local.clientMessageId !in serverClientIds)
        }
        return (serverMessages + pendingLocal).sortedBy { it.createdAt ?: 0L }
    }

    private fun mergeStarterPosts(posts: List<Post>): List<Post> {
        return posts.filterNot { StarterContentCatalog.isStarterId(it.id) }
    }

    private fun mergeStarterReels(reels: List<VideoReel>): List<VideoReel> {
        return reels.filterNot { StarterContentCatalog.isStarterId(it.id) }
    }

    private fun syncStarterCommentList(commentId: String, updated: Comment?) {
        starterPostComments.replaceAll { _, list ->
            if (updated == null) list.filterNot { it.id == commentId }
            else list.map { if (it.id == commentId) updated else it }
        }
        starterVideoComments.replaceAll { _, list ->
            if (updated == null) list.filterNot { it.id == commentId }
            else list.map { if (it.id == commentId) updated else it }
        }
    }

    suspend fun hydrateCacheIfNeeded() {
        if (cacheHydrated) return
        cacheHydrated = true
        val cache = localCache
        if (cache != null) {
            runCatching {
                val cachedPosts = cache.loadPosts()
                if (cachedPosts.isNotEmpty() && _posts.value.isEmpty()) {
                    seenServerPostClientIds.addAll(cachedPosts.mapNotNull { it.clientPostId.takeIf(String::isNotBlank) })
                    _posts.value = cachedPosts
                }
                val cachedReels = cache.loadReels()
                if (cachedReels.isNotEmpty() && _videos.value.isEmpty()) {
                    seenServerReelClientIds.addAll(cachedReels.mapNotNull { it.clientReelId.takeIf(String::isNotBlank) })
                    _videos.value = cachedReels
                }
                val cachedStatuses = cache.loadStatuses()
                if (cachedStatuses.isNotEmpty() && _statuses.value.isEmpty()) {
                    _statuses.value = cachedStatuses
                }
                val cachedThreads = cache.loadChatThreads()
                if (cachedThreads.isNotEmpty() && _chats.value.isEmpty()) {
                    _chats.value = cachedThreads
                }
            }
        }
        _posts.value = mergeStarterPosts(_posts.value)
        _videos.value = mergeStarterReels(_videos.value)
    }

    private fun isNetworkConnected(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun retryOutboxItem(clientId: String): Result<Unit> {
        val cache = localCache ?: return Result.failure(IllegalStateException("Local storage unavailable"))
        val ctx = appContext ?: return Result.failure(IllegalStateException("Context unavailable"))
        val existing = cache.outboxDao.findByClientId(clientId)
            ?: return Result.failure(IllegalStateException("Item is no longer in queue"))
        if (existing.actionType == OutboxActionType.SEND_MESSAGE && existing.mediaType == "audio" && !isNetworkConnected(ctx)) {
            val offlineMsg = "No internet connection. Tap retry when online."
            cache.outboxDao.updateState(clientId, OutboxStatus.FAILED, 0f, existing.attemptCount, offlineMsg)
            cache.updateMessageSync(clientId, LocalSyncState.FAILED, 0f, offlineMsg)
            _activeChatMessages.value = _activeChatMessages.value.map {
                if (it.id == clientId || it.clientMessageId == clientId) {
                    it.copy(localSyncState = LocalSyncState.FAILED, uploadProgress = 0f, localError = offlineMsg)
                } else it
            }
            return Result.failure(IllegalStateException(offlineMsg))
        }
        return runCatching {
            cache.outboxDao.updateState(clientId, OutboxStatus.QUEUED, 0.05f, 0, "")
            when (existing.actionType) {
                OutboxActionType.CREATE_POST -> {
                    cache.updatePostSync(clientId, LocalSyncState.POSTING, 0.05f, "")
                    _posts.value = _posts.value.map {
                        if (it.id == clientId || it.clientPostId == clientId) {
                            it.copy(localSyncState = LocalSyncState.POSTING, uploadProgress = 0.05f, localError = "")
                        } else it
                    }
                }
                OutboxActionType.CREATE_REEL -> {
                    cache.updateReelSync(clientId, LocalSyncState.POSTING, 0.05f, "")
                    _videos.value = _videos.value.map {
                        if (it.id == clientId || it.clientReelId == clientId) {
                            it.copy(localSyncState = LocalSyncState.POSTING, uploadProgress = 0.05f, localError = "")
                        } else it
                    }
                }
                OutboxActionType.SEND_MESSAGE -> {
                    cache.updateMessageSync(clientId, LocalSyncState.SENDING, 0.05f, "")
                    _activeChatMessages.value = _activeChatMessages.value.map {
                        if (it.id == clientId || it.clientMessageId == clientId) {
                            it.copy(localSyncState = LocalSyncState.SENDING, uploadProgress = 0.05f, localError = "")
                        } else it
                    }
                }
            }
            OutboxSyncWorker.enqueue(ctx, replace = true)
        }
    }

    suspend fun deleteOutboxItem(clientId: String): Result<Unit> {
        val cache = localCache ?: return Result.failure(IllegalStateException("Local storage unavailable"))
        return runCatching {
            val existing = cache.outboxDao.findByClientId(clientId)
            if (existing != null) {
                OutboxMediaStore.deleteLocalFiles(existing.localMediaPath, existing.localThumbPath)
                cache.outboxDao.deleteByClientId(clientId)
            }
            cache.deletePost(clientId)
            cache.deleteReel(clientId)
            cache.deleteStatus(clientId)
            cache.deleteMessage(clientId)
            _posts.value = _posts.value.filterNot { it.id == clientId || it.clientPostId == clientId }
            _videos.value = _videos.value.filterNot { it.id == clientId || it.clientReelId == clientId }
            _statuses.value = _statuses.value.filterNot { it.id == clientId || it.clientStatusId == clientId }
            _activeChatMessages.value = _activeChatMessages.value.filterNot { it.id == clientId || it.clientMessageId == clientId }
        }
    }

    suspend fun clearLocalCacheOnSignOut() {
        localCache?.clearAllOnSignOut()
    }

    private val _privateUser = MutableStateFlow(initialUser)
    private val _publicUsers = MutableStateFlow<List<PublicUser>>(emptyList())
    private val _stories = MutableStateFlow<List<Story>>(emptyList())
    private val _statuses = MutableStateFlow<List<StatusItem>>(emptyList())
    private val _posts = MutableStateFlow<List<Post>>(emptyList())
    private val _savedPosts = MutableStateFlow<List<Post>>(emptyList())
    private val _likedPostIds = MutableStateFlow<Set<String>>(emptySet())
    private val _likedVideoIds = MutableStateFlow<Set<String>>(emptySet())
    private val _likedCommentIds = MutableStateFlow<Set<String>>(emptySet())
    private val _hiddenPostIds = MutableStateFlow<Set<String>>(emptySet())
    private val _savedPostIds = MutableStateFlow<Set<String>>(emptySet())
    private val _followingIds = MutableStateFlow<Set<String>>(emptySet())
    private val _safetyList = MutableStateFlow<List<SafetyListEntry>>(emptyList())
    private val _notifications = MutableStateFlow<List<UserNotification>>(emptyList())
    private val _sessions = MutableStateFlow<List<LoginSession>>(emptyList())
    private val _videos = MutableStateFlow<List<VideoReel>>(emptyList())
    private val _savedReels = MutableStateFlow<List<VideoReel>>(emptyList())
    private val _savedReelIds = MutableStateFlow<Set<String>>(emptySet())
    private val _activeChatMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    private val _activeChatMessagesChatId = MutableStateFlow<String?>(null)
    private val _postCommentsByPostId = MutableStateFlow<Map<String, List<Comment>>>(emptyMap())
    private val _videoCommentsByVideoId = MutableStateFlow<Map<String, List<Comment>>>(emptyMap())
    private val _activePostCommentsId = MutableStateFlow<String?>(null)
    private val _activeVideoCommentsId = MutableStateFlow<String?>(null)

    private fun updatePostComments(postId: String, transform: (List<Comment>) -> List<Comment>) {
        if (postId.isBlank()) return
        val current = _postCommentsByPostId.value[postId].orEmpty()
        val next = transform(current)
            .filter { it.parentType == "post" && it.parentId == postId }
            .sortedBy { it.createdAt ?: Long.MAX_VALUE }
        _postCommentsByPostId.value = _postCommentsByPostId.value + (postId to next)
    }

    private fun updateVideoComments(videoId: String, transform: (List<Comment>) -> List<Comment>) {
        if (videoId.isBlank()) return
        val current = _videoCommentsByVideoId.value[videoId].orEmpty()
        val next = transform(current)
            .filter { (it.parentType == "video" || it.parentType == "reel") && it.parentId == videoId }
            .sortedBy { it.createdAt ?: Long.MAX_VALUE }
        _videoCommentsByVideoId.value = _videoCommentsByVideoId.value + (videoId to next)
    }

    private fun findCommentById(commentId: String): Comment? {
        for (list in _postCommentsByPostId.value.values) {
            list.firstOrNull { it.id == commentId }?.let { return it }
        }
        for (list in _videoCommentsByVideoId.value.values) {
            list.firstOrNull { it.id == commentId }?.let { return it }
        }
        return null
    }

    fun clearActivePostComments() {
        _activePostCommentsId.value = null
    }

    fun clearActiveVideoComments() {
        _activeVideoCommentsId.value = null
    }
    private val _challenges = MutableStateFlow<List<GameChallenge>>(emptyList())
    private val _chats = MutableStateFlow<List<ChatThread>>(emptyList())
    private val _totalUnreadChatCount = MutableStateFlow(0)
    val totalUnreadChatCount = _totalUnreadChatCount.asStateFlow()
    private val pendingReadChatIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val _marketplace = MutableStateFlow<List<MarketplaceListing>>(emptyList())
    private val _liveRooms = MutableStateFlow<List<LiveRoom>>(emptyList())
    private val _walletTransactions = MutableStateFlow<List<WalletTransaction>>(emptyList())
    private val _withdrawals = MutableStateFlow<List<WithdrawRecord>>(emptyList())

    private enum class TabLoadStatus { IDLE, LOADING, LOADED, ERROR }

    private var currentFeedPage = 1
    private val _hasMorePosts = MutableStateFlow(true)
    val hasMorePosts = _hasMorePosts.asStateFlow()

    private val _isLoadingMorePosts = MutableStateFlow(false)
    val isLoadingMorePosts = _isLoadingMorePosts.asStateFlow()

    private val _homeLoadStatus = MutableStateFlow(TabLoadStatus.IDLE)
    private val _homeErrorMessage = MutableStateFlow<String?>(null)
    private val _isRefreshingHome = MutableStateFlow(false)
    val isRefreshingHome = _isRefreshingHome.asStateFlow()
    private var homeLoadedOnce = false
    private var feedPrefsLoadedOnce = false

    private var currentVideoPage = 1
    private val _hasMoreVideos = MutableStateFlow(true)
    val hasMoreVideos = _hasMoreVideos.asStateFlow()

    private val _isLoadingMoreVideos = MutableStateFlow(false)
    val isLoadingMoreVideos = _isLoadingMoreVideos.asStateFlow()

    private val _videoLoadStatus = MutableStateFlow(TabLoadStatus.IDLE)
    private val _videoErrorMessage = MutableStateFlow<String?>(null)
    private val _isRefreshingVideos = MutableStateFlow(false)
    val isRefreshingVideos = _isRefreshingVideos.asStateFlow()
    private var videosLoadedOnce = false

    private val _newPostsCount = MutableStateFlow(0)
    val newPostsCount = _newPostsCount.asStateFlow()

    private val _newReelsCount = MutableStateFlow(0)
    val newReelsCount = _newReelsCount.asStateFlow()

    private val _pendingNewPostsPillCount = MutableStateFlow(0)
    val pendingNewPostsPillCount = _pendingNewPostsPillCount.asStateFlow()

    private val _pendingNewReelsPillCount = MutableStateFlow(0)
    val pendingNewReelsPillCount = _pendingNewReelsPillCount.asStateFlow()

    @Volatile
    private var activeMainTab: String = "other"

    private val detailRefreshSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    private val realtimePostsSyncSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    private val realtimeReelsSyncSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    private val realtimeStatusesSyncSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    private val claimedWatchVideoIds = mutableSetOf<String>()

    private val _isServerReachable = MutableStateFlow(true)
    val isServerReachable = _isServerReachable.asStateFlow()

    suspend fun refreshAll(): Result<Unit> {
        return try {
            coroutineScope {
                launch { _privateUser.value = api().getMe().user }
                launch { _publicUsers.value = api().getPublicUsers().users.filter { it.accountStatus != "deactivated" } }
                launch { _safetyList.value = api().getSafetyList().safetyList }
                launch { _notifications.value = api().getNotifications().notifications }
                launch { _sessions.value = api().getSessions().sessions }
                launch { _challenges.value = api().getChallenges().challenges }
                launch {
                    val chatsRes = api().getChats()
                    applyChatsSnapshot(chatsRes.chats, chatsRes.totalUnreadCount)
                }
                launch { _marketplace.value = api().getMarketplace().listings }
                launch { _liveRooms.value = api().getLiveRooms().rooms }
                launch { _walletTransactions.value = api().getWalletTransactions().transactions }
                launch { _withdrawals.value = api().getWithdrawals().withdrawals }
            }
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _isServerReachable.value = false
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    private suspend fun ensureFeedPrefsLoaded() {
        if (feedPrefsLoadedOnce) return
        runCatching {
            withTimeout(FEED_REQUEST_TIMEOUT_MS) {
                val prefs = api().getFeedPreferences()
                _likedPostIds.value = prefs.likedPostIds.toSet()
                _likedVideoIds.value = prefs.likedVideoIds.toSet()
                _likedCommentIds.value = prefs.likedCommentIds.toSet()
                _hiddenPostIds.value = prefs.hiddenPostIds.toSet()
                _savedPostIds.value = prefs.savedPostIds.toSet()
                _savedReelIds.value = prefs.savedReelIds.toSet()
                _followingIds.value = prefs.followingIds.toSet()
                feedPrefsLoadedOnce = true
            }
        }
    }

    suspend fun onMainTabSelected(tabName: String) {
        activeMainTab = tabName
        when (tabName) {
            "home" -> {
                val badgeWaiting = _newPostsCount.value
                _newPostsCount.value = 0
                if (!videosLoadedOnce) {
                    realtimeReelsSyncSignal.tryEmit(Unit)
                }
                if (!homeLoadedOnce) {
                    _pendingNewPostsPillCount.value = 0
                    ensureHomeLoaded()
                } else if (badgeWaiting > 0) {
                    _pendingNewPostsPillCount.value = 0
                    realtimePostsSyncSignal.tryEmit(Unit)
                    markTabSeen("home")
                }
            }
            "video" -> {
                val badgeWaiting = _newReelsCount.value
                _newReelsCount.value = 0
                if (!videosLoadedOnce) {
                    _pendingNewReelsPillCount.value = 0
                    ensureVideosLoaded()
                } else if (badgeWaiting > 0) {
                    _pendingNewReelsPillCount.value = (_pendingNewReelsPillCount.value + badgeWaiting).coerceAtLeast(0)
                    markTabSeen("video")
                }
            }
        }
    }

    suspend fun ensureHomeLoaded(): Result<Unit> {
        hydrateCacheIfNeeded()
        if (homeLoadedOnce || _homeLoadStatus.value == TabLoadStatus.LOADING) {
            return Result.success(Unit)
        }
        return fetchHomePageOne(isRefresh = _posts.value.isNotEmpty(), markSeen = true)
    }

    suspend fun refreshHome(markSeen: Boolean = true): Result<Unit> {
        return fetchHomePageOne(isRefresh = homeLoadedOnce || _posts.value.isNotEmpty(), markSeen = markSeen)
    }

    private suspend fun fetchHomePageOne(isRefresh: Boolean, markSeen: Boolean): Result<Unit> {
        if (isRefresh) {
            _isRefreshingHome.value = true
        } else {
            _homeLoadStatus.value = TabLoadStatus.LOADING
            _homeErrorMessage.value = null
        }
        return try {
            val res = withTimeout(FEED_REQUEST_TIMEOUT_MS) {
                coroutineScope {
                    launch { ensureFeedPrefsLoaded() }
                    launch { runCatching { _stories.value = api().getStories().stories } }
                    launch {
                        runCatching {
                            val freshStatuses = api().getStatusFeed().statuses
                            _statuses.value = mergeUnsyncedStatuses(freshStatuses)
                            localCache?.saveServerStatuses(freshStatuses)
                        }
                    }
                    api().getPosts(page = 1, limit = FEED_PAGE_SIZE, markSeen = markSeen)
                }
            }
            seenServerPostClientIds.addAll(res.posts.mapNotNull { it.clientPostId.takeIf(String::isNotBlank) })
            _posts.value = mergeStarterPosts(mergeUnsyncedPosts(res.posts))
                .sortedWith(
                    compareByDescending<Post> { it.localSyncState != LocalSyncState.SYNCED }
                        .thenByDescending { it.createdAt ?: 0L }
                )
            localCache?.saveServerPosts(res.posts, replaceSynced = true)
            currentFeedPage = 1
            _hasMorePosts.value = res.hasMore
            homeLoadedOnce = true
            _homeLoadStatus.value = TabLoadStatus.LOADED
            _homeErrorMessage.value = null
            _pendingNewPostsPillCount.value = 0
            if (markSeen) {
                _newPostsCount.value = 0
                _privateUser.value = _privateUser.value?.copy(lastSeenHomeAt = System.currentTimeMillis())
            }
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: TimeoutCancellationException) {
            val msg = "Request timed out. Please try again."
            if (!homeLoadedOnce) {
                _posts.value = mergeStarterPosts(_posts.value)
                _homeErrorMessage.value = msg
                _homeLoadStatus.value = TabLoadStatus.ERROR
            }
            Result.failure(IllegalStateException(msg, e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = ApiClient.parseErrorMessage(e, "Failed to load posts.")
            if (!homeLoadedOnce) {
                _posts.value = mergeStarterPosts(_posts.value)
                _homeErrorMessage.value = msg
                _homeLoadStatus.value = TabLoadStatus.ERROR
            }
            Result.failure(IllegalStateException(msg, e))
        } finally {
            _isRefreshingHome.value = false
        }
    }

    suspend fun loadNextPostsPage(): Result<Unit> {
        if (!homeLoadedOnce || _isLoadingMorePosts.value || !_hasMorePosts.value) return Result.success(Unit)
        _isLoadingMorePosts.value = true
        return try {
            val nextPage = currentFeedPage + 1
            val res = withTimeout(FEED_REQUEST_TIMEOUT_MS) {
                api().getPosts(page = nextPage, limit = FEED_PAGE_SIZE)
            }
            val incomingClientIds = res.posts.mapNotNull { it.clientPostId.takeIf(String::isNotBlank) }.toSet()
            seenServerPostClientIds.addAll(incomingClientIds)
            val basePosts = if (incomingClientIds.isEmpty()) {
                _posts.value
            } else {
                _posts.value.filterNot { post ->
                    StarterContentCatalog.isStarterId(post.id) && post.clientPostId in incomingClientIds
                }
            }
            val existingIds = basePosts.map { it.id }.toSet()
            val newPosts = res.posts.filter { it.id !in existingIds }
            _posts.value = basePosts + newPosts
            localCache?.saveServerPosts(res.posts, replaceSynced = false)
            if (res.posts.isNotEmpty()) {
                currentFeedPage = nextPage
            }
            _hasMorePosts.value = res.hasMore
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: TimeoutCancellationException) {
            Result.failure(IllegalStateException("Request timed out. Please try again.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        } finally {
            _isLoadingMorePosts.value = false
        }
    }

    suspend fun ensureVideosLoaded(): Result<Unit> {
        hydrateCacheIfNeeded()
        if (videosLoadedOnce || _videoLoadStatus.value == TabLoadStatus.LOADING) {
            return Result.success(Unit)
        }
        return fetchVideosPageOne(isRefresh = _videos.value.isNotEmpty(), markSeen = true)
    }

    suspend fun refreshVideos(markSeen: Boolean = true): Result<Unit> {
        return fetchVideosPageOne(isRefresh = videosLoadedOnce || _videos.value.isNotEmpty(), markSeen = markSeen)
    }

    private suspend fun fetchVideosPageOne(isRefresh: Boolean, markSeen: Boolean): Result<Unit> {
        if (isRefresh) {
            _isRefreshingVideos.value = true
        } else {
            _videoLoadStatus.value = TabLoadStatus.LOADING
            _videoErrorMessage.value = null
        }
        return try {
            if (isRefresh) {
                forYouExcludedReelIds.clear()
                useLegacyVideosFeed = false
            }
            val res = withTimeout(FEED_REQUEST_TIMEOUT_MS) {
                coroutineScope {
                    launch { ensureFeedPrefsLoaded() }
                    val forYou = if (!useLegacyVideosFeed) {
                        try {
                            api().getReelsForYou(limit = FEED_PAGE_SIZE, excludeIds = null)
                        } catch (e: HttpException) {
                            if (e.code() == 404 || e.code() == 405) {
                                useLegacyVideosFeed = true
                                null
                            } else {
                                throw e
                            }
                        }
                    } else {
                        null
                    }
                    forYou ?: api().getVideos(page = 1, limit = FEED_PAGE_SIZE, markSeen = markSeen)
                }
            }
            seenServerReelClientIds.addAll(res.videos.mapNotNull { it.clientReelId.takeIf(String::isNotBlank) })
            forYouExcludedReelIds.addAll(res.videos.mapNotNull { it.id.takeIf(String::isNotBlank) })
            _videos.value = mergeStarterReels(mergeUnsyncedReels(res.videos))
            localCache?.saveServerReels(res.videos, replaceSynced = true)
            currentVideoPage = 1
            _hasMoreVideos.value = res.hasMore
            videosLoadedOnce = true
            _videoLoadStatus.value = TabLoadStatus.LOADED
            _videoErrorMessage.value = null
            _pendingNewReelsPillCount.value = 0
            if (markSeen) {
                _newReelsCount.value = 0
                _privateUser.value = _privateUser.value?.copy(lastSeenVideoAt = System.currentTimeMillis())
            }
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: TimeoutCancellationException) {
            val msg = "Request timed out. Please try again."
            if (!videosLoadedOnce) {
                _videos.value = mergeStarterReels(_videos.value)
                _videoErrorMessage.value = msg
                _videoLoadStatus.value = TabLoadStatus.ERROR
            }
            Result.failure(IllegalStateException(msg, e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = ApiClient.parseErrorMessage(e, "Failed to load reels.")
            if (!videosLoadedOnce) {
                _videos.value = mergeStarterReels(_videos.value)
                _videoErrorMessage.value = msg
                _videoLoadStatus.value = TabLoadStatus.ERROR
            }
            Result.failure(IllegalStateException(msg, e))
        } finally {
            _isRefreshingVideos.value = false
        }
    }

    suspend fun loadNextVideosPage(): Result<Unit> {
        if (!videosLoadedOnce || _isLoadingMoreVideos.value || !_hasMoreVideos.value) return Result.success(Unit)
        _isLoadingMoreVideos.value = true
        return try {
            val nextPage = currentVideoPage + 1
            val res = withTimeout(FEED_REQUEST_TIMEOUT_MS) {
                val forYou = if (!useLegacyVideosFeed) {
                    try {
                        val excludeCsv = forYouExcludedReelIds.takeIf { it.isNotEmpty() }?.joinToString(",")
                        api().getReelsForYou(limit = FEED_PAGE_SIZE, excludeIds = excludeCsv)
                    } catch (e: HttpException) {
                        if (e.code() == 404 || e.code() == 405) {
                            useLegacyVideosFeed = true
                            null
                        } else {
                            throw e
                        }
                    }
                } else {
                    null
                }
                forYou ?: api().getVideos(page = nextPage, limit = FEED_PAGE_SIZE)
            }
            val incomingClientIds = res.videos.mapNotNull { it.clientReelId.takeIf(String::isNotBlank) }.toSet()
            seenServerReelClientIds.addAll(incomingClientIds)
            forYouExcludedReelIds.addAll(res.videos.mapNotNull { it.id.takeIf(String::isNotBlank) })
            val baseVideos = if (incomingClientIds.isEmpty()) {
                _videos.value
            } else {
                _videos.value.filterNot { reel ->
                    StarterContentCatalog.isStarterId(reel.id) && reel.clientReelId in incomingClientIds
                }
            }
            val existingIds = baseVideos.map { it.id }.toSet()
            val merged = baseVideos + res.videos.filter { it.id !in existingIds }
            _videos.value = merged
            localCache?.saveServerReels(res.videos, replaceSynced = false)
            if (res.videos.isNotEmpty()) {
                currentVideoPage = nextPage
            }
            _hasMoreVideos.value = res.hasMore
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: TimeoutCancellationException) {
            Result.failure(IllegalStateException("Request timed out. Please try again.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        } finally {
            _isLoadingMoreVideos.value = false
        }
    }

    suspend fun checkNewFeedCounts() {
        runCatching {
            val res = withTimeout(FEED_REQUEST_TIMEOUT_MS) {
                api().getNewFeedCounts()
            }
            if (activeMainTab == "home" && homeLoadedOnce) {
                if (res.newPosts > 0) {
                    _pendingNewPostsPillCount.value = maxOf(_pendingNewPostsPillCount.value, res.newPosts)
                }
                _newPostsCount.value = 0
            } else {
                _newPostsCount.value = res.newPosts.coerceAtLeast(0)
            }
            if (activeMainTab == "video" && videosLoadedOnce) {
                if (res.newReels > 0) {
                    _pendingNewReelsPillCount.value = maxOf(_pendingNewReelsPillCount.value, res.newReels)
                }
                _newReelsCount.value = 0
            } else {
                _newReelsCount.value = res.newReels.coerceAtLeast(0)
            }
        }
    }

    suspend fun markTabSeen(tab: String) {
        runCatching {
            val res = withTimeout(FEED_REQUEST_TIMEOUT_MS) {
                api().markFeedTabSeen(MarkTabSeenRequest(tab = tab))
            }
            _privateUser.value = _privateUser.value?.copy(
                lastSeenHomeAt = res.lastSeenHomeAt ?: _privateUser.value?.lastSeenHomeAt,
                lastSeenVideoAt = res.lastSeenVideoAt ?: _privateUser.value?.lastSeenVideoAt
            )
        }
    }

    private suspend fun safeRefreshFeed() {
        if (!homeLoadedOnce) return
        runCatching {
            coroutineScope {
                launch { _privateUser.value = api().getMe().user }
                launch { runCatching { _stories.value = api().getStories().stories } }
                launch { runCatching { syncStatusesLive() } }
            }
            _isServerReachable.value = true
        }
    }

    private suspend fun syncPostsLive() {
        runCatching {
            val res = withTimeout(FEED_REQUEST_TIMEOUT_MS) {
                api().getPosts(page = 1, limit = FEED_PAGE_SIZE, markSeen = activeMainTab == "home")
            }
            seenServerPostClientIds.addAll(res.posts.mapNotNull { it.clientPostId.takeIf(String::isNotBlank) })
            val freshIds = res.posts.map { it.id }.toSet()
            val merged = mergeStarterPosts(
                mergeUnsyncedPosts(res.posts) +
                    _posts.value.filter { it.id !in freshIds && it.localSyncState == LocalSyncState.SYNCED }
            ).sortedWith(
                compareByDescending<Post> { it.localSyncState != LocalSyncState.SYNCED }
                    .thenByDescending { it.createdAt ?: 0L }
            )
            _posts.value = merged
            localCache?.saveServerPosts(res.posts, replaceSynced = false)
            _hasMorePosts.value = res.hasMore || _hasMorePosts.value
            homeLoadedOnce = true
            _homeLoadStatus.value = TabLoadStatus.LOADED
            _homeErrorMessage.value = null
            if (activeMainTab == "home") {
                _pendingNewPostsPillCount.value = 0
                _newPostsCount.value = 0
            }
            _isServerReachable.value = true
        }
    }

    private suspend fun syncReelsLive() {
        runCatching {
            val res = withTimeout(FEED_REQUEST_TIMEOUT_MS) {
                val forYou = if (!useLegacyVideosFeed) {
                    try {
                        api().getReelsForYou(limit = FEED_PAGE_SIZE, excludeIds = null)
                    } catch (e: HttpException) {
                        if (e.code() == 404 || e.code() == 405) {
                            useLegacyVideosFeed = true
                            null
                        } else {
                            throw e
                        }
                    }
                } else {
                    null
                }
                forYou ?: api().getVideos(page = 1, limit = FEED_PAGE_SIZE, markSeen = activeMainTab == "video")
            }
            seenServerReelClientIds.addAll(res.videos.mapNotNull { it.clientReelId.takeIf(String::isNotBlank) })
            forYouExcludedReelIds.addAll(res.videos.mapNotNull { it.id.takeIf(String::isNotBlank) })
            val freshIds = res.videos.map { it.id }.toSet()
            val merged = mergeStarterReels(
                mergeUnsyncedReels(res.videos) +
                    _videos.value.filter { it.id !in freshIds && it.localSyncState == LocalSyncState.SYNCED }
            ).sortedWith(
                compareByDescending<VideoReel> { it.localSyncState != LocalSyncState.SYNCED }
                    .thenByDescending { it.createdAt ?: 0L }
            )
            _videos.value = merged
            localCache?.saveServerReels(res.videos, replaceSynced = false)
            _hasMoreVideos.value = res.hasMore || _hasMoreVideos.value
            videosLoadedOnce = true
            _videoLoadStatus.value = TabLoadStatus.LOADED
            _videoErrorMessage.value = null
            if (activeMainTab == "video") {
                _pendingNewReelsPillCount.value = 0
                _newReelsCount.value = 0
            }
            _isServerReachable.value = true
        }
    }

    private suspend fun syncStatusesLive() {
        runCatching {
            val freshStatuses = withTimeout(FEED_REQUEST_TIMEOUT_MS) {
                api().getStatusFeed().statuses
            }
            _statuses.value = mergeUnsyncedStatuses(freshStatuses)
            localCache?.saveServerStatuses(freshStatuses)
            _isServerReachable.value = true
        }
    }

    // --- Real-Time Observations ---

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observePrivateUser(requestedUserId: String): Flow<PrivateUser?> = flow {
        check(userId == requestedUserId) { "Refusing cross-user private profile read." }
        hydrateCacheIfNeeded()
        appContext?.let { OutboxSyncWorker.enqueue(it) }
        val needsInitialLoad = _privateUser.value == null
        if (needsInitialLoad) {
            val firstResult = refreshAll()
            firstResult.exceptionOrNull()?.let { throw it }
        }
        coroutineScope {
            val outboxJob = launch {
                OutboxEventBus.events.collect { ev ->
                    handleOutboxEvent(ev)
                }
            }

            val pushSyncJob = launch {
                PushSyncBus.events.collect {
                    val mode = EfficiencyPolicy.backgroundSyncMode(
                        AppEfficiencyState.dataSaver.value,
                        AppEfficiencyState.batterySaver.value
                    )
                    if (mode == BackgroundSyncMode.DISABLED && !AppEfficiencyState.isAppInForeground.value) {
                        return@collect
                    }
                    syncLightDelta()
                    detailRefreshSignal.tryEmit(Unit)
                }
            }

            val socketActionJob = launch {
                WeAppSocketManager.actionEvents.collect { event ->
                    handleSocketActionEvent(event)
                }
            }

            val livePostsJob = launch {
                realtimePostsSyncSignal.collectLatest {
                    syncPostsLive()
                }
            }

            val liveReelsJob = launch {
                realtimeReelsSyncSignal.collectLatest {
                    syncReelsLive()
                }
            }

            val liveStatusesJob = launch {
                realtimeStatusesSyncSignal.collectLatest {
                    syncStatusesLive()
                }
            }

            val socketReconnectJob = launch {
                WeAppSocketManager.reconnectEvents.collect {
                    appContext?.let { OutboxSyncWorker.enqueue(it) }
                    retryPendingReads()
                    realtimePostsSyncSignal.tryEmit(Unit)
                    realtimeReelsSyncSignal.tryEmit(Unit)
                    realtimeStatusesSyncSignal.tryEmit(Unit)
                    runCatching {
                        val chatsRes = api().getChats()
                        applyChatsSnapshot(chatsRes.chats, chatsRes.totalUnreadCount)
                    }
                }
            }

            val adaptiveSyncJob = launch {
                if (!needsInitialLoad) {
                    refreshAll()
                }
                combine(
                    AppEfficiencyState.dataSaver,
                    AppEfficiencyState.batterySaver,
                    AppEfficiencyState.isAppInForeground
                ) { dataSaver, batterySaver, inForeground ->
                    Triple(dataSaver, batterySaver, inForeground)
                }
                    .distinctUntilChanged()
                    .collectLatest { (dataSaver, batterySaver, inForeground) ->
                        val syncMode = EfficiencyPolicy.backgroundSyncMode(dataSaver, batterySaver)
                        when {
                            syncMode == BackgroundSyncMode.DISABLED -> {
                                // Combined Data + Battery Saver: no background polling work
                                return@collectLatest
                            }
                            syncMode == BackgroundSyncMode.BATTERY_30_MIN -> {
                                // Battery Saver ON: limit periodic background sync to every 30 minutes
                                while (true) {
                                    delay(EfficiencyPolicy.BATTERY_SYNC_INTERVAL_MS)
                                    syncLightDelta()
                                }
                            }
                            !inForeground -> {
                                // Normal mode in background: rely on FCM push, no minute-by-minute polling
                                return@collectLatest
                            }
                            else -> {
                                // Normal foreground: push-driven with gentle 60s fallback sync
                                while (true) {
                                    delay(60_000L)
                                    syncLightDelta()
                                }
                            }
                        }
                    }
            }
            try {
                _privateUser.collect { emit(it) }
            } finally {
                outboxJob.cancel()
                pushSyncJob.cancel()
                socketActionJob.cancel()
                socketReconnectJob.cancel()
                adaptiveSyncJob.cancel()
            }
        }
    }

    private fun handleOutboxEvent(ev: OutboxSyncEvent) {
        when (ev) {
            is OutboxSyncEvent.Progress -> {
                when (ev.actionType) {
                    OutboxActionType.CREATE_POST -> {
                        _posts.value = _posts.value.map { p ->
                            if (p.id == ev.clientId || p.clientPostId == ev.clientId) {
                                p.copy(localSyncState = LocalSyncState.POSTING, uploadProgress = ev.progress, localError = "")
                            } else p
                        }
                    }
                    OutboxActionType.CREATE_REEL -> {
                        _videos.value = _videos.value.map { v ->
                            if (v.id == ev.clientId || v.clientReelId == ev.clientId) {
                                v.copy(localSyncState = LocalSyncState.POSTING, uploadProgress = ev.progress, localError = "")
                            } else v
                        }
                    }
                    OutboxActionType.SEND_MESSAGE -> {
                        if (_activeChatMessagesChatId.value == ev.chatId) {
                            _activeChatMessages.value = _activeChatMessages.value.map { m ->
                                if (m.id == ev.clientId || m.clientMessageId == ev.clientId) {
                                    m.copy(localSyncState = LocalSyncState.SENDING, uploadProgress = ev.progress, localError = "")
                                } else m
                            }
                        }
                    }
                }
            }
            is OutboxSyncEvent.PostSynced -> {
                val synced = ev.post.copy(localSyncState = LocalSyncState.SYNCED, uploadProgress = 0f, localError = "")
                val replaced = _posts.value.map { p ->
                    if (p.id == ev.clientPostId || p.clientPostId == ev.clientPostId) synced else p
                }
                _posts.value = if (replaced.any { it.id == synced.id }) replaced else listOf(synced) + replaced
            }
            is OutboxSyncEvent.ReelSynced -> {
                val synced = ev.reel.copy(localSyncState = LocalSyncState.SYNCED, uploadProgress = 0f, localError = "")
                val replaced = _videos.value.map { v ->
                    if (v.id == ev.clientReelId || v.clientReelId == ev.clientReelId) synced else v
                }
                _videos.value = if (replaced.any { it.id == synced.id }) replaced else listOf(synced) + replaced
            }
            is OutboxSyncEvent.StatusSynced -> {
                val synced = ev.status.copy(localSyncState = LocalSyncState.SYNCED, uploadProgress = 0f, localError = "")
                val replaced = _statuses.value.map { s ->
                    if (s.id == ev.clientStatusId || s.clientStatusId == ev.clientStatusId) synced else s
                }
                _statuses.value = if (replaced.any { it.id == synced.id }) replaced else listOf(synced) + replaced
            }
            is OutboxSyncEvent.MessageSynced -> {
                val synced = ev.message.copy(localSyncState = LocalSyncState.SYNCED, uploadProgress = 0f, localError = "")
                if (_activeChatMessagesChatId.value == ev.chatId) {
                    val existing = _activeChatMessages.value.filterNot {
                        it.id == ev.clientMessageId || it.clientMessageId == ev.clientMessageId || it.id == synced.id
                    }
                    _activeChatMessages.value = (existing + synced).sortedBy { it.createdAt ?: 0L }
                }
                _chats.value = _chats.value.map { t ->
                    if (t.id == ev.chatId) {
                        t.copy(
                            lastMessage = synced.text,
                            lastSenderId = synced.senderId,
                            lastMessageAt = synced.createdAt ?: System.currentTimeMillis()
                        )
                    } else t
                }.sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: 0L }
            }
            is OutboxSyncEvent.PhotoSynced -> {
                _privateUser.value = _privateUser.value?.let { me ->
                    if (ev.isCover) me.copy(coverPhotoUrl = ev.url) else me.copy(photoUrl = ev.url)
                }
            }
            is OutboxSyncEvent.Failed -> {
                when (ev.actionType) {
                    OutboxActionType.CREATE_POST -> {
                        _posts.value = _posts.value.map { p ->
                            if (p.id == ev.clientId || p.clientPostId == ev.clientId) {
                                p.copy(localSyncState = LocalSyncState.FAILED, uploadProgress = 0f, localError = ev.error)
                            } else p
                        }
                    }
                    OutboxActionType.CREATE_REEL -> {
                        _videos.value = _videos.value.map { v ->
                            if (v.id == ev.clientId || v.clientReelId == ev.clientId) {
                                v.copy(localSyncState = LocalSyncState.FAILED, uploadProgress = 0f, localError = ev.error)
                            } else v
                        }
                    }
                    OutboxActionType.SEND_MESSAGE -> {
                        if (_activeChatMessagesChatId.value == ev.chatId) {
                            _activeChatMessages.value = _activeChatMessages.value.map { m ->
                                if (m.id == ev.clientId || m.clientMessageId == ev.clientId) {
                                    m.copy(localSyncState = LocalSyncState.FAILED, uploadProgress = 0f, localError = ev.error)
                                } else m
                            }
                        }
                    }
                }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseReactionList(raw: Any?): List<ReactionItem> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { entry ->
            val m = entry as? Map<String, Any?> ?: return@mapNotNull null
            val uid = (m["userId"] as? String).orEmpty()
            val emoji = (m["emoji"] as? String).orEmpty()
            val ts = (m["createdAt"] as? Number)?.toLong() ?: 0L
            if (uid.isNotBlank() && emoji.isNotBlank()) ReactionItem(uid, emoji, ts) else null
        }
    }

    private fun handleSocketActionEvent(event: WeAppSocketManager.SocketActionEvent) {
        val payload = event.payload
        when (event.eventName) {
            "message:edited" -> {
                val chatId = (payload["chatId"] as? String).orEmpty()
                val msgId = (payload["messageId"] as? String).orEmpty()
                val text = (payload["text"] as? String).orEmpty()
                val editedAt = (payload["editedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
                if (msgId.isNotBlank()) {
                    _activeChatMessages.value = _activeChatMessages.value.map { msg ->
                        if (msg.id == msgId) msg.copy(text = text, isEdited = true, editedAt = editedAt) else msg
                    }
                    _chats.value = _chats.value.map { t ->
                        if (t.id == chatId) t.copy(lastMessage = text.take(140)) else t
                    }
                }
            }
            "message:deleted" -> {
                val chatId = (payload["chatId"] as? String).orEmpty()
                val msgId = (payload["messageId"] as? String).orEmpty()
                val scope = (payload["mode"] as? String) ?: (payload["scope"] as? String) ?: "everyone"
                val deletedText = (payload["text"] as? String).orEmpty().ifBlank { "An goge wannan sakon" }
                val deletedAt = (payload["deletedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
                if (msgId.isNotBlank() && scope == "everyone") {
                    _activeChatMessages.value = _activeChatMessages.value.map { msg ->
                        if (msg.id == msgId) {
                            msg.copy(
                                deletedForEveryone = true,
                                deletedAt = deletedAt,
                                text = deletedText,
                                mediaUrl = "",
                                fileName = "",
                                mimeType = "",
                                messageType = "text",
                                audioDurationSec = 0,
                                waveform = emptyList()
                            )
                        } else msg
                    }
                    _chats.value = _chats.value.map { t ->
                        if (t.id == chatId && t.pinnedMessageId == msgId) {
                            t.copy(pinnedMessageId = "", pinnedMessageText = "", pinnedMessageSender = "")
                        } else t
                    }
                }
            }
            "message:reaction" -> {
                val msgId = (payload["messageId"] as? String).orEmpty()
                val parsed = parseReactionList(payload["reactions"])
                if (msgId.isNotBlank()) {
                    _activeChatMessages.value = _activeChatMessages.value.map { msg ->
                        if (msg.id == msgId) msg.copy(reactions = parsed) else msg
                    }
                }
            }
            "message:pinned" -> {
                val chatId = (payload["chatId"] as? String).orEmpty()
                val pinned = (payload["pinned"] as? Boolean) ?: false
                val pinnedId = (payload["pinnedMessageId"] as? String).orEmpty()
                val pinnedText = (payload["pinnedMessageText"] as? String).orEmpty()
                val pinnedSender = (payload["pinnedMessageSender"] as? String).orEmpty()
                if (chatId.isNotBlank()) {
                    _chats.value = _chats.value.map { t ->
                        if (t.id == chatId) {
                            if (pinned) {
                                t.copy(
                                    pinnedMessageId = pinnedId,
                                    pinnedMessageText = pinnedText,
                                    pinnedMessageSender = pinnedSender
                                )
                            } else {
                                t.copy(pinnedMessageId = "", pinnedMessageText = "", pinnedMessageSender = "")
                            }
                        } else t
                    }
                }
            }
            "post:deleted" -> {
                val postId = (payload["postId"] as? String).orEmpty()
                if (postId.isNotBlank()) {
                    _posts.value = _posts.value.filterNot { it.id == postId }
                    _savedPosts.value = _savedPosts.value.filterNot { it.id == postId }
                    _savedPostIds.value = _savedPostIds.value - postId
                }
            }
            "reel:deleted" -> {
                val reelId = (payload["reelId"] as? String).orEmpty()
                if (reelId.isNotBlank()) {
                    _videos.value = _videos.value.filterNot { it.id == reelId }
                    _savedReels.value = _savedReels.value.filterNot { it.id == reelId }
                    _savedReelIds.value = _savedReelIds.value - reelId
                }
            }
            "feed:new_post" -> {
                val authorId = (payload["authorId"] as? String).orEmpty()
                val postId = (payload["postId"] as? String).orEmpty()
                val alreadyHave = postId.isNotBlank() && _posts.value.any { it.id == postId }
                if (authorId != userId && !alreadyHave) {
                    if (activeMainTab != "home") {
                        _newPostsCount.value = _newPostsCount.value + 1
                    }
                    realtimePostsSyncSignal.tryEmit(Unit)
                }
            }
            "feed:new_reel" -> {
                val authorId = (payload["authorId"] as? String).orEmpty()
                val reelId = (payload["reelId"] as? String).orEmpty()
                val alreadyHave = reelId.isNotBlank() && _videos.value.any { it.id == reelId }
                if (authorId != userId && !alreadyHave) {
                    if (activeMainTab != "video") {
                        _newReelsCount.value = _newReelsCount.value + 1
                    }
                    realtimeReelsSyncSignal.tryEmit(Unit)
                }
            }
            "status:new" -> {
                val authorId = (payload["authorId"] as? String).orEmpty()
                val statusId = (payload["statusId"] as? String).orEmpty()
                val alreadyHave = statusId.isNotBlank() && _statuses.value.any { it.id == statusId }
                if (authorId != userId && !alreadyHave) {
                    realtimeStatusesSyncSignal.tryEmit(Unit)
                }
            }
            "status:deleted" -> {
                val statusId = (payload["statusId"] as? String).orEmpty()
                if (statusId.isNotBlank()) {
                    _statuses.value = _statuses.value.filterNot { it.id == statusId }
                }
            }
            "comment:deleted" -> {
                val commentId = (payload["commentId"] as? String).orEmpty()
                val parentType = (payload["parentType"] as? String).orEmpty()
                val parentId = (payload["parentId"] as? String).orEmpty()
                val count = (payload["commentsCount"] as? Number)?.toLong()
                if (commentId.isNotBlank()) {
                    if (parentType == "post") {
                        if (parentId.isNotBlank()) {
                            updatePostComments(parentId) { list -> list.filterNot { it.id == commentId } }
                        } else {
                            _postCommentsByPostId.value = _postCommentsByPostId.value.mapValues { (_, list) ->
                                list.filterNot { it.id == commentId }
                            }
                        }
                    } else if (parentType == "video" || parentType == "reel") {
                        if (parentId.isNotBlank()) {
                            updateVideoComments(parentId) { list -> list.filterNot { it.id == commentId } }
                        } else {
                            _videoCommentsByVideoId.value = _videoCommentsByVideoId.value.mapValues { (_, list) ->
                                list.filterNot { it.id == commentId }
                            }
                        }
                    }
                }
                if (parentId.isNotBlank() && count != null) {
                    if (parentType == "post") {
                        _posts.value = _posts.value.map { if (it.id == parentId) it.copy(commentsCount = count) else it }
                        _savedPosts.value = _savedPosts.value.map { if (it.id == parentId) it.copy(commentsCount = count) else it }
                    } else if (parentType == "video" || parentType == "reel") {
                        _videos.value = _videos.value.map { if (it.id == parentId) it.copy(commentsCount = count) else it }
                        _savedReels.value = _savedReels.value.map { if (it.id == parentId) it.copy(commentsCount = count) else it }
                    }
                }
            }
            "conversation:unread_updated" -> {
                val chatId = (payload["chatId"] as? String)?.ifBlank { null }
                    ?: (payload["conversationId"] as? String).orEmpty()
                val serverUnread = (payload["unreadCount"] as? Number)?.toInt()
                val serverTotal = (payload["totalUnreadCount"] as? Number)?.toInt()
                val lastMessage = payload["lastMessage"] as? String
                val lastMessageAt = (payload["lastMessageAt"] as? Number)?.toLong()
                val lastSenderId = payload["lastSenderId"] as? String
                val isArchived = payload["isArchived"] as? Boolean
                val isMuted = payload["isMuted"] as? Boolean

                if (chatId.isNotBlank()) {
                    val isCurrentlyOpen = _activeChatMessagesChatId.value == chatId
                    var adjustedLocalTotal = serverTotal
                    _chats.value = _chats.value.map { t ->
                        if (t.id == chatId) {
                            val nextUnread = if (isCurrentlyOpen) 0 else (serverUnread ?: t.unreadCount)
                            if (isCurrentlyOpen && serverUnread != null && serverUnread > 0 && serverTotal != null) {
                                adjustedLocalTotal = (serverTotal - serverUnread).coerceAtLeast(0)
                            }
                            t.copy(
                                unreadCount = nextUnread,
                                lastMessage = lastMessage ?: t.lastMessage,
                                lastMessageAt = lastMessageAt ?: t.lastMessageAt,
                                lastSenderId = lastSenderId ?: t.lastSenderId,
                                isArchived = isArchived ?: t.isArchived,
                                isMuted = isMuted ?: t.isMuted
                            )
                        } else t
                    }.sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: 0L }

                    if (adjustedLocalTotal != null) {
                        _totalUnreadChatCount.value = adjustedLocalTotal.coerceAtLeast(0)
                    } else if (serverTotal != null) {
                        _totalUnreadChatCount.value = serverTotal.coerceAtLeast(0)
                    }
                    if (isCurrentlyOpen && (serverUnread ?: 0) > 0) {
                        detailRefreshSignal.tryEmit(Unit)
                        pendingReadChatIds.add(chatId)
                    }
                }
            }
            "conversation:read" -> {
                val chatId = (payload["chatId"] as? String)?.ifBlank { null }
                    ?: (payload["conversationId"] as? String).orEmpty()
                val serverTotal = (payload["totalUnreadCount"] as? Number)?.toInt()
                if (chatId.isNotBlank()) {
                    _chats.value = _chats.value.map { t ->
                        if (t.id == chatId) t.copy(unreadCount = 0) else t
                    }
                }
                if (serverTotal != null) {
                    _totalUnreadChatCount.value = serverTotal.coerceAtLeast(0)
                }
            }
            "messages:read" -> {
                val chatId = (payload["chatId"] as? String)?.ifBlank { null }
                    ?: (payload["conversationId"] as? String).orEmpty()
                val readerId = (payload["readerId"] as? String).orEmpty()
                val readAt = (payload["readAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
                if (chatId.isNotBlank() && readerId != userId && _activeChatMessagesChatId.value == chatId) {
                    _activeChatMessages.value = _activeChatMessages.value.map { msg ->
                        if (msg.senderId == userId && (msg.readAt ?: 0L) == 0L) {
                            msg.copy(deliveredAt = msg.deliveredAt ?: readAt, readAt = readAt)
                        } else msg
                    }
                }
            }
            "user:presence" -> {
                val presenceUserId = (payload["userId"] as? String).orEmpty()
                val isOnline = (payload["isOnline"] as? Boolean) ?: false
                val lastSeenAt = (payload["lastSeenAt"] as? Number)?.toLong()
                if (presenceUserId.isNotBlank()) {
                    _chats.value = _chats.value.map { t ->
                        if (!t.isGroup && t.participantIds.contains(presenceUserId)) {
                            t.copy(peerIsOnline = isOnline, peerLastSeenAt = lastSeenAt ?: t.peerLastSeenAt)
                        } else t
                    }
                    _publicUsers.value = _publicUsers.value.map { u ->
                        if (u.userId == presenceUserId) u.copy(isOnline = isOnline) else u
                    }
                }
            }
            "chat:thread_updated" -> {
                val chatId = (payload["chatId"] as? String)?.ifBlank { null }
                    ?: (payload["conversationId"] as? String).orEmpty()
                val lastMessage = payload["lastMessage"] as? String
                val lastMessageAt = (payload["lastMessageAt"] as? Number)?.toLong()
                val lastSenderId = payload["lastSenderId"] as? String
                if (chatId.isNotBlank()) {
                    val exists = _chats.value.any { it.id == chatId }
                    if (exists) {
                        _chats.value = _chats.value.map { t ->
                            if (t.id == chatId) {
                                t.copy(
                                    lastMessage = lastMessage ?: t.lastMessage,
                                    lastMessageAt = lastMessageAt ?: t.lastMessageAt,
                                    lastSenderId = lastSenderId ?: t.lastSenderId
                                )
                            } else t
                        }.sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: 0L }
                    } else {
                        detailRefreshSignal.tryEmit(Unit)
                    }
                }
            }
            "chat:message" -> {
                val chatId = (payload["chatId"] as? String).orEmpty()
                val msgId = (payload["id"] as? String)?.ifBlank { null }
                    ?: (payload["_id"] as? String).orEmpty()
                val clientMsgId = (payload["clientMessageId"] as? String).orEmpty()
                val senderId = (payload["senderId"] as? String).orEmpty()
                if (chatId.isNotBlank() && _chats.value.none { it.id == chatId }) {
                    detailRefreshSignal.tryEmit(Unit)
                }
                if (chatId.isNotBlank() && msgId.isNotBlank() && _activeChatMessagesChatId.value == chatId) {
                    val waveformList = (payload["waveform"] as? List<*>)
                        ?.mapNotNull { (it as? Number)?.toInt()?.coerceIn(5, 100) }
                        ?.take(48)
                        .orEmpty()
                    val existingIdx = _activeChatMessages.value.indexOfFirst {
                        it.id == msgId || (clientMsgId.isNotBlank() && (it.id == clientMsgId || it.clientMessageId == clientMsgId))
                    }
                    val incoming = ChatMessage(
                        id = msgId,
                        chatId = chatId,
                        senderId = senderId,
                        senderName = (payload["senderName"] as? String).orEmpty(),
                        text = (payload["text"] as? String).orEmpty(),
                        messageType = (payload["messageType"] as? String).orEmpty().ifBlank { "text" },
                        mediaUrl = (payload["mediaUrl"] as? String).orEmpty(),
                        fileName = (payload["fileName"] as? String).orEmpty(),
                        mimeType = (payload["mimeType"] as? String).orEmpty(),
                        audioDurationSec = (payload["audioDurationSec"] as? Number)?.toInt() ?: 0,
                        waveform = waveformList,
                        replyToMessageId = (payload["replyToMessageId"] as? String).orEmpty(),
                        replyToSenderName = (payload["replyToSenderName"] as? String).orEmpty(),
                        replyToText = (payload["replyToText"] as? String).orEmpty(),
                        isForwarded = (payload["isForwarded"] as? Boolean) ?: false,
                        clientMessageId = clientMsgId,
                        deliveredAt = (payload["deliveredAt"] as? Number)?.toLong(),
                        readAt = (payload["readAt"] as? Number)?.toLong(),
                        createdAt = (payload["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
                    )
                    if (existingIdx >= 0) {
                        val current = _activeChatMessages.value[existingIdx]
                        if (current.id != msgId || (current.localSyncState != LocalSyncState.SYNCED && incoming.mediaUrl.isNotBlank())) {
                            val updated = _activeChatMessages.value.toMutableList()
                            updated[existingIdx] = incoming.copy(
                                localSyncState = LocalSyncState.SYNCED,
                                uploadProgress = 1f,
                                localError = ""
                            )
                            _activeChatMessages.value = updated
                        }
                    } else {
                        _activeChatMessages.value = _activeChatMessages.value + incoming
                    }
                    if (senderId != userId) {
                        pendingReadChatIds.add(chatId)
                        detailRefreshSignal.tryEmit(Unit)
                    }
                }
            }
        }
    }

    private fun applyChatsSnapshot(chats: List<ChatThread>, serverTotalUnread: Int) {
        val openChatId = _activeChatMessagesChatId.value
        val sorted = chats.map { t ->
            if (openChatId != null && t.id == openChatId) t.copy(unreadCount = 0) else t
        }.sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: 0L }
        _chats.value = sorted
        localCache?.let { cache ->
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                runCatching { cache.saveChatThreads(sorted) }
            }
        }
        val openUnreadSubtraction = if (openChatId != null) {
            chats.firstOrNull { it.id == openChatId && !it.isArchived }?.unreadCount ?: 0
        } else 0
        _totalUnreadChatCount.value = (serverTotalUnread - openUnreadSubtraction).coerceAtLeast(0)
    }

    private suspend fun retryPendingReads() {
        val snapshot = pendingReadChatIds.toList()
        for (cid in snapshot) {
            runCatching { api().markConversationRead(cid) }
                .onSuccess { res ->
                    pendingReadChatIds.remove(cid)
                    _chats.value = _chats.value.map { t ->
                        if (t.id == cid) t.copy(unreadCount = 0) else t
                    }
                    _totalUnreadChatCount.value = res.totalUnreadCount.coerceAtLeast(0)
                }
        }
    }

    private suspend fun syncLightDelta() {
        runCatching {
            retryPendingReads()
            _privateUser.value = api().getMe().user
            _notifications.value = api().getNotifications().notifications
            val chatsRes = api().getChats()
            applyChatsSnapshot(chatsRes.chats, chatsRes.totalUnreadCount)
            _isServerReachable.value = true
        }
    }

    fun observePublicUsers(): Flow<List<PublicUser>> = _publicUsers.asStateFlow()

    fun observeStories(): Flow<List<Story>> = _stories.asStateFlow()

    fun observeStatuses(): Flow<List<StatusItem>> = _statuses.asStateFlow()

    fun observePosts(): Flow<List<Post>> = _posts.asStateFlow()

    fun observeHomeFeedState(): Flow<UiState<List<Post>>> = combine(
        _posts,
        _homeLoadStatus,
        _homeErrorMessage
    ) { posts, status, err ->
        when {
            posts.isNotEmpty() || homeLoadedOnce || status == TabLoadStatus.LOADED -> UiState.Success(posts)
            status == TabLoadStatus.ERROR -> UiState.Error(err ?: "Unable to load posts")
            else -> UiState.Loading
        }
    }

    fun observeVideoFeedState(): Flow<UiState<List<VideoReel>>> = combine(
        _videos,
        _videoLoadStatus,
        _videoErrorMessage
    ) { videos, status, err ->
        when {
            videos.isNotEmpty() || videosLoadedOnce || status == TabLoadStatus.LOADED -> UiState.Success(videos)
            status == TabLoadStatus.ERROR -> UiState.Error(err ?: "Unable to load reels")
            else -> UiState.Loading
        }
    }

    fun observeSavedPosts(): Flow<List<Post>> = _savedPosts.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun adaptiveDetailTicker(): Flow<Unit> = combine(
        AppEfficiencyState.dataSaver,
        AppEfficiencyState.batterySaver,
        AppEfficiencyState.isAppInForeground
    ) { dataSaver, batterySaver, inForeground ->
        Triple(dataSaver, batterySaver, inForeground)
    }.distinctUntilChanged().flatMapLatest { (dataSaver, batterySaver, inForeground) ->
        val mode = EfficiencyPolicy.backgroundSyncMode(dataSaver, batterySaver)
        when {
            !inForeground || mode == BackgroundSyncMode.DISABLED -> flowOf(Unit)
            mode == BackgroundSyncMode.BATTERY_30_MIN -> flow {
                emit(Unit)
                while (true) {
                    delay(60_000L)
                    emit(Unit)
                }
            }
            else -> flow {
                emit(Unit)
                while (true) {
                    delay(12_000L)
                    emit(Unit)
                }
            }
        }
    }

    fun observePostComments(postId: String): Flow<List<Comment>> = flow {
        if (postId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        // Always clear displayed list immediately so previous post comments never flash
        emit(emptyList())
        _activePostCommentsId.value = postId
        if (StarterContentCatalog.isStarterId(postId)) {
            updatePostComments(postId) { starterPostComments[postId].orEmpty() }
            try {
                _postCommentsByPostId
                    .map { it[postId].orEmpty() }
                    .distinctUntilChanged()
                    .collect { emit(it) }
            } finally {
                if (_activePostCommentsId.value == postId) _activePostCommentsId.value = null
            }
            return@flow
        }
        coroutineScope {
            val fetcher = launch {
                merge(adaptiveDetailTicker(), detailRefreshSignal, PushSyncBus.events.filter { true })
                    .onStart { emit(Unit) }
                    .collect {
                        runCatching { api().getPostComments(postId).comments }
                            .onSuccess { fetched ->
                                val scoped = fetched.filter { it.parentType == "post" && it.parentId == postId }
                                updatePostComments(postId) { scoped }
                            }
                    }
            }
            try {
                _postCommentsByPostId
                    .map { it[postId].orEmpty() }
                    .distinctUntilChanged()
                    .collect { emit(it) }
            } finally {
                fetcher.cancel()
                if (_activePostCommentsId.value == postId) _activePostCommentsId.value = null
            }
        }
    }

    fun observeLikedPostIds(requestedUserId: String): Flow<Set<String>> = _likedPostIds.asStateFlow()

    fun observeSavedPostIds(requestedUserId: String): Flow<Set<String>> = _savedPostIds.asStateFlow()

    fun observeSavedReelIds(requestedUserId: String): Flow<Set<String>> = _savedReelIds.asStateFlow()

    fun observeSavedReels(): Flow<List<VideoReel>> = _savedReels.asStateFlow()

    fun observeLikedCommentIds(requestedUserId: String): Flow<Set<String>> = _likedCommentIds.asStateFlow()

    fun observeHiddenPostIds(requestedUserId: String): Flow<Set<String>> = _hiddenPostIds.asStateFlow()

    fun observeFollowingIds(requestedUserId: String): Flow<Set<String>> = _followingIds.asStateFlow()

    fun observeSafetyList(requestedUserId: String): Flow<List<SafetyListEntry>> = _safetyList.asStateFlow()

    fun observeNotifications(requestedUserId: String): Flow<List<UserNotification>> = _notifications.asStateFlow()

    fun observeSessions(requestedUserId: String): Flow<List<LoginSession>> = _sessions.asStateFlow()

    fun observeVideos(): Flow<List<VideoReel>> = _videos.asStateFlow()

    fun observeVideoComments(videoId: String): Flow<List<Comment>> = flow {
        if (videoId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        // Always clear displayed list immediately so previous reel comments never flash
        emit(emptyList())
        _activeVideoCommentsId.value = videoId
        if (StarterContentCatalog.isStarterId(videoId)) {
            updateVideoComments(videoId) { starterVideoComments[videoId].orEmpty() }
            try {
                _videoCommentsByVideoId
                    .map { it[videoId].orEmpty() }
                    .distinctUntilChanged()
                    .collect { emit(it) }
            } finally {
                if (_activeVideoCommentsId.value == videoId) _activeVideoCommentsId.value = null
            }
            return@flow
        }
        coroutineScope {
            val fetcher = launch {
                merge(adaptiveDetailTicker(), detailRefreshSignal, PushSyncBus.events.filter { true })
                    .onStart { emit(Unit) }
                    .collect {
                        runCatching { api().getVideoComments(videoId).comments }
                            .onSuccess { fetched ->
                                val scoped = fetched.filter { (it.parentType == "video" || it.parentType == "reel") && it.parentId == videoId }
                                updateVideoComments(videoId) { scoped }
                            }
                    }
            }
            try {
                _videoCommentsByVideoId
                    .map { it[videoId].orEmpty() }
                    .distinctUntilChanged()
                    .collect { emit(it) }
            } finally {
                fetcher.cancel()
                if (_activeVideoCommentsId.value == videoId) _activeVideoCommentsId.value = null
            }
        }
    }

    fun observeLikedVideoIds(requestedUserId: String): Flow<Set<String>> = _likedVideoIds.asStateFlow()

    fun observeGameChallenges(): Flow<List<GameChallenge>> = _challenges.asStateFlow()

    fun observeChats(requestedUserId: String): Flow<List<ChatThread>> = _chats.asStateFlow()

    fun observeChatMessages(chatId: String, requestedUserId: String): Flow<List<ChatMessage>> = flow {
        if (_activeChatMessagesChatId.value != chatId) {
            _activeChatMessagesChatId.value = chatId
            // Show cached messages from Room instantly instead of blank/spinner
            val cached = localCache?.loadChatMessages(chatId).orEmpty()
            _activeChatMessages.value = cached
        }
        coroutineScope {
            val fetcher = launch {
                merge(adaptiveDetailTicker(), detailRefreshSignal, PushSyncBus.events.filter { true }).collect {
                    runCatching { api().getChatMessages(chatId).messages }
                        .onSuccess { fetched ->
                            if (_activeChatMessagesChatId.value == chatId) {
                                _activeChatMessages.value = mergeUnsyncedMessages(chatId, fetched)
                                localCache?.saveServerChatMessages(chatId, fetched)
                            }
                        }
                }
            }
            try {
                _activeChatMessages.collect { emit(it) }
            } finally {
                fetcher.cancel()
            }
        }
    }

    fun observeMarketplace(): Flow<List<MarketplaceListing>> = _marketplace.asStateFlow()

    fun observeLiveRooms(): Flow<List<LiveRoom>> = _liveRooms.asStateFlow()

    fun observeLiveMessages(roomId: String): Flow<List<LiveMessage>> = flow {
        merge(adaptiveDetailTicker(), detailRefreshSignal, PushSyncBus.events.filter { true }).collect {
            val messages = api().getLiveMessages(roomId).messages
            emit(messages)
        }
    }

    fun observeWalletTransactions(requestedUserId: String): Flow<List<WalletTransaction>> = _walletTransactions.asStateFlow()

    fun observeWithdrawals(requestedUserId: String): Flow<List<WithdrawRecord>> = _withdrawals.asStateFlow()

    // --- Profile, Account & Global Settings ---

    suspend fun isUsernameAvailable(username: String): Boolean {
        val clean = username.trim().lowercase().removePrefix("@")
        if (clean.length < 3 || !clean.matches(Regex("^[a-z0-9_]+$"))) return false
        return try {
            api().checkUsername(clean, excludeUserId = userId).available
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    suspend fun updateAccountDetails(
        displayName: String,
        username: String,
        email: String,
        phone: String,
        dateOfBirth: String,
        gender: String,
        country: CountryInfo,
        state: String = "",
        city: String,
        bio: String,
        website: String,
        work: String,
        education: String,
        relationshipStatus: String,
        photoUrl: String,
        coverPhotoUrl: String
    ): Result<Unit> = runApiMutation {
        val cleanName = displayName.trim().take(50)
        val cleanUsername = username.trim().lowercase().removePrefix("@").take(30)
        val cleanEmail = email.trim().lowercase().take(120)
        val cleanPhone = phone.trim().take(25)
        val cleanState = state.trim().ifBlank { country.defaultState }.take(60)
        val cleanCity = city.trim().ifBlank { country.defaultCity }.take(60)
        require(cleanName.isNotEmpty()) { "Full name is required" }
        require(cleanUsername.length >= 3) { "Username must be at least 3 characters" }
        require(cleanEmail.isNotEmpty() || cleanPhone.isNotEmpty()) {
            "At least one email or phone number is required"
        }
        if (cleanEmail.isNotEmpty()) {
            require(cleanEmail.contains("@")) { "Valid email is required" }
        }
        if (cleanPhone.isNotEmpty()) {
            require(cleanPhone.length >= 7) { "Valid phone is required" }
        }

        val cleanPhoto = photoUrl.trim().let { raw ->
            if (raw.startsWith("data:image/")) {
                require(raw.length <= 1_500_000) { "Profile photo is too large; please select a smaller image." }
                raw
            } else {
                raw.take(1500)
            }
        }
        val cleanCover = coverPhotoUrl.trim().let { raw ->
            if (raw.startsWith("data:image/")) {
                require(raw.length <= 1_500_000) { "Cover photo is too large; please select a smaller image." }
                raw
            } else {
                raw.take(1500)
            }
        }

        val res = api().updateAccountDetails(
            UpdateAccountRequest(
                displayName = cleanName,
                username = cleanUsername,
                email = cleanEmail,
                phone = cleanPhone,
                dateOfBirth = dateOfBirth.trim().take(30),
                gender = gender.trim().take(30),
                countryCode = country.code,
                countryName = country.name,
                countryFlag = country.flag,
                currencyCode = country.currencyCode,
                state = cleanState,
                city = cleanCity,
                bio = bio.trim().take(200),
                website = website.trim().take(150),
                work = work.trim().take(100),
                education = education.trim().take(100),
                relationshipStatus = relationshipStatus.trim().take(40),
                photoUrl = cleanPhoto,
                coverPhotoUrl = cleanCover
            )
        )
        res.user?.let { _privateUser.value = it }
        runCatching { _publicUsers.value = api().getPublicUsers().users.filter { it.accountStatus != "deactivated" } }
    }

    suspend fun markEmailVerified(
        email: String,
        verificationProof: String = "",
        code: String = ""
    ): Result<Unit> = runApiMutation {
        val cleanEmail = email.trim().lowercase().take(120)
        require(cleanEmail.contains("@")) { "Valid email is required" }
        val res = api().markEmailVerified(
            MarkEmailVerifiedRequest(
                email = cleanEmail,
                verificationProof = verificationProof.trim(),
                code = code.trim()
            )
        )
        res.user?.let { _privateUser.value = it }
    }

    suspend fun updatePrivacySettings(
        privacyPosts: String,
        privacyFollow: String,
        privacyMessage: String,
        privacyFriends: String,
        privacyTag: String,
        privacyContact: String,
        privacyBirthday: String,
        searchableByEmail: Boolean,
        searchableByPhone: Boolean,
        searchableByUsername: Boolean,
        privacyReels: String = "Everyone",
        privacyStatus: String = "Everyone",
        privacyLastSeen: String = "Everyone",
        privacyLeaderboard: String = "Everyone",
        privacyProfileInfo: String = "Everyone"
    ): Result<Unit> = runApiMutation {
        val res = api().updatePrivacy(
            UpdatePrivacyRequest(
                privacyPosts = privacyPosts,
                privacyReels = privacyReels,
                privacyStatus = privacyStatus,
                privacyFollow = privacyFollow,
                privacyMessage = privacyMessage,
                privacyFriends = privacyFriends,
                privacyLastSeen = privacyLastSeen,
                privacyLeaderboard = privacyLeaderboard,
                privacyProfileInfo = privacyProfileInfo,
                privacyTag = privacyTag,
                privacyContact = privacyContact,
                privacyBirthday = privacyBirthday,
                searchableByEmail = searchableByEmail,
                searchableByPhone = searchableByPhone,
                searchableByUsername = searchableByUsername
            )
        )
        res.user?.let { _privateUser.value = it }
    }

    suspend fun recordReelInteraction(
        reelId: String,
        action: String = "",
        watchSeconds: Int = 0,
        finished: Boolean = false,
        rewatch: Boolean = false,
        notInterested: Boolean = false
    ) {
        if (reelId.isBlank() || StarterContentCatalog.isStarterId(reelId)) return
        runCatching {
            api().recordReelInteraction(
                reelId = reelId,
                body = ReelInteractionRequest(
                    action = action,
                    watchSeconds = watchSeconds,
                    finished = finished,
                    rewatch = rewatch,
                    notInterested = notInterested
                )
            )
        }
    }

    suspend fun fetchLeaderboard(scope: String = "friends", period: String = "week", game: String = "ALL"): Result<LeaderboardResponse> =
        runCatching { api().getLeaderboard(scope = scope, period = period, game = game) }

    suspend fun findMatchmakingOpponents(gameName: String = "ALL", waitSeconds: Int = 0): Result<MatchmakingResponse> =
        runCatching { api().findMatchmakingOpponents(gameName = gameName, waitSeconds = waitSeconds) }

    suspend fun findTeamCandidates(gameName: String = "ALL"): Result<FindTeamResponse> =
        runCatching { api().findTeamCandidates(gameName = gameName) }

    suspend fun fetchLiveMatches(): Result<List<GameChallenge>> =
        runCatching { api().getLiveMatches().matches }

    suspend fun updateNotificationSettings(
        notifLikes: Boolean,
        notifComments: Boolean,
        notifFollows: Boolean,
        notifMessages: Boolean,
        notifChallenges: Boolean,
        notifLive: Boolean,
        notifFriendRequests: Boolean,
        notifPush: Boolean,
        notifSound: Boolean,
        notifVibration: Boolean,
        notifEmail: Boolean,
        notifFollowingPosts: Boolean = false,
        notifGroupMessages: Boolean = true
    ): Result<Unit> = runApiMutation {
        val res = api().updateNotifications(
            UpdateNotificationsRequest(
                notifLikes = notifLikes,
                notifComments = notifComments,
                notifFollows = notifFollows,
                notifMessages = notifMessages,
                notifGroupMessages = notifGroupMessages,
                notifChallenges = notifChallenges,
                notifLive = notifLive,
                notifFriendRequests = notifFriendRequests,
                notifPush = notifPush,
                notifSound = notifSound,
                notifVibration = notifVibration,
                notifEmail = notifEmail,
                notifFollowingPosts = notifFollowingPosts
            )
        )
        res.user?.let { _privateUser.value = it }
    }

    suspend fun updateSecuritySettings(
        twoFactorEnabled: Boolean,
        loginAlertsEnabled: Boolean,
        passwordLockEnabled: Boolean = false
    ): Result<Unit> = runApiMutation {
        val res = api().updateSecurity(
            UpdateSecurityRequest(
                twoFactorEnabled = twoFactorEnabled,
                loginAlertsEnabled = loginAlertsEnabled,
                passwordLockEnabled = passwordLockEnabled
            )
        )
        res.user?.let { _privateUser.value = it }
    }

    suspend fun verifyPassword(password: String): Result<Unit> = runApiMutation {
        require(password.isNotEmpty()) { "Enter your WeApp password." }
        api().verifyPassword(VerifyPasswordRequest(password))
    }

    suspend fun updateAccountPassword(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String
    ): Result<Unit> = runApiMutation {
        val res = api().updatePassword(
            UpdatePasswordRequest(
                currentPassword = currentPassword,
                newPassword = newPassword,
                confirmPassword = confirmPassword
            )
        )
        val nextToken = res.resolvedAccessToken()
        if (nextToken.isNotBlank()) {
            ApiClient.setTokens(nextToken, res.refreshToken.ifBlank { null })
            onAuthTokenRotated(nextToken)
        }
        FirebaseAuthSyncService.updateCurrentFirebasePasswordIfInitialized(newPassword)
        runCatching {
            _privateUser.value = api().getMe().user
            _notifications.value = api().getNotifications().notifications
        }
    }

    suspend fun updateAppearanceAndAdsSettings(
        themeMode: String,
        fontSize: String,
        language: String,
        dataSaver: Boolean,
        batterySaver: Boolean,
        autoPlayVideos: Boolean,
        showFewerAds: Boolean
    ): Result<Unit> = runApiMutation {
        val safeLang = if (GlobalLanguages.supported.any { it.first == language }) language else "en"
        val safeTheme = if (themeMode in listOf("dark", "light", "system")) themeMode else "light"
        val safeFont = if (fontSize in listOf("small", "medium", "large")) fontSize else "medium"
        val res = api().updateAppearance(
            UpdateAppearanceRequest(
                themeMode = safeTheme,
                fontSize = safeFont,
                language = safeLang,
                dataSaver = dataSaver,
                batterySaver = batterySaver,
                autoPlayVideos = autoPlayVideos,
                showFewerAds = showFewerAds
            )
        )
        res.user?.let { _privateUser.value = it }
    }

    suspend fun registerCurrentSession(city: String, countryName: String): Result<Unit> = runApiMutation {
        api().registerSession(
            SessionRegisterRequest(
                deviceName = ApiClient.currentDeviceName(),
                deviceKey = ApiClient.currentDeviceKey(),
                city = city.ifBlank { "Global" }.take(60),
                countryName = countryName.ifBlank { "Global" }.take(60)
            )
        )
        runCatching { _sessions.value = api().getSessions().sessions }
    }

    suspend fun revokeOtherSessions(): Result<Unit> = runApiMutation {
        val res = api().revokeOtherSessions(ApiClient.currentDeviceKey())
        val nextToken = res.resolvedAccessToken()
        if (nextToken.isNotBlank()) {
            ApiClient.setTokens(nextToken, res.refreshToken.ifBlank { null })
            onAuthTokenRotated(nextToken)
        }
        _sessions.value = api().getSessions().sessions
    }

    suspend fun deactivateAccount(): Result<Unit> = runApiMutation {
        api().deactivateAccount()
    }

    suspend fun deleteAccountData(): Result<Unit> = runApiMutation {
        api().deleteAccount()
        FirebaseAuthSyncService.deleteCurrentFirebaseUserIfInitialized()
    }

    suspend fun buildUserDataExportJson(): String {
        return api().exportUserData().use { it.string() }
    }

    // --- Safety, Blocking, Muting, Reporting & Notifications ---

    suspend fun setSafetyEntry(targetUserId: String, targetName: String, listType: String): Result<Unit> = runApiMutation {
        if (userId == targetUserId) return@runApiMutation
        val safeType = if (listType in listOf("blocked", "muted", "restricted")) listType else "blocked"
        if (safeType == "blocked") {
            blockUser(targetUserId, targetName).getOrThrow()
            return@runApiMutation
        }
        api().setSafetyEntry(
            targetUserId = targetUserId,
            body = SafetyEntryRequest(
                targetName = targetName.trim().ifBlank { "WeApp User" }.take(50),
                listType = safeType
            )
        )
        _safetyList.value = api().getSafetyList().safetyList
    }

    suspend fun blockUser(targetUserId: String, targetName: String): Result<Unit> {
        if (targetUserId.isBlank() || userId == targetUserId) {
            return Result.failure(IllegalArgumentException("Cannot block this user."))
        }
        val prevPosts = _posts.value
        val prevSavedPosts = _savedPosts.value
        val prevVideos = _videos.value
        val prevSavedReels = _savedReels.value
        val prevChats = _chats.value
        val prevSafety = _safetyList.value
        val prevFollowing = _followingIds.value

        _posts.value = prevPosts.filterNot { it.authorId == targetUserId }
        _savedPosts.value = prevSavedPosts.filterNot { it.authorId == targetUserId }
        _videos.value = prevVideos.filterNot { it.authorId == targetUserId }
        _savedReels.value = prevSavedReels.filterNot { it.authorId == targetUserId }
        _chats.value = prevChats.filterNot { !it.isGroup && it.peerId == targetUserId }
        _followingIds.value = prevFollowing - targetUserId
        if (prevSafety.none { it.targetUserId == targetUserId && it.listType == "blocked" }) {
            _safetyList.value = listOf(
                SafetyListEntry(
                    id = "blk_$targetUserId",
                    userId = userId,
                    targetUserId = targetUserId,
                    targetName = targetName.ifBlank { "WeApp User" },
                    listType = "blocked"
                )
            ) + prevSafety.filterNot { it.targetUserId == targetUserId }
        }

        return try {
            api().blockUser(targetUserId, BlockUserRequest(targetName = targetName.trim().ifBlank { "WeApp User" }.take(60)))
            runCatching { _safetyList.value = api().getSafetyList().safetyList }
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _posts.value = prevPosts
            _savedPosts.value = prevSavedPosts
            _videos.value = prevVideos
            _savedReels.value = prevSavedReels
            _chats.value = prevChats
            _safetyList.value = prevSafety
            _followingIds.value = prevFollowing
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun removeSafetyEntry(targetUserId: String): Result<Unit> = runApiMutation {
        api().unblockUser(targetUserId)
        runCatching { api().removeSafetyEntry(targetUserId) }
        _safetyList.value = api().getSafetyList().safetyList
    }

    suspend fun hidePost(postId: String): Result<Unit> {
        val prevHidden = _hiddenPostIds.value
        val prevPosts = _posts.value
        val prevSaved = _savedPosts.value
        _hiddenPostIds.value = prevHidden + postId
        _posts.value = prevPosts.filterNot { it.id == postId }
        _savedPosts.value = prevSaved.filterNot { it.id == postId }
        if (StarterContentCatalog.isStarterId(postId)) {
            hiddenStarterIds.add(postId)
            return Result.success(Unit)
        }
        return try {
            api().hidePostById(postId)
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _hiddenPostIds.value = prevHidden
            _posts.value = prevPosts
            _savedPosts.value = prevSaved
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun submitReport(
        targetType: String,
        targetId: String,
        reason: String,
        details: String
    ): Result<Unit> = runApiMutation {
        val safeType = if (targetType in listOf("post", "user", "comment", "reel", "message")) targetType else "post"
        val safeReason = if (reason in ReportReasons.all) reason else "Spam"
        val cleanDetails = details.trim().take(500)
        if ((safeType == "post" || safeType == "reel") && StarterContentCatalog.isStarterId(targetId)) {
            return@runApiMutation
        }
        if (safeType == "comment" && StarterContentCatalog.isStarterCommentId(targetId)) {
            return@runApiMutation
        }
        when (safeType) {
            "post" -> api().reportPost(targetId, ReportItemRequest(safeReason, cleanDetails))
            "reel" -> api().reportReel(targetId, ReportItemRequest(safeReason, cleanDetails))
            "comment" -> api().reportComment(targetId, ReportItemRequest(safeReason, cleanDetails))
            "message" -> api().reportMessage(targetId, ReportItemRequest(safeReason, cleanDetails))
            else -> api().submitReport(
                ContentReportRequest(
                    targetType = safeType,
                    targetId = targetId,
                    reason = safeReason,
                    details = cleanDetails
                )
            )
        }
    }

    suspend fun markAllNotificationsRead(): Result<Unit> = runApiMutation {
        api().markAllNotificationsRead()
        _notifications.value = api().getNotifications().notifications
    }

    // --- Wallet & Subscriptions ---

    suspend fun claimDailyCoins(): Result<Unit> = runApiMutation {
        val res = api().claimDailyCoins()
        res.user?.let { _privateUser.value = it }
        runCatching {
            _walletTransactions.value = api().getWalletTransactions().transactions
            _notifications.value = api().getNotifications().notifications
        }
    }

    suspend fun claimWatchVideoReward(videoId: String, watchSeconds: Int): Result<Long> {
        val cleanId = videoId.trim()
        if (cleanId.isEmpty() || StarterContentCatalog.isStarterId(cleanId) || watchSeconds < 10 || cleanId in claimedWatchVideoIds) {
            return Result.success(0L)
        }
        return try {
            val res = api().watchVideoReward(
                WatchVideoRewardRequest(
                    videoId = cleanId,
                    watchSeconds = watchSeconds.coerceIn(10, 3600)
                )
            )
            claimedWatchVideoIds += cleanId
            res.user?.let { _privateUser.value = it }
            runCatching {
                _walletTransactions.value = api().getWalletTransactions().transactions
            }
            _isServerReachable.value = true
            Result.success(res.awardedCoins)
        } catch (e: CancellationException) {
            throw e
        } catch (e: retrofit2.HttpException) {
            if (e.code() == 409) {
                claimedWatchVideoIds += cleanId
                Result.success(0L)
            } else {
                Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun upgradeSubscription(plan: SubscriptionPlan, paystackReference: String = ""): Result<Unit> = runApiMutation {
        if (plan != SubscriptionPlan.FREE) {
            require(paystackReference.trim().isNotEmpty()) {
                "Verified Paystack payment reference is required for ${plan.code}."
            }
        }
        val res = api().upgradePlan(
            UpgradePlanRequest(
                plan = plan.code,
                paystackReference = paystackReference.trim()
            )
        )
        res.user?.let { _privateUser.value = it }
        runCatching {
            _walletTransactions.value = api().getWalletTransactions().transactions
            _notifications.value = api().getNotifications().notifications
        }
    }

    suspend fun initializePaystackCheckout(plan: SubscriptionPlan): Result<PaystackInitResponse> {
        return try {
            val res = api().initializePaystackPayment(PaystackInitRequest(plan = plan.code))
            _isServerReachable.value = true
            Result.success(res)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun verifyPaystackPaymentStatus(reference: String): Result<PaystackVerifyResponse> {
        return try {
            val res = api().verifyPaystackPayment(reference)
            res.user?.let { _privateUser.value = it }
            if (res.verified) {
                runCatching {
                    _walletTransactions.value = api().getWalletTransactions().transactions
                    _notifications.value = api().getNotifications().notifications
                }
            }
            Result.success(res)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun refreshProfileAndWallet(): Result<Unit> = runApiMutation {
        _privateUser.value = api().getMe().user
        runCatching {
            _walletTransactions.value = api().getWalletTransactions().transactions
            _notifications.value = api().getNotifications().notifications
        }
    }

    suspend fun withdrawCoins(
        amountCoins: Long,
        payoutMethod: String,
        destination: String,
        idempotencyKey: String
    ): Result<Unit> = runApiMutation {
        require(amountCoins >= 1000L) { "Minimum withdrawal is 1000 WeCoins." }
        val cleanDest = destination.trim().take(120)
        require(cleanDest.length >= 4) { "Valid payout destination is required." }
        val safeMethod = if (payoutMethod == "mobile_money") "mobile_money" else "bank_transfer"
        val res = api().withdrawCoins(
            WithdrawRequest(
                amountCoins = amountCoins,
                payoutMethod = safeMethod,
                destination = cleanDest,
                idempotencyKey = idempotencyKey.trim()
            )
        )
        res.user?.let { _privateUser.value = it }
        runCatching {
            _withdrawals.value = api().getWithdrawals().withdrawals
            _walletTransactions.value = api().getWalletTransactions().transactions
            _notifications.value = api().getNotifications().notifications
        }
    }

    // --- WhatsApp-style 24h Status, Legacy Stories & Posts ---

    suspend fun updateProfileOrCoverPhotoInstant(imageUri: Uri, isCover: Boolean): Result<Unit> {
        val ctx = appContext ?: return Result.failure(IllegalStateException("Context unavailable"))
        val cache = localCache ?: return Result.failure(IllegalStateException("Local storage unavailable"))
        val clientId = UUID.randomUUID().toString()
        val prepared = OutboxMediaStore.prepareImageForOutbox(ctx, imageUri, clientId)
            ?: return Result.failure(IllegalStateException("Unable to read selected photo."))
        val localUriStr = Uri.fromFile(java.io.File(prepared.localMediaPath)).toString()
        _privateUser.value = _privateUser.value?.let { me ->
            if (isCover) me.copy(coverPhotoUrl = localUriStr) else me.copy(photoUrl = localUriStr)
        }
        val payload = PhotoUpdateOutboxPayload(clientId = clientId, isCover = isCover)
        cache.outboxDao.upsert(
            OutboxActionEntity(
                clientId = clientId,
                actionType = if (isCover) OutboxActionType.UPDATE_COVER_PHOTO else OutboxActionType.UPDATE_PROFILE_PHOTO,
                payloadJson = photoPayloadAdapter.toJson(payload),
                localMediaPath = prepared.localMediaPath,
                localThumbPath = prepared.localThumbPath,
                mediaType = "image",
                status = OutboxStatus.QUEUED,
                progress = 0.05f
            )
        )
        OutboxSyncWorker.enqueue(ctx)
        return Result.success(Unit)
    }

    suspend fun createStatus(
        mediaType: String,
        mediaUrl: String = "",
        text: String = "",
        backgroundColor: String = "#7C3AED"
    ): Result<Unit> {
        val safeType = if (mediaType in listOf("image", "video", "text")) mediaType else "text"
        val cleanText = text.trim().take(500)
        val trimmedMedia = mediaUrl.trim()
        val ctx = appContext
        val cache = localCache
        if (ctx != null && cache != null) {
            val clientStatusId = UUID.randomUUID().toString()
            var localMediaPath = ""
            var localThumbPath = ""
            var remoteMediaUrl = ""
            if (safeType != "text" && trimmedMedia.isNotBlank()) {
                if (isLocalUriString(trimmedMedia)) {
                    val prepared = if (safeType == "video") {
                        OutboxMediaStore.prepareVideoForOutbox(ctx, parseLocalUri(trimmedMedia), clientStatusId)
                    } else {
                        OutboxMediaStore.prepareImageForOutbox(ctx, parseLocalUri(trimmedMedia), clientStatusId)
                    } ?: return Result.failure(IllegalStateException("Unable to read status media."))
                    localMediaPath = prepared.localMediaPath
                    localThumbPath = prepared.localThumbPath
                } else {
                    remoteMediaUrl = trimmedMedia
                }
            }
            val now = System.currentTimeMillis()
            val me = _privateUser.value
            val optimisticMedia = if (localMediaPath.isNotBlank()) Uri.fromFile(java.io.File(localMediaPath)).toString() else remoteMediaUrl
            val optimisticThumb = if (localThumbPath.isNotBlank()) Uri.fromFile(java.io.File(localThumbPath)).toString() else optimisticMedia
            val optimistic = StatusItem(
                id = clientStatusId,
                authorId = userId,
                authorName = me?.displayName?.ifBlank { me.username }.orEmpty().ifBlank { "Me" },
                authorPhotoUrl = me?.photoUrl.orEmpty(),
                mediaType = safeType,
                mediaUrl = optimisticMedia,
                thumbnailUrl = optimisticThumb,
                clientStatusId = clientStatusId,
                text = cleanText,
                backgroundColor = backgroundColor,
                expiresAtMillis = now + 24 * 60 * 60 * 1000L,
                localSyncState = LocalSyncState.POSTING,
                uploadProgress = if (localMediaPath.isNotBlank()) 0.08f else 0.5f,
                createdAt = now
            )
            _statuses.value = listOf(optimistic) + _statuses.value.filterNot { it.id == clientStatusId }
            cache.upsertLocalStatus(optimistic, LocalSyncState.POSTING, optimistic.uploadProgress, localMediaPath, localThumbPath)
            val payload = StatusOutboxPayload(
                clientStatusId = clientStatusId,
                mediaType = safeType,
                text = cleanText,
                backgroundColor = backgroundColor,
                remoteMediaUrl = remoteMediaUrl
            )
            cache.outboxDao.upsert(
                OutboxActionEntity(
                    clientId = clientStatusId,
                    actionType = OutboxActionType.CREATE_STATUS,
                    payloadJson = statusPayloadAdapter.toJson(payload),
                    localMediaPath = localMediaPath,
                    localThumbPath = localThumbPath,
                    mediaType = safeType,
                    status = OutboxStatus.QUEUED,
                    progress = optimistic.uploadProgress,
                    createdAt = now
                )
            )
            OutboxSyncWorker.enqueue(ctx)
            return Result.success(Unit)
        }
        return runApiMutation {
            val created = api().createStatus(
                CreateStatusRequest(
                    mediaType = safeType,
                    mediaUrl = trimmedMedia,
                    text = cleanText,
                    backgroundColor = backgroundColor
                )
            ).status
            if (created != null) {
                _statuses.value = listOf(created) + _statuses.value.filterNot { it.id == created.id }
            }
            runCatching { _statuses.value = api().getStatusFeed().statuses }
        }
    }

    suspend fun markStatusViewed(statusId: String): Result<Unit> {
        val prevStatuses = _statuses.value
        _statuses.value = prevStatuses.map { item ->
            if (item.id == statusId) item.copy(viewedByMe = true) else item
        }
        return try {
            val res = api().markStatusViewed(statusId)
            val updated = res.status
            _statuses.value = _statuses.value.map { item ->
                if (item.id == statusId) {
                    updated ?: item.copy(viewedByMe = true, viewsCount = res.viewsCount.coerceAtLeast(item.viewsCount))
                } else {
                    item
                }
            }
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _statuses.value = prevStatuses
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun deleteStatus(statusId: String): Result<Unit> = runApiMutation {
        api().deleteStatus(statusId)
        _statuses.value = _statuses.value.filterNot { it.id == statusId }
    }

    suspend fun createStory(caption: String, accentStyle: String): Result<Unit> = runApiMutation {
        val cleanCaption = caption.trim().take(120)
        require(cleanCaption.isNotEmpty()) { "Story caption cannot be empty" }
        val safeStyle = if (accentStyle in listOf("purple", "blue", "sunset", "emerald")) accentStyle else "purple"
        api().createStory(CreateStoryRequest(cleanCaption, safeStyle)).story?.let { created ->
            _stories.value = listOf(created) + _stories.value.filterNot { it.id == created.id }
        }
        _stories.value = api().getStories().stories
    }

    suspend fun createPost(
        content: String,
        category: String,
        mediaUrl: String = "",
        mediaType: String = "none",
        privacy: String = "Public"
    ): Result<Unit> {
        val cleanContent = content.trim().take(5000)
        val cleanCat = category.trim().ifBlank { "Social" }.take(40)
        val cleanMediaUrl = mediaUrl.trim()
        val safeMediaType = if (cleanMediaUrl.isNotEmpty() && mediaType in listOf("image", "video")) mediaType else "none"
        val safePrivacy = if (privacy in listOf("Public", "Friends Only", "Friends of Friends", "Only Me")) privacy else "Public"
        if (cleanContent.isEmpty() && cleanMediaUrl.isEmpty()) {
            return Result.failure(IllegalArgumentException("Post content or media cannot be empty"))
        }

        val ctx = appContext
        val cache = localCache
        if (ctx != null && cache != null) {
            val clientPostId = UUID.randomUUID().toString()
            var localMediaPath = ""
            var localThumbPath = ""
            var remoteMediaUrl = ""
            if (safeMediaType != "none" && cleanMediaUrl.isNotEmpty()) {
                if (isLocalUriString(cleanMediaUrl)) {
                    val prepared = if (safeMediaType == "video") {
                        OutboxMediaStore.prepareVideoForOutbox(ctx, parseLocalUri(cleanMediaUrl), clientPostId)
                    } else {
                        OutboxMediaStore.prepareImageForOutbox(ctx, parseLocalUri(cleanMediaUrl), clientPostId)
                    } ?: return Result.failure(IllegalStateException("Unable to prepare selected media."))
                    localMediaPath = prepared.localMediaPath
                    localThumbPath = prepared.localThumbPath
                } else {
                    remoteMediaUrl = cleanMediaUrl
                }
            }
            val now = System.currentTimeMillis()
            val me = _privateUser.value
            val optimisticMedia = if (localMediaPath.isNotBlank()) Uri.fromFile(java.io.File(localMediaPath)).toString() else remoteMediaUrl
            val optimisticThumb = if (localThumbPath.isNotBlank()) Uri.fromFile(java.io.File(localThumbPath)).toString() else optimisticMedia
            val optimistic = Post(
                id = clientPostId,
                authorId = userId,
                authorName = me?.displayName?.ifBlank { me.username }.orEmpty().ifBlank { "Me" },
                authorCity = me?.city.orEmpty(),
                authorCountryCode = me?.countryCode.orEmpty().ifBlank { "US" },
                authorCountryFlag = me?.countryFlag.orEmpty().ifBlank { "🇺🇸" },
                authorPlan = me?.plan.orEmpty().ifBlank { "FREE" },
                content = cleanContent,
                mediaUrl = optimisticMedia,
                thumbnailUrl = optimisticThumb,
                clientPostId = clientPostId,
                mediaType = safeMediaType,
                category = cleanCat,
                postPrivacy = safePrivacy,
                localSyncState = LocalSyncState.POSTING,
                uploadProgress = if (localMediaPath.isNotBlank()) 0.08f else 0.5f,
                createdAt = now
            )
            _posts.value = listOf(optimistic) + _posts.value.filterNot { it.id == clientPostId }
            cache.upsertLocalPost(optimistic, LocalSyncState.POSTING, optimistic.uploadProgress, localMediaPath, localThumbPath)
            val payload = PostOutboxPayload(
                clientPostId = clientPostId,
                content = cleanContent,
                category = cleanCat,
                mediaType = safeMediaType,
                privacy = safePrivacy,
                remoteMediaUrl = remoteMediaUrl
            )
            cache.outboxDao.upsert(
                OutboxActionEntity(
                    clientId = clientPostId,
                    actionType = OutboxActionType.CREATE_POST,
                    payloadJson = postPayloadAdapter.toJson(payload),
                    localMediaPath = localMediaPath,
                    localThumbPath = localThumbPath,
                    mediaType = safeMediaType,
                    status = OutboxStatus.QUEUED,
                    progress = optimistic.uploadProgress,
                    createdAt = now
                )
            )
            OutboxSyncWorker.enqueue(ctx)
            return Result.success(Unit)
        }

        return runApiMutation {
            api().createPost(
                CreatePostRequest(
                    content = cleanContent,
                    category = cleanCat,
                    mediaUrl = if (safeMediaType == "none") "" else cleanMediaUrl,
                    mediaType = safeMediaType,
                    privacy = safePrivacy
                )
            ).post?.let { created ->
                _posts.value = listOf(created) + _posts.value.filterNot { it.id == created.id }
            }
            safeRefreshFeed()
            runCatching { _walletTransactions.value = api().getWalletTransactions().transactions }
        }
    }

    suspend fun toggleLikePost(postId: String, currentlyLiked: Boolean): Result<Unit> {
        val prevLiked = _likedPostIds.value
        val prevPosts = _posts.value
        val prevSaved = _savedPosts.value
        val nextLiked = !currentlyLiked
        val delta = if (nextLiked) 1L else -1L
        _likedPostIds.value = if (nextLiked) prevLiked + postId else prevLiked - postId
        _posts.value = prevPosts.map { post ->
            if (post.id == postId) post.copy(likesCount = (post.likesCount + delta).coerceAtLeast(0L)) else post
        }
        _savedPosts.value = prevSaved.map { post ->
            if (post.id == postId) post.copy(likesCount = (post.likesCount + delta).coerceAtLeast(0L)) else post
        }
        if (StarterContentCatalog.isStarterId(postId)) {
            return Result.success(Unit)
        }
        return try {
            val res = if (currentlyLiked) api().unlikePost(postId) else api().likePost(postId)
            _likedPostIds.value = if (res.liked) _likedPostIds.value + postId else _likedPostIds.value - postId
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _likedPostIds.value = prevLiked
            _posts.value = prevPosts
            _savedPosts.value = prevSaved
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun toggleSavePost(postId: String, currentlySaved: Boolean): Result<Unit> {
        val prevSavedIds = _savedPostIds.value
        val prevPosts = _posts.value
        val prevSavedPosts = _savedPosts.value
        val nextSaved = !currentlySaved
        _savedPostIds.value = if (nextSaved) prevSavedIds + postId else prevSavedIds - postId
        if (!nextSaved) {
            _savedPosts.value = prevSavedPosts.filterNot { it.id == postId }
        }
        if (StarterContentCatalog.isStarterId(postId)) {
            if (nextSaved) {
                val target = prevPosts.firstOrNull { it.id == postId }
                if (target != null && prevSavedPosts.none { it.id == postId }) {
                    _savedPosts.value = listOf(target) + prevSavedPosts
                }
            }
            return Result.success(Unit)
        }
        return try {
            val res = api().toggleSavePost(postId, ToggleSaveRequest(saved = nextSaved))
            _savedPostIds.value = if (res.saved) _savedPostIds.value + postId else _savedPostIds.value - postId
            runCatching { _savedPosts.value = api().getSavedPosts().posts }
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _savedPostIds.value = prevSavedIds
            _posts.value = prevPosts
            _savedPosts.value = prevSavedPosts
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun refreshSavedPosts(): Result<Unit> = runApiMutation {
        _savedPosts.value = api().getSavedPosts().posts
        runCatching { _savedReels.value = api().getSavedReels().videos }
    }

    suspend fun editPostCaption(postId: String, newCaption: String): Result<Unit> {
        val cleanContent = newCaption.trim().take(5000)
        val existing = _posts.value.firstOrNull { it.id == postId }
            ?: _savedPosts.value.firstOrNull { it.id == postId }
        if (cleanContent.isEmpty() && existing?.mediaUrl?.isNotBlank() != true) {
            return Result.failure(IllegalArgumentException("Post caption cannot be empty"))
        }
        val prevPosts = _posts.value
        val prevSaved = _savedPosts.value
        val now = System.currentTimeMillis()
        _posts.value = prevPosts.map { if (it.id == postId) it.copy(content = cleanContent, isEdited = true, editedAt = now) else it }
        _savedPosts.value = prevSaved.map { if (it.id == postId) it.copy(content = cleanContent, isEdited = true, editedAt = now) else it }
        return try {
            val updated = api().editPost(postId, UpdatePostRequest(cleanContent)).post
            if (updated != null) {
                _posts.value = _posts.value.map { if (it.id == postId) updated else it }
                _savedPosts.value = _savedPosts.value.map { if (it.id == postId) updated else it }
            }
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _posts.value = prevPosts
            _savedPosts.value = prevSaved
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun deletePost(postId: String): Result<Unit> {
        val prevPosts = _posts.value
        val prevSavedPosts = _savedPosts.value
        val prevSavedIds = _savedPostIds.value
        val prevLikedIds = _likedPostIds.value
        val prevHiddenIds = _hiddenPostIds.value
        _posts.value = prevPosts.filterNot { it.id == postId }
        _savedPosts.value = prevSavedPosts.filterNot { it.id == postId }
        _savedPostIds.value = prevSavedIds - postId
        _likedPostIds.value = prevLikedIds - postId
        _hiddenPostIds.value = prevHiddenIds - postId
        return try {
            api().softDeletePost(postId)
            safeRefreshFeed()
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _posts.value = prevPosts
            _savedPosts.value = prevSavedPosts
            _savedPostIds.value = prevSavedIds
            _likedPostIds.value = prevLikedIds
            _hiddenPostIds.value = prevHiddenIds
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun addPostComment(
        postId: String,
        text: String,
        replyToCommentId: String = "",
        replyToAuthorName: String = ""
    ): Result<Unit> {
        val cleanText = text.trim().take(1000)
        if (cleanText.isEmpty()) return Result.failure(IllegalArgumentException("Comment cannot be empty"))
        if (StarterContentCatalog.isStarterId(postId)) {
            val starterCommentId = "${StarterContentCatalog.COMMENT_PREFIX}${UUID.randomUUID()}"
            val me = _privateUser.value
            val localComment = Comment(
                id = starterCommentId,
                parentType = "post",
                parentId = postId,
                authorId = userId,
                authorName = me?.displayName?.ifBlank { me.username }.orEmpty().ifBlank { "Me" },
                text = cleanText,
                replyToCommentId = replyToCommentId.trim().take(64),
                replyToAuthorName = replyToAuthorName.trim().take(60),
                clientCommentId = starterCommentId,
                localSyncState = LocalSyncState.SYNCED,
                createdAt = System.currentTimeMillis()
            )
            val updatedList = starterPostComments[postId].orEmpty() + localComment
            starterPostComments[postId] = updatedList
            updatePostComments(postId) { updatedList }
            _posts.value = _posts.value.map { if (it.id == postId) it.copy(commentsCount = it.commentsCount + 1L) else it }
            _savedPosts.value = _savedPosts.value.map { if (it.id == postId) it.copy(commentsCount = it.commentsCount + 1L) else it }
            return Result.success(Unit)
        }
        val clientCommentId = UUID.randomUUID().toString()
        val me = _privateUser.value
        val optimistic = Comment(
            id = clientCommentId,
            parentType = "post",
            parentId = postId,
            authorId = userId,
            authorName = me?.displayName?.ifBlank { me.username }.orEmpty().ifBlank { "Me" },
            text = cleanText,
            replyToCommentId = replyToCommentId.trim().take(64),
            replyToAuthorName = replyToAuthorName.trim().take(60),
            clientCommentId = clientCommentId,
            localSyncState = LocalSyncState.SENDING,
            createdAt = System.currentTimeMillis()
        )
        updatePostComments(postId) { it + optimistic }
        _posts.value = _posts.value.map { if (it.id == postId) it.copy(commentsCount = it.commentsCount + 1L) else it }
        _savedPosts.value = _savedPosts.value.map { if (it.id == postId) it.copy(commentsCount = it.commentsCount + 1L) else it }
        return try {
            val res = api().addPostComment(
                postId,
                CreateCommentRequest(
                    text = cleanText,
                    replyToCommentId = replyToCommentId.trim().take(64),
                    replyToAuthorName = replyToAuthorName.trim().take(60),
                    clientCommentId = clientCommentId
                )
            )
            res.comment?.let { created ->
                val synced = created.copy(parentType = "post", parentId = postId, localSyncState = LocalSyncState.SYNCED)
                updatePostComments(postId) { list ->
                    list.map { if (it.id == clientCommentId || it.clientCommentId == clientCommentId) synced else it }
                }
            }
            detailRefreshSignal.tryEmit(Unit)
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            updatePostComments(postId) { list -> list.filterNot { it.id == clientCommentId } }
            _posts.value = _posts.value.map {
                if (it.id == postId) it.copy(commentsCount = (it.commentsCount - 1L).coerceAtLeast(0L)) else it
            }
            _savedPosts.value = _savedPosts.value.map {
                if (it.id == postId) it.copy(commentsCount = (it.commentsCount - 1L).coerceAtLeast(0L)) else it
            }
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun toggleLikeComment(commentId: String, currentlyLiked: Boolean): Result<Unit> {
        val prevLiked = _likedCommentIds.value
        val nextLiked = !currentlyLiked
        _likedCommentIds.value = if (nextLiked) prevLiked + commentId else prevLiked - commentId
        if (StarterContentCatalog.isStarterCommentId(commentId)) {
            return Result.success(Unit)
        }
        return try {
            val res = if (currentlyLiked) api().unlikeComment(commentId) else api().likeComment(commentId)
            _likedCommentIds.value = if (res.liked) _likedCommentIds.value + commentId else _likedCommentIds.value - commentId
            detailRefreshSignal.tryEmit(Unit)
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _likedCommentIds.value = prevLiked
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun editComment(commentId: String, newText: String): Result<Unit> {
        val cleanText = newText.trim().take(1000)
        if (cleanText.isEmpty()) return Result.failure(IllegalArgumentException("Comment cannot be empty"))
        val target = findCommentById(commentId)
        val prevPostMap = _postCommentsByPostId.value
        val prevVideoMap = _videoCommentsByVideoId.value
        val now = System.currentTimeMillis()
        if (target?.parentType == "post") {
            updatePostComments(target.parentId) { list ->
                list.map { if (it.id == commentId) it.copy(text = cleanText, isEdited = true, editedAt = now) else it }
            }
        } else if (target != null) {
            updateVideoComments(target.parentId) { list ->
                list.map { if (it.id == commentId) it.copy(text = cleanText, isEdited = true, editedAt = now) else it }
            }
        }
        if (StarterContentCatalog.isStarterCommentId(commentId)) {
            val updated = findCommentById(commentId)
            if (updated != null) syncStarterCommentList(commentId, updated)
            return Result.success(Unit)
        }
        return try {
            val updated = api().editComment(commentId, EditCommentRequest(cleanText)).comment
            if (updated != null) {
                if (updated.parentType == "post") {
                    updatePostComments(updated.parentId) { list -> list.map { if (it.id == commentId) updated else it } }
                } else {
                    updateVideoComments(updated.parentId) { list -> list.map { if (it.id == commentId) updated else it } }
                }
            }
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _postCommentsByPostId.value = prevPostMap
            _videoCommentsByVideoId.value = prevVideoMap
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun reactToComment(commentId: String, emoji: String): Result<Unit> {
        val target = findCommentById(commentId)
        val prevPostMap = _postCommentsByPostId.value
        val prevVideoMap = _videoCommentsByVideoId.value
        fun applyOptimistic(list: List<Comment>): List<Comment> = list.map { c ->
            if (c.id != commentId) c else {
                val existing = c.reactions.firstOrNull { it.userId == userId }
                val updated = if (existing?.emoji == emoji) {
                    c.reactions.filterNot { it.userId == userId }
                } else {
                    c.reactions.filterNot { it.userId == userId } + ReactionItem(userId, emoji, System.currentTimeMillis())
                }
                c.copy(reactions = updated)
            }
        }
        if (target?.parentType == "post") {
            updatePostComments(target.parentId, ::applyOptimistic)
        } else if (target != null) {
            updateVideoComments(target.parentId, ::applyOptimistic)
        }
        if (StarterContentCatalog.isStarterCommentId(commentId)) {
            val updated = findCommentById(commentId)
            if (updated != null) syncStarterCommentList(commentId, updated)
            return Result.success(Unit)
        }

        return try {
            val res = api().reactToComment(commentId, ReactEmojiRequest(emoji))
            val updated = res.comment
            if (updated != null) {
                if (updated.parentType == "post") {
                    updatePostComments(updated.parentId) { list -> list.map { if (it.id == commentId) updated else it } }
                } else {
                    updateVideoComments(updated.parentId) { list -> list.map { if (it.id == commentId) updated else it } }
                }
            }
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _postCommentsByPostId.value = prevPostMap
            _videoCommentsByVideoId.value = prevVideoMap
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun deleteComment(commentId: String): Result<Unit> {
        val targetComment = findCommentById(commentId)
        val prevPostMap = _postCommentsByPostId.value
        val prevVideoMap = _videoCommentsByVideoId.value
        val prevPosts = _posts.value
        val prevSavedPosts = _savedPosts.value
        val prevVideos = _videos.value
        val prevSavedReels = _savedReels.value
        val prevLikedIds = _likedCommentIds.value

        _likedCommentIds.value = prevLikedIds - commentId
        if (targetComment != null) {
            if (targetComment.parentType == "post") {
                updatePostComments(targetComment.parentId) { list -> list.filterNot { it.id == commentId } }
                _posts.value = prevPosts.map {
                    if (it.id == targetComment.parentId) it.copy(commentsCount = (it.commentsCount - 1L).coerceAtLeast(0L))
                    else it
                }
                _savedPosts.value = prevSavedPosts.map {
                    if (it.id == targetComment.parentId) it.copy(commentsCount = (it.commentsCount - 1L).coerceAtLeast(0L))
                    else it
                }
            } else {
                updateVideoComments(targetComment.parentId) { list -> list.filterNot { it.id == commentId } }
                _videos.value = prevVideos.map {
                    if (it.id == targetComment.parentId) it.copy(commentsCount = (it.commentsCount - 1L).coerceAtLeast(0L))
                    else it
                }
                _savedReels.value = prevSavedReels.map {
                    if (it.id == targetComment.parentId) it.copy(commentsCount = (it.commentsCount - 1L).coerceAtLeast(0L))
                    else it
                }
            }
        }
        if (StarterContentCatalog.isStarterCommentId(commentId)) {
            syncStarterCommentList(commentId, null)
            return Result.success(Unit)
        }

        return try {
            val res = api().softDeleteComment(commentId)
            if (targetComment != null) {
                if (targetComment.parentType == "post") {
                    _posts.value = _posts.value.map {
                        if (it.id == targetComment.parentId) it.copy(commentsCount = res.commentsCount) else it
                    }
                    _savedPosts.value = _savedPosts.value.map {
                        if (it.id == targetComment.parentId) it.copy(commentsCount = res.commentsCount) else it
                    }
                } else {
                    _videos.value = _videos.value.map {
                        if (it.id == targetComment.parentId) it.copy(commentsCount = res.commentsCount) else it
                    }
                    _savedReels.value = _savedReels.value.map {
                        if (it.id == targetComment.parentId) it.copy(commentsCount = res.commentsCount) else it
                    }
                }
            }
            detailRefreshSignal.tryEmit(Unit)
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _postCommentsByPostId.value = prevPostMap
            _videoCommentsByVideoId.value = prevVideoMap
            _posts.value = prevPosts
            _savedPosts.value = prevSavedPosts
            _videos.value = prevVideos
            _savedReels.value = prevSavedReels
            _likedCommentIds.value = prevLikedIds
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun sharePost(postId: String): Result<Unit> = runApiMutation {
        if (!StarterContentCatalog.isStarterId(postId)) {
            api().sharePost(postId)
        }
        _posts.value = _posts.value.map { post ->
            if (post.id == postId) post.copy(sharesCount = post.sharesCount + 1L) else post
        }
        _savedPosts.value = _savedPosts.value.map { post ->
            if (post.id == postId) post.copy(sharesCount = post.sharesCount + 1L) else post
        }
    }

    suspend fun toggleFollowUser(
        targetUserId: String,
        targetName: String,
        currentlyFollowing: Boolean
    ): Result<Unit> {
        if (userId == targetUserId) return Result.success(Unit)
        val prevFollowing = _followingIds.value
        val nextFollowing = !currentlyFollowing
        _followingIds.value = if (nextFollowing) prevFollowing + targetUserId else prevFollowing - targetUserId
        return try {
            if (currentlyFollowing) {
                api().unfollowUser(targetUserId)
            } else {
                api().followUser(targetUserId, FollowUserRequest(targetName.take(50)))
            }
            _isServerReachable.value = true
            runCatching {
                _privateUser.value = api().getMe().user
                _publicUsers.value = api().getPublicUsers().users.filter { it.accountStatus != "deactivated" }
                _notifications.value = api().getNotifications().notifications
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _followingIds.value = prevFollowing
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    // --- Videos ---

    suspend fun createVideoReel(
        title: String,
        caption: String,
        category: String,
        durationLabel: String,
        accentTheme: String,
        videoUrl: String? = null,
        musicId: String = "",
        musicName: String = "",
        filterType: String = "normal",
        reelMode: String = "normal",
        sourceVideoId: String = "",
        sourceVideoUrl: String = "",
        sourceAuthorName: String = ""
    ): Result<Unit> {
        val cleanCaption = caption.trim().take(5000)
        val cleanTitle = title.trim().ifBlank { cleanCaption.take(60).ifBlank { "Reel • ${durationLabel.ifBlank { "New" }}" } }.take(120)
        if (cleanTitle.isEmpty()) return Result.failure(IllegalArgumentException("Reel caption or title required"))
        val cleanVideoUrl = videoUrl?.trim().orEmpty()
        val ctx = appContext
        val cache = localCache

        if (ctx != null && cache != null) {
            val clientReelId = UUID.randomUUID().toString()
            var localMediaPath = ""
            var localThumbPath = ""
            var remoteVideoUrl = ""
            if (cleanVideoUrl.isNotEmpty()) {
                if (isLocalUriString(cleanVideoUrl)) {
                    val prepared = OutboxMediaStore.prepareVideoForOutbox(ctx, parseLocalUri(cleanVideoUrl), clientReelId)
                        ?: return Result.failure(IllegalStateException("Unable to read selected video."))
                    localMediaPath = prepared.localMediaPath
                    localThumbPath = prepared.localThumbPath
                } else {
                    remoteVideoUrl = cleanVideoUrl
                }
            }
            val now = System.currentTimeMillis()
            val me = _privateUser.value
            val optimisticUrl = if (localMediaPath.isNotBlank()) Uri.fromFile(java.io.File(localMediaPath)).toString() else remoteVideoUrl.ifBlank { null }
            val optimisticThumb = if (localThumbPath.isNotBlank()) Uri.fromFile(java.io.File(localThumbPath)).toString() else ""
            val normalizedReelPrivacy = when (me?.privacyReels) {
                "Friends", "Friends Only" -> "Friends Only"
                "Friends of Friends" -> "Friends of Friends"
                "Only Me" -> "Only Me"
                else -> "Public"
            }
            val optimistic = VideoReel(
                id = clientReelId,
                authorId = userId,
                authorName = me?.displayName?.ifBlank { me.username }.orEmpty().ifBlank { "Me" },
                authorPhotoUrl = me?.photoUrl.orEmpty(),
                authorCity = me?.city.orEmpty(),
                authorCountryCode = me?.countryCode.orEmpty().ifBlank { "US" },
                authorCountryFlag = me?.countryFlag.orEmpty().ifBlank { "🇺🇸" },
                title = cleanTitle,
                caption = cleanCaption,
                category = category.trim().ifBlank { "Trending" }.take(40),
                durationLabel = durationLabel.trim().ifBlank { "0:15" }.take(15),
                videoUrl = optimisticUrl,
                thumbnailUrl = optimisticThumb,
                clientReelId = clientReelId,
                musicId = musicId.trim().take(64),
                musicName = musicName.trim().take(120),
                filterType = filterType.trim().ifBlank { "normal" }.take(24),
                reelMode = reelMode.trim().ifBlank { "normal" }.take(20),
                sourceVideoId = sourceVideoId.trim().take(64),
                sourceVideoUrl = sourceVideoUrl.trim().take(1000),
                sourceAuthorName = sourceAuthorName.trim().take(80),
                accentTheme = accentTheme.ifBlank { "purple_blue" }.take(30),
                privacy = normalizedReelPrivacy,
                localSyncState = LocalSyncState.POSTING,
                uploadProgress = if (localMediaPath.isNotBlank()) 0.08f else 0.5f,
                createdAt = now
            )
            _videos.value = listOf(optimistic) + _videos.value.filterNot { it.id == clientReelId }
            cache.upsertLocalReel(optimistic, LocalSyncState.POSTING, optimistic.uploadProgress, localMediaPath, localThumbPath)
            val payload = ReelOutboxPayload(
                clientReelId = clientReelId,
                title = cleanTitle,
                caption = cleanCaption,
                category = optimistic.category,
                durationLabel = optimistic.durationLabel,
                accentTheme = optimistic.accentTheme,
                musicId = optimistic.musicId,
                musicName = optimistic.musicName,
                filterType = optimistic.filterType,
                reelMode = optimistic.reelMode,
                sourceVideoId = optimistic.sourceVideoId,
                sourceVideoUrl = optimistic.sourceVideoUrl,
                sourceAuthorName = optimistic.sourceAuthorName,
                remoteVideoUrl = remoteVideoUrl
            )
            cache.outboxDao.upsert(
                OutboxActionEntity(
                    clientId = clientReelId,
                    actionType = OutboxActionType.CREATE_REEL,
                    payloadJson = reelPayloadAdapter.toJson(payload),
                    localMediaPath = localMediaPath,
                    localThumbPath = localThumbPath,
                    mediaType = "video",
                    status = OutboxStatus.QUEUED,
                    progress = optimistic.uploadProgress,
                    createdAt = now
                )
            )
            OutboxSyncWorker.enqueue(ctx)
            return Result.success(Unit)
        }

        return runApiMutation {
            api().createVideo(
                CreateVideoRequest(
                    title = cleanTitle,
                    caption = cleanCaption,
                    category = category.trim().ifBlank { "Trending" }.take(40),
                    durationLabel = durationLabel.trim().ifBlank { "0:15" }.take(15),
                    accentTheme = accentTheme.ifBlank { "purple_blue" }.take(30),
                    videoUrl = cleanVideoUrl.takeIf { it.isNotEmpty() },
                    musicId = musicId.trim().take(64),
                    musicName = musicName.trim().take(120),
                    filterType = filterType.trim().ifBlank { "normal" }.take(24),
                    reelMode = reelMode.trim().ifBlank { "normal" }.take(20),
                    sourceVideoId = sourceVideoId.trim().take(64),
                    sourceVideoUrl = sourceVideoUrl.trim().take(1000),
                    sourceAuthorName = sourceAuthorName.trim().take(80)
                )
            )
            if (videosLoadedOnce) {
                runCatching {
                    val res = withTimeout(FEED_REQUEST_TIMEOUT_MS) {
                        api().getVideos(page = 1, limit = FEED_PAGE_SIZE, markSeen = true)
                    }
                    _videos.value = res.videos
                    currentVideoPage = 1
                    _hasMoreVideos.value = res.hasMore
                }
            }
            runCatching {
                _privateUser.value = api().getMe().user
                _walletTransactions.value = api().getWalletTransactions().transactions
            }
        }
    }

    suspend fun toggleLikeVideo(videoId: String, currentlyLiked: Boolean): Result<Unit> {
        val prevLiked = _likedVideoIds.value
        val prevVideos = _videos.value
        val prevSaved = _savedReels.value
        val nextLiked = !currentlyLiked
        val delta = if (nextLiked) 1L else -1L
        _likedVideoIds.value = if (nextLiked) prevLiked + videoId else prevLiked - videoId
        _videos.value = prevVideos.map { item ->
            if (item.id == videoId) item.copy(likesCount = (item.likesCount + delta).coerceAtLeast(0L)) else item
        }
        _savedReels.value = prevSaved.map { item ->
            if (item.id == videoId) item.copy(likesCount = (item.likesCount + delta).coerceAtLeast(0L)) else item
        }
        if (StarterContentCatalog.isStarterId(videoId)) {
            return Result.success(Unit)
        }
        return try {
            if (currentlyLiked) api().unlikeVideo(videoId) else api().likeVideo(videoId)
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _likedVideoIds.value = prevLiked
            _videos.value = prevVideos
            _savedReels.value = prevSaved
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun addVideoComment(
        videoId: String,
        text: String,
        replyToCommentId: String = "",
        replyToAuthorName: String = ""
    ): Result<Unit> {
        val cleanText = text.trim().take(1000)
        if (cleanText.isEmpty()) return Result.failure(IllegalArgumentException("Comment cannot be empty"))
        if (StarterContentCatalog.isStarterId(videoId)) {
            val starterCommentId = "${StarterContentCatalog.COMMENT_PREFIX}${UUID.randomUUID()}"
            val me = _privateUser.value
            val localComment = Comment(
                id = starterCommentId,
                parentType = "video",
                parentId = videoId,
                authorId = userId,
                authorName = me?.displayName?.ifBlank { me.username }.orEmpty().ifBlank { "Me" },
                text = cleanText,
                replyToCommentId = replyToCommentId.trim().take(64),
                replyToAuthorName = replyToAuthorName.trim().take(60),
                clientCommentId = starterCommentId,
                localSyncState = LocalSyncState.SYNCED,
                createdAt = System.currentTimeMillis()
            )
            val updatedList = starterVideoComments[videoId].orEmpty() + localComment
            starterVideoComments[videoId] = updatedList
            updateVideoComments(videoId) { updatedList }
            _videos.value = _videos.value.map { item ->
                if (item.id == videoId) item.copy(commentsCount = item.commentsCount + 1L) else item
            }
            _savedReels.value = _savedReels.value.map { item ->
                if (item.id == videoId) item.copy(commentsCount = item.commentsCount + 1L) else item
            }
            return Result.success(Unit)
        }
        val clientCommentId = UUID.randomUUID().toString()
        val me = _privateUser.value
        val optimistic = Comment(
            id = clientCommentId,
            parentType = "video",
            parentId = videoId,
            authorId = userId,
            authorName = me?.displayName?.ifBlank { me.username }.orEmpty().ifBlank { "Me" },
            text = cleanText,
            replyToCommentId = replyToCommentId.trim().take(64),
            replyToAuthorName = replyToAuthorName.trim().take(60),
            clientCommentId = clientCommentId,
            localSyncState = LocalSyncState.SENDING,
            createdAt = System.currentTimeMillis()
        )
        updateVideoComments(videoId) { it + optimistic }
        _videos.value = _videos.value.map { item ->
            if (item.id == videoId) item.copy(commentsCount = item.commentsCount + 1L) else item
        }
        _savedReels.value = _savedReels.value.map { item ->
            if (item.id == videoId) item.copy(commentsCount = item.commentsCount + 1L) else item
        }
        return try {
            val res = api().addVideoComment(
                videoId,
                CreateCommentRequest(
                    text = cleanText,
                    replyToCommentId = replyToCommentId.trim().take(64),
                    replyToAuthorName = replyToAuthorName.trim().take(60),
                    clientCommentId = clientCommentId
                )
            )
            res.comment?.let { created ->
                val synced = created.copy(parentType = "video", parentId = videoId, localSyncState = LocalSyncState.SYNCED)
                updateVideoComments(videoId) { list ->
                    list.map { if (it.id == clientCommentId || it.clientCommentId == clientCommentId) synced else it }
                }
            }
            runCatching { api().getVideoComments(videoId).comments }
                .onSuccess { fetched ->
                    val scoped = fetched.filter { (it.parentType == "video" || it.parentType == "reel") && it.parentId == videoId }
                    updateVideoComments(videoId) { scoped }
                }
            detailRefreshSignal.tryEmit(Unit)
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            updateVideoComments(videoId) { list -> list.filterNot { it.id == clientCommentId } }
            _videos.value = _videos.value.map { item ->
                if (item.id == videoId) item.copy(commentsCount = (item.commentsCount - 1L).coerceAtLeast(0L)) else item
            }
            _savedReels.value = _savedReels.value.map { item ->
                if (item.id == videoId) item.copy(commentsCount = (item.commentsCount - 1L).coerceAtLeast(0L)) else item
            }
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun shareVideo(videoId: String): Result<Unit> = runApiMutation {
        if (!StarterContentCatalog.isStarterId(videoId)) {
            api().shareVideo(videoId)
        }
        _videos.value = _videos.value.map { item ->
            if (item.id == videoId) item.copy(sharesCount = item.sharesCount + 1L) else item
        }
        _savedReels.value = _savedReels.value.map { item ->
            if (item.id == videoId) item.copy(sharesCount = item.sharesCount + 1L) else item
        }
    }

    suspend fun toggleSaveReel(reelId: String, currentlySaved: Boolean): Result<Unit> {
        val prevSavedIds = _savedReelIds.value
        val prevSavedReels = _savedReels.value
        val nextSaved = !currentlySaved
        _savedReelIds.value = if (nextSaved) prevSavedIds + reelId else prevSavedIds - reelId
        if (!nextSaved) {
            _savedReels.value = prevSavedReels.filterNot { it.id == reelId }
        }
        if (StarterContentCatalog.isStarterId(reelId)) {
            if (nextSaved) {
                val target = _videos.value.firstOrNull { it.id == reelId }
                if (target != null && prevSavedReels.none { it.id == reelId }) {
                    _savedReels.value = listOf(target) + prevSavedReels
                }
            }
            return Result.success(Unit)
        }
        return try {
            val res = api().toggleSaveReel(reelId, ToggleSaveRequest(saved = nextSaved))
            _savedReelIds.value = if (res.saved) _savedReelIds.value + reelId else _savedReelIds.value - reelId
            runCatching { _savedReels.value = api().getSavedReels().videos }
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _savedReelIds.value = prevSavedIds
            _savedReels.value = prevSavedReels
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun editReelCaption(reelId: String, newCaption: String, newTitle: String = ""): Result<Unit> {
        val cleanCaption = newCaption.trim().take(5000)
        val cleanTitle = newTitle.trim().take(120)
        if (cleanCaption.isEmpty() && cleanTitle.isEmpty()) {
            return Result.failure(IllegalArgumentException("Reel caption cannot be empty"))
        }
        val prevVideos = _videos.value
        val prevSavedReels = _savedReels.value
        val now = System.currentTimeMillis()
        fun applyEdit(item: VideoReel): VideoReel {
            val resolvedTitle = if (cleanTitle.isNotEmpty()) cleanTitle else item.title
            return item.copy(caption = cleanCaption, title = resolvedTitle, isEdited = true, editedAt = now)
        }
        _videos.value = prevVideos.map { if (it.id == reelId) applyEdit(it) else it }
        _savedReels.value = prevSavedReels.map { if (it.id == reelId) applyEdit(it) else it }
        return try {
            val updated = api().editReel(reelId, EditReelRequest(caption = cleanCaption, title = cleanTitle)).video
            if (updated != null) {
                _videos.value = _videos.value.map { if (it.id == reelId) updated else it }
                _savedReels.value = _savedReels.value.map { if (it.id == reelId) updated else it }
            }
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _videos.value = prevVideos
            _savedReels.value = prevSavedReels
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun deleteReel(reelId: String): Result<Unit> {
        val prevVideos = _videos.value
        val prevSavedReels = _savedReels.value
        val prevSavedIds = _savedReelIds.value
        val prevLikedIds = _likedVideoIds.value
        _videos.value = prevVideos.filterNot { it.id == reelId }
        _savedReels.value = prevSavedReels.filterNot { it.id == reelId }
        _savedReelIds.value = prevSavedIds - reelId
        _likedVideoIds.value = prevLikedIds - reelId
        return try {
            api().deleteReel(reelId)
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _videos.value = prevVideos
            _savedReels.value = prevSavedReels
            _savedReelIds.value = prevSavedIds
            _likedVideoIds.value = prevLikedIds
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun hideReel(reelId: String): Result<Unit> {
        val prevVideos = _videos.value
        val prevSavedReels = _savedReels.value
        _videos.value = prevVideos.filterNot { it.id == reelId }
        _savedReels.value = prevSavedReels.filterNot { it.id == reelId }
        if (StarterContentCatalog.isStarterId(reelId)) {
            hiddenStarterIds.add(reelId)
            return Result.success(Unit)
        }
        return try {
            api().hideReel(reelId)
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _videos.value = prevVideos
            _savedReels.value = prevSavedReels
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    // --- Gaming Arena ---

    suspend fun createGameChallenge(
        gameName: String,
        mode: String,
        note: String,
        stakeCoins: Long,
        opponentId: String? = null
    ): Result<Unit> = runApiMutation {
        val safeGame = if (gameName in SupportedGames.all) gameName else "Free Fire"
        val safeMode = if (mode in listOf("Challenge", "Find Team")) mode else "Challenge"
        val safeStake = stakeCoins.coerceIn(0L, 50000L)
        api().createChallenge(
            CreateChallengeRequest(
                gameName = safeGame,
                mode = safeMode,
                note = note.trim().take(200),
                stakeCoins = safeStake,
                opponentId = opponentId?.takeIf { it.isNotBlank() }
            )
        )
        _challenges.value = api().getChallenges().challenges
    }

    suspend fun sendTeamInvite(targetUserId: String, gameName: String): Result<Unit> = runApiMutation {
        val safeGame = if (gameName in SupportedGames.all) gameName else "Free Fire"
        api().sendTeamInvite(TeamInviteRequest(targetUserId = targetUserId, gameName = safeGame))
    }

    suspend fun acceptGameChallenge(challengeId: String): Result<Unit> = runApiMutation {
        api().acceptChallenge(challengeId)
        _challenges.value = api().getChallenges().challenges
    }

    suspend fun completeGameChallenge(challengeId: String): Result<Unit> = runApiMutation {
        api().completeChallenge(challengeId)
        _challenges.value = api().getChallenges().challenges
        runCatching {
            _privateUser.value = api().getMe().user
            _walletTransactions.value = api().getWalletTransactions().transactions
        }
    }

    // --- Chat ---

    suspend fun startOrGetChat(peerId: String, peerName: String): Result<String> {
        return try {
            require(peerId.isNotBlank() && peerId != userId) { "Select another registered user" }
            val res = api().startChat(StartChatRequest(peerId, peerName.take(50)))
            _chats.value = api().getChats().chats
            Result.success(res.chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun createGroupChat(groupName: String, participantIds: List<String>): Result<String> {
        return try {
            val cleanName = groupName.trim().take(60)
            val members = participantIds.filter { it.isNotBlank() && it != userId }.distinct().take(25)
            require(cleanName.isNotEmpty()) { "Group name is required" }
            require(members.isNotEmpty()) { "Select at least one member" }
            val res = api().createGroupChat(CreateGroupChatRequest(cleanName, members))
            _chats.value = api().getChats().chats
            Result.success(res.chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun sendChatMessage(
        chatId: String,
        text: String,
        messageType: String = "text",
        mediaUrl: String = "",
        fileName: String = "",
        mimeType: String = "",
        audioDurationSec: Int = 0,
        waveform: List<Int> = emptyList(),
        replyToMessageId: String = "",
        replyToSenderName: String = "",
        replyToText: String = ""
    ): Result<Unit> {
        val safeType = if (messageType in listOf("text", "audio", "image", "video", "document")) messageType else "text"
        val cleanFileName = fileName.trim().take(160)
        val cleanMime = mimeType.trim().take(120)
        val cleanMediaUrl = mediaUrl.trim()
        val cleanText = text.trim().take(1000).ifBlank {
            when (safeType) {
                "audio" -> "🎤 Voice message"
                "image" -> "📷 Photo"
                "video" -> "🎬 Video"
                "document" -> cleanFileName.ifBlank { "📄 Document" }
                else -> ""
            }
        }
        if (cleanText.isEmpty() && cleanMediaUrl.isEmpty()) {
            return Result.failure(IllegalArgumentException("Message cannot be empty"))
        }

        val ctx = appContext
        val cache = localCache
        if (ctx != null && cache != null) {
            val clientMessageId = UUID.randomUUID().toString()
            var localMediaPath = ""
            var localThumbPath = ""
            var remoteMediaUrl = ""
            if (safeType != "text" && cleanMediaUrl.isNotEmpty()) {
                if (isLocalUriString(cleanMediaUrl)) {
                    val prepared = when (safeType) {
                        "video" -> OutboxMediaStore.prepareVideoForOutbox(ctx, parseLocalUri(cleanMediaUrl), clientMessageId)
                        "image" -> OutboxMediaStore.prepareImageForOutbox(ctx, parseLocalUri(cleanMediaUrl), clientMessageId)
                        else -> {
                            val dir = java.io.File(ctx.filesDir, "outbox").apply { mkdirs() }
                            val lowerName = cleanFileName.lowercase(java.util.Locale.ROOT)
                            val lowerMime = cleanMime.lowercase(java.util.Locale.ROOT)
                            val ext = when {
                                safeType == "audio" && (lowerMime.contains("mpeg") || lowerMime.contains("mp3") || lowerName.endsWith(".mp3")) -> "mp3"
                                safeType == "audio" && (lowerMime.contains("aac") || lowerName.endsWith(".aac")) -> "aac"
                                safeType == "audio" && (lowerMime.contains("ogg") || lowerName.endsWith(".ogg")) -> "ogg"
                                safeType == "audio" && (lowerMime.contains("wav") || lowerName.endsWith(".wav")) -> "wav"
                                safeType == "audio" && (lowerMime.contains("3gpp") || lowerName.endsWith(".3gp")) -> "3gp"
                                safeType == "audio" && (lowerMime.contains("webm") || lowerName.endsWith(".webm")) -> "webm"
                                safeType == "audio" -> "m4a"
                                lowerMime == "application/pdf" || lowerName.endsWith(".pdf") -> "pdf"
                                lowerMime == "text/plain" || lowerName.endsWith(".txt") -> "txt"
                                else -> "bin"
                            }
                            val outFile = java.io.File(dir, "msg_${clientMessageId}.$ext")
                            runCatching {
                                val srcUri = parseLocalUri(cleanMediaUrl)
                                if (srcUri.scheme == "file" && !srcUri.path.isNullOrBlank()) {
                                    java.io.File(srcUri.path!!).copyTo(outFile, overwrite = true)
                                } else {
                                    ctx.contentResolver.openInputStream(srcUri)?.use { input ->
                                        java.io.FileOutputStream(outFile).use { output -> input.copyTo(output) }
                                    } ?: return@runCatching null
                                }
                                PreparedOutboxMedia(outFile.absolutePath, "", cleanMime)
                            }.getOrNull()
                        }
                    } ?: return Result.failure(IllegalStateException("Unable to read selected attachment."))
                    localMediaPath = prepared.localMediaPath
                    localThumbPath = prepared.localThumbPath
                } else {
                    remoteMediaUrl = cleanMediaUrl
                }
            }
            val now = System.currentTimeMillis()
            val me = _privateUser.value
            val optimisticMedia = if (localMediaPath.isNotBlank()) Uri.fromFile(java.io.File(localMediaPath)).toString() else remoteMediaUrl
            val isOfflineAudio = safeType == "audio" && !isNetworkConnected(ctx)
            val initialSyncState = if (isOfflineAudio) LocalSyncState.FAILED else LocalSyncState.SENDING
            val initialProgress = if (isOfflineAudio) 0f else if (localMediaPath.isNotBlank()) 0.08f else 0.5f
            val initialError = if (isOfflineAudio) "No internet connection. Tap retry when online." else ""
            val optimistic = ChatMessage(
                id = clientMessageId,
                chatId = chatId,
                senderId = userId,
                senderName = me?.displayName?.ifBlank { me.username }.orEmpty().ifBlank { "Me" },
                text = cleanText,
                messageType = safeType,
                mediaUrl = optimisticMedia,
                fileName = cleanFileName,
                mimeType = cleanMime,
                audioDurationSec = audioDurationSec.coerceIn(0, 600),
                waveform = waveform.take(48),
                replyToMessageId = replyToMessageId.trim().take(64),
                replyToSenderName = replyToSenderName.trim().take(60),
                replyToText = replyToText.trim().take(240),
                clientMessageId = clientMessageId,
                localSyncState = initialSyncState,
                uploadProgress = initialProgress,
                localError = initialError,
                createdAt = now
            )
            if (_activeChatMessagesChatId.value == chatId) {
                _activeChatMessages.value = _activeChatMessages.value + optimistic
            }
            _chats.value = _chats.value.map { t ->
                if (t.id == chatId) t.copy(lastMessage = cleanText, lastSenderId = userId, lastMessageAt = now) else t
            }.sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: 0L }
            cache.upsertLocalMessage(optimistic, initialSyncState, optimistic.uploadProgress, localMediaPath, initialError)
            val payload = MessageOutboxPayload(
                clientMessageId = clientMessageId,
                chatId = chatId,
                text = cleanText,
                messageType = safeType,
                fileName = cleanFileName,
                mimeType = cleanMime,
                audioDurationSec = audioDurationSec.coerceIn(0, 600),
                waveform = waveform.take(48),
                replyToMessageId = replyToMessageId.trim().take(64),
                replyToSenderName = replyToSenderName.trim().take(60),
                replyToText = replyToText.trim().take(240),
                remoteMediaUrl = remoteMediaUrl
            )
            cache.outboxDao.upsert(
                OutboxActionEntity(
                    clientId = clientMessageId,
                    actionType = OutboxActionType.SEND_MESSAGE,
                    payloadJson = messagePayloadAdapter.toJson(payload),
                    localMediaPath = localMediaPath,
                    localThumbPath = localThumbPath,
                    mediaType = safeType,
                    status = if (isOfflineAudio) OutboxStatus.FAILED else OutboxStatus.QUEUED,
                    progress = optimistic.uploadProgress,
                    lastError = initialError,
                    createdAt = now
                )
            )
            if (!isOfflineAudio) {
                OutboxSyncWorker.enqueue(ctx)
            }
            return Result.success(Unit)
        }

        return runApiMutation {
            val sent = api().sendChatMessage(
                chatId = chatId,
                body = SendMessageRequest(
                    text = cleanText,
                    messageType = safeType,
                    mediaUrl = cleanMediaUrl,
                    fileName = cleanFileName,
                    mimeType = cleanMime,
                    audioDurationSec = audioDurationSec.coerceIn(0, 600),
                    waveform = waveform.take(48),
                    replyToMessageId = replyToMessageId.trim().take(64),
                    replyToSenderName = replyToSenderName.trim().take(60),
                    replyToText = replyToText.trim().take(240)
                )
            ).message
            if (sent != null && _activeChatMessagesChatId.value == chatId) {
                _activeChatMessages.value = _activeChatMessages.value.filterNot { it.id == sent.id } + sent
            }
            detailRefreshSignal.tryEmit(Unit)
            runCatching {
                val chatsRes = api().getChats()
                applyChatsSnapshot(chatsRes.chats, chatsRes.totalUnreadCount)
            }
        }
    }

    suspend fun markConversationRead(chatId: String): Result<Unit> {
        if (chatId.isBlank()) return Result.success(Unit)
        // Optimistically clear badge immediately without waiting for server
        val prevThread = _chats.value.firstOrNull { it.id == chatId }
        if (prevThread != null && prevThread.unreadCount > 0) {
            val decrement = if (prevThread.isArchived) 0 else prevThread.unreadCount
            _chats.value = _chats.value.map { t ->
                if (t.id == chatId) t.copy(unreadCount = 0) else t
            }
            if (decrement > 0) {
                _totalUnreadChatCount.value = (_totalUnreadChatCount.value - decrement).coerceAtLeast(0)
            }
        }
        return runCatching {
            val res = api().markConversationRead(chatId)
            pendingReadChatIds.remove(chatId)
            _chats.value = _chats.value.map { t ->
                if (t.id == chatId) t.copy(unreadCount = 0) else t
            }
            _totalUnreadChatCount.value = res.totalUnreadCount.coerceAtLeast(0)
        }.onFailure {
            pendingReadChatIds.add(chatId)
        }
    }

    fun clearActiveChatSelection() {
        _activeChatMessagesChatId.value = null
        _activeChatMessages.value = emptyList()
    }

    suspend fun setChatMuted(chatId: String, muted: Boolean): Result<Unit> = runApiMutation {
        _chats.value = _chats.value.map { if (it.id == chatId) it.copy(isMuted = muted) else it }
        runCatching { api().setChatMuted(chatId, MuteChatRequest(muted)) }
            .onFailure {
                _chats.value = _chats.value.map { if (it.id == chatId) it.copy(isMuted = !muted) else it }
                throw it
            }
    }

    suspend fun setChatArchived(chatId: String, archived: Boolean): Result<Unit> = runApiMutation {
        val res = api().setChatArchived(chatId, ArchiveChatRequest(archived))
        _chats.value = _chats.value.map { if (it.id == chatId) it.copy(isArchived = archived) else it }
        _totalUnreadChatCount.value = res.totalUnreadCount.coerceAtLeast(0)
    }

    suspend fun clearChatHistory(chatId: String): Result<Unit> = runApiMutation {
        val res = api().clearChatHistory(chatId)
        if (_activeChatMessagesChatId.value == chatId) {
            _activeChatMessages.value = emptyList()
        }
        _chats.value = _chats.value.map { if (it.id == chatId) it.copy(unreadCount = 0) else it }
        _totalUnreadChatCount.value = res.totalUnreadCount.coerceAtLeast(0)
    }

    // --- Sounds & Audius ---

    private fun mergeWithAudiusFallback(backend: List<SoundTrack>, audius: List<SoundTrack>): List<SoundTrack> {
        if (audius.isEmpty()) return backend
        val byId = LinkedHashMap<String, SoundTrack>()
        for (s in backend) {
            val key = s.soundId.ifBlank { s.id }
            if (key.isNotBlank()) byId[key] = s
        }
        for (t in audius) {
            val key = t.soundId.ifBlank { t.id }
            if (key.isNotBlank() && !byId.containsKey(key)) {
                byId[key] = t
            }
        }
        return byId.values.sortedByDescending { it.trendingScore }
    }

    suspend fun getTrendingSounds(): Result<List<SoundTrack>> = runCatching {
        val backend = runCatching { api().getTrendingSounds().sounds }.getOrDefault(emptyList())
        val hasAudius = backend.any { it.source == "audius" || it.soundId.startsWith("audius_") }
        if (hasAudius) {
            backend
        } else {
            val live = AudiusDirectClient.fetchTrending(20)
            val merged = mergeWithAudiusFallback(backend, live)
            if (merged.isEmpty()) {
                // Re-fetch from backend to propagate real error if offline
                api().getTrendingSounds().sounds
            } else {
                merged
            }
        }
    }

    suspend fun searchSounds(query: String): Result<List<SoundTrack>> = runCatching {
        val clean = query.trim()
        val backend = runCatching { api().searchSounds(clean).sounds }.getOrDefault(emptyList())
        val hasAudius = backend.any { it.source == "audius" || it.soundId.startsWith("audius_") }
        if (hasAudius) {
            backend
        } else {
            val live = AudiusDirectClient.searchTracks(clean, 20)
            mergeWithAudiusFallback(backend, live)
        }
    }

    suspend fun getForYouSounds(): Result<List<SoundTrack>> = runCatching {
        val backend = runCatching { api().getForYouSounds().sounds }.getOrDefault(emptyList())
        val hasAudius = backend.any { it.source == "audius" || it.soundId.startsWith("audius_") }
        if (hasAudius) {
            backend
        } else {
            val live = AudiusDirectClient.fetchTrending(20)
            mergeWithAudiusFallback(backend, live)
        }
    }

    suspend fun getSavedSounds(): Result<List<SoundTrack>> = runCatching {
        api().getSavedSounds().sounds
    }

    suspend fun useSound(sound: SoundTrack): Result<SoundTrack?> = runCatching {
        api().useSound(
            soundId = sound.soundId.ifBlank { sound.id },
            body = SoundActionRequest(
                title = sound.title,
                artist = sound.artist,
                artworkUrl = sound.artworkUrl,
                streamUrl = sound.streamUrl,
                genre = sound.genre,
                source = sound.source
            )
        ).sound
    }

    suspend fun toggleSaveSound(sound: SoundTrack): Result<SoundTrack?> = runCatching {
        api().toggleSaveSound(
            soundId = sound.soundId.ifBlank { sound.id },
            body = SoundActionRequest(
                title = sound.title,
                artist = sound.artist,
                artworkUrl = sound.artworkUrl,
                streamUrl = sound.streamUrl,
                genre = sound.genre,
                source = sound.source
            )
        ).sound
    }

    suspend fun uploadCustomSound(
        title: String,
        artist: String,
        genre: String,
        streamUrl: String,
        artworkUrl: String = "",
        durationSec: Int = 30
    ): Result<SoundTrack?> = runCatching {
        api().uploadCustomSound(
            UploadSoundRequest(
                title = title.trim().take(120),
                artist = artist.trim().take(80),
                genre = genre.trim().ifBlank { "Original" }.take(40),
                streamUrl = streamUrl.trim(),
                artworkUrl = artworkUrl.trim(),
                durationSec = durationSec.coerceIn(3, 180)
            )
        ).sound
    }

    // --- Friend Profile ---

    suspend fun getFriendProfile(targetUserId: String): Result<FriendProfileData> {
        return try {
            val res = api().getUserProfile(targetUserId)
            Result.success(
                FriendProfileData(
                    user = res.user ?: PublicUser(id = targetUserId, userId = targetUserId),
                    friendsCount = res.friendsCount,
                    previewFriends = res.previewFriends,
                    friendshipStatus = res.friendshipStatus,
                    pendingRequestId = res.pendingRequestId,
                    canSeeFriendsOnlyPosts = res.canSeeFriendsOnlyPosts,
                    canSeeFriendsList = res.canSeeFriendsList,
                    canMessage = res.canMessage,
                    canFollow = res.canFollow,
                    hiddenFriendsOnlyCount = res.hiddenFriendsOnlyCount,
                    posts = res.posts,
                    photos = res.photos
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun getUserFriends(targetUserId: String): Result<List<PublicUser>> = runCatching {
        api().getUserFriends(targetUserId).friends
    }

    suspend fun addFriendQuick(targetUserId: String): Result<String> = runCatching {
        api().addFriend(SendFriendRequestBody(targetUserId)).status
    }

    suspend fun unfriendUserQuick(targetUserId: String): Result<String> = runCatching {
        api().unfriendUser(SendFriendRequestBody(targetUserId)).status
    }

    suspend fun editChatMessage(
        chatId: String,
        messageId: String,
        newText: String
    ): Result<Unit> {
        val cleanText = newText.trim().take(1000)
        if (cleanText.isEmpty()) {
            return Result.failure(IllegalArgumentException("Message text cannot be empty"))
        }
        val existing = _activeChatMessages.value.firstOrNull { it.id == messageId }
        if (existing != null) {
            if (existing.senderId != userId) {
                return Result.failure(IllegalStateException("Only the sender can edit this message."))
            }
            if (existing.messageType != "text" || existing.deletedForEveryone) {
                return Result.failure(IllegalStateException("Only non-deleted text messages can be edited."))
            }
            val now = System.currentTimeMillis()
            val createdAt = existing.createdAt ?: 0L
            if (createdAt > 0L && now - createdAt > MESSAGE_EDIT_WINDOW_MS) {
                return Result.failure(IllegalStateException("Messages can only be edited within 15 minutes."))
            }
        }
        val prevMessages = _activeChatMessages.value
        val prevChats = _chats.value
        val now = System.currentTimeMillis()
        _activeChatMessages.value = prevMessages.map { msg ->
            if (msg.id == messageId) msg.copy(text = cleanText, isEdited = true, editedAt = now) else msg
        }
        _chats.value = prevChats.map { thread ->
            if (thread.id == chatId && existing != null && thread.lastMessage == existing.text) {
                thread.copy(lastMessage = cleanText.take(140))
            } else thread
        }
        return try {
            val updated = api().editMessage(messageId, EditMessageRequest(cleanText)).message
            if (updated != null) {
                _activeChatMessages.value = _activeChatMessages.value.map { if (it.id == messageId) updated else it }
            }
            detailRefreshSignal.tryEmit(Unit)
            runCatching { _chats.value = api().getChats().chats }
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _activeChatMessages.value = prevMessages
            _chats.value = prevChats
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun forwardChatMessageToTargets(
        messageId: String,
        targetChatIds: List<String>,
        targetUserIds: List<String>
    ): Result<Int> {
        val cleanChats = targetChatIds.filter { it.isNotBlank() }.distinct()
        val cleanUsers = targetUserIds.filter { it.isNotBlank() && it != userId }.distinct()
        if (cleanChats.isEmpty() && cleanUsers.isEmpty()) {
            return Result.failure(IllegalArgumentException("Select at least one chat or user"))
        }
        return try {
            val res = api().forwardMessage(
                messageId = messageId,
                body = ForwardMessageRequest(targetChatIds = cleanChats, targetUserIds = cleanUsers)
            )
            detailRefreshSignal.tryEmit(Unit)
            runCatching { _chats.value = api().getChats().chats }
            _isServerReachable.value = true
            Result.success(res.forwardedCount.coerceAtLeast(cleanChats.size + cleanUsers.size))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun reactToChatMessage(messageId: String, emoji: String): Result<Unit> {
        val prevMessages = _activeChatMessages.value
        _activeChatMessages.value = prevMessages.map { msg ->
            if (msg.id != messageId) msg else {
                val existing = msg.reactions.firstOrNull { it.userId == userId }
                val updatedReactions = if (existing?.emoji == emoji) {
                    msg.reactions.filterNot { it.userId == userId }
                } else {
                    msg.reactions.filterNot { it.userId == userId } + ReactionItem(userId, emoji, System.currentTimeMillis())
                }
                msg.copy(reactions = updatedReactions)
            }
        }
        return try {
            val updated = api().reactToMessage(messageId, ReactEmojiRequest(emoji)).message
            if (updated != null) {
                _activeChatMessages.value = _activeChatMessages.value.map { if (it.id == messageId) updated else it }
            }
            detailRefreshSignal.tryEmit(Unit)
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _activeChatMessages.value = prevMessages
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun pinChatMessage(
        chatId: String,
        messageId: String,
        pinned: Boolean? = null
    ): Result<Boolean> {
        val prevMessages = _activeChatMessages.value
        val prevChats = _chats.value
        val targetMsg = prevMessages.firstOrNull { it.id == messageId }
        val targetThread = prevChats.firstOrNull { it.id == chatId }
        val nextPinned = pinned ?: !(targetThread?.pinnedMessageId == messageId)
        _chats.value = prevChats.map { thread ->
            if (thread.id != chatId) thread else {
                if (nextPinned) {
                    thread.copy(
                        pinnedMessageId = messageId,
                        pinnedMessageText = targetMsg?.text?.take(140) ?: thread.pinnedMessageText,
                        pinnedMessageSender = targetMsg?.senderName ?: thread.pinnedMessageSender
                    )
                } else {
                    thread.copy(pinnedMessageId = "", pinnedMessageText = "", pinnedMessageSender = "")
                }
            }
        }
        return try {
            val res = api().pinMessage(messageId, PinMessageRequest(pinned = pinned))
            _chats.value = _chats.value.map { thread ->
                if (thread.id != chatId) thread else {
                    if (res.pinned) {
                        thread.copy(
                            pinnedMessageId = res.pinnedMessageId.ifBlank { messageId },
                            pinnedMessageText = res.pinnedMessageText,
                            pinnedMessageSender = res.pinnedMessageSender
                        )
                    } else {
                        thread.copy(pinnedMessageId = "", pinnedMessageText = "", pinnedMessageSender = "")
                    }
                }
            }
            detailRefreshSignal.tryEmit(Unit)
            _isServerReachable.value = true
            Result.success(res.pinned)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _activeChatMessages.value = prevMessages
            _chats.value = prevChats
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun toggleStarChatMessage(
        chatId: String,
        messageId: String,
        currentlyStarred: Boolean
    ): Result<Unit> {
        val prevMessages = _activeChatMessages.value
        val nextStarred = !currentlyStarred
        _activeChatMessages.value = prevMessages.map { msg ->
            if (msg.id != messageId) msg else {
                val updatedStars = if (nextStarred) (msg.starredBy + userId).distinct() else msg.starredBy - userId
                msg.copy(starredBy = updatedStars)
            }
        }
        return try {
            val res = api().toggleStarMessage(messageId, StarMessageRequest(starred = nextStarred))
            _activeChatMessages.value = _activeChatMessages.value.map { msg ->
                if (msg.id != messageId) msg else {
                    val updatedStars = if (res.starred) (msg.starredBy + userId).distinct() else msg.starredBy - userId
                    msg.copy(starredBy = updatedStars)
                }
            }
            detailRefreshSignal.tryEmit(Unit)
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _activeChatMessages.value = prevMessages
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun deleteChatMessage(
        chatId: String,
        messageId: String,
        deleteForEveryone: Boolean
    ): Result<Unit> {
        val prevMessages = _activeChatMessages.value
        val prevChats = _chats.value
        val mode = if (deleteForEveryone) "everyone" else "me"
        val now = System.currentTimeMillis()
        if (deleteForEveryone) {
            _activeChatMessages.value = prevMessages.map { msg ->
                if (msg.id == messageId) {
                    msg.copy(
                        deletedForEveryone = true,
                        deletedAt = now,
                        text = DELETED_MESSAGE_TEXT,
                        mediaUrl = "",
                        fileName = "",
                        mimeType = "",
                        messageType = "text",
                        audioDurationSec = 0,
                        waveform = emptyList()
                    )
                } else msg
            }
            _chats.value = prevChats.map { thread ->
                if (thread.id == chatId && thread.pinnedMessageId == messageId) {
                    thread.copy(pinnedMessageId = "", pinnedMessageText = "", pinnedMessageSender = "")
                } else thread
            }
        } else {
            _activeChatMessages.value = prevMessages.filterNot { it.id == messageId }
        }
        return try {
            api().deleteMessageById(messageId = messageId, mode = mode)
            detailRefreshSignal.tryEmit(Unit)
            runCatching { _chats.value = api().getChats().chats }
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _activeChatMessages.value = prevMessages
            _chats.value = prevChats
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun reportChatMessage(messageId: String, reason: String, details: String = ""): Result<Unit> =
        submitReport("message", messageId, reason, details)

    suspend fun setTypingStatus(chatId: String, typing: Boolean): Result<Unit> = runApiMutation {
        api().setTypingStatus(chatId, TypingStatusRequest(typing))
    }

    // --- Marketplace ---

    suspend fun createMarketplaceListing(
        title: String,
        description: String,
        category: String,
        priceNgn: Long
    ): Result<Unit> = runApiMutation {
        val cleanTitle = title.trim().take(100)
        val cleanDesc = description.trim().take(500)
        require(cleanTitle.isNotEmpty() && cleanDesc.isNotEmpty()) { "Title and description required" }
        api().createListing(
            CreateListingRequest(
                title = cleanTitle,
                description = cleanDesc,
                category = category.trim().ifBlank { "General" }.take(40),
                priceNgn = priceNgn.coerceIn(0L, 100_000_000L)
            )
        )
        _marketplace.value = api().getMarketplace().listings
    }

    suspend fun markListingSold(itemId: String): Result<Unit> = runApiMutation {
        api().markListingSold(itemId)
        _marketplace.value = api().getMarketplace().listings
    }

    // --- Live Rooms ---

    suspend fun createLiveRoom(title: String, topic: String): Result<String> {
        return try {
            val cleanTitle = title.trim().take(100)
            require(cleanTitle.isNotEmpty()) { "Live room title required" }
            val res = api().createLiveRoom(
                CreateLiveRoomRequest(cleanTitle, topic.trim().ifBlank { "Hangout" }.take(50))
            )
            _liveRooms.value = api().getLiveRooms().rooms
            Result.success(res.room?.id.orEmpty())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    suspend fun adjustLiveViewerCount(roomId: String, delta: Long): Result<Unit> = runApiMutation {
        api().adjustLiveViewer(roomId, AdjustViewerRequest(delta.toInt().coerceIn(-1, 1)))
    }

    suspend fun sendLiveMessage(roomId: String, text: String): Result<Unit> = runApiMutation {
        val cleanText = text.trim().take(300)
        require(cleanText.isNotEmpty()) { "Message required" }
        api().sendLiveMessage(roomId, SendMessageRequest(cleanText))
        detailRefreshSignal.tryEmit(Unit)
    }

    suspend fun endLiveRoom(roomId: String): Result<Unit> = runApiMutation {
        api().endLiveRoom(roomId)
        _liveRooms.value = api().getLiveRooms().rooms
    }

    private suspend inline fun runApiMutation(block: () -> Unit): Result<Unit> {
        return try {
            block()
            _isServerReachable.value = true
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e), e))
        }
    }

    companion object {
        const val FEED_PAGE_SIZE = 10
        const val FEED_REQUEST_TIMEOUT_MS = 15_000L
        const val MESSAGE_EDIT_WINDOW_MS = 15L * 60L * 1000L
        const val DELETED_MESSAGE_TEXT = "An goge wannan sakon"
    }
}
