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
            viewer.contains("sealedStreamingSource(context, http, url, key)"))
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
    fun theServerServesByteRangesForProgressivePlayback() {
        val media = read("worker/src/routes/media.ts")
        assertTrue("the file route must answer ranges", media.contains("content-range"))
        assertTrue("partial answers are 206", media.contains("status = 206"))
        assertTrue("the route advertises range support", media.contains("accept-ranges', 'bytes'"))
    }
}
