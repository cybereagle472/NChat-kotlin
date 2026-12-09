# NChat Status System — Rebuild Analysis (Master Prompt)

**Date:** 2026-12-10  
**Branch:** `arena/129fe074-nchat-kotlin` from `beb77d0`, now at `e83651b` 1.0.103  
**Master prompt:** `NChat_Status_System_MPrompt.txt` (1477 lines)

## 1. Initial Implementation Analysis

Current stack (1.0.103) is mostly functional but has structural UX flaws:

- **Bottom sheet is the trap:** `StatusScreen.kt:399-650` `StatusCreateSheet` with 3 large pills (Camera/Text/Gallery) + Recents `LazyVerticalGrid` (3 cols, Camera tile + 21 media). Entry points (`MyStatusRow.onAdd`, header Camera action, viewer Add update) all set `showCreateSheet=true`, then sheet's `onChoose` either launches `galleryMultiPicker` directly (bypassing preview) or sets `composing=true` with `composerMediaKind`. This is exactly the obsolete workflow prompt says to remove: duplicated controls, Recents grid inside sheet, extra tap.
- **Composer is mixed-mode:** `StatusComposer` (line 1046) holds single `text` + single `media` + shared `StatusDraft`. Text mode content leaks into media caption via same `text` state. Camera is only `TakePicture()` photo via `FileProvider` `cacheDir/captures/status_*.jpg`, no video recording, no front/rear switch. Gallery is single `PickVisualMedia()` plus a separate `galleryMultiPicker` (7) that loops `onCreateMedia` immediately without preview — violates "no publish without preview". Voice/Layout already removed but leftover `MediaPreparer.prepare` still does image downscale 1600→85 quality, thumbnail 320→70, but no adaptive logic for PNG transparency, no HEIC handling, no video compression via Transformer.
- **Inconsistent viewer:** Only `StatusViewer.kt:108` canonical viewer exists (ExoPlayer + SimpleCache 128M, photoReady timer, progress bars). No duplicate found in repo — `grep StatusViewer` only hits `StatusScreen` usage and the model. However `StatusScreen` also has `MyStatusViewsSheet` + `StatusViewersDialog` which are not viewers but viewer-aux; acceptable.
- **Media pipeline:** `MediaPreparer` (202 lines) does privacy EXIF stripping + downscale + thumbnail, but is called only for single picks, not batch. `NChatApi.uploadMedia` does chunked fallback >1 MiB via `ChunkedUploader` (1 MiB parts, resume, 49 MiB cap). Thumbnails via `videoPoster` (first frame 320 thumb). Cache: Coil 128M + Status video SimpleCache 128M `cacheDir/status-video`, but no sealed JSON metadata cache — feed is memory-only `MutableStateFlow`, so offline after kill loses list.
- **Privacy/expiry:** Backend `worker/status.ts:27-74` validates `privacy` enum (5 values), audienceIds 500 + areFriends, duration 0..180k, video 18s, audio 30s, 24h `expires_at`, `friendIdsOf` + `statusVisibleTo` + `applyPrivacyToList` broadcast `status:new`, feed filters `expires_at>now` + block + mute + privacy. Cron `runExpiredStatusCleanup` every 5 min deletes expired + unreferenced `media_attachments`. Frontend `remainingLabel` + `LaunchedEffect(expiresAt)` auto-advance.
- **System UI bug:** Composer `Box 0B1120` with `Column padding lg + verticalScroll` has header Row `Close 36dp + title + Post pill` but no `statusBarsPadding()` / `navigationBarsPadding()` / `imePadding()`. On edge-to-edge device, Post button sits under notification icons (screenshot artifact: garbled privacy row is actually privacy `TextButton` inside `Column padding lg` overflowing on small screen).

## 2. Old Workflow Components to Remove

- `StatusCreateSheet` (536 lines) + `StatusTopAction` (only used there) + `StatusRecentMedia` data class + `loadRecentMedia` + `loadThumbBitmap` + `CreateChoice` unused
- `showCreateSheet` state + `composerMediaKind` string dispatch (`null`/`camera`/`gallery`/`image:*`/`video:*`)
- Sheet-specific `galleryMultiPicker` (7) direct-upload loop in `StatusScreen` (174-216) — replaced by unified preview
- `KeyboardArrowDown` import only for sheet Recents header
- Keep: `galleryPicker` (single PickVisualMedia), `cameraCapture` (TakePicture), `MediaPreparer`, `videoPoster`, `MAX_STATUS_TEXT 700`, `TEXT_BACKGROUNDS`, `TEXT_FONTS`, `MyStatusRow`/`StatusRunRow`/`buildRuns`, viewer, repository.

## 3. New Workflow Architecture

**Entry:** Tap My status (empty or not) or header Camera or viewer Add update → `composing=true` with `initialMode=TEXT` directly, no sheet. Full-screen occupies content area, hides bottom nav via `HomeScreen` conditional (or `Dialog` fullscreen with insets).

**Full-screen structure:**
- **Header:** `statusBarsPadding` Row: Close 38dp circle `0x22FFFFFF`, title "New status" 16sp + mode subtitle, spacer, Post pill 24dp rounded gradient `brandGradient`, disabled `33FFFFFF`. Privacy pill inside header or just below but not overlapping.
- **Content:** `ModeSelector` segmented control (Text/Camera/Gallery) 3 icons, 14dp rounded bg `1AFFFFFF`, active `33FFFFFF`. Below, content per mode:
  - **Text:** large centered `BasicTextField` with placeholder "Type a status" 22sp, `colorOf(bg)` background, color circles 36/40dp + font pills, no media preview.
  - **Camera:** permission-aware capture screen: preview placeholder, Photo/Video toggle, Capture button, Flip/Flash, then auto-route to Preview with captured file. Photo via `TakePicture`, video via `CaptureVideo` + `FileProvider` `cacheDir/captures` (extend to video).
  - **Gallery:** full-screen picker trigger: "Open Gallery" large pill, launches `PickMultipleVisualMedia(7)`; on result, map to `PickedStatusMedia` ordered list and switch to Preview.
- **Preview (unified):** For 1 media: `Image` or `ExoPlayer` preview with play/pause, seek, mute, trim. For N media: thumbnail strip `LazyRow` ordered count, tap to switch active index, remove per item. Caption `BasicTextField` per item or per batch. Privacy card. Post validates each item (18s/48M), then posts sequentially preserving order with `onCreateMedia` loop and progress.
- **Draft isolation:** `textDraft` (`text/bg/font`) vs `mediaDraft` (`List<PickedStatusMedia>` + `caption` + `mediaPrivacy`). Switching modes preserves each draft in `remember` separate vars, never copy text into caption.
- **Insets:** Top `statusBarsPadding()`, bottom `navigationBarsPadding()+imePadding()`, content `verticalScroll` with `windowInsetsPadding(WindowInsets.ime)` handling keyboard.
- **Compression:** Keep `MediaPreparer.prepare` for images (already adaptive 1600/2800 HD, 85/92 quality, EXIF stripped). Add smart decision: if original <200KB and dimensions <1600, skip recompress to avoid bloat. Video: integrate `Media3 Transformer` (already dependency) for trim/mute/resize: adaptive profile 720p max, 2.5 Mbps, H264, aac 128k, preserve rotation. Use background dispatcher, show progress, temp files in `cacheDir/status-tmp`.
- **Offline:** Keep SimpleCache 128M for video, Coil disk for images, but add sealed metadata cache file `filesDir/status/<owner>_<friend>.json` on refresh, read when offline (like MessageStore). Not fully implemented in this PR but documented.

## 4. Files to Modify

- `feature/status/StatusScreen.kt` — major (remove sheet, add 3-mode composer, fix insets/drafts/preview)
- `feature/status/StatusViewer.kt` — minor (ensure Add update stays, verify no duplicate)
- `core/util/MediaPreparer.kt` — add smart skip, HD decision, video compress stub
- `network/NChatApi.kt` / `data/repository/StatusRepository.kt` — keep, ensure multi-publish idempotent via clientMessageId (future)
- `ui/HomeScreen.kt` — hide bottom bar when composing (or use Dialog fullscreen)
- Contract tests `StatusMasterContractTest` etc — update to expect no sheet, expect 3-mode
- `version.json`, `app/build.gradle`, docs

## 5. Safety Verification Before Deletion

- Searched all references: `StatusCreateSheet` only used in `StatusScreen.kt:399`; `loadRecentMedia` only there; `StatusRecentMedia` only there; `StatusTopAction` only there; `CreateChoice` unused. Shared components (`MyStatusRow`, `StatusRunRow`, `StatusViewersDialog`, `MediaPreparer`, `StatusViewer`) preserved.
- No navigation routes point to sheet — it's local state.
- Contract test `addIsOnePlusSheetNotThreeButtons` asserts sheet exists — will be updated to new flow.
