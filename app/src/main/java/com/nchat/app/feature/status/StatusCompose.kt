package com.nchat.app.feature.status

import android.net.Uri
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.util.MediaPreparer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

// ---------------------------------------------------------------- constants

/** Status media is capped: a long story, not a film. */
const val MAX_STATUS_BYTES = 48 * 1024 * 1024

/** Video status ceiling — 20s (owner decision 2026-12-13), enforced on pick. */
const val MAX_VIDEO_STATUS_MS = 20_000L

/** A status caption is short by design; this is WhatsApp's own ceiling. */
const val MAX_STATUS_TEXT = 700

/** The six-plus-six backgrounds a text status can be written on. */
val TEXT_BACKGROUNDS = listOf(
    "#7C3AED" to Color(0xFF7C3AED),
    "#0EA5E9" to Color(0xFF0EA5E9),
    "#10B981" to Color(0xFF10B981),
    "#F59E0B" to Color(0xFFF59E0B),
    "#EF4444" to Color(0xFFEF4444),
    "#111827" to Color(0xFF111827),
    "#667EEA" to Color(0xFF667EEA),
    "#F093FB" to Color(0xFFF093FB),
    "#A8EDEA" to Color(0xFFA8EDEA),
    "#FF9A9E" to Color(0xFFFF9A9E),
    "#FFECD2" to Color(0xFFFFECD2),
    "#20BF6B" to Color(0xFF20BF6B)
)

/** The five fonts a text status can be written in. */
val TEXT_FONTS = listOf(
    "sans" to (FontFamily.SansSerif to "Sans"),
    "serif" to (FontFamily.Serif to "Serif"),
    "mono" to (FontFamily.Monospace to "Mono"),
    "handwriting" to (FontFamily.Cursive to "Hand"),
    "bold" to (FontFamily.SansSerif to "Bold")
)

fun colorOf(hex: String?): Color =
    TEXT_BACKGROUNDS.firstOrNull { it.first == hex }?.second ?: Color(0xFF7C3AED)

fun fontOf(style: String?): FontFamily = when (style) {
    "serif" -> FontFamily.Serif
    "mono" -> FontFamily.Monospace
    else -> FontFamily.SansSerif
}

internal fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSeconds = ms / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

fun videoDurationMs(context: android.content.Context, uri: Uri): Long = runCatching {
    val retriever = android.media.MediaMetadataRetriever()
    retriever.setDataSource(context, uri)
    val ms = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
        ?.toLongOrNull() ?: 0L
    retriever.release()
    ms
}.getOrDefault(0L)

/** A frame from the clip, so the preview is the actual video and not a black rectangle. */
fun videoFrame(context: android.content.Context, uri: Uri): ImageBitmap? = runCatching {
    val retriever = android.media.MediaMetadataRetriever()
    retriever.setDataSource(context, uri)
    val frame = retriever.getFrameAtTime(1_000_000L)
    retriever.release()
    frame?.asImageBitmap()
}.getOrNull()

// ------------------------------------------------------------------- models

/** A picked photo or video, already prepared and ready to upload. Videos stay on disk in [localFile] to avoid OOM. */
data class PickedStatusMedia(
    val bytes: ByteArray,
    val mimeType: String,
    val fileName: String,
    val isVideo: Boolean,
    val durationMs: Long,
    val preview: ImageBitmap?,
    /** Small JPEG sent as `thumbnail_url`, so viewers see the picture or a video frame at once. */
    val thumbnailBytes: ByteArray? = null,
    /** Original content uri for video playback/trim without re-encoding bytes. */
    val sourceUri: Uri? = null,
    /**
     * The author's mute choice for this clip. The preview's speaker sets it; the upload
     * then carries no audio track at all — only the person posting can mute, and it
     * happens before anything leaves the phone (WhatsApp's rule).
     */
    val muted: Boolean = false,
    /** Prepared draft file on disk (used for videos so raw clips never live in JVM heap). */
    val localFile: java.io.File? = null
) {
    val byteSize: Long get() = localFile?.takeIf { it.isFile }?.length() ?: bytes.size.toLong()
}

/**
 * What one composed post holds while its screens are open — text, picks and
 * per-post choices — living outside any single composable so the editor and the
 * preview can be separate screens that hand the draft to each other. Cleared
 * when the status posts or the author discards it deliberately.
 */
object StatusComposeSession {
    // ── text flow ──
    var text by mutableStateOf("")
    var background by mutableStateOf(TEXT_BACKGROUNDS.first().first)
    var font by mutableStateOf(TEXT_FONTS.first().first)
    /** 0 = start, 1 = center, 2 = end (matches the composer's three chips). */
    var textAlignIndex by mutableStateOf(1)

    // ── media flow ──
    /** Which entry opened the media editor: "camera" or "gallery". */
    var entry by mutableStateOf("gallery")
    val media = mutableStateListOf<PickedStatusMedia>()
    val mediaClientIds = mutableStateListOf<String>()
    var currentIndex by mutableStateOf(0)
    var caption by mutableStateOf("")
    var hd by mutableStateOf(false)
    /** Whether the last capture launched was the video recorder (for Retake). */
    var lastCameraVideo by mutableStateOf(false)

    // ── shared per-post choices ──
    var privacy by mutableStateOf("contacts")
    var audienceIds by mutableStateOf<Set<String>>(emptySet())
    var textClientId by mutableStateOf("")

    val current: PickedStatusMedia? get() = media.getOrNull(currentIndex)

    fun textAlign(): TextAlign = when (textAlignIndex) {
        0 -> TextAlign.Start
        2 -> TextAlign.End
        else -> TextAlign.Center
    }

    private fun newClientId(): String = UUID.randomUUID().toString().replace("-", "")

    /*
     * WhatsApp remembers the last audience a status was shared with and starts
     * the next composer from it (owner decision 4A) — resetting to Contacts
     * could silently widen a restricted post. Stored on this phone only.
     */
    private const val AUDIENCE_PREFS = "nchat_prefs"
    private const val AUDIENCE_KEY = "status_last_audience"

    private fun lastAudience(): Pair<String, Set<String>> {
        val raw = runCatching {
            com.nchat.app.data.ServiceLocator.appContextForMedia()
                ?.getSharedPreferences(AUDIENCE_PREFS, android.content.Context.MODE_PRIVATE)
                ?.getString(AUDIENCE_KEY, null)
        }.getOrNull() ?: return "contacts" to emptySet()
        val privacy = raw.substringBefore('|', "").takeIf { it.isNotBlank() } ?: "contacts"
        val ids = raw.substringAfter('|', "").split(',').filter { it.isNotBlank() }.toSet()
        return privacy to ids
    }

    /** Called after a successful post: this is the audience the next one starts from. */
    fun rememberAudience(privacy: String, audienceIds: Set<String>) {
        runCatching {
            com.nchat.app.data.ServiceLocator.appContextForMedia()
                ?.getSharedPreferences(AUDIENCE_PREFS, android.content.Context.MODE_PRIVATE)?.edit()
                ?.putString(AUDIENCE_KEY, "$privacy|${audienceIds.joinToString(",")}")
                ?.apply()
        }
    }

    /** Opening the text editor: per-post choices reset to the last audience used, the written draft survives. */
    fun startText() {
        val (lastPrivacy, lastIds) = lastAudience()
        privacy = lastPrivacy
        audienceIds = lastIds
        textClientId = newClientId()
    }

    private fun releaseDraft(item: PickedStatusMedia?) {
        val f = item?.localFile ?: return
        if (f.parentFile?.name == "status-draft" && f.name.startsWith("status-draft-")) {
            runCatching { f.delete() }
        }
    }

    /** Opening the media editor: a fresh run of picks for this entry, last audience kept. */
    fun startMedia(entry: String) {
        this.entry = entry
        media.forEach { releaseDraft(it) }
        media.clear()
        mediaClientIds.clear()
        currentIndex = 0
        caption = ""
        hd = false
        val (lastPrivacy, lastIds) = lastAudience()
        privacy = lastPrivacy
        audienceIds = lastIds
    }

    /** The text editor's close button — the draft is thrown away on purpose. */
    fun discardText() {
        text = ""
        textClientId = ""
    }

    /** The media editor's close button — the picks are thrown away on purpose. */
    fun discardMedia() {
        media.forEach { releaseDraft(it) }
        media.clear()
        mediaClientIds.clear()
        currentIndex = 0
        caption = ""
    }

    fun addMedia(item: PickedStatusMedia) {
        media.add(item)
        mediaClientIds.add(newClientId())
        currentIndex = media.lastIndex
    }

    fun removeMediaAt(index: Int) {
        if (index in media.indices) {
            releaseDraft(media[index])
            media.removeAt(index)
            mediaClientIds.removeAt(index)
            if (currentIndex >= media.size) currentIndex = (media.size - 1).coerceAtLeast(0)
        }
    }

    /** Everything is posted — the session starts clean for the next status. */
    fun clearPosted() {
        text = ""
        media.forEach { releaseDraft(it) }
        media.clear()
        mediaClientIds.clear()
        currentIndex = 0
        caption = ""
        hd = false
        privacy = "contacts"
        audienceIds = emptySet()
        textClientId = ""
    }
}

// ------------------------------------------------------------------ prepare

sealed interface PrepareResult {
    data class Ready(val media: PickedStatusMedia) : PrepareResult
    /** Over the 20s ceiling — the caller offers Trim instead of a hard reject. */
    data class TooLong(val durationMs: Long) : PrepareResult
    data object TooLarge : PrepareResult
    data object Unreadable : PrepareResult
}

/**
 * Reads a picked or captured uri into [PickedStatusMedia], off the main thread:
 * duration ceiling, adaptive video re-encode, image compression with the HD
 * toggle, and the 48 MiB cap — the same rules for a single pick and each item
 * of a multi-pick.
 */
suspend fun prepareStatusMedia(
    context: android.content.Context,
    uri: Uri,
    hd: Boolean
): PrepareResult = withContext(Dispatchers.IO) {
    runCatching {
        val mime = context.contentResolver.getType(uri)?.takeIf { it.isNotBlank() } ?: "image/jpeg"
        val isVideo = mime.startsWith("video/")
        if (isVideo) {
            val duration = videoDurationMs(context, uri)
            if (duration > MAX_VIDEO_STATUS_MS) return@runCatching PrepareResult.TooLong(duration)
            val draftDir = java.io.File(context.cacheDir, "status-draft").apply { mkdirs() }
            val draftFile = java.io.File(draftDir, "status-draft-${System.nanoTime()}.mp4")
            val prepared = runCatching {
                com.nchat.app.core.util.prepareVideoToFile(
                    context = context,
                    uri = uri,
                    output = draftFile,
                    maxBytes = MAX_STATUS_BYTES.toLong()
                )
            }.getOrDefault(false)
            if (!prepared || !draftFile.isFile || draftFile.length() <= 0L) {
                draftFile.delete()
                val rawSize = com.nchat.app.core.util.VideoCompressor.describe(context, uri).sizeBytes
                return@runCatching if (rawSize > MAX_STATUS_BYTES) PrepareResult.TooLarge else PrepareResult.Unreadable
            }
            if (draftFile.length() > MAX_STATUS_BYTES) {
                draftFile.delete()
                return@runCatching PrepareResult.TooLarge
            }
            PrepareResult.Ready(
                PickedStatusMedia(
                    bytes = ByteArray(0),
                    mimeType = mime,
                    fileName = "status.mp4",
                    isVideo = true,
                    durationMs = duration,
                    preview = videoFrame(context, uri),
                    thumbnailBytes = MediaPreparer.videoPoster(context, uri),
                    sourceUri = uri,
                    localFile = draftFile
                )
            )
        } else {
            val rawSize = runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            }.getOrDefault(-1L)
            val shouldCompress = MediaPreparer.shouldCompress(mime, rawSize) || hd
            var preparedImage: MediaPreparer.Prepared? = null
            var bytes: ByteArray? = null
            var mimeOut = mime
            var thumb: ByteArray? = null
            if (shouldCompress) {
                preparedImage = MediaPreparer.prepare(context, uri, "status.jpg", hd = hd)
                bytes = preparedImage?.bytes
                mimeOut = preparedImage?.mimeType ?: mime
                thumb = preparedImage?.thumbnail
            }
            if (bytes == null) {
                bytes = try {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                } catch (_: Exception) { null }
            }
            val b = bytes ?: return@runCatching PrepareResult.Unreadable
            if (b.size > MAX_STATUS_BYTES) return@runCatching PrepareResult.TooLarge
            PrepareResult.Ready(
                PickedStatusMedia(
                    bytes = b,
                    mimeType = mimeOut,
                    fileName = preparedImage?.fileName ?: "status.jpg",
                    isVideo = false,
                    durationMs = 0L,
                    preview = android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap(),
                    thumbnailBytes = thumb ?: runCatching { MediaPreparer.videoPoster(context, uri) }.getOrNull(),
                    sourceUri = uri
                )
            )
        }
    }.getOrElse { PrepareResult.Unreadable }
}

// ---------------------------------------------------------- audience picker

/**
 * Who may see this status: everyone (every friend, the account default when it
 * allows status viewing), everyone except some friends, or only some friends —
 * the same three-way choice the server enforces, offered before the preview.
 */
@Composable
fun StatusAudiencePicker(
    privacy: String,
    audienceIds: Set<String>,
    onPrivacyChange: (String) -> Unit,
    onAudienceChange: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val friends = com.nchat.app.data.ServiceLocator.friendRepository.friends
        .collectAsStateWithLifecycle()
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        androidx.compose.material3.Card(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = Color(0xFF111827)),
            modifier = Modifier.fillMaxWidth().padding(NcSpace.lg)
        ) {
            Column(modifier = Modifier.padding(NcSpace.lg)) {
                Text("Who can see this status", color = NcTheme.extra.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(NcSpace.md))
                val selectedMode = if (privacy == "contacts_except" || privacy == "only_share_with") privacy else "contacts"
                listOf(
                    "contacts" to "All friends" to "Everyone on your friend list sees it.",
                    "contacts_except" to "All friends except..." to "Hide it from specific friends.",
                    "only_share_with" to "Only share with..." to "Share with specific friends."
                ).forEach { (pair, description) ->
                    val (value, label) = pair
                    val selected = selectedMode == value
                    androidx.compose.foundation.layout.Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                            .background(
                                if (selected) Brush.linearGradient(NcTheme.extra.brandGradient)
                                else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
                            )
                            .clickable {
                                onPrivacyChange(value)
                                if (value == "contacts") onAudienceChange(emptySet())
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = label,
                                color = if (selected) Color.White else NcTheme.extra.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            )
                            if (selected) {
                                Box(
                                    modifier = Modifier.size(20.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.White),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("✓", color = androidx.compose.material3.MaterialTheme.colorScheme.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Text(
                            text = description,
                            color = if (selected) Color.White.copy(alpha = 0.85f) else NcTheme.extra.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (selectedMode != "contacts") {
                    androidx.compose.foundation.lazy.LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                        items(friends.value.size) { index ->
                            val friend = friends.value[index]
                            val isChecked = friend.id in audienceIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onAudienceChange(
                                            if (isChecked) audienceIds - friend.id else audienceIds + friend.id
                                        )
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                androidx.compose.foundation.layout.Column(modifier = Modifier.weight(1f)) {
                                    Text(friend.name, color = NcTheme.extra.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                    friend.handle?.takeIf { it.isNotBlank() }?.let {
                                        Text("@$it", color = NcTheme.extra.textSecondary, fontSize = 12.sp)
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(
                                            if (isChecked) Brush.linearGradient(NcTheme.extra.brandGradient)
                                            else Brush.linearGradient(
                                                listOf(
                                                    androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant,
                                                    androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
                                                )
                                            )
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isChecked) Text("✓", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(NcSpace.sm))
                }
                Spacer(modifier = Modifier.height(NcSpace.xs))
                androidx.compose.material3.TextButton(onClick = onDismiss) {
                    Text("Cancel", color = NcTheme.extra.textSecondary)
                }
            }
        }
    }
}

// -------------------------------------------------------------- preview video

/**
 * The composer/preview player for one local clip: play/pause, seek, mute and
 * the Trim entry — a local uri, so no network is involved.
 *
 * The mute choice is [muted]/[onMutedChange]: it belongs to the pick in
 * [StatusComposeSession], so the same flag the author taps here travels to the
 * upload, which then carries no audio at all.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun StatusPreviewVideo(
    uri: Uri,
    durationMs: Long,
    onTrim: (() -> Unit)? = null,
    muted: Boolean,
    onMutedChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var isPlaying by androidx.compose.runtime.remember(uri) { mutableStateOf(false) }
    var progress by androidx.compose.runtime.remember(uri) { mutableStateOf(0f) }
    var player by androidx.compose.runtime.remember(uri) { mutableStateOf<ExoPlayer?>(null) }
    androidx.compose.runtime.DisposableEffect(uri) {
        val exo = ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            volume = if (muted) 0f else 1f
            prepare()
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            })
        }
        player = exo
        onDispose { exo.release(); player = null }
    }
    androidx.compose.runtime.LaunchedEffect(player, isPlaying) {
        while (true) {
            val p = player
            if (p != null && isPlaying) {
                val dur = p.duration
                if (dur > 0 && dur != C.TIME_UNSET) {
                    progress = p.currentPosition.toFloat() / dur
                }
            }
            kotlinx.coroutines.delay(100)
        }
    }
    androidx.compose.runtime.LaunchedEffect(muted) { player?.volume = if (muted) 0f else 1f }
    Box(modifier = Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        val active = player
        if (active != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT)
                        this.player = active
                    }
                },
                update = { it.player = active }
            )
        }
        // Center play/pause
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(Color(0x66000000))
                .clickable { val p = player ?: return@clickable; if (p.isPlaying) p.pause() else p.play() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (isPlaying) Icons.Rounded.PlayArrow else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
        // Bottom controls: seek + mute (+ Trim when the caller wants it)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color(0x66000000))
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                    contentDescription = if (muted) "Unmute video" else "Mute video",
                    tint = if (muted) Color(0xFFF59E0B) else Color.White,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { onMutedChange(!muted) }
                )
                Slider(
                    value = progress,
                    onValueChange = {
                        progress = it
                        val p = player
                        if (p != null && p.duration > 0) p.seekTo((it * p.duration).toLong())
                    },
                    modifier = Modifier.weight(1f)
                )
                Text(
                    formatDuration(
                        (progress * (player?.duration?.takeIf { it != C.TIME_UNSET } ?: durationMs)).toLong()
                    ),
                    color = Color.White,
                    fontSize = 10.sp
                )
            }
            if (onTrim != null && durationMs > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                        .background(Color(0xFF7C3AED))
                        .clickable { player?.pause(); onTrim() }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Trim to 20s", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
