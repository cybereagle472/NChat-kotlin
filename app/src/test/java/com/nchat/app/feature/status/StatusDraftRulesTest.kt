package com.nchat.app.feature.status

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure Status draft, trim, audience, refresh-reconciliation and filter rules (1.0.110). */
class StatusDraftRulesTest {

    @Test
    fun picksRejectRemoteUrlsDedupeAndCapAtSevenInOrder() {
        val raw = listOf(
            "https://nchat-friends.usa66486.workers.dev/media/file/u/old.jpg",
            "http://example.test/x.jpg",
            "",
            "content://media/picker/1",
            "content://media/picker/2",
            "content://media/picker/1",
            "content://media/picker/3",
            "content://media/picker/4",
            "content://media/picker/5",
            "content://media/picker/6",
            "content://media/picker/7",
            "content://media/picker/8",
        )
        val picks = sanitizeStatusPicks(raw, videoUris = setOf("content://media/picker/2"))
        assertEquals(7, picks.size)
        assertEquals("content://media/picker/1", picks.first().uri)
        assertFalse(picks.first().isVideo)
        assertTrue(picks[1].isVideo)
        assertEquals("content://media/picker/7", picks.last().uri)
        assertTrue(picks.none { it.uri.startsWith("http") })
    }

    @Test
    fun trimWindowNeverExceedsEighteenSecondsAndMarksExportWhenClippedOrMuted() {
        val short = StatusTrim.forDuration(9_500L)
        assertEquals(0L, short.startMs)
        assertEquals(9_500L, short.endMs)
        assertTrue(short.isValid)
        assertFalse(short.needsExport(9_500L))

        val long = StatusTrim.forDuration(45_000L)
        assertEquals(STATUS_VIDEO_MAX_MS, long.lengthMs)
        assertTrue(long.isValid)
        assertTrue(long.needsExport(45_000L))

        val moved = long.moveWindow(startMs = 20_000L, durationMs = 45_000L)
        assertEquals(20_000L, moved.startMs)
        assertEquals(38_000L, moved.endMs)
        assertTrue(moved.isValid)

        val nearEnd = long.moveWindow(startMs = 40_000L, durationMs = 45_000L)
        assertTrue(nearEnd.endMs <= 45_000L)
        assertTrue(nearEnd.isValid)

        val resizedTooWide = long.withStart(0L).withEnd(30_000L, 45_000L)
        assertTrue(resizedTooWide.lengthMs <= STATUS_VIDEO_MAX_MS)
        assertTrue(resizedTooWide.isValid)

        assertFalse(StatusTrim(5_000L, 5_000L).isValid)
        assertFalse(StatusTrim(-1L, 4_000L).isValid)
        assertFalse(StatusTrim(0L, 18_001L).isValid)
        assertTrue(short.copy(muted = true).needsExport(9_500L))
    }

    @Test
    fun audienceUsesOnlyContactModesAndRequiresNonEmptyCustomSelection() {
        val friends = setOf("f1", "f2", "f3")
        val all = StatusAudience(StatusAudienceKind.Contacts, listOf("f1")).normalized(friends)
        assertEquals("contacts", all.wirePrivacy)
        assertTrue(all.wireAudienceIds.isEmpty())
        assertTrue(all.isReady)

        val emptyCustom = StatusAudience(StatusAudienceKind.OnlyShareWith, emptyList()).normalized(friends)
        assertFalse(emptyCustom.isReady)

        val custom = StatusAudience(StatusAudienceKind.ContactsExcept, listOf("f2", "f2", "deleted-user"))
            .normalized(friends)
        assertEquals("contacts_except", custom.wirePrivacy)
        assertEquals(listOf("f2"), custom.wireAudienceIds)
        assertTrue(custom.isReady)
        assertTrue(custom.wirePrivacy != "everyone")

        val only = StatusAudience(StatusAudienceKind.OnlyShareWith, listOf("f3", "f1")).normalized(friends)
        assertEquals(listOf("f3", "f1"), only.wireAudienceIds)
        assertEquals(only, StatusAudience.fromWire(only.wirePrivacy, only.wireAudienceIds).normalized(friends))
    }

    private data class Row(val id: String, val mine: Boolean)

    @Test
    fun failedRefreshSlicesKeepLastGoodMineAndFeed() {
        val current = listOf(Row("mine-1", true), Row("feed-1", false))
        val mineFailed = reconcileStatusSlices(
            current = current,
            mine = null,
            feed = listOf(Row("feed-2", false)),
            isMine = { it.mine }
        )
        assertEquals(listOf("mine-1", "feed-2"), mineFailed.map { it.id })

        val feedFailed = reconcileStatusSlices(
            current = current,
            mine = listOf(Row("mine-2", true)),
            feed = null,
            isMine = { it.mine }
        )
        assertEquals(listOf("mine-2", "feed-1"), feedFailed.map { it.id })

        // An explicit empty success IS a real empty slice (e.g. after deleting your last update).
        val realEmptyMine = reconcileStatusSlices(current, emptyList(), null, isMine = { it.mine })
        assertEquals(listOf("feed-1"), realEmptyMine.map { it.id })

        assertEquals(listOf("feed-1"), removeStatusById(current, "mine-1") { it.id }.map { it.id })
        assertEquals(current, removeStatusById(current, "missing") { it.id })
    }

    private data class Run(val authorId: String, val hasUnseen: Boolean, val hasItems: Boolean = true)

    @Test
    fun filtersKeepMutedAuthorsReachableForUnmuteEvenWhenServerHidesTheirRows() {
        val runs = listOf(
            Run("unseen", hasUnseen = true),
            Run("seen", hasUnseen = false),
            Run("muted-hidden", hasUnseen = false, hasItems = false),
        )
        val muted = setOf("muted-hidden")
        assertEquals(listOf("unseen", "seen"), filterStatusRuns(runs, StatusFilter.All, muted, { it.authorId }, { it.hasUnseen }, { it.hasItems }).map { it.authorId })
        assertEquals(listOf("unseen"), filterStatusRuns(runs, StatusFilter.Unread, muted, { it.authorId }, { it.hasUnseen }, { it.hasItems }).map { it.authorId })
        assertEquals(listOf("seen"), filterStatusRuns(runs, StatusFilter.Viewed, muted, { it.authorId }, { it.hasUnseen }, { it.hasItems }).map { it.authorId })
        assertEquals(listOf("muted-hidden"), filterStatusRuns(runs, StatusFilter.Muted, muted, { it.authorId }, { it.hasUnseen }, { it.hasItems }).map { it.authorId })
    }
}
