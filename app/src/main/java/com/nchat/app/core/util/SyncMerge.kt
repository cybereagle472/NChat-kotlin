package com.nchat.app.core.util

/**
 * Folding a server answer into what the phone already holds, without losing anything.
 *
 * Phase 5, client half — pure Kotlin, deliberately unaware of Android, of JSON and of the network,
 * so the rules that can destroy data are the rules that are cheapest to test. Not wired into the
 * running app: until Phase 6 provides `?since=`, there is no answer of this shape to apply.
 *
 * The rules, from docs/PHASE_5_SYNC_DESIGN.md §2 and §3, tightened where a wholesale refresh never
 * needed them:
 *
 * 1. **Upsert by id, never append.** The socket, a pull, and the retry of a pull that appeared to
 *    fail all deliver the same rows; applying the same payload twice must change nothing.
 * 2. **The server owns the clock.** A row is only comparable through
 *    [SyncRecord.serverUpdatedAtMillis], which by contract is the instant the *server* recorded. A
 *    row this phone has created and the server has never acknowledged carries `null`: its stamp,
 *    if it has one at all, came from this phone's clock, so it is never allowed to outrank the
 *    server's. It also never loses its local-only fields — those go through `keepLocalFields`
 *    like any other. This is the difference between "another phone was faster" and "this phone's
 *    date is wrong", and a merge cannot tell them apart from a number alone.
 * 3. **Absence is not deletion.** A row missing from a delta means "unchanged", so nothing is ever
 *    removed for not being mentioned. Only an explicit tombstone can remove a row — and only when
 *    the answer is [SyncAnswer.Whole], because a half-answer that deletes is the one failure mode
 *    a merge cannot undo. The answer's type says which it is; a boolean would let a caller say
 *    "whole" by accident, and the mistake would be unrecoverable.
 * 4. **Local-only fields are preserved by the caller's merger**, not guessed here (see
 *    [apply]'s `keepLocalFields`). The design's table — drafts, stars, pins, archive, the outbox,
 *    read marks, stored avatars — is a list of fields no refresh may overwrite.
 * 5. **A row with a blank id is never merged and never dropped.** It cannot be matched against
 *    anything, and quietly removing it here would be this code losing data it was not asked about;
 *    it is carried through to the result untouched and left for the caller to notice.
 *
 * Nothing in here deletes a file, a store, or a message the server has not explicitly buried.
 */
object SyncMerge {

    /**
     * Merges [answer] into [local].
     *
     * @param keepLocalFields how one row is combined: the default lets the server win, and a
     *   caller protecting local-only fields returns the existing row with the server's
     *   server-owned fields copied over it. It is called for every row that the server's copy
     *   replaces — including a row this phone had never had acknowledged — so local-only fields
     *   survive either way.
     */
    fun <T : SyncRecord> apply(
        local: List<T>,
        answer: SyncAnswer<T>,
        keepLocalFields: (existing: T, fromServer: T) -> T = { _, server -> server }
    ): MergeOutcome<T> {
        val whole = answer is SyncAnswer.Whole
        val byId = LinkedHashMap<String, T>(local.size + answer.rows.size)
        local.forEach { row -> if (row.id.isNotBlank()) byId[row.id] = row }

        var added = 0
        var updated = 0
        var keptNewer = 0
        var keptLocal = 0

        answer.rows.forEach { row ->
            if (row.id.isBlank()) return@forEach
            val existing = byId[row.id]
            // Read once into locals: an interface property is not guaranteed to be stable.
            val existingStamp = existing?.serverUpdatedAtMillis
            val incomingStamp = row.serverUpdatedAtMillis
            when {
                // Nothing here yet: this is an addition, whatever its timestamp says.
                existing == null -> {
                    byId[row.id] = row
                    added++
                }
                // Ours has never been acknowledged by the server, so its stamp is this phone's
                // clock and cannot be compared with the server's. The server's content is taken;
                // whatever is local-only survives through keepLocalFields.
                existingStamp == null -> {
                    val merged = keepLocalFields(existing, row)
                    if (merged != existing) {
                        byId[row.id] = merged
                        updated++
                    }
                }
                // A server row without an instant cannot be shown to be newer, so it is not taken.
                incomingStamp == null -> keptLocal++
                // The server's copy is provably older than ours. Ours stays: another phone, or a
                // later change the server has not heard about yet.
                incomingStamp < existingStamp -> keptNewer++
                else -> {
                    val merged = keepLocalFields(existing, row)
                    if (merged != existing) {
                        byId[row.id] = merged
                        updated++
                    }
                }
            }
        }

        var removed = 0
        var deletedIgnored = 0
        answer.deletedIds.forEach { id ->
            when {
                id.isBlank() -> Unit
                !whole -> if (byId.containsKey(id)) deletedIgnored++
                byId.remove(id) != null -> removed++
            }
        }

        // Rebuild in the order the caller knows: local order first (blank-id rows in their own
        // place, untouched), then whatever the answer added, in the order it arrived.
        val rows = ArrayList<T>(byId.size + 1)
        val emitted = HashSet<String>(byId.size)
        local.forEach { row ->
            if (row.id.isBlank()) {
                rows.add(row)
            } else if (emitted.add(row.id)) {
                byId[row.id]?.let { rows.add(it) }
            }
        }
        byId.forEach { (id, row) -> if (emitted.add(id)) rows.add(row) }

        return MergeOutcome(
            rows = rows,
            added = added,
            updated = updated,
            keptNewer = keptNewer,
            keptLocal = keptLocal,
            removed = removed,
            deletedIgnored = deletedIgnored
        )
    }
}

/** One row a delta can describe: an identity, and when the *server* last changed it. */
interface SyncRecord {
    val id: String

    /**
     * The instant the **server** recorded for this row, or `null` when the server has never
     * acknowledged it and the value this phone holds is its own clock's.
     *
     * Never put a locally guessed timestamp here: [SyncMerge] believes it, and a phone whose clock
     * runs fast would then refuse every real update forever.
     */
    val serverUpdatedAtMillis: Long?
}

/**
 * What the server said: a page of changes, or the whole truth for a collection.
 *
 * The distinction is the safety of every deletion in the app, so it is a type rather than a flag.
 * [Page] is what a delta endpoint answers, and its tombstones are counted and ignored — the next
 * whole answer will get them, and a wrong deletion cannot be undone by a later page. [Whole] is
 * what a full refresh answers, and only there may a tombstone remove a row.
 */
sealed interface SyncAnswer<out T> {
    val rows: List<T>

    /** Ids the server says are gone. Honoured only by [Whole]. */
    val deletedIds: Set<String>

    /** Some of the truth: what changed since a cursor. */
    data class Page<T>(
        override val rows: List<T>,
        override val deletedIds: Set<String> = emptySet()
    ) : SyncAnswer<T>

    /** All of the truth: the collection as the server holds it now. */
    data class Whole<T>(
        override val rows: List<T>,
        override val deletedIds: Set<String> = emptySet()
    ) : SyncAnswer<T>
}

/**
 * What a merge did — enough for a log line or a test, and enough to prove idempotence: applying the
 * same payload twice leaves `added == 0 && updated == 0 && removed == 0` the second time.
 */
data class MergeOutcome<T>(
    val rows: List<T>,
    val added: Int,
    val updated: Int,
    /** Rows the server sent that were provably older than ours and were therefore not taken. */
    val keptNewer: Int,
    /** Rows kept because the server's copy carried no instant and could not be shown newer. */
    val keptLocal: Int,
    val removed: Int,
    /** Tombstones refused because the answer was a page, not the whole truth. */
    val deletedIgnored: Int
) {
    /** True when the merge left the collection exactly as it found it. */
    val noChange: Boolean get() = added == 0 && updated == 0 && removed == 0
}
