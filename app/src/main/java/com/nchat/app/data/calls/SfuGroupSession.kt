package com.nchat.app.data.calls

import android.content.Context
import com.nchat.app.core.diagnostics.CallTrace
import com.nchat.app.network.SfuPublicationDto
import com.nchat.app.network.SfuTracksEnvelope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * A group call over an SFU instead of a mesh.
 *
 * The mesh gave every phone one upload per participant, which is why it stopped at eight. Here the
 * phone makes **two** connections to one server and nothing else: one to publish its microphone, one
 * to receive everybody. Fifteen people then cost a phone one encoder and one upload, the same as a
 * two-person call.
 *
 * Audio only, deliberately. Fifteen decoded cameras would not fit in a handset — WhatsApp does not
 * attempt it either — so above the mesh's ceiling a group call becomes a voice call, and the screen
 * says so rather than pretending a camera is coming. Below it, the mesh still carries video.
 *
 * The shape is Cloudflare's, from their Connection API reference:
 *
 *  * **publish** — offer from one transceiver (`sendonly`), `POST tracks/new` with that offer and
 *    the transceiver's `mid`; their answer is applied directly, no renegotiation needed;
 *  * **receive** — a second session asks for `{location:'remote', sessionId, trackName}`; the
 *    response carries an *offer* from the SFU, which is answered locally and then submitted with
 *    `PUT renegotiate`.
 *
 * The app secret never appears here: every request goes through [Server], which is the repository
 * talking to our worker. Negotiation is non-trickle — candidates gathered into the SDP — because
 * trickle to a server would need its own transport for no gain.
 */
internal class SfuGroupSession(
    private val appContext: Context,
    private val myId: String,
    private val iceServers: List<PeerConnection.IceServer>,
    private val server: Server,
    private val listener: Listener
) {

    /** Everything that needs the app secret, and therefore lives on the server side. */
    interface Server {
        suspend fun newSession(): String?
        suspend fun tracks(
            sessionId: String,
            offer: String?,
            local: List<LocalTrack>,
            remote: List<RemoteTrack>
        ): SfuTracksEnvelope?

        suspend fun renegotiate(sessionId: String, answer: String): Boolean
        suspend fun publish(sessionId: String, tracks: List<String>)
        suspend fun publications(): List<SfuPublicationDto>
        suspend fun close(sessionId: String)
    }

    interface Listener {
        /** The line is up: the microphone is published and anyone else can be heard. */
        fun onReady()

        /** Somebody's audio is arriving. */
        fun onPeerAudio(peerId: String)

        /** That participant's stream is gone. */
        fun onPeerGone(peerId: String)

        fun onError(message: String)
    }

    data class LocalTrack(val mid: String?, val name: String)
    data class RemoteTrack(val sessionId: String, val name: String)

    private class Created(val sdp: String, val mid: String?)

    private val io = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "nchat-sfu").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private var publisher: PeerConnection? = null
    private var subscriber: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null

    /** Waiting for ICE gathering to finish, on whichever connection is currently negotiating. */
    @Volatile
    private var gathering: CountDownLatch? = null

    private var publisherSession: String? = null
    private var subscriberSession: String? = null
    private val subscribed = mutableSetOf<String>()
    private val sessionToUser = mutableMapOf<String, String>()
    private val midToUser = mutableMapOf<String, String>()
    private var closed = false

    suspend fun start(publisherSessionId: String): Boolean {
        if (closed) return false
        val factory = WebRtcFactory.factory ?: run {
            listener.onError("Media engine unavailable")
            return false
        }
        publisherSession = publisherSessionId
        CallTrace.step("sfu: publishing into session")

        val created = withContext(io) { createPublisher(factory) } ?: run {
            listener.onError("Could not open the media channel")
            return false
        }
        val answer = runCatching {
            server.tracks(
                sessionId = publisherSessionId,
                offer = created.sdp,
                local = listOf(LocalTrack(created.mid, "audio")),
                remote = emptyList()
            )
        }.getOrNull()
        val description = answer?.sessionDescription
        if (description == null) {
            listener.onError("The media server did not answer")
            return false
        }
        if (!withContext(io) { publisher?.setRemoteDescriptionSuspending(description.toSession()) == true }) {
            listener.onError("The call could not start")
            return false
        }
        runCatching { server.publish(publisherSessionId, listOf("audio")) }
        CallTrace.step("sfu: published, listening for others")
        listener.onReady()
        return true
    }

    /**
     * Asks for everybody we are not yet receiving.
     *
     * Idempotent and cheap — the repository calls it on a slow tick, so a participant who joins,
     * leaves or re-joins is picked up within a few seconds without any new event plumbing.
     */
    suspend fun refreshSubscriptions(): Int {
        if (closed) return 0
        val publications = runCatching { server.publications() }.getOrNull() ?: return 0
        publications.forEach { sessionToUser[it.sessionId] = it.userId }

        val fresh = publications.filter { publication ->
            publication.sessionId.isNotBlank() &&
                publication.userId.isNotBlank() &&
                publication.userId != myId &&
                publication.tracks.contains("audio") &&
                subscribed.add(publication.sessionId)
        }
        if (fresh.isEmpty()) return 0

        val session = ensureSubscriber() ?: run {
            fresh.forEach { subscribed.remove(it.sessionId) }
            return 0
        }
        val envelope = runCatching {
            server.tracks(
                sessionId = session,
                offer = null,
                local = emptyList(),
                remote = fresh.map { RemoteTrack(it.sessionId, "audio") }
            )
        }.getOrNull()
        val description = envelope?.sessionDescription
        if (envelope == null || description == null) {
            fresh.forEach { subscribed.remove(it.sessionId) }
            CallTrace.step("sfu: subscribe refused for ${fresh.size}")
            return 0
        }

        // Before the offer is applied: the answer's mids are how arriving tracks find their owner.
        envelope.tracks.forEach { track ->
            if (track.location == "remote") {
                val mid = track.mid
                val user = track.sessionId?.let { sessionToUser[it] }
                if (mid != null && user != null) midToUser[mid] = user
            }
        }

        val localAnswer = withContext(io) { answerRemoteOffer(description.toSession()) }
        if (localAnswer == null) {
            fresh.forEach { subscribed.remove(it.sessionId) }
            listener.onError("Could not answer the media server")
            return 0
        }
        val accepted = runCatching { server.renegotiate(session, localAnswer) }.getOrNull() == true
        if (!accepted) fresh.forEach { subscribed.remove(it.sessionId) }
        return fresh.size
    }

    fun setMuted(muted: Boolean) {
        runCatching { audioTrack?.setEnabled(!muted) }
    }

    suspend fun close() {
        if (closed) return
        closed = true
        val pub = publisherSession
        val sub = subscriberSession
        withContext(io) {
            runCatching { publisher?.close() }
            runCatching { publisher?.dispose() }
            publisher = null
            runCatching { subscriber?.close() }
            runCatching { subscriber?.dispose() }
            subscriber = null
            runCatching { audioTrack?.dispose() }
            audioTrack = null
            runCatching { audioSource?.dispose() }
            audioSource = null
        }
        runCatching { if (pub != null) server.close(pub) }
        runCatching { if (sub != null) server.close(sub) }
        CallTrace.step("sfu: closed")
    }

    // ------------------------------------------------------------------ internals

    private fun ensureAudio(): AudioTrack? {
        audioTrack?.let { return it }
        val factory = WebRtcFactory.factory ?: return null
        val source = runCatching { factory.createAudioSource(MediaConstraints()) }.getOrNull() ?: return null
        val track = runCatching { factory.createAudioTrack("nchat-sfu-audio", source) }.getOrNull() ?: return null
        audioSource = source
        audioTrack = track
        return track
    }

    private fun createPublisher(factory: PeerConnectionFactory): Created? {
        val track = ensureAudio() ?: return null
        val connection = newConnection(publisherObserver) ?: return null
        publisher = connection
        val transceiver = runCatching {
            connection.addTransceiver(
                track,
                RtpTransceiver.RtpTransceiverInit(
                    RtpTransceiver.RtpTransceiverDirection.SEND_ONLY,
                    listOf(STREAM_ID)
                )
            )
        }.getOrNull()
        if (transceiver == null) {
            listener.onError("Could not publish the microphone")
            return null
        }
        val offer = connection.createOfferSuspending() ?: return null
        if (!connection.setLocalDescriptionSuspending(offer)) return null
        awaitGathering()
        // Re-read after gathering: the description now carries the candidates, not just the offer.
        val sdp = connection.localDescription?.description ?: offer.description
        return Created(sdp, transceiver.mid)
    }

    private suspend fun ensureSubscriber(): String? {
        if (subscriber == null) {
            val connection = withContext(io) { newConnection(subscriberObserver) } ?: return null
            subscriber = connection
        }
        val existing = subscriberSession
        if (existing != null) return existing
        val session = runCatching { server.newSession() }.getOrNull() ?: return null
        subscriberSession = session
        return session
    }

    private fun answerRemoteOffer(offer: SessionDescription): String? {
        val connection = subscriber ?: return null
        if (!connection.setRemoteDescriptionSuspending(offer)) return null
        val answer = connection.createAnswerSuspending() ?: return null
        if (!connection.setLocalDescriptionSuspending(answer)) return null
        awaitGathering()
        return connection.localDescription?.description ?: answer.description
    }

    private fun newConnection(observer: PeerConnection.Observer): PeerConnection? {
        val factory = WebRtcFactory.factory ?: return null
        gathering = CountDownLatch(1)
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            // GATHER_ONCE, not GATHER_CONTINUALLY: the SDP has to be final before it is sent, because
            // there is no second channel to trickle candidates down.
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
        }
        return runCatching { factory.createPeerConnection(config, observer) }.getOrNull()
    }

    private fun awaitGathering() {
        val latch = gathering ?: return
        latch.await(ICE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    }

    private val publisherObserver = observer { _, _ -> }

    private val subscriberObserver = observer { transceiver, _ ->
        val mid = transceiver?.mid ?: return@observer
        val user = midToUser[mid] ?: return@observer
        listener.onPeerAudio(user)
    }

    private fun observer(onTrack: (RtpTransceiver?, RtpReceiver?) -> Unit) =
        object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate?) = Unit
            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                when (newState) {
                    PeerConnection.PeerConnectionState.CONNECTED -> CallTrace.step("sfu: connected")
                    PeerConnection.PeerConnectionState.FAILED -> listener.onError("Lost the media server")
                    else -> Unit
                }
            }

            override fun onTrack(transceiver: RtpTransceiver?) {
                val receiver = transceiver?.receiver
                onTrack(transceiver, receiver)
            }

            override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) = Unit
            override fun onStandardizedIceConnectionChange(state: PeerConnection.IceConnectionState?) = Unit
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
                if (state == PeerConnection.IceGatheringState.COMPLETE) gathering?.countDown()
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
            override fun onSelectedCandidatePairChanged(event: org.webrtc.CandidatePairChangeEvent?) = Unit
            override fun onAddStream(stream: MediaStream?) = Unit
            override fun onRemoveStream(stream: MediaStream?) = Unit
            override fun onDataChannel(channel: org.webrtc.DataChannel?) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) = Unit
        }

    private fun PeerConnection.createOfferSuspending(): SessionDescription? = waitForSdp { observer ->
        createOffer(observer, MediaConstraints())
    }

    private fun PeerConnection.createAnswerSuspending(): SessionDescription? = waitForSdp { observer ->
        createAnswer(observer, MediaConstraints())
    }

    private fun PeerConnection.setLocalDescriptionSuspending(sdp: SessionDescription): Boolean =
        waitForSet { observer -> setLocalDescription(observer, sdp) }

    private fun PeerConnection.setRemoteDescriptionSuspending(sdp: SessionDescription): Boolean =
        waitForSet { observer -> setRemoteDescription(observer, sdp) }

    private fun waitForSdp(start: (SdpObserver) -> Unit): SessionDescription? {
        var result: SessionDescription? = null
        val latch = CountDownLatch(1)
        start(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                result = sdp
                latch.countDown()
            }

            override fun onSetSuccess() = latch.countDown()
            override fun onCreateFailure(error: String?) = latch.countDown()
            override fun onSetFailure(error: String?) = latch.countDown()
        })
        latch.await(SDP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        return result
    }

    private fun waitForSet(start: (SdpObserver) -> Unit): Boolean {
        var ok = false
        val latch = CountDownLatch(1)
        start(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) = Unit
            override fun onSetSuccess() {
                ok = true
                latch.countDown()
            }

            override fun onCreateFailure(error: String?) = latch.countDown()
            override fun onSetFailure(error: String?) = latch.countDown()
        })
        latch.await(SDP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        return ok
    }

    private fun com.nchat.app.network.SfuSessionDescriptionDto.toSession(): SessionDescription =
        SessionDescription(
            if (type.equals("answer", ignoreCase = true)) SessionDescription.Type.ANSWER
            else SessionDescription.Type.OFFER,
            sdp
        )

    private companion object {
        const val STREAM_ID = "nchat-sfu"
        const val SDP_TIMEOUT_MS = 4_000L
        const val ICE_TIMEOUT_MS = 5_000L
    }
}
