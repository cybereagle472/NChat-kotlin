package com.nchat.app.feature.chats

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The owner's round of 2026-11-30, pinned so a later refactor cannot quietly undo it:
 *
 * - NChat rings with **its own** two ringtones and beeps with **its own** two message tones; the
 *   phone's default ringtone belongs to another app and must never be heard from this one,
 * - an opened chat makes two sounds: a pop when the other side's message arrives while you are
 *   reading, and a whoosh when your own message is **accepted by the server** — never on the tap,
 *   which used to announce messages that had not left. Neither plays while the chat is not in front,
 *   and opening a chat is silent (owner, 2026-12-03),
 * - the default chat background is the low-poly field he designed for nchat-friends, with a light
 *   and a dark dressing, and the three pictures he supplied are presets beside it.
 *
 * Read from the sources, not from a rendered screen: these are wiring and asset rules and the JVM
 * cannot run Compose.
 */
class ChatSoundAndBackdropTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "app/src/main/java/com/nchat/app/feature/chats/ConversationScreen.kt").isFile }

    private fun source(path: String): String = File(root, "app/src/main/java/com/nchat/app/$path").readText()

    private fun resource(path: String): File = File(root, "app/src/main/res/$path")

    @Test
    fun everyToneTheAppPlaysIsOneOfItsOwnFiles() {
        listOf(
            "raw/ringtone_1.mp3",
            "raw/ringtone_2.mp3",
            "raw/notification_1.mp3",
            "raw/notification_2.mp3",
            "raw/chat_incoming.mp3",
            "raw/chat_sent.mp3",
            // The three tones of a call being placed (owner's files, 2026-12-03).
            "raw/ringingcall.mp3",
            "raw/busyline.mp3",
            "raw/callingtone.mp3"
        ).forEach { name ->
            assertTrue("the tone $name must ship with the app", resource(name).isFile)
        }
    }

    @Test
    fun theCallChannelUsesOurRingtoneAndNotTheSystems() {
        val notifications = source("data/notifications/NcNotifications.kt")
        assertTrue(
            "the ringing channel is built from the chosen NChat tone",
            notifications.contains("sounds.uri(sounds.ringtone.value)")
        )
        assertFalse(
            "a call must never ring with the phone's default tone",
            notifications.contains("RingtoneManager.getDefaultUri")
        )
    }

    @Test
    fun changingAToneRebuildsTheChannelsThatCarryIt() {
        val notifications = source("data/notifications/NcNotifications.kt")
        assertTrue(
            "a channel sound cannot be changed in place, so the channels are rebuilt",
            notifications.contains("fun rebuildSoundChannels()")
        )
        val settings = source("feature/settings/SettingsPanes.kt")
        assertTrue(
            "picking a tone in Settings applies it to the notifications",
            settings.contains("ServiceLocator.notifications.rebuildSoundChannels()")
        )
    }

    @Test
    fun theIncomingCallRingsWithTheChosenToneAndStopsWhenAnswered() {
        val activity = source("feature/calls/IncomingCallActivity.kt")
        assertTrue(
            "the incoming call screen rings with the chosen tone",
            activity.contains("CallRingtone.start(this, ServiceLocator.sounds.ringtone.value)")
        )
        val accept = activity.indexOf("private fun acceptCall()")
        val stop = activity.indexOf("CallRingtone.stop()", accept)
        assertTrue("accepting stops the ringtone", stop > accept)
        assertTrue(
            "browsing away from the screen stops it too",
            activity.contains("override fun onStop() {\n        CallRingtone.stop()")
        )
    }

    @Test
    fun anOpenChatPopsOncePerArrivalAndOnceForYourOwnMessage() {
        val conversation = source("feature/chats/ConversationScreen.kt")
        assertTrue(
            "arrivals are still judged against what was already on screen",
            conversation.contains("identity(message) !in previous")
        )
        assertTrue(
            "the other side's message pops",
            conversation.contains("ChatSounds.incoming()")
        )
        assertFalse(
            "the whoosh no longer belongs to the tap",
            conversation.contains("ChatSounds.sent()\n                    viewModel.onSend()")
        )
        assertTrue(
            "it plays when the message is accepted: Sending → anything else",
            conversation.contains("previous[identity(message)] == DeliveryState.Sending")
        )
        assertTrue(
            "the identity is the client's own id, because the server's row id replaces the " +
                "local bubble's id at ack time — keyed by row id the accepted send was silent",
            conversation.contains("message.clientMessageId ?: message.id")
        )
        val repository = source("data/repository/RemoteChatRepository.kt")
        assertTrue(
            "the server's row carries the client id back, so the identity survives the swap",
            repository.contains("clientMessageId = clientMessageId,")
        )
        assertTrue(
            "history that was already there when the chat opened is silent, page by page",
            conversation.contains("val openedAt = remember(chatId)") &&
                conversation.contains("message.timestamp >= openedAt - CLOCK_GRACE_MS")
        )
        assertTrue(
            "nothing is played while the app is in the background",
            conversation.contains("if (lifecycleOwner.lifecycle.currentState != Lifecycle.State.RESUMED) return@LaunchedEffect")
        )
    }

    @Test
    fun theMenuOffersBothTonesAndASwitchForTheChatSounds() {
        val settings = source("feature/settings/SettingsPanes.kt")
        assertTrue(settings.contains("R.raw.ringtone_1 to \"Ring 1\""))
        assertTrue(settings.contains("R.raw.ringtone_2 to \"Ring 2\""))
        assertTrue(settings.contains("R.raw.notification_1 to \"Tone 1\""))
        assertTrue(settings.contains("R.raw.notification_2 to \"Tone 2\""))
        assertTrue(settings.contains("ChatSounds.setEnabled(on)"))
    }

    @Test
    fun theDefaultChatBackgroundIsTheMeshWithALightAndADarkDressing() {
        val store = source("data/local/WallpaperStore.kt")
        assertTrue(
            "the default is the low-poly field, not a flat gradient",
            store.contains("Default(\"default\", \"NChat\", emptyList(), emptyList(), WallpaperArt.LowPoly)")
        )
        val backdrop = source("feature/chats/ChatBackdrop.kt")
        assertTrue(backdrop.contains("private fun LowPolyMesh(dark: Boolean)"))
        // The mesh is the one from nchat-friends, not a look-alike: same seed, same grid, same
        // opacity band, and the fade that keeps the composer on clean background.
        assertTrue(backdrop.contains("Mulberry32(7)"))
        assertTrue(backdrop.contains("private const val COLS = 10"))
        assertTrue(backdrop.contains("private const val ROWS = 8"))
        assertTrue(backdrop.contains("0.07f + random.nextFloat() * 0.16f"))
        assertTrue(backdrop.contains("fadeFor(originY + facet.centroidY * meshScale, screenHeight)"))
        assertTrue("each picture preset gets a light and a dark base", store.contains("WallpaperArt.Birds"))
        assertTrue(store.contains("WallpaperArt.Blossom"))
        assertTrue(store.contains("WallpaperArt.Flowers"))
        listOf(
            "drawable-nodpi/chat_theme_birds.webp",
            "drawable-nodpi/chat_theme_blossom.webp",
            "drawable-nodpi/chat_theme_flowers.webp"
        ).forEach { name ->
            assertTrue("the wallpaper $name must ship with the app", resource(name).isFile)
        }
    }

    @Test
    fun theConversationDrawsTheBackdropBehindTheMessages() {
        val conversation = source("feature/chats/ConversationScreen.kt")
        assertTrue(conversation.contains("ChatBackdrop(wallpaper = wallpaper)"))
        assertFalse(
            "a flat gradient painted over the mesh would hide it",
            conversation.contains(".background(wallpaper.brush())")
        )
    }

    @Test
    fun theOwnerTonesAreNotAlsoDuplicatedInsideTheOtherScreens() {
        val settings = source("feature/settings/SettingsPanes.kt")
        assertTrue("the picker previews the real backdrop", settings.contains("ChatBackdrop(wallpaper = current)"))
        assertTrue("the tiles show the real backdrop", settings.contains("ChatBackdrop(wallpaper = wallpaper)"))
    }
}
