package com.example.data.remote

import androidx.annotation.Keep
import com.example.data.ChatMessage
import com.example.data.ChatThread
import com.example.data.Comment
import com.example.data.GameChallenge
import com.example.data.LiveMessage
import com.example.data.LiveRoom
import com.example.data.LoginSession
import com.example.data.MarketplaceListing
import com.example.data.Post
import com.example.data.PrivateUser
import com.example.data.PublicUser
import com.example.data.ReactionItem
import com.example.data.SafetyListEntry
import com.example.data.SoundTrack
import com.example.data.StatusItem
import com.example.data.Story
import com.example.data.UserNotification
import com.example.data.VideoReel
import com.example.data.WalletTransaction
import com.example.data.WithdrawRecord

@Keep
data class ApiErrorEnvelope(
    val error: String? = null,
    val cooldownRemainingSeconds: Int? = null,
    val valid: Boolean? = null
)

@Keep
data class HealthResponse(
    val ok: Boolean = false,
    val server: String = "",
    val service: String = "",
    val database: String = "disconnected",
    val timestampMillis: Long = 0L
)

@Keep
data class CheckUsernameResponse(val available: Boolean = false)

@Keep
data class AuthResponse(
    val token: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresIn: Long = 0L,
    val refreshExpiresIn: Long = 0L,
    val firebaseCustomToken: String = "",
    val user: PrivateUser? = null,
    val isNewUser: Boolean = false,
    val requiresTwoFactor: Boolean = false,
    val challengeToken: String = "",
    val twoFactorEmailMasked: String = "",
    val userId: String = ""
) {
    fun resolvedAccessToken(): String = accessToken.ifBlank { token }
}

@Keep
data class SendPhoneOtpResponse(
    val sent: Boolean = false,
    val cooldownSeconds: Int = 60,
    val expiresMinutes: Int = 5
)

@Keep
data class UserResponse(val user: PrivateUser? = null)

@Keep
data class OkResponse(val ok: Boolean = false)

@Keep
data class CreateVideoResponse(
    val ok: Boolean = false,
    val video: com.example.data.VideoReel? = null,
    val deduplicated: Boolean = false
)

@Keep
data class TokenActionResponse(
    val ok: Boolean = false,
    val token: String = "",
    val accessToken: String = "",
    val refreshToken: String = ""
) {
    fun resolvedAccessToken(): String = accessToken.ifBlank { token }
}

@Keep
data class VerifyPasswordResponse(val valid: Boolean = false)

@Keep
data class SendEmailOtpResponse(
    val sent: Boolean = false,
    val cooldownSeconds: Int = 60,
    val expiresMinutes: Int = 10
)

@Keep
data class VerifyEmailOtpResponse(
    val verified: Boolean = false,
    val email: String = "",
    val verificationProof: String = ""
)

@Keep
data class UsersPublicResponse(val users: List<PublicUser> = emptyList())

@Keep
data class StoriesResponse(val stories: List<Story> = emptyList())

@Keep
data class StoryResponse(val story: Story? = null)

@Keep
data class StatusFeedResponse(val statuses: List<StatusItem> = emptyList())

@Keep
data class StatusSingleResponse(
    val ok: Boolean = false,
    val viewsCount: Int = 0,
    val status: StatusItem? = null
)

@Keep
data class PaystackInitResponse(
    val authorizationUrl: String = "",
    val reference: String = "",
    val plan: String = "PRO",
    val amountNgn: Long = 1500L,
    val bonusCoins: Long = 300L
)

@Keep
data class PaystackVerifyResponse(
    val verified: Boolean = false,
    val status: String = "pending",
    val user: PrivateUser? = null
)

@Keep
data class SoundsResponse(val sounds: List<SoundTrack> = emptyList())

@Keep
data class SoundActionResponse(
    val ok: Boolean = false,
    val saved: Boolean = false,
    val sound: SoundTrack? = null
)

@Keep
data class FriendProfileResponse(
    val user: PublicUser? = null,
    val friendsCount: Int = 0,
    val previewFriends: List<PublicUser> = emptyList(),
    val friendshipStatus: String = "none",
    val pendingRequestId: String = "",
    val canSeeFriendsOnlyPosts: Boolean = false,
    val canSeeFriendsList: Boolean = true,
    val canMessage: Boolean = true,
    val canFollow: Boolean = true,
    val hiddenFriendsOnlyCount: Int = 0,
    val posts: List<Post> = emptyList(),
    val photos: List<String> = emptyList()
)

@Keep
data class UserFriendsListResponse(val friends: List<PublicUser> = emptyList())

@Keep
data class FriendQuickActionResponse(
    val ok: Boolean = false,
    val alreadyFriends: Boolean = false,
    val status: String = "none"
)

@Keep
data class PostsResponse(
    val posts: List<Post> = emptyList(),
    val page: Int = 1,
    val limit: Int = 10,
    val hasMore: Boolean = false
)

@Keep
data class PostResponse(val post: Post? = null)

@Keep
data class LikeResponse(val liked: Boolean = false)

@Keep
data class SavePostResponse(
    val ok: Boolean = false,
    val saved: Boolean = false,
    val savedBy: List<String> = emptyList()
)

@Keep
data class StarMessageResponse(
    val ok: Boolean = false,
    val starred: Boolean = false,
    val starredBy: List<String> = emptyList()
)

@Keep
data class CommentsResponse(val comments: List<Comment> = emptyList())

@Keep
data class CommentResponse(
    val ok: Boolean = false,
    val comment: Comment? = null,
    val reactions: List<ReactionItem> = emptyList()
)

@Keep
data class DeleteCommentResponse(
    val ok: Boolean = false,
    val commentId: String = "",
    val commentsCount: Long = 0L
)

@Keep
data class VideosResponse(
    val videos: List<VideoReel> = emptyList(),
    val page: Int = 1,
    val limit: Int = 10,
    val hasMore: Boolean = false
)

@Keep
data class NewFeedCountsResponse(
    val newPosts: Int = 0,
    val newReels: Int = 0
)

@Keep
data class MarkTabSeenRequest(
    val tab: String
)

@Keep
data class MarkTabSeenResponse(
    val ok: Boolean = false,
    val lastSeenHomeAt: Long? = null,
    val lastSeenVideoAt: Long? = null
)

@Keep
data class VideoReelResponse(
    val ok: Boolean = false,
    val video: VideoReel? = null
)

@Keep
data class ChallengesResponse(val challenges: List<GameChallenge> = emptyList())

@Keep
data class ChatsResponse(
    val chats: List<ChatThread> = emptyList(),
    val totalUnreadCount: Int = 0
)

@Keep
data class MarkReadResponse(
    val ok: Boolean = false,
    val conversationId: String = "",
    val chatId: String = "",
    val unreadCount: Int = 0,
    val totalUnreadCount: Int = 0,
    val lastReadAt: Long = 0L
)

@Keep
data class MuteChatRequest(val muted: Boolean)

@Keep
data class ArchiveChatRequest(val archived: Boolean)

@Keep
data class ArchiveChatResponse(
    val ok: Boolean = false,
    val chatId: String = "",
    val isArchived: Boolean = false,
    val totalUnreadCount: Int = 0
)

@Keep
data class StartChatResponse(
    val chatId: String = "",
    val chat: ChatThread? = null
)

@Keep
data class ChatMessagesResponse(val messages: List<ChatMessage> = emptyList())

@Keep
data class ChatMessageResponse(
    val ok: Boolean = false,
    val mode: String = "",
    val message: ChatMessage? = null,
    val reactions: List<ReactionItem> = emptyList()
)

@Keep
data class ForwardMessageResponse(
    val ok: Boolean = false,
    val forwardedCount: Int = 0,
    val messages: List<ChatMessage> = emptyList()
)

@Keep
data class PinMessageResponse(
    val ok: Boolean = false,
    val pinned: Boolean = false,
    val pinnedMessageId: String = "",
    val pinnedMessageText: String = "",
    val pinnedMessageSender: String = ""
)

@Keep
data class BlockUserResponse(
    val ok: Boolean = false,
    val blocked: Boolean = false,
    val targetUserId: String = ""
)

@Keep
data class MarketplaceResponse(val listings: List<MarketplaceListing> = emptyList())

@Keep
data class LiveRoomsResponse(val rooms: List<LiveRoom> = emptyList())

@Keep
data class LiveRoomResponse(val room: LiveRoom? = null)

@Keep
data class LiveMessagesResponse(val messages: List<LiveMessage> = emptyList())

@Keep
data class WalletTransactionsResponse(val transactions: List<WalletTransaction> = emptyList())

@Keep
data class WithdrawalsListResponse(val withdrawals: List<WithdrawRecord> = emptyList())

@Keep
data class WithdrawResponse(
    val user: PrivateUser? = null,
    val withdraw: WithdrawRecord? = null,
    val idempotentReplay: Boolean = false
)

@Keep
data class WatchVideoRewardResponse(
    val user: PrivateUser? = null,
    val awardedCoins: Long = 0L
)

@Keep
data class SafetyListResponse(val safetyList: List<SafetyListEntry> = emptyList())

@Keep
data class NotificationsResponse(val notifications: List<UserNotification> = emptyList())

@Keep
data class SessionsResponse(val sessions: List<LoginSession> = emptyList())

@Keep
data class FeedPrefsResponse(
    val likedPostIds: List<String> = emptyList(),
    val likedVideoIds: List<String> = emptyList(),
    val likedCommentIds: List<String> = emptyList(),
    val hiddenPostIds: List<String> = emptyList(),
    val savedPostIds: List<String> = emptyList(),
    val savedReelIds: List<String> = emptyList(),
    val followingIds: List<String> = emptyList()
)

@Keep
data class BackendFriendRequestDto(
    val id: String = "",
    val senderId: String = "",
    val receiverId: String = "",
    val status: String = "pending",
    val senderName: String = "",
    val senderPhotoUrl: String = "",
    val mutualFriendsCount: Int = 0,
    val createdAt: Long? = null,
    val updatedAt: Long? = null
)

@Keep
data class FriendStateResponse(
    val confirmedFriendIds: List<String> = emptyList(),
    val incomingRequests: List<BackendFriendRequestDto> = emptyList(),
    val outgoingRequestUserIds: List<String> = emptyList(),
    val mutualCountsByUser: Map<String, Int> = emptyMap()
)

@Keep
data class FriendRequestActionResponse(
    val ok: Boolean = false,
    val alreadyFriends: Boolean = false,
    val request: BackendFriendRequestDto? = null
)

@Keep
data class UploadMediaResponse(
    val ok: Boolean = false,
    val fileName: String = "",
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val secureUrl: String = ""
)

// --- Request Bodies ---

@Keep
data class RegisterRequest(
    val username: String,
    val displayName: String,
    val email: String,
    val phone: String,
    val password: String,
    val countryCode: String,
    val countryName: String,
    val countryFlag: String,
    val state: String,
    val city: String,
    val currencyCode: String,
    val bio: String,
    val dateOfBirth: String,
    val gender: String,
    val photoUrl: String,
    val themeMode: String,
    val language: String,
    val passwordLockEnabled: Boolean,
    val deviceName: String,
    val deviceKey: String,
    val firebaseIdToken: String = ""
)

@Keep
data class LoginRequest(
    val identifier: String,
    val phone: String,
    val password: String,
    val deviceName: String,
    val deviceKey: String,
    val firebaseIdToken: String = ""
)

@Keep
data class VerifyTwoFactorRequest(
    val challengeToken: String,
    val code: String,
    val deviceName: String,
    val deviceKey: String
)

@Keep
data class LogoutRequest(
    val deviceKey: String,
    val allDevices: Boolean = false,
    val fcmToken: String = "",
    val refreshToken: String = ""
)

@Keep
data class RefreshTokenRequest(
    val refreshToken: String,
    val deviceKey: String = ""
)

@Keep
data class GoogleAuthRequest(
    val idToken: String,
    val firebaseIdToken: String = "",
    val countryCode: String,
    val countryName: String,
    val countryFlag: String,
    val state: String,
    val city: String,
    val currencyCode: String,
    val language: String,
    val deviceName: String,
    val deviceKey: String
)

@Keep
data class SyncUserRequest(
    val name: String = "",
    val displayName: String = "",
    val username: String = "",
    val photoUrl: String = "",
    val country: String = "",
    val countryName: String = "",
    val countryCode: String = "",
    val countryFlag: String = "",
    val city: String = "",
    val language: String = "en",
    val currency: String = "",
    val currencyCode: String = "",
    val fcmToken: String = ""
)

@Keep
data class SendPhoneOtpRequest(
    val phone: String
)

@Keep
data class VerifyPhoneOtpRequest(
    val phone: String,
    val code: String = "",
    val firebaseIdToken: String = "",
    val displayName: String = "",
    val countryCode: String,
    val countryName: String,
    val countryFlag: String,
    val state: String,
    val city: String,
    val currencyCode: String,
    val language: String,
    val deviceName: String,
    val deviceKey: String
)

@Keep
data class VerifyPasswordRequest(val password: String)

@Keep
data class UpdatePasswordRequest(
    val currentPassword: String,
    val newPassword: String,
    val confirmPassword: String
)

@Keep
data class SendEmailOtpRequest(
    val email: String,
    val purpose: String = "verify_email",
    val language: String = "en",
    val challengeToken: String = ""
)

@Keep
data class VerifyEmailOtpRequest(
    val email: String,
    val code: String
)

@Keep
data class ForgotPasswordResetRequest(
    val email: String,
    val code: String,
    val newPassword: String,
    val confirmPassword: String
)

@Keep
data class UpdateAccountRequest(
    val displayName: String,
    val username: String,
    val email: String,
    val phone: String,
    val dateOfBirth: String,
    val gender: String,
    val countryCode: String,
    val countryName: String,
    val countryFlag: String,
    val currencyCode: String,
    val state: String,
    val city: String,
    val bio: String,
    val website: String,
    val work: String,
    val education: String,
    val relationshipStatus: String,
    val photoUrl: String,
    val coverPhotoUrl: String
)

@Keep
data class MarkEmailVerifiedRequest(
    val email: String,
    val verificationProof: String = "",
    val code: String = ""
)

@Keep
data class UpdatePrivacyRequest(
    val privacyPosts: String,
    val privacyReels: String = "Everyone",
    val privacyStatus: String = "Everyone",
    val privacyFollow: String,
    val privacyMessage: String,
    val privacyFriends: String,
    val privacyLastSeen: String = "Everyone",
    val privacyLeaderboard: String = "Everyone",
    val privacyProfileInfo: String = "Everyone",
    val privacyTag: String,
    val privacyContact: String,
    val privacyBirthday: String,
    val searchableByEmail: Boolean,
    val searchableByPhone: Boolean,
    val searchableByUsername: Boolean
)

@Keep
data class UpdateNotificationsRequest(
    val notifLikes: Boolean,
    val notifComments: Boolean,
    val notifFollows: Boolean,
    val notifMessages: Boolean,
    val notifGroupMessages: Boolean = true,
    val notifChallenges: Boolean,
    val notifLive: Boolean,
    val notifFriendRequests: Boolean,
    val notifPush: Boolean,
    val notifSound: Boolean,
    val notifVibration: Boolean,
    val notifEmail: Boolean,
    val notifFollowingPosts: Boolean = false
)

@Keep
data class UpdateSecurityRequest(
    val twoFactorEnabled: Boolean,
    val loginAlertsEnabled: Boolean,
    val passwordLockEnabled: Boolean
)

@Keep
data class UpdateAppearanceRequest(
    val themeMode: String,
    val fontSize: String,
    val language: String,
    val dataSaver: Boolean,
    val batterySaver: Boolean = false,
    val autoPlayVideos: Boolean,
    val showFewerAds: Boolean
)

@Keep
data class RegisterPushTokenRequest(val fcmToken: String)

@Keep
data class SessionRegisterRequest(
    val deviceName: String,
    val deviceKey: String,
    val city: String,
    val countryName: String
)

@Keep
data class FollowUserRequest(val targetName: String)

@Keep
data class CreateStoryRequest(val caption: String, val accentStyle: String)

@Keep
data class CreateStatusRequest(
    val mediaType: String = "text", // image | video | text
    val mediaUrl: String = "",
    val thumbnailUrl: String = "",
    val clientStatusId: String = "",
    val text: String = "",
    val backgroundColor: String = "#7C3AED"
)

@Keep
data class CreatePostRequest(
    val content: String,
    val category: String,
    val mediaUrl: String = "",
    val thumbnailUrl: String = "",
    val clientPostId: String = "",
    val mediaType: String = "none",
    val privacy: String = "Public"
)

@Keep
data class UpdatePostRequest(val content: String)

@Keep
data class EditReelRequest(
    val caption: String,
    val title: String = ""
)

@Keep
data class CreateCommentRequest(
    val text: String,
    val replyToCommentId: String = "",
    val replyToAuthorName: String = "",
    val clientCommentId: String = ""
)

@Keep
data class EditCommentRequest(val text: String)

@Keep
data class EditMessageRequest(val text: String)

@Keep
data class ReactEmojiRequest(val emoji: String)

@Keep
data class PinMessageRequest(val pinned: Boolean? = null)

@Keep
data class StarMessageRequest(val starred: Boolean? = null)

@Keep
data class ToggleSaveRequest(val saved: Boolean? = null)

@Keep
data class ForwardMessageRequest(
    val targetChatIds: List<String> = emptyList(),
    val targetUserIds: List<String> = emptyList()
)

@Keep
data class ReportItemRequest(
    val reason: String,
    val details: String = ""
)

@Keep
data class BlockUserRequest(
    val targetName: String = ""
)

@Keep
data class CreateVideoRequest(
    val title: String,
    val caption: String,
    val category: String,
    val durationLabel: String,
    val accentTheme: String,
    val videoUrl: String? = null,
    val thumbnailUrl: String = "",
    val clientReelId: String = "",
    val musicId: String = "",
    val musicName: String = "",
    val filterType: String = "normal",
    val reelMode: String = "normal",
    val sourceVideoId: String = "",
    val sourceVideoUrl: String = "",
    val sourceAuthorName: String = "",
    val allowDownload: Boolean = true
)

@Keep
data class CreateChallengeRequest(
    val gameName: String,
    val mode: String,
    val note: String,
    val stakeCoins: Long,
    val opponentId: String? = null
)

@Keep
data class TeamInviteRequest(
    val targetUserId: String,
    val gameName: String
)

@Keep
data class StartChatRequest(val peerId: String, val peerName: String)

@Keep
data class CreateGroupChatRequest(
    val groupName: String,
    val participantIds: List<String>
)

@Keep
data class SendMessageRequest(
    val text: String,
    val messageType: String = "text", // text | audio | image | video | document
    val mediaUrl: String = "",
    val fileName: String = "",
    val mimeType: String = "",
    val audioDurationSec: Int = 0,
    val waveform: List<Int> = emptyList(),
    val replyToMessageId: String = "",
    val replyToSenderName: String = "",
    val replyToText: String = "",
    val clientMessageId: String = ""
)

@Keep
data class TypingStatusRequest(val typing: Boolean)

@Keep
data class CreateListingRequest(
    val title: String,
    val description: String,
    val category: String,
    val priceNgn: Long
)

@Keep
data class CreateLiveRoomRequest(val title: String, val topic: String)

@Keep
data class AdjustViewerRequest(val delta: Int)

@Keep
data class UpgradePlanRequest(
    val plan: String,
    val paystackReference: String = ""
)

@Keep
data class PaystackInitRequest(val plan: String)

@Keep
data class UploadSoundRequest(
    val title: String,
    val artist: String = "",
    val genre: String = "Original",
    val streamUrl: String,
    val artworkUrl: String = "",
    val durationSec: Int = 30
)

@Keep
data class SoundActionRequest(
    val title: String = "",
    val artist: String = "",
    val artworkUrl: String = "",
    val streamUrl: String = "",
    val genre: String = "Trending",
    val source: String = "audius"
)

@Keep
data class WithdrawRequest(
    val amountCoins: Long,
    val payoutMethod: String,
    val destination: String,
    val idempotencyKey: String
)

@Keep
data class WatchVideoRewardRequest(
    val videoId: String,
    val watchSeconds: Int
)

@Keep
data class SafetyEntryRequest(val targetName: String, val listType: String)

@Keep
data class ContentReportRequest(
    val targetType: String,
    val targetId: String,
    val reason: String,
    val details: String
)

@Keep
data class SendFriendRequestBody(
    val targetUserId: String
)

@Keep
data class UploadMediaRequest(
    val fileName: String,
    val mimeType: String,
    val base64Data: String
)

@Keep
data class UploadSignatureRequest(
    val type: String,
    val resourceType: String = "",
    val sizeBytes: Long = 0L,
    val durationSec: Int = 0
)

@Keep
data class UploadSignatureResponse(
    val signature: String = "",
    val timestamp: Long = 0L,
    val api_key: String = "",
    val cloud_name: String = "",
    val folder: String = "",
    val public_id: String = "",
    val resource_type: String = "image"
)

@Keep
data class UploadCompleteRequest(
    val public_id: String,
    val file_url: String,
    val thumbnail_url: String = "",
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val durationSec: Int = 0
)

@Keep
data class UploadCompleteResponse(
    val ok: Boolean = false
)

@Keep
data class ReelInteractionRequest(
    val action: String = "",
    val watchSeconds: Int = 0,
    val finished: Boolean = false,
    val rewatch: Boolean = false,
    val notInterested: Boolean = false
)

@Keep
data class ReelInteractionResponse(
    val ok: Boolean = false,
    val action: String = "",
    val viewCounted: Boolean = false
)

@Keep
data class LeaderboardEntryDto(
    val rank: Int = 0,
    val userId: String = "",
    val username: String = "",
    val displayName: String = "",
    val photoUrl: String = "",
    val city: String = "",
    val rating: Int = 1000,
    val points: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val matchesPlayed: Int = 0,
    val canChallenge: Boolean = true
)

@Keep
data class LeaderboardResponse(
    val scope: String = "friends",
    val period: String = "week",
    val game: String = "ALL",
    val entries: List<LeaderboardEntryDto> = emptyList(),
    val viewerRank: Int? = null,
    val notRanked: Boolean = true,
    val viewerMatchesPlayed: Int = 0
)

@Keep
data class MatchmakingOpponentDto(
    val userId: String = "",
    val username: String = "",
    val displayName: String = "",
    val photoUrl: String = "",
    val city: String = "",
    val rating: Int = 1000,
    val ratingDiff: Int = 0,
    val sameCity: Boolean = false,
    val isOnline: Boolean = false,
    val isBot: Boolean = false
)

@Keep
data class MatchmakingResponse(
    val gameName: String = "ALL",
    val viewerRating: Int = 1000,
    val waitSeconds: Int = 0,
    val ratingRange: Int = 100,
    val opponents: List<MatchmakingOpponentDto> = emptyList()
)

@Keep
data class TeammateDto(
    val userId: String = "",
    val username: String = "",
    val displayName: String = "",
    val photoUrl: String = "",
    val city: String = "",
    val rating: Int = 1000,
    val mutualFriendsCount: Int = 0,
    val sameCity: Boolean = false,
    val isOnline: Boolean = false
)

@Keep
data class FindTeamResponse(
    val gameName: String = "ALL",
    val teammates: List<TeammateDto> = emptyList()
)

@Keep
data class LiveMatchesResponse(
    val matches: List<GameChallenge> = emptyList()
)

// --- Calls & WebRTC ---

@Keep
data class IceServerDto(
    val urls: List<String> = emptyList(),
    val username: String? = null,
    val credential: String? = null
)

@Keep
data class IceServersResponse(
    val iceServers: List<IceServerDto> = emptyList(),
    val turnEnabled: Boolean = false,
    val source: String = "",
    val cached: Boolean = false
)

@Keep
data class CallInviteRequest(
    val callId: String,
    val chatId: String,
    val targetUserId: String,
    val callType: String = "voice"
)

@Keep
data class CallInviteResponse(
    val ok: Boolean = false,
    val callId: String = "",
    val busy: Boolean = false,
    val deliveredSocket: Boolean = false,
    val deliveredPush: Boolean = false
)

@Keep
data class CallRejectRequest(
    val callId: String,
    val chatId: String,
    val callerId: String = "",
    val callType: String = "voice",
    val reason: String = "rejected"
)

@Keep
data class CallLogRequest(
    val callId: String,
    val chatId: String,
    val callType: String = "voice",
    val status: String = "missed",
    val durationSec: Int = 0
)

