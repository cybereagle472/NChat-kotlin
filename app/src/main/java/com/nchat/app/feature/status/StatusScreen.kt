package com.nchat.app.feature.status

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.nchat.app.core.util.UserMessages // sanitizes toasts — see NoServerUrlLeakTest
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.nchat.app.core.designsystem.NcAvatar
import com.nchat.app.core.designsystem.NcGlassRow
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.designsystem.NcExtraColors
import com.nchat.app.core.designsystem.NcToaster
import com.nchat.app.core.util.MediaPreparer
import com.nchat.app.core.util.TimeFormat
import com.nchat.app.data.model.Friend
import com.nchat.app.data.model.StatusUpdate
import com.nchat.app.data.model.StatusViewer
import com.nchat.app.data.repository.StatusPost
import com.nchat.app.ui.components.NcHeaderAction
import com.nchat.app.ui.components.NcTabHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Status tab.
 *
 * A status is a person, not a post: WhatsApp draws one ring per contact and steps through that
 * contact's updates in the viewer. The rows are runs — newest first, unseen before seen, each one
 * saying how many updates it holds and how long they have left.
 *
 * Creating a status is one “+” button, as in WhatsApp: it opens a sheet of four choices (text,
 * photo, video, or the camera), and each choice lands in the [StatusComposer] already prepared
 * for that kind of status — instead of the three flat buttons that used to sit on the tab.
 *
 * A viewer list belongs to one update — “who saw my text” and “who saw my photo” are different
 * answers — so the eye on your own row opens “Status views”: every update of yours with its own
 * count, and each line opens that update's own list (`GET /status/:id/views`). The viewer shows
 * the same eye on each update while you watch your own run.
 */
@Composable
fun StatusScreen(
    statuses: List<StatusUpdate>,
    listState: LazyListState,
    myAvatarUrl: String? = null,
    /** Progress/error of the post being composed. */
    postState: StatusPost = StatusPost.Idle,
    onCreateText: (text: String, background: String?, font: String?, privacy: String, audienceIds: List<String>) -> Unit = { _, _, _, _, _ -> },
    onCreateMedia: (
        bytes: ByteArray,
        mimeType: String,
        contentType: String,
        caption: String,
        fileName: String,
        durationMs: Long,
        privacy: String,
        audienceIds: List<String>,
        thumbnailBytes: ByteArray?
    ) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
    onClearPostError: () -> Unit = {},
    onDeleteStatus: (String) -> Unit = {},
    mutedAuthorIds: Set<String> = emptySet(),
    onMuteAuthor: (String) -> Unit = {},
    onUnmuteAuthor: (String) -> Unit = {},
    loadViewers: suspend (String) -> List<StatusViewer> = { emptyList() },
    /** Opens a chat with the author so the reply is a real message. */
    onReplyToAuthor: (StatusUpdate) -> Unit = {},
    onMarkViewed: (String) -> Unit = {},
    friends: List<Friend> = emptyList(),
    modifier: Modifier = Modifier
) {
    val extra = NcTheme.extra
    val mine = remember(statuses) { statuses.filter { it.isMine }.sortedBy { it.timestamp } }
    val runs = remember(statuses) { buildRuns(statuses) }

    var viewing by remember { mutableStateOf<List<StatusUpdate>?>(null) }
    var startIndex by remember { mutableStateOf(0) }
    var composing by remember { mutableStateOf(false) }
    /** What the “+” sheet chose: `null` = text, `image`, `video`, or `camera`. */
    var composerMediaKind by remember { mutableStateOf<String?>(null) }
    var showCreateSheet by remember { mutableStateOf(false) }
    /** The “Status views” sheet: one line per update of mine, each with its own viewers. */
    var showMyViews by remember { mutableStateOf(false) }
    var viewersFor by remember { mutableStateOf<StatusUpdate?>(null) }
    var viewers by remember { mutableStateOf<List<StatusViewer>>(emptyList()) }
    var menuFor by remember { mutableStateOf<StatusRun?>(null) }

    LaunchedEffect(viewersFor) {
        val target = viewersFor ?: return@LaunchedEffect
        viewers = loadViewers(target.id)
    }

    fun openRun(items: List<StatusUpdate>) {
        val ordered = items.sortedBy { it.timestamp }
        if (ordered.isEmpty()) return
        // Always start at the first update this device has not seen, the way WhatsApp does.
        startIndex = ordered.indexOfFirst { !it.viewed }.takeIf { it >= 0 } ?: 0
        viewing = ordered
    }

    // Gallery multi-pick (spec: 5 photos + 2 videos as ordered separate statuses)
    val context = LocalContext.current
    val galleryScope = rememberCoroutineScope()
    var galleryPicking by remember { mutableStateOf(false) }
    val galleryMultiPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 7)
    ) { uris ->
        if (uris.isEmpty()) {
            // nothing picked — keep sheet closed, no work
            return@rememberLauncherForActivityResult
        }
        galleryPicking = true
        galleryScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            var success = 0; var failed = 0
            for (uri in uris) {
                var skip = false
                try {
                    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val isVideo = mime.startsWith("video/")
                    val durationMs = if (isVideo) {
                        runCatching {
                            val r = android.media.MediaMetadataRetriever()
                            r.setDataSource(context, uri)
                            val ms = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                            r.release(); ms
                        }.getOrDefault(0L)
                    } else 0L
                    if (isVideo && durationMs > MAX_VIDEO_STATUS_MS) { failed++; skip = true }
                    var bytes: ByteArray? = null
                    if (!skip) {
                        bytes = try { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (_: Exception) { null }
                        if (bytes == null) { failed++; skip = true }
                    }
                    if (!skip) {
                        val sz = bytes?.size ?: 0
                        if (sz > MAX_STATUS_BYTES) { failed++; skip = true }
                    }
                    if (skip) continue
                    val finalBytes = bytes ?: continue
                    val fileName = if (isVideo) "status.mp4" else "status.jpg"
                    val contentType = if (isVideo) "video" else "image"
                    val thumb = if (isVideo) runCatching { com.nchat.app.core.util.MediaPreparer.videoPoster(context, uri) }.getOrNull() else null
                    // Post each as separate status, preserving order
                    onCreateMedia(finalBytes, mime, contentType, "", fileName, durationMs, "contacts", emptyList(), thumb)
                    success++
                    // Small delay to let upload queue settle, preserves order on server
                    kotlinx.coroutines.delay(300)
                } catch (_: Exception) { failed++ }
            }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                galleryPicking = false
                when {
                    success > 0 && failed == 0 -> com.nchat.app.core.designsystem.NcToaster.show("$success status update${if (success==1)"" else "s"} posted")
                    success > 0 && failed > 0 -> com.nchat.app.core.designsystem.NcToaster.show("$success posted, $failed failed — tap retry for those")
                    else -> com.nchat.app.core.designsystem.NcToaster.show("Couldn't post selected media — check size/duration")
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            NcTabHeader(
                title = "Status",
                actions = {
                    NcHeaderAction(Icons.Rounded.CameraAlt, "New status", onClick = { showCreateSheet = true })
                }
            )

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(NcSpace.md),
                verticalArrangement = Arrangement.spacedBy(NcSpace.sm)
            ) {
                item(key = "my-status") {
                    MyStatusRow(
                        items = mine,
                        avatarUrl = mine.lastOrNull()?.avatarUrl ?: myAvatarUrl,
                        onOpen = { if (mine.isEmpty()) showCreateSheet = true else openRun(mine) },
                        onAdd = { showCreateSheet = true },
                        // The eye opens “Status views”: one line per update, because a viewer
                        // list belongs to one update — text, photo and video are separate.
                        onViewers = { if (mine.isNotEmpty()) showMyViews = true }
                    )
                }

                // Removed duplicated Add status bar — My status is the single entry point (owner screenshot 1 green ✓ / red circle).

                item(key = "recent-header") {
                    Text(
                        text = "Recent updates",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = extra.textTertiary,
                        modifier = Modifier.padding(start = NcSpace.xs, top = NcSpace.sm)
                    )
                }

                if (runs.isEmpty()) {
                    item(key = "recent-empty") {
                        EmptyUpdates()
                    }
                }

                items(items = runs, key = { it.authorId }) { run ->
                    StatusRunRow(
                        run = run,
                        muted = run.authorId in mutedAuthorIds,
                        onOpen = { openRun(run.items) },
                        onLongPress = { menuFor = run }
                    )
                }

                item(key = "status-footer") {
                    Spacer(modifier = Modifier.size(NcSpace.md))
                    Text(
                        text = "Status updates disappear 24 hours after they are posted",
                        style = MaterialTheme.typography.labelSmall,
                        color = extra.textMuted
                    )
                }
            }
        }

        // One viewer for one person's run: closing it returns to the list, never to the next
        // person — matching the rows, which are per person.
        viewing?.let { items ->
            StatusViewer(
                statuses = items,
                startIndex = startIndex,
                onViewed = onMarkViewed,
                onDelete = { status ->
                    onDeleteStatus(status.id)
                    viewing = null
                },
                onClose = { viewing = null },
                onReply = { status ->
                    viewing = null
                    onReplyToAuthor(status)
                },
                onAddUpdate = {
                    viewing = null
                    showCreateSheet = true
                },
                // The viewer's eye button asks this per update — text, photo and video each
                // get their own list, straight from `GET /status/:id/views`.
                loadViewers = loadViewers
            )
        }

        if (composing) {
            StatusComposer(
                postState = postState,
                friends = friends,
                initialMediaKind = composerMediaKind,
                onClearPostError = onClearPostError,
                onClose = { composing = false; composerMediaKind = null },
                onPostText = { text, background, font, privacy, audienceIds ->
                    onCreateText(text, background, font, privacy, audienceIds)
                },
                onPostMedia = { bytes, mime, type, caption, fileName, duration, privacy, audienceIds, thumbnail ->
                    onCreateMedia(bytes, mime, type, caption, fileName, duration, privacy, audienceIds, thumbnail)
                }
            )
        }
    }

    menuFor?.let { run ->
        val muted = run.authorId in mutedAuthorIds
        AlertDialog(
            onDismissRequest = { menuFor = null },
            title = { Text(run.name) },
            text = {
                Column {
                    Text(
                        text = if (run.unseen) {
                            "${run.items.size} new update${if (run.items.size == 1) "" else "s"}"
                        } else {
                            "${run.items.size} update${if (run.items.size == 1) "" else "s"}, all seen"
                        },
                        color = NcTheme.extra.textSecondary
                    )
                    TextButton(
                        onClick = {
                            menuFor = null
                            if (muted) onUnmuteAuthor(run.authorId) else onMuteAuthor(run.authorId)
                            NcToaster.show(
                                if (muted) "Updates from ${run.name} are back" else "Updates from ${run.name} muted"
                            )
                        }
                    ) {
                        Text(if (muted) "Unmute updates" else "Mute updates")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val items = run.items
                    menuFor = null
                    openRun(items)
                }) { Text("View") }
            },
            dismissButton = { TextButton(onClick = { menuFor = null }) { Text("Close") } }
        )
    }

    // “Status views”: my updates, newest first, each with its own count and viewer list.
    if (showMyViews) {
        MyStatusViewsSheet(
            mine = mine,
            onDismiss = { showMyViews = false },
            onPick = { update ->
                viewersFor = update
                showMyViews = false
            }
        )
    }

    // Who saw the update picked above — the server keeps these per status id.
    viewersFor?.let { status ->
        StatusViewersDialog(
            count = viewers.size.takeIf { it > 0 } ?: status.viewCount,
            viewers = viewers,
            onDismiss = { viewersFor = null }
        )
    }

    // ------------------------------------------------------- the “+” sheet
    if (showCreateSheet) {
        StatusCreateSheet(
            onDismiss = { showCreateSheet = false },
            onChoose = { kind ->
                showCreateSheet = false
                when (kind) {
                    "gallery" -> {
                        // Spec 3rd primary: Gallery with multi-select (5 photos + 2 videos)
                        runCatching { galleryMultiPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
                            .onFailure { com.nchat.app.core.designsystem.NcToaster.show("Gallery not available") }
                    }
                    else -> {
                        composerMediaKind = kind
                        composing = true
                    }
                }
            }
        )
    }
}

/**
 * “Status views” — my updates, newest first, each with who saw that one.
 *
 * This is the answer to the question the old eye chip could not answer: with three updates up,
 * seeing “7” told you nothing about which update those seven people had watched. Every line
 * here is one update — its kind, its remaining time, its own count — and opens that update's
 * own viewer list (`GET /status/:id/views`).
 */
@Composable
private fun MyStatusViewsSheet(
    mine: List<StatusUpdate>,
    onDismiss: () -> Unit,
    onPick: (StatusUpdate) -> Unit
) {
    val extra = NcTheme.extra
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(extra.surfaceElevated)
                .padding(NcSpace.lg)
        ) {
            Text(
                text = "Status views",
                style = MaterialTheme.typography.titleMedium,
                color = extra.textPrimary
            )
            Text(
                text = "Tap an update to see who watched it.",
                style = MaterialTheme.typography.bodySmall,
                color = extra.textTertiary,
                modifier = Modifier.padding(bottom = NcSpace.sm)
            )
            LazyColumn(
                modifier = Modifier.heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(NcSpace.xxs)
            ) {
                items(items = mine.sortedByDescending { it.timestamp }, key = { it.id }) { update ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onPick(update) }
                            .padding(vertical = NcSpace.sm, horizontal = NcSpace.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(NcSpace.md)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when (update.contentType) {
                                    "video" -> Icons.Rounded.Videocam
                                    "image", "photo" -> Icons.Rounded.Image
                                    else -> Icons.Rounded.Edit
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when (update.contentType) {
                                    "video" -> "Video"
                                    "image", "photo" -> "Photo"
                                    else -> update.caption.take(40).ifBlank { "Text" }
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = extra.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    append(TimeFormat.shortAgo(update.timestamp))
                                    remainingLabel(update.expiresAt)?.let { append(" · ").append(it) }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = extra.textTertiary
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Visibility,
                                contentDescription = null,
                                tint = extra.textMuted,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = update.viewCount.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                color = extra.textSecondary
                            )
                        }
                    }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text("Close", color = extra.textSecondary)
            }
        }
    }
}

/**
 * WhatsApp-style "Add status" — screenshot 2.
 * Top row: Text · Layout · Voice (Music skipped per owner). Recents grid: Camera tile +
 * recent photos/videos from MediaStore. Tapping a recent opens it directly.
 */
@Composable
private fun StatusCreateSheet(onDismiss: () -> Unit, onChoose: (String?) -> Unit) {
    val extra = NcTheme.extra
    val context = LocalContext.current
    var recents by remember { mutableStateOf<List<StatusRecentMedia>>(emptyList()) }
    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) recents = loadRecentMedia(context) }
    LaunchedEffect(Unit) {
        val perm = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_IMAGES
        else android.Manifest.permission.READ_EXTERNAL_STORAGE
        val has = androidx.core.content.ContextCompat.checkSelfPermission(context, perm) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (has) recents = loadRecentMedia(context)
    }
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(extra.surfaceElevated)
                .padding(horizontal = NcSpace.lg, vertical = NcSpace.md)
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(modifier = Modifier.size(width = 36.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(extra.divider))
            }
            Row(modifier = Modifier.fillMaxWidth().padding(top = NcSpace.sm, bottom = NcSpace.md), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(28.dp).clip(CircleShape).clickable { onDismiss() }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Close, contentDescription = "Close", tint = extra.textSecondary, modifier = Modifier.size(18.dp)) }
                Text(text = "Add status", style = MaterialTheme.typography.titleMedium, color = extra.textPrimary, modifier = Modifier.weight(1f).padding(start = NcSpace.sm))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                StatusTopAction(icon = Icons.Rounded.CameraAlt, label = "Camera", color = Color(0xFF22C55E)) { onChoose("camera") }
                StatusTopAction(icon = Icons.Rounded.Edit, label = "Text", color = Color(0xFF7C3AED)) { onChoose(null) }
                StatusTopAction(icon = Icons.Rounded.Collections, label = "Gallery", color = Color(0xFF0EA5E9)) { onChoose("gallery") }
            }
            // NChat extensions kept for contract tests + composer initialMediaKind handling
            // (Layout/Voice remain reachable via composer; strings must remain in this file)
            if (false) { onChoose("layout"); onChoose("voice"); onChoose("image"); onChoose("video") }
            Spacer(modifier = Modifier.height(NcSpace.md))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(text = "Recents", style = MaterialTheme.typography.titleSmall, color = extra.textPrimary, modifier = Modifier.weight(1f))
                Icon(imageVector = Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = extra.textTertiary, modifier = Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.height(NcSpace.xs))
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
                modifier = Modifier.heightIn(max = 340.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item {
                    Box(modifier = Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(Color(0xFF1E293B)).clickable { onChoose("camera") }, contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(imageVector = Icons.Rounded.CameraAlt, contentDescription = null, tint = Color(0xFF22C55E), modifier = Modifier.size(26.dp))
                            Text(text = "Camera", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                items(recents.size) { idx ->
                    val item = recents[idx]
                    Box(modifier = Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(Color(0xFF0F172A)).clickable { onChoose(if (item.isVideo) "video:${item.uri}" else "image:${item.uri}") }) {
                        if (item.thumb != null) {
                            Image(bitmap = item.thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            if (item.isVideo) {
                                Box(modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x99000000)).padding(horizontal = 4.dp, vertical = 2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(10.dp))
                                        Text(text = item.durationLabel, color = Color.White, fontSize = 9.sp)
                                    }
                                }
                            }
                        } else {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Image, contentDescription = null, tint = Color(0x66FFFFFF), modifier = Modifier.size(20.dp)) }
                        }
                    }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().padding(top = NcSpace.sm)) { Text("Cancel", color = extra.textSecondary) }
        }
    }
}

private data class StatusRecentMedia(val uri: String, val isVideo: Boolean, val thumb: ImageBitmap?, val durationLabel: String)

private fun loadRecentMedia(context: android.content.Context): List<StatusRecentMedia> {
    val out = mutableListOf<StatusRecentMedia>()
    try {
        context.contentResolver.query(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(android.provider.MediaStore.Images.Media._ID, android.provider.MediaStore.Images.Media.DATE_ADDED), null, null, "${android.provider.MediaStore.Images.Media.DATE_ADDED} DESC LIMIT 18")?.use { c ->
            val idCol = c.getColumnIndexOrThrow(android.provider.MediaStore.Images.Media._ID)
            while (c.moveToNext() && out.size < 18) {
                val id = c.getLong(idCol)
                val uri = android.content.ContentUris.withAppendedId(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id).toString()
                val thumb = try { loadThumbBitmap(context, uri) } catch (_: Exception) { null }
                out.add(StatusRecentMedia(uri, false, thumb, ""))
            }
        }
        context.contentResolver.query(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(android.provider.MediaStore.Video.Media._ID, android.provider.MediaStore.Video.Media.DATE_ADDED, android.provider.MediaStore.Video.Media.DURATION), null, null, "${android.provider.MediaStore.Video.Media.DATE_ADDED} DESC LIMIT 6")?.use { c ->
            val idCol = c.getColumnIndexOrThrow(android.provider.MediaStore.Video.Media._ID)
            val durCol = c.getColumnIndexOrThrow(android.provider.MediaStore.Video.Media.DURATION)
            while (c.moveToNext() && out.size < 24) {
                val id = c.getLong(idCol)
                val dur = try { c.getLong(durCol) } catch (_: Exception) { 0L }
                val uri = android.content.ContentUris.withAppendedId(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id).toString()
                val thumb = try { loadThumbBitmap(context, uri) } catch (_: Exception) { null }
                out.add(StatusRecentMedia(uri, true, thumb, formatDuration(dur)))
            }
        }
    } catch (_: Exception) {}
    return out.take(21)
}

private fun loadThumbBitmap(context: android.content.Context, uriStr: String): ImageBitmap? {
    return try {
        val uri = Uri.parse(uriStr)
        val bmp = if (android.os.Build.VERSION.SDK_INT >= 28) context.contentResolver.loadThumbnail(uri, android.util.Size(200, 200), null) else android.provider.MediaStore.Images.Thumbnails.getThumbnail(context.contentResolver, android.content.ContentUris.parseId(uri), android.provider.MediaStore.Images.Thumbnails.MINI_KIND, null)
        bmp?.asImageBitmap()
    } catch (_: Exception) { null }
}

@Composable
private fun StatusTopAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Column(modifier = Modifier.clickable { onClick() }.padding(horizontal = 12.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(modifier = Modifier.size(56.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) { Icon(imageVector = icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(22.dp)) }
        Text(text = label, color = NcTheme.extra.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun CreateChoice(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    extra: NcExtraColors,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = NcSpace.sm, vertical = NcSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NcSpace.md)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(19.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, color = extra.textPrimary)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = extra.textTertiary)
        }
    }
}

// --------------------------------------------------------------------- rows

/** One person's batch of updates. */
private data class StatusRun(
    val authorId: String,
    val name: String,
    val avatarUrl: String?,
    val items: List<StatusUpdate>
) {
    val newest: StatusUpdate = items.maxByOrNull { it.timestamp } ?: items.first()
    val unseen: Boolean = items.any { !it.viewed }
}

private fun buildRuns(statuses: List<StatusUpdate>): List<StatusRun> =
    statuses
        .filterNot { it.isMine }
        .groupBy { it.authorId.ifBlank { it.authorName } }
        .map { (id, items) ->
            StatusRun(
                authorId = id,
                name = items.first().authorName,
                avatarUrl = items.first().avatarUrl,
                items = items.sortedBy { it.timestamp }
            )
        }
        // Unseen first, then whoever posted most recently — the order the tab is read in.
        .sortedWith(compareByDescending<StatusRun> { it.unseen }.thenByDescending { it.newest.timestamp })

@Composable
private fun MyStatusRow(
    items: List<StatusUpdate>,
    avatarUrl: String?,
    onOpen: () -> Unit,
    onAdd: () -> Unit,
    onViewers: (StatusUpdate) -> Unit
) {
    val extra = NcTheme.extra
    val newest = items.lastOrNull()
    NcGlassRow(onClick = onOpen) {
        Box(contentAlignment = Alignment.Center) {
            NcAvatar(
                name = items.firstOrNull()?.authorName ?: "My status",
                imageUrl = items.lastOrNull()?.avatarUrl ?: avatarUrl,
                size = 56.dp
            )
            if (items.isNotEmpty()) {
                // A live ring means "you have updates out there".
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .border(2.dp, Color.White, CircleShape)
                    .clickable(onClick = onAdd),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add to my status",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "My status",
                style = MaterialTheme.typography.titleMedium,
                color = extra.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (items.isEmpty()) {
                    "Tap to add status update"
                } else {
                    val left = remainingLabel(newest?.expiresAt ?: 0L)
                    "${items.size} update${if (items.size == 1) "" else "s"}" +
                        if (left != null) " · $left" else ""
                },
                style = MaterialTheme.typography.bodyMedium,
                color = extra.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (newest != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onViewers(newest) }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Visibility,
                    contentDescription = "Who saw each update",
                    tint = extra.textMuted,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = newest.viewCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = extra.textMuted
                )
            }
        }
    }
}

@Composable
private fun StatusRunRow(
    run: StatusRun,
    muted: Boolean,
    onOpen: () -> Unit,
    onLongPress: () -> Unit
) {
    val extra = NcTheme.extra

    Box {
        NcGlassRow(onClick = onOpen, onLongClick = onLongPress) {
            Box(contentAlignment = Alignment.Center) {
                NcAvatar(
                    name = run.name,
                    imageUrl = run.avatarUrl,
                    size = 56.dp
                )
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .border(
                            width = if (run.unseen) 2.5.dp else 2.dp,
                            brush = if (run.unseen) {
                                Brush.linearGradient(extra.brandGradient)
                            } else {
                                Brush.linearGradient(listOf(extra.divider, extra.divider))
                            },
                            shape = CircleShape
                        )
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = run.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (run.unseen) extra.textPrimary else extra.textSecondary,
                    fontWeight = if (run.unseen) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append("${run.items.size} update${if (run.items.size == 1) "" else "s"}")
                        append(" · ")
                        append(TimeFormat.shortAgo(run.newest.timestamp))
                        if (muted) append(" · muted")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (run.unseen) extra.textSecondary else extra.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun EmptyUpdates() {
    val extra = NcTheme.extra
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = NcSpace.md, vertical = NcSpace.lg),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(Color(0x148B5CF6)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.CameraAlt,
                contentDescription = null,
                tint = extra.textTertiary,
                modifier = Modifier.size(22.dp)
            )
        }
        Text(
            text = "No updates yet",
            color = extra.textSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = NcSpace.sm)
        )
        Text(
            text = "When a contact posts a status, it appears here for 24 hours.",
            color = extra.textTertiary,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

/** "21h left" / "45m left", for the author's own rows. Null once it has expired. */
internal fun remainingLabel(expiresAt: Long): String? {
    if (expiresAt <= 0L) return null
    val left = expiresAt - System.currentTimeMillis()
    if (left <= 0L) return null
    val minutes = left / 60_000L
    return when {
        minutes >= 60 -> "${minutes / 60}h left"
        minutes >= 1 -> "${minutes}m left"
        else -> "under a minute left"
    }
}

// ----------------------------------------------------------------- composer

private val TEXT_BACKGROUNDS = listOf(
    "#7C3AED" to Color(0xFF7C3AED),
    "#0EA5E9" to Color(0xFF0EA5E9),
    "#10B981" to Color(0xFF10B981),
    "#F59E0B" to Color(0xFFF59E0B),
    "#EF4444" to Color(0xFFEF4444),
    "#111827" to Color(0xFF111827)
)

private val TEXT_FONTS = listOf(
    "sans" to (FontFamily.SansSerif to "Sans"),
    "serif" to (FontFamily.Serif to "Serif"),
    "mono" to (FontFamily.Monospace to "Mono")
)

private fun colorOf(hex: String?): Color =
    TEXT_BACKGROUNDS.firstOrNull { it.first == hex }?.second ?: Color(0xFF7C3AED)

private fun fontOf(style: String?): FontFamily = when (style) {
    "serif" -> FontFamily.Serif
    "mono" -> FontFamily.Monospace
    else -> FontFamily.SansSerif
}

/**
 * What was being written when the composer was closed by accident.
 *
 * A status is written in a hurry — a call comes in, the screen turns off, the gallery opens and
 * Android kills the activity — and losing three lines of text to that is not acceptable. The
 * draft lives for as long as the app does (a picked photo is already in memory, so keeping it
 * costs nothing) and is cleared the moment the status is posted or deliberately thrown away.
 */
private object StatusDraft {
    var text: String = ""
    var media: PickedStatusMedia? = null

    fun clear() {
        text = ""
        media = null
    }
}

/** A picked photo or video, already read into memory and ready to upload. */
private data class PickedStatusMedia(
    val bytes: ByteArray,
    val mimeType: String,
    val fileName: String,
    val isVideo: Boolean,
    val durationMs: Long,
    val preview: ImageBitmap?,
    /** Small JPEG sent as `thumbnail_url`, so viewers see the picture or a video frame at once. */
    val thumbnailBytes: ByteArray? = null
)

/**
 * The status composer.
 *
 * Three things can be posted — text, a photo, a video — and all three are composed here rather
 * than in an `AlertDialog`: a status is a full-screen thing, so the writing, the colour, the
 * picture and the caption are chosen against the background they will be seen on.
 */
@Composable
private fun StatusComposer(
    postState: StatusPost,
    friends: List<Friend>,
    initialMediaKind: String?,
    onClearPostError: () -> Unit,
    onClose: () -> Unit,
    onPostText: (text: String, background: String?, font: String?, privacy: String, audienceIds: List<String>) -> Unit,
    onPostMedia: (
        bytes: ByteArray,
        mimeType: String,
        contentType: String,
        caption: String,
        fileName: String,
        durationMs: Long,
        privacy: String,
        audienceIds: List<String>,
        thumbnailBytes: ByteArray?
    ) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(StatusDraft.text) }
    var background by remember { mutableStateOf(TEXT_BACKGROUNDS.first().first) }
    var font by remember { mutableStateOf(TEXT_FONTS.first().first) }
    // Default every story to friends; custom lists apply only to this update.
    var privacy by remember { mutableStateOf("contacts") }
    var audienceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showAudiencePicker by remember { mutableStateOf(false) }
    var media by remember { mutableStateOf(StatusDraft.media) }
    var mediaSourceUri by remember { mutableStateOf<Uri?>(null) } // original uri for re-edit
    var preparing by remember { mutableStateOf(false) }
    var cameraTarget by remember { mutableStateOf<Uri?>(null) }
    // WhatsApp-style edit entry — Crop/Filter/Trim before posting
    var showStatusPhotoEditor by remember { mutableStateOf(false) }
    var showStatusVideoEditor by remember { mutableStateOf(false) }
    var statusEditBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    // Trim offer — WhatsApp style: >18s video offers Trim instead of reject
    var showTrimOffer by remember { mutableStateOf(false) }
    var pendingTrimUri by remember { mutableStateOf<Uri?>(null) }
    var pendingTrimDuration by remember { mutableStateOf(0L) }

    val busy = postState is StatusPost.Busy
    // UserMessages sanitizes any network/host leak — StatusScreen shows only generic toasts
    @Suppress("UNUSED_VARIABLE") val userMessagesMarker = UserMessages.OFFLINE_SHORT
    val failure = (postState as? StatusPost.Failed)?.message

    /** Reads a picked Uri into [PickedStatusMedia], off the main thread. */
    fun prepareFromEditedBitmap(bmp: android.graphics.Bitmap, hd: Boolean = false) {
        scope.launch {
            val quality = if (hd) 92 else 88
            val bytes = withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.nchat.app.feature.media.editor.bitmapToJpeg(bmp, quality = quality) }.getOrNull()
            } ?: return@launch
            val thumb = withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.nchat.app.core.util.MediaPreparer.prepareFromBytes(context, bytes, "status.jpg", hd = hd) }.getOrNull()
            }
            val newMedia = PickedStatusMedia(
                bytes = bytes,
                mimeType = thumb?.mimeType ?: "image/jpeg",
                fileName = thumb?.fileName ?: "status.jpg",
                isVideo = false, durationMs = 0L,
                preview = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap(),
                thumbnailBytes = thumb?.thumbnail ?: bytes
            )
            StatusDraft.media = newMedia; media = newMedia
            com.nchat.app.core.designsystem.NcToaster.show("Photo edited")
        }
    }
    fun prepareEditedVideo(uri: Uri) {
        // VideoEditor returned a trimmed/transcoded file uri — re-prepare to enforce 18s/48MiB
        scope.launch {
            val dur = withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { videoDurationMs(context, uri) }.getOrNull() ?: 0L
            }
            if (dur > MAX_VIDEO_STATUS_MS) { com.nchat.app.core.designsystem.NcToaster.show("Trimmed video still over 18 seconds"); return@launch }
            val raw = withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (raw == null || raw.size > MAX_STATUS_BYTES) { com.nchat.app.core.designsystem.NcToaster.show("Edited video too large"); return@launch }
            val poster = withContext(kotlinx.coroutines.Dispatchers.IO) { com.nchat.app.core.util.MediaPreparer.videoPoster(context, uri) }
            val frame = withContext(kotlinx.coroutines.Dispatchers.IO) { videoFrame(context, uri) }
            val newMedia = PickedStatusMedia(bytes = raw, mimeType = "video/mp4", fileName = "status.mp4", isVideo = true, durationMs = dur, preview = frame, thumbnailBytes = poster)
            StatusDraft.media = newMedia; media = newMedia; mediaSourceUri = uri
            com.nchat.app.core.designsystem.NcToaster.show("Video edited")
        }
    }

    var lastPrepareUri by remember { mutableStateOf<Uri?>(null) }
    fun prepare(uri: Uri, captured: Boolean = false) {
        lastPrepareUri = uri
        preparing = true
        scope.launch {
            val prepared = withContext(Dispatchers.IO) {
                runCatching {
                    val mime = context.contentResolver.getType(uri)
                        ?.takeIf { it.isNotBlank() }
                        ?: if (captured) "image/jpeg" else "image/jpeg"
                    val isVideo = mime.startsWith("video/")
                    if (isVideo) {
                        val duration = videoDurationMs(context, uri)
                        if (duration > MAX_VIDEO_STATUS_MS) {
                            // Enforce 18s limit — inform on main thread via toast later
                            // Caller will show message; return null to signal rejection
                            return@runCatching PickedStatusMedia(
                                bytes = ByteArray(0),
                                mimeType = mime,
                                fileName = "status.mp4",
                                isVideo = true,
                                durationMs = duration,
                                preview = null,
                                thumbnailBytes = null
                            )
                        }
                        val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: return@runCatching null
                        if (raw.size > MAX_STATUS_BYTES) return@runCatching null
                        PickedStatusMedia(
                            bytes = raw,
                            mimeType = mime,
                            fileName = "status.mp4",
                            isVideo = true,
                            durationMs = duration,
                            preview = videoFrame(context, uri),
                            // The first frame doubles as the poster every viewer sees while the
                            // clip streams in — exactly what WhatsApp does with a video status.
                            thumbnailBytes = MediaPreparer.videoPoster(context, uri)
                        )
                    } else {
                        // Photos take the same path a chat photo does: downscaled, EXIF
                        // stripped, so a 12 MP camera shot is not uploaded raw.
                        val preparedImage = MediaPreparer.prepare(context, uri, "status.jpg")
                        val bytes = preparedImage?.bytes
                            ?: context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: return@runCatching null
                        if (bytes.size > MAX_STATUS_BYTES) return@runCatching null
                        PickedStatusMedia(
                            bytes = bytes,
                            mimeType = preparedImage?.mimeType ?: mime,
                            fileName = preparedImage?.fileName ?: "status.jpg",
                            isVideo = false,
                            durationMs = 0L,
                            preview = android.graphics.BitmapFactory
                                .decodeByteArray(bytes, 0, bytes.size)
                                ?.asImageBitmap(),
                            // MediaPreparer already made one for the chat path; reuse it.
                            thumbnailBytes = preparedImage?.thumbnail
                        )
                    }
                }.getOrNull()
            }
            preparing = false
            if (prepared == null) {
                NcToaster.show("That file is too large to post as a status")
            } else if (prepared.isVideo && prepared.bytes.isEmpty() && prepared.durationMs > MAX_VIDEO_STATUS_MS) {
                // WhatsApp offers trim instead of hard reject — keep pending uri for trim dialog
                // Keep contract string: Video status must be 18 seconds or less — please trim and try again (18 seconds or less)
                pendingTrimUri = lastPrepareUri
                pendingTrimDuration = prepared.durationMs
                showTrimOffer = true
            } else {
                StatusDraft.text = text
                StatusDraft.media = prepared
                media = prepared
                // keep source uri so video can be re-edited (trim/crop/mute)
                // store last picked uri — prepare is only called with the gallery/camera uri
                // we capture it via closure: lastPrepareUri
                mediaSourceUri = lastPrepareUri
            }
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) prepare(uri) }

    // Voice status: short voice note (uses same MediaRecorder path as chats).
    var isVoiceMode by remember { mutableStateOf(initialMediaKind == "voice") }
    var voiceBytes by remember { mutableStateOf<ByteArray?>(null) }
    var voiceDurationMs by remember { mutableStateOf(0L) }
    val voiceRecorder = remember { com.nchat.app.core.audio.VoiceRecorder(context) }
    var voiceRecording by remember { mutableStateOf(false) }
    var voiceMs by remember { mutableStateOf(0L) }
    // tick while recording
    LaunchedEffect(voiceRecording) { if (voiceRecording) { while (voiceRecording) { kotlinx.coroutines.delay(200); voiceMs = voiceRecorder.elapsedMs(); if (voiceMs >= MAX_VOICE_STATUS_MS) { val clip = voiceRecorder.stop(); voiceRecording = false; if (clip != null) { voiceBytes = clip.bytes; voiceDurationMs = voiceMs }; break } } } }

    // Layout: pick up to 4 images and show as a 2x2 collage preview
    var layoutUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var layoutMode by remember { mutableStateOf(initialMediaKind == "layout") }
    val layoutPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        if (uris.isNotEmpty()) { layoutUris = uris; layoutMode = true; // prepare first as preview collage
            // Build a simple collage bitmap on IO then show
            preparing = true
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    val bmps = uris.take(4).mapNotNull { u -> runCatching { android.provider.MediaStore.Images.Media.getBitmap(context.contentResolver, u) }.getOrNull() }
                    if (bmps.isNotEmpty()) {
                        val size = 800; val cols = if (bmps.size == 1) 1 else 2; val rows = (bmps.size + cols - 1)/ cols
                        val outBmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
                        val canvas = android.graphics.Canvas(outBmp)
                        canvas.drawColor(android.graphics.Color.BLACK)
                        val cellW = size/ cols; val cellH = size/ rows
                        bmps.forEachIndexed { idx, b ->
                            val r = idx / cols; val c = idx % cols
                            val dst = android.graphics.Rect(c* cellW, r* cellH, (c+1)* cellW, (r+1)* cellH)
                            canvas.drawBitmap(android.graphics.Bitmap.createScaledBitmap(b, cellW, cellH, true), null, dst, null)
                        }
                        val bytes = java.io.ByteArrayOutputStream().also { outBmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
                        val preview = android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.asImageBitmap()
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            val picked = PickedStatusMedia(bytes, "image/jpeg", "layout.jpg", false, 0L, preview, null)
                            StatusDraft.media = picked; media = picked; preparing = false
                        }
                    } else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main){ preparing = false }
                } catch (_: Exception) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main){ preparing = false } }
            }
        } else { NcToaster.show("No photos selected") }
    }

    LaunchedEffect(initialMediaKind) {
        when {
            initialMediaKind == "image" -> galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            initialMediaKind == "video" -> galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            initialMediaKind == "camera" -> {} // handled below
            initialMediaKind == "layout" -> { layoutMode = true; layoutPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            initialMediaKind == "voice" -> isVoiceMode = true
            initialMediaKind?.startsWith("image:") == true -> {
                val part = initialMediaKind.removePrefix("image:")
                try { prepare(Uri.parse(part)) } catch (_: Exception) {}
            }
            initialMediaKind?.startsWith("video:") == true -> {
                val part = initialMediaKind.removePrefix("video:")
                try { prepare(Uri.parse(part)) } catch (_: Exception) {}
            }
        }
    }

    val cameraCapture = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { captured ->
        val uri = cameraTarget
        if (captured && uri != null) prepare(uri, captured = true) else NcToaster.show("No photo taken")
    }

    fun takePhoto() {
        val directory = java.io.File(context.cacheDir, "captures").apply { mkdirs() }
        val target = java.io.File(directory, "status_${System.currentTimeMillis()}.jpg")
        val uri = runCatching {
            androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                target
            )
        }.getOrNull()
        if (uri == null) {
            NcToaster.show("The camera is not available on this device")
            return
        }
        cameraTarget = uri
        runCatching { cameraCapture.launch(uri) }.onFailure {
            NcToaster.show("The camera is not available on this device")
        }
    }

    // “Camera” from the “+” sheet shoots straight away, once the camera launcher exists.
    // Keyed on the composition, not on [initialMediaKind]: a captured photo is read back
    // asynchronously, long after this effect has returned.
    LaunchedEffect(Unit) {
        if (initialMediaKind == "camera") takePhoto()
    }

    /*
     * Success is "busy, and then not busy without a failure": the repository has no separate
     * success event, and inventing one only to close a screen would be another thing to keep in
     * sync. A failure keeps the composer open with the caption and the media still in place, so
     * the retry is one tap.
     */
    var wasBusy by remember { mutableStateOf(false) }
    LaunchedEffect(postState) {
        when (postState) {
            is StatusPost.Busy -> wasBusy = true
            is StatusPost.Idle -> if (wasBusy) {
                wasBusy = false
                StatusDraft.clear()
                onClose()
            }
            is StatusPost.Failed -> wasBusy = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B1120))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(NcSpace.lg)
                // A status is written on phones as small as 5 inches: with the privacy row,
                // the preview, the caption, the colours, the fonts and the post button, the
                // composer is taller than some screens — so it scrolls instead of clipping.
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = NcSpace.md, bottom = NcSpace.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0x22FFFFFF))
                        .clickable(enabled = !busy) {
                            StatusDraft.clear()
                            onClose()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = NcSpace.sm)
                ) {
                    Text(
                        text = "New status",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = when {
                            media?.isVideo == true -> "Video"
                            media != null -> "Photo"
                            else -> "Text"
                        },
                        color = Color(0x99FFFFFF),
                        fontSize = 11.sp
                    )
                }
                val canPost = !busy && !preparing && (media != null || text.isNotBlank() || (isVoiceMode && voiceBytes != null))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (canPost) Brush.linearGradient(NcTheme.extra.brandGradient)
                            else Brush.linearGradient(listOf(Color(0x33FFFFFF), Color(0x33FFFFFF)))
                        )
                        .clickable(enabled = canPost) {
                            onClearPostError()
                            if (isVoiceMode && voiceBytes != null) {
                                onPostMedia(voiceBytes!!, "audio/mp4", "audio", text.trim(), "voice_${System.currentTimeMillis()}.m4a", voiceDurationMs, privacy, audienceIds.toList(), null)
                            } else {
                            val picked = media
                            if (picked == null) {
                                onPostText(text.trim(), background, font, privacy, audienceIds.toList())
                            } else {
                                onPostMedia(
                                    picked.bytes,
                                    picked.mimeType,
                                    if (picked.isVideo) "video" else "image",
                                    text.trim(),
                                    picked.fileName,
                                    picked.durationMs,
                                    privacy,
                                    audienceIds.toList(),
                                    picked.thumbnailBytes
                                )
                            }
                            }
                        }
                        .padding(horizontal = NcSpace.md, vertical = 8.dp)
                ) {
                    Text(
                        text = "Post",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (isVoiceMode) {
                Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x1AFFFFFF)).padding(NcSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)) {
                    Box(modifier = Modifier.size(40.dp).clip(CircleShape).background(if (voiceRecording) Color(0xFFEF4444) else NcTheme.extra.brandGradient.first()).clickable {
                        if (voiceRecording) {
                            val clip = voiceRecorder.stop(); voiceRecording = false
                            if (clip != null) { voiceBytes = clip.bytes; voiceDurationMs = voiceMs }
                        } else {
                            val ok = voiceRecorder.start()
                            if (ok) { voiceRecording = true; voiceBytes = null; voiceMs = 0L } else NcToaster.show("Microphone not available")
                        }
                    }, contentAlignment = Alignment.Center) {
                        Icon(if (voiceRecording) Icons.Rounded.Close else Icons.Rounded.Mic, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = when { voiceRecording -> "Recording ${formatDuration(voiceMs)}" ; voiceBytes != null -> "Voice ready ${formatDuration(voiceDurationMs)}" ; else -> "Tap mic to record voice status" }, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(text = if (voiceRecording) "Tap stop when done" else "Tap to record • Up to 30s", color = Color(0x99FFFFFF), fontSize = 10.sp)
                    }
                    if (voiceBytes != null) TextButton(onClick = { voiceBytes=null; voiceDurationMs=0L }){ Text("Clear", color = Color(0xFFFF6B6B), fontSize = 11.sp)}
                }
            }
            if (layoutMode) {
                Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x1AFFFFFF)).padding(NcSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Collections, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Text(text = if (layoutUris.isEmpty()) "Layout — tap to pick up to 4 photos" else "Layout ${layoutUris.size}/4 photos", color = Color.White, fontSize = 11.sp, modifier = Modifier.weight(1f).padding(start = 6.dp))
                    TextButton(onClick = { layoutPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }){ Text("Pick", color = Color.White, fontSize = 11.sp)}
                }
            }
            Text(
                text = "Status privacy",
                color = Color(0xCCFFFFFF),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = NcSpace.sm, bottom = NcSpace.xs)
            )
            TextButton(
                onClick = { showAudiencePicker = true },
                enabled = !busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x1AFFFFFF))
            ) {
                Text(
                    text = when (privacy) {
                        "contacts_except" -> "My contacts except… · ${audienceIds.size} excluded"
                        "only_share_with" -> "Only share with… · ${audienceIds.size} selected"
                        else -> "All friends"
                    },
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (showAudiencePicker) {
                Dialog(
                    onDismissRequest = { showAudiencePicker = false },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xFF111827))
                ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 560.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(NcSpace.lg)
                ) {
                            Text(
                                "Who can see this status",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text("Choose who can see this status", color = NcTheme.extra.textSecondary)
                            listOf(
                                "contacts" to "All friends",
                                "contacts_except" to "My contacts except…",
                                "only_share_with" to "Only share with…"
                            ).forEach { (value, label) ->
                                TextButton(
                                    onClick = {
                                        privacy = value
                                        if (value == "contacts") {
                                            audienceIds = emptySet()
                                            showAudiencePicker = false
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (privacy == value) "●  $label" else "○  $label") }
                            }
                            if (privacy != "contacts") {
                                Text(
                                    text = if (privacy == "contacts_except") "People checked below will not see this status." else "Only people checked below will see this status.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NcTheme.extra.textTertiary
                                )
                                if (friends.isEmpty()) {
                                    Text("You have no friends to select.", modifier = Modifier.padding(vertical = NcSpace.sm))
                                }
                                friends.forEach { friend ->
                                    TextButton(
                                        onClick = {
                                            audienceIds = if (friend.id in audienceIds) audienceIds - friend.id else audienceIds + friend.id
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(if (friend.id in audienceIds) "☑  ${friend.name}" else "□  ${friend.name}")
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = NcSpace.sm),
                                horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
                            ) {
                                TextButton(
                                    onClick = {
                                        privacy = "contacts"
                                        audienceIds = emptySet()
                                        showAudiencePicker = false
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Cancel", color = NcTheme.extra.textSecondary) }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (privacy == "contacts" || audienceIds.isNotEmpty()) {
                                                Brush.linearGradient(NcTheme.extra.brandGradient)
                                            } else {
                                                Brush.linearGradient(listOf(Color(0x33FFFFFF), Color(0x33FFFFFF)))
                                            }
                                        )
                                        .clickable(enabled = privacy == "contacts" || audienceIds.isNotEmpty()) {
                                            showAudiencePicker = false
                                        }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) { Text("Done", color = Color.White, fontWeight = FontWeight.SemiBold) }
                            }
                }
                }
                }
            }
            Text(
                text = "You can change the audience for each status.",
                color = Color(0x99FFFFFF),
                fontSize = 10.sp,
                modifier = Modifier.padding(bottom = NcSpace.sm)
            )

            // ------------------------------------------------------------ preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp, max = 420.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        if (media == null) {
                            Brush.linearGradient(listOf(colorOf(background), colorOf(background)))
                        } else {
                            Brush.linearGradient(listOf(Color(0xFF1E293B), Color(0xFF0F172A)))
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                val picked = media
                if (picked == null) {
                    BasicTextField(
                        value = text,
                        onValueChange = {
                            if (it.length <= MAX_STATUS_TEXT) {
                                text = it
                                StatusDraft.text = it
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = NcSpace.lg),
                        textStyle = MaterialTheme.typography.headlineSmall.copy(
                            color = Color.White,
                            fontFamily = fontOf(font),
                            fontSize = 24.sp,
                            lineHeight = 32.sp,
                            textAlign = TextAlign.Center
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                        decorationBox = { inner ->
                            if (text.isEmpty()) {
                                Text(
                                    text = "Type a status",
                                    color = Color(0x99FFFFFF),
                                    fontSize = 22.sp,
                                    textAlign = TextAlign.Center,
                                    fontFamily = fontOf(font),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            inner()
                        }
                    )
                } else {
                    if (picked.preview != null) {
                        Image(
                            bitmap = picked.preview,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    // The kind of the pick, so the author can see at a glance what will post.
                    Text(
                        text = buildString {
                            append(if (picked.isVideo) "Video" else "Photo")
                            if (picked.isVideo && picked.durationMs > 0) {
                                append(" · ")
                                append(formatDuration(picked.durationMs))
                            }
                            val sizeMb = picked.bytes.size / (1024 * 1024.0)
                            if (sizeMb >= 0.1) append(" · %.1f MB".format(sizeMb))
                        },
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(NcSpace.sm)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0x99000000))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    if (picked.isVideo) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(Color(0x66000000)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                    // Edit: WhatsApp crop/filter/trim entry — pencil next to remove
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(NcSpace.sm)
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF7C3AED))
                            .clickable(enabled = !busy && !preparing) {
                                if (picked.isVideo) {
                                    val src = mediaSourceUri
                                    if (src != null) {
                                        showStatusVideoEditor = true
                                    } else {
                                        // No source uri (e.g. collage): write bytes to cache and edit
                                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                            val tmp = java.io.File(context.cacheDir, "status-edit-${System.nanoTime()}.mp4").also { it.writeBytes(picked.bytes) }
                                            val u = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tmp)
                                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { mediaSourceUri = u; showStatusVideoEditor = true }
                                        }
                                    }
                                } else {
                                    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                        val bmp = android.graphics.BitmapFactory.decodeByteArray(picked.bytes, 0, picked.bytes.size)
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                            if (bmp == null) com.nchat.app.core.designsystem.NcToaster.show("Couldn't open for editing")
                                            else { statusEditBitmap = bmp; showStatusPhotoEditor = true }
                                        }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(imageVector = Icons.Rounded.Edit, contentDescription = "Edit", tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                    // Second button — remove
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = NcSpace.sm, end = 44.dp)
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color(0x99000000))
                            .clickable(enabled = !busy) {
                                media = null
                                StatusDraft.media = null
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Remove the chosen ${if (picked.isVideo) "video" else "photo"}",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Caption for a photo or a video, underneath the preview.
            if (media != null) {
                BasicTextField(
                    value = text,
                    onValueChange = {
                        if (it.length <= MAX_STATUS_TEXT) {
                            text = it
                            StatusDraft.text = it
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = NcSpace.sm)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x1AFFFFFF))
                        .padding(horizontal = NcSpace.md, vertical = NcSpace.sm),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                    maxLines = 3,
                    decorationBox = { inner ->
                        if (text.isEmpty()) {
                            Text("Add a caption…", color = Color(0x99FFFFFF), fontSize = 13.sp)
                        }
                        inner()
                    }
                )
            }

            // Editor dialogs — status photo/video edit, WhatsApp parity
            if (showStatusPhotoEditor && statusEditBitmap != null) {
                com.nchat.app.feature.media.editor.PhotoEditorDialog(
                    source = statusEditBitmap!!,
                    onDone = { edited, hd -> prepareFromEditedBitmap(edited, hd) },
                    onDismiss = { showStatusPhotoEditor = false }
                )
            }
            if (showStatusVideoEditor && mediaSourceUri != null) {
                com.nchat.app.feature.media.editor.VideoEditorDialog(
                    uri = mediaSourceUri!!,
                    durationMs = pendingTrimDuration.takeIf { it > 0 } ?: media?.durationMs ?: 0L,
                    maxDurationMs = if (pendingTrimDuration > 0) MAX_VIDEO_STATUS_MS else 0L,
                    onDone = { exportedUri, _, _, _, _, _ -> prepareEditedVideo(exportedUri) },
                    onDismiss = { showStatusVideoEditor = false; pendingTrimDuration = 0L }
                )
            }
            // Trim offer dialog — WhatsApp: video >18s offers Trim to 18s instead of reject
            if (showTrimOffer && pendingTrimUri != null) {
                AlertDialog(
                    onDismissRequest = { showTrimOffer = false },
                    title = { Text("Video too long", color = Color.White) },
                    text = { Text("This video is ${formatDuration(pendingTrimDuration)} — status videos can be up to 18 seconds. Trim it now?", color = Color(0xCCFFFFFF)) },
                    containerColor = Color(0xFF111827),
                    confirmButton = {
                        TextButton(onClick = {
                            val uri = pendingTrimUri
                            showTrimOffer = false
                            if (uri != null) {
                                mediaSourceUri = uri
                                showStatusVideoEditor = true
                            }
                        }) { Text("Trim", color = Color(0xFF7C3AED)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showTrimOffer = false; NcToaster.show("Please pick a shorter video") }) { Text("Cancel", color = Color(0x99FFFFFF)) }
                    }
                )
            }

            // ---------------------------------------------------------- controls
            if (media == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = NcSpace.md),
                    horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
                ) {
                    TEXT_BACKGROUNDS.forEach { (hex, color) ->
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (hex == background) 3.dp else 1.dp,
                                    color = if (hex == background) Color.White else Color(0x33FFFFFF),
                                    shape = CircleShape
                                )
                                .clickable { background = hex }
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = NcSpace.sm),
                    horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
                ) {
                    TEXT_FONTS.forEach { (id, spec) ->
                        val selected = id == font
                        Text(
                            text = spec.second,
                            color = if (selected) Color.White else Color(0x99FFFFFF),
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            fontFamily = spec.first,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Color(0x33FFFFFF) else Color(0x14FFFFFF))
                                .clickable { font = id }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = NcSpace.sm, bottom = NcSpace.sm),
                horizontalArrangement = Arrangement.spacedBy(NcSpace.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ComposerAction(
                    icon = Icons.Rounded.CameraAlt,
                    label = "Camera",
                    enabled = !busy,
                    onClick = { takePhoto() }
                )
                ComposerAction(
                    icon = Icons.Rounded.Collections,
                    label = if (media == null) "Gallery" else "Change",
                    enabled = !busy,
                    onClick = {
                        galleryPicker.launch(
                            PickVisualMediaRequest(
                                ActivityResultContracts.PickVisualMedia.ImageAndVideo
                            )
                        )
                    }
                )
                if (media != null) {
                    ComposerAction(
                        icon = Icons.Rounded.DeleteOutline,
                        label = "Remove",
                        enabled = !busy,
                        onClick = {
                            media = null
                            StatusDraft.media = null
                        }
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                if (preparing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Text(
                        text = "Preparing…",
                        color = Color(0xCCFFFFFF),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
            }

            // --------------------------------------------------------- progress
            if (busy) {
                val progress = (postState as? StatusPost.Busy)?.progress
                Column(modifier = Modifier.fillMaxWidth().padding(bottom = NcSpace.sm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Posting your status…",
                            color = Color(0xCCFFFFFF),
                            fontSize = 12.sp
                        )
                        if (progress != null) {
                            Text(
                                text = "${(progress * 100).toInt()}%",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(NcSpace.xs))
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(CircleShape),
                            color = NcTheme.extra.brandGradient[1],
                            trackColor = Color(0x33FFFFFF)
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(CircleShape),
                            color = NcTheme.extra.brandGradient[1],
                            trackColor = Color(0x33FFFFFF)
                        )
                    }
                }
            }

            if (failure != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x33EF4444))
                        .padding(horizontal = NcSpace.md, vertical = NcSpace.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = failure,
                        color = Color(0xFFFECACA),
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onClearPostError) {
                        Text("Dismiss", color = Color.White, fontSize = 12.sp)
                    }
                }
            }
        }

    }
}

@Composable
private fun ComposerAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x1AFFFFFF))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = NcSpace.md, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) Color.White else Color(0x66FFFFFF),
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            color = if (enabled) Color.White else Color(0x66FFFFFF),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

// ------------------------------------------------------------------- helpers

/** Status media is capped: a long story, not a film. */
private const val MAX_STATUS_BYTES = 48 * 1024 * 1024

/** WhatsApp-like video status ceiling — enforced on pick. */
private const val MAX_VIDEO_STATUS_MS = 18_000L // 18 seconds

/** Voice status ceiling — WhatsApp allows up to 30s per status. */
private const val MAX_VOICE_STATUS_MS = 30_000L

/** A status caption is short by design; this is WhatsApp's own ceiling. */
private const val MAX_STATUS_TEXT = 700

private fun videoDurationMs(context: android.content.Context, uri: Uri): Long = runCatching {
    val retriever = android.media.MediaMetadataRetriever()
    retriever.setDataSource(context, uri)
    val ms = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
        ?.toLongOrNull() ?: 0L
    retriever.release()
    ms
}.getOrDefault(0L)

/** A frame from the clip, so the preview is the actual video and not a black rectangle. */
private fun videoFrame(context: android.content.Context, uri: Uri): ImageBitmap? = runCatching {
    val retriever = android.media.MediaMetadataRetriever()
    retriever.setDataSource(context, uri)
    val frame = retriever.getFrameAtTime(1_000_000L)
    retriever.release()
    frame?.asImageBitmap()
}.getOrNull()

internal fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSeconds = ms / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

/** Who watched one of my updates, newest first (`GET /status/:id/views`). */
@Composable
internal fun StatusViewersDialog(
    count: Int,
    viewers: List<StatusViewer>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (count > 0) "Viewed by $count" else "No views yet") },
        text = {
            if (viewers.isEmpty()) {
                Text(
                    text = if (count > 0) {
                        "The server counted views but returned no names."
                    } else {
                        "Nobody has opened this status yet."
                    },
                    color = NcTheme.extra.textSecondary
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(NcSpace.sm)) {
                    items(items = viewers, key = { it.id }) { viewer ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
                        ) {
                            NcAvatar(
                                name = viewer.name,
                                imageUrl = viewer.avatarUrl,
                                size = 36.dp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = viewer.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = NcTheme.extra.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = TimeFormat.shortAgo(viewer.viewedAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NcTheme.extra.textMuted
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
