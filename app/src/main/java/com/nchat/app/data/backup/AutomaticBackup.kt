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
import com.nchat.app.network.E2eeBackup
import com.nchat.app.network.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Daily, account-scoped backup. The temporary MediaStore entry is published only after a complete encrypted file exists. */
class AutomaticBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val expectedAccount = inputData.getString(KEY_ACCOUNT) ?: return@withContext Result.failure()
        try {
            ServiceLocator.init(applicationContext)
            val tokens = ServiceLocator.tokens
            if (!tokens.signedIn.value || tokens.userId != expectedAccount) return@withContext Result.success()
            val phrase = prefs(applicationContext).getString(passphraseKey(expectedAccount))
                ?: return@withContext Result.success()
            if (Build.VERSION.SDK_INT < 29) return@withContext Result.retry()
            saveLatest(applicationContext, expectedAccount, phrase.toCharArray())
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val KEY_ACCOUNT = "account_id"
        private const val PREFS = "nchat_auto_backup"
        fun passphraseKey(account: String) = "passphrase:$account"
        fun lastRunKey(account: String) = "last_run:$account"
        fun prefs(context: Context) = SecurePrefs(context.applicationContext, PREFS)

        /** Writes and atomically publishes this account's latest backup, preserving the prior copy on failure. */
        suspend fun saveLatest(context: Context, account: String, passphrase: CharArray): E2eeBackup.Written? {
            check(Build.VERSION.SDK_INT >= 29) { "Shared Downloads backup needs Android 10 or later" }
            val resolver = context.contentResolver
            val accountFolder = MessageDigest.getInstance("SHA-256")
                .digest(account.toByteArray(Charsets.UTF_8)).take(8).joinToString("") { "%02x".format(it) }
            val relative = "Download/NChat/Backups/"
            ServiceLocator.init(context.applicationContext)
            check(ServiceLocator.tokens.signedIn.value && ServiceLocator.tokens.userId == account) {
                "The signed-in account changed before backup started"
            }
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "nchat-backup-$accountFolder-${System.currentTimeMillis()}.tmp")
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, relative)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val pending = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create backup file")
            var published = false
            try {
                val result = ServiceLocator.chatBackup.save(pending, passphrase)
                    ?: throw IllegalStateException("Backup is not ready")
                if (result.messages == 0) throw IllegalStateException("There are no messages to back up")
                check(ServiceLocator.tokens.signedIn.value && ServiceLocator.tokens.userId == account) {
                    "The signed-in account changed while backup was being written"
                }
                val completedName = "nchat-backup-$accountFolder-${System.currentTimeMillis()}.nchatbackup"
                val count = resolver.update(pending, ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, completedName)
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }, null, null)
                check(count == 1) { "Could not publish backup" }
                published = true
                // New backup is complete and visible before older copies are removed.
                val currentId = android.content.ContentUris.parseId(pending)
                resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    arrayOf(android.provider.BaseColumns._ID, MediaStore.Downloads.DISPLAY_NAME),
                    "${MediaStore.Downloads.RELATIVE_PATH} = ?",
                    arrayOf(relative), null)?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(android.provider.BaseColumns._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                    while (cursor.moveToNext()) {
                        val oldId = cursor.getLong(idCol)
                        val oldName = cursor.getString(nameCol).orEmpty()
                        if (oldId != currentId && oldName.startsWith("nchat-backup-$accountFolder")) resolver.delete(
                            android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, oldId), null, null
                        )
                    }
                }
                prefs(context).putString(lastRunKey(account), System.currentTimeMillis().toString())
                return result
            } finally {
                if (!published) runCatching { resolver.delete(pending, null, null) }
                passphrase.fill('\u0000')
            }
        }

        fun enable(context: Context, account: String, passphrase: String) {
            check(Build.VERSION.SDK_INT >= 29) { "Automatic backup requires Android 10 or later" }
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
