# Status recovery fixes and first-draft chat rollback

## Owner direction

Owner reports calling errors after the first draft, blank text Statuses, video loaders/playback failures, and missed Statuses when phone B reconnects after A posted. Owner requests removal of first-draft changes, retention of second-draft own-media caching, and an unpublished APK. Same version 1.0.116 (124); no merge/public rollout/backend deployment.

## Exact rollback

Restored ConversationScreen.kt, ConversationTimeline.kt, MessageBubble.kt and ConversationTimelineTest.kt to `09ede0e`. This removes all three first-draft changes (auto-follow policy, lazy voice-player allocation, per-build date-label cache). The second-draft own-Status cache seed, atomic media publication and independent photo-thumbnail loading remain. No calls/WebRTC source or contracts changed. The reported calling regression is not independently reproduced; removing the suspected patch is not proof that calls are fixed.

## Android Status corrections

- Video cache resume previously rounded a plaintext prefix using encrypted header/tag/record offsets. It now rounds to plaintext chunk boundaries (or 16-byte boundaries for legacy format); a complete final partial chunk remains intact. The previous formula could corrupt the resumed prefix/next-record offset.
- Video DataSource.open now reports remaining requested length after seeks instead of total file size. Failed-open descriptors are closed when Media3 calls close.
- Status key fetches now respect the Worker's existing limit of 100 ids per batch; previously a large feed could send one rejected request. No server/API changes.
- Feed refresh on connection is retained and gets one bounded delayed catch-up after handshake (cancelled on disconnect); device online transition also triggers refresh with a nonempty cached feed. No perpetual reconnect poll was added. Home's existing connected trigger no longer depends on an empty Status list.
- A successful friends-feed response no longer gets discarded solely because the own-status request failed; previous own rows are retained on that partial failure. A failed feed still preserves the last good feed.
- Undecrypted text Statuses now carry an explicit key-pending state, display an honest waiting message, and do not auto-advance or submit a viewed receipt as if content had rendered. This makes missing keys visible; it does NOT reconstruct a missing server envelope or lost author key. Existing bounded key retries remain.

## Verification and limits

Local curated JVM suite: 491 tests, 0 failures (test count drops because six first-draft chat tests were removed). New crypto/plaintext-prefix tests cover partial record recovery and exact reconstructed content, seek lengths, EOF and invalid positions. Source contracts cover reconnect triggers, batch sizing and pending-text visibility/receipt gating; they are not behavioral network/device tests.

User symptoms may have more than one cause. Real two-phone offline→online delivery, text decryption and actual progressive playback remain required. No production schema, envelope availability, auth/range responses, phone logs or calling error logs have been inspected. Do not claim all blank texts or calling/video failures are resolved solely from source tests. If required E2EE data is absent on the live backend, an APK cannot invent it; investigate separately without weakening encryption or deploying silently.

Cost: no new service/dependency. One extra full refresh per socket reconnection plus online-transition refresh; bounded to reconnection, not idle polling. Actual production free-tier headroom remains unmeasured. Existing snapshot/account guards, privacy checks, chunk authentication, Range-response validation, cache budget, expiry and deletion behavior are preserved.

Phone checks for the new unpublished draft: calls both directions; new text/photo/video on A with B online; then B offline during A posting followed by reconnect while the app stays open; repeat with app background/resume. Also test own media immediately and offline, video reopen/seek, and deletion. Report the exact error/toast or waiting message if failures remain. Do not uninstall/erase app data to force installation.

## Private APK validation

Source `98493b55ec9143e3b3b72d97c597c4ae8740da8e`:
- Android unit tests + signed APK/version verification: https://github.com/cybereagle472/NChat-kotlin/actions/runs/49522075708 — success. Public R2/latest release steps skipped.
- API 34 emulator: https://github.com/cybereagle472/NChat-kotlin/actions/runs/49522089627 — success, 382 tests, 0 failed/skipped; sign-in-screen launch smoke test. Not a logged-in two-phone Status or call test.
- Verified unpublished draft: https://github.com/cybereagle472/NChat-kotlin/releases/tag/untagged-ed6b04e519b0393dc1a7 ; uploaded `nchat-ui-lab.apk`, requires repository-owner GitHub access.
- Regression sensitivity: substituting old wire-size prefix and total-object open-length behavior made 3 of 13 focused crypto/stream tests fail; corrected source restored. Full green 491/0 preceded this simulation; repository verified clean afterward.
- Chat files match pre-first-draft base exactly. Version/build files, Worker and call implementation unchanged from base. Owner must still verify actual calls and fresh two-phone Status flows; missing-key waiting UI is not a claim that a lost key was recovered.
