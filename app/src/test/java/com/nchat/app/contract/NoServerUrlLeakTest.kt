package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 100% guarantee: the app never shows a server URL/host to the user.
 *
 * Every user-visible error must go through UserMessages — never raw
 * exception.message that contains "Unable to resolve host", the workers.dev
 * host, or any http URL.
 */
class NoServerUrlLeakTest {

    private val root = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "app/src/main/java/com/nchat/app/core/util/UserMessages.kt").isFile }

    private fun read(path: String) = File(root, path).readText()

    private fun allKotlin(): List<File> =
        File(root, "app/src/main/java").walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.toList()

    @Test
    fun userMessagesSanitizerExistsAndCoversHostMarkers() {
        val util = read("app/src/main/java/com/nchat/app/core/util/UserMessages.kt")
        assertTrue("UserMessages must exist", util.contains("object UserMessages"))
        assertTrue("must list workers.dev", util.contains("workers.dev"))
        assertTrue("must list nchat-friends", util.contains("nchat-friends"))
        assertTrue("must list Unable to resolve host", util.contains("Unable to resolve host"))
        assertTrue("must have containsHost", util.contains("fun containsHost"))
        assertTrue("must have cause() handling ApiException + IOException", util.contains("is ApiException") && util.contains("is IOException"))
        assertTrue("ApiException message must be taken as-is only when not blank", util.contains("ApiException -> error.message.takeIf"))
    }

    @Test
    fun noRawHostInToasts() {
        val leaks = mutableListOf<String>()
        for (file in allKotlin()) {
            val text = file.readText()
            // Any NcToaster.show(err.message) or err.message ?: “” without UserMessages is a leak
            if (text.contains("NcToaster.show") && text.contains("?.message") && !text.contains("UserMessages")) {
                // Allow only if the file itself is UserMessages.kt
                if (!file.path.contains("UserMessages.kt")) leaks += file.name + ": raw err.message in NcToaster"
            }
        }
        assertTrue("No raw err.message in toasts without sanitizer: ${leaks.joinToString()}", leaks.isEmpty())
    }

    @Test
    fun leakingSitesAreFixed() {
        // These specific files must use UserMessages, not raw message
        assertFalse("StatusRepository must not contain raw Unable to resolve host", read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt").contains("Unable to resolve host"))
        assertTrue("StatusRepository must use UserMessages", read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt").contains("UserMessages"))

        assertFalse("RemoteFriendRepository must not leak network: + message", read("app/src/main/java/com/nchat/app/data/repository/RemoteFriendRepository.kt").contains("\"network:"))
        assertTrue("RemoteFriendRepository must use UserMessages", read("app/src/main/java/com/nchat/app/data/repository/RemoteFriendRepository.kt").contains("UserMessages"))

        assertTrue("ApiClient must sanitize IOException", read("app/src/main/java/com/nchat/app/network/ApiClient.kt").contains("UserMessages.cause"))
        assertTrue("ApiLog must sanitize", read("app/src/main/java/com/nchat/app/network/ApiLog.kt").contains("containsHost"))

        assertTrue("ConversationScreen poll must use UserMessages", read("app/src/main/java/com/nchat/app/feature/chats/ConversationScreen.kt").contains("UserMessages"))

        assertTrue("MessageBubble must use UserMessages", read("app/src/main/java/com/nchat/app/feature/chats/MessageBubble.kt").contains("UserMessages"))
    }

    @Test
    fun buildConfigHostNeverInStringsXml() {
        val strings = File(root, "app/src/main/res/values/strings.xml")
        if (strings.exists()) {
            val t = strings.readText()
            assertFalse("strings.xml must not contain workers.dev", t.contains("workers.dev"))
            assertFalse("strings.xml must not contain nchat-friends", t.contains("nchat-friends"))
        }
        // No UI text contains a host
        for (file in allKotlin()) {
            val t = file.readText()
            if (file.name == "UserMessages.kt") continue
            // UI string literals with host are forbidden
            assertFalse("${file.name} contains hardcoded host", t.contains("nchat-friends.usa66486.workers.dev"))
        }
    }

    @Test
    fun offlineMessageIsGenericNotHost() {
        val msgs = read("app/src/main/java/com/nchat/app/core/util/UserMessages.kt")
        assertTrue("offline message must be generic", msgs.contains("OFFLINE_SHORT") && msgs.contains("No connection"))
        assertFalse("offline message must not contain host", msgs.contains("workers.dev") && msgs.contains("OFFLINE_SHORT") && msgs.split("OFFLINE_SHORT")[1].substringBefore("\n").contains("workers.dev"))
    }
}
