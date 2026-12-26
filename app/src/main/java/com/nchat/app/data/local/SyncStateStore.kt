package com.nchat.app.data.local

import android.content.Context
import com.nchat.app.core.util.SyncAttempts
import com.nchat.app.core.util.SyncPolicy
import com.nchat.app.network.LocalSeal
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Where each account's place in the stream is kept: the cursor per collection, and how far the
 * retry ladder has climbed.
 *
 * Phase 5, client half. **Nothing reads this yet** — the cursors are written only by the sync that
 * Phase 6's `?since=` makes possible, and there is no such call in the app today, so the store is
 * dormant and the existing full refresh is untouched. It exists now because it is the piece every
 * later decision depends on, and because its rules (who may read it, what a missing file means) can
 * be proven without a phone.
 *
 * The rules, as everywhere beside the encrypted history ([LocalFiles]):
 *
 * - **One file per account**: `files/sync-state/<ownerId>.json`, sealed for that account. Another
 *   account's phone cannot open it, and this account's file is its own. An owner id that could
 *   name a file outside that directory is refused rather than escaped.
 * - **A missing, locked, foreign or damaged file means "no cursor"**, which means the caller falls
 *   back to exactly today's behaviour: ask for the whole list. A store that guessed instead would
 *   skip rows silently, which is the one mistake a cursor can make that loses data.
 * - **The owner is part of the state**, and is checked on read as well as on write: a file sealed
 *   for another account's place, or holding another account's name, is refused rather than used.
 * - **The cursor is only ever advanced after the data it describes is written** — see
 *   [advanceCursor] and [recordSuccess], which both refuse to move without a positive write result.
 * - **Erased by "log out and erase"**: `PhoneFiles` lists this directory beside the other per-owner
 *   ones, so the directory goes with the account, for every account at once.
 *
 * ## What the ordering guarantee is, and is not
 *
 * The rows and the cursor live in two different sealed files — this one, and the collection's own
 * cache. They cannot be written in one transaction, and this phase may not change the cache formats
 * to join them. So the guarantee is the weaker, honest one:
 *
 * - Nothing here advances a cursor unless the caller hands in a positive `dataWritten` result, and
 *   [recordSuccess] treats "the rows did not land" as a failed attempt rather than as a success.
 * - A crash between the two writes therefore leaves the rows written and the cursor stale: the next
 *   sync asks for the same window again, and applying it twice is a no-op ([com.nchat.app.core.util.SyncMerge]).
 * - The opposite order — a cursor ahead of the rows — is never written by this class. It could only
 *   happen if a caller saved a state it built by hand, which is why the only cursor-moving entry
 *   points are the two below.
 *
 * The cost of a lost state is one full refresh, never a row. That is also why the file is written
 * without `fsync` (`durable = false`, the default in [LocalFiles]): the state is an optimisation,
 * and paying a flush on every attempt to protect an optimisation is the wrong trade. Nothing here
 * is data of the user's.
 */
class SyncStateStore internal constructor(
    private val root: File,
    seal: () -> LocalSeal?
) {
    constructor(context: Context, seal: () -> LocalSeal?) :
        this(File(context.applicationContext.filesDir, "sync-state"), seal)

    private val lock = Any()
    private val files = LocalFiles(seal)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun fileOf(ownerId: String): File = File(root, "$ownerId.json")

    private fun placeOf(ownerId: String): String = "sync-state:$ownerId"

    /**
     * Everything kept for [ownerId].
     *
     * Empty — not an error — when the file is absent, sealed for somebody else, damaged, or holds
     * another account's state. Empty means "start from the beginning", which costs one full refresh
     * and can never skip a row.
     */
    fun load(ownerId: String): SyncAccountState = synchronized(lock) {
        if (!isSafeOwner(ownerId)) return SyncAccountState()
        val stored = files.read(fileOf(ownerId), placeOf(ownerId)) as? Stored.Readable
            ?: return SyncAccountState()
        val state = runCatching { json.decodeFromString(SERIALIZER, stored.text) }.getOrNull()
            ?: return SyncAccountState()
        // Defence in depth: the file is sealed for this account's place, so this can only trip if
        // a state was written under one owner's name and another's inside. Refusing is the only
        // safe answer.
        if (!state.belongsTo(ownerId)) return SyncAccountState()
        state
    }

    /** Replaces the whole state for [state]'s owner. False when nothing could be sealed or written. */
    fun save(state: SyncAccountState): Boolean = synchronized(lock) { write(state) }

    /** This collection's place in the stream, or null when there is none yet. */
    fun cursorOf(ownerId: String, collection: String): String? =
        load(ownerId).cursors[collection]?.value?.takeIf { it.isNotBlank() }

    /**
     * This collection's retry state; fresh when it has never failed.
     *
     * Reads the whole file, as every accessor here does. A sync pass that asks for several
     * collections should call [load] once and read the maps itself rather than paying one decrypt
     * and parse per accessor.
     */
    fun attemptsOf(ownerId: String, collection: String): SyncAttempts =
        attemptsIn(load(ownerId), collection)

    /**
     * Records the outcome of one attempt for one collection, keeping the cursor where it was.
     *
     * The read and the write happen under one lock: two callers recording at the same time cannot
     * each start from the same state and let the later write drop the earlier one.
     */
    fun recordAttempt(ownerId: String, collection: String, attempts: SyncAttempts): Boolean =
        synchronized(lock) {
            if (!isSafeOwner(ownerId) || collection.isBlank()) return false
            val state = load(ownerId).copy(ownerId = ownerId)
            write(
                state.copy(
                    failures = state.failures + (collection to attempts.failures),
                    nextAttemptAtMillis = state.nextAttemptAtMillis + (collection to attempts.nextAttemptAtMillis),
                    lastAttemptAtMillis = state.lastAttemptAtMillis + (collection to attempts.lastAttemptAtMillis)
                )
            )
        }

    /**
     * Records a successful sync: the cursor moves and the ladder for that collection is cleared.
     *
     * [dataWritten] is the outcome of the write that put the fetched rows on the phone — the caller
     * must pass what actually happened, not `true` by default. When it is false the cursor stays
     * where it was and the attempt is recorded as a failure instead, so a fetch that never landed
     * widens the backoff rather than leaving a sync that retries in a tight loop.
     *
     * [cursorAtMillis] is the server instant the cursor describes, when the answer states one
     * (Phase 6). With two known instants a cursor that would go backwards is refused: an
     * out-of-order answer must not rewind the collection. When either instant is unknown the
     * cursor is taken and the newest known instant is kept.
     *
     * Returns whether the state was written — true does not by itself mean the cursor moved.
     */
    fun recordSuccess(
        ownerId: String,
        collection: String,
        cursor: String?,
        cursorAtMillis: Long,
        nowMillis: Long,
        dataWritten: Boolean
    ): Boolean = synchronized(lock) {
        if (!isSafeOwner(ownerId) || collection.isBlank()) return false
        val state = load(ownerId).copy(ownerId = ownerId)
        if (!dataWritten) {
            val failed = SyncPolicy.afterFailure(attemptsIn(state, collection), nowMillis)
            return write(
                state.copy(
                    failures = state.failures + (collection to failed.failures),
                    nextAttemptAtMillis = state.nextAttemptAtMillis + (collection to failed.nextAttemptAtMillis),
                    lastAttemptAtMillis = state.lastAttemptAtMillis + (collection to failed.lastAttemptAtMillis)
                )
            )
        }
        val attempts = SyncPolicy.afterSuccess(nowMillis)
        val advanced = advanceCursor(state, collection, cursor, dataWritten = true, cursorAtMillis = cursorAtMillis)
        write(
            advanced.copy(
                failures = state.failures + (collection to attempts.failures),
                nextAttemptAtMillis = state.nextAttemptAtMillis + (collection to attempts.nextAttemptAtMillis),
                lastAttemptAtMillis = state.lastAttemptAtMillis + (collection to attempts.lastAttemptAtMillis),
                lastSyncedAtMillis = nowMillis
            )
        )
    }

    /** Everything kept for one account — used by an account switch, or by a targeted purge. */
    fun clear(ownerId: String): Boolean = synchronized(lock) {
        if (!isSafeOwner(ownerId)) return false
        runCatching { !fileOf(ownerId).exists() || fileOf(ownerId).delete() }.getOrDefault(false)
    }

    private fun write(state: SyncAccountState): Boolean {
        if (!isSafeOwner(state.ownerId)) return false
        return files.write(
            fileOf(state.ownerId),
            placeOf(state.ownerId),
            json.encodeToString(SERIALIZER, state),
            durable = false
        )
    }

    companion object {
        private val SERIALIZER = SyncAccountState.serializer()

        /** The longest owner id that can name a file on every filesystem this app runs on. */
        private const val MAX_OWNER_LENGTH = 128

        /**
         * Whether [ownerId] may be used to name a file in the store's directory.
         *
         * Owner ids come from a signed-in session, so this is a fence rather than a threat model:
         * a separator would let a state land outside `files/sync-state`, and a control character
         * would make a file the phone cannot show or remove. `.` and `..` are refused for the same
         * reason. Nothing is ever built from an id that fails this.
         */
        fun isSafeOwner(ownerId: String): Boolean =
            ownerId.isNotBlank() &&
                ownerId.length <= MAX_OWNER_LENGTH &&
                ownerId != "." &&
                ownerId != ".." &&
                ownerId.none { it == '/' || it == '\\' || it.isISOControl() }

        private fun attemptsIn(state: SyncAccountState, collection: String): SyncAttempts = SyncAttempts(
            failures = state.failures[collection] ?: 0,
            nextAttemptAtMillis = state.nextAttemptAtMillis[collection] ?: 0L,
            lastAttemptAtMillis = state.lastAttemptAtMillis[collection] ?: 0L
        )

        /**
         * The cursor for one collection, **only if the data it describes was written**.
         *
         * This is the ordering that makes an interrupted sync re-fetch rather than skip: a crash
         * between "rows applied" and "cursor saved" costs one repeated request (harmless, because
         * applying is idempotent), while the opposite order would silently drop everything between
         * the old and new cursor. `dataWritten` comes from the caller's own write result; this
         * function cannot check it, which is why [recordSuccess] makes the caller state it.
         *
         * A blank collection cannot be named, and a cursor provably older than the stored one is
         * refused rather than allowed to rewind the collection. `cursorAtMillis` is the server
         * instant the cursor describes; when either side's instant is unknown there is nothing to
         * compare, so the cursor is taken and the newest known instant is kept.
         */
        fun advanceCursor(
            state: SyncAccountState,
            collection: String,
            cursor: String?,
            dataWritten: Boolean,
            cursorAtMillis: Long = 0L
        ): SyncAccountState {
            if (!dataWritten) return state
            if (collection.isBlank() || cursor.isNullOrBlank()) return state
            val existing = state.cursors[collection]
            val known = existing?.recordedAtMillis ?: 0L
            if (existing != null && cursorAtMillis > 0L && known > 0L && cursorAtMillis < known) return state
            return state.copy(
                cursors = state.cursors + (collection to SyncCursor(cursor, maxOf(cursorAtMillis, known)))
            )
        }
    }
}

/** One collection's place in the stream, as the server described it. */
@Serializable
data class SyncCursor(val value: String, val recordedAtMillis: Long = 0L)

/**
 * One account's sync state.
 *
 * Keys are collection names ("chats", "groups", "calls"), not endpoints, so a route rename cannot
 * silently orphan a cursor. [ownerId] is stored *inside* the file and checked on read.
 */
@Serializable
data class SyncAccountState(
    val ownerId: String = "",
    val cursors: Map<String, SyncCursor> = emptyMap(),
    val failures: Map<String, Int> = emptyMap(),
    val nextAttemptAtMillis: Map<String, Long> = emptyMap(),
    val lastAttemptAtMillis: Map<String, Long> = emptyMap(),
    val lastSyncedAtMillis: Long = 0L
) {
    /** A cursor is only meaningful together with the account that produced it. */
    fun belongsTo(ownerId: String): Boolean = this.ownerId == ownerId
}
