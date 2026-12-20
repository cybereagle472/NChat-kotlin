package com.nchat.app.network

import android.os.Build
import com.nchat.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import okio.BufferedSink
import okio.ForwardingSink
import okio.buffer
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Any non-2xx answer from the backend; [message] is the server's own `error` string. */
class ApiException(val status: Int, override val message: String) : Exception(message) {
    val isUnauthorized: Boolean get() = status == 401
}

/** Shared JSON configuration — the backend sends snake_case keys and extra fields. */
object NcJson {
    val format: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        isLenient = true
    }

    val mediaType = "application/json; charset=utf-8".toMediaType()

    fun body(json: JsonObject): RequestBody = json.toString().toRequestBody(mediaType)
}

/**
 * Thin HTTP layer over the Rust backend (`server/`).
 *
 * The app talks to it only through the repositories. The base URL comes from
 * `BuildConfig.NCHAT_API_BASE`, injected at build time — there is no runtime override.
 *
 * Access tokens live 15 minutes; every request that gets a 401 is refreshed once (the server
 * rotates refresh tokens, so refreshes are serialised through [refreshMutex]) and retried.
 */
class ApiClient(
    rootUrl: String,
    private val tokens: TokenStore,
    val http: OkHttpClient = defaultClient()
) {

    val root: String = rootUrl.trim().trimEnd('/')

    /** `http(s)://` → `ws(s)://`, for `/realtime/connect`. */
    val socketRoot: String = when {
        root.startsWith("https://") -> "wss://" + root.removePrefix("https://")
        root.startsWith("http://") -> "ws://" + root.removePrefix("http://")
        else -> root
    }

    val isConfigured: Boolean get() = root.isNotEmpty()

    private val refreshMutex = Mutex()

    suspend fun get(path: String, query: Map<String, String> = emptyMap()): String =
        send("GET", path, null, query)

    suspend fun post(path: String, body: JsonObject? = null): String =
        send("POST", path, body, emptyMap())

    suspend fun put(path: String, body: JsonObject? = null): String =
        send("PUT", path, body, emptyMap())

    suspend fun patch(path: String, body: JsonObject? = null): String =
        send("PATCH", path, body, emptyMap())

    suspend fun delete(path: String, body: JsonObject? = null): String =
        send("DELETE", path, body, emptyMap())

    /**
     * Multipart upload for `POST /media/upload`; returns the raw JSON body (which carries
     * `id`, `url`, `key`, `media_type`, `file_name`, `file_size`).
     */
    suspend fun upload(
        path: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        onProgress: ((Float) -> Unit)? = null,
        /** Further form fields sent with the file (the audience of a sealed file). */
        fields: Map<String, String> = emptyMap()
    ): String {
        check(isConfigured) { "No backend configured" }
        val media = (mimeType.ifBlank { "application/octet-stream" }).toMediaType()
        val body = okhttp3.MultipartBody.Builder()
            .setType(okhttp3.MultipartBody.FORM)
            .apply { fields.forEach { (name, value) -> addFormDataPart(name, value) } }
            .addFormDataPart("file", fileName, ProgressBody(bytes.toRequestBody(media), onProgress))
            .build()
        fun request(token: String?) = Request.Builder()
            .url(url(path, emptyMap()))
            .apply { if (token != null) header("authorization", "Bearer $token") }
            .post(body)
            .build()

        // Uploads expire exactly like every other call: the access token lives 15 minutes, and
        // without this branch a voice note recorded after that simply failed with 401 — the
        // recorder finished, the bubble appeared and nothing was ever uploaded.
        val attemptedToken = tokens.accessToken
        val first = execute(request(attemptedToken))
        if (first.status == 401) {
            val refreshed = refreshAccessToken(attemptedToken)
            if (refreshed != null) return ensureSuccess(execute(request(refreshed)))
        }
        return ensureSuccess(first)
    }

    /**
     * File-backed multipart upload for `POST /media/upload`: streams straight
     * from disk through OkHttp so large videos never sit wholly in JVM heap.
     */
    suspend fun uploadFile(
        path: String,
        file: File,
        fileName: String,
        mimeType: String,
        onProgress: ((Float) -> Unit)? = null,
        fields: Map<String, String> = emptyMap()
    ): String {
        check(isConfigured) { "No backend configured" }
        val media = (mimeType.ifBlank { "application/octet-stream" }).toMediaType()
        val body = okhttp3.MultipartBody.Builder()
            .setType(okhttp3.MultipartBody.FORM)
            .apply { fields.forEach { (name, value) -> addFormDataPart(name, value) } }
            .addFormDataPart("file", fileName, ProgressBody(file.asRequestBody(media), onProgress))
            .build()
        fun request(token: String?) = Request.Builder()
            .url(url(path, emptyMap()))
            .apply { if (token != null) header("authorization", "Bearer $token") }
            .post(body)
            .build()
        val attemptedToken = tokens.accessToken
        val first = execute(request(attemptedToken))
        if (first.status == 401) {
            val refreshed = refreshAccessToken(attemptedToken)
            if (refreshed != null) return ensureSuccess(execute(request(refreshed)))
        }
        return ensureSuccess(first)
    }

    /**
     * One raw chunk of a chunked upload (`PUT /media/chunked/:id/part/:n`) — the
     * octet-stream sibling of [upload], with the same expired-token retry.
     */
    suspend fun putBytes(path: String, bytes: ByteArray): String {
        check(isConfigured) { "No backend configured" }
        fun request(token: String?) = Request.Builder()
            .url(url(path, emptyMap()))
            .apply { if (token != null) header("authorization", "Bearer $token") }
            .put(bytes.toRequestBody("application/octet-stream".toMediaType()))
            .build()
        val attemptedToken = tokens.accessToken
        val first = execute(request(attemptedToken))
        if (first.status == 401) {
            val refreshed = refreshAccessToken(attemptedToken)
            if (refreshed != null) return ensureSuccess(execute(request(refreshed)))
        }
        return ensureSuccess(first)
    }

    private suspend fun send(
        method: String,
        path: String,
        body: JsonObject?,
        query: Map<String, String>
    ): String {
        check(isConfigured) { "No backend configured" }
        val payload = body?.let { NcJson.body(it) }
        val attemptedToken = tokens.accessToken
        val first = execute(build(method, url(path, query), payload, attemptedToken))
        if (first.status == 401) {
            val refreshed = refreshAccessToken(attemptedToken)
            if (refreshed != null) {
                val retry = execute(build(method, url(path, query), payload, refreshed))
                return ensureSuccess(retry)
            }
        }
        return ensureSuccess(first)
    }

    private fun build(method: String, url: String, body: RequestBody?, token: String?): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", CLIENT_USER_AGENT)
        if (token != null) builder.header("authorization", "Bearer $token")
        when (method) {
            "GET" -> builder.get()
            "DELETE" -> builder.delete(body)
            else -> builder.method(method, body ?: "".toRequestBody(NcJson.mediaType))
        }
        return builder.build()
    }

    private fun url(path: String, query: Map<String, String>): String {
        if (query.isEmpty()) return root + path
        val encoded = query.entries.joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }
        return root + path + "?" + encoded
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    /**
     * Renew the access token through the same single-flight mutex the REST layer uses.
     * The image loader ([com.nchat.app.network.MediaImages]) calls this when a media read
     * comes back `401`; sharing the mutex means one refresh, not one per picture.
     */
    suspend fun renewAccessToken(): String? = refreshAccessToken(tokens.accessToken)

    private suspend fun refreshAccessToken(attemptedToken: String?): String? = refreshMutex.withLock {
        // Another request may already have refreshed the token while we waited.
        val current = tokens.accessToken
        if (!current.isNullOrEmpty() && current != attemptedToken) return@withLock current
        val refresh = tokens.refreshToken
        if (refresh.isNullOrEmpty()) {
            tokens.saveTokens(null, null)
            return@withLock null
        }
        val body = buildJsonObject { put("refresh_token", refresh) }
        val request = build("POST", url("/auth/refresh", emptyMap()), NcJson.body(body), null)
        val snapshot = execute(request)
        val json = runCatching { NcJson.format.parseToJsonElement(snapshot.body).jsonObject }
            .getOrNull()
        val access = json?.get("access_token")?.jsonPrimitive?.contentOrNull
        if (snapshot.status == 401 || snapshot.status == 403) {
            // Only a definitive credential rejection means the session is gone.
            tokens.saveTokens(null, null)
            return@withLock null
        }
        if (!snapshot.isSuccess) throw ApiException(snapshot.status, messageOf(snapshot))
        if (access.isNullOrEmpty()) throw IOException("Invalid refresh response")
        tokens.saveTokens(access, json?.get("refresh_token")?.jsonPrimitive?.contentOrNull ?: refresh)
        access
    }

    /**
     * Runs the call and records it in [ApiLog] (internal diagnostics only, never user-visible).
     */
    private suspend fun execute(request: Request): Snapshot = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        // Query strings can contain email addresses, search terms, or credentials.
        val path = request.url.encodedPath
        try {
            http.newCall(request).execute().use { response ->
                ApiLog.record(
                    request.method,
                    path,
                    response.code,
                    System.currentTimeMillis() - started,
                    null
                )
                Snapshot(response.code, response.body?.string().orEmpty())
            }
        } catch (error: IOException) {
            ApiLog.record(
                request.method,
                path,
                null,
                System.currentTimeMillis() - started,
                com.nchat.app.core.util.UserMessages.cause(error)
            )
            throw error
        }
    }

    private fun ensureSuccess(snapshot: Snapshot): String {
        if (snapshot.isSuccess) return snapshot.body
        throw ApiException(snapshot.status, messageOf(snapshot))
    }

    private fun messageOf(snapshot: Snapshot): String {
        val parsed = runCatching { NcJson.format.parseToJsonElement(snapshot.body).jsonObject }
            .getOrNull()
        val error = parsed?.get("error")?.jsonPrimitive?.contentOrNull
        return if (!error.isNullOrBlank()) error else "Request failed (${snapshot.status})"
    }

    private class Snapshot(val status: Int, val body: String) {
        val isSuccess: Boolean get() = status in 200..299
    }

    private companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        internal val CLIENT_USER_AGENT: String by lazy {
            val release = runCatching { Build.VERSION.RELEASE }.getOrNull()?.trim().orEmpty()
            val model = runCatching { Build.MODEL }.getOrNull()?.trim().orEmpty()
            val details = listOfNotNull(
                release.takeIf { it.isNotEmpty() }?.let { "Android $it" },
                model.takeIf { it.isNotEmpty() }
            ).joinToString("; ")
            if (details.isNotEmpty()) {
                "NChat-Android/${BuildConfig.VERSION_NAME} ($details)"
            } else {
                "NChat-Android/${BuildConfig.VERSION_NAME}"
            }
        }
    }
}

/**
 * A file part that reports how much of it has gone out.
 *
 * Without this an upload is a black box: the bubble sits on its clock with no sign of life, which
 * on a slow connection is indistinguishable from a stuck send. [onProgress] fires from OkHttp's
 * writer thread; the repository hands the value to a `StateFlow`, and Compose reads it on the main
 * thread, so nothing has to be posted by hand.
 */
private class ProgressBody(
    private val delegate: RequestBody,
    private val onProgress: ((Float) -> Unit)?
) : RequestBody() {

    override fun contentType() = delegate.contentType()

    override fun contentLength() = delegate.contentLength()

    override fun writeTo(sink: BufferedSink) {
        if (onProgress == null) {
            delegate.writeTo(sink)
            return
        }
        val total = contentLength().coerceAtLeast(1L)
        val counting = object : ForwardingSink(sink) {
            private var written = 0L

            override fun write(source: Buffer, byteCount: Long) {
                super.write(source, byteCount)
                written += byteCount
                onProgress.invoke((written.toFloat() / total).coerceIn(0f, 1f))
            }
        }
        val buffered = counting.buffer()
        delegate.writeTo(buffered)
        buffered.flush()
    }
}
