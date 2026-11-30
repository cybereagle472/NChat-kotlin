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
 * and the five from 2026-11-30, which are about what the app says when something is not there:
 * a view-once photo could be screenshotted, a profile printed the account id as a handle, a
 * missing key stood in the chat as a red card, a groups timeout put a red bar over a list that
 * was fine, and a voice note the server no longer had answered with a toast on every tap.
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
            bubble.contains("onClick = { if (selectionMode) onToggleSelect() }")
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

    @Test
    fun viewOnceMediaCannotBeScreenshottedOrKept() {
        val viewer = source("feature/chats/Step5ChatUi.kt")
        assertTrue(
            "the activity window is flagged, not only the dialog (the dialog-only flag was bypassed)",
            viewer.contains("window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)")
        )
        assertTrue(
            "Recents is told not to keep a picture of the viewer",
            viewer.contains("setRecentsScreenshotEnabled(false)")
        )
        assertTrue(
            "a refused capture is answered on screen",
            viewer.contains("Screenshots are blocked here")
        )
        assertTrue(
            "the server copy is burned on open, and asked again if the first try fails",
            viewer.contains("if (onOpened().isFailure) {")
        )
        assertTrue(
            "the downloaded clip is deleted when the viewer closes",
            viewer.contains("runCatching { tempVideoFile?.delete() }")
        )
    }

    @Test
    fun aProfileNeverPrintsTheAccountIdAsAHandle() {
        val profile = source("feature/profile/ProfileViewScreen.kt")
        assertTrue("the @line is drawn only for a real handle", profile.contains("readableHandle(handle, id, name)?.let"))
        assertTrue("a UUID is refused", profile.contains("raw.matches(Regex("))
        val home = source("ui/HomeScreen.kt")
        assertFalse("a call row no longer makes a handle out of the id", home.contains("handle = \"@${'$'}{call.personId}\""))
        val conversation = source("feature/chats/ConversationScreen.kt")
        assertFalse(
            "the chat profile no longer makes a handle out of the title",
            conversation.contains("handle = chatTitle.lowercase().replace(\" \", \"\")")
        )
    }

    @Test
    fun aMissingKeyIsSaidQuietly() {
        val notice = source("feature/chats/LockedNotice.kt")
        val text = source("feature/chats/RestoreText.kt")
        assertTrue("the notice waits, the way WhatsApp does", text.contains("\"Waiting for this message\""))
        assertTrue("and reassures", text.contains("This may take a while."))
        assertFalse("it is not an error any more", text.contains("can't be shown on this phone"))
        assertFalse("and it is not red", notice.contains("danger"))
        assertTrue("it sits where a received message sits", notice.contains("Alignment.CenterStart"))
    }

    @Test
    fun aFailedRefreshDoesNotShoutAtTheChatList() {
        val chats = source("feature/chats/ChatsScreen.kt")
        assertFalse("no red banner over the list", chats.contains("SyncErrorBanner"))
        assertFalse("and no Retry button next to it", chats.contains("BannerAction(text = \"Retry\""))
        val repository = source("data/repository/RemoteChatRepository.kt")
        assertTrue(
            "the failed refresh is retried quietly instead",
            repository.contains("private fun scheduleQuietRetry(failed: Boolean)")
        )
    }

    @Test
    fun mediaTheServerNoLongerHasSaysSoOnTheBubble() {
        val bubble = source("feature/chats/MessageBubble.kt")
        val registry = source("feature/chats/MissingMedia.kt")
        assertTrue("a 404 is remembered once", registry.contains("fun mark(messageId: String)"))
        assertTrue("the bubble draws the sentence instead of a player", bubble.contains("if (MissingMedia.isGone(messageId)) {"))
        assertTrue("and says what to do about it", bubble.contains("Ask the sender to send it again."))
        assertFalse(
            "no toast for a clip the server no longer has",
            bubble.contains("NcToaster.show(\"Couldn't load this voice message")
        )
    }
}
