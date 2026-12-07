package com.nchat.app.feature.media.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.foundation.Canvas as CCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize

enum class PhotoTool { Crop, Draw, Text, Emoji, Filter, Adjust }

/**
 * WhatsApp-parity Photo Editor — Crop / Rotate / Flip / Filter / Adjust / Draw / Text / Emoji / HD / Undo.
 *
 * Export: crops to cropRect, rotates, flips, color-filters, adjusts, overlays → JPEG 85% (HD = 92%).
 */
@Composable
fun PhotoEditorDialog(
    source: Bitmap,
    onDone: (edited: Bitmap, hd: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var state by remember(source) { mutableStateOf(PhotoEditorState(source = source)) }
    var history by remember { mutableStateOf(listOf<PhotoEditorState>()) }
    fun pushHistory() { history = (history + state).takeLast(20) }
    fun undo() { if (history.isNotEmpty()) { state = history.last(); history = history.dropLast(1) } }

    var tool by remember { mutableStateOf(PhotoTool.Crop) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var zoom by remember { mutableStateOf(1f) }

    // Draw state
    var drawColor by remember { mutableStateOf(0xFFFFFFFF.toInt()) }
    var drawStroke by remember { mutableStateOf(2f) }
    var currentPath by remember { mutableStateOf(mutableListOf<Pair<Float,Float>>()) }

    // Text dialog
    var showTextDialog by remember { mutableStateOf(false) }
    var textInput by remember { mutableStateOf("") }
    var textColor by remember { mutableStateOf(0xFFFFFFFF.toInt()) }

    // For overlay drag
    var selectedOverlayIndex by remember { mutableStateOf<Int?>(null) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier.fillMaxSize().background(Color(0xFF0B1120)).padding(12.dp)
        ) {
            // — header —
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, null, tint = Color.White) }
                Text("Edit photo", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (history.isNotEmpty()) {
                    IconButton(onClick = { undo() }) { Icon(Icons.Rounded.Undo, null, tint = Color.White) }
                }
                TextButton(onClick = {
                    val out = exportPhoto(state)
                    onDone(out, state.hd)
                    onDismiss()
                }) { Text("Done", color = Color(0xFF7C3AED)) }
            }

            // — tool selector —
            LazyRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(
                    PhotoTool.Crop to "Crop",
                    PhotoTool.Draw to "Draw",
                    PhotoTool.Text to "Text",
                    PhotoTool.Emoji to "Emoji",
                    PhotoTool.Filter to "Filter",
                    PhotoTool.Adjust to "Adjust"
                )) { (t, label) ->
                    val sel = tool == t
                    Box(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(if (sel) Color(0xFF7C3AED) else Color(0x1AFFFFFF))
                            .clickable { tool = t }.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) { Text(label, color = Color.White, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) }
                }
            }

            // — preview with crop overlay + overlays + draw handling —
            var previewSize by remember { mutableStateOf(IntSize.Zero) }
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF111827))
                    .onGloballyPositioned { previewSize = it.size }
                    .pointerInput(tool, state) {
                        if (tool == PhotoTool.Draw) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    currentPath = mutableListOf(offset.x / size.width to offset.y / size.height)
                                },
                                onDrag = { change, _ ->
                                    val x = change.position.x / size.width
                                    val y = change.position.y / size.height
                                    currentPath.add(x to y)
                                },
                                onDragEnd = {
                                    if (currentPath.size > 1) {
                                        pushHistory()
                                        val newPath = DoodlePath(currentPath.toList(), drawColor, drawStroke)
                                        val existing = state.overlays.filterIsInstance<Overlay.Doodle>().firstOrNull()
                                        val newDoodle = if (existing != null) {
                                            Overlay.Doodle(existing.paths + newPath)
                                        } else Overlay.Doodle(listOf(newPath))
                                        val other = state.overlays.filterNot { it is Overlay.Doodle }
                                        state = state.copy(overlays = other + newDoodle)
                                    }
                                    currentPath = mutableListOf()
                                }
                            )
                        } else if (tool == PhotoTool.Crop) {
                            detectTransformGestures { _, panChange, zoomChange, _ ->
                                pan += panChange
                                zoom = (zoom * zoomChange).coerceIn(0.6f, 4f)
                            }
                        } else if (tool == PhotoTool.Text || tool == PhotoTool.Emoji) {
                            detectDragGestures { change, dragAmount ->
                                // drag selected overlay
                                selectedOverlayIndex?.let { idx ->
                                    val overlay = state.overlays.getOrNull(idx) ?: return@let
                                    val dx = dragAmount.x / size.width
                                    val dy = dragAmount.y / size.height
                                    pushHistory()
                                    val updated = when (overlay) {
                                        is Overlay.TextBox -> overlay.copy(x = (overlay.x + dx).coerceIn(0f,1f), y = (overlay.y + dy).coerceIn(0f,1f))
                                        is Overlay.Emoji -> overlay.copy(x = (overlay.x + dx).coerceIn(0f,1f), y = (overlay.y + dy).coerceIn(0f,1f))
                                        else -> overlay
                                    }
                                    val newList = state.overlays.toMutableList()
                                    newList[idx] = updated
                                    state = state.copy(overlays = newList)
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                val preview = remember(state.source, state.rotationSteps, state.flipH, state.filter, state.brightness, state.contrast, state.saturation, state.overlays) {
                    state.source?.let { filteredPreview(it, state) }?.let { bmp ->
                        // composite overlays for preview (after crop/rotate we still show full for preview simplicity)
                        OverlayCompositor.composite(bmp, state.overlays)
                    }
                }
                if (preview != null) {
                    Image(
                        bitmap = preview.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                    // Draw current path in progress
                    if (tool == PhotoTool.Draw && currentPath.size > 1) {
                        CCanvas(Modifier.fillMaxSize()) {
                            for (i in 1 until currentPath.size) {
                                val a = currentPath[i-1]
                                val b = currentPath[i]
                                drawLine(
                                    color = Color(drawColor),
                                    start = Offset(a.first * size.width, a.second * size.height),
                                    end = Offset(b.first * size.width, b.second * size.height),
                                    strokeWidth = drawStroke * 8f
                                )
                            }
                        }
                    }
                    // 3×3 grid overlay showing cropRect when in Crop tool
                    if (tool == PhotoTool.Crop) CropGridOverlay(state.cropRect)
                } else {
                    CircularProgressIndicator(color = Color.White)
                }
                // HD pill
                Box(
                    Modifier.align(Alignment.TopEnd).padding(10.dp)
                        .clip(RoundedCornerShape(8.dp)).background(if (state.hd) Color(0xFF7C3AED) else Color(0x66000000))
                        .clickable { pushHistory(); state = state.copy(hd = !state.hd) }.padding(horizontal = 10.dp, vertical = 6.dp)
                ) { Text(if (state.hd) "HD" else "HD off", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }

            // — tool-specific panels —

            when (tool) {
                PhotoTool.Crop -> {
                    LazyRow(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AspectPreset.values()) { preset ->
                            val sel = state.aspectLock == preset
                            Box(
                                Modifier.clip(RoundedCornerShape(10.dp)).background(if (sel) Color(0xFF7C3AED) else Color(0x1AFFFFFF))
                                    .clickable {
                                        pushHistory()
                                        val newRect = state.cropRect.withAspect(preset, CSize(1f, 1f))
                                        state = state.copy(aspectLock = preset, cropRect = newRect)
                                    }.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) { Text(preset.label, color = Color.White, fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolChip(icon = Icons.Rounded.Refresh, label = "Rotate") { pushHistory(); state = state.copy(rotationSteps = state.rotationSteps + 1) }
                        ToolChip(icon = Icons.Rounded.Flip, label = "Flip") { pushHistory(); state = state.copy(flipH = !state.flipH) }
                        ToolChip(icon = Icons.Rounded.RestartAlt, label = "Reset") {
                            pushHistory(); state = PhotoEditorState(source = source); pan = Offset.Zero; zoom = 1f
                        }
                    }
                }
                PhotoTool.Draw -> {
                    Column {
                        Text("Draw — drag on photo", color = Color(0x99FFFFFF), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                        LazyRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(DrawPalette) { c ->
                                val sel = drawColor == c
                                Box(
                                    Modifier.size(32.dp).clip(CircleShape).background(Color(c))
                                        .border(if (sel) 2.dp else 1.dp, if (sel) Color.White else Color(0x33FFFFFF), CircleShape)
                                        .clickable { drawColor = c }
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Size", color = Color(0x99FFFFFF), fontSize = 11.sp, modifier = Modifier.width(40.dp))
                            Slider(value = drawStroke, onValueChange = { drawStroke = it }, valueRange = 1f..6f, modifier = Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White))
                            TextButton(onClick = {
                                // clear all doodles
                                pushHistory()
                                state = state.copy(overlays = state.overlays.filterNot { it is Overlay.Doodle })
                            }) { Text("Clear", color = Color(0xFFFF6B6B), fontSize = 11.sp) }
                        }
                    }
                }
                PhotoTool.Text -> {
                    Column {
                        TextButton(onClick = { showTextDialog = true }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Text("+ Add text", color = Color.White)
                        }
                        // show existing text overlays for selection/edit
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                            items(state.overlays.filterIsInstance<Overlay.TextBox>()) { tb ->
                                Box(
                                    Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x1AFFFFFF)).clickable {
                                        // remove on tap for now
                                        pushHistory()
                                        state = state.copy(overlays = state.overlays - tb)
                                    }.padding(horizontal = 10.dp, vertical = 6.dp)
                                ) { Text(tb.text, color = Color(tb.color), fontSize = 12.sp) }
                            }
                        }
                        Text("Tap text to remove • Drag to move (select Text tool)", color = Color(0x66FFFFFF), fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                PhotoTool.Emoji -> {
                    Column {
                        LazyRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(EmojiPalette) { emoji ->
                                Box(
                                    Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x1AFFFFFF))
                                        .clickable {
                                            pushHistory()
                                            val newEmoji = Overlay.Emoji(emoji, 0.5f, 0.5f, 1f, 0f)
                                            state = state.copy(overlays = state.overlays + newEmoji)
                                        }.padding(6.dp),
                                    contentAlignment = Alignment.Center
                                ) { Text(emoji, fontSize = 20.sp) }
                            }
                        }
                        Text("Tap emoji to add • Drag to move", color = Color(0x66FFFFFF), fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                            items(state.overlays.filterIsInstance<Overlay.Emoji>()) { e ->
                                Box(
                                    Modifier.clip(CircleShape).background(Color(0x1AFFFFFF)).clickable {
                                        pushHistory()
                                        state = state.copy(overlays = state.overlays - e)
                                    }.padding(6.dp)
                                ) { Text(e.emoji, fontSize = 16.sp) }
                            }
                        }
                    }
                }
                PhotoTool.Filter -> {
                    Column {
                        Text("Filters", color = Color(0x99FFFFFF), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(ColorFilters.Preset.values()) { preset ->
                                val sel = state.filter == preset
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { pushHistory(); state = state.copy(filter = preset) }) {
                                    Box(
                                        Modifier.size(44.dp).clip(CircleShape).background(Color(0xFF1E293B)).border(if (sel) 2.dp else 0.dp, if (sel) Color(0xFF7C3AED) else Color.Transparent, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) { Text(preset.label.take(2), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                                    Text(preset.label, color = if (sel) Color.White else Color(0x99FFFFFF), fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                                }
                            }
                        }
                    }
                }
                PhotoTool.Adjust -> {
                    AdjustSliders(state, onChange = { b, c, s -> pushHistory(); state = state.copy(brightness = b, contrast = c, saturation = s) })
                }
            }

            // Show filter/adjust also when not in those tools for quick access? Keep simple.
        }

        if (showTextDialog) {
            var colorIdx by remember { mutableStateOf(0) }
            AlertDialog(
                onDismissRequest = { showTextDialog = false },
                title = { Text("Add text", color = Color.White) },
                containerColor = Color(0xFF111827),
                text = {
                    Column {
                        OutlinedTextField(
                            value = textInput,
                            onValueChange = { textInput = it },
                            placeholder = { Text("Type text…", color = Color(0x66FFFFFF)) },
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White),
                            modifier = Modifier.fillMaxWidth()
                        )
                        LazyRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(DrawPalette) { c ->
                                Box(Modifier.size(28.dp).clip(CircleShape).background(Color(c)).border(1.dp, Color(0x33FFFFFF), CircleShape).clickable { textColor = c })
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (textInput.isNotBlank()) {
                            pushHistory()
                            val tb = Overlay.TextBox(textInput, 0.5f, 0.5f, textColor, "default")
                            state = state.copy(overlays = state.overlays + tb)
                            textInput = ""
                            showTextDialog = false
                        }
                    }) { Text("Add", color = Color(0xFF7C3AED)) }
                },
                dismissButton = { TextButton(onClick = { showTextDialog = false }) { Text("Cancel", color = Color(0x99FFFFFF)) } }
            )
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
    CCanvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        val r = androidx.compose.ui.geometry.Rect(crop.left * w, crop.top * h, crop.right * w, crop.bottom * h)
        drawRect(Color(0x66000000), size = size)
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
    val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint().apply {
        val adjust = ColorFilters.adjustMatrix(state.brightness, state.contrast, state.saturation)
        val m = android.graphics.ColorMatrix(adjust.array)
        m.preConcat(ColorFilters.matrix(state.filter, state.filterStrength))
        colorFilter = android.graphics.ColorMatrixColorFilter(m)
    }
    val mat = Matrix().apply {
        if (state.flipH) preScale(-1f, 1f, src.width / 2f, src.height / 2f)
        if (state.rotationSteps % 4 != 0) postRotate(((state.rotationSteps % 4) * 90).toFloat(), src.width / 2f, src.height / 2f)
    }
    canvas.drawBitmap(src, mat, paint)
    return out
}

/** Export: crop → rotate → flip → filter+adjust → overlays → JPEG. Mirrors WhatsApp. */
fun exportPhoto(state: PhotoEditorState): Bitmap {
    val src = state.source ?: error("no source")
    var bmp: Bitmap = src
    if (state.flipH || state.rotationSteps % 4 != 0) {
        val mat = Matrix()
        if (state.flipH) mat.preScale(-1f, 1f)
        val rot = (state.rotationSteps % 4 + 4) % 4 * 90f
        if (rot != 0f) mat.postRotate(rot)
        bmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, mat, true)
    }
    val r = state.cropRect.clamped()
    if (r != Rect(0f, 0f, 1f, 1f)) {
        val x = (r.left * bmp.width).toInt().coerceIn(0, bmp.width - 1)
        val y = (r.top * bmp.height).toInt().coerceIn(0, bmp.height - 1)
        val w = ((r.right - r.left) * bmp.width).toInt().coerceIn(1, bmp.width - x)
        val h = ((r.bottom - r.top) * bmp.height).toInt().coerceIn(1, bmp.height - y)
        bmp = Bitmap.createBitmap(bmp, x, y, w, h)
    }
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
    // overlays: draw/text/emoji — burned in
    if (state.overlays.isNotEmpty()) {
        bmp = OverlayCompositor.composite(bmp, state.overlays)
    }
    return bmp
}

fun bitmapToJpeg(bitmap: Bitmap, quality: Int = 85): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
    return out.toByteArray()
}
