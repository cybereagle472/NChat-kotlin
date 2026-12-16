package com.nchat.app.data.repository

import com.nchat.app.core.util.IsoTime
import com.nchat.app.data.model.StatusUpdate
import com.nchat.app.data.model.StatusViewer
import com.nchat.app.network.ApiException
import com.nchat.app.network.NChatApi
import com.nchat.app.network.NcJson
import com.nchat.app.network.NChatSocket
import com.nchat.app.network.StatusDto
import com.nchat.app.network.TokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.decodeFromJsonElement

/** How long a viewers list answers from memory before it revalidates. */
private const val VIEWERS_CACHE_MS = 60_000L

/**
 * Statuses (the 24-hour stories): my own, plus the feed of friends who haven't been muted.
 *
 * The server keeps them apart (`/status/mine`, `/status/feed`) because only mine carry a
 * viewer count; the UI shows one list, so they are merged with `isMine` set the way the
 * Status tab expects.
 */
/**
 * Where a status post is up to, so the composer can show a real bar and a real error.
 *
 * Posting was fire-and-forget: `createPhoto` uploaded, ignored the failure and refreshed, so a
 * status that never went out looked exactly like one that did.
 */
sealed interface StatusPost {
    data object Idle : StatusPost
    /** Uploading, with the fraction the HTTP layer reports (null while preparing). */
    data class Busy(val progress: Float?) : StatusPost
    data class Failed(val message: String) : StatusPost
}

interface StatusRepository {
    val statuses: StateFlow<List<StatusUpdate>>

    /** Progress of the post being composed. */
    val post: StateFlow<StatusPost>
    /** One-shot delete outcome or cleanup warning, shown by the Status tab. */
    val deleteFeedback: StateFlow<String?>
    fun clearDeleteFeedback()

    /** Authors whose updates this account muted (`GET /status/muted`, bare user ids). */
    val mutedAuthors: StateFlow<Set<String>>
    /** Muted authors' updates, for the collapsible "Muted updates" section. */
    val mutedFeed: StateFlow<List<StatusUpdate>>

    fun refresh()

    /**
     * Posts a text status, with the background colour and font the author picked.
     * [clientId] is the idempotency key: retrying the same logical post with the
     * same id returns the row that already exists instead of posting twice.
     */
    fun createText(text: String, backgroundColor: String? = null, fontStyle: String? = null, privacy: String = "contacts", audienceIds: List<String> = emptyList(), clientId: String = "")

    /**
     * Posts a photo or a **video** status: upload the file, then `POST /status` with
     * `content_url` and the matching `content_type`.
     */
    fun createMedia(
        bytes: ByteArray,
        mimeType: String,
        contentType: String,
        caption: String,
        fileName: String,
        durationMs: Long = 0L,
        privacy: String = "contacts",
        audienceIds: List<String> = emptyList(),
        /** Small preview frame, uploaded beside the media so viewers see something instantly. */
        thumbnailBytes: ByteArray? = null,
        clientId: String = ""
    )

    /**
     * Posts several picks as several statuses, in order, under one progress state:
     * the fraction walks across the whole batch, the first failure stops it, and a
     * retry re-sends everything — each item's [StatusMediaItem.clientId] makes the
     * already-posted ones come back as replays instead of duplicates.
     */
    fun createMediaBatch(
        items: List<StatusMediaItem>,
        privacy: String = "contacts",
        audienceIds: List<String> = emptyList()
    )

    /** Dismisses a failed post so the composer can be used again. */
    fun clearPostError()

    fun markViewed(id: String)
    fun delete(id: String)

    /**
     * A chat asked for one specific status to open — its quote was tapped in a
     * message. The Status tab opens that update and clears it.
     */
    val pendingOpenStatusId: StateFlow<String?>
    fun requestOpenStatus(statusId: String)
    fun clearPendingOpenStatus()

    /** Who watched my status — `GET /status/:id/views`. Empty for anyone else's. */
    suspend fun viewers(statusId: String): List<StatusViewer>

    fun mute(authorId: String)
    fun unmute(authorId: String)
}

/** One media pick inside a batch post — see [StatusRepository.createMediaBatch]. */
data class StatusMediaItem(
    val bytes: ByteArray,
    val mimeType: String,
    val contentType: String,
    val caption: String,
    val fileName: String,
    val durationMs: Long = 0L,
    val thumbnailBytes: ByteArray? = null,
    /** Stable per-item idempotency key, generated when the batch is composed. */
    val clientId: String,
    /** The author muted this clip: its audio track is stripped before the upload. */
    val muted: Boolean = false
)

class RemoteStatusRepository(
    private val api: NChatApi,
    private val tokens: TokenStore,
    private val socket: NChatSocket,
    private val scope: CoroutineScope,
    private val context: android.content.Context
) : StatusRepository {

    private val _statuses = MutableStateFlow<List<StatusUpdate>>(emptyList())
    override val statuses: StateFlow<List<StatusUpdate>>
        get() {
            activateAccount(currentAccountId())
            return _statuses.asStateFlow()
        }

    /** Serializes feed snapshots; late responses must not replace a newer delete. */
    private val statusRefreshMutex = Mutex()
    private val stateLock = Any()
    private val cacheWriteLock = Any()
    private var activeAccountId: String? = tokens.userId?.takeIf { it.isNotBlank() }
    private var statusMutationVersion = 0L
    private var hasAuthoritativeSnapshot = false
    private var cacheLoadAttempted = false
    private val deletedStatusIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private val _pendingOpenStatusId = MutableStateFlow<String?>(null)
    override val pendingOpenStatusId: StateFlow<String?> = _pendingOpenStatusId.asStateFlow()
    override fun requestOpenStatus(statusId: String) { _pendingOpenStatusId.value = statusId }
    override fun clearPendingOpenStatus() { _pendingOpenStatusId.value = null }

    /** This account, so an event about my own status is not treated as somebody else's. */
    private val myId: String get() = tokens.userId.orEmpty()

    private val _mutedAuthors = MutableStateFlow<Set<String>>(emptySet())
    override val mutedAuthors: StateFlow<Set<String>> = _mutedAuthors.asStateFlow()
    private val _mutedFeed = MutableStateFlow<List<StatusUpdate>>(emptyList())
    override val mutedFeed: StateFlow<List<StatusUpdate>> = _mutedFeed.asStateFlow()

    private fun currentAccountId(): String? = tokens.userId?.takeIf { it.isNotBlank() }

    private fun isCurrentAccount(accountId: String): Boolean = synchronized(stateLock) {
        activeAccountId == accountId && tokens.userId == accountId
    }

    /** Drop in-memory status data before another account can observe it. */
    private fun activateAccount(accountId: String?) {
        synchronized(stateLock) {
            if (activeAccountId == accountId) return
            activeAccountId = accountId
            statusMutationVersion++
            hasAuthoritativeSnapshot = false
            cacheLoadAttempted = false
            deletedStatusIds.clear()
            _statuses.value = emptyList()
            _mutedFeed.value = emptyList()
            _mutedAuthors.value = emptySet()
            _pendingOpenStatusId.value = null
            _deleteFeedback.value = null
            _post.value = StatusPost.Idle
            viewerCache.clear()
            keyRetryPending.clear()
            keyRetryCounts.clear()
            pendingStatusKeys.clear()
        }
    }

    private fun observeStatusEvents() {
        scope.launch {
            socket.events.collect { event ->
                when (event.type) {
                    /*
                     * The event carries the whole status row
                     * (`worker/src/routes/status.ts:62-63` sends `{ status: { ...row,
                     * full_name, username, avatar_url } }`), so a new post can be shown the
                     * moment it is published. Reloading mine + the feed + the mute list took
                     * three round trips, which is why a friend's status appeared late.
                     */
                    "status:new" -> {
                        val row = event.objectOrNull("status")
                        val dto = row?.let {
                            runCatching { NcJson.format.decodeFromJsonElement<StatusDto>(it) }.getOrNull()
                        }
                        if (dto == null) {
                            refresh()
                        } else {
                            applyIncoming(dto)
                            /*
                             * WhatsApp's "new status update" line: one silent notification
                             * per friend's post (status category, no heads-up), carrying the
                             * poster's name and avatar. Tapping opens that exact update —
                             * the id travels through MainActivity into requestOpenStatus.
                             * Never for my own posts, never for a muted author; the worker
                             * only sends this event to friends who can actually see it.
                             */
                            if (dto.id.isNotBlank() &&
                                dto.userId.isNotBlank() && dto.userId != myId &&
                                dto.userId !in _mutedAuthors.value
                            ) {
                                runCatching {
                                    com.nchat.app.data.ServiceLocator.notifications.showEvent(
                                        key = "status-${dto.id}",
                                        title = dto.fullName?.takeIf { it.isNotBlank() } ?: "NChat",
                                        body = "Uploaded a status — tap to view",
                                        avatarUrl = dto.avatarUrl,
                                        highPriority = false,
                                        statusId = dto.id
                                    )
                                }
                            }
                        }
                    }
                    // Somebody looked at *my* status: only my own rows changed.
                    "status:view" -> refreshMine()
                    // A status was deleted (by its author, or by my own other device):
                    // drop it here — no refresh round trip needed to keep the list honest.
                    "status:deleted" -> {
                        val deletedId = event.string("status_id")
                        val accountId = currentAccountId()
                        if (!deletedId.isNullOrBlank() && accountId != null) {
                            activateAccount(accountId)
                            var gone: StatusUpdate? = null
                            val applied = synchronized(stateLock) {
                                if (activeAccountId != accountId || tokens.userId != accountId) {
                                    false
                                } else {
                                    statusMutationVersion++
                                    deletedStatusIds += deletedId
                                    gone = (_statuses.value + _mutedFeed.value).firstOrNull { it.id == deletedId }
                                    _statuses.update { list -> list.filterNot { it.id == deletedId } }
                                    _mutedFeed.update { list -> list.filterNot { it.id == deletedId } }
                                    true
                                }
                            }
                            if (applied) {
                                saveCache(accountId)
                                gone?.let { evictStatusMedia(it) }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun observeSocketConnection() {
        // A dropped connection used to mean missed status events until some other
        // trigger noticed. The friends list already resyncs on reconnect; the
        // status list now does too (owner decision 1A: best-effort live events
        // plus automatic resync — no push service).
        scope.launch {
            socket.state.collectLatest { state ->
                if (state == com.nchat.app.network.ConnectionState.Connected) {
                    // A handshake can beat token/key synchronization after an outage.
                    // Bounded catch-up; cancelled on the next disconnect, never idle polling.
                    refresh()
                    // Coming online is also the poster's repair window: any key hand-off
                    // that failed, was refused, or died with the last process is re-offered
                    // now — this is what makes a status posted around an outage readable
                    // the moment both phones are back, instead of only when the very
                    // first attempt happened to succeed.
                    runCatching { healActiveStatusKeys() }
                    kotlinx.coroutines.delay(2_500)
                    refresh()
                }
            }
        }
    }

    private fun observeSignOut() {
        // Do not leave the previous account's plaintext models in memory after sign-out.
        scope.launch { tokens.signedIn.collect { signedIn -> if (!signedIn) activateAccount(null) } }
    }

    override fun refresh() {
        val accountId = currentAccountId()
        activateAccount(accountId)
        if (accountId == null) return
        scope.launch {
            statusRefreshMutex.withLock {
                if (!isCurrentAccount(accountId)) return@withLock

                // Paint this account's last good copy before making network calls.
                // This also removes expired rows from the sealed file, not just the UI.
                val cacheLoadVersion = synchronized(stateLock) {
                    if (activeAccountId != accountId || hasAuthoritativeSnapshot || cacheLoadAttempted) null
                    else {
                        cacheLoadAttempted = true
                        statusMutationVersion
                    }
                }
                if (cacheLoadVersion != null) {
                    val cached = withContext(Dispatchers.IO) { loadCache(accountId) }
                    if (!isCurrentAccount(accountId)) return@withLock
                    if (cached == null) {
                        // The seal can become available after sign-in (for example,
                        // while account storage is being restored). Retry on a later
                        // refresh, but do not reopen an old snapshot after a live
                        // mutation has already changed this account's in-memory feed.
                        synchronized(stateLock) {
                            if (activeAccountId == accountId && tokens.userId == accountId &&
                                !hasAuthoritativeSnapshot && statusMutationVersion == cacheLoadVersion
                            ) {
                                cacheLoadAttempted = false
                            }
                        }
                    } else {
                        val now = System.currentTimeMillis()
                        val valid = cached.filter { it.expiresAt == 0L || it.expiresAt > now }
                            .filterNot { deletedStatusIds.contains(it.id) }
                        val cacheApplied = synchronized(stateLock) {
                            if (activeAccountId == accountId && tokens.userId == accountId &&
                                !hasAuthoritativeSnapshot && statusMutationVersion == cacheLoadVersion
                            ) {
                                _statuses.value = valid
                                true
                            } else false
                        }
                        if (cacheApplied && valid.size != cached.size) saveCache(accountId)
                    }
                }

                val snapshotVersion = synchronized(stateLock) {
                    if (activeAccountId == accountId && tokens.userId == accountId) statusMutationVersion else null
                } ?: return@withLock
                val mineResult: Result<List<com.nchat.app.network.StatusDto>> = try {
                    Result.success(api.myStatuses().statuses)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    android.util.Log.w("StatusRepository", "Could not refresh own statuses", error)
                    Result.failure(error)
                }
                // The feed arrives in pages of 50 (Phase C) — one bounded request
                // at a time instead of one response carrying the whole day. Never
                // apply a capped partial snapshot: it could drop valid rows and
                // evict media for statuses that simply fell beyond the page limit.
                val feedResult: Result<List<com.nchat.app.network.StatusDto>> = try {
                    val collected = mutableListOf<com.nchat.app.network.StatusDto>()
                    var cursor: String? = ""
                    var pages = 0
                    while (cursor != null && pages < 40) {
                        val page = api.statusFeed(cursor)
                        collected += page.statuses
                        cursor = page.nextCursor
                        pages++
                    }
                    if (cursor != null) throw IllegalStateException("Status feed exceeded the 40-page safety limit")
                    Result.success(collected)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    android.util.Log.w("StatusRepository", "Could not load a complete status feed snapshot", error)
                    Result.failure(error)
                }
                val mutedResult: Result<List<com.nchat.app.network.StatusDto>> = try {
                    Result.success(api.mutedStatusFeed().statuses)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    android.util.Log.w("StatusRepository", "Could not refresh muted statuses", error)
                    Result.failure(error)
                }
                val mutedAuthorsResult: Result<Set<String>> = try {
                    Result.success(api.mutedStatuses().muted.toSet())
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    android.util.Log.w("StatusRepository", "Could not refresh muted status authors", error)
                    Result.failure(error)
                }
                if (!isCurrentAccount(accountId)) return@withLock
                if (feedResult.isFailure) {
                    // Preserve the last good feed when its authoritative request fails.
                    return@withLock
                }
                // A transient own-status failure must not discard a successful friends feed.
                val retainedMine = if (mineResult.isFailure) _statuses.value.filter { it.isMine } else emptyList()

                val mine = mineResult.getOrDefault(emptyList())
                val feed = feedResult.getOrDefault(emptyList())
                val mutedFeed = mutedResult.getOrDefault(emptyList())
                // One request opens every key this account is missing from the feed —
                // a per-status walk here is what made a fresh list take seconds before
                // anything was readable. The muted section rides the same batch.
                val missingFeedKeys = (feed + mutedFeed)
                    .filter { !it.e2eePayload.isNullOrBlank() && com.nchat.app.network.E2eeResourceKeys.getStatus(it.id) == null }
                    .map { it.id to it.userId }
                    .distinct()
                if (missingFeedKeys.isNotEmpty()) {
                    com.nchat.app.network.E2eeResourceKeys.fetchStatusKeysBatch(missingFeedKeys)
                }
                if (!isCurrentAccount(accountId)) return@withLock
                val myName = tokens.fullName ?: "You"
                val decryptedMine = mine.map { it.decryptedModel(myName, isMine = true) }
                val decryptedFeed = feed.map { it.decryptedModel(it.fullName ?: "NChat user", isMine = false) }
                val decryptedMuted = mutedFeed.map { it.decryptedModel(it.fullName ?: "NChat user", isMine = false) }
                val now = System.currentTimeMillis()
                val merged = (retainedMine + decryptedMine.map { it.update } + decryptedFeed.map { it.update })
                    .filter { it.expiresAt == 0L || it.expiresAt > now }
                val mutedUpdates = decryptedMuted.map { it.update }
                    .filter { it.expiresAt == 0L || it.expiresAt > now }
                val application = synchronized(stateLock) {
                    if (activeAccountId != accountId || tokens.userId != accountId || statusMutationVersion != snapshotVersion) {
                        false to emptyList()
                    } else {
                        val nextMain = merged.filterNot { deletedStatusIds.contains(it.id) }
                        val nextMuted = if (mutedResult.isSuccess) {
                            mutedUpdates.filterNot { deletedStatusIds.contains(it.id) }
                        } else {
                            _mutedFeed.value.filter { (it.expiresAt == 0L || it.expiresAt > now) && !deletedStatusIds.contains(it.id) }
                        }
                        val oldRows = _statuses.value + _mutedFeed.value
                        val remainingIds = nextMain.mapTo(mutableSetOf()) { it.id }
                        remainingIds += nextMuted.map { it.id }
                        val removed = oldRows.filterNot { it.id in remainingIds }.distinctBy { it.id }
                        _statuses.value = nextMain
                        // The muted section is not cached and is replaced only by a confirmed answer.
                        _mutedFeed.value = nextMuted
                        mutedAuthorsResult.getOrNull()?.let { _mutedAuthors.value = it }
                        hasAuthoritativeSnapshot = true
                        true to removed
                    }
                }
                if (!application.first) {
                    // A delete or socket update won the race with this request.
                    // Fetch a fresh snapshot rather than restoring the older rows.
                    if (isCurrentAccount(accountId)) refresh()
                    return@withLock
                }
                saveCache(accountId)
                application.second.forEach { evictStatusMedia(it) }
                cleanupExpiredCache()
                // Retry budgets belong to ids that are still on screen.
                val liveIds = (_statuses.value + _mutedFeed.value).map { it.id }.toSet()
                keyRetryCounts.keys.retainAll(liveIds)
                scheduleKeyRetry((decryptedMine + decryptedFeed + decryptedMuted).filter { it.keyMissing }.map { it.update.id })
                // Every refresh is also a repair pass for this account's own hand-offs:
                // a friend who cannot open a status is one envelope short, and the queue
                // that re-sends it lives on this phone. Cheap (local checks) and
                // idempotent (the Worker upserts).
                runCatching { healActiveStatusKeys() }
                // Warm the viewers dialog for my own updates — the eye opens instantly.
                prefetchViewers()
            }
        }
    }

    /**
     * The offline copy of this account's list: sealed with the device key and
     * named per account, so a status cache is never readable in the clear and
     * never shows up on the next account that signs in on this phone.
     */
    private fun statusCacheFile(accountId: String): java.io.File? {
        if (accountId.isBlank()) return null
        return java.io.File(context.filesDir, "status-cache-$accountId.json")
    }

    private fun cacheSeal(accountId: String): com.nchat.app.network.LocalSeal? {
        if (tokens.userId != accountId) return null
        return try {
            com.nchat.app.data.ServiceLocator.endToEnd.localSeal()
                ?.takeIf { tokens.userId == accountId }
        } catch (error: Exception) {
            android.util.Log.w("StatusRepository", "Could not access the local status-cache seal", error)
            null
        }
    }

    /** Persist only the current account's current main feed, never a stale snapshot. */
    private fun saveCache(accountId: String) {
        if (accountId.isBlank()) return
        synchronized(cacheWriteLock) {
            try {
                val list = synchronized(stateLock) {
                    if (activeAccountId != accountId || tokens.userId != accountId) return
                    _statuses.value
                }
                val file = statusCacheFile(accountId) ?: return
                val seal = cacheSeal(accountId)
                if (seal == null) {
                    // Never keep or create a plaintext status-list cache while the
                    // account's local sealing key is unavailable.
                    if (file.isFile && !com.nchat.app.network.LocalSeal.isSealed(file.readBytes()) && !file.delete()) {
                        throw java.io.IOException("Could not remove an unsealed status cache")
                    }
                    return
                }
                val json = com.nchat.app.network.NcJson.format.encodeToString(
                    kotlinx.serialization.builtins.ListSerializer(StatusUpdate.serializer()), list
                )
                val sealed = seal.seal("status_cache", json.toByteArray(Charsets.UTF_8))
                if (tokens.userId == accountId) {
                    val temp = java.io.File(file.parentFile, "${file.name}.tmp")
                    try {
                        temp.writeBytes(sealed)
                        if (!temp.renameTo(file)) throw java.io.IOException("Could not replace the sealed status cache")
                        Unit
                    } finally {
                        if (temp.exists()) temp.delete()
                    }
                }
                Unit
            } catch (error: Exception) {
                android.util.Log.w("StatusRepository", "Could not save the sealed status cache", error)
            }
        }
    }

    private fun loadCache(accountId: String): List<StatusUpdate>? = synchronized(cacheWriteLock) {
        try {
            if (accountId.isBlank() || tokens.userId != accountId) return@synchronized null
            val legacy = java.io.File(context.filesDir, "status-cache.json")
            if (legacy.exists() && !legacy.delete()) throw java.io.IOException("Could not remove a legacy status cache")
            val file = statusCacheFile(accountId) ?: return@synchronized null
            if (!file.exists()) return@synchronized null
            val raw = file.readBytes()
            if (!com.nchat.app.network.LocalSeal.isSealed(raw)) {
                // A pre-fix plaintext cache must not be read back or retained.
                if (file.exists() && !file.delete()) throw java.io.IOException("Could not remove an unsealed status cache")
                null
            } else {
                val seal = cacheSeal(accountId) ?: return@synchronized null
                if (tokens.userId != accountId) return@synchronized null
                val bytes = seal.open("status_cache", raw) ?: return@synchronized null
                com.nchat.app.network.NcJson.format.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(StatusUpdate.serializer()),
                    String(bytes, Charsets.UTF_8)
                )
            }
        } catch (error: Exception) {
            android.util.Log.w("StatusRepository", "Could not load the sealed status cache", error)
            null
        }
    }

    private fun cleanupExpiredCache() {
        try {
            val cutoff = System.currentTimeMillis() - 24 * 3600 * 1000L
            // The pre-account-scoped cache file, if one is left from an older build.
            java.io.File(context.filesDir, "status-cache.json").delete()
            java.io.File(context.cacheDir, "status").listFiles()?.forEach { f ->
                if (f.lastModified() < cutoff) runCatching { f.delete() }
            }
            val cacheDir = java.io.File(context.cacheDir, "status-video")
            if (cacheDir.exists()) {
                cacheDir.listFiles()?.forEach { f -> if (f.lastModified() < cutoff) runCatching { f.delete() } }
            }
            java.io.File(context.cacheDir, "captures").listFiles()?.forEach { f ->
                if (f.lastModified() < cutoff) runCatching { f.delete() }
            }
            java.io.File(context.cacheDir, "status-edit").listFiles()?.forEach { f ->
                if (f.lastModified() < cutoff) runCatching { f.delete() }
            }
        } catch (_: Exception) {}
    }

    /** A modelled update plus whether its E2EE key was not available yet. */
    private data class Decrypted(val update: StatusUpdate, val keyMissing: Boolean)

    private suspend fun StatusDto.decryptedModel(authorName: String, isMine: Boolean): Decrypted {
        val payload = e2eePayload?.let { enc ->
            val key = com.nchat.app.network.E2eeResourceKeys.getStatus(id)
                ?: runCatching { com.nchat.app.network.E2eeResourceKeys.fetchStatusKey(id, userId) }.getOrNull()
            if (key == null) return@let null
            com.nchat.app.network.E2eeStatus.decrypt(key, enc) ?: run {
                // The key reached this phone but the bytes will not open: another
                // fetch cannot fix that, and the log names the status to inspect.
                android.util.Log.w("StatusRepository", "status key present but payload will not open: $id")
                null
            }
        }
        val keyMissing = e2eePayload != null && payload == null
        val dtoForModel = if (payload != null) copy(
            textContent = payload.textContent ?: textContent,
            caption = payload.caption ?: caption,
            contentUrl = payload.contentUrl ?: contentUrl,
            thumbnailUrl = payload.thumbnailUrl ?: thumbnailUrl,
            backgroundColor = payload.backgroundColor ?: backgroundColor,
            fontStyle = payload.fontStyle ?: fontStyle
        ) else this
        return Decrypted(dtoForModel.toModel(authorName, isMine).copy(keyPending = keyMissing), keyMissing)
    }

    /**
     * A status can arrive on its socket before its decryption key (the key is
     * handed out right after the row is created). One delayed refresh picks the
     * key up and fills the row in. Each id gets a small, bounded budget of these
     * delayed retries — one broken hand-off must never turn into an endless
     * refresh loop, and must never spend another status's budget either.
     */
    private val keyRetryPending = mutableSetOf<String>()
    private val keyRetryCounts = mutableMapOf<String, Int>()
    /**
     * The viewer's side of the same reliability: a key that has not arrived yet is
     * waited for in growing steps — 2.5s, 5s, 10s … up to a minute, eight times over
     * roughly four minutes — instead of five flat tries in twelve seconds that gave up
     * while the poster's own retries were still running. Every step ends in a refresh,
     * and a refresh re-asks for every missing key regardless of this budget.
     */
    private fun scheduleKeyRetry(missingIds: List<String>) {
        val todo = missingIds.filter { id ->
            id !in keyRetryPending && (keyRetryCounts[id] ?: 0) < 8
        }
        if (todo.isEmpty()) return
        // One refresh per delay step, not one per missing status.
        todo.groupBy { id ->
            keyRetryCounts[id] = (keyRetryCounts[id] ?: 0) + 1
            keyRetryPending += id
            keyRetryCounts[id] ?: 1
        }.forEach { (attempt, ids) ->
            val pauseMs = (2_500L * (1L shl (attempt - 1).coerceAtMost(6))).coerceAtMost(60_000L)
            scope.launch {
                kotlinx.coroutines.delay(pauseMs)
                ids.forEach { keyRetryPending -= it }
                refresh()
            }
        }
    }

    /**
     * Puts a just-created row on screen at once — the author's key is already on
     * this device, so the row arrives fully readable — and lets the refresh that
     * follows reconcile it with the server's copy. This is what makes posting
     * feel instant instead of leaving the list one round trip behind the tap.
     */
    private suspend fun insertOptimistic(dto: StatusDto) {
        if (dto.id.isBlank()) return
        val accountId = currentAccountId() ?: return
        activateAccount(accountId)
        if (dto.userId.isNotBlank() && dto.userId != accountId) return
        val model = runCatching { dto.decryptedModel(tokens.fullName ?: "You", isMine = true) }.getOrNull() ?: return
        if (!isCurrentAccount(accountId)) return
        val applied = synchronized(stateLock) {
            if (activeAccountId != accountId || tokens.userId != accountId || deletedStatusIds.contains(dto.id)) {
                false
            } else {
                statusMutationVersion++
                _statuses.update { list -> if (list.any { it.id == model.update.id }) list else list + model.update }
                true
            }
        }
        if (applied) saveCache(accountId)
    }

    private val _post = MutableStateFlow<StatusPost>(StatusPost.Idle)
    override val post: StateFlow<StatusPost> = _post.asStateFlow()
    private val _deleteFeedback = MutableStateFlow<String?>(null)
    override val deleteFeedback: StateFlow<String?> = _deleteFeedback.asStateFlow()
    override fun clearDeleteFeedback() { _deleteFeedback.value = null }

    override fun clearPostError() {
        if (_post.value is StatusPost.Failed) _post.value = StatusPost.Idle
    }

    /** A fresh idempotency key for a composed post (the server's shape: 8-64 of [A-Za-z0-9_-]). */
    private fun freshClientId(): String = java.util.UUID.randomUUID().toString().replace("-", "")

    /**
     * The status key belongs to the client id, not to the attempt. A retry after
     * a lost response replays the row the server already has — re-keying here
     * would store a key that opens nothing. The entry lives until that post
     * succeeds (or the process does).
     */
    private val pendingStatusKeys = mutableMapOf<String, ByteArray>()

    override fun createText(text: String, backgroundColor: String?, fontStyle: String?, privacy: String, audienceIds: List<String>, clientId: String) {
        val body = text.trim()
        if (body.isEmpty()) return
        // The busy state is set synchronously, before any hop: a text post is a
        // single request, and an asynchronous Busy could be conflated away with
        // the Idle that follows it, leaving the preview waiting for a state it
        // never saw.
        _post.value = StatusPost.Busy(null)
        scope.launch {
            val cid = clientId.ifBlank { freshClientId() }
            // Per-status E2EE: the text lives ONLY inside the ciphertext payload —
            // the row stores no plaintext copy for the server to read.
            val e2eeKey = pendingStatusKeys.getOrPut(cid) { com.nchat.app.network.E2eeStatus.newKey() }
            val e2eePayload = com.nchat.app.network.E2eeStatus.encrypt(
                e2eeKey,
                com.nchat.app.network.E2eeStatus.Payload(textContent = body, backgroundColor = backgroundColor, fontStyle = fontStyle)
            ) ?: run {
                _post.value = StatusPost.Failed("Couldn't encrypt your status. It has not been posted.")
                return@launch
            }
            val result = runCatching {
                api.createE2eeStatus(null, "text", e2eePayload, privacy = privacy, audienceIds = audienceIds, clientId = cid)
            }
            if (result.isFailure) {
                val err = result.exceptionOrNull()!!
                if (err is kotlinx.coroutines.CancellationException) throw err
                _post.value = StatusPost.Failed(postError(err)); return@launch
            }
            val dto = result.getOrNull()?.status
            // The media path refuses a response without a row ("the server did not
            // confirm"); a text post must too. Quietly going Idle here used to mean:
            // posted for the server, no id for the key store, no key for the hand-off,
            // and a viewer with nothing to decrypt — a blank status for everyone.
            if (dto == null || dto.id.isBlank()) {
                _post.value = StatusPost.Failed("Couldn't post your status. Please try again.")
                return@launch
            }
            if (dto.id.isNotBlank()) {
                // The author's own copy of the key is saved FIRST, unconditionally —
                // the viewer opens what was just posted with no server round trip,
                // and a friendless account can still read its own status.
                runCatching { com.nchat.app.network.E2eeResourceKeys.putStatus(dto.id, e2eeKey) }
                // The audience goes down with the post, so a later repair (new friend,
                // restarted process) re-offers the key to exactly the right people.
                rememberAudience(dto.id, privacy, audienceIds)
                // The hand-off to friends runs alongside the UI, never in front of it —
                // and the queue behind it keeps trying until every viewer has the key.
                ensureKeyHandoff(dto.id, e2eeKey, audienceIds, privacy)
            }
            insertOptimistic(dto)
            pendingStatusKeys.remove(cid)
            // This audience is what the next composer starts from (WhatsApp's
            // remembered-last-audience) — saved only after a confirmed post.
            com.nchat.app.feature.status.StatusComposeSession.rememberAudience(privacy, audienceIds.toSet())
            _post.value = StatusPost.Idle
            refresh()
        }
    }

    /**
     * One hand-off attempt of a status key to the current friend graph. `false` means
     * "not everybody has it yet" (the friend graph still loading, a refused batch, a
     * seal that failed) — the queue behind [ensureKeyHandoff] tries again with a growing
     * pause, instead of the old silent give-up that left viewers waiting for 24 hours.
     */
    private suspend fun distributeStatusKey(
        statusId: String,
        key: ByteArray,
        audienceIds: List<String>,
        privacy: String = "contacts"
    ): Boolean = try {
        val allFriends = runCatching { com.nchat.app.data.ServiceLocator.friendRepository.friends.value.map { it.id } }.getOrDefault(emptyList())
        val recipients = when (privacy) {
            "contacts_except" -> allFriends.filter { it !in audienceIds }
            "only_share_with" -> audienceIds
            else -> if (audienceIds.isNotEmpty()) audienceIds else allFriends
        }
        if (recipients.isEmpty()) false
        else com.nchat.app.network.E2eeResourceKeys.distributeStatusKey(statusId, key, recipients).isEmpty()
    } catch (cancellation: kotlinx.coroutines.CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        false
    }

    /*
     * The key hand-off queue — WhatsApp's reliability rule for statuses: a key that has
     * not reached every viewer is offered again until it has, instead of being fired
     * once and forgotten. One refused request used to leave every friend on a permanent
     * "Waiting for this status's encryption key…" screen for the rest of the 24 hours.
     *
     * In-memory on purpose: the keys themselves are persisted by [E2eeResourceKeys], so
     * a restarted process heals every status still on screen through [healActiveStatusKeys]
     * instead of needing this queue to survive.
     */
    private class KeyHandoff(
        val statusId: String,
        val key: ByteArray,
        val audienceIds: List<String>,
        val privacy: String
    ) {
        @Volatile var attempts = 0
        @Volatile var dueAt = 0L
        @Volatile var running = false
    }

    private val keyHandoffs = java.util.concurrent.ConcurrentHashMap<String, KeyHandoff>()
    /** Statuses whose key reached every recipient in this process; a friend change clears it. */
    private val handoffComplete = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Offers the key now; from a failure on, [runKeyHandoff] reschedules itself. */
    private fun ensureKeyHandoff(statusId: String, key: ByteArray, audienceIds: List<String>, privacy: String) {
        if (statusId.isBlank() || handoffComplete.contains(statusId)) return
        val handoff = keyHandoffs.computeIfAbsent(statusId) { KeyHandoff(statusId, key, audienceIds, privacy) }
        com.nchat.app.network.E2eeResourceKeys.lastHandoffNote = "offering the key to friends…"
        runKeyHandoff(handoff)
    }

    private fun runKeyHandoff(handoff: KeyHandoff) {
        val now = System.currentTimeMillis()
        if (handoff.running || handoff.dueAt > now) return
        if (handoff.attempts >= HANDOFF_MAX_ATTEMPTS) {
            keyHandoffs.remove(handoff.statusId)
            com.nchat.app.network.E2eeResourceKeys.lastHandoffNote =
                "paused after $HANDOFF_MAX_ATTEMPTS tries — the next refresh or reconnect tries again"
            return
        }
        handoff.running = true
        scope.launch {
            try {
                if (distributeStatusKey(handoff.statusId, handoff.key, handoff.audienceIds, handoff.privacy)) {
                    handoffComplete += handoff.statusId
                    keyHandoffs.remove(handoff.statusId)
                    com.nchat.app.network.E2eeResourceKeys.lastHandoffDetail = ""
                    com.nchat.app.network.E2eeResourceKeys.lastHandoffNote = "delivered to everyone"
                } else {
                    scheduleHandoffRetry(handoff)
                }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                scheduleHandoffRetry(handoff)
            } finally {
                handoff.running = false
            }
        }
    }

    private fun scheduleHandoffRetry(handoff: KeyHandoff) {
        handoff.attempts += 1
        if (handoff.attempts >= HANDOFF_MAX_ATTEMPTS) {
            keyHandoffs.remove(handoff.statusId)
            com.nchat.app.network.E2eeResourceKeys.lastHandoffNote =
                "paused after $HANDOFF_MAX_ATTEMPTS tries — the next refresh or reconnect tries again"
            return
        }
        // 5s, 10s, 20s … capped at 5 minutes: fast enough to beat a viewer opening the
        // status, slow enough that a dead network never turns into a request storm.
        val pauseMs = (5_000L * (1L shl (handoff.attempts - 1).coerceAtMost(6))).coerceAtMost(300_000L)
        handoff.dueAt = System.currentTimeMillis() + pauseMs
        // The failure's reason rides with the countdown — one line on the own
        // status names both what failed and when the next try happens.
        val detail = com.nchat.app.network.E2eeResourceKeys.lastHandoffDetail
        com.nchat.app.network.E2eeResourceKeys.lastHandoffNote =
            (if (detail.isNotBlank()) "$detail · " else "") +
                "retry ${handoff.attempts} of $HANDOFF_MAX_ATTEMPTS in ${pauseMs / 1_000}s"
        scope.launch {
            kotlinx.coroutines.delay(pauseMs)
            runKeyHandoff(handoff)
        }
    }

    /** The audience written down at post time — the only source that keeps a restricted status restricted. */
    private fun rememberAudience(statusId: String, privacy: String, audienceIds: List<String>) {
        runCatching {
            audiencePrefs().edit()
                .putString(statusId, "$privacy\n${audienceIds.joinToString(",")}")
                .apply()
        }
    }

    private fun recallAudience(statusId: String): Pair<String, List<String>>? {
        val raw = runCatching { audiencePrefs().getString(statusId, null) }.getOrNull() ?: return null
        val lines = raw.split('\n', limit = 2)
        val privacy = lines.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return null
        val ids = lines.getOrNull(1)?.split(',')?.filter { it.isNotBlank() }.orEmpty()
        return privacy to ids
    }

    private fun audiencePrefs() =
        context.getSharedPreferences("nchat_status_handoffs", android.content.Context.MODE_PRIVATE)

    /**
     * Re-offers the keys of every status still on screen. Called when the friend graph
     * changes — the first load included: a process started after a friend was added (or
     * after a hand-off died with the last process) must repair both. Upserts on the
     * Worker make a repeated offer idempotent.
     */
    private fun healActiveStatusKeys() {
        val now = System.currentTimeMillis()
        _statuses.value
            .filter { it.isMine && (it.expiresAt == 0L || it.expiresAt > now) }
            .forEach { status ->
                val key = com.nchat.app.network.E2eeResourceKeys.getStatus(status.id) ?: return@forEach
                val (privacy, audience) = recallAudience(status.id) ?: return@forEach
                ensureKeyHandoff(status.id, key, audience, privacy)
            }
    }

    /**
     * WhatsApp's rule: whoever the status was for can open it, whenever they became a
     * friend. A changed friend set clears the "already offered" marks — a new friend
     * needs the keys of the statuses still alive, and re-offering to old friends is a
     * harmless upsert.
     */
    private fun observeFriendGraph() {
        scope.launch {
            var known: Set<String>? = null
            com.nchat.app.data.ServiceLocator.friendRepository.friends.collect { list ->
                val ids = list.mapTo(mutableSetOf()) { it.id }
                val previous = known
                known = ids
                if (previous == null) {
                    healActiveStatusKeys()
                } else if (ids != previous) {
                    handoffComplete.clear()
                    keyHandoffs.clear()
                    healActiveStatusKeys()
                }
            }
        }
    }

    override fun createMedia(
        bytes: ByteArray,
        mimeType: String,
        contentType: String,
        caption: String,
        fileName: String,
        durationMs: Long,
        privacy: String,
        audienceIds: List<String>,
        thumbnailBytes: ByteArray?,
        clientId: String
    ) {
        createMediaBatch(
            listOf(StatusMediaItem(
                bytes = bytes,
                mimeType = mimeType,
                contentType = contentType,
                caption = caption,
                fileName = fileName,
                durationMs = durationMs,
                thumbnailBytes = thumbnailBytes,
                clientId = clientId.ifBlank { freshClientId() }
            )),
            privacy,
            audienceIds
        )
    }

    override fun createMediaBatch(items: List<StatusMediaItem>, privacy: String, audienceIds: List<String>) {
        if (items.isEmpty()) return
        // Synchronous Busy, before any hop — see createText for why.
        _post.value = StatusPost.Busy(null)
        scope.launch {
            try {
                val total = items.size
                items.forEachIndexed { index, item ->
                    val base = index.toFloat() / total
                    val span = 1f / total
                    val created = postOneMedia(item, privacy, audienceIds) { fraction ->
                        _post.value = StatusPost.Busy((base + fraction * span).coerceIn(0f, 1f))
                    }
                    // Each pick that reached the server shows at once; a later
                    // failure keeps the ones already posted visible, and Retry
                    // replays them under the same client ids (server dedups).
                    insertOptimistic(created)
                }
                com.nchat.app.feature.status.StatusComposeSession.rememberAudience(privacy, audienceIds.toSet())
                _post.value = StatusPost.Idle
                refresh()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Throwable) {
                android.util.Log.w("StatusRepository", "createMediaBatch failed", e)
                _post.value = StatusPost.Failed(postError(e))
            }
        }
    }

    /**
     * Uploads one pick and writes its row; returns the created row on success
     * and throws the error that stopped it otherwise. The bytes are sealed with
     * the status key *before* upload — what lands on the server is ciphertext it
     * cannot read — and the row carries only pointers, never the caption itself.
     */
    /**
     * The same MP4 without its audio track: the video sample stream remuxed
     * byte-for-byte (no re-encode, so it is fast), or null when the clip cannot
     * be opened — the caller then uploads the original.
     */
    private suspend fun stripAudioTrack(bytes: ByteArray): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val input = java.io.File.createTempFile("nchat-mute", ".mp4", context.cacheDir)
            val output = java.io.File.createTempFile("nchat-mute-out", ".mp4", context.cacheDir)
            try {
                input.writeBytes(bytes)
                val extractor = android.media.MediaExtractor()
                try {
                    extractor.setDataSource(input.absolutePath)
                    var videoTrack = -1
                    var videoFormat: android.media.MediaFormat? = null
                    for (index in 0 until extractor.trackCount) {
                        val trackFormat = extractor.getTrackFormat(index)
                        val mime = trackFormat.getString(android.media.MediaFormat.KEY_MIME) ?: continue
                        if (mime.startsWith("video/")) {
                            videoTrack = index
                            videoFormat = trackFormat
                            break
                        }
                    }
                    val format = videoFormat
                    if (videoTrack < 0 || format == null) return@runCatching null
                    extractor.selectTrack(videoTrack)
                    val muxer = android.media.MediaMuxer(
                        output.absolutePath,
                        android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                    )
                    val outTrack = muxer.addTrack(format)
                    muxer.start()
                    val buffer = java.nio.ByteBuffer.allocate(1024 * 1024)
                    val info = android.media.MediaCodec.BufferInfo()
                    var wrote = false
                    while (true) {
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) break
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = extractor.sampleTime
                        info.flags = extractor.sampleFlags
                        muxer.writeSampleData(outTrack, buffer, info)
                        wrote = true
                        if (!extractor.advance()) break
                    }
                    muxer.stop()
                    muxer.release()
                    if (wrote) output.readBytes() else null
                } finally {
                    extractor.release()
                }
            } finally {
                input.delete()
                output.delete()
            }
        }.getOrNull()
    }

    private suspend fun postOneMedia(
        item: StatusMediaItem,
        privacy: String,
        audienceIds: List<String>,
        onProgress: (Float) -> Unit
    ): StatusDto {
        // The upload itself is chunked for anything over a part (NChatApi.uploadMedia →
        // ChunkedUploader: 1 MiB parts, resume, progress) — this method only seals first.
        val cid = item.clientId.ifBlank { freshClientId() }
        // Same key for every attempt under this client id — a replayed row was
        // sealed with the first attempt's key (see pendingStatusKeys).
        val e2eeKey = pendingStatusKeys.getOrPut(cid) { com.nchat.app.network.E2eeStatus.newKey() }
        // Fail closed: a status is never uploaded or created unless the E2EE
        // payload and every media component can be sealed successfully.
        check(com.nchat.app.network.E2eeStatus.encrypt(e2eeKey, com.nchat.app.network.E2eeStatus.Payload()) != null) {
            "Could not initialize status encryption"
        }
        // A requested mute is a content/privacy choice. Never upload the original
        // audio-bearing clip when remuxing fails.
        val sourceBytes = if (item.muted && item.contentType == "video") {
            stripAudioTrack(item.bytes) ?: error("Could not remove audio from this video")
        } else item.bytes
        // Phase D: a video is sealed as chunked records so every viewer plays
        // it while it downloads; photos and thumbnails stay whole-file.
        val uploadBytes = if (item.contentType == "video") {
            com.nchat.app.network.E2eeStatus.sealChunked(e2eeKey, sourceBytes)
                ?: error("Could not encrypt status video")
        } else {
            com.nchat.app.network.E2eeStatus.encryptMedia(e2eeKey, sourceBytes)
                ?: error("Could not encrypt status media")
        }
        val uploadThumb = item.thumbnailBytes?.takeIf { it.isNotEmpty() }?.let { thumb ->
            com.nchat.app.network.E2eeStatus.encryptMedia(e2eeKey, thumb)
                ?: error("Could not encrypt status thumbnail")
        }
        onProgress(0f)
        val media = api.uploadMedia(
            item.fileName, item.mimeType, uploadBytes,
            onProgress = { fraction -> onProgress(fraction) }, purpose = "status"
        )
        val thumbnailUrl = uploadThumb?.let { thumb ->
            runCatching { api.uploadMedia("status-thumb.jpg", "image/jpeg", thumb, purpose = "status").url }.getOrNull()
        }
        val e2eePayload = com.nchat.app.network.E2eeStatus.encrypt(
            e2eeKey,
            com.nchat.app.network.E2eeStatus.Payload(caption = item.caption, contentUrl = media.url, thumbnailUrl = thumbnailUrl, textContent = item.caption)
        ) ?: error("Could not encrypt status details")
        val result = runCatching {
            api.createE2eeStatus(null, item.contentType, e2eePayload, contentUrl = media.url, thumbnailUrl = thumbnailUrl, privacy = privacy, audienceIds = audienceIds, durationMs = item.durationMs, caption = null, clientId = cid)
        }.getOrElse { throw it }
        val created = result.status ?: error("The server did not confirm the status")
        check(created.id.isNotBlank()) { "The server returned a status without an id" }
        // Await the local handoff before insertOptimistic/Idle can expose upload success.
        // Reuse the exact prepared bytes (including requested audio removal), never ciphertext.
        try {
            com.nchat.app.feature.status.StatusMediaStore.seed(context, media.url, sourceBytes)
            item.thumbnailBytes?.takeIf { it.isNotEmpty() }?.let { thumb ->
                thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    com.nchat.app.feature.status.StatusMediaStore.seed(context, url, thumb)
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // The server already accepted this status: do not report a failed upload
            // and invite a duplicate post merely because local storage is unavailable.
            android.util.Log.w("StatusRepository", "Own status local preview could not be saved", error)
        }
        if (created.id.isNotBlank()) {
            // The author's own copy of the key first — then the hand-off to
            // friends alongside the UI, never in front of the next pick.
            runCatching { com.nchat.app.network.E2eeResourceKeys.putStatus(created.id, e2eeKey) }
            rememberAudience(created.id, privacy, audienceIds)
            ensureKeyHandoff(created.id, e2eeKey, audienceIds, privacy)
        }
        pendingStatusKeys.remove(cid)
        return created
    }

    /** Human, non-technical messages for the composer — never leak host/URL. */
    private fun postError(error: Throwable): String {
        val raw = com.nchat.app.core.util.UserMessages.cause(error)
        return when {
            error is ApiException && error.status == 500 -> "Server is busy. Please try again in a moment."
            error is ApiException && error.status in 400..499 -> raw.takeIf { it.isNotBlank() && !it.contains("http", true) } ?: "Couldn't post your status. Please try again."
            error is java.io.IOException -> "Couldn't reach NChat. Check your connection and try again."
            raw.contains("server said", ignoreCase = true) -> raw
            raw.contains("too large", ignoreCase = true) -> "That file is too large. Try a shorter video or smaller photo."
            else -> "Couldn't post your status. Please try again."
        }
    }

    /**
     * The viewers dialog answers instantly from here: a hit is returned without a
     * round trip (so the dialog opens with names, not a spinner or a fallback
     * sentence), and refreshed behind the scenes for the next open. Cold entries
     * come from [prefetchViewers] after every refresh, so the first tap is warm too.
     */
    private class ViewerCacheEntry(val at: Long, val viewers: List<StatusViewer>)
    private val viewerCache = java.util.concurrent.ConcurrentHashMap<String, ViewerCacheEntry>()

    private suspend fun fetchViewers(statusId: String, silent: Boolean): List<StatusViewer>? {
        val result = runCatching { api.statusViews(statusId).views }
        if (result.isFailure && !silent) {
            com.nchat.app.core.designsystem.NcToaster.show("Couldn't load who saw this status")
        }
        return result.getOrNull()?.map { view ->
            StatusViewer(
                id = view.viewerId,
                name = view.fullName?.takeIf { it.isNotBlank() }
                    ?: view.username?.takeIf { it.isNotBlank() }?.let { "@$it" }
                    ?: "NChat user",
                avatarUrl = view.avatarUrl,
                viewedAt = isoMillis(view.viewedAt)
            )
        }
    }

    override suspend fun viewers(statusId: String): List<StatusViewer> {
        val cached = viewerCache[statusId]
        val now = System.currentTimeMillis()
        if (cached != null && now - cached.at < VIEWERS_CACHE_MS) {
            // Warm: answer at once, then quietly revalidate behind the open dialog.
            scope.launch { fetchViewers(statusId, silent = true)?.let { fresh ->
                viewerCache[statusId] = ViewerCacheEntry(System.currentTimeMillis(), fresh)
            } }
            return cached.viewers
        }
        val fresh = fetchViewers(statusId, silent = false)
        if (fresh != null) {
            viewerCache[statusId] = ViewerCacheEntry(System.currentTimeMillis(), fresh)
            return fresh
        }
        // Offline: the last known names beat an empty dialog.
        return cached?.viewers ?: emptyList()
    }

    /** Fills the cache for my own updates after every refresh, silently. */
    private fun prefetchViewers() {
        val now = System.currentTimeMillis()
        _statuses.value
            .filter { it.isMine && it.viewCount > 0 }
            .take(8)
            .forEach { update ->
                scope.launch {
                    if (viewerCache[update.id]?.let { now - it.at < VIEWERS_CACHE_MS } == true) return@launch
                    fetchViewers(update.id, silent = true)?.let { fresh ->
                        viewerCache[update.id] = ViewerCacheEntry(System.currentTimeMillis(), fresh)
                    }
                }
            }
    }

    override fun mute(authorId: String) {
        if (authorId.isBlank()) return
        val accountId = currentAccountId() ?: return
        activateAccount(accountId)
        val applied = synchronized(stateLock) {
            if (activeAccountId != accountId || tokens.userId != accountId) false
            else {
                _mutedAuthors.update { it + authorId }
                _statuses.update { list -> list.filterNot { it.authorId == authorId && !it.isMine } }
                statusMutationVersion++
                true
            }
        }
        if (applied) saveCache(accountId)
        scope.launch {
            runCatching { api.muteStatus(authorId) }
            if (isCurrentAccount(accountId)) refresh()
        }
    }

    override fun unmute(authorId: String) {
        if (authorId.isBlank()) return
        val accountId = currentAccountId() ?: return
        activateAccount(accountId)
        synchronized(stateLock) {
            if (activeAccountId == accountId && tokens.userId == accountId) {
                _mutedAuthors.update { it - authorId }
                statusMutationVersion++
            }
        }
        scope.launch {
            runCatching { api.unmuteStatus(authorId) }
            if (isCurrentAccount(accountId)) refresh()
        }
    }

    override fun markViewed(id: String) {
        val accountId = currentAccountId() ?: return
        activateAccount(accountId)
        val applied = synchronized(stateLock) {
            if (activeAccountId != accountId || tokens.userId != accountId) false
            else {
                _statuses.update { list -> list.map { if (it.id == id) it.copy(viewed = true) else it } }
                statusMutationVersion++
                true
            }
        }
        if (!applied) return
        saveCache(accountId)
        if (id.startsWith("status-")) return
        scope.launch {
            if (isCurrentAccount(accountId)) runCatching { api.viewStatus(id) }
        }
    }

    override fun delete(id: String) {
        if (id.isBlank()) return
        val accountId = currentAccountId()
        activateAccount(accountId)
        if (accountId == null) return
        _deleteFeedback.value = null
        val gone = (_statuses.value + _mutedFeed.value).firstOrNull { it.id == id }
        scope.launch {
            val response = try {
                api.deleteStatus(id)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("StatusRepository", "Could not confirm status deletion", error)
                if (isCurrentAccount(accountId)) {
                    _deleteFeedback.value = when {
                        error is ApiException && error.status in 400..499 -> "Couldn't delete your status. Please try again."
                        else -> "Couldn't confirm whether your status was deleted. Refresh to check before trying again."
                    }
                    refresh()
                }
                return@launch
            }

            if (!isCurrentAccount(accountId)) {
                gone?.let { evictStatusMedia(it) }
                return@launch
            }
            val applied = synchronized(stateLock) {
                if (activeAccountId != accountId || tokens.userId != accountId) {
                    false
                } else {
                    statusMutationVersion++
                    deletedStatusIds += id
                    _statuses.update { list -> list.filterNot { it.id == id } }
                    _mutedFeed.update { list -> list.filterNot { it.id == id } }
                    true
                }
            }
            if (!applied) {
                gone?.let { evictStatusMedia(it) }
                return@launch
            }
            saveCache(accountId)
            val localCleanupSucceeded = gone?.let { evictStatusMedia(it) } ?: true
            val pending = buildList {
                if (response.mediaCleanupPending) add("server media cleanup is pending and will retry")
                if (!localCleanupSucceeded) add("some cached media could not be removed from this device")
            }
            if (pending.isNotEmpty() && isCurrentAccount(accountId)) {
                _deleteFeedback.value = "Status deleted, but ${pending.joinToString(" and ")}."
            }
            refresh()
        }
    }

    /** Evict every status-media cache; the caller decides whether a failure is user-visible. */
    private suspend fun evictStatusMedia(update: StatusUpdate): Boolean {
        val mediaContext = try {
            com.nchat.app.data.ServiceLocator.appContextForMedia()
        } catch (error: Exception) {
            android.util.Log.w("StatusRepository", "Could not access status-media cache for eviction", error)
            null
        }
        if (mediaContext == null) {
            android.util.Log.w("StatusRepository", "Could not access status-media cache for eviction")
            return false
        }
        var removed = true
        listOf(update.contentUrl, update.thumbnailUrl).filterNotNull().filter { it.isNotBlank() }.distinct().forEach { url ->
            try {
                com.nchat.app.feature.status.StatusMediaStore.evict(mediaContext, url)
            } catch (error: Exception) {
                removed = false
                android.util.Log.w("StatusRepository", "Could not evict opened status media", error)
            }
            try {
                com.nchat.app.network.MediaImages.evict(com.nchat.app.data.ServiceLocator.images, url)
            } catch (error: Exception) {
                removed = false
                android.util.Log.w("StatusRepository", "Could not evict status image cache", error)
            }
            if (url == update.contentUrl && update.contentType.equals("video", ignoreCase = true)) {
                try {
                    com.nchat.app.feature.status.evictStatusVideoCache(mediaContext, url)
                } catch (error: Exception) {
                    removed = false
                    android.util.Log.w("StatusRepository", "Could not evict status video cache", error)
                }
            }
        }
        return removed
    }

    /** A friend published a status: put it at the top of the list right away. */
    private fun applyIncoming(dto: StatusDto) {
        val accountId = currentAccountId() ?: return
        activateAccount(accountId)
        if (dto.id.isBlank() || dto.userId == accountId || dto.userId in _mutedAuthors.value || deletedStatusIds.contains(dto.id)) return
        val name = dto.fullName ?: dto.username ?: "NChat user"
        scope.launch {
            val decrypted = dto.decryptedModel(name, isMine = false)
            if (!isCurrentAccount(accountId) || deletedStatusIds.contains(dto.id)) return@launch
            if (decrypted.update.expiresAt != 0L && decrypted.update.expiresAt <= System.currentTimeMillis()) return@launch
            val applied = synchronized(stateLock) {
                if (activeAccountId != accountId || tokens.userId != accountId || deletedStatusIds.contains(dto.id)) {
                    false
                } else {
                    statusMutationVersion++
                    _statuses.value = (_statuses.value.filterNot { it.id == dto.id } + decrypted.update)
                        .sortedByDescending { it.timestamp }
                    true
                }
            }
            if (!applied) return@launch
            saveCache(accountId)
            if (decrypted.keyMissing) scheduleKeyRetry(listOf(dto.id))
        }
    }

    /** Refreshes only this account's own statuses (view counts). */
    private fun refreshMine() {
        val accountId = currentAccountId() ?: return
        activateAccount(accountId)
        scope.launch {
            val startingVersion = synchronized(stateLock) {
                if (activeAccountId == accountId && tokens.userId == accountId) statusMutationVersion else null
            } ?: return@launch
            // A failure here must not empty "My status": only an answer replaces rows.
            val mine = runCatching { api.myStatuses().statuses }.getOrNull() ?: return@launch
            if (!isCurrentAccount(accountId)) return@launch
            val myName = tokens.fullName ?: "You"
            val decryptedMine = mine.map { it.decryptedModel(myName, isMine = true) }
            val updates = decryptedMine.map { it.update }
            val applied = synchronized(stateLock) {
                if (activeAccountId != accountId || tokens.userId != accountId || statusMutationVersion != startingVersion) {
                    false
                } else {
                    statusMutationVersion++
                    _statuses.value = (_statuses.value.filterNot { it.isMine } + updates)
                        .filterNot { deletedStatusIds.contains(it.id) }
                        .filter { it.expiresAt == 0L || it.expiresAt > System.currentTimeMillis() }
                        .sortedByDescending { it.timestamp }
                    true
                }
            }
            if (!applied) {
                if (isCurrentAccount(accountId)) refresh()
                return@launch
            }
            saveCache(accountId)
            scheduleKeyRetry(decryptedMine.filter { it.keyMissing }.map { it.update.id })
        }
    }

    private fun StatusDto.toModel(authorName: String, isMine: Boolean) = StatusUpdate(
        id = id,
        authorName = authorName,
        avatarUrl = avatarUrl,
        authorId = userId,
        contentType = contentType,
        contentUrl = contentUrl,
        thumbnailUrl = thumbnailUrl,
        viewCount = viewCount,
        caption = textContent?.takeIf { it.isNotBlank() }
            ?: caption?.takeIf { it.isNotBlank() }
            ?: when (contentType) {
                "image", "photo" -> "Photo"
                "video" -> "Video"
                else -> ""
            },
        timestamp = isoMillis(createdAt),
        viewed = isMine || viewedByMe,
        isMine = isMine,
        expiresAt = isoMillis(expiresAt),
        backgroundColor = backgroundColor,
        fontStyle = fontStyle,
        durationMs = duration ?: 0L,
        e2ee = e2eePayload != null
    )

    /**
     * A server timestamp as UTC epoch milliseconds.
     *
     * One pattern used to be accepted here and everything else became 0 — see [IsoTime], which
     * now reads every shape the API and SQLite produce. 0 still means "no timestamp", and the
     * screens draw nothing rather than 1970.
     */
    private fun isoMillis(value: String?): Long = IsoTime.parse(value)

    init {
        // Start collectors only after every account/cache state field is initialized.
        observeStatusEvents()
        observeSocketConnection()
        observeSignOut()
        observeFriendGraph()
        refresh()
    }

    private companion object {
        /** Enough attempts to ride out a bad network minute; a restart heals the rest. */
        const val HANDOFF_MAX_ATTEMPTS = 15
    }
}
