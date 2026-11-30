package com.nchat.app.data.calls

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.nchat.app.MainActivity
import com.nchat.app.R
import com.nchat.app.data.notifications.CallActionReceiver

/**
 * The app's claim on the microphone and camera while a call is running.
 *
 * Without this, Android treats an app that holds the microphone in the background as a background
 * app: from Android 11 the "while in use" permission can be withdrawn the moment the screen goes
 * away, and from Android 12 the process itself is a candidate for being frozen or closed. That is
 * one honest way for a call to *"close itself"* — the phone did not crash, it decided a background
 * app had no business recording.
 *
 * So a call now runs in the foreground, with the two service types it actually uses
 * (`microphone`, and `camera` for a video call), the ongoing notification a call should have, and
 * an **End** action that hangs up without opening the app — the same contract as the ringing
 * notification's Decline.
 *
 * It is deliberately dumb: it owns no media, no state machine and no timers. [ServiceLocator] starts
 * it when a call becomes active and stops it when there is none, so it cannot outlive the call and
 * cannot disagree with it.
 */
class CallService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "NChat call" }
        val video = intent?.getBooleanExtra(EXTRA_VIDEO, false) == true
        runCatching {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (video) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
            } else {
                0
            }
            val notification = notification(title, video)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, type)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    private fun notification(title: String, video: Boolean): android.app.Notification {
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
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
        )
    }

    companion object {
        private const val CHANNEL = "call_active"
        private const val NOTIFICATION_ID = 0x4E434143
        private const val EXTRA_TITLE = "call_title"
        private const val EXTRA_VIDEO = "call_video"

        /** Starts (or refreshes) the foreground call. Best-effort: a refused start must not crash. */
        fun start(context: Context, title: String, video: Boolean) {
            val intent = Intent(context, CallService::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_VIDEO, video)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, CallService::class.java)) }
        }
    }
}
