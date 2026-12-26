package com.nchat.app.data.local

import android.content.Context
import com.nchat.app.core.util.STATUS_REPLY_TEXT_LIMIT
import com.nchat.app.core.util.StatusSnapshot
import com.nchat.app.network.LocalSeal
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * The little this phone keeps of a status that a message answers.
 *
 * A status lives 24 hours and can be deleted sooner; the reply that quoted it is an ordinary
 * message and stays forever. Until now the quote card *resolved* the update from the live feed,
 * so the day the update went the card turned into a label — the words, or the thumbnail, were
 * gone even though the message was still there. This store is the fix: when a card first sees
 * the update on this phone it keeps a preview — the caption, or a bounded thumbnail — and the
 * card can go on showing it after the update is deleted or ages out.
 *
 * Rules, the same ones every store beside the encrypted history follows:
 * - **Sealed.** One file per status, sealed for this account and for its own path
 *   ([LocalFiles]); with nothing to seal with, nothing is written. The thumbnail inside is
 *   already a *decoded* picture, so the file must not be readable off the disk either.
 * - **Per account.** `files/status-previews/<ownerId>/` — a second sign-in can never read the
 *   first one's previews, and "log out and erase" removes the whole directory.
 * - **Bounded.** At most [MAX_ENTRIES] previews and [MAX_BYTES] of them; the oldest go first.
 *   A picture bigger than [MAX_POSTER_BYTES] is not kept: a preview is a thumbnail, not a copy.
 * - **Never a source of truth.** The live update always wins; this is only what to draw when
 *   there is no live update to draw.
 */
class StatusPreviewStore internal constructor(
    private val root: File,
    seal: () -> LocalSeal?
) {
    constructor(context: Context, seal: () -> LocalSeal?) :
        this(File(context.applicationContext.filesDir, "status-previews"), seal)

    private val lock = Any()
    private val files = LocalFiles(seal)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** One kept preview, as it lies on disk. [poster] is hex so it seals like the rest of it. */
    @Serializable
    private data class Entry(
        val statusId: String,
        val text: String = "",
        val author: String = "",
        val type: String = "text",
        val poster: String? = null,
        val savedAt: Long = 0L
    )

    /** What the caller gets back: the snapshot plus its picture, when one was kept. */
    class Kept(val snapshot: StatusSnapshot, val poster: ByteArray?)

    private fun ownerDir(ownerId: String): File = File(root, ownerId)

    private fun fileOf(ownerId: String, statusId: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(statusId.toByteArray(Charsets.UTF_8))
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(ownerDir(ownerId), "$name.json")
    }

    private fun placeOf(ownerId: String, statusId: String): String = "status-preview:$ownerId:$statusId"

    /** The preview kept for [statusId], or null when this phone kept none. */
    fun read(ownerId: String, statusId: String): Kept? = synchronized(lock) {
        if (ownerId.isBlank() || statusId.isBlank()) return null
        val file = fileOf(ownerId, statusId)
        val stored = files.read(file, placeOf(ownerId, statusId)) as? Stored.Readable ?: return null
        val entry = runCatching { json.decodeFromString(Entry.serializer(), stored.text) }.getOrNull()
            ?: return null
        if (entry.statusId != statusId) return null
        val poster = entry.poster?.let { raw -> runCatching { hexToBytes(raw) }.getOrNull() }
        Kept(
            snapshot = StatusSnapshot(
                statusId = entry.statusId,
                text = entry.text,
                authorName = entry.author,
                type = entry.type,
                hasPoster = poster != null && poster.isNotEmpty(),
                savedAt = entry.savedAt
            ),
            poster = poster
        )
    }

    /**
     * Keeps [snapshot] — and [poster], when it is small enough to be a preview — for this account.
     *
     * False when there was nothing to seal with, when the write failed, or when the snapshot has
     * neither words nor a picture to keep.
     */
    fun save(ownerId: String, snapshot: StatusSnapshot, poster: ByteArray? = null): Boolean = synchronized(lock) {
        if (ownerId.isBlank() || snapshot.statusId.isBlank()) return false
        val kept = poster?.takeIf { it.isNotEmpty() && it.size <= MAX_POSTER_BYTES }
        val text = snapshot.text.take(STATUS_REPLY_TEXT_LIMIT)
        if (text.isBlank() && kept == null) return false
        val entry = Entry(
            statusId = snapshot.statusId,
            text = text,
            author = snapshot.authorName,
            type = snapshot.type,
            poster = kept?.let { bytesToHex(it) },
            savedAt = if (snapshot.savedAt > 0L) snapshot.savedAt else System.currentTimeMillis()
        )
        val file = fileOf(ownerId, snapshot.statusId)
        val written = files.write(
            file,
            placeOf(ownerId, snapshot.statusId),
            json.encodeToString(Entry.serializer(), entry)
        )
        if (written) trim(ownerId)
        written
    }

    /** Everything kept for one account — used by "log out and erase". */
    fun clear(ownerId: String): Boolean = synchronized(lock) {
        if (ownerId.isBlank()) return false
        val dir = ownerDir(ownerId)
        runCatching { dir.deleteRecursively() }.isSuccess
    }

    /** Drops the oldest previews until the count and the bytes are inside the ceiling. */
    private fun trim(ownerId: String) {
        val dir = ownerDir(ownerId)
        val all = dir.listFiles()?.filter { it.isFile } ?: return
        var total = all.sumOf { it.length() }
        if (all.size <= MAX_ENTRIES && total <= MAX_BYTES) return
        // Oldest first: a preview nobody has looked at for weeks is the one to lose.
        for (file in all.sortedBy { it.lastModified() }) {
            if (all.size <= MAX_ENTRIES && total <= MAX_BYTES) return
            // Count the survivors, not the original list: deleting one must move the ceiling.
            val remaining = dir.listFiles()?.count { it.isFile } ?: 0
            if (remaining <= MAX_ENTRIES && total <= MAX_BYTES) return
            val size = file.length()
            if (runCatching { file.delete() }.getOrDefault(false)) total -= size
        }
    }

    private companion object {
        const val MAX_ENTRIES = 64
        const val MAX_BYTES = 8L * 1024 * 1024

        /** A preview, not a copy: a thumbnail that arrives bigger than this is not kept. */
        const val MAX_POSTER_BYTES = 64 * 1024
    }
}

/*
 * Hex rather than java.util.Base64: the app runs on API 24 and Base64 arrived in 26, and
 * android.util.Base64 would tie a store that is otherwise plain Kotlin to the platform (and to
 * a phone) for no reason. A thumbnail is small enough that the 2× cost is a rounding error
 * beside the sealing and the file itself.
 */
internal fun bytesToHex(bytes: ByteArray): String {
    val out = StringBuilder(bytes.size * 2)
    for (byte in bytes) {
        val value = byte.toInt() and 0xFF
        out.append(HEX_DIGITS[value ushr 4]).append(HEX_DIGITS[value and 0x0F])
    }
    return out.toString()
}

internal fun hexToBytes(text: String): ByteArray {
    require(text.length % 2 == 0) { "hex text has an odd length" }
    val out = ByteArray(text.length / 2)
    for (index in out.indices) {
        val high = HEX_DIGITS.indexOf(text[index * 2])
        val low = HEX_DIGITS.indexOf(text[index * 2 + 1])
        require(high >= 0 && low >= 0) { "not a hex digit" }
        out[index] = ((high shl 4) or low).toByte()
    }
    return out
}

private const val HEX_DIGITS = "0123456789abcdef"

