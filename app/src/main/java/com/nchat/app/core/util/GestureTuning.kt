package com.nchat.app.core.util

import kotlin.math.abs

/**
 * How a horizontal gesture earns the right to move something.
 *
 * Both gestures in the app that travel sideways — a chat row revealing Archive / Unread and a
 * message travelling far enough to quote it — sit inside a vertically scrolling list. A
 * `drag`/`draggable` modifier claims the pointer as soon as it sees a few pixels of sideways
 * movement, which is why a fast flick down the list could archive a conversation: the finger
 * is never perfectly vertical.
 *
 * These functions are the decision, kept out of the composables so it can be tested without a
 * phone. The rule is the one Android's own list gestures use: nothing is claimed until the
 * movement has a clear direction, and an ambiguous drag belongs to the scroll.
 */

/** Which axis a drag has committed to, decided once and then never revisited. */
enum class DragAxis {
    /** Not enough movement yet, or movement that is still ambiguous. */
    Pending,

    /** The drag is sideways and dominant: the row (or bubble) may move. */
    Horizontal,

    /** The drag belongs to the list: let the vertical scroll have it. */
    Vertical
}

/**
 * Decides the axis of a drag from the total distance travelled since the finger went down.
 *
 * [horizontalSlop] is deliberately larger than the platform's touch slop: a sideways claim has
 * to be earned, while the vertical scroll can start as soon as it is vertical at all. The
 * [dominance] factor is the angle test — sideways movement must beat vertical movement by a
 * clear margin (1.45 ≈ 34° from the horizontal axis), so a diagonal drift is never enough.
 */
fun dragAxisAfterMove(
    dx: Float,
    dy: Float,
    horizontalSlop: Float,
    verticalSlop: Float,
    dominance: Float = 1.45f
): DragAxis {
    val sideways = abs(dx)
    val vertical = abs(dy)
    if (sideways >= horizontalSlop && sideways > vertical * dominance) return DragAxis.Horizontal
    if (vertical >= verticalSlop && vertical >= sideways) return DragAxis.Vertical
    return DragAxis.Pending
}

/** What a finished chat-row swipe asks for. */
enum class ChatRowSwipe { None, Archive, ToggleRead }

/**
 * The action for the offset a row was released at. Positive is towards the trailing edge
 * (Archive), negative towards the leading edge (Read / Unread) — the same directions the hints
 * behind the row already draw.
 */
fun chatRowSwipeOnRelease(offsetPx: Float, thresholdPx: Float): ChatRowSwipe = when {
    offsetPx >= thresholdPx -> ChatRowSwipe.Archive
    offsetPx <= -thresholdPx -> ChatRowSwipe.ToggleRead
    else -> ChatRowSwipe.None
}

/** The row's offset after a drag delta, clamped to the distance the row may travel. */
fun chatRowOffsetFor(currentPx: Float, deltaPx: Float, ceilingPx: Float): Float =
    (currentPx + deltaPx).coerceIn(-ceilingPx, ceilingPx)

/**
 * The direction a message travels to quote it: an incoming message moves right into the empty
 * space beside it, an outgoing one moves left. Swiping the other way does nothing, which is
 * what keeps the gesture from firing on every horizontal movement in the list.
 */
fun replySwipeSign(isMine: Boolean): Float = if (isMine) -1f else 1f

/** How far the bubble has been pulled towards quoting, as an offset in pixels. */
fun replySwipeOffset(dx: Float, isMine: Boolean, ceilingPx: Float): Float {
    val travel = dx * replySwipeSign(isMine)
    return (travel.coerceIn(0f, ceilingPx)) * replySwipeSign(isMine)
}

/**
 * Whether a released drag should quote the message: far enough in the message's own direction,
 * and still more sideways than vertical so a diagonal flick scrolls instead of replying.
 */
fun shouldQuoteOnRelease(
    dx: Float,
    dy: Float,
    isMine: Boolean,
    triggerPx: Float
): Boolean {
    val travel = dx * replySwipeSign(isMine)
    return travel >= triggerPx && abs(dy) < abs(travel) * 0.7f
}
