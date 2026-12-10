package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Keeps the 1.0.109 Status screens wired to real capture, real device picks, real audience,
 * real trim/mute, safe refresh and per-update viewers — never back to demo placeholders.
 */
class StatusWiringContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String) = File(root, path).readText()

    private fun code(text: String): String = text
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("//[^\\n]*"), "")

    @Test
    fun noDemoCameraMockPreviewOrFakeEveryoneToggleRemains() {
        val camera = code(read("app/src/main/java/com/nchat/app/feature/status/CameraCaptureScreen.kt"))
        assertFalse("no stock mountain viewfinder", camera.contains("images.unsplash.com"))

        val preview = code(read("app/src/main/java/com/nchat/app/feature/status/MediaPreviewScreens.kt"))
        assertFalse("no fake Crop/Text/Draw/Sticker rail", preview.contains("\"Crop\", \"Text\", \"Draw\", \"Sticker\""))
        assertFalse("no static 0:24 duration", preview.contains("\"0:24\""))
        assertFalse("no stale 30s cap copy", preview.contains("Max 30 seconds"))
        assertFalse("no empty click handlers", preview.contains(".clickable {}"))
        assertTrue("real editable caption", preview.contains("BasicTextField"))
        assertTrue("18s cap wired", preview.contains("STATUS_VIDEO_MAX_MS"))

        val textEditor = code(read("app/src/main/java/com/nchat/app/feature/status/TextStatusEditor.kt"))
        assertFalse("text privacy pill must never toggle everyone", textEditor.contains("\"everyone\""))
        assertTrue("text editor uses shared friend audience dialog", textEditor.contains("StatusAudienceDialog"))
    }

    @Test
    fun screenWiresRealPicksSingleChooserFiltersViewersAndMyDelete() {
        val screen = code(read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt"))
        assertTrue("multi-pick up to 7", screen.contains("STATUS_MAX_PICKS"))
        assertTrue("real device picks sanitized", screen.contains("sanitizeStatusPicks"))
        assertFalse("never builds gallery picks from posted http statuses",
            screen.contains("statuses.filter { !it.contentUrl.isNullOrBlank() }.take(24)"))
        assertTrue("filter chips actually filter", screen.contains("filterStatusRuns"))
        assertTrue("per-update viewers reachable", screen.contains("viewersFor ="))
        assertTrue("My status delete confirmation actually shown", screen.contains("if (showMyDeleteConfirm)"))
        assertTrue("single Camera | Text | Gallery chooser", screen.contains("showAddChooser"))
    }

    @Test
    fun repositoryPreservesLastGoodSlicesMergesOwnPostsInstantlyAndHandlesLiveDelete() {
        val repo = code(read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt"))
        assertTrue("slice-safe refresh", repo.contains("reconcileStatusSlices"))
        assertTrue("live delete handled", repo.contains("\"status:deleted\""))
        assertTrue("own post merged from 201 without waiting for refresh", repo.contains("mergeOwnPosted"))
        assertTrue("multi-item queue supported", repo.contains("enqueueMedia"))
    }
}
