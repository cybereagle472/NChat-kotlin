package com.nchat.app.network

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Status E2EE — per-status symmetric key encrypts caption + media pointers.
 *
 * Each status gets its own 32-byte key. The status payload (caption, content_url
 * pointers, etc.) is JSON, encrypted with that key via AES-GCM. Media bytes
 * themselves are encrypted via E2eeAttachment format with the same key (or a
 * derived subkey). The key is handed to each allowed viewer via pairwise E2EE
 * envelopes (/e2ee/status-keys). Server stores ciphertext + envelopes.
 *
 * For $0, media reuse: status media uploaded as e2ee blobs (ciphertext),
 * key distribution via envelopes. Old plaintext statuses remain readable.
 */
object E2eeStatus {
    const val KEY_BYTES = 32
    private const val NONCE_BYTES = 12
    private const val TAG_BYTES = 16
    private const val CIPHER = "AES/GCM/NoPadding"
    private val random = SecureRandom()

    fun newKey(): ByteArray = ByteArray(KEY_BYTES).also { random.nextBytes(it) }

    data class Payload(
        val caption: String? = null,
        val contentUrl: String? = null,
        val thumbnailUrl: String? = null,
        val textContent: String? = null,
        val backgroundColor: String? = null,
        val fontStyle: String? = null,
    ) {
        fun toJson(): String = buildJsonObject {
            caption?.let { put("caption", it) }
            contentUrl?.let { put("content_url", it) }
            thumbnailUrl?.let { put("thumbnail_url", it) }
            textContent?.let { put("text_content", it) }
            backgroundColor?.let { put("background_color", it) }
            fontStyle?.let { put("font_style", it) }
        }.toString()

        companion object {
            fun fromJson(json: String): Payload? {
                return try {
                    val obj = Json.parseToJsonElement(json) as? JsonObject ?: return null
                    fun JsonObject.str(key: String): String? {
                        val v = this[key] ?: return null
                        return if (v is kotlinx.serialization.json.JsonPrimitive && v.isString) v.content else null
                    }
                    Payload(
                        caption = obj.str("caption"),
                        contentUrl = obj.str("content_url"),
                        thumbnailUrl = obj.str("thumbnail_url"),
                        textContent = obj.str("text_content"),
                        backgroundColor = obj.str("background_color"),
                        fontStyle = obj.str("font_style"),
                    )
                } catch (_: Exception) { null }
            }
        }
    }

    fun encrypt(key: ByteArray, payload: Payload): String? {
        if (key.size != KEY_BYTES) return null
        try {
            val nonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.updateAAD("status".toByteArray(Charsets.UTF_8))
            val ct = cipher.doFinal(payload.toJson().toByteArray(Charsets.UTF_8))
            val sealed = nonce + ct
            return encodeBase64(sealed)
        } catch (_: Exception) { return null }
    }

    fun decrypt(key: ByteArray, sealedB64: String): Payload? {
        if (key.size != KEY_BYTES) return null
        val sealed = try { decodeBase64(sealedB64) } catch (_: Exception) { return null } ?: return null
        if (sealed.size < NONCE_BYTES + TAG_BYTES) return null
        try {
            val nonce = sealed.copyOfRange(0, NONCE_BYTES)
            val ct = sealed.copyOfRange(NONCE_BYTES, sealed.size)
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.updateAAD("status".toByteArray(Charsets.UTF_8))
            val pt = cipher.doFinal(ct)
            return Payload.fromJson(String(pt, Charsets.UTF_8))
        } catch (_: Exception) { return null }
    }

    // ── Media bytes (image/video bytes at contentUrl) ──────────────────
    // Same key, different AAD so a swapped payload cannot decrypt media.

    fun encryptMedia(key: ByteArray, plaintext: ByteArray): ByteArray? {
        if (key.size != KEY_BYTES) return null
        return try {
            val nonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.updateAAD("status_media".toByteArray(Charsets.UTF_8))
            nonce + cipher.doFinal(plaintext)
        } catch (_: Exception) { null }
    }

    fun decryptMedia(key: ByteArray, sealed: ByteArray): ByteArray? {
        if (key.size != KEY_BYTES || sealed.size < NONCE_BYTES + TAG_BYTES) return null
        return try {
            val nonce = sealed.copyOfRange(0, NONCE_BYTES)
            val ct = sealed.copyOfRange(NONCE_BYTES, sealed.size)
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.updateAAD("status_media".toByteArray(Charsets.UTF_8))
            cipher.doFinal(ct)
        } catch (_: Exception) { null }
    }

    // ── Chunked media, format v2 (Phase D) ────────────────────────────
    //
    // A status video is sealed as a 24-byte header plus fixed-size chunks,
    // each chunk its own AES-GCM record with the tag appended. A player
    // fetches only the byte ranges it needs and opens them one at a time, so
    // the clip plays while it downloads — short clips and long ones alike —
    // instead of waiting for the whole file. Format v1 (one nonce, one
    // record) stays readable forever; the header's magic tells them apart.

    const val CHUNKED_HEADER_BYTES = 24
    const val CHUNKED_CHUNK_BYTES = 128 * 1024
    const val MAX_CHUNKED_CHUNK_BYTES = 4 * 1024 * 1024
    private val CHUNKED_MAGIC = byteArrayOf(0x4E, 0x43, 0x53, 0x32) // "NCS2"
    private const val CHUNKED_VERSION = 1

    data class ChunkedHeader(val chunkBytes: Int, val seed: ByteArray)

    /** True when [head] (the file's first bytes) opens with the v2 header. */
    fun isChunked(head: ByteArray): Boolean =
        head.size >= CHUNKED_MAGIC.size && CHUNKED_MAGIC.indices.all { head[it] == CHUNKED_MAGIC[it] }

    /** Parses the v2 header, or null when it is absent or malformed. */
    fun parseChunkedHeader(head: ByteArray): ChunkedHeader? {
        if (!isChunked(head) || head.size < CHUNKED_HEADER_BYTES) return null
        if (head[4].toInt() != CHUNKED_VERSION) return null
        val chunkBytes = ((head[5].toInt() and 0xFF) shl 24) or
            ((head[6].toInt() and 0xFF) shl 16) or
            ((head[7].toInt() and 0xFF) shl 8) or
            (head[8].toInt() and 0xFF)
        if (chunkBytes <= 0 || chunkBytes > MAX_CHUNKED_CHUNK_BYTES) return null
        return ChunkedHeader(chunkBytes, head.copyOfRange(9, 17))
    }

    /**
     * Plaintext prefix length safe to keep when reopening a status video cache
     * file that has no completion marker (`.meta`).
     *
     * The cache file always stores **decrypted plaintext**, never ciphertext:
     * - Format v2 (`chunkBytes != null`): each record is GCM-authenticated
     *   before append, so every complete `chunkBytes` boundary is valid and
     *   only a trailing partial chunk is rolled back.
     * - Format v1 (`chunkBytes == null`): the streaming GCM tag verifier must
     *   observe ciphertext from byte 0 in order, so an unmarked partial or
     *   unverified copy restarts cleanly from 0.
     * - Any copy larger than [totalPlain] cannot be a valid prefix and resets to 0.
     */
    fun healedPlaintextLength(fileLen: Long, totalPlain: Long, chunkBytes: Int?): Long {
        if (fileLen <= 0L || totalPlain <= 0L || fileLen > totalPlain) return 0L
        if (chunkBytes == null || chunkBytes <= 0) return 0L
        if (fileLen == totalPlain) return totalPlain
        val cs = chunkBytes.toLong()
        return (fileLen / cs) * cs
    }

    /**
     * The plaintext length a v2 file of [fileBytes] bytes carries — derived
     * from the record layout (header + full chunks + a possibly short last
     * chunk, each record chunk + 16-byte tag).
     */
    fun chunkedPlainTextBytes(fileBytes: Long, chunkBytes: Int): Long {
        if (fileBytes < CHUNKED_HEADER_BYTES || chunkBytes <= 0) return 0
        val body = fileBytes - CHUNKED_HEADER_BYTES
        // body = (k-1)*(chunk+16) + lastPt + 16 with 0 < lastPt <= chunk.
        val kMinusOne = (body - TAG_BYTES - 1).coerceAtLeast(0) / (chunkBytes + TAG_BYTES)
        val lastPt = body - kMinusOne * (chunkBytes + TAG_BYTES.toLong()) - TAG_BYTES
        if (lastPt <= 0 || lastPt > chunkBytes) return 0
        return kMinusOne * chunkBytes + lastPt
    }

    /** Seals [plaintext] as a v2 blob: header, then one GCM record per chunk. */
    fun sealChunked(key: ByteArray, plaintext: ByteArray): ByteArray? {
        if (key.size != KEY_BYTES) return null
        return try {
            val seed = ByteArray(8).also { random.nextBytes(it) }
            val header = ByteArray(CHUNKED_HEADER_BYTES)
            System.arraycopy(CHUNKED_MAGIC, 0, header, 0, CHUNKED_MAGIC.size)
            header[4] = CHUNKED_VERSION.toByte()
            header[5] = ((CHUNKED_CHUNK_BYTES ushr 24) and 0xFF).toByte()
            header[6] = ((CHUNKED_CHUNK_BYTES ushr 16) and 0xFF).toByte()
            header[7] = ((CHUNKED_CHUNK_BYTES ushr 8) and 0xFF).toByte()
            header[8] = (CHUNKED_CHUNK_BYTES and 0xFF).toByte()
            System.arraycopy(seed, 0, header, 9, seed.size)
            val out = java.io.ByteArrayOutputStream()
            out.write(header)
            var index = 0
            var offset = 0
            while (offset < plaintext.size) {
                val end = minOf(offset + CHUNKED_CHUNK_BYTES, plaintext.size)
                val record = sealChunkRecord(key, seed, index, plaintext, offset, end - offset)
                    ?: return null
                out.write(record)
                offset = end
                index++
            }
            out.toByteArray()
        } catch (_: Exception) { null }
    }

    /**
     * Streams [input] into [output] as a v2 chunked blob using one fixed 128 KiB
     * buffer (zero full-file heap allocation). Output bytes are identical to
     * [sealChunked] for the same plaintext and key.
     */
    fun sealChunkedStream(key: ByteArray, input: java.io.InputStream, output: java.io.OutputStream): Boolean {
        if (key.size != KEY_BYTES) return false
        return try {
            val seed = ByteArray(8).also { random.nextBytes(it) }
            val header = ByteArray(CHUNKED_HEADER_BYTES)
            System.arraycopy(CHUNKED_MAGIC, 0, header, 0, CHUNKED_MAGIC.size)
            header[4] = CHUNKED_VERSION.toByte()
            header[5] = ((CHUNKED_CHUNK_BYTES ushr 24) and 0xFF).toByte()
            header[6] = ((CHUNKED_CHUNK_BYTES ushr 16) and 0xFF).toByte()
            header[7] = ((CHUNKED_CHUNK_BYTES ushr 8) and 0xFF).toByte()
            header[8] = (CHUNKED_CHUNK_BYTES and 0xFF).toByte()
            System.arraycopy(seed, 0, header, 9, seed.size)
            output.write(header)
            val buffer = ByteArray(CHUNKED_CHUNK_BYTES)
            var index = 0
            var eof = false
            while (!eof) {
                var filled = 0
                while (filled < buffer.size) {
                    val read = input.read(buffer, filled, buffer.size - filled)
                    if (read < 0) {
                        eof = true
                        break
                    }
                    if (read > 0) filled += read
                }
                if (filled > 0) {
                    val record = sealChunkRecord(key, seed, index, buffer, 0, filled) ?: return false
                    output.write(record)
                    index++
                }
            }
            output.flush()
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Convenience wrapper for streaming file-to-file v2 sealing; returns [outputFile] on success. */
    fun sealChunkedToFile(key: ByteArray, inputFile: java.io.File, outputFile: java.io.File): java.io.File? {
        if (key.size != KEY_BYTES || !inputFile.isFile) return null
        return try {
            outputFile.parentFile?.mkdirs()
            val ok = inputFile.inputStream().use { input ->
                outputFile.outputStream().use { output ->
                    sealChunkedStream(key, input, output)
                }
            }
            if (!ok) {
                outputFile.delete()
                null
            } else outputFile
        } catch (_: Exception) {
            outputFile.delete()
            null
        }
    }

    /**
     * Opens a whole v2 blob at once — the same result as playing it range by
     * range, for callers that want the bytes in hand (a test, a future
     * thumbnail pass). Null when any record fails its tag.
     */
    fun openChunkedWhole(key: ByteArray, sealed: ByteArray): ByteArray? {
        val header = parseChunkedHeader(sealed) ?: return null
        val out = java.io.ByteArrayOutputStream()
        var index = 0
        var offset = CHUNKED_HEADER_BYTES
        while (offset < sealed.size) {
            val remaining = sealed.size - offset
            val len = if (remaining > header.chunkBytes + TAG_BYTES) header.chunkBytes + TAG_BYTES else remaining
            val record = openChunked(key, header, index, sealed.copyOfRange(offset, offset + len)) ?: return null
            out.write(record)
            offset += len
            index++
        }
        return out.toByteArray()
    }

    /** One v2 record: GCM over the slice, nonce = seed‖BE32(index), AAD binds the index. */
    private fun sealChunkRecord(
        key: ByteArray, seed: ByteArray, index: Int, plaintext: ByteArray, offset: Int, length: Int
    ): ByteArray? = try {
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, chunkNonce(seed, index)))
        cipher.updateAAD(chunkAad(index))
        cipher.doFinal(plaintext, offset, length)
    } catch (_: Exception) { null }

    /**
     * Opens one v2 record — the ciphertext of chunk [index] with its tag —
     * and returns the plaintext, or null when the record fails its tag
     * (corrupt bytes, a reordered chunk, the wrong key).
     */
    fun openChunked(key: ByteArray, header: ChunkedHeader, index: Int, record: ByteArray): ByteArray? {
        if (key.size != KEY_BYTES || index < 0 || record.size <= TAG_BYTES) return null
        return try {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, chunkNonce(header.seed, index)))
            cipher.updateAAD(chunkAad(index))
            cipher.doFinal(record)
        } catch (_: Exception) { null }
    }

    private fun chunkNonce(seed: ByteArray, index: Int): ByteArray =
        seed + byteArrayOf(
            (index ushr 24).toByte(), (index ushr 16).toByte(),
            (index ushr 8).toByte(), index.toByte()
        )

    private fun chunkAad(index: Int): ByteArray =
        "status_media".toByteArray(Charsets.UTF_8) + byteArrayOf(
            (index ushr 24).toByte(), (index ushr 16).toByte(),
            (index ushr 8).toByte(), index.toByte()
        )

    // ── Format v1, streamed (Phase D) ─────────────────────────────────
    //
    // v1 is nonce(12) + one AES-GCM record. GCM's data counter for a 96-bit
    // IV runs nonce‖BE32(2), nonce‖BE32(3), … so any 16-byte block of the
    // record decrypts on its own: a player can open the range it needs
    // without ever holding the whole file. The tag still covers the entire
    // record and is checked when the stream finishes ([MediaTagVerifier]).

    /** The file's first bytes as v1 parameters: null when too short. */
    fun v1Nonce(head: ByteArray): ByteArray? =
        if (head.size >= NONCE_BYTES && !isChunked(head)) head.copyOfRange(0, NONCE_BYTES) else null

    /**
     * Opens [data] — whole 16-byte-aligned blocks of the record's ciphertext
     * starting at [cipherOffset] (offset after the nonce) — as plaintext.
     * The caller slices out the window it asked for.
     */
    fun decryptMediaRange(key: ByteArray, nonce: ByteArray, cipherOffset: Long, data: ByteArray): ByteArray? {
        if (key.size != KEY_BYTES || nonce.size != NONCE_BYTES) return null
        // The start must sit on a block boundary; the length may end mid-block
        // (a file's last bytes are not required to be a multiple of 16).
        if (cipherOffset < 0 || cipherOffset % 16 != 0L || data.isEmpty()) return null
        return try {
            val blockIndex = cipherOffset / 16
            val counter = 2L + blockIndex
            val iv = nonce + byteArrayOf(
                (counter ushr 24).toByte(), (counter ushr 16).toByte(),
                (counter ushr 8).toByte(), counter.toByte()
            )
            val cipher = Cipher.getInstance("AES/CTR/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), javax.crypto.spec.IvParameterSpec(iv))
            cipher.doFinal(data)
        } catch (_: Exception) { null }
    }

    /**
     * Checks a format-v1 record's GCM tag while its ciphertext streams past:
     * feed every ciphertext block in order, then [finish] with the file's
     * last 16 bytes. Catches a truncated or corrupted file the moment the
     * download completes — the plaintext was already safe to play, this only
     * decides whether the cached copy may stay.
     */
    class MediaTagVerifier(private val key: ByteArray, private val nonce: ByteArray) {
        /** H = AES_K(0^128), the GHASH subkey. */
        private val h: ByteArray = aesBlock(key, ByteArray(16))
        private val y = ByteArray(16)
        private var buffered = ByteArray(16)
        private var bufferedLen = 0
        private var totalLen = 0L

        init {
            // GHASH starts with the AAD: "status_media" zero-padded to one block.
            val aad = ByteArray(16)
            System.arraycopy("status_media".toByteArray(Charsets.UTF_8), 0, aad, 0, 12)
            xorInto(y, aad)
            mulH()
        }

        /** Ciphertext bytes in file order (the record after its nonce). */
        fun update(data: ByteArray, offset: Int = 0, length: Int = data.size - offset) {
            var i = offset
            val end = offset + length
            while (i < end) {
                val take = minOf(16 - bufferedLen, end - i)
                System.arraycopy(data, i, buffered, bufferedLen, take)
                bufferedLen += take
                i += take
                if (bufferedLen == 16) {
                    xorInto(y, buffered)
                    mulH()
                    bufferedLen = 0
                }
            }
            totalLen += length
        }

        /** True when the fed ciphertext matches [tag] (the file's last 16 bytes). */
        fun finish(tag: ByteArray): Boolean {
            if (tag.size != 16) return false
            if (bufferedLen > 0) {
                val padded = ByteArray(16)
                System.arraycopy(buffered, 0, padded, 0, bufferedLen) // zero-padded tail
                xorInto(y, padded)
                mulH()
                bufferedLen = 0
            }
            // Final block: len(A) = 96 bits ("status_media"), len(C) in bits.
            val lens = ByteArray(16)
            putBits(lens, 0, 96)
            putBits(lens, 64, totalLen * 8)
            xorInto(y, lens)
            mulH()
            // The tag mask is E_K(J0); for a 96-bit IV, J0 = nonce‖BE32(1).
            val j0 = nonce + byteArrayOf(0, 0, 0, 1)
            xorInto(y, aesBlock(key, j0))
            var ok = true
            for (i in 0 until 16) if (y[i] != tag[i]) ok = false
            return ok
        }

        private fun aesBlock(key: ByteArray, block: ByteArray): ByteArray {
            val c = Cipher.getInstance("AES/ECB/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
            return c.doFinal(block)
        }

        private fun mulH() {
            val r = ByteArray(16)
            var v = h.copyOf()
            for (bit in 0 until 128) {
                if ((y[bit / 8].toInt() shr (7 - (bit % 8))) and 1 == 1) xorInto(r, v)
                val carry = v[15].toInt() and 1 == 1
                // v >>= 1
                for (i in 15 downTo 1) v[i] = (((v[i].toInt() and 0xFF) shr 1) or ((v[i - 1].toInt() and 1) shl 7)).toByte()
                v[0] = ((v[0].toInt() and 0xFF) shr 1).toByte()
                if (carry) v[0] = (v[0].toInt() xor 0xE1).toByte()
            }
            System.arraycopy(r, 0, y, 0, 16)
        }

        private fun xorInto(dst: ByteArray, src: ByteArray) {
            for (i in dst.indices) dst[i] = (dst[i].toInt() xor src[i].toInt()).toByte()
        }

        private fun putBits(dst: ByteArray, atBit: Int, bits: Long) {
            for (i in 0 until 8) {
                val shift = 56 - i * 8
                dst[atBit / 8 + i] = ((bits ushr shift) and 0xFF).toByte()
            }
        }
    }

    private operator fun ByteArray.plus(other: ByteArray): ByteArray {
        val r = ByteArray(size + other.size)
        System.arraycopy(this, 0, r, 0, size)
        System.arraycopy(other, 0, r, size, other.size)
        return r
    }
}
