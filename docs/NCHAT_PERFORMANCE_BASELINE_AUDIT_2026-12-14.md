# NChat performance baseline audit — 2026-12-14

## 1. Executive summary

This is a **source-inspection audit and test baseline, not a completed device-performance baseline**. No application, backend, build, dependency, schema, security, or release code was changed. The owner approved prompt corrections and the audit; specific optimization tasks still require approval.

Three source-confirmed excess-work candidates deserve measurement: repeated startup initialization, repeated whole-file media-index work, and serialized Status refresh requests. Their phone impact is **unmeasured**. No P0 incident or proven P1 latency regression was reproduced. A complete performance sign-off requires physical-device measurements and deeper coverage of the subsystems listed in section 18.

## 2. Verified project state

- Repository: cybereagle472/NChat-kotlin; branch: `arena/49b46962-nchat-kotlin`; source HEAD: `09ede0e678f74ca280b78ab472e6cab4e11e6700`.
- Initial tree clean; deliverables modify the performance prompt and add this report only.
- App version: 1.0.116 (124), matching `version.json` and `app/build.gradle`.
- SDK: min 24, target/compile 34; AGP 8.2.0, Kotlin 1.9.22, Compose version variable 1.6.0 and actual Compose compiler extension 1.5.8.
- Compose UI; manual ServiceLocator composition root; file-based persistence. `MediaMetadataDatabase` is sealed JSON, not a Room database.
- Production backend is `worker/`, Cloudflare Worker/D1/R2/RealtimeRoom. `server/` is not deployed and was not audited.
- Standing constraints: $0 out-of-pocket, preserve encryption/account separation, no live-account commands, no deployment/push/version changes.

## 3. Actual architecture map

- Startup: `NChatApplication.onCreate` → diagnostics/media directories → `ServiceLocator.init` → media installation, work scheduling, recovery, notifications/network/key watchers. `MainActivity.onCreate` calls `ServiceLocator.init` again before `setContent`.
- Conversation: `ConversationViewModel.messages` → `ChatRepository.conversation` → `RemoteChatRepository.conversation` → disk restore on IO → server load → merged StateFlow → Compose timeline/LazyColumn. Mirror writes are debounced and dispatched to IO.
- Local messages: `MessageStore` → `LocalFiles`/LocalSeal → per-account/per-chat sealed JSON; save sorts and retains newest 300 messages.
- Media: `OfflineMediaResolver` → `NChatMediaStore`/`MediaMetadataDatabase` → permanent files, legacy cache, thumbnails. Media index lookups synchronously load and decode the account index.
- Status: `HomeScreen` resume/tab/reconnect triggers → `StatusRepository.refresh` → mutex → cached render and sequential HTTP operations, cursor paging, key handling → StateFlow/viewer. Viewer uses Media3; `SealedVideoSource` provides encrypted range playback.
- Realtime: `NChatSocket` uses network availability, token renewal, reconnect backoff, and WebSocket events. Worker `RealtimeRoom` uses `state.acceptWebSocket` (hibernation).

This traces selected critical paths, not every product subsystem.

## 4. Test environment

Linux repository sandbox, no available `adb` or system Java on PATH at initial inspection. The existing JVM harness provisions its own toolchain. No connected Android phone/emulator, Android frame traces, profiler captures, or production observability were available. No production traffic or competitor accounts were used.

## 5. Baseline results

Executed `bash tools/jvm-tests.sh`: **482 tests, 0 failures**, exit 0. This is the curated JVM harness, with its stand-ins and selected source list, not a full Android build, instrumented suite, or speed benchmark. Log retained in this sandbox at `/tmp/nchat-performance-jvm.log` (temporary, not a deliverable).

No startup/chat-open medians, p90/p95, frame-jank rates, PSS, battery drain, or measured request counts are available. Historical timings in `CHAT_PERFORMANCE_FINAL_REPORT.md` are not adopted as current evidence. No before/after improvement is claimed.

Required next baseline: release-equivalent build, same phone/account/data/network/thermal state, at least 20 repetitions per startup/chat-open case with raw samples and declared percentile method; mixed-media scroll traces; memory before/peak/after; API counts by trigger. Use anonymized local fixtures, never exported private conversations. The owner needs only phone-friendly testing steps, not terminal commands.

## 6. UI and rendering audit

`ConversationScreen.kt:775-801` uses LazyColumn with stable item keys and distinct content types for separators, locked rows, and message kinds. This previously delivered optimization remains present. It does not prove minimal recomposition or smooth frames: compiler stability output, recomposition counts, and frame traces were not collected. No broad Compose rewrite is justified.

## 7. Chat and scroll audit

`RemoteChatRepository.kt:699-778` restores cached messages before starting network load on first request, merges socket/local rows, and writes changed snapshots with a delay and IO dispatcher. `MessageStore.kt` bounds saved conversations to 300 messages and uses sealed atomic replacement. These are existing protections, not new fixes. The cache cap is not approval to truncate history or change pagination behavior.

`MessageBubble.kt:206-241` retains the swipe intent/slop guard; stable media keys remain at photo/video paths near lines 865 and 946. Full gesture, offline avatar, long-history and media-heavy device regression testing remains outstanding. Prior reports must be consulted without treating all historical findings as still open.

## 8. Database and coroutine audit

Client message persistence is not Room. Do not propose indexes/WAL or migrate storage without evidence and separate approval. Message restoration/persistence explicitly use IO. Media index methods use a synchronous lock around whole-file decode and writes; see F2. ServiceLocator app scope uses SupervisorJob + Default; startup recovery therefore does blocking disk/hash work on Default rather than IO. Contention/dispatcher impact needs tracing, not arbitrary dispatcher substitutions.

Cancellation, job ownership, logout races, and all Flow collectors were not exhaustively audited. The harness result is not proof of those properties.

## 9. Network and realtime audit

Socket source parks offline in a 2-second timed wait without attempting a handshake, waits while signed out, renews tokens, and reconnects with delays 0/250/500/1000/2000 ms then 8 seconds. These are configured delays, not observed delivery latency. No recommendation is made to weaken authentication or replace transport.

Status refresh has multiple triggers and a mutex but no visible request coalescing at entry; see F3. Source-level minimum for one successful refresh is four HTTP calls: own statuses, at least one feed page, muted feed, muted authors; keys and other work may add calls. Feed is capped at 40 pages and rejects incomplete capped snapshots. No live request volume or D1 cost was measured. Worker hibernation remains present; no backend edits are proposed.

## 10. Media audit

MediaMetadataDatabase repeatedly reads/unseals/parses the whole account index for lookups and reloads/rewrites it for state mutations. Recovery walks media files and hashes records with integrity hashes; repeated per-record state updates can amplify index work. See F2. Do not remove integrity verification or account sealing for speed.

Status progressive playback source and player `prepare()` exist. Time-to-first-frame, cache hit rates, range correctness under weak networks, peak bitmap/native memory, voice/document behavior, and eviction under storage pressure need dedicated tests. Existing streaming/security tests passing is not device playback evidence.

## 11. Startup, memory, and battery audit

Startup synchronously performs diagnostics, filesystem organization, ServiceLocator initialization, and temporary-media cleanup. The Activity initializes the locator again. Some child components are guarded (for example ChatSounds.ensure); the entire initializer is not guarded. Recovery is asynchronously launched on each init for a signed-in owner. See F1.

No heap dump, leak proof, ANR trace, wakelock trace, or battery measurement was collected. BackgroundSyncService and calls need a separate lifecycle/resource pass before any idle-battery conclusion.

## 12. Low-end device assessment

TECNO KD7/Android 10/4 GB remains the documented target, not a device tested here. Disk parsing, filesystem scans and hashing are plausible pressure points on slower storage. Their magnitude is unknown. Verify cold/warm startup, mixed-media scroll, Status first frame, offline restore and call interruption on this phone before release approval. Also test a recent Android version; targetSdk 34 does not prove future-OS compatibility.

## 13. Prioritized bottlenecks

Priorities below are **provisional investigation priorities**, not measured severity. All three are source-confirmed work patterns; none is profiler-confirmed or device-reproduced.

### F1 — repeated startup initialization
1. ID: F1.
2. Priority: P2 candidate; promote only with latency/resource evidence.
3. Journey: cold startup and Activity recreation.
4. Paths: `app/src/main/java/com/nchat/app/NChatApplication.kt`, `MainActivity.kt`, `data/ServiceLocator.kt`.
5. Functions: both onCreate methods; ServiceLocator.init.
6. References: MainActivity:44; ServiceLocator:114-174; application onCreate/init call verified by inspection.
7. Evidence: both startup entry points call init; init enqueues work and launches signed-in recovery without a whole-init guard.
8. Root cause: process setup and repeatable Activity setup share one initializer.
9. Impact: unmeasured risk of repeated filesystem scans/hash work and startup contention. Not every child repeats all work.
10. Proposal: first count calls/tasks; then separate guarded process initialization from any necessary refresh behavior.
11. Expected benefit: fewer duplicate recovery passes, not a promised millisecond reduction.
12. Risk: breaking login/recreation, notification channels, network or key watchers if a blanket early-return is used.
13. Tests: cold/warm/recreated Activity, sign-in/out/switch, concurrent initialization, one process recovery schedule, channels and realtime recovery; compare startup traces.
14. Rollback: revert only the initialization patch; no persisted format changes.

### F2 — whole-index work amplified by recovery
1. ID: F2.
2. Priority: P2 candidate; device impact unknown.
3. Journey: media lookup and startup recovery with a large library.
4. Paths: `app/src/main/java/com/nchat/app/data/media/{MediaMetadataDatabase,MediaRecoveryManager,OfflineMediaResolver,NChatMediaStore}.kt`.
5. Functions: load/findByMessageId/findByRemoteUrl/updateState, reconcile, resolve.
6. References: MediaMetadataDatabase:30-75,102-107; complete recovery/resolver functions inspected.
7. Evidence: each lookup reloads the sealed JSON; updateState reloads/rewrites it; reconcile can call updateState once per affected record. Resolver chains multiple index queries.
8. Root cause: file-backed operations expose per-row APIs without a shared snapshot/batch update path.
9. Impact: unmeasured; with N records and M affected rows, repeated index work can scale with M×N, plus media bytes hashed. Does not establish main-thread blocking at every caller.
10. Proposal: benchmark index operation counts and time; prefer one recovery snapshot and atomic batch commit. Consider scoped indexing only if separately justified.
11. Expected benefit: fewer decodes/writes, bounded recovery amplification.
12. Risk: lost concurrent updates, stale records, account leakage, weakened integrity checks.
13. Tests: missing/corrupt files, concurrent insert/delete/recovery, interrupted write, logout/account switch; 0/300/1,000/10,000 synthetic records outside Git; count decode/write operations and compare timings.
14. Rollback: retain current sealed format and revert batch logic, no database migration.

### F3 — Status refresh serialization without coalescing
1. ID: F3.
2. Priority: P2 candidate; backlog/user impact unmeasured.
3. Journey: resume/reconnect/Status-tab entry and continued viewing.
4. Paths: `app/src/main/java/com/nchat/app/ui/HomeScreen.kt`, `data/repository/StatusRepository.kt`.
5. Functions: HomeScreen effects, RemoteStatusRepository.refresh.
6. References: HomeScreen:172-209; StatusRepository:299 onward, request sequence:350-398.
7. Evidence: several triggers each call refresh; each launches a coroutine which waits on statusRefreshMutex; no entry-level coalescing is visible.
8. Root cause: mutual exclusion prevents overlap but does not deduplicate waiting requests.
9. Impact: unmeasured risk of redundant full refreshes, delay and extra free-tier usage. Configured poll interval is 20 seconds; no claim of observed production traffic.
10. Proposal: measure calls per trigger burst, then coalesce refresh demand with a single-flight/trailing refresh policy that cannot lose authoritative invalidation.
11. Expected benefit: fewer duplicate refreshes and bounded queued work.
12. Risk: missing fresh/deleted statuses, losing mutations or account isolation, broken error recovery.
13. Tests: simultaneous resume/tab/reconnect, refresh during active mutation, switch account, cancellation/failure/retry, pagination and deletion; count HTTP calls before/after.
14. Rollback: revert only refresh coordination; preserve APIs and cache format.

## 14. WhatsApp experience gap

WhatsApp is the owner's perceived-responsiveness target, not a measured comparator. No current competitor behavior was independently verified and no parity ranking or private-architecture claim is made. Measure equivalent visible journeys on equivalent conditions before claiming a gap or parity. Existing comments about competitors are not benchmark evidence.

## 15. Recommended roadmap

- A: establish real-device baseline and trace F1-F3; no product changes. Gate: raw samples, environment, request/task counts and traces available. Rollback: remove temporary local tracing.
- B/F: if confirmed, address F1 alone in startup files. Gate: single intended recovery schedule, preserved lifecycle/security behavior, lower duplicate work and no startup regression.
- C/D: if confirmed, address F2 alone in media-index/recovery files with one atomic batch and unchanged format. Gate: fewer decode/write operations and passing concurrency/account/integrity tests.
- E: if confirmed, address F3 alone in Status refresh coordination. Gate: bounded burst requests, fresh authoritative final state, no missed invalidations, lower request count.
- G/H: repeat the same phone workloads and full relevant Android/Worker regression checks; owner reviews results before any release.

No new library, Room migration, schema change, Worker deployment, paid tool or dependency upgrade is currently justified. These proposals add no new hosted service and target local work/request reduction; actual free-tier headroom is unknown. Any later backend proposal needs explicit D1/Worker/R2/DO/Actions usage estimates first. Do not trigger costly CI solely for this documentation change.

## 16. Owner decisions required

Only two immediate questions are needed: which visible experience is slowest right now, and is the TECNO KD7 still available for simple before/after phone checks? Hardware profiler captures are not a prerequisite the phone-only owner must somehow provide.

Existing instructions already settle the $0 budget, current branch, unchanged contracts and separate release approval; do not ask the owner to repeat them.

## 17. Implementation approval checklist

Not yet approved:
- [ ] Measurement/instrumentation plan (existing tools first; any committed infrastructure requires approval).
- [ ] F1 targeted initialization correction after baseline confirmation.
- [ ] F2 targeted recovery/index batching after baseline confirmation.
- [ ] F3 targeted refresh coalescing after baseline confirmation.

Approval is per task, not a blanket authorization. Push, merge, deploy, publish, version changes, dependencies and migrations remain separately gated. No app optimization has been implemented in this audit.

## 18. Unverified items

The audit is not comprehensive device validation. Outstanding: all 18 journey timings and percentiles; Compose stability/recomposition and frame traces; full navigation and admin startup paths; contacts/avatar eviction; search/history pagination; group/receipt bursts; full notification/background-service lifecycle; audio/video calling/native resources; accessibility regression; full build/lint/instrumentation; Worker tests/typecheck and query plans; production D1 schema/index state and costs; low-memory/storage, battery/thermal and slow-network traces; independent competitor verification.

No production access, fabricated measurements, new performance baseline infrastructure, or security/behavior changes were used to fill these gaps. STOP here for owner choices and specific task approval.
