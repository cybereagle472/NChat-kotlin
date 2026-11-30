package com.nchat.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The shapes a server timestamp has arrived in, pinned.
 *
 * The owner's report of 2026-11-30 ("the time stamp is cheap… it should be real time accurate")
 * led here: one pattern was accepted and everything else became 1970, which is drawn as 00:00 on
 * 01/01/1970 — a time nobody sent.
 */
class IsoTimeTest {

    private val instant = 1_764_472_365_000L // 2025-11-30T03:12:45Z

    @Test
    fun everyShapeTheServerUsesIsTheSameInstant() {
        val same = listOf(
            "2025-11-30T03:12:45.000Z",
            "2025-11-30T03:12:45Z",
            "2025-11-30T03:12:45.1Z",
            "2025-11-30T03:12:45",
            "2025-11-30 03:12:45",
            "2025-11-30T03:12:45+00:00",
            "2025-11-30T05:12:45+02:00",
            "2025-11-30T03:12:45+0000",
            "1764472365000",
            "1764472365"
        )
        for (value in same) {
            assertEquals(value, instant, IsoTime.parse(value))
        }
    }

    @Test
    fun aWestOfUtcOffsetIsAddedBack() {
        // 22:12:45 in New York (-05:00) is 03:12:45 UTC the next day.
        assertEquals(instant, IsoTime.parse("2025-11-29T22:12:45-05:00"))
    }

    @Test
    fun nothingElseIsPretendedToBe1970() {
        for (value in listOf(null, "", "   ", "yesterday", "2025-13-45T99:99:99Z", "0", "-5")) {
            assertEquals("$value", 0L, IsoTime.parse(value))
        }
    }
}
