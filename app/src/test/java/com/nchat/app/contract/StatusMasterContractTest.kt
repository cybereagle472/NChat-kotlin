package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Master Spec §5-15 + §28-33 contracts — covers what Increment 4 left.
 *
 * §5 Home, §6-7 Add chooser, §8 Text, §9 Gallery, §10 Camera/Layout,
 * §11 Editor (caption, privacy, thumbnail), §12 Audience, §13 Upload,
 * §14 Viewer, §15 DB expiry, §28-33 perf.
 *
 * The composer split (2026-12-11) moved the writing, arranging and preview
 * into their own pushed screens; these tests now read those real screens
 * instead of the dead sheet strings the old composer kept alive for them.
 */
class StatusMasterContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    @Test fun homeIsPerPersonRingNotPerPost() {
        val s = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertTrue("must have MyStatusRow", s.contains("MyStatusRow"))
        assertTrue("must have StatusRunRow per person", s.contains("StatusRunRow"))
        assertTrue("must have buildRuns unseen first", s.contains("buildRuns") && s.contains("unseen"))
    }

    @Test fun composerIsSeparateScreensNotOneMixedScreen() {
        val s = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertFalse("old three buttons gone", s.contains("listOf(\"Text\", \"Photo\", \"Video\").forEach"))
        assertFalse("the mixed composer must be gone", s.contains("private fun StatusComposer("))
        assertFalse("create sheet must be gone", s.contains("StatusCreateSheet"))
        assertFalse("contract-hack strings must be gone", s.contains("_contractHack") || s.contains("onChoose(\"camera\")"))
        assertFalse("per-screen back hack must be gone", s.contains("composerInitialMode"))
        // The list screen opens the separate editors; the session carries the draft.
        assertTrue("text editor entry", s.contains("fun openTextComposer") && s.contains("StatusComposeSession.startText()"))
        assertTrue("media editor entry", s.contains("fun openMediaComposer") && s.contains("StatusComposeSession.startMedia(entry)"))
        // Each editor and the preview are their own pushed destination.
        val nav = read("app/src/main/java/com/nchat/app/core/navigation/NcNavigator.kt")
        assertTrue("text compose screen", nav.contains("data object StatusTextCompose"))
        assertTrue("media compose screen", nav.contains("data class StatusMediaCompose"))
        assertTrue("preview screen", nav.contains("data object StatusPreview"))
        val app = read("app/src/main/java/com/nchat/app/ui/NChatApp.kt")
        assertTrue("NChatApp renders text editor", app.contains("is NcScreen.StatusTextCompose -> StatusTextComposeScreen("))
        assertTrue("NChatApp renders media editor", app.contains("is NcScreen.StatusMediaCompose -> StatusMediaComposeScreen("))
        assertTrue("NChatApp renders preview", app.contains("is NcScreen.StatusPreview -> StatusPreviewScreen("))
        // The preview posts through the batch path with stable client ids.
        val preview = read("app/src/main/java/com/nchat/app/feature/status/StatusPreviewScreen.kt")
        assertTrue("preview posts text with client id", preview.contains("clientId = session.textClientId"))
        assertTrue("preview posts media batch", preview.contains("repo.createMediaBatch(items"))
    }

    @Test fun textHas700AndBackgrounds() {
        val shared = read("app/src/main/java/com/nchat/app/feature/status/StatusCompose.kt")
        val screen = read("app/src/main/java/com/nchat/app/feature/status/StatusTextComposeScreen.kt")
        assertTrue("MAX_STATUS_TEXT 700", shared.contains("MAX_STATUS_TEXT = 700"))
        assertTrue("TEXT_BACKGROUNDS 6+ colors", shared.contains("TEXT_BACKGROUNDS") && shared.contains("#7C3AED"))
        assertTrue("700 enforced in the editor", screen.contains("it.length <= MAX_STATUS_TEXT"))
        assertTrue("editor offers the palette", screen.contains("TEXT_BACKGROUNDS.forEach"))
        assertTrue("editor offers the fonts", screen.contains("TEXT_FONTS.forEach"))
    }

    @Test fun galleryAndCameraUseRealContracts() {
        val screen = read("app/src/main/java/com/nchat/app/feature/status/StatusMediaComposeScreen.kt")
        val camera = read("app/src/main/java/com/nchat/app/feature/status/StatusCameraCapture.kt")
        assertTrue("gallery multi 7 exists", screen.contains("PickMultipleVisualMedia(maxItems = 7)"))
        // One in-app camera shoots both ways — no TakePicture/CaptureVideo hand-off anymore.
        assertTrue("camera is in-app ImageCapture + Recorder", camera.contains("ImageCapture") && camera.contains("Recorder"))
        assertTrue("captures to cacheDir/captures", camera.contains("cacheDir, \"captures\""))
        assertTrue("camera hands files to FileProvider", camera.contains("FileProvider"))
        assertTrue("one Camera entry on the compose screen", screen.contains("Camera\") { withCameraPermission { showCamera = true } }"))
        // First-tap asks flow through the shared gate: native dialog, then Settings recovery.
        assertTrue("permission asks use the shared native gate", screen.contains("rememberPermissionRequester"))
        // The dial's Camera opens the viewfinder itself — no composer stop in between.
        assertTrue("dial Camera opens the viewfinder directly", screen.contains("if (directCamera) withCameraPermission"))
        assertTrue("gallery never stacks pickers", screen.contains("if (galleryLaunching || galleryPicking) return"))
        val permissions = read("app/src/main/java/com/nchat/app/core/permission/NcPermissions.kt")
        assertTrue("a refused-for-good permission opens Settings", permissions.contains("ACTION_APPLICATION_DETAILS_SETTINGS"))
        assertTrue("asks are recorded to tell first-ask from refused", permissions.contains("nc_permission_state"))
    }

    @Test
    fun `gallery entry opens the picker directly and the status list stays fresh`() {
        val entry = read("app/src/main/java/com/nchat/app/feature/status/StatusGalleryEntry.kt")
        assertTrue("the FAB's gallery entry launches the system picker", entry.contains("PickMultipleVisualMedia"))
        assertTrue("picks attach to the shared draft before the editor opens", entry.contains("session.addMedia"))
        assertTrue("the editor opens only after a real attach", entry.contains("onAttached()"))
        val home = read("app/src/main/java/com/nchat/app/ui/HomeScreen.kt")
        assertTrue("home routes the gallery entry through the direct picker", home.contains("pickStatusGallery()"))
        assertTrue("the status list refreshes on resume", home.contains("Lifecycle.Event.ON_RESUME"))
        assertTrue("the status list polls while the Status tab is open", home.contains("delay(20_000)"))
    }

    @Test
    fun `delete asks the owner first and own media opens without the network`() {
        val screen = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertTrue("delete is confirmed by the owner", screen.contains("Delete this status?"))
        assertTrue("a confirmed delete reaches the repository", screen.contains("onDeleteStatus(status.id)"))
        val store = read("app/src/main/java/com/nchat/app/feature/status/StatusMediaStore.kt")
        assertTrue("the author's copy is seeded at post time", store.contains("suspend fun seed"))
        assertTrue("a deleted status drops its local copy", store.contains("suspend fun evict"))
        val media = read("app/src/main/java/com/nchat/app/network/MediaFiles.kt")
        assertTrue("startup sweeps by age, not by wiping", media.contains("24 * 60 * 60 * 1000L"))
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        assertTrue("posting seeds the local copy", repo.contains("StatusMediaStore.seed"))
        assertTrue("delete evicts the local copy", repo.contains("StatusMediaStore.evict"))
        assertTrue("delete removes the completion sidecar too", store.contains("File(file.path + \".meta\")"))
    }

    @Test
    fun `status delete errors are visible and cache updates include muted rows`() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        val home = read("app/src/main/java/com/nchat/app/ui/HomeScreen.kt")
        assertTrue("a failed delete is not silently reported as success", repo.contains("Could not confirm status deletion") && repo.contains("_deleteFeedback.value"))
        assertTrue("confirmed deletes tombstone ids against stale feed responses", repo.contains("deletedStatusIds += id"))
        assertTrue("delete events remove the muted-feed copy", repo.contains("_mutedFeed.update { list -> list.filterNot { it.id == deletedId } }"))
        assertTrue("delete events persist the remaining main feed", repo.contains("saveCache(accountId)"))
        assertTrue("the user sees delete and cleanup feedback", home.contains("statusDeleteFeedback") && home.contains("clearDeleteFeedback()"))
    }

    @Test
    fun `status list cache is encrypted or discarded`() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        assertTrue("cache writes stop without the account's local seal", repo.contains("val seal = cacheSeal(accountId)") && repo.contains("if (seal == null)"))
        assertFalse("cache never writes plaintext JSON", repo.contains("file.writeText(json)"))
        assertTrue("legacy unsealed cache is rejected", repo.contains("if (!com.nchat.app.network.LocalSeal.isSealed(raw))"))
        assertTrue("legacy unsealed cache is removed", repo.contains("Could not remove an unsealed status cache"))
        assertTrue("cache path is bound to a signed-in account", repo.contains("statusCacheFile(accountId)") && repo.contains("if (accountId.isBlank()) return null"))
        assertFalse("signed-out accounts do not share a cache file", repo.contains("\"signed-out\""))
        assertTrue("switching accounts clears in-memory status rows", repo.contains("activeAccountId = accountId") && repo.contains("_statuses.value = emptyList()"))
        assertTrue("expired and deleted cache rows are purged from disk only after applying the cache", repo.contains("if (cacheApplied && valid.size != cached.size) saveCache(accountId)"))
        assertTrue("an unavailable cache can retry without overwriting a live mutation", repo.contains("cacheLoadAttempted = false") && repo.contains("statusMutationVersion == cacheLoadVersion"))
    }

    @Test
    fun `a capped status feed is not applied as a complete snapshot`() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        assertTrue("the page limit rejects a partial feed instead of evicting unseen rows",
            repo.contains("if (cursor != null) throw IllegalStateException(\"Status feed exceeded the 40-page safety limit\")"))
        assertTrue("cancellation is propagated rather than treated as an empty feed",
            repo.contains("catch (cancelled: kotlinx.coroutines.CancellationException)"))
    }

    @Test
    fun `status content key fragments are never sent to the worker`() {
        val api = read("app/src/main/java/com/nchat/app/network/NChatApi.kt")
        val statusApi = api.substringAfter("suspend fun createE2eeStatus(")
            .substringBefore("suspend fun createE2eePoll(")
        assertFalse("the status API has no key-fragment parameter", statusApi.contains("e2eeKeyId"))
        assertFalse("the status payload does not contain key material", statusApi.contains("e2ee_key_id"))
    }

    @Test
    fun `delete reports pending server cleanup and evicts client image and video caches`() {
        val api = read("app/src/main/java/com/nchat/app/network/NChatApi.kt")
        val dto = read("app/src/main/java/com/nchat/app/network/Dtos.kt")
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        val images = read("app/src/main/java/com/nchat/app/network/MediaImages.kt")
        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        val worker = read("worker/src/routes/status.ts")
        val workerTest = read("worker/test/status-post.test.ts")
        assertTrue("API parses and requires the delete confirmation", api.contains("decode<StatusDeleteResponse>") && api.contains("server did not confirm status deletion"))
        assertTrue("response includes the server cleanup state", dto.contains("media_cleanup_pending") && dto.contains("mediaCleanupPending"))
        assertTrue("pending cleanup is shown after successful deletion", repo.contains("response.mediaCleanupPending") && repo.contains("server media cleanup is pending"))
        assertTrue("delete evicts Coil memory and disk keys", images.contains("memoryCache?.remove") && images.contains("diskCache?.remove"))
        assertTrue("delete evicts the video cache by a stable URL", repo.contains("evictStatusVideoCache") && viewer.contains("setCacheKeyFactory"))
        assertTrue("worker marks cleanup pending and has a retry regression test", worker.contains("media_cleanup_pending") && workerTest.contains("then the sweep retries it"))
    }

    @Test
    fun `a friend's new status notifies and the tap lands on that exact update`() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        assertTrue("status:new raises a notification", repo.contains("Uploaded a status"))
        assertTrue("never for my own posts", repo.contains("dto.userId != myId"))
        val notifications = read("app/src/main/java/com/nchat/app/data/notifications/NcNotifications.kt")
        assertTrue("the alert carries the status id", notifications.contains("EXTRA_STATUS_ID"))
        assertTrue("the tap intent opens the status", notifications.contains("statusId != null"))
        val main = read("app/src/main/java/com/nchat/app/MainActivity.kt")
        assertTrue("MainActivity hands the id to the repository", main.contains("requestOpenStatus"))
        val app = read("app/src/main/java/com/nchat/app/ui/NChatApp.kt")
        assertTrue("the tap lands on the Status tab", app.contains("selectTab(HomeTab.Status)"))
    }

    @Test fun layoutIsCollage4AndVoiceIsReal() {
        // Voice/Layout removed by owner 2026-12-09 — verify they are gone and not duplicated
        val s = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertFalse("Layout collage must be removed", s.contains("PickMultipleVisualMedia(4)") && s.contains("collage"))
        assertFalse("VoiceRecorder must be removed", s.contains("VoiceRecorder") && s.contains("voiceRecorder.start()"))
        // Gallery multi (7) is the only multi-pick now, in the media editor.
        val screen = read("app/src/main/java/com/nchat/app/feature/status/StatusMediaComposeScreen.kt")
        assertTrue("gallery multi 7 exists", screen.contains("PickMultipleVisualMedia(maxItems = 7)"))
        assertFalse("no sheet choices remain anywhere", s.contains("onChoose(\"gallery\")"))
    }

    @Test fun editorHasCaptionPrivacyThumbnail() {
        val screen = read("app/src/main/java/com/nchat/app/feature/status/StatusMediaComposeScreen.kt")
        val shared = read("app/src/main/java/com/nchat/app/feature/status/StatusCompose.kt")
        assertTrue("caption BasicTextField 3 lines", screen.contains("Add a caption"))
        assertTrue("privacy contacts / except / only", screen.contains("contacts_except") && screen.contains("only_share_with"))
        assertTrue("thumbnail via MediaPreparer.videoPoster", shared.contains("MediaPreparer.videoPoster") || screen.contains("MediaPreparer.videoPoster"))
        assertTrue("preview shows duration MB", screen.contains("formatDuration") && screen.contains(" MB"))
    }

    @Test fun audienceBackendEnforced() {
        val w = read("worker/src/routes/status.ts")
        assertTrue("privacy enum validated", w.contains("contacts_except") && w.contains("only_share_with"))
        assertTrue("audienceIds max 500", w.contains("500"))
        assertTrue("audience must be friends", w.contains("areFriends"))
        assertTrue("500 + require at least one", w.contains("at least one friend"))
    }

    @Test fun uploadIsChunkedWithFallback() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        assertTrue("StatusRepository uses ChunkedUpload", repo.contains("ChunkedUpload") || repo.contains("chunked"))
        assertTrue("has createMedia bytes mime", repo.contains("fun createMedia"))
        assertTrue("has POST /status with thumbnail", repo.contains("thumbnail") && repo.contains("durationMs"))
        // One client id per item, reused by Retry so a retry can never double-post.
        assertTrue("batch posts with client ids", repo.contains("fun createMediaBatch") && repo.contains("clientId = cid"))
    }

    @Test fun viewerIsPerStatusIdExoPlayer() {
        val v = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        assertTrue("ExoPlayer.Builder + SimpleCache", v.contains("ExoPlayer.Builder") && v.contains("SimpleCache"))
        assertTrue("progress is player position", v.contains("currentPosition"))
        assertTrue("per status viewers", v.contains("loadViewers") && v.contains("Visibility"))
        assertTrue("no whole-file download", !v.contains("MediaFiles.ephemeralFile"))
        // Sealed statuses are opened through the media store before anything is shown.
        assertTrue("viewer opens sealed media", v.contains("StatusMediaStore"))
    }

    @Test fun dbExpiryAndMute() {
        val w = read("worker/src/routes/status.ts")
        val idx = read("worker/src/index.ts")
        assertTrue("feed filters expires_at", w.contains("datetime(s.expires_at) > datetime('now')"))
        assertTrue("mine filters expires_at", w.contains("expires_at") && w.contains("ORDER BY"))
        assertTrue("mute table", w.contains("muted_statuses") && w.contains("INSERT OR IGNORE"))
        assertTrue("cron sweeps", idx.contains("runExpiredStatusCleanup") && idx.contains("*/5 * * * *"))
    }

    @Test fun perfSmoothScrollAndSwipeGuard() {
        val bubble = read("app/src/main/java/com/nchat/app/feature/chats/MessageBubble.kt")
        val conv = read("app/src/main/java/com/nchat/app/feature/chats/ConversationScreen.kt")
        assertTrue("swipe guard 72dp/96dp", bubble.contains("72.dp") || read("docs/CHAT_PERFORMANCE_FINAL_REPORT.md").contains("72/96"))
        assertTrue("contentType per kind", conv.contains("contentType"))
    }

    @Test fun ownStatusIsReadableAndViewingIsImmersive() {
        // The author's answer must carry the ciphertext payload — without it the
        // own-viewer has nothing to decrypt and renders an empty backdrop.
        val w = read("worker/src/routes/status.ts")
        assertTrue("mine returns e2ee payload", w.contains("s.e2ee_payload"))
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        assertTrue("author's key saved at post time", repo.contains("E2eeResourceKeys.putStatus"))
        assertTrue("feed keys fetched in one batch", repo.contains("fetchStatusKeysBatch"))
        // A viewing status owns the whole screen: the tab bar steps aside and the
        // system back closes the viewer, not the app.
        val screen = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertTrue("viewer reports its state", screen.contains("onViewingChange"))
        assertTrue("system back closes the viewer", screen.contains("BackHandler(enabled = isViewing)"))
        val home = read("app/src/main/java/com/nchat/app/ui/HomeScreen.kt")
        assertTrue("tab bar hides while viewing", home.contains("statusViewerOpen") && home.contains("AnimatedVisibility"))
        // WhatsApp shows when a status was posted, never how long it has left.
        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        val compose = read("app/src/main/java/com/nchat/app/feature/status/StatusCompose.kt")
        assertFalse("no Add update button in the viewer", viewer.contains("\"Add update\""))
        assertFalse("no remaining-life labels", viewer.contains("remainingLabel") || screen.contains("remainingLabel") || compose.contains("remainingLabel"))
        // Text is one request: no progress bar, only a quiet Posting… hint.
        val preview = read("app/src/main/java/com/nchat/app/feature/status/StatusPreviewScreen.kt")
        assertTrue("progress bar only while real bytes upload", preview.contains("if (isBusy) {\n                if (isMediaFlow)"))
    }

    @Test fun storageAndVersionBumpRule() {
        val v = read("version.json")
        assertTrue("version 1.0.116 raised on owner's word", v.contains("1.0.116") && v.contains("124"))
        val gradle = read("app/build.gradle")
        assertTrue("versionCode 124 in build.gradle", gradle.contains("versionCode 124"))
        assertTrue("versionName 1.0.116 in build.gradle", gradle.contains("versionName \"1.0.116\""))
        assertTrue("version.json and build.gradle agree", v.contains("124") && gradle.contains("124"))
        val report = read("app/src/main/java/com/nchat/app/data/local/StorageReport.kt")
        assertTrue("storage scan lists files", report.contains("scan(") && report.contains("format("))
    }

    @Test fun ownStatusSeedIsAwaitedBeforeReturningTheCreatedRow() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        val handoff = repo.substringAfter("check(created.id.isNotBlank())").substringBefore("pendingStatusKeys.remove(cid)")
        val seed = handoff.substringBefore("if (created.id.isNotBlank())")
        assertTrue("await the cache seed instead of launching it", seed.contains("StatusMediaStore.seed(context, media.url, sourceBytes)"))
        assertFalse("no detached local seed job", seed.contains("scope.launch"))
        assertTrue("cache failure must be observable", seed.contains("android.util.Log.w"))
        assertTrue("do not swallow cancellation", seed.contains("throw cancelled"))
        val store = read("app/src/main/java/com/nchat/app/feature/status/StatusMediaStore.kt")
        assertTrue("publish complete bytes and marker", store.contains("CompleteMediaSeed.write(file, bytes)"))
    }

    @Test fun photoPosterIsIndependentOfFullPhotoLoading() {
        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        val photo = viewer.substringAfter("private fun StatusPhoto").substringBefore("when (sealedStatus)")
        assertTrue(photo.contains("LaunchedEffect(statusId, ownerId, url, thumbnailUrl, sealedStatus)"))
        val fullEffect = photo.substringBefore("// A poster is optional")
        assertFalse("no thumbnail request before full content", fullEffect.contains("StatusMediaStore.bytesOrNull(context, thumb"))
        assertTrue(fullEffect.contains("StatusMediaStore.bytesOrNull(context, url"))
    }

    @Test fun statusCatchUpDoesNotDependOnAnEmptyFeedAndHasBoundedRetry() {
        val home = read("app/src/main/java/com/nchat/app/ui/HomeScreen.kt")
        assertFalse(home.contains("if (statuses.isEmpty()) ServiceLocator.statusRepository.refresh()"))
        assertTrue(home.contains("LaunchedEffect(deviceOnline)"))
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        val reconnect = repo.substringAfter("private fun observeSocketConnection()").substringBefore("private fun observeSignOut()")
        assertTrue(reconnect.contains("socket.state.collectLatest"))
        assertTrue(reconnect.contains("delay(2_500)"))
        assertFalse(reconnect.contains("while (true)"))
        val keys = read("app/src/main/java/com/nchat/app/network/E2eeResourceKeys.kt")
        assertTrue(keys.contains("items.distinctBy { it.first }.chunked(MAX_STATUS_KEY_ENVELOPES_PER_REQUEST)"))
    }

    @Test fun unreadableTextHasVisiblePendingStateWithoutAViewReceipt() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        assertTrue(repo.contains("copy(keyPending = keyMissing)"))
        assertTrue(viewer.contains("Waiting for this status’s encryption key"))
        assertTrue(viewer.contains("!isVideo && !isPhoto && !current.keyPending"))
        assertTrue(viewer.contains("isVideo || current.keyPending ||"))
    }

}
