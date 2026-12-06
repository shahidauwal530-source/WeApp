package com.example

import com.example.data.BackgroundSyncMode
import com.example.data.CloudinaryUrlOptimizer
import com.example.data.EfficiencyPolicy
import com.example.data.ImageQualityMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EfficiencyAndPaginationTest {

    @Test
    fun `reels auto-play only runs on Wi-Fi when savers are off and autoPlay pref is on`() {
        assertTrue(
            EfficiencyPolicy.canAutoPlayReels(
                dataSaver = false,
                batterySaver = false,
                userAutoPlayPref = true,
                isOnWifi = true
            )
        )
        assertFalse(
            EfficiencyPolicy.canAutoPlayReels(
                dataSaver = false,
                batterySaver = false,
                userAutoPlayPref = true,
                isOnWifi = false
            )
        )
        assertFalse(
            EfficiencyPolicy.canAutoPlayReels(
                dataSaver = true,
                batterySaver = false,
                userAutoPlayPref = true,
                isOnWifi = true
            )
        )
        assertFalse(
            EfficiencyPolicy.canAutoPlayReels(
                dataSaver = false,
                batterySaver = true,
                userAutoPlayPref = true,
                isOnWifi = true
            )
        )
    }

    @Test
    fun `combined Data Saver and Battery Saver enforces lowest quality, no auto-download, and zero background sync`() {
        assertTrue(EfficiencyPolicy.isCombinedUltraMode(dataSaver = true, batterySaver = true))
        assertEquals(ImageQualityMode.LOWEST, EfficiencyPolicy.imageQuality(dataSaver = true, batterySaver = true))
        assertEquals(ImageQualityMode.LOW, EfficiencyPolicy.imageQuality(dataSaver = true, batterySaver = false))
        assertEquals(ImageQualityMode.LOW, EfficiencyPolicy.imageQuality(dataSaver = false, batterySaver = true))
        assertEquals(ImageQualityMode.HIGH, EfficiencyPolicy.imageQuality(dataSaver = false, batterySaver = false))

        assertFalse(EfficiencyPolicy.canAutoDownload(dataSaver = true, batterySaver = false))
        assertFalse(EfficiencyPolicy.canAutoDownload(dataSaver = false, batterySaver = true))
        assertTrue(EfficiencyPolicy.canAutoDownload(dataSaver = false, batterySaver = false))

        assertEquals(
            BackgroundSyncMode.DISABLED,
            EfficiencyPolicy.backgroundSyncMode(dataSaver = true, batterySaver = true)
        )
        assertEquals(
            BackgroundSyncMode.BATTERY_30_MIN,
            EfficiencyPolicy.backgroundSyncMode(dataSaver = false, batterySaver = true)
        )
        assertEquals(
            BackgroundSyncMode.NORMAL,
            EfficiencyPolicy.backgroundSyncMode(dataSaver = false, batterySaver = false)
        )

        assertTrue(EfficiencyPolicy.shouldReduceAnimations(dataSaver = false, batterySaver = true))
        assertFalse(EfficiencyPolicy.shouldReduceAnimations(dataSaver = true, batterySaver = false))
    }

    @Test
    fun `cloudinary optimizer injects WebP and width 800 or lowest transformations`() {
        val rawImg = "https://res.cloudinary.com/demo/image/upload/v17000000/weapp/photo.jpg"
        assertEquals(
            "https://res.cloudinary.com/demo/image/upload/f_auto,q_auto,w_800,c_limit/v17000000/weapp/photo.jpg",
            CloudinaryUrlOptimizer.optimizeImageUrl(rawImg, ImageQualityMode.HIGH)
        )
        assertEquals(
            "https://res.cloudinary.com/demo/image/upload/f_webp,q_auto:low,w_480,c_limit/v17000000/weapp/photo.jpg",
            CloudinaryUrlOptimizer.optimizeImageUrl(rawImg, ImageQualityMode.LOW)
        )
        assertEquals(
            "https://res.cloudinary.com/demo/image/upload/f_webp,q_auto:eco,w_320,c_limit/v17000000/weapp/photo.jpg",
            CloudinaryUrlOptimizer.optimizeImageUrl(rawImg, ImageQualityMode.LOWEST)
        )

        val rawVideo = "https://res.cloudinary.com/demo/video/upload/v17000000/weapp/reel.mp4"
        assertEquals(
            "https://res.cloudinary.com/demo/video/upload/f_mp4,q_auto,w_720,c_limit/v17000000/weapp/reel.mp4",
            CloudinaryUrlOptimizer.optimizeVideoUrl(rawVideo, dataSaver = false, batterySaver = false)
        )
        assertEquals(
            "https://res.cloudinary.com/demo/video/upload/f_mp4,q_auto:eco,w_480,c_limit/v17000000/weapp/reel.mp4",
            CloudinaryUrlOptimizer.optimizeVideoUrl(rawVideo, dataSaver = true, batterySaver = true)
        )

        val nonCloudinary = "https://example.com/static/pic.png"
        assertEquals(nonCloudinary, CloudinaryUrlOptimizer.optimizeImageUrl(nonCloudinary, ImageQualityMode.LOWEST))
    }
}
