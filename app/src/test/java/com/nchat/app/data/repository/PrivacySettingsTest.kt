package com.nchat.app.data.repository

import com.nchat.app.network.NcJson
import com.nchat.app.network.PrivacySettingsDto
import com.nchat.app.network.SettingsEnvelope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies all six privacy controls (`last_seen`, `profile_photo`, `about`, `status`,
 * `read_receipts`, `online_status`) map cleanly between backend JSON and app state.
 */
class PrivacySettingsTest {

    @Test
    fun defaultsMatchWorkerDefaults() {
        val defaults = PrivacySettings()
        assertEquals(Visibility.Everyone, defaults.lastSeen)
        assertEquals(Visibility.Everyone, defaults.profilePhoto)
        assertEquals(Visibility.Everyone, defaults.about)
        assertEquals(Visibility.Contacts, defaults.status)
        assertTrue(defaults.readReceipts)
        assertTrue(defaults.onlineStatus)
    }

    @Test
    fun decodesAllSixFieldsFromWorkerPayload() {
        val json = """
            {
              "settings": {
                "user_id": "u-1",
                "last_seen_visibility": "contacts",
                "profile_photo_visibility": "nobody",
                "about_visibility": "contacts",
                "status_visibility": "nobody",
                "read_receipts": 0,
                "online_status_enabled": 0
              }
            }
        """.trimIndent()
        val settings = NcJson.format
            .decodeFromString(SettingsEnvelope.serializer(), json)
            .settings!!
            .toPrivacySettings()
        assertEquals(Visibility.Contacts, settings.lastSeen)
        assertEquals(Visibility.Nobody, settings.profilePhoto)
        assertEquals(Visibility.Contacts, settings.about)
        assertEquals(Visibility.Nobody, settings.status)
        assertFalse(settings.readReceipts)
        assertFalse(settings.onlineStatus)
    }

    @Test
    fun unknownWireValuesFallBackToFieldDefaults() {
        val dto = PrivacySettingsDto(
            lastSeenVisibility = "custom",
            profilePhotoVisibility = "",
            aboutVisibility = "friends_only",
            statusVisibility = "unexpected",
            readReceipts = 1,
            onlineStatusEnabled = 1
        )
        val settings = dto.toPrivacySettings()
        assertEquals(Visibility.Everyone, settings.lastSeen)
        assertEquals(Visibility.Everyone, settings.profilePhoto)
        assertEquals(Visibility.Everyone, settings.about)
        assertEquals(Visibility.Contacts, settings.status)
    }

    @Test
    fun visibilityCyclesAndMapsToExactWorkerWireNames() {
        assertEquals(Visibility.Contacts, Visibility.Everyone.next())
        assertEquals(Visibility.Nobody, Visibility.Contacts.next())
        assertEquals(Visibility.Everyone, Visibility.Nobody.next())

        assertEquals("everyone", Visibility.Everyone.wire())
        assertEquals("contacts", Visibility.Contacts.wire())
        assertEquals("nobody", Visibility.Nobody.wire())
    }
}
