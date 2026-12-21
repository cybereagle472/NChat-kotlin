package com.nchat.app.core.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

class StatusMediaSeedTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun writeSeedPublishesExactBytesAndCompletionMarkerWithoutTempLeftovers() {
        val dir = File(temp.root, "nested/status")
        val target = File(dir, "clip")
        val payload = ByteArray(2048) { (it * 31).toByte() }

        StatusMediaSeed.writeSeed(target, payload)

        assertArrayEquals(payload, target.readBytes())
        assertEquals("2048", File(target.path + StatusMediaSeed.META_SUFFIX).readText())
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun writeSeedStreamCopiesFullPayloadAndMatchesMarkerLength() {
        val dir = temp.newFolder("stream")
        val target = File(dir, "video")
        val payload = ByteArray(150_000) { (it and 0xFF).toByte() }

        StatusMediaSeed.writeSeedStream(target, ByteArrayInputStream(payload), payload.size.toLong())

        assertArrayEquals(payload, target.readBytes())
        assertEquals(payload.size.toString(), File(target.path + StatusMediaSeed.META_SUFFIX).readText())
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun staleMarkerIsRemovedBeforeMediaReplaceFailureSoOldLengthNeverPersists() {
        val dir = temp.newFolder("stale")
        val target = File(dir, "item")
        val marker = File(target.path + StatusMediaSeed.META_SUFFIX)
        target.writeBytes(byteArrayOf(1, 2, 3))
        marker.writeText("3")

        var failed = false
        try {
            StatusMediaSeed.writeSeed(target, byteArrayOf(10, 20, 30, 40, 50)) { _, to ->
                to != target
            }
        } catch (_: IOException) {
            failed = true
        }

        assertTrue("expected IOException on failed media publish", failed)
        assertFalse("stale .meta must be removed before attempting replacement", marker.exists())
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun failedMarkerPublishThrowsAndCleansTempFilesWithoutExposingStaleMarker() {
        val dir = temp.newFolder("marker-fail")
        val target = File(dir, "photo")
        val marker = File(target.path + StatusMediaSeed.META_SUFFIX)
        target.writeBytes(byteArrayOf(1, 2))
        marker.writeText("2")
        val replacement = byteArrayOf(9, 8, 7, 6, 5)

        var failed = false
        try {
            StatusMediaSeed.writeSeed(target, replacement) { from, to ->
                if (to == marker) false else StatusMediaSeed.defaultReplace(from, to)
            }
        } catch (_: IOException) {
            failed = true
        }

        assertTrue("expected IOException on failed marker publish", failed)
        assertArrayEquals(replacement, target.readBytes())
        assertFalse("marker must stay absent when marker publish fails", marker.exists())
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun emptyOrMismatchedStreamPropagatesIOExceptionWithoutPublishingTargetOrMarker() {
        val dir = temp.newFolder("bad")
        val target = File(dir, "broken")
        val marker = File(target.path + StatusMediaSeed.META_SUFFIX)

        var emptyRejected = false
        try {
            StatusMediaSeed.writeSeed(target, ByteArray(0))
        } catch (_: IOException) {
            emptyRejected = true
        }
        assertTrue(emptyRejected)

        var mismatchRejected = false
        try {
            StatusMediaSeed.writeSeedStream(target, ByteArrayInputStream(byteArrayOf(1, 2, 3)), 10L)
        } catch (_: IOException) {
            mismatchRejected = true
        }
        assertTrue(mismatchRejected)
        assertFalse(target.exists())
        assertFalse(marker.exists())
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun writeMarkerWritesExactAtomicLength() {
        val dir = temp.newFolder("marker")
        val target = File(dir, "file")
        target.writeBytes(byteArrayOf(1, 2, 3, 4))

        StatusMediaSeed.writeMarker(target, 4L)

        assertEquals("4", File(target.path + StatusMediaSeed.META_SUFFIX).readText())
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }
}
