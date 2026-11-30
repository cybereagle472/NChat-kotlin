package com.nchat.app.data.repository

import androidx.compose.ui.graphics.ImageBitmap
import com.nchat.app.data.model.UserProfile
import kotlinx.coroutines.flow.StateFlow

/**
 * The signed-in user's own profile. Text fields live in [profile]; a picked-and-cropped
 * photo lives in [avatar] (null uses the built-in default avatar).
 */
interface ProfileRepository {
    val profile: StateFlow<UserProfile>
    val avatar: StateFlow<ImageBitmap?>
    fun updateName(name: String)
    fun updateAbout(about: String)
    fun updateUsername(username: String)
    fun update(fullName: String, username: String, about: String)
    fun setAvatar(image: ImageBitmap?)

    /** Save onboarding to the server; throws on failure so setup remains open for retry. */
    suspend fun completeSetup(fullName: String, username: String, about: String, image: ImageBitmap?)

    /** Pulls the account from the backend. */
    suspend fun refresh() = Unit

    /** `GET /users/username-available` — the live availability check on the setup screen. */
    suspend fun isUsernameAvailable(username: String): Boolean = true

    /**
     * Changes the @handle, and says **why** when the server refuses.
     *
     * Deliberately not optimistic like [updateName] and [updateAbout]: a handle is unique and can
     * be changed once a week, and a value that appears on screen and snaps back a second later —
     * with no explanation — is the frustrating surface this app does not do. The caller shows the
     * answer, and the profile flow updates when the server confirms.
     */
    suspend fun changeUsername(username: String): UsernameChange = UsernameChange.Failed
}

/** The possible answers to a username change. */
sealed interface UsernameChange {
    /** The server took it; [com.nchat.app.data.model.UserProfile] now carries the new handle. */
    data object Changed : UsernameChange

    /** Somebody already has it. Uniqueness is the server's, not the phone's. */
    data object Taken : UsernameChange

    /** Too soon: a username can be changed once every 7 days. */
    data class TooSoon(val allowedAtMillis: Long?) : UsernameChange

    /** Too short, too long, or containing something a handle may not contain. */
    data object NotAllowed : UsernameChange

    /** No network, no session, or the server answered something unexpected. */
    data object Failed : UsernameChange
}
