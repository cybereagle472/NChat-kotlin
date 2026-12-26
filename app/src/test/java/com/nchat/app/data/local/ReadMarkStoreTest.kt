package com.nchat.app.data.local

import com.nchat.app.network.LocalSeal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Read marks on disk.
 *
 * The whole point is surviving a restart, so the first test is a second store over the same
 * directory. The rest is the discipline every store beside the encrypted history follows: one
 * account per file, sealed on disk, nothing written when there is nothing to seal with, and
 * erased when the account is.
 */
class ReadMarkStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val sealing = LocalSeal(ByteArray(32) { 7 })
    private val otherSealing = LocalSeal(ByteArray(32) { 8 })
    private val seal: () -> LocalSeal? = { sealing }

    private fun root() = folder.root.resolve("read-marks")

    @Test
    fun marksComeBackAfterARestart() {
        val store = ReadMarkStore(root(), seal)
        assertTrue(store.save("me", mapOf("chat-1" to 1_700_000_000_000L, "chat-2" to 1_700_000_001_000L)))

        val reopened = ReadMarkStore(root(), seal)
        val kept = reopened.load("me")
        assertEquals(2, kept.size)
        assertEquals(1_700_000_000_000L, kept["chat-1"])
        assertEquals(1_700_000_001_000L, kept["chat-2"])
    }

    @Test
    fun theFileIsSealedOnDisk() {
        val store = ReadMarkStore(root(), seal)
        store.save("me", mapOf("chat-1" to 1_700_000_000_000L))
        val file = File(root(), "me.json")
        assertTrue(file.isFile)
        val raw = file.readBytes()
        assertTrue("not readable off the disk", LocalSeal.isSealed(raw))
        assertFalse("and not in the clear", String(raw, Charsets.UTF_8).contains("chat-1"))
    }

    @Test
    fun anotherAccountCannotReadThem() {
        val store = ReadMarkStore(root(), seal)
        store.save("me", mapOf("chat-1" to 1_700_000_000_000L))

        // Same phone, another account signed in: its own (empty) file, never somebody else's.
        val theirs = ReadMarkStore(root()) { otherSealing }
        assertEquals(0, theirs.load("someone-else").size)
        // And even pointed at the first account's name, the key does not open it.
        assertEquals(0, theirs.load("me").size)
    }

    @Test
    fun nothingIsWrittenWithoutASeal() {
        val store = ReadMarkStore(root()) { null }
        assertFalse(store.save("me", mapOf("chat-1" to 1_700_000_000_000L)))
        assertFalse(File(root(), "me.json").exists())
        assertEquals(0, store.load("me").size)
    }

    @Test
    fun aNewSaveReplacesTheOldOne() {
        val store = ReadMarkStore(root(), seal)
        store.save("me", mapOf("chat-1" to 10L, "chat-2" to 20L))
        store.save("me", mapOf("chat-2" to 30L))
        val kept = ReadMarkStore(root(), seal).load("me")
        assertEquals(1, kept.size)
        assertEquals(30L, kept["chat-2"])
    }

    @Test
    fun nonsenseIsNotKept() {
        val store = ReadMarkStore(root(), seal)
        store.save("me", mapOf("" to 10L, "chat-2" to 0L, "chat-3" to -5L, "chat-4" to 40L))
        assertEquals(mapOf("chat-4" to 40L), store.load("me"))
    }

    @Test
    fun theStoreIsBounded() {
        val store = ReadMarkStore(root(), seal)
        val many = (1..650).associate { "chat-$it" to it.toLong() }
        store.save("me", many)
        val kept = ReadMarkStore(root(), seal).load("me")
        assertEquals(500, kept.size)
        // The newest marks are the ones kept.
        assertTrue(kept.containsKey("chat-650"))
        assertFalse(kept.containsKey("chat-1"))
    }

    @Test
    fun erasingTheAccountRemovesTheFile() {
        val store = ReadMarkStore(root(), seal)
        store.save("me", mapOf("chat-1" to 10L))
        assertTrue(store.clear("me"))
        assertFalse(File(root(), "me.json").exists())
        assertEquals(0, ReadMarkStore(root(), seal).load("me").size)
        // Clearing again is not an error: the file is simply not there.
        assertTrue(store.clear("me"))
    }

    @Test
    fun aBlankOwnerIsRefused() {
        val store = ReadMarkStore(root(), seal)
        assertFalse(store.save("", mapOf("chat-1" to 10L)))
        assertEquals(0, store.load("").size)
        assertFalse(store.clear(""))
    }

    @Test
    fun anUnreadableFileIsNotACrash() {
        val store = ReadMarkStore(root(), seal)
        store.save("me", mapOf("chat-1" to 10L))
        File(root(), "me.json").writeText("not a sealed file at all")
        assertEquals(0, store.load("me").size)
    }
}
