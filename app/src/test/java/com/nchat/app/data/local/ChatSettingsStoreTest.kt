package com.nchat.app.data.local

import com.nchat.app.data.model.DisappearingTimer
import com.nchat.app.network.LocalSeal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Per-chat settings on disk.
 *
 * The one thing this store must never do is answer "Off" for a chat that deletes its messages:
 * that is the wrong answer in the direction that matters (somebody types something private
 * believing it is temporary). So the timer comes back after a restart, it comes back for the
 * right chat only, and it belongs to the account that saw it confirmed.
 */
class ChatSettingsStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val sealing = LocalSeal(ByteArray(32) { 13 })
    private val otherSealing = LocalSeal(ByteArray(32) { 14 })
    private val seal: () -> LocalSeal? = { sealing }

    private fun root() = folder.root.resolve("chat-settings")

    @Test
    fun timersComeBackAfterARestart() {
        val store = ChatSettingsStore(root(), seal)
        assertTrue(
            store.save(
                "me",
                mapOf("chat-1" to DisappearingTimer.Days7.seconds, "chat-2" to DisappearingTimer.Off.seconds)
            )
        )
        val reopened = ChatSettingsStore(root(), seal)
        assertEquals(2, reopened.load("me").size)
        assertEquals(
            DisappearingTimer.Days7,
            reopened.timers("me")["chat-1"]
        )
        assertEquals(DisappearingTimer.Off, reopened.timers("me")["chat-2"])
    }

    @Test
    fun aChatThatIsNotThereIsOffButNeverInventsOne() {
        val store = ChatSettingsStore(root(), seal)
        store.save("me", mapOf("chat-1" to DisappearingTimer.Hours24.seconds))
        val timers = store.timers("me")
        assertEquals(DisappearingTimer.Hours24, timers["chat-1"])
        // The screen already falls back to Off for a chat that is not in the map.
        assertEquals(null, timers["chat-2"])
    }

    @Test
    fun theFileIsSealedAndPerAccount() {
        val store = ChatSettingsStore(root(), seal)
        store.save("me", mapOf("chat-1" to DisappearingTimer.Days30.seconds))
        val raw = File(root(), "me.json").readBytes()
        assertTrue(LocalSeal.isSealed(raw))
        assertFalse(String(raw, Charsets.UTF_8).contains("chat-1"))
        assertEquals(0, ChatSettingsStore(root()) { otherSealing }.load("me").size)
    }

    @Test
    fun nothingIsWrittenWithoutASeal() {
        val store = ChatSettingsStore(root()) { null }
        assertFalse(store.save("me", mapOf("chat-1" to DisappearingTimer.Days7.seconds)))
        assertEquals(0, store.load("me").size)
    }

    @Test
    fun nonsenseIsRefused() {
        val store = ChatSettingsStore(root(), seal)
        store.save("me", mapOf("" to 10, "chat-2" to -5, "chat-3" to DisappearingTimer.Days7.seconds))
        val kept = store.load("me")
        assertEquals(2, kept.size)
        assertFalse(kept.containsKey(""))
        assertEquals(0, kept["chat-2"])
    }

    @Test
    fun anUnknownNumberOfSecondsIsOffRatherThanACrash() {
        val store = ChatSettingsStore(root(), seal)
        store.save("me", mapOf("chat-1" to 12_345))
        assertEquals(DisappearingTimer.Off, store.timers("me")["chat-1"])
    }

    @Test
    fun erasingTheAccountRemovesIt() {
        val store = ChatSettingsStore(root(), seal)
        store.save("me", mapOf("chat-1" to DisappearingTimer.Days7.seconds))
        assertTrue(store.clear("me"))
        assertFalse(File(root(), "me.json").exists())
        assertTrue(store.clear("me"))
        assertFalse(store.clear(""))
    }

    @Test
    fun aCorruptFileIsNotACrash() {
        val store = ChatSettingsStore(root(), seal)
        store.save("me", mapOf("chat-1" to DisappearingTimer.Days7.seconds))
        File(root(), "me.json").writeText("torn write")
        assertEquals(0, store.load("me").size)
    }

    @Test
    fun theStoreIsBounded() {
        val store = ChatSettingsStore(root(), seal)
        store.save("me", (1..650).associate { "chat-$it" to DisappearingTimer.Days7.seconds })
        assertTrue(store.load("me").size <= 500)
    }
}
