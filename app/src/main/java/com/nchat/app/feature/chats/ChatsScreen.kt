package com.nchat.app.feature.chats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.MarkChatRead
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Poll
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nchat.app.core.designsystem.NcAvatar
import com.nchat.app.core.util.ChatRowSwipe
import com.nchat.app.core.util.DragAxis
import com.nchat.app.core.util.FilterBarState
import com.nchat.app.core.util.ScrollAnchor
import com.nchat.app.core.util.filterBarAfterScroll
import com.nchat.app.core.util.filterBarGestureEnded
import com.nchat.app.core.util.filterBarRevealed
import com.nchat.app.core.util.scrollDeltaPx
import com.nchat.app.core.util.chatRowOffsetFor
import com.nchat.app.core.util.chatRowSwipeOnRelease
import com.nchat.app.core.util.dragAxisAfterMove
import com.nchat.app.core.designsystem.NcGlassEmptyState
import com.nchat.app.core.designsystem.NcGlassRow
import com.nchat.app.core.designsystem.NcSize
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.designsystem.NcToaster
import com.nchat.app.core.designsystem.NcTypingDots
import com.nchat.app.core.designsystem.NcUnreadBadge
import com.nchat.app.core.util.TimeFormat
import com.nchat.app.data.ServiceLocator
import com.nchat.app.data.model.Chat
import com.nchat.app.data.model.DeliveryState
import com.nchat.app.data.model.MessageKind
import com.nchat.app.ui.components.NcHeaderAction
import com.nchat.app.ui.components.NcTabHeader

@Composable
fun ChatsScreen(
    viewModel: ChatsViewModel,
    listState: LazyListState,
    onOpenChat: (Chat) -> Unit,
    onOpenSettings: () -> Unit,
    onNewChat: () -> Unit,
    /** Which filter is showing — hoisted, so switching tabs and coming back keeps it. */
    filter: ChatFilter = ChatFilter.All,
    onFilterChange: (ChatFilter) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<Chat?>(null) }
    /*
     * There is no error bar over this list any more, by the owner's decision of 2026-11-30: his
     * screenshot of "Couldn't load your groups — timeout" over rows that were perfectly readable
     * is the reason. Every row here is cached, so a refresh that fails costs nothing visible —
     * `RemoteChatRepository.reload()` keeps the reason for the log and tries twice more on its
     * own. The one thing worth saying is said by the home screen's "Waiting for network" pill.
     */
    // Drafts: a chat with unsent text says so on its row, exactly like WhatsApp's red "Draft".
    val drafts by ServiceLocator.drafts.drafts.collectAsStateWithLifecycle()
    // Archive is device-side (`ArchivedStore`): the worker has no column for it.
    val archivedIds by ServiceLocator.archived.ids.collectAsStateWithLifecycle()
    var archiveOpen by remember { mutableStateOf(false) }

    val archivedChats = remember(state.chats, archivedIds) {
        state.chats.filter { it.id in archivedIds }
    }
    val visibleChats = remember(state.chats, archivedIds, filter) {
        state.chats
            .filter { it.id !in archivedIds }
            .filter { chat -> filter == ChatFilter.All || chat.unreadCount > 0 }
    }

    Column(modifier = modifier.fillMaxSize()) {
        NcTabHeader(
            title = "Chats",
            searchValue = state.query,
            onSearchChange = viewModel::onQueryChange,
            actions = {
                NcHeaderAction(Icons.Rounded.Add, "Create new chat", onClick = onNewChat)
                NcHeaderAction(Icons.Rounded.Settings, "Settings", onClick = onOpenSettings)
            }
        )

        /*
         * The All / Unread row rides *over* the list instead of pushing it down: the list keeps a
         * permanent band of top padding, so sliding the row away moves no row and leaves no hole.
         *
         * When it goes, and when it comes back, is decided by FilterBarVisibility — hysteresis on
         * the list's own scroll position, not on a nested-scroll delta whose sign cannot be checked
         * without a device. Because the position is read here rather than inside the scroll
         * dispatch, a fling counts, and the state is never a frame behind the list.
         */
        var barState by remember { mutableStateOf(FilterBarState()) }

        /*
         * How tall the row actually is.
         *
         * It used to be assumed: 56.dp, hardcoded for the slide distance *and* for the list's top
         * padding, while the row lays itself out from its own padding and text. At the default font
         * size that left a gap above the first chat; at an accessibility font size the row is
         * taller than 56 dp, so "hidden" left a sliver of pill on screen. The row measures itself
         * (onSizeChanged) and that measurement is the one number used everywhere. Until the first
         * layout there is a seed close to the real height, so the list does not jump later.
         */
        var rowHeightPx by remember { mutableIntStateOf(0) }
        val density = LocalDensity.current
        val rowHeight = if (rowHeightPx > 0) with(density) { rowHeightPx.toDp() } else FILTER_ROW_SEED_HEIGHT

        // One animation drives both the slide and the fade: two independent tweens could be
        // restarted a few frames apart and read as a stutter. A flip re-targets this single value,
        // which simply turns around from wherever it is.
        val hiddenProgress by animateFloatAsState(
            targetValue = if (barState.hidden) 1f else 0f,
            animationSpec = tween(180),
            label = "chatFilterBarProgress"
        )

        /*
         * Direction comes from the list position, and only while the list is actually moving: a
         * message arriving at the top shifts every index without anybody scrolling, and that must
         * not count as travel.
         */
        LaunchedEffect(listState) {
            var anchor = ScrollAnchor(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
            snapshotFlow {
                Triple(
                    listState.firstVisibleItemIndex,
                    listState.firstVisibleItemScrollOffset,
                    listState.isScrollInProgress
                )
            }
                .distinctUntilChanged()
                .collect { (index, offset, scrolling) ->
                    val next = ScrollAnchor(index, offset)
                    val delta = scrollDeltaPx(anchor, next)
                    val atTop = index == 0 && offset == 0
                    val moved = filterBarAfterScroll(barState, delta, atTop)
                    barState = if (scrolling) moved else filterBarGestureEnded(moved)
                    anchor = next
                }
        }

        // A new filter or a new search brings the row back at once; nothing else restarts this.
        LaunchedEffect(filter, state.query) { barState = filterBarRevealed(barState) }

        Box(
            modifier = Modifier
                .weight(1f)
                // The row slides up out of sight; clipping keeps it from drawing over the header.
                .clipToBounds()
        ) {
        // Keep the archive entry visible even when every conversation is archived.
        // Otherwise the list's empty state hides the only route back to those chats.
        if (visibleChats.isEmpty() && archivedChats.isEmpty()) {
            NcGlassEmptyState(
                emoji = when {
                    state.query.isNotEmpty() -> "🔍"
                    filter == ChatFilter.Unread -> "✅"
                    else -> "💬"
                },
                title = when {
                    state.query.isNotEmpty() -> "No chats found"
                    filter == ChatFilter.Unread -> "No unread chats"
                    else -> "No chats yet"
                },
                message = when {
                    state.query.isNotEmpty() -> "Try a different search"
                    filter == ChatFilter.Unread -> "You are all caught up"
                    else -> "Start a conversation with your friends"
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = rowHeight)
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = NcSpace.md,
                    end = NcSpace.md,
                    bottom = NcSpace.md,
                    // Room for the row above, whether or not it is currently in sight — measured,
                    // so it is the same band the row itself occupies at any font size.
                    top = NcSpace.md + rowHeight
                )
            ) {
                if (archivedChats.isNotEmpty()) {
                    item(key = "archived", contentType = "archived") {
                        ArchivedRow(count = archivedChats.size) { archiveOpen = true }
                    }
                }
                items(items = visibleChats, key = { it.id }, contentType = { "chat" }) { chat ->
                    SwipeableChatRow(
                        chat = chat,
                        onArchive = {
                            ServiceLocator.archived.archive(chat.id)
                            NcToaster.show("Archived")
                        },
                        onToggleRead = {
                            if (chat.unreadCount > 0) {
                                viewModel.markRead(chat.id)
                                ServiceLocator.notifications.cancel(chat.id)
                                NcToaster.show("Marked as read")
                            } else {
                                // There is no "unread" flag on the server, so this is the honest
                                // version WhatsApp also uses when it cannot mark unread: say so.
                                NcToaster.show("Only unread chats can be marked read")
                            }
                        }
                    ) {
                    ChatRow(
                        chat = chat,
                        draft = drafts[chat.id],
                        mark = state.marks[chat.id],
                        onClick = {
                            viewModel.markRead(chat.id)
                            onOpenChat(chat)
                        },
                        onTogglePin = {
                            viewModel.togglePin(chat.id, !chat.pinned)
                            NcToaster.show(if (chat.pinned) "Chat unpinned" else "Chat pinned")
                        },
                        onToggleMute = {
                            viewModel.toggleMute(chat.id, !chat.muted)
                            NcToaster.show(
                                if (chat.muted) "Notifications on" else "Notifications muted"
                            )
                        },
                        onMarkRead = {
                            viewModel.markRead(chat.id)
                            // Reading the chat clears its notification, like WhatsApp.
                            ServiceLocator.notifications.cancel(chat.id)
                            NcToaster.show("Marked as read")
                        },
                        onDelete = { pendingDelete = chat }
                    )
                    }
                }
            }
        }
            ChatFilterRow(
                filter = filter,
                onFilter = onFilterChange,
                /*
                 * While the row is out of sight it must not eat a gesture: pads that are not there
                 * cannot be tapped, and a drag that begins where they used to be belongs to the
                 * list underneath.
                 */
                enabled = hiddenProgress < 0.5f,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .onSizeChanged { size ->
                        if (size.height > 0 && size.height != rowHeightPx) rowHeightPx = size.height
                    }
                    .graphicsLayer {
                        // Exactly its own height, so it is gone rather than mostly gone.
                        translationY = -rowHeight.toPx() * hiddenProgress
                        alpha = 1f - hiddenProgress
                    }
            )
        }
    }

    if (archiveOpen) {
        ArchivedChatsDialog(
            chats = archivedChats,
            onDismiss = { archiveOpen = false },
            onUnarchive = { chat ->
                ServiceLocator.archived.unarchive(chat.id)
                NcToaster.show("Unarchived")
            },
            onOpen = { chat ->
                archiveOpen = false
                viewModel.markRead(chat.id)
                onOpenChat(chat)
            }
        )
    }

    pendingDelete?.let { doomed ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete chat?", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "This removes the conversation with ${doomed.title} from this device.",
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteChat(doomed.id)
                        pendingDelete = null
                        NcToaster.show("Chat deleted")
                    }
                ) {
                    Text("Delete", color = Color(0xFFDC2626), fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel", color = NcTheme.extra.textTertiary)
                }
            }
        )
    }
}

/**
 * The row's height before it has been measured, close to what its padding and 12 sp text come to.
 *
 * Only the first frame can use it: [onSizeChanged] replaces it with the real height, which is what
 * the slide distance and the list's top padding are taken from.
 */
private val FILTER_ROW_SEED_HEIGHT = 52.dp

/** All / Unread — the two filters the Chats tab can honestly offer (groups live in their own tab). */
enum class ChatFilter(val label: String) {
    All("All"),
    Unread("Unread")
}

@Composable
private fun ChatFilterRow(
    filter: ChatFilter,
    onFilter: (ChatFilter) -> Unit,
    /** False while the row is sliding out: a control that is not there must not be tappable. */
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val extra = NcTheme.extra
    Row(
        modifier = modifier
            .fillMaxWidth()
            // The row used to sit flush against the header's shadow, which made the pills read as
            // part of the header rather than as a control of their own.
            .padding(start = NcSpace.md, end = NcSpace.md, top = NcSpace.md, bottom = NcSpace.sm),
        horizontalArrangement = Arrangement.spacedBy(NcSpace.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ChatFilter.values().forEach { entry ->
            val selected = entry == filter
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    /*
                     * An unselected pill was hardcoded white, which is right in light mode and a
                     * bright strip in dark mode — the other half of what "the row flickers" looked
                     * like. Both states now come from the theme's own surfaces: the brand gradient
                     * for the choice, the row surface and rim for the alternative.
                     */
                    .background(
                        if (selected) {
                            Brush.linearGradient(extra.brandGradient)
                        } else {
                            Brush.linearGradient(listOf(extra.rowFill, extra.rowFill))
                        }
                    )
                    .then(
                        if (selected) Modifier.shadow(6.dp, RoundedCornerShape(50))
                        else Modifier.border(1.dp, extra.rowBorder, RoundedCornerShape(50))
                    )
                    .clickable(enabled = enabled) { onFilter(entry) }
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = entry.label,
                    color = if (selected) Color.White else extra.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/** The "Archived" entry that sits above the list while the archive has anything in it. */
@Composable
private fun ArchivedRow(count: Int, onOpen: () -> Unit) {
    val extra = NcTheme.extra
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = NcSpace.sm)
            .clip(RoundedCornerShape(16.dp))
            .background(extra.rowFill)
            .border(1.dp, extra.rowBorder, RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = NcSpace.md, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
    ) {
        Icon(
            imageVector = Icons.Rounded.Archive,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = "Archived",
            color = extra.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (count == 1) "1" else "$count",
            color = extra.textTertiary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

/**
 * A chat row that answers to a swipe.
 *
 * Right reveals **Archive**, left reveals **Mark read**. The action fires on release past 88 dp
 * and the row springs back; the list itself decides what happens next (the archived row simply
 * disappears, which reads exactly like WhatsApp's row flying away).
 *
 * The axis is decided once, at the start of the gesture, instead of being claimed by the first
 * few pixels of sideways movement: `draggable(orientation = Horizontal)` used to take the gesture
 * away from the list no matter how vertical the flick was, which is how scrolling the chat list
 * could archive a conversation. Now the swipe has to earn the row — sideways past 18 dp *and*
 * clearly more sideways than vertical — while anything vertical, or still ambiguous, is handed
 * untouched to the [LazyColumn]. The decision itself lives in
 * [com.nchat.app.core.util.dragAxisAfterMove] so it can be tested without a phone.
 */
@Composable
private fun SwipeableChatRow(
    chat: Chat,
    onArchive: () -> Unit,
    onToggleRead: () -> Unit,
    content: @Composable () -> Unit
) {
    // Lightweight swipe: avoid per-row coroutine launch per drag delta which was
    // the main hitch while scrolling the chat list on KD7.
    // Use simple float state + single animation on release.
    var offset by remember(chat.id) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val anim = remember(chat.id) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val threshold = with(density) { 88.dp.toPx() }
    val ceiling = with(density) { 120.dp.toPx() }
    val horizontalSlop = with(density) { 18.dp.toPx() }
    val verticalSlop = with(density) { 8.dp.toPx() }
    // Sync anim value to offset when not animating
    val displayOffset = if (anim.isRunning) anim.value else offset

    Box(modifier = Modifier.fillMaxWidth()) {
        if (displayOffset > 4f) {
            SwipeHint(
                icon = Icons.Rounded.Archive,
                label = "Archive",
                color = Color(0xFF6D28D9),
                progress = (displayOffset / threshold).coerceIn(0f, 1f),
                modifier = Modifier.align(Alignment.CenterStart).padding(start = NcSpace.md),
                mirrored = false
            )
        } else if (displayOffset < -4f) {
            SwipeHint(
                icon = if (chat.unreadCount > 0) Icons.Rounded.MarkChatRead else Icons.Rounded.MarkChatUnread,
                label = if (chat.unreadCount > 0) "Read" else "Unread",
                color = Color(0xFF059669),
                progress = (-displayOffset / threshold).coerceIn(0f, 1f),
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = NcSpace.md),
                mirrored = true
            )
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(displayOffset.roundToInt(), 0) }
                .pointerInput(chat.id) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var axis = DragAxis.Pending
                        var totalDx = 0f
                        var totalDy = 0f
                        var released = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                released = true
                                break
                            }
                            val delta = change.positionChange()
                            totalDx += delta.x
                            totalDy += delta.y
                            if (axis == DragAxis.Pending) {
                                axis = dragAxisAfterMove(
                                    totalDx, totalDy, horizontalSlop, verticalSlop
                                )
                                // The list's scroll wins a vertical or ambiguous drag; stop
                                // tracking it so the row never moves under the finger.
                                if (axis == DragAxis.Vertical) break
                            }
                            if (axis == DragAxis.Horizontal) {
                                offset = chatRowOffsetFor(offset, delta.x, ceiling)
                                change.consume()
                            }
                        }
                        if (axis == DragAxis.Horizontal) {
                            if (released) {
                                when (chatRowSwipeOnRelease(offset, threshold)) {
                                    ChatRowSwipe.Archive -> onArchive()
                                    ChatRowSwipe.ToggleRead -> onToggleRead()
                                    ChatRowSwipe.None -> Unit
                                }
                            }
                            // Single smooth spring-back, not per-delta launch
                            scope.launch {
                                anim.snapTo(offset)
                                anim.animateTo(0f, tween(180))
                                offset = 0f
                            }
                        }
                    }
                }
        ) {
            content()
        }
    }
}

@Composable
private fun SwipeHint(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    color: Color,
    progress: Float,
    modifier: Modifier = Modifier,
    mirrored: Boolean
) {
    Row(
        modifier = modifier.graphicsLayer { alpha = 0.35f + 0.65f * progress },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (mirrored) {
            Text(text = label, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(19.dp))
        } else {
            Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(19.dp))
            Text(text = label, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The archive, as a sheet: open a chat or put it back into the main list. */
@Composable
private fun ArchivedChatsDialog(
    chats: List<Chat>,
    onDismiss: () -> Unit,
    onUnarchive: (Chat) -> Unit,
    onOpen: (Chat) -> Unit
) {
    val extra = NcTheme.extra
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(extra.surfaceElevated)
                .border(1.dp, extra.glassBorder, RoundedCornerShape(20.dp))
                .padding(vertical = NcSpace.md),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Archived",
                color = extra.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Tap a chat to open it, or Unarchive to move it back.",
                color = extra.textTertiary,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = NcSpace.lg, vertical = 6.dp)
            )
            LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                items(items = chats, key = { it.id }) { chat ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpen(chat) }
                            .padding(horizontal = NcSpace.lg, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
                    ) {
                        Text(
                            text = chat.title,
                            color = extra.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Unarchive",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onUnarchive(chat) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatRow(
    chat: Chat,
    draft: String? = null,
    /** What the row says about encryption; null for a chat nothing was ever encrypted in. */
    mark: ChatListMark? = null,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleMute: () -> Unit,
    onMarkRead: () -> Unit,
    onDelete: () -> Unit
) {
    val extra = NcTheme.extra
    val hasUnread = chat.unreadCount > 0
    val securityNotice = mark?.notice
    var menuOpen by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
    NcGlassRow(
        onClick = onClick,
        onLongClick = { menuOpen = true },
        modifier = Modifier.padding(bottom = NcSpace.sm)
    ) {
        NcAvatar(
            name = chat.title,
            emoji = chat.avatarEmoji,
            imageUrl = chat.avatarUrl,
            size = NcSize.rowAvatar,
            isOnline = chat.isOnline,
            showPresence = !chat.isGroup
        )

        Column(modifier = Modifier.weight(1f)) {
            /*
             * Two rows, one grid: the name and the clock share the first line, the preview and
             * the badge the second, and both right-hand columns end on the same pixel. The old
             * row scattered the clock into the title line and the badge into the preview line
             * with a weighted spacer between, so nothing lined up down the list — which is what
             * made it read as unstructured. Everything that is *about* the message now sits on
             * the second line, in one place: pin, mute, unread count.
             */
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = chat.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (hasUnread) extra.textPrimary else extra.textSecondary,
                    fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.size(NcSpace.sm))
                // Remembered per chat so Calendar.getInstance doesn't run on every scroll frame.
                val timeLabel = remember(chat.id, chat.lastMessageAt) {
                    if (chat.lastMessageAt > 0L) TimeFormat.listTimestamp(chat.lastMessageAt) else ""
                }
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasUnread) MaterialTheme.colorScheme.primary else extra.textMuted,
                    fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    textAlign = TextAlign.End,
                    modifier = Modifier.widthIn(min = 44.dp)
                )
            }

            Row(
                modifier = Modifier.padding(top = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    chat.isRecording -> TypingLine(
                        label = "recording audio",
                        iconColor = extra.online,
                        showMic = true
                    )

                    chat.isTyping -> TypingLine(label = "typing", iconColor = extra.typing)

                    // A security code that changed and has not been looked at is what this
                    // row is about until it has been — inside the chat it is a banner, and
                    // somebody who does not open the chat would never learn of it.
                    securityNotice != null -> SecurityNoticeLine(notice = securityNotice)

                    else -> PreviewLine(
                        chat = chat,
                        hasUnread = hasUnread,
                        draft = draft,
                        unsealed = mark?.unsealedPreview == true
                    )
                }

                Spacer(modifier = Modifier.size(NcSpace.sm))

                if (mark != null && mark.lock != ChatLock.None) {
                    val settled = mark.lock == ChatLock.Encrypted
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = if (settled) "End-to-end encrypted" else "Security code changed",
                        tint = if (settled) extra.textMuted else SecurityAttention,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .size(12.dp)
                    )
                }
                if (chat.pinned) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = "Pinned",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .size(12.dp)
                    )
                }
                if (chat.muted) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsOff,
                        contentDescription = "Muted",
                        tint = extra.textMuted,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .size(12.dp)
                    )
                }
                if (hasUnread) {
                    NcUnreadBadge(count = chat.unreadCount)
                }
            }
        }
    }

    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
        DropdownMenuItem(
            text = { Text(if (chat.pinned) "Unpin chat" else "Pin chat", fontSize = 14.sp) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = null,
                    tint = extra.textTertiary,
                    modifier = Modifier.size(18.dp)
                )
            },
            onClick = {
                menuOpen = false
                onTogglePin()
            }
        )
        DropdownMenuItem(
            text = {
                Text(
                    if (chat.muted) "Unmute notifications" else "Mute notifications",
                    fontSize = 14.sp
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.NotificationsOff,
                    contentDescription = null,
                    tint = extra.textTertiary,
                    modifier = Modifier.size(18.dp)
                )
            },
            onClick = {
                menuOpen = false
                onToggleMute()
            }
        )
        if (hasUnread) {
            DropdownMenuItem(
                text = { Text("Mark as read", fontSize = 14.sp) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.DoneAll,
                        contentDescription = null,
                        tint = extra.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                onClick = {
                    menuOpen = false
                    onMarkRead()
                }
            )
        }
        DropdownMenuItem(
            text = { Text("Delete chat", fontSize = 14.sp, color = Color(0xFFDC2626)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = null,
                    tint = Color(0xFFDC2626),
                    modifier = Modifier.size(18.dp)
                )
            },
            onClick = {
                menuOpen = false
                onDelete()
            }
        )
    }
    }
}

@Composable
private fun RowScope.TypingLine(
    label: String,
    iconColor: Color,
    showMic: Boolean = false
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.weight(1f, fill = false)
    ) {
        if (showMic) {
            Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(12.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = iconColor,
            maxLines = 1
        )
        NcTypingDots(color = iconColor)
    }
}

/** Amber: something about a chat's encryption wants a look. Reads on the light and the dark list alike. */
private val SecurityAttention = Color(0xFFF59E0B)

/** In place of the preview while a changed security code has not been looked at. */
@Composable
private fun RowScope.SecurityNoticeLine(notice: String) {
    Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = SecurityAttention,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = notice,
            style = MaterialTheme.typography.bodyMedium,
            color = SecurityAttention,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

/**
 * [unsealed]: the newest message reached the server readable although this chat is encrypted.
 * The lock on the row must not vouch for it, so the preview says so — the same words the bubble
 * carries inside the chat.
 */
@Composable
private fun RowScope.PreviewLine(chat: Chat, hasUnread: Boolean, draft: String? = null, unsealed: Boolean = false) {
    val extra = NcTheme.extra

    if (!draft.isNullOrBlank()) {
        // The half-written message wins the preview slot until it is sent: it is the only thing
        // on this row that is still waiting for the user.
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Draft:",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFEF4444),
                maxLines = 1
            )
            Text(
                text = draft,
                style = MaterialTheme.typography.bodyMedium,
                color = extra.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
        return
    }

    Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (chat.lastMessageMine) {
            if (chat.lastMessageFailed) DeliveryFailed() else DeliveryTick(state = chat.lastMessageState)
        }
        if (unsealed) {
            Icon(
                imageVector = Icons.Rounded.LockOpen,
                contentDescription = null,
                tint = SecurityAttention,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = "Not encrypted",
                style = MaterialTheme.typography.bodyMedium,
                color = SecurityAttention,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
        KindIcon(kind = chat.lastMessageKind)

        val (sender, body) = chatPreview(chat)
        if (sender != null) {
            Text(
                text = "$sender:",
                style = MaterialTheme.typography.bodyMedium,
                color = if (sender == "You") extra.textMuted else MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 96.dp)
            )
        }
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = if (hasUnread) extra.textSecondary else extra.textTertiary,
            fontWeight = if (hasUnread) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

/** The newest message never reached the server: the row says so, like the bubble does. */
@Composable
private fun DeliveryFailed() {
    Icon(
        imageVector = Icons.Rounded.ErrorOutline,
        contentDescription = "Not sent",
        tint = Color(0xFFF87171),
        modifier = Modifier.size(14.dp)
    )
}

@Composable
private fun DeliveryTick(state: DeliveryState?) {
    if (state == null) return
    // The list carries NChat's star mark, same as the bubble: a clock while
    // sending, one star = sent, two = delivered, two green = seen.
    val seen = state == DeliveryState.Read
    val doubleMark = state == DeliveryState.Delivered || seen
    val tint = if (seen) NcTheme.extra.readTick else NcTheme.extra.textMuted
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Icon(
            imageVector = if (state == DeliveryState.Sending) {
                Icons.Rounded.Schedule
            } else {
                Icons.Rounded.Star
            },
            contentDescription = when {
                seen -> "Read"
                state == DeliveryState.Sending -> "Sending"
                doubleMark -> "Delivered"
                else -> "Sent"
            },
            tint = tint,
            modifier = Modifier.size(14.dp)
        )
        if (doubleMark) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
private fun KindIcon(kind: MessageKind) {
    val icon = when (kind) {
        MessageKind.Photo -> Icons.Rounded.Image
        MessageKind.Video -> Icons.Rounded.Videocam
        MessageKind.Voice -> Icons.Rounded.Mic
        MessageKind.Document -> Icons.Rounded.Description
        MessageKind.Location -> Icons.Rounded.LocationOn
        MessageKind.Poll -> Icons.Rounded.Poll
        MessageKind.Text -> null
    }
    if (icon != null) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = NcTheme.extra.textMuted,
            modifier = Modifier.size(14.dp)
        )
    }
}

