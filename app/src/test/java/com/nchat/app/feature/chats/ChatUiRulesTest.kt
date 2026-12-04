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
        val strangerBranch = profile.indexOf("} else if (!deleted && id.isNotBlank()) {")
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
            viewer.contains("runCatching { tempMediaFile?.delete() }")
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
    fun mediaTheServerNoLongerHasIsAnsweredOnTheTap() {
        // Owner, 2026-11-30: "voice message bubble should not show that but a toast msg after
        // clicking on it" — and the same for a photo or a video.
        val bubble = source("feature/chats/MessageBubble.kt")
        val registry = source("feature/chats/MissingMedia.kt")
        assertTrue("a 404 is remembered once", registry.contains("fun mark(url: String?)"))
        assertTrue(
            "the sentence names the advice, not just the failure",
            registry.contains("const val GONE_TOAST = \"This media is no longer available — ask the sender to send it again.\"")
        )
        assertTrue("a voice tap answers with the toast", bubble.contains("NcToaster.show(MissingMedia.GONE_TOAST)"))
        assertTrue("and a photo or video tap does the same", bubble.contains("if (MissingMedia.isGone(message.mediaUrl)) NcToaster.show(MissingMedia.GONE_TOAST)"))
        assertFalse(
            "nothing is written on the bubble or the media tile any more",
            bubble.contains("Voice message no longer available") || bubble.contains("Photo no longer available")
        )
    }

    @Test
    fun aWaitingMessageIsItsOwnQuietBubble() {
        val timeline = source("feature/chats/ConversationTimeline.kt")
        val notice = source("feature/chats/LockedNotice.kt")
        val viewModel = source("feature/chats/ConversationViewModel.kt")
        assertFalse(
            "waiting messages are no longer merged into one row",
            timeline.contains("TimelineItem.Locked(messages.subList(index, end).toList())")
        )
        assertTrue("each one is its own row", timeline.contains("timeline += TimelineItem.Locked(listOf(message))"))
        assertTrue("the bubble carries the message's own time", notice.contains("TimeFormat.clock(timestamp)"))
        assertFalse("and no backup button inside the chat any more", notice.contains("RestoreText.RESTORE"))
        assertTrue(
            "the chat re-reads itself a few times so the real message can appear",
            viewModel.contains("WAITING_RETRY_PAUSES") && viewModel.contains("repository.retryLocked(chatId)")
        )
    }

    @Test
    fun theClockFollowsThePhoneAndTheTimezoneIsThePhonesOwn() {
        val time = source("core/util/TimeFormat.kt")
        assertTrue("the phone's 12/24-hour setting decides", time.contains("android.text.format.DateFormat.is24HourFormat(context)"))
        assertTrue("12-hour is written like WhatsApp writes it", time.contains("\"\$display:\${calendar.get(Calendar.MINUTE).pad()} \$suffix\""))
        val main = source("MainActivity.kt")
        assertTrue("read on start and on resume", main.contains("TimeFormat.followDeviceSetting(this)"))
        val iso = source("core/util/IsoTime.kt")
        assertTrue("every server timestamp shape is read", iso.contains("fun parse(value: String?): Long"))
        val repository = source("data/repository/RemoteChatRepository.kt")
        assertTrue("and only one parser is used", repository.contains("private fun isoMillis(value: String?): Long = IsoTime.parse(value)"))
    }
}
