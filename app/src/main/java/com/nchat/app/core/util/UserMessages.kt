package com.nchat.app.core.util

import com.nchat.app.network.ApiException
import java.io.IOException

/**
 * Every error the user sees — toast, dialog, inline — must go through here.
 *
 * Raw IOException messages contain the backend host (`Unable to resolve host
 * "nchat-friends.usa66486.workers.dev": No address...`) and must never be
 * shown. Server `ApiException.message` is safe (it is the worker's `error`
 * field, not a URL), but everything else is replaced with a generic sentence.
 */
object UserMessages {

    private val HOST_MARKERS = listOf(
        "nchat-friends",
        "usa66486",
        "workers.dev",
        "Unable to resolve host",
        "No address associated",
        "No address associated with hostname",
        "failed to connect",
        "ECONNREFUSED",
        "ETIMEDOUT",
        "SSLException",
        "CertPathValidator",
        "trust anchor",
        "hostname"
    )

    fun containsHost(text: String): Boolean =
        HOST_MARKERS.any { text.contains(it, ignoreCase = true) } || text.contains("http", ignoreCase = true)

    /** Sanitized short cause for a toast. Never contains a host or URL. */
    fun cause(error: Throwable?): String = when (error) {
        null -> "Please try again."
        is ApiException -> error.message.takeIf { it.isNotBlank() } ?: "Request failed. Please try again."
        is IOException -> "No connection. Check your internet and try again."
        else -> {
            val raw = error.message.orEmpty()
            if (raw.isBlank() || containsHost(raw)) "Please try again."
            else raw
        }
    }

    /** Full sentence for a failure toast: `prefix` + sanitized cause. */
    fun toast(prefix: String, error: Throwable?): String {
        val c = cause(error)
        // Avoid repeating “server said” when prefix already says it
        return if (c.startsWith("server said", ignoreCase = true) || c.startsWith("no connection", ignoreCase = true)) c
        else "$prefix — $c"
    }

    fun forPollVote(error: Throwable?): String = when (error) {
        is ApiException -> error.message.takeIf { it.isNotBlank() } ?: "Could not record vote."
        else -> "Could not record vote. Check your connection and try again."
    }

    fun forMedia(error: Throwable?): String = "No connection. Could not load. Check your internet."

    fun forUpdates(error: Throwable?): String = "Could not check for updates. Check your connection."

    const val OFFLINE_SHORT = "No connection. Check your internet."
    const val OFFLINE_RETRY = "Couldn't reach NChat. Check your connection and try again."
}
