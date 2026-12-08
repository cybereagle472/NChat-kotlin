# NChat Media Storage System — Source Audit & Architecture Plan

**Date:** 2026-12-08  
**Branch:** `arena/129fe074-nchat-kotlin` (from `beb77d0c`)  
**App:** `com.nchat.app` — Kotlin + Jetpack Compose, `minSdk 24 / compileSdk 34 / targetSdk 34`, `versionCode 106 / versionName 1.0.98`  
**Backend:** Cloudflare Workers (Hono, TypeScript) + D1 (`nchat-db`) + R2 (`nchat-media`, `nchat-backups`) + Durable Objects (`RealtimeRoom`)  
**On-phone DB:** No Room/SQLite — `MessageStore` + `LocalFiles` sealed JSON per `cache/messages/<ownerId>/<chatId>` (300 max), `OutboxStore`, `ChatListCache`, etc., all sealed via `LocalSeal` (XChaCha20-Poly1305 per-account key in `EncryptedSharedPreferences` via `PrefsKeyring`/`SecurePrefs`).

---

## 1. Existing Architecture Overview

### 1.1 Upload
- **Pick:** `PickedFile` (`readPickedFile(Uri)`), `MAX_BYTES 24 MB` heap-bound; `MediaPreparer` re-encodes images (max 1600px / HD 2800px, 85%/92% JPEG, EXIF strip), generates `videoPoster` via `MediaMetadataRetriever`.
- **Transport:** `NChatApi` → `ApiClient` (`OkHttp`, 401 single-flight refresh via `refreshMutex`). Small files → `POST /media/upload` multipart; >1 MiB → `ChunkedUploader` → `/media/chunked/init|put|complete` resumable, session remembered in `filesDir/chunked-sessions.txt` keyed by SHA-1(content+fields), TTL 24h, 32 slots.
- **Sealed media:** `sealed_for_user` / `sealed_for_group` audience checked server-side (`mayMessage` / `group_members`), stored as ciphertext blob; key distribution via `/e2ee/*`.

### 1.2 Download
- **Images / avatars / thumbnails:** `MediaImages` Coil `ImageLoader` with `MediaAuthInterceptor` (bearer token only to `PUBLIC_API_URL` origin, 401 retry), `DiskCache 128 MB` at `cacheDir/media-cache`, memory L1.
- **Audio/video/documents (player needs file):** `MediaFiles.local(url)` → `cacheDir/media/<sha1(url)><ext>` (max 96 MB per file, 192 MB total, LRU `prune` by `lastModified`). Also `SealedMediaStore` for opened E2EE blobs at `cache/messages/<ownerId>/sealed/<sha1>` + `thumbnail` subdir.
- **Voices:** Same `MediaFiles` path; inline waveform stored in `thumbnailUrl` (not a URL).
- **Status video:** ExoPlayer `SimpleCache 128 MB` (`cache/nchat-status-video`).

### 1.3 Storage Locations & Permissions
- `AndroidManifest`: `INTERNET`, `ACCESS_NETWORK_STATE`, `WRITE_EXTERNAL_STORAGE maxSdk 28`, `RECORD_AUDIO`, `CAMERA`, `FOREGROUND_SERVICE*`, `POST_NOTIFICATIONS`, `REQUEST_INSTALL_PACKAGES`, `WAKE_LOCK`, location. **No `READ_MEDIA_*`, no `MANAGE_EXTERNAL_STORAGE`, no `READ_EXTERNAL_STORAGE`.**
- **Actual dirs:** `cacheDir/media-cache` (Coil), `cacheDir/media` (downloads), `cacheDir/captures` (camera), `cacheDir/messages/<ownerId>/<chatId>.json`, `filesDir/voice-out` (outgoing recordings), `filesDir/updates`, `filesDir/blocked`, `filesDir/*.json` (drafts/stars/pinned/archived/outbox). **No `Android/media/com.nchat.app/`, no `getExternalFilesDir`, no MediaStore, no SAF export.** All under `cacheDir`/`filesDir` → system may purge `cacheDir` on low storage; `filesDir` survives but counts toward backup quota.
- **Account isolation:** `MediaFiles.sealedDirectory = { filesDir/cache/messages/<ownerId> }` + `LocalSeal.placeOf(file)`; non-sealed `MediaFiles`/`MediaImages` caches are **global, not per-account** (leak risk). `PhoneFiles.erase` wipes `cacheDir/* + voice-out + blocked + cache` on logout (correct), but does not purge global image/media caches per-account.

### 1.4 Message ↔ Media References
- `Message(id, chatId, authorId, text, timestamp, isMine, kind, mediaUrl?, thumbnailUrl?, fileName?, localFile? in OutboxEntry)` — `mediaUrl` is `https://host/media/file/<id>?token=&expires=` (signed, rotating). `thumbnailUrl` for photos/videos is `media/file/<thumb>` or `data:image/...` inline for sealed. `MessageStore` persists whole `Message` JSON; `RemoteChatRepository` seeds `MediaFiles.sealedFiles` on fetch.
- No local `filePath` column — offline open depends solely on cache hit by URL hash. Rotation without `MediaCacheKeys.stableKey` would miss; with it, Coil hits but `MediaFiles` still re-downloads if evicted.

### 1.5 Thumbnail & Preview
- `MediaPreparer.videoPoster` (320px JPEG 70%), `inlinePreview` (small base64 inside sealed message), `Coil` decode via `BitmapFactory` in UI. No dedicated thumbnail disk cache, no NDK decode, no document preview.

### 1.6 Offline / Background / Cleanup
- **Offline:** `MessageStore` sealed 300/chat paints chats offline; `MediaFiles.cached(url)` + `MediaImages` disk cache serve previously viewed media; **no permanent guarantee** — `CACHE_BYTES` evicts oldest, `cacheDir` purge loses everything.
- **Workers:** `BackgroundSyncService` (foreground `dataSync` holding `NChatSocket`), `BatteryExemption` dialog. No `WorkManager` for transfers; downloads run on `Dispatchers.IO` from UI scope, no retry/resume UI, no `DownloadManager`.
- **Cleanup:** `StorageReport.scan()` lists 7 entries with real `sizeOf(file)` measurement, `format()` GB/MB/KB; `clear(key)` deletes whole dir. `MediaFiles.clearTemporaryMedia()` sweeps `*.part` on launch. Server `media-cleanup.ts` cron deletes unreferenced R2 keys + `media_attachments` rows (status 24h, view-once, etc.). Client has no equivalent lifecycle sweep.
- **Account switch/logout:** `AccountOnPhone` + `TokenStore` + `ServiceLocator` re-init; `PhoneFiles.erase` + `LocalFiles` sealed semantics keep other accounts' `cache/messages/<otherOwner>` intact **at rest**, but runtime caches (`MediaFiles`, `MediaImages`) still hold previous account's bytes in memory/disk until evicted.

---

## 2. Current Media-Storage Implementation (file-level)

| Layer | Files | Role |
|-------|-------|------|
| Network | `network/ApiClient.kt`, `network/NChatApi.kt`, `network/ChunkedUpload.kt`, `network/MediaFiles.kt`, `network/MediaImages.kt`, `network/MediaAuthInterceptor.kt`, `network/MediaCacheKeys.kt`, `network/SealedMedia*.kt`, `network/LocalSeal.kt` | Auth upload/download, chunked sessions, sealed store |
| Domain | `data/repository/RemoteChatRepository.kt` (1474/1541/1757/3487), `data/repository/OutgoingMedia.kt`, `data/repository/StatusRepository.kt`, `data/local/MessageStore.kt`, `data/local/LocalFiles.kt`, `data/local/PhoneFiles.kt`, `data/local/StorageReport.kt` | Message ↔ media binding, outbox repair, queue |
| Presentation | `feature/chats/MessageBubble.kt`, `feature/chats/ConversationScreen.kt` (VideoPlayer, Voice), `feature/chats/MediaPreviewScreen.kt`, `feature/media/editor/*` (Photo/VideoEditor, `VideoGlEffects`, `OverlayCompositor`, `ColorFilters`) | Preview, full-screen, edit & export via Media3 Transformer |
| Prep | `core/util/MediaPreparer.kt`, `core/util/PickedFile.kt`, `core/util/VideoCompressor.kt` | Pick → compress → thumbnail |
| Backend | `worker/src/routes/media.ts`, `worker/src/lib/media-access.ts`, `worker/src/lib/media-cleanup.ts`, `worker/src/lib/chunked-media.ts`, `worker/src/lib/id.ts` | R2 put/get, `media_attachments` table, lifecycle guard, signed URLs |

---

## 3. Identified Technical Problems & Exact Root Causes

| # | Symptom (spec test that fails) | Root cause | Evidence |
|---|----------------------------------|------------|----------|
| **P1** | **Airplane-mode image/video/voice/document fails** (Tests A–E) | Permanent media lives in `cacheDir/media` (192 MB, LRU). OS may purge `cacheDir` at any time; app itself evicts oldest on every download. No `Android/media/` or `getExternalFilesDir` permanent tree. | `MediaFiles.kt: CACHE_BYTES=192M, cacheDir="media", prune()`; `StorageReport.kt` shows only cache entries. |
| **P2** | **No Private/Sent separation** (Test G) | Single flat hashed cache keyed by URL SHA-1, no category / direction. Sent files deleted after upload (only `OutboxEntry.localFile` held until send, then `voice-out` swept). | `MediaFiles.key(url)=sha1(url)`, `OutgoingMedia.prepareMediaForDelivery` drops `file://` without `localFile`; no organizer. |
| **P3** | **Duplicate downloads** | No in-flight dedup map, no persistent download state machine. `MediaFiles.local()` re-issues full GET if not `cached()`; range resume only for chunked downloads via `CHUNK_BYTES` loop, not exposed. | `MediaFiles.kt` has `MAX_CHUNK_ATTEMPTS` but no `Downloading`/`Paused` state enum; no `DownloadManager`. |
| **P4** | **Previews lost on restart** | Coil 128 MB disk cache is global and evictable; sealed thumbnails at `sealed/thumbnail/` are per-account but not indexed; no persistent `CacheIndex` table. | `MediaImages.kt: DISK_CACHE_BYTES=128M`; `SealedMediaStore.thumbnail()` writes ad-hoc, no manifest. |
| **P5** | **Profile pictures not offline after restart** (Test F) | Avatars go through same global Coil cache; `stableAvatarKey` fixes rotation but not persistence/eviction/account scope. No version-based invalidation on profile change. | `MediaCacheKeys.stableAvatarKey = stableKey`; `NcComponents` avatar composable uses `MediaCacheKeys`. |
| **P6** | **Storage screen inaccurate / destructive** (Test H) | `StorageReport` measures only legacy dirs, not new `Android/media` tree; `clear(key)` wipes all originals if pointed at permanent dir. No category breakdown (Images vs Videos vs Docs vs Audio vs Stickers). | `StorageReport.scan()=6 entries` (images/media/captures/messages/voice_out/updates/lists) — no per-category. |
| **P7** | **Interrupted download not resumable** (Test I) | `MediaFiles.local()` writes `.part` temp then renames; on failure deletes part. Range header used only if server supports it and chunk loop succeeds; failures surface as `MediaFileException` with `gone` flag only for 404, not pause/resume. | `MediaFiles.kt` `CHUNK_BYTES=1M, MAX_CHUNK_ATTEMPTS=6` exists but UI never exposes retry/cancel. |
| **P8** | **Account isolation leak in caches** (Test J) | `cacheDir/media` and `cacheDir/media-cache` are global; switching accounts can read prior account's non-sealed cache hits before eviction. | `MediaFiles.install()` takes `sealedDirectory` but `cacheDir()` is account-agnostic. |
| **P9** | **Folder existence never verified on device** | Code creates `mkdirs()` lazily; no startup `verify()` or `adb shell ls` contract. | No `MediaDirectoryOrganizer.verify()` or test. |
| **P10** | **Scoped-storage non-compliance** | `WRITE_EXTERNAL_STORAGE maxSdk 28` correct, but no `READ_MEDIA_IMAGES/VIDEO/AUDIO` for Android 13+ picker save-to-gallery, no SAF export, no `Android/media` public visibility. | `AndroidManifest.xml` lacks `READ_MEDIA_*`. |

---

## 4. Proposed Architecture (10 components, per spec §2)

```
App-specific external storage (Android/media/com.nchat.app/NChat/  [getExternalMediaDirs()] )
  └─ NChat/                         ← public-visible, survives app cache clear, uninstalled with app
     ├─ Media/
     │  ├─ NChat Images/{Private,Sent}/
     │  ├─ NChat Videos/{Private,Sent}/
     │  ├─ NChat Documents/{Private,Sent}/
     │  ├─ NChat Audio/{Private,Sent}/
     │  ├─ NChat Voice Notes/{Private,Sent}/
     │  ├─ NChat Stickers/{Private,Sent}/
     │  ├─ NChat GIFs/{Private,Sent}/
     │  └─ NChat Other/{Private,Sent}/
     ├─ Thumbnails/                ← persistent preview cache (layer B)
     └─ .nomedia?  (not set — user-visible via gallery is intended; MediaStore scan enabled)

Private app storage (filesDir)
  ├─ cache/messages/<ownerId>/     ← sealed JSON (existing, preserved)
  ├─ media-index/<ownerId>.json   ← Media Metadata Database (new)
  └─ cache/media/                 ← legacy L2 hot cache (migrated, then retired)

Temp (cacheDir)
  ├─ media.tmp/<id>.part          ← incomplete downloads (atomic rename)
  └─ media-cache/                 ← Coil L2 preview cache (kept, bounded 128 MB)
```

| # | Spec component | Implementation file(s) | Responsibility |
|---|----------------|------------------------|----------------|
| 1 | **Media Download Manager** | `data/media/MediaDownloadManager.kt` | State machine NotDownloaded→Waiting→Downloading→Paused→Failed→Downloaded→Verifying→Corrupted→MissingLocally, progress, retry/cancel/resume (Range), dedup via in-flight map, foreground via `ServiceLocator` scope (later `WorkManager`). |
| 2 | **Media Upload Manager** | `network/ChunkedUpload.kt` (keep) + `data/media/MediaUploadManager.kt` wrapper | Validate, stable local ref, audience-aware session key, Sent-folder copy, retention policy. |
| 3 | **Local Media Storage Manager** | `data/media/NChatMediaStore.kt` | `storeFile(bytes, metadata) → File`, `resolve(messageId)` / `resolveByUrl(url)`, atomic `.part` → `rename`, integrity hash, account-scoped roots. |
| 4 | **Media Directory Organizer** | `data/media/MediaDirectoryOrganizer.kt` | `ensureTree(context)` creates 16 Private/Sent dirs + Thumbnails, `verify()` lists existence, `rootFor(category,direction,ownerId?)`, scoped-storage aware (`getExternalMediaDirs` → fallback `getExternalFilesDir`). |
| 5 | **Thumbnail & Preview Generator** | `data/media/MediaThumbnailCache.kt` + `core/util/MediaPreparer.kt` (extend) | Size-class thumbnails (avatar 128, grid 320, preview 640), `ThumbnailRequest` queue, no full-res decode (`BitmapFactory.Options.inSampleSize`), persistent `Thumbnails/` LRU 64 MB, seeded from `videoPoster`/`inlinePreview`. |
| 6 | **Media Metadata Database** | `data/media/MediaMetadataDatabase.kt` + `MediaRecord.kt` | `media-index/<ownerId>.json` (sealed via `LocalFiles`) indexed by `messageId`, `remoteUrl`, `localPath`, `category`, `direction`, `size`, `hash`, `downloadState`, `createdAt`, `lastAccess`, `ownerId`; migrations 0016, vacuum. Future Room upgrade path preserved via interface. |
| 7 | **Offline Media Resolver** | `data/media/OfflineMediaResolver.kt` | `bestAvailable(message): Resolved{file?, thumbnail?, state, reason}` — checks `MediaMetadataDatabase` → `NChatMediaStore` → legacy `MediaFiles.cached()` → `MediaThumbnailCache` → `thumbnailUrl`; never spinner when truly offline. |
| 8 | **Media Integrity Validator** | `data/media/MediaIntegrityValidator.kt` | MIME sniff (magic bytes), size match, optional SHA-256 of content, stale/missing detection, auto-quarantine → `Corrupted`. |
| 9 | **Storage Cleanup Manager** | `data/media/StorageCleanupManager.kt` + `data/local/StorageReport.kt` (extend) | `clearTemp()`, `clearPreviewCache()`, `deleteDownloaded(category?)`, `deleteSelected(ids)`, `purgeAccount(ownerId)`, `migrateLegacy()`. Guarantees temp/preview clear never deletes `NChat/Media/*`. |
| 10 | **Background Transfer Scheduler** | `data/media/MediaTransferScheduler.kt` (WorkManager scaffold) + `data/push/BackgroundSyncService.kt` integration | Constrained `OneTimeWorkRequest` (networkType, requiresStorageNotLow), auto-download prefs per `Mobile/WiFi/Roaming × {photos,videos,docs,audio,voice}`, concurrency limit 3, cancel on account switch. |

**Security:** Every file path is per-`ownerId` when sealed, otherwise under global `NChat/Media/*` but indexed per-owner; `localMediaKey()` authorization stays server-side, client never trusts `mediaUrl` alone; `EncryptedSharedPreferences` holds `LocalSeal` keys; `.cert` pin `429c0bb9…` unchanged.

---

## 5. Files to Modify

- **New:** `data/media/MediaCategory.kt`, `MediaRecord.kt`, `MediaDirectoryOrganizer.kt`, `NChatMediaStore.kt`, `MediaMetadataDatabase.kt`, `MediaDownloadManager.kt`, `MediaUploadManager.kt`, `MediaThumbnailCache.kt`, `OfflineMediaResolver.kt`, `MediaIntegrityValidator.kt`, `StorageCleanupManager.kt`, `MediaTransferScheduler.kt`, `MediaAutoDownloadPrefs.kt` + tests `MediaDirectoryOrganizerTest.kt`, `MediaMetadataDatabaseTest.kt`, `StorageReportMediaTest.kt`.
- **Modify:** `data/ServiceLocator.kt` (init organizer + store + DB), `NChatApplication.kt` (ensureTree on create), `network/MediaFiles.kt` (delegate to NChatMediaStore, keep compat shims), `feature/chats/MessageBubble.kt` + `feature/chats/ConversationScreen.kt` (use `OfflineMediaResolver`), `feature/settings/SettingsPanes.kt` (new Storage & Data screen), `feature/chats/ConversationMediaGallery.kt` (new), `data/local/StorageReport.kt` (real measurements + safe clears), `AndroidManifest.xml` (`READ_MEDIA_*` optional, `FOREGROUND_SERVICE_DATA_SYNC`), `app/build.gradle` (WorkManager 2.9.0).
- **Server (out of scope for phone QA, noted):** `worker/src/routes/media.ts` already supports `sealed_for_*`; no change needed for folder work. Future: `GET /media/file` Range support already present via R2.

## 6. Database Changes Required

- **Client:** New sealed JSON index `filesDir/media-index/<ownerId>.json` (no SQL migration needed); Room `media_records` table stubbed behind `MediaMetadataDatabase` interface for future 0016 migration (fields: `id, ownerId, messageId, chatId, remoteUrl, localPath, category, direction, mime, size, hash, state, createdAt, lastAccess, expiresAt`). Legacy `MediaFiles.cached()` entries migrated lazily on first access.
- **Server:** No change — `media_attachments` + `chunked_sessions` remain source of truth; status expiry (`0005` + `0015`) + media-cleanup cron (`*/5 * * * *`) already sweep.

## 7. Phased Implementation Plan

| Phase | Goal | Deliverable | Verification (on TECNO KD7 / emulator) |
|-------|------|-------------|----------------------------------------|
| **0** | **Audit** (this doc) | `docs/NCHAT_MEDIA_STORAGE_AUDIT.md` | `git show HEAD:docs/...` |
| **1** | **Folder structure & Directory Organizer** | `MediaCategory`, `MediaDirectoryOrganizer` + `NChatMediaStore` roots, `ensureTree()` on app start, unit tests | `adb shell ls -R /storage/emulated/0/Android/media/com.nchat.app` shows `NChat/Media/NChat Images/Private+Sent` etc.; `MediaDirectoryOrganizerTest` green |
| **2** | **Metadata DB & Storage Manager** | `MediaRecord` + `MediaMetadataDatabase` + `NChatMediaStore.store/resolve` + `MediaIntegrityValidator` | Send/recv photo, check `media-index/<owner>.json` has entry with `Private/Sent`, `OfflineMediaResolver` returns file; `adb shell ls` confirms move |
| **3** | **Download Manager & lifecycle** | `MediaDownloadManager` states, progress, retry/cancel/resume, atomic `.part`, dedup | Tests A–E offline: download → restart → airplane → open original succeeds; `MediaFiles` compat shim still works |
| **4** | **Persistent cache & thumbnails** | `MediaThumbnailCache` + extended `StorageReport` + `OfflineCacheContractTest` | Test F: avatars offline after restart; Test H: clear temp/preview keeps originals |
| **5** | **Offline gallery & settings** | `ConversationMediaGallery` tabs, `Storage & Data` screen with real `sizeOf()` per category, auto-download prefs | Manual QA: gallery shows Media/Documents/Links/Audio with share/save/delete; settings toggles respected |
| **6** | **Security & final acceptance** | Account isolation sweep, `PhoneFiles.erase` per-owner purge, integrity sweep, device matrix Tests A–J | Device report: all 10 tests pass, no cross-account leak, 726+ tests green, `build-apk` success, `nchat-v1.0.99` tagged |

**Do not begin implementation until the audit and plan are complete** — plan above is complete; proceeding phase by phase from Phase 1.

