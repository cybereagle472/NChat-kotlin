package com.nchat.app.feature.chats

/**
 * What the app says about messages this phone has no key for, and the question asked once after
 * signing in. Apart from the screens, so that every sentence can be checked without a phone.
 *
 * The wording is the owner's decision of 2026-11-29, after a screenshot of the old notice: a
 * centred card that reported the count of unreadable messages in the middle of a chat read as an
 * error and made people feel the app was broken. It is not an error — a message that
 * arrives while the key is missing is a message that is still on its way — so it is now said the
 * way WhatsApp says it, in a small quiet bubble: "Waiting for this message. This may take a
 * while." The way to a backup is still offered, quietly, as a single small link.
 */
internal object RestoreText {

    /**
     * The two lines of the waiting bubble, WhatsApp's own words. One message per bubble since
     * 2026-11-30, so there is no count any more — a count was what turned several waiting messages
     * into one notice the owner did not want.
     */
    const val WAITING_TITLE = "Waiting for this message"

    /** The reassurance, short enough to fit one line of the same small size. */
    const val WAITING_BODY = "This may take a while."

    /**
     * Why, in words that are true of a new phone and of one the account came back to. Kept as a
     * tooltip-length line rather than a paragraph: it only appears in the notice's small print.
     */
    const val WAITING_WHY = "It was sent before you signed in on this phone."

    /** The button of the notice and of the question: it opens Settings ▸ Chat backup. */
    const val RESTORE = "Restore backup"

    const val ASK_TITLE = "Restore your messages?"

    const val ASK_BODY =
        "Some of your encrypted messages were sent before you signed in on this phone, so it cannot show them yet. " +
            "If you saved a backup, restore it now to read them here.\n\n" +
            "You can also do this later: Settings, then Chat backup."

    const val NOT_NOW = "Not now"
}
