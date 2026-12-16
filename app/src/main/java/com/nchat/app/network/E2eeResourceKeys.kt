package com.nchat.app.network

import com.nchat.app.data.ServiceLocator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Distributes per-resource symmetric keys (status/poll/profile/SFrame) via
 * pairwise Double-Ratchet envelopes — same envelopes as 1:1 messages, just
 * a different payload type. The server stores envelope + recipient_identity_key
 * and serves it only to the intended recipient.
 *
 * Body of the envelope payload is base64(32-byte key). Type distinguishes
 * the resource so a replay cannot cross surfaces.
 */
object E2eeResourceKeys {

    // Which stage the status-key hand-off actually stopped at. Plain volatile
    // strings: the waiting screens poll them and print them, so a screenshot of
    // the error names the broken step (no key on the server / will not open /
    // cannot reach the server / delivery to friends pending) instead of leaving
    // everyone to guess (owner request, 2026-12-16).
    @Volatile var lastStatusKeyNote: String = ""
    @Volatile var lastHandoffNote: String = ""
    /** Why the last hand-off attempt failed, in the poster's own words — kept apart
     *  from the retry countdown so both show together on the own-status line. */
    @Volatile var lastHandoffDetail: String = ""
    @Volatile var lastSealError: String? = null

    // Cache of decrypted symmetric keys (statusId -> 32B, pollId -> 32B, etc.)
    // Also persisted encrypted with localSeal to survive restarts.
    private val statusCache = mutableMapOf<String, ByteArray>()
    private val pollCache = mutableMapOf<String, ByteArray>()
    private val profileCache = mutableMapOf<String, ByteArray>()
    private val sframeCache = mutableMapOf<String, ByteArray>() // callId -> key

    private fun storeDir(): File? {
        return try {
            val ctx = ServiceLocator::class.java.getDeclaredField("appContext").let { f ->
                f.isAccessible = true
                f.get(ServiceLocator) as? android.content.Context
            } ?: return null
            val dir = File(ctx.filesDir, "e2ee_resource_keys")
            if (!dir.exists()) dir.mkdirs()
            dir
        } catch (_: Exception) { null }
    }

    private fun fileFor(name: String): File? = storeDir()?.let { File(it, "$name.bin") }

    private fun persist(name: String, key: ByteArray) {
        try {
            val seal = ServiceLocator.endToEnd.localSeal() ?: return
            val f = fileFor(name) ?: return
            val sealed = seal.seal("e2ee_rk:$name", key)
            f.writeBytes(sealed)
        } catch (_: Exception) {}
    }
    private fun load(name: String): ByteArray? {
        try {
            val seal = ServiceLocator.endToEnd.localSeal() ?: return null
            val f = fileFor(name) ?: return null
            if (!f.isFile) return null
            return seal.open("e2ee_rk:$name", f.readBytes())
        } catch (_: Exception) { return null }
    }

    /** App-lifetime scope for the brief "the local seal was not up yet" heal below. */
    private val healScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )

    fun putStatus(statusId: String, key: ByteArray) {
        statusCache[statusId] = key
        val name = "status_$statusId"
        persist(name, key)
        // The local seal comes up asynchronously after a cold start. A key stored
        // before it was ready lives only in memory — and a restart would leave the
        // author unable to open their own status, because the server holds no
        // envelope for the author themselves. Keep trying briefly until the file
        // exists; persist() is a no-op until the seal is there.
        if (fileFor(name)?.isFile != true) {
            healScope.launch {
                repeat(30) {
                    kotlinx.coroutines.delay(2_000)
                    if (fileFor(name)?.isFile == true) return@launch
                    persist(name, key)
                }
            }
        }
    }
    fun getStatus(statusId: String): ByteArray? {
        statusCache[statusId]?.let { return it }
        load("status_$statusId")?.let { statusCache[statusId] = it; return it }
        return null
    }
    fun putPoll(pollId: String, key: ByteArray) {
        pollCache[pollId] = key
        persist("poll_$pollId", key)
    }
    fun getPoll(pollId: String): ByteArray? {
        pollCache[pollId]?.let { return it }
        load("poll_$pollId")?.let { pollCache[pollId] = it; return it }
        return null
    }
    fun putProfile(ownerId: String, key: ByteArray) {
        profileCache[ownerId] = key
        persist("profile_$ownerId", key)
    }
    fun getProfile(ownerId: String): ByteArray? {
        profileCache[ownerId]?.let { return it }
        load("profile_$ownerId")?.let { profileCache[ownerId] = it; return it }
        return null
    }
    fun putSFrame(callId: String, key: ByteArray) {
        sframeCache[callId] = key
        persist("sframe_$callId", key)
    }
    fun getSFrame(callId: String): ByteArray? {
        sframeCache[callId]?.let { return it }
        load("sframe_$callId")?.let { sframeCache[callId] = it; return it }
        return null
    }

    // ── Sealing helpers ──────────────────────────────────────────────

    private suspend fun sealForRecipients(
        recipients: List<String>,
        payloadType: Int,
        key: ByteArray,
        clientIdPrefix: String,
        resourceId: String
    ): Pair<List<GroupKey>, List<String>> {
        if (recipients.isEmpty()) return emptyList<GroupKey>() to emptyList()
        val messaging = ServiceLocator.endToEnd.messaging()
        // SealedMessaging interface does not expose raw seal; E2eeClient does.
        val client = messaging as? E2eeClient ?: return emptyList<GroupKey>() to recipients.distinct()
        val body = encodeBase64(key) ?: return emptyList<GroupKey>() to recipients.distinct()
        val payload = E2eePayload(payloadType, body)
        val out = mutableListOf<GroupKey>()
        val failed = mutableListOf<String>()
        for (peerId in recipients.distinct()) {
            try {
                val clientId = "$clientIdPrefix:$resourceId:$peerId"
                val sealed = client.seal(peerId, clientId, payload)
                if (sealed == null) {
                    // No envelope could be sealed for this peer (no usable session yet).
                    // Dropping them quietly used to report a hand-off that never
                    // happened as a success — the viewer waited on a key that was never
                    // sent. They are reported so the caller retries.
                    failed += peerId
                    // The specific reason (own keys vs the friend's bundle) lives
                    // in SealDiag, set by the session attempt that just failed.
                    lastSealError = null
                    continue
                }
                out.add(GroupKey(peerId, sealed.recipientIdentity, sealed.envelope))
            } catch (e: Exception) {
                // This peer's envelope could not be sealed (a missing session, a key that
                // changed). Skipping quietly used to leave that viewer with a status it
                // could never open — the id is reported so the caller can try again later.
                failed += peerId
                lastSealError = e.message?.take(70) ?: e::class.java.simpleName
            }
        }
        return out to failed
    }

    private suspend fun revealEnvelope(
        ownerId: String,
        resourceId: String,
        envelope: String
    ): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val messaging = ServiceLocator.endToEnd.messaging()
            // clientId we used for sealing was "$prefix:$resourceId:$recipientId"
            // For reveal we need peerId=ownerId, messageId=resourceId, clientId=prefix:resourceId:me
            // But our seal used recipient-specific clientId, so reveal must try both
            // variants: first try the exact clientId, then fallback to resourceId alone.
            val myId = ServiceLocator.tokens.userId ?: return@withContext null
            val prefixes = listOf("status", "poll", "profile", "sframe")
            for (prefix in prefixes) {
                val clientId = "$prefix:$resourceId:$myId"
                val payload = messaging.reveal(ownerId, resourceId, clientId, false, envelope)
                if (payload != null && payload.body.isNotBlank()) {
                    decodeBase64(payload.body)?.let { return@withContext it }
                }
                // Also try without prefix
                val payload2 = messaging.reveal(ownerId, resourceId, resourceId, false, envelope)
                if (payload2 != null && payload2.body.isNotBlank()) {
                    decodeBase64(payload2.body)?.let { return@withContext it }
                }
            }
            null
        } catch (_: Exception) { null }
    }

    // ── Public API ───────────────────────────────────────────────────

    /**
     * Hands the status key to every recipient. Returns the recipient ids that did **not**
     * get it (a seal that failed, a batch the Worker refused after retries) — empty means
     * every viewer can open the status. The caller retries the failures later; a quiet
     * `Unit` here used to turn one failed request into permanent "waiting for the key"
     * screens for everyone on the list.
     */
    suspend fun distributeStatusKey(statusId: String, key: ByteArray, recipientIds: List<String>): List<String> {
        if (recipientIds.isEmpty()) return emptyList()
        val (envelopes, sealFailures) = sealForRecipients(recipientIds, E2eePayload.STATUS_KEY, key, "status", statusId)
        val failed = sealFailures.toMutableList()
        var skippedTotal = 0
        var firstHttp: Int? = null
        var firstHttpMsg: String? = null
        var anyNetwork = false
        var anyUpload = false
        // When a seal failed, ask the server whether THIS phone even has keys:
        // the difference between "my account never registered keys" and "my
        // friend's account has none" is the whole fix on the seal side.
        var ownKeysNote: String? = null
        if (sealFailures.isNotEmpty()) {
            ownKeysNote = ownKeysVerdict()
        }
        if (envelopes.isNotEmpty()) {
            // The Worker accepts at most 100 envelopes per request. Upserts make
            // each retry idempotent; process every bounded batch so one failed
            // request does not prevent later recipients from receiving the key.
            val batches = statusKeyEnvelopeBatches(envelopes)
            for ((batchIndex, batch) in batches.withIndex()) {
                var delivered = false
                var skipped = 0
                for (attempt in 0 until 3) {
                    try {
                        skipped = ServiceLocator.api.distributeStatusKeys(statusId, batch)
                        delivered = true
                        break
                    } catch (e: ApiException) {
                        if (firstHttp == null) {
                            firstHttp = e.status
                            firstHttpMsg = e.message
                        }
                        if (attempt < 2) kotlinx.coroutines.delay(400L * (attempt + 1))
                    } catch (_: Exception) {
                        anyNetwork = true
                        if (attempt < 2) kotlinx.coroutines.delay(400L * (attempt + 1))
                    }
                }
                skippedTotal += skipped
                if (!delivered || skipped > 0) {
                    // A Worker refusal (policy or a rotated identity) counts as not
                    // delivered: the refused viewers would otherwise wait on a key that
                    // was never stored for them. Upserts make the retry harmless for the
                    // recipients who did get theirs.
                    if (!delivered && firstHttp == null && !anyNetwork) anyUpload = true
                    android.util.Log.w(
                        "E2eeResourceKeys",
                        "status key hand-off incomplete for batch ${batchIndex + 1}/${batches.size}: $statusId (delivered=$delivered skipped=$skipped)"
                    )
                    failed += batch.map { it.recipientId }
                }
            }
        }
        putStatus(statusId, key)
        val stillMissing = failed.distinct()
        // The reason, in plain words: this line sits next to the retry countdown
        // on the owner's own status, so one screenshot names the failing stage.
        val detail = buildList {
            if (sealFailures.isNotEmpty()) {
                add("could not seal for ${sealFailures.size}: ${lastSealError ?: SealDiag.lastFailure ?: "no usable session"}")
            }
            ownKeysNote?.let { add(it) }
            if (skippedTotal > 0) add("server skipped $skippedTotal (identity or privacy)")
            firstHttp?.let { add("server refused with HTTP $it${firstHttpMsg?.let { m -> ": $m" } ?: ""}") }
            if (anyNetwork) add("cannot reach the server")
            if (anyUpload) add("upload failed after retries")
        }.joinToString(" · ")
        lastHandoffDetail = detail
        lastHandoffNote = if (stillMissing.isEmpty()) {
            "sent to all ${recipientIds.size} friend(s)"
        } else if (detail.isNotBlank()) {
            "$detail — retrying"
        } else {
            "not yet for ${stillMissing.size} of ${recipientIds.size} — retrying"
        }
        return stillMissing
    }

    /**
     * What the server says about THIS phone's own keys. The waiting screens
     * print it next to "no key for this phone yet": a viewer that never
     * uploaded its own keys can never be sealed for, which is a different fix
     * than a poster whose hand-off has not landed.
     */
    private suspend fun ownKeysVerdict(): String = try {
        ServiceLocator.api.keyStatus()
        "this phone's keys are registered"
    } catch (e: ApiException) {
        if (e.status == 404 || e.status == NChatApi.KEYS_NOT_SET_UP) {
            "THIS PHONE HAS NO KEYS ON THE SERVER"
        } else {
            "key status check failed (HTTP ${e.status})"
        }
    } catch (_: Exception) {
        "key status check unreachable"
    }

    suspend fun fetchStatusKey(statusId: String, ownerId: String): ByteArray? {
        getStatus(statusId)?.let { lastStatusKeyNote = "key already on this phone"; return it }
        val dto = try {
            ServiceLocator.api.fetchStatusKey(statusId)
        } catch (e: ApiException) {
            // The server's own words decide the diagnosis: "No key for this
            // status" means the poster's hand-off never landed, while
            // "Request failed (404)" means this worker has no such route at all.
            val base = if (e.status == 404) {
                "server says: ${e.message}"
            } else {
                "server error ${e.status}: ${e.message}"
            }
            lastStatusKeyNote = "$base · ${ownKeysVerdict()}"
            // If this phone has no keys on the server, register them now: the
            // poster's next retry fetches this phone's bundle and the envelope
            // can then be sealed for it.
            ServiceLocator.syncE2eeKeys(force = false)
            return null
        } catch (_: Exception) {
            lastStatusKeyNote = "cannot reach the server"
            return null
        } ?: run {
            lastStatusKeyNote = "the server has no key for this phone yet · ${ownKeysVerdict()}"
            ServiceLocator.syncE2eeKeys(force = false)
            return null
        }
        val key = revealEnvelope(ownerId, statusId, dto.envelope) ?: run {
            lastStatusKeyNote = "the key arrived but would not open"
            return null
        }
        putStatus(statusId, key)
        lastStatusKeyNote = "key opened"
        return key
    }

    /**
     * Opens every missing key of one feed in a single request, instead of one
     * round trip per status — that per-status walk is what made a contact's
     * list take seconds to show anything readable. [items] pairs each status id
     * with its author's id (the peer the envelope was sealed on).
     */
    suspend fun fetchStatusKeysBatch(items: List<Pair<String, String>>): Int {
        if (items.isEmpty()) return 0
        return try {
            val owners = items.toMap()
            var opened = 0
            for (batch in items.distinctBy { it.first }.chunked(MAX_STATUS_KEY_ENVELOPES_PER_REQUEST)) {
                val dto = ServiceLocator.api.fetchStatusKeys(batch.map { it.first })
                for (entry in dto.keys) {
                    val owner = owners[entry.statusId] ?: continue
                    revealEnvelope(owner, entry.statusId, entry.envelope)?.let {
                        putStatus(entry.statusId, it)
                        opened++
                    }
                }
            }
            lastStatusKeyNote = if (opened > 0) "keys arrived and opened" else "the server has no keys for this phone yet"
            opened
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) {
            lastStatusKeyNote = "cannot reach the server"
            0
        }
    }

    suspend fun distributePollKey(pollId: String, key: ByteArray, recipientIds: List<String>) {
        if (recipientIds.isEmpty()) return
        val (envelopes, _) = sealForRecipients(recipientIds, E2eePayload.POLL_KEY, key, "poll", pollId)
        if (envelopes.isNotEmpty()) {
            try { ServiceLocator.api.distributePollKeys(pollId, envelopes) } catch (_: Exception) {}
        }
        putPoll(pollId, key)
    }

    suspend fun fetchPollKey(pollId: String, ownerId: String? = null): ByteArray? {
        getPoll(pollId)?.let { return it }
        // poll envelope doesn't carry owner, but we can fetch by pollId and try reveal with any peer that voted/created
        val dto = try { ServiceLocator.api.fetchPollKey(pollId) } catch (_: Exception) { null } ?: return null
        // If owner known, use it; otherwise try reveal with poll creator as peer (we don't have creator here, so try empty)
        val peer = ownerId ?: dto.pollId ?: pollId
        val key = revealEnvelope(peer, pollId, dto.envelope) ?: run {
            // Fallback: try reveal with pollId as peer (for self)
            revealEnvelope(pollId, pollId, dto.envelope)
        }
        if (key != null) putPoll(pollId, key)
        return key
    }

    suspend fun distributeProfileKey(key: ByteArray, recipientIds: List<String>) {
        if (recipientIds.isEmpty()) return
        val myId = ServiceLocator.tokens.userId ?: return
        val (envelopes, _) = sealForRecipients(recipientIds, E2eePayload.PROFILE_KEY, key, "profile", myId)
        if (envelopes.isNotEmpty()) {
            try { ServiceLocator.api.distributeProfileKeys(envelopes) } catch (_: Exception) {}
        }
        putProfile(myId, key)
    }

    suspend fun fetchProfileKey(ownerId: String): ByteArray? {
        getProfile(ownerId)?.let { return it }
        val dto = try { ServiceLocator.api.fetchProfileKey(ownerId) } catch (_: Exception) { null } ?: return null
        val key = revealEnvelope(ownerId, ownerId, dto.envelope) ?: return null
        putProfile(ownerId, key)
        return key
    }

    suspend fun distributeSFrameKey(callId: String, key: ByteArray, recipientIds: List<String>, isGroup: Boolean = false) {
        if (recipientIds.isEmpty()) return
        val kind = "sframe_key"
        val (envelopes, _) = sealForRecipients(recipientIds, E2eePayload.SFRAME_KEY, key, "sframe", callId)
        if (envelopes.isNotEmpty()) {
            try {
                if (isGroup) ServiceLocator.api.distributeGroupCallKeys(callId, kind, envelopes)
                else ServiceLocator.api.distributeCallKeys(callId, kind, envelopes)
            } catch (_: Exception) {}
        }
        putSFrame(callId, key)
    }

    suspend fun fetchSFrameKeys(callId: String, isGroup: Boolean = false): List<ByteArray> {
        // Returns all SFrame keys for this call that were sealed for me
        val result = mutableListOf<ByteArray>()
        try {
            val envelope = if (isGroup) ServiceLocator.api.fetchGroupCallKeys(callId, "sframe_key") else ServiceLocator.api.fetchCallKeys(callId, "sframe_key")
            for (k in envelope.keys) {
                revealEnvelope(k.senderId, callId, k.envelope)?.let { result.add(it); putSFrame(callId, it) }
            }
        } catch (_: Exception) {}
        // Also check local cache
        getSFrame(callId)?.let { if (it !in result) result.add(it) }
        return result
    }
}
