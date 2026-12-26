package com.nchat.app.data.local

import android.content.Context
import com.nchat.app.data.model.DisappearingTimer
import com.nchat.app.network.LocalSeal
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The settings a chat carries that are not part of the chat itself.
 *
 * Today that is the disappearing-messages timer: it lives on the server, so it is fetched when
 * the chat is opened — and until that answer lands (and forever, offline) the chat was drawn as
 * if it had no timer at all. The banner never appeared and the info sheet said "Off" for a chat
 * that deletes messages after 7 days, which is the one wrong answer this feature must not give.
 *
 * So the last confirmed timer per chat is kept here: a sealed file per account, bounded, erased
 * with the account. Only the server's answers are written — a change that was refused, or made
 * offline and never landed, is never remembered as if it had happened.
 *
 * Rules, the same ones every store beside the encrypted history follows: sealed, per account,
 * bounded, and never a source of truth — a live answer always replaces what is kept.
 */
class ChatSettingsStore internal constructor(
    private val root: File,
    seal: () -> LocalSeal?
) {
    constructor(context: Context, seal: () -> LocalSeal?) :
        this(File(context.applicationContext.filesDir, "chat-settings"), seal)

    private val lock = Any()
    private val files = LocalFiles(seal)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = MapSerializer(String.serializer(), Int.serializer())

    private fun fileOf(ownerId: String): File = File(root, "$ownerId.json")

    private fun placeOf(ownerId: String): String = "chat-settings:$ownerId"

    /** Timer seconds per chat id, as this phone last saw them confirmed. */
    fun load(ownerId: String): Map<String, Int> = synchronized(lock) {
        if (ownerId.isBlank()) return emptyMap()
        val stored = files.read(fileOf(ownerId), placeOf(ownerId)) as? Stored.Readable ?: return emptyMap()
        runCatching { json.decodeFromString(serializer, stored.text) }
            .getOrDefault(emptyMap())
            .filterKeys { it.isNotBlank() }
    }

    /** The same map, already resolved to the enum the screens draw. */
    fun timers(ownerId: String): Map<String, DisappearingTimer> =
        load(ownerId).mapValues { (_, seconds) -> DisappearingTimer.fromSeconds(seconds) }

    /** Replaces the whole map for [ownerId]. False when nothing could be sealed or written. */
    fun save(ownerId: String, seconds: Map<String, Int>): Boolean = synchronized(lock) {
        if (ownerId.isBlank()) return false
        val kept = seconds
            .filterKeys { it.isNotBlank() }
            .mapValues { (_, value) -> value.coerceAtLeast(0) }
            .entries
            // Bounded: the chats whose timer is not "off" are the ones worth remembering, and
            // a phone with more than [MAX_CHATS] of them is not a phone.
            .take(MAX_CHATS)
            .associate { it.key to it.value }
        files.write(fileOf(ownerId), placeOf(ownerId), json.encodeToString(serializer, kept))
    }

    /** Everything kept for one account — used by "log out and erase". */
    fun clear(ownerId: String): Boolean = synchronized(lock) {
        if (ownerId.isBlank()) return false
        runCatching { !fileOf(ownerId).exists() || fileOf(ownerId).delete() }.getOrDefault(false)
    }

    private companion object {
        const val MAX_CHATS = 500
    }
}
