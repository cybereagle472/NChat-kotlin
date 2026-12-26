package com.nchat.app.data.repository

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import com.nchat.app.data.model.UserProfile
import com.nchat.app.data.local.toSnapshot
import com.nchat.app.data.local.toUserProfile
import com.nchat.app.network.NChatApi
import com.nchat.app.network.TokenStore
import com.nchat.app.network.UserDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

/**
 * The signed-in account against the Rust backend (`GET/PATCH /users/me`).
 *
 * Edits are optimistic: the field changes in the UI immediately and the request follows on
 * [scope]. The avatar is re-encoded to PNG, uploaded through `POST /media/upload`, and its
 * URL stored on the account with `PATCH /users/me`, so every client sees the same photo.
 */
class RemoteProfileRepository(
    private val api: NChatApi,
    private val tokens: TokenStore,
    private val scope: CoroutineScope,
    /**
     * What this phone last knew of the account's own profile — see
     * [com.nchat.app.data.local.ProfileStore].
     *
     * Without it, every launch started the profile from the token identity alone: name, @handle
     * and photo were there, the "About" text and the @handle cooldown were not, so the screen
     * showed an empty bio and offered a name change the server refused with 429.
     */
    private val store: com.nchat.app.data.local.ProfileStore? = null
) : ProfileRepository {

    private val _profile = MutableStateFlow(keptProfile())

    /**
     * The best profile available before the server has said anything: the identity the token
     * store kept, with the last confirmed snapshot filling in what the token does not hold.
     */
    private fun keptProfile(): UserProfile {
        val fromToken = UserProfile(
            fullName = tokens.fullName.orEmpty(),
            handle = tokens.username?.takeIf { it.isNotBlank() }?.let { "@$it" }.orEmpty(),
            about = "",
            phoneNumber = "",
            usernameChangeAllowedAt = null,
            usernameLastChanged = null,
            // Straight from the last known identity, so the header/avatar shows the real photo
            // on the very first frame after a cold start instead of waiting for the network.
            avatarUrl = tokens.avatarUrl
        )
        val owner = tokens.userId?.takeIf { it.isNotBlank() } ?: return fromToken
        val kept = runCatching { store?.load(owner) }.getOrNull() ?: return fromToken
        val snapshot = kept.toUserProfile()
        return snapshot.copy(
            // The token identity is written by every sign-in and every confirmed profile, so it
            // is the fresher of the two where it has an answer at all.
            fullName = fromToken.fullName.ifBlank { snapshot.fullName },
            handle = fromToken.handle.ifBlank { snapshot.handle },
            avatarUrl = fromToken.avatarUrl ?: snapshot.avatarUrl
        )
    }
    override val profile: StateFlow<UserProfile> = _profile.asStateFlow()

    private val _avatar = MutableStateFlow<ImageBitmap?>(null)
    private var avatarOwnerId: String? = tokens.userId
    private val setupAndRefresh = Mutex()
    override val avatar: StateFlow<ImageBitmap?> = _avatar.asStateFlow()

    override suspend fun refresh() = setupAndRefresh.withLock {
        val userId = tokens.userId
        val remote = try {
            api.myProfile().profile
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (remote != null && userId != null && tokens.userId == userId && remote.id == userId) apply(remote)
    }

    override suspend fun isUsernameAvailable(username: String): Boolean {
        val value = username.trim().lowercase()
        if (value.length < 3) return false
        return api.usernameAvailable(value).available
    }

    override fun updateName(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        _profile.update { it.copy(fullName = trimmed) }
        push(fullName = trimmed)
    }

    override fun updateAbout(about: String) {
        val trimmed = about.trim()
        _profile.update { it.copy(about = trimmed) }
        push(bio = trimmed)
    }

    override fun updateUsername(username: String) {
        val sanitized = username.lowercase().filter { it.isLetterOrDigit() || it == '_' }
        if (sanitized.length < 3) return
        _profile.update { it.copy(handle = "@$sanitized") }
        push(username = sanitized)
    }

    override suspend fun changeUsername(username: String): UsernameChange {
        val clean = com.nchat.app.core.util.UsernamePolicy.sanitize(username)
        if (!com.nchat.app.core.util.UsernamePolicy.isValid(clean)) return UsernameChange.NotAllowed
        if (clean == _profile.value.handle.removePrefix("@")) return UsernameChange.Changed
        return try {
            val remote = api.updateMe(username = clean).profile
            when {
                remote == null -> UsernameChange.Failed
                remote.username?.lowercase() != clean -> UsernameChange.Failed
                else -> {
                    apply(remote)
                    UsernameChange.Changed
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (refused: com.nchat.app.network.ApiException) {
            when (refused.status) {
                409 -> UsernameChange.Taken
                429 -> UsernameChange.TooSoon(
                    com.nchat.app.core.util.UsernamePolicy.allowedAt(
                        _profile.value.usernameChangeAllowedAt,
                        _profile.value.usernameLastChanged
                    )
                )
                400 -> UsernameChange.NotAllowed
                else -> UsernameChange.Failed
            }
        } catch (_: IOException) {
            UsernameChange.Failed
        } catch (_: Exception) {
            UsernameChange.Failed
        }
    }

    override fun update(fullName: String, username: String, about: String) {
        val name = fullName.trim()
        val handle = username.trim().lowercase().filter { it.isLetterOrDigit() || it == '_' }
        val bio = about.trim()
        _profile.update {
            it.copy(
                fullName = name.ifEmpty { it.fullName },
                handle = if (handle.length >= 3) "@$handle" else it.handle,
                about = bio
            )
        }
        push(
            fullName = name.ifEmpty { null },
            username = handle.takeIf { it.length >= 3 },
            bio = bio
        )
    }

    override suspend fun completeSetup(
        fullName: String,
        username: String,
        about: String,
        image: ImageBitmap?
    ) = setupAndRefresh.withLock {
        val userId = tokens.userId ?: throw IOException("You are not signed in")
        val name = fullName.trim()
        val handle = username.trim().lowercase()
        val photoUrl = profileSetupAvatarUrl(image) { selectedImage ->
            val bytes = withContext(Dispatchers.IO) {
                ByteArrayOutputStream().use { sink ->
                    if (!selectedImage.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, sink)) {
                        throw IOException("Could not prepare the profile photo")
                    }
                    sink.toByteArray()
                }
            }
            api.uploadMedia("avatar.png", "image/png", bytes).url
        }
        val remote = api.updateMe(
            fullName = name,
            username = handle,
            bio = about.trim(),
            avatarUrl = photoUrl
        ).profile ?: throw IOException("The server did not confirm your profile")
        if (tokens.userId != userId || remote.id != userId || remote.fullName?.trim() != name ||
            remote.username?.lowercase() != handle || remote.avatarUrl.orEmpty() != photoUrl) {
            throw IOException("The server did not confirm your profile")
        }
        apply(remote)
        _avatar.value = image
    }

    override fun setAvatar(image: ImageBitmap?) {
        _avatar.value = image
        if (image == null) return
        val bytes = runCatching {
            ByteArrayOutputStream().use { sink ->
                image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, sink)
                sink.toByteArray()
            }
        }.getOrNull() ?: return

        scope.launch {
            // Per-avatar E2EE: encrypt bytes with a per-user profile key before upload so R2 never sees plaintext.
            val profileKey = com.nchat.app.network.E2eeProfile.newKey()
            val sealedAvatar = com.nchat.app.network.E2eeProfile.encrypt(profileKey, bytes) ?: bytes
            val media = runCatching { api.uploadMedia("avatar.png", "image/png", sealedAvatar) }.getOrNull()
                ?: return@launch
            val remote = runCatching { api.updateMe(avatarUrl = media.url) }.getOrNull()
            remote?.profile?.let { apply(it) }
            runCatching {
                val friends = com.nchat.app.data.ServiceLocator.friendRepository.friends.value.map { it.id }
                if (friends.isNotEmpty()) com.nchat.app.network.E2eeResourceKeys.distributeProfileKey(profileKey, friends)
                // Cache our own key locally so we can decrypt our avatar on this device without fetch.
                com.nchat.app.network.E2eeResourceKeys.putProfile(tokens.userId ?: "", profileKey)
            }
        }
    }

    private fun push(fullName: String? = null, username: String? = null, bio: String? = null) {
        scope.launch {
            val remote = runCatching {
                api.updateMe(fullName = fullName, username = username, bio = bio)
            }.getOrNull()
            // A rejected edit (username taken, empty patch) snaps the UI back to the server's
            // truth instead of leaving the optimistic value on screen.
            val authoritative = remote?.profile ?: runCatching { api.myProfile().profile }.getOrNull()
            if (authoritative != null) apply(authoritative)
        }
    }

    private fun apply(remote: UserDto) {
        if (avatarOwnerId != remote.id) {
            _avatar.value = null
            avatarOwnerId = remote.id
        }
        _profile.value = UserProfile(
            fullName = remote.fullName.orEmpty(),
            handle = remote.username?.takeIf { it.isNotBlank() }?.let { "@$it" }.orEmpty(),
            about = remote.bio.orEmpty(),
            phoneNumber = "",
            avatarUrl = remote.avatarUrl,
            usernameChangeAllowedAt = remote.usernameChangeAllowedAt,
            usernameLastChanged = remote.usernameLastChanged
        )
        tokens.saveIdentity(
            id = remote.id,
            email = remote.email,
            fullName = remote.fullName,
            username = remote.username,
            avatarUrl = remote.avatarUrl
        )
        // Only the server's confirmed answer is kept: an optimistic edit that may still be
        // refused must not come back at the next launch pretending to have worked.
        val confirmed = _profile.value.toSnapshot()
        scope.launch(Dispatchers.IO) { runCatching { store?.save(remote.id, confirmed) } }
    }
}
