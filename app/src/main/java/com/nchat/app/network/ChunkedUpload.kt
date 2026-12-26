package com.nchat.app.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Files larger than this travel in resumable chunks; smaller ones keep the
 * single-shot multipart upload (one request, no session bookkeeping).
 */
internal const val CHUNKED_UPLOAD_THRESHOLD_BYTES = 1024 * 1024

/**
 * The three calls a chunked upload makes, so the uploader can be driven by a test without a
 * server and by [ApiClient] in the app. `ApiClient` already has exactly these signatures.
 */
internal interface ChunkedUploadClient {
    suspend fun get(path: String): String
    suspend fun post(path: String, body: kotlinx.serialization.json.JsonObject? = null): String
    suspend fun putBytes(path: String, bytes: ByteArray): String
}


private const val DEFAULT_CHUNK_BYTES = 1024 * 1024
private const val MAX_PART_ATTEMPTS = 3
private const val PART_RETRY_DELAY_MS = 400L

/**
 * Chunked (resumable) uploads — the client half of the `/media/chunked` endpoints.
 *
 * The file is sent as fixed-size parts the server stores under a session.
 * Each part is retried on its own, so one dropped connection costs one part,
 * not the file; and the session id is remembered (keyed by a hash of the
 * content + audience, in [MediaFiles]) so a send that fails outright — outbox
 * retry, app restart — resumes by asking the server which parts it already
 * holds instead of starting over. Completion answers with the same JSON the
 * single-shot upload returns, so callers cannot tell the two paths apart.
 */
internal class ChunkedUploader(private val client: ChunkedUploadClient) {

    /** The app's constructor; the production client is always [ApiClient]. */
    constructor(client: ApiClient) : this(FallbackClient(client))

    /**
     * Uploads [bytes] and returns the completion response body, or `null` when anything at all
     * went wrong (status, parsing, partial send). Null means “use the single-shot upload” —
     * the caller falls back, so adding chunking can never make a send that used to work fail.
     *
     * @param fields the same extra form fields the single-shot upload sends
     * (`purpose`, `sealed_for_user`, `sealed_for_group`) — they are part of the
     * session identity, so the same bytes for a different audience can never
     * resume the wrong session.
     */
    suspend fun upload(
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        fields: Map<String, String>,
        onProgress: ((Float) -> Unit)? = null,
    ): String? = try {
        send(bytes, fileName, mimeType, fields, onProgress)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Throwable) {
        // Expected fallback — do NOT write a crash report. A 500 on chunked init is a server
        // hiccup, not a crash; the caller will try single-shot and surface a user message if
        // that also fails. No Android Log here: unit tests run on JVM where android.util.Log
        // is not mocked and would throw (RuntimeException: not mocked).
        null
    }

    suspend fun uploadFile(
        file: File,
        fileName: String,
        mimeType: String,
        fields: Map<String, String>,
        onProgress: ((Float) -> Unit)? = null,
    ): String? = try {
        val total = file.length()
        if (!file.isFile || total <= 0L) null
        else sendInternal(
            total = total,
            key = sessionKey(file, fields),
            fileName = fileName,
            mimeType = mimeType,
            fields = fields,
            onProgress = onProgress,
        ) { from, to ->
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(from)
                val slice = ByteArray((to - from).toInt())
                raf.readFully(slice)
                slice
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        null
    }

    private suspend fun send(
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        fields: Map<String, String>,
        onProgress: ((Float) -> Unit)? = null,
    ): String? = sendInternal(
        total = bytes.size.toLong(),
        key = sessionKey(bytes, fields),
        fileName = fileName,
        mimeType = mimeType,
        fields = fields,
        onProgress = onProgress,
    ) { from, to -> bytes.copyOfRange(from.toInt(), to.toInt()) }

    private suspend fun sendInternal(
        total: Long,
        key: String,
        fileName: String,
        mimeType: String,
        fields: Map<String, String>,
        onProgress: ((Float) -> Unit)? = null,
        readSlice: (from: Long, to: Long) -> ByteArray,
    ): String? {
        var sessionId = MediaFiles.chunkedSession(key)
        var received: Set<Int> = emptySet()
        var chunkSize = DEFAULT_CHUNK_BYTES

        if (sessionId != null) {
            val status = runCatching { client.get("/media/chunked/$sessionId") }.getOrNull()
            val parsed = status?.let { runCatching { NcJson.format.parseToJsonElement(it).jsonObject }.getOrNull() }
            val parts = parsed?.get("received_parts")?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.intOrNull }
                ?.toSet()
            if (parts == null) {
                // The remembered session is gone (completed, swept, or never
                // known): start a fresh one rather than fail the send.
                MediaFiles.forgetChunkedSession(key)
                sessionId = null
            } else {
                received = parts
                chunkSize = parsed?.get("chunk_size")?.jsonPrimitive?.intOrNull?.takeIf { it > 0 } ?: chunkSize
            }
        }

        if (sessionId == null) {
            val initRaw = client.post(
                "/media/chunked/init",
                buildJsonObject {
                    put("file_name", fileName)
                    put("mime_type", mimeType)
                    put("file_size", total)
                    fields.forEach { (name, value) -> put(name, value) }
                },
            )
            val init = NcJson.format.parseToJsonElement(initRaw).jsonObject
            sessionId = init["upload_id"]?.jsonPrimitive?.contentOrNull
                ?: error("the server did not start a chunked upload")
            chunkSize = init["chunk_size"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 } ?: chunkSize
            MediaFiles.rememberChunkedSession(key, sessionId)
        }

        val session = sessionId ?: error("chunked upload session missing")
        val partCount = ((total + chunkSize - 1) / chunkSize).toInt()
        fun partBytes(part: Int): Long {
            val from = (part - 1) * chunkSize.toLong()
            return minOf(chunkSize.toLong(), total - from)
        }
        // Bytes already on the server count towards the bar from the first moment, so a
        // resumed send starts where it left off instead of jumping when its first part lands.
        var sent = received.sumOf { partBytes(it) }
        if (total > 0) onProgress?.invoke(sent.toFloat() / total)

        for (part in (1..partCount).filterNot { it in received }) {
            val from = (part - 1) * chunkSize.toLong()
            val to = minOf(from + chunkSize.toLong(), total)
            val slice = readSlice(from, to)
            putPartWithRetry(session, part, slice)
            sent += slice.size
            if (total > 0) onProgress?.invoke(sent.toFloat() / total)
        }

        val completed = client.post("/media/chunked/$session/complete")
        MediaFiles.forgetChunkedSession(key)
        return completed
    }

    /** One part, retried a few times: a dropped chunk should cost a chunk, not the file. */
    private suspend fun putPartWithRetry(sessionId: String, part: Int, slice: ByteArray) {
        var lastFailure: Throwable? = null
        for (attempt in 1..MAX_PART_ATTEMPTS) {
            try {
                client.putBytes("/media/chunked/$sessionId/part/$part", slice)
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                lastFailure = failure
                if (attempt < MAX_PART_ATTEMPTS) delay(PART_RETRY_DELAY_MS * attempt)
            }
        }
        throw lastFailure ?: IllegalStateException("part $part failed to upload")
    }

    internal companion object {
        /**
         * The resume identity of this upload: a hash of the audience fields and the content
         * itself, so the same bytes re-sent after a failure find their session, and different
         * bytes (or a different audience) never collide. Exposed for its test.
         */
        internal fun sessionKey(bytes: ByteArray, fields: Map<String, String>): String {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(
                fields.entries.sortedBy { it.key }.joinToString("|") { "${it.key}=${it.value}" }
                    .toByteArray(Charsets.UTF_8),
            )
            var offset = 0
            while (offset < bytes.size) {
                val end = minOf(offset + DEFAULT_CHUNK_BYTES, bytes.size)
                digest.update(bytes, offset, end - offset)
                offset = end
            }
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        }

        /** Streaming equivalent of [sessionKey] for file-backed uploads. */
        internal fun sessionKey(file: File, fields: Map<String, String>): String {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(
                fields.entries.sortedBy { it.key }.joinToString("|") { "${it.key}=${it.value}" }
                    .toByteArray(Charsets.UTF_8),
            )
            val buffer = ByteArray(DEFAULT_CHUNK_BYTES)
            file.inputStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read > 0) digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        }
    }
}

/**
 * The production bridge: [ApiClient]'s own three calls, with the same expired-token retry the
 * rest of the app gets from it.
 */
internal class FallbackClient(private val api: ApiClient) : ChunkedUploadClient {
    override suspend fun get(path: String): String = api.get(path)
    override suspend fun post(path: String, body: kotlinx.serialization.json.JsonObject?): String =
        api.post(path, body)
    override suspend fun putBytes(path: String, bytes: ByteArray): String = api.putBytes(path, bytes)
}
