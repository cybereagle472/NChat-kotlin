package com.nchat.app.network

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

    // Thread-safe caches of decrypted symmetric keys (statusId -> 32B, etc.).
    // Cleared synchronously on every sign-out or account switch via clearMemory().
    private val statusCache = ConcurrentHashMap<String, ByteArray>()
    private val pollCache = ConcurrentHashMap<String, ByteArray>()
    private val profileCache = ConcurrentHashMap<String, ByteArray>()
    private val sframeCache = ConcurrentHashMap<String, ByteArray>() // callId -> key

    /** Incremented on every sign-out/switch so stale heal/fetch tasks cannot cross accounts. */
    private val sessionGeneration = AtomicLong(0L)

    /** Drop all plaintext resource keys from memory and invalidate in-flight writes. */
    fun clearMemory() {
        sessionGeneration.incrementAndGet()
        statusCache.clear()
        pollCache.clear()
        profileCache.clear()
        sframeCache.clear()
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

    fun putStatus(statusId: String, key: ByteArray) {
        val owner = runCatching { ServiceLocator.tokens.userId }.getOrNull()
        val gen = sessionGeneration.get()
        if (owner.isNullOrBlank()) return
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
        resourceId: String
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
            try {
                val clientId = "$clientIdPrefix:$resourceId:$peerId"
                val sealed = client.seal(peerId, clientId, payload)
                if (sealed == null) failed.add(peerId)
                else out.add(GroupKey(peerId, sealed.recipientIdentity, sealed.envelope))
            } catch (_: Exception) {
                failed.add(peerId)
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
     * Seals and uploads [key] envelopes for [recipientIds]. Returns the subset
     * of recipients whose envelope could not be sealed or delivered so the
     * caller can retry them without dropping the key silently.
     */
    suspend fun distributeStatusKey(statusId: String, key: ByteArray, recipientIds: List<String>): Set<String> {
        if (recipientIds.isEmpty()) return emptySet()
        val owner = runCatching { ServiceLocator.tokens.userId }.getOrNull() ?: return emptySet()
        val gen = sessionGeneration.get()
        val (envelopes, sealFailed) = sealForRecipientsWithFailures(
            recipientIds, E2eePayload.STATUS_KEY, key, "status", statusId
        )
        if (!isCurrentSession(owner, gen)) return emptySet()
        val undelivered = sealFailed.toMutableSet()
        if (envelopes.isNotEmpty()) {
            // The Worker accepts at most 100 envelopes per request. Upserts make
            // each retry idempotent; process every bounded batch so one failed
            // request does not prevent later recipients from receiving the key.
            val batches = statusKeyEnvelopeBatches(envelopes)
            for ((batchIndex, batch) in batches.withIndex()) {
                if (!isCurrentSession(owner, gen)) return emptySet()
                var delivered = false
                for (attempt in 0 until 3) {
                    if (!isCurrentSession(owner, gen)) return emptySet()
                    try {
                        ServiceLocator.api.distributeStatusKeys(statusId, batch)
                        delivered = true
                        break
                    } catch (_: Exception) {
                        if (attempt < 2) kotlinx.coroutines.delay(400L * (attempt + 1))
                    }
                }
                if (!delivered) {
                    undelivered.addAll(batch.map { it.recipientId })
                    android.util.Log.w(
                        "E2eeResourceKeys",
                        "status key hand-off failed for batch ${batchIndex + 1}/${batches.size} after retries: $statusId"
                    )
                }
            }
        }
        if (isCurrentSession(owner, gen)) putStatus(statusId, key)
        return undelivered
    }

    suspend fun fetchStatusKey(statusId: String, ownerId: String): ByteArray? {
        getStatus(statusId)?.let { return it }
        val owner = runCatching { ServiceLocator.tokens.userId }.getOrNull() ?: return null
        val gen = sessionGeneration.get()
        val dto = try { ServiceLocator.api.fetchStatusKey(statusId) } catch (_: Exception) { null } ?: return null
        val key = revealEnvelope(ownerId, statusId, dto.envelope) ?: return null
        if (!isCurrentSession(owner, gen)) return null
        putStatus(statusId, key)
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
        val ownerAccount = runCatching { ServiceLocator.tokens.userId }.getOrNull() ?: return 0
        val gen = sessionGeneration.get()
        return try {
            val owners = items.toMap()
            val dto = ServiceLocator.api.fetchStatusKeys(items.map { it.first })
            if (!isCurrentSession(ownerAccount, gen)) return 0
            var opened = 0
            for (entry in dto.keys) {
                val owner = owners[entry.statusId] ?: continue
                val key = revealEnvelope(owner, entry.statusId, entry.envelope) ?: continue
                if (!isCurrentSession(ownerAccount, gen)) return opened
                putStatus(entry.statusId, key)
                opened++
            }
            opened
        } catch (_: Exception) { 0 }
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
        val dto = try { ServiceLocator.api.fetchPollKey(pollId) } catch (_: Exception) { null } ?: return null
        // If owner known, use it; otherwise try reveal with poll creator as peer (we don't have creator here, so try empty)
        val peer = ownerId ?: dto.pollId ?: pollId
        val key = revealEnvelope(peer, pollId, dto.envelope) ?: run {
            // Fallback: try reveal with pollId as peer (for self)
            revealEnvelope(pollId, pollId, dto.envelope)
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
        val dto = try { ServiceLocator.api.fetchProfileKey(ownerId) } catch (_: Exception) { null } ?: return null
        val key = revealEnvelope(ownerId, ownerId, dto.envelope) ?: return null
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
                val key = revealEnvelope(k.senderId, callId, k.envelope) ?: continue
                if (!isCurrentSession(owner, gen)) return emptyList()
                result.add(key)
                putSFrame(callId, key)
            }
        } catch (_: Exception) {}
        if (!isCurrentSession(owner, gen)) return emptyList()
        // Also check local cache
        getSFrame(callId)?.let { if (it !in result) result.add(it) }
        return result
    }
}
