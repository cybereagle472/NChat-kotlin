package com.nchat.app.core.util

/**
 * When an open conversation offers its "jump to latest" button.
 *
 * The button used to appear the instant the list could scroll at all — `!canScrollForward` is
 * true after a single pixel — so a thumb resting on the screen put a floating circle over the
 * conversation, and it sat at a fixed 96 dp from the bottom, which is exactly where the reply
 * strip's cancel **X** lives once the keyboard is up.
 *
 * Two rules replace that, and both are stated here as plain Kotlin so they can be tested:
 *
 * 1. **Meaningfully away.** At least [SCROLL_TO_LATEST_MIN_ITEMS] rows must be out of sight
 *    below the last one on screen. Peeking one message back is not "lost"; four rows is roughly
 *    half a screen and is worth a shortcut.
 * 2. **After arrival.** The button is not offered until the conversation has parked itself where
 *    it was opened — at the bottom, or on the unread divider. Otherwise the first frame, which
 *    is drawn before that scroll happens, would flash a button that is about to be unnecessary.
 *
 * Where the button is drawn is not this file's business: the screen keeps it above the composer,
 * which carries the keyboard inset, so it can never reach the cancel control.
 */

/** Rows out of sight below the viewport before the shortcut is worth offering. */
const val SCROLL_TO_LATEST_MIN_ITEMS = 4

/**
 * True when the reader is far enough from the newest message to want the shortcut.
 *
 * [totalItems] and [lastVisibleIndex] come straight from `LazyListState.layoutInfo`; a last
 * visible index of -1 (nothing measured yet) is treated as "at the bottom", never as "far away".
 */
fun scrollToLatestVisible(
    totalItems: Int,
    lastVisibleIndex: Int,
    atBottom: Boolean,
    arrived: Boolean
): Boolean {
    if (!arrived || atBottom) return false
    if (totalItems <= 0 || lastVisibleIndex < 0) return false
    val itemsAfter = totalItems - 1 - lastVisibleIndex
    return itemsAfter >= SCROLL_TO_LATEST_MIN_ITEMS
}
