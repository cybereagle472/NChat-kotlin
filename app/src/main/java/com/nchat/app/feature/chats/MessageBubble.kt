@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nchat.app.feature.chats

import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.nchat.app.core.audio.VoiceWaveform
import java.util.Locale
import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Reply
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import androidx.compose.ui.unit.sp
import com.nchat.app.core.designsystem.BubbleShapeMine
import com.nchat.app.core.designsystem.BubbleShapeTheirs
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.designsystem.NcToaster
import com.nchat.app.core.designsystem.NcAvatar
import com.nchat.app.core.util.DragAxis
import com.nchat.app.core.util.ReactionCapsule
import com.nchat.app.core.util.reactionCapsuleFor
import com.nchat.app.core.util.reactionCapsuleLabel
import com.nchat.app.core.util.StatusReplyPreview
import com.nchat.app.core.util.StatusSnapshot
import com.nchat.app.core.util.statusSnapshotOf
import com.nchat.app.core.util.statusReplyPreviewFor
import com.nchat.app.core.util.chatFormatted
import com.nchat.app.core.util.dragAxisAfterMove
import com.nchat.app.core.util.replySwipeOffset
import com.nchat.app.core.util.shouldQuoteOnRelease
import com.nchat.app.core.util.TimeFormat
import com.nchat.app.data.ServiceLocator
import com.nchat.app.feature.status.StatusMediaStore
import com.nchat.app.network.MediaFiles
import com.nchat.app.data.model.DeliveryState
import com.nchat.app.data.model.Message
import com.nchat.app.data.model.MessageKind
import com.nchat.app.data.model.Poll
import com.nchat.app.data.model.Reaction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.abs

/** Avatar beside the first bubble of a sender's group-message run. */
@Composable
private fun GroupSenderAvatar(name: String) {
    NcAvatar(name = name, size = 30.dp, modifier = Modifier.padding(end = 8.dp))
}

/** Glass pill that separates messages by day. */
@Composable
fun DateSeparatorPill(label: String, modifier: Modifier = Modifier) {
    val extra = NcTheme.extra
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(extra.glassFill)
                .border(1.dp, extra.glassBorder, RoundedCornerShape(10.dp))
                .padding(horizontal = 14.dp, vertical = 5.dp)
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = extra.textTertiary
            )
        }
    }
}

@Composable
fun MessageBubble(
    message: Message,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
    showAuthor: Boolean = false,
    showAvatar: Boolean = false,
    onMediaClick: () -> Unit = {},
    /** Tapping the warning on a message the server never accepted resends it. */
    onRetrySend: () -> Unit = {},
    /** Swiping the bubble to the right quotes it in the composer, like WhatsApp. */
    onSwipeReply: () -> Unit = {},
    /** Double tap drops the default quick reaction on the bubble. */
    onQuickReact: () -> Unit = {},
    /** Tapping a status quote opens that status in the Status tab. */
    onOpenStatus: (String) -> Unit = {},
    /** The message is in Starred messages; a small star rides next to the timestamp. */
    starred: Boolean = false,
    /** Selection mode is on: taps tick the bubble instead of opening the menu. */
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    /** Briefly ringed after a search result jumped here. */
    highlighted: Boolean = false,
    /** Group roster names; `@Name` in the body lights up when it is one of them. */
    mentions: List<String> = emptyList(),
    /** Draw the author's name above the bubble — true only for the first of a run. */
    showName: Boolean = true,
    /**
     * The conversation is end-to-end encrypted and this message was not: the server could read
     * it, and could have written it. Said on the bubble — see `unsealedMessageIds`.
     */
    notEncrypted: Boolean = false,
    /** Step 5: View-once media opener. */
    onOpenViewOnce: () -> Unit = {},
    /** Step 5: Live poll state and callbacks for `MessageKind.Poll` bubbles. */
    livePoll: Poll? = null,
    myUserId: String? = null,
    onLoadPoll: (String) -> Unit = {},
    onVotePoll: (pollId: String, optionIndices: List<Int>) -> Unit = { _, _ -> },
    onClosePoll: (pollId: String) -> Unit = {},
    isOffline: Boolean = false
) {
    if (message.systemEvent) {
        DateSeparatorPill(label = message.text, modifier = modifier)
        return
    }
    val extra = NcTheme.extra
    val mine = message.isMine

    if (message.deleted) {
        DeletedBubble(
            message = message,
            mine = mine,
            showAuthor = showAuthor,
            showAvatar = showAvatar,
            modifier = modifier
        )
        return
    }

    /*
     * Swipe to reply.
     *
     * The gesture belongs to the row, not to the bubble: a drag anywhere on this line — on the
     * bubble, or on the empty space beside it — quotes the message, which is how WhatsApp
     * behaves and what a short bubble in a wide row demands. The detector used to sit on the
     * bubble itself, so most of the row was dead to the gesture.
     *
     * It travels away from the side the bubble is anchored to: an incoming message slides right
     * into the empty space after it, an outgoing one slides left. A drag the other way does
     * nothing. The axis is decided once, at the start, by [dragAxisAfterMove]: anything vertical,
     * or still ambiguous, stays with the list's scroll.
     *
     * The reply arrow rides on the bubble's leading side, because a bubble that hugs the right
     * edge of the row has no room to its trailing side.
     */
    val swipeOffset = remember(message.id) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val swipeScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val swipeTrigger = with(density) { 72.dp.toPx() }
    val swipeCeiling = with(density) { 96.dp.toPx() }
    val horizontalSlop = with(density) { 20.dp.toPx() }
    val verticalSlop = with(density) { 8.dp.toPx() }
    val reveal = (kotlin.math.abs(swipeOffset.floatValue) / swipeCeiling).coerceIn(0f, 1f)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .pointerInput(message.id, mine) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var axis = DragAxis.Pending
                    var totalDx = 0f
                    var totalDy = 0f
                    var released = false
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) {
                            released = true
                            break
                        }
                        val delta = ch.positionChange()
                        totalDx += delta.x
                        totalDy += delta.y
                        if (axis == DragAxis.Pending) {
                            axis = dragAxisAfterMove(totalDx, totalDy, horizontalSlop, verticalSlop)
                            // The list's gesture: stop tracking, leave every change unconsumed,
                            // and the conversation scrolls exactly as if the row were inert.
                            if (axis == DragAxis.Vertical) break
                        }
                        if (axis == DragAxis.Horizontal) {
                            swipeOffset.floatValue = replySwipeOffset(totalDx, mine, swipeCeiling)
                            ch.consume()
                        }
                    }
                    if (axis != DragAxis.Horizontal) return@awaitEachGesture
                    if (released && shouldQuoteOnRelease(totalDx, totalDy, mine, swipeTrigger)) {
                        onSwipeReply()
                    }
                    val start = swipeOffset.floatValue
                    if (start != 0f) {
                        swipeScope.launch {
                            val anim = Animatable(start)
                            anim.animateTo(0f, tween(220)) {
                                swipeOffset.floatValue = value
                            }
                        }
                    }
                }
            },
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
    ) {
        if (selectionMode) {
            SelectionCheck(selected = selected)
        }
        if (!mine && showAuthor) {
            if (showAvatar) {
                GroupSenderAvatar(message.authorName)
            } else {
                Spacer(modifier = Modifier.size(38.dp))
            }
        }
    Box(
        modifier = Modifier
            .offset { IntOffset(swipeOffset.floatValue.roundToInt(), 0) }
    ) {
        if (reveal > 0.01f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset(-34.dp.roundToPx(), 0) }
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f * reveal)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Reply,
                    contentDescription = "Reply",
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = reveal),
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    Column(
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start
    ) {
        if (showAuthor && showName && !mine) {
            Text(
                text = message.authorName,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp, bottom = 2.dp)
            )
        }
        val bubbleShape = if (mine) BubbleShapeMine else BubbleShapeTheirs
        Column(
            modifier = Modifier
                .widthIn(max = 300.dp)
                // No shadow: every bubble used to own a render layer, which is the most
                // expensive thing you can do per row while scrolling a long history. The
                // incoming hairline gives the same separation for free.
                .clip(bubbleShape)
                .background(
                    if (mine) {
                        Brush.linearGradient(extra.bubbleMineGradient)
                    } else {
                        Brush.linearGradient(listOf(extra.bubbleIncoming, extra.bubbleIncoming))
                    }
                )
                .then(
                    if (mine) {
                        if (extra.isDark) Modifier.border(1.dp, Color(0x33FFFFFF), bubbleShape) else Modifier
                    } else {
                        Modifier.border(1.dp, extra.bubbleIncomingBorder, bubbleShape)
                    }
                )
                .then(
                    if (selected || highlighted) {
                        Modifier.border(
                            width = 2.dp,
                            color = if (highlighted) Color(0xFFF59E0B) else MaterialTheme.colorScheme.primary,
                            shape = bubbleShape
                        )
                    } else {
                        Modifier
                    }
                )
                .combinedClickable(
                    // In selection mode a tap ticks the bubble. Out of it, a tap does nothing:
                    // it used to open the whole menu, so scrolling past a bubble or touching it
                    // by accident put reactions and Delete on screen. The menu is a long press.
                    onClick = { if (selectionMode) onToggleSelect() },
                    onLongClick = if (selectionMode) onToggleSelect else onLongPress,
                    // Double tap = the default quick reaction, the gesture WhatsApp users expect.
                    onDoubleClick = if (selectionMode) null else onQuickReact
                )
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            // A status quote carries its own card — the reference to the update itself,
            // not a message quote. It wins over a plain reply: only one can be attached.
            if (message.statusRef != null) {
                StatusReplyQuote(
                    statusRef = message.statusRef,
                    type = message.statusType,
                    mine = mine,
                    onClick = { onOpenStatus(message.statusRef) }
                )
            } else if (message.replyAuthor != null || message.replyToId != null) {
                // A reply whose target is outside the loaded page still says *that* it is a reply
                // instead of silently looking like an ordinary message.
                ReplyQuote(
                    author = message.replyAuthor ?: "Replied message",
                    text = message.replyText.orEmpty(),
                    mine = mine
                )
            }

            when (message.kind) {
                MessageKind.Photo -> if (message.viewOnce) {
                    ViewOnceBubbleContent(message = message, mine = mine, onOpen = onOpenViewOnce)
                } else {
                    DownloadablePhotoContent(
                        messageId = message.id,
                        chatId = message.chatId,
                        mediaUrl = message.mediaUrl,
                        thumbnailUrl = message.thumbnailUrl,
                        fileName = message.fileName,
                        fileSize = null,
                        uploadProgress = message.uploadProgress,
                        onClick = {
                            if (MissingMedia.isGone(message.mediaUrl)) NcToaster.show(MissingMedia.GONE_TOAST)
                            else onMediaClick()
                        },
                        onLongPress = onLongPress,
                        isOffline = isOffline
                    )
                }
                MessageKind.Voice -> VoiceContent(
                    messageId = message.id,
                    duration = message.durationLabel ?: "0:00",
                    mine = mine,
                    mediaUrl = message.mediaUrl,
                    storedWaveform = message.thumbnailUrl,
                    uploadProgress = message.uploadProgress,
                    onLongPress = onLongPress
                )
                MessageKind.Document -> DownloadableDocumentContent(
                    messageId = message.id,
                    chatId = message.chatId,
                    mediaUrl = message.mediaUrl,
                    fileName = message.fileName ?: "document.pdf",
                    fileSize = null,
                    onOpen = { file ->
                        val ctx = com.nchat.app.data.ServiceLocator.appContextForMedia()
                        if (ctx != null) runCatching {
                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                setDataAndType(androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file), file.mimeTypeFromExtension())
                                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(intent)
                        }
                    }
                )
                MessageKind.Location -> LocationContent(mine = mine, raw = message.text)
                MessageKind.Video -> if (message.viewOnce) {
                    ViewOnceBubbleContent(message = message, mine = mine, onOpen = onOpenViewOnce)
                } else {
                    VideoContent(
                        mine = mine,
                        mediaUrl = message.mediaUrl,
                        thumbnailUrl = message.thumbnailUrl,
                        onClick = {
                            if (MissingMedia.isGone(message.mediaUrl)) NcToaster.show(MissingMedia.GONE_TOAST)
                            else onMediaClick()
                        },
                        onLongPress = onLongPress,
                        uploadProgress = message.uploadProgress,
                        isOffline = isOffline
                    )
                }
                MessageKind.Poll -> PollBubbleContent(
                    message = message,
                    mine = mine,
                    livePoll = livePoll,
                    myUserId = myUserId,
                    onEnsureLoaded = onLoadPoll,
                    onVote = onVotePoll,
                    onClose = onClosePoll
                )
                MessageKind.Text -> Unit
            }

            if (message.forwarded) {
                Text(
                    text = "Forwarded",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (mine) extra.bubbleMetaOnGradient else extra.bubbleMeta,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }

            if (message.kind != MessageKind.Voice &&
                message.kind != MessageKind.Poll &&
                !message.viewOnce &&
                (message.kind == MessageKind.Text || message.text.isNotBlank())
            ) {
                // `*bold*`, `_italic_`, `~strike~`, `` `mono` `` — parsed once per text, not per
                // frame, and remembered so scrolling a long conversation stays cheap.
                // Hoisted out of `remember`: a composable read inside the calculation is illegal.
                val mentionColor = if (mine) Color.White else MaterialTheme.colorScheme.primary
                val body = remember(message.text, mentions, mine, mentionColor) {
                    chatFormatted(
                        raw = message.text,
                        mentions = mentions,
                        mentionStyle = SpanStyle(
                            color = mentionColor,
                            fontWeight = FontWeight.SemiBold,
                            background = if (mine) Color(0x33FFFFFF) else Color(0x14A855F7)
                        )
                    )
                }
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (mine) Color.White else extra.bubbleIncomingText
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (!message.expiresAt.isNullOrBlank()) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = "Disappearing message",
                        tint = if (mine) extra.bubbleMetaOnGradient else extra.bubbleMeta,
                        modifier = Modifier.size(10.dp)
                    )
                }
                if (message.encrypted) {
                    // Opened on this phone with the conversation's keys: nobody in between
                    // could read it or write it.
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "End-to-end encrypted",
                        tint = if (mine) extra.bubbleMetaOnGradient else extra.bubbleMeta,
                        modifier = Modifier.size(10.dp)
                    )
                } else if (notEncrypted) {
                    // The exception is what gets words: a missing lock is not something
                    // anybody notices.
                    val warning = if (mine) Color(0xFFFDE68A) else Color(0xFFB45309)
                    Icon(
                        imageVector = Icons.Rounded.LockOpen,
                        contentDescription = null,
                        tint = warning,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = "Not encrypted",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = warning
                    )
                }
                Text(
                    text = TimeFormat.clock(message.timestamp),
                    fontSize = 10.sp,
                    color = if (mine) extra.bubbleMetaOnGradient else extra.bubbleMeta
                )
                if (message.isEdited) {
                    Text(
                        text = "edited",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (mine) extra.bubbleMetaOnGradient else extra.bubbleMeta
                    )
                }
                if (starred) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = "Starred",
                        tint = if (mine) extra.bubbleMetaOnGradient else extra.bubbleMeta,
                        modifier = Modifier.size(11.dp)
                    )
                }
                if (mine && message.failed) {
                    // The send gave up: say so on the bubble itself and make it the retry target
                    // (a message stuck on the clock forever with no explanation is the bug).
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = "Not sent — tap to retry",
                        tint = Color(0xFFFCA5A5),
                        modifier = Modifier
                            .size(15.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onRetrySend)
                    )
                } else if (mine) {
                    // NChat's star delivery mark: clock while sending, one star once
                    // accepted by the server, two delivered, two green when seen.
                    val seen = message.state == DeliveryState.Read
                    val doubleMark = message.state == DeliveryState.Delivered || seen
                    val markTint = if (seen) Color(0xFF22C55E) else extra.bubbleMetaOnGradient
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Icon(
                            imageVector = if (message.state == DeliveryState.Sending) {
                                Icons.Rounded.Schedule
                            } else {
                                Icons.Rounded.Star
                            },
                            contentDescription = when {
                                seen -> "Seen"
                                message.state == DeliveryState.Sending -> "Sending"
                                doubleMark -> "Delivered"
                                else -> "Sent"
                            },
                            tint = markTint,
                            modifier = Modifier.size(13.dp)
                        )
                        if (doubleMark) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = markTint,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }
        }

        reactionCapsuleFor(message.reactions)?.let { capsule ->
            ReactionCapsuleRow(
                capsule = capsule,
                // Floating: the capsule rides up over the bubble's own bottom padding, so it
                // reads as something stuck to the message rather than stacked beneath it. The
                // inset keeps it inside the bubble's leading edge instead of hanging off it.
                modifier = Modifier
                    .offset(y = (-8).dp)
                    .padding(start = if (mine) 0.dp else 10.dp, end = if (mine) 10.dp else 0.dp)
            )
        }
    }
    }
    }
}

/** The 22 dp tick a bubble wears in selection mode. */
@Composable
private fun SelectionCheck(selected: Boolean) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .size(22.dp)
            .clip(CircleShape)
            .background(if (selected) accent else Color.White)
            .border(1.5.dp, if (selected) accent else Color(0xFFCBD5E1), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "Selected",
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

/** "Delete for everyone" tombstone: muted bubble, italic label, no actions. */
@Composable
private fun DeletedBubble(
    message: Message,
    mine: Boolean,
    showAuthor: Boolean,
    showAvatar: Boolean,
    modifier: Modifier = Modifier
) {
    val extra = NcTheme.extra
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
    ) {
        // Group chats prefix an incoming run with the sender's 30dp avatar; later bubbles
        // in the same run keep a spacer so they stay aligned underneath it.
        if (!mine && showAuthor) {
            if (showAvatar) {
                GroupSenderAvatar(message.authorName)
            } else {
                Spacer(modifier = Modifier.size(38.dp))
            }
        }
    Column(
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start
    ) {
        if (showAuthor && !mine) {
            Text(
                text = message.authorName,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp, bottom = 2.dp)
            )
        }
        Row(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(if (mine) BubbleShapeMine else BubbleShapeTheirs)
                .background(Color(0x140F172A))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Block,
                contentDescription = null,
                tint = extra.textMuted,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = "This message was deleted",
                fontSize = 13.sp,
                fontStyle = FontStyle.Italic,
                color = extra.textMuted,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
        Text(
            text = TimeFormat.clock(message.timestamp),
            fontSize = 10.sp,
            color = extra.textMuted,
            modifier = Modifier.padding(top = 2.dp, end = if (mine) 4.dp else 0.dp, start = if (mine) 0.dp else 4.dp)
        )
    }
    }
}

@Composable
private fun ReplyQuote(author: String, text: String, mine: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (mine) Color(0x33FFFFFF) else MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
            )
            .padding(vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (mine) Color.White else MaterialTheme.colorScheme.primary)
        )
        Column(modifier = Modifier.padding(start = 8.dp)) {
            Text(
                text = author,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (mine) Color.White else MaterialTheme.colorScheme.primary
            )
            Text(
                text = text,
                fontSize = 12.sp,
                color = if (mine) Color(0xCCFFFFFF) else NcTheme.extra.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * The quote card for a reply to somebody's status.
 *
 * The message carries only a reference: a status is never copied into a message row, and the
 * media behind it is sealed. So the card *resolves* that reference against the statuses this
 * phone still holds — the words that were answered, or a poster for a photo or video — instead
 * of announcing the kind of update and nothing else. When the update has expired, been deleted,
 * or was never on this phone, it falls back to the plain "Photo status" label it always showed,
 * and a tap still asks the Status tab to open that exact update.
 *
 * Sealed posters are opened through [StatusMediaStore], which decrypts in memory and keeps the
 * plaintext only in its own 24-hour cache: no status content is written into the message, the
 * database, or any file this card owns.
 */
@Composable
private fun StatusReplyQuote(
    statusRef: String,
    type: String?,
    mine: Boolean,
    onClick: () -> Unit
) {
    val statuses by ServiceLocator.statusRepository.statuses.collectAsStateWithLifecycle()
    val status = remember(statuses, statusRef) { statuses.firstOrNull { it.id == statusRef } }
    val context = LocalContext.current
    val ownerId = ServiceLocator.tokens.userId.orEmpty()
    /*
     * What this phone kept of the update while it was still here.
     *
     * The card used to resolve the update from the live feed alone, so the day the update was
     * deleted — or simply aged out of its 24 hours — the words and the picture went with it and
     * the bubble fell back to a bare label, although the message quoting it had not changed.
     * The snapshot is written the first time this phone sees the update, sealed, and read from
     * disk before the feed is consulted, so it survives a restart and works offline.
     */
    var kept by remember(statusRef) { mutableStateOf<StatusSnapshot?>(null) }
    var keptPoster by remember(statusRef) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(statusRef, ownerId) {
        if (ownerId.isBlank() || statusRef.isBlank()) return@LaunchedEffect
        val read = withContext(Dispatchers.IO) {
            ServiceLocator.statusPreviews.read(ownerId, statusRef)
        }
        if (read == null) return@LaunchedEffect
        kept = read.snapshot
        keptPoster = read.poster?.let { bytes ->
            withContext(Dispatchers.Default) {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }
    }

    val preview = remember(status, type, kept) {
        statusReplyPreviewFor(status, type, System.currentTimeMillis(), kept)
    }
    // A sealed poster cannot go through Coil: the bytes are ciphertext until the store opens
    // them with the per-status key. Decoded once per status, in memory only.
    var poster by remember(statusRef) { mutableStateOf<ImageBitmap?>(null) }
    val posterUrl = preview.posterUrl
    LaunchedEffect(statusRef, posterUrl, preview.sealed, preview.ownerId) {
        poster = null
        if (posterUrl == null || !preview.sealed) return@LaunchedEffect
        val bytes = StatusMediaStore.bytesOrNull(context, posterUrl, statusRef, preview.ownerId)
        poster = withContext(Dispatchers.Default) {
            bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
        }
    }

    /*
     * Keep the preview, once, while it can still be seen: the words of a text status, and a
     * thumbnail small enough to be a preview rather than a copy. Nothing is sent anywhere and
     * the store is sealed for this account; it is read back only when the update is gone.
     */
    LaunchedEffect(statusRef, ownerId, status?.id, preview.available, posterUrl) {
        if (ownerId.isBlank() || statusRef.isBlank()) return@LaunchedEffect
        val live = status ?: return@LaunchedEffect
        if (!preview.available || kept != null) return@LaunchedEffect
        val bytes = posterUrl?.let { url ->
            withContext(Dispatchers.IO) {
                StatusMediaStore.bytesOrNull(context, url, statusRef, preview.ownerId)
            }
        }
        val snapshot = statusSnapshotOf(
            status = live,
            nowMs = System.currentTimeMillis(),
            hasPoster = bytes != null && bytes.isNotEmpty()
        ) ?: return@LaunchedEffect
        val saved = withContext(Dispatchers.IO) {
            ServiceLocator.statusPreviews.save(ownerId, snapshot, bytes)
        }
        if (!saved) return@LaunchedEffect
        kept = snapshot
        if (bytes != null) {
            keptPoster = withContext(Dispatchers.Default) {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }
    }

    val accent = if (mine) Color.White else MaterialTheme.colorScheme.primary
    val secondary = if (mine) Color(0xCCFFFFFF) else NcTheme.extra.textTertiary
    val line = when {
        preview.text.isNotBlank() -> preview.text
        preview.kind == StatusReplyPreview.Kind.Photo -> "Photo status"
        preview.kind == StatusReplyPreview.Kind.Video -> "Video status"
        preview.kind == StatusReplyPreview.Kind.Text -> "Text status"
        else -> "Status unavailable"
    }
    // The update that was answered is gone (deleted, aged out, or never on this phone). The
    // preview stays; the claim that it can be opened does not.
    val unavailable = !preview.available
    val decoded = poster ?: keptPoster
    val hasPoster = posterUrl != null || preview.posterInStore
    val barHeight = when {
        hasPoster -> 52.dp
        preview.text.isNotBlank() || unavailable -> 30.dp
        else -> 28.dp
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (mine) Color(0x33FFFFFF) else MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
            )
            // Only a live update is opened. A quote whose update is gone says so instead of
            // handing the feed a reference it can only answer with something else.
            .clickable {
                if (preview.available) onClick() else NcToaster.show("Status not available")
            }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(barHeight)
                .clip(RoundedCornerShape(2.dp))
                .background(accent)
        )
        // Labels first, then the thumbnail against the trailing edge: the same reading order
        // WhatsApp's status quote uses — what kind of update this was, then what it looked like.
        // At 52 dp the picture is recognisable at a glance instead of being a coloured dot.
        Column(
            modifier = Modifier
                .padding(start = 8.dp)
                .weight(1f)
        ) {
            Text(
                text = "Status",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = accent
            )
            Text(
                text = line,
                fontSize = 12.sp,
                color = secondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp)
            )
            if (unavailable) {
                Text(
                    text = "Status not available",
                    fontSize = 10.sp,
                    color = if (mine) Color(0x99FFFFFF) else NcTheme.extra.textMuted,
                    modifier = Modifier.padding(top = 1.dp)
                )
            }
        }

        if (hasPoster) {
            Box(
                modifier = Modifier
                    .padding(start = 8.dp)
                    .size(52.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x33FFFFFF)),
                contentAlignment = Alignment.Center
            ) {
                if (decoded != null) {
                    // Fully qualified: `Image` is also the name of the placeholder icon above.
                    androidx.compose.foundation.Image(
                        bitmap = decoded,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (posterUrl != null && !preview.sealed) {
                    val stable = remember(posterUrl) {
                        com.nchat.app.network.MediaCacheKeys.stableKey(posterUrl)
                    }
                    val request = remember(posterUrl, stable) {
                        coil.request.ImageRequest.Builder(context)
                            .data(posterUrl)
                            .memoryCacheKey(stable)
                            .diskCacheKey(stable)
                            .crossfade(false)
                            .build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (preview.kind == StatusReplyPreview.Kind.Video) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Video status",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * The bubble's reactions, in the shape WhatsApp gives them and the colours NChat gives them.
 *
 * One capsule rather than one chip per emoji: everything a message has collected gathers into a
 * pill that straddles the bubble's bottom edge, so it reads as a mark left *on* the message and
 * not as another line *of* it. NChat's own palette stays — white with a hairline shadow for
 * somebody else's reaction, lavender with a violet border when one of them is this phone's.
 *
 * Only three emoji are drawn (the arithmetic lives in [reactionCapsuleFor]); the number at the
 * end is the honest total, and TalkBack hears the whole sentence rather than a code point.
 */
@Composable
private fun ReactionCapsuleRow(capsule: ReactionCapsule, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .shadow(2.dp, shape)
            .clip(shape)
            .background(if (capsule.mineReaction) Color(0xFFEDE9FE) else Color.White)
            .then(
                if (capsule.mineReaction) Modifier.border(1.dp, Color(0xFFC4B5FD), shape)
                else Modifier
            )
            .semantics(mergeDescendants = true) {
                contentDescription = reactionCapsuleLabel(capsule)
            }
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        capsule.emoji.forEach { emoji ->
            Text(text = emoji, fontSize = 14.sp)
        }
        if (capsule.total > 1) {
            Text(
                text = capsule.total.toString(),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (capsule.mineReaction) NcTheme.extra.typing else NcTheme.extra.textTertiary,
                modifier = Modifier.padding(start = 3.dp)
            )
        }
    }
}

/**
 * The ring a bubble wears while its file is still going up.
 *
 * WhatsApp draws the same thing: a dimmed frame with a progress ring, held until the server has
 * the media, then gone. `progress` is the fraction already written to the socket, so it moves even
 * on a slow connection instead of looping forever.
 */
@Composable
private fun UploadRing(progress: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(Color(0x66000000)),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            color = Color.White,
            strokeWidth = 2.dp,
            modifier = Modifier.size(26.dp)
        )
    }
}

@Composable
private fun PhotoContent(
    mediaUrl: String?,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    uploadProgress: Float? = null,
    isOffline: Boolean = false
) {
    val frame = Modifier
        .width(210.dp)
        .height(140.dp)
        .clip(RoundedCornerShape(12.dp))
        .combinedClickable(onClick = onClick, onLongClick = onLongPress)

    if (uploadProgress != null) {
        Box(modifier = frame.background(Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFFD946EF))))) {
            UploadRing(progress = uploadProgress, modifier = Modifier.fillMaxSize())
        }
        return
    }

    if (mediaUrl != null) {
        val ctx = LocalContext.current
        val stable = remember(mediaUrl) { com.nchat.app.network.MediaCacheKeys.stableKey(mediaUrl) }
        val request = remember(mediaUrl, stable) {
            coil.request.ImageRequest.Builder(ctx)
                .data(mediaUrl)
                .memoryCacheKey(stable)
                .diskCacheKey(stable)
                .crossfade(false)
                .build()
        }
        SubcomposeAsyncImage(
            model = request,
            contentDescription = "Photo",
            contentScale = ContentScale.Crop,
            modifier = frame.background(Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFFD946EF)))),
            loading = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(22.dp)
                    )
                }
            },
            error = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = Color(0xCCFFFFFF),
                            modifier = Modifier.size(28.dp)
                        )
                        if (isOffline) {
                            Text(
                                text = "Offline — tap to retry",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xCCFFFFFF),
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            }
        )
        return
    }

    Box(
        modifier = frame.background(Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFFD946EF)))),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Image,
            contentDescription = null,
            tint = Color(0xE6FFFFFF),
            modifier = Modifier.size(34.dp)
        )
    }
}

@Composable
private fun VideoContent(
    @Suppress("UNUSED_PARAMETER") mine: Boolean,
    mediaUrl: String?,
    thumbnailUrl: String?,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    uploadProgress: Float? = null,
    isOffline: Boolean = false
) {
    /*
     * The poster frame, when the sender produced one. It is deliberately *not* `?: mediaUrl`:
     * an AsyncImage pointed at an .mp4 downloads the whole clip only to fail decoding it, which
     * is why video bubbles from a client that sends no thumbnail looked empty. No thumbnail
     * means the dark tile below, which is the honest state.
     */
    val poster = thumbnailUrl?.takeIf { it.isNotBlank() }
    val ctx = LocalContext.current
    val posterRequest = remember(poster) {
        poster?.let {
            val stable = com.nchat.app.network.MediaCacheKeys.stableKey(it)
            coil.request.ImageRequest.Builder(ctx).data(it).memoryCacheKey(stable).diskCacheKey(stable).crossfade(false).build()
        }
    }
    Box(
        modifier = Modifier
            .width(210.dp)
            .height(140.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF1E293B))
            .combinedClickable(onClick = onClick, onLongClick = onLongPress),
        contentAlignment = Alignment.Center
    ) {
        if (posterRequest != null) {
            AsyncImage(
                model = posterRequest,
                contentDescription = "Video",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color(0x66000000)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Play video",
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
        if (uploadProgress != null) {
            UploadRing(progress = uploadProgress, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * Which voice note is playing right now.
 *
 * The reference pauses every other clip when one starts (`pauseOtherVoiceMessages`,
 * `ChatView.tsx:2209-2211`); two notes talking over each other is the sort of thing that makes
 * a messenger feel broken. Compose state at file scope, so every bubble sees the same value.
 */
private object VoicePlayback {
    var current by mutableStateOf<String?>(null)
}

/** Bars drawn in a voice bubble; the stored array is resampled to this. */
private const val VOICE_BARS = 24

@Composable
private fun VoiceContent(
    /** Identifies *this* bubble for exclusive playback — two notes can share a URL. */
    messageId: String,
    duration: String,
    mine: Boolean,
    mediaUrl: String? = null,
    /**
     * `thumbnail_url` when the sender recorded a waveform — a JSON array of normalised levels.
     *
     * Both clients write it (the reference's `downsampleWaveform`, this app's `VoiceWaveform`),
     * so a voice note keeps the shape of what was actually said wherever it is read.
     */
    storedWaveform: String? = null,
    /** 0f…1f while the clip is still going up to the server; null once it has arrived. */
    uploadProgress: Float? = null,
    /**
     * Long press on the play button opens the menu.
     *
     * The waveform does not need it: it consumes the gesture, and the bubble's own
     * `combinedClickable` already turns a hold into the same menu — calling it from both would
     * open the sheet twice.
     */
    onLongPress: () -> Unit = {}
) {
    /*
     * The clip, as a file on this device.
     *
     * A voice note that came from the server is a URL on a **private** endpoint: `GET
     * /media/file/…` only answers a signed-in caller, and `MediaPlayer` cannot attach a bearer
     * token — `setDataSource(url)` opens the URL itself, anonymously, on the calling thread.
     * Every remote clip therefore ended in "Couldn't play this voice message". The bytes are
     * fetched once through the authenticated client ([MediaFiles]) and played from the cache,
     * which also takes the network off the UI thread and turns every seek into a local read.
     *
     * A clip recorded here (still in the outbox) is already a `file://` URL and plays directly.
     */
    var audioFile by remember(mediaUrl) { mutableStateOf(MediaFiles.existingLocal(mediaUrl)) }
    var loading by remember(mediaUrl) { mutableStateOf(false) }
    var loadError by remember(mediaUrl) { mutableStateOf<String?>(null) }
    /** Bumped by a tap that retries a clip which failed to load for a reason worth retrying. */
    var retryKey by remember(mediaUrl) { mutableStateOf(0) }
    /** Bumped when a player dies, so the next tap gets a fresh one instead of a reset one. */
    var generation by remember(mediaUrl) { mutableStateOf(0) }
    /**
     * Where playback should begin once the audio exists.
     *
     * Survives the file arriving (the player state below is keyed on the file and resets), so a
     * tap or a scrub made while the clip was still downloading is not lost.
     */
    var pendingStartAt by remember(mediaUrl) { mutableStateOf<Int?>(null) }

    val filePath = audioFile?.absolutePath

    /*
     * Everything below is keyed on the *file*, not the URL: the moment the download lands, the
     * player state has to start over — a `prepared = true` inherited from a player that never
     * had a data source would call `start()` on an empty one.
     */
    var playing by remember(filePath) { mutableStateOf(false) }
    var prepared by remember(filePath) { mutableStateOf(false) }
    /** `prepareAsync()` is in flight — a second tap must not call `setDataSource` again. */
    var preparing by remember(filePath) { mutableStateOf(false) }
    /** Where the playhead is, in milliseconds. The bar and the timer both read this. */
    var positionMs by remember(filePath) { mutableStateOf(0) }
    /** The clip's real length, once the file has told us — the label can be a second off. */
    var realMs by remember(filePath) { mutableStateOf(0) }
    /** A seek made before the player was ready, applied the moment it is. */
    var pendingSeek by remember(filePath) { mutableStateOf<Int?>(null) }
    /**
     * A finger is on the waveform.
     *
     * While this is true the head follows the finger and the sampler below stays out of the way,
     * so the two can never fight over [positionMs] and make the bar jitter.
     */
    var scrubbing by remember(mediaUrl) { mutableStateOf(false) }
    /**
     * What the user wants, as opposed to what the player is doing.
     *
     * Set on the tap, honoured in `OnPreparedListener` and by the "file just arrived" effect
     * below. Without it, tapping play and then pause while the clip was still loading ended up
     * *playing*: the pause hit a player with nothing to pause, and the prepared callback started
     * it anyway.
     */
    var playWhenReady by remember(mediaUrl) { mutableStateOf(false) }

    /** Playback rate — WhatsApp's 1× / 1.5× / 2× for long notes, off for short ones. */
    var speed by remember(mediaUrl) { mutableStateOf(1f) }

    val labelledMs = remember(duration) { parseVoiceDuration(duration) }
    val totalMs = if (realMs > 0) realMs else labelledMs
    val progress = if (totalMs > 0) (positionMs.toFloat() / totalMs).coerceIn(0f, 1f) else 0f

    /*
     * Real bars when the message carries them, and a stable shape otherwise (voice notes sent
     * by an older build, or a clip that recorded nothing but silence). The placeholder is the
     * same repeating pattern the bubble always drew, so old conversations look unchanged.
     */
    val levels = remember(storedWaveform) {
        VoiceWaveform.parse(storedWaveform, VOICE_BARS).ifEmpty {
            List(VOICE_BARS) { index -> (4 + (index * 5) % 12) / 16f }
        }
    }

    /*
     * The clip is fetched as soon as the bubble is on screen.
     *
     * A voice note is tens of kilobytes; WhatsApp also has it before you press play. Fetching on
     * the tap instead meant every first play began with a download — the button sat behind a
     * spinner, which is exactly what "not instantly working" felt like. The work runs on
     * `Dispatchers.IO` inside [MediaFiles] (never on the frame), the result is cached, and a clip
     * that has been played once plays again offline.
     */
    val downloadCtx = LocalContext.current
    LaunchedEffect(mediaUrl, retryKey) {
        val url = mediaUrl?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (audioFile != null) return@LaunchedEffect
        loading = true
        loadError = null
        val result = MediaFiles.local(url)
        loading = false
        result.fold(
            onSuccess = { file ->
                audioFile = file
                runCatching { com.nchat.app.data.media.MediaLifecycle.persistDownloadedFile(downloadCtx, url, file) }
            },
            onFailure = { error ->
                if (MediaFiles.isGone(error)) {
                    // The server no longer has it. Remembered, so the next tap answers at once
                    // with the toast instead of going to the network to fail again. The bubble
                    // itself keeps its normal look (owner, 2026-11-30).
                    MissingMedia.mark(mediaUrl)
                } else {
                    loadError = com.nchat.app.core.util.UserMessages.forMedia(error)
                }
                playWhenReady = false
                playing = false
            }
        )
    }

    // Allocate only after playback demand, not when an idle row scrolls into view.
    var playerRequested by remember(mediaUrl) { mutableStateOf(false) }
    val player = remember(filePath, generation, playerRequested) {
        filePath?.takeIf { playerRequested }?.let {
            runCatching {
                MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .build()
                    )
                }
            }.getOrNull()
        }
    }
    DisposableEffect(player) {
        onDispose {
            if (VoicePlayback.current == messageId) VoicePlayback.current = null
            runCatching { player?.release() }
        }
    }

    // Exclusive playback: another bubble started, so this one stops where it is.
    val activeId = VoicePlayback.current
    LaunchedEffect(activeId) {
        if (playing && activeId != messageId) {
            runCatching { player?.pause() }
            playing = false
        }
    }

    // The playhead, sampled while the clip runs. 50 ms is smooth enough for a 24-bar wave and
    // cheap enough that a screenful of bubbles costs nothing.
    LaunchedEffect(playing, player) {
        val current = player ?: return@LaunchedEffect
        if (!playing) return@LaunchedEffect
        while (true) {
            delay(50)
            // The finger owns the playhead while it is down; a sample landing mid-drag pulled the
            // bar back towards the player's old position and looked like a stutter.
            if (scrubbing) continue
            runCatching { current.duration }.getOrNull()?.let { if (it > 0 && it != realMs) realMs = it }
            runCatching { current.currentPosition }.getOrNull()?.let { positionMs = it }
        }
    }

    /** Gives up on this player and says why; the next tap builds a new one. */
    fun failPlayback(message: String) {
        playerRequested = false
        playing = false
        playWhenReady = false
        preparing = false
        prepared = false
        positionMs = 0
        if (VoicePlayback.current == messageId) VoicePlayback.current = null
        generation += 1
        // Said on the tap that asked for it, and only then (owner, 2026-11-30).
        NcToaster.show(message)
    }

    /**
     * Moves the playhead without changing whether the clip is playing.
     *
     * This is the *commit*: the waveform updates [positionMs] itself while the finger is down and
     * only lands here on release, so a fast drag costs one `seekTo` instead of a dozen queued
     * ones. Tapping the bars moves the head and nothing else — it never starts or stops playback.
     */
    fun seek(targetMs: Int) {
        val bounded = targetMs.coerceAtLeast(0).let { if (totalMs > 0) it.coerceAtMost(totalMs) else it }
        positionMs = bounded
        pendingStartAt = bounded
        val current = player ?: return
        if (prepared) runCatching { current.seekTo(bounded) } else pendingSeek = bounded
    }

    /**
     * Applies [speed] to a ready player.
     *
     * `playbackParams` is only touched when the rate is not 1× and the player is actually
     * playing: assigning it to a paused `MediaPlayer` starts playback on several devices, which
     * would make "1.5×" look like a random press of play.
     */
    fun applySpeed(current: MediaPlayer) {
        if (speed == 1f) return
        runCatching { current.playbackParams = current.playbackParams.setSpeed(speed) }
    }

    fun cycleSpeed() {
        speed = when (speed) {
            1f -> 1.5f
            1.5f -> 2f
            else -> 1f
        }
        val current = player ?: return
        if (playing && prepared) runCatching { current.playbackParams = current.playbackParams.setSpeed(speed) }
    }

    /** The millisecond a touch at [x] points at, clamped to the clip. */
    fun positionAt(x: Float, width: Float): Int {
        if (totalMs <= 0 || width <= 0f) return 0
        return ((x / width).coerceIn(0f, 1f) * totalMs).toInt()
    }

    /*
     * Starts from `from`, flipping the icon immediately.
     *
     * The state is optimistic and rolled back if the player fails: a tap on a slow link used to
     * look ignored until the first buffer arrived, and people tapped again. When the audio is
     * still being fetched the request is simply remembered — the effect below starts it the
     * moment the file lands.
     */
    fun start(from: Int = positionMs) {
        playerRequested = true
        val current = player
        val path = filePath
        if (current == null || path == null) {
            if (MissingMedia.isGone(mediaUrl)) {
                NcToaster.show(MissingMedia.GONE_TOAST)
                return
            }
            if (loadError != null) {
                // A tap on a clip that failed is a request to try again — quietly.
                loadError = null
                retryKey++
                playWhenReady = true
                playing = true
                positionMs = from
                pendingStartAt = from
                return
            }
            if (mediaUrl.isNullOrBlank()) {
                // No file behind this bubble at all: nothing can ever play here.
                NcToaster.show(MissingMedia.GONE_TOAST)
                return
            }
            playWhenReady = true
            playing = true
            positionMs = from
            pendingStartAt = from
            return
        }
        VoicePlayback.current = messageId
        playWhenReady = true
        playing = true
        positionMs = from
        if (prepared) {
            val started = runCatching {
                val end = runCatching { current.duration }.getOrDefault(0)
                // Finished a moment ago? Start over instead of playing the last 200 ms.
                current.seekTo(if (end > 0 && from >= end - 250) 0 else from)
                current.start()
                applySpeed(current)
            }
            if (started.isFailure) failPlayback("Couldn't play this voice message")
            return
        }
        if (preparing) {
            pendingSeek = from
            return
        }
        pendingSeek = from
        preparing = true
        val started = runCatching {
            current.setDataSource(path)
            current.setOnPreparedListener { ready ->
                prepared = true
                preparing = false
                runCatching { ready.duration }.getOrNull()?.let { if (it > 0) realMs = it }
                pendingSeek?.let { target -> runCatching { ready.seekTo(target) } }
                pendingSeek = null
                if (playWhenReady) {
                    runCatching { ready.start() }
                    applySpeed(ready)
                    playing = true
                } else {
                    playing = false
                }
            }
            current.setOnCompletionListener {
                playing = false
                playWhenReady = false
                positionMs = 0
                if (VoicePlayback.current == messageId) VoicePlayback.current = null
            }
            current.setOnErrorListener { failed, what, extra ->
                runCatching { failed.reset() }
                val unsupported = what == MediaPlayer.MEDIA_ERROR_UNSUPPORTED ||
                    extra == MediaPlayer.MEDIA_ERROR_UNSUPPORTED
                failPlayback(
                    if (unsupported) {
                        "This phone can't decode that voice message"
                    } else {
                        "Couldn't play this voice message"
                    }
                )
                true
            }
            current.prepareAsync()
        }
        if (started.isFailure) {
            failPlayback("Couldn't play this voice message")
        }
    }

    fun pause() {
        playWhenReady = false
        runCatching { player?.pause() }
        playing = false
        if (VoicePlayback.current == messageId) VoicePlayback.current = null
    }

    fun toggle() {
        if (playing) pause() else start()
    }

    // The file arrived while the user was waiting on it: honour the tap that asked for it.
    LaunchedEffect(filePath, player) {
        if (filePath != null && player != null && playWhenReady && !prepared && !preparing) {
            val from = pendingStartAt ?: positionMs
            pendingStartAt = null
            start(from)
        }
    }

    val accent = if (mine) Color.White else MaterialTheme.colorScheme.primary
    /*
     * Width grows with the clip, like the reference bubble (`width = min(284, 176 + seconds*2.6)`):
     * a two-second "ok" is a stub, a two-minute note is a bar big enough to scrub. Capped a little
     * under the reference because the bubble's own padding sits inside a 300 dp container.
     */
    val widthSeconds = (labelledMs / 1000f).coerceAtLeast(1f)
    // A long note gets the speed chip, so it gets the room for it.
    val showsSpeed = labelledMs >= 20_000
    val voiceWidth = (176f + widthSeconds * 2.6f + if (showsSpeed) 26f else 0f)
        .coerceIn(if (showsSpeed) 202f else 176f, 272f).dp
    Row(
        modifier = Modifier
            .width(voiceWidth)
            .clip(RoundedCornerShape(12.dp))
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        /*
         * The play/pause button, and the *only* thing that starts or stops this clip.
         *
         * The row used to carry `clickable { toggle() }` while the waveform sat inside it, so a
         * drag across the bars to seek also landed as a click on the row and stopped the audio —
         * the report was "seeking pauses it". The tap target is this circle now, sized up to the
         * 40 dp a thumb expects, and the waveform never toggles anything.
         */
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (mine) Color(0x33FFFFFF) else MaterialTheme.colorScheme.primary)
                // Tap plays and pauses; a long press still opens the menu, like WhatsApp. The
                // button owns the gesture either way, so nothing double-fires.
                .combinedClickable(onClick = { toggle() }, onLongClick = onLongPress),
            contentAlignment = Alignment.Center
        ) {
            when {
                loading -> CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
                // The clip is still on its way up: the button doubles as the transfer indicator
                // (WhatsApp's clock), and it keeps working — the local file is already playable.
                uploadProgress != null && !playing -> CircularProgressIndicator(
                    progress = { uploadProgress.coerceIn(0f, 1f) },
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp)
                )
                playing -> Icon(
                    imageVector = Icons.Rounded.Pause,
                    contentDescription = "Pause voice message",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                else -> Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Play voice message",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        /*
         * The waveform is a scrubber, and **only** a scrubber.
         *
         * Touch down and the head jumps to the finger; drag and it follows, the bars tinting behind
         * it. The down is consumed immediately, so neither the bubble's own click/long-press nor
         * anything else can read the same gesture: seeking must never start, stop or pause the
         * clip — that is the button's job, and the two used to overlap.
         *
         * The player is seeked once, on release (a fast drag would otherwise queue a dozen
         * `seekTo` calls and jitter). Holding still for half a second opens the message menu,
         * which is what a long press anywhere on a bubble does.
         */
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
                .height(24.dp)
                .pointerInput(messageId, filePath, totalMs) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        down.consume()
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val slop = viewConfiguration.touchSlop
                        var target = positionAt(down.position.x, width)
                        var dragging = false
                        val startedAt = System.currentTimeMillis()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                // Claim the release too: the bubble's own tap/long-press detector
                                // cancels on a consumed change, so seeking can never open the menu.
                                change.consume()
                                break
                            }
                            if (!dragging) {
                                val dx = abs(change.position.x - down.position.x)
                                val dy = abs(change.position.y - down.position.y)
                                /*
                                 * A vertical drag belongs to the conversation list, not the bar:
                                 * let it go, unconsumed, so a chat scrolls when the finger starts
                                 * on a waveform. Only a clearly horizontal move (or a tap) is ours.
                                 */
                                if (dy > slop && dy > dx) return@awaitEachGesture
                                if (dx > slop) {
                                    dragging = true
                                    scrubbing = true
                                }
                            }
                            if (dragging) {
                                target = positionAt(change.position.x, width)
                                // The head follows the finger; the sampler stands down meanwhile.
                                positionMs = target
                                change.consume()
                            }
                        }
                        val held = System.currentTimeMillis() - startedAt
                        scrubbing = false
                        /*
                         * A hold that never moved is the bubble's long press, which opens the
                         * message menu on its own (it does not need our help, and calling the
                         * callback here as well would open it twice). Only a tap or a drag moves
                         * the playhead.
                         */
                        if (dragging || held < 450L) seek(target)
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // The head: a thin bar where playback will resume, visible even when paused —
                    // the tint alone disappears at position 0 and reads as "no progress".
                    .drawBehind {
                        if (progress > 0f) {
                            val x = (size.width * progress).coerceIn(0f, size.width)
                            drawLine(
                                color = accent,
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                levels.forEachIndexed { index, level ->
                    val barHeight = (4f + 12f * level.coerceIn(0f, 1f)).dp
                    // The played/unplayed split follows the real position the player reports.
                    val played = (index + 1).toFloat() / levels.size <= progress + 0.001f
                    Box(
                        modifier = Modifier
                            // Shares the bar's width, so a longer clip draws wider bars instead
                            // of the same 96 dp cluster in a wider box.
                            .weight(1f)
                            .height(barHeight)
                            .clip(RoundedCornerShape(1.dp))
                            .background(
                                if (played) {
                                    accent
                                } else {
                                    accent.copy(alpha = 0.4f)
                                }
                            )
                    )
                }
            }
        }
        if (showsSpeed) {
            /*
             * 1× → 1.5× → 2× → 1×, the same cycle WhatsApp puts on a long voice note. It sits
             * beside the timer rather than on the waveform, so a tap here can never be mistaken
             * for a seek.
             */
            Text(
                text = if (speed == 1.5f) "1.5×" else "${speed.toInt()}×",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (mine) Color(0xCCFFFFFF) else MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (mine) Color(0x26FFFFFF) else MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))
                    .clickable { cycleSpeed() }
                    .padding(horizontal = 4.dp, vertical = 1.dp)
                    .padding(end = 2.dp)
            )
        }
        /*
         * Elapsed once the playhead has moved, total at rest — the same thing the web bubble
         * counts. Keying this on `playing` alone snapped back to the total the moment you
         * paused, losing the position you had just scrubbed to.
         */
        Text(
            text = if (totalMs > 0 && positionMs > 0) {
                "%d:%02d".format(Locale.US, (positionMs / 60_000), (positionMs / 1_000) % 60)
            } else {
                duration
            },
            fontSize = 10.sp,
            color = if (mine) Color(0xCCFFFFFF) else NcTheme.extra.textMuted
        )
    }
}


private fun parseVoiceDuration(label: String): Int {
    val parts = label.split(":")
    val seconds = if (parts.size == 2) {
        (parts[0].toIntOrNull() ?: 0) * 60 + (parts[1].toIntOrNull() ?: 0)
    } else {
        parts.lastOrNull()?.toIntOrNull() ?: 1
    }
    return seconds.coerceAtLeast(1) * 1000
}

@Composable
private fun DocumentContent(name: String, mine: Boolean) {
    Row(
        modifier = Modifier
            .width(200.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (mine) Color(0x26FFFFFF) else MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Description,
            contentDescription = null,
            tint = if (mine) Color.White else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = name,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (mine) Color.White else NcTheme.extra.bubbleIncomingText,
            maxLines = 1,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}

/**
 * A shared position.
 *
 * The wire format is `type = "location"` with `lat,lng` in `content` (the same thing the reference
 * web app writes), so the bubble parses those numbers and offers the only action that makes a
 * location useful: open it in a map. A `location` message that carries a URL or free text instead
 * still renders, just without the map hand-off.
 */
@Composable
private fun LocationContent(mine: Boolean, raw: String) {
    val context = LocalContext.current
    val coords = remember(raw) { parseCoordinates(raw) }
    val label = remember(raw, coords) {
        coords?.let { (lat, lon) -> String.format(java.util.Locale.US, "%.5f, %.5f", lat, lon) }
            ?: raw.ifBlank { "Shared location" }
    }
    Row(
        modifier = Modifier
            .width(210.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (mine) Color(0x26FFFFFF) else MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
            .clickable(enabled = coords != null) {
                val (lat, lon) = coords ?: return@clickable
                val intent = android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("geo:$lat,$lon?q=$lat,$lon")
                )
                runCatching { context.startActivity(intent) }
            }
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.LocationOn,
            contentDescription = null,
            tint = if (mine) Color.White else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.padding(start = 8.dp)) {
            Text(
                text = "Location",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (mine) Color.White else NcTheme.extra.bubbleIncomingText
            )
            Text(
                text = label,
                fontSize = 12.sp,
                color = if (mine) Color.White else NcTheme.extra.bubbleIncomingText
            )
            if (coords != null) {
                Text(
                    text = "Tap to open in Maps",
                    fontSize = 10.sp,
                    color = if (mine) Color(0xCCFFFFFF) else NcTheme.extra.bubbleMeta
                )
            }
        }
    }
}

private fun java.io.File.mimeTypeFromExtension(): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
}

/** `lat,lng` out of a location message, or null when the content is not a position. */
private fun parseCoordinates(raw: String): Pair<Double, Double>? {
    val match = Regex("(-?\\d{1,3}(?:\\.\\d+)?)\\s*,\\s*(-?\\d{1,3}(?:\\.\\d+)?)")
        .find(raw) ?: return null
    val latitude = match.groupValues[1].toDoubleOrNull() ?: return null
    val longitude = match.groupValues[2].toDoubleOrNull() ?: return null
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    return latitude to longitude
}
