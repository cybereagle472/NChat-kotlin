package com.nchat.app.core.util

import com.nchat.app.data.model.StatusUpdate

/**
 * What an inbox bubble can honestly say about the status a message answers.
 *
 * The message itself only carries a reference (`status_ref`) and the kind (`status_type`) — the
 * status is never copied into the message row, because a status is private to the people it was
 * shared with and its media is sealed. So the preview is *resolved*: if this phone still holds
 * that update (it is inside its 24 hours and not deleted), the bubble can show the original
 * text, or a poster for a photo or video. If it does not, the bubble falls back to the plain
 * kind label it showed before — a reference that still opens the right update when it is there.
 *
 * Resolution is pure, so the rules are testable without a phone.
 */
data class StatusReplyPreview(
    val kind: Kind,
    /** The original status text, for a text status. Empty when unknown or expired. */
    val text: String = "",
    /**
     * Where a poster for a photo or video status can be found on this phone: the thumbnail when
     * the author's device sent one, otherwise the picture itself.
     */
    val posterUrl: String? = null,
    /** The media behind [posterUrl] is ciphertext and needs the per-status key to open. */
    val sealed: Boolean = false,
    /** Who posted the status — the owner the media store files its bytes under. */
    val ownerId: String = "",
    /** The update has aged out of its 24 hours: the reference stays, the content is gone. */
    val expired: Boolean = false,
    /**
     * The exact update is still on this phone and can be opened. False for one that was deleted,
     * aged out, or never arrived — the card then keeps its kept-here preview and says
     * "Status not available" instead of opening something else.
     */
    val available: Boolean = false,
    /** The content below came from the preview this phone kept, not from a live update. */
    val fromSnapshot: Boolean = false,
    /** A kept poster exists in the local preview store for this status. */
    val posterInStore: Boolean = false
) {
    enum class Kind { Unknown, Text, Photo, Video }

    /** True when there is something worth drawing beside the label. */
    val hasContent: Boolean
        get() = text.isNotBlank() || posterUrl != null || posterInStore
}

/**
 * What this phone keeps of a status that a message answers.
 *
 * A status is deleted after 24 hours and can be deleted sooner, and the reply that quoted it is
 * a message like any other: it stays. Keeping a *preview* — the words, or a thumbnail of the
 * picture — is what WhatsApp does, and it is the only way a quote card can go on meaning
 * something after the update is gone. Nothing here travels to the server: the snapshot is built
 * from what this phone already holds and is stored sealed, for this account alone.
 *
 * [type] is the server's own `text` / `image` / `video`, so a quote whose row has aged out still
 * knows what it was quoting.
 */
data class StatusSnapshot(
    val statusId: String,
    val text: String = "",
    val authorName: String = "",
    val type: String = "text",
    val hasPoster: Boolean = false,
    val savedAt: Long = 0L
)

/**
 * The snapshot worth keeping of a live update, or null when there is nothing to keep (an update
 * that has already aged out, or one with neither words nor a picture).
 */
fun statusSnapshotOf(
    status: StatusUpdate,
    nowMs: Long,
    hasPoster: Boolean
): StatusSnapshot? {
    if (status.expiresAt in 1..nowMs) return null
    val kind = statusKindOf(status.contentType)
    val text = if (kind == StatusReplyPreview.Kind.Text) statusPreviewText(status.caption) else ""
    if (text.isBlank() && !hasPoster) return null
    return StatusSnapshot(
        statusId = status.id,
        text = text,
        authorName = status.authorName,
        type = when (kind) {
            StatusReplyPreview.Kind.Photo -> "image"
            StatusReplyPreview.Kind.Video -> "video"
            else -> "text"
        },
        hasPoster = hasPoster,
        savedAt = nowMs
    )
}

/** Long statuses are cut for the bubble rather than shrunk to a single unreadable line. */
const val STATUS_REPLY_TEXT_LIMIT = 140

/**
 * Resolves the preview for a message that answered a status.
 *
 * [status] is the update found on this phone, or null when it is gone (expired, deleted, or the
 * message arrived from a device that never had it) — then the fallback label is all that is
 * left, exactly as before.
 */
fun statusReplyPreviewFor(
    status: StatusUpdate?,
    fallbackType: String?,
    nowMs: Long,
    snapshot: StatusSnapshot? = null
): StatusReplyPreview {
    val kind = statusKindOf(status?.contentType ?: snapshot?.type ?: fallbackType)
    /*
     * Nothing live: the reference still names an update, and this phone may have kept a preview
     * of it before it went. That preview is drawn — dimmed, and not clickable — so the card keeps
     * saying what was answered without ever claiming the update is still there.
     */
    if (status == null) {
        val kept = snapshot
        if (kept != null && (kept.text.isNotBlank() || kept.hasPoster)) {
            return StatusReplyPreview(
                kind = kind,
                text = kept.text,
                posterInStore = kept.hasPoster,
                ownerId = "",
                fromSnapshot = true
            )
        }
        return StatusReplyPreview(kind = kind)
    }
    val expired = status.expiresAt in 1..nowMs
    if (expired) {
        val kept = snapshot
        if (kept != null && (kept.text.isNotBlank() || kept.hasPoster)) {
            return StatusReplyPreview(
                kind = kind,
                text = kept.text,
                posterInStore = kept.hasPoster,
                ownerId = status.authorId,
                expired = true,
                fromSnapshot = true
            )
        }
        return StatusReplyPreview(kind = kind, ownerId = status.authorId, expired = true)
    }
    // Live, inside its 24 hours, and on this phone: the card opens the exact update.
    return when (kind) {
        StatusReplyPreview.Kind.Text -> StatusReplyPreview(
            kind = kind,
            text = statusPreviewText(status.caption),
            ownerId = status.authorId,
            available = true
        )
        StatusReplyPreview.Kind.Photo -> StatusReplyPreview(
            kind = kind,
            posterUrl = status.thumbnailUrl?.takeIf { it.isNotBlank() }
                ?: status.contentUrl?.takeIf { it.isNotBlank() },
            sealed = status.e2ee,
            ownerId = status.authorId,
            available = true
        )
        StatusReplyPreview.Kind.Video -> StatusReplyPreview(
            // A video has no poster of its own: only the thumbnail it was posted with, when
            // there is one. Pointing an image loader at an .mp4 would download the clip and
            // fail to decode it.
            kind = kind,
            posterUrl = status.thumbnailUrl?.takeIf { it.isNotBlank() },
            sealed = status.e2ee,
            ownerId = status.authorId,
            available = true
        )
        StatusReplyPreview.Kind.Unknown -> StatusReplyPreview(
            kind = kind,
            ownerId = status.authorId,
            available = true
        )
    }
}

/**
 * What a message's `status_type` should say, from whatever the status row calls itself.
 *
 * The server accepts only `text`, `image` and `video` — and a message that names anything else
 * is rejected outright — so the app normalises here rather than hoping every caller agrees.
 */
fun statusMessageTypeFor(contentType: String?): String = when (statusKindOf(contentType)) {
    StatusReplyPreview.Kind.Photo -> "image"
    StatusReplyPreview.Kind.Video -> "video"
    else -> "text"
}

/** The `status_type` values the server sends, mapped to something drawable. */
fun statusKindOf(type: String?): StatusReplyPreview.Kind = when (type?.trim()?.lowercase()) {
    "text" -> StatusReplyPreview.Kind.Text
    "image", "photo" -> StatusReplyPreview.Kind.Photo
    "video" -> StatusReplyPreview.Kind.Video
    else -> StatusReplyPreview.Kind.Unknown
}

/** The original text, trimmed, with an ellipsis when it is longer than the bubble allows. */
fun statusPreviewText(raw: String, limit: Int = STATUS_REPLY_TEXT_LIMIT): String {
    val trimmed = raw.trim()
    if (trimmed.length <= limit) return trimmed
    return trimmed.take(limit).trimEnd() + "…"
}
