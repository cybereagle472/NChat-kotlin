package com.nchat.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The All / Unread row's hysteresis.
 *
 * The previous rule had no dead band: any upward pixel revealed the row *and* wiped the downward
 * progress, so on a real thumb — which jitters — it either never hid or flipped back and forth
 * inside the animation. These cases pin the properties that make it settle: a reversal inside the
 * band does nothing, progress is not lost to a jitter, and the two thresholds are on opposite
 * sides of the same travel value.
 */
class FilterBarVisibilityTest {

    private val visible = FilterBarState()
    private val hidden = FilterBarState(hidden = true)

    private fun assertNear(expected: Float, actual: Float, what: String = "") {
        assertTrue("$what expected≈$expected but was $actual", kotlin.math.abs(expected - actual) < 0.01f)
    }

    // ---------------------------------------------------------------- direction, from the list

    @Test
    fun scrollingTowardsLaterItemsIsPositiveTravel() {
        // Position grows as the list scrolls towards later items — the same reading the
        // conversation screen relies on (`atBottom = !canScrollForward`).
        assertTrue(scrollDeltaPx(ScrollAnchor(0, 0), ScrollAnchor(0, 40)) > 0f)
        assertTrue(scrollDeltaPx(ScrollAnchor(3, 10), ScrollAnchor(1, 10)) < 0f)
        // A whole item outweighs any offset inside one item.
        assertTrue(scrollDeltaPx(ScrollAnchor(2, 500), ScrollAnchor(3, 0)) > 0f)
    }

    @Test
    fun standingStillIsNoTravel() {
        assertNear(0f, scrollDeltaPx(ScrollAnchor(7, 120), ScrollAnchor(7, 120)), "standing still")
    }

    // ---------------------------------------------------------------- hiding

    @Test
    fun itStartsVisible() {
        assertFalse(visible.hidden)
        assertFalse(filterBarAfterScroll(visible, 0f, atTop = true).hidden)
    }

    @Test
    fun aSmallDownwardMoveDoesNotHideIt() {
        val after = filterBarAfterScroll(visible, 30f, atTop = false)
        assertFalse(after.hidden)
        assertNear(30f, after.travel, "the pull is remembered")
    }

    @Test
    fun aSustainedDownwardMoveHidesIt() {
        val after = filterBarAfterScroll(visible, FILTER_BAR_HIDE_AFTER_PX, atTop = false)
        assertTrue(after.hidden)
        assertNear(0f, after.travel, "travel resets when it acts")
    }

    @Test
    fun smallDownwardMovesAddUp() {
        var state = filterBarAfterScroll(visible, 30f, atTop = false)
        state = filterBarAfterScroll(state, 20f, atTop = false)
        assertFalse(state.hidden)
        assertNear(50f, state.travel)
        state = filterBarAfterScroll(state, 20f, atTop = false)
        assertTrue("70 px in three moves", state.hidden)
    }

    // ---------------------------------------------------------------- the dead band (the fix)

    @Test
    fun aJitterInTheMiddleOfAScrollDoesNotLoseProgress() {
        // Down 60, up 5 (a tremor), down 10: the old rule reset to 0 on the upward pixel and this
        // never hid. Net accounting reaches the threshold.
        var state = filterBarAfterScroll(visible, 60f, atTop = false)
        state = filterBarAfterScroll(state, -5f, atTop = false)
        assertFalse(state.hidden)
        assertNear(55f, state.travel, "an upward pixel only cancels its own five")
        state = filterBarAfterScroll(state, 10f, atTop = false)
        assertTrue(state.hidden)
    }

    @Test
    fun aTinyReverseDoesNotRevealAHiddenRow() {
        // The old rule revealed on any upward movement at all; 23 px of it must change nothing.
        var state = hidden
        state = filterBarAfterScroll(state, -1f, atTop = false)
        assertTrue(state.hidden)
        state = filterBarAfterScroll(state, -22f, atTop = false)
        assertTrue("23 px up is inside the dead band, still hidden", state.hidden)
        assertNear(-23f, state.travel, "and the travel is remembered for the next move")
    }

    @Test
    fun aDeliberateUpwardMoveRevealsIt() {
        var state = hidden
        state = filterBarAfterScroll(state, -20f, atTop = false)
        assertTrue(state.hidden)
        state = filterBarAfterScroll(state, -10f, atTop = false)
        assertFalse("30 px up is a request to see the controls", state.hidden)
    }

    @Test
    fun theTwoThresholdsAreOnOppositeSidesOfTheDeadBand() {
        assertTrue(
            "revealing must be easier than hiding, and the band must be real",
            FILTER_BAR_SHOW_AFTER_PX < FILTER_BAR_HIDE_AFTER_PX
        )
        assertTrue("a dead band of at least 16 px", FILTER_BAR_HIDE_AFTER_PX - FILTER_BAR_SHOW_AFTER_PX >= 16f)
    }

    // ---------------------------------------------------------------- while hidden

    @Test
    fun scrollingFurtherDownWhileHiddenKeepsItHidden() {
        val after = filterBarAfterScroll(hidden, 400f, atTop = false)
        assertTrue(after.hidden)
        assertNear(0f, after.travel, "downward movement is not credited towards a reveal")
    }

    @Test
    fun aFlingCountsOnceThePositionHasMoved() {
        // A fling moves the same two numbers as a drag, so it arrives here as ordinary travel.
        val after = filterBarAfterScroll(visible, scrollDeltaPx(ScrollAnchor(0, 0), ScrollAnchor(2, 0)), atTop = false)
        assertTrue(after.hidden)
    }

    // ---------------------------------------------------------------- the top

    @Test
    fun theTopOfTheListAlwaysHasTheRow() {
        assertEquals(FilterBarState(), filterBarAfterScroll(FilterBarState(travel = 50f), 40f, atTop = true))
        assertEquals(FilterBarState(), filterBarAfterScroll(hidden, 40f, atTop = true))
        assertEquals(FilterBarState(), filterBarAfterScroll(hidden, 0f, atTop = true))
    }

    @Test
    fun arrivingAtTheTopRevealsEvenWithoutMovement() {
        // The position becomes 0 because the list was flung there; delta may be large or zero and
        // the answer is the same — which is what stops a one-frame flicker at the boundary.
        assertEquals(FilterBarState(), filterBarAfterScroll(hidden, -500f, atTop = true))
        assertEquals(FilterBarState(), filterBarAfterScroll(FilterBarState(travel = 63f), 0f, atTop = true))
    }

    // ---------------------------------------------------------------- between gestures

    @Test
    fun aNewGestureStartsWithNoCredit() {
        val midScroll = FilterBarState(hidden = false, travel = 60f)
        assertEquals(FilterBarState(), filterBarGestureEnded(midScroll))
        // A hidden row stays hidden when the finger lifts.
        assertEquals(hidden, filterBarGestureEnded(hidden))
        // Nothing to do when there is nothing to reset: same instance, no recomposition.
        val clean = FilterBarState()
        assertTrue("identity is kept", clean === filterBarGestureEnded(clean))
    }

    @Test
    fun twoShortDragsDoNotAddUp() {
        val first = filterBarGestureEnded(filterBarAfterScroll(visible, 40f, atTop = false))
        val second = filterBarAfterScroll(first, 40f, atTop = false)
        assertFalse("80 px split across two gestures is still under the threshold", second.hidden)
    }

    // ---------------------------------------------------------------- filter and search

    @Test
    fun revealingResetsBothTheFlagAndTheTravel() {
        assertEquals(FilterBarState(), filterBarRevealed(hidden))
        assertEquals(FilterBarState(), filterBarRevealed(FilterBarState(travel = 12f)))
        val clean = FilterBarState()
        assertTrue("identity is kept when nothing changes", clean === filterBarRevealed(clean))
    }

    @Test
    fun aZeroDeltaChangesNothing() {
        assertEquals(hidden, filterBarAfterScroll(hidden, 0f, atTop = false))
        val mid = FilterBarState(travel = 20f)
        assertEquals(mid, filterBarAfterScroll(mid, 0f, atTop = false))
    }

    @Test
    fun hideThenRevealIsTheSameAsNeverHavingHidden() {
        var state = filterBarAfterScroll(visible, 80f, atTop = false)
        assertTrue(state.hidden)
        state = filterBarAfterScroll(state, -30f, atTop = false)
        assertFalse(state.hidden)
        assertEquals(FilterBarState(), filterBarGestureEnded(state))
    }
}
