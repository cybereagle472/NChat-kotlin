package com.nchat.app.data.media

import android.content.Context
import java.io.File

/**
 * Handles interrupted downloads, crashes, restarts, low storage, duplicate/missing/corrupt,
 * expired URLs, failed uploads, DB/FS inconsistencies — without damaging messages.
 */
class MediaRecoveryManager(
    private val context: Context,
    private val db: MediaMetadataDatabase,
    private val index: CacheIndex
) {
    /** Clean up .part files left by interrupted downloads/crashes. */
    fun sweepIncompleteDownloads(): Int {
        var cleaned = 0
        val tmpDirs = listOf(File(context.cacheDir, "media.tmp"), File(context.cacheDir, "media"), MediaDirectoryOrganizer.thumbnailsRoot(context))
        tmpDirs.forEach { dir ->
            dir.listFiles()?.forEach { f ->
                if (f.name.endsWith(".part") || f.name.endsWith(".tmp")) {
                    if (f.delete()) cleaned++
                }
            }
        }
        // Also sweep NChat/Media .part
        MediaDirectoryOrganizer.mediaRoot(context).walkTopDown().forEach { f ->
            if (f.isFile && f.name.endsWith(".part")) { if (f.delete()) cleaned++ }
        }
        return cleaned
    }

    /** Reconcile DB ↔ FS: remove DB entries for missing files, remove orphan files not in DB. */
    fun reconcile(ownerId: String): ReconcileResult {
        if (ownerId.isBlank()) return ReconcileResult(0,0,0)
        val records = db.allForOwner(ownerId)
        var missing = 0; var corrupt = 0
        records.forEach { rec ->
            val f = File(rec.localPath)
            if (!f.exists() && rec.downloadState == MediaDownloadState.Downloaded.name) {
                db.updateState(ownerId, rec.id, MediaDownloadState.MissingLocally)
                missing++
            } else if (f.isFile && rec.integrityHash != null) {
                val valid = MediaIntegrityValidator.isValid(f, rec.integrityHash)
                if (!valid) { db.updateState(ownerId, rec.id, MediaDownloadState.Corrupted); corrupt++ }
            }
        }
        // Cache index sweep
        val stale = index.sweep(ownerId)
        return ReconcileResult(missing, corrupt, stale)
    }

    data class ReconcileResult(val missingMarked: Int, val corruptMarked: Int, val staleRemoved: Int)

    /** Handle expired URLs: mark as MissingLocally so UI shows offline placeholder, not spinner. */
    fun markExpiredUrls(ownerId: String, expiredUrls: List<String>) {
        expiredUrls.forEach { url ->
            val rec = db.findByRemoteUrl(ownerId, url) ?: return@forEach
            if (File(rec.localPath).exists()) return@forEach
            db.updateState(ownerId, rec.id, MediaDownloadState.MissingLocally)
        }
    }

    /** Recovery after low storage: verify all records still valid. */
    fun verifyAfterLowStorage(ownerId: String): Boolean {
        val result = reconcile(ownerId)
        return result.missingMarked == 0 && result.corruptMarked == 0
    }
}
