package com.nchat.app.data.media

import android.content.Context
import com.nchat.app.data.local.LocalFiles
import com.nchat.app.network.LocalSeal
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Categories A–D from spec Part 4. */
enum class CacheCategory { Original, Preview, Temp, AppData }

/** One row of the persistent cache index — survives restart, per-account isolated. */
@Serializable
data class CacheEntry(
    val key: String,
    val localPath: String,
    val mediaType: String,
    val sourceRef: String,
    val fileSize: Long,
    val createdAt: Long,
    val lastAccess: Long,
    val expiresAt: Long? = null,
    val validationStatus: String = "valid",
    val ownerId: String,
    val category: String = CacheCategory.Preview.name
)

/**
 * Persistent cache index — sealed per-owner JSON at filesDir/cache-index/<ownerId>.json
 * Tracks every preview/thumbnail so missing/stale/corrupt can be detected without scanning FS.
 */
class CacheIndex(
    private val context: Context,
    private val seal: () -> LocalSeal?
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val files = LocalFiles(seal)
    private val lock = Any()

    private fun indexFile(ownerId: String): File = File(File(context.filesDir, "cache-index"), "${ownerId}.json")
    private fun placeOf(f: File): String = "cache-index:${f.nameWithoutExtension}"

    fun load(ownerId: String): MutableList<CacheEntry> = synchronized(lock) {
        if (ownerId.isBlank()) return mutableListOf()
        val f = indexFile(ownerId)
        when (val s = files.read(f, placeOf(f))) {
            is com.nchat.app.data.local.Stored.Readable -> runCatching { json.decodeFromString(ListSerializer(CacheEntry.serializer()), s.text).toMutableList() }.getOrDefault(mutableListOf())
            else -> mutableListOf()
        }
    }

    fun save(ownerId: String, entries: List<CacheEntry>): Boolean = synchronized(lock) {
        if (ownerId.isBlank()) return false
        val f = indexFile(ownerId)
        if (entries.isEmpty()) { runCatching { f.delete() }; return true }
        val text = json.encodeToString(ListSerializer(CacheEntry.serializer()), entries)
        files.write(f, placeOf(f), text)
    }

    fun put(entry: CacheEntry) = synchronized(lock) {
        val list = load(entry.ownerId)
        val idx = list.indexOfFirst { it.key == entry.key }
        if (idx >= 0) list[idx] = entry else list += entry
        save(entry.ownerId, list)
    }

    fun get(ownerId: String, key: String): CacheEntry? = load(ownerId).firstOrNull { it.key == key }
    fun remove(ownerId: String, key: String): Boolean = synchronized(lock) {
        val list = load(ownerId)
        val filtered = list.filterNot { it.key == key }
        if (filtered.size == list.size) return false
        save(ownerId, filtered)
        true
    }

    fun touch(ownerId: String, key: String) {
        val e = get(ownerId, key) ?: return
        put(e.copy(lastAccess = System.currentTimeMillis()))
    }

    fun all(ownerId: String): List<CacheEntry> = load(ownerId)
    fun count(ownerId: String): Int = load(ownerId).size
    fun totalBytes(ownerId: String): Long = load(ownerId).sumOf { it.fileSize }

    /** Detect stale: file missing on disk but index says valid. */
    fun staleEntries(ownerId: String): List<CacheEntry> = load(ownerId).filter { !File(it.localPath).isFile }

    /** Sweep corrupted/missing. */
    fun sweep(ownerId: String): Int = synchronized(lock) {
        val list = load(ownerId)
        val valid = list.filter { File(it.localPath).isFile && it.validationStatus == "valid" }
        val removed = list.size - valid.size
        if (removed > 0) save(ownerId, valid)
        removed
    }

    fun clearOwner(ownerId: String) { synchronized(lock) { runCatching { indexFile(ownerId).delete() } } }
}
