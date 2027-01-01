package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.example.data.remote.WeAppSocketManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val repository: WeAppRepository,
    private val currentUserId: String
) : ViewModel() {

    private val _selectedGame = MutableStateFlow(SupportedGames.all.first())
    val selectedGame: StateFlow<String> = _selectedGame.asStateFlow()

    private val _feedFilter = MutableStateFlow(GlobalFeedFilter.FOR_YOU)
    val feedFilter: StateFlow<GlobalFeedFilter> = _feedFilter.asStateFlow()

    private val _activeCommentPostId = MutableStateFlow<String?>(null)
    val activeCommentPostId: StateFlow<String?> = _activeCommentPostId.asStateFlow()

    private val _activeCommentVideoId = MutableStateFlow<String?>(null)
    val activeCommentVideoId: StateFlow<String?> = _activeCommentVideoId.asStateFlow()

    private val _activeChatId = MutableStateFlow<String?>(null)
    val activeChatId: StateFlow<String?> = _activeChatId.asStateFlow()

    private val _activeLiveRoomId = MutableStateFlow<String?>(null)
    val activeLiveRoomId: StateFlow<String?> = _activeLiveRoomId.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _loadingActions = MutableStateFlow<Set<String>>(emptySet())
    val loadingActions: StateFlow<Set<String>> = _loadingActions.asStateFlow()

    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting: StateFlow<Boolean> = _isSubmitting.asStateFlow()

    val isServerReachable: StateFlow<Boolean> = repository.isServerReachable

    private fun beginAction(actionKey: String) {
        _loadingActions.update { it + actionKey }
        _isSubmitting.value = true
    }

    private fun endAction(actionKey: String) {
        _loadingActions.update { it - actionKey }
        _isSubmitting.value = _loadingActions.value.isNotEmpty()
    }

    private fun <T> Flow<T>.toUiStateFlow(tagLabel: String): StateFlow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error observing $tagLabel", error)
                emit(UiState.Error(error.localizedMessage ?: "Unable to load $tagLabel"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private val profileRetryTrigger = MutableStateFlow(0)

    val privateUserState: StateFlow<UiState<PrivateUser?>> =
        profileRetryTrigger
            .flatMapLatest {
                repository.observePrivateUser(currentUserId)
                    .map<PrivateUser?, UiState<PrivateUser?>> { UiState.Success(it) }
                    .onStart { emit(UiState.Loading) }
                    .catch { error ->
                        if (error is CancellationException) throw error
                        Log.w(TAG, "Error observing profile", error)
                        emit(UiState.Error(error.localizedMessage ?: "Unable to load profile"))
                    }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val publicUsersState: StateFlow<UiState<List<PublicUser>>> =
        repository.observePublicUsers().toUiStateFlow("creators")

    val storiesState: StateFlow<UiState<List<Story>>> =
        repository.observeStories().toUiStateFlow("stories")

    val statusesState: StateFlow<UiState<List<StatusItem>>> =
        repository.observeStatuses().toUiStateFlow("statuses")

    val postsState: StateFlow<UiState<List<Post>>> =
        repository.observeHomeFeedState()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private val _pendingPaystackRef = MutableStateFlow<String?>(null)
    val pendingPaystackRef: StateFlow<String?> = _pendingPaystackRef.asStateFlow()

    val hasMorePosts: StateFlow<Boolean> = repository.hasMorePosts
    val isLoadingMorePosts: StateFlow<Boolean> = repository.isLoadingMorePosts
    val isRefreshingHome: StateFlow<Boolean> = repository.isRefreshingHome
    val newPostsCount: StateFlow<Int> = repository.newPostsCount
    val pendingNewPostsPillCount: StateFlow<Int> = repository.pendingNewPostsPillCount

    val savedPostsState: StateFlow<UiState<List<Post>>> =
        repository.observeSavedPosts().toUiStateFlow("saved_posts")

    val likedPostIds: StateFlow<Set<String>> =
        repository.observeLikedPostIds(currentUserId)
            .catch { emit(emptySet()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())

    val savedPostIds: StateFlow<Set<String>> =
        repository.observeSavedPostIds(currentUserId)
            .catch { emit(emptySet()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())

    val likedCommentIds: StateFlow<Set<String>> =
        repository.observeLikedCommentIds(currentUserId)
            .catch { emit(emptySet()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())

    val hiddenPostIds: StateFlow<Set<String>> =
        repository.observeHiddenPostIds(currentUserId)
            .catch { emit(emptySet()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())

    val followingIds: StateFlow<Set<String>> =
        repository.observeFollowingIds(currentUserId)
            .catch { emit(emptySet()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())

    val safetyListState: StateFlow<List<SafetyListEntry>> =
        repository.observeSafetyList(currentUserId)
            .catch { emit(emptyList()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    val notificationsState: StateFlow<UiState<List<UserNotification>>> =
        repository.observeNotifications(currentUserId).toUiStateFlow("notifications")

    val sessionsState: StateFlow<UiState<List<LoginSession>>> =
        repository.observeSessions(currentUserId).toUiStateFlow("sessions")

    val videosState: StateFlow<UiState<List<VideoReel>>> =
        repository.observeVideoFeedState()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val hasMoreVideos: StateFlow<Boolean> = repository.hasMoreVideos
    val isLoadingMoreVideos: StateFlow<Boolean> = repository.isLoadingMoreVideos
    val isRefreshingVideos: StateFlow<Boolean> = repository.isRefreshingVideos
    val newReelsCount: StateFlow<Int> = repository.newReelsCount
    val pendingNewReelsPillCount: StateFlow<Int> = repository.pendingNewReelsPillCount

    val savedReelsState: StateFlow<UiState<List<VideoReel>>> =
        repository.observeSavedReels().toUiStateFlow("saved_reels")

    val likedVideoIds: StateFlow<Set<String>> =
        repository.observeLikedVideoIds(currentUserId)
            .catch { emit(emptySet()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())

    val savedReelIds: StateFlow<Set<String>> =
        repository.observeSavedReelIds(currentUserId)
            .catch { emit(emptySet()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())

    val challengesState: StateFlow<UiState<List<GameChallenge>>> =
        repository.observeGameChallenges().toUiStateFlow("challenges")

    val chatsState: StateFlow<UiState<List<ChatThread>>> =
        combine(
            repository.observeChats(currentUserId).toUiStateFlow("chats"),
            WeAppSocketManager.typingByChatId
        ) { state, socketTyping ->
            if (state is UiState.Success) {
                val enriched = state.data.map { thread ->
                    val liveTyping = socketTyping[thread.id].orEmpty()
                    if (liveTyping.isEmpty()) thread
                    else thread.copy(typingUserIds = (thread.typingUserIds + liveTyping).distinct())
                }
                UiState.Success(enriched)
            } else {
                state
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

    val totalUnreadChatCount: StateFlow<Int> = repository.totalUnreadChatCount

    val marketplaceState: StateFlow<UiState<List<MarketplaceListing>>> =
        repository.observeMarketplace().toUiStateFlow("marketplace")

    val liveRoomsState: StateFlow<UiState<List<LiveRoom>>> =
        repository.observeLiveRooms().toUiStateFlow("live_rooms")

    val walletTransactionsState: StateFlow<UiState<List<WalletTransaction>>> =
        repository.observeWalletTransactions(currentUserId).toUiStateFlow("wallet")

    val withdrawalsState: StateFlow<UiState<List<WithdrawRecord>>> =
        repository.observeWithdrawals(currentUserId).toUiStateFlow("withdrawals")

    val postComments: StateFlow<List<Comment>> = _activeCommentPostId
        .flatMapLatest { postId ->
            if (postId.isNullOrBlank()) flowOf(emptyList())
            else repository.observePostComments(postId).catch { emit(emptyList()) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(0L), emptyList())

    val videoComments: StateFlow<List<Comment>> = _activeCommentVideoId
        .flatMapLatest { videoId ->
            if (videoId.isNullOrBlank()) flowOf(emptyList())
            else repository.observeVideoComments(videoId).catch { emit(emptyList()) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(0L), emptyList())

    val activeChatMessages: StateFlow<List<ChatMessage>> = _activeChatId
        .flatMapLatest { chatId ->
            if (chatId == null) flowOf(emptyList())
            else repository.observeChatMessages(chatId, currentUserId).catch { emit(emptyList()) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    val activeLiveMessages: StateFlow<List<LiveMessage>> = _activeLiveRoomId
        .flatMapLatest { roomId ->
            if (roomId == null) flowOf(emptyList())
            else repository.observeLiveMessages(roomId).catch { emit(emptyList()) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun showMessage(message: String) {
        _statusBanner.value = message
    }

    fun refreshAll() {
        if (privateUserState.value is UiState.Error) {
            profileRetryTrigger.value += 1
            return
        }
        launchMutation(ACTION_REFRESH_ALL, "Feed & profile refreshed") { repo ->
            repo.refreshAll()
        }
    }

    fun onMainTabSelected(tabName: String) {
        viewModelScope.launch {
            repository.onMainTabSelected(tabName)
        }
    }

    fun checkNewFeedCounts() {
        viewModelScope.launch {
            repository.checkNewFeedCounts()
        }
    }

    fun refreshHome(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val res = repository.refreshHome(markSeen = true)
            res.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Failed to refresh posts"
            }
            onDone()
        }
    }

    fun refreshVideos(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val res = repository.refreshVideos(markSeen = true)
            res.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Failed to refresh reels"
            }
            onDone()
        }
    }

    fun loadMorePosts() {
        viewModelScope.launch {
            repository.loadNextPostsPage()
        }
    }

    fun loadMoreVideos() {
        viewModelScope.launch {
            repository.loadNextVideosPage()
        }
    }

    fun selectGame(game: String) {
        _selectedGame.value = game
    }

    fun selectFeedFilter(filter: GlobalFeedFilter) {
        _feedFilter.value = filter
    }

    fun openPostComments(postId: String?) {
        if (postId.isNullOrBlank()) {
            _activeCommentPostId.value = null
            repository.clearActivePostComments()
        } else {
            _activeCommentVideoId.value = null
            repository.clearActiveVideoComments()
            _activeCommentPostId.value = postId
        }
    }

    fun openVideoComments(videoId: String?) {
        if (videoId.isNullOrBlank()) {
            _activeCommentVideoId.value = null
            repository.clearActiveVideoComments()
        } else {
            _activeCommentPostId.value = null
            repository.clearActivePostComments()
            _activeCommentVideoId.value = videoId
        }
    }

    fun openChat(chatId: String?) {
        _activeChatId.value = chatId
        WeAppSocketManager.joinChat(chatId)
        if (chatId.isNullOrBlank()) {
            repository.clearActiveChatSelection()
        } else {
            viewModelScope.launch { repository.markConversationRead(chatId) }
        }
    }

    fun toggleMuteChat(chatId: String, muted: Boolean) {
        launchMutation("mute_chat_$chatId", if (muted) "Notifications muted" else "Notifications unmuted") { repo ->
            repo.setChatMuted(chatId, muted)
        }
    }

    fun toggleArchiveChat(chatId: String, archived: Boolean) {
        launchMutation("archive_chat_$chatId", if (archived) "Chat archived" else "Chat unarchived") { repo ->
            repo.setChatArchived(chatId, archived)
        }
    }

    fun clearChatHistory(chatId: String) {
        launchMutation("clear_chat_$chatId", "Chat cleared") { repo ->
            repo.clearChatHistory(chatId)
        }
    }

    fun openLiveRoom(roomId: String?) {
        val previous = _activeLiveRoomId.value
        if (previous != null && previous != roomId) {
            viewModelScope.launch { repository.adjustLiveViewerCount(previous, -1L) }
        }
        _activeLiveRoomId.value = roomId
        WeAppSocketManager.joinLiveRoom(roomId)
        if (roomId != null && roomId != previous) {
            viewModelScope.launch { repository.adjustLiveViewerCount(roomId, 1L) }
        }
    }

    private fun launchMutation(
        actionKey: String,
        successMessage: String? = null,
        block: suspend (WeAppRepository) -> Result<Unit>
    ) {
        if (actionKey in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(actionKey)
            try {
                val result = block(repository)
                result.fold(
                    onSuccess = {
                        if (successMessage != null) _statusBanner.value = successMessage
                    },
                    onFailure = { error ->
                        _statusBanner.value = error.localizedMessage ?: "Action failed"
                    }
                )
            } finally {
                endAction(actionKey)
            }
        }
    }

    suspend fun verifyPassword(password: String): Result<Unit> =
        repository.verifyPassword(password)

    fun updateAccountDetails(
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
        coverPhotoUrl: String,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            beginAction(ACTION_SAVE_ACCOUNT)
            try {
                val res = repository.updateAccountDetails(
                    displayName = displayName,
                    username = username,
                    email = email,
                    phone = phone,
                    dateOfBirth = dateOfBirth,
                    gender = gender,
                    country = country,
                    state = state,
                    city = city,
                    bio = bio,
                    website = website,
                    work = work,
                    education = education,
                    relationshipStatus = relationshipStatus,
                    photoUrl = photoUrl,
                    coverPhotoUrl = coverPhotoUrl
                )
                res.fold(
                    onSuccess = {
                        _statusBanner.value = "Account settings saved"
                        onDone()
                    },
                    onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to save" }
                )
            } finally {
                endAction(ACTION_SAVE_ACCOUNT)
            }
        }
    }

    fun markEmailVerified(
        email: String,
        verificationProof: String = "",
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            beginAction(ACTION_VERIFY_EMAIL)
            try {
                val res = repository.markEmailVerified(email, verificationProof = verificationProof)
                res.fold(
                    onSuccess = {
                        _statusBanner.value = "Email verified!"
                        onDone()
                    },
                    onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to update verification status" }
                )
            } finally {
                endAction(ACTION_VERIFY_EMAIL)
            }
        }
    }

    fun updatePrivacySettings(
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
        privacyProfileInfo: String = "Everyone",
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            beginAction(ACTION_SAVE_PRIVACY)
            try {
                val res = repository.updatePrivacySettings(
                    privacyPosts, privacyFollow, privacyMessage, privacyFriends, privacyTag,
                    privacyContact, privacyBirthday, searchableByEmail, searchableByPhone, searchableByUsername,
                    privacyReels, privacyStatus, privacyLastSeen, privacyLeaderboard, privacyProfileInfo
                )
                res.fold(
                    onSuccess = {
                        _statusBanner.value = "Privacy settings saved"
                        onDone()
                    },
                    onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to save privacy settings" }
                )
            } finally {
                endAction(ACTION_SAVE_PRIVACY)
            }
        }
    }

    fun recordReelInteraction(
        reelId: String,
        action: String = "",
        watchSeconds: Int = 0,
        finished: Boolean = false,
        rewatch: Boolean = false,
        notInterested: Boolean = false
    ) {
        viewModelScope.launch {
            repository.recordReelInteraction(reelId, action, watchSeconds, finished, rewatch, notInterested)
        }
    }

    fun updateNotificationSettings(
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
        notifGroupMessages: Boolean = true,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            beginAction(ACTION_SAVE_NOTIFICATIONS)
            try {
                val res = repository.updateNotificationSettings(
                    notifLikes, notifComments, notifFollows, notifMessages, notifChallenges,
                    notifLive, notifFriendRequests, notifPush, notifSound, notifVibration, notifEmail,
                    notifFollowingPosts, notifGroupMessages
                )
                res.fold(
                    onSuccess = {
                        _statusBanner.value = "Notification preferences saved"
                        onDone()
                    },
                    onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to save notification settings" }
                )
            } finally {
                endAction(ACTION_SAVE_NOTIFICATIONS)
            }
        }
    }

    fun updateSecuritySettings(
        twoFactorEnabled: Boolean,
        loginAlertsEnabled: Boolean,
        passwordLockEnabled: Boolean = false
    ) = launchMutation(ACTION_SAVE_SECURITY, "Security preferences saved") { repo ->
        repo.updateSecuritySettings(twoFactorEnabled, loginAlertsEnabled, passwordLockEnabled)
    }

    fun updateAccountPassword(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            beginAction(ACTION_UPDATE_PASSWORD)
            try {
                val res = repository.updateAccountPassword(
                    currentPassword = currentPassword,
                    newPassword = newPassword,
                    confirmPassword = confirmPassword
                )
                res.fold(
                    onSuccess = {
                        _statusBanner.value = "Password updated securely"
                        onDone()
                    },
                    onFailure = { e ->
                        _statusBanner.value = e.localizedMessage ?: "Failed to update password"
                    }
                )
            } finally {
                endAction(ACTION_UPDATE_PASSWORD)
            }
        }
    }

    fun syncAppearanceAndAds(
        themeMode: String,
        fontSize: String,
        language: String,
        dataSaver: Boolean,
        batterySaver: Boolean,
        autoPlayVideos: Boolean,
        showFewerAds: Boolean
    ) {
        launchMutation(ACTION_SAVE_APPEARANCE) { r ->
            r.updateAppearanceAndAdsSettings(
                themeMode, fontSize, language, dataSaver, batterySaver, autoPlayVideos, showFewerAds
            )
        }
    }

    fun registerSession(city: String, countryName: String) {
        viewModelScope.launch { repository.registerCurrentSession(city, countryName) }
    }

    fun revokeOtherSessions() = launchMutation(ACTION_REVOKE_SESSIONS, "Logged out of other active devices") { repo ->
        repo.revokeOtherSessions()
    }

    fun deactivateAccount(onDone: () -> Unit) {
        viewModelScope.launch {
            beginAction(ACTION_DEACTIVATE_ACCOUNT)
            try {
                val res = repository.deactivateAccount()
                res.fold(
                    onSuccess = {
                        _statusBanner.value = "Account deactivated temporarily"
                        onDone()
                    },
                    onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to deactivate" }
                )
            } finally {
                endAction(ACTION_DEACTIVATE_ACCOUNT)
            }
        }
    }

    fun deleteAccountData(onDone: () -> Unit) {
        viewModelScope.launch {
            beginAction(ACTION_DELETE_ACCOUNT)
            try {
                val res = repository.deleteAccountData()
                res.fold(
                    onSuccess = {
                        _statusBanner.value = "Account data deleted permanently"
                        onDone()
                    },
                    onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to delete account" }
                )
            } finally {
                endAction(ACTION_DELETE_ACCOUNT)
            }
        }
    }

    fun exportUserData(onExportReady: (String) -> Unit) {
        viewModelScope.launch {
            beginAction(ACTION_EXPORT_DATA)
            try {
                val json = repository.buildUserDataExportJson()
                onExportReady(json)
            } catch (e: Exception) {
                _statusBanner.value = e.localizedMessage ?: "Export failed"
            } finally {
                endAction(ACTION_EXPORT_DATA)
            }
        }
    }

    fun setSafetyEntry(targetUserId: String, targetName: String, listType: String) =
        launchMutation("safety_$targetUserId", "Updated $listType list for $targetName") { repo ->
            repo.setSafetyEntry(targetUserId, targetName, listType)
        }

    fun removeSafetyEntry(targetUserId: String, targetName: String) =
        launchMutation("safety_$targetUserId", "Removed $targetName from safety list") { repo ->
            repo.removeSafetyEntry(targetUserId)
        }

    fun blockUser(targetUserId: String, targetName: String, onDone: () -> Unit = {}) {
        val key = "block_$targetUserId"
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                repository.blockUser(targetUserId, targetName).fold(
                    onSuccess = {
                        _statusBanner.value = "Blocked $targetName"
                        onDone()
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.localizedMessage ?: "Failed to block user"
                    }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun hidePost(postId: String) = launchMutation("hide_post_$postId", "Post hidden from your feed") { repo ->
        repo.hidePost(postId)
    }

    fun submitReport(targetType: String, targetId: String, reason: String, details: String) =
        launchMutation("report_$targetId", "Report submitted ($reason). Thank you for keeping WeApp safe.") { repo ->
            repo.submitReport(targetType, targetId, reason, details)
        }

    fun markAllNotificationsRead() =
        launchMutation(ACTION_MARK_ALL_READ, "All notifications marked read") { repo ->
            repo.markAllNotificationsRead()
        }

    fun createStatus(
        mediaType: String,
        mediaUrl: String = "",
        text: String = "",
        backgroundColor: String = "#7C3AED",
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.createStatus(mediaType, mediaUrl, text, backgroundColor).fold(
                onSuccess = {
                    onDone()
                },
                onFailure = { err ->
                    _statusBanner.value = err.localizedMessage ?: "Failed to post status"
                }
            )
        }
    }

    fun markStatusViewed(statusId: String) {
        viewModelScope.launch { repository.markStatusViewed(statusId) }
    }

    fun deleteStatus(statusId: String, onDone: () -> Unit = {}) =
        launchMutation("delete_status_$statusId", "Status deleted") { repo ->
            repo.deleteStatus(statusId).also { if (it.isSuccess) onDone() }
        }

    fun replyToStatusAuthor(authorId: String, authorName: String, replyText: String, onDone: () -> Unit = {}) {
        val cleanReply = replyText.trim()
        if (cleanReply.isEmpty() || authorId == currentUserId) return
        viewModelScope.launch {
            beginAction("reply_status_$authorId")
            try {
                repository.startOrGetChat(authorId, authorName.ifBlank { "WeApp User" }).fold(
                    onSuccess = { chatId ->
                        repository.sendChatMessage(
                            chatId = chatId,
                            text = "Replied to your status: $cleanReply"
                        ).fold(
                            onSuccess = {
                                _statusBanner.value = "Reply sent to $authorName"
                                onDone()
                            },
                            onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to send reply" }
                        )
                    },
                    onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Unable to open chat" }
                )
            } finally {
                endAction("reply_status_$authorId")
            }
        }
    }

    fun createStory(caption: String, accentStyle: String) =
        launchMutation(ACTION_CREATE_STORY, "Status posted!") { repo ->
            repo.createStory(caption, accentStyle)
        }

    fun createPost(
        content: String,
        category: String,
        mediaUrl: String = "",
        mediaType: String = "none",
        privacy: String = "Public"
    ) {
        viewModelScope.launch {
            repository.createPost(content, category, mediaUrl, mediaType, privacy).onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Failed to queue post"
            }
        }
    }

    fun retryOutboxItem(clientId: String) {
        viewModelScope.launch {
            repository.retryOutboxItem(clientId).onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Unable to retry upload"
            }
        }
    }

    fun deleteOutboxItem(clientId: String) {
        viewModelScope.launch {
            repository.deleteOutboxItem(clientId).onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Unable to remove failed item"
            }
        }
    }

    fun updateProfileOrCoverPhotoInstant(imageUri: android.net.Uri, isCover: Boolean) {
        viewModelScope.launch {
            repository.updateProfileOrCoverPhotoInstant(imageUri, isCover).onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Unable to update photo"
            }
        }
    }

    fun toggleLikePost(postId: String) {
        val liked = postId in likedPostIds.value
        viewModelScope.launch {
            repository.toggleLikePost(postId, liked).onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Could not update like"
            }
        }
    }

    fun toggleSavePost(postId: String) {
        val saved = postId in savedPostIds.value
        val msg = if (saved) "Removed from Saved Posts" else "Saved to your Saved Posts"
        launchMutation("save_post_$postId", msg) { repo -> repo.toggleSavePost(postId, saved) }
    }

    fun refreshSavedPosts() = launchMutation("refresh_saved_posts") { repo ->
        repo.refreshSavedPosts()
    }

    fun editPostCaption(postId: String, newCaption: String, onDone: () -> Unit = {}) {
        val key = "edit_post_$postId"
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                repository.editPostCaption(postId, newCaption).fold(
                    onSuccess = {
                        _statusBanner.value = "Post caption updated"
                        onDone()
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.localizedMessage ?: "Failed to update post"
                    }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun deletePost(postId: String) =
        launchMutation("delete_post_$postId", "Post deleted for everyone") { repo ->
            repo.deletePost(postId)
        }

    fun addPostComment(
        postId: String,
        text: String,
        replyToCommentId: String = "",
        replyToAuthorName: String = ""
    ) {
        viewModelScope.launch {
            repository.addPostComment(postId, text, replyToCommentId, replyToAuthorName).onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Comment failed to send"
            }
        }
    }

    fun toggleLikeComment(commentId: String) {
        val liked = commentId in likedCommentIds.value
        viewModelScope.launch {
            repository.toggleLikeComment(commentId, liked).onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Could not update like"
            }
        }
    }

    fun editComment(commentId: String, newText: String, onDone: () -> Unit = {}) {
        val key = "edit_comment_$commentId"
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                repository.editComment(commentId, newText).fold(
                    onSuccess = {
                        _statusBanner.value = "Comment updated"
                        onDone()
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.localizedMessage ?: "Failed to update comment"
                    }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun reactToComment(commentId: String, emoji: String) =
        launchMutation("react_comment_$commentId") { repo ->
            repo.reactToComment(commentId, emoji)
        }

    fun deleteComment(commentId: String) =
        launchMutation("delete_comment_$commentId", "Comment deleted") { repo ->
            repo.deleteComment(commentId)
        }

    fun sharePost(postId: String) =
        launchMutation("share_post_$postId") { repo -> repo.sharePost(postId) }

    fun sharePostToChat(
        targetChatId: String?,
        targetPeerId: String?,
        targetPeerName: String?,
        post: Post,
        onDone: () -> Unit = {}
    ) {
        val key = "share_chat_${post.id}"
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                val resolvedChatId = when {
                    !targetChatId.isNullOrBlank() -> Result.success(targetChatId)
                    !targetPeerId.isNullOrBlank() -> repository.startOrGetChat(
                        targetPeerId,
                        targetPeerName.orEmpty().ifBlank { "WeApp User" }
                    )
                    else -> Result.failure(IllegalArgumentException("Select a chat or user"))
                }
                resolvedChatId.fold(
                    onSuccess = { chatId ->
                        val preview = buildString {
                            append("Shared post by @${post.authorName}")
                            if (post.content.isNotBlank()) {
                                append(": \"${post.content.take(240)}\"")
                            }
                            append("\nhttps://weapp-ynwd.onrender.com/post/${post.id}")
                        }
                        repository.sendChatMessage(chatId, preview).fold(
                            onSuccess = {
                                repository.sharePost(post.id)
                                _statusBanner.value = "Shared post to chat"
                                onDone()
                            },
                            onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to share" }
                        )
                    },
                    onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to open chat" }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun toggleFollow(targetUserId: String, targetName: String) {
        val following = targetUserId in followingIds.value
        viewModelScope.launch {
            repository.toggleFollowUser(targetUserId, targetName, following).onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Could not update follow"
            }
        }
    }

    fun createVideoReel(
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
        sourceAuthorName: String = "",
        onDone: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = repository.createVideoReel(
                title = title,
                caption = caption,
                category = category,
                durationLabel = durationLabel,
                accentTheme = accentTheme,
                videoUrl = videoUrl,
                musicId = musicId,
                musicName = musicName,
                filterType = filterType,
                reelMode = reelMode,
                sourceVideoId = sourceVideoId,
                sourceVideoUrl = sourceVideoUrl,
                sourceAuthorName = sourceAuthorName
            )
            res.fold(
                onSuccess = {
                    onDone(true)
                },
                onFailure = { error ->
                    _statusBanner.value = error.localizedMessage ?: "Failed to queue reel"
                    onDone(false)
                }
            )
        }
    }

    fun toggleLikeVideo(videoId: String) {
        val liked = videoId in likedVideoIds.value
        viewModelScope.launch {
            repository.toggleLikeVideo(videoId, liked).onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Could not update like"
            }
        }
    }

    fun toggleSaveReel(reelId: String) {
        val saved = reelId in savedReelIds.value
        val msg = if (saved) "Removed from Saved Reels" else "Saved to your Saved Reels"
        launchMutation("save_reel_$reelId", msg) { repo -> repo.toggleSaveReel(reelId, saved) }
    }

    fun editReelCaption(reelId: String, newCaption: String, onDone: () -> Unit = {}) {
        val key = "edit_reel_$reelId"
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                repository.editReelCaption(reelId, newCaption).fold(
                    onSuccess = {
                        _statusBanner.value = "Reel caption updated"
                        onDone()
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.localizedMessage ?: "Failed to update reel"
                    }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun deleteReel(reelId: String) =
        launchMutation("delete_reel_$reelId", "Reel deleted") { repo ->
            repo.deleteReel(reelId)
        }

    fun hideReel(reelId: String) =
        launchMutation("hide_reel_$reelId", "We'll show fewer reels like this") { repo ->
            repo.hideReel(reelId)
        }

    fun addVideoComment(
        videoId: String,
        text: String,
        replyToCommentId: String = "",
        replyToAuthorName: String = ""
    ) {
        viewModelScope.launch {
            repository.addVideoComment(videoId, text, replyToCommentId, replyToAuthorName).onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Comment failed to send"
            }
        }
    }

    fun shareVideo(videoId: String) =
        launchMutation("share_video_$videoId") { repo -> repo.shareVideo(videoId) }

    fun shareReelToChat(
        targetChatId: String?,
        targetPeerId: String?,
        targetPeerName: String?,
        reel: VideoReel,
        onDone: () -> Unit = {}
    ) {
        val key = "share_reel_chat_${reel.id}"
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                val resolvedChatId = when {
                    !targetChatId.isNullOrBlank() -> Result.success(targetChatId)
                    !targetPeerId.isNullOrBlank() -> repository.startOrGetChat(
                        targetPeerId,
                        targetPeerName.orEmpty().ifBlank { "WeApp User" }
                    )
                    else -> Result.failure(IllegalArgumentException("Select a chat or user"))
                }
                resolvedChatId.fold(
                    onSuccess = { chatId ->
                        val preview = buildString {
                            append("Shared reel by @${reel.authorName}")
                            val captionText = reel.caption.ifBlank { reel.title }
                            if (captionText.isNotBlank()) {
                                append(": \"${captionText.take(220)}\"")
                            }
                            append("\nhttps://weapp-ynwd.onrender.com/reel/${reel.id}")
                        }
                        repository.sendChatMessage(chatId, preview).fold(
                            onSuccess = {
                                repository.shareVideo(reel.id)
                                _statusBanner.value = "Shared reel to chat"
                                onDone()
                            },
                            onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to share reel" }
                        )
                    },
                    onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to open chat" }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun createGameChallenge(
        gameName: String,
        mode: String,
        note: String,
        stakeCoins: Long,
        opponentId: String? = null
    ) = launchMutation(
        ACTION_CREATE_CHALLENGE,
        if (opponentId != null) "Challenge sent" else "$mode created for $gameName!"
    ) { repo ->
        repo.createGameChallenge(gameName, mode, note, stakeCoins, opponentId)
    }

    fun sendTeamInvite(
        targetUserId: String,
        gameName: String,
        onResult: (Boolean) -> Unit = {}
    ) {
        val key = "invite_team_${targetUserId}_$gameName"
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                repository.sendTeamInvite(targetUserId, gameName).fold(
                    onSuccess = {
                        _statusBanner.value = "Invite sent!"
                        onResult(true)
                    },
                    onFailure = { e ->
                        _statusBanner.value = e.localizedMessage ?: "Failed to send invite"
                        onResult(false)
                    }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun acceptChallenge(challengeId: String) =
        launchMutation("accept_challenge_$challengeId", "Challenge accepted!") { repo ->
            repo.acceptGameChallenge(challengeId)
        }

    fun completeChallenge(challengeId: String) =
        launchMutation("complete_challenge_$challengeId", "Match completed! +50 Coins & +25 Rank Points") { repo ->
            repo.completeGameChallenge(challengeId)
        }

    fun startChatWith(peerId: String, peerName: String, onReady: (String) -> Unit) {
        val key = "start_chat_$peerId"
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                val res = repository.startOrGetChat(peerId, peerName)
                res.fold(
                    onSuccess = { chatId ->
                        _activeChatId.value = chatId
                        onReady(chatId)
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.localizedMessage ?: "Unable to start chat"
                    }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun createGroupChat(groupName: String, participantIds: List<String>, onReady: (String) -> Unit) {
        val key = ACTION_CREATE_GROUP_CHAT
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                val res = repository.createGroupChat(groupName, participantIds)
                res.fold(
                    onSuccess = { chatId ->
                        _activeChatId.value = chatId
                        _statusBanner.value = "Group \"$groupName\" created!"
                        onReady(chatId)
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.localizedMessage ?: "Unable to create group chat"
                    }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun sendChatMessage(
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
    ) {
        viewModelScope.launch {
            repository.sendChatMessage(
                chatId = chatId,
                text = text,
                messageType = messageType,
                mediaUrl = mediaUrl,
                fileName = fileName,
                mimeType = mimeType,
                audioDurationSec = audioDurationSec,
                waveform = waveform,
                replyToMessageId = replyToMessageId,
                replyToSenderName = replyToSenderName,
                replyToText = replyToText
            ).onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Failed to queue message"
            }
        }
    }

    fun editChatMessage(
        chatId: String,
        messageId: String,
        newText: String,
        onDone: () -> Unit = {}
    ) {
        val key = "edit_msg_$messageId"
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                repository.editChatMessage(chatId, messageId, newText).fold(
                    onSuccess = {
                        _statusBanner.value = "Message edited"
                        onDone()
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.localizedMessage ?: "Failed to edit message"
                    }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun reactToChatMessage(messageId: String, emoji: String) =
        launchMutation("react_msg_$messageId") { repo ->
            repo.reactToChatMessage(messageId, emoji)
        }

    fun pinChatMessage(chatId: String, messageId: String, pinned: Boolean? = null) {
        val key = "pin_msg_$messageId"
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                repository.pinChatMessage(chatId, messageId, pinned).fold(
                    onSuccess = { nowPinned ->
                        _statusBanner.value = if (nowPinned) "Message pinned" else "Message unpinned"
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.localizedMessage ?: "Failed to update pin"
                    }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun toggleStarChatMessage(chatId: String, messageId: String, currentlyStarred: Boolean) {
        val msg = if (currentlyStarred) "Removed star from message" else "Message starred"
        launchMutation("star_msg_$messageId", msg) { repo ->
            repo.toggleStarChatMessage(chatId, messageId, currentlyStarred)
        }
    }

    fun deleteChatMessage(chatId: String, messageId: String, deleteForEveryone: Boolean) {
        val msg = if (deleteForEveryone) "Deleted for everyone" else "Deleted for you"
        launchMutation("delete_msg_$messageId", msg) { repo ->
            repo.deleteChatMessage(chatId, messageId, deleteForEveryone)
        }
    }

    fun reportChatMessage(messageId: String, reason: String, details: String = "") =
        launchMutation("report_msg_$messageId", "Message reported for review") { repo ->
            repo.reportChatMessage(messageId, reason, details)
        }

    fun forwardMessageMulti(
        messageId: String,
        targetChatIds: List<String>,
        targetUserIds: List<String>,
        onDone: () -> Unit = {}
    ) {
        val key = "forward_multi_$messageId"
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                repository.forwardChatMessageToTargets(messageId, targetChatIds, targetUserIds).fold(
                    onSuccess = { count ->
                        _statusBanner.value = if (count == 1) "Message forwarded" else "Forwarded to $count chats"
                        onDone()
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.localizedMessage ?: "Failed to forward message"
                    }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun forwardChatMessage(
        targetChatId: String?,
        targetPeerId: String?,
        targetPeerName: String?,
        text: String,
        onDone: () -> Unit = {}
    ) {
        val key = "forward_msg"
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                val resolvedChatId = when {
                    !targetChatId.isNullOrBlank() -> Result.success(targetChatId)
                    !targetPeerId.isNullOrBlank() -> repository.startOrGetChat(
                        targetPeerId,
                        targetPeerName.orEmpty().ifBlank { "WeApp User" }
                    )
                    else -> Result.failure(IllegalArgumentException("Select a chat or user"))
                }
                resolvedChatId.fold(
                    onSuccess = { chatId ->
                        val clean = text.trim().take(980)
                        val forwardedText = if (clean.startsWith("Forwarded:")) clean else "Forwarded: $clean"
                        repository.sendChatMessage(chatId, forwardedText).fold(
                            onSuccess = {
                                _statusBanner.value = "Message forwarded"
                                onDone()
                            },
                            onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to forward" }
                        )
                    },
                    onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to open chat" }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun setTyping(chatId: String, typing: Boolean) {
        WeAppSocketManager.sendTyping(chatId, typing)
        viewModelScope.launch { repository.setTypingStatus(chatId, typing) }
    }

    fun claimDailyBonus() = launchMutation(ACTION_CLAIM_DAILY, "Claimed +25 Daily WeCoins!") { repo ->
        repo.claimDailyCoins()
    }

    fun claimWatchVideoReward(videoId: String, watchSeconds: Int) {
        viewModelScope.launch {
            repository.claimWatchVideoReward(videoId, watchSeconds).onSuccess { awarded ->
                if (awarded > 0L) {
                    _statusBanner.value = "+$awarded WeCoins earned for watching!"
                }
            }
        }
    }

    fun upgradePlan(plan: SubscriptionPlan, paystackReference: String = "") =
        launchMutation("upgrade_${plan.code}", "PRO Active! +${plan.bonusCoins} WeCoins") { repo ->
            repo.upgradeSubscription(plan, paystackReference)
        }

    fun initializePaystackCheckout(
        plan: SubscriptionPlan,
        onCheckoutUrl: (String) -> Unit
    ) {
        if (plan == SubscriptionPlan.FREE) return
        val key = "paystack_init_${plan.code}"
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                repository.initializePaystackCheckout(plan).fold(
                    onSuccess = { res ->
                        if (res.authorizationUrl.startsWith("https://")) {
                            _pendingPaystackRef.value = res.reference
                            onCheckoutUrl(res.authorizationUrl)
                        } else {
                            _statusBanner.value = "Paystack checkout URL unavailable."
                        }
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.localizedMessage ?: "Unable to start Paystack payment"
                    }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun checkPendingPaystackPayment() {
        val ref = _pendingPaystackRef.value ?: return
        viewModelScope.launch {
            repository.verifyPaystackPaymentStatus(ref).onSuccess { res ->
                if (res.verified) {
                    _pendingPaystackRef.value = null
                    _statusBanner.value = "PRO Active! Membership & bonus WeCoins unlocked."
                }
            }
        }
    }

    fun refreshProfileSilently() {
        viewModelScope.launch {
            repository.refreshProfileAndWallet()
        }
    }

    // --- Sounds & Audius ---

    suspend fun getTrendingSounds(): Result<List<SoundTrack>> = repository.getTrendingSounds()
    suspend fun searchSounds(query: String): Result<List<SoundTrack>> = repository.searchSounds(query)
    suspend fun getForYouSounds(): Result<List<SoundTrack>> = repository.getForYouSounds()
    suspend fun getSavedSounds(): Result<List<SoundTrack>> = repository.getSavedSounds()
    suspend fun useSound(sound: SoundTrack): Result<SoundTrack?> = repository.useSound(sound)
    suspend fun toggleSaveSound(sound: SoundTrack): Result<SoundTrack?> = repository.toggleSaveSound(sound)
    suspend fun uploadCustomSound(
        title: String,
        artist: String,
        genre: String,
        streamUrl: String,
        artworkUrl: String = "",
        durationSec: Int = 30
    ): Result<SoundTrack?> = repository.uploadCustomSound(title, artist, genre, streamUrl, artworkUrl, durationSec)

    // --- Friend Profile ---

    suspend fun getFriendProfile(userId: String): Result<FriendProfileData> =
        repository.getFriendProfile(userId)

    suspend fun getUserFriends(userId: String): Result<List<PublicUser>> =
        repository.getUserFriends(userId)

    suspend fun addFriendQuick(userId: String): Result<String> =
        repository.addFriendQuick(userId)

    suspend fun unfriendQuick(userId: String): Result<String> =
        repository.unfriendUserQuick(userId)

    fun withdrawCoins(
        amountCoins: Long,
        payoutMethod: String,
        destination: String,
        idempotencyKey: String,
        onDone: () -> Unit = {}
    ) {
        val key = "withdraw_coins"
        if (key in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(key)
            try {
                repository.withdrawCoins(amountCoins, payoutMethod, destination, idempotencyKey).fold(
                    onSuccess = {
                        _statusBanner.value = "Withdrawal request submitted ($amountCoins WeCoins)"
                        onDone()
                    },
                    onFailure = { e ->
                        _statusBanner.value = e.localizedMessage ?: "Withdrawal failed"
                    }
                )
            } finally {
                endAction(key)
            }
        }
    }

    fun createListing(
        title: String,
        description: String,
        category: String,
        priceNgn: Long
    ) = launchMutation(ACTION_CREATE_LISTING, "Item listed on Marketplace!") { repo ->
        repo.createMarketplaceListing(title, description, category, priceNgn)
    }

    fun markListingSold(itemId: String) = launchMutation("mark_sold_$itemId", "Marked as sold!") { repo ->
        repo.markListingSold(itemId)
    }

    fun createAndJoinLiveRoom(title: String, topic: String) {
        if (ACTION_CREATE_LIVE in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(ACTION_CREATE_LIVE)
            try {
                val res = repository.createLiveRoom(title, topic)
                res.fold(
                    onSuccess = { roomId -> _activeLiveRoomId.value = roomId },
                    onFailure = { err -> _statusBanner.value = err.localizedMessage ?: "Failed to go live" }
                )
            } finally {
                endAction(ACTION_CREATE_LIVE)
            }
        }
    }

    fun sendLiveMessage(roomId: String, text: String) =
        launchMutation(ACTION_SEND_LIVE) { repo -> repo.sendLiveMessage(roomId, text) }

    fun endLiveRoom(roomId: String) = launchMutation("end_live_$roomId", "Live stream ended") { repo ->
        _activeLiveRoomId.value = null
        repo.endLiveRoom(roomId)
    }

    companion object {
        private const val TAG = "MainViewModel"
        private const val STOP_TIMEOUT_MILLIS = 5000L

        const val ACTION_REFRESH_ALL = "refresh_all"
        const val ACTION_SAVE_ACCOUNT = "save_account"
        const val ACTION_VERIFY_EMAIL = "verify_email"
        const val ACTION_SAVE_PRIVACY = "save_privacy"
        const val ACTION_SAVE_NOTIFICATIONS = "save_notifications"
        const val ACTION_SAVE_SECURITY = "save_security"
        const val ACTION_UPDATE_PASSWORD = "update_password"
        const val ACTION_SAVE_APPEARANCE = "save_appearance"
        const val ACTION_REVOKE_SESSIONS = "revoke_sessions"
        const val ACTION_DEACTIVATE_ACCOUNT = "deactivate_account"
        const val ACTION_DELETE_ACCOUNT = "delete_account"
        const val ACTION_EXPORT_DATA = "export_data"
        const val ACTION_MARK_ALL_READ = "mark_all_read"
        const val ACTION_CREATE_STORY = "create_story"
        const val ACTION_CREATE_POST = "create_post"
        const val ACTION_CREATE_VIDEO = "create_video"
        const val ACTION_CREATE_CHALLENGE = "create_challenge"
        const val ACTION_SEND_CHAT = "send_chat"
        const val ACTION_CREATE_GROUP_CHAT = "create_group_chat"
        const val ACTION_CLAIM_DAILY = "claim_daily"
        const val ACTION_CREATE_LISTING = "create_listing"
        const val ACTION_CREATE_LIVE = "create_live"
        const val ACTION_SEND_LIVE = "send_live"
    }
}
