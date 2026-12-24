package com.nchat.app.data

import android.graphics.Bitmap
import com.nchat.app.data.local.AvatarStore
import com.nchat.app.network.MediaCacheKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

/**
 * The bridge between Coil and the sealed avatar store.
 *
 * Coil keeps its own disk cache in `cacheDir`, plaintext and shared by every account; that is
 * fine for the posters of a conversation (they are already sealed media) but not for the faces
 * of the people you talk to, and it disappears whenever the system clears the cache. So for
 * avatars:
 *
 * - **reads** go through [read], which is handed to the image loader and answers from the sealed
 *   store before any network request is made (`AvatarImageInterceptor`);
 * - **writes** happen after a successful load ([keep]), so only what actually arrived and could
 *   be decoded is stored — no half-downloaded file can ever become an "avatar".
 *
 * Everything here is best-effort: a store that is missing, locked, full or slow is a picture
 * that loads from the network as before, never an error the screens have to handle.
 */
object AvatarCache {

    /** The store, once the service locator has one. Null in tests and before start-up. */
    @Volatile private var store: AvatarStore? = null

    /** Whose pictures these are; the account is asked on every call, never captured once. */
    @Volatile private var owner: () -> String? = { null }

    /** Where a stored picture is written from — IO, because encoding and sealing are not free. */
    @Volatile private var scope: kotlinx.coroutines.CoroutineScope? = null

    fun install(
        store: AvatarStore,
        owner: () -> String?,
        scope: kotlinx.coroutines.CoroutineScope
    ) {
        this.store = store
        this.owner = owner
        this.scope = scope
    }

    /**
     * The kept picture for [url], or null when there is none.
     *
     * Called from Coil's interceptor, on its IO dispatcher, for every image; a URL that is not an
     * avatar simply has no file and costs one `isFile` check.
     */
    fun read(url: String): ByteArray? {
        val kept = store ?: return null
        val me = owner()?.takeIf { it.isNotBlank() } ?: return null
        if (url.isBlank()) return null
        return runCatching { kept.read(me, MediaCacheKeys.stableAvatarKey(url)) }.getOrNull()
    }

    /**
     * Keeps what has just been loaded, if it is an avatar this phone can use.
     *
     * Skips the work when the picture is already there (the common case: every recomposition
     * of a row loads from Coil's memory cache and calls this).
     */
    fun keep(url: String, drawable: android.graphics.drawable.Drawable?) {
        val bitmap = (drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
        if (bitmap == null || url.isBlank()) return
        val kept = store ?: return
        val me = owner()?.takeIf { it.isNotBlank() } ?: return
        val key = MediaCacheKeys.stableAvatarKey(url)
        if (runCatching { kept.has(me, key) }.getOrDefault(true)) return
        val job = scope ?: return
        job.launch(Dispatchers.IO) {
            val png = runCatching {
                ByteArrayOutputStream().use { sink ->
                    val scaled = if (bitmap.width > MAX_PIXELS || bitmap.height > MAX_PIXELS) {
                        val ratio = MAX_PIXELS.toFloat() / maxOf(bitmap.width, bitmap.height)
                        Bitmap.createScaledBitmap(
                            bitmap,
                            (bitmap.width * ratio).toInt().coerceAtLeast(1),
                            (bitmap.height * ratio).toInt().coerceAtLeast(1),
                            true
                        )
                    } else {
                        bitmap
                    }
                    if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, sink)) return@use null
                    sink.toByteArray()
                }
            }.getOrNull() ?: return@launch
            runCatching { kept.save(me, key, png) }
        }
    }

    /** A display picture is a thumbnail; anything larger is scaled before it is stored. */
    private const val MAX_PIXELS = 320
}
