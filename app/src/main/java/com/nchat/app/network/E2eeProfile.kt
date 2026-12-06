package com.nchat.app.network

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Profile picture E2EE — per-user symmetric key encrypts the avatar image.
 *
 * Each user has a profile key (32 random bytes, rotated on avatar change).
 * Avatar bytes are encrypted with AES-256-GCM (12-byte nonce, 128-bit tag)
 * using the profile key. The key is handed to contacts via pairwise
 * E2EE envelopes (E2eeClient). Server stores ciphertext blob + envelopes,
 * never plaintext or key.
 *
 * This mirrors Signal's profile key design but uses NChat's existing
 * Double Ratchet for distribution, fitting $0 and preserving privacy gating.
 */
object E2eeProfile {
    const val KEY_BYTES = 32
    private const val NONCE_BYTES = 12
    private const val TAG_BYTES = 16
    private const val CIPHER = "AES/GCM/NoPadding"
    private val random = SecureRandom()

    fun newKey(): ByteArray = ByteArray(KEY_BYTES).also { random.nextBytes(it) }

    /**
     * Encrypts avatar bytes with profile key.
     * Returns nonce (12) || ciphertext+tag. Null on bad key.
     */
    fun encrypt(key: ByteArray, plaintext: ByteArray): ByteArray? {
        if (key.size != KEY_BYTES) return null
        try {
            val nonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.updateAAD("profile".toByteArray(Charsets.UTF_8))
            val ct = cipher.doFinal(plaintext)
            return nonce + ct
        } catch (_: Exception) { return null }
    }

    fun decrypt(key: ByteArray, sealed: ByteArray): ByteArray? {
        if (key.size != KEY_BYTES || sealed.size < NONCE_BYTES + TAG_BYTES) return null
        try {
            val nonce = sealed.copyOfRange(0, NONCE_BYTES)
            val ct = sealed.copyOfRange(NONCE_BYTES, sealed.size)
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.updateAAD("profile".toByteArray(Charsets.UTF_8))
            return cipher.doFinal(ct)
        } catch (_: Exception) { return null }
    }

    /** Whether these bytes look like profile-E2EE ciphertext (nonce+tag minimal). */
    fun isEncrypted(bytes: ByteArray): Boolean = bytes.size >= NONCE_BYTES + TAG_BYTES
}
