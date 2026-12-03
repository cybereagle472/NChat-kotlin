package com.nchat.app.data.repository

import com.nchat.app.core.designsystem.colorSchemeFor
import com.nchat.app.core.designsystem.extraColors
import com.nchat.app.data.local.Wallpaper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearancePreferencesTest {

    @Test
    fun themeModeAndDarkStyleEntriesHaveLabelsAndSubtitles() {
        assertEquals(listOf(ThemeMode.System, ThemeMode.Light, ThemeMode.Dark), ThemeMode.entries)
        ThemeMode.entries.forEach { mode ->
            assertTrue(mode.label.isNotBlank())
            assertTrue(mode.subtitle.isNotBlank())
        }
        assertEquals(listOf(DarkStyle.Aurora, DarkStyle.Amoled), DarkStyle.entries)
        DarkStyle.entries.forEach { style ->
            assertTrue(style.label.isNotBlank())
            assertTrue(style.subtitle.isNotBlank())
        }
    }

    @Test
    fun appearanceSettingsDefaultsToSystemAurora() {
        val defaults = AppearanceSettings()
        assertEquals(ThemeMode.System, defaults.themeMode)
        assertEquals(DarkStyle.Aurora, defaults.darkStyle)

        val amoled = defaults.copy(themeMode = ThemeMode.Dark, darkStyle = DarkStyle.Amoled)
        assertEquals(ThemeMode.Dark, amoled.themeMode)
        assertEquals(DarkStyle.Amoled, amoled.darkStyle)
    }

    @Test
    fun themePalettesDistinguishLightAuroraAndAmoled() {
        val light = extraColors(darkTheme = false, amoled = false)
        val aurora = extraColors(darkTheme = true, amoled = false)
        val amoled = extraColors(darkTheme = true, amoled = true)

        assertNotEquals(light.surfaceElevated, aurora.surfaceElevated)
        assertNotEquals(aurora.surfaceElevated, amoled.surfaceElevated)
        assertNotEquals(light.textPrimary, aurora.textPrimary)

        val lightScheme = colorSchemeFor(darkTheme = false, amoled = false)
        val auroraScheme = colorSchemeFor(darkTheme = true, amoled = false)
        val amoledScheme = colorSchemeFor(darkTheme = true, amoled = true)
        assertNotEquals(lightScheme.background, auroraScheme.background)
        assertNotEquals(auroraScheme.background, amoledScheme.background)
    }

    @Test
    fun wallpapersHaveUniqueIdsAndDarkPresets() {
        val ids = Wallpaper.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals("default", Wallpaper.Default.id)
        assertFalse(Wallpaper.Default.isDark)
        assertTrue(Wallpaper.Midnight.isDark)
        assertTrue(Wallpaper.Graphite.isDark)
    }
}
