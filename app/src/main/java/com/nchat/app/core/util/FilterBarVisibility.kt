package com.nchat.app.core.util

/**
 * The Chats tab's All / Unread row, and when it steps out of the way.
 *
 * The row used to be a fixed strip above the list: it took a band of every screen, forever, for
 * two options that are chosen rarely and changed never while scrolling. WhatsApp slides its
 * filter row away as you read down the list and brings it back the moment you scroll up.
 *
 * The rule is asymmetric on purpose — hiding is deliberate, coming back is instant:
 * * a sustained **downward** pull of [HIDE_AFTER_PX] hides it (a single jittery frame does not);
 * * any **upward** movement shows it again, because that is the gesture that means "I am looking
 *   for something above the list";
 * * at the very top it is always shown, so the list never starts with its own control missing.
 *
 * The state is a value, not a mutable object, so the transitions are pinned by a plain test and
 * the composable only draws the answer. Nothing here is Compose, and nothing here consumes the
 * gesture: the list scrolls exactly as it did before.
 */
data class FilterBarState(
    /** The row is currently out of sight. */
    val hidden: Boolean = false,
    /** How far the current pull has gone towards the next threshold. */
    val pulled: Float = 0f
)

/** A downward pull this long hides the row. */
const val FILTER_BAR_HIDE_AFTER_PX = 24f

/**
 * The state after the finger (or a fling) moved the list by [delta] pixels, where positive means
 * "the reader is moving further down the list".
 */
fun filterBarAfterScroll(
    state: FilterBarState,
    delta: Float,
    atTop: Boolean
): FilterBarState {
    // At the top there is nothing above to look for, and the row is the way back into the list.
    if (atTop) return FilterBarState(hidden = false, pulled = 0f)
    if (delta > 0f) {
        // Already out of the way: nothing to accumulate.
        if (state.hidden) return state
        val pulled = state.pulled + delta
        return if (pulled >= FILTER_BAR_HIDE_AFTER_PX) {
            FilterBarState(hidden = true, pulled = 0f)
        } else {
            FilterBarState(hidden = false, pulled = pulled)
        }
    }
    if (delta < 0f) {
        // Scrolling up is the request to see the controls again — immediately, no threshold.
        return FilterBarState(hidden = false, pulled = 0f)
    }
    return state
}

/** Brings the row back: a filter change, a jump to the top, a new search. */
fun filterBarRevealed(state: FilterBarState): FilterBarState =
    if (!state.hidden && state.pulled == 0f) state else FilterBarState()
