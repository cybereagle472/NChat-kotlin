package com.nchat.app.network

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFolderBehaviorTest {
    @Test
    fun downloadedMediaIsFiledByTypeAndMovingItMakesTheChatFetchItAgain() {
        val root = createTempDir(prefix = "nchat-media-")
        try {
            val store = SealedMediaStore({ root }, maxBytes = Long.MAX_VALUE)
            val bytes = byteArrayOf(1, 2, 3, 4)
            val address = SealedMedia.address(
                "https://example.test/media/file/owner/photo",
                ByteArray(E2eeAttachment.KEY_BYTES) { (it + 1).toByte() },
                bytes.size.toLong(),
                "jpg"
            )
            val saved = store.seed(address, bytes)
            assertNotNull(saved)
            assertEquals("Images", saved!!.parentFile!!.name)
            assertNotNull(store.cached(address))

            // Simulate the user moving the media out of NChat's folder in their file manager.
            assertTrue(saved.renameTo(File(root, "moved-photo.jpg")))
            assertNull(store.cached(address))

            var fetched = false
            try {
                store.local(address) { _, _ ->
                    fetched = true
                    throw IOException("test fetch")
                }
            } catch (_: IOException) {
                // The important behavior is that an absent cached copy invokes the download path.
            }
            assertTrue("missing/moved media should be downloaded again when opened", fetched)
        } finally {
            root.deleteRecursively()
        }
    }
}
