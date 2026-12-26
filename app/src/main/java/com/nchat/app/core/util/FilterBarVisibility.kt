package com.nchat.app.core.util

/**
 * The Chats tab's All / Unread row, and when it steps out of the way.
 *
 * ## What was wrong with the previous rule
 *
 * The row used to be driven by the nested-scroll delta itself: a **downward** pull of 24 px hid
 * it, and **any** upward movement — one pixel — brought it straight back *and reset the pull*.
 * On a real thumb that is a bistable switch. A slow scroll always contains small reversals
 * (finger tremor, touch resampling, the two or three pixels of direction noise every drag has),
 * so either the sum never reaches 24 px and the row never hides at all, or it hides and is
 * revealed by the next jitter and hidden again by the next 24 px — twice inside the 160 ms
 * animation, which is what "flicker" was. Flings were excluded outright, so the gesture people
 * actually use — flick to scroll — did nothing. And the slide distance was a hardcoded 56 dp
 * while the row is laid out from its own padding and text, so at larger font scales the row was
 * taller than the distance it moved and a sliver stayed on screen.
 *
 * ## The rule now
 *
 * **Hysteresis, on net travel, with a dead band between the two thresholds.**
 *
 * * travel is measured in scroll-position units: negative is moving towards the top of the list,
 *   positive towards the bottom;
 * * while the row is visible, downward travel accumulates and hides it at [FILTER_BAR_HIDE_AFTER_PX];
 * * while it is hidden, only upward travel counts, and it comes back at [FILTER_BAR_SHOW_AFTER_PX];
 * * a reversal never wipes progress in the direction that is being measured — that was the old
 *   bug — so a scroll that jitters a little still reaches its threshold;
 * * at the very top it is always visible, because there is nothing above to look for and the row
 *   is the way back into the list;
 * * a new gesture starts from zero travel, so two small drags minutes apart cannot add up.
 *
 * ## Direction, confirmed rather than assumed
 *
 * The previous implementation read `available.y` from a `NestedScrollConnection` and assumed a
 * sign for it. Nothing in this repository pins that sign, and it cannot be checked without a
 * device, so this design does not depend on it at all: direction is taken from `LazyListState`'s
 * own position — `firstVisibleItemIndex` and `firstVisibleItemScrollOffset` — which increase as
 * the list scrolls towards later items. That is the same reading the conversation screen already
 * relies on (`atBottom = !listState.canScrollForward`, ConversationScreen.kt:607): "can scroll
 * forward" means items remain after the viewport, so a larger position is further down the list.
 *
 * Being position-based, it also counts flings for free — a fling moves the same two numbers every
 * frame — and it never reacts to content shifts (a new chat arriving at the top while the user is
 * not scrolling), because the screen only feeds it while `isScrollInProgress`.
 *
 * Nothing here is Compose: the transitions are pinned by plain JVM tests and the composable only
 * draws the answer.
 */

/**
 * A scroll position, as [androidx.compose.foundation.lazy.LazyListState] reports it.
 *
 * [index] counts items scrolled past; [offset] is how far into the first visible item the
 * viewport starts. Both grow as the list scrolls towards later items.
 */
data class ScrollAnchor(val index: Int = 0, val offset: Int = 0)

/**
 * Position units per whole item.
 *
 * A change of `index` has to weigh more than an offset inside one item: scrolling past a row is a
 * real movement even if it happened in one frame (a fling, or a jump to the top), while the offset
 * never exceeds one item's height. A thousand units per item keeps the two apart without needing
 * the row height here.
 */
const val SCROLL_ANCHOR_STRIDE = 1_000f

/** Net downward travel that hides the row. */
const val FILTER_BAR_HIDE_AFTER_PX = 64f

/**
 * Net upward travel that brings it back.
 *
 * Deliberately smaller than the hide threshold and on the other side of it: the gap between the
 * two is the dead band that stops a jitter from flipping the row. 24 px is about a third of a
 * thumb's deliberate movement, and it is roughly the old hide threshold, which was the one number
 * that felt right on a phone.
 */
const val FILTER_BAR_SHOW_AFTER_PX = 24f

/**
 * The row's visibility, and how far the current gesture has travelled towards flipping it.
 *
 * [travel] never spans both thresholds at once: while visible it is `0..HIDE`, while hidden it is
 * `-SHOW..0`.
 */
data class FilterBarState(
    /** The row is currently out of sight. */
    val hidden: Boolean = false,
    /** Net travel of the current gesture: negative towards the top, positive towards the bottom. */
    val travel: Float = 0f
)

/**
 * How far the list moved between two positions, in the units [FILTER_BAR_HIDE_AFTER_PX] is
 * measured in. Positive means it moved towards later items — the reader is scrolling down.
 */
fun scrollDeltaPx(from: ScrollAnchor, to: ScrollAnchor): Float =
    (to.index - from.index) * SCROLL_ANCHOR_STRIDE + (to.offset - from.offset)

/**
 * The state after the list moved by [deltaPx] (see [scrollDeltaPx]) and is now at [atTop].
 *
 * A zero delta changes nothing, so an idle list or a content shift costs nothing.
 */
fun filterBarAfterScroll(
    state: FilterBarState,
    deltaPx: Float,
    atTop: Boolean
): FilterBarState {
    // The top of the list always has its own control: there is nothing above to look for, and
    // this is also what stops the row being hidden by momentum at the end of a scroll to the top.
    if (atTop) return FilterBarState()
    if (deltaPx == 0f) return state
    return if (state.hidden) {
        // Going further down cannot reveal it; only upward travel counts, and it keeps counting.
        val travel = minOf(0f, state.travel) + minOf(0f, deltaPx)
        if (travel <= -FILTER_BAR_SHOW_AFTER_PX) FilterBarState() else FilterBarState(true, travel)
    } else {
        // Downward travel accumulates across jitters; upward movement cancels it but never
        // becomes credit for a later hide (hence the floor at zero).
        val travel = maxOf(0f, state.travel + deltaPx)
        if (travel >= FILTER_BAR_HIDE_AFTER_PX) FilterBarState(hidden = true, travel = 0f)
        else FilterBarState(hidden = false, travel = travel)
    }
}

/**
 * The finger (or the fling) has stopped.
 *
 * Travel belongs to one gesture: two short drags a minute apart must not add up to a hide. The
 * hidden flag is kept — that is the whole point of the row staying away until the reader asks
 * for it back.
 */
fun filterBarGestureEnded(state: FilterBarState): FilterBarState =
    if (state.travel == 0f) state else state.copy(travel = 0f)

/**
 * Brings the row back: a filter change, a new search, a return to the tab.
 *
 * Returns the same instance when the row is already fully visible, so a caller can assign it
 * without causing a recomposition for nothing.
 */
fun filterBarRevealed(state: FilterBarState): FilterBarState =
    if (!state.hidden && state.travel == 0f) state else FilterBarState()
