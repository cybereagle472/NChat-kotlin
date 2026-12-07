# WhatsApp Media Tools — Analysis & NChat Parity Plan

**Date:** 2026-12-07 · **Branch:** `arena/129fe074-nchat-kotlin`
**Scope:** Photos + Videos trim/cut/crop/edit — all tools WhatsApp ships, mapped to NChat current state & implementation plan.

---

## 1. What WhatsApp actually does (Android 2024-2026)

### 1.1 Photo editor (camera / gallery → preview before send)

| WhatsApp Tool | UX | Tech note |
|---|---|---|
| **Crop** | Drag corners/edges; free + 4 presets: `Free`, `Square 1:1`, `Widescreen 16:9`, `Portrait 4:3`; grid 3×3 overlay while dragging; pinch to zoom/pan inside frame | Native `BitmapRegionDecoder` + Matrix; aspect locked rect. No AI auto-crop. |
| **Rotate 90°** | Button cycles 0→90→180→270 | `Matrix.postRotate` on bitmap |
| **Flip / Mirror** | Often hidden under crop overflow | `Matrix.preScale(-1,1)` |
| **Filters** | 5-6 presets: `Original`, `Pop`, `B&W`, `Cool`, `Warm`, `Film` — single-tap ColorMatrix | `ColorMatrix`/`ColorFilter` |
| **Adjust: Brightness / Contrast / Saturation** | Slider -100..+100 | Same ColorMatrix stack |
| **Draw / Doodle** | Finger path, color palette (8) + thickness, undo | `Canvas.drawPath` on overlay bitmap |
| **Emoji overlay** | Picker → draggable/resizable/rotatable sticker | `View` with `ScaleGestureDetector`+`RotateGestureDetector` |
| **Text overlay** | T→ color, font 3 variants, draggable | `StaticLayout` rendered to bitmap |
| **Sticker picker** | Recent/★/pack — same as chat | Reuses chat sticker infra |
| **Mute not for photo** | — | — |
| **HD toggle** | `HD` pill → sends at original resolution vs compressed | Skips `MediaPreparer` downscale |

> Flow: `Camera` → full-screen editor (bottom toolbar: Crop/Emoji/Text/Draw + top Undo/Send) → `Send` with caption field + `HD` toggle. Gallery pick → same editor.

### 1.2 Video editor (gallery video / status 18s or chat up to limits)

| WhatsApp Tool | UX | Tech note |
|---|---|---|
| **Trim** | Timeline thumbnails strip + two draggable handles (start/end), selected segment highlighted, times `0:00 / 0:18` displayed; dragging updates preview frame | `MediaMetadataRetriever.getFrameAt` + `Transformer.trim` (range) |
| **Crop** | Same crop as photo (operates on video frames), exported with `Presentation.createForWidthAndHeight` | `Media3 Transformer` + `Presentation` effect |
| **Rotate** | Same 90° step | `Presentation` rotation or `Mp4Processor` matrix |
| **Mute** | Speaker icon toggle — removes audio track | `EditedMediaItem.withRemoveAudio(true)` |
| **Text / Emoji / Draw** | Identical overlay stack, burned into export | Canvas over `GlTextureProcessor` or bitmap overlay pre-encode |
| **Speed** | 1×/2× in some betas (not stable) | `ScaleAndRotateTransformation` + audio `Sonic` |
| **Compress / Quality** | Automatic via `VideoPlan` ladder (720p/480p/360p) + bitrate ladder | `VideoCompressor` already in NChat |
| **HD** | Same HD pill | Skip ladder |
| **Thumbnail** | Auto poster = frame at 0-1s, uploaded as `thumbnail_url` | `MediaPreparer.videoPoster` |
| **Duration cap** | Chat: plan decides `TooLong`; Status: 18s hard `400`, client pre-check `MAX_VIDEO_STATUS_MS` | Worker `status.ts:65`, `MediaClean` |

> Flow: pick video → trim handle editor → crop/mute/text etc → `Send`. Status path reuses same editor but enforces `≤18s`.

### 1.3 Common to both

- **Caption** field below preview (up to 700 chars status / 1024 chat) + privacy/audience chip.
- **Undo / Reset** single-level stack.
- **Send bar** shows progress (chunked upload) — already in NChat `StatusPost.Busy(progress)`.

---

## 2. NChat current state (2026-12-07)

| Area | File | What exists | Gap vs WhatsApp |
|---|---|---|---|
| Photo prepare | `core/util/MediaPreparer.kt` | EXIF strip, downscale `MAX 1600`, JPEG 85%, thumb 320/70%, inline 256/60 | No crop/rotate/flip/filter/draw/text/emoji/HD |
| Photo pick → send | `feature/chats/ConversationScreen.kt:469` | `MediaPreparer.prepare(uri)` auto, no editor | Must insert editor before upload |
| Status photo | `feature/status/StatusScreen.kt:997` | Same `MediaPreparer.prepare` | Same gap |
| Video describe/plan | `core/util/VideoPlan.kt` + `VideoCompressor.kt` | 720p→360p ladder, `Transformer` H264/AAC, `describe()` | No trim UI, no crop/rotate/mute/text, no user-controlled trim |
| Video pick → send | `ConversationScreen:458` `prepareVideo` | Auto compress via plan | No trim/crop editor |
| Status video | `StatusScreen:964` `videoDurationMs` + raw `readBytes()` | Duration check `18s` | No trim to 18s, no crop, raw bytes no compression ladder |
| Thumbnail | `MediaPreparer.videoPoster` | frame 0 CLOSEST_SYNC → JPEG 70% | Good — keep |
| Viewer | `StatusViewer.kt` | ExoPlayer+Cache, Coil photo | No filter preview needed |
| Upload | `NChatApi.uploadMedia` + `ChunkedUploader` 1 MiB parts resume | Done (`882b91f`) | — |

**Verdict:** Compression/exif/chunked infra is parity. **Missing entire interactive editor layer** — crop/rotate/filter/draw/trim/mute/text/emoji.

---

## 3. Parity plan — tools to add (WhatsApp 1:1)

### Phase A — Photo editor (P0, status + chat)

1. **Crop** — Free + 1:1, 16:9, 4:3, 3:2 presets; drag handles + 3×3 grid; pinch zoom/pan; output `Bitmap` via `Bitmap.createBitmap(src, rect)` + matrix scale. File: `feature/media/PhotoEditor.kt`.
2. **Rotate & Flip** — 90° CCW button + horizontal flip toggle; applied as `Matrix` before crop output. Persist in editor state.
3. **Filters** — 6 `ColorMatrix` presets: Original (identity), Pop (contrast+sat), B&W (sat 0), Cool (blue +10), Warm (red+yellow), Film (sepia). Slider for Strength 0-100 via `ColorMatrix` lerp.
4. **Adjust sliders** — Brightness (-50..+50), Contrast (0.5..2.0), Saturation (0..2) → composed `ColorMatrix`. Optional P1.

### Phase B — Video editor (P0)

5. **Trim** — Timeline strip (10 thumbnails via `MediaMetadataRetriever.getFrameAtTime` sampled `duration/10`), two handles draggable, min 1s, start/end labels. Export via `Transformer` `EditedMediaItem.Builder.setDurationMs(start,end)` + `ClippingConfiguration`. Status preset caps to 18s, chat to plan limit.
6. **Crop for video** — Reuse photo crop rect → `Presentation.createForWidthAndHeight` with `Effects` `Presentation` (Media3 `EditedMediaItem` effects). Export via same `Transformer`.
7. **Rotate for video** — Same `Presentation` rotation.
8. **Mute toggle** — `EditedMediaItem.Builder.setRemoveAudio(true/false)`.

### Phase C — Overlays (P1, shared)

9. **Draw / Doodle** — `Canvas` path list (color 8, width 4/8/12, undo). Rasterize to overlay bitmap, composite onto photo (direct) or video (burn via `GlEffect` or re-encode with overlay).
10. **Text overlay** — `BasicTextField` → draggable `Box` with color/font (sans/serif/mono) + background pill; rasterized.
11. **Emoji/Sticker** — Reuse existing `EmojiPicker` → draggable sticker view.

### Phase D — Polish

12. **HD toggle** — When ON skip `MediaPreparer` downscale / `VideoPlan` compression; upload original (still `MAX_BYTES` capped).
13. **Reset / Undo** — One stack of editor states.

---

## 4. Architecture

```
Pick URI
  → describe (Photo: decode bounds / Video: MediaMetadataRetriever)
  → PhotoEditorScreen(state: EditorState)
       EditorState { bitmap, cropRect, rotation, flip, filter, adjust, paths[], texts[], emojis[] }
       Toolbar: [Crop, Filter, Adjust, Draw, Text, Emoji] + [Rotate, Reset, HD]
       Preview: Box with Image + Canvas overlays + gesture detectors
       Actions: Apply → produce EditedBitmap (createBitmap + ColorMatrix + Canvas draws)
  → VideoEditorScreen(state: VideoEditorState)
       VideoEditorState { uri, duration, trimStart, trimEnd, cropRect, rotation, muted, ...overlays }
       Timeline: LazyRow thumbnails + RangeSlider handles
       Preview: PlayerView (ExoPlayer) seeking to trimStart
       Export: Transformer (clip + presentation + removeAudio) → temp file → PickedFile
  → PickedFile(bytes, mime, name, thumbnail) → upload (chunked if >1 MiB)
```

- New package `com.nchat.app.feature.media.editor`:
  - `EditorState.kt` — data classes
  - `PhotoEditor.kt` — Composables + bitmap ops
  - `VideoEditor.kt` — timeline + Transformer export
  - `ColorFilters.kt` — `ColorMatrix` presets
- Integration: `ConversationScreen.queuePreview` and `StatusScreen.prepare` open editor dialog before `deliverPicked` / `PickedStatusMedia`.

---

## 5. Implementation order (this branch)

- [x] Analysis doc (this file)
- [x] `ColorFilters.kt` + `EditorState.kt` — 6 presets, aspect presets, overlay models
- [x] `PhotoEditor.kt` — crop/rotate/filter UI + bitmap pipeline + Draw/Text/Emoji + HD/Undo
- [x] `VideoEditor.kt` — trim timeline + crop/mute/filter + Transformer export + Draw/Text/Emoji + HD/Undo + trim offer
- [x] Wire into `StatusScreen` + `ConversationScreen` (preview → editor → upload) — HD-aware, chunked upload retained
- [x] Tests: `MediaEditorTest` (crop rect math, filter matrix, trim clamp, NDC/GL matrix, palettes, overlay types) — 726 tests green
- [x] Trim offer WhatsApp-style — >18s status video shows Trim dialog instead of reject (maxDurationMs 18_000)
- [x] Video GlEffect burn — `VideoGlEffects.kt` (Crop NDC→`Crop`, rotate/flip→`ScaleAndRotateTransformation`, filter/adjust→`RgbMatrix` 16-float, HD→`Presentation`, draw/text/emoji→`BitmapOverlay`+`OverlayEffect`) burned on export via `Transformer`; follow-up `MediaEditorTest` expansion 8→29 tests (NDC/matrix/overlays)

**Done:** Phases C (Draw/Text/Emoji) + D (HD/Undo) + trim offer + video GlEffect burn. Parity achieved; see comparison matrix.
**Not in scope now:** Speed control, AI cutout, background blur (WhatsApp beta only).

---

## 6. Comparison matrix (after Phase A+B, target)

| Tool | WhatsApp Photo | NChat Photo (after) | WhatsApp Video | NChat Video (after) |
|---|---|---|---|---|
| Crop | ✅ Free+4 presets | ✅ | ✅ | ✅ |
| Rotate 90° | ✅ | ✅ | ✅ | ✅ |
| Flip | ✅ | ✅ | — | ✅ (bonus) |
| Filters 6 | ✅ | ✅ | — | ✅ |
| Adjust | ✅ 3 sliders | ✅ | ✅ | ✅ |
| Trim | — | — | ✅ handles | ✅ |
| Mute | — | — | ✅ | ✅ |
| Draw | ✅ | ✅ (P1) | ✅ | ✅ (P1) |
| Text | ✅ | ✅ (P1) | ✅ | ✅ (P1) |
| Emoji | ✅ | ✅ (P1) | ✅ | ✅ (P1) |
| HD | ✅ | ✅ | ✅ | ✅ |
| Duration cap | — | status 18s | 18s status / ~5m chat | same |
| Chunked upload | — | ✅ 1 MiB | — | ✅ |

`—` = not applicable; `✅` = parity achieved.
