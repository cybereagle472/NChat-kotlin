package com.nchat.app.data.local

import com.nchat.app.core.util.StatusSnapshot
import com.nchat.app.network.LocalSeal
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The little preview kept of a status a message answers.
 *
 * What matters here: it comes back after a restart, it belongs to one account only, it is
 * sealed on disk, it never grows without a ceiling, and it does not keep a full-size picture.
 */
class StatusPreviewStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val sealing = LocalSeal(ByteArray(32) { 3 })
    private val otherSealing = LocalSeal(ByteArray(32) { 4 })
    private val seal: () -> LocalSeal? = { sealing }

    private fun root() = folder.root.resolve("status-previews")

    private fun snapshot(
        id: String = "s1",
        text: String = "GM guys",
        type: String = "text",
        savedAt: Long = 5_000L
    ) = StatusSnapshot(statusId = id, text = text, authorName = "USA", type = type, savedAt = savedAt)

    @Test
    fun aKeptPreviewComesBackAfterARestart() {
        val store = StatusPreviewStore(root(), seal)
        assertTrue(store.save("me", snapshot()))
        val reopened = StatusPreviewStore(root(), seal)
        val kept = reopened.read("me", "s1")
        assertNotNull(kept)
        assertEquals("GM guys", kept!!.snapshot.text)
        assertEquals("USA", kept.snapshot.authorName)
        assertEquals("text", kept.snapshot.type)
        assertFalse(kept.snapshot.hasPoster)
        assertNull(kept.poster)
    }

    @Test
    fun aThumbnailRoundTripsThroughTheSealedFile() {
        val store = StatusPreviewStore(root(), seal)
        val poster = ByteArray(2048) { (it % 251).toByte() }
        assertTrue(store.save("me", snapshot(text = "", type = "image"), poster))
        val kept = store.read("me", "s1")
        assertNotNull(kept)
        assertTrue(kept!!.snapshot.hasPoster)
        assertArrayEquals(poster, kept.poster)
        // The bytes on disk are sealed: a picture of somebody's day is not readable off the
        // phone by anybody but the account that kept it.
        val stored = File(root(), "me").listFiles()!!.first()
        assertTrue(LocalSeal.isSealed(stored.readBytes()))
        assertFalse(String(stored.readBytes(), Charsets.UTF_8).contains("GM guys"))
    }

    @Test
    fun anotherAccountCannotReadIt() {
        assertTrue(StatusPreviewStore(root(), seal).save("me", snapshot()))
        val stranger = StatusPreviewStore(root(), { otherSealing })
        assertNull(stranger.read("me", "s1"))
        // …and its own previews are separate files, never a shared one.
        assertTrue(stranger.save("other", snapshot(id = "s2")))
        assertEquals("GM guys", StatusPreviewStore(root(), seal).read("me", "s1")!!.snapshot.text)
    }

    @Test
    fun withoutASealerNothingIsWritten() {
        val store = StatusPreviewStore(root(), { null })
        assertFalse(store.save("me", snapshot()))
        assertNull(store.read("me", "s1"))
    }

    @Test
    fun anEmptyPreviewIsNotWorthKeeping() {
        val store = StatusPreviewStore(root(), seal)
        assertFalse(store.save("me", snapshot(text = "   "), poster = null))
    }

    @Test
    fun aFullSizePictureIsNotKeptAsAPreview() {
        val store = StatusPreviewStore(root(), seal)
        // A thumbnail that arrives bigger than the ceiling is a copy, not a preview: with no
        // words to keep beside it there is nothing worth a file at all.
        val huge = ByteArray(65 * 1024)
        assertFalse(store.save("me", snapshot(text = "", type = "image"), huge))
        assertNull(store.read("me", "s1"))
        // With words, the words are kept and the oversized picture is dropped.
        assertTrue(store.save("me", snapshot(text = "look at this", type = "image"), huge))
        val kept = store.read("me", "s1")
        assertNotNull(kept)
        assertEquals("look at this", kept!!.snapshot.text)
        assertFalse("a preview is a thumbnail, not a copy", kept.snapshot.hasPoster)
        assertNull(kept.poster)
    }

    @Test
    fun savingTheSameStatusAgainReplacesIt() {
        val store = StatusPreviewStore(root(), seal)
        assertTrue(store.save("me", snapshot(text = "first")))
        assertTrue(store.save("me", snapshot(text = "second")))
        assertEquals("second", store.read("me", "s1")!!.snapshot.text)
        assertEquals(1, File(root(), "me").listFiles()!!.count { it.isFile })
    }

    @Test
    fun theStoreStaysBounded() {
        val store = StatusPreviewStore(root(), seal)
        repeat(80) { index ->
            assertTrue(store.save("me", snapshot(id = "s$index", savedAt = index.toLong())))
        }
        val kept = File(root(), "me").listFiles()!!.count { it.isFile }
        assertTrue("80 previews must not all be kept, found $kept", kept <= 64)
        // The newest ones are the ones that survived.
        assertNotNull(store.read("me", "s79"))
    }

    @Test
    fun erasingAnAccountRemovesItsPreviewsAndNobodyElses() {
        val store = StatusPreviewStore(root(), seal)
        assertTrue(store.save("me", snapshot(id = "mine")))
        assertTrue(store.save("other", snapshot(id = "theirs")))
        assertTrue(store.clear("me"))
        assertNull(store.read("me", "mine"))
        assertNotNull(store.read("other", "theirs"))
        assertFalse(File(root(), "me").exists())
    }

    @Test
    fun aBlankOwnerOrIdIsRefused() {
        val store = StatusPreviewStore(root(), seal)
        assertFalse(store.save("", snapshot()))
        assertFalse(store.save("me", snapshot(id = "")))
        assertNull(store.read("", "s1"))
        assertNull(store.read("me", ""))
    }
}
