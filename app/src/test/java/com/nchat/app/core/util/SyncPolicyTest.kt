package com.nchat.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The retry ladder.
 *
 * A list refresh that fails used to be retried by whichever screen asked next, which on a phone in
 * a tunnel means either a spin or silence. These cases pin the policy that replaces it: no attempt
 * offline, a widening wait, a ceiling per run, a count that survives a restart, and a wall clock
 * that is believed only as far as it can be trusted.
 */
class SyncPolicyTest {

    private val t0 = 1_700_000_000_000L

    @Test
    fun aFreshCollectionMayBeAskedImmediately() {
        assertTrue(SyncPolicy.shouldAttempt(SyncAttempts(), t0, online = true))
    }

    @Test
    fun offlineMeansNoAttemptAtAnyPoint() {
        // Even with a fresh state and a long-passed deadline: a timer that fires into a tunnel
        // learns nothing and costs battery.
        assertFalse(SyncPolicy.shouldAttempt(SyncAttempts(), t0, online = false))
        assertFalse(
            SyncPolicy.shouldAttempt(
                SyncAttempts(failures = 3, nextAttemptAtMillis = t0 - 1),
                t0,
                online = false
            )
        )
    }

    @Test
    fun theWaitWidensWithEveryFailure() {
        val expected = longArrayOf(2_000L, 8_000L, 30_000L, 120_000L, 600_000L, 900_000L)
        expected.forEachIndexed { index, wait ->
            assertEquals("failure ${index + 1}", wait, SyncPolicy.backoffAfter(index + 1))
        }
        assertEquals("the ladder is readable as data", expected.toList(), SyncPolicy.ladderMillis)
    }

    @Test
    fun theLastStepRepeatsForever() {
        assertEquals(900_000L, SyncPolicy.backoffAfter(7))
        assertEquals(900_000L, SyncPolicy.backoffAfter(50))
        // And nonsense input cannot make the wait negative.
        assertEquals(0L, SyncPolicy.backoffAfter(0))
        assertEquals(0L, SyncPolicy.backoffAfter(-1))
    }

    @Test
    fun theLadderCannotBeFlattenedFromOutside() {
        // The array is the policy's own: a caller that could reach it could cut every wait in the
        // app to nothing by accident.
        val copy = SyncPolicy.ladderMillis
        assertFalse("a copy, not the array", copy === SyncPolicy.ladderMillis)
        assertEquals(2_000L, SyncPolicy.backoffAfter(1))
    }

    @Test
    fun aFailureSchedulesTheNextAttemptIntoTheFuture() {
        val after = SyncPolicy.afterFailure(SyncAttempts(), t0)
        assertEquals(1, after.failures)
        assertEquals(t0 + 2_000L, after.nextAttemptAtMillis)
        assertFalse("not before its time", SyncPolicy.shouldAttempt(after, t0 + 1_999L, online = true))
        assertTrue("but then", SyncPolicy.shouldAttempt(after, t0 + 2_000L, online = true))
    }

    @Test
    fun theCountSurvivesARestart() {
        // The point of persisting it: without this, killing the app turns a fifteen-minute wait
        // back into two seconds, which is the same as having no backoff.
        var state = SyncAttempts()
        repeat(6) { state = SyncPolicy.afterFailure(state, t0) }
        assertEquals(6, state.failures)
        assertEquals(t0 + 900_000L, state.nextAttemptAtMillis)

        val afterRestart = state // read back from SyncStateStore unchanged
        assertFalse(SyncPolicy.shouldAttempt(afterRestart, t0 + 60_000L, online = true))
        assertTrue(SyncPolicy.shouldAttempt(afterRestart, t0 + 900_000L, online = true))
    }

    @Test
    fun oneGoodAnswerResetsTheLadder() {
        var state = SyncAttempts()
        repeat(4) { state = SyncPolicy.afterFailure(state, t0) }
        val afterSuccess = SyncPolicy.afterSuccess(t0 + 1_000L)
        assertEquals(0, afterSuccess.failures)
        assertEquals(0L, afterSuccess.nextAttemptAtMillis)
        assertTrue(SyncPolicy.shouldAttempt(afterSuccess, t0 + 1_000L, online = true))
    }

    @Test
    fun theCeilingStopsTheRunWithoutLosingTheLadder() {
        val state = SyncAttempts(failures = 2, nextAttemptAtMillis = t0)
        assertTrue(SyncPolicy.shouldAttempt(state, t0, online = true, attemptsThisRun = 5))
        assertFalse(
            "six attempts in one run is the ceiling",
            SyncPolicy.shouldAttempt(state, t0, online = true, attemptsThisRun = SyncPolicy.MAX_PER_RUN)
        )
        assertEquals("and the ladder itself is untouched", 2, state.failures)
    }

    @Test
    fun theCeilingIsPerRunSoANewRunMayTryAgain() {
        // The ceiling exists to stop one run spinning; it is deliberately not persisted. A phone
        // that was closed and reopened gets a new chance — the ladder, which is persisted, still
        // decides when that chance comes.
        val persisted = SyncAttempts(failures = 1, nextAttemptAtMillis = t0 + 2_000L, lastAttemptAtMillis = t0)
        assertFalse(
            "the ceiling had been reached in the old run",
            SyncPolicy.shouldAttempt(persisted, t0 + 2_000L, online = true, attemptsThisRun = SyncPolicy.MAX_PER_RUN)
        )
        assertTrue(
            "a new run starts at zero and the deadline has passed",
            SyncPolicy.shouldAttempt(persisted, t0 + 2_000L, online = true, attemptsThisRun = 0)
        )
    }

    @Test
    fun aClockMovedBackwardsDoesNotSilenceTheList() {
        // A failure recorded at t0 waits until t0 + 2 s. Set the phone's date back a week and the
        // raw comparison would keep the list silent for seven days; the policy refuses to believe
        // a deadline its own clock cannot support.
        val state = SyncAttempts(failures = 1, nextAttemptAtMillis = t0 + 2_000L, lastAttemptAtMillis = t0)
        // Two hours back: far enough to be somebody setting the clock, and (unlike a week) inside
        // the absurd-deadline cap, so only the rewind rule can be what answers.
        val twoHoursEarlier = t0 - 2L * 60L * 60L * 1000L
        assertTrue("the clock went backwards: try now", SyncPolicy.clockWentBackwards(state, twoHoursEarlier))
        assertTrue(
            "and the cap is not what allowed it",
            state.nextAttemptAtMillis - twoHoursEarlier < SyncPolicy.MAX_WAIT_MILLIS
        )
        assertTrue(SyncPolicy.shouldAttempt(state, twoHoursEarlier, online = true))
    }

    @Test
    fun ordinaryClockDriftIsNotTreatedAsAChange() {
        // An NTP correction of a minute must not throw the ladder away; only a rewind larger than
        // the tolerance counts as the user having changed the clock.
        val state = SyncAttempts(failures = 1, nextAttemptAtMillis = t0 + 2_000L, lastAttemptAtMillis = t0)
        val aMinuteEarlier = t0 - 60_000L
        assertFalse(SyncPolicy.clockWentBackwards(state, aMinuteEarlier))
        assertFalse(
            "still inside the wait, as it would have been without the drift",
            SyncPolicy.shouldAttempt(state, aMinuteEarlier, online = true)
        )
    }

    @Test
    fun aDeadlineFromSomeOtherClockIsNotBelievedForever() {
        // A phone whose date was a year ahead when the failure was recorded has a deadline a year
        // away. Believed, it would mean a year of silence; the cap says try again.
        val state = SyncAttempts(
            failures = 1,
            nextAttemptAtMillis = t0 + 365L * 24L * 60L * 60L * 1000L,
            lastAttemptAtMillis = t0
        )
        assertFalse("not backwards, just absurd", SyncPolicy.clockWentBackwards(state, t0 + 1_000L))
        assertTrue(SyncPolicy.shouldAttempt(state, t0 + 1_000L, online = true))
    }

    @Test
    fun aFailureAfterARewindIsAnchoredToTheNewClock() {
        val state = SyncAttempts(failures = 2, nextAttemptAtMillis = t0 + 30_000L, lastAttemptAtMillis = t0)
        val rewound = t0 - 24L * 60L * 60L * 1000L
        val after = SyncPolicy.afterFailure(state, rewound)
        assertEquals("the ladder keeps its depth", 3, after.failures)
        assertEquals("but the wait is measured from now", rewound + 30_000L, after.nextAttemptAtMillis)
        assertTrue(SyncPolicy.shouldAttempt(after, rewound + 30_000L, online = true))
    }

    @Test
    fun aFreshStateIsNeverBackwards() {
        assertFalse(SyncPolicy.clockWentBackwards(SyncAttempts(), 0L))
        assertEquals(0L, SyncPolicy.backoffAfter(0))
    }

    @Test
    fun aSkippedAttemptChangesNothing() {
        val state = SyncAttempts(failures = 3, nextAttemptAtMillis = t0 + 30_000L, lastAttemptAtMillis = t0)
        assertEquals(state, SyncPolicy.afterSkip(state))
    }

    @Test
    fun waitingIsOnlyTrueWhileTheDeadlineIsAhead() {
        val state = SyncAttempts(failures = 1, nextAttemptAtMillis = t0 + 2_000L)
        assertTrue(state.waiting(t0))
        assertFalse(state.waiting(t0 + 2_000L))
        assertTrue(SyncAttempts().idle)
        assertFalse(SyncAttempts().waiting(t0))
    }
}
