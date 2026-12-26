package com.nchat.app.data.local

import com.nchat.app.core.util.SyncAttempts
import com.nchat.app.core.util.SyncPolicy
import com.nchat.app.network.LocalSeal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The per-account sync state on disk.
 *
 * Four properties matter more than any feature: a file that is missing or unreadable must mean
 * "start from the beginning" rather than "skip ahead"; one account's cursor must never be readable
 * or reusable by another; the cursor must not be able to move before the data it describes has been
 * written, or to move backwards at all; and two writers must not be able to lose each other's work.
 */
class SyncStateStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val sealing = LocalSeal(ByteArray(32) { 7 })
    private val otherSealing = LocalSeal(ByteArray(32) { 8 })
    private val seal: () -> LocalSeal? = { sealing }

    private val t0 = 1_700_000_000_000L

    private fun root() = folder.root.resolve("sync-state")

    private fun state(owner: String) = SyncAccountState(
        ownerId = owner,
        cursors = mapOf("chats" to SyncCursor("2026-12-26T08:00:00Z"))
    )

    /** A state written by hand, sealed exactly as the store seals, for the layout tests. */
    private fun writeRaw(owner: String, body: String) {
        val written = LocalFiles(seal).write(File(root(), "$owner.json"), "sync-state:$owner", body)
        assertTrue("the fixture has to reach the disk", written)
    }

    // ------------------------------------------------------------------ persistence

    @Test
    fun theCursorComesBackAfterARestart() {
        assertTrue(SyncStateStore(root(), seal).save(state("me")))
        val reopened = SyncStateStore(root(), seal)
        assertEquals("2026-12-26T08:00:00Z", reopened.cursorOf("me", "chats"))
    }

    @Test
    fun theFileIsSealedOnDisk() {
        SyncStateStore(root(), seal).save(state("me"))
        val raw = File(root(), "me.json").readBytes()
        assertTrue("nothing readable may be on disk", !String(raw).contains("2026-12-26"))
        assertTrue("sealed by LocalFiles", sealing.sealedHere(raw))
    }

    @Test
    fun aMissingFileMeansStartFromTheBeginning() {
        // Not an error: no cursor is what a fresh install and a fresh account both look like, and
        // the caller's answer is one full refresh — the behaviour the app has today.
        val store = SyncStateStore(root(), seal)
        assertEquals(SyncAccountState(), store.load("me"))
        assertNull(store.cursorOf("me", "chats"))
        assertTrue(store.attemptsOf("me", "chats").idle)
    }

    @Test
    fun aCorruptFileAlsoMeansStartFromTheBeginning() {
        // A torn write or a file from another build. Guessing would risk skipping rows.
        root().mkdirs()
        File(root(), "me.json").writeText("{not json at all")
        assertEquals(SyncAccountState(), SyncStateStore(root(), seal).load("me"))
    }

    @Test
    fun nothingIsWrittenWithoutSomethingToSealWith() {
        val store = SyncStateStore(root()) { null }
        assertFalse("no seal, no write", store.save(state("me")))
        assertFalse(File(root(), "me.json").exists())
    }

    @Test
    fun aBlankOwnerIsRefusedEverywhere() {
        val store = SyncStateStore(root(), seal)
        assertFalse(store.save(state("")))
        assertEquals(SyncAccountState(), store.load(""))
        assertNull(store.cursorOf("", "chats"))
        assertFalse(store.clear(""))
    }

    // ------------------------------------------------------------------ layout compatibility

    @Test
    fun aFileFromAnOlderLayoutStillLoadsWithItsDefaults() {
        // A state written before a field existed: every field but the owner has a default, so the
        // file still means something rather than being thrown away and costing a full refresh.
        writeRaw("me", """{"ownerId":"me"}""")
        val loaded = SyncStateStore(root(), seal).load("me")
        assertEquals("me", loaded.ownerId)
        assertTrue(loaded.cursors.isEmpty())
        assertTrue(loaded.failures.isEmpty())
        assertEquals(0L, loaded.lastSyncedAtMillis)
    }

    @Test
    fun unknownFieldsAreIgnoredRatherThanDiscardingTheState() {
        // A newer build's field, read by an older one: the state must survive, not be reset.
        writeRaw(
            "me",
            """{"ownerId":"me","cursors":{"chats":{"value":"c-1","recordedAtMillis":5,"later":true}},""" +
                """"aFieldFromTheFuture":[1,2,3]}"""
        )
        val store = SyncStateStore(root(), seal)
        assertEquals("c-1", store.cursorOf("me", "chats"))
        assertEquals(5L, store.load("me").cursors.getValue("chats").recordedAtMillis)
    }

    // ------------------------------------------------------------------ account isolation

    @Test
    fun anotherAccountsFileIsNeverReadable() {
        SyncStateStore(root(), seal).save(state("me"))
        // Same directory, a different account's key: sealed, unreadable, and reported as "no
        // cursor" rather than as somebody else's.
        val other = SyncStateStore(root()) { otherSealing }
        assertEquals(SyncAccountState(), other.load("me"))
        assertNull(other.cursorOf("me", "chats"))
    }

    @Test
    fun stateCopiedUnderAnotherNameIsRefused() {
        // The place a file was sealed for is authenticated with it, so a copied file does not open.
        SyncStateStore(root(), seal).save(state("me"))
        File(root(), "me.json").copyTo(File(root(), "someone-else.json"), overwrite = true)
        assertEquals(SyncAccountState(), SyncStateStore(root(), seal).load("someone-else"))
    }

    @Test
    fun theOwnerInsideTheFileIsCheckedOnRead() {
        // Defence in depth behind the sealed place: this file was sealed *for* "me"'s place, so it
        // opens — and then says it belongs to somebody else. It must be refused, not adopted.
        writeRaw("me", """{"ownerId":"intruder","cursors":{"chats":{"value":"not-mine"}}}""")
        val store = SyncStateStore(root(), seal)
        assertEquals(SyncAccountState(), store.load("me"))
        assertNull(store.cursorOf("me", "chats"))
        assertFalse(store.load("me").belongsTo("me"))
    }

    @Test
    fun eachAccountKeepsItsOwnPlaceInTheStream() {
        val store = SyncStateStore(root(), seal)
        store.save(SyncAccountState(ownerId = "a", cursors = mapOf("chats" to SyncCursor("A-cursor"))))
        store.save(SyncAccountState(ownerId = "b", cursors = mapOf("chats" to SyncCursor("B-cursor"))))
        assertEquals("A-cursor", store.cursorOf("a", "chats"))
        assertEquals("B-cursor", store.cursorOf("b", "chats"))
    }

    @Test
    fun clearingOneAccountLeavesTheOther() {
        val store = SyncStateStore(root(), seal)
        store.save(SyncAccountState(ownerId = "a", cursors = mapOf("chats" to SyncCursor("A-cursor"))))
        store.save(SyncAccountState(ownerId = "b", cursors = mapOf("chats" to SyncCursor("B-cursor"))))
        assertTrue(store.clear("a"))
        assertNull("the erased account is gone", store.cursorOf("a", "chats"))
        assertEquals("the other is untouched", "B-cursor", store.cursorOf("b", "chats"))
    }

    @Test
    fun anOwnerIdThatCouldLeaveTheDirectoryIsRefused() {
        val store = SyncStateStore(root(), seal)
        listOf("../escape", "a/b", "a\\b", "..", ".", "a\u0000b", "  ").forEach { bad ->
            assertFalse("save($bad)", store.save(SyncAccountState(ownerId = bad)))
            assertEquals("load($bad)", SyncAccountState(), store.load(bad))
            assertNull("cursorOf($bad)", store.cursorOf(bad, "chats"))
            assertFalse("clear($bad)", store.clear(bad))
        }
        assertFalse("nothing escaped the directory", File(folder.root, "escape.json").exists())
        // The rule itself is readable, so a caller can check before building anything.
        assertTrue(SyncStateStore.isSafeOwner("8f14e45f-ceea-467f-a1b2-0f3d4c5b6a79"))
        assertFalse(SyncStateStore.isSafeOwner("a/b"))
        assertFalse(SyncStateStore.isSafeOwner("x".repeat(200)))
    }

    // ------------------------------------------------------------------ ordering and retries

    @Test
    fun theCursorCannotMoveBeforeTheDataIsWritten() {
        val before = SyncAccountState(ownerId = "me", cursors = mapOf("chats" to SyncCursor("old")))
        val refused = SyncStateStore.advanceCursor(before, "chats", "new", dataWritten = false)
        assertEquals("old", refused.cursors["chats"]?.value)

        val allowed = SyncStateStore.advanceCursor(before, "chats", "new", dataWritten = true)
        assertEquals("new", allowed.cursors["chats"]?.value)
    }

    @Test
    fun aFailedWriteLeavesTheStoredCursorWhereItWas() {
        val store = SyncStateStore(root(), seal)
        store.save(SyncAccountState(ownerId = "me", cursors = mapOf("chats" to SyncCursor("old"))))

        // The sync applied nothing (a failed fetch, a failed cache write, a crash): the state is
        // rebuilt from the store, so re-reading still gives the old cursor and the next sync
        // fetches the same window again. Idempotent apply makes that harmless.
        val unchanged = SyncStateStore.advanceCursor(store.load("me"), "chats", "new", dataWritten = false)
        store.save(unchanged)
        assertEquals("old", store.cursorOf("me", "chats"))
    }

    @Test
    fun aSuccessThatNeverReachedThePhoneDoesNotMoveTheCursor() {
        // The end-to-end shape of the ordering: the caller says the rows did not land, so the
        // cursor stays and the attempt is counted as a failure instead of being forgotten.
        val store = SyncStateStore(root(), seal)
        store.save(SyncAccountState(ownerId = "me"))
        store.recordSuccess("me", "chats", "c-1", cursorAtMillis = 1_000L, nowMillis = t0, dataWritten = true)
        assertEquals("c-1", store.cursorOf("me", "chats"))

        store.recordSuccess("me", "chats", "c-2", cursorAtMillis = 2_000L, nowMillis = t0 + 60_000L, dataWritten = false)

        assertEquals("the cursor did not move", "c-1", store.cursorOf("me", "chats"))
        assertEquals("and it counts as a failure", 1, store.attemptsOf("me", "chats").failures)
        assertEquals("the last successful sync is untouched", t0, store.load("me").lastSyncedAtMillis)
        assertFalse(
            "so the ladder holds the next attempt back",
            SyncPolicy.shouldAttempt(store.attemptsOf("me", "chats"), t0 + 61_000L, online = true)
        )
    }

    @Test
    fun aCursorThatWouldGoBackwardsIsRefused() {
        val store = SyncStateStore(root(), seal)
        store.save(SyncAccountState(ownerId = "me"))
        store.recordSuccess("me", "chats", "c-2", cursorAtMillis = 2_000L, nowMillis = t0, dataWritten = true)

        // An answer that arrives late, describing an older window: taken silently it would rewind
        // the collection and re-fetch everything since.
        store.recordSuccess("me", "chats", "c-1", cursorAtMillis = 1_000L, nowMillis = t0 + 1_000L, dataWritten = true)
        assertEquals("c-2", store.cursorOf("me", "chats"))
        assertEquals(2_000L, store.load("me").cursors.getValue("chats").recordedAtMillis)

        // Without an instant there is nothing to compare, so the cursor is taken and the newest
        // known instant is kept rather than lost.
        val advanced = SyncStateStore.advanceCursor(
            store.load("me"), "chats", "c-unknown", dataWritten = true
        )
        assertEquals("c-unknown", advanced.cursors.getValue("chats").value)
        assertEquals(2_000L, advanced.cursors.getValue("chats").recordedAtMillis)
    }

    @Test
    fun aBlankCollectionNameIsRefused() {
        val store = SyncStateStore(root(), seal)
        store.save(SyncAccountState(ownerId = "me"))
        assertFalse(store.recordAttempt("me", "  ", SyncAttempts(failures = 1)))
        assertFalse(
            store.recordSuccess("me", "", "c", cursorAtMillis = 1L, nowMillis = t0, dataWritten = true)
        )
        assertNull(store.cursorOf("me", ""))
        val before = SyncAccountState(ownerId = "me")
        assertEquals(before, SyncStateStore.advanceCursor(before, " ", "c", dataWritten = true))
        assertTrue("and no collection was invented", store.load("me").cursors.isEmpty())
    }

    @Test
    fun aBlankCursorDoesNotEraseAGoodOne() {
        val before = SyncAccountState(ownerId = "me", cursors = mapOf("chats" to SyncCursor("good")))
        assertEquals("good", SyncStateStore.advanceCursor(before, "chats", null, true).cursors["chats"]?.value)
        assertEquals("good", SyncStateStore.advanceCursor(before, "chats", "  ", true).cursors["chats"]?.value)
    }

    @Test
    fun attemptsArePersistedPerCollection() {
        val store = SyncStateStore(root(), seal)
        store.save(SyncAccountState(ownerId = "me"))
        assertTrue(
            store.recordAttempt(
                "me",
                "chats",
                SyncAttempts(failures = 2, nextAttemptAtMillis = 1_700_000_030_000L, lastAttemptAtMillis = 1_700_000_000_000L)
            )
        )
        val read = SyncStateStore(root(), seal).attemptsOf("me", "chats")
        assertEquals(2, read.failures)
        assertEquals(1_700_000_030_000L, read.nextAttemptAtMillis)
        assertTrue("another collection is untouched", store.attemptsOf("me", "groups").idle)
    }

    @Test
    fun theLadderAndItsRunCeilingSurviveARestart() {
        // Six failures on disk, then the process dies. The ladder has to come back — that is the
        // point of persisting it — while the per-run ceiling deliberately starts again at zero.
        val store = SyncStateStore(root(), seal)
        var attempts = SyncAttempts()
        repeat(SyncPolicy.MAX_PER_RUN) { attempts = SyncPolicy.afterFailure(attempts, t0) }
        assertTrue(store.recordAttempt("me", "chats", attempts))

        val afterRestart = SyncStateStore(root(), seal).attemptsOf("me", "chats")
        assertEquals(SyncPolicy.MAX_PER_RUN, afterRestart.failures)
        assertEquals(t0 + 900_000L, afterRestart.nextAttemptAtMillis)
        assertFalse(
            "the next run may not try before the ladder says so",
            SyncPolicy.shouldAttempt(afterRestart, t0 + 1_000L, online = true, attemptsThisRun = 0)
        )
        assertTrue(
            "but past the deadline it may",
            SyncPolicy.shouldAttempt(afterRestart, t0 + 900_000L, online = true, attemptsThisRun = 0)
        )
        assertFalse(
            "and the new run has its own ceiling",
            SyncPolicy.shouldAttempt(
                afterRestart, t0 + 900_000L, online = true, attemptsThisRun = SyncPolicy.MAX_PER_RUN
            )
        )
    }

    @Test
    fun successClearsTheLadderAndMovesTheCursor() {
        val store = SyncStateStore(root(), seal)
        store.save(SyncAccountState(ownerId = "me"))
        store.recordAttempt("me", "chats", SyncAttempts(failures = 3, nextAttemptAtMillis = 999L))
        assertTrue(
            store.recordSuccess(
                "me", "chats", "cursor-1", cursorAtMillis = 500L, nowMillis = 1_700_000_500_000L, dataWritten = true
            )
        )

        val reloaded = SyncStateStore(root(), seal)
        assertEquals("cursor-1", reloaded.cursorOf("me", "chats"))
        assertTrue("the ladder is back at the bottom", reloaded.attemptsOf("me", "chats").idle)
        assertEquals(1_700_000_500_000L, reloaded.load("me").lastSyncedAtMillis)
    }

    @Test
    fun recordingAnAttemptKeepsTheCursorInPlace() {
        // A failure must never move the cursor: moving it would skip everything between the old
        // and the new value exactly when the data did not arrive.
        val store = SyncStateStore(root(), seal)
        store.save(SyncAccountState(ownerId = "me", cursors = mapOf("chats" to SyncCursor("kept"))))
        store.recordAttempt("me", "chats", SyncAttempts(failures = 1, nextAttemptAtMillis = 5L))
        assertEquals("kept", store.cursorOf("me", "chats"))
    }

    // ------------------------------------------------------------------ concurrent writers

    @Test
    fun concurrentRecordsDoNotLoseEachOthersCollections() {
        // Every write here is a read-modify-write of one file. Two of them interleaved used to be
        // able to start from the same state, and the later save then dropped the earlier one.
        val store = SyncStateStore(root(), seal)
        store.save(SyncAccountState(ownerId = "me"))
        val threads = (0 until 8).map { index ->
            Thread {
                repeat(25) { round ->
                    store.recordAttempt(
                        "me",
                        "collection-$index",
                        SyncAttempts(
                            failures = round + 1,
                            nextAttemptAtMillis = 1_000L * (round + 1),
                            lastAttemptAtMillis = 500L
                        )
                    )
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join(30_000) }

        val settled = SyncStateStore(root(), seal).load("me")
        (0 until 8).forEach { index ->
            assertEquals("collection-$index", 25, settled.failures["collection-$index"])
        }
    }

    @Test
    fun aConcurrentFailureCannotEraseASuccess() {
        // The invariant that matters most: whatever a failing attempt is doing at the same time,
        // a cursor that a success has written stays written.
        val store = SyncStateStore(root(), seal)
        store.save(SyncAccountState(ownerId = "me"))
        val success = Thread {
            repeat(40) {
                store.recordSuccess("me", "chats", "c-1", cursorAtMillis = 1_000L, nowMillis = t0, dataWritten = true)
            }
        }
        val failure = Thread {
            repeat(40) { round ->
                store.recordAttempt("me", "chats", SyncAttempts(failures = round + 1, nextAttemptAtMillis = t0))
            }
        }
        success.start()
        failure.start()
        success.join(30_000)
        failure.join(30_000)

        assertEquals("the cursor a success wrote is still there", "c-1", store.cursorOf("me", "chats"))
    }
}
