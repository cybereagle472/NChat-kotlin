package com.nchat.app.data.repository

import com.nchat.app.data.local.Wallpaper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearancePreferencesTest {

    @Test
    fun themeMode_fromId_handlesKnownUnknownAndBlank() {
        assertEquals(ThemeMode.System, ThemeMode.fromId("system"))
        assertEquals(ThemeMode.Light, ThemeMode.fromId("light"))
        assertEquals(ThemeMode.Dark, ThemeMode.fromId("dark"))
        assertEquals(ThemeMode.System, ThemeMode.fromId(null))
        assertEquals(ThemeMode.System, ThemeMode.fromId(""))
        assertEquals(ThemeMode.System, ThemeMode.fromId("unknown"))
    }

    @Test
    fun darkStyle_fromId_handlesKnownAndFallsBackToAurora() {
        assertEquals(DarkStyle.Aurora, DarkStyle.fromId("aurora"))
        assertEquals(DarkStyle.Amoled, DarkStyle.fromId("amoled"))
        assertEquals(DarkStyle.Aurora, DarkStyle.fromId(null))
        assertEquals(DarkStyle.Aurora, DarkStyle.fromId("neon"))
    }

    @Test
    fun localPreferencesRepository_updatesAppearanceFlow() {
        val repo = LocalPreferencesRepository()
        assertEquals(AppearanceSettings(ThemeMode.System, DarkStyle.Aurora), repo.appearance.value)

        repo.setThemeMode(ThemeMode.Dark)
        assertEquals(ThemeMode.Dark, repo.appearance.value.themeMode)
        assertEquals(DarkStyle.Aurora, repo.appearance.value.darkStyle)

        repo.setDarkStyle(DarkStyle.Amoled)
        assertEquals(AppearanceSettings(ThemeMode.Dark, DarkStyle.Amoled), repo.appearance.value)

        repo.setThemeMode(ThemeMode.Light)
        assertEquals(ThemeMode.Light, repo.appearance.value.themeMode)
        assertEquals(DarkStyle.Amoled, repo.appearance.value.darkStyle)
    }

    @Test
    fun wallpapers_haveUniqueIdsAndDefaultPreset() {
        val ids = Wallpaper.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(Wallpaper.Default.id == "default")
        assertTrue(Wallpaper.Midnight.isDark)
        assertTrue(Wallpaper.Graphite.isDark)
    }
}
