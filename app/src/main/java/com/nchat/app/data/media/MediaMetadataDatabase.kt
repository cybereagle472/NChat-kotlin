package com.nchat.app.data.media

import android.content.Context
import com.nchat.app.data.local.LocalFiles
import com.nchat.app.network.LocalSeal
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Per-account sealed JSON index of all permanent media files.
 *
 * Path: `filesDir/media-index/<ownerId>.json` (sealed with LocalSeal).
 * Small enough to hold in memory (one entry per media file); 10k entries ≈ 2 MB.
 * Future Room migration path: implement same interface with SQLite.
 */
class MediaMetadataDatabase(
    private val context: Context,
    private val seal: () -> LocalSeal?
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
    private val files = LocalFiles(seal)
    private val lock = Any()

    private fun indexFile(ownerId: String): File =
        File(File(context.filesDir, "media-index"), "${ownerId}.json")

    private fun placeOf(file: File): String = "media-index:${file.nameWithoutExtension}"

    fun load(ownerId: String): MutableList<MediaRecord> = synchronized(lock) {
        if (ownerId.isBlank()) return mutableListOf()
        val f = indexFile(ownerId)
        when (val stored = files.read(f, placeOf(f))) {
            is com.nchat.app.data.local.Stored.Readable -> {
                runCatching { json.decodeFromString(ListSerializer(MediaRecord.serializer()), stored.text).toMutableList() }.getOrDefault(mutableListOf())
            }
            else -> mutableListOf()
        }
    }

    fun save(ownerId: String, records: List<MediaRecord>): Boolean = synchronized(lock) {
        if (ownerId.isBlank()) return false
        val f = indexFile(ownerId)
        if (records.isEmpty()) {
            runCatching { f.delete() }
            return true
        }
        val text = json.encodeToString(ListSerializer(MediaRecord.serializer()), records)
        files.write(f, placeOf(f), text)
    }

    fun insert(ownerId: String, record: MediaRecord) = synchronized(lock) {
        val list = load(ownerId)
        // Replace existing messageId entry if present (no duplicates per message)
        val idx = list.indexOfFirst { it.messageId == record.messageId && it.messageId.isNotBlank() }
        if (idx >= 0) list[idx] = record else list += record
        save(ownerId, list)
    }

    fun findByMessageId(ownerId: String, messageId: String): MediaRecord? = synchronized(lock) {
        load(ownerId).firstOrNull { it.messageId == messageId }
    }

    fun findByRemoteUrl(ownerId: String, remoteUrl: String): MediaRecord? = synchronized(lock) {
        val all = load(ownerId)
        val key = remoteUrl.substringBefore('?').substringBefore('#')
        all.firstOrNull { it.remoteUrl?.substringBefore('?')?.substringBefore('#') == key || it.remoteKey == key }
            ?: all.firstOrNull { it.remoteUrl == remoteUrl }
    }

    fun findByLocalPath(ownerId: String, localPath: String): MediaRecord? = synchronized(lock) {
        load(ownerId).firstOrNull { it.localPath == localPath }
    }

    fun allForOwner(ownerId: String): List<MediaRecord> = load(ownerId)

    fun delete(ownerId: String, id: String): Boolean = synchronized(lock) {
        val list = load(ownerId)
        val filtered = list.filterNot { it.id == id || it.messageId == id }
        if (filtered.size == list.size) return false
        save(ownerId, filtered)
        // Also delete file on disk if ours
        list.firstOrNull { it.id == id }?.let { rec ->
            runCatching { File(rec.localPath).delete() }
            rec.thumbnailPath?.let { runCatching { File(it).delete() } }
        }
        true
    }

    fun deleteByMessageId(ownerId: String, messageId: String): Boolean = synchronized(lock) {
        val list = load(ownerId)
        val toRemove = list.filter { it.messageId == messageId }
        if (toRemove.isEmpty()) return false
        toRemove.forEach { rec ->
            runCatching { File(rec.localPath).delete() }
            rec.thumbnailPath?.let { runCatching { File(it).delete() } }
        }
        save(ownerId, list.filterNot { it.messageId == messageId })
        true
    }

    fun updateState(ownerId: String, id: String, state: MediaDownloadState): Boolean = synchronized(lock) {
        val list = load(ownerId)
        val idx = list.indexOfFirst { it.id == id || it.messageId == id }
        if (idx < 0) return false
        list[idx] = list[idx].copy(downloadState = state.name, lastAccess = System.currentTimeMillis())
        save(ownerId, list)
    }

    fun count(ownerId: String): Int = load(ownerId).size

    fun sizeBytes(ownerId: String): Long = load(ownerId).sumOf { rec ->
        runCatching { File(rec.localPath).length() }.getOrDefault(0L)
    }

    /** Account isolation: list all ownerIds with an index file (encrypted content not read). */
    fun allOwnerIds(): List<String> {
        val dir = File(context.filesDir, "media-index")
        return dir.listFiles()?.mapNotNull { it.nameWithoutExtension.takeIf { n -> n.isNotBlank() } } ?: emptyList()
    }

    /** Erase this owner's index (logout / clear). */
    fun clearOwner(ownerId: String) = synchronized(lock) {
        runCatching { indexFile(ownerId).delete() }
        Unit
    }

    fun clearAll() = synchronized(lock) {
        val dir = File(context.filesDir, "media-index")
        dir.listFiles()?.forEach { runCatching { it.delete() } }
        Unit
    }
}
