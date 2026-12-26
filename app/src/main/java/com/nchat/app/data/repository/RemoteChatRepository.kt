package com.nchat.app.data.repository

import com.nchat.app.core.util.IsoTime
import com.nchat.app.core.designsystem.NcToaster
import com.nchat.app.data.local.ChatListCache
import com.nchat.app.data.local.GroupListCache
import com.nchat.app.data.local.MessageStore
import com.nchat.app.data.local.OutboxStore
import com.nchat.app.data.local.ChatSettingsStore
import com.nchat.app.data.local.ReadMarkStore
import com.nchat.app.data.local.VoiceClipStore
import com.nchat.app.data.model.OutboxEntry
import com.nchat.app.data.model.Chat
import com.nchat.app.data.model.DisappearingTimer
import com.nchat.app.data.model.GroupMember
import com.nchat.app.data.model.DeliveryState
import com.nchat.app.data.model.Group
import com.nchat.app.data.model.Message
import com.nchat.app.data.model.MessageKind
import com.nchat.app.data.model.Poll
import com.nchat.app.data.model.PollOption
import com.nchat.app.data.model.afterDelivered
import com.nchat.app.data.model.deliveryStateOf
import com.nchat.app.data.model.hasUnconfirmedDelivery
import com.nchat.app.data.model.Reaction
import com.nchat.app.network.ApiException
import com.nchat.app.network.ChatDto
import com.nchat.app.network.PollDto
import com.nchat.app.core.util.MediaPreparer
import com.nchat.app.core.util.unreadAfterLocalRead
import com.nchat.app.network.E2eeAttachment
import com.nchat.app.network.E2eeClient
import com.nchat.app.network.E2eePayload
import com.nchat.app.network.E2eeText
import com.nchat.app.network.GroupKey
import com.nchat.app.network.RosterMember
import com.nchat.app.network.GroupRoster
import com.nchat.app.network.GroupRow
import com.nchat.app.network.GroupTransport
import com.nchat.app.network.MediaFiles
import com.nchat.app.network.SealedMedia
import com.nchat.app.network.GroupDto
import com.nchat.app.network.MediaDto
import com.nchat.app.network.MessageDto
import com.nchat.app.network.MessageEnvelope
import com.nchat.app.network.NChatApi
import com.nchat.app.network.NcJson
import com.nchat.app.network.PeerSecurity
import com.nchat.app.network.ConnectionState
import com.nchat.app.network.NChatSocket
import com.nchat.app.network.RealtimeEvent
import com.nchat.app.network.SealedMessaging
import com.nchat.app.network.TokenStore
import com.nchat.app.network.UserDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * `ChatRepository` against the Rust backend.
 *
 * Reads come from `GET /messages/chats` and `GET /groups`, conversations from
 * `/messages/with/:id` or `/groups/:id/messages`, and every live change arrives on the
 * realtime socket (the server fans events to each member's `user:<id>` room, so one socket
 * carries direct messages, group traffic, typing and receipts).
 *
 * Sends are optimistic in the reference's sense: the bubble appears immediately with
 * [DeliveryState.Sending], then the server's row replaces it (real id + timestamp + state).
 */
class RemoteChatRepository(
    private val api: NChatApi,
    private val tokens: TokenStore,
    private val socket: NChatSocket,
    private val scope: CoroutineScope,
    /** Ids this device has blocked; their live messages are held back, never deleted. */
    private val blockedIds: () -> Set<String> = { emptySet() },
    /** Last known chat list, painted before the network answers. */
    private val cache: ChatListCache? = null,
    /** Queue of messages that still have to reach the server — see [OutboxStore]. */
    private val outbox: OutboxStore? = null,
    /**
     * Conversations on disk — see [MessageStore].
     *
     * The app used to keep messages in memory only, so a restart (or a cold start with no
     * network) opened every chat empty. Now each conversation paints from the device first and
     * the server's answer is merged on top, exactly like the chat list and the friend graph.
     */
    private val messages: MessageStore? = null,
    /**
     * When each chat was last read **here** — see [com.nchat.app.data.local.ReadMarkStore].
     *
     * The in-memory marks alone did not survive a restart, so a chat read offline came back
     * unread after the app was killed. The store makes the local read last as long as the
     * account does, and it can only shrink a badge, never invent one.
     */
    private val readMarksStore: ReadMarkStore? = null,
    /**
     * The per-chat settings the server last confirmed — today the disappearing-messages timer.
     *
     * Without it a chat opened as if it had no timer until `GET /disappearing-timer` answered,
     * and offline it never showed one: a chat that deletes messages after seven days could sit
     * there claiming "Off". See [ChatSettingsStore].
     */
    private val settingsStore: ChatSettingsStore? = null,
    /**
     * Whether the device has a usable connection right now (`NetworkMonitor`).
     *
     * Used to decide between "this failed" and "this is waiting for a network": a send made in
     * a tunnel or in airplane mode is queued, keeps its clock, and goes out the moment the
     * socket comes back — it is never shown as an error.
     */
    private val online: () -> Boolean = { true },
    /** Last known group list (with rosters), painted before the network answers. */
    private val groupCache: GroupListCache? = null,
    /**
     * Voice clips waiting to be uploaded — a recording made offline is queued with its audio
     * instead of dying with the failed request. See [VoiceClipStore].
     */
    private val voiceClips: VoiceClipStore? = null,
    /**
     * A message from somebody else has just landed (socket event). The platform layer turns this
     * into a system notification; the repository stays free of Android notification code.
     */
    private val onIncoming: ((chat: Chat, message: Message, encryptedSince: Long?) -> Unit)? = null,
    /**
     * What this phone knows about the other person of a one-to-one chat changed while the app
     * ran: [before] and [now] as [security] had it and has it. The platform layer announces a
     * changed code to whoever is not looking at that chat, and takes the announcement away once
     * the change was looked at; the repository stays free of notification code and of wording.
     */
    private val onSecurityChanged: ((chat: Chat, before: PeerSecurity?, now: PeerSecurity?) -> Unit)? = null,
    /**
     * End-to-end encryption for one-to-one texts and locations (see [SealedMessaging]).
     *
     * Required, and asked for every time instead of being held: there is always an answer —
     * when sealing is not possible it is one that refuses — so nothing here can fall back to
     * sending in the clear by finding "no encryption" where it expected some.
     */
    private val encryption: () -> SealedMessaging,
    /**
     * The other person's id, each time what [SealedMessaging.security] answers about the
     * conversation with them has changed: encryption began, their keys changed, or the user
     * settled a notice.
     */
    private val securityChanges: Flow<String> = emptyFlow(),
    /**
     * The server this app talks to. A sealed message names the address of its file, and can
     * name any address; only a file under this server's media path is ever fetched. Empty
     * means no sealed file is accepted at all.
     */
    private val mediaRoot: String = "",
    /**
     * A sealed message of a conversation is being shown as "can't be shown on this phone": this
     * phone has no key for it. Called for every such message, from whichever thread maps it; the
     * platform layer decides whether that is worth a question (see [RestoreOffer]).
     */
    private val onCannotShow: () -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ChatRepository {

    private val outboxRunner = SerialOutboxRunner(scope, ioDispatcher)


    /** How long a received "typing" indicator survives without a refresh (WhatsApp-like). */
    private val TYPING_TTL_MS = 6_000L

    /** How many messages a conversation keeps in memory; matches the server's page size. */
    private val _chats = MutableStateFlow<List<Chat>>(emptyList())
    override val chats: StateFlow<List<Chat>> = _chats.asStateFlow()

    private val _groups = MutableStateFlow<List<Group>>(emptyList())
    override val groups: StateFlow<List<Group>> = _groups.asStateFlow()

    private val _security = MutableStateFlow<Map<String, PeerSecurity>>(emptyMap())
    override val security: StateFlow<Map<String, PeerSecurity>> = _security.asStateFlow()

    private val _groupEncryptedSince = MutableStateFlow<Map<String, Long>>(emptyMap())
    override val groupEncryptedSince: StateFlow<Map<String, Long>> = _groupEncryptedSince.asStateFlow()

    private val _disappearingTimers = MutableStateFlow<Map<String, DisappearingTimer>>(emptyMap())
    override val disappearingTimers: StateFlow<Map<String, DisappearingTimer>> = _disappearingTimers.asStateFlow()

    /** Whose kept timers [_disappearingTimers] started from; a new account starts from its own. */
    @Volatile private var settingsOwner: String? = null
    @Volatile private var settingsWrite: kotlinx.coroutines.Job? = null

    /**
     * Paints the timers this phone already knew, so a chat is not drawn as "Off" while the
     * server is being asked.
     */
    private fun refreshKeptTimers() {
        val owner = tokens.userId.orEmpty()
        if (owner == settingsOwner) return
        val kept = if (owner.isBlank()) {
            emptyMap()
        } else {
            runCatching { settingsStore?.timers(owner) }.getOrNull().orEmpty()
        }
        if (kept.isNotEmpty()) {
            // A live answer already in memory always wins over the file.
            _disappearingTimers.update { live -> kept + live }
        }
        settingsOwner = owner
    }

    /** Writes what the server just confirmed, behind a short delay so a burst is one write. */
    private fun persistTimers() {
        settingsWrite?.cancel()
        settingsWrite = scope.launch(Dispatchers.IO) {
            delay(SETTINGS_WRITE_DELAY_MS)
            val owner = tokens.userId.orEmpty()
            val store = settingsStore ?: return@launch
            if (owner.isBlank() || owner != settingsOwner) return@launch
            runCatching {
                store.save(owner, _disappearingTimers.value.mapValues { (_, timer) -> timer.seconds })
            }
        }
    }

    private val _polls = MutableStateFlow<Map<String, Poll>>(emptyMap())
    override val polls: StateFlow<Map<String, Poll>> = _polls.asStateFlow()

    private val conversations = mutableMapOf<String, MutableStateFlow<List<Message>>>()
    /**
     * Whether the last `/messages/chats` + `/groups` answer was complete.
     *
     * The list is mirrored to disk whenever it changes, which would otherwise persist the
     * half-list a failed refresh produces (chats without groups, or groups without chats) and
     * *delete* the cached rows of whichever endpoint failed. Only a complete answer makes the
     * mirror trustworthy.
     */
    @Volatile private var chatsTrusted = false
    @Volatile private var groupsTrusted = false

    /** Pending debounced list writes — see [mirrorLists]. */
    private var chatListWrite: Job? = null
    private var groupListWrite: Job? = null

    /** Pending debounced disk writes, one per conversation — see [mirrorToDisk]. */
    private val writeJobs = mutableMapOf<String, Job>()
    /** The flow observers that trigger those writes, so a forgotten chat stops observing. */
    private val mirrorJobs = mutableMapOf<String, Job>()
    private val requested = mutableSetOf<String>()
    /** Pagination cursor and guard, keyed by conversation. */
    private val olderCursor = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val olderAvailable = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val olderLocks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    private val groupIds = mutableSetOf<String>()
    private val names = mutableMapOf<String, String>()

    /**
     * Chats whose encryption state was read for the list while this account is signed in;
     * guarded by itself. Declared up here, before `init`: the coroutines started there use it.
     */
    private val securityRead = HashSet<String>()
    private val typingJobs = mutableMapOf<String, Job>()
    private val deliveredInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val deliveryGate = DeliveryGate()

    /**
     * Conversations found in the message history itself, and whether the search has run.
     *
     * `/messages/chats` is a *friends-only* view (`SELECT … FROM friendships`), so anyone whose
     * friendship row is missing — an older build's block deleted it server-side while the
     * accepted request stayed behind — had a full history and no row in the list: the
     * conversation simply vanished. The relationship is not what makes a conversation; the
     * messages are. So the peers below are recovered from `GET /messages/with/:id?limit=1`.
     */
    private var historyPeers: List<Chat> = emptyList()

    /** Which account [historyPeers] belong to; a different sign-in must probe again. */
    private var historyProbedFor: String? = null

    /** Pins and mutes are client-side, exactly like the reference (no server column). */
    private val pinned = mutableSetOf<String>()
    private val localMutes = mutableSetOf<String>()

    /**
     * A fresh id for one send — a UUID, exactly what the reference's `generateClientMessageId()`
     * (src/utils/offlineStorage.ts:118) returns.
     *
     * This id is `client_message_id`, and the worker treats it as an **idempotency key**
     * (`worker/src/routes/messages.ts:147-152`):
     *
     * ```sql
     * SELECT * FROM messages WHERE sender_id = ? AND client_message_id = ?
     * ```
     *
     * If it matches anything, the server answers with that old row, stores nothing and
     * broadcasts nothing. The app used to number sends from 1 again on every launch
     * ("local-1", "local-2", …), so from the second session onwards *every* send matched an
     * older message from the same account: the server returned an old message, the recipient
     * never got anything, and the bubble flipped to whatever that old row was — messages that
     * simply never "went". Group sends collide less often because their key also includes the
     * group id, which is why groups kept working longer than 1:1.
     */
    private fun newClientId(): String =
        runCatching { "c-" + UUID.randomUUID().toString() }
            .getOrElse { "c-${System.currentTimeMillis()}-${(0..1_000_000).random()}" }

    private val myId: String get() = tokens.userId.orEmpty()
    private val myName: String get() = tokens.fullName ?: "You"

    init {
        // Disk first (instant list), then the server's copy replaces it.
        _chats.value = cache?.load().orEmpty()
        // The reads this phone already performed, so a restart does not put the badges back.
        scope.launch(Dispatchers.IO) { runCatching { refreshReadMarks() } }
        // The timers this phone already knew, so a chat is not drawn as "Off" until the network
        // answers — or, offline, for good.
        scope.launch(Dispatchers.IO) { runCatching { refreshKeptTimers() } }
        /*
         * Group ids from the cached list, before `/groups` has answered.
         *
         * `isGroup()` decides which endpoint a conversation is read from and whether a queued
         * send goes out as a group message, and it used to be filled only by the network load.
         * Offline at start-up that meant a group chat was treated as a 1:1 chat — the wrong
         * URL, the wrong outbox target — even though the chat itself was on screen from cache.
         */
        /*
         * Groups from disk, for the same reason as the chat list: the tab is a list of things
         * this account already belongs to, and an offline launch must not claim otherwise.
         * Their rosters come with them, which is also what names the authors of group bubbles
         * before `/groups` has answered.
         */
        val cachedGroups = groupCache?.load().orEmpty()
        if (cachedGroups.isNotEmpty()) {
            _groups.value = cachedGroups
            cachedGroups.forEach { group ->
                group.members.forEach { member -> names[member.userId] = member.name }
            }
        }
        synchronized(conversations) {
            groupIds += _chats.value.filter { it.isGroup }.map { it.id }
            groupIds += cachedGroups.map { it.id }
        }
        mirrorLists()
        // Conversations a build before sealing left on this phone are sealed when they are
        // opened; this takes care of the ones nobody opens.
        messages?.let { store -> scope.launch(Dispatchers.IO) { runCatching { store.sealPlainFiles() } } }
        // Do not sweep voice files from an outbox snapshot: a corrupt queue, a failed
        // message, or a concurrent recording can leave a needed clip outside that snapshot.
        scope.launch { socket.events.collect { event -> handleEvent(event) } }
        scope.launch(Dispatchers.IO) { securityChanges.collect { peerId -> securityChanged(peerId) } }
        // The list says for every row whether its chat is encrypted and whether a changed code
        // waits to be looked at — not only for the chat that is open. What this phone knows is
        // read once per chat, off the main thread; what changes later arrives through
        // [securityChanges] and with the group messages themselves.
        scope.launch(Dispatchers.IO) {
            _chats.map { rows -> rows.map { it.id to it.isGroup } }.distinctUntilChanged().collect { rows ->
                val fresh = synchronized(securityRead) { rows.filter { (id, _) -> securityRead.add(id) } }
                for ((id, group) in fresh) if (group) readGroupSecurity(id) else readSecurity(id)
            }
        }
        // Signing out must not leave the previous account's threads in memory: after a new
        // sign-in on the same process they would be "kept" by the merge above and shown to
        // somebody who never had them.
        // Anything left in the outbox from the last run goes out now, and again every time the
        // realtime socket comes back up — the reference does the same on reconnect.
        scope.launch {
            socket.state.collect { state ->
                if (state != ConnectionState.Connected) return@collect
                flushOutbox()
                resyncAfterReconnect()
            }
        }
        flushOutbox()
        scope.launch {
            tokens.signedIn.collect { signedIn ->
                if (signedIn) return@collect
                _chats.value = emptyList()
                _groups.value = emptyList()
                _security.value = emptyMap()
                _groupEncryptedSince.value = emptyMap()
                synchronized(securityRead) { securityRead.clear() }
                names.clear()
                historyPeers = emptyList()
                historyProbedFor = null
                olderCursor.clear()
                olderAvailable.clear()
                olderLocks.clear()
                synchronized(conversations) {
                    conversations.clear()
                    requested.clear()
                    groupIds.clear()
                }
                synchronized(writeJobs) { writeJobs.values.forEach { it.cancel() }; writeJobs.clear() }
                synchronized(mirrorJobs) { mirrorJobs.values.forEach { it.cancel() }; mirrorJobs.clear() }
                chatListWrite?.cancel()
                groupListWrite?.cancel()
                // The next account must not open a conversation, a chat list or a group and
                // find the previous one's. These are copies of what the server has and are
                // fetched again.
                //
                // Not the queue of messages that were still waiting to be sent: nobody else has
                // those. It is sealed for its account and stays where it is — the account that
                // only logged out finds its messages still waiting, and they go out. Erasing
                // the account from the phone, and another account signing in, remove it (see
                // `AccountOnPhone`).
                messages?.clearAll()
                cache?.clear()
                groupCache?.clear()
            }
        }
        refresh()
    }

    private val _syncError = MutableStateFlow<String?>(null)
    override val syncError: StateFlow<String?> = _syncError.asStateFlow()

    /**
     * Catches up after the realtime socket was away.
     *
     * A WebSocket is not a mailbox: anything the server broadcast while the connection was
     * down is gone for good. Every messenger solves this the same way — on reconnect, re-read
     * the list and the open conversations — and without it a dropped socket silently cost the
     * user every message sent during the gap until they restarted the app. The first connect
     * of a process is skipped because the initial load already covers it.
     */
    private fun resyncAfterReconnect() {
        if (!hasConnectedBefore) {
            hasConnectedBefore = true
            return
        }
        scope.launch {
            runCatching { reload() }
            val open = synchronized(requested) { requested.toList() }
            open.forEach { chatId -> runCatching { loadConversation(chatId) } }
        }
    }

    /** True once this process has seen the socket come up; see [resyncAfterReconnect]. */
    @Volatile
    private var hasConnectedBefore = false

    /** Reloads the chat list and the groups list from the server. */
    override fun refresh() {
        scope.launch { runCatching { reload() } }
    }

    /**
     * A restored backup makes messages readable that were opened — and kept — as "can't be
     * shown": in the conversations in memory, in the copies on the phone, in the previews of
     * the lists. A row is only opened when the server sends it, so all of that is let go and
     * fetched again.
     *
     * Everything goes, not just the rows that could not be read: paging picks up below the
     * oldest row a conversation still holds, so rows taken out of the middle would never be
     * asked for again. Only what has not reached the server yet stays — nobody else has it.
     */
    override fun historyRestored() {
        scope.launch {
            val me = myId
            val open = synchronized(requested) { requested.toList() }
            open.forEach { chatId ->
                olderCursor.remove(chatId)
                olderAvailable.remove(chatId)
                updateMessages(chatId) { local -> local.filter { it.isMine && (it.failed || it.state == DeliveryState.Sending) } }
            }
            if (me.isNotEmpty()) withContext(Dispatchers.IO) { runCatching { messages?.clearOwner(me) } }
            runCatching { reload() }
            open.forEach { chatId -> runCatching { loadConversation(chatId) } }
        }
    }

    // ------------------------------------------------------------- loading

    /** How many quiet retries are already queued for the current run of failures. */
    private var quietRetries = 0

    /**
     * Tries the same load again, without telling anybody, when the last one failed.
     *
     * Two attempts, four seconds and then twelve: long enough for a phone that has just woken up
     * or walked out of a lift, short enough that a real recovery happens while the person is
     * still looking at the list. Capped, so a dead backend does not become a busy loop. A single
     * success resets the count, so the next genuine failure gets its two tries again.
     */
    private fun scheduleQuietRetry(failed: Boolean) {
        if (!failed) {
            quietRetries = 0
            return
        }
        if (quietRetries >= 2) return
        val wait = if (quietRetries == 0) 4_000L else 12_000L
        quietRetries++
        scope.launch {
            delay(wait)
            runCatching { reload() }
        }
    }

    private suspend fun reload() {
        // Signed in as somebody else since the last load: their marks, not the previous account's.
        runCatching { refreshReadMarks() }
        runCatching { refreshKeptTimers() }
        val directResult = runCatching { api.chats().chats }
        val groupResult = runCatching { api.groups().groups }
        val direct = directResult.getOrDefault(emptyList())
        val groupRows = groupResult.getOrDefault(emptyList())

        // The reason is kept for the log and for anything that needs it, but it is no longer a
        // red bar on the chat list: the owner's screenshot of "Couldn't load your groups —
        // timeout" over a list that was perfectly readable is why. A messenger that complains
        // about its own network reads as broken, so the list keeps what it already had (every
        // row is cached) and the refresh is simply tried again below, without a word.
        _syncError.value = when {
            directResult.isFailure -> "Couldn't load your chats — ${directResult.describe()}"
            groupResult.isFailure -> "Couldn't load your groups — ${groupResult.describe()}"
            else -> null
        }
        scheduleQuietRetry(failed = directResult.isFailure || groupResult.isFailure)

        // Only a complete answer may be written to the list caches — see [chatsTrusted].
        // Set before the flows below are updated, so their emissions are the ones persisted.
        chatsTrusted = directResult.isSuccess && groupResult.isSuccess
        groupsTrusted = groupResult.isSuccess

        synchronized(conversations) {
            groupIds.clear()
            groupRows.forEach { groupIds += it.id }
        }

        direct.forEach { rememberName(it.userId, it.profile) }

        // Group bubbles name their author from this map; without seeding it every other member
        // of a group chat was labelled "NChat user".
        groupRows.forEach { group -> group.members.forEach { member -> rememberName(member.userId, member.profile) } }
        _groups.value = groupRows.map { it.toGroup() }
        // The line under a group's name is its newest message; sealed, it needs its chain first.
        groupRows.forEach { group -> group.lastMessage?.let { fetchGroupKeys(group.id, listOf(it.inGroup(group.id))) } }

        val dmChats = direct.map { it.toChat() }
        val groupChats = groupRows.map { it.toChat() }

        // Acknowledge any undelivered incoming direct messages from friends that arrived while
        // this device was offline so senders immediately see 2 grey ticks.
        direct.forEach { dto ->
            val last = dto.lastMessage
            if (last != null && last.senderId != myId && !last.isRead && last.deliveredAt.isNullOrBlank()) {
                acknowledgeDelivered(dto.userId)
            }
        }

        // Keep 1:1 threads the app already knows about but the server does not list.
        // `/messages/chats` only ever returns *friends*, so without this an ongoing
        // conversation with someone the friendship table does not know about vanished from
        // the list on the very next refresh (it used to be replaced wholesale).
        val knownDmIds = dmChats.map { it.id }.toSet()
        val keptDms = _chats.value.filter { chat ->
            !chat.isGroup &&
                chat.id !in knownDmIds &&
                chat.id !in groupIds &&
                chat.lastMessage.isNotBlank()
        }

        val merged = (dmChats + keptDms + groupChats)
            .map { chat ->
                chat.copy(
                    pinned = chat.id in pinned,
                    muted = chat.muted || chat.id in localMutes
                )
            }
            .sortedByDescending { it.lastMessageAt }
        _chats.value = merged

        /*
         * A message that is still queued — or one the server refused — is newer than anything
         * `/messages/chats` can know about, because it has not been delivered. Re-derive those
         * rows from the conversation, or every refresh put the tick back on a send that never
         * happened and reset the row to the previous message.
         */
        val queuedChats = outbox?.all()?.map { it.chatId }?.toSet().orEmpty()
        val stalePreviews = queuedChats.filter { id ->
            val messages = stream(id).value
            messages.isNotEmpty() && messages.any { it.failed || isPending(id, it.id) }
        }
        if (stalePreviews.isNotEmpty()) {
            stalePreviews.forEach { previewFromLast(it) }
            _chats.update { list -> list.sortedByDescending { it.lastMessageAt } }
        }

        // Only persist a complete answer. Saving a half-failed refresh used to overwrite the
        // cache with just the groups, so one bad `/messages/chats` and every 1:1 row was gone
        // from disk for good.
        if (directResult.isSuccess && groupResult.isSuccess) cache?.save(_chats.value)

        // Then, and only after the real list is on screen, look for conversations the server's
        // friendship view forgot. Runs once per process: every peer it finds lands in the list
        // (and in the cache), so the next refresh already knows about them.
        val covered = merged.map { it.id }.toSet() + synchronized(conversations) { groupIds.toSet() }
        val recovered = recoverFromHistory(covered)
        if (recovered.isNotEmpty()) {
            // Append to what is on screen, not to the server's answer: the queued-message
            // previews above were derived from the conversations and must survive recovery.
            val withHistory = (_chats.value + recovered)
                .distinctBy { it.id }
                .sortedByDescending { it.lastMessageAt }
            _chats.value = withHistory
            cache?.save(withHistory)
        }
    }

    /**
     * Rebuilds chat rows from the message history of accounts the friend view does not cover.
     *
     * WhatsApp, Telegram and Messenger all keep a thread because the messages exist, never
     * because a "friendship" row does — this is the same rule: ask `GET /messages/with/:id`
     * (one message, the newest) for every account the app can already see and keep the ones
     * that answer with something. Blocked contacts are skipped: their thread is in the list
     * already and their messages are being held back on purpose.
     */
    private suspend fun recoverFromHistory(knownIds: Set<String>): List<Chat> {
        val me = myId
        if (historyProbedFor == me) return historyPeers.filterNot { it.id in knownIds }
        val usersResult = runCatching { api.allUsers().profiles }
        // A failed directory call must not burn the single attempt: try again next refresh.
        val everyone = usersResult.getOrDefault(emptyList())
        if (usersResult.isFailure) return emptyList()
        historyProbedFor = me
        val candidates = everyone.filter { profile ->
            profile.id.isNotEmpty() && profile.id != me && profile.id !in knownIds &&
                profile.id !in blockedIds()
        }
        if (candidates.isEmpty()) return emptyList()

        val found = coroutineScope {
            candidates.map { profile ->
                async {
                    val last = runCatching { api.conversation(profile.id, limit = 1).messages.lastOrNull() }
                        .getOrNull()
                    profile to last
                }
            }.awaitAll()
        }

        historyPeers = found.mapNotNull { (profile, dto) ->
            if (dto == null) return@mapNotNull null
            rememberName(profile.id, profile)
            Chat(
                id = profile.id,
                title = profile.displayName(),
                avatarUrl = profile.avatarUrl,
                isOnline = profile.isOnline,
                lastMessage = previewOf(dto, profile.id, isGroup = false),
                lastMessageAt = isoMillis(dto.createdAt),
                lastMessageKind = dto.shownKind(profile.id),
                lastMessageUnsealed = dto.toModel(profile.id).reachedServerReadable,
                lastMessageMine = dto.senderId == me,
                lastMessageState = if (dto.senderId == me) {
                    deliveryStateOf(isMine = true, isRead = dto.isRead, deliveredAt = dto.deliveredAt)
                } else {
                    null
                }
            )
        }
        return historyPeers.filterNot { it.id in knownIds }
    }

    /**
     * Another attempt at the messages this phone could not open.
     *
     * The rows stay in the database sealed; only the in-memory list is rebuilt, so a key that has
     * arrived since the screen opened turns a "Waiting for this message" bubble into the real one
     * without re-downloading the history.
     */
    override suspend fun retryLocked(chatId: String) {
        runCatching { loadConversation(chatId) }
    }

    private suspend fun loadConversation(chatId: String) {
        val isGroup = synchronized(conversations) { chatId in groupIds }
        val rows = runCatching {
            if (isGroup) api.groupMessages(chatId, limit = 100).messages
            else api.conversation(chatId, limit = 100).messages
        }.getOrDefault(emptyList())

        // Merge, never replace — the reference's `mergeMessages`. Swapping the whole list for
        // the server's snapshot is what made a message the user had just sent disappear again:
        // the fetch was answered *before* the send landed, so the pending bubble was thrown away
        // and the chat looked frozen until the next reload.
        /*
         * `deleted_for` is filtered here as well as on the server.
         *
         * `GET /messages/with/:id` already drops them, but `GET /groups/:id/messages` does not
         * (`worker/src/routes/groups.ts:370-391` maps every row), so a group message deleted
         * "for me" came back on the next refresh — and stayed back, because the client had
         * nothing left to tell it apart.
         */
        val me = myId
        val visibleRows = rows.filterNot { me.isNotEmpty() && me in it.deletedFor }
        if (isGroup) fetchGroupKeys(chatId, visibleRows)
        forgetDeleted(chatId, visibleRows)
        openSealed(chatId, visibleRows)
        if (isGroup) refreshSecurity(chatId)
        val server = visibleRows.map { it.toModel(chatId) }
        if (rows.size >= CONVERSATION_PAGE && rows.isNotEmpty()) {
            val serverCursor = rows.first().createdAt
            val cachedOldest = messages?.load(me, chatId)?.firstOrNull()?.timestamp?.let(::formatIso)
            val candidate = listOfNotNull(serverCursor, cachedOldest).minOrNull()
            if (candidate != null) {
                olderCursor.compute(chatId) { _, previous ->
                    if (previous == null || candidate < previous) candidate else previous
                }
            }
            olderAvailable[chatId] = true
        } else if (olderCursor[chatId] == null) {
            olderAvailable[chatId] = false
        }
        updateMessages(chatId) { local -> mergeMessages(local, server) }
    }

    /**
     * Local-first merge of two message lists, keyed by `clientMessageId || id` exactly like the
     * reference: the server's row wins (it has the real id, read state and reactions) while a
     * message only the client knows about — anything still in flight — is kept instead of being
     * silently dropped.
     */
    private fun mergeMessages(local: List<Message>, server: List<Message>): List<Message> {
        if (server.isEmpty()) return local
        val merged = LinkedHashMap<String, Message>()
        local.forEach { message -> merged[message.clientMessageId ?: message.id] = message }
        server.forEach { row ->
            val key = row.clientMessageId ?: row.id
            val pending = merged[key]
            merged[key] = if (pending == null || row.id.isNotEmpty()) {
                // Keep a locally known media URL when the server row carries none.
                row.copy(
                    mediaUrl = row.mediaUrl ?: pending?.mediaUrl,
                    thumbnailUrl = row.thumbnailUrl ?: pending?.thumbnailUrl,
                    failed = false
                )
            } else {
                pending
            }
        }
        return merged.values.sortedBy { it.timestamp }.takeLast(MESSAGE_PAGE)
    }

    // ---------------------------------------------------------- conversation

    override fun conversation(chatId: String, chatTitle: String): StateFlow<List<Message>> {
        val stream = stream(chatId)
        // Every time it opens, not only the first: the screen shows whether the other person's
        // keys changed, and that must not depend on an announcement having been caught.
        refreshSecurity(chatId)
        val first = synchronized(requested) { requested.add(chatId) }
        if (first) scope.launch {
            /*
             * Disk first, network second.
             *
             * The order is the whole point: `restoreFromDisk` fills the screen from the last
             * session before a single byte goes over the wire, so opening a chat is instant and
             * an offline open is a normal conversation instead of an empty one. The fetch below
             * then merges the server's rows on top (it never replaces local content).
             */
            runCatching { restoreFromDisk(chatId) }
            runCatching { loadConversation(chatId) }
            restorePending(chatId)
        }
        return stream.asStateFlow()
    }

    /** Paints a conversation from the device, so it opens with history instead of a spinner. */
    private suspend fun restoreFromDisk(chatId: String) {
        val store = messages ?: return
        val owner = tokens.userId.orEmpty()
        if (owner.isBlank() || chatId.isBlank()) return
        val cached = withContext(Dispatchers.IO) {
            runCatching { store.load(owner, chatId) }.getOrDefault(emptyList())
        }
        if (cached.isEmpty()) return
        updateMessages(chatId) { local ->
            if (local.isEmpty()) {
                cached
            } else {
                // Anything already on screen (a socket frame that beat the disk read) wins.
                (local + cached)
                    .distinctBy { it.clientMessageId ?: it.id }
                    .sortedBy { it.timestamp }
                    .takeLast(MESSAGE_PAGE)
            }
        }
    }

    /**
     * Writes a conversation to disk whenever it changes, debounced.
     *
     * Every mutation in this file goes through the state flow returned by [stream] (send,
     * socket frame, read receipt, edit, reaction, delete), so observing the flow is the one
     * place that cannot miss a change — and the one place that does not have to be repeated at
     * twenty call sites. The debounce keeps a burst (a whole refresh, a typing-then-send) to a
     * single file write, and the write itself is atomic inside [MessageStore].
     */
    private fun mirrorToDisk(chatId: String, flow: MutableStateFlow<List<Message>>) {
        val store = messages ?: return
        val job = scope.launch {
            val writeGate = ConversationCacheWriteGate()
            flow.collect { rows ->
                // The initial empty flow is a placeholder until disk restoration; later empty
                // snapshots represent real deletions and must cancel older scheduled writes.
                if (!writeGate.shouldWrite(rows.isEmpty())) return@collect
                val owner = tokens.userId.orEmpty()
                if (owner.isBlank()) return@collect
                val snapshot = rows
                synchronized(writeJobs) {
                    writeJobs.remove(chatId)?.cancel()
                    writeJobs[chatId] = scope.launch {
                        delay(PERSIST_DELAY_MS)
                        withContext(Dispatchers.IO) {
                            runCatching { store.save(owner, chatId, snapshot) }
                        }
                    }
                }
            }
        }
        synchronized(mirrorJobs) { mirrorJobs.remove(chatId)?.cancel(); mirrorJobs[chatId] = job }
    }

    /**
     * Keeps the chat list and the group list on disk, debounced.
     *
     * The caches used to be written in exactly one place: the end of a successful `reload()`.
     * Everything that changes a list between reloads — a message arriving on the socket, a
     * group renamed, a chat pinned, a chat deleted, a conversation started with somebody the
     * server's friend view does not list — lived in memory only, so killing the app rolled the
     * list back to the last reload. Observed from the flows, no change can be missed, and the
     * debounce keeps a burst to one write.
     *
     * [chatsTrusted] / [groupsTrusted] are what keep this honest: a failed refresh produces a
     * partial list, and writing that would delete the cached half of whichever endpoint did
     * answer.
     */
    private fun mirrorLists() {
        val chatStore = cache
        if (chatStore != null) {
            scope.launch {
                _chats.collect { rows ->
                    if (rows.isEmpty() || !chatsTrusted) return@collect
                    val snapshot = rows
                    chatListWrite?.cancel()
                    chatListWrite = scope.launch {
                        delay(LIST_SAVE_DELAY_MS)
                        runCatching { chatStore.save(snapshot) }
                    }
                }
            }
        }
        val groupStore = groupCache
        if (groupStore != null) {
            scope.launch {
                _groups.collect { rows ->
                    if (rows.isEmpty() || !groupsTrusted) return@collect
                    val snapshot = rows
                    groupListWrite?.cancel()
                    groupListWrite = scope.launch {
                        delay(LIST_SAVE_DELAY_MS)
                        runCatching { groupStore.save(snapshot) }
                    }
                }
            }
        }
    }

    /** Drops one conversation from disk (delete chat, leave/delete group). */
    private fun forgetOnDisk(chatId: String) {
        val store = messages ?: return
        val owner = tokens.userId.orEmpty()
        if (owner.isBlank()) return
        synchronized(writeJobs) { writeJobs.remove(chatId)?.cancel() }
        synchronized(mirrorJobs) { mirrorJobs.remove(chatId)?.cancel() }
        scope.launch(Dispatchers.IO) { runCatching { store.clear(owner, chatId) } }
    }

    override fun refreshConversation(chatId: String) {
        scope.launch { runCatching { loadConversation(chatId) } }
    }

    override fun loadOlder(chatId: String) {
        scope.launch {
            val lock = olderLocks.computeIfAbsent(chatId) { Mutex() }
            lock.withLock {
                val cursor = olderCursor[chatId] ?: return@withLock
                if (olderAvailable[chatId] != true) return@withLock
                val group = isGroup(chatId)
                val page = runCatching {
                    if (group) api.groupMessages(chatId, before = cursor, limit = CONVERSATION_PAGE).messages
                    else api.conversation(chatId, before = cursor, limit = CONVERSATION_PAGE).messages
                }.getOrElse { return@withLock }
                if (page.isEmpty()) {
                    olderAvailable[chatId] = false
                    return@withLock
                }
                val previousCursor = cursor
                val nextCursor = page.first().createdAt
                if (group) fetchGroupKeys(chatId, page)
                forgetDeleted(chatId, page)
                openSealed(chatId, page)
                updateMessages(chatId) { local ->
                    mergeMessages(local, page.map { it.toModel(chatId) })
                }
                olderCursor[chatId] = nextCursor.takeIf { it < previousCursor } ?: previousCursor
                olderAvailable[chatId] = page.size >= CONVERSATION_PAGE && nextCursor < previousCursor
            }
        }
    }

    private fun stream(chatId: String): MutableStateFlow<List<Message>> =
        synchronized(conversations) {
            conversations.getOrPut(chatId) {
                // Explicit type argument: `.also {}` breaks the expected-type inference that
                // `getOrPut` would otherwise give `emptyList()`.
                MutableStateFlow<List<Message>>(emptyList()).also { flow -> mirrorToDisk(chatId, flow) }
            }
        }

    override fun openChat(personId: String, title: String, isOnline: Boolean): Chat {
        val existing = _chats.value.firstOrNull { it.id == personId }
        if (existing != null) return existing
        val chat = Chat(
            id = personId,
            title = title,
            isOnline = isOnline,
            lastMessage = "",
            lastMessageAt = 0L
        )
        _chats.update { current -> current + chat }
        return chat
    }

    // --------------------------------------------------------------- sending

    override fun sendMessage(
        chatId: String,
        text: String,
        replyAuthor: String?,
        replyText: String?,
        replyToId: String?,
        statusRef: String?,
        statusType: String?
    ) {
        val body = text.trim()
        if (body.isEmpty()) return
        val ownerId = OutboxOwnerGuard.captureOwner { myId } ?: return
        val localId = newClientId()
        val local = baseMessage(chatId, localId, body).copy(
            replyToId = replyToId,
            replyAuthor = replyAuthor,
            replyText = replyText,
            statusRef = statusRef,
            statusType = statusType
        )
        appendLocal(chatId, local)
        preview(chatId, local, DeliveryState.Sending)
        // Queue write is sealed file I/O: run serially on IO after painting the bubble.
        val accepted = outboxRunner.submit {
            if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@submit
            if (!enqueue(
                OutboxEntry(
                    clientId = localId,
                    chatId = chatId,
                    isGroup = isGroup(chatId),
                    ownerId = ownerId,
                    text = body,
                    replyTo = replyToId,
                    statusRef = statusRef,
                    statusType = statusType
                )
            )) return@submit
            dispatch(chatId, localId, ownerId) { clientId ->
                if (isGroup(chatId)) {
                    sendGroup(chatId, clientId, type = "text", content = body, replyTo = replyToId)
                } else {
                    sendDirect(
                        chatId, clientId, type = "text", content = body, replyTo = replyToId,
                        statusRef = statusRef, statusType = statusType
                    )
                }
            }
        }
        if (!accepted && OutboxOwnerGuard.isStillOwner(ownerId) { myId }) {
            markFailed(chatId, localId, "Couldn't queue the message on this device")
        }
    }

    override fun sendLocation(chatId: String, latitude: Double, longitude: Double) {
        val ownerId = OutboxOwnerGuard.captureOwner { myId } ?: return
        val coords = String.format(java.util.Locale.US, "%.6f,%.6f", latitude, longitude)
        val localId = newClientId()
        val local = baseMessage(chatId, localId, coords).copy(kind = MessageKind.Location)
        appendLocal(chatId, local)
        preview(chatId, local, DeliveryState.Sending)
        // Queued like any other message: sharing a position in a tunnel must not be lost.
        // Queue write is sealed file I/O: run serially on IO after painting the bubble.
        val accepted = outboxRunner.submit {
            if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@submit
            if (!enqueue(
                OutboxEntry(
                    clientId = localId,
                    chatId = chatId,
                    isGroup = isGroup(chatId),
                    ownerId = ownerId,
                    text = coords,
                    type = "location"
                )
            )) return@submit
            dispatch(chatId, localId, ownerId) { clientId ->
                if (isGroup(chatId)) {
                    sendGroup(chatId, clientId, type = "location", content = coords, replyTo = null)
                } else {
                    sendDirect(chatId, clientId, type = "location", content = coords, replyTo = null)
                }
            }
        }
        if (!accepted && OutboxOwnerGuard.isStillOwner(ownerId) { myId }) {
            markFailed(chatId, localId, "Couldn't queue the message on this device")
        }
    }

    /**
     * A text or a position for one person: sealed when both ends have encryption keys, sent as
     * before when one of them has none (an older app).
     *
     * Sealed, the server gets an envelope and nothing else — the kind of message and what it
     * replies to are inside it. Whether to seal is not decided here: [SealedMessaging] answers
     * "unsealed is fine" only for a conversation that was never encrypted, and every failure
     * to seal comes back as an error. An error is a message that was not sent; it is never a
     * reason to send it in the clear.
     */
    private suspend fun sendDirect(
        peerId: String,
        clientId: String,
        type: String,
        content: String,
        replyTo: String?,
        statusRef: String? = null,
        statusType: String? = null
    ): MessageEnvelope {
        val payload = E2eePayload(
            if (type == "location") E2eePayload.LOCATION else E2eePayload.TEXT,
            content, replyTo, statusRef = statusRef, statusType = statusType
        )
        return encryption().sendSealed(peerId, clientId, payload, ::keysChanged) { message ->
            api.sendMessage(
                peerId,
                message.envelope,
                type = SEALED_TYPE,
                clientMessageId = clientId,
                recipientIdentityKey = message.recipientIdentity
            )
        } ?: api.sendMessage(
            peerId, content, type = type, clientMessageId = clientId, replyTo = replyTo,
            statusRef = statusRef, statusType = statusType
        )
    }

    /** The server's answer to an envelope sealed for keys the recipient no longer has. */
    private fun keysChanged(error: Throwable): Boolean = error is ApiException && error.status == 409

    // ----------------------------------------------------------- sealed groups

    /**
     * A text or a position for a group, under the rule of [sendDirect]: sealed when the group is
     * encrypted — every member has keys, or it has been on this phone before — and sent as
     * before only where it never was. An error is a message that was not sent.
     */
    private suspend fun sendGroup(
        groupId: String,
        clientId: String,
        type: String,
        content: String,
        replyTo: String?
    ): MessageEnvelope {
        val payload = E2eePayload(if (type == "location") E2eePayload.LOCATION else E2eePayload.TEXT, content, replyTo)
        val sent = sealingGroup(groupId) {
            encryption().sendGroupSealed(groupId, clientId, payload, groupTransport(groupId)) { message ->
                api.sendGroupMessage(groupId, message.envelope, type = SEALED_TYPE, clientMessageId = clientId, chainId = message.chainId)
            }
        }
        if (sent != null) refreshSecurity(groupId)
        return sent ?: api.sendGroupMessage(groupId, content, type = type, clientMessageId = clientId, replyTo = replyTo)
    }

    /** The server said it cannot keep sealed group messages (an older deployment, or its database is a step behind). */
    private class SealedGroupsUnavailable : RuntimeException()

    /**
     * Runs [seal] for a group and settles the one case that is not the encryption layer's to
     * settle: a server that cannot keep sealed group messages yet. Where nothing was ever sealed
     * in this group on this phone that means "as before" (null). Where something was, it is an
     * error like any other — the message does not go out readable instead.
     */
    private suspend fun <T> sealingGroup(groupId: String, seal: suspend () -> T?): T? = try {
        seal()
    } catch (unavailable: SealedGroupsUnavailable) {
        if (encryption().groupSecurity(groupId) != null) error("the server can't keep encrypted group messages yet")
        null
    }

    /** The server, as far as the chains of one group are concerned. */
    private fun groupTransport(groupId: String) = object : GroupTransport {
        override suspend fun roster(chainId: String?): GroupRoster {
            val answer = try {
                api.groupRoster(groupId, chainId)
            } catch (refusal: ApiException) {
                // 501: the database lacks the table; 404: a deployment from before these routes.
                if (refusal.status == NChatApi.KEYS_NOT_SET_UP || refusal.status == 404) throw SealedGroupsUnavailable()
                throw refusal
            }
            return GroupRoster(
                answer.members.map { RosterMember(it.userId, it.identityKey?.takeIf { key -> key.isNotBlank() }, it.hasKey, it.again) },
                answer.stale
            )
        }

        override suspend fun handOver(chainId: String, keys: List<GroupKey>) = api.handOverGroupKeys(groupId, chainId, keys)

        override fun rosterChanged(error: Throwable): Boolean = error is ApiException && error.status == 409
    }

    /**
     * Asks the server for the chains that [rows] of a group were sealed with and this phone does
     * not hold yet, and takes them in — before the rows are opened, which never touches the
     * network. A chain the server has nothing for (sealed before this account was in the group,
     * or for a phone it no longer uses) is remembered as such, and looked for again only when a
     * later message of it arrives. One that came and does not open here is said to the server,
     * so that its sender hands it over once more.
     */
    private suspend fun fetchGroupKeys(groupId: String, rows: List<MessageDto>) {
        val sealedRows = rows.filter { it.isSealed() && !it.isDeleted && it.groupId == groupId }
        if (sealedRows.isEmpty()) return
        runCatching {
            val messaging = encryption()
            val wanted = messaging.missingGroupKeys(groupId, sealedRows.map { GroupRow(it.senderId, it.content) })
            if (wanted.isEmpty()) return
            // No answer (no network, a server error) is not "none": it is asked again next time.
            val found = api.fetchGroupKeys(groupId, wanted)
            for (chain in wanted) {
                val envelope = found.firstOrNull { it.senderId == chain.senderId && it.chainId == chain.chainId }?.envelope
                when {
                    envelope.isNullOrBlank() -> messaging.noGroupKey(groupId, chain.senderId, chain.chainId)
                    messaging.acceptGroupKey(groupId, chain.senderId, chain.chainId, envelope) -> Unit
                    // Not getting through is not the end of it: the next look at these rows asks again.
                    else -> runCatching {
                        messaging.askGroupKeyAgain(groupId, chain.senderId, chain.chainId) {
                            api.askGroupKeyAgain(groupId, chain.senderId, chain.chainId)
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------- security codes

    /** Since when [chatId] is encrypted on this phone, as far as has been read; null when it is not. */
    private fun encryptedSince(chatId: String): Long? =
        if (isGroup(chatId)) _groupEncryptedSince.value[chatId] else _security.value[chatId]?.since

    /**
     * The encryption layer says that what it knows about [peerId] changed: read it again and
     * pass on what it was and what it is. Only changes that happen while the app runs come this
     * way — one that was there at start-up is on the chat's row, and is not announced again.
     */
    private fun securityChanged(peerId: String) {
        if (peerId.isBlank()) return
        val before = _security.value[peerId]
        readSecurity(peerId)
        val now = _security.value[peerId]
        val callback = onSecurityChanged ?: return
        val chat = _chats.value.firstOrNull { it.id == peerId } ?: Chat(id = peerId, title = nameOf(peerId))
        runCatching { callback(chat, before, now) }
    }

    override fun refreshSecurity(chatId: String) {
        if (chatId.isBlank()) return
        scope.launch(Dispatchers.IO) { if (isGroup(chatId)) readGroupSecurity(chatId) else readSecurity(chatId) }
    }

    /** Since when a group is encrypted on this phone; one read of its sealed storage, off the main thread. */
    private fun readGroupSecurity(groupId: String) {
        val account = myId
        val since = runCatching { encryption().groupSecurity(groupId) }.getOrNull()?.since
        if (account.isBlank() || account != myId) return
        _groupEncryptedSince.update { current -> if (since == null) current - groupId else current + (groupId to since) }
    }

    /** One read of this phone's sealed storage; call it off the main thread. */
    private fun readSecurity(peerId: String) {
        val account = myId
        val known = runCatching { encryption().security(peerId) }.getOrNull()
        // Signed out, or somebody else signed in, while this was read: not theirs to see.
        if (account.isBlank() || account != myId) return
        _security.update { current -> if (known == null) current - peerId else current + (peerId to known) }
    }

    override suspend fun securityCode(chatId: String, key: String): String? = withContext(Dispatchers.Default) {
        runCatching { encryption().securityCode(chatId, key) }.getOrNull()
    }

    override fun acceptSecurityChange(chatId: String, key: String) {
        scope.launch(Dispatchers.IO) {
            runCatching { encryption().acceptChange(chatId, key) }
            readSecurity(chatId)
        }
    }

    override fun setVerified(chatId: String, key: String, verified: Boolean) {
        scope.launch(Dispatchers.IO) {
            val stored = runCatching { encryption().setVerified(chatId, key, verified) }.getOrDefault(false)
            readSecurity(chatId)
            // The code on the screen was for other keys than the contact has now, or the phone
            // could not store the tick. Said, because a tick that silently did not take is worse.
            if (verified && !stored) NcToaster.show("Couldn't mark as verified — check the security code and try again")
        }
    }

    /**
     * A recorded voice note: on disk first, then uploaded, then posted.
     *
     * The old version uploaded before anything was queued, so the only way a voice note could
     * fail was *before* it existed anywhere but memory: in a tunnel the recording was gone, the
     * bubble was red, and the user had to hold the mic again. Now the clip is written to
     * `filesDir/voice-out`, the outbox entry carries its path, and [deliver] uploads it when the
     * phone has a network — which is also what lets the bubble play the pending clip offline.
     */
    override fun sendVoice(
        chatId: String,
        bytes: ByteArray,
        mimeType: String,
        fileName: String,
        durationLabel: String,
        replyAuthor: String?,
        replyText: String?,
        waveform: String?,
        replyToId: String?
    ) {
        if (bytes.isEmpty()) return
        val ownerId = OutboxOwnerGuard.captureOwner { myId } ?: return
        val localId = newClientId()
        val localFile = voiceClips?.save(localId, bytes, extensionFor(mimeType, fileName))
        // A pending clip is playable by its own author straight away (`MediaPlayer` reads a
        // `file://` path exactly like an https one); the uploaded URL replaces it below.
        val localUri = localFile?.let { "file://$it" }
        val local = baseMessage(chatId, localId, "Voice message").copy(
            kind = MessageKind.Voice,
            durationLabel = durationLabel,
            fileName = fileName,
            // The reference keeps the waveform in `thumbnail_url` (`ChatView.tsx:37-60`),
            // so a voice note recorded here draws a real waveform there too.
            thumbnailUrl = waveform,
            mediaUrl = localUri,
            replyToId = replyToId,
            replyAuthor = replyAuthor,
            replyText = replyText
        )
        appendLocal(chatId, local)
        preview(chatId, local, DeliveryState.Sending)

        val entry = OutboxEntry(
            clientId = localId,
            chatId = chatId,
            isGroup = isGroup(chatId),
            ownerId = ownerId,
            text = "Voice message",
            // `voice`, not `audio`: the web client only recognises `message.type === 'voice'`
            // (`ChatView.tsx:130`, `:2207`), so an `audio` row arrives there as a text bubble
            // showing the raw URL.
            type = "voice",
            duration = durationSeconds(durationLabel),
            fileName = fileName,
            thumbnailUrl = waveform,
            localFile = localFile,
            mimeType = mimeType,
            replyTo = replyToId
        )
        if (localFile == null) {
            markFailed(chatId, localId, "Couldn't save the recording on this device")
            return
        }
        // Queue write is file I/O: run serially on IO without stalling the next enqueue.
        val accepted = outboxRunner.submit {
            if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@submit
            if (!enqueue(entry)) return@submit
            // Offline is not a failure — the entry above *is* the send, and `flushOutbox()` (on the
            // way back up) finishes it. The bubble keeps its clock, exactly like a queued text.
            if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId } || !online()) return@submit
            scope.launch(ioDispatcher) { deliver(entry, ownerId) }
        }
        if (!accepted && OutboxOwnerGuard.isStillOwner(ownerId) { myId }) {
            markFailed(chatId, localId, "Couldn't queue the message on this device")
        }
    }

    override fun sendMedia(
        chatId: String,
        kind: MessageKind,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        caption: String?,
        thumbnail: ByteArray?,
        viewOnce: Boolean
    ) {
        sendFile(chatId, kind, caption, fileName, viewOnce = viewOnce) {
            com.nchat.app.core.util.PickedFile(fileName, mimeType, bytes, thumbnail)
        }
    }

    override fun sendPreparedMedia(
        chatId: String,
        kind: MessageKind,
        caption: String?,
        viewOnce: Boolean,
        prepare: suspend () -> com.nchat.app.core.util.PickedFile
    ) {
        sendFile(chatId, kind, caption, shownName = null, viewOnce = viewOnce, prepare = prepare)
    }

    /**
     * A photo, video or document: the bubble first, then the file as [prepare] hands it over.
     *
     * [prepare] is instant for a file that is ready and takes its time for a video that is
     * re-encoded first; either way it runs here, in the repository's own scope, so leaving the
     * conversation does not drop what was being sent.
     */
    private fun sendFile(
        chatId: String,
        kind: MessageKind,
        caption: String?,
        shownName: String?,
        viewOnce: Boolean = false,
        prepare: suspend () -> com.nchat.app.core.util.PickedFile
    ) {
        val ownerId = OutboxOwnerGuard.captureOwner { myId } ?: return
        val localId = newClientId()
        val body = caption?.trim().orEmpty()
        val effectiveViewOnce = viewOnce && !isGroup(chatId) && (kind == MessageKind.Photo || kind == MessageKind.Video)
        val local = baseMessage(chatId, localId, body).copy(
            kind = kind,
            fileName = shownName,
            viewOnce = effectiveViewOnce,
            // The bubble carries a ring from the first byte, so a photo on a slow link looks
            // like something that is happening instead of a message stuck on its clock.
            uploadProgress = 0f
        )
        appendLocal(chatId, local)
        preview(chatId, local, DeliveryState.Sending)

        scope.launch {
            if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
            if (!deliveryGate.tryAcquire(localId)) return@launch
            try {
                val file = try {
                    prepare()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (problem: Exception) {
                    if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
                    setUploadProgress(chatId, localId, null)
                    markFailed(chatId, localId, problem.message?.takeIf { it.isNotBlank() } ?: "couldn't prepare the file")
                    return@launch
                }
                val fileName = file.name
                val mimeType = file.mimeType
                val bytes = file.bytes
                val thumbnail = file.thumbnail
                if (effectiveViewOnce && !online()) {
                    if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
                    setUploadProgress(chatId, localId, null)
                    markFailed(chatId, localId, "View-once media needs a connection and cannot be queued")
                    return@launch
                }
                if (stream(chatId).value.none { it.id == localId }) return@launch
                // In an encrypted conversation the file is sealed before it leaves the phone,
                // so whether this one is has to be settled before anything is uploaded.
                val seals = try {
                    sealsFilesFor(chatId)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
                    setUploadProgress(chatId, localId, null)
                    markFailed(chatId, localId, error.describeSend())
                    return@launch
                }
                if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
                if (seals) {
                    sendSealedMedia(
                        OutboxEntry(
                            clientId = localId,
                            chatId = chatId,
                            isGroup = isGroup(chatId),
                            ownerId = ownerId,
                            text = body,
                            type = kind.wireType(),
                            fileName = fileName,
                            mimeType = mimeType,
                            thumbnailUrl = MediaPreparer.inlinePreview(thumbnail)?.let { SealedMedia.inlineImage(it) }
                        ),
                        bytes,
                        viewOnce = effectiveViewOnce
                    )
                    return@launch
                }
                if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
                // 1) upload the file (and its preview), 2) send a message that points at both.
                val media = runCatching {
                    api.uploadMedia(fileName, mimeType, bytes) { fraction ->
                        if (OutboxOwnerGuard.isStillOwner(ownerId) { myId }) {
                            setUploadProgress(chatId, localId, fraction)
                        }
                    }
                }.getOrElse { error ->
                    if (error is CancellationException) throw error
                    if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
                    setUploadProgress(chatId, localId, null)
                    markFailed(chatId, localId)
                    NcToaster.show("Upload failed — ${error.describeSend()}")
                    return@launch
                }
                if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
                val uploadedUrl = media.url.shareableMediaUrl()
                if (uploadedUrl == null) {
                    setUploadProgress(chatId, localId, null)
                    markFailed(chatId, localId, "The upload did not return a shareable URL")
                    return@launch
                }
                // Phase 2 — persist sent copy into NChat/Media/.../Sent for offline & gallery.
                runCatching {
                    val ctx = com.nchat.app.data.ServiceLocator.appContextForMedia()
                    if (ctx != null) com.nchat.app.data.media.MediaLifecycle.persistSent(
                        context = ctx,
                        db = com.nchat.app.data.ServiceLocator.mediaDatabase,
                        store = com.nchat.app.data.ServiceLocator.mediaStore,
                        ownerId = ownerId,
                        messageId = localId,
                        chatId = chatId,
                        remoteUrl = uploadedUrl,
                        bytes = bytes,
                        fileName = fileName,
                        mimeType = mimeType,
                        senderId = ownerId
                    )
                }
                if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
                // The file is on the server; what is left is a small JSON post, not worth a ring.
                //
                // The bubble switches to the uploaded file immediately instead of waiting for the
                // message row: the sender sees their photo the moment it lands, the same second the
                // ring disappears, rather than a grey gradient until the acknowledgement arrives.
                setUploadProgress(chatId, localId, null)
                updateMessages(chatId) { messages ->
                    messages.map {
                        if (it.id == localId) it.copy(mediaUrl = uploadedUrl) else it
                    }
                }
                val thumb = thumbnail?.let { preview ->
                    if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
                    // `thumb-clip.mp4` would be served back as `image/jpeg` bytes behind an .mp4
                    // name, which confuses players and image loaders alike; give it a .jpg.
                    val stem = fileName.substringBeforeLast('.', fileName)
                    val result = runCatching { api.uploadMedia("thumb-$stem.jpg", "image/jpeg", preview) }
                    val error = result.exceptionOrNull()
                    if (error is CancellationException) throw error
                    result.getOrNull()?.url.shareableMediaUrl()
                }
                val queuedEntry = OutboxEntry(
                    clientId = localId,
                    chatId = chatId,
                    isGroup = isGroup(chatId),
                    ownerId = ownerId,
                    text = body,
                    type = kind.wireType(),
                    mediaUrl = uploadedUrl,
                    thumbnailUrl = thumb,
                    fileName = fileName,
                    fileSize = media.fileSize?.toString()
                )
                if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
                // A view-once file is never put in the durable outbox; retrying it from disk
                // would turn one-time media into persistent local storage.
                if (!effectiveViewOnce && !enqueue(queuedEntry)) return@launch
                var failure: Throwable? = null
                val created = sendWithRetry(onFailure = { failure = it }) {
                    if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) throw CancellationException("account changed")
                    // Same as voice: the URL goes in `content` too, so a client that only reads
                    // `content` (the reference web app) still finds the file.
                    val wireBody = uploadedUrl
                    if (isGroup(chatId)) {
                        api.sendGroupMessage(
                            chatId,
                            wireBody,
                            type = kind.wireType(),
                            clientMessageId = localId,
                            mediaUrl = uploadedUrl,
                            thumbnailUrl = thumb,
                            duration = null
                        )
                    } else {
                        api.sendMessage(
                            chatId,
                            wireBody,
                            type = kind.wireType(),
                            clientMessageId = localId,
                            mediaUrl = uploadedUrl,
                            thumbnailUrl = thumb,
                            fileName = fileName,
                            fileSize = media.fileSize?.toString(),
                            viewOnce = effectiveViewOnce
                        )
                    }
                }
                if (created == null) {
                    OutboxOwnerGuard.handleMediaSendFailure(
                        ownerId = ownerId,
                        currentUserId = { myId },
                        viewOnce = effectiveViewOnce,
                        transient = isTransientSendFailure(failure),
                        hasOutbox = outbox != null,
                        deleteOrphan = { api.deleteMedia(uploadedUrl) },
                        onMarkFailed = { markFailed(chatId, localId, failure?.describeSend()) },
                        onFailAndDequeue = { failAndDequeue(chatId, localId, failure) }
                    )
                    return@launch
                }
                if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
                outbox?.remove(localId)
                replaceLocal(chatId, localId, created.toModel(chatId).copy(state = DeliveryState.Sent))
                previewFromLast(chatId)
            } finally {
                deliveryGate.release(localId)
            }
        }
    }

    /**
     * Forwards a message.
     *
     * Text used to be the only thing that survived: a forwarded photo arrived as an empty
     * bubble, a forwarded voice note as the word "Voice message", because this copied
     * `source.text` and called it a day. The reference re-sends `content`, `type`, `media_url`,
     * `thumbnail_url`, `fileName` and `duration` untouched (`chatService.forwardToUsers`,
     * `:697-737`), which is the only way the recipient gets a photo and not a caption.
     */
    override fun forwardMessage(targetChatId: String, source: Message) {
        // A tombstone has nothing to forward — it would arrive as the words "This message was
        // deleted", which is the one thing forwarding must never do.
        // Nor has a message this phone could not open: its text is a notice, not a message.
        if (source.deleted || source.unreadable) return
        // A sealed file was sealed for the conversation it came from: its address and its key
        // are of no use — and of no business — anywhere else.
        val sealedSource = SealedMedia.parse(source.mediaUrl)
        val media = if (sealedSource != null) null else source.mediaUrl.shareableMediaUrl()
        if (source.kind !in setOf(MessageKind.Text, MessageKind.Location) && media == null && sealedSource == null) {
            NcToaster.show("Send the attachment before forwarding it")
            return
        }
        val ownerId = OutboxOwnerGuard.captureOwner { myId } ?: return
        val voice = source.kind == MessageKind.Voice
        val localId = newClientId()
        val local = baseMessage(targetChatId, localId, source.text).copy(
            kind = source.kind,
            fileName = source.fileName,
            // On this phone the forwarded bubble shows the file it was forwarded from.
            mediaUrl = source.mediaUrl.takeIf { sealedSource != null } ?: media,
            thumbnailUrl = source.thumbnailUrl,
            durationLabel = source.durationLabel,
            forwarded = true
        )
        appendLocal(targetChatId, local)
        preview(targetChatId, local, DeliveryState.Sending)
        val entry = OutboxEntry(
            clientId = localId,
            chatId = targetChatId,
            isGroup = isGroup(targetChatId),
            ownerId = ownerId,
            text = source.text,
            type = source.kind.wireType(),
            mediaUrl = media,
            // A voice message's "thumbnail" is its waveform and travels as it is. A picture's is
            // an address, which is forwarded only when it is one a server may be told.
            thumbnailUrl = if (voice) source.thumbnailUrl?.takeUnless { SealedMedia.carriesKey(it) } else source.thumbnailUrl.shareableMediaUrl(),
            duration = source.durationLabel?.let { durationSeconds(it) },
            fileName = source.fileName
        )
        if (sealedSource == null) {
            val accepted = outboxRunner.submit {
                if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@submit
                if (!enqueue(entry)) return@submit
                if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId } || !online()) return@submit
                scope.launch(ioDispatcher) { deliver(entry, ownerId) }
            }
            if (!accepted && OutboxOwnerGuard.isStillOwner(ownerId) { myId }) {
                markFailed(targetChatId, localId, "Couldn't queue the message on this device")
            }
            return
        }
        // Opened here, the file becomes a file of this phone's like one just picked: it is
        // queued with its content, and delivery seals it anew for the conversation it goes to
        // (or uploads it readable, where that conversation is not encrypted).
        scope.launch {
            if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
            val content = MediaFiles.bytes(source.mediaUrl.orEmpty()).getOrNull()
            if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
            val saved = content?.let { voiceClips?.save(localId, it, sealedSource.extension) }
            if (saved == null) {
                if (OutboxOwnerGuard.isStillOwner(ownerId) { myId }) {
                    markFailed(targetChatId, localId, "couldn't open the attachment to forward it")
                }
                return@launch
            }
            val picture = source.thumbnailUrl?.takeIf { !voice && it.startsWith("file://") }
                ?.let { runCatching { java.io.File(it.removePrefix("file://")).readBytes() }.getOrNull() }
            val ready = entry.copy(
                localFile = saved,
                fileName = source.fileName ?: "file.${sealedSource.extension}",
                mimeType = mimeFor(source.kind, sealedSource.extension),
                thumbnailUrl = if (voice) entry.thumbnailUrl else MediaPreparer.inlinePreview(picture)?.let { SealedMedia.inlineImage(it) }
            )
            val accepted = outboxRunner.submit {
                if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@submit
                if (!enqueue(ready)) return@submit
                if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId } || !online()) return@submit
                scope.launch(ioDispatcher) { deliver(ready, ownerId) }
            }
            if (!accepted && OutboxOwnerGuard.isStillOwner(ownerId) { myId }) {
                markFailed(targetChatId, localId, "Couldn't queue the message on this device")
            }
        }
    }

    /** A type for a file this phone holds only by its kind and its ending. */
    private fun mimeFor(kind: MessageKind, extension: String): String = when (kind) {
        MessageKind.Photo -> if (extension == "png" || extension == "webp" || extension == "gif") "image/$extension" else "image/jpeg"
        MessageKind.Video -> if (extension == "webm") "video/webm" else "video/mp4"
        MessageKind.Voice -> if (extension == "ogg" || extension == "opus") "audio/ogg" else "audio/mp4"
        else -> if (extension == "pdf") "application/pdf" else "application/octet-stream"
    }

    // ------------------------------------------------------------ sealed files

    /**
     * Whether a file sent to [chatId] now is sealed. True starts the session the file's message
     * will be sealed in. Throws when the conversation is encrypted but cannot be sealed for at
     * the moment — then nothing is uploaded, in any form.
     */
    private suspend fun sealsFilesFor(chatId: String): Boolean =
        if (isGroup(chatId)) sealingGroup(chatId) { encryption().willSealGroup(chatId, groupTransport(chatId)) } ?: false
        else encryption().willSeal(chatId)

    /**
     * Seals [content] under a key made for it, uploads the result for the conversation [row]
     * belongs to, and answers the row as it is from then on: its `mediaUrl` is the file's
     * address with the key in the fragment ([SealedMedia]), so a retry — in a moment or after a
     * restart — sends the same file again instead of sealing and uploading another.
     */
    private suspend fun uploadSealedFile(
        row: OutboxEntry,
        content: ByteArray,
        cacheOnDevice: Boolean = true,
        expectedOwnerId: String = row.ownerId
    ): OutboxEntry {
        val owner = expectedOwnerId.ifBlank { row.ownerId }
        check(content.isNotEmpty()) { "the attachment is empty" }
        check(content.size <= E2eeAttachment.MAX_BYTES) { "this file is too large to send encrypted (the limit is 44 MB)" }
        val key = E2eeAttachment.newKey()
        val sealedBytes = withContext(Dispatchers.Default) { E2eeAttachment.seal(key, content) }
        if (!OutboxOwnerGuard.canDeliver(owner, row.ownerId) { myId }) throw CancellationException("account changed")
        val uploaded = try {
            api.uploadSealed(
                sealedBytes,
                forUser = row.chatId.takeIf { !row.isGroup },
                forGroup = row.chatId.takeIf { row.isGroup }
            ) { fraction ->
                if (OutboxOwnerGuard.isStillOwner(owner) { myId }) {
                    setUploadProgress(row.chatId, row.clientId, fraction)
                }
            }
        } catch (refusal: ApiException) {
            // A server that cannot keep sealed files yet (its database is one step behind the
            // code). Waiting will not change that, and the file does not go out readable instead.
            if (refusal.status == NChatApi.KEYS_NOT_SET_UP) error("the server can't store encrypted files yet")
            throw refusal
        }
        if (!OutboxOwnerGuard.canDeliver(owner, row.ownerId) { myId }) throw CancellationException("account changed")
        val url = uploaded.url.shareableMediaUrl()?.takeIf { SealedMedia.isOn(mediaRoot, it) }
            ?: throw IOException("The upload did not return a usable address")
        val address = SealedMedia.address(url, key, content.size.toLong(), SealedMedia.extensionFor(row.mimeType, row.fileName))
        // Ordinary chat media may be kept in NChat's visible media folders. View-once bytes must
        // never enter that durable store — its viewer uses a separate disposable cache path.
        if (cacheOnDevice) MediaFiles.sealedFiles.seed(address, content)
        return row.copy(mediaUrl = address, fileSize = content.size.toString())
    }

    /** What a row whose file is sealed says inside its envelope; null when it holds no sealed file. */
    private fun sealedFilePayload(row: OutboxEntry): E2eePayload? {
        val file = SealedMedia.parse(row.mediaUrl) ?: return null
        val voice = row.type == "voice" || row.type == "audio"
        val pointer = E2eeAttachment.Pointer(
            url = file.url,
            key = file.key,
            size = file.size,
            mime = row.mimeType,
            name = row.fileName,
            duration = row.duration,
            waveform = row.thumbnailUrl.takeIf { voice },
            thumbnail = if (voice) null else SealedMedia.inlineImageBytes(row.thumbnailUrl)
        )
        val type = when (row.type) {
            "image", "photo" -> E2eePayload.PHOTO
            "video" -> E2eePayload.VIDEO
            "voice", "audio" -> E2eePayload.VOICE
            else -> E2eePayload.DOCUMENT
        }
        // A voice message's text is a placeholder for lists that cannot play it, not a caption.
        return E2eePayload(type, if (voice) "" else row.text, row.replyTo, pointer.encode())
    }

    /**
     * Sends the message of a file that is sealed and uploaded. The envelope carries the key, so
     * there is no other form this can go out in: if the conversation answers "unsealed" — which
     * it does not once a session exists — the message is not sent.
     */
    private suspend fun sendSealedFile(row: OutboxEntry, viewOnce: Boolean = false): MessageEnvelope {
        val payload = sealedFilePayload(row) ?: error("the attachment is not available to send")
        if (row.isGroup) {
            return encryption().sendGroupSealed(row.chatId, row.clientId, payload, groupTransport(row.chatId)) { message ->
                api.sendGroupMessage(row.chatId, message.envelope, type = SEALED_TYPE, clientMessageId = row.clientId, chainId = message.chainId)
            } ?: error(E2eeText.NOT_READY)
        }
        return encryption().sendSealed(row.chatId, row.clientId, payload, ::keysChanged) { message ->
            api.sendMessage(
                row.chatId,
                message.envelope,
                type = SEALED_TYPE,
                clientMessageId = row.clientId,
                viewOnce = viewOnce,
                recipientIdentityKey = message.recipientIdentity
            )
        } ?: error(E2eeText.NOT_READY)
    }

    /** A photo, video or document for an encrypted conversation: sealed, uploaded, then sent. */
    private suspend fun sendSealedMedia(entry: OutboxEntry, content: ByteArray, viewOnce: Boolean = false) {
        val chatId = entry.chatId
        val localId = entry.clientId
        if (!OutboxOwnerGuard.isStillOwner(entry.ownerId) { myId }) return
        val row = try {
            uploadSealedFile(entry, content, cacheOnDevice = !viewOnce, expectedOwnerId = entry.ownerId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (!OutboxOwnerGuard.isStillOwner(entry.ownerId) { myId }) return
            setUploadProgress(chatId, localId, null)
            markFailed(chatId, localId, error.describeSend())
            return
        }
        if (!OutboxOwnerGuard.isStillOwner(entry.ownerId) { myId }) return
        setUploadProgress(chatId, localId, null)
        updateMessages(chatId) { messages ->
            messages.map { if (it.id == localId) it.copy(mediaUrl = row.mediaUrl, thumbnailUrl = row.thumbnailUrl) else it }
        }
        if (!OutboxOwnerGuard.isStillOwner(entry.ownerId) { myId }) return
        if (!viewOnce && !enqueue(row)) return
        var failure: Throwable? = null
        val created = sendWithRetry(onFailure = { failure = it }) {
            if (!OutboxOwnerGuard.isStillOwner(entry.ownerId) { myId }) throw CancellationException("account changed")
            sendSealedFile(row, viewOnce)
        }
        if (created == null) {
            OutboxOwnerGuard.handleMediaSendFailure(
                ownerId = entry.ownerId,
                currentUserId = { myId },
                viewOnce = viewOnce,
                transient = isTransientSendFailure(failure),
                hasOutbox = outbox != null,
                // If the message could not be created, the uploaded one-time blob has no recipient:
                // remove it immediately rather than leaving an orphan on the server.
                deleteOrphan = { api.deleteMedia(row.mediaUrl.orEmpty()) },
                // Ordinary media is safely queued; view-once media is deliberately memory-only and fails visibly instead.
                onMarkFailed = { markFailed(chatId, localId, failure?.describeSend()) },
                onFailAndDequeue = { failAndDequeue(chatId, localId, failure) }
            )
            return
        }
        if (!OutboxOwnerGuard.isStillOwner(entry.ownerId) { myId }) return
        outbox?.remove(localId)
        replaceLocal(chatId, localId, created.toModel(chatId).copy(state = DeliveryState.Sent))
        previewFromLast(chatId)
    }

    /** Persist before dispatch; never show an unsaved entry as safely queued. */
    private fun enqueue(entry: OutboxEntry): Boolean {
        if (outbox != null && !outbox.add(entry)) {
            markFailed(entry.chatId, entry.clientId, "Couldn't save the message on this device")
            return false
        }
        return true
    }

    /** Sends the queued row, then swaps the optimistic bubble for the server's. */
    private fun dispatch(
        chatId: String,
        localId: String,
        ownerId: String,
        send: suspend (clientId: String) -> com.nchat.app.network.MessageEnvelope
    ) {
        if (ownerId.isBlank()) return
        scope.launch(ioDispatcher) {
            if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
            if (!deliveryGate.tryAcquire(localId)) return@launch
            try {
                // A reconnect flush or deletion may have removed this entry already.
                if (outbox != null && outbox.find(localId) == null) return@launch
                if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
                /*
                 * Offline is not a failure.
                 *
                 * The entry is already in the outbox (see `sendMessage`), so the message exists:
                 * it just has to wait. Trying three times against a radio that is off, and then
                 * colouring the bubble red with "Message not sent", is the opposite of what a
                 * messenger does — WhatsApp keeps the clock and sends it when the phone is back.
                 * The same rule applies to a transient answer (5xx / 429 / I/O): the queue retries
                 * it, and only the queue's own give-up (MAX_OUTBOX_ATTEMPTS) or a real 4xx marks
                 * the bubble as failed.
                 */
                if (!online()) return@launch

                var failure: Throwable? = null
                val created = sendWithRetry(onFailure = { error -> failure = error }) {
                    if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) throw CancellationException("account changed")
                    send(localId)
                }
                if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch
                if (created == null) {
                    val transient = isTransientSendFailure(failure)
                    if (transient && outbox != null) return@launch
                    // A permanent refusal must not remain queued and be sent later
                    // when the connection returns. The failed bubble stays retryable.
                    if (!transient) failAndDequeue(chatId, localId, failure)
                    else markFailed(chatId, localId, failure?.describeSend())
                    return@launch
                }
                outbox?.remove(localId)
                replaceLocal(chatId, localId, created.toModel(chatId).copy(state = DeliveryState.Sent))
                previewFromLast(chatId)
            } finally {
                deliveryGate.release(localId)
            }
        }
    }

    /**
     * Three attempts with a growing pause — the reference's `retry({maxRetries: 3, backoff})`.
     *
     * Only transient answers are retried: timeouts, rate limits, server errors and I/O failures.
     * Other client errors are refusals, and repeating them delays the warning the user needs.
     */
    private suspend fun sendWithRetry(
        onFailure: (Throwable?) -> Unit = {},
        send: suspend () -> com.nchat.app.network.MessageEnvelope?
    ): MessageDto? {
        var attempt = 0
        while (true) {
            val result = runCatching { send() }
            result.getOrNull()?.message?.let { return it }
            if (result.isSuccess) return null
            val error = result.exceptionOrNull()
            if (error is CancellationException) throw error
            val transient = isTransientSendFailure(error)
            attempt += 1
            if (!transient || attempt >= SEND_ATTEMPTS) {
                // The caller decides whether this is a real failure or "wait for a network".
                onFailure(error)
                return null
            }
            delay(1_000L * attempt)
        }
    }

    /**
     * Sends everything still queued for this account.
     *
     * Safe to call at any time: the worker de-duplicates by `client_message_id`, so a message
     * that actually arrived but whose answer was lost is simply acknowledged, not duplicated.
     */
    fun flushOutbox() {
        val store = outbox ?: return
        val me = OutboxOwnerGuard.captureOwner { myId } ?: return
        scope.launch {
            if (!OutboxOwnerGuard.isStillOwner(me) { myId }) return@launch
            store.all().filter { it.ownerId == me || it.ownerId.isEmpty() }.forEach { entry ->
                if (!OutboxOwnerGuard.isStillOwner(me) { myId }) return@launch
                deliver(entry, expectedOwnerId = me)
            }
        }
    }

    /**
     * Sends one queued entry, uploading its clip first when it has one that never made it.
     *
     * A permanent refusal is surfaced immediately; transient failures stay queued.
     */
    private suspend fun deliver(entry: OutboxEntry, expectedOwnerId: String? = null) = withContext(ioDispatcher) {
        deliverOnIo(entry, expectedOwnerId)
    }

    private suspend fun deliverOnIo(entry: OutboxEntry, expectedOwnerId: String? = null) {
        val activeOwner = expectedOwnerId?.takeIf { it.isNotBlank() } ?: entry.ownerId
        if (!OutboxOwnerGuard.canDeliver(activeOwner, entry.ownerId) { myId }) return
        if (!deliveryGate.tryAcquire(entry.clientId)) return
        try {
            val store = outbox
            // The flush snapshot can be stale after a successful send or deletion.
            val saved = if (store != null) store.find(entry.clientId) ?: return else entry
            if (!OutboxOwnerGuard.canDeliver(activeOwner, saved.ownerId) { myId }) return
            var row = saved.prepareMediaForDelivery() ?: run {
                if (OutboxOwnerGuard.isStillOwner(activeOwner) { myId }) {
                    onDeliveryFailure(saved, IllegalStateException("The attachment is not available to send"))
                }
                return
            }
            if (row != saved && store != null) {
                if (!OutboxOwnerGuard.canDeliver(activeOwner, row.ownerId) { myId }) return
                if (!store.replaceIfPresent(row)) {
                    if (OutboxOwnerGuard.isStillOwner(activeOwner) { myId }) {
                        NcToaster.show("Couldn't update the message queue; check device storage")
                    }
                    return
                }
            }
            /*
             * A file for one person. In an encrypted conversation it is sealed before it is
             * uploaded — a voice note waiting on disk, and equally a file that was forwarded or
             * queued with a readable upload behind it: that one is fetched and sealed anew, so
             * nothing readable is added to a conversation that is encrypted.
             */
            val hasFile = !row.mediaUrl.isNullOrBlank() || !row.localFile.isNullOrBlank()
            var sealedFile = SealedMedia.isSealed(row.mediaUrl)
            if (hasFile && !sealedFile) {
                if (!OutboxOwnerGuard.canDeliver(activeOwner, row.ownerId) { myId }) return
                val prepared = try {
                    if (sealsFilesFor(row.chatId)) {
                        val content = (if (!row.localFile.isNullOrBlank()) voiceClips?.read(row.localFile) else null)
                            ?: row.mediaUrl?.takeIf { it.isNotBlank() }?.let { MediaFiles.bytes(it).getOrThrow() }
                            ?: error("the attachment is not available to send")
                        uploadSealedFile(row, content, expectedOwnerId = activeOwner)
                    } else {
                        null
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (!OutboxOwnerGuard.isStillOwner(activeOwner) { myId }) return
                    setUploadProgress(row.chatId, row.clientId, null)
                    onDeliveryFailure(row, error)
                    return
                }
                if (prepared != null) {
                    if (!OutboxOwnerGuard.canDeliver(activeOwner, row.ownerId) { myId }) return
                    setUploadProgress(row.chatId, row.clientId, null)
                    row = prepared
                    if (store != null && !store.replaceIfPresent(row)) {
                        if (OutboxOwnerGuard.isStillOwner(activeOwner) { myId } && store.find(row.clientId) != null) {
                            NcToaster.show("Couldn't save the uploaded file; check device storage")
                        }
                        return
                    }
                    updateMessages(row.chatId) { messages ->
                        messages.map { if (it.id == row.clientId) it.copy(mediaUrl = row.mediaUrl) else it }
                    }
                    sealedFile = true
                }
            }
            /*
             * A voice note recorded without a network arrives here with its audio on disk and no
             * URL: the upload is part of delivery, not a condition for queueing. Once it succeeds
             * the entry is rewritten with the URL, so a failed post afterwards re-sends the message
             * rather than uploading the same clip again.
             */
            if (row.mediaUrl.isNullOrBlank() && !row.localFile.isNullOrBlank()) {
                if (!OutboxOwnerGuard.canDeliver(activeOwner, row.ownerId) { myId }) return
                val upload = uploadClip(row, expectedOwnerId = activeOwner)
                val media = upload.getOrNull()
                if (media == null) {
                    val error = upload.exceptionOrNull()
                    if (error is CancellationException) throw error
                    if (!OutboxOwnerGuard.isStillOwner(activeOwner) { myId }) return
                    setUploadProgress(row.chatId, row.clientId, null)
                    onDeliveryFailure(row, error)
                    return
                }
                if (!OutboxOwnerGuard.canDeliver(activeOwner, row.ownerId) { myId }) return
                setUploadProgress(row.chatId, row.clientId, null)
                row = row.copy(
                    mediaUrl = media.url,
                    fileSize = media.fileSize?.toString() ?: row.fileSize
                )
                if (store != null && !store.replaceIfPresent(row)) {
                    if (OutboxOwnerGuard.isStillOwner(activeOwner) { myId } && store.find(row.clientId) != null) {
                        NcToaster.show("Couldn't save the uploaded recording; check device storage")
                    }
                    return
                }
                updateMessages(row.chatId) { messages ->
                    messages.map { if (it.id == row.clientId) it.copy(mediaUrl = media.url) else it }
                }
            }
            // A queued media row is replayed exactly like the live send: the URL travels in
            // `content` as well as `media_url`.
            if (!OutboxOwnerGuard.canDeliver(activeOwner, row.ownerId) { myId }) return
            val content = row.mediaUrl?.takeIf { it.isNotBlank() } ?: row.text
            var failure: Throwable? = null
            val response = runCatching {
                if (sealedFile) {
                    sendSealedFile(row)
                } else if (row.isGroup && row.isWords()) {
                    // The queue keeps what was written; it is sealed on the way out.
                    sendGroup(row.chatId, row.clientId, row.type, row.text, row.replyTo)
                } else if (row.isGroup) {
                    api.sendGroupMessage(
                        row.chatId,
                        content,
                        type = row.type,
                        clientMessageId = row.clientId,
                        replyTo = row.replyTo,
                        mediaUrl = row.mediaUrl,
                        // A thumbnail written out as text travels inside sealed messages only.
                        thumbnailUrl = row.thumbnailUrl?.takeUnless { SealedMedia.inlineImageBytes(it) != null },
                        duration = row.duration
                    )
                } else if (row.isSealable()) {
                    // The queue keeps what was written; it is sealed on the way out.
                    sendDirect(
                        row.chatId, row.clientId, row.type, row.text, row.replyTo,
                        statusRef = row.statusRef, statusType = row.statusType
                    )
                } else {
                    api.sendMessage(
                        row.chatId,
                        content,
                        type = row.type,
                        clientMessageId = row.clientId,
                        replyTo = row.replyTo,
                        statusRef = row.statusRef,
                        statusType = row.statusType,
                        mediaUrl = row.mediaUrl,
                        // A thumbnail written out as text travels inside sealed messages only.
                        thumbnailUrl = row.thumbnailUrl?.takeUnless { SealedMedia.inlineImageBytes(it) != null },
                        duration = row.duration,
                        fileName = row.fileName,
                        fileSize = row.fileSize
                    )
                }
            }.also { failure = it.exceptionOrNull() }
            val created = response.getOrNull()?.message
            if (created != null) {
                if (!OutboxOwnerGuard.canDeliver(activeOwner, row.ownerId) { myId }) return
                store?.remove(row.clientId)
                // The server owns the message now; the local clip is only a fallback.
                voiceClips?.delete(row.localFile)
                val model = created.toModel(row.chatId)
                replaceLocal(
                    row.chatId,
                    row.clientId,
                    model.copy(
                        // What a sealed message shows comes out of its envelope alone.
                        mediaUrl = if (model.encrypted || model.unreadable) model.mediaUrl else created.mediaUrl ?: row.mediaUrl,
                        state = DeliveryState.Sent
                    )
                )
                preview(row.chatId, previewOf(row), DeliveryState.Sent)
                return
            }
            val deliveryError = failure
            if (deliveryError is CancellationException) throw deliveryError
            if (!OutboxOwnerGuard.isStillOwner(activeOwner) { myId }) return
            onDeliveryFailure(row, deliveryError)
        } finally {
            deliveryGate.release(entry.clientId)
        }
    }

    /** Uploads the clip an entry still holds locally. [MediaDto] carries the public URL. */
    private suspend fun uploadClip(entry: OutboxEntry, expectedOwnerId: String = entry.ownerId): Result<MediaDto> {
        val owner = expectedOwnerId.ifBlank { entry.ownerId }
        val bytes = voiceClips?.read(entry.localFile)
            ?: return Result.failure(IllegalStateException("The recording is no longer on this device"))
        if (bytes.isEmpty()) {
            return Result.failure(IllegalStateException("The recording is empty"))
        }
        if (!OutboxOwnerGuard.canDeliver(owner, entry.ownerId) { myId }) {
            return Result.failure(CancellationException("account changed"))
        }
        return runCatching {
            api.uploadMedia(
                entry.fileName ?: "voice.m4a",
                entry.mimeType ?: "audio/mp4",
                bytes
            ) { fraction ->
                if (OutboxOwnerGuard.isStillOwner(owner) { myId }) {
                    setUploadProgress(entry.chatId, entry.clientId, fraction)
                }
            }
        }.mapCatching { media ->
            val url = media.url.shareableMediaUrl()
                ?: throw IOException("The upload did not return a shareable URL")
            media.copy(url = url)
        }
    }

    /**
     * One policy for everything that did not reach the server.
     *
     * Offline and transient answers are not failures: the entry stays queued (and its clip
     * stays on disk) so the next flush — a reconnect, a foreground, the next launch — finishes
     * the job. Only a real refusal, or the queue's own give-up, marks the bubble and says why.
     */
    private fun onDeliveryFailure(entry: OutboxEntry, error: Throwable?) {
        val store = outbox
        // A dead radio is not the message's fault, and burning its attempts on it would turn
        // "waiting for a network" into "failed" for somebody who was simply in a lift.
        if (!online()) return
        val transient = isTransientSendFailure(error)
        // Retrying a permanent refusal on every reconnect cannot make it succeed.
        if (!transient) {
            failAndDequeue(entry.chatId, entry.clientId, error)
            return
        }
        val attempts = store?.bumpAttempts(entry.clientId) ?: MAX_OUTBOX_ATTEMPTS
        if (attempts == 0 && store?.find(entry.clientId) != null) {
            NcToaster.show("Couldn't update the message queue; check device storage")
        } else if (attempts >= MAX_OUTBOX_ATTEMPTS) {
            failAndDequeue(entry.chatId, entry.clientId, error)
        }
    }

    /** A failed removal leaves the old entry eligible for a later retry; don't hide that fact. */
    private fun failAndDequeue(chatId: String, clientId: String, error: Throwable?) {
        val reason = if (outbox != null && !outbox.remove(clientId)) {
            "couldn't update the queue; this message may retry later"
        } else {
            error?.describeSend()
        }
        markFailed(chatId, clientId, reason)
    }

    /** Puts queued messages back on screen when a conversation is opened. */
    private fun restorePending(chatId: String) {
        val store = outbox ?: return
        val pending = store.all().filter { it.chatId == chatId && (it.ownerId == myId || it.ownerId.isEmpty()) }
        if (pending.isEmpty()) return
        val known = stream(chatId).value.mapNotNull { it.clientMessageId }.toSet()
        val restored = pending.filterNot { it.clientId in known }.map { entry ->
            Message(
                id = entry.clientId,
                chatId = chatId,
                authorId = myId,
                authorName = myName,
                text = entry.text,
                timestamp = entry.createdAt,
                isMine = true,
                kind = kindOf(entry.type),
                state = DeliveryState.Sending,
                durationLabel = durationLabelOf(entry.duration),
                fileName = entry.fileName,
                thumbnailUrl = entry.thumbnailUrl,
                // Not uploaded yet: play it from the phone. The author hears their own note
                // straight away, offline included, instead of tapping a bubble with no audio.
                mediaUrl = entry.mediaUrl ?: entry.localFile?.let { "file://$it" },
                // A queued reply keeps its quote across a restart; `linkQuotes` fills the text.
                replyToId = entry.replyTo,
                statusRef = entry.statusRef,
                statusType = entry.statusType,
                clientMessageId = entry.clientId
            )
        }
        if (restored.isNotEmpty()) {
            updateMessages(chatId) { messages -> (messages + restored).sortedBy { it.timestamp } }
        }
    }

    /**
     * True while this device has not confirmed the server's message ID.
     *
     * A pending message's `id` *is* the id we minted for the send (`clientMessageId`); once the
     * server answers, the bubble carries the server's id and the client id separately. Edit /
     * react / delete must not be sent to the API before that.
     */
    private fun isPending(chatId: String, messageId: String): Boolean {
        val message = stream(chatId).value.firstOrNull { it.id == messageId } ?: return true
        return message.hasUnconfirmedDelivery()
    }

    /**
     * Marks a pending bubble as failed and says so — a stuck clock with no message is the bug.
     *
     * [detail] is the server's own words when there is one ("server said 403: blocked"), because
     * "not sent" alone leaves the user guessing whether it was the network, the file, or the
     * person on the other end.
     */
    private fun markFailed(chatId: String, localId: String, detail: String? = null) {
        updateMessages(chatId) { messages ->
            // A failed send has no upload in flight: the ring must not survive the failure.
            messages.map { if (it.id == localId) it.copy(failed = true, uploadProgress = null) else it }
        }
        // The chat list quotes this message; it has to say "not sent" too.
        previewFromLast(chatId)
        val reason = detail?.takeIf { it.isNotBlank() }
        NcToaster.show(
            if (reason != null) "Message not sent — $reason"
            else "Message not sent — tap the warning on it to try again"
        )
    }

    /**
     * Reconciles our own message coming back over the socket with the bubble already on screen.
     *
     * Keyed by `client_message_id`, so the echo replaces the pending row instead of appearing as
     * a second copy — and a send whose HTTP answer was lost still ends up looking delivered.
     */
    private fun reconcileOwn(chatId: String, dto: MessageDto) {
        if (chatId.isEmpty()) return
        dto.clientMessageId?.let { outbox?.remove(it) }
        val model = dto.toModel(chatId).copy(state = DeliveryState.Sent, failed = false)
        val key = dto.clientMessageId
        updateMessages(chatId) { messages ->
            val index = messages.indexOfFirst { message ->
                message.id == dto.id || (key != null && message.clientMessageId == key)
            }
            when {
                index >= 0 -> messages.toMutableList().also { it[index] = model }.sortedBy { it.timestamp }
                else -> (messages + model).sortedBy { it.timestamp }
            }
        }
        // The echo carries the server's row: re-derive the list line from the conversation so
        // a voice note keeps its length and a group keeps its "You:".
        previewFromLast(chatId)
    }

    /**
     * Resend a bubble the server never accepted.
     *
     * Uploaded media keep their URL. A failed voice upload can retry only when its own
     * local clip is still available; local-only URIs are never sent to the server.
     */
    override fun retrySend(chatId: String, messageId: String) {
        val ownerId = OutboxOwnerGuard.captureOwner { myId } ?: return
        // Queue read/write is sealed file I/O: run serially on IO, and acquire
        // deliveryGate inside the task so a cancelled scope can never leak it.
        val accepted = outboxRunner.submit {
            if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@submit
            if (!deliveryGate.tryAcquire(messageId)) {
                NcToaster.show("Message is still being sent — try again shortly")
                return@submit
            }
            val entry: OutboxEntry
            try {
                if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@submit
                val message = stream(chatId).value.firstOrNull { it.id == messageId } ?: return@submit
                if (!message.failed) return@submit
                // An older failed send may still have its original queued metadata (for
                // example a generated thumbnail or file size). Preserve it on retry.
                val previous = outbox?.find(messageId)?.takeIf {
                    it.chatId == chatId && (it.ownerId.isEmpty() || it.ownerId == ownerId)
                }
                val mediaUrl = previous?.mediaUrl.shareableMediaUrl() ?: message.mediaUrl.shareableMediaUrl()
                val localClip = previous?.localFile
                    ?: voiceClips?.ownedPathFromUri(message.id, message.mediaUrl)
                if (message.kind !in setOf(MessageKind.Text, MessageKind.Location) &&
                    mediaUrl == null && localClip == null) {
                    NcToaster.show("The attachment is no longer available to retry")
                    return@submit
                }
                entry = previous?.copy(
                    ownerId = ownerId,
                    attempts = 0,
                    mediaUrl = mediaUrl,
                    localFile = localClip,
                    mimeType = previous.mimeType ?: localClip?.let { mimeTypeOf(it) }
                ) ?: OutboxEntry(
                    clientId = message.id,
                    chatId = chatId,
                    isGroup = isGroup(chatId),
                    ownerId = ownerId,
                    text = message.text,
                    type = message.kind.wireType(),
                    mediaUrl = mediaUrl,
                    thumbnailUrl = message.thumbnailUrl,
                    duration = message.durationLabel?.let { durationSeconds(it) },
                    fileName = message.fileName,
                    replyTo = message.replyToId,
                    statusRef = message.statusRef,
                    statusType = message.statusType,
                    localFile = localClip,
                    mimeType = localClip?.let { mimeTypeOf(it) },
                    createdAt = message.timestamp
                )
                if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@submit
                if (!enqueue(entry)) return@submit
                updateMessages(chatId) { list ->
                    list.map { if (it.id == messageId) it.copy(failed = false) else it }
                }
                previewFromLast(chatId)
            } finally {
                deliveryGate.release(messageId)
            }
            if (OutboxOwnerGuard.isStillOwner(ownerId) { myId } && online()) {
                scope.launch(ioDispatcher) { deliver(entry, ownerId) }
            }
        }
        if (!accepted && OutboxOwnerGuard.isStillOwner(ownerId) { myId }) {
            NcToaster.show("Couldn't queue the retry right now — try again shortly")
        }
    }

    // ------------------------------------------------------------ editing etc.

    override fun editMessage(chatId: String, messageId: String, text: String) {
        val body = text.trim()
        if (body.isEmpty()) return
        val original = stream(chatId).value.firstOrNull { it.id == messageId } ?: return
        if (!original.isMine || original.deleted || original.kind != MessageKind.Text) return
        if (original.unreadable) {
            // Sent from another installation: what is on screen is a notice, not the message.
            NcToaster.show("This message can't be edited on this phone")
            return
        }

        if (original.clientMessageId == original.id) {
            // A lost acknowledgement means even a queued message may already be on the server.
            // Editing its retry payload would not edit the existing server row.
            NcToaster.show("Wait until the message is sent before editing it")
            return
        }

        // The existing backend contract has no edit endpoint for sent group messages.
        if (isGroup(chatId)) {
            NcToaster.show("Editing sent group messages isn't supported yet")
            return
        }
        updateMessages(chatId) { messages ->
            messages.map { if (it.id == messageId) it.copy(text = body, isEdited = true) else it }
        }
        previewFromLast(chatId)
        scope.launch {
            val response = runCatching { editDirect(chatId, original, body) }
            val error = response.exceptionOrNull()
            if (error is CancellationException) throw error
            val updated = response.getOrNull()?.message
            if (updated == null) {
                // Don't overwrite a newer change that arrived while this request was in flight.
                updateMessages(chatId) { messages ->
                    messages.map {
                        if (it.id == messageId && it.text == body) {
                            it.copy(text = original.text, isEdited = original.isEdited)
                        } else it
                    }
                }
                previewFromLast(chatId)
                NcToaster.show("Couldn't confirm the edit — ${error?.describeSend() ?: "try again"}")
                return@launch
            }
            updateMessages(chatId) { messages ->
                messages.map { if (it.id == messageId) updated.toModel(chatId) else it }
            }
            previewFromLast(chatId)
            NcToaster.show("Message edited")
        }
    }

    /**
     * The new text of a message to one person, under the rule of [sendDirect]: sealed whenever
     * this conversation is encrypted, and in the clear only where nothing ever was.
     *
     * Whether to seal is decided by what this phone knows about the conversation, never by
     * what the server says the stored message is. A server that passed an encrypted message
     * off as an ordinary one would otherwise be handed its new text in the clear. The other
     * way round costs an edit: a message sent minutes before the chat became encrypted is
     * stored unencrypted, the server will not put an envelope in its place, and the edit fails.
     */
    private suspend fun editDirect(chatId: String, original: Message, text: String): MessageEnvelope {
        // Our own copy of a sealed message is kept under its client id; rows from before
        // client ids existed were never sealed, and the server's id stands in for them.
        val reference = original.clientMessageId?.takeIf { it.isNotBlank() } ?: original.id
        // What a message replies to is part of the sealed content, so it is sealed again.
        val payload = E2eePayload.text(text, original.replyToId, original.statusRef, original.statusType)
        return encryption().sendSealed(chatId, reference, payload, ::keysChanged, editOf = original.id) { message ->
            api.editMessage(original.id, message.envelope, recipientIdentityKey = message.recipientIdentity)
        } ?: api.editMessage(original.id, text)
    }

    override fun toggleReaction(chatId: String, messageId: String, emoji: String) {
        // Optimistic toggle first — the bubble reacts under the finger, no round trip.
        val before = stream(chatId).value.firstOrNull { it.id == messageId }?.reactions ?: emptyList()
        // The state this tap is aiming for: the server applies that state
        // directly, so a retried request can never flip the reaction back.
        val targetOn = before.none { it.emoji == emoji && it.reactedByMe }
        updateMessages(chatId) { messages ->
            messages.map { message ->
                if (message.id != messageId) message
                else message.copy(reactions = message.reactions.toggle(emoji))
            }
        }
        if (isPending(chatId, messageId)) return
        scope.launch {
            val response = runCatching {
                if (isGroup(chatId)) api.reactToGroupMessage(messageId, emoji, targetOn)
                else api.reactToMessage(messageId, emoji, targetOn)
            }
            val updated = response.getOrNull()
            if (updated == null) {
                // The server refused (the message is gone, or the group no longer exists):
                // put the reaction back instead of showing one nobody else can see.
                updateMessages(chatId) { messages ->
                    messages.map { message ->
                        if (message.id != messageId) message
                        else message.copy(reactions = before)
                    }
                }
                NcToaster.show("Couldn't react — ${response.exceptionOrNull()?.describeSend()}")
                return@launch
            }
            updateMessages(chatId) { messages ->
                messages.map { message ->
                    if (message.id != messageId) message
                    else message.copy(reactions = updated.reactions.toModel())
                }
            }
        }
    }

    override fun deleteMessage(chatId: String, messageId: String, forEveryone: Boolean, reportSuccess: Boolean) {
        val target = stream(chatId).value.firstOrNull { it.id == messageId } ?: return
        if (target.hasUnconfirmedDelivery()) {
            // The server may have accepted the message even though its acknowledgement was lost.
            // Without the server ID, removing the outbox row cannot recall the recipient's copy.
            if (forEveryone) {
                NcToaster.show("Delivery is unconfirmed — wait before deleting for everyone")
                return
            }
            // Do not cancel a send while its local request is still running.
            if (!deliveryGate.tryAcquire(messageId)) {
                NcToaster.show("Message is being sent — try deleting it when sending finishes")
                return
            }
            try {
                val queued = outbox?.find(messageId)
                if (outbox != null && !outbox.remove(messageId)) {
                    NcToaster.show("Couldn't remove the queued message from this device")
                    return
                }
                val localClip = queued?.localFile ?: voiceClips?.ownedPathFromUri(messageId, target.mediaUrl)
                voiceClips?.delete(localClip)
                updateMessages(chatId) { messages -> messages.filterNot { it.id == messageId } }
                previewFromLast(chatId)
                if (reportSuccess) NcToaster.show("Removed locally; it may have been sent and could reappear")
            } finally {
                deliveryGate.release(messageId)
            }
            return
        }
        updateMessages(chatId) { messages ->
            if (forEveryone) messages.map { if (it.id == messageId) it.tombstone() else it }
            else messages.filterNot { it.id == messageId }
        }
        previewFromLast(chatId)
        scope.launch {
            val response = runCatching {
                when {
                    isGroup(chatId) && forEveryone -> api.deleteGroupMessageForEveryone(messageId)
                    isGroup(chatId) -> api.deleteGroupMessageForMe(messageId)
                    forEveryone -> api.deleteMessage(messageId)
                    else -> api.deleteMessageForMe(messageId)
                }
            }
            val error = response.exceptionOrNull() ?: run {
                // Deleted on the server: what the phone kept of it goes as well.
                forgetSealed(chatId, target)
                // And for one's own message deleted for everyone, the sealed file itself: nobody
                // is meant to open it again, so the server need not go on holding it.
                if (forEveryone && target.isMine && SealedMedia.isSealed(target.mediaUrl)) {
                    runCatching { api.deleteMedia(target.mediaUrl.orEmpty()) }
                }
                if (reportSuccess) NcToaster.show(if (forEveryone) "Message deleted for everyone" else "Message deleted for you")
                return@launch
            }
            /*
             * The request may have been refused or its response lost. Restore the local view
             * until a later refresh resolves the server state; do not claim the outcome is known.
             */
            updateMessages(chatId) { messages ->
                if (forEveryone) messages.map { if (it.id == messageId) target else it }
                else if (messages.any { it.id == messageId }) messages
                else (messages + target).sortedBy { it.timestamp }
            }
            previewFromLast(chatId)
            NcToaster.show("Couldn't confirm deletion — ${error.describeSend()}")
        }
    }

    // ---------------------------------------------------------------- groups

    override fun createGroup(name: String, description: String, memberIds: List<String>): Group {
        val placeholder = Group(
            id = newClientId(),
            name = name,
            description = description,
            memberCount = memberIds.size + 1,
            avatarEmoji = "👥",
            lastActivity = "Group created",
            lastActivityAt = System.currentTimeMillis()
        )
        _groups.update { listOf(placeholder) + it }
        scope.launch {
            val created = runCatching {
                api.createGroup(name, description.ifBlank { null }, memberIds).group
            }.getOrNull() ?: return@launch
            synchronized(conversations) { groupIds += created.id }
            _groups.update { groups ->
                groups.map { if (it.id == placeholder.id) created.toGroup() else it }
            }
            _chats.update { list ->
                list.map { if (it.id == placeholder.id) created.toChat() else it }
            }
            refresh()
        }
        return placeholder
    }

    override fun addMembers(groupId: String, memberIds: List<String>) {
        if (memberIds.isEmpty()) return
        _groups.update { groups ->
            groups.map {
                if (it.id == groupId) it.copy(memberCount = it.memberCount + memberIds.size) else it
            }
        }
        scope.launch { runCatching { api.addGroupMembers(groupId, memberIds) } }
    }

    override fun renameGroup(groupId: String, name: String) {
        _groups.update { groups -> groups.map { if (it.id == groupId) it.copy(name = name) else it } }
        _chats.update { list -> list.map { if (it.id == groupId) it.copy(title = name) else it } }
        scope.launch { runCatching { api.updateGroup(groupId, name = name) } }
    }

    override fun leaveGroup(groupId: String) {
        _groups.update { groups -> groups.filterNot { it.id == groupId } }
        _chats.update { list -> list.filterNot { it.id == groupId } }
        synchronized(conversations) {
            conversations.remove(groupId)
            groupIds -= groupId
        }
        synchronized(requested) { requested -= groupId }
        forgetOnDisk(groupId)
        scope.launch { runCatching { api.leaveGroup(groupId) } }
    }

    // ------------------------------------------------------------ local state

    override fun setPinned(chatId: String, pinnedValue: Boolean) {
        if (pinnedValue) pinned += chatId else pinned -= chatId
        _chats.update { list ->
            list.map { if (it.id == chatId) it.copy(pinned = pinnedValue) else it }
        }
    }

    override fun setMuted(chatId: String, muted: Boolean) {
        if (muted) localMutes += chatId else localMutes -= chatId
        _chats.update { list ->
            list.map { if (it.id == chatId) it.copy(muted = muted) else it }
        }
        if (isGroup(chatId)) {
            scope.launch { runCatching { api.muteGroup(chatId, muted) } }
        }
    }

    override fun removeMember(groupId: String, userId: String) {
        scope.launch {
            runCatching { api.removeGroupMember(groupId, userId) }
            refresh()
        }
    }

    override fun setMemberRole(groupId: String, userId: String, role: String) {
        scope.launch {
            runCatching { api.setMemberRole(groupId, userId, role) }
            refresh()
        }
    }

    override fun deleteGroup(groupId: String) {
        _chats.update { list -> list.filterNot { it.id == groupId } }
        _groups.update { list -> list.filterNot { it.id == groupId } }
        synchronized(conversations) {
            conversations.remove(groupId)
            groupIds.remove(groupId)
        }
        forgetOnDisk(groupId)
        scope.launch {
            runCatching { api.deleteGroup(groupId) }
            refresh()
        }
    }

    override fun deleteChat(chatId: String) {
        val group = isGroup(chatId)
        _chats.update { list -> list.filterNot { it.id == chatId } }
        synchronized(conversations) { conversations.remove(chatId) }
        synchronized(requested) { requested -= chatId }
        olderCursor.remove(chatId)
        olderAvailable.remove(chatId)
        // Cancel any offline sends first so they cannot resurrect the thread after deletion.
        val queued = if (!group) outbox?.removeConversation(chatId, myId) else emptyList()
        queued?.forEach { entry ->
            entry.localFile?.let { voiceClips?.delete(it) }
        }
        if (!group && queued == null) {
            NcToaster.show("Couldn't safely remove pending messages from the send queue")
        }
        // A direct chat is removed for this account on the server as well as locally; future
        // messages make it reappear. Groups remain server-owned and are not left/deleted here.
        if (!group) scope.launch {
            runCatching { api.clearConversation(chatId) }
                .onSuccess { refresh() }
                .onFailure { error ->
                    NcToaster.show("Couldn't delete chat — ${error.describeSend()}")
                    refresh()
                }
        }
        forgetOnDisk(chatId)
    }

    /**
     * When each chat was last cleared on *this* device.
     *
     * The badge is a server number, but the user's act of reading is local and instantaneous. If
     * a list refresh lands between the tap and `POST /messages/read`, the server still reports the
     * old count and the badge pops back — the "I read it, went back, still unread" report. Anything
     * at or before the mark is treated as read no matter what the server says yet.
     */
    private val readMarks = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Whose marks [readMarks] holds; a different account starts from its own file. */
    @Volatile private var readMarksOwner: String? = null
    /** The one debounced write behind a burst of "read" taps. */
    @Volatile private var readMarksWrite: kotlinx.coroutines.Job? = null

    /** The badge to show: the server's count, minus anything already read here. */
    private fun badgeCount(chatId: String, serverCount: Int, lastMessageAt: Long): Int =
        unreadAfterLocalRead(serverCount, lastMessageAt, readMarks[chatId])

    /**
     * Reads this account's marks from disk once — after that the map is the answer.
     *
     * Called from IO (see `init` and [reload]) so nothing here touches the main thread; a frame
     * drawn before it lands shows the server's count, which is exactly what it shows today.
     */
    private fun refreshReadMarks() {
        val owner = tokens.userId.orEmpty()
        if (owner == readMarksOwner) return
        val kept = if (owner.isBlank()) {
            emptyMap()
        } else {
            runCatching { readMarksStore?.load(owner) }.getOrNull().orEmpty()
        }
        readMarks.clear()
        readMarks.putAll(kept)
        readMarksOwner = owner
    }

    /** Writes the marks behind a short delay: opening five chats writes one file, not five. */
    private fun persistReadMarks() {
        readMarksWrite?.cancel()
        readMarksWrite = scope.launch(Dispatchers.IO) {
            delay(READ_MARKS_WRITE_DELAY_MS)
            val owner = tokens.userId.orEmpty()
            val store = readMarksStore ?: return@launch
            if (owner.isBlank()) return@launch
            if (owner != readMarksOwner) return@launch
            runCatching { store.save(owner, readMarks.toMap()) }
        }
    }

    override fun markRead(chatId: String) {
        // Remembered locally: the server round trip is asynchronous, and a refresh that raced it
        // used to bring the unread badge straight back after a back gesture.
        readMarks[chatId] = System.currentTimeMillis()
        persistReadMarks()
        _chats.update { list ->
            list.map { if (it.id == chatId) it.copy(unreadCount = 0) else it }
        }
        // The Groups tab is a second list with its own badge; leaving it lit after the group was
        // opened made the tab bar claim unread messages that had just been read.
        _groups.update { rows ->
            rows.map { if (it.id == chatId) it.copy(unreadCount = 0) else it }
        }
        scope.launch {
            runCatching {
                if (isGroup(chatId)) api.markGroupRead(chatId)
                else api.markConversationRead(chatId)
            }
        }
    }

    /**
     * Tells the server that direct messages from [senderId] reached this device (2 grey ticks),
     * deduplicating concurrent bursts from the same sender into a single HTTP request.
     */
    private fun acknowledgeDelivered(senderId: String) {
        if (senderId.isBlank() || senderId == myId || isGroup(senderId)) return
        if (!deliveredInFlight.add(senderId)) return
        scope.launch {
            try {
                runCatching { api.markConversationDelivered(senderId) }
            } finally {
                deliveredInFlight.remove(senderId)
            }
        }
    }

    // ------------------------------------------------------- typing/recording

    override fun setTyping(chatId: String, typing: Boolean) {
        if (!typing) {
            typingJobs.remove(chatId)?.cancel()
            scope.launch {
                runCatching {
                    if (isGroup(chatId)) api.sendGroupTyping(chatId, false)
                    else api.sendTyping(chatId, false)
                }
            }
            return
        }
        if (typingJobs[chatId]?.isActive == true) return
        typingJobs[chatId] = scope.launch {
            runCatching {
                if (isGroup(chatId)) api.sendGroupTyping(chatId, true) else api.sendTyping(chatId, true)
            }
            // Typing indicators are ephemeral; re-arm after the debounce window.
            delay(3_000)
        }
    }

    override fun setRecording(chatId: String, recording: Boolean) {
        scope.launch {
            runCatching {
                if (isGroup(chatId)) api.sendGroupRecording(chatId, recording)
                else api.sendRecording(chatId, recording)
            }
        }
    }

    // --------------------------------------------------- Step 5 chat features

    override fun loadDisappearingTimer(chatId: String) {
        if (isGroup(chatId)) return
        scope.launch {
            runCatching { api.getDisappearingTimer(chatId) }.onSuccess { dto ->
                _disappearingTimers.update { it + (chatId to DisappearingTimer.fromSeconds(dto.ttlSeconds)) }
                persistTimers()
            }
        }
    }

    override suspend fun setDisappearingTimer(chatId: String, timer: DisappearingTimer): Result<DisappearingTimer> {
        if (isGroup(chatId)) return Result.failure(IllegalArgumentException("Disappearing timer is for 1:1 chats"))
        return runCatching {
            val dto = api.setDisappearingTimer(chatId, timer.seconds)
            val resolved = DisappearingTimer.fromSeconds(dto.ttlSeconds)
            _disappearingTimers.update { it + (chatId to resolved) }
            persistTimers()
            resolved
        }
    }

    private fun utcNowIso(): String {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return fmt.format(java.util.Date())
    }

    override suspend fun openViewOnce(chatId: String, messageId: String): Result<String> = runCatching {
        val dto = api.openViewOnceMessage(messageId)
        val viewedAt = dto.viewedAt ?: utcNowIso()
        stream(chatId).value.firstOrNull { it.id == messageId }?.let { forgetSealed(chatId, it) }
        updateMessages(chatId) { list ->
            list.map {
                if (it.id == messageId) {
                    it.copy(viewedAt = viewedAt, mediaUrl = null, thumbnailUrl = null, text = "")
                } else {
                    it
                }
            }
        }
        viewedAt
    }

    override fun loadPoll(pollId: String) {
        if (pollId.isBlank()) return
        scope.launch {
            runCatching { api.getPoll(pollId).poll?.toModel() }.onSuccess { poll ->
                if (poll != null) _polls.update { it + (poll.id to poll) }
            }
        }
    }

    // Per-poll keys for E2EE votes (WhatsApp-level: each poll has its own 32-byte key).
    private val pollKeyCache = mutableMapOf<String, ByteArray>()
    override suspend fun createPoll(
        chatId: String,
        question: String,
        options: List<String>,
        allowMultiple: Boolean
    ): Result<Poll> = runCatching {
        val chatType = if (isGroup(chatId)) "group" else "dm"
        val e2eeKey = com.nchat.app.network.E2eePoll.newKey()
        val e2eeKeyId = com.nchat.app.network.encodeBase64(e2eeKey).take(32).replace("/","_").replace("+","-")
        val cleanQ = question.trim()
        val cleanOpts = options.map { it.trim() }.filter { it.isNotEmpty() }
        val env = try {
            val e2eeEnv = api.createE2eePoll(chatType, chatId, cleanQ, cleanOpts, allowMultiple, e2eeKeyId)
            val pid = e2eeEnv.poll?.id ?: e2eeKeyId
            pollKeyCache[pid] = e2eeKey
            com.nchat.app.network.E2eeResourceKeys.putPoll(pid, e2eeKey)
            // Distribute to participants: DM peer or group members
            val recipients = if (chatType == "dm") {
                val peer = if (chatId.contains(":")) chatId.split(":").firstOrNull { it != com.nchat.app.data.ServiceLocator.tokens.userId } ?: chatId else chatId
                listOf(peer)
            } else {
                // Group: distribute to all friends as approximation; server will enforce group membership
                runCatching { com.nchat.app.data.ServiceLocator.friendRepository.friends.value.map { it.id } }.getOrDefault(emptyList())
            }
            if (recipients.isNotEmpty()) runCatching { com.nchat.app.network.E2eeResourceKeys.distributePollKey(pid, e2eeKey, recipients) }
            e2eeEnv
        } catch (_: Exception) {
            api.createPoll(chatType = chatType, chatId = chatId, question = cleanQ, options = cleanOpts, allowMultiple = allowMultiple)
        }
        val poll = env.poll?.toModel() ?: error("Server did not return the created poll")
        if (poll.e2eeEnabled) { pollKeyCache[poll.id] = e2eeKey; com.nchat.app.network.E2eeResourceKeys.putPoll(poll.id, e2eeKey) }
        _polls.update { it + (poll.id to poll) }
        refreshConversation(chatId)
        poll
    }

    override suspend fun votePoll(pollId: String, optionIndices: List<Int>): Result<Poll> = runCatching {
        val pollMeta = _polls.value[pollId] ?: runCatching { api.getPoll(pollId).poll?.toModel() }.getOrNull()
        // Try to get key from cache or fetch via envelope
        var key: ByteArray? = pollKeyCache[pollId] ?: com.nchat.app.network.E2eeResourceKeys.getPoll(pollId)
        if (key == null && pollMeta?.e2eeEnabled == true) {
            key = runCatching { com.nchat.app.network.E2eeResourceKeys.fetchPollKey(pollId) }.getOrNull()
            if (key != null) pollKeyCache[pollId] = key
        }
        val poll = if (pollMeta?.e2eeEnabled == true && key != null) {
            val cipher = com.nchat.app.network.E2eePoll.encryptVote(key, optionIndices) ?: error("Could not encrypt vote")
            api.votePollE2ee(pollId, cipher).poll?.toModel() ?: error("Server did not return updated poll")
        } else {
            api.votePoll(pollId, optionIndices).poll?.toModel() ?: error("Server did not return updated poll")
        }
        _polls.update { it + (poll.id to poll) }
        poll
    }

    override suspend fun closePoll(pollId: String): Result<Poll> = runCatching {
        val poll = api.closePoll(pollId).poll?.toModel()
            ?: error("Server did not return closed poll")
        _polls.update { it + (poll.id to poll) }
        poll
    }

    private fun PollDto.toModel(): Poll = Poll(
        id = id,
        creatorId = creatorId,
        chatType = chatType,
        chatId = chatId,
        question = question,
        options = options.map {
            PollOption(
                index = it.index,
                text = it.text,
                count = it.count,
                votedByMe = it.votedByMe,
                voters = it.voters
            )
        },
        totalVotes = totalVotes,
        allowMultiple = allowMultiple,
        closedAt = closedAt,
        createdAt = createdAt,
        e2eeEnabled = e2eeEnabled,
        e2eeKeyId = e2eeKeyId
    )

    // --------------------------------------------------------------- events

    private fun handleEvent(event: RealtimeEvent) {
        when (event.type) {
            "message:new" -> {
                val row = event.objectOrNull("message") ?: return
                val dto = decodeMessage(row)
                // Our own message coming back over the socket is the server's acknowledgement
                // (the worker broadcasts to both participants). The reference uses exactly this
                // to flip a pending bubble to sent, so a lost or slow HTTP answer can no longer
                // leave the message stuck on the clock.
                if (dto.senderId == myId) {
                    reconcileOwn(dto.receiverId.orEmpty(), dto)
                    return
                }
                // A blocked contact's messages are not shown while the block lasts. Nothing is
                // deleted — the message stays on the server and is there again after Unblock.
                if (dto.senderId in blockedIds()) return
                val chatId = dto.senderId
                ingest(chatId, dto)
                bumpPreview(chatId, dto)
                notifyIncoming(chatId, dto)
                acknowledgeDelivered(chatId)
            }

            "message:edit" -> {
                val row = event.objectOrNull("message") ?: return
                val dto = decodeMessage(row)
                val chatId = if (dto.senderId == myId) dto.receiverId.orEmpty() else dto.senderId
                replaceMessage(chatId, dto)
                previewFromLast(chatId)
            }

            "message:delete" -> {
                /*
                 * A message deleted for everyone keeps its slot with a tombstone, exactly like
                 * the row the next history fetch answers with (`is_deleted` → `deleted = true`).
                 * Removing the bubble here instead made the two views disagree: the live screen
                 * closed the gap, and a second later a refresh put an empty tombstone in it.
                 */
                val id = event.string("messageId") ?: return
                val sender = event.string("sender_id").orEmpty()
                val receiver = event.string("receiver_id").orEmpty()
                val chatId = if (sender == myId) receiver else sender
                tombstoneMessage(chatId, id)
            }

            "message:reaction" -> {
                val id = event.string("messageId") ?: return
                val reactions = event.objectOrNull("reactions") ?: return
                val chatId = otherSide(event)
                updateMessages(chatId) { messages ->
                    messages.map {
                        if (it.id == id) it.copy(reactions = decodeReactions(reactions)) else it
                    }
                }
            }

            "group-message:read" -> {
                // Somebody in the group read up to `read_at`: flip my own ticks past that point.
                val groupId = event.string("group_id") ?: return
                val reader = event.string("reader_id").orEmpty()
                if (reader == myId) return
                updateMessages(groupId) { messages ->
                    messages.map { if (it.isMine) it.copy(state = DeliveryState.Read) else it }
                }
            }

            "message:delivered" -> {
                val receiver = event.string("receiver_id") ?: return
                updateMessages(receiver) { messages ->
                    messages.map { if (it.isMine) it.copy(state = it.state.afterDelivered()) else it }
                }
                _chats.update { list ->
                    list.map {
                        if (it.id == receiver && it.lastMessageMine) {
                            it.copy(lastMessageState = it.lastMessageState?.afterDelivered())
                        } else {
                            it
                        }
                    }
                }
            }

            "disappearing:updated" -> {
                val u1 = event.string("user1_id").orEmpty()
                val u2 = event.string("user2_id").orEmpty()
                val otherId = when (myId) {
                    u1 -> u2
                    u2 -> u1
                    else -> return
                }
                val ttl = event.string("ttl_seconds")?.toIntOrNull() ?: 0
                _disappearingTimers.update { it + (otherId to DisappearingTimer.fromSeconds(ttl)) }
                persistTimers()
            }

            "message:view-once-opened" -> {
                val msgId = event.string("id") ?: return
                val sender = event.string("sender_id").orEmpty()
                val receiver = event.string("receiver_id").orEmpty()
                val viewedAt = event.string("viewed_at") ?: utcNowIso()
                val chatId = if (sender == myId) receiver else sender
                updateMessages(chatId) { list ->
                    list.map {
                        if (it.id == msgId) {
                            it.copy(viewedAt = viewedAt, mediaUrl = null, thumbnailUrl = null, text = "")
                        } else {
                            it
                        }
                    }
                }
            }

            "poll:updated", "poll:closed" -> {
                val pollId = event.string("poll_id") ?: return
                loadPoll(pollId)
            }

            "message:read" -> {
                val reader = event.string("reader_id") ?: return
                updateMessages(reader) { messages ->
                    messages.map { if (it.isMine) it.copy(state = DeliveryState.Read) else it }
                }
                _chats.update { list ->
                    list.map {
                        if (it.id == reader && it.lastMessageMine) it.copy(lastMessageState = DeliveryState.Read) else it
                    }
                }
            }

            "typing" -> {
                val sender = event.string("sender_id") ?: return
                val typing = event.string("is_typing") == "true"
                affectChat(sender) { it.copy(isTyping = typing) }
                if (typing) scheduleTypingExpiry(sender) else cancelTypingExpiry(sender)
            }

            "recording" -> {
                val sender = event.string("sender_id") ?: return
                val recording = event.string("is_recording") == "true"
                affectChat(sender) { it.copy(isRecording = recording) }
            }

            "group-message:new" -> {
                val row = event.objectOrNull("message") ?: return
                val dto = decodeMessage(row)
                val chatId = dto.groupId ?: return
                if (dto.senderId == myId) {
                    reconcileOwn(chatId, dto)
                    return
                }
                if (dto.isSealed()) {
                    // A sealed message may be the first under a chain this phone was not handed
                    // yet: that is fetched first, which is a request, so it happens beside the
                    // stream of events and not in it.
                    scope.launch {
                        fetchGroupKeys(chatId, listOf(dto))
                        ingest(chatId, dto)
                        bumpPreview(chatId, dto)
                        notifyIncoming(chatId, dto)
                        refreshSecurity(chatId)
                    }
                    return
                }
                ingest(chatId, dto)
                bumpPreview(chatId, dto)
                notifyIncoming(chatId, dto)
            }

            "group-message:delete" -> {
                val id = event.string("message_id") ?: return
                val groupId = event.string("group_id") ?: return
                tombstoneMessage(groupId, id)
            }

            "group-message:reaction" -> {
                val id = event.string("message_id") ?: return
                val groupId = event.string("group_id") ?: return
                val reactions = event.objectOrNull("reactions") ?: return
                updateMessages(groupId) { messages ->
                    messages.map {
                        if (it.id == id) it.copy(reactions = decodeReactions(reactions)) else it
                    }
                }
            }

            "group-typing" -> {
                val groupId = event.string("group_id") ?: return
                val typing = event.string("is_typing") == "true"
                val who = event.string("sender_id")?.takeIf { it.isNotBlank() && it != myId }
                affectChat(groupId) { it.copy(isTyping = typing, typingUserId = who) }
                if (typing) scheduleTypingExpiry(groupId) else cancelTypingExpiry(groupId)
            }

            "group-recording" -> {
                val groupId = event.string("group_id") ?: return
                val recording = event.string("is_recording") == "true"
                affectChat(groupId) { it.copy(isRecording = recording) }
            }

            /*
             * Group traffic, applied straight from the payload.
             *
             * The worker already sends the whole object — `group:created` / `group:updated`
             * carry `{ group }` (`worker/src/routes/groups.ts:137`, `:347`) — so a full
             * `refresh()` here was pure latency: 2–3 round trips before a new group (or a
             * rename, or a new member) showed up. Applying the object is instant and, because
             * the existing row's preview/unread state is kept, cannot lose local state.
             */
            "group:created", "group:updated" -> {
                val group = event.objectOrNull("group")?.let { decodeGroup(it) } ?: return
                applyGroup(group)
            }

            "group-member:joined", "group-member:left", "group-member:updated" -> {
                val groupId = event.string("group_id") ?: return
                // The member list arrives without the group's own row, so re-read just that
                // one group (a single GET) instead of reloading every chat and group.
                scope.launch {
                    runCatching { api.group(groupId).group }.getOrNull()?.let { applyGroup(it) }
                }
            }

            "group:deleted" -> {
                val groupId = event.string("group_id") ?: event.string("id") ?: return
                dropGroup(groupId)
            }
        }
    }

    /** Inserts or replaces one group, keeping the local preview/unread state of its chat row. */
    private fun applyGroup(dto: GroupDto) {
        dto.members.forEach { member -> rememberName(member.userId, member.profile) }
        synchronized(conversations) { groupIds += dto.id }
        val group = dto.toGroup()
        _groups.update { list -> list.filterNot { it.id == group.id } + group }
        _chats.update { list ->
            val existing = list.firstOrNull { it.id == dto.id }
            val fresh = dto.toChat()
            val row = if (existing == null) fresh else fresh.copy(
                lastMessage = existing.lastMessage.ifBlank { fresh.lastMessage },
                lastMessageAt = existing.lastMessageAt.takeIf { it > 0L } ?: fresh.lastMessageAt,
                lastMessageKind = if (existing.lastMessage.isBlank()) fresh.lastMessageKind else existing.lastMessageKind,
                lastMessageUnsealed = if (existing.lastMessage.isBlank()) fresh.lastMessageUnsealed else existing.lastMessageUnsealed,
                lastMessageMine = existing.lastMessageMine,
                lastMessageState = existing.lastMessageState,
                unreadCount = existing.unreadCount,
                pinned = existing.pinned,
                muted = existing.muted,
                isTyping = existing.isTyping,
                isRecording = existing.isRecording
            )
            (list.filterNot { it.id == dto.id } + row).sortedByDescending { it.lastMessageAt }
        }
    }

    /** Removes a group the user is no longer in (or that was deleted for everyone). */
    private fun dropGroup(groupId: String) {
        synchronized(conversations) {
            groupIds -= groupId
            conversations.remove(groupId)
            requested.remove(groupId)
        }
        _groups.update { list -> list.filterNot { it.id == groupId } }
        _chats.update { list -> list.filterNot { it.id == groupId } }
    }

    private fun decodeGroup(row: JsonObject): GroupDto? =
        runCatching { NcJson.format.decodeFromJsonElement<GroupDto>(row) }.getOrNull()

    private fun ingest(chatId: String, dto: MessageDto) {
        val model = dto.toModel(chatId)
        if (stream(chatId).value.any { it.id == model.id }) return
        updateMessages(chatId) { (it + model).sortedBy { message -> message.timestamp } }
        trackIncomingMedia(dto, model)
    }

    /**
     * Sets (or clears) the upload percentage on one bubble.
     *
     * Called from OkHttp's writer thread through `ApiClient.upload`; the conversation flow is a
     * `StateFlow`, so the value crosses threads safely and Compose collects it on the main one.
     */
    private fun setUploadProgress(chatId: String, messageId: String, value: Float?) {
        updateMessages(chatId) { messages ->
            messages.map { message ->
                if (message.id == messageId) message.copy(uploadProgress = value) else message
            }
        }
    }

    private fun replaceMessage(chatId: String, dto: MessageDto) {
        if (chatId.isEmpty()) return
        val model = dto.toModel(chatId)
        updateMessages(chatId) { messages ->
            if (messages.none { it.id == model.id }) messages else {
                messages.map { if (it.id == model.id) model else it }
            }
        }
        trackIncomingMedia(dto, model)
    }

    private fun trackIncomingMedia(dto: MessageDto, model: com.nchat.app.data.model.Message) {
        val url = model.mediaUrl?.takeIf { it.isNotBlank() } ?: return
        if (com.nchat.app.network.SealedMedia.isSealed(url)) return
        if (model.isMine) return
        val ctx = com.nchat.app.data.ServiceLocator.appContextForMedia() ?: return
        scope.launch {
            runCatching {
                com.nchat.app.data.media.MediaLifecycle.registerRemote(
                    db = com.nchat.app.data.ServiceLocator.mediaDatabase,
                    ownerId = myId,
                    messageId = model.id,
                    chatId = model.chatId,
                    remoteUrl = url,
                    fileName = model.fileName,
                    mimeType = null,
                    senderId = model.authorId
                )
            }
        }
    }

    /** "Deleted for everyone", applied to the bubble that is on screen right now. */
    private fun tombstoneMessage(chatId: String, messageId: String) {
        if (chatId.isEmpty()) return
        var hit: Message? = null
        updateMessages(chatId) { messages ->
            messages.map { message ->
                if (message.id == messageId && !message.deleted) {
                    hit = message
                    message.tombstone()
                } else {
                    message
                }
            }
        }
        val deleted = hit ?: return
        previewFromLast(chatId)
        forgetSealed(chatId, deleted)
    }

    // --------------------------------------------------------------- helpers

    private fun isGroup(chatId: String): Boolean =
        synchronized(conversations) { chatId in groupIds }

    private fun baseMessage(chatId: String, id: String, text: String) = Message(
        id = id,
        chatId = chatId,
        authorId = myId,
        authorName = myName,
        text = text,
        timestamp = System.currentTimeMillis(),
        isMine = true,
        state = DeliveryState.Sending,
        clientMessageId = id
    )

    private fun appendLocal(chatId: String, message: Message) {
        updateMessages(chatId) { it + message }
    }

    private fun replaceLocal(chatId: String, localId: String, message: Message) {
        updateMessages(chatId) { messages ->
            val withoutLocal = messages.filterNot { it.id == localId }
            /*
             * The server has no `forwarded` column (0001_init.sql), so the flag only ever
             * exists on the device that did the forwarding — keep it across the swap, or the
             * label vanishes the moment the send is acknowledged.
             */
            val wasForwarded = messages.firstOrNull { it.id == localId }?.forwarded == true
            val merged = if (wasForwarded && !message.forwarded) message.copy(forwarded = true) else message
            (withoutLocal + merged).distinctBy { it.id }.sortedBy { it.timestamp }
        }
    }

    /**
     * The single funnel every conversation mutation goes through.
     *
     * Quotes are resolved here rather than at each call site, so it does not matter whether a
     * message arrived over the socket, from history, from disk or from the composer: a reply
     * always ends up with the author and text of the message it points at.
     */
    private fun updateMessages(chatId: String, transform: (List<Message>) -> List<Message>) {
        if (chatId.isEmpty()) return
        stream(chatId).update { current -> linkQuotes(transform(current)) }
    }

    /**
     * Fills in the quote each reply points at.
     *
     * A reply carries only `reply_to` (an id). The conversation it belongs to is right here, so
     * the author and a one-line version of the quoted message can be filled in locally — that is
     * what makes a reply readable instead of an empty "Replying to" strip. A quote whose target
     * is outside the loaded page stays unresolved and renders as a plain "Replied message".
     */
    private fun linkQuotes(messages: List<Message>): List<Message> {
        if (messages.none { it.replyToId != null && it.replyText == null }) return messages
        val byId = messages.associateBy { it.id }
        return messages.map { message ->
            val id = message.replyToId ?: return@map message
            if (message.replyText != null) return@map message
            val quoted = byId[id] ?: return@map message
            message.copy(replyAuthor = quoted.authorName, replyText = quoted.previewBody())
        }
    }

    /**
     * The chat-list line for one of my own sends.
     *
     * Everything the list shows is derived from the *message* now, not from a hand-written
     * string per call site. That is what stops a photo reading "https://…", a voice note
     * saying nothing about its length, and a group never saying who spoke.
     */
    /**
     * Hands a freshly received message to [onIncoming].
     *
     * The chat is read from the list the same event just updated, so the notification carries the
     * real title and the mute flag without another lookup. A message that already arrived as part
     * of a full reload (offline catch-up) never comes through here — that is deliberate, or every
     * reconnect would ring for the whole backlog.
     */
    private fun notifyIncoming(chatId: String, dto: MessageDto) {
        val callback = onIncoming ?: return
        val chat = _chats.value.firstOrNull { it.id == chatId }
        if (chat == null) {
            /*
             * The first message of a conversation this device has never listed (a new friend, or
             * a phone that was closed for a week). Refreshing brings the row in, so the *second*
             * message notifies; without it the chat stayed invisible to the notifier until the
             * app was opened by hand, which is exactly the case a background connection exists to
             * cover.
             */
            scope.launch { runCatching { refresh() } }
            return
        }
        runCatching { callback(chat, dto.toModel(chatId), encryptedSince(chatId)) }
    }

    private fun preview(chatId: String, message: Message, state: DeliveryState) {
        val (sender, _) = previewParts(message, isGroup(chatId))
        val line = previewLine(message, isGroup(chatId))
        _chats.update { list ->
            list.map { chat ->
                if (chat.id != chatId) chat
                else chat.copy(
                    lastMessage = line,
                    lastMessageSender = sender,
                    lastMessageAt = System.currentTimeMillis(),
                    lastMessageKind = message.kind,
                    // Still on its way: the server has not seen it, sealed or not.
                    lastMessageUnsealed = false,
                    lastMessageMine = true,
                    lastMessageState = state,
                    lastMessageFailed = false,
                    isTyping = false,
                    isRecording = false
                )
            }
        }
    }

    /** The chat-list line for a message row that arrived over the socket or in a reload. */
    private fun previewOf(dto: MessageDto, chatId: String, isGroup: Boolean): String =
        previewLine(dto.toModel(chatId), isGroup)

    /** An outbox row replayed from disk, as a message, so previews read the same as live ones. */
    private fun previewOf(entry: OutboxEntry): Message = Message(
        id = entry.clientId,
        chatId = entry.chatId,
        authorId = myId,
        authorName = myName,
        text = entry.text,
        timestamp = entry.createdAt,
        isMine = true,
        kind = kindOf(entry.type),
        durationLabel = durationLabelOf(entry.duration),
        fileName = entry.fileName,
        mediaUrl = entry.mediaUrl,
        thumbnailUrl = entry.thumbnailUrl,
        clientMessageId = entry.clientId
    )

    /**
     * One line of text for the chat list.
     *
     * The row already draws a type icon (`KindIcon`), so the text carries only what the icon
     * cannot say: a voice note's length, a photo's caption, a document's name. Groups are
     * prefixed with who spoke — "You" for our own — the way every messenger does.
     */
    private fun previewLine(message: Message, isGroup: Boolean): String {
        val (sender, body) = previewParts(message, isGroup)
        return if (sender == null) body else "$sender: $body"
    }

    /**
     * The chat-list line, split into who and what.
     *
     * Groups needs both halves separately so the row can draw the name in its own colour; 1:1
     * chats and system rows have no "who" (the title already says it), hence a null sender.
     */
    private fun previewParts(message: Message, isGroup: Boolean): Pair<String?, String> {
        val body = message.previewBody()
        if (!isGroup || message.systemEvent) return null to body
        val sender = if (message.isMine) "You" else message.authorName
        return sender to body
    }

    /** The message's own text, without the group prefix — the model owns the wording. */
    private fun Message.previewBody(): String = snippet()

    /**
     * Rebuilds a chat's list row from its newest remaining message.
     *
     * Deleting or editing the message the list was quoting used to leave the row describing
     * something that no longer exists — the conversation said "This message was deleted"
     * while the list still showed what had been said.
     */
    private fun previewFromLast(chatId: String) {
        val chat = _chats.value.firstOrNull { it.id == chatId } ?: return
        val newest = stream(chatId).value.maxByOrNull { it.timestamp }
        if (newest == null) {
            _chats.update { list ->
                list.map {
                    if (it.id != chatId) it
                    else it.copy(
                        lastMessage = "",
                        lastMessageSender = null,
                        lastMessageAt = 0L,
                        lastMessageKind = MessageKind.Text,
                        lastMessageUnsealed = false,
                        lastMessageMine = false,
                        lastMessageState = null,
                        lastMessageFailed = false
                    )
                }
            }
            return
        }
        val line = previewLine(newest, chat.isGroup)
        _chats.update { list ->
            list.map {
                if (it.id != chatId) it
                else it.copy(
                    lastMessage = line,
                    lastMessageSender = previewParts(newest, chat.isGroup).first,
                    lastMessageAt = newest.timestamp,
                    lastMessageKind = newest.kind,
                    lastMessageUnsealed = newest.reachedServerReadable,
                    lastMessageMine = newest.isMine,
                    lastMessageState = if (newest.isMine) newest.state else null,
                    lastMessageFailed = newest.isMine && newest.failed
                )
            }
        }
        // An edit or a delete that changed the newest message changed the Groups tab too.
        if (chat.isGroup) bumpGroupPreview(chatId, newest)
    }

    /**
     * The Groups tab's row, kept in step with the group's newest message.
     *
     * The tab is a second list of the same conversations, and until now only `/groups` could
     * change it: a message that arrived over the socket moved the Chats row at once and left the
     * group's row saying yesterday's words with yesterday's badge until the next refresh. Both
     * lists are written from here now, from the same message.
     */
    private fun bumpGroupPreview(groupId: String, message: Message?, unreadStep: Int = 0) {
        val line = message?.let { previewLine(it, isGroup = true) }.orEmpty()
        val at = message?.timestamp ?: 0L
        val unsealed = message?.reachedServerReadable == true
        _groups.update { rows ->
            if (rows.none { it.id == groupId }) {
                rows
            } else {
                rows.map { row ->
                    if (row.id != groupId) row
                    else row.copy(
                        lastActivity = line.ifEmpty { row.lastActivity },
                        lastActivityAt = if (at > 0) at else row.lastActivityAt,
                        lastActivityUnsealed = unsealed,
                        unreadCount = row.unreadCount + unreadStep
                    )
                }
            }
        }
    }

    private fun bumpPreview(chatId: String, dto: MessageDto) {
        val isGroupChat = isGroup(chatId)
        val message = dto.toModel(chatId)
        val (sender, _) = previewParts(message, isGroupChat)
        val line = previewLine(message, isGroupChat)
        val unsealed = message.reachedServerReadable
        _chats.update { list ->
            if (list.none { it.id == chatId }) {
                // A message from somebody the server does not list as a friend still deserves
                // a row — `/messages/chats` only knows friends, so without this an incoming
                // chat from anyone else never appeared in the list at all.
                list + Chat(
                    id = chatId,
                    title = nameOf(chatId),
                    isGroup = isGroupChat,
                    lastMessage = line,
                    lastMessageSender = sender,
                    lastMessageAt = isoMillis(dto.createdAt),
                    lastMessageMine = false,
                    lastMessageKind = dto.shownKind(chatId),
                    lastMessageUnsealed = unsealed,
                    unreadCount = 1
                )
            } else {
                list.map { chat ->
                    if (chat.id != chatId) chat
                    else chat.copy(
                        lastMessage = line,
                        lastMessageSender = sender,
                        lastMessageAt = isoMillis(dto.createdAt),
                        lastMessageMine = false,
                        lastMessageState = null,
                        lastMessageKind = dto.shownKind(chatId),
                        lastMessageUnsealed = unsealed,
                        unreadCount = chat.unreadCount + 1,
                        isTyping = false,
                        isRecording = false
                    )
                }
            }
        }

        // The same message, on the Groups tab's row. Groups have badges there too, and they
        // used to wait for a refresh that a closed group chat may never trigger.
        if (isGroupChat) bumpGroupPreview(chatId, message, unreadStep = 1)

        // Newly created rows have no profile yet; fetch one so the row is not "NChat user".
        if (names[chatId] == null) {
            scope.launch {
                val profile = runCatching { api.user(chatId).profile }.getOrNull() ?: return@launch
                rememberName(chatId, profile)
                _chats.update { list ->
                    list.map { chat ->
                        if (chat.id != chatId) chat
                        else chat.copy(
                            title = profile.displayName(),
                            avatarUrl = profile.avatarUrl
                        )
                    }
                }
            }
        }
    }

    private fun affectChat(chatId: String, transform: (Chat) -> Chat) {
        _chats.update { list -> list.map { if (it.id == chatId) transform(it) else it } }
    }

    /** Live "typing" rows, so a stale one can be cleared when the peer goes quiet. */
    private val typingExpiry = mutableMapOf<String, Job>()

    /**
     * "…is typing" that turns itself off.
     *
     * The server relays each `typing` frame as-is and never sends an expiry, so a sender whose
     * phone sleeps mid-sentence (or whose "stopped typing" frame is lost — WebSockets are not
     * reliable) leaves the indicator on forever. WhatsApp expires it for the same reason:
     * the *absence* of new typing frames is what ends it.
     */
    private fun scheduleTypingExpiry(chatId: String) {
        val job = scope.launch {
            delay(TYPING_TTL_MS)
            affectChat(chatId) { it.copy(isTyping = false, isRecording = false) }
        }
        val previous = synchronized(typingExpiry) { typingExpiry.put(chatId, job) }
        previous?.cancel()
    }

    private fun cancelTypingExpiry(chatId: String) {
        synchronized(typingExpiry) { typingExpiry.remove(chatId) }?.cancel()
    }

    private fun rememberName(userId: String, profile: UserDto?) {
        val name = profile?.displayName()
        if (!name.isNullOrBlank()) names[userId] = name
    }

    /** The conversation id (the other user) for a DM event regardless of which side we are. */
    private fun otherSide(event: RealtimeEvent): String {
        val sender = event.string("sender_id").orEmpty()
        val receiver = event.string("receiver_id").orEmpty()
        return if (sender == myId) receiver else sender
    }

    private fun nameOf(userId: String): String =
        names[userId] ?: run {
            val chat = _chats.value.firstOrNull { it.id == userId }
            chat?.title ?: "NChat user"
        }

    private fun decodeMessage(row: JsonObject): MessageDto =
        runCatching { NcJson.format.decodeFromJsonElement<MessageDto>(row) }
            .getOrNull() ?: MessageDto()

    private fun decodeReactions(row: JsonObject): List<Reaction> =
        runCatching { NcJson.format.decodeFromJsonElement<Map<String, List<String>>>(row) }
            .getOrNull()?.toModel() ?: emptyList()

    // --------------------------------------------------------------- mapping

    private fun ChatDto.toChat(): Chat {
        val profileName = profile?.displayName() ?: nameOf(userId)
        rememberName(userId, profile)
        val last = lastMessage
        return Chat(
            id = userId,
            title = profileName,
            avatarUrl = profile?.avatarUrl,
            isOnline = profile?.isOnline == true,
            isGroup = false,
            lastMessage = last?.let { previewOf(it, userId, isGroup = false) }.orEmpty(),
            lastMessageSender = null,
            lastMessageAt = isoMillis(last?.createdAt),
            lastMessageKind = last?.shownKind(userId) ?: MessageKind.Text,
            lastMessageUnsealed = last?.let { it.toModel(userId).reachedServerReadable } == true,
            lastMessageMine = last?.senderId == myId,
            lastMessageState = if (last != null && last.senderId == myId) {
                deliveryStateOf(isMine = true, isRead = last.isRead, deliveredAt = last.deliveredAt)
            } else {
                null
            },
            unreadCount = badgeCount(userId, unreadCount, isoMillis(last?.createdAt))
        )
    }

    private fun GroupDto.toChat(): Chat = Chat(
        id = id,
        title = name,
        avatarEmoji = "👥",
        avatarUrl = avatarUrl,
        isGroup = true,
        lastMessage = lastMessage?.let { previewOf(it.inGroup(id), id, isGroup = true) }.orEmpty(),
        lastMessageSender = lastMessage?.let { previewParts(it.inGroup(id).toModel(id), true).first },
        lastMessageAt = isoMillis(lastMessage?.createdAt ?: createdAt),
        lastMessageKind = lastMessage?.kind() ?: MessageKind.Text,
        lastMessageUnsealed = lastMessage?.let { it.inGroup(id).toModel(id).reachedServerReadable } == true,
        lastMessageMine = lastMessage?.senderId == myId,
        lastMessageState = if (lastMessage != null && lastMessage.senderId == myId) {
            deliveryStateOf(isMine = true, isRead = lastMessage.isRead, deliveredAt = lastMessage.deliveredAt)
        } else {
            null
        },
        unreadCount = badgeCount(id, unreadCount, isoMillis(lastMessage?.createdAt ?: createdAt)),
        muted = members.firstOrNull { it.userId == myId }?.isMuted == true
    )

    private fun GroupDto.toGroup(): Group {
        val roster = members.map { member ->
            GroupMember(
                userId = member.userId,
                name = member.profile?.let { it.fullName ?: it.username ?: it.email ?: "Member" }
                    ?: "Member",
                avatarUrl = member.profile?.avatarUrl,
                role = member.role,
                isMuted = member.isMuted
            )
        }
        return Group(
            id = id,
            name = name,
            description = description.orEmpty(),
            memberCount = if (roster.isEmpty()) 1 else roster.size,
            // The same read-mark rule the chat rows use: a `/groups` answer that raced the
            // back gesture must not light the badge again for messages already read here.
            unreadCount = badgeCount(id, unreadCount, isoMillis(lastMessage?.createdAt ?: createdAt)),
            avatarEmoji = "👥",
            lastActivity = lastMessage?.let { previewOf(it, id, isGroup = true) }.orEmpty(),
            lastActivityAt = isoMillis(lastMessage?.createdAt ?: createdAt),
            // `/groups` already returns every member with their profile; the UI used to
            // ignore it and guess the roster from the friend list instead.
            members = roster,
            createdBy = createdBy,
            myRole = members.firstOrNull { it.userId == myId }?.role,
            lastActivityUnsealed = lastMessage?.let { it.inGroup(id).toModel(id).reachedServerReadable } == true
        )
    }

    /**
     * What a sealed row says, once opened — or the notice that stands in for it.
     *
     * [readable] is false for the notice: an envelope this phone has no key for, because it was
     * sealed for (or sent from) another installation of the app.
     */
    private class Opened(
        val kind: MessageKind,
        val text: String,
        val replyTo: String?,
        val readable: Boolean,
        /** Where the file of a photo, video, voice message or document is, and the key to it. */
        val file: E2eeAttachment.Pointer? = null,
        /** A quoted status carried inside the envelope (see Message.statusRef). */
        val statusRef: String? = null,
        val statusType: String? = null
    )

    private fun MessageDto.isSealed(): Boolean = type.equals(SEALED_TYPE, ignoreCase = true)

    /**
     * A sealed message that belongs in [chatId]: a row of that group, or a row between this
     * account ([me]) and that person. A row that is neither is not opened with anybody's keys.
     */
    private fun MessageDto.isSealedIn(chatId: String, me: String = myId): Boolean {
        if (!isSealed() || isDeleted || chatId.isBlank() || me.isBlank()) return false
        if (groupId != null) return groupId == chatId
        return (senderId == me && receiverId == chatId) || (senderId == chatId && receiverId == me)
    }

    /** A group's row as the group list carries it, which may leave out which group it is of. */
    private fun MessageDto.inGroup(groupId: String): MessageDto = if (this.groupId == null) copy(groupId = groupId) else this

    /** Opens a sealed row of [chatId] with the keys of the conversation it belongs to; null when this phone cannot. */
    private fun MessageDto.revealWith(messaging: SealedMessaging, chatId: String, me: String): E2eePayload? =
        if (groupId != null) messaging.revealGroup(chatId, senderId, id, clientMessageId, senderId == me, content)
        else messaging.reveal(chatId, id, clientMessageId, senderId == me, content)

    /**
     * Opens a sealed row. Whatever happens, the envelope itself is never what gets shown: a row
     * that cannot be opened — or that is sealed where nothing should be, as in a group — is
     * answered with the notice.
     */
    private fun MessageDto.unseal(chatId: String): Opened {
        val me = myId
        val belongs = isSealedIn(chatId, me)
        val payload = if (belongs) runCatching { revealWith(encryption(), chatId, me) }.getOrNull() else null
        if (payload == null) {
            // A message of this conversation that this phone has no key for is what a backup
            // may hold; a row sealed where nothing should be is not.
            if (belongs) runCatching { onCannotShow() }
            return Opened(MessageKind.Text, E2eeText.CANNOT_SHOW, null, readable = false)
        }
        return payload.asOpened()
    }

    private fun E2eePayload.asOpened(): Opened = when (type) {
        E2eePayload.TEXT -> Opened(MessageKind.Text, body, replyTo, readable = true, statusRef = statusRef, statusType = statusType)
        E2eePayload.LOCATION -> Opened(MessageKind.Location, body, replyTo, readable = true, statusRef = statusRef, statusType = statusType)
        E2eePayload.PHOTO -> withFile(MessageKind.Photo)
        E2eePayload.VIDEO -> withFile(MessageKind.Video)
        E2eePayload.VOICE -> withFile(MessageKind.Voice)
        E2eePayload.DOCUMENT -> withFile(MessageKind.Document)
        // Content of a kind a later version introduced.
        else -> Opened(MessageKind.Text, E2eeText.NEEDS_UPDATE, null, readable = false)
    }

    /**
     * For a row that is *not* sealed: what this phone opened under that row's id when it was.
     *
     * An honest server never puts readable content in the place of a sealed message — it
     * refuses the edit that would. So a readable row whose id this phone has a sealed message
     * for is not the message: it is something written over it. The phone shows what it opened,
     * and the row's own words are not used. Null for every ordinary readable row.
     */
    private fun MessageDto.keptSealed(chatId: String): Opened? {
        val me = myId
        if (me.isBlank() || chatId.isBlank() || id.isBlank()) return null
        val payload = runCatching {
            val messaging = encryption()
            when {
                groupId != null -> if (groupId == chatId) messaging.keptInGroup(chatId, senderId, id, clientMessageId, senderId == me) else null
                (senderId == me && receiverId == chatId) || (senderId == chatId && receiverId == me) ->
                    messaging.kept(chatId, id, clientMessageId, senderId == me)
                else -> null
            }
        }.getOrNull() ?: return null
        return payload.asOpened()
    }

    /** A message was deleted: what this phone kept of it — its content and its opened file — goes too. */
    private fun forgetSealed(chatId: String, message: Message) {
        if (!message.encrypted && !SealedMedia.isSealed(message.mediaUrl)) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val messaging = encryption()
                if (isGroup(chatId)) messaging.forgetInGroup(chatId, message.authorId, message.id, message.clientMessageId)
                else messaging.forget(chatId, message.id, message.clientMessageId)
                MediaFiles.sealedFiles.forget(message.mediaUrl)
            }
        }
    }

    /** The same for rows the server marks as deleted: a deletion that happened while this phone was away. */
    private fun forgetDeleted(chatId: String, rows: List<MessageDto>) {
        val deleted = rows.filter { it.isDeleted && it.isSealed() && it.id.isNotBlank() }
        if (deleted.isEmpty()) return
        runCatching {
            val messaging = encryption()
            for (row in deleted) {
                if (row.groupId != null) messaging.forgetInGroup(chatId, row.senderId, row.id, row.clientMessageId)
                else messaging.forget(chatId, row.id, row.clientMessageId)
            }
        }
    }

    /**
     * A sealed message whose content is a file. The message is authentic — it opened — but
     * the address in it is the sender's to choose, so it is checked before anything acts on
     * it: a file that is not on this app's server is not fetched, and the message says so.
     */
    private fun E2eePayload.withFile(kind: MessageKind): Opened {
        val file = attachment?.let { E2eeAttachment.Pointer.decode(it) }?.takeIf { SealedMedia.isOn(mediaRoot, it.url) }
            ?: return Opened(MessageKind.Text, E2eeText.FILE_UNAVAILABLE, null, readable = false)
        return Opened(kind, body, replyTo, readable = true, file = file)
    }

    /**
     * Opens the sealed rows of a page as one unit of work, oldest first, before they are mapped.
     *
     * Opening a message writes to the phone (its content, and the key state that moved on).
     * Done row by row that is a hundred synced writes for a page of history; done here it is
     * one, and [toModel] then finds every row already opened.
     */
    private fun openSealed(chatId: String, rows: List<MessageDto>) {
        val me = myId
        val envelopes = rows.filter { it.isSealedIn(chatId, me) }
        if (envelopes.isEmpty()) return
        runCatching {
            val messaging = encryption()
            messaging.batch {
                for (row in envelopes) row.revealWith(messaging, chatId, me)
            }
        }
    }

    /** The kind to show for a row: a sealed one says what it is only once it is opened. */
    private fun MessageDto.shownKind(chatId: String): MessageKind = if (isSealed()) toModel(chatId).kind else kind()

    /** A queued row that goes out sealed when both ends have keys: a text or a position for one person. */
    private fun OutboxEntry.isSealable(): Boolean = !isGroup && isWords()

    /** A queued row with no file: a text or a position. */
    private fun OutboxEntry.isWords(): Boolean =
        mediaUrl.isNullOrBlank() && localFile.isNullOrBlank() && (type == "text" || type == "location")

    private fun MessageDto.toModel(chatId: String): Message {
        val mine = senderId == myId
        // A sealed message keeps its kind, its text and what it replies to inside the envelope.
        // A readable row in the place of a message this phone opened sealed shows what was opened.
        val opened = when {
            isDeleted -> null
            isSealed() -> unseal(chatId)
            else -> keptSealed(chatId)
        }
        val kind = opened?.kind ?: kind()
        /*
         * Where the file lives.
         *
         * The reference front end never stores a `media_url`: `handleFileUpload` and
         * `sendVoiceMessage` put the uploaded URL in **`content`** and send the type alongside it
         * (`ChatView.tsx:1449-1455`, `:1911-1918`), so every bubble it renders reads
         * `message.media_url || message.content` (`ChatView.tsx:432`, `:2184`, `:2194`).
         *
         * This client writes `media_url` *and* `content`, but a photo / video / voice note that
         * came from the web app carries the URL only in `content`. Taking `media_url` alone left
         * `mediaUrl` null for exactly those messages, which is what painted the empty gradient
         * tile for their photos, a poster-less video and a voice note with nothing to play.
         */
        // A sealed file is carried through the app as its address with the key in the fragment.
        val sealedFile = opened?.file
        val sealedAddress = sealedFile?.let {
            SealedMedia.address(it.url, it.key, it.size, SealedMedia.extensionFor(it.mime, it.name))
        }
        val media = sealedAddress
            ?: mediaUrl?.takeIf { opened == null && it.isNotBlank() }
            ?: content.trim().takeIf { opened == null && kind != MessageKind.Text && it.isPlayableUrl() }
        // Remove any legacy durable copy created by older app versions. View-once media is
        // always fetched into its dedicated disposable cache, never this account media store.
        if (viewOnce) MediaFiles.sealedFiles.forget(sealedAddress ?: media)
        // When `content` *is* the URL there is no caption to print under the bubble.
        val caption = when {
            isDeleted -> "This message was deleted"
            opened != null -> opened.text
            media != null && content.trim() == media -> ""
            else -> content
        }
        return Message(
            id = id,
            chatId = chatId,
            authorId = senderId,
            authorName = if (mine) myName else nameOf(senderId),
            text = caption,
            timestamp = isoMillis(createdAt),
            isMine = mine,
            kind = kind,
            state = deliveryStateOf(isMine = mine, isRead = isRead, deliveredAt = deliveredAt),
            // For a sealed message everything about the file comes out of the envelope; what the
            // row says beside it is the server's word and is not used.
            durationLabel = (if (opened != null) sealedFile?.duration else duration).let { raw ->
                durationLabelOf(raw).takeIf { kind == MessageKind.Voice } ?: raw
            },
            fileName = if (opened != null) sealedFile?.name else fileName,
            mediaUrl = media,
            thumbnailUrl = when {
                opened == null -> thumbnailUrl
                sealedFile == null -> null
                // A voice message keeps its waveform where a picture keeps its thumbnail.
                kind == MessageKind.Voice -> sealedFile.waveform
                // The small picture that came inside the message, on disk for the image views.
                else -> sealedFile.thumbnail?.let { MediaFiles.sealedFiles.thumbnail(sealedAddress, it) }?.let { "file://${it.absolutePath}" }
            },
            reactions = reactions.toModel(),
            // `reply_to` used to be decoded and thrown away, which is why a reply sent from the
            // web arrived here as a bare message. It is kept and resolved against the
            // conversation (`linkQuotes`), so the quote renders on every device.
            // For a sealed message the link is whatever the envelope says, never the row.
            replyToId = if (opened != null) opened.replyTo else replyTo,
            statusRef = if (opened != null) opened.statusRef else statusRef,
            statusType = if (opened != null) opened.statusType else statusType,
            replyText = null,
            isEdited = isEdited,
            clientMessageId = clientMessageId,
            deleted = isDeleted,
            encrypted = opened != null && opened.readable,
            unreadable = opened != null && !opened.readable,
            expiresAt = expiresAt,
            viewOnce = viewOnce,
            viewedAt = viewedAt
        )
    }

    private fun kindOf(type: String): MessageKind = when (type.lowercase()) {
        "image", "photo" -> MessageKind.Photo
        "video" -> MessageKind.Video
        "audio", "voice" -> MessageKind.Voice
        "document", "file" -> MessageKind.Document
        "location" -> MessageKind.Location
        "poll" -> MessageKind.Poll
        else -> MessageKind.Text
    }

    private fun MessageDto.kind(): MessageKind = when (type.lowercase()) {
        "image", "photo" -> MessageKind.Photo
        "video" -> MessageKind.Video
        "audio", "voice" -> MessageKind.Voice
        "document", "file" -> MessageKind.Document
        "location" -> MessageKind.Location
        "poll" -> MessageKind.Poll
        else -> MessageKind.Text
    }

    /** One short sentence for a toast: what the server said, or why the network did not. */
    private fun Throwable.describeSend(): String = when (this) {
        // A member of the group the user had verified has other keys now: say who.
        is E2eeClient.MemberHeld ->
            "${nameOf(memberId)}'s security code changed. Open your chat with them, check the notice, then send it again"
        is ApiException -> "server said $status: $message"
        is IOException -> "no connection"
        else -> message ?: javaClass.simpleName
    }

    /**
     * File extension for a recorded clip, from its MIME type where possible.
     *
     * The worker stores the object under a key built from the file name's extension and serves
     * it back with the recorded Content-Type, so an `.m4a` name with `audio/mp4` is the pair
     * players and browsers both recognise.
     */
    private fun extensionFor(mimeType: String, fileName: String): String {
        val fromName = fileName.substringAfterLast('.', "").lowercase()
        if (fromName in setOf("m4a", "mp4", "aac", "ogg", "opus", "webm", "wav", "3gp", "amr")) {
            return fromName
        }
        return when {
            mimeType.contains("mp4", true) || mimeType.contains("aac", true) -> "m4a"
            mimeType.contains("ogg", true) -> "ogg"
            mimeType.contains("opus", true) -> "opus"
            mimeType.contains("webm", true) -> "webm"
            mimeType.contains("wav", true) -> "wav"
            else -> "m4a"
        }
    }

    /** The reverse, for a clip whose extension is all a retry has to go on. */
    private fun mimeTypeOf(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "mp4", "m4a", "aac" -> "audio/mp4"
        "ogg" -> "audio/ogg"
        "opus" -> "audio/opus"
        "webm" -> "audio/webm"
        "wav" -> "audio/wav"
        "3gp" -> "audio/3gpp"
        "amr" -> "audio/amr"
        else -> "audio/mp4"
    }

    /** `02:07` → `"127"`. The wire carries seconds, like the reference's `duration`. */
    private fun durationSeconds(label: String): String {
        val parts = label.split(":")
        val seconds = if (parts.size == 2) {
            (parts[0].toIntOrNull() ?: 0) * 60 + (parts[1].toIntOrNull() ?: 0)
        } else {
            parts.lastOrNull()?.toIntOrNull() ?: 0
        }
        return seconds.toString()
    }

    /** Wire seconds → the `m:ss` label the bubble prints. */
    private fun durationLabelOf(value: String?): String? {
        if (value.isNullOrBlank()) return null
        if (value.contains(':')) return value
        val seconds = value.toIntOrNull() ?: return value
        return "%d:%02d".format(Locale.US, seconds / 60, seconds % 60)
    }

    /** Whether this string is something a media player / image loader can actually open. */
    private fun String.isPlayableUrl(): Boolean =
        startsWith("http://", ignoreCase = true) ||
            startsWith("https://", ignoreCase = true) ||
            startsWith("file://", ignoreCase = true) ||
            startsWith("content://", ignoreCase = true)

    private fun MessageKind.wireType(): String = when (this) {
        MessageKind.Photo -> "image"
        MessageKind.Video -> "video"
        // `voice`, never `audio`: the web client keys its whole voice bubble off
        // `message.type === 'voice'` (`ChatView.tsx:130`, `:2207`), and an `audio` row falls
        // through to the text branch, which prints the media URL as the message body.
        MessageKind.Voice -> "voice"
        MessageKind.Document -> "document"
        MessageKind.Location -> "location"
        MessageKind.Poll -> "poll"
        MessageKind.Text -> "text"
    }

    private fun Map<String, List<String>>.toModel(): List<Reaction> = entries
        .filter { it.value.isNotEmpty() }
        .map { (emoji, users) ->
            Reaction(emoji = emoji, count = users.size, reactedByMe = myId in users)
        }

    private fun List<Reaction>.toggle(emoji: String): List<Reaction> {
        val existing = firstOrNull { it.emoji == emoji }
        return when {
            existing == null -> this + Reaction(emoji, 1, reactedByMe = true)
            existing.reactedByMe -> {
                val remaining = existing.count - 1
                if (remaining <= 0) filterNot { it.emoji == emoji }
                else map {
                    if (it.emoji == emoji) it.copy(count = remaining, reactedByMe = false) else it
                }
            }

            else -> map {
                if (it.emoji == emoji) it.copy(count = it.count + 1, reactedByMe = true) else it
            }
        }
    }

    /** The reference's tombstone: the row stays so the conversation keeps its shape. */
    private fun Message.tombstone(): Message = copy(
        text = "This message was deleted",
        kind = MessageKind.Text,
        reactions = emptyList(),
        replyAuthor = null,
        replyText = null,
        fileName = null,
        durationLabel = null,
        forwarded = false,
        deleted = true
    )

    private fun UserDto.displayName(): String =
        fullName?.takeIf { it.isNotBlank() }
            ?: username?.takeIf { it.isNotBlank() }?.let { "@$it" }
            ?: email?.substringBefore('@')
            ?: "NChat user"

    /**
     * A server timestamp as UTC epoch milliseconds.
     *
     * One pattern used to be accepted here and everything else became 0 — see [IsoTime], which
     * now reads every shape the API and SQLite produce. 0 still means "no timestamp", and the
     * screens draw nothing rather than 1970.
     */
    private fun isoMillis(value: String?): Long = IsoTime.parse(value)

    private fun formatIso(value: Long): String = synchronized(ISO) { ISO.format(java.util.Date(value)) }

    /** Human summary of a failed call, for the banner above the list — never a host. */
    private fun Result<*>.describe(): String = com.nchat.app.core.util.UserMessages.cause(exceptionOrNull())

    private companion object {
        /**
         * Messages kept per conversation in memory.
         *
         * The server pages 100 at a time, but the disk cache holds 300 — a merge that clamped
         * back to 100 would throw away history the user could see a moment earlier, which is
         * the opposite of what a local store is for.
         */
        const val MESSAGE_PAGE = 300
        const val CONVERSATION_PAGE = 100
        /** How long a change waits before it is written, so a burst costs one file write. */
        const val PERSIST_DELAY_MS = 400L
        /** Same idea for the two list caches, which change less often. */
        const val LIST_SAVE_DELAY_MS = 700L
        /** Read marks: a burst of opened chats is one sealed write, not one per chat. */
        const val READ_MARKS_WRITE_DELAY_MS = 800L
        /** Per-chat settings change rarely; one write behind a delay is plenty. */
        const val SETTINGS_WRITE_DELAY_MS = 600L
        const val SEND_ATTEMPTS = 3
        /** The reference gives up on a queued message after five tries. */
        const val MAX_OUTBOX_ATTEMPTS = 5
        /** `type` of a row whose `content` is a sealed envelope. */
        const val SEALED_TYPE = "e2ee"

        val ISO = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }
}

/**
 * Synchronous owner-capture and verification guards shared across deferred
 * outbox enqueue, dispatch, and delivery paths so an account switch or logout
 * can never stamp an old message with an empty or new account ID.
 */
internal object OutboxOwnerGuard {
    fun captureOwner(currentUserId: () -> String): String? =
        currentUserId().takeIf { it.isNotBlank() }

    fun isStillOwner(expectedOwnerId: String, currentUserId: () -> String): Boolean =
        expectedOwnerId.isNotBlank() && currentUserId() == expectedOwnerId

    fun canDeliver(expectedOwnerId: String, entryOwnerId: String, currentUserId: () -> String): Boolean {
        if (!isStillOwner(expectedOwnerId, currentUserId)) return false
        return entryOwnerId.isEmpty() || entryOwnerId == expectedOwnerId
    }

    /**
     * Handles a failed media message creation after upload: guards ownership both before
     * and after best-effort view-once orphan deletion, rethrows [CancellationException],
     * preserves non-cancellation delete errors, and dispatches the failure policy.
     */
    suspend fun handleMediaSendFailure(
        ownerId: String,
        currentUserId: () -> String,
        viewOnce: Boolean,
        transient: Boolean,
        hasOutbox: Boolean,
        deleteOrphan: suspend () -> Unit,
        onMarkFailed: () -> Unit,
        onFailAndDequeue: () -> Unit
    ) {
        if (!isStillOwner(ownerId, currentUserId)) return
        if (viewOnce && !transient) {
            try {
                deleteOrphan()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Best-effort orphan cleanup; preserve normal failure handling below.
            }
            if (!isStillOwner(ownerId, currentUserId)) return
        }
        if (transient && hasOutbox && !viewOnce) return
        if (viewOnce || transient) onMarkFailed()
        else onFailAndDequeue()
    }
}

/**
 * Single-consumer bounded FIFO runner for outbox disk/persistence work on [Dispatchers.IO].
 * Tasks are queued synchronously in caller order under [lock] and drained sequentially
 * by at most one worker coroutine on [dispatcher]:
 * - An explicit [workerReserved] / [workerToken] ownership flag (never [Job.isActive] alone)
 *   prevents replacing either an unstarted [CoroutineStart.LAZY] worker or a cancelling worker
 *   whose `finally` cleanup has not yet completed.
 * - An isolated [CancellationException] thrown by an individual task does not kill the
 *   consumer while its coroutine and [scope] remain active.
 * - Direct consumer [Job] cancellation releases the reservation only after cleanup finishes,
 *   then restarts a single replacement worker if queued tasks remain.
 * - Scope cancellation or [close] terminates permanently, clears queued entries, and makes
 *   subsequent [submit] calls return `false` so unconsumed tasks can never accumulate.
 */
internal class SerialOutboxRunner(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxQueueSize: Int = DEFAULT_MAX_QUEUE_SIZE,
    private val onError: ((Throwable) -> Unit)? = null,
    private val onRejected: (() -> Unit)? = null,
    private val beforeWorkerStart: ((Job) -> Unit)? = null,
    private val beforeWorkerRelease: (() -> Unit)? = null
) {
    private val lock = Any()
    private val queue = ArrayDeque<suspend () -> Unit>()
    private var workerJob: Job? = null
    private var workerToken: Any? = null
    private var workerReserved = false
    private var closed = false

    fun submit(task: suspend () -> Unit): Boolean {
        var accepted = false
        val reservation = synchronized(lock) {
            if (closed || !scope.isActive || queue.size >= maxQueueSize) {
                null
            } else {
                queue.addLast(task)
                accepted = true
                reserveWorkerLocked()
            }
        }
        startReservation(reservation)
        if (!accepted) onRejected?.invoke()
        return accepted
    }

    fun close() {
        val toCancel = synchronized(lock) {
            closed = true
            queue.clear()
            workerJob
        }
        toCancel?.cancel()
    }

    internal fun currentWorker(): Job? = synchronized(lock) { workerJob }

    internal fun queuedCount(): Int = synchronized(lock) { queue.size }

    private fun reserveWorkerLocked(): Pair<Any, Job>? {
        if (closed || !scope.isActive || workerReserved) return null
        val token = Any()
        val self = scope.launch(context = dispatcher, start = CoroutineStart.LAZY) {
            try {
                while (coroutineContext.isActive) {
                    val task = synchronized(lock) {
                        if (closed) {
                            queue.clear()
                            null
                        } else {
                            queue.removeFirstOrNull()
                        }
                    } ?: break
                    try {
                        task()
                    } catch (cancelled: CancellationException) {
                        if (!coroutineContext.isActive) throw cancelled
                        // Isolated task cancellation: continue draining subsequent FIFO tasks.
                    } catch (error: Throwable) {
                        val handler = coroutineContext[CoroutineExceptionHandler]
                        if (onError != null) onError.invoke(error)
                        else handler?.handleException(coroutineContext, error)
                    }
                }
            } finally {
                beforeWorkerRelease?.invoke()
                startReservation(releaseAndMaybeReserveNext(token))
            }
        }
        workerReserved = true
        workerToken = token
        workerJob = self
        return token to self
    }

    private fun releaseAndMaybeReserveNext(token: Any): Pair<Any, Job>? = synchronized(lock) {
        if (workerToken !== token) return@synchronized null
        workerReserved = false
        workerToken = null
        workerJob = null
        if (!scope.isActive || closed) {
            closed = true
            queue.clear()
            null
        } else if (queue.isNotEmpty()) {
            reserveWorkerLocked()
        } else {
            null
        }
    }

    private fun startReservation(reservation: Pair<Any, Job>?) {
        if (reservation == null) return
        val (token, job) = reservation
        job.invokeOnCompletion {
            // Guarantees reservation release even if a LAZY job is cancelled before start() runs.
            // If finally already ran, workerToken !== token and this is a no-op.
            startReservation(releaseAndMaybeReserveNext(token))
        }
        beforeWorkerStart?.invoke(job)
        job.start()
    }

    companion object {
        const val DEFAULT_MAX_QUEUE_SIZE = 512
    }
}
