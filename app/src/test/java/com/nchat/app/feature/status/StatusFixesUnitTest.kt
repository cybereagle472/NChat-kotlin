package com.nchat.app.feature.status

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import com.nchat.app.core.diagnostics.ExitReasons
import com.nchat.app.network.E2eePayload
import com.nchat.app.network.E2eeResourceKeys
import com.nchat.app.network.E2eeStatus
import com.nchat.app.network.encodeBase64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Executable unit tests for pure logic added in the status & diagnostics fixes
 * (runs under Gradle `:app:testDebugUnitTest` against the full module classpath).
 */
class StatusFixesUnitTest {

    @Test
    fun statusKeyFetchBatchesDeduplicateAndCapAtWorkerLimit() {
        val items = (1..250).map { "s-$it" to "owner-$it" } + ("s-1" to "owner-dup")
        val batches = E2eeResourceKeys.statusKeyFetchBatches(items)
        assertEquals(3, batches.size)
        assertEquals(100, batches[0].size)
        assertEquals(100, batches[1].size)
        assertEquals(50, batches[2].size)
        assertEquals("owner-1", batches[0].first().second)
    }

    @Test
    fun validateResourceKeyChecksTypeAndExactLength() {
        val goodKey = ByteArray(E2eeStatus.KEY_BYTES) { (it + 1).toByte() }
        val encodedGood = encodeBase64(goodKey)
        assertArrayEquals(
            goodKey,
            E2eeResourceKeys.validateResourceKey(
                E2eePayload(E2eePayload.STATUS_KEY, encodedGood),
                E2eePayload.STATUS_KEY,
                E2eeStatus.KEY_BYTES
            )
        )
        // Wrong payload type must be rejected.
        assertNull(
            E2eeResourceKeys.validateResourceKey(
                E2eePayload(E2eePayload.POLL_KEY, encodedGood),
                E2eePayload.STATUS_KEY,
                E2eeStatus.KEY_BYTES
            )
        )
        // Short key must be rejected.
        assertNull(
            E2eeResourceKeys.validateResourceKey(
                E2eePayload(E2eePayload.STATUS_KEY, encodeBase64(ByteArray(16))),
                E2eePayload.STATUS_KEY,
                E2eeStatus.KEY_BYTES
            )
        )
        // Blank payload body must be rejected.
        assertNull(
            E2eeResourceKeys.validateResourceKey(
                E2eePayload(E2eePayload.STATUS_KEY, ""),
                E2eePayload.STATUS_KEY,
                E2eeStatus.KEY_BYTES
            )
        )
    }

    @Test
    fun sealedVideoRetriesOnlyTransientErrorsAndCapsLowRamPulls() {
        assertTrue(SealedVideoSource.shouldRetryRangeStatus(429))
        assertTrue(SealedVideoSource.shouldRetryRangeStatus(500))
        assertTrue(SealedVideoSource.shouldRetryRangeStatus(503))
        assertFalse(SealedVideoSource.shouldRetryRangeStatus(200))
        assertFalse(SealedVideoSource.shouldRetryRangeStatus(401))
        assertFalse(SealedVideoSource.shouldRetryRangeStatus(403))
        assertFalse(SealedVideoSource.shouldRetryRangeStatus(404))
        assertFalse(SealedVideoSource.shouldRetryRangeStatus(416))

        val chunk = E2eeStatus.CHUNKED_CHUNK_BYTES // 128 KiB
        assertEquals(2, SealedVideoSource.pullRecordCount(isFirstPull = true, lowRam = false, chunkBytes = chunk))
        assertEquals(6, SealedVideoSource.pullRecordCount(isFirstPull = false, lowRam = false, chunkBytes = chunk))
        assertEquals(2, SealedVideoSource.pullRecordCount(isFirstPull = false, lowRam = true, chunkBytes = chunk))
        assertEquals(1, SealedVideoSource.pullRecordCount(isFirstPull = false, lowRam = false, chunkBytes = 0))
    }

    @Test
    fun exitReasonsDescribeSigkillAsOsKillNotProvenCrash() {
        val sigkill = ExitReasons.formatExitReason(ApplicationExitInfo.REASON_SIGNALED, 9)
        assertTrue(sigkill.contains("SIGKILL"))
        assertTrue(sigkill.contains("signal 9"))
        assertFalse(sigkill.contains("crash in app code"))

        val otherSig = ExitReasons.formatExitReason(ApplicationExitInfo.REASON_SIGNALED, 15)
        assertEquals("killed by signal 15", otherSig)

        assertEquals(
            "foreground_service",
            ExitReasons.importanceName(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE)
        )
        assertEquals(
            "cached",
            ExitReasons.importanceName(ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED)
        )
    }
}
