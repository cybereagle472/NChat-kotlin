package com.nchat.app.core.util

import java.util.Calendar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The owner's rule of 2026-11-30: the clock follows the phone, the way WhatsApp's does — never the
 * app's own idea, and never `13:05` on a phone that is set to twelve hours.
 */
class TimeFormatTest {

    @After
    fun restore() {
        TimeFormat.use24Hour = false
    }

    /** An instant at [hour]:[minute] today, in this machine's zone — the app formats in the zone. */
    private fun at(hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun aPhoneSetToTwelveHoursNeverShowsThirteenOClock() {
        TimeFormat.use24Hour = false
        assertEquals("1:05 PM", TimeFormat.clock(at(13, 5)))
        assertEquals("12:05 AM", TimeFormat.clock(at(0, 5)))
        assertEquals("12:05 PM", TimeFormat.clock(at(12, 5)))
        assertEquals("9:30 AM", TimeFormat.clock(at(9, 30)))
    }

    @Test
    fun aPhoneSetToTwentyFourHoursKeepsTheSuffixOff() {
        TimeFormat.use24Hour = true
        assertEquals("13:05", TimeFormat.clock(at(13, 5)))
        assertEquals("00:05", TimeFormat.clock(at(0, 5)))
        assertEquals("09:30", TimeFormat.clock(at(9, 30)))
    }

    @Test
    fun theSameInstantIsWrittenInEachPhonesOwnZone() {
        // Formatting uses the phone's zone by construction; what is pinned here is that the app
        // never bends the instant itself. A stamp is the same number everywhere it is read.
        val instant = at(21, 45)
        val inKarachi = "21:45"
        TimeFormat.use24Hour = true
        assertEquals(inKarachi, TimeFormat.clock(instant))
        assertTrue("the separator is a colon, not a ratio", TimeFormat.clock(instant).contains(":"))
    }
}
