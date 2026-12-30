package com.example.data.local

import android.content.Context
import com.example.data.ChatMessage
import com.example.data.ChatThread
import com.example.data.Post
import com.example.data.StatusItem
import com.example.data.VideoReel
import com.example.data.remote.ApiClient
import com.squareup.moshi.JsonClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext

@JsonClass(generateAdapter = false)
data class PostOutboxPayload(
    val clientPostId: String,
    val content: String,
    val category: String,
    val mediaType: String = "none",
    val privacy: String = "Public",
    val remoteMediaUrl: String = "",
    val remoteThumbUrl: String = ""
)

@JsonClass(generateAdapter = false)
data class ReelOutboxPayload(
    val clientReelId: String,
    val title: String,
    val caption: String,
    val category: String,
    val durationLabel: String,
    val accentTheme: String,
    val musicId: String = "",
    val musicName: String = "",
    val filterType: String = "normal",
    val reelMode: String = "normal",
    val sourceVideoId: String = "",
    val sourceVideoUrl: String = "",
    val sourceAuthorName: String = "",
    val allowDownload: Boolean = true,
    val remoteVideoUrl: String = "",
    val remoteThumbUrl: String = ""
)

@JsonClass(generateAdapter = false)
data class StatusOutboxPayload(
    val clientStatusId: String,
    val mediaType: String = "text",
    val text: String = "",
    val backgroundColor: String = "#7C3AED",
    val remoteMediaUrl: String = "",
    val remoteThumbUrl: String = ""
)

@JsonClass(generateAdapter = false)
data class MessageOutboxPayload(
    val clientMessageId: String,
    val chatId: String,
    val text: String,
    val messageType: String = "text",
    val fileName: String = "",
    val mimeType: String = "",
    val audioDurationSec: Int = 0,
    val waveform: List<Int> = emptyList(),
    val replyToMessageId: String = "",
    val replyToSenderName: String = "",
    val replyToText: String = "",
    val remoteMediaUrl: String = ""
)

@JsonClass(generateAdapter = false)
data class PhotoUpdateOutboxPayload(
    val clientId: String,
    val isCover: Boolean
)

sealed class OutboxSyncEvent {
    data class Progress(
        val actionType: String,
        val clientId: String,
        val chatId: String = "",
        val progress: Float
    ) : OutboxSyncEvent()

    data class PostSynced(val clientPostId: String, val post: Post) : OutboxSyncEvent()
    data class ReelSynced(val clientReelId: String, val reel: VideoReel) : OutboxSyncEvent()
    data class StatusSynced(val clientStatusId: String, val status: StatusItem) : OutboxSyncEvent()
    data class MessageSynced(val clientMessageId: String, val chatId: String, val message: ChatMessage) : OutboxSyncEvent()
    data class PhotoSynced(val isCover: Boolean, val url: String) : OutboxSyncEvent()

    data class Failed(
        val actionType: String,
        val clientId: String,
        val chatId: String = "",
        val error: String
    ) : OutboxSyncEvent()
}

object OutboxEventBus {
    private val _events = MutableSharedFlow<OutboxSyncEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<OutboxSyncEvent> = _events.asSharedFlow()

    fun emit(event: OutboxSyncEvent) {
        _events.tryEmit(event)
    }
}

class LocalCacheStore(context: Context) {
    private val db = WeAppDatabase.get(context.applicationContext)
    private val feedDao = db.feedCacheDao()
    private val chatDao = db.chatCacheDao()
    val outboxDao = db.outboxDao()

    private val postAdapter = ApiClient.moshi.adapter(Post::class.java)
    private val reelAdapter = ApiClient.moshi.adapter(VideoReel::class.java)
    private val statusAdapter = ApiClient.moshi.adapter(StatusItem::class.java)
    private val threadAdapter = ApiClient.moshi.adapter(ChatThread::class.java)
    private val messageAdapter = ApiClient.moshi.adapter(ChatMessage::class.java)

    suspend fun loadPosts(): List<Post> = withContext(Dispatchers.IO) {
        feedDao.getPostsSnapshot().mapNotNull { entity ->
            runCatching { postAdapter.fromJson(entity.json) }.getOrNull()?.copy(
                localSyncState = entity.syncState,
                uploadProgress = entity.uploadProgress,
                localError = entity.errorMessage
            )
        }
    }

    suspend fun saveServerPosts(posts: List<Post>, replaceSynced: Boolean) = withContext(Dispatchers.IO) {
        if (replaceSynced) {
            feedDao.clearSyncedPosts()
        }
        val entities = posts.map { post ->
            val clean = post.copy(localSyncState = LocalSyncState.SYNCED, uploadProgress = 0f, localError = "")
            CachedPostEntity(
                id = clean.id,
                clientPostId = clean.clientPostId,
                json = postAdapter.toJson(clean),
                syncState = LocalSyncState.SYNCED,
                uploadProgress = 0f,
                createdAt = clean.createdAt ?: System.currentTimeMillis()
            )
        }
        if (entities.isNotEmpty()) {
            feedDao.upsertPosts(entities)
        }
    }

    suspend fun upsertLocalPost(
        post: Post,
        syncState: String,
        progress: Float = 0f,
        localMediaPath: String = "",
        localThumbPath: String = "",
        error: String = ""
    ) = withContext(Dispatchers.IO) {
        val annotated = post.copy(localSyncState = syncState, uploadProgress = progress, localError = error)
        feedDao.upsertPost(
            CachedPostEntity(
                id = annotated.id,
                clientPostId = annotated.clientPostId,
                json = postAdapter.toJson(annotated),
                syncState = syncState,
                uploadProgress = progress,
                localMediaPath = localMediaPath,
                localThumbPath = localThumbPath,
                errorMessage = error,
                createdAt = annotated.createdAt ?: System.currentTimeMillis()
            )
        )
    }

    suspend fun replaceLocalPostWithServer(clientPostId: String, serverPost: Post) = withContext(Dispatchers.IO) {
        feedDao.deletePost(clientPostId)
        val clean = serverPost.copy(
            clientPostId = serverPost.clientPostId.ifBlank { clientPostId },
            localSyncState = LocalSyncState.SYNCED,
            uploadProgress = 0f,
            localError = ""
        )
        feedDao.upsertPost(
            CachedPostEntity(
                id = clean.id,
                clientPostId = clean.clientPostId,
                json = postAdapter.toJson(clean),
                syncState = LocalSyncState.SYNCED,
                uploadProgress = 0f,
                createdAt = clean.createdAt ?: System.currentTimeMillis()
            )
        )
    }

    suspend fun updatePostSync(idOrClientId: String, syncState: String, progress: Float, error: String = "") =
        withContext(Dispatchers.IO) {
            feedDao.updatePostSync(idOrClientId, syncState, progress, error)
        }

    suspend fun deletePost(idOrClientId: String) = withContext(Dispatchers.IO) {
        feedDao.deletePost(idOrClientId)
    }

    suspend fun loadReels(): List<VideoReel> = withContext(Dispatchers.IO) {
        feedDao.getReelsSnapshot().mapNotNull { entity ->
            runCatching { reelAdapter.fromJson(entity.json) }.getOrNull()?.copy(
                localSyncState = entity.syncState,
                uploadProgress = entity.uploadProgress,
                localError = entity.errorMessage
            )
        }
    }

    suspend fun saveServerReels(reels: List<VideoReel>, replaceSynced: Boolean) = withContext(Dispatchers.IO) {
        if (replaceSynced) {
            feedDao.clearSyncedReels()
        }
        val entities = reels.map { reel ->
            val clean = reel.copy(localSyncState = LocalSyncState.SYNCED, uploadProgress = 0f, localError = "")
            CachedReelEntity(
                id = clean.id,
                clientReelId = clean.clientReelId,
                json = reelAdapter.toJson(clean),
                syncState = LocalSyncState.SYNCED,
                uploadProgress = 0f,
                createdAt = clean.createdAt ?: System.currentTimeMillis()
            )
        }
        if (entities.isNotEmpty()) {
            feedDao.upsertReels(entities)
        }
    }

    suspend fun upsertLocalReel(
        reel: VideoReel,
        syncState: String,
        progress: Float = 0f,
        localMediaPath: String = "",
        localThumbPath: String = "",
        error: String = ""
    ) = withContext(Dispatchers.IO) {
        val annotated = reel.copy(localSyncState = syncState, uploadProgress = progress, localError = error)
        feedDao.upsertReel(
            CachedReelEntity(
                id = annotated.id,
                clientReelId = annotated.clientReelId,
                json = reelAdapter.toJson(annotated),
                syncState = syncState,
                uploadProgress = progress,
                localMediaPath = localMediaPath,
                localThumbPath = localThumbPath,
                errorMessage = error,
                createdAt = annotated.createdAt ?: System.currentTimeMillis()
            )
        )
    }

    suspend fun replaceLocalReelWithServer(clientReelId: String, serverReel: VideoReel) = withContext(Dispatchers.IO) {
        feedDao.deleteReel(clientReelId)
        val clean = serverReel.copy(
            clientReelId = serverReel.clientReelId.ifBlank { clientReelId },
            localSyncState = LocalSyncState.SYNCED,
            uploadProgress = 0f,
            localError = ""
        )
        feedDao.upsertReel(
            CachedReelEntity(
                id = clean.id,
                clientReelId = clean.clientReelId,
                json = reelAdapter.toJson(clean),
                syncState = LocalSyncState.SYNCED,
                uploadProgress = 0f,
                createdAt = clean.createdAt ?: System.currentTimeMillis()
            )
        )
    }

    suspend fun updateReelSync(idOrClientId: String, syncState: String, progress: Float, error: String = "") =
        withContext(Dispatchers.IO) {
            feedDao.updateReelSync(idOrClientId, syncState, progress, error)
        }

    suspend fun deleteReel(idOrClientId: String) = withContext(Dispatchers.IO) {
        feedDao.deleteReel(idOrClientId)
    }

    suspend fun loadStatuses(): List<StatusItem> = withContext(Dispatchers.IO) {
        feedDao.getStatusesSnapshot().mapNotNull { entity ->
            runCatching { statusAdapter.fromJson(entity.json) }.getOrNull()?.copy(
                localSyncState = entity.syncState,
                uploadProgress = entity.uploadProgress,
                localError = entity.errorMessage
            )
        }
    }

    suspend fun saveServerStatuses(statuses: List<StatusItem>) = withContext(Dispatchers.IO) {
        feedDao.clearSyncedStatuses()
        val entities = statuses.map { st ->
            val clean = st.copy(localSyncState = LocalSyncState.SYNCED, uploadProgress = 0f, localError = "")
            CachedStatusEntity(
                id = clean.id,
                clientStatusId = clean.clientStatusId,
                json = statusAdapter.toJson(clean),
                syncState = LocalSyncState.SYNCED,
                createdAt = clean.createdAt ?: System.currentTimeMillis()
            )
        }
        if (entities.isNotEmpty()) {
            feedDao.upsertStatuses(entities)
        }
    }

    suspend fun upsertLocalStatus(
        status: StatusItem,
        syncState: String,
        progress: Float = 0f,
        localMediaPath: String = "",
        localThumbPath: String = "",
        error: String = ""
    ) = withContext(Dispatchers.IO) {
        val annotated = status.copy(localSyncState = syncState, uploadProgress = progress, localError = error)
        feedDao.upsertStatus(
            CachedStatusEntity(
                id = annotated.id,
                clientStatusId = annotated.clientStatusId,
                json = statusAdapter.toJson(annotated),
                syncState = syncState,
                uploadProgress = progress,
                localMediaPath = localMediaPath,
                localThumbPath = localThumbPath,
                errorMessage = error,
                createdAt = annotated.createdAt ?: System.currentTimeMillis()
            )
        )
    }

    suspend fun replaceLocalStatusWithServer(clientStatusId: String, serverStatus: StatusItem) = withContext(Dispatchers.IO) {
        feedDao.deleteStatus(clientStatusId)
        val clean = serverStatus.copy(
            clientStatusId = serverStatus.clientStatusId.ifBlank { clientStatusId },
            localSyncState = LocalSyncState.SYNCED,
            uploadProgress = 0f,
            localError = ""
        )
        feedDao.upsertStatus(
            CachedStatusEntity(
                id = clean.id,
                clientStatusId = clean.clientStatusId,
                json = statusAdapter.toJson(clean),
                syncState = LocalSyncState.SYNCED,
                createdAt = clean.createdAt ?: System.currentTimeMillis()
            )
        )
    }

    suspend fun updateStatusSync(idOrClientId: String, syncState: String, progress: Float, error: String = "") =
        withContext(Dispatchers.IO) {
            feedDao.updateStatusSync(idOrClientId, syncState, progress, error)
        }

    suspend fun deleteStatus(idOrClientId: String) = withContext(Dispatchers.IO) {
        feedDao.deleteStatus(idOrClientId)
    }

    suspend fun loadChatThreads(): List<ChatThread> = withContext(Dispatchers.IO) {
        chatDao.getThreadsSnapshot().mapNotNull { entity ->
            runCatching { threadAdapter.fromJson(entity.json) }.getOrNull()
        }
    }

    suspend fun saveChatThreads(threads: List<ChatThread>) = withContext(Dispatchers.IO) {
        chatDao.clearAllThreads()
        val entities = threads.map { t ->
            CachedChatThreadEntity(
                id = t.id,
                json = threadAdapter.toJson(t),
                lastMessageAt = t.lastMessageAt ?: t.updatedAt ?: 0L
            )
        }
        if (entities.isNotEmpty()) {
            chatDao.upsertThreads(entities)
        }
    }

    suspend fun loadChatMessages(chatId: String): List<ChatMessage> = withContext(Dispatchers.IO) {
        chatDao.getMessagesSnapshot(chatId).mapNotNull { entity ->
            runCatching { messageAdapter.fromJson(entity.json) }.getOrNull()?.let { msg ->
                val resolvedUrl = if (msg.mediaUrl.isBlank() && entity.localMediaPath.isNotBlank()) {
                    val f = java.io.File(entity.localMediaPath)
                    if (f.exists()) android.net.Uri.fromFile(f).toString() else ""
                } else {
                    msg.mediaUrl
                }
                msg.copy(
                    mediaUrl = resolvedUrl,
                    localSyncState = entity.syncState,
                    uploadProgress = entity.uploadProgress,
                    localError = entity.errorMessage
                )
            }
        }
    }

    suspend fun saveServerChatMessages(chatId: String, messages: List<ChatMessage>) = withContext(Dispatchers.IO) {
        chatDao.clearSyncedMessages(chatId)
        val entities = messages.map { m ->
            val clean = m.copy(localSyncState = LocalSyncState.SYNCED, uploadProgress = 0f, localError = "")
            CachedChatMessageEntity(
                id = clean.id,
                chatId = clean.chatId.ifBlank { chatId },
                clientMessageId = clean.clientMessageId,
                json = messageAdapter.toJson(clean),
                syncState = LocalSyncState.SYNCED,
                createdAt = clean.createdAt ?: System.currentTimeMillis()
            )
        }
        if (entities.isNotEmpty()) {
            chatDao.upsertMessages(entities)
        }
    }

    suspend fun upsertLocalMessage(
        message: ChatMessage,
        syncState: String,
        progress: Float = 0f,
        localMediaPath: String = "",
        error: String = ""
    ) = withContext(Dispatchers.IO) {
        val annotated = message.copy(localSyncState = syncState, uploadProgress = progress, localError = error)
        chatDao.upsertMessage(
            CachedChatMessageEntity(
                id = annotated.id,
                chatId = annotated.chatId,
                clientMessageId = annotated.clientMessageId,
                json = messageAdapter.toJson(annotated),
                syncState = syncState,
                uploadProgress = progress,
                localMediaPath = localMediaPath,
                errorMessage = error,
                createdAt = annotated.createdAt ?: System.currentTimeMillis()
            )
        )
    }

    suspend fun replaceLocalMessageWithServer(clientMessageId: String, serverMessage: ChatMessage) =
        withContext(Dispatchers.IO) {
            chatDao.deleteMessage(clientMessageId)
            val clean = serverMessage.copy(
                clientMessageId = serverMessage.clientMessageId.ifBlank { clientMessageId },
                localSyncState = LocalSyncState.SYNCED,
                uploadProgress = 0f,
                localError = ""
            )
            chatDao.upsertMessage(
                CachedChatMessageEntity(
                    id = clean.id,
                    chatId = clean.chatId,
                    clientMessageId = clean.clientMessageId,
                    json = messageAdapter.toJson(clean),
                    syncState = LocalSyncState.SYNCED,
                    createdAt = clean.createdAt ?: System.currentTimeMillis()
                )
            )
        }

    suspend fun updateMessageSync(idOrClientId: String, syncState: String, progress: Float, error: String = "") =
        withContext(Dispatchers.IO) {
            chatDao.updateMessageSync(idOrClientId, syncState, progress, error)
        }

    suspend fun deleteMessage(idOrClientId: String) = withContext(Dispatchers.IO) {
        chatDao.deleteMessage(idOrClientId)
    }

    suspend fun clearAllOnSignOut() = withContext(Dispatchers.IO) {
        feedDao.clearAllPosts()
        feedDao.clearAllReels()
        feedDao.clearAllStatuses()
        chatDao.clearAllThreads()
        chatDao.clearAllMessages()
        outboxDao.getAllSnapshot().forEach {
            OutboxMediaStore.deleteLocalFiles(it.localMediaPath, it.localThumbPath)
        }
        outboxDao.clearAll()
        db.unreadNotificationDao().deleteAll()
    }
}
