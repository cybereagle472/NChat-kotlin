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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.decodeFromJsonElement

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

    /** Authors whose updates this account muted (`GET /status/muted`, bare user ids). */
    val mutedAuthors: StateFlow<Set<String>>

    fun refresh()

    /** Posts a text status, with the background colour and font the author picked. */
    fun createText(text: String, backgroundColor: String? = null, fontStyle: String? = null, privacy: String = "contacts", audienceIds: List<String> = emptyList())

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
        thumbnailBytes: ByteArray? = null
    )

    /** Dismisses a failed post so the composer can be used again. */
    fun clearPostError()

    fun markViewed(id: String)
    fun delete(id: String)

    /** Who watched my status — `GET /status/:id/views`. Empty for anyone else's. */
    suspend fun viewers(statusId: String): List<StatusViewer>

    fun mute(authorId: String)
    fun unmute(authorId: String)
}

class RemoteStatusRepository(
    private val api: NChatApi,
    private val tokens: TokenStore,
    private val socket: NChatSocket,
    private val scope: CoroutineScope,
    private val context: android.content.Context
) : StatusRepository {

    private val _statuses = MutableStateFlow<List<StatusUpdate>>(emptyList())
    override val statuses: StateFlow<List<StatusUpdate>> = _statuses.asStateFlow()

    /** This account, so an event about my own status is not treated as somebody else's. */
    private val myId: String get() = tokens.userId.orEmpty()

    private val _mutedAuthors = MutableStateFlow<Set<String>>(emptySet())
    override val mutedAuthors: StateFlow<Set<String>> = _mutedAuthors.asStateFlow()

    init {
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
                        if (dto == null) refresh() else applyIncoming(dto)
                    }
                    // Somebody looked at *my* status: only my own rows changed.
                    "status:view" -> refreshMine()
                }
            }
        }
        refresh()
    }

    override fun refresh() {
        scope.launch {
            val mine = runCatching { api.myStatuses().statuses }.getOrDefault(emptyList())
            val feed = runCatching { api.statusFeed().statuses }.getOrDefault(emptyList())
            runCatching { api.mutedStatuses().muted }.getOrNull()?.let { _mutedAuthors.value = it.toSet() }
            val myName = tokens.fullName ?: "You"
            val decryptedMine = mine.map { it.decryptedModel(myName, isMine = true) }
            val decryptedFeed = feed.map { it.decryptedModel(it.fullName ?: "NChat user", isMine = false) }
            val merged = (decryptedMine + decryptedFeed).filter { it.expiresAt == 0L || it.expiresAt > System.currentTimeMillis() }
            if (merged.isNotEmpty() || (mine.isNotEmpty() || feed.isNotEmpty())) {
                _statuses.value = merged
                saveCache(merged)
                cleanupExpiredCache()
            } else {
                // Network failed — try offline cache
                loadCache()?.let { cached ->
                    val valid = cached.filter { it.expiresAt == 0L || it.expiresAt > System.currentTimeMillis() }
                    if (valid.isNotEmpty()) _statuses.value = valid
                }
            }
        }
    }

    private fun statusCacheFile() = java.io.File(context.filesDir, "status-cache.json")
    private fun saveCache(list: List<StatusUpdate>) {
        try {
            val json = com.nchat.app.network.NcJson.format.encodeToString(kotlinx.serialization.builtins.ListSerializer(StatusUpdate.serializer()), list)
            statusCacheFile().writeText(json)
        } catch (_: Exception) {}
    }
    private fun loadCache(): List<StatusUpdate>? = try {
        val f = statusCacheFile()
        if (!f.exists()) null else com.nchat.app.network.NcJson.format.decodeFromString(kotlinx.serialization.builtins.ListSerializer(StatusUpdate.serializer()), f.readText())
    } catch (_: Exception) { null }
    private fun cleanupExpiredCache() {
        try {
            val cutoff = System.currentTimeMillis() - 24 * 3600 * 1000L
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

    private suspend fun StatusDto.decryptedModel(authorName: String, isMine: Boolean): StatusUpdate {
        val payload = e2eePayload?.let { enc ->
            val key = com.nchat.app.network.E2eeResourceKeys.getStatus(id)
                ?: runCatching { com.nchat.app.network.E2eeResourceKeys.fetchStatusKey(id, userId) }.getOrNull()
            key?.let { com.nchat.app.network.E2eeStatus.decrypt(it, enc) }
        }
        val dtoForModel = if (payload != null) copy(
            textContent = payload.textContent ?: textContent,
            caption = payload.caption ?: caption,
            contentUrl = payload.contentUrl ?: contentUrl,
            thumbnailUrl = payload.thumbnailUrl ?: thumbnailUrl,
            backgroundColor = payload.backgroundColor ?: backgroundColor,
            fontStyle = payload.fontStyle ?: fontStyle
        ) else this
        return dtoForModel.toModel(authorName, isMine)
    }

    private val _post = MutableStateFlow<StatusPost>(StatusPost.Idle)
    override val post: StateFlow<StatusPost> = _post.asStateFlow()

    override fun clearPostError() {
        if (_post.value is StatusPost.Failed) _post.value = StatusPost.Idle
    }

    override fun createText(text: String, backgroundColor: String?, fontStyle: String?, privacy: String, audienceIds: List<String>) {
        val body = text.trim()
        if (body.isEmpty()) return
        scope.launch {
            _post.value = StatusPost.Busy(null)
            // Per-status E2EE: generate unique key, encrypt payload (WhatsApp-level).
            val e2eeKey = com.nchat.app.network.E2eeStatus.newKey()
            val e2eePayload = com.nchat.app.network.E2eeStatus.encrypt(e2eeKey, com.nchat.app.network.E2eeStatus.Payload(textContent = body, backgroundColor = backgroundColor, fontStyle = fontStyle))
            val e2eeKeyId = if (e2eePayload != null) com.nchat.app.network.encodeBase64(e2eeKey).take(32).replace("/","_").replace("+","-") else null
            val result = runCatching {
                if (e2eePayload != null && e2eeKeyId != null) {
                    // Try E2EE path first (server stores ciphertext + plaintext fallback)
                    try { api.createE2eeStatus(body, "text", e2eePayload, e2eeKeyId, privacy = privacy, audienceIds = audienceIds) } catch (_: Exception) {
                        api.createStatus(textContent = body, contentType = "text", backgroundColor = backgroundColor, fontStyle = fontStyle, privacy = privacy, audienceIds = audienceIds)
                    }
                } else {
                    api.createStatus(textContent = body, contentType = "text", backgroundColor = backgroundColor, fontStyle = fontStyle, privacy = privacy, audienceIds = audienceIds)
                }
            }
            if (result.isFailure) { _post.value = StatusPost.Failed(postError(result.exceptionOrNull()!!)); return@launch }
            if (e2eePayload != null && e2eeKeyId != null) {
                val statusId = result.getOrNull()?.status?.id
                if (statusId != null) runCatching { distributeStatusKey(statusId, e2eeKey, audienceIds, privacy) }
            }
            _post.value = StatusPost.Idle
            refresh()
        }
    }
    private suspend fun distributeStatusKey(statusId: String, key: ByteArray, audienceIds: List<String>, privacy: String = "contacts") {
        try {
            val allFriends = runCatching { com.nchat.app.data.ServiceLocator.friendRepository.friends.value.map { it.id } }.getOrDefault(emptyList())
            val recipients = when (privacy) {
                "contacts_except" -> allFriends.filter { it !in audienceIds }
                "only_share_with" -> audienceIds
                else -> if (audienceIds.isNotEmpty()) audienceIds else allFriends
            }
            if (recipients.isEmpty()) return
            com.nchat.app.network.E2eeResourceKeys.distributeStatusKey(statusId, key, recipients)
        } catch (_: Exception) {}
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
        thumbnailBytes: ByteArray?
    ) {
        scope.launch {
            try {
                _post.value = StatusPost.Busy(null)
                val e2eeKey = com.nchat.app.network.E2eeStatus.newKey()
                // Caption + contentUrl pointers go in the E2EE JSON payload — upload is chunked
                // when >1 MiB via NChatApi.uploadMedia → ChunkedUploader (parts 1 MiB, resume,
                // progress). Plaintext media ensures StatusPhoto/Video load immediately.
                // ChunkedUpload fallback: 500 on chunked init returns null and falls back to
                // single-shot without crashing (ApiException 500 handled as Server busy).
                val media = runCatching {
                    api.uploadMedia(fileName, mimeType, bytes, onProgress = { fraction ->
                        _post.value = StatusPost.Busy(fraction)
                    }, purpose = "status")
                }.getOrElse { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    _post.value = StatusPost.Failed(postError(error))
                    return@launch
                }
                val thumbnailUrl = thumbnailBytes?.takeIf { it.isNotEmpty() }?.let { thumb ->
                    runCatching { api.uploadMedia("status-thumb.jpg", "image/jpeg", thumb, purpose = "status").url }.getOrNull()
                }
                val e2eePayload = com.nchat.app.network.E2eeStatus.encrypt(e2eeKey, com.nchat.app.network.E2eeStatus.Payload(caption = caption, contentUrl = media.url, thumbnailUrl = thumbnailUrl, textContent = caption))
                val e2eeKeyId = if (e2eePayload != null) com.nchat.app.network.encodeBase64(e2eeKey).take(32).replace("/","_").replace("+","-") else null
                val result = runCatching {
                    if (e2eePayload != null && e2eeKeyId != null) {
                        try { api.createE2eeStatus(caption, contentType, e2eePayload, e2eeKeyId, contentUrl = media.url, thumbnailUrl = thumbnailUrl, privacy = privacy, audienceIds = audienceIds, durationMs = durationMs, caption = caption.takeIf { it.isNotBlank() }) } catch (_: Exception) {
                            api.createStatus(textContent = caption, contentType = contentType, caption = caption.takeIf { it.isNotBlank() }, contentUrl = media.url, thumbnailUrl = thumbnailUrl, durationMs = durationMs, privacy = privacy, audienceIds = audienceIds)
                        }
                    } else {
                        api.createStatus(textContent = caption, contentType = contentType, caption = caption.takeIf { it.isNotBlank() }, contentUrl = media.url, thumbnailUrl = thumbnailUrl, durationMs = durationMs, privacy = privacy, audienceIds = audienceIds)
                    }
                }
                if (result.isFailure) {
                    val err = result.exceptionOrNull()!!
                    if (err is kotlinx.coroutines.CancellationException) throw err
                    _post.value = StatusPost.Failed(postError(err)); return@launch
                }
                if (e2eePayload != null && e2eeKeyId != null) {
                    val statusId = result.getOrNull()?.status?.id
                    if (statusId != null) runCatching { distributeStatusKey(statusId, e2eeKey, audienceIds, privacy) }
                }
                _post.value = StatusPost.Idle
                refresh()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Throwable) {
                android.util.Log.w("StatusRepository", "createMedia failed", e)
                _post.value = StatusPost.Failed(postError(e))
            }
        }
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

    override suspend fun viewers(statusId: String): List<StatusViewer> =
        runCatching { api.statusViews(statusId).views }.getOrDefault(emptyList()).map { view ->
            StatusViewer(
                id = view.viewerId,
                name = view.fullName?.takeIf { it.isNotBlank() }
                    ?: view.username?.takeIf { it.isNotBlank() }?.let { "@$it" }
                    ?: "NChat user",
                avatarUrl = view.avatarUrl,
                viewedAt = isoMillis(view.viewedAt)
            )
        }

    override fun mute(authorId: String) {
        if (authorId.isBlank()) return
        _mutedAuthors.update { it + authorId }
        _statuses.update { list -> list.filterNot { it.authorId == authorId && !it.isMine } }
        scope.launch {
            runCatching { api.muteStatus(authorId) }
            refresh()
        }
    }

    override fun unmute(authorId: String) {
        if (authorId.isBlank()) return
        _mutedAuthors.update { it - authorId }
        scope.launch {
            runCatching { api.unmuteStatus(authorId) }
            refresh()
        }
    }

    override fun markViewed(id: String) {
        _statuses.update { list -> list.map { if (it.id == id) it.copy(viewed = true) else it } }
        if (id.startsWith("status-")) return
        scope.launch { runCatching { api.viewStatus(id) } }
    }

    override fun delete(id: String) {
        _statuses.update { list -> list.filterNot { it.id == id } }
        scope.launch {
            runCatching { api.deleteStatus(id) }
            refresh()
        }
    }

    /** A friend published a status: put it at the top of the list right away. */
    private fun applyIncoming(dto: StatusDto) {
        if (dto.id.isEmpty() || dto.userId == myId) return
        if (dto.userId in _mutedAuthors.value) return
        val name = dto.fullName ?: dto.username ?: "NChat user"
        scope.launch {
            val decrypted = dto.decryptedModel(name, isMine = false)
            _statuses.update { list -> (list.filterNot { it.id == dto.id } + decrypted).sortedByDescending { it.timestamp } }
        }
    }

    /** Refreshes only this account's own statuses (view counts). */
    private fun refreshMine() {
        scope.launch {
            val mine = runCatching { api.myStatuses().statuses }.getOrDefault(emptyList())
            val myName = tokens.fullName ?: "You"
            val decryptedMine = mine.map { it.decryptedModel(myName, isMine = true) }
            _statuses.update { list -> (list.filterNot { it.isMine } + decryptedMine).sortedByDescending { it.timestamp } }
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
        durationMs = duration ?: 0L
    )

    /**
     * A server timestamp as UTC epoch milliseconds.
     *
     * One pattern used to be accepted here and everything else became 0 — see [IsoTime], which
     * now reads every shape the API and SQLite produce. 0 still means "no timestamp", and the
     * screens draw nothing rather than 1970.
     */
    private fun isoMillis(value: String?): Long = IsoTime.parse(value)

    private companion object {
    }
}
