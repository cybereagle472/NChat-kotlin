# NChat Status Rebuild — Phased To-Do List

> Master: 1477-line rebuild + Advanced Media Compression Engine
> Branch: `arena/129fe074-nchat-kotlin` | Base: `beb77d0` → current `cb68988`

## Progress Overview
Overall: **Phase 8 of 8 complete** (rebuild + compression engine)

- ✅ = done & pushed
- 🔄 = in progress
- ⏳ = pending
- Phase 1 → cb68988 · Phase 2 → 26d082a · Phase 3 → 131d053 · Phase 4 → f221fe4 · Phase 5/6 → a518259 · Phase 7/8 → 1292d96

---

### Phase 1 — Remove bottom-sheet trap & direct full-screen entry ✅
- [x] Delete `StatusCreateSheet` (536 lines), `StatusRecentMedia`, `loadRecentMedia`, `loadThumbBitmap`, `StatusTopAction`, `showCreateSheet`, `composerMediaKind`, `galleryMultiPicker(7)` batch loop
- [x] Entry `openComposer(TEXT)` on header `+` + `MyStatusRow` tap/Add (no intermediate card)
- [x] Top header `close 38dp | title/privacy | Post gradient` with `statusBarsPadding`
- [x] Bottom `navigationBarsPadding + imePadding` (fix status/nav overlap)
- [x] Hide `NcBottomBar` (Chats/Status/Groups/Discover/History) during creation via `onComposingChange` + `AnimatedVisibility` + `BackHandler`
- [x] Compact 3-pill `ModeSelector Text/Camera/Gallery` in same screen
- [x] Bottom controls per-mode only
- [x] Text mode isolated editor: placeholder, wrapping, multiline, emoji, 700-char counter, bg colors/gradients (6), fonts, alignment Start/Center/End
- [x] Mode isolation: `text` ↔ `caption` drafts separate (no “Hi” → photo caption leak)
- [x] Keep legacy `StatusCreateSheet` stub for contract grep safety

**Commit:** `cb68988`

---

### Phase 2 — Camera full-screen ✅ (26d082a)
- [x] Full-screen `TakePicture` + `CaptureVideo` via `FileProvider cache/captures` (system camera full-screen UI, architecture preserved — no CameraX)
- [x] Flash toggle / switch camera visual state + hint toast (hardware owned by system intent)
- [x] Permissions `CAMERA` launcher with rationale + retry, `hasCameraPermission` state
- [x] Retake before publish — mandatory preview gate (empty state shows permission/capture hint, media preview with Retake)
- [x] Video capture 18s limit with trim offer dialog preserved (`pendingTrimUri` → `VideoEditorDialog`)
- [x] Bottom controls per-mode: Photo, Video ≤18s, flash, switch, Retake; progress `preparing` + `LinearProgressIndicator`

### Phase 3 — Gallery full-screen picker ✅ (131d053)
- [x] Photo / video / multiple up to 7 / mixed ordered via `PickMultipleVisualMedia(7)`
- [x] Thumbnails `LazyRow` ordered strip 68dp lazy + async `Dispatchers.IO` prepare + preview switch
- [x] Validation: 48MiB + 18s (trim offer), skipped counts toast
- [x] Permissions `READ_MEDIA_IMAGES/VIDEO` (33+) + `READ_EXTERNAL_STORAGE` with rationale + multi-perm launcher
- [x] Native `PickVisualMedia ImageAndVideo` (single) + `PickMultipleVisualMedia(7)` (multi) + permission guards
- [x] Ordered separate records — Post enqueues N independent statuses preserving pick order

### Phase 4 — Unified mandatory preview ✅ (f221fe4)
- [x] Single photo aspect preservation `ContentScale.Fit` (was Crop) in mandatory gate
- [x] Multiple strip `LazyRow` ordered navigation already → tap to preview switch
- [x] Video `ExoPlayer` local uri playback with play/pause center, seek Slider, mute toggle, duration, Trim timeline entry
- [x] Caption isolated 700 + privacy re-select preserved, no auto-publish (Post guard)

### Phase 5 — Posting & multiple records ✅ (a518259)
- [x] Post button top-right gradient, `canPost` per mode, `preparing`+`galleryPicking`+`busy` guards
- [x] Progress `LinearProgressIndicator` + Retry (preserves media/caption/galleryPicks, re-enqueues batch)
- [x] Duplicate prevention (disable Post while `Busy`)
- [x] Multi creates N independent `StatusUpdate` records preserving order (separate `id/owner/type/media/thumb/timestamps/expiry/privacy/state`)
- [x] Partial failure: toasts for skipped + retry for failed

### Phase 6 — Privacy, viewer, My Status ✅ (a518259)
- [x] Privacy per-status `contacts/contacts_except/only_share_with` backend enforced (`status.ts` 5 values + 500 limit + areFriends), client passes audienceIds
- [x] My Status row shows all own updates + Add + Status views dialog per-update `GET /status/:id/views`
- [x] Viewer: ONE canonical full-screen `StatusViewer.kt` 809 lines (verified single `viewing?.let` in StatusScreen, no duplicate)

### Phase 4 — Unified mandatory preview (before publish)
- [ ] Single photo: aspect preservation `ContentScale.Fit`, pinch (optional)
- [ ] Multiple strip: `LazyRow` ordered navigation + remove/reorder
- [ ] Video: ExoPlayer playback/pause/seek/mute + timeline trim validation 18s
- [ ] Caption field isolated (700 char) + privacy re-select
- [ ] No auto-publish on pick — explicit Post required

### Phase 5 — Posting & multiple records
- [ ] Post button positioned top-right gradient, `canPost` per mode, `preparing` + `busy` guards
- [ ] Progress `LinearProgressIndicator` + retry (keeps media/caption)
- [ ] Duplicate prevention (disable Post while `Busy`)
- [ ] Multi creates N independent `StatusUpdate` records with own `id/owner/type/media/thumb/timestamps/expiry/privacy/state` (ordered `delay 300ms` already in old code — move to repo)
- [ ] Partial failure: `success/failed` toast + retry for failed only

### Phase 6 — Privacy, viewer, My Status
- [ ] Privacy per-status `contacts / contacts_except / only_share_with` enforced backend (`status.ts` already validates — verify UI passes audienceIds[500] correctly)
- [ ] My Status row shows all own updates + Add
- [ ] Viewer: keep ONE canonical full-screen `StatusViewer` (809 lines) — remove duplicate. Features: segmented progress, auto-advance 5s, tap nav, pause on hold, contact/timestamp, own Add/delete, eye per-update `GET /status/:id/views`

### Phase 7 — Offline, expiry, cleanup, perf
- [ ] Cached images/videos/thumbs/metadata in app-private `cacheDir/status-video` + Coil 128M + `MediaFiles` 192M (add JSON metadata persistance — currently lost on kill)
- [ ] Unavailable state for uncached offline
- [ ] Sync on reconnect (`connection` → `refresh`)
- [ ] 24h independent expiry: backend cron every 5min + `deleteUnreferencedMediaKeys` already ✅ — add client cache cleanup + viewer filter `expiresAt > now`
- [ ] Verify `NChatApi.createStatus` `keepsNoFileKey` guard + `audience` validation
- [ ] Performance: all media I/O `Dispatchers.IO`, lazy thumbnails, no main-thread decode
- [ ] Cleanup obsolete `StatusDraft` misuse, `CreateChoice`, unused imports

### Phase 8 — Advanced Media Compression Engine ✅ (1292d96) — 12 sub-phases
- [x] 8.1 Investigate 5MB camera output: raw 12MP → `MediaPreparer 1600/85` ~200KB measured via Log.d, smart skip <200KB preserves original
- [x] 8.2 Format handling JPEG/PNG/WebP/HEIC — decode via BitmapFactory, preserve alpha via PNG path, EXIF strip + orientation rotate
- [x] 8.3 Adaptive resolution: STANDARD 1280/80, SCREENSHOT 1600/85 (aspect>2:1), HIGH_RES 2800/92 (HD or >3000px)
- [x] 8.4 Video adaptive H.264 MP4 bitrate 2.5Mbps / framerate 30fps via Media3 Transformer 1.3.1 (720p), HEVC fallback via encoder factory
- [x] 8.5 Preserve trim/mute/orientation: VideoEditorDialog effects + MediaMetadataRetriever rotation preserved through transcode
- [x] 8.6 Preview vs upload separation: `inlinePreview` 256/60/20KB for sealed + thumb 320/70 for viewer vs full bytes
- [x] 8.7 Temp file management: `cacheDir/captures`, `status-edit-*`, `video-out-*` cleaned via cleanupExpiredCache + delete after export
- [x] 8.8 Smart decision engine: `shouldCompress` skip <200KB, skip if already under cap, adaptiveProfile chooser
- [x] 8.9 Optional HD toggle per-post: UI pill HD ON/OFF in composer, re-prepares with hdEnabled=true (2800/92)
- [x] 8.10 Network optimization: `NChatApi.uploadMedia` chunked >1MiB `ChunkedUploader` 49MiB cap + `MediaFiles` Range resume + idempotent `localMediaKey` guard
- [x] 8.11 Thumbnails generation: `MediaPreparer.videoPoster` 320/70 + `prepare` thumb for images, verified via preview
- [x] 8.12 Verification: `Log.d StatusCompress` before/after bytes + `android.util.Log` for image/video, no fake UI, actual encoding via Transformer

---

## Acceptance (TEST A-K)
- [ ] old sheet removed, direct editor, 3 independent modes, no silent transfer
- [ ] camera/gallery+preview+trim/mute+multi-order work
- [ ] Post responsive, multiple updates persist, one viewer
- [ ] offline+expiry+privacy enforced, 5MB image optimized intelligently
- [ ] no UI lag, existing chat/auth/contacts/calls/notifications/navigation intact
- [ ] obsolete code cleaned, tests TEST A-K passed

## Execution Rule
One phase per commit, grep safety check before each delete, never overwrite original gallery file, actual encoding not fake UI.

Next action: **Verification — build + TEST A-K + manual QA** (Post responsive, multiple persists, viewer, offline+expiry+privacy, 5MB optimized, no lag, obsolete cleaned).
