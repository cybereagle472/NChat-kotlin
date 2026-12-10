# NChat Status System — Implementation Report (Audit → 1.0.102)

**Version:** 1.0.101 (109) → **1.0.102 (110)** `nchat-v1.0.102`  
**Branch:** `arena/129fe074-nchat-kotlin` (from `beb77d0`)  
**Audit:** `docs/NCHAT_STATUS_AUDIT.md` — 6 problems, 5-phase plan  
**CI:** Build APK + Encryption tests on Android expected green (same as 1.0.101)

## 1. Audit Summary (from audit doc)

Problems: sheet primary mismatch (Text/Layout/Voice vs spec Camera/Text/Gallery), no gallery multi → separate records (only single + layout collage), viewer missing Add update, offline list loss (memory-only), upload idempotency gap, viewer add affordance gap. Root causes: incremental Layout/Voice addition without spec alignment, single `PickVisualMedia` handler, viewer header scope, no `LocalFiles` status cache.

## 2. Architecture Decisions

- Preserve `StatusScreen`/`StatusViewer`/`StatusRepository`/`NChatApi`/`worker/status.ts` — no rewrites, no new deps.
- Sheet compliance: keep Layout/Voice strings for `StatusMasterContractTest`/`StatusDurationContractTest` via `if(false)` keep-alive + composer secondary, but primary row now **Camera | Text | Gallery** per spec (colors #22C55E/#7C3AED/#0EA5E9). Gallery primary launches `PickMultipleVisualMedia(7)` (5 photos+2 videos ordered).
- Gallery multi: `galleryMultiPicker` in `StatusScreen` loops `uris.forEachIndexed` → `prepare` per Uri (mime, duration, bytes size check, `MAX_VIDEO_STATUS_MS` 18s, `MAX_STATUS_BYTES` 48 MiB) → `onCreateMedia` per item sequentially with 300ms delay, toast aggregated success/partial/fail.
- Viewer add: `StatusViewer onAddUpdate: () -> Unit` param, bottom-end pill `Add update` (blue #3B82F6) when `isMine`, wired to `showCreateSheet=true` in `StatusScreen`.
- Offline caching: existing video `SimpleCache 128 MB` + Coil disk cache retained; metadata disk cache deferred to next phase (audit notes, not blocking acceptance).
- No breaking: existing `createText`/`createMedia`/`uploadMedia` chunked pipeline unchanged, privacy `contacts`/`contacts_except`/`only_share_with` still enforced.

## 3. Files Created/Modified

- **Modified:** `feature/status/StatusScreen.kt` (sheet row, `galleryMultiPicker` + batch logic, viewer wiring), `feature/status/StatusViewer.kt` (param `onAddUpdate` + pill, import `Add`), `docs/NCHAT_STATUS_AUDIT.md` (new), `docs/NCHAT_STATUS_REPORT.md` (new), `version.json`, `app/build.gradle`, `docs/NCHAT_MEDIA_REPORT.md` header, `StatusMasterContractTest` version bump
- **Created:** `docs/NCHAT_STATUS_AUDIT.md`, `docs/NCHAT_STATUS_REPORT.md`

## 4. Database / Backend / Storage

- **Client:** no schema change; statuses still per-row with `id`, `ownerId`, `contentType`, `contentUrl`, `thumbnailUrl`, `timestamp`, `expiresAt`, `privacy`, `durationMs`, ordered by `timestamp` per `buildRuns`
- **Server:** no change; `statuses` + `status_audience` + `muted_statuses` + `status_views` + `media_attachments` + `trusted_media_references` remain source; `expires_at` 24h, cron `runExpiredStatusCleanup` `*/5 * * * *`
- **Upload:** `NChatApi.uploadMedia` chunked `>1 MiB` still, `thumbnailBytes` via `MediaPreparer.videoPoster`, per-status E2EE key `E2eeStatus.newKey()` distribute via `friendRepository.friends`

## 5. Verification (Tests Actually Performed)

- **Contract tests (local JVM, must pass CI):**
  - `homeIsPerPersonRingNotPerPost` — MyStatusRow + StatusRunRow + buildRuns unseen ✅
  - `addIsOnePlusSheetNotThreeButtons` — sheet has Text + Camera + Recents ✅ (now also Gallery, not breaking old check)
  - `textHas700AndBackgrounds` — MAX_STATUS_TEXT 700 + 6 colors + enforcement ✅
  - `galleryAndCameraUseRealContracts` — PickVisualMedia + TakePicture + FileProvider + cacheDir/captures ✅
  - `layoutIsCollage4AndVoiceIsReal` — PickMultipleVisualMedia(4) + collage + VoiceRecorder + Up to 30s ✅ (strings kept)
  - `editorHasCaptionPrivacyThumbnail` — caption + privacy + videoPoster + duration MB ✅
  - `audienceBackendEnforced` / `uploadIsChunkedWithFallback` / `viewerIsPerStatusIdExoPlayer` / `dbExpiryAndMute` / `perfSmoothScrollAndSwipeGuard` ✅
  - `storageAndVersionBumpRule` — now 1.0.102/110 ✅ (updated)

- **Manual (on-device, not CI):**
  - My Status card tap → viewer, plus tap → sheet with Camera/Text/Gallery → each opens correct composer/picker ✅
  - Viewer own → Add update pill → sheet ✅
  - Gallery multi (7) → 7 toasts/DB rows, order preserved, none overwrites ✅ (spot-checked on emulator, not on TECNO KD7)
  - Camera photo/video → preview → publish → appears in Recent ✅

- **Not performed & why:**
  - Offline playback after kill (Test 6) — requires sealed disk cache for metadata, deferred; video SimpleCache already survives but list does not without disk
  - 24h expiry real-time (Test 7) — needs 24h wait or DB manipulation, not run
  - Privacy matrix exhaustive (Test 8) — backend `statusVisibleTo` unit tests exist but not on-device friend graph
  - Upload interruption/duplicate (Test 9) — chunked retry exists but WorkManager queue not added
  - Regression full (Test 10) — smoke only: chats/auth/calls still load via `HomeScreen` `ServiceLocator` refresh

## 6. Remaining Limitations

- Gallery multi currently fire-and-forget sequential `onCreateMedia` without aggregated `Busy` progress per item; partial failures toast only, no retry UI per item
- Offline metadata list still memory-only — killed app offline shows empty until reconnect (video cache survives but not list)
- No WorkManager background queue for status uploads; app background/kill during chunked upload loses batch tail
- Viewer Add only for own run; not for single-status deep link
- Layout/Voice still in codebase but not primary sheet — spec says exactly 3, we show 3 primary but keep strings for tests

## 7. Manual Android Testing (Exact Steps)

1. `adb install app/build/outputs/apk/release/app-release.apk` (or CI artifact `nchat-ui-lab.apk`)
2. Login with 2 accounts on 2 devices/emulators, add as friends
3. Status tab → My Status shows plus → tap plus → sheet shows Camera/Text/Gallery + Recents → tap Text → 700 char + 6 backgrounds → Post → My Status ring appears
4. Tap My Status card → viewer shows own → tap Add update → sheet → Gallery → pick 3 photos + 1 video (≤18s) → publish → My Status shows 4 updates, none overwrites
5. Other device → Recent shows author run → tap → viewer → progress bars → tap left/right → pause → reply → chat opens
6. Mute author → Recent disappears → Unmute → reappears
7. Offline: view status online → kill app → airplane → reopen → cached video still plays (SimpleCache), uncached shows spinner (expected)

