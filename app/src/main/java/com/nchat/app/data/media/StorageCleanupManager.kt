package com.nchat.app.data.media

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Safe cleanup — temp/preview clear MUST NOT delete NChat/Media/* originals.
 */
class StorageCleanupManager(
    private val context: Context,
    private val db: MediaMetadataDatabase
) {
    /** Clears only temp: cacheDir/media.tmp + *.part + legacy captures. */
    suspend fun clearTemp(): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        listOf(
            File(context.cacheDir, "media.tmp"),
            File(context.cacheDir, "captures"),
            File(context.cacheDir, "media").let { File(it.parentFile, "media.tmp") }
        ).forEach { dir ->
            freed += MediaDirectoryOrganizer.sizeOf(dir)
            dir.listFiles()?.forEach { f ->
                if (f.name.endsWith(".part") || f.isDirectory) runCatching { f.deleteRecursively() }
                else if (f.name.endsWith(".tmp")) runCatching { if (f.delete()) Unit }
            }
            // Also sweep stray .part inside cache/media
            File(context.cacheDir, "media").listFiles()?.forEach { f ->
                if (f.name.endsWith(".part")) { freed += f.length(); runCatching { f.delete() } }
            }
        }
        freed
    }

    /** Clears persistent preview cache: Coil disk + Thumbnails/. */
    suspend fun clearPreviewCache(): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        val coil = File(context.cacheDir, "media-cache")
        freed += MediaDirectoryOrganizer.sizeOf(coil)
        runCatching { coil.deleteRecursively() }
        val thumbs = MediaDirectoryOrganizer.thumbnailsRoot(context)
        freed += MediaDirectoryOrganizer.sizeOf(thumbs)
        runCatching { thumbs.listFiles()?.forEach { it.delete() } }
        freed
    }

    /** Delete downloaded media — optionally filtered by category, never touches temp/preview. */
    suspend fun deleteDownloaded(ownerId: String, category: MediaCategory? = null): Long = withContext(Dispatchers.IO) {
        val records = if (ownerId.isNotBlank()) db.allForOwner(ownerId) else emptyList()
        val toDelete = if (category != null) records.filter { it.category == category.name } else records
        var freed = 0L
        toDelete.forEach { rec ->
            val f = File(rec.localPath)
            if (f.exists()) { freed += f.length(); runCatching { f.delete() } }
            rec.thumbnailPath?.let { tp -> File(tp).takeIf { it.exists() }?.let { freed += it.length(); runCatching { it.delete() } } }
        }
        if (ownerId.isNotBlank() && category == null) db.clearOwner(ownerId)
        else if (ownerId.isNotBlank()) {
            val remaining = records.filterNot { it.category == category?.name }
            db.save(ownerId, remaining)
        }
        freed
    }

    /** Purge all media for an account (logout). */
    suspend fun purgeAccount(ownerId: String): Long = withContext(Dispatchers.IO) {
        if (ownerId.isBlank()) return@withContext 0L
        val records = db.allForOwner(ownerId)
        var freed = 0L
        records.forEach { rec ->
            File(rec.localPath).takeIf { it.exists() }?.let { freed += it.length(); runCatching { it.delete() } }
        }
        db.clearOwner(ownerId)
        freed
    }
}
