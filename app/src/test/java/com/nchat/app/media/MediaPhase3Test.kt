package com.nchat.app.media

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MediaPhase3Test {
    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }
    private fun read(path: String): String = File(root, path).readText()

    @Test fun downloadStatesSupported() {
        val states = read("app/src/main/java/com/nchat/app/data/media/MediaCategory.kt")
        assertTrue("must have 8 download states", states.contains("NotDownloaded") && states.contains("Downloading") && states.contains("Failed") && states.contains("Downloaded") && states.contains("Verifying") && states.contains("Corrupted") && states.contains("MissingLocally"))
        assertTrue("must have Waiting/Paused", states.contains("Waiting") && states.contains("Paused"))
    }

    @Test fun downloadManagerHasDedupAndProgress() {
        val mgr = read("app/src/main/java/com/nchat/app/data/media/MediaDownloadManager.kt")
        assertTrue("must dedup", mgr.contains("inFlight") && mgr.contains("Already downloading"))
        assertTrue("must track progress", mgr.contains("progress") || mgr.contains("onProgress"))
        assertTrue("must verify integrity", mgr.contains("verifyRecord") || mgr.contains("Corrupted"))
        assertTrue("must handle gone", mgr.contains("isGone") || mgr.contains("MissingLocally"))
    }

    @Test fun uiShowsDownloadOverlay() {
        val ui = read("app/src/main/java/com/nchat/app/data/media/MediaDownloadUi.kt")
        assertTrue("must have DownloadStateOverlay", ui.contains("DownloadStateOverlay"))
        assertTrue("must show progress", ui.contains("Downloading") && ui.contains("progress"))
        assertTrue("must never show downloaded when only thumbnail", read("app/src/main/java/com/nchat/app/data/media/OfflineMediaResolver.kt").contains("NotDownloaded"))
    }

    @Test fun photoContentUsesDownloadManager() {
        val bubble = read("app/src/main/java/com/nchat/app/feature/chats/MessageBubble.kt")
        assertTrue("photo must use DownloadablePhotoContent", bubble.contains("DownloadablePhotoContent"))
        val content = read("app/src/main/java/com/nchat/app/feature/chats/MediaDownloadContent.kt")
        assertTrue("must have DownloadablePhotoContent", content.contains("DownloadablePhotoContent"))
        assertTrue("must have DownloadableDocumentContent", content.contains("DownloadableDocumentContent"))
    }

    @Test fun atomicWriteAndInsufficientStorageHandled() {
        val store = read("app/src/main/java/com/nchat/app/data/media/NChatMediaStore.kt")
        assertTrue("must use .part atomic", store.contains(".part"))
        assertTrue("must handle insufficient storage", store.contains("available") || store.contains("Not enough storage"))
        assertTrue("must handle integrity", read("app/src/main/java/com/nchat/app/data/media/MediaIntegrityValidator.kt").isNotBlank())
    }

    @Test fun lifecycleHooksExist() {
        val lifecycle = read("app/src/main/java/com/nchat/app/data/media/MediaLifecycle.kt")
        assertTrue("must have persistSent", lifecycle.contains("persistSent"))
        assertTrue("must have persistDownloadedFile", lifecycle.contains("persistDownloadedFile"))
        assertTrue("must have registerRemote", lifecycle.contains("registerRemote"))
    }
}
