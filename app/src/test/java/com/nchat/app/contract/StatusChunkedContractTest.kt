package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Contract checks for the status redesign and chunked media transfer.
 *
 * These read the source of both sides and assert that the two halves still agree: a status
 * thumbnail is sent on the same field the worker stores, the chunked upload endpoints the app
 * calls are the ones the worker serves, and the redesign really did remove the three flat
 * create buttons and use one “+” instead. They are cheap and they fail on the one kind of
 * mistake a UI test never catches — the client and the server drifting apart.
 */
class StatusChunkedContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    @Test
    fun statusThumbnailsUseTheFieldTheWorkerStores() {
        val api = read("app/src/main/java/com/nchat/app/network/NChatApi.kt")
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        val worker = read("worker/src/routes/status.ts")

        assertTrue("client never sends thumbnail_url", api.contains("put(\"thumbnail_url\", thumbnailUrl)"))
        assertTrue("repository never uploads a thumbnail", repo.contains("status-thumb.jpg"))
        assertTrue("repository never passes the thumbnail to POST /status", repo.contains("thumbnailUrl = thumbnailUrl"))
        assertTrue("worker no longer stores thumbnail_url", worker.contains("thumbnail_url") && worker.contains("body.thumbnail_url"))
    }

    @Test
    fun perStatusViewersAreFetchedPerStatusId() {
        val api = read("app/src/main/java/com/nchat/app/network/NChatApi.kt")
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        val worker = read("worker/src/routes/status.ts")

        // One endpoint, keyed by one status id, on both sides.
        assertTrue("worker missing GET /:id/views", worker.contains("status.get('/:id/views'"))
        assertTrue("api missing statusViews", api.contains("fun statusViews(id: String)"))
        assertTrue("repository missing viewers(statusId)", repo.contains("override suspend fun viewers(statusId: String)"))
        // The viewer itself must be able to show who saw the update that is on screen.
        assertTrue("viewer has no viewers entry", viewer.contains("loadViewers"))
        assertTrue("viewer does not use the eye entry", viewer.contains("Icons.Rounded.Visibility"))
    }

    @Test
    fun theStatusTabHasOnePlusEntryInsteadOfThreeButtons() {
        val screen = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertFalse(
            "the old Text/Photo/Video button row is back",
            screen.contains("listOf(\"Text\", \"Photo\", \"Video\").forEach")
        )
        // The mixed composer and its dead sheet strings are gone; the list opens
        // the separate editor screens instead.
        assertFalse("create sheet must be gone", screen.contains("private fun StatusCreateSheet"))
        assertFalse("onChoose strings must be gone", screen.contains("onChoose(\"camera\")"))
        assertFalse("camera entry hack must be gone", screen.contains("initialMediaKind"))
        assertFalse("the mixed composer must be gone", screen.contains("private fun StatusComposer("))
        assertTrue("text quick action", screen.contains("openTextComposer()"))
        assertTrue("photo quick action opens the camera entry", screen.contains("openMediaComposer(\"camera\")"))
        assertTrue("video quick action opens the gallery entry", screen.contains("openMediaComposer(\"gallery\")"))
    }

    @Test
    fun statusVideoStreamsInsteadOfDownloadingFirst() {
        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        val gradle = read("app/build.gradle")

        // ExoPlayer, streamed over the authenticated client, with a cache in front.
        assertTrue("media3-exoplayer missing", gradle.contains("androidx.media3:media3-exoplayer:1.3.1"))
        assertTrue("okhttp data source missing", gradle.contains("androidx.media3:media3-datasource-okhttp:1.3.1"))
        assertTrue("viewer does not use ExoPlayer", viewer.contains("ExoPlayer.Builder"))
        assertTrue("viewer does not use the authenticated client", viewer.contains("MediaFiles.httpClient()"))
        assertTrue("viewer does not cache playback", viewer.contains("SimpleCache("))
        // A photo must not wait for a whole-file download any more. (A sealed status is
        // the exception by design: its bytes are ciphertext, so they are fetched whole,
        // opened with the key and drawn from memory — never streamed to the screen.)
        assertFalse(
            "photo still goes through the whole-file download",
            viewer.contains("MediaFiles.ephemeralFile")
        )
        assertTrue("viewer does not open sealed media", viewer.contains("StatusMediaStore"))
        // The bar follows the player, not the wall clock — and only while it is playing.
        assertTrue("video progress is not player-position based",
            viewer.contains("statusProgressFraction(view.currentPosition, duration)"))
        assertTrue("video progress must follow actual playback, not a timer",
            viewer.contains("videoAdvancesProgress(phaseNow, playingNow && view.isPlaying)"))
    }

    @Test
    fun chunkedUploadEndpointsMatchBetweenClientAndWorker() {
        val worker = read("worker/src/routes/media.ts")
        val upload = read("app/src/main/java/com/nchat/app/network/ChunkedUpload.kt")
        val apiClient = read("app/src/main/java/com/nchat/app/network/ApiClient.kt")
        val chunked = read("worker/src/lib/chunked-media.ts")

        assertTrue("worker missing init", worker.contains("media.post('/chunked/init'"))
        assertTrue("worker missing part PUT", worker.contains("media.put('/chunked/:id/part/:n'"))
        assertTrue("worker missing status GET", worker.contains("media.get('/chunked/:id'"))
        assertTrue("worker missing complete", worker.contains("media.post('/chunked/:id/complete'"))
        assertTrue("worker missing abort", worker.contains("media.delete('/chunked/:id'"))

        assertTrue("client missing init", upload.contains("\"/media/chunked/init\""))
        assertTrue("client missing part path", upload.contains("/media/chunked/\$sessionId/part/\$part"))
        assertTrue("client missing resume GET", upload.contains("client.get(\"/media/chunked/\$sessionId\")"))
        assertTrue("client missing complete", upload.contains("client.post(\"/media/chunked/\$session/complete\""))

        // The raw part PUT and the server's own part size must agree with the server constant.
        assertTrue("ApiClient has no raw PUT", apiClient.contains("suspend fun putBytes(path: String, bytes: ByteArray)"))
        assertTrue("chunk size constant missing", chunked.contains("CHUNK_SIZE_BYTES = 1024 * 1024"))
        assertTrue("client threshold disagrees", upload.contains("CHUNKED_UPLOAD_THRESHOLD_BYTES = 1024 * 1024"))
    }

    @Test
    fun chunkedUploadFallsBackToTheSingleShotPath() {
        val api = read("app/src/main/java/com/nchat/app/network/NChatApi.kt")
        val upload = read("app/src/main/java/com/nchat/app/network/ChunkedUpload.kt")
        // Null means "single-shot": the caller must still have the old path after it.
        assertTrue("uploader no longer signals fallback with null", upload.contains("): String? = try {"))
        assertTrue(
            "uploadMedia lost its single-shot fallback",
            api.contains("return decode(client.upload(\"/media/upload\", fileName, mimeType, bytes, onProgress, fields))")
        )
        assertTrue(
            "uploadSealed lost its single-shot fallback",
            api.contains("return decode(client.upload(\"/media/upload\", \"sealed\", \"application/octet-stream\", bytes, onProgress, audience))")
        )
    }

    @Test
    fun mediaDownloadsAreRangedAndResumable() {
        val files = read("app/src/main/java/com/nchat/app/network/MediaFiles.kt")
        // The download half: a Range header, 206 handling, resume from the file's length.
        assertTrue("no Range header", files.contains("\"Range\""))
        assertTrue("no 206 branch", files.contains("206 -> {"))
        assertTrue("no resume offset", files.contains("var offset = if (target.isFile) target.length() else 0L"))
        assertTrue("no Content-Range parsing", files.contains("parseContentRangeTotal"))
        assertTrue("no chunked-upload session memory", files.contains("fun rememberChunkedSession"))
    }
}
