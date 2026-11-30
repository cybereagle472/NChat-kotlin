package com.nchat.app.data.local

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.nchat.app.core.designsystem.NcTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A conversation background, chosen once and used by every chat.
 *
 * The presets are plain gradients drawn by Compose — no image files, no download, no per-chat
 * storage — with rich dark companion palettes so Dark Mode never blinds the user in any chat.
 */
class WallpaperStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _selection = MutableStateFlow(
        runCatching { prefs.getString(KEY, Wallpaper.Default.id) }.getOrNull()
            ?.takeIf { id -> Wallpaper.entries.any { it.id == id } }
            ?: Wallpaper.Default.id
    )

    /** The chosen preset's id. Collect it anywhere the conversation background is drawn. */
    val selection: StateFlow<String> = _selection.asStateFlow()

    val current: Wallpaper
        get() = Wallpaper.entries.firstOrNull { it.id == _selection.value } ?: Wallpaper.Default

    fun set(id: String) {
        if (Wallpaper.entries.none { it.id == id }) return
        _selection.value = id
        runCatching { prefs.edit().putString(KEY, id).apply() }
    }

    private companion object {
        const val PREFS = "nchat_wallpaper"
        const val KEY = "chat_wallpaper"
    }
}

/**
 * How a wallpaper is painted. [LowPoly] is the faceted mesh the owner designed for nchat-friends
 * and asked to be the default; the three art presets are the pictures he supplied, each with a
 * light and a dark dressing so neither theme looks like an accident.
 */
enum class WallpaperArt { LowPoly, Birds, Blossom, Flowers, Gradient }

/**
 * The wallpapers.
 *
 * [Default] is the low-poly mesh from nchat-friends — the same violet/purple/fuchsia facets behind
 * every opened 1:1 and group chat, at a size and opacity that keeps message text first. It has a
 * light palette and a deep one, so Dark Mode is the same design, not a compromise.
 *
 * The three picture presets are `drawable-nodpi/chat_theme_*`: the two paintings are transparent
 * motifs that sit on a tinted base of their own, the floral mosaic is a full-bleed pattern with a
 * scrim, and each gets its own dark dressing.
 */
enum class Wallpaper(
    val id: String,
    val label: String,
    private val stops: List<Color>,
    private val darkStops: List<Color> = stops,
    val art: WallpaperArt = WallpaperArt.Gradient
) {
    Default("default", "NChat", emptyList(), emptyList(), WallpaperArt.LowPoly),
    Birds(
        "birds",
        "Parrots",
        listOf(Color(0xFFFFFCF3), Color(0xFFFFF6E4), Color(0xFFFDF0DC)),
        listOf(Color(0xFF17111F), Color(0xFF120D18), Color(0xFF0C0812)),
        WallpaperArt.Birds
    ),
    Blossom(
        "blossom",
        "Blossom",
        listOf(Color(0xFFF7FBFF), Color(0xFFEFF4FF), Color(0xFFEDEFFF)),
        listOf(Color(0xFF0C1220), Color(0xFF0A0E1A), Color(0xFF07090F)),
        WallpaperArt.Blossom
    ),
    Flowers(
        "flowers",
        "Meadow",
        listOf(Color(0xFFFFFBF5), Color(0xFFFFF7EE), Color(0xFFFFF3EC)),
        listOf(Color(0xFF0B0712), Color(0xFF09060F), Color(0xFF060409)),
        WallpaperArt.Flowers
    ),
    Violet(
        "violet",
        "Violet",
        listOf(Color(0xFFF3E8FF), Color(0xFFE9D5FF), Color(0xFFDDD6FE)),
        listOf(Color(0xFF140B29), Color(0xFF211042), Color(0xFF1A0D33))
    ),
    Sunset(
        "sunset",
        "Sunset",
        listOf(Color(0xFFFFE4E6), Color(0xFFFFEDD5), Color(0xFFFEF3C7)),
        listOf(Color(0xFF220E1B), Color(0xFF2B1418), Color(0xFF1E1117))
    ),
    Mint(
        "mint",
        "Mint",
        listOf(Color(0xFFDCFCE7), Color(0xFFD1FAE5), Color(0xFFCCFBF1)),
        listOf(Color(0xFF071B17), Color(0xFF0A2721), Color(0xFF071B1C))
    ),
    Sky(
        "sky",
        "Sky",
        listOf(Color(0xFFE0F2FE), Color(0xFFDBEAFE), Color(0xFFE0E7FF)),
        listOf(Color(0xFF071529), Color(0xFF0D203D), Color(0xFF101836))
    ),
    Sand(
        "sand",
        "Sand",
        listOf(Color(0xFFFAF5EB), Color(0xFFF5EDE0), Color(0xFFEDE4D3)),
        listOf(Color(0xFF1A1510), Color(0xFF231C14), Color(0xFF17130E))
    ),
    Midnight(
        "midnight",
        "Midnight",
        listOf(Color(0xFF1E1B4B), Color(0xFF312E81), Color(0xFF1E293B)),
        listOf(Color(0xFF0C0A24), Color(0xFF171342), Color(0xFF0B1021))
    ),
    Graphite(
        "graphite",
        "Graphite",
        listOf(Color(0xFF1F2937), Color(0xFF111827), Color(0xFF0F172A)),
        listOf(Color(0xFF090B10), Color(0xFF0E111A), Color(0xFF06070B))
    );

    /** True when the background is dark in Light Mode (explicit dark presets). */
    val isDark: Boolean get() = this == Midnight || this == Graphite

    /** True when overlays over this wallpaper should use light text. */
    @Composable
    fun isDarkEffective(): Boolean = NcTheme.isDark || isDark

    /** The flat colour field a picture preset is drawn on (and the whole of a gradient preset). */
    @Composable
    fun brush(): Brush = when {
        this == Default -> Brush.linearGradient(NcTheme.extra.bodyGradient)
        NcTheme.isDark -> Brush.linearGradient(darkStops)
        else -> Brush.linearGradient(stops)
    }
}
