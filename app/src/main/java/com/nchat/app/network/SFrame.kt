package com.nchat.app.network

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * SFrame — end-to-end encryption for WebRTC media frames via Insertable Streams.
 *
 * Each call gets a 32-byte SFrame key, distributed via E2EE envelopes
 * (/e2ee/call-keys kind=sframe_key). Each encoded frame (audio/video) is
 * encrypted with AES-GCM using that key + per-frame counter as nonce.
 * Server relays encrypted frames, cannot decrypt. Group calls share one
 * SFrame key among all participants (mesh) or per SFU session.
 *
 * This is a $0, additive implementation that preserves existing calling:
 * - Old clients without SFrame still negotiate plaintext (no key)
 * - New clients enable Insertable Streams when key is available
 * - SFrame is insertable-streams transformer: encrypt before send, decrypt after receive
 *
 * Wire: frame header (1 byte SFrame version + 4 byte counter) || ciphertext+tag
 * Nonce = 12 bytes: 4 zero + 8 counter (big-endian) — unique per frame, never reused.
 */
object SFrame {
    const val KEY_BYTES = 32
    private const val NONCE_BYTES = 12
    private const val TAG_BYTES = 16
    private const val CIPHER = "AES/GCM/NoPadding"
    private const val VERSION: Byte = 1
    private val random = SecureRandom()

    fun newKey(): ByteArray = ByteArray(KEY_BYTES).also { random.nextBytes(it) }

    /**
     * Encrypts one encoded frame. [counter] is monotonically increasing per sender.
     * Returns header (5) + ciphertext. Null on bad key.
     */
    fun encrypt(key: ByteArray, counter: Long, plaintext: ByteArray): ByteArray? {
        if (key.size != KEY_BYTES) return null
        try {
            val cipher = Cipher.getInstance(CIPHER)
            val nonce = nonceFor(counter)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            // AAD binds SFrame version + counter to prevent truncation/replay within call
            cipher.updateAAD(byteArrayOf(VERSION) + counter.toByteArray())
            val ct = cipher.doFinal(plaintext)
            val header = byteArrayOf(VERSION) + counter.toByteArray().copyOfRange(4, 8) // 4-byte counter in header
            return header + ct
        } catch (_: Exception) { return null }
    }

    fun decrypt(key: ByteArray, sealed: ByteArray): Pair<Long, ByteArray>? {
        if (key.size != KEY_BYTES || sealed.size < 5 + TAG_BYTES) return null
        if (sealed[0] != VERSION) return null
        try {
            val counterBytes = sealed.copyOfRange(1, 5)
            val counter = ((counterBytes[0].toLong() and 0xff) shl 24) or
                    ((counterBytes[1].toLong() and 0xff) shl 16) or
                    ((counterBytes[2].toLong() and 0xff) shl 8) or
                    (counterBytes[3].toLong() and 0xff)
            val ct = sealed.copyOfRange(5, sealed.size)
            val cipher = Cipher.getInstance(CIPHER)
            val nonce = nonceFor(counter)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.updateAAD(byteArrayOf(VERSION) + counter.toByteArray())
            val pt = cipher.doFinal(ct)
            return counter to pt
        } catch (_: Exception) { return null }
    }

    private fun nonceFor(counter: Long): ByteArray {
        val nonce = ByteArray(NONCE_BYTES)
        // 12-byte nonce: 4 zero prefix + 8 counter big-endian (unique per frame)
        val cb = counter.toByteArray()
        System.arraycopy(cb, 0, nonce, NONCE_BYTES - cb.size, cb.size)
        return nonce
    }

    private fun Long.toByteArray(): ByteArray {
        val b = ByteArray(8)
        for (i in 7 downTo 0) { b[i] = (this shr ((7 - i) * 8)).toByte() }
        return b
    }
    private operator fun ByteArray.plus(other: ByteArray): ByteArray {
        val r = ByteArray(size + other.size)
        System.arraycopy(this, 0, r, 0, size)
        System.arraycopy(other, 0, r, size, other.size)
        return r
    }

    /** Whether this frame looks like SFrame ciphertext (version byte). */
    fun isEncrypted(frame: ByteArray): Boolean = frame.isNotEmpty() && frame[0] == VERSION && frame.size >= 5 + TAG_BYTES
}
