package com.nchat.app.feature.media.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.foundation.Canvas as CCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size as CSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.Image

/**
 * WhatsApp-parity Photo Editor — Crop / Rotate / Flip / Filter / Adjust / HD.
 *
 * Usage:
 *   var show by remember { mutableStateOf(false) }
 *   if (show) PhotoEditorDialog(sourceBitmap, onDone = { editedBytes -> ... }, onDismiss = { show=false })
 *
 * Export: crops to cropRect, rotates, flips, color-filters, adjusts -> JPEG 85% (HD = 92%).
 * Overlays (draw/text/emoji) P1 — stubbed as pass-through now, API ready.
 */
@Composable
fun PhotoEditorDialog(
    source: Bitmap,
    onDone: (edited: Bitmap) -> Unit,
    onDismiss: () -> Unit,
) {
    var state by remember(source) { mutableStateOf(PhotoEditorState(source = source)) }
    // pan/zoom for preview only (does not affect export — export is cropRect)
    var pan by remember { mutableStateOf(Offset.Zero) }
    var zoom by remember { mutableStateOf(1f) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier.fillMaxSize().background(Color(0xFF0B1120)).padding(12.dp)
        ) {
            // — header —
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, null, tint = Color.White) }
                Text("Edit photo", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    val out = exportPhoto(state)
                    onDone(out)
                    onDismiss()
                }) { Text("Done", color = Color(0xFF7C3AED)) }
            }

            // — preview with crop overlay —
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF111827))
                    .pointerInput(state) {
                        detectTransformGestures { _, panChange, zoomChange, _ ->
                            pan += panChange
                            zoom = (zoom * zoomChange).coerceIn(0.6f, 4f)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                val preview = remember(state.source, state.rotationSteps, state.flipH, state.filter, state.brightness, state.contrast, state.saturation, pan, zoom) {
                    state.source?.let { filteredPreview(it, state) }
                }
                if (preview != null) {
                    Image(
                        bitmap = preview.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                    // 3×3 grid overlay showing cropRect
                    CropGridOverlay(state.cropRect)
                } else {
                    CircularProgressIndicator(color = Color.White)
                }
                // HD pill
                Box(
                    Modifier.align(Alignment.TopEnd).padding(10.dp)
                        .clip(RoundedCornerShape(8.dp)).background(if (state.hd) Color(0xFF7C3AED) else Color(0x66000000))
                        .clickable { state = state.copy(hd = !state.hd) }.padding(horizontal = 10.dp, vertical = 6.dp)
                ) { Text(if (state.hd) "HD" else "HD off", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }

            // — aspect presets —
            LazyRow(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AspectPreset.values()) { preset ->
                    val sel = state.aspectLock == preset
                    Box(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(if (sel) Color(0xFF7C3AED) else Color(0x1AFFFFFF))
                            .clickable {
                                val newRect = state.cropRect.withAspect(preset, CSize(1f, 1f))
                                state = state.copy(aspectLock = preset, cropRect = newRect)
                            }.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) { Text(preset.label, color = Color.White, fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) }
                }
            }

            // — tools row — Rotate / Flip / Reset —
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolChip(icon = Icons.Rounded.Refresh, label = "Rotate") { state = state.copy(rotationSteps = state.rotationSteps + 1) }
                ToolChip(icon = Icons.Rounded.Flip, label = "Flip") { state = state.copy(flipH = !state.flipH) }
                ToolChip(icon = Icons.Rounded.RestartAlt, label = "Reset") { state = PhotoEditorState(source = source); pan = Offset.Zero; zoom = 1f }
            }

            // — filters —
            Text("Filters", color = Color(0x99FFFFFF), fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ColorFilters.Preset.values()) { preset ->
                    val sel = state.filter == preset
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { state = state.copy(filter = preset) }) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).background(Color(0xFF1E293B)).border(if (sel) 2.dp else 0.dp, if (sel) Color(0xFF7C3AED) else Color.Transparent, CircleShape),
                            contentAlignment = Alignment.Center
                        ) { Text(preset.label.take(2), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                        Text(preset.label, color = if (sel) Color.White else Color(0x99FFFFFF), fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }

            // — adjust sliders (P1 polish — Brightness / Contrast / Saturation) —
            AdjustSliders(state, onChange = { b, c, s -> state = state.copy(brightness = b, contrast = c, saturation = s) })
        }
    }
}

@Composable
private fun AdjustSliders(state: PhotoEditorState, onChange: (Float, Float, Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        SliderRow("Brightness", state.brightness, -50f, 50f) { onChange(it, state.contrast, state.saturation) }
        SliderRow("Contrast", state.contrast, 0.5f, 2f) { onChange(state.brightness, it, state.saturation) }
        SliderRow("Saturation", state.saturation, 0f, 2f) { onChange(state.brightness, state.contrast, it) }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, rangeMin: Float, rangeMax: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = Color(0x99FFFFFF), fontSize = 11.sp, modifier = Modifier.width(80.dp))
        Slider(value = value, onValueChange = onChange, valueRange = rangeMin..rangeMax, modifier = Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = Color(0xFF7C3AED), activeTrackColor = Color(0xFF7C3AED)))
    }
}

@Composable
private fun RowScope.ToolChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Color(0x1AFFFFFF)).clickable(onClick = onClick).padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(18.dp)); Text(label, color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp)) } }
}

@Composable
private fun CropGridOverlay(crop: Rect) {
    // Normalized rect drawn as overlay with 3×3 grid — simplified full-frame preview
    CCanvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        val r = androidx.compose.ui.geometry.Rect(crop.left * w, crop.top * h, crop.right * w, crop.bottom * h)
        // outer dim
        drawRect(Color(0x66000000), size = size)
        // grid lines inside crop
        for (i in 1..2) {
            val x = r.left + r.width * i / 3
            drawLine(Color(0x66FFFFFF), Offset(x, r.top), Offset(x, r.bottom), strokeWidth = 1.dp.toPx())
            val y = r.top + r.height * i / 3
            drawLine(Color(0x66FFFFFF), Offset(r.left, y), Offset(r.right, y), strokeWidth = 1.dp.toPx())
        }
        drawRect(Color.White, topLeft = Offset(r.left, r.top), size = androidx.compose.ui.geometry.Size(r.width, r.height), style = Stroke(1.5.dp.toPx()))
    }
}

// — bitmap pipeline —

private fun filteredPreview(src: Bitmap, state: PhotoEditorState): Bitmap {
    // lightweight preview: apply color matrix via software canvas (not full export crop)
    val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint().apply {
        colorFilter = ColorFilters.filter(state.filter, state.filterStrength)
        // combine adjust
        val adjust = ColorFilters.adjustMatrix(state.brightness, state.contrast, state.saturation)
        // chain: filter already set — preConcat adjust
        val m = android.graphics.ColorMatrix(adjust.array)
        m.preConcat(ColorFilters.matrix(state.filter, state.filterStrength))
        // need to merge with paint's filter: approximate by combined matrix
        colorFilter = android.graphics.ColorMatrixColorFilter(m)
    }
    // rotate/flip preview via matrix
    val mat = Matrix().apply {
        if (state.flipH) preScale(-1f, 1f, src.width / 2f, src.height / 2f)
        if (state.rotationSteps % 4 != 0) postRotate(((state.rotationSteps % 4) * 90).toFloat(), src.width / 2f, src.height / 2f)
    }
    canvas.drawBitmap(src, mat, paint)
    return out
}

/** Export: crop → rotate → flip → filter+adjust → JPEG. Mirrors WhatsApp. */
fun exportPhoto(state: PhotoEditorState): Bitmap {
    val src = state.source ?: error("no source")
    // 1) rotate/flip source to canonical
    var bmp: Bitmap = src
    if (state.flipH || state.rotationSteps % 4 != 0) {
        val mat = Matrix()
        if (state.flipH) mat.preScale(-1f, 1f)
        val rot = (state.rotationSteps % 4 + 4) % 4 * 90f
        if (rot != 0f) mat.postRotate(rot)
        bmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, mat, true)
    }
    // 2) crop normalized
    val r = state.cropRect.clamped()
    if (r != Rect(0f, 0f, 1f, 1f)) {
        val x = (r.left * bmp.width).toInt().coerceIn(0, bmp.width - 1)
        val y = (r.top * bmp.height).toInt().coerceIn(0, bmp.height - 1)
        val w = ((r.right - r.left) * bmp.width).toInt().coerceIn(1, bmp.width - x)
        val h = ((r.bottom - r.top) * bmp.height).toInt().coerceIn(1, bmp.height - y)
        bmp = Bitmap.createBitmap(bmp, x, y, w, h)
    }
    // 3) color filter + adjust
    if (state.filter != ColorFilters.Preset.Original || state.brightness != 0f || state.contrast != 1f || state.saturation != 1f) {
        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint()
        val cm = ColorFilters.adjustMatrix(state.brightness, state.contrast, state.saturation)
        cm.preConcat(ColorFilters.matrix(state.filter, state.filterStrength))
        paint.colorFilter = android.graphics.ColorMatrixColorFilter(cm)
        canvas.drawBitmap(bmp, 0f, 0f, paint)
        bmp = out
    }
    // overlays P1 would composite here
    return bmp
}

fun bitmapToJpeg(bitmap: Bitmap, quality: Int = 85): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
    return out.toByteArray()
}
