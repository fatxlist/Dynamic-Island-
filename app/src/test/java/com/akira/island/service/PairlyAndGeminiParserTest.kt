package com.akira.island.service

import android.view.accessibility.AccessibilityWindowInfo
import com.akira.island.core.GeminiLiveStatus
import com.akira.island.core.GeminiPhase
import com.akira.island.core.GeminiTaskKind
import com.akira.island.core.PairlyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairlyAndGeminiParserTest {
    @Test
    fun detectsGeminiLiveAndIgnoresPlainGoogleSearch() {
        assertEquals(
            GeminiLiveStatus.LISTENING,
            parseGeminiLiveFields(
                pkg = GeminiLiveMonitor.PKG_GSA,
                channelId = "gemini_live",
                ongoing = true,
                title = "Gemini Live",
                text = "Listening…",
                actionTitles = listOf("Pause", "End"),
            ),
        )
        assertEquals(
            GeminiLiveStatus.PAUSED,
            parseGeminiLiveFields(
                pkg = GeminiLiveMonitor.PKG_BARD,
                channelId = "live",
                ongoing = true,
                title = "Gemini Live",
                text = "На паузе",
                actionTitles = listOf("Продолжить", "Завершить"),
            ),
        )
        assertNull(
            parseGeminiLiveFields(
                pkg = GeminiLiveMonitor.PKG_GSA,
                channelId = "weather",
                ongoing = true,
                title = "Погода сейчас",
                text = "+12°C, ясно",
                actionTitles = emptyList(),
            ),
        )
    }

    @Test
    fun parsesStructuredAndFallbackPairlyData() {
        val structured = parsePairlyStructured(
            key = "pairly-key",
            pkg = PairlyParser.PAIRLY_PACKAGE,
            f = PairlyStructuredFields(
                stateStr = "ONGOING",
                pairNumber = "2",
                discipline = "Сети ЭВМ",
                teacher = "Иванов И.И.",
                room = "305",
                address = "",
                mode = "Очно",
                timeStart = "10:15",
                timeEnd = "11:45",
                startMs = 1_000L,
                endMs = 2_000L,
                progress = 0.5f,
                isReplaced = true,
                oldDiscipline = "Математика",
                homework = "Лаб 3",
                topic = "TCP/IP",
                accentArgb = 0xFF2563EB.toInt(),
                nextPairNumber = "3",
                nextDiscipline = "ОС",
                nextRoom = "412",
                nextTimeStart = "12:00",
                todayCount = 4,
                isPreview = false,
            ),
            fallbackTitle = "fallback",
            whenMs = 2_000L,
            postTime = 500L,
            open = null,
            addTaskAction = null,
            replacementsAction = null,
            attendanceAction = null,
            dismissAction = null,
            icon = null,
        )
        assertEquals(PairlyState.ONGOING, structured.state)
        assertEquals("2", structured.pairNumber)
        assertEquals("Сети ЭВМ", structured.discipline)
        assertTrue(structured.isReplaced)
        assertEquals("Математика", structured.oldDiscipline)
        assertEquals("ОС", structured.nextDiscipline)

        val fallback = parsePairlyFallback(
            key = "pairly-key",
            pkg = PairlyParser.PAIRLY_PACKAGE,
            title = "Перемена · 3 пара",
            text = "каб. 410",
            progress = 300,
            progressMax = 1000,
            whenMs = 9_000L,
            postTime = 1_000L,
            open = null,
            dismissAction = null,
            icon = null,
        )
        assertNotNull(fallback)
        assertEquals(PairlyState.RECESS, fallback!!.state)
        assertEquals(0.3f, fallback.progress, 0.001f)
    }

    @Test
    fun detectsPowerButtonAssistantWindowAndAudioPhases() {
        assertTrue(
            isGeminiAssistantWindow(
                pkg = GeminiLiveMonitor.PKG_GSA,
                cls = "android.widget.FrameLayout",
                windowType = AccessibilityWindowInfo.TYPE_SYSTEM,
                title = null,
            ),
        )
        assertTrue(
            isGeminiAssistantWindow(
                pkg = GeminiLiveMonitor.PKG_GSA,
                cls = "com.google.android.apps.gsa.nga.engine.viss.NgaVoiceInteractionSessionService",
                windowType = AccessibilityWindowInfo.TYPE_APPLICATION,
                title = null,
            ),
        )
        assertFalse(
            isGeminiAssistantWindow(
                pkg = GeminiLiveMonitor.PKG_GSA,
                cls = "com.google.android.apps.search.googleapp.activity.GoogleAppActivity",
                windowType = AccessibilityWindowInfo.TYPE_APPLICATION,
                title = "Google",
            ),
        )

        assertEquals(
            GeminiPhase.INVOKING,
            resolveGeminiOverlayPhase(true, false, false, false, false, null),
        )
        assertEquals(
            GeminiPhase.LISTENING,
            resolveGeminiOverlayPhase(true, false, true, false, false, GeminiPhase.INVOKING),
        )
        assertEquals(
            GeminiPhase.THINKING,
            resolveGeminiOverlayPhase(true, false, false, false, false, GeminiPhase.LISTENING),
        )
        assertEquals(
            GeminiPhase.SPEAKING,
            resolveGeminiOverlayPhase(true, false, false, false, true, GeminiPhase.THINKING),
        )
        assertNull(resolveGeminiOverlayPhase(false, false, true, false, false, GeminiPhase.LISTENING))

        assertEquals(
            GeminiLiveStatus.SPEAKING,
            resolveGeminiLiveAudioStatus(GeminiLiveStatus.LISTENING, micActive = false, assistantSpeaking = true, audioSyncEnabled = true),
        )
        assertEquals(
            GeminiLiveStatus.PAUSED,
            resolveGeminiLiveAudioStatus(GeminiLiveStatus.PAUSED, micActive = false, assistantSpeaking = true, audioSyncEnabled = true),
        )
    }

    @Test
    fun detectsGeminiTasksAudioAndShizukuLogs() {
        assertEquals(
            GeminiTaskKind.DEEP_RESEARCH,
            parseGeminiTaskFields(
                pkg = GeminiLiveMonitor.PKG_BARD,
                channelId = "research",
                ongoing = true,
                title = "Deep Research in progress",
                text = "Analyzing 18 sources",
                progress = 30,
                max = 100,
                indeterminate = false,
            ),
        )
        assertEquals(
            GeminiTaskKind.GENERATION,
            parseGeminiTaskFields(
                pkg = GeminiLiveMonitor.PKG_BARD,
                channelId = "gen",
                ongoing = true,
                title = "Generating image with Imagen",
                text = "Creating…",
                progress = 0,
                max = 0,
                indeterminate = true,
            ),
        )
        assertTrue(
            isGeminiReminderConfirmation(
                pkg = GeminiLiveMonitor.PKG_BARD,
                ongoing = false,
                title = "Reminder set",
                text = "Buy milk at 18:00",
            ),
        )
        assertTrue(isGeminiAudioSession(GeminiLiveMonitor.PKG_BARD, "Audio Overview", "Gemini"))
        assertFalse(isGeminiAudioSession(GeminiLiveMonitor.PKG_GSA, "News", "Podcast"))

        assertEquals(1, parseVoiceInteractionLogLine("D VoiceInteractionManagerService: showSession for user 0"))
        assertEquals(0, parseVoiceInteractionLogLine("D NgaVoiceInteractionSession: onHide()"))
        assertNull(parseVoiceInteractionLogLine("I ActivityManager: Start proc 1234"))
    }
}
