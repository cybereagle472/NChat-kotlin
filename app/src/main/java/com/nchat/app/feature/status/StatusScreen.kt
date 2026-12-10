package com.nchat.app.feature.status

import android.net.Uri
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import com.nchat.app.core.util.MediaPreparer
import com.nchat.app.core.util.StatusVideoEditor
import com.nchat.app.core.util.TimeFormat
import com.nchat.app.core.util.VideoCompressor
import com.nchat.app.data.model.Friend
import com.nchat.app.data.model.StatusUpdate
import com.nchat.app.data.model.StatusViewer
import com.nchat.app.data.repository.StatusMediaRequest
import com.nchat.app.data.repository.StatusPost
import com.nchat.app.ui.components.NcHeaderAction
import com.nchat.app.ui.components.NcTabHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface StatusFlow {
    data object None : StatusFlow
    data object TextEditor : StatusFlow
    data object Camera : StatusFlow
    data class Gallery(val tab: String = "All") : StatusFlow
    data class Preview(val index: Int = 0) : StatusFlow
}

/** One item in the batch being reviewed, with its own caption, trim/mute and cached upload payload. */
private data class StatusDraftItem(
    val uri: String,
    val isVideo: Boolean,
    val caption: String = "",
    val trim: StatusTrim = StatusTrim(0L, STATUS_VIDEO_MAX_MS),
    val prepared: PreparedDraft? = null
)

private data class PreparedDraft(
    val bytes: ByteArray,
    val mimeType: String,
    val fileName: String,
    val durationMs: Long
)

private const val MINE_VIEW_KEY = "__mine__"
private const val MAX_STATUS_MEDIA_BYTES = 48 * 1024 * 1024

/**
 * The Status tab.
 *
 * One row per contact run (unseen before seen, newest first), My status at the top, one Camera |
 * Text | Gallery chooser, and the existing separate editors backed by one prepare/post path:
 * up to 7 fresh local picks posted as individual updates, 18 s video trim + mute, editable
 * captions and a remembered contact-only audience.
 */
@Composable
fun StatusScreen(
    statuses: List<StatusUpdate>,
    listState: LazyListState,
    myAvatarUrl: String? = null,
    postState: StatusPost = StatusPost.Idle,
    initialAudience: StatusAudience = StatusAudience(),
    onAudienceChange: (StatusAudience) -> Unit = {},
    onCreateText: (text: String, background: String?, font: String?, privacy: String, audienceIds: List<String>) -> Unit = { _, _, _, _, _ -> },
    onCreateMedia: (
        bytes: ByteArray,
        mimeType: String,
        contentType: String,
        caption: String,
        fileName: String,
        durationMs: Long,
        privacy: String,
        audienceIds: List<String>
    ) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onCreateMediaBatch: (List<StatusMediaRequest>) -> Unit = { items ->
        items.firstOrNull()?.let {
            onCreateMedia(it.bytes, it.mimeType, it.contentType, it.caption, it.fileName, it.durationMs, it.privacy, it.audienceIds)
        }
    },
    onRetryPost: () -> Unit = {},
    onClearPostError: () -> Unit = {},
    onDeleteStatus: (String) -> Unit = {},
    mutedAuthorIds: Set<String> = emptySet(),
    onMuteAuthor: (String) -> Unit = {},
    onUnmuteAuthor: (String) -> Unit = {},
    loadViewers: suspend (String) -> List<StatusViewer> = { emptyList() },
    onReplyToAuthor: (StatusUpdate) -> Unit = {},
    onMarkViewed: (String) -> Unit = {},
    friends: List<Friend> = emptyList(),
    modifier: Modifier = Modifier
) {
    val extra = NcTheme.extra
    val appContext = LocalContext.current.applicationContext
    val appScope = rememberCoroutineScope()

    val friendIds = remember(friends) { selectableStatusFriends(friends).map { it.id }.toSet() }
    var audience by remember { mutableStateOf(initialAudience.normalized(friendIds)) }
    LaunchedEffect(initialAudience, friendIds) {
        audience = if (initialAudience.normalized(friendIds).isReady || initialAudience.kind == StatusAudienceKind.Contacts) {
            initialAudience.normalized(friendIds)
        } else {
            audience.normalized(friendIds)
        }
    }

    val mine = remember(statuses) { statuses.filter { it.isMine }.sortedBy { it.timestamp } }
    val baseRuns = remember(statuses) { buildRuns(statuses) }
    val allRuns = remember(baseRuns, mutedAuthorIds, friends) {
        val present = baseRuns.map { it.authorId }.toSet()
        baseRuns + mutedAuthorIds.filterNot { it in present }.sorted().map { id ->
            val friend = friends.firstOrNull { it.id == id }
            StatusRun(
                authorId = id,
                name = friend?.name?.takeIf { it.isNotBlank() } ?: "Muted contact",
                avatarUrl = friend?.avatarUrl,
                items = emptyList()
            )
        }
    }

    var filter by remember { mutableStateOf(StatusFilter.All) }
    val visibleRuns = remember(allRuns, filter, mutedAuthorIds) {
        filterStatusRuns(
            allRuns, filter, mutedAuthorIds,
            authorIdOf = { it.authorId },
            hasUnseen = { it.unseen },
            hasItems = { it.items.isNotEmpty() }
        )
    }

    // Viewer is keyed to live repository state: deleting (or receiving status:deleted for) the
    // open update steps to the rest of that person's run, or closes when none remain.
    var viewingKey by remember { mutableStateOf<String?>(null) }
    var startIndex by remember { mutableIntStateOf(0) }
    val viewingItems = remember(statuses, viewingKey) {
        when (viewingKey) {
            null -> emptyList()
            MINE_VIEW_KEY -> statuses.filter { it.isMine }.sortedBy { it.timestamp }
            else -> statuses.filter {
                !it.isMine && it.authorId.ifBlank { it.authorName } == viewingKey
            }.sortedBy { it.timestamp }
        }
    }
    LaunchedEffect(viewingKey, viewingItems) {
        if (viewingKey != null && viewingItems.isEmpty()) viewingKey = null
    }

    fun openRun(key: String, items: List<StatusUpdate>) {
        val ordered = items.filter { it.expiresAt <= 0L || it.expiresAt > System.currentTimeMillis() }
            .sortedBy { it.timestamp }
        if (ordered.isEmpty()) return
        startIndex = ordered.indexOfFirst { !it.viewed }.takeIf { it >= 0 } ?: 0
        viewingKey = key
    }

    var flow by remember { mutableStateOf<StatusFlow>(StatusFlow.None) }
    var galleryPicks by remember { mutableStateOf<List<StatusPick>>(emptyList()) }
    var lastPickThumb by remember { mutableStateOf<String?>(null) }
    var drafts by remember { mutableStateOf<List<StatusDraftItem>>(emptyList()) }
    var showAddChooser by remember { mutableStateOf(false) }
    var showAudiencePicker by remember { mutableStateOf(false) }
    var preparingLabel by remember { mutableStateOf<String?>(null) }
    var prepareError by remember { mutableStateOf<String?>(null) }
    var attemptedPost by remember { mutableStateOf(false) }

    var viewersFor by remember { mutableStateOf<StatusUpdate?>(null) }
    var viewers by remember { mutableStateOf<List<StatusViewer>>(emptyList()) }
    var viewersLoading by remember { mutableStateOf(false) }
    var viewersReload by remember { mutableIntStateOf(0) }
    var menuFor by remember { mutableStateOf<StatusRun?>(null) }
    var showMyDeleteConfirm by remember { mutableStateOf(false) }

    val posting = postState is StatusPost.Busy
    val preparing = preparingLabel != null
    val editorBusy = posting || preparing
    val postFailure = (postState as? StatusPost.Failed)?.message
    val busyBusy = postState as? StatusPost.Busy
    val editorBusyLabel = preparingLabel ?: if (busyBusy != null) {
        val base = if (busyBusy.total > 1) "Posting ${busyBusy.completed + 1} of ${busyBusy.total}…" else "Posting…"
        busyBusy.progress?.let { "$base ${(it.coerceIn(0f, 1f) * 100).toInt()}%" } ?: base
    } else null

    LaunchedEffect(viewersFor?.id, viewersReload) {
        val target = viewersFor ?: return@LaunchedEffect
        viewers = emptyList()
        viewersLoading = true
        viewers = loadViewers(target.id)
        viewersLoading = false
    }

    fun resetEditors() {
        flow = StatusFlow.None
        drafts = emptyList()
        galleryPicks = emptyList()
        preparingLabel = null
        prepareError = null
        attemptedPost = false
        onClearPostError()
    }

    fun beginBatch(picks: List<StatusPick>) {
        val fresh = sanitizeStatusPicks(picks.map { it.uri }, picks.filter { it.isVideo }.map { it.uri }.toSet())
        if (fresh.isEmpty()) {
            NcToaster.show("Pick a fresh photo or video from this device")
            return
        }
        lastPickThumb = fresh.first().uri
        prepareError = null
        onClearPostError()
        drafts = fresh.map { StatusDraftItem(uri = it.uri, isVideo = it.isVideo) }
        flow = StatusFlow.Preview(0)
    }

    fun updateDraft(index: Int, transform: (StatusDraftItem) -> StatusDraftItem) {
        drafts = drafts.mapIndexed { i, item -> if (i == index) transform(item) else item }
    }

    fun postBatch() {
        if (editorBusy || drafts.isEmpty()) return
        val ready = audience.normalized(friendIds)
        if (!ready.isReady) {
            showAudiencePicker = true
            return
        }
        onClearPostError()
        prepareError = null
        attemptedPost = true
        appScope.launch {
            val requests = mutableListOf<StatusMediaRequest>()
            for ((index, draft) in drafts.withIndex()) {
                val parsed = runCatching { Uri.parse(draft.uri) }.getOrNull()
                if (parsed == null || sanitizeStatusPicks(listOf(draft.uri)).isEmpty()) {
                    prepareError = "Update ${index + 1} is not a local device file. Pick it again from Gallery."
                    preparingLabel = null
                    return@launch
                }
                try {
                    val cached = draft.prepared
                    val payload = cached ?: withContext(Dispatchers.IO) {
                        if (!draft.isVideo) {
                            preparingLabel = "Preparing ${index + 1} of ${drafts.size}…"
                            val prepared = MediaPreparer.prepare(appContext, parsed, "status.jpg")
                            val bytes = prepared?.bytes
                                ?: appContext.contentResolver.openInputStream(parsed)?.use { it.readBytes() }
                                ?: throw IllegalStateException("Couldn't read photo ${index + 1}.")
                            if (bytes.isEmpty() || bytes.size > MAX_STATUS_MEDIA_BYTES) {
                                throw IllegalStateException("Photo ${index + 1} is empty or over 48 MB.")
                            }
                            PreparedDraft(
                                bytes = bytes,
                                mimeType = prepared?.mimeType ?: "image/jpeg",
                                fileName = prepared?.fileName ?: "status.jpg",
                                durationMs = 0L
                            )
                        } else {
                            val info = VideoCompressor.describe(appContext, parsed)
                            val trim = when {
                                info.durationMs <= 0L -> draft.trim
                                info.durationMs <= STATUS_VIDEO_MAX_MS ->
                                    draft.trim.moveWindow(draft.trim.startMs, info.durationMs).let {
                                        if (it.endMs > info.durationMs) StatusTrim.forDuration(info.durationMs).copy(muted = draft.trim.muted) else it
                                    }
                                else -> draft.trim.moveWindow(draft.trim.startMs, info.durationMs)
                            }
                            if (!trim.isValid) {
                                throw IllegalStateException("Choose a 1–18 second window for video ${index + 1}.")
                            }
                            if (info.durationMs in 1..STATUS_VIDEO_MAX_MS && !trim.needsExport(info.durationMs)) {
                                preparingLabel = "Reading video ${index + 1} of ${drafts.size}…"
                                val bytes = appContext.contentResolver.openInputStream(parsed)?.use { it.readBytes() }
                                    ?: throw IllegalStateException("Couldn't read video ${index + 1}.")
                                if (bytes.isEmpty() || bytes.size > MAX_STATUS_MEDIA_BYTES) {
                                    throw IllegalStateException("Video ${index + 1} is over 48 MB. Trim a large recording so it exports smaller.")
                                }
                                PreparedDraft(
                                    bytes = bytes,
                                    mimeType = appContext.contentResolver.getType(parsed)?.takeIf { it.startsWith("video/") } ?: "video/mp4",
                                    fileName = "status.mp4",
                                    durationMs = info.durationMs.coerceAtMost(STATUS_VIDEO_MAX_MS)
                                )
                            } else {
                                preparingLabel = if (trim.muted && info.durationMs <= STATUS_VIDEO_MAX_MS) {
                                    "Muting video ${index + 1} of ${drafts.size}…"
                                } else {
                                    "Trimming video ${index + 1} of ${drafts.size} to ${formatClockMs(trim.lengthMs)}…"
                                }
                                val edited = StatusVideoEditor.export(
                                    context = appContext,
                                    source = parsed,
                                    startMs = trim.startMs,
                                    endMs = trim.endMs,
                                    muted = trim.muted,
                                    maxDurationMs = STATUS_VIDEO_MAX_MS
                                )
                                PreparedDraft(edited.bytes, edited.mimeType, edited.fileName, edited.durationMs)
                            }
                        }
                    }
                    if (cached == null) updateDraft(index) { it.copy(prepared = payload) }
                    requests += StatusMediaRequest(
                        bytes = payload.bytes,
                        mimeType = payload.mimeType,
                        contentType = if (draft.isVideo) "video" else "image",
                        caption = draft.caption.trim(),
                        fileName = payload.fileName,
                        durationMs = if (draft.isVideo) payload.durationMs else 0L,
                        privacy = ready.wirePrivacy,
                        audienceIds = ready.wireAudienceIds
                    )
                } catch (problem: Throwable) {
                    if (problem is kotlinx.coroutines.CancellationException) throw problem
                    preparingLabel = null
                    prepareError = problem.message?.takeIf { it.isNotBlank() }
                        ?: "Couldn't prepare update ${index + 1}. Check it and try again."
                    return@launch
                }
            }
            preparingLabel = null
            audience = ready
            onAudienceChange(ready)
            onCreateMediaBatch(requests)
        }
    }

    // Close only after Busy -> Idle (every queued update accepted). Requiring Busy first stops
    // the brief Idle between clearPostError() and retryPost() from dismissing the editor.
    var sawUploadBusy by remember { mutableStateOf(false) }
    LaunchedEffect(postState) {
        if (attemptedPost && flow is StatusFlow.Preview) {
            when (postState) {
                is StatusPost.Busy -> sawUploadBusy = true
                is StatusPost.Idle -> if (sawUploadBusy) {
                    sawUploadBusy = false
                    val count = drafts.size
                    resetEditors()
                    NcToaster.show(if (count > 1) "$count status updates posted" else "Status posted")
                }
                is StatusPost.Failed -> sawUploadBusy = false
            }
        } else {
            sawUploadBusy = false
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        when (val currentFlow = flow) {
            is StatusFlow.TextEditor -> {
                TextStatusEditor(
                    postState = postState,
                    friends = friends,
                    initialAudience = audience,
                    onAudienceChange = { audience = it; onAudienceChange(it) },
                    onPost = { text, bg, font, privacy, ids ->
                        onAudienceChange(audience)
                        onCreateText(text, bg, font, privacy, ids)
                    },
                    onClose = { flow = StatusFlow.None; onClearPostError() },
                    onClearError = onClearPostError
                )
                return@Box
            }
            is StatusFlow.Camera -> {
                CameraCaptureScreen(
                    lastThumbnailUrl = lastPickThumb,
                    onClose = { flow = StatusFlow.None },
                    onCapturedPhoto = { uri -> beginBatch(listOf(StatusPick(uri, isVideo = false))) },
                    onCapturedVideo = { uri -> beginBatch(listOf(StatusPick(uri, isVideo = true))) },
                    onPickFromGallery = { flow = StatusFlow.Gallery("All") },
                    onOpenText = { flow = StatusFlow.TextEditor }
                )
                return@Box
            }
            is StatusFlow.Gallery -> {
                GalleryPickerScreen(
                    initialSelected = galleryPicks,
                    initialTab = currentFlow.tab,
                    onClose = { flow = StatusFlow.None },
                    onConfirm = { picks ->
                        galleryPicks = picks
                        beginBatch(picks)
                    }
                )
                return@Box
            }
            is StatusFlow.Preview -> {
                val index = currentFlow.index.coerceIn(0, drafts.lastIndex.coerceAtLeast(0))
                val draft = drafts.getOrNull(index)
                if (draft == null) {
                    flow = StatusFlow.None
                    return@Box
                }
                val step = if (drafts.size > 1) "${index + 1} of ${drafts.size}" else null
                val previous = if (index > 0) {
                    { flow = StatusFlow.Preview(index - 1) }
                } else null
                val next = if (index < drafts.lastIndex) {
                    { flow = StatusFlow.Preview(index + 1) }
                } else null
                val retry: (() -> Unit) = {
                    if (postState is StatusPost.Failed) {
                        prepareError = null
                        onClearPostError()
                        onRetryPost()
                    } else {
                        postBatch()
                    }
                }
                if (draft.isVideo) {
                    VideoPreviewScreen(
                        videoUrl = draft.uri,
                        caption = draft.caption,
                        onCaptionChange = { value -> updateDraft(index) { it.copy(caption = value) } },
                        trim = draft.trim,
                        onTrimChange = { value -> updateDraft(index) { it.copy(trim = value, prepared = null) } },
                        audience = audience,
                        onAudienceClick = { if (!editorBusy) showAudiencePicker = true },
                        stepLabel = step,
                        onPrevious = previous,
                        onNext = next,
                        busy = editorBusy,
                        busyLabel = editorBusyLabel,
                        error = prepareError ?: postFailure,
                        onRetry = retry,
                        onClose = { if (!editorBusy) resetEditors() },
                        onSend = { _, _ -> postBatch() }
                    )
                } else {
                    PhotoPreviewScreen(
                        photoUrl = draft.uri,
                        caption = draft.caption,
                        onCaptionChange = { value -> updateDraft(index) { it.copy(caption = value) } },
                        audience = audience,
                        onAudienceClick = { if (!editorBusy) showAudiencePicker = true },
                        stepLabel = step,
                        onPrevious = previous,
                        onNext = next,
                        busy = editorBusy,
                        busyLabel = editorBusyLabel,
                        error = prepareError ?: postFailure,
                        onRetry = retry,
                        onClose = { if (!editorBusy) resetEditors() },
                        onSend = { postBatch() }
                    )
                }
                if (showAudiencePicker) {
                    StatusAudienceDialog(
                        initial = audience,
                        friends = friends,
                        onDismiss = { showAudiencePicker = false },
                        onConfirm = { chosen ->
                            audience = chosen.normalized(friendIds)
                            showAudiencePicker = false
                        }
                    )
                }
                return@Box
            }
            StatusFlow.None -> Unit
        }

        Column(modifier = Modifier.fillMaxSize()) {
            NcTabHeader(
                title = "Updates",
                actions = {
                    NcHeaderAction(Icons.Rounded.CameraAlt, "New status", onClick = { showAddChooser = true })
                }
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = NcSpace.md, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusFilter.entries.forEach { option ->
                    val sel = filter == option
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (sel) Color(0xFF8B5CF6) else Color(0xFFEDE9FE))
                            .clickable { filter = option }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        val countSuffix = if (option == StatusFilter.Muted && mutedAuthorIds.isNotEmpty()) " ${mutedAuthorIds.size}" else ""
                        Text(
                            option.label + countSuffix,
                            color = if (sel) Color.White else Color(0xFF6D28D9),
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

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
                        onOpen = {
                            if (mine.isEmpty()) showAddChooser = true else openRun(MINE_VIEW_KEY, mine)
                        },
                        onAdd = { showAddChooser = true },
                        onShowViewers = if (mine.isNotEmpty()) {
                            { viewersFor = mine.last() }
                        } else null,
                        onDelete = if (mine.isNotEmpty()) { { showMyDeleteConfirm = true } } else null
                    )
                }

                item(key = "create-actions") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = NcSpace.xs)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x142D7FF9))
                            .clickable { showAddChooser = true }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text(
                            "Add to my status",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text("Camera · Text · Gallery", color = extra.textTertiary, fontSize = 11.sp)
                    }
                }

                item(key = "recent-header") {
                    Text(
                        text = if (filter == StatusFilter.Muted) "Muted updates" else "Recent updates",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = extra.textTertiary,
                        modifier = Modifier.padding(start = NcSpace.xs, top = NcSpace.sm)
                    )
                }

                if (visibleRuns.isEmpty()) {
                    item(key = "recent-empty-${filter.name}") {
                        EmptyUpdates(filter = filter, hasAnyRuns = allRuns.isNotEmpty())
                    }
                }

                items(items = visibleRuns, key = { it.authorId }) { run ->
                    StatusRunRow(
                        run = run,
                        muted = run.authorId in mutedAuthorIds,
                        showUnmute = filter == StatusFilter.Muted,
                        onOpen = {
                            if (run.items.isEmpty()) menuFor = run
                            else openRun(run.authorId, run.items)
                        },
                        onLongPress = { menuFor = run },
                        onUnmute = { onUnmuteAuthor(run.authorId) }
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

        if (viewingKey != null && viewingItems.isNotEmpty()) {
            StatusViewer(
                statuses = viewingItems,
                startIndex = startIndex,
                holdPause = viewersFor != null,
                onViewed = onMarkViewed,
                onDelete = { status ->
                    onDeleteStatus(status.id)
                    if (viewingItems.size <= 1) viewingKey = null
                },
                onShowViewers = { status -> viewersFor = status },
                onClose = { viewingKey = null },
                onReply = { status ->
                    viewingKey = null
                    onReplyToAuthor(status)
                }
            )
        }
    }

    if (showAddChooser) {
        AlertDialog(
            onDismissRequest = { showAddChooser = false },
            title = { Text("Add to my status") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AddStatusOption(
                        icon = Icons.Rounded.CameraAlt,
                        title = "Camera",
                        subtitle = "Take a photo or record a video",
                        onClick = { showAddChooser = false; flow = StatusFlow.Camera }
                    )
                    AddStatusOption(
                        icon = Icons.Rounded.Title,
                        title = "Text",
                        subtitle = "Write on a coloured background",
                        onClick = { showAddChooser = false; flow = StatusFlow.TextEditor }
                    )
                    AddStatusOption(
                        icon = Icons.Rounded.Collections,
                        title = "Gallery",
                        subtitle = "Pick up to $STATUS_MAX_PICKS photos or videos",
                        onClick = { showAddChooser = false; flow = StatusFlow.Gallery("All") }
                    )
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showAddChooser = false }) { Text("Cancel") } }
        )
    }

    menuFor?.let { run ->
        val muted = run.authorId in mutedAuthorIds
        AlertDialog(
            onDismissRequest = { menuFor = null },
            title = { Text(run.name) },
            text = {
                Column {
                    Text(
                        text = when {
                            run.items.isEmpty() -> "Updates from this contact are muted."
                            run.unseen -> "${run.items.size} new update${if (run.items.size == 1) "" else "s"}"
                            else -> "${run.items.size} update${if (run.items.size == 1) "" else "s"}, all seen"
                        },
                        color = NcTheme.extra.textSecondary
                    )
                    TextButton(
                        onClick = {
                            menuFor = null
                            if (muted) onUnmuteAuthor(run.authorId) else onMuteAuthor(run.authorId)
                            NcToaster.show(
                                if (muted) "Updates from ${run.name} unmuted" else "Updates from ${run.name} muted"
                            )
                        }
                    ) { Text(if (muted) "Unmute updates" else "Mute updates") }
                }
            },
            confirmButton = {
                if (run.items.isNotEmpty()) {
                    TextButton(onClick = {
                        val items = run.items
                        val key = run.authorId
                        menuFor = null
                        openRun(key, items)
                    }) { Text("View") }
                } else {
                    TextButton(onClick = {
                        menuFor = null
                        onUnmuteAuthor(run.authorId)
                    }) { Text("Unmute") }
                }
            },
            dismissButton = { TextButton(onClick = { menuFor = null }) { Text("Close") } }
        )
    }

    LaunchedEffect(showMyDeleteConfirm, mine.size) {
        if (showMyDeleteConfirm && mine.isEmpty()) showMyDeleteConfirm = false
    }
    if (showMyDeleteConfirm) {
        mine.lastOrNull()?.let { latest ->
            AlertDialog(
                onDismissRequest = { showMyDeleteConfirm = false },
                title = { Text("Delete latest update?") },
                text = {
                    Text(
                        "This removes your ${latest.contentType} update from ${TimeFormat.shortAgo(latest.timestamp)} for everyone. " +
                            if (mine.size > 1) "To remove a specific one, open My status and use its delete button." else "This cannot be undone.",
                        color = NcTheme.extra.textSecondary
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        showMyDeleteConfirm = false
                        onDeleteStatus(latest.id)
                    }) { Text("Delete", color = Color(0xFFDC2626)) }
                },
                dismissButton = { TextButton(onClick = { showMyDeleteConfirm = false }) { Text("Cancel") } }
            )
        }
    }

    viewersFor?.let { target ->
        // Keep the header count pinned to the update being shown, even if a refresh arrives.
        val liveTarget = mine.firstOrNull { it.id == target.id } ?: target
        StatusViewersDialog(
            count = if (viewers.isNotEmpty()) viewers.size else liveTarget.viewCount,
            viewers = viewers,
            loading = viewersLoading,
            onRetry = { viewersReload += 1 },
            onDismiss = { viewersFor = null }
        )
    }
}

@Composable
private fun AddStatusOption(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier.size(38.dp).clip(CircleShape).background(Color(0x148B5CF6)),
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)) }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = NcTheme.extra.textTertiary)
        }
    }
}

// --------------------------------------------------------------------- rows

private data class StatusRun(
    val authorId: String,
    val name: String,
    val avatarUrl: String?,
    val items: List<StatusUpdate>
) {
    val newest: StatusUpdate? = items.maxByOrNull { it.timestamp }
    val unseen: Boolean = items.any { !it.viewed }
}

private fun buildRuns(statuses: List<StatusUpdate>): List<StatusRun> =
    statuses
        .filterNot { it.isMine }
        .filter { it.expiresAt <= 0L || it.expiresAt > System.currentTimeMillis() }
        .groupBy { it.authorId.ifBlank { it.authorName } }
        .map { (id, items) ->
            StatusRun(
                authorId = id,
                name = items.maxByOrNull { it.timestamp }?.authorName ?: items.first().authorName,
                avatarUrl = items.maxByOrNull { it.timestamp }?.avatarUrl ?: items.first().avatarUrl,
                items = items.sortedBy { it.timestamp }
            )
        }
        .sortedWith(compareByDescending<StatusRun> { it.unseen }.thenByDescending { it.newest?.timestamp ?: 0L })

@Composable
private fun MyStatusRow(
    items: List<StatusUpdate>,
    avatarUrl: String?,
    onOpen: () -> Unit,
    onAdd: () -> Unit,
    onShowViewers: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    val extra = NcTheme.extra
    val newest = items.lastOrNull()
    val totalViews = remember(items) { items.maxOfOrNull { it.viewCount } ?: 0 }
    NcGlassRow(onClick = onOpen) {
        Box(contentAlignment = Alignment.Center) {
            NcAvatar(
                name = items.firstOrNull()?.authorName ?: "My status",
                imageUrl = newest?.avatarUrl ?: avatarUrl,
                size = 56.dp
            )
            if (items.isNotEmpty()) {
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
        if (onShowViewers != null && items.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onShowViewers)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    Icons.Rounded.Visibility,
                    "Who viewed my latest update",
                    tint = extra.textTertiary,
                    modifier = Modifier.size(16.dp)
                )
                Text("$totalViews", color = extra.textTertiary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (onDelete != null && items.isNotEmpty()) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(Color(0x1AFF0000)).clickable { onDelete() },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Close, "Delete latest update", tint = Color(0xFFDC2626), modifier = Modifier.size(16.dp)) }
        }
    }
}

@Composable
private fun StatusRunRow(
    run: StatusRun,
    muted: Boolean,
    showUnmute: Boolean,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
    onUnmute: () -> Unit
) {
    val extra = NcTheme.extra
    Box {
        NcGlassRow(onClick = onOpen, onLongClick = onLongPress) {
            Box(contentAlignment = Alignment.Center) {
                NcAvatar(name = run.name, imageUrl = run.avatarUrl, size = 56.dp)
                if (run.items.isNotEmpty()) {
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
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = run.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (run.unseen && !muted) extra.textPrimary else extra.textSecondary,
                    fontWeight = if (run.unseen && !muted) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        run.newest == null -> "Muted · no active updates"
                        else -> buildString {
                            append("${run.items.size} update${if (run.items.size == 1) "" else "s"}")
                            append(" · ")
                            append(TimeFormat.shortAgo(run.newest.timestamp))
                            if (muted) append(" · muted")
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (run.unseen && !muted) extra.textSecondary else extra.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showUnmute) {
                TextButton(onClick = onUnmute) {
                    Text("Unmute", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun EmptyUpdates(filter: StatusFilter, hasAnyRuns: Boolean) {
    val extra = NcTheme.extra
    val (title, body) = when (filter) {
        StatusFilter.All -> "No updates yet" to "When a contact posts a status, it appears here for 24 hours."
        StatusFilter.Unread -> "You're all caught up" to "New updates from contacts will show up here."
        StatusFilter.Viewed -> "No viewed updates" to if (hasAnyRuns) "Open an unread update and it moves here." else "Updates you've opened will show up here."
        StatusFilter.Muted -> "No muted updates" to "Long-press a contact's update to mute or unmute them."
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = NcSpace.md, vertical = NcSpace.lg),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(52.dp).clip(CircleShape).background(Color(0x148B5CF6)),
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
            text = title,
            color = extra.textSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = NcSpace.sm)
        )
        Text(
            text = body,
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

internal fun formatDuration(ms: Long): String = formatClockMs(ms)

/** Who watched one of my updates, newest first (`GET /status/:id/views`). */
@Composable
private fun StatusViewersDialog(
    count: Int,
    viewers: List<StatusViewer>,
    loading: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (count > 0) "Viewed by $count" else "No views yet") },
        text = {
            when {
                loading -> Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Loading viewers…", color = NcTheme.extra.textSecondary, fontSize = 13.sp)
                }
                viewers.isEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (count > 0) {
                            "Couldn't load viewer names right now. Check your connection and retry."
                        } else {
                            "Nobody has opened this update yet."
                        },
                        color = NcTheme.extra.textSecondary
                    )
                    if (count > 0) {
                        TextButton(onClick = onRetry) { Text("Retry") }
                    }
                }
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(NcSpace.sm)) {
                    items(items = viewers, key = { it.id }) { viewer ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
                        ) {
                            NcAvatar(name = viewer.name, imageUrl = viewer.avatarUrl, size = 36.dp)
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
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
