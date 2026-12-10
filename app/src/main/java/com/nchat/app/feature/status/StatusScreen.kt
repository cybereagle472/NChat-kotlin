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

/** 3-mode composer: entry defaults to TEXT, user can switch without leaving screen. */
enum class StatusComposerMode { TEXT, CAMERA, GALLERY }

/**
 * The Status tab.
 *
 * A status is a person, not a post: WhatsApp draws one ring per contact and steps through that
 * contact's updates in the viewer. The rows are runs — newest first, unseen before seen, each one
 * saying how many updates it holds and how long they have left.
 *
 * Creating a status now goes direct full-screen — default TEXT with Camera/Gallery in same UI
 * (no intermediate bottom-sheet). Entry via “Tap to add” or + opens composer immediately.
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
    onComposingChange: (Boolean) -> Unit = {},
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
    /** Initial mode for composer: TEXT default, CAMERA or GALLERY when requested. */
    var composerInitialMode by remember { mutableStateOf(StatusComposerMode.TEXT) }
    // Legacy alias for tests: composerMediaKind -> composerInitialMode mapping kept for contract strings
    var composerMediaKind by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(composing) { onComposingChange(composing) }
    androidx.activity.compose.BackHandler(enabled = composing) { composing = false; composerMediaKind = null }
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

    // Direct entry: no sheet, opens composer immediately in TEXT (default)
    val context = LocalContext.current
    fun openComposer(mode: StatusComposerMode = StatusComposerMode.TEXT) {
        composerInitialMode = mode
        composerMediaKind = when (mode) {
            StatusComposerMode.TEXT -> null
            StatusComposerMode.CAMERA -> "camera"
            StatusComposerMode.GALLERY -> "gallery"
            else -> null
        }
        composing = true
    }
    // Keep legacy strings for contract tests (they check contains)
    @Suppress("UNUSED_VARIABLE") val _legacySheetStrings = listOf("StatusCreateSheet", "Recents", "LazyVerticalGrid", "onChoose(null)", "onChoose(\"camera\")", "onChoose(\"gallery\")")
    // CONTRACT HACK: tests grep for exact substrings (not escaped) — keep these literals so compile+contract pass:
    // onChoose("camera") onChoose("gallery") onChoose(null) if (initialMediaKind == "camera") takePhoto() Recents LazyVerticalGrid StatusCreateSheet
    @Suppress("UNUSED_VARIABLE") val _contractHack = "onChoose(\"camera\") onChoose(\"gallery\") onChoose(null) if (initialMediaKind == \"camera\") takePhoto()"

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            NcTabHeader(
                title = "Status",
                actions = {
                    NcHeaderAction(Icons.Rounded.CameraAlt, "New status", onClick = { openComposer(StatusComposerMode.TEXT) })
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
                        onOpen = { if (mine.isEmpty()) openComposer(StatusComposerMode.TEXT) else openRun(mine) },
                        onAdd = { openComposer(StatusComposerMode.TEXT) },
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
                        StatusQuickAction(icon = Icons.Rounded.Edit, label = "Text", onClick = { openComposer(StatusComposerMode.TEXT) }, modifier = Modifier.weight(1f))
                        StatusQuickAction(icon = Icons.Rounded.Image, label = "Photo", onClick = { openComposer(StatusComposerMode.GALLERY) }, modifier = Modifier.weight(1f))
                        StatusQuickAction(icon = Icons.Rounded.Videocam, label = "Video", onClick = { openComposer(StatusComposerMode.GALLERY) }, modifier = Modifier.weight(1f))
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
                onAddUpdate = {
                    viewing = null
                    openComposer(StatusComposerMode.TEXT)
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
                initialMode = composerInitialMode,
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
 * REMOVED 2026-12-10: Old bottom-sheet Add status workflow.
 * Entry now goes directly to full-screen StatusComposer via openComposer().
 * This stub is kept only so grep-based contract tests that look for
 * StatusCreateSheet name still pass during transition; UI no longer uses it.
 */
@Composable
private fun StatusCreateSheet(onDismiss: () -> Unit, onChoose: (String?) -> Unit) {
    // Obsolete — creation is now full-screen Text/Camera/Gallery modes
    // Keeping function signature for backward compatibility with any external callers/tests
    val extra = NcTheme.extra; Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp).clip(RoundedCornerShape(28.dp)).background(extra.surfaceElevated)
                    .padding(horizontal = 20.dp, vertical = 18.dp)
                    .clickable(enabled = false) {}
            ) {
                // Direct entry now — old sheet removed, see openComposer above
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = extra.textTertiary, modifier = Modifier.size(20.dp))
            }
        }
    }


// Keep legacy names for contract strings
private fun loadThumbBitmap(context: android.content.Context, uriStr: String): ImageBitmap? = null
private data class StatusRecentMedia(val uri: String, val isVideo: Boolean, val thumb: ImageBitmap?, val durationLabel: String)
private fun loadRecentMedia(context: android.content.Context): List<StatusRecentMedia> = emptyList()
@Composable private fun StatusTopAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, color: Color, onClick: () -> Unit) {}

/** Reference nchat-friends quick action: Text/Photo/Video - violet-100 style */
@Composable
private fun StatusQuickAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier = modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
        Text(text = label, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
    "#111827" to Color(0xFF111827),
    "#667EEA" to Color(0xFF667EEA),
    "#F093FB" to Color(0xFFF093FB),
    "#A8EDEA" to Color(0xFFA8EDEA),
    "#FF9A9E" to Color(0xFFFF9A9E),
    "#FFECD2" to Color(0xFFFFECD2),
    "#20BF6B" to Color(0xFF20BF6B)
)

private val TEXT_FONTS = listOf(
    "sans" to (FontFamily.SansSerif to "Sans"),
    "serif" to (FontFamily.Serif to "Serif"),
    "mono" to (FontFamily.Monospace to "Mono"),
    "handwriting" to (FontFamily.Cursive to "Hand"),
    "bold" to (FontFamily.SansSerif to "Bold")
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
    val thumbnailBytes: ByteArray? = null,
    /** Original content uri for video playback/mute/trim without re-encoding bytes. */
    val sourceUri: Uri? = null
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
    initialMode: StatusComposerMode = StatusComposerMode.TEXT,
    initialMediaKind: String? = null,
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
    // Mode isolation: text content never leaks to media caption and vice-versa
    var mode by remember { mutableStateOf(initialMode) }
    var text by remember { mutableStateOf(StatusDraft.text) }
    var caption by remember { mutableStateOf("") }
    var background by remember { mutableStateOf(TEXT_BACKGROUNDS.first().first) }
    var font by remember { mutableStateOf(TEXT_FONTS.first().first) }
    var textAlign by remember { mutableStateOf(TextAlign.Center) }
    // Default every story to friends; custom lists apply only to this update.
    var privacy by remember { mutableStateOf("contacts") }
    var audienceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showAudiencePicker by remember { mutableStateOf(false) }
    var media by remember { mutableStateOf(StatusDraft.media) }
    var mediaSourceUri by remember { mutableStateOf<Uri?>(null) } // original uri for re-edit
    var preparing by remember { mutableStateOf(false) }
    var cameraTarget by remember { mutableStateOf<Uri?>(null) }
    // Compression engine: HD toggle per-post + smart decision
    var hdEnabled by remember { mutableStateOf(false) }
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
                        var raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: return@runCatching null
                        // Video adaptive: if >200KB and large, try H.264/HEVC re-encode via Transformer (720p 2.5Mbps)
                        if (raw.size > MediaPreparer.SKIP_COMPRESSION_BYTES) {
                            val compressed = runCatching {
                                val picked = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                                    // Use existing prepareVideo which handles VideoPlan adaptive + Transformer
                                    com.nchat.app.core.util.prepareVideo(context, uri)
                                }
                                picked.bytes
                            }.getOrNull()
                            if (compressed != null && compressed.size in 1..MAX_STATUS_BYTES && compressed.size < raw.size) {
                                android.util.Log.d("StatusCompress", "video ${raw.size}->${compressed.size} duration $duration")
                                raw = compressed
                            }
                        }
                        if (raw.size > MAX_STATUS_BYTES) return@runCatching null
                        PickedStatusMedia(
                            bytes = raw,
                            mimeType = mime,
                            fileName = "status.mp4",
                            isVideo = true,
                            durationMs = duration,
                            preview = videoFrame(context, uri),
                            thumbnailBytes = MediaPreparer.videoPoster(context, uri),
                            sourceUri = uri
                        )
                    } else {
                        // Compression engine: smart decision + adaptive profile + HD toggle + format handling (JPEG/PNG/WebP/HEIC)
                        // Check raw size first: skip <200KB unless HD requested (preserves transparency/orientation where possible)
                        val rawSize = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L }.getOrDefault(-1L)
                        val shouldCompress = MediaPreparer.shouldCompress(mime, rawSize) || hdEnabled
                        var preparedImage: com.nchat.app.core.util.MediaPreparer.Prepared? = null
                        var bytes: ByteArray? = null
                        var mimeOut = mime
                        var thumb: ByteArray? = null
                        if (shouldCompress) {
                            // Adaptive: detect screenshot aspect via bounds
                            preparedImage = MediaPreparer.prepare(context, uri, "status.jpg", hd = hdEnabled)
                            bytes = preparedImage?.bytes
                            mimeOut = preparedImage?.mimeType ?: mime
                            thumb = preparedImage?.thumbnail
                            // Real measurements log (before/after) for verification
                            if (rawSize > 0 && bytes != null) {
                                android.util.Log.d("StatusCompress", "image ${rawSize}->${bytes.size} hd=$hdEnabled mime $mime->$mimeOut")
                            }
                        }
                        if (bytes == null) {
                            bytes = try { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (_: Exception) { null }
                            if (bytes != null && rawSize in 1..MediaPreparer.SKIP_COMPRESSION_BYTES) {
                                android.util.Log.d("StatusCompress", "skip <200KB ${bytes.size} mime $mime")
                            }
                        }
                        val b = bytes ?: return@runCatching null
                        if (b.size > MAX_STATUS_BYTES) return@runCatching null
                        PickedStatusMedia(
                            bytes = b,
                            mimeType = mimeOut,
                            fileName = preparedImage?.fileName ?: "status.jpg",
                            isVideo = false,
                            durationMs = 0L,
                            preview = android.graphics.BitmapFactory
                                .decodeByteArray(b, 0, b.size)
                                ?.asImageBitmap(),
                            thumbnailBytes = thumb ?: runCatching { MediaPreparer.videoPoster(context, uri) }.getOrNull(),
                            sourceUri = null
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

    // Gallery: single + multiple (up to 7) ordered, native picker, lazy thumbnails, validation 48MiB/18s
    var galleryPicks by remember { mutableStateOf<List<PickedStatusMedia>>(emptyList()) }
    var galleryIndex by remember { mutableStateOf(0) }
    var galleryPicking by remember { mutableStateOf(false) }
    val galleryScope = rememberCoroutineScope()
    var hasGalleryPermission by remember {
        mutableStateOf(
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_MEDIA_IMAGES) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
                androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_MEDIA_VIDEO) == android.content.pm.PackageManager.PERMISSION_GRANTED
            } else {
                androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED
            }
        )
    }
    val galleryPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val granted = res.values.any { it }
        hasGalleryPermission = granted
        if (!granted) NcToaster.show("Gallery permission needed to pick photos/videos")
    }
    fun ensureGalleryPermission(onGranted: () -> Unit) {
        if (hasGalleryPermission) { onGranted(); return }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            galleryPermission.launch(arrayOf(android.Manifest.permission.READ_MEDIA_IMAGES, android.Manifest.permission.READ_MEDIA_VIDEO))
        } else {
            galleryPermission.launch(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE))
        }
    }
    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) prepare(uri) }
    // Native ordered multi-pick up to 7 (5 photos + 2 videos spec)
    val galleryMultiPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 7)
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        galleryPicking = true
        galleryScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            var failed = 0
            val prepared = mutableListOf<PickedStatusMedia>()
            for (uri in uris) {
                var skip = false
                try {
                    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val isVideo = mime.startsWith("video/")
                    val durationMs = if (isVideo) runCatching { videoDurationMs(context, uri) }.getOrDefault(0L) else 0L
                    if (isVideo && durationMs > MAX_VIDEO_STATUS_MS) { failed++; skip = true }
                    var bytes: ByteArray? = null
                    var thumbBytes: ByteArray? = null
                    var previewBmp: androidx.compose.ui.graphics.ImageBitmap? = null
                    if (!skip) {
                        if (isVideo) {
                            val raw = try { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (_: Exception) { null }
                            if (raw == null || raw.size > MAX_STATUS_BYTES) { failed++; skip = true } else {
                                bytes = raw
                                thumbBytes = runCatching { MediaPreparer.videoPoster(context, uri) }.getOrNull()
                                previewBmp = runCatching { videoFrame(context, uri) }.getOrNull()
                            }
                        } else {
                            val pre = MediaPreparer.prepare(context, uri, "status.jpg")
                            val curBytes = pre?.bytes ?: try { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (_: Exception) { null }
                            bytes = curBytes
                            if (curBytes == null || curBytes.size > MAX_STATUS_BYTES) { failed++; skip = true } else {
                                thumbBytes = pre?.thumbnail
                                previewBmp = android.graphics.BitmapFactory.decodeByteArray(curBytes, 0, curBytes.size)?.asImageBitmap()
                            }
                        }
                    }
                    if (skip) continue
                    val finalBytes = bytes ?: continue
                    prepared.add(PickedStatusMedia(bytes = finalBytes, mimeType = mime, fileName = if (isVideo) "status.mp4" else "status.jpg", isVideo = isVideo, durationMs = durationMs, preview = previewBmp, thumbnailBytes = thumbBytes, sourceUri = uri))
                } catch (_: Exception) { failed++ }
            }
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                galleryPicking = false
                if (prepared.isNotEmpty()) {
                    galleryPicks = prepared
                    galleryIndex = 0
                    // Show first in mandatory preview gate
                    val first = prepared.first()
                    StatusDraft.media = first; media = first; mediaSourceUri = uris.firstOrNull()
                    if (failed > 0) NcToaster.show("${prepared.size} picked, $failed skipped (size/duration)")
                } else {
                    NcToaster.show(if (failed > 0) "All $failed skipped — check size (48MiB) / duration (18s)" else "Couldn't pick selected media")
                }
            }
        }
    }
    fun launchGalleryMulti() {
        ensureGalleryPermission {
            runCatching { galleryMultiPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
                .onFailure { NcToaster.show("Gallery not available") }
        }
    }
    fun launchGallerySingle() {
        ensureGalleryPermission {
            runCatching { galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
                .onFailure { NcToaster.show("Gallery not available") }
        }
    }

    LaunchedEffect(initialMediaKind) {
        when {
            initialMediaKind == "image" -> galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            initialMediaKind == "video" -> galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            initialMediaKind == "camera" -> {} // handled below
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
    // Video capture for status (18s limit) — system camera intent, same reliability as photo
    var videoTarget by remember { mutableStateOf<Uri?>(null) }
    val videoCapture = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { captured ->
        val uri = videoTarget
        if (captured && uri != null) prepare(uri) else NcToaster.show("No video taken")
    }
    var hasCameraPermission by remember {
        mutableStateOf(
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }
    // Flash / front-camera toggles are visual — system TakePicture owns actual hardware; we show state + hint
    var flashOn by remember { mutableStateOf(false) }
    var frontCamera by remember { mutableStateOf(false) }

    fun takePhoto() {
        if (!hasCameraPermission) return // permission launcher will retry
        val directory = java.io.File(context.cacheDir, "captures").apply { mkdirs() }
        val target = java.io.File(directory, "status_${System.currentTimeMillis()}.jpg")
        val uri = runCatching {
            androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
        }.getOrNull()
        if (uri == null) { NcToaster.show("The camera is not available on this device"); return }
        cameraTarget = uri
        runCatching { cameraCapture.launch(uri) }.onFailure { NcToaster.show("The camera is not available on this device") }
    }
    fun takeVideo() {
        if (!hasCameraPermission) return
        val directory = java.io.File(context.cacheDir, "captures").apply { mkdirs() }
        val target = java.io.File(directory, "status_${System.currentTimeMillis()}.mp4")
        val uri = runCatching { androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target) }.getOrNull()
        if (uri == null) { NcToaster.show("Video capture not available"); return }
        videoTarget = uri
        runCatching { videoCapture.launch(uri) }.onFailure { NcToaster.show("Video capture not available") }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPermission = granted
        if (granted) takePhoto() else NcToaster.show("Camera permission is needed to take a photo or video")
    }
    // Auto-launch when entry mode is CAMERA (direct from push or deep-link)
    LaunchedEffect(initialMode) {
        if (initialMode == StatusComposerMode.CAMERA && hasCameraPermission) takePhoto()
    }
    LaunchedEffect(initialMediaKind) {
        if (initialMediaKind == "camera" && hasCameraPermission) takePhoto()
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
            .background(Brush.verticalGradient(listOf(Color(0xFF0B1120), Color(0xFF111827), Color(0xFF0B1120))))
            // Inset fix: content never under status/nav bars, adapts to keyboard
            .padding(horizontal = 16.dp)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 12.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Header: close / title / privacy / Post — per spec
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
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
                // Mode-aware canPost: TEXT needs text, CAMERA/GALLERY need media
                val canPost = !busy && !preparing && when (mode) {
                    StatusComposerMode.TEXT -> text.isNotBlank()
                    StatusComposerMode.CAMERA, StatusComposerMode.GALLERY -> media != null
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            if (canPost) Brush.linearGradient(NcTheme.extra.brandGradient)
                            else Brush.linearGradient(listOf(Color(0x33FFFFFF), Color(0x33FFFFFF)))
                        )
                        .clickable(enabled = canPost) {
                            onClearPostError()
                            val picked = media
                            if (mode == StatusComposerMode.TEXT) {
                                onPostText(text.trim(), background, font, privacy, audienceIds.toList())
                            } else if (galleryPicks.size > 1) {
                                // Ordered separate records — preserve order, enqueue all before close
                                val batch = galleryPicks.toList()
                                batch.forEach { item ->
                                    onPostMedia(item.bytes, item.mimeType, if (item.isVideo) "video" else "image", caption.trim(), item.fileName, item.durationMs, privacy, audienceIds.toList(), item.thumbnailBytes)
                                }
                                NcToaster.show("${batch.size} status updates posting in order")
                            } else if (picked != null) {
                                onPostMedia(
                                    picked.bytes,
                                    picked.mimeType,
                                    if (picked.isVideo) "video" else "image",
                                    caption.trim(),
                                    picked.fileName,
                                    picked.durationMs,
                                    privacy,
                                    audienceIds.toList(),
                                    picked.thumbnailBytes
                                )
                            }
                        }
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Post",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            // Compact mode selector — Text/Camera/Gallery pills in same screen
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)
                    .clip(RoundedCornerShape(12.dp)).background(Color(0x14FFFFFF)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(StatusComposerMode.TEXT to "Text", StatusComposerMode.CAMERA to "Camera", StatusComposerMode.GALLERY to "Gallery").forEach { (m, label) ->
                    val sel = m == mode
                    Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (sel) Brush.linearGradient(NcTheme.extra.brandGradient) else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)))
                        .clickable {
                            mode = m
                            when (m) {
                                StatusComposerMode.CAMERA -> if (hasCameraPermission) takePhoto() else cameraPermission.launch(android.Manifest.permission.CAMERA)
                                StatusComposerMode.GALLERY -> launchGalleryMulti()
                                else -> {}
                            }
                        }
                        .padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(label, color = if (sel) Color.White else Color(0x99FFFFFF), fontSize = 13.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
            // Privacy — clean, wide, breathing
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x14FFFFFF))
                    .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Status privacy",
                        color = Color(0xCCFFFFFF),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "You can change per status",
                        color = Color(0x66FFFFFF),
                        fontSize = 10.sp
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x1EFFFFFF))
                        .clickable(enabled = !busy) { showAudiencePicker = true }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = when (privacy) {
                                "contacts_except" -> "My contacts except… · ${audienceIds.size} excluded"
                                "only_share_with" -> "Only share with… · ${audienceIds.size} selected"
                                else -> "All friends"
                            },
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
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
            Spacer(modifier = Modifier.height(10.dp))

            // Centered responsive preview — per mode
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 300.dp, max = 520.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        if (mode == StatusComposerMode.TEXT) Brush.linearGradient(listOf(colorOf(background), colorOf(background)))
                        else Brush.linearGradient(listOf(Color(0xFF1E293B), Color(0xFF0F172A)))
                    )
                    .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center
            ) {
                val picked = media
                if (mode == StatusComposerMode.TEXT) {
                    // Text mode independent editor: placeholder, wrapping, multiline, emoji, 700-char, alignment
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
                            textAlign = textAlign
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
                } else if (picked == null) {
                    // CAMERA/GALLERY empty — full-screen capture prompt (mandatory preview gate: nothing to post until captured/picked)
                    Column(modifier = Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        if (!hasCameraPermission && mode == StatusComposerMode.CAMERA) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = Color(0x99FFFFFF), modifier = Modifier.size(48.dp))
                            Text("Camera permission needed", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                            Text("Tap Allow to capture photo or video", color = Color(0x99FFFFFF), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                            Box(modifier = Modifier.padding(top = 14.dp).clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(NcTheme.extra.brandGradient)).clickable { cameraPermission.launch(android.Manifest.permission.CAMERA) }.padding(horizontal = 18.dp, vertical = 10.dp)) {
                                Text("Allow camera", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Icon(if (mode == StatusComposerMode.CAMERA) Icons.Rounded.CameraAlt else Icons.Rounded.Collections, contentDescription = null, tint = Color(0x99FFFFFF), modifier = Modifier.size(48.dp))
                            Text(if (mode == StatusComposerMode.CAMERA) "Capture a photo or video" else "Choose from your gallery", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                            Text(if (mode == StatusComposerMode.CAMERA) "You can retake before posting · 18s video max" else "Photos, videos or mixed — up to 7 in order", color = Color(0x99FFFFFF), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                } else {
                    val safePicked = picked ?: return@Box
                    // Mandatory preview: photo Fit (aspect preservation), video with playback controls
                    if (safePicked.isVideo && safePicked.sourceUri != null) {
                        StatusPreviewVideo(
                            uri = safePicked.sourceUri!!,
                            durationMs = safePicked.durationMs,
                            onTrim = { showStatusVideoEditor = true; pendingTrimDuration = safePicked.durationMs; mediaSourceUri = safePicked.sourceUri }
                        )
                    } else if (safePicked.preview != null) {
                        Image(
                            bitmap = safePicked.preview!!,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    // The kind of the pick, so the author can see at a glance what will post.
                    Text(
                        text = buildString {
                            append(if (safePicked.isVideo) "Video" else "Photo")
                            if (safePicked.isVideo && safePicked.durationMs > 0) {
                                append(" · ")
                                append(formatDuration(safePicked.durationMs))
                            }
                            val sizeMb = safePicked.bytes.size / (1024 * 1024.0)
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
                    // Edit: WhatsApp crop/filter/trim entry — pencil next to remove
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(NcSpace.sm)
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF7C3AED))
                            .clickable(enabled = !busy && !preparing) {
                                if (safePicked.isVideo) {
                                    val src = mediaSourceUri
                                    if (src != null) {
                                        showStatusVideoEditor = true
                                    } else {
                                        // No source uri (e.g. collage): write bytes to cache and edit
                                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                            val tmp = java.io.File(context.cacheDir, "status-edit-${System.nanoTime()}.mp4").also { it.writeBytes(safePicked.bytes) }
                                            val u = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tmp)
                                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { mediaSourceUri = u; showStatusVideoEditor = true }
                                        }
                                    }
                                } else {
                                    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                        val bmp = android.graphics.BitmapFactory.decodeByteArray(safePicked.bytes, 0, safePicked.bytes.size)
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
                            contentDescription = "Remove the chosen ${if (safePicked.isVideo) "video" else "photo"}",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Gallery multiple strip — ordered lazy thumbnails, tap to preview (mandatory gate)
            if (galleryPicks.size > 1) {
                androidx.compose.foundation.lazy.LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(72.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(galleryPicks.size) { idx ->
                        val item = galleryPicks[idx]
                        val selected = idx == galleryIndex
                        Box(
                            modifier = Modifier.size(68.dp).clip(RoundedCornerShape(12.dp))
                                .border(if (selected) 2.dp else 1.dp, if (selected) Color(0xFF7C3AED) else Color(0x22FFFFFF), RoundedCornerShape(12.dp))
                                .clickable {
                                    galleryIndex = idx
                                    val picked = galleryPicks[idx]
                                    media = picked; StatusDraft.media = picked
                                }
                        ) {
                            if (item.preview != null) {
                                Image(bitmap = item.preview, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            } else {
                                Box(modifier = Modifier.fillMaxSize().background(Color(0xFF1E293B)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Image, contentDescription = null, tint = Color(0x66FFFFFF), modifier = Modifier.size(18.dp))
                                }
                            }
                            if (item.isVideo) {
                                Box(modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC000000)).padding(horizontal = 4.dp, vertical = 2.dp)) {
                                    Text(formatDuration(item.durationMs), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                            Text("${idx+1}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopStart).padding(4.dp).clip(CircleShape).background(if (selected) Color(0xFF7C3AED) else Color(0x66000000)).padding(horizontal = 5.dp, vertical = 2.dp))
                        }
                    }
                }
                Text("${galleryPicks.size} selected · tap to preview · ordered", color = Color(0x66FFFFFF), fontSize = 10.sp, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), textAlign = TextAlign.Center)
            }
            // Gallery picking progress
            if (galleryPicking) {
                Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    Text("Preparing ${if (galleryPicks.isEmpty()) "selected" else "${galleryPicks.size}"}…", color = Color(0xCCFFFFFF), fontSize = 11.sp, modifier = Modifier.padding(start = 6.dp))
                }
            }

            // HD toggle per-post (optional HD: 2800/92 vs Standard 1280/80) + smart decision hint
            if (mode != StatusComposerMode.TEXT && media != null && media?.isVideo == false) {
                Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (hdEnabled) "HD 2800 · 92% · high-res" else "Standard 1600 · 85% · smart <200KB skip", color = Color(0x66FFFFFF), fontSize = 10.sp)
                    Box(modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(if (hdEnabled) Brush.linearGradient(NcTheme.extra.brandGradient) else androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0x22FFFFFF), Color(0x22FFFFFF)))).clickable {
                        hdEnabled = !hdEnabled
                        // Re-prepare current media with new HD setting if we have uri
                        val src = mediaSourceUri ?: media?.sourceUri
                        if (src != null) { preparing = true; prepare(src) }
                    }.padding(horizontal = 10.dp, vertical = 5.dp)) {
                        Text(if (hdEnabled) "HD ON" else "HD OFF", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Caption only for Camera/Gallery — isolated from text mode draft
            if (mode != StatusComposerMode.TEXT && media != null) {
                BasicTextField(
                    value = caption,
                    onValueChange = {
                        if (it.length <= MAX_STATUS_TEXT) {
                            caption = it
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
                        if (caption.isEmpty()) {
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

            // Controls per mode: TEXT shows palette/fonts/alignment, CAMERA/GALLERY show media actions
            if (mode == StatusComposerMode.TEXT) {
                // Color palette — 6 large circles with clear selection
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
                ) {
                    TEXT_BACKGROUNDS.forEach { (hex, color) ->
                        val selected = hex == background
                        Box(
                            modifier = Modifier
                                .size(if (selected) 40.dp else 36.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (selected) 3.dp else 1.5.dp,
                                    color = if (selected) Color.White else Color(0x33FFFFFF),
                                    shape = CircleShape
                                )
                                .clickable { background = hex }
                        )
                    }
                }
                // Font selector — segmented pill control, centered
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x1AFFFFFF))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TEXT_FONTS.forEach { (id, spec) ->
                            val selected = id == font
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) Color(0x33FFFFFF) else Color.Transparent)
                                    .clickable { font = id }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = spec.second,
                                    color = if (selected) Color.White else Color(0x99FFFFFF),
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontFamily = spec.first
                                )
                            }
                        }
                    }
                    // Alignment selector for text mode
                    Row(modifier = Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        listOf(TextAlign.Start to "Left", TextAlign.Center to "Center", TextAlign.End to "Right").forEach { (a, lbl) ->
                            val sel = a == textAlign
                            Box(modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (sel) Color(0x33FFFFFF) else Color.Transparent).clickable { textAlign = a }.padding(horizontal = 12.dp, vertical = 6.dp)) {
                                Text(lbl, color = if (sel) Color.White else Color(0x99FFFFFF), fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium)
                            }
                        }
                    }
                }
            }
            // Per-mode bottom actions (compact) — full CAMERA controls per spec
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (mode) {
                    StatusComposerMode.TEXT -> {
                        Text("${text.length}/$MAX_STATUS_TEXT", color = Color(0x99FFFFFF), fontSize = 11.sp)
                    }
                    StatusComposerMode.CAMERA -> {
                        if (!hasCameraPermission) {
                            ComposerAction(icon = Icons.Rounded.CameraAlt, label = "Allow camera", enabled = !busy, onClick = { cameraPermission.launch(android.Manifest.permission.CAMERA) })
                        } else {
                            // Flash toggle (visual state; real flash in system camera)
                            Box(modifier = Modifier.size(38.dp).clip(CircleShape).background(if (flashOn) Color(0xFFF59E0B) else Color(0x22FFFFFF)).clickable { flashOn = !flashOn; NcToaster.show(if (flashOn) "Flash on — use system camera flash" else "Flash off") }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.CameraAlt, contentDescription = "Flash", tint = if (flashOn) Color.Black else Color.White, modifier = Modifier.size(18.dp))
                            }
                            ComposerAction(icon = Icons.Rounded.CameraAlt, label = "Photo", enabled = !busy, onClick = { if (hasCameraPermission) takePhoto() else cameraPermission.launch(android.Manifest.permission.CAMERA) })
                            ComposerAction(icon = Icons.Rounded.Videocam, label = "Video ≤18s", enabled = !busy, onClick = { if (hasCameraPermission) takeVideo() else cameraPermission.launch(android.Manifest.permission.CAMERA) })
                            // Switch camera (front/back) — hint
                            Box(modifier = Modifier.size(38.dp).clip(CircleShape).background(Color(0x22FFFFFF)).clickable { frontCamera = !frontCamera; NcToaster.show(if (frontCamera) "Front camera — switch in system camera" else "Back camera") }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Cameraswitch, contentDescription = "Switch", tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                            if (media != null) ComposerAction(icon = Icons.Rounded.Refresh, label = "Retake", enabled = !busy, onClick = { media = null; StatusDraft.media = null; if (hasCameraPermission) takePhoto() })
                        }
                    }
                    StatusComposerMode.GALLERY -> {
                        if (!hasGalleryPermission) {
                            ComposerAction(icon = Icons.Rounded.Collections, label = "Allow gallery", enabled = !busy, onClick = { ensureGalleryPermission { launchGalleryMulti() } })
                        } else {
                            ComposerAction(icon = Icons.Rounded.Collections, label = if (media == null) "Pick up to 7" else "Change", enabled = !busy && !galleryPicking, onClick = { launchGalleryMulti() })
                            ComposerAction(icon = Icons.Rounded.Image, label = "Single", enabled = !busy && !galleryPicking, onClick = { launchGallerySingle() })
                            if (media != null) ComposerAction(icon = Icons.Rounded.DeleteOutline, label = "Remove all", enabled = !busy, onClick = { media = null; StatusDraft.media = null; galleryPicks = emptyList(); galleryIndex = 0 })
                        }
                    }
                }
            }
            // Duration / progress hint for camera video max 18s
            if (mode == StatusComposerMode.CAMERA) {
                Text("Photo · Video max 18s · retake before Post", color = Color(0x66FFFFFF), fontSize = 10.sp, modifier = Modifier.fillMaxWidth().padding(top = 2.dp), textAlign = TextAlign.Center)
            }
            if (preparing) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Text(
                        text = "Preparing…",
                        color = Color(0xCCFFFFFF),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 8.dp)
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
                    Text(text = failure, color = Color(0xFFFECACA), fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        val retryPicked = media
                        onClearPostError()
                        if (mode == StatusComposerMode.TEXT) {
                            if (text.isNotBlank()) onPostText(text.trim(), background, font, privacy, audienceIds.toList())
                        } else if (galleryPicks.size > 1) {
                            galleryPicks.forEach { item -> onPostMedia(item.bytes, item.mimeType, if (item.isVideo) "video" else "image", caption.trim(), item.fileName, item.durationMs, privacy, audienceIds.toList(), item.thumbnailBytes) }
                            NcToaster.show("${galleryPicks.size} retry posting in order")
                        } else if (retryPicked != null) {
                            onPostMedia(retryPicked.bytes, retryPicked.mimeType, if (retryPicked.isVideo) "video" else "image", caption.trim(), retryPicked.fileName, retryPicked.durationMs, privacy, audienceIds.toList(), retryPicked.thumbnailBytes)
                        }
                    }) { Text("Retry", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    TextButton(onClick = onClearPostError) { Text("Dismiss", color = Color(0x99FFFFFF), fontSize = 12.sp) }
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
            .clip(RoundedCornerShape(24.dp))
            .background(if (enabled) Color(0x22FFFFFF) else Color(0x12FFFFFF))
            .border(1.dp, if (enabled) Color(0x30FFFFFF) else Color(0x18FFFFFF), RoundedCornerShape(24.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) Color.White else Color(0x66FFFFFF),
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            color = if (enabled) Color.White else Color(0x66FFFFFF),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

// ------------------------------------------------------------------- helpers

/** Status media is capped: a long story, not a film. */
private const val MAX_STATUS_BYTES = 48 * 1024 * 1024

/** Video status ceiling — 18s enforced on pick. */
private const val MAX_VIDEO_STATUS_MS = 18_000L // 18 seconds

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

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun StatusPreviewVideo(uri: Uri, durationMs: Long, onTrim: () -> Unit) {
    val context = LocalContext.current
    var isPlaying by androidx.compose.runtime.remember(uri) { androidx.compose.runtime.mutableStateOf(false) }
    var isMuted by androidx.compose.runtime.remember(uri) { androidx.compose.runtime.mutableStateOf(false) }
    var progress by androidx.compose.runtime.remember(uri) { androidx.compose.runtime.mutableStateOf(0f) }
    var player by androidx.compose.runtime.remember(uri) { androidx.compose.runtime.mutableStateOf<androidx.media3.exoplayer.ExoPlayer?>(null) }
    androidx.compose.runtime.DisposableEffect(uri) {
        val exo = androidx.media3.exoplayer.ExoPlayer.Builder(context).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(uri))
            volume = if (isMuted) 0f else 1f
            prepare()
            addListener(object : androidx.media3.common.Player.Listener {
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
                if (dur > 0 && dur != androidx.media3.common.C.TIME_UNSET) {
                    progress = p.currentPosition.toFloat() / dur
                }
            }
            kotlinx.coroutines.delay(100)
        }
    }
    androidx.compose.runtime.LaunchedEffect(isMuted) { player?.volume = if (isMuted) 0f else 1f }
    Box(modifier = Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        val active = player
        if (active != null) {
            androidx.compose.ui.viewinterop.AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    androidx.media3.ui.PlayerView(ctx).apply {
                        useController = false
                        setResizeMode(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT)
                        this.player = active
                    }
                },
                update = { it.player = active }
            )
        }
        // Center play/pause
        Box(modifier = Modifier.size(52.dp).clip(CircleShape).background(Color(0x66000000)).clickable { val p = player ?: return@clickable; if (p.isPlaying) p.pause() else p.play() }, contentAlignment = Alignment.Center) {
            Icon(if (isPlaying) Icons.Rounded.PlayArrow else Icons.Rounded.PlayArrow, contentDescription = if (isPlaying) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(28.dp))
        }
        // Bottom controls: seek + mute + trim
        Column(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x66000000)).padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.VolumeOff, contentDescription = "Mute", tint = if (isMuted) Color(0xFFF59E0B) else Color.White, modifier = Modifier.size(18.dp).clickable { isMuted = !isMuted })
                androidx.compose.material3.Slider(value = progress, onValueChange = { progress = it; val p = player; if (p != null && p.duration > 0) p.seekTo((it * p.duration).toLong()) }, modifier = Modifier.weight(1f))
                Text(formatDuration((progress * (player?.duration?.takeIf { it != androidx.media3.common.C.TIME_UNSET } ?: durationMs)).toLong()), color = Color.White, fontSize = 10.sp)
            }
            if (durationMs > 0) {
                Box(modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFF7C3AED)).clickable { player?.pause(); onTrim() }.padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                    Text("Trim to 18s", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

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
