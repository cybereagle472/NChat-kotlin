package com.nchat.app.data.media

import android.content.Context
import kotlinx.serialization.Serializable

@Serializable
data class AutoDownloadPrefs(
    val photosOnWifi: Boolean = true,
    val photosOnMobile: Boolean = true,
    val videosOnWifi: Boolean = false,
    val videosOnMobile: Boolean = false,
    val documentsOnWifi: Boolean = true,
    val documentsOnMobile: Boolean = false,
    val audioOnWifi: Boolean = true,
    val audioOnMobile: Boolean = true
)

/** Simple prefs wrapper (SharedPreferences JSON). */
object MediaAutoDownloadPrefsStore {
    private const val KEY = "media_auto_download"

    fun load(context: Context): AutoDownloadPrefs = runCatching {
        val s = context.getSharedPreferences("nchat_media_prefs", Context.MODE_PRIVATE).getString(KEY, null) ?: return AutoDownloadPrefs()
        kotlinx.serialization.json.Json.decodeFromString(AutoDownloadPrefs.serializer(), s)
    }.getOrDefault(AutoDownloadPrefs())

    fun save(context: Context, prefs: AutoDownloadPrefs) {
        val s = kotlinx.serialization.json.Json.encodeToString(AutoDownloadPrefs.serializer(), prefs)
        context.getSharedPreferences("nchat_media_prefs", Context.MODE_PRIVATE).edit().putString(KEY, s).apply()
    }

    fun shouldAutoDownload(prefs: AutoDownloadPrefs, category: MediaCategory, isWifi: Boolean, isRoaming: Boolean): Boolean {
        if (isRoaming) return false
        return when (category) {
            MediaCategory.Images, MediaCategory.Gifs -> if (isWifi) prefs.photosOnWifi else prefs.photosOnMobile
            MediaCategory.Videos -> if (isWifi) prefs.videosOnWifi else prefs.videosOnMobile
            MediaCategory.Documents -> if (isWifi) prefs.documentsOnWifi else prefs.documentsOnMobile
            MediaCategory.Audio, MediaCategory.VoiceNotes -> if (isWifi) prefs.audioOnWifi else prefs.audioOnMobile
            else -> if (isWifi) prefs.photosOnWifi else prefs.photosOnMobile
        }
    }
}
