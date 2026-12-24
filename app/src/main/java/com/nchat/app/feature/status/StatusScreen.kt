package com.nchat.app.feature.status

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nchat.app.core.designsystem.NcAvatar
import com.nchat.app.core.designsystem.NcGlassRow
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.designsystem.NcToaster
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Status tab.
 *
 * A status is a person, not a post: WhatsApp draws one ring per contact and steps through that
 * contact's updates in the viewer. The rows are runs — newest first, unseen before seen, each one
 * saying how many updates it holds.
 *
 * Composing is its own set of screens — a text editor, a media editor and a preview, each pushed
 * separately, never one mixed composer — reached from the floating action button: one plus that
 * opens a small speed dial of Text, Camera and Gallery, and closes again on a tap outside.
 *
 * A viewer list belongs to one update — “who saw my text” and “who saw my photo” are different
 * answers — so the eye lives inside the viewer, on each update as it plays
 * (`GET /status/:id/views`), not on the list row.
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
    /** Muted authors' updates — shown only inside the collapsible section below. */
    mutedStatuses: List<StatusUpdate> = emptyList(),
    onMuteAuthor: (String) -> Unit = {},
    onUnmuteAuthor: (String) -> Unit = {},
    loadViewers: suspend (String) -> List<StatusViewer> = { emptyList() },
    /**
     * Delivers what was typed in the viewer to the author as a real direct message quoting
     * this update. The viewer stays open: a reply is not a reason to leave the story.
     */
    onSendStatusReply: (StatusUpdate, String) -> Unit = { _, _ -> },
    /** Delivers an emoji reaction to a status, on the same road as a reply. */
    onReactToStatus: (StatusUpdate, String) -> Unit = { _, _ -> },
    onMarkViewed: (String) -> Unit = {},
    /** Tells home whether a status is being viewed, so the tab bar can get out of the way. */
    onViewingChange: (Boolean) -> Unit = {},
    /** A specific update to open — its quote was tapped in a chat. */
    pendingStatusId: String? = null,
    /** Reports the pending open consumed (opened, or gone from the list). */
    onPendingStatusOpened: () -> Unit = {},
    /** Re-reads mine + the feed when a viewer opens, so a row that arrived before
     *  its key (or before the server answered) fills in live instead of blank. */
    onRefresh: () -> Unit = {},
    friends: List<Friend> = emptyList(),
    modifier: Modifier = Modifier
) {
    val extra = NcTheme.extra
    val mine = remember(statuses) { statuses.filter { it.isMine }.sortedBy { it.timestamp } }
    val runs = remember(statuses) { buildRuns(statuses) }
    // WhatsApp's "Muted updates": a collapsed group at the bottom of the list.
    val mutedRuns = remember(mutedStatuses) { buildRuns(mutedStatuses) }
    var mutedExpanded by remember { mutableStateOf(false) }

    var viewing by remember { mutableStateOf<List<StatusUpdate>?>(null) }
    var startIndex by remember { mutableStateOf(0) }
    val isViewing = viewing != null
    // A viewing status is a full-screen state: the system back closes it (never
    // the app), and home hides the tab bar for as long as it is open.
    BackHandler(enabled = isViewing) { viewing = null }
    LaunchedEffect(isViewing) {
        onViewingChange(isViewing)
        // Fresh rows fold into the open run through the statuses effect below —
        // a status whose key or payload arrived late fills in, and deletions are
        // noticed on tab entry, on viewer close, and every 20s while open.
        onRefresh()
        if (isViewing) {
            while (true) {
                delay(20_000)
                onRefresh()
            }
        }
    }
    DisposableEffect(Unit) { onDispose { onViewingChange(false) } }
    // The compose speed-dial FAB — the one entry point for posting, now that
    // the button row is gone. Its handler composes after the viewer's, so back
    // closes the open dial first and only then the viewer.
    var fabOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = fabOpen) { fabOpen = false }
    var menuFor by remember { mutableStateOf<StatusRun?>(null) }
    /** Delete is confirmed by the owner before anything is removed (WhatsApp's ask). */
    var pendingDelete by remember { mutableStateOf<StatusUpdate?>(null) }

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

    /**
     * Opens a run of updates, optionally at one of them by id.
     *
     * Opening somebody's row starts at the first update this device has not seen, the way
     * WhatsApp does. A quote tapped in a chat is a different promise: it names **one** update,
     * and landing on a newer one of the same author is a different status than the one that was
     * answered. So [startAtId] wins when it is in the run, and when it is not the run is not
     * opened at all — the caller says the update is not available.
     */
    fun openRun(items: List<StatusUpdate>, startAtId: String? = null) {
        val ordered = items.sortedBy { it.timestamp }
        if (ordered.isEmpty()) return
        fabOpen = false
        val exact = startAtId?.let { id -> ordered.indexOfFirst { it.id == id } } ?: -1
        if (startAtId != null && exact < 0) return
        startIndex = if (exact >= 0) exact else ordered.indexOfFirst { !it.viewed }.takeIf { it >= 0 } ?: 0
        viewing = ordered
    }

    // A quote tapped in a chat opens that exact update: find its run and start at it.
    // While the list is still empty (first load) the request waits for the next pass
    // instead of being spent on an empty feed; once the feed is here and the update is not
    // in it, the answer is that it is gone — never somebody else's newer update.
    LaunchedEffect(pendingStatusId, statuses) {
        val target = pendingStatusId ?: return@LaunchedEffect
        val run = runs.firstOrNull { candidate -> candidate.items.any { it.id == target } }
        if (run != null) {
            openRun(run.items, startAtId = target)
            onPendingStatusOpened()
        } else if (statuses.isNotEmpty()) {
            onPendingStatusOpened()
            NcToaster.show("Status not available")
        }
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
                        onAdd = { openTextComposer() }
                    )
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

                // The muted group: collapsed by default, rows inside open the
                // viewer where the author can be unmuted again.
                if (mutedRuns.isNotEmpty()) {
                    item(key = "muted-header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { mutedExpanded = !mutedExpanded }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = extra.textMuted,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = "Muted updates",
                                style = MaterialTheme.typography.titleSmall,
                                color = extra.textMuted
                            )
                        }
                    }
                    if (mutedExpanded) {
                        items(items = mutedRuns, key = { "muted-${it.authorId}" }) { run ->
                            StatusRunRow(
                                run = run,
                                muted = true,
                                onOpen = { openRun(run.items) },
                                onLongPress = { menuFor = run }
                            )
                        }
                    }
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

        // ------------------------------------------------------------ the FAB
        // Tap-away scrim for the speed dial: tapping anywhere outside closes it.
        if (fabOpen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { fabOpen = false }
            )
        }

        // Speed dial: three small, aligned options stacked over the FAB — Text,
        // Camera and Gallery — staggered in and out, each one tapping straight
        // into its editor.
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = NcSpace.md, bottom = NcSpace.md),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val fabOptions = listOf(
                Triple("Text", Icons.Rounded.Edit) { fabOpen = false; openTextComposer() },
                Triple("Camera", Icons.Rounded.CameraAlt) { fabOpen = false; openMediaComposer("camera") },
                Triple("Gallery", Icons.Rounded.Collections) { fabOpen = false; openMediaComposer("gallery") }
            )
            fabOptions.forEachIndexed { index, (label, icon, action) ->
                val stagger = (fabOptions.size - 1 - index) * 40
                AnimatedVisibility(
                    visible = fabOpen,
                    enter = slideInVertically(tween(180, delayMillis = stagger)) { it / 2 } +
                        fadeIn(tween(150, delayMillis = stagger)),
                    exit = slideOutVertically(tween(140, delayMillis = index * 30)) { it / 2 } +
                        fadeOut(tween(120, delayMillis = index * 30))
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = action)
                            .padding(start = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = label,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xE6111827))
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(NcTheme.extra.brandGradient)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = label,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // The FAB itself: a plus that turns into an × while the dial is open.
            val rotation = animateFloatAsState(
                targetValue = if (fabOpen) 45f else 0f,
                animationSpec = tween(200),
                label = "statusFabRotation"
            )
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .shadow(8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(NcTheme.extra.brandGradient))
                    .clickable { fabOpen = !fabOpen }
                    .graphicsLayer { rotationZ = rotation.value },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = if (fabOpen) "Close" else "New status",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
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
                    // WhatsApp's contract: a tap on delete asks first — only a
                    // confirmed delete reaches the repository and everyone else.
                    pendingDelete = status
                },
                onClose = { viewing = null },
                onSendReply = onSendStatusReply,
                onSendReaction = onReactToStatus,
                // The viewer's eye button asks this per update — text, photo and video each
                // get their own list, straight from `GET /status/:id/views`.
                loadViewers = loadViewers,
                onRefresh = onRefresh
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

    // The owner's confirmation before a delete: only "Delete" reaches the
    // repository, which drops the row locally, tells the server, and the server
    // broadcasts the removal to every friend who could see it.
    pendingDelete?.let { status ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete this status?") },
            text = { Text("It will be removed for everyone who can see it. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    onDeleteStatus(status.id)
                    viewing = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
        )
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
    onAdd: () -> Unit
) {
    val extra = NcTheme.extra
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
        // No eye/count chip here: who saw an update is answered per update, from
        // inside the viewer — the same place WhatsApp answers it.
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
    /** True while the names are still being fetched — never the empty-state copy. */
    loading: Boolean = false,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (count > 0) "Viewed by $count" else "No views yet") },
        text = {
            if (loading) {
                // The wait is a spinner, not a scary sentence: names replace it
                // the moment they exist (warm cache answers on the spot).
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = NcSpace.md),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = Color(0xFF7C3AED), strokeWidth = 2.5.dp)
                }
            } else if (viewers.isEmpty()) {
                Text(
                    text = if (count > 0) {
                        "No names to show for these views."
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
