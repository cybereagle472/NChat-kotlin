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
 * The wallpapers, as data rather than images.
 *
 * [Default] follows the active theme's body gradient (Light Violet Glass or Obsidian Aurora / AMOLED).
 * Every other preset also pairs a rich midnight companion gradient when Dark Mode is active.
 */
enum class Wallpaper(
    val id: String,
    val label: String,
    private val stops: List<Color>,
    private val darkStops: List<Color> = stops
) {
    Default("default", "NChat", emptyList(), emptyList()),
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

    /** The brush to paint behind a conversation, adapting cleanly to Dark Mode. */
    @Composable
    fun brush(): Brush = when {
        this == Default -> Brush.linearGradient(NcTheme.extra.bodyGradient)
        NcTheme.isDark -> Brush.linearGradient(darkStops)
        else -> Brush.linearGradient(stops)
    }
}
