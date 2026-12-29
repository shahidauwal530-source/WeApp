package com.example.data

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

object MediaSaveUtils {

    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .build()
    }

    suspend fun saveMediaToPhone(
        context: Context,
        mediaUrl: String,
        mediaType: String,
        fileNameHint: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanUrl = mediaUrl.trim()
        if (!cleanUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid or insecure media URL."))
        }

        val normalizedType = mediaType.trim().lowercase(Locale.ROOT)
        val guessedExt = when (normalizedType) {
            "image" -> guessExtension(cleanUrl, "jpg")
            "video" -> guessExtension(cleanUrl, "mp4")
            "audio" -> guessExtension(cleanUrl, "m4a")
            else -> guessExtension(fileNameHint.ifBlank { cleanUrl }, "pdf")
        }
        val cleanBaseName = fileNameHint
            .trim()
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .takeIf { it.isNotBlank() }
            ?: "weapp_${System.currentTimeMillis()}.$guessedExt"
        val finalFileName = if (cleanBaseName.contains('.')) cleanBaseName else "$cleanBaseName.$guessedExt"

        val mimeType = when (normalizedType) {
            "image" -> if (guessedExt == "png") "image/png" else if (guessedExt == "webp") "image/webp" else "image/jpeg"
            "video" -> "video/mp4"
            "audio" -> when (guessedExt) {
                "mp3" -> "audio/mpeg"
                "ogg" -> "audio/ogg"
                "aac" -> "audio/aac"
                else -> "audio/mp4"
            }
            else -> when (guessedExt) {
                "pdf" -> "application/pdf"
                "txt" -> "text/plain"
                else -> "application/octet-stream"
            }
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext runCatching {
                val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                    ?: throw IllegalStateException("Download service unavailable.")
                val req = DownloadManager.Request(Uri.parse(cleanUrl))
                    .setTitle(finalFileName)
                    .setMimeType(mimeType)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, finalFileName)
                manager.enqueue(req)
                finalFileName
            }
        }

        runCatching {
            val request = Request.Builder().url(cleanUrl).get().build()
            downloadClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Download failed (${resp.code}).")
                }
                val body = resp.body ?: throw IllegalStateException("Empty media response.")
                val resolver = context.contentResolver

                val (collectionUri, relativePath) = when (normalizedType) {
                    "image" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_PICTURES}/WeApp"
                    "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MOVIES}/WeApp"
                    "audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MUSIC}/WeApp"
                    else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_DOWNLOADS}/WeApp"
                }

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, finalFileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }

                val itemUri = resolver.insert(collectionUri, values)
                    ?: throw IllegalStateException("Could not create MediaStore entry.")

                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        body.byteStream().copyTo(out)
                    } ?: throw IllegalStateException("Unable to open destination file stream.")

                    val finishedValues = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    resolver.update(itemUri, finishedValues, null, null)
                } catch (e: Exception) {
                    resolver.delete(itemUri, null, null)
                    throw e
                }
                finalFileName
            }
        }
    }

    private fun guessExtension(urlOrName: String, fallback: String): String {
        val clean = urlOrName.substringBefore('?').substringBefore('#')
        val ext = clean.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return if (ext in setOf("jpg", "jpeg", "png", "webp", "mp4", "mp3", "m4a", "aac", "ogg", "pdf", "txt")) {
            ext
        } else {
            fallback
        }
    }
}
