package com.nchat.app.core.util

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Every server timestamp the app reads, parsed the same way and in the same place.
 *
 * What was there before was one `SimpleDateFormat` with the pattern
 * `yyyy-MM-dd'T'HH:mm:ss.SSS'Z'` — which matches exactly one shape of answer. A row written by
 * SQLite's `CURRENT_TIMESTAMP` (`2026-11-30 03:12:45`), a value without milliseconds
 * (`2026-11-30T03:12:45Z`), or one with a numeric offset (`+00:00`) all failed to parse, and the
 * failure was swallowed into `0L`. A message stamped 1970 is drawn at 00:00 (or 05:00, depending
 * on the phone's timezone) on 01/01/1970 — exactly the "cheap, unstructured time" the owner
 * reported on 2026-11-30.
 *
 * The parsed value is always **UTC epoch milliseconds**. Nothing here ever applies a timezone to
 * the number; the screens do that when they format, with the phone's own zone, which is what makes
 * a message sent at 09:00 in Karachi read as 09:00 on that phone and as the matching local hour on
 * a phone in London or New York.
 *
 * `java.time` is avoided on purpose: `minSdk` is 24 and the app does not use core-library
 * desugaring (see [TimeFormat]).
 */
internal object IsoTime {

    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
        isLenient = false
        timeZone = TimeZone.getTimeZone("UTC")
    }

    private val sqlite = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        isLenient = false
        timeZone = TimeZone.getTimeZone("UTC")
    }

    /**
     * [value] as UTC epoch milliseconds, or 0 when it is blank or is not a timestamp.
     *
     * Accepts, all read as UTC unless they carry an offset:
     * `2026-11-30T03:12:45.123Z`, `2026-11-30T03:12:45Z` (and `.12`, `.1`), `2026-11-30T03:12:45`
     * (no zone — the API has always sent UTC), `2026-11-30T03:12:45+00:00` / `-05:00`,
     * `2026-11-30 03:12:45`, and a bare epoch in milliseconds or seconds.
     */
    fun parse(value: String?): Long {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty()) return 0L
        // A number is already an instant: milliseconds, or seconds when it is short enough.
        raw.toLongOrNull()?.let { number ->
            return when {
                number <= 0L -> 0L
                number < 100_000_000_000L -> number * 1000L
                else -> number
            }
        }

        val (body, offsetMinutes) = splitOffset(raw)
        val text = body.substringBefore('.')
        val parsed = synchronized(iso) { runCatching { iso.parse(text)?.time }.getOrNull() }
            ?: synchronized(sqlite) { runCatching { sqlite.parse(text)?.time }.getOrNull() }
            ?: return 0L
        return parsed - offsetMinutes * 60_000L
    }

    /** Separates a trailing `Z`/`z` or `±HH:MM`/`±HHMM` from the rest, in minutes east of UTC. */
    private fun splitOffset(raw: String): Pair<String, Int> {
        if (raw.endsWith("Z") || raw.endsWith("z")) return raw.dropLast(1) to 0
        val sign = maxOf(raw.lastIndexOf('+'), raw.lastIndexOf('-'))
        // The date itself has two dashes, so an offset sign can only be the last one of them, and
        // only when it comes after the `T`/space.
        val separator = maxOf(raw.indexOf('T'), raw.indexOf(' '))
        if (separator < 0 || sign <= separator) return raw to 0
        val zone = raw.substring(sign + 1)
        val hours = zone.takeWhile { it.isDigit() }.toIntOrNull() ?: return raw to 0
        val minutes = zone.dropWhile { it.isDigit() }.dropWhile { it == ':' }.takeWhile { it.isDigit() }
            .toIntOrNull() ?: 0
        val magnitude = hours * 60 + minutes
        return raw.substring(0, sign) to if (raw[sign] == '-') -magnitude else magnitude
    }
}
