package com.nchat.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * When the Chats tab's All / Unread row steps out of the way.
 *
 * The rules under test are the ones a finger can notice: hiding takes a deliberate pull, coming
 * back is instant, the top of the list always has the row, and a jittery frame never makes it
 * flicker.
 */
class FilterBarVisibilityTest {

    private val visible = FilterBarState()
    private val hidden = FilterBarState(hidden = true)

    /** The JUnit on the desktop JVM has no float delta overload; this one is the same idea. */
    private fun assertNear(expected: Float, actual: Float, what: String = "") {
        if (abs(expected - actual) > 0.001f) {
            throw AssertionError("$what expected <$expected> but was <$actual>")
        }
    }

    @Test
    fun itStartsVisible() {
        assertFalse(visible.hidden)
        assertFalse(filterBarAfterScroll(visible, 0f, atTop = true).hidden)
    }

    @Test
    fun aSmallPullDownDoesNotHideIt() {
        val after = filterBarAfterScroll(visible, 8f, atTop = false)
        assertFalse(after.hidden)
        assertNear(8f, after.pulled, "the pull is remembered")
    }

    @Test
    fun aSustainedPullDownHidesIt() {
        val after = filterBarAfterScroll(visible, FILTER_BAR_HIDE_AFTER_PX, atTop = false)
        assertTrue(after.hidden)
        assertNear(0f, after.pulled, "the pull resets when it acts")
    }

    @Test
    fun theSmallPullIsCarriedToTheNextMove() {
        var state = filterBarAfterScroll(visible, 10f, atTop = false)
        state = filterBarAfterScroll(state, 10f, atTop = false)
        assertFalse(state.hidden)
        assertNear(20f, state.pulled, "the two moves add up")
        state = filterBarAfterScroll(state, 10f, atTop = false)
        assertTrue("three little moves add up", state.hidden)
    }

    @Test
    fun scrollingUpBringsItBackImmediately() {
        val after = filterBarAfterScroll(hidden, -1f, atTop = false)
        assertFalse("one pixel up is a request to see the controls", after.hidden)
    }

    @Test
    fun scrollingFurtherDownKeepsItHidden() {
        assertTrue(filterBarAfterScroll(hidden, 120f, atTop = false).hidden)
    }

    @Test
    fun theTopOfTheListAlwaysHasTheRow() {
        val pulled = FilterBarState(hidden = false, pulled = 20f)
        assertEquals(FilterBarState(), filterBarAfterScroll(pulled, 40f, atTop = true))
        assertEquals(FilterBarState(), filterBarAfterScroll(hidden, 40f, atTop = true))
    }

    @Test
    fun aFlungFrameThatMovesNowhereChangesNothing() {
        assertEquals(hidden, filterBarAfterScroll(hidden, 0f, atTop = false))
        val pulled = FilterBarState(hidden = false, pulled = 6f)
        assertEquals(pulled, filterBarAfterScroll(pulled, 0f, atTop = false))
    }

    @Test
    fun revealingResetsBothTheFlagAndThePull() {
        assertEquals(FilterBarState(), filterBarRevealed(hidden))
        assertEquals(FilterBarState(), filterBarRevealed(FilterBarState(pulled = 12f)))
        // Already visible and unpulled: the very same value comes back, so no recomposition.
        assertEquals(visible, filterBarRevealed(visible))
    }

    @Test
    fun hideThenRevealIsTheSameAsNeverHavingHidden() {
        var state = filterBarAfterScroll(visible, 60f, atTop = false)
        state = filterBarAfterScroll(state, -30f, atTop = false)
        assertEquals(FilterBarState(), state)
    }
}
