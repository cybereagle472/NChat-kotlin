package com.nchat.app.core.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The owner's username rule of 2026-11-30: a handle is **unique**, and it may be **changed once
 * every seven days** — like TikTok.
 *
 * The rule that matters is on the server (`worker/src/routes/users.ts`); this is only its clock, so
 * the app can put the right words on the screen *before* the request — "you can change it again on
 * 6 Dec" instead of a pencil that fails. When the server and the phone disagree, the server wins:
 * its answer carries the exact date, and the app simply shows that.
 *
 * `java.time` is avoided on purpose (`minSdk` 24, no core-library desugaring — see [TimeFormat]).
 */
object UsernamePolicy {

    const val COOLDOWN_DAYS = 7
    const val COOLDOWN_MILLIS = COOLDOWN_DAYS * 24L * 60 * 60 * 1000

    const val MIN_LENGTH = 3
    const val MAX_LENGTH = 20

    /** Lowercase letters, digits and underscores — exactly what the server accepts. */
    private fun isAllowed(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'

    /** What the field sends: no spaces, no capitals, no punctuation. */
    fun sanitize(raw: String): String = raw.trim().lowercase().filter(::isAllowed)

    fun isValid(value: String): Boolean =
        value.length in MIN_LENGTH..MAX_LENGTH && value.all(::isAllowed)

    /**
     * When this account may change its handle again, in UTC epoch milliseconds; `null` means "now,
     * it has never chosen one".
     *
     * The server's own `username_change_allowed_at` is preferred — it is the authority, and it
     * survives a phone whose clock is wrong. The last-change date is the fallback for a payload
     * from an older build.
     */
    fun allowedAt(allowedAtIso: String?, lastChangedIso: String?): Long? {
        val fromServer = IsoTime.parse(allowedAtIso)
        if (fromServer > 0) return fromServer
        val lastChanged = IsoTime.parse(lastChangedIso)
        return if (lastChanged > 0) lastChanged + COOLDOWN_MILLIS else null
    }

    /** True when the pencil may be offered. A missing date means the first choice is free. */
    fun canChange(allowedAtMillis: Long?, now: Long = System.currentTimeMillis()): Boolean =
        allowedAtMillis == null || now >= allowedAtMillis

    /** "6 Dec 2026", in the phone's own zone and language. */
    fun formatDay(
        millis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault()
    ): String {
        val format = SimpleDateFormat("d MMM yyyy", locale)
        format.timeZone = timeZone
        return format.format(Date(millis))
    }

    /** The one sentence the screen shows while the pencil is away. */
    fun lockedMessage(allowedAtMillis: Long, now: Long = System.currentTimeMillis()): String {
        val days = ((allowedAtMillis - now) / (24L * 60 * 60 * 1000)) + 1
        return if (days <= 1) {
            "You can change it again tomorrow, on ${formatDay(allowedAtMillis)}."
        } else {
            "You can change it again in $days days, on ${formatDay(allowedAtMillis)}."
        }
    }
}
