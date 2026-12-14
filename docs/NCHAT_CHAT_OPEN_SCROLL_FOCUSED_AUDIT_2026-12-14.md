# Focused audit: chat opening and scrolling

2026-12-14 • source HEAD `09ede0e` • branch `arena/49b46962-nchat-kotlin`

## Scope and evidence

Owner reports chat opening and scrolling feel substantially less instant/smooth than WhatsApp. This is valid user-experience evidence, not a frame-time measurement. This follow-up traces the specific chat paths, replacing generic startup/Status work as the immediate priority. No source code was changed. No physical device, Compose compiler stability reports, or Android traces are available here. The earlier 482/0 JVM result remains the correctness baseline; it is not rerun or represented as a frame-rate test.

## C1: Auto-scroll responds to history changes as though the user sent a message

**Source-confirmed control-flow defect; user impact not reproduced on device. Provisional P1 investigation priority for scroll correctness.**

`app/src/main/java/com/nchat/app/feature/chats/ConversationScreen.kt:621-635`: effect keys are `timeline.size, typingRow`. After initial positioning, the condition is `atBottom || messages.lastOrNull()?.isMine == true`, followed by `animateScrollToItem(last)`.

The second condition means **the newest message happens to be mine**, not **I just sent a new message**. Loading an older page changes timeline size while the newest message can remain mine. The code then requests animation toward the bottom even when the reader is browsing older messages. A typing-row change can meet the same condition. This is a direct mismatch with the nearby comment promising not to yank the viewport away.

Proposed correction: distinguish initial positioning, prepended history, appended messages, and typing-only changes using stable message identity; follow a new outgoing message, or a new incoming message when the reader was parked at the bottom. Capture the pre-update viewport intent rather than relying solely on post-layout `canScrollForward`. Coordinate explicit focus/unread jumps with this policy. Do not change chronological order or pagination contracts.

Tests: prepend while newest is mine/theirs; incoming while browsing/at bottom; newly sent pending message and server reconciliation; typing-only change; deletion; unread marker; notification focus; short history; stable viewport after pagination. A pure decision-policy unit test can cover intent, but Compose/device tests must verify actual viewport behavior. Rollback: revert only policy integration and helper/tests.

## C2: Voice rows allocate native players during composition

**Source-confirmed resource creation; cost unmeasured. Provisional P2.**

`MessageBubble.kt:1142-1170`: each voice row with a local file creates `MediaPlayer()` in `remember(filePath, generation)` and releases it in `DisposableEffect` disposal. Preparation is already deferred until playback (`setDataSource` and asynchronous preparation in the tap path near 1304); do not incorrectly describe this as eager audio decoding.

Scrolling local voice messages into and out of composition can create/release native player instances even when the user never taps Play. This is a plausible source of composition/resource pressure, not proven frame jank.

Proposed correction: measure player allocations and frame timing on a voice-heavy conversation, then create the player on playback demand rather than row visibility. Preserve exclusive playback, seeking before download/preparation, retry generation, playback speed, completion, cancellation and disposal. Do not move MediaPlayer calls between threads without a consistent Looper/thread ownership design. Tests must cover rapid taps, navigation/disposal during preparation, switching voice notes, errors and offline playback. Rollback: isolated voice-player lifecycle patch.

## C3: Per-message calendar work repeats on every timeline rebuild

**Source-confirmed repeated formatting; cost unmeasured. Provisional P2.**

`ConversationScreen.kt:589-591` memoizes the full timeline by message list and unread marker. `ConversationTimeline.kt:buildTimeline` calls `dayLabel(timestamp)` for every message. `TimeFormat.daySeparator` → `dayDistance` allocates two local Calendars plus two UTC GregorianCalendars per call, with additional formatting for older dates. Thus a 300-message timeline build invokes 300 day-label calls, with at least 1,200 calendar constructions along this path. This is a source operation count, **not measured allocation bytes or milliseconds**. Lists can grow while paging; the 300 disk-save cap does not prove a fixed on-screen limit.

Receipt/reaction updates that produce a changed message list can rebuild this timeline, even if day boundaries do not change. Ordinary scroll alone does not necessarily rebuild it; avoid that claim.

Proposed correction: measure timeline construction separately from rendering, then share a per-build reference date/timezone and reuse labels by local calendar day. Preserve DST, timezone, locale, day separators, unread positioning and sender grouping. Avoid dividing timestamps by a fixed 24 hours as a local-day key. Existing `remember` keys also need consideration for midnight/timezone changes; do not introduce a permanent global cache. Tests: same-day formatting work count, multiple dates, DST transitions, midnight, timezone changes, locked messages and grouping. Rollback: formatting/timeline-only patch.

## C4: Compose skippability is unverified, not established by comments

`MessageBubble` receives `mentions: List<String>` and multiple poll callbacks created inside the item body (`ConversationScreen.kt:862 onward`). With this compiler configuration, ordinary collection stability and callback captures need compiler reports before saying unaffected rows are skipped. `Message` is annotated Immutable, but that does not automatically prove all parameters at the call site are stable. A comment saying “skippable” is not evidence.

Proposed first step: collect Compose compiler stability/skipping reports and recomposition counts during receipt/typing/selection updates. Only then isolate row state or stabilize specific parameters. Avoid blanket Immutable annotations on mutable values and avoid speculative broad rewrites. Existing remembered media/view-once callbacks capture message objects by ID alone; any callback changes must also preserve current message data rather than retaining stale snapshots.

## Chat-open path: what is already correct and what remains unknown

`ConversationViewModel.messages` calls repository.conversation; `RemoteChatRepository.kt:699-738` restores cached messages on IO before requesting network data on first access. Security refresh uses IO (`1116-1120`). There is no evidence here of a mandatory server wait before rendering cached chat history. Do not remove encryption/security checks or replace this with fake/optimistic history.

The list starts at default index zero and initial positioning happens in a later effect (`ConversationScreen.kt:597-635`). This makes initial layout/positioning worth tracing; it does not prove visible flicker or that it dominates open time. Focus/unread and auto-scroll effects must be evaluated together, not independently rewritten.

The screen subscribes to messages, chats, groups, friends, blocked users, stars, pins, polls and security flows. Their actual update frequency and scope of recomposition were not measured. Timeline formatting, first-row composition/image requests, first-use sealed-store initialization, and initial scroll positioning all need trace spans to identify the first-frame/usable-frame bottleneck. `SealedState` synchronously loads in its constructor; lazy first access must be traced rather than asserted to happen on every chat open.

Photos already have fixed display constraints, remembered requests, stable cache keys and no crossfade (`MessageBubble.kt:850-895`), but use SubcomposeAsyncImage. Subcomposition is an investigation candidate, not sufficient reason to replace working offline/error UI. Voice rows have the more concrete resource issue above.

## Recommended order and approval boundary

1. **C1: targeted scroll-intent correction with tests.** Most concrete correctness issue in the requested journey. Acceptance: loading history never animates to the bottom merely because the newest message is mine; legitimate send/follow/focus behavior preserved.
2. **C2: measure then defer voice-player allocation.** Acceptance: no player created just for displaying an idle voice row; full playback lifecycle passes; device scroll comparison required before claiming smoother frames.
3. **C3: measure then reduce repeated day formatting.** Acceptance: same timeline output with fewer formatting operations and lower same-workload build cost; no date/timezone regression.
4. **C4/open tracing: evidence before broader composition changes.** Infrastructure edits or new dependencies need explicit approval. No new dependency is currently proposed.

All work stays Android-side, $0 hosted cost, no API/schema/Worker changes, no version/signing/release changes. Quantitative device targets must be set from a real baseline, not invented now. No competitor architecture claim or guaranteed WhatsApp parity is made.

**STOP: these specific implementation tasks have not yet been approved.** The owner's “go ahead” authorized the focused investigation described in the preceding response, not a release or blanket rewrite. Ask approval for C1-C3 individually or together as clearly scoped tasks. Push, merge and deployment remain separate.
