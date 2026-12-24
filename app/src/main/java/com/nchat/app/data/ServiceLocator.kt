package com.nchat.app.data

import android.content.Context
import android.os.SystemClock
import coil.ImageLoader
import com.nchat.app.BuildConfig
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import androidx.core.graphics.drawable.toBitmap
import coil.request.SuccessResult
import coil.request.ImageRequest
import android.graphics.Bitmap
import com.nchat.app.data.backup.ChatBackup
import com.nchat.app.data.local.ArchivedStore
import com.nchat.app.data.local.BlockedContactsStore
import com.nchat.app.data.local.DraftStore
import com.nchat.app.core.media.ChatSounds
import com.nchat.app.data.local.SoundSettings
import com.nchat.app.data.local.WallpaperStore
import com.nchat.app.core.network.NetworkMonitor
import com.nchat.app.data.local.ChatListCache
import com.nchat.app.data.local.FriendGraphCache
import com.nchat.app.data.local.GroupListCache
import com.nchat.app.data.local.MessageStore
import com.nchat.app.data.local.OutboxStore
import com.nchat.app.data.local.LocalState
import com.nchat.app.data.local.PinnedMessageStore
import com.nchat.app.data.local.StarredStore
import com.nchat.app.data.local.VoiceClipStore
import com.nchat.app.data.notifications.NcNotifications
import com.nchat.app.data.push.BackgroundSyncService
import com.nchat.app.data.push.BatteryExemption
import com.nchat.app.data.model.CallState
import com.nchat.app.data.model.UserProfile
import com.nchat.app.feature.chats.announcesSecurityChange
import com.nchat.app.feature.chats.securityNotification
import com.nchat.app.data.repository.AuthRepository
import com.nchat.app.data.repository.CallRepository
import com.nchat.app.data.repository.ChatRepository
import com.nchat.app.data.repository.FriendRepository
import com.nchat.app.data.repository.PreferencesRepository
import com.nchat.app.data.repository.ProfileRepository
import com.nchat.app.data.repository.RemoteAuthRepository
import com.nchat.app.data.repository.RemoteCallRepository
import com.nchat.app.data.repository.RemoteChatRepository
import com.nchat.app.data.repository.RemoteFriendRepository
import com.nchat.app.data.repository.RemotePreferencesRepository
import com.nchat.app.data.repository.RemoteProfileRepository
import com.nchat.app.data.repository.RemoteStatusRepository
import com.nchat.app.data.repository.AccountOnPhone
import com.nchat.app.data.repository.RestoreOffer
import com.nchat.app.data.repository.StatusRepository
import com.nchat.app.network.ApiClient
import com.nchat.app.network.ApiException
import com.nchat.app.network.ApiKeyDirectory
import com.nchat.app.network.EndToEnd
import com.nchat.app.network.LocalSeal
import com.nchat.app.network.PeerSecurity
import com.nchat.app.network.PrefsKeyring
import com.nchat.app.network.SecurePrefs
import com.nchat.app.network.fetchPeerBundle
import com.nchat.app.network.RealtimeEvent
import com.nchat.app.network.ConnectionState
import com.nchat.app.network.MediaFiles
import com.nchat.app.network.MediaImages
import com.nchat.app.network.NChatApi
import com.nchat.app.network.NChatSocket
import com.nchat.app.network.TokenStore
import com.nchat.app.core.util.CrashLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/**
 * Composition root.
 *
 * NChat is a thin client: every repository below reads from the backend, so the app has one
 * source of truth and no demo data to drift out of sync with it.
 *
 * The backend address is fixed at build time (`BuildConfig.NCHAT_API_BASE`, filled by Gradle
 * from `nchat.properties` / `NCHAT_API_BASE`) and never editable at runtime — the same
 * "one address, injected by the build" rule the reference web app follows with
 * `VITE_API_URL`. There is no in-app server switcher.
 */
object ServiceLocator {

    private var appContext: Context? = null

    /**
     * Background work that must never take the process down: a socket that fails to open, a
     * heartbeat, a cache write. Without this handler one throwing coroutine is an
     * "NChat keeps stopping" with no trace.
     */
    private val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, error ->
            CrashLog.note("background coroutine failed", error)
        }
    )

    /** Called once from [com.nchat.app.MainActivity] before the UI reads anything. */
    fun init(context: Context) {
        appContext = context.applicationContext
        /*
         * Voice playback downloads its clip first (see `MediaFiles`): a player cannot send the
         * session token that a private `GET /media/file/…` requires, so the bytes are fetched
         * here and played from disk. Wired next to the image loader, for the same reason and
         * with the same failure policy — a broken token store must not stop the app from
         * starting.
         */
        runCatching {
            MediaFiles.install(
                context = requireContext(),
                rootUrl = serverUrl,
                accessToken = { tokens.accessToken },
                renewSession = { apiClient.renewAccessToken() },
                // The opened files of encrypted chats live with the account's keys: they stay
                // with them when the account logs out, and are erased with them.
                sealedDirectory = {
                    val mediaRoot = requireContext().externalMediaDirs.firstOrNull()?.let { File(it, "Media") }
                    endToEnd.mediaDirectory(mediaRoot)
                }
            )
        }
        // NChat Media Storage — ensure NChat/Media/* tree exists on every start (Phase 1).
        runCatching {
            com.nchat.app.data.media.MediaDirectoryOrganizer.ensureTree(requireContext())
        }
        // Auto-download pending media respecting wifi/mobile/roaming prefs (Phase 5).
        runCatching { com.nchat.app.data.media.MediaAutoDownloadWorker.enqueue(requireContext()) }
        // Phase 6 — recovery sweep on every start: .part cleanup + DB↔FS reconcile for current owner.
        runCatching {
            val ownerId = tokens.userId
            if (!ownerId.isNullOrBlank()) {
                appScope.launch {
                    runCatching { com.nchat.app.data.media.MediaRecoveryManager(requireContext(), mediaDatabase, cacheIndex).sweepIncompleteDownloads() }
                    runCatching { com.nchat.app.data.media.MediaRecoveryManager(requireContext(), mediaDatabase, cacheIndex).reconcile(ownerId) }
                }
            }
        }
        // The two in-chat effects are preloaded once, here, so the first message in the first
        // chat of the session pops on time instead of after a decode.
        runCatching {
            ChatSounds.setEnabled(sounds.chatSounds.value)
            ChatSounds.ensure(requireContext())
        }
        startNetworkWatch()
        // Channels must exist before the first message can arrive, not on the first notification.
        runCatching { notifications.ensureChannels() }
        // Requests, group invites and calls get a notification too — not just messages.
        startSystemNotifications()
        // First launch after installing an update: ask Android to stop freezing us, once.
        runCatching { maybeAskBatteryOnce() }
        startKeyWatch()
    }

    private var keyWatchStarted = false

    /**
     * Every time realtime connects is a moment the server can be reached: the moment to confirm
     * this phone's encryption keys if that has not happened lately (see [syncE2eeKeys]). It is
     * also how a phone that stays open for days learns that the account moved to another one.
     */
    private fun startKeyWatch() {
        if (keyWatchStarted) return
        keyWatchStarted = true
        appScope.launch {
            socket.state.collect { state ->
                if (state == ConnectionState.Connected) runCatching { syncE2eeKeys(force = false) }
            }
        }
        // The server says the account's keys changed: another phone has signed in. Asking now
        // is what signs this phone out at once, instead of hours later at the next routine check.
        appScope.launch {
            socket.events.collect { event ->
                if (event.type == KEYS_CHANGED_EVENT) runCatching { syncE2eeKeys() }
            }
        }
    }

    private fun requireContext(): Context =
        appContext ?: error("ServiceLocator.init(context) must run before the UI")

    // ------------------------------------------------------------ transport

    val tokens: TokenStore by lazy { TokenStore(requireContext()) }
    private val apiClient: ApiClient by lazy { ApiClient(BuildConfig.NCHAT_API_BASE, tokens) }
    val api: NChatApi by lazy { NChatApi(apiClient) }
    val socket: NChatSocket by lazy { NChatSocket(apiClient, tokens, appScope) }

    /**
     * Coil loader used by every `AsyncImage` in the app. It is registered as the singleton
     * in [com.nchat.app.NChatApplication], so photos carry the session token the backend
     * now requires (see [MediaImages]).
     */
    val images: ImageLoader by lazy {
        // The sealed avatar store is what makes display pictures survive a restart, and what
        // makes them belong to one account — see AvatarCache and AvatarStore.
        AvatarCache.install(avatars, { tokens.userId }, appScope)
        MediaImages.loader(
            context = requireContext(),
            rootUrl = serverUrl,
            accessToken = { tokens.accessToken },
            renewSession = { apiClient.renewAccessToken() },
            keptAvatar = { url -> AvatarCache.read(url) }
        )
    }

    /** The backend this build talks to; empty only for a misconfigured build. */
    val serverUrl: String get() = BuildConfig.NCHAT_API_BASE.trim().trimEnd('/')

    /** False only when the APK was built without a backend address. */
    val isServerConfigured: Boolean get() = serverUrl.isNotEmpty()

    val connection: StateFlow<ConnectionState> get() = socket.state

    /** The device's own internet state, straight from the platform — see [NetworkMonitor]. */
    private val networkMonitor by lazy { NetworkMonitor(requireContext()) }
    val network: StateFlow<Boolean> get() = networkMonitor.online
    val networkTransport: StateFlow<String?> get() = networkMonitor.transport

    private var networkWatchStarted = false

    /**
     * Follows the device's connectivity instead of inferring it from the socket.
     *
     * Two things happen the moment the network comes back: the socket is torn down and dialled
     * again (`reconnectNow`) — because a socket that "survived" a wifi → cellular handover is
     * usually a zombie — and presence is re-reported so the account is not shown offline to
     * everybody else. Everything else follows from `ConnectionState.Connected`, which is the
     * one sync path this app has always used: `flushOutbox()` for queued sends,
     * `resyncAfterReconnect()` for the list and the open conversations, and the home screen's
     * own refresh.
     *
     * While offline the socket parks (no handshake against a dead radio), the open chat stops
     * polling, and sends stay in the outbox. Nothing is lost; it waits.
     */
    private fun startNetworkWatch() {
        if (networkWatchStarted) return
        networkWatchStarted = true
        networkMonitor.start()
        appScope.launch {
            // The value at start-up is applied immediately: an app opened in airplane mode
            // must not spend its first seconds dialling.
            runCatching { socket.setNetworkAvailable(networkMonitor.online.value) }
            networkMonitor.online.drop(1).collect { online ->
                runCatching { socket.setNetworkAvailable(online) }
                if (!online) return@collect
                if (tokens.signedIn.value) reportPresence()
                // Media auto-download on reconnect (wifi/mobile check inside worker)
                runCatching { com.nchat.app.data.media.MediaAutoDownloadWorker.enqueue(requireContext()) }
            }
        }
    }

    fun connectRealtime() {
        socket.connect()
    }

    /**
     * "Make sure realtime is up" — called when the app comes back to the foreground.
     *
     * A socket that died while the phone was in a pocket (wifi handover, doze, a killed
     * Durable Object) is otherwise only noticed the next time the loop's backoff expires: the
     * user opens the app, nothing arrives, and messages turn up seconds later. This wakes it
     * immediately.
     */
    fun ensureRealtime() {
        socket.ensureConnected()
    }

    /**
     * Starts or stops the background connection to match the settings and the session.
     *
     * Called on launch, when the notification switch changes, and when the session ends. The
     * decision lives here rather than in the UI so the answer cannot differ between the settings
     * screen, a cold start and the end of a session.
     */
    fun applyBackgroundSync() {
        val enabled = runCatching { preferencesRepository.notifications.value.background }
            .getOrDefault(true)
        if (enabled && tokens.signedIn.value) {
            BackgroundSyncService.start(requireContext())
        } else {
            BackgroundSyncService.stop(requireContext())
        }
    }

    fun disconnectRealtime() {
        socket.disconnect()
    }

    /** Writes the heartbeat that keeps this account "online" for everyone else. */
    fun reportPresence() {
        appScope.launch { runCatching { api.heartbeat() } }
    }

    // --------------------------------------------------------- repositories

    /**
     * What seals everything below for the account that is signed in — see [EndToEnd.localSeal].
     * Null with nobody signed in, or when the account's storage cannot be opened; a store then
     * writes nothing rather than write it unsealed.
     */
    private val localSeal: () -> LocalSeal? = { endToEnd.localSeal() }

    /** Disk cache of the chat list; wiped whenever a session ends, and fetched again. */
    private val chatCache by lazy { ChatListCache(requireContext(), localSeal) }

    /** Disk cache of the friend graph, so the Friends tab opens with content like Chats does. */
    private val friendCache by lazy { FriendGraphCache(requireContext(), localSeal) }

    /** Device-side block list; blocking never touches the server's friendship rows. */
    private val blockedStore by lazy { BlockedContactsStore(requireContext()) }

    /** Messages that still have to reach the server; survives restarts and reconnects. */
    private val outboxStore by lazy { OutboxStore(requireContext(), localSeal) }

    /** Every conversation, per account, on disk — see [MessageStore]. */
    private val messageStore by lazy { MessageStore(requireContext(), localSeal) }

    /** Last known group list and rosters, so the Groups tab opens offline — see [GroupListCache]. */
    private val groupCache by lazy { GroupListCache(requireContext(), localSeal) }

    /**
     * Voice clips waiting to be uploaded, so a recording made without a network is queued with
     * its audio instead of being lost — see [VoiceClipStore].
     */
    private val voiceClips by lazy { VoiceClipStore(requireContext()) }

    /** Unfinished composer text per conversation, restored when the chat is reopened. */
    val drafts: DraftStore by lazy { DraftStore(requireContext(), localSeal) }

    /** The chat wallpaper choice (Settings ▸ Chats). Device-local, no account data. */
    val wallpapers: WallpaperStore by lazy { WallpaperStore(requireContext()) }

    /**
     * The ringtone and notification tone (Settings ▸ Chats ▸ Sounds), and whether an open chat
     * makes its two little sounds. Device-local, exactly like the wallpaper.
     */
    val sounds: SoundSettings by lazy { SoundSettings(requireContext()) }

    /** Private, per-device starred messages behind "Starred messages". */
    val stars: StarredStore by lazy { StarredStore(requireContext(), localSeal) }

    /** Archived conversations — a private filing decision, so it never leaves the device. */
    val archived: ArchivedStore by lazy { ArchivedStore(requireContext(), localSeal) }

    /** One pinned message per conversation, shown as the banner under the header. */
    val pinned: PinnedMessageStore by lazy { PinnedMessageStore(requireContext(), localSeal) }

    /**
     * What this phone keeps of the statuses messages answer: the words, or a bounded thumbnail.
     *
     * Sealed for the account, and gone with it — the quote card is the only reader, and it reads
     * this only when the live update is no longer there to read.
     */
    val statusPreviews: com.nchat.app.data.local.StatusPreviewStore by lazy {
        com.nchat.app.data.local.StatusPreviewStore(requireContext(), localSeal)
    }

    /**
     * Which chats this phone has read, so a badge does not come back after a restart.
     *
     * Sealed for the account and erased with it; it can only take attention away, never add it.
     */
    val readMarks: com.nchat.app.data.local.ReadMarkStore by lazy {
        com.nchat.app.data.local.ReadMarkStore(requireContext(), localSeal)
    }

    /**
     * The account's own profile as this phone last saw it confirmed, so Edit profile has an
     * "About" and a live @handle cooldown before the network answers.
     */
    val ownProfile: com.nchat.app.data.local.ProfileStore by lazy {
        com.nchat.app.data.local.ProfileStore(requireContext(), localSeal)
    }

    /**
     * Display pictures, sealed for the account and kept across restarts — see
     * [com.nchat.app.data.local.AvatarStore] and [AvatarCache].
     */
    val avatars: com.nchat.app.data.local.AvatarStore by lazy {
        com.nchat.app.data.local.AvatarStore(requireContext(), localSeal)
    }

    /** The call list as this phone last saw it, so Calls is not empty on every launch. */
    val callHistory: com.nchat.app.data.local.CallHistoryStore by lazy {
        com.nchat.app.data.local.CallHistoryStore(requireContext(), localSeal)
    }

    /**
     * Per-chat settings the server confirmed — today the disappearing-messages timer — so a chat
     * is not drawn as "Off" while the answer is on its way, or after a restart offline.
     */
    val chatSettings: com.nchat.app.data.local.ChatSettingsStore by lazy {
        com.nchat.app.data.local.ChatSettingsStore(requireContext(), localSeal)
    }

    /** System notifications: per-chat channels, MessagingStyle, inline reply. */
    val notifications: NcNotifications by lazy {
        NcNotifications(requireContext(), appScope) { url -> avatarBitmap(url) }
    }

    /**
     * A sender's picture for a notification, through the same authenticated image loader the UI
     * uses (the backend requires the session token, so a bare URL would 401).
     */
    private suspend fun avatarBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val request = ImageRequest.Builder(requireContext())
                .data(url)
                .size(128)
                .allowHardware(false)
                .build()
            (images.execute(request) as? SuccessResult)?.drawable?.toBitmap(128, 128)
        }.getOrNull()
    }

    /**
     * A conversation a notification tap asked for, consumed by `HomeRoot`.
     *
     * The tap may arrive while the app is cold (it starts, then this is set) or already running
     * (`onNewIntent`), so both paths write here and the navigation layer reacts once.
     */
    val pendingOpen = MutableStateFlow<PendingOpen?>(null)

    /**
     * A call notification was tapped.
     *
     * The call may have stopped ringing while the shade was open, so this is only a *request*:
     * `CallRepository.openFromNotification` checks the server and does nothing if it is over.
     */
    val pendingCall = MutableStateFlow<String?>(null)

    /** True when the user tapped Answer directly from the full-screen call screen or shade. */
    val pendingCallAutoAnswer = MutableStateFlow(false)


    // ------------------------------------------------------- system notifications

    @Volatile
    private var systemNotificationsStarted = false

    /** Calls that rang while this device was not on the call screen, so it can report a miss. */
    private val ringingCalls = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Calls this device actually answered — those must never be reported as missed. */
    private val answeredCalls = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    )

    /**
     * Requests, group changes and calls, as notifications.
     *
     * Messages were the only thing that notified, which meant a friend request, being added to a
     * group, or a call while the app was closed simply never showed. One collector on the socket
     * covers all of them, so there is a single place that decides what is worth interrupting
     * somebody for, and the repositories stay free of Android notification code.
     */
    private fun startSystemNotifications() {
        if (systemNotificationsStarted) return
        systemNotificationsStarted = true
        appScope.launch {
            socket.events.collect { event ->
                runCatching { handleSystemEvent(event) }
            }
        }
        /*
         * Answering (or dismissing) a call in the app must stop the ringing notification, even if
         * the caller's `call:answered` frame is late. One observer on the call state covers both.
         */
        appScope.launch {
            callRepository.active.collect { call ->
                when {
                    call == null -> Unit
                    call.state == com.nchat.app.data.model.CallState.Live ||
                        call.state == com.nchat.app.data.model.CallState.Connecting -> {
                        answeredCalls.add(call.id)
                        ringingCalls.remove(call.id)
                        notifications.cancelIncomingCall(call.id)
                    }
                    /*
                     * Over. This is the only place a "missed call" is decided, because it is the
                     * only place that knows both halves: that it rang (`ringingCalls`) and that
                     * nobody took it (not answered here, and not declined by the user either —
                     * a declined call is a decision, not a miss).
                     */
                    call.state == com.nchat.app.data.model.CallState.Ended -> {
                        notifications.cancelIncomingCall(call.id)
                        val rang = ringingCalls.remove(call.id) != null
                        val handled = answeredCalls.remove(call.id) == true ||
                            call.note.equals("Declined", ignoreCase = true)
                        if (rang && !handled) {
                            notifications.showEvent(
                                key = "missed-${call.id}",
                                title = "Missed call",
                                body = "You missed a call from ${call.peerName}",
                                avatarUrl = call.peerAvatarUrl,
                                highPriority = false
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * True when a group message names this user (`@Nasir`, `@nasir12`).
     *
     * Mentions exist only as text on the wire, so this is the one place that can tell a mention
     * from an ordinary message — and therefore the only place a notification can say "you were
     * mentioned" instead of just showing the line.
     */
    /**
     * A contact's security code changed while the app ran. Inside the chat that is a banner and
     * on the chat's row a notice; whoever is looking at neither is told here, once per change.
     * When the change has been looked at, the announcement goes.
     */
    private fun announceSecurityChange(chat: com.nchat.app.data.model.Chat, before: PeerSecurity?, now: PeerSecurity?) {
        val key = "security:${chat.id}"
        val text = if (announcesSecurityChange(before, now)) securityNotification(chat.title, now) else null
        when {
            text != null -> if (notifications.activeChatId != chat.id) {
                notifications.showEvent(
                    key = key,
                    title = chat.title,
                    body = text,
                    chatId = chat.id,
                    chatTitle = chat.title,
                    avatarUrl = chat.avatarUrl,
                    // Messages to this person wait only when the old code had been verified.
                    highPriority = now?.held == true
                )
            }
            now == null || !(now.changed || now.held) -> notifications.cancelEvent(key)
        }
    }

    private fun mentionsMe(chat: com.nchat.app.data.model.Chat, message: com.nchat.app.data.model.Message): Boolean {
        if (!chat.isGroup || message.isMine) return false
        val text = message.text
        if (text.isBlank() || !text.contains('@')) return false
        val me = runCatching { profile }.getOrNull()
        val handle = me?.handle?.removePrefix("@")?.takeIf { it.isNotBlank() }
        val name = me?.fullName?.takeIf { it.isNotBlank() }
        val needles = listOfNotNull(handle?.let { "@$it" }, name?.let { "@$it" })
        return needles.any { needle -> text.contains(needle, ignoreCase = true) }
    }

    /**
     * The user dealt with this call (declined it from the shade, or answered it elsewhere), so it
     * must not later be reported as missed.
     */
    fun markCallHandled(callId: String) {
        answeredCalls.add(callId)
        ringingCalls.remove(callId)
    }

    private fun handleSystemEvent(event: RealtimeEvent) {
        when (event.type) {
            "friend:request" -> {
                val request = event.objectOrNull("request") ?: return
                val profile = request.objectOrNull("sender_profile") ?: request
                val name = profile.string("full_name") ?: profile.string("username") ?: "Somebody"
                notifications.showEvent(
                    key = "friend-request",
                    title = "Friend request",
                    body = "$name wants to connect with you",
                    avatarUrl = profile.string("avatar_url")
                )
            }

            "friend:accepted" -> {
                val friend = event.objectOrNull("friend") ?: return
                val name = friend.string("full_name") ?: friend.string("username") ?: "Your contact"
                notifications.showEvent(
                    key = "friend-accepted",
                    title = "Request accepted",
                    body = "$name accepted your request",
                    avatarUrl = friend.string("avatar_url"),
                    highPriority = false
                )
            }

            "group:created" -> {
                val group = event.objectOrNull("group") ?: return
                val name = group.string("name") ?: "A group"
                val id = group.string("id")
                notifications.showEvent(
                    key = "group-$id",
                    title = "Added to $name",
                    body = "You are now a member of this group",
                    chatId = id,
                    chatTitle = name,
                    avatarUrl = group.string("avatar_url")
                )
            }

            /*
             * A call, always — not only when the call screen is already up.
             *
             * `CallRepository` sets `active` from this same event whether or not the Activity is
             * on screen, so skipping the notification whenever a call existed meant a call that
             * arrived while the app was in the background produced *no* sound at all: the overlay
             * was drawn in a window nobody could see. The ringing notification is therefore
             * unconditional, and it is the thing that makes the phone ring and shows over the
             * lock screen.
             */
            "call:incoming" -> {
                val call = event.objectOrNull("call") ?: return
                val id = call.string("id") ?: return
                val profile = call.objectOrNull("caller_profile")
                val name = profile?.string("full_name") ?: profile?.string("username") ?: "Someone"
                val video = call.string("call_type") == "video"
                ringingCalls[id] = name
                answeredCalls.remove(id)
                notifications.showIncomingCall(
                    callId = id,
                    callerName = name,
                    video = video,
                    avatarUrl = profile?.string("avatar_url")
                )
            }

            "call:answered" -> {
                val id = event.string("callId") ?: event.string("call_id") ?: return
                answeredCalls.add(id)
                ringingCalls.remove(id)
                notifications.cancelIncomingCall(id)
            }

            // The ring stops here; whether it becomes a "missed call" is decided once, from the
            // call state (see the `active` observer in `startSystemNotifications`).
            "call:ended" -> {
                val id = event.string("callId") ?: event.string("call_id") ?: return
                notifications.cancelIncomingCall(id)
                notifications.cancelEvent("call-$id")
            }
        }
    }

    private fun JsonObject?.string(key: String): String? =
        (this?.get(key) as? JsonPrimitive)?.contentOrNull

    private fun JsonObject?.objectOrNull(key: String): JsonObject? = this?.get(key) as? JsonObject

    /**
     * Asks once, on the first run after an update, for the battery exemption.
     *
     * It used to live only behind a row in Settings, which is not where a messenger asks: without
     * it Android freezes the connection and messages stop arriving until the app is opened. Asked
     * once per version code, so a refusal is respected and never nagged about again.
     */
    private fun maybeAskBatteryOnce() {
        val prefs = requireContext().getSharedPreferences("nchat_prefs", Context.MODE_PRIVATE)
        val asked = runCatching { prefs.getInt("battery_asked_version", 0) }.getOrDefault(0)
        if (asked >= BuildConfig.VERSION_CODE) return
        prefs.edit().putInt("battery_asked_version", BuildConfig.VERSION_CODE).apply()
        if (BatteryExemption.granted(requireContext())) return
        appScope.launch {
            delay(2_500)
            runCatching { BatteryExemption.request(requireContext()) }
        }
    }

    /**
     * Whether "Restore your messages?" is to be asked: once, of an account that signed in on a
     * phone which held nothing of it and then met a message it has no key for.
     */
    val restoreOffer = RestoreOffer()

    /**
     * What this phone keeps for an account, and what becomes of it when the account arrives or
     * leaves (see [AccountOnPhone]): "Log Out" keeps it, "Log out and erase" does not.
     */
    private val accountOnPhone: AccountOnPhone by lazy {
        val context = requireContext()
        val local = LocalState(drafts, stars, pinned, archived, outboxStore, context.filesDir, context.cacheDir)
        AccountOnPhone(
            endToEnd = endToEnd,
            // Somebody logged out, a session expired, or somebody signed in on the phone that
            // kept their things: nothing is erased. What is held in memory is let go, and the
            // sealed files wait for — or are read again by — the account they belong to. So
            // does a message that was still waiting to be sent: it goes out once its account
            // is back.
            reopenLocalState = {
                resetKeySyncState()
                com.nchat.app.network.E2eeResourceKeys.clearMemory()
                local.reopen()
                notifications.cancelAll()
            },
            // "Log out and erase", and a phone that starts anew for an account: nothing of
            // whoever was here before stays, sealed or in the open — including sealed media indices.
            eraseLocalState = {
                resetKeySyncState()
                com.nchat.app.network.E2eeResourceKeys.clearMemory()
                val gone = runCatching { local.erase() }.getOrDefault(false)
                if (!gone) CrashLog.note("erase", IllegalStateException("not everything of the account could be removed"))
                // Phase 6 — per-owner sealed purge: media-index + cache-index + orphan files.
                runCatching {
                    val currentOwner = tokens.userId
                    if (!currentOwner.isNullOrBlank()) {
                        runCatching { statusPreviews.clear(currentOwner) }
                        runCatching { readMarks.clear(currentOwner) }
                        runCatching { ownProfile.clear(currentOwner) }
                        runCatching { avatars.clear(currentOwner) }
                        runCatching { callHistory.clear(currentOwner) }
                        runCatching { chatSettings.clear(currentOwner) }
                        runCatching { mediaDatabase.clearOwner(currentOwner) }
                        runCatching { cacheIndex.clearOwner(currentOwner) }
                        // Fire-and-forget file purge (runs on IO via mediaCleanup.scope if needed)
                        appScope.launch { runCatching { mediaCleanup.purgeAccount(currentOwner) } }
                    }
                }
                notifications.cancelAll()
            },
            restoreOffer = restoreOffer,
            eraseReplacedHandoffs = { arrivingUid ->
                com.nchat.app.data.repository.StatusHandoffCleanup.clearExceptAccount(requireContext(), arrivingUid)
            }
        )
    }

    val authRepository: AuthRepository by lazy {
        RemoteAuthRepository(
            api = api,
            tokens = tokens,
            scope = appScope,
            cache = chatCache,
            onPhone = accountOnPhone,
            syncKeys = { syncE2eeKeys() },
            wipeStatusCaches = { uid ->
                com.nchat.app.feature.status.StatusMediaStore.wipe(requireContext(), uid)
            },
            eraseStatusHandoffs = { uid ->
                com.nchat.app.data.repository.StatusHandoffCleanup.clearAccount(requireContext(), uid)
            }
        )
    }

    /**
     * The other person's id, each time what is known about the encryption of the chat with
     * them changes. A buffer rather than a call into the chat repository: the encryption layer
     * must not need the repository to exist, and a notice that is dropped here is read again
     * the next time that chat opens.
     */
    private val securityEvents = MutableSharedFlow<String>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /**
     * End-to-end encryption for the account signed in on this phone: its keys, and the content
     * of every sealed message it has sent or received (see [EndToEnd]).
     *
     * Everything is under `files/e2ee`, sealed with a key that [SecurePrefs] keeps under the
     * Android Keystore. "Log out and erase" removes both; logging out and an expired session
     * remove neither.
     */
    val endToEnd: EndToEnd by lazy {
        val context = requireContext()
        // Key material in the format of an early build, which was never registered anywhere.
        runCatching { context.deleteSharedPreferences("e2ee_keys") }
        EndToEnd(
            root = File(context.filesDir, "e2ee"),
            keyring = PrefsKeyring(SecurePrefs(context, "e2ee_storage")),
            directory = ApiKeyDirectory(api),
            fetchBundle = { peerId -> api.fetchPeerBundle(peerId) },
            onReplaced = { movedToAnotherPhone() },
            report = { what, error -> CrashLog.note(what, error) },
            onSecurityChanged = { peerId -> securityEvents.tryEmit(peerId) }
        ).also { created ->
            if (!tokens.signedIn.value) return@also
            val userId = tokens.userId
            // Without the account there is nothing to open, and every sealed send would be
            // refused: worth knowing about, since a session always comes with its user id.
            if (userId.isNullOrBlank()) CrashLog.note("e2ee", IllegalStateException("signed in without a user id"))
            created.resume(userId)
        }
    }

    /** Between two confirmations; also bounds how long a replaced phone can go on unaware. */
    private const val KEY_SYNC_INTERVAL_MS = 6L * 60L * 60L * 1000L

    /** Minimum pause after a failed non-forced sync so polling never spawns a request storm. */
    private const val KEY_SYNC_FAILURE_COOLDOWN_MS = 30_000L

    /** Realtime event the server sends an account's phones when its encryption keys are replaced. */
    private const val KEYS_CHANGED_EVENT = "keys:changed"

    /** Account- and generation-scoped key-sync scheduler with pending follow-up handoff. */
    private val keySyncCoordinator = com.nchat.app.core.util.KeySyncCoordinator(
        confirmIntervalMs = KEY_SYNC_INTERVAL_MS,
        failureCooldownMs = KEY_SYNC_FAILURE_COOLDOWN_MS
    )

    private fun resetKeySyncState() {
        keySyncCoordinator.reset()
    }

    /**
     * Registers this phone's public keys, or confirms that they are still the account's, and
     * keeps the server supplied with one-time prekeys.
     *
     * Called on launch, after a sign-in, when realtime connects, and when status-key checks
     * confirm this phone has no registered identity key. Deduplicates overlapping runs for the
     * active account, queues a single follow-up when another account requests sync while a
     * departing sync is still in flight, and enforces a short failure cooldown for non-forced callers.
     */
    fun syncE2eeKeys(force: Boolean = true) {
        val ticket = keySyncCoordinator.request(
            signedIn = tokens.signedIn.value,
            owner = tokens.userId,
            force = force,
            nowMs = SystemClock.elapsedRealtime()
        ) ?: return
        launchKeySync(ticket)
    }

    private fun launchKeySync(ticket: com.nchat.app.core.util.KeySyncCoordinator.Ticket) {
        try {
            appScope.launch {
                var succeeded = false
                var recordOutcome = false
                try {
                    if (!keySyncCoordinator.isCurrent(ticket, tokens.signedIn.value, tokens.userId)) {
                        return@launch
                    }
                    val outcome = endToEnd.sync()
                    succeeded = outcome != null
                    recordOutcome = true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: IOException) {
                    // No connection, or a server that is busy: expected, and tried again later.
                    recordOutcome = true
                } catch (error: ApiException) {
                    recordOutcome = true
                    // Invalid or expired token — the session is being cleared (401) or forbidden (403).
                    // Not a crash; the sign-in screen handles it via TokenStore.sessionLost.
                    if (error.status != 401 && error.status != 403) {
                        CrashLog.note("e2ee key sync", error)
                    }
                } catch (error: Throwable) {
                    recordOutcome = true
                    CrashLog.note("e2ee key sync", error)
                } finally {
                    val next = keySyncCoordinator.complete(
                        ticket = ticket,
                        succeeded = succeeded,
                        recordOutcome = recordOutcome,
                        nowMs = SystemClock.elapsedRealtime(),
                        currentSignedIn = tokens.signedIn.value,
                        currentOwner = tokens.userId
                    )
                    if (next != null) launchKeySync(next)
                }
            }
        } catch (error: Throwable) {
            keySyncCoordinator.releaseAfterLaunchFailure()
            throw error
        }
    }

    /**
     * Another phone signed in to this account and is now the one that can read its encrypted
     * chats. This phone signs out and says why; what it holds stays, so signing in here again
     * simply moves the account back.
     */
    private fun movedToAnotherPhone() {
        val refresh = tokens.refreshToken
        resetKeySyncState()
        tokens.endForAnotherPhone()
        // Best effort: end this phone's session on the server too. No keys are withdrawn —
        // the ones registered now are the other phone's.
        if (refresh != null) appScope.launch { runCatching { api.logout(refresh) } }
    }
    // ---- Media Storage System (audit docs/NCHAT_MEDIA_STORAGE_AUDIT.md) ----
    val mediaDatabase: com.nchat.app.data.media.MediaMetadataDatabase by lazy {
        com.nchat.app.data.media.MediaMetadataDatabase(requireContext(), localSeal)
    }
    val mediaStore: com.nchat.app.data.media.NChatMediaStore by lazy {
        com.nchat.app.data.media.NChatMediaStore(requireContext(), mediaDatabase)
    }
    val mediaResolver: com.nchat.app.data.media.OfflineMediaResolver by lazy {
        com.nchat.app.data.media.OfflineMediaResolver(requireContext(), mediaStore, mediaDatabase)
    }
    val mediaDownloads: com.nchat.app.data.media.MediaDownloadManager by lazy {
        com.nchat.app.data.media.MediaDownloadManager(requireContext(), mediaStore, mediaDatabase)
    }
    val mediaCleanup: com.nchat.app.data.media.StorageCleanupManager by lazy {
        com.nchat.app.data.media.StorageCleanupManager(requireContext(), mediaDatabase)
    }
    val cacheIndex: com.nchat.app.data.media.CacheIndex by lazy {
        com.nchat.app.data.media.CacheIndex(requireContext(), localSeal)
    }
    val thumbnailCache: com.nchat.app.data.media.PersistentThumbnailCache by lazy {
        com.nchat.app.data.media.PersistentThumbnailCache(requireContext(), cacheIndex)
    }

    /** Public accessor for media lifecycle (background threads). Null when not yet initialised. */
    fun appContextForMedia(): android.content.Context? = appContext

    val profileRepository: ProfileRepository by lazy {
        RemoteProfileRepository(api, tokens, appScope, store = ownProfile)
    }
    val chatRepository: ChatRepository by lazy {
        RemoteChatRepository(
            api = api,
            tokens = tokens,
            socket = socket,
            scope = appScope,
            cache = chatCache,
            blockedIds = { friendRepository.blockedIds.value },
            outbox = outboxStore,
            messages = messageStore,
            readMarksStore = readMarks,
            settingsStore = chatSettings,
            online = { networkMonitor.online.value },
            groupCache = groupCache,
            voiceClips = voiceClips,
            // A message from somebody else becomes a system notification, unless that chat is the
            // one currently on screen (`NcNotifications.activeChatId`).
            onIncoming = { chat, message, encryptedSince ->
                notifications.show(
                    chat,
                    message,
                    mentioned = mentionsMe(chat, message),
                    encryptedSince = encryptedSince
                )
            },
            onSecurityChanged = { chat, before, now -> announceSecurityChange(chat, before, now) },
            encryption = { endToEnd.messaging() },
            securityChanges = securityEvents,
            mediaRoot = serverUrl,
            onCannotShow = { restoreOffer.cannotShow() }
        )
    }
    /** Settings ▸ Chat backup: the encrypted history as a file under a passphrase. */
    val chatBackup: ChatBackup by lazy {
        ChatBackup(
            context = requireContext(),
            endToEnd = { endToEnd },
            onRestored = {
                // Somebody who restored a backup has answered the question, asked or not.
                restoreOffer.answered()
                chatRepository.historyRestored()
            }
        )
    }
    val friendRepository: FriendRepository by lazy {
        RemoteFriendRepository(
            api = api,
            tokens = tokens,
            socket = socket,
            scope = appScope,
            blockedStore = blockedStore,
            cache = friendCache,
            onUnblocked = { chatRepository.refresh() },
        )
    }
    val statusRepository: StatusRepository by lazy {
        RemoteStatusRepository(api, tokens, socket, appScope, requireContext())
    }
    val callRepository: CallRepository by lazy {
        // The context is only for the media engine (audio routing, camera enumeration) — the
        // signalling half is exactly what it was in 1.0.40. `notifications` is for the ongoing-call
        // line in the shade, which is a plain notification: no service, no platform contract.
        RemoteCallRepository(api, tokens, socket, appScope, requireContext(), notifications, store = callHistory)
    }
    val preferencesRepository: PreferencesRepository by lazy {
        RemotePreferencesRepository(requireContext(), api, appScope)
    }

    val profile: UserProfile get() = profileRepository.profile.value
}

internal fun shouldStartKeySync(
    signedIn: Boolean,
    force: Boolean,
    inFlight: Boolean,
    nowMs: Long,
    confirmedAtMs: Long,
    failedAtMs: Long,
    confirmIntervalMs: Long,
    failureCooldownMs: Long
): Boolean = com.nchat.app.core.util.evaluateKeySyncStart(
    signedIn = signedIn,
    force = force,
    inFlight = inFlight,
    nowMs = nowMs,
    confirmedAtMs = confirmedAtMs,
    failedAtMs = failedAtMs,
    confirmIntervalMs = confirmIntervalMs,
    failureCooldownMs = failureCooldownMs
)

/**
 * What a notification tap asked for: which conversation, and which message inside it.
 *
 * [messageId] is null when the tap came from something without a message (a friend request, a
 * group invite, an older notification built before ids were carried).
 */
data class PendingOpen(
    val chatId: String,
    val title: String,
    val messageId: String? = null
)
