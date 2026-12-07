package com.nchat.app.feature.media.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.text.TextPaint

/**
 * Burns overlays (draw/text/emoji) onto a bitmap — WhatsApp phase C.
 * Used by PhotoEditor export and preview. Video will reuse via thumbnail preview for now.
 */
object OverlayCompositor {

    fun composite(base: Bitmap, overlays: List<Overlay>): Bitmap {
        if (overlays.isEmpty()) return base
        val out = base.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val w = out.width.toFloat()
        val h = out.height.toFloat()
        for (overlay in overlays) {
            when (overlay) {
                is Overlay.Doodle -> {
                    for (path in overlay.paths) {
                        drawDoodlePath(canvas, path, w, h)
                    }
                }
                is Overlay.TextBox -> drawTextBox(canvas, overlay, w, h)
                is Overlay.Emoji -> drawEmoji(canvas, overlay, w, h)
            }
        }
        return out
    }

    private fun drawDoodlePath(canvas: Canvas, doodle: DoodlePath, w: Float, h: Float) {
        if (doodle.points.size < 2) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = doodle.color
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = doodle.stroke * kotlin.math.min(w, h) * 0.015f // stroke 1..3 → ~1.5%-4.5% of min side
        }
        val path = Path()
        val first = doodle.points.first()
        path.moveTo(first.first * w, first.second * h)
        for (i in 1 until doodle.points.size) {
            val p = doodle.points[i]
            path.lineTo(p.first * w, p.second * h)
        }
        canvas.drawPath(path, paint)
    }

    private fun drawTextBox(canvas: Canvas, box: Overlay.TextBox, w: Float, h: Float) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = box.color
            textSize = kotlin.math.min(w, h) * 0.06f // 6% of min side ~ similar to WhatsApp
            typeface = when (box.font) {
                "serif" -> Typeface.SERIF
                "mono" -> Typeface.MONOSPACE
                else -> Typeface.DEFAULT
            }
            // background pill if needed
        }
        // Draw background pill for readability (WhatsApp style)
        val textWidth = paint.measureText(box.text)
        val fm = paint.fontMetrics
        val textHeight = fm.descent - fm.ascent
        val cx = box.x * w
        val cy = box.y * h
        // background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000; style = Paint.Style.FILL }
        val padX = textWidth * 0.15f
        val padY = textHeight * 0.2f
        canvas.drawRoundRect(cx - textWidth/2 - padX, cy - textHeight/2 - padY, cx + textWidth/2 + padX, cy + textHeight/2 + padY, 12f, 12f, bgPaint)
        canvas.drawText(box.text, cx - textWidth/2, cy - (fm.ascent + fm.descent)/2, paint)
    }

    private fun drawEmoji(canvas: Canvas, e: Overlay.Emoji, w: Float, h: Float) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = kotlin.math.min(w, h) * 0.08f * e.scale // 8% base * scale
            // rotation handled via canvas save/rotate
        }
        val cx = e.x * w
        val cy = e.y * h
        canvas.save()
        canvas.rotate(e.rotation, cx, cy)
        // center emoji
        val textWidth = paint.measureText(e.emoji)
        val fm = paint.fontMetrics
        canvas.drawText(e.emoji, cx - textWidth/2, cy - (fm.ascent + fm.descent)/2, paint)
        canvas.restore()
    }
}

// Helper palette — WhatsApp 8 colors
val DrawPalette = listOf(
    0xFFFFFFFF.toInt(), // white
    0xFF000000.toInt(), // black
    0xFFEF4444.toInt(), // red
    0xFFF97316.toInt(), // orange
    0xFFEAB308.toInt(), // yellow
    0xFF22C55E.toInt(), // green
    0xFF3B82F6.toInt(), // blue
    0xFFA855F7.toInt(), // purple
)

val EmojiPalette = listOf("😂","❤️","🔥","😍","😭","🙏","😊","🎉","👍","🥺","✨","😎","🤔","😅","🌟","💜","🫶","😇","😉","🥳")
