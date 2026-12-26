package com.nchat.app.data.local

import com.nchat.app.data.model.CallRecord
import com.nchat.app.network.LocalSeal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The call list on disk, and what a refresh is allowed to do to it.
 *
 * The tab used to open empty and wait for the server; worse, `refresh()` collapsed a failed
 * fetch to an empty list, so one bad moment emptied a month of calls. Both are pinned here.
 */
class CallHistoryStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val sealing = LocalSeal(ByteArray(32) { 11 })
    private val otherSealing = LocalSeal(ByteArray(32) { 12 })
    private val seal: () -> LocalSeal? = { sealing }

    private fun root() = folder.root.resolve("call-history")

    private fun call(
        id: String = "c1",
        name: String = "Ayesha",
        at: Long = 1_700_000_000_000L,
        missed: Boolean = false,
        video: Boolean = false
    ) = CallRecord(
        id = id,
        name = name,
        personId = "p-$id",
        isVideo = video,
        isOutgoing = false,
        missed = missed,
        timestamp = at,
        durationLabel = if (missed) null else "01:20"
    )

    @Test
    fun theListComesBackAfterARestart() {
        val store = CallHistoryStore(root(), seal)
        assertTrue(store.save("me", listOf(call(id = "c1"), call(id = "c2", name = "Bilal", video = true))))
        val kept = CallHistoryStore(root(), seal).load("me")
        assertEquals(2, kept.size)
        assertEquals("Bilal", kept.first { it.id == "c2" }.name)
        assertTrue(kept.first { it.id == "c2" }.isVideo)
        assertEquals("01:20", kept.first { it.id == "c1" }.durationLabel)
    }

    @Test
    fun theFileIsSealedAndPerAccount() {
        val store = CallHistoryStore(root(), seal)
        store.save("me", listOf(call(name = "Ayesha")))
        val raw = File(root(), "me.json").readBytes()
        assertTrue(LocalSeal.isSealed(raw))
        assertFalse(String(raw, Charsets.UTF_8).contains("Ayesha"))
        assertEquals(0, CallHistoryStore(root()) { otherSealing }.load("me").size)
    }

    @Test
    fun nothingIsWrittenWithoutASeal() {
        val store = CallHistoryStore(root()) { null }
        assertFalse(store.save("me", listOf(call())))
        assertEquals(0, store.load("me").size)
    }

    @Test
    fun theNewestAreKeptAndTheOldestFallOff() {
        val store = CallHistoryStore(root(), seal)
        val many = (1..560).map { call(id = "c$it", at = it.toLong()) }
        store.save("me", many)
        val kept = store.load("me")
        assertEquals(500, kept.size)
        assertEquals(560L, kept.first().timestamp)
        assertEquals("newest first", true, kept[0].timestamp > kept[1].timestamp)
        assertFalse(kept.any { it.id == "c1" })
    }

    @Test
    fun anEmptyHistoryIsWorthKeeping() {
        val store = CallHistoryStore(root(), seal)
        assertTrue(store.save("me", emptyList()))
        assertEquals(0, store.load("me").size)
    }

    @Test
    fun erasingTheAccountRemovesIt() {
        val store = CallHistoryStore(root(), seal)
        store.save("me", listOf(call()))
        assertTrue(store.clear("me"))
        assertFalse(File(root(), "me.json").exists())
        assertTrue(store.clear("me"))
    }

    @Test
    fun aBlankOwnerOrACorruptFileIsNotACrash() {
        val store = CallHistoryStore(root(), seal)
        assertFalse(store.save("", listOf(call())))
        assertFalse(store.clear(""))
        store.save("me", listOf(call()))
        File(root(), "me.json").writeText("torn")
        assertEquals(0, store.load("me").size)
    }

    @Test
    fun aFailedRefreshKeepsTheListAndASuccessfulOneReplacesIt() {
        val shown = listOf(call(id = "c1"), call(id = "c2"))
        assertEquals(shown, com.nchat.app.core.util.historyAfterRefresh(shown, null))
        assertEquals(emptyList<CallRecord>(), com.nchat.app.core.util.historyAfterRefresh(shown, emptyList()))
        val fresh = listOf(call(id = "c3"))
        assertEquals(fresh, com.nchat.app.core.util.historyAfterRefresh(shown, fresh))
    }
}
