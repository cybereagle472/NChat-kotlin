package com.nchat.app.network

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException

/**
 * The client half of chunked uploads.
 *
 * The behaviour that matters on a phone is resume: a send that died after some parts were stored
 * must continue from the server's `received_parts`, and one part that fails must cost one part
 * — not the file. A server that misbehaves at all must end in “use the single-shot upload”
 * (`null`), never in a lost message.
 */
class ChunkedUploadTest {

    private lateinit var dir: File

    /** A tiny in-memory server that speaks exactly the `/media/chunked` contract. */
    private class FakeServer : ChunkedUploadClient {
        val parts = sortedMapOf<Int, ByteArray>()
        var sessionId = "session-1"
        var initCount = 0
        var completeCount = 0
        // The real server's part size; the uploader must adopt it from `init`.
        var chunkSize = CHUNKED_UPLOAD_THRESHOLD_BYTES
        val putAttempts = mutableListOf<Int>()
        /** Part numbers whose next PUT should fail once. */
        val failOnce = mutableSetOf<Int>()
        /** When true, everything throws — the “server is down” case. */
        var dead = false
        /** When true, a remembered session is reported as gone (swept). */
        var forgetSessions = false
        var completedBody: String? = null

        override suspend fun get(path: String): String {
            if (dead) throw IOException("offline")
            if (forgetSessions) throw IOException("404 not found")
            val uploadId = path.substringAfterLast('/')
            return buildJsonObject {
                put("upload_id", uploadId)
                put("chunk_size", chunkSize)
                put("file_size", 0)
                putJsonArray("received_parts") { parts.keys.forEach { add(it) } }
            }.toString()
        }

        override suspend fun post(path: String, body: JsonObject?): String {
            if (dead) throw IOException("offline")
            return when {
                path.endsWith("/init") -> {
                    initCount += 1
                    initCount
                    buildJsonObject {
                        put("upload_id", sessionId)
                        put("chunk_size", chunkSize)
                        put("file_size", body?.get("file_size")?.jsonPrimitive?.content?.toLong() ?: 0L)
                    }.toString()
                }

                path.startsWith("/media/chunked/") && path.endsWith("/complete") -> {
                    completeCount += 1
                    "{\"id\":\"media-1\",\"url\":\"https://example.test/media/file/m\",\"media_type\":\"image/jpeg\",\"file_name\":\"x.jpg\",\"file_size\":1234}"
                        .also { completedBody = it }
                }

                else -> throw IOException("unexpected POST $path")
            }
        }

        override suspend fun putBytes(path: String, bytes: ByteArray): String {
            if (dead) throw IOException("offline")
            val part = path.substringAfterLast('/').toInt()
            putAttempts += part
            if (part in failOnce) {
                failOnce -= part
                throw IOException("dropped while sending part $part")
            }
            parts[part] = bytes
            return "{\"part\":$part,\"size\":${bytes.size}}"
        }
    }

    @Before
    fun setUp() {
        dir = File(System.getProperty("java.io.tmpdir"), "nchat-upload-test-${System.nanoTime()}")
        dir.mkdirs()
        MediaFiles.chunkedSessionsDirectoryForTest = dir
    }

    @After
    fun tearDown() {
        MediaFiles.chunkedSessionsDirectoryForTest = null
        dir.deleteRecursively()
    }

    private fun bytes(size: Int) = ByteArray(size) { (it * 17 % 251).toByte() }

    @Test
    fun aLargeFileIsSentInPartsAndCompleted() = runBlocking {
        val server = FakeServer()
        val payload = bytes(5 * CHUNKED_UPLOAD_THRESHOLD_BYTES)
        val progress = mutableListOf<Float>()
        val result = ChunkedUploader(server).upload(
            payload, "photo.jpg", "image/jpeg", mapOf("purpose" to "status")
        ) { progress += it }

        assertEquals(1, server.initCount)
        assertEquals(1, server.completeCount)
        assertEquals(5, server.parts.size)
        assertTrue(server.parts.values.fold(ByteArray(0)) { acc, part -> acc + part }.contentEquals(payload))
        assertEquals(1f, progress.last(), 0.001f)
        assertTrue(result != null && result.contains("media-1"))
    }

    @Test
    fun aResentFileContinuesFromTheServersParts() = runBlocking {
        val server = FakeServer()
        val payload = bytes(4 * CHUNKED_UPLOAD_THRESHOLD_BYTES)
        // The first attempt got two parts in, then the connection died for good.
        server.parts[1] = payload.copyOfRange(0, CHUNKED_UPLOAD_THRESHOLD_BYTES)
        server.parts[2] = payload.copyOfRange(CHUNKED_UPLOAD_THRESHOLD_BYTES, 2 * CHUNKED_UPLOAD_THRESHOLD_BYTES)
        MediaFiles.rememberChunkedSession(
            ChunkedUploader.sessionKey(payload, mapOf("purpose" to "status")), "session-1"
        )

        val result = ChunkedUploader(server).upload(
            payload, "photo.jpg", "image/jpeg", mapOf("purpose" to "status")
        )

        assertEquals("no second session", 0, server.initCount)
        assertTrue(result != null)
        assertEquals(setOf(3, 4), server.putAttempts.toSet())
        assertEquals(4, server.parts.size)
        assertTrue(result != null)
        // The remembered session is forgotten once the file is complete.
        assertNull(MediaFiles.chunkedSession(ChunkedUploader.sessionKey(payload, mapOf("purpose" to "status"))))
    }

    @Test
    fun oneDroppedPartCostsOnePart() = runBlocking {
        val server = FakeServer()
        server.failOnce += 2
        val payload = bytes(3 * CHUNKED_UPLOAD_THRESHOLD_BYTES)
        val result = ChunkedUploader(server).upload(
            payload, "x.jpg", "image/jpeg", mapOf("purpose" to "status")
        )
        // Part 2 was attempted twice, and the file still arrived whole.
        assertEquals(listOf(2, 2), server.putAttempts.filter { it == 2 })
        assertEquals(3, server.parts.size)
        assertTrue(result != null)
    }

    @Test
    fun aSweptSessionStartsAFreshOne() = runBlocking {
        val server = FakeServer()
        val payload = bytes(2 * CHUNKED_UPLOAD_THRESHOLD_BYTES)
        MediaFiles.rememberChunkedSession(
            ChunkedUploader.sessionKey(payload, emptyMap()), "session-old"
        )
        server.forgetSessions = true
        val result = ChunkedUploader(server).upload(payload, "x.jpg", "image/jpeg", emptyMap())
        // The remembered id was refused, a new session was started, and the file completed.
        assertEquals(1, server.initCount)
        assertEquals(2, server.parts.size)
        assertTrue(result != null)
    }

    @Test
    fun aDeadServerFallsBackInsteadOfLosingTheFile() = runBlocking {
        val server = FakeServer()
        server.dead = true
        val payload = bytes(2 * CHUNKED_UPLOAD_THRESHOLD_BYTES)
        val result = ChunkedUploader(server).upload(payload, "x.jpg", "image/jpeg", emptyMap())
        // null = “use the single-shot upload”, the path every file took before chunking.
        assertNull(result)
    }

    @Test
    fun aDifferentAudienceNeverResumesTheSameSession() {
        val payload = bytes(1024)
        val keyForFriend = ChunkedUploader.sessionKey(payload, mapOf("sealed_for_user" to "friend-1"))
        val keyForGroup = ChunkedUploader.sessionKey(payload, mapOf("sealed_for_group" to "group-1"))
        val keyOtherBytes = ChunkedUploader.sessionKey(bytes(1024).also { it[0] = 99 }, mapOf("sealed_for_user" to "friend-1"))
        assertEquals(64, keyForFriend.length)
        assertTrue(keyForFriend != keyForGroup)
        assertTrue(keyForFriend != keyOtherBytes)
        // The same content and audience always keys the same session.
        assertEquals(keyForFriend, ChunkedUploader.sessionKey(payload, mapOf("sealed_for_user" to "friend-1")))
    }

    @Test
    fun sessionMemorySurvivesAndForgets() {
        MediaFiles.rememberChunkedSession("k1", "session-a")
        MediaFiles.rememberChunkedSession("k2", "session-b")
        assertEquals("session-a", MediaFiles.chunkedSession("k1"))
        assertEquals("session-b", MediaFiles.chunkedSession("k2"))
        MediaFiles.forgetChunkedSession("k1")
        assertNull(MediaFiles.chunkedSession("k1"))
        assertEquals("session-b", MediaFiles.chunkedSession("k2"))
        // A missing key, and no key at all, are simply null.
        assertNull(MediaFiles.chunkedSession("never"))
    }

    @Test
    fun fileBackedUploadMatchesBytesSessionKeyAndCallsComplete() = runBlocking {
        val server = FakeServer()
        val payload = bytes(2 * CHUNKED_UPLOAD_THRESHOLD_BYTES + 137)
        val file = File(dir, "video.bin").apply { writeBytes(payload) }
        val fields = mapOf("purpose" to "status")

        assertEquals(
            ChunkedUploader.sessionKey(payload, fields),
            ChunkedUploader.sessionKey(file, fields),
        )

        val progress = mutableListOf<Float>()
        val result = ChunkedUploader(server).uploadFile(
            file, "video.bin", "application/octet-stream", fields
        ) { progress += it }

        assertEquals(1, server.initCount)
        assertEquals(1, server.completeCount)
        assertEquals(3, server.parts.size)
        assertTrue(server.parts.values.fold(ByteArray(0)) { acc, part -> acc + part }.contentEquals(payload))
        assertEquals(1f, progress.last(), 0.001f)
        assertTrue(result != null && result.contains("media-1"))
    }
}
