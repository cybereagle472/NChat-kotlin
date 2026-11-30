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
 * 1. **[onCreate] claims the foreground at once**, with an explicit type of *none*. That call does
 *    not depend on any permission, so the five-second promise is kept on every Android version,
 *    from every app state.
 * 2. **[onStartCommand] then tries to upgrade** to `microphone` (plus `camera` for a video call),
 *    which is what keeps the mic grant alive in the background. A refusal here is a downgrade, not
 *    a crash: the call already owns a foreground service, so it simply runs without the type.
 * 3. The service is only ever requested when the microphone permission is actually held, and a
 *    request is never left without its claim.
 */
class CallService : Service() {

    /** True once [onCreate]'s claim succeeded; the platform's obligation is then met. */
    private var foregroundClaimed = false

    override fun onCreate() {
        super.onCreate()
        CallTrace.step("call service created")
        /*
         * The obligation, met before anything else can go wrong.
         *
         * Type 0 — not the manifest's `microphone|camera` — on purpose: `startForeground` with the
         * manifest types needs the runtime permissions *at this instant*, and this call may arrive
         * a few milliseconds before the user's grant has settled (or from a call that was restored
         * after a process restart). "No type" needs nothing, so it cannot fail for that reason.
         */
        foregroundClaimed = runCatching {
            startForegroundWithType(baseNotification(), type = 0)
            true
        }.getOrElse { failure ->
            // Second attempt, no type argument at all: some vendor builds (and API < 29) only take
            // the two-argument form. If even this fails, the system will end the service — which is
            // survivable — but the app must not keep a promise it cannot keep, so it stops itself.
            runCatching {
                startForeground(NOTIFICATION_ID, baseNotification())
                true
            }.getOrElse { second ->
                CrashLog.note("CallService.onCreate", second)
                false
            }.also { if (!it) runCatching { stopSelf() } }
        }
        if (!foregroundClaimed) return
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "NChat call" }
        val video = intent?.getBooleanExtra(EXTRA_VIDEO, false) == true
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
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { CrashLog.note("CallService.start", it) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, CallService::class.java)) }
        }
    }
}
