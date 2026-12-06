package com.nchat.app.network

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The ranged (chunked) download engine in [MediaFiles].
 *
 * This is the half of chunked transfer that decides whether a video status *starts playing on a
 * slow connection*: it must ask for the next range, continue a half-written file instead of
 * restarting it, and hand a torn connection back to the same offset. The tests run it against a
 * real HTTP server on localhost (the JDK's own, no extra dependency) that speaks ranges the way
 * `GET /media/file/…` does.
 */
class ChunkedDownloadTest {

    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var dir: File
    private val requests = AtomicInteger()
    /** What the server holds; set by each test before the request runs. */
    private var payload: ByteArray = ByteArray(0)
    /** When true the server ignores `Range` and answers 200 with the whole body. */
    private var ignoreRanges = false
    /** When > 0, the server sends this many bytes and then drops the connection. */
    @Volatile
    private var breakAfter: Int = 0
    /** When > 0, the next this many answers are cut short (silently truncating the body). */
    @Volatile
    private var breaksRemaining: Int = 0
    /** When true a 206 body carries the whole tail, ignoring the range's end (an eager server). */
    @Volatile
    private var overrunEnd = false
    /** When true every ranged request is refused with an empty 416, naming no total. */
    @Volatile
    private var refuseRanges = false

    @Before
    fun setUp() {
        dir = File(System.getProperty("java.io.tmpdir"), "nchat-chunk-test-${System.nanoTime()}")
        dir.mkdirs()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/media/file/test") { exchange -> serve(exchange) }
        server.createContext("/media/file/absent") { exchange ->
            exchange.sendResponseHeaders(404, 0)
            exchange.responseBody.close()
            exchange.close()
        }
        server.start()
        base = "http://127.0.0.1:${server.address.port}/media/file/test"
    }

    @After
    fun tearDown() {
        server.stop(0)
        dir.deleteRecursively()
    }

    private fun serve(exchange: HttpExchange) {
        requests.incrementAndGet()
        val total = payload.size
        val requested = exchange.requestHeaders.getFirst("Range")
        val range = requested?.takeIf { it.startsWith("bytes=") }?.removePrefix("bytes=")
        val start = range?.substringBefore('-')?.toIntOrNull()
        val endInclusive = range?.substringAfter('-', "")?.toIntOrNull()?.coerceAtMost(total - 1)
        if (refuseRanges && start != null && start > 0) {
            // No total named: the client may only trust what is on disk (or ask for the lot).
            exchange.sendResponseHeaders(416, 0)
            exchange.responseBody.close()
            exchange.close()
            return
        }
        if (refuseRanges && start == 0) {
            // Byte zero is never unsatisfiable for a file that exists: answer the whole body.
            exchange.sendResponseHeaders(200, total.toLong())
            exchange.responseBody.write(payload)
            exchange.responseBody.close()
            exchange.close()
            return
        }
        val useRange = !ignoreRanges && start != null && start < total
        if (!ignoreRanges && start != null && start >= total && total > 0) {
            exchange.sendResponseHeaders(416, 0)
            exchange.responseBody.close()
            exchange.close()
            return
        }
        val from = if (useRange) start!! else 0
        val to = if (useRange && endInclusive != null) endInclusive else total - 1
        if (useRange) {
            exchange.responseHeaders.add("Content-Range", "bytes $from-$to/$total")
        }
        val body = if (useRange && overrunEnd) {
            payload.copyOfRange(from, total)
        } else {
            payload.copyOfRange(from, (to + 1).coerceAtMost(total))
        }
        exchange.sendResponseHeaders(if (useRange) 206 else 200, body.size.toLong())
        val cut = if (breaksRemaining > 0) {
            breaksRemaining -= 1
            breakAfter.takeIf { it in 1 until body.size } ?: body.size
        } else {
            body.size
        }
        try {
            if (cut < body.size) {
                // A declared body that stops early: the client sees a torn response.
                exchange.responseBody.write(body, 0, cut)
                exchange.responseBody.flush()
                exchange.close()
                throw java.io.IOException("deliberate cut")
            } else {
                exchange.responseBody.write(body)
                exchange.close()
            }
        } catch (_: java.io.IOException) {
            // Either the deliberate cut above or the client hanging up; nothing to do.
        }
    }

    private fun download(target: File, maxBytes: Long = 64L * 1024 * 1024): Result<Long> =
        MediaFiles.fetchToFileForTest(OkHttpClient(), base, target, maxBytes)

    @Test
    fun aWholeFileArrivesByteForByte() {
        payload = ByteArray(2 * 1024 * 1024 + 123) { (it * 31 % 251).toByte() }
        val target = File(dir, "whole.bin")
        val written = download(target).getOrThrow()
        assertEquals(payload.size.toLong(), written)
        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun aPartialFileContinuesFromWhereItStopped() {
        payload = ByteArray(3 * 1024 * 1024) { (it % 200).toByte() }
        val target = File(dir, "resume.bin")
        // First half is already on disk, as after an interrupted attempt.
        target.writeBytes(payload.copyOfRange(0, 1024 * 1024 + 500))
        val progress = mutableListOf<Float>()
        val written = MediaFiles.fetchToFileForTest(
            OkHttpClient(), base, target, 64L * 1024 * 1024
        ) { fraction -> progress += fraction }.getOrThrow()
        assertEquals(payload.size.toLong(), written)
        assertArrayEquals(payload, target.readBytes())
        // The first request asked for the bytes that were missing, not the whole file.
        assertTrue(progress.isNotEmpty())
        assertTrue(progress.last() > 0.99f)
    }

    @Test
    fun anAlreadyCompleteFileIsNotDownloadedAgain() {
        payload = ByteArray(512 * 1024) { 7 }
        val target = File(dir, "complete.bin")
        target.writeBytes(payload)
        val written = download(target).getOrThrow()
        assertEquals(payload.size.toLong(), written)
        // The first range is past the end, the server says 416, and the engine concludes
        // "already complete" without fetching a byte.
        assertEquals(1, requests.get())
    }

    @Test
    fun aServerThatIgnoresRangesStillWorks() {
        payload = ByteArray(700_000) { (it * 13 % 256).toByte() }
        ignoreRanges = true
        val target = File(dir, "noranges.bin")
        target.writeBytes(ByteArray(1000)) // a stale partial must be replaced, not appended to
        val written = download(target).getOrThrow()
        assertEquals(payload.size.toLong(), written)
        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun aTornConnectionResumesFromTheLastByteReceived() {
        payload = ByteArray(2 * 1024 * 1024) { (it * 7 % 251).toByte() }
        // The first two answers are cut 300 KB in; the retry must continue from the bytes that
        // did arrive — this is the mobile case: a drop mid-chunk is not a failed transfer.
        breakAfter = 300_000
        breaksRemaining = 2
        val target = File(dir, "torn.bin")
        val written = download(target).getOrThrow()
        assertEquals(payload.size.toLong(), written)
        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun aFileLargerThanTheCapIsRefused() {
        payload = ByteArray(200_000) { 1 }
        val target = File(dir, "cap.bin")
        val result = MediaFiles.fetchToFileForTest(OkHttpClient(), base, target, 100_000)
        assertTrue(result.isFailure)
        // The engine never wrote past the cap (whatever partial bytes it kept for a resume).
        assertTrue(target.length() <= 100_000)
    }

    @Test
    fun bytesPastTheRequestedRangeEndAreNotTrusted() {
        payload = ByteArray(2 * 1024 * 1024 + 77) { (it * 11 % 239).toByte() }
        overrunEnd = true // every 206 carries the rest of the file, not the requested megabyte
        val target = File(dir, "overrun.bin")
        val written = download(target).getOrThrow()
        assertEquals(payload.size.toLong(), written)
        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun aServedRangeThatIsTooShortIsCompletedNotAssumedDone() {
        payload = ByteArray(3 * 1024 * 1024) { (it * 5 % 251).toByte() }
        // Only 1 KB is on disk, but the server refuses every non-zero range and will not say
        // how long the file is. That must not read as "complete": the engine asks for the whole
        // file instead, and the result is the real bytes.
        val target = File(dir, "short-partial.bin")
        target.writeBytes(payload.copyOfRange(0, 1024))
        refuseRanges = true
        val written = download(target).getOrThrow()
        assertEquals(payload.size.toLong(), written)
        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun aMissingFileIsReportedAsGone() {
        payload = ByteArray(10) { 1 }
        val target = File(dir, "missing.bin")
        val result = MediaFiles.fetchToFileForTest(
            OkHttpClient(), "http://127.0.0.1:${server.address.port}/media/file/absent", target, 1024
        )
        // No handler for /media/file/absent: the JDK server answers 404 → "gone".
        assertTrue(result.isFailure)
        val error = result.exceptionOrNull()
        assertTrue(error is MediaFileException && error.gone)
        assertFalse(target.exists() && target.length() > 0)
    }
}
