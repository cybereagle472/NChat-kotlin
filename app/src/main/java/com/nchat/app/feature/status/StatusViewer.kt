@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nchat.app.feature.status

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Reply
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import com.nchat.app.core.designsystem.NcAvatar
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcToaster
import com.nchat.app.data.model.StatusUpdate
import com.nchat.app.network.MediaFiles
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import java.io.File

/** How long a text or photo status stays before it advances, as WhatsApp does. */
private const val STATUS_DURATION_MS = 5_000

/**
 * Full-screen story viewer.
 *
 * Text, photo and **video** are all played here, and each one advances on its own clock: a text
 * or photo status for five seconds (starting only once the photo is actually on screen), a
 * video for exactly its own length. Videos stream progressively through ExoPlayer over the
 * authenticated client with a disk cache — playback starts as soon as enough has arrived and
 * the segment bar follows the player's position, so it stalls while buffering and only ever
 * advances while the clip is playing, like WhatsApp. (It used to download the whole clip
 * first, which on a slow connection meant a long spinner before anything played.)
 *
 * Sound is on by default and can be muted with the speaker button; muting is remembered for the
 * whole session, because a status is watched in a row and nobody wants to mute five clips.
 *
 * Watching your **own** status shows an eye with that segment's view count (bottom-left,
 * WhatsApp-style): each update — text, photo or video — lists who saw *it*, via [loadViewers].
 */
@Composable
fun StatusViewer(
    statuses: List<StatusUpdate>,
    startIndex: Int,
    onViewed: (String) -> Unit,
    onClose: () -> Unit,
    onDelete: (StatusUpdate) -> Unit = {},
    /** Replying to somebody's status opens your chat with them — the message is a normal one. */
    onReply: (StatusUpdate) -> Unit = {},
    /** Who watched one of my updates, by its own id (`GET /status/:id/views`). */
    loadViewers: suspend (String) -> List<com.nchat.app.data.model.StatusViewer> = { emptyList() }
) {
    if (statuses.isEmpty()) return

    var index by remember { mutableIntStateOf(startIndex.coerceIn(0, statuses.lastIndex)) }
    // Effects and the player outlive the composition that started them; they move the run
    // through these holders, which always read the index that is showing now.
    val indexState = rememberUpdatedState(index)
    val progress = remember { Animatable(0f) }
    var paused by remember { mutableStateOf(false) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var muted by remember { mutableStateOf(false) }
    val dismissThreshold = with(androidx.compose.ui.platform.LocalDensity.current) { 96.dp.toPx() }
    val current = statuses.getOrNull(index) ?: return
    /** Video segments take their progress from the player, not from the timer. */
    var videoProgress by remember(current.id) { mutableFloatStateOf(0f) }
    /** A photo's clock starts when the photo is on screen, not while it is still arriving. */
    var photoReady by remember(current.id) { mutableStateOf(false) }

    var viewersFor by remember { mutableStateOf<StatusUpdate?>(null) }
    var viewers by remember { mutableStateOf<List<com.nchat.app.data.model.StatusViewer>>(emptyList()) }
    LaunchedEffect(viewersFor) {
        val target = viewersFor ?: return@LaunchedEffect
        viewers = loadViewers(target.id)
    }

    val url = current.contentUrl
    val isVideo = current.contentType.equals("video", ignoreCase = true) && !url.isNullOrBlank()
    val isPhoto = (current.contentType.equals("image", ignoreCase = true) ||
        current.contentType.equals("photo", ignoreCase = true)) && !url.isNullOrBlank()

    fun advanceAt(position: Int) {
        if (position < statuses.lastIndex) index = position + 1 else onClose()
    }

    fun advance() = advanceAt(indexState.value)

    fun rewind() {
        if (indexState.value > 0) index = indexState.value - 1 else onClose()
    }

    // The player is a separate, long-lived object that reports for as long as it plays; these
    // holders always call the newest composition's behaviour, and drop reports that belong to
    // an update the viewer has already left (a late “ended” must not skip the next one).
    val progressUpdate = rememberUpdatedState<(Float) -> Unit> { fraction ->
        if (statuses.getOrNull(indexState.value)?.id == current.id) videoProgress = fraction
    }
    val finishUpdate = rememberUpdatedState<() -> Unit> {
        if (statuses.getOrNull(indexState.value)?.id == current.id) {
            advanceAt(indexState.value)
        }
    }
    val failureUpdate = rememberUpdatedState<() -> Unit> {
        if (statuses.getOrNull(indexState.value)?.id == current.id) {
            NcToaster.show("Couldn't play this video")
            advanceAt(indexState.value)
        }
    }

    // A new item starts unread-to-read and from the beginning. The reset is keyed on the
    // update's own id, so re-reading the same update later in the run starts it over too.
    LaunchedEffect(current.id) {
        onViewed(current.id)
        progress.snapTo(0f)
        videoProgress = 0f
        photoReady = false
    }

    // The photo's “it is on screen” arrives asynchronously and may land after the viewer moved
    // on; it only concerns the update it was reported for.
    val markPhotoReady = rememberUpdatedState<() -> Unit> {
        if (statuses.getOrNull(indexState.value)?.id == current.id) photoReady = true
    }

    // A viewer opened just before the 24-hour boundary must not keep the status visible past it.
    LaunchedEffect(current.id, current.expiresAt) {
        val remaining = current.expiresAt - System.currentTimeMillis()
        if (remaining <= 0L) advance() else {
            delay(remaining)
            advance()
        }
    }

    // Reference nchat-friends: pause while viewers list open, like WhatsApp - user's attention is on that UI
    // The timer only drives text and photos, and a photo only once it has arrived; a video is
    // measured by the player below.
    LaunchedEffect(index, paused, isVideo, photoReady, viewersFor) {
        if (paused || viewersFor != null || isVideo || (isPhoto && !photoReady)) return@LaunchedEffect
        val remaining = ((1f - progress.value) * STATUS_DURATION_MS).toInt().coerceAtLeast(1)
        progress.animateTo(1f, tween(remaining, easing = LinearEasing))
        if (progress.value >= 1f) advance()
    }

    // WhatsApp-style: hold to pause with visual feedback, tap edges to navigate, center tap toggles
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = dragOffset }
            .background(Color.Black)
            .pointerInput(index, isVideo) {
                detectTapGestures(
                    onPress = {
                        // Hold anywhere pauses — WhatsApp behavior
                        paused = true
                        tryAwaitRelease()
                        paused = false
                    },
                    onTap = { offset ->
                        val width = size.width.toFloat()
                        when {
                            offset.x <= width * 0.3f -> rewind()
                            offset.x >= width * 0.7f -> advance()
                            else -> {
                                // Center tap toggles pause for photo/video — show control
                                if (isVideo || isPhoto) paused = !paused
                            }
                        }
                    }
                )
            }
            .pointerInput(index) {
                detectVerticalDragGestures(
                    onDragStart = { paused = true },
                    onDragEnd = {
                        if (dragOffset > dismissThreshold) onClose() else {
                            dragOffset = 0f
                            paused = false
                        }
                    },
                    onDragCancel = {
                        dragOffset = 0f
                        paused = false
                    }
                ) { change, dragAmount ->
                    if (dragAmount > 0f || dragOffset > 0f) {
                        dragOffset = (dragOffset + dragAmount).coerceAtLeast(0f)
                        change.consume()
                    }
                }
            }
    ) {
        // ------------------------------------------------------------ the media
        when {
            isVideo -> StatusVideo(
                url = url.orEmpty(),
                thumbnailUrl = current.thumbnailUrl,
                paused = paused,
                muted = muted,
                statusId = current.id,
                ownerId = current.authorId,
                expectKey = current.e2ee,
                // The clip's own length is the segment's clock. Both callbacks hold their
                // latest value so a long clip's recomposition can never replay an old one.
                onProgress = { fraction -> progressUpdate.value.invoke(fraction) },
                onFinished = { finishUpdate.value.invoke() },
                onFailed = { failureUpdate.value.invoke() }
            )

            isPhoto -> key(current.id) {
                StatusPhoto(
                    url = url.orEmpty(),
                    thumbnailUrl = current.thumbnailUrl,
                    statusId = current.id,
                    ownerId = current.authorId,
                    expectKey = current.e2ee,
                    onReady = { markPhotoReady.value.invoke() }
                )
            }

            else -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(statusBackdrop(current.backgroundColor), Color(0xFF0B1120))
                        )
                    )
            )
        }

        // Professional WhatsApp-like pause indicator — visible only when paused
        if (paused) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.92f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Pause,
                        contentDescription = "Paused",
                        tint = Color.Black,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
        }

        // WhatsApp-like video HUD: bottom bar with mute + time (like WhatsApp status)
        if (isVideo) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 86.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.35f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                    contentDescription = if (muted) "Unmute" else "Mute",
                    tint = Color.White,
                    modifier = Modifier
                        .size(20.dp)
                        .clickable { muted = !muted }
                )
                Text(
                    text = if (current.durationMs > 0) {
                        val pos = (videoProgress * current.durationMs).toLong()
                        "${formatVideoTime(pos)} / ${formatVideoTime(current.durationMs)}"
                    } else {
                        if (muted) "Muted" else "Sound on"
                    },
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        val caption = current.caption.takeIf {
            it.isNotBlank() && !it.equals("Photo", ignoreCase = true) &&
                !it.equals("Video", ignoreCase = true)
        }

        // Text statuses (and the caption of a photo or video) sit over the media.
        if (caption != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (isPhoto || isVideo) Color.Black.copy(alpha = 0.28f) else Color.Transparent
                    )
            )
            Text(
                text = caption.orEmpty(),
                color = Color.White,
                fontSize = if (isPhoto || isVideo) 16.sp else 26.sp,
                lineHeight = if (isPhoto || isVideo) 22.sp else 34.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = statusFont(current.fontStyle),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(if (isPhoto || isVideo) Alignment.BottomCenter else Alignment.Center)
                    .padding(
                        horizontal = NcSpace.xxxl,
                        vertical = if (isPhoto || isVideo) 84.dp else 0.dp
                    )
            )
        }

        // Who saw *this* update of mine — per segment, the way WhatsApp shows it.
        if (current.isMine) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = NcSpace.md, bottom = 32.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0x33FFFFFF))
                    .clickable {
                        paused = true
                        viewersFor = current
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Visibility,
                    contentDescription = "Who saw this status",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = current.viewCount.toString(),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            // (No “Add update” button here — a viewing screen is for viewing;
            // adding happens from the list, where the composer entry points live.)
        }

        // Reply: the same thing WhatsApp's bottom text field does, minus the field. A status is
        // not a message thread, so the honest reply is a direct message to that person.
        if (!current.isMine) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = NcSpace.md, bottom = 32.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0x33FFFFFF))
                    .clickable {
                        paused = true
                        onReply(current)
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Reply,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Reply",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // A swipe-down dims the story the further it is dragged towards dismissal.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Color.Black.copy(alpha = (dragOffset / (dismissThreshold * 3f)).coerceIn(0f, 0.5f))
                )
        )

        // --------------------------------------------------------- progress bars
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = NcSpace.sm, vertical = NcSpace.xs),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            statuses.forEachIndexed { segmentIndex, _ ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.3f))
                ) {
                    val fill = when {
                        segmentIndex < index -> 1f
                        segmentIndex == index -> if (isVideo) videoProgress else progress.value
                        else -> 0f
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fill)
                            .fillMaxHeight()
                            .background(Color.White)
                    )
                }
            }
        }

        // ------------------------------------------------------------- header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = NcSpace.lg, start = NcSpace.md, end = NcSpace.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.25f))
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowBack,
                    contentDescription = "Close status",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
            NcAvatar(
                name = current.authorName,
                emoji = current.avatarEmoji,
                imageUrl = current.avatarUrl,
                size = 40.dp,
                onGradient = true
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (current.isMine) "My status" else current.authorName,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                // When it was posted — WhatsApp shows the time, never a countdown
                // of the hours the status has left.
                Text(
                    text = relativeTime(current.timestamp),
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 11.sp
                )
            }

            if (isVideo) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.25f))
                        .clickable { muted = !muted },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                        contentDescription = if (muted) "Unmute" else "Mute",
                        tint = Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            if (current.isMine) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.25f))
                        .clickable {
                            onDelete(current)
                            onClose()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "Delete this update",
                        tint = Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }

    // Who saw the segment that was showing when the eye was tapped — that segment only.
    viewersFor?.let { target ->
        StatusViewersDialog(
            count = viewers.size.takeIf { it > 0 } ?: target.viewCount,
            viewers = viewers,
            onDismiss = {
                viewersFor = null
                paused = false
            }
        )
    }
}

/**
 * A photo status.
 *
 * What the server holds for a new status is ciphertext: with the per-status key
 * on this device the bytes are fetched, opened and drawn from memory — the
 * screen never shows encrypted bytes. Without a key this is an older, plaintext
 * status and the original Coil path (authenticated, disk-cached) runs
 * unchanged. [onReady] fires when the real photo is on screen — that is what
 * starts the segment's five-second clock — and also on error, so a failed photo
 * still advances instead of trapping the viewer.
 */
@Composable
private fun StatusPhoto(url: String, thumbnailUrl: String?, statusId: String, ownerId: String, expectKey: Boolean, onReady: () -> Unit) {
    val context = LocalContext.current
    // Loading can report several states; the clock starts once and the toast is said once.
    var settled by remember(url) { mutableStateOf(false) }
    var state by remember(url) { mutableStateOf<AsyncImagePainter.State?>(null) }
    fun settle(error: Boolean) {
        if (settled) return
        settled = true
        if (error) NcToaster.show("Couldn't load this status")
        onReady()
    }

    // Null: still finding out whether this status carries a key. True: it does —
    // read it through the store. False: an older, plaintext status — Coil below.
    var sealedStatus by remember(statusId) { mutableStateOf<Boolean?>(null) }
    var localImage by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    var localThumb by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(statusId, ownerId, url) {
        var key = com.nchat.app.network.E2eeResourceKeys.getStatus(statusId)
            ?: runCatching { com.nchat.app.network.E2eeResourceKeys.fetchStatusKey(statusId, ownerId) }.getOrNull()
        // The author's key hand-off lands just after the row does: a status that
        // declares itself sealed waits for it, instead of treating the ciphertext
        // as an old plaintext picture and failing on it.
        var waited = 0
        while (key == null && expectKey && waited < 4_800) {
            delay(1_200)
            waited += 1_200
            key = com.nchat.app.network.E2eeResourceKeys.getStatus(statusId)
                ?: runCatching { com.nchat.app.network.E2eeResourceKeys.fetchStatusKey(statusId, ownerId) }.getOrNull()
        }
        sealedStatus = key != null
        if (key != null) {
            thumbnailUrl?.takeIf { it.isNotBlank() }?.let { thumb ->
                StatusMediaStore.bytesOrNull(context, thumb, statusId, ownerId)?.let { bytes ->
                    localThumb = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }
            val bytes = StatusMediaStore.bytesOrNull(context, url, statusId, ownerId)
            val bitmap = bytes?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
            if (bitmap != null) {
                localImage = bitmap
                settle(error = false)
            } else {
                settle(error = true)
            }
        }
    }

    when (sealedStatus) {
        null -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
        }
        false -> {
            // `onState` belongs to the slot-less overload, so the three situations are drawn
            // from the one content slot: the thumbnail (or a spinner) while the full picture
            // loads, the picture when it is here, and a sentence if it failed.
            SubcomposeAsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                onState = { reported ->
                    state = reported
                    when (reported) {
                        is AsyncImagePainter.State.Success -> settle(error = false)
                        is AsyncImagePainter.State.Error -> settle(error = true)
                        else -> Unit
                    }
                }
            ) {
                when (val current = state) {
                    is AsyncImagePainter.State.Success -> SubcomposeAsyncImageContent()
                    is AsyncImagePainter.State.Error -> {
                        if (!thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = thumbnailUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "Couldn't load this status",
                                color = Color.White.copy(alpha = 0.8f),
                                fontSize = 13.sp
                            )
                        }
                    }
                    else -> {
                        if (!thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = thumbnailUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                            }
                        }
                    }
                }
            }
        }
        else -> {
            val bitmap = localImage
            when {
                bitmap != null -> Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                !settled -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (localThumb != null) {
                        Image(
                            bitmap = localThumb!!,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                }
                else -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Couldn't load this status",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

/**
 * A video status, streamed progressively.
 *
 * `GET /media/file/…` only answers a signed-in caller, so playback goes through the app's
 * authenticated OkHttp client (`MediaFiles.httpClient()`) with a bounded disk cache in front:
 * the clip starts as soon as the first bytes arrive, buffers ahead while it plays, and is
 * instant on a second viewing. The segment bar follows the player's own position, so it
 * advances only while the clip is actually playing and holds still while buffering.
 */
@Composable
private fun StatusVideo(
    url: String,
    thumbnailUrl: String?,
    paused: Boolean,
    muted: Boolean,
    statusId: String,
    ownerId: String,
    expectKey: Boolean,
    onProgress: (Float) -> Unit,
    onFinished: () -> Unit,
    onFailed: () -> Unit
) {
    // The player lives across recompositions; these holders keep its callbacks current
    // without restarting it (restarting would seek to zero every time a state changed).
    val progressCallback = rememberUpdatedState(onProgress)
    val finishedCallback = rememberUpdatedState(onFinished)
    val failedCallback = rememberUpdatedState(onFailed)
    val context = LocalContext.current
    var player by remember(statusId) { mutableStateOf<ExoPlayer?>(null) }
    var ready by remember(statusId) { mutableStateOf(false) }
    var failed by remember(statusId) { mutableStateOf(false) }

    // Resolve the source once: with the per-status key the clip is downloaded, opened
    // and played from a local file — the bytes on the player are never ciphertext.
    // Without a key this is an older, plaintext status and the original streaming path
    // runs unchanged.
    var resolved by remember(statusId) { mutableStateOf(false) }
    var hasKey by remember(statusId) { mutableStateOf(false) }
    var localFile by remember(statusId) { mutableStateOf<java.io.File?>(null) }
    var localThumb by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(statusId, ownerId, url) {
        var key = com.nchat.app.network.E2eeResourceKeys.getStatus(statusId)
            ?: runCatching { com.nchat.app.network.E2eeResourceKeys.fetchStatusKey(statusId, ownerId) }.getOrNull()
        // Same race as the photo: a sealed clip waits briefly for the key that is
        // still being handed over before it would stream ciphertext as a movie.
        var waited = 0
        while (key == null && expectKey && waited < 4_800) {
            delay(1_200)
            waited += 1_200
            key = com.nchat.app.network.E2eeResourceKeys.getStatus(statusId)
                ?: runCatching { com.nchat.app.network.E2eeResourceKeys.fetchStatusKey(statusId, ownerId) }.getOrNull()
        }
        hasKey = key != null
        if (key != null) {
            thumbnailUrl?.takeIf { it.isNotBlank() }?.let { thumb ->
                StatusMediaStore.bytesOrNull(context, thumb, statusId, ownerId)?.let { bytes ->
                    localThumb = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }
            localFile = StatusMediaStore.fileOrNull(context, url, statusId, ownerId)
        }
        resolved = true
    }

    // The effect is keyed on the clip, and a clip is its address: a feed refresh that fills in
    // a better URL for the same update must reopen the source, not keep playing the old one.
    // It waits for the resolution above, so a sealed clip never starts down the streaming path.
    DisposableEffect(statusId, url, resolved) {
        if (!resolved) {
            onDispose { }
        } else {
            val local = localFile
            val exo = ExoPlayer.Builder(context.applicationContext).build().also { created ->
                created.volume = if (muted) 0f else 1f
                created.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_READY) ready = true
                        if (state == Player.STATE_ENDED) finishedCallback.value.invoke()
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        failed = true
                        failedCallback.value.invoke()
                    }
                })
                // Source, then play: a player told to play before its source exists has
                // nothing to start and needs another command.
                if (local != null) {
                    created.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(local)))
                } else {
                    val http = MediaFiles.httpClient()
                    if (http != null) created.setMediaSource(streamingSource(context, http, url))
                }
                created.playWhenReady = !paused
            }
            // No file in hand and no authenticated client means nowhere to play from:
            // same outcome as a load error.
            if (local == null && MediaFiles.httpClient() == null) {
                failed = true
                failedCallback.value.invoke()
            }
            player = exo
            onDispose {
                exo.release()
                player = null
            }
        }
    }

    // Pause/play and mute, applied to the player that is already up.
    LaunchedEffect(paused) {
        val view = player ?: return@LaunchedEffect
        if (paused) view.pause() else view.play()
    }

    LaunchedEffect(muted) {
        runCatching { player?.volume = if (muted) 0f else 1f }
    }

    // Progress from the player's own position: it holds still while buffering or paused,
    // and runs only while the clip is playing — the bar never promises what was not watched.
    LaunchedEffect(player, paused) {
        while (true) {
            val view = player
            if (view != null && !paused) {
                val duration = view.duration
                if (duration > 0 && duration != C.TIME_UNSET) {
                    progressCallback.value.invoke(view.currentPosition.toFloat() / duration.toFloat())
                }
            }
            delay(80)
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // The poster's thumbnail fills the screen until the first frames arrive — the opened
        // one when this status is sealed, the remote one for an older plaintext status.
        if (!ready) {
            val thumb = localThumb
            when {
                thumb != null -> Image(
                    bitmap = thumb,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                !hasKey && !thumbnailUrl.isNullOrBlank() -> AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        val active = player
        if (active != null && !failed) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { factoryContext ->
                    PlayerView(factoryContext).apply {
                        useController = false
                        setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT)
                        // `player` here is PlayerView's own property; the ExoPlayer is `active`.
                        player = active
                    }
                },
                update = { playerView -> playerView.player = active }
            )
        }
        // Spinner while the source is unresolved (a sealed clip may be waiting
        // out the key hand-off), or once it is playing but not yet ready with
        // no poster to show.
        if ((!ready && !failed && (hasKey || thumbnailUrl.isNullOrBlank())) || !resolved) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
        }
    }
}

/** The one process-wide playback cache (SimpleCache allows a single owner per directory). */
private val videoCacheLock = Any()
@Volatile
private var videoCacheInstance: SimpleCache? = null

private fun statusVideoCache(context: android.content.Context): SimpleCache {
    videoCacheInstance?.let { return it }
    return synchronized(videoCacheLock) {
        videoCacheInstance ?: SimpleCache(
            File(context.applicationContext.cacheDir, "status-video").apply { mkdirs() },
            LeastRecentlyUsedCacheEvictor(STATUS_VIDEO_CACHE_BYTES),
            androidx.media3.database.StandaloneDatabaseProvider(context.applicationContext)
        ).also { videoCacheInstance = it }
    }
}

private const val STATUS_VIDEO_CACHE_BYTES = 128L * 1024 * 1024

/** Resolve a status media URL that may be relative (\"/media/file/...\") to an absolute one. */
private fun resolveStatusMediaUrl(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return trimmed
    if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) return trimmed
    // Relative — prepend the backend root the APK was built with
    val root = runCatching { com.nchat.app.data.ServiceLocator.serverUrl }.getOrNull()?.trim()?.trimEnd('/') ?: return trimmed
    if (root.isEmpty()) return trimmed
    return if (trimmed.startsWith("/")) root + trimmed else "$root/$trimmed"
}

/** Authenticated progressive source: network through the app's OkHttp client, cache in front. */
private fun streamingSource(
    context: android.content.Context,
    http: OkHttpClient,
    url: String
): ProgressiveMediaSource {
    val resolved = resolveStatusMediaUrl(url)
    val upstream = OkHttpDataSource.Factory(http)
    // A cache is an optimisation, never a requirement: if it cannot be opened (storage full,
    // a stale lock), the clip still plays straight from the network.
    val cache = runCatching { statusVideoCache(context) }.getOrNull()
    val sourceFactory: androidx.media3.datasource.DataSource.Factory = if (cache != null) {
        CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheWriteDataSinkFactory(null) // don't cache failed partials
    } else {
        upstream
    }
    return ProgressiveMediaSource.Factory(sourceFactory)
        .createMediaSource(MediaItem.fromUri(resolved))
}

/** The composer's hex colour, as a backdrop; the fallback is the app's own violet. */
private fun statusBackdrop(hex: String?): Color =
    runCatching {
        if (hex.isNullOrBlank()) Color(0xFF7C3AED)
        else Color(android.graphics.Color.parseColor(hex))
    }.getOrDefault(Color(0xFF7C3AED))

/** `sans`, `serif` or `mono`, matching the composer's three font chips. */
private fun statusFont(style: String?): FontFamily = when (style) {
    "serif" -> FontFamily.Serif
    "mono" -> FontFamily.Monospace
    else -> FontFamily.SansSerif
}

private fun relativeTime(timestamp: Long): String {
    val minutes = ((System.currentTimeMillis() - timestamp) / 60_000L).coerceAtLeast(0L)
    return when {
        minutes < 1L -> "just now"
        minutes < 60L -> "$minutes min ago"
        minutes < 1_440L -> "${minutes / 60L} h ago"
        else -> "${minutes / 1_440L} d ago"
    }
}

private fun formatVideoTime(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val m = totalSec / 60
    val s = totalSec % 60
    return "%d:%02d".format(m, s)
}
