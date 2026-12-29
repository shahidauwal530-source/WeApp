package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object LocalSyncState {
    const val SYNCED = "synced"
    const val POSTING = "posting"
    const val SENDING = "sending"
    const val FAILED = "failed"
}

object OutboxActionType {
    const val CREATE_POST = "CREATE_POST"
    const val CREATE_REEL = "CREATE_REEL"
    const val CREATE_STATUS = "CREATE_STATUS"
    const val SEND_MESSAGE = "SEND_MESSAGE"
    const val UPDATE_PROFILE_PHOTO = "UPDATE_PROFILE_PHOTO"
    const val UPDATE_COVER_PHOTO = "UPDATE_COVER_PHOTO"
}

object OutboxStatus {
    const val QUEUED = "queued"
    const val UPLOADING = "uploading"
    const val FAILED = "failed"
}

@Entity(tableName = "cached_posts")
data class CachedPostEntity(
    @PrimaryKey val id: String,
    val clientPostId: String = "",
    val json: String,
    val syncState: String = LocalSyncState.SYNCED,
    val uploadProgress: Float = 0f,
    val localMediaPath: String = "",
    val localThumbPath: String = "",
    val errorMessage: String = "",
    val createdAt: Long = 0L
)

@Entity(tableName = "cached_reels")
data class CachedReelEntity(
    @PrimaryKey val id: String,
    val clientReelId: String = "",
    val json: String,
    val syncState: String = LocalSyncState.SYNCED,
    val uploadProgress: Float = 0f,
    val localMediaPath: String = "",
    val localThumbPath: String = "",
    val errorMessage: String = "",
    val createdAt: Long = 0L
)

@Entity(tableName = "cached_statuses")
data class CachedStatusEntity(
    @PrimaryKey val id: String,
    val clientStatusId: String = "",
    val json: String,
    val syncState: String = LocalSyncState.SYNCED,
    val uploadProgress: Float = 0f,
    val localMediaPath: String = "",
    val localThumbPath: String = "",
    val errorMessage: String = "",
    val createdAt: Long = 0L
)

@Entity(tableName = "cached_chat_threads")
data class CachedChatThreadEntity(
    @PrimaryKey val id: String,
    val json: String,
    val lastMessageAt: Long = 0L
)

@Entity(
    tableName = "cached_chat_messages",
    indices = [Index(value = ["chatId", "createdAt"])]
)
data class CachedChatMessageEntity(
    @PrimaryKey val id: String,
    val chatId: String,
    val clientMessageId: String = "",
    val json: String,
    val syncState: String = LocalSyncState.SYNCED,
    val uploadProgress: Float = 0f,
    val localMediaPath: String = "",
    val errorMessage: String = "",
    val createdAt: Long = 0L
)

@Entity(
    tableName = "outbox_actions",
    indices = [Index(value = ["clientId"], unique = true), Index(value = ["createdAt"])]
)
data class OutboxActionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val clientId: String,
    val actionType: String,
    val payloadJson: String,
    val localMediaPath: String = "",
    val localThumbPath: String = "",
    val mediaType: String = "none",
    val status: String = OutboxStatus.QUEUED,
    val progress: Float = 0f,
    val attemptCount: Int = 0,
    val lastError: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "unread_notification_messages",
    indices = [Index(value = ["chatId", "sentAt"])]
)
data class UnreadNotificationEntity(
    @PrimaryKey val messageId: String,
    val chatId: String,
    val senderUid: String,
    val senderName: String,
    val senderPhoto: String = "",
    val messageText: String,
    val messageType: String = "text",
    val imageUrl: String = "",
    val voiceDuration: Int = 0,
    val isGroup: Boolean = false,
    val groupName: String = "",
    val sentAt: Long
)
