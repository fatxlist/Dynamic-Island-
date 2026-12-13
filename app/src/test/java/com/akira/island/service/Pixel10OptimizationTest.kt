package com.akira.island.service

import android.os.BatteryManager
import com.akira.island.data.IslandSettings
import com.akira.island.data.fittedToCutout
import com.akira.island.island.effectiveFxFps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Pixel10OptimizationTest {
    @Test
    fun vrrFrameRatePrioritizesMotionAndCapsIdle() {
        assertEquals(120f, requestedOverlayFrameRate(moving = true, fxActive = true, fxFps = 60))
        assertEquals(30f, requestedOverlayFrameRate(moving = false, fxActive = true, fxFps = 30))
        assertEquals(60f, requestedOverlayFrameRate(moving = false, fxActive = true, fxFps = 0))
        assertEquals(0f, requestedOverlayFrameRate(moving = false, fxActive = false, fxFps = 60))
    }

    @Test
    fun thermalThrottleCapsHighFxRatesTo30Fps() {
        assertEquals(30, effectiveFxFps(60, expanded = true, previewActive = false, thermalThrottled = true))
        assertEquals(30, effectiveFxFps(0, expanded = true, previewActive = false, thermalThrottled = true))
        assertEquals(30, effectiveFxFps(30, expanded = true, previewActive = false, thermalThrottled = true))
    }

    @Test
    fun cutoutFitCentersAndSizesCapsuleAroundPunchHole() {
        val base = IslandSettings(notch = true, offsetX = 12)
        val fitted = base.fittedToCutout(
            cutoutLeftPx = 504,
            cutoutTopPx = 28,
            cutoutRightPx = 576,
            cutoutBottomPx = 100,
            screenWidthPx = 1080,
            density = 2.625f,
        )
        assertFalse(fitted.notch)
        assertEquals(0, fitted.fineOffsetX)
        assertTrue((fitted.fineHeight ?: 0) in 280..440)
        assertTrue((fitted.fineWidth ?: 0) >= 1040)
        assertTrue(fitted.cameraGap in 24..56)

        assertEquals(base, base.fittedToCutout(0, 0, 0, 0, 1080, 2.625f))
    }

    @Test
    fun promotedLiveExtrasRecognizeProgressStyleAndCriticalText() {
        val promoted = parsePromotedLiveExtras(
            template = "android.app.Notification\$ProgressStyle",
            requestPromoted = false,
            shortCriticalText = " 4 min ",
        )
        assertTrue(promoted.promoted)
        assertEquals("4 min", promoted.criticalText)

        val flagOnly = parsePromotedLiveExtras(template = null, requestPromoted = true, shortCriticalText = "  ")
        assertTrue(flagOnly.promoted)
        assertNull(flagOnly.criticalText)
    }

    @Test
    fun shadeDetectionSupportsAndroid17SceneContainerIds() {
        assertTrue(ShadeDetection.isPanel("com.android.systemui:id/scene_container_root", "androidx.compose.ui.platform.ComposeView"))
        assertTrue(ShadeDetection.isPanel("com.android.systemui:id/shade_window_root", "android.widget.FrameLayout"))
        assertFalse(ShadeDetection.isPanel("com.android.systemui:id/navigation_bar_view", "android.widget.FrameLayout"))
        assertFalse(ShadeDetection.isPanel("com.android.systemui:id/keyguard_status_view", "android.widget.FrameLayout"))
    }

    @Test
    fun chargeLimitDetectsPixel80PercentStop() {
        assertTrue(isChargeLimited(plugged = BatteryManager.BATTERY_PLUGGED_AC, status = BatteryManager.BATTERY_STATUS_NOT_CHARGING, level = 80))
        assertFalse(isChargeLimited(plugged = BatteryManager.BATTERY_PLUGGED_AC, status = BatteryManager.BATTERY_STATUS_CHARGING, level = 80))
        assertFalse(isChargeLimited(plugged = 0, status = BatteryManager.BATTERY_STATUS_NOT_CHARGING, level = 80))
        assertFalse(isChargeLimited(plugged = BatteryManager.BATTERY_PLUGGED_AC, status = BatteryManager.BATTERY_STATUS_NOT_CHARGING, level = 55))
    }

    @Test
    fun pixelNowPlayingParsesOngoingAsTracksOnly() {
        assertEquals("Midnight City by M83", parsePixelNowPlaying("com.google.android.as", ongoing = true, title = "Midnight City by M83"))
        assertNull(parsePixelNowPlaying("com.google.android.as", ongoing = false, title = "Midnight City by M83"))
        assertNull(parsePixelNowPlaying("com.spotify.music", ongoing = true, title = "Midnight City by M83"))
        assertNull(parsePixelNowPlaying("com.google.android.as", ongoing = true, title = "Listening for music"))
    }
}
