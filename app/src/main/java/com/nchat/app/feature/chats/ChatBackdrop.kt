package com.nchat.app.feature.chats

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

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
            .background(wallpaper.brush())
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

private class Facet(val path: Path, val color: Color, val alpha: Float, val delay: Float)

/**
 * One seeded mesh, built once per theme and then only drawn.
 *
 * The paths live in a fixed 1080 × 1920 design space so a frame costs a scale and 64 `drawPath`
 * calls — no allocations, no layout, no bitmap. `remember` keys on [dark] only: rotating the phone
 * reshapes the mesh through the draw-time scale, it does not rebuild it.
 */
@Composable
private fun LowPolyMesh(dark: Boolean) {
    val facets = remember(dark) { buildMesh(dark) }
    val transition = rememberInfiniteTransition(label = "lowpoly")
    val twinkle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(11_000, easing = LinearEasing), RepeatMode.Restart),
        label = "twinkle"
    )
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(55_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "drift"
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        val sway = drift * 2f - 1f
        scale(1f + 0.035f * drift, pivot = center) {
            rotate(0.7f * sway, pivot = center) {
                translate(left = size.width * 0.016f * sway, top = -size.height * 0.006f * sway) {
                    val sx = size.width / MESH_WIDTH
                    val sy = size.height / MESH_HEIGHT
                    scale(sx, sy, pivot = Offset.Zero) {
                        drawFacets(facets, twinkle)
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawFacets(facets: List<Facet>, phase: Float) {
    for (facet in facets) {
        // Each facet breathes on its own clock; the band is narrow on purpose so the field reads as
        // still to the eye while never looking frozen.
        val wave = 0.5f + 0.5f * sin(phase + facet.delay)
        drawPath(facet.path, color = facet.color, alpha = facet.alpha * (0.72f + 0.28f * wave))
    }
}

private const val MESH_WIDTH = 1080f
private const val MESH_HEIGHT = 1920f

/**
 * Deterministic, seeded, and touched up by hand: the same mesh every launch.
 *
 * A `Math.random()` mesh is a lottery — one run a tidy field, the next three triangles in a corner.
 * The seed makes this a design. Points are a jittered grid slightly larger than the screen so the
 * drift never reveals an edge; each cell is split into two triangles, and the palette assignment
 * walks the list in a seeded order so neighbours almost never share a colour.
 */
private fun buildMesh(dark: Boolean): List<Facet> {
    val random = Random(seed = if (dark) 20261130 else 20261129)
    val palette = if (dark) DARK_PALETTE else LIGHT_PALETTE

    val cols = 5
    val rows = 9
    val marginX = 90f
    val marginY = 120f
    val stepX = (MESH_WIDTH + marginX * 2) / (cols - 1)
    val stepY = (MESH_HEIGHT + marginY * 2) / (rows - 1)

    val grid = Array(rows) { row ->
        Array(cols) { col ->
            Offset(
                x = -marginX + col * stepX + (random.nextFloat() - 0.5f) * stepX * 0.42f,
                y = -marginY + row * stepY + (random.nextFloat() - 0.5f) * stepY * 0.42f
            )
        }
    }

    val facets = ArrayList<Facet>((cols - 1) * (rows - 1) * 2)
    var index = 0
    for (row in 0 until rows - 1) {
        for (col in 0 until cols - 1) {
            val a = grid[row][col]
            val b = grid[row][col + 1]
            val c = grid[row + 1][col]
            val d = grid[row + 1][col + 1]
            listOf(
                listOf(a, b, c),
                listOf(b, d, c)
            ).forEach { points ->
                val paint = palette[index % palette.size]
                index++
                val path = Path().apply {
                    moveTo(points[0].x, points[0].y)
                    lineTo(points[1].x, points[1].y)
                    lineTo(points[2].x, points[2].y)
                    close()
                }
                facets += Facet(
                    path = path,
                    color = paint.first,
                    alpha = paint.second,
                    delay = random.nextFloat() * (2f * PI.toFloat())
                )
            }
        }
    }
    return facets
}

/**
 * Light: white facets over a lilac field, with violet and fuchsia at low opacity. The mesh is a
 * texture, not a picture — if it wins against a bubble, it is too strong.
 */
private val LIGHT_PALETTE = listOf(
    Color(0xFFFFFFFF) to 0.52f,
    Color(0xFFA78BFA) to 0.20f,
    Color(0xFFC4B5FD) to 0.26f,
    Color(0xFFE879F9) to 0.10f,
    Color(0xFFFFFFFF) to 0.34f,
    Color(0xFF8B5CF6) to 0.14f,
    Color(0xFFDDD6FE) to 0.30f,
    Color(0xFFF0ABFC) to 0.12f
)

/**
 * Dark: deep indigo and violet facets, a little white so the field has depth rather than reading as
 * a flat black. Alphas are lower than in light mode — on an OLED a bright facet is a glare.
 */
private val DARK_PALETTE = listOf(
    Color(0xFF7C3AED) to 0.20f,
    Color(0xFF1E1B4B) to 0.55f,
    Color(0xFFA855F7) to 0.13f,
    Color(0xFF312E81) to 0.45f,
    Color(0xFFFFFFFF) to 0.045f,
    Color(0xFFC084FC) to 0.10f,
    Color(0xFF4C1D95) to 0.28f,
    Color(0xFFE879F9) to 0.07f
)
