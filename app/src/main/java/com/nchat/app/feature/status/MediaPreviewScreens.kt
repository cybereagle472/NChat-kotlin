package com.nchat.app.feature.status

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.nchat.app.core.util.StatusVideoEditor
import com.nchat.app.data.model.Friend
import com.nchat.app.data.model.FriendRelation
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * Photo Preview — full photo, X top-left (with discard confirmation), optional batch stepper,
 * bottom editable caption + real contact-audience pill + pink send.
 */
@Composable
fun PhotoPreviewScreen(
    photoUrl: String,
    caption: String = "",
    onCaptionChange: (String) -> Unit = {},
    audience: StatusAudience = StatusAudience(),
    onAudienceClick: () -> Unit = {},
    stepLabel: String? = null,
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
    busy: Boolean = false,
    busyLabel: String? = null,
    error: String? = null,
    onRetry: (() -> Unit)? = null,
    onClose: () -> Unit,
    onSend: (String) -> Unit = {}
) {
    var discard by remember { mutableStateOf(false) }
    fun requestClose() {
        if (!busy && caption.isNotBlank()) discard = true else if (!busy) onClose()
    }
    BackHandler { requestClose() }
    if (discard) {
        ConfirmDiscardDiscardContinue(
            onDiscard = { discard = false; onClose() },
            onContinue = { discard = false }
        )
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AsyncImage(
            model = photoUrl,
            contentDescription = "Selected photo",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit
        )
        PreviewTopBar(
            title = stepLabel,
            onPrevious = onPrevious,
            onNext = onNext,
            busy = busy,
            onClose = ::requestClose
        )
        PreviewBottomBar(
            caption = caption,
            onCaptionChange = onCaptionChange,
            audience = audience,
            onAudienceClick = onAudienceClick,
            busy = busy,
            busyLabel = busyLabel,
            error = error,
            onRetry = onRetry,
            sendEnabled = !busy,
            onSend = { onSend(caption.trim()) }
        )
    }
}

/**
 * Video Preview — real ExoPlayer playback inside the chosen window, real duration and frames,
 * an 18-second trim range plus mute, editable caption and the shared audience pill.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoPreviewScreen(
    videoUrl: String,
    caption: String = "",
    onCaptionChange: (String) -> Unit = {},
    trim: StatusTrim = StatusTrim(0L, STATUS_VIDEO_MAX_MS),
    onTrimChange: (StatusTrim) -> Unit = {},
    audience: StatusAudience = StatusAudience(),
    onAudienceClick: () -> Unit = {},
    stepLabel: String? = null,
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
    busy: Boolean = false,
    busyLabel: String? = null,
    error: String? = null,
    onRetry: (() -> Unit)? = null,
    onClose: () -> Unit,
    onSend: (String, StatusTrim) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val sourceUri = remember(videoUrl) { Uri.parse(videoUrl) }
    var durationMs by remember(videoUrl) { mutableLongStateOf(0L) }
    var frames by remember(videoUrl) { mutableStateOf(StatusVideoPreviewInfoPreview.empty) }
    var discard by remember { mutableStateOf(false) }

    LaunchedEffect(videoUrl) {
        val info = StatusVideoEditor.inspect(context, sourceUri)
        frames = info.frames
        if (info.durationMs > 0L) {
            durationMs = info.durationMs
            onTrimChange(trim.moveWindow(trim.startMs, info.durationMs).let { window ->
                if (info.durationMs <= STATUS_VIDEO_MAX_MS && trim.endMs > info.durationMs) {
                    StatusTrim.forDuration(info.durationMs).copy(muted = trim.muted)
                } else window
            })
        }
    }

    val player = remember(videoUrl) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(sourceUri))
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val known = player.duration
                if (playbackState == Player.STATE_READY && known > 0L && durationMs <= 0L) {
                    durationMs = known
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            runCatching { player.release() }
        }
    }
    LaunchedEffect(trim, durationMs) {
        player.volume = if (trim.muted || busy) 0f else 1f
        if (busy) player.pause() else {
            runCatching { player.seekTo(trim.startMs) }
            player.playWhenReady = true
        }
    }
    // Loop inside [startMs, endMs): ExoPlayer has no per-window looping on its own, and clipping
    // the MediaItem on every slider frame would recreate the decoder while dragging.
    LaunchedEffect(player, trim.startMs, trim.endMs, busy) {
        while (!busy) {
            val position = runCatching { player.currentPosition }.getOrDefault(0L)
            if (position >= trim.endMs - 40L || position < trim.startMs - 300L) {
                runCatching { player.seekTo(trim.startMs) }
            }
            delay(80L)
        }
    }

    fun requestClose() {
        if (busy) return
        if (caption.isNotBlank() || trim.startMs > 0L || trim.muted) discard = true else onClose()
    }
    BackHandler { requestClose() }
    if (discard) {
        ConfirmDiscardDiscardContinue(
            onDiscard = { discard = false; onClose() },
            onContinue = { discard = false }
        )
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    this.player = player
                }
            }
        )

        PreviewTopBar(
            title = stepLabel,
            onPrevious = onPrevious,
            onNext = onNext,
            busy = busy,
            onClose = ::requestClose,
            trailing = {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0xCC1A0D2E))
                        .clickable(enabled = !busy) { onTrimChange(trim.copy(muted = !trim.muted)) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (trim.muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                        contentDescription = if (trim.muted) "Unmute video" else "Mute video",
                        tint = if (trim.muted) Color(0xFFFFD54F) else Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color(0xE61A0D2E))
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${formatClockMs(trim.startMs)} – ${formatClockMs(trim.endMs)} · ${formatClockMs(trim.lengthMs)} selected",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (durationMs > 0L) {
                        if (durationMs > STATUS_VIDEO_MAX_MS) "Max 18s · clip ${formatClockMs(durationMs)}" else "Clip ${formatClockMs(durationMs)}"
                    } else {
                        "Max 18s"
                    },
                    color = Color(0xFFC4B5FD),
                    fontSize = 11.sp
                )
            }

            // Real frames from this clip behind the range slider.
            Box(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                if (frames.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        frames.forEach { frame ->
                            androidx.compose.foundation.Image(
                                bitmap = frame,
                                contentDescription = null,
                                modifier = Modifier.weight(1f).height(42.dp),
                                contentScale = ContentScale.Crop
                            )
                        }
                    }
                }
                // Keep both thumbs inside valueRange even on the frame where the real duration
                // arrives before the parent's updated trim recomposes.
                val sliderUpper = maxOf(
                    if (durationMs > 0L) durationMs else STATUS_VIDEO_MAX_MS,
                    trim.endMs,
                    trim.startMs + 1L
                ).toFloat()
                val sliderStart = trim.startMs.toFloat().coerceIn(0f, sliderUpper - 1f)
                val sliderEnd = trim.endMs.toFloat().coerceIn(sliderStart + 1f, sliderUpper)
                RangeSlider(
                    value = sliderStart..sliderEnd,
                    onValueChange = { range ->
                        if (busy || durationMs <= 0L) return@RangeSlider
                        val startMoved = abs(range.start - trim.startMs.toFloat()) >=
                            abs(range.endInclusive - trim.endMs.toFloat())
                        val next = if (startMoved) {
                            trim.withStart(range.start.toLong())
                        } else {
                            trim.withEnd(range.endInclusive.toLong(), durationMs)
                        }
                        onTrimChange(next.moveWindow(next.startMs, durationMs))
                    },
                    valueRange = 0f..sliderUpper,
                    enabled = !busy && durationMs > 1_000L,
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                )
            }

            Spacer(Modifier.height(8.dp))
            PreviewBottomBar(
                caption = caption,
                onCaptionChange = onCaptionChange,
                audience = audience,
                onAudienceClick = onAudienceClick,
                busy = busy,
                busyLabel = busyLabel,
                error = error,
                onRetry = onRetry,
                sendEnabled = !busy && trim.isValid,
                onSend = { if (trim.isValid) onSend(caption.trim(), trim) },
                embedded = true
            )
        }
    }
}

private object StatusVideoPreviewInfoPreview {
    val empty: List<androidx.compose.ui.graphics.ImageBitmap> = emptyList()
}



@Composable
private fun PreviewTopBar(
    title: String?,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    busy: Boolean,
    onClose: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color(0xCC1A0D2E))
                .clickable(enabled = !busy, onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Close, "Close", tint = Color.White, modifier = Modifier.size(22.dp))
        }
        if (title != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xCC1A0D2E))
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                if (onPrevious != null) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).clickable(enabled = !busy, onClick = onPrevious),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.ChevronLeft, "Previous update", tint = Color.White, modifier = Modifier.size(20.dp)) }
                }
                Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                if (onNext != null) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).clickable(enabled = !busy, onClick = onNext),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.ChevronRight, "Next update", tint = Color.White, modifier = Modifier.size(20.dp)) }
                }
            }
        }
        if (trailing != null) trailing() else Spacer(Modifier.size(40.dp))
    }
}

@Composable
private fun PreviewBottomBar(
    caption: String,
    onCaptionChange: (String) -> Unit,
    audience: StatusAudience,
    onAudienceClick: () -> Unit,
    busy: Boolean,
    busyLabel: String?,
    error: String?,
    onRetry: (() -> Unit)?,
    sendEnabled: Boolean,
    onSend: () -> Unit,
    embedded: Boolean = false
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (embedded) Modifier else Modifier.background(Color(0xE61A0D2E)).navigationBarsPadding().padding(12.dp))
    ) {
        if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                CircularProgressIndicator(Modifier.size(16.dp), color = Color(0xFFE93A8D), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(busyLabel ?: "Preparing…", color = Color.White, fontSize = 12.sp)
            }
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), color = Color(0xFFE93A8D))
        }
        if (error != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x44DC2626))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(error, color = Color(0xFFFECACA), fontSize = 12.sp, modifier = Modifier.weight(1f))
                if (onRetry != null) {
                    TextButton(onClick = onRetry, enabled = !busy) { Text("Retry", color = Color.White, fontSize = 12.sp) }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BasicTextField(
                value = caption,
                onValueChange = { if (it.length <= STATUS_CAPTION_MAX_CHARS) onCaptionChange(it) },
                enabled = !busy,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF2A1A4A))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White, fontSize = 14.sp),
                cursorBrush = SolidColor(Color.White),
                maxLines = 3,
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (caption.isEmpty()) Text("Add a caption…", color = Color(0xFFA79DC9), fontSize = 14.sp)
                        inner()
                    }
                }
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (sendEnabled) Color(0xFFE93A8D) else Color(0x66E93A8D))
                    .clickable(enabled = sendEnabled, onClick = onSend),
                contentAlignment = Alignment.Center
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Text("→", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Box(
            modifier = Modifier
                .padding(top = 8.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF2A1A4A))
                .clickable(enabled = !busy, onClick = onAudienceClick)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = "Status · ${audience.summary()}",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Active friends only — deleted accounts and pending requests are never selectable. */
internal fun selectableStatusFriends(friends: List<Friend>): List<Friend> = friends
    .filter { !it.deleted && it.id.isNotBlank() && it.relation == FriendRelation.Friend }
    .distinctBy { it.id }
    .sortedBy { it.name.lowercase() }

/**
 * The one audience picker used by Text, Photo and Video editors:
 * My contacts / My contacts except… / Only share with… (never Everyone).
 */
@Composable
fun StatusAudienceDialog(
    initial: StatusAudience,
    friends: List<Friend>,
    onDismiss: () -> Unit,
    onConfirm: (StatusAudience) -> Unit
) {
    val activeFriends = remember(friends) { selectableStatusFriends(friends) }
    val friendIds = remember(activeFriends) { activeFriends.map { it.id }.toSet() }
    val restored = remember(initial, friendIds) { initial.normalized(friendIds) }
    var kind by remember { mutableStateOf(restored.kind) }
    var selected by remember { mutableStateOf(restored.selectedIds.toSet()) }
    var query by remember { mutableStateOf("") }

    val shown = remember(activeFriends, query) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) activeFriends
        else activeFriends.filter { it.name.lowercase().contains(needle) || it.handle.lowercase().contains(needle) }
    }
    val ready = kind == StatusAudienceKind.Contacts || selected.isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Status privacy") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                StatusAudienceKind.entries.forEach { option ->
                    val checked = kind == option
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { kind = option }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (checked) "●" else "○",
                            color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 16.sp,
                            modifier = Modifier.width(24.dp)
                        )
                        Text(
                            text = when (option) {
                                StatusAudienceKind.Contacts -> option.label
                                StatusAudienceKind.ContactsExcept -> if (kind == option && selected.isNotEmpty()) "${option.label} (${selected.size})" else option.label
                                StatusAudienceKind.OnlyShareWith -> if (kind == option && selected.isNotEmpty()) "${option.label} (${selected.size})" else option.label
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }

                if (kind != StatusAudienceKind.Contacts) {
                    Text(
                        text = if (kind == StatusAudienceKind.ContactsExcept) {
                            "Checked contacts won't see your updates."
                        } else {
                            "Only checked contacts will see your updates."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp, bottom = 6.dp)
                    )
                    if (activeFriends.isEmpty()) {
                        Text(
                            "You have no contacts to select yet.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        if (activeFriends.size > 6) {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                label = { Text("Search contacts") },
                                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
                            )
                        }
                        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                            items(shown, key = { it.id }) { friend ->
                                val isChecked = friend.id in selected
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selected = if (isChecked) selected - friend.id else selected + friend.id
                                        }
                                        .padding(vertical = 6.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { check ->
                                            selected = if (check) selected + friend.id else selected - friend.id
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            friend.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (friend.handle.isNotBlank()) {
                                            Text(
                                                friend.handle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (selected.isEmpty()) {
                            Text(
                                "Select at least 1 contact.",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = ready,
                onClick = {
                    val ordered = activeFriends.map { it.id }.filter { it in selected }
                    onConfirm(StatusAudience(kind, if (kind == StatusAudienceKind.Contacts) emptyList() else ordered))
                }
            ) { Text("Done") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
internal fun ConfirmDiscardDiscardContinue(onDiscard: () -> Unit, onContinue: () -> Unit) {
    AlertDialog(
        onDismissRequest = onContinue,
        title = { Text("Discard?") },
        text = { Text("Your changes will be lost.") },
        confirmButton = { TextButton(onClick = onDiscard) { Text("Discard", color = Color(0xFFDC2626)) } },
        dismissButton = { TextButton(onClick = onContinue) { Text("Continue") } }
    )
}
