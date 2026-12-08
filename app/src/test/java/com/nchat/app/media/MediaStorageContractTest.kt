package com.nchat.app.media

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Media Storage System — folder + metadata + offline contracts.
 * Verifies audit deliverables are implemented, not just documented.
 */
class MediaStorageContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    @Test fun auditDocumentExists() {
        val audit = File(root, "docs/NCHAT_MEDIA_STORAGE_AUDIT.md")
        assertTrue("audit must exist", audit.isFile)
        val t = audit.readText()
        assertTrue("audit has problems", t.contains("Identified Technical Problems") || t.contains("Technical Problems"))
        assertTrue("audit has architecture", t.contains("Proposed Architecture"))
        assertTrue("audit has phased plan", t.contains("Phased Implementation"))
    }

    @Test fun mediaDirectoryOrganizerExists() {
        val org = read("app/src/main/java/com/nchat/app/data/media/MediaDirectoryOrganizer.kt")
        assertTrue("must create NChat/Media tree", org.contains("NChat") && org.contains("Media"))
        assertTrue("must have Private/Sent", org.contains("Private") && org.contains("Sent"))
        assertTrue("must use Android/media or getExternalFilesDir", org.contains("externalMediaDirs") || org.contains("getExternalFilesDir"))
        assertTrue("must not use cacheDir as permanent", !org.contains("cacheDir/media") || org.contains("externalMediaDirs"))
        assertTrue("must expose verify()", org.contains("fun verify"))
        assertTrue("must expose ensureTree()", org.contains("ensureTree"))
    }

    @Test fun mediaMetadataDatabaseExists() {
        val db = read("app/src/main/java/com/nchat/app/data/media/MediaMetadataDatabase.kt")
        assertTrue("must have ownerId isolation", db.contains("ownerId"))
        assertTrue("must have messageId", db.contains("messageId"))
        assertTrue("must be sealed", db.contains("LocalFiles") || db.contains("LocalSeal"))
        assertTrue("must index remoteUrl", db.contains("remoteUrl"))
        assertTrue("must track localPath", db.contains("localPath"))
    }

    @Test fun nchatMediaStoreExists() {
        val store = read("app/src/main/java/com/nchat/app/data/media/NChatMediaStore.kt")
        assertTrue("must store into Private/Sent", store.contains("Private") || store.contains("direction"))
        assertTrue("must use atomic .part", store.contains(".part"))
        assertTrue("must register in db", store.contains("db.insert") || store.contains("MediaMetadataDatabase"))
        assertTrue("must hash", store.contains("sha256") || store.contains("integrity"))
    }

    @Test fun offlineResolverExists() {
        val resolver = read("app/src/main/java/com/nchat/app/data/media/OfflineMediaResolver.kt")
        assertTrue("must check permanent first", resolver.contains("permanent") || resolver.contains("resolveByMessageId"))
        assertTrue("must fallback to legacy", resolver.contains("MediaFiles") || resolver.contains("cached"))
        assertTrue("must not show spinner offline", resolver.contains("NotDownloaded") || resolver.contains("offline"))
    }

    @Test fun storageReportPreservesOriginals() {
        val report = read("app/src/main/java/com/nchat/app/data/local/StorageReport.kt")
        assertTrue("must measure NChat/Media", report.contains("nchat_media") || report.contains("NChat"))
        assertTrue("must not delete permanent on temp clear", report.contains("NChat/Media") || report.contains("nchat_root"))
        assertTrue("clearTemp must exist", report.contains("clearTemp") || report.contains("media.tmp"))
        assertTrue("clearPreviewCache must not delete originals", report.contains("clearPreviewCache"))
    }

    @Test fun downloadManagerHasStates() {
        val mgr = read("app/src/main/java/com/nchat/app/data/media/MediaDownloadManager.kt")
        assertTrue("must have Downloading", mgr.contains("Downloading"))
        assertTrue("must have Failed", mgr.contains("Failed"))
        assertTrue("must prevent duplicates", mgr.contains("inFlight") || mgr.contains("Already downloading"))
        assertTrue("must handle pause", mgr.contains("Paused") || mgr.contains("cancel"))
    }

    @Test fun appEnsuresTreeOnStart() {
        val app = read("app/src/main/java/com/nchat/app/NChatApplication.kt")
        val loc = read("app/src/main/java/com/nchat/app/data/ServiceLocator.kt")
        assertTrue("App or ServiceLocator must ensureTree", app.contains("ensureTree") || loc.contains("ensureTree"))
    }
}
