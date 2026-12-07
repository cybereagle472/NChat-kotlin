package com.nchat.app.feature.media.editor

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter

/**
 * WhatsApp-parity ColorMatrix presets — see docs/WHATSAPP_MEDIA_TOOLS_ANALYSIS.md §1.1.
 *
 * Each factory returns a ColorMatrix for a given strength 0f..1f so the slider
 * lerps Original→Preset. Caller wraps in ColorMatrixColorFilter(paint).
 */
object ColorFilters {

    enum class Preset(val label: String) {
        Original("Original"),
        Pop("Pop"),
        Bw("B&W"),
        Cool("Cool"),
        Warm("Warm"),
        Film("Film"),
    }

    fun matrix(preset: Preset, strength: Float = 1f): ColorMatrix {
        val t = strength.coerceIn(0f, 1f)
        val base = when (preset) {
            Preset.Original -> ColorMatrix()
            Preset.Pop -> pop()
            Preset.Bw -> bw()
            Preset.Cool -> cool()
            Preset.Warm -> warm()
            Preset.Film -> film()
        }
        if (t >= 1f) return base
        // lerp identity → base
        val identity = ColorMatrix()
        identity.setSaturation(1f)
        val out = FloatArray(20)
        val a = identity.array
        val b = base.array
        for (i in 0 until 20) out[i] = a[i] + (b[i] - a[i]) * t
        return ColorMatrix(out)
    }

    fun filter(preset: Preset, strength: Float = 1f): ColorMatrixColorFilter =
        ColorMatrixColorFilter(matrix(preset, strength))

    // — presets —

    private fun pop(): ColorMatrix {
        // contrast 1.15 + saturation 1.3 — WhatsApp Pop
        val m = ColorMatrix()
        m.setSaturation(1.3f)
        val contrast = 1.15f
        val offset = (1 - contrast) * 128f
        val c = ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, offset,
            0f, contrast, 0f, 0f, offset,
            0f, 0f, contrast, 0f, offset,
            0f, 0f, 0f, 1f, 0f
        ))
        c.preConcat(m)
        return c
    }

    private fun bw(): ColorMatrix {
        val m = ColorMatrix()
        m.setSaturation(0f)
        return m
    }

    private fun cool(): ColorMatrix {
        // + blue, slight cool cast
        return ColorMatrix(floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1.15f, 0f, 8f,
            0f, 0f, 0f, 1f, 0f
        ))
    }

    private fun warm(): ColorMatrix {
        return ColorMatrix(floatArrayOf(
            1.08f, 0f, 0f, 0f, 6f,
            0f, 1.02f, 0f, 0f, 2f,
            0f, 0f, 0.95f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        ))
    }

    private fun film(): ColorMatrix {
        // sepia
        return ColorMatrix(floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        ))
    }

    /** Adjust stack — Brightness (-50..50), Contrast (0.5..2), Saturation (0..2) */
    fun adjustMatrix(brightness: Float, contrast: Float, saturation: Float): ColorMatrix {
        val sat = ColorMatrix().apply { setSaturation(saturation) }
        val con = contrast
        val bri = brightness // -50..50 mapped to offset -50..50
        val bc = ColorMatrix(floatArrayOf(
            con, 0f, 0f, 0f, bri,
            0f, con, 0f, 0f, bri,
            0f, 0f, con, 0f, bri,
            0f, 0f, 0f, 1f, 0f
        ))
        bc.preConcat(sat)
        return bc
    }
}
