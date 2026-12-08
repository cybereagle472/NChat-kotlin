package com.nchat.app.data.media

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * Creates and verifies the NChat/Media/ Private/Sent folder tree.
 *
 * Physical location adapts to scoped-storage:
 *  1. `context.externalMediaDirs.firstOrNull()` → `/storage/emulated/0/Android/media/com.nchat.app/`
 *     (app-specific external media, user-visible in gallery, survives cache clear, removed on uninstall).
 *  2. Fallback → `context.getExternalFilesDir(null)` → `.../Android/data/com.nchat.app/files/`
 *  3. Last resort → `context.filesDir` (internal, always writable, not user-visible).
 *
 * Never uses `cacheDir` as permanent storage — that is purged by the OS.
 */
object MediaDirectoryOrganizer {

    private const val ROOT_NAME = "NChat"
    private const val MEDIA_NAME = "Media"
    private const val THUMBS_NAME = "Thumbnails"

    /** All 8 categories × 2 directions = 16 leaf dirs + Thumbnails. */
    fun allLeafDirs(): List<Pair<MediaCategory, MediaDirection>> =
        MediaCategory.entries.flatMap { cat -> MediaDirection.entries.map { dir -> cat to dir } }

    /** The NChat root: Android/media/com.nchat.app/NChat or fallback. */
    fun nchatRoot(context: Context): File {
        val externalMedia = runCatching {
            context.externalMediaDirs?.firstOrNull { it != null }?.let { File(it, ROOT_NAME) }
        }.getOrNull()
        if (externalMedia != null) return externalMedia

        val externalFiles = context.getExternalFilesDir(null)?.let { File(it.parentFile?.parentFile ?: it, "media/$ROOT_NAME") }
            ?: context.getExternalFilesDir(ROOT_NAME)
        if (externalFiles != null) return externalFiles

        return File(context.filesDir, ROOT_NAME)
    }

    /** NChat/Media/ */
    fun mediaRoot(context: Context): File = File(nchatRoot(context), MEDIA_NAME)

    /** NChat/Thumbnails/ */
    fun thumbnailsRoot(context: Context): File = File(nchatRoot(context), THUMBS_NAME)

    /** Category leaf, e.g. NChat/Media/NChat Images/Private */
    fun categoryDir(context: Context, category: MediaCategory, direction: MediaDirection): File =
        File(File(mediaRoot(context), category.dirName), direction.dirName)

    /** Alternate naming for legacy tests: NChat Images/Private under mediaRoot */
    fun legacyCategoryDir(context: Context, category: MediaCategory, direction: MediaDirection): File =
        categoryDir(context, category, direction)

    /**
     * Ensures the full tree exists. Returns the verified dirs (for testing/reporting).
     * Safe to call on every app start — idempotent mkdirs.
     */
    fun ensureTree(context: Context): List<File> {
        val created = mutableListOf<File>()
        val roots = listOf(nchatRoot(context), mediaRoot(context), thumbnailsRoot(context))
        roots.forEach { dir ->
            if (!dir.isDirectory) dir.mkdirs()
            created += dir
        }
        allLeafDirs().forEach { (cat, dir) ->
            val leaf = categoryDir(context, cat, dir)
            if (!leaf.isDirectory) leaf.mkdirs()
            created += leaf
        }
        // Also create legacy temp dirs outside the tree so old MediaFiles cache can be migrated.
        File(context.cacheDir, "media.tmp").mkdirs()
        return created
    }

    /** True when every expected leaf exists. */
    fun verify(context: Context): Boolean {
        val roots = listOf(nchatRoot(context), mediaRoot(context), thumbnailsRoot(context))
        if (roots.any { !it.isDirectory }) return false
        return allLeafDirs().all { (cat, dir) -> categoryDir(context, cat, dir).isDirectory }
    }

    /** Human-readable report for settings / tests. */
    fun report(context: Context): String = buildString {
        appendLine("Root: ${nchatRoot(context).absolutePath} (${if (nchatRoot(context).isDirectory) "exists" else "missing"})")
        appendLine("Media: ${mediaRoot(context).absolutePath}")
        appendLine("Thumbnails: ${thumbnailsRoot(context).absolutePath}")
        allLeafDirs().forEach { (cat, dir) ->
            val f = categoryDir(context, cat, dir)
            appendLine("  ${cat.dirName}/${dir.dirName}: ${if (f.isDirectory) "ok" else "missing"}")
        }
    }

    /** Total bytes under NChat/ (for StorageReport). */
    fun totalBytes(context: Context): Long = sizeOf(nchatRoot(context))

    fun sizeOf(file: File): Long = when {
        !file.exists() -> 0L
        file.isFile -> file.length()
        else -> file.listFiles()?.sumOf { sizeOf(it) } ?: 0L
    }

    /** Where to place a file given its category + direction. */
    fun destinationFile(
        context: Context,
        category: MediaCategory,
        direction: MediaDirection,
        fileName: String
    ): File {
        val dir = categoryDir(context, category, direction)
        if (!dir.isDirectory) dir.mkdirs()
        return uniqueFile(dir, fileName)
    }

    /** Avoid collisions: photo.jpg → photo (1).jpg, etc. */
    internal fun uniqueFile(dir: File, fileName: String): File {
        var candidate = File(dir, sanitize(fileName))
        if (!candidate.exists()) return candidate
        val base = fileName.substringBeforeLast('.', fileName)
        val ext = fileName.substringAfterLast('.', "")
        val extPart = if (ext != fileName) ".$ext" else ""
        var n = 1
        while (candidate.exists()) {
            candidate = File(dir, "${sanitize(base)} ($n)$extPart")
            n++
            if (n > 999) break
        }
        return candidate
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120).ifBlank { "file" }
}
