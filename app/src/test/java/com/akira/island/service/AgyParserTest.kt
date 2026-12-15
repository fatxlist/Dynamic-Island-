package com.akira.island.service

import com.akira.island.core.AgyAgentState
import com.akira.island.core.AgyFeedEntry
import com.akira.island.core.AgyPhase
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgyParserTest {
    private fun state(
        key: String = "0|com.agy|1|null|1",
        pkg: String = AgyParser.PKG_AGY,
        convId: String = "conv-1",
        phase: AgyPhase = AgyPhase.THINKING,
        startedAt: Long = 1_000L,
        seq: Long = 1L,
        activeId: String = "turn-1",
        postTime: Long = 1_500L,
    ) = AgyAgentState(
        key = key,
        pkg = pkg,
        convId = convId,
        title = "Fix build",
        phase = phase,
        stage = "Working",
        startedAt = startedAt,
        seq = seq,
        activeId = activeId,
        thinking = "Checking logs",
        response = if (phase == AgyPhase.RESPONSE || phase == AgyPhase.DONE) "Done fixing" else "",
        truncated = false,
        otherCount = 0,
        entries = emptyList(),
        postTime = postTime,
        open = null,
        icon = null,
    )

    @Test
    fun detectsPackagesChannelsAndVersions() {
        assertTrue(isAgyPackage("com.agy"))
        assertTrue(isAgyPackage("com.agy.dev"))
        assertFalse(isAgyPackage("com.other.app"))

        assertTrue(isAgyIslandNotification("com.agy", "other_channel", version = 1))
        assertTrue(isAgyIslandNotification("com.agy.dev", AgyParser.CHANNEL_WORKING, version = 0))
        assertTrue(isAgyIslandNotification("com.agy", AgyParser.CHANNEL_FINISHED, version = 0))
        assertFalse(isAgyIslandNotification("com.agy", "other_channel", version = 0))
        assertFalse(isAgyIslandNotification("com.other", AgyParser.CHANNEL_WORKING, version = 1))
    }

    @Test
    fun parsesStructuredExtrasAndPreservesActiveIdAcrossPhases() {
        val longThinking = "t".repeat(700)
        val longResponse = "r".repeat(1500)

        val thinking = parseAgyStructured(
            key = "k1",
            pkg = AgyParser.PKG_AGY,
            channelId = AgyParser.CHANNEL_WORKING,
            raw = AgyRawExtras(
                version = 1,
                convId = "uuid-123",
                title = "",
                phase = "THINKING",
                stage = "Explored files",
                startedAt = 10_000L,
                seq = 1L,
                activeId = "planner-42",
                thinking = longThinking,
                response = "",
                truncated = true,
                otherCount = -2,
                entriesJson = """[{"id":"e1","kind":"tool","label":"Worked for 12s","text":"Read Main.kt"}]""",
            ),
            fallbackTitle = "",
            fallbackText = "",
            whenMs = 0L,
            postTime = 10_100L,
            open = null,
            icon = null,
        )

        assertEquals("Antigravity", thinking.title)
        assertEquals("uuid-123", thinking.convId)
        assertEquals(AgyPhase.THINKING, thinking.phase)
        assertEquals("planner-42", thinking.activeId)
        assertEquals(600, thinking.thinking.length)
        assertTrue(thinking.truncated)
        assertEquals(0, thinking.otherCount)
        assertEquals(listOf(AgyFeedEntry("e1", "tool", "Worked for 12s", "Read Main.kt")), thinking.entries)

        val response = parseAgyStructured(
            key = "k1",
            pkg = AgyParser.PKG_AGY_DEV,
            channelId = AgyParser.CHANNEL_WORKING,
            raw = AgyRawExtras(
                version = 1,
                convId = "uuid-123",
                title = "Refactor parser",
                phase = "RESPONSE",
                stage = "Writing response",
                startedAt = 10_000L,
                seq = 2L,
                activeId = "planner-42",
                thinking = "done",
                response = longResponse,
                truncated = true,
                otherCount = 2,
                entriesJson = null,
            ),
            fallbackTitle = "fallback",
            fallbackText = "",
            whenMs = 0L,
            postTime = 15_000L,
            open = null,
            icon = null,
            existing = thinking,
        )

        assertEquals("Refactor parser", response.title)
        assertEquals(AgyPhase.RESPONSE, response.phase)
        assertEquals("planner-42", response.activeId)
        assertEquals(1400, response.response.length)
        assertEquals(2, response.otherCount)

        assertEquals(AgyPhase.TOOLS, parseAgyPhase("TOOLS", null))
        assertEquals(AgyPhase.WAITING_APPROVAL, parseAgyPhase("waiting_approval", null))
        assertEquals(AgyPhase.COMPACTING, parseAgyPhase("COMPACTING", null))
        assertEquals(AgyPhase.DONE, parseAgyPhase(null, AgyParser.CHANNEL_FINISHED))
        assertEquals(AgyPhase.TOOLS, parseAgyPhase(null, AgyParser.CHANNEL_WORKING))
    }

    @Test
    fun parsesEntriesJsonSafelyAndCapsToLastFour() {
        val five = """[
            {"id":"1","kind":"tool","label":"Read","text":"A.kt"},
            {"id":"2","kind":"status","label":"Worked for 5s","text":""},
            {"id":"3","kind":"tool","label":"Edit","text":"B.kt"},
            {"id":"4","kind":"response","label":"Step 1","text":"Updated"},
            {"id":"5","kind":"tool","label":"Test","text":"Passed"}
        ]"""
        val parsed = parseAgyEntriesJson(five)
        assertEquals(4, parsed.size)
        assertEquals(listOf("2", "3", "4", "5"), parsed.map { it.id })
        assertEquals("Worked for 5s", parsed[0].label)

        assertEquals(emptyList<AgyFeedEntry>(), parseAgyEntriesJson(null))
        assertEquals(emptyList<AgyFeedEntry>(), parseAgyEntriesJson("   "))
        assertEquals(emptyList<AgyFeedEntry>(), parseAgyEntriesJson("{not-an-array"))
        assertEquals(emptyList<AgyFeedEntry>(), parseAgyEntriesJson("""[{"id":"x","kind":"tool","label":"","text":""}]"""))
    }

    @Test
    fun doneHoldsForThirtySecondsAndAutoClears() = runBlocking {
        withTimeout(5_000) {
            val flow = MutableStateFlow<AgyAgentState?>(null)
            val waits = Channel<Long>(Channel.UNLIMITED)
            val gates = Channel<Unit>(Channel.UNLIMITED)
            val coord = AgyCoordinator(this, flow, nowMs = { 5_000L }) { ms ->
                waits.send(ms)
                gates.receive()
            }

            coord.onState(state(phase = AgyPhase.DONE, startedAt = 1_000L, postTime = 5_000L, seq = 4L))
            assertNotNull(flow.value)
            assertEquals(AgyPhase.DONE, flow.value?.phase)
            assertEquals(30_000L, waits.receive())

            gates.send(Unit)
            // Let launched coroutine finish clearing state.
            while (flow.value != null) kotlinx.coroutines.yield()
            assertNull(flow.value)
        }
    }

    @Test
    fun doneTimerCancelsImmediatelyOnNewTurnSwipeOrOpeningAgy() = runBlocking {
        withTimeout(5_000) {
            val flow = MutableStateFlow<AgyAgentState?>(null)
            val waits = Channel<Long>(Channel.UNLIMITED)
            val cancelled = Channel<Unit>(Channel.UNLIMITED)
            val coord = AgyCoordinator(this, flow, nowMs = { 5_000L }) { ms ->
                waits.send(ms)
                try {
                    kotlinx.coroutines.awaitCancellation()
                } finally {
                    cancelled.trySend(Unit)
                }
            }

            // 1. Cancelled by new turn
            coord.onState(state(phase = AgyPhase.DONE, seq = 2L))
            assertEquals(30_000L, waits.receive())
            coord.onState(state(phase = AgyPhase.THINKING, startedAt = 6_000L, seq = 1L))
            cancelled.receive()
            assertEquals(AgyPhase.THINKING, flow.value?.phase)

            // 2. Cancelled by swipe/removal
            coord.onState(state(key = "k-done", phase = AgyPhase.DONE, startedAt = 6_000L, seq = 2L))
            assertEquals(30_000L, waits.receive())
            coord.onRemoved("k-done")
            cancelled.receive()
            assertNull(flow.value)

            // 3. Cancelled by opening agy; active working turn is not cleared by foreground
            coord.onState(state(pkg = AgyParser.PKG_AGY_DEV, phase = AgyPhase.TOOLS, startedAt = 7_000L, seq = 1L))
            coord.onForeground(AgyParser.PKG_AGY_DEV)
            assertEquals(AgyPhase.TOOLS, flow.value?.phase)

            coord.onState(state(pkg = AgyParser.PKG_AGY_DEV, phase = AgyPhase.DONE, startedAt = 7_000L, seq = 2L))
            assertEquals(30_000L, waits.receive())
            coord.onForeground(AgyParser.PKG_AGY_DEV)
            cancelled.receive()
            assertNull(flow.value)

            // 4. Stale seq ignored within same turn; initial expired DONE ignored
            coord.onState(state(convId = "c1", startedAt = 8_000L, seq = 5L, phase = AgyPhase.RESPONSE))
            coord.onState(state(convId = "c1", startedAt = 8_000L, seq = 4L, phase = AgyPhase.THINKING))
            assertEquals(AgyPhase.RESPONSE, flow.value?.phase)
            assertEquals(5L, flow.value?.seq)

            val expiredCoord = AgyCoordinator(this, flow, nowMs = { 50_000L }) { ms -> waits.send(ms) }
            expiredCoord.onState(state(key = "k-expired", convId = "c2", phase = AgyPhase.DONE, postTime = 10_000L), initial = true)
            assertTrue(waits.tryReceive().isFailure)
            assertEquals("c1", flow.value?.convId)

            coord.onDisconnected()
            assertNull(flow.value)
        }
    }

    @Test
    fun recoversBlankStructuredResponseFromFallbackEntriesOrSameTurn() {
        val fromFallback = parseAgyStructured(
            key = "k1",
            pkg = AgyParser.PKG_AGY,
            channelId = AgyParser.CHANNEL_FINISHED,
            raw = AgyRawExtras(version = 1, convId = "c1", phase = "DONE", startedAt = 10_000L, seq = 3L, response = ""),
            fallbackTitle = "Title",
            fallbackText = "Fallback reply text",
            whenMs = 0L,
            postTime = 12_000L,
            open = null,
            icon = null,
        )
        assertEquals("Fallback reply text", fromFallback.response)

        val fromEntry = parseAgyStructured(
            key = "k1",
            pkg = AgyParser.PKG_AGY,
            channelId = AgyParser.CHANNEL_WORKING,
            raw = AgyRawExtras(
                version = 1,
                convId = "c1",
                phase = "RESPONSE",
                startedAt = 10_000L,
                seq = 2L,
                response = "",
                entriesJson = """[{"id":"1","kind":"tool","label":"Read","text":"A.kt"},{"id":"2","kind":"response","label":"Reply","text":"Entry reply"}]""",
            ),
            fallbackTitle = "Title",
            fallbackText = "",
            whenMs = 0L,
            postTime = 11_000L,
            open = null,
            icon = null,
        )
        assertEquals("Entry reply", fromEntry.response)

        val sameTurnDone = parseAgyStructured(
            key = "k1",
            pkg = AgyParser.PKG_AGY,
            channelId = AgyParser.CHANNEL_FINISHED,
            raw = AgyRawExtras(version = 1, convId = "c1", phase = "DONE", startedAt = 10_000L, seq = 4L, response = ""),
            fallbackTitle = "Title",
            fallbackText = "",
            whenMs = 0L,
            postTime = 13_000L,
            open = null,
            icon = null,
            existing = fromEntry,
        )
        assertEquals("Entry reply", sameTurnDone.response)

        val newTurnDone = parseAgyStructured(
            key = "k1",
            pkg = AgyParser.PKG_AGY,
            channelId = AgyParser.CHANNEL_FINISHED,
            raw = AgyRawExtras(version = 1, convId = "c1", phase = "DONE", startedAt = 20_000L, seq = 1L, response = ""),
            fallbackTitle = "Title",
            fallbackText = "",
            whenMs = 0L,
            postTime = 21_000L,
            open = null,
            icon = null,
            existing = fromEntry,
        )
        assertEquals("", newTurnDone.response)
    }
}
