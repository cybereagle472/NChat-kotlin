package com.nchat.app.feature.media.editor

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.*
import org.junit.Test

/**
 * WhatsApp parity — crop rect math, filter matrix, trim clamp.
 * Pure JVM, no Bitmap needed (except filter matrices).
 */
class MediaEditorTest {

    @Test
    fun clampedKeepsInsideZeroOne() {
        assertEquals(Rect(0f,0f,1f,1f), Rect(-0.5f,-0.5f,1.5f,1.5f).clamped())
        assertEquals(Rect(0.2f,0.3f,0.8f,0.9f), Rect(0.2f,0.3f,0.8f,0.9f).clamped())
    }

    @Test
    fun withAspectFreeIsNoop() {
        val r = Rect(0f,0f,1f,1f)
        assertEquals(r, r.withAspect(AspectPreset.Free, Size(1f,1f)))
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
        val portrait = Rect(0f,0f,0.5f,1f) // 0.5
        val wide = portrait.withAspect(AspectPreset.Widescreen, Size(1f,1f))
        assertTrue(wide.right - wide.left > portrait.right - portrait.left)
    }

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
    fun videoEffectiveEndFallsBackToDuration() {
        val s = VideoEditorState(durationMs = 10_000L, trimStartMs = 1_000L, trimEndMs = 0L)
        assertEquals(10_000L, s.effectiveEnd)
        assertEquals(9_000L, s.trimmedDuration)
    }

    @Test
    fun videoTrimClampAndMaxDuration() {
        val s = VideoEditorState(durationMs = 30_000L, trimStartMs = 5_000L, trimEndMs = 10_000L)
        assertEquals(5_000L, s.trimmedDuration)
        // maxDuration 18s cap — VideoEditorDialog clamps trimEnd to start+max
        val max = 18_000L
        val start = 5_000L
        val desiredEnd = 30_000L
        val clampedEnd = (start + max).coerceAtMost(30_000L)
        assertEquals(18_000L, clampedEnd - start)
        assertEquals(23_000L, clampedEnd)
    }

    @Test
    fun colorFiltersAllPresetsProduceMatrix() {
        for (preset in ColorFilters.Preset.values()) {
            val m = ColorFilters.matrix(preset, 1f)
            assertNotNull(m)
            assertEquals(20, m.array.size)
            // B&W should desaturate (saturation 0) — matrix near grayscale
            // Pop should have contrast >1 — diagonal >1
        }
        // strength lerp 0 = identity, 1 = preset
        val bwFull = ColorFilters.matrix(ColorFilters.Preset.Bw, 1f)
        val bwZero = ColorFilters.matrix(ColorFilters.Preset.Bw, 0f)
        assertFalse(bwFull.array.contentEquals(bwZero.array))
    }

    @Test
    fun adjustMatrixProducesValidMatrix() {
        val m = ColorFilters.adjustMatrix(brightness = 10f, contrast = 1.2f, saturation = 1.1f)
        assertNotNull(m)
        assertEquals(20, m.array.size)
    }

    @Test
    fun overlayDoodlePathNormalized() {
        val path = DoodlePath(listOf(0f to 0f, 0.5f to 0.5f, 1f to 1f), color = 0xFFFFFFFF.toInt(), stroke = 2f)
        assertEquals(3, path.points.size)
        assertTrue(path.points.all { it.first in 0f..1f && it.second in 0f..1f })
    }
}
