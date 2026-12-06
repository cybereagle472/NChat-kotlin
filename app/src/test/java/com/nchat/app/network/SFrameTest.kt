package com.nchat.app.network

import org.junit.Assert.*
import org.junit.Test

class SFrameTest {
    @Test
    fun encryptDecryptFrame() {
        val key = SFrame.newKey()
        val frame = "video frame bytes with h264 data".toByteArray()
        val sealed = SFrame.encrypt(key, 1L, frame)
        assertNotNull(sealed)
        val (counter, opened) = SFrame.decrypt(key, sealed!!)!!
        assertEquals(1L, counter)
        assertArrayEquals(frame, opened)
    }
    @Test
    fun counterIncrements() {
        val key = SFrame.newKey()
        val f1 = SFrame.encrypt(key, 0L, "frame0".toByteArray())!!
        val f2 = SFrame.encrypt(key, 1L, "frame1".toByteArray())!!
        assertNotEquals(encodeBase64(f1), encodeBase64(f2))
        assertEquals(0L, SFrame.decrypt(key, f1)!!.first)
        assertEquals(1L, SFrame.decrypt(key, f2)!!.first)
    }
    @Test
    fun wrongKeyFails() {
        val key = SFrame.newKey()
        val other = SFrame.newKey()
        val frame = "audio".toByteArray()
        val sealed = SFrame.encrypt(key, 5L, frame)!!
        assertNull(SFrame.decrypt(other, sealed))
    }
    @Test
    fun tamperedFails() {
        val key = SFrame.newKey()
        val sealed = SFrame.encrypt(key, 10L, "test".toByteArray())!!
        sealed[sealed.size - 1] = (sealed[sealed.size - 1].toInt() xor 1).toByte()
        assertNull(SFrame.decrypt(key, sealed))
    }
    @Test
    fun isEncryptedCheck() {
        val key = SFrame.newKey()
        val sealed = SFrame.encrypt(key, 1L, "data".toByteArray())!!
        assertTrue(SFrame.isEncrypted(sealed))
        assertFalse(SFrame.isEncrypted("plain".toByteArray()))
    }
}
