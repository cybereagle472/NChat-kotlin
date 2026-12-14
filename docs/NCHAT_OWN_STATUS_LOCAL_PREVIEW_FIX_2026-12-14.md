# Own uploaded Status: local-preview handoff fix

## Owner scope

Owner reported own photo/video Status showing a loader and downloading again after successful upload. Explicitly approved fixing this path and another unpublished phone-test APK. Current branch only; version stays 1.0.116 (124); no public rollout, merge, Worker, API, schema, dependency or signing changes. Earlier chat fixes remain included.

## Findings and corrections

1. `RemoteStatusRepository.postOneMedia` previously detached the cache seed into `scope.launch`, returning the created row before local bytes were necessarily ready. It also obtained context indirectly via ServiceLocator despite already owning context. It now awaits the seed using repository context before returning to `insertOptimistic` and upload Idle. It uses the exact prepared plaintext bytes, including audio removal for muted videos. It does not redownload the uploaded object.
2. `StatusMediaStore.seed` previously wrote directly to the visible media file and swallowed write failures. `CompleteMediaSeed.write` writes temporary content, renames it, and publishes the completion marker last. Temporary files are cleaned on failure, and a failed media replacement preserves previous media bytes. This is not a two-file crash-atomic transaction: failure after media publication may leave complete bytes without completion metadata, requiring normal fallback. It never marks a partial seed complete.
3. `StatusPhoto` previously awaited optional thumbnail retrieval before reading full content, including an already seeded local full photo. The optional poster now has its own effect and cannot delay the full-photo read. Existing key gating is preserved; ciphertext is not passed to image/video decoders.

Seed I/O remains on Dispatchers.IO. Cache lifetime, 200 MB LRU bound, deletion and session wipe remain unchanged. A cache is not permanent storage: eviction, system cache removal or full disk can still prevent offline viewing. Seed failure is logged; it does not falsely mark an already server-accepted upload as failed or encourage duplicate posting. Cancellation is rethrown. Local preview is awaited before upload-success presentation, not a guarantee against a separate realtime feed exposing a server-created row during that handoff.

Video already uses SealedVideoSource, which checks the completion marker before making network requests. This patch fixes reliable publication of the source file and marker; no video encryption format changes were needed.

## Tests and build

- Final local curated JVM suite: **492 tests, 0 failures**.
- New pure file tests: exact seeded content/completion marker; failed rename preserves previous bytes, no marker, no temporary leftovers.
- New source contracts: seed awaited (no detached launch), observable cache error/cancellation, full-photo and thumbnail effects independent.
- Regression sensitivity: those two source contracts fail against previous repository/viewer code (23 tests, 2 expected failures); corrected files restored with a clean working tree.
- Android build source: `703678282d9bb14865686597c187bdd246158649`.
- Build/unit/APK signature+version checks succeeded: https://github.com/cybereagle472/NChat-kotlin/actions/runs/49331534105 . Public R2/latest publishing steps skipped.
- API 34 emulator run: https://github.com/cybereagle472/NChat-kotlin/actions/runs/49331552717 — success, 379 tests/0 failures/0 skipped and sign-in-screen smoke launch.
- Verified unpublished draft with uploaded `nchat-ui-lab.apk`: https://github.com/cybereagle472/NChat-kotlin/releases/tag/untagged-41c4ee9fdf99076099b4 . Requires owner GitHub access. Do not publish this draft.

Source contracts establish wiring, not behavioral upload ordering on Android. No real-device time-to-first-frame or network request measurement was collected. No millisecond or WhatsApp parity claim is made.

## Phone acceptance check

Install this draft over the existing app, without uninstalling or clearing data. Upload a new photo and a new video. As soon as posting finishes, open each. Then enable airplane mode and open each again. Repeat after closing/reopening NChat. Also test a muted video, failed upload retry, and deletion. A brief local decoder/player startup indicator may remain; a fresh network download should not be needed when the seed succeeded and remains cached. If installation is refused, report the exact message rather than erasing local keys/history.

Rollback: revert this isolated source/helper/test patch; no data migration required. No permission to merge, publish or raise the version is implied by phone-test approval.
