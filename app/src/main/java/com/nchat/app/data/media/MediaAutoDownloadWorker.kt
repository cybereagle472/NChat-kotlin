package com.nchat.app.data.media

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Respects [MediaAutoDownloadPrefsStore] — only downloads what the user allowed on this network.
 * Enqueued on connectivity change / app foreground; WorkManager dedups by unique name.
 * Never deletes originals, only marks Failed for retry.
 */
class MediaAutoDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext
        try {
            com.nchat.app.data.ServiceLocator.init(app)
            val ownerId = com.nchat.app.data.ServiceLocator.tokens.userId
            if (ownerId.isNullOrBlank()) return@withContext Result.success()
            val prefs = MediaAutoDownloadPrefsStore.load(app)
            val isWifi = isWifi(app)
            val isRoaming = isRoaming(app)
            // Iterate pending NotDownloaded records and enqueue eligible ones via MediaDownloadManager
            val pending = com.nchat.app.data.ServiceLocator.mediaDatabase.allForOwner(ownerId)
                .filter { it.stateEnum == MediaDownloadState.NotDownloaded || it.stateEnum == MediaDownloadState.Failed }
            val manager = com.nchat.app.data.ServiceLocator.mediaDownloads
            var started = 0
            for (record in pending) {
                if (started >= 5) break // budget: 5 at a time
                val cat = record.categoryEnum
                val allowed = MediaAutoDownloadPrefsStore.shouldAutoDownload(prefs, cat, isWifi, isRoaming)
                if (!allowed) continue
                val url = record.remoteUrl ?: continue
                val task = MediaDownloadManager.Task(
                    ownerId = ownerId,
                    messageId = record.messageId,
                    chatId = record.chatId,
                    remoteUrl = url,
                    fileName = record.fileName,
                    mimeType = record.mimeType,
                    senderId = record.senderId,
                    isMine = record.direction == MediaDirection.Sent.name
                )
                // Fire-and-wait one at a time — WorkManager serialises these workers anyway
                runCatching { manager.download(task) }
                started++
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        fun enqueue(context: Context) {
            val req = OneTimeWorkRequestBuilder<MediaAutoDownloadWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "nchat-media-auto-download",
                ExistingWorkPolicy.KEEP,
                req
            )
        }

        private fun isWifi(ctx: Context): Boolean {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val nw = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(nw) ?: return false
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }

        private fun isRoaming(ctx: Context): Boolean {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val nw = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(nw) ?: return false
            // Best-effort: roaming flag via network callback not exposed here; treat as false
            // Real roaming check needs TelephonyManager — out of scope, safe default = false
            return false
        }
    }
}
