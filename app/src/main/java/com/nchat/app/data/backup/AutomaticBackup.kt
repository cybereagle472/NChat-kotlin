package com.nchat.app.data.backup

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.BaseColumns
import android.provider.MediaStore
import android.system.Os
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nchat.app.data.ServiceLocator
import com.nchat.app.network.E2eeBackup
import com.nchat.app.network.SecurePrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Account-scoped daily backup. The prior good copy stays until the replacement is written and verified. */
class AutomaticBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val account = inputData.getString(KEY_ACCOUNT) ?: return@withContext Result.failure()
        try {
            ServiceLocator.init(applicationContext)
            if (!ServiceLocator.tokens.signedIn.value || ServiceLocator.tokens.userId != account) {
                return@withContext Result.success()
            }
            val secure = prefs(applicationContext)
            val passphrase = secure.getString(passphraseKey(account))
            if (passphrase == null) {
                if (secure.contains(passphraseKey(account))) {
                    secure.putString(lastErrorKey(account), "The saved passphrase is unavailable on this phone. Set up daily backup again.")
                }
                return@withContext Result.success()
            }
            if (!hasRequiredStoragePermission(applicationContext)) {
                prefs(applicationContext).putString(lastErrorKey(account), "Backup needs storage permission. Open Chat backup in Settings and grant it.")
                return@withContext Result.retry()
            }
            saveLatest(applicationContext, account, passphrase.toCharArray())
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            runCatching {
                prefs(applicationContext).putString(
                    lastErrorKey(account),
                    failure.message?.take(180) ?: "Automatic backup failed. It will be retried."
                )
            }
            Result.retry()
        }
    }

    companion object {
        const val KEY_ACCOUNT = "account_id"
        private const val PREFS = "nchat_auto_backup"
        private const val LAST_SUCCESS = "last_success:"
        private const val LAST_ERROR = "last_error:"
        private const val BACKUP_PREFIX = "nchat-backup-"
        private val accountLocks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

        fun passphraseKey(account: String) = "passphrase:$account"
        fun lastSuccessKey(account: String) = LAST_SUCCESS + account
        fun lastErrorKey(account: String) = LAST_ERROR + account
        fun prefs(context: Context) = SecurePrefs(context.applicationContext, PREFS)

        fun statusText(context: Context, account: String?): String? {
            if (account.isNullOrBlank()) return null
            val secure = prefs(context)
            val successAt = secure.getString(lastSuccessKey(account))?.toLongOrNull()
            val error = secure.getString(lastErrorKey(account))
            val success = successAt?.let {
                "Last successful backup: " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it))
            }
            return listOfNotNull(success, error?.takeIf { it.isNotBlank() }?.let { "Last backup issue: $it" })
                .joinToString("\n")
                .takeIf { it.isNotBlank() }
        }

        fun requiresLegacyStoragePermission(): Boolean = Build.VERSION.SDK_INT in 23..28

        fun hasRequiredStoragePermission(context: Context): Boolean =
            !requiresLegacyStoragePermission() || ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED

        /** Writes, fully reads back, then publishes one account-specific latest backup. */
        suspend fun saveLatest(context: Context, account: String, passphrase: CharArray): E2eeBackup.Written? {
            val mutex = accountLocks.computeIfAbsent(account) { Mutex() }
            return mutex.withLock {
                withContext(Dispatchers.IO) {
                    val accountHash = accountHash(account)
                    try {
                        ServiceLocator.init(context.applicationContext)
                        check(ServiceLocator.tokens.signedIn.value && ServiceLocator.tokens.userId == account) {
                            "Sign in to the account this backup belongs to"
                        }
                        check(hasRequiredStoragePermission(context)) { "NChat needs storage permission to save in Downloads on this Android version" }
                        prefs(context).putString(lastErrorKey(account), null)
                        val result = if (Build.VERSION.SDK_INT >= 29) {
                            saveMediaStore(context, account, accountHash, passphrase)
                        } else {
                            saveLegacyFile(context, account, accountHash, passphrase)
                        }
                        check(ServiceLocator.tokens.signedIn.value && ServiceLocator.tokens.userId == account) {
                            "The signed-in account changed while backup was running"
                        }
                        prefs(context).putString(lastSuccessKey(account), System.currentTimeMillis().toString())
                        result
                    } catch (failure: Exception) {
                        prefs(context).putString(lastErrorKey(account), failure.message?.take(180) ?: "Backup failed. Try again.")
                        throw failure
                    } finally {
                        passphrase.fill('\u0000')
                    }
                }
            }
        }

        private suspend fun saveMediaStore(
            context: Context,
            account: String,
            accountHash: String,
            passphrase: CharArray
        ): E2eeBackup.Written {
            val resolver = context.contentResolver
            val relative = "Download/NChat/Backups/$accountHash/"
            val pendingName = "$BACKUP_PREFIX$accountHash-${System.currentTimeMillis()}.pending"
            val pending = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, pendingName)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, relative)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }) ?: throw IllegalStateException("Android could not create the backup file")
            var published = false
            try {
                val backup = ServiceLocator.chatBackup
                val written = backup.save(pending, passphrase.copyOf())
                    ?: throw IllegalStateException("Encrypted chat history is not ready")
                check(written.messages > 0) { "There are no encrypted messages to back up" }
                backup.verify(pending, account, passphrase.copyOf())
                check(ServiceLocator.tokens.signedIn.value && ServiceLocator.tokens.userId == account) {
                    "The signed-in account changed while backup was running"
                }
                val name = "$BACKUP_PREFIX$accountHash-${System.currentTimeMillis()}.nchatbackup"
                check(resolver.update(pending, ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }, null, null) == 1) { "Android could not publish the completed backup" }
                published = true
                runCatching {
                    cleanupOldMediaStoreBackups(context, relative, accountHash, ContentUris.parseId(pending))
                    // Remove account-matched files left by the previous flat-folder implementation.
                    cleanupOldMediaStoreBackups(context, "Download/NChat/Backups/", accountHash, ContentUris.parseId(pending))
                    cleanupLegacyAccountFolder(context, account)
                }.onFailure {
                        prefs(context).putString(lastErrorKey(account), "Latest backup saved, but an older copy could not be removed. It will be retried.")
                    }
                return written
            } finally {
                if (!published) runCatching { resolver.delete(pending, null, null) }
            }
        }

        private fun cleanupOldMediaStoreBackups(context: Context, relative: String, hash: String, keepId: Long) {
            val resolver = context.contentResolver
            val cursor = resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(BaseColumns._ID, MediaStore.Downloads.DISPLAY_NAME),
                "${MediaStore.Downloads.RELATIVE_PATH} = ?",
                arrayOf(relative), null
            ) ?: throw IllegalStateException("Could not check for older backup copies")
            cursor.use {
                val idColumn = it.getColumnIndexOrThrow(BaseColumns._ID)
                val nameColumn = it.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                val oldUris = mutableListOf<Uri>()
                while (it.moveToNext()) {
                    val id = it.getLong(idColumn)
                    val name = it.getString(nameColumn).orEmpty()
                    if (id != keepId && name.startsWith("$BACKUP_PREFIX$hash-")) {
                        oldUris += ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                    }
                }
                oldUris.forEach { uri ->
                    if (resolver.delete(uri, null, null) != 1) throw IllegalStateException("Could not remove an older backup copy")
                }
            }
        }

        private fun cleanupLegacyAccountFolder(context: Context, account: String) {
            val resolver = context.contentResolver
            val oldRelative = "Download/NChat/Backups/$account/"
            val cursor = resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(BaseColumns._ID, MediaStore.Downloads.DISPLAY_NAME),
                "${MediaStore.Downloads.RELATIVE_PATH} = ?",
                arrayOf(oldRelative), null
            ) ?: throw IllegalStateException("Could not check the older account backup folder")
            cursor.use {
                val idColumn = it.getColumnIndexOrThrow(BaseColumns._ID)
                val nameColumn = it.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                val obsolete = mutableListOf<Uri>()
                while (it.moveToNext()) {
                    if (it.getString(nameColumn) == "nchat-backup.nchatbackup") {
                        obsolete += ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, it.getLong(idColumn))
                    }
                }
                obsolete.forEach { uri ->
                    if (resolver.delete(uri, null, null) != 1) throw IllegalStateException("Could not remove an older account backup")
                }
            }
        }

        private suspend fun saveLegacyFile(
            context: Context,
            account: String,
            hash: String,
            passphrase: CharArray
        ): E2eeBackup.Written {
            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val folder = File(downloads, "NChat/Backups/$hash")
            check((folder.isDirectory || folder.mkdirs()) && folder.isDirectory) { "Could not create Download/NChat/Backups" }
            val target = File(folder, "nchat-backup.nchatbackup")
            val temporary = File(folder, ".$BACKUP_PREFIX${System.currentTimeMillis()}.tmp")
            try {
                val backup = ServiceLocator.chatBackup
                val written = backup.save(temporary, passphrase.copyOf())
                    ?: throw IllegalStateException("Encrypted chat history is not ready")
                check(written.messages > 0) { "There are no encrypted messages to back up" }
                backup.verify(temporary, account, passphrase.copyOf())
                check(ServiceLocator.tokens.signedIn.value && ServiceLocator.tokens.userId == account) {
                    "The signed-in account changed while backup was running"
                }
                // Same-volume POSIX rename replaces the previous file atomically; a failed rename leaves it intact.
                Os.rename(temporary.absolutePath, target.absolutePath)
                return written
            } finally {
                temporary.delete()
            }
        }

        private fun accountHash(account: String): String = MessageDigest.getInstance("SHA-256")
            .digest(account.toByteArray(Charsets.UTF_8)).take(8).joinToString("") { "%02x".format(it) }

        fun enable(context: Context, account: String, passphrase: String) {
            val secure = prefs(context)
            check(secure.isEncrypted) { "Android Keystore is unavailable; the passphrase was not saved" }
            secure.putString(passphraseKey(account), passphrase)
            check(secure.getString(passphraseKey(account)) == passphrase) { "Could not securely save the backup passphrase" }
            val request = PeriodicWorkRequestBuilder<AutomaticBackupWorker>(24, TimeUnit.HOURS)
                .setInputData(androidx.work.workDataOf(KEY_ACCOUNT to account))
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "nchat-auto-backup-$account", ExistingPeriodicWorkPolicy.UPDATE, request
            )
            WorkManager.getInstance(context).enqueueUniqueWork(
                "nchat-initial-backup-$account",
                ExistingWorkPolicy.REPLACE,
                androidx.work.OneTimeWorkRequestBuilder<AutomaticBackupWorker>()
                    .setInputData(androidx.work.workDataOf(KEY_ACCOUNT to account)).build()
            )
        }

        fun cancel(context: Context, account: String?) {
            if (account != null) WorkManager.getInstance(context).cancelUniqueWork("nchat-auto-backup-$account")
        }
    }
}
