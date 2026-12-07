package com.nchat.app.feature.media.editor

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size

/**
 * State for the WhatsApp-parity photo/video editor.
 *
 * Mirrors WhatsApp's editor: crop rect in normalized [0,1] coords, rotation
 * steps, flip, filter + adjust, trim for video, mute, HD toggle.
 */
data class PhotoEditorState(
    val source: Bitmap? = null,
    val cropRect: Rect = Rect(0f, 0f, 1f, 1f), // normalized
    val aspectLock: AspectPreset = AspectPreset.Free,
    val rotationSteps: Int = 0, // 0..3 = 0°,90°,180°,270°
    val flipH: Boolean = false,
    val filter: ColorFilters.Preset = ColorFilters.Preset.Original,
    val filterStrength: Float = 1f,
    val brightness: Float = 0f, // -50..50
    val contrast: Float = 1f,   // 0.5..2
    val saturation: Float = 1f, // 0..2
    val hd: Boolean = false,
    val overlays: List<Overlay> = emptyList(), // P1 draw/text/emoji
)

enum class AspectPreset(val label: String, val ratio: Float?) {
    Free("Free", null),
    Square("1:1", 1f),
    Widescreen("16:9", 16f / 9f),
    Portrait("4:3", 4f / 3f),
    Story("3:2", 3f / 2f),
}

sealed class Overlay {
    data class Doodle(val paths: List<DoodlePath>) : Overlay()
    data class TextBox(val text: String, val x: Float, val y: Float, val color: Int, val font: String) : Overlay()
    data class Emoji(val emoji: String, val x: Float, val y: Float, val scale: Float, val rotation: Float) : Overlay()
}

data class DoodlePath(val points: List<Pair<Float, Float>>, val color: Int, val stroke: Float)

data class VideoEditorState(
    val durationMs: Long = 0L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L, // 0 means no trim
    val cropRect: Rect = Rect(0f, 0f, 1f, 1f),
    val aspectLock: AspectPreset = AspectPreset.Free,
    val rotationSteps: Int = 0,
    val flipH: Boolean = false,
    val filter: ColorFilters.Preset = ColorFilters.Preset.Original,
    val filterStrength: Float = 1f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val muted: Boolean = false,
    val hd: Boolean = false,
    val overlays: List<Overlay> = emptyList(),
) {
    val effectiveEnd: Long get() = if (trimEndMs <= 0) durationMs else trimEndMs
    val trimmedDuration: Long get() = (effectiveEnd - trimStartMs).coerceAtLeast(0)
}

// — pure helpers —

fun PhotoEditorState.effectiveRotation(): Int = (rotationSteps % 4 + 4) % 4 * 90

fun Rect.clamped(): Rect = Rect(
    left.coerceIn(0f, 1f), top.coerceIn(0f, 1f),
    right.coerceIn(0f, 1f), bottom.coerceIn(0f, 1f)
)

fun Rect.withAspect(lock: AspectPreset, container: Size): Rect {
    if (lock.ratio == null) return this
    val r = lock.ratio
    val w = right - left
    val h = bottom - top
    val cur = if (h == 0f) 1f else w / h
    return if (cur > r) {
        val nw = h * r
        val cx = left + w / 2
        Rect(cx - nw / 2, top, cx + nw / 2, bottom).clamped()
    } else {
        val nh = w / r
        val cy = top + h / 2
        Rect(left, cy - nh / 2, right, cy + nh / 2).clamped()
    }
}
