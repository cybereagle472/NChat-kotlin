package com.nchat.app.core.util

import java.util.concurrent.ConcurrentHashMap

/** Groups status ids needing a key retry by their exact backoff delay so fast retries do not pull slow items forward. */
internal fun groupKeyRetryDelays(
    missingIds: List<String>,
    keyRetryCounts: MutableMap<String, Int>,
    keyRetryPending: MutableSet<String>,
    backoffMs: LongArray
): Map<Long, List<String>> {
    val grouped = linkedMapOf<Long, MutableList<String>>()
    for (id in missingIds.distinct()) {
        val count = keyRetryCounts[id] ?: 0
        if (count < backoffMs.size && keyRetryPending.add(id)) {
            keyRetryCounts[id] = count + 1
            grouped.getOrPut(backoffMs[count]) { mutableListOf() }.add(id)
        }
    }
    return grouped
}

/**
 * Per-status cooldown for active own-status key hand-offs that exhausted their fast retry budget.
 * Transient failures pause for 5 minutes (unpaused on reconnect while preserving remaining recipients);
 * safety-code holds pause for 15 minutes until expiry or friend-graph change.
 */
internal class StatusHandoffCooldown {
    data class Entry(
        val accountId: String,
        val untilMs: Long,
        val remainingRecipients: Set<String>,
        val allHeld: Boolean
    )

    private val entries = ConcurrentHashMap<String, Entry>()

    fun recordPaused(
        statusId: String,
        accountId: String,
        remainingRecipients: Set<String>,
        allHeld: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (statusId.isBlank() || accountId.isBlank()) return
        val held = allHeld && remainingRecipients.isNotEmpty()
        val cooldownMs = if (held) HELD_COOLDOWN_MS else TRANSIENT_COOLDOWN_MS
        entries[statusId] = Entry(
            accountId = accountId,
            untilMs = nowMs + cooldownMs,
            remainingRecipients = remainingRecipients.toSet(),
            allHeld = held
        )
    }

    fun isCoolingDown(statusId: String, accountId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val entry = entries[statusId] ?: return false
        if (entry.accountId != accountId || entry.untilMs <= 0L) return false
        val remaining = entry.untilMs - nowMs
        return remaining in 1L..HELD_COOLDOWN_MS
    }

    fun remainingRecipientsFor(statusId: String, accountId: String): Set<String> {
        val entry = entries[statusId] ?: return emptySet()
        return if (entry.accountId == accountId) entry.remainingRecipients else emptySet()
    }

    /** Clears transient cooldown timers on reconnect without dropping remaining recipients or held pauses. */
    fun expireTransientForAccount(accountId: String) {
        if (accountId.isBlank()) return
        for ((key, entry) in entries) {
            if (entry.accountId == accountId && !entry.allHeld && entry.untilMs > 0L) {
                entries.replace(key, entry, entry.copy(untilMs = 0L))
            }
        }
    }

    fun clearStatus(statusId: String) {
        if (statusId.isNotBlank()) entries.remove(statusId)
    }

    fun clearAccount(accountId: String) {
        if (accountId.isBlank()) return
        for ((key, entry) in entries) {
            if (entry.accountId == accountId) entries.remove(key, entry)
        }
    }

    fun retainOnly(liveIds: Set<String>) {
        entries.keys.retainAll(liveIds)
    }

    fun clearAll() {
        entries.clear()
    }

    companion object {
        const val TRANSIENT_COOLDOWN_MS = 5 * 60_000L
        const val HELD_COOLDOWN_MS = 15 * 60_000L
    }
}

internal enum class HandoffOutcomeAction {
    DROP_STALE,
    COMPLETE,
    PAUSE_EMPTY,
    PAUSE_UNDELIVERED,
    RETRY_EMPTY,
    RETRY_UNDELIVERED
}

/**
 * Decides what [StatusRepository.distributeStatusKey] may mutate after a
 * suspension point returns. Any account/epoch change or status deletion must
 * drop the result without touching completion, cooldown, or diagnostic state.
 */
internal fun decideStatusHandoffOutcome(
    isCurrentAccount: Boolean,
    isSameEpoch: Boolean,
    isDeleted: Boolean,
    attempt: Int,
    maxAttempts: Int,
    recipientsEmpty: Boolean,
    undeliveredEmpty: Boolean
): HandoffOutcomeAction {
    if (!isCurrentAccount || !isSameEpoch || isDeleted) return HandoffOutcomeAction.DROP_STALE
    if (recipientsEmpty) {
        return if (attempt + 1 >= maxAttempts) HandoffOutcomeAction.PAUSE_EMPTY else HandoffOutcomeAction.RETRY_EMPTY
    }
    if (undeliveredEmpty) return HandoffOutcomeAction.COMPLETE
    return if (attempt + 1 >= maxAttempts) HandoffOutcomeAction.PAUSE_UNDELIVERED else HandoffOutcomeAction.RETRY_UNDELIVERED
}

/**
 * Removes [statusId] from [pending] only when the stored entry still belongs
 * to the exact ([accountId], [epoch]) session that owns this operation, so a
 * stale coroutine can never clear a newer session's retry state.
 */
internal fun <V> removePendingForSession(
    pending: ConcurrentHashMap<String, V>,
    statusId: String,
    accountId: String,
    epoch: Long,
    ownerOf: (V) -> String,
    epochOf: (V) -> Long
): Boolean {
    val current = pending[statusId] ?: return false
    if (ownerOf(current) != accountId || epochOf(current) != epoch) return false
    return pending.remove(statusId, current)
}

/**
 * Executes the post-suspension decision against the hand-off state maps so
 * stale completions/deletions cannot mutate current-account state.
 */
internal fun <V> applyStatusHandoffOutcome(
    statusId: String,
    accountId: String,
    epoch: Long,
    isCurrentAccount: Boolean,
    isSameEpoch: Boolean,
    isDeleted: Boolean,
    attempt: Int,
    maxAttempts: Int,
    recipientsEmpty: Boolean,
    undelivered: Set<String>,
    allHeld: Boolean,
    pending: ConcurrentHashMap<String, V>,
    handoffComplete: MutableSet<String>,
    handoffCooldown: StatusHandoffCooldown,
    ownerOf: (V) -> String,
    epochOf: (V) -> Long,
    onRetry: () -> Unit,
    onNote: (detail: String?, note: String) -> Unit,
    pauseDetail: String = "",
    nowMs: Long = System.currentTimeMillis()
): HandoffOutcomeAction {
    val action = decideStatusHandoffOutcome(
        isCurrentAccount = isCurrentAccount,
        isSameEpoch = isSameEpoch,
        isDeleted = isDeleted,
        attempt = attempt,
        maxAttempts = maxAttempts,
        recipientsEmpty = recipientsEmpty,
        undeliveredEmpty = undelivered.isEmpty()
    )
    when (action) {
        HandoffOutcomeAction.DROP_STALE -> {
            removePendingForSession(pending, statusId, accountId, epoch, ownerOf, epochOf)
        }
        HandoffOutcomeAction.COMPLETE -> {
            handoffComplete += statusId
            handoffCooldown.clearStatus(statusId)
            removePendingForSession(pending, statusId, accountId, epoch, ownerOf, epochOf)
            onNote("", "delivered to everyone")
        }
        HandoffOutcomeAction.PAUSE_EMPTY -> {
            removePendingForSession(pending, statusId, accountId, epoch, ownerOf, epochOf)
            handoffCooldown.recordPaused(
                statusId = statusId,
                accountId = accountId,
                remainingRecipients = emptySet(),
                allHeld = false,
                nowMs = nowMs
            )
            onNote(null, "paused after $maxAttempts tries — retrying in 5m or on reconnect")
        }
        HandoffOutcomeAction.PAUSE_UNDELIVERED -> {
            removePendingForSession(pending, statusId, accountId, epoch, ownerOf, epochOf)
            handoffCooldown.recordPaused(
                statusId = statusId,
                accountId = accountId,
                remainingRecipients = undelivered,
                allHeld = allHeld,
                nowMs = nowMs
            )
            val cooldownLabel = if (allHeld) "15m" else "5m"
            val note = (if (pauseDetail.isNotBlank()) "$pauseDetail · " else "") +
                "paused after $maxAttempts tries — retrying in $cooldownLabel" +
                if (allHeld) " after safety-code check" else " or on reconnect"
            onNote(null, note)
        }
        HandoffOutcomeAction.RETRY_EMPTY,
        HandoffOutcomeAction.RETRY_UNDELIVERED -> {
            onRetry()
        }
    }
    return action
}
