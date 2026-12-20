package com.nchat.app.feature.status

import com.nchat.app.network.E2eeResourceKeys
import com.nchat.app.network.E2eeStatus
import com.nchat.app.network.MediaFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Reads status media for the viewer: what lands on the server for a new status
 * is ciphertext, so the bytes are fetched with the session and opened with the
 * per-status key before anything is shown. A status whose key this device does
 * not hold (an older, plaintext status) comes back exactly as it was sent.
 *
 * Opened results live in the short-lived `status` cache folder, which the app
 * sweeps once a file passes 24 hours — a status lives that long anyway — and
 * which also stays under a fixed 200 MB ceiling, least-recently-used first
 * (Phase B: a long viewing streak on a small phone can no longer grow it
 * without bound). Files younger than that survive restarts, so a status
 * already seen (or seeded by its author at post time) opens instantly and
 * with no network at all. [wipe] removes all of it the moment the account
 * signs out: 24-hour content never outlives its session.
 */
object StatusMediaStore {

    /** The ceiling for opened status media (Phase B): 200 MB, LRU eviction. */
    private const val MAX_CACHE_BYTES = 200L * 1024 * 1024
    private const val META_SUFFIX = ".meta"
    private val fileLock = Any()

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val parent = target.parentFile ?: run { target.writeBytes(bytes); return }
        if (!parent.exists()) parent.mkdirs()
        val temp = File(parent, "${target.name}.${System.nanoTime()}.tmp")
        try {
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) {
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    throw java.io.IOException("Could not move cached status file into place")
                }
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    /** Updates lastModified on both the data file and its completion marker. */
    fun touch(file: File) {
        val now = System.currentTimeMillis()
        runCatching { file.setLastModified(System.currentTimeMillis()) }
        val meta = File(file.path + META_SUFFIX)
        if (meta.isFile) runCatching { meta.setLastModified(now) }
    }

    /**
     * Keeps the author's own copy at [rawUrl] the moment the upload is confirmed:
     * the viewer finds it here first, so opening your own photo, thumbnail or
     * video is instant and works with no network — WhatsApp's behaviour.
     */
    suspend fun seed(context: android.content.Context, rawUrl: String, bytes: ByteArray) =
        withContext(Dispatchers.IO) {
            if (rawUrl.isBlank() || bytes.isEmpty()) return@withContext
            synchronized(fileLock) {
                runCatching {
                    val file = cacheFile(context, resolveStatusMediaUrl(rawUrl))
                    writeAtomically(file, bytes)
                    markComplete(file, bytes.size.toLong())
                }
                trimToBudget(context)
            }
        }

    /** File-backed counterpart of [seed] that copies straight on disk without heap buffering. */
    suspend fun seedFile(context: android.content.Context, rawUrl: String, source: File) =
        withContext(Dispatchers.IO) {
            if (rawUrl.isBlank() || !source.isFile || source.length() <= 0L) return@withContext
            val total = source.length()
            synchronized(fileLock) {
                runCatching {
                    val target = cacheFile(context, resolveStatusMediaUrl(rawUrl))
                    val parent = target.parentFile ?: return@runCatching
                    if (!parent.exists()) parent.mkdirs()
                    val temp = File(parent, "${target.name}.${System.nanoTime()}.tmp")
                    try {
                        source.inputStream().use { input ->
                            temp.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
                        }
                        if (!temp.renameTo(target)) {
                            if (target.exists()) target.delete()
                            if (!temp.renameTo(target)) {
                                throw java.io.IOException("Could not move cached status file into place")
                            }
                        }
                        markComplete(target, total)
                    } finally {
                        if (temp.exists()) temp.delete()
                    }
                }
                trimToBudget(context)
            }
        }

    /** The local plaintext copy for [rawUrl] — where the streaming player reads and grows. */
    fun localFile(context: android.content.Context, rawUrl: String): File =
        cacheFile(context, resolveStatusMediaUrl(rawUrl))

    /**
     * The plaintext length of a completed local copy (Phase D): written the
     * moment a file is whole — by a seed, a full open, or the streaming
     * source finishing its download — so the player can serve it without
     * ever touching the network again.
     */
    fun markComplete(file: File, totalBytes: Long) {
        synchronized(fileLock) {
            if (totalBytes <= 0L || !file.isFile || file.length() < totalBytes) return
            runCatching { writeAtomically(File(file.path + ".meta"), totalBytes.toString().toByteArray(Charsets.UTF_8)) }
        }
    }

    /** The recorded total of a completed copy, or null while it is partial/unknown. */
    fun completedBytes(file: File): Long? = synchronized(fileLock) {
        runCatching {
            File(file.path + ".meta").takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull()
        }.getOrNull()
    }

    /** Drops the local copy and its completion marker when a status is deleted. */
    suspend fun evict(context: android.content.Context, rawUrl: String?) =
        withContext(Dispatchers.IO) {
            if (rawUrl.isNullOrBlank()) return@withContext
            synchronized(fileLock) {
                val file = cacheFile(context, resolveStatusMediaUrl(rawUrl))
                listOf(File(file.path + ".meta"), file).forEach { cached ->
                    if (cached.exists() && !cached.delete()) {
                        throw java.io.IOException("Could not remove a deleted status cache entry")
                    }
                }
            }
        }

    /**
     * The bytes at [url] for [statusId] — decrypted when this device holds the
     * status key, as-is otherwise — disk-cached so a second look is instant.
     */
    suspend fun bytes(
        context: android.content.Context,
        rawUrl: String,
        statusId: String,
        ownerId: String
    ): ByteArray = withContext(Dispatchers.IO) {
        val url = resolveStatusMediaUrl(rawUrl)
        val file = cacheFile(context, url)
        if (file.isFile && file.length() > 0) {
            // Reading is what "recently used" means for the LRU ceiling below.
            touch(file)
            return@withContext file.readBytes()
        }
        val raw = MediaFiles.bytes(url).getOrElse { throw it }
        val key = E2eeResourceKeys.getStatus(statusId)
            ?: runCatching { E2eeResourceKeys.fetchStatusKey(statusId, ownerId) }.getOrNull()
        // Whole-file opens answer format v1 and v2 alike (Phase D): a chunked
        // blob is opened record by record, an older one in a single pass. A
        // blob that will not open is an error — the ciphertext itself is never
        // handed to a caller (the honest failure the viewer already shows).
        val opened = if (key == null) raw else {
            val plain = if (E2eeStatus.isChunked(raw)) E2eeStatus.openChunkedWhole(key, raw)
            else E2eeStatus.decryptMedia(key, raw)
            plain ?: error("cannot open this sealed media")
        }
        synchronized(fileLock) {
            runCatching {
                writeAtomically(file, opened)
                markComplete(file, opened.size.toLong())
            }
            trimToBudget(context)
        }
        opened
    }

    /** The bytes at [url], or null when they cannot be fetched right now. */
    suspend fun bytesOrNull(
        context: android.content.Context,
        rawUrl: String,
        statusId: String,
        ownerId: String
    ): ByteArray? = runCatching { bytes(context, rawUrl, statusId, ownerId) }.getOrNull()

    /**
     * A playable local file for the video at [url] (plaintext on disk — the
     * ciphertext never reaches the player). Null when the fetch fails; the
     * caller then falls back to streaming the address, which is also how an
     * older, plaintext status plays.
     */
    suspend fun fileOrNull(
        context: android.content.Context,
        rawUrl: String,
        statusId: String,
        ownerId: String
    ): File? = withContext(Dispatchers.IO) {
        val url = resolveStatusMediaUrl(rawUrl)
        val file = cacheFile(context, url)
        if (file.isFile && file.length() > 0) {
            touch(file)
            return@withContext file
        }
        runCatching {
            bytes(context, url, statusId, ownerId)
            file.takeIf { it.isFile && it.length() > 0 }
        }.getOrNull()
    }

    /**
     * Everything status-shaped this phone cached — the opened media and the
     * sealed list copy — leaves with the session, whichever way the account
     * signs out (Phase B: 24-hour content never outlives its session).
     */
    suspend fun wipe(context: android.content.Context, userId: String?) =
        withContext(Dispatchers.IO) {
            synchronized(fileLock) {
                runCatching { cacheDir(context).listFiles()?.forEach { it.delete() } }
                listOf("status-video", "status-draft", "status-edit", "captures").forEach { dirName ->
                    runCatching { File(context.cacheDir, dirName).takeIf { it.exists() }?.deleteRecursively() }
                }
            }
            val uid = userId?.takeIf { it.isNotBlank() }
            if (uid != null) {
                runCatching { java.io.File(context.filesDir, "status-cache-$uid.json").delete() }
            }
            // The pre-account-scoped list file, if an older build left one.
            runCatching { java.io.File(context.filesDir, "status-cache.json").delete() }
        }

    /** Enforces [MAX_CACHE_BYTES] after every write: oldest-used first. */
    private fun trimToBudget(context: android.content.Context) {
        runCatching {
            val files = cacheDir(context).listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".tmp") }
                .orEmpty()
            com.nchat.app.core.util.CacheBudget.trim(files, MAX_CACHE_BYTES, sidecarSuffix = META_SUFFIX)
        }
    }

    private fun cacheDir(context: android.content.Context): File =
        File(context.cacheDir, "status").apply { mkdirs() }

    private fun cacheFile(context: android.content.Context, url: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(cacheDir(context), name)
    }

    /** Resolve a status media URL that may be relative ("/media/file/...") to an absolute one. */
    private fun resolveStatusMediaUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return trimmed
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) return trimmed
        val root = runCatching { com.nchat.app.data.ServiceLocator.serverUrl }.getOrNull()?.trim()?.trimEnd('/') ?: return trimmed
        if (root.isEmpty()) return trimmed
        return if (trimmed.startsWith("/")) root + trimmed else "$root/$trimmed"
    }
}
