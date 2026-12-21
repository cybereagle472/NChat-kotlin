package com.nchat.app.network

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Phase D — video statuses play while they download. Format v2 seals a clip
 * as a header plus 128 KiB GCM records (a player opens only the ranges it
 * needs); format v1 stays readable forever and its records decrypt from any
 * aligned offset. Everything here is pure JVM against the real JCA.
 */
class E2eeMediaStreamTest {

    private fun key(seed: Int) = ByteArray(32) { (it + seed).toByte() }

    private fun plaintext(size: Int) = ByteArray(size) { (it * 31 + 7).toByte() }

    // ------------------------------------------------------------ format v2

    @Test
    fun chunkedRoundTripAcrossEveryShape() {
        val k = key(1)
        for (size in listOf(0, 1, 1000, E2eeStatus.CHUNKED_CHUNK_BYTES - 1,
                E2eeStatus.CHUNKED_CHUNK_BYTES, E2eeStatus.CHUNKED_CHUNK_BYTES + 1,
                E2eeStatus.CHUNKED_CHUNK_BYTES * 3 + 17)
        ) {
            val pt = plaintext(size)
            val sealed = E2eeStatus.sealChunked(k, pt)
            assertNotNull("seal $size", sealed)
            assertTrue("magic $size", E2eeStatus.isChunked(sealed!!))
            val header = E2eeStatus.parseChunkedHeader(sealed)
            assertNotNull("header $size", header)
            assertEquals("total $size",
                size.toLong(),
                E2eeStatus.chunkedPlainTextBytes(sealed.size.toLong(), header!!.chunkBytes))

            // Open record by record, exactly as the player fetches them:
            // records are chunk+16 except the last, which is lastPt+16.
            val out = java.io.ByteArrayOutputStream()
            var index = 0
            var offset = E2eeStatus.CHUNKED_HEADER_BYTES
            while (offset < sealed.size) {
                val remaining = sealed.size - offset
                val len = if (remaining > header.chunkBytes + 16) header.chunkBytes + 16 else remaining
                val opened = E2eeStatus.openChunked(k, header, index, sealed.copyOfRange(offset, offset + len))
                assertNotNull("chunk $index of $size", opened)
                out.write(opened!!)
                offset += len
                index++
            }
            assertArrayEquals("payload $size", pt, out.toByteArray())
        }
    }

    @Test
    fun aTamperedOrReorderedChunkRefusesToOpen() {
        val k = key(2)
        val pt = plaintext(E2eeStatus.CHUNKED_CHUNK_BYTES + 500)
        val sealed = E2eeStatus.sealChunked(k, pt)!!
        val header = E2eeStatus.parseChunkedHeader(sealed)!!
        val first = sealed.copyOfRange(E2eeStatus.CHUNKED_HEADER_BYTES, E2eeStatus.CHUNKED_HEADER_BYTES + header.chunkBytes + 16)
        val second = sealed.copyOfRange(
            E2eeStatus.CHUNKED_HEADER_BYTES + header.chunkBytes + 16,
            sealed.size
        )
        // Right record, right index → opens.
        assertNotNull(E2eeStatus.openChunked(k, header, 0, first))
        // A flipped ciphertext byte fails the tag.
        val corrupt = first.copyOf().also { it[10] = (it[10].toInt() xor 0x01).toByte() }
        assertNull(E2eeStatus.openChunked(k, header, 0, corrupt))
        // The second record asked for as chunk 0 fails: the index is bound.
        assertNull(E2eeStatus.openChunked(k, header, 0, second))
        // And the wrong key never opens anything.
        assertNull(E2eeStatus.openChunked(key(3), header, 0, first))
    }

    // ------------------------------------------------------------ HTTP range responses

    @Test
    fun anIgnoredRangeResponseIsRejectedBeforeItsWholeBodyIsRead() {
        var bodyRead = false
        val error = runCatching {
            StatusRangeResponse.read(
                statusCode = 200,
                contentRange = null,
                requestedStart = 0,
                requestedEnd = 63,
                contentLength = -1
            ) {
                bodyRead = true
                ByteArray(2 * 1024 * 1024)
            }
        }.exceptionOrNull()

        assertTrue("a 200 must fail rather than become a full-video download", error is java.io.IOException)
        assertFalse("the response body must not be touched", bodyRead)
    }

    @Test
    fun aPartialResponseMustExactlyMatchTheRequestedRangeAndLength() {
        var requestedBodyBytes = -1L
        val result = StatusRangeResponse.read(
            statusCode = 206,
            contentRange = "bytes 20-25/100",
            requestedStart = 20,
            requestedEnd = 25,
            contentLength = 6
        ) { expectedBytes ->
            requestedBodyBytes = expectedBytes
            byteArrayOf(20, 21, 22, 23, 24, 25)
        }

        val opened = result ?: throw AssertionError("valid 206 response was rejected")
        assertEquals(6L, requestedBodyBytes)
        assertArrayEquals(byteArrayOf(20, 21, 22, 23, 24, 25), opened.first)
        assertEquals(100L, opened.second)
    }

    @Test
    fun aValidRangeClippedAtEndOfFileIsAccepted() {
        val result = StatusRangeResponse.read(
            statusCode = 206,
            contentRange = "bytes 94-99/100",
            requestedStart = 94,
            requestedEnd = 120,
            contentLength = 6
        ) { expectedBytes -> ByteArray(expectedBytes.toInt()) }

        assertEquals(100L, result?.second)
        assertEquals(6, result?.first?.size)
    }

    @Test
    fun rangeBodyMustMatchItsDeclaredWindow() {
        val error = runCatching {
            StatusRangeResponse.read(
                statusCode = 206,
                contentRange = "bytes 0-3/10",
                requestedStart = 0,
                requestedEnd = 3,
                contentLength = -1
            ) { byteArrayOf(1, 2, 3) }
        }.exceptionOrNull()

        assertTrue("truncated range body must fail", error is java.io.IOException)
    }

    @Test
    fun shortOrShiftedPartialResponsesAreRejectedBeforeReadingTheBody() {
        for (contentRange in listOf("bytes 0-31/100", "bytes 1-63/100", "not-a-range")) {
            var bodyRead = false
            val error = runCatching {
                StatusRangeResponse.read(
                    statusCode = 206,
                    contentRange = contentRange,
                    requestedStart = 0,
                    requestedEnd = 63,
                    contentLength = -1
                ) {
                    bodyRead = true
                    ByteArray(64)
                }
            }.exceptionOrNull()
            assertTrue("bad range $contentRange", error is java.io.IOException)
            assertFalse("bad headers must be rejected before reading", bodyRead)
        }
    }

    // ------------------------------------------------------------ format v1

    @Test
    fun anyAlignedOffsetOfAWholeFileBlobDecryptsLikeTheWhole() {
        val k = key(4)
        val pt = plaintext(40_000) // not a multiple of 16 — the tail is handled by the caller
        val sealed = E2eeStatus.encryptMedia(k, pt)!!
        val nonce = E2eeStatus.v1Nonce(sealed)!!
        val ct = sealed.copyOfRange(12, sealed.size - 16)

        // Walk the record in aligned blocks and reassemble.
        val out = java.io.ByteArrayOutputStream()
        var offset = 0
        while (offset < ct.size) {
            val len = minOf(16, ct.size - offset)
            if (len == 16) {
                val block = E2eeStatus.decryptMediaRange(k, nonce, offset.toLong(), ct.copyOfRange(offset, offset + 16))
                assertNotNull("offset $offset", block)
                out.write(block!!)
            }
            offset += 16
        }
        // The unaligned tail (0..15 bytes) is inside the last full block above —
        // ct for 40_000 bytes is 40_000 bytes (GCM ciphertext length = plaintext
        // length), so 40_000 = 2500 * 16 exactly.
        assertEquals(0, ct.size % 16)
        assertArrayEquals(pt, out.toByteArray())

        // A mid-file window straight from an arbitrary aligned offset.
        val window = E2eeStatus.decryptMediaRange(k, nonce, 16_384, ct.copyOfRange(16_384, 16_384 + 16))!!
        assertArrayEquals(pt.copyOfRange(16_384, 16_400), window)

        // A misaligned offset refuses. (A wrong key cannot "fail" here — CTR is
        // unauthenticated by design; the streamed tag check below is what
        // catches damage and wrong keys at the end of the file.)
        assertNull(E2eeStatus.decryptMediaRange(k, nonce, 3, ct.copyOfRange(0, 16)))
        val underWrongKey = E2eeStatus.decryptMediaRange(key(5), nonce, 0, ct.copyOfRange(0, 16))!!
        assertFalse("wrong key yields different bytes",
            underWrongKey.contentEquals(pt.copyOfRange(0, 16)))
    }

    @Test
    fun theStreamedVerifierAcceptsARealGcmTagAndRejectsDamage() {
        val k = key(6)
        val pt = plaintext(50_000)
        val sealed = E2eeStatus.encryptMedia(k, pt)!!
        val nonce = sealed.copyOfRange(0, 12)
        val ct = sealed.copyOfRange(12, sealed.size - 16)
        val tag = sealed.copyOfRange(sealed.size - 16, sealed.size)

        // Feed the ciphertext in awkward pieces — the stream does not care.
        val verifier = E2eeStatus.MediaTagVerifier(k, nonce)
        var offset = 0
        val sizes = listOf(1, 15, 16, 17, 4096, 12345)
        var i = 0
        while (offset < ct.size) {
            val len = minOf(sizes[i % sizes.size], ct.size - offset)
            verifier.update(ct, offset, len)
            offset += len
            i++
        }
        assertTrue("real tag verifies", verifier.finish(tag))

        // Damage anywhere in the stream is caught.
        val verifier2 = E2eeStatus.MediaTagVerifier(k, nonce)
        verifier2.update(ct.copyOf().also { it[20_000] = (it[20_000].toInt() xor 0x40).toByte() })
        assertFalse("tampered stream fails", verifier2.finish(tag))

        // A truncated stream (missing bytes) fails too.
        val verifier3 = E2eeStatus.MediaTagVerifier(k, nonce)
        verifier3.update(ct, 0, ct.size - 16)
        assertFalse("truncated stream fails", verifier3.finish(tag))
    }

    @Test
    fun jcaSealsWhatTheChunkedReaderOpens() {
        // Cross-check the record layout against a direct JCA seal: the header
        // math and the nonce derivation must match what a reader reconstructs.
        val k = key(7)
        val pt = plaintext(3000)
        val sealed = E2eeStatus.sealChunked(k, pt)!!
        val header = E2eeStatus.parseChunkedHeader(sealed)!!
        val record = sealed.copyOfRange(E2eeStatus.CHUNKED_HEADER_BYTES, sealed.size)

        val nonce = header.seed + byteArrayOf(0, 0, 0, 0)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD("status_media".toByteArray(Charsets.UTF_8) + byteArrayOf(0, 0, 0, 0))
        val expected = cipher.doFinal(pt)
        assertArrayEquals("record 0 must be a plain JCA seal", expected, record)
        assertNotNull(E2eeStatus.openChunked(k, header, 0, record))
        assertEquals(3000L, E2eeStatus.chunkedPlainTextBytes(sealed.size.toLong(), header.chunkBytes))
    }

    @Test
    fun chunkedHeaderRejectsOversizedChunkSize() {
        val k = key(8)
        val valid = E2eeStatus.sealChunked(k, plaintext(1024))!!
        val oversized = valid.copyOf()
        val badSize = E2eeStatus.MAX_CHUNKED_CHUNK_BYTES + 1
        oversized[5] = ((badSize ushr 24) and 0xFF).toByte()
        oversized[6] = ((badSize ushr 16) and 0xFF).toByte()
        oversized[7] = ((badSize ushr 8) and 0xFF).toByte()
        oversized[8] = (badSize and 0xFF).toByte()
        assertNull(E2eeStatus.parseChunkedHeader(oversized))
    }

    @Test
    fun v2PlaintextCacheRecoveryKeepsExactCompleteChunksAndDropsTornTail() {
        val cs = E2eeStatus.CHUNKED_CHUNK_BYTES
        val total = cs * 3L + 5_000L
        assertEquals(0L, E2eeStatus.healedPlaintextLength(0L, total, cs))
        assertEquals(0L, E2eeStatus.healedPlaintextLength(50_000L, total, cs))
        // Previously truncated to 24 bytes because ciphertext formula was used on plaintext.
        assertEquals(cs.toLong(), E2eeStatus.healedPlaintextLength(cs.toLong(), total, cs))
        assertEquals(cs.toLong(), E2eeStatus.healedPlaintextLength(cs.toLong() + 18_928L, total, cs))
        assertEquals(cs * 3L, E2eeStatus.healedPlaintextLength(cs * 3L, total, cs))
        assertEquals(cs * 3L, E2eeStatus.healedPlaintextLength(cs * 3L + 123L, total, cs))
        assertEquals(total, E2eeStatus.healedPlaintextLength(total, total, cs))
        // Oversized cache file cannot be a valid prefix.
        assertEquals(0L, E2eeStatus.healedPlaintextLength(total + 1L, total, cs))
        // Unmarked v1 copy restarts from 0 so the streaming GHASH verifier stays aligned.
        assertEquals(0L, E2eeStatus.healedPlaintextLength(4096L, total, null))
        assertEquals(0L, E2eeStatus.healedPlaintextLength(total, total, null))
    }

    @Test
    fun streamingChunkedSealMatchesWholeSealAndRoundTrips() {
        val k = key(9)
        for (size in listOf(
            0, 1, 777,
            E2eeStatus.CHUNKED_CHUNK_BYTES,
            E2eeStatus.CHUNKED_CHUNK_BYTES + 33,
            E2eeStatus.CHUNKED_CHUNK_BYTES * 2 + 19
        )) {
            val pt = plaintext(size)
            val inputFile = java.io.File.createTempFile("nchat-stream-in-", ".bin")
            val sealedFile = java.io.File.createTempFile("nchat-stream-out-", ".bin")
            try {
                inputFile.writeBytes(pt)
                val returned = E2eeStatus.sealChunkedToFile(k, inputFile, sealedFile)
                assertNotNull("sealChunkedToFile $size", returned)
                val sealed = sealedFile.readBytes()
                assertTrue("magic $size", E2eeStatus.isChunked(sealed))
                val header = E2eeStatus.parseChunkedHeader(sealed)!!
                assertEquals(size.toLong(), E2eeStatus.chunkedPlainTextBytes(sealed.size.toLong(), header.chunkBytes))
                if (size == 0) {
                    assertEquals(E2eeStatus.CHUNKED_HEADER_BYTES, sealed.size)
                } else {
                    assertArrayEquals("roundTrip $size", pt, E2eeStatus.openChunkedWhole(k, sealed))
                }
            } finally {
                inputFile.delete()
                sealedFile.delete()
            }
        }
    }

    @Test
    fun videoOpenReportsRemainingRequestedBytesAfterSeek() {
        assertEquals(900L, StatusRangeResponse.requestLength(1000L, 100L, -1L))
        assertEquals(50L, StatusRangeResponse.requestLength(1000L, 100L, 50L))
        assertEquals(100L, StatusRangeResponse.requestLength(1000L, 900L, 500L))
        assertEquals(0L, StatusRangeResponse.requestLength(1000L, 1000L, -1L))
        assertEquals(0L, StatusRangeResponse.requestLength(1000L, 1000L, 50L))
        for (bad in listOf(-1L to -1L, 1001L to -1L, 0L to -1L)) {
            val total = if (bad.first == 0L && bad.second == -1L) -1L else 1000L
            var rejected = false
            try {
                StatusRangeResponse.requestLength(total, bad.first, bad.second)
            } catch (_: java.io.IOException) {
                rejected = true
            }
            assertTrue("expected IOException for total=$total pos=${bad.first}", rejected)
        }
    }
}
