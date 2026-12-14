package com.nchat.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nchat.app.core.designsystem.NChatTheme
import com.nchat.app.core.designsystem.NcToastHost
import com.nchat.app.core.designsystem.NcToaster
import com.nchat.app.core.navigation.HomeTab
import com.nchat.app.core.navigation.NcNavigator
import com.nchat.app.core.navigation.NcScreen
import com.nchat.app.data.ServiceLocator
import com.nchat.app.data.repository.DarkStyle
import com.nchat.app.data.repository.ThemeMode
import com.nchat.app.feature.auth.AuthScreen
import com.nchat.app.feature.auth.ProfileSetupScreen
import com.nchat.app.feature.auth.completeProfileSetup
import com.nchat.app.feature.chats.ConversationScreen
import com.nchat.app.feature.chats.RestoreText
import com.nchat.app.feature.update.StartupUpdateGate
import com.nchat.app.feature.settings.BackupPane
import com.nchat.app.feature.settings.SettingsScreen
import com.nchat.app.feature.chats.CallOverlay
import com.nchat.app.feature.chats.GroupCallInviteDialog
import com.nchat.app.feature.chats.GroupCallOverlay
import com.nchat.app.feature.chats.rememberCallPermissionGate
import com.nchat.app.feature.status.StatusMediaComposeScreen
import com.nchat.app.feature.status.StatusPreviewScreen
import com.nchat.app.feature.status.StatusTextComposeScreen
import kotlinx.coroutines.delay

/** Where the app is in the reference's launch flow. */
private enum class LaunchStage { Auth, ProfileSetup, Main }

@Composable
fun NChatApp() {
    val appearance by ServiceLocator.preferencesRepository.appearance.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val useDark = when (appearance.themeMode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    NChatTheme(darkTheme = useDark, amoled = appearance.darkStyle == DarkStyle.Amoled) {
        // A build with no backend address cannot sign in anywhere; say so instead of
        // failing every request. There is no in-app server switcher by design.
        if (!ServiceLocator.isServerConfigured) {
            MissingServerScreen()
            return@NChatTheme
        }

        val auth = ServiceLocator.authRepository
        val session by auth.session.collectAsStateWithLifecycle()
        val profileComplete by auth.profileComplete.collectAsStateWithLifecycle()
        // The session ended without the user asking: say why, then let the sign-in screen take
        // over. Either the backend refused our refresh token, or the account was signed in on
        // another phone — encrypted chats live on one phone at a time, the one that signed in last.
        val sessionLost by ServiceLocator.tokens.sessionLost.collectAsStateWithLifecycle()
        LaunchedEffect(sessionLost) {
            if (sessionLost) {
                NcToaster.show(
                    if (ServiceLocator.tokens.movedToAnotherPhone) {
                        "This account was signed in on another phone. Sign in here to use it on this phone again."
                    } else {
                        "Session expired — sign in again, nothing was deleted"
                    }
                )
                ServiceLocator.tokens.acknowledgeSessionLost()
            }
        }

        val stage = when {
            session == null -> LaunchStage.Auth
            !profileComplete -> LaunchStage.ProfileSetup
            else -> LaunchStage.Main
        }

        // Once signed in: open the realtime socket, pull the account from the backend, and
        // keep the presence heartbeat alive while the app is in the foreground.
        LaunchedEffect(session) {
            if (session == null) {
                ServiceLocator.disconnectRealtime()
                return@LaunchedEffect
            }
            ServiceLocator.connectRealtime()
            ServiceLocator.profileRepository.refresh()
            while (true) {
                ServiceLocator.reportPresence()
                delay(60_000)
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
        Crossfade(targetState = stage, animationSpec = tween(260), label = "launchStage") { current ->
            when (current) {
                LaunchStage.Auth -> AuthScreen()

                LaunchStage.ProfileSetup -> ProfileSetupScreen(
                    email = session.orEmpty(),
                    onComplete = { fullName, username, bio, photo ->
                        completeProfileSetup(
                            save = { ServiceLocator.profileRepository.completeSetup(fullName, username, bio, photo) },
                            markComplete = auth::completeProfile
                        )
                    }
                )

                LaunchStage.Main -> HomeRoot()
            }
        }

        // One host for the whole app: confirmations float above the tab bar.
        NcToastHost(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 104.dp)
        )
        }
    }
}

@Composable
private fun HomeRoot() {
    val navigator = remember { NcNavigator() }
    BackHandler(enabled = navigator.canPop) { navigator.pop() }

    /*
     * A notification tap asks for a conversation (`NcNotifications.openIntent` →
     * `MainActivity` → `ServiceLocator.pendingOpen`). One place handles both cases — a cold start
     * and an already-running app — and the request is cleared as soon as it is honoured, so
     * returning to the tab bar later does not jump back into that chat.
     */
    val pendingOpen by ServiceLocator.pendingOpen.collectAsStateWithLifecycle()
    LaunchedEffect(pendingOpen) {
        val target = pendingOpen ?: return@LaunchedEffect
        ServiceLocator.pendingOpen.value = null
        /*
         * Clear the badge *here*, not only inside the conversation.
         *
         * The conversation screen marks the chat read on open, but the list behind it was drawn
         * before that call landed, and the next refresh raced the server — which is why the
         * unread badge was still there after a back gesture. Marking read at the moment the tap
         * is honoured closes that window.
         */
        ServiceLocator.chatRepository.markRead(target.chatId)
        ServiceLocator.notifications.cancel(target.chatId)
        navigator.push(
            NcScreen.Conversation(
                chatId = target.chatId,
                title = target.title,
                focusMessageId = target.messageId
            )
        )
    }

    /*
     * A status notification tapped in the shade (`NcNotifications` → `MainActivity`
     * → `requestOpenStatus`): land on the Status tab. StatusScreen consumes the
     * pending id itself — it opens the exact update (or clears the request when
     * the status is gone) — so this effect only ever picks the tab, and picking
     * the tab for the chat-quote flow's own request is a harmless no-op.
     */
    val pendingStatusId by ServiceLocator.statusRepository.pendingOpenStatusId.collectAsStateWithLifecycle()
    LaunchedEffect(pendingStatusId) {
        if (pendingStatusId != null) navigator.selectTab(HomeTab.Status)
    }

    // A call alert tapped in the shade or answered from IncomingCallActivity: bring the call screen back.
    val pendingCall by ServiceLocator.pendingCall.collectAsStateWithLifecycle()
    val callGate = rememberCallPermissionGate()
    LaunchedEffect(pendingCall) {
        val callId = pendingCall ?: return@LaunchedEffect
        val autoAnswer = ServiceLocator.pendingCallAutoAnswer.value
        ServiceLocator.pendingCall.value = null
        ServiceLocator.pendingCallAutoAnswer.value = false
        ServiceLocator.notifications.cancelIncomingCall(callId)
        val opened = ServiceLocator.callRepository.openFromNotification(callId)
        if (!opened) {
            NcToaster.show("That call has ended")
        } else if (autoAnswer) {
            val active = ServiceLocator.callRepository.active.value
            if (active != null) {
                callGate(active.isVideo) { ServiceLocator.callRepository.answer() }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = navigator.current,
            transitionSpec = {
                // Going back: to the tab bar, and out of the backup page — which can be opened
                // from a conversation, and is only ever left backwards.
                if (targetState is NcScreen.Home || initialState is NcScreen.Backup) {
                    (slideInHorizontally(tween(280)) { -it / 5 } + fadeIn(tween(200))) togetherWith
                        (slideOutHorizontally(tween(280)) { it / 5 } + fadeOut(tween(180)))
                } else {
                    (slideInHorizontally(tween(280)) { it } + fadeIn(tween(200))) togetherWith
                        (slideOutHorizontally(tween(280)) { -it / 6 } + fadeOut(tween(180)))
                }
            },
            label = "screenTransition",
            modifier = Modifier.fillMaxSize()
        ) { screen ->
            when (screen) {
                is NcScreen.Home -> HomeScreen(
                    navigator = navigator,
                    onOpenChat = { chat ->
                        navigator.push(NcScreen.Conversation(chat.id, chat.title))
                    },
                    // A status reply opens that person's chat with the update quoted
                    // above the composer — the WhatsApp way to answer a status.
                    onReplyToStatus = { chat, quote ->
                        navigator.push(NcScreen.Conversation(chat.id, chat.title, statusQuote = quote))
                    },
                    onOpenSettings = { navigator.push(NcScreen.Settings) },
                    modifier = Modifier.fillMaxSize()
                )

                is NcScreen.Conversation -> ConversationScreen(
                    chatId = screen.chatId,
                    chatTitle = screen.title,
                    onBack = { navigator.pop() },
                    modifier = Modifier.fillMaxSize(),
                    autoCallVideo = screen.autoCallVideo,
                    focusMessageId = screen.focusMessageId,
                    statusQuote = screen.statusQuote,
                    // Tapping a status quote in a message: home with that update opened.
                    onOpenStatus = { statusId ->
                        ServiceLocator.statusRepository.requestOpenStatus(statusId)
                        navigator.selectTab(HomeTab.Status)
                    },
                    onOpenBackup = { navigator.push(NcScreen.Backup) }
                )

                is NcScreen.Settings -> SettingsScreen(
                    onBack = { navigator.pop() },
                    modifier = Modifier.fillMaxSize()
                )

                is NcScreen.Backup -> BackupPane(onBack = { navigator.pop() })

                // The status composer as its own screens: write, arrange, then look before
                // posting — never one mixed composer.
                is NcScreen.StatusTextCompose -> StatusTextComposeScreen(
                    onBack = { navigator.pop() },
                    onNext = { navigator.push(NcScreen.StatusPreview) }
                )

                is NcScreen.StatusMediaCompose -> StatusMediaComposeScreen(
                    onBack = { navigator.pop() },
                    onNext = { navigator.push(NcScreen.StatusPreview) }
                )

                is NcScreen.StatusPreview -> StatusPreviewScreen(
                    onBack = { navigator.pop() },
                    // Posting returns to the Status tab with its fresh list.
                    onPosted = { navigator.selectTab(HomeTab.Status) }
                )
            }
        }

        /*
         * "Restore your messages?" — asked once, of an account that signed in on a phone which
         * held nothing of it and has now met a message it has no key for (see `RestoreOffer`).
         * Without it such a user finds a notice in every chat and has to work out alone that a
         * backup is what brings the messages back. Either answer settles it.
         */
        val askRestore by ServiceLocator.restoreOffer.asking.collectAsStateWithLifecycle()
        if (askRestore) {
            AlertDialog(
                onDismissRequest = { ServiceLocator.restoreOffer.answered() },
                title = { Text(RestoreText.ASK_TITLE) },
                text = { Text(RestoreText.ASK_BODY) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            ServiceLocator.restoreOffer.answered()
                            navigator.push(NcScreen.Backup)
                        }
                    ) { Text(RestoreText.RESTORE) }
                },
                dismissButton = {
                    TextButton(onClick = { ServiceLocator.restoreOffer.answered() }) { Text(RestoreText.NOT_NOW) }
                }
            )
        }

        // A new build is announced once, on start-up — Settings used to be the only way to find out.
        StartupUpdateGate()

        /*
         * The call screen, above everything.
         *
         * It has to be here rather than inside a conversation: an incoming call must ring
         * whichever tab is open, and answering must not depend on which chat you happen to be
         * looking at. The state comes from `CallRepository`, which is driven by the worker
         * (`call:incoming` / `call:answered` / `call:ended`), so this overlay is the call.
         */
        val callRepository = ServiceLocator.callRepository
        val activeCall by callRepository.active.collectAsStateWithLifecycle()
        val localVideo by callRepository.localVideoTrack.collectAsStateWithLifecycle()
        val remoteVideo by callRepository.remoteVideoTrack.collectAsStateWithLifecycle()
        val callQuality by callRepository.quality.collectAsStateWithLifecycle()
        activeCall?.let { call ->
            CallOverlay(
                call = call,
                localTrack = localVideo,
                remoteTrack = remoteVideo,
                eglContext = callRepository.eglContext,
                // Answering needs the microphone/camera just as much as dialling does — the
                // peer connection opens them while it applies the caller's offer.
                onAnswer = { callGate(call.isVideo) { callRepository.answer() } },
                onDecline = { callRepository.decline() },
                onHangUp = { callRepository.hangUp() },
                onToggleMute = { callRepository.setMicMuted(!call.micMuted) },
                onToggleSpeaker = { callRepository.setSpeaker(!call.speakerOn) },
                onFlipCamera = { callRepository.flipCamera() },
                quality = callQuality
            )
        }

        // A group call lives in the same repository and is drawn once, for the same reason: it
        // must survive leaving the chat (you can read another conversation on the line).
        val groupInvite by callRepository.groupInvite.collectAsStateWithLifecycle()
        groupInvite?.let { invite ->
            GroupCallInviteDialog(
                invite = invite,
                onJoin = { callRepository.joinInvitedGroupCall() },
                onDismiss = { callRepository.dismissGroupInvite() }
            )
        }

        val groupCall by callRepository.groupCall.collectAsStateWithLifecycle()
        val groupLocalVideo by callRepository.groupLocalVideoTrack.collectAsStateWithLifecycle()
        groupCall?.let { call ->
            GroupCallOverlay(
                call = call,
                onHangUp = { callRepository.leaveGroupCall() },
                onToggleMic = { callRepository.toggleGroupMic() },
                onToggleSpeaker = {
                    // The mesh has one audio sink per peer but one route for the device; the
                    // repository owns the route so the 1:1 and group calls cannot disagree.
                    callRepository.setSpeaker(!call.speakerOn)
                },
                localTrack = groupLocalVideo,
                egl = callRepository.groupEglContext,
                onFlipCamera = { callRepository.flipGroupCamera() }
            )
        }
    }
}
