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
import com.nchat.app.core.util.STATUS_TEXT_RECOVERY_ATTEMPTS
import com.nchat.app.core.util.STATUS_TEXT_RECOVERY_INTERVAL_MS
import com.nchat.app.core.util.STATUS_TEXT_KEY_POLL_INTERVAL_MS
import com.nchat.app.core.util.StatusPhotoPhase
import com.nchat.app.core.util.StatusPlaybackStage
import com.nchat.app.core.util.StatusStallWatch
import com.nchat.app.core.util.StatusTextPhase
import com.nchat.app.core.util.StatusVideoPhase
import com.nchat.app.core.util.photoPhaseFor
import com.nchat.app.core.util.photoStartsClock
import com.nchat.app.core.util.statusProgressFraction
import com.nchat.app.core.util.statusProgressSignature
import com.nchat.app.core.util.textPhaseFor
import com.nchat.app.core.util.videoAdvancesProgress
import com.nchat.app.core.util.videoPhaseFor
import com.nchat.app.data.model.StatusUpdate
import com.nchat.app.network.MediaFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okio.buffer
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
    // A failed clip is not a finished one. The player draws the failure and its own Retry, and
    // the run stays on this segment: advancing here is what made a broken video look like a
    // short one.
    val failureUpdate = rememberUpdatedState<() -> Unit> {
        if (statuses.getOrNull(indexState.value)?.id == current.id) {
            NcToaster.show("Couldn't play this video")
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
     * cadence (~116s total).
     *
     * [textKeyAttempt] is the user's Retry: bumping it re-runs this effect from
     * the top, so the first thing that happens is a real key fetch rather than a
     * wait for the next tick.
     */
    var textKeyAttempt by remember(current.id) { mutableIntStateOf(0) }
    LaunchedEffect(current.id, current.authorId, isPendingE2eeText, textKeyAttempt) {
        if (!isPendingE2eeText) return@LaunchedEffect
        suspend fun tryDirectKeyFetch(): Boolean {
            if (com.nchat.app.network.E2eeResourceKeys.getStatus(current.id) != null) {
                // The key is on this phone; the row still has to be opened with it. Ask for
                // that pass every single time — a one-shot "already refreshed" flag is what
                // left a status blank forever after one refresh came back empty.
                refreshCallback.value.invoke()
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
                refreshCallback.value.invoke()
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

    /**
     * The other half of text recovery: the key is here, but the row still has no text.
     *
     * The viewer cannot decrypt by itself — the row is modelled in the repository — so it asks
     * for decryption passes and keeps asking, for [STATUS_TEXT_RECOVERY_ATTEMPTS] of them
     * [STATUS_TEXT_RECOVERY_INTERVAL_MS] apart. Stopping after the first pass is exactly the
     * bug this replaces; stopping eventually is what keeps a genuinely broken payload from
     * refreshing a feed every three seconds for the rest of the day. After that the screen says
     * the truth and offers Retry, which re-arms both this and the fetch above.
     */
    var textKeyCached by remember(current.id) {
        mutableStateOf(com.nchat.app.network.E2eeResourceKeys.getStatus(current.id) != null)
    }
    var textKeyNote by remember(current.id) {
        mutableStateOf(com.nchat.app.network.E2eeResourceKeys.statusKeyNoteFor(current.id))
    }
    var textRecoveryPasses by remember(current.id) { mutableIntStateOf(0) }
    LaunchedEffect(current.id, isPendingE2eeText, textKeyAttempt) {
        if (!isPendingE2eeText) return@LaunchedEffect
        var passes = 0
        while (true) {
            textKeyNote = com.nchat.app.network.E2eeResourceKeys.statusKeyNoteFor(current.id)
            textKeyCached = com.nchat.app.network.E2eeResourceKeys.getStatus(current.id) != null
            textRecoveryPasses = passes
            if (textKeyCached && passes < STATUS_TEXT_RECOVERY_ATTEMPTS) {
                // Wait for the pass the key fetch already asked for to land before spending
                // another one: "decrypting" must not flip to "could not be opened" instantly.
                delay(STATUS_TEXT_RECOVERY_INTERVAL_MS)
                refreshCallback.value.invoke()
                passes++
                textRecoveryPasses = passes
            } else {
                delay(STATUS_TEXT_KEY_POLL_INTERVAL_MS)
            }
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
            // Keyed like the photo above: the player, its surface and every piece of its state
            // belong to one update. Without the key, a player from the previous segment could
            // be handed the next segment's address and keep drawing its own last frame.
            isVideo -> key(current.id) {
                StatusVideo(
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
            }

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
                    // One honest screen per state (see textPhaseFor): a spinner only while the
                    // key is genuinely missing, and a plain failure with a Retry once the key is
                    // here and the payload still will not open. "Key opened" under a spinner
                    // forever was the state this replaces.
                    val textPhase = textPhaseFor(textKeyCached, current.keyMissing, textRecoveryPasses)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (textPhase == StatusTextPhase.WaitingForKey || textPhase == StatusTextPhase.Decrypting) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                        Text(
                            text = when (textPhase) {
                                StatusTextPhase.WaitingForKey -> "Waiting for the encryption key…"
                                StatusTextPhase.Decrypting -> "Opening this status…"
                                StatusTextPhase.Unreadable -> "This status could not be opened"
                                StatusTextPhase.Ready -> ""
                            },
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = NcSpace.xxxl)
                        )
                        if (textKeyNote.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = textKeyNote,
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = NcSpace.xxxl)
                            )
                        }
                        if (textPhase != StatusTextPhase.Decrypting) {
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(onClick = { textKeyAttempt++ }) { Text("Retry") }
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

        // On the author's own status, show THIS status's key delivery and retry countdown —
        // never whatever hand-off finished most recently, which is how one friend without a
        // usable bundle used to appear under a status that had been delivered everywhere.
        if (current.isMine) {
            var handoffNote by remember(current.id) { mutableStateOf("") }
            LaunchedEffect(current.id) {
                while (true) {
                    handoffNote = com.nchat.app.network.E2eeResourceKeys.handoffNoteFor(current.id)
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
 * What the server holds for a new status is ciphertext: with the per-status key on this device
 * the bytes are fetched, opened and drawn from memory — the screen never shows encrypted bytes.
 * Without a key this is an older, plaintext status and the original Coil path (authenticated,
 * disk-cached) runs unchanged.
 *
 * The screen is one of four states ([photoPhaseFor]) and draws at most one indicator in each:
 * the poster and a single spinner while the bytes are on their way, the picture alone once it
 * is decoded (poster and spinner both gone), or a sentence and a Retry when it failed. [onReady]
 * — which opens the segment's five-second clock — fires only for a photo that is really on
 * screen, so a failed load neither advances the run nor counts as a view.
 */
@Composable
private fun StatusPhoto(
    url: String,
    thumbnailUrl: String?,
    statusId: String,
    ownerId: String,
    expectKey: Boolean,
    onReady: () -> Unit,
    onSeen: () -> Unit = {}
) {
    val context = LocalContext.current
    val fullImageRequest = remember(context, url) { statusImageRequest(context, url) }
    val thumbnailRequest = remember(context, thumbnailUrl) {
        thumbnailUrl?.takeIf { it.isNotBlank() }?.let { statusImageRequest(context, it) }
    }
    // Every piece of state is keyed on the status, never on its address: an edit can leave two
    // updates sharing a URL, and one status's decoded picture must never be drawn for another.
    // Null: still finding out whether this status carries a key. True: it does — read it
    // through the store. False: an older, plaintext status — the Coil path below.
    var sealedStatus by remember(statusId) { mutableStateOf<Boolean?>(null) }
    // A sealed photo past the wait says so honestly and keeps looking for the key
    // (it lands late all the time) — it never falls through to the plaintext
    // loader, which could only feed it ciphertext to fail on.
    var keyPending by remember(statusId) { mutableStateOf(false) }
    var keyAttempt by remember(statusId) { mutableIntStateOf(0) }
    var keyNote by remember(statusId) { mutableStateOf("") }
    var localImage by remember(statusId) { mutableStateOf<ImageBitmap?>(null) }
    var localThumb by remember(statusId) { mutableStateOf<ImageBitmap?>(null) }
    // Success and failure are separate, one-way answers. The old single "settled" flag counted
    // both, which is how a picture that failed to decode still started the clock and still
    // counted as seen.
    var decoded by remember(statusId) { mutableStateOf(false) }
    var failed by remember(statusId) { mutableStateOf(false) }
    // Retrying a plaintext load means a new loader, not the same model offered again.
    var plaintextRetry by remember(statusId) { mutableIntStateOf(0) }

    fun settleSuccess() {
        if (decoded || failed) return
        decoded = true
        val settledPhase = photoPhaseFor(waitingForKey = false, decoded = true, failed = false)
        if (photoStartsClock(settledPhase)) {
            onReady()
        }
        // A view counts when the picture is actually on screen (owner decision 6A) — a failed
        // load is not a view, and neither is an undecoded one.
        onSeen()
    }

    fun settleFailure() {
        if (decoded) return
        if (!failed) {
            failed = true
            NcToaster.show("Couldn't load this status")
        }
    }

    LaunchedEffect(statusId, ownerId, url, keyAttempt) {
        // A retry is a fresh attempt: clear the last failure, keep what already worked.
        if (!decoded) failed = false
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
                // the auto-advance does not hang on a key that never comes). It is
                // not a view: only a decoded picture calls onSeen.
                onReady()
            }
            delay(STATUS_TEXT_KEY_POLL_INTERVAL_MS)
            waited += STATUS_TEXT_KEY_POLL_INTERVAL_MS.toInt()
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
                settleSuccess()
            } else {
                settleFailure()
            }
        }
    }

    // Fetch the encrypted poster alongside the full photo so a slow or missing
    // thumbnail can never delay the real image, and still paints immediately while loading.
    LaunchedEffect(statusId, ownerId, thumbnailUrl, sealedStatus) {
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

    val phase = photoPhaseFor(waitingForKey = keyPending && sealedStatus == null, decoded = decoded, failed = failed)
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
        false -> key(plaintextRetry) {
            // One loader, keyed on the retry so Retry really runs the request again: offering
            // the identical model back to Coil is treated (correctly) as already answered, and
            // that is why the old Retry appeared to do nothing. `onState` is the loader's own
            // report, so success is the picture and failure is one sentence plus a Retry — with
            // no spinner left running over either of them.
            var imageState by remember(url) { mutableStateOf<AsyncImagePainter.State?>(null) }
            SubcomposeAsyncImage(
                model = fullImageRequest,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                onState = { reported ->
                    imageState = reported
                    when (reported) {
                        is AsyncImagePainter.State.Success -> settleSuccess()
                        is AsyncImagePainter.State.Error -> settleFailure()
                        else -> Unit
                    }
                }
            ) {
                when (val reported = imageState) {
                    is AsyncImagePainter.State.Success -> SubcomposeAsyncImageContent()
                    is AsyncImagePainter.State.Error -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Couldn't load this status",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = { plaintextRetry++ }) { Text("Retry") }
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
                        }
                        // Exactly one indicator while the picture is still on its way.
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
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
                phase == StatusPhotoPhase.Failed -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Couldn't load this status",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = { keyAttempt++ }) { Text("Retry") }
                }
                else -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (localThumb != null) {
                        Image(
                            bitmap = localThumb!!,
                            contentDescription = null,
                            // Letterboxed at the photo's own ratio while it decrypts.
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    // Exactly one spinner, and only while the picture is still being opened.
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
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
    // Read inside the long-lived effects below: holds the newest value without restarting them.
    val pausedNow by rememberUpdatedState(paused)
    val context = LocalContext.current
    val fallbackThumbnailRequest = remember(context, thumbnailUrl) {
        thumbnailUrl?.takeIf { it.isNotBlank() }?.let { statusImageRequest(context, it) }
    }
    var player by remember(statusId) { mutableStateOf<ExoPlayer?>(null) }
    // The first *rendered* frame, not merely a player that says READY: a surface can be ready
    // with nothing drawn on it yet, and the poster has to hold the screen until it is not.
    var ready by remember(statusId) { mutableStateOf(false) }
    var failed by remember(statusId) { mutableStateOf(false) }
    var failureText by remember(statusId) { mutableStateOf("") }
    // Retry is a real rebuild: a new player, prepared again from the top.
    var retryToken by remember(statusId) { mutableIntStateOf(0) }
    // The player's own reports, kept apart so each one is drawn differently.
    var playbackStage by remember(statusId) { mutableStateOf(StatusPlaybackStage.Idle) }
    var playingNow by remember(statusId) { mutableStateOf(false) }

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
    var localThumb by remember(statusId) { mutableStateOf<ImageBitmap?>(null) }
    // Bytes the transport has actually delivered. A sealed clip is pulled in whole units, so
    // between two units nothing the player reports moves — at 1 KB/s that silence is minutes
    // long and perfectly healthy. Counting bytes is what tells "slow" apart from "dead".
    val byteCounter = remember(statusId, retryToken) { TransportByteCounter() }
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

    // A retry starts from a clean slate: no stale frame, no stale failure, no stale progress.
    LaunchedEffect(retryToken) {
        if (retryToken > 0) {
            ready = false
            failed = false
            failureText = ""
            playbackStage = StatusPlaybackStage.Idle
            playingNow = false
            progressCallback.value.invoke(0f)
        }
    }

    // The effect is keyed on the clip, and a clip is its address: a feed refresh that fills in
    // a better URL for the same update must reopen the source, not keep playing the old one.
    // It waits for the resolution above, so a sealed clip never starts down the streaming path.
    // `retryToken` is the third way in: a failed clip is prepared again from scratch instead of
    // being skipped.
    DisposableEffect(statusId, url, resolved, retryToken) {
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
                        // Every state the player reports is kept, so the screen can tell
                        // "preparing" from "playing" from "finished" instead of guessing.
                        playbackStage = when (state) {
                            Player.STATE_BUFFERING -> StatusPlaybackStage.Buffering
                            Player.STATE_READY -> StatusPlaybackStage.Ready
                            Player.STATE_ENDED -> StatusPlaybackStage.Ended
                            else -> StatusPlaybackStage.Idle
                        }
                        if (state == Player.STATE_ENDED) finishedCallback.value.invoke()
                    }

                    override fun onRenderedFirstFrame() {
                        // The first frame is the moment the clip is really on screen — the
                        // moment a view counts (owner decision 6A) and the moment the poster
                        // can step aside.
                        if (!ready) {
                            ready = true
                            seenCallback.value.invoke()
                        }
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        // The bar follows this, not a timer: buffering holds it still.
                        playingNow = isPlaying
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        // Named and kept, never skipped: the code goes to the log for a real
                        // diagnosis, the screen says it failed, and Retry prepares the clip
                        // again rather than jumping to the next update.
                        android.util.Log.w(
                            "StatusViewer",
                            "status video playback failed (errorCode=${error.errorCode}) for $statusId",
                            error
                        )
                        playingNow = false
                        ready = false
                        failureText = "Couldn't play this video"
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
                        created.setMediaSource(
                            sealedStreamingSource(context, countingClient(http, byteCounter), url, key)
                        )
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
                // from: same outcome as a load error — and the same visible Retry.
                failureText = "Couldn't play this video"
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

    // Pause/play, applied to the player that is already up. Keyed on the player too: a new
    // player (a new segment, or a retry) must be told the current state as well.
    LaunchedEffect(player, paused) {
        val view = player ?: return@LaunchedEffect
        if (paused) view.pause() else view.play()
    }

    // A stall watch, not a stopwatch. The old rule — "no first frame in 30 seconds, give up" —
    // killed clips that were arriving perfectly well at 1–8 KB/s and left a dead stream
    // spinning. This one is re-armed by any byte, buffer or playhead movement, so slow is slow
    // and only a genuine silence fails, visibly, with a Retry.
    LaunchedEffect(player) {
        val view = player ?: return@LaunchedEffect
        val watch = StatusStallWatch(STATUS_VIDEO_STALL_MS)
        watch.arm(System.currentTimeMillis())
        while (true) {
            delay(400)
            if (player !== view) return@LaunchedEffect
            val now = System.currentTimeMillis()
            if (failed || pausedNow) {
                // Not watching a paused (or already failed) clip: nothing is expected to move.
                watch.arm(now)
                continue
            }
            val signature = statusProgressSignature(
                positionMs = view.currentPosition.coerceAtLeast(0L),
                bufferedPositionMs = view.bufferedPosition.coerceAtLeast(0L),
                totalBufferedDurationMs = view.totalBufferedDuration.coerceAtLeast(0L),
                networkBytes = byteCounter.total
            )
            if (watch.observe(now, signature)) {
                android.util.Log.w(
                    "StatusViewer",
                    "status video stalled for ${STATUS_VIDEO_STALL_MS}ms with no bytes or buffer progress: $statusId"
                )
                playingNow = false
                failureText = "This video stopped arriving"
                failed = true
                failedCallback.value.invoke()
                return@LaunchedEffect
            }
        }
    }

    // Progress from the player's own position, and only while it is genuinely playing: it holds
    // still while buffering or paused, so the bar never promises what was not watched.
    LaunchedEffect(player, paused) {
        while (true) {
            val view = player
            if (view != null && !paused) {
                val duration = view.duration
                if (duration > 0 && duration != C.TIME_UNSET) {
                    val phaseNow = videoPhaseFor(playbackStage, ready, failed)
                    // `playingNow` is the player's own onIsPlayingChanged report: paused and
                    // rebuffering both hold the bar still.
                    if (videoAdvancesProgress(phaseNow, playingNow && view.isPlaying)) {
                        progressCallback.value.invoke(
                            statusProgressFraction(view.currentPosition, duration)
                        )
                    }
                }
            }
            delay(80)
        }
    }

    val phase = videoPhaseFor(
        stage = playbackStage,
        firstFrameRendered = ready,
        failed = failed,
        waitingForKey = !resolved && expectKey && keyPending
    )

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // The poster's thumbnail holds the screen until the first frame is drawn — the opened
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
        if (active != null) {
            AndroidView(
                // Transparent until the first frame: an opaque surface would paint black over
                // the poster the moment it exists, which is the "poster vanishes, then a
                // spinner" the screenshots show.
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (ready) 1f else 0f },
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
        // One screen per state, in the order the user needs them: a truthful failure with a
        // Retry first, then the key wait, then the single buffering spinner. Nothing here
        // advances the run — only the player's own "ended" does.
        if (phase == StatusVideoPhase.Failed) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = failureText.ifBlank { "Couldn't play this video" },
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = NcSpace.xxxl)
                )
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(onClick = { retryToken++ }) { Text("Retry") }
            }
        } else if (phase == StatusVideoPhase.WaitingForKey) {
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

/** Bytes the transport has delivered. Written on the player's thread, read by the watch. */
private class TransportByteCounter {
    @Volatile var total: Long = 0L
}

/**
 * The app's authenticated client with a byte counter in front of it.
 *
 * Nothing about the request, the response or the ciphertext changes: the same transport, the
 * same headers, the same bytes — the count exists only so the stall watch can see that a slow
 * clip is still alive. It is built per player, never shared.
 */
private fun countingClient(base: OkHttpClient, counter: TransportByteCounter): OkHttpClient =
    base.newBuilder().addInterceptor { chain ->
        val response = chain.proceed(chain.request())
        val body = response.body
        if (body == null) {
            response
        } else {
            response.newBuilder().body(countingResponseBody(body, counter)).build()
        }
    }.build()

private fun countingResponseBody(
    body: okhttp3.ResponseBody,
    counter: TransportByteCounter
): okhttp3.ResponseBody = object : okhttp3.ResponseBody() {
    override fun contentType() = body.contentType()
    override fun contentLength() = body.contentLength()
    override fun source(): okio.BufferedSource =
        object : okio.ForwardingSource(body.source()) {
            override fun read(sink: okio.Buffer, byteCount: Long): Long {
                val read = super.read(sink, byteCount)
                if (read > 0L) counter.total += read
                return read
            }
        }.buffer()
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

/**
 * How long a clip may go without *any* movement — playhead, buffer or delivered bytes — before
 * it is called stalled. This replaces a flat 30-second first-frame deadline, which failed every
 * clip that was slow rather than dead (the first sealed pull of 128 KiB is over two minutes at
 * 1 KB/s) while letting a stream that had stopped delivering spin forever.
 */
private const val STATUS_VIDEO_STALL_MS = 20_000L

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
