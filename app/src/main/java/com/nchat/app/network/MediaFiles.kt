package com.nchat.app.network

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Media files that have to be *played*, fetched once and handed to a player as a local file.
 *
 * A photo can be loaded with an HTTP header (Coil does it, see [MediaImages]); `MediaPlayer`
 * cannot — `setDataSource(url)` opens the URL itself, with no `Authorization` line. Media reads
 * on this backend are private (`GET /media/file/…` answers only a signed-in caller, see
 * `server/src/routes/media.rs`), so pointing the player straight at the URL failed on **every**
 * voice note that came from the server with "Couldn't play this voice message".
 *
 * Two more things go wrong with a URL handed to a player, both fixed by downloading first:
 *
 * - `setDataSource(url)` performs its network I/O on the calling thread, which is the UI thread
 *   when it runs from a tap;
 * - the same clip scrolled away and back re-connects, and every seek on a network source is a
 *   range request.
 *
 * So the bytes come through the authenticated client (the same token + one-shot renew policy as
 * images), land in `cacheDir/media/`, are sanity-checked to be a media container, and are played
 * from disk. The cache is bounded and self-cleaning, and a cached file plays offline.
 *
 * Video goes through the same path (`VideoPlayer` in `ConversationScreen`): `VideoView` has
 * exactly the same two limits.
 */
object MediaFiles {

    /** One clip or video this large is not something a chat bubble should pull; refuse. */
    private const val MAX_BYTES = 96L * 1024 * 1024

    /** Everything downloaded here is disposable: cap it and evict oldest-first. */
    private const val CACHE_BYTES = 192L * 1024 * 1024

    /** One ranged request of a chunked download (mirrors the upload chunk size). */
    private const val CHUNK_BYTES = 1024L * 1024L
    // Six tries with a growing pause: on a phone, a few drops per megabyte are normal, and a
    // download that gives up at the third is a download that never finishes on a slow link.
    private const val MAX_CHUNK_ATTEMPTS = 6
    private const val CHUNK_RETRY_DELAY_MS = 400L

    /** A chunked upload session that has not resumed within a day is dead on the server anyway. */
    private const val CHUNKED_SESSION_TTL_MS = 24L * 60 * 60 * 1000
    private const val MAX_REMEMBERED_SESSIONS = 32

    private var appContext: Context? = null
    private var client: OkHttpClient? = null

    /** The server this app talks to; a sealed file is fetched from there and nowhere else. */
    private var root: String = ""

    /** Where the signed-in account's opened files are kept; null while nobody is signed in. */
    @Volatile
    private var sealedDirectory: () -> File? = { null }

    /**
     * The opened copies of sealed files — the photos, clips and voice messages of encrypted
     * conversations. They are fetched sealed, opened on this phone, and from then on read from
     * here like any local file. See [SealedMediaStore].
     */
    val sealedFiles = SealedMediaStore({ runCatching { sealedDirectory() }.getOrNull() })

    /**
     * Wires the downloader once, at start-up.
     *
     * The token and the refresh are lambdas for the same reason [MediaImages] takes them that
     * way: a problem in the token store must never stop the app from starting.
     */
    fun install(
        context: Context,
        rootUrl: String,
        accessToken: () -> String?,
        renewSession: suspend () -> String?,
        sealedDirectory: () -> File? = { null }
    ) {
        appContext = context.applicationContext
        root = rootUrl.trim().trimEnd('/')
        this.sealedDirectory = sealedDirectory
        client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .addInterceptor(
                MediaAuthInterceptor(
                    root = rootUrl.trim().trimEnd('/'),
                    accessToken = accessToken,
                    renewSession = renewSession
                )
            )
            .build()
    }

    /** The authenticated HTTP client, for players that stream over HTTP (status video). */
    fun httpClient(): OkHttpClient? = client

    // ------------------------------------------------- chunked-upload sessions
    //
    // Sessions remembered across send attempts and app restarts, keyed by a hash of
    // the content + audience (see ChunkedUploader). One line per session in a tiny
    // file; every failure here degrades to "start a fresh session", never to a failed
    // send. Plain text rather than JSONObject because the store is also covered by a
    // JVM test, where `org.json` is only a stub.
    //
    // The file's mtime is the day the newest session was remembered; sessions from an
    // older day are dropped on load (the server sweeps idle sessions after a day).

    /** Test seam: point the session store at a plain directory (no Android Context needed). */
    internal var chunkedSessionsDirectoryForTest: File? = null

    private fun sessionsFile(): File? {
        chunkedSessionsDirectoryForTest?.let { return File(it, "chunked-sessions.txt") }
        return appContext?.let { File(it.filesDir, "chunked-sessions.txt") }
    }

    private fun loadSessions(file: File): MutableMap<String, String> {
        val sessions = mutableMapOf<String, String>()
        if (!file.isFile) return sessions
        if (System.currentTimeMillis() - file.lastModified() > CHUNKED_SESSION_TTL_MS) {
            file.delete()
            return sessions
        }
        runCatching {
            file.readLines().forEach { line ->
                val separator = line.indexOf(' ')
                if (separator > 0) {
                    val key = line.substring(0, separator)
                    val id = line.substring(separator + 1).trim()
                    if (key.isNotBlank() && id.isNotBlank()) sessions[key] = id
                }
            }
        }
        return sessions
    }

    private fun writeSessions(file: File, sessions: Map<String, String>) {
        val text = sessions.entries.joinToString("\n") { (key, id) -> "$key $id" }
        if (sessions.isEmpty()) {
            file.delete()
            return
        }
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.writeText(text)
            tmp.delete()
        }
    }

    fun chunkedSession(key: String): String? = runCatching {
        val file = sessionsFile() ?: return null
        loadSessions(file)[key]
    }.getOrNull()

    fun rememberChunkedSession(key: String, sessionId: String) {
        if (key.isBlank() || sessionId.isBlank()) return
        runCatching {
            val file = sessionsFile() ?: return
            val sessions = loadSessions(file)
            sessions[key] = sessionId
            // Bounded: a phone should never carry a thousand dead session ids.
            val trimmed = if (sessions.size > MAX_REMEMBERED_SESSIONS) {
                sessions.entries.toList().takeLast(MAX_REMEMBERED_SESSIONS).associate { it.key to it.value }
            } else {
                sessions
            }
            writeSessions(file, trimmed)
        }
    }

    fun forgetChunkedSession(key: String) {
        runCatching {
            val file = sessionsFile() ?: return
            val sessions = loadSessions(file)
            if (!sessions.containsKey(key)) return
            sessions.remove(key)
            writeSessions(file, sessions)
        }
    }

    /** True when [error] means the file is gone from the server for good (404). */
    fun isGone(error: Throwable?): Boolean = error is MediaFileException && error.gone

    fun existingLocal(url: String?): File? {
        val raw = url?.takeIf { it.isNotBlank() } ?: return null
        // A sealed file that was opened before is as local as one recorded here.
        if (SealedMedia.isSealed(raw)) return sealedFiles.cached(raw)
        if (!raw.startsWith("file://", ignoreCase = true)) return null
        return File(raw.removePrefix("file://")).takeIf { it.isFile && it.length() > 0 }
    }

    /** The cached download of [url], or null when it has never been fetched. */
    fun cached(url: String): File? {
        if (url.isBlank()) return null
        if (SealedMedia.isSealed(url)) return sealedFiles.cached(url)
        val dir = cacheDir() ?: return null
        return dir.listFiles()
            ?.firstOrNull {
                it.name.startsWith(key(url)) && it.isFile && !it.name.endsWith(".part") && it.length() > 0
            }
    }

    /**
     * A local file for [url] — the one on disk, the one in the cache, or a fresh download.
     *
     * Runs entirely on [Dispatchers.IO]: nothing here may touch the main thread, because the
     * caller is a tap on a play button.
     */
    suspend fun local(url: String, onProgress: ((Float) -> Unit)? = null): Result<File> = withContext(Dispatchers.IO) {
        if (SealedMedia.isSealed(url)) return@withContext sealedLocal(url)
        existingLocal(url)?.let { return@withContext Result.success(it) }
        cached(url)?.let { return@withContext Result.success(it) }
        // A `file://` clip that is gone (already sent, or swept) cannot be downloaded back:
        // say so instead of handing a file URL to the HTTP client and throwing.
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return@withContext Result.failure(
                MediaFileException("this recording is no longer on this device")
            )
        }
        download(url, onProgress)
    }

    /**
     * A one-time file in app-private temporary storage only. It deliberately bypasses both the
     * durable NChat media folder and the normal media cache; the viewer owns and deletes the
     * returned file, and [clearTemporaryMedia] sweeps leftovers once they pass 24 hours.
     */
    suspend fun ephemeralFile(
        url: String,
        extension: String = "bin",
        temporaryFolder: String = "view-once"
    ): Result<File> = withContext(Dispatchers.IO) {
        val context = appContext ?: return@withContext Result.failure(MediaFileException("the downloader is not configured"))
        val folderName = temporaryFolder.takeIf { it == "view-once" || it == "status" } ?: "view-once"
        val folder = File(context.cacheDir, folderName)
        if (!folder.isDirectory && !folder.mkdirs()) return@withContext Result.failure(MediaFileException("temporary storage is unavailable"))
        val cleanExtension = extension.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }.take(5).ifBlank { "bin" }
        var wire: File? = null
        var opened: File? = null
        try {
            val sealed = SealedMedia.parse(url)
            val wireFile = if (sealed != null) File.createTempFile("nc_vo_wire_", ".tmp", folder) else null
            wire = wireFile
            val openedFile = File.createTempFile("nc_vo_", ".$cleanExtension", folder)
            opened = openedFile
            if (sealed != null) {
                if (!SealedMedia.isOn(root, url)) throw MediaFileException("this file is not on the NChat server")
                val encryptedFile = wireFile ?: throw MediaFileException("temporary storage is unavailable")
                // Chunked and resumable within this attempt: a dropped connection
                // retries the missing ranges instead of the whole sealed blob.
                fetchToFile(sealed.url, encryptedFile, E2eeAttachment.sealedSize(E2eeAttachment.MAX_BYTES))
                    .getOrElse { throw it }
                val valid = FileInputStream(encryptedFile).use { input ->
                    FileOutputStream(openedFile).use { output -> E2eeAttachment.open(sealed.key, input, sealed.size, output) }
                }
                if (!valid || openedFile.length() != sealed.size) throw MediaFileException("the one-time file could not be opened")
            } else {
                if (!url.startsWith("https://", true) && !url.startsWith("http://", true)) {
                    throw MediaFileException("the one-time file address is invalid")
                }
                fetchToFile(url, openedFile, E2eeAttachment.sealedSize(E2eeAttachment.MAX_BYTES))
                    .getOrElse { throw it }
                if (openedFile.length() <= 0) throw MediaFileException("the server sent an empty one-time file")
            }
            Result.success(openedFile)
        } catch (error: Exception) {
            opened?.delete()
            Result.failure(error)
        } finally {
            wire?.delete()
        }
    }

    /**
     * Removes disposable view-once files left by a process that died while viewing,
     * and sweeps status media past its 24-hour life. Fresh status files stay: they
     * are what lets the author's own status — and a friend's second look — open
     * instantly with no network at all, the way WhatsApp does it. (Wiping this
     * folder on every start is what used to force a re-download each launch.)
     */
    fun clearTemporaryMedia(context: Context) {
        runCatching {
            val cache = context.applicationContext.cacheDir
            File(cache, "view-once").deleteRecursively()
            val statusDir = File(cache, "status")
            val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            statusDir.listFiles()?.forEach { file ->
                if (file.lastModified() < cutoff) runCatching { file.delete() }
            }
        }
    }

    /**
     * The bytes of a file as it is — sealed files opened first — for sending it on.
     *
     * Forwarding a photo into an encrypted chat means sealing it for that chat, which takes
     * the photo itself and not its address. Nothing larger than a sealed file may be is read.
     */
    suspend fun bytes(url: String): Result<ByteArray> = withContext(Dispatchers.IO) {
        if (SealedMedia.isSealed(url)) {
            return@withContext sealedLocal(url).mapCatching { it.readBytes() }
        }
        existingLocal(url)?.let { file -> return@withContext runCatching { file.readBytes() } }
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return@withContext Result.failure(MediaFileException("this file is no longer on this device"))
        }
        val sink = java.io.ByteArrayOutputStream()
        try {
            fetchSealed(url, sink)
            Result.success(sink.toByteArray())
        } catch (error: MediaFileException) {
            Result.failure(error)
        } catch (error: Exception) {
            Result.failure(MediaFileException(error.short()))
        }
    }

    /**
     * A sealed file: fetched from this app's own server, opened with the key its message
     * carried, and kept. Whatever does not open completely is not kept and not shown.
     */
    private fun sealedLocal(address: String): Result<File> {
        sealedFiles.cached(address)?.let { return Result.success(it) }
        // The address came out of a sealed message, which can name any address. Only this
        // app's server is asked — with the session token, as for every other media read.
        if (!SealedMedia.isOn(root, address)) {
            return Result.failure(MediaFileException("this file is not on the NChat server"))
        }
        return try {
            Result.success(sealedFiles.local(address) { url, into -> fetchSealed(url, into) })
        } catch (error: MediaFileException) {
            Result.failure(error)
        } catch (error: Exception) {
            Result.failure(MediaFileException(error.short()))
        }
    }

    /**
     * Streams the bytes at [url] into [into] as the server sends them; a refusal is thrown with
     * a user-sized reason. The session token goes with the request only when [url] is on this
     * app's server (see `MediaAuthInterceptor`).
     */
    private fun fetchSealed(url: String, into: OutputStream) {
        val http = client ?: throw MediaFileException("the downloader is not configured")
        val started = System.currentTimeMillis()
        val request = runCatching { Request.Builder().url(url).get().build() }.getOrElse {
            throw MediaFileException("that link cannot be opened")
        }
        val response = try {
            http.newCall(request).execute()
        } catch (error: IOException) {
            ApiLog.record("GET", pathOf(url), null, System.currentTimeMillis() - started, error.short())
            throw MediaFileException(error.short())
        }
        response.use { answer ->
            val millis = System.currentTimeMillis() - started
            if (!answer.isSuccessful) {
                ApiLog.record("GET", pathOf(url), answer.code, millis, "media read refused")
                throw MediaFileException(
                    when (answer.code) {
                        401, 403 -> "the file is not shared with you"
                        404 -> "the file is no longer on the server"
                        else -> "the server answered ${answer.code}"
                    },
                    gone = answer.code == 404
                )
            }
            val body = answer.body ?: throw MediaFileException("the server sent no file")
            // Nothing sealed is larger than this; more is not a file of ours.
            val limit = E2eeAttachment.sealedSize(E2eeAttachment.MAX_BYTES)
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            body.byteStream().use { source ->
                while (true) {
                    val read = source.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > limit) throw MediaFileException("the file is too large")
                    into.write(buffer, 0, read)
                }
            }
            ApiLog.record("GET", pathOf(url), answer.code, millis, null)
        }
    }

    private fun download(url: String, onProgress: ((Float) -> Unit)? = null): Result<File> {
        val dir = cacheDir()
            ?: return Result.failure(MediaFileException("this device has no cache directory"))
        val name = key(url) + extensionOf(url, null)
        val target = File(dir, name)
        val temp = File(dir, "$name.part")
        // Chunked and resumable: a leftover `.part` from an interrupted attempt is
        // continued where it stopped instead of starting the file over. On failure
        // the partial file stays for that resume (the cache prune still bounds disk).
        val bytes = fetchToFile(url, temp, MAX_BYTES, onProgress).getOrElse { error ->
            return Result.failure(error)
        }
        if (bytes == 0L) {
            temp.delete()
            return Result.failure(MediaFileException("the download stopped before it finished"))
        }
        // NOTE: removed looksLikeAudio gate — this is a generic media downloader for
        // images/videos/docs/voice (like WhatsApp). Audio validation belongs only to
        // voice playback, not to photo/document downloads.
        if (target.exists()) target.delete()
        temp.renameTo(target)
        prune(keep = target)
        return Result.success(target)
    }

    /** Test seam: run the ranged download engine against [http] with no global state. */
    internal fun fetchToFileForTest(
        http: OkHttpClient,
        url: String,
        target: File,
        maxBytes: Long,
        onProgress: ((Float) -> Unit)? = null,
    ): Result<Long> = fetchToFileWith(http, url, target, maxBytes, onProgress)

    /**
     * Downloads [url] into [target] in ranged chunks, resuming from whatever bytes are
     * already there and retrying each chunk — the download half of chunked transfer
     * (the server answers `Range` with 206, see `GET /media/file/…`).
     *
     * Bytes are written to [target] as they arrive, and every retry asks for the range that
     * starts at the current file length: a connection that drops halfway through a chunk
     * resumes from the last byte received, not from the start of the chunk, and an interrupted
     * attempt leaves a prefix the next attempt continues. (Status video does not wait for this
     * at all — it streams over HTTP, see `StatusViewer`; this path is for the players that need
     * a whole local file, like `VideoView` in a chat.)
     *
     * Runs on the caller's IO thread. Returns the total byte count.
     */
    private fun fetchToFile(
        url: String,
        target: File,
        maxBytes: Long,
        onProgress: ((Float) -> Unit)? = null,
    ): Result<Long> {
        val http = client
            ?: return Result.failure(MediaFileException("the downloader is not configured"))
        return fetchToFileWith(http, url, target, maxBytes, onProgress)
    }

    private fun fetchToFileWith(
        http: OkHttpClient,
        url: String,
        target: File,
        maxBytes: Long,
        onProgress: ((Float) -> Unit)? = null,
    ): Result<Long> {
        val started = System.currentTimeMillis()
        if (target.isFile && target.length() > maxBytes) target.delete()
        var offset = if (target.isFile) target.length() else 0L
        var total = -1L
        var restarted = false
        var wholeBodyDone = false

        fun fail(error: Throwable): Result<Long> {
            ApiLog.record("GET", pathOf(url), null, System.currentTimeMillis() - started, error.short())
            return Result.failure(error)
        }

        while (true) {
            var attempt = 0
            var advanced = false
            while (!advanced) {
                attempt += 1
                try {
                    // Ask for at most what is left: a range that ends past the file's end is
                    // legal, but some servers answer it with a body longer than asked, which
                    // would move `offset` past the real end.
                    val lastByte = if (total > 0) {
                        minOf(offset + CHUNK_BYTES - 1, total - 1)
                    } else {
                        offset + CHUNK_BYTES - 1
                    }
                    val request = Request.Builder()
                        .url(url)
                        .header("Range", "bytes=$offset-$lastByte")
                        .get()
                        .build()
                    http.newCall(request).execute().use { answer ->
                        when (answer.code) {
                            206 -> {
                                parseContentRangeTotal(answer.header("Content-Range"))?.let { total = it }
                                val body = answer.body
                                    ?: throw MediaFileException("the server sent no file")
                                var received = 0L
                                // Written as it arrives: an interruption keeps the prefix.
                                FileOutputStream(target, true).use { sink ->
                                    body.byteStream().use { source ->
                                        val buffer = ByteArray(16 * 1024)
                                        while (true) {
                                            // A 206 body never belongs past the requested last
                                            // byte; a server that sends more is not trusted with
                                            // it — the next request asks for those bytes instead.
                                            val read = source.read(buffer)
                                            if (read <= 0) break
                                            val wanted = if (lastByte >= offset) {
                                                (lastByte - offset + 1).toInt()
                                            } else {
                                                read
                                            }
                                            val take = minOf(read, wanted)
                                            if (take <= 0) break
                                            if (offset + take > maxBytes) {
                                                throw MediaFileException("the file is too large to play")
                                            }
                                            sink.write(buffer, 0, take)
                                            offset += take
                                            received += take
                                            if (take < read) break
                                            if (total > 0) onProgress?.invoke(offset.toFloat() / total)
                                        }
                                        sink.flush()
                                    }
                                }
                                if (received == 0L) {
                                    // An empty range answer: if there is nothing on disk either,
                                    // the server had nothing to send.
                                    if (offset == 0L) throw MediaFileException("the server sent no file")
                                    // Otherwise the file is as long as the server let it be.
                                    if (total > 0 && offset < total) {
                                        throw IOException("the server sent an empty range")
                                    }
                                    total = offset
                                }
                                advanced = true
                            }

                            200 -> {
                                // The range was ignored (or nothing was there to resume):
                                // take the whole body from the start, streamed to disk.
                                val body = answer.body
                                    ?: throw MediaFileException("the server sent no file")
                                val declared = body.contentLength()
                                if (declared > maxBytes) throw MediaFileException("the file is too large to play")
                                target.delete()
                                offset = 0
                                val written = FileOutputStream(target).use { sink ->
                                    copyCapped(body.byteStream(), sink, maxBytes)
                                }
                                offset = written
                                if (declared > 0) total = declared else total = written
                                wholeBodyDone = true
                                advanced = true
                            }

                            416 -> {
                                // Range not satisfiable. Only two situations are "done": a
                                // resumed file that is exactly as long as the server says, and
                                // a request sent from byte 0 carrying a whole body (see below).
                                // Everything else is either stale disk state or a server that
                                // will not serve ranges, and both are recovered from once.
                                val known = parseContentRange(answer.header("Content-Range"))?.third
                                    ?.takeIf { it > 0 }
                                    ?: probeTotal(http, url)?.takeIf { it > 0 }
                                    ?: total.takeIf { it > 0 }

                                if (known != null && offset == known) {
                                    // The normal end of a resumed download: every byte is here.
                                    total = known
                                    onProgress?.invoke(1f)
                                    return Result.success(offset)
                                }
                                if (restarted) throw MediaFileException("the server refused the download range")

                                if (offset == 0L) {
                                    // The very first request was refused. A range that starts at
                                    // zero is never "unsatisfiable" for a file that exists, so
                                    // either this server does not do ranges — take one whole
                                    // response instead — or there is no file, which the whole
                                    // request then says plainly.
                                    val whole = wholeBody(http, url, target, maxBytes, onProgress)
                                    if (whole.isSuccess) return whole
                                    throw MediaFileException(whole.exceptionOrNull()?.short() ?: "the server sent no file")
                                }

                                // The request resumed from a non-zero offset. The server either
                                // refuses ranges entirely (send everything once, from zero) or
                                // the file on disk is longer than the file on the server (stale:
                                // start over). Either way the answer is one more attempt, and a
                                // second refusal ends the download honestly.
                                restarted = true
                                if (known == null) {
                                    val whole = wholeBody(http, url, target, maxBytes, onProgress)
                                    if (whole.isSuccess) return whole
                                    throw MediaFileException(whole.exceptionOrNull()?.short() ?: "the server sent no file")
                                }
                                target.delete()
                                offset = 0
                                total = -1
                                advanced = true
                            }

                            401, 403 -> return fail(MediaFileException("the file is not shared with you"))
                            404 -> return fail(
                                MediaFileException("the file is no longer on the server", gone = true)
                            )

                            else -> throw IOException("the server answered ${answer.code}")
                        }
                    }
                } catch (error: MediaFileException) {
                    return fail(error)
                } catch (error: Exception) {
                    if (attempt >= MAX_CHUNK_ATTEMPTS) return fail(MediaFileException(error.short()))
                    // The offset has moved with every byte written, so the retry resumes there.
                    if (offset > 0 && total > 0 && offset >= total) {
                        return Result.success(offset)
                    }
                    Thread.sleep(CHUNK_RETRY_DELAY_MS * attempt)
                }
            }
            if (wholeBodyDone) {
                ApiLog.record("GET", pathOf(url), 200, System.currentTimeMillis() - started, null)
                return Result.success(offset)
            }
            if (total > 0 && offset >= total) {
                ApiLog.record("GET", pathOf(url), 206, System.currentTimeMillis() - started, null)
                return Result.success(offset)
            }
        }
    }

    /**
     * The file in one response, from byte zero — the path for a server that will not serve
     * ranges. Everything already on disk is replaced: a partial copy cannot be trusted against
     * a server that does not answer ranges, and this is the slow-but-correct route.
     */
    private fun wholeBody(
        http: OkHttpClient,
        url: String,
        target: File,
        maxBytes: Long,
        onProgress: ((Float) -> Unit)?,
    ): Result<Long> = runCatching {
        val request = Request.Builder().url(url).get().build()
        http.newCall(request).execute().use { answer ->
            when (answer.code) {
                200 -> {
                    val body = answer.body ?: throw MediaFileException("the server sent no file")
                    val declared = body.contentLength()
                    if (declared > maxBytes) throw MediaFileException("the file is too large to play")
                    target.delete()
                    val written = FileOutputStream(target).use { sink ->
                        copyCapped(body.byteStream(), sink, maxBytes)
                    }
                    if (declared > 0) onProgress?.invoke(written.toFloat() / declared)
                    written
                }
                401, 403 -> throw MediaFileException("the file is not shared with you")
                404 -> throw MediaFileException("the file is no longer on the server", gone = true)
                else -> throw IOException("the server answered ${answer.code}")
            }
        }
    }

    /** `bytes 0-1048575/12345` or `bytes *\/12345` → 12345; `*` or malformed → null. */
    private fun parseContentRangeTotal(header: String?): Long? {
        val total = header?.substringAfterLast('/')?.trim() ?: return null
        if (total == "*") return null
        return total.toLongOrNull()
    }

    /** `bytes 0-1048575/12345` → (0, 1048575, 12345); `bytes *\/12345` → (-1, -1, 12345). */
    private fun parseContentRange(header: String?): Triple<Long, Long, Long>? {
        val value = header?.trim()?.removePrefix("bytes")?.trim() ?: return null
        val total = value.substringAfter('/', "").trim().toLongOrNull() ?: return null
        val range = value.substringBefore('/').trim()
        if (range == "*") return Triple(-1, -1, total)
        val from = range.substringBefore('-').trim().toLongOrNull() ?: return null
        val to = range.substringAfter('-', "").trim().toLongOrNull() ?: return null
        if (from < 0 || to < from) return null
        return Triple(from, to, total)
    }

    /** The file's full size, asked for with a one-byte range; null when the server will not say. */
    private fun probeTotal(http: OkHttpClient, url: String): Long? = runCatching {
        val request = Request.Builder().url(url).header("Range", "bytes=0-0").get().build()
        http.newCall(request).execute().use { answer ->
            when (answer.code) {
                206 -> parseContentRangeTotal(answer.header("Content-Range"))
                416 -> 0L
                else -> null
            }
        }
    }.getOrNull()

    /** Streams [source] to [sink], refusing to write past [limit]; returns the byte count. */
    private fun copyCapped(source: InputStream, sink: OutputStream, limit: Long = MAX_BYTES): Long {
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = source.read(buffer)
            if (read <= 0) break
            total += read
            if (total > limit) throw IOException("the file is too large to play")
            sink.write(buffer, 0, read)
        }
        sink.flush()
        return total
    }

    /**
     * Whether [file] starts with a container header a player can open.
     *
     * The point is to catch the case that used to reach "Couldn't play this voice message" with
     * no explanation: a `200` carrying an error page or a JSON body, saved and handed to the
     * player. `audio/mp4`, `audio/webm`, `audio/ogg`, `audio/mpeg`, `audio/wav` and `audio/amr`
     * are all recognised, and so are the MP4/Matroska containers a video arrives in.
     */
    private fun looksLikeAudio(file: File): Boolean = runCatching {
        val head = ByteArray(12)
        val read = file.inputStream().use { it.read(head) }
        if (read < 4) return false
        fun at(index: Int, vararg bytes: Int) =
            read > index + bytes.size - 1 &&
                bytes.indices.all { (head[index + it].toInt() and 0xFF) == bytes[it] }
        when {
            // 'ftyp' at offset 4 — MP4/M4A, what this app records.
            at(4, 0x66, 0x74, 0x79, 0x70) -> true
            // EBML — WebM/Matroska, what a browser's MediaRecorder produces.
            at(0, 0x1A, 0x45, 0xDF, 0xA3) -> true
            at(0, 0x4F, 0x67, 0x67, 0x53) -> true // "OggS"
            at(0, 0x52, 0x49, 0x46, 0x46) -> true // "RIFF"
            at(0, 0x49, 0x44, 0x33) -> true // "ID3"
            at(0, 0x23, 0x21, 0x41, 0x4D, 0x52) -> true // "#!AMR"
            at(0, 0xFF, 0xF1) || at(0, 0xFF, 0xF9) -> true // ADTS AAC
            at(0, 0xFF, 0xFB) || at(0, 0xFF, 0xF3) || at(0, 0xFF, 0xF2) || at(0, 0xFF, 0xE3) -> true
            else -> false
        }
    }.getOrDefault(false)

    /** Keeps the cache under [CACHE_BYTES] by dropping the files read longest ago. */
    private fun prune(keep: File) {
        runCatching {
            val dir = keep.parentFile ?: return
            val files = dir.listFiles()?.filter { it.isFile } ?: return
            var total = files.sumOf { it.length() }
            if (total <= CACHE_BYTES) return
            files.sortedBy { it.lastModified() }.forEach { file ->
                if (total <= CACHE_BYTES) return
                if (file == keep) return@forEach
                total -= file.length()
                file.delete()
            }
        }
    }

    private fun cacheDir(): File? {
        val context = appContext ?: return null
        return File(context.cacheDir, "media").apply { mkdirs() }
    }

    /** A stable file name per URL: the URL itself, hashed, so nothing user-visible leaks. */
    private fun key(url: String): String = runCatching {
        val digest = MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
        digest.joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xFF) }
    }.getOrElse { url.hashCode().toUInt().toString(16) }

    /**
     * The extension a player likes to see.
     *
     * The container is what matters, and it is sniffed from the bytes; this only keeps the file
     * name honest for the system decoder and for anyone reading a bug report.
     */
    private fun extensionOf(url: String, contentType: String?): String {
        val fromType = when {
            contentType == null -> null
            contentType.contains("mp4", true) || contentType.contains("m4a", true) -> "m4a"
            contentType.contains("webm", true) -> "webm"
            contentType.contains("ogg", true) || contentType.contains("opus", true) -> "ogg"
            contentType.contains("mpeg", true) -> "mp3"
            contentType.contains("wav", true) -> "wav"
            contentType.contains("amr", true) -> "amr"
            contentType.contains("aac", true) -> "aac"
            else -> null
        }
        val fromUrl = url.substringBefore('?').substringAfterLast('/')
            .substringAfterLast('.', "")
            .takeIf { it.length in 2..5 && it.all { char -> char.isLetterOrDigit() } }
        return ".${fromType ?: fromUrl ?: "audio"}"
    }

    /** The log line — the path only, the same shape `ApiLog` prints for REST calls. */
    private fun pathOf(url: String): String = runCatching {
        val parsed = java.net.URI(url)
        parsed.path ?: url
    }.getOrDefault(url)

    private fun Throwable.short(): String = com.nchat.app.core.util.UserMessages.cause(this)
}

/**
 * A media read that did not work.
 *
 * [gone] marks the one case that no retry can fix: the server answered 404, so the file is not
 * there any more. The screens say that on the bubble itself ("ask the sender to send it again")
 * instead of a toast, and this flag is how they tell that case from a link that was merely slow.
 */
class MediaFileException(message: String, val gone: Boolean = false) : IOException(message)
