package com.akira.island.gemini

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GeminiSseParserTest {
    @Test
    fun extractsTextFromValidSsePayload() {
        val payload = """{"candidates":[{"content":{"parts":[{"text":"Привет, "},{"text":"мир!"}]}}]}"""
        assertEquals("Привет, мир!", GeminiClient.extractSseTextChunk(payload))
    }

    @Test
    fun ignoresDoneAndMalformedLines() {
        assertNull(GeminiClient.extractSseTextChunk("[DONE]"))
        assertNull(GeminiClient.extractSseTextChunk(""))
        assertNull(GeminiClient.extractSseTextChunk("{not-json"))
    }

    @Test
    fun sanitizesModelName() {
        assertEquals("gemini-2.5-flash", GeminiClient.sanitizeModel("gemini-2.5-flash"))
        assertEquals("gemini-2.5-flash", GeminiClient.sanitizeModel("bad/model?x=1"))
    }
}
