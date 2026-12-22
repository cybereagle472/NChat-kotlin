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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Reply
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.media3.exoplayer.DefaultLoadControl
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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
 * The clip's own audio plays as it arrives; there is no mute control here. An author who wants
 * a silent status mutes it while composing, and that upload carries no audio at all — muting
 * belongs to the person posting (WhatsApp's rule), not to whoever watches.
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
    loadViewers: suspend (String) -> List<com.nchat.app.data.model.StatusViewer> = { emptyList() },
    /** Re-fetches statuses/keys while waiting for an E2EE text status key to arrive. */
    onRefresh: () -> Unit = {}
) {
    if (statuses.isEmpty()) return

    var index by remember { mutableIntStateOf(startIndex.coerceIn(0, statuses.lastIndex)) }
    // Effects and the player outlive the composition that started them; they move the run
    // through these holders, which always read the index that is showing now.
    val indexState = rememberUpdatedState(index)
    val progress = remember { Animatable(0f) }
    var paused by remember { mutableStateOf(false) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val dismissThreshold = with(androidx.compose.ui.platform.LocalDensity.current) { 96.dp.toPx() }
    val current = statuses.getOrNull(index) ?: return
    /** Video segments take their progress from the player, not from the timer. */
    var videoProgress by remember(current.id) { mutableFloatStateOf(0f) }
    /** A photo's clock starts when the photo is on screen, not while it is still arriving. */
    var photoReady by remember(current.id) { mutableStateOf(false) }
    // Success-only "really on screen" flags — a view is counted from these, not
    // from the segment opening (owner decision 6A).
    var photoSeen by remember(current.id) { mutableStateOf(false) }
    var videoSeen by remember(current.id) { mutableStateOf(false) }

    var viewersFor by remember { mutableStateOf<StatusUpdate?>(null) }
    var viewers by remember { mutableStateOf<List<com.nchat.app.data.model.StatusViewer>>(emptyList()) }
    var viewersLoading by remember { mutableStateOf(false) }
    LaunchedEffect(viewersFor) {
        val target = viewersFor ?: return@LaunchedEffect
        // Never another segment's names, and never the empty-list-with-count
        // fallback while the real list is still on its way: show a spinner for
        // the wait, the names the instant they exist (the repository answers
        // from its warm cache without a round trip).
        viewers = emptyList()
        viewersLoading = true
        viewers = loadViewers(target.id)
        viewersLoading = false
    }

    val url = current.contentUrl
    val isVideo = current.contentType.equals("video", ignoreCase = true) && !url.isNullOrBlank()
    val isPhoto = (current.contentType.equals("image", ignoreCase = true) ||
        current.contentType.equals("photo", ignoreCase = true)) && !url.isNullOrBlank()
    // An E2EE text status whose key/payload has not opened yet must not show as
    // blank or mark itself viewed — wait for the real decrypted text to arrive.
    val isPendingE2eeText = !isVideo && !isPhoto && current.keyMissing
    val refreshCallback = rememberUpdatedState(onRefresh)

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
        progress.snapTo(0f)
        videoProgress = 0f
        photoReady = false
        photoSeen = false
        videoSeen = false
    }

    // Text is marked viewed only once its actual text is ready on screen (never
    // while an E2EE text status is still waiting for its key to decrypt).
    LaunchedEffect(current.id, isPendingE2eeText) {
        if (!isVideo && !isPhoto && !isPendingE2eeText) onViewed(current.id)
    }

    /**
     * Direct single-status key recovery while an E2EE text status waits for its
     * key: try immediately on open, then follow the bounded KEY_POLL_DELAYS_MS
     * cadence (~116s total). Matches photo/video direct retrieval while capping
     * refreshes for an already-cached key to once per viewing session.
     */
    var refreshedForCachedKey by remember(current.id) { mutableStateOf(false) }
    LaunchedEffect(current.id, current.authorId, isPendingE2eeText) {
        if (!isPendingE2eeText) return@LaunchedEffect
        suspend fun tryDirectKeyFetch(): Boolean {
            if (com.nchat.app.network.E2eeResourceKeys.getStatus(current.id) != null) {
                if (!refreshedForCachedKey) {
                    refreshedForCachedKey = true
                    refreshCallback.value.invoke()
                }
                return true
            }
            if (current.authorId.isBlank()) {
                refreshCallback.value.invoke()
                return false
            }
            val fetched = try {
                com.nchat.app.network.E2eeResourceKeys.fetchStatusKey(current.id, current.authorId)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (_: Exception) {
                null
            }
            if (kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]?.isActive == false) {
                return false
            }
            if (fetched != null) {
                if (!refreshedForCachedKey) {
                    refreshedForCachedKey = true
                    refreshCallback.value.invoke()
                }
                return true
            }
            return false
        }
        if (tryDirectKeyFetch()) return@LaunchedEffect
        for (waitMs in KEY_POLL_DELAYS_MS) {
            delay(waitMs)
            if (tryDirectKeyFetch()) return@LaunchedEffect
        }
    }

    // The photo's “it is on screen” arrives asynchronously and may land after the viewer moved
    // on; it only concerns the update it was reported for.
    val markPhotoReady = rememberUpdatedState<() -> Unit> {
        if (statuses.getOrNull(indexState.value)?.id == current.id) photoReady = true
    }
    // Success-only twin of the flag above: a failed picture is not a view.
    val markPhotoSeen = rememberUpdatedState<() -> Unit> {
        if (statuses.getOrNull(indexState.value)?.id == current.id) photoSeen = true
    }
    LaunchedEffect(photoSeen) { if (photoSeen) onViewed(current.id) }
    // First frame of a clip is the moment it is really seen.
    val markVideoSeen = rememberUpdatedState<() -> Unit> {
        if (statuses.getOrNull(indexState.value)?.id == current.id) videoSeen = true
    }
    LaunchedEffect(videoSeen) { if (videoSeen) onViewed(current.id) }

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
    LaunchedEffect(index, paused, isVideo, photoReady, isPendingE2eeText, viewersFor) {
        if (paused || viewersFor != null || isVideo || (isPhoto && !photoReady) || isPendingE2eeText) return@LaunchedEffect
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
                                    // Center tap does nothing, like WhatsApp: hold is the
                                    // only pause gesture, and it shows no button.
                                    else -> Unit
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
                statusId = current.id,
                ownerId = current.authorId,
                expectKey = current.e2ee,
                // The clip's own length is the segment's clock. Both callbacks hold their
                // latest value so a long clip's recomposition can never replay an old one.
                onProgress = { fraction -> progressUpdate.value.invoke(fraction) },
                onFinished = { finishUpdate.value.invoke() },
                onFailed = { failureUpdate.value.invoke() },
                onSeen = { markVideoSeen.value.invoke() }
            )

            isPhoto -> key(current.id) {
                StatusPhoto(
                    url = url.orEmpty(),
                    thumbnailUrl = current.thumbnailUrl,
                    statusId = current.id,
                    ownerId = current.authorId,
                    expectKey = current.e2ee,
                    onReady = { markPhotoReady.value.invoke() },
                    onSeen = { markPhotoSeen.value.invoke() }
                )
            }

            else -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(statusBackdrop(current.backgroundColor), Color(0xFF0B1120))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isPendingE2eeText) {
                    var keyNote by remember(current.id) {
                        mutableStateOf(com.nchat.app.network.E2eeResourceKeys.statusKeyNoteFor(current.id))
                    }
                    LaunchedEffect(current.id) {
                        while (true) {
                            keyNote = com.nchat.app.network.E2eeResourceKeys.statusKeyNoteFor(current.id)
                            delay(1_200)
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                        if (keyNote.isNotBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = keyNote,
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = NcSpace.xxxl)
                            )
                        }
                    }
                }
            }
        }

        // No pause button, ever: holding anywhere freezes the story (the timer and
        // the player both respect `paused`) and releasing continues it — WhatsApp's
        // gesture, without a control drawn over the content.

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

        // On the author's own status, show key-delivery progress and retry countdown.
        if (current.isMine) {
            var handoffNote by remember(current.id) { mutableStateOf("") }
            LaunchedEffect(current.id) {
                while (true) {
                    handoffNote = com.nchat.app.network.E2eeResourceKeys.lastHandoffNote
                    delay(1_500)
                }
            }
            if (handoffNote.isNotBlank()) {
                Text(
                    text = "Key delivery: $handoffNote",
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = NcSpace.lg, vertical = 72.dp)
                )
            }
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
            loading = viewersLoading,
            onDismiss = {
                viewersFor = null
                paused = false
            }
        )
    }
}

private fun statusImageRequest(context: android.content.Context, url: String): coil.request.ImageRequest {
    val stableKey = com.nchat.app.network.MediaCacheKeys.stableKey(url)
    return coil.request.ImageRequest.Builder(context)
        .data(url)
        .memoryCacheKey(stableKey)
        .diskCacheKey(stableKey)
        .crossfade(false)
        .build()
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
private fun StatusPhoto(url: String, thumbnailUrl: String?, statusId: String, ownerId: String, expectKey: Boolean, onReady: () -> Unit, onSeen: () -> Unit = {}) {
    val context = LocalContext.current
    val fullImageRequest = remember(context, url) { statusImageRequest(context, url) }
    val thumbnailRequest = remember(context, thumbnailUrl) {
        thumbnailUrl?.takeIf { it.isNotBlank() }?.let { statusImageRequest(context, it) }
    }
    // Loading can report several states; the clock starts once and the toast is said once.
    var settled by remember(url) { mutableStateOf(false) }
    var state by remember(url) { mutableStateOf<AsyncImagePainter.State?>(null) }
    fun settle(error: Boolean) {
        if (settled) return
        settled = true
        if (error) NcToaster.show("Couldn't load this status")
        onReady()
        // A view counts when the picture is actually on screen (owner decision 6A) —
        // a failed load is not a view.
        if (!error) onSeen()
    }

    // Null: still finding out whether this status carries a key. True: it does —
    // read it through the store. False: an older, plaintext status — Coil below.
    var sealedStatus by remember(statusId) { mutableStateOf<Boolean?>(null) }
    // A sealed photo past the wait says so honestly and keeps looking for the key
    // (it lands late all the time) — it never falls through to the plaintext
    // loader, which could only feed it ciphertext to fail on.
    var keyPending by remember(statusId) { mutableStateOf(false) }
    var keyAttempt by remember(statusId) { mutableStateOf(0) }
    var keyNote by remember(statusId) { mutableStateOf("") }
    var localImage by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    var localThumb by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(statusId, ownerId, url, keyAttempt) {
        var key = com.nchat.app.network.E2eeResourceKeys.getStatus(statusId)
            ?: try {
                com.nchat.app.network.E2eeResourceKeys.fetchStatusKey(statusId, ownerId)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (_: Exception) {
                null
            }
        // The author's key hand-off lands just after the row does: a status that
        // declares itself sealed waits for it, instead of treating the ciphertext
        // as an old plaintext picture and failing on it. After the first 15s the
        // state becomes visible ("key pending"); from then on the local store is
        // checked continuously and the network is asked every 6th beat, so the
        // photo heals itself the moment the key arrives — no restart needed.
        var waited = 0
        while (key == null && expectKey) {
            if (waited >= STATUS_KEY_WAIT_MS && !keyPending) {
                keyPending = true
                // The pending state is a real display state: let the segment's
                // clock run through it (the viewer still swipes manually, and
                // the auto-advance does not hang on a key that never comes).
                onReady()
            }
            delay(1_200)
            waited += 1_200
            keyNote = com.nchat.app.network.E2eeResourceKeys.statusKeyNoteFor(statusId)
            key = com.nchat.app.network.E2eeResourceKeys.getStatus(statusId)
            if (key == null && waited % 6_000 == 0) {
                key = try {
                    com.nchat.app.network.E2eeResourceKeys.fetchStatusKey(statusId, ownerId)
                } catch (c: kotlinx.coroutines.CancellationException) {
                    throw c
                } catch (_: Exception) {
                    null
                }
                keyNote = com.nchat.app.network.E2eeResourceKeys.statusKeyNoteFor(statusId)
            }
        }
        keyPending = false
        sealedStatus = key != null
        if (key != null) {
            val bytes = StatusMediaStore.bytesOrNull(context, url, statusId, ownerId)
            val bitmap = withContext(Dispatchers.Default) {
                bytes?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
            }
            if (bitmap != null) {
                localImage = bitmap
                settle(error = false)
            } else {
                settle(error = true)
            }
        }
    }

    // Fetch the encrypted poster alongside the full photo so a slow or missing
    // thumbnail can never delay the real image, and still paints immediately while loading.
    LaunchedEffect(statusId, ownerId, url, thumbnailUrl, sealedStatus) {
        if (sealedStatus != true || localImage != null) return@LaunchedEffect
        thumbnailUrl?.takeIf { it.isNotBlank() }?.let { thumb ->
            StatusMediaStore.bytesOrNull(context, thumb, statusId, ownerId)?.let { bytes ->
                val bmp = withContext(Dispatchers.Default) {
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
                if (bmp != null && localImage == null) localThumb = bmp
            }
        }
    }

    when (sealedStatus) {
        null -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (keyPending) {
                // Honest state: the status is sealed and its key has not reached
                // this phone yet — never a blank picture pretending to be broken.
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Waiting for the encryption key…",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 14.sp
                    )
                    if (keyNote.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = keyNote,
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = NcSpace.xxxl)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = { keyAttempt++ }) { Text("Retry") }
                }
            } else {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
            }
        }
        false -> {
            // `onState` belongs to the slot-less overload, so the three situations are drawn
            // from the one content slot: the thumbnail (or a spinner) while the full picture
            // loads, the picture when it is here, and a sentence if it failed.
            SubcomposeAsyncImage(
                model = fullImageRequest,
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
                        if (!expectKey && !thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = thumbnailRequest ?: thumbnailUrl,
                                contentDescription = null,
                                // The poster keeps its own ratio, letterboxed like WhatsApp —
                                // never cropped and zoomed past the screen.
                                contentScale = ContentScale.Fit,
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
                        if (!expectKey && !thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = thumbnailRequest ?: thumbnailUrl,
                                contentDescription = null,
                                // While the picture arrives, the poster shows at its true
                                // ratio (letterboxed), not cropped to fill the screen.
                                contentScale = ContentScale.Fit,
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
                            // Letterboxed at the photo's own ratio while it decrypts.
                            contentScale = ContentScale.Fit,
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
    statusId: String,
    ownerId: String,
    expectKey: Boolean,
    onProgress: (Float) -> Unit,
    onFinished: () -> Unit,
    onFailed: () -> Unit,
    onSeen: () -> Unit = {}
) {
    // The player lives across recompositions; these holders keep its callbacks current
    // without restarting it (restarting would seek to zero every time a state changed).
    val progressCallback = rememberUpdatedState(onProgress)
    val finishedCallback = rememberUpdatedState(onFinished)
    val seenCallback = rememberUpdatedState(onSeen)
    val failedCallback = rememberUpdatedState(onFailed)
    val context = LocalContext.current
    val fallbackThumbnailRequest = remember(context, thumbnailUrl) {
        thumbnailUrl?.takeIf { it.isNotBlank() }?.let { statusImageRequest(context, it) }
    }
    var player by remember(statusId) { mutableStateOf<ExoPlayer?>(null) }
    var ready by remember(statusId) { mutableStateOf(false) }
    var failed by remember(statusId) { mutableStateOf(false) }

    // Resolve the source once: with the per-status key the clip is downloaded, opened
    // and played from a local file — the bytes on the player are never ciphertext.
    // Without a key this is an older, plaintext status and the original streaming path
    // runs unchanged.
    var resolved by remember(statusId) { mutableStateOf(false) }
    var hasKey by remember(statusId) { mutableStateOf(false) }
    // The clip's key, kept for the player: the streaming source opens each
    // range with it, so the bytes on the player are never ciphertext.
    var statusKey by remember(statusId) { mutableStateOf<ByteArray?>(null) }
    var localFile by remember(statusId) { mutableStateOf<java.io.File?>(null) }
    var localThumb by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    val retryRequests = remember(statusId) {
        kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    }
    DisposableEffect(retryRequests) { onDispose { retryRequests.close() } }
    var keyPending by remember(statusId) { mutableStateOf(false) }
    var keyNote by remember(statusId) { mutableStateOf("") }
    LaunchedEffect(statusId, ownerId, url) {
        var key = com.nchat.app.network.E2eeResourceKeys.getStatus(statusId)
            ?: try {
                com.nchat.app.network.E2eeResourceKeys.fetchStatusKey(statusId, ownerId)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (_: Exception) {
                null
            }
        keyNote = com.nchat.app.network.E2eeResourceKeys.statusKeyNoteFor(statusId)
        // Same persistent wait as StatusPhoto: never stream ciphertext for a sealed
        // clip. After 15s, show an honest waiting state with Retry while continuing
        // to check locally every 1.2s and fetch over the network every 6s.
        var waited = 0
        while (key == null && expectKey) {
            if (waited >= STATUS_KEY_WAIT_MS && !keyPending) {
                keyPending = true
            }
            val received = kotlinx.coroutines.withTimeoutOrNull(1_200L) {
                retryRequests.receiveCatching()
            }
            if (received != null && !received.isSuccess) return@LaunchedEffect
            val manualRetry = received?.isSuccess == true
            waited = if (manualRetry) 0 else waited + 1_200
            keyNote = com.nchat.app.network.E2eeResourceKeys.statusKeyNoteFor(statusId)
            key = com.nchat.app.network.E2eeResourceKeys.getStatus(statusId)
            // Check the local hand-off frequently, but do not issue a network
            // key fetch on every tick unless the user explicitly tapped Retry.
            if (key == null && (manualRetry || waited % 6_000 == 0)) {
                key = try {
                    com.nchat.app.network.E2eeResourceKeys.fetchStatusKey(statusId, ownerId)
                } catch (c: kotlinx.coroutines.CancellationException) {
                    throw c
                } catch (_: Exception) {
                    null
                }
                keyNote = com.nchat.app.network.E2eeResourceKeys.statusKeyNoteFor(statusId)
            }
        }
        keyPending = false
        hasKey = key != null
        statusKey = key
        // Start the player as soon as its key is known (or for legacy plaintext).
        // Loading a poster is only a visual enhancement; it must not hold the video
        // behind another network request.
        resolved = true
    }

    // The poster is fetched independently, so a slow/missing thumbnail can
    // never delay the first authenticated range or the first video frame.
    LaunchedEffect(statusId, ownerId, url, thumbnailUrl, statusKey) {
        if (statusKey == null) return@LaunchedEffect
        thumbnailUrl?.takeIf { it.isNotBlank() }?.let { thumb ->
            StatusMediaStore.bytesOrNull(context, thumb, statusId, ownerId)?.let { bytes ->
                localThumb = withContext(Dispatchers.Default) {
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }
        }
    }

    // The effect is keyed on the clip, and a clip is its address: a feed refresh that fills in
    // a better URL for the same update must reopen the source, not keep playing the old one.
    // It waits for the resolution above, so a sealed clip never starts down the streaming path.
    DisposableEffect(statusId, url, resolved) {
        if (!resolved) {
            onDispose { }
        } else {
            val local = localFile
            val lowRam = isLowRamDevice(context)
            val exo = ExoPlayer.Builder(context.applicationContext)
                .setLoadControl(statusLoadControl(lowRam))
                .build()
                .also { created ->
                created.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_READY) {
                            // First frame: the clip is really on screen — the moment
                            // a view counts (owner decision 6A).
                            if (!ready) seenCallback.value.invoke()
                            ready = true
                        }
                        if (state == Player.STATE_ENDED) finishedCallback.value.invoke()
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        failed = true
                        failedCallback.value.invoke()
                    }
                })
                val http = MediaFiles.httpClient()
                val key = statusKey
                var mediaSet = false
                when {
                    key != null && http != null -> {
                        // Phase D: a sealed clip plays while it downloads — each
                        // range is fetched, opened with the key and cached
                        // locally; the player never waits for the whole file and
                        // never sees ciphertext. A complete local copy answers
                        // without the network.
                        created.setMediaSource(sealedStreamingSource(context, http, url, key))
                        mediaSet = true
                    }
                    key != null && local != null -> {
                        // Sealed with no HTTP client but a complete local copy.
                        created.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(local)))
                        mediaSet = true
                    }
                    local != null -> {
                        created.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(local)))
                        mediaSet = true
                    }
                    http != null -> {
                        // An older, plaintext status streams straight from its address.
                        created.setMediaSource(streamingSource(context, http, url))
                        mediaSet = true
                    }
                }
                if (mediaSet) {
                    // setMediaSource/setMediaItem alone leaves ExoPlayer idle:
                    // prepare is required before playback can request its first bytes.
                    created.prepare()
                    created.playWhenReady = !paused
                }
            }
            if (local == null && MediaFiles.httpClient() == null) {
                // No local copy and no authenticated client means nowhere to play
                // from: same outcome as a load error.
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

    // Pause/play, applied to the player that is already up.
    LaunchedEffect(paused) {
        val view = player ?: return@LaunchedEffect
        if (paused) view.pause() else view.play()
    }

    // Fail cleanly if a clip never reaches its first ready frame within 30s,
    // instead of spinning forever on a stalled or unreadable stream.
    LaunchedEffect(player) {
        val view = player ?: return@LaunchedEffect
        delay(STATUS_VIDEO_FIRST_FRAME_TIMEOUT_MS)
        if (player === view && !ready && !failed) {
            failed = true
            failedCallback.value.invoke()
        }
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
                !hasKey && !expectKey && !thumbnailUrl.isNullOrBlank() -> AsyncImage(
                    model = fallbackThumbnailRequest ?: thumbnailUrl,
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
        // Persistent honest waiting state for a sealed clip whose key has not
        // landed after STATUS_KEY_WAIT_MS, or spinner while resolving/buffering.
        if (!failed && !resolved && expectKey && keyPending) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Waiting for the encryption key…",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 14.sp
                )
                if (keyNote.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = keyNote,
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = NcSpace.xxxl)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(onClick = { retryRequests.trySend(Unit) }) { Text("Retry") }
            }
        } else if (!failed && ((!ready && (hasKey || expectKey || thumbnailUrl.isNullOrBlank())) || !resolved)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                if (!resolved && expectKey && !hasKey && keyNote.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = keyNote,
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = NcSpace.xxxl)
                    )
                }
            }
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

/** Remove cached ranges for this URL, including entries created before stable keys were used. */
internal fun evictStatusVideoCache(context: android.content.Context, rawUrl: String) {
    if (rawUrl.isBlank()) return
    val resolved = resolveStatusMediaUrl(rawUrl)
    val cache = statusVideoCache(context)
    cache.removeResource(resolved)
    val stable = com.nchat.app.network.MediaCacheKeys.stableKey(resolved)
    if (stable != resolved) cache.removeResource(stable)
}

private const val STATUS_VIDEO_CACHE_BYTES = 128L * 1024 * 1024

/**
 * How long a sealed status waits for its key before giving up. The row can arrive
 * ahead of the hand-off (the key is distributed right after the post), and the
 * viewer now re-reads the list on open — 15s gives both time to land while the
 * poster holds the screen, instead of streaming ciphertext as a movie.
 */
private const val STATUS_KEY_WAIT_MS = 15_000
private const val STATUS_VIDEO_FIRST_FRAME_TIMEOUT_MS = 30_000L

/** 14 widening polls totaling 116s while an E2EE text status waits for its key. */
internal val KEY_POLL_DELAYS_MS = longArrayOf(
    2_000L, 4_000L, 4_000L, 4_000L, 6_000L, 6_000L, 8_000L,
    8_000L, 10_000L, 10_000L, 12_000L, 12_000L, 15_000L, 15_000L
)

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

private fun isLowRamDevice(context: android.content.Context): Boolean {
    val am = context.getSystemService(android.app.ActivityManager::class.java) ?: return false
    if (am.isLowRamDevice) return true
    val info = android.app.ActivityManager.MemoryInfo()
    am.getMemoryInfo(info)
    return info.totalMem in 1L..(3L * 1024L * 1024L * 1024L)
}

/**
 * Bounded LoadControl tuned for short status clips on slow networks and
 * low-memory phones: faster startup/rebuffer than ExoPlayer's 2.5s/5s
 * defaults, and capped buffers (2 MiB low-RAM / 4 MiB standard) instead of
 * buffering 50 seconds ahead in memory.
 */
private fun statusLoadControl(lowRam: Boolean): DefaultLoadControl =
    DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            /* minBufferMs = */ if (lowRam) 4_000 else 6_000,
            /* maxBufferMs = */ if (lowRam) 10_000 else 15_000,
            /* bufferForPlaybackMs = */ 1_200,
            /* bufferForPlaybackAfterRebufferMs = */ 2_500
        )
        .setTargetBufferBytes(if (lowRam) 2 * 1024 * 1024 else 4 * 1024 * 1024)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()

/**
 * Phase D: the sealed-clip source — plays while it downloads (see
 * [SealedVideoSource]). Every range the player asks for is fetched with the
 * app's authenticated client, opened with the status key and cached as
 * plaintext for next time.
 */
private fun sealedStreamingSource(
    context: android.content.Context,
    http: OkHttpClient,
    url: String,
    key: ByteArray
): ProgressiveMediaSource {
    val resolved = resolveStatusMediaUrl(url)
    val cacheFile = StatusMediaStore.localFile(context, resolved)
    val lowRam = isLowRamDevice(context)
    return ProgressiveMediaSource.Factory(
        { SealedVideoSource(http, resolved, key, cacheFile, lowRamDevice = lowRam) }
    ).createMediaSource(MediaItem.fromUri(resolved))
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
            .setCacheKeyFactory { spec -> com.nchat.app.network.MediaCacheKeys.stableKey(spec.uri.toString()) }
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
