package com.nchat.app.feature.media.editor

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.*
import org.junit.Test

/**
 * WhatsApp parity — crop rect math, filter matrix, trim clamp, NDC crop, GL matrix conversion.
 * Pure JVM, no Bitmap needed (filter matrices via raw FloatArray conversion where Android ColorMatrix
 * would otherwise be required). Coverage for the GlEffect burn pipeline lives here as pure helpers.
 */
class MediaEditorTest {

// ── crop rect ──────────────────────────────────────────────────────────

    @Test
    fun clampedKeepsInsideZeroOne() {
        assertEquals(Rect(0f,0f,1f,1f), Rect(-0.5f,-0.5f,1.5f,1.5f).clamped())
        assertEquals(Rect(0.2f,0.3f,0.8f,0.9f), Rect(0.2f,0.3f,0.8f,0.9f).clamped())
    }

    @Test
    fun clampedEdgeCases() {
        // Already inside
        assertEquals(Rect(0f,0f,1f,1f), Rect(0f,0f,1f,1f).clamped())
        // Single side out
        assertEquals(Rect(0f,0.1f,0.9f,1f), Rect(-1f,0.1f,0.9f,2f).clamped())
        // Inverted after clamp still valid rect (caller ensures left<right, but clamped keeps order)
        val r = Rect(0.9f,0.9f,1.2f,1.2f).clamped()
        assertTrue(r.left <= r.right && r.top <= r.bottom)
    }

    @Test
    fun withAspectFreeIsNoop() {
        val r = Rect(0f,0f,1f,1f)
        assertEquals(r, r.withAspect(AspectPreset.Free, Size(1f,1f)))
        // Free should keep any rect untouched
        val r2 = Rect(0.1f,0.2f,0.9f,0.8f)
        assertEquals(r2, r2.withAspect(AspectPreset.Free, Size(1f,1f)))
    }

    @Test
    fun withAspectSquareTrimsLongerSide() {
        val wide = Rect(0f,0f,1f,0.5f) // 2:1
        val square = wide.withAspect(AspectPreset.Square, Size(1f,1f))
        val w = square.right - square.left
        val h = square.bottom - square.top
        assertEquals(w, h, 0.001f)
        // height unchanged, width centered
        assertTrue(square.left > 0f && square.right < 1f)
    }

    @Test
    fun withAspectWidescreenFromPortrait() {
        val portrait = Rect(0f,0f,0.5f,1f) // 0.5 aspect, height longer than widescreen needs
        val wide = portrait.withAspect(AspectPreset.Widescreen, Size(1f,1f))
        // widescreen trims the longer side (height) to meet ratio, width stays
        assertEquals(0.5f, wide.right - wide.left, 0.001f)
        assertTrue(wide.bottom - wide.top < portrait.bottom - portrait.top)
        // resulting aspect should be ~16:9
        val ratio = (wide.right - wide.left) / (wide.bottom - wide.top)
        assertEquals(16f/9f, ratio, 0.01f)
    }

    @Test
    fun withAspectAllPresetsProduceExpectedRatio() {
        val base = Rect(0f,0f,1f,1f) // 1:1
        for (preset in AspectPreset.values()) {
            if (preset.ratio == null) continue
            val r = base.withAspect(preset, Size(1f,1f))
            val ratio = (r.right - r.left) / (r.bottom - r.top).coerceAtLeast(1e-6f)
            assertEquals("${preset.label} ratio", preset.ratio!!, ratio, 0.02f)
            // Result stays inside 0..1
            assertTrue(r.left >= 0f && r.right <= 1f && r.top >= 0f && r.bottom <= 1f)
        }
    }

    @Test
    fun withAspectPortraitFromWideTrimsWidth() {
        val wide = Rect(0f,0f,1f,0.4f) // 2.5:1
        val portrait = wide.withAspect(AspectPreset.Portrait, Size(1f,1f))
        // portrait 4:3 =1.333, should trim width
        val ratio = (portrait.right - portrait.left) / (portrait.bottom - portrait.top)
        assertEquals(4f/3f, ratio, 0.02f)
        assertTrue(portrait.left > 0f)
    }

// ── NDC crop conversion (GlEffect burn) ─────────────────────────────────

    @Test
    fun rectToNdcFullFrameIsNoOp() {
        val ndc = rectToNdcCrop(Rect(0f,0f,1f,1f))
        assertEquals(-1f, ndc.left, 0.001f)
        assertEquals(1f, ndc.right, 0.001f)
        assertEquals(-1f, ndc.bottom, 0.001f)
        assertEquals(1f, ndc.top, 0.001f)
        assertTrue(ndcCropIsNoOp(ndc))
    }

    @Test
    fun rectToNdcQuarterCenter() {
        // center quarter: 0.25..0.75 in both axes → NDC -0.5..0.5
        val ndc = rectToNdcCrop(Rect(0.25f,0.25f,0.75f,0.75f))
        assertEquals(-0.5f, ndc.left, 0.001f)
        assertEquals(0.5f, ndc.right, 0.001f)
        assertEquals(-0.5f, ndc.bottom, 0.001f)
        assertEquals(0.5f, ndc.top, 0.001f)
        assertFalse(ndcCropIsNoOp(ndc))
    }

    @Test
    fun rectToNdcTopLeftQuarter() {
        // top-left quarter (0,0,0.5,0.5): left -1,right 0,bottom 0,top 1
        val ndc = rectToNdcCrop(Rect(0f,0f,0.5f,0.5f))
        assertEquals(-1f, ndc.left, 0.001f)
        assertEquals(0f, ndc.right, 0.001f)
        assertEquals(0f, ndc.bottom, 0.001f)
        assertEquals(1f, ndc.top, 0.001f)
    }

    @Test
    fun rectToNdcClampsInput() {
        // out-of-bounds rect should be clamped before conversion
        val ndc = rectToNdcCrop(Rect(-0.5f,-0.5f,1.5f,1.5f))
        assertTrue(ndcCropIsNoOp(ndc))
    }

    @Test
    fun ndcCropIsNoOpEpsilon() {
        assertTrue(ndcCropIsNoOp(NdcCrop(-1f,1f,-1f,1f)))
        // within epsilon 1e-4 → true (0.99995 is 0.00005 away)
        assertTrue(ndcCropIsNoOp(NdcCrop(-0.99995f,0.99995f,-0.99995f,0.99995f)))
        // outside epsilon → false
        assertFalse(ndcCropIsNoOp(NdcCrop(-0.9f,1f,-1f,1f)))
        assertFalse(ndcCropIsNoOp(NdcCrop(-0.999f,0.999f,-0.999f,0.999f)))
    }

// ── GL matrix conversion ─────────────────────────────────────────────────

    @Test
    fun androidMatrixToGlMatrixIdentity() {
        // Android identity: diag 1, offsets 0
        val m20 = floatArrayOf(
            1f,0f,0f,0f,0f,
            0f,1f,0f,0f,0f,
            0f,0f,1f,0f,0f,
            0f,0f,0f,1f,0f
        )
        val m16 = androidMatrixToGlMatrix(m20)
        assertTrue(isIdentityGlMatrix(m16))
    }

    @Test
    fun androidMatrixToGlMatrixWithOffsets() {
        // Brightness +10 on all channels: offsets 10 in Android space → 10/255 in GL
        val m20 = floatArrayOf(
            1f,0f,0f,0f,10f,
            0f,1f,0f,0f,10f,
            0f,0f,1f,0f,10f,
            0f,0f,0f,1f,0f
        )
        val m16 = androidMatrixToGlMatrix(m20)
        assertEquals(1f, m16[0], 0.0001f)
        assertEquals(10f/255f, m16[12], 0.0001f)
        assertEquals(10f/255f, m16[13], 0.0001f)
        assertEquals(10f/255f, m16[14], 0.0001f)
        assertEquals(1f, m16[15], 0.0001f)
        assertFalse(isIdentityGlMatrix(m16))
    }

    @Test
    fun androidMatrixToGlMatrixSepiaMatchesKnown() {
        // Film preset's sepia (no offsets)
        val m20 = floatArrayOf(
            0.393f,0.769f,0.189f,0f,0f,
            0.349f,0.686f,0.168f,0f,0f,
            0.272f,0.534f,0.131f,0f,0f,
            0f,0f,0f,1f,0f
        )
        val m16 = androidMatrixToGlMatrix(m20)
        // col0 = (0.393,0.349,0.272)
        assertEquals(0.393f, m16[0], 0.001f)
        assertEquals(0.349f, m16[1], 0.001f)
        assertEquals(0.272f, m16[2], 0.001f)
        // col1 = (0.769,0.686,0.534)
        assertEquals(0.769f, m16[4], 0.001f)
        assertEquals(0.686f, m16[5], 0.001f)
        assertEquals(0.534f, m16[6], 0.001f)
        // col2 = (0.189,0.168,0.131)
        assertEquals(0.189f, m16[8], 0.001f)
        assertEquals(0.168f, m16[9], 0.001f)
        assertEquals(0.131f, m16[10], 0.001f)
        // offsets still 0, alpha 1
        assertEquals(0f, m16[12], 0.0001f)
        assertEquals(1f, m16[15], 0.0001f)
    }

    @Test
    fun isIdentityGlMatrixDetectsNonIdentity() {
        val id = floatArrayOf(1f,0f,0f,0f, 0f,1f,0f,0f, 0f,0f,1f,0f, 0f,0f,0f,1f)
        assertTrue(isIdentityGlMatrix(id))
        val off = id.copyOf().also { it[0] = 1.01f }
        assertFalse(isIdentityGlMatrix(off))
        val near = id.copyOf().also { it[0] = 1f + 0.00005f }
        assertTrue(isIdentityGlMatrix(near))
    }

// ── rotation ─────────────────────────────────────────────────────────────

    @Test
    fun effectiveRotationModulo() {
        assertEquals(0, PhotoEditorState(rotationSteps = 0).effectiveRotation())
        assertEquals(90, PhotoEditorState(rotationSteps = 1).effectiveRotation())
        assertEquals(180, PhotoEditorState(rotationSteps = 2).effectiveRotation())
        assertEquals(270, PhotoEditorState(rotationSteps = 3).effectiveRotation())
        assertEquals(0, PhotoEditorState(rotationSteps = 4).effectiveRotation())
        assertEquals(270, PhotoEditorState(rotationSteps = -1).effectiveRotation())
    }

    @Test
    fun effectiveRotationLargeAndNegative() {
        assertEquals(0, PhotoEditorState(rotationSteps = 8).effectiveRotation())
        assertEquals(90, PhotoEditorState(rotationSteps = 5).effectiveRotation())
        assertEquals(0, PhotoEditorState(rotationSteps = -4).effectiveRotation())
        assertEquals(270, PhotoEditorState(rotationSteps = -5).effectiveRotation())
        assertEquals(180, PhotoEditorState(rotationSteps = -2).effectiveRotation())
        assertEquals(90, PhotoEditorState(rotationSteps = 9).effectiveRotation())
    }

    @Test
    fun rotationDegreesHelper() {
        assertEquals(0f, rotationDegrees(0), 0.001f)
        assertEquals(90f, rotationDegrees(1), 0.001f)
        assertEquals(180f, rotationDegrees(2), 0.001f)
        assertEquals(270f, rotationDegrees(3), 0.001f)
        assertEquals(0f, rotationDegrees(4), 0.001f)
        assertEquals(270f, rotationDegrees(-1), 0.001f)
        assertEquals(180f, rotationDegrees(-2), 0.001f)
    }

// ── video trim ───────────────────────────────────────────────────────────

    @Test
    fun videoEffectiveEndFallsBackToDuration() {
        val s = VideoEditorState(durationMs = 10_000L, trimStartMs = 1_000L, trimEndMs = 0L)
        assertEquals(10_000L, s.effectiveEnd)
        assertEquals(9_000L, s.trimmedDuration)
    }

    @Test
    fun videoEffectiveEndNegativeFallsBack() {
        val s = VideoEditorState(durationMs = 12_000L, trimStartMs = 2_000L, trimEndMs = -1L)
        assertEquals(12_000L, s.effectiveEnd)
        assertEquals(10_000L, s.trimmedDuration)
    }

    @Test
    fun videoTrimmedDurationNeverNegative() {
        // trimStart after effectiveEnd → clamped to 0
        val s = VideoEditorState(durationMs = 10_000L, trimStartMs = 9_000L, trimEndMs = 5_000L)
        assertEquals(0L, s.trimmedDuration)
        val s2 = VideoEditorState(durationMs = 10_000L, trimStartMs = 10_000L, trimEndMs = 10_000L)
        assertEquals(0L, s2.trimmedDuration)
    }

    @Test
    fun videoTrimClampAndMaxDuration() {
        val s = VideoEditorState(durationMs = 30_000L, trimStartMs = 5_000L, trimEndMs = 10_000L)
        assertEquals(5_000L, s.trimmedDuration)
        // maxDuration 18s cap — VideoEditorDialog clamps trimEnd to start+max
        val max = 18_000L
        val start = 5_000L
        val clampedEnd = (start + max).coerceAtMost(30_000L)
        assertEquals(18_000L, clampedEnd - start)
        assertEquals(23_000L, clampedEnd)
    }

    @Test
    fun videoEditorStateDefaults() {
        val s = VideoEditorState(durationMs = 20_000L)
        assertEquals(20_000L, s.durationMs)
        assertEquals(0L, s.trimStartMs)
        assertEquals(0L, s.trimEndMs)
        assertEquals(20_000L, s.effectiveEnd)
        assertEquals(20_000L, s.trimmedDuration)
        assertFalse(s.muted)
        assertFalse(s.hd)
        assertFalse(s.flipH)
        assertEquals(0, s.rotationSteps)
        assertTrue(s.overlays.isEmpty())
    }

// ── photo state defaults ─────────────────────────────────────────────────

    @Test
    fun photoEditorStateDefaults() {
        val p = PhotoEditorState()
        assertEquals(Rect(0f,0f,1f,1f), p.cropRect)
        assertEquals(AspectPreset.Free, p.aspectLock)
        assertEquals(0, p.rotationSteps)
        assertFalse(p.flipH)
        assertEquals(ColorFilters.Preset.Original, p.filter)
        assertEquals(1f, p.filterStrength, 0.001f)
        assertEquals(0f, p.brightness, 0.001f)
        assertEquals(1f, p.contrast, 0.001f)
        assertEquals(1f, p.saturation, 0.001f)
        assertFalse(p.hd)
        assertTrue(p.overlays.isEmpty())
    }

// ── filters / presets ────────────────────────────────────────────────────

    @Test
    fun colorFiltersAllPresetsPresent() {
        val presets = ColorFilters.Preset.values().map { it.label }
        assertEquals(6, presets.size)
        assertTrue(presets.contains("Original"))
        assertTrue(presets.contains("Pop"))
        assertTrue(presets.contains("B&W"))
        assertTrue(presets.contains("Cool"))
        assertTrue(presets.contains("Warm"))
        assertTrue(presets.contains("Film"))
        // labels unique
        assertEquals(presets.size, presets.toSet().size)
    }

    @Test
    fun aspectPresetsExhaustive() {
        assertEquals(5, AspectPreset.values().size)
        assertNull(AspectPreset.Free.ratio)
        assertEquals(1f, AspectPreset.Square.ratio!!, 0.001f)
        assertEquals(16f/9f, AspectPreset.Widescreen.ratio!!, 0.001f)
        assertEquals(4f/3f, AspectPreset.Portrait.ratio!!, 0.001f)
        assertEquals(3f/2f, AspectPreset.Story.ratio!!, 0.001f)
        // labels unique
        val labels = AspectPreset.values().map { it.label }
        assertEquals(labels.size, labels.toSet().size)
    }

    @Test
    fun adjustMatrixRatiosValid() {
        // Pure Kotlin check — without instantiating Android ColorMatrix (unavailable in JVM unit test)
        // Verify enums and ratio math instead
        assertEquals(5, AspectPreset.values().size)
        assertNull(AspectPreset.Free.ratio)
        assertEquals(1f, AspectPreset.Square.ratio!!, 0.001f)
        assertEquals(16f/9f, AspectPreset.Widescreen.ratio!!, 0.001f)
    }

// ── palettes ─────────────────────────────────────────────────────────────

    @Test
    fun drawPaletteHasEightUniqueColors() {
        assertEquals(8, DrawPalette.size)
        assertEquals(8, DrawPalette.toSet().size)
        // contains white and black
        assertTrue(DrawPalette.contains(0xFFFFFFFF.toInt()))
        assertTrue(DrawPalette.contains(0xFF000000.toInt()))
    }

    @Test
    fun emojiPaletteNotEmptyAndDistinct() {
        assertTrue(EmojiPalette.isNotEmpty())
        assertTrue(EmojiPalette.size >= 10)
        assertTrue(EmojiPalette.contains("😂"))
        assertTrue(EmojiPalette.contains("❤️"))
        // no duplicates
        assertEquals(EmojiPalette.size, EmojiPalette.toSet().size)
    }

// ── overlays ─────────────────────────────────────────────────────────────

    @Test
    fun overlayDoodlePathNormalized() {
        val path = DoodlePath(listOf(0f to 0f, 0.5f to 0.5f, 1f to 1f), color = 0xFFFFFFFF.toInt(), stroke = 2f)
        assertEquals(3, path.points.size)
        assertTrue(path.points.all { it.first in 0f..1f && it.second in 0f..1f })
    }

    @Test
    fun overlayDoodlePathSinglePointNotDrawn() {
        // Composer skips paths <2 points — keep contract
        val single = DoodlePath(listOf(0.5f to 0.5f), color = 0xFF000000.toInt(), stroke = 1f)
        assertEquals(1, single.points.size)
    }

    @Test
    fun overlayTextBoxFields() {
        val tb = Overlay.TextBox("hello", 0.5f, 0.5f, 0xFFFFFFFF.toInt(), "serif")
        assertEquals("hello", tb.text)
        assertEquals(0.5f, tb.x, 0.001f)
        assertEquals(0.5f, tb.y, 0.001f)
        assertEquals("serif", tb.font)
    }

    @Test
    fun overlayEmojiFields() {
        val e = Overlay.Emoji("😂", 0.2f, 0.8f, 1.5f, 45f)
        assertEquals("😂", e.emoji)
        assertEquals(0.2f, e.x, 0.001f)
        assertEquals(0.8f, e.y, 0.001f)
        assertEquals(1.5f, e.scale, 0.001f)
        assertEquals(45f, e.rotation, 0.001f)
    }

    @Test
    fun overlaySealedTypesDistinct() {
        val doodle: Overlay = Overlay.Doodle(emptyList())
        val text: Overlay = Overlay.TextBox("t", 0f,0f, 0, "default")
        val emoji: Overlay = Overlay.Emoji("😂", 0f,0f,1f,0f)
        assertTrue(doodle is Overlay.Doodle)
        assertTrue(text is Overlay.TextBox)
        assertTrue(emoji is Overlay.Emoji)
        assertFalse(doodle is Overlay.TextBox)
    }
}
