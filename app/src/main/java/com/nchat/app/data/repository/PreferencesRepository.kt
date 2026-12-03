package com.nchat.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.nchat.app.network.NChatApi
import com.nchat.app.network.PrivacySettingsDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Who may see a privacy-gated field, mirrored from `privacyService.ts`. */
enum class Visibility(val label: String) {
    Everyone("Everyone"),
    Contacts("My Contacts"),
    Nobody("Nobody");

    fun next(): Visibility = entries[(ordinal + 1) % entries.size]
}

data class PrivacySettings(
    val lastSeen: Visibility = Visibility.Everyone,
    val profilePhoto: Visibility = Visibility.Everyone,
    val about: Visibility = Visibility.Everyone,
    val status: Visibility = Visibility.Contacts,
    val readReceipts: Boolean = true,
    val onlineStatus: Boolean = true
)

data class NotificationSettings(
    val messages: Boolean = true,
    val calls: Boolean = true,
    val preview: Boolean = true,
    val sound: Boolean = true,
    val vibrate: Boolean = true,
    /**
     * Keep the realtime connection open while the app is in the background.
     *
     * This is what makes notifications arrive when NChat is not on screen, without Firebase:
     * the app holds one websocket to the same backend the UI uses, and lets the existing
     * [com.nchat.app.data.notifications.NcNotifications] path render the alert. Turning it off
     * costs nothing except that nothing arrives until the app is opened again.
     */
    val background: Boolean = true
)

/** Which light/dark mode the app renders in; device-local. */
enum class ThemeMode(val label: String, val subtitle: String) {
    System("System", "Matches your phone setting"),
    Light("Light", "Bright violet glass"),
    Dark("Dark", "Midnight aurora glass")
}

/** Visual style used whenever Dark Mode is active; device-local. */
enum class DarkStyle(val label: String, val subtitle: String) {
    Aurora("Obsidian Aurora", "Deep indigo glass with violet nebulae"),
    Amoled("AMOLED Black", "True pitch black with luminous violet rims")
}

data class AppearanceSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val darkStyle: DarkStyle = DarkStyle.Aurora
)

/**
 * Privacy tiers, notification switches, and device-local appearance preferences.
 *
 * Privacy is the backend's (`/privacy`) — it decides what other people's clients may see, so
 * it has to live on the server. Notifications and appearance are per-device by nature and stay local.
 */
interface PreferencesRepository {
    val privacy: StateFlow<PrivacySettings>
    val notifications: StateFlow<NotificationSettings>
    val appearance: StateFlow<AppearanceSettings>

    fun setLastSeen(value: Visibility)
    fun setProfilePhoto(value: Visibility)
    fun setAbout(value: Visibility)
    fun setStatus(value: Visibility)
    fun setReadReceipts(enabled: Boolean)
    fun setOnlineStatus(enabled: Boolean)

    /** Pulls the privacy tiers from the backend. */
    suspend fun refresh() = Unit

    fun setMessageNotifications(enabled: Boolean)
    fun setCallNotifications(enabled: Boolean)
    fun setShowPreview(enabled: Boolean)
    fun setSound(enabled: Boolean)
    fun setVibrate(enabled: Boolean)
    fun setBackgroundNotifications(enabled: Boolean)

    fun setThemeMode(mode: ThemeMode) = Unit
    fun setDarkStyle(style: DarkStyle) = Unit
}

class LocalPreferencesRepository(context: Context) : PreferencesRepository {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * A stored flag, whatever type it happens to be in.
     *
     * `SharedPreferences.getBoolean` throws `ClassCastException` when the key holds another
     * type, and one such key is enough to make the app unopenable (see `SecurePrefs`). A
     * missing or unreadable flag falls back to the default instead.
     */
    private fun flag(key: String, default: Boolean): Boolean =
        runCatching { prefs.getBoolean(key, default) }.getOrDefault(default)

    private val _privacy = MutableStateFlow(
        PrivacySettings(
            lastSeen = prefs.visibility(KEY_LAST_SEEN, Visibility.Everyone),
            profilePhoto = prefs.visibility(KEY_PROFILE_PHOTO, Visibility.Everyone),
            about = prefs.visibility(KEY_ABOUT, Visibility.Everyone),
            status = prefs.visibility(KEY_STATUS, Visibility.Contacts),
            readReceipts = flag(KEY_READ_RECEIPTS, true),
            onlineStatus = flag(KEY_ONLINE_STATUS, true)
        )
    )
    override val privacy: StateFlow<PrivacySettings> = _privacy.asStateFlow()

    private val _notifications = MutableStateFlow(
        NotificationSettings(
            messages = flag(KEY_NOTIF_MESSAGES, true),
            calls = flag(KEY_NOTIF_CALLS, true),
            preview = flag(KEY_NOTIF_PREVIEW, true),
            sound = flag(KEY_NOTIF_SOUND, true),
            vibrate = flag(KEY_NOTIF_VIBRATE, true),
            background = flag(KEY_NOTIF_BACKGROUND, true)
        )
    )
    override val notifications: StateFlow<NotificationSettings> = _notifications.asStateFlow()

    private val _appearance = MutableStateFlow(
        AppearanceSettings(
            themeMode = runCatching { prefs.getString(KEY_THEME_MODE, null)?.let(ThemeMode::valueOf) }.getOrNull()
                ?: ThemeMode.System,
            darkStyle = runCatching { prefs.getString(KEY_DARK_STYLE, null)?.let(DarkStyle::valueOf) }.getOrNull()
                ?: DarkStyle.Aurora
        )
    )
    override val appearance: StateFlow<AppearanceSettings> = _appearance.asStateFlow()

    override fun setLastSeen(value: Visibility) {
        prefs.edit().putString(KEY_LAST_SEEN, value.name).apply()
        _privacy.update { it.copy(lastSeen = value) }
    }

    override fun setProfilePhoto(value: Visibility) {
        prefs.edit().putString(KEY_PROFILE_PHOTO, value.name).apply()
        _privacy.update { it.copy(profilePhoto = value) }
    }

    override fun setAbout(value: Visibility) {
        prefs.edit().putString(KEY_ABOUT, value.name).apply()
        _privacy.update { it.copy(about = value) }
    }

    override fun setStatus(value: Visibility) {
        prefs.edit().putString(KEY_STATUS, value.name).apply()
        _privacy.update { it.copy(status = value) }
    }

    override fun setReadReceipts(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_READ_RECEIPTS, enabled).apply()
        _privacy.update { it.copy(readReceipts = enabled) }
    }

    override fun setOnlineStatus(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ONLINE_STATUS, enabled).apply()
        _privacy.update { it.copy(onlineStatus = enabled) }
    }

    override fun setMessageNotifications(enabled: Boolean) =
        updateNotifications(KEY_NOTIF_MESSAGES, enabled) { it.copy(messages = enabled) }

    override fun setCallNotifications(enabled: Boolean) =
        updateNotifications(KEY_NOTIF_CALLS, enabled) { it.copy(calls = enabled) }

    override fun setShowPreview(enabled: Boolean) =
        updateNotifications(KEY_NOTIF_PREVIEW, enabled) { it.copy(preview = enabled) }

    override fun setSound(enabled: Boolean) =
        updateNotifications(KEY_NOTIF_SOUND, enabled) { it.copy(sound = enabled) }

    override fun setVibrate(enabled: Boolean) =
        updateNotifications(KEY_NOTIF_VIBRATE, enabled) { it.copy(vibrate = enabled) }

    override fun setBackgroundNotifications(enabled: Boolean) =
        updateNotifications(KEY_NOTIF_BACKGROUND, enabled) { it.copy(background = enabled) }

    private fun updateNotifications(
        key: String,
        enabled: Boolean,
        transform: (NotificationSettings) -> NotificationSettings
    ) {
        prefs.edit().putBoolean(key, enabled).apply()
        _notifications.update(transform)
    }

    private fun SharedPreferences.visibility(key: String, fallback: Visibility): Visibility =
        getString(key, null)?.let { name ->
            Visibility.entries.firstOrNull { it.name == name }
        } ?: fallback

    private companion object {
        const val PREFS = "nchat_prefs"
        const val KEY_LAST_SEEN = "privacy_last_seen"
        const val KEY_PROFILE_PHOTO = "privacy_profile_photo"
        const val KEY_ABOUT = "privacy_about"
        const val KEY_STATUS = "privacy_status"
        const val KEY_READ_RECEIPTS = "privacy_read_receipts"
        const val KEY_ONLINE_STATUS = "privacy_online_status"
        const val KEY_NOTIF_MESSAGES = "notif_messages"
        const val KEY_NOTIF_CALLS = "notif_calls"
        const val KEY_NOTIF_PREVIEW = "notif_preview"
        const val KEY_NOTIF_SOUND = "notif_sound"
        const val KEY_NOTIF_VIBRATE = "notif_vibrate"
        const val KEY_NOTIF_BACKGROUND = "notif_background"
        const val KEY_THEME_MODE = "appearance_theme_mode"
        const val KEY_DARK_STYLE = "appearance_dark_style"
    }

    override fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _appearance.update { it.copy(themeMode = mode) }
    }

    override fun setDarkStyle(style: DarkStyle) {
        prefs.edit().putString(KEY_DARK_STYLE, style.name).apply()
        _appearance.update { it.copy(darkStyle = style) }
    }
}

/**
 * Privacy tiers from `GET/PATCH /privacy`; notification switches stay device-local, because
 * the reference has no server-side notification preferences either.
 */
class RemotePreferencesRepository(
    context: Context,
    private val api: NChatApi,
    private val scope: CoroutineScope
) : PreferencesRepository {

    private val local = LocalPreferencesRepository(context)

    /*
     * Seeded from the device, not from the defaults.
     *
     * The pane used to show "Everyone / on" until `/privacy` answered, which is not just a
     * flicker: offline it never answered at all, so the privacy screen claimed the user's
     * details were visible to everyone when they had set them to Nobody. The last server answer
     * is mirrored to SharedPreferences for exactly this launch.
     */
    private val _privacy = MutableStateFlow(local.privacy.value)
    override val privacy: StateFlow<PrivacySettings> = _privacy.asStateFlow()

    override val notifications: StateFlow<NotificationSettings> = local.notifications
    override val appearance: StateFlow<AppearanceSettings> = local.appearance

    init {
        scope.launch { runCatching { refresh() } }
    }

    override suspend fun refresh() {
        val remote = runCatching { api.privacySettings().settings }.getOrNull() ?: return
        val model = remote.toPrivacySettings()
        _privacy.value = model
        mirrorToLocal(model)
    }

    override fun setLastSeen(value: Visibility) {
        _privacy.update { it.copy(lastSeen = value) }
        local.setLastSeen(value)
        push(lastSeen = value)
    }

    override fun setProfilePhoto(value: Visibility) {
        _privacy.update { it.copy(profilePhoto = value) }
        local.setProfilePhoto(value)
        push(profilePhoto = value)
    }

    override fun setAbout(value: Visibility) {
        _privacy.update { it.copy(about = value) }
        local.setAbout(value)
        push(about = value)
    }

    override fun setStatus(value: Visibility) {
        _privacy.update { it.copy(status = value) }
        local.setStatus(value)
        push(status = value)
    }

    override fun setReadReceipts(enabled: Boolean) {
        _privacy.update { it.copy(readReceipts = enabled) }
        local.setReadReceipts(enabled)
        push(readReceipts = enabled)
    }

    override fun setOnlineStatus(enabled: Boolean) {
        _privacy.update { it.copy(onlineStatus = enabled) }
        local.setOnlineStatus(enabled)
        push(onlineStatus = enabled)
    }

    override fun setMessageNotifications(enabled: Boolean) = local.setMessageNotifications(enabled)
    override fun setCallNotifications(enabled: Boolean) = local.setCallNotifications(enabled)
    override fun setShowPreview(enabled: Boolean) = local.setShowPreview(enabled)
    override fun setSound(enabled: Boolean) = local.setSound(enabled)
    override fun setVibrate(enabled: Boolean) = local.setVibrate(enabled)
    override fun setBackgroundNotifications(enabled: Boolean) = local.setBackgroundNotifications(enabled)
    override fun setThemeMode(mode: ThemeMode) = local.setThemeMode(mode)
    override fun setDarkStyle(style: DarkStyle) = local.setDarkStyle(style)

    private fun push(
        lastSeen: Visibility? = null,
        profilePhoto: Visibility? = null,
        about: Visibility? = null,
        status: Visibility? = null,
        readReceipts: Boolean? = null,
        onlineStatus: Boolean? = null
    ) {
        scope.launch {
            val response = runCatching {
                api.updatePrivacy(
                    lastSeenVisibility = lastSeen?.wire(),
                    profilePhotoVisibility = profilePhoto?.wire(),
                    aboutVisibility = about?.wire(),
                    statusVisibility = status?.wire(),
                    readReceipts = readReceipts,
                    onlineStatusEnabled = onlineStatus
                )
            }.getOrNull()
            // Snap back to the server's truth if the write was rejected.
            response?.settings?.let { accepted ->
                val model = accepted.toPrivacySettings()
                _privacy.value = model
                mirrorToLocal(model)
            }
        }
    }

    /** Keeps the device copy in step with whatever the server has agreed to. */
    private fun mirrorToLocal(settings: PrivacySettings) {
        local.setLastSeen(settings.lastSeen)
        local.setProfilePhoto(settings.profilePhoto)
        local.setAbout(settings.about)
        local.setStatus(settings.status)
        local.setReadReceipts(settings.readReceipts)
        local.setOnlineStatus(settings.onlineStatus)
    }
}

internal fun PrivacySettingsDto.toPrivacySettings(): PrivacySettings = PrivacySettings(
    lastSeen = lastSeenVisibility.toVisibility(Visibility.Everyone),
    profilePhoto = profilePhotoVisibility.toVisibility(Visibility.Everyone),
    about = aboutVisibility.toVisibility(Visibility.Everyone),
    status = statusVisibility.toVisibility(Visibility.Contacts),
    readReceipts = showsReadReceipts,
    onlineStatus = showsOnlineStatus
)

internal fun String.toVisibility(fallback: Visibility): Visibility = when (this) {
    "everyone" -> Visibility.Everyone
    "contacts" -> Visibility.Contacts
    "nobody" -> Visibility.Nobody
    else -> fallback
}

internal fun Visibility.wire(): String = when (this) {
    Visibility.Everyone -> "everyone"
    Visibility.Contacts -> "contacts"
    Visibility.Nobody -> "nobody"
}
