package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Contract: video 18s, voice 30s, layout max 4 — client + worker agree.
 * Master Spec §10-13 + clarifications 2026-12-07.
 */
class StatusDurationContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    @Test
    fun clientEnforces18sVideoAnd30sVoiceAndLayout4() {
        val screen = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertTrue("missing MAX_VIDEO_STATUS_MS 18000", screen.contains("MAX_VIDEO_STATUS_MS = 18_000"))
        assertTrue("missing MAX_VOICE_STATUS_MS 30000", screen.contains("MAX_VOICE_STATUS_MS = 30_000"))
        assertTrue("video toast missing 18s", screen.contains("18 seconds or less"))
        assertTrue("layout picker must be PickMultipleVisualMedia(4)", screen.contains("PickMultipleVisualMedia(4)"))
        assertTrue("layout caption must say /4", screen.contains("/4 photos"))
        // voice auto-stop at 30s
        assertTrue("voice LaunchedEffect must check MAX_VOICE_STATUS_MS", screen.contains("voiceMs >= MAX_VOICE_STATUS_MS"))
        assertTrue("voice UI must say Up to 30s", screen.contains("Up to 30s"))
    }

    @Test
    fun workerEnforcesDurationAsSourceOfTruth() {
        val worker = read("worker/src/routes/status.ts")
        assertTrue("worker missing durationNum finite check", worker.contains("durationNum") && worker.contains("Number.isFinite"))
        assertTrue("worker missing video 18s guard", worker.contains("Video status must be 18 seconds or less"))
        assertTrue("worker missing audio 30s guard", worker.contains("Voice status must be 30 seconds or less"))
        assertTrue("worker must still validate duration 0..180000", worker.contains("180_000") || worker.contains("180000"))
    }

    @Test
    fun noOld60sCopyRemains() {
        val screen = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        // The old Up to 60s copy must be gone — only 30s remains for voice status
        assertFalse("old 60s copy still present", screen.contains("Up to 60s"))
    }

    @Test
    fun mediaCacheKeysDocumentCategories() {
        val keys = read("app/src/main/java/com/nchat/app/network/MediaCacheKeys.kt")
        assertTrue("MediaCacheKeys KDoc must document §16-24", keys.contains("§16-24"))
        assertTrue("must mention L1-L4 layers", keys.contains("L1"))
        assertTrue("must mention categories A-G", keys.contains("A-G") || keys.contains("Categories A"))
        assertTrue("must mention LRU", keys.contains("LRU"))
    }
}
