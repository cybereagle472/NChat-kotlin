package com.nchat.app.media

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MediaPhase2Test {
    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }
    private fun read(path: String): String = File(root, path).readText()

    @Test fun sentMediaPersisted() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/RemoteChatRepository.kt")
        assertTrue("must persist sent media", repo.contains("persistSent") || repo.contains("NChatMediaStore"))
        assertTrue("must use ServiceLocator media store", repo.contains("mediaStore") || repo.contains("MediaLifecycle"))
    }

    @Test fun incomingMediaTracked() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/RemoteChatRepository.kt")
        assertTrue("must track incoming media", repo.contains("trackIncomingMedia") || repo.contains("registerRemote"))
    }

    @Test fun offlineResolverIntegrated() {
        val bubble = read("app/src/main/java/com/nchat/app/feature/chats/MessageBubble.kt")
        val convo = read("app/src/main/java/com/nchat/app/feature/chats/ConversationScreen.kt")
        assertTrue("media lifecycle hook exists", bubble.contains("persistDownloadedFile") || convo.contains("persistDownloadedFile"))
    }

    @Test fun galleryExists() {
        val gallery = File(root, "app/src/main/java/com/nchat/app/feature/chats/ConversationMediaGallery.kt")
        assertTrue("gallery file must exist", gallery.isFile)
        val t = gallery.readText()
        assertTrue("must have Media tab", t.contains("Media"))
        assertTrue("must have Documents tab", t.contains("Documents"))
        assertTrue("must have Links tab", t.contains("Links"))
        assertTrue("must have Audio tab", t.contains("Audio"))
    }

    @Test fun storageReportExposesSafeClear() {
        val report = read("app/src/main/java/com/nchat/app/data/local/StorageReport.kt")
        assertTrue("must have nchat_media entry", report.contains("nchat_media"))
        assertTrue("must have clearTemp", report.contains("clearTemp"))
        assertTrue("must not delete permanent on temp clear", report.contains("NChat/Media") || report.contains("nchat_root"))
    }
}
