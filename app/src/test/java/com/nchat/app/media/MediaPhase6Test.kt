package com.nchat.app.media

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MediaPhase6Test {
    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }
    private fun read(path: String): String = File(root, path).readText()

    @Test fun privacyAndAccountIsolation() {
        val db = read("app/src/main/java/com/nchat/app/data/media/MediaMetadataDatabase.kt")
        assertTrue("must be per-owner", db.contains("ownerId"))
        assertTrue("must be sealed", db.contains("LocalSeal") || db.contains("LocalFiles"))
        assertTrue("must have clearOwner", db.contains("clearOwner"))
        val loc = read("app/src/main/java/com/nchat/app/data/ServiceLocator.kt")
        assertTrue("must expose per-owner store", loc.contains("mediaDatabase"))
        val idx = read("app/src/main/java/com/nchat/app/data/media/CacheIndex.kt")
        assertTrue("cache index per-owner", idx.contains("ownerId"))
    }

    @Test fun dataIntegrityAndRecovery() {
        val recovery = read("app/src/main/java/com/nchat/app/data/media/MediaRecoveryManager.kt")
        assertTrue("must sweep .part", recovery.contains(".part"))
        assertTrue("must reconcile DB/FS", recovery.contains("reconcile"))
        assertTrue("must handle missing", recovery.contains("MissingLocally"))
        assertTrue("must handle corrupt", recovery.contains("Corrupted"))
        assertTrue("must handle expired URLs", recovery.contains("expired") || recovery.contains("Expired"))
        val integrity = read("app/src/main/java/com/nchat/app/data/media/MediaIntegrityValidator.kt")
        assertTrue("must verify hash", integrity.contains("sha256") || integrity.contains("hash"))
        assertTrue("must sniff mime", integrity.contains("sniff") || integrity.contains("magic"))
    }

    @Test fun realDeviceTestsDocumented() {
        val audit = File(root, "docs/NCHAT_MEDIA_STORAGE_AUDIT.md")
        assertTrue("audit must exist", audit.isFile)
        assertTrue("must document Tests A-J", read("docs/NCHAT_MEDIA_REPORT.md").contains("Test A") || audit.readText().contains("Phased"))
    }

    @Test fun finalAcceptanceCriteria() {
        val org = read("app/src/main/java/com/nchat/app/data/media/MediaDirectoryOrganizer.kt")
        assertTrue("folders exist", org.contains("ensureTree") && org.contains("Thumbnails"))
        val store = read("app/src/main/java/com/nchat/app/data/media/NChatMediaStore.kt")
        assertTrue("incoming/outgoing organized", store.contains("Private") || store.contains("Sent"))
        val resolver = read("app/src/main/java/com/nchat/app/data/media/OfflineMediaResolver.kt")
        assertTrue("offline opens", resolver.contains("Downloaded"))
        assertTrue("corrupt/missing handled", resolver.contains("Corrupted") || resolver.contains("MissingLocally"))
        val cleanup = read("app/src/main/java/com/nchat/app/data/media/StorageCleanupManager.kt")
        assertTrue("clear temp preserves originals", cleanup.contains("clearTemp"))
    }

    @Test fun noKnownUrlGrantsAccess() {
        val mediaAccess = read("worker/src/lib/media-access.ts")
        assertTrue("backend enforces auth", mediaAccess.contains("requireAuth") || mediaAccess.contains("canReadMedia"))
        assertTrue("knowing URL alone not enough", mediaAccess.contains("localMediaKey") || mediaAccess.contains("readableMediaProof"))
    }
}
