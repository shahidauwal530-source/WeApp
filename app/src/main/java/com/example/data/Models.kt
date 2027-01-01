package com.example.data

import androidx.annotation.Keep

@Keep
data class PrivateUser(
    val id: String = "",
    val userId: String = "",
    val firebaseUid: String = "",
    val username: String = "",
    val displayName: String = "",
    val email: String = "",
    val emailVerified: Boolean = false,
    val emailVerifiedAt: Long? = null,
    val phone: String = "",
    val phoneVerified: Boolean = false,
    val googleLinked: Boolean = false,
    val countryCode: String = "US",
    val countryName: String = "United States",
    val countryFlag: String = "🇺🇸",
    val state: String = "",
    val city: String = "New York",
    val currencyCode: String = "USD",
    val bio: String = "",
    val dateOfBirth: String = "",
    val gender: String = "",
    val website: String = "",
    val work: String = "",
    val education: String = "",
    val relationshipStatus: String = "",
    val photoUrl: String = "",
    val coverPhotoUrl: String = "",
    val plan: String = "FREE",
    val coins: Long = 0L,
    val rankPoints: Long = 0L,
    val followersCount: Long = 0L,
    val followingCount: Long = 0L,
    val postsCount: Long = 0L,
    val darkMode: Boolean = false,
    val themeMode: String = "light",
    val fontSize: String = "medium",
    val language: String = "en",
    val dataSaver: Boolean = false,
    val batterySaver: Boolean = false,
    val autoPlayVideos: Boolean = true,
    val showFewerAds: Boolean = false,
    val twoFactorEnabled: Boolean = false,
    val loginAlertsEnabled: Boolean = true,
    val passwordLockEnabled: Boolean = false,
    val hasPassword: Boolean = false,
    val passwordHash: String = "",
    val passwordSalt: String = "",
    val passwordUpdatedAt: Long? = null,
    val accountStatus: String = "active",
    val privacyPosts: String = "Everyone",
    val privacyReels: String = "Everyone",
    val privacyStatus: String = "Everyone",
    val privacyFollow: String = "Everyone",
    val privacyMessage: String = "Everyone",
    val privacyFriends: String = "Everyone",
    val privacyLastSeen: String = "Everyone",
    val privacyLeaderboard: String = "Everyone",
    val privacyProfileInfo: String = "Everyone",
    val privacyTag: String = "Everyone",
    val privacyContact: String = "Only Me",
    val privacyBirthday: String = "Friends",
    val searchableByEmail: Boolean = true,
    val searchableByPhone: Boolean = true,
    val searchableByUsername: Boolean = true,
    val notifLikes: Boolean = true,
    val notifComments: Boolean = true,
    val notifFollows: Boolean = true,
    val notifMessages: Boolean = true,
    val notifGroupMessages: Boolean = true,
    val notifChallenges: Boolean = true,
    val notifLive: Boolean = true,
    val notifFriendRequests: Boolean = true,
    val notifPush: Boolean = true,
    val notifSound: Boolean = true,
    val notifVibration: Boolean = true,
    val notifEmail: Boolean = false,
    val notifFollowingPosts: Boolean = false,
    val lastSeenHomeAt: Long? = null,
    val lastSeenVideoAt: Long? = null,
    val createdAt: Long? = null,
    val updatedAt: Long? = null
)

@Keep
data class PublicUser(
    val id: String = "",
    val userId: String = "",
    val username: String = "",
    val displayName: String = "",
    val countryCode: String = "US",
    val countryName: String = "United States",
    val countryFlag: String = "🇺🇸",
    val state: String = "",
    val city: String = "New York",
    val bio: String = "",
    val website: String = "",
    val work: String = "",
    val education: String = "",
    val relationshipStatus: String = "",
    val photoUrl: String = "",
    val coverPhotoUrl: String = "",
    val plan: String = "FREE",
    val coins: Long = 0L,
    val rankPoints: Long = 0L,
    val followersCount: Long = 0L,
    val followingCount: Long = 0L,
    val postsCount: Long = 0L,
    val privacyMessage: String = "Everyone",
    val privacyFollow: String = "Everyone",
    val privacyFriends: String = "Everyone",
    val searchableByUsername: Boolean = true,
    val isOnline: Boolean = false,
    val accountStatus: String = "active",
    val visibility: String = "public",
    val createdAt: Long? = null,
    val updatedAt: Long? = null
)

@Keep
data class Story(
    val id: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorCity: String = "",
    val caption: String = "",
    val accentStyle: String = "purple",
    val visibility: String = "public",
    val createdAt: Long? = null,
    val updatedAt: Long? = null
)

@Keep
data class StatusViewer(
    val userId: String = "",
    val name: String = "",
    val photoUrl: String = "",
    val viewedAt: Long? = null
)

@Keep
data class StatusItem(
    val id: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorPhotoUrl: String = "",
    val mediaType: String = "text", // image | video | text
    val mediaUrl: String = "",
    val thumbnailUrl: String = "",
    val clientStatusId: String = "",
    val text: String = "",
    val backgroundColor: String = "#7C3AED",
    val viewers: List<StatusViewer> = emptyList(),
    val viewsCount: Int = 0,
    val viewedByMe: Boolean = false,
    val expiresAtMillis: Long = 0L,
    val localSyncState: String = "synced",
    val uploadProgress: Float = 0f,
    val localError: String = "",
    val createdAt: Long? = null,
    val updatedAt: Long? = null
)

@Keep
data class SoundTrack(
    val id: String = "",
    val soundId: String = "",
    val source: String = "audius",
    val title: String = "",
    val artist: String = "",
    val artworkUrl: String = "",
    val streamUrl: String = "",
    val durationSec: Int = 30,
    val genre: String = "Trending",
    val bpm: Int = 112,
    val usesCount: Long = 0L,
    val likesCount: Long = 0L,
    val viewsCount: Long = 0L,
    val trendingScore: Long = 0L,
    val isSaved: Boolean = false
)

@Keep
data class ReactionItem(
    val userId: String = "",
    val emoji: String = "",
    val createdAt: Long = 0L
)

@Keep
data class Post(
    val id: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorCity: String = "",
    val authorCountryCode: String = "US",
    val authorCountryFlag: String = "🇺🇸",
    val authorPlan: String = "FREE",
    val content: String = "",
    val mediaUrl: String = "",
    val thumbnailUrl: String = "",
    val clientPostId: String = "",
    val mediaType: String = "none",
    val category: String = "Social",
    val postPrivacy: String = "Public",
    val visibility: String = "public",
    val likesCount: Long = 0L,
    val commentsCount: Long = 0L,
    val sharesCount: Long = 0L,
    val savedBy: List<String> = emptyList(),
    val isEdited: Boolean = false,
    val editedAt: Long? = null,
    val localSyncState: String = "synced",
    val uploadProgress: Float = 0f,
    val localError: String = "",
    val createdAt: Long? = null,
    val updatedAt: Long? = null
)

@Keep
data class FriendProfileData(
    val user: PublicUser = PublicUser(),
    val friendsCount: Int = 0,
    val previewFriends: List<PublicUser> = emptyList(),
    val friendshipStatus: String = "none", // self | friends | pending_sent | pending_received | none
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
data class Comment(
    val id: String = "",
    val parentType: String = "post",
    val parentId: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val text: String = "",
    val likesCount: Long = 0L,
    val visibility: String = "public",
    val replyToCommentId: String = "",
    val replyToAuthorName: String = "",
    val reactions: List<ReactionItem> = emptyList(),
    val isEdited: Boolean = false,
    val editedAt: Long? = null,
    val clientCommentId: String = "",
    val localSyncState: String = "synced",
    val createdAt: Long? = null
)

@Keep
data class VideoReel(
    val id: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorPhotoUrl: String = "",
    val authorCity: String = "",
    val authorCountryCode: String = "US",
    val authorCountryFlag: String = "🇺🇸",
    val title: String = "",
    val caption: String = "",
    val category: String = "Trending",
    val durationLabel: String = "0:30",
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
    val accentTheme: String = "purple_blue",
    val privacy: String = "Public",
    val visibility: String = "public",
    val allowDownload: Boolean = true,
    val savedBy: List<String> = emptyList(),
    val isEdited: Boolean = false,
    val editedAt: Long? = null,
    val likesCount: Long = 0L,
    val commentsCount: Long = 0L,
    val sharesCount: Long = 0L,
    val views: Long = 0L,
    val localSyncState: String = "synced",
    val uploadProgress: Float = 0f,
    val localError: String = "",
    val createdAt: Long? = null,
    val updatedAt: Long? = null
)

@Keep
data class GameChallenge(
    val id: String = "",
    val gameName: String = "Free Fire",
    val mode: String = "Challenge",
    val creatorId: String = "",
    val creatorName: String = "",
    val city: String = "",
    val note: String = "",
    val stakeCoins: Long = 0L,
    val status: String = "open",
    val opponentId: String? = null,
    val opponentName: String? = null,
    val winnerId: String? = null,
    val visibility: String = "public",
    val createdAt: Long? = null,
    val updatedAt: Long? = null
)

@Keep
data class ChatThread(
    val id: String = "",
    val participantIds: List<String> = emptyList(),
    val creatorId: String = "",
    val creatorName: String = "",
    val peerId: String = "",
    val peerName: String = "",
    val isGroup: Boolean = false,
    val groupName: String = "",
    val lastMessage: String = "",
    val lastSenderId: String = "",
    val lastMessageAt: Long? = null,
    val unreadCount: Int = 0,
    val isMuted: Boolean = false,
    val isArchived: Boolean = false,
    val peerIsOnline: Boolean = false,
    val peerLastSeenAt: Long? = null,
    val peerPhotoUrl: String = "",
    val typingUserIds: List<String> = emptyList(),
    val pinnedMessageId: String = "",
    val pinnedMessageText: String = "",
    val pinnedMessageSender: String = "",
    val createdAt: Long? = null,
    val updatedAt: Long? = null
)

@Keep
data class CallMeta(
    val callId: String = "",
    val callType: String = "voice", // voice | video
    val status: String = "missed", // completed | missed | rejected | busy | cancelled
    val durationSec: Int = 0
)

@Keep
data class ChatMessage(
    val id: String = "",
    val chatId: String = "",
    val participantIds: List<String> = emptyList(),
    val senderId: String = "",
    val senderName: String = "",
    val text: String = "",
    val messageType: String = "text", // text | audio | image | video | document | call
    val mediaUrl: String = "",
    val fileName: String = "",
    val mimeType: String = "",
    val audioDurationSec: Int = 0,
    val waveform: List<Int> = emptyList(),
    val callMeta: CallMeta? = null,
    val replyToMessageId: String = "",
    val replyToSenderName: String = "",
    val replyToText: String = "",
    val starredBy: List<String> = emptyList(),
    val deletedForEveryone: Boolean = false,
    val deletedAt: Long? = null,
    val isEdited: Boolean = false,
    val editedAt: Long? = null,
    val reactions: List<ReactionItem> = emptyList(),
    val pinnedBy: String = "",
    val pinnedAt: Long? = null,
    val isForwarded: Boolean = false,
    val forwardedFrom: String = "",
    val deliveredAt: Long? = null,
    val readAt: Long? = null,
    val clientMessageId: String = "",
    val localSyncState: String = "synced",
    val uploadProgress: Float = 0f,
    val localError: String = "",
    val createdAt: Long? = null
)

@Keep
data class MarketplaceListing(
    val id: String = "",
    val sellerId: String = "",
    val sellerName: String = "",
    val sellerCity: String = "",
    val sellerCountryCode: String = "US",
    val sellerCountryFlag: String = "🇺🇸",
    val currencyCode: String = "USD",
    val title: String = "",
    val description: String = "",
    val category: String = "Electronics",
    val priceNgn: Long = 0L,
    val status: String = "available",
    val visibility: String = "public",
    val createdAt: Long? = null,
    val updatedAt: Long? = null
)

@Keep
data class LiveRoom(
    val id: String = "",
    val hostId: String = "",
    val hostName: String = "",
    val title: String = "",
    val topic: String = "General",
    val status: String = "live",
    val viewerCount: Long = 1L,
    val visibility: String = "public",
    val createdAt: Long? = null,
    val updatedAt: Long? = null
)

@Keep
data class LiveMessage(
    val id: String = "",
    val roomId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val text: String = "",
    val visibility: String = "public",
    val createdAt: Long? = null
)

@Keep
data class WalletTransaction(
    val id: String = "",
    val userId: String = "",
    val title: String = "",
    val txType: String = "earn",
    val amount: Long = 0L,
    val createdAt: Long? = null
)

@Keep
data class WithdrawRecord(
    val id: String = "",
    val userId: String = "",
    val amountCoins: Long = 0L,
    val payoutMethod: String = "bank_transfer",
    val destinationMasked: String = "",
    val status: String = "pending",
    val accountAgeHours: Long = 0L,
    val createdAt: Long? = null
)

@Keep
data class SafetyListEntry(
    val id: String = "",
    val userId: String = "",
    val targetUserId: String = "",
    val targetName: String = "",
    val listType: String = "blocked",
    val createdAt: Long? = null
)

@Keep
data class UserNotification(
    val id: String = "",
    val userId: String = "",
    val actorId: String = "",
    val actorName: String = "",
    val notifType: String = "system",
    val title: String = "",
    val body: String = "",
    val readFlag: Boolean = false,
    val createdAt: Long? = null
)

@Keep
data class LoginSession(
    val id: String = "",
    val userId: String = "",
    val deviceName: String = "",
    val city: String = "",
    val countryName: String = "",
    val activeFlag: Boolean = true,
    val createdAt: Long? = null,
    val updatedAt: Long? = null
)

@Keep
data class ContentReport(
    val id: String = "",
    val reporterId: String = "",
    val targetType: String = "post",
    val targetId: String = "",
    val reason: String = "Spam",
    val details: String = "",
    val createdAt: Long? = null
)

@Keep
data class UserLike(
    val id: String = "",
    val userId: String = "",
    val targetId: String = "",
    val createdAt: Long? = null
)

@Keep
data class UserFollow(
    val id: String = "",
    val userId: String = "",
    val targetUserId: String = "",
    val targetName: String = "",
    val createdAt: Long? = null
)

enum class SubscriptionPlan(val code: String, val priceNgn: Long, val bonusCoins: Long) {
    FREE("FREE", 0L, 0L),
    PRO("PRO", 1500L, 300L),
    VIP("VIP", 3000L, 1000L);

    companion object {
        fun fromCode(raw: String): SubscriptionPlan =
            entries.firstOrNull { it.code == raw } ?: FREE
    }
}

object SupportedGames {
    val all = listOf("Free Fire", "PUBG", "EA FC", "CODM", "eFootball")
}

object ReportReasons {
    val all = listOf("Spam", "Harassment", "Fake", "Violence")
}

enum class GlobalFeedFilter {
    FOR_YOU, FOLLOWING, NEAR_ME, TRENDING
}
