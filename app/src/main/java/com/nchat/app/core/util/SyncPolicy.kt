package com.nchat.app.core.util

/**
 * When the app is allowed to ask the server "what changed?" again.
 *
 * Phase 5, client half. Nothing here talks to the network, nothing here is wired into the running
 * app yet: the sync that would consume it needs `?since=` on the list endpoints, which is Phase 6.
 * This is the decision half, written now because it is the half that can be proven on a desktop.
 *
 * The rules, from docs/PHASE_5_SYNC_DESIGN.md §4:
 *
 * - **Offline means no attempt at all.** A timer that fires into a tunnel costs battery and learns
 *   nothing. The transition back to online is the trigger, so it is the caller's job to ask.
 * - **Exponential backoff, capped**: 2 s, 8 s, 30 s, 2 min, 10 min, then 15 min forever.
 * - **A ceiling per run**, so a phone left open on a broken server does not spin: [MAX_PER_RUN]
 *   attempts, after which the list is simply "as of last time" until the app runs again or a
 *   successful sync resets the count.
 * - **The count survives a restart.** Without that, killing and reopening the app turns a
 *   fifteen-minute backoff back into two seconds, which is the same as having no backoff at all.
 * - **Success clears everything.** One good answer means the ladder starts from the bottom.
 *
 * Retry is for *reads* only: writes already have the outbox, with its own ceiling and its own
 * visible failed state (OutboxStore).
 *
 * ## Which clock, and why
 *
 * Deadlines are **wall-clock instants** (`System.currentTimeMillis`), not a monotonic counter. They
 * have to be written to disk and read back by a later process, and the only source that survives a
 * reboot and a process death is the wall clock — `SystemClock.elapsedRealtime` restarts at zero when
 * the phone restarts, so a deadline expressed in it would mean nothing after a reboot.
 *
 * A wall clock is nevertheless treated as *evidence, not truth*, because the user can change it and
 * a phone with a flat battery can come back with a different idea of the time. Three rules:
 *
 * 1. **A deadline more than [MAX_WAIT_MILLIS] away is not believed.** That is either a clock that
 *    was wrong when the failure was recorded, or one that has since moved back past it. Either way
 *    the honest answer is "try now", not "wait four years".
 * 2. **A clock that has moved backwards by more than [CLOCK_REWIND_TOLERANCE_MILLIS] does not
 *    gate the ladder.** Without this, setting the date a month back would silence the list until
 *    the phone caught up. A small rewind (an NTP correction) is ignored, so the ladder behaves
 *    normally through the ordinary jitter.
 * 3. **The ladder depth is never trusted to a timestamp.** [SyncAttempts.failures] is a count, so
 *    it survives any clock at all; only *when* the next attempt may happen is derived from time.
 *
 * A reboot is therefore harmless: the count and the deadline are both on disk, the clock comes back
 * from the RTC where it was, and the ladder carries on where it left off. The per-run ceiling is
 * deliberately **not** persisted — it exists to stop one run spinning, and a new run is a new
 * chance.
 */
object SyncPolicy {

    /**
     * The ladder, in milliseconds. The last step repeats for every later failure — a phone that
     * has been failing for an hour should not be retrying every second, and a phone that has been
     * failing for a day should not stop trying.
     *
     * Private on purpose: a `LongArray` handed out from here could be rewritten by any caller, and
     * one flattened ladder would silence the backoff for the whole app. [ladderMillis] is the
     * read-only view, and it is a copy.
     */
    private val BACKOFF_MILLIS = longArrayOf(2_000L, 8_000L, 30_000L, 120_000L, 600_000L, 900_000L)

    /** Attempts per collection, per app run, before the list is left "as of last time". */
    const val MAX_PER_RUN: Int = 6

    /**
     * The longest wait that is believed. A deadline further away than this says more about the
     * phone's clock than about the server's health, so the collection is allowed to try again.
     */
    const val MAX_WAIT_MILLIS: Long = 24L * 60L * 60L * 1000L

    /**
     * How far the clock may go backwards before it is treated as "the clock was changed" rather
     * than as ordinary drift. Five minutes covers an NTP correction and a hand-set timezone fix
     * without letting a real rewind slide.
     */
    const val CLOCK_REWIND_TOLERANCE_MILLIS: Long = 5L * 60L * 1000L

    /** The ladder as data, for a log line, a settings screen or a test. A copy — never the array. */
    val ladderMillis: List<Long> get() = BACKOFF_MILLIS.toList()

    /** The wait after the [failures]-th consecutive failure (1-based). */
    fun backoffAfter(failures: Int): Long {
        if (failures <= 0) return 0L
        val index = (failures - 1).coerceAtMost(BACKOFF_MILLIS.lastIndex)
        return BACKOFF_MILLIS[index]
    }

    /**
     * Whether a collection may be asked for now.
     *
     * [attemptsThisRun] is deliberately separate from [SyncAttempts.failures]: the first is
     * forgotten when the process dies, the second is not, and conflating them would either make
     * the ceiling reset on every launch or make the ladder permanent.
     */
    fun shouldAttempt(
        state: SyncAttempts,
        nowMillis: Long,
        online: Boolean,
        attemptsThisRun: Int = 0
    ): Boolean {
        if (!online) return false
        if (attemptsThisRun >= MAX_PER_RUN) return false
        if (state.failures <= 0) return true
        // The clock is evidence, not truth: a deadline it cannot plausibly support is not obeyed.
        if (clockWentBackwards(state, nowMillis)) return true
        if (state.nextAttemptAtMillis - nowMillis > MAX_WAIT_MILLIS) return true
        return !state.waiting(nowMillis)
    }

    /**
     * True when [nowMillis] is earlier than the recorded last attempt by more than the tolerance —
     * i.e. the phone's clock was changed rather than having drifted. A fresh state (nothing
     * recorded yet) is never "backwards".
     */
    fun clockWentBackwards(previous: SyncAttempts, nowMillis: Long): Boolean =
        previous.lastAttemptAtMillis > 0L &&
            nowMillis < previous.lastAttemptAtMillis - CLOCK_REWIND_TOLERANCE_MILLIS

    /** One good answer: the ladder goes back to the bottom. */
    fun afterSuccess(nowMillis: Long): SyncAttempts = SyncAttempts(
        failures = 0,
        nextAttemptAtMillis = 0L,
        lastAttemptAtMillis = nowMillis
    )

    /**
     * One failed answer: the next attempt waits further away than the last one did.
     *
     * The new deadline is measured from [nowMillis], so a run that happens *after* the clock was
     * moved back re-anchors itself to the new clock: the ladder keeps its depth, and its remaining
     * wait is honest again from that moment on.
     */
    fun afterFailure(previous: SyncAttempts, nowMillis: Long): SyncAttempts {
        val failures = previous.failures + 1
        return SyncAttempts(
            failures = failures,
            nextAttemptAtMillis = nowMillis + backoffAfter(failures),
            lastAttemptAtMillis = nowMillis
        )
    }

    /**
     * A skipped attempt (still offline, or the ceiling reached): nothing is written, so nothing is
     * lost — the state that says "wait until then" stays exactly as it was.
     */
    fun afterSkip(previous: SyncAttempts): SyncAttempts = previous
}

/**
 * Consecutive failures for one collection, as persisted.
 *
 * Zero failures and a zero [nextAttemptAtMillis] is the fresh state: try as soon as the app is
 * online. Every field is needed after a restart, which is why this — and not an in-memory counter —
 * is what the store keeps.
 */
data class SyncAttempts(
    val failures: Int = 0,
    val nextAttemptAtMillis: Long = 0L,
    val lastAttemptAtMillis: Long = 0L
) {
    /** Fresh state: never attempted, or last attempt succeeded. */
    val idle: Boolean get() = failures == 0

    /** Nothing may be tried before this instant, by the raw tokens. See [SyncPolicy.shouldAttempt]. */
    fun waiting(nowMillis: Long): Boolean = failures > 0 && nowMillis < nextAttemptAtMillis
}
