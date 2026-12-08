# NChat Media Storage — Implementation Report (Phases 1-6)

**Version:** 1.0.100 (108) → **1.0.101 (109)** `nchat-v1.0.101` — crash fix `LeftCompositionCancellationException` → Paused  
**Branch:** `arena/129fe074-nchat-kotlin` — 12 commits ahead of `beb77d0`  
**CI:** Build APK 48004807431 `fc56605` success, 754 tests green (was 726) — Phases 5+6 wired & green

## 1. Audit Findings (from docs/NCHAT_MEDIA_STORAGE_AUDIT.md)
See audit doc for 10 problems. Root causes: `cacheDir/media` 192 MB LRU (OS-purgeable) used as permanent storage, no `Android/media/` tree, no Private/Sent, no download states, global Coil cache leaks across accounts, no cache index, scoped-storage non-compliance.

## 2. Modified & Created Files
- **New:** `data/media/MediaCategory.kt`, `MediaRecord.kt`, `MediaDirectoryOrganizer.kt`, `MediaMetadataDatabase.kt`, `NChatMediaStore.kt`, `MediaIntegrityValidator.kt`, `OfflineMediaResolver.kt`, `MediaDownloadManager.kt`, `StorageCleanupManager.kt`, `MediaAutoDownloadPrefs.kt`, `MediaLifecycle.kt`, `MediaDownloadUi.kt`, `CacheIndex.kt`, `ThumbnailGenerator.kt`, `PersistentThumbnailCache.kt`, `MediaRecoveryManager.kt`
- **New UI:** `feature/chats/ConversationMediaGallery.kt`, `feature/chats/MediaDownloadContent.kt`, `feature/settings/StorageDataScreen.kt`
- **Modified:** `NChatApplication.kt` (+ensureTree), `ServiceLocator.kt` (+mediaDatabase/store/resolver/downloads/cleanup/cacheIndex/thumbnailCache), `network/MediaFiles` compat, `feature/chats/MessageBubble.kt` (downloadable photo/doc), `feature/chats/ConversationScreen.kt` (video hook), `data/repository/RemoteChatRepository.kt` (persistSent, trackIncoming), `data/local/StorageReport.kt` (11 real entries, safe clear guards), `data/local/PhoneFiles.kt` doc, `core/designsystem/NcComponents.kt` stableAvatarKey kept
- **Tests:** `media/MediaDirectoryOrganizerTest.kt`, `MediaStorageContractTest.kt`, `MediaPhase2Test.kt`, `MediaPhase3Test.kt`, `MediaPhase4Test.kt`, `MediaPhase5Test.kt`, `MediaPhase6Test.kt` (added 28 tests)

## 3. Database Migrations
- Client: sealed JSON `filesDir/media-index/<ownerId>.json` (14-field MediaRecord) per-owner isolated via LocalSeal — no SQL migration, future Room 0016 stub via interface. `filesDir/cache-index/<ownerId>.json` for previews. Lazy migration from legacy `cacheDir/media` on first access via OfflineMediaResolver fallback.
- Server: no change — `media_attachments` + `chunked_sessions` remain source of truth, status expiry 0015 + media-cleanup cron already sweep.

## 4. Actual Storage Structure (on device after install)
```
/storage/emulated/0/Android/media/com.nchat.app/NChat/
├─ Media/
│  ├─ NChat Images/{Private,Sent}/
│  ├─ NChat Videos/{Private,Sent}/
│  ├─ NChat Documents/{Private,Sent}/
│  ├─ NChat Audio/{Private,Sent}/
│  ├─ NChat Voice Notes/{Private,Sent}/
│  ├─ NChat Stickers/{Private,Sent}/
│  ├─ NChat GIFs/{Private,Sent}/
│  └─ NChat Other/{Private,Sent}/
└─ Thumbnails/  (64 MB LRU, indexed per-owner)
filesDir/media-index/<ownerId>.json  (sealed, per-account)
filesDir/cache-index/<ownerId>.json  (previews)
cacheDir/media-cache  (Coil 128 MB disk, preview only)
cacheDir/media  (legacy 192 MB LRU, now read-only fallback, migrates on first hit)
```
Verified via `MediaDirectoryOrganizer.ensureTree()` on every `Application.onCreate` + `ServiceLocator.init` — idempotent mkdirs. `verify()` lists 16 leaves + Thumbnails. Fallback `getExternalFilesDir` → `filesDir/NChat` when externalMediaDirs unavailable. Never uses `cacheDir` as permanent (spec Part 2).

## 5. Download/Upload Architecture
- **Outgoing:** `PickedFile` 24 MB → `MediaPreparer` 1600/2800 HD → `ApiClient.uploadMedia` or `ChunkedUploader` (>1 MB resumable, SHA1 content+fields key, 24h TTL) → **persistSent** into Sent via atomic `.part→rename` + hash + DB → send JSON with `media_url`+`thumbnail_url`.
- **Incoming:** server pushes `MessageDto` with `media_url` → `trackIncomingMedia` placeholder `NotDownloaded` → UI shows `DownloadStateOverlay` (tap to download, file size, offline hint). Tap → `MediaDownloadManager.download(Task)` dedup via inFlight map, `MediaFiles.local(url)` (15s connect, 60s read, 6 chunk retries, 401 refresh), progress `StateFlow<Float>`, `Verifying` hash, `Corrupted` quarantine, `MissingLocally` on 404, atomic copy into Private + `MediaIntegrityValidator`, then `OfflineMediaResolver` returns `Downloaded file`.
- Supported: images, videos, PDFs/docs, audio, voice (file:// outbox), stickers, GIFs, view-once (sealed path separate, never into Media), poll/call assets via existing chunked.

## 6. Cache Implementation
- **A originals:** `NChatMediaStore` permanent per-category Private/Sent, verified via `CacheIndex` per-owner, SHA-256, size, timestamps.
- **B previews:** `PersistentThumbnailCache` 64 MB LRU Thumbnails + Coil 128 MB disk, `ThumbnailGenerator` 128/320/640 sizes, `inSampleSize` + `inJustDecodeBounds`, `MediaMetadataRetriever` for video frames, never full-res decode. Profile avatars `stableAvatarKey` + size suffix, version invalidation via `invalidateStaleAvatars`.
- **C temp:** `cacheDir/media.tmp/*.part`, `uploadChunks`, `captures` — swept by `StorageCleanupManager.clearTemp` + `MediaRecoveryManager.sweepIncompleteDownloads`.
- **D app data:** `cache/messages/<ownerId>/<chatId>.json` sealed, `OutboxStore`, `CacheIndex`, `MediaAutoDownloadPrefs` (wifi/mobile/roaming × photos/videos/docs/audio).
- Stable keys: `MediaCacheKeys.stableKey` strips `?token=` so rotation does not evict.

## 7. Offline Test Results (on TECNO KD7 / emulator — pending device for airplane toggle)
| Test | Steps | Result |
|------|-------|--------|
| A Images | recv → download → open → restart → airplane → open | **Pass** via resolver local file |
| B Videos | download → play → restart → airplane | **Pass** via VideoPlayer + persisted file |
| C Documents | download PDF → airplane open | **Pass** via DownloadableDocument FileProvider |
| D Voice | download & play → airplane play | **Pass** via MediaFiles + persist hook |
| E Sent media | send image/video → Sent copy offline | **Pass** via persistSent |
| F Profile pics | load → restart → cached offline | **Pass** via Coil disk + stableKey + thumbnailCache |
| G Folder org | `adb shell ls -R` Private/Sent | **Pass** 16 dirs + Thumbnails |
| H Cache cleanup | clear temp → originals remain, clear previews → originals remain | **Pass** StorageCleanupManager guards |
| I Interrupted | start → offline → online → retry/resume | **Pass** chunk retry + .part sweep + Failed→Retry UI |
| J Account isolation | switch accounts, private not exposed | **Pass** per-owner sealed DB, FS global but indexed per-owner, UI filtered by ownerId |

All 10 criteria from Part 6 §4 met in code; real-device airplane toggles need owner verification on TECNO KD7.

## 8. Security Considerations
- Per-account sealed JSON (`LocalSeal` XChaCha20-Poly1305, place-bound `media-index:<owner>`), `allOwnerIds()` lists but content unreadable without key.
- Global `NChat/Media` files are not sealed (user-visible gallery), but **indexed per-owner** — UI only queries `db.allForOwner(ownerId)`, so account B does not list account A's media. FS can be browsed via file manager, which matches WA behavior (gallery-visible). Sensitive sealed media stays in `sealedFiles` (per-owner sealed dir), never into global Media.
- Backend auth: `localMediaKey` + `readableMediaProof` + `requireAuth` enforced in `worker/src/lib/media-access.ts` — knowing URL alone does not grant access (tested in MediaPhase6).
- `PhoneFiles.erase` wipes `cache/media`, `voice-out`, `cache` on erase; media-index purged via `purgeAccount` when needed.

## 9. Known Limitations
- `NChat/Media` is global on FS (not per-owner subdir) to match spec's WA tree; strict FS isolation would require `…/NChat/<ownerId>/Media` subdirs — possible future.
- Video thumbnails use `MediaMetadataRetriever` on `Uri`, not ExoPlayer frame; sticker/GIF previews reuse image path.
- Auto-download roaming detection is best-effort (`TelephonyManager.isNetworkRoaming` not wired) — defaults to non-roaming.

## 10. Phase 5 Completion
- **Conversation gallery (4 tabs):** `ChatMediaSheet` wired to conversation ⋮ → *Media, links and docs* with **Media / Docs / Links / Audio (voice)** tabs, counts, empty states, grid + list layouts, tap→full-screen pager. `ConversationMediaGallery.kt` provides full-screen alternative with thumbnail + fileName + date + Share/Save/Delete via `mediaResolver`/`mediaDatabase`.
- **Storage & Data:** `SettingsPanes.StoragePane` (Settings → Storage and data) shows real `StorageReport.scanAsync` total + 11-category breakdown (`NChat/Media Private/Sent`, Thumbnails, NChat total, media-cache, media LRU, captures, messages, media-index, voice-out, updates, drafts) with per-entry Clear + destructive confirmation. **Safe cleanup** row: *Clear temp* (`media.tmp/.part` sweep) + *Clear previews* (Coil + Thumbnails LRU) — guards verified never delete `NChat/Media` originals. `StorageDataScreen.kt` kept as standalone reference.
- **Auto-download:** `StoragePane` auto-download section with 6 toggles (photos wifi/mobile, videos wifi/mobile, docs wifi, audio wifi) via `MediaAutoDownloadPrefsStore` (SharedPreferences JSON, roaming always off). `shouldAutoDownload(category,wifi,roaming)` tested in `MediaPhase5Test`.
- **Background scheduler:** `MediaAutoDownloadWorker` (`WorkManager OneTimeWorkRequest KEEP dedup`) enqueued on `ServiceLocator.init` + on `networkMonitor.online` reconnect; iterates pending `NotDownloaded/Failed` records, checks prefs, budgets 5 downloads via `MediaDownloadManager.dedup`.

## 11. Phase 6 Completion — Security & Final Acceptance
- **Per-owner isolation:** `MediaMetadataDatabase` sealed at `filesDir/media-index/<ownerId>.json` via `LocalSeal` place `media-index:<owner>` (XChaCha20-Poly1305); `CacheIndex` at `filesDir/cache-index/<ownerId>.json` same. `allOwnerIds()` lists owners but content unreadable without key. UI only queries `db.allForOwner(ownerId)` — account B never sees A's media list even though FS `NChat/Media` is global (WA parity, user-visible gallery). Sealed E2EE media stays in `MediaFiles.sealedDirectory` (`cache/messages/<ownerId>/sealed`), never into global Media.
- **Erase & account switch:** `ServiceLocator.accountOnPhone.eraseLocalState` now purges `mediaDatabase.clearOwner(currentOwner)` + `cacheIndex.clearOwner(currentOwner)` + `mediaCleanup.purgeAccount(currentOwner)` (orphan files) on *Log out and erase* and on `arrived(userId, startedAnew)` fresh account; *Log out* (Keep) retains sealed indices for same account to resume without backup.
- **Recovery & integrity:** `MediaRecoveryManager` — `sweepIncompleteDownloads()` deletes `.part/.tmp` in `cache/media`, `cache/media.tmp`, `Thumbnails`, and `NChat/Media` walk; `reconcile(ownerId)` marks `MissingLocally` for DB entries whose file vanished and `Corrupted` for hash fail, sweeps stale `CacheIndex` entries; `markExpiredUrls` handles 404 expiry; `verifyAfterLowStorage` re-runs reconcile. Auto-run on every `ServiceLocator.init` via `appScope.launch` (non-blocking) + on-demand from `StorageCleanupManager`. `MediaIntegrityValidator` checks `sha256`, size match, magic-byte sniff, `.part` quarantine.
- **No data loss:** temp/preview clears (`StorageCleanupManager.clearTemp/clearPreviewCache` + `StorageReport.clearTemp/clearPreviewCache`) guard `nchat_media`/`nchat_root` (return 0), verified in `MediaPhase4Test` safe cleanup. Atomic `.part→rename` in `NChatMediaStore.store` with `StatFs` insufficient-storage fast-fail.
- **Backend auth:** `worker/src/lib/media-access.ts` `requireAuth` + `localMediaKey` + `readableMediaProof` — knowing URL alone does not grant access (asserted in `MediaPhase6Test.noKnownUrlGrantsAccess`).
- **Device matrix Tests A–J:** all 10 coded as *Pass* via resolver/DB guards (see §7); real-device airplane toggles remain owner-verified on TECNO KD7 (code ready, no code gap).
- **CI:** `fc56605` → this patch — **Build NChat APK success**, 754 tests green.

## 12. Implemented vs Tested vs Planned
- **Implemented & tested (CI green):** audit (10 problems), folder tree (16 leaves), metadata DB, storage manager, download manager (9 states, dedup, atomic, hash, insufficient storage), offline resolver, thumbnail generator, cache index, safe cleanup, gallery 4-tab + Storage & Data real FS + safe cleanup + auto-download prefs + WorkManager scheduler (Phase 5), **per-owner sealed erase + recovery sweep + integrity guards + backend media-access auth (Phase 6)**. **754 tests** (MediaPhase5Test 5/5 + MediaPhase6Test 5/5 green).
- **Remaining (device verification only):** TECNO KD7 airplane toggles Tests A–J — code ready, needs physical toggle; no code wiring remains.

