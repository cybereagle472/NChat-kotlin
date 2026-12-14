# Approved chat performance fixes — 2026-12-14

Branch `arena/49b46962-nchat-kotlin`, source base `09ede0e`. Owner explicitly approved C1-C3 after the focused audit. Android-only changes; no backend/schema/dependency/version/signing changes. No push, merge, release or deployment.

## Changes

- `ConversationScreen.kt`: track previous newest stable identity and known message identities when deciding to follow new traffic. A historical newest-own message alone no longer forces animation to the bottom. Removing the newest message must not classify an older own message as a new send. Prefer clientMessageId to preserve identity during send reconciliation. Existing initial/unread/focus positioning remains.
- `ConversationTimeline.kt`: pure follow-decision helper; per-build local-day label cache using one reusable Calendar and era/year/day-of-year keys. It does not use UTC 24-hour buckets or retain private messages in a global cache.
- `ConversationScreen.kt`: use the per-build label cache around existing TimeFormat.daySeparator. Formatting output remains delegated to the existing formatter.
- `MessageBubble.kt`: idle voice rows no longer instantiate MediaPlayer just because a local file exists. Playback demand enables allocation on the same Compose/main-thread path; the pending playback effect now also observes player availability. Error handling clears demand, releases the failed player on disposal, and permits retry. Existing asynchronous preparation, speed, seek, pause, exclusive-playback, and disposal logic is retained.
- `ConversationTimelineTest.kt`: six regression tests for follow decisions, deletion, local-day reuse, DST/year boundaries, and a 300-message synthetic workload.

## Verification

- Full curated JVM suite after changes: **488 tests, 0 failures** (previous baseline 482/0).
- Regression sensitivity check: temporarily substitute the previous newest-is-mine follow condition and uncached label behavior. Focused suite: **16 tests, 5 expected failures**. Corrected source restored automatically, then focused suite rerun: **16 tests, 0 failures**.
- Same-day 300-message workload: uncached formatter callback count **300**, corrected count **1**. This is an operation-count comparison, not a latency benchmark or a device allocation trace.
- `git diff --check`: clean.

## Limitations and remaining gates

There is no Gradle wrapper, Android SDK/device or adb available in this sandbox. The JVM harness does not compile the changed Android Compose screen/voice-player code. Full Android build, lint, instrumented viewport and native MediaPlayer lifecycle tests have **not** run. Do not call the patch release-ready or claim measured jank/startup improvements.

Before release: validate chat initial positioning, notification focus, unread jumps, prepend while newest is mine, new send/reconciliation and incoming traffic while browsing; rapid voice taps, prepare/pause/retry, switching notes, seek/speed, navigation during preparation, offline notes; DST/date labels; capture comparable chat-open and mixed-media scroll traces on the target phone. In particular, viewport-follow behavior still needs device checks around layout timing and large updates. No blanket claim of WhatsApp parity is warranted.

The day cache is rebuilt per timeline build and captures that build's local timezone; it introduces no persistent timezone cache. Existing screen-level behavior for midnight/timezone changes without any state emission is unchanged and remains a separate concern.

## Rollback

Revert the isolated C1-C3 source/test changes; no stored-file format or network contract changes require migration. Earlier prompt corrections and audit documents are independent. Next gate is Android build/device verification, followed by owner approval for any push/release.

## Subsequent CI validation and owner-only download

Owner authorized commit/push and an unpublished web-download APK, explicitly forbidding a version increase or rollout to everyone. Source commit `6472e0d7d73abbb4de8553c47cb1650e5c64203d` pushed only to the assigned branch.

- Build NChat APK: https://github.com/cybereagle472/NChat-kotlin/actions/runs/49326515468 — success. Full Android unit-test step, signed release build, version/signature/content verification passed. Both public publish steps were skipped.
- Encryption tests on Android: https://github.com/cybereagle472/NChat-kotlin/actions/runs/49326526248 — success (API 34 emulator). This is the existing workflow, not logged-in chat scrolling/voice device QA.
- Unpublished draft verified with isDraft=true, isPrerelease=true and one uploaded `nchat-ui-lab.apk` (28,781,831 bytes): https://github.com/cybereagle472/NChat-kotlin/releases/tag/untagged-89e5653c04db38977a8e . Requires owner GitHub access; do not publish this draft.
- Version remains 1.0.116 (124); version.json and app/build.gradle unchanged from base. No merge, Worker deployment or stable APK replacement. Real-phone chat/voice tests and measured speed comparison remain outstanding.

This supersedes the earlier missing-Android-build gate only; lint and actual logged-in viewport/playback QA have not been established by these checks. Because this APK uses the same version and production identity, the owner should install over the current app if Android allows it, never uninstall/erase data to force installation. If the installed version is newer or Android rejects installation, stop and report that rather than risking local keys/history.
