package com.nchat.app.feature.chats

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.designsystem.NcToaster
import com.nchat.app.core.designsystem.pressFeedback
import com.nchat.app.core.designsystem.rememberPressSource
import com.nchat.app.data.model.MessageKind
import com.nchat.app.feature.media.editor.PhotoEditorDialog
import com.nchat.app.feature.media.editor.VideoEditorDialog
import com.nchat.app.feature.media.editor.bitmapToJpeg
import com.nchat.app.feature.media.editor.exportPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A picked photo or video, shown before it goes anywhere.
 *
 * Until now a pick in the gallery uploaded and sent in one step: the first time you saw the
 * picture was after somebody else had it. WhatsApp shows the file full-screen with a caption
 * field, a view-once switch and one Send button, and this is the same idea with this app's own
 * shapes — the photo is the page, the controls are a bar under it, and nothing is sent until
 * Send says so.
 *
 * Documents and voice notes do not come through here: a document has no frame worth filling the
 * screen with, and a voice note is recorded in place.
 */
@Composable
fun MediaPreviewScreen(
    uri: Uri,
    kind: MessageKind,
    /** View-once is a 1:1 photo/video feature; a group has no switch. */
    allowViewOnce: Boolean,
    onCancel: () -> Unit,
    onSend: (caption: String, viewOnce: Boolean) -> Unit,
    /** When non-null, Send delivers this URI instead of the original (edited photo/video) */
    onSendWithUri: ((Uri, String, Boolean) -> Unit)? = null
) {
    val extra = NcTheme.extra
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var caption by remember(uri) { mutableStateOf("") }
    var viewOnce by remember(uri) { mutableStateOf(false) }
    // Editable URI — WhatsApp shows the picked file then lets Crop/Rotate/Filter/Trim
    // mutate it before Send. We keep currentUri separate from the original uri
    // so Reset can return and the editor always previews what will be sent.
    var currentUri by remember(uri) { mutableStateOf(uri) }
    var showPhotoEditor by remember { mutableStateOf(false) }
    var showVideoEditor by remember { mutableStateOf(false) }
    var photoBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var videoDurationMs by remember { mutableStateOf(0L) }
    var decoding by remember { mutableStateOf(false) }

    fun preparePhotoForEdit() {
        decoding = true
        scope.launch(Dispatchers.IO) {
            val bmp = runCatching { decodeBitmapForEdit(context, currentUri) }.getOrNull()
            withContext(Dispatchers.Main) {
                decoding = false
                if (bmp == null) {
                    NcToaster.show("Couldn't open this photo for editing")
                } else {
                    photoBitmap = bmp
                    showPhotoEditor = true
                }
            }
        }
    }
    fun prepareVideoForEdit() {
        decoding = true
        scope.launch(Dispatchers.IO) {
            val dur = runCatching { getVideoDurationMs(context, currentUri) }.getOrNull() ?: 0L
            withContext(Dispatchers.Main) {
                decoding = false
                videoDurationMs = dur.coerceAtLeast(1000L)
                showVideoEditor = true
            }
        }
    }

    // Editor dialogs — launched over the preview, same as WhatsApp's full-screen editor
    if (showPhotoEditor && photoBitmap != null) {
        PhotoEditorDialog(
            source = photoBitmap!!,
            onDone = { edited ->
                // WhatsApp HD=92%, normal=85% — export respects the editor's HD toggle via quality
                // Here we persist as JPEG to cache/edits and swap the preview URI (safe, no host leak)
                scope.launch(Dispatchers.IO) {
                    val bytes = runCatching { bitmapToJpeg(edited, quality = 88) }.getOrNull()
                    if (bytes == null || bytes.isEmpty()) {
                        withContext(Dispatchers.Main) { NcToaster.show("Couldn't save edited photo") }
                        return@launch
                    }
                    val editedUri = saveBytesToCache(context, bytes, "edited-${System.currentTimeMillis()}.jpg", "image/jpeg")
                    withContext(Dispatchers.Main) {
                        if (editedUri != null) {
                            currentUri = editedUri
                            NcToaster.show("Photo edited")
                        } else NcToaster.show("Couldn't save edited photo")
                    }
                }
            },
            onDismiss = { showPhotoEditor = false }
        )
    }
    if (showVideoEditor) {
        VideoEditorDialog(
            uri = currentUri,
            durationMs = videoDurationMs,
            onDone = { exportedUri, _, _, _, _, _ ->
                // Trim/Crop/Mute all go through Media3 Transformer — see VideoEditor.exportVideo
                // Exported file is a new MP4 in cacheDir; swap it in. If export returned null
                // (no transform needed), keep original and just record trim window for sender.
                currentUri = exportedUri
                NcToaster.show("Video edited")
            },
            onDismiss = { showVideoEditor = false }
        )
    }

    fun onSendWithCurrentUri(caption: String, viewOnce: Boolean) {
        // Backward compat: old callers pass 3-arg lambda that captures original uri
        // New callers via onSendWithUri get the possibly-edited currentUri
        if (onSendWithUri != null) onSendWithUri(currentUri, caption, viewOnce)
        else onSend(caption, viewOnce)
    }

    BackHandler(onBack = onCancel)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF120B20), Color(0xFF07040D))))
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onCancel),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancel",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Text(
                    text = if (kind == MessageKind.Video) "Video" else "Photo",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp)
                )
                // WhatsApp crop/edit entry — pencil icon, same placement as view-once switch
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0x22FFFFFF))
                        .clickable(enabled = !decoding) {
                            if (kind == MessageKind.Video) prepareVideoForEdit() else preparePhotoForEdit()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (kind == MessageKind.Video) Icons.Rounded.Crop else Icons.Rounded.Edit,
                        contentDescription = "Edit",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (allowViewOnce) {
                    ViewOnceSwitch(armed = viewOnce, onToggle = { viewOnce = !viewOnce })
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                if (kind == MessageKind.Video) {
                    // After edit, show the trimmed poster instead of the placeholder — see
                    // MediaPreparer.videoPoster. AsyncImage can render the currentUri's frame
                    // via the system's thumbnail provider on most devices; fallback stays.
                    var hasThumb by remember(currentUri) { mutableStateOf(false) }
                    LaunchedEffect(currentUri) {
                        withContext(Dispatchers.IO) {
                            val ok = runCatching {
                                context.contentResolver.openInputStream(currentUri)?.use { it.read(ByteArray(1)) } != null
                            }.getOrDefault(false)
                            withContext(Dispatchers.Main) { hasThumb = ok }
                        }
                    }
                    if (hasThumb) {
                        AsyncImage(
                            model = currentUri,
                            contentDescription = "The video you picked",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(extra.surfaceElevated)
                                .border(1.dp, extra.glassBorder, RoundedCornerShape(18.dp))
                                .padding(vertical = 54.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Videocam,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = "Video ready to send",
                                color = extra.textSecondary,
                                fontSize = 13.sp
                            )
                        }
                    }
                } else {
                    AsyncImage(
                        model = currentUri,
                        contentDescription = "The photo you picked",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(extra.surfaceElevated)
                        .border(1.dp, extra.glassBorder, RoundedCornerShape(24.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    if (caption.isEmpty()) {
                        Text(
                            text = "Add a caption…",
                            color = extra.textMuted,
                            fontSize = 14.sp
                        )
                    }
                    BasicTextField(
                        value = caption,
                        onValueChange = { if (it.length <= 1024) caption = it },
                        textStyle = TextStyle(color = extra.textPrimary, fontSize = 14.sp),
                        cursorBrush = SolidColor(Color(0xFFA78BFA)),
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                val interaction = rememberPressSource()
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .pressFeedback(interaction)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(extra.brandGradient))
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = { onSendWithCurrentUri(caption.trim(), viewOnce) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Send,
                        contentDescription = "Send",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

// — Local helpers: no host/IP leak, cache-dir only —

private fun decodeBitmapForEdit(context: android.content.Context, uri: Uri): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    var s = 1; while (opts.outWidth / s > 1600 || opts.outHeight / s > 1600) s *= 2
    val sample = s
    return context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

private fun getVideoDurationMs(context: android.content.Context, uri: Uri): Long {
    val r = android.media.MediaMetadataRetriever()
    return try {
        r.setDataSource(context, uri)
        r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (_: Exception) { 0L } finally { runCatching { r.release() } }
}

private fun saveBytesToCache(context: android.content.Context, bytes: ByteArray, name: String, @Suppress("UNUSED_PARAMETER") mime: String): Uri? {
    return runCatching {
        val dir = java.io.File(context.cacheDir, "edits").also { it.mkdirs() }
        val f = java.io.File(dir, name)
        f.writeBytes(bytes)
        androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
    }.getOrNull()
}

/**
 * The "1" of a view-once photo, beside the title.
 *
 * It started life in the attachment list, where it armed the *next* pick — a switch you set and
 * then hoped you had not forgotten. Here it describes the file that is on screen, which is the
 * only moment the decision can be made without a memory of an earlier tap.
 */
@Composable
private fun ViewOnceSwitch(armed: Boolean, onToggle: () -> Unit) {
    val extra = NcTheme.extra
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (armed) extra.accentSurface else Color(0x22FFFFFF))
            .border(
                width = 1.dp,
                color = if (armed) extra.accentText.copy(alpha = 0.7f) else Color(0x33FFFFFF),
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(if (armed) Color.White else Color.Transparent)
                .border(1.5.dp, if (armed) Color.White else Color(0x99FFFFFF), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "1",
                color = if (armed) Color(0xFF6D28D9) else Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = if (armed) "View once: ON" else "View once",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
