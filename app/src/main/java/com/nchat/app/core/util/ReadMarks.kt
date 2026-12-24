package com.nchat.app.core.util

/**
 * The unread badge, and what reading on this phone does to it.
 *
 * The badge is a number the server keeps. Reading is local and instantaneous, and the two do not
 * always arrive in that order: a list refresh that lands between the tap and `POST /messages/read`
 * brings the old number straight back — the "I read it, went back, still unread" report. A mark
 * is therefore kept here, and anything at or before it counts as read whatever the server says.
 *
 * The rule is a function so that the arithmetic — including the awkward case where a message
 * arrived *after* the read — is pinned by a test rather than by a comment.
 */
fun unreadAfterLocalRead(serverCount: Int, lastMessageAt: Long, readAt: Long?): Int {
    if (serverCount <= 0) return 0
    if (readAt == null) return serverCount
    // Something newer than the mark arrived after the chat was read: that is genuinely unread.
    return if (lastMessageAt <= readAt) 0 else serverCount
}
