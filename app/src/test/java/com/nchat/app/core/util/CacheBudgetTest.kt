package com.nchat.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Phase B of the WhatsApp-parity work: the opened-status cache carries a
 * 200 MB ceiling and the least-recently-used files are the ones that go —
 * the pictures still being looked at stay, a long viewing streak on a small
 * phone can no longer grow the folder without bound.
 */
class CacheBudgetTest {
    @get:Rule val folder = TemporaryFolder()

    private fun file(name: String, length: Long, lastModified: Long): File =
        folder.newFile(name).apply {
            writeBytes(ByteArray(length.toInt()))
            setLastModified(lastModified)
        }

    @Test
    fun aFolderInsideTheBudgetLosesNothing() {
        val files = listOf(file("a", 40, 1_000), file("b", 40, 2_000))
        assertEquals(0, CacheBudget.trim(files, 100))
        assertTrue(files.all { it.exists() })
    }

    @Test
    fun theOldestFileGoesFirstWhenTheBudgetIsCrossed() {
        val oldest = file("old", 60, 1_000)
        val newer = file("new", 60, 2_000)
        val kept = file("kept", 10, 3_000)

        // 130 bytes against a 100-byte budget: the oldest 60 must go.
        assertEquals(1, CacheBudget.trim(listOf(oldest, newer, kept), 100))
        assertTrue(!oldest.exists())
        assertTrue(newer.exists())
        assertTrue(kept.exists())
    }

    @Test
    fun evictionWalksBackwardsInTimeUntilTheFolderFits() {
        val a = file("a", 60, 1_000)
        val b = file("b", 60, 2_000)
        val c = file("c", 60, 3_000)

        // 180 against 100: two of the three must go, newest last.
        assertEquals(2, CacheBudget.trim(listOf(a, b, c), 100))
        assertTrue(!a.exists())
        assertTrue(!b.exists())
        assertTrue(c.exists())
    }

    @Test
    fun sidecarMetaIsNeverEvictedWithoutItsLiveDataFile() {
        val oldData = file("old", 60, 1_000)
        val oldMeta = file("old.meta", 4, 1_000)
        val activeData = file("active", 60, 5_000)
        // Simulate an older .meta timestamp on a live video that was recently read.
        val activeMeta = file("active.meta", 4, 500)
        val orphanMeta = file("orphan.meta", 4, 9_000)

        val deleted = CacheBudget.trim(
            listOf(oldData, oldMeta, activeData, activeMeta, orphanMeta),
            limitBytes = 80,
            sidecarSuffix = ".meta"
        )
        // orphan.meta + old.meta + old evicted; active + active.meta stay together.
        assertEquals(3, deleted)
        assertTrue(!orphanMeta.exists())
        assertTrue(!oldData.exists())
        assertTrue(!oldMeta.exists())
        assertTrue(activeData.exists())
        assertTrue(activeMeta.exists())
    }
}
