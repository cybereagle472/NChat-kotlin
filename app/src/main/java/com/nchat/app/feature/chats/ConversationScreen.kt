@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    // The media viewer pages through a chat's photos with the (still experimental) pager API.
    androidx.compose.foundation.ExperimentalFoundationApi::class
)

package com.nchat.app.feature.chats

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Poll
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Forward
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nchat.app.network.MediaFiles
import com.nchat.app.core.designsystem.NcAvatar
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcTheme
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.nchat.app.core.audio.VoiceRecorder
import com.nchat.app.core.audio.VoiceWaveform
import com.nchat.app.core.designsystem.NcToaster
import com.nchat.app.core.designsystem.pressFeedback
import com.nchat.app.core.designsystem.rememberPressSource
import com.nchat.app.core.util.MediaPreparer
import com.nchat.app.core.util.PickedFile
import com.nchat.app.core.util.readPickedFile
import com.nchat.app.core.designsystem.NcTypingDots
import com.nchat.app.core.util.TimeFormat
import com.nchat.app.core.util.scrollToLatestVisible
import com.nchat.app.core.util.chatFormatted
import com.nchat.app.core.media.ChatSounds
import com.nchat.app.data.ServiceLocator
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import com.nchat.app.data.local.StarredMessage
import com.nchat.app.data.model.Chat
import com.nchat.app.data.model.DeliveryState
import com.nchat.app.data.model.DisappearingTimer
import com.nchat.app.data.model.FriendRelation
import com.nchat.app.data.model.Message
import com.nchat.app.data.model.MessageKind
import com.nchat.app.data.model.StatusQuote
import com.nchat.app.data.model.hasUnconfirmedDelivery
import com.nchat.app.data.model.parsePollSummary
import com.nchat.app.feature.groups.GroupInfoScreen
import com.nchat.app.feature.profile.ProfileViewScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Two clocks, not one: the phone's and the server's.
 *
 * History is always older than "now", but a message that arrived a second before the chat was
 * opened is still new to the person reading it. This is the width of that window.
 */
private const val CLOCK_GRACE_MS = 2_000L

@Composable
fun ConversationScreen(
    chatId: String,
    chatTitle: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    autoCallVideo: Boolean? = null,
    /** A message to land on, when this screen was opened from a notification. */
    focusMessageId: String? = null,
    /**
     * A status being answered (from the viewer's Reply): its quote sits above the
     * composer and the next text out carries it back as `status_ref`.
     */
    statusQuote: StatusQuote? = null,
    /** Tapping a status quote in a bubble opens that update in the Status tab. */
    onOpenStatus: (String) -> Unit = {},
    /** Opens Settings ▸ Chat backup: what the notice for messages this phone has no key for offers. */
    onOpenBackup: () -> Unit = {},
    viewModel: ConversationViewModel = viewModel(
        key = chatId,
        factory = ConversationViewModel.factory(
            chatId,
            chatTitle,
            ServiceLocator.chatRepository,
            ServiceLocator.drafts
        )
    )
) {
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val chat by viewModel.chat.collectAsStateWithLifecycle()
    val disappearingTimers by viewModel.disappearingTimers.collectAsStateWithLifecycle()
    val disappearingTimer = disappearingTimers[chatId] ?: DisappearingTimer.Off
    val polls by viewModel.polls.collectAsStateWithLifecycle()
    val myUserId = ServiceLocator.tokens.userId
    var disappearingOpen by remember { mutableStateOf(false) }
    var disappearingSaving by remember { mutableStateOf(false) }
    var createPollOpen by remember { mutableStateOf(false) }
    var creatingPoll by remember { mutableStateOf(false) }
    var viewOnceViewer by remember { mutableStateOf<Message?>(null) }
    /*
     * End-to-end encryption, as far as this phone knows it for this chat: null for a group and
     * for a conversation nothing was ever encrypted in. It decides three things on this screen —
     * the notice when the other person's security code changed, the sheet that shows the code,
     * and which messages are marked as having gone through the server readable.
     */
    val security by viewModel.security.collectAsStateWithLifecycle()
    var encryptionOpen by remember { mutableStateOf(false) }
    val encryptedSince by viewModel.encryptedSince.collectAsStateWithLifecycle()
    val unsealedIds = remember(messages, encryptedSince) { unsealedMessageIds(messages, encryptedSince) }
    val wallpaperId by ServiceLocator.wallpapers.selection.collectAsStateWithLifecycle()
    val wallpaper = remember(wallpaperId) {
        com.nchat.app.data.local.Wallpaper.entries.firstOrNull { it.id == wallpaperId }
            ?: com.nchat.app.data.local.Wallpaper.Default
    }

    /*
     * The two sounds of an open conversation (owner, 2026-11-30): a message arriving while you are
     * looking at the chat pops once, and your own message leaving the composer whooshes once.
     *
     * The first emission is the history already on screen — opening a chat is silent. After that it
     * is one sound per *event*, not per recomposition, and only while this screen is actually in
     * front: a chat that was backgrounded while six messages arrived makes one sound on return,
     * not six in a row.
     */
    val soundContext = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) { ChatSounds.ensure(soundContext) }

    /*
     * The moment this conversation was opened.
     *
     * Every sound rule below is measured against it, because "new" cannot be decided by comparing
     * message lists: a chat loads in pages, so the second page looks exactly like six messages
     * arriving at once — which is why opening a chat used to pop. History is older than this
     * instant; anything a person actually received is not.
     */
    val openedAt = remember(chatId) { System.currentTimeMillis() }
    var lastStates by remember(chatId) { mutableStateOf<Map<String, DeliveryState>?>(null) }

    LaunchedEffect(chatId, messages) {
        // Key by clientMessageId (falling back to row id) so the local-bubble ->
        // server-row ack swap preserves the Sending state and plays the sent sound.
        fun identity(message: Message): String = message.clientMessageId ?: message.id
        val states = messages.associate { identity(it) to it.state }
        val previous = lastStates
        lastStates = states
        if (previous == null) return@LaunchedEffect
        if (lifecycleOwner.lifecycle.currentState != Lifecycle.State.RESUMED) return@LaunchedEffect

        // A message arriving in a chat that is already open — and that really is new, not a page of
        // older history sliding in behind it.
        val arrived = messages.any { message ->
            !message.isMine &&
                identity(message) !in previous &&
                message.timestamp >= openedAt - CLOCK_GRACE_MS
        }
        if (arrived) ChatSounds.incoming()

        // Our own message actually leaving: the whoosh belongs to the server accepting it, not to
        // the finger on the button. A message that never sends never makes the sound.
        val left = messages.any { message ->
            message.isMine &&
                previous[identity(message)] == DeliveryState.Sending &&
                message.state != DeliveryState.Sending
        }
        if (left) ChatSounds.sent()
    }

    /*
     * Liveness fallback.
     *
     * While the realtime socket is up, every message arrives as an event and this does
     * nothing. The moment it is not — a network handover, a slept socket, a dropped frame —
     * an open conversation re-reads itself every few seconds, so the screen is never more than
     * a beat behind the server instead of silently frozen until something else triggers a
     * refresh. Three seconds is short enough to feel live and long enough to be invisible to
     * the battery; the loop stops the instant the socket is back and on leaving the screen.
     */
    val connection by ServiceLocator.connection.collectAsStateWithLifecycle()
    /*
     * The device's own internet state.
     *
     * The fallback poll below is a network round trip every three seconds; with no radio it is
     * three seconds of guaranteed failure and a little battery, forever. Offline there is
     * nothing to poll for anyway — the socket's reconnect (and its resync) is what catches up
     * the moment the network is back.
     */
    val deviceOnline by ServiceLocator.network.collectAsStateWithLifecycle()
    LaunchedEffect(chatId, connection, deviceOnline) {
        if (!deviceOnline) return@LaunchedEffect
        if (connection == com.nchat.app.network.ConnectionState.Connected) return@LaunchedEffect
        while (true) {
            delay(3_000)
            ServiceLocator.chatRepository.refreshConversation(chatId)
        }
    }
    val activeMessageId by viewModel.activeMessageId.collectAsStateWithLifecycle()
    val replyTo by viewModel.replyTo.collectAsStateWithLifecycle()
    // The status this chat was opened to answer: hand it to the view model once, so it
    // survives recomposition but is spent by the next send (or a message quote).
    val pendingStatusQuote by viewModel.statusQuote.collectAsStateWithLifecycle()
    LaunchedEffect(statusQuote) { statusQuote?.let(viewModel::setStatusQuote) }
    val clipboard = LocalClipboardManager.current
    // Plain HashMap on purpose: bubble bounds are only read when a menu opens, and a
    // snapshot-backed map would invalidate readers on every layout pass while scrolling.
    val anchors = remember { HashMap<String, Rect>() }
    var pendingDelete by remember { mutableStateOf<Message?>(null) }
    var reactionTargetId by remember { mutableStateOf<String?>(null) }
    var callKind by remember {
        mutableStateOf(
            autoCallVideo?.let { video -> if (video) CallKind.Video else CallKind.Audio }
        )
    }
    var profileOpen by remember { mutableStateOf(false) }
    var groupInfoOpen by remember { mutableStateOf(false) }
    var forwardingId by remember { mutableStateOf<String?>(null) }
    var mediaViewer by remember { mutableStateOf<Message?>(null) }
    /*
     * Chat-header power features: search, the ⋮ options, Starred messages, and selection mode.
     * Selection lives in the view model so a recomposition (a new message arriving, a rotation)
     * never drops what the user ticked.
     */
    var searching by remember { mutableStateOf(false) }
    var optionsOpen by remember { mutableStateOf(false) }
    var starredOpen by remember { mutableStateOf(false) }
    var mediaSheetOpen by remember { mutableStateOf(false) }
    var forwardingSelection by remember { mutableStateOf(false) }
    var bulkDeleteOpen by remember { mutableStateOf(false) }
    var highlightId by remember { mutableStateOf<String?>(null) }
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val starredAll by ServiceLocator.stars.items.collectAsStateWithLifecycle()
    val starredIds = remember(starredAll, chatId) {
        starredAll.filter { it.chatId == chatId }.map { it.messageId }.toSet()
    }
    val pins by ServiceLocator.pinned.pins.collectAsStateWithLifecycle()
    val pinnedMessage = remember(messages, pins, chatId) {
        pins[chatId]?.let { id -> messages.firstOrNull { it.id == id } }
    }
    var infoMessage by remember { mutableStateOf<Message?>(null) }
    /*
     * While this screen is up, this chat's notifications are pointless — the messages are right
     * here. The marker also cancels whatever was already in the shade, so opening a chat from a
     * notification clears it the way WhatsApp does.
     */
    DisposableEffect(chatId) {
        ServiceLocator.notifications.activeChatId = chatId
        ServiceLocator.notifications.cancel(chatId)
        onDispose { ServiceLocator.notifications.activeChatId = null }
    }
    // The ring around a jumped-to message fades by itself.
    LaunchedEffect(highlightId) {
        if (highlightId != null) {
            delay(1_800)
            highlightId = null
        }
    }
    var editing by remember { mutableStateOf<Message?>(null) }
    val chats by ServiceLocator.chatRepository.chats.collectAsStateWithLifecycle()
    val groups by ServiceLocator.chatRepository.groups.collectAsStateWithLifecycle()
    val friendGraph by ServiceLocator.friendRepository.friends.collectAsStateWithLifecycle()
    // Blocking is a pause, not a deletion: the chat and every message stay exactly as they
    // were, the composer is replaced by an Unblock banner, and nothing is removed from the list.
    val blockedIds by ServiceLocator.friendRepository.blockedIds.collectAsStateWithLifecycle()
    val blockedPeople by ServiceLocator.friendRepository.blockedPeople.collectAsStateWithLifecycle()
    val blockedPerson = remember(blockedPeople, chatId) {
        blockedPeople.firstOrNull { it.id == chatId }
    }
    val isBlocked = chatId in blockedIds
    val groupFriends = remember(friendGraph) {
        friendGraph.filter { it.relation == FriendRelation.Friend }
    }
    val group = groups.firstOrNull { it.id == chatId }
    /*
     * Who can be @mentioned here.
     *
     * The roster is the authority (a group member who is not a friend still has a name), topped up
     * with the friend graph so a direct chat can mention too. Names — not ids — because that is
     * what the message text carries: the wire has no mention field, and `@Name` is exactly what
     * the reference web app sends and renders.
     */
    val mentionNames = remember(group, friendGraph) {
        val roster = group?.members?.map { it.name }.orEmpty()
        val friends = friendGraph.map { it.name }
        (roster + friends).filter { it.isNotBlank() }.distinct()
    }
    val isGroupChat = chat?.isGroup == true || group != null
    // A direct profile check also covers old conversations whose peer is no longer a friend.
    // Failures leave the last known state alone: offline is not evidence of deletion.
    var checkedDeleted by remember(chatId) { mutableStateOf<Boolean?>(null) }
    var checkedPeer by remember(chatId) { mutableStateOf(false) }
    var resumeVersion by remember(chatId) { mutableStateOf(0) }
    DisposableEffect(lifecycleOwner, chatId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeVersion++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(chatId, isGroupChat, resumeVersion, deviceOnline) {
        if (!isGroupChat) {
            // Check only whether the peer account was deleted (the friend graph
            // already refreshes on socket connect/events); re-check every 5 min.
            while (true) {
                try {
                    ServiceLocator.api.user(chatId).profile?.let { checkedDeleted = it.deleted }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Keep the last confirmed state on network or authorization errors.
                } finally {
                    checkedPeer = true
                }
                delay(300_000)
                if (lifecycleOwner.lifecycle.currentState != Lifecycle.State.RESUMED) break
            }
        }
    }
    val peerDeleted = !isGroupChat && (checkedDeleted ?: (friendGraph.firstOrNull { it.id == chatId }?.deleted == true))
    // Group chats name who is typing; direct chats keep the anonymous "typing…" label.
    // The name comes from the event's `sender_id`, resolved against the roster — it used to be
    // guessed from whoever spoke last, which credited the wrong person most of the time.
    val typingMember = remember(chat?.isTyping, chat?.typingUserId, isGroupChat, groupFriends) {
        if (chat?.isTyping == true && isGroupChat) {
            val who = chat?.typingUserId
            groupFriends.firstOrNull { it.id == who }?.name
                ?: group?.members?.firstOrNull { it.userId == who }?.name
                ?: groupFriends.firstOrNull()?.name
        } else {
            null
        }
    }

    val listState = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current

    // Attachments are real files: pick → preview → read → upload → send
    // (`POST /media/upload`). The preview step is new in 1.0.80: a pick used to upload at once,
    // so the first sight of the photo was on the other side of the conversation.
    var pendingKind by remember { mutableStateOf<MessageKind?>(null) }
    var preview by remember { mutableStateOf<PendingMedia?>(null) }
    fun deliverPicked(uri: Uri, kind: MessageKind, viewOnce: Boolean, caption: String?) {
        if (peerDeleted) return
        if (kind == MessageKind.Video) {
            // A camera clip is far larger than an attachment may be. It is re-encoded first —
            // which takes a while, so the bubble appears now and the work goes on behind it.
            val app = context.applicationContext
            viewModel.onSendVideo(viewOnce = viewOnce, caption = caption) {
                com.nchat.app.core.util.prepareVideo(app, uri)
            }
            return
        }
        val picked = readPickedFile(context, uri)
        if (picked == null) {
            NcToaster.show("That file is too large (max 24 MB)")
            return
        }
        // Photos are re-encoded before upload: EXIF (GPS, device) is dropped, the file drops
        // from megabytes to a few hundred KB, and a thumbnail travels with it.
        val file = if (MediaPreparer.canCompress(picked.mimeType)) {
            val prepared = MediaPreparer.prepare(context, uri, picked.name)
            if (prepared == null) {
                picked
            } else {
                PickedFile(
                    name = prepared.fileName,
                    mimeType = prepared.mimeType,
                    bytes = prepared.bytes,
                    thumbnail = prepared.thumbnail
                )
            }
        } else {
            picked
        }
        viewModel.onSendMedia(kind, file, viewOnce = viewOnce, caption = caption)
    }

    /*
     * What a picker returned, waiting to be looked at.
     *
     * The kind is remembered here rather than in `pendingKind`, so a second pick cannot inherit
     * the first one's answer while the preview is open.
     */
    fun queuePreview(uri: Uri?) {
        val kind = pendingKind
        pendingKind = null
        if (uri == null || kind == null) return
        if (kind == MessageKind.Document) {
            // No page of pictures to show for a PDF; it goes out as before.
            deliverPicked(uri, kind, viewOnce = false, caption = null)
            return
        }
        preview = PendingMedia(uri = uri, kind = kind, allowViewOnce = !isGroupChat)
    }

    val mediaPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> queuePreview(uri) }

    val documentPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> queuePreview(uri) }

    /*
     * Camera capture.
     *
     * `TakePicture` hands the system camera a `FileProvider` URI to write into — the same picture
     * path WhatsApp uses, without a CameraX preview: the phone's own camera UI already has flash,
     * zoom, HDR and a working viewfinder on every device, and this app has no emulator to test a
     * hand-rolled preview on. The file lands in `cacheDir/captures` (declared in `file_paths.xml`;
     * without that root `getUriForFile` throws) and then takes the normal photo path: EXIF
     * stripped, re-encoded, thumbnail generated, uploaded.
     */
    var cameraTarget by remember { mutableStateOf<Uri?>(null) }
    val cameraCapture = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { captured ->
        val uri = cameraTarget
        if (captured && uri != null) {
            queuePreview(uri)
        } else {
            pendingKind = null
        }
    }
    fun takePhoto() {
        val directory = java.io.File(context.cacheDir, "captures").apply { mkdirs() }
        val target = java.io.File(directory, "capture_${System.currentTimeMillis()}.jpg")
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
        pendingKind = MessageKind.Photo
        runCatching { cameraCapture.launch(uri) }.onFailure {
            pendingKind = null
            NcToaster.show("The camera is not available on this device")
        }
    }
    // Native asks on first use of each feature, with the Settings recovery when a
    // permission was refused for good (core/permission/NcPermissions.kt).
    val permissionRequester = com.nchat.app.core.permission.rememberPermissionRequester()

    // Its own scope: `scope` below is declared after the pickers, and this needs one now.
    val locationScope = rememberCoroutineScope()
    fun shareLocation() {
        if (peerDeleted) return
        NcToaster.show("Finding your location…")
        locationScope.launch {
            val point = com.nchat.app.core.util.Locator.current(context)
            if (point == null) {
                NcToaster.show("Couldn't get a location — check that location is on")
            } else {
                viewModel.onSendLocation(point.first, point.second)
                NcToaster.show("Location shared")
            }
        }
    }
    val firstUnreadId by viewModel.firstUnreadId.collectAsStateWithLifecycle()
    val timeline = remember(messages, firstUnreadId) {
        buildTimeline(messages, firstUnreadId, cachedDayLabels { timestamp -> TimeFormat.daySeparator(timestamp) })
    }
    val typingRow = if (chat?.isTyping == true) 1 else 0
    val scope = rememberCoroutineScope()
    // Calls need the microphone (and camera for video) before the peer connection can open
    // them, so the call buttons ask first — see CallPermissions.kt.
    val callGate = rememberCallPermissionGate()
    // Auto-scroll only when the reader is parked at the bottom, or sent the message
    // themselves; otherwise new traffic must never yank the viewport away.
    val atBottom by remember { derivedStateOf { !listState.canScrollForward } }
    var didInitialScroll by remember { mutableStateOf(false) }
    /*
     * The composer's own height, keyboard inset included, so the jump button can sit above it
     * instead of at a guessed 96 dp that lands on the reply strip's cancel control.
     */
    var composerHeightPx by remember { mutableIntStateOf(0) }
    val composerLift = with(LocalDensity.current) { composerHeightPx.toDp() }
    // Half a screen away is far enough to be worth a shortcut; one nudged row is not.
    val showJumpToLatest by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            scrollToLatestVisible(
                totalItems = layout.totalItemsCount,
                lastVisibleIndex = layout.visibleItemsInfo.lastOrNull()?.index ?: -1,
                atBottom = atBottom,
                arrived = didInitialScroll
            )
        }
    }
    var previousNewestId by remember(chatId) { mutableStateOf<String?>(null) }
    var previousMessageIds by remember(chatId) { mutableStateOf<Set<String>>(emptySet()) }

    /*
     * Land on the message the notification was about.
     *
     * The alert said "Zaid: are you free at 5?"; opening the chat at the bottom and leaving the
     * user to scroll for it is the difference between a notification that helps and one that
     * only says something happened. The message is scrolled to and ringed (the same highlight a
     * pinned-message jump uses), and the normal "park at the bottom" behaviour is disarmed for
     * this open so it does not immediately yank the viewport away.
     */
    var didFocus by remember(focusMessageId) { mutableStateOf(false) }
    LaunchedEffect(focusMessageId, timeline.size) {
        val target = focusMessageId ?: return@LaunchedEffect
        if (didFocus) return@LaunchedEffect
        val index = timeline.indexOfMessage(target)
        if (index < 0) return@LaunchedEffect
        didFocus = true
        didInitialScroll = true
        listState.scrollToItem(index)
        highlightId = target
    }

    LaunchedEffect(timeline.size, typingRow, messages.lastOrNull()?.id) {
        val previous = previousNewestId
        val newestId = messages.lastOrNull()?.let { it.clientMessageId ?: it.id }
        val newestAlreadyPresent = newestId in previousMessageIds
        previousNewestId = newestId
        previousMessageIds = messages.mapTo(HashSet()) { it.clientMessageId ?: it.id }
        val last = timeline.lastIndex + typingRow
        if (last < 0) return@LaunchedEffect
        if (!didInitialScroll) {
            didInitialScroll = true
            // Opening a chat with unread messages parks the viewport on the resume marker.
            val marker = timeline.indexOfFirst { it is TimelineItem.UnreadDivider }
            listState.scrollToItem(if (marker >= 0) marker else last)
            return@LaunchedEffect
        }
        if (shouldFollowConversation(previous, newestId, messages.lastOrNull()?.isMine == true, atBottom, newestAlreadyPresent)) {
            listState.animateScrollToItem(last)
        }
    }

    // Pull the previous server page only when the user reaches the oldest visible rows. The
    // repository serializes requests and preserves the viewport via stable message keys.
    LaunchedEffect(chatId, didInitialScroll) {
        if (!didInitialScroll) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index -> if (index <= 3) viewModel.loadOlder() }
    }

    /*
     * …and once more when a page has arrived and the top is still in view.
     *
     * A page of messages this phone cannot show adds to the one notice that stands for them
     * (see `TimelineItem.Locked`) and not to the rows. Nothing moves, the first visible row
     * stays the same, and the loader above — which asks when that row changes — would never
     * ask again: the notice would stop counting at the first pages, and whatever is older than
     * those messages could not be reached at all. A phone that is new to an account opens
     * every chat in exactly that state.
     *
     * So the page is first given a frame to take its place. A page that brought rows has by
     * then moved the top out of view, and nothing is asked. It ends by itself: with such a
     * page, with the last page, and with a request that fails — none of them changes the
     * oldest message again.
     */
    val oldestId = messages.firstOrNull()?.id
    LaunchedEffect(chatId, oldestId) {
        if (oldestId == null || !didInitialScroll) return@LaunchedEffect
        withFrameNanos { }
        if (listState.firstVisibleItemIndex <= 3) viewModel.loadOlder()
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Settings ▸ Chats ▸ Wallpaper. The default is the app's own low-poly field, drawn by
        // Compose; the picture presets are scrimmed so they are a mood behind the bubbles and
        // never a photograph the text has to fight.
        ChatBackdrop(wallpaper = wallpaper)

        Column(
            modifier = Modifier
                .fillMaxSize()
        ) {
            if (selection.isEmpty()) {
                ConversationHeader(
                    chatTitle = if (peerDeleted) "Deleted account" else chatTitle,
                    chat = chat,
                    peerDeleted = peerDeleted,
                    groupMemberCount = group?.memberCount,
                    lastSeenAt = friendGraph.firstOrNull { it.id == chatId }?.lastSeenAt,
                    typingMember = typingMember,
                    offline = !deviceOnline,
                    onBack = onBack,
                    onStartCall = { video -> callKind = if (video) CallKind.Video else CallKind.Audio },
                    onOptions = { optionsOpen = true },
                    onOpenProfile = {
                        if (chat?.isGroup == true || group != null) {
                            groupInfoOpen = true
                        } else {
                            profileOpen = true
                        }
                    }
                )
            } else {
                SelectionHeader(
                    count = selection.size,
                    onClose = viewModel::clearSelection,
                    onSelectAll = viewModel::selectAllMessages,
                    onForward = { forwardingSelection = true },
                    onCopy = {
                        val body = messages
                            .filter { it.id in selection }
                            .joinToString("\n") { it.snippet() }
                            .trim()
                        if (body.isEmpty()) {
                            NcToaster.show("Nothing to copy")
                        } else {
                            clipboard.setText(AnnotatedString(body))
                            NcToaster.show(
                                if (selection.size == 1) "Message copied" else "${selection.size} messages copied"
                            )
                            viewModel.clearSelection()
                        }
                    },
                    onDelete = { bulkDeleteOpen = true }
                )
            }

            // The other person's security code changed and the user has not answered that yet.
            val securityNow = security
            if (securityNow != null && securityNow.changed) {
                SecurityChangeBanner(
                    notice = securityChangeNotice(chatTitle, securityNow),
                    acceptLabel = securityAcceptLabel(securityNow),
                    onView = { encryptionOpen = true },
                    onAccept = { securityNow.key?.let { key -> viewModel.acceptSecurityChange(key) } }
                )
            }

            LaunchedEffect(chatId, isGroupChat) {
                if (!isGroupChat) viewModel.refreshDisappearingTimer()
            }
            if (!isGroupChat && disappearingTimer != DisappearingTimer.Off) {
                DisappearingBanner(
                    timer = disappearingTimer,
                    onClick = { disappearingOpen = true }
                )
            }

            /*
             * The pinned banner, right under the header where WhatsApp puts it. It is a banner,
             * not a list: one message per chat, replaced when another is pinned, and tap-to-jump
             * so it is useful rather than decorative.
             */
            val pinned = pinnedMessage
            if (pinned != null) {
                PinnedBanner(
                    message = pinned,
                    onOpen = {
                        val index = timeline.indexOfMessage(pinned.id)
                        if (index >= 0) {
                            highlightId = pinned.id
                            scope.launch { listState.animateScrollToItem(index) }
                        }
                    },
                    onClose = {
                        ServiceLocator.pinned.unpin(chatId)
                        NcToaster.show("Message unpinned")
                    }
                )
            }

            if (timeline.isEmpty()) {
                EmptyConversation(
                    title = chatTitle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = NcSpace.md, vertical = NcSpace.md),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(
                    items = timeline,
                    key = { it.key },
                    contentType = { item ->
                        when (item) {
                            is TimelineItem.Separator -> 0
                            is TimelineItem.UnreadDivider -> 1
                            is TimelineItem.Locked -> 2
                            is TimelineItem.Bubble -> when (item.message.kind) {
                                MessageKind.Photo -> 10
                                MessageKind.Video -> 11
                                MessageKind.Voice -> 12
                                MessageKind.Document -> 13
                                MessageKind.Location -> 14
                                MessageKind.Poll -> 15
                                else -> 16
                            }
                        }
                    }
                ) { item ->
                    // WhatsApp-smooth: avoid recomposing bubbles whose data did not change

                    when (item) {
                        is TimelineItem.Separator -> DateSeparatorPill(label = item.label)
                        is TimelineItem.UnreadDivider -> UnreadDivider()
                        // A message this phone cannot open yet: its own quiet bubble, in its own
                        // place — the shape the owner asked for on 2026-11-30.
                        is TimelineItem.Locked -> LockedNotice(timestamp = item.messages.first().timestamp)
                        is TimelineItem.Bubble -> {
                            val message = item.message
                            // Keyed lambdas keep each bubble skippable while the list scrolls.
                            val onLongPress = remember(message.id) {
                                { viewModel.onSelectMessage(message.id) }
                            }
                            val onMediaClick = remember(message.id) {
                                { mediaViewer = message }
                            }
                            val onRetrySend = remember(message.id, peerDeleted) {
                                { if (!peerDeleted) viewModel.onRetrySend(message.id) }
                            }
                            val onSwipeReply = remember(message.id, peerDeleted) {
                                { if (!peerDeleted) viewModel.quote(message.id) }
                            }
                            val onQuickReact = remember(message.id, peerDeleted) {
                                { if (!peerDeleted) viewModel.reactTo(message.id, "\u2764\uFE0F") }
                            }
                            val onToggleSelect = remember(message.id) {
                                { viewModel.toggleSelection(message.id) }
                            }
                            val onOpenViewOnce = remember(message.id) {
                                { viewOnceViewer = message }
                            }
                            val pollId = remember(message.id, message.text) {
                                if (message.kind == MessageKind.Poll) parsePollSummary(message.text)?.pollId else null
                            }
                            // Anchors only needed for reaction picker positioning; avoid per-bubble layout cost when not selecting
                            Box {
                                MessageBubble(
                                    message = message,
                                    onLongPress = onLongPress,
                                    onMediaClick = onMediaClick,
                                    onRetrySend = onRetrySend,
                                    onSwipeReply = onSwipeReply,
                                    onQuickReact = onQuickReact,
                                    starred = message.id in starredIds,
                                    selectionMode = selection.isNotEmpty(),
                                    selected = message.id in selection,
                                    onToggleSelect = onToggleSelect,
                                    highlighted = message.id == highlightId,
                                    mentions = mentionNames,
                                    showAuthor = isGroupChat,
                                    showAvatar = item.showSender,
                                    // One name per run, not per bubble: repeating "Zaid" above
                                    // every line he sends is noise, and it is the first thing
                                    // that makes a group thread look machine-generated.
                                    showName = item.showSender,
                                    notEncrypted = message.id in unsealedIds,
                                    onOpenViewOnce = onOpenViewOnce,
                                    onOpenStatus = onOpenStatus,
                                    livePoll = pollId?.let { polls[it] },
                                    myUserId = myUserId,
                                    onLoadPoll = { id -> viewModel.onLoadPoll(id) },
                                    onVotePoll = { id, indices ->
                                        if (!peerDeleted) scope.launch {
                                            viewModel.onVotePoll(id, indices).onFailure { err ->
                                                NcToaster.show(com.nchat.app.core.util.UserMessages.forPollVote(err))
                                            }
                                        }
                                    },
                                    onClosePoll = { id ->
                                        if (!peerDeleted) scope.launch {
                                            viewModel.onClosePoll(id).onSuccess {
                                                NcToaster.show("Poll closed")
                                            }.onFailure { err ->
                                                NcToaster.show(com.nchat.app.core.util.UserMessages.cause(err))
                                            }
                                        }
                                    },
                                    isOffline = !deviceOnline
                                )
                            }
                        }
                    }
                }
                if (!peerDeleted && chat?.isTyping == true) {
                    item(key = "typing") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.Start
                        ) {
                            Box(
                                modifier = Modifier
                                    .shadow(1.dp, RoundedCornerShape(16.dp))
                                    .clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 6.dp))
                                    .background(NcTheme.extra.bubbleIncoming)
                                    .border(1.dp, NcTheme.extra.bubbleIncomingBorder, RoundedCornerShape(16.dp, 16.dp, 16.dp, 6.dp))
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (typingMember != null) {
                                        Text(
                                            text = "$typingMember is typing",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = NcTheme.extra.typing,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Box(modifier = Modifier.size(6.dp))
                                    }
                                    NcTypingDots()
                                }
                            }
                        }
                    }
                }
            }
            }

            if (peerDeleted) {
                DeletedAccountBar()
            } else if (selection.isNotEmpty()) {
                // Selection actions live in the header; hide the composer without duplicating them.
            } else if (isBlocked) {
                BlockedComposerBar(
                    name = blockedPerson?.name ?: chatTitle,
                    onUnblock = {
                        ServiceLocator.friendRepository.unblock(chatId)
                        NcToaster.show("Unblocked — you can pick up where you left off")
                    }
                )
            } else {
            ComposerBar(
                // Its measured height includes the keyboard padding it applies itself, which is
                // exactly the distance the jump button has to clear.
                modifier = Modifier.onSizeChanged { composerHeightPx = it.height },
                textFlow = viewModel.composerText,
                replyTo = replyTo,
                statusQuote = pendingStatusQuote,
                onCancelStatusQuote = viewModel::onCancelStatusQuote,
                onTextChange = viewModel::onComposerChange,
                onSend = {
                    // No sound here: it plays when the server accepts the message, so the whoosh
                    // never announces something that did not leave.
                    viewModel.onSend()
                    keyboard?.hide()
                },
                onCancelReply = viewModel::onCancelReply,
                onSendAttachment = { kind, _ ->
                    keyboard?.hide()
                    when (kind) {
                        MessageKind.Photo -> {
                            pendingKind = MessageKind.Photo
                            mediaPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }

                        MessageKind.Video -> {
                            pendingKind = MessageKind.Video
                            mediaPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        }

                        MessageKind.Document -> {
                            pendingKind = MessageKind.Document
                            documentPicker.launch(arrayOf("*/*"))
                        }

                        // Every option in the popup opens a real picker above.
                        else -> Unit
                    }
                },
                mentionNames = mentionNames,
                onTakePhoto = {
                    permissionRequester(
                        android.Manifest.permission.CAMERA,
                        "Camera",
                        "take a photo"
                    ) { takePhoto() }
                },
                onCreatePoll = {
                    keyboard?.hide()
                    createPollOpen = true
                },
                onShareLocation = {
                    // The manifest also declares coarse, so an "approximate only" answer
                    // from the gate still allows a fix.
                    permissionRequester(
                        android.Manifest.permission.ACCESS_FINE_LOCATION,
                        "Location",
                        "share your position"
                    ) { shareLocation() }
                },
                onSendVoice = viewModel::onSendVoice,
                onRecordingChange = { recording ->
                    ServiceLocator.chatRepository.setRecording(chatId, recording)
                }
            )
            }
        }

        AnimatedVisibility(
            visible = showJumpToLatest,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = NcSpace.lg, bottom = composerLift + 12.dp),
            enter = fadeIn(tween(140)) + scaleIn(tween(180), initialScale = 0.85f),
            exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.85f)
        ) {
            ScrollToLatestButton(
                onClick = {
                    scope.launch {
                        listState.animateScrollToItem((timeline.lastIndex + typingRow).coerceAtLeast(0))
                    }
                }
            )
        }

    val activeMessage = activeMessageId?.let { id -> messages.firstOrNull { it.id == id } }
    if (activeMessageId != null && activeMessage != null) {
        MessageActionMenu(
            anchor = anchors[activeMessageId],
            showCopy = activeMessage.text.isNotBlank() && !activeMessage.deleted,
            showReply = !peerDeleted && !activeMessage.deleted,
            showReactions = !peerDeleted,
            showEdit = !peerDeleted && canEditMessage(activeMessage, isGroupChat),
            onEdit = {
                editing = activeMessage
                viewModel.onSelectMessage(null)
            },
            onDismiss = { viewModel.onSelectMessage(null) },
            onReact = viewModel::onReaction,
            reactedEmojis = activeMessage.reactions
                .filter { it.reactedByMe }
                .map { it.emoji }
                .toSet(),
            onShowAllReactions = {
                reactionTargetId = activeMessage.id
                viewModel.onSelectMessage(null)
            },
            onReply = viewModel::onReply,
            isStarred = activeMessage.id in starredIds,
            onStar = {
                ServiceLocator.stars.toggle(
                    StarredMessage(
                        chatId = chatId,
                        messageId = activeMessage.id,
                        authorName = activeMessage.authorName,
                        preview = activeMessage.snippet(),
                        at = activeMessage.timestamp
                    )
                )
                val wasStarred = activeMessage.id in starredIds
                viewModel.onSelectMessage(null)
                NcToaster.show(if (wasStarred) "Removed from starred" else "Message starred")
            },
            onSelect = { viewModel.startSelection(activeMessage.id) },
            isPinned = pins[chatId] == activeMessage.id,
            onPin = {
                val nowPinned = ServiceLocator.pinned.toggle(chatId, activeMessage.id)
                viewModel.onSelectMessage(null)
                NcToaster.show(if (nowPinned) "Message pinned" else "Message unpinned")
            },
            onInfo = {
                infoMessage = activeMessage
                viewModel.onSelectMessage(null)
            },
            showReplyPrivately = isGroupChat &&
                !activeMessage.isMine &&
                friendGraph.any { it.id == activeMessage.authorId },
            onReplyPrivately = {
                /*
                 * WhatsApp opens that person's chat with the message already quoted. From inside
                 * the group we cannot pre-fill another chat's composer, so the message is copied
                 * into their direct chat instead. A send failure is reported by the repository.
                 */
                val author = activeMessage.authorId
                viewModel.onForward(activeMessage.id, listOf(author))
                viewModel.onSelectMessage(null)
            },
            onCopy = {
                clipboard.setText(AnnotatedString(activeMessage.text))
                viewModel.onSelectMessage(null)
                NcToaster.show("Message copied")
            },
            onForward = {
                if (activeMessage.deleted) {
                    NcToaster.show("This message was deleted")
                } else {
                    forwardingId = activeMessage.id
                }
                viewModel.onSelectMessage(null)
            },
            onDelete = {
                pendingDelete = activeMessage
                viewModel.onSelectMessage(null)
            }
        )
    }

        if (groupInfoOpen && group != null) {
            GroupInfoScreen(
                group = group,
                friends = groupFriends,
                selfName = ServiceLocator.profile.fullName,
                onBack = { groupInfoOpen = false },
                onRename = viewModel::onRenameGroup,
                onAddMembers = viewModel::onAddMembers,
                onLeave = {
                    groupInfoOpen = false
                    viewModel.onLeaveGroup()
                    onBack()
                },
                selfId = ServiceLocator.tokens.userId.orEmpty(),
                onRemoveMember = viewModel::onRemoveMember,
                onSetMemberRole = viewModel::onSetMemberRole,
                onDeleteGroup = viewModel::onDeleteGroup
            )
        }

        forwardingId?.let { messageId ->
            ForwardDialog(
                chats = chats,
                onDismiss = { forwardingId = null },
                onForward = { targets ->
                    viewModel.onForward(messageId, targets)
                    forwardingId = null
                }
            )
        }

        if (profileOpen && !peerDeleted) {
            ProfileViewScreen(
                name = chatTitle,
                id = if (chat?.isGroup == true) "" else chatId,
                // The title is not a handle: this used to print "@usa" for a chat with USA.
                // The friend graph knows the account's own username, when it has one.
                handle = if (chat?.isGroup == true) {
                    ""
                } else {
                    ServiceLocator.friendRepository.friends.value.firstOrNull { it.id == chatId }?.handle.orEmpty()
                },
                about = if (chat?.isGroup == true) "Group conversation" else "Hey there! I am using NChat.",
                isOnline = chat?.isOnline == true,
                emoji = chat?.avatarEmoji,
                imageUrl = chat?.avatarUrl,
                onBack = { profileOpen = false },
                onMessage = { profileOpen = false },
                onCall = { video ->
                    profileOpen = false
                    callKind = if (video) CallKind.Video else CallKind.Audio
                }
            )
        }

        /*
         * Calls are NOT rendered here any more.
         *
         * They used to live inside the conversation: tapping the header opened a local overlay
         * that rang for 1.6 s and then declared itself connected, and the in-chat group variant
         * "rang" a roster that never heard about it. A call has to outlive the screen (you accept
         * it from the Chats tab, you stay on the line while you read another chat), so the state
         * machine lives in `CallRepository` and the overlay is drawn once by `HomeRoot`.
         */
        callKind?.let { kind ->
            if (peerDeleted) {
                LaunchedEffect(kind) { callKind = null }
            } else if (isGroupChat) {
                // A group call is a mesh: `startGroupCall` creates it on the server, joins it and
                // offers to everybody already there. Video is one small camera shared by every
                // peer connection — see GroupCallSession.
                LaunchedEffect(kind) {
                    val video = kind == CallKind.Video
                    callKind = null
                    callGate(video) {
                        ServiceLocator.callRepository.startGroupCall(
                            groupId = chatId,
                            groupName = chatTitle,
                            video = video
                        )
                    }
                }
            } else if (checkedPeer) {
                LaunchedEffect(kind) {
                    val video = kind == CallKind.Video
                    callKind = null
                    callGate(video) {
                        ServiceLocator.callRepository.dial(
                            personId = chatId,
                            name = chatTitle,
                            avatarUrl = chat?.avatarUrl,
                            video = video
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { doomed ->
        DeleteMessageDialog(
            canDeleteForEveryone = canDeleteForEveryone(doomed, isGroupChat),
            deliveryUnconfirmed = doomed.hasUnconfirmedDelivery(),
            onDismiss = { pendingDelete = null },
            // The confirmation is the server's, not the tap's: `deleteMessage` reports what
            // actually happened (and puts the message back if the worker refused it).
            onDeleteForEveryone = {
                viewModel.onDeleteMessage(doomed.id, forEveryone = true)
                pendingDelete = null
            },
            onDeleteForMe = {
                viewModel.onDeleteMessage(doomed.id, forEveryone = false)
                pendingDelete = null
            }
        )
    }

    reactionTargetId?.takeIf { !peerDeleted }?.let { targetId ->
        val target = messages.firstOrNull { it.id == targetId }
        ReactionPickerSheet(
            reactedEmojis = target?.reactions
                ?.filter { it.reactedByMe }
                ?.map { it.emoji }
                ?.toSet()
                .orEmpty(),
            onReact = { emoji ->
                viewModel.reactTo(targetId, emoji)
                reactionTargetId = null
            },
            onDismiss = { reactionTargetId = null }
        )
    }

    infoMessage?.let { message ->
        MessageInfoDialog(
            message = message,
            chatTitle = chatTitle,
            isStarred = message.id in starredIds,
            isPinned = pins[chatId] == message.id,
            onDismiss = { infoMessage = null }
        )
    }

    preview?.takeIf { !peerDeleted }?.let { picked ->
        Dialog(
            onDismissRequest = { preview = null },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            MediaPreviewScreen(
                uri = picked.uri,
                kind = picked.kind,
                allowViewOnce = picked.allowViewOnce,
                onCancel = { preview = null },
                onSend = { caption, viewOnce ->
                    // fallback path — kept for compat; new path uses onSendWithUri below
                    preview = null
                    deliverPicked(
                        uri = picked.uri,
                        kind = picked.kind,
                        viewOnce = viewOnce,
                        caption = caption.ifBlank { null }
                    )
                },
                onSendWithUri = { editedUri, caption, viewOnce ->
                    preview = null
                    deliverPicked(
                        uri = editedUri,
                        kind = picked.kind,
                        viewOnce = viewOnce,
                        caption = caption.ifBlank { null }
                    )
                }
            )
        }
    }

    if (optionsOpen) {
        ChatOptionsSheet(
            onDismiss = { optionsOpen = false },
            onSearch = {
                optionsOpen = false
                searching = true
            },
            onStarred = {
                optionsOpen = false
                starredOpen = true
            },
            onMedia = {
                optionsOpen = false
                mediaSheetOpen = true
            },
            // A chat with one person shows the security code; a group says whether it is
            // encrypted and who reads what (codes are compared in the chats with its members).
            onEncryption = {
                optionsOpen = false
                encryptionOpen = true
            },
            onDisappearing = if (isGroupChat || peerDeleted) null else {
                {
                    optionsOpen = false
                    disappearingOpen = true
                }
            },
            disappearingLabel = disappearingTimer.label,
            /*
             * Unfriend and Block live here now, not behind the three-dot menu of a profile
             * screen: this is where the chat is, and this is where somebody decides about it.
             * The calls, their order and their toasts are the ones the profile screen made —
             * nothing about blocking, unblocking or unfriending changed but the address, and
             * the profile screen no longer offers a second copy of them.
             */
            isFriend = !isGroupChat && friendGraph.any {
                it.id == chatId && it.relation == FriendRelation.Friend
            },
            blocked = isBlocked,
            onUnfriend = if (isGroupChat) null else {
                {
                    optionsOpen = false
                    ServiceLocator.friendRepository.unfriend(chatId)
                    NcToaster.show("$chatTitle unfriended")
                }
            },
            onBlock = if (isGroupChat || peerDeleted || isBlocked) null else {
                {
                    optionsOpen = false
                    ServiceLocator.friendRepository.block(
                        id = chatId,
                        name = chatTitle,
                        avatarUrl = chat?.avatarUrl
                    )
                    NcToaster.show("$chatTitle blocked")
                }
            },
            onUnblock = if (isGroupChat || !isBlocked) null else {
                {
                    optionsOpen = false
                    ServiceLocator.friendRepository.unblock(chatId)
                    NcToaster.show("$chatTitle unblocked — your chat is back")
                }
            }
        )
    }

    if (disappearingOpen) {
        DisappearingMessagesDialog(
            current = disappearingTimer,
            saving = disappearingSaving,
            onSelect = { timer ->
                disappearingSaving = true
                scope.launch {
                    viewModel.onSetDisappearingTimer(timer).onSuccess {
                        disappearingOpen = false
                        NcToaster.show(
                            if (it == DisappearingTimer.Off) "Disappearing messages turned off"
                            else "Disappearing messages set to ${it.label}"
                        )
                    }.onFailure { err ->
                        NcToaster.show(com.nchat.app.core.util.UserMessages.cause(err))
                    }
                    disappearingSaving = false
                }
            },
            onDismiss = { disappearingOpen = false }
        )
    }

    if (createPollOpen && !peerDeleted) {
        CreatePollDialog(
            creating = creatingPoll,
            onCreate = { question, options, allowMultiple ->
                creatingPoll = true
                scope.launch {
                    viewModel.onCreatePoll(question, options, allowMultiple).onSuccess {
                        createPollOpen = false
                        NcToaster.show("Poll sent")
                    }.onFailure { err ->
                        NcToaster.show(com.nchat.app.core.util.UserMessages.cause(err))
                    }
                    creatingPoll = false
                }
            },
            onDismiss = { createPollOpen = false }
        )
    }

    viewOnceViewer?.let { vo ->
        ViewOnceViewerDialog(
            message = vo,
            onOpened = { viewModel.onOpenViewOnce(vo.id) },
            onDismiss = { viewOnceViewer = null }
        )
    }

    if (encryptionOpen) {
        SecurityCodeDialog(
            name = chatTitle,
            security = if (isGroupChat) null else security,
            summary = if (isGroupChat) groupEncryptionSummary(encryptedSince != null) else encryptionSummary(chatTitle, security),
            loadCode = { key -> viewModel.securityCode(key) },
            onSetVerified = { key, verified -> viewModel.setVerified(key, verified) },
            onAccept = { key -> viewModel.acceptSecurityChange(key) },
            onDismiss = { encryptionOpen = false }
        )
    }

    if (starredOpen) {
        StarredMessagesSheet(
            items = starredAll.filter { it.chatId == chatId },
            onDismiss = { starredOpen = false },
            onPick = { starred ->
                starredOpen = false
                val index = timeline.indexOfMessage(starred.messageId)
                if (index >= 0) {
                    highlightId = starred.messageId
                    scope.launch { listState.animateScrollToItem(index) }
                } else {
                    NcToaster.show("That message is no longer loaded")
                }
            },
            onUnstar = { starred -> ServiceLocator.stars.unstar(starred.chatId, starred.messageId) }
        )
    }

    if (mediaSheetOpen) {
        ChatMediaSheet(
            messages = messages,
            onDismiss = { mediaSheetOpen = false },
            onOpenMedia = { selected ->
                mediaSheetOpen = false
                // The same full-screen pager the bubbles open, over the chat's photos and videos.
                mediaViewer = selected
            }
        )
    }

    if (searching) {
        ChatSearchOverlay(
            // Not what stands in the place of a message this phone cannot show: a search for
            // "phone" would otherwise find that sentence once for each of them.
            messages = remember(messages) { messages.filterNot { it.lockedHere } },
            onDismiss = { searching = false },
            onPick = { picked ->
                searching = false
                val index = timeline.indexOfMessage(picked.id)
                if (index >= 0) {
                    highlightId = picked.id
                    scope.launch { listState.animateScrollToItem(index) }
                }
            }
        )
    }

    if (forwardingSelection) {
        ForwardDialog(
            chats = chats,
            onDismiss = { forwardingSelection = false },
            onForward = { targets ->
                viewModel.forwardSelectedMessages(targets)
                forwardingSelection = false
            }
        )
    }

    if (bulkDeleteOpen) {
        val selectedMessages = messages.filter { it.id in selection }
        DeleteMessagesDialog(
            count = selection.size,
            canDeleteForEveryone = canDeleteAllForEveryone(selectedMessages, selection.size, isGroupChat),
            hasUnconfirmed = selectedMessages.any { it.hasUnconfirmedDelivery() },
            onDismiss = { bulkDeleteOpen = false },
            onDelete = { forEveryone ->
                bulkDeleteOpen = false
                // Each request can fail independently; do not claim the whole batch succeeded.
                viewModel.deleteSelectedMessages(forEveryone)
            }
        )
    }

    mediaViewer?.let { message ->
        val gallery = remember(messages) {
            messages.filter { !it.viewOnce && (it.kind == MessageKind.Photo || it.kind == MessageKind.Video) }
        }
        MediaViewerDialog(
            items = gallery,
            initialIndex = gallery.indexOfFirst { it.id == message.id }.coerceAtLeast(0),
            onDismiss = { mediaViewer = null }
        )
    }

    editing?.takeIf { !peerDeleted }?.let { message ->
        EditMessageDialog(
            original = message,
            onDismiss = { editing = null },
            onSave = { text ->
                viewModel.onEditMessage(message.id, text)
                editing = null
            }
        )
    }
}

/**
 * Full-screen photo / video viewer.
 *
 * Opening one photo gives you the whole chat's photos, exactly like WhatsApp: swipe sideways to
 * walk the conversation's media without closing the viewer. Photos zoom under a pinch and snap
 * back with a double tap; while a photo is zoomed the pager stops stealing horizontal drags so
 * panning works instead of flipping the page. Video keeps the real player and does not page.
 */
@Composable
private fun MediaViewerDialog(
    items: List<Message>,
    initialIndex: Int,
    onDismiss: () -> Unit
) {
    if (items.isEmpty()) return
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, items.lastIndex),
        pageCount = { items.size }
    )
    var zoomed by remember { mutableStateOf(false) }
    // Every page starts un-zoomed, and leaving the zoomed page re-enables swiping.
    LaunchedEffect(pagerState.currentPage) { zoomed = false }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF20F172A))
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !zoomed,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = NcSpace.md, vertical = 92.dp)
            ) { page ->
                val message = items[page]
                val isVideo = message.kind == MessageKind.Video
                val source = message.mediaUrl ?: message.thumbnailUrl
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            if (isVideo) {
                                Brush.linearGradient(listOf(Color(0xFF0F172A), Color(0xFF1E293B)))
                            } else {
                                Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFFD946EF)))
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isVideo && source != null -> VideoPlayer(
                            url = source,
                            modifier = Modifier.fillMaxSize()
                        )

                        source != null -> ZoomablePhoto(
                            url = source,
                            modifier = Modifier.fillMaxSize(),
                            onZoomChanged = { zoomed = it }
                        )

                        else -> Icon(
                            imageVector = if (isVideo) Icons.Rounded.PlayArrow else Icons.Rounded.Image,
                            contentDescription = null,
                            tint = Color(0xE6FFFFFF),
                            modifier = Modifier.size(44.dp)
                        )
                    }
                }
            }

            val current = items[pagerState.currentPage.coerceIn(0, items.lastIndex)]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = NcSpace.sm, vertical = NcSpace.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0x33FFFFFF))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close preview",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = NcSpace.md)
                ) {
                    Text(
                        text = current.authorName,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(TimeFormat.clock(current.timestamp))
                            append(" · ")
                            append(if (current.kind == MessageKind.Video) "Video" else "Photo")
                        },
                        color = Color(0xB3FFFFFF),
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
                if (items.size > 1) {
                    Text(
                        text = "${pagerState.currentPage + 1} / ${items.size}",
                        color = Color(0xB3FFFFFF),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/** A photo that pinches to zoom and double-taps back to fit. */
@Composable
private fun ZoomablePhoto(
    url: String,
    modifier: Modifier = Modifier,
    onZoomChanged: (Boolean) -> Unit
) {
    var scale by remember(url) { mutableStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }

    fun setScale(next: Float) {
        scale = next.coerceIn(1f, 5f)
        if (scale == 1f) offset = Offset.Zero
        onZoomChanged(scale > 1.01f)
    }

    Box(
        modifier = modifier
            .pointerInput(url) {
                detectTransformGestures { _, pan, zoom, _ ->
                    setScale(scale * zoom)
                    if (scale > 1.01f) offset += pan
                }
            }
            .pointerInput(url) {
                // A tap-only detector: `detectTransformGestures` above only consumes once the
                // finger has moved past touch slop, so a still double tap still reaches this.
                detectTapGestures(
                    onDoubleTap = { setScale(if (scale > 1.01f) 1f else 2.5f) }
                )
            }
    ) {
        AsyncImage(
            model = url,
            contentDescription = "Photo",
            // Fit, not Crop: the full picture is the point of the viewer.
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
        )
    }
}

/**
 * A real video player for the full-screen viewer.
 *
 * `VideoView` is the standard platform player, but it takes a URL and opens it itself — with no
 * `Authorization` header, on a backend whose media reads are private (`GET /media/file/<key>`
 * answers only a signed-in caller). The same is true of the voice bubble, and it is fixed the
 * same way: [MediaFiles] fetches the file through the authenticated connection and the player is
 * handed a local path. A spinner covers the download, and a clip that cannot be fetched says so
 * instead of showing a black rectangle.
 */
@Composable
private fun VideoPlayer(url: String, modifier: Modifier = Modifier) {
    var file by remember(url) { mutableStateOf(MediaFiles.existingLocal(url)) }
    var failure by remember(url) { mutableStateOf<String?>(null) }
    // A plain holder, not state: assigning during composition would recompose for nothing.
    val view = remember(url) { arrayOfNulls<VideoView>(1) }

    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(url) {
        if (file != null) return@LaunchedEffect
        MediaFiles.local(url).fold(
            onSuccess = { downloaded ->
                file = downloaded
                runCatching { com.nchat.app.data.media.MediaLifecycle.persistDownloadedFile(context, url, downloaded) }
            },
            onFailure = { error ->
                if (MediaFiles.isGone(error)) {
                    // The owner's rule of 2026-11-30: the bubble looks as it always does, and the
                    // news is a short toast at the moment of the tap. It is remembered so a second
                    // tap answers without going to the network again.
                    MissingMedia.mark(url)
                    NcToaster.show(MissingMedia.GONE_TOAST)
                    failure = "No longer available"
                } else {
                    failure = "Couldn't play this video. Close this and tap it again."
                }
            }
        )
    }

    DisposableEffect(url) {
        onDispose {
            runCatching { view[0]?.stopPlayback() }
            view[0] = null
        }
    }

    val local = file
    when {
        failure != null -> Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = failure ?: "",
                color = Color(0xE6FFFFFF),
                fontSize = 12.sp,
                lineHeight = 16.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(NcSpace.md)
            )
        }

        local == null -> Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
        }

        else -> AndroidView(
            modifier = modifier,
            factory = { ctx ->
                VideoView(ctx).apply {
                    setVideoURI(Uri.fromFile(local))
                    setOnPreparedListener { player ->
                        player.isLooping = false
                        start()
                    }
                    setOnErrorListener { _, _, _ ->
                        failure = "Couldn't play this video on this phone."
                        true
                    }
                    val controller = MediaController(ctx)
                    controller.setAnchorView(this)
                    setMediaController(controller)
                    view[0] = this
                }
            }
        )
    }
}

/** Compose-state edit sheet: prefilled body, Save disabled until something changes. */
@Composable
private fun EditMessageDialog(
    original: Message,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var draft by remember(original.id) { mutableStateOf(original.text) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            val extra = NcTheme.extra
            Column(
                modifier = Modifier
                    .padding(horizontal = NcSpace.xxl)
                    .fillMaxWidth()
                    .shadow(20.dp, RoundedCornerShape(20.dp))
                    .clip(RoundedCornerShape(20.dp))
                    .background(extra.surfaceElevated)
                    .border(1.dp, extra.glassBorder, RoundedCornerShape(20.dp))
                    .padding(NcSpace.lg)
            ) {
                Text(
                    text = "Edit message",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = extra.textPrimary
                )
                Box(
                    modifier = Modifier
                        .padding(top = NcSpace.md)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(extra.surfaceMuted)
                        .border(1.dp, extra.inputBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    BasicTextField(
                        value = draft,
                        onValueChange = { if (it.length <= 1_024) draft = it },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = extra.textPrimary),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = NcSpace.lg),
                    horizontalArrangement = Arrangement.End
                ) {
                    Text(
                        text = "Cancel",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = extra.textTertiary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                    val canSave = draft.isNotBlank() && draft.trim() != original.text.trim()
                    Text(
                        text = "Save",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (canSave) Color(0xFF7C3AED) else Color(0xFFCBD5E1),
                        modifier = Modifier
                            .padding(start = NcSpace.sm)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = canSave) { onSave(draft) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

/** Centered "unread messages" marker: where the conversation was left off. */
@Composable
private fun UnreadDivider() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(Color(0x338B5CF6))
        )
        Text(
            text = "Unread messages",
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF7C3AED),
            modifier = Modifier
                .padding(horizontal = NcSpace.sm)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0x1F8B5CF6))
                .padding(horizontal = 10.dp, vertical = 3.dp)
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(Color(0x338B5CF6))
        )
    }
}

/** Floating glass pill that returns the reader to the newest message. */
@Composable
private fun ScrollToLatestButton(onClick: () -> Unit) {
    val extra = NcTheme.extra
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(42.dp)
            .shadow(6.dp, CircleShape)
            .clip(CircleShape)
            .background(extra.surfaceElevated)
            .border(1.dp, extra.glassBorder, CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = "Jump to latest",
            tint = extra.accentText,
            modifier = Modifier.size(22.dp)
        )
    }
}

/** Prompt shown in a conversation that has no messages yet. */
@Composable
private fun EmptyConversation(title: String, modifier: Modifier = Modifier) {
    val extra = NcTheme.extra
    Column(
        modifier = modifier.padding(horizontal = NcSpace.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(extra.brandGradient)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.ChatBubble,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(30.dp)
            )
        }
        Text(
            text = "Start the conversation",
            color = extra.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = NcSpace.md)
        )
        Text(
            text = "Say hello to $title",
            color = extra.textTertiary,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

/**
 * `GroupMessageActions` delete confirmation: pick "Delete for Everyone" (own message,
 * under an hour), "Delete for Me", or back out.
 */
@Composable
private fun DeleteMessageDialog(
    canDeleteForEveryone: Boolean,
    deliveryUnconfirmed: Boolean,
    onDismiss: () -> Unit,
    onDeleteForEveryone: () -> Unit,
    onDeleteForMe: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
            val extra = NcTheme.extra
            Column(
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .fillMaxWidth()
                    .shadow(16.dp, RoundedCornerShape(20.dp))
                    .clip(RoundedCornerShape(20.dp))
                    .background(extra.surfaceElevated)
                    .border(1.dp, extra.glassBorder, RoundedCornerShape(20.dp))
                    .padding(NcSpace.lg),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(extra.dangerSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = null,
                        tint = extra.dangerText,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Text(
                    text = "Delete Message?",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = NcTheme.extra.textSecondary,
                    modifier = Modifier.padding(top = NcSpace.md)
                )
                Text(
                    text = when {
                        deliveryUnconfirmed -> "Removing this message stops local retries. It may already have been sent and could reappear."
                        canDeleteForEveryone -> "Choose how you want to delete this message"
                        else -> "This message will be deleted for you only"
                    },
                    fontSize = 13.sp,
                    color = NcTheme.extra.textTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = NcSpace.xs, bottom = NcSpace.lg)
                )

                if (canDeleteForEveryone) {
                    DialogButton(
                        label = "Delete for Everyone",
                        background = Color(0xFFEF4444),
                        contentColor = Color.White,
                        onClick = onDeleteForEveryone
                    )
                }
                DialogButton(
                    label = if (deliveryUnconfirmed) "Remove Locally" else "Delete for Me",
                    background = Color.Transparent,
                    contentColor = Color(0xFFDC2626),
                    border = Color(0xFFFECACA),
                    onClick = onDeleteForMe
                )
                DialogButton(
                    label = "Cancel",
                    background = Color.Transparent,
                    contentColor = NcTheme.extra.textSecondary,
                    border = Color(0xFFE2E8F0),
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
private fun DialogButton(
    label: String,
    background: Color,
    contentColor: Color,
    border: Color? = null,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = NcSpace.sm)
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .then(
                if (border != null) Modifier.border(1.dp, border, RoundedCornerShape(12.dp)) else Modifier
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, color = contentColor, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ConversationHeader(
    chatTitle: String,
    chat: Chat?,
    groupMemberCount: Int?,
    peerDeleted: Boolean,
    lastSeenAt: Long?,
    typingMember: String?,
    onBack: () -> Unit,
    onStartCall: (video: Boolean) -> Unit,
    onOpenProfile: () -> Unit,
    onOptions: () -> Unit = {},
    /** The device has no internet right now — see `NetworkMonitor`. */
    offline: Boolean = false
) {
    val isActivity = !peerDeleted && !offline && (typingMember != null || chat?.isTyping == true)
    val status = when {
        peerDeleted -> ""
        // No radio: nothing on screen is live, and saying "online" would be a guess from
        // whatever the last refresh said. WhatsApp says this same thing in the header.
        offline -> "waiting for network"
        typingMember != null -> "$typingMember typing…"
        chat?.isTyping == true -> "typing…"
        chat?.isGroup == true -> groupMemberCount?.let { "$it members · tap for info" } ?: "group chat"
        chat?.isOnline == true -> "online"
        lastSeenAt != null && lastSeenAt > 0 -> TimeFormat.lastSeen(lastSeenAt)
        else -> ""
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.linearGradient(NcTheme.extra.brandGradient))
            .shadow(8.dp)
            .statusBarsPadding()
            .padding(horizontal = NcSpace.md, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NcSpace.md)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.ArrowBack,
                contentDescription = "Back",
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }

        Row(
            modifier = Modifier
                // `weight` is what keeps video/voice/search on screen: without it a long name
                // pushed the action buttons out of the window instead of truncating the title.
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .then(if (peerDeleted) Modifier else Modifier.clickable(onClick = onOpenProfile))
                .padding(end = NcSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
        ) {
        NcAvatar(
            name = chatTitle,
            emoji = if (peerDeleted) null else chat?.avatarEmoji,
            imageUrl = if (peerDeleted) null else chat?.avatarUrl,
            size = 40.dp,
            onGradient = true
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = chatTitle,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (status.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = status,
                    color = if (isActivity) Color(0xFF86EFAC) else Color(0xCCFFFFFF),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f, fill = false).basicMarquee(iterations = Int.MAX_VALUE)
                )
                if (isActivity) {
                    NcTypingDots(
                        color = Color(0xFF86EFAC),
                        dotSize = 4.dp,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }
        }
        }

        /*
         * Three actions, not four. Search used to sit here as well, and the four together —
         * at 36 dp each, on a 360 dp phone — left the title about 90 dp: "NChat friends" was
         * cut to "NC...". Search is in the ⋮ sheet now, where it costs nothing until it is
         * wanted, which is where WhatsApp keeps it too.
         */
        if (!peerDeleted) {
            HeaderAction(Icons.Rounded.Videocam, "Video call", onClick = { onStartCall(true) })
            HeaderAction(Icons.Rounded.Call, "Voice call", onClick = { onStartCall(false) })
        }
        HeaderAction(Icons.Rounded.MoreVert, "More options", onClick = onOptions)
    }
}

/**
 * The header while messages are ticked: count on the left, actions on the right.
 *
 * Everything the bulk actions need is here — forward, copy, delete, select-all — so selection
 * mode never needs a menu of its own.
 */
@Composable
private fun SelectionHeader(
    count: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onForward: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.linearGradient(NcTheme.extra.brandGradient))
            .shadow(8.dp)
            .statusBarsPadding()
            .padding(horizontal = NcSpace.sm, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Cancel selection",
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = if (count == 1) "1 selected" else "$count selected",
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp)
        )
        if (count > 0) {
            HeaderAction(Icons.Rounded.Forward, "Forward", onClick = onForward)
            HeaderAction(Icons.Rounded.ContentCopy, "Copy", onClick = onCopy)
        }
        HeaderAction(Icons.Rounded.SelectAll, "Select all", onClick = onSelectAll)
        HeaderAction(Icons.Rounded.Delete, "Delete", onClick = onDelete)
    }
}

/**
 * The one-line banner for the chat's pinned message.
 *
 * Tapping it jumps to the message; the ✕ unpins. The body is formatted the same way the bubble is,
 * so a pinned `*bold*` line does not suddenly show its asterisks.
 */
@Composable
private fun PinnedBanner(message: Message, onOpen: () -> Unit, onClose: () -> Unit) {
    val extra = NcTheme.extra
    val body = remember(message.text) {
        val text = message.text.ifBlank { message.snippet() }
        chatFormatted(text)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(extra.accentSurface)
            .clickable(onClick = onOpen)
            .padding(start = NcSpace.md, end = NcSpace.sm, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(30.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Pinned message",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = body,
                color = extra.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Unpin message",
                tint = extra.textTertiary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * "Message info" — what we actually know about one message.
 *
 * The worker keeps no per-recipient read table, so a truthful sheet shows the message's own
 * delivery state rather than inventing a "read by 3 of 5" list: sender, chat, kind, the exact
 * time, the tick state, and the flags (edited / forwarded / starred / pinned) that are real.
 */
@Composable
private fun MessageInfoDialog(
    message: Message,
    chatTitle: String,
    isStarred: Boolean,
    isPinned: Boolean,
    onDismiss: () -> Unit
) {
    val extra = NcTheme.extra
    // The date is written here, but the clock is the app's one clock: 12- or 24-hour exactly as
    // the phone is set, and in the phone's own timezone (see TimeFormat).
    val stamp = remember(message.timestamp, TimeFormat.use24Hour) {
        java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.getDefault())
            .format(java.util.Date(message.timestamp)) + ", " + TimeFormat.clock(message.timestamp)
    }
    val status = when {
        message.failed -> "Not sent"
        message.state == DeliveryState.Read -> "Read"
        message.state == DeliveryState.Delivered -> "Delivered"
        message.state == DeliveryState.Sent -> "Sent"
        else -> "Sending"
    }
    val kindLabel = when (message.kind) {
        MessageKind.Text -> "Text message"
        MessageKind.Photo -> if (message.viewOnce) "View-once photo" else "Photo"
        MessageKind.Video -> if (message.viewOnce) "View-once video" else "Video"
        MessageKind.Voice -> "Voice message"
        MessageKind.Document -> "Document"
        MessageKind.Location -> "Location"
        MessageKind.Poll -> "Poll"
    }
    val flags = buildList {
        if (message.isEdited) add("Edited")
        if (message.forwarded) add("Forwarded")
        if (isStarred) add("Starred")
        if (isPinned) add("Pinned")
        if (!message.expiresAt.isNullOrBlank()) add("Disappearing")
        if (message.viewOnce) add(if (message.viewedAt != null) "Opened view-once" else "View once")
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(extra.surfaceElevated)
                .border(1.dp, extra.glassBorder, RoundedCornerShape(20.dp))
                .padding(NcSpace.lg)
        ) {
            Text(
                text = "Message info",
                color = extra.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(12.dp))
            InfoRow("From", if (message.isMine) "You" else message.authorName)
            InfoRow("Chat", chatTitle)
            InfoRow("Type", kindLabel)
            InfoRow("Sent", stamp)
            InfoRow("Status", status)
            InfoRow(
                "Security",
                when {
                    message.encrypted -> "End-to-end encrypted"
                    message.unreadable -> "End-to-end encrypted, can't be opened on this phone"
                    else -> "Not end-to-end encrypted"
                }
            )
            if (flags.isNotEmpty()) InfoRow("Flags", flags.joinToString(" · "))
            if (message.text.isNotBlank()) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = extra.divider,
                    modifier = Modifier.padding(vertical = 10.dp)
                )
                Text(
                    text = chatFormatted(message.text),
                    color = extra.textSecondary,
                    fontSize = 13.sp,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "Close",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(top = 14.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = NcTheme.extra.textTertiary,
            fontSize = 12.sp,
            modifier = Modifier.width(64.dp)
        )
        Text(
            text = value,
            color = NcTheme.extra.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
    }
}

/** "Delete for me" or "delete for everyone" for a multi-selection. */
@Composable
private fun DeleteMessagesDialog(
    count: Int,
    canDeleteForEveryone: Boolean,
    hasUnconfirmed: Boolean,
    onDismiss: () -> Unit,
    onDelete: (forEveryone: Boolean) -> Unit
) {
    val extra = NcTheme.extra
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(extra.surfaceElevated)
                .border(1.dp, extra.glassBorder, RoundedCornerShape(20.dp))
                .padding(vertical = NcSpace.lg),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (count == 1) "Delete message?" else "Delete $count messages?",
                color = extra.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = when {
                    hasUnconfirmed -> "Unconfirmed messages may already have been sent and could reappear after local removal."
                    canDeleteForEveryone -> "Delete for everyone also removes them from the other side."
                    else -> "Delete for everyone isn't available for all selected messages."
                },
                color = extra.textTertiary,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = NcSpace.lg, vertical = 6.dp)
            )
            DialogChoice(if (hasUnconfirmed) "Delete for me / remove locally" else "Delete for me") { onDelete(false) }
            if (canDeleteForEveryone) {
                DialogChoice("Delete for everyone", destructive = true) { onDelete(true) }
            }
            DialogChoice("Cancel") { onDismiss() }
        }
    }
}

@Composable
private fun DialogChoice(label: String, destructive: Boolean = false, onClick: () -> Unit) {
    Text(
        text = label,
        color = if (destructive) Color(0xFFDC2626) else NcTheme.extra.textPrimary,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = NcSpace.lg, vertical = 13.dp)
    )
}

@Composable
private fun HeaderAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit = {}
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * What replaces the composer while a contact is blocked.
 *
 * The messages above stay exactly where they were — nothing is deleted when you block, so
 * unblocking drops you back into the same conversation at the same message (WhatsApp,
 * Telegram and Messenger all behave this way). New messages from them are held back by
 * [com.nchat.app.data.repository.RemoteChatRepository] and reappear on the next load.
 */
@Composable
private fun DeletedAccountBar() {
    Text(
        text = "This account was deleted",
        color = NcTheme.extra.textSecondary,
        fontSize = 13.sp,
        modifier = Modifier.fillMaxWidth().background(NcTheme.extra.surfaceElevated)
            .padding(horizontal = NcSpace.lg, vertical = NcSpace.md)
    )
}

@Composable
private fun BlockedComposerBar(name: String, onUnblock: () -> Unit) {
    val extra = NcTheme.extra
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(extra.surfaceElevated)
            .padding(horizontal = NcSpace.lg, vertical = NcSpace.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NcSpace.md)
    ) {
        Icon(
            imageVector = Icons.Rounded.Block,
            contentDescription = null,
            tint = extra.textTertiary,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "You blocked $name",
                color = extra.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Your chat and history are kept. Unblock to continue.",
                color = extra.textTertiary,
                fontSize = 11.sp
            )
        }
        Text(
            text = "Unblock",
            color = extra.accentText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(extra.accentSurface)
                .clickable(onClick = onUnblock)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun ComposerBar(
    textFlow: StateFlow<String>,
    replyTo: Message?,
    /** A status being answered: its quote strip sits above the input. */
    statusQuote: StatusQuote? = null,
    onCancelStatusQuote: () -> Unit = {},
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onCancelReply: () -> Unit,
    onSendAttachment: (MessageKind, viewOnce: Boolean) -> Unit,
    /**
     * @param waveform the recorded amplitude as a JSON array (`VoiceWaveform`), stored in
     *   `thumbnail_url` so the bubble — here and on the web — draws the real shape of the clip.
     */
    onSendVoice: (
        bytes: ByteArray,
        mimeType: String,
        fileName: String,
        durationLabel: String,
        waveform: String?
    ) -> Unit,
    /**
     * Live "recording a voice message" state for the other side
     * (`POST /messages/recording` / `POST /groups/:id/recording`).
     *
     * The repository has had `setRecording` all along and the incoming `recording` events were
     * already rendered — but nothing ever *sent* them, so a peer never saw the mic indicator.
     */
    onRecordingChange: (Boolean) -> Unit = {},
    /** Names that can be completed after an `@`, from the group roster. */
    mentionNames: List<String> = emptyList(),
    /** Opens the system camera; what it returns is previewed before it is sent. */
    onTakePhoto: () -> Unit = {},
    /** Resolves a position and sends it as a `location` message. */
    onShareLocation: () -> Unit = {},
    /** Opens the Create Poll modal. */
    onCreatePoll: () -> Unit = {},
    /** Where the caller measures it: the jump-to-latest button sits above this height. */
    modifier: Modifier = Modifier
) {
    // Collected here, not in the screen: typing then only recomposes the composer.
    val text by textFlow.collectAsStateWithLifecycle()
    val appContext = LocalContext.current.applicationContext
    val recorder = remember { VoiceRecorder(appContext) }
    // ComposerBar is its own composable: it asks for the microphone through the shared gate.
    val permissionRequester = com.nchat.app.core.permission.rememberPermissionRequester()
    DisposableEffect(Unit) {
        onDispose {
            recorder.cancel()
            onRecordingChange(false)
        }
    }
    var mediaOpen by remember { mutableStateOf(false) }
    // The emoji panel: a quick insert, so it sits above the composer rather than replacing it.
    var emojiOpen by remember { mutableStateOf(false) }
    var voicePhase by remember { mutableStateOf<VoicePhase?>(null) }
    var elapsedMs by remember { mutableStateOf(0L) }
    var cancelProgress by remember { mutableStateOf(0f) }
    var lockProgress by remember { mutableStateOf(0f) }
    val bars = remember { mutableStateListOf<Float>() }
    /** Raw `MediaRecorder` amplitudes, one per tick — the waveform the bubble is drawn from. */
    val clipSamples = remember { mutableListOf<Int>() }
    /** Loudest sample so far, so the live bars are scaled to this clip and not to the device. */
    var clipPeak by remember { mutableStateOf(0) }

    val density = LocalDensity.current
    val lockThreshold = with(density) { 56.dp.toPx() }
    val cancelThreshold = with(density) { 96.dp.toPx() }
    val minVoiceMs = 1000L

    fun discardVoice() {
        recorder.cancel()
        voicePhase = null
        elapsedMs = 0L
        cancelProgress = 0f
        lockProgress = 0f
        bars.clear()
        clipSamples.clear()
        clipPeak = 0
        onRecordingChange(false)
    }

    fun sendVoice() {
        val clip = recorder.stop()
        val duration = if (elapsedMs > 0L) elapsedMs else 0L
        // Sampled before `discardVoice()` wipes them.
        val waveform = VoiceWaveform.json(clipSamples.toList())
        discardVoice()
        if (clip == null) {
            NcToaster.show("Couldn't record — check the microphone and try again")
            return
        }
        // Never send 0:00: the label is what the other side shows, and a held-but-instant tap
        // is already filtered above by `minVoiceMs`.
        val label = formatVoiceDuration(duration.coerceAtLeast(1_000L))
        onSendVoice(clip.bytes, clip.mimeType, clip.fileName, label, waveform)
    }

    // Tell the other side the moment the recorder is live, and only then.
    LaunchedEffect(voicePhase) {
        val phase = voicePhase
        onRecordingChange(phase != null && phase != VoicePhase.Paused)
    }

    // Tick the timer and grow the waveform only while the recorder is live.
    LaunchedEffect(voicePhase) {
        val phase = voicePhase
        if (phase == null || phase == VoicePhase.Paused) return@LaunchedEffect
        while (true) {
            delay(100)
            elapsedMs += 100
            /*
             * `getMaxAmplitude()` is the loudest sample since the previous read, so one read per
             * tick is one real amplitude. The strip used to draw `Random.nextFloat()` — a
             * decorative animation that had nothing to do with what was being said, and nothing
             * to do with the waveform the other side saw, because there was none.
             */
            val amplitude = recorder.peakAmplitude()
            clipSamples.add(amplitude)
            if (amplitude > clipPeak) clipPeak = amplitude
            val level = if (clipPeak > 0) {
                (amplitude.toFloat() / clipPeak).coerceIn(0.08f, 1f)
            } else {
                0.08f
            }
            bars.add(level)
            if (bars.size > 20) bars.removeAt(0)
        }
    }

    /*
     * @mentions in the composer.
     *
     * The trailing word is inspected after every keystroke: `@ali` opens a short list of matching
     * members and tapping one rewrites that word to `@<Name> `. Nothing is inserted that the user
     * did not ask for, so a plain `@` followed by a space stays exactly that.
     */
    val mentionQuery = remember(text) {
        val match = Regex("(?:^|\\s)@([^@\\s]{0,30})$").find(text) ?: return@remember null
        match.groupValues[1]
    }
    val mentionSuggestions = remember(mentionQuery, mentionNames) {
        if (mentionQuery == null) emptyList()
        else mentionNames
            .filter { it.contains(mentionQuery, ignoreCase = true) }
            .take(6)
    }
    fun applyMention(name: String) {
        val query = mentionQuery ?: return
        val cut = text.length - query.length - 1
        onTextChange(text.substring(0, cut.coerceAtLeast(0)) + "@" + name + " ")
    }

    val rotation by animateFloatAsState(
        targetValue = if (mediaOpen) 45f else 0f,
        animationSpec = tween(220),
        label = "plusRotation"
    )
    val hasText = text.isNotBlank()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(horizontal = NcSpace.md, vertical = NcSpace.md),
        verticalArrangement = Arrangement.spacedBy(NcSpace.sm)
    ) {
        AnimatedVisibility(
            visible = mediaOpen,
            enter = fadeIn(tween(120)) + slideInVertically(tween(220)) { it / 2 },
            exit = fadeOut(tween(120))
        ) {
            MediaPopup(
                onPick = { kind ->
                    mediaOpen = false
                    onSendAttachment(kind, false)
                },
                onCamera = {
                    mediaOpen = false
                    onTakePhoto()
                },
                onLocation = {
                    mediaOpen = false
                    onShareLocation()
                },
                onPoll = {
                    mediaOpen = false
                    onCreatePoll()
                }
            )
        }

        AnimatedVisibility(
            visible = emojiOpen,
            enter = fadeIn(tween(140)) + slideInVertically(tween(200)) { it / 3 },
            exit = fadeOut(tween(110))
        ) {
            EmojiPickerPanel(
                // Appended to the composer: a String-backed field has no cursor to insert at,
                // and the panel is opened to add something to the end of a thought anyway.
                onPick = { emoji -> onTextChange(text + emoji) },
                modifier = Modifier.padding(bottom = NcSpace.xs)
            )
        }

        AnimatedVisibility(
            visible = mentionSuggestions.isNotEmpty(),
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(100))
        ) {
            MentionSuggestions(names = mentionSuggestions, onPick = ::applyMention)
        }

        AnimatedVisibility(
            visible = replyTo != null,
            enter = fadeIn(tween(120)) + slideInVertically(tween(200)) { it / 3 },
            exit = fadeOut(tween(120))
        ) {
            replyTo?.let { quoted -> ReplyComposerStrip(quoted = quoted, onCancel = onCancelReply) }
        }

        // The pending status quote — its own strip, never stacked with a message quote
        // (quoting a message clears it in the view model).
        AnimatedVisibility(
            visible = statusQuote != null && replyTo == null,
            enter = fadeIn(tween(120)) + slideInVertically(tween(200)) { it / 3 },
            exit = fadeOut(tween(120))
        ) {
            statusQuote?.let { quote ->
                StatusComposerStrip(quote = quote, onCancel = onCancelStatusQuote)
            }
        }

        // What the caret and the placeholder share. The two used to be styled separately: the
        // field was bodyMedium (14sp / 20sp line height) while the placeholder fell back to
        // LocalTextStyle — bodyLarge, whose 21sp line height survives copy(fontSize = 14.sp) —
        // and carried 8dp of its own vertical padding. Two line boxes, one caret: the capital T
        // of "Type a message..." sat ~9dp below the caret before anything was typed. One style,
        // used by both, is the fix; nothing is nudged into place.
        val composerTextStyle = MaterialTheme.typography.bodyMedium.copy(
            color = Color.White,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            platformStyle = PlatformTextStyle(includeFontPadding = false)
        )
        Box(modifier = Modifier.fillMaxWidth()) {
        // The input row stays composed even while recording: the mic button owns the
        // drag gesture, and a node that leaves composition would drop the pointer.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (voicePhase != null) 0f else 1f)
                .shadow(6.dp, RoundedCornerShape(28.dp))
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.linearGradient(NcTheme.extra.composerGradient))
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0x26FFFFFF))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(24.dp))
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0x33FFFFFF))
                        .rotate(rotation)
                        .clickable {
                            mediaOpen = !mediaOpen
                            if (mediaOpen) emojiOpen = false
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (mediaOpen) Icons.Rounded.Close else Icons.Rounded.Add,
                        contentDescription = "Attach",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }

                BasicTextField(
                    value = text,
                    onValueChange = onTextChange,
                    modifier = Modifier.weight(1f),
                    textStyle = composerTextStyle,
                    cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    maxLines = 4,
                    // The placeholder is drawn by the field itself, in the field's own line
                    // box: it moves with the caret when the field grows to a second line, and
                    // it cannot drift because there is only one text style left to drift from.
                    decorationBox = { innerTextField ->
                        if (text.isEmpty()) {
                            Text(
                                text = "Type a message...",
                                style = composerTextStyle.copy(color = Color(0x99FFFFFF))
                            )
                        }
                        innerTextField()
                    }
                )

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (emojiOpen) Color(0x4DFFFFFF) else Color.Transparent)
                        .clickable {
                            emojiOpen = !emojiOpen
                            // One panel at a time: the attach sheet would cover the emoji grid.
                            if (emojiOpen) mediaOpen = false
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mood,
                        contentDescription = if (emojiOpen) "Hide emoji" else "Emoji",
                        tint = Color.White,
                        modifier = Modifier.size(21.dp)
                    )
                }

                AnimatedContent(
                    targetState = hasText,
                    transitionSpec = {
                        (scaleIn(tween(150), initialScale = 0.7f) + fadeIn(tween(150))) togetherWith
                            (scaleOut(tween(120), targetScale = 0.7f) + fadeOut(tween(120)))
                    },
                    label = "sendButton"
                ) { showSend ->
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (showSend) Color.White else Color(0x33FFFFFF))
                            .then(
                                if (!showSend) {
                                    Modifier.pointerInput(Unit) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false)
                                            val startX = down.position.x
                                            val startY = down.position.y
                                            elapsedMs = 0L
                                            bars.clear()
                                            clipSamples.clear()
                                            clipPeak = 0
                                            cancelProgress = 0f
                                            lockProgress = 0f
                                            val granted = ContextCompat.checkSelfPermission(
                                                appContext,
                                                Manifest.permission.RECORD_AUDIO
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (!granted) {
                                                // First hold asks the system; a refusal-for-good
                                                // gets the Settings dialog. Either way: hold again.
                                                permissionRequester(
                                                    Manifest.permission.RECORD_AUDIO,
                                                    "Microphone",
                                                    "record voice messages"
                                                ) { }
                                                return@awaitEachGesture
                                            }
                                            if (!recorder.start()) {
                                                NcToaster.show("Microphone unavailable")
                                                return@awaitEachGesture
                                            }
                                            voicePhase = VoicePhase.Holding
                                            var locked = false
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val change = event.changes.firstOrNull { it.id == down.id }
                                                    ?: break
                                                if (!change.pressed) break
                                                if (!locked) {
                                                    val lift = startY - change.position.y
                                                    val slideLeft = startX - change.position.x
                                                    lockProgress = (lift / lockThreshold)
                                                        .coerceIn(0f, 1f)
                                                    cancelProgress = (slideLeft / cancelThreshold)
                                                        .coerceIn(0f, 1f)
                                                    if (lift >= lockThreshold) {
                                                        locked = true
                                                        lockProgress = 0f
                                                        cancelProgress = 0f
                                                        voicePhase = VoicePhase.Locked
                                                    }
                                                }
                                                change.consume()
                                            }
                                            if (!locked) {
                                                val cancelled = cancelProgress >= 0.9f
                                                val tooShort = elapsedMs < minVoiceMs
                                                when {
                                                    !cancelled && !tooShort -> sendVoice()
                                                    tooShort && !cancelled -> {
                                                        // A tap (or a very short hold) is almost always an
                                                        // accident; say so instead of swallowing it, which
                                                        // is what made the mic feel broken.
                                                        discardVoice()
                                                        NcToaster.show("Hold the mic to record, slide up to lock")
                                                    }
                                                    else -> discardVoice()
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    Modifier
                                }
                            )
                            .clickable(enabled = showSend, onClick = onSend),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (showSend) Icons.Rounded.Send else Icons.Rounded.Mic,
                            contentDescription = if (showSend) {
                                "Send message"
                            } else {
                                "Hold to record, slide up to lock, slide left to cancel"
                            },
                            tint = if (showSend) NcTheme.extra.typing else Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

            voicePhase?.let { phase ->
                VoiceRecordingStrip(
                    state = VoiceUiState(
                        phase = phase,
                        durationMs = elapsedMs,
                        waveform = bars,
                        cancelProgress = cancelProgress,
                        lockProgress = lockProgress
                    ),
                    onDelete = { discardVoice() },
                    // A real pause: the recorder stops capturing (the strip's timer already
                    // only counts live time), and the phase only changes when it agrees.
                    onTogglePause = {
                        if (phase == VoicePhase.Paused) {
                            if (recorder.resume()) voicePhase = VoicePhase.Locked
                        } else if (recorder.pause()) {
                            voicePhase = VoicePhase.Paused
                        }
                    },
                    onSend = { sendVoice() }
                )
            }
        }
    }
}

/**
 * The strip above the composer while a status is being answered: who posted it and
 * what kind of update it is. The message keeps only the reference — the card in the
 * chat (and this one) name the kind, never the content itself.
 */
@Composable
private fun StatusComposerStrip(quote: StatusQuote, onCancel: () -> Unit) {
    val extra = NcTheme.extra
    val kind = when (quote.type) {
        "image", "photo" -> "Photo status"
        "video" -> "Video status"
        else -> "Text status"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(extra.surfaceElevated)
            .border(1.dp, extra.glassBorder, RoundedCornerShape(16.dp))
            .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(30.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Brush.verticalGradient(NcTheme.extra.brandGradient))
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Replying to ${quote.authorName}'s status",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = NcTheme.extra.typing
            )
            Text(
                text = kind,
                fontSize = 12.sp,
                color = extra.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable(onClick = onCancel),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Cancel status reply",
                tint = extra.textMuted,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/** Quote strip above the input while replying, mirroring the reference reply preview. */
@Composable
private fun ReplyComposerStrip(quoted: Message, onCancel: () -> Unit) {
    val extra = NcTheme.extra
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(extra.surfaceElevated)
            .border(1.dp, extra.glassBorder, RoundedCornerShape(16.dp))
            .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(30.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Brush.verticalGradient(NcTheme.extra.brandGradient))
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Replying to ${quoted.authorName}",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = NcTheme.extra.typing
            )
            Text(
                // A voice note, a photo, a document: the strip says what is being quoted
                // instead of showing an empty line for anything that is not plain text.
                text = quoted.snippet(),
                fontSize = 12.sp,
                color = extra.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable(onClick = onCancel),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Cancel reply",
                tint = extra.textMuted,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/** `chat-media-popup` from the reference: Photos / Videos / Files above the input. */
/** The small list of members that appears while an `@name` is being typed. */
@Composable
private fun MentionSuggestions(names: List<String>, onPick: (String) -> Unit) {
    val extra = NcTheme.extra
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(extra.surfaceElevated)
            .border(1.dp, extra.glassBorder, RoundedCornerShape(14.dp))
            .padding(vertical = 4.dp)
    ) {
        names.forEach { name ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPick(name) }
                    .padding(horizontal = NcSpace.md, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NcAvatar(name = name, size = 22.dp)
                Text(
                    text = name,
                    color = NcTheme.extra.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MediaPopup(
    onPick: (MessageKind) -> Unit,
    onCamera: () -> Unit = {},
    onLocation: () -> Unit = {},
    onPoll: () -> Unit = {}
) {
    val extra = NcTheme.extra
    /*
     * A grid of six, not a ladder of six.
     *
     * The old panel was one 206 dp column of full-width rows with a view-once switch on top: it
     * was taller than the keyboard it replaced and the switch armed a future action nobody could
     * see. Six tiles in two rows fit under the thumb, and view-once now lives on the photo it
     * applies to (see [MediaPreviewScreen]).
     */
    val tiles = listOf(
        MediaTile("Camera", Icons.Rounded.PhotoCamera, Color(0xFF0EA5E9), Color(0xFF0369A1)) to onCamera,
        MediaTile("Photos", Icons.Rounded.Image, Color(0xFFA855F7), Color(0xFF7E22CE)) to {
            onPick(MessageKind.Photo)
        },
        MediaTile("Videos", Icons.Rounded.Videocam, Color(0xFFEC4899), Color(0xFFBE185D)) to {
            onPick(MessageKind.Video)
        },
        MediaTile("Poll", Icons.Rounded.Poll, Color(0xFF8B5CF6), Color(0xFF6D28D9)) to onPoll,
        MediaTile("Files", Icons.Rounded.Description, Color(0xFF3B82F6), Color(0xFF1D4ED8)) to {
            onPick(MessageKind.Document)
        },
        MediaTile("Location", Icons.Rounded.LocationOn, Color(0xFF10B981), Color(0xFF047857)) to onLocation
    )
    Column(
        modifier = Modifier
            .width(292.dp)
            .shadow(14.dp, RoundedCornerShape(20.dp))
            .clip(RoundedCornerShape(20.dp))
            .background(extra.surfaceElevated)
            .border(1.dp, extra.glassBorder, RoundedCornerShape(20.dp))
            .padding(horizontal = 8.dp, vertical = 10.dp)
    ) {
        tiles.chunked(3).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth()) {
                row.forEach { (tile, action) ->
                    MediaTileButton(tile = tile, modifier = Modifier.weight(1f), onClick = action)
                }
            }
        }
    }
}

/** One cell of the attachment grid: a coloured square and its word. */
private data class MediaTile(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val tint: Color,
    val deep: Color
)

@Composable
private fun MediaTileButton(tile: MediaTile, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val extra = NcTheme.extra
    val interaction = rememberPressSource()
    Column(
        modifier = modifier
            .pressFeedback(interaction)
            .clip(RoundedCornerShape(16.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(Brush.linearGradient(listOf(tile.tint, tile.deep))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = tile.icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
        Text(
            text = tile.label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = extra.textSecondary,
            maxLines = 1
        )
    }
}

/**
 * A file the picker returned, waiting for Send.
 *
 * [allowViewOnce] is decided where the chat is known: view-once is a 1:1 photo/video feature and
 * a group has no switch to offer.
 */
private data class PendingMedia(
    val uri: Uri,
    val kind: MessageKind,
    val allowViewOnce: Boolean
)

/** Which call surface the header buttons open. */
private enum class CallKind { Audio, Video }

// The rows of a conversation — `TimelineItem`, `buildTimeline` — are in ConversationTimeline.kt,
// apart from this screen so that they can be tested without a phone.
