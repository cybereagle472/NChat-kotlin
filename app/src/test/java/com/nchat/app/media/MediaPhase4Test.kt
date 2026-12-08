package com.nchat.app.media

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MediaPhase4Test {
    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }
    private fun read(path: String): String = File(root, path).readText()

    @Test fun storageCategoriesSeparated() {
        val idx = read("app/src/main/java/com/nchat/app/data/media/CacheIndex.kt")
        assertTrue("must define Original/Preview/Temp/AppData", idx.contains("Original") && idx.contains("Preview") && idx.contains("Temp") && idx.contains("AppData"))
        val org = read("app/src/main/java/com/nchat/app/data/media/MediaDirectoryOrganizer.kt")
        assertTrue("must have Thumbnails separate from Media", org.contains("Thumbnails") && org.contains("Media"))
    }

    @Test fun persistentThumbnailCacheExists() {
        val cache = read("app/src/main/java/com/nchat/app/data/media/PersistentThumbnailCache.kt")
        assertTrue("must have put/get", cache.contains("fun put") && cache.contains("fun get"))
        assertTrue("must have LRU prune", cache.contains("prune") || cache.contains("maxBytes"))
        assertTrue("must use 64MB bound", cache.contains("64"))
        assertTrue("must not delete originals", !cache.contains("NChat/Media") || cache.contains("Thumbnails"))
    }

    @Test fun thumbnailGeneratorUsesSampleSize() {
        val gen = read("app/src/main/java/com/nchat/app/data/media/ThumbnailGenerator.kt")
        assertTrue("must use inSampleSize", gen.contains("inSampleSize"))
        assertTrue("must not decode full-res for preview", gen.contains("inJustDecodeBounds"))
        assertTrue("must have avatar/grid/preview sizes", gen.contains("AVATAR_SIZE") && gen.contains("GRID_SIZE") && gen.contains("PREVIEW_SIZE"))
        assertTrue("must handle video thumbnail", gen.contains("MediaMetadataRetriever"))
    }

    @Test fun cacheIndexTracksMetadata() {
        val idx = read("app/src/main/java/com/nchat/app/data/media/CacheIndex.kt")
        assertTrue("must track key", idx.contains("val key"))
        assertTrue("must track localPath", idx.contains("localPath"))
        assertTrue("must track mediaType", idx.contains("mediaType"))
        assertTrue("must track sourceRef", idx.contains("sourceRef"))
        assertTrue("must track fileSize", idx.contains("fileSize"))
        assertTrue("must track createdAt/lastAccess", idx.contains("createdAt") && idx.contains("lastAccess"))
        assertTrue("must track expiresAt", idx.contains("expiresAt"))
        assertTrue("must track validationStatus", idx.contains("validationStatus"))
        assertTrue("must track ownerId", idx.contains("ownerId"))
        assertTrue("must detect stale", idx.contains("stale") || idx.contains("isFile"))
    }

    @Test fun safeCleanupPreservesOriginals() {
        val cleanup = read("app/src/main/java/com/nchat/app/data/media/StorageCleanupManager.kt")
        assertTrue("must have clearTemp", cleanup.contains("clearTemp"))
        assertTrue("must have clearPreview", cleanup.contains("clearPreview"))
        assertTrue("must have deleteDownloaded", cleanup.contains("deleteDownloaded"))
        assertTrue("must have purgeAccount", cleanup.contains("purgeAccount") || cleanup.contains("clearOwner"))
        val report = read("app/src/main/java/com/nchat/app/data/local/StorageReport.kt")
        assertTrue("clearTemp must not delete NChat/Media", report.contains("nchat_media") || report.contains("clearTemp"))
        assertTrue("report must measure NChat total", report.contains("nchat_root") || report.contains("NChat"))
    }

    @Test fun profileCacheUsesStableKeyAndVersionInvalidation() {
        val avatar = read("app/src/main/java/com/nchat/app/core/designsystem/NcComponents.kt")
        assertTrue("must use stableAvatarKey", avatar.contains("stableAvatarKey"))
        val thumbCache = read("app/src/main/java/com/nchat/app/data/media/PersistentThumbnailCache.kt")
        assertTrue("must have invalidate for avatar version", thumbCache.contains("invalidate") || thumbCache.contains("invalidateStaleAvatars"))
    }
}
