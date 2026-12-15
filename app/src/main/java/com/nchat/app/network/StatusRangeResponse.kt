package com.nchat.app.network

import java.io.IOException

/**
 * Validates one HTTP byte-range response before its body is consumed.
 *
 * Kept independent of Android and OkHttp so the critical streaming contract can
 * be regression-tested on the plain JVM. The body reader receives the exact
 * byte count only after status, Content-Range and Content-Length have passed.
 */
internal object StatusRangeResponse {

    /** Cache contains plaintext only: round a torn prefix to plaintext record boundaries. */
    fun resumablePrefix(cachedBytes: Long, totalPlainBytes: Long, chunkBytes: Int?): Long {
        require(cachedBytes >= 0 && totalPlainBytes >= 0)
        if (cachedBytes >= totalPlainBytes) return totalPlainBytes
        val unit = chunkBytes?.toLong() ?: 16L
        require(unit > 0)
        return cachedBytes - cachedBytes % unit
    }

    /** DataSource.open returns bytes remaining in this request, not the entire object. */
    fun requestLength(totalBytes: Long, position: Long, requestedLength: Long): Long {
        if (position < 0 || position > totalBytes) throw IOException("video position outside file")
        val remaining = totalBytes - position
        return if (requestedLength < 0) remaining else minOf(remaining, requestedLength)
    }

    private val contentRangePattern = Regex("^bytes (\\d+)-(\\d+)/(\\d+)$", RegexOption.IGNORE_CASE)

    /** Returns the requested ciphertext bytes and the complete object size. */
    fun read(
        statusCode: Int,
        contentRange: String?,
        requestedStart: Long,
        requestedEnd: Long,
        contentLength: Long,
        readBody: (expectedBytes: Long) -> ByteArray?
    ): Pair<ByteArray, Long>? {
        if (requestedStart < 0 || requestedEnd < requestedStart) {
            throw IOException("invalid video byte range")
        }
        // A 200 to a Range request is the entire encrypted video. Refuse it
        // before touching the body; reading it would make playback wait for the
        // full upload and exhaust bandwidth on every first view.
        if (statusCode == 200) {
            throw IOException("server ignored byte-range request; refusing a full-video download")
        }
        if (statusCode != 206) return null

        val match = contentRangePattern.matchEntire(contentRange.orEmpty())
            ?: throw IOException("invalid or missing Content-Range response")
        val returnedStart = match.groupValues[1].toLongOrNull()
            ?: throw IOException("invalid Content-Range start")
        val returnedEnd = match.groupValues[2].toLongOrNull()
            ?: throw IOException("invalid Content-Range end")
        val total = match.groupValues[3].toLongOrNull()
            ?: throw IOException("invalid Content-Range total")
        if (total <= requestedStart) throw IOException("Content-Range is outside the media file")

        // A compliant server returns the whole requested window, clipped only
        // at EOF. Do not accept a short or shifted 206 response as a valid
        // chunk: decryption and the next record offset both depend on it.
        val expectedEnd = minOf(requestedEnd, total - 1)
        if (returnedStart != requestedStart || returnedEnd != expectedEnd) {
            throw IOException("server returned a different byte range")
        }
        val expectedBytes = expectedEnd - requestedStart + 1
        if (contentLength >= 0 && contentLength != expectedBytes) {
            throw IOException("range Content-Length mismatch")
        }

        val bytes = readBody(expectedBytes) ?: return null
        if (bytes.size.toLong() != expectedBytes) throw IOException("range body length mismatch")
        return bytes to total
    }
}
