package com.nchat.app.core.util

/**
 * Pure decision rule for whether a key-sync attempt may start right now.
 * Shared by `ServiceLocator.shouldStartKeySync` and [KeySyncCoordinator].
 */
internal fun evaluateKeySyncStart(
    signedIn: Boolean,
    force: Boolean,
    inFlight: Boolean,
    nowMs: Long,
    confirmedAtMs: Long,
    failedAtMs: Long,
    confirmIntervalMs: Long,
    failureCooldownMs: Long
): Boolean {
    if (!signedIn || inFlight) return false
    if (!force && confirmedAtMs != 0L && nowMs - confirmedAtMs in 0L until confirmIntervalMs) return false
    if (!force && failedAtMs != 0L && nowMs - failedAtMs in 0L until failureCooldownMs) return false
    return true
}

/**
 * Concurrency-safe, account- and generation-scoped coordinator for `endToEnd.sync()`.
 *
 * Guarantees:
 * - At most one sync runs at a time across the process;
 * - Overlapping calls for the active `(owner, generation)` are deduplicated;
 * - Calls from a newly signed-in account (or newer generation) while a departing
 *   account's sync is still suspended are coalesced into one pending follow-up
 *   instead of being silently dropped (preserving `force = true`);
 * - Outcomes from a superseded generation/owner never touch the active account's
 *   confirmation TTL or failure cooldown;
 * - Cancellation (`recordOutcome = false`) never records a failure cooldown.
 *
 * The lock is held strictly for in-memory pointer transitions, never across I/O
 * or coroutine launch.
 */
internal class KeySyncCoordinator(
    private val confirmIntervalMs: Long,
    private val failureCooldownMs: Long
) {
    data class Ticket(
        val owner: String,
        val generation: Long,
        val force: Boolean
    )

    private val lock = Any()
    private var inFlight: Boolean = false
    private var activeOwner: String? = null
    private var activeGeneration: Long = 0L
    private var generation: Long = 0L
    private var confirmedAtMs: Long = 0L
    private var failedAtMs: Long = 0L
    private var pending: Ticket? = null

    fun reset() {
        synchronized(lock) {
            generation++
            confirmedAtMs = 0L
            failedAtMs = 0L
            pending = null
        }
    }

    fun isCurrent(ticket: Ticket, signedIn: Boolean, currentOwner: String?): Boolean = synchronized(lock) {
        signedIn && currentOwner == ticket.owner && generation == ticket.generation
    }

    fun request(
        signedIn: Boolean,
        owner: String?,
        force: Boolean,
        nowMs: Long
    ): Ticket? = synchronized(lock) {
        if (!signedIn || owner.isNullOrBlank()) return null
        if (inFlight) {
            // Same active session: deduplicate instead of launching or queueing duplicates.
            if (activeOwner == owner && activeGeneration == generation) return null
            // Different account or newer generation: remember one follow-up ticket so
            // the new account's sync (especially forced) is never starved by a departing call.
            if (!evaluateKeySyncStart(
                    signedIn = true,
                    force = force,
                    inFlight = false,
                    nowMs = nowMs,
                    confirmedAtMs = confirmedAtMs,
                    failedAtMs = failedAtMs,
                    confirmIntervalMs = confirmIntervalMs,
                    failureCooldownMs = failureCooldownMs
                )
            ) return null
            val existing = pending
            val mergedForce = force || (
                existing != null &&
                    existing.owner == owner &&
                    existing.generation == generation &&
                    existing.force
                )
            pending = Ticket(owner = owner, generation = generation, force = mergedForce)
            return null
        }
        if (!evaluateKeySyncStart(
                signedIn = true,
                force = force,
                inFlight = false,
                nowMs = nowMs,
                confirmedAtMs = confirmedAtMs,
                failedAtMs = failedAtMs,
                confirmIntervalMs = confirmIntervalMs,
                failureCooldownMs = failureCooldownMs
            )
        ) return null
        val ticket = Ticket(owner = owner, generation = generation, force = force)
        inFlight = true
        activeOwner = owner
        activeGeneration = generation
        pending = null
        ticket
    }

    /**
     * Completes [ticket], applying its outcome only if it still belongs to the
     * active `(owner, generation)`. Returns a pending follow-up [Ticket] when a
     * newer account/generation queued one while [ticket] was in flight, keeping
     * `inFlight = true` seamlessly so no duplicate caller can race in between.
     */
    fun complete(
        ticket: Ticket,
        succeeded: Boolean,
        recordOutcome: Boolean,
        nowMs: Long,
        currentSignedIn: Boolean,
        currentOwner: String?
    ): Ticket? = synchronized(lock) {
        if (activeOwner == ticket.owner && activeGeneration == ticket.generation) {
            if (recordOutcome &&
                currentSignedIn &&
                currentOwner == ticket.owner &&
                generation == ticket.generation
            ) {
                if (succeeded) {
                    confirmedAtMs = nowMs
                    failedAtMs = 0L
                } else {
                    failedAtMs = nowMs
                }
            }
        }
        val queued = pending
        pending = null
        if (queued != null &&
            currentSignedIn &&
            queued.owner == currentOwner &&
            queued.generation == generation &&
            evaluateKeySyncStart(
                signedIn = true,
                force = queued.force,
                inFlight = false,
                nowMs = nowMs,
                confirmedAtMs = confirmedAtMs,
                failedAtMs = failedAtMs,
                confirmIntervalMs = confirmIntervalMs,
                failureCooldownMs = failureCooldownMs
            )
        ) {
            inFlight = true
            activeOwner = queued.owner
            activeGeneration = queued.generation
            queued
        } else {
            inFlight = false
            activeOwner = null
            activeGeneration = 0L
            null
        }
    }

    /** Releases the in-flight slot if coroutine launch itself threw synchronously. */
    fun releaseAfterLaunchFailure() {
        synchronized(lock) {
            inFlight = false
            activeOwner = null
            activeGeneration = 0L
            pending = null
        }
    }

    internal fun confirmedAtForTest(): Long = synchronized(lock) { confirmedAtMs }
    internal fun failedAtForTest(): Long = synchronized(lock) { failedAtMs }
}
