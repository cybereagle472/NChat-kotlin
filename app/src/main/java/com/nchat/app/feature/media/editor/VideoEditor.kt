package com.nchat.app.feature.media.editor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition as TransformerComposition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.*
import java.io.File

enum class VideoTool { Trim, Crop, Filter, Draw, Text, Emoji }

/**
 * WhatsApp-parity Video Editor — Trim / Crop / Rotate / Mute / Filter / Draw / Text / Emoji / HD.
 * Trim offer: when maxDurationMs set (e.g., 18s status), handles clamp to max and warn.
 */
@Composable
fun VideoEditorDialog(
    uri: Uri,
    durationMs: Long,
    onDone: (exportedUri: Uri, startMs: Long, endMs: Long, muted: Boolean, crop: Rect, rotation: Int) -> Unit,
    onDismiss: () -> Unit,
    maxDurationMs: Long = 0L, // 0 = no cap, e.g., 18_000 for status
) {
    var state by remember(durationMs) {
        mutableStateOf(
            VideoEditorState(
                durationMs = durationMs,
                trimStartMs = 0L,
                trimEndMs = if (maxDurationMs > 0 && durationMs > maxDurationMs) maxDurationMs else durationMs,
            )
        )
    }
    var history by remember { mutableStateOf(listOf<VideoEditorState>()) }
    fun pushHistory() { history = (history + state).takeLast(20) }
    fun undo() { if (history.isNotEmpty()) { state = history.last(); history = history.dropLast(1) } }

    var tool by remember { mutableStateOf(VideoTool.Trim) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("") }

    // Draw state for video (thumbnail overlay only for now)
    var drawColor by remember { mutableStateOf(0xFFFFFFFF.toInt()) }
    var drawStroke by remember { mutableStateOf(2f) }
    var showTextDialog by remember { mutableStateOf(false) }
    var textInput by remember { mutableStateOf("") }
    var textColor by remember { mutableStateOf(0xFFFFFFFF.toInt()) }

    var thumbs by remember { mutableStateOf<List<Bitmap?>>(emptyList()) }
    LaunchedEffect(uri, durationMs) {
        withContext(Dispatchers.IO) {
            val list = mutableListOf<Bitmap?>()
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val count = 10
                for (i in 0 until count) {
                    val us = (durationMs * 1_000L * i / count)
                    val bmp = runCatching { retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }.getOrNull()
                    list.add(bmp)
                }
            } catch (_: Exception) {} finally { runCatching { retriever.release() } }
            thumbs = list
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF0B1120)).padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, null, tint = Color.White) }
                Text("Edit video", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (history.isNotEmpty()) {
                    IconButton(onClick = { undo() }) { Icon(Icons.Rounded.Undo, null, tint = Color.White) }
                }
                if (exporting) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                else TextButton(onClick = {
                    // enforce max duration cap like WhatsApp (auto-trim)
                    if (maxDurationMs > 0 && state.trimmedDuration > maxDurationMs) {
                        progressText = "Trim to ${maxDurationMs/1000}s or less"
                        return@TextButton
                    }
                    exporting = true
                    progressText = "Exporting…"
                    scope.launch(Dispatchers.IO) {
                        val out = exportVideo(context, uri, state)
                        withContext(Dispatchers.Main) {
                            exporting = false
                            if (out != null) {
                                onDone(Uri.fromFile(out), state.trimStartMs, state.effectiveEnd, state.muted, state.cropRect, state.rotationSteps)
                                onDismiss()
                            } else {
                                // no transform needed but trim still applies — return original with trim window
                                // caller will handle trim via player; we still pass back original uri with trimmed window
                                onDone(uri, state.trimStartMs, state.effectiveEnd, state.muted, state.cropRect, state.rotationSteps)
                                onDismiss()
                            }
                        }
                    }
                }) { Text("Done", color = Color(0xFF7C3AED)) }
            }

            // tool selector
            LazyRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(
                    VideoTool.Trim to "Trim",
                    VideoTool.Crop to "Crop",
                    VideoTool.Filter to "Filter",
                    VideoTool.Draw to "Draw",
                    VideoTool.Text to "Text",
                    VideoTool.Emoji to "Emoji"
                )) { (t, label) ->
                    val sel = tool == t
                    Box(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(if (sel) Color(0xFF7C3AED) else Color(0x1AFFFFFF))
                            .clickable { tool = t }.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) { Text(label, color = Color.White, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) }
                }
            }

            // preview
            Box(
                Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF111827)),
                contentAlignment = Alignment.Center
            ) {
                if (thumbs.firstOrNull() != null) {
                    Image(bitmap = thumbs.first()!!.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    // overlay preview for draw/text/emoji on thumbnail (burned on export for photo, preview for video)
                    if (state.overlays.isNotEmpty()) {
                        // simple text overlay count badge
                        Box(Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 3.dp)) {
                            Text("${state.overlays.size} overlay${if (state.overlays.size>1) "s" else ""}", color = Color.White, fontSize = 10.sp)
                        }
                    }
                    Box(Modifier.align(Alignment.BottomCenter).padding(8.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Text(formatMs(state.trimmedDuration) + if (maxDurationMs>0) " / ${formatMs(maxDurationMs)}" else "", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                } else Text("Preview", color = Color(0x66FFFFFF))
            }

            // timeline thumbnails
            LazyRow(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF1E293B)).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(thumbs.size) { idx ->
                    val bmp = thumbs[idx]
                    Box(Modifier.size(width = 40.dp, height = 56.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF0F172A))) {
                        if (bmp != null) Image(bmp.asImageBitmap(), null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
            }

            // tool panels
            when (tool) {
                VideoTool.Trim -> {
                    var sliderStart by remember(state.trimStartMs, state.trimEndMs) { mutableStateOf(state.trimStartMs.toFloat() / (state.durationMs.coerceAtLeast(1).toFloat())) }
                    var sliderEnd by remember(state.trimStartMs, state.trimEndMs) { mutableStateOf(state.effectiveEnd.toFloat() / (state.durationMs.coerceAtLeast(1).toFloat())) }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Start", color = Color.White, fontSize = 12.sp, modifier = Modifier.width(40.dp))
                        Slider(value = sliderStart, onValueChange = { v ->
                            sliderStart = v.coerceIn(0f, sliderEnd - 0.02f)
                            state = state.copy(trimStartMs = (sliderStart * state.durationMs).toLong())
                            // auto-clamp to maxDuration if needed
                            if (maxDurationMs > 0 && state.trimmedDuration > maxDurationMs) {
                                val newEnd = state.trimStartMs + maxDurationMs
                                state = state.copy(trimEndMs = newEnd.coerceAtMost(state.durationMs))
                                sliderEnd = state.effectiveEnd.toFloat() / state.durationMs
                            }
                        }, valueRange = 0f..1f, modifier = Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = Color(0xFF7C3AED), activeTrackColor = Color(0xFF7C3AED)))
                        Text(formatMs(state.trimStartMs), color = Color(0x99FFFFFF), fontSize = 10.sp, modifier = Modifier.padding(start = 6.dp))
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("End", color = Color.White, fontSize = 12.sp, modifier = Modifier.width(40.dp))
                        Slider(value = sliderEnd, onValueChange = { v ->
                            sliderEnd = v.coerceIn(sliderStart + 0.02f, 1f)
                            state = state.copy(trimEndMs = (sliderEnd * state.durationMs).toLong())
                            if (maxDurationMs > 0 && state.trimmedDuration > maxDurationMs) {
                                val newStart = state.effectiveEnd - maxDurationMs
                                state = state.copy(trimStartMs = newStart.coerceAtLeast(0))
                                sliderStart = state.trimStartMs.toFloat() / state.durationMs
                            }
                        }, valueRange = 0f..1f, modifier = Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = Color(0xFF7C3AED), activeTrackColor = Color(0xFF7C3AED)))
                        Text(formatMs(state.effectiveEnd), color = Color(0x99FFFFFF), fontSize = 10.sp, modifier = Modifier.padding(start = 6.dp))
                    }
                    if (maxDurationMs > 0 && state.trimmedDuration > maxDurationMs) {
                        Text("Max ${maxDurationMs/1000}s for status — trim to fit", color = Color(0xFFFF6B6B), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                VideoTool.Crop -> {
                    Text("Crop", color = Color(0x99FFFFFF), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AspectPreset.entries.toList()) { preset ->
                            val sel = state.aspectLock == preset
                            Box(
                                Modifier.clip(RoundedCornerShape(10.dp)).background(if (sel) Color(0xFF7C3AED) else Color(0x1AFFFFFF)).clickable {
                                    pushHistory()
                                    val newRect = state.cropRect.withAspect(preset, androidx.compose.ui.geometry.Size(1f, 1f))
                                    state = state.copy(aspectLock = preset, cropRect = newRect)
                                }.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) { Text(preset.label, color = Color.White, fontSize = 12.sp) }
                        }
                    }
                }
                VideoTool.Filter -> {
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
                VideoTool.Draw -> {
                    Column {
                        Text("Draw on video (burned on export preview)", color = Color(0x99FFFFFF), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                        LazyRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(DrawPalette) { c ->
                                val sel = drawColor == c
                                Box(
                                    Modifier.size(28.dp).clip(CircleShape).background(Color(c))
                                        .border(if (sel) 2.dp else 1.dp, if (sel) Color.White else Color(0x33FFFFFF), CircleShape)
                                        .clickable { drawColor = c }
                                )
                            }
                        }
                        Text("Tap color to draw — draw overlay will be on first frame (full video burn coming)", color = Color(0x66FFFFFF), fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                pushHistory()
                                // Add a sample doodle placeholder — real draw handled as photo
                                val path = DoodlePath(listOf(0.2f to 0.3f, 0.8f to 0.7f), drawColor, drawStroke)
                                val existing = state.overlays.filterIsInstance<Overlay.Doodle>().firstOrNull()
                                val newDoodle = if (existing != null) Overlay.Doodle(existing.paths + path) else Overlay.Doodle(listOf(path))
                                val other = state.overlays.filterNot { it is Overlay.Doodle }
                                state = state.copy(overlays = other + newDoodle)
                            }) { Text("Add line", color = Color.White, fontSize = 11.sp) }
                            TextButton(onClick = { pushHistory(); state = state.copy(overlays = state.overlays.filterNot { it is Overlay.Doodle }) }) { Text("Clear", color = Color(0xFFFF6B6B), fontSize = 11.sp) }
                        }
                    }
                }
                VideoTool.Text -> {
                    Column {
                        TextButton(onClick = { showTextDialog = true }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("+ Add text", color = Color.White) }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                            items(state.overlays.filterIsInstance<Overlay.TextBox>()) { tb ->
                                Box(
                                    Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x1AFFFFFF)).clickable {
                                        pushHistory()
                                        state = state.copy(overlays = state.overlays - tb)
                                    }.padding(horizontal = 10.dp, vertical = 6.dp)
                                ) { Text(tb.text, color = Color(tb.color), fontSize = 12.sp) }
                            }
                        }
                    }
                }
                VideoTool.Emoji -> {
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
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                            items(state.overlays.filterIsInstance<Overlay.Emoji>()) { e ->
                                Box(Modifier.clip(CircleShape).background(Color(0x1AFFFFFF)).clickable {
                                    pushHistory()
                                    state = state.copy(overlays = state.overlays - e)
                                }.padding(6.dp)) { Text(e.emoji, fontSize = 16.sp) }
                            }
                        }
                    }
                }
            }

            // rotate / flip / mute / hd (always visible)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolChip2("Rotate") { pushHistory(); state = state.copy(rotationSteps = state.rotationSteps + 1) }
                ToolChip2("Flip") { pushHistory(); state = state.copy(flipH = !state.flipH) }
                ToolChip2(if (state.muted) "Unmute" else "Mute") { pushHistory(); state = state.copy(muted = !state.muted) }
                ToolChip2(if (state.hd) "HD" else "HD off") { pushHistory(); state = state.copy(hd = !state.hd) }
            }
            if (progressText.isNotBlank()) Text(progressText, color = Color(0x99FFFFFF), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
        }
        if (showTextDialog) {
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
private fun RowScope.ToolChip2(label: String, onClick: () -> Unit) {
    Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Color(0x1AFFFFFF)).clickable(onClick = onClick).padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun formatMs(ms: Long): String {
    val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60)
}

/** Export via Media3 Transformer — trim + crop + rotate/flip + filter/adjust (RgbMatrix) + overlay burn + mute. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
suspend fun exportVideo(context: Context, uri: Uri, state: VideoEditorState): File? = withContext(Dispatchers.IO) {
    try {
        val out = File(context.cacheDir, "video-edit-${System.nanoTime()}.mp4")
        val needTrim = state.trimStartMs > 0 || state.effectiveEnd < state.durationMs
        val needVisual = state.cropRect != Rect(0f, 0f, 1f, 1f) ||
            state.rotationSteps % 4 != 0 || state.flipH ||
            state.filter != ColorFilters.Preset.Original ||
            state.brightness != 0f || state.contrast != 1f || state.saturation != 1f ||
            state.overlays.isNotEmpty() || state.hd
        val needTransform = needTrim || state.muted || needVisual
        if (!needTransform) return@withContext null

        var mediaItemBuilder = MediaItem.Builder().setUri(uri)
        if (needTrim) {
            val clipping = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(state.trimStartMs)
                .setEndPositionMs(state.effectiveEnd)
                .build()
            mediaItemBuilder = mediaItemBuilder.setClippingConfiguration(clipping)
        }
        val mediaItem = mediaItemBuilder.build()

        // Resolve video dimensions for overlay bitmap sizing — best-effort.
        var vidW = 0
        var vidH = 0
        try {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                vidW = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                vidH = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                // Handle rotation swap: Media3 normalizes rotation, but overlay sizing should match storage orientation.
                val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (rot == 90 || rot == 270) {
                    val tmp = vidW; vidW = vidH; vidH = tmp
                }
            } finally { runCatching { r.release() } }
        } catch (_: Exception) {}
        if (vidW <= 0 || vidH <= 0) {
            // Fallback: square-ish placeholder; overlay still burns centered with correct normalized coords
            val aspect = if (state.cropRect != Rect(0f, 0f, 1f, 1f)) {
                val w = state.cropRect.right - state.cropRect.left
                val h = state.cropRect.bottom - state.cropRect.top
                if (h == 0f) 1f else w / h
            } else 1f
            if (aspect >= 1f) { vidW = 1280; vidH = (1280 / aspect).toInt().coerceIn(16, 4096) }
            else { vidH = 1280; vidW = (1280 * aspect).toInt().coerceIn(16, 4096) }
        }

        val videoEffects = buildVideoEffects(
            cropRect = state.cropRect,
            rotationSteps = state.rotationSteps,
            flipH = state.flipH,
            hd = state.hd,
            filter = state.filter,
            filterStrength = state.filterStrength,
            brightness = state.brightness,
            contrast = state.contrast,
            saturation = state.saturation,
            overlays = state.overlays,
            videoWidth = vidW,
            videoHeight = vidH,
        )
        val effects = if (videoEffects.isNotEmpty()) Effects(emptyList(), videoEffects) else Effects.EMPTY

        val editedItem = EditedMediaItem.Builder(mediaItem)
            .setRemoveAudio(state.muted)
            .setEffects(effects)
            .build()
        val done = CompletableDeferred<Boolean>()
        val listener = object : Transformer.Listener {
            override fun onCompleted(composition: TransformerComposition, exportResult: ExportResult) { done.complete(true) }
            override fun onError(composition: TransformerComposition, exportResult: ExportResult, exportException: ExportException) { done.complete(false) }
        }
        val t = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(listener)
            .build()
        withContext(Dispatchers.Main) { t.start(editedItem, out.absolutePath) }
        val ok = done.await()
        if (ok && out.length() > 0) out else null
    } catch (_: Exception) { null }
}
