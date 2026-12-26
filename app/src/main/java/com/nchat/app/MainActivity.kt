package com.nchat.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.nchat.app.core.update.UpdateForeground
import com.nchat.app.core.util.CrashLog
import com.nchat.app.core.util.TimeFormat
import com.nchat.app.data.PendingOpen
import com.nchat.app.data.ServiceLocator
import com.nchat.app.data.notifications.NcNotifications
import com.nchat.app.ui.CrashReportScreen
import com.nchat.app.ui.NChatApp

class MainActivity : ComponentActivity() {

    /**
     * Android 13+ asks the user before an app may notify at all.
     *
     * Asked once on launch, with no explanation dialog of our own: the system prompt is the
     * explanation, and a refusal is respected silently (`NcNotifications.canPost`).
     */
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        /*
         * The launch screen, installed before anything else — the API requires it before
         * super.onCreate(), and on Android 12+ the system has already painted the window by then.
         *
         * There is deliberately no setKeepOnScreenCondition: the splash leaves when the app draws
         * its first frame, so nothing is delayed and no timer exists to leave behind. The theme
         * handed back at that moment is the application's own Theme.NChat (postSplashScreenTheme),
         * which is why nothing below this line changes: ServiceLocator, time format, background
         * sync, the notification permission, the chat target and the composition all run exactly
         * as they did before, just behind a branded window instead of a blank one.
         */
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Composition root: the backend address comes from BuildConfig (see nchat.properties),
        // so there is nothing to configure here at runtime.
        ServiceLocator.init(applicationContext)
        // 12-hour or 24-hour is the phone's answer, and every stamp in the app follows it — the
        // same rule WhatsApp uses. Read again on resume, so flipping the phone's switch shows up
        // the next time the app comes back rather than only after a restart.
        TimeFormat.followDeviceSetting(this)
        // Keeps messages arriving while the app is closed — see BackgroundSyncService.
        ServiceLocator.applyBackgroundSync()
        requestNotificationPermission()
        // A notification tap that cold-started the app carries the chat to open.
        readChatTarget(intent)
        setContent {
            val context = LocalContext.current
            // If the previous launch died, show why before anything else. Reading and
            // deleting one small text file cannot fail in a way that matters.
            var report by remember { mutableStateOf(CrashLog.read(context)) }
            /*
             * Put the report on the clipboard the moment it is shown.
             *
             * The owner has had to transcribe three crash reports by hand from a phone without a
             * cable. Copying it costs nothing and turns "please send me the report" into one paste.
             */
            LaunchedEffect(Unit) {
                report?.let { text ->
                    runCatching {
                        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(
                            android.content.ClipData.newPlainText("NChat crash report", text)
                        )
                    }
                }
            }
            val pending = report
            if (pending != null) {
                CrashReportScreen(
                    report = pending,
                    onDismiss = {
                        CrashLog.clear(context)
                        report = null
                    }
                )
            } else {
                NChatApp()
            }
        }
    }

    /**
     * The app was already running when the notification was tapped (`launchMode=singleTop`).
     *
     * Without this the tap would only bring the app forward and leave the user on whatever screen
     * they were on, which is the classic "notification does nothing" bug.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readChatTarget(intent)
    }

    private fun readChatTarget(intent: Intent?) {
        if (intent == null) return

        /*
         * A call alert. Opening the call screen from the shade is the whole point of the
         * notification, so the id goes to the repository, which checks the server before claiming
         * the screen (the call may have ended while the notification sat there).
         */
        intent.getStringExtra(NcNotifications.EXTRA_CALL_ID)?.let { callId ->
            val autoAnswer = intent.getBooleanExtra(NcNotifications.EXTRA_AUTO_ANSWER, false)
            ServiceLocator.pendingCallAutoAnswer.value = autoAnswer
            ServiceLocator.pendingCall.value = callId
            intent.removeExtra(NcNotifications.EXTRA_CALL_ID)
            intent.removeExtra(NcNotifications.EXTRA_AUTO_ANSWER)
        }

        /*
         * A tapped status notification: the exact update on the Status tab. The
         * repository holds the pending id; NChatApp turns it into the tab switch
         * and StatusScreen opens the update itself — same one-place handling as
         * the chat target above, cleared once honoured.
         */
        intent.getStringExtra(NcNotifications.EXTRA_STATUS_ID)?.let { statusId ->
            if (statusId.isNotBlank()) ServiceLocator.statusRepository.requestOpenStatus(statusId)
            intent.removeExtra(NcNotifications.EXTRA_STATUS_ID)
        }

        val chatId = intent.getStringExtra(NcNotifications.EXTRA_CHAT_ID) ?: return
        val title = intent.getStringExtra(NcNotifications.EXTRA_CHAT_TITLE).orEmpty()
        val messageId = intent.getStringExtra(NcNotifications.EXTRA_MESSAGE_ID)
        ServiceLocator.pendingOpen.value = PendingOpen(
            chatId = chatId,
            title = title.ifBlank { "Chat" },
            messageId = messageId?.takeIf { it.isNotBlank() }
        )
        // Consumed once: a later rotation must not re-open the same conversation.
        intent.removeExtra(NcNotifications.EXTRA_CHAT_ID)
        intent.removeExtra(NcNotifications.EXTRA_CHAT_TITLE)
        intent.removeExtra(NcNotifications.EXTRA_MESSAGE_ID)
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            runCatching { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

    /**
     * Coming back to the foreground is the moment realtime has to be *guaranteed*, not
     * eventually re-established: the phone may have switched networks, slept through a
     * timeout, or lost the socket while the screen was off. Waking it here (instead of
     * waiting for a backoff timer) is the difference between a WhatsApp-like app and one
     * where "it appears after a few seconds".
     */
    override fun onResume() {
        super.onResume()
        if (ServiceLocator.tokens.signedIn.value) {
            ServiceLocator.ensureRealtime()
            ServiceLocator.reportPresence()
        }
        // The update page looks for a release again, and carries on after "Install unknown apps".
        UpdateForeground.onResume()
        // 12-hour or 24-hour is the phone's answer, and every stamp follows it (see TimeFormat).
        TimeFormat.followDeviceSetting(this)
    }
}
