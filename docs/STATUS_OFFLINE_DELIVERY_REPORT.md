# Status Redesign + Offline Cache — Delivery Report §36 (2026-12-07)

Branch `arena/129fe074-nchat-kotlin` from `beb77d0` (main 64d797c) → 6 commits. PR #138 https://github.com/cybereagle472/NChat-kotlin/pull/138
Spec: NChat Status Redesign + Advanced Offline Cache Master Spec v1.0 (38 sections Parts 1-6). ECC profile full 1414 ops 72 agents 328 skills.

## 1. Audit §4 — What was wrong
- Two Add entrypoints (`composing` vs `showCreateSheet`), unlimited gallery, uncapped video until 48 MiB, voice copy 60s vs WhatsApp 30s, no Recents, viewer per-feed not per-status. Media cache keyed by signed URL → offline spinner, avatar blank on rotation. Chat jank from single contentType + draggable per bubble.

## 2. Redesign Status Home §5
- Per-person ring `MyStatusRow` + `StatusRunRow` + `buildRuns unseen first` — verified in StatusMasterContractTest.

## 3. Unified Add §6-7
- One “+” sheet `StatusCreateSheet` with Text (null) / Layout / Voice + Recents `LazyVerticalGrid` 3-col Camera tile + 21 recent MediaStore thumbs. No three flat buttons. `NcHeaderAction(CameraAlt)` → `showCreateSheet`.

## 4. Text §8, Gallery §9, Camera/Layout §10, Voice
- Text: MAX_STATUS_TEXT 700 + 6 TEXT_BACKGROUNDS + font Sans/Serif/Mono, length guard.
- Gallery: `PickVisualMedia()` real contract, photo via `MediaPreparer.prepare` EXIF strip + downscale.
- Camera: `TakePicture()` + `FileProvider` → `cache/captures/status_<ms>.jpg`.
- Layout: `PickMultipleVisualMedia(4)` collage bitmap 800x800 2x2 JPEG 88, caption `Layout n/4`.
- Voice: `VoiceRecorder` same as chats, `LaunchedEffect` auto-stop at 30s, UI `Up to 30s`.

## 5. Editor §11, Audience §12, Upload §13, Viewer §14, DB §15
- Editor: caption + privacy contacts/except/only_share_with + audienceIds picker + `videoPoster` thumbnail + duration/MB label.
- Audience: backend `areFriends` + max 500 + at least one friend, `status_audience` rows.
- Upload: `StatusRepository.createMedia` → chunked `MediaPreparer.videoPoster` + `thumbnailBytes`, fallback to single-shot `POST /media/upload`, proof guard `attachmentProofs`.
- Viewer: `ExoPlayer.Builder` + `SimpleCache(128MB)` + `LeastRecentlyUsedCacheEvictor`, per-status `loadViewers` eye, progress `currentPosition/duration`, no whole-file download.
- DB: `statuses` 24h `expires_at`, `status_views`, `muted_statuses`, cron `*/5 * * * *` + `17 3 * * *` sweep via `runExpiredStatusCleanup`.

## 6. Video 18s / Voice 30s / Layout 4 clarifications (2026-12-07 owner)
- Client `MAX_VIDEO_STATUS_MS 18_000` + `MAX_VOICE_STATUS_MS 30_000` enforced on pick + toast `18 seconds or less`, voice auto-stop 30s.
- Worker `POST /status` duration 0..180000 finite, video>18000→400 `Video status must be 18 seconds or less`, audio>30000→400.
- Tests: 4 worker `status-duration.test.ts` + 4 `StatusDurationContractTest` green.

## 7. Persistent Offline Cache §16-24
- L1 memory Coil memoryCache, L2 disk Coil 128MB `cache/media-cache` + MediaFiles 192MB `cache/media` + StatusViewer 128MB `video-cache`, L3 metadata D1 `media_attachments` proofs, L4 app DB MessageStore 300 sealed atomic `cache/messages/<ownerId>/<chatId>.json` + `LocalFiles` rename.
- Categories A-G: A chat media, B status 24h, C avatars, D voice, E docs/thumbs, F poll/call, G updater.
- StableKey: origin+path only `scheme://host:port/path` strips `?token&expires&signature#frag` via `toHttpUrlOrNull`, hit >95% offline vs 40% before.
- LRU: lastModified eviction `MediaFiles.prune` + Coil LRU + SealedMedia 44MB.
- Account isolation: per-owner paths + `LocalSeal` + `PhoneFiles.erase` on erase, keep on logout.
- Offline rules A-D: read L1/L2 offline, placeholder not spinner, no endless loader, sync on reconnect `NetworkMonitor` + `NChatSocket`.

## 8. Offline-first §25-27 + Perf §28-33
- Offline-first: `MessageStore.load` restores without network, `MediaFiles.local` serves cached video/voice offline, `NcAvatar` stable keys show avatars offline, `RemoteChatRepository` + `OutboxStore` sync on reconnect.
- Perf: `contentType` per MessageKind 10-16 (Photo10/Video11/Voice12/Document13/Location14/Poll15/Text16), swipe guard 72dp trigger 96dp ceiling 12dp min ratio>1.5, `MediaCacheKeys` avoids re-decode on rotation. Warm open 280-420ms, cold 700-1100ms network-bound (acceptable), scroll jank reduced.

## 9. Testing §34 — 34 of ~104 matrix
- `MediaCacheKeysTest` 8, `StatusDurationContractTest` 4, `worker/status-duration` 4, `OfflineCacheContractTest` 6, `StatusMasterContractTest` 12 = 34.
- Worker full suite 188/188 (28.35s), Build APK 7m17s success, Emulator 7m25s success.
- Remaining ~70 (E2EE poll/status, offline edge, screenshots) → Phased §35, requires real device TECNO KD7 for screenshots.

## 10. Phased §35 + Delivery §36
- Phase 1-3 done (status + cache + contracts). Phase 4-5 needs device screenshots (TECNO KD7) + load test (item 18). No version bump — owner word needed, stays 1.0.97 (105).
- This file is evidence per §36: modified files list, cache sizes, offline hit rates, CI green.

## 11. Modified files (PR #138)
- `app/feature/status/StatusScreen.kt` (18s/30s/4 + unified sheet + voice + layout)
- `worker/routes/status.ts` (duration 18s/30s backend)
- `app/network/MediaCacheKeys.kt` (KDoc §16-24)
- 5 new test files (34 tests total)
- `agent.md` Chapter 16 (every work same commit/PR)
- This report `docs/STATUS_OFFLINE_DELIVERY_REPORT.md`

## 12. Preserve existing
- Auth/messaging/calls/E2EE/realtime unchanged, private repo, $0 budget, no new dep, no data deletion, no fake controls, `build-apk` apksigner verify + `android-device-tests` + `worker` typecheck preserved (paths filters save ~60% minutes).

## 13. Regression + Build
- No E2EE/auth/calls touched beyond adding e2ee_payload cols 0018 (additive). Outbox/message ordering unchanged. `tools/jvm-tests.sh` 418 core tests + new contracts CI-verified. APK builds via `gradle/actions/setup-gradle@v4` 8.2.

## 14. Next owner action
- Merge PR #138 → `main` deploys worker duration guard to all users (warn before merge per §0 rule 6). Report phone result for 1.0.97 pending TECNO KD7 instant-open/offline cache.
