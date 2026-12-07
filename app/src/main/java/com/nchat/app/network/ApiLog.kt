package com.nchat.app.network

import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * The last few hundred REST calls, kept in memory for developer diagnostics.
 *
 * Every repository swallows its own failures (`runCatching { … }.getOrDefault(emptyList())`)
 * so a broken request shows up as an empty screen instead of an error. This in-memory
 * log helps diagnose why — but it is never shown to users (no Settings UI, no banner
 * with method/path/host). It is sanitized via UserMessages and is for logcat only.
 *
 * Memory only, no network, no disk: it must never be able to fail on its own.
 */
object ApiLog {

    /** One request: what was called, what came back, and how long it took. */
    data class Entry(
        val at: Long,
        val method: String,
        val path: String,
        val status: Int?,
        val millis: Long,
        val error: String?
    ) {
        val isFailure: Boolean get() = status == null || status !in 200..299
    }

    private const val CAPACITY = 200

    private val entries = ArrayDeque<Entry>(CAPACITY)
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun record(method: String, path: String, status: Int?, millis: Long, error: String?) {
        // Never store a host/URL — even internal log must be sanitized
        val clean = error?.let { if (com.nchat.app.core.util.UserMessages.containsHost(it)) com.nchat.app.core.util.UserMessages.cause(Exception(it)) else it }
        synchronized(entries) {
            if (entries.size >= CAPACITY) entries.removeFirst()
            entries.addLast(Entry(System.currentTimeMillis(), method, path, status, millis, clean))
        }
    }

    fun snapshot(): List<Entry> = synchronized(entries) { entries.toList() }

    /** The most recent request that failed, or `null` when everything answered 2xx. */
    fun lastFailure(): Entry? = synchronized(entries) { entries.lastOrNull { it.isFailure } }

    /** The most recent request that succeeded. */
    fun lastSuccess(): Entry? = synchronized(entries) { entries.lastOrNull { !it.isFailure } }

    fun clear() = synchronized(entries) { entries.clear() }

    /** `10:42:07  GET  /messages/chats  200  180 ms` — or the failure, in one line. */
    fun format(entry: Entry): String {
        // SimpleDateFormat is mutable and diagnostics can be formatted concurrently.
        val time = synchronized(clock) { clock.format(Date(entry.at)) }
        val code = entry.status?.toString() ?: "ERR"
        val tail = entry.error?.let { "  ← $it" }.orEmpty()
        return "$time  ${entry.method.padEnd(6)} ${entry.path}  $code  ${entry.millis} ms$tail"
    }

    fun dump(): String = snapshot().joinToString("\n") { format(it) }
}
