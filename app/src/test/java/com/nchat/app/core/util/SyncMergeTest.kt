package com.nchat.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Folding a server answer into what the phone holds.
 *
 * The merge is the only place in Phase 5 that can destroy a row, so every rule it claims is a test
 * here: upsert not append, the server's clock not the phone's, absence is not deletion, a page's
 * tombstones are refused, local-only fields survive, and applying the same payload twice changes
 * nothing.
 */
class SyncMergeTest {

    /** A stand-in for a chat-like row, carrying one server field and one local-only one. */
    private data class Row(
        override val id: String,
        override val serverUpdatedAtMillis: Long?,
        val serverName: String = "",
        val localDraft: String = ""
    ) : SyncRecord

    @Test
    fun newRowsAreAddedAndNothingOldIsLost() {
        val local = listOf(Row("a", 10, "A"), Row("b", 10, "B"))
        val incoming = SyncAnswer.Page(listOf(Row("c", 20, "C")))
        val out = SyncMerge.apply(local, incoming)
        assertEquals(3, out.rows.size)
        assertEquals(1, out.added)
        assertEquals(0, out.updated)
        assertEquals(0, out.removed)
        assertEquals(listOf("a", "b", "c"), out.rows.map { it.id })
    }

    @Test
    fun theSamePayloadTwiceChangesNothingTheSecondTime() {
        val local = listOf(Row("a", 10, "A"))
        val incoming = SyncAnswer.Page(listOf(Row("a", 30, "A2"), Row("b", 30, "B")))
        val once = SyncMerge.apply(local, incoming)
        val twice = SyncMerge.apply(once.rows, incoming)
        assertTrue("second apply is a no-op", twice.noChange)
        assertEquals(once.rows, twice.rows)
    }

    @Test
    fun aNewerServerRowWins() {
        val out = SyncMerge.apply(
            listOf(Row("a", 10, "old")),
            SyncAnswer.Page(listOf(Row("a", 20, "new")))
        )
        assertEquals("new", out.rows.single().serverName)
        assertEquals(1, out.updated)
    }

    @Test
    fun anOlderServerRowIsRefused() {
        val out = SyncMerge.apply(
            listOf(Row("a", 50, "local-newer")),
            SyncAnswer.Page(listOf(Row("a", 20, "stale")))
        )
        assertEquals("local-newer", out.rows.single().serverName)
        assertEquals(1, out.keptNewer)
        assertEquals(0, out.updated)
    }

    @Test
    fun anEqualTimestampIsNotAChangeWhenTheContentIsIdentical() {
        val out = SyncMerge.apply(
            listOf(Row("a", 20, "same")),
            SyncAnswer.Page(listOf(Row("a", 20, "same")))
        )
        assertTrue(out.noChange)
    }

    @Test
    fun absenceNeverDeletes() {
        // A delta page mentions only what changed. Interpreting silence as deletion would wipe
        // every chat not in the page — the single most destructive mistake available here.
        val local = listOf(Row("a", 10), Row("b", 10), Row("c", 10))
        val out = SyncMerge.apply(local, SyncAnswer.Page(listOf(Row("b", 20))))
        assertEquals(3, out.rows.size)
        assertEquals(0, out.removed)
        assertEquals(setOf("a", "b", "c"), out.rows.map { it.id }.toSet())
    }

    @Test
    fun aPageCannotTombstoneAnything() {
        val local = listOf(Row("a", 10), Row("b", 10))
        val out = SyncMerge.apply(
            local,
            SyncAnswer.Page(emptyList(), deletedIds = setOf("a"))
        )
        assertEquals("still there", 2, out.rows.size)
        assertEquals(0, out.removed)
        assertEquals(1, out.deletedIgnored)
    }

    @Test
    fun aCompleteAnswerRemovesWhatTheServerBuried() {
        val local = listOf(Row("a", 10), Row("b", 10))
        val out = SyncMerge.apply(local, SyncAnswer.Whole(emptyList(), deletedIds = setOf("a")))
        assertEquals(listOf("b"), out.rows.map { it.id })
        assertEquals(1, out.removed)
        assertEquals(0, out.deletedIgnored)
    }

    @Test
    fun aWholeAnswerAppliesItsRowsAndItsTombstonesInOneCall() {
        // The mixed case: one row arrives newer, one id is buried, in the same answer. Both halves
        // have to happen — and the deletion has to happen after the rows, so a row that arrives
        // and is buried at once ends up gone rather than resurrected.
        val local = listOf(Row("a", 10, "old"), Row("b", 10, "B"))
        val out = SyncMerge.apply(
            local,
            SyncAnswer.Whole(listOf(Row("a", 20, "new")), deletedIds = setOf("b"))
        )
        assertEquals(listOf("a"), out.rows.map { it.id })
        assertEquals("new", out.rows.single().serverName)
        assertEquals(1, out.updated)
        assertEquals(1, out.removed)
        assertEquals(0, out.deletedIgnored)
    }

    @Test
    fun aPageAppliesItsRowsAndRefusesItsTombstonesInOneCall() {
        val local = listOf(Row("a", 10, "old"), Row("b", 10, "B"))
        val out = SyncMerge.apply(
            local,
            SyncAnswer.Page(listOf(Row("a", 20, "new")), deletedIds = setOf("b"))
        )
        assertEquals(listOf("a", "b"), out.rows.map { it.id })
        assertEquals("new", out.rows.first().serverName)
        assertEquals(1, out.updated)
        assertEquals(0, out.removed)
        assertEquals("counted, not obeyed", 1, out.deletedIgnored)
    }

    @Test
    fun removingTheSameIdTwiceIsHarmless() {
        val local = listOf(Row("a", 10))
        val once = SyncMerge.apply(local, SyncAnswer.Whole(emptyList(), deletedIds = setOf("a")))
        val twice = SyncMerge.apply(once.rows, SyncAnswer.Whole(emptyList(), deletedIds = setOf("a")))
        assertEquals(0, once.rows.size)
        assertEquals(0, twice.removed)
        assertTrue(twice.rows.isEmpty())
    }

    @Test
    fun localOnlyFieldsSurviveARefresh() {
        // The design's table: a draft typed here may not be overwritten by anything the server
        // sends, while the server still owns the name.
        val local = listOf(Row("a", 10, serverName = "old", localDraft = "half a sentence"))
        val incoming = SyncAnswer.Page(listOf(Row("a", 30, serverName = "new", localDraft = "")))
        val out = SyncMerge.apply(local, incoming) { existing, fromServer ->
            fromServer.copy(localDraft = existing.localDraft)
        }
        val row = out.rows.single()
        assertEquals("new", row.serverName)
        assertEquals("half a sentence", row.localDraft)
    }

    @Test
    fun aLocalOnlyChangeAloneCountsAsUnchangedWhenTheServerSaysNothing() {
        // The server's row is older, so it is refused wholesale: neither field is touched.
        val local = listOf(Row("a", 40, serverName = "kept", localDraft = "draft"))
        val out = SyncMerge.apply(
            local,
            SyncAnswer.Page(listOf(Row("a", 30, serverName = "older")))
        ) { existing, fromServer ->
            fromServer.copy(localDraft = existing.localDraft)
        }
        assertTrue(out.noChange)
        assertEquals("kept", out.rows.single().serverName)
        assertEquals("draft", out.rows.single().localDraft)
    }

    @Test
    fun aRowTheServerHasNeverAcknowledgedIsNotComparedByThisPhonesClock() {
        // A row this phone made, stamped with its own clock (here: far in the "future" of the
        // server's row). Comparing the two numbers would keep the phone's guess forever; the
        // server's content is taken instead, and the draft survives through the caller's merger.
        val local = listOf(Row("a", null, serverName = "made here", localDraft = "half a sentence"))
        val incoming = SyncAnswer.Page(listOf(Row("a", 20, serverName = "the server's")))
        val out = SyncMerge.apply(local, incoming) { existing, fromServer ->
            fromServer.copy(localDraft = existing.localDraft)
        }

        val row = out.rows.single()
        assertEquals("the server's", row.serverName)
        assertEquals("half a sentence", row.localDraft)
        assertEquals(0, out.keptNewer)
        assertEquals(1, out.updated)
    }

    @Test
    fun aServerRowWithNoInstantIsNotBelievedToBeNewer() {
        // The other direction: the server's copy arrives without an instant, so it cannot be shown
        // to be newer than what this phone holds from an earlier, properly stamped answer.
        val local = listOf(Row("a", 50, serverName = "kept"))
        val out = SyncMerge.apply(local, SyncAnswer.Page(listOf(Row("a", null, serverName = "no stamp"))))
        assertEquals("kept", out.rows.single().serverName)
        assertEquals("counted, not silently taken", 1, out.keptLocal)
        assertEquals(0, out.keptNewer)
        assertTrue(out.noChange)
    }

    @Test
    fun blankIdsAreIgnoredRatherThanCrashingOrMerging() {
        val out = SyncMerge.apply(
            listOf(Row("a", 10)),
            SyncAnswer.Page(
                listOf(Row("", 99, "nonsense"), Row("b", 5, "B")),
                deletedIds = setOf("")
            )
        )
        assertEquals(listOf("a", "b"), out.rows.map { it.id })
        assertEquals(1, out.added)
    }

    @Test
    fun aBlankIdLocalRowIsKeptRatherThanDropped() {
        // It cannot be matched against anything, and dropping it here would be this code losing a
        // row it was never asked about. It is carried through untouched.
        val orphan = Row("", 10, serverName = "orphan")
        val local = listOf(orphan, Row("a", 10, "A"))
        val out = SyncMerge.apply(local, SyncAnswer.Page(listOf(Row("b", 20, "B"))))

        assertEquals(listOf("", "a", "b"), out.rows.map { it.id })
        assertTrue("the same row, not a copy", orphan === out.rows.first())
        assertEquals(0, out.removed)
    }

    @Test
    fun theResultIsStableAcrossRepeatedApplies() {
        val incoming = SyncAnswer.Page(listOf(Row("b", 20), Row("a", 30), Row("c", 10)))
        var rows = listOf(Row("a", 10), Row("b", 10))
        repeat(5) { rows = SyncMerge.apply(rows, incoming).rows }
        assertEquals(listOf("a", "b", "c"), rows.map { it.id })
    }

    @Test
    fun anEmptyAnswerLeavesEverythingAlone() {
        val local = listOf(Row("a", 10), Row("b", 10))
        val out = SyncMerge.apply(local, SyncAnswer.Page(emptyList()))
        assertTrue(out.noChange)
        assertEquals(local, out.rows)
        assertEquals(0, out.deletedIgnored)
    }

    @Test
    fun anAnswerIsEitherAPageOrTheWholeTruth() {
        // The type, not a flag, decides whether a deletion may happen: there is no boolean a
        // caller can pass the wrong way round at the one moment it would be unrecoverable.
        val local = listOf(Row("b", 10))
        assertEquals(0, SyncMerge.apply(local, SyncAnswer.Page<Row>(emptyList(), setOf("b"))).removed)
        assertEquals(1, SyncMerge.apply(local, SyncAnswer.Whole<Row>(emptyList(), setOf("b"))).removed)
    }
}
