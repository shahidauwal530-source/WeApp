package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

enum class ImageQualityMode {
    HIGH,
    LOW,
    LOWEST
}

enum class BackgroundSyncMode {
    NORMAL,
    BATTERY_30_MIN,
    DISABLED
}

object EfficiencyPolicy {
    const val BATTERY_SYNC_INTERVAL_MS: Long = 30L * 60L * 1000L
    const val MAX_UPLOAD_IMAGE_WIDTH_PX: Int = 1600
    const val MAX_UPLOAD_IMAGE_BYTES: Int = 1_500 * 1024
    const val REEL_MAX_SHORT_SIDE_PX: Int = 720
    const val REEL_STANDARD_LOW_BITRATE_BPS: Int = 1_400_000
    const val REEL_SAVER_BITRATE_BPS: Int = 850_000
    const val REEL_LOWEST_BITRATE_BPS: Int = 550_000

    fun isCombinedUltraMode(dataSaver: Boolean, batterySaver: Boolean): Boolean =
        dataSaver && batterySaver

    fun imageQuality(dataSaver: Boolean, batterySaver: Boolean): ImageQualityMode = when {
        dataSaver && batterySaver -> ImageQualityMode.LOWEST
        dataSaver || batterySaver -> ImageQualityMode.LOW
        else -> ImageQualityMode.HIGH
    }

    fun canAutoPlayReels(
        dataSaver: Boolean,
        batterySaver: Boolean,
        userAutoPlayPref: Boolean,
        isOnWifi: Boolean
    ): Boolean {
        if (dataSaver || batterySaver) return false
        if (!userAutoPlayPref) return false
        return isOnWifi
    }

    fun canAutoDownload(dataSaver: Boolean, batterySaver: Boolean): Boolean =
        !dataSaver && !batterySaver

    fun shouldReduceAnimations(dataSaver: Boolean, batterySaver: Boolean): Boolean =
        batterySaver || (dataSaver && batterySaver)

    fun backgroundSyncMode(dataSaver: Boolean, batterySaver: Boolean): BackgroundSyncMode = when {
        dataSaver && batterySaver -> BackgroundSyncMode.DISABLED
        batterySaver -> BackgroundSyncMode.BATTERY_30_MIN
        else -> BackgroundSyncMode.NORMAL
    }

    fun reelTargetBitrateBps(dataSaver: Boolean, batterySaver: Boolean): Int = when {
        dataSaver && batterySaver -> REEL_LOWEST_BITRATE_BPS
        dataSaver || batterySaver -> REEL_SAVER_BITRATE_BPS
        else -> REEL_STANDARD_LOW_BITRATE_BPS
    }
}

object CloudinaryUrlOptimizer {
    private const val IMAGE_UPLOAD_MARKER = "/image/upload/"
    private const val VIDEO_UPLOAD_MARKER = "/video/upload/"

    fun optimizeImageUrl(
        rawUrl: String,
        quality: ImageQualityMode = ImageQualityMode.HIGH
    ): String {
        val url = rawUrl.trim()
        if (!url.contains("res.cloudinary.com", ignoreCase = true) ||
            !url.contains(IMAGE_UPLOAD_MARKER)
        ) {
            return url
        }

        val transform = when (quality) {
            ImageQualityMode.HIGH -> "f_auto,q_auto,w_800,c_limit"
            ImageQualityMode.LOW -> "f_webp,q_auto:low,w_480,c_limit"
            ImageQualityMode.LOWEST -> "f_webp,q_auto:eco,w_320,c_limit"
        }

        return injectOrReplaceTransform(url, IMAGE_UPLOAD_MARKER, transform)
    }

    fun optimizeVideoUrl(
        rawUrl: String,
        dataSaver: Boolean,
        batterySaver: Boolean
    ): String {
        val url = rawUrl.trim()
        if (!url.contains("res.cloudinary.com", ignoreCase = true) ||
            !url.contains(VIDEO_UPLOAD_MARKER)
        ) {
            return url
        }

        val transform = when {
            dataSaver && batterySaver -> "f_mp4,q_auto:eco,w_480,c_limit"
            dataSaver || batterySaver -> "f_mp4,q_auto:low,w_540,c_limit"
            else -> "f_mp4,q_auto,w_720,c_limit"
        }

        return injectOrReplaceTransform(url, VIDEO_UPLOAD_MARKER, transform)
    }

    private fun injectOrReplaceTransform(url: String, marker: String, transform: String): String {
        val idx = url.indexOf(marker)
        if (idx < 0) return url
        val prefix = url.substring(0, idx + marker.length)
        val suffix = url.substring(idx + marker.length)
        if (suffix.isBlank()) return url

        val firstSlash = suffix.indexOf('/')
        val firstSegment = if (firstSlash > 0) suffix.substring(0, firstSlash) else ""
        val isExistingTransform = firstSegment.isNotBlank() &&
            !firstSegment.matches(Regex("^v\\d+$")) &&
            (firstSegment.contains(",") ||
                firstSegment.startsWith("f_") ||
                firstSegment.startsWith("q_") ||
                firstSegment.startsWith("w_") ||
                firstSegment.startsWith("c_"))

        val cleanedSuffix = if (isExistingTransform && firstSlash > 0) {
            suffix.substring(firstSlash + 1)
        } else {
            suffix
        }
        return "$prefix$transform/$cleanedSuffix"
    }
}

suspend fun compressImageToWebpMax200Kb(
    context: Context,
    uri: Uri,
    maxWidthPx: Int = EfficiencyPolicy.MAX_UPLOAD_IMAGE_WIDTH_PX,
    maxBytes: Int = EfficiencyPolicy.MAX_UPLOAD_IMAGE_BYTES
): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return@runCatching null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxWidthPx * 2) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        var bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
            ?: return@runCatching null

        val rotationDegrees = runCatching {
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

        if (rotationDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) bitmap.recycle()
            bitmap = rotated
        }

        if (bitmap.width > maxWidthPx) {
            val scale = maxWidthPx.toFloat() / bitmap.width.toFloat()
            val targetH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bitmap, maxWidthPx, targetH, true)
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }

        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

        var workingBitmap = bitmap
        var bestBytes: ByteArray? = null

        for (scalePass in 0..2) {
            var quality = if (scalePass == 0) 82 else 68
            while (quality >= 25) {
                val out = ByteArrayOutputStream()
                workingBitmap.compress(format, quality, out)
                val compressed = out.toByteArray()
                bestBytes = compressed
                if (compressed.size <= maxBytes) {
                    if (workingBitmap !== bitmap) workingBitmap.recycle()
                    if (!bitmap.isRecycled) bitmap.recycle()
                    return@runCatching compressed
                }
                quality -= 12
            }

            if (scalePass < 2 && workingBitmap.width > 360) {
                val nextWidth = (workingBitmap.width * 0.78f).roundToInt().coerceAtLeast(320)
                val nextHeight = (workingBitmap.height * (nextWidth.toFloat() / workingBitmap.width))
                    .roundToInt().coerceAtLeast(1)
                val smaller = Bitmap.createScaledBitmap(workingBitmap, nextWidth, nextHeight, true)
                if (workingBitmap !== bitmap) workingBitmap.recycle()
                workingBitmap = smaller
            }
        }

        if (workingBitmap !== bitmap) workingBitmap.recycle()
        if (!bitmap.isRecycled) bitmap.recycle()
        bestBytes
    }.getOrNull()
}

suspend fun encodeCompressedWebpDataUri(
    context: Context,
    uri: Uri,
    maxWidthPx: Int = EfficiencyPolicy.MAX_UPLOAD_IMAGE_WIDTH_PX,
    maxBytes: Int = EfficiencyPolicy.MAX_UPLOAD_IMAGE_BYTES
): String? = withContext(Dispatchers.IO) {
    val compressed = compressImageToWebpMax200Kb(context, uri, maxWidthPx, maxBytes)
        ?: return@withContext null
    val b64 = Base64.encodeToString(compressed, Base64.NO_WRAP)
    "data:image/webp;base64,$b64"
}
