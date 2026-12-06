package com.nchat.app.network

import java.io.File
import java.net.ServerSocket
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
 * real HTTP server on localhost that speaks ranges the way `GET /media/file/…` does.
 *
 * A tiny `ServerSocket` server is used instead of the JDK's `com.sun.net.httpserver.HttpServer`
 * so the test compiles without adding the `jdk.httpserver` module on CI's JDK 17.
 */
class ChunkedDownloadTest {

    private lateinit var server: TinyRangeServer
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
        server = TinyRangeServer(requests) { headers, output ->
            serve(headers, output)
        }
        server.start()
        base = "http://127.0.0.1:${server.port}/media/file/test"
    }

    @After
    fun tearDown() {
        server.stop()
        dir.deleteRecursively()
    }

    // ------------------------------------------------------------------ server logic

    private fun serve(headers: Map<String, String>, output: ResponseWriter) {
        // The absent path: always 404.
        if (headers[":path"] == "/media/file/absent") {
            output.writeHead(404, emptyMap(), 0)
            return
        }
        val total = payload.size
        val requested = headers["range"] ?: headers["Range"]
        val range = requested?.takeIf { it.startsWith("bytes=") }?.removePrefix("bytes=")
        val start = range?.substringBefore('-')?.toIntOrNull()
        val endInclusive = range?.substringAfter('-', "")?.toIntOrNull()?.coerceAtMost(total - 1)
        if (refuseRanges && start != null && start > 0) {
            output.writeHead(416, emptyMap(), 0)
            return
        }
        if (refuseRanges && start == 0) {
            output.writeRaw(200, mapOf("Content-Length" to total.toString()), payload)
            return
        }
        val useRange = !ignoreRanges && start != null && start < total
        if (!ignoreRanges && start != null && start >= total && total > 0) {
            output.writeHead(416, mapOf("Content-Range" to "bytes */$total"), 0)
            return
        }
        val from = if (useRange) start!! else 0
        val to = if (useRange && endInclusive != null) endInclusive else total - 1
        val extraHeaders = mutableMapOf<String, String>()
        if (useRange) extraHeaders["Content-Range"] = "bytes $from-$to/$total"
        val body = if (useRange && overrunEnd) {
            payload.copyOfRange(from, total)
        } else {
            payload.copyOfRange(from, (to + 1).coerceAtMost(total))
        }
        val status = if (useRange) 206 else 200
        val cut = if (breaksRemaining > 0) {
            breaksRemaining -= 1
            breakAfter.takeIf { it in 1 until body.size } ?: body.size
        } else body.size

        if (cut < body.size) {
            // Declare the full length but send only a prefix then drop the socket — the client
            // sees a torn response (OkHttp keeps the prefix before throwing).
            extraHeaders["Content-Length"] = body.size.toString()
            output.writeHead(status, extraHeaders, body.size.toLong())
            output.writeBytes(body, 0, cut)
            output.abort()
        } else {
            extraHeaders["Content-Length"] = body.size.toString()
            output.writeRaw(status, extraHeaders, body)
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
        target.writeBytes(payload.copyOfRange(0, 1024 * 1024 + 500))
        val progress = mutableListOf<Float>()
        val written = MediaFiles.fetchToFileForTest(
            OkHttpClient(), base, target, 64L * 1024 * 1024
        ) { fraction -> progress += fraction }.getOrThrow()
        assertEquals(payload.size.toLong(), written)
        assertArrayEquals(payload, target.readBytes())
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
        assertEquals(1, requests.get())
    }

    @Test
    fun aServerThatIgnoresRangesStillWorks() {
        payload = ByteArray(700_000) { (it * 13 % 256).toByte() }
        ignoreRanges = true
        val target = File(dir, "noranges.bin")
        target.writeBytes(ByteArray(1000))
        val written = download(target).getOrThrow()
        assertEquals(payload.size.toLong(), written)
        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun aTornConnectionResumesFromTheLastByteReceived() {
        payload = ByteArray(2 * 1024 * 1024) { (it * 7 % 251).toByte() }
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
        assertTrue(target.length() <= 100_000)
    }

    @Test
    fun bytesPastTheRequestedRangeEndAreNotTrusted() {
        payload = ByteArray(2 * 1024 * 1024 + 77) { (it * 11 % 239).toByte() }
        overrunEnd = true
        val target = File(dir, "overrun.bin")
        val written = download(target).getOrThrow()
        assertEquals(payload.size.toLong(), written)
        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun aServedRangeThatIsTooShortIsCompletedNotAssumedDone() {
        payload = ByteArray(3 * 1024 * 1024) { (it * 5 % 251).toByte() }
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
            OkHttpClient(), "http://127.0.0.1:${server.port}/media/file/absent", target, 1024
        )
        assertTrue(result.isFailure)
        val error = result.exceptionOrNull()
        assertTrue(error is MediaFileException && error.gone)
        assertFalse(target.exists() && target.length() > 0)
    }
}

/**
 * A minimal HTTP/1.1 server that speaks just enough to test ranged `GET`s: it reads the
 * request line + headers, hands them to [handler], and lets the handler write the response.
 * One thread per connection; blocking I/O is fine for a test with a single client.
 */
private class TinyRangeServer(
    private val counter: AtomicInteger,
    private val handler: (Map<String, String>, ResponseWriter) -> Unit
) {
    private var socket: ServerSocket? = null
    private var thread: Thread? = null
    @Volatile private var running = false

    val port: Int get() = socket?.localPort ?: 0

    fun start() {
        socket = ServerSocket(0)
        running = true
        thread = Thread({
            while (running) {
                try {
                    val conn = socket!!.accept()
                    Thread { handle(conn) }.also { it.isDaemon = true; it.start() }
                } catch (_: Exception) { if (!running) break }
            }
        }, "tiny-range-server").also { it.isDaemon = true; it.start() }
    }

    fun stop() {
        running = false
        try { socket?.close() } catch (_: Exception) {}
        thread?.interrupt()
    }

    private fun handle(conn: java.net.Socket) {
        try {
            conn.soTimeout = 5000
            val input = conn.getInputStream().bufferedReader(Charsets.US_ASCII)
            val requestLine = input.readLine() ?: return
            val path = requestLine.split(" ").getOrNull(1) ?: "/"
            val headers = mutableMapOf<String, String>()
            headers[":path"] = path
            while (true) {
                val line = input.readLine() ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val name = line.substring(0, idx).trim()
                    val value = line.substring(idx + 1).trim()
                    headers[name] = value
                    headers[name.lowercase()] = value
                }
            }
            counter.incrementAndGet()
            val writer = ResponseWriter(conn)
            handler(headers, writer)
            // If the handler already aborted (torn connection), do not close gracefully.
            if (!writer.aborted) writer.closeQuietly()
            else try { conn.close() } catch (_: Exception) {}
        } catch (_: Exception) {
            try { conn.close() } catch (_: Exception) {}
        }
    }
}

private class ResponseWriter(private val conn: java.net.Socket) {
    private val out = conn.getOutputStream()
    var aborted = false
        private set

    fun writeHead(status: Int, headers: Map<String, String>, contentLength: Long) {
        val reason = when (status) { 200 -> "OK"; 206 -> "Partial Content"; 404 -> "Not Found"; 416 -> "Range Not Satisfiable"; else -> "OK" }
        val sb = StringBuilder()
        sb.append("HTTP/1.1 $status $reason\r\n")
        // Always close after each response so the client knows the body is done.
        sb.append("Connection: close\r\n")
        for ((k, v) in headers) sb.append("$k: $v\r\n")
        if (!headers.containsKey("Content-Length") && !headers.containsKey("content-length")) {
            sb.append("Content-Length: $contentLength\r\n")
        }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    fun writeBytes(bytes: ByteArray, off: Int, len: Int) {
        out.write(bytes, off, len)
        out.flush()
    }

    fun writeRaw(status: Int, headers: Map<String, String>, body: ByteArray) {
        writeHead(status, headers, body.size.toLong())
        if (body.isNotEmpty()) { out.write(body); out.flush() }
    }

    fun abort() { aborted = true; try { conn.close() } catch (_: Exception) {} }

    fun closeQuietly() { try { out.flush(); conn.close() } catch (_: Exception) {} }
}
