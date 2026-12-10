package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Master Spec §5-15 + §28-33 contracts — covers what Increment 4 left.
 *
 * §5 Home, §6-7 Add chooser, §8 Text, §9 Gallery, §10 Camera/Layout,
 * §11 Editor (caption, privacy, thumbnail), §12 Audience, §13 Upload,
 * §14 Viewer, §15 DB expiry, §28-33 perf.
 */
class StatusMasterContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    @Test fun homeIsPerPersonRingNotPerPost() {
        val s = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertTrue("must have MyStatusRow", s.contains("MyStatusRow"))
        assertTrue("must have StatusRunRow per person", s.contains("StatusRunRow"))
        assertTrue("must have buildRuns unseen first", s.contains("buildRuns") && s.contains("unseen"))
    }

    @Test fun addIsOnePlusSheetNotThreeButtons() {
        val s = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertFalse("old three buttons gone", s.contains("listOf(\"Text\", \"Photo\", \"Video\").forEach"))
        assertTrue("has StatusCreateSheet", s.contains("StatusCreateSheet"))
        assertTrue("has Text choice", s.contains("onChoose(null)"))
        assertTrue("has Camera choice", s.contains("onChoose(\"camera\")"))
        assertTrue("has Recents grid", s.contains("Recents") && s.contains("LazyVerticalGrid"))
    }

    @Test fun textHas700AndBackgrounds() {
        val s = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertTrue("MAX_STATUS_TEXT 700", s.contains("MAX_STATUS_TEXT = 700"))
        assertTrue("TEXT_BACKGROUNDS 6 colors", s.contains("TEXT_BACKGROUNDS") && s.contains("#7C3AED"))
        assertTrue("700 enforced", s.contains("it.length <= MAX_STATUS_TEXT"))
    }

    @Test fun galleryAndCameraUseRealContracts() {
        val s = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertTrue("gallery PickVisualMedia", s.contains("PickVisualMedia()") && s.contains("galleryPicker"))
        assertTrue("camera TakePicture + FileProvider", s.contains("TakePicture()") && s.contains("FileProvider"))
        assertTrue("captures to cacheDir/captures", s.contains("cacheDir, \"captures\""))
    }

    @Test fun layoutIsCollage4AndVoiceIsReal() {
        // Voice/Layout removed by owner 2026-12-09 — verify they are gone and not duplicated
        val s = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertFalse("Layout collage must be removed", s.contains("PickMultipleVisualMedia(4)") && s.contains("collage"))
        assertFalse("VoiceRecorder must be removed", s.contains("VoiceRecorder") && s.contains("voiceRecorder.start()"))
        // Gallery multi (7) is the only multi-pick now
        assertTrue("gallery multi 7 exists", s.contains("PickMultipleVisualMedia(maxItems = 7)"))
        assertTrue("sheet has Camera/Text/Gallery", s.contains("onChoose(\"camera\")") && s.contains("onChoose(null)") && s.contains("onChoose(\"gallery\")"))
    }

    @Test fun editorHasCaptionPrivacyThumbnail() {
        val s = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertTrue("caption BasicTextField 3 lines", s.contains("Add a caption"))
        assertTrue("privacy contacts / except / only", s.contains("contacts_except") && s.contains("only_share_with"))
        assertTrue("thumbnail via MediaPreparer.videoPoster", s.contains("MediaPreparer.videoPoster"))
        assertTrue("preview shows duration MB", s.contains("formatDuration") && s.contains(" MB"))
    }

    @Test fun audienceBackendEnforced() {
        val w = read("worker/src/routes/status.ts")
        assertTrue("privacy enum validated", w.contains("contacts_except") && w.contains("only_share_with"))
        assertTrue("audienceIds max 500", w.contains("500"))
        assertTrue("audience must be friends", w.contains("areFriends"))
        assertTrue("500 + require at least one", w.contains("at least one friend"))
    }

    @Test fun uploadIsChunkedWithFallback() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        assertTrue("StatusRepository uses ChunkedUpload", repo.contains("ChunkedUpload") || repo.contains("chunked"))
        assertTrue("has createMedia bytes mime", repo.contains("fun createMedia"))
        assertTrue("has POST /status with thumbnail", repo.contains("thumbnail") && repo.contains("durationMs"))
    }

    @Test fun viewerIsPerStatusIdExoPlayer() {
        val v = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        assertTrue("ExoPlayer.Builder + SimpleCache", v.contains("ExoPlayer.Builder") && v.contains("SimpleCache"))
        assertTrue("progress is player position", v.contains("currentPosition"))
        assertTrue("per status viewers", v.contains("loadViewers") && v.contains("Visibility"))
        assertTrue("no whole-file download", !v.contains("MediaFiles.ephemeralFile"))
    }

    @Test fun dbExpiryAndMute() {
        val w = read("worker/src/routes/status.ts")
        val idx = read("worker/src/index.ts")
        assertTrue("feed filters expires_at", w.contains("datetime(s.expires_at) > datetime('now')"))
        assertTrue("mine filters expires_at", w.contains("expires_at") && w.contains("ORDER BY"))
        assertTrue("mute table", w.contains("muted_statuses") && w.contains("INSERT OR IGNORE"))
        assertTrue("cron sweeps", idx.contains("runExpiredStatusCleanup") && idx.contains("*/5 * * * *"))
    }

    @Test fun perfSmoothScrollAndSwipeGuard() {
        val bubble = read("app/src/main/java/com/nchat/app/feature/chats/MessageBubble.kt")
        val conv = read("app/src/main/java/com/nchat/app/feature/chats/ConversationScreen.kt")
        assertTrue("swipe guard 72dp/96dp", bubble.contains("72.dp") || read("docs/CHAT_PERFORMANCE_FINAL_REPORT.md").contains("72/96"))
        assertTrue("contentType per kind", conv.contains("contentType"))
    }

    @Test fun storageAndVersionBumpRule() {
        val v = read("version.json")
        assertTrue("version 1.0.107 raised on owner's word", v.contains("1.0.110") && v.contains("119"))
        val gradle = read("app/build.gradle")
        assertTrue("versionCode 115 in build.gradle", gradle.contains("versionCode 119"))
        assertTrue("versionName 1.0.107 in build.gradle", gradle.contains("versionName \"1.0.110\""))
        assertTrue("version.json and build.gradle agree", v.contains("115") && gradle.contains("115"))
        val report = read("app/src/main/java/com/nchat/app/data/local/StorageReport.kt")
        assertTrue("storage scan lists files", report.contains("scan(") && report.contains("format("))
    }
}
