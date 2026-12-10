package com.nchat.app.network

import org.junit.Assert.*
import org.junit.Test

class E2eeStatusTest {
    @Test
    fun encryptDecryptPayload() {
        val key = E2eeStatus.newKey()
        val payload = E2eeStatus.Payload(caption="Hello status", contentUrl="https://example.test/media/file/a.jpg", textContent="text")
        val sealed = E2eeStatus.encrypt(key, payload)
        assertNotNull(sealed)
        val opened = E2eeStatus.decrypt(key, sealed!!)
        assertEquals(payload.caption, opened?.caption)
        assertEquals(payload.contentUrl, opened?.contentUrl)
        assertEquals(payload.textContent, opened?.textContent)
    }
    @Test
    fun wrongKeyFails() {
        val key = E2eeStatus.newKey()
        val other = E2eeStatus.newKey()
        val payload = E2eeStatus.Payload(caption="secret")
        val sealed = E2eeStatus.encrypt(key, payload)!!
        assertNull(E2eeStatus.decrypt(other, sealed))
    }
    @Test
    fun emptyCaption() {
        val key = E2eeStatus.newKey()
        val payload = E2eeStatus.Payload(caption="")
        val sealed = E2eeStatus.encrypt(key, payload)!!
        val opened = E2eeStatus.decrypt(key, sealed)!!
        assertEquals("", opened?.caption)
    }
    @Test
    fun tamperedCiphertextFails() {
        val key = E2eeStatus.newKey()
        val payload = E2eeStatus.Payload(caption="tamper test")
        val sealed = E2eeStatus.encrypt(key, payload)!!
        val bytes = decodeBase64(sealed)!!
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        val tampered = encodeBase64(bytes)
        assertNull(E2eeStatus.decrypt(key, tampered))
    }
}
