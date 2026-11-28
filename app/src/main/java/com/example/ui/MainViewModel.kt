package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val repository: WeAppRepository?,
    private val currentUserId: String,
    initialLocalProfile: PrivateUser? = null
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

    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting: StateFlow<Boolean> = _isSubmitting.asStateFlow()

    private fun <T> Flow<T>.toUiStateFlow(tagLabel: String): StateFlow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing $tagLabel", rootError)
                emit(UiState.Error(rootError.localizedMessage ?: "Unable to load $tagLabel"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private val localProfileFlow = MutableStateFlow(initialLocalProfile)

    val privateUserState: StateFlow<UiState<PrivateUser?>> =
        if (repository != null) {
            repository.observePrivateUser(currentUserId).toUiStateFlow("profile")
        } else {
            localProfileFlow.map<PrivateUser?, UiState<PrivateUser?>> { UiState.Success(it) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Success(initialLocalProfile))
        }

    val publicUsersState: StateFlow<UiState<List<PublicUser>>> =
        if (repository != null) repository.observePublicUsers().toUiStateFlow("creators")
        else MutableStateFlow(UiState.Success(emptyList()))

    val storiesState: StateFlow<UiState<List<Story>>> =
        if (repository != null) repository.observeStories().toUiStateFlow("stories")
        else MutableStateFlow(UiState.Success(emptyList()))

    val postsState: StateFlow<UiState<List<Post>>> =
        if (repository != null) repository.observePosts().toUiStateFlow("posts")
        else MutableStateFlow(UiState.Success(emptyList()))

    val likedPostIds: StateFlow<Set<String>> =
        if (repository != null) {
            repository.observeLikedPostIds(currentUserId)
                .catch { emit(emptySet()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())
        } else MutableStateFlow(emptySet())

    val hiddenPostIds: StateFlow<Set<String>> =
        if (repository != null) {
            repository.observeHiddenPostIds(currentUserId)
                .catch { emit(emptySet()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())
        } else MutableStateFlow(emptySet())

    val followingIds: StateFlow<Set<String>> =
        if (repository != null) {
            repository.observeFollowingIds(currentUserId)
                .catch { emit(emptySet()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())
        } else MutableStateFlow(emptySet())

    val safetyListState: StateFlow<List<SafetyListEntry>> =
        if (repository != null) {
            repository.observeSafetyList(currentUserId)
                .catch { emit(emptyList()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())
        } else MutableStateFlow(emptyList())

    val notificationsState: StateFlow<UiState<List<UserNotification>>> =
        if (repository != null) repository.observeNotifications(currentUserId).toUiStateFlow("notifications")
        else MutableStateFlow(UiState.Success(emptyList()))

    val sessionsState: StateFlow<UiState<List<LoginSession>>> =
        if (repository != null) repository.observeSessions(currentUserId).toUiStateFlow("sessions")
        else MutableStateFlow(UiState.Success(emptyList()))

    val videosState: StateFlow<UiState<List<VideoReel>>> =
        if (repository != null) repository.observeVideos().toUiStateFlow("videos")
        else MutableStateFlow(UiState.Success(emptyList()))

    val likedVideoIds: StateFlow<Set<String>> =
        if (repository != null) {
            repository.observeLikedVideoIds(currentUserId)
                .catch { emit(emptySet()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())
        } else MutableStateFlow(emptySet())

    val challengesState: StateFlow<UiState<List<GameChallenge>>> =
        if (repository != null) repository.observeGameChallenges().toUiStateFlow("challenges")
        else MutableStateFlow(UiState.Success(emptyList()))

    val chatsState: StateFlow<UiState<List<ChatThread>>> =
        if (repository != null) repository.observeChats(currentUserId).toUiStateFlow("chats")
        else MutableStateFlow(UiState.Success(emptyList()))

    val marketplaceState: StateFlow<UiState<List<MarketplaceListing>>> =
        if (repository != null) repository.observeMarketplace().toUiStateFlow("marketplace")
        else MutableStateFlow(UiState.Success(emptyList()))

    val liveRoomsState: StateFlow<UiState<List<LiveRoom>>> =
        if (repository != null) repository.observeLiveRooms().toUiStateFlow("live_rooms")
        else MutableStateFlow(UiState.Success(emptyList()))

    val walletTransactionsState: StateFlow<UiState<List<WalletTransaction>>> =
        if (repository != null) repository.observeWalletTransactions(currentUserId).toUiStateFlow("wallet")
        else MutableStateFlow(UiState.Success(emptyList()))

    val postComments: StateFlow<List<Comment>> = _activeCommentPostId
        .flatMapLatest { postId ->
            if (postId == null || repository == null) flowOf(emptyList())
            else repository.observePostComments(postId).catch { emit(emptyList()) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    val videoComments: StateFlow<List<Comment>> = _activeCommentVideoId
        .flatMapLatest { videoId ->
            if (videoId == null || repository == null) flowOf(emptyList())
            else repository.observeVideoComments(videoId).catch { emit(emptyList()) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    val activeChatMessages: StateFlow<List<ChatMessage>> = _activeChatId
        .flatMapLatest { chatId ->
            if (chatId == null || repository == null) flowOf(emptyList())
            else repository.observeChatMessages(chatId, currentUserId).catch { emit(emptyList()) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    val activeLiveMessages: StateFlow<List<LiveMessage>> = _activeLiveRoomId
        .flatMapLatest { roomId ->
            if (roomId == null || repository == null) flowOf(emptyList())
            else repository.observeLiveMessages(roomId).catch { emit(emptyList()) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun showMessage(message: String) {
        _statusBanner.value = message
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
        val repo = repository
        if (repo != null && previous != null && previous != roomId) {
            viewModelScope.launch { repo.adjustLiveViewerCount(previous, -1L) }
        }
        _activeLiveRoomId.value = roomId
        if (repo != null && roomId != null && roomId != previous) {
            viewModelScope.launch { repo.adjustLiveViewerCount(roomId, 1L) }
        }
    }

    private fun launchMutation(successMessage: String? = null, block: suspend (WeAppRepository) -> Result<Unit>) {
        val repo = repository
        if (repo == null) {
            _statusBanner.value = "Sign in with Google to sync cloud actions."
            return
        }
        viewModelScope.launch {
            _isSubmitting.value = true
            val result = block(repo)
            _isSubmitting.value = false
            result.fold(
                onSuccess = {
                    if (successMessage != null) _statusBanner.value = successMessage
                },
                onFailure = { error ->
                    _statusBanner.value = error.localizedMessage ?: "Action failed"
                }
            )
        }
    }

    suspend fun checkUsernameAvailable(username: String): Boolean =
        repository?.isUsernameAvailable(username) ?: true

    fun completeProfile(
        username: String,
        displayName: String,
        email: String,
        phone: String,
        country: CountryInfo,
        state: String = "",
        city: String,
        bio: String,
        dateOfBirth: String,
        gender: String,
        photoUrl: String,
        themeMode: String,
        language: String,
        passwordHash: String = "",
        passwordSalt: String = "",
        passwordLockEnabled: Boolean = false,
        emailVerified: Boolean = false,
        onError: (String) -> Unit = {}
    ) {
        val repo = repository ?: return
        viewModelScope.launch {
            _isSubmitting.value = true
            val result = repo.createUserProfile(
                username, displayName, email, phone, country, state, city, bio,
                dateOfBirth, gender, photoUrl, themeMode, language,
                passwordHash, passwordSalt, passwordLockEnabled, emailVerified
            )
            _isSubmitting.value = false
            result.fold(
                onSuccess = {
                    _statusBanner.value = "Welcome to WeApp! +100 Coins awarded"
                },
                onFailure = { error ->
                    val msg = error.localizedMessage ?: "Failed to create account"
                    _statusBanner.value = msg
                    onError(msg)
                }
            )
        }
    }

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
        val repo = repository ?: return
        viewModelScope.launch {
            _isSubmitting.value = true
            val res = repo.updateAccountDetails(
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
            _isSubmitting.value = false
            res.fold(
                onSuccess = {
                    _statusBanner.value = "Account settings saved"
                    onDone()
                },
                onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to save" }
            )
        }
    }

    fun markEmailVerified(email: String, onDone: () -> Unit = {}) {
        val repo = repository ?: return
        viewModelScope.launch {
            _isSubmitting.value = true
            val res = repo.markEmailVerified(email)
            _isSubmitting.value = false
            res.fold(
                onSuccess = {
                    _statusBanner.value = "Email verified & saved to your account!"
                    onDone()
                },
                onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to update verification status" }
            )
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
        searchableByUsername: Boolean
    ) = launchMutation("Privacy settings saved") { repo ->
        repo.updatePrivacySettings(
            privacyPosts, privacyFollow, privacyMessage, privacyFriends, privacyTag,
            privacyContact, privacyBirthday, searchableByEmail, searchableByPhone, searchableByUsername
        )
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
        notifEmail: Boolean
    ) = launchMutation("Notification preferences updated") { repo ->
        repo.updateNotificationSettings(
            notifLikes, notifComments, notifFollows, notifMessages, notifChallenges,
            notifLive, notifFriendRequests, notifPush, notifSound, notifVibration, notifEmail
        )
    }

    fun updateSecuritySettings(
        twoFactorEnabled: Boolean,
        loginAlertsEnabled: Boolean,
        passwordLockEnabled: Boolean = false
    ) = launchMutation("Security preferences updated") { repo ->
        repo.updateSecuritySettings(twoFactorEnabled, loginAlertsEnabled, passwordLockEnabled)
    }

    fun updateAccountPassword(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
        bypassCurrentCheck: Boolean = false,
        onDone: () -> Unit = {}
    ) {
        val repo = repository ?: return
        viewModelScope.launch {
            _isSubmitting.value = true
            val res = repo.updateAccountPassword(
                currentPassword = currentPassword,
                newPassword = newPassword,
                confirmPassword = confirmPassword,
                bypassCurrentCheck = bypassCurrentCheck
            )
            _isSubmitting.value = false
            res.fold(
                onSuccess = {
                    _statusBanner.value = "Password updated securely in database"
                    onDone()
                },
                onFailure = { e ->
                    _statusBanner.value = e.localizedMessage ?: "Failed to update password"
                }
            )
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
        val repo = repository ?: return
        viewModelScope.launch {
            repo.updateAppearanceAndAdsSettings(
                themeMode, fontSize, language, dataSaver, autoPlayVideos, showFewerAds
            )
        }
    }

    fun registerSession(city: String, countryName: String) {
        val repo = repository ?: return
        viewModelScope.launch { repo.registerCurrentSession(city, countryName) }
    }

    fun revokeOtherSessions() = launchMutation("Logged out of other active devices") { repo ->
        repo.revokeOtherSessions()
    }

    fun deactivateAccount(onDone: () -> Unit) {
        val repo = repository
        if (repo == null) {
            onDone()
            return
        }
        viewModelScope.launch {
            _isSubmitting.value = true
            val res = repo.deactivateAccount()
            _isSubmitting.value = false
            res.fold(
                onSuccess = {
                    _statusBanner.value = "Account deactivated temporarily"
                    onDone()
                },
                onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to deactivate" }
            )
        }
    }

    fun deleteAccountData(onDone: () -> Unit) {
        val repo = repository
        if (repo == null) {
            onDone()
            return
        }
        viewModelScope.launch {
            _isSubmitting.value = true
            val res = repo.deleteAccountData()
            _isSubmitting.value = false
            res.fold(
                onSuccess = {
                    _statusBanner.value = "Account data deleted permanently"
                    onDone()
                },
                onFailure = { e -> _statusBanner.value = e.localizedMessage ?: "Failed to delete account" }
            )
        }
    }

    fun exportUserData(user: PrivateUser, onExportReady: (String) -> Unit) {
        val repo = repository
        if (repo == null) {
            onExportReady("{}")
            return
        }
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                val json = repo.buildUserDataExportJson(user)
                _isSubmitting.value = false
                onExportReady(json)
            } catch (e: Exception) {
                _isSubmitting.value = false
                _statusBanner.value = e.localizedMessage ?: "Export failed"
            }
        }
    }

    fun setSafetyEntry(targetUserId: String, targetName: String, listType: String) =
        launchMutation("Updated $listType list for $targetName") { repo ->
            repo.setSafetyEntry(targetUserId, targetName, listType)
        }

    fun removeSafetyEntry(targetUserId: String, targetName: String) =
        launchMutation("Removed $targetName from safety list") { repo ->
            repo.removeSafetyEntry(targetUserId)
        }

    fun hidePost(postId: String) = launchMutation("Post hidden from your feed") { repo ->
        repo.hidePost(postId)
    }

    fun submitReport(targetType: String, targetId: String, reason: String, details: String) =
        launchMutation("Report submitted ($reason). Thank you for keeping WeApp safe.") { repo ->
            repo.submitReport(targetType, targetId, reason, details)
        }

    fun markAllNotificationsRead() {
        val repo = repository ?: return
        viewModelScope.launch { repo.markAllNotificationsRead() }
    }

    fun createStory(user: PrivateUser, caption: String, accentStyle: String) =
        launchMutation("Story posted!") { repo ->
            repo.createStory(user, caption, accentStyle)
        }

    fun createPost(user: PrivateUser, content: String, category: String) =
        launchMutation("Post published! +10 Coins") { repo ->
            repo.createPost(user, content, category)
        }

    fun toggleLikePost(postId: String) {
        val liked = postId in likedPostIds.value
        launchMutation { repo -> repo.toggleLikePost(postId, liked) }
    }

    fun addPostComment(postId: String, authorName: String, text: String) =
        launchMutation { repo -> repo.addPostComment(postId, authorName, text) }

    fun sharePost(postId: String) =
        launchMutation { repo -> repo.sharePost(postId) }

    fun toggleFollow(targetUserId: String, targetName: String) {
        val following = targetUserId in followingIds.value
        launchMutation { repo -> repo.toggleFollowUser(targetUserId, targetName, following) }
    }

    fun createVideoReel(
        user: PrivateUser,
        title: String,
        caption: String,
        category: String,
        durationLabel: String,
        accentTheme: String
    ) = launchMutation("Reel uploaded! +15 Coins") { repo ->
        repo.createVideoReel(user, title, caption, category, durationLabel, accentTheme)
    }

    fun toggleLikeVideo(videoId: String) {
        val liked = videoId in likedVideoIds.value
        launchMutation { repo -> repo.toggleLikeVideo(videoId, liked) }
    }

    fun addVideoComment(videoId: String, authorName: String, text: String) =
        launchMutation { repo -> repo.addVideoComment(videoId, authorName, text) }

    fun shareVideo(videoId: String) =
        launchMutation { repo -> repo.shareVideo(videoId) }

    fun createGameChallenge(
        user: PrivateUser,
        gameName: String,
        mode: String,
        note: String,
        stakeCoins: Long
    ) = launchMutation("$mode created for $gameName!") { repo ->
        repo.createGameChallenge(user, gameName, mode, note, stakeCoins)
    }

    fun acceptChallenge(challengeId: String, myName: String) =
        launchMutation("Challenge accepted!") { repo ->
            repo.acceptGameChallenge(challengeId, myName)
        }

    fun completeChallenge(challengeId: String) =
        launchMutation("Match completed! +50 Coins & +25 Rank Points") { repo ->
            repo.completeGameChallenge(challengeId)
        }

    fun startChatWith(myName: String, peerId: String, peerName: String, onReady: (String) -> Unit) {
        val repo = repository ?: return
        viewModelScope.launch {
            _isSubmitting.value = true
            val res = repo.startOrGetChat(myName, peerId, peerName)
            _isSubmitting.value = false
            res.fold(
                onSuccess = { chatId ->
                    _activeChatId.value = chatId
                    onReady(chatId)
                },
                onFailure = { err ->
                    _statusBanner.value = err.localizedMessage ?: "Unable to start chat"
                }
            )
        }
    }

    fun sendChatMessage(chatId: String, participantIds: List<String>, senderName: String, text: String) =
        launchMutation { repo -> repo.sendChatMessage(chatId, participantIds, senderName, text) }

    fun setTyping(chatId: String, typing: Boolean) {
        val repo = repository ?: return
        viewModelScope.launch { repo.setTypingStatus(chatId, typing) }
    }

    fun claimDailyBonus() = launchMutation("Claimed +25 Daily WeCoins!") { repo ->
        repo.claimDailyCoins()
    }

    fun upgradePlan(plan: SubscriptionPlan) = launchMutation("Upgraded to ${plan.code}!") { repo ->
        repo.upgradeSubscription(plan)
    }

    fun createListing(
        user: PrivateUser,
        title: String,
        description: String,
        category: String,
        priceNgn: Long
    ) = launchMutation("Item listed on Marketplace!") { repo ->
        repo.createMarketplaceListing(user, title, description, category, priceNgn)
    }

    fun markListingSold(itemId: String) = launchMutation("Marked as sold!") { repo ->
        repo.markListingSold(itemId)
    }

    fun createAndJoinLiveRoom(user: PrivateUser, title: String, topic: String) {
        val repo = repository ?: return
        viewModelScope.launch {
            _isSubmitting.value = true
            val res = repo.createLiveRoom(user, title, topic)
            _isSubmitting.value = false
            res.fold(
                onSuccess = { roomId -> _activeLiveRoomId.value = roomId },
                onFailure = { err -> _statusBanner.value = err.localizedMessage ?: "Failed to go live" }
            )
        }
    }

    fun sendLiveMessage(roomId: String, senderName: String, text: String) =
        launchMutation { repo -> repo.sendLiveMessage(roomId, senderName, text) }

    fun endLiveRoom(roomId: String) = launchMutation("Live stream ended") { repo ->
        _activeLiveRoomId.value = null
        repo.endLiveRoom(roomId)
    }

    private companion object {
        const val TAG = "MainViewModel"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
