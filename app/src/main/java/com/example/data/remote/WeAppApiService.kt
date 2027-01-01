package com.example.data.remote

import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface WeAppApiService {

    @GET("api/health")
    suspend fun getHealth(): HealthResponse

    // --- Auth ---

    @GET("api/auth/check-username/{username}")
    suspend fun checkUsername(
        @Path("username") username: String,
        @Query("excludeUserId") excludeUserId: String? = null
    ): CheckUsernameResponse

    @POST("api/auth/register")
    suspend fun register(@Body body: RegisterRequest): AuthResponse

    @POST("api/auth/login")
    suspend fun login(@Body body: LoginRequest): AuthResponse

    @POST("api/auth/login/verify-2fa")
    suspend fun verifyTwoFactor(@Body body: VerifyTwoFactorRequest): AuthResponse

    @POST("api/auth/refresh")
    suspend fun refreshAuthToken(@Body body: RefreshTokenRequest): AuthResponse

    @POST("api/auth/logout")
    suspend fun logout(@Body body: LogoutRequest): OkResponse

    @POST("api/auth/google")
    suspend fun googleAuth(@Body body: GoogleAuthRequest): AuthResponse

    @POST("api/auth/send-phone-otp")
    suspend fun sendPhoneOtp(@Body body: SendPhoneOtpRequest): SendPhoneOtpResponse

    @POST("api/auth/verify-phone-otp")
    suspend fun verifyPhoneOtp(@Body body: VerifyPhoneOtpRequest): AuthResponse

    @POST("api/auth/sync-user")
    suspend fun syncFirebaseUser(
        @Header("Authorization") bearerFirebaseToken: String,
        @Body body: SyncUserRequest
    ): AuthResponse

    @GET("api/auth/me")
    suspend fun getMe(): UserResponse

    @POST("api/auth/verify-password")
    suspend fun verifyPassword(@Body body: VerifyPasswordRequest): VerifyPasswordResponse

    @PUT("api/auth/password")
    suspend fun updatePassword(@Body body: UpdatePasswordRequest): TokenActionResponse

    @POST("api/auth/send-email-otp")
    suspend fun sendEmailOtp(@Body body: SendEmailOtpRequest): SendEmailOtpResponse

    @POST("api/auth/verify-email-otp")
    suspend fun verifyEmailOtp(@Body body: VerifyEmailOtpRequest): VerifyEmailOtpResponse

    @POST("api/auth/forgot-password/reset")
    suspend fun forgotPasswordReset(@Body body: ForgotPasswordResetRequest): OkResponse

    // --- Users & Settings ---

    @GET("api/users/public")
    suspend fun getPublicUsers(): UsersPublicResponse

    @PUT("api/users/me")
    suspend fun updateAccountDetails(@Body body: UpdateAccountRequest): UserResponse

    @PUT("api/users/me/email-verified")
    suspend fun markEmailVerified(@Body body: MarkEmailVerifiedRequest): UserResponse

    @PUT("api/users/me/privacy")
    suspend fun updatePrivacy(@Body body: UpdatePrivacyRequest): UserResponse

    @PUT("api/users/me/notifications")
    suspend fun updateNotifications(@Body body: UpdateNotificationsRequest): UserResponse

    @PUT("api/users/me/security")
    suspend fun updateSecurity(@Body body: UpdateSecurityRequest): UserResponse

    @PUT("api/users/me/appearance")
    suspend fun updateAppearance(@Body body: UpdateAppearanceRequest): UserResponse

    @GET("api/users/me/sessions")
    suspend fun getSessions(): SessionsResponse

    @POST("api/users/me/sessions")
    suspend fun registerSession(@Body body: SessionRegisterRequest): OkResponse

    @DELETE("api/users/me/sessions/others")
    suspend fun revokeOtherSessions(@Query("deviceKey") deviceKey: String): TokenActionResponse

    @POST("api/users/me/deactivate")
    suspend fun deactivateAccount(): OkResponse

    @DELETE("api/users/me")
    suspend fun deleteAccount(): OkResponse

    @GET("api/users/me/export")
    suspend fun exportUserData(): ResponseBody

    @POST("api/users/{targetId}/follow")
    suspend fun followUser(
        @Path("targetId") targetId: String,
        @Body body: FollowUserRequest
    ): OkResponse

    @DELETE("api/users/{targetId}/follow")
    suspend fun unfollowUser(@Path("targetId") targetId: String): OkResponse

    @POST("api/users/{id}/block")
    suspend fun blockUser(
        @Path("id") userId: String,
        @Body body: BlockUserRequest = BlockUserRequest()
    ): BlockUserResponse

    @DELETE("api/users/{id}/block")
    suspend fun unblockUser(@Path("id") userId: String): BlockUserResponse

    // --- Friends ---

    @GET("api/friends/state")
    suspend fun getFriendsState(): FriendStateResponse

    @POST("api/friends/requests")
    suspend fun sendFriendRequest(@Body body: SendFriendRequestBody): FriendRequestActionResponse

    @DELETE("api/friends/requests/{targetUserId}")
    suspend fun cancelFriendRequest(@Path("targetUserId") targetUserId: String): OkResponse

    @POST("api/friends/requests/{requestId}/confirm")
    suspend fun confirmFriendRequest(@Path("requestId") requestId: String): FriendRequestActionResponse

    @POST("api/friends/requests/{requestId}/reject")
    suspend fun rejectFriendRequest(@Path("requestId") requestId: String): OkResponse

    @POST("api/friends/add")
    suspend fun addFriend(@Body body: SendFriendRequestBody): FriendQuickActionResponse

    @POST("api/friends/unfriend")
    suspend fun unfriendUser(@Body body: SendFriendRequestBody): FriendQuickActionResponse

    @GET("api/users/{userId}/profile")
    suspend fun getUserProfile(@Path("userId") userId: String): FriendProfileResponse

    @GET("api/users/{userId}/friends")
    suspend fun getUserFriends(@Path("userId") userId: String): UserFriendsListResponse

    // --- WhatsApp Status (24h Auto-Expire) ---

    @GET("api/status/feed")
    suspend fun getStatusFeed(): StatusFeedResponse

    @POST("api/status")
    suspend fun createStatus(@Body body: CreateStatusRequest): StatusSingleResponse

    @POST("api/status/{id}/view")
    suspend fun markStatusViewed(@Path("id") statusId: String): StatusSingleResponse

    @DELETE("api/status/{id}")
    suspend fun deleteStatus(@Path("id") statusId: String): OkResponse

    // --- Feed & Legacy Stories ---

    @GET("api/feed/stories")
    suspend fun getStories(): StoriesResponse

    @POST("api/feed/stories")
    suspend fun createStory(@Body body: CreateStoryRequest): StoryResponse

    @GET("api/feed/posts")
    suspend fun getPosts(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 10,
        @Query("markSeen") markSeen: Boolean? = null
    ): PostsResponse

    @GET("api/feed/new-counts")
    suspend fun getNewFeedCounts(
        @Query("since") since: Long? = null
    ): NewFeedCountsResponse

    @PATCH("api/feed/last-seen")
    suspend fun markFeedTabSeen(
        @Body body: MarkTabSeenRequest
    ): MarkTabSeenResponse

    @POST("api/feed/posts")
    suspend fun createPost(@Body body: CreatePostRequest): PostResponse

    @PUT("api/feed/posts/{postId}")
    suspend fun updatePost(
        @Path("postId") postId: String,
        @Body body: UpdatePostRequest
    ): PostResponse

    @DELETE("api/feed/posts/{postId}")
    suspend fun deletePost(@Path("postId") postId: String): OkResponse

    @POST("api/feed/posts/{postId}/save")
    suspend fun savePost(@Path("postId") postId: String): SavePostResponse

    @DELETE("api/feed/posts/{postId}/save")
    suspend fun unsavePost(@Path("postId") postId: String): SavePostResponse

    @GET("api/feed/saved")
    suspend fun getSavedPosts(): PostsResponse

    @POST("api/feed/posts/{postId}/like")
    suspend fun likePost(@Path("postId") postId: String): LikeResponse

    @DELETE("api/feed/posts/{postId}/like")
    suspend fun unlikePost(@Path("postId") postId: String): LikeResponse

    @GET("api/feed/posts/{postId}/comments")
    suspend fun getPostComments(@Path("postId") postId: String): CommentsResponse

    @POST("api/feed/posts/{postId}/comments")
    suspend fun addPostComment(
        @Path("postId") postId: String,
        @Body body: CreateCommentRequest
    ): CommentResponse

    @POST("api/feed/comments/{commentId}/like")
    suspend fun likeComment(@Path("commentId") commentId: String): LikeResponse

    @DELETE("api/feed/comments/{commentId}/like")
    suspend fun unlikeComment(@Path("commentId") commentId: String): LikeResponse

    @DELETE("api/feed/comments/{commentId}")
    suspend fun deleteComment(@Path("commentId") commentId: String): OkResponse

    @POST("api/feed/posts/{postId}/share")
    suspend fun sharePost(@Path("postId") postId: String): OkResponse

    @POST("api/feed/posts/{postId}/hide")
    suspend fun hidePost(@Path("postId") postId: String): OkResponse

    @GET("api/feed/me/preferences")
    suspend fun getFeedPreferences(): FeedPrefsResponse

    // --- Videos ---

    @GET("api/videos")
    suspend fun getVideos(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 10,
        @Query("markSeen") markSeen: Boolean? = null
    ): VideosResponse

    @POST("api/videos")
    suspend fun createVideo(@Body body: CreateVideoRequest): CreateVideoResponse

    @POST("api/videos/{videoId}/like")
    suspend fun likeVideo(@Path("videoId") videoId: String): OkResponse

    @DELETE("api/videos/{videoId}/like")
    suspend fun unlikeVideo(@Path("videoId") videoId: String): OkResponse

    @GET("api/videos/{videoId}/comments")
    suspend fun getVideoComments(@Path("videoId") videoId: String): CommentsResponse

    @POST("api/videos/{videoId}/comments")
    suspend fun addVideoComment(
        @Path("videoId") videoId: String,
        @Body body: CreateCommentRequest
    ): CommentResponse

    @POST("api/videos/{videoId}/share")
    suspend fun shareVideo(@Path("videoId") videoId: String): OkResponse

    // --- Unified Post / Reel / Comment / Message Actions ---

    @PATCH("api/posts/{id}")
    suspend fun editPost(
        @Path("id") postId: String,
        @Body body: UpdatePostRequest
    ): PostResponse

    @DELETE("api/posts/{id}")
    suspend fun softDeletePost(@Path("id") postId: String): OkResponse

    @POST("api/posts/{id}/save")
    suspend fun toggleSavePost(
        @Path("id") postId: String,
        @Body body: ToggleSaveRequest = ToggleSaveRequest()
    ): SavePostResponse

    @POST("api/posts/{id}/hide")
    suspend fun hidePostById(@Path("id") postId: String): OkResponse

    @POST("api/posts/{id}/report")
    suspend fun reportPost(
        @Path("id") postId: String,
        @Body body: ReportItemRequest
    ): OkResponse

    @GET("api/reels/for-you")
    suspend fun getReelsForYou(
        @Query("limit") limit: Int = 10,
        @Query("excludeIds") excludeIds: String? = null
    ): VideosResponse

    @POST("api/reels/{id}/interaction")
    suspend fun recordReelInteraction(
        @Path("id") reelId: String,
        @Body body: ReelInteractionRequest
    ): ReelInteractionResponse

    @GET("api/reels/saved")
    suspend fun getSavedReels(): VideosResponse

    @PATCH("api/reels/{id}")
    suspend fun editReel(
        @Path("id") reelId: String,
        @Body body: EditReelRequest
    ): VideoReelResponse

    @DELETE("api/reels/{id}")
    suspend fun deleteReel(@Path("id") reelId: String): OkResponse

    @POST("api/reels/{id}/save")
    suspend fun toggleSaveReel(
        @Path("id") reelId: String,
        @Body body: ToggleSaveRequest = ToggleSaveRequest()
    ): SavePostResponse

    @POST("api/reels/{id}/hide")
    suspend fun hideReel(@Path("id") reelId: String): OkResponse

    @POST("api/reels/{id}/report")
    suspend fun reportReel(
        @Path("id") reelId: String,
        @Body body: ReportItemRequest
    ): OkResponse

    @PATCH("api/comments/{id}")
    suspend fun editComment(
        @Path("id") commentId: String,
        @Body body: EditCommentRequest
    ): CommentResponse

    @DELETE("api/comments/{id}")
    suspend fun softDeleteComment(@Path("id") commentId: String): DeleteCommentResponse

    @POST("api/comments/{id}/react")
    suspend fun reactToComment(
        @Path("id") commentId: String,
        @Body body: ReactEmojiRequest
    ): CommentResponse

    @POST("api/comments/{id}/report")
    suspend fun reportComment(
        @Path("id") commentId: String,
        @Body body: ReportItemRequest
    ): OkResponse

    // --- Games ---

    @GET("api/games/challenges")
    suspend fun getChallenges(): ChallengesResponse

    @POST("api/games/challenges")
    suspend fun createChallenge(@Body body: CreateChallengeRequest): OkResponse

    @POST("api/games/challenges/{challengeId}/accept")
    suspend fun acceptChallenge(@Path("challengeId") challengeId: String): OkResponse

    @POST("api/games/challenges/{challengeId}/complete")
    suspend fun completeChallenge(@Path("challengeId") challengeId: String): OkResponse

    @POST("api/games/invite")
    suspend fun sendTeamInvite(@Body body: TeamInviteRequest): OkResponse

    @GET("api/games/leaderboard")
    suspend fun getLeaderboard(
        @Query("scope") scope: String = "friends",
        @Query("period") period: String = "week",
        @Query("game") game: String = "ALL"
    ): LeaderboardResponse

    @GET("api/games/matchmaking")
    suspend fun findMatchmakingOpponents(
        @Query("gameName") gameName: String = "ALL",
        @Query("waitSeconds") waitSeconds: Int = 0
    ): MatchmakingResponse

    @GET("api/games/find-team")
    suspend fun findTeamCandidates(
        @Query("gameName") gameName: String = "ALL"
    ): FindTeamResponse

    @GET("api/games/live-matches")
    suspend fun getLiveMatches(): LiveMatchesResponse

    // --- Chats ---

    @GET("api/chats")
    suspend fun getChats(): ChatsResponse

    @POST("api/chats/start")
    suspend fun startChat(@Body body: StartChatRequest): StartChatResponse

    @POST("api/chats/group")
    suspend fun createGroupChat(@Body body: CreateGroupChatRequest): StartChatResponse

    @GET("api/chats/{chatId}/messages")
    suspend fun getChatMessages(@Path("chatId") chatId: String): ChatMessagesResponse

    @POST("api/chats/{chatId}/messages")
    suspend fun sendChatMessage(
        @Path("chatId") chatId: String,
        @Body body: SendMessageRequest
    ): ChatMessageResponse

    @PATCH("api/messages/{id}")
    suspend fun editMessage(
        @Path("id") messageId: String,
        @Body body: EditMessageRequest
    ): ChatMessageResponse

    @DELETE("api/messages/{id}")
    suspend fun deleteMessageById(
        @Path("id") messageId: String,
        @Query("mode") mode: String = "me"
    ): ChatMessageResponse

    @POST("api/messages/{id}/forward")
    suspend fun forwardMessage(
        @Path("id") messageId: String,
        @Body body: ForwardMessageRequest
    ): ForwardMessageResponse

    @POST("api/messages/{id}/react")
    suspend fun reactToMessage(
        @Path("id") messageId: String,
        @Body body: ReactEmojiRequest
    ): ChatMessageResponse

    @POST("api/messages/{id}/pin")
    suspend fun pinMessage(
        @Path("id") messageId: String,
        @Body body: PinMessageRequest = PinMessageRequest()
    ): PinMessageResponse

    @POST("api/messages/{id}/star")
    suspend fun toggleStarMessage(
        @Path("id") messageId: String,
        @Body body: StarMessageRequest = StarMessageRequest()
    ): StarMessageResponse

    @POST("api/messages/{id}/report")
    suspend fun reportMessage(
        @Path("id") messageId: String,
        @Body body: ReportItemRequest
    ): OkResponse

    @POST("api/chats/{chatId}/messages/{messageId}/star")
    suspend fun starChatMessage(
        @Path("chatId") chatId: String,
        @Path("messageId") messageId: String
    ): StarMessageResponse

    @DELETE("api/chats/{chatId}/messages/{messageId}/star")
    suspend fun unstarChatMessage(
        @Path("chatId") chatId: String,
        @Path("messageId") messageId: String
    ): StarMessageResponse

    @DELETE("api/chats/{chatId}/messages/{messageId}")
    suspend fun deleteChatMessage(
        @Path("chatId") chatId: String,
        @Path("messageId") messageId: String,
        @Query("scope") scope: String = "me"
    ): OkResponse

    @POST("api/chats/{chatId}/typing")
    suspend fun setTypingStatus(
        @Path("chatId") chatId: String,
        @Body body: TypingStatusRequest
    ): OkResponse

    @PATCH("api/conversations/{id}/read")
    suspend fun markConversationRead(
        @Path("id") conversationId: String
    ): MarkReadResponse

    @PATCH("api/chats/{chatId}/mute")
    suspend fun setChatMuted(
        @Path("chatId") chatId: String,
        @Body body: MuteChatRequest
    ): OkResponse

    @PATCH("api/chats/{chatId}/archive")
    suspend fun setChatArchived(
        @Path("chatId") chatId: String,
        @Body body: ArchiveChatRequest
    ): ArchiveChatResponse

    @POST("api/chats/{chatId}/clear")
    suspend fun clearChatHistory(
        @Path("chatId") chatId: String
    ): MarkReadResponse

    // --- Marketplace ---

    @GET("api/marketplace")
    suspend fun getMarketplace(): MarketplaceResponse

    @POST("api/marketplace")
    suspend fun createListing(@Body body: CreateListingRequest): OkResponse

    @POST("api/marketplace/{itemId}/sold")
    suspend fun markListingSold(@Path("itemId") itemId: String): OkResponse

    // --- Live ---

    @GET("api/live")
    suspend fun getLiveRooms(): LiveRoomsResponse

    @POST("api/live")
    suspend fun createLiveRoom(@Body body: CreateLiveRoomRequest): LiveRoomResponse

    @POST("api/live/{roomId}/viewer")
    suspend fun adjustLiveViewer(
        @Path("roomId") roomId: String,
        @Body body: AdjustViewerRequest
    ): OkResponse

    @GET("api/live/{roomId}/messages")
    suspend fun getLiveMessages(@Path("roomId") roomId: String): LiveMessagesResponse

    @POST("api/live/{roomId}/messages")
    suspend fun sendLiveMessage(
        @Path("roomId") roomId: String,
        @Body body: SendMessageRequest
    ): OkResponse

    @POST("api/live/{roomId}/end")
    suspend fun endLiveRoom(@Path("roomId") roomId: String): OkResponse

    // --- Wallet ---

    @GET("api/wallet/transactions")
    suspend fun getWalletTransactions(): WalletTransactionsResponse

    @GET("api/wallet/withdrawals")
    suspend fun getWithdrawals(): WithdrawalsListResponse

    @POST("api/wallet/claim-daily")
    suspend fun claimDailyCoins(): UserResponse

    @POST("api/wallet/watch-video")
    suspend fun watchVideoReward(@Body body: WatchVideoRewardRequest): WatchVideoRewardResponse

    @POST("api/wallet/upgrade-plan")
    suspend fun upgradePlan(@Body body: UpgradePlanRequest): UserResponse

    @POST("api/payments/initialize")
    suspend fun initializePaystackPayment(@Body body: PaystackInitRequest): PaystackInitResponse

    @GET("api/payments/verify/{reference}")
    suspend fun verifyPaystackPayment(@Path("reference") reference: String): PaystackVerifyResponse

    @POST("api/wallet/withdraw")
    suspend fun withdrawCoins(@Body body: WithdrawRequest): WithdrawResponse

    // --- Sounds & Audius ---

    @GET("api/sounds/trending")
    suspend fun getTrendingSounds(): SoundsResponse

    @GET("api/sounds/search")
    suspend fun searchSounds(@Query("q") query: String): SoundsResponse

    @GET("api/sounds/for-you")
    suspend fun getForYouSounds(): SoundsResponse

    @GET("api/sounds/saved")
    suspend fun getSavedSounds(): SoundsResponse

    @POST("api/sounds/upload")
    suspend fun uploadCustomSound(@Body body: UploadSoundRequest): SoundActionResponse

    @POST("api/sounds/{id}/use")
    suspend fun useSound(
        @Path("id") soundId: String,
        @Body body: SoundActionRequest
    ): SoundActionResponse

    @POST("api/sounds/{id}/save")
    suspend fun toggleSaveSound(
        @Path("id") soundId: String,
        @Body body: SoundActionRequest
    ): SoundActionResponse

    // --- Safety & Notifications ---

    @GET("api/safety/list")
    suspend fun getSafetyList(): SafetyListResponse

    @PUT("api/safety/list/{targetUserId}")
    suspend fun setSafetyEntry(
        @Path("targetUserId") targetUserId: String,
        @Body body: SafetyEntryRequest
    ): OkResponse

    @DELETE("api/safety/list/{targetUserId}")
    suspend fun removeSafetyEntry(@Path("targetUserId") targetUserId: String): OkResponse

    @POST("api/safety/reports")
    suspend fun submitReport(@Body body: ContentReportRequest): OkResponse

    @GET("api/safety/notifications")
    suspend fun getNotifications(): NotificationsResponse

    @POST("api/safety/notifications/read-all")
    suspend fun markAllNotificationsRead(): OkResponse

    @PUT("api/safety/push-token")
    suspend fun registerPushToken(@Body body: RegisterPushTokenRequest): OkResponse

    @HTTP(method = "DELETE", path = "api/safety/push-token", hasBody = true)
    suspend fun removePushToken(@Body body: RegisterPushTokenRequest): OkResponse

    // --- Calls & WebRTC ---

    @GET("api/calls/ice-servers")
    suspend fun getCallIceServers(): IceServersResponse

    @POST("api/calls/invite")
    suspend fun sendCallInviteHttp(@Body body: CallInviteRequest): CallInviteResponse

    @POST("api/calls/reject")
    suspend fun rejectCallHttp(@Body body: CallRejectRequest): OkResponse

    @POST("api/calls/log")
    suspend fun saveCallLogHttp(@Body body: CallLogRequest): ChatMessageResponse

    // --- Media Upload ---

    @POST("api/upload/signature")
    suspend fun requestUploadSignature(@Body body: UploadSignatureRequest): UploadSignatureResponse

    @POST("api/upload/complete")
    suspend fun completeSignedUpload(@Body body: UploadCompleteRequest): UploadCompleteResponse

    @POST("api/upload")
    suspend fun uploadMedia(@Body body: UploadMediaRequest): UploadMediaResponse
}
