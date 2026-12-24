package com.nchat.app.core.util

import com.nchat.app.data.model.StatusUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What an inbox bubble shows about the status a reply answers.
 *
 * The rule under test is honesty: a preview is drawn only when this phone actually holds the
 * update. An expired status, a deleted one, or a message that arrived on a phone that never saw
 * it falls back to the plain kind label instead of a broken box.
 */
class StatusReplyPreviewTest {

    private val now = 1_000_000L

    private fun status(
        id: String = "s1",
        type: String = "text",
        caption: String = "GM guys",
        expiresAt: Long = now + 60_000,
        thumbnailUrl: String? = null,
        contentUrl: String? = null,
        e2ee: Boolean = false
    ) = StatusUpdate(
        id = id,
        authorName = "USA",
        authorId = "user-9",
        caption = caption,
        timestamp = now - 1_000,
        viewed = true,
        contentType = type,
        thumbnailUrl = thumbnailUrl,
        contentUrl = contentUrl,
        expiresAt = expiresAt,
        e2ee = e2ee
    )

    @Test
    fun aMissingStatusFallsBackToTheKindLabel() {
        val preview = statusReplyPreviewFor(status = null, fallbackType = "image", nowMs = now)
        assertEquals(StatusReplyPreview.Kind.Photo, preview.kind)
        assertEquals("", preview.text)
        assertNull(preview.posterUrl)
        assertFalse(preview.hasContent)
    }

    @Test
    fun anUnknownFallbackTypeIsStillJustALabel() {
        val preview = statusReplyPreviewFor(status = null, fallbackType = null, nowMs = now)
        assertEquals(StatusReplyPreview.Kind.Unknown, preview.kind)
        assertFalse(preview.hasContent)
    }

    @Test
    fun aTextStatusShowsTheOriginalWords() {
        val preview = statusReplyPreviewFor(status(), fallbackType = "text", nowMs = now)
        assertEquals(StatusReplyPreview.Kind.Text, preview.kind)
        assertEquals("GM guys", preview.text)
        assertNull(preview.posterUrl)
        assertEquals("user-9", preview.ownerId)
        assertTrue(preview.hasContent)
    }

    @Test
    fun aLongTextStatusIsCutForTheBubble() {
        val long = "a".repeat(STATUS_REPLY_TEXT_LIMIT + 50)
        val preview = statusReplyPreviewFor(status(caption = long), "text", now)
        assertEquals(STATUS_REPLY_TEXT_LIMIT + 1, preview.text.length)
        assertTrue(preview.text.endsWith("…"))
    }

    @Test
    fun whitespaceOnlyTextHasNothingToShow() {
        val preview = statusReplyPreviewFor(status(caption = "   \n  "), "text", now)
        assertEquals("", preview.text)
        assertFalse(preview.hasContent)
    }

    @Test
    fun aPhotoPrefersItsThumbnailOverTheFullPicture() {
        val preview = statusReplyPreviewFor(
            status(type = "image", thumbnailUrl = "https://cdn/thumb.jpg", contentUrl = "https://cdn/full.jpg"),
            "image",
            now
        )
        assertEquals(StatusReplyPreview.Kind.Photo, preview.kind)
        assertEquals("https://cdn/thumb.jpg", preview.posterUrl)
        assertTrue(preview.hasContent)
    }

    @Test
    fun aPhotoWithoutAThumbnailStillUsesThePictureItself() {
        val preview = statusReplyPreviewFor(
            status(type = "image", contentUrl = "https://cdn/full.jpg"),
            "image",
            now
        )
        assertEquals("https://cdn/full.jpg", preview.posterUrl)
    }

    @Test
    fun aVideoOnlyEverUsesItsThumbnail() {
        // Pointing the image loader at the .mp4 would download the clip and fail to decode it.
        val withThumb = statusReplyPreviewFor(
            status(type = "video", thumbnailUrl = "https://cdn/poster.jpg", contentUrl = "https://cdn/clip.mp4"),
            "video",
            now
        )
        assertEquals(StatusReplyPreview.Kind.Video, withThumb.kind)
        assertEquals("https://cdn/poster.jpg", withThumb.posterUrl)

        val withoutThumb = statusReplyPreviewFor(
            status(type = "video", contentUrl = "https://cdn/clip.mp4"),
            "video",
            now
        )
        assertNull(withoutThumb.posterUrl)
        assertFalse(withoutThumb.hasContent)
    }

    @Test
    fun theSealedFlagTravelsSoTheBubbleKnowsThePosterIsCiphertext() {
        val sealed = statusReplyPreviewFor(
            status(type = "image", thumbnailUrl = "https://cdn/thumb.enc", e2ee = true),
            "image",
            now
        )
        assertTrue(sealed.sealed)
        val plain = statusReplyPreviewFor(
            status(type = "image", thumbnailUrl = "https://cdn/thumb.jpg", e2ee = false),
            "image",
            now
        )
        assertFalse(plain.sealed)
    }

    @Test
    fun anExpiredStatusKeepsItsLabelAndLosesItsContent() {
        val preview = statusReplyPreviewFor(
            status(type = "image", thumbnailUrl = "https://cdn/thumb.jpg", expiresAt = now - 1),
            "image",
            now
        )
        assertEquals(StatusReplyPreview.Kind.Photo, preview.kind)
        assertTrue(preview.expired)
        assertNull(preview.posterUrl)
        assertFalse(preview.hasContent)

        val text = statusReplyPreviewFor(status(caption = "gone", expiresAt = now - 5), "text", now)
        assertEquals("", text.text)
        assertTrue(text.expired)
    }

    @Test
    fun anUpdateWithNoExpiryOnTheRowIsNotTreatedAsExpired() {
        // Older rows carry no expires_at at all; they must not be labelled expired.
        val preview = statusReplyPreviewFor(status(expiresAt = 0L), "text", now)
        assertFalse(preview.expired)
        assertEquals("GM guys", preview.text)
    }

    @Test
    fun theTypeSentBackToTheServerIsOneItAccepts() {
        // The messages endpoint rejects any status_type but these three.
        assertEquals("text", statusMessageTypeFor("text"))
        assertEquals("image", statusMessageTypeFor("image"))
        assertEquals("image", statusMessageTypeFor("photo"))
        assertEquals("video", statusMessageTypeFor("VIDEO"))
        assertEquals("text", statusMessageTypeFor(null))
        assertEquals("text", statusMessageTypeFor("poll"))
    }

    @Test
    fun theServerTypeSpellingsAllMap() {
        assertEquals(StatusReplyPreview.Kind.Text, statusKindOf("text"))
        assertEquals(StatusReplyPreview.Kind.Photo, statusKindOf("image"))
        assertEquals(StatusReplyPreview.Kind.Photo, statusKindOf("photo"))
        assertEquals(StatusReplyPreview.Kind.Video, statusKindOf(" Video "))
        assertEquals(StatusReplyPreview.Kind.Unknown, statusKindOf(null))
        assertEquals(StatusReplyPreview.Kind.Unknown, statusKindOf("poll"))
    }

    // ---------------------------------------------------------------- the kept preview

    private fun kept(
        id: String = "s1",
        text: String = "GM guys",
        type: String = "text",
        hasPoster: Boolean = false
    ) = StatusSnapshot(
        statusId = id,
        text = text,
        authorName = "USA",
        type = type,
        hasPoster = hasPoster,
        savedAt = now
    )

    @Test
    fun aDeletedStatusStillShowsTheWordsThisPhoneKept() {
        val preview = statusReplyPreviewFor(
            status = null,
            fallbackType = "text",
            nowMs = now,
            snapshot = kept()
        )
        assertEquals("GM guys", preview.text)
        assertTrue(preview.fromSnapshot)
        assertFalse("it must not offer to open what is gone", preview.available)
        assertTrue(preview.hasContent)
    }

    @Test
    fun aDeletedPhotoStatusStillShowsTheThumbnailThisPhoneKept() {
        val preview = statusReplyPreviewFor(
            status = null,
            fallbackType = "image",
            nowMs = now,
            snapshot = kept(text = "", type = "image", hasPoster = true)
        )
        assertEquals(StatusReplyPreview.Kind.Photo, preview.kind)
        assertTrue(preview.posterInStore)
        assertTrue(preview.fromSnapshot)
        assertFalse(preview.available)
        assertNull("a kept poster is bytes, not an address", preview.posterUrl)
        assertTrue(preview.hasContent)
    }

    @Test
    fun anExpiredStatusKeepsThePreviewItHad() {
        val preview = statusReplyPreviewFor(
            status = status(type = "image", thumbnailUrl = "https://cdn/thumb.jpg", expiresAt = now - 1),
            fallbackType = "image",
            nowMs = now,
            snapshot = kept(text = "", type = "image", hasPoster = true)
        )
        assertTrue(preview.expired)
        assertTrue(preview.fromSnapshot)
        assertTrue(preview.posterInStore)
        assertFalse(preview.available)
        assertNull("the address of a gone update is not handed to an image loader", preview.posterUrl)
    }

    @Test
    fun aLiveStatusIsPreferredOverTheKeptPreviewAndCanBeOpened() {
        val preview = statusReplyPreviewFor(
            status = status(caption = "live words"),
            fallbackType = "text",
            nowMs = now,
            snapshot = kept(text = "kept words")
        )
        assertEquals("live words", preview.text)
        assertTrue(preview.available)
        assertFalse(preview.fromSnapshot)
    }

    @Test
    fun theKindSurvivesEvenWhenTheMessageOnlyCarriedAnUnknownType() {
        // The message's own status_type is what the server accepted; the snapshot knows what the
        // update really was, and a deleted one is described from that.
        val preview = statusReplyPreviewFor(
            status = null,
            fallbackType = null,
            nowMs = now,
            snapshot = kept(text = "", type = "video", hasPoster = true)
        )
        assertEquals(StatusReplyPreview.Kind.Video, preview.kind)
    }

    @Test
    fun nothingKeptAndNothingLiveIsStillJustALabel() {
        val preview = statusReplyPreviewFor(null, "image", now, snapshot = null)
        assertEquals(StatusReplyPreview.Kind.Photo, preview.kind)
        assertFalse(preview.available)
        assertFalse(preview.fromSnapshot)
        assertFalse(preview.hasContent)
    }

    @Test
    fun aSnapshotWorthKeepingIsBuiltFromALiveUpdate() {
        val live = status(caption = "  GM guys  ")
        val snapshot = statusSnapshotOf(live, now, hasPoster = false)
        assertTrue(snapshot != null)
        assertEquals("s1", snapshot!!.statusId)
        assertEquals("GM guys", snapshot.text)
        assertEquals("USA", snapshot.authorName)
        assertEquals("text", snapshot.type)
        assertEquals(now, snapshot.savedAt)
    }

    @Test
    fun aPhotoSnapshotKeepsTheFactOfItsThumbnailAndNoText() {
        val snapshot = statusSnapshotOf(status(type = "image", caption = "ignored"), now, hasPoster = true)
        assertTrue(snapshot != null)
        assertEquals("image", snapshot!!.type)
        assertEquals("", snapshot.text)
        assertTrue(snapshot.hasPoster)
    }

    @Test
    fun anExpiredOrEmptyUpdateIsNotWorthKeeping() {
        assertNull(statusSnapshotOf(status(expiresAt = now - 1), now, hasPoster = true))
        assertNull(statusSnapshotOf(status(caption = "   "), now, hasPoster = false))
    }
}
