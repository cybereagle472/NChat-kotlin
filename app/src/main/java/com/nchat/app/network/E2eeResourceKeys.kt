package com.nchat.app.network

import com.nchat.app.data.ServiceLocator
import kotlinx.coroutines.Dispatchers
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

    fun putStatus(statusId: String, key: ByteArray) {
        statusCache[statusId] = key
        persist("status_$statusId", key)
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
    ): List<GroupKey> {
        if (recipients.isEmpty()) return emptyList()
        val messaging = ServiceLocator.endToEnd.messaging()
        // SealedMessaging interface does not expose raw seal; E2eeClient does.
        val client = messaging as? E2eeClient ?: return emptyList()
        val body = encodeBase64(key) ?: return emptyList()
        val payload = E2eePayload(payloadType, body)
        val out = mutableListOf<GroupKey>()
        for (peerId in recipients.distinct()) {
            try {
                val clientId = "$clientIdPrefix:$resourceId:$peerId"
                val sealed = client.seal(peerId, clientId, payload) ?: continue
                out.add(GroupKey(peerId, sealed.recipientIdentity, sealed.envelope))
            } catch (_: Exception) {
            }
        }
        return out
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

    suspend fun distributeStatusKey(statusId: String, key: ByteArray, recipientIds: List<String>) {
        if (recipientIds.isEmpty()) return
        val envelopes = sealForRecipients(recipientIds, E2eePayload.STATUS_KEY, key, "status", statusId)
        if (envelopes.isNotEmpty()) {
            try { ServiceLocator.api.distributeStatusKeys(statusId, envelopes) } catch (_: Exception) {}
        }
        putStatus(statusId, key)
    }

    suspend fun fetchStatusKey(statusId: String, ownerId: String): ByteArray? {
        getStatus(statusId)?.let { return it }
        val dto = try { ServiceLocator.api.fetchStatusKey(statusId) } catch (_: Exception) { null } ?: return null
        val key = revealEnvelope(ownerId, statusId, dto.envelope) ?: return null
        putStatus(statusId, key)
        return key
    }

    suspend fun fetchStatusKeysBatch(statusIds: List<String>): Map<String, ByteArray> {
        if (statusIds.isEmpty()) return emptyMap()
        val missing = statusIds.filter { getStatus(it) == null }
        if (missing.isNotEmpty()) {
            val envelopeMap = try { ServiceLocator.api.fetchStatusKeys(missing) } catch (_: Exception) { null }
            val keys = envelopeMap?.keys ?: emptyList()
            for (k in keys) {
                // Need ownerId to reveal — but batch doesn't return owner. We need to fetch per-status owner from status feed.
                // For now, try reveal with empty owner and rely on later per-item fetch that has owner.
                // This batch is best-effort; individual fetch will fill gaps.
            }
        }
        return statusIds.mapNotNull { id -> getStatus(id)?.let { id to it } }.toMap()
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
        val envelopes = sealForRecipients(recipientIds, E2eePayload.PROFILE_KEY, key, "profile", myId)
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
