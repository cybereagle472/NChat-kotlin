package com.nchat.app.feature.chats

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import android.widget.VideoView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.Poll
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.designsystem.NcToggle
import com.nchat.app.data.model.DisappearingTimer
import com.nchat.app.data.model.Message
import com.nchat.app.data.model.MessageKind
import com.nchat.app.data.model.Poll
import com.nchat.app.data.model.parsePollSummary
import com.nchat.app.network.MediaFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** Slim frosted banner under the chat header while disappearing messages are active. */
@Composable
fun DisappearingBanner(timer: DisappearingTimer, onClick: () -> Unit) {
    val extra = NcTheme.extra
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(extra.accentSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = NcSpace.md, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Timer,
            contentDescription = null,
            tint = extra.accentText,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = "Disappearing messages · ${timer.label}",
            color = extra.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "Change",
            color = extra.accentText,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** Glass modal for choosing the disappearing-messages timer for a 1:1 chat. */
@Composable
fun DisappearingMessagesDialog(
    current: DisappearingTimer,
    saving: Boolean,
    onSelect: (DisappearingTimer) -> Unit,
    onDismiss: () -> Unit
) {
    val extra = NcTheme.extra
    Dialog(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(extra.surfaceElevated)
                .border(1.dp, extra.glassBorder, RoundedCornerShape(22.dp))
                .padding(NcSpace.lg)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(extra.accentSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = null,
                        tint = extra.accentText,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Disappearing messages",
                        color = extra.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "New messages vanish automatically",
                        color = extra.textTertiary,
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(extra.surfaceMuted)
                    .border(1.dp, extra.divider, RoundedCornerShape(14.dp))
            ) {
                DisappearingTimer.entries.forEachIndexed { index, option ->
                    val selected = option == current
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !saving) { onSelect(option) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = option.label,
                            color = extra.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) Brush.linearGradient(extra.brandGradient)
                                    else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
                                )
                                .border(
                                    width = if (selected) 0.dp else 1.5.dp,
                                    color = if (selected) Color.Transparent else extra.textMuted,
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                    if (index != DisappearingTimer.entries.lastIndex) {
                        HorizontalDivider(thickness = 1.dp, color = extra.divider)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                text = "Applies to new messages sent after this change. Existing messages are kept.",
                color = extra.textTertiary,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = if (saving) "Saving…" else "Close",
                color = extra.accentText,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.End)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = !saving, onClick = onDismiss)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

/** Inline view-once card rendered inside [MessageBubble] instead of a persistent media preview. */
@Composable
fun ViewOnceBubbleContent(
    message: Message,
    mine: Boolean,
    onOpen: () -> Unit
) {
    val extra = NcTheme.extra
    val opened = !message.viewedAt.isNullOrBlank()
    val isVideo = message.kind == MessageKind.Video
    val canTap = !opened && !mine && !message.mediaUrl.isNullOrBlank()
    val fg = when {
        opened && mine -> Color.White.copy(alpha = 0.72f)
        opened -> extra.textTertiary
        mine -> Color.White
        else -> extra.bubbleIncomingText
    }
    val sub = when {
        opened -> "View-once ${if (isVideo) "video" else "photo"} wiped"
        mine -> "View once"
        else -> "Tap to view once"
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (mine) Color.White.copy(alpha = if (opened) 0.10f else 0.18f)
                else if (opened) extra.surfaceMuted else extra.accentSurface
            )
            .clickable(enabled = canTap, onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .border(
                    width = 1.5.dp,
                    color = if (mine) Color.White.copy(alpha = if (opened) 0.45f else 0.9f)
                    else if (opened) extra.textMuted else extra.accentText,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (opened) {
                Icon(
                    imageVector = Icons.Rounded.VisibilityOff,
                    contentDescription = "Opened",
                    tint = fg,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Text(
                    text = "1",
                    color = fg,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = if (isVideo) Icons.Rounded.Videocam else Icons.Rounded.Photo,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = if (opened) "Opened" else if (isVideo) "Video" else "Photo",
                    color = fg,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = sub,
                color = fg.copy(alpha = 0.78f),
                fontSize = 11.sp
            )
        }
    }
}

/**
 * Full-screen `FLAG_SECURE` viewer for opening a view-once photo or video once.
 *
 * Downloads the authenticated (or E2EE-sealed) bytes in memory, notifies the server via
 * [onOpened] (`POST /messages/:id/view-once`) immediately so the R2 blob and DB URL are wiped,
 * and discards all local buffers when closed.
 */
@Composable
fun ViewOnceViewerDialog(
    message: Message,
    onOpened: suspend () -> Result<String>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val isVideo = message.kind == MessageKind.Video
    var loading by remember(message.id) { mutableStateOf(true) }
    /** A capture was attempted (Android 14 tells us): the viewer says it was refused. */
    var captureRefused by remember(message.id) { mutableStateOf(false) }
    var error by remember(message.id) { mutableStateOf<String?>(null) }
    var imageBitmap by remember(message.id) { mutableStateOf<ImageBitmap?>(null) }
    var tempVideoFile by remember(message.id) { mutableStateOf<File?>(null) }

    DisposableEffect(message.id) {
        onDispose {
            runCatching { tempVideoFile?.delete() }
            tempVideoFile = null
            imageBitmap = null
        }
    }

    /*
     * Two walls, not one.
     *
     * A `FLAG_SECURE` on the dialog's own window is what the platform documents, and it was the
     * only wall here — a screenshot of this very screen still reached the owner's gallery. Some
     * phones' screenshot tools decide on the activity rather than the top window, and the Recents
     * thumbnail is a capture of the activity as well. So while this viewer is open the flag goes
     * on the activity window too, and Recents is told not to keep a picture of it. Every change is
     * undone on the way out, whether or not the flag was already there.
     */
    DisposableEffect(activity, message.id) {
        val window = activity?.window
        val hadSecure = (window?.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE != 0
        runCatching { window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { activity?.setRecentsScreenshotEnabled(false) }
        }
        onDispose {
            if (!hadSecure) runCatching { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching { activity?.setRecentsScreenshotEnabled(true) }
            }
        }
    }

    /*
     * And a word when someone tries anyway.
     *
     * Android 14 reports a capture attempt even when the window refuses it, which is the only
     * honest way to answer "did it save something?": it did not, and now the viewer says so
     * instead of leaving the person wondering.
     */
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        DisposableEffect(activity) {
            val host = activity
            val callback = Activity.ScreenCaptureCallback { captureRefused = true }
            if (host != null) runCatching { host.registerScreenCaptureCallback(context.mainExecutor, callback) }
            onDispose { if (host != null) runCatching { host.unregisterScreenCaptureCallback(callback) } }
        }
    }
    LaunchedEffect(captureRefused) {
        if (captureRefused) {
            delay(2600)
            captureRefused = false
        }
    }

    LaunchedEffect(message.id) {
        val url = message.mediaUrl
        if (url.isNullOrBlank()) {
            error = "This view-once media is no longer available."
            loading = false
            return@LaunchedEffect
        }
        val bytesResult = MediaFiles.bytes(url)
        val bytes = bytesResult.getOrElse { err ->
            error = err.message ?: "Could not load view-once media"
            loading = false
            return@LaunchedEffect
        }
        if (isVideo) {
            val file = withContext(Dispatchers.IO) {
                // Sweep first: a clip left behind by a process that died mid-view must not sit in
                // the cache folder, which is the one place a view-once file is ever written.
                context.cacheDir.listFiles { f -> f.name.startsWith("nc_vo_") }
                    ?.forEach { stale -> runCatching { stale.delete() } }
                File.createTempFile("nc_vo_", ".mp4", context.cacheDir).apply { writeBytes(bytes) }
            }
            tempVideoFile = file
        } else {
            val decoded = withContext(Dispatchers.Default) {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
            if (decoded == null) {
                error = "Could not decode image"
                loading = false
                return@LaunchedEffect
            }
            imageBitmap = decoded
        }
        // Burn on the server immediately once loaded for display. A hiccup on the way must not
        // leave a copy behind, so it is asked once more before the viewer is dismissed.
        if (onOpened().isFailure) {
            delay(500)
            onOpened()
        }
        loading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        // Block screenshots & screen recordings while the view-once viewer is on screen.
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow) {
            dialogWindow?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            onDispose {
                dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF05030D))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            when {
                loading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = Color(0xFFC084FC))
                        Text("Opening view-once media…", color = Color(0xFFE9D5FF), fontSize = 13.sp)
                    }
                }
                error != null -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(error.orEmpty(), color = Color(0xFFFCA5A5), fontSize = 14.sp, textAlign = TextAlign.Center)
                        Text(
                            text = "Close",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF7C3AED))
                                .clickable(onClick = onDismiss)
                                .padding(horizontal = 20.dp, vertical = 10.dp)
                        )
                    }
                }
                isVideo && tempVideoFile != null -> {
                    val file = tempVideoFile!!
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoURI(Uri.fromFile(file))
                                setOnPreparedListener { mp ->
                                    mp.isLooping = false
                                    start()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                imageBitmap != null -> {
                    Image(
                        bitmap = imageBitmap!!,
                        contentDescription = "View-once photo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Top bar with security pill & close button
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0x99000000))
                        .border(1.dp, Color(0x4DD8B4FE), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = Color(0xFFD8B4FE),
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "View once · disappears when closed",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(0x99000000))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (captureRefused) {
                Text(
                    text = "Screenshots are blocked here",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 26.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xCC000000))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}

/** The Activity behind [this] context, or null when there is none (a preview, a test). */
private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

/** Interactive inline poll card rendered inside [MessageBubble] for `MessageKind.Poll`. */
@Composable
fun PollBubbleContent(
    message: Message,
    mine: Boolean,
    livePoll: Poll?,
    myUserId: String?,
    onEnsureLoaded: (String) -> Unit,
    onVote: (pollId: String, optionIndices: List<Int>) -> Unit,
    onClose: (pollId: String) -> Unit
) {
    val extra = NcTheme.extra
    val summary = remember(message.text) { parsePollSummary(message.text) }
    val pollId = livePoll?.id ?: summary?.pollId

    LaunchedEffect(pollId) {
        if (!pollId.isNullOrBlank()) onEnsureLoaded(pollId)
    }

    val question = livePoll?.question ?: summary?.question ?: "Poll"
    val allowMultiple = livePoll?.allowMultiple ?: summary?.allowMultiple ?: false
    val isClosed = livePoll?.isClosed == true
    val totalVotes = livePoll?.totalVotes ?: 0
    val options = remember(livePoll, summary) {
        livePoll?.options ?: summary?.options?.mapIndexed { idx, text ->
            com.nchat.app.data.model.PollOption(index = idx, text = text, count = 0, votedByMe = false)
        }.orEmpty()
    }
    val canClose = !isClosed && livePoll != null && myUserId != null && livePoll.creatorId == myUserId

    val titleColor = if (mine) Color.White else extra.bubbleIncomingText
    val subColor = if (mine) Color.White.copy(alpha = 0.78f) else extra.textTertiary

    Column(
        modifier = Modifier.width(248.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Poll,
                contentDescription = null,
                tint = if (mine) Color(0xFFE9D5FF) else extra.accentText,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = if (isClosed) "POLL · CLOSED" else if (allowMultiple) "POLL · MULTI-CHOICE" else "POLL",
                color = subColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp
            )
        }

        Text(
            text = question,
            color = titleColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 20.sp
        )

        options.forEach { opt ->
            val fractionTarget = if (totalVotes > 0) (opt.count.toFloat() / totalVotes.toFloat()).coerceIn(0f, 1f) else 0f
            val animatedFraction by animateFloatAsState(
                targetValue = fractionTarget,
                animationSpec = tween(320),
                label = "pollBar_${opt.index}"
            )
            val pct = (fractionTarget * 100f).toInt()
            val rowShape = RoundedCornerShape(12.dp)
            val trackBg = if (mine) Color.White.copy(alpha = 0.14f) else extra.surfaceMuted
            val fillBrush = if (mine) {
                Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.22f)))
            } else {
                Brush.horizontalGradient(listOf(extra.accentSurface, extra.accentText.copy(alpha = 0.25f)))
            }
            val borderCol = when {
                opt.votedByMe && mine -> Color.White.copy(alpha = 0.85f)
                opt.votedByMe -> extra.accentText
                mine -> Color.White.copy(alpha = 0.22f)
                else -> extra.divider
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .clip(rowShape)
                    .background(trackBg)
                    .border(if (opt.votedByMe) 1.5.dp else 1.dp, borderCol, rowShape)
                    .clickable(enabled = !isClosed && !pollId.isNullOrBlank()) {
                        val id = pollId ?: return@clickable
                        val currentSelected = options.filter { it.votedByMe }.map { it.index }
                        val nextSelected = computeNextPollSelection(
                            current = currentSelected,
                            tappedIndex = opt.index,
                            allowMultiple = allowMultiple
                        )
                        onVote(id, nextSelected)
                    }
            ) {
                if (animatedFraction > 0.01f) {
                    Box(modifier = Modifier.matchParentSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(animatedFraction)
                                .fillMaxHeight()
                                .background(fillBrush)
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(
                                if (opt.votedByMe) {
                                    if (mine) Color.White else extra.accentText
                                } else {
                                    Color.Transparent
                                }
                            )
                            .border(
                                width = 1.5.dp,
                                color = if (mine) Color.White.copy(alpha = 0.8f) else extra.accentText,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (opt.votedByMe) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Voted",
                                tint = if (mine) Color(0xFF7C3AED) else Color.White,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                    Text(
                        text = opt.text,
                        color = titleColor,
                        fontSize = 13.sp,
                        fontWeight = if (opt.votedByMe) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (totalVotes > 0) "${opt.count} ($pct%)" else "${opt.count}",
                        color = subColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = when {
                    totalVotes == 1 -> "1 vote"
                    else -> "$totalVotes votes"
                },
                color = subColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            if (canClose && !pollId.isNullOrBlank()) {
                Text(
                    text = "Close poll",
                    color = if (mine) Color(0xFFFDE68A) else extra.accentText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onClose(pollId) }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

/** Pure helper computing the next selection indices on poll option tap (unit-tested in JUnit 4). */
fun computeNextPollSelection(
    current: List<Int>,
    tappedIndex: Int,
    allowMultiple: Boolean
): List<Int> = if (allowMultiple) {
    if (tappedIndex in current) current.filterNot { it == tappedIndex }
    else (current + tappedIndex).distinct().sorted()
} else {
    if (tappedIndex in current) emptyList() else listOf(tappedIndex)
}

/** Glass modal for creating a new poll in either a 1:1 DM or group conversation. */
@Composable
fun CreatePollDialog(
    creating: Boolean,
    onCreate: (question: String, options: List<String>, allowMultiple: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val extra = NcTheme.extra
    var question by remember { mutableStateOf("") }
    val options = remember { mutableStateListOf("", "") }
    var allowMultiple by remember { mutableStateOf(false) }

    val cleanedOptions = options.map { it.trim() }.filter { it.isNotEmpty() }
    val canSubmit = !creating && question.trim().isNotEmpty() && cleanedOptions.size >= 2

    Dialog(onDismissRequest = { if (!creating) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(extra.surfaceElevated)
                .border(1.dp, extra.glassBorder, RoundedCornerShape(22.dp))
                .verticalScroll(rememberScrollState())
                .padding(NcSpace.lg),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(extra.accentSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Poll,
                        contentDescription = null,
                        tint = extra.accentText,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Create Poll", color = extra.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("Ask a question with live voting", color = extra.textTertiary, fontSize = 11.sp)
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !creating, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = extra.textMuted, modifier = Modifier.size(18.dp))
                }
            }

            // Question field
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("QUESTION", color = extra.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
                PollTextInput(
                    value = question,
                    placeholder = "Ask a question…",
                    onValueChange = { if (it.length <= 200) question = it },
                    enabled = !creating
                )
            }

            // Options list
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("OPTIONS (${options.size}/10)", color = extra.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
                options.forEachIndexed { idx, value ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            PollTextInput(
                                value = value,
                                placeholder = "Option ${idx + 1}",
                                onValueChange = { next ->
                                    if (next.length <= 100) options[idx] = next
                                },
                                enabled = !creating
                            )
                        }
                        if (options.size > 2) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(extra.surfaceMuted)
                                    .clickable(enabled = !creating) { options.removeAt(idx) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove option", tint = extra.textMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                if (options.size < 10) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !creating) { options.add("") }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = extra.accentText, modifier = Modifier.size(16.dp))
                        Text("Add option", color = extra.accentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Allow multiple toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(extra.surfaceMuted)
                    .clickable(enabled = !creating) { allowMultiple = !allowMultiple }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Allow multiple answers", color = extra.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text("Voters can pick more than one option", color = extra.textTertiary, fontSize = 11.sp)
                }
                NcToggle(checked = allowMultiple, onCheckedChange = { if (!creating) allowMultiple = it })
            }

            // Submit CTA
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (canSubmit) Brush.linearGradient(extra.brandGradient)
                        else Brush.linearGradient(listOf(extra.divider, extra.divider))
                    )
                    .clickable(enabled = canSubmit) {
                        onCreate(question.trim(), cleanedOptions, allowMultiple)
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (creating) "Creating poll…" else "Send Poll",
                    color = if (canSubmit) Color.White else extra.textMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun PollTextInput(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean
) {
    val extra = NcTheme.extra
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(extra.surfaceMuted)
            .border(1.dp, extra.inputBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 11.dp)
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(fontSize = 14.sp, color = extra.textPrimary),
            cursorBrush = SolidColor(extra.accentText),
            modifier = Modifier.fillMaxWidth()
        )
        if (value.isEmpty()) {
            Text(text = placeholder, color = extra.textMuted, fontSize = 14.sp)
        }
    }
}
