package com.nchat.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeySyncCoordinatorTest {

    private val confirmWindow = 6L * 60L * 60L * 1000L
    private val failureCooldown = 30_000L

    @Test
    fun accountSwitchDuringInFlightSyncQueuesForcedFollowUpAndRejectsStaleOutcome() {
        val coord = KeySyncCoordinator(confirmWindow, failureCooldown)

        // Account A starts a key sync.
        val ticketA = coord.request(signedIn = true, owner = "acct-a", force = true, nowMs = 1_000L)
        assertNotNull(ticketA)
        assertTrue(coord.isCurrent(ticketA!!, signedIn = true, currentOwner = "acct-a"))

        // Account A signs out while its sync is still suspended; Account B signs in.
        coord.reset()
        assertFalse(coord.isCurrent(ticketA, signedIn = true, currentOwner = "acct-b"))

        // Account B requests a forced sync, then a non-forced duplicate.
        assertNull(coord.request(signedIn = true, owner = "acct-b", force = true, nowMs = 2_000L))
        assertNull(coord.request(signedIn = true, owner = "acct-b", force = false, nowMs = 2_100L))

        // Account A finishes late with failure: must NOT set failedAt for B, and MUST hand off to B with force = true.
        val followUpB = coord.complete(
            ticket = ticketA,
            succeeded = false,
            recordOutcome = true,
            nowMs = 3_000L,
            currentSignedIn = true,
            currentOwner = "acct-b"
        )
        assertEquals(0L, coord.failedAtForTest())
        assertEquals(0L, coord.confirmedAtForTest())
        assertNotNull(followUpB)
        assertEquals("acct-b", followUpB!!.owner)
        assertTrue(followUpB.force)

        // Duplicate request for Account B while B's follow-up is running must be deduplicated.
        assertNull(coord.request(signedIn = true, owner = "acct-b", force = true, nowMs = 3_100L))

        // Account B succeeds: records confirmation timestamp and clears slot.
        val afterB = coord.complete(
            ticket = followUpB,
            succeeded = true,
            recordOutcome = true,
            nowMs = 4_000L,
            currentSignedIn = true,
            currentOwner = "acct-b"
        )
        assertNull(afterB)
        assertEquals(4_000L, coord.confirmedAtForTest())
        assertEquals(0L, coord.failedAtForTest())
    }

    @Test
    fun staleSuccessFromDepartingAccountNeverConfirmsArrivingAccount() {
        val coord = KeySyncCoordinator(confirmWindow, failureCooldown)
        val ticketA = coord.request(signedIn = true, owner = "acct-a", force = false, nowMs = 1_000L)!!

        coord.reset()
        val followUp = coord.complete(
            ticket = ticketA,
            succeeded = true,
            recordOutcome = true,
            nowMs = 2_000L,
            currentSignedIn = true,
            currentOwner = "acct-b"
        )
        assertNull(followUp)
        assertEquals(0L, coord.confirmedAtForTest())

        // Account B can now start immediately because stale A never populated confirmedAt.
        val ticketB = coord.request(signedIn = true, owner = "acct-b", force = false, nowMs = 2_100L)
        assertNotNull(ticketB)
        assertEquals("acct-b", ticketB!!.owner)
    }

    @Test
    fun signOutBeforeFollowUpDropsPendingRequestAndCancellationDoesNotRecordFailure() {
        val coord = KeySyncCoordinator(confirmWindow, failureCooldown)
        val ticketA = coord.request(signedIn = true, owner = "acct-a", force = true, nowMs = 1_000L)!!

        // Cancellation (recordOutcome = false) must not arm failure cooldown.
        assertNull(
            coord.complete(
                ticket = ticketA,
                succeeded = false,
                recordOutcome = false,
                nowMs = 1_500L,
                currentSignedIn = true,
                currentOwner = "acct-a"
            )
        )
        assertEquals(0L, coord.failedAtForTest())

        // Non-forced retry starts immediately because cancellation wasn't recorded as failure.
        val ticketA2 = coord.request(signedIn = true, owner = "acct-a", force = false, nowMs = 1_600L)!!
        coord.reset()
        assertNull(coord.request(signedIn = true, owner = "acct-b", force = true, nowMs = 2_000L))
        // Account B signs out before A2 finishes: pending follow-up must be dropped.
        assertNull(
            coord.complete(
                ticket = ticketA2,
                succeeded = false,
                recordOutcome = true,
                nowMs = 2_500L,
                currentSignedIn = false,
                currentOwner = null
            )
        )
        assertEquals(0L, coord.failedAtForTest())
    }

    @Test
    fun confirmationTtlFailureCooldownAndSameSessionDeduplicationArePreserved() {
        val coord = KeySyncCoordinator(confirmWindow, failureCooldown)
        val t1 = coord.request(signedIn = true, owner = "acct-a", force = false, nowMs = 10_000L)!!
        assertNull(coord.request(signedIn = true, owner = "acct-a", force = false, nowMs = 10_100L))
        assertNull(coord.request(signedIn = true, owner = "acct-a", force = true, nowMs = 10_200L))

        // Failure triggers 30s cooldown for non-forced callers, bypassed by force = true.
        assertNull(coord.complete(t1, succeeded = false, recordOutcome = true, nowMs = 11_000L, currentSignedIn = true, currentOwner = "acct-a"))
        assertNull(coord.request(signedIn = true, owner = "acct-a", force = false, nowMs = 40_999L))
        val t2 = coord.request(signedIn = true, owner = "acct-a", force = false, nowMs = 41_000L)
        assertNotNull(t2)

        // Success triggers 6h confirmation window for non-forced callers, bypassed by force = true.
        assertNull(coord.complete(t2!!, succeeded = true, recordOutcome = true, nowMs = 42_000L, currentSignedIn = true, currentOwner = "acct-a"))
        assertNull(coord.request(signedIn = true, owner = "acct-a", force = false, nowMs = 42_000L + confirmWindow - 1L))
        assertNotNull(coord.request(signedIn = true, owner = "acct-a", force = true, nowMs = 43_000L))
    }

    @Test
    fun pendingForceIsNeverDowngradedAndFollowUpDropsAfterReset() {
        val coord = KeySyncCoordinator(confirmWindow, failureCooldown)
        val ticketA = coord.request(signedIn = true, owner = "acct-a", force = true, nowMs = 1_000L)!!
        coord.reset()
        assertNull(coord.request(signedIn = true, owner = "acct-b", force = true, nowMs = 2_000L))
        assertNull(coord.request(signedIn = true, owner = "acct-b", force = false, nowMs = 2_100L))
        // Switch again to Account C before A finishes: B's pending follow-up must be dropped.
        coord.reset()
        assertNull(
            coord.complete(
                ticket = ticketA,
                succeeded = true,
                recordOutcome = true,
                nowMs = 3_000L,
                currentSignedIn = true,
                currentOwner = "acct-c"
            )
        )
        val ticketC = coord.request(signedIn = true, owner = "acct-c", force = false, nowMs = 3_100L)
        assertNotNull(ticketC)
        assertEquals("acct-c", ticketC!!.owner)
    }
}
