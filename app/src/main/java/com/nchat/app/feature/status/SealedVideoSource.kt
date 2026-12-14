package com.nchat.app.feature.status

import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.nchat.app.network.E2eeStatus
import com.nchat.app.network.StatusRangeResponse
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import android.net.Uri

/**
 * Plays a sealed status video **while it downloads** (Phase D — no video
 * status ever fully downloads before it plays).
 *
 * Reads grow a contiguous local plaintext prefix by one Range fetch at a
 * time — format v2 record by record (every record carries its own GCM tag),
 * format v1 in aligned runs (the file's tag is checked the moment the
 * prefix runs to the end). A read that lands *past* the prefix — an mp4
 * with its index at the end, a scrub far ahead — is fetched, opened and
 * served straight from memory without dragging the gap in between, so a
 * seek never turns into a full download either. A completed local copy
 * (seeded by the author, or finished by an earlier view) answers without
 * touching the network at all.
 *
 * The wire format is detected from the file's first bytes: v2 starts with
 * the "NCS2" header; v1 — every status sealed before Phase D — is a bare
 * nonce + record and stays readable forever.
 */
class SealedVideoSource(
    private val http: OkHttpClient,
    private val url: String,
    private val key: ByteArray,
    private val cacheFile: File,
) : DataSource {

    private val listeners = mutableListOf<TransferListener>()
    private var file: RandomAccessFile? = null

    /** Total plaintext length once known; -1 while unknown. */
    private var totalPlain = -1L
    private var totalFile = -1L
    private var readPos = 0L
    private var fileLen = 0L

    private var header: E2eeStatus.ChunkedHeader? = null
    private var v1Nonce: ByteArray? = null
    private var verifier: E2eeStatus.MediaTagVerifier? = null
    private var tagChecked = false
    private var opened = false

    /** The transfer listeners are told about — media3's four-event shape. */
    private var transferSpec: DataSpec? = null
    private var transferIsNetwork = true

    /** Offline with a whole local copy from an older build: play it, but never
     *  mistake a truncated file for a completed one (no metadata is written). */
    private var assumedComplete = false

    override fun open(dataSpec: DataSpec): Long {
        // A fresh open starts from clean state (media3 may reuse the instance
        // after a release/prepare cycle).
        totalPlain = -1L
        totalFile = -1L
        header = null
        v1Nonce = null
        verifier = null
        tagChecked = false
        assumedComplete = false
        transferSpec = dataSpec
        transferIsNetwork = true

        readPos = dataSpec.position
        val raf = RandomAccessFile(cacheFile, "rw")
        file = raf
        fileLen = raf.length()

        // A completed local copy answers without the network — the author's
        // own seeded file, or a clip an earlier view finished.
        val completed = StatusMediaStore.completedBytes(cacheFile)
        if (completed != null && fileLen >= completed) {
            totalPlain = completed
            opened = true
            transferIsNetwork = false
            listeners.forEach { it.onTransferInitializing(this, dataSpec, false) }
            listeners.forEach { it.onTransferStart(this, dataSpec, false) }
            return totalPlain
        }

        listeners.forEach { it.onTransferInitializing(this, dataSpec, true) }
        try {
            sniff()
        } catch (e: IOException) {
            // Offline with a local copy from an older build (written whole,
            // no metadata): it is the plaintext file itself — play it as far
            // as it goes instead of failing on a network that is not there.
            if (fileLen > 0) {
                totalPlain = fileLen
                assumedComplete = true
                opened = true
                transferIsNetwork = false
                listeners.forEach { it.onTransferStart(this, dataSpec, false) }
                return totalPlain
            }
            throw e
        }

        // Heal a torn append (a write interrupted mid-record): partial files
        // only ever come from this source, so the boundaries are exact.
        if (fileLen in 1 until totalFile) {
            val healed = if (header != null) {
                if (fileLen < E2eeStatus.CHUNKED_HEADER_BYTES) 0L
                else {
                    val cs = header!!.chunkBytes.toLong()
                    val index = (fileLen - E2eeStatus.CHUNKED_HEADER_BYTES) / (cs + 16)
                    E2eeStatus.CHUNKED_HEADER_BYTES + index * (cs + 16)
                }
            } else {
                fileLen - (fileLen % 16)
            }
            if (healed != fileLen) {
                raf.setLength(healed)
                fileLen = healed
            }
        }

        opened = true
        listeners.forEach { it.onTransferStart(this, dataSpec, true) }
        return totalPlain
    }


    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (!opened || totalPlain < 0 || readPos >= totalPlain) return C.RESULT_END_OF_INPUT
        val raf = file ?: throw IOException("source not open")
        val wanted = minOf(readPos + length, totalPlain)
        return when {
            // Inside what is already on disk: serve it.
            readPos < fileLen -> serveFrom(raf, buffer, offset, minOf(wanted, fileLen) - readPos)
            // The next byte in line: grow the prefix by one range fetch.
            readPos == fileLen -> {
                while (fileLen < wanted && fileLen < totalPlain) pullOneUnit()
                serveFrom(raf, buffer, offset, minOf(wanted, fileLen) - readPos)
            }
            // Past the prefix — a seek (an index at the file's end, a scrub
            // far ahead): fetch just this window, open it, serve it from
            // memory. The gap is never dragged in; the prefix stays honest.
            else -> serveRandom(buffer, offset, wanted - readPos)
        }
    }

    override fun getUri(): Uri? = Uri.parse(url)

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
    }

    override fun close() {
        if (!opened) return
        opened = false
        try {
            // A v1 prefix that ran to the end gets its tag checked now: a
            // damaged file never stays in the cache. The bytes already
            // played crossed the session's TLS; this decides only whether
            // the local copy may be reused.
            if (!assumedComplete && !tagChecked && header == null &&
                totalPlain > 0 && fileLen >= totalPlain && v1Nonce != null
            ) {
                checkV1Tag()
            }
            if (!assumedComplete && totalPlain > 0 && fileLen >= totalPlain) {
                StatusMediaStore.markComplete(cacheFile, totalPlain)
            }
        } catch (_: Exception) {
        } finally {
            transferSpec?.let { spec -> listeners.forEach { it.onTransferEnd(this, spec, transferIsNetwork) } }
            runCatching { file?.close() }
            file = null
        }
    }

    // ------------------------------------------------------------ plumbing

    /** Range-GETs the file's first bytes and learns format + total length. */
    private fun sniff() {
        val (bytes, total) = rangeGet(0L, 63L) ?: throw IOException("cannot read the video's header")
        totalFile = total
        if (E2eeStatus.isChunked(bytes)) {
            val parsed = E2eeStatus.parseChunkedHeader(bytes) ?: throw IOException("bad chunked header")
            header = parsed
            totalPlain = E2eeStatus.chunkedPlainTextBytes(totalFile, parsed.chunkBytes)
        } else {
            v1Nonce = E2eeStatus.v1Nonce(bytes) ?: throw IOException("bad sealed header")
            verifier = E2eeStatus.MediaTagVerifier(key, v1Nonce!!)
            // nonce(12) + record + tag(16): the record is the file minus both.
            totalPlain = totalFile - 28
        }
        if (totalPlain <= 0) throw IOException("empty video")
    }

    /** Fetches and appends the next record (v2) or run of blocks (v1). */
    private fun pullOneUnit() {
        val raf = file ?: throw IOException("source not open")
        val plain = fileLen
        if (header != null) {
            val cs = header!!.chunkBytes.toLong()
            val recordStart = E2eeStatus.CHUNKED_HEADER_BYTES + (plain / cs) * (cs + 16)
            val recordEnd = minOf(recordStart + cs + 16 - 1, totalFile - 1)
            val (record, _) = rangeGet(recordStart, recordEnd) ?: throw IOException("chunk fetch failed")
            val openedRecord = E2eeStatus.openChunked(key, header!!, (plain / cs).toInt(), record)
                ?: throw IOException("damaged video chunk")
            append(raf, openedRecord)
        } else {
            val ctStart = 12 + plain
            val ctEnd = minOf(ctStart + PULL_BYTES, 12 + totalPlain) - 1
            val (ct, _) = rangeGet(ctStart, ctEnd) ?: throw IOException("video range fetch failed")
            verifier?.update(ct)
            val openedBlock = E2eeStatus.decryptMediaRange(key, v1Nonce!!, plain, ct)
                ?: throw IOException("cannot open video bytes")
            append(raf, openedBlock)
            if (fileLen >= totalPlain && !tagChecked) checkV1Tag()
        }
        if (fileLen >= totalPlain) {
            StatusMediaStore.markComplete(cacheFile, totalPlain)
        }
    }

    /**
     * Serves a window that starts past the prefix: fetch, open, hand over —
     * without writing a hole into the local file. Never fed to the v1 tag
     * verifier (it only accepts the record in order); the prefix simply stays
     * where it is and catches up on the next sequential read.
     */
    private fun serveRandom(buffer: ByteArray, offset: Int, length: Long): Int {
        var served = 0
        var position = readPos
        val end = position + length
        while (position < end) {
            if (header != null) {
                val cs = header!!.chunkBytes.toLong()
                val index = (position / cs).toInt()
                val within = position - index * cs
                val recordStart = E2eeStatus.CHUNKED_HEADER_BYTES + index.toLong() * (cs + 16)
                val recordEnd = minOf(recordStart + cs + 16 - 1, totalFile - 1)
                val (record, _) = rangeGet(recordStart, recordEnd) ?: throw IOException("chunk fetch failed")
                val plainRecord = E2eeStatus.openChunked(key, header!!, index, record)
                    ?: throw IOException("damaged video chunk")
                val take = minOf(end - position, plainRecord.size - within).toInt()
                System.arraycopy(plainRecord, within.toInt(), buffer, offset + served, take)
                served += take
                position += take
            } else {
                val blockStart = position - (position % 16)
                val ctStart = 12 + blockStart
                val need = end - position + (position - blockStart)
                val ctEnd = minOf(ctStart + roundUp(need), 12 + totalPlain) - 1
                val (ct, _) = rangeGet(ctStart, ctEnd) ?: throw IOException("video range fetch failed")
                val plainBlock = E2eeStatus.decryptMediaRange(key, v1Nonce!!, blockStart, ct)
                    ?: throw IOException("cannot open video bytes")
                val within = (position - blockStart).toInt()
                val take = minOf(end - position, (plainBlock.size - within).toLong()).toInt()
                System.arraycopy(plainBlock, within, buffer, offset + served, take)
                served += take
                position += take
            }
        }
        readPos = position
        transferSpec?.let { spec -> listeners.forEach { it.onBytesTransferred(this, spec, transferIsNetwork, served) } }
        return served
    }

    private fun serveFrom(raf: RandomAccessFile, buffer: ByteArray, offset: Int, length: Long): Int {
        if (length <= 0) return C.RESULT_END_OF_INPUT
        raf.seek(readPos)
        val n = raf.read(buffer, offset, length.toInt())
        if (n <= 0) return C.RESULT_END_OF_INPUT
        readPos += n
        transferSpec?.let { spec -> listeners.forEach { it.onBytesTransferred(this, spec, transferIsNetwork, n) } }
        return n
    }

    private fun roundUp(value: Long): Long = ((value + 15) / 16) * 16

    /** Checks a finished v1 prefix against its GCM tag; damage drops the cache. */
    private fun checkV1Tag() {
        tagChecked = true
        val v = verifier ?: return
        val (tag, _) = rangeGet(12 + totalPlain, 12 + totalPlain + 15) ?: return
        if (tag.size != 16 || !v.finish(tag)) {
            runCatching { cacheFile.delete() }
            runCatching { File(cacheFile.path + ".meta").delete() }
        }
    }

    private fun append(raf: RandomAccessFile, plaintext: ByteArray) {
        raf.seek(fileLen)
        raf.write(plaintext)
        fileLen += plaintext.size
    }

    /** One Range GET: only the requested bytes plus the file's total length. */
    private fun rangeGet(start: Long, end: Long): Pair<ByteArray, Long>? {
        if (start < 0 || end < start) throw IOException("invalid video byte range")
        val request = Request.Builder().url(url).header("Range", "bytes=$start-$end").build()
        val response = try { http.newCall(request).execute() } catch (_: Exception) { return null }
        try {
            val body = response.body
            return StatusRangeResponse.read(
                statusCode = response.code,
                contentRange = response.header("Content-Range"),
                requestedStart = start,
                requestedEnd = end,
                contentLength = body?.contentLength() ?: -1L
            ) { expectedBytes ->
                val input = body?.byteStream() ?: return@read null
                if (expectedBytes > Int.MAX_VALUE) throw IOException("video range is too large")
                val bytes = ByteArray(expectedBytes.toInt())
                var offset = 0
                while (offset < bytes.size) {
                    val count = input.read(bytes, offset, bytes.size - offset)
                    if (count < 0) throw IOException("truncated range response body")
                    if (count > 0) offset += count
                }
                // A malformed 206 must not make us buffer an unbounded body either.
                if (input.read() != -1) throw IOException("range response body exceeds Content-Range")
                bytes
            }
        } finally {
            response.close()
        }
    }

    private companion object {
        /** One pull is 256 KiB of ciphertext — a fraction of a second of video. */
        const val PULL_BYTES = 256 * 1024
    }
}
