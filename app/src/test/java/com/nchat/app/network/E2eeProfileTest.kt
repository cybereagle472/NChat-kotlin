package com.nchat.app.network

import org.junit.Assert.*
import org.junit.Test

class E2eeProfileTest {
    @Test
    fun encryptDecryptRoundTrip() {
        val key = E2eeProfile.newKey()
        val plain = "hello profile avatar bytes with image data".toByteArray(Charsets.UTF_8)
        val sealed = E2eeProfile.encrypt(key, plain)
        assertNotNull(sealed)
        val opened = E2eeProfile.decrypt(key, sealed!!)
        assertArrayEquals(plain, opened)
    }
    @Test
    fun wrongKeyFails() {
        val key = E2eeProfile.newKey()
        val other = E2eeProfile.newKey()
        val plain = "avatar".toByteArray()
        val sealed = E2eeProfile.encrypt(key, plain)!!
        assertNull(E2eeProfile.decrypt(other, sealed))
    }
    @Test
    fun emptyAvatar() {
        val key = E2eeProfile.newKey()
        val plain = ByteArray(0)
        val sealed = E2eeProfile.encrypt(key, plain)!!
        val opened = E2eeProfile.decrypt(key, sealed)!!
        assertArrayEquals(plain, opened)
    }
    @Test
    fun largeAvatar() {
        val key = E2eeProfile.newKey()
        val plain = ByteArray(1024 * 100) { (it * 7).toByte() }
        val sealed = E2eeProfile.encrypt(key, plain)!!
        val opened = E2eeProfile.decrypt(key, sealed)!!
        assertArrayEquals(plain, opened)
    }
}
