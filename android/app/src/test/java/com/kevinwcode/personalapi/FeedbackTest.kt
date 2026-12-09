package com.kevinwcode.personalapi

import org.junit.Assert.assertEquals
import org.junit.Test

class FeedbackTest {
    @Test
    fun namesTheMakerOnce() {
        assertEquals("App: 0.21-rework · Phone: Samsung SM-S911B · Android 15 (API 35)",
            Feedback.details("0.21-rework", "samsung", "SM-S911B", "15", 35))
        assertEquals("App: 0.21-rework · Phone: Google Pixel 8 · Android 16 (API 36)",
            Feedback.details("0.21-rework", "Google", "Pixel 8", "16", 36))
        assertEquals("App: 0.21-rework · Phone: OnePlus CPH2449 · Android 14 (API 34)",
            Feedback.details("0.21-rework", "OnePlus", "OnePlus CPH2449", "14", 34))
    }

    @Test
    fun copesWithMissingValues() {
        assertEquals("App: unknown · Phone: unknown · Android ? (API 29)", Feedback.details(null, "", null, null, 29))
    }
}
