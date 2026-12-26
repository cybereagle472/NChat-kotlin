package com.nchat.app.contract

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Contract: every video status plays while it downloads (Phase D — the
 * owner's rule: no video fully downloads before it plays, short clips and
 * long ones alike, WhatsApp-style). Chunked seal on the way out, range
 * playback on the way in, old formats readable forever.
 */
class StatusStreamContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    @Test
    fun videosAreSealedAsChunkedRecordsOnUpload() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        val crypto = read("app/src/main/java/com/nchat/app/network/E2eeStatus.kt")
        assertTrue("video uploads must use the chunked seal",
            repo.contains("if (item.contentType == \"video\")") && repo.contains("E2eeStatus.sealChunked"))
        assertTrue("media encryption failure must stop the post rather than upload original bytes",
            repo.contains("?: error(\"Could not encrypt status video\")") &&
                repo.contains("?: error(\"Could not encrypt status media\")"))
        assertTrue("128 KiB records", crypto.contains("CHUNKED_CHUNK_BYTES = 128 * 1024"))
        assertTrue("v2 magic must be detectable", crypto.contains("0x4E, 0x43, 0x53, 0x32"))
        assertTrue("whole-open helper for non-streaming callers", crypto.contains("fun openChunkedWhole"))
        assertTrue("v1 records must stay decryptable from any aligned offset",
            crypto.contains("fun decryptMediaRange"))
        assertTrue("v1's tag must be checkable while streaming",
            crypto.contains("class MediaTagVerifier"))
    }

    @Test
    fun thePlayerStreamsRangesAndNeverWaitsForTheWholeFile() {
        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        val source = read("app/src/main/java/com/nchat/app/feature/status/SealedVideoSource.kt")
        val store = read("app/src/main/java/com/nchat/app/feature/status/StatusMediaStore.kt")
        assertTrue("the player must build the streaming source",
            viewer.contains("sealedStreamingSource(context, countingClient(http, byteCounter), url, key)"))
        assertTrue("resolution must not pre-download the clip",
            !viewer.contains("fileOrNull(context, url, statusId, ownerId)"))
        assertTrue("the source grows the local prefix range by range",
            source.contains("while (fileLen < wanted && fileLen < totalPlain) pullOneUnit()"))
        assertTrue("a seek past the prefix must not drag the gap in",
            source.contains("else -> serveRandom(buffer, offset, wanted - readPos)"))
        assertTrue("completed local copies skip the network",
            source.contains("StatusMediaStore.completedBytes(cacheFile)"))
        assertTrue("a torn append heals to the record boundary", source.contains("raf.setLength(healed)"))
        assertTrue("the cache folder must know when a copy is whole",
            store.contains("fun markComplete") && store.contains("fun completedBytes"))
    }

    @Test
    fun thePlayerPreparesItsSourceBeforePlaybackAndPosterLoadingCannotBlockIt() {
        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        val setupStart = viewer.indexOf("val exo = ExoPlayer.Builder(context.applicationContext)")
        assertTrue("the status player setup exists", setupStart >= 0)
        val setupEnd = viewer.indexOf("if (local == null && MediaFiles.httpClient() == null)", setupStart)
        assertTrue("the setup has a bounded end", setupEnd > setupStart)
        val setup = viewer.substring(setupStart, setupEnd)
        val sourcePosition = setup.indexOf("created.setMediaSource")
        val preparePosition = setup.indexOf("created.prepare()")
        val playPosition = setup.indexOf("created.playWhenReady = !paused")
        assertTrue("the player uses bounded LoadControl", setup.contains("setLoadControl(statusLoadControl("))
        assertTrue("the player installs its source", sourcePosition >= 0)
        assertTrue("the source is prepared before play", sourcePosition < preparePosition && preparePosition < playPosition)

        val resolution = viewer.substringAfter("LaunchedEffect(statusId, ownerId, url) {")
            .substringBefore("// The poster is fetched independently")
        assertTrue("the player resolves as soon as key lookup finishes", resolution.contains("resolved = true"))
        assertTrue("thumbnail download cannot block source setup", !resolution.contains("StatusMediaStore.bytesOrNull"))
    }

    @Test
    fun sealedRangeReadsUseTheStrictResponseValidator() {
        val source = read("app/src/main/java/com/nchat/app/feature/status/SealedVideoSource.kt")
        val validator = read("app/src/main/java/com/nchat/app/network/StatusRangeResponse.kt")
        assertTrue("the streaming source validates range headers before reading", source.contains("StatusRangeResponse.read("))
        assertTrue("a full 200 response is refused", validator.contains("if (statusCode == 200)"))
        assertTrue("only 206 responses supply video bytes", validator.contains("if (statusCode != 206) return null"))
        assertTrue("the source reads a bounded body instead of buffering the whole response",
            source.contains("ByteArray(expectedBytes.toInt())") && source.contains("input.read() != -1"))
    }

    @Test
    fun theServerServesByteRangesForProgressivePlayback() {
        val media = read("worker/src/routes/media.ts")
        assertTrue("the file route must answer ranges", media.contains("content-range"))
        assertTrue("partial answers are 206", media.contains("status = 206"))
        assertTrue("the route advertises range support", media.contains("accept-ranges', 'bytes'"))
    }
}
