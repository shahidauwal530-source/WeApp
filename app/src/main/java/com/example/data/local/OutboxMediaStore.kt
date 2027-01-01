package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

data class PreparedOutboxMedia(
    val localMediaPath: String,
    val localThumbPath: String,
    val mimeType: String
)

object OutboxMediaStore {
    const val MAX_UPLOAD_IMAGE_DIMENSION_PX = 1600
    const val UPLOAD_IMAGE_QUALITY = 80
    const val THUMBNAIL_MAX_DIMENSION_PX = 360

    private fun outboxDir(context: Context): File =
        File(context.applicationContext.filesDir, "outbox").apply { mkdirs() }

    suspend fun prepareImageForOutbox(
        context: Context,
        sourceUri: Uri,
        clientId: String
    ): PreparedOutboxMedia? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = outboxDir(context)
            val compressedFile = File(dir, "img_${clientId}.jpg")
            val thumbFile = File(dir, "thumb_${clientId}.jpg")

            val rawBytes = readUriBytes(context, sourceUri) ?: return@runCatching null
            val bitmap = decodeScaledBitmap(rawBytes, MAX_UPLOAD_IMAGE_DIMENSION_PX)
                ?: return@runCatching null
            val rotated = rotateByExifIfNeeded(rawBytes, bitmap)

            FileOutputStream(compressedFile).use { out ->
                rotated.compress(Bitmap.CompressFormat.JPEG, UPLOAD_IMAGE_QUALITY, out)
            }

            val thumbBitmap = scaleDownIfNeeded(rotated, THUMBNAIL_MAX_DIMENSION_PX)
            FileOutputStream(thumbFile).use { out ->
                thumbBitmap.compress(Bitmap.CompressFormat.JPEG, 70, out)
            }
            if (thumbBitmap !== rotated) thumbBitmap.recycle()
            if (!rotated.isRecycled) rotated.recycle()

            PreparedOutboxMedia(
                localMediaPath = compressedFile.absolutePath,
                localThumbPath = thumbFile.absolutePath,
                mimeType = "image/jpeg"
            )
        }.getOrNull()
    }

    suspend fun prepareVideoForOutbox(
        context: Context,
        sourceUri: Uri,
        clientId: String
    ): PreparedOutboxMedia? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = outboxDir(context)
            val rawMime = context.contentResolver.getType(sourceUri)?.trim()?.lowercase().orEmpty()
            val rawName = if (sourceUri.scheme == "file") {
                File(sourceUri.path ?: "").name.lowercase()
            } else {
                sourceUri.lastPathSegment.orEmpty().lowercase()
            }
            val (ext, mimeType) = when {
                rawMime == "video/quicktime" || rawName.endsWith(".mov") -> "mov" to "video/quicktime"
                rawMime == "video/webm" || rawName.endsWith(".webm") -> "webm" to "video/webm"
                rawMime == "video/3gpp" || rawName.endsWith(".3gp") -> "3gp" to "video/3gpp"
                else -> "mp4" to "video/mp4"
            }
            val copyFile = File(dir, "vid_${clientId}.$ext")
            val thumbFile = File(dir, "thumb_${clientId}.jpg")

            if (sourceUri.scheme == "file" && !sourceUri.path.isNullOrBlank()) {
                val src = File(sourceUri.path!!)
                if (!src.exists()) return@runCatching null
                src.copyTo(copyFile, overwrite = true)
            } else {
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(copyFile).use { output -> input.copyTo(output) }
                } ?: return@runCatching null
            }

            // Generate instant video poster thumbnail from first frame
            val retriever = MediaMetadataRetriever()
            val thumbSaved = try {
                retriever.setDataSource(copyFile.absolutePath)
                val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) {
                    val thumb = scaleDownIfNeeded(frame, THUMBNAIL_MAX_DIMENSION_PX)
                    FileOutputStream(thumbFile).use { out ->
                        thumb.compress(Bitmap.CompressFormat.JPEG, 72, out)
                    }
                    if (thumb !== frame) thumb.recycle()
                    frame.recycle()
                    true
                } else {
                    false
                }
            } catch (_: Exception) {
                false
            } finally {
                runCatching { retriever.release() }
            }

            PreparedOutboxMedia(
                localMediaPath = copyFile.absolutePath,
                localThumbPath = if (thumbSaved && thumbFile.exists()) thumbFile.absolutePath else "",
                mimeType = mimeType
            )
        }.getOrNull()
    }

    fun deleteLocalFiles(mediaPath: String?, thumbPath: String?) {
        runCatching {
            if (!mediaPath.isNullOrBlank() && mediaPath.contains("/outbox/")) {
                File(mediaPath).delete()
            }
        }
        runCatching {
            if (!thumbPath.isNullOrBlank() && thumbPath.contains("/outbox/")) {
                File(thumbPath).delete()
            }
        }
    }

    private fun readUriBytes(context: Context, uri: Uri): ByteArray? {
        return if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            File(uri.path!!).takeIf { it.exists() }?.readBytes()
        } else {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }
    }

    private fun decodeScaledBitmap(rawBytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        val outMax = maxOf(bounds.outWidth, bounds.outHeight)
        if (outMax <= 0) return null
        var sample = 1
        while (outMax / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts) ?: return null
        val scaled = scaleDownIfNeeded(decoded, maxDim)
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / largest.toFloat()
        val targetW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun rotateByExifIfNeeded(rawBytes: ByteArray, bitmap: Bitmap): Bitmap {
        val degrees = runCatching {
            rawBytes.inputStream().use { stream ->
                when (ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            }
        }.getOrDefault(0f)
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }
}
