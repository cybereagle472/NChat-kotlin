package com.nchat.app.network

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray

/**
 * Poll E2EE — per-poll symmetric key encrypts votes.
 *
 * Each poll gets a 32-byte poll key, handed to participants via E2EE
 * envelopes (/e2ee/poll-keys). Each vote (list of option indices) is
 * encrypted with that key via AES-GCM (per-vote random nonce). Server
 * stores ciphertext per voter, cannot see individual votes. Tally is
 * client-side after decrypting all votes.
 *
 * Question/options remain plaintext (they are in chat history), only votes
 * are private. For private polls, option_indices are sent as ciphertext
 * instead of plaintext.
 */
object E2eePoll {
    const val KEY_BYTES = 32
    private const val NONCE_BYTES = 12
    private const val TAG_BYTES = 16
    private const val CIPHER = "AES/GCM/NoPadding"
    private val random = SecureRandom()

    fun newKey(): ByteArray = ByteArray(KEY_BYTES).also { random.nextBytes(it) }

    fun encryptVote(key: ByteArray, optionIndices: List<Int>): String? {
        if (key.size != KEY_BYTES) return null
        try {
            val nonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.updateAAD("poll_vote".toByteArray(Charsets.UTF_8))
            val plain = buildJsonArray { optionIndices.forEach { add(JsonPrimitive(it)) } }.toString().toByteArray(Charsets.UTF_8)
            val ct = cipher.doFinal(plain)
            return encodeBase64(nonce + ct)
        } catch (_: Exception) { return null }
    }

    fun decryptVote(key: ByteArray, sealedB64: String): List<Int>? {
        if (key.size != KEY_BYTES) return null
        val sealed = try { decodeBase64(sealedB64) } catch (_: Exception) { return null } ?: return null
        if (sealed.size < NONCE_BYTES + TAG_BYTES) return null
        try {
            val nonce = sealed.copyOfRange(0, NONCE_BYTES)
            val ct = sealed.copyOfRange(NONCE_BYTES, sealed.size)
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.updateAAD("poll_vote".toByteArray(Charsets.UTF_8))
            val pt = cipher.doFinal(ct)
            val arr = kotlinx.serialization.json.Json.parseToJsonElement(String(pt, Charsets.UTF_8)) as? JsonArray ?: return null
            return arr.map { (it as JsonPrimitive).content.toInt() }
        } catch (_: Exception) { return null }
    }
}
