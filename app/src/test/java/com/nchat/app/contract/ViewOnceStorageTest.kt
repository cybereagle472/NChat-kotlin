package com.nchat.app.contract

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Guards the product rule: view-once/status media must not enter durable chat-media storage. */
class ViewOnceStorageTest {
    private val root = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }
    private fun read(path: String) = File(root, path).readText()

    @Test
    fun viewOnceViewerUsesOnlyTheDisposableMediaPath() {
        val viewer = read("app/src/main/java/com/nchat/app/feature/chats/Step5ChatUi.kt")
        assertTrue(viewer.contains("MediaFiles.ephemeralFile(url, extension)"))
        assertFalse(viewer.contains("MediaFiles.bytes(url)"))

        val media = read("app/src/main/java/com/nchat/app/network/MediaFiles.kt")
        val ephemeral = media.substringAfter("suspend fun ephemeralFile(").substringBefore("suspend fun bytes(")
        assertTrue(ephemeral.contains("File(context.cacheDir, folderName)"))
        assertTrue(ephemeral.contains("temporaryFolder: String = \"view-once\""))
        assertFalse(ephemeral.contains("sealedFiles.local"))
        assertTrue(media.contains("fun clearTemporaryMedia(context: Context)"))

        val app = read("app/src/main/java/com/nchat/app/NChatApplication.kt")
        assertTrue(app.contains("MediaFiles.clearTemporaryMedia(this)"))

        val status = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        assertTrue(status.contains("MediaFiles.ephemeralFile(url, \"jpg\", \"status\")"))
        assertTrue(status.contains("MediaFiles.ephemeralFile(url, \"mp4\", \"status\")"))
        assertFalse(status.contains("MediaFiles.local(url)"))
    }

    @Test
    fun sendingViewOnceDoesNotSeedDurableMediaOrEnterTheOutbox() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/RemoteChatRepository.kt")
        assertTrue(repo.contains("if (cacheOnDevice) MediaFiles.sealedFiles.seed(address, content)"))
        assertTrue(repo.contains("cacheOnDevice = !viewOnce"))
        assertTrue(repo.contains("if (!viewOnce && !enqueue(row)) return"))
        assertTrue(repo.contains("if (!effectiveViewOnce && !enqueue(queuedEntry)) return@launch"))
        assertTrue(repo.contains("View-once media needs a connection and cannot be queued"))
        assertTrue(repo.contains("if (viewOnce) MediaFiles.sealedFiles.forget(sealedAddress ?: media)"))
        assertTrue(repo.contains("stream(chatId).value.firstOrNull { it.id == messageId }?.let { forgetSealed(chatId, it) }"))

        val server = read("worker/src/routes/messages.ts")
        assertTrue(server.contains("SET viewed_at = ?1, media_url = NULL, thumbnail_url = NULL, content = ''"))
        // WP-02: revoke trust/consume grants in the claim batch, then delete R2 bytes only when
        // no other live reference shares the key — never an unguarded raw MEDIA.delete(key).
        assertTrue(server.contains("consumeViewOnceStatements(c.env, candidateKeys, id, viewedAt)"))
        assertTrue(server.contains("await deleteUnreferencedMediaKeys(c.env, candidateKeys)"))
        assertFalse(server.contains("await c.env.MEDIA.delete(key)"))
    }

    @Test
    fun statusesExpireAndExpiredRowsAndUnreferencedFilesAreCleaned() {
        val route = read("worker/src/routes/status.ts")
        assertTrue(route.contains("Date.now() + 24 * 3600 * 1000"))
        val cleanup = read("worker/src/lib/media-cleanup.ts")
        assertTrue(cleanup.contains("DELETE FROM statuses WHERE datetime(expires_at) <= datetime(?1)"))
        assertTrue(cleanup.contains("unreferencedDeleted"))
    }
}
