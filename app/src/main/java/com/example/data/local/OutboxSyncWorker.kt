package com.example.data.local

import android.content.Context
import android.net.Uri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.BuildConfig
import com.example.data.CloudinaryUploader
import com.example.data.UserPreferencesDataStore
import com.example.data.remote.ApiClient
import com.example.data.remote.CreatePostRequest
import com.example.data.remote.CreateStatusRequest
import com.example.data.remote.CreateVideoRequest
import com.example.data.remote.SendMessageRequest
import com.example.data.remote.UpdateAccountRequest
import kotlinx.coroutines.flow.first
import retrofit2.HttpException
import java.io.File
import java.util.concurrent.TimeUnit

class OutboxSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    private val cacheStore = LocalCacheStore(appContext)
    private val prefsStore = UserPreferencesDataStore(appContext)

    private val postPayloadAdapter = ApiClient.moshi.adapter(PostOutboxPayload::class.java)
    private val reelPayloadAdapter = ApiClient.moshi.adapter(ReelOutboxPayload::class.java)
    private val statusPayloadAdapter = ApiClient.moshi.adapter(StatusOutboxPayload::class.java)
    private val messagePayloadAdapter = ApiClient.moshi.adapter(MessageOutboxPayload::class.java)
    private val photoPayloadAdapter = ApiClient.moshi.adapter(PhotoUpdateOutboxPayload::class.java)

    override suspend fun doWork(): Result {
        // Hydrate ApiClient if worker woke after process death
        val prefs = prefsStore.prefsFlow.first()
        if (ApiClient.getAuthToken().isNullOrBlank()) {
            if (prefs.authToken.isBlank() && prefs.refreshToken.isBlank()) {
                return Result.success()
            }
            ApiClient.configure(prefs.apiBaseUrl, prefs.authToken, prefs.refreshToken)
        }

        val cloudName = prefs.cloudinaryCloudName.ifBlank { BuildConfig.CLOUDINARY_CLOUD_NAME }
        val uploadPreset = prefs.cloudinaryUploadPreset.ifBlank { BuildConfig.CLOUDINARY_UPLOAD_PRESET }

        val pending = cacheStore.outboxDao.getPendingFifo()
        if (pending.isEmpty()) return Result.success()

        var needsRetry = false
        for (item in pending) {
            val outcome = processAction(item, cloudName, uploadPreset)
            if (outcome == ProcessOutcome.RETRY) {
                needsRetry = true
                // Preserve strict FIFO ordering for chat messages inside a thread
                if (item.actionType == OutboxActionType.SEND_MESSAGE) {
                    break
                }
            }
        }
        return if (needsRetry) Result.retry() else Result.success()
    }

    private enum class ProcessOutcome { DONE, RETRY, FAILED }

    private suspend fun processAction(
        item: OutboxActionEntity,
        cloudName: String,
        uploadPreset: String
    ): ProcessOutcome {
        val nextAttempt = item.attemptCount + 1
        cacheStore.outboxDao.updateState(item.clientId, OutboxStatus.UPLOADING, item.progress.coerceAtLeast(0.05f), nextAttempt, "")

        return try {
            when (item.actionType) {
                OutboxActionType.CREATE_POST -> handleCreatePost(item, cloudName, uploadPreset)
                OutboxActionType.CREATE_REEL -> handleCreateReel(item, cloudName, uploadPreset)
                OutboxActionType.CREATE_STATUS -> handleCreateStatus(item, cloudName, uploadPreset)
                OutboxActionType.SEND_MESSAGE -> handleSendMessage(item, cloudName, uploadPreset)
                OutboxActionType.UPDATE_PROFILE_PHOTO,
                OutboxActionType.UPDATE_COVER_PHOTO -> handlePhotoUpdate(item, cloudName, uploadPreset)
                else -> {
                    cacheStore.outboxDao.deleteByClientId(item.clientId)
                    ProcessOutcome.DONE
                }
            }
        } catch (e: Exception) {
            val isPermanentClientError = e is HttpException && e.code() in 400..499 && e.code() != 408 && e.code() != 429
            val errMsg = ApiClient.parseErrorMessage(e, "Upload failed. Tap Retry.")
            val exhausted = isPermanentClientError || nextAttempt >= MAX_ATTEMPTS

            if (exhausted) {
                cacheStore.outboxDao.updateState(item.clientId, OutboxStatus.FAILED, 0f, nextAttempt, errMsg)
                markEntityFailed(item, errMsg)
                OutboxEventBus.emit(
                    OutboxSyncEvent.Failed(
                        actionType = item.actionType,
                        clientId = item.clientId,
                        chatId = extractChatId(item),
                        error = errMsg
                    )
                )
                ProcessOutcome.FAILED
            } else {
                cacheStore.outboxDao.updateState(item.clientId, OutboxStatus.QUEUED, 0f, nextAttempt, errMsg)
                ProcessOutcome.RETRY
            }
        }
    }

    private suspend fun handleCreatePost(
        item: OutboxActionEntity,
        cloudName: String,
        uploadPreset: String
    ): ProcessOutcome {
        val payload = postPayloadAdapter.fromJson(item.payloadJson)
            ?: throw IllegalStateException("Corrupted post outbox payload")

        var remoteMediaUrl = payload.remoteMediaUrl
        var remoteThumbUrl = payload.remoteThumbUrl

        if (remoteMediaUrl.isBlank() && item.localMediaPath.isNotBlank()) {
            val file = File(item.localMediaPath)
            if (!file.exists()) {
                throw IllegalStateException("Local media file is missing.")
            }
            val uri = Uri.fromFile(file)
            remoteMediaUrl = if (payload.mediaType == "video") {
                CloudinaryUploader.uploadVideoWithBackendFallback(
                    context = applicationContext,
                    videoUri = uri,
                    cloudName = cloudName,
                    uploadPreset = uploadPreset,
                    uploadType = "post",
                    onProgress = { p ->
                        val mapped = (0.05f + p * 0.85f).coerceIn(0.05f, 0.90f)
                        emitProgress(item, mapped)
                    }
                ).getOrThrow()
            } else {
                emitProgress(item, 0.25f)
                CloudinaryUploader.uploadImageWithBackendFallback(
                    context = applicationContext,
                    imageUri = uri,
                    cloudName = cloudName,
                    uploadPreset = uploadPreset,
                    uploadType = "post"
                ).getOrThrow()
            }
            // Persist uploaded URL so retries skip re-uploading media
            val updatedPayload = payload.copy(remoteMediaUrl = remoteMediaUrl, remoteThumbUrl = remoteThumbUrl)
            cacheStore.outboxDao.upsert(item.copy(payloadJson = postPayloadAdapter.toJson(updatedPayload)))
        }

        emitProgress(item, 0.92f)
        val res = ApiClient.withColdStartRetry {
            ApiClient.service().createPost(
                CreatePostRequest(
                    content = payload.content,
                    category = payload.category,
                    mediaUrl = remoteMediaUrl,
                    thumbnailUrl = remoteThumbUrl,
                    clientPostId = payload.clientPostId,
                    mediaType = payload.mediaType,
                    privacy = payload.privacy
                )
            )
        }
        val serverPost = res.post ?: throw IllegalStateException("Server did not return created post.")
        cacheStore.replaceLocalPostWithServer(payload.clientPostId, serverPost)
        cacheStore.outboxDao.deleteByClientId(item.clientId)
        OutboxMediaStore.deleteLocalFiles(item.localMediaPath, item.localThumbPath)
        OutboxEventBus.emit(OutboxSyncEvent.PostSynced(payload.clientPostId, serverPost))
        return ProcessOutcome.DONE
    }

    private suspend fun handleCreateReel(
        item: OutboxActionEntity,
        cloudName: String,
        uploadPreset: String
    ): ProcessOutcome {
        val payload = reelPayloadAdapter.fromJson(item.payloadJson)
            ?: throw IllegalStateException("Corrupted reel outbox payload")

        var remoteVideoUrl = payload.remoteVideoUrl
        if (remoteVideoUrl.isBlank() && item.localMediaPath.isNotBlank()) {
            val file = File(item.localMediaPath)
            if (!file.exists()) {
                throw IllegalStateException("Local video file is missing.")
            }
            remoteVideoUrl = CloudinaryUploader.uploadVideoWithBackendFallback(
                context = applicationContext,
                videoUri = Uri.fromFile(file),
                cloudName = cloudName,
                uploadPreset = uploadPreset,
                onProgress = { p ->
                    val mapped = (0.05f + p * 0.85f).coerceIn(0.05f, 0.90f)
                    emitProgress(item, mapped)
                }
            ).getOrThrow()
            val updatedPayload = payload.copy(remoteVideoUrl = remoteVideoUrl)
            cacheStore.outboxDao.upsert(item.copy(payloadJson = reelPayloadAdapter.toJson(updatedPayload)))
        }

        emitProgress(item, 0.92f)
        val res = ApiClient.withColdStartRetry {
            ApiClient.service().createVideo(
                CreateVideoRequest(
                    title = payload.title,
                    caption = payload.caption,
                    category = payload.category,
                    durationLabel = payload.durationLabel,
                    accentTheme = payload.accentTheme,
                    videoUrl = remoteVideoUrl.ifBlank { null },
                    thumbnailUrl = payload.remoteThumbUrl,
                    clientReelId = payload.clientReelId,
                    musicId = payload.musicId,
                    musicName = payload.musicName,
                    filterType = payload.filterType,
                    reelMode = payload.reelMode,
                    sourceVideoId = payload.sourceVideoId,
                    sourceVideoUrl = payload.sourceVideoUrl,
                    sourceAuthorName = payload.sourceAuthorName,
                    allowDownload = payload.allowDownload
                )
            )
        }
        val serverReel = res.video ?: throw IllegalStateException("Server did not return created reel.")
        cacheStore.replaceLocalReelWithServer(payload.clientReelId, serverReel)
        cacheStore.outboxDao.deleteByClientId(item.clientId)
        OutboxMediaStore.deleteLocalFiles(item.localMediaPath, item.localThumbPath)
        OutboxEventBus.emit(OutboxSyncEvent.ReelSynced(payload.clientReelId, serverReel))
        return ProcessOutcome.DONE
    }

    private suspend fun handleCreateStatus(
        item: OutboxActionEntity,
        cloudName: String,
        uploadPreset: String
    ): ProcessOutcome {
        val payload = statusPayloadAdapter.fromJson(item.payloadJson)
            ?: throw IllegalStateException("Corrupted status outbox payload")

        var remoteMediaUrl = payload.remoteMediaUrl
        if (remoteMediaUrl.isBlank() && item.localMediaPath.isNotBlank() && payload.mediaType != "text") {
            val file = File(item.localMediaPath)
            if (!file.exists()) {
                throw IllegalStateException("Local status media file is missing.")
            }
            val uri = Uri.fromFile(file)
            remoteMediaUrl = if (payload.mediaType == "video") {
                CloudinaryUploader.uploadVideoWithBackendFallback(
                    context = applicationContext,
                    videoUri = uri,
                    cloudName = cloudName,
                    uploadPreset = uploadPreset,
                    uploadType = "status",
                    onProgress = { p -> emitProgress(item, (0.05f + p * 0.85f).coerceIn(0.05f, 0.90f)) }
                ).getOrThrow()
            } else {
                emitProgress(item, 0.30f)
                CloudinaryUploader.uploadImageWithBackendFallback(
                    context = applicationContext,
                    imageUri = uri,
                    cloudName = cloudName,
                    uploadPreset = uploadPreset,
                    uploadType = "status"
                ).getOrThrow()
            }
            val updatedPayload = payload.copy(remoteMediaUrl = remoteMediaUrl)
            cacheStore.outboxDao.upsert(item.copy(payloadJson = statusPayloadAdapter.toJson(updatedPayload)))
        }

        val res = ApiClient.withColdStartRetry {
            ApiClient.service().createStatus(
                CreateStatusRequest(
                    mediaType = payload.mediaType,
                    mediaUrl = remoteMediaUrl,
                    thumbnailUrl = payload.remoteThumbUrl,
                    clientStatusId = payload.clientStatusId,
                    text = payload.text,
                    backgroundColor = payload.backgroundColor
                )
            )
        }
        val serverStatus = res.status ?: throw IllegalStateException("Server did not return created status.")
        cacheStore.replaceLocalStatusWithServer(payload.clientStatusId, serverStatus)
        cacheStore.outboxDao.deleteByClientId(item.clientId)
        OutboxMediaStore.deleteLocalFiles(item.localMediaPath, item.localThumbPath)
        OutboxEventBus.emit(OutboxSyncEvent.StatusSynced(payload.clientStatusId, serverStatus))
        return ProcessOutcome.DONE
    }

    private suspend fun handleSendMessage(
        item: OutboxActionEntity,
        cloudName: String,
        uploadPreset: String
    ): ProcessOutcome {
        val payload = messagePayloadAdapter.fromJson(item.payloadJson)
            ?: throw IllegalStateException("Corrupted message outbox payload")

        var remoteMediaUrl = payload.remoteMediaUrl
        if (remoteMediaUrl.isBlank() && item.localMediaPath.isNotBlank() && payload.messageType != "text") {
            val file = File(item.localMediaPath)
            if (!file.exists()) {
                throw IllegalStateException("Local attachment file is missing.")
            }
            val uri = Uri.fromFile(file)
            remoteMediaUrl = when (payload.messageType) {
                "video" -> CloudinaryUploader.uploadVideoWithBackendFallback(
                    context = applicationContext,
                    videoUri = uri,
                    cloudName = cloudName,
                    uploadPreset = uploadPreset,
                    uploadType = "chat",
                    onProgress = { p -> emitProgress(item, (0.05f + p * 0.85f).coerceIn(0.05f, 0.90f)) }
                ).getOrThrow()
                "audio" -> CloudinaryUploader.uploadAudioWithBackendFallback(
                    context = applicationContext,
                    audioUri = uri,
                    fileNameHint = payload.fileName.ifBlank { "weapp_voice.m4a" },
                    cloudName = cloudName,
                    uploadPreset = uploadPreset,
                    durationSec = payload.audioDurationSec,
                    onProgress = { p -> emitProgress(item, (0.08f + p * 0.84f).coerceIn(0.08f, 0.92f)) }
                ).getOrThrow()
                "document" -> CloudinaryUploader.uploadDocumentWithBackendFallback(
                    context = applicationContext,
                    docUri = uri,
                    cloudName = cloudName,
                    uploadPreset = uploadPreset
                ).getOrThrow().first
                else -> CloudinaryUploader.uploadImageWithBackendFallback(
                    context = applicationContext,
                    imageUri = uri,
                    cloudName = cloudName,
                    uploadPreset = uploadPreset,
                    uploadType = "chat"
                ).getOrThrow()
            }
            val updatedPayload = payload.copy(remoteMediaUrl = remoteMediaUrl)
            cacheStore.outboxDao.upsert(item.copy(payloadJson = messagePayloadAdapter.toJson(updatedPayload)))
        }

        if (payload.messageType == "audio") {
            emitProgress(item, 0.94f)
        }
        val res = ApiClient.withColdStartRetry {
            ApiClient.service().sendChatMessage(
                chatId = payload.chatId,
                body = SendMessageRequest(
                    text = payload.text,
                    messageType = payload.messageType,
                    mediaUrl = remoteMediaUrl,
                    fileName = payload.fileName,
                    mimeType = payload.mimeType,
                    audioDurationSec = payload.audioDurationSec,
                    waveform = payload.waveform,
                    replyToMessageId = payload.replyToMessageId,
                    replyToSenderName = payload.replyToSenderName,
                    replyToText = payload.replyToText,
                    clientMessageId = payload.clientMessageId
                )
            )
        }
        val serverMsg = res.message ?: throw IllegalStateException("Server did not return sent message.")
        cacheStore.replaceLocalMessageWithServer(payload.clientMessageId, serverMsg)
        cacheStore.outboxDao.deleteByClientId(item.clientId)
        OutboxMediaStore.deleteLocalFiles(item.localMediaPath, item.localThumbPath)
        OutboxEventBus.emit(OutboxSyncEvent.MessageSynced(payload.clientMessageId, payload.chatId, serverMsg))
        return ProcessOutcome.DONE
    }

    private suspend fun handlePhotoUpdate(
        item: OutboxActionEntity,
        cloudName: String,
        uploadPreset: String
    ): ProcessOutcome {
        val payload = photoPayloadAdapter.fromJson(item.payloadJson)
            ?: throw IllegalStateException("Corrupted photo update payload")
        val file = File(item.localMediaPath)
        if (!file.exists()) throw IllegalStateException("Local photo file is missing.")

        val uploadedUrl = CloudinaryUploader.uploadImageWithBackendFallback(
            context = applicationContext,
            imageUri = Uri.fromFile(file),
            cloudName = cloudName,
            uploadPreset = uploadPreset,
            uploadType = if (payload.isCover) "cover" else "profile"
        ).getOrThrow()

        val me = ApiClient.withColdStartRetry { ApiClient.service().getMe().user }
            ?: throw IllegalStateException("Unable to load account details.")

        val updatedReq = UpdateAccountRequest(
            displayName = me.displayName,
            username = me.username,
            email = me.email,
            phone = me.phone,
            dateOfBirth = me.dateOfBirth,
            gender = me.gender,
            countryCode = me.countryCode,
            countryName = me.countryName,
            countryFlag = me.countryFlag,
            currencyCode = me.currencyCode,
            state = me.state,
            city = me.city,
            bio = me.bio,
            website = me.website,
            work = me.work,
            education = me.education,
            relationshipStatus = me.relationshipStatus,
            photoUrl = if (payload.isCover) me.photoUrl else uploadedUrl,
            coverPhotoUrl = if (payload.isCover) uploadedUrl else me.coverPhotoUrl
        )
        ApiClient.withColdStartRetry { ApiClient.service().updateAccountDetails(updatedReq) }
        cacheStore.outboxDao.deleteByClientId(item.clientId)
        OutboxMediaStore.deleteLocalFiles(item.localMediaPath, item.localThumbPath)
        OutboxEventBus.emit(OutboxSyncEvent.PhotoSynced(payload.isCover, uploadedUrl))
        return ProcessOutcome.DONE
    }

    private fun emitProgress(item: OutboxActionEntity, progress: Float) {
        OutboxEventBus.emit(
            OutboxSyncEvent.Progress(
                actionType = item.actionType,
                clientId = item.clientId,
                chatId = extractChatId(item),
                progress = progress
            )
        )
    }

    private fun extractChatId(item: OutboxActionEntity): String {
        if (item.actionType != OutboxActionType.SEND_MESSAGE) return ""
        return runCatching { messagePayloadAdapter.fromJson(item.payloadJson)?.chatId.orEmpty() }.getOrDefault("")
    }

    private suspend fun markEntityFailed(item: OutboxActionEntity, error: String) {
        when (item.actionType) {
            OutboxActionType.CREATE_POST -> cacheStore.updatePostSync(item.clientId, LocalSyncState.FAILED, 0f, error)
            OutboxActionType.CREATE_REEL -> cacheStore.updateReelSync(item.clientId, LocalSyncState.FAILED, 0f, error)
            OutboxActionType.CREATE_STATUS -> cacheStore.updateStatusSync(item.clientId, LocalSyncState.FAILED, 0f, error)
            OutboxActionType.SEND_MESSAGE -> cacheStore.updateMessageSync(item.clientId, LocalSyncState.FAILED, 0f, error)
        }
    }

    companion object {
        private const val WORK_NAME = "weapp_outbox_sync"
        private const val MAX_ATTEMPTS = 3

        fun enqueue(context: Context, replace: Boolean = false) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<OutboxSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.SECONDS)
                .build()
            val policy = if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(WORK_NAME, policy, request)
        }

        fun cancelAll(context: Context) {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(WORK_NAME)
        }
    }
}
