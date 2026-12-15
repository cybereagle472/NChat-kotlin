package com.nchat.app.feature.chats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.nchat.app.R
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.data.local.Wallpaper
import com.nchat.app.data.local.WallpaperArt

/**
 * The background of an opened 1:1 or group chat — the owner's own design, not a stock pattern.
 *
 * The default is the low-poly mesh from `nchat-friends` (`LowPolyBackground.tsx`): a faceted
 * triangle field in the app's violet/purple/fuchsia family, drifting so slowly you only notice it
 * when you look, and twinkling one facet at a time. It was drawn there to sit *behind* a live
 * message list and scroll at no cost; this is the same idea in Compose — one Canvas, ~64 triangles,
 * no bitmaps, nothing that competes with the list.
 *
 * The three pictures are the owner's uploads, dressed so they behave in both themes:
 *
 *  * the two paintings are transparent motifs — they get a tinted base of their own, stay at full
 *    strength in Light Mode and drop to a soft presence in Dark Mode so bubbles still lead;
 *  * the floral mosaic is opaque — it is cropped to fill, then veiled (white in light, near-black
 *    in dark) so a dense pattern is a mood, not noise behind text.
 *
 * Nothing here is a photo of a real chat: bubbles are drawn by the app, so the right answer for
 * readability is a scrim, not a smaller picture.
 */
@Composable
fun ChatBackdrop(wallpaper: Wallpaper, modifier: Modifier = Modifier) {
    val dark = NcTheme.isDark
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                when (wallpaper.art) {
                    // The web draws the mesh on a clean sheet, not on a gradient: white in light,
                    // a deep violet-black in dark. Anything tinted behind it changes its character.
                    WallpaperArt.LowPoly -> if (dark) {
                        Brush.verticalGradient(listOf(Color(0xFF0D0918), Color(0xFF120C22)))
                    } else {
                        Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFFBF8FF)))
                    }
                    else -> wallpaper.brush()
                }
            )
    ) {
        when (wallpaper.art) {
            WallpaperArt.LowPoly -> LowPolyMesh(dark = dark)
            WallpaperArt.Birds -> MotifArt(
                res = R.drawable.chat_theme_birds,
                dark = dark,
                alignment = Alignment.BottomEnd
            )
            WallpaperArt.Blossom -> MotifArt(
                res = R.drawable.chat_theme_blossom,
                dark = dark,
                alignment = Alignment.BottomCenter
            )
            WallpaperArt.Flowers -> PatternArt(dark = dark)
            WallpaperArt.Gradient -> Unit
        }
    }
}

/** A painting on a transparent field: full strength in light, a whisper in dark. */
@Composable
private fun MotifArt(res: Int, dark: Boolean, alignment: Alignment) {
    Image(
        painter = painterResource(res),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        alignment = alignment,
        alpha = if (dark) 0.42f else 0.96f,
        modifier = Modifier.fillMaxSize()
    )
    // Top and bottom veils: the header and the composer sit over the picture, and neither may
    // ever be the place where a petal makes a label unreadable.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to (if (dark) Color(0xFF0B0712) else Color.White).copy(alpha = if (dark) 0.55f else 0.45f),
                    0.28f to Color.Transparent,
                    0.78f to Color.Transparent,
                    1f to (if (dark) Color(0xFF0B0712) else Color.White).copy(alpha = if (dark) 0.55f else 0.5f)
                )
            )
    )
}

/** The dense floral mosaic: cropped to fill, veiled so the bubbles stay the subject. */
@Composable
private fun PatternArt(dark: Boolean) {
    Image(
        painter = painterResource(R.drawable.chat_theme_flowers),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alpha = if (dark) 0.72f else 1f,
        modifier = Modifier.fillMaxSize()
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                if (dark) {
                    Brush.verticalGradient(
                        0f to Color(0xFF08050E).copy(alpha = 0.82f),
                        0.45f to Color(0xFF0B0714).copy(alpha = 0.74f),
                        1f to Color(0xFF08050E).copy(alpha = 0.88f)
                    )
                } else {
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.62f),
                        0.45f to Color(0xFFFFFCF8).copy(alpha = 0.5f),
                        1f to Color.White.copy(alpha = 0.66f)
                    )
                }
            )
    )
}

// --------------------------------------------------------------------------------------- low poly

/**
 * The low-poly field, redrawn as the one on nchat-friends rather than "something low-poly".
 *
 * The owner, after 1.0.81: *"yes it's there but not exactly like it was in the nchat-friends"*. The
 * web version is not a mood board — it is a specific construction, and every number here is copied
 * from `src/components/LowPolyBackground.tsx`:
 *
 *  * a **10 × 8** jittered grid, interior points nudged by up to 0.75 of a cell, **edge points not
 *    nudged**, each cell split by a randomly flipped diagonal → 160 facets, not 64;
 *  * the same seeded generator (mulberry32, seed 7), so this is the *same mesh* the website draws,
 *    not a look-alike;
 *  * the web's palette — violet-400/500/600, purple-400/500, fuchsia-400/500 and white;
 *  * base opacity 0.07–0.23 rising to at most 0.4, each facet breathing on its own 6–13 s clock
 *    with a 0–9 s delay, instead of one global sine;
 *  * the 800 × 640 mesh drawn "slice" (cover), oversized to 112% and drifting 55 s at a time, and
 *  * the fade at the bottom (76% → 94%) that keeps the composer on clean, untextured background.
 *
 * The dark version is this app's addition — the same hues, a little stronger, with the white facets
 * replaced by lavender so they read as facets rather than as grey haze on an OLED.
 */
private class Facet(
    val path: Path,
    val color: Color,
    val baseAlpha: Float,
    val peakAlpha: Float,
    val delayMs: Long,
    val durationMs: Long,
    /** Design-space (800 × 640) y of the facet's centre, for the bottom fade. */
    val centroidY: Float
)

@Composable
private fun LowPolyMesh(dark: Boolean) {
    val facets = remember(dark) { buildMesh(dark) }

    /*
     * One clock for the whole mesh, written at most ten times a second.
     *
     * This Canvas used to redraw on *every* frame — an infinite transition driving the slow
     * drift plus a per-frame clock for the twinkle — so behind an open conversation the
     * background re-painted itself 60 to 120 times a second, competing with the message list
     * for the same frame budget and spending battery on motion nobody can see at that speed.
     * Both motions are measured in tens of seconds: a facet takes 6–13 seconds to fade and
     * the drift takes 55 seconds to cross the screen, so one shared tick every 100 ms is
     * visually identical and costs a tenth of the frames.
     *
     * The frame clock is still the source of truth (like the web's SMIL animations), so each
     * facet keeps its own exact period — it is only sampled, not obeyed, on every frame.
     */
    val tick = remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var origin = -1L
        var lastEmitted = -1_000_000L
        while (true) {
            androidx.compose.runtime.withFrameNanos { frame ->
                if (origin < 0) origin = frame
                val elapsedMs = (frame - origin) / 1_000_000L
                if (elapsedMs - lastEmitted >= 100L) {
                    lastEmitted = elapsedMs
                    tick.longValue = elapsedMs
                }
            }
        }
    }

    // The drift, computed from that same tick: 0 → 1 over 55 s, then back — exactly what the
    // old `infiniteRepeatable(tween(55_000), Reverse)` drew, but one state change now drives
    // the whole Canvas instead of two animation loops invalidating it every frame.
    val now = tick.longValue
    val cycle = (now % 110_000L).toFloat() / 55_000f
    val drift = if (cycle <= 1f) cycle else 2f - cycle

    Canvas(modifier = Modifier.fillMaxSize()) {
        val base = maxOf(size.width / MESH_WIDTH, size.height / MESH_HEIGHT) * 1.12f
        val sway = drift * 2f - 1f
        val offsetX = (size.width - MESH_WIDTH * base) / 2f + size.width * 0.016f * sway
        val offsetY = (size.height - MESH_HEIGHT * base) / 2f - size.height * 0.006f * sway

        rotate(0.7f * sway, pivot = center) {
            scale(1f + 0.035f * drift, pivot = center) {
                translate(left = offsetX, top = offsetY) {
                    scale(base, base, pivot = Offset.Zero) {
                        drawFacets(
                            facets = facets,
                            nowMs = now,
                            screenHeight = size.height,
                            originY = offsetY,
                            meshScale = base
                        )
                    }
                }
            }
        }
    }
}

/**
 * One frame: every facet at its own opacity for this millisecond, then the bottom mask applied as a
 * per-facet alpha rather than an off-screen layer — same result, no saveLayer on a scrolling chat.
 */
private fun DrawScope.drawFacets(
    facets: List<Facet>,
    nowMs: Long,
    screenHeight: Float,
    originY: Float,
    meshScale: Float
) {
    for (facet in facets) {
        val phase = ((nowMs + facet.delayMs) % facet.durationMs).toFloat() / facet.durationMs
        val triangle = 1f - kotlin.math.abs(2f * phase - 1f)
        val alpha = facet.baseAlpha + (facet.peakAlpha - facet.baseAlpha) * triangle
        val fade = fadeFor(originY + facet.centroidY * meshScale, screenHeight)
        if (fade <= 0f) continue
        drawPath(facet.path, color = facet.color, alpha = alpha * fade)
    }
}

/** 1 above 76% of the height, easing to 0 at 94% — the web's mask-image, in arithmetic. */
private fun fadeFor(y: Float, spanPx: Float): Float {
    val start = spanPx * 0.76f
    val end = spanPx * 0.94f
    if (y <= start) return 1f
    if (y >= end) return 0f
    val t = (y - start) / (end - start)
    return 1f - t
}

private const val MESH_WIDTH = 800f
private const val MESH_HEIGHT = 640f
private const val COLS = 10
private const val ROWS = 8

/** mulberry32, the web's generator, so seed 7 produces the same field it does. */
private class Mulberry32(seed: Int) {
    private var state = seed
    fun nextFloat(): Float {
        state += 0x6D2B79F5
        var t = state
        t = (t xor (t ushr 15)) * (1 or t)
        t += ((t xor (t ushr 7)) * (61 or t)) xor t
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toFloat() / 4294967296f
    }
}

private fun buildMesh(dark: Boolean): List<Facet> {
    val random = Mulberry32(7)
    val fills = if (dark) DARK_FILLS else LIGHT_FILLS
    val cellW = MESH_WIDTH / COLS
    val cellH = MESH_HEIGHT / ROWS

    // Interior points are jittered; the border stays square, so the mesh covers the screen to
    // its edges without a ragged margin showing through when it drifts.
    val points = Array(ROWS + 1) { row ->
        Array(COLS + 1) { col ->
            val onEdge = row == 0 || row == ROWS || col == 0 || col == COLS
            val jitterX = if (onEdge) 0f else (random.nextFloat() - 0.5f) * cellW * 0.75f
            val jitterY = if (onEdge) 0f else (random.nextFloat() - 0.5f) * cellH * 0.75f
            Offset(col * cellW + jitterX, row * cellH + jitterY)
        }
    }

    val facets = ArrayList<Facet>(COLS * ROWS * 2)
    for (row in 0 until ROWS) {
        for (col in 0 until COLS) {
            val p1 = points[row][col]
            val p2 = points[row][col + 1]
            val p3 = points[row + 1][col]
            val p4 = points[row + 1][col + 1]
            val flip = random.nextFloat() > 0.5f
            val triA = if (flip) listOf(p1, p2, p3) else listOf(p1, p2, p4)
            val triB = if (flip) listOf(p2, p4, p3) else listOf(p1, p4, p3)
            for (tri in listOf(triA, triB)) {
                val fill = fills[(random.nextFloat() * fills.size).toInt().coerceIn(0, fills.size - 1)]
                val base = 0.07f + random.nextFloat() * 0.16f
                val peak = minOf(0.4f, base + 0.16f + random.nextFloat() * 0.12f)
                val delay = (random.nextFloat() * 9f * 1000f).toLong()
                val duration = ((6f + random.nextFloat() * 7f) * 1000f).toLong()
                val path = Path().apply {
                    moveTo(tri[0].x, tri[0].y)
                    lineTo(tri[1].x, tri[1].y)
                    lineTo(tri[2].x, tri[2].y)
                    close()
                }
                val centroidY = (tri[0].y + tri[1].y + tri[2].y) / 3f
                val lift = if (dark) 1.3f else 1f
                facets += Facet(
                    path = path,
                    color = fill,
                    baseAlpha = minOf(0.5f, base * lift),
                    peakAlpha = minOf(0.55f, peak * lift),
                    delayMs = delay,
                    durationMs = duration,
                    centroidY = centroidY
                )
            }
        }
    }
    return facets
}

/** The web's `THEME_FILLS`, in the same order — the same seed walks them the same way. */
private val LIGHT_FILLS = listOf(
    Color(0xFFA78BFA), // violet-400
    Color(0xFF8B5CF6), // violet-500
    Color(0xFF7C3AED), // violet-600
    Color(0xFFC084FC), // purple-400
    Color(0xFFA855F7), // purple-500
    Color(0xFFE879F9), // fuchsia-400
    Color(0xFFD946EF), // fuchsia-500
    Color(0xFFFFFFFF)
)

/** Dark keeps every hue; white becomes lavender, or it would read as grey fog on an OLED. */
private val DARK_FILLS = listOf(
    Color(0xFFA78BFA),
    Color(0xFF8B5CF6),
    Color(0xFF7C3AED),
    Color(0xFFC084FC),
    Color(0xFFA855F7),
    Color(0xFFE879F9),
    Color(0xFFD946EF),
    Color(0xFFDDD6FE)
)
