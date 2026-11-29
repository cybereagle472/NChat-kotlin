package com.nchat.app.feature.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Ensures private backend URLs, developer sync diagnostics, and duplicate Account rows
 * never reappear in the user-facing Settings UI.
 */
class SettingsPrivacyGuardTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "app/src/main/java/com/nchat/app/feature/settings/SettingsScreen.kt").isFile }

    @Test
    fun settingsUiNeverExposesBackendServerUrlOrSyncDiagnostics() {
        val screen = File(root, "app/src/main/java/com/nchat/app/feature/settings/SettingsScreen.kt").readText()
        val panes = File(root, "app/src/main/java/com/nchat/app/feature/settings/SettingsPanes.kt").readText()

        assertFalse("Settings footer must not expose backend server URL", screen.contains("Server:"))
        assertFalse("SettingsScreen must not reference serverUrl", screen.contains("serverUrl"))
        assertFalse("SettingsPanes must not reference serverUrl", panes.contains("serverUrl"))
        assertFalse("Sync check must not appear in Settings", screen.contains("Sync check"))
        assertFalse("SyncCheckPane must be removed", panes.contains("SyncCheckPane"))
        assertFalse("Duplicate Account row must not appear in Settings", screen.contains("Profile, username, email"))
        assertTrue("Top profile header must still open Profile", screen.contains("onOpenProfile = { section = SettingsPane.Profile }"))
    }
}
