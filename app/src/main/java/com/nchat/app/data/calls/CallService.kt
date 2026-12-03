package com.nchat.app.data.calls

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.nchat.app.MainActivity
import com.nchat.app.R
import com.nchat.app.core.diagnostics.CallTrace
import com.nchat.app.core.util.CrashLog
import com.nchat.app.data.notifications.CallActionReceiver

/**
 * The app's claim on the microphone while a call is live — brought back, under one hard rule.
 *
 * **The rule: this service is only ever started once the line is already up, and never through
 * `startForegroundService()`.**
 *
 * The history matters here. 1.0.82 and 1.0.83 closed the app twice on a TECNO KD7 with
 * `RemoteServiceException: Context.startForegroundService() did not then call
 * Service.startForeground()`: the service was requested at the moment of the tap, before the media
 * engine existed, the platform laid a five-second obligation on it, and the obligation was broken.
 * 1.0.86 removed the service entirely and calling worked — which is the correct base to build on,
 * not a reason to never come back to the problem.
 *
 * So this version is deliberately narrow:
 *
 * 1. **[start] is called from one place** — the moment media connects (`CallRepository.startQualityWatch`
 *    lives in the same block). A call that never connects never has a service, so the failure mode
 *    that closed the app cannot even be reached.
 * 2. **It uses plain `startService()`**, which carries no five-second promise. If Android refuses a
 *    background start, that is a caught exception and a trace line: the call carries on, merely
 *    without the protection.
 * 3. **[claimForeground] tries the shapes this platform has accepted historically** (manifest type,
 *    no type, microphone) and a refusal is a log line. Nothing stops the service on refusal — a
 *    `stopSelf()` before a claim is itself the exception.
 * 4. **`START_NOT_STICKY`**: a service killed with the process is not resurrected with a null intent
 *    for a call that no longer exists.
 */
class CallService : Service() {

    /** True once a claim succeeded; the platform's obligation (if any) is then met. */
    private var foregroundClaimed = false

    override fun onCreate() {
        super.onCreate()
        CallTrace.step("call service created")
        foregroundClaimed = claimForeground()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "NChat call" }
        val video = intent?.getBooleanExtra(EXTRA_VIDEO, false) == true
        if (!foregroundClaimed) foregroundClaimed = claimForeground()
        if (foregroundClaimed) {
            // The upgrade: keeping the microphone grant alive while the app is in the background.
            // Failing it costs the type, never the call and never the process.
            val type = runCatching { foregroundType(video) }.getOrDefault(0)
            runCatching { startForegroundTyped(notification(title, video), type) }
                .onFailure { failure ->
                    CallTrace.step("call service type refused: ${failure.javaClass.simpleName}")
                    runCatching { startForegroundTyped(notification(title, video), 0) }
                }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        CallTrace.step("call service destroyed")
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    /**
     * Puts this service in the foreground in the first way this phone accepts.
     *
     * Three shapes, because the refusal seen in the field is not documented: the manifest-typed
     * call, an explicit "no type" call, and the two-argument call. The first that succeeds wins.
     */
    private fun claimForeground(): Boolean {
        val attempts = listOf<Pair<String, () -> Unit>>(
            "manifest type" to { startForeground(NOTIFICATION_ID, baseNotification()) },
            "no type" to { startForegroundTyped(baseNotification(), 0) },
            "microphone" to {
                startForegroundTyped(
                    baseNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            }
        )
        for ((label, attempt) in attempts) {
            val ok = runCatching { attempt() }.isSuccess
            CallTrace.step("call service claim ($label): ${if (ok) "ok" else "refused"}")
            if (ok) return true
        }
        CrashLog.noteText(
            "CallService",
            "None of the three foreground claims was accepted on this device.\n" +
                "android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) · " +
                "${Build.MANUFACTURER} ${Build.MODEL}"
        )
        return false
    }

    /** Only the types this phone can legally hold right now. */
    private fun foregroundType(video: Boolean): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var type = 0
        if (granted(android.Manifest.permission.RECORD_AUDIO)) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        if (video && granted(android.Manifest.permission.CAMERA)) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        return type
    }

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun startForegroundTyped(notification: Notification, type: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, type)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun baseNotification(): Notification = notification("NChat call", video = false)

    private fun notification(title: String, video: Boolean): Notification {
        ensureChannel()
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val end = PendingIntent.getBroadcast(
            this,
            1,
            Intent(this, CallActionReceiver::class.java).setAction(CallActionReceiver.ACTION_END),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setColor(0xFF7C3AED.toInt())
            .setContentTitle(if (video) "$title · video call" else "$title · voice call")
            .setContentText("Ongoing call")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .addAction(R.drawable.ic_stat_message, "End", end)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = ContextCompat.getSystemService(this, NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Ongoing calls", NotificationManager.IMPORTANCE_LOW).apply {
                description = "The line is open"
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
    }

    companion object {
        private const val CHANNEL = "call_active"
        const val NOTIFICATION_ID = 0x4E434143
        private const val EXTRA_TITLE = "call_title"
        private const val EXTRA_VIDEO = "call_video"

        /**
         * Asks for the call service — **only from the live phase of a call, only while the app is
         * visible, and never with `startForegroundService()`.**
         *
         * A refusal (Android's background-start limit) is caught and traced: the call continues
         * unprotected rather than being taken down by a contract nobody asked for.
         */
        fun start(context: Context, title: String, video: Boolean): Boolean {
            val mic = ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (!mic) {
                CallTrace.step("call service skipped: no microphone permission")
                return false
            }
            val intent = Intent(context, CallService::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_VIDEO, video)
            return runCatching { context.startService(intent) }
                .onSuccess { CallTrace.step("call service started (line is live)") }
                .onFailure { failure ->
                    CallTrace.step("call service refused: ${failure.javaClass.simpleName}")
                    CrashLog.note("CallService.start", failure)
                }
                .isSuccess
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, CallService::class.java)) }
        }
    }
}
