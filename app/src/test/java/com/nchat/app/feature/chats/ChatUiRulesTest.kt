package com.nchat.app.feature.chats

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The decisions made with the owner on 2026-11-29, pinned so a later refactor cannot quietly
 * undo them:
 *
 * - a tap on a message opened the whole action menu; only a long press may,
 * - the chat header spent four icons on a title that was then cut to "NC…", so search lives in
 *   the ⋮ sheet,
 * - the Groups tab described its rows by head count instead of by what was last said and only
 *   refreshed the preview when `/groups` answered,
 * - Message / Call / Video were offered on the profile of somebody who is not a friend,
 * - a picked photo was sent before its sender had seen it.
 *
 * These are read from the sources rather than from a rendered screen: they are layout and
 * wiring rules, and a Compose test cannot be run on the JVM here.
 */
class ChatUiRulesTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "app/src/main/java/com/nchat/app/feature/chats/MessageBubble.kt").isFile }

    private fun source(path: String): String =
        File(root, "app/src/main/java/com/nchat/app/$path").readText()

    @Test
    fun aTapOnAMessageDoesNotOpenTheMenu() {
        val bubble = source("feature/chats/MessageBubble.kt")
        assertTrue(
            "a tap must do nothing outside selection mode",
            bubble.contains("onClick = if (selectionMode) onToggleSelect else {}")
        )
        assertFalse(
            "a tap must never open the action menu",
            bubble.contains("onClick = if (selectionMode) onToggleSelect else onLongPress")
        )
    }

    @Test
    fun searchIsInTheOverflowSheetAndNotInTheHeader() {
        val conversation = source("feature/chats/ConversationScreen.kt")
        val options = source("feature/chats/ChatSearchOverlay.kt")
        assertFalse(
            "the header has no separate search button any more",
            conversation.contains("HeaderAction(Icons.Rounded.Search")
        )
        assertTrue(
            "search is offered by the ⋮ sheet",
            options.contains("OptionRow(\"Search in chat\"")
        )
    }

    @Test
    fun theGroupsRowShowsTheLastMessageAndNotTheHeadCount() {
        val groups = source("feature/groups/GroupsScreen.kt")
        assertFalse(
            "the row must not say how many members there are",
            groups.contains("group.memberCount} members")
        )
        assertTrue(
            "the row shows the newest message, like a 1:1 chat",
            groups.contains("group.lastActivity.ifBlank { \"No messages yet\" }")
        )
    }

    @Test
    fun aGroupMessageUpdatesTheGroupsTabImmediately() {
        val repository = source("data/repository/RemoteChatRepository.kt")
        assertTrue(
            "an arriving group message moves the Groups row too",
            repository.contains("if (isGroupChat) bumpGroupPreview(chatId, message, unreadStep = 1)")
        )
        assertTrue(
            "reading a group clears its badge on the Groups tab as well",
            repository.contains("rows.map { if (it.id == chatId) it.copy(unreadCount = 0) else it }")
        )
    }

    @Test
    fun anUnfriendProfileOffersAFriendRequestNotCalls() {
        val profile = source("feature/profile/ProfileViewScreen.kt")
        assertTrue("the three actions are gated on friendship", profile.contains("if (isFriend) {"))
        assertTrue("a stranger is offered Add friend", profile.contains("\"Add friend\""))

        val gate = profile.indexOf("if (isFriend) {")
        val strangerBranch = profile.indexOf("} else if (id.isNotBlank()) {")
        val firstAction = profile.indexOf("ProfileAction(Icons.Rounded.ChatBubbleOutline")
        val lastAction = profile.indexOf("ProfileAction(Icons.Rounded.Videocam")
        assertTrue("the three actions sit inside the friend branch", gate in 0..<firstAction && firstAction < lastAction)
        assertTrue("and the stranger branch starts after them", lastAction < strangerBranch)
    }

    @Test
    fun aPickedPhotoIsPreviewedBeforeItIsSent() {
        val preview = source("feature/chats/MediaPreviewScreen.kt")
        val conversation = source("feature/chats/ConversationScreen.kt")
        assertTrue("there is a preview screen with a caption", preview.contains("Add a caption…"))
        assertTrue("and a view-once switch beside the file", preview.contains("View once"))
        assertTrue(
            "the picker queues the file instead of sending it",
            conversation.contains("preview = PendingMedia(uri = uri, kind = kind, allowViewOnce = !isGroupChat)")
        )
        assertFalse(
            "the attachment grid no longer arms view-once for a future pick",
            conversation.contains("onToggleViewOnce")
        )
    }
}
