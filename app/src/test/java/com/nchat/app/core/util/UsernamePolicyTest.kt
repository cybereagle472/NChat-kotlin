package com.nchat.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

/**
 * The owner's rule of 2026-11-30: a username is unique and may be changed **once every seven
 * days**. The server is the authority; this is the arithmetic the screen needs to say "you can
 * change it again on 6 Dec" instead of showing a pencil that fails.
 */
class UsernamePolicyTest {

    private val day = 24L * 60 * 60 * 1000

    @Test
    fun aHandleIsLowercaseLettersDigitsAndUnderscores() {
        assertEquals("alice_one", UsernamePolicy.sanitize("  Alice_One "))
        assertEquals("alicesmith", UsernamePolicy.sanitize("@Alice Smith!"))
        assertTrue(UsernamePolicy.isValid("abc"))
        assertTrue(UsernamePolicy.isValid("a".repeat(20)))
        assertFalse(UsernamePolicy.isValid("ab"))
        assertFalse(UsernamePolicy.isValid("a".repeat(21)))
        assertFalse(UsernamePolicy.isValid("has space"))
        assertFalse(UsernamePolicy.isValid("dash-ed"))
    }

    @Test
    fun theServersDateWinsOverThePhonesArithmetic() {
        val server = "2026-12-06T10:00:00.000Z"
        val stored = "2026-11-01T10:00:00.000Z"
        assertEquals(IsoTime.parse(server), UsernamePolicy.allowedAt(server, stored))
    }

    @Test
    fun withoutAServerDateTheLastChangeIsSevenDays() {
        val changed = "2026-11-29T10:00:00.000Z"
        assertEquals(IsoTime.parse(changed) + UsernamePolicy.COOLDOWN_MILLIS, UsernamePolicy.allowedAt(null, changed))
        assertEquals(7L, UsernamePolicy.COOLDOWN_MILLIS / day)
    }

    @Test
    fun anAccountThatNeverChoseOneCanChooseNow() {
        assertNull(UsernamePolicy.allowedAt(null, null))
        assertTrue(UsernamePolicy.canChange(null))
    }

    @Test
    fun theWeekIsNotOverUntilTheMomentPasses() {
        val allowedAt = 1_800_000_000_000L
        assertFalse(UsernamePolicy.canChange(allowedAt, allowedAt - 1000))
        assertTrue(UsernamePolicy.canChange(allowedAt, allowedAt))
        assertTrue(UsernamePolicy.canChange(allowedAt, allowedAt + 1000))
    }

    @Test
    fun theMessageNamesTheDayInThePhonesOwnCalendar() {
        val allowedAt = IsoTime.parse("2026-12-06T09:00:00.000Z")
        assertEquals(
            "6 Dec 2026",
            UsernamePolicy.formatDay(allowedAt, TimeZone.getTimeZone("UTC"), Locale.UK)
        )
        val fiveAndAHalfDaysBefore = allowedAt - (5L * day + 12 * 60 * 60 * 1000)
        assertEquals(
            "You can change it again in 6 days, on 6 Dec 2026.",
            UsernamePolicy.lockedMessage(allowedAt, fiveAndAHalfDaysBefore)
        )
    }

    @Test
    fun theLastDayIsSaidInWordsRatherThanNumbers() {
        val allowedAt = 1_800_000_000_000L
        val message = UsernamePolicy.lockedMessage(allowedAt, allowedAt - 2 * 60 * 60 * 1000)
        assertTrue(message, message.startsWith("You can change it again tomorrow"))
    }
}
