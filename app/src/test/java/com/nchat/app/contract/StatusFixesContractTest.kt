package com.nchat.app.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Regression guards for the four verified NChat Status & exit-diagnostics fixes:
 * 1. E2EE text status key distribution, retrieval, decryption, and viewer gating.
 * 2. Photo/video status thumbnail generation, retry/logging, and encrypted fallback safety.
 * 3. Slow-network sealed video playback retries, coalesced v2 pulls, and low-RAM caps.
 * 4. Android 16 SIGKILL diagnostic enrichment without altering CallService behavior.
 */
class StatusFixesContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    @Test
    fun textStatusKeyPipelineHandlesRotationBatchingWakeupAndViewerGating() {
        val worker = read("worker/src/routes/e2ee-extended.ts")
        assertTrue("worker returns identity_changed for visible stale peers",
            worker.contains("identity_changed: identityChanged"))
        assertTrue("worker wakes eligible recipients after storing envelopes",
            worker.contains("type: 'status:keys-ready', status_id: statusId"))

        val api = read("app/src/main/java/com/nchat/app/network/NChatApi.kt")
        assertTrue("distributeStatusKeys decodes StatusKeyDistributeResponse",
            api.contains("StatusKeyDistributeResponse"))

        val keys = read("app/src/main/java/com/nchat/app/network/E2eeResourceKeys.kt")
        assertTrue("fetchStatusKeysBatch chunks requests to worker limit",
            keys.contains("fun statusKeyFetchBatches") && keys.contains("statusKeyFetchBatches(items)"))
        assertTrue("revealEnvelope matches exact prefix without cross-prefix poisoning",
            keys.contains("expectedPrefix: String") && !keys.contains("listOf(\"status\", \"poll\", \"profile\", \"sframe\")"))
        assertTrue("revealEnvelope validates expected payload type and length",
            keys.contains("fun validateResourceKey") && keys.contains("payload.type != expectedType"))
        assertTrue("putStatus rejects invalid key lengths and returns Boolean",
            keys.contains("fun putStatus(statusId: String, key: ByteArray): Boolean") &&
                keys.contains("key.size != E2eeStatus.KEY_BYTES"))
        assertTrue("distributeStatusKey refreshes stale sessions without bypassing trust holds",
            keys.contains("client.security(peerId)?.held != true") && keys.contains("client.retireSessions(peerId)"))

        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        assertTrue("status:keys-ready triggers immediate refresh", repo.contains("\"status:keys-ready\" ->"))
        assertTrue("distribution prefers fresh server friend list before local cache",
            repo.contains("api.friends().friends"))
        assertTrue("recipient retry backoff covers sender retry window",
            repo.contains("KEY_RETRY_BACKOFF_MS = longArrayOf(2_000L, 4_000L, 8_000L, 15_000L, 30_000L, 30_000L)"))
        assertTrue("decryptedModel skips duplicate per-row GET after batch fetch",
            repo.contains("allowNetworkKeyFetch = false"))
        assertTrue("keyMissing propagates to StatusUpdate", repo.contains("keyMissing = keyMissing"))

        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        assertTrue("viewer gates onViewed on decrypted text readiness",
            viewer.contains("val isPendingE2eeText = !isVideo && !isPhoto && current.keyMissing") &&
                viewer.contains("if (!isVideo && !isPhoto && !isPendingE2eeText) onViewed(current.id)"))
        assertTrue("viewer pauses timer and polls while waiting for key",
            viewer.contains("|| isPendingE2eeText) return@LaunchedEffect") &&
                viewer.contains("refreshCallback.value.invoke()"))
    }

    @Test
    fun thumbnailsGenerateForSmallPhotosRetryUploadsAndNeverFeedCiphertextToCoil() {
        val preparer = read("app/src/main/java/com/nchat/app/core/util/MediaPreparer.kt")
        assertTrue("MediaPreparer provides thumbnailFromBytes", preparer.contains("fun thumbnailFromBytes(bytes: ByteArray): ByteArray?"))

        val compose = read("app/src/main/java/com/nchat/app/feature/status/StatusCompose.kt")
        assertTrue("small photos use thumbnailFromBytes instead of videoPoster",
            compose.contains("thumbnailBytes = thumb ?: MediaPreparer.thumbnailFromBytes(b)"))

        val mediaCompose = read("app/src/main/java/com/nchat/app/feature/status/StatusMediaComposeScreen.kt")
        assertTrue("edited photo fallback generates a real thumbnail",
            mediaCompose.contains("thumbnailBytes = thumb?.thumbnail ?: MediaPreparer.thumbnailFromBytes(bytes)"))

        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        assertTrue("thumbnail uploads retry and log failures",
            repo.contains("private suspend fun uploadStatusThumbnail(") &&
                repo.contains("status thumbnail upload failed"))
        assertTrue("thumbnail seeding checks non-blank thumbnailUrl",
            repo.contains("thumbnailUrl?.takeIf { it.isNotBlank() }?.let { thumbUrl ->"))

        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        assertFalse("raw Coil fallback never runs when expectKey is true",
            viewer.contains("if (!thumbnailUrl.isNullOrBlank()) {"))
        assertTrue("photo and video Coil fallbacks guard on !expectKey",
            viewer.contains("if (!expectKey && !thumbnailUrl.isNullOrBlank())") &&
                viewer.contains("!hasKey && !expectKey && !thumbnailUrl.isNullOrBlank()"))
    }

    @Test
    fun slowNetworkVideoUsesRetriesCoalescingAndLowRamBuffers() {
        val source = read("app/src/main/java/com/nchat/app/feature/status/SealedVideoSource.kt")
        assertTrue("rangeGet retries transient 429/5xx statuses with backoff",
            source.contains("MAX_RANGE_ATTEMPTS = 4") &&
                source.contains("fun shouldRetryRangeStatus(statusCode: Int)") &&
                source.contains("statusCode == 429 || statusCode in 500..599"))
        assertTrue("v2 pulls coalesce contiguous records with low-RAM budget cap",
            source.contains("fun pullRecordCount(") && source.contains("lowRam -> 256 * 1024"))
        assertTrue("closing source cancels in-flight HTTP call outside sleepLock",
            source.contains("private val sleepLock = Object()") &&
                source.contains("callToCancel?.cancel()") &&
                source.contains("sleepLock.notifyAll()"))
        assertTrue("pauseBeforeRetry restores interrupt status and aborts retry loop",
            source.contains("Thread.currentThread().interrupt()") &&
                source.contains("if (!pauseBeforeRetry(attempt)) return null"))
        assertTrue("closing before open completes still releases any partial file handle",
            source.contains("if (!opened) {\n            runCatching { file?.close() }"))

        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        assertTrue("ExoPlayer uses bounded statusLoadControl",
            viewer.contains("setLoadControl(statusLoadControl(lowRam))") &&
                viewer.contains("setTargetBufferBytes(if (lowRam) 2 * 1024 * 1024 else 4 * 1024 * 1024)"))
        assertTrue("SealedVideoSource receives lowRamDevice flag",
            viewer.contains("SealedVideoSource(http, resolved, key, cacheFile, lowRamDevice = lowRam)"))
    }

    @Test
    fun exitDiagnosticsEnrichSigkillWithoutLabelingItAsCrash() {
        val exit = read("app/src/main/java/com/nchat/app/core/diagnostics/ExitReasons.kt")
        assertTrue("SIGKILL is not labeled as a proven app crash",
            exit.contains("not proven to be an app crash"))
        assertTrue("exit report includes pid, importance, pss/rss, and call gap",
            exit.contains("latest.pid") && exit.contains("latest.importance") &&
                exit.contains("latest.pss") && exit.contains("latest.rss") &&
                exit.contains("last_ended="))

        val trace = read("app/src/main/java/com/nchat/app/core/diagnostics/CallTrace.kt")
        assertTrue("CallTrace records ended timestamp for diagnostics",
            trace.contains("KEY_ENDED_AT") && trace.contains("fun lastCallEndedAt()"))
    }

    @Test
    fun reliabilityFixesAndRestoredDraftImprovementsAreWired() {
        val e2eeClient = read("app/src/main/java/com/nchat/app/network/E2eeClient.kt")
        assertTrue("E2eeClient exposes internal markDelivered helper without altering DM send",
            e2eeClient.contains("internal fun markDelivered(peerId: String, clientId: String, editOf: String? = null)") &&
                e2eeClient.contains("delivered(peerId, targetOf(clientId, editOf))"))

        val keys = read("app/src/main/java/com/nchat/app/network/E2eeResourceKeys.kt")
        assertTrue("only fully confirmed status-key batches call markDelivered",
            keys.contains("fun confirmedStatusKeyRecipients(") &&
                keys.contains("client.markDelivered(recipientId, \"status:\$statusId:\$recipientId\")"))
        assertTrue("diagnostic notes are reset on clearMemory for account isolation",
            keys.contains("lastStatusKeyNote = \"\"") && keys.contains("lastHandoffNote = \"\""))
        assertTrue("batch and single key fetches rethrow CancellationException",
            keys.contains("catch (cancelled: kotlinx.coroutines.CancellationException)"))

        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        assertTrue("refresh uses StatusRefreshCoordinator with stateLock and mutex (no AtomicBoolean)",
            repo.contains("class StatusRefreshCoordinator(") &&
                repo.contains("internal fun Job?.isIncomplete(): Boolean = this != null && !isCompleted && !isCancelled") &&
                !repo.contains("AtomicBoolean"))
        val snapshot = repo.substringAfter("private suspend fun runRefreshSnapshot")
            .substringBefore("The offline copy of this account's list:")
        assertTrue("refresh uses StatusRefreshCoordinator without recursive refresh inside runRefreshSnapshot",
            repo.contains("refreshCoordinator.request(accountId)") &&
                !snapshot.contains("if (isCurrentAccount(accountId)) refresh()"))
        assertTrue("account-scoped audience heal and reconnect catch-up are present",
            repo.contains("rememberStatusAudience(") &&
                repo.contains("healActiveStatusKeys(") &&
                repo.contains("socket.state.collectLatest"))
        assertTrue("existing backoff constants and network-fetch guard stay intact",
            repo.contains("KEY_RETRY_BACKOFF_MS") &&
                repo.contains("KEY_DIST_BACKOFF_MS") &&
                repo.contains("allowNetworkKeyFetch = false"))
        assertTrue("photo status seeds locally before returning and logs failures",
            repo.contains("Own status local preview could not be saved"))

        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        assertTrue("viewer polls with 14-step 116s KEY_POLL_DELAYS_MS before calling direct key fetch and refresh",
            viewer.contains("internal val KEY_POLL_DELAYS_MS = longArrayOf(") &&
                viewer.contains("for (waitMs in KEY_POLL_DELAYS_MS) {\n            delay(waitMs)\n            if (tryDirectKeyFetch()) return@LaunchedEffect\n        }"))
        assertTrue("video uses a stall-aware window (no blind first-frame deadline) and the owner's screen no longer shows a key delivery line",
            viewer.contains("STATUS_VIDEO_STALL_MS = 20_000L") &&
                !viewer.contains("STATUS_VIDEO_FIRST_FRAME_TIMEOUT_MS") &&
                viewer.contains("val watch = StatusStallWatch(STATUS_VIDEO_STALL_MS)") &&
                viewer.contains("networkBytes = byteCounter.total") &&
                !viewer.contains("Key delivery") &&
                !viewer.contains("handoffNoteFor(current.id)"))
        assertFalse("blank pending text statuses do not fabricate caption fallback text",
            viewer.contains("Waiting for this status’s encryption key…"))

        val screen = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        assertTrue("StatusScreen refreshes on enter/close and polls every 20s while viewing",
            screen.contains("delay(20_000)") && screen.contains("if (isViewing)"))

        val home = read("app/src/main/java/com/nchat/app/ui/HomeScreen.kt")
        assertFalse("HomeScreen refreshes statuses unconditionally",
            home.contains("if (statuses.isEmpty()) ServiceLocator.statusRepository.refresh()"))
        assertTrue("HomeScreen refreshes statuses when coming online",
            home.contains("LaunchedEffect(deviceOnline)"))

        val colors = read("app/src/main/java/com/nchat/app/core/designsystem/NcColor.kt")
        assertFalse("readTick switched from Sky to Green500",
            colors.contains("readTick = NcPalette.Sky"))
        val bubble = read("app/src/main/java/com/nchat/app/feature/chats/MessageBubble.kt")
        assertTrue("message bubble uses green star seen mark and lazy MediaPlayer",
            bubble.contains("0xFF22C55E") && bubble.contains("var playerRequested by remember(mediaUrl)"))
        val chats = read("app/src/main/java/com/nchat/app/feature/chats/ChatsScreen.kt")
        assertTrue("chat list uses star delivery marks", chats.contains("Icons.Rounded.Star"))
        val backdrop = read("app/src/main/java/com/nchat/app/feature/chats/ChatBackdrop.kt")
        assertTrue("mesh backdrop uses 100ms throttled clock", backdrop.contains("elapsedMs - lastEmitted >= 100L"))
        val vm = read("app/src/main/java/com/nchat/app/feature/chats/ConversationViewModel.kt")
        assertTrue("draft writes happen off main thread and clear awaits cancelAndJoin",
            vm.contains("pendingDraft?.cancelAndJoin()") && vm.contains("withContext(Dispatchers.IO)"))
        val chatRepo = read("app/src/main/java/com/nchat/app/data/repository/RemoteChatRepository.kt")
        assertTrue("retrySend captures ownerId synchronously and acquires deliveryGate inside SerialOutboxRunner",
            chatRepo.contains("val ownerId = OutboxOwnerGuard.captureOwner { myId } ?: return") &&
                chatRepo.contains("if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@submit") &&
                chatRepo.contains("if (!deliveryGate.tryAcquire(messageId))"))
        assertTrue("deferred outbox writes run serially on Dispatchers.IO without stalling next enqueue",
            chatRepo.contains("private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO") &&
                chatRepo.contains("private val outboxRunner = SerialOutboxRunner(scope, ioDispatcher)") &&
                chatRepo.contains("private suspend fun deliver(entry: OutboxEntry, expectedOwnerId: String? = null) = withContext(ioDispatcher)") &&
                chatRepo.contains("scope.launch(ioDispatcher) { deliver(entry, ownerId) }") &&
                chatRepo.contains("scope.launch(ioDispatcher) {\n            if (!OutboxOwnerGuard.isStillOwner(ownerId) { myId }) return@launch"))
        val authRepo = read("app/src/main/java/com/nchat/app/data/repository/RemoteAuthRepository.kt")
        assertTrue("deleteAccount, LogOut.Erase, and adopt capture departing uid before overwriting tokens",
            authRepo.contains("runCatching { eraseStatusHandoffs(uid) }") &&
                authRepo.contains("if (how == LogOut.Erase) {\n            runCatching { eraseStatusHandoffs(uid) }\n        }") &&
                authRepo.contains("val previousUserId = tokens.userId?.takeIf { it.isNotBlank() }"))
        val accountOnPhone = read("app/src/main/java/com/nchat/app/data/repository/AccountOnPhone.kt")
        assertTrue("AccountOnPhone clears replaced handoffs with arriving userId on startedAnew only",
            accountOnPhone.contains("if (userId != null) eraseReplacedHandoffs(userId)"))
        val locator = read("app/src/main/java/com/nchat/app/data/ServiceLocator.kt")
        assertTrue("ServiceLocator wires clearExceptAccount on replacement and clearAccount on explicit erase",
            !locator.contains("StatusHandoffCleanup.clearAccount(requireContext(), currentOwner)") &&
                locator.contains("StatusHandoffCleanup.clearExceptAccount(requireContext(), arrivingUid)") &&
                locator.contains("eraseStatusHandoffs = { uid ->\n                com.nchat.app.data.repository.StatusHandoffCleanup.clearAccount(requireContext(), uid)\n            }"))
        assertTrue("StatusRepository forgets deleted handoffs and prunes stale IDs only when mineResult succeeds",
            repo.contains("forgetStatusAudience(accountId, deletedId)") &&
                repo.contains("pruneNonLive = mineResult.isSuccess"))
        assertTrue("sendStatusKeyWithRetry rethrows CancellationException before general catch",
            keys.contains("response = sendStatusKeyWithRetry(") &&
                keys.contains("catch (cancelled: kotlinx.coroutines.CancellationException) {\n            throw cancelled\n        }"))
        val conv = read("app/src/main/java/com/nchat/app/feature/chats/ConversationScreen.kt")
        assertTrue("peer deleted check runs every 5 minutes without full friend graph refresh",
            conv.contains("delay(300_000)") && !conv.contains("ServiceLocator.friendRepository.refresh()"))
    }

    @Test
    fun sealedVideoOpenReturnsRemainingRequestLengthAndPreservesHealedPrefix() {
        val validator = read("app/src/main/java/com/nchat/app/network/StatusRangeResponse.kt")
        val source = read("app/src/main/java/com/nchat/app/feature/status/SealedVideoSource.kt")
        assertTrue("StatusRangeResponse defines requestLength without restoring buggy resumablePrefix",
            validator.contains("fun requestLength(totalBytes: Long, position: Long, requestedLength: Long): Long") &&
                !validator.contains("fun resumablePrefix("))
        assertEquals(
            "all three open() return paths validate remaining bytes via requestLengthOrClose",
            3,
            Regex("requestLengthOrClose\\(").findAll(source).count() - 1
        )
        assertTrue("SealedVideoSource preserves E2eeStatus.healedPlaintextLength",
            source.contains("E2eeStatus.healedPlaintextLength(fileLen, totalPlain, header?.chunkBytes)"))
    }

    @Test
    fun statusMediaSeedPropagatesErrorsAndClearsStaleMarkersUnderFileLock() {
        val store = read("app/src/main/java/com/nchat/app/feature/status/StatusMediaStore.kt")
        val seedBlock = store.substringAfter("suspend fun seed(").substringBefore("/** The local plaintext copy")
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        val seedFileCall = repo.substringAfter("StatusMediaStore.seedFile").substringBefore("} finally {")

        assertTrue("seed and seedFile delegate to StatusMediaSeed inside fileLock without swallowing errors",
            seedBlock.contains("synchronized(fileLock)") &&
                seedBlock.contains("StatusMediaSeed.writeSeed(file, bytes)") &&
                seedBlock.contains("StatusMediaSeed.writeSeedStream(target, input, total)") &&
                !seedBlock.contains("runCatching"))
        assertTrue("trimToBudget runs in finally for seed and seedFile",
            Regex("finally \\{\\s*trimToBudget\\(context\\)\\s*}").findAll(seedBlock).count() == 2)
        assertTrue("StatusRepository logs seedFile failures and rethrows CancellationException",
            seedFileCall.contains("catch (cancelled: kotlinx.coroutines.CancellationException)") &&
                seedFileCall.contains("throw cancelled") &&
                seedFileCall.contains("Own status local preview could not be saved"))
    }

    @Test
    fun sealDiagAndExactStatusKey404ArePeerAndStatusScoped() {
        val client = read("app/src/main/java/com/nchat/app/network/E2eeClient.kt")
        val api = read("app/src/main/java/com/nchat/app/network/NChatApi.kt")
        val keys = read("app/src/main/java/com/nchat/app/network/E2eeResourceKeys.kt")

        assertTrue("SealDiag is peer-scoped in E2eeClient without android imports",
            client.contains("internal object SealDiag") &&
                client.contains("ConcurrentHashMap<String, String>()") &&
                !client.contains("import android."))
        assertTrue("E2eeClient clears SealDiag on startSession entry and success",
            client.contains("SealDiag.clear(peerId)") && client.contains("SealDiag.record(peerId,"))
        assertTrue("NChatApi exposes fetchStatusKeyOrThrow so HTTP 404 detail reaches E2eeResourceKeys",
            api.contains("suspend fun fetchStatusKeyOrThrow(statusId: String): EnvelopeDto"))
        assertTrue("clearMemory clears statusKeyNotes and SealDiag for account isolation",
            keys.contains("statusKeyNotes.clear()") && keys.contains("SealDiag.clearAll()"))
        assertTrue("fetchStatusKey calls fetchStatusKeyOrThrow and always overwrites stale note",
            keys.contains("ServiceLocator.api.fetchStatusKeyOrThrow(statusId)") &&
                keys.contains("server says:") &&
                !keys.contains("if (lastStatusKeyNote.isBlank())"))
    }

    @Test
    fun ownKeysVerdictChecksIdentityPublicKeyWithTtlCacheAndSyncDedup() {
        val keys = read("app/src/main/java/com/nchat/app/network/E2eeResourceKeys.kt")
        val locator = read("app/src/main/java/com/nchat/app/data/ServiceLocator.kt")

        assertTrue("ownKeysVerdict inspects KeyStatusDto.identityPublicKey rather than HTTP 200 alone",
            keys.contains("status.identityPublicKey.isNullOrBlank()") &&
                keys.contains("missingOnServer = true"))
        assertTrue("ownKeysVerdict caches per owner/generation and clears on clearMemory",
            keys.contains("OWN_KEYS_VERDICT_TTL_MS = 60_000L") &&
                keys.contains("cached.owner == owner && cached.generation == gen") &&
                keys.contains("cachedOwnKeysVerdict = null"))
        assertTrue("syncE2eeKeys is gated on missingOnServer and coordinated with pending follow-up + failure cooldown",
            keys.contains("if (verdict?.missingOnServer == true") &&
                locator.contains("KeySyncCoordinator(") &&
                locator.contains("keySyncCoordinator.request(") &&
                locator.contains("keySyncCoordinator.complete(") &&
                locator.contains("if (next != null) launchKeySync(next)") &&
                locator.contains("KEY_SYNC_FAILURE_COOLDOWN_MS = 30_000L") &&
                locator.contains("resetKeySyncState()"))
    }

    @Test
    fun statusVideoKeepsItsPersistentKeyWaitWithoutAnyVisibleState() {
        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        val videoBlock = viewer.substringAfter("private fun StatusVideo(")
            .substringBefore("private val videoCacheLock")

        // The wait itself is untouched: still local-first every 1.2s, still a direct fetch every
        // 6s, still inside the composable's own effect — it just has nothing to say on screen.
        assertTrue("StatusVideo still waits persistently: local check, then direct key fetch",
            videoBlock.contains("LaunchedEffect(statusId, ownerId, url)") &&
                videoBlock.contains("while (key == null && expectKey)") &&
                videoBlock.contains("delay(1_200)") &&
                videoBlock.contains("waited % 6_000 == 0") &&
                videoBlock.contains("E2eeResourceKeys.fetchStatusKey(statusId, ownerId)"))
        assertTrue("the video wait carries no key note, no Retry button and no failure sentence",
            !videoBlock.contains("keyNote") &&
                !videoBlock.contains("statusKeyNoteFor") &&
                !videoBlock.contains("Retry") &&
                !videoBlock.contains("retryRequests") &&
                !videoBlock.contains("retryToken") &&
                !videoBlock.contains("failureText") &&
                !videoBlock.contains("Couldn't play this video"))
        assertTrue("StatusVideo keeps the stall watch and the single buffering condition",
            !viewer.contains("STATUS_VIDEO_FIRST_FRAME_TIMEOUT_MS") &&
                viewer.contains("StatusStallWatch(STATUS_VIDEO_STALL_MS)") &&
                videoBlock.contains("if (!failed && ((!ready && (hasKey || expectKey || thumbnailUrl.isNullOrBlank())) || !resolved))"))
        assertTrue("no viewer code reads the last-note globals",
            !viewer.contains("E2eeResourceKeys.lastStatusKeyNote") &&
                !viewer.contains("E2eeResourceKeys.lastHandoffNote"))
    }

    @Test
    fun healActiveStatusKeysAppliesCooldownsPreservesRemainingRecipientsAndGroupsRetryBuckets() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        val keys = read("app/src/main/java/com/nchat/app/network/E2eeResourceKeys.kt")

        assertTrue("fast retry budgets are preserved",
            repo.contains("MAX_KEY_DIST_ATTEMPTS = 5") &&
                repo.contains("longArrayOf(2_000L, 8_000L, 20_000L, 45_000L)") &&
                repo.contains("longArrayOf(2_000L, 4_000L, 8_000L, 15_000L, 30_000L, 30_000L)"))
        assertTrue("healActiveStatusKeys checks cooldown and forwards remainingRecipients",
            repo.contains("if (handoffCooldown.isCoolingDown(status.id, accountId)) return@forEach") &&
                repo.contains("explicitRecipients = remaining"))
        assertTrue("reconnect expires transient cooldowns while friend-graph change clears account cooldowns",
            repo.contains("handoffCooldown.expireTransientForAccount(it)") &&
                repo.contains("handoffCooldown.clearAccount(accountId)") &&
                repo.contains("handoffCooldown.clearAll()") &&
                repo.contains("handoffCooldown.retainOnly(liveIds)"))
        assertTrue("scheduleKeyRetry delegates to groupKeyRetryDelays and held peers are tracked per status",
            repo.contains("groupKeyRetryDelays(") &&
                keys.contains("heldPeersByStatus") &&
                keys.contains("internal fun heldStatusKeyPeers(statusId: String)"))
        assertTrue("distributeStatusKey guards empty-recipient and post-send mutations with accountEpoch and applyStatusHandoffOutcome",
            repo.contains("private val accountEpoch =") &&
                repo.contains("accountEpoch.incrementAndGet()") &&
                repo.contains("private val activeDistributionTokens =") &&
                repo.contains("activeDistributionTokens.remove(statusId, lockToken)") &&
                Regex("applyStatusHandoffOutcome\\(").findAll(repo).count() == 2 &&
                repo.contains("val stillActiveAfterSend = isActiveRun()"))
    }

    @Test
    fun fetchStatusKeyCallSitesRethrowCancellationInsteadOfRunCatching() {
        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        val store = read("app/src/main/java/com/nchat/app/feature/status/StatusMediaStore.kt")
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")

        val rethrowPattern = Regex(
            "fetchStatusKey\\([^)]*\\)\\s*}\\s*catch\\s*\\(c:\\s*kotlinx\\.coroutines\\.CancellationException\\)\\s*\\{\\s*throw c\\s*\\}"
        )
        assertFalse("StatusViewer never wraps fetchStatusKey in runCatching",
            Regex("runCatching\\s*\\{[^}]*fetchStatusKey").containsMatchIn(viewer))
        val viewerFetchCount = Regex("fetchStatusKey\\(").findAll(viewer).count()
        assertEquals("StatusViewer contains exactly five fetchStatusKey( occurrences",
            5, viewerFetchCount)
        assertEquals("all five StatusViewer fetchStatusKey call sites rethrow CancellationException",
            viewerFetchCount, rethrowPattern.findAll(viewer).count())
        assertFalse("StatusMediaStore.bytes never wraps fetchStatusKey in runCatching",
            Regex("runCatching\\s*\\{[^}]*fetchStatusKey").containsMatchIn(store))
        assertEquals("StatusMediaStore.bytes rethrows CancellationException on fetchStatusKey",
            1, rethrowPattern.findAll(store).count())
        assertFalse("StatusRepository.decryptedModel never wraps fetchStatusKey in runCatching",
            Regex("runCatching\\s*\\{[^}]*fetchStatusKey").containsMatchIn(repo))
        assertEquals("StatusRepository.decryptedModel rethrows CancellationException on fetchStatusKey",
            1, rethrowPattern.findAll(repo).count())
    }


    /**
     * The status reliability repair, as wiring: text, photo, video and the sender's hand-off.
     *
     * The logic behind each of these is pinned in `StatusReliabilityUnitTest`; this test exists
     * because a correct state model that a composable never calls fixes nothing.
     */
    @Test
    fun statusReliabilityRepairIsWiredForTextPhotoVideoAndHandoff() {
        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        val keys = read("app/src/main/java/com/nchat/app/network/E2eeResourceKeys.kt")
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")

        // ── text: a key that opens must actually open the row, and recovery must not stop ──
        assertFalse("no one-shot 'already refreshed' gate can end text recovery",
            viewer.contains("refreshedForCachedKey"))
        assertTrue("the viewer draws the phase the state model computes",
            viewer.contains("val textPhase = textPhaseFor(textKeyCached, current.keyMissing, textRecoveryPasses)"))
        assertTrue("recovery keeps asking for passes instead of stopping after one",
            viewer.contains("passes < STATUS_TEXT_RECOVERY_ATTEMPTS") &&
                viewer.contains("refreshCallback.value.invoke()"))
        assertTrue("an unreadable payload is still distinguished in state, but nothing is written on screen",
            viewer.contains("StatusTextPhase.Unreadable") &&
                viewer.contains("if (textPhase != StatusTextPhase.Unreadable)") &&
                !viewer.contains("This status could not be opened") &&
                !viewer.contains("Waiting for the encryption key"))
        assertTrue("a text status waiting for its key shows a spinner only: no note, no Retry",
            !viewer.contains("textKeyNote") &&
                !viewer.contains("textKeyAttempt") &&
                !viewer.contains("TextButton(onClick = { textKeyAttempt++ })"))
        assertTrue("the text wait surface is one quiet indicator and no text at all",
            viewer.contains("if (isPendingE2eeText) {") &&
                !viewer.contains("Opening this status"))

        // ── the ciphertext survives the model, so a late key can still open the row ──
        assertTrue("the repository keeps ciphertext for rows already on screen",
            repo.contains("private val cachedStatusPayloads") &&
                repo.contains("rememberStatusPayload(id, e2eePayload)"))
        assertEquals("one definition and one call: the failing-feed path reopens cached rows",
            2, Regex("redecryptCachedStatuses\\(").findAll(repo).count())
        val failedFeed = repo.substringAfter("if (feedResult.isFailure)").substringBefore("retainedMine")
        assertTrue("a failed feed request no longer ends decryption",
            failedFeed.contains("redecryptCachedStatuses(accountId)"))
        assertTrue("an unreadable payload is named, not left looking like 'loading'",
            repo.contains("noteStatusPayloadUnreadable(row.id)"))
        assertTrue("the payload cache is dropped with the account",
            repo.contains("cachedStatusPayloads.clear()"))

        // ── photo: one indicator, and no clock on a failure ──
        assertTrue("a failed photo load never starts the segment's clock",
            viewer.contains("fun settleFailure()") &&
                viewer.contains("fun settleSuccess()") &&
                viewer.contains("if (photoStartsClock(settledPhase))"))
        assertTrue("a failed plaintext photo settles as a failure with no Retry and no error text",
            viewer.contains("false -> {") &&
                !viewer.contains("plaintextRetry") &&
                !viewer.contains("key(plaintextRetry)") &&
                viewer.contains("is AsyncImagePainter.State.Success -> settleSuccess()") &&
                viewer.contains("is AsyncImagePainter.State.Error -> settleFailure()") &&
                !viewer.contains("Couldn't load this status"))
        assertTrue("the photo's state is keyed on the status, not on its URL",
            viewer.contains("var localImage by remember(statusId)") &&
                viewer.contains("var localThumb by remember(statusId)"))

        // ── video: lifecycle, per-status isolation, every state observed, Retry not skip ──
        assertTrue("the player belongs to exactly one status",
            viewer.contains("isVideo -> key(current.id) {"))
        for (expected in listOf(
            "Player.STATE_BUFFERING -> StatusPlaybackStage.Buffering",
            "Player.STATE_READY -> StatusPlaybackStage.Ready",
            "Player.STATE_ENDED -> StatusPlaybackStage.Ended",
            "override fun onRenderedFirstFrame()",
            "override fun onIsPlayingChanged(isPlaying: Boolean)",
            "override fun onPlayerError(error: PlaybackException)",
            "errorCode=\${error.errorCode}"
        )) {
            assertTrue("StatusVideo observes: $expected", viewer.contains(expected))
        }
        assertTrue("the bar advances only while the clip is actually playing",
            viewer.contains("videoAdvancesProgress(phaseNow, playingNow && view.isPlaying)"))
        assertTrue("the poster is held until the first frame renders",
            viewer.contains("graphicsLayer { alpha = if (ready) 1f else 0f }"))
        assertTrue("the player is built once per status/url, with no Retry token driving a rebuild",
            !viewer.contains("retryToken") &&
                viewer.contains("DisposableEffect(statusId, url, resolved)"))
        val failureBlock = viewer.substringAfter("val failureUpdate").substringBefore("// A new item starts")
        assertFalse("a failed clip is never auto-skipped to the next update",
            failureBlock.contains("advanceAt("))
        assertTrue("the stall watch is fed delivered bytes as well as player positions",
            viewer.contains("networkBytes = byteCounter.total") &&
                viewer.contains("private fun countingClient("))

        // ── hand-off: per status, neutral words, and no claim of a delivery that did not happen ──
        assertTrue("the viewer no longer renders any hand-off line; the per-status store stays for diagnosis",
            !viewer.contains("handoffNoteFor") &&
                !viewer.contains("lastHandoffNote") &&
                keys.contains("fun handoffNoteFor(statusId: String): String"))
        assertTrue("the note is stored per status and cleared with the account",
            keys.contains("fun handoffNoteFor(statusId: String): String") &&
                keys.contains("fun noteStatusHandoff(statusId: String, note: String)") &&
                keys.contains("handoffNotesByStatus.clear()"))
        assertTrue("every hand-off publication is scoped to its own status",
            !repo.contains("lastHandoffNote =") &&
                repo.contains("noteStatusHandoff(statusId,") &&
                repo.contains("noteStatusHandoff(dto.id,") &&
                repo.contains("noteStatusHandoff(created.id,"))
        assertTrue("a missing bundle is reported in neutral words, not as a fact about the friend",
            keys.contains("add(statusHandoffShortfall(totalSealFailed))") &&
                !keys.contains("add(\"could not seal for"))
        assertTrue("an opened key and an unreadable payload are separate notes",
            keys.contains("PAYLOAD_UNREADABLE_NOTE") &&
                keys.contains("fun noteStatusPayloadUnreadable(statusId: String)"))
        assertTrue("delivery is only called complete when nothing is left undelivered",
            keys.contains("\"sent to all \${recipientIds.size} friend(s)\""))
    }

    @Test
    fun statusViewerRendersNoInternalDiagnostics() {
        val viewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")
        val screen = read("app/src/main/java/com/nchat/app/feature/status/StatusScreen.kt")
        val preview = read("app/src/main/java/com/nchat/app/feature/status/StatusPreviewScreen.kt")

        // Every sentence the audit found on screen, in the exact words the user quoted.
        val banned = listOf(
            "Waiting for the encryption key",
            "Opening this status",
            "This status could not be opened",
            "server says:",
            "No key for this status",
            "keys are registered",
            "key opened",
            "Key delivery",
            "could not seal",
            "retry 1 of 5",
            "retry 4 of 5",
            "Retry",
            "Couldn't play this video",
            "Couldn't load this status"
        )
        for (source in listOf("viewer" to viewer, "status screen" to screen)) {
            for (phrase in banned) {
                assertFalse("${source.first} renders no \"$phrase\"", source.second.contains(phrase))
            }
        }
        // The composer's own post-retry control is the one honest Retry left in this feature.
        assertTrue("the composer keeps its own post Retry", preview.contains("Retry"))

        // Hiding must not have disabled recovery: the mechanisms are all still here.
        for (mechanism in listOf(
            "KEY_POLL_DELAYS_MS",
            "for (waitMs in KEY_POLL_DELAYS_MS)",
            "if (tryDirectKeyFetch()) return@LaunchedEffect",
            "refreshCallback.value.invoke()",
            "passes < STATUS_TEXT_RECOVERY_ATTEMPTS",
            "E2eeResourceKeys.fetchStatusKey(statusId, ownerId)",
            "settleSuccess()",
            "settleFailure()",
            "networkBytes = byteCounter.total"
        )) {
            assertTrue("recovery retained: $mechanism", viewer.contains(mechanism))
        }
        val repoText = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        assertTrue("the repository still reopens cached payloads",
            repoText.contains("redecryptCachedStatuses(") &&
                repoText.contains("noteStatusPayloadUnreadable(row.id)"))
    }

    @Test
    fun revealEnvelopeAndResourceKeyFetchesRethrowCancellationException() {
        val keys = read("app/src/main/java/com/nchat/app/network/E2eeResourceKeys.kt")

        val revealBlock = keys.substringAfter("private suspend fun revealEnvelope(")
            .substringBefore("internal fun confirmedStatusKeyRecipients(")
        val pollBlock = keys.substringAfter("suspend fun fetchPollKey(")
            .substringBefore("suspend fun distributeProfileKey(")
        val profileBlock = keys.substringAfter("suspend fun fetchProfileKey(")
            .substringBefore("suspend fun distributeSFrameKey(")
        val sframeBlock = keys.substringAfter("suspend fun fetchSFrameKeys(")
            .substringBefore("internal data class OwnKeysVerdict(")

        for ((name, block) in listOf(
            "revealEnvelope" to revealBlock,
            "fetchPollKey" to pollBlock,
            "fetchProfileKey" to profileBlock,
            "fetchSFrameKeys" to sframeBlock
        )) {
            val cancelIdx = block.indexOf("catch (cancelled: kotlinx.coroutines.CancellationException)")
            val genericIdx = block.indexOf("catch (error: Exception)").takeIf { it >= 0 }
                ?: block.indexOf("catch (_: Exception)")
            assertTrue("$name rethrows CancellationException before generic Exception catch",
                cancelIdx >= 0 && genericIdx > cancelIdx && block.contains("throw cancelled"))
        }
    }
}
