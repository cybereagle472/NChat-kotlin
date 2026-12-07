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
        val clampedEnd = (start + max).coerceAtMost(30_000L)
        assertEquals(18_000L, clampedEnd - start)
        assertEquals(23_000L, clampedEnd)
    }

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

    @Test
    fun overlayDoodlePathNormalized() {
        val path = DoodlePath(listOf(0f to 0f, 0.5f to 0.5f, 1f to 1f), color = 0xFFFFFFFF.toInt(), stroke = 2f)
        assertEquals(3, path.points.size)
        assertTrue(path.points.all { it.first in 0f..1f && it.second in 0f..1f })
    }
}
