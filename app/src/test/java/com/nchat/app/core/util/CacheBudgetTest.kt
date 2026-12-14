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

    @Test fun authorSeedPublishesExactBytesAndCompletionBeforeReturning() {
        val file = File(folder.root, "own-video")
        val bytes = ByteArray(4096) { (it % 251).toByte() }
        CompleteMediaSeed.write(file, bytes)
        assertTrue(bytes.contentEquals(file.readBytes()))
        assertEquals("4096", File(file.path + ".meta").readText())
        assertTrue(folder.root.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test fun failedSeedReplacementKeepsPreviousBytesAndCleansTemporaryFiles() {
        val file = File(folder.root, "own-photo").apply { writeText("old") }
        var failed = false
        try { CompleteMediaSeed.write(file, byteArrayOf(1, 2, 3, 4)) { _, _ -> false } }
        catch (expected: java.io.IOException) { failed = true }
        assertTrue(failed)
        assertEquals("old", file.readText())
        assertTrue(!File(file.path + ".meta").exists())
        assertTrue(folder.root.listFiles()!!.none { it.name.endsWith(".tmp") })
    }
}
