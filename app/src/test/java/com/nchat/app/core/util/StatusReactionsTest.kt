package com.nchat.app.core.util

import com.nchat.app.data.model.Reaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The status reaction set and the arithmetic behind the reaction capsule.
 *
 * The set is a decision the owner made, so it is pinned here: a tap sends the first, a long
 * press offers the rest, and nobody should be able to reorder or quietly drop one of them
 * without this test going red.
 */
class StatusReactionsTest {

    // ── the set and its labels ──────────────────────────────────────────────────────

    @Test
    fun theOfferedSetIsTheChosenSixInTheChosenOrder() {
        assertEquals(6, STATUS_REACTION_CHOICES.size)
        assertEquals("\u2764\uFE0F", STATUS_REACTION_CHOICES[0]) // ❤️ the tap default
        assertEquals("\uD83D\uDE02", STATUS_REACTION_CHOICES[1]) // 😂
        assertEquals("\uD83D\uDE2E", STATUS_REACTION_CHOICES[2]) // 😮
        assertEquals("\uD83D\uDE22", STATUS_REACTION_CHOICES[3]) // 😢
        assertEquals("\uD83D\uDE4F", STATUS_REACTION_CHOICES[4]) // 🙏
        assertEquals("\uD83D\uDC4D", STATUS_REACTION_CHOICES[5]) // 👍
    }

    @Test
    fun everyOfferedEmojiHasItsOwnSpokenName() {
        val names = STATUS_REACTION_CHOICES.map { statusReactionLabel(it) }
        assertEquals(names.distinct(), names) // no two options sound the same
        assertTrue(names.none { it == "Reaction" }) // and none falls through to the generic name
    }

    @Test
    fun anUnknownEmojiStillGetsSomethingSayable() {
        assertEquals("Reaction", statusReactionLabel("\uD83E\uDD16"))
    }

    // ── the capsule ─────────────────────────────────────────────────────────────────

    @Test
    fun noReactionsMeansNoCapsule() {
        assertNull(reactionCapsuleFor(emptyList()))
        assertNull(reactionCapsuleFor(listOf(Reaction(emoji = "", count = 2))))
        assertNull(reactionCapsuleFor(listOf(Reaction(emoji = "  ", count = 1))))
        assertNull(reactionCapsuleFor(listOf(Reaction(emoji = "\u2764\uFE0F", count = 0))))
    }

    @Test
    fun asingleReactionDrawsOneEmojiAndNoCountWorthShowing() {
        val capsule = reactionCapsuleFor(listOf(Reaction("\u2764\uFE0F", 1)))!!
        assertEquals(listOf("\u2764\uFE0F"), capsule.emoji)
        assertEquals(1, capsule.total)
        assertFalse(capsule.mineReaction)
    }

    @Test
    fun severalPeopleAndSeveralEmojiCollapseIntoOneCapsule() {
        val capsule = reactionCapsuleFor(
            listOf(
                Reaction("\u2764\uFE0F", 2, reactedByMe = true),
                Reaction("\uD83D\uDE02", 2)
            )
        )!!
        assertEquals(listOf("\u2764\uFE0F", "\uD83D\uDE02"), capsule.emoji)
        assertEquals(4, capsule.total)
        assertTrue(capsule.mineReaction)
    }

    @Test
    fun aRepeatedEmojiIsDrawnOnceButCountedFully() {
        val capsule = reactionCapsuleFor(
            listOf(Reaction("\u2764\uFE0F", 1), Reaction("\u2764\uFE0F", 3))
        )!!
        assertEquals(listOf("\u2764\uFE0F"), capsule.emoji)
        assertEquals(4, capsule.total)
    }

    @Test
    fun onlyThreeEmojiFitInsideABubble() {
        val capsule = reactionCapsuleFor(
            listOf(
                Reaction("\u2764\uFE0F", 1),
                Reaction("\uD83D\uDE02", 1),
                Reaction("\uD83D\uDE2E", 1),
                Reaction("\uD83D\uDC4D", 1)
            )
        )!!
        assertEquals(3, capsule.emoji.size)
        assertEquals(4, capsule.total) // the count still tells the whole truth
    }

    @Test
    fun theCapsuleKeepsArrivalOrder() {
        val capsule = reactionCapsuleFor(
            listOf(Reaction("\uD83D\uDC4D", 1), Reaction("\u2764\uFE0F", 1))
        )!!
        assertEquals(listOf("\uD83D\uDC4D", "\u2764\uFE0F"), capsule.emoji)
    }

    // ── what a screen reader says ──────────────────────────────────────────────────

    @Test
    fun oneReactionIsReadAsOne() {
        val capsule = reactionCapsuleFor(listOf(Reaction("\u2764\uFE0F", 1)))!!
        assertEquals("1 reaction: \u2764\uFE0F", reactionCapsuleLabel(capsule))
    }

    @Test
    fun severalReactionsAreReadWithTheirCount() {
        val capsule = reactionCapsuleFor(
            listOf(Reaction("\u2764\uFE0F", 2), Reaction("\uD83D\uDE02", 2))
        )!!
        assertEquals("4 reactions: \u2764\uFE0F \uD83D\uDE02", reactionCapsuleLabel(capsule))
    }
}
