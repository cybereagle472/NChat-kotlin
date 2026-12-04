package com.nchat.app.data.backup

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nchat.app.data.ServiceLocator
import com.nchat.app.network.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Daily, account-scoped backup. The temporary MediaStore entry is published only after a complete encrypted file exists. */
class AutomaticBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val expectedAccount = inputData.getString(KEY_ACCOUNT) ?: return@withContext Result.failure()
        runCatching {
            ServiceLocator.init(applicationContext)
            val tokens = ServiceLocator.tokens
            if (!tokens.signedIn.value || tokens.userId != expectedAccount) return@withContext Result.success()
            val prefs = prefs(applicationContext)
            val phrase = prefs.getString(passphraseKey(expectedAccount)) ?: return@withContext Result.success()
            if (Build.VERSION.SDK_INT < 29) return@withContext Result.retry()
            writeLatest(applicationContext, expectedAccount, phrase.toCharArray())
        }.fold({ Result.success() }, { Result.retry() })
    }

    private suspend fun writeLatest(context: Context, account: String, passphrase: CharArray) {
        val resolver = context.contentResolver
        val accountFolder = java.security.MessageDigest.getInstance("SHA-256")
            .digest(account.toByteArray(Charsets.UTF_8)).take(8).joinToString("") { "%02x".format(it) }
        val relative = "Download/NChat/Backups/$accountFolder/"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "nchat-backup-${System.currentTimeMillis()}.tmp")
            put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, relative)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val pending = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create backup file")
        try {
            val result = ServiceLocator.chatBackup.save(pending, passphrase)
                ?: throw IllegalStateException("Backup is not ready")
            if (result.messages == 0) throw IllegalStateException("There are no messages to back up")
            val completedName = "nchat-backup.nchatbackup"
            val published = resolver.update(pending, ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, completedName)
                put(MediaStore.Downloads.IS_PENDING, 0)
            }, null, null)
            if (published != 1) throw IllegalStateException("Could not publish backup")
            // Only remove older NChat backup entries for this exact account after the new file is published.
            val currentId = android.content.ContentUris.parseId(pending)
            resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(android.provider.BaseColumns._ID),
                "${MediaStore.Downloads.RELATIVE_PATH} = ?",
                arrayOf(relative), null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(android.provider.BaseColumns._ID)
                while (cursor.moveToNext()) {
                    val oldId = cursor.getLong(idCol)
                    if (oldId != currentId) resolver.delete(
                        android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, oldId), null, null
                    )
                }
            }
            prefs(context).putString(lastRunKey(account), System.currentTimeMillis().toString())
        } catch (t: Throwable) {
            runCatching { resolver.delete(pending, null, null) }
            throw t
        }
    }

    companion object {
        const val KEY_ACCOUNT = "account_id"
        private const val PREFS = "nchat_auto_backup"
        fun passphraseKey(account: String) = "passphrase:$account"
        fun lastRunKey(account: String) = "last_run:$account"
        fun prefs(context: Context) = SecurePrefs(context.applicationContext, PREFS)

        fun enable(context: Context, account: String, passphrase: String) {
            val secure = prefs(context)
            check(secure.isEncrypted) { "Android Keystore is unavailable; passphrase was not saved" }
            secure.putString(passphraseKey(account), passphrase)
            check(secure.getString(passphraseKey(account)) == passphrase) { "Could not securely save backup passphrase" }
            val request = PeriodicWorkRequestBuilder<AutomaticBackupWorker>(24, TimeUnit.HOURS)
                .setInputData(androidx.work.workDataOf(KEY_ACCOUNT to account))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "nchat-auto-backup-$account", ExistingPeriodicWorkPolicy.UPDATE, request
            )
            // Start the first backup without waiting for the first daily interval.
            WorkManager.getInstance(context).enqueue(
                androidx.work.OneTimeWorkRequestBuilder<AutomaticBackupWorker>()
                    .setInputData(androidx.work.workDataOf(KEY_ACCOUNT to account)).build()
            )
        }

        fun cancel(context: Context, account: String?) {
            if (account != null) WorkManager.getInstance(context).cancelUniqueWork("nchat-auto-backup-$account")
        }
    }
}
