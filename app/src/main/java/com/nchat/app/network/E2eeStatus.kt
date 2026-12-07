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
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, \"AES\"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.updateAAD(\"status_media\".toByteArray(Charsets.UTF_8))
            nonce + cipher.doFinal(plaintext)
        } catch (_: Exception) { null }
    }

    fun decryptMedia(key: ByteArray, sealed: ByteArray): ByteArray? {
        if (key.size != KEY_BYTES || sealed.size < NONCE_BYTES + TAG_BYTES) return null
        return try {
            val nonce = sealed.copyOfRange(0, NONCE_BYTES)
            val ct = sealed.copyOfRange(NONCE_BYTES, sealed.size)
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, \"AES\"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.updateAAD(\"status_media\".toByteArray(Charsets.UTF_8))
            cipher.doFinal(ct)
        } catch (_: Exception) { null }
    }

    private operator fun ByteArray.plus(other: ByteArray): ByteArray {
        val r = ByteArray(size + other.size)
        System.arraycopy(this, 0, r, 0, size)
        System.arraycopy(other, 0, r, size, other.size)
        return r
    }
}
