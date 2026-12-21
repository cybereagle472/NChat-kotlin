package com.nchat.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusHandoffPolicyTest {

    @Test
    fun transientPauseUsesFiveMinutesAndReconnectUnpausesWithoutLosingRemainingRecipients() {
        val cooldown = StatusHandoffCooldown()
        val t0 = 1_000_000L

        cooldown.recordPaused(
            statusId = "status-1",
            accountId = "acct-a",
            remainingRecipients = setOf("peer-b"),
            allHeld = false,
            nowMs = t0
        )

        assertTrue(cooldown.isCoolingDown("status-1", "acct-a", nowMs = t0 + StatusHandoffCooldown.TRANSIENT_COOLDOWN_MS - 1))
        assertFalse(cooldown.isCoolingDown("status-1", "acct-a", nowMs = t0 + StatusHandoffCooldown.TRANSIENT_COOLDOWN_MS))
        assertFalse(cooldown.isCoolingDown("status-1", "acct-b", nowMs = t0 + 1_000L))
        assertEquals(setOf("peer-b"), cooldown.remainingRecipientsFor("status-1", "acct-a"))
        assertEquals(emptySet<String>(), cooldown.remainingRecipientsFor("status-1", "acct-b"))

        cooldown.expireTransientForAccount("acct-a")

        assertFalse(cooldown.isCoolingDown("status-1", "acct-a", nowMs = t0 + 1_000L))
        assertEquals(setOf("peer-b"), cooldown.remainingRecipientsFor("status-1", "acct-a"))
    }

    @Test
    fun heldPauseUsesFifteenMinutesAndSurvivesReconnectUntilFriendGraphClearsAccount() {
        val cooldown = StatusHandoffCooldown()
        val t0 = 2_000_000L

        cooldown.recordPaused(
            statusId = "status-held",
            accountId = "acct-a",
            remainingRecipients = setOf("peer-held"),
            allHeld = true,
            nowMs = t0
        )

        cooldown.expireTransientForAccount("acct-a")
        assertTrue(cooldown.isCoolingDown("status-held", "acct-a", nowMs = t0 + StatusHandoffCooldown.TRANSIENT_COOLDOWN_MS))
        assertTrue(cooldown.isCoolingDown("status-held", "acct-a", nowMs = t0 + StatusHandoffCooldown.HELD_COOLDOWN_MS - 1))
        assertFalse(cooldown.isCoolingDown("status-held", "acct-a", nowMs = t0 + StatusHandoffCooldown.HELD_COOLDOWN_MS))

        // Backward clock jump past HELD_COOLDOWN_MS must not freeze retries forever.
        assertFalse(cooldown.isCoolingDown("status-held", "acct-a", nowMs = t0 - 1L))

        cooldown.clearAccount("acct-a")
        assertFalse(cooldown.isCoolingDown("status-held", "acct-a", nowMs = t0 + 1_000L))
        assertEquals(emptySet<String>(), cooldown.remainingRecipientsFor("status-held", "acct-a"))
    }

    @Test
    fun emptyRemainingRecipientsNeverTriggersFifteenMinuteHeldCooldown() {
        val cooldown = StatusHandoffCooldown()
        val t0 = 3_000_000L

        cooldown.recordPaused(
            statusId = "status-empty",
            accountId = "acct-a",
            remainingRecipients = emptySet(),
            allHeld = true,
            nowMs = t0
        )

        assertTrue(cooldown.isCoolingDown("status-empty", "acct-a", nowMs = t0 + StatusHandoffCooldown.TRANSIENT_COOLDOWN_MS - 1))
        assertFalse(cooldown.isCoolingDown("status-empty", "acct-a", nowMs = t0 + StatusHandoffCooldown.TRANSIENT_COOLDOWN_MS))
    }

    @Test
    fun retainOnlyAndClearAllDropStaleAndOtherAccountEntries() {
        val cooldown = StatusHandoffCooldown()
        val t0 = 4_000_000L

        cooldown.recordPaused("s1", "acct-a", setOf("p1"), allHeld = false, nowMs = t0)
        cooldown.recordPaused("s2", "acct-a", setOf("p2"), allHeld = true, nowMs = t0)
        cooldown.recordPaused("s3", "acct-b", setOf("p3"), allHeld = false, nowMs = t0)

        cooldown.retainOnly(setOf("s1", "s3"))
        assertTrue(cooldown.isCoolingDown("s1", "acct-a", nowMs = t0 + 1))
        assertFalse(cooldown.isCoolingDown("s2", "acct-a", nowMs = t0 + 1))
        assertTrue(cooldown.isCoolingDown("s3", "acct-b", nowMs = t0 + 1))

        cooldown.clearStatus("s1")
        assertFalse(cooldown.isCoolingDown("s1", "acct-a", nowMs = t0 + 1))
        assertTrue(cooldown.isCoolingDown("s3", "acct-b", nowMs = t0 + 1))

        cooldown.clearAll()
        assertFalse(cooldown.isCoolingDown("s3", "acct-b", nowMs = t0 + 1))
    }

    @Test
    fun groupKeyRetryDelaysSeparatesFastAndSlowStatusesAndRespectsBudget() {
        val backoff = longArrayOf(2_000L, 4_000L, 8_000L, 15_000L, 30_000L, 30_000L)
        val counts = mutableMapOf("slow" to 4, "spent" to 6, "pending" to 0)
        val pending = mutableSetOf("pending")

        val grouped = groupKeyRetryDelays(
            missingIds = listOf("fast", "fast", "slow", "spent", "pending"),
            keyRetryCounts = counts,
            keyRetryPending = pending,
            backoffMs = backoff
        )

        assertEquals(
            mapOf(2_000L to listOf("fast"), 30_000L to listOf("slow")),
            grouped
        )
        assertEquals(1, counts["fast"])
        assertEquals(5, counts["slow"])
        assertEquals(6, counts["spent"])
        assertEquals(0, counts["pending"])
        assertTrue("fast" in pending && "slow" in pending && "pending" in pending)
        assertFalse("spent" in pending)
    }

    private data class FakePending(val accountId: String, val epoch: Long, val tag: String)

    @Test
    fun accountSwitchWhileDistributionSuspendedDropsStaleResultWithoutMutatingState() {
        val pending = java.util.concurrent.ConcurrentHashMap<String, FakePending>()
        pending["s1"] = FakePending("acct-b", epoch = 2L, tag = "newer")
        val complete = mutableSetOf<String>()
        val cooldown = StatusHandoffCooldown()
        var note = "acct-b note"
        var detail: String? = "acct-b detail"
        var retried = false

        val action = applyStatusHandoffOutcome(
            statusId = "s1",
            accountId = "acct-a",
            epoch = 1L,
            isCurrentAccount = false,
            isSameEpoch = false,
            isDeleted = false,
            attempt = 0,
            maxAttempts = 5,
            recipientsEmpty = false,
            undelivered = emptySet(),
            allHeld = false,
            pending = pending,
            handoffComplete = complete,
            handoffCooldown = cooldown,
            ownerOf = { it.accountId },
            epochOf = { it.epoch },
            onRetry = { retried = true },
            onNote = { d, n -> detail = d; note = n }
        )

        assertEquals(HandoffOutcomeAction.DROP_STALE, action)
        assertFalse("s1" in complete)
        assertFalse(cooldown.isCoolingDown("s1", "acct-a"))
        assertEquals("acct-b note", note)
        assertEquals("acct-b detail", detail)
        assertFalse(retried)
        assertEquals(FakePending("acct-b", 2L, "newer"), pending["s1"])
    }

    @Test
    fun statusDeletionWhileDistributionSuspendedPreventsCooldownReinsertionAndNoteOverwrite() {
        val pending = java.util.concurrent.ConcurrentHashMap<String, FakePending>()
        pending["s-del"] = FakePending("acct-a", epoch = 1L, tag = "old")
        val complete = mutableSetOf<String>()
        val cooldown = StatusHandoffCooldown()
        var note = "keep existing"
        var retried = false

        val action = applyStatusHandoffOutcome(
            statusId = "s-del",
            accountId = "acct-a",
            epoch = 1L,
            isCurrentAccount = true,
            isSameEpoch = true,
            isDeleted = true,
            attempt = 4,
            maxAttempts = 5,
            recipientsEmpty = false,
            undelivered = setOf("peer-1"),
            allHeld = true,
            pending = pending,
            handoffComplete = complete,
            handoffCooldown = cooldown,
            ownerOf = { it.accountId },
            epochOf = { it.epoch },
            onRetry = { retried = true },
            onNote = { _, n -> note = n }
        )

        assertEquals(HandoffOutcomeAction.DROP_STALE, action)
        assertFalse(cooldown.isCoolingDown("s-del", "acct-a"))
        assertFalse("s-del" in complete)
        assertEquals("keep existing", note)
        assertFalse(retried)
        assertEquals(null, pending["s-del"])
    }

    @Test
    fun validCurrentAccountDistributionCompletesAndClearsCooldownAndPending() {
        val pending = java.util.concurrent.ConcurrentHashMap<String, FakePending>()
        pending["s-ok"] = FakePending("acct-a", epoch = 3L, tag = "active")
        val complete = mutableSetOf<String>()
        val cooldown = StatusHandoffCooldown()
        cooldown.recordPaused("s-ok", "acct-a", setOf("peer-1"), allHeld = false, nowMs = 1_000L)
        var note = ""
        var detail: String? = "old detail"

        val action = applyStatusHandoffOutcome(
            statusId = "s-ok",
            accountId = "acct-a",
            epoch = 3L,
            isCurrentAccount = true,
            isSameEpoch = true,
            isDeleted = false,
            attempt = 1,
            maxAttempts = 5,
            recipientsEmpty = false,
            undelivered = emptySet(),
            allHeld = false,
            pending = pending,
            handoffComplete = complete,
            handoffCooldown = cooldown,
            ownerOf = { it.accountId },
            epochOf = { it.epoch },
            onRetry = {},
            onNote = { d, n -> detail = d; note = n }
        )

        assertEquals(HandoffOutcomeAction.COMPLETE, action)
        assertTrue("s-ok" in complete)
        assertFalse(cooldown.isCoolingDown("s-ok", "acct-a", nowMs = 1_500L))
        assertEquals(null, pending["s-ok"])
        assertEquals("", detail)
        assertEquals("delivered to everyone", note)
    }

    @Test
    fun staleSameAccountEpochCleanupNeverRemovesNewerPendingEntry() {
        val pending = java.util.concurrent.ConcurrentHashMap<String, FakePending>()
        val newer = FakePending("acct-a", epoch = 5L, tag = "fresh")
        pending["s1"] = newer

        assertFalse(
            removePendingForSession(
                pending = pending,
                statusId = "s1",
                accountId = "acct-a",
                epoch = 4L,
                ownerOf = { it.accountId },
                epochOf = { it.epoch }
            )
        )
        assertEquals(newer, pending["s1"])

        val complete = mutableSetOf<String>()
        val cooldown = StatusHandoffCooldown()
        var note = "fresh note"
        val emptyAction = applyStatusHandoffOutcome(
            statusId = "s1",
            accountId = "acct-a",
            epoch = 4L,
            isCurrentAccount = true,
            isSameEpoch = false,
            isDeleted = false,
            attempt = 4,
            maxAttempts = 5,
            recipientsEmpty = true,
            undelivered = emptySet(),
            allHeld = false,
            pending = pending,
            handoffComplete = complete,
            handoffCooldown = cooldown,
            ownerOf = { it.accountId },
            epochOf = { it.epoch },
            onRetry = {},
            onNote = { _, n -> note = n }
        )
        assertEquals(HandoffOutcomeAction.DROP_STALE, emptyAction)
        assertEquals(newer, pending["s1"])
        assertFalse(cooldown.isCoolingDown("s1", "acct-a"))
        assertEquals("fresh note", note)
    }
}
