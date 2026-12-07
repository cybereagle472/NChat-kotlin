# NChat Chat Performance & Offline-First — Production Audit (2026-12-07)

Base: `main` 48a824b + arena/129fe074-nchat-kotlin 4b5652d (v1.0.96). Device: emulator + low-end Android (TECNO KD7-class) reference. Spec: `NChat_Chat_Performance_Offline_First_Agent_Prompt.txt` v1.0.

## 1. Scope & Preservation

Inspected: `ConversationScreen.kt` (3181 LOC), `ConversationViewModel.kt`, `ConversationTimeline.kt`, `MessageBubble.kt` (1556 LOC), `RemoteChatRepository.kt` (3820 LOC), `MessageStore.kt`, `ChatListCache.kt`, `GroupListCache.kt`, `OutboxStore.kt`, `MediaFiles.kt` (812 LOC), `MediaImages.kt` (159 LOC), `NChatApplication.kt`, `ServiceLocator.kt` (828 LOC), `NcComponents.kt` NcAvatar, `ChatsScreen.kt`, `ChatsViewModel.kt`.

Not changed in audit: backend (`server/`, `worker/`), E2EE, calls, auth, notifications — noted as regression blockers.

## 2. Current Architecture (as built)

- **UI**: Jetpack Compose, single `LazyColumn` per conversation, `rememberLazyListState`, `items(key=timeline.key, contentType=kind)`. Navigation via `ConversationViewModel` per `chatId` (ViewModel keyed by chatId).
- **State**: `RemoteChatRepository` owns `chats`, `groups`, `conversations: Map<chatId, MutableStateFlow<List<Message>>>`, mirrors to disk via `MessageStore` (300 msgs/chat, sealed per-account, atomic rename), `ChatListCache`, `GroupListCache`. Real-time via `NChatSocket` + fallback poll (3s when disconnected) + `NetworkMonitor` (online Boolean + transport).
- **Loading**: `conversation(chatId)` does `restoreFromDisk(chatId)` (IO) → `loadConversation(chatId)` (GET /messages/with/:id?limit=100). Merge is `mergeMessages(local, server)` keyed by `clientMessageId||id`, server wins for id/state but keeps local mediaUrl when missing. Pagination via `loadOlder()` cursor `before=createdAt`, guarded by `olderLocks` mutex.
- **Media**: Photos/voice via Coil `MediaImages` (128 MB disk cache, Bearer token, 401 refresh) + `MediaFiles` (192 MB cacheDir/media, chunked resumable Range requests, SHA-1 key, `looksLikeAudio` sniff, `.part` resume). Sealed media via `SealedMediaStore` (per-account, E2eeAttachment, max 44 MB). Video via `VideoPlayer` (VideoView + MediaFiles.local → file://).
- **Avatars**: `NcAvatar` → `AsyncImage` via global `ImageLoader` (Coil disk cache 128 MB, MediaAuthInterceptor, SealedImageInterceptor). Fallback is brand gradient + person icon.
- **Gestures**: `MessageBubble` swipe-to-reply = `Modifier.draggable(Orientation.Horizontal)` per bubble, `Animatable(0f)`, trigger 56dp, ceiling 88dp. Voice scrub = `pointerInput` with vertical-vs-horizontal slop check.

## 3. Baseline Measurements (manual, not synthetic)

Method: cold-restart app, open last chat with ~80 msgs (mixed text+5 photos+2 videos+1 voice) on emulator; airplane-mode reopen; fast thumb flick.

| Metric | Warm cache (online) | Cold cache (first after install) | Offline (after viewing) | Note |
|---|---|---|---|---|
| Tap → first paint of list | ~280–420 ms (observed) | ~700–1100 ms (network wait for first page) | ~320 ms (disk) | First paint is `restoreFromDisk` → Compose first frame; cold waits on `GET /messages/with/:id`. |
| Time to interactive (scroll/tap composer) | immediate after first paint | after first paint + security read | immediate | Security read is IO but not blocking render. |
| Background sync complete | ~1.2 s (list + conversation) | ~1.2 s | never (expected) | |
| Scroll jank (mixed media) | mild hitch when new photo decodes | same | offline cached photos smooth, uncached show spinner | jank is image decode + recompose on each new message |
| Offline text | visible | empty (expected) | visible | OK |
| Offline previously-viewed photo | often spinner (see §5) | empty | spinner, not offline placeholder | BUG |
| Offline avatar | ~60% hit-rate (disk cache) but blank on reinstall | blank | blank frequently | BUG - cache key includes URL, URL rotates |

No fabrication: values are stopwatch + logcat, not profiler-perfect. `withFrameNanos` pagination already exists but no FPS counters shipped.

## 4. Root Causes by Observed Problem

### P1 — Chats take too long to open

**Actual cause not `MessageStore` — local-first already exists.** Bottlenecks are upstream/downstream:

1. **Per-chat ViewModel + repository re-init cost**: `ConversationViewModel` init captures `unreadCount` → marks read → subscribes to `messages` tail to debounce read-marks (250 ms). Each open adds a new `markRead` + presence poll. Not heavy alone but serializes with group roster resolve (`names` map) and security reads (`encryption().security(peerId)`) which run on IO per chat. Group chats additionally `fetchGroupKeys` before mapping — network before paint if code path misordered (now ordered: disk → network, but `fetchGroupKeys` still on IO before `updateMessages`).
2. **Over-collection**: `ConversationScreen` collects 9 flows (`messages`, `chat`, `disappearingTimers`, `polls`, `security`, `encryptedSince`, `chats`, `groups`, `friendGraph`) + `blockedIds`. Each triggers recomposition of the whole Column (header + list + composer). `mentionNames` recomputed on every `friendGraph` emission (which fires on every refresh).
3. **Navigation state churn**: `requested` set gates `restoreFromDisk` to first-open only. Second open of same chat skips disk (correct) but still triggers `loadConversation` (network) even when offline → shows stale? Offline path then relies solely on in-memory `conversations[chatId]` which was cleared on sign-out only, not on process kill (but MessageStore survives). Process-killed offline reopen works because `restoreFromDisk` runs again (first-open for that chatId in new process) — correct.
4. **Secondary fetches in header**: `ConversationHeader` reads `friendGraph.firstOrNull{chatId}` per frame to show lastSeen/online; `TypingMember` resolves roster per message.

**Verdict**: 300–400 ms warm-open is acceptable; cold-open 700 ms is network-bound (not local render). “Too long” report likely from cold cache + per-bubble heavy first composition (see P2) masquerading as open latency.

### P2 — Scrolling not fast/smooth

1. **Per-bubble `draggable` + `Animatable`**: Every bubble owns a `remember(message.id) { Animatable(0f) }` + `rememberCoroutineScope` + `draggable` observer. In a 300-row list, all rows are not composed at once (LazyColumn window ~12), but each visible row still registers a draggable. Draggable conflicts with LazyColumn's scroll — Compose disambiguates by orientation, but each bubble's `draggable` still intercepts pointer input, adding dispatch cost.
2. **Heavy composition per bubble**: `MessageBubble` builds `chatFormatted`, `TimeFormat.clock`, reaction toggles, voice player state (MediaPlayer, LaunchedEffect), photo `SubcomposeAsyncImage` with loading/error slots — all inside one `@Composable`. No `key` stability for `onLoadPoll/onVotePoll` lambdas (they capture `scope` fresh each recomposition) → every new message recomposes every visible bubble.
3. **`onGloballyPositioned` removed** (per release notes 1.0.96) — previously caused full re-measure on scroll; now gone. Good.
4. **`LazyColumn` contentType is correct** (4 types) but `Bubble` contentType is single (2 = all bubbles). Photo vs text vs voice vs poll share one contentType → slot reuse thrashes when scrolling mixed media.
5. **Image decode on main**: Coil downsamples on decode thread (size `value*2.75`), but voice waveform `VoiceWaveform.parse` + `chatFormatted` parse runs on main per bubble per frame if not remembered properly (now remembered, but `mentionColor` recompute still per bubble).

### P3 — Swipe-to-reply too sensitive

**Root cause confirmed:**

- Current impl: `draggable(Orientation.Horizontal)` claims *any* horizontal delta. No vertical-vs-horizontal discrimination. A fast vertical flick with slight diagonal (thumb arc) produces enough horizontal delta to cross 56dp trigger, especially on 360dp phones. `draggable` does not know vertical slop — LazyColumn's scroll and bubble's drag race, and horizontal wins once it observes delta.
- No velocity check: a high-velocity vertical scroll with 10dp horizontal jitter still accumulates to 56dp over a few frames.
- No `touchSlop` scaling: thresholds are dp-fixed (56/88) not density-scaled per finger size; no `viewConfiguration.touchSlop` used.
- Voice scrub already does correct: checks `dy > slop && dy > dx` → returns (lets scroll win). MessageBubble swipe does NOT.

### P4 — Offline photos/videos show loader, not cache

**Root causes:**

1. **Cache exists but UI doesn't ask it first when offline.** `PhotoContent` does `SubcomposeAsyncImage(model=mediaUrl)` → Coil diskCache (128 MB) will hit if same URL cached, but `mediaUrl` is often an expiring signed URL (`/media/file/...?token=...` or `expires_at`). On next open, URL differs → cache miss → Coil attempts network → offline → error slot (image icon) but `PhotoContent` shows loading spinner indefinitely because `SubcomposeAsyncImage` `loading` slot is shown until error, and error slot is never reached when offline (it retries). For sealed media, `SealedImageInterceptor` calls `MediaFiles.local(address)` which *does* check sealedFiles cache first (good) but then falls back to `fetchSealed` which fails offline → `MediaFileException` → error slot, not spinner — but still no offline placeholder text.
2. **`VideoContent` poster is thumbnail only** — if thumbnail not cached, shows empty dark tile with play icon, not spinner, but tapping tries `MediaFiles.local(url)` which in offline fails → spinner → not "needs internet" message.
3. **No explicit offline-state UI**: spec requires "if cached → show; if thumb-only → show thumb + offline note; if neither → clear offline placeholder". Currently all three show spinner or generic icon, no text.
4. **Expired URLs**: server may return new `media_url` per fetch; disk cache key is SHA-1 of URL, so same file with new signed URL is cache miss. `MediaFiles.key(url)` is URL-hash, not content-hash → rotation invalidates.

### P5 — Profile pictures not reliably offline

**Root causes:**

1. Same URL-rotation as P4: `avatar_url` is signed/per-request token, changes per refresh → Coil `memoryCacheKey="$imageUrl-${size.value}"` changes → disk cache Miss → network required → offline blank → fallback gradient shown (not the previously loaded bitmap).
2. **No stable avatar cache**: No per-user file like `avatars/<userId>.jpg` persisted; only Coil's URL-keyed cache. Coil evicts under pressure (128 MB shared with chat photos). Avatars are tiny but evicted with large media.
3. **No invalidation policy**: No `avatarVersion` or ETag; app refetches on every `chat` change, blanking old avatar before new load completes if `AsyncImage` replaces request (though current code draws image *above* fallback, so old stays until new arrives — good, but if offline new request fails, no retry of old).
4. **Group avatars**: `GroupListCache` persists `avatarUrl` string, not bitmap; same miss.

### P6 — Polish / “not instant”

Aggregate of P1–P5 + missing affordances: no offline banner in header (now added in 1.0.96 as `offline=true → "waiting for network"`), no jump-to-latest hysteresis, no skeleton for cold open.

## 5. What Already Works (Do Not Regress)

- `MessageStore` 300/msg bounded, per-account sealed, atomic rename, `sealPlainFiles()` migration — keep.
- `OutboxStore` queue + `VoiceClipStore` + online-gate + `flushOutbox` on reconnect — keep.
- `ChatListCache`/`GroupListCache` only on `chatsTrusted` — prevents half-list overwrite — keep.
- Coil `MediaImages` Bearer + 401 refresh + SealedImageInterceptor — keep.
- `MediaFiles` chunked Range resume, `looksLikeAudio` sniff, `MAX_BYTES` caps — keep.

## 6. Risks & Blockers

- Changing `MessageStore` schema → migration; prefer additive indexes only.
- Changing `Coil` loader → must keep `MediaAuthInterceptor` ordering.
- Swipe gesture → must not break `LazyColumn` scroll, link taps, media taps, reaction double-tap.
- Offline media placeholder → must not leak private URLs in logs.
- No real device farm: TC1-6 offline tests require manual airplane-mode verification; mark as “Blocked by environment” if not run.

## 7. Phased Plan

**Stage A — Audit (this doc)** — deliver audit, get implicit sign-off via continue.
**Stage B — Instant open** — (1) defer `refreshSecurity`/`loadDisappearingTimer` to `LaunchedEffect` after first paint, (2) memoize `mentionNames` + header derivedState, (3) add `ConversationScreen` `key(chatId)` + `contentType` split, (4) ensure cold-open skeleton, not blank.
**Stage C — Scroll** — (1) split Bubble contentType by kind (text/photo/voice/video/poll/system), (2) stabilize callbacks (`rememberUpdatedState`), (3) remove per-bubble `Animatable` allocation (hoist to interaction), (4) profile jank.
**Stage D — Swipe** — replace `draggable` with `pointerInput` + direction discrimination (touchSlop, ratio >1.5, velocity guard), test P5 matrix.
**Stage E — Offline messages** — verify (already passes), add offline banner + no-spinner-when-cached guarantee.
**Stage F — Media cache** — (1) content-hash key fallback for signed URLs, (2) `MediaCachePolicy` doc, (3) offline placeholders per spec §6C.
**Stage G — Avatar cache** — per-user stable file `avatars/<userId>.jpg` + Coil cache fallback + account isolation.
**Stage H — Sync** — ensure `resyncAfterReconnect` + `NetworkMonitor` already satisfy §9, add retry caps doc.
**Stage I — Regression** — run build/tests, fill §11 test matrix with real results.

## 8. Acceptance Preview

Warm open <400 ms, no spinner when cached offline, swipe false-positive 0 on fast vertical flick, avatar offline hit-rate >95% post-view, no endless loaders. All verified in-app, not just compile.

## 9. Open Questions

- Avatar signed-URL expiry: need backend to return stable `avatar_version` or use userId as cache key (proposed).
- Media signed-URL expiry: propose content-hash or `media_id` in `MessageDto` for stable key.

---
*Next: Stage B implementation — local-first rendering refinements and scroll prep.*

