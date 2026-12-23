package com.nchat.app.network

import com.nchat.app.core.util.statusHandoffShortfall
import com.nchat.app.data.ServiceLocator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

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

    // Diagnostic stage notes polled by waiting screens and the owner's own
    // status viewer so failures identify the broken step without guessing.
    // The per-status maps are what the screens read: a global "last" note is
    // whatever finished most recently, and showing it beside a different status
    // is how one broken hand-off looked like every status failing.
    @Volatile var lastStatusKeyNote: String = ""
    @Volatile var lastHandoffNote: String = ""
    @Volatile var lastHandoffDetail: String = ""
    @Volatile var lastSealError: String? = null
    private val statusKeyNotes = ConcurrentHashMap<String, String>()
    private val handoffNotesByStatus = ConcurrentHashMap<String, String>()
    private val heldPeersByStatus = ConcurrentHashMap<String, Set<String>>()

    // Thread-safe caches of decrypted symmetric keys (statusId -> 32B, etc.).
    // Cleared synchronously on every sign-out or account switch via clearMemory().
    private val statusCache = ConcurrentHashMap<String, ByteArray>()
    private val pollCache = ConcurrentHashMap<String, ByteArray>()
    private val profileCache = ConcurrentHashMap<String, ByteArray>()
    private val sframeCache = ConcurrentHashMap<String, ByteArray>() // callId -> key

    /** Incremented on every sign-out/switch so stale heal/fetch tasks cannot cross accounts. */
    private val sessionGeneration = AtomicLong(0L)

    private data class CachedOwnKeysVerdict(
        val owner: String,
        val generation: Long,
        val recordedAtMs: Long,
        val verdict: OwnKeysVerdict
    )

    private const val OWN_KEYS_VERDICT_TTL_MS = 60_000L

    @Volatile
    private var cachedOwnKeysVerdict: CachedOwnKeysVerdict? = null

    /** Returns the latest diagnostic note for [statusId] without leaking notes from other statuses. */
    fun statusKeyNoteFor(statusId: String): String =
        if (statusId.isBlank()) "" else statusKeyNotes[statusId].orEmpty()

    /**
     * The owner's key-delivery line for **this** status only.
     *
     * Hand-off runs per status and finishes at different times; [lastHandoffNote] answers
     * "whatever finished last", which is why one friend without a usable bundle used to put
     * "could not seal for 1" under a status that had been delivered everywhere. The viewer
     * reads this, so the line it draws is about the update being looked at.
     */
    fun handoffNoteFor(statusId: String): String =
        if (statusId.isBlank()) "" else handoffNotesByStatus[statusId].orEmpty()

    /** Records the hand-off outcome of ONE status (see [handoffNoteFor]). */
    fun noteStatusHandoff(statusId: String, note: String) {
        if (statusId.isNotBlank()) handoffNotesByStatus[statusId] = note
        lastHandoffNote = note
    }

    /**
     * The key reached this phone but the payload behind it will not open — a different failure
     * from a missing key, and the screens say so instead of spinning under "key opened".
     */
    fun noteStatusPayloadUnreadable(statusId: String) {
        setStatusKeyNote(statusId, PAYLOAD_UNREADABLE_NOTE)
    }

    /** Wording for [noteStatusPayloadUnreadable], shared with the tests. */
    const val PAYLOAD_UNREADABLE_NOTE: String = "the key is on this phone, but this update could not be opened"

    /** Recipients whose last hand-off for [statusId] was blocked by a safety-code hold. */
    internal fun heldStatusKeyPeers(statusId: String): Set<String> =
        if (statusId.isBlank()) emptySet() else heldPeersByStatus[statusId].orEmpty()

    private fun setStatusKeyNote(statusId: String, note: String) {
        if (statusId.isNotBlank()) statusKeyNotes[statusId] = note
        lastStatusKeyNote = note
    }

    /** Drop all plaintext resource keys from memory and invalidate in-flight writes. */
    fun clearMemory() {
        sessionGeneration.incrementAndGet()
        statusCache.clear()
        pollCache.clear()
        profileCache.clear()
        sframeCache.clear()
        statusKeyNotes.clear()
        handoffNotesByStatus.clear()
        heldPeersByStatus.clear()
        cachedOwnKeysVerdict = null
        SealDiag.clearAll()
        lastStatusKeyNote = ""
        lastHandoffNote = ""
        lastHandoffDetail = ""
        lastSealError = null
    }

    /** Removes persisted key envelopes from disk and clears all in-memory caches. */
    fun eraseDisk(filesDir: File?) {
        clearMemory()
        if (filesDir == null) return
        runCatching { File(filesDir, "e2ee_resource_keys").deleteRecursively() }
    }

    private fun storeDir(): File? {
        return try {
            val ctx = ServiceLocator.appContextForMedia() ?: return null
            val dir = File(ctx.filesDir, "e2ee_resource_keys")
            if (!dir.exists()) dir.mkdirs()
            dir
        } catch (_: Exception) { null }
    }

    private fun fileFor(name: String): File? = storeDir()?.let { File(it, "$name.bin") }

    private fun isCurrentSession(expectedOwner: String?, expectedGen: Long): Boolean =
        !expectedOwner.isNullOrBlank() &&
            sessionGeneration.get() == expectedGen &&
            ServiceLocator.tokens.userId == expectedOwner

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val parent = target.parentFile ?: run { target.writeBytes(bytes); return }
        if (!parent.exists()) parent.mkdirs()
        val temp = File(parent, "${target.name}.${System.nanoTime()}.tmp")
        try {
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) {
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    throw java.io.IOException("Could not save sealed resource key")
                }
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun persist(name: String, key: ByteArray, expectedOwner: String?, expectedGen: Long) {
        try {
            if (!isCurrentSession(expectedOwner, expectedGen)) return
            val seal = ServiceLocator.endToEnd.localSeal() ?: return
            if (!isCurrentSession(expectedOwner, expectedGen)) return
            val f = fileFor(name) ?: return
            val sealed = seal.seal("e2ee_rk:$name", key)
            if (!isCurrentSession(expectedOwner, expectedGen)) return
            writeAtomically(f, sealed)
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

    fun putStatus(statusId: String, key: ByteArray): Boolean {
        if (key.size != E2eeStatus.KEY_BYTES) {
            android.util.Log.w("E2eeResourceKeys", "refusing invalid status key length for $statusId")
            return false
        }
        val owner = runCatching { ServiceLocator.tokens.userId }.getOrNull()
        val gen = sessionGeneration.get()
        if (owner.isNullOrBlank()) return false
        statusCache[statusId] = key
        val name = "status_$statusId"
        persist(name, key, owner, gen)
        // The local seal comes up asynchronously after a cold start. Keep trying
        // briefly until the file exists, but stop immediately if the session ends
        // or changes accounts so keys can never be sealed under another account.
        if (fileFor(name)?.isFile != true) {
            healScope.launch {
                repeat(30) {
                    kotlinx.coroutines.delay(2_000)
                    if (!isCurrentSession(owner, gen)) return@launch
                    if (fileFor(name)?.isFile == true) return@launch
                    persist(name, key, owner, gen)
                }
            }
        }
        return isCurrentSession(owner, gen)
    }

    fun getStatus(statusId: String): ByteArray? {
        statusCache[statusId]?.let { return it }
        val gen = sessionGeneration.get()
        val loaded = load("status_$statusId") ?: return null
        if (sessionGeneration.get() == gen) statusCache[statusId] = loaded
        return loaded
    }

    fun putPoll(pollId: String, key: ByteArray) {
        val owner = runCatching { ServiceLocator.tokens.userId }.getOrNull() ?: return
        val gen = sessionGeneration.get()
        pollCache[pollId] = key
        persist("poll_$pollId", key, owner, gen)
    }

    fun getPoll(pollId: String): ByteArray? {
        pollCache[pollId]?.let { return it }
        val gen = sessionGeneration.get()
        val loaded = load("poll_$pollId") ?: return null
        if (sessionGeneration.get() == gen) pollCache[pollId] = loaded
        return loaded
    }

    fun putProfile(ownerId: String, key: ByteArray) {
        val owner = runCatching { ServiceLocator.tokens.userId }.getOrNull() ?: return
        val gen = sessionGeneration.get()
        profileCache[ownerId] = key
        persist("profile_$ownerId", key, owner, gen)
    }

    fun getProfile(ownerId: String): ByteArray? {
        profileCache[ownerId]?.let { return it }
        val gen = sessionGeneration.get()
        val loaded = load("profile_$ownerId") ?: return null
        if (sessionGeneration.get() == gen) profileCache[ownerId] = loaded
        return loaded
    }

    fun putSFrame(callId: String, key: ByteArray) {
        val owner = runCatching { ServiceLocator.tokens.userId }.getOrNull() ?: return
        val gen = sessionGeneration.get()
        sframeCache[callId] = key
        persist("sframe_$callId", key, owner, gen)
    }

    fun getSFrame(callId: String): ByteArray? {
        sframeCache[callId]?.let { return it }
        val gen = sessionGeneration.get()
        val loaded = load("sframe_$callId") ?: return null
        if (sessionGeneration.get() == gen) sframeCache[callId] = loaded
        return loaded
    }

    // ── Sealing helpers ──────────────────────────────────────────────

    private suspend fun sealForRecipientsWithFailures(
        recipients: List<String>,
        payloadType: Int,
        key: ByteArray,
        clientIdPrefix: String,
        resourceId: String,
        heldOut: MutableSet<String>? = null
    ): Pair<List<GroupKey>, Set<String>> {
        if (recipients.isEmpty()) return emptyList<GroupKey>() to emptySet()
        val uniqueRecipients = recipients.distinct()
        val messaging = ServiceLocator.endToEnd.messaging()
        // SealedMessaging interface does not expose raw seal; E2eeClient does.
        val client = messaging as? E2eeClient ?: return emptyList<GroupKey>() to uniqueRecipients.toSet()
        val body = encodeBase64(key) ?: return emptyList<GroupKey>() to uniqueRecipients.toSet()
        val payload = E2eePayload(payloadType, body)
        val out = mutableListOf<GroupKey>()
        val failed = mutableSetOf<String>()
        for (peerId in uniqueRecipients) {
            SealDiag.clear(peerId)
            try {
                val clientId = "$clientIdPrefix:$resourceId:$peerId"
                val sealed = client.seal(peerId, clientId, payload)
                if (sealed == null) {
                    failed.add(peerId)
                    if (runCatching { client.security(peerId)?.held == true }.getOrDefault(false)) {
                        heldOut?.add(peerId)
                    }
                    lastSealError = SealDiag.take(peerId) ?: "no usable session with a friend"
                } else {
                    SealDiag.clear(peerId)
                    out.add(GroupKey(peerId, sealed.recipientIdentity, sealed.envelope))
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                SealDiag.clear(peerId)
                throw cancelled
            } catch (error: Exception) {
                SealDiag.clear(peerId)
                failed.add(peerId)
                if (runCatching { client.security(peerId)?.held == true }.getOrDefault(false)) {
                    heldOut?.add(peerId)
                }
                lastSealError = sanitizeStatusDiagnostic(error.message, 70)
                    .ifBlank { error::class.java.simpleName }
            }
        }
        return out to failed
    }

    private suspend fun sealForRecipients(
        recipients: List<String>,
        payloadType: Int,
        key: ByteArray,
        clientIdPrefix: String,
        resourceId: String
    ): List<GroupKey> = sealForRecipientsWithFailures(recipients, payloadType, key, clientIdPrefix, resourceId).first

    internal fun statusKeyFetchBatches(items: List<Pair<String, String>>): List<List<Pair<String, String>>> =
        items.distinctBy { it.first }.chunked(MAX_STATUS_KEY_ENVELOPES_PER_REQUEST)

    internal fun validateResourceKey(
        payload: E2eePayload,
        expectedType: Int,
        expectedBytes: Int? = null
    ): ByteArray? {
        if (payload.type != expectedType || payload.body.isBlank()) return null
        val key = decodeBase64(payload.body) ?: return null
        if (expectedBytes != null && key.size != expectedBytes) return null
        return key
    }

    private suspend fun revealEnvelope(
        ownerId: String,
        resourceId: String,
        envelope: String,
        expectedPrefix: String,
        expectedType: Int,
        expectedBytes: Int? = null
    ): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val messaging = ServiceLocator.endToEnd.messaging()
            val myId = ServiceLocator.tokens.userId ?: return@withContext null
            // Match the exact clientId used during sealing so E2eeClient.unreadable
            // is never poisoned by probing unrelated resource prefixes first.
            val clientId = "$expectedPrefix:$resourceId:$myId"
            val payload = messaging.reveal(ownerId, resourceId, clientId, false, envelope)
            if (payload != null) {
                val key = validateResourceKey(payload, expectedType, expectedBytes)
                if (key != null) return@withContext key
                android.util.Log.w(
                    "E2eeResourceKeys",
                    "unexpected $expectedPrefix key payload type=${payload.type} for $resourceId"
                )
            }
            null
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.w("E2eeResourceKeys", "failed to reveal $expectedPrefix key for $resourceId", error)
            null
        }
    }

    /**
     * Returns recipient ids guaranteed to have been committed by the Worker.
     * Because `POST /e2ee/status-keys` reports policy skips only as a count,
     * acknowledge a batch only when `success == true` and every skipped entry
     * is accounted for by `identity_changed`.
     */
    internal fun confirmedStatusKeyRecipients(
        batchIds: Collection<String>,
        success: Boolean,
        skipped: Int,
        identityChanged: Collection<String>
    ): Set<String> {
        if (!success) return emptySet()
        val idSet = batchIds.toSet()
        val changedInBatch = identityChanged.filterTo(mutableSetOf()) { it in idSet }
        return if (skipped == changedInBatch.size) idSet - changedInBatch else emptySet()
    }

    private data class BatchSendResult(
        val undelivered: Set<String>,
        val identityChanged: Set<String>,
        val skippedTotal: Int,
        val firstHttp: Int?,
        val firstHttpMsg: String?,
        val anyNetwork: Boolean,
        val anyUpload: Boolean
    )

    private suspend fun sendStatusKeyBatches(
        statusId: String,
        envelopes: List<GroupKey>,
        owner: String,
        gen: Long
    ): BatchSendResult {
        val undelivered = mutableSetOf<String>()
        val identityChanged = mutableSetOf<String>()
        var skippedTotal = 0
        var firstHttp: Int? = null
        var firstHttpMsg: String? = null
        var anyNetwork = false
        var anyUpload = false
        val client = ServiceLocator.endToEnd.messaging() as? E2eeClient
        // The Worker accepts at most 100 envelopes per request. Upserts make
        // each retry idempotent; process every bounded batch so one failed
        // request does not prevent later recipients from receiving the key.
        val batches = statusKeyEnvelopeBatches(envelopes)
        for ((batchIndex, batch) in batches.withIndex()) {
            if (!isCurrentSession(owner, gen)) {
                return BatchSendResult(emptySet(), emptySet(), skippedTotal, firstHttp, firstHttpMsg, anyNetwork, anyUpload)
            }
            var response: StatusKeyDistributeResponse? = null
            response = sendStatusKeyWithRetry(
                attempts = 3,
                shouldContinue = { isCurrentSession(owner, gen) },
                onHttpError = { status -> if (firstHttp == null) firstHttp = status },
                onHttpDetail = { status, msg ->
                    if (firstHttp == null) {
                        firstHttp = status
                        firstHttpMsg = sanitizeStatusDiagnostic(msg).ifBlank { null }
                    }
                },
                onOtherError = { anyNetwork = true }
            ) {
                ServiceLocator.api.distributeStatusKeys(statusId, batch)
            }
            if (!isCurrentSession(owner, gen)) {
                return BatchSendResult(emptySet(), emptySet(), skippedTotal, firstHttp, firstHttpMsg, anyNetwork, anyUpload)
            }
            if (response == null) {
                if (firstHttp == null && !anyNetwork) anyUpload = true
                undelivered.addAll(batch.map { it.recipientId })
                android.util.Log.w(
                    "E2eeResourceKeys",
                    "status key hand-off failed for batch ${batchIndex + 1}/${batches.size} after retries: $statusId"
                )
            } else {
                skippedTotal += response.skipped
                val batchIds = batch.map { it.recipientId }
                val changedInBatch = response.identityChanged.distinct().filter { it in batchIds }
                identityChanged.addAll(changedInBatch)
                if (response.skipped > changedInBatch.size) {
                    android.util.Log.w(
                        "E2eeResourceKeys",
                        "status key hand-off skipped ${response.skipped - changedInBatch.size} ineligible recipient(s): $statusId"
                    )
                }
                if (isCurrentSession(owner, gen) && client != null) {
                    val confirmed = confirmedStatusKeyRecipients(
                        batchIds = batchIds,
                        success = response.success,
                        skipped = response.skipped,
                        identityChanged = changedInBatch
                    )
                    confirmed.forEach { recipientId ->
                        client.markDelivered(recipientId, "status:$statusId:$recipientId")
                    }
                }
                if (!response.success) {
                    anyUpload = true
                    undelivered.addAll(batchIds)
                }
            }
        }
        return BatchSendResult(undelivered, identityChanged, skippedTotal, firstHttp, firstHttpMsg, anyNetwork, anyUpload)
    }

    // ── Public API ───────────────────────────────────────────────────

    /**
     * Seals and uploads [key] envelopes for [recipientIds]. Returns the subset
     * of recipients whose envelope could not be sealed or delivered so the
     * caller can retry them without dropping the key silently.
     */
    suspend fun distributeStatusKey(statusId: String, key: ByteArray, recipientIds: List<String>): Set<String> {
        if (recipientIds.isEmpty()) return emptySet()
        if (key.size != E2eeStatus.KEY_BYTES) {
            android.util.Log.w("E2eeResourceKeys", "refusing to distribute invalid status key for $statusId")
            return recipientIds.toSet()
        }
        val owner = runCatching { ServiceLocator.tokens.userId }.getOrNull() ?: return emptySet()
        val gen = sessionGeneration.get()
        if (isCurrentSession(owner, gen)) lastSealError = null
        val heldPeers = mutableSetOf<String>()
        val (envelopes, sealFailed) = sealForRecipientsWithFailures(
            recipientIds, E2eePayload.STATUS_KEY, key, "status", statusId, heldOut = heldPeers
        )
        if (!isCurrentSession(owner, gen)) return emptySet()
        val undelivered = sealFailed.toMutableSet()
        var totalSealFailed = sealFailed.size
        var skippedTotal = 0
        var firstHttp: Int? = null
        var firstHttpMsg: String? = null
        var anyNetwork = false
        var anyUpload = false
        if (envelopes.isNotEmpty()) {
            val firstResult = sendStatusKeyBatches(statusId, envelopes, owner, gen)
            undelivered.addAll(firstResult.undelivered)
            skippedTotal += firstResult.skippedTotal
            if (firstHttp == null) {
                firstHttp = firstResult.firstHttp
                firstHttpMsg = firstResult.firstHttpMsg
            }
            anyNetwork = anyNetwork || firstResult.anyNetwork
            anyUpload = anyUpload || firstResult.anyUpload
            val stalePeers = firstResult.identityChanged
            // When a recipient reinstalled or rotated keys (without a verified
            // safety-code hold), retire the stale session once, re-seal against
            // their fresh registered bundle, and resend so they can decrypt.
            if (stalePeers.isNotEmpty() && isCurrentSession(owner, gen)) {
                val client = ServiceLocator.endToEnd.messaging() as? E2eeClient
                val refreshable = stalePeers.filter { peerId ->
                    client != null && client.security(peerId)?.held != true
                }
                val held = stalePeers - refreshable.toSet()
                if (held.isNotEmpty()) {
                    undelivered.addAll(held)
                    if (client != null) {
                        held.filterTo(heldPeers) { peerId ->
                            runCatching { client.security(peerId)?.held == true }.getOrDefault(false)
                        }
                    }
                }
                if (refreshable.isNotEmpty() && client != null) {
                    refreshable.forEach { peerId -> runCatching { client.retireSessions(peerId) } }
                    val (reEnvelopes, reSealFailed) = sealForRecipientsWithFailures(
                        refreshable, E2eePayload.STATUS_KEY, key, "status", statusId, heldOut = heldPeers
                    )
                    undelivered.addAll(reSealFailed)
                    totalSealFailed += reSealFailed.size
                    if (reEnvelopes.isNotEmpty() && isCurrentSession(owner, gen)) {
                        val retryResult = sendStatusKeyBatches(statusId, reEnvelopes, owner, gen)
                        undelivered.addAll(retryResult.undelivered)
                        undelivered.addAll(retryResult.identityChanged)
                        skippedTotal += retryResult.skippedTotal
                        if (firstHttp == null) {
                            firstHttp = retryResult.firstHttp
                            firstHttpMsg = retryResult.firstHttpMsg
                        }
                        anyNetwork = anyNetwork || retryResult.anyNetwork
                        anyUpload = anyUpload || retryResult.anyUpload
                    }
                } else {
                    undelivered.addAll(stalePeers)
                }
            }
        }
        var ownKeysNote: String? = null
        if (totalSealFailed > 0 && isCurrentSession(owner, gen)) {
            val verdict = ownKeysVerdict(owner, gen)
            ownKeysNote = verdict?.text
            if (verdict?.missingOnServer == true && isCurrentSession(owner, gen)) {
                ServiceLocator.syncE2eeKeys(force = false)
            }
        }
        if (isCurrentSession(owner, gen)) {
            if (heldPeers.isEmpty() || undelivered.isEmpty()) {
                heldPeersByStatus.remove(statusId)
            } else {
                heldPeersByStatus[statusId] = heldPeers.toSet()
            }
            putStatus(statusId, key)
            val detail = buildList {
                if (totalSealFailed > 0) {
                    // Neutral wording, deliberately. The server answers 404 for "never
                    // registered" and for "keys withdrawn" alike, so naming either would be
                    // a guess dressed as a fact; the raw reason stays in [lastSealError] for
                    // the log. What is true — and what the owner can act on — is that those
                    // friends' keys are unavailable right now.
                    add(statusHandoffShortfall(totalSealFailed))
                }
                ownKeysNote?.let { add(it) }
                if (skippedTotal > 0) add("server skipped $skippedTotal (identity or privacy)")
                firstHttp?.let {
                    add("server refused with HTTP $it${firstHttpMsg?.let { m -> ": $m" } ?: ""}")
                }
                if (anyNetwork) add("cannot reach the server")
                if (anyUpload) add("upload failed after retries")
            }.joinToString(" · ")
            lastHandoffDetail = detail
            val handoff = if (undelivered.isEmpty()) {
                "sent to all ${recipientIds.size} friend(s)"
            } else if (detail.isNotBlank()) {
                "$detail — retrying"
            } else {
                "not yet for ${undelivered.size} of ${recipientIds.size} — retrying"
            }
            // Recorded against this status: the viewers of other statuses never show it.
            noteStatusHandoff(statusId, handoff)
        }
        if (undelivered.isNotEmpty()) {
            android.util.Log.w(
                "E2eeResourceKeys",
                "status key pending for ${undelivered.size} recipient(s): $statusId"
            )
        }
        return undelivered
    }

    /**
     * Checks whether THIS phone currently has a registered identity key on the server.
     * Uses an account- and generation-scoped TTL cache so repeated 404 polls do not
     * hammer the `limitSend`-guarded `/keys/prekeys` endpoint.
     */
    private suspend fun ownKeysVerdict(
        owner: String,
        gen: Long,
        nowMs: () -> Long = { System.currentTimeMillis() }
    ): OwnKeysVerdict? {
        if (!isCurrentSession(owner, gen)) return null
        val now = nowMs()
        val cached = cachedOwnKeysVerdict
        if (cached != null && cached.owner == owner && cached.generation == gen &&
            isOwnKeysVerdictFresh(cached.recordedAtMs, now, OWN_KEYS_VERDICT_TTL_MS)
        ) {
            return cached.verdict
        }
        val verdict = try {
            ownKeysVerdictFromStatus(ServiceLocator.api.keyStatus())
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ownKeysVerdictFromError(error)
        }
        if (!isCurrentSession(owner, gen)) return null
        cachedOwnKeysVerdict = CachedOwnKeysVerdict(owner, gen, nowMs(), verdict)
        return verdict
    }

    suspend fun fetchStatusKey(statusId: String, ownerId: String): ByteArray? {
        val owner = runCatching { ServiceLocator.tokens.userId }.getOrNull() ?: return null
        val gen = sessionGeneration.get()
        getStatus(statusId)?.let {
            if (isCurrentSession(owner, gen)) setStatusKeyNote(statusId, "key already on this phone")
            return it
        }
        val dto = try {
            ServiceLocator.api.fetchStatusKeyOrThrow(statusId)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: ApiException) {
            if (isCurrentSession(owner, gen)) {
                val safeMsg = sanitizeStatusDiagnostic(error.message)
                val base = if (error.status == 404) {
                    "server says: ${safeMsg.ifBlank { "No key for this status" }}"
                } else {
                    "server error ${error.status}${if (safeMsg.isNotBlank()) ": $safeMsg" else ""}"
                }
                if (error.status == 404) {
                    val verdict = ownKeysVerdict(owner, gen)
                    if (isCurrentSession(owner, gen)) {
                        setStatusKeyNote(
                            statusId,
                            if (verdict != null) "$base · ${verdict.text}" else base
                        )
                        if (verdict?.missingOnServer == true) {
                            ServiceLocator.syncE2eeKeys(force = false)
                        }
                    }
                } else {
                    setStatusKeyNote(statusId, base)
                }
            }
            android.util.Log.w("E2eeResourceKeys", "status key fetch failed for $statusId", error)
            return null
        } catch (error: Exception) {
            if (isCurrentSession(owner, gen)) setStatusKeyNote(statusId, "cannot reach the server")
            android.util.Log.w("E2eeResourceKeys", "status key fetch failed for $statusId", error)
            return null
        }
        val key = revealEnvelope(
            ownerId = ownerId,
            resourceId = statusId,
            envelope = dto.envelope,
            expectedPrefix = "status",
            expectedType = E2eePayload.STATUS_KEY,
            expectedBytes = E2eeStatus.KEY_BYTES
        ) ?: run {
            if (isCurrentSession(owner, gen)) {
                setStatusKeyNote(statusId, "the key arrived but would not open")
            }
            return null
        }
        if (!isCurrentSession(owner, gen)) return null
        putStatus(statusId, key)
        setStatusKeyNote(statusId, "key opened")
        return key
    }

    /**
     * Opens every missing key of one feed in bounded batches of 100 (the Worker
     * limit on `/e2ee/status-keys/fetch`), instead of one round trip per status
     * or a single oversized request that fails with 400. [items] pairs each
     * status id with its author's id (the peer the envelope was sealed on).
     */
    suspend fun fetchStatusKeysBatch(items: List<Pair<String, String>>): Int {
        if (items.isEmpty()) return 0
        val ownerAccount = runCatching { ServiceLocator.tokens.userId }.getOrNull() ?: return 0
        val gen = sessionGeneration.get()
        val owners = items.toMap()
        var opened = 0
        var anyError = false
        for ((batchIndex, batch) in statusKeyFetchBatches(items).withIndex()) {
            if (!isCurrentSession(ownerAccount, gen)) return opened
            val dto = try {
                ServiceLocator.api.fetchStatusKeys(batch.map { it.first })
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                anyError = true
                android.util.Log.w(
                    "E2eeResourceKeys",
                    "status key batch fetch ${batchIndex + 1} failed (${batch.size} items)",
                    error
                )
                continue
            }
            if (!isCurrentSession(ownerAccount, gen)) return opened
            for (entry in dto.keys) {
                if (getStatus(entry.statusId) != null) continue
                val owner = owners[entry.statusId] ?: continue
                val key = revealEnvelope(
                    ownerId = owner,
                    resourceId = entry.statusId,
                    envelope = entry.envelope,
                    expectedPrefix = "status",
                    expectedType = E2eePayload.STATUS_KEY,
                    expectedBytes = E2eeStatus.KEY_BYTES
                )
                if (key == null) {
                    if (isCurrentSession(ownerAccount, gen) && getStatus(entry.statusId) == null) {
                        setStatusKeyNote(entry.statusId, "the key arrived but would not open")
                    }
                    continue
                }
                if (!isCurrentSession(ownerAccount, gen)) return opened
                if (getStatus(entry.statusId) != null) continue
                putStatus(entry.statusId, key)
                statusKeyNotes[entry.statusId] = "key opened"
                opened++
            }
        }
        if (isCurrentSession(ownerAccount, gen)) {
            lastStatusKeyNote = when {
                opened > 0 -> "keys arrived and opened"
                anyError -> "cannot reach the server"
                else -> "the server has no keys for this phone yet"
            }
        }
        return opened
    }

    suspend fun distributePollKey(pollId: String, key: ByteArray, recipientIds: List<String>) {
        if (recipientIds.isEmpty()) return
        val envelopes = sealForRecipients(recipientIds, E2eePayload.POLL_KEY, key, "poll", pollId)
        if (envelopes.isNotEmpty()) {
            try { ServiceLocator.api.distributePollKeys(pollId, envelopes) } catch (_: Exception) {}
        }
        putPoll(pollId, key)
    }

    suspend fun fetchPollKey(pollId: String, ownerId: String? = null): ByteArray? {
        getPoll(pollId)?.let { return it }
        val owner = runCatching { ServiceLocator.tokens.userId }.getOrNull() ?: return null
        val gen = sessionGeneration.get()
        // poll envelope doesn't carry owner, but we can fetch by pollId and try reveal with any peer that voted/created
        val dto = try {
            ServiceLocator.api.fetchPollKey(pollId)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return null
        // If owner known, use it; otherwise try reveal with poll creator as peer (we don't have creator here, so try empty)
        val peer = ownerId ?: dto.pollId ?: pollId
        val key = revealEnvelope(peer, pollId, dto.envelope, "poll", E2eePayload.POLL_KEY, E2eeStatus.KEY_BYTES) ?: run {
            // Fallback: try reveal with pollId as peer (for self)
            revealEnvelope(pollId, pollId, dto.envelope, "poll", E2eePayload.POLL_KEY, E2eeStatus.KEY_BYTES)
        }
        if (key != null && isCurrentSession(owner, gen)) putPoll(pollId, key)
        return if (isCurrentSession(owner, gen)) key else null
    }

    suspend fun distributeProfileKey(key: ByteArray, recipientIds: List<String>) {
        if (recipientIds.isEmpty()) return
        val myId = ServiceLocator.tokens.userId ?: return
        val envelopes = sealForRecipients(recipientIds, E2eePayload.PROFILE_KEY, key, "profile", myId)
        if (envelopes.isNotEmpty()) {
            try { ServiceLocator.api.distributeProfileKeys(envelopes) } catch (_: Exception) {}
        }
        putProfile(myId, key)
    }

    suspend fun fetchProfileKey(ownerId: String): ByteArray? {
        getProfile(ownerId)?.let { return it }
        val owner = runCatching { ServiceLocator.tokens.userId }.getOrNull() ?: return null
        val gen = sessionGeneration.get()
        val dto = try {
            ServiceLocator.api.fetchProfileKey(ownerId)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return null
        val key = revealEnvelope(ownerId, ownerId, dto.envelope, "profile", E2eePayload.PROFILE_KEY, E2eeStatus.KEY_BYTES) ?: return null
        if (!isCurrentSession(owner, gen)) return null
        putProfile(ownerId, key)
        return key
    }

    suspend fun distributeSFrameKey(callId: String, key: ByteArray, recipientIds: List<String>, isGroup: Boolean = false) {
        if (recipientIds.isEmpty()) return
        val kind = "sframe_key"
        val envelopes = sealForRecipients(recipientIds, E2eePayload.SFRAME_KEY, key, "sframe", callId)
        if (envelopes.isNotEmpty()) {
            try {
                if (isGroup) ServiceLocator.api.distributeGroupCallKeys(callId, kind, envelopes)
                else ServiceLocator.api.distributeCallKeys(callId, kind, envelopes)
            } catch (_: Exception) {}
        }
        putSFrame(callId, key)
    }

    suspend fun fetchSFrameKeys(callId: String, isGroup: Boolean = false): List<ByteArray> {
        val owner = runCatching { ServiceLocator.tokens.userId }.getOrNull() ?: return emptyList()
        val gen = sessionGeneration.get()
        // Returns all SFrame keys for this call that were sealed for me
        val result = mutableListOf<ByteArray>()
        try {
            val envelope = if (isGroup) ServiceLocator.api.fetchGroupCallKeys(callId, "sframe_key") else ServiceLocator.api.fetchCallKeys(callId, "sframe_key")
            for (k in envelope.keys) {
                val key = revealEnvelope(k.senderId, callId, k.envelope, "sframe", E2eePayload.SFRAME_KEY) ?: continue
                if (!isCurrentSession(owner, gen)) return emptyList()
                result.add(key)
                putSFrame(callId, key)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {}
        if (!isCurrentSession(owner, gen)) return emptyList()
        // Also check local cache
        getSFrame(callId)?.let { if (it !in result) result.add(it) }
        return result
    }
}

/**
 * Retries a status-key batch upload for HTTP/transient failures while letting
 * [kotlinx.coroutines.CancellationException] propagate immediately so a
 * cancelled call never records a network failure or marks recipients undelivered.
 */
internal data class OwnKeysVerdict(
    val text: String,
    val missingOnServer: Boolean
)

/**
 * Interprets `GET /keys/prekeys`, which returns HTTP 200 with
 * `identity_public_key = null` when this account has never registered keys.
 */
internal fun ownKeysVerdictFromStatus(status: KeyStatusDto): OwnKeysVerdict =
    if (status.identityPublicKey.isNullOrBlank()) {
        OwnKeysVerdict("THIS PHONE HAS NO KEYS ON THE SERVER", missingOnServer = true)
    } else {
        OwnKeysVerdict("this phone's keys are registered", missingOnServer = false)
    }

internal fun ownKeysVerdictFromError(error: Exception): OwnKeysVerdict = when {
    error is ApiException && (error.status == 404 || error.status == NChatApi.KEYS_NOT_SET_UP) ->
        OwnKeysVerdict("THIS PHONE HAS NO KEYS ON THE SERVER", missingOnServer = true)
    error is ApiException ->
        OwnKeysVerdict("key status check failed (HTTP ${error.status})", missingOnServer = false)
    else ->
        OwnKeysVerdict("key status check unreachable", missingOnServer = false)
}

internal fun isOwnKeysVerdictFresh(recordedAtMs: Long, nowMs: Long, ttlMs: Long): Boolean =
    nowMs - recordedAtMs in 0L until ttlMs

internal fun sanitizeStatusDiagnostic(message: String?, maxLen: Int = 80): String =
    message.orEmpty()
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(maxLen)

internal suspend fun <T> sendStatusKeyWithRetry(
    attempts: Int = 3,
    shouldContinue: () -> Boolean = { true },
    onHttpError: (Int) -> Unit = {},
    onOtherError: () -> Unit = {},
    onHttpDetail: (Int, String?) -> Unit = { _, _ -> },
    delayBetweenAttempts: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    call: suspend () -> T
): T? {
    for (attempt in 0 until attempts) {
        if (!shouldContinue()) return null
        try {
            return call()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: ApiException) {
            onHttpDetail(e.status, e.message)
            onHttpError(e.status)
            if (attempt < attempts - 1) delayBetweenAttempts(400L * (attempt + 1))
        } catch (_: Exception) {
            onOtherError()
            if (attempt < attempts - 1) delayBetweenAttempts(400L * (attempt + 1))
        }
    }
    return null
}
