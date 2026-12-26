package com.nchat.app.data.local

import android.content.Context
import com.nchat.app.network.LocalSeal
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * When each chat was last read **on this phone**.
 *
 * The unread badge is the server's number, and the server only learns about a read when
 * `POST /messages/read` gets through. A read performed offline therefore used to last exactly one
 * process: the mark lived in a `ConcurrentHashMap`, the app was killed, and the next launch put
 * every badge back — "I read those, why are they unread again?".
 *
 * This is where those marks live instead: one sealed file per account, a map of chat id to the
 * moment it was read here. It is not a source of truth for anything else — the server's count is
 * still the count — and it can only ever *remove* unread attention, never create it.
 *
 * Rules, as everywhere beside the encrypted history ([LocalFiles]):
 * - sealed for the account and for its own path; with nothing to seal with, nothing is written;
 * - per account: `files/read-marks/<ownerId>.json`, so another account never reads it;
 * - bounded: at most [MAX_CHATS] chats, the oldest marks dropped first;
 * - gone with "log out and erase".
 */
class ReadMarkStore internal constructor(
    private val root: File,
    seal: () -> LocalSeal?
) {
    constructor(context: Context, seal: () -> LocalSeal?) :
        this(File(context.applicationContext.filesDir, "read-marks"), seal)

    private val lock = Any()
    private val files = LocalFiles(seal)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = MapSerializer(String.serializer(), Long.serializer())

    private fun fileOf(ownerId: String): File = File(root, "$ownerId.json")

    private fun placeOf(ownerId: String): String = "read-marks:$ownerId"

    /** Every mark kept for [ownerId]; empty when this phone kept none. */
    fun load(ownerId: String): Map<String, Long> = synchronized(lock) {
        if (ownerId.isBlank()) return emptyMap()
        val file = fileOf(ownerId)
        val stored = files.read(file, placeOf(ownerId)) as? Stored.Readable ?: return emptyMap()
        runCatching { json.decodeFromString(serializer, stored.text) }.getOrDefault(emptyMap())
    }

    /** Replaces the whole map for [ownerId]. False when nothing could be sealed or written. */
    fun save(ownerId: String, marks: Map<String, Long>): Boolean = synchronized(lock) {
        if (ownerId.isBlank()) return false
        val kept = marks.entries
            .filter { it.key.isNotBlank() && it.value > 0L }
            .sortedByDescending { it.value }
            .take(MAX_CHATS)
            .associate { it.key to it.value }
        if (kept.isEmpty()) {
            // Nothing left to protect: drop the file rather than keep an empty, guessable one.
            return runCatching { !fileOf(ownerId).exists() || fileOf(ownerId).delete() }.getOrDefault(false)
        }
        files.write(fileOf(ownerId), placeOf(ownerId), json.encodeToString(serializer, kept))
    }

    /** Everything kept for one account — used by "log out and erase". */
    fun clear(ownerId: String): Boolean = synchronized(lock) {
        if (ownerId.isBlank()) return false
        runCatching { !fileOf(ownerId).exists() || fileOf(ownerId).delete() }.getOrDefault(false)
    }

    private companion object {
        /**
         * A ceiling, not a target: a phone with more than this many conversations that were read
         * offline is rare, and the oldest marks are the least likely to be needed again.
         */
        const val MAX_CHATS = 500
    }
}
