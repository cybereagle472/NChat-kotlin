package com.nchat.app.data.local

import android.content.Context
import com.nchat.app.data.model.CallRecord
import com.nchat.app.network.LocalSeal
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The call list, kept on the phone.
 *
 * It was memory only: every launch opened Calls empty and waited for `GET /calls`, so the tab
 * said "No calls yet" for a second or two even for somebody who had been calling all week, and
 * said it for good with no network. Worse, `refresh()` assigned whatever came back and collapsed
 * a failure to an empty list — one failed call to the server and the history was gone.
 *
 * Rules, the same ones every store beside the encrypted history follows:
 * - **Sealed.** One file per account (`files/call-history/<ownerId>.json`); with nothing to seal
 *   with nothing is written, and the list simply starts empty as before.
 * - **Per account, and gone with it.** Another account on the phone never reads this one's calls,
 *   and "log out and erase" removes it.
 * - **Bounded.** The newest [MAX_RECORDS] calls; a list longer than a phone would ever scroll.
 * - **A cache, not a truth.** A successful refresh replaces it; a failed one leaves it alone.
 */
class CallHistoryStore internal constructor(
    private val root: File,
    seal: () -> LocalSeal?
) {
    constructor(context: Context, seal: () -> LocalSeal?) :
        this(File(context.applicationContext.filesDir, "call-history"), seal)

    /** One call, as it lies on disk. */
    @Serializable
    private data class Entry(
        val id: String,
        val name: String = "",
        val personId: String = "",
        val isVideo: Boolean = false,
        val isOutgoing: Boolean = false,
        val missed: Boolean = false,
        val timestamp: Long = 0L,
        val durationLabel: String? = null,
        val isGroup: Boolean = false
    )

    private val lock = Any()
    private val files = LocalFiles(seal)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(Entry.serializer())

    private fun fileOf(ownerId: String): File = File(root, "$ownerId.json")

    private fun placeOf(ownerId: String): String = "call-history:$ownerId"

    /** The kept call list for [ownerId], newest first; empty when this phone kept none. */
    fun load(ownerId: String): List<CallRecord> = synchronized(lock) {
        if (ownerId.isBlank()) return emptyList()
        val stored = files.read(fileOf(ownerId), placeOf(ownerId)) as? Stored.Readable ?: return emptyList()
        val kept = runCatching { json.decodeFromString(serializer, stored.text) }.getOrNull()
            ?: return emptyList()
        kept.filter { it.id.isNotBlank() }.map { it.toRecord() }
    }

    /** Replaces the whole list for [ownerId]. False when nothing could be sealed or written. */
    fun save(ownerId: String, records: List<CallRecord>): Boolean = synchronized(lock) {
        if (ownerId.isBlank()) return false
        val kept = records
            .filter { it.id.isNotBlank() }
            .sortedByDescending { it.timestamp }
            .take(MAX_RECORDS)
            .map { it.toEntry() }
        // An empty history is worth keeping: it is the difference between "no calls" and
        // "nothing known yet", and both are drawn differently by the tab.
        files.write(fileOf(ownerId), placeOf(ownerId), json.encodeToString(serializer, kept))
    }

    /** Everything kept for one account — used by "log out and erase". */
    fun clear(ownerId: String): Boolean = synchronized(lock) {
        if (ownerId.isBlank()) return false
        runCatching { !fileOf(ownerId).exists() || fileOf(ownerId).delete() }.getOrDefault(false)
    }

    private fun Entry.toRecord(): CallRecord = CallRecord(
        id = id,
        name = name,
        personId = personId,
        isVideo = isVideo,
        isOutgoing = isOutgoing,
        missed = missed,
        timestamp = timestamp,
        durationLabel = durationLabel,
        isGroup = isGroup
    )

    private fun CallRecord.toEntry(): Entry = Entry(
        id = id,
        name = name,
        personId = personId,
        isVideo = isVideo,
        isOutgoing = isOutgoing,
        missed = missed,
        timestamp = timestamp,
        durationLabel = durationLabel,
        isGroup = isGroup
    )

    private companion object {
        /** Long enough for "who called me last week", short enough to stay a list. */
        const val MAX_RECORDS = 500
    }
}
