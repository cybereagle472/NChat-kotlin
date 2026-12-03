package com.nchat.app.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AccountSecurityHelpersTest {

    @Test
    fun formatsUserAgentLabelsCleanly() {
        assertEquals("Unknown device", formatSessionDevice(null))
        assertEquals("Unknown device", formatSessionDevice("   "))
        assertEquals(
            "NChat (Pixel 8 · Android 14)",
            formatSessionDevice("NChat-Android/1.0.78 (Android 14; Pixel 8)")
        )
        assertEquals("NChat Android", formatSessionDevice("NChat-Android/1.0.78"))
        assertEquals("NChat Android", formatSessionDevice("okhttp/4.12.0"))
        assertEquals("Mozilla/5.0", formatSessionDevice("Mozilla/5.0"))
    }

    @Test
    fun validatesPasswordChangeInputs() {
        assertNotNull(validatePasswordChange("", "newpass1", "newpass1"))
        assertNotNull(validatePasswordChange("oldpass1", "12345", "12345"))
        assertNotNull(validatePasswordChange("oldpass1", "newpass1", "newpass2"))
        assertNotNull(validatePasswordChange("samepass", "samepass", "samepass"))
        assertNull(validatePasswordChange("oldpass1", "newpass1", "newpass1"))
    }
}
