package com.nchat.app.data.media

import android.content.Context
import com.nchat.app.core.util.CrashLog
import com.nchat.app.network.MediaFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Reliable download manager — dedup, progress, retry, atomic write into permanent store.
 *
 * Integrates MediaFiles (authenticated GET) with NChatMediaStore (permanent Private/Sent tree).
 * Background scheduler (WorkManager) calls enqueueDownload(); UI calls download() directly.
 */
class MediaDownloadManager(
    private val context: Context,
    private val store: NChatMediaStore,
    private val db: MediaMetadataDatabase
) {
    data class Task(
        val ownerId: String,
        val messageId: String,
        val chatId: String,
        val remoteUrl: String,
        val fileName: String?,
        val mimeType: String?,
        val senderId: String?,
        val isMine: Boolean
    )

    private val inFlight = ConcurrentHashMap<String, MutableStateFlow<Float>>()
    private val stateMap = ConcurrentHashMap<String, MediaDownloadState>()
    private val mutex = Mutex()

    fun stateOf(key: String): MediaDownloadState = stateMap[key] ?: MediaDownloadState.NotDownloaded
    fun progressOf(key: String): StateFlow<Float>? = inFlight[key]

    private fun keyOf(task: Task): String = task.messageId.ifBlank { task.remoteUrl }

    suspend fun download(task: Task, onProgress: ((Float) -> Unit)? = null): Result<File> = withContext(Dispatchers.IO) {
        val key = keyOf(task)
        // Dedup: if already downloading, return existing flow
        if (inFlight.containsKey(key)) {
            return@withContext Result.failure(IllegalStateException("Already downloading"))
        }
        val flow = MutableStateFlow(0f)
        inFlight[key] = flow
        stateMap[key] = MediaDownloadState.Downloading
        try {
            // Quick hit: already in permanent store
            store.existingLocal(task.ownerId, task.remoteUrl)?.let { f ->
                stateMap[key] = MediaDownloadState.Downloaded
                return@withContext Result.success(f)
            }
            // Fetch via authenticated MediaFiles (handles 401 refresh, range, retry internally)
            val tmpResult = MediaFiles.local(task.remoteUrl) { p ->
                flow.value = p
                onProgress?.invoke(p)
            }
            val tmpFile: File
            if (tmpResult.isFailure) {
                val err = tmpResult.exceptionOrNull()!!
                stateMap[key] = if (MediaFiles.isGone(err)) MediaDownloadState.MissingLocally else MediaDownloadState.Failed
                return@withContext Result.failure(err)
            } else {
                tmpFile = tmpResult.getOrThrow()
            }
            stateMap[key] = MediaDownloadState.Verifying
            // Move into permanent tree (copy, not move — legacy cache keeps its copy)
            val bytes = tmpFile.readBytes()
            val fileName = task.fileName ?: tmpFile.name.ifBlank { "file" }
            val mime = task.mimeType ?: "application/octet-stream"
            val record = store.store(
                ownerId = task.ownerId,
                messageId = task.messageId,
                chatId = task.chatId,
                remoteUrl = task.remoteUrl,
                bytes = bytes,
                fileName = fileName,
                mimeType = mime,
                senderId = task.senderId,
                isMine = task.isMine
            )
            // Validate
            val v = MediaIntegrityValidator.verifyRecord(record)
            if (v == MediaDownloadState.Corrupted) {
                stateMap[key] = MediaDownloadState.Corrupted
                return@withContext Result.failure(Exception("Integrity check failed"))
            }
            stateMap[key] = MediaDownloadState.Downloaded
            Result.success(File(record.localPath))
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Scope left composition (scroll away, nav, rotation) — not a bug, not a crash.
            // Don't log to CrashLog; keep as Paused so user can resume.
            stateMap[key] = MediaDownloadState.Paused
            throw e
        } catch (e: Exception) {
            CrashLog.note("MediaDownloadManager failed", e)
            stateMap[key] = MediaDownloadState.Failed
            Result.failure(e)
        } finally {
            inFlight.remove(key)
        }
    }

    fun cancel(key: String) {
        inFlight.remove(key)
        stateMap[key] = MediaDownloadState.Paused
    }

    fun markFailed(key: String) { stateMap[key] = MediaDownloadState.Failed }
    fun markWaiting(key: String) { stateMap[key] = MediaDownloadState.Waiting }
}
