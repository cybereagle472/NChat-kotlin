package com.nchat.app.feature.media.editor

import android.graphics.Bitmap
import android.graphics.ColorMatrix
import androidx.compose.ui.geometry.Rect
import androidx.media3.common.Effect
import androidx.media3.effect.Crop
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.ScaleAndRotateTransformation
import com.google.common.collect.ImmutableList

/**
 * Pure helpers for the video GlEffect pipeline — kept separate for unit-test coverage
 * and to keep VideoEditor.kt readable. WhatsApp parity: crop / rotate / flip / filter /
 * adjust / overlay burn sit on the same Transformer chain, ordered like preview.
 */

// ── NDC crop ───────────────────────────────────────────────────────────────

/**
 * Normalized crop rect (0..1, top-left origin) → Media3 Crop NDC (-1..1, y-up).
 * Full frame (0,0,1,1) maps to (-1,1,-1,1) which is a no-op.
 */
data class NdcCrop(val left: Float, val right: Float, val bottom: Float, val top: Float)

fun rectToNdcCrop(rect: Rect): NdcCrop {
    val r = rect.clamped()
    val leftNdc = r.left * 2f - 1f
    val rightNdc = r.right * 2f - 1f
    // y-up: top (0) → +1, bottom (1) → -1
    val topNdc = 1f - r.top * 2f
    val bottomNdc = 1f - r.bottom * 2f
    return NdcCrop(leftNdc, rightNdc, bottomNdc, topNdc)
}

fun ndcCropIsNoOp(ndc: NdcCrop, eps: Float = 1e-4f): Boolean =
    kotlin.math.abs(ndc.left - (-1f)) < eps &&
        kotlin.math.abs(ndc.right - 1f) < eps &&
        kotlin.math.abs(ndc.bottom - (-1f)) < eps &&
        kotlin.math.abs(ndc.top - 1f) < eps

/** Builds a Media3 [Crop] or null for a full-frame rect (no-op). */
fun rectToCropEffect(rect: Rect): Crop? {
    val ndc = rectToNdcCrop(rect)
    if (ndcCropIsNoOp(ndc)) return null
    return Crop(ndc.left, ndc.right, ndc.bottom, ndc.top)
}

// ── Android ColorMatrix (4x5, 20 floats, 0-255 offsets) → Media3 RgbMatrix (4x4, 16 floats, column-major, 0-1) ──

fun androidMatrixToGlMatrix(m20: FloatArray): FloatArray {
    require(m20.size == 20) { "android ColorMatrix must be 20 floats, got ${m20.size}" }
    val out = FloatArray(16)
    // col 0 — R input
    out[0] = m20[0]; out[1] = m20[5]; out[2] = m20[10]; out[3] = 0f
    // col 1 — G input
    out[4] = m20[1]; out[5] = m20[6]; out[6] = m20[11]; out[7] = 0f
    // col 2 — B input
    out[8] = m20[2]; out[9] = m20[7]; out[10] = m20[12]; out[11] = 0f
    // col 3 — offsets (translation when w=1). Android offsets 0..255 → normalized 0..1.
    out[12] = m20[4] / 255f
    out[13] = m20[9] / 255f
    out[14] = m20[14] / 255f
    // alpha stays opaque; m20[15..19] define alpha row, but video is opaque so keep 1.
    out[15] = 1f
    return out
}

/**
 * Builds the combined filter+adjust matrix for video, reusing the same
 * [ColorFilters] math as the photo pipeline so WhatsApp parity holds
 * (photo ColorMatrix vs video RgbMatrix look identical). Returns a 16-float
 * column-major matrix ready for [RgbMatrix].
 */
fun buildVideoColorMatrix(
    filter: ColorFilters.Preset,
    filterStrength: Float,
    brightness: Float,
    contrast: Float,
    saturation: Float,
): FloatArray {
    // reuse photo math: adjust then filter lerp
    val adjust = ColorFilters.adjustMatrix(brightness, contrast, saturation)
    val filterMat = ColorFilters.matrix(filter, filterStrength)
    // combine: adjust ∘ filter — same order as PhotoEditor.filteredPreview
    val combined = ColorMatrix(adjust.array).apply { preConcat(filterMat) }
    return androidMatrixToGlMatrix(combined.array)
}

fun isIdentityGlMatrix(m16: FloatArray, eps: Float = 1e-3f): Boolean {
    require(m16.size == 16)
    val identity = floatArrayOf(
        1f,0f,0f,0f,
        0f,1f,0f,0f,
        0f,0f,1f,0f,
        0f,0f,0f,1f
    )
    for (i in 0 until 16) if (kotlin.math.abs(m16[i] - identity[i]) > eps) return false
    return true
}

// ── Rotation / flip ───────────────────────────────────────────────────────

fun rotationDegrees(steps: Int): Float = ((steps % 4 + 4) % 4) * 90f

fun buildScaleAndRotateEffect(steps: Int, flipH: Boolean): ScaleAndRotateTransformation? {
    val rot = rotationDegrees(steps)
    val scaleX = if (flipH) -1f else 1f
    if (rot == 0f && scaleX == 1f) return null
    return ScaleAndRotateTransformation.Builder()
        .setRotationDegrees(rot)
        .setScale(scaleX, 1f)
        .build()
}

// ── Overlay bitmap ───────────────────────────────────────────────────────

/**
 * Renders the editor [overlays] onto a transparent bitmap sized to the
 * video frame (width×height). The bitmap is then fed to [BitmapOverlay] as a
 * single full-frame static overlay — far simpler than per-overlay TextureOverlays
 * and exactly what WhatsApp does (burn draw/text/emoji into the encoded frames).
 */
fun createVideoOverlayBitmap(videoWidth: Int, videoHeight: Int, overlays: List<Overlay>): Bitmap? {
    if (overlays.isEmpty()) return null
    val w = videoWidth.coerceIn(16, 4096)
    val h = videoHeight.coerceIn(16, 4096)
    val transparent = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    // Clear is already transparent (0).
    val composited = OverlayCompositor.composite(transparent, overlays)
    // OverlayCompositor.composite copies base if overlays empty, but we already handled.
    // It will render doodle/text/emoji using the same sizing math as PhotoEditor,
    // so preview and export match.
    return composited
}

/**
 * Single full-frame [OverlayEffect] from a pre-rendered overlay bitmap.
 * Uses the default centered placement — the bitmap was already sized to the
 * video frame via [createVideoOverlayBitmap], so default scale/anchor map
 * 1:1. On media3 1.3.1 the no-args overload is the only one available; on
 * newer media3 the explicit StaticOverlaySettings would be equivalent.
 */
fun bitmapToOverlayEffect(overlayBitmap: Bitmap): OverlayEffect {
    // media3 1.3.1 only has the (Bitmap) overload; the (Bitmap, StaticOverlaySettings)
    // overload appeared later. We intentionally use the older one for compatibility.
    @Suppress("DEPRECATION")
    val overlay = BitmapOverlay.createStaticBitmapOverlay(overlayBitmap)
    return OverlayEffect(ImmutableList.of(overlay))
}

// ── Assemble full video effect chain ────────────────────────────────────

/**
 * Builds the ordered video [Effect] list for the Transformer export.
 * Order: Crop → Scale/Rotate/Flip → Presentation (downscale/HD) → Color → Overlay.
 * Matches preview compositing order and WhatsApp's pipeline.
 */
fun buildVideoEffects(
    cropRect: Rect,
    rotationSteps: Int,
    flipH: Boolean,
    hd: Boolean,
    filter: ColorFilters.Preset,
    filterStrength: Float,
    brightness: Float,
    contrast: Float,
    saturation: Float,
    overlays: List<Overlay>,
    videoWidth: Int,
    videoHeight: Int,
): List<Effect> {
    val effects = mutableListOf<Effect>()

    rectToCropEffect(cropRect)?.let { effects.add(it) }

    buildScaleAndRotateEffect(rotationSteps, flipH)?.let { effects.add(it) }

    // Presentation: normalize output height — HD 1080, else 720.
    // Only add when needed (crop/rotate/HD/color/overlay) to avoid needless transcode;
    // caller already gates needTransform, so here we attach when the chain is non-trivial.
    // Keep height choice stable with existing behavior.
    val targetHeight = if (hd) 1080 else 720
    // Add presentation when any visual transform is active, or when HD wants to keep 1080.
    // Without it Transformer would keep original height which is fine, but WhatsApp always
    // re-encodes to the HD ladder; we mirror that only when the user requested a visual edit.
    val needsPresentation = cropRect != Rect(0f, 0f, 1f, 1f) ||
        rotationSteps % 4 != 0 || flipH || hd ||
        filter != ColorFilters.Preset.Original || brightness != 0f || contrast != 1f || saturation != 1f ||
        overlays.isNotEmpty()
    if (needsPresentation) {
        effects.add(Presentation.createForHeight(targetHeight))
    }

    val colorM = buildVideoColorMatrix(filter, filterStrength, brightness, contrast, saturation)
    if (!isIdentityGlMatrix(colorM)) {
        val rgbMatrix = object : RgbMatrix {
            override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray = colorM
            override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
        }
        effects.add(rgbMatrix)
    }

    if (overlays.isNotEmpty() && videoWidth > 0 && videoHeight > 0) {
        createVideoOverlayBitmap(videoWidth, videoHeight, overlays)?.let { bmp ->
            effects.add(bitmapToOverlayEffect(bmp))
        }
    }

    return effects
}
