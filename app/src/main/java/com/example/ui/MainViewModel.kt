package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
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

    val privateUserState: StateFlow<UiState<PrivateUser?>> =
        repository.observePrivateUser(currentUserId).toUiStateFlow("profile")

    val publicUsersState: StateFlow<UiState<List<PublicUser>>> =
        repository.observePublicUsers().toUiStateFlow("creators")

    val storiesState: StateFlow<UiState<List<Story>>> =
        repository.observeStories().toUiStateFlow("stories")

    val postsState: StateFlow<UiState<List<Post>>> =
        repository.observePosts().toUiStateFlow("posts")

    val likedPostIds: StateFlow<Set<String>> =
        repository.observeLikedPostIds(currentUserId)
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
        repository.observeVideos().toUiStateFlow("videos")

    val likedVideoIds: StateFlow<Set<String>> =
        repository.observeLikedVideoIds(currentUserId)
            .catch { emit(emptySet()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())

    val challengesState: StateFlow<UiState<List<GameChallenge>>> =
        repository.observeGameChallenges().toUiStateFlow("challenges")

    val chatsState: StateFlow<UiState<List<ChatThread>>> =
        repository.observeChats(currentUserId).toUiStateFlow("chats")

    val marketplaceState: StateFlow<UiState<List<MarketplaceListing>>> =
        repository.observeMarketplace().toUiStateFlow("marketplace")

    val liveRoomsState: StateFlow<UiState<List<LiveRoom>>> =
        repository.observeLiveRooms().toUiStateFlow("live_rooms")

    val walletTransactionsState: StateFlow<UiState<List<WalletTransaction>>> =
        repository.observeWalletTransactions(currentUserId).toUiStateFlow("wallet")

    val postComments: StateFlow<List<Comment>> = _activeCommentPostId
        .flatMapLatest { postId ->
            if (postId == null) flowOf(emptyList())
            else repository.observePostComments(postId).catch { emit(emptyList()) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    val videoComments: StateFlow<List<Comment>> = _activeCommentVideoId
        .flatMapLatest { videoId ->
            if (videoId == null) flowOf(emptyList())
            else repository.observeVideoComments(videoId).catch { emit(emptyList()) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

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
        launchMutation(ACTION_REFRESH_ALL, "Feed & profile refreshed") { repo ->
            repo.refreshAll()
        }
    }

    fun selectGame(game: String) {
        _selectedGame.value = game
    }

    fun selectFeedFilter(filter: GlobalFeedFilter) {
        _feedFilter.value = filter
    }

    fun openPostComments(postId: String?) {
        _activeCommentPostId.value = postId
    }

    fun openVideoComments(videoId: String?) {
        _activeCommentVideoId.value = videoId
    }

    fun openChat(chatId: String?) {
        _activeChatId.value = chatId
    }

    fun openLiveRoom(roomId: String?) {
        val previous = _activeLiveRoomId.value
        if (previous != null && previous != roomId) {
            viewModelScope.launch { repository.adjustLiveViewerCount(previous, -1L) }
        }
        _activeLiveRoomId.value = roomId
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
        emailVerified: Boolean? = null,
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
                    coverPhotoUrl = coverPhotoUrl,
                    emailVerified = emailVerified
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

    fun markEmailVerified(email: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            beginAction(ACTION_VERIFY_EMAIL)
            try {
                val res = repository.markEmailVerified(email)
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
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            beginAction(ACTION_SAVE_PRIVACY)
            try {
                val res = repository.updatePrivacySettings(
                    privacyPosts, privacyFollow, privacyMessage, privacyFriends, privacyTag,
                    privacyContact, privacyBirthday, searchableByEmail, searchableByPhone, searchableByUsername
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
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            beginAction(ACTION_SAVE_NOTIFICATIONS)
            try {
                val res = repository.updateNotificationSettings(
                    notifLikes, notifComments, notifFollows, notifMessages, notifChallenges,
                    notifLive, notifFriendRequests, notifPush, notifSound, notifVibration, notifEmail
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
        autoPlayVideos: Boolean,
        showFewerAds: Boolean
    ) {
        launchMutation(ACTION_SAVE_APPEARANCE) { r ->
            r.updateAppearanceAndAdsSettings(
                themeMode, fontSize, language, dataSaver, autoPlayVideos, showFewerAds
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

    fun createStory(caption: String, accentStyle: String) =
        launchMutation(ACTION_CREATE_STORY, "Story posted!") { repo ->
            repo.createStory(caption, accentStyle)
        }

    fun createPost(
        content: String,
        category: String,
        mediaUrl: String = "",
        mediaType: String = "none"
    ) =
        launchMutation(ACTION_CREATE_POST, "Post published! +10 Coins") { repo ->
            repo.createPost(content, category, mediaUrl, mediaType)
        }

    fun toggleLikePost(postId: String) {
        val liked = postId in likedPostIds.value
        launchMutation("like_post_$postId") { repo -> repo.toggleLikePost(postId, liked) }
    }

    fun addPostComment(postId: String, text: String) =
        launchMutation("comment_post_$postId") { repo -> repo.addPostComment(postId, text) }

    fun sharePost(postId: String) =
        launchMutation("share_post_$postId") { repo -> repo.sharePost(postId) }

    fun toggleFollow(targetUserId: String, targetName: String) {
        val following = targetUserId in followingIds.value
        launchMutation("follow_$targetUserId") { repo -> repo.toggleFollowUser(targetUserId, targetName, following) }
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
        if (ACTION_CREATE_VIDEO in _loadingActions.value) return
        viewModelScope.launch {
            beginAction(ACTION_CREATE_VIDEO)
            try {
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
                        _statusBanner.value = "Reel posted! +15 Coins"
                        onDone(true)
                    },
                    onFailure = { error ->
                        _statusBanner.value = error.localizedMessage ?: "Failed to post reel"
                        onDone(false)
                    }
                )
            } finally {
                endAction(ACTION_CREATE_VIDEO)
            }
        }
    }

    fun toggleLikeVideo(videoId: String) {
        val liked = videoId in likedVideoIds.value
        launchMutation("like_video_$videoId") { repo -> repo.toggleLikeVideo(videoId, liked) }
    }

    fun addVideoComment(videoId: String, text: String) =
        launchMutation("comment_video_$videoId") { repo -> repo.addVideoComment(videoId, text) }

    fun shareVideo(videoId: String) =
        launchMutation("share_video_$videoId") { repo -> repo.shareVideo(videoId) }

    fun createGameChallenge(
        gameName: String,
        mode: String,
        note: String,
        stakeCoins: Long
    ) = launchMutation(ACTION_CREATE_CHALLENGE, "$mode created for $gameName!") { repo ->
        repo.createGameChallenge(gameName, mode, note, stakeCoins)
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

    fun sendChatMessage(chatId: String, text: String) =
        launchMutation(ACTION_SEND_CHAT) { repo -> repo.sendChatMessage(chatId, text) }

    fun setTyping(chatId: String, typing: Boolean) {
        viewModelScope.launch { repository.setTypingStatus(chatId, typing) }
    }

    fun claimDailyBonus() = launchMutation(ACTION_CLAIM_DAILY, "Claimed +25 Daily WeCoins!") { repo ->
        repo.claimDailyCoins()
    }

    fun upgradePlan(plan: SubscriptionPlan) = launchMutation("upgrade_${plan.code}", "Upgraded to ${plan.code}!") { repo ->
        repo.upgradeSubscription(plan)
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
