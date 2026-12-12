package com.nchat.app.feature.status

import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
 * Composing is its own set of screens — a text editor, a media editor and a preview, each pushed
 * separately, never one mixed composer.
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
    /** Opens the separate text-editor screen (its draft lives in StatusComposeSession). */
    onComposeText: () -> Unit = {},
    /** Opens the separate media-editor screen for a "camera" or "gallery" entry. */
    onComposeMedia: (String) -> Unit = {},
    onDeleteStatus: (String) -> Unit = {},
    mutedAuthorIds: Set<String> = emptySet(),
    onMuteAuthor: (String) -> Unit = {},
    onUnmuteAuthor: (String) -> Unit = {},
    loadViewers: suspend (String) -> List<StatusViewer> = { emptyList() },
    /** Opens a chat with the author so the reply is a real message. */
    onReplyToAuthor: (StatusUpdate) -> Unit = {},
    onMarkViewed: (String) -> Unit = {},
    /** Tells home whether a status is being viewed, so the tab bar can get out of the way. */
    onViewingChange: (Boolean) -> Unit = {},
    friends: List<Friend> = emptyList(),
    modifier: Modifier = Modifier
) {
    val extra = NcTheme.extra
    val mine = remember(statuses) { statuses.filter { it.isMine }.sortedBy { it.timestamp } }
    val runs = remember(statuses) { buildRuns(statuses) }

    var viewing by remember { mutableStateOf<List<StatusUpdate>?>(null) }
    var startIndex by remember { mutableStateOf(0) }
    val isViewing = viewing != null
    // A viewing status is a full-screen state: the system back closes it (never
    // the app), and home hides the tab bar for as long as it is open.
    BackHandler(enabled = isViewing) { viewing = null }
    LaunchedEffect(isViewing) { onViewingChange(isViewing) }
    DisposableEffect(Unit) { onDispose { onViewingChange(false) } }
    /** The “Status views” sheet: one line per update of mine, each with its own viewers. */
    var showMyViews by remember { mutableStateOf(false) }
    var viewersFor by remember { mutableStateOf<StatusUpdate?>(null) }
    var viewers by remember { mutableStateOf<List<StatusViewer>>(emptyList()) }
    var menuFor by remember { mutableStateOf<StatusRun?>(null) }

    LaunchedEffect(viewersFor) {
        val target = viewersFor ?: return@LaunchedEffect
        viewers = loadViewers(target.id)
    }

    // A key can land while this run is on screen — the author's hand-off
    // finishes just after the row arrives. Fold the freshest decrypted copy of
    // each update into the open run, so a status posted seconds ago fills in
    // live instead of staying blank until it is reopened. If any update of the
    // run is gone from the list (deleted), the run is over.
    LaunchedEffect(statuses) {
        val snapshot = viewing ?: return@LaunchedEffect
        val fresh = snapshot.map { item -> statuses.firstOrNull { it.id == item.id } }
        viewing = if (fresh.any { it == null }) null else fresh.filterNotNull()
    }

    fun openRun(items: List<StatusUpdate>) {
        val ordered = items.sortedBy { it.timestamp }
        if (ordered.isEmpty()) return
        // Always start at the first update this device has not seen, the way WhatsApp does.
        startIndex = ordered.indexOfFirst { !it.viewed }.takeIf { it >= 0 } ?: 0
        viewing = ordered
    }

    /** The separate text editor: its draft lives in the session, not in this screen. */
    fun openTextComposer() {
        StatusComposeSession.startText()
        onComposeText()
    }
    /** The separate media editor: "camera" for photo/video capture, "gallery" for picks. */
    fun openMediaComposer(entry: String) {
        StatusComposeSession.startMedia(entry)
        onComposeMedia(entry)
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            NcTabHeader(
                title = "Status",
                actions = {
                    NcHeaderAction(Icons.Rounded.CameraAlt, "New status", onClick = { openTextComposer() })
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
                        onOpen = { if (mine.isEmpty()) openTextComposer() else openRun(mine) },
                        onAdd = { openTextComposer() },
                        // The eye opens “Status views”: one line per update, because a viewer
                        // list belongs to one update — text, photo and video are separate.
                        onViewers = { if (mine.isNotEmpty()) showMyViews = true }
                    )
                }

                // Reference nchat-friends: 3 quick create buttons below My Status (Text/Photo/Video)
                item(key = "create-actions") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = NcSpace.xs),
                        horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
                    ) {
                        StatusQuickAction(icon = Icons.Rounded.Edit, label = "Text", onClick = { openTextComposer() }, modifier = Modifier.weight(1f))
                        StatusQuickAction(icon = Icons.Rounded.Image, label = "Photo", onClick = { openMediaComposer("camera") }, modifier = Modifier.weight(1f))
                        StatusQuickAction(icon = Icons.Rounded.Videocam, label = "Video", onClick = { openMediaComposer("gallery") }, modifier = Modifier.weight(1f))
                    }
                }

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
                // The viewer's eye button asks this per update — text, photo and video each
                // get their own list, straight from `GET /status/:id/views`.
                loadViewers = loadViewers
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
                                // When it was posted, WhatsApp-style — never a
                                // countdown of the hours it has left.
                                text = TimeFormat.shortAgo(update.timestamp),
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

/** Reference nchat-friends quick action: Text/Photo/Video - violet-100 style */
@Composable
private fun StatusQuickAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier = modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
        Text(text = label, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
                    "${items.size} update${if (items.size == 1) "" else "s"}"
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
