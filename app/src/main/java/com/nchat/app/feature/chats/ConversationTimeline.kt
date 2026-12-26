package com.nchat.app.feature.chats

import com.nchat.app.data.model.Message
import com.nchat.app.network.E2eeText

/**
 * A sealed message this phone has no key for — the kind that only a backup
 * brings back. It was sent before this phone had the keys it has now: the
 * phone is new to the account, the account was erased from it, or it was in
 * use on another phone in between.
 *
 * Not: content of a kind this build does not know, a file that is no longer
 * there, a deleted message. Those say what is the matter with them, message
 * by message, and a backup changes nothing about them.
 */
internal val Message.lockedHere: Boolean
    get() = unreadable && !deleted && text == E2eeText.CANNOT_SHOW

/** One row of a conversation as the screen lists it. */
internal sealed interface TimelineItem {
    val key: String

    data class Separator(val label: String) : TimelineItem {
        override val key: String = "sep-$label"
    }

    data class Bubble(val message: Message, val showSender: Boolean) : TimelineItem {
        override val key: String = message.id
    }

    /** "Resume here" marker inserted before the first message that was unread on open. */
    data object UnreadDivider : TimelineItem {
        override val key: String = "unread-divider"
    }

    /**
     * One message this phone cannot show yet (see [lockedHere]), drawn in its own place in the
     * thread. [messages] holds exactly one entry since 2026-11-30; it stays a list because the
     * notice is written for a count and the shape costs nothing.
     */
    data class Locked(val messages: List<Message>) : TimelineItem {
        override val key: String = "locked-${messages.last().id}"
    }
}

/**
 * [messages], oldest first, as the rows of the screen: a line where a day
 * begins ([dayLabel] names it), the marker before [firstUnreadId], and a
 * bubble for each message — a message this phone cannot show yet keeps its
 * own row and its own place, exactly as WhatsApp lists a message that is
 * still waiting for its key.
 *
 * Such a row stands under the day its message was sent. What follows it
 * says its own day if that is another one, and names its sender again.
 */
internal fun buildTimeline(
    messages: List<Message>,
    firstUnreadId: String? = null,
    dayLabel: (Long) -> String,
): List<TimelineItem> {
    val timeline = mutableListOf<TimelineItem>()
    var lastLabel: String? = null
    var previousAuthor: String? = null
    var dividerPlaced = false
    var index = 0
    while (index < messages.size) {
        val message = messages[index]
        // One row per message, waiting ones included. They used to be merged into a single notice
        // — "3 messages can't be shown" — and the owner asked on 2026-11-30 for WhatsApp's shape
        // instead: every message keeps its own place in the thread, wearing the same short
        // sentence, and turns into the real message by itself when the key arrives.
        val end = index + 1
        val label = dayLabel(message.timestamp)
        val newDay = label != lastLabel
        if (newDay) {
            timeline += TimelineItem.Separator(label)
            lastLabel = label
        }
        if (!dividerPlaced && firstUnreadId != null && (index until end).any { messages[it].id == firstUnreadId }) {
            timeline += TimelineItem.UnreadDivider
            dividerPlaced = true
        }
        if (message.lockedHere) {
            timeline += TimelineItem.Locked(listOf(message))
            // The next bubble starts a sender run of its own: a waiting message has no author to
            // group with.
            previousAuthor = null
        } else {
            // Avatar only on the first bubble of a sender run (or after a day separator).
            timeline += TimelineItem.Bubble(message, showSender = newDay || previousAuthor != message.authorId)
            previousAuthor = message.authorId
        }
        index = end
    }
    return timeline
}

/**
 * Where the message [messageId] is listed: its bubble, or the row that
 * stands for it together with others. -1 when it is not among the rows.
 */
internal fun List<TimelineItem>.indexOfMessage(messageId: String): Int = indexOfFirst { item ->
    when (item) {
        is TimelineItem.Bubble -> item.message.id == messageId
        is TimelineItem.Locked -> item.messages.any { it.id == messageId }
        else -> false
    }
}

/** History prepends and typing changes are not outgoing sends. */
internal fun shouldFollowConversation(
    previousNewestId: String?,
    newestId: String?,
    newestIsMine: Boolean,
    wasAtBottom: Boolean,
    newestAlreadyPresent: Boolean = false,
): Boolean = wasAtBottom || (
    previousNewestId != null && newestId != null &&
        previousNewestId != newestId && newestIsMine && !newestAlreadyPresent
    )

/** Per-build cache, keyed by local calendar day (not fixed 24-hour UTC buckets). */
internal fun cachedDayLabels(label: (Long) -> String): (Long) -> String {
    val calendar = java.util.Calendar.getInstance()
    val labels = HashMap<Triple<Int, Int, Int>, String>()
    return { timestamp ->
        calendar.timeInMillis = timestamp
        val key = Triple(
            calendar.get(java.util.Calendar.ERA),
            calendar.get(java.util.Calendar.YEAR),
            calendar.get(java.util.Calendar.DAY_OF_YEAR)
        )
        labels.getOrPut(key) { label(timestamp) }
    }
}
