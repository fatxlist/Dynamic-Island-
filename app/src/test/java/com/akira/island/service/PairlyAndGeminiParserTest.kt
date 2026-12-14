package com.akira.island.service

import com.akira.island.core.GeminiLiveStatus
import com.akira.island.core.PairlyState
import org.junit.Assert.assertEquals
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
}
