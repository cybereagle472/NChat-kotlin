package com.nchat.app.data.repository

import android.content.Context
import com.nchat.app.core.util.IsoTime
import com.nchat.app.data.model.StatusUpdate
import com.nchat.app.data.model.StatusViewer
import com.nchat.app.feature.status.StatusAudience
import com.nchat.app.feature.status.mergeOwnPosted
import com.nchat.app.feature.status.reconcileStatusSlices
import com.nchat.app.feature.status.removeStatusById
import com.nchat.app.network.NChatApi
import com.nchat.app.network.NChatSocket
import com.nchat.app.network.NcJson
import com.nchat.app.network.StatusDto
import com.nchat.app.network.TokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * Statuses (the 24-hour stories): my own, plus the feed of friends who haven't been muted.
 *
 * `/status/mine` and `/status/feed` are independent requests. A failed one keeps its last good
 * slice (null = failed, empty list = genuinely empty), so a dropped connection never wipes My
 * status or the feed.
 */
sealed interface StatusPost {
    data object Idle : StatusPost
    /** Uploading item [completed]+1 of [total], with the HTTP fraction when known. */
    data class Busy(val progress: Float?, val completed: Int = 0, val total: Int = 1) : StatusPost
    data class Failed(val message: String, val canRetry: Boolean = true) : StatusPost
}

/** One already-prepared photo or trimmed/muted video waiting to be uploaded as its own update. */
data class StatusMediaRequest(
    val bytes: ByteArray,
    val mimeType: String,
    val contentType: String,
    val caption: String,
    val fileName: String,
    val durationMs: Long = 0L,
    val privacy: String = "contacts",
    val audienceIds: List<String> = emptyList()
)

interface StatusRepository {
    val statuses: StateFlow<List<StatusUpdate>>

    /** Progress of the post (or multi-pick batch) being composed. */
    val post: StateFlow<StatusPost>

    /** Authors whose updates this account muted (`GET /status/muted`, bare user ids). */
    val mutedAuthors: StateFlow<Set<String>>

    /** Last-used contact audience, remembered across screens and restarts. */
    val audience: StateFlow<StatusAudience> get() = MutableStateFlow(StatusAudience())

    fun refresh()

    fun rememberAudience(audience: StatusAudience) {}

    fun createText(
        text: String,
        backgroundColor: String? = null,
        fontStyle: String? = null,
        privacy: String = "contacts",
        audienceIds: List<String> = emptyList()
    )

    fun createMedia(
        bytes: ByteArray,
        mimeType: String,
        contentType: String,
        caption: String,
        fileName: String,
        durationMs: Long = 0L,
        privacy: String = "contacts",
        audienceIds: List<String> = emptyList()
    )

    /** Posts up to 7 picks one by one; each accepted update appears immediately. */
    fun enqueueMedia(items: List<StatusMediaRequest>) {
        items.firstOrNull()?.let {
            createMedia(it.bytes, it.mimeType, it.contentType, it.caption, it.fileName, it.durationMs, it.privacy, it.audienceIds)
        }
    }

    /** Retries the unposted remainder of a failed batch without duplicating posted items. */
    fun retryPost() {}

    fun clearPostError()

    fun markViewed(id: String)
    fun delete(id: String)

    suspend fun viewers(statusId: String): List<StatusViewer>

    fun mute(authorId: String)
    fun unmute(authorId: String)
}

class RemoteStatusRepository(
    private val api: NChatApi,
    private val tokens: TokenStore,
    private val socket: NChatSocket,
    private val scope: CoroutineScope,
    appContext: Context? = null
) : StatusRepository {

    private val prefs = appContext?.applicationContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _statuses = MutableStateFlow<List<StatusUpdate>>(emptyList())
    override val statuses: StateFlow<List<StatusUpdate>> = _statuses.asStateFlow()

    private val myId: String get() = tokens.userId.orEmpty()
    private val myName: String get() = tokens.fullName?.takeIf { it.isNotBlank() } ?: "You"

    private val _mutedAuthors = MutableStateFlow<Set<String>>(emptySet())
    override val mutedAuthors: StateFlow<Set<String>> = _mutedAuthors.asStateFlow()

    private val _audience = MutableStateFlow(loadRememberedAudience())
    override val audience: StateFlow<StatusAudience> = _audience.asStateFlow()

    private val _post = MutableStateFlow<StatusPost>(StatusPost.Idle)
    override val post: StateFlow<StatusPost> = _post.asStateFlow()

    private var pendingText: PendingText? = null
    private var pendingQueue: List<StatusMediaRequest> = emptyList()
    private var pendingTotal: Int = 0

    private data class PendingText(
        val text: String,
        val backgroundColor: String?,
        val fontStyle: String?,
        val privacy: String,
        val audienceIds: List<String>
    )

    init {
        scope.launch {
            socket.events.collect { event ->
                when (event.type) {
                    "status:new" -> {
                        val dto = event.objectOrNull("status")?.let {
                            runCatching { NcJson.format.decodeFromJsonElement<StatusDto>(it) }.getOrNull()
                        }
                        if (dto == null) refresh() else applyIncoming(dto)
                    }
                    "status:view" -> refreshMine()
                    "status:deleted" -> {
                        val id = event.string("id") ?: event.string("status_id")
                        if (!id.isNullOrBlank()) {
                            _statuses.update { list -> removeStatusById(list, id) { it.id } }
                        } else {
                            refresh()
                        }
                    }
                }
            }
        }
        refresh()
    }

    override fun refresh() {
        scope.launch {
            val mineResult = runCatching { api.myStatuses().statuses }.getOrNull()
            val feedResult = runCatching { api.statusFeed().statuses }.getOrNull()
            runCatching { api.mutedStatuses().muted }.getOrNull()?.let { muted ->
                _mutedAuthors.value = muted.toSet()
            }
            val mine = mineResult?.map { it.toModel(myName, isMine = true) }
            val feed = feedResult
                ?.filterNot { it.userId in _mutedAuthors.value || it.userId == myId }
                ?.map { it.toModel(it.fullName ?: it.username ?: "NChat user", isMine = false) }
            _statuses.update { current ->
                reconcileStatusSlices(current, mine, feed) { it.isMine }
            }
        }
    }

    private fun refreshMine() {
        scope.launch {
            val mine = runCatching { api.myStatuses().statuses }.getOrNull()
                ?.map { it.toModel(myName, isMine = true) } ?: return@launch
            _statuses.update { current -> reconcileStatusSlices(current, mine, null) { it.isMine } }
        }
    }

    private fun loadRememberedAudience(): StatusAudience {
        val stored = prefs ?: return StatusAudience()
        val ids = runCatching {
            val raw = stored.getString(KEY_AUDIENCE_IDS, null) ?: return@runCatching emptyList<String>()
            NcJson.format.decodeFromString(ListSerializer(String.serializer()), raw)
        }.getOrDefault(emptyList())
        return StatusAudience.fromWire(stored.getString(KEY_PRIVACY, "contacts"), ids)
    }

    override fun rememberAudience(audience: StatusAudience) {
        _audience.value = audience
        prefs?.edit()
            ?.putString(KEY_PRIVACY, audience.wirePrivacy)
            ?.putString(
                KEY_AUDIENCE_IDS,
                NcJson.format.encodeToString(ListSerializer(String.serializer()), audience.wireAudienceIds)
            )
            ?.apply()
    }

    override fun clearPostError() {
        if (_post.value is StatusPost.Failed) _post.value = StatusPost.Idle
    }

    override fun createText(
        text: String,
        backgroundColor: String?,
        fontStyle: String?,
        privacy: String,
        audienceIds: List<String>
    ) {
        val body = text.trim()
        if (body.isEmpty() || _post.value is StatusPost.Busy) return
        pendingText = PendingText(body, backgroundColor, fontStyle, privacy, audienceIds)
        pendingQueue = emptyList()
        pendingTotal = 1
        runPendingText()
    }

    private fun runPendingText() {
        val request = pendingText ?: return
        scope.launch {
            _post.value = StatusPost.Busy(null)
            val created = runCatching {
                api.createStatus(
                    textContent = request.text,
                    contentType = "text",
                    backgroundColor = request.backgroundColor,
                    fontStyle = request.fontStyle,
                    privacy = request.privacy,
                    audienceIds = request.audienceIds
                ).status
            }.getOrElse { error ->
                _post.value = StatusPost.Failed(postError(error))
                return@launch
            }
            pendingText = null
            created?.let { mergeOwnPosted(it) }
            _post.value = StatusPost.Idle
            refreshMine()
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
        audienceIds: List<String>
    ) {
        enqueueMedia(
            listOf(
                StatusMediaRequest(
                    bytes = bytes,
                    mimeType = mimeType,
                    contentType = contentType,
                    caption = caption,
                    fileName = fileName,
                    durationMs = durationMs,
                    privacy = privacy,
                    audienceIds = audienceIds
                )
            )
        )
    }

    override fun enqueueMedia(items: List<StatusMediaRequest>) {
        if (items.isEmpty() || _post.value is StatusPost.Busy) return
        pendingText = null
        pendingQueue = items.toList()
        pendingTotal = items.size
        runPendingQueue()
    }

    override fun retryPost() {
        if (_post.value is StatusPost.Busy) return
        when {
            pendingQueue.isNotEmpty() -> runPendingQueue()
            pendingText != null -> runPendingText()
        }
    }

    private fun runPendingQueue() {
        scope.launch {
            while (pendingQueue.isNotEmpty()) {
                val completed = (pendingTotal - pendingQueue.size).coerceAtLeast(0)
                val item = pendingQueue.first()
                _post.value = StatusPost.Busy(null, completed = completed, total = pendingTotal)
                val uploaded = runCatching {
                    api.uploadMedia(item.fileName, item.mimeType, item.bytes, purpose = "status", onProgress = { fraction ->
                        _post.value = StatusPost.Busy(fraction, completed = completed, total = pendingTotal)
                    })
                }.getOrElse { error ->
                    _post.value = StatusPost.Failed(queueError(error, completed, pendingTotal))
                    return@launch
                }
                val created = runCatching {
                    api.createStatus(
                        // Media captions live in `caption`; keeping `text_content` empty avoids
                        // duplicating the caption in two columns on every media row.
                        textContent = "",
                        contentType = item.contentType,
                        caption = item.caption.trim().takeIf { it.isNotEmpty() },
                        contentUrl = uploaded.url,
                        durationMs = if (item.contentType == "video") item.durationMs else 0L,
                        privacy = item.privacy,
                        audienceIds = item.audienceIds
                    ).status
                }.getOrElse { error ->
                    // Best-effort cleanup of an uploaded file whose status row was rejected;
                    // failure here is harmless because the unreferenced sweep also collects it.
                    if (uploaded.url.isNotBlank()) runCatching { api.deleteMedia(uploaded.url) }
                    _post.value = StatusPost.Failed(queueError(error, completed, pendingTotal))
                    return@launch
                }
                // Only drop the head after the server accepted it, so Retry never reposts it.
                pendingQueue = pendingQueue.drop(1)
                created?.let { mergeOwnPosted(it) }
            }
            _post.value = StatusPost.Idle
            refreshMine()
        }
    }

    private fun mergeOwnPosted(dto: StatusDto) {
        if (dto.id.isBlank()) return
        val model = dto.toModel(myName, isMine = true)
        _statuses.update { current -> mergeOwnPosted(current, model, { it.isMine }, { it.id }) }
    }

    private fun queueError(error: Throwable, completed: Int, total: Int): String {
        val reason = postError(error)
        return if (total > 1 && completed > 0) {
            "Posted $completed of $total updates. Update ${completed + 1} failed: $reason"
        } else if (total > 1) {
            "Update 1 of $total failed: $reason"
        } else {
            reason
        }
    }

    /** The editors show this verbatim, so it says what the user can do next. */
    private fun postError(error: Throwable): String {
        val text = error.message.orEmpty()
        return when {
            text.contains("timeout", ignoreCase = true) ||
                text.contains("Failed to connect", ignoreCase = true) ||
                text.contains("Unable to resolve host", ignoreCase = true) ||
                text.contains("Software caused connection abort", ignoreCase = true) ->
                "Couldn't reach NChat. Check your connection and tap Retry."
            text.contains("friend", ignoreCase = true) || text.contains("audience", ignoreCase = true) ->
                "Your selected audience changed. Check Status privacy and try again."
            text.contains("duration", ignoreCase = true) ->
                "Keep the trimmed video within 18 seconds and try again."
            else -> "Couldn't post your status. Tap Retry to try again."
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
        if (authorId.isBlank() || authorId == myId) return
        _mutedAuthors.update { it + authorId }
        _statuses.update { list -> list.filterNot { it.authorId == authorId && !it.isMine } }
        scope.launch {
            val ok = runCatching { api.muteStatus(authorId) }.isSuccess
            if (!ok) {
                _mutedAuthors.update { it - authorId }
                refresh()
            }
        }
    }

    override fun unmute(authorId: String) {
        if (authorId.isBlank()) return
        _mutedAuthors.update { it - authorId }
        scope.launch {
            val ok = runCatching { api.unmuteStatus(authorId) }.isSuccess
            if (!ok) _mutedAuthors.update { it + authorId }
            refresh()
        }
    }

    override fun markViewed(id: String) {
        _statuses.update { list -> list.map { if (it.id == id) it.copy(viewed = true) else it } }
        if (id.startsWith("status-")) return
        scope.launch { runCatching { api.viewStatus(id) } }
    }

    override fun delete(id: String) {
        val removed = _statuses.value.filter { it.id == id }
        _statuses.update { list -> removeStatusById(list, id) { it.id } }
        scope.launch {
            val ok = runCatching { api.deleteStatus(id) }.isSuccess
            if (!ok && removed.isNotEmpty()) {
                // Roll back an optimistic delete that the server refused (e.g. offline).
                _statuses.update { current ->
                    val present = current.map { it.id }.toSet()
                    current + removed.filterNot { it.id in present }
                }
            }
            refreshMine()
        }
    }

    private fun applyIncoming(dto: StatusDto) {
        if (dto.id.isEmpty() || dto.userId == myId) return
        if (dto.userId in _mutedAuthors.value) return
        val model = dto.toModel(dto.fullName ?: dto.username ?: "NChat user", isMine = false)
        _statuses.update { current ->
            reconcileStatusSlices(current, null, current.filterNot { it.isMine }.filterNot { it.id == dto.id } + model) {
                it.isMine
            }
        }
    }

    private fun StatusDto.toModel(authorName: String, isMine: Boolean) = StatusUpdate(
        id = id,
        authorName = authorName,
        avatarUrl = avatarUrl,
        authorId = userId,
        contentType = contentType,
        contentUrl = contentUrl,
        viewCount = viewCount,
        caption = caption?.takeIf { it.isNotBlank() }
            ?: textContent?.takeIf { it.isNotBlank() }
            ?: "",
        timestamp = isoMillis(createdAt),
        viewed = isMine || viewedByMe,
        isMine = isMine,
        expiresAt = isoMillis(expiresAt),
        backgroundColor = backgroundColor,
        fontStyle = fontStyle,
        durationMs = duration ?: 0L
    )

    private fun isoMillis(value: String?): Long = IsoTime.parse(value)

    private companion object {
        const val PREFS = "nchat_status_preferences"
        const val KEY_PRIVACY = "last_privacy"
        const val KEY_AUDIENCE_IDS = "last_audience_ids"
    }
}
