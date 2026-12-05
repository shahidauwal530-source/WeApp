package com.example.data

import com.example.data.remote.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

class WeAppRepository(
    private val userId: String,
    initialUser: PrivateUser? = null
) {
    private fun api(): WeAppApiService = ApiClient.service()

    private val _privateUser = MutableStateFlow(initialUser)
    private val _publicUsers = MutableStateFlow<List<PublicUser>>(emptyList())
    private val _stories = MutableStateFlow<List<Story>>(emptyList())
    private val _posts = MutableStateFlow<List<Post>>(emptyList())
    private val _likedPostIds = MutableStateFlow<Set<String>>(emptySet())
    private val _likedVideoIds = MutableStateFlow<Set<String>>(emptySet())
    private val _hiddenPostIds = MutableStateFlow<Set<String>>(emptySet())
    private val _followingIds = MutableStateFlow<Set<String>>(emptySet())
    private val _safetyList = MutableStateFlow<List<SafetyListEntry>>(emptyList())
    private val _notifications = MutableStateFlow<List<UserNotification>>(emptyList())
    private val _sessions = MutableStateFlow<List<LoginSession>>(emptyList())
    private val _videos = MutableStateFlow<List<VideoReel>>(emptyList())
    private val _challenges = MutableStateFlow<List<GameChallenge>>(emptyList())
    private val _chats = MutableStateFlow<List<ChatThread>>(emptyList())
    private val _marketplace = MutableStateFlow<List<MarketplaceListing>>(emptyList())
    private val _liveRooms = MutableStateFlow<List<LiveRoom>>(emptyList())
    private val _walletTransactions = MutableStateFlow<List<WalletTransaction>>(emptyList())

    private val detailRefreshSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    private val _isServerReachable = MutableStateFlow(true)
    val isServerReachable = _isServerReachable.asStateFlow()

    suspend fun refreshAll(): Result<Unit> {
        return try {
            coroutineScope {
                launch { _privateUser.value = api().getMe().user }
                launch { _publicUsers.value = api().getPublicUsers().users.filter { it.accountStatus != "deactivated" } }
                launch { _stories.value = api().getStories().stories }
                launch { _posts.value = api().getPosts().posts }
                launch {
                    val prefs = api().getFeedPreferences()
                    _likedPostIds.value = prefs.likedPostIds.toSet()
                    _likedVideoIds.value = prefs.likedVideoIds.toSet()
                    _hiddenPostIds.value = prefs.hiddenPostIds.toSet()
                    _followingIds.value = prefs.followingIds.toSet()
                }
                launch { _safetyList.value = api().getSafetyList().safetyList }
                launch { _notifications.value = api().getNotifications().notifications }
                launch { _sessions.value = api().getSessions().sessions }
                launch { _videos.value = api().getVideos().videos }
                launch { _challenges.value = api().getChallenges().challenges }
                launch { _chats.value = api().getChats().chats }
                launch { _marketplace.value = api().getMarketplace().listings }
                launch { _liveRooms.value = api().getLiveRooms().rooms }
                launch { _walletTransactions.value = api().getWalletTransactions().transactions }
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

    private suspend fun safeRefreshFeed() {
        runCatching {
            coroutineScope {
                launch { _privateUser.value = api().getMe().user }
                launch { _posts.value = api().getPosts().posts }
                launch { _stories.value = api().getStories().stories }
                launch {
                    val prefs = api().getFeedPreferences()
                    _likedPostIds.value = prefs.likedPostIds.toSet()
                    _likedVideoIds.value = prefs.likedVideoIds.toSet()
                    _hiddenPostIds.value = prefs.hiddenPostIds.toSet()
                    _followingIds.value = prefs.followingIds.toSet()
                }
            }
            _isServerReachable.value = true
        }
    }

    // --- Real-Time Observations ---

    fun observePrivateUser(requestedUserId: String): Flow<PrivateUser?> = flow {
        check(userId == requestedUserId) { "Refusing cross-user private profile read." }
        val needsInitialLoad = _privateUser.value == null
        if (needsInitialLoad) {
            val firstResult = refreshAll()
            firstResult.exceptionOrNull()?.let { throw it }
        }
        coroutineScope {
            val pollingJob = launch {
                if (!needsInitialLoad) {
                    refreshAll()
                }
                while (true) {
                    delay(12_000L)
                    runCatching {
                        _privateUser.value = api().getMe().user
                        _notifications.value = api().getNotifications().notifications
                        _chats.value = api().getChats().chats
                        _posts.value = api().getPosts().posts
                        _isServerReachable.value = true
                    }
                }
            }
            try {
                _privateUser.collect { emit(it) }
            } finally {
                pollingJob.cancel()
            }
        }
    }

    fun observePublicUsers(): Flow<List<PublicUser>> = _publicUsers.asStateFlow()

    fun observeStories(): Flow<List<Story>> = _stories.asStateFlow()

    fun observePosts(): Flow<List<Post>> = _posts.asStateFlow()

    fun observePostComments(postId: String): Flow<List<Comment>> = flow {
        val ticker = flow {
            while (true) {
                emit(Unit)
                delay(4_000L)
            }
        }
        merge(ticker, detailRefreshSignal).collect {
            val comments = api().getPostComments(postId).comments
            emit(comments)
        }
    }

    fun observeLikedPostIds(requestedUserId: String): Flow<Set<String>> = _likedPostIds.asStateFlow()

    fun observeHiddenPostIds(requestedUserId: String): Flow<Set<String>> = _hiddenPostIds.asStateFlow()

    fun observeFollowingIds(requestedUserId: String): Flow<Set<String>> = _followingIds.asStateFlow()

    fun observeSafetyList(requestedUserId: String): Flow<List<SafetyListEntry>> = _safetyList.asStateFlow()

    fun observeNotifications(requestedUserId: String): Flow<List<UserNotification>> = _notifications.asStateFlow()

    fun observeSessions(requestedUserId: String): Flow<List<LoginSession>> = _sessions.asStateFlow()

    fun observeVideos(): Flow<List<VideoReel>> = _videos.asStateFlow()

    fun observeVideoComments(videoId: String): Flow<List<Comment>> = flow {
        val ticker = flow {
            while (true) {
                emit(Unit)
                delay(4_000L)
            }
        }
        merge(ticker, detailRefreshSignal).collect {
            val comments = api().getVideoComments(videoId).comments
            emit(comments)
        }
    }

    fun observeLikedVideoIds(requestedUserId: String): Flow<Set<String>> = _likedVideoIds.asStateFlow()

    fun observeGameChallenges(): Flow<List<GameChallenge>> = _challenges.asStateFlow()

    fun observeChats(requestedUserId: String): Flow<List<ChatThread>> = _chats.asStateFlow()

    fun observeChatMessages(chatId: String, requestedUserId: String): Flow<List<ChatMessage>> = flow {
        val ticker = flow {
            while (true) {
                emit(Unit)
                delay(3_000L)
            }
        }
        merge(ticker, detailRefreshSignal).collect {
            val messages = api().getChatMessages(chatId).messages
            emit(messages)
        }
    }

    fun observeMarketplace(): Flow<List<MarketplaceListing>> = _marketplace.asStateFlow()

    fun observeLiveRooms(): Flow<List<LiveRoom>> = _liveRooms.asStateFlow()

    fun observeLiveMessages(roomId: String): Flow<List<LiveMessage>> = flow {
        val ticker = flow {
            while (true) {
                emit(Unit)
                delay(3_000L)
            }
        }
        merge(ticker, detailRefreshSignal).collect {
            val messages = api().getLiveMessages(roomId).messages
            emit(messages)
        }
    }

    fun observeWalletTransactions(requestedUserId: String): Flow<List<WalletTransaction>> = _walletTransactions.asStateFlow()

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
        coverPhotoUrl: String,
        emailVerified: Boolean? = null
    ): Result<Unit> = runApiMutation {
        val cleanName = displayName.trim().take(50)
        val cleanUsername = username.trim().lowercase().removePrefix("@").take(30)
        val cleanEmail = email.trim().lowercase().take(120)
        val cleanPhone = phone.trim().take(25)
        val cleanState = state.trim().ifBlank { country.defaultState }.take(60)
        val cleanCity = city.trim().ifBlank { country.defaultCity }.take(60)
        require(cleanName.isNotEmpty()) { "Full name is required" }
        require(cleanUsername.length >= 3) { "Username must be at least 3 characters" }
        require(cleanEmail.contains("@")) { "Valid email is required" }
        require(cleanPhone.length >= 7) { "Valid phone is required" }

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
                photoUrl = photoUrl.trim().take(500),
                coverPhotoUrl = coverPhotoUrl.trim().take(500),
                emailVerified = emailVerified
            )
        )
        res.user?.let { _privateUser.value = it }
        runCatching { _publicUsers.value = api().getPublicUsers().users.filter { it.accountStatus != "deactivated" } }
    }

    suspend fun markEmailVerified(email: String): Result<Unit> = runApiMutation {
        val cleanEmail = email.trim().lowercase().take(120)
        require(cleanEmail.contains("@")) { "Valid email is required" }
        val res = api().markEmailVerified(MarkEmailVerifiedRequest(email = cleanEmail))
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
        searchableByUsername: Boolean
    ): Result<Unit> = runApiMutation {
        val res = api().updatePrivacy(
            UpdatePrivacyRequest(
                privacyPosts = privacyPosts,
                privacyFollow = privacyFollow,
                privacyMessage = privacyMessage,
                privacyFriends = privacyFriends,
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
        notifEmail: Boolean
    ): Result<Unit> = runApiMutation {
        val res = api().updateNotifications(
            UpdateNotificationsRequest(
                notifLikes = notifLikes,
                notifComments = notifComments,
                notifFollows = notifFollows,
                notifMessages = notifMessages,
                notifChallenges = notifChallenges,
                notifLive = notifLive,
                notifFriendRequests = notifFriendRequests,
                notifPush = notifPush,
                notifSound = notifSound,
                notifVibration = notifVibration,
                notifEmail = notifEmail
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
        api().updatePassword(
            UpdatePasswordRequest(
                currentPassword = currentPassword,
                newPassword = newPassword,
                confirmPassword = confirmPassword
            )
        )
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
        api().revokeOtherSessions(ApiClient.currentDeviceKey())
        _sessions.value = api().getSessions().sessions
    }

    suspend fun deactivateAccount(): Result<Unit> = runApiMutation {
        api().deactivateAccount()
    }

    suspend fun deleteAccountData(): Result<Unit> = runApiMutation {
        api().deleteAccount()
    }

    suspend fun buildUserDataExportJson(): String {
        return api().exportUserData().use { it.string() }
    }

    // --- Safety, Blocking, Muting, Reporting & Notifications ---

    suspend fun setSafetyEntry(targetUserId: String, targetName: String, listType: String): Result<Unit> = runApiMutation {
        if (userId == targetUserId) return@runApiMutation
        val safeType = if (listType in listOf("blocked", "muted", "restricted")) listType else "blocked"
        api().setSafetyEntry(
            targetUserId = targetUserId,
            body = SafetyEntryRequest(
                targetName = targetName.trim().ifBlank { "WeApp User" }.take(50),
                listType = safeType
            )
        )
        _safetyList.value = api().getSafetyList().safetyList
    }

    suspend fun removeSafetyEntry(targetUserId: String): Result<Unit> = runApiMutation {
        api().removeSafetyEntry(targetUserId)
        _safetyList.value = api().getSafetyList().safetyList
    }

    suspend fun hidePost(postId: String): Result<Unit> = runApiMutation {
        api().hidePost(postId)
        _hiddenPostIds.value = _hiddenPostIds.value + postId
    }

    suspend fun submitReport(
        targetType: String,
        targetId: String,
        reason: String,
        details: String
    ): Result<Unit> = runApiMutation {
        val safeType = if (targetType in listOf("post", "user", "comment")) targetType else "post"
        val safeReason = if (reason in ReportReasons.all) reason else "Spam"
        api().submitReport(
            ContentReportRequest(
                targetType = safeType,
                targetId = targetId,
                reason = safeReason,
                details = details.trim().take(500)
            )
        )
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

    suspend fun upgradeSubscription(plan: SubscriptionPlan): Result<Unit> = runApiMutation {
        val res = api().upgradePlan(UpgradePlanRequest(plan.code))
        res.user?.let { _privateUser.value = it }
        runCatching {
            _walletTransactions.value = api().getWalletTransactions().transactions
            _notifications.value = api().getNotifications().notifications
        }
    }

    // --- Stories & Posts ---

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
        mediaType: String = "none"
    ): Result<Unit> = runApiMutation {
        val cleanContent = content.trim().take(1000)
        val cleanCat = category.trim().ifBlank { "Social" }.take(40)
        val cleanMediaUrl = mediaUrl.trim()
        val safeMediaType = if (cleanMediaUrl.isNotEmpty() && mediaType in listOf("image", "video")) mediaType else "none"
        require(cleanContent.isNotEmpty() || cleanMediaUrl.isNotEmpty()) { "Post content or media cannot be empty" }
        api().createPost(
            CreatePostRequest(
                content = cleanContent,
                category = cleanCat,
                mediaUrl = if (safeMediaType == "none") "" else cleanMediaUrl,
                mediaType = safeMediaType
            )
        ).post?.let { created ->
            _posts.value = listOf(created) + _posts.value.filterNot { it.id == created.id }
        }
        safeRefreshFeed()
        runCatching { _walletTransactions.value = api().getWalletTransactions().transactions }
    }

    suspend fun toggleLikePost(postId: String, currentlyLiked: Boolean): Result<Unit> = runApiMutation {
        val res = if (currentlyLiked) api().unlikePost(postId) else api().likePost(postId)
        _likedPostIds.value = if (res.liked) {
            _likedPostIds.value + postId
        } else {
            _likedPostIds.value - postId
        }
        _posts.value = api().getPosts().posts
    }

    suspend fun addPostComment(postId: String, text: String): Result<Unit> = runApiMutation {
        val cleanText = text.trim().take(400)
        require(cleanText.isNotEmpty()) { "Comment cannot be empty" }
        api().addPostComment(postId, CreateCommentRequest(cleanText))
        detailRefreshSignal.tryEmit(Unit)
        _posts.value = api().getPosts().posts
    }

    suspend fun sharePost(postId: String): Result<Unit> = runApiMutation {
        api().sharePost(postId)
        _posts.value = api().getPosts().posts
    }

    suspend fun toggleFollowUser(
        targetUserId: String,
        targetName: String,
        currentlyFollowing: Boolean
    ): Result<Unit> = runApiMutation {
        if (userId == targetUserId) return@runApiMutation
        if (currentlyFollowing) {
            api().unfollowUser(targetUserId)
            _followingIds.value = _followingIds.value - targetUserId
        } else {
            api().followUser(targetUserId, FollowUserRequest(targetName.take(50)))
            _followingIds.value = _followingIds.value + targetUserId
        }
        runCatching {
            _privateUser.value = api().getMe().user
            _publicUsers.value = api().getPublicUsers().users.filter { it.accountStatus != "deactivated" }
            _notifications.value = api().getNotifications().notifications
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
    ): Result<Unit> = runApiMutation {
        val cleanCaption = caption.trim().take(400)
        val cleanTitle = title.trim().ifBlank { cleanCaption.take(60).ifBlank { "WeApp Reel" } }.take(120)
        require(cleanTitle.isNotEmpty()) { "Reel caption or title required" }
        api().createVideo(
            CreateVideoRequest(
                title = cleanTitle,
                caption = cleanCaption,
                category = category.trim().ifBlank { "Trending" }.take(40),
                durationLabel = durationLabel.trim().ifBlank { "0:15" }.take(15),
                accentTheme = accentTheme.ifBlank { "purple_blue" }.take(30),
                videoUrl = videoUrl?.trim()?.takeIf { it.isNotEmpty() },
                musicId = musicId.trim().take(64),
                musicName = musicName.trim().take(120),
                filterType = filterType.trim().ifBlank { "normal" }.take(24),
                reelMode = reelMode.trim().ifBlank { "normal" }.take(20),
                sourceVideoId = sourceVideoId.trim().take(64),
                sourceVideoUrl = sourceVideoUrl.trim().take(1000),
                sourceAuthorName = sourceAuthorName.trim().take(80)
            )
        )
        _videos.value = api().getVideos().videos
        runCatching {
            _privateUser.value = api().getMe().user
            _walletTransactions.value = api().getWalletTransactions().transactions
        }
    }

    suspend fun toggleLikeVideo(videoId: String, currentlyLiked: Boolean): Result<Unit> = runApiMutation {
        if (currentlyLiked) {
            api().unlikeVideo(videoId)
            _likedVideoIds.value = _likedVideoIds.value - videoId
        } else {
            api().likeVideo(videoId)
            _likedVideoIds.value = _likedVideoIds.value + videoId
        }
        _videos.value = api().getVideos().videos
    }

    suspend fun addVideoComment(videoId: String, text: String): Result<Unit> = runApiMutation {
        val cleanText = text.trim().take(400)
        require(cleanText.isNotEmpty()) { "Comment cannot be empty" }
        api().addVideoComment(videoId, CreateCommentRequest(cleanText))
        detailRefreshSignal.tryEmit(Unit)
        _videos.value = api().getVideos().videos
    }

    suspend fun shareVideo(videoId: String): Result<Unit> = runApiMutation {
        api().shareVideo(videoId)
        _videos.value = api().getVideos().videos
    }

    // --- Gaming Arena ---

    suspend fun createGameChallenge(
        gameName: String,
        mode: String,
        note: String,
        stakeCoins: Long
    ): Result<Unit> = runApiMutation {
        val safeGame = if (gameName in SupportedGames.all) gameName else "Free Fire"
        val safeMode = if (mode in listOf("Challenge", "Find Team")) mode else "Challenge"
        val safeStake = stakeCoins.coerceIn(0L, 50000L)
        api().createChallenge(CreateChallengeRequest(safeGame, safeMode, note.trim().take(200), safeStake))
        _challenges.value = api().getChallenges().challenges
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

    suspend fun sendChatMessage(chatId: String, text: String): Result<Unit> = runApiMutation {
        val cleanText = text.trim().take(1000)
        require(cleanText.isNotEmpty()) { "Message cannot be empty" }
        api().sendChatMessage(chatId, SendMessageRequest(cleanText))
        detailRefreshSignal.tryEmit(Unit)
        runCatching { _chats.value = api().getChats().chats }
    }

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
}
