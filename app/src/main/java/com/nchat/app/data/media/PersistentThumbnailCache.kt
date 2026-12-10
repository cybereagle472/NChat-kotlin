package com.nchat.app.data.media

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * Persistent preview cache — NChat/Thumbnails + Coil 128MB, bounded, LRU, per-account index.
 * Never deletes permanent NChat/Media originals.
 */
class PersistentThumbnailCache(
    private val context: Context,
    private val index: CacheIndex
) {
    private val thumbsRoot: File get() = MediaDirectoryOrganizer.thumbnailsRoot(context)
    private val maxBytes: Long = 64L * 1024 * 1024

    private fun keyFor(url: String): String = runCatching {
        MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
    }.getOrElse { url.hashCode().toString(16) }

    fun put(ownerId: String, sourceUrl: String, bytes: ByteArray, mediaType: String = "image/jpeg"): File? = runCatching {
        if (!thumbsRoot.isDirectory) thumbsRoot.mkdirs()
        val key = keyFor(sourceUrl)
        val file = File(thumbsRoot, "$key.jpg")
        val tmp = File(thumbsRoot, "$key.jpg.tmp")
        tmp.writeBytes(bytes)
        tmp.renameTo(file)
        val entry = CacheEntry(
            key = key,
            localPath = file.absolutePath,
            mediaType = mediaType,
            sourceRef = sourceUrl,
            fileSize = bytes.size.toLong(),
            createdAt = System.currentTimeMillis(),
            lastAccess = System.currentTimeMillis(),
            ownerId = ownerId,
            category = CacheCategory.Preview.name
        )
        index.put(entry)
        pruneIfNeeded()
        file
    }.getOrNull()

    fun get(ownerId: String, sourceUrl: String): File? {
        val key = keyFor(sourceUrl)
        val entry = index.get(ownerId, key) ?: run {
            // Fallback without index: direct file lookup
            val f = File(thumbsRoot, "$key.jpg")
            return if (f.isFile) { index.touch(ownerId, key); f } else null
        }
        val f = File(entry.localPath)
        if (!f.isFile) { index.remove(ownerId, key); return null }
        index.touch(ownerId, key)
        return f
    }

    fun invalidate(sourceUrl: String, ownerId: String) {
        val key = keyFor(sourceUrl)
        index.get(ownerId, key)?.let { e -> runCatching { File(e.localPath).delete() } }
        index.remove(ownerId, key)
    }

    /** Version-based invalidation for avatars — caller passes avatarUrl with version query. */
    fun invalidateStaleAvatars(ownerId: String, currentAvatarUrls: Set<String>) {
        val currentKeys = currentAvatarUrls.map { keyFor(it) }.toSet()
        index.all(ownerId).filter { it.mediaType.contains("avatar", true) && it.key !in currentKeys }.forEach { e ->
            runCatching { File(e.localPath).delete() }
            index.remove(ownerId, e.key)
        }
    }

    private fun pruneIfNeeded() {
        val files = thumbsRoot.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        files.sortedBy { it.lastModified() }.forEach { f ->
            if (total <= maxBytes) return
            total -= f.length()
            runCatching { f.delete() }
        }
    }

    fun totalBytes(): Long = thumbsRoot.listFiles()?.sumOf { it.length() } ?: 0L
    fun count(): Int = thumbsRoot.listFiles()?.size ?: 0
    fun clear(): Long {
        val freed = totalBytes()
        thumbsRoot.listFiles()?.forEach { runCatching { it.delete() } }
        return freed
    }
}
