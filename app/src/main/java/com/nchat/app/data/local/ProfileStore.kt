package com.nchat.app.data.local

import android.content.Context
import com.nchat.app.data.model.UserProfile
import com.nchat.app.network.LocalSeal
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The snapshot of your own profile this phone keeps.
 *
 * Edit profile was built from three things: the identity the token store remembered (name,
 * @handle, photo), and — for everything else — the answer to `GET /users/me`. Offline, or in the
 * second before that answer lands, the "About" field was therefore empty even though it had been
 * filled in, and the @handle cooldown looked expired so the app offered a change the server then
 * refused with 429. Nothing was wrong with the server; the screen simply had nothing to draw.
 *
 * This store is that something: the whole own profile — minus the phone number, which this
 * screen does not show and which nothing else reads — one sealed file per account.
 *
 * Rules, the same ones every store beside the encrypted history follows:
 * - **Sealed.** One file per account (`files/own-profile/<ownerId>.json`); with nothing to seal
 *   with, nothing is written and the screen simply starts from the token identity as before.
 * - **Per account, and gone with it.** A second sign-in can never read the first one's profile,
 *   and "log out and erase" removes it.
 * - **Only what the server confirmed.** Written from the server's answer, never from an
 *   optimistic edit that may still be refused, so a rejected change cannot come back at the next
 *   launch and pretend to have worked.
 */
class ProfileStore internal constructor(
    private val root: File,
    seal: () -> LocalSeal?
) {
    constructor(context: Context, seal: () -> LocalSeal?) :
        this(File(context.applicationContext.filesDir, "own-profile"), seal)

    /** One account's profile, as the server last confirmed it. */
    @Serializable
    data class Snapshot(
        val fullName: String = "",
        val handle: String = "",
        val about: String = "",
        val avatarUrl: String? = null,
        /** ISO timestamps exactly as the server sent them — see `UsernamePolicy`. */
        val usernameChangeAllowedAt: String? = null,
        val usernameLastChanged: String? = null,
        /** When this was written, for the log and for anything that wants to age it out. */
        val savedAt: Long = 0L
    )

    private val lock = Any()
    private val files = LocalFiles(seal)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun fileOf(ownerId: String): File = File(root, "$ownerId.json")

    private fun placeOf(ownerId: String): String = "own-profile:$ownerId"

    /** What this phone last knew of [ownerId]'s profile, or null when it kept nothing usable. */
    fun load(ownerId: String): Snapshot? = synchronized(lock) {
        if (ownerId.isBlank()) return null
        val stored = files.read(fileOf(ownerId), placeOf(ownerId)) as? Stored.Readable ?: return null
        val kept = runCatching { json.decodeFromString(Snapshot.serializer(), stored.text) }.getOrNull()
            ?: return null
        // A snapshot with nothing in it is not worth painting, and is not worth keeping either.
        if (kept.fullName.isBlank() && kept.handle.isBlank() && kept.about.isBlank()) return null
        kept
    }

    /** Replaces the kept profile for [ownerId]. False when nothing could be sealed or written. */
    fun save(ownerId: String, snapshot: Snapshot): Boolean = synchronized(lock) {
        if (ownerId.isBlank()) return false
        val kept = snapshot.copy(
            fullName = snapshot.fullName.take(MAX_TEXT),
            handle = snapshot.handle.take(MAX_HANDLE),
            about = snapshot.about.take(MAX_TEXT),
            savedAt = if (snapshot.savedAt > 0L) snapshot.savedAt else System.currentTimeMillis()
        )
        files.write(fileOf(ownerId), placeOf(ownerId), json.encodeToString(Snapshot.serializer(), kept))
    }

    /** Everything kept for one account — used by "log out and erase". */
    fun clear(ownerId: String): Boolean = synchronized(lock) {
        if (ownerId.isBlank()) return false
        runCatching { !fileOf(ownerId).exists() || fileOf(ownerId).delete() }.getOrDefault(false)
    }

    private companion object {
        /** A name or an "About" longer than this is not a profile anybody typed. */
        const val MAX_TEXT = 500
        const val MAX_HANDLE = 64
    }
}

/** The profile to paint from what was kept, when the server has not answered yet. */
fun ProfileStore.Snapshot.toUserProfile(): UserProfile = UserProfile(
    fullName = fullName,
    handle = handle,
    about = about,
    // Deliberately not part of the snapshot: the screen does not show it, nothing reads it.
    phoneNumber = "",
    avatarUrl = avatarUrl?.takeIf { it.isNotBlank() },
    usernameChangeAllowedAt = usernameChangeAllowedAt,
    usernameLastChanged = usernameLastChanged
)

/** What to keep of a profile the server has just confirmed. */
fun UserProfile.toSnapshot(savedAt: Long = 0L): ProfileStore.Snapshot = ProfileStore.Snapshot(
    fullName = fullName,
    handle = handle,
    about = about,
    avatarUrl = avatarUrl,
    usernameChangeAllowedAt = usernameChangeAllowedAt,
    usernameLastChanged = usernameLastChanged,
    savedAt = savedAt
)
