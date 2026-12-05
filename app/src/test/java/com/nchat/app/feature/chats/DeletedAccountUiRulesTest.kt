package com.nchat.app.feature.chats

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Source-level UI wiring checks; Compose itself is exercised on the emulator. */
class DeletedAccountUiRulesTest {
    private val root = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "app/src/main/java/com/nchat/app/feature/chats/ConversationScreen.kt").isFile }
    private fun source(path: String) = File(root, "app/src/main/java/com/nchat/app/$path").readText()

    @Test fun deletedPeerKeepsHistoryButNotComposerOrCalls() {
        val chat = source("feature/chats/ConversationScreen.kt")
        assertTrue(chat.contains("text = \"This account was deleted\""))
        assertTrue(chat.contains("if (peerDeleted) {\n                DeletedAccountBar()"))
        assertTrue(chat.contains("if (!peerDeleted) {\n            HeaderAction(Icons.Rounded.Videocam"))
        assertTrue(chat.contains("imageUrl = if (peerDeleted) null else chat?.avatarUrl"))
        assertTrue(chat.contains("showReactions = !peerDeleted"))
        assertTrue(chat.contains("ServiceLocator.api.user(chatId).profile?.let { checkedDeleted = it.deleted }"))
        assertTrue(chat.contains("Keep the last confirmed state on network or authorization errors"))
        assertTrue(source("data/repository/RemoteFriendRepository.kt").contains("deleted = deleted"))
    }

    @Test fun deletionCopyAndLocalEraseAreHonest() {
        val settings = source("feature/settings/SettingsPanes.kt")
        assertTrue(settings.contains("Other people keep their messages"))
        assertFalse(settings.contains("Your account, direct messages, and encryption keys will be erased"))
        val auth = source("data/repository/RemoteAuthRepository.kt")
        val delete = auth.substringAfter("override suspend fun deleteAccount(").substringBefore("override fun logOut(")
        assertTrue(delete.contains("onPhone?.left(LogOut.Erase)"))
        assertTrue(delete.contains("_session.value = null"))
    }

    @Test fun searchFailureAndLoadingAreNotCalledMissingAccounts() {
        val find = source("feature/discover/DiscoverScreen.kt")
        assertTrue(find.contains("query.isNotBlank() && searchLoading"))
        assertTrue(find.contains("query.isNotBlank() && searchError != null"))
        assertTrue(find.contains("No matching account found on NChat"))
    }
}
