package com.example.data

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import java.io.File

val LocalImageQualityMode = staticCompositionLocalOf { ImageQualityMode.HIGH }
val LocalAutoDownloadEnabled = staticCompositionLocalOf { true }

object WeAppImageLoader {
    @Volatile
    private var instance: ImageLoader? = null

    fun get(context: Context): ImageLoader {
        return instance ?: synchronized(this) {
            instance ?: buildLoader(context.applicationContext).also { instance = it }
        }
    }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    fun clearCache(context: Context) {
        val loader = get(context)
        loader.memoryCache?.clear()
        loader.diskCache?.clear()
    }

    private fun buildLoader(appContext: Context): ImageLoader {
        val cacheDir = File(appContext.cacheDir, "weapp_image_cache").apply { mkdirs() }
        return ImageLoader.Builder(appContext)
            .memoryCache {
                MemoryCache.Builder(appContext)
                    .maxSizePercent(0.22)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir)
                    .maxSizeBytes(120L * 1024L * 1024L)
                    .build()
            }
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .respectCacheHeaders(false)
            .crossfade(220)
            .build()
    }
}

@Composable
fun rememberWeAppImageRequest(
    rawUrl: String,
    manualLoadOverride: Boolean = false,
    thumbnailUrl: String = ""
): ImageRequest {
    val context = LocalContext.current
    val qualityMode = LocalImageQualityMode.current
    val autoDownload = LocalAutoDownloadEnabled.current
    val isLocalFile = remember(rawUrl) {
        rawUrl.startsWith("file://", ignoreCase = true) ||
            rawUrl.startsWith("content://", ignoreCase = true) ||
            rawUrl.startsWith("/")
    }
    val resolvedUrl = remember(rawUrl, qualityMode, isLocalFile) {
        if (isLocalFile) rawUrl else CloudinaryUrlOptimizer.optimizeImageUrl(rawUrl, qualityMode)
    }
    val allowNetwork = isLocalFile || autoDownload || manualLoadOverride || !resolvedUrl.startsWith("http", ignoreCase = true)
    val thumbKey = remember(thumbnailUrl, qualityMode) {
        if (thumbnailUrl.isNotBlank()) CloudinaryUrlOptimizer.optimizeImageUrl(thumbnailUrl, ImageQualityMode.LOWEST) else ""
    }

    return remember(resolvedUrl, allowNetwork, qualityMode, thumbKey) {
        ImageRequest.Builder(context)
            .data(if (resolvedUrl.startsWith("/")) File(resolvedUrl) else resolvedUrl)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(if (allowNetwork) CachePolicy.ENABLED else CachePolicy.READ_ONLY)
            .apply {
                if (thumbKey.isNotBlank()) {
                    placeholderMemoryCacheKey(thumbKey)
                }
            }
            .crossfade(220)
            .build()
    }
}
