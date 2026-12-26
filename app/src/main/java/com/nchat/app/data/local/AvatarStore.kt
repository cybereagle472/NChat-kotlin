package com.nchat.app.data.local

import android.content.Context
import com.nchat.app.core.util.CacheBudget
import com.nchat.app.network.LocalSeal
import java.io.File
import java.security.MessageDigest

/**
 * Display pictures that survive a restart — sealed, per account, bounded.
 *
 * Until now every avatar went through Coil's disk cache in `cacheDir/media-cache`: plaintext
 * (so another account on the phone, or anyone with the files, could see who you talk to),
 * cross-account (one cache for everybody), and in the *cache* directory, which the system is
 * free to clear whenever it wants — so a chat list reopened after a while came back as a wall of
 * silhouettes even though the phone had downloaded every picture already.
 *
 * This store is that cache done properly: the same bytes, sealed for the account that fetched
 * them, in `files/avatars/<ownerId>/`, bounded at [MAX_ENTRIES] pictures and [MAX_BYTES] of them
 * by least-recently-used, and erased with the account.
 *
 * "Only what changed is downloaded again" comes for free: a media URL is unique per upload, so a
 * new photo is a new key and the old one simply ages out of the budget.
 */
class AvatarStore internal constructor(
    private val root: File,
    seal: () -> LocalSeal?
) {
    constructor(context: Context, seal: () -> LocalSeal?) :
        this(File(context.applicationContext.filesDir, "avatars"), seal)

    private val lock = Any()
    private val files = LocalFiles(seal)

    private fun ownerDir(ownerId: String): File = File(root, ownerId)

    private fun fileOf(ownerId: String, url: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        return File(ownerDir(ownerId), digest.joinToString("") { "%02x".format(it) } + ".img")
    }

    private fun placeOf(ownerId: String, url: String): String = "avatar:$ownerId:$url"

    /**
     * The picture kept for [url], or null when this phone has none.
     *
     * A read counts as a use: the file's timestamp is bumped so the budget keeps what is
     * actually being looked at.
     */
    fun read(ownerId: String, url: String): ByteArray? = synchronized(lock) {
        if (ownerId.isBlank() || url.isBlank()) return null
        val file = fileOf(ownerId, url)
        if (!file.isFile) return null
        val stored = runCatching { files.read(file, placeOf(ownerId, url)) }.getOrNull()
        val text = stored as? Stored.Readable
        if (text == null) {
            // Locked (no key right now), foreign or damaged: leave it, it may open later.
            return null
        }
        // The store's own hex helpers (see StatusPreviewStore); anything that is not hex is
        // treated as a damaged file rather than decoded into a picture that cannot be drawn.
        if (text.text.isEmpty() || text.text.any { it !in '0'..'9' && it !in 'a'..'f' }) return null
        val bytes = runCatching { hexToBytes(text.text) }.getOrNull()
        if (bytes == null || bytes.isEmpty()) return null
        runCatching { file.setLastModified(System.currentTimeMillis()) }
        bytes
    }

    /**
     * Keeps [bytes] as the picture for [url]. False when there was nothing to seal with, when the
     * picture is too big to be a display picture, or when the write failed.
     */
    fun save(ownerId: String, url: String, bytes: ByteArray): Boolean = synchronized(lock) {
        if (ownerId.isBlank() || url.isBlank()) return false
        if (bytes.isEmpty() || bytes.size > MAX_PICTURE_BYTES) return false
        val file = fileOf(ownerId, url)
        // Already there and fresh: writing it again would only churn the flash.
        if (file.isFile && file.length() > 0) {
            runCatching { file.setLastModified(System.currentTimeMillis()) }
            return true
        }
        val written = files.write(file, placeOf(ownerId, url), bytesToHex(bytes))
        if (written) enforceBudget(ownerId)
        written
    }

    /** Whether a picture for [url] is already kept — checked before encoding one to store. */
    fun has(ownerId: String, url: String): Boolean = synchronized(lock) {
        if (ownerId.isBlank() || url.isBlank()) return false
        fileOf(ownerId, url).isFile
    }

    /** Everything kept for one account — used by "log out and erase". */
    fun clear(ownerId: String): Boolean = synchronized(lock) {
        if (ownerId.isBlank()) return false
        runCatching {
            val dir = ownerDir(ownerId)
            !dir.exists() || dir.deleteRecursively() || !dir.exists()
        }.getOrDefault(false)
    }

    private fun enforceBudget(ownerId: String) {
        val kept = ownerDir(ownerId).listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() }
            ?: return
        var extra = kept.size - MAX_ENTRIES
        if (extra > 0) {
            for (file in kept) {
                if (extra <= 0) break
                if (file.delete()) extra--
            }
        }
        val left = ownerDir(ownerId).listFiles()?.filter { it.isFile }.orEmpty()
        CacheBudget.trim(left, MAX_BYTES)
    }

    private companion object {
        /** More avatars than this on one phone is a contact list nobody scrolls through. */
        const val MAX_ENTRIES = 300
        /** 24 MB of display pictures: room for years of contact photos at thumbnail size. */
        const val MAX_BYTES = 24L * 1024 * 1024
        /** A "display picture" bigger than this is a photo sent by mistake. */
        const val MAX_PICTURE_BYTES = 512 * 1024
    }
}
