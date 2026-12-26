package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Block and Unfriend live in the chat's own three-dot menu, and nowhere else.
 *
 * They used to be the only items in the three-dot menu of a friend's profile screen — a box that
 * opened at the left edge of that screen, a navigation away from the conversation somebody was
 * actually in. They now sit at the end of the chat menu (Search, Media, Starred, Disappearing,
 * Encryption) and the profile screen keeps no second copy, so there is exactly one place to end
 * a relationship and it behaves exactly as it did.
 */
class ChatMenuActionsContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    private val menu = "app/src/main/java/com/nchat/app/feature/chats/ChatSearchOverlay.kt"
    private val chat = "app/src/main/java/com/nchat/app/feature/chats/ConversationScreen.kt"
    private val profile = "app/src/main/java/com/nchat/app/feature/profile/ProfileViewScreen.kt"

    @Test
    fun theChatMenuCarriesTheTwoActions() {
        val sheet = read(menu)
        assertTrue(sheet.contains("onUnfriend: (() -> Unit)? = null"))
        assertTrue(sheet.contains("onBlock: (() -> Unit)? = null"))
        assertTrue(sheet.contains("onUnblock: (() -> Unit)? = null"))
        assertTrue(sheet.contains("\"Unfriend\""))
        assertTrue(sheet.contains("\"Block user\""))
        assertTrue(sheet.contains("\"Unblock user\""))
        // …beside the options that were already there, not instead of them.
        assertTrue(sheet.contains("\"Search in chat\""))
        assertTrue(sheet.contains("\"Starred messages\""))
    }

    @Test
    fun theChatScreenCallsTheSameRepositoryAndSaysTheSameThing() {
        val screen = read(chat)
        assertTrue(screen.contains("ServiceLocator.friendRepository.unfriend(chatId)"))
        assertTrue(screen.contains("ServiceLocator.friendRepository.block("))
        assertTrue(screen.contains("ServiceLocator.friendRepository.unblock(chatId)"))
        assertTrue(screen.contains("\"\$chatTitle unfriended\""))
        assertTrue(screen.contains("\"\$chatTitle blocked\""))
        assertTrue(screen.contains("unblocked — your chat is back"))
        // A group has no 1:1 block, and a deleted account has nobody to block.
        assertTrue(screen.contains("onBlock = if (isGroupChat || peerDeleted || isBlocked) null else"))
        assertTrue(screen.contains("onUnfriend = if (isGroupChat) null else"))
    }

    @Test
    fun theProfileScreenKeepsNoSecondCopy() {
        val screen = read(profile)
        assertFalse("no dropdown of its own", screen.contains("DropdownMenuItem("))
        assertFalse("no menu state", screen.contains("menuOpen"))
        assertFalse("no three-dot button", screen.contains("Icons.Rounded.MoreVert"))
        assertFalse("and no duplicate repository call", screen.contains("friendRepository.unfriend("))
        assertFalse("and no duplicate repository call", screen.contains("friendRepository.block("))
        // The rest of the profile screen is untouched.
        assertTrue(screen.contains("Icons.Rounded.ArrowBack"))
        assertTrue(screen.contains("ProfileAction(Icons.Rounded.ChatBubbleOutline, \"Message\""))
    }
}
