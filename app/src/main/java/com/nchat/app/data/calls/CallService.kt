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
import com.nchat.app.core.util.AppLifecycle
import com.nchat.app.core.util.CrashLog
import com.nchat.app.data.notifications.CallActionReceiver

/**
 * The app's claim on the microphone and camera while a call is running.
 *
 * Without it, Android treats an app that holds the microphone in the background as a background
 * app: from Android 11 the "while in use" permission can be withdrawn the moment the screen goes
 * away, and from Android 12 the process itself is a candidate for being frozen or closed.
 *
 * **The contract, learned the hard way (1.0.82, TECNO KD7, Android 10).**
 * After `startForegroundService()`, the service has roughly five seconds to call
 * `startForeground()`. 1.0.82 wrapped the *typed* foreground call in a "don't crash" guard, the
 * phone refused the type, the guard swallowed it, and the required call never happened — so the
 * system did exactly what it promises and killed the app with
 * `RemoteServiceException: Context.startForegroundService() did not then call Service.startForeground()`.
 * A guard around something mandatory is not a guard, it is a delayed crash. The order here is now
 * the reverse of what it was:
 *
 * 1. **[start] never creates the obligation when it can avoid it.** While the app is visible the
 *    service is started with plain `startService()` — no five-second promise, so no way to break
 *    one — and the service promotes itself in [onCreate]. `startForegroundService()` is reserved for
 *    the one case that needs it: the answer arriving from a notification while NChat is hidden.
 * 2. **[claimForeground] tries all three claim shapes** (manifest type, explicit none, microphone)
 *    and remembers which was accepted; a refusal is a log line, never a stop.
 * 3. **[onStartCommand] upgrades** to `microphone` (plus `camera` for a video call) so the mic grant
 *    survives in the background, and retries the claim if `onCreate`'s was refused.
 * 4. The service is only ever requested when the microphone permission is actually held.
 */
class CallService : Service() {

    /** True once [onCreate]'s claim succeeded; the platform's obligation is then met. */
    private var foregroundClaimed = false

    override fun onCreate() {
        super.onCreate()
        CallTrace.step("call service created")
        /*
         * Before anything else can go wrong: put this service in the foreground.
         *
         * `claimForeground()` tries the three shapes this platform has accepted historically and
         * records which one worked. It never stops the service — a stop before the claim is itself
         * the `RemoteServiceException` that closed the app on 1.0.82 and 1.0.83.
         */
        foregroundClaimed = claimForeground()
        if (!foregroundClaimed) return
    }

    /**
     * Puts this service in the foreground in the first way this phone accepts.
     *
     * Three shapes, tried in order, because the refusal we have twice seen in the field is not
     * documented anywhere: the manifest-typed call (what most devices expect), the explicit
     * "no type" call, and the plain two-argument call. The first that succeeds is the one used.
     * **Nothing here stops the service on failure** — `stopSelf()` before a claim is precisely what
     * makes the platform raise `RemoteServiceException` on a service started with
     * `startForegroundService()`, so the old "tidy up" made the crash instead of avoiding it.
     */
    private fun claimForeground(): Boolean {
        val attempts = listOf<Pair<String, () -> Unit>>(
            "manifest type" to { startForeground(NOTIFICATION_ID, baseNotification()) },
            "no type" to { startForegroundWithType(baseNotification(), 0) },
            "microphone" to {
                startForegroundWithType(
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

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "NChat call" }
        val video = intent?.getBooleanExtra(EXTRA_VIDEO, false) == true
        // A claim refused during onCreate gets a second chance here; nothing depends on the type.
        if (!foregroundClaimed) foregroundClaimed = claimForeground()
        if (foregroundClaimed) {
            // The upgrade. Failing it costs the type, never the call and never the process.
            val type = runCatching { foregroundType(video) }.getOrDefault(0)
            runCatching { startForegroundWithType(notification(title, video), type) }
                .onFailure { failure ->
                    CallTrace.step("call service type refused: ${failure.javaClass.simpleName}")
                    runCatching { startForegroundWithType(notification(title, video), 0) }
                }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        CallTrace.step("call service destroyed")
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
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

    private fun startForegroundWithType(notification: Notification, type: Int) {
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
        private const val NOTIFICATION_ID = 0x4E434143
        private const val EXTRA_TITLE = "call_title"
        private const val EXTRA_VIDEO = "call_video"

        /**
         * Starts (or refreshes) the foreground call.
         *
         * Refuses to start at all without the microphone permission: a foreground service that
         * cannot legally hold the mic is a service Android will close, and asking for one is how
         * 1.0.82 ended up failing its own contract.
         */
        fun start(context: Context, title: String, video: Boolean) {
            val mic = ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (!mic) {
                CallTrace.step("call service skipped: no microphone permission")
                return
            }
            val intent = Intent(context, CallService::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_VIDEO, video)
            /*
             * Visible app → `startService`, which carries **no** five-second obligation and so
             * cannot produce the exception that closed this app twice. Hidden app (answering from a
             * notification) → `startForegroundService`, where the platform does impose it; the
             * service claims in onCreate and again in onStartCommand.
             */
            if (AppLifecycle.isVisible) {
                CallTrace.step("call service: startService (visible)")
                runCatching { context.startService(intent) }
                    .onFailure { CrashLog.note("CallService.start(visible)", it) }
            } else {
                CallTrace.step("call service: startForegroundService (hidden)")
                runCatching { ContextCompat.startForegroundService(context, intent) }
                    .onFailure { CrashLog.note("CallService.start(hidden)", it) }
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, CallService::class.java)) }
        }
    }
}
