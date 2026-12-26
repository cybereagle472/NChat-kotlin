package com.nchat.app.data.repository

import android.content.Context
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import com.nchat.app.core.util.IsoTime
import com.nchat.app.core.util.historyAfterRefresh
import com.nchat.app.core.designsystem.NcToaster
import androidx.compose.runtime.Immutable
import com.nchat.app.data.calls.GroupCallSession
import com.nchat.app.data.calls.WebRtcEngine
import com.nchat.app.data.calls.WebRtcFactory
import com.nchat.app.data.model.ActiveCall
import com.nchat.app.data.model.CallRecord
import com.nchat.app.data.model.CallState
import com.nchat.app.network.CallDto
import com.nchat.app.network.ApiException
import com.nchat.app.network.GroupCallParticipantDto
import com.nchat.app.network.NChatApi
import com.nchat.app.network.NChatSocket
import com.nchat.app.network.NcJson
import com.nchat.app.network.RealtimeEvent
import com.nchat.app.network.TokenStore
import com.nchat.app.core.util.CrashLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive
import org.webrtc.EglBase
import org.webrtc.VideoTrack
import java.util.Locale

/** How long a group-call invite stays on screen before it gives up on its own. */
private const val GROUP_INVITE_TTL_MS = 45_000L

/** How often the SFU path asks who is publishing. Cheap enough to be a tick, robust as a tick. */
private const val SFU_REFRESH_MS = 3_000L

/**
 * Calls, both directions, against the Cloudflare worker — signalling **and** media.
 *
 * The protocol is REST + realtime (`worker/src/routes/calls.ts`), and the media half is
 * [WebRtcEngine]:
 *
 * - caller: `POST /calls { receiver_id, call_type, offer_sdp }` → `{ call }`, and the callee's
 *   personal room receives `call:incoming` with the call plus `caller_profile` (`calls.ts:66`);
 * - callee answers: `POST /calls/:id/answer { answer_sdp }` → the caller receives
 *   `call:answered { callId, answer_sdp }`;
 * - both: ICE candidates go out through `POST /calls/:id/signal { candidate }` and arrive as
 *   `call:signal { callId, from, candidate }`;
 * - either side ends it: `POST /calls/:id/end { status, duration }` → `call:ended`;
 * - `GET /calls/history` feeds the History tab, `GET /calls/turn-credentials` supplies the
 *   Cloudflare TURN servers used when a direct path is impossible.
 *
 * The state machine is deliberately explicit — [CallState.Ringing] → [CallState.Connecting] →
 * [CallState.Live] → [CallState.Ended] — because the reference's hardest-won lesson is that
 * "answered" and "connected" are different things (`CallModal.tsx` keeps
 * `everConnectedRef`, a 20 s connecting timeout and a 6 s disconnect grace for exactly this).
 * A call that never connects is reported as failed instead of sitting on "Connecting…".
 */
/** One participant of a group call, as the overlay draws them. */
/** A ringing group call — rendered by [com.nchat.app.feature.chats.GroupCallInviteDialog]. */
@Immutable
data class GroupCallInvite(
    val callId: String,
    val groupId: String,
    val groupName: String,
    val fromName: String,
    val video: Boolean = false
)

@Immutable
data class GroupCallPeer(
    val id: String,
    val name: String,
    /** That participant's audio is flowing. */
    val connected: Boolean = false
)

enum class GroupCallState { Connecting, Live, Ended }

/** The group call this app is in. Null when there is none. */
@Immutable
data class GroupCallUi(
    val id: String,
    val groupId: String,
    val groupName: String,
    /** This is a video call: tiles are shown and our camera is publishing. */
    val video: Boolean = false,
    /** Participant id → their camera, as it arrives. Empty tiles fall back to the avatar. */
    val videos: Map<String, VideoTrack> = emptyMap(),
    val peers: List<GroupCallPeer> = emptyList(),
    val state: GroupCallState = GroupCallState.Connecting,
    val micMuted: Boolean = false,
    val speakerOn: Boolean = true,
    val startedAt: Long = 0L,
    val note: String? = null
) {
    val connectedCount: Int get() = peers.count { it.connected }
}

interface CallRepository {
    /** What the live call is doing right now — null when no call is connected. */
    val quality: StateFlow<com.nchat.app.data.calls.CallQuality?>

    val history: StateFlow<List<CallRecord>>

    /** The group call in progress, or null. Drives [com.nchat.app.feature.chats.GroupCallOverlay]. */
    val groupCall: StateFlow<GroupCallUi?>

    /**
     * Starts a group call (`POST /group-calls`) and joins it.
     *
     * A server without the route answers 404/405; that is reported as "group calls aren't enabled
     * on this server" instead of ringing into nothing.
     */
    fun startGroupCall(groupId: String, groupName: String, video: Boolean)

    /**
     * A group call somebody else started, waiting for an answer — `group-call:incoming` from the
     * worker's `routes/groupCalls.ts`. Unlike 1:1 calling this is not a phone-style ring: joining
     * is a tap, and there is nothing to answer if you'd rather stay in the chat.
     */
    val groupInvite: StateFlow<GroupCallInvite?>

    /** Joins the call behind [groupInvite] (`POST /group-calls/:id/join`) and clears the invite. */
    fun joinInvitedGroupCall()

    /** Ignores the invite. The call goes on without us. */
    fun dismissGroupInvite()

    /** Leaves the group call: tells the server, closes every peer, and clears the screen. */
    fun leaveGroupCall()

    fun toggleGroupMic()

    /** Our camera in a group video call, for the small self-view tile. Null on a voice call. */
    val groupLocalVideoTrack: StateFlow<VideoTrack?>

    /** The EGL context the group tiles must render with. */
    val groupEglContext: EglBase.Context?

    /** Front/back swap during a group video call. */
    fun flipGroupCamera()

    /** The call this app is ringing/connected in, or null. Drives the call screen. */
    val active: StateFlow<ActiveCall?>

    /** Our camera, for the call screen's preview renderer. Null when there is no video. */
    val localVideoTrack: StateFlow<VideoTrack?>

    /** The far end's camera, for the full-screen renderer. */
    val remoteVideoTrack: StateFlow<VideoTrack?>

    /** The EGL context the renderers must be initialised with; null when media is down. */
    val eglContext: EglBase.Context?

    fun refresh()

    /**
     * Opens the call behind a tapped notification.
     *
     * A notification is a snapshot: by the time the shade is tapped the call may already be over,
     * or the app may have been killed and never seen `call:incoming` at all. So this asks the
     * server and only claims the screen when the call is still ringing and addressed to this
     * device — never a stale ringing screen the user cannot get rid of.
     *
     * @return true when the call screen was opened; false when there was nothing left to open.
     */
    suspend fun openFromNotification(callId: String): Boolean

    /** Start an outgoing call and show the ringing screen (`POST /calls`). */
    fun dial(personId: String, name: String, avatarUrl: String?, video: Boolean)

    /** Answer the incoming call on screen (offer → `POST /calls/:id/answer`). */
    fun answer()

    /** Decline the incoming call; the caller sees "Declined". */
    fun decline()

    /** Hang up / cancel a ringing call. */
    fun hangUp()

    /** Clear a finished call from the screen. */
    fun dismiss()

    fun setMicMuted(muted: Boolean)

    fun setSpeaker(on: Boolean)

    fun flipCamera()
}

class RemoteCallRepository(
    private val api: NChatApi,
    private val tokens: TokenStore,
    private val socket: NChatSocket,
    private val scope: CoroutineScope,
    private val context: Context,
    private val notifications: com.nchat.app.data.notifications.NcNotifications? = null,
    /**
     * The call list as this phone last saw it — see
     * [com.nchat.app.data.local.CallHistoryStore]. Without it the tab opened empty and said "No
     * calls yet" until the server answered, and said it for good with no network.
     */
    private val store: com.nchat.app.data.local.CallHistoryStore? = null
) : CallRepository {

    private val _history = MutableStateFlow<List<CallRecord>>(emptyList())
    override val history: StateFlow<List<CallRecord>> = _history.asStateFlow()

    /** Whose calls [_history] holds; a different account starts from its own file. */
    @Volatile private var historyOwner: String? = null

    init {
        // Disk first, then the server's copy replaces it — the same order the chats use.
        scope.launch(Dispatchers.IO) { runCatching { loadKeptHistory() } }
    }

    private fun loadKeptHistory() {
        val owner = tokens.userId.orEmpty()
        if (owner == historyOwner) return
        val kept = if (owner.isBlank()) emptyList() else {
            runCatching { store?.load(owner) }.getOrNull().orEmpty()
        }
        if (kept.isNotEmpty()) _history.value = kept
        historyOwner = owner
    }

    private val _active = MutableStateFlow<ActiveCall?>(null)
    override val active: StateFlow<ActiveCall?> = _active.asStateFlow()

    private val _localVideoTrack = MutableStateFlow<VideoTrack?>(null)
    override val localVideoTrack: StateFlow<VideoTrack?> = _localVideoTrack.asStateFlow()

    private val _remoteVideoTrack = MutableStateFlow<VideoTrack?>(null)
    override val remoteVideoTrack: StateFlow<VideoTrack?> = _remoteVideoTrack.asStateFlow()

    override val eglContext: EglBase.Context? get() = engine?.eglContext

    /*
     * Live call quality.
     *
     * Twice a second the engine is asked for one statistics snapshot; [CallQualityReader] turns two
     * snapshots into a bitrate and one into loss/jitter/round-trip. When the call ends the averages
     * go to the server with the device and network — numbers, never content — so a bad network can
     * be recognised afterwards instead of guessed at.
     */
    private val _quality = MutableStateFlow<com.nchat.app.data.calls.CallQuality?>(null)
    override val quality: StateFlow<com.nchat.app.data.calls.CallQuality?> = _quality.asStateFlow()

    @Volatile
    private var statsJob: Job? = null

    @Volatile
    private var lastSnapshot: com.nchat.app.data.calls.CallQualityReader.Snapshot? = null

    @Volatile
    private var statsStartedAt = 0L

    @Volatile
    private var qualitySamples = 0

    @Volatile
    private var qualitySumOut = 0L

    @Volatile
    private var qualitySumIn = 0L

    @Volatile
    private var qualityWorstRtt = 0

    @Volatile
    private var qualityLast: com.nchat.app.data.calls.CallQuality? = null

    /** The rung the video is on, and how many good samples in a row the line has produced. */
    @Volatile
    private var videoProfile: com.nchat.app.data.calls.VideoProfile =
        com.nchat.app.data.calls.VideoProfile.HD

    @Volatile
    private var goodStreak = 0

    private val myId: String get() = tokens.userId.orEmpty()

    // --------------------------------------------------------------- call state

    /*
     * Cross-thread state.
     *
     * The app-wide coroutine scope runs on `Dispatchers.Default` and socket events arrive on
     * their own thread, so every field the call machine shares is volatile, and the candidate
     * queue is lock-guarded: an ICE candidate produced while `POST /calls` was still in flight
     * must not be lost to a data race.
     */
    @Volatile
    private var engine: WebRtcEngine? = null

    @Volatile
    private var callId: String? = null

    /** The caller's offer, held between `call:incoming` and the Answer tap. */
    @Volatile
    private var pendingOffer: JsonObject? = null

    @Volatile
    private var pendingSFrameKey: ByteArray? = null

    /** Candidates gathered before the server gave us a call id. */
    private val pendingCandidates = mutableListOf<JsonObject>()

    // ---------------------------------------------------------------- group calls

    private val _groupCall = MutableStateFlow<GroupCallUi?>(null)
    private val _groupInvite = MutableStateFlow<GroupCallInvite?>(null)
    private val _groupLocalVideo = MutableStateFlow<VideoTrack?>(null)
    override val groupLocalVideoTrack: StateFlow<VideoTrack?> = _groupLocalVideo.asStateFlow()
    override val groupEglContext: EglBase.Context? get() = groupSession?.renderContext
    override val groupInvite: StateFlow<GroupCallInvite?> = _groupInvite.asStateFlow()
    override val groupCall: StateFlow<GroupCallUi?> = _groupCall.asStateFlow()

    private var groupSession: GroupCallSession? = null

    /** The SFU path, when a call is too large for direct connections. Never both. */
    private var sfuSession: com.nchat.app.data.calls.SfuGroupSession? = null
    private var sfuPollJob: Job? = null
    private var groupMicMuted = false
    private var groupCallId: String? = null
    /** Signals that arrived before the session existed (the join response races the socket). */
    private val earlyGroupSignals = mutableListOf<Pair<String, JsonObject>>()

    private var dialJob: Job? = null
    private var answerJob: Job? = null
    private var ringJob: Job? = null
    private var connectingJob: Job? = null
    private var disconnectJob: Job? = null
    private var dismissJob: Job? = null
    @Volatile
    private var everConnected = false
    /** Guards against a second teardown of the same call. */
    @Volatile
    private var terminated = false

    private var turnCache: JsonElement? = null
    private var turnFetchedAt = 0L

    /*
     * Recovery, handover and line quality — the parts of a call that have nothing to do with the
     * person on the other end and everything to do with the phone being carried around.
     */
    private var restartJob: Job? = null

    /** True when this side made the original offer; only it may originate an ICE restart (no glare). */
    @Volatile
    private var isOfferer = false

    /** Last reading of the phone's own idea of how much bandwidth it has. */
    @Volatile
    private var linkKbps = 0

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val audioManager by lazy {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    /**
     * What used to be a foreground service, without the platform contract that closed the app.
     *
     * A live call needs two things from the system: the CPU must not be suspended, and the call must
     * be visible in the shade. A partial wake lock asks for the first; a plain notification provides
     * the second. Neither can raise `RemoteServiceException`, which is what 1.0.82–1.0.85 died of on
     * a TECNO KD7 while 1.0.76–1.0.81 — no service at all — called fine.
     */
    private var callWakeLock: android.os.PowerManager.WakeLock? = null

    private fun holdCallWakeLock() {
        if (callWakeLock != null) return
        runCatching {
            val power = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            val lock = power?.newWakeLock(
                android.os.PowerManager.PARTIAL_WAKE_LOCK,
                "nchat:call"
            )
            lock?.setReferenceCounted(false)
            lock?.acquire(2 * 60 * 60 * 1000L)
            callWakeLock = lock
        }.onFailure { CrashLog.note("call wake lock", it) }
    }

    /**
     * Starts reading the line's numbers. One coroutine per call, twice a second, on the background
     * dispatcher; it stops with [stopQualityWatch].
     */
    private fun startQualityWatch() {
        statsJob?.cancel()
        lastSnapshot = null
        qualityLast = null
        qualitySamples = 0
        qualitySumOut = 0
        qualitySumIn = 0
        qualityWorstRtt = 0
        videoProfile = com.nchat.app.data.calls.VideoProfile.HD
        goodStreak = 0
        statsStartedAt = System.currentTimeMillis()
        statsJob = scope.launch {
            while (isActive) {
                delay(QUALITY_INTERVAL_MS)
                val active = engine ?: break
                val rows = suspendCancellableCoroutine { continuation ->
                    active.readStats { snapshot -> if (continuation.isActive) continuation.resume(snapshot) }
                }
                if (rows.isEmpty()) continue
                val now = System.currentTimeMillis()
                val parsed = com.nchat.app.data.calls.CallQualityReader.parse(rows, now)
                val previous = lastSnapshot
                val quality = com.nchat.app.data.calls.CallQualityReader.quality(
                    previous = previous,
                    current = parsed,
                    elapsedMs = if (previous == null) 0 else now - previous.at,
                    audioOnly = _active.value?.isVideo != true
                )
                lastSnapshot = parsed
                qualityLast = quality
                qualitySamples += 1
                qualitySumOut += quality.outboundKbps
                qualitySumIn += quality.inboundKbps
                if (quality.rttMs > qualityWorstRtt) qualityWorstRtt = quality.rttMs
                _quality.value = quality
                /*
                 * The ladder, walked from the measurements rather than from a guess.
                 *
                 * A video call drops a rung the moment the numbers say the line cannot carry the
                 * current one, and climbs only after several good samples — see
                 * [com.nchat.app.data.calls.CallQualityGovernor]. Audio calls are untouched.
                 */
                if (!quality.audioOnly) {
                    goodStreak = if (com.nchat.app.data.calls.CallQualityGovernor.isGood(quality)) {
                        goodStreak + 1
                    } else {
                        0
                    }
                    val next = com.nchat.app.data.calls.CallQualityGovernor.decide(
                        current = videoProfile,
                        quality = quality,
                        goodStreak = goodStreak
                    )
                    if (next != videoProfile) {
                        videoProfile = next
                        active.applyVideoProfile(next)
                        _active.update { call ->
                            call?.copy(weakNetwork = next != com.nchat.app.data.calls.VideoProfile.HD)
                        }
                    }
                }
            }
        }
    }

    /**
     * Stops the watch and hands the averages to the server.
     *
     * Reports only calls that lasted long enough for the numbers to mean anything, and never blocks
     * the call from ending: the request runs on the app scope and its failure is a log line.
     */
    private fun stopQualityWatch() {
        statsJob?.cancel()
        statsJob = null
        val samples = qualitySamples
        val last = qualityLast
        val id = callId
        val callType = if (_active.value?.isVideo == true) "video" else "audio"
        val started = statsStartedAt
        _quality.value = null
        lastSnapshot = null
        qualityLast = null
        qualitySamples = 0
        if (samples < 2 || last == null) return
        val seconds = ((System.currentTimeMillis() - started) / 1000).coerceAtLeast(0)
        val out = (qualitySumOut / samples).toInt()
        val into = (qualitySumIn / samples).toInt()
        val loss = last.lossPercent
        val rtt = qualityWorstRtt
        scope.launch {
            runCatching {
                api.reportCallQuality(
                    callId = id,
                    callType = callType,
                    durationSeconds = seconds,
                    codec = last.codec,
                    relay = last.relay,
                    outboundKbps = out,
                    inboundKbps = into,
                    lossPercent = loss,
                    rttMs = rtt,
                    width = last.width,
                    height = last.height,
                    fps = last.fps,
                    network = networkKind(),
                    device = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
                    sdkInt = android.os.Build.VERSION.SDK_INT
                )
            }.onFailure { Log.w(TAG, "call quality report did not reach the server", it) }
        }
    }

    /** Wi-Fi, cellular, or something else — the first thing to look at when a call was poor. */
    private fun networkKind(): String = runCatching {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = manager?.activeNetwork?.let { manager.getNetworkCapabilities(it) }
        when {
            caps == null -> "offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
    }.getOrDefault("unknown")

    private fun releaseCallWakeLock() {
        val lock = callWakeLock ?: return
        callWakeLock = null
        runCatching { if (lock.isHeld) lock.release() }
    }

    /** Takes the audio route for the duration of a call and hands it back afterwards. */
    private val focusListener = AudioManager.OnAudioFocusChangeListener { }

    @Suppress("DEPRECATION")
    private fun requestAudioFocus() {
        runCatching {
            audioManager?.requestAudioFocus(
                focusListener,
                AudioManager.STREAM_VOICE_CALL,
                // A call does not play *over* the music — WhatsApp stops it, and so do we.
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun abandonAudioFocus() {
        runCatching { audioManager?.abandonAudioFocus(focusListener) }
    }

    init {
        scope.launch {
            socket.events.collect { event -> handleCallEvent(event.type, event) }
        }
        startNetworkWatch()
        refresh()
    }

    /**
     * The phone's own bandwidth figures, and every handover as it happens.
     *
     * A call that walks from wifi into cellular does not "fail" — the socket stays up, the UI still
     * says Live, and the voice turns to confetti until ICE notices. Listening to the platform's
     * network callback means we know at the moment of the handover, so we can restart ICE first and
     * lower the camera's appetite before the user has to say "hello? hello?".
     */
    private fun startNetworkWatch() {
        if (networkCallback != null) return
        val manager = runCatching {
            context.getSystemService(ConnectivityManager::class.java)
        }.getOrNull() ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities
            ) {
                val upstream = capabilities.linkUpstreamBandwidthKbps
                val downstream = capabilities.linkDownstreamBandwidthKbps
                val known = listOf(upstream, downstream).filter { it > 0 }
                linkKbps = if (known.isEmpty()) 0 else known.min()
                applyLineQuality()
            }

            override fun onLost(network: Network) {
                linkKbps = 0
                applyLineQuality()
                restartMedia("network lost")
            }

            override fun onAvailable(network: Network) {
                restartMedia("network available")
            }
        }
        networkCallback = runCatching {
            manager.registerDefaultNetworkCallback(callback)
            callback
        }.getOrNull()
    }

    /** 0 = good, 1 = fair, 2 = poor — one scale for the camera and for the on-screen note. */
    private fun linkLevel(): Int {
        val kbps = linkKbps
        return when {
            kbps <= 0 -> 0          // unknown: assume usable, do not punish a phone that says nothing
            kbps < 260 -> 2
            kbps < 700 -> 1
            else -> 0
        }
    }

    private fun applyLineQuality() {
        val level = linkLevel()
        engine?.applyVideoQuality(level)
        _active.update { call ->
            if (call == null) call
            else if (call.weakNetwork == (level > 0)) call
            else call.copy(weakNetwork = level > 0)
        }
    }

    /**
     * Something about the path changed: ask for a new one, without touching the call.
     *
     * The screen is deliberately left alone here — "Reconnecting…" belongs to ICE saying it is
     * disconnected, which it will do a second later if this restart was actually needed. Setting it
     * on every wifi blip would leave a live call labelled reconnecting for no reason.
     */
    @Suppress("UNUSED_PARAMETER")
    private fun restartMedia(reason: String) {
        val call = _active.value ?: return
        if (call.state == CallState.Ended || call.state == CallState.Ringing) return
        beginRecovery()
    }

    /**
     * ICE restarts, spaced out.
     *
     * The first attempt is immediate (a handover usually heals in one), then 2, 4, 8 and 15
     * seconds — which lands just inside the 30 second grace the call screen already gives a blip.
     * Only the original offerer originates; the other side asks for one, so the two never
     * renegotiate over each other.
     */
    private fun beginRecovery() {
        if (restartJob?.isActive == true) return
        restartJob = scope.launch {
            val waits = longArrayOf(0L, 2_000L, 4_000L, 8_000L, 15_000L)
            for ((index, wait) in waits.withIndex()) {
                if (wait > 0) delay(wait)
                if (terminated) return@launch
                val current = _active.value ?: return@launch
                if (current.reconnecting != true && index > 0) return@launch
                val id = callId ?: return@launch
                val media = engine ?: return@launch
                if (isOfferer) {
                    val offer = withContext(Dispatchers.Default) { media.createRestartOffer() }
                    if (offer != null) {
                        runCatching {
                            api.signalCall(
                                id,
                                buildJsonObject {
                                    put("sdp", offer)
                                    put("restart", JsonPrimitive(true))
                                }
                            )
                        }
                    }
                } else {
                    // Not ours to offer: ask the offerer to restart, and it will.
                    runCatching {
                        api.signalCall(
                            id,
                            buildJsonObject { put("restart_request", JsonPrimitive(true)) }
                        )
                    }
                }
            }
        }
    }

    private fun stopRecovery() {
        restartJob?.cancel()
        restartJob = null
    }

    private fun granted(permission: String): Boolean =
        androidx.core.content.ContextCompat.checkSelfPermission(context, permission) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    /** True while a call is on screen *or* being prepared (before the server returns an id). */
    private fun busy(): Boolean =
        _active.value != null || _groupCall.value != null ||
            dialJob?.isActive == true || answerJob?.isActive == true

    /**
     * Starts a call-side coroutine that cannot take the app down.
     *
     * The owner, 2026-11-30: tapping the call button *"the app is lagging or crashing or closing
     * itself"*, with no crash report afterwards. Whatever the cause turns out to be — a missing
     * codec, a native library that will not load on this phone, a dead socket — the tap must never
     * be able to end the process. A failure now closes the half-built media, records itself and
     * says one calm sentence instead.
     */
    private fun CoroutineScope.safeCallLaunch(where: String, block: suspend CoroutineScope.() -> Unit): Job =
        launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                runCatching { closeMedia() }
                CrashLog.note("call: $where", failure)
                _active.value = null
                NcToaster.show("That call could not start on this phone")
            }
        }

    // -------------------------------------------------------------- dial / answer

    override fun dial(personId: String, name: String, avatarUrl: String?, video: Boolean) {
        if (personId.isBlank()) return
        // Ask before building anything: a call without a microphone is not a call, and the honest
        // answer is one sentence, not a half-built engine and a generic failure later.
        if (!granted(android.Manifest.permission.RECORD_AUDIO)) {
            NcToaster.show("Allow the microphone to make calls")
            return
        }
        if (video && !granted(android.Manifest.permission.CAMERA)) {
            NcToaster.show("Allow the camera for video calls")
            return
        }
        if (busy()) {
            NcToaster.show("You're already on a call")
            return
        }
        var wantsVideo = video
        if (wantsVideo && com.nchat.app.data.calls.CallSafeMode.videoDisabled(context)) {
            // This phone ended the app inside media setup on a video call. A call that connects
            // without a picture is a phone call; a call that closes the app is not.
            wantsVideo = false
            NcToaster.show("Video isn't available on this phone — calling with voice")
        }
        val requestedVideo = wantsVideo
        dialJob = scope.safeCallLaunch("dial") {
            var video = requestedVideo
            /*
             * The screen goes up before the engine does.
             *
             * The first WebRTC initialisation of a session loads a native library and builds audio
             * and video factories — seconds on a mid-range phone. Waiting for it before showing
             * anything is what made the call button feel like a freeze (owner, 2026-11-30). Now the
             * tap immediately shows the person and "Ringing…", and the real offer is attached when
             * it is ready. [ActiveCall.id] is blank until the server answers, and nothing is sent
             * to the server about a call that has no id yet.
             */
            com.nchat.app.core.diagnostics.CallTrace.callStarted()
            com.nchat.app.core.diagnostics.CallTrace.step("dial: preparing $name (video=$video)")

            fun abort(message: String) {
                com.nchat.app.core.media.CallTonePlayer.stop()
                closeMedia()
                _active.value = null
                NcToaster.show(message)
            }

            com.nchat.app.core.diagnostics.CallTrace.step("dial: fetching turn")
            val ice = runCatching { iceServers() }.getOrElse {
                com.nchat.app.core.diagnostics.CallTrace.step("dial: turn fetch failed, using STUN only")
                emptyList()
            }
            com.nchat.app.core.diagnostics.CallTrace.step("dial: turn ready (${ice.size} servers), creating engine (video=$video)")
            var effectiveVideo = video
            val callEngine = withContext(Dispatchers.Default) {
                WebRtcEngine.create(context, video, listener)
            } ?: if (video) {
                /*
                 * The camera path is the fragile one. If a video call cannot be built but the voice
                 * one can, the honest behaviour is a voice call with one quiet sentence — not a dead
                 * end on a phone that can clearly make calls.
                 */
                val voiceOnly = withContext(Dispatchers.Default) {
                    WebRtcEngine.create(context, false, listener)
                }
                if (voiceOnly != null) {
                    effectiveVideo = false
                    NcToaster.show("Video isn't available on this phone — calling with voice")
                }
                voiceOnly
            } else {
                null
            }
            com.nchat.app.core.diagnostics.CallTrace.step(
                "dial: engine ${if (callEngine == null) "unavailable" else "ready"} (effectiveVideo=$effectiveVideo)"
            )
            if (callEngine != null) {
                /*
                 * The screen goes up **after** the engine exists — this is the 1.0.81 order, and it
                 * is deliberate. 1.0.82 began composing the call overlay before the media engine was
                 * built, which put a video surface, an EGL context read and a proximity lock on
                 * screen while the native factories were still being constructed. Nothing in Kotlin
                 * reported a fault, because there was no Kotlin fault: the process simply ended.
                 * Building first and publishing second is the sequence that worked on this phone,
                 * and the tap still feels immediate — the heavy work is on a worker thread, and the
                 * overlay appears as soon as it is done.
                 */
                engine = callEngine
                com.nchat.app.core.diagnostics.CallTrace.step("dial: engine ready, opening the screen")
                _active.value = ActiveCall(
                    id = "",
                    peerId = personId,
                    peerName = name,
                    peerAvatarUrl = avatarUrl,
                    isVideo = effectiveVideo,
                    incoming = false,
                    state = CallState.Ringing,
                    speakerOn = effectiveVideo
                )
                applyAudioRoute(effectiveVideo)
                requestAudioFocus()
            }
            if (callEngine == null) {
                com.nchat.app.core.util.CrashLog.noteText(
                    "dial: no media engine",
                    "android: ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT}) · " +
                        "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · " +
                        "abis ${android.os.Build.SUPPORTED_ABIS.joinToString()}"
                )
                abort("This device can't make calls")
                return@safeCallLaunch
            }
            // Everything below describes the call we actually opened, not the one we hoped to.
            video = effectiveVideo
            engine = callEngine
            com.nchat.app.core.diagnostics.CallTrace.step("dial: engine ready, creating offer")
            val offer = callEngine.createOffer(ice)
            if (offer == null) {
                abort("Couldn't start the call — check microphone/camera access")
                return@safeCallLaunch
            }
            val envelope = runCatching {
                api.startCall(personId, if (video) "video" else "audio", offer)
            }.getOrNull()
            val id = envelope?.call?.id
            if (id == null) {
                abort("Couldn't start the call — check your connection")
                return@safeCallLaunch
            }
            com.nchat.app.core.diagnostics.CallTrace.step("dial: call created on server")
            callId = id
            isOfferer = true
            terminated = false
            // SFrame E2EE: generate per-call key, seal for callee via envelope, set on engine
            runCatching {
                val sframeKey = com.nchat.app.network.SFrame.newKey()
                com.nchat.app.network.E2eeResourceKeys.distributeSFrameKey(id, sframeKey, listOf(personId))
                engine?.setSFrameKey(sframeKey)
            }
            drainPendingCandidates()
            // Hung up while the offer was being built: nothing to show, tell the server we gave up.
            if (_active.value == null) {
                runCatching { api.endCall(id, "missed", 0L) }
                return@safeCallLaunch
            }
            _active.value = (_active.value ?: ActiveCall(
                id = id,
                peerId = personId,
                peerName = name,
                peerAvatarUrl = avatarUrl,
                isVideo = video,
                incoming = false,
                state = CallState.Ringing,
                speakerOn = video
            )).copy(id = id, state = CallState.Ringing)

            /*
             * The screen that belongs to the truth the server just told us.
             *
             * `busy`: the line stays — busy tone looping, reason shown, hangup button on
             * screen — until the user hangs up himself, the way a telephone busy line behaves
             * (owner decision 2026-12-05, superseding the Dec-03 auto-close after one tone).
             * `offline`: the server has parked the call as `waiting`; this screen says only
             * "Calling…" with the calling tone looping (owner follow-up 2026-12-05) and
             * stays until the user hangs up or the callee comes online — the server then
             * flips the call to ringing and the `call:ringing` event starts the ringback
             * and the ring clock from that moment.
             * Either way the state stays `Ringing` with the reason in `note` (so the overlay
             * shows its Cancel button) and the ring-timeout job is not armed here, so nothing
             * closes this screen from underneath the user.
             */
            when (envelope?.reason) {
                "busy" -> {
                    com.nchat.app.core.diagnostics.CallTrace.step("dial: busy")
                    com.nchat.app.core.media.CallTonePlayer.play(context, com.nchat.app.core.media.CallTonePlayer.Tone.Busy)
                    _active.value = _active.value?.copy(note = "They're on another call", alertNote = true)
                    return@safeCallLaunch
                }

                "offline" -> {
                    // Parked server-side as `waiting`: "Calling…" with the calling tone
                    // looping until they come online (`call:ringing` swaps it for the
                    // ringback), the line turns busy, or the user hangs up here.
                    com.nchat.app.core.diagnostics.CallTrace.step("dial: offline — calling, waiting for them to come online")
                    com.nchat.app.core.media.CallTonePlayer.play(context, com.nchat.app.core.media.CallTonePlayer.Tone.Calling)
                    _active.value = _active.value?.copy(note = "Calling…", awaitingCallee = true, alertNote = false)
                    return@safeCallLaunch
                }

                else -> com.nchat.app.core.media.CallTonePlayer.play(
                    context,
                    com.nchat.app.core.media.CallTonePlayer.Tone.Ringing
                )
            }

            armRingTimeout()
        }
    }

    override fun answer() {
        val call = _active.value ?: return
        if (call.state != CallState.Ringing || !call.incoming) return
        if (answerJob?.isActive == true) return
        answerJob = scope.safeCallLaunch("answer") {
            val offer = pendingOffer
            if (offer == null) {
                NcToaster.show("This call's setup didn't arrive — ask them to call again")
                decline()
                return@safeCallLaunch
            }
            val answerVideo = call.isVideo &&
                !com.nchat.app.data.calls.CallSafeMode.videoDisabled(context)
            if (call.isVideo && !answerVideo) {
                NcToaster.show("Video isn't available on this phone — answering with voice")
            }
            val callEngine = withContext(Dispatchers.Default) {
                WebRtcEngine.create(context, answerVideo, listener)
            }
            if (callEngine == null) {
                NcToaster.show("This device can't make calls")
                decline()
                return@safeCallLaunch
            }
            engine = callEngine
            pendingSFrameKey?.let { callEngine.setSFrameKey(it) }
            com.nchat.app.core.diagnostics.CallTrace.callStarted()
            com.nchat.app.core.diagnostics.CallTrace.step("answer: joining the call")
            _active.value = call.copy(
                isVideo = answerVideo,
                state = CallState.Connecting,
                startedAt = 0L
            )
            val answer = callEngine.acceptOffer(offer, iceServers())
            if (answer == null) {
                // We never managed to join: that is a dropped call, not a declined one
                // (`CallModal.tsx` answerCall's catch does exactly this).
                closeMedia()
                _active.value = call.copy(state = CallState.Ended, note = "Couldn't connect")
                runCatching { api.endCall(call.id, "ended", 0L) }
                scheduleDismiss()
                return@safeCallLaunch
            }
            val ok = runCatching { api.answerCall(call.id, answer) }.isSuccess
            if (!ok) {
                // Most likely the caller already hung up while we were accepting.
                closeMedia()
                _active.value = null
                refresh()
                return@safeCallLaunch
            }
            callId = call.id
            isOfferer = false
            terminated = false
            // Fetch SFrame key caller sealed for us (best-effort)
            runCatching {
                val keys = com.nchat.app.network.E2eeResourceKeys.fetchSFrameKeys(call.id)
                keys.firstOrNull()?.let { engine?.setSFrameKey(it) }
            }
            drainPendingCandidates()
            requestAudioFocus()
            armConnectingTimeout()
        }
    }

    override fun decline() {
        val call = _active.value ?: return
        stopTimeouts()
        _active.value = call.copy(state = CallState.Ended, note = "Declined")
        closeMedia()
        scope.launch {
            if (call.id.isNotBlank()) runCatching { api.endCall(call.id, "declined", 0L) }
            refresh()
        }
        scheduleDismiss()
    }

    override fun hangUp() {
        val call = _active.value ?: return
        val seconds = if (call.state == CallState.Live && call.startedAt > 0L) {
            ((System.currentTimeMillis() - call.startedAt) / 1000L).coerceAtLeast(0L)
        } else {
            0L
        }
        stopTimeouts()
        // Any hangup silences the ring/busy tone at once (tones loop until stopped).
        com.nchat.app.core.media.CallTonePlayer.stop()
        // "Cancel" before the server even had an id: stop building the call, do not wait for it.
        if (call.id.isBlank()) dialJob?.cancel()
        _active.value = if (call.state == CallState.Ringing) {
            call.copy(state = CallState.Ended, note = "Cancelled")
        } else {
            call.copy(state = CallState.Ended, note = null)
        }
        closeMedia()
        scope.launch {
            // A call nobody picked up is "missed" on both phones, not "ended".
            val status = when {
                call.state == CallState.Ringing && call.incoming -> "declined"
                call.state == CallState.Ringing -> "missed"
                else -> "ended"
            }
            if (call.id.isNotBlank()) runCatching { api.endCall(call.id, status, seconds) }
            refresh()
        }
        scheduleDismiss()
    }

    override fun dismiss() {
        dismissJob?.cancel()
        _active.value = null
        if (_active.value == null) {
            terminated = true
            closeMedia()
        }
    }

    override fun setMicMuted(muted: Boolean) {
        engine?.setMicMuted(muted)
        _active.update { it?.copy(micMuted = muted) }
    }

    override fun setSpeaker(on: Boolean) {
        _active.update { it?.copy(speakerOn = on) }
        applyAudioRoute(on)
    }

    override fun flipCamera() {
        engine?.flipCamera()
        _active.update { it?.copy(frontCamera = engine?.isFrontCamera ?: it.frontCamera) }
    }

    // -------------------------------------------------------------- group calls

    override fun startGroupCall(groupId: String, groupName: String, video: Boolean) {
        if (groupId.isBlank()) return
        if (_active.value != null || _groupCall.value != null) {
            NcToaster.show("You're already on a call")
            return
        }
        // Answering our own outgoing call: whatever was ringing is irrelevant now.
        _groupInvite.value = null
        scope.launch {
            val envelope = runCatching { api.startGroupCall(groupId, if (video) "video" else "audio") }
                .getOrElse { error ->
                    // No group-call support on this server is a *different* message from "no
                    // network": one is worth retrying, the other never will be.
                    val unsupported = (error as? ApiException)?.let { it.status == 404 || it.status == 405 } == true
                    NcToaster.show(
                        if (unsupported) "This server doesn't support group calls yet"
                        else "Couldn't start the group call — check your connection"
                    )
                    return@launch
                }
            val call = envelope.call ?: return@launch
            joinGroupSession(
                callId = call.id,
                groupId = groupId,
                groupName = call.groupName ?: groupName,
                participants = envelope.participants,
                video = video
            )
        }
    }

    private suspend fun joinGroupSession(
        callId: String,
        groupId: String,
        groupName: String,
        participants: List<GroupCallParticipantDto>,
        video: Boolean
    ) {
        val others = participants.filter { it.userId.isNotBlank() && it.userId != myId }
        val roster = (participants.map { it.userId } + myId).filter { it.isNotBlank() }.distinct()

        /*
         * Which transport this call can honestly use.
         *
         * At the mesh's ceiling there is nothing to decide: direct connections carry the call with
         * video, exactly as before. Above it only an SFU can — each phone sends one stream instead
         * of one per person — so ask the server once. If it answers `mesh`, the call is genuinely
         * full, and saying so is kinder than letting somebody in to hear nobody.
         */
        val sfu = if (roster.size > com.nchat.app.data.calls.GroupCallPolicy.MESH_PARTICIPANTS) {
            runCatching { api.groupSfu(callId) }.getOrNull()
        } else null
        val viaSfu = sfu?.provider == "cloudflare" && !sfu.sessionId.isNullOrBlank()
        com.nchat.app.core.diagnostics.CallTrace.step(
            "group: ${roster.size} on the roster, transport=${if (viaSfu) "sfu" else "mesh"}"
        )
        if (!com.nchat.app.data.calls.GroupCallPolicy.canJoin(roster.size, viaSfu)) {
            NcToaster.show("This call is full")
            return
        }
        if (viaSfu) {
            joinViaSfu(callId, groupId, groupName, others, sfu!!.sessionId!!, video)
            return
        }
        // Group SFrame: generate key and seal for all other participants (best-effort)
        val groupSFrameKey = com.nchat.app.network.SFrame.newKey()
        runCatching {
            val peers = others.map { it.userId }
            if (peers.isNotEmpty()) com.nchat.app.network.E2eeResourceKeys.distributeSFrameKey(callId, groupSFrameKey, peers, isGroup = true)
        }
        /*
         * Video is rationed by a rule every phone computes for itself from the same roster, so no
         * negotiation is needed and nobody disagrees about who is on camera. Audio is never
         * rationed: eight microphones in a mesh is a conversation, eight cameras is not.
         */
        val publishVideo = video && com.nchat.app.data.calls.GroupCallPolicy.mayPublishVideo(roster, myId)
        com.nchat.app.data.calls.GroupCallPolicy
            .videoNote(roster, myId, video)
            ?.let { note -> NcToaster.show(note) }
        com.nchat.app.core.diagnostics.CallTrace.step(
            "group: joining ${roster.size} participants, video=${if (publishVideo) "on" else "off"}"
        )
        if (!WebRtcFactory.ensure(
            context,
            softwareVideo = com.nchat.app.data.calls.CallSafeMode.enabled(context),
            video = video
        )) {
            NcToaster.show("This device can't make calls")
            return
        }
        val session = withContext(Dispatchers.Default) {
            GroupCallSession(
                appContext = context.applicationContext,
                callId = callId,
                myId = myId,
                iceServers = iceServers(),
                video = publishVideo,
                deferCapture = com.nchat.app.data.calls.CallSafeMode.enabled(context),
                listener = groupListener
            )
        }
        groupSession = session
        groupCallId = callId
        groupMicMuted = false
        _groupCall.value = GroupCallUi(
            id = callId,
            groupId = groupId,
            groupName = groupName,
            video = video,
            peers = others.map { participant ->
                GroupCallPeer(
                    id = participant.userId,
                    name = participant.profile?.fullName
                        ?: participant.fullName
                        ?: participant.profile?.username
                        ?: "Participant"
                )
            },
            speakerOn = true
        )
        applyAudioRoute(true)
        requestAudioFocus()
        // We just joined, so we are the new side in this mesh: offer to everybody already here.
        others.forEach { participant -> session.addPeer(participant.userId, offer = true) }
        // The camera starts with the first peer; expose it for the self-view once it exists.
        if (video) {
            scope.launch {
                repeat(20) {
                    val track = session.localVideoTrack
                    if (track != null) {
                        _groupLocalVideo.value = track
                        return@launch
                    }
                    delay(250)
                }
            }
        }
        // Anything that raced the join response is replayed now that a session exists.
        val early = synchronized(earlyGroupSignals) {
            val copy = earlyGroupSignals.toList()
            earlyGroupSignals.clear()
            copy
        }
        early.forEach { (from, payload) -> session.handleSignal(from, payload) }
    }

    override fun leaveGroupCall() {
        val current = _groupCall.value ?: return
        val session = groupSession
        val sfu = sfuSession
        val id = groupCallId
        groupSession = null
        sfuSession = null
        sfuPollJob?.cancel()
        sfuPollJob = null
        groupCallId = null
        _groupLocalVideo.value = null
        _groupCall.value = null
        applyAudioRoute(null)
        abandonAudioFocus()
        scope.launch {
            runCatching { session?.close() }
            runCatching { sfu?.close() }
            if (id != null) runCatching { api.leaveGroupCall(id) }
        }
    }

    override fun flipGroupCamera() {
        groupSession?.flipCamera()
        _groupLocalVideo.value = groupSession?.localVideoTrack
    }

    override fun toggleGroupMic() {
        groupMicMuted = !groupMicMuted
        groupSession?.setMicMuted(groupMicMuted)
        sfuSession?.setMuted(groupMicMuted)
        _groupCall.update { it?.copy(micMuted = groupMicMuted) }
    }

    // ------------------------------------------------------------------ the SFU transport

    /**
     * A call above the mesh's ceiling: every phone publishes one audio stream and subscribes to the
     * rest. Video is not attempted — fifteen decoders do not fit in a handset — so the screen says
     * "voice only" once instead of leaving people waiting for a picture that will never come.
     */
    private suspend fun joinViaSfu(
        callId: String,
        groupId: String,
        groupName: String,
        others: List<GroupCallParticipantDto>,
        publisherSessionId: String,
        videoAsked: Boolean
    ) {
        if (!WebRtcFactory.ensure(context, softwareVideo = false, video = false)) {
            NcToaster.show("This device can't make calls")
            return
        }
        groupSession = null
        groupCallId = callId
        groupMicMuted = false
        val session = com.nchat.app.data.calls.SfuGroupSession(
            appContext = context.applicationContext,
            myId = myId,
            iceServers = iceServers(),
            server = sfuServer,
            listener = sfuListener
        )
        sfuSession = session
        _groupCall.value = GroupCallUi(
            id = callId,
            groupId = groupId,
            groupName = groupName,
            video = false,
            peers = others.map { participant ->
                GroupCallPeer(
                    id = participant.userId,
                    name = participant.profile?.fullName
                        ?: participant.fullName
                        ?: participant.profile?.username
                        ?: "Participant"
                )
            },
            speakerOn = true,
            note = if (videoAsked) "Voice only in a call this size" else null
        )
        applyAudioRoute(true)
        requestAudioFocus()
        scope.launch {
            if (!session.start(publisherSessionId)) {
                if (sfuSession === session) {
                    NcToaster.show("Couldn't join this call")
                    leaveGroupCall()
                }
                return@launch
            }
            startSfuPolling(session)
        }
    }

    /**
     * A slow tick, not an event: every three seconds ask who is publishing and subscribe to anyone
     * new. It costs one small request, it survives a missed event, and it is the same code whether
     * somebody joined, re-joined, or came back after a dead spot.
     */
    private fun startSfuPolling(session: com.nchat.app.data.calls.SfuGroupSession) {
        sfuPollJob?.cancel()
        sfuPollJob = scope.launch {
            while (isActive && sfuSession === session) {
                runCatching { session.refreshSubscriptions() }
                delay(SFU_REFRESH_MS)
            }
        }
    }

    private val sfuListener = object : com.nchat.app.data.calls.SfuGroupSession.Listener {
        override fun onReady() {
            _groupCall.update { it?.copy(state = GroupCallState.Live, startedAt = System.currentTimeMillis()) }
        }

        override fun onPeerAudio(peerId: String) {
            _groupCall.update { ui ->
                ui?.copy(
                    state = GroupCallState.Live,
                    peers = ui.peers.map { peer ->
                        if (peer.id == peerId) peer.copy(connected = true) else peer
                    }
                )
            }
        }

        override fun onPeerGone(peerId: String) {
            _groupCall.update { ui -> ui?.copy(peers = ui.peers.filterNot { it.id == peerId }) }
        }

        override fun onError(message: String) {
            com.nchat.app.core.diagnostics.CallTrace.step("sfu: $message")
        }
    }

    /** The phone's half of the SFU conversation; every call here needs the secret, so it is ours. */
    private val sfuServer = object : com.nchat.app.data.calls.SfuGroupSession.Server {
        private fun callId(): String? = groupCallId

        override suspend fun newSession(): String? {
            val id = callId() ?: return null
            return runCatching { api.groupSfu(id) }.getOrNull()?.sessionId
        }

        override suspend fun tracks(
            sessionId: String,
            offer: String?,
            local: List<com.nchat.app.data.calls.SfuGroupSession.LocalTrack>,
            remote: List<com.nchat.app.data.calls.SfuGroupSession.RemoteTrack>
        ): com.nchat.app.network.SfuTracksEnvelope? {
            val id = callId() ?: return null
            val body = kotlinx.serialization.json.buildJsonObject {
                put("sessionId", kotlinx.serialization.json.JsonPrimitive(sessionId))
                if (offer != null) {
                    put(
                        "sessionDescription",
                        kotlinx.serialization.json.buildJsonObject {
                            put("type", kotlinx.serialization.json.JsonPrimitive("offer"))
                            put("sdp", kotlinx.serialization.json.JsonPrimitive(offer))
                        }
                    )
                }
                put(
                    "tracks",
                    kotlinx.serialization.json.JsonArray(
                        local.map { track ->
                            kotlinx.serialization.json.buildJsonObject {
                                put("location", kotlinx.serialization.json.JsonPrimitive("local"))
                                track.mid?.let { put("mid", kotlinx.serialization.json.JsonPrimitive(it)) }
                                put("trackName", kotlinx.serialization.json.JsonPrimitive(track.name))
                            }
                        } + remote.map { track ->
                            kotlinx.serialization.json.buildJsonObject {
                                put("location", kotlinx.serialization.json.JsonPrimitive("remote"))
                                put("sessionId", kotlinx.serialization.json.JsonPrimitive(track.sessionId))
                                put("trackName", kotlinx.serialization.json.JsonPrimitive(track.name))
                            }
                        }
                    )
                )
            }
            return runCatching { api.sfuTracks(id, body) }.getOrNull()
        }

        override suspend fun renegotiate(sessionId: String, answer: String): Boolean {
            val id = callId() ?: return false
            val body = kotlinx.serialization.json.buildJsonObject {
                put("sessionId", kotlinx.serialization.json.JsonPrimitive(sessionId))
                put(
                    "sessionDescription",
                    kotlinx.serialization.json.buildJsonObject {
                        put("type", kotlinx.serialization.json.JsonPrimitive("answer"))
                        put("sdp", kotlinx.serialization.json.JsonPrimitive(answer))
                    }
                )
            }
            return runCatching { api.sfuRenegotiate(id, body) }.isSuccess
        }

        override suspend fun publish(sessionId: String, tracks: List<String>) {
            val id = callId() ?: return
            runCatching { api.sfuPublish(id, sessionId, tracks) }
        }

        override suspend fun publications(): List<com.nchat.app.network.SfuPublicationDto> {
            val id = callId() ?: return emptyList()
            return runCatching { api.sfuPublications(id) }.getOrNull()?.publications ?: emptyList()
        }

        override suspend fun close(sessionId: String) {
            val id = callId() ?: return
            val body = kotlinx.serialization.json.buildJsonObject {
                put("sessionId", kotlinx.serialization.json.JsonPrimitive(sessionId))
            }
            runCatching { api.sfuClose(id, body) }
        }
    }

    private val groupListener = object : GroupCallSession.Listener {
        override fun onSignal(peerId: String, payload: JsonObject) {
            val id = groupCallId ?: return
            scope.launch { runCatching { api.signalGroupCall(id, peerId, payload) } }
        }

        override fun onPeerConnected(peerId: String) {
            val current = _groupCall.value ?: return
            val peer = current.peers.firstOrNull { it.id == peerId } ?: return
            val peers = current.peers.map { if (it.id == peerId) peer.copy(connected = true) else it }
            val firstConnection = current.state == GroupCallState.Connecting
            _groupCall.value = current.copy(
                peers = peers,
                state = GroupCallState.Live,
                startedAt = if (firstConnection) System.currentTimeMillis() else current.startedAt
            )
        }

        override fun onPeerFailed(peerId: String) {
            val current = _groupCall.value ?: return
            _groupCall.value = current.copy(
                peers = current.peers.map {
                    if (it.id == peerId) it.copy(connected = false) else it
                },
                note = "A participant lost connection"
            )
        }

        override fun onPeerVideo(peerId: String, track: VideoTrack) {
            _groupCall.update { current ->
                current?.copy(videos = current.videos + (peerId to track))
            }
        }

        override fun onPeerVideoGone(peerId: String) {
            _groupCall.update { current ->
                current?.copy(videos = current.videos - peerId)
            }
        }

        override fun onError(message: String) {
            NcToaster.show(message)
        }
    }

    /**
     * A socket event that belongs to the group call.
     *
     * Matched via [classifyGroupCallEvent] so the worker's `group-call:incoming`,
     * `group-call:signal`, `group-call:participant-joined`, `group-call:participant-left`,
     * and `group-call:ended` events are all routed accurately without throwing on unknown names.
     */
    private fun handleGroupEvent(event: RealtimeEvent) {
        val kind = classifyGroupCallEvent(event.type)
        if (kind == GroupCallEventKind.Ignored) return
        if (kind == GroupCallEventKind.Incoming) {
            ringGroupCall(event)
            return
        }
        val eventCall = event.string("callId")
            ?: event.string("call_id")
            ?: event.string("groupCallId")
            ?: event.string("group_call_id")

        if (kind == GroupCallEventKind.Ended && shouldDismissGroupInvite(_groupInvite.value, eventCall)) {
            _groupInvite.value = null
        }

        val callId = groupCallId ?: return
        if (eventCall != null && eventCall != callId) return
        /*
         * The worker names the sender three different ways depending on the event: signals carry
         * `from`, participant-joined/left carry `user_id`. Reading only `from` used to mean a
         * joiner never appeared in the roster and a leaver was never removed.
         */
        val from = event.string("from")
            ?: event.string("from_id")
            ?: event.string("senderId")
            ?: event.string("sender_id")
            ?: event.string("user_id")
        val payload = event.objectOrNull("payload") ?: event.objectOrNull("data") ?: event.json

        when (kind) {
            GroupCallEventKind.Signal -> if (from != null && payload != null) {
                val session = groupSession
                if (session == null) {
                    synchronized(earlyGroupSignals) { earlyGroupSignals.add(from to payload) }
                } else {
                    session.handleSignal(from, payload)
                }
            }

            GroupCallEventKind.ParticipantJoined -> if (from != null && from != myId) {
                addGroupPeer(from, event.string("name") ?: "Participant")
            }

            GroupCallEventKind.ParticipantLeft -> if (from != null) {
                val current = _groupCall.value ?: return
                _groupCall.value = current.copy(peers = current.peers.filterNot { it.id == from })
                groupSession?.removePeer(from)
            }

            GroupCallEventKind.Ended -> {
                _groupCall.update { it?.copy(state = GroupCallState.Ended, note = "Call ended") }
                val session = groupSession
                val sfu = sfuSession
                groupSession = null
                sfuSession = null
                sfuPollJob?.cancel()
                sfuPollJob = null
                groupCallId = null
                scope.launch {
                    runCatching { session?.close() }
                    runCatching { sfu?.close() }
                }
                applyAudioRoute(null)
            }

            GroupCallEventKind.Incoming, GroupCallEventKind.Ignored -> Unit
        }
    }

    /**
     * `group-call:incoming` — `{ call: { id, group_id, group_name, call_type, caller_profile } }`.
     *
     * Not a phone ring: a group call has no single callee, so this only offers a way in. It is
     * dropped when we are already on a call (1:1 or group), and it expires on its own, because an
     * invite to a call that finished ten minutes ago is noise.
     */
    private fun ringGroupCall(event: RealtimeEvent) {
        if (_active.value != null || _groupCall.value != null) return
        val call = event.objectOrNull("call") ?: return
        val id = call.stringOrNull("id") ?: return
        val groupId = call.stringOrNull("group_id") ?: return
        val caller = call.objectOrNull("caller_profile")
        _groupInvite.value = GroupCallInvite(
            callId = id,
            groupId = groupId,
            groupName = call.stringOrNull("group_name") ?: "Group call",
            fromName = caller?.stringOrNull("full_name") ?: caller?.stringOrNull("username") ?: "Someone",
            video = call.stringOrNull("call_type") == "video"
        )
        scope.launch {
            delay(GROUP_INVITE_TTL_MS)
            _groupInvite.update { current -> if (current?.callId == id) null else current }
        }
    }

    override fun joinInvitedGroupCall() {
        val invite = _groupInvite.value ?: return
        _groupInvite.value = null
        if (_groupCall.value != null || _active.value != null) return
        scope.launch {
            val envelope = runCatching { api.joinGroupCall(invite.callId) }.getOrElse { error ->
                val gone = (error as? ApiException)?.let { it.status == 404 || it.status == 409 } == true
                NcToaster.show(if (gone) "That call has ended" else "Couldn't join the call")
                return@launch
            }
            val call = envelope.call ?: return@launch
            joinGroupSession(
                callId = call.id,
                groupId = invite.groupId,
                groupName = call.groupName ?: invite.groupName,
                participants = envelope.participants,
                video = call.callType == "video"
            )
        }
    }

    override fun dismissGroupInvite() {
        val invite = _groupInvite.value ?: return
        _groupInvite.value = null
        // Tell the server best-effort so the caller knows we declined, without blocking local dismissal.
        scope.launch { runCatching { api.declineGroupCall(invite.callId) } }
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.objectOrNull(key: String): JsonObject? = this[key] as? JsonObject

    private fun addGroupPeer(peerId: String, name: String) {
        val current = _groupCall.value ?: return
        if (current.peers.any { it.id == peerId }) return
        _groupCall.value = current.copy(peers = current.peers + GroupCallPeer(id = peerId, name = name))
        /*
         * `group-call:participant-joined` carries the id but not the name (the join *response*
         * carries names, the broadcast doesn't). Fetch it once so the roster doesn't read
         * "Participant" for half the call; a failed lookup just leaves the placeholder.
         */
        if (name == "Participant") {
            scope.launch {
                val looked = runCatching { api.user(peerId).profile }.getOrNull() ?: return@launch
                val display = looked.fullName ?: looked.username ?: return@launch
                _groupCall.update { call ->
                    call?.copy(
                        peers = call.peers.map { if (it.id == peerId) it.copy(name = display) else it }
                    )
                }
            }
        }
        // The newcomer will offer to us; a peer connection is created when its first signal lands.
    }

    // -------------------------------------------------------------- media engine

    private val listener = object : WebRtcEngine.Listener {
        override fun onIceCandidate(candidate: JsonObject) {
            val id = callId
            if (id == null) {
                synchronized(pendingCandidates) { pendingCandidates.add(candidate) }
                return
            }
            scope.launch {
                runCatching {
                    api.signalCall(id, buildJsonObject { put("candidate", candidate) })
                }
            }
        }

        override fun onConnected() {
            if (terminated) return
            /*
             * Recovery first, and before the `everConnected` guard below.
             *
             * `onDisconnected` arms a timer that ends the call. The cancel used to sit *after*
             * that guard, so the second and every later "connected" — the one that matters, the
             * one after a blip — never disarmed it: ICE would recover, the picture and audio
             * would come back, and six seconds later the call would still be killed. That is a
             * call dropping on its own with no user action and nothing in the UI to explain it.
             */
            disconnectJob?.cancel()
            disconnectJob = null
            stopRecovery()
            applyLineQuality()
            _active.update { call ->
                if (call?.reconnecting == true) call.copy(reconnecting = false) else call
            }
            if (everConnected) return
            val current = _active.value ?: return
            if (current.state == CallState.Ended) return
            everConnected = true
            // The line is open: whatever tone was playing has nothing left to say.
            com.nchat.app.core.media.CallTonePlayer.stop()
            com.nchat.app.core.diagnostics.CallTrace.step("media connected")
            disconnectJob?.cancel()
            connectingJob?.cancel()
            ringJob?.cancel()
            _active.update { call ->
                call?.copy(state = CallState.Live, startedAt = System.currentTimeMillis())
            }
            val video = _active.value?.isVideo == true
            applyAudioRoute(_active.value?.speakerOn ?: video)
            holdCallWakeLock()
            /*
             * The call survives leaving the app from this point on, and not one moment earlier.
             *
             * The service is requested when the line is live and the app is on screen — never at the
             * tap, which is what created the five-second obligation that closed 1.0.82 and 1.0.83 —
             * and it is requested with plain `startService()`, which imposes no obligation at all.
             */
            val serviceUp = current?.let { live ->
                com.nchat.app.data.calls.CallService.start(context, live.peerName, live.isVideo)
            } == true
            startQualityWatch()
            if (!serviceUp) {
                // The service is what normally owns this notification. When Android refused it (a
                // background start), the call still deserves a line in the shade.
                current?.let { live ->
                    runCatching { notifications?.showOngoingCall(live.peerName, live.isVideo, live.id) }
                }
            }
        }

        override fun onDisconnected() {
            if (!everConnected || terminated) return
            disconnectJob?.cancel()
            /*
             * A blip is normal: a phone put down, a wifi → cellular handover, a screen that went
             * to sleep, a NAT binding that expired. ICE usually heals on its own, and the first
             * thing the user needs is the truth — "Reconnecting…" — not a hung-up call.
             *
             * The grace was 6 s, borrowed from the reference web client where the tab and the
             * network never sleep. On a phone that is far too short: waking from doze alone can
             * take longer, and the call would be ended — server-side, for both people — while it
             * was about to recover.
             */
            _active.update { it?.copy(reconnecting = true) }
            beginRecovery()
            disconnectJob = scope.launch {
                delay(RECONNECT_GRACE_MS)
                if (_active.value?.state == CallState.Live) {
                    _active.update {
                        it?.copy(state = CallState.Ended, note = "Connection lost", reconnecting = false)
                    }
                    finish(callId, "ended", 0L, media = false)
                }
            }
        }

        override fun onFailed() {
            if (terminated) return
            val id = callId
            /*
             * A failed transport is not always the end of a call.
             *
             * If media had already been flowing, the honest reading is "the path we were using is
             * gone", not "the call is over": a restart offer on a fresh path very often brings the
             * same conversation back. So the grace timer decides, exactly as it does for a plain
             * disconnect — and only a call that never connected is over at once.
             */
            if (everConnected) {
                _active.update { it?.copy(reconnecting = true) }
                beginRecovery()
                disconnectJob?.cancel()
                disconnectJob = scope.launch {
                    delay(RECONNECT_GRACE_MS)
                    if (_active.value?.state == CallState.Live) {
                        _active.update {
                            it?.copy(
                                state = CallState.Ended,
                                note = "Connection lost",
                                reconnecting = false
                            )
                        }
                        finish(callId, "ended", 0L, media = false)
                    }
                }
                return
            }
            val note = "Couldn't connect"
            _active.update { it?.copy(state = CallState.Ended, note = note) }
            // `finish` reads the id it was handed, so teardown clearing `callId` cannot leave
            // the other phone ringing for a call this side gave up on.
            finish(id, "ended", 0L)
        }

        override fun onLocalVideo(track: VideoTrack?) {
            _localVideoTrack.value = track
            _active.update { it?.copy(localVideo = track != null) }
        }

        override fun onRemoteVideo(track: VideoTrack?) {
            _remoteVideoTrack.value = track
            _active.update { it?.copy(remoteVideo = track != null) }
        }

        override fun onError(message: String) {
            Log.w(TAG, "media error: $message")
            _active.update { it?.copy(mediaError = message) }
        }
    }

    private fun armConnectingTimeout() {
        connectingJob?.cancel()
        connectingJob = scope.launch {
            delay(CONNECTING_TIMEOUT_MS)
            if (!everConnected && _active.value?.state == CallState.Connecting) {
                _active.update { it?.copy(state = CallState.Ended, note = "Couldn't connect") }
                finish(callId, "ended", 0L, media = false)
            }
        }
    }

    /**
     * Arms the no-answer clock: nobody picked up within the ring window, so the call is
     * recorded as missed. Called when ringing *truly* starts — from [dial] for a direct
     * ring, and from the `call:ringing` event when a parked ("Calling…") call is delivered
     * because the callee just came online. The guard keeps a late fire from ever closing
     * a screen that is still waiting for the callee to appear.
     */
    private fun armRingTimeout() {
        ringJob?.cancel()
        ringJob = scope.launch {
            delay(RING_TIMEOUT_MS)
            val current = _active.value
            if (current?.state == CallState.Ringing && !current.awaitingCallee) {
                _active.value = current.copy(state = CallState.Ended, note = "No answer")
                finish(callId, "missed", 0L)
            }
        }
    }

    private fun stopTimeouts() {
        ringJob?.cancel()
        connectingJob?.cancel()
        disconnectJob?.cancel()
        ringJob = null
        connectingJob = null
        disconnectJob = null
    }

    /** Ends a call server-side, tears the media down, and lets the screen show the outcome. */
    private fun finish(id: String?, status: String, seconds: Long, media: Boolean = true) {
        if (terminated) return
        terminated = true
        com.nchat.app.core.media.CallTonePlayer.stop()
        stopTimeouts()
        stopRecovery()
        if (media) closeMedia()
        scope.launch {
            id?.let { runCatching { api.endCall(it, status, seconds) } }
            refresh()
        }
        scheduleDismiss()
    }

    private fun closeMedia() {
        // The call is over: nothing that happens next should be blamed on a call.
        com.nchat.app.core.diagnostics.CallTrace.callEnded()
        releaseCallWakeLock()
        com.nchat.app.data.calls.CallService.stop(context)
        runCatching { notifications?.cancelOngoingCall() }
        stopQualityWatch()
        val dying = engine
        engine = null
        // Compose removes the video sinks when these become null; give it a frame or two before
        // the tracks and capturer are disposed underneath it.
        _localVideoTrack.value = null
        _remoteVideoTrack.value = null
        if (dying != null) scope.launch { delay(SINK_DETACH_MS); dying.close() }
        pendingOffer = null
        pendingSFrameKey = null
        callId = null
        synchronized(pendingCandidates) { pendingCandidates.clear() }
        everConnected = false
        applyAudioRoute(null)
        abandonAudioFocus()
    }

    private fun scheduleDismiss() {
        dismissJob?.cancel()
        dismissJob = scope.launch {
            delay(1_600)
            if (_active.value?.state == CallState.Ended) _active.value = null
        }
    }

    private fun drainPendingCandidates() {
        val id = callId ?: return
        val queued = synchronized(pendingCandidates) {
            if (pendingCandidates.isEmpty()) return
            pendingCandidates.toList().also { pendingCandidates.clear() }
        }
        scope.launch {
            queued.forEach { candidate ->
                runCatching {
                    api.signalCall(id, buildJsonObject { put("candidate", candidate) })
                }
            }
        }
    }

    /** Speaker for video calls and the speakerphone toggle; earpiece otherwise. */
    /**
     * Where the call's voice comes out.
     *
     * Speaker on means the loudspeaker; speaker off means **the headset if one is plugged in or
     * paired**, and the earpiece only when there is nothing else. Setting `isSpeakerphoneOn = false`
     * alone (what this did before) sends the call to the earpiece and leaves a paired headset
     * silent, which is not what pressing "speaker off" means to anybody. Android 12+ has one call
     * to choose the device; older versions get the SCO and speaker flags.
     */
    private fun applyAudioRoute(speaker: Boolean?) {
        val manager = audioManager ?: return
        runCatching {
            if (speaker == null) {
                manager.mode = AudioManager.MODE_NORMAL
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    manager.clearCommunicationDevice()
                }
                @Suppress("DEPRECATION")
                manager.isSpeakerphoneOn = false
                return@runCatching
            }
            manager.mode = AudioManager.MODE_IN_COMMUNICATION
            val outputs = runCatching {
                manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
            }.getOrDefault(emptyList())

            fun ofType(vararg types: Int): android.media.AudioDeviceInfo? =
                outputs.firstOrNull { device -> types.contains(device.type) }

            val headset = ofType(
                android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,
                android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                android.media.AudioDeviceInfo.TYPE_USB_HEADSET,
                android.media.AudioDeviceInfo.TYPE_BLE_HEADSET
            )

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                val device = when {
                    speaker -> ofType(android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
                    headset != null -> headset
                    else -> ofType(android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)
                }
                if (device != null) manager.setCommunicationDevice(device)
            } else {
                @Suppress("DEPRECATION")
                manager.isSpeakerphoneOn = speaker && headset == null
                if (!speaker && headset?.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                    @Suppress("DEPRECATION")
                    runCatching { manager.startBluetoothSco() }
                }
            }
        }
    }

    /**
     * `GET /calls/turn-credentials`, cached for 100 minutes like the reference
     * (`callService.ts:45`) — the worker mints short-lived Cloudflare credentials, and asking
     * again on every call would only add latency to dialling.
     */
    private suspend fun iceServers(): List<org.webrtc.PeerConnection.IceServer> {
        val now = System.currentTimeMillis()
        val fresh = turnCache != null && now - turnFetchedAt < TURN_TTL_MS
        if (!fresh) {
            turnCache = runCatching { api.turnCredentials().iceServers }.getOrNull()
            turnFetchedAt = now
        }
        return WebRtcEngine.iceServers(turnCache)
    }

    // ------------------------------------------------------------------ events

    private fun handleCallEvent(type: String, event: RealtimeEvent) {
        when (type) {
            "call:incoming" -> {
                val row = event.objectOrNull("call") ?: return
                val call = runCatching { NcJson.format.decodeFromJsonElement<CallDto>(row) }
                    .getOrNull() ?: return
                if (call.callerId == myId) return
                // Pre-fetch SFrame key if caller already sealed one for us
                scope.launch { runCatching { com.nchat.app.network.E2eeResourceKeys.fetchSFrameKeys(call.id).firstOrNull()?.let { pendingSFrameKey = it } } }
                if (busy()) {
                    /*
                     * Busy, the way a telephone is busy.
                     *
                     * The caller is told `busy` (their screen says "On another call", not a cold
                     * "Declined"), and the person already talking gets one quiet line telling them
                     * who tried — not a second ringing screen on top of the call they are in.
                     */
                    scope.launch { runCatching { api.endCall(call.id, "busy", 0L) } }
                    val profile = call.callerProfile
                    val who = profile?.fullName ?: profile?.username ?: "Someone"
                    NcToaster.show("$who called while you were on a call")
                    refresh()
                    return
                }
                resetCallState()
                pendingOffer = call.offerSdp.asSdpObject()
                val profile = call.callerProfile
                _active.value = ActiveCall(
                    id = call.id,
                    peerId = call.callerId,
                    peerName = profile?.fullName ?: profile?.username ?: "NChat user",
                    peerAvatarUrl = profile?.avatarUrl,
                    isVideo = call.callType.equals("video", ignoreCase = true),
                    incoming = true,
                    state = CallState.Ringing,
                    speakerOn = call.callType.equals("video", ignoreCase = true)
                )
            }

            "call:answered" -> {
                val id = event.string("callId") ?: event.string("call_id") ?: return
                if (id != _active.value?.id) return
                // This call may have waited parked ("Calling…") for the callee to come
                // online. Our ICE candidates gathered meanwhile were signalled to an
                // empty room and lost, so after applying their answer we offer again
                // (the existing restart path) to put fresh candidates in front of a
                // phone that is finally here to receive them.
                val wasAwaiting = _active.value?.awaitingCallee == true
                ringJob?.cancel()
                // Answered: the ringback has done its job, silence until the line is live.
                com.nchat.app.core.media.CallTonePlayer.stop()
                if (_active.value?.state == CallState.Ringing) {
                    _active.update { it?.copy(state = CallState.Connecting, awaitingCallee = false) }
                }
                val answer = event.objectOrNull("answer_sdp") ?: event.objectOrNull("answerSdp")
                if (answer != null) engine?.applyAnswer(answer)
                // Callee may have fetched our SFrame key now, but no new key needed; keep ours
                armConnectingTimeout()
                if (wasAwaiting && isOfferer) beginRecovery()
            }

            "call:ringing" -> {
                /*
                 * The person we called was offline and we were parked on "Calling…".
                 * They just came online and their phone is ringing now: the ringback
                 * starts and the no-answer clock arms from this moment, not from the
                 * first tap — the screen becomes the ordinary ringing screen at once.
                 */
                val id = event.string("callId") ?: event.string("call_id") ?: return
                val current = _active.value ?: return
                if (current.id != id || current.state != CallState.Ringing || !current.awaitingCallee) return
                com.nchat.app.core.diagnostics.CallTrace.step("call: callee online, now ringing")
                _active.value = current.copy(note = null, awaitingCallee = false)
                com.nchat.app.core.media.CallTonePlayer.play(context, com.nchat.app.core.media.CallTonePlayer.Tone.Ringing)
                armRingTimeout()
            }

            "call:busy" -> {
                // We were parked on "Calling…" and the person came online already on a
                // call: the busy line, until the user hangs up himself (as in dial).
                val id = event.string("callId") ?: event.string("call_id") ?: return
                val current = _active.value ?: return
                if (current.id != id || current.state != CallState.Ringing || !current.awaitingCallee) return
                com.nchat.app.core.diagnostics.CallTrace.step("call: callee online but busy")
                _active.value = current.copy(note = "They're on another call", awaitingCallee = false, alertNote = true)
                com.nchat.app.core.media.CallTonePlayer.play(context, com.nchat.app.core.media.CallTonePlayer.Tone.Busy)
            }

            "call:signal" -> {
                val id = event.string("callId") ?: event.string("call_id") ?: return
                if (id != _active.value?.id) return

                /*
                 * The same channel carries ICE candidates and, when the path has to be rebuilt,
                 * whole session descriptions. The worker forwards the payload untouched
                 * (`calls.ts:131` — "ICE candidates, renegotiation, etc."), so a restart offer and
                 * its answer travel exactly where candidates already do.
                 */
                val sdp = event.objectOrNull("sdp")
                if (sdp != null) {
                    val kind = sdp["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (kind == "offer") {
                        scope.launch {
                            val answer = withContext(Dispatchers.Default) {
                                engine?.acceptRestartOffer(sdp)
                            }
                            if (answer != null) {
                                runCatching {
                                    api.signalCall(id, buildJsonObject { put("sdp", answer) })
                                }
                            }
                        }
                    } else if (kind == "answer") {
                        engine?.applyAnswer(sdp)
                    }
                    return
                }
                val restartRequested = event.string("restart_request")
                if (restartRequested == "true" && isOfferer) {
                    beginRecovery()
                    return
                }
                val candidate = event.objectOrNull("candidate") ?: return
                engine?.addRemoteCandidate(candidate)
            }

            "call:ended" -> {
                val id = event.string("callId") ?: event.string("call_id")
                val current = _active.value
                val status = event.string("status").orEmpty()
                if (current != null && (id == null || current.id == id)) {
                    terminated = true
                    stopTimeouts()
                    // Whatever tone is sounding (calling, ringback, busy) ends with the call.
                    com.nchat.app.core.media.CallTonePlayer.stop()
                    closeMedia()
                    _active.value = current.copy(
                        state = CallState.Ended,
                        note = when {
                            status.equals("declined", true) -> "Declined"
                            status.equals("busy", true) -> "On another call"
                            status.equals("missed", true) -> "Missed"
                            else -> null
                        }
                    )
                    scheduleDismiss()
                }
                refresh()
            }

            /*
             * Group calls. Their event names are not part of the collected contract, so every
             * remaining event is offered to `handleGroupEvent`, which matches on shape (a call id
             * plus `signal` / `join` / `leave` / `end` in the name) and ignores everything else.
             */
            else -> handleGroupEvent(event)
        }
    }

    private fun resetCallState() {
        stopTimeouts()
        stopRecovery()
        val dying = engine
        engine = null
        if (dying != null) scope.launch { delay(SINK_DETACH_MS); dying.close() }
        callId = null
        pendingOffer = null
        pendingSFrameKey = null
        synchronized(pendingCandidates) { pendingCandidates.clear() }
        everConnected = false
        terminated = false
        _localVideoTrack.value = null
        _remoteVideoTrack.value = null
    }

    // ------------------------------------------------------------------- REST

    override suspend fun openFromNotification(callId: String): Boolean {
        if (_active.value?.id == callId) return true
        // Already on a different call: do not yank that call off the screen.
        if (_active.value != null) return false
        val dto = runCatching {
            api.callHistory(limit = 20).history.firstOrNull { it.id == callId }
        }.getOrNull() ?: return false
        if (!dto.status.equals("ringing", ignoreCase = true)) return false
        if (dto.callerId == myId) return false
        val me = myId
        if (me.isNotEmpty() && dto.receiverId.isNotEmpty() && dto.receiverId != me) return false
        if (busy()) return false
        resetCallState()
        pendingOffer = dto.offerSdp.asSdpObject()
        val profile = dto.callerProfile
        val video = dto.callType.equals("video", ignoreCase = true)
        _active.value = ActiveCall(
            id = dto.id,
            peerId = dto.callerId,
            peerName = profile?.fullName ?: profile?.username ?: "NChat user",
            peerAvatarUrl = profile?.avatarUrl,
            isVideo = video,
            incoming = true,
            state = CallState.Ringing,
            speakerOn = video
        )
        return true
    }

    override fun refresh() {
        scope.launch {
            // A failed fetch is not news: it used to collapse to an empty list and wipe the
            // history that was already on the screen. A successful one is the truth, even empty.
            val fetched = runCatching { api.callHistory().history }.getOrNull()
            loadKeptHistory()
            val rows = fetched?.map { it.toRecord() }
            _history.value = historyAfterRefresh(_history.value, rows)
            if (rows != null) {
                val owner = tokens.userId.orEmpty()
                if (owner.isNotBlank()) {
                    withContext(Dispatchers.IO) { runCatching { store?.save(owner, rows) } }
                }
            }
        }
    }

    private fun CallDto.toRecord(): CallRecord {
        val outgoing = callerId == myId
        val other = otherProfile
        return CallRecord(
            id = id,
            name = other?.fullName ?: other?.username ?: "NChat user",
            personId = other?.id ?: if (outgoing) receiverId else callerId,
            isVideo = callType.equals("video", ignoreCase = true),
            isOutgoing = outgoing,
            missed = status.equals("missed", true) || status.equals("declined", true) ||
                status.equals("busy", true),
            timestamp = isoMillis(createdAt),
            durationLabel = duration?.takeIf { it > 0 }?.let { seconds ->
                String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
            }
        )
    }

    /**
     * A server timestamp as UTC epoch milliseconds.
     *
     * One pattern used to be accepted here and everything else became 0 — see [IsoTime], which
     * now reads every shape the API and SQLite produce. 0 still means "no timestamp", and the
     * screens draw nothing rather than 1970.
     */
    private fun isoMillis(value: String?): Long = IsoTime.parse(value)

    /**
     * SDP arrives either as the object the caller posted (`call:incoming`) or as the JSON
     * string the database stored (`GET /calls/history`), so both are accepted.
     */
    private fun JsonElement?.asSdpObject(): JsonObject? = when (this) {
        is JsonObject -> this
        is JsonPrimitive -> runCatching {
            NcJson.format.parseToJsonElement(content) as? JsonObject
        }.getOrNull()

        else -> null
    }

    private companion object {
        const val TAG = "NChatCalls"

        /** Twice a second is enough for a bitrate to be stable and cheap enough to ignore. */
        const val QUALITY_INTERVAL_MS = 2_000L

        /** The reference's own numbers (`CallModal.tsx:18`, `:26`, `:33`). */
        const val RING_TIMEOUT_MS = 45_000L

        const val CONNECTING_TIMEOUT_MS = 20_000L
        /**
         * How long a live call may sit in `DISCONNECTED` before it is declared lost.
         *
         * 30 s is deliberately generous: ICE restarts, doze wake-ups and cellular handovers all
         * take seconds to tens of seconds, and ending a call that would have recovered is a far
         * worse failure than showing "Reconnecting…" for half a minute.
         */
        const val RECONNECT_GRACE_MS = 30_000L
        const val TURN_TTL_MS = 100 * 60_000L

        /** How long the UI gets to detach video sinks before the media is torn down. */
        const val SINK_DETACH_MS = 400L

    }
}

internal enum class GroupCallEventKind {
    Incoming,
    Signal,
    ParticipantJoined,
    ParticipantLeft,
    Ended,
    Ignored
}

/**
 * Classifies a realtime event name for [RemoteCallRepository].
 *
 * Matches the worker's `group-call:incoming`, `group-call:signal`,
 * `group-call:participant-joined`, `group-call:participant-left` (plus legacy `…leave…`),
 * `group-call:ended`, and `group-call:published` (the SFU directory announcement, which the phone
 * ignores until its publish/subscribe loop exists) without treating unrelated events as group-call
 * traffic.
 */
internal fun classifyGroupCallEvent(rawType: String): GroupCallEventKind {
    val type = rawType.lowercase(Locale.ROOT)
    if (!type.contains("group")) return GroupCallEventKind.Ignored
    return when {
        type.contains("incoming") -> GroupCallEventKind.Incoming
        type.contains("signal") -> GroupCallEventKind.Signal
        type.contains("join") -> GroupCallEventKind.ParticipantJoined
        type.contains("left") || type.contains("leave") -> GroupCallEventKind.ParticipantLeft
        type.contains("end") -> GroupCallEventKind.Ended
        else -> GroupCallEventKind.Ignored
    }
}

/** Whether a `group-call:ended` event should close the currently ringing [invite]. */
internal fun shouldDismissGroupInvite(invite: GroupCallInvite?, eventCallId: String?): Boolean {
    if (invite == null) return false
    return eventCallId == null || invite.callId == eventCallId
}

