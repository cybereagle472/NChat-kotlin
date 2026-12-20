package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Regression guards for the four verified NChat Status & exit-diagnostics fixes:
 * 1. E2EE text status key distribution, retrieval, decryption, and viewer gating.
 * 2. Photo/video status thumbnail generation, retry/logging, and encrypted fallback safety.
 * 3. Slow-network sealed video playback retries, coalesced v2 pulls, and low-RAM caps.
 * 4. Android 16 SIGKILL diagnostic enrichment without altering CallService behavior.
 */
class StatusFixesContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    @Test
    fun textStatusKeyPipelineHandlesRotationBatchingWakeupAndViewerGating() {
        val worker = read("worker/src/routes/e2ee-extended.ts")
        assertTrue("worker returns identity_changed for visible stale peers",
            worker.contains("identity_changed: identityChanged"))
        assertTrue("worker wakes eligible recipients after storing envelopes",
            worker.contains("type: 'status:keys-ready', status_id: statusId"))

        val api = read("app/src/main/java/com/nchat/app/network/NChatApi.kt")
        assertTrue("distributeStatusKeys decodes StatusKeyDistributeResponse",
            api.contains("StatusKeyDistributeResponse"))

        val keys = read("app/src/main/java/com/nchat/app/network/E2eeResourceKeys.kt")
        assertTrue("fetchStatusKeysBatch chunks requests to worker limit",
            keys.contains("fun statusKeyFetchBatches") && keys.contains("statusKeyFetchBatches(items)"))
        assertTrue("revealEnvelope matches exact prefix without cross-prefix poisoning",
            keys.contains("expectedPrefix: String") && !keys.contains("listOf(\"status\", \"poll\", \"profile\", \"sframe\")"))
        assertTrue("revealEnvelope validates expected payload type and length",
            keys.contains("fun validateResourceKey") && keys.contains("payload.type != expectedType"))
        assertTrue("putStatus rejects invalid key lengths and returns Boolean",
            keys.contains("fun putStatus(statusId: String, key: ByteArray): Boolean") &&
                keys.contains("key.size != E2eeStatus.KEY_BYTES"))
        assertTrue("distributeStatusKey refreshes stale sessions without bypassing trust holds",
            keys.contains("client.security(peerId)?.held != true") && keys.contains("client.retireSessions(peerId)"))

        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        assertTrue("status:keys-ready triggers immediate refresh", repo.contains("\"status:keys-ready\" ->"))
        assertTrue("distribution prefers fresh server friend list before local cache",
            repo.contains("api.friends().friends"))
        assertTrue("recipient retry backoff covers sender retry window",
            repo.contains("KEY_RETRY_BACKOFF_MS = longArrayOf(2_000L, 4_000L, 8_000L, 15_000L, 30_000L, 30_000L)"))
        assertTrue("decryptedModel skips duplicate per-row GET after batch fetch",
            repo.contains("allowNetworkKeyFetch = false"))
        assertTrue("keyMissing propagates to StatusUpdate", repo.contains("keyMissing = keyMissing"))

        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        assertTrue("viewer gates onViewed on decrypted text readiness",
            viewer.contains("val isPendingE2eeText = !isVideo && !isPhoto && current.keyMissing") &&
                viewer.contains("if (!isVideo && !isPhoto && !isPendingE2eeText) onViewed(current.id)"))
        assertTrue("viewer pauses timer and polls while waiting for key",
            viewer.contains("|| isPendingE2eeText) return@LaunchedEffect") &&
                viewer.contains("refreshCallback.value.invoke()"))
    }

    @Test
    fun thumbnailsGenerateForSmallPhotosRetryUploadsAndNeverFeedCiphertextToCoil() {
        val preparer = read("app/src/main/java/com/nchat/app/core/util/MediaPreparer.kt")
        assertTrue("MediaPreparer provides thumbnailFromBytes", preparer.contains("fun thumbnailFromBytes(bytes: ByteArray): ByteArray?"))

        val compose = read("app/src/main/java/com/nchat/app/feature/status/StatusCompose.kt")
        assertTrue("small photos use thumbnailFromBytes instead of videoPoster",
            compose.contains("thumbnailBytes = thumb ?: MediaPreparer.thumbnailFromBytes(b)"))

        val mediaCompose = read("app/src/main/java/com/nchat/app/feature/status/StatusMediaComposeScreen.kt")
        assertTrue("edited photo fallback generates a real thumbnail",
            mediaCompose.contains("thumbnailBytes = thumb?.thumbnail ?: MediaPreparer.thumbnailFromBytes(bytes)"))

        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        assertTrue("thumbnail uploads retry and log failures",
            repo.contains("private suspend fun uploadStatusThumbnail(") &&
                repo.contains("status thumbnail upload failed"))
        assertTrue("thumbnail seeding checks non-blank thumbnailUrl",
            repo.contains("thumbnailUrl?.takeIf { it.isNotBlank() }?.let { thumbUrl ->"))

        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        assertFalse("raw Coil fallback never runs when expectKey is true",
            viewer.contains("if (!thumbnailUrl.isNullOrBlank()) {"))
        assertTrue("photo and video Coil fallbacks guard on !expectKey",
            viewer.contains("if (!expectKey && !thumbnailUrl.isNullOrBlank())") &&
                viewer.contains("!hasKey && !expectKey && !thumbnailUrl.isNullOrBlank()"))
    }

    @Test
    fun slowNetworkVideoUsesRetriesCoalescingAndLowRamBuffers() {
        val source = read("app/src/main/java/com/nchat/app/feature/status/SealedVideoSource.kt")
        assertTrue("rangeGet retries transient 429/5xx statuses with backoff",
            source.contains("MAX_RANGE_ATTEMPTS = 4") &&
                source.contains("fun shouldRetryRangeStatus(statusCode: Int)") &&
                source.contains("statusCode == 429 || statusCode in 500..599"))
        assertTrue("v2 pulls coalesce contiguous records with low-RAM budget cap",
            source.contains("fun pullRecordCount(") && source.contains("lowRam -> 256 * 1024"))
        assertTrue("closing source cancels in-flight HTTP call",
            source.contains("activeCall?.cancel()"))

        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        assertTrue("ExoPlayer uses bounded statusLoadControl",
            viewer.contains("setLoadControl(statusLoadControl(lowRam))") &&
                viewer.contains("setTargetBufferBytes(if (lowRam) 2 * 1024 * 1024 else 4 * 1024 * 1024)"))
        assertTrue("SealedVideoSource receives lowRamDevice flag",
            viewer.contains("SealedVideoSource(http, resolved, key, cacheFile, lowRamDevice = lowRam)"))
    }

    @Test
    fun exitDiagnosticsEnrichSigkillWithoutLabelingItAsCrash() {
        val exit = read("app/src/main/java/com/nchat/app/core/diagnostics/ExitReasons.kt")
        assertTrue("SIGKILL is not labeled as a proven app crash",
            exit.contains("not proven to be an app crash"))
        assertTrue("exit report includes pid, importance, pss/rss, and call gap",
            exit.contains("latest.pid") && exit.contains("latest.importance") &&
                exit.contains("latest.pss") && exit.contains("latest.rss") &&
                exit.contains("last_ended="))

        val trace = read("app/src/main/java/com/nchat/app/core/diagnostics/CallTrace.kt")
        assertTrue("CallTrace records ended timestamp for diagnostics",
            trace.contains("KEY_ENDED_AT") && trace.contains("fun lastCallEndedAt()"))
    }
}
