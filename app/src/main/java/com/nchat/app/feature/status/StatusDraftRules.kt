package com.nchat.app.feature.status

/**
 * Pure Status rules shared by the chooser, editors, list and repository.
 *
 * No Android or Compose types live here on purpose: `:app:testDebugUnitTest` runs every rule
 * on the JVM, so a regression in pick limits, 18 s trimming, contact-only audiences or
 * slice-safe refresh fails before an APK can ever be built.
 */

const val STATUS_MAX_PICKS: Int = 7
const val STATUS_VIDEO_MAX_MS: Long = 18_000L
const val STATUS_CAPTION_MAX_CHARS: Int = 1_000
const val STATUS_TEXT_MAX_CHARS: Int = 700

/** One fresh local pick from the device picker or FileProvider camera — never an already-posted URL. */
data class StatusPick(val uri: String, val isVideo: Boolean)

private fun isLocalPickUri(raw: String): Boolean {
    val value = raw.trim()
    if (value.isEmpty()) return false
    val scheme = value.substringBefore(':', missingDelimiterValue = "").lowercase()
    return when {
        scheme.isEmpty() -> !value.contains("://")
        scheme == "content" || scheme == "file" -> value.length > scheme.length + 1
        else -> false
    }
}

/** Drops blank/remote/duplicate URIs, preserves the user's order, and caps a batch at [maxPicks]. */
fun sanitizeStatusPicks(
    rawUris: List<String>,
    videoUris: Set<String> = emptySet(),
    maxPicks: Int = STATUS_MAX_PICKS
): List<StatusPick> {
    if (maxPicks <= 0) return emptyList()
    val seen = LinkedHashSet<String>()
    for (raw in rawUris) {
        val uri = raw.trim()
        if (!isLocalPickUri(uri)) continue
        seen.add(uri)
        if (seen.size == maxPicks) break
    }
    return seen.map { StatusPick(uri = it, isVideo = it in videoUris) }
}

/**
 * A non-empty window of at most [STATUS_VIDEO_MAX_MS] inside a video, plus whether its audio
 * track must be removed on export.
 */
data class StatusTrim(
    val startMs: Long,
    val endMs: Long,
    val muted: Boolean = false
) {
    val lengthMs: Long get() = endMs - startMs
    val isValid: Boolean get() = startMs >= 0L && endMs > startMs && lengthMs <= STATUS_VIDEO_MAX_MS

    /** True when the source must go through `StatusVideoEditor` rather than being sent as-is. */
    fun needsExport(durationMs: Long): Boolean =
        muted || startMs > 0L || (durationMs > 0L && endMs < durationMs - FRAME_TOLERANCE_MS)

    /** Slides the window (keeping its length) so it always stays inside `[0, durationMs]`. */
    fun moveWindow(startMs: Long, durationMs: Long): StatusTrim {
        if (durationMs <= 0L) return copy(startMs = startMs.coerceAtLeast(0L))
        val length = lengthMs.coerceIn(1L, minOf(STATUS_VIDEO_MAX_MS, durationMs))
        val latestStart = (durationMs - length).coerceAtLeast(0L)
        val start = startMs.coerceIn(0L, latestStart)
        return copy(startMs = start, endMs = start + length)
    }

    fun withStart(newStart: Long): StatusTrim {
        val start = newStart.coerceIn(0L, (endMs - 1L).coerceAtLeast(0L))
        val end = if (endMs - start > STATUS_VIDEO_MAX_MS) start + STATUS_VIDEO_MAX_MS else endMs
        return copy(startMs = start, endMs = end)
    }

    fun withEnd(newEnd: Long, durationMs: Long): StatusTrim {
        val upper = maxOf(startMs + 1L, durationMs)
        val end = newEnd.coerceIn(startMs + 1L, upper)
        val start = if (end - startMs > STATUS_VIDEO_MAX_MS) end - STATUS_VIDEO_MAX_MS else startMs
        return copy(startMs = start, endMs = end)
    }

    companion object {
        /** Under a quarter second of container/keyframe tail is not treated as an extra cut. */
        const val FRAME_TOLERANCE_MS: Long = 250L

        fun forDuration(durationMs: Long): StatusTrim = when {
            durationMs <= 0L -> StatusTrim(0L, STATUS_VIDEO_MAX_MS)
            durationMs <= STATUS_VIDEO_MAX_MS -> StatusTrim(0L, durationMs)
            else -> StatusTrim(0L, STATUS_VIDEO_MAX_MS)
        }
    }
}

/** WhatsApp's three contact audiences; Status has no "Everyone" option. */
enum class StatusAudienceKind(val wire: String, val label: String) {
    Contacts("contacts", "My contacts"),
    ContactsExcept("contacts_except", "My contacts except…"),
    OnlyShareWith("only_share_with", "Only share with…")
}

data class StatusAudience(
    val kind: StatusAudienceKind = StatusAudienceKind.Contacts,
    val selectedIds: List<String> = emptyList()
) {
    val wirePrivacy: String get() = kind.wire
    val wireAudienceIds: List<String> get() =
        if (kind == StatusAudienceKind.Contacts) emptyList() else selectedIds
    val isReady: Boolean get() =
        kind == StatusAudienceKind.Contacts || selectedIds.isNotEmpty()

    /** Keeps only current friends, deduped in selection order; custom lists require >= 1 friend. */
    fun normalized(friendIds: Set<String>): StatusAudience {
        if (kind == StatusAudienceKind.Contacts) return StatusAudience(StatusAudienceKind.Contacts)
        val kept = selectedIds.map { it.trim() }.filter { it.isNotEmpty() && it in friendIds }.distinct()
        return StatusAudience(kind, kept)
    }

    fun summary(): String = when (kind) {
        StatusAudienceKind.Contacts -> "My contacts"
        StatusAudienceKind.ContactsExcept -> "My contacts except… · ${selectedIds.size} excluded"
        StatusAudienceKind.OnlyShareWith -> "Only share with… · ${selectedIds.size} selected"
    }

    companion object {
        /** Unknown/legacy values (including `"everyone"`) fail safe to My contacts. */
        fun fromWire(privacy: String?, audienceIds: List<String> = emptyList()): StatusAudience {
            val kind = StatusAudienceKind.entries.firstOrNull { it.wire == privacy } ?: StatusAudienceKind.Contacts
            return StatusAudience(kind, if (kind == StatusAudienceKind.Contacts) emptyList() else audienceIds.distinct())
        }
    }
}

/**
 * Reconciles independent `/status/mine` and `/status/feed` results.
 *
 * `null` means that request FAILED: keep the last good items for that slice instead of wiping
 * the tab. An empty list means the request SUCCEEDED with no rows, which really clears it.
 */
fun <T> reconcileStatusSlices(
    current: List<T>,
    mine: List<T>?,
    feed: List<T>?,
    isMine: (T) -> Boolean
): List<T> {
    val nextMine = mine ?: current.filter(isMine)
    val nextFeed = feed ?: current.filterNot(isMine)
    return (nextMine + nextFeed).distinct()
}

fun <T> removeStatusById(current: List<T>, id: String, idOf: (T) -> String): List<T> =
    current.filterNot { idOf(it) == id }

/** Puts a freshly accepted own update into the Mine slice immediately; refresh then confirms it. */
fun <T> mergeOwnPosted(
    current: List<T>,
    posted: T,
    isMine: (T) -> Boolean,
    idOf: (T) -> String
): List<T> {
    val mine = current.filter(isMine).filterNot { idOf(it) == idOf(posted) } + posted
    val feed = current.filterNot(isMine).filterNot { idOf(it) == idOf(posted) }
    return mine + feed
}

enum class StatusFilter(val label: String) { All("All"), Unread("Unread"), Viewed("Viewed"), Muted("Muted") }

/**
 * Filters per-author runs. Muted authors stay out of All/Unread/Viewed and are listed under
 * Muted even when they currently have no unexpired rows, so Unmute is always reachable.
 */
fun <T> filterStatusRuns(
    runs: List<T>,
    filter: StatusFilter,
    mutedIds: Set<String>,
    authorIdOf: (T) -> String,
    hasUnseen: (T) -> Boolean,
    hasItems: (T) -> Boolean
): List<T> = runs.filter { run ->
    val muted = authorIdOf(run) in mutedIds
    when (filter) {
        StatusFilter.All -> hasItems(run) && !muted
        StatusFilter.Unread -> hasItems(run) && !muted && hasUnseen(run)
        StatusFilter.Viewed -> hasItems(run) && !muted && !hasUnseen(run)
        StatusFilter.Muted -> muted
    }
}

internal fun formatClockMs(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) + 500L) / 1_000L
    return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}
