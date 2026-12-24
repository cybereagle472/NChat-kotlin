package com.nchat.app.core.util

import com.nchat.app.data.model.Reaction

/**
 * The reactions the status viewer offers, and the two small pieces of arithmetic that both the
 * viewer and a message bubble need to draw them.
 *
 * Kept here — free of Compose and Android — because they are rules, not pixels: which emoji are
 * offered and in what order, how a message's reactions collapse into the single capsule a bubble
 * wears, and what TalkBack says when it reads either of them.
 */

/**
 * What a long press on the heart offers, in the order it is offered: a tap sends the first one.
 * Hearts first because that is the tap default, then the two reactions that carry most of a
 * status reply's meaning, then the quieter ones.
 */
val STATUS_REACTION_CHOICES: List<String> = listOf(
    "\u2764\uFE0F", // ❤️ heart
    "\uD83D\uDE02", // 😂 laughing
    "\uD83D\uDE2E", // 😮 surprised
    "\uD83D\uDE22", // 😢 crying
    "\uD83D\uDE4F", // 🙏 thank you
    "\uD83D\uDC4D"  // 👍 thumbs up
)

/**
 * What an emoji is called out loud. A screen reader should not have to pronounce a code point,
 * and "heart" is what somebody would say to describe the button to a friend.
 */
fun statusReactionLabel(emoji: String): String = when (emoji) {
    "\u2764\uFE0F" -> "Heart"
    "\uD83D\uDE02" -> "Laughing"
    "\uD83D\uDE2E" -> "Surprised"
    "\uD83D\uDE22" -> "Crying"
    "\uD83D\uDE4F" -> "Thank you"
    "\uD83D\uDC4D" -> "Thumbs up"
    else -> "Reaction"
}

/** The single capsule a bubble wears for its reactions. */
data class ReactionCapsule(
    /** Up to three distinct emoji, in the order they arrived. */
    val emoji: List<String>,
    /** Everybody's reactions together — what the count beside the emoji says. */
    val total: Int,
    /** At least one of them is this phone's, so the capsule is tinted. */
    val mineReaction: Boolean
)

/**
 * Collapses a message's reactions into the one capsule WhatsApp draws under a bubble, instead of
 * a row of separate chips: the emoji that are there, in arrival order, capped at [maxEmoji]
 * (three is what fits inside a bubble's width), and the total count of *all* reactions.
 *
 * An empty or blank list means no capsule at all — a bubble with no reactions must not grow a
 * spacer where one would be.
 */
fun reactionCapsuleFor(reactions: List<Reaction>, maxEmoji: Int = 3): ReactionCapsule? {
    val present = reactions.filter { it.emoji.isNotBlank() && it.count > 0 }
    if (present.isEmpty()) return null
    return ReactionCapsule(
        emoji = present.map { it.emoji.trim() }.distinct().take(maxEmoji.coerceAtLeast(1)),
        total = present.sumOf { it.count },
        mineReaction = present.any { it.reactedByMe }
    )
}

/**
 * What TalkBack reads for a capsule. Spoken as a sentence, with the count only when there is
 * more than one — "1 reaction: ❤️" and "4 reactions: ❤️ 😂 2" would both be wrong to read as
 * digits alone.
 */
fun reactionCapsuleLabel(capsule: ReactionCapsule): String {
    val emoji = capsule.emoji.joinToString(" ")
    return if (capsule.total <= 1) "1 reaction: $emoji"
    else "${capsule.total} reactions: $emoji"
}
