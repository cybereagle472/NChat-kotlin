package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Contract: video 20s, voice 30s, layout max 4 — client + worker agree.
 * Master Spec §10-13 + clarifications 2026-12-07.
 */
class StatusDurationContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    @Test
    fun clientEnforces20sVideoAnd30sVoiceAndLayout4() {
        val screen = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        val shared = read("app/src/main/java/com/nchat/app/feature/status/StatusCompose.kt")
        val mediaScreen = read("app/src/main/java/com/nchat/app/feature/status/StatusMediaComposeScreen.kt")
        assertTrue("missing MAX_VIDEO_STATUS_MS 20000", shared.contains("MAX_VIDEO_STATUS_MS = 20_000"))
        assertTrue("video trim offer missing 20s", mediaScreen.contains("up to 20 seconds"))
        assertTrue("video prepare enforces the ceiling", shared.contains("duration > MAX_VIDEO_STATUS_MS"))
        // Voice/Layout removed — gallery multi 7 is the only multi
        assertFalse("MAX_VOICE_STATUS_MS must be gone", screen.contains("MAX_VOICE_STATUS_MS = 30_000")
            && shared.contains("MAX_VOICE_STATUS_MS = 30_000"))
        assertFalse("PickMultipleVisualMedia(4) collage must be gone", mediaScreen.contains("PickMultipleVisualMedia(4)"))
        assertTrue("gallery multi 7 must exist", mediaScreen.contains("PickMultipleVisualMedia(maxItems = 7)"))
    }

    @Test
    fun workerEnforcesDurationAsSourceOfTruth() {
        val worker = read("worker/src/routes/status.ts")
        assertTrue("worker missing durationNum finite check", worker.contains("durationNum") && worker.contains("Number.isFinite"))
        assertTrue("worker missing video 20s guard", worker.contains("Video status must be 20 seconds or less"))
        assertTrue("worker missing audio 30s guard", worker.contains("Voice status must be 30 seconds or less"))
        assertTrue("worker must still validate duration 0..180000", worker.contains("180_000") || worker.contains("180000"))
    }

    @Test
    fun noOld60sCopyRemains() {
        val screen = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertFalse("old 60s copy still present", screen.contains("Up to 60s"))
        assertFalse("Up to 30s must be gone with voice removal", screen.contains("Up to 30s"))
    }

    @Test
    fun phaseAAudienceMutedViewsAndAdaptiveAreContracted() {
        val worker = read("worker/src/routes/status.ts")
        val api = read("app/src/main/java/com/nchat/app/network/NChatApi.kt")
        val screen = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        val shared = read("app/src/main/java/com/nchat/app/feature/status/StatusCompose.kt")
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        val preparer = read("app/src/main/java/com/nchat/app/core/util/MediaPreparer.kt")
        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        // A3: the composer remembers the last audience it posted to.
        assertTrue("last-audience memory missing", shared.contains("status_last_audience"))
        // A4: muted authors' updates live in their own section behind their own route.
        assertTrue("muted-feed route missing", worker.contains("'/muted-feed'"))
        assertTrue("Muted updates section missing", screen.contains("\"Muted updates\""))
        assertTrue("client muted feed missing", api.contains("mutedStatusFeed") && repo.contains("mutedStatusFeed"))
        // A5: a view is recorded only when read receipts allow it — both ways.
        assertTrue("worker must consult read receipts on view", worker.contains("read_receipts FROM privacy_settings"))
        // A6: the adaptive profile is actually applied when preparing media.
        assertTrue("adaptiveProfile must be wired into prepare", preparer.contains("profileDimensions(adaptiveProfile("))
        // A7 → D: a sealed photo says the key is pending; a sealed clip plays
        // through the streaming source — no full download before play, no
        // ciphertext fallback.
        assertTrue("sealed photo key-pending state missing", viewer.contains("keyPending"))
        assertTrue("sealed video must stream through the sealed source",
            viewer.contains("sealedStreamingSource(context, countingClient(http, byteCounter), url, key)"))
        assertTrue("the viewer must no longer fully download a clip before playing",
            !viewer.contains("fileOrNull(context, url, statusId, ownerId)"))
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
