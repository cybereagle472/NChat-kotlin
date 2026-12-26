package com.nchat.app.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Palette lifted 1:1 from the nchat-friends Tailwind theme (light) and extended with
 * Obsidian Aurora & AMOLED Black glassmorphism palettes (dark).
 */
internal object NcPalette {
    val Violet500 = Color(0xFF8B5CF6)
    val Purple500 = Color(0xFFA855F7)
    val Fuchsia500 = Color(0xFFD946EF)
    val Violet600 = Color(0xFF7C3AED)
    val Violet700 = Color(0xFF6D28D9)
    val Violet400 = Color(0xFFA78BFA)
    val Violet300 = Color(0xFFC4B5FD)
    val Purple400 = Color(0xFFC084FC)
    val Fuchsia600 = Color(0xFFC026D3)
    val Fuchsia700 = Color(0xFFA21CAF)

    val Violet50 = Color(0xFFF5F3FF)
    val Purple50 = Color(0xFFFAF5FF)
    val Fuchsia50 = Color(0xFFFDF4FF)

    val Slate900 = Color(0xFF0F172A)
    val Slate800 = Color(0xFF1E293B)
    val Slate700 = Color(0xFF334155)
    val Slate600 = Color(0xFF475569)
    val Slate500 = Color(0xFF64748B)
    val Slate400 = Color(0xFF94A3B8)
    val Slate300 = Color(0xFFCBD5E1)
    val Slate200 = Color(0xFFE2E8F0)
    val Slate100 = Color(0xFFF1F5F9)
    val Slate50 = Color(0xFFF8FAFC)

    // Deep obsidian midnight indigo surfaces for Obsidian Aurora dark glassmorphism.
    val Obsidian950 = Color(0xFF070514)
    val Obsidian900 = Color(0xFF110A26)
    val Obsidian850 = Color(0xFF1A0D2E)
    val ObsidianSurface = Color(0xFF181130)
    val ObsidianElevated = Color(0xFF211842)
    val ObsidianInput = Color(0xFF140E29)

    // True pitch-black OLED surfaces for AMOLED glassmorphism.
    val AmoledBlack = Color(0xFF000000)
    val AmoledDeep = Color(0xFF060310)
    val AmoledSurface = Color(0xFF100C1E)
    val AmoledElevated = Color(0xFF17112B)

    val PearlWhite = Color(0xFFF5F3FF)
    val FrostedLilac = Color(0xFFDDD6FE)
    val MutedLavender = Color(0xFFA79DC9)
    val DimLavender = Color(0xFF7B70A1)

    val Green500 = Color(0xFF22C55E)
    val Emerald400 = Color(0xFF34D399)
    val Green300 = Color(0xFF86EFAC)
    val Sky500 = Color(0xFF0EA5E9)
    val Sky400 = Color(0xFF38BDF8)
    val Red500 = Color(0xFFEF4444)
    val Red400 = Color(0xFFF87171)
    val Amber500 = Color(0xFFF59E0B)
}

/**
 * Semantic surfaces and colours that Material 3 does not model: the glass layers,
 * specular glass rims, aurora nebulae, bubble fills and translucent chrome used across NChat.
 */
@Immutable
data class NcExtraColors(
    val isDark: Boolean,
    val brandGradient: List<Color>,
    val bodyGradient: List<Color>,
    val bubbleMineGradient: List<Color>,
    val composerGradient: List<Color>,

    val glassFill: Color,
    val glassBorder: Color,
    val glassSheenTop: Color,
    val glassSheenBottom: Color,
    val glassShadow: Color,
    val rowFill: Color,
    val rowBorder: Color,
    val sectionFill: Color,
    val sectionBorder: Color,
    val surfaceElevated: Color,
    val surfaceMuted: Color,
    val inputBorder: Color,

    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val textMuted: Color,
    val accentText: Color,
    val accentSurface: Color,
    val dangerText: Color,
    val dangerSurface: Color,
    val dangerBorder: Color,

    val online: Color,
    val onlineRing: Color,
    val readTick: Color,
    val typing: Color,

    val bubbleIncoming: Color,
    val bubbleIncomingBorder: Color,
    val bubbleIncomingText: Color,
    val bubbleMeta: Color,
    val bubbleMetaOnGradient: Color,

    val divider: Color,
    val unreadBadgeGradient: List<Color>,
    val auroraOrbPrimary: Color,
    val auroraOrbSecondary: Color,
    val auroraOrbTertiary: Color,
    val auroraAlpha: Float
)

private val NcLightExtraColors = NcExtraColors(
    isDark = false,
    brandGradient = listOf(NcPalette.Violet500, NcPalette.Purple500, NcPalette.Fuchsia500),
    bodyGradient = listOf(NcPalette.Violet50, NcPalette.Purple50, NcPalette.Fuchsia50),
    bubbleMineGradient = listOf(NcPalette.Violet500, NcPalette.Purple500),
    composerGradient = listOf(NcPalette.Purple500, NcPalette.Violet500, NcPalette.Violet600),

    glassFill = Color(0x38FFFFFF),
    glassBorder = Color(0x8CFFFFFF),
    glassSheenTop = Color(0xCCFFFFFF),
    glassSheenBottom = Color(0x66FFFFFF),
    glassShadow = Color(0x2E000000),
    // Opaque row fill for low-end GPU: was 0xB3 (70% translucent) requiring backdrop
    // compositing per row per frame while scrolling. Opaque is 1x overdraw vs 2x.
    // Light glass feel is kept via border/sheens; speed is visible on TECNO KD7.
    rowFill = Color(0xFFFFFFFF),
    rowBorder = Color(0xFFE2E8F0),
    sectionFill = Color(0xCCFFFFFF),
    sectionBorder = Color(0xB3FFFFFF),
    surfaceElevated = Color.White,
    surfaceMuted = Color(0xFFF1F5F9),
    inputBorder = Color(0xFFE5E7EB),

    textPrimary = NcPalette.Slate900,
    textSecondary = NcPalette.Slate700,
    textTertiary = NcPalette.Slate500,
    textMuted = NcPalette.Slate400,
    accentText = NcPalette.Violet600,
    accentSurface = Color(0xFFF3E8FF),
    dangerText = Color(0xFFDC2626),
    dangerSurface = Color(0xFFFEE2E2),
    dangerBorder = Color(0x99FECACA),

    online = NcPalette.Green500,
    onlineRing = NcPalette.Slate50,
    readTick = NcPalette.Green500,
    typing = NcPalette.Violet500,

    bubbleIncoming = Color.White,
    bubbleIncomingBorder = Color(0x80E2E8F0),
    bubbleIncomingText = NcPalette.Slate800,
    bubbleMeta = NcPalette.Slate400,
    bubbleMetaOnGradient = Color(0xB3FFFFFF),

    divider = NcPalette.Slate200,
    unreadBadgeGradient = listOf(NcPalette.Violet500, NcPalette.Purple500, NcPalette.Fuchsia500),
    auroraOrbPrimary = NcPalette.Violet300,
    auroraOrbSecondary = NcPalette.Fuchsia500,
    auroraOrbTertiary = NcPalette.Violet500,
    auroraAlpha = 0.50f
)

private val NcDarkAuroraExtraColors = NcExtraColors(
    isDark = true,
    brandGradient = listOf(NcPalette.Violet700, Color(0xFF7E22CE), NcPalette.Fuchsia700),
    bodyGradient = listOf(NcPalette.Obsidian950, NcPalette.Obsidian900, NcPalette.Obsidian850),
    bubbleMineGradient = listOf(NcPalette.Violet600, Color(0xFF9333EA), NcPalette.Fuchsia600),
    composerGradient = listOf(NcPalette.Violet600, NcPalette.Violet700, Color(0xFF5B21B6)),

    glassFill = Color(0xA6191233),
    glassBorder = Color(0x36DDD6FE),
    glassSheenTop = Color(0x4AE9D5FF),
    glassSheenBottom = Color(0x14A78BFA),
    glassShadow = Color(0x80000000),
    rowFill = Color(0xB8181130),
    rowBorder = Color(0x2EE9D5FF),
    sectionFill = Color(0xC217102D),
    sectionBorder = Color(0x2EE9D5FF),
    surfaceElevated = NcPalette.ObsidianElevated,
    surfaceMuted = NcPalette.ObsidianInput,
    inputBorder = Color(0x38C4B5FD),

    textPrimary = NcPalette.PearlWhite,
    textSecondary = NcPalette.FrostedLilac,
    textTertiary = NcPalette.MutedLavender,
    textMuted = NcPalette.DimLavender,
    accentText = NcPalette.Violet300,
    accentSurface = Color(0x367C3AED),
    dangerText = NcPalette.Red400,
    dangerSurface = Color(0x29EF4444),
    dangerBorder = Color(0x52F87171),

    online = NcPalette.Emerald400,
    onlineRing = NcPalette.Obsidian900,
    readTick = NcPalette.Green500,
    typing = NcPalette.Purple400,

    bubbleIncoming = Color(0xD91F163E),
    bubbleIncomingBorder = Color(0x33C4B5FD),
    bubbleIncomingText = NcPalette.PearlWhite,
    bubbleMeta = NcPalette.MutedLavender,
    bubbleMetaOnGradient = Color(0xD9FFFFFF),

    divider = Color(0x22E9D5FF),
    unreadBadgeGradient = listOf(NcPalette.Violet500, NcPalette.Purple500, NcPalette.Fuchsia500),
    auroraOrbPrimary = NcPalette.Violet600,
    auroraOrbSecondary = NcPalette.Fuchsia600,
    auroraOrbTertiary = Color(0xFF4F46E5),
    auroraAlpha = 0.28f
)

private val NcDarkAmoledExtraColors = NcDarkAuroraExtraColors.copy(
    bodyGradient = listOf(NcPalette.AmoledBlack, NcPalette.AmoledDeep, NcPalette.AmoledBlack),
    glassFill = Color(0xCC0D0919),
    glassBorder = Color(0x40A78BFA),
    glassSheenTop = Color(0x52C4B5FD),
    glassSheenBottom = Color(0x1A8B5CF6),
    rowFill = Color(0xCC0E0A1C),
    rowBorder = Color(0x38A78BFA),
    sectionFill = Color(0xD90C0818),
    sectionBorder = Color(0x38A78BFA),
    surfaceElevated = NcPalette.AmoledElevated,
    surfaceMuted = NcPalette.AmoledSurface,
    onlineRing = NcPalette.AmoledBlack,
    bubbleIncoming = Color(0xEB130E24),
    bubbleIncomingBorder = Color(0x3CA78BFA),
    auroraAlpha = 0.14f
)

internal val NcLightColorScheme: ColorScheme = lightColorScheme(
    primary = NcPalette.Violet500,
    onPrimary = Color.White,
    primaryContainer = NcPalette.Violet50,
    onPrimaryContainer = NcPalette.Violet700,
    secondary = NcPalette.Purple500,
    onSecondary = Color.White,
    secondaryContainer = NcPalette.Purple50,
    onSecondaryContainer = NcPalette.Violet700,
    tertiary = NcPalette.Fuchsia500,
    onTertiary = Color.White,
    background = NcPalette.Violet50,
    onBackground = NcPalette.Slate800,
    surface = Color.White,
    onSurface = NcPalette.Slate800,
    surfaceVariant = NcPalette.Slate100,
    onSurfaceVariant = NcPalette.Slate500,
    outline = NcPalette.Slate300,
    outlineVariant = NcPalette.Slate200,
    error = NcPalette.Red500,
    onError = Color.White,
    scrim = NcPalette.Slate900
)

internal val NcDarkAuroraColorScheme: ColorScheme = darkColorScheme(
    primary = NcPalette.Violet400,
    onPrimary = NcPalette.Obsidian950,
    primaryContainer = Color(0xFF3B1E78),
    onPrimaryContainer = NcPalette.PearlWhite,
    secondary = NcPalette.Purple400,
    onSecondary = NcPalette.Obsidian950,
    secondaryContainer = Color(0xFF4A1D6E),
    onSecondaryContainer = NcPalette.FrostedLilac,
    tertiary = NcPalette.Fuchsia500,
    onTertiary = NcPalette.Obsidian950,
    background = NcPalette.Obsidian950,
    onBackground = NcPalette.PearlWhite,
    surface = NcPalette.ObsidianElevated,
    onSurface = NcPalette.PearlWhite,
    surfaceVariant = NcPalette.ObsidianSurface,
    onSurfaceVariant = NcPalette.MutedLavender,
    outline = Color(0x4DC4B5FD),
    outlineVariant = Color(0x26E9D5FF),
    error = NcPalette.Red400,
    onError = NcPalette.Obsidian950,
    scrim = Color.Black
)

internal val NcDarkAmoledColorScheme: ColorScheme = NcDarkAuroraColorScheme.copy(
    background = NcPalette.AmoledBlack,
    surface = NcPalette.AmoledElevated,
    surfaceVariant = NcPalette.AmoledSurface
)

internal val NcColorScheme: ColorScheme = NcLightColorScheme

internal val LocalNcColors = staticCompositionLocalOf { NcLightExtraColors }

internal fun extraColors(darkTheme: Boolean = false, amoled: Boolean = false): NcExtraColors = when {
    !darkTheme -> NcLightExtraColors
    amoled -> NcDarkAmoledExtraColors
    else -> NcDarkAuroraExtraColors
}

internal fun colorSchemeFor(darkTheme: Boolean, amoled: Boolean): ColorScheme = when {
    !darkTheme -> NcLightColorScheme
    amoled -> NcDarkAmoledColorScheme
    else -> NcDarkAuroraColorScheme
}
