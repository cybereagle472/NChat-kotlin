package com.nchat.app.feature.status

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import com.nchat.app.core.diagnostics.ExitReasons
import com.nchat.app.data.repository.OutboxOwnerGuard
import com.nchat.app.data.repository.SerialOutboxRunner
import com.nchat.app.data.repository.StatusHandoffCleanup
import com.nchat.app.data.repository.StatusRefreshCoordinator
import com.nchat.app.network.ApiException
import com.nchat.app.network.E2eePayload
import com.nchat.app.network.E2eeResourceKeys
import com.nchat.app.network.E2eeStatus
import com.nchat.app.network.encodeBase64
import com.nchat.app.network.sendStatusKeyWithRetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Executable unit tests for pure logic added in the status & diagnostics fixes
 * (runs under Gradle `:app:testDebugUnitTest` against the full module classpath).
 */
class StatusFixesUnitTest {

    @Test
    fun statusKeyFetchBatchesDeduplicateAndCapAtWorkerLimit() {
        val items = (1..250).map { "s-$it" to "owner-$it" } + ("s-1" to "owner-dup")
        val batches = E2eeResourceKeys.statusKeyFetchBatches(items)
        assertEquals(3, batches.size)
        assertEquals(100, batches[0].size)
        assertEquals(100, batches[1].size)
        assertEquals(50, batches[2].size)
        assertEquals("owner-1", batches[0].first().second)
    }

    @Test
    fun validateResourceKeyChecksTypeAndExactLength() {
        val goodKey = ByteArray(E2eeStatus.KEY_BYTES) { (it + 1).toByte() }
        val encodedGood = encodeBase64(goodKey)
        assertArrayEquals(
            goodKey,
            E2eeResourceKeys.validateResourceKey(
                E2eePayload(E2eePayload.STATUS_KEY, encodedGood),
                E2eePayload.STATUS_KEY,
                E2eeStatus.KEY_BYTES
            )
        )
        // Wrong payload type must be rejected.
        assertNull(
            E2eeResourceKeys.validateResourceKey(
                E2eePayload(E2eePayload.POLL_KEY, encodedGood),
                E2eePayload.STATUS_KEY,
                E2eeStatus.KEY_BYTES
            )
        )
        // Short key must be rejected.
        assertNull(
            E2eeResourceKeys.validateResourceKey(
                E2eePayload(E2eePayload.STATUS_KEY, encodeBase64(ByteArray(16))),
                E2eePayload.STATUS_KEY,
                E2eeStatus.KEY_BYTES
            )
        )
        // Blank payload body must be rejected.
        assertNull(
            E2eeResourceKeys.validateResourceKey(
                E2eePayload(E2eePayload.STATUS_KEY, ""),
                E2eePayload.STATUS_KEY,
                E2eeStatus.KEY_BYTES
            )
        )
    }

    @Test
    fun sealedVideoRetriesOnlyTransientErrorsAndCapsLowRamPulls() {
        assertTrue(SealedVideoSource.shouldRetryRangeStatus(429))
        assertTrue(SealedVideoSource.shouldRetryRangeStatus(500))
        assertTrue(SealedVideoSource.shouldRetryRangeStatus(503))
        assertFalse(SealedVideoSource.shouldRetryRangeStatus(200))
        assertFalse(SealedVideoSource.shouldRetryRangeStatus(401))
        assertFalse(SealedVideoSource.shouldRetryRangeStatus(403))
        assertFalse(SealedVideoSource.shouldRetryRangeStatus(404))
        assertFalse(SealedVideoSource.shouldRetryRangeStatus(416))

        val chunk = E2eeStatus.CHUNKED_CHUNK_BYTES // 128 KiB
        assertEquals(2, SealedVideoSource.pullRecordCount(isFirstPull = true, lowRam = false, chunkBytes = chunk))
        assertEquals(6, SealedVideoSource.pullRecordCount(isFirstPull = false, lowRam = false, chunkBytes = chunk))
        assertEquals(2, SealedVideoSource.pullRecordCount(isFirstPull = false, lowRam = true, chunkBytes = chunk))
        assertEquals(1, SealedVideoSource.pullRecordCount(isFirstPull = false, lowRam = false, chunkBytes = 0))
    }

    @Test
    fun exitReasonsDescribeSigkillAsOsKillNotProvenCrash() {
        val sigkill = ExitReasons.formatExitReason(ApplicationExitInfo.REASON_SIGNALED, 9)
        assertTrue(sigkill.contains("SIGKILL"))
        assertTrue(sigkill.contains("signal 9"))
        assertFalse(sigkill.contains("crash in app code"))

        val otherSig = ExitReasons.formatExitReason(ApplicationExitInfo.REASON_SIGNALED, 15)
        assertEquals("killed by signal 15", otherSig)

        assertEquals(
            "foreground_service",
            ExitReasons.importanceName(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE)
        )
        assertEquals(
            "cached",
            ExitReasons.importanceName(ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED)
        )
    }

    @Test
    fun confirmedStatusKeyRecipientsHandlesSuccessRotationAndMixedSkips() {
        val batch = listOf("p1", "p2", "p3")
        assertEquals(
            setOf("p1", "p2", "p3"),
            E2eeResourceKeys.confirmedStatusKeyRecipients(batch, success = true, skipped = 0, identityChanged = emptyList())
        )
        assertEquals(
            setOf("p1", "p3"),
            E2eeResourceKeys.confirmedStatusKeyRecipients(batch, success = true, skipped = 1, identityChanged = listOf("p2", "other"))
        )
        // Mixed skip (1 privacy skip + 1 rotation): unsafe to acknowledge any recipient in batch.
        assertEquals(
            emptySet<String>(),
            E2eeResourceKeys.confirmedStatusKeyRecipients(batch, success = true, skipped = 2, identityChanged = listOf("p2"))
        )
        // Failed response must never acknowledge recipients.
        assertEquals(
            emptySet<String>(),
            E2eeResourceKeys.confirmedStatusKeyRecipients(batch, success = false, skipped = 0, identityChanged = emptyList())
        )
    }

    @Test
    fun keyPollDelaysMatchFourteenStep116SecondCadence() {
        assertEquals(14, KEY_POLL_DELAYS_MS.size)
        assertEquals(116_000L, KEY_POLL_DELAYS_MS.sum())
    }

    @Test
    fun sealedVideoWaitBackoffWakesOnAbortAndRestoresInterruptFlag() {
        val lock = Object()
        val aborted = AtomicBoolean(false)
        val started = CountDownLatch(1)
        val result = AtomicReference<Boolean?>(null)
        val worker = Thread {
            started.countDown()
            result.set(
                SealedVideoSource.waitBackoff(
                    lock = lock,
                    delayMs = 5_000L,
                    isAborted = { aborted.get() },
                    onInterrupted = { aborted.set(true) }
                )
            )
        }
        worker.start()
        assertTrue(started.await(1, TimeUnit.SECONDS))
        Thread.sleep(40)
        synchronized(lock) {
            aborted.set(true)
            lock.notifyAll()
        }
        worker.join(1_000)
        assertFalse("worker should exit quickly on close()", worker.isAlive)
        assertEquals(false, result.get())

        val interruptedAborted = AtomicBoolean(false)
        val interruptFlagPreserved = AtomicBoolean(false)
        val started2 = CountDownLatch(1)
        val result2 = AtomicReference<Boolean?>(null)
        val worker2 = Thread {
            started2.countDown()
            result2.set(
                SealedVideoSource.waitBackoff(
                    lock = lock,
                    delayMs = 5_000L,
                    isAborted = { interruptedAborted.get() },
                    onInterrupted = { interruptedAborted.set(true) }
                )
            )
            interruptFlagPreserved.set(Thread.currentThread().isInterrupted)
        }
        worker2.start()
        assertTrue(started2.await(1, TimeUnit.SECONDS))
        Thread.sleep(40)
        worker2.interrupt()
        worker2.join(1_000)
        assertFalse(worker2.isAlive)
        assertEquals(false, result2.get())
        assertTrue("onInterrupted should mark aborted", interruptedAborted.get())
        assertTrue("interrupt flag must be restored", interruptFlagPreserved.get())
    }

    @Test
    fun statusRefreshCoordinatorCoalescesCapsBurstsAndIsolatesAccounts() = runBlocking {
        // 1. Simultaneous requests coalesce into one runner, followed by one follow-up pass.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val activeAccount = AtomicReference("acct-a")
            val runs = AtomicInteger(0)
            val maxConcurrent = AtomicInteger(0)
            val inFlight = AtomicInteger(0)
            val firstStarted = CompletableDeferred<Unit>()
            val releaseFirst = CompletableDeferred<Unit>()
            val secondDone = CompletableDeferred<Unit>()
            val coordinator = StatusRefreshCoordinator(
                stateLock = Any(),
                statusRefreshMutex = Mutex(),
                scope = scope,
                isAccountActive = { activeAccount.get() == it },
                runSnapshot = {
                    val now = inFlight.incrementAndGet()
                    maxConcurrent.accumulateAndGet(now, ::maxOf)
                    try {
                        val n = runs.incrementAndGet()
                        if (n == 1) {
                            firstStarted.complete(Unit)
                            releaseFirst.await()
                        } else if (n == 2) {
                            secondDone.complete(Unit)
                        }
                        false
                    } finally {
                        inFlight.decrementAndGet()
                    }
                }
            )
            coordinator.request("acct-a")
            firstStarted.await()
            repeat(5) { coordinator.request("acct-a") }
            releaseFirst.complete(Unit)
            secondDone.await()
            Thread.sleep(50)
            assertEquals(1, maxConcurrent.get())
            assertEquals(2, runs.get())
        } finally {
            scope.cancel()
        }

        // 2. Version-moved burst caps at 3 passes and schedules exactly one deferred follow-up.
        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val passes = AtomicInteger(0)
            val deferredCalls = AtomicInteger(0)
            val deferredGate = CompletableDeferred<Unit>()
            val fourthDone = CompletableDeferred<Unit>()
            val coordinator = StatusRefreshCoordinator(
                stateLock = Any(),
                statusRefreshMutex = Mutex(),
                scope = scope2,
                isAccountActive = { it == "acct-a" },
                runSnapshot = {
                    val n = passes.incrementAndGet()
                    if (n >= 4) fourthDone.complete(Unit)
                    n < 4 // simulate status:keys-ready / mutation invalidating passes 1..3
                },
                delayFn = {
                    deferredCalls.incrementAndGet()
                    deferredGate.await()
                }
            )
            coordinator.request("acct-a")
            Thread.sleep(80)
            assertEquals("burst must cap at 3 passes", 3, passes.get())
            assertEquals("exactly one deferred follow-up", 1, deferredCalls.get())
            // Calling request again cancels deferred cleanly and finishes pass 4 without duplicating deferred.
            deferredGate.complete(Unit)
            fourthDone.await()
            assertEquals(4, passes.get())
            assertEquals(1, deferredCalls.get())
        } finally {
            scope2.cancel()
        }

        // 3. LAZY coalescing on a paused single-thread executor: multiple calls before
        //    the first coroutine dispatches start only one job and coalesce cleanly.
        val queued = java.util.ArrayDeque<Runnable>()
        val manualDispatcher = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                queued.addLast(block)
            }
        }
        val lazyScope = CoroutineScope(SupervisorJob() + manualDispatcher)
        try {
            val lazyRuns = AtomicInteger(0)
            val coordinator = StatusRefreshCoordinator(
                stateLock = Any(),
                statusRefreshMutex = Mutex(),
                scope = lazyScope,
                isAccountActive = { it == "acct-a" },
                runSnapshot = {
                    lazyRuns.incrementAndGet()
                    false
                }
            )
            repeat(5) { coordinator.request("acct-a") }
            assertEquals("all calls before dispatch must coalesce into 1 LAZY job", 1, queued.size)
            while (queued.isNotEmpty()) queued.removeFirst().run()
            assertEquals(2, lazyRuns.get())
        } finally {
            lazyScope.cancel()
        }

        // 4. Duplicate deferred prevention: requests arriving during deferred wait supersede
        //    it cleanly instead of creating multiple deferred runners.
        val scope4 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val passes = AtomicInteger(0)
            val deferredCalls = AtomicInteger(0)
            val deferredStarted = CompletableDeferred<Unit>()
            val afterBurstDone = CompletableDeferred<Unit>()
            val coordinator = StatusRefreshCoordinator(
                stateLock = Any(),
                statusRefreshMutex = Mutex(),
                scope = scope4,
                isAccountActive = { it == "acct-a" },
                runSnapshot = {
                    val n = passes.incrementAndGet()
                    if (n == 4) afterBurstDone.complete(Unit)
                    n <= 3
                },
                delayFn = {
                    deferredCalls.incrementAndGet()
                    deferredStarted.complete(Unit)
                    CompletableDeferred<Unit>().await()
                }
            )
            coordinator.request("acct-a")
            deferredStarted.await()
            assertEquals(3, passes.get())
            assertEquals(1, deferredCalls.get())
            coordinator.request("acct-a")
            afterBurstDone.await()
            Thread.sleep(50)
            assertEquals(4, passes.get())
            assertEquals("request must not spawn a second deferred job", 1, deferredCalls.get())
        } finally {
            scope4.cancel()
        }

        // 5. External cancel cleans up activeRefreshJob via === self so subsequent requests run.
        val scope5 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val started = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val secondRan = CompletableDeferred<Unit>()
            val attempt = AtomicInteger(0)
            val coordinator = StatusRefreshCoordinator(
                stateLock = Any(),
                statusRefreshMutex = Mutex(),
                scope = scope5,
                isAccountActive = { it == "acct-a" },
                runSnapshot = {
                    if (attempt.incrementAndGet() == 1) {
                        started.complete(Unit)
                        try {
                            CompletableDeferred<Unit>().await()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            cancelled.complete(Unit)
                            throw e
                        }
                    } else {
                        secondRan.complete(Unit)
                    }
                    false
                }
            )
            coordinator.request("acct-a")
            started.await()
            coordinator.cancelAll()
            cancelled.await()
            coordinator.request("acct-a")
            secondRan.await()
        } finally {
            scope5.cancel()
        }

        // 6. Account switch A -> B cancels A and allows B to run immediately.
        val scope6 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val activeAccount = AtomicReference("acct-a")
            val aStarted = CompletableDeferred<Unit>()
            val aCancelled = CompletableDeferred<Unit>()
            val bDone = CompletableDeferred<Unit>()
            val coordinator = StatusRefreshCoordinator(
                stateLock = Any(),
                statusRefreshMutex = Mutex(),
                scope = scope6,
                isAccountActive = { activeAccount.get() == it },
                runSnapshot = { acct ->
                    if (acct == "acct-a") {
                        aStarted.complete(Unit)
                        try {
                            CompletableDeferred<Unit>().await()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            aCancelled.complete(Unit)
                            throw e
                        }
                    } else {
                        bDone.complete(Unit)
                    }
                    false
                }
            )
            coordinator.request("acct-a")
            aStarted.await()
            activeAccount.set("acct-b")
            coordinator.cancelAll()
            aCancelled.await()
            coordinator.request("acct-b")
            bDone.await()
        } finally {
            scope6.cancel()
        }
    }

    @Test
    fun statusHandoffCleanupIsStrictlyAccountScoped() {
        val allKeys = setOf(
            StatusHandoffCleanup.keyFor("acct-a", "s1"),
            StatusHandoffCleanup.keyFor("acct-a", "s2"),
            StatusHandoffCleanup.keyFor("acct-a1", "s3"),
            StatusHandoffCleanup.keyFor("acct-b", "s1"),
            "legacy-no-colon"
        )

        assertEquals(
            setOf("acct-a:s1", "acct-a:s2"),
            StatusHandoffCleanup.keysToRemoveForAccount(allKeys, "acct-a")
        )
        assertTrue(StatusHandoffCleanup.keysToRemoveForAccount(allKeys, "").isEmpty())
        assertTrue(StatusHandoffCleanup.keysToRemoveForAccount(allKeys, "   ").isEmpty())
        assertEquals(
            setOf("acct-b:s1"),
            StatusHandoffCleanup.keysToRemoveForAccount(allKeys, "acct-b")
        )
    }

    @Test
    fun statusHandoffPruningRemovesDeletedAndExpiredWithoutDroppingActiveOrOtherAccounts() {
        val allKeys = setOf(
            StatusHandoffCleanup.keyFor("acct-a", "active"),
            StatusHandoffCleanup.keyFor("acct-a", "deleted"),
            StatusHandoffCleanup.keyFor("acct-a", "expired"),
            "acct-a:",
            StatusHandoffCleanup.keyFor("acct-b", "deleted"),
            StatusHandoffCleanup.keyFor("acct-b", "expired")
        )

        // When mineResult failed (pruneNonLive = false), only explicitly deleted (and blank) IDs go.
        assertEquals(
            setOf("acct-a:deleted", "acct-a:"),
            StatusHandoffCleanup.keysToPruneForAccount(
                allKeys = allKeys,
                accountId = "acct-a",
                deletedIds = setOf("deleted"),
                liveIds = setOf("active"),
                pruneNonLive = false
            )
        )

        // When mineResult succeeded (pruneNonLive = true), deleted and expired go while active and acct-b stay.
        assertEquals(
            setOf("acct-a:deleted", "acct-a:expired", "acct-a:"),
            StatusHandoffCleanup.keysToPruneForAccount(
                allKeys = allKeys,
                accountId = "acct-a",
                deletedIds = setOf("deleted"),
                liveIds = setOf("active"),
                pruneNonLive = true
            )
        )
        assertTrue(StatusHandoffCleanup.keysToPruneForAccount(allKeys, "", setOf("deleted"), emptySet(), true).isEmpty())
    }

    @Test
    fun serialOutboxRunnerPreservesEnqueueOrderOffCallerThreadAndIsolatesErrors() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val recorded = Collections.synchronizedList(mutableListOf<Int>())
            val callerThread = Thread.currentThread().id
            val sawDifferentThread = AtomicBoolean(false)
            val errors = Collections.synchronizedList(mutableListOf<Throwable>())
            val done = CompletableDeferred<Unit>()
            val runner = SerialOutboxRunner(
                scope = scope,
                dispatcher = Dispatchers.IO,
                onError = { errors += it }
            )
            val total = 50
            for (i in 0 until total) {
                assertTrue(
                    runner.submit {
                        if (Thread.currentThread().id != callerThread) sawDifferentThread.set(true)
                        if (i % 5 == 0) delay(2L)
                        recorded += i
                        if (i == 7) throw IllegalStateException("boom")
                        if (i == total - 1) done.complete(Unit)
                    }
                )
            }
            done.await()
            assertEquals((0 until total).toList(), recorded.toList())
            assertTrue("expected SerialOutboxRunner tasks to execute off the calling thread", sawDifferentThread.get())
            assertEquals(1, errors.size)
            assertTrue(errors.single() is IllegalStateException)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun sendStatusKeyWithRetryRethrowsCancellationWithoutRecordingFailure() = runBlocking {
        var attempts = 0
        var otherErrors = 0
        var httpErrors = 0
        var delays = 0
        var cancelled = false
        try {
            sendStatusKeyWithRetry<String>(
                attempts = 3,
                onHttpError = { httpErrors++ },
                onOtherError = { otherErrors++ },
                delayBetweenAttempts = { delays++ }
            ) {
                attempts++
                throw CancellationException("caller cancelled")
            }
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue("CancellationException must propagate immediately", cancelled)
        assertEquals(1, attempts)
        assertEquals(0, otherErrors)
        assertEquals(0, httpErrors)
        assertEquals(0, delays)

        // Confirm HTTP + transient failures still retry and return null when exhausted.
        val httpStatuses = mutableListOf<Int>()
        val retryDelays = mutableListOf<Long>()
        var transientErrors = 0
        val result = sendStatusKeyWithRetry<String>(
            attempts = 3,
            onHttpError = { httpStatuses += it },
            onOtherError = { transientErrors++ },
            delayBetweenAttempts = { retryDelays += it }
        ) {
            if (httpStatuses.isEmpty()) throw ApiException(502, "bad gateway")
            throw RuntimeException("offline")
        }
        assertNull(result)
        assertEquals(listOf(502), httpStatuses)
        assertEquals(2, transientErrors)
        assertEquals(listOf(400L, 800L), retryDelays)
    }

    @Test
    fun serialOutboxRunnerIsolatesTaskCancellationAndContinuesFifo() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val recorded = Collections.synchronizedList(mutableListOf<String>())
            val errors = Collections.synchronizedList(mutableListOf<Throwable>())
            val done = CompletableDeferred<Unit>()
            val runner = SerialOutboxRunner(scope, Dispatchers.IO, onError = { errors += it })

            assertTrue(runner.submit {
                recorded += "A-cancel"
                throw CancellationException("isolated task cancellation")
            })
            assertTrue(runner.submit {
                recorded += "B"
            })
            assertTrue(runner.submit {
                recorded += "C"
                done.complete(Unit)
            })
            done.await()
            assertEquals(listOf("A-cancel", "B", "C"), recorded.toList())
            assertTrue("isolated task cancellation must not invoke onError", errors.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun serialOutboxRunnerHandlesConsumerCancellationScopeCancellationAndCapacity(): Unit = runBlocking {
        // 1) Direct consumer Job cancellation while scope remains active resets/restarts cleanly.
        val activeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val gate = CompletableDeferred<Unit>()
            val firstStarted = CompletableDeferred<Unit>()
            val secondRan = CompletableDeferred<Unit>()
            val thirdRan = CompletableDeferred<Unit>()
            val runner = SerialOutboxRunner(activeScope, Dispatchers.IO)

            assertTrue(runner.submit {
                firstStarted.complete(Unit)
                gate.await()
            })
            firstStarted.await()
            assertTrue(runner.submit { secondRan.complete(Unit) })
            val firstWorker = runner.currentWorker()
            assertTrue("active worker must exist", firstWorker != null && firstWorker.isActive)
            firstWorker!!.cancel()
            secondRan.await()
            assertTrue(runner.submit { thirdRan.complete(Unit) })
            thirdRan.await()
        } finally {
            activeScope.cancel()
        }

        // 2) Scope cancellation terminates permanently and rejects subsequent submissions.
        val dyingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val rejectedCount = AtomicInteger(0)
        val scopeRunner = SerialOutboxRunner(
            scope = dyingScope,
            dispatcher = Dispatchers.IO,
            onRejected = { rejectedCount.incrementAndGet() }
        )
        dyingScope.cancel()
        assertFalse(scopeRunner.submit { })
        assertEquals(0, scopeRunner.queuedCount())
        assertEquals(1, rejectedCount.get())

        // 3) Explicit close clears queued tasks and rejects future submissions.
        val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val block = CompletableDeferred<Unit>()
            val started = CompletableDeferred<Unit>()
            val closeRunner = SerialOutboxRunner(closeScope, Dispatchers.IO)
            assertTrue(closeRunner.submit {
                started.complete(Unit)
                block.await()
            })
            started.await()
            assertTrue(closeRunner.submit { })
            closeRunner.close()
            assertEquals(0, closeRunner.queuedCount())
            assertFalse(closeRunner.submit { })
        } finally {
            closeScope.cancel()
        }

        // 4) Bounded queue rejects submissions beyond maxQueueSize.
        val capScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val block = CompletableDeferred<Unit>()
            val started = CompletableDeferred<Unit>()
            val capRunner = SerialOutboxRunner(capScope, Dispatchers.IO, maxQueueSize = 2)
            assertTrue(capRunner.submit {
                started.complete(Unit)
                block.await()
            })
            started.await()
            assertTrue(capRunner.submit { })
            assertTrue(capRunner.submit { })
            assertFalse(capRunner.submit { })
            block.complete(Unit)
        } finally {
            capScope.cancel()
        }
    }

    @Test
    fun statusHandoffClearExceptAccountSupportsColdReplacementWithoutDroppingArriving() {
        val allKeys = setOf(
            StatusHandoffCleanup.keyFor("acct-a", "s1"),
            StatusHandoffCleanup.keyFor("acct-a", "s2"),
            StatusHandoffCleanup.keyFor("acct-b", "s1"),
            StatusHandoffCleanup.keyFor("acct-b1", "s3"),
            "legacy-no-colon"
        )
        assertEquals(
            setOf("acct-a:s1", "acct-a:s2", "acct-b1:s3", "legacy-no-colon"),
            StatusHandoffCleanup.keysToRemoveExceptAccount(allKeys, "acct-b")
        )
        assertTrue(StatusHandoffCleanup.keysToRemoveExceptAccount(allKeys, "").isEmpty())
        assertTrue(StatusHandoffCleanup.keysToRemoveExceptAccount(allKeys, "   ").isEmpty())
    }

    @Test
    fun outboxOwnerGuardBlocksEmptyAndSwitchedAccountsBeforeEnqueueAndDelivery() = runBlocking {
        assertNull(OutboxOwnerGuard.captureOwner { "" })
        assertNull(OutboxOwnerGuard.captureOwner { "   " })
        assertEquals("acct-a", OutboxOwnerGuard.captureOwner { "acct-a" })

        val activeUser = AtomicReference("acct-a")
        val enqueuedOwners = Collections.synchronizedList(mutableListOf<String>())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val gate = CompletableDeferred<Unit>()
            val blockerStarted = CompletableDeferred<Unit>()
            val enqueueAttemptDone = CompletableDeferred<Unit>()
            val runner = SerialOutboxRunner(scope, Dispatchers.IO)

            assertTrue(runner.submit {
                blockerStarted.complete(Unit)
                gate.await()
            })
            blockerStarted.await()

            val owner1 = OutboxOwnerGuard.captureOwner { activeUser.get() }!!
            assertTrue(runner.submit {
                if (OutboxOwnerGuard.isStillOwner(owner1) { activeUser.get() }) {
                    enqueuedOwners += owner1
                }
                enqueueAttemptDone.complete(Unit)
            })
            // Switch to acct-b before the queued task executes.
            activeUser.set("acct-b")
            gate.complete(Unit)
            enqueueAttemptDone.await()
            assertTrue("switched account must skip deferred enqueue", enqueuedOwners.isEmpty())

            // Delivery checks: matching owner allowed, legacy blank allowed for matching active owner,
            // switched/logged-out owner denied.
            assertTrue(OutboxOwnerGuard.canDeliver("acct-b", "acct-b") { activeUser.get() })
            assertTrue(OutboxOwnerGuard.canDeliver("acct-b", "") { activeUser.get() })
            assertFalse(OutboxOwnerGuard.canDeliver("acct-a", "acct-a") { activeUser.get() })
            assertFalse(OutboxOwnerGuard.canDeliver("acct-a", "") { activeUser.get() })
            assertFalse(OutboxOwnerGuard.canDeliver("acct-b", "acct-a") { activeUser.get() })
            activeUser.set("")
            assertFalse(OutboxOwnerGuard.canDeliver("acct-b", "acct-b") { activeUser.get() })
            assertFalse(OutboxOwnerGuard.canDeliver("", "") { activeUser.get() })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun serialOutboxRunnerPreventsDuplicateWorkerWhileFirstIsLazyUnstarted() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val pausedBeforeStart = CountDownLatch(1)
            val allowStart = CountDownLatch(1)
            val firstHook = AtomicBoolean(true)
            val firstWorkerRef = AtomicReference<Job?>(null)
            val active = AtomicInteger(0)
            val maxActive = AtomicInteger(0)
            val events = Collections.synchronizedList(mutableListOf<Int>())
            val done = CompletableDeferred<Unit>()
            val runner = SerialOutboxRunner(
                scope = scope,
                dispatcher = Dispatchers.Default,
                beforeWorkerStart = { job ->
                    if (firstHook.compareAndSet(true, false)) {
                        assertFalse("lazy worker must be unstarted", job.isActive)
                        assertFalse("lazy worker must not be completed", job.isCompleted)
                        assertFalse("lazy worker must not be cancelled", job.isCancelled)
                        firstWorkerRef.set(job)
                        pausedBeforeStart.countDown()
                        assertTrue(allowStart.await(5, TimeUnit.SECONDS))
                    }
                }
            )

            val t1 = executor.submit {
                assertTrue(runner.submit {
                    val c = active.incrementAndGet()
                    maxActive.updateAndGet { maxOf(it, c) }
                    try {
                        events += 1
                    } finally {
                        active.decrementAndGet()
                    }
                })
            }
            assertTrue(pausedBeforeStart.await(5, TimeUnit.SECONDS))
            val lazyJob = firstWorkerRef.get()
            assertTrue(lazyJob != null && !lazyJob.isActive && !lazyJob.isCompleted)

            // Second concurrent submission must reuse the reserved lazy worker, not replace it.
            assertTrue(runner.submit {
                val c = active.incrementAndGet()
                maxActive.updateAndGet { maxOf(it, c) }
                try {
                    events += 2
                    done.complete(Unit)
                } finally {
                    active.decrementAndGet()
                }
            })
            assertSame("unstarted lazy worker must not be replaced", lazyJob, runner.currentWorker())
            allowStart.countDown()
            t1.get(5, TimeUnit.SECONDS)
            withTimeout(5_000L) { done.await() }
            assertEquals(1, maxActive.get())
            assertEquals(listOf(1, 2), events.toList())
        } finally {
            executor.shutdownNow()
            scope.cancel()
        }
    }

    @Test
    fun serialOutboxRunnerBlocksReplacementDuringCancellingFinallyPhase() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val inTask = CompletableDeferred<Unit>()
            val inFinally = CompletableDeferred<Unit>()
            val releaseFinally = CountDownLatch(1)
            val task2Started = AtomicBoolean(false)
            val task2Done = CompletableDeferred<Unit>()
            val active = AtomicInteger(0)
            val maxActive = AtomicInteger(0)
            val events = Collections.synchronizedList(mutableListOf<String>())
            val runner = SerialOutboxRunner(scope, Dispatchers.Default)

            assertTrue(runner.submit {
                val c = active.incrementAndGet()
                maxActive.updateAndGet { maxOf(it, c) }
                try {
                    events += "T1-start"
                    inTask.complete(Unit)
                    try {
                        CompletableDeferred<Unit>().await()
                    } finally {
                        events += "T1-finally-start"
                        inFinally.complete(Unit)
                        assertTrue(releaseFinally.await(5, TimeUnit.SECONDS))
                        events += "T1-finally-end"
                    }
                } finally {
                    active.decrementAndGet()
                }
            })
            withTimeout(5_000L) { inTask.await() }
            val worker1 = runner.currentWorker()!!
            worker1.cancel()
            withTimeout(5_000L) { inFinally.await() }
            assertFalse(worker1.isActive)
            assertFalse(worker1.isCompleted)
            assertTrue(worker1.isCancelled)

            assertTrue(runner.submit {
                task2Started.set(true)
                val c = active.incrementAndGet()
                maxActive.updateAndGet { maxOf(it, c) }
                try {
                    events += "T2"
                    task2Done.complete(Unit)
                } finally {
                    active.decrementAndGet()
                }
            })
            assertSame("cancelling worker must keep reservation until finally exits", worker1, runner.currentWorker())
            assertFalse("task2 must not start while task1 finally is still running", task2Started.get())
            releaseFinally.countDown()
            withTimeout(5_000L) { task2Done.await() }
            assertEquals(1, maxActive.get())
            assertEquals(listOf("T1-start", "T1-finally-start", "T1-finally-end", "T2"), events.toList())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun serialOutboxRunnerEnforcesSingleActiveTaskAndExactlyOnceAcrossManySubmitters() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val executor = Executors.newFixedThreadPool(16)
        try {
            val threadCount = 16
            val perThread = 10
            val total = threadCount * perThread
            val startGate = CountDownLatch(1)
            val done = CountDownLatch(total)
            val active = AtomicInteger(0)
            val maxActive = AtomicInteger(0)
            val counts = Array(total) { AtomicInteger(0) }
            val runner = SerialOutboxRunner(scope, Dispatchers.IO)

            val futures = (0 until threadCount).map { t ->
                executor.submit {
                    startGate.await()
                    for (k in 0 until perThread) {
                        val id = t * perThread + k
                        assertTrue(runner.submit {
                            val c = active.incrementAndGet()
                            maxActive.updateAndGet { maxOf(it, c) }
                            try {
                                counts[id].incrementAndGet()
                                Thread.yield()
                            } finally {
                                active.decrementAndGet()
                                done.countDown()
                            }
                        })
                    }
                }
            }
            startGate.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertEquals(1, maxActive.get())
            assertTrue("every submitted task must execute exactly once", counts.all { it.get() == 1 })
        } finally {
            executor.shutdownNow()
            scope.cancel()
        }
    }

    @Test
    fun serialOutboxRunnerPreservesFifoForOrderedSubmissionsAcrossThreads() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val executor = Executors.newFixedThreadPool(4)
        try {
            val total = 40
            val gates = Array(total + 1) { CountDownLatch(1) }
            gates[0].countDown()
            val blockerStarted = CompletableDeferred<Unit>()
            val releaseBlocker = CompletableDeferred<Unit>()
            val executed = Collections.synchronizedList(mutableListOf<Int>())
            val done = CompletableDeferred<Unit>()
            val runner = SerialOutboxRunner(scope, Dispatchers.IO)

            assertTrue(runner.submit {
                blockerStarted.complete(Unit)
                releaseBlocker.await()
            })
            withTimeout(5_000L) { blockerStarted.await() }

            val futures = (0 until total).map { id ->
                executor.submit {
                    assertTrue(gates[id].await(5, TimeUnit.SECONDS))
                    assertTrue(runner.submit {
                        executed += id
                        if (id == total - 1) done.complete(Unit)
                    })
                    gates[id + 1].countDown()
                }
            }
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
            releaseBlocker.complete(Unit)
            withTimeout(5_000L) { done.await() }
            assertEquals((0 until total).toList(), executed.toList())
        } finally {
            executor.shutdownNow()
            scope.cancel()
        }
    }

    @Test
    fun serialOutboxRunnerRestartsWhenSubmissionRacesEmptyQueueCompletion() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val pausedBeforeRelease = CountDownLatch(1)
            val allowRelease = CountDownLatch(1)
            val releaseHookOnce = AtomicBoolean(true)
            val firstDone = CompletableDeferred<Unit>()
            val secondDone = CompletableDeferred<Unit>()
            val events = Collections.synchronizedList(mutableListOf<String>())
            val runner = SerialOutboxRunner(
                scope = scope,
                dispatcher = Dispatchers.Default,
                beforeWorkerRelease = {
                    if (releaseHookOnce.compareAndSet(true, false)) {
                        pausedBeforeRelease.countDown()
                        assertTrue(allowRelease.await(5, TimeUnit.SECONDS))
                    }
                }
            )

            assertTrue(runner.submit {
                events += "first"
                firstDone.complete(Unit)
            })
            withTimeout(5_000L) { firstDone.await() }
            assertTrue(pausedBeforeRelease.await(5, TimeUnit.SECONDS))

            // Worker1 saw an empty queue and is about to release reservation.
            val worker1 = runner.currentWorker()
            assertTrue(runner.submit {
                events += "second"
                secondDone.complete(Unit)
            })
            assertSame(worker1, runner.currentWorker())
            allowRelease.countDown()
            withTimeout(5_000L) { secondDone.await() }
            assertEquals(listOf("first", "second"), events.toList())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun serialOutboxRunnerReleasesReservationIfLazyWorkerCancelledBeforeStart() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val cancelFirst = AtomicBoolean(true)
            val executed = Collections.synchronizedList(mutableListOf<String>())
            val done = CompletableDeferred<Unit>()
            val runner = SerialOutboxRunner(
                scope = scope,
                dispatcher = Dispatchers.Default,
                beforeWorkerStart = { job ->
                    if (cancelFirst.compareAndSet(true, false)) job.cancel()
                }
            )
            assertTrue(runner.submit {
                executed += "first"
            })
            assertTrue(runner.submit {
                executed += "second"
                done.complete(Unit)
            })
            withTimeout(5_000L) { done.await() }
            assertEquals(listOf("first", "second"), executed.toList())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun handleMediaSendFailureReChecksOwnershipAfterDeleteAndRethrowsCancellation() = runBlocking {
        // 1. Account already switched before failure handling: neither delete nor failure callbacks run.
        val liveUser = AtomicReference("acct-b")
        val events = mutableListOf<String>()
        OutboxOwnerGuard.handleMediaSendFailure(
            ownerId = "acct-a",
            currentUserId = { liveUser.get() },
            viewOnce = true,
            transient = false,
            hasOutbox = true,
            deleteOrphan = { events += "delete" },
            onMarkFailed = { events += "markFailed" },
            onFailAndDequeue = { events += "failAndDequeue" }
        )
        assertTrue(events.isEmpty())

        // 2. Account switches while suspending deleteOrphan() is in flight: markFailed must NOT run.
        liveUser.set("acct-a")
        OutboxOwnerGuard.handleMediaSendFailure(
            ownerId = "acct-a",
            currentUserId = { liveUser.get() },
            viewOnce = true,
            transient = false,
            hasOutbox = true,
            deleteOrphan = {
                events += "delete-start"
                liveUser.set("acct-b")
            },
            onMarkFailed = { events += "markFailed" },
            onFailAndDequeue = { events += "failAndDequeue" }
        )
        assertEquals(listOf("delete-start"), events)

        // 3. CancellationException during deleteOrphan() is rethrown and never invokes failure callbacks.
        events.clear()
        liveUser.set("acct-a")
        var caughtCancellation = false
        try {
            OutboxOwnerGuard.handleMediaSendFailure(
                ownerId = "acct-a",
                currentUserId = { liveUser.get() },
                viewOnce = true,
                transient = false,
                hasOutbox = true,
                deleteOrphan = { throw CancellationException("cancelled during orphan delete") },
                onMarkFailed = { events += "markFailed" },
                onFailAndDequeue = { events += "failAndDequeue" }
            )
        } catch (_: CancellationException) {
            caughtCancellation = true
        }
        assertTrue(caughtCancellation)
        assertTrue(events.isEmpty())

        // 4. Non-cancellation exception during deleteOrphan() is absorbed and still calls markFailed.
        events.clear()
        OutboxOwnerGuard.handleMediaSendFailure(
            ownerId = "acct-a",
            currentUserId = { liveUser.get() },
            viewOnce = true,
            transient = false,
            hasOutbox = true,
            deleteOrphan = {
                events += "delete-throws"
                throw RuntimeException("network error")
            },
            onMarkFailed = { events += "markFailed" },
            onFailAndDequeue = { events += "failAndDequeue" }
        )
        assertEquals(listOf("delete-throws", "markFailed"), events)

        // 5. Same-owner transient error with durable outbox (non-view-once) stays queued silently.
        events.clear()
        OutboxOwnerGuard.handleMediaSendFailure(
            ownerId = "acct-a",
            currentUserId = { liveUser.get() },
            viewOnce = false,
            transient = true,
            hasOutbox = true,
            deleteOrphan = { events += "delete" },
            onMarkFailed = { events += "markFailed" },
            onFailAndDequeue = { events += "failAndDequeue" }
        )
        assertTrue(events.isEmpty())

        // 6. Same-owner permanent refusal (non-view-once) skips deleteOrphan and calls failAndDequeue.
        events.clear()
        OutboxOwnerGuard.handleMediaSendFailure(
            ownerId = "acct-a",
            currentUserId = { liveUser.get() },
            viewOnce = false,
            transient = false,
            hasOutbox = true,
            deleteOrphan = { events += "delete" },
            onMarkFailed = { events += "markFailed" },
            onFailAndDequeue = { events += "failAndDequeue" }
        )
        assertEquals(listOf("failAndDequeue"), events)
    }

    @Test
    fun ownKeysVerdictUsesIdentityPublicKeyAndSanitizesDiagnostics() {
        val missingNull = com.nchat.app.network.ownKeysVerdictFromStatus(
            com.nchat.app.network.KeyStatusDto(remaining = 10, identityPublicKey = null)
        )
        assertTrue(missingNull.missingOnServer)
        assertEquals("THIS PHONE HAS NO KEYS ON THE SERVER", missingNull.text)

        val missingBlank = com.nchat.app.network.ownKeysVerdictFromStatus(
            com.nchat.app.network.KeyStatusDto(remaining = 0, identityPublicKey = "   ")
        )
        assertTrue(missingBlank.missingOnServer)

        val registered = com.nchat.app.network.ownKeysVerdictFromStatus(
            com.nchat.app.network.KeyStatusDto(remaining = 25, identityPublicKey = "pk-abc")
        )
        assertFalse(registered.missingOnServer)
        assertEquals("this phone's keys are registered", registered.text)

        assertTrue(com.nchat.app.network.ownKeysVerdictFromError(ApiException(404, "not found")).missingOnServer)
        assertTrue(com.nchat.app.network.ownKeysVerdictFromError(ApiException(501, "not set up")).missingOnServer)
        val serverErr = com.nchat.app.network.ownKeysVerdictFromError(ApiException(500, "boom"))
        assertFalse(serverErr.missingOnServer)
        assertEquals("key status check failed (HTTP 500)", serverErr.text)
        val netErr = com.nchat.app.network.ownKeysVerdictFromError(java.io.IOException("offline"))
        assertFalse(netErr.missingOnServer)
        assertEquals("key status check unreachable", netErr.text)

        assertTrue(com.nchat.app.network.isOwnKeysVerdictFresh(1_000L, 1_000L, 60_000L))
        assertTrue(com.nchat.app.network.isOwnKeysVerdictFresh(1_000L, 60_999L, 60_000L))
        assertFalse(com.nchat.app.network.isOwnKeysVerdictFresh(1_000L, 61_000L, 60_000L))
        assertFalse(com.nchat.app.network.isOwnKeysVerdictFresh(2_000L, 1_000L, 60_000L))

        val noisy = "  line1\n\tline2   " + "x".repeat(120)
        val clean = com.nchat.app.network.sanitizeStatusDiagnostic(noisy, 80)
        assertEquals(80, clean.length)
        assertTrue(clean.startsWith("line1 line2 "))
    }

    @Test
    fun shouldStartKeySyncDeduplicatesInFlightAndAppliesConfirmAndFailureCooldowns() {
        val confirmWindow = 6L * 60L * 60L * 1000L
        val failureCooldown = 30_000L

        assertFalse(
            com.nchat.app.data.shouldStartKeySync(
                signedIn = false, force = true, inFlight = false,
                nowMs = 1_000L, confirmedAtMs = 0L, failedAtMs = 0L,
                confirmIntervalMs = confirmWindow, failureCooldownMs = failureCooldown
            )
        )
        assertFalse(
            com.nchat.app.data.shouldStartKeySync(
                signedIn = true, force = true, inFlight = true,
                nowMs = 1_000L, confirmedAtMs = 0L, failedAtMs = 0L,
                confirmIntervalMs = confirmWindow, failureCooldownMs = failureCooldown
            )
        )
        assertFalse(
            com.nchat.app.data.shouldStartKeySync(
                signedIn = true, force = false, inFlight = false,
                nowMs = 10_000L, confirmedAtMs = 5_000L, failedAtMs = 0L,
                confirmIntervalMs = confirmWindow, failureCooldownMs = failureCooldown
            )
        )
        assertFalse(
            com.nchat.app.data.shouldStartKeySync(
                signedIn = true, force = false, inFlight = false,
                nowMs = 20_000L, confirmedAtMs = 0L, failedAtMs = 1_000L,
                confirmIntervalMs = confirmWindow, failureCooldownMs = failureCooldown
            )
        )
        assertTrue(
            com.nchat.app.data.shouldStartKeySync(
                signedIn = true, force = false, inFlight = false,
                nowMs = 31_000L, confirmedAtMs = 0L, failedAtMs = 1_000L,
                confirmIntervalMs = confirmWindow, failureCooldownMs = failureCooldown
            )
        )
        assertTrue(
            com.nchat.app.data.shouldStartKeySync(
                signedIn = true, force = true, inFlight = false,
                nowMs = 10_000L, confirmedAtMs = 5_000L, failedAtMs = 9_000L,
                confirmIntervalMs = confirmWindow, failureCooldownMs = failureCooldown
            )
        )
    }
}
