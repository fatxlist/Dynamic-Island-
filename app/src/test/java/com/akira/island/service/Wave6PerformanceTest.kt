package com.akira.island.service

import android.view.Display
import com.akira.island.data.decodeIslandSettings
import com.akira.island.island.nextLyricDelayMs
import com.akira.island.island.nextMinuteDelayMs
import com.akira.island.island.nextSecondDelayMs
import com.akira.island.island.seekBarStepMs
import com.akira.island.island.shouldRunFxClock
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Wave6PerformanceTest {
    @Test
    fun overlayCompositionPausesWhenScreenOffExceptDozeWithoutHideOnAod() {
        assertFalse(shouldRunOverlayComposition(visible = false, screenOn = true, displayState = Display.STATE_ON, hideOnAod = false))
        assertTrue(shouldRunOverlayComposition(visible = true, screenOn = true, displayState = Display.STATE_ON, hideOnAod = true))
        assertFalse(shouldRunOverlayComposition(visible = true, screenOn = false, displayState = Display.STATE_OFF, hideOnAod = false))
        assertTrue(shouldRunOverlayComposition(visible = true, screenOn = false, displayState = Display.STATE_DOZE, hideOnAod = false))
        assertFalse(shouldRunOverlayComposition(visible = true, screenOn = false, displayState = Display.STATE_DOZE_SUSPEND, hideOnAod = true))
    }

    @Test
    fun overlayBandShrinksOnlyWhenCompact() {
        assertEquals(1000, overlayBandPx(false, 100, 20, 50, 1000))
        assertEquals(120, overlayBandPx(true, 100, 20, 50, 1000))
        assertEquals(96, overlayBandPx(true, 0, 20, 96, 1000))
        assertEquals(1000, overlayBandPx(true, 5000, 20, 96, 1000))
    }

    @Test
    fun tiltSamplingRequiresVisibleNonIdleContentAndLiquidGlass() {
        assertTrue(shouldSampleGlassTilt(visible = true, contentVisible = true, liquidGlass = true, enabled = true, reduceEffects = false, screenOn = true))
        assertFalse(shouldSampleGlassTilt(visible = true, contentVisible = false, liquidGlass = true, enabled = true, reduceEffects = false, screenOn = true))
        assertFalse(shouldSampleGlassTilt(visible = true, contentVisible = true, liquidGlass = true, enabled = true, reduceEffects = false, screenOn = false))
        assertFalse(shouldSampleGlassTilt(visible = true, contentVisible = true, liquidGlass = false, enabled = true, reduceEffects = false, screenOn = true))
    }

    @Test
    fun batteryTelemetryAndPollingGateToExpandedOrAdaptiveEta() {
        assertFalse(shouldReadBatteryTelemetry(expanded = false, screenOn = true, charging = true))
        assertTrue(shouldReadBatteryTelemetry(expanded = true, screenOn = true, charging = true))
        assertFalse(shouldReadBatteryTelemetry(expanded = true, screenOn = false, charging = true))

        assertTrue(shouldQueryChargeTimeRemaining(expanded = true, screenOn = true, charging = true, level = 50, adaptiveEta = false, levelOrPlugChanged = false))
        assertTrue(shouldQueryChargeTimeRemaining(expanded = false, screenOn = true, charging = true, level = 50, adaptiveEta = true, levelOrPlugChanged = true))
        assertFalse(shouldQueryChargeTimeRemaining(expanded = false, screenOn = true, charging = true, level = 50, adaptiveEta = true, levelOrPlugChanged = false))
        assertFalse(shouldQueryChargeTimeRemaining(expanded = true, screenOn = true, charging = true, level = 100, adaptiveEta = true, levelOrPlugChanged = true))

        assertEquals(0L, batterySampleIntervalMs(active = true, screenOn = true, charging = true, expanded = false, adaptiveEta = false))
        assertEquals(60_000L, batterySampleIntervalMs(active = true, screenOn = true, charging = true, expanded = false, adaptiveEta = true))
        assertEquals(15_000L, batterySampleIntervalMs(active = true, screenOn = true, charging = true, expanded = true, adaptiveEta = true))
        assertEquals(0L, batterySampleIntervalMs(active = true, screenOn = false, charging = true, expanded = true, adaptiveEta = true))
    }

    @Test
    fun fxClockPausesWhenServiceOverlayIsHiddenUnlessPreviewing() {
        assertFalse(shouldRunFxClock(subscribers = 1, previewSubscribers = 0, screenOn = true, serviceRunning = true, overlayVisible = false))
        assertTrue(shouldRunFxClock(subscribers = 1, previewSubscribers = 0, screenOn = true, serviceRunning = true, overlayVisible = true))
        assertTrue(shouldRunFxClock(subscribers = 1, previewSubscribers = 1, screenOn = true, serviceRunning = true, overlayVisible = false))
        assertTrue(shouldRunFxClock(subscribers = 1, previewSubscribers = 0, screenOn = true, serviceRunning = false, overlayVisible = false))
    }

    @Test
    fun phaseAlignedDelaysHitExactMinuteSecondAndLyricBoundaries() {
        assertEquals(60_025L, nextMinuteDelayMs(120_000L))
        assertEquals(1_025L, nextMinuteDelayMs(179_000L))

        assertEquals(1_015L, nextSecondDelayMs(nowMs = 5_000L, anchorMs = 1_000L, countDown = false))
        assertEquals(265L, nextSecondDelayMs(nowMs = 5_750L, anchorMs = 1_000L, countDown = false))
        assertEquals(1_015L, nextSecondDelayMs(nowMs = 4_000L, anchorMs = 10_000L, countDown = true))
        assertEquals(265L, nextSecondDelayMs(nowMs = 4_750L, anchorMs = 10_000L, countDown = true))

        assertEquals(2_012L, nextLyricDelayMs(posMs = 10_000L, nextLineMs = 12_000L, speed = 1f))
        assertEquals(1_012L, nextLyricDelayMs(posMs = 10_000L, nextLineMs = 12_000L, speed = 2f))
        assertEquals(1_000L, seekBarStepMs(durationMs = 180_000L, reduceEffects = true))
        assertEquals(450L, seekBarStepMs(durationMs = 180_000L, reduceEffects = false))
    }

    @Test
    fun clockScreenParserColonFastPathMatchesOriginalBehavior() {
        assertNull(ClockScreenParser.find("Downloading update 45%"))
        assertNull(ClockScreenParser.parse("12345"))
        assertEquals(299_000L, ClockScreenParser.find("Осталось 4:59"))
        assertEquals(65_230L, ClockScreenParser.parse("01:05,23"))
    }

    @Test
    fun settingsFastPathAndLegacyMigrationProduceExpectedValues() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
        val modern = json.decodeIslandSettings("""{"evCharging":false,"evWifi":true}""")
        assertFalse(modern.evCharging)
        assertTrue(modern.evWifi)

        val legacy = json.decodeIslandSettings("""{"evChargeStart":false,"evChargeStop":false,"evWifiOn":false,"evWifiOff":true}""")
        assertFalse(legacy.evCharging)
        assertTrue(legacy.evWifi)
    }
}
