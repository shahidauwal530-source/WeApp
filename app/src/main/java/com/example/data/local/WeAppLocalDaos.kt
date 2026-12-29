package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FeedCacheDao {
    @Query("SELECT * FROM cached_posts ORDER BY createdAt DESC LIMIT 120")
    fun observePosts(): Flow<List<CachedPostEntity>>

    @Query("SELECT * FROM cached_posts ORDER BY createdAt DESC LIMIT 120")
    suspend fun getPostsSnapshot(): List<CachedPostEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPosts(items: List<CachedPostEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPost(item: CachedPostEntity)

    @Query("UPDATE cached_posts SET syncState = :syncState, uploadProgress = :progress, errorMessage = :error WHERE id = :id OR (clientPostId != '' AND clientPostId = :id)")
    suspend fun updatePostSync(id: String, syncState: String, progress: Float, error: String)

    @Query("DELETE FROM cached_posts WHERE id = :id OR (clientPostId != '' AND clientPostId = :id)")
    suspend fun deletePost(id: String)

    @Query("DELETE FROM cached_posts WHERE syncState = 'synced'")
    suspend fun clearSyncedPosts()

    @Query("SELECT * FROM cached_reels ORDER BY createdAt DESC LIMIT 80")
    suspend fun getReelsSnapshot(): List<CachedReelEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReels(items: List<CachedReelEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReel(item: CachedReelEntity)

    @Query("UPDATE cached_reels SET syncState = :syncState, uploadProgress = :progress, errorMessage = :error WHERE id = :id OR (clientReelId != '' AND clientReelId = :id)")
    suspend fun updateReelSync(id: String, syncState: String, progress: Float, error: String)

    @Query("DELETE FROM cached_reels WHERE id = :id OR (clientReelId != '' AND clientReelId = :id)")
    suspend fun deleteReel(id: String)

    @Query("DELETE FROM cached_reels WHERE syncState = 'synced'")
    suspend fun clearSyncedReels()

    @Query("SELECT * FROM cached_statuses ORDER BY createdAt DESC LIMIT 100")
    suspend fun getStatusesSnapshot(): List<CachedStatusEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStatuses(items: List<CachedStatusEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStatus(item: CachedStatusEntity)

    @Query("UPDATE cached_statuses SET syncState = :syncState, uploadProgress = :progress, errorMessage = :error WHERE id = :id OR (clientStatusId != '' AND clientStatusId = :id)")
    suspend fun updateStatusSync(id: String, syncState: String, progress: Float, error: String)

    @Query("DELETE FROM cached_statuses WHERE id = :id OR (clientStatusId != '' AND clientStatusId = :id)")
    suspend fun deleteStatus(id: String)

    @Query("DELETE FROM cached_statuses WHERE syncState = 'synced'")
    suspend fun clearSyncedStatuses()

    @Query("DELETE FROM cached_posts")
    suspend fun clearAllPosts()

    @Query("DELETE FROM cached_reels")
    suspend fun clearAllReels()

    @Query("DELETE FROM cached_statuses")
    suspend fun clearAllStatuses()
}

@Dao
interface ChatCacheDao {
    @Query("SELECT * FROM cached_chat_threads ORDER BY lastMessageAt DESC LIMIT 120")
    suspend fun getThreadsSnapshot(): List<CachedChatThreadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertThreads(items: List<CachedChatThreadEntity>)

    @Query("SELECT * FROM cached_chat_messages WHERE chatId = :chatId ORDER BY createdAt ASC LIMIT 300")
    suspend fun getMessagesSnapshot(chatId: String): List<CachedChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(items: List<CachedChatMessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(item: CachedChatMessageEntity)

    @Query("UPDATE cached_chat_messages SET syncState = :syncState, uploadProgress = :progress, errorMessage = :error WHERE id = :id OR (clientMessageId != '' AND clientMessageId = :id)")
    suspend fun updateMessageSync(id: String, syncState: String, progress: Float, error: String)

    @Query("DELETE FROM cached_chat_messages WHERE id = :id OR (clientMessageId != '' AND clientMessageId = :id)")
    suspend fun deleteMessage(id: String)

    @Query("DELETE FROM cached_chat_messages WHERE chatId = :chatId AND syncState = 'synced'")
    suspend fun clearSyncedMessages(chatId: String)

    @Query("DELETE FROM cached_chat_threads")
    suspend fun clearAllThreads()

    @Query("DELETE FROM cached_chat_messages")
    suspend fun clearAllMessages()
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox_actions ORDER BY createdAt ASC, id ASC")
    fun observeAll(): Flow<List<OutboxActionEntity>>

    @Query("SELECT * FROM outbox_actions WHERE status IN ('queued', 'uploading') ORDER BY createdAt ASC, id ASC")
    suspend fun getPendingFifo(): List<OutboxActionEntity>

    @Query("SELECT * FROM outbox_actions ORDER BY createdAt ASC, id ASC")
    suspend fun getAllSnapshot(): List<OutboxActionEntity>

    @Query("SELECT * FROM outbox_actions WHERE clientId = :clientId LIMIT 1")
    suspend fun findByClientId(clientId: String): OutboxActionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(action: OutboxActionEntity)

    @Query("UPDATE outbox_actions SET status = :status, progress = :progress, attemptCount = :attempts, lastError = :error WHERE clientId = :clientId")
    suspend fun updateState(clientId: String, status: String, progress: Float, attempts: Int, error: String)

    @Query("DELETE FROM outbox_actions WHERE clientId = :clientId")
    suspend fun deleteByClientId(clientId: String)

    @Query("DELETE FROM outbox_actions")
    suspend fun clearAll()
}

@Dao
interface UnreadNotificationDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: UnreadNotificationEntity)

    @Query("SELECT * FROM unread_notification_messages WHERE chatId = :chatId ORDER BY sentAt ASC")
    suspend fun getByChatId(chatId: String): List<UnreadNotificationEntity>

    @Query("SELECT * FROM unread_notification_messages ORDER BY sentAt ASC")
    suspend fun getAllUnread(): List<UnreadNotificationEntity>

    @Query("DELETE FROM unread_notification_messages WHERE chatId = :chatId")
    suspend fun deleteByChatId(chatId: String)

    @Query("DELETE FROM unread_notification_messages")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM unread_notification_messages")
    suspend fun countTotalMessages(): Int

    @Query("SELECT COUNT(DISTINCT chatId) FROM unread_notification_messages")
    suspend fun countTotalChats(): Int
}
