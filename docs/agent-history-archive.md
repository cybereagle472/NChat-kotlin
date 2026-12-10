> **ARCHIVE — not current truth.** Read `../agent.md` (§0 Rules 1–16, §1–§2, and Chapter 18's active permission-gated ledger) for current rules and status; live code and current `agent.md` always win over anything here.
>
> **What is preserved here (WP-01, 2026-12-10):**
> 1. **Primary verbatim block (immediately below):** the exact `agent.md` on `main` at `f22a772e0ff809363f77a9cc59d71178154d6475` when the Dec 10 remediation began — **3,869 lines, 734,549 bytes, SHA-256 `d475cedccfe730591825f8c57556ce1c707b11a0c66e97dd3fd8160b2941c34d`** — embedded byte-for-byte with zero edits (its §0 still says `1.0.78 (86)` / Rule 14 pre-Worker-updater; lines 114–3868 are the shared append-only history through PR #129 `beb77d0c`). The same bytes remain in git at `f22a772e:agent.md`.
> 2. **Verbatim addendum at the end:** PR #130's pre-restructure refresh (`302806a9` / `ea1c6425`, 3,884 lines, 2026-12-05): exact **lines 1–113** (§0–§0.2 refreshed to `1.0.91 (99)` / private repo / Hibernation / re-verified §0.2 statuses) and **lines 3869–3884** (its closing `### §0 refreshed to match 1.0.91…` entry). Its lines 114–3868 are line-for-line identical to the primary block above, so they are not duplicated; every non-blank line of that 3,884-line file is preserved verbatim here, and the full file is also in git (`302806a9:agent.md`, `docs/agent-history-archive.md` at `28027c2d`).
>
> Consult this file only when investigating history. Never edit the preserved blocks; new truth goes in `../agent.md`.

---

# agent.md — NChat permanent engineering memory

## 0. Direction — read this first (set by the owner on 2026-11-11)

This block outranks everything below it. Older text below may say that the Cloudflare backend is in `nchat-friends`, that the Worker is a “read-only reference”, that `nchat-friends` is “outside this work”, or that Phase 1 is “finished”. Where it does, this block is right and that text is history.

| Part | Where its code is | Do the app's users depend on it? |
|---|---|---|
| Android app | this repository, `app/` | Yes. **Released as 1.0.78 (86) on 2026-11-27, on the owner's word** — the first version every installed app is offered since 1.0.77, and the first with end-to-end encryption. This line reaches `main` only with that release. **What pull requests #100 and #101 brought has not been seen on a phone; the owner tests it later** (the entries of 2026-11-27 at the end of this file). Before it, four builds of different code carried the number 1.0.77: the one users had, and the release files of 2026-11-24, of #100 and of #101 |
| Cloudflare backend — Worker, D1 (database), R2 (files), Durable Object (live events) | this repository, `worker/`, since 2026-11-11 | Yes. It is the only backend the app talks to, and it runs on the owner's Cloudflare account |
| Rust backend | this repository, `server/` | **No.** It runs nowhere. It is a second implementation of the same API |

**Rules for every agent**

1. **Work only in this repository**, `cybereagle472/NChat-kotlin`. The owner has said so more than once. Do not propose work in `cybereagle472/nchat-friends`, do not send the owner there, and do not make anything depend on it. It holds the old web client and the old copy of the backend; the owner does not need it.
2. **“The backend” means `worker/`.** A change reaches the app's users only when it is in `worker/` *and* Cloudflare has deployed it. A change in `server/` reaches nobody.
3. **Put no effort into `server/` (Rust)** unless the owner asks for exactly that. On 2026-11-10 three turns of Phase 1 went into it and protected no user. Its tests are still worth reading: they describe, case by case, how `worker/` should answer.
4. **Say which part a piece of work touches, in plain words, before starting and when reporting.** The owner owns the product and is not a backend engineer. Say “the Cloudflare backend, the one your app uses”. Say first whether the work reaches users. Never call a phase finished unless it is finished in `worker/` and deployed.
5. **Phase 1 (critical security) in `worker/`: the code has landed and is deployed; verification and residual-risk sign-off remain.** PR #92 (partial: profile/group privacy, personal-room realtime, media sign-in) was merged 2026-11-22 as `0ea52f9e32c806ffd1ccd720282bd76fd87d0743`, build succeeded 05:10:56 UTC. The full remediation — per-file media authorization with trusted-reference provenance, status/DM/group/call authorization, credential and action rate limits, CORS removal, stored admin role, input and body-size bounds, safe media responses, write-time race guards, dependency refresh — was merged as PR #93 on 2026-11-23 at 03:15:57 UTC (`b0cf659e615c2700542c8cea37bf5a825b9002be`); its `Workers Builds: nchat-friends` check succeeded at 03:16:31 UTC, so it is live. The owner reported applying migration 0006 in the production console (PR #93 body); live probes on 2026-11-23 found `/health` answering, `/auth/check-email` gone (the #93 marker), and media/search refusing without a token. Before Phase 1 may be called finished: the owner's post-deploy app check (sign-in, chat, photo, voice, search) and the residual-risk decisions in the 2026-11-23 entry at the end of this file. Phase 2 (§33) is next after that. The first Cloudflare build succeeded and the owner has replaced `JWT_SECRET` (rules 6 and 9). The owner confirmed Search (Find) passes on 2026-11-22; the owner also confirmed only the Android app uses NChat (§33).
6. **A merge to `main` that changes a file under `worker/` is a deployment to every user.** Since the evening of 2026-11-11 Cloudflare builds the backend from this repository: the owner connected the Worker's build to `cybereagle472/NChat-kotlin` (branch `main`, root directory `worker`, deploy command `npx wrangler deploy`, watch path `worker/*`; §27, “Cloudflare connected to this repository”). Tell the owner so before merging anything that touches `worker/`. **And a merge that brings 20 commits or more deploys the backend whatever it changes** (learnt on 2026-11-25; the entry "PR #99 merged — and the backend was deployed again…" near the end of this file): Cloudflare does not look at the watch path for a push with 20 or more commits, with 3,000 or more changed files, or with none. Count before asking for a merge — `git rev-list --count origin/main..HEAD` — and the commits with which CI stores its failure logs count too. The result of a build is the check `Workers Builds: nchat-friends` on the commit. No agent has access to the Cloudflare account: an agent sees that check, never the build log. The first build from this repository succeeded: PR #91 merge commit `c2b3e7c`, check `Workers Builds: nchat-friends`, 2026-11-11 17:47:07 UTC (§27, §36). Verify the check after every deployment; a merge alone does not prove a later build succeeded. *Until that evening this rule said: deploying does not work; Cloudflare is connected to `nchat-friends`, and every build since 2026-11-03 05:09 UTC has failed.*
7. **Do not change these in `worker/wrangler.toml`** without the owner's explicit instruction: `name = "nchat-friends"` (the live Worker's name and with it its address — another name creates a second, empty backend), the D1 `database_name` and `database_id`, the R2 `bucket_name`, the Durable Object binding and its `[[migrations]]` tag, and `PUBLIC_API_URL`. **The same holds in the Cloudflare dashboard, and the owner has to be told in so many words:** on 2026-11-11 the owner renamed the Worker there to `nchat-kotlin`. The address changed with the name and the old address stopped answering, so the installed app had nothing to reach, until the name was set back (§27, “The rename of 2026-11-11”). The name is part of the address that is built into every installed app and stored in front of every media file. It says nothing about which repository the code is in.
8. **Run nothing against the live account** — no `wrangler deploy`, `wrangler d1 execute --remote`, `wrangler secret put`, `wrangler r2 …` — and never ask the owner for Cloudflare passwords or tokens. **The owner has no PC and no terminal: a phone and the Cloudflare dashboard, nothing else. Never hand the owner a `wrangler`, `npx` or any other terminal command, and never offer one as an option.** The owner can do two things: tap in the dashboard, and say "merge" (a merge to `main` is the deployment, rule 6). A change to the live database is applied by the owner in the dashboard's D1 console (D1 → `nchat-db` → Console): give the SQL itself in the chat, in code blocks, one statement per block, without comments, safe to run twice where SQL allows it (`IF NOT EXISTS`), then one check query and the result it must show. Say what it does, and whether it may be run before the deployment. *Until 2026-11-24 this rule ended "give the exact command and say what it does". Agents then gave `npx wrangler d1 execute …` for 0007, for 0008 and for 0009, although the owner had said on 2026-11-23 that there is no PC — it is recorded in the backup entries near the end of this file, where no agent reading the rules would look. The owner had to say it again each time.*
9. **The owner replaced `JWT_SECRET` on 2026-11-11.** The app subsequently asked for sign-in again, confirming the new secret is live according to the owner. Rotation signed existing users out; the backend has no password reset, so §27 describes the manual recovery for a user locked out. Never record the secret itself.

10. **Keep this block true.** When Cloudflare is connected to this repository, when a build succeeds, when Phase 1 lands in `worker/`, change the rules above in the same commit.

11. **The owner's security-design mandate (set 2026-11-23) — standing, for every agent.** The owner's instruction, quoted: *"Design the NChat app like it must survive all types of old/modern cyberthreats gracefully and professionally. It must be super protected as much as possible. Also it should work on latest Android versions too, without making problems in the future."* Treat it as a requirement on every piece of work, not an aspiration:
    - **Threat-driven by default:** every feature lands with its abuse cases considered (injection, broken authorization/IDOR, rate limits, secret handling, crypto misuse, replay, downgrade). Fail closed, validate at the boundary, least privilege, never trust client input.
    - **Never weaken the E2EE program** (Signal-protocol structure, P-256 primitives, private keys only on the device, the server never sees private key material or message content) for speed or convenience. Protocol math ships only with red→green tests.
    - **No security debt:** no known-vulnerable dependencies, no secrets in the repository, logs, or chat, no "temporary" auth bypasses, no untested crypto. Security debt counts as bugs under the owner's quality contract.
    - **Old and new Android, both:** keep `minSdk` (24) genuinely working — no API-33+-only cryptographic primitives without a tested fallback (this is exactly why P-256 was chosen over X25519, §15) — while keeping `targetSdk`/`compileSdk` current and adopting each new Android release's platform requirements promptly, so the app never becomes fragile or uninstallable on new OS versions and never accumulates deprecated-API debt.
    - **Future-proof the wire:** versioned envelope formats, algorithm agility (never hard-code a protocol so deeply it cannot be upgraded), additive-only database migrations, and a deprecation path for anything introduced.
    - **Verification bar for anything security-relevant:** red→green tests, full suite + typecheck, CI green, and an explicit security review of auth/crypto/input code before merge — the same standard used for the key-infrastructure batches of the E2EE program.

12. **Ask the owner in plain words, with an example of what each answer leads to** (the owner, 2026-11-24: *"I don't understand what you're asking… I'm confused ask me simply with examples"*). "Shall I merge pull request #98? The backend goes live" was not understood. "Do you want me to publish the new app now? Yes: in about ten minutes the new app is on the download link and you can install it on your two phones. No: nothing changes" was answered at once. The same holds for every explanation: say what the owner will see on the phone, in the words the screen uses. When the owner names a phase by a letter (A–R), it is a phase of `NChat_Master_Prompt.txt` §6, in the root of this repository. **And keep a reply short enough to act on** (the owner, 2026-11-27, about a reply with three topics, what the competitors do, links and three questions: *"Listen i didn't understand what you said what you want and what should i do"*): first what the owner has to do, as numbered steps; then what was done, in a few sentences with one example; at most one question. No comparison with other apps and no links unless the owner asks for them. The detail belongs in this file.

13. **The owner's standing decisions about the product — do not reopen them, and do not build against them** (each is the owner's word; the entry of that date has it).
    - **One phone per account stays** (2026-11-27: *"one acc per phone is also ok for privacy 🔏 keep it as well as it is"*). No linked devices, no multi-device.
    - **The battery question stays as it is** (2026-11-27: *"Keep the battery option as it is"*). The change planned for the version bump — asking from the home screen — is off.
    - **The version is raised when the owner says so, and only then** — `app/build.gradle` and `version.json` together; it is the moment every installed app is offered the new one, and a merge without it never shows in the built-in update ("You are on the latest version."). **For 86 / 1.0.78 the owner said so on 2026-11-27** (asked "…the built-in update only shows a new version if I also raise the version number to 1.0.78. Do you want that now?", answered "Yes, raise to 1.0.78"), **without having tested what pull requests #100 and #101 brought:** *"these features untested by me I'll test them later"* (the entries of 2026-11-27 at the end of this file). The next raise needs the owner's word again.
    - **The QR code and the backup stay as they are; no backup that makes itself** (2026-11-25).

14. **The repository must stay public until the app no longer takes its updates from it. Tell the owner so in so many words.** Every installed app asks two addresses of this repository without signing in — they are in the updater since 2026-11-04 (`4f09d99`), and 1.0.78 has them too: `https://raw.githubusercontent.com/cybereagle472/NChat-kotlin/main/version.json` ("is there a new version?") and the release file that `version.json` names (`https://github.com/cybereagle472/NChat-kotlin/releases/download/…`). On a private repository GitHub answers "not found" to both: "Update available" never comes again, Settings ▸ "Check for updates" says "Couldn't check for updates. Try another network or open the release page in your browser.", and no repair can be sent through the app. **The owner wants the repository private** (2026-11-28: *"anyone can access and steal my source code which i don't want never ever"*) **and can flip that switch alone, on the phone** — as the owner renamed the Worker on 2026-11-11 (rule 7), with the same kind of result. The names are part of those addresses too: do not rename the repository or the account without checking what the addresses then answer. What has to come first, what else being private changes (the minutes of GitHub Actions; the signing key, which has been public as long as the repository), and what was proposed, are in the entry "The owner asks: can a version be taken back, and can the repository be private?" at the end of this file. Change this rule in the commit that makes the app independent of the repository.

15. **Strict $0.00 cost mandate — do not spend a penny right now (set by the owner on 2026-11-29).** The owner's instruction: *"cost because i don't wanna spend a penny right now."* Treat **$0/month out-of-pocket** as a hard engineering constraint across every design, architecture, backend, CI, and product decision until the owner explicitly approves a paid service:
    - **Design strictly inside our existing free-tier assets** (§0.1 below): Cloudflare Workers Free, D1 (`nchat-db`), R2 (`nchat-media`, `nchat-backups`), SQLite-backed Durable Objects (`RealtimeRoom`), Cloudflare Realtime TURN/SFU free allowance (1,000 GB/month shared egress), GitHub Actions free allowance, and direct APK distribution (no $25 Google Play fee, no Firebase/FCM, no Supabase, no paid email/SMS/push SaaS).
    - **Check cost & free-tier headroom before proposing any feature:** explicitly estimate D1 rows read/written, Worker 10 ms CPU ceiling, R2 storage/Class A/B ops, Durable Object duration (GB-s) & requests, TURN egress, and GitHub Actions minutes/artifact storage.
    - **Guard existing free-tier hot spots:** do not add polling loops, unnecessary D1 writes, orphaned R2 blobs, or heavy per-request CPU work on the Worker; prioritize migrating `RealtimeRoom` to the **Cloudflare WebSocket Hibernation API** (currently burning active DO duration GB-s on every open socket) and slimming down CI workflows before the repo ever becomes private (where Actions drops from unlimited to 2,000 min/month + 500 MB artifacts).
    - **Never introduce a paid dependency or surprise overage:** if an idea would exceed a free limit or require a credit card/paid tier, say so plainly upfront and present the `$0` alternative first.

16. **Mandatory pre-work & safe engineering protocol for every new AI agent (set by the owner on 2026-11-29).** Never jump straight into editing code blindly. Before modifying any file, every new AI agent MUST complete these six steps in order:
    1. **Analyze the goal and verify the live codebase first:** Read §0, §0.1, §0.2, the latest chronological entries at the end of `agent.md`, and `NChat_Master_Prompt.txt`. Then inspect the actual source files (`app/`, `worker/`, `worker/migrations/`, `.github/workflows/`, `version.json`, `app/build.gradle`) to verify real behavior — never trust stale comments or outdated earlier sections (§§1–36) without checking the code.
    2. **Audit available assets and $0 cost impact (Rule 15):** Check how the requested work fits our real Cloudflare stack (`nchat-friends` Worker, `nchat-db` D1, `nchat-media` / `nchat-backups` R2, `RealtimeRoom` DO, Realtime TURN), GitHub Actions limits, Android API 24–34 constraints, and public/private repo rules. Flag any limit or cost risk immediately.
    3. **Fact-check competitors (never guess from stale memory):** When designing, prioritizing, or comparing features, security, UX, or architecture, verify what the six target competitors (**WhatsApp, Signal, Telegram, Messenger, Discord, WeChat**) actually do *currently* via live fact-checking (not assumptions), and compare honestly against NChat's goals, security mandate (Rule 11), standing decisions (Rule 13), and `$0` budget (Rule 15).
    4. **Explain clearly to the owner and ask questions to clear all doubts BEFORE editing:** Summarize findings, options, tradeoffs, cost impact (`$0`), and what the user will see on the phone in plain, non-jargon words (Rule 12). Explicitly ask clarifying questions to resolve every ambiguity, product choice, or risk before writing code. Wait for the owner's answers whenever a product decision, UX choice, breaking change, deployment, or version raise is involved.
    5. **Engineer reliably, professionally, and cleanly — never blindly:** Once aligned with the owner, plan the exact file boundaries, architecture alignment, wire/DB compatibility (additive migrations only), and security threat model (Rule 11). Follow red → green test discipline, verify typecheck + unit + Worker + Android emulator checks, and keep code well-structured and aligned with existing conventions.
    6. **Never break anything that already exists and works:** Protect all live user data, installed apps (including the in-app updater and backward compatibility with older app versions), `wrangler.toml` production bindings (Rule 7), live D1 tables, published release APKs (do not casually overwrite a live release asset on `main` for doc-only changes — use `[skip ci]` on doc-only merges), and existing passing tests. Always report clearly what changed, whether it reaches users, what was verified on CI, and what still needs verification on real phones.

### 0.1 Current project snapshot, available assets & zero-cost budget (verified 2026-11-29)

*This snapshot is verified directly from the source code at `cbaf500` (`nchat-v1.0.78`), GitHub/CI metadata, and official Cloudflare/GitHub 2026 pricing documentation. It supersedes the older 2026-11-09/11 snapshot tables in §§1–26.*

**Live release & build state (2026-11-29)**

| Surface | Current state | Verified evidence |
|---|---|---|
| **Android app (`app/`)** | `versionName "1.0.79"`, `versionCode 87`, release `nchat-v1.0.79` (`23.0 MB` R8-minified APK, `minSdk 24` / `targetSdk 34`, arm64/armv7), installed and working on the owner's phone; Settings no longer shows the backend address, `Sync check`, or a duplicate `Account` row (PR #111) | `app/build.gradle`, `version.json`, PRs #109–#111 (`62f4a63`), CI green on `62f4a63` (`build`, `Emulator API 24`, `Emulator API 34`: **324** tests each, 0 failed) |
| **Cloudflare Worker (`worker/`)** | Live on `nchat-friends.usa66486.workers.dev`; Hono `^4.13.20`; D1 migrations `0001`–`0009`; nightly encrypted D1→R2 cron `17 3 * * *` | `worker/wrangler.toml`, `worker/package.json`, `worker/migrations/0001..0009`, **247** Vitest cases across 22 test files |
| **Android automated tests** | **475** JVM `@Test`s (`app/src/test`, 46 files) + **3** instrumented `@Test`s (`KeystoreStorageDeviceTest`) + shared network suite on API 24 & 34 emulators | Direct source count & CI runs on `cbaf500` |
| **Physical phone QA status** | Owner tested through PR #98 (`"everything worked"`, 2026-11-25). **PR #100** (Log Out Keep/Erase + collapsed locked notice), **PR #101** (weekly SPK rotation), and **PR #102** (`1.0.78` in-app update) remain **untested on physical phones** | `agent.md` 2026-11-27 entries; E2EE status stays `IMPLEMENTED_UNVERIFIED` until owner tests on phones |
| **Legacy Rust backend (`server/`)** | Unused, deployed nowhere, drifted at migration `0005` (lacks `0006`–`0009`, E2EE routes, backups) | Rule 3: do not invest effort unless owner explicitly asks |

**Available infrastructure assets & strict `$0.00/month` free-tier limits (fact-checked 2026-11-29)**

| Asset | Exact binding / location | Free-tier limit (`$0/month`) | Engineering watch-outs & zero-cost risks |
|---|---|---|---|
| **Cloudflare Workers** | `nchat-friends` (`worker/src/index.ts`) | **100,000 req/day**; **10 ms CPU time / request**; 128 MB RAM; 50 subrequests/req; $0 egress | **10 ms CPU ceiling** is why `password.ts` is capped at 100k PBKDF2 rounds. Keep heavy crypto, media transcoding, and search indexing on-device (Android), never on the Worker. |
| **Cloudflare D1 (SQLite)** | `DB` → `nchat-db` (`6dc0888d-…`) | **5M rows read/day**; **100,000 rows written/day**; **5 GB storage** | **100k writes/day** is usually the first database bottleneck. Avoid chatty DB writes for ephemeral state (typing/recording stay DO-only; keep presence heartbeats disciplined; add missing indexes before tables grow). |
| **Cloudflare R2 (Object Storage)** | `MEDIA` (`nchat-media`) + `BACKUPS` (`nchat-backups`) | **10 GB storage/month** (shared across buckets); **1M Class A ops/mo** (writes/lists); **10M Class B ops/mo** (reads); **$0 egress** | **Storage creep risk:** expired 24h statuses and deleted messages currently leave R2 blobs behind (`media.ts` also lacks R2 rollback on unsealed D1 failure). Clean up orphaned/expired R2 objects to stay well under 10 GB. Good `$0` host for future self-hosted APK updates (zero egress!). |
| **Cloudflare Durable Objects** | `REALTIME` → `RealtimeRoom` (`new_sqlite_classes`) | **100,000 req/day**; **13,000 GB-s duration/day**; SQLite storage: 5M reads/day, 100k writes/day, 5 GB total | **High-priority free-tier risk:** `RealtimeRoom.ts` currently holds an in-memory `Set<WebSocket>` **without** Cloudflare's **WebSocket Hibernation API** (`ctx.acceptWebSocket`). Each active 128 MB DO consumes ~460.8 GB-s/hour (~28 concurrent connected user-hours/day hits the 13k GB-s free limit). Migrating to Hibernation drops idle duration to ~0 GB-s. |
| **Cloudflare Realtime (TURN / SFU)** | Optional secrets `CF_TURN_KEY_ID`, `CF_TURN_KEY_API_TOKEN` (`/calls/turn-credentials`) | **1,000 GB (1 TB)/month free egress** shared across TURN + SFU (`stun.cloudflare.com` free & unlimited; ingress free; $0.05/GB above 1 TB) | Prefer direct P2P via STUN whenever NAT allows so TURN egress stays well below 1 TB/mo. If moving group calls to Cloudflare Realtime SFU later, TURN↔SFU traffic is not double-charged, and 1 TB free covers substantial small-scale calling. |
| **GitHub Actions CI** | `.github/workflows/` (`build-apk`, `android-device-tests`, `worker`, `backend`) | **Public repo:** unlimited free Linux minutes. **Private repo:** **2,000 min/month** + **500 MB** artifact storage ($0.006/min overage) | The repo **is private since 2026-11-29** (~21.5 min/commit, ~15 MB APK artifacts × 30 days). `paths:` filters already gate both workflows; see the notes under this table for what a 2-core runner changed. |
| **Android distribution** | Direct APK via `AutoUpdater.kt` (`version.json` + GitHub Releases) | **$0** (no $25 Google Play Console fee, no Firebase/FCM) | Coupled to public GitHub URLs (Rule 14). Moving manifest + APK to our Worker + R2 keeps cost at **$0** (R2 has $0 egress) and unlocks making the repo private. |
| **Excluded / Retired** | Supabase, Firebase/FCM, paid SMS/email APIs, `server/` (Rust) | Not used / `$0` spent | Do not introduce Supabase or paid SaaS without explicit owner approval. |

**CI on a private repository (learned the hard way, 2026-11-29).** The repo is now private, and a private repository gets a **2-core / 8 GB** Linux runner where a public one gets 4 cores. What that changed, and what not to redo:

- **`android-device-tests` API 34 must use `target: default`, not `google_apis`.** With the Google-APIs image the emulator never started on the 2-core runner: three separate runs each waited out the boot limit and reported `Timeout waiting for emulator to boot`, `0 tests`. The plain Android image boots in about a minute and runs the same **324** tests. Nothing in the app calls Play services, so the coverage is the same.
- **Do not raise `emulator-boot-timeout` to buy time.** `test_on_emulator.py::test_the_workflow_leaves_time_to_report` enforces the arithmetic — `on_emulator.sh`'s longest possible run + the boot limit + 5 minutes has to fit inside the step's 50-minute limit (and build + emulator + 10 minutes inside the job's 80). Raising the boot limit to 1200 s failed that test and turned `main`'s `build` red at `Test release verification`, even though the fix had already worked.
- **A failed emulator job leaves no log but what it commits.** The step `Say what this machine has` emits a run notice with cores, RAM, free disk and whether `/dev/kvm` is readable — that notice is what showed the runner is 2-core while KVM itself was fine.
- **`build-apk` does not run for every merge.** Its `paths:` filter covers `app/**`, the Gradle files, `version.json`, its own workflow and `.github/scripts/**`; a merge that only touches another workflow publishes no release. Re-publishing the same version is idempotent (R2 and the GitHub release asset are overwritten), so `gh workflow run build-apk.yaml --ref main` is the way to prove `main` green.
- **`git push` can be refused with "the tip of your current branch is behind" purely because the clone is shallow.** `git fetch --deepen=60 origin <branch> main` restores the ancestry and the push goes through; no history rewrite needed.

### 0.2 Verified source-code audit: what's done, live bugs/drift, remaining roadmap & late-2026 competitor benchmark (verified 2026-11-29)

*Note on §§1–36 below: earlier sections reflect the 2026-11-09/11 Phase 0/1 baseline (e.g., claiming v1.0.74, "No E2EE", or Worker Phase 1 not started). Keep them intact for audit history, and always treat §0, §0.1, §0.2, and the chronological log (lines 1878+) as authoritative.*

**1. Verified implemented in code (`v1.0.78` / `cbaf500`)**
- **E2EE stack (~5,663 LOC in `app/.../network/E2ee*.kt`, `LocalSeal.kt`, `SealedMedia.kt`, `SecurityCode.kt`, plus `worker/src/routes/keys.ts` & migrations `0008`–`0009`):** 1:1 P-256 X3DH + Double Ratchet + AES-256-GCM + HKDF-SHA256; atomic OTK popping (`DELETE ... RETURNING`); weekly SPK rotation (`POST /keys/signed-prekey`); group Sender Keys with ECDSA P-256 signatures & member-removal rekeying; chunked streaming AES-GCM encrypted media (`sealed_for_user`/`sealed_for_group`); 60-digit safety numbers + ZXing QR verification; Android Keystore-backed `LocalSeal` for caches/outbox/drafts; `android:allowBackup="false"`; passphrase-encrypted local `.nchat` backup export/import (`E2eeBackup.kt`, PBKDF2 600k + chunked AES-GCM); two-mode Log Out (Keep vs. Erase) + collapsed locked-messages notice.
- **Messaging, calls, status & ops:** Text, compressed photos (`MediaPreparer`), Media3 hardware-transcoded videos (`VideoCompressor`), voice notes with waveforms/speed/HTTP-206 seeking, documents (49 MB), location sharing; replies, private group replies, forwarding, 15-min E2EE edits, delete-for-me/everyone, idempotent CAS reactions, in-chat search, chat media sheet, typing/recording indicators; local pin/star/archive/drafts/wallpapers & server group mute; `MessagingStyle` inline-reply notifications + `BackgroundSyncService` foreground WebSocket; 1:1 & mesh group WebRTC calls with Cloudflare TURN minting; 24h text/photo/video statuses (plaintext) with view tracking & muting; trusted media provenance (`0006`); nightly RSA-4096 + AES-GCM D1→R2 backups (`backup.ts`); in-app `SyncCheck` & signer-verified `AutoUpdater`.

**2. Live bugs & code-vs-docs drift found by direct code inspection (2026-11-29)**
1. **Group call leave bug (`CallRepository.kt:649`):** Worker emits `"group-call:participant-left"` (`groupCalls.ts:329`), but Android checks `type.contains("leave") && type.contains("group")`, which never matches `"left"`. `NChatApi.declineGroupCall` (`NChatApi.kt:642`) also has zero callers.
2. **Block / Unblock contradiction (`RemoteFriendRepository.kt:291–328, 426` vs. `friends.ts:274–302` vs. `SettingsScreen.kt:170`):** KDoc and earlier `agent.md` claim Android never calls `POST /friends/block`, but the actual code **does** call `api.blockUser(target)`, which deletes both `friendships` and accepted `friend_requests` on the server — yet `SettingsScreen.kt:170` still toasts *"unblocked — your chat is back"* even though messaging returns `403` until re-friended.
3. **Privacy UI gap (`PreferencesRepository.kt` / `SettingsScreen.kt`):** Worker `privacy.ts` supports 6 controls (`last_seen`, `profile_photo`, `about`, `status`, `read_receipts`, `online_status`), but Android exposes only 4 (missing `about_visibility` and `status_visibility`).
4. **Dead Settings rows (`SettingsScreen.kt:253–269`):** `Appearance` (*"Theme, dark mode"*), `Language` (*"English"*), and `Help` (*"FAQ, contact us, privacy policy"*) have no `onClick` handlers; `NChatTheme.kt` has light mode only.
5. **Migration scripts & unused DB tables:** `worker/package.json` `db:migrate:*` scripts only run `0001`–`0002` (missing `0003`–`0009`); `0001_init.sql` still has unused `notifications` / `push_subscriptions` tables and write-only `notification_settings`.
6. **Other code-verified gaps:** No true server-side `delivered_at` tick (`ConversationScreen.kt:2003` labels `DeliveryState.Sent` as `"Delivered"`); unsealed upload in `media.ts:86–95` lacks R2 rollback on D1 failure; `.github/nchat-demo-keystore.b64` signing key is public (requires migration plan); `GET /users` exposes up to 100 profiles to any signed-in user; `worker/LICENSE` is MIT while owner wants closed source.

**3. Prioritized remaining work (respecting Rule 13 standing decisions & Rule 15 `$0` budget)**
- **P0 (Immediate fixes & blockers):** (a) Fix group-call `"participant-left"` bug + wire `declineGroupCall`; (b) resolve Block/Unblock behavior vs. UI copy; (c) add R2 rollback on unsealed upload failure + update `db:migrate:*` scripts; (d) complete physical-phone QA on `v1.0.78` (PRs #100/#101/#102 + `.nchat` restore); (e) move updater manifest/APK to Worker+R2 (`$0` egress) & slim down CI before flipping repo to private, plus plan signing-key migration and `worker/LICENSE` decision; (f) wire missing privacy controls (`about`/`status`) and either implement or hide dead Settings rows.
- **P1 (Core reliability, cost protection, auth & safety):** (a) Migrate `RealtimeRoom` DO to **WebSocket Hibernation API** (critical to stay inside 13,000 GB-s/day free tier) + missed-event cursor; (b) R2 cleanup for expired statuses & deleted-for-everyone media (protect 10 GB R2 free tier); (c) Account lifecycle: password change/reset (carefully designed at `$0` cost), email verification, 2FA/passkeys, session list/revoke, self-service account deletion, generic signup error; (d) True server-side `delivered_at` receipts; (e) Android `CallStyle` / full-screen incoming call UX; (f) Abuse reporting, admin moderation/suspension, group-add privacy, tighten `GET /users` enumeration; (g) Dark mode (`NChatTheme.kt`) & decide whether 24h Status should be E2EE.
- **P2 (Product parity & scale):** Disappearing messages, view-once media, polls, link previews, GIFs/stickers, group invite links, SFU group calls (Cloudflare Realtime SFU within 1 TB free egress) + frame-level E2EE (SFrame/MLS), formal external security/crypto review.
- **Intentionally out of scope per Owner Rule 13:** Multi-device / linked companions (single phone per account stays), FCM/APNs push, automatic cloud chat backups, home-screen battery prompt changes.

**4. Late-2026 competitor benchmark snapshot (fact-checked 2026-11-29; agents MUST re-verify when starting new phases)**

| Dimension | NChat (`v1.0.78`) | Signal | WhatsApp | Telegram | Messenger | Discord | WeChat |
|---|---|---|---|---|---|---|---|
| **1:1 & Group E2EE** | Default **1:1 + Group** (P-256 X3DH / Double Ratchet / Sender Keys) | Default 1:1 + Group (≤1,000) + Sealed Sender | Default 1:1 + Group (≤1,024) | **No default E2EE**; opt-in 1:1 Secret Chats only; no group E2EE | Default 1:1 E2EE rolling out; **no group E2EE** | **No text E2EE** | **No E2EE** (MMTLS client-server) |
| **Post-Quantum** | No (classical P-256) | **Yes** (`PQXDH` + `SPQR` Triple Ratchet; DeepMind formal proofs Nov 2026) | No public chat deployment | No | No public chat PQ | No | No |
| **Calls & E2EE** | 1:1 & mesh WebRTC (DTLS-SRTP; no SFU/SFrame) | E2EE 1:1 + SFU group (≤50) | E2EE 1:1 + group (≤32) | E2EE 1:1 + group calls (≤200 since Apr 2025) | E2EE 1:1 calls | **100% E2EE via DAVE** (MLS + encoded transforms, Mar 2026) | Client-server |
| **Encrypted Backups** | Manual local `.nchat` passphrase file (media on server) | Opt-in **Signal Secure Backups** (Sept 2025, 64-char key) | Opt-in E2EE Drive/iCloud + **biometric Passkeys** (Oct 2025) | Server-readable cloud history | Default **Labyrinth 1.1** encrypted cloud sync (HSM PIN) | Server cloud history | Local/cloud (not E2EE) |
| **Key Verification & Identity** | 60-digit code + QR; email+password (no phone needed, no 2FA/reset yet) | Safety numbers + **auto Key Transparency** (2026); phone + usernames | Security code + **auto Key Transparency**; phone + usernames (2026) | Emoji check; phone + usernames + 2FA | Verify key + Key Transparency; Meta account + PIN | DAVE call codes; email/phone + 2FA/passkeys | None; phone + 2FA/passkey |
| **Everyday UX Gaps vs. Leaders** | Missing dark mode, disappearing msgs, view-once, real delivered ticks, password reset/2FA/delete-account, SFU calls | Full ephemeral/privacy suite; smaller ecosystem | Full mainstream suite + Channels/Communities | 2GB files, 200k groups, bots, folders, themes | Themes, vanish mode, Meta AI | Servers, threads, Go Live, bots | Super-app (payments, mini-programs) |

---

> **Historical header note (2026-11-29):** The metadata block and §§1–36 immediately below preserve the original Phase 0/Phase 1 audit baseline (2026-11-09 through 2026-11-11). Whenever they disagree with **§0, §0.1, §0.2**, or the chronological log starting at line 1878+, **§0 / §0.1 / §0.2 and the latest dated entries are authoritative**.

> **Document status:** Phase 0 baseline, plus the Rust-backend half of Phase 1 (critical security, §33), added 2026-11-10 on a session branch that is not merged. This is the single source of truth for project state. A second Phase 1 turn the same day, on the same branch, repaired the in-app updater (Android 1.0.75) and hardened sign-in on the Rust backend (§19.4, Appendix E). A third Phase 1 turn the same day, on the same branch, finished the Rust part of §33 item 7, hid other users' e-mail addresses and repaired finding 23 (§19.5, Appendix E), and opened pull request #89 to bring the whole branch to `main`. **2026-11-11:** the owner set the direction in §0 — one repository — and the code of the Cloudflare backend was moved into it (`worker/`). Pull request #89 was merged that day and Android 1.0.75 is released. **2026-11-11, evening:** the owner connected Cloudflare's build to this repository, and `worker/README.md` was added as the first change under `worker/` since then, so that Cloudflare has something to build (pull request #91). The first build succeeded on PR #91 merge commit `c2b3e7c` on 2026-11-11 at 17:47 UTC; the owner also replaced `JWT_SECRET` and confirmed that the app asked for sign-in again (§0 rules 6 and 9).
> **Last verified:** 2026-11-10 (UTC; Phase 0 baseline merged to main). Phase 1 Rust work: verified by CI the same day on its session branch (§36). Second Phase 1 turn: CI green for both workflows on `2b30f1d` (§36); nothing was run on a device. Third Phase 1 turn: both workflows green on `bef2644`, and both checks of pull request #89 green (§36); nothing was run on a device, and the Rust server was not run outside CI. 2026-11-11: pull request #89 merged, release `nchat-v1.0.75` published, both `main` runs green (§36). The moved `worker/` type-checks and bundles in its new place — run locally (§36); it has no CI yet. 2026-11-11, evening: the live backend answered at its address just before pull request #91 (§36), and `worker/` type-checked and bundled again; the result of the first Cloudflare build from this repository was not known when this was written.
> **Verified by:** Arena.ai Agent Mode.
> **Repository:** `cybereagle472/NChat-kotlin`.
> **Branch:** `arena/d8051bf9-nchat-kotlin` (active; Phase 0 was pushed here and merged to `main` through PR #87; the branch remains active and is not deleted). Phase 1 (Rust): `arena/56647832-nchat-kotlin` — active and pushed; not merged, and no pull request had been opened when this was written. *Third turn:* pull request #89 (`arena/56647832-nchat-kotlin` → `main`) was open with green checks when this was written; merging it is the step that follows this file's commit. *2026-11-11:* pull request #89 was merged; that branch is finished. The move of the Cloudflare backend was made on `arena/6151c100-nchat-kotlin`. By the owner's instruction it goes to `main` as well, through pull request #90, which was open when this was written and is merged after this file's commit (`gh pr view 90 --json state,mergedAt,mergeCommit`). *2026-11-11, evening:* `arena/7cfa350c-nchat-kotlin`, from `main` at `420fa1b`; pull request #91, open when this was written and merged after this file's commit (`gh pr view 91 --json state,mergedAt,mergeCommit`).
> **Start commit:** `d87b70302fbacff185e8f5c829fce03ee3ef7595`. Phase 1 (Rust): `ec0f86cd2899eac3fa3ad5885f3b8442a6e946cc` (`main` after PR #88). Move of the Cloudflare backend (2026-11-11): `45d793a8219f17f7a2e14bbb9f8a1d7bcc749632` (`main` after PR #89). First deployment from this repository (2026-11-11, evening): `420fa1bb69ed4b6401a75daae0c1b4e5e55777c5` (`main` after PR #90).
> **End commit:** `f45480678630810eff1a525469d83d1feca0021f` (substantive Phase 0 commit; the handover commit that records this hash is a metadata-only follow-up). Phase 1 (Rust): `a1d23985852abfe66e47f0004cb01c387625560f` — the last commit that touches `server/`; the commits after it on that branch change only `agent.md`. Second Phase 1 turn: `2b30f1d9f0da08c54fa055efc1ce7c37d062fe0f` — the last commit of that turn that touches code; later commits change only `agent.md`. Third Phase 1 turn: `bef2644eaaabf6cfe337bae8e8481c9289689e80` — the last commit of that turn before its `agent.md` commit; it only removes a CI log, and the last commit that changes code is `e0f3b5afbcb6a657c2c094848d586d813693ce57`. Move of the Cloudflare backend (2026-11-11): `89f689da6ddc883bb15332d50f328cdb615091dd` — the commit that adds `worker/`; the commit after it changes only `agent.md`. First deployment from this repository: `cc2bb619a748c38f6fa9b98623629c5cedec19c9` — `worker/README.md`, in two commits (`7bee103d33fe` adds it, `cc2bb619a748` corrects four sentences in it); the commit after them changes only `agent.md`.
> **Main merge commit:** `a867fdd881740889ee153013323072c1ebb8ea79` (PR #87, merged 2026-11-10 08:05:44 UTC; `agent.md` is now the only project-owned Markdown file on `main`). `main` has since moved to `ec0f86cd2899eac3fa3ad5885f3b8442a6e946cc` (PR #88, 2026-11-10 08:09:29 UTC, `agent.md` only). The Phase 1 branch has no merge commit. *Third turn:* the Phase 1 branch goes to `main` through pull request #89. This file was committed before that merge, so the merge commit cannot be named here: `gh pr view 89 --json state,mergedAt,mergeCommit` gives it, and if the state is not `MERGED` the merge did not happen. **Recorded 2026-11-11:** pull request #89 was merged on 2026-11-11 at 13:29:08 UTC as `45d793a8219f17f7a2e14bbb9f8a1d7bcc749632`, and the `main` run that followed published release `nchat-v1.0.75` at 13:33:51 UTC. Pull request #90, which carries the move of the Cloudflare backend, is merged after this file is committed, so its merge commit is not named here: `gh pr view 90 --json state,mergedAt,mergeCommit` gives it, and if the state is not `MERGED` the merge did not happen. **Recorded 2026-11-11, evening:** pull request #90 was merged on 2026-11-11 at 14:20:06 UTC as `420fa1bb69ed4b6401a75daae0c1b4e5e55777c5`. Pull request #91 is merged after this file is committed, so its merge commit is not named here either: `gh pr view 91 --json state,mergedAt,mergeCommit`.
> **Scope of this turn:** Phase 0 only — repository discovery, architecture/security audit, documentation consolidation, competitor comparison, implementation roadmap, and verification baseline. No application code, database, API, configuration, secret, or deployment was changed. **Scope of the Phase 1 turn (2026-11-10):** the Rust backend only — `server/src` and `server/tests`. No Android, database-schema, route-table, configuration, workflow, secret, or deployment change. The Cloudflare Worker repository `nchat-friends` was read, not changed: the gaps fixed here are still open there, except where §19.3 says the Worker differs. **Scope of the second Phase 1 turn (2026-11-10):** the Android updater (`app/…/core/update`, `feature/update/UpdateGate.kt`, one call in `MainActivity.onResume`), a version bump to 1.0.75 / 83 with `version.json`, and sign-in on the Rust backend (`server/src/{password,lib,main}.rs`, `routes/auth.rs`, `tests/auth_hardening.rs`). No database schema, route, workflow, secret or deployment change; nothing merged, nothing released. **Scope of the third Phase 1 turn (2026-11-10):** the Rust backend only — 16 files under `server/src` and the new `server/tests/phase1_remainder.rs`. No Android, database-schema, route-table, workflow or secret change; five new settings and a changed meaning for `NCHAT_ADMIN_EMAIL` (§26). No deployment. Merging pull request #89 publishes Android 1.0.75 as a release — the APK workflow does that on every push to `main` — and that version is the second turn's updater repair, nothing from this turn. The Cloudflare Worker was not changed and nothing in this turn was checked against it: by the owner's decision `nchat-friends` is outside this work (§33). **Scope of the turn of 2026-11-11:** the code of the Cloudflare backend was copied into this repository as `worker/` (31 files, not one byte changed), `.gitignore` got three entries, and this file was updated. No code was changed, nothing was deployed, no Cloudflare setting was touched, and `nchat-friends` was only read. **Scope of the evening turn of 2026-11-11:** one new file, `worker/README.md`, and this file. An agent changed no code, schema, workflow or secret. On Cloudflare the owner changed the build connection and, for a short time, the Worker's name (§27). Merging pull request #91 makes Cloudflare build and deploy `worker/` as it already was on `main`.
> **Consolidation:** This file supersedes and consolidates the nine project-owned Markdown files previously in this repository. Their still-relevant content is preserved below; stale claims are explicitly labelled. Full verbatim history remains recoverable from Git history. No dependency/vendor/legal files were removed; the MIT `LICENSE` in the separate backend repository is untouched. *2026-11-11:* a copy of that licence now sits in `worker/LICENSE`, next to the code it covers.

**Status vocabulary (exactly one primary status per feature):** `NOT_STARTED`, `DISCOVERED`, `IN_PROGRESS`, `PARTIALLY_IMPLEMENTED`, `IMPLEMENTED_UNVERIFIED`, `TESTING`, `BLOCKED`, `COMPLETED`, `DEPRECATED`. `COMPLETED` is used only where this audit has explicit test or CI evidence, never merely because a screen, route, or table exists.

---

## 1. Project identity and objectives

NChat is a modern messaging product with three visible codebases and two backend runtimes: *(2026-11-11: read §0 first. The code of the Cloudflare backend is now in this repository, and the owner works only here.)*

1. A native Android client in Kotlin/Jetpack Compose (`com.nchat.app`, currently version `1.0.74`, `versionCode 82`). *Update 2026-11-10:* `1.0.75` / `versionCode 83` on the Phase 1 branch; `main` and the published release are still `1.0.74` / `82`.
2. A React/TypeScript web client and a Cloudflare Workers/Hono backend in `cybereagle472/nchat-friends`. *Update 2026-11-11:* the backend's code was moved into this repository (`worker/`). `nchat-friends` still holds the web client and the old copy of the backend; the owner does not use that repository.
3. A wire-compatible self-hosted Rust/Axum/SQLite backend in this repository under `server/`. *Update 2026-11-11:* it is deployed nowhere and the app does not use it; no further work on it unless the owner asks (§0).

The primary objective is to evolve NChat into a secure, reliable, coherent messaging platform with functionality comparable to leading communication applications, without replacing the existing project, discarding working functionality, or losing user data. The Android app is the principal product surface; the Cloudflare Worker is the deployed reference backend; the Rust backend is an alternative runtime that preserves the same HTTP/JSON and real-time contracts. The web client in the backend repository is a separate client, not a third backend.

**Non-negotiable rules:** preserve package identity, architecture, API contracts, and history; use evidence before implementation; never introduce fake functionality; never remove auth checks; never perform destructive database operations, production deployments, secret rotation, or force pushes without explicit authorization; never call HTTPS/TLS alone “end-to-end encryption”; never claim completion from a visible screen, HTTP 200, or compilation alone.

---

## 2. Repository inventory

| Repository | Role | Default branch | Verified head | Branches | License / identity |
|---|---|---|---|---|---|
| `cybereagle472/NChat-kotlin` | Native Android client + Rust self-hosted backend, CI, release manifest, this memory file | `main` | `d87b70302fbacff185e8f5c829fce03ee3ef7595` | 79 branches at verification; `main` is authoritative; historical `arena/*` work branches merge into `main`; current fixed session branch is `arena/d8051bf9-nchat-kotlin` | Package `com.nchat.app`; no root LICENSE file in this repository. *2026-11-11:* this repository now also holds the Cloudflare backend, in `worker/`, with its MIT licence in `worker/LICENSE` |
| `cybereagle472/nchat-friends` | React/TypeScript web client, Capacitor wrapper, Cloudflare Worker, D1 migrations, documentation | `main` | `616a9e69407b072de29f640f35ea05c6f48b9768` | 11 branches; `main` is authoritative; historical `arena/*` branches are session work branches | MIT; web app `appId` in Capacitor config is `com.nchat.friends`. *2026-11-11:* no longer the home of the backend and not to be worked in (§0) |

A GitHub repository search for `NChat user:cybereagle472` returned only the two repositories above. No separate React/TypeScript frontend repository was found. Other repositories under the account (`React-webRTC-Calling-`, `Nstar-Ludo`, etc.) are unrelated to NChat and were not modified.

**Authorized modification scope for this session:** only `cybereagle472/NChat-kotlin`, branch `arena/d8051bf9-nchat-kotlin`. The backend repository was cloned read-only into `/tmp/nchat-friends-audit` for inspection; its files were not changed or deleted. *2026-11-11:* by the owner's instruction this now holds for every session: only `NChat-kotlin` is worked in (§0).

---

## 3. Latest verified commit for every repository

| Repository | Commit | Author date (UTC) | Subject | Verification |
|---|---|---|---|---|
| `NChat-kotlin` `main` | `a867fdd881740889ee153013323072c1ebb8ea79` | 2026-11-10 08:05:44 | `Merge pull request #87 ... Add Phase 0 agent.md to main` | `gh pr view 87`, `git ls-remote`, `git show origin/main:agent.md` |
| `NChat-kotlin` working branch | `e2ca5c2685ae29d8e86a6d3011a0b7918262f768` | 2026-11-09 15:14:49 / 15:16 UTC | Phase 0 baseline pushed to the active session branch, then merged to `main` via PR #87; branch retained | `git log`, `git ls-remote --heads origin arena/d8051bf9-nchat-kotlin`, `gh pr view 87` |
| `nchat-friends` `main` | `616a9e69407b072de29f640f35ea05c6f48b9768` | 2026-11-03 18:35:35 | `Merge pull request #11 ... Record verification that the username-search feature is fully merged` | Fresh shallow clone, `git log`, GitHub API |
| `NChat-kotlin` `main`, re-checked 2026-11-10 | `ec0f86cd2899eac3fa3ad5885f3b8442a6e946cc` | 2026-11-10 08:09:29 | `Merge pull request #88 from cybereagle472/arena/d8051bf9-nchat-kotlin` (`agent.md` only) | `git ls-remote origin main`, `gh pr view 88` |
| `NChat-kotlin` Phase 1 branch `arena/56647832-nchat-kotlin` (not merged) | `a1d23985852abfe66e47f0004cb01c387625560f` (last commit touching `server/`) | 2026-11-10 09:54:54 | `ci: drop the backend failure log now that the signal fix is in`; 12 commits on top of `ec0f86c` up to here, 2 of them failure-log commits made by the workflow | `git log ec0f86c..`, `git push`, Rust backend run `42794684951` and APK run `42794684870`, both green |
| `NChat-kotlin` `main`, checked 2026-11-11 | `45d793a8219f17f7a2e14bbb9f8a1d7bcc749632` | 2026-11-11 13:29:07 | `Merge pull request #89 from cybereagle472/arena/56647832-nchat-kotlin` — all of the Phase 1 branch, Android 1.0.75 | `gh pr view 89`, `git ls-remote origin main` |
| `nchat-friends` `main`, checked 2026-11-11 | `616a9e69407b072de29f640f35ea05c6f48b9768` | 2026-11-03 18:35:35 | unchanged since the audit; `worker/` was copied from this commit | `git ls-remote`, full clone |
| `NChat-kotlin` branch `arena/6151c100-nchat-kotlin` | `89f689da6ddc883bb15332d50f328cdb615091dd` | 2026-11-11 14:08:37 | `worker: move the Cloudflare backend into this repository` | `git log`, `git push` |
| `NChat-kotlin` `main`, checked 2026-11-11 (evening) | `420fa1bb69ed4b6401a75daae0c1b4e5e55777c5` | 2026-11-11 14:20:05 | `Merge pull request #90 from cybereagle472/arena/6151c100-nchat-kotlin` — `worker/` and the direction of §0 | `git log`; GitHub check-runs at 16:54 UTC: Actions `build` success, no Cloudflare check |
| `NChat-kotlin` branch `arena/7cfa350c-nchat-kotlin` | `7bee103d33fe4e7ef796731f45bdf0e748455c43` | 2026-11-11 17:29:59 | `worker: describe how the Cloudflare backend is deployed from this repository` | `git log`, `git push`, pull request #91; Actions `build` success |
| the same branch, one commit later | `cc2bb619a748c38f6fa9b98623629c5cedec19c9` | 2026-11-11 17:43:59 | `worker: README says only what was seen` | `git log`; pushed together with the commit that changes this file |

**Deployment/CI heads:** the Android APK workflow succeeded on `d87b703` (run `42584666249`). Both Cloudflare Workers Builds check-runs failed on backend `616a9e6` (build IDs in the Cloudflare dashboard are referenced by GitHub check-run output; detailed logs are outside this sandbox’s allowed network). The Rust backend workflow last succeeded on 2026-11-08 at `b6e5721f43e6a8945ab63197bfc03a2f1a3faaac` (run `42491305703`); it did not run on `d87b703` because that commit did not touch `server/**`. PR #87’s Android `build` and Rust `Build and test` checks both passed before the `main` merge; the merged `main` head is `a867fdd881740889ee153013323072c1ebb8ea79`. **Update 2026-11-10 (Phase 1, Rust):** the Rust backend workflow also ran on `main` at `a867fdd` (run `42779970114`, green, the 18-test suite). On the Phase 1 branch it was red by design on the two tests-only commits (`22371ff`, run `42790409920`; `17c4c7f`, run `42794405563`) and green on `ccd83fe` (run `42791596474`, twice), `a5cd751` (run `42792659202`) and `a1d2398` (run `42794684951`). The Android APK workflow was green on every push of that branch (last: run `42794684870` on `a1d2398`). `nchat-friends` `main` was cloned afresh on 2026-11-10 and is still `616a9e69407b072de29f640f35ea05c6f48b9768`. None of the Phase 1 work is on `main`. *2026-11-11:* all of it is on `main` now (PR #89, `45d793a`). Cloudflare: GitHub shows both builds as failed on every `nchat-friends` commit from `78af299` (2026-11-03 05:09 UTC) to the head; the last commit with green builds is `7916475` (§27, §36).

---

## 4. Current architecture

```
Android UI (Compose feature/*)
    -> ViewModels (StateFlow) -> repository interfaces -> Remote* implementations
    -> ApiClient (OkHttp + kotlinx.serialization) / NChatSocket (OkHttp WebSocket)
    -> BuildConfig.NCHAT_API_BASE (one build-time backend address)
    -> either:
       A) Cloudflare Worker (Hono) -> D1 SQLite / R2 objects / Durable Object RealtimeRoom
       B) Rust Axum server -> bundled SQLite / local media files / in-process Hub
    -> REST response + WebSocket event in personal room user:<id>
    -> other clients and other sessions of the same account
```

The two backends are **wire-compatible but operationally different**. They share snake_case JSON, wrappers such as `{messages:[]}` / `{chats:[]}` / `{groups:[]}`, JWT/PBKDF2 formats, route shapes, and real-time event names. They do **not** share the same security posture: the Rust backend already implements private media, strict personal-room WebSocket authorization, server-side friend/block checks for direct messages, upload limits, and auth throttling; the Cloudflare Worker does not implement all of those. Improving one backend does not automatically improve the other.

The web client in `nchat-friends/src/` uses service modules (`authService`, `chatService`, `friendService`, `groupService`, `callService`, `groupCallService`, `statusService`, `mediaService`, `privacyService`, `typingService`, `profileService`), `apiClient.ts`, `realtimeClient.ts`, `webrtcMedia.ts`, `offlineStorage.ts`, and React hooks. Its `package.json` uses React `18.3.1`, not React 19; `CLAUDE.md` and some README claims in that repository are stale. The historical `worker/README.md` claim that only auth/profile services are migrated is contradicted by current imports in `src/App.tsx`, hooks, and components.

The Rust backend is a deliberate line-for-line port of the Cloudflare Worker’s route contracts, not a redesign. It substitutes axum/tokio/rusqlite/local filesystem/in-process broadcast for Hono/Workers/D1/R2/Durable Objects. The Android client can be built against either backend through `NCHAT_API_BASE`; there is no runtime server switcher.

---

## 5. Technology stack

| Layer | Current technology | Evidence |
|---|---|---|
| Android | Kotlin 1.9.22, Jetpack Compose BOM 2024.02.00, Material 3, AGP 8.2.0, JDK 17, minSdk 24, targetSdk/compileSdk 34, single `:app` module | `build.gradle`, `app/build.gradle` |
| Android async/state | Coroutines, `StateFlow`, `SharedFlow`, `ViewModel`, hand-written `ServiceLocator` DI | `data/ServiceLocator.kt`, `feature/*ViewModel.kt` |
| Android network | OkHttp 4.12.0, kotlinx.serialization 1.6.2, Coil 2.5.0, `io.github.webrtc-sdk:android:150.7871.01`, AndroidX ExifInterface | `app/build.gradle` |
| Android local storage | JSON files in `filesDir`/`cacheDir`, `SharedPreferences` wrapped by `SecurePrefs`; no Room database | `data/local/*.kt`, `network/SecurePrefs.kt` |
| Web frontend | React 18.3.1, TypeScript ~5.8, Vite 6, Tailwind 4, Radix-derived custom CSS removed, Capacitor 8 web wrapper | `nchat-friends/package.json`, `capacitor.config.ts` |
| Cloudflare backend | Hono 4.6, Cloudflare Workers, D1 SQLite, R2 `nchat-media`, `RealtimeRoom` Durable Object, Web Crypto JWT/PBKDF2, Wrangler 3 | `worker/src/index.ts`, `worker/wrangler.toml`, `worker/package.json` |
| Rust backend | Axum 0.7, Tokio 1, rusqlite 0.31 bundled SQLite, serde_json, HMAC-SHA256, PBKDF2-SHA256, reqwest, tower-http, tracing | `server/Cargo.toml`, `server/src/lib.rs` |
| Calls | WebRTC, offer/answer/ICE over REST + WebSocket signaling, optional Cloudflare Realtime TURN, public STUN fallback; group calls are mesh | `data/calls/WebRtcEngine.kt`, `GroupCallSession.kt`, `worker/src/routes/groupCalls.ts` |
| CI | GitHub Actions: Android unit tests + signed APK release; Rust fmt/build/clippy/test; Cloudflare Workers Builds | `.github/workflows/*.yml`, backend repo `.github/workflows/apk.yml` |

### 5.1 Dependency map (verified from manifests)

| Boundary | Exact dependencies | Build/runtime constraints |
|---|---|---|
| Android build toolchain | AGP `8.2.0`, Kotlin plugin `1.9.22`, Kotlin serialization plugin `1.9.22`, Compose compiler `1.5.8`, JDK 17 | `compileSdk/targetSdk 34`, `minSdk 24`, `resourceConfigurations en`, `abiFilters arm64-v8a/armeabi-v7a`, single `:app` module. Since pull request #98 (merged 2026-11-24): the release is shrunk by R8 — unused code left out, nothing renamed or rewritten — and a build type `smoke` exists for the emulators (rules 37 and 38 of the "E2EE Batch 6" entry) |
| Android UI/runtime | Compose BOM `2024.02.00` (`ui`, `ui-graphics`, `ui-tooling-preview`, `foundation`, `animation`, `material3`, `material-icons-extended`), `androidx.core:core-ktx:1.12.0`, `activity-compose:1.8.2`, lifecycle `2.7.0`, `kotlinx-coroutines-android:1.7.3` | no Navigation-Compose, no Room, no Firebase, no dependency-injection framework |
| Android network/media/calls | `kotlinx-serialization-json:1.6.2`, `okhttp:4.12.0`, `coil-compose:2.5.0`, `exifinterface:1.3.7`, `io.github.webrtc-sdk:android:150.7871.01` | native WebRTC binaries included only for arm64/armv7; test runtime `junit:4.13.2` |
| Web frontend | React/React DOM `^18.3.1`, `lucide-react:^0.487.0`, `sonner:^2.0.3` | manual components/Tailwind; no Radix/shadcn runtime dependency |
| Web build tooling | TypeScript `~5.8.2`, Vite `^6.3.5`, `@vitejs/plugin-react-swc:^3.10.2`, Tailwind `^4.1.17`, `@tailwindcss/vite:^4.3.3`, PostCSS `^8.5.6`, Autoprefixer `^10.4.22`, `tw-animate-css:^1.4.0`, `web-push:^3.6.7` | `npm run build` = `tsc && vite build`; `npm run lint` is broken because ESLint is not installed |
| Capacitor wrapper | `@capacitor/core/cli/android ^8.6.0` | `appId com.nchat.friends`, `webDir dist`, no `server.url` override; bundles a static `dist/` snapshot |
| Cloudflare Worker | `hono:^4.6.14`, `@cloudflare/workers-types:^4.20241127.0`, TypeScript `^5.7.2`, Wrangler `^3.91.0` | D1/R2/Durable Object bindings declared in `worker/wrangler.toml`; scripts cover migrations 0001/0002 only |
| Rust backend | `axum 0.7` (`ws`, `macros`, `multipart`), `tokio 1`, `rusqlite 0.31` bundled, `serde/serde_json`, `uuid 1`, `chrono 0.4`, `sha2 0.10`, `hmac 0.12`, `pbkdf2 0.12` (`hmac`), `base64 0.22`, `rand 0.8`, `futures-util 0.3`, `tokio-util 0.7`, `reqwest 0.12` (`rustls-tls`), `tower-http 0.5`, `tracing`/`tracing-subscriber` | dev: `tower 0.5`, `http-body-util 0.1`, `tempfile 3`; release profile LTO thin |

Dependency ownership rule: Android and Rust manifests in `NChat-kotlin` are authoritative for this session; web/Worker manifests in `nchat-friends` are read-only reference. Changing a wire type requires coordinated Android DTO, Worker TypeScript, and Rust model changes. *Update 2026-11-11:* the Worker's manifest is now `worker/package.json` in this repository and is as authoritative as the Android one. The web client's manifests stay in `nchat-friends` and are no concern of this repository. A wire type now changes in the Android DTO and the Worker; the Rust model follows only if the owner wants `server/` kept in step (§0).

---

## 6. Directory structure

### `NChat-kotlin`

```
agent.md                         # this permanent memory file
app/build.gradle                 # Android module, version 1.0.74 / code 82
build.gradle, settings.gradle, gradle.properties
nchat.properties                 # build-time apiBase; intentionally empty in Git
version.json                     # in-app update manifest, release tag/cert fingerprint
.github/workflows/build-apk.yaml # unit tests, signed release, APK verification, release asset
.github/workflows/backend.yml    # Rust fmt/build/clippy/test with zero-test guard
.github/scripts/*.py             # APK package/version/signing verification + unit tests
.github/nchat-demo-keystore.b64  # PUBLIC demo signing key; not a production credential
.ci/last-failure.log             # stale CI failure tail; do not trust as current status
app/src/main/AndroidManifest.xml
app/src/debug/AndroidManifest.xml
app/src/main/java/com/nchat/app/
  MainActivity.kt, NChatApplication.kt, ui/, core/, data/, feature/, network/
  core/designsystem/             # theme, colors, typography, components, motion, toasts
  core/navigation/               # NcNavigator and screen stack
  core/network/                  # NetworkMonitor
  core/update/                   # AutoUpdater, ApkDownloader, signer policy, system fallback
  core/audio/, core/util/        # recorder, waveform, text formatting, media prep, locator
  data/local/                    # caches, outbox, drafts, stars, pins, archive, wallpaper, voice clips
  data/repository/               # remote repositories and send/cache/delivery policies
  data/notifications/, data/push/# local notifications and FCM-less foreground sync
  data/calls/                    # WebRtcEngine and GroupCallSession
  feature/auth|chats|discover|groups|history|profile|settings|status|update/
  network/                       # ApiClient, NChatApi, Dtos, NChatSocket, TokenStore, SecurePrefs,
                                 # MediaImages, MediaFiles, ApiLog
app/src/test/java/...            # 21 JVM unit-test files
app/src/main/res/                # launcher/icon/theme/strings/FileProvider paths
server/Cargo.toml, server/src/, server/tests/, server/migrations/, server/schema.sql
                                 # Rust backend: not deployed, not used by the app (see section 0)
# added 2026-11-11 - the Cloudflare backend, the one the app uses:
worker/wrangler.toml             # live Worker name, D1/R2/Durable Object bindings, PUBLIC_API_URL
worker/package.json, package-lock.json, tsconfig.json
worker/src/index.ts              # Hono app, CORS, route mounts, WebSocket upgrade
worker/src/routes/               # auth, users, friends, groups, messages, calls, groupCalls,
                                 # status, media, privacy, admin
worker/src/lib/                  # jwt, password, presence, privacy, realtime, id
worker/src/middleware/auth.ts    # requireAuth
worker/src/durable-objects/RealtimeRoom.ts
worker/src/types.ts
worker/migrations/               # 0001..0005, D1 SQL
worker/LICENSE                   # MIT, from the repository the code came from
worker/README.md                 # added 2026-11-11 (evening), written here: how the backend is
                                 # deployed from this repository, and what must never change
```

### `nchat-friends`

```
src/                    # React client: components, hooks, lib, services, styles, types, utils
worker/src/index.ts     # Hono app, CORS, route mounts, WebSocket upgrade
worker/src/routes/      # auth, users, friends, groups, messages, calls, groupCalls,
                        # status, media, privacy, admin
worker/src/lib/         # jwt, password, presence, privacy, realtime, id
worker/src/middleware/  # requireAuth
worker/src/durable-objects/RealtimeRoom.ts
worker/migrations/      # 0001..0005 D1 SQL
worker/wrangler.toml    # D1/R2/Durable Object bindings, PUBLIC_API_URL
wrangler.toml           # separate static frontend Worker config
android/                # Capacitor-generated wrapper
docs/assets/            # banner image
README.md, CLAUDE.md, APP_DESCRIPTION.md, CONTRIBUTING.md, TESTING_CHECKLIST.md,
LICENSE, worker/README.md, worker/SETUP_GUIDE.md, worker/DASHBOARD_SETUP_GUIDE.md
```

*2026-11-11:* the `worker/` lines of this listing are the files that were copied into `NChat-kotlin`. The three guides in its last line were not copied (§27 says why and where their content is). *2026-11-11, evening:* this repository has a `worker/README.md` again. It is a new, short file written here, not one of those guides.

---

## 7. Database schema and relationships

Both backends use the same 22-table SQLite schema. `server/schema.sql` is the idempotent fresh-database bootstrap; `server/migrations/` and `worker/migrations/` contain the same five versioned SQL files. Key relationships and indexes:

| Table | Purpose / important columns | Relationships and indexes |
|---|---|---|
| `users` | `id`, unique `email`, `password_hash`, `full_name`, unique `username`, `avatar_url`, `bio`, `is_admin`, `created_at` | parent of sessions, presence, friend requests, friendships, blocks, messages, groups, calls, statuses, settings, media |
| `sessions` | `id` (`sid`), `user_id`, `expires_at`, `revoked_at`, `user_agent` | FK to users; `idx_sessions_user`; refresh rotation deletes consumed row |
| `presence` | `user_id`, `last_active_at` | FK to users; online threshold 120 s |
| `friend_requests` | sender, receiver, pending/accepted/rejected, timestamps | FKs to users; unique `(sender_id, receiver_id)`; receiver/status and sender/status indexes |
| `friendships` | `user1_id`, `user2_id` | FKs to users; unique pair; indexes on both sides |
| `blocked_users` | `user_id`, `blocked_user_id` | FKs to users; unique pair |
| `messages` | DM content/type/media/thumbnail/file/duration/`client_message_id`/`reply_to`/read/edited/deleted/`deleted_for`/reactions/location/GIF columns | FKs sender/receiver to users; pair+created_at indexes; unique `(sender_id, client_message_id)` for idempotency |
| `groups` | `id`, name, description, avatar, `created_by` | FK creator to users |
| `group_members` | group, user, `admin|member`, `is_muted`, `joined_at` | FKs; unique `(group_id, user_id)`; group/user indexes |
| `group_messages` | group, sender, content/type/media/thumbnail/`client_message_id`/reply/read-edit-delete flags, reactions, `duration` added in 0003 | FKs to groups/users; `(group_id, created_at)` index |
| `calls` | caller, receiver, `audio|video`, status, offer/answer SDP, duration, timestamps | FKs to users; caller/receiver/created_at and receiver/created_at indexes |
| `statuses` | author, type, content/text/style/thumbnail/duration/caption, `privacy`, `view_count`, `created_at`, `expires_at` | FK to users; user/created_at and expiry indexes; 24 h TTL |
| `status_views` | `status_id`, `viewer_id`, `viewed_at` | FKs; unique `(status_id, viewer_id)` |
| `muted_statuses` | viewer, muted author | composite PK |
| `privacy_settings` | user, last-seen/photo/about/status visibility, read receipts, online status | FK to users; 0002 adds about/online columns |
| `notification_settings` | per-user push/message/call/preview/muted-until flags | FK to users; no route currently uses it |
| `notifications` | user, actor, type, JSON payload, read flag | FK to users; no route currently uses it |
| `push_subscriptions` | Web Push endpoint and keys | FK to users; no route currently uses it |
| `media_attachments` | uploader, `file_path`, name, size, MIME, media type, thumbnail, dimensions, duration | FK uploader to users; no FK to messages |
| `group_read_state` | group, member, `last_read_at` high-water mark | added in 0004; FKs; group/user indexes |
| `group_calls` | group, caller, type, active/ended, timestamps | added in 0005; FK to groups/users |
| `group_call_participants` | call, user, `ringing|joined|declined|left|missed`, join/leave times | added in 0005; composite PK; call/user indexes |

**Referential integrity:** migrations enable `PRAGMA foreign_keys=ON`; Rust `db.rs` sets WAL, foreign keys, busy timeout. JSON arrays such as `deleted_for` and `reactions` are stored in TEXT columns. There is no disappearing-message TTL column, invite-link table, device/key table, OTP table, report table, audit-log table, or migration-version table.

---

## 8. API endpoint inventory

### Cloudflare Worker: 81 method+path endpoints

- Root/health/realtime: `GET /`, `GET /health`, `GET /realtime/connect?room=&token=`.
- Auth: `GET /auth/check-email`, `POST /auth/signup`, `POST /auth/login`, `POST /auth/refresh`, `POST /auth/logout`, `GET /auth/me`.
- Users: `GET/PATCH /users/me`, `GET /users/username-available`, `GET /users/search`, `GET /users/:id`, `GET /users`, `POST /users/presence`.
- Friends: `POST /friends/request`, `POST /friends/:id/respond`, `DELETE /friends/request/:id`, `GET /friends/requests`, `GET /friends/sent`, `GET /friends`, `DELETE /friends/:friendId`, `POST /friends/block`, `POST /friends/unblock`, `GET /friends/blocked`.
- Direct messages: `GET /messages/with/:otherId`, `GET /messages/chats`, `POST /messages`, `PATCH /messages/:id`, `DELETE /messages/:id`, `POST /messages/:id/delete-for-me`, `POST /messages/:id/reaction`, `POST /messages/mark-read`, `POST /messages/typing`, `POST /messages/recording`.
- Groups: `POST/GET /groups`, `GET/PATCH/DELETE /groups/:id`, `GET/POST /groups/:id/members`, `DELETE/PATCH /groups/:id/members/:userId`, `POST /groups/:id/leave`, `PATCH /groups/:id/mute`, `GET/POST /groups/:id/messages`, `POST /groups/messages/:messageId/delete-for-me`, `POST /groups/messages/:messageId/delete-for-everyone`, `POST /groups/messages/:messageId/reaction`, `POST /groups/:id/typing`, `POST /groups/:id/recording`, `POST /groups/:id/read`.
- Status: `POST /status`, `GET /status/mine`, `GET /status/feed`, `POST /status/:id/view`, `GET /status/:id/views`, `DELETE /status/:id`, `POST /status/mute`, `DELETE /status/mute/:mutedUserId`, `GET /status/muted`.
- Privacy/admin: `GET/PATCH /privacy`, `GET /admin/stats`.
- Media: `POST /media/upload`, `GET /media/file/*`, `DELETE /media/file/*`.
- 1:1 calls: `GET /calls/turn-credentials`, `POST /calls`, `POST /calls/:id/signal`, `POST /calls/:id/answer`, `POST /calls/:id/end`, `GET /calls/history`.
- Group calls: `POST /group-calls`, `POST /group-calls/:id/join`, `POST /group-calls/:id/signal`, `POST /group-calls/:id/decline`, `POST /group-calls/:id/leave`.

### Rust backend: 72 route patterns

The Rust route table in `server/src/routes/mod.rs` mirrors the above with these differences:

- No `GET /auth/check-email` (Android uses `GET /users/username-available`).
- Adds `GET /media/link` for HMAC-signed expiring media URLs and `POST /messages/with/:other_id/delete-for-me` for clearing a whole DM thread.
- Path parameter names differ (`:other_id`, `:message_id`, `:user_id`, `:muted_user_id`, `*key`) but URL shapes are equivalent.
- `/admin/stats` is gated by `NCHAT_ADMIN_EMAIL`, not a hardcoded address.
- `/media/file/*key` enforces conversation/status/avatar authorization by default; `NCHAT_MEDIA_PUBLIC=1` restores public behavior.
- `/realtime/connect` accepts only `user:<authenticated id>`.
- **Phase 1 branch, 2026-11-10 — behaviour only; no route was added, removed or renamed.** The Rust backend now refuses requests that the Worker still accepts: `GET /groups/:id/members` answers 403 to non-members and no longer returns `email` (also gone from `members[]` inside group objects); `POST /groups/:id/leave` answers 403 to non-members; group message reaction, delete-for-me and delete-for-everyone answer 404 to non-members; `POST /status/:id/view` answers 404 when the caller is outside the status audience or the status has expired; `GET /status/:id/views` answers 404 to anyone but the author; `POST /group-calls/:id/decline` and `/leave` answer 403 unless the caller belongs to the call; `POST /group-calls/:id/signal` answers 403 when `to` is not a current member of the call's group; both signal relays drop the body keys listed in `routes::is_signal_envelope_key` and answer 200 without relaying once the call has ended. Reasons and tests: §19.3.
- **Third Phase 1 turn, 2026-11-10 — behaviour only; still 72 route patterns.** New answers on the Rust backend. **429** when a budget is used up: sign-up and sign-in per address (§9 item 12); `POST /messages`, `POST /groups/:id/messages`, `POST /status` and `POST /media/upload` per account (send budget); `POST /friends/request`, `POST /groups`, `POST /groups/:id/members`, `POST /calls` and a `POST /group-calls` that starts a call per account (contact budget). **400** for text over the limits of `routes::limits` (table in §19.5), for more than 256 `memberIds`, and for a reaction that would be the 65th different one on a message. **404 “User not found”** instead of 500 when `receiver_id`, `user_id` or an entry of `memberIds` names nobody (`/friends/request`, `/friends/block`, `/calls`, `/groups`, `/groups/:id/members`). **403** when a message, status, profile or group is given a media address whose file the caller cannot open. **404** for a media key that is not exactly a key an upload returned. Every **500** has the body `{"error":"Internal server error"}`. `email` and `is_admin` appear only in what an account reads about itself: `/auth/signup`, `/auth/login`, `/auth/me`, `GET` and `PATCH /users/me`, and `GET /users/:id` for the caller's own id. Media answers carry `X-Content-Type-Options: nosniff`, and a stored file that is not a picture, sound or video is answered as `application/octet-stream` with `Content-Disposition: attachment`. No CORS headers unless `NCHAT_CORS_ORIGINS` is set. `/admin/stats` follows `users.is_admin`. Reasons and tests: §19.5.

### Android call coverage

`network/NChatApi.kt` declares 73 suspend methods. A textual caller scan found only `declineGroupCall` with no caller outside `NChatApi`. Known deliberate no-app-caller routes from historical wiring docs remain: `GET /groups/:id/members` (the app uses `GET /groups/:id` for the roster), `DELETE /media/file/*`, and `/admin/stats`. The Android app does not call `/media/link`; it sends a bearer token through Coil/`MediaFiles` instead. The historical `docs/BACKEND-WIRING.md` section claiming five uncalled group-call methods is stale: current `NChatApi` implements and mostly calls them.

---

## 9. Authentication and authorization flow

1. **Sign-up / sign-in:** email and password, minimum password length 6, email regex. Cloudflare exposes a public `GET /auth/check-email`; the Android client uses `GET /users/username-available` after sign-in. There is no phone number, OTP, email verification, password reset, two-step verification, account recovery, or account deletion.
2. **Token issue:** `issueTokens()` creates a session row with a random `sid`, HS256 access JWT (`sub`, 15 min) and refresh JWT (`sub`, `sid`, 30 days). Expired sessions are swept on token issuance. Password hash format is `100000:16-byte-salt-hex:32-byte-hash-hex` (PBKDF2-HMAC-SHA256).
3. **Refresh:** single-use rotation guarded by an atomic `DELETE FROM sessions WHERE id=? AND user_id=?`; a replay returns 401. Android `ApiClient` serializes 401 refresh calls through a mutex and retries once. A failed refresh clears the local session.
4. **Logout:** Android clears tokens immediately, then best-effort calls `POST /auth/logout` to delete the session row; `NChatApp` disconnects realtime when session becomes null. *(From 2026-11-25 there are two ways of leaving: "Log Out" keeps what the phone holds of the account for the same account to find, "Log out and erase" removes it and has the server withdraw the encryption keys — the entry "Log Out keeps the messages…" of 2026-11-25.)* Offline logout cannot revoke the server row until connectivity returns, so the refresh token remains valid until it is used or expires.
5. **REST authorization:** Cloudflare `requireAuth` verifies `Authorization: Bearer` and sets `userId`; Rust `AppState::current_user` does the same and rejects refresh tokens as API credentials. Both protect most routes, but route-level object authorization is inconsistent (see §19).
6. **WebSocket authorization:** token is in the query string because browser WebSocket upgrades cannot set an Authorization header. Cloudflare verifies JWT and rejects a mismatched `user:<id>` room, but allows arbitrary other room names. Rust fails closed and allows only the caller’s own personal room. Reverse proxies must not log query strings.
7. **Privacy/profile masking:** `applyPrivacy` / `apply_privacy_to_list` redact avatar/bio/last-seen/online according to the target user’s `everyone|contacts|nobody` settings and friendship. Read receipts are suppressed when the reader’s `read_receipts` is off; caller identity is masked in `call:incoming`.
8. **Admin:** Cloudflare hardcodes an owner email in `admin.ts`; Rust requires `NCHAT_ADMIN_EMAIL` and denies all admins when unset. Neither has a device/session admin UI.
9. **CORS:** both backends are permissive (`*`), matching the web client’s separate origin. This is tracked as a production hardening item.
10. **Known missing controls:** no server-side device list, no per-device revocation beyond refresh-token deletion, no brute-force/OTP rate limits in the Worker, no account enumeration protection on `/auth/check-email`, no CSRF/XSS audit for web, no audit log, no report flow, no E2EE.
11. **Status audience (Rust only; Phase 1 branch, 2026-11-10):** `privacy::status_visible_to(owner, viewer, per-status privacy)` is the one rule behind every way a status can be seen — the feed (the same rule written in SQL), the `status:new` push, `POST /status/:id/view`, and the status media file. The author always sees their own status. For anyone else: a block in either direction hides it; a per-status value the server cannot evaluate (`contacts_except`, `only_share_with` — no recipient list is stored) hides it; otherwise both the per-status `privacy` and the author's account-wide `status_visibility` must allow the viewer (`everyone` = anyone, `contacts` = accepted friends, `nobody` = no one), so the stricter of the two wins. The feed additionally lists friends' statuses only and honours the viewer's mute list. `GET /status/:id/views` answers the author only. A refused or expired view answers `404 Status not found`, the same as an unknown id, so ids cannot be probed. The Cloudflare Worker stores both settings and enforces neither (§19.1 #5–#6, §19.3 #21).
12. **Limits on credentials (Rust only; third Phase 1 turn, 2026-11-10):** three budgets stand in front of every password hash, asked in this order; a refusal (429) does not count against the later ones. (a) Per address *and* account, sign-up and sign-in: `NCHAT_AUTH_RATE` in `NCHAT_AUTH_WINDOW_SECS` (10 in 300 s). (b) Per account from any address, sign-in only: `NCHAT_AUTH_ACCOUNT_RATE` (30). (c) Per address across all accounts, sign-up and sign-in together: `NCHAT_AUTH_ADDRESS_RATE` (30). “Address” is the peer of the TCP connection (`ratelimit::client_address`). `X-Forwarded-For` is read only when `NCHAT_TRUSTED_PROXIES` is n > 0, and then only its n-th entry from the right — the one the outermost trusted proxy wrote; with fewer entries, or an entry that is not an address, the peer counts. IPv6 clients are counted per /64, IPv4-mapped addresses as IPv4. Sign-in for an address that has no account checks the password against a decoy hash made with the server's round count and answers the same 401. Sign-up refuses an e-mail over 254 characters, a password over 1,024 and a name over 100 before anything is counted or hashed. Sign-in does not refuse long input (an account made before the caps must still get in); an e-mail over 320 bytes goes into the limiter keys as its SHA-256.
13. **Budgets for signed-in accounts (Rust only; same turn):** `AppState::count_send` — `NCHAT_SEND_RATE`, 300 in 60 s per account, over `POST /messages`, `POST /groups/:id/messages`, `POST /status` and `POST /media/upload`. `AppState::count_contact` — `NCHAT_CONTACT_RATE`, 30 in 300 s per account, over `POST /friends/request`, `POST /groups`, `POST /groups/:id/members`, `POST /calls` and a `POST /group-calls` that starts a call; joining a call that is running is not counted. Over budget: 429. All budgets live in memory, per process.
14. **Admin (Rust only; same turn) — replaces the Rust half of item 8:** `/admin/stats` is open to an account whose `users.is_admin` is set and to nobody else. `NCHAT_ADMIN_EMAIL` is read once, at start-up (`AppState::apply_admin_email`): the account that has the address gets the role and every other account loses it; if no account has the address, nobody has the role and the log says so. Unset: the roles in the database are left as they are. Nothing grants the role while requests are being served.
15. **CORS (Rust only; same turn) — replaces the Rust half of item 9:** no CORS headers at all unless `NCHAT_CORS_ORIGINS` lists origins. A listed origin gets GET, POST, PATCH and DELETE with the request headers `Authorization`, `Content-Type` and `Range`; a `*` in the list allows every origin, as before.
16. **What one account learns about another (Rust only; same turn):** `email` and `is_admin` are in `UserRow::user_public` and `UserRow::own_profile` only, which serve the caller's own account (`/auth/signup`, `/auth/login`, `/auth/me`, `GET` and `PATCH /users/me`, `GET /users/:id` with the caller's own id). Every other profile is built by `profile` or `brief`, which have neither field.

---

## 10. Real-time architecture

**Cloudflare:** `GET /realtime/connect?room=<room>&token=<jwt>` verifies the token. It checks only that a room beginning with `user:` equals `user:<token.sub>`; it does not check membership for `dm:`, `group:`, `call:`, or arbitrary rooms. `RealtimeRoom` is a Durable Object with an in-memory `Set<WebSocket>`. It accepts client text frames and relays them to every other socket in the same room; it has no WebSocket Hibernation API, no explicit heartbeat/ping/pong, no authorization on client-sent frames, no durable event sequence, and no backpressure policy beyond a catch/delete on send failure. Server routes mostly call `broadcastToUser`, i.e. they publish to each participant’s personal `user:<id>` room. `roomIdFor`, `groupRoomId`, and `callRoomId` exist in `lib/realtime.ts` but are not used for membership-checked room subscriptions by the Android client.

**Rust:** `realtime::Hub` is an in-process `HashMap<room, HashMap<Uuid, bounded mpsc::Sender>>`. Each socket queue holds 256 messages; slow consumers are removed. `/realtime/connect` rejects every room except `user:<authenticated user>`, ignores inbound text frames, and answers WebSocket ping with pong. A multi-instance deployment needs a shared event bus because the Hub is process-local.

**Android:** `NChatSocket` opens one socket to `user:<id>` with a short-lived access token. It renews the token before a 401 handshake, uses exponential backoff (immediate first retry, capped at 8 s per 1.0.39), wakes on `ensureConnected()`/`onResume`, calls `reconnectNow()` when `NetworkMonitor` sees validated connectivity, and `ServiceLocator` performs `resyncAfterReconnect()` plus outbox flush on reconnect. Typing indicators expire after 6 s; an open conversation polls every 3 s only while the socket is down. A visible Connecting/Reconnecting/Waiting-for-network pill exists. There is no server event ID or cursor; missed-event recovery is a REST resync of chat lists and opened conversations.

**Event coverage observed in source/docs:** `message:new|updated|edit|deleted|delete|reaction|read`, `typing`, `recording`, `group-typing`, `group-recording`, `group-message:*`, `group:created|updated|deleted`, `group-member:*`, `friend:request|accepted|declined|removed`, `status:new|view`, `call:incoming|answered|ended|signal`, and `group-call:incoming|signal|participant-joined|participant-left|participant-declined|ended`. Event names are not authoritative state; REST and database rows are.

---

## 11. Message lifecycle

1. User types or picks media; `ConversationViewModel` calls `ChatRepository`.
2. The repository writes an optimistic message with `DeliveryState.Sending` and a `c-<UUID>` `clientMessageId`, and writes an `OutboxStore` entry before the network request. Voice clips are written to `filesDir/voice-out` first.
3. `ApiClient` sends `POST /messages` or `POST /groups/:id/messages` with snake_case fields. `client_message_id` is the server idempotency key.
4. Cloudflare builds the response payload in memory, then runs the D1 `INSERT` and real-time broadcast concurrently with `Promise.all`. Rust inserts first, then publishes. Neither provides a durable event sequence or transactional outbox.
5. The server response replaces the optimistic row with a real ID/timestamp; the sender’s own socket echo can also reconcile it. `message:read` flips the tick; unread counts are server-owned and refreshed on REST.
6. On failure, `SendRetryPolicy` distinguishes dead radio, transient server error, and permanent refusal. The outbox retries up to five attempts; a failed bubble shows the server’s reason and can be retried. A deleted queued message removes its outbox entry and voice clip.
7. Local `MessageStore` caches the newest 300 messages per account/chat in JSON, painted before the network answer. `ChatListCache`, `GroupListCache`, and `FriendGraphCache` are mirrored from state flows after a complete server answer (`chatsTrusted` / `groupsTrusted` guards). All account-scoped caches are cleared on sign-out.
8. Edits, deletes, tombstones, reactions, replies, forwarding, and read receipts have REST routes and real-time broadcasts. Direct/group deletion semantics differ; group delete-for-everyone has a one-hour window, DM delete-for-everyone is sender-only with no time limit.
9. No disappearing messages, view-once media, server-side message search, chat export, or per-recipient read table exists. Starred messages, drafts, pinned messages, archive, and wallpaper are deliberately device-local.

---

## 12. Media lifecycle

1. Android picks/captures a file, strips EXIF/GPS, downscales photos to 1600 px JPEG 85, produces a 320 px thumbnail, and streams `multipart/form-data` to `POST /media/upload` with a determinate progress ring.
2. Cloudflare stores the object in R2 at `<userId>/<newId>.<ext>` and records `media_attachments`; it returns an absolute `/media/file/<key>` URL built from `PUBLIC_API_URL`. Rust stores under `NCHAT_DATA_DIR/media/<key>` and applies `NCHAT_MAX_UPLOAD_MB` (default 100).
3. Messages carry `media_url`, `thumbnail_url`, `type`, `fileName`, `fileSize`, `duration`; web-originated rows may put the URL in `content`, so the Kotlin mapper falls back to `content`.
4. Cloudflare `GET /media/file/*` is **public** and has `cache-control: public, max-age=31536000, immutable`, `accept-ranges: bytes`, and 206 `content-range` support. This is a confirmed high-risk finding.
5. Rust `GET /media/file/*key` is private by default: it accepts a signed `?exp=&sig=` link from `/media/link` or checks the bearer token against uploader, DM participants, group membership, unexpired status audience/privacy, or avatar usage; strangers get 404. It streams bytes from disk and validates path traversal (`..`, absolute paths, backslashes). `DELETE /media/file/*` is uploader-only in Cloudflare and owner-only in Rust tests.
6. Android `MediaImages` adds `Authorization: Bearer` only for the configured origin, renews once on 401, and caps the Coil disk cache at 128 MB. `MediaFiles` downloads audio/video through the authenticated client to a local file because `MediaPlayer`/`VideoView` cannot attach the header. It checks audio magic numbers and caches played clips.
7. No storage quota, duplicate-upload deduplication, malware scanning, MIME allowlist/signature verification, upload cancellation API, media cleanup job, expiring Cloudflare signed URL, or public/private cache separation exists. Thumbnail/waveform JSON in `thumbnail_url` is a compatibility hack, not a typed media schema.
8. **Rust media rules after the third Phase 1 turn (2026-11-10)** — this replaces the access part of item 5. *Reading* (`access::can_read`): the key must be exactly the `file_path` of a `media_attachments` row; the disk reads `a//b` and `a/./b` as `a/b`, the server does not. The uploader may always read. Anyone else may read if at least one of these is true: a 1:1 message they sent or received mentions the key; a message in a group they belong to mentions it; a status that has not expired and that they may see (§9 item 11) mentions it; it is somebody's profile picture or a group's picture. A signed link from `/media/link`, which is given only to someone who may read, works without a token until it expires. *Storing an address* (`media::ensure_attachable`): `media_url` and `thumbnail_url` of a message or group message, `content_url` and `thumbnail_url` of a status, and `avatar_url` of a profile or a group are accepted only if the caller may read every file of this server that the address names; otherwise 403. *Answering:* always `X-Content-Type-Options: nosniff`; `audio/*`, `video/*` and the picture types jpeg, png, gif, webp, bmp, avif, heic and heif keep their stored type; anything else — HTML and SVG included — is sent as `application/octet-stream` with `Content-Disposition: attachment` and `Content-Security-Policy: default-src 'none'; sandbox`. *Uploading:* counted against the send budget; the key keeps the file's extension only if it is 1–16 ASCII letters or digits; a file name or declared type over 512 characters is refused. With `NCHAT_MEDIA_PUBLIC=1` none of the read or store checks apply. Still true from item 7: no quota, no check of the bytes against the declared type, no cleanup.

---

## 13. Push notification architecture

**Implemented:** Android local system notifications via `NcNotifications`: per-chat channels, mute-aware importance, `MessagingStyle` with the last six lines, sender photos through authenticated Coil, inline `RemoteInput` reply, group summary and launcher badge, tap deep links to a specific message/call, friend-request/group/call/missed-call alerts, notification actions, and `POST_NOTIFICATIONS` runtime request. `BackgroundSyncService` is a `dataSync` foreground service with `START_STICKY` and a 60 s watchdog that keeps the existing realtime socket alive when the app is not in the foreground; a visible low-importance “connected” notification and optional battery-exemption request disclose that cost. `NotificationReplyReceiver` and `CallActionReceiver` are not exported.

**Not implemented:** FCM, native high-priority push when the process is dead, server-side push token registration/refresh/invalid-token cleanup, Web Push routes, notification deduplication across devices, delivery receipts for push, or use of `notification_settings` / `notifications` / `push_subscriptions` tables. `VAPID_*` are declared in Cloudflare `Env` and docs but no worker route uses them. Do not describe this architecture as real push parity; it is a foreground-socket/local-notification workaround.

---

## 14. Audio/video calling architecture

**1:1:** `CallRepository` + `WebRtcEngine` use `org.webrtc`. The caller creates an offer and posts it with `POST /calls`; the callee receives `call:incoming`, answers with `POST /calls/:id/answer`, and the caller receives `call:answered`. ICE candidates trickle through `POST /calls/:id/signal` and are queued if they arrive before a peer connection exists. `GET /calls/turn-credentials` mints short-lived Cloudflare Realtime TURN credentials server-side; public STUN is fallback. State is Ringing → Connecting → Live → Ended; the timer starts only on ICE/DTLS connect. Guard rails: 45 s ring, 20 s connecting, 30 s disconnect grace with visible Reconnecting state. Microphone/camera permissions are requested before dialing/answering. Mute, speaker, camera flip, foreground call UI, and call history exist.

**Group calls:** `/group-calls` routes and `group_calls` / `group_call_participants` tables support start/join/signal/decline/leave and participant events. `GroupCallSession` holds one audio source/track and one `PeerConnection` per participant, with perfect-negotiation glare handling. Media topology is a **mesh with no SFU**; group **video** calls are explicitly out of scope. Group call invites render a card with Join / Not now and expire after 45 s. `declineGroupCall` is currently an uncalled API method.

**Verification limit:** source and signaling tests exist, but no controlled two-device test in this session proves actual audio/video media flow, TURN relay across NATs, Bluetooth routing, background call continuity, or group-call scaling. A successful signaling exchange is not evidence that media flowed.

---

## 15. Encryption and key management

- **Transport:** release APK is HTTPS-only by default; debug manifest permits cleartext for local Rust development. WebSocket derives `wss://` from the same root. TLS should be terminated by Cloudflare or a trusted reverse proxy for the Rust server.
- **Credentials:** access/refresh tokens and identity are stored in `SharedPreferences` wrapped by `SecurePrefs` AES-256-GCM with an Android Keystore key; legacy plaintext values are read defensively and re-encrypted. If Keystore is unavailable the store degrades to plaintext rather than locking the user out; `isEncrypted` reports the state.
- **Server secrets:** `JWT_SECRET` / `NCHAT_SECRET` sign JWTs and Rust media links. Rust warns and uses an ephemeral key if unset. Cloudflare secrets are supplied by Wrangler/dashboard. CORS is permissive. Neither backend has a KMS/HSM, secret rotation procedure, or certificate pinning.
- **Password hashes:** PBKDF2-HMAC-SHA256, 100,000 iterations, 16-byte salt, 32-byte derived key, byte-compatible between Worker and Rust. Current OWASP guidance recommends 600,000 iterations for PBKDF2-HMAC-SHA256 [1](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html). Migration must preserve the stored iteration prefix and be tested against a database copy.
- **Signing:** `.github/nchat-demo-keystore.b64` and the workflow’s public demo key/password are intentionally committed for update compatibility. The pinned certificate SHA-256 is `429c0bb9664496faaa275638852d4e6b366bfb203c4e5c6d6b60101106e67912`. Any differently signed APK cannot update existing installs. This key is not a secure production credential.
- **Secret hygiene:** a historical Cloudflare dashboard setup guide in the backend repository contains a ready-made static JWT secret example. If that value was ever used, treat it as exposed and rotate it with explicit authorization. This document deliberately does not repeat secret values.
- **E2EE:** **on the backend since 2026-11-24 (pull request #98, merge commit `72c3d13`); in the app that every installed app is offered since the version raise to 1.0.78 (86) of 2026-11-27** (the entry "Pull request #101 merged and the backend deployed; version 1.0.78…") — until then it was a file on the release page for whoever installed it by hand. A chat is encrypted once both people have the new app, a group once every member has it; what an app of 1.0.77 writes is stored readable, and TLS/JWT/Keystore storage must not be described as E2EE. **Not built:** more than one phone per account — the owner's decision of 2026-11-27 is that one phone per account stays. **Merged on 2026-11-27 (pull request #101, merge commit `0b15f86`; the backend deployed at 15:55:17 UTC; the entry "The signed prekey is replaced every week…"; not seen on a phone):** the signed prekey is replaced every week, through a route of its own on the backend. **In the new app:** everything a conversation carries — texts, locations, photos, videos, voice messages, documents — is sealed end to end, with one person (X3DH + Double Ratchet over P-256) and in a group (a chain per member, handed over in one-to-one envelopes); two users can compare a security code, a change of a contact's keys is announced in the chat, and messages are marked (a lock on sealed ones, "Not encrypted" on everything else in an encrypted chat). Statuses, profile pictures and group names are not encrypted. In the same build: what the phone keeps beside its keys is sealed for the account that is signed in; the security code can be scanned; the encrypted history can be saved to a file under a passphrase and restored after signing in again (PBKDF2-HMAC-SHA-256, 600,000 rounds; AES-256-GCM in numbered pieces). **On phones:** the owner ran it on 2026-11-25 and reports that everything worked; that report, in the owner's words, is all that is known of the test (the entry "The owner's test on phones…"). **Since 2026-11-27 (pull request #100, merge commit `27eb166`; not seen on a phone yet — the owner tests it later, the entry "The owner's word: merge, and raise the version…"):** "Log Out" keeps the messages and the keys on the phone for the same account, "Log out and erase" is a button of its own, and what a phone cannot show is one notice with the way to a backup instead of a line per message. The encryption tests run on emulators of Android 7 and 14, and the app starts there as far as its sign-in screen. The state of that work, its design rules and its limits are in the "E2EE Batch …" entries at the end of this file; read the newest one first.

---

## 16. Android application architecture

- Single Activity (`MainActivity`), `NChatApplication` installs crash logging and the authenticated Coil loader. `NChatApp` gates MissingServer → Auth → ProfileSetup → Main, opens realtime on session, refreshes profile, and sends a presence heartbeat every 60 s.
- Navigation is a custom `NcNavigator` with a `HomeTab` and a `SnapshotStateList` back stack, not Navigation-Compose. Tabs: Chats, Status, Groups, Discover, History. Conversation, Settings, profile, cropper, and group screens are pushed onto the stack.
- `ServiceLocator` is the composition root: `BuildConfig.NCHAT_API_BASE` → `ApiClient`/`NChatSocket` → `NChatApi` → remote repositories (auth, profile, chat, friend, status, call, preferences). There are no in-memory demo repositories or seeded fake data in current source.
- ViewModels expose `StateFlow`; repositories merge REST, socket events, local caches, and outbox state. `RemoteChatRepository.kt` is 2,634 lines and is a known decomposition debt.
- Local JSON stores: `ChatListCache`, `GroupListCache`, `FriendGraphCache`, `MessageStore`, `OutboxStore`, `BlockedContactsStore`, `DraftStore`, `StarredStore`, `PinnedMessageStore`, `ArchivedStore`, `WallpaperStore`, `VoiceClipStore`, `StorageReport`. These are account-scoped and cleared on sign-out; no Room/SQLCipher local database.
- Permissions declared: INTERNET, ACCESS_NETWORK_STATE, RECORD_AUDIO, CAMERA, MODIFY_AUDIO_SETTINGS, BLUETOOTH_CONNECT, REQUEST_INSTALL_PACKAGES, POST_NOTIFICATIONS, FOREGROUND_SERVICE(_DATA_SYNC), REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, coarse/fine location. Runtime requests exist for notifications, call mic/camera, location, gallery/camera pickers, and battery exemption. There is no privacy-policy/terms onboarding, contacts permission/sync, or comprehensive permission-denial recovery UI.
- Startup/update: `StartupUpdateGate` reads `version.json`, shows a full-screen update page with release notes and live progress, falls back to Android DownloadManager for direct-transfer timeouts, verifies package/version/signing certificate, and installs via non-exported `FileProvider`. *Update 2026-11-10 (1.0.75, Phase 1 branch):* the page also looks for a release when the app returns to the foreground — `MainActivity.onResume` → `UpdateForeground` → `updateCheckDue` (six hours after an answer, one minute after a failed look) — and a look that finds a release makes the offer again; the “Install unknown apps” step is shown as a step, and the install continues by itself on return; the signer of a file is asked for with both PackageManager flags on Android 9+ (§19.4 #24). The gate is still inside `HomeRoot`, so only signed-in users see it.
- Accessibility/dark mode/tablet/landscape: no dedicated implementation or tests found. `configChanges` handles orientation/size/uiMode in the Activity; resource configurations are English-only.
- Crash handling: `CrashLog` writes `last-crash.txt` and an external copy; `CrashReportScreen` displays it on next launch. `ApiLog` records request path/status/duration/error and Settings ▸ Sync check probes endpoints.

---

## 17. UI/UX design system

Preserved exact design decisions from `eagle-x.md`:

| Token | Value |
|---|---|
| Brand gradient | `#8B5CF6 → #A855F7 → #D946EF` |
| Body gradient | `#F5F3FF → #FAF5FF → #FDF4FF` |
| Own bubble | violet → purple, white text |
| Composer | `#A855F7 → #8B5CF6 → #7C3AED`, radius 28 dp |
| Incoming bubble | white, slate text, 1 dp hairline |
| Typing indicator | violet-500; read ticks sky-500; online dot `#22C55E` |
| Glass | `rgba(255,255,255,.22)` + 18 px blur + `saturate(150%)` + border opacity `.55` |
| Error / success banners | `#FEF2F2`/`#FECACA`/`#DC2626`; `#F0FDF4`/`#BBF7D0`/`#16A34A` |
| Group call background | `#0F172A → #2E1065 → #0F172A` |

Shape/spacing: chat avatar 56 dp/radius 16 dp, header avatar 40 dp circle, group sender avatar 30 dp, bubbles radius 16 dp with 6 dp tail and max width 300 dp, meta 10 sp, screen padding 16 dp, list rows separated by 2 dp. Signature motion curve `cubic-bezier(0.16, 1, 0.3, 1)`; tab chip tints 120 ms, scale 140 ms, press 90 ms; overlays 200–260 ms; typing dots 1400 ms cycle with 150 ms stagger. Tab switching is a plain composition swap; backgrounds are static; no per-row entry animations, no per-row shadows, no snapshot-backed layout maps. Lists must use stable keys, hoisted `LazyListState`, one flexible weighted child, single-line tokens with ellipsis, and fixed leading/trailing columns.

---

## 18. Feature implementation matrix

### 18.1 Primary status table

All dates are 2026-11-09 unless a row says otherwise: rows touched by the Phase 1 Rust work are dated 2026-11-10 and mark what was added. (Corrected on 2026-11-10; this sentence used to read “All dates are 2026-11-09.”) “Evidence” means source inspection, local test output, or CI result; it does not mean unverified end-to-end product behavior.

| Feature | Status | Implementation location | Evidence | Remaining work | Last updated |
|---|---|---|---|---|---|
| Phase 0 audit + `agent.md` | COMPLETED | `agent.md` | This document; verification log §36 | Append future handover entries | 2026-11-09 |
| Markdown consolidation | COMPLETED | root/docs/server Markdown removal | Appendix D ledger; Git diff after commit | None | 2026-11-09 |
| Android signed APK CI at main head | COMPLETED | `.github/workflows/build-apk.yaml` | check-run `build` success on `d87b703`; run `42584666249` | Keep green on session branch | 2026-11-09 |
| Worker TypeScript typecheck | COMPLETED | `worker/src/**` | `npm run typecheck --prefix worker` exit 0 in fresh clone **2026-11-11:** `worker/` is now in this repository; there `npm ci` and `npm run typecheck` exit 0 and `wrangler deploy --dry-run` bundles (169.88 KiB) — run locally | Add authorization tests **2026-11-11:** and a CI workflow for `worker/`; both are the first step of the next task (§33) | 2026-11-11 |
| Web frontend typecheck/build | COMPLETED | `nchat-friends/src/**` | `npm run type-check`, `npm run build` exit 0; 1649 modules | Visual/live-device QA | 2026-11-09 |
| APK signing verification unit tests | COMPLETED | `.github/scripts/test_verify_release_apk.py` | `python3 -m unittest ...`: 7 tests OK | None for current scope | 2026-11-09 |
| Repository/branch inventory | COMPLETED | Git/GitHub API | §2, §3, §36 | Refresh each session | 2026-11-09 |
| Competitor comparison + roadmap | COMPLETED | §18.2, §18.3, §33 | This document; public sources in Appendix F | Update as features land | 2026-11-09 |
| Rust backend integration tests at HEAD | COMPLETED | `server/tests/*.rs`, `.github/workflows/backend.yml` | 18 tokio tests defined; last green run `42491305703` at prior SHA; no run on `d87b703` **2026-11-10:** run `42779970114` green on `main` `a867fdd` (the 18 tokio tests). Phase 1 branch: 63 tokio integration tests (`api` 9, `authz` 45, `groups_status_calls` 4, `media` 5) + 16 unit tests, `cargo test` green on `a1d2398`, run `42794684951` | Run on HEAD; add authorization cases **2026-11-10:** both done on the Phase 1 branch (not merged). Add a refusal test with every new route. Green logs cannot be read from the sandbox: the counts come from the source and from the two red logs | 2026-11-10 |
| Cloudflare Workers deployment | IMPLEMENTED_UNVERIFIED | dashboard Workers Builds | two check-runs failed on `616a9e6`; no dashboard log access **2026-11-11:** failed on all 23 commits from `78af299` (2026-11-03 05:09 UTC) to `616a9e6`; last green `7916475`; Cloudflare is still connected to `nchat-friends` **2026-11-11, evening:** the status was `BLOCKED` until now. The owner connected the Worker's build to `NChat-kotlin` (settings in §27, as the owner reported them). Connecting started no build, and none from this repository had been seen when this was written | Dashboard/build-log access, fix and redeploy with authorization **2026-11-11:** the owner connects the Worker's build to `NChat-kotlin` (root `worker`) and, if it fails, copies the build log into the chat — steps in §27 **2026-11-11, evening:** read the check `Workers Builds: nchat-friends` on the merge commit of pull request #91 (§33, “First steps for the next session”); if it failed, the owner copies the log into the chat | 2026-11-11 |
| Email/password registration | IMPLEMENTED_UNVERIFIED | `feature/auth`, `RemoteAuthRepository`, `/auth/signup` | Source + Rust `signup_login_refresh_logout` test | Manual two-device journey; error/duplicate/expired-session tests | 2026-11-09 |
| Phone/OTP registration | NOT_STARTED | N/A | no OTP/phone columns or routes | Full design, delivery, rate limits, expiry, brute-force tests | 2026-11-09 |
| Login + session restore | IMPLEMENTED_UNVERIFIED | `TokenStore`, `NChatApp`, `/auth/login` | Source + Rust auth test | Offline/suspended/revoked-token/manual scenarios | 2026-11-09 |
| Refresh-token rotation / logout | IMPLEMENTED_UNVERIFIED | `ApiClient`, `/auth/refresh`, `/auth/logout` | Source + Rust auth test | Offline logout, old-token rejection, second-device tests | 2026-11-09 |
| Device/session management | NOT_STARTED | N/A | `sessions.user_agent` exists but no UI/API | Dedicated session model, list/revoke, login alerts | 2026-11-09 |
| Account deletion / data export | NOT_STARTED | N/A | no route/table | Design with retention, media cleanup, authorization tests | 2026-11-09 |
| Password reset / 2FA / recovery | NOT_STARTED | N/A | no route/table | Full secure flow | 2026-11-09 |
| Profile setup and management | PARTIALLY_IMPLEMENTED | `ProfileSetupScreen`, `ProfileScreen`, `RemoteProfileRepository` | Source + `ProfileSetup*` unit tests | Phone/email visibility, server sync of all settings, cross-device tests | 2026-11-09 |
| Onboarding privacy/terms/permissions | PARTIALLY_IMPLEMENTED | `MainActivity`, `CallPermissions`, `ServiceLocator` | Manifest + runtime requests | Privacy policy, ToS, first-launch explanation, denial recovery, accessibility | 2026-11-09 |
| Chat list, unread, previews, pin, mute, archive | IMPLEMENTED_UNVERIFIED | `ChatsScreen`, `RemoteChatRepository`, local stores | Source + `ChatPreviewTest` etc. | Server-backed pin/archive/mute where required; UI tests | 2026-11-09 |
| One-to-one messaging | IMPLEMENTED_UNVERIFIED | `NChatApi`, `RemoteChatRepository`, `/messages/*` | Source + Rust `messaging_flow` test **2026-11-10:** (Rust, Phase 1 branch) `authz.rs`: a stranger gets 403 on send, typing, recording and mark-read; a third party gets 404 on edit, delete, react and delete-for-me of someone else's message and reads nothing of the conversation | Two-device E2E, authorization tests, failure injection **2026-11-10:** Rust authorization tests exist; the Worker still accepts a DM without friendship or block checks (§19.2) | 2026-11-10 |
| Delivery/read status + typing/recording | IMPLEMENTED_UNVERIFIED | `DeliveryGate`, `NChatSocket`, `/messages/*` | Source + `DeliveryGateTest` | Multi-device receipt/typing expiry tests | 2026-11-09 |
| Offline outbox / local caches / resync | IMPLEMENTED_UNVERIFIED | `OutboxStore`, `MessageStore`, `NetworkMonitor`, `NChatSocket` | Source + `OutboxStoreTest`, `MessageStoreTest`, `NetworkMonitorTest` | Process-death, duplicate-prevention, conflict tests | 2026-11-09 |
| Multi-device synchronization | PARTIALLY_IMPLEMENTED | personal-room fan-out, account-scoped caches | Source; no device registry | Linked-device identity, read-state sync, pending-message safety | 2026-11-09 |
| Reply/forward/edit/delete/reactions | IMPLEMENTED_UNVERIFIED | `RemoteChatRepository`, `MessageActionsMenu`, `/messages/*`, `/groups/messages/*` | Source + policy unit tests **2026-11-10:** (Rust, Phase 1 branch) group reaction, delete-for-me and delete-for-everyone require current membership (`0ec858c`); DM message actions were already participant-checked; both are covered by `authz.rs` | Server authorization tests, tombstones, edit-history policy **2026-11-10:** server authorization tests done for Rust; Worker unchanged (§19.1 #7, §19.3 #19). Forwarded media can become unreadable on Rust (§19.3 #23) | 2026-11-10 |
| Star/pin/search/multi-select/drafts/wallpaper | PARTIALLY_IMPLEMENTED | device-local stores and `ChatSearchOverlay` | Source + historical docs | Decide which should be server-synced; no wire format today | 2026-11-09 |
| Media upload/download/playback | IMPLEMENTED_UNVERIFIED | `MediaPreparer`, `MediaImages`, `MediaFiles`, `/media/*` | Source + Rust media tests | Cloudflare private media, MIME/quota/cleanup, progress/failure E2E | 2026-11-09 |
| Voice messages | IMPLEMENTED_UNVERIFIED | `VoiceRecorder`, `VoiceWaveform`, `VoiceClipStore`, `MessageBubble` | Source + `VoiceClipStoreTest` | Playback interruption, seek, speed, background, upload recovery tests | 2026-11-09 |
| Friends/requests/blocking | PARTIALLY_IMPLEMENTED | `DiscoverScreen`, `RemoteFriendRepository`, `/friends/*` | Source + Rust friend test **2026-11-10:** (Rust, Phase 1 branch) `authz.rs`: only the receiver can answer a friend request; unfriending someone who is not a friend sends them nothing (`d247d39`) | Reconcile destructive Worker block vs device-local/Rust block; auth tests **2026-11-10:** Rust auth tests added; block-policy reconciliation and the Worker untouched | 2026-11-10 |
| Contact synchronization | NOT_STARTED | N/A | no contacts permission/sync | Permission, hashing, privacy, server matching | 2026-11-09 |
| Group creation, roster, roles, messages | IMPLEMENTED_UNVERIFIED | `Group*Screen`, `RemoteChatRepository`, `/groups/*` | Source + Rust group lifecycle test **2026-11-10:** (Rust, Phase 1 branch) member list and every message action are members-only, leaving requires membership, member e-mails are no longer returned (`0ec858c`); 11 group tests in `authz.rs` | Fix member-list/reaction authorization; invite links; role tests **2026-11-10:** member-list and reaction authorization fixed in Rust only; all of it is still open in the Worker (§19.1 #4, #7; §19.3 #11, #17, #19) | 2026-11-10 |
| Invite links / join requests / ownership transfer | NOT_STARTED | N/A | no table/route | Schema migration + authorization + UI | 2026-11-09 |
| Status/stories creation/viewing/views/mute | PARTIALLY_IMPLEMENTED | `StatusScreen`, `StatusViewer`, `StatusRepository`, `/status/*` | Source + Rust status test **2026-11-10:** (Rust, Phase 1 branch) one audience rule for feed, `status:new`, view, viewer list and media (`b647f5a`, §9 item 11); 14 status tests in `authz.rs` and a truth-table unit test | Privacy enforcement on feed/direct/media; viewer ownership; E2E **2026-11-10:** privacy enforcement and viewer ownership done in Rust; Worker unchanged; selected/excluded-contact audiences have no schema (Rust shows such a status to its author only); E2E still missing | 2026-11-10 |
| Global user / in-chat / media search | PARTIALLY_IMPLEMENTED | `/users/search`, `ChatSearchOverlay`, `ChatMediaSheet` | Source + web username-search commit | Server message search, filters, pagination, privacy tests | 2026-11-09 |
| 1:1 WebRTC calls | IMPLEMENTED_UNVERIFIED | `WebRtcEngine`, `CallRepository`, `/calls/*` | Source + Rust call signaling test **2026-11-10:** (Rust, Phase 1 branch) a signal body cannot rewrite the event around it, and an ended call relays nothing (`84ceec5`, `feb3600`); 4 call tests in `authz.rs` | Actual media-flow E2E, TURN across NAT, background call **2026-11-10:** the Worker relay still spreads the request body over the event (§19.3 #12) | 2026-11-10 |
| Group voice calls | PARTIALLY_IMPLEMENTED | `GroupCallSession`, `/group-calls/*` | Source + Rust group-call test **2026-11-10:** (Rust, Phase 1 branch) decline and leave require belonging to the call; signals reach only current members of the call's group, cannot rename their call or sender, and stop when the call ends (`84ceec5`, `feb3600`); 9 group-call tests in `authz.rs` | Group video, decline caller, SFU evaluation, scale tests **2026-11-10:** Worker unchanged (§19.3 #12–#16). Android matches group-call events by name fragments and never removes a leaver (§24 item 18). Removing a member from a group does not end their part in a running call | 2026-11-10 |
| Group video calls / SFU | NOT_STARTED | N/A | mesh/audio-only comments | SFU or bounded mesh with measured capacity | 2026-11-09 |
| Local + background notifications | IMPLEMENTED_UNVERIFIED | `NcNotifications`, `BackgroundSyncService`, manifest | Source; historical release notes | Doze/OEM/notification-channel/permission-denial tests | 2026-11-09 |
| FCM / real server push | NOT_STARTED | N/A | no Firebase dependency/route | Token lifecycle, retry, dedupe, background delivery tests | 2026-11-09 |
| Privacy settings backend enforcement | PARTIALLY_IMPLEMENTED | `/privacy`, `lib/privacy.ts`, `server/src/privacy.rs` | Source + Rust privacy redaction test **2026-11-10:** (Rust, Phase 1 branch) the account-wide `status_visibility` is now applied to statuses (`b647f5a`, test `account_level_status_visibility_is_enforced`) | Status privacy, read receipts across devices, group/profile edge cases **2026-11-10:** status privacy done in Rust; the Worker stores `status_visibility` and never reads it in `status.ts` | 2026-11-10 |
| Blocking enforcement | PARTIALLY_IMPLEMENTED | `/friends/block`, `BlockedContactsStore`, Rust `ensure_direct_access` | Source + Rust tests **2026-11-10:** (Rust, Phase 1 branch) a block in either direction now also hides statuses, their media and the `status:new` push (`b647f5a`, four tests). A block on DMs was already enforced and tested (`api.rs`); a block on ringing was already enforced and is now guarded by `blocked_user_cannot_ring` | Make both backends non-destructive and consistent **2026-11-10:** unchanged — the two backends still block differently | 2026-11-10 |
| WebSocket room authorization | PARTIALLY_IMPLEMENTED | `worker/src/index.ts`, `server/src/realtime.rs` | Rust fails closed; Cloudflare partial | Cloudflare room membership/fail-closed, DO hibernation, frame validation | 2026-11-09 |
| Private media authorization | PARTIALLY_IMPLEMENTED | `server/src/routes/media.rs`, `worker/src/routes/media.ts` | Rust tests pass in last CI; Cloudflare public read **2026-11-10:** (Rust, Phase 1 branch) status media follows the status audience, including blocks and audiences the server cannot evaluate (`b647f5a`, three tests in `authz.rs`) | Cloudflare private R2/Worker proxy + signed links + tests **2026-11-10:** Cloudflare work unchanged. Rust: media that is referenced from more than one kind of conversation is over-restricted (§19.3 #23, discovered, not fixed) **Third turn:** Rust — #23 fixed; a media address is stored only if its sender can open the file; exact keys only; types a browser could run are sent as downloads (`e0f3b5a`; §19.5 #23, #30–#33). Open in Rust: the file of a message deleted for everyone stays reachable (§19.5, “Not fixed”) | 2026-11-10 |
| Rate limiting / brute-force protection | PARTIALLY_IMPLEMENTED | `server/src/ratelimit.rs`, web client local limiter | Rust auth limiter source; no Worker limiter | Durable/edge rate limits, IP/device/account limits, tests **2026-11-10:** Rust — a sign-in budget per account (`dd4b497`, §19.4 #28); then, third turn, the real connection address, a credential budget per address, and send and contact budgets per account, all with tests (`b15a73c`, `e0f3b5a`; §19.5 #37–#39). Still in memory and per process. The Worker had no rate limiting when it was last read (§19.4 #28) | 2026-11-10 |
| Input validation / abuse prevention | PARTIALLY_IMPLEMENTED | route bodies, `MediaPreparer`, `validation.ts` | Source | Central schemas, MIME/size, SSRF/path traversal, fuzz tests **2026-11-10 (third turn):** Rust — text sizes, reaction counts, upload names, unknown ids and 500 answers without internal text, with tests (`b15a73c`, `e0f3b5a`; §19.5 #33–#36). Still open: a central schema, checking a file's bytes against its declared type, and the fields listed under §19.5 “Not fixed” | 2026-11-10 |
| Database migrations | PARTIALLY_IMPLEMENTED | five SQL files, `schema.sql` | §25 and package scripts | Version table/runner, 0003–0005 scripts, copy-based migration tests | 2026-11-09 |
| Backup/restore | NOT_STARTED | N/A | docs only recommend backup | SQLite-aware backup, media backup, restore drill | 2026-11-09 |
| Audit logs / monitoring / alerting | PARTIALLY_IMPLEMENTED | `ApiLog`, `CrashLog`, tracing | Source | Server audit events, structured metrics, alerting, retention | 2026-11-09 |
| E2EE | IMPLEMENTED_UNVERIFIED — merged 2026-11-24 (pull request #98, `72c3d13`): the backend is deployed; run on phones by the owner on 2026-11-25, who reports that everything worked — no more is known of that test than this. Merged 2026-11-27 (pull request #100, `27eb166`), not seen on a phone: what a log-out does and how a phone says what it cannot show (the entry "Log Out keeps the messages…"). Merged 2026-11-27 (pull request #101, `0b15f86`, backend deployed), not seen on a phone: the signed prekey replaced every week. **Offered to every installed app as 1.0.78 (86) since 2026-11-27 — on the owner's word, before the owner's test of what #100 and #101 brought** (*NOT_STARTED until 2026-11-23*) | `app/…/network/E2ee*.kt`, `SealedMedia.kt`, `SecurityCode.kt`; `worker/src/routes/keys.ts`, `groups.ts`, `media.ts`, `messages.ts`; migrations 0008, 0009 | CI green on all three workflows; 282 backend tests, 352 JVM tests, 290 of them also on emulators of Android 7 and 14, where the shrunk app also starts; mutation testing (E2EE entries at the end of this file). Since pull request #100: 388 JVM tests, 296 of them on the emulators, green on `main` at `27eb166`. Since pull request #101: 418 JVM tests, 324 of them on the emulators, 290 backend tests, green on `main` at `0b15f86` | The owner's test on the phone of what pull requests #100 and #101 brought — the six tests in the entry "The signed prekey is replaced every week…" — which the owner does later (the owner's word of 2026-11-27), and the owner's answers. The owner ran the SQL in the D1 console and said so (2026-11-24). **Not built:** more than one phone per account (device keys, linking, multi-device) — it stays so, the owner's decision of 2026-11-27. Backup, QR code, marks in the lists and sealing of the phone's own files are built; `targetSdk` is left at 34 on purpose | 2026-11-27 |
| Disappearing / view-once media | NOT_STARTED | N/A | no TTL/view-once columns | Schema, enforcement, client expiry, media deletion | 2026-11-09 |
| Report user/message | NOT_STARTED | N/A | no route/table | Report flow, moderation, privacy-preserving evidence | 2026-11-09 |
| Admin/stats | IMPLEMENTED_UNVERIFIED | `/admin/stats` | Source; no Android surface **2026-11-10:** (Rust, Phase 1 branch) test `admin_stats_are_denied_to_ordinary_accounts` | Role-based auth instead of hardcoded email; tests **2026-11-10:** a Rust denial test exists; role-based authorization still open in both backends **Third turn:** Rust — the gate is the stored role `users.is_admin`, with three tests (`b15a73c`, §19.5 #43); the Worker was not changed | 2026-11-10 |
| In-app updater | IMPLEMENTED_UNVERIFIED | `core/update/*`, `feature/update/UpdateGate.kt`, `version.json`, workflow | Source + 7 Python signing tests + green Android CI. *2026-11-10:* repaired on the Phase 1 branch as 1.0.75 (§19.4 #24–#27); 22 JVM tests on the pure rules, one of them seen failing before the signer fix | Install/upgrade on a real device (never done in any recorded session), mirror/failure tests, the page behaviour added in 1.0.75 **Third turn:** 1.0.75 is what the merge of pull request #89 releases; first thing to check afterwards on a phone: 1.0.74 offers it and it installs | 2026-11-10 |
| UI/UX design system | IMPLEMENTED_UNVERIFIED | `core/designsystem/*`, feature screens | Source + historical design rules | Compose UI tests, accessibility, dark mode, tablet, low-end profiling | 2026-11-09 |
| Accessibility / dark mode / tablets | NOT_STARTED | N/A | no dedicated implementation/tests | Full audit and implementation | 2026-11-09 |
| Performance/load measurement | NOT_STARTED | N/A | no measured results in repo | Instrumented API/DB/WS/media/call/Android benchmarks | 2026-11-09 |
| End-to-end/manual scenario tests | NOT_STARTED | N/A | backend checklist exists but no execution evidence | Scenarios in §29 on real devices/staging | 2026-11-09 |
| Phase 1 critical security, both backends (§33) | IMPLEMENTED_UNVERIFIED | `server/src/routes/*`, `server/src/privacy.rs`; Worker `worker/src/routes/*` | Rust: merged to `main` via PR #89 with 94+26 tests green. Worker: PR #92 (2026-11-22) then PR #93 (2026-11-23, `b0cf659`) merged; `Workers Builds: nchat-friends` success 03:16:31 UTC, `Typecheck and test` (npm audit, typecheck, both suites) success; live probes 2026-11-23 confirm the #93 code is serving | Owner post-deploy device check (sign-in, chat, photo, voice, search, large upload); residual-risk decisions of the 2026-11-23 entry (notification delivery races, reaction-toggle idempotency, signup enumeration → Phase 2, production load of media scans, PBKDF2 historical hashes); record Phase 1 finished only after those | 2026-11-23 |
| Rust authorization regression suite | COMPLETED | `server/tests/authz.rs` (45 tests) | Shown failing first (run `42790409920`: 27 of 42 failed; run `42794405563`: 4 of 45 failed), then green with the fixes (runs `42791596474`, `42792659202`, `42794684951`) | Not on `main` until the branch is merged; the Worker has no equivalent **Third turn:** pull request #89 carries it to `main` | 2026-11-10 |
| Rust tests for limits, CORS, the admin role, input sizes and media reuse | COMPLETED | `server/tests/phase1_remainder.rs` (25 tests) | Shown failing first (run `42854637982`: 22 of 24 failed; run `42902301878`: 23 of 25 failed), then green with the code (runs `42903011159`, `42903567155`) | The Worker has no equivalent; the server was never run outside CI | 2026-11-10 |
| Cloudflare backend code in this repository | COMPLETED | `worker/` (31 files) | 2026-11-11: the 30 code and configuration files have the same git blob ids as in `nchat-friends@616a9e6`; type-check and dry-run bundle pass locally (§36) **2026-11-11, evening:** both pass again before the first deployment from here (§36) | CI and tests for `worker/`; the Cloudflare build connection (owner, §27). No fix has been made in it **2026-11-11, evening:** the build connection is made (owner's report, §27); `worker/README.md` was added, so the folder has 32 files; CI and tests are still missing | 2026-11-11 |

### 18.2 Competitor comparison matrix

Publicly documented patterns only; no proprietary source, private protocol, or protected asset is copied. WhatsApp documents E2EE, privacy controls, two-step verification, disappearing messages, group privacy, and linked-device E2EE [1](https://faq.whatsapp.com/898107234497196) [1](https://faq.whatsapp.com/3307102709559968/?cms_platform=web) [4](https://engineering.fb.com/2021/07/14/security/whatsapp-multi-device/). Signal documents safety numbers, disappearing messages, delivery/read states, and encrypted backups [2](https://support.signal.org/hc/en-us/articles/360007060632-What-is-a-safety-number-and-why-do-I-see-that-it-changed) [1](https://signal.org/blog/disappearing-messages/) [4](https://support.signal.org/hc/en-us/articles/360007320751-How-do-I-know-if-my-message-was-delivered-or-read). Telegram distinguishes cloud chats (multi-device, server-stored) from device-specific secret chats (E2EE, self-destruct, no forwarding) and documents 2-step verification [2](https://telegram.org/faq) [1](https://core.telegram.org/tsi/e2ee-simple). Messenger documents default E2EE rollout for personal messages/calls and secure storage/PIN recovery [1](https://about.fb.com/news/2024/03/end-to-end-encryption-on-messenger-explained/). Discord documents role/channel permissions, SFU-based voice/video, and DAVE/MLS E2EE for audio/video while text remains moderated [1](https://discord.com/community/permissions-on-discord-discord) [1](https://discord.com/blog/meet-dave-e2ee-for-audio-video). WeChat documents ID/phone friend discovery, Moments, and group voice/video calls [1](https://cs.help.wechat.com/hc/en-us/articles/11901073289999-Welcome-to-WeChat).

| Product | Message/group model | Calls | Temporary media | Security model | Sync/offline | NChat gap |
|---|---|---|---|---|---|---|
| WhatsApp | E2EE 1:1/groups, privacy controls, disappearing messages, linked devices | E2EE voice/video | Status, view-once, disappearing media | Signal Protocol, key verification, optional encrypted backups | Multi-device client fan-out, local history | No E2EE, device model, disappearing/view-once, verified key UX |
| Telegram | Cloud chats + opt-in device-specific secret chats, huge groups/channels | voice/video/group calls | Stories/self-destruct secret media | Cloud chats server-stored; secret chats MTProto E2EE | Cloud multi-device; secret chats single-device | No secret-chat mode, no cloud/secret split, weaker status privacy |
| Signal | E2EE 1:1/groups, read/delivery states, disappearing messages | E2EE calls | disappearing messages, encrypted backups | Signal Protocol, safety numbers, sealed-sender patterns | linked devices, local-first | No protocol, safety numbers, encrypted backup, E2EE search tradeoff |
| Messenger | personal E2EE chats/calls, secure storage | E2EE calls | view-once media | default E2EE rollout, PIN/secure storage | multi-device history via secure storage | No E2EE or secure-storage recovery |
| WeChat | friend requests, Moments, broad social/payment ecosystem | group voice/video | Moments | no public default-E2EE claim in reviewed docs | phone-centric + desktop | No contacts/payments/mini-app analogue; NChat has friend graph/status |
| Discord | servers/channels, roles/permissions, threads | SFU voice/video, DAVE E2EE A/V | no story equivalent | text moderated/non-E2EE; A/V E2EE | cloud history, channel permissions | No role hierarchy, channel model, SFU, A/V E2EE |
| NChat | email accounts, accepted friends, DM + groups, local JSON cache/outbox | WebRTC mesh/P2P + TURN, group voice only | 24 h status text/photo/video | TLS, JWT, PBKDF2, Keystore tokens; plaintext server content | one socket per account, REST resync, device-local state | Critical security fixes, E2EE, push, device model, privacy enforcement |

### 18.3 Twelve-point parity analysis for major feature groups

| Major feature | 1 Competitor behavior | 2 User sees | 3 Behind the scenes | 4 Data stored | 5 Real-time sync | 6 Security controls | 7 Network failure | 8 Multi-device | 9 NChat current | 10 Missing | 11 Recommended implementation | 12 Required tests |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 1:1 messaging | WhatsApp/Signal/Messenger encrypt and sync; Telegram cloud syncs | bubbles, ticks, typing, read state | encrypted session or cloud queue + fan-out | ciphertext or server rows + local cache | per-device events, resync | E2EE/participant auth/block/rate limits | local outbox, retry, dedupe | pairwise device sessions or cloud history | REST D1/SQLite rows, optimistic bubble, outbox, personal-room events | E2EE, durable event cursor, complete auth on Worker | keep DB authoritative; add sequence/cursor, auth matrix, then protocol work | unit, API auth, offline/process-death, two-device, duplicate, ordering |
| Groups | roles, add/remove, invite controls, admin restrictions; Discord channel permissions | roster, role badges, member actions | membership table + server authorization | group/member/message/read-state rows | events to every member | membership + role checks on every route | queued sends, resync | shared cloud state or encrypted sender keys | create/rename/roles/messages/read-state exist | invite links, ownership transfer, granular permissions, member-list/reaction auth | enforce membership server-side for all routes, add role matrix and migrations | membership/IDOR tests, role transitions, leave/delete concurrency |
| Media | compressed image/video/voice/docs, thumbnails, view-once, quota | progress, preview, playback | object storage + signed/authorized fetch | object + metadata + local cache | message event with media URL | private object, MIME/size, expiry, membership | resumable/retry upload, local clip | shared URL or encrypted attachment | upload/R2/files, Coil/MediaFiles, range reads | Cloudflare private reads, MIME validation, quota, cleanup, encrypted attachments | Worker proxy or private R2 + expiring links; typed attachment table | unauthorized URL, signed-link expiry, Range, MIME confusion, large-file, retry |
| Calls | P2P/SFU, E2EE A/V, call history, background ringing | ring/accept, mute/video, reconnect | signaling + ICE/TURN + media transport | call rows, ephemeral keys | signaling events | participant auth, TURN secrecy, media encryption | ICE reconnect, missed/busy cleanup | per-device call state or SFU | WebRTC 1:1, mesh group voice, TURN, history | group video, SFU, A/V E2EE, full-screen lockscreen, proven media flow | measure mesh limit, evaluate SFU, add call-state sequence and media tests | two-device audio/video, NAT/TURN, mute/camera, interruption, group join/leave |
| Status | 24 h stories/Moments, privacy audience, viewer list, reply | ring, segmented viewer, viewers sheet | expiring rows + view events | status/view/mute rows | `status:new/view` | feed + direct media + viewer ownership | cached feed, upload retry | cloud feed or encrypted sync | text/photo/video, 24 h, view count/list, mute | privacy setting enforcement, selected/excluded contacts, owner-only viewers | enforce `privacy` in feed, view, views, media; add audience table | unauthorized feed/view/viewers/media, expiry, muted-author, cross-device |
| Notifications | FCM/APNs/Web Push, channels, grouping, deep links, dedupe | shade, inline reply, call alert | push gateway + token registry | tokens, prefs, delivery IDs | push + socket reconciliation | token validation, mute, payload minimization | retry, invalid-token cleanup | per-device token | local notifications + foreground socket | real push, token lifecycle, dedupe, delivery receipt | FCM/Web Push service, token table, idempotent notification IDs | killed-app delivery, token rotation, mute, deep link, duplicate |
| Privacy/security | E2EE, 2FA, device list, blocking, report, disappearing | privacy settings, safety numbers, active sessions | server policy + client keys | keys, sessions, settings, audit log | sync settings and device changes | server enforcement, not UI gating | offline policy cache | per-device keys/sessions | profile/read-receipt/online masking, block, privacy route | 2FA, device list, account deletion, report, E2EE, consistent blocking | fix current auth gaps first, then device/session and account controls | authorization matrix, privacy redaction, revoked-token, 2FA, report |
| Search/offline | local + server search, filters, pagination; offline-first cache | instant results, empty/error states, pending sends | local index + server query | cached messages, outbox, cursors | event + cursor sync | conversation participant filters | cache-first, outbox, resync | shared state/read status | user search, in-chat local search, media index, JSON caches/outbox | server message search, global filters, cursor pagination, encrypted-search strategy | add cursor/event IDs, typed local DB, server search with participant checks | privacy leak, pagination, debounce, stale result, offline process death |
| Multi-device | linked devices, history transfer, read-state sync, security codes | device list, same chats everywhere | pairwise encrypted fan-out or cloud sync | device identities, keys, app-state | events to all devices | device verification/revocation | independent reconnect + resync | core model | one `user:<id>` room broadcasts to all same-account sockets; caches per account | device identity, key/session registry, app-state sync, safety numbers | design device model before E2EE; add session/device APIs | two-device send/read/logout/revoke, ordering, pending outbox |
| Groups/calls scale | Discord SFU/MLS; WhatsApp group-call key rotation | stable large call, role gates | SFU, selective forwarding, epoch keys | call epochs/participants | gateway events | member/auth checks, E2EE epochs | rejoin/recovery | SFU participants | mesh one PeerConnection per participant | measured capacity, SFU, A/V E2EE, role gating | benchmark 2/4/8 peers, then choose SFU | load, join/leave churn, bandwidth, CPU, glare |
| Registration/lifecycle | phone/email verification, OTP/2FA, account recovery, device list | onboarding, permission explanations, session restore | verification service + rate limits | account, OTP/session/device | session events | anti-enumeration, brute-force, revocation | retry, offline logout | per-device sessions | email/password + profile setup + refresh rotation | OTP, phone, 2FA, recovery, device list, account deletion | add verification/session domain with migrations and rate limits | signup/login/logout/relogin, expired/revoked, offline, second device |
| UI/UX | polished native patterns, accessibility, dark mode, responsive layouts | smooth lists, empty/loading/error states, haptics | stable keys, cached images, lifecycle handling | local UI state/caches | incremental state updates | permission explanation, no sensitive previews | cached content, visible connection state | consistent cross-device | Compose design system, static backgrounds, local caches, update sheet | Compose UI tests, dark mode, tablet/foldable, accessibility audit | instrument first, then targeted optimizations | UI automation, font scale, rotation, screen sizes, frame profiling |

---

## 19. Known bugs and security vulnerabilities

### 19.1 Historical findings re-verified against current source

| # | Historical finding | Current verified result | Severity | Affected | Recommendation |
|---|---|---|---|---|---|
| 1 | Public media access | **CONFIRMED in Cloudflare**: `/media/file/*` has no `requireAuth` and sets public immutable cache. **FIXED in Rust**: conversation/status/avatar/signed-link authorization before first byte, tested. | Critical | Worker/R2/Android users | Private R2 behind Worker proxy or signed URLs; membership check; no public cache; parity tests |
| 2 | WebSocket room authorization | **PARTIALLY CONFIRMED**: Worker only rejects mismatched `user:` rooms; arbitrary `dm:`/`group:`/`call:` rooms are accepted and Durable Object relays client text frames. Rust fails closed to personal rooms only. | Critical | Worker | Allow only personal rooms or verify membership for every room; validate/ignore client frames; consider DO Hibernation |
| 3 | Message persistence + broadcast | **CONFIRMED**: Worker `POST /messages` and group send run DB insert and broadcast in `Promise.all`; a failed insert can still broadcast. Rust writes first then publishes, but neither has durable event sequence/cursor. | High | both | Transactional outbox / event sequence, persist before publish, cursor-based missed-event recovery |
| 4 | Group member information | **CONFIRMED in both**: `GET /groups/:id/members` only checks authentication, returns `full_name`, `username`, `avatar_url`, `email`; Rust comment says “deliberately no membership check.” **Update 2026-11-10 — FIXED in Rust** (Phase 1 branch, `0ec858c`): members only (403), and `email` is no longer returned by the member list or inside group objects; tests `group_member_list_is_for_members_only`, `group_projections_do_not_expose_member_emails`. **Still CONFIRMED in the Worker** (`groups.ts` L206–215 at `616a9e6`). | High | both; from 2026-11-10 Worker only, once the Phase 1 branch is merged | Require group membership; redact email; authorization tests |
| 5 | Status privacy | **CONFIRMED in both**: `privacy` column is stored, but `/status/feed` joins only friendships and muted list; it does not evaluate `s.privacy`. `status:new` goes to all friends. Rust media access does evaluate status privacy, but feed still leaks content URLs. **Update 2026-11-10 — FIXED in Rust** (Phase 1 branch, `b647f5a`): feed, `status:new`, view and media share one audience rule (§9 item 11), which also covers blocks and the account-wide `status_visibility`. Selected/excluded-contact audiences are still not implemented (no schema); Rust shows such a status to its author only. **Still CONFIRMED in the Worker** (`status.ts` L21–69 and L92–107). | High | both; from 2026-11-10 Worker only, once the Phase 1 branch is merged | Enforce audience on feed, direct status/media, and broadcast; add selected/excluded contacts |
| 6 | Status views | **CONFIRMED in both**: `/status/:id/view` only checks status exists and not self; no friendship/privacy/expiry check. `/status/:id/views` only checks authentication, not owner or authorized viewer. **Update 2026-11-10 — FIXED in Rust** (Phase 1 branch, `b647f5a`): a view is recorded only for someone in the audience of an unexpired status (404 otherwise), and the viewer list answers the author only (404 otherwise); tests `stranger_cannot_record_a_status_view`, `expired_status_cannot_be_viewed`, `only_the_author_can_list_who_viewed_a_status`. **Still CONFIRMED in the Worker** (`status.ts` L109–159). | High | both; from 2026-11-10 Worker only, once the Phase 1 branch is merged | Owner-only viewer list; audience/expiry check on view; tests |
| 7 | Message reactions | **CONFIRMED in Worker**: `/messages/:id/reaction` selects any message with no participant check; group reaction has no membership check. **PARTIALLY FIXED in Rust**: DM reaction checks participant + friend/block; group reaction still lacks membership check. **Update 2026-11-10 — FIXED in Rust** (Phase 1 branch, `0ec858c`): group reaction requires current membership (404 otherwise); test `outsider_cannot_react_to_a_group_message`. **Still CONFIRMED in the Worker** for group reactions (`groups.ts` L534–554); `messages.ts` was not re-read on 2026-11-10. | High | Worker + Rust group; from 2026-11-10 Worker only, once the Phase 1 branch is merged | Participant/membership checks everywhere; authorization tests |
| 8 | Password hashing | **CONFIRMED in both**: PBKDF2-HMAC-SHA256 100,000 iterations. OWASP currently recommends 600,000 for HMAC-SHA256 [1](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html). | Medium | both | Versioned rehash-on-login using stored iteration prefix; benchmark; test on DB copy |
| 9 | Group calls | **CONFIRMED**: mesh topology, one PeerConnection per participant, no SFU; group video explicitly out of scope. | Medium | both/Android | Measure capacity; evaluate SFU for larger calls; do not claim scale without evidence |
| 10 | Migrations/runtime dependencies | **CONFIRMED**: Worker `package.json` has scripts only for 0001 and 0002; 0003–0005 require manual Wrangler commands. No migration-version table. Rust `schema.sql` uses `CREATE IF NOT EXISTS` only and does not migrate older schemas. Workers Builds failed at backend main head. | High | both | Versioned runner, staging migration tests, documented rollback limits, dashboard build-log access |

### 19.2 Additional current findings

- **Direct-message authorization divergence:** Cloudflare `POST /messages` requires only authentication; it does not check accepted friendship or bilateral block. Rust `ensure_direct_access` enforces both. This can permit unsolicited or blocked-peer messages on the deployed Worker.
- **Blocking inconsistency:** Cloudflare `/friends/block` deletes the friendship row and `/friends/unblock` does not restore it; Android keeps a device-local non-destructive mirror; Rust enforces block without deleting friendship. Behavior differs by client/backend.
- **Public account enumeration:** Cloudflare `GET /auth/check-email` deliberately discloses whether an email is registered; signup also returns 409. Needs anti-enumeration and rate limiting if product requirements demand it.
- **Hardcoded admin identity:** Cloudflare `admin.ts` contains a personal email; Rust requires `NCHAT_ADMIN_EMAIL`. Replace with a role/claim and test.
- **CORS:** permissive `*` in both runtimes; tighten at the edge with an allowed-origin list.
- **WebSocket token exposure:** access token in query string; application tracing omits query, but reverse proxies must be configured to do the same.
- **No server-side brute-force/OTP/device/IP rate limiting in Worker:** Rust has process-local auth throttling only; web client has a local message-rate limiter that is not a security boundary.
- **Secret/signing hygiene:** public demo signing key/password committed; backend dashboard guide contains a static JWT secret example; both must be treated as exposed and migrated/rotated with explicit authorization.
- **No E2EE:** server operators can read plaintext messages/media; no encrypted backups or key verification.
- **No certificate pinning:** deliberate historical decision because the backend address is build-time and may rotate.
- **Stale CI artifacts:** `.ci/last-failure.log` contains an old Android compile failure from run `42490765804` (fixed by later commit `37ecd28b`); it is not current status. Do not delete databases or force-push to clean it.
- **Stale documentation:** `PARITY.md` describes version 1.0.14 mock-only app; `ARCHITECTURE.md` claims camelCase/in-memory repositories; `eagle-x.md` claims no tests/push/offline DB and repeats a public demo signing password; `docs/AUDIT-1.0.39.md` says calls unwired; `worker/README.md` says most web services are unmigrated; `CLAUDE.md`/backend `README.md` say React 19; `APP_DESCRIPTION.md`/backend `README.md` claim disappearing messages and real push. Current source has 21 Android unit-test files, 11 web service modules, React 18.3.1, no disappearing-message/E2EE route, and no server push route. All stale claims are consolidated as historical context, and no secret value is reproduced in `agent.md`.

### 19.3 Findings of the Phase 1 Rust work (2026-11-10)

Found while writing the authorization suite (`server/tests/authz.rs`). **Rust** is the state on branch `arena/56647832-nchat-kotlin`. Every FIXED entry names tests that failed in CI before the fix (runs `42790409920`, `42794405563`) and pass after it (run `42794684951`); `removed_member_can_still_hang_up` is a guard that passed throughout. **Worker** is what the source of `nchat-friends` at `616a9e6` says: it was read on 2026-11-10, not executed, and nothing there was changed. Numbering continues from §19.1.

| # | Finding | Severity | Rust | Worker |
|---|---|---|---|---|
| 11 | `POST /groups/:id/leave` did not check membership. A non-member could delete a group that had one member, with all its messages, or have `group-member:left` announced to a group they were never in. | High | FIXED `0ec858c` — 403. Tests `outsider_cannot_destroy_a_group_by_leaving_it`, `outsider_leaving_a_group_is_refused_and_not_announced` | CONFIRMED — `groups.ts` L267–293 |
| 12 | The call signal relays copied the request body over the event they deliver, so a call participant could choose the delivered event's `type`, call id and sender: a forged realtime event of any kind (`message:new`, `group:deleted`, …) pushed to the other side. | High | FIXED `84ceec5`, completed by `feb3600` (see 13). Tests `call_signal_cannot_impersonate_another_event`, `group_call_signal_cannot_impersonate_another_event` | CONFIRMED — `calls.ts` L124–135, `groupCalls.ts` L214–230 |
| 13 | The first fix of 12 protected only the exact keys the server writes. The Android client reads the call id of a group-call event from `callId` before `call_id` (`CallRepository.handleGroupEvent`), so a body could still label a signal as belonging to another call. Someone who knew that call's id without being in it — a member removed mid-call, for example — could reach a participant through any group they share and have the participant's phone start connecting to them. Found in self-review after the first green run; the web client reads only `call_id` and was not affected. | Medium | FIXED `feb3600` — one shared list of envelope keys for both relays (`routes::is_signal_envelope_key`). Test `signal_from_one_group_call_cannot_pose_as_another` | CONFIRMED — same spread as 12 |
| 14 | Signals were relayed after the call had ended. | Low | FIXED `84ceec5` — answers 200 and relays nothing. Tests `finished_call_relays_no_more_signals`, `ended_group_call_relays_no_more_signals` | CONFIRMED — neither handler looks at `ended_at` or `status` |
| 15 | `POST /group-calls/:id/signal` delivered to any `to`: a group member could push `group-call:signal` events to any user id. | Medium | FIXED `84ceec5`, tightened by `feb3600`: `to` must be a current member of the call's group. A member removed mid-call keeps a participant row, which lets them hang up but no longer brings them signalling. Tests `group_call_signal_cannot_be_aimed_outside_the_call`, `member_removed_from_the_group_gets_no_more_call_signals` | CONFIRMED — `groupCalls.ts` L214–230 |
| 16 | `POST /group-calls/:id/decline` and `/leave` had no check: anyone who knew a call id could have `participant-declined` or `participant-left` announced for themselves. | Low | FIXED `84ceec5` — 403 unless a member of the group or a participant of the call. Tests `outsider_cannot_decline_a_group_call`, `outsider_cannot_leave_a_group_call`, guard `removed_member_can_still_hang_up` | CONFIRMED — `groupCalls.ts` L232–249, L254–295 |
| 17 | `DELETE /groups/:id/members/:userId` announced `group-member:left` even when the named user was not a member, so an admin could push that event to any user id. | Low | FIXED `0ec858c` — announced only when a row was removed. Test `removing_someone_who_is_not_a_member_announces_nothing` | CONFIRMED — `groups.ts` L250–265 |
| 18 | `DELETE /friends/:id` sent `friend:removed` to any user id, friend or not. | Low | FIXED `d247d39` — sent only when a friendship or request was removed. Test `unfriending_a_stranger_sends_them_nothing` | CONFIRMED — `friends.ts` L196–217 |
| 19 | Group message delete-for-me and delete-for-everyone did not check current membership; a removed member could still delete their old message for everyone. | Low | FIXED `0ec858c` — 404. Tests `outsider_cannot_mark_a_group_message_deleted_for_themselves`, `removed_member_cannot_delete_their_old_message_for_everyone` | CONFIRMED — `groups.ts` L496–532 |
| 20 | Statuses ignored blocks. A Rust block keeps the friendship row, so a blocked friend still got the feed, the push and the media. | High | FIXED `b647f5a`. Tests `status_feed_respects_blocks_in_both_directions`, `new_status_is_not_pushed_to_blocked_friends`, `blocked_friend_cannot_record_a_status_view`, `blocked_friend_cannot_open_status_media` | Different shape — the Worker's block deletes the friendship (`friends.ts` L219–238), which takes the blocked user out of the feed join; viewing by id is open to anyone (#6) |
| 21 | The account-wide privacy setting `status_visibility` was stored and never applied to statuses. | Medium | FIXED `b647f5a`. Test `account_level_status_visibility_is_enforced` | CONFIRMED — `status_visibility` appears only in `lib/privacy.ts` and `routes/privacy.ts` |
| 22 | Rust media access treated a per-status `privacy` value it could not parse as `contacts`. | Low | FIXED `b647f5a` — such a status is visible to its author only. Tests `status_with_an_audience_the_server_cannot_evaluate_fails_closed`, `status_media_follows_the_audience_of_its_status` | Not applicable — Worker media is public (#1) |
| 23 | Rust media access (`routes/media.rs`, `access::can_read`) lets the first kind of conversation that mentions a file decide alone: if any 1:1 message references the key, only the parties of those 1:1 messages may read it, and group messages or statuses that reference the same key are not consulted (the group branch does the same to statuses). Forwarding re-sends the same `media_url` (Android `forwardMessage`), so a photo forwarded from a 1:1 chat into a group should be unreadable for the other group members. It refuses too much rather than too little. | Medium (availability) | **DISCOVERED, not fixed** — source reading only, no test yet; predates this work. Proposed: let any branch grant access instead of returning early, with a forward-into-group test first. *Update, third turn:* **FIXED** `e0f3b5a` — the forward-into-group test failed in CI first (the group member got 404); see §19.5 | Not applicable — Worker media is public (#1) |

**Not fixed — residual risks seen in the Rust source during this work.** Source reading, no test; each needs a decision or belongs to a later item.

- **Other users' e-mail addresses.** Any signed-in user can read every other user's `email` (and `is_admin`) through `GET /users`, `/users/search`, `/users/:id` and the friends lists: the projections `user_public`, `profile` and `brief` in `server/src/models.rs` mirror the Worker's. Left alone on purpose — it is a product decision, and the Android Sync check (`core/diagnostics/SyncCheck.kt`) compares e-mails from `/users`. *Update, third turn:* the owner decided to hide them; done in Rust (§19.5 #44). Against such a server the Sync check's e-mail comparison finds nothing; its username comparison still works.
- **No friendship needed to ring or to add.** `POST /calls` and `POST /groups` (and adding members) accept any user id; only a block stops a call. *Update, third turn:* still so, but an id that names nobody is refused (404) and each of these requests counts against the contact budget (§19.5 #34, #37).
- **Rate limiting.** `ratelimit::client_key` trusts the first hop of `X-Forwarded-For`, which a client can set unless a trusted proxy overwrites it, and the limiter is process-local. *Update, third turn:* the address is now the connection's (§19.5 #38); the limiters are still process-local.
- **Token lifetime.** `AppState::current_user` validates the JWT only, so an access token keeps working until it expires (15 min) after logout, and after its account is gone.
- **Media by reference.** Access to a file follows any message that mentions its key, so someone who once saw a media URL can keep access by quoting it in a conversation of their own. *Update, third turn:* closed for everything stored from now on (§19.5 #30); references stored earlier are still honoured.
- **Calls after removal.** Removing a member from a group does not end their part in a running group call. The server stops relaying signalling to and from them, but peer-to-peer media that is already flowing is not the server's to cut.
- **Already tracked elsewhere:** `CorsLayer::permissive()`, no event sequence or cursor, PBKDF2 at 100,000 (§33 items 6–8). *Update, third turn:* CORS is closed by default (§19.5 #42).
- **Smaller:** a member removing themselves through `DELETE /groups/:id/members/:self` skips the last-admin rule that `leave` applies; `DELETE /status/:id` answers 200 to non-authors, though nothing is deleted (guarded by `only_the_author_can_delete_a_status`).

### 19.4 Findings of the second Phase 1 turn: in-app updater and sign-in (2026-11-10)

Numbering continues from §19.3. State on branch `arena/56647832-nchat-kotlin`, not merged. “Red” and “green” name the CI runs in which the test failed before the change and passed after it.

| # | Finding | Severity | State | Evidence and limits |
|---|---|---|---|---|
| 24 | **The updater refused every update on Android 9, Android 10 and early Android 13.** `AutoUpdater.validateArchive` asked `PackageManager.getPackageArchiveInfo` for a file's signer with `GET_SIGNING_CERTIFICATES` only. In AOSP those releases load a file's certificates only for `GET_SIGNATURES` (`android-9.0.0_r1`, `android-10.0.0_r1`, `android-13.0.0_r1`, `_r2` and `_r3`; the corrected check is present at `android-13.0.0_r16` and at every later Android 13 tag that was read). Android 11, 12 and 14+ accept either flag (tags in §36); on Android 7–8 the app already used the old flag. No signer came back, and the download was refused as “not signed by NChat's verified release key … Received: unavailable”. | High for the phones concerned: no update can install | FIXED `c5eed26` — `signerLookupFlags` asks with both flags on API 28+ | Red: `6bc65dc`, APK run `42802241927` (58 tests, 1 failed: `asksForAnApkFilesCertificatesTheWayEveryAndroidReleaseLoadsThem`). Green: `5091dbb`, run `42802654826`. The platform behaviour was **read in AOSP source, not seen on a device**; vendor builds may differ, and which Android 13 phones kept the early code is unknown. The owner's report (“downloaded, then an error”) fits; the exact message and the Android version were not available. |
| 25 | The update page looked for a release once, when the screen was created. `BackgroundSyncService` keeps the process alive, so that can be days ago, and a look that failed at start-up was never repeated. | Medium | FIXED `4b3f2a1` — `UpdateForeground`, `updateCheckDue` | `UpdateCheckPolicyTest` (4 tests) covers the rule. The wiring in `UpdateGate.kt` has no test and has not run on a device. |
| 26 | The first update on a phone needs Android's “Install unknown apps” switch. The page printed that step in the red used for errors and waited for a second tap on Update now. | Medium — it reads as a failure, and it also fits the owner's report | FIXED `4b3f2a1` — shown as a step; the install continues on return once the switch is on; the downloaded file is reused | No test; not run on a device. |
| 27 | Messages: “no certificate could be read” was reported as “wrong signer”; a file refused by the checks got “try another network”; so did HTTP 404 in the minutes between the manifest and its APK being published. | Low | FIXED `4b3f2a1` — `judgeUpdateSigners`, `downloadFailureMessage`; messages name the Android version | `UpdateSignerPolicyTest`, `ApkDownloaderTest`. Every refusal still refuses: no check was loosened. |
| 28 | **Rust `/auth/login` could be guessed without limit.** The limiter's key was “address + e-mail”, and the address is the first hop of `X-Forwarded-For`, which the client writes. A new value per request was a new budget per request. | High | FIXED `dd4b497` — a second budget per account, with no part the client chooses (`NCHAT_AUTH_ACCOUNT_RATE`, default 3 × `NCHAT_AUTH_RATE`) | Red: `6eee8c6`, Rust run `42805222571` (“60 of 60 guesses were checked”). Green: `2b30f1d`, run `42805578387`. Accepted cost, written in the code: enough wrong guesses keep the owner from signing in on a new device until the window moves on; existing sessions are not affected. **Worker:** no rate limiting of any kind in `worker/src` or `wrangler.toml` at `616a9e6`; what Cloudflare's edge does is not visible in the source. |
| 29 | Rust password hashes: a stored hash was never upgraded, so raising the round count would have protected new accounts only; and the stored count was run as found — `0`, or four billion. | Medium | FIXED `dd4b497` — configurable count (`NCHAT_PBKDF2_ITERATIONS`, never below 100 000), upgrade after the next successful sign-in, never a downgrade, a stored count of 0 or above 10 000 000 refused before any work | Red and green as #28 for the upgrade (“the 1 000-round hash is still stored”). The ceiling has unit tests but **no red run**: showing it fail would mean running billions of rounds in CI. The default count is unchanged, so nothing is rewritten until an operator raises it. Plan: §27. **Worker:** `lib/password.ts` reads the count from the stored text; it has no upgrade, no ceiling, and compares with `===`. |

**Not fixed — seen during this turn.** Source reading unless stated.

*Updater*

- **The update to 1.0.75 is carried out by 1.0.74.** On the phones of #24 it will be refused once more. The release notes in `version.json` say to install 1.0.75 from the release page once; from then on the repaired code does the updating.
- **No update offer before sign-in.** `StartupUpdateGate` is inside `HomeRoot()`. A build whose sign-in is broken cannot offer its own fix.
- **The installer's verdict is not seen.** The APK is handed over with `startActivity` (`ACTION_VIEW`, then `ACTION_INSTALL_PACKAGE`), which returns nothing; “App not installed” cannot be reported or explained by the app. `PackageInstaller` sessions return a result.
- **Settings ▸ Check for updates** still wants a second tap after the permission step (`SettingsViewModel`); only the start-up page continues by itself.
- **Process death on the permission screen.** Some Android versions are reported to restart an app when “Install unknown apps” is granted (not verified here). The page then comes back at the restart and one more tap is needed; nothing is downloaded twice.
- **Manifest before APK.** `version.json` is read from raw `main`, so a release is announced a few minutes before CI has published its APK. 1.0.75 explains the 404; it does not remove the window.
- **The signing key is public** (ADR 012). The pin proves “signed with the demo key”, which anybody can do. Owner's decision; migration notes in §27.

*Sign-in, Rust*

- `ratelimit::client_key` still trusts the first `X-Forwarded-For` hop, so the per-address limiter is only as good as the proxy in front. The repair is to use the connection's peer address and count trusted proxies from the right (`ConnectInfo`, plus a setting for how many proxies there are). *Update, third turn:* done that way (§19.5 #38).
- **Sign-up is not limited per address:** its key contains the e-mail, so a new e-mail is a new budget. Each sign-up also costs one PBKDF2 run. *Update, third turn:* limited per address now (§19.5 #39).
- **Timing shows whether an e-mail has an account:** `login` answers at once for an unknown e-mail and after a PBKDF2 run for a known one. Hashing a dummy value would close that and would let anyone make the server hash at will, so it needs the address work first. *Update, third turn:* closed with a decoy hash, behind the per-address budget (§19.5 #40).
- PBKDF2 runs on the async worker threads. The limiter maps grow with every distinct key inside a window: the sweep in `RateLimiter::allow` starts above 10 000 keys, removes only expired entries, and then runs on every call. Both sign-in keys contain text the client chooses (the claimed address, the e-mail). *Update, third turn:* the address is no longer the client's choice and the e-mail part of a key is bounded (§19.5 #38, #41); the worker threads and the sweep are unchanged (§19.5, “Not fixed”).
- **Admin by unverified e-mail:** `/admin/stats` trusts `NCHAT_ADMIN_EMAIL`, and nothing verifies e-mail addresses. If that account does not exist yet, whoever registers the address is the admin. The route returns four counts. *Update, third turn:* closed — a stored role, assigned at start-up only (§19.5 #43).

*Reviewed, nothing to change (Rust, source reading)*

- **§33 item 6, first half:** `messages::send` writes the row, returns on error, and only then publishes. `db.rs` sets WAL and leaves `synchronous` at SQLite's default. Other event types were not checked one by one.
- **SSRF:** the only outbound request is the TURN credential call in `routes/calls.rs`, to a fixed Cloudflare host with a key id from the environment. No URL comes from a request.
- **CORS:** `CorsLayer::permissive()` with bearer tokens in a header and no cookies is not by itself a cross-site request forgery path. An allowlist is still part of item 7; it needs the list of web origins from the owner. *Update, third turn:* done without the list — closed by default, and the operator lists origins in `NCHAT_CORS_ORIGINS` (§19.5 #42).

### 19.5 Findings of the third Phase 1 turn: the rest of item 7, e-mail addresses, shared media (2026-11-10)

Numbering continues from §19.4. Everything here is the **Rust backend**, on branch `arena/56647832-nchat-kotlin` (pull request #89). The Worker was not looked at in this turn — by the owner's decision `nchat-friends` is outside this work (§33) — so the table has no Worker column; what §19.1–§19.4 say about the Worker still stands.

**Evidence.** The tests are in `server/tests/phase1_remainder.rs` (25). They were pushed before the code and failed in CI: run `42854637982` on `6335e5d` — 22 of 24 failed (log: `git show b349c0b:server/.ci/last-failure.log`); run `42902301878` on `899879f` — the same 22 and the reactions test that commit added (log: `git show 839542f:server/.ci/last-failure.log`). They pass in run `42903011159` on `e0f3b5a` and run `42903567155` on `bef2644`. Two of the 25 passed from the start; they are guards, not proof of a fix: `a_star_in_the_list_allows_every_origin` and `everyone_still_gets_their_own_email_address`. Six unit tests came with the code and were never seen failing: four in `ratelimit.rs`, two in `routes/media.rs`. “Seen” quotes or summarises a failure message of the second red run.

| # | Finding | Severity | State | Tests; what the red run showed | Limits |
|---|---|---|---|---|---|
| 23 | From §19.3: a file used in two kinds of place could be opened through the first kind only. | Medium (availability) | FIXED `e0f3b5a` — `access::can_read` asks every kind of place in turn (1:1 messages, groups, statuses, profile and group pictures); one yes is enough | `a_photo_forwarded_from_a_private_chat_opens_for_the_group`, `forwarding_a_group_photo_does_not_take_it_away_from_the_group`, `a_photo_used_in_a_status_and_in_a_chat_stays_open_to_both` — seen: 404 for a member of the group a photo had been forwarded to | A status's media stops opening for its viewers when the status expires, as before |
| 30 | **Mentioning a file was a way to open it** (a residual risk in §19.3). Access follows the messages, statuses and profiles that mention a file's key. Whoever knew a key — from a share link that has run out, or from a group they have left — could put it into a message of their own and be let in as that message's sender, or make it their profile picture, which every signed-in account may load. | Medium — the key is random and has to be known; a share link shows it | FIXED `e0f3b5a` — `media::ensure_attachable`: a media address is stored only if the caller can already open every file of this server that it names; otherwise 403. Applied wherever such an address is stored: messages and group messages (`media_url`, `thumbnail_url`), statuses (`content_url`, `thumbnail_url`), profiles and groups (`avatar_url`) | `knowing_a_media_address_is_not_enough_to_attach_it` — seen: 201 for a message carrying the address of a file its sender could not open | References stored before this are still honoured. Off when `NCHAT_MEDIA_PUBLIC=1`. Each stored address costs one `instr` search over all of `media_attachments` |
| 31 | **A second spelling of a key opened the file.** The disk reads `<user>//<file>` (and `<user>/./<file>`) as `<user>/<file>`; the access rule compares text. A message that mentioned the second spelling let its sender in — and the guard of #30 would not have noticed, because it looks for the key as the upload returned it. | Medium — same precondition as #30 | FIXED `e0f3b5a` — `can_read` first requires a `media_attachments` row whose `file_path` is exactly the requested key: no row, no file. `/media/link` goes through the same rule | `a_second_spelling_of_a_media_address_opens_nothing` — seen: 200 under the second spelling, for an account that had written that spelling into a message of its own | With `NCHAT_MEDIA_PUBLIC=1` any spelling the path check accepts is served, as everything is |
| 32 | **A stored file was sent back with the type its uploader declared.** `page.html` came back as `text/html` from the API's own origin, where a browser runs it; a share link opens without a token, so such a page could be handed to anyone. | Medium — the server serves no pages of its own, and tokens are not cookies | FIXED `e0f3b5a` — `served_type`: `audio/*`, `video/*` and the picture types jpeg, png, gif, webp, bmp, avif, heic, heif keep their type; everything else, SVG included, is sent as `application/octet-stream` with `Content-Disposition: attachment` and `Content-Security-Policy: default-src 'none'; sandbox`. Every media answer has `X-Content-Type-Options: nosniff` | `an_uploaded_file_cannot_run_as_a_web_page` — seen: `text/html`. Unit test `only_kinds_a_browser_does_not_run_keep_their_type` (never seen failing) | The declared type is still not checked against the bytes; `nosniff` is what keeps a browser from guessing. A document opened from a share link now downloads instead of showing |
| 33 | **An upload's name went into its key and its row unchecked.** The extension was whatever followed the last dot: `holiday.j?pg` was stored under a key ending in `.j?pg`, which no request can name again. The file name and the declared type were stored at any length. | Low | FIXED `e0f3b5a` — an extension is kept only if it is 1–16 ASCII letters or digits, otherwise the key has none; a name or type over 512 characters is refused (400) before anything is written | `an_upload_can_be_read_back_whatever_its_name` — seen: a key ending in `.j?pg`. Unit test `an_extension_is_kept_only_when_it_is_plain` (never seen failing) | — |
| 34 | **An id that names nobody was answered 500, in the database's words.** `POST /friends/request`, `/friends/block`, `/calls`, `/groups` and `/groups/:id/members` passed the id to an insert and reported its failure. Every other internal failure was reported the same way, table names included. | Low — it shows an outsider the schema, and a 500 invites a retry of something that cannot succeed | FIXED. `e0f3b5a`: those five answer 404 “User not found” (`routes::all_users_exist`); a new group and its members are written in one transaction; more than 256 `memberIds` is 400. `b15a73c`: every 500 is logged with its cause and answered `{"error":"Internal server error"}` (`error.rs`) | `an_id_that_names_nobody_is_refused_cleanly`, `a_server_error_does_not_describe_the_database` — seen: `database error: FOREIGN KEY constraint failed` and `database error: no such table: presence` in answers | Only status 500 is rewritten. Two requests that race for one e-mail (`signup`) or one username (`update_me`) still end in a 500 for the loser |
| 35 | **No text had a size limit below the 2 MiB body limit.** Names, bios, messages, captions, addresses — whatever was sent was stored, listed and pushed to every recipient. | Medium — one account could load every client that lists or receives it | FIXED — the limits and the check in `b15a73c` (`routes::limits`, `routes::ensure_lengths`; sign-up uses them there), their use in the other handlers in `e0f3b5a`. Values in the table below; 400 naming the field | `text_far_beyond_any_sensible_length_is_refused` — seen: 200 for “a display name of absurd length” | Fields that are still unbounded are in the list below. Sign-in does not refuse long input |
| 36 | **Reactions were unbounded.** A reaction is a key in a JSON map that is stored with the message and pushed whole on every change; the key could be any text and the map any size. | Medium | FIXED `e0f3b5a` — a reaction over 32 characters is 400; a 65th different reaction on one message is 400; joining a reaction that exists and taking one's own back stay allowed (`messages::reaction`, `groups::react_message`) | `reactions_on_one_message_are_bounded` — seen: 200 for a reaction of 5,000 characters | A reaction over 32 characters that was stored before the limit can no longer be taken back through the API |
| 37 | **A signed-in account could send, and reach other people, without limit.** | Medium | FIXED — the budgets in `b15a73c`, their use in `e0f3b5a`. *Send:* 300 in 60 s per account over messages, group messages, statuses and uploads (`NCHAT_SEND_RATE`). *Contact:* 30 in 300 s per account over friend requests, new groups, added members, calls and starting a group call (`NCHAT_CONTACT_RATE`). Then 429 | `sending_runs_out_per_account`, `contacting_people_runs_out_per_account` | In memory and per process: a restart empties them. An idempotent retry of a message counts again. They count requests, not bytes, so there is still no storage quota. The Android outbox retries a 429 (`SendRetryPolicy.kt`); what the app shows for a 429 on a friend request or a call was not looked at |
| 38 | **The address a limit counted against was written by the client** (§19.3, §19.4): the first entry of `X-Forwarded-For`. | High for sign-in | FIXED `b15a73c` — `ratelimit::client_address`: the peer of the connection; with `NCHAT_TRUSTED_PROXIES` = n, the n-th entry from the right of `X-Forwarded-For`, and the peer again if there are fewer entries or the entry is not an address. IPv6 per /64 | `a_claimed_address_does_not_buy_more_sign_ups`, `behind_a_trusted_proxy_the_address_the_proxy_saw_is_what_counts`. Four unit tests in `ratelimit.rs` (never seen failing) | Behind a proxy with the setting left at 0, all clients are counted as the proxy and share one budget; the server says so once in its log. Clients that really share an address (an office, a mobile carrier) share its budget. Tested in-process only, never behind a real proxy |
| 39 | **A new e-mail address was a new budget**, for sign-up and for sign-in across accounts: the only per-address key had the e-mail in it. | High | FIXED `b15a73c` — a third budget, per address alone, counted where a password hash is about to be made (`NCHAT_AUTH_ADDRESS_RATE`, 30 in the window by default) | `a_claimed_address_does_not_buy_more_sign_ups`, `sign_in_attempts_from_one_address_run_out_across_accounts` — seen: “40 of 40 sign-ups from one address were accepted”, “40 of 40 sign-in attempts from one address were checked” | — |
| 40 | **Sign-in answered at once for an unknown address and after a hash for a known one**, which lists who has an account (§19.4). | Medium | FIXED `b15a73c` — an unknown address is checked against a decoy hash made with the server's round count (`AppState::decoy_password_hash`) | `an_unknown_account_is_refused_no_faster_than_a_wrong_password` — seen in CI: “a wrong password took 785.788608ms, an unknown account took 310.655µs” (debug build, 100,000 rounds) | An account whose stored hash has another round count still takes a different time. Sign-up still tells whether an address is taken — its refusal can mean nothing else; only verified e-mail changes that (Phase 2) |
| 41 | **A limiter key held the whole e-mail text of a sign-in request** — megabytes, if the client wished — for a whole window. | Low | FIXED `b15a73c` — an e-mail over 320 bytes goes into the keys as its SHA-256 (`auth::account_key`); sign-up refuses an e-mail over 254 characters before any limiter is asked | The sign-up refusal is part of `text_far_beyond_any_sensible_length_is_refused`; the sign-in key has no test of its own | How many keys exist is still up to the client (list below) |
| 42 | **Every website was allowed to call the API** (`CorsLayer::permissive()`). | Low — tokens travel in a header, not a cookie, so this was not request forgery by itself | FIXED `b15a73c` — no CORS headers unless `NCHAT_CORS_ORIGINS` lists origins; a listed origin gets GET, POST, PATCH, DELETE with `Authorization`, `Content-Type`, `Range`; `*` gives the old behaviour | `pages_on_other_sites_get_no_permission_by_default`, `listed_web_origins_are_allowed_and_only_those` — seen: `Access-Control-Allow-Origin: *`. Guard: `a_star_in_the_list_allows_every_origin` | A web client on another origin stops working against this server until its origin is listed. Tested in-process only, never with a browser |
| 43 | **Signing up with the configured admin address made one the admin** (§19.4): `/admin/stats` compared the caller's e-mail with `NCHAT_ADMIN_EMAIL`, and nothing verifies e-mail addresses. | Medium — the route returns four counts | FIXED `b15a73c` — the gate is `users.is_admin`. `NCHAT_ADMIN_EMAIL` is applied once, at start-up: the account that has the address then gets the role and every other account loses it. Nothing is granted while requests are served | `the_admin_role_is_what_opens_admin_stats`, `registering_the_configured_admin_address_does_not_make_an_admin`, `the_configured_admin_address_grants_the_role_when_it_is_applied` — seen: 200 for “whoever registered the configured address” | The address is as unverified at a restart as it was before: whoever holds that account when the server starts is the admin. No route or screen manages the role |
| 44 | **Every signed-in account could read every other account's e-mail address and admin flag** (§19.3; the owner decided to hide them): `/users`, `/users/search`, `/users/:id`, the friends lists, the chat list, and the event pushed for a friend request. | Medium | FIXED `e0f3b5a` — `UserRow::profile` and `brief` have neither field; `user_public` and `own_profile` have both and serve only the caller's own account | `other_peoples_email_addresses_are_not_served` — seen: the pushed friend-request event carried `"email":"heidi@test.local"`. Guard: `everyone_still_gets_their_own_email_address` | The Android client needs no change (`UserDto.email` is nullable). Against this server its “Account duplication” check (`SyncCheck.kt`) can compare usernames only, and a group member with neither name nor username shows as “Member” |

**Text limits (#35, #36)** — `routes::limits`; over the limit is 400. They are far above anything the clients write (the Android client stops a bio at 150 characters) and far below what hurts.

| Text | Limit, in characters |
|---|---|
| Display name, group name | 100 |
| Username | 50 |
| Bio | 500 |
| Group description | 2,048 |
| Status text, caption | 4,096 |
| Message text (also when edited) | 65,536 |
| `media_url`, `content_url`, `avatar_url` | 2,048 |
| `thumbnail_url` | 65,536 — it is not always an address: a voice note keeps its waveform there and a client may keep a small inline preview there |
| Ids, type names, colours, durations, file names, an upload's name and declared type | 512 |
| One reaction | 32; at most 64 different reactions on one message |
| E-mail and password at sign-up | 254 and 1,024 |
| Search text | 100 — a longer one finds nobody |
| Ids in one `memberIds` list | 256 |

**Not fixed — seen during this turn.** Rust, source reading, no test unless stated.

*Media*

- **Deleting a message for everyone leaves its file reachable.** `messages::delete_for_everyone` and `groups::delete_message_for_everyone` replace `content` (with nothing; with a notice in a group) and set `is_deleted`; `media_url` and `thumbnail_url` stay in the row and in the message's JSON, and `can_read` does not look at `is_deleted`. The other side can still load the picture.
- **Profile and group pictures are open to every signed-in account that knows the key.** `profile_photo_visibility` hides the address in a profile, not the file; a group's picture can be loaded by accounts outside the group.
- **No index on `media_attachments.file_path`**, and the rules search stored addresses with `instr`, which no index helps: every media read scans `media_attachments` for the exact key, every stored media address scans it once more (§24 #24).
- Unchanged from §12 item 7: no storage quota, and a file's bytes are not checked against its declared type.

*Limits and budgets*

- **How many limiter keys exist is still up to the client.** A sign-in request with a new e-mail adds a key to two limiter maps before the per-address budget refuses it. A key stays in its map until the map holds more than 10,000 keys; from then on every call of `RateLimiter::allow` sweeps out the keys whose window has passed. A key is now a few hundred bytes at most (#41). Asking the per-address limiter first, without counting, would bound what one address can add.
- **PBKDF2 still runs on the async worker threads** (§19.4).
- **Still bounded only by the 2 MiB body limit:** `offer_sdp` of `POST /calls` (stored, pushed to the callee) and `answer_sdp` of `POST /calls/:id/answer` (stored, pushed to the caller); the bodies of `POST /calls/:id/signal` and `POST /group-calls/:id/signal` (relayed, not stored); `status` of `POST /calls/:id/end` — any text, stored and pushed to the other side; `muted_user_id` of `POST /status/mute` — any text and any number of rows (the column has no foreign key), against no budget.

*Accounts*

- **`PATCH /users/me` takes any text as a username** — trimmed, lower-cased, at most 50 characters. There is no character rule, and a username of spaces is stored as the empty string.
- **Uniqueness races end in a 500:** two sign-ups for one e-mail, or two accounts taking one username, at the same moment. The check and the write are separate statements.
- Unchanged from §19.3: an access token works until it expires (15 minutes) after logout; no friendship is needed to call somebody or to put them in a group.

*Reviewed, nothing to change (Rust, source reading)*

- Every handler that takes a request body was checked field by field, by listing what each one reads against the limits it applies. Apart from the fields in the list above, a field without a size rule is one of these: a value from a fixed set — `privacy::patch_settings` (three visibility values), `groups::set_role` (`admin`, `member`), `calls::create` and `group_calls::start` (`audio`, `video`); a boolean or a number; an id that is looked up and never stored (`messages::mark_read`, `typing`, `recording`, `friends::unblock`, `group_calls::start`); a refresh token, which is verified and not stored; or the e-mail and password of a sign-in, which are unbounded on purpose (#41). `media::upload` reads one multipart field, the file.
- **Cross-site requests:** the API has no cookies; a token travels in a header that a page has to set itself. With CORS closed, a page on another site can neither read an answer nor send a request that carries a token. It can still make a visitor's browser send a request without one — a sign-in or sign-up attempt, since a body is parsed whatever type it declares — without seeing the answer; that attempt counts against the visitor's own address.

---

### 19.6 Worker Phase 1 started (2026-11-22; partial fixes deployed)

- **Ownership and scope:** Cloudflare backend `worker/` and its CI only; no `server/`, app, live account, production schema or configuration changes. Branch `arena/6f85019d-nchat-kotlin`, from `c2b3e7c`. A merge under `worker/` deploys to users: tell the owner before each such merge. At the owner’s request and after warning them, PR #92 was merged at 05:10:07 UTC as `0ea52f9e32c806ffd1ccd720282bd76fd87d0743`; `Workers Builds: nchat-friends` succeeded at 05:10:56 UTC, confirming deployment. Phase 1 is incomplete.
- **Test infrastructure:** `c542d74` adds Vitest/Cloudflare Workers pool, local D1 with all migrations, R2 and Durable Object bindings and `.github/workflows/worker.yml`, with signup/login/`/users/me` smoke test. `fe69836` exercises R2 and a real realtime object. The main suite uses per-test isolated storage. In the Wrangler 3-compatible pool, creating a Durable Object or R2 object with isolated storage caused an SQLite sidecar snapshot error locally; the separate `vitest.realtime.config.ts` uses an ephemeral separate runtime without per-test isolation, so its tests must use unique IDs and clean up. Its files share D1 and concurrent migration applications race; keep D1-using tests together under the single `beforeAll` in `test/realtime/group-actions.test.ts` until setup is redesigned. Do not mistake it for a production database. `tsc` checks `src`, not the test files.
- **Profiles:** test commit `b475add` was red in CI run `44986855618` because other accounts' email was visible. `e3266a1` hides email/admin fields in other users' discovery, search and individual profiles; hides email in friend/request/blocked profiles and chat-list profiles. Own profile/auth endpoints retain email. CI run `44986898884` passed. Test fixtures cover these HTTP responses; realtime friend-event serialization shares the same friend profile function but is not directly tested.
- **Groups:** test commit `5dbd1a2` was red in CI run `44986939977`: outsiders could list members and group projections included email. `c905e20` restricts `GET /groups/:id/members` to current members and removes emails from group projections and member lists; CI run `44987031642` passed. The tests include current, outsider and removed member plus list/detail/member-list projections. Test commit `760b4d4` was red in CI run `44987158777` for outsider leave, outsider reactions/delete-for-me, and removed-author delete-for-everyone. `b46c874` requires current membership for those actions; CI run `44987217804` passed. The tests also exercise allowed member actions and last-member leave. Other group authorization defects remain; this is not the complete group fix. Membership checks and subsequent writes are separate database operations, so concurrent removal races have not been ruled out.
- **Realtime (deployed in PR #92):** test `a887ab0` was red in run `44987588982`: arbitrary room access and client-sent forged messages. `7dcaafd` permits only `user:<own id>` and stops relaying client messages while preserving internal broadcasts; run `44987645664` passed. Existing Android socket source uses its own user room and sends no messages; no device test. Token verification and existing open sockets have further auth/session limitations and remain Phase 1 work.
- **Media (partial; deployed in PR #92):** test `5669f84` was red in run `44987702740` for unauthenticated reads and a 206 response without a Range header. That run also exposed a test D1 migration race; media tests were moved into the one D1-using shared-runtime file. `3c4b044` requires a bearer token for reads, uses `private, no-store`, and retains tested Range support; green run `44987775919`. **This is not per-file authorization: any signed-in user who knows a file's key can still read it.** The critical media issue is not fixed until uploader, conversation, group, status and avatar access and attachment checks are implemented and tested, including forwarding (§19.5 #44 and §19.3 #23). A pre-existing public cached response may persist; `no-store` on new responses cannot recall data already cached. PR #92 was merged with this limitation explicitly disclosed; media is not private from other signed-in users.
- **Not fixed:** per-file media authorization and attachment checks remain; Status, calls, friend/message authorization, sign-in/rate limiting, CORS, admin configuration, size limits and the rest of §33 remain. The source still reveals account existence at signup/check-email. Do not claim Phase 1 is finished. The owner confirmed on 2026-11-22 that Settings → Sync check → Search (Find) passes. The owner confirmed only the Android app uses NChat. Realtime restriction is deployed; media access control still needs to be completed test-first.
- **Supply-chain observation:** `npm audit` 2026-11-22 reported 16 advisories in the complete installed tree (4 moderate, 9 high, 3 critical); `npm audit --omit=dev` reported one moderate production dependency, Hono. These are advisory counts, not proof of exploitability; the pinned older Workers test pool and Wrangler are development dependencies. Evaluate patched compatible versions and rerun tests before upgrading. No upgrade was made for these findings.

## 20. Completed work

**Completed with objective evidence in this session:** Phase 0 repository discovery, latest-commit verification, source-backed architecture/security map, competitor comparison, roadmap, `agent.md`, Markdown consolidation, baseline checks listed in §36.

**Historically shipped implementation work (source exists; product-level completion is not claimed without E2E evidence):** remote repositories and JWT transport (1.0.18/1.0.19); media rendering/upload and status composer (1.0.19/1.0.20); build-time backend address (1.0.21); Keystore token storage, upload limits, path traversal fix (1.0.22); private Rust media, photo compression, chat cache, no server switcher (1.0.23); crash reporting (1.0.24); defensive preference reads (1.0.25); API log/Sync check (1.0.26); full user search and profile avatar (1.0.27); status/group-info routes (1.0.28); real voice audio (1.0.30); non-destructive device blocking (1.0.31); session-loss handling (1.0.32); history recovery (1.0.33); account isolation (1.0.34); optimistic send/retry (1.0.35); persistent outbox (1.0.36); UUID idempotency IDs (1.0.37); friend graph error states (1.0.38); realtime resync/typing expiry (1.0.39); real call signaling and status view recording (1.0.40); WebRTC media layer and TURN (1.0.41); durable friend graph (1.0.42); durable message cache and connectivity watch (1.0.43); continuously mirrored chat/group lists (1.0.44); real voice waveform and offline clip queue (1.0.45); previews/replies/deletes/reactions/forwarding (1.0.46); authenticated media playback (1.0.47); gesture ownership/upload progress (1.0.48); swipe reply/double-tap reaction/voice speed (1.0.49); in-chat search/multi-select/starred/drafts/photo pager (1.0.50); system notifications (1.0.51); text formatting/swipe archive/pinned message/message info (1.0.52); camera/location (1.0.53); mentions/private reply (1.0.54); storage manager/media index (1.0.55); group voice calls mesh (1.0.56/1.0.57); FCM-less background socket (1.0.58); call bug fixes (1.0.59); notification photos and event alerts (1.0.60); chat-list grid (1.0.61); notification deep links (1.0.62); background call ring/decline (1.0.63); full-screen update page/mention notifications (1.0.64); wallpapers/group sender runs (1.0.65); Groups/Status empty states (1.0.66); emoji picker (1.0.67); complete status composer/viewer (1.0.68); 1.0.69–1.0.74 release/onboarding/update-signing/system-downloader hardening (see §32).

**Completed with objective evidence on 2026-11-10 (Phase 1, Rust backend only; branch `arena/56647832-nchat-kotlin`, not merged):** an authorization regression suite for the Rust API (`server/tests/authz.rs`, 45 tests) and the fixes it called for — group membership checks and e-mail redaction (§33 item 3), the status audience (§33 item 4), call-signal integrity, and two false announcements (§19.3). Evidence: the suite failed in CI before the fixes (runs `42790409920`, `42794405563`) and `cargo test` is green after them (run `42794684951` on `a1d2398`); see §36. Not completed: everything on the Worker side of Phase 1, and items 6–8.

**Completed with objective evidence on 2026-11-10 (second Phase 1 turn; same branch, not merged):** on the Rust backend, a per-account sign-in budget and an upgrade path for password hashes, each with a test that failed in CI before the change and passes after it (§19.4 #28–#29). On Android, the signer lookup of the in-app updater, with a test that failed before the fix (§19.4 #24). The rest of the updater repair (§19.4 #25–#27) is written and builds in CI but is **not** claimed as completed: its page behaviour has no test, and nothing has run on a device.

**Completed with objective evidence on 2026-11-10 (third Phase 1 turn; same branch, pull request #89):** on the Rust backend, the rest of §33 item 7 — the connection's address for limits, a credential budget per address, send and contact budgets per account, equal sign-in timing, the CORS allowlist, the stored admin role, sizes for text and reactions, clean answers for unknown ids and for internal errors — and with it the hiding of other users' e-mail addresses and the media rules (§19.3 #23, attaching by reference, exact keys, served types). Each has tests in `server/tests/phase1_remainder.rs` that failed in CI before the code (runs `42854637982`, `42902301878`) and pass after it (run `42903011159`); §19.5 names the tests and the limits of each fix. Not completed and not claimed: anything on the Worker; the “Not fixed” list of §19.5; any run of the Rust server outside CI.

**Completed with objective evidence on 2026-11-11:** pull request #89 is merged (`45d793a`) and release `nchat-v1.0.75` is published with its APK (§36). The code of the Cloudflare backend is in this repository as `worker/`: the same bytes as in `nchat-friends@616a9e6` (equal git blob ids), and it type-checks and bundles from its new place. Not completed and not claimed: any fix in `worker/`; CI or tests for `worker/`; any deployment; the connection between Cloudflare and this repository.

**2026-11-11, evening — nothing new is claimed as completed.** Observed, and not more: the live backend answers at its address (§36); `worker/` type-checks and bundles as before; a new `worker/README.md` describes how the backend is deployed. Reported by the owner and not visible to an agent: Cloudflare's build is connected to this repository. Not known when this was written: whether a build from this repository succeeds — the first one starts with the merge of pull request #91 (§27).

---

## 21. Partially completed work

- Two wire-compatible backends with divergent security controls; parity is incomplete. *Update 2026-11-10:* the gap is wider on the Phase 1 branch — Rust now refuses the requests listed in §19.1 #4–#7 and §19.3, which the Worker still accepts. That is deliberate (fix first where tests can run); the Worker has to follow. *Update (third turn):* wider again — the third-turn bullet in §8 lists what Rust now answers differently.
- Account lifecycle: email/password, profile setup, refresh/logout exist; no phone/OTP, 2FA, recovery, device list, account deletion, or data export.
- Blocking: server block in Worker is destructive, Android block is device-local, Rust block is non-destructive; no single consistent policy.
- Status privacy: stored `privacy` field and Rust media audience check, but feed and viewer routes do not enforce it. *Update 2026-11-10:* enforced in Rust on the Phase 1 branch (feed, push, view, viewer list, media); still unenforced in the Worker; selected/excluded-contact audiences have no schema.
- Multi-device: same account’s sockets receive personal-room events, but no device identity, linked-device verification, app-state sync, or per-device revocation.
- Push: local notifications and a foreground socket work around lack of FCM; no real push infrastructure.
- Group calls: audio-only mesh; no group video, SFU, or capacity measurement.
- Search: user search and local in-chat/media search; no server-side message search, filters, or privacy-tested global search.
- Local state: many WhatsApp-like features are deliberately device-only (drafts, stars, pins, archive, wallpaper), so they do not follow the account across devices.
- UI/accessibility: strong phone-portrait design system, but no dark mode, tablet/foldable layout, or accessibility/UI automation evidence.
- Tests: unit and Rust integration tests exist; no Android UI tests, E2E journeys, migration tests against a copy, load tests, or security regression suite. *Update 2026-11-10:* a security (authorization) regression suite now exists for the Rust backend on the Phase 1 branch; there is none for the Worker or for Android. *Update (third turn):* the Rust suite also covers limits, CORS, the admin role, input sizes and media reuse (`phase1_remainder.rs`) — 94 integration tests in all.
- Deployment: Android and local web/worker builds are green; Cloudflare Workers Builds failed at backend main head.
- Phase 1 critical security (added 2026-11-10): the Rust half is done on a branch that is not merged; the Worker half is not started; items 6–8 of §33 are open in both. *Update (second turn):* item 8 and part of item 7 are now done in Rust; the rest stands. By the owner's decision the branch is merged only when all of Phase 1 is finished (§33). *Update (third turn):* the owner narrowed Phase 1 to this repository (§33). In that sense it is finished in Rust and goes to `main` with pull request #89; the Worker half is not started and is outside this work.
- In-app updater (added 2026-11-10): exists since 1.0.8; repaired as 1.0.75 on the Phase 1 branch; never proven on a device; not offered before sign-in; the system installer's result is not observed (§19.4). *Update (third turn):* 1.0.75 is what the merge of pull request #89 releases; still never proven on a device. *Update 2026-11-11:* released; still never proven on a device.
- Cloudflare backend in this repository (added 2026-11-11): the code is here (`worker/`). Cloudflare is not connected to this repository yet, its builds have failed since 2026-11-03 for a reason nobody has seen, `worker/` has no CI and no tests, and none of Phase 1 exists in it (§0, §27, §33). *Update 2026-11-11, evening:* connected by the owner (§27). The first build from here starts with the merge of pull request #91; its result is not recorded in this file. Still no CI, no tests and nothing of Phase 1 — and from now on every merge under `worker/` deploys.

---

## 22. Remaining work

Phase 1 critical security; Phase 2 account lifecycle; Phase 3 reliable messaging; Phase 4 contacts/groups; Phase 5 media/voice messages; Phase 6 push; Phase 7 calls; Phase 8 status/advanced messaging; Phase 9 E2EE; Phase 10 UI/UX/performance; Phase 11 production readiness. Detailed roadmap is §33. Cross-cutting remaining work: authorization tests, durable event recovery, migration runner, device model, real push, E2EE design, backup/restore, monitoring/alerting, load tests, accessibility, dark/tablet layouts, and end-to-end scenario evidence. *Update 2026-11-10:* of Phase 1, the Rust-side authorization work is done on branch `arena/56647832-nchat-kotlin` (not merged). Still remaining in Phase 1: every Worker-side item (1–5), durable events (6), rate limits, CORS and admin role (7), the PBKDF2 plan (8), and the residual risks and finding #23 in §19.3. *Update 2026-11-10 (third turn):* in this repository the Rust side of Phase 1 is done as the owner defined it (§33). What remains of Phase 1 is the Worker, and the “Not fixed” lists of §19.3, §19.4 and §19.5. *Update 2026-11-11:* Phase 1 on the Cloudflare backend is what remains of Phase 1, it is done in `worker/` in this repository, and it is the next task (§33). Sentences above that place it in another repository or outside this work are superseded (§0).

---

## 23. Blocked work

| Work | Exact limitation |
|---|---|
| Inspect/fix Cloudflare Workers Build failure details | Sandbox outbound network allows GitHub/npm/PyPI only; Cloudflare dashboard build logs are not accessible. GitHub check-runs expose only build IDs and failure conclusion. *2026-11-11:* still so. The owner can open a failed build in the Cloudflare dashboard and copy its log into the chat; that is the only way an agent gets to read it (§27) *2026-11-11, evening:* asked for the log of the last failed build, the owner saw no failed entry (“there is no failed deployment i see”): the Deployments list shows what went live, and by Cloudflare's documentation failed builds are in another list (Deployments → “View build history”). With the build connected to this repository, a failed build is a red check on the commit here, and its “Details” link opens the build for the owner |
| Local Android build/unit tests | No `java`, `gradle`, Android SDK, or local Gradle daemon in this sandbox. CI is the only compile/test evidence. |
| Local Rust `cargo test` | No `cargo`/`rustc` installed. Last CI success is on a prior commit, not HEAD. *Update 2026-11-10:* still no local toolchain, and none can be installed — the official Rust hosts are outside the sandbox's network allowlist, and mirrors must not be used (Appendix C). CI has since run on `main` at `a867fdd` (run `42779970114`) and on every `server/` push of the Phase 1 branch. |
| Real two-device call/media/push/notification tests | No physical devices, emulator, FCM credentials, TURN credentials, or live staging accounts in this session. |
| Production D1/SQLite migration or restore drill | No production database access; directive forbids destructive operations without explicit authorization. |
| Secret rotation / signing-key migration | Requires explicit authorization; key rotation breaks in-place updates for existing demo-signed installs. *2026-11-11, evening:* for `JWT_SECRET` the owner has been advised to replace the value and has the steps (§27). It is the owner's action in the dashboard; whether it was done is not known |
| Production deployment | Requires explicit authorization and Cloudflare dashboard access. *2026-11-11:* and first the owner's step of connecting the Worker's build to this repository (§27) *2026-11-11, evening:* the connection is made (owner's report). A merge to `main` that changes `worker/**` is now a deployment (§0 rule 6). The owner's “Go” covered pull request #91 and nothing after it |
| E2EE protocol work | Requires a separate security design and interoperability plan; cannot be inferred from current plaintext schema. |
| Worker half of Phase 1 (added 2026-11-10) | The Worker lives in `cybereagle472/nchat-friends`; a session is tied to one repository and branch, and the Phase 1 session was tied to `NChat-kotlin`. It needs a session on that repository. The Worker has no test suite and no test script in `worker/package.json`, so the first step there is a way to run tests. *Update, third turn:* by the owner's decision it is also outside the Phase 1 work of this repository (§33). *Update 2026-11-11:* **not blocked any more** — the Worker's code is in `worker/` in this repository and the owner wants the work done here (§0). What it still needs first is a way to run tests |
| Reading green Rust CI output, `cargo fmt` and clippy results (added 2026-11-10) | Actions logs are served from a host outside the sandbox allowlist. Readable: run and step conclusions, check-run annotations, and the failure log the workflow commits on a red run. The format and clippy steps are `continue-on-error`, so their conclusions say nothing. |

---

## 24. Technical debt

1. `RemoteChatRepository.kt` is 2,634 lines; split transport, mapping, event reducer, and state.
2. Cloudflare Worker and Rust backend have drifted in authorization behavior despite sharing wire contracts. *Update 2026-11-10:* the Phase 1 branch widens this on purpose (Rust hardened first; see the note on ADR 002 in §31). The differences are listed in §8, §19.1 #4–#7 and §19.3.
3. No event sequence/cursor/transactional outbox; reconnect resync refetches lists/open chats.
4. No migration runner/version table; only 0001/0002 scripts in Worker `package.json`; Rust `CREATE IF NOT EXISTS` does not alter old schemas.
5. `RealtimeRoom` uses in-memory sockets with no Hibernation API, heartbeat, or room membership policy; Rust Hub is process-local.
6. JSON-in-TEXT columns for reactions/deleted_for/waveforms; no typed attachment or read-receipt tables.
7. Public demo signing key and historical secret examples committed; production secret lifecycle missing.
8. Stale `.ci/last-failure.log` and several stale docs (now consolidated/removed from this repository).
9. `declineGroupCall` has no textual caller; group call decline flow needs verification.
10. No Room/SQLCipher local DB; JSON caches can grow, though MessageStore bounds 300 messages/chat and Coil caps 128 MB.
11. No Compose UI tests, E2E tests, load tests, or security regression suite. *Update 2026-11-10:* a Rust authorization regression suite exists on the Phase 1 branch (`server/tests/authz.rs`).
12. No central input schema/MIME allowlist, quota, cleanup, or audit logging.
13. Web client `npm run lint` is defined but ESLint is not installed (historical backend `CLAUDE.md` finding); use typecheck/build.
14. All 11 backend Markdown files are retained but several are stale (`CLAUDE.md`, `README.md`, `APP_DESCRIPTION.md`, `worker/README.md`, setup guides). They contain React 19/Radix, disappearing-message, push, production-grade, branch-specific `arena/940244a7-nchat-friends`, “21 tables”, and “only 0001/0002” claims; the dashboard guide also contains an exposed example JWT secret. See Appendix A.10. *2026-11-11:* for both reasons the three `worker/` guides were not copied into this repository with the code (§27).
15. No dark mode, tablet/foldable layout, accessibility audit, or localization beyond English resources.
16. (2026-11-10) `cargo fmt --all -- --check` fails on `main` and on the Phase 1 branch. The step is advisory (`continue-on-error`) and its diff cannot be read without a Rust toolchain or log access, so nobody has fixed it, and the Phase 1 code very likely adds to it (an inference: the annotation's log line moved from 1895 on `main` to 2225 on the branch). Run `cargo fmt` once where a toolchain exists, then consider making the step blocking.
17. (2026-11-10) A green Rust CI run leaves nothing an agent can read: only step conclusions. The test summary is visible only in the failure log that a red run commits. A workflow step that emits the `test result:` lines as a `::notice` would make green runs auditable through the annotations API. Not changed, because workflow edits were out of scope.
18. (2026-11-10) Android `CallRepository.handleGroupEvent` matches group-call events by fragments of their name. It drops a participant only for an event whose type contains `leave`, but both backends send `group-call:participant-left`, so that branch never runs for the event the servers actually send, and a leaver is not taken out of the roster by it (source reading; not tested on a device). It also reads the call id from `callId` before `call_id`, which is what made §19.3 #13 possible.
19. (2026-11-10) The user projections return every user's `email` to any signed-in caller in both backends (§19.3, residual risks). Needs a product decision before code. *Update (third turn):* decided and done in Rust — hidden (§19.5 #44). The Worker was not changed.
20. (2026-11-10) Rust media access lets the first kind of conversation that references a file decide alone (§19.3 #23). *Update (third turn):* fixed (§19.5 #23).
21. (2026-11-10) The updater hands the APK to the system with `startActivity` (`ACTION_VIEW`, then `ACTION_INSTALL_PACKAGE`) and never learns whether the install succeeded; `PackageInstaller` sessions would report it. The update page exists only for signed-in users, keeps its state in the composable (lost on process death) and has no test; `SettingsViewModel` repeats the download-and-install flow with the older behaviour.
22. (2026-11-10) `version.json` is read from raw `main`, so a version is announced before its APK exists. Publishing the manifest with the release, or reading the release API, would remove the window.
23. (2026-11-10) Rust sign-in: `ratelimit::client_key` trusts a client-written header, sign-up is limited per address-and-e-mail only, and PBKDF2 runs on async worker threads (§19.4). *Update (third turn):* the address and the sign-up limit are fixed (§19.5 #38, #39); PBKDF2 on the async worker threads is not.
24. (2026-11-10, third turn) `media_attachments.file_path` has no index and is not unique, and the Rust media rules search stored addresses with `instr`. Every media read scans the table for the exact key; every stored media address scans it once more. `CREATE INDEX IF NOT EXISTS idx_media_attachments_file_path ON media_attachments(file_path)` would cover the exact lookups. Left out because that turn changed no schema.
25. (2026-11-10, third turn) The Rust text limits are constants (`routes::limits`) applied handler by handler with `ensure_lengths`: a new handler has no limit until its author adds one. There is still no central input schema (#12).
26. (2026-11-10, third turn) The Rust budgets live in memory, per process (`ratelimit.rs`): a restart empties them, two server processes would each keep their own, and old keys are swept only above 10,000 keys, then on every call (§19.5, “Not fixed”).
27. (2026-11-10, third turn) The Rust admin role can be given only through `NCHAT_ADMIN_EMAIL` and a restart, or by editing the database. No route or screen manages it.
28. (2026-11-10, third turn) A Rust upload writes its file before its database row. If the insert fails, the file stays on disk: nobody can read it (no row, no access) and nothing removes it.
29. (2026-11-11) `worker/` has no CI and no tests. `.github/workflows/backend.yml` covers `server/**` only. First step of the next task (§33).
30. (2026-11-11) The APK workflow has no path filter: every push to `main` — a backend-only or `agent.md`-only one too — builds the app again and replaces the APK file of the current release. With the backend in this repository that will happen often. A `paths:` filter (`app/**`, the Gradle files, `version.json`, `nchat.properties`, `.github/scripts/**`, the keystore file, the workflow itself) would stop it; prove that a version bump still publishes before relying on it.
31. (2026-11-11) The Wrangler locked in `worker/package-lock.json` is 3.114.17 and reports itself out of date (4.x exists). Not known to break anything. Moving to 4.x is a major-version change: do it on purpose and by itself, never inside a security fix.
32. (2026-11-11) Nothing records which of `worker/migrations/0001`–`0005` the live D1 database has, and `worker/package.json` has scripts for the first two only (§25, §27).
33. (2026-11-11) With `server/` out of use (§0) the Rust code will fall behind `worker/` with every backend change. That is accepted. If the owner later wants `server/` deleted or revived, record it in §0.
34. (2026-11-11) `nchat.properties` says the backend's address is kept out of git. It is in git: in `worker/wrangler.toml` (`PUBLIC_API_URL`) and, since Phase 0, in §26 of this file. It was public in `nchat-friends` before and is inside every APK, so nothing new is disclosed; the comment is out of date.
35. (2026-11-11, evening) Every stored media address contains the backend's host name. `POST /media/upload` answers with `PUBLIC_API_URL` + `/media/file/<key>`; the app stores that full address and sends it back; the backend saves what it is given — `messages.media_url` and `thumbnail_url`, the same two in `group_messages`, `users.avatar_url`, `groups.avatar_url`, `statuses.content_url` and `thumbnail_url`. So the host can never change — not by renaming the Worker, not by moving to a custom domain — without rewriting those columns, and the phones' own caches hold the same addresses. Storing the key and building the address when answering would remove the tie. Found when a rename took the app offline (§27).
36. (2026-11-11, evening) Nobody can change or reset a password. `worker/src/routes/auth.ts` has `check-email`, `signup`, `login`, `refresh`, `logout` and `me`; the app has no screen for it. A forgotten password is a lost account, and it makes replacing `JWT_SECRET` costly, because that signs everyone out (§27). Phase 2 names recovery; “change password, old password required” may have to come sooner. Do not build a change that needs only a valid token while the secret may be public (§27).
37. (2026-11-11, evening) The running backend does not say which version it is: `/` and `/health` answer constants. An agent can see that it is up, and can see Cloudflare's check on a commit, but cannot tie the two together. A version in `/health` — the commit, put in at build time — would let an agent confirm a deployment by itself.
38. (2026-11-11, evening) Nothing stands between a merge and every user. Cloudflare deploys each merge to `main` that changes `worker/**`, and `worker/` has no tests and no CI (#29). Until the test workflow of §33 exists, the only gate is the agent's own `npm run typecheck` and dry-run bundle before merging, and the owner's test in the app after.

---

## 25. Database migration history

| Version | File | Change | Current automation |
|---|---|---|---|
| 0001 | `0001_init.sql` | 20 core tables: users, sessions, presence, friend requests/friendships/blocks, messages, groups/members/messages, calls, statuses/views/mutes, privacy/notification/notifications/push subscriptions, media attachments | Worker `db:migrate:local/remote`; Rust `schema.sql` bootstrap |
| 0002 | `0002_privacy_extra.sql` | `ALTER privacy_settings` add `about_visibility`, `online_status_enabled` | Worker scripts for local/remote; folded into Rust `schema.sql` |
| 0003 | `0003_group_voice_duration.sql` | `ALTER group_messages ADD COLUMN duration TEXT` | Manual Wrangler only; no npm script |
| 0004 | `0004_group_read_state.sql` | `group_read_state` table + indexes | Manual Wrangler only; no npm script |
| 0005 | `0005_group_calls.sql` | `group_calls`, `group_call_participants`, indexes; documents mesh/no-SFU | Manual Wrangler only; no npm script |
| 0006 | `0006_trusted_media_references.sql` | `trusted_media_references` table, index, six cleanup triggers | Applied by the owner in the D1 console before PR #93 was merged (owner's report, 2026-11-23) |
| 0007 | `0007_restore_friendships.sql` | restores friendship rows that an accepted request still declares | Its content was run by the owner in the D1 console on 2026-11-23 |
| 0008 | `0008_e2ee_keys.sql` | `user_crypto_keys`, `one_time_prekeys`, index | **Not applied as of 2026-11-24.** The owner runs it in the D1 console: the statements are in the entry "E2EE: handed to the owner" at the end of this file |
| 0009 | `0009_e2ee_attachments_groups.sql` | two nullable columns on `media_attachments`; `group_sender_keys`, index | As 0008 |

*2026-11-24:* every migration since 0006 has reached the live database through the dashboard's D1 console, pasted by the owner on a phone. That is the only way there is (rule 8); "Manual Wrangler" in the rows above describes what the old repository's notes assumed, not something the owner can do.

`server/migrations/` and `worker/migrations/` contain identical table sets (verified by parsing SQL). `server/schema.sql` contains the same 22 tables with `CREATE TABLE IF NOT EXISTS` and indexes; it is safe to rerun on a fresh/current database but is **not** a migration system and will not add missing columns to an old database. There is no `schema_migrations` table, checksum, rollback script, or staging-copy test. Never delete/recreate production databases. Back up `NCHAT_DATA_DIR` (SQLite + `media/`) and use a SQLite-aware backup for a live WAL database; document rollback limitations before any migration.

*2026-11-11:* `worker/migrations/0001`–`0005` are now in this repository. Nothing records which of them the live D1 database has. The backend that Cloudflare last built (`7916475`) already contains the code that needs 0003–0005, so they are probably applied; only the owner can look (Cloudflare dashboard → D1 → `nchat-db` → the tables `group_read_state`, `group_calls`, `group_call_participants` and the column `group_messages.duration`). A new migration is applied by the owner (§27).

---

## 26. Configuration and environment variable inventory

| Scope | Name | Default / current value | Purpose |
|---|---|---|---|
| Android build | `NCHAT_API_BASE` / `-PNCHAT_API_BASE` / `local.properties:nchat.apiBase` / `nchat.properties:apiBase` | committed `apiBase=` empty; CI repository variable injects value | single build-time backend root; empty shows `MissingServerScreen`; bare host normalized to HTTPS |
| Android release | `KEY_STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` | workflow supplies public demo values | signs `app/release.keystore` restored from `.github/nchat-demo-keystore.b64` |
| Android manifest | `versionCode` 82, `versionName` 1.0.74 on `main`; *2026-11-10:* 83 / 1.0.75 on the Phase 1 branch | `version.json` must match | in-app updater and CI APK verification |
| Rust server | `PORT` | 8080 | binds `0.0.0.0:8080` |
| Rust server | `NCHAT_DATA_DIR` | `data` | `nchat.sqlite` + `media/` |
| Rust server | `JWT_SECRET` / `NCHAT_SECRET` | random ephemeral if unset (warning) | JWT and media-link signing; set persistent secret in production |
| Rust server | `PUBLIC_API_URL` | `http://localhost:<PORT>` | absolute media URL base |
| Rust server | `NCHAT_POOL` | 8 | SQLite connections |
| Rust server | `NCHAT_MAX_UPLOAD_MB` | 100 | per-upload cap, 413 on exceed |
| Rust server | `NCHAT_AUTH_RATE` / `NCHAT_AUTH_WINDOW_SECS` | 10 / 300 | process-local signup/login throttle *2026-11-10, third turn:* counted per connection address and account (see `NCHAT_TRUSTED_PROXIES`); the window is shared by the other two credential budgets |
| Rust server | `NCHAT_AUTH_ACCOUNT_RATE` | 3 × `NCHAT_AUTH_RATE` (30) | sign-in attempts per account in the same window, whatever address they claim to come from (added 2026-11-10, Phase 1 branch) |
| Rust server | `NCHAT_AUTH_ADDRESS_RATE` | 3 × `NCHAT_AUTH_RATE` (30) | password hashes one address may ask for in the window, sign-up and sign-in together, whatever accounts they name (added 2026-11-10, third Phase 1 turn) |
| Rust server | `NCHAT_TRUSTED_PROXIES` | 0 | how many reverse proxies stand in front. 0: limits count against the connection's own address and `X-Forwarded-For` is ignored. n: the n-th entry from the right of `X-Forwarded-For` is the client. It must be the real number — too low and every client is counted as the proxy, too high and a client can name its own address (added 2026-11-10, third Phase 1 turn; §27) |
| Rust server | `NCHAT_SEND_RATE` | 300 | messages, group messages, statuses and uploads one account may send in 60 s; then 429 (added 2026-11-10, third Phase 1 turn) |
| Rust server | `NCHAT_CONTACT_RATE` | 30 | friend requests, new groups, member additions, calls and group-call starts one account may make in 300 s; then 429 (added 2026-11-10, third Phase 1 turn) |
| Rust server | `NCHAT_CORS_ORIGINS` | empty = no CORS headers | comma-separated web origins, written as a browser sends them (`https://chat.example`); `*` allows every origin, which was the behaviour before (added 2026-11-10, third Phase 1 turn) |
| Rust server | `NCHAT_PBKDF2_ITERATIONS` | 100000; a lower value counts as 100000, a higher one as 10000000 | rounds for new and upgraded password hashes — read §27 before raising it (added 2026-11-10, Phase 1 branch) |
| Rust server | `NCHAT_MEDIA_PUBLIC` | 0 | `1` disables private media enforcement |
| Rust server | `NCHAT_MEDIA_TTL` | 600 s | signed media link lifetime |
| Rust server | `NCHAT_ADMIN_EMAIL` | unset = no admin | `/admin/stats` gate *2026-11-10, third turn:* no longer compared with the caller. Read once at start-up: the account that has this address gets the role `users.is_admin` and every other account loses it; if no account has it, nobody is admin and the log says so. Unset: roles already in the database stay as they are |
| Rust server | `CF_TURN_KEY_ID` / `CF_TURN_KEY_API_TOKEN` | unset → `{iceServers:null}` | Cloudflare Realtime TURN credential minting |
| Rust server | `NCHAT_LOG` | `info` | tracing filter |
| Cloudflare Worker | `JWT_SECRET` | secret | JWT signing; never commit |
| Cloudflare Worker | `PUBLIC_API_URL` | `https://nchat-friends.usa66486.workers.dev` in current `wrangler.toml` | media URL base |
| Cloudflare Worker | `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY` | optional; no route uses them | planned Web Push |
| Cloudflare Worker | `CF_TURN_KEY_ID`, `CF_TURN_KEY_API_TOKEN` | optional | TURN credentials |
| Cloudflare bindings | `DB`, `MEDIA`, `REALTIME` | D1 `nchat-db`, R2 `nchat-media`, Durable Object `RealtimeRoom` | runtime resources; D1 database ID is committed in `wrangler.toml` |
| Web frontend | `VITE_API_URL` | `.env.local` | Worker URL |
| Web frontend | `VITE_VAPID_PUBLIC_KEY`, `VITE_GIPHY_API_KEY` | optional | historical Web Push/GIF configuration |

**Secret rules:** never expose or commit JWT secrets, TURN API tokens, keystore passwords, or refresh tokens. Application request spans omit query strings because the WebSocket URL contains a bearer token; configure reverse proxies likewise. The committed demo keystore and static guide secret are known exposures, not acceptable production credentials.

*2026-11-11, evening:* what the live Worker has, as the owner reported it from the dashboard: the secrets `JWT_SECRET`, `CF_TURN_KEY_ID` and `CF_TURN_KEY_API_TOKEN`, and the plain variable `PUBLIC_API_URL`. That list has no `VAPID_*` entry. A deploy from this repository sets `PUBLIC_API_URL` to the value in `worker/wrangler.toml` each time and leaves the secrets alone. The build settings are configuration too, and they exist only in the dashboard: §27 and `worker/README.md` list them as the owner reported them.

---

## 27. Build and deployment procedures

### Android

1. CI workflow `.github/workflows/build-apk.yaml` runs on `main` and `arena/**` pushes and manual dispatch.
2. JDK 17, Gradle 8.2, Android SDK 34/build-tools 34.0.0; restore demo keystore from base64.
3. Check `NCHAT_API_BASE`; on `main`, an empty value fails the release gate; on arena branches it warns and builds a MissingServer APK.
4. `python3 -m unittest discover -s .github/scripts -p 'test_*.py'`.
5. `gradle --no-daemon --stacktrace :app:testDebugUnitTest`.
6. `gradle --no-daemon --stacktrace :app:assembleRelease` with signing and API-base environment.
7. `apksigner verify --print-certs`, `aapt dump badging`, `verify_release_apk.py` validates package, version, release tag/URL, and pinned certificate fingerprint.
8. On `main`, upload artifact and publish GitHub Release using `version.json` `releaseTag` and notes.
9. Local build command requires a JDK/Android SDK/Gradle install not present in this sandbox: `gradle :app:assembleRelease`; set `NCHAT_API_BASE` to an HTTPS backend. A missing address is not an error for local builds but shows MissingServerScreen.
10. Version bumps must update `app/build.gradle` and `version.json` in the same commit; keep `versionCode` monotonically increasing and the signing key unchanged.
11. *(2026-11-10)* A release reaches phones in two steps that are minutes apart: `version.json` on `main` is visible as soon as the merge lands (the raw file host can serve an older copy for a few minutes — general knowledge, not measured from this sandbox; the app asks with `Cache-Control: no-cache`); the APK only when the `main` run has built and published it. In between the download answers 404; from 1.0.75 the app says so.
12. *(2026-11-10)* An update is carried out by the version that is installed, not by the one being installed. A repair to the updater therefore helps from the following update on, and the notes of the repairing release must say what to do if the old code fails.
13. *(2026-11-10)* When a branch that carries a version bump waits — as the Phase 1 branch does — check before merging that `main` has not used that version, and that `releaseNotes` describe everything in the APK since the last release.

### Rust backend

```sh
cd server
JWT_SECRET='<long-random-secret>' PUBLIC_API_URL='https://chat.example.com' \
NCHAT_DATA_DIR=data cargo run --release
cargo build --all-targets
cargo fmt --all -- --check
cargo clippy --all-targets
cargo test
```

Terminate TLS in a trusted reverse proxy; set `NCHAT_API_BASE` in the Android build to the public HTTPS URL. `GET /health` returns `{"ok":true}`. Back up the SQLite database and media directory; use a SQLite-aware backup for live WAL.

**Before running a build that contains Phase 1 (2026-11-10, third turn).** Written from the source and the tests; the server was not run outside CI.

1. **Behind a reverse proxy, set `NCHAT_TRUSTED_PROXIES`** to the number of proxies in front. Left at 0, every client is counted as the proxy: all of them share one credential budget (30 sign-ups and sign-ins in five minutes by default), and the log says once “a request carried X-Forwarded-For and it was ignored”. The proxy must add the address it saw to `X-Forwarded-For`, and nothing but the proxy may reach the server's port. Without a proxy leave it at 0.
2. **A web client on another origin needs its origin in `NCHAT_CORS_ORIGINS`.** Without it browsers refuse its requests. The Android app is not affected.
3. **`NCHAT_ADMIN_EMAIL` takes effect at start-up only.** Create the admin's account, make sure it is yours, then restart. The log says whether an account was found.
4. The send and contact budgets and the text limits need no setting (values: §9 item 13, §19.5). Nothing in the database changes when such a build first starts, except `users.is_admin` when `NCHAT_ADMIN_EMAIL` is set.

**Password hash work factor — the plan for §33 item 8 (2026-11-10).** Both backends store `rounds:salt:key` (PBKDF2-HMAC-SHA256, 16-byte salt, 32-byte key) and both read `rounds` from the stored text, so a hash made with another count keeps verifying. On the Rust backend (Phase 1 branch) raising the count needs no script and no password reset:

1. Set `NCHAT_PBKDF2_ITERATIONS` (a value below 100 000 counts as 100 000, one above 10 000 000 as 10 000 000). New accounts get the new count at once.
2. Each existing account is upgraded after its next successful sign-in, the only time the server holds the password. A stronger hash is never replaced by a weaker one, so turning the setting back down rewrites nothing.
3. Watch progress with `SELECT substr(password_hash, 1, instr(password_hash, ':') - 1) AS rounds, COUNT(*) FROM users GROUP BY 1;`. Accounts that never sign in keep their old hash; forcing them is a product decision (expiry or reset), not a migration step.
4. Try it on a copy first, never on the live file: `sqlite3 data/nchat.sqlite ".backup /tmp/nchat-copy/nchat.sqlite"` (the directory must exist; the server looks for a file of exactly that name in `NCHAT_DATA_DIR`), start a second server with `NCHAT_DATA_DIR=/tmp/nchat-copy`, another `PORT` and the new setting; sign in with a test account; run the query on the copy. These manual steps are written from the source and have not been carried out — there is no toolchain and no real database in the agent's sandbox. `server/tests/auth_hardening.rs` is the automated form: its rows were computed by another implementation (Python `hashlib`) and copied into the test database.

**The constraint is the other backend.** A hash written with more rounds than the Worker's runtime will compute cannot be verified there, so such accounts stop being portable from Rust to the Worker. Cloudflare's Web Crypto is reported to cap PBKDF2 at 100 000 iterations — **not verified in this project**; verify it in the Worker session before deciding anything. If it holds, the Worker cannot go higher with PBKDF2 at all, and a stronger work factor there means another algorithm and a new stored prefix that both backends recognise. Until that is decided, leave the Rust setting at its default. The Worker also lacks the two guards Rust now has: an upper bound on the stored count, and an upgrade path.

### Cloudflare Worker / web frontend

```sh
# backend
cd worker
npm install
npx wrangler login
npx wrangler d1 create nchat-db           # put database_id into wrangler.toml
npx wrangler r2 bucket create nchat-media
npm run db:migrate:remote                 # 0001 only; 0002..0005 currently manual
npx wrangler secret put JWT_SECRET
npm run deploy

# frontend
cd ..
npm install
npm run dev                              # http://localhost:3000
npm run type-check && npm run build       # produces dist/
```

Dashboard-only path: create D1/R2, set the D1 ID in `worker/wrangler.toml`, connect two Workers Builds projects (frontend root `/` with build `npm run build`; backend root `worker` with empty build command), set `JWT_SECRET`, set `PUBLIC_API_URL`, apply 0001/0002 SQL in the D1 console, verify `DB`/`MEDIA`/`REALTIME` bindings, then smoke-test `/health`, signup, and `/users/me`. Both projects’ production branch should be `main`; `npx wrangler preview` is not a deploy command. The frontend bakes `__BUILD_COMMIT__` into Settings ▸ About for deployment freshness.

**This session performed no deployment.** Cloudflare deploy remains blocked pending dashboard log access and explicit authorization. *2026-11-11:* the backend commands above now run from `worker/` in this repository. What changed with the move, and what the owner has to do, is in the next subsection.

### Cloudflare backend in this repository (2026-11-11)

*Update, evening of 2026-11-11:* Cloudflare is connected to this repository now. The next subsection, “Cloudflare connected to this repository”, has the present state. The paragraphs below describe the day of the move, and their step list was written before anyone had looked at the dashboard.

**What is where.** Code: `worker/`. Running: on the owner's Cloudflare account — the Worker named `nchat-friends` (its address is `PUBLIC_API_URL` in `worker/wrangler.toml`; the Android build gets its address from the Actions variable `NCHAT_API_BASE`, which an agent cannot read — that it is this Worker's address is the owner's word, given on 2026-11-10 and again on 2026-11-11), the D1 database `nchat-db`, the R2 bucket `nchat-media`, and the Durable Object class `RealtimeRoom`. Secrets are on Cloudflare only: `JWT_SECRET` (required), `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY`, `CF_TURN_KEY_ID`, `CF_TURN_KEY_API_TOKEN` (optional).

**What was moved, and what was not.** From `cybereagle472/nchat-friends` at `616a9e69407b072de29f640f35ea05c6f48b9768`: the 30 code and configuration files of `worker/`, byte for byte (their git blob ids are the same in both repositories; source tree `50f17653cc5af42769fa7c332c12de7aad451e04`), and the MIT `LICENSE`, as `worker/LICENSE`. Not moved: `worker/README.md`, `worker/SETUP_GUIDE.md` and `worker/DASHBOARD_SETUP_GUIDE.md` — they describe the other repository, are stale in places, and one of them prints a ready-made `JWT_SECRET` (§24 #14); what still holds is in this section and in Appendix A.10. Also not moved: the web client, the Capacitor wrapper and the root `wrangler.toml`, which belongs to the web client.

**The move changed nothing that runs.** Cloudflare builds from the Git repository it is connected to, and that is still `nchat-friends`. Two build projects are connected there (names from the GitHub checks): `nchat-friends`, the backend, and `nchat-friends-deploy`, the web client.

**No Cloudflare build has succeeded since 2026-11-03.** GitHub records the result of every Cloudflare build as a check on its commit. On `nchat-friends` `main` both projects were green up to `7916475` (2026-11-03 05:03 UTC) and failed on each of the 23 commits from `78af299` (05:09 UTC) to the head, `616a9e6`. Nobody who has worked on this file has seen why: the build logs are in the Cloudflare dashboard only. Two things are known and neither is known to be the cause. The old repository's notes say that the dashboard once had wrong commands — for the backend a build command `npm run build`, which `worker/package.json` does not have — and that this was corrected; the checks after that note still fail. And the locked Wrangler, 3.114.17, reports itself out of date.

**So the live backend is most likely the build of `7916475`,** unless the owner has deployed by hand since. Between `7916475` and `616a9e6`, `worker/` changed in one commit: `9011222` adds `GET /users/search` (60 lines in `routes/users.ts`). The Android app uses that route for the Find tab (`network/NChatApi.kt`). On a backend built from `7916475` the request falls through to `GET /users/:id` and is answered 404 “Not found” — read from the source at that commit, not observed on the live backend. The owner can see which it is: in the app, Settings ▸ Sync check, row “Search (Find)”.

**The owner's steps to make Cloudflare build the backend from this repository.** Written from the old repository's notes and from general knowledge of the dashboard, not from a live session; a label may read a little differently.

1. GitHub → Settings → Applications → Installed GitHub Apps → “Cloudflare Workers and Pages” → Configure → give it access to `NChat-kotlin`.
2. Cloudflare dashboard → Workers & Pages → the Worker `nchat-friends` → Settings → Build. Disconnect `nchat-friends`; connect `cybereagle472/NChat-kotlin`.
3. Set: production branch `main`; root directory `worker`; build command empty; deploy command `npx wrangler deploy`.
4. If “Build watch paths” is offered, include only `worker/*`. Without it every commit to `main`, an app-only one too, deploys the backend again.
5. A build starts with the next push to `main` that it watches. “Retry deployment” on an old entry builds that old commit from the old repository again; it does not test the new connection.
6. If the build fails, open it in the dashboard and copy the whole log into the chat. That log is the one thing no agent has seen.
7. After a green build: `<address>/health` answers `{"ok":true}`; then, in the app, sign in, send a message and a photo, and run Settings ▸ Sync check.

Leave the other project, `nchat-friends-deploy`, as it is: it builds the web client, which is not in this repository.

**What the first green build changes for users.** If the live backend is the build of `7916475`: one thing, username search in the Find tab starts to work. No database change comes with it.

**Going back.** A Worker keeps its earlier versions: Cloudflare dashboard → the Worker → Deployments → roll back to the one before. Connecting the build to `nchat-friends` again is steps 2–3 in reverse. Removing `worker/` from this repository changes nothing that runs, unless Cloudflare has been connected to it (§34 item 10).

**The secret that signs every sign-in (`JWT_SECRET`) — a question only the owner can answer.** The dashboard guide in `nchat-friends` offered a ready-made value for it (“use this ready-made random secret (or generate your own)”), and that guide is public. `worker/src/middleware/auth.ts` accepts any token signed with the secret and takes the user's id from the token; it looks nothing up. If the live secret is that published value, anyone can act as any user. The fix needs no code: Cloudflare dashboard → the Worker → Settings → Variables and Secrets → `JWT_SECRET` → replace it with a new, long random value that is written down nowhere public → save. Every user is then signed out once and signs in again; nothing else changes. Put to the owner on 2026-11-11; record the answer here. This file never repeats a secret value.

**Database.** The schema is five plain SQL files, `worker/migrations/0001`–`0005`. There is no migration runner and no table that says what has been applied; `package.json` has scripts for the first two (§25). A new migration is applied by the owner — from `worker/`: `npx wrangler d1 execute nchat-db --remote --file=./migrations/<file>.sql`, or the same SQL pasted into the D1 console — and the code has to work both before and after it.

**What an agent may run** (no Cloudflare account is needed and nothing is deployed), from `worker/`: `npm ci`; `npm run typecheck`; `npx wrangler deploy --dry-run --outdir <dir>`, which bundles and stops. All three were run on 2026-11-11 (§36). `npx wrangler dev` with a local database was not tried.

### Cloudflare connected to this repository (2026-11-11, evening)

**State.** On the evening of 2026-11-11 the owner connected the Worker's build to this repository, working in the Cloudflare dashboard on a phone, step by step in the chat. No agent has seen the dashboard: every setting below is the owner's report. What an agent saw is under “Seen from outside”.

| Setting (Worker `nchat-friends` → Settings → Builds) | As the owner reported it on 2026-11-11 |
|---|---|
| Git repository | `cybereagle472/NChat-kotlin` |
| Git branch (production) | `main` |
| Root directory | `worker` |
| Build command | empty |
| Deploy command | `npx wrangler deploy` |
| Build watch paths | Include `worker/*`; Exclude empty |
| Builds for other branches (“Enable Preview Builds”) | asked to be off; the owner reported the steps as done, and this one was not confirmed by itself. A push to the work branch that changed `worker/README.md` got no Cloudflare check (§36) |
| API token | not asked. A build token was selected while the build was connected to `nchat-friends`; whether the same one is selected now is not known |

Before that evening the build was connected to `nchat-friends`, and the dashboard showed `main` as its production branch. The other earlier values were not written down.

The Worker's secrets and variables, as the owner reported them: `JWT_SECRET`, `CF_TURN_KEY_ID`, `CF_TURN_KEY_API_TOKEN` (secrets) and `PUBLIC_API_URL` (a plain variable). The GitHub app “Cloudflare Workers and Pages” has access to `nchat-friends` and to `NChat-kotlin` (owner's report). The second build project, `nchat-friends-deploy`, is the old web client; it was left alone and stays with the old repository. `worker/README.md` lists the same build settings.

**What the steps in the subsection above did not have.** Those steps were written without a look at the dashboard. The steps of that evening were written from Cloudflare's documentation, read the same day; the dashboard itself no agent has seen. Added by them: the watch paths have two fields — include `worker/*`, leave Exclude empty; there is a switch for building other branches (“Enable Preview Builds”, under “Branch control”), which has to be off, or every push to a work branch that changes `worker/` starts a build; and to change the repository, builds are disabled first and then connected again. The place of the secrets is written “Variables and Secrets” in the subsection above and was written “Runtime variables and secrets” in that evening's steps; which of the two the dashboard shows, nobody wrote down.

**A guess that was wrong.** Before the owner had reported what the dashboard showed, the agent said in the chat that builds had most likely stopped on 2026-11-03 because the production branch was a work branch (the old guides name `arena/940244a7-nchat-friends`). The dashboard showed `main`. Why every build from `nchat-friends` failed after 2026-11-03 is still unknown.

**The old failures were never read.** Asked for the log of the last failed build, the owner answered “there is no failed deployment i see”. The Deployments list shows what went live; by Cloudflare's documentation, failed builds are in another list, at the bottom of the Deployments tab under “View build history”. The owner was not sent there a second time. The newest entry in Deployments now comes from that day's changes in the dashboard, so its date no longer tells which code is running. From now on a failed build is a red check on the commit in this repository, and its “Details” link opens the build for the owner.

**The first build from this repository.** Connecting started none: at 16:54 UTC the head of `main`, `420fa1b`, carried the GitHub Actions check and no Cloudflare check. Cloudflare builds when a watched file changes on `main`, so `worker/README.md` was added for that and for nothing else — pull request #91, no code. **Result:** PR #91 merged as `c2b3e7c53a432dc3d910db840afb2abe009d2236`; `Workers Builds: nchat-friends` succeeded at 2026-11-11 17:47:07 UTC. Verified via GitHub check runs; this is the first successful build from this repository. Historical commands to read it:

```
gh pr view 91 --json state,mergedAt,mergeCommit
gh api repos/cybereagle472/NChat-kotlin/commits/<merge commit>/check-runs \
  --jq '.check_runs[] | [.name, .app.slug, .status, .conclusion] | @tsv'
```

Cloudflare's checks come from the app `cloudflare-workers-and-pages`. In the old repository the backend's check was named `Workers Builds: nchat-friends`; a second one, `Workers Builds: nchat-friends-deploy`, belongs to the old web client and is not expected here.

- A check `Workers Builds: nchat-friends` with `success`: the backend was deployed from this repository. If the live backend was the build of `7916475` (the subsection above), one thing changes for users — username search in the Find tab starts to work. The database is not touched.
- The same check with `failure`: nothing changed for users. Ask the owner to open the check's “Details” link and copy the log into the chat. Fixing the build comes before any other work.
- No Cloudflare check at all: Cloudflare did not build. Ask the owner to report the build settings again.

Whichever it is, write it here, in §36 and in §0 rule 6.

**Seen from outside.** `curl` in the sandbox cannot reach the backend (the network allowlist). The page-fetch tool can: `GET /` answers `{"ok":true,"service":"nchat-api"}` and `GET /health` answers `{"ok":true}`. Two traps. Fetching the same address a second time, seven minutes later, gave the earlier answer although the state had changed in between; a fetch with a new query string, minutes after that, showed the change. Whether the tool had kept its first answer or Cloudflare needed those minutes was not settled — put a new query string on every probe (`/?check=<something new>`), and the doubt does not arise. And both answers are constants: they show that the backend is up, not which version it is (§24 #37).

**The rename of 2026-11-11.** During the setup the owner renamed the Worker in the dashboard from `nchat-friends` to `nchat-kotlin`. No step had asked for it. The agent had written that the name stays; it had not written what a rename does. This is what was seen:

- The address changed with the name. At about 16:30 UTC `https://nchat-kotlin.usa66486.workers.dev/health` answered as the backend, and `https://nchat-friends.usa66486.workers.dev/health` was not found. When the rename was made was not written down.
- The installed app had nothing to reach. Its address is fixed when the app is built (`BuildConfig.NCHAT_API_BASE`; `data/ServiceLocator.kt`), and no setting changes it. That the built-in address is the old one is the owner's word (the subsection above); what the app showed in those minutes was not reported.
- The owner set the name back. A few minutes after 16:37 UTC `https://nchat-friends.usa66486.workers.dev/` answered `{"ok":true,"service":"nchat-api"}` again, and the `nchat-kotlin` address showed Cloudflare's page “There is nothing here yet”. At 16:54 UTC the old address answered the same again.
- The owner checked `PUBLIC_API_URL` afterwards and reported the right address. It matters: a file uploaded while that variable pointed at another name would be stored with an address that stops existing when the name goes back.
- The owner then sent a message and a photo from the app and reported that it worked.
- Nothing is known to be lost. The database and the bucket do not hang on the Worker's name, and the secrets came through: the app worked afterwards, which it cannot without `JWT_SECRET`. The app also keeps its session through such an outage: only a 401 or 403 from `/auth/refresh` clears it (`network/ApiClient.kt`), and an address with no Worker behind it gives neither.

Why the name cannot simply change:

1. *The app.* Every installed copy has the address built in. Another name needs a new release, and each phone is cut off until it has installed it. The updater itself would still work: it reads `version.json` from GitHub, not from the backend (`core/update/AutoUpdater.kt`).
2. *Stored media.* An upload is answered with a full address, `PUBLIC_API_URL` + `/media/file/<key>` (`worker/src/routes/media.ts`). The app stores that address and sends it back (`data/repository/RemoteChatRepository.kt`, `RemoteProfileRepository.kt`, `StatusRepository.kt`), and the backend saves what it is given (§24 #35 lists the columns). Every photo, voice note, video, document and profile picture sent so far is stored with `https://nchat-friends.usa66486.workers.dev` in front.
3. *`worker/wrangler.toml`.* Its `name` has to be the Worker's name — Cloudflare's documentation says the build fails otherwise; one public report says the build replaces the name instead; neither was tried — and `PUBLIC_API_URL` has to be the address that works.

If the owner asks for another name again, say all of this first. A way that cuts nobody off exists on paper and was not tried: keep a small second Worker under the old name that passes every request on to the renamed one, release an app with the new address, and rewrite the stored addresses or stop storing the host. A custom domain is the better long-term answer and is the same work. The owner was told that a slower way exists and did not ask for it.

**`JWT_SECRET`, state on 2026-11-11.** Update from the owner: the secret was replaced on 2026-11-11, and the app then asked for sign-in again, so the new secret is live. The following describes the earlier state.

 The question of the subsection above went unanswered several times that day and was then misunderstood twice (“Jwt is already set upped what's wrong with it ?”). What worked is in Appendix C. The owner's answer: “I think it was copied from claude code or maybe from cloudflare … I'm not sure”. Either way the value was copied from somewhere, and the one place known to have offered a value is the public guide. **It is treated as public.**

The owner was advised to replace it and has the steps, as they were written in the chat: the Worker → Settings → “Runtime variables and secrets” → edit `JWT_SECRET` → a new value of 40 or more random characters → type Secret → save; tell nobody the value, the agent included. **Whether it has been done is not known. Ask.**

What replacing it costs — looked up in the code only after the advice had been given, which was the wrong order:

- Every access token and every refresh token stops verifying (both are signed with it; `worker/src/routes/auth.ts`), so every app is sent to its sign-in screen. No message, account or file is touched.
- Nobody can change or reset a password (§24 #36). A user who has forgotten the password cannot come back alone.
- The agent first offered to add “change password” to the app before the replacement. **Do not build it that way.** A route that sets a new password for whoever holds a valid token, without the old password, lets anyone who can forge a token take an account over for good — and while the secret is public, that is anyone. A route that asks for the old password does not help the user who forgot it.
- The safe order: replace the secret first. If a user is then locked out, the owner sets that one account's password by hand. `users.password_hash` is `100000:<salt, hex>:<hash, hex>` — PBKDF2 with SHA-256, 16 bytes of salt, 32 bytes out (`worker/src/lib/password.ts`). An agent can compute such a line for a temporary password with Node's Web Crypto, and the owner runs `UPDATE users SET password_hash = '<line>' WHERE email = '<address, lower case>';` in the D1 console. Not tried. The temporary password passes through the chat, and the user cannot replace it until “change password, old password required” exists — which is why that belongs right after.

### Update signing migration (historical `UPDATE_SETUP.md`)

Create a private permanent keystore with `keytool`, back it up, add `SIGNING_KEY_BASE64`, `KEY_STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` as GitHub Actions secrets, and update the workflow to consume them. Android cannot update the existing demo-signed installation with a differently signed APK; plan migration and warn users that uninstalling may remove local-only data. Keep `versionCode` and `version.json` aligned, pin the new certificate fingerprint, use exact versioned release asset URLs, and only add independent HTTPS mirrors in `apkUrls` after provision/verification.

---

## 28. Automated testing procedures

| Suite | Command / workflow | Current evidence |
|---|---|---|
| APK verification Python tests | `python3 -m unittest discover -s .github/scripts -p 'test_*.py' -v` | 7 tests, all OK in this session |
| Android JVM unit tests | `gradle :app:testDebugUnitTest` in CI | Green on `d87b703` via run `42584666249`; 21 test files tracked, cannot run locally (no Java/Gradle) *Update 2026-11-10 (second Phase 1 turn):* 67 `@Test` in 22 files on the branch; red by design on `6bc65dc` (run `42802241927`: 58 tests, 1 failed), green on `5091dbb`, `8a506c8`, `6eee8c6`, `2b30f1d` (runs `42802654826`, `42803934030`, `42805221994`, `42805578589`). |
| Android release build/signature | `gradle :app:assembleRelease` + apksigner/aapt/Python verification in CI | Green on `d87b703`; pinned fingerprint checked |
| Rust build/clippy/test | `cargo build --all-targets`, `cargo clippy --all-targets`, `cargo test` with zero-test guard | 18 tokio integration tests + unit tests defined; last green run `42491305703` on prior SHA; no local cargo *Update 2026-11-10:* Phase 1 branch — 63 tokio integration tests (`api` 9, `authz` 45, `groups_status_calls` 4, `media` 5) + 16 unit tests, green on `a1d2398` (run `42794684951`). `main` at `a867fdd` is green with the earlier 18 (run `42779970114`). *Update 2026-11-10 (second turn):* 69 tokio integration tests (adds `auth_hardening.rs`, 6) and 20 unit tests by source count; red by design on `6eee8c6` (run `42805222571`: `auth_hardening` 4 passed, 2 failed), green on `2b30f1d` (run `42805578387`). *Update 2026-11-10 (third turn):* 94 tokio integration tests (adds `phase1_remainder.rs`, 25) and 26 unit tests by source count; red by design on `6335e5d` (run `42854637982`: `phase1_remainder` 2 passed, 22 failed) and on `899879f` (run `42902301878`: 2 passed, 23 failed), with every earlier test file passing in both; green on `e0f3b5a` (run `42903011159`), on `bef2644` (run `42903567155`) and for pull request #89 (run `42904397920`). |
| Worker typecheck | `cd worker && npm ci && npm run typecheck` | Exit 0 in fresh backend clone, this session. *2026-11-11:* exit 0 in `worker/` of this repository (TypeScript 5.9.3, Node 22.22.3); `npx wrangler deploy --dry-run --outdir <dir>` exit 0, 169.88 KiB, bindings `DB`, `MEDIA`, `REALTIME` (Wrangler 3.114.17). Both run locally; `worker/` has no CI *2026-11-11, evening:* run again before the first deployment from here — the same results |
| Web frontend | `npm ci && npm run type-check && npm run build` | Exit 0; 1649 modules; Vite built in 3.14 s, this session |
| Web lint | `npm run lint` | Known broken because ESLint is not installed; do not treat as a green gate |
| Cloudflare deployment | Workers Builds check-runs | Both frontend/backend builds failed on `616a9e6`; needs dashboard logs. *2026-11-11:* failed on all 23 commits from `78af299` to `616a9e6`, green on the 17 before that which were looked at, the newest of them `7916475` *2026-11-11, evening:* the build is connected to this repository. The check to read is `Workers Builds: nchat-friends` on a commit of `main` that changes `worker/**`; none had been seen when this was written (§27) |

Missing suites: API authorization matrix, migration against a DB copy, WebSocket room authorization, Android instrumented/Compose UI tests, E2E journeys, network interruption, load/performance, security regression, backup restore, and multi-device tests. *Update 2026-11-10:* for the Rust backend an API authorization suite now exists (`server/tests/authz.rs`, Phase 1 branch), and the WebSocket room rule is covered by `api.rs::websocket_restricts_rooms_and_rejects_refresh_credentials`. The Worker has neither. *Update 2026-11-10 (third turn):* the Rust backend also has tests for its limits, CORS, the admin role, input sizes and media reuse (`server/tests/phase1_remainder.rs`). Everything else in this list is still missing. *Update 2026-11-11:* the suites the app's users need are the ones for `worker/`, and none exists: no test of any kind runs against the Cloudflare backend. That is step 1 of the next task (§33).

---

## 29. Manual testing procedures

The eight required end-to-end scenarios are **not executed** and must be run on staging/two devices before any feature can be `COMPLETED`:

1. **New user:** register → verify (currently no OTP) → create profile → find user → send/accept friend request → start conversation → send/receive message.
2. **Existing user:** open app → restore session → load cached and server conversations → receive notification → open conversation → read → reply.
3. **Offline user:** open conversation → disable internet → send → kill app → reopen → restore internet → verify one delivery, no duplicates.
4. **Group user:** create group → invite → accept → send messages → upload media → promote admin → remove member → leave.
5. **Calling:** start call → receive → accept → exchange actual audio/video → mute/camera → end → verify history.
6. **Logout/re-login:** logout → revoke session → reject old token → login → restore state/counters/contacts/groups/pending messages → register notification device → verify old-session policy.
7. **Security:** attempt unauthorized media access, room subscription, group access, member list, reaction, status viewing, and viewer-list access; every unauthorized operation must be rejected.
8. **Multi-device:** login on two devices → send from each → synchronize → read on one → verify status on the other.

Backend `TESTING_CHECKLIST.md` additionally requires login/session sanity, group create/mute/add/promote/remove/rename/leave/delete, privacy last-seen/photo/about/read-receipts/online/blocked-user checks, voice/video call ring/decline/miss/mute/camera/speaker/history/background behavior, and profile preview from chat/media viewer/Discover/requests/group/history with correct relationship actions. Report checklist item, expected vs actual, device/account count, and privacy settings on failure.

---

## 30. Performance and scalability considerations

**No measured load-test evidence exists.** Do not claim capacity figures. Historical latency budget in `ARCHITECTURE.md` (30 µs handler, 90 µs history, 25 µs fan-out, 15 ms cold start) was an early Rust design estimate, not a current benchmark.

Known architectural risks to measure:

- Cloudflare `Promise.all` insert+broadcast trades consistency for latency.
- Durable Object `RealtimeRoom` holds sockets in memory, relays arbitrary client text, and does not use WebSocket Hibernation; no heartbeat/backpressure policy.
- Rust `Hub` is process-local with a 256-message queue; multiple instances need Redis/NATS or equivalent.
- Group call mesh is O(n²) peer connections; no SFU; Android `GroupCallSession` explicitly avoids group video.
- D1/Rust queries use dynamic `IN (...)` placeholders for privacy/presence; bound result sets and add indexes for actual query patterns.
- Web production bundle main chunk is ~435.5 kB JS (116.98 kB gzip) in this session’s build; CSS ~103.49 kB.
- Android uses JSON file caches and a 128 MB Coil disk cache; `MessageStore` bounds 300 messages/chat; no database indexes or Flow queries.
- Absent metrics: API/DB p50/p95, WS stability under concurrency, message throughput, media upload/download throughput, Android frame time/startup/memory/battery, notification latency, call quality.

Measure first in a safe staging environment; increase concurrency gradually; document actual results and bottlenecks.

---

## 31. Architecture decision records

| ADR | Decision | Rationale / status |
|---|---|---|
| 001 | Preserve the existing Kotlin/Compose project and package `com.nchat.app`; no template replacement | Primary directive; identity/history preserved |
| 002 | Keep two backends wire-compatible but separate: Cloudflare Worker is reference, Rust is port; TypeScript contract wins on drift | Avoids assuming one runtime fixes the other; current divergence documented. **Note 2026-11-10 (security exception):** where Rust refuses a request the Worker accepts (§8, §19.1, §19.3), the Rust behaviour is the target and the Worker is the one to change — the roadmap already says “mirror Rust” (§33 item 2). Never loosen Rust to restore parity. **Note 2026-11-11:** ADR 027 — the Rust backend is out of use; its tests describe the target, and the target is built in `worker/` |
| 003 | Backend address is build-time `BuildConfig.NCHAT_API_BASE`; no runtime server switcher | Prevents device redirection and URL sprawl; empty shows MissingServerScreen |
| 004 | snake_case JSON, existing wrappers/status codes, and `client_message_id` idempotency are contract | Historical `ARCHITECTURE.md` camelCase claim is stale; current source uses snake_case with legacy camelCase DTO fields |
| 005 | Server database is source of truth; local JSON caches/outbox are fast copies | Offline startup without fabricated data; server owns ordering/unread |
| 006 | No FCM; `BackgroundSyncService` holds the existing socket | Chosen to avoid Google dependency; cost is visible foreground notification and battery sensitivity; not push parity |
| 007 | Rust media private by default; Cloudflare migration pending | Self-hosted server must check conversation membership; R2 public read remains high-risk |
| 008 | WebRTC 1:1 P2P + TURN; group calls mesh, no SFU yet | Suitable for small calls only; SFU evaluation required before scale claims |
| 009 | No E2EE until a protocol/key-lifecycle project | TLS/JWT/Keystore are not E2EE; server stores plaintext |
| 010 | PBKDF2 100k retained for Worker/Rust byte compatibility | OWASP now recommends 600k for PBKDF2-HMAC-SHA256; migration debt recorded **Note 2026-11-10:** Rust can now write a higher count and upgrade to it (`NCHAT_PBKDF2_ITERATIONS`); the default stays 100k for compatibility — see §27. |
| 011 | Static Compose backgrounds, no tab cross-fade, no per-row entry animations/shadows | Root cause of historical tab-switch jank; preserve for low-end devices |
| 012 | Public demo signing key retained for update compatibility | Any rotation breaks existing installs; requires explicit migration plan |
| 013 | CI is source of truth when local Gradle/cargo unavailable | Never claim local compile success; stale `.ci/last-failure.log` is not status |
| 014 | One central `agent.md`; no conflicting status docs | Enables handover across agents/models; this file supersedes nine docs |
| 015 | Device-local drafts/stars/pins/archive/wallpaper are intentional | Worker has no wire fields; must not be presented as account-synced |
| 016 | Updates stay optional: the update page keeps “Not now”; nothing is forced (owner, 2026-11-10) | The page asks again at the next start and, from 1.0.75, at most every six hours when the app returns to the foreground. A forced update would need a new manifest field and the owner's decision |
| 017 | The Phase 1 branch is merged only when all of Phase 1 is finished (owner, 2026-11-10) | Keeps `main` and the released app as they are until then. Cost: the updater repair (1.0.75) and the Rust fixes wait with it, and the branch must be checked against `main` before merging (§27, Android rule 13). **Superseded 2026-11-10 (third turn)** by ADR 019 |
| 018 | Sign-in attempts are limited per account as well as per address (Rust, 2026-11-10) | The address is client-written unless a trusted proxy sets it; a per-account budget cannot be reset by the client. Accepted cost: a targeted, temporary sign-in lockout for new devices |
| 019 | Phase 1 is finished in this repository alone and then merged; the Worker repository `nchat-friends` is outside this work (owner, 2026-11-10, third turn; replaces ADR 017) | The published app talks to the Worker, so the Rust fixes do not reach its users; the merge releases Android 1.0.75 and deploys no server. The sequence and cursor of §33 item 6 move to Phase 3. Cost: the Worker's Phase 1 gaps (§19.1, §19.3, §19.4) stay open until the owner asks for them. **Changed 2026-11-11** by ADR 026: the Worker's code is in this repository now, the owner has asked, and Phase 1 on it is done here |
| 020 | Other users' e-mail addresses and admin flags are not sent (owner, 2026-11-10; Rust) | People find each other by name and username; an account still reads its own address. Deliberate drift from the Worker (ADR 002 note) |
| 021 | The address a limit counts against is the connection's peer; a forwarding header is believed only for a stated number of proxies (`NCHAT_TRUSTED_PROXIES`, default 0) (Rust, 2026-11-10) | A header is written by the sender. Believing it whenever the peer looks private was rejected: in a rootless container every client looks private, and the limit could be stepped around without anyone noticing. With 0 behind a proxy the failure is loud instead — everyone shares one budget and the log says why |
| 022 | The administrator is a stored role (`users.is_admin`); `NCHAT_ADMIN_EMAIL` only assigns it, once, at start-up (Rust, 2026-11-10) | E-mail addresses are not verified, so an address must not grant anything to whoever registers it later. Cost: the admin's account has to exist before the restart that names it |
| 023 | Media access is the union over every place that mentions a file, under its exact key; and a media address is stored only if its sender can already open the file (Rust, 2026-11-10) | The two belong together: the union alone would have made mentioning a file a way to open it. Cost: an `instr` search on every store and read; references stored earlier are trusted |
| 024 | CORS is closed unless origins are listed in `NCHAT_CORS_ORIGINS` (Rust, 2026-11-10) | The Android client is not a browser and needs no permission. A web client on another origin has to be listed; `*` gives the former behaviour |
| 025 | A stored file keeps its declared type only if it is a picture, sound or video; everything else is sent as a download (Rust, 2026-11-10) | A file's type is its uploader's claim. Putting a sandboxing policy on every media answer was rejected: it could stop a picture or video opened directly from a share link |
| 026 | All work happens in `NChat-kotlin`, and the code of the Cloudflare backend lives here, in `worker/` (owner, 2026-11-11) | The owner works in one repository, and a fix has to land in the backend the app uses. While that code was elsewhere, three turns of security work went into the Rust backend, which nobody uses. Cost: the owner has to connect Cloudflare to this repository before anything deploys from here (§27); the web client stays behind in `nchat-friends` |
| 027 | The Cloudflare Worker is the backend. The Rust backend in `server/` gets no further work unless the owner asks for it (2026-11-11; proposed by the agent in the message that proposed the move, which the owner then ordered — the owner has not spoken about `server/` by itself) | One backend in use, one place for a fix. Cost: `server/` falls behind `worker/`. Its tests stay, as a description of the behaviour wanted |
| 028 | The move is a plain copy with the source commit recorded, not an import of the other repository's history (2026-11-11) | Easy to check (equal blob ids) and to undo (one revert). The history of those files can be read in `nchat-friends` up to `616a9e6` |
| 029 | The three guides in `worker/` are not carried over (2026-11-11) | This file is the one document of this repository. The guides describe the other repository, are stale in places, and one prints a ready-made secret |
| 030 | The Worker keeps the name `nchat-friends` (owner, 2026-11-11 — by setting it back after a rename) | The name is the address: it is built into every installed app and stored in front of every media file (§27). While the Worker carried the other name, the old address did not answer. Cost: the name of a repository that is no longer used stays in the dashboard and in the address. Another name needs a new app release, something that still answers under the old address, and a rewrite of stored addresses |
| 031 | Cloudflare's own build deploys the backend on every merge to `main` that changes `worker/**`; other branches are not to be built (the owner's dashboard settings, 2026-11-11, as reported) | One setup step for the owner, none per change, and no Cloudflare token in GitHub. Cost: until `worker/` has tests in CI, nothing stands between a merge and every user (§24 #38), and an agent sees the result of a build but never its log |
| 032 | `worker/` has one short `README.md`, written here (2026-11-11) | The rules that must never be broken — the name, `PUBLIC_API_URL`, where secrets live — belong next to `wrangler.toml`, where a person opening the folder reads them. It is a summary and points here; this file stays the memory (ADR 029 was about the old guides, not about having a README) |

---

## 32. Recent changes and commits

### `NChat-kotlin` `main` (most recent first)

| SHA | Date UTC | Subject |
|---|---|---|
| `45d793a8219f` | 2026-11-11 13:29:07 | Merge PR #89 — the Phase 1 branch: Rust backend security work, updater repair, Android 1.0.75 (row added 2026-11-11) |
| `ec0f86cd2899` | 2026-11-10 08:09:29 | Merge PR #88 — `agent.md` update only (row added 2026-11-10) |
| `a867fdd88174` | 2026-11-10 08:05:44 | Merge PR #87 — Add Phase 0 agent.md to main |
| `d87b70302fba` | 2026-11-09 08:15:46 | Merge PR #86 — Add system downloader fallback for APK updates |
| `bc36307321ae` | 2026-11-09 08:11:38 | Add system downloader fallback for APK updates |
| `429164eead3f` | 2026-11-09 07:57:15 | Merge PR #85 |
| `fb1e5211f509` | 2026-11-09 07:53:09 | Prepare 1.0.73 in-app update test |
| `868e10cddc5c` | 2026-11-08 15:08:42 | Merge PR #84 |
| `9c27d63a5436` | 2026-11-08 15:03:43 | Harden APK update signing and downloads |
| `b6e5721f43e6` | 2026-11-08 14:44:44 | Merge PR #83 |
| `37ecd28beb0d` | 2026-11-08 14:40:23 | Fix Android compile errors in account-scoped state |
| `82f72cdf45fa` | 2026-11-08 14:39:26 | ci: capture build failure log [skip ci] |
| `bd3530094af6` | 2026-11-08 14:37:59 | Fix onboarding and chat relationship flows |
| `c66c4a864f6c` | 2026-11-08 10:46:24 | Merge PR #82 |
| `82526f293392` | 2026-11-08 10:39:53 | Test default and selected profile avatar handling |
| `9c263c2fc651` | 2026-11-08 10:35:25 | Improve profile setup and conversation previews |
| `1668cfa74f8e` | 2026-11-08 10:25:22 | Verify release signing certificate compatibility (#81) |
| `b70e4174b35a` | 2026-11-08 09:50:25 | Merge PR #80 |

Additional version-marker commit: `d1be4f5d16` “Release NChat 1.0.69” (2026-11-08 07:58:01). Current `version.json` is 1.0.74; release notes describe the Android system-download fallback for direct-transfer update timeouts. *2026-11-10, third turn:* pull request #89 brings the Phase 1 branch — the three tables below — to `main`. Its merge commit is missing from the table above because this file was committed before the merge: `gh pr view 89 --json mergeCommit`.

### `NChat-kotlin` branch `arena/56647832-nchat-kotlin` — Phase 1, Rust; not merged (most recent first)

| SHA | Date UTC | Subject |
|---|---|---|
| `a1d23985852a` | 2026-11-10 09:54:54 | ci: drop the backend failure log now that the signal fix is in |
| `feb3600b1ad0` | 2026-11-10 09:53:01 | fix(server): call signals cannot relabel themselves under any spelling |
| `88c84137271f` | 2026-11-10 09:54:32 | ci: backend failure log [skip ci] |
| `17c4c7fe79fc` | 2026-11-10 09:52:52 | test(server): signal envelope under every spelling a client reads |
| `a5cd7512419d` | 2026-11-10 09:40:17 | test(server): only the author can delete a status |
| `ccd83fe601f0` | 2026-11-10 09:32:39 | chore(ci): remove the backend failure log of the tests-only commit |
| `d247d398e004` | 2026-11-10 09:32:22 | fix(server): unfriending announces only a removal that happened |
| `b647f5a240b4` | 2026-11-10 09:32:22 | fix(server): enforce the status audience everywhere a status can be seen |
| `84ceec587a7a` | 2026-11-10 09:32:22 | fix(server): call signalling cannot forge events or leave the call |
| `0ec858c5fa03` | 2026-11-10 09:32:22 | fix(server): group routes act only for members, and stop exposing member e-mails |
| `2d809769e52f` | 2026-11-10 09:26:00 | ci: backend failure log [skip ci] |
| `22371ff4c147` | 2026-11-10 09:24:06 | test(server): authorization regression suite (agent.md §33, Phase 1) |

Dates are author dates. The two `ci: backend failure log [skip ci]` commits were made by the workflow on the two red-by-design runs; each log was removed again by the commit that follows the fix. Commits after `a1d23985852a` on this branch change only `agent.md`.

### `NChat-kotlin` branch `arena/56647832-nchat-kotlin` — second Phase 1 turn: updater repair, sign-in; not merged (most recent first)

| SHA | Date UTC | Subject |
|---|---|---|
| `2b30f1d9f0da` | 2026-11-10 11:12:33 | ci: remove the backend failure log of the expected red run |
| `dd4b49758093` | 2026-11-10 11:12:33 | fix(server): a per-account sign-in budget, and weaker password hashes are upgraded |
| `5f0b2d95b8b4` | 2026-11-10 11:10:43 | ci: backend failure log [skip ci] |
| `6eee8c692c54` | 2026-11-10 11:10:00 | test(server): sign-in guesses and weak stored password hashes |
| `8a506c863d8b` | 2026-11-10 11:00:51 | release: NChat 1.0.75 (versionCode 83), in-app update repair |
| `4b3f2a167ad8` | 2026-11-10 11:00:51 | fix(update): look again on return, continue after the install permission, say what failed |
| `5091dbb83c3e` | 2026-11-10 10:51:25 | ci: put the stale Android failure log back to main's copy |
| `c5eed2642216` | 2026-11-10 10:51:25 | fix(update): read the signer of a downloaded APK on Android 9, 10 and early 13 |
| `be9759610f0b` | 2026-11-10 10:50:23 | ci: capture build failure log [skip ci] |
| `6bc65dc113ea` | 2026-11-10 10:48:25 | test(update): the updater must read an APK file's signer on every Android release |

Below these is `e2709bd` (“docs(agent.md): record the Rust half of Phase 1”). The two `[skip ci]` commits were made by the workflows on the two red-by-design runs. `.ci/last-failure.log` exists on `main` as a stale copy, so it was put back to `main`'s content rather than deleted; `server/.ci/last-failure.log` does not exist on `main` and was deleted. “release:” in `8a506c863d8b` is a version bump on a branch — nothing was published. Commits after `2b30f1d9f0da` change only `agent.md`.

### `NChat-kotlin` branch `arena/56647832-nchat-kotlin` — third Phase 1 turn: the rest of item 7, e-mail addresses, shared media (most recent first)

| SHA | Date UTC | Subject |
|---|---|---|
| `bef2644eaaab` | 2026-11-10 21:17:20 | ci: remove the backend failure log of the expected red runs |
| `e0f3b5afbcb6` | 2026-11-10 21:13:57 | server: budgets, sizes and media checks in the handlers; hide e-mail addresses |
| `b15a73c795e4` | 2026-11-10 21:13:57 | server: connection addresses, budgets, CORS and the admin role |
| `839542f6d046` | 2026-11-10 21:11:32 | ci: backend failure log [skip ci] |
| `899879f65f6a` | 2026-11-10 21:09:42 | server: test that reactions on one message are bounded (expected to fail) |
| `b349c0b766dc` | 2026-11-10 16:29:10 | ci: backend failure log [skip ci] |
| `6335e5d64cd3` | 2026-11-10 16:26:58 | server: tests for the rest of Phase 1 (expected to fail) |
| `13b2be40d002` | 2026-11-10 16:26:58 | server: settings for the rest of Phase 1 (no behaviour change) |

Below these is `76c9e40`, the `agent.md` commit of the second turn. `13b2be4` adds the fields and builder methods that the tests name, with the old behaviour as their default, so that the tests-only commit `6335e5d` compiles and fails for the right reason. The two `[skip ci]` commits were made by the workflow on the two red-by-design runs; `bef2644` removes the log again. `b15a73c` and `e0f3b5a` were pushed together and CI built only `e0f3b5a`: the tree of `b15a73c` alone was never compiled (§34 item 9). The commit after `bef2644eaaab` changes only `agent.md`; `e0f3b5afbcb6` is the last one that changes code.

*2026-11-11:* the three tables above are on `main` since pull request #89 (`45d793a8219f`); `bfeef11d94e2` is the `agent.md` commit that followed `bef2644eaaab`.

### `NChat-kotlin` branch `arena/6151c100-nchat-kotlin` — the Cloudflare backend moves here (2026-11-11)

| SHA | Date UTC | Subject |
|---|---|---|
| `89f689da6ddc` | 2026-11-11 14:08:37 | worker: move the Cloudflare backend into this repository |

Below it is `45d793a8219f`, `main` after pull request #89. The commit after `89f689da6ddc` changes only `agent.md`. Pull request #90 carries both to `main`.

### `NChat-kotlin` branch `arena/7cfa350c-nchat-kotlin` — first deployment from this repository (2026-11-11, evening)

| SHA | Date UTC | Subject |
|---|---|---|
| `cc2bb619a748` | 2026-11-11 17:43:59 | worker: README says only what was seen |
| `7bee103d33fe` | 2026-11-11 17:29:59 | worker: describe how the Cloudflare backend is deployed from this repository |

Most recent first. Below them is `420fa1bb69ed`, `main` after pull request #90 (merged 2026-11-11 14:20:06 UTC). The commit after `cc2bb619a748` changes only `agent.md`. Pull request #91 carries both to `main`, and merging it starts the first Cloudflare build from this repository.

### `nchat-friends` `main` (most recent first)

*2026-11-11:* unchanged since `616a9e6`; `worker/` was copied from that commit, and this repository is not worked in any more (§0). What Cloudflare made of each commit is in §27.

| SHA | Date UTC | Subject |
|---|---|---|
| `616a9e69407b` | 2026-11-03 18:35:35 | Merge PR #11 — username-search verification |
| `05588eac7d9b` | 2026-11-03 18:35:13 | Record verification that the username-search work is fully merged |
| `dff24dcc49eb` | 2026-11-03 16:19:57 | Merge PR #10 |
| `901122263a56` | 2026-11-03 16:19:39 | Add real-time, full-database username search across the app |
| `20ce2db34569` | 2026-11-03 10:46:49 | Merge PR #9 |
| `af548a7def9e` | 2026-11-03 10:46:27 | Fix header dropdown rendering behind messages + responsive long-press menu |
| `02f0b727476f` | 2026-11-03 10:35:00 | Merge PR #8 |
| `63890311648e` | 2026-11-03 10:34:44 | Document glass-card + transform/opacity animation gotcha |
| `92e44a33acff` | 2026-11-03 10:33:59 | Fix real code bug: separate entrance animation from backdrop-filter |
| `381da1c8544f` | 2026-11-03 10:23:00 | Merge PR #7 |
| `41da34aa9cb2` | 2026-11-03 10:22:43 | Strengthen glassmorphism recipe + comprehensive project history |
| `4ff2bdacedaa` | 2026-11-03 09:56:30 | Merge PR #6 |

Appendix B preserves the condensed 1.0.1–1.0.68 release history and important historical engineering decisions.

---

## 33. Next recommended tasks

**Implementation roadmap and Phase 0 status:**

**Phase 0 — COMPLETED:** this audit, `agent.md`, baseline verification, competitor comparison, roadmap. No application code changed.

**Phase 1 — Critical security (next precise task; requires go-ahead):** start with an authorization regression test suite in a safe local/staging Worker + Rust environment. Then, in small commits:

1. Make Cloudflare `/media/file/*` private: bearer-token membership check or expiring signed URL, remove public immutable cache, validate MIME/size, and cover unauthorized/range/expiry cases.
2. Harden `/realtime/connect`: fail closed to personal rooms (mirror Rust) or implement membership checks for every room type; stop relaying arbitrary client frames; evaluate Durable Object Hibernation.
3. Add membership checks to `/groups/:id/members`, group reactions, and all group message action routes; redact emails.
4. Enforce status privacy on feed, `status:new`, `/status/:id/view`, `/status/:id/views`, and direct media; owner-only viewer list.
5. Add participant/friend/block checks to Worker DM send/edit/delete/reaction/read/typing; reconcile blocking policy.
6. Make message persistence durable before broadcast; add sequence/cursor and missed-event recovery.
7. Add server-side rate limits, CORS allowlist, admin role, and CSRF/XSS/SSRF/input-validation review.
8. Plan PBKDF2 iteration migration with stored-prefix compatibility and a copy-based test. Deliverable: security remediation report + passing tests.

**Phase 1 status — 2026-11-10.** The Rust half is done on branch `arena/56647832-nchat-kotlin` (not merged). “Done” means: a test failed in CI before the fix and passes after it. *Clarification added after the second turn:* “the Rust half” in that sentence means items 1–5 and the added call-signal row. Items 6 and 7 are not finished in Rust either; the table says how far each one is.

| Item | Rust backend | Cloudflare Worker |
|---|---|---|
| 1 Private media | Was already private; status media now follows the status audience (`b647f5a`). One over-restriction discovered, not fixed (§19.3 #23). *Third turn:* fixed, together with attaching by reference, second spellings of a key and served types (`e0f3b5a`; §19.5 #23, #30–#33) | NOT_STARTED |
| 2 Realtime rooms | Was already fail-closed; covered by an `api.rs` test | NOT_STARTED |
| 3 Group membership checks, e-mail redaction | Done — `0ec858c` | NOT_STARTED |
| 4 Status privacy | Done — `b647f5a` (§9 item 11) | NOT_STARTED |
| 5 DM participant/friend/block checks | Was already enforced; now covered by `authz.rs` | NOT_STARTED; blocking policy not reconciled |
| 6 Durable persistence, sequence, cursor | NOT_STARTED as work. Reviewed 2026-11-10: `messages::send` already persists before it publishes (§19.4). Sequence, cursor and missed-event recovery are a protocol change for both servers and the app; they overlap Phase 3 and need a design decision first. *Third turn:* moved to Phase 3 by the owner; nothing more is planned for it under Phase 1 | NOT_STARTED |
| 7 Rate limits, CORS allowlist, admin role, input review | IN_PROGRESS — per-account sign-in budget done (`dd4b497`, §19.4 #28); SSRF, CORS and the admin gate reviewed (§19.4). Open: the real client address behind a proxy, a per-address sign-up limit, limits beyond sign-in, the CORS allowlist, sign-in timing. *Third turn:* done in Rust — the connection's address (`NCHAT_TRUSTED_PROXIES`), a credential budget per address, send and contact budgets, the CORS allowlist, the stored admin role, sign-in timing, text sizes and clean answers to bad input (`b15a73c`, `e0f3b5a`; §19.5 #34–#43). What the review left open is listed under §19.5, “Not fixed” | NOT_STARTED — no rate limiting at all in `worker/src` (§19.4 #28) |
| 8 PBKDF2 migration plan | Done as far as it can be without real data — `dd4b497`: the upgrade mechanism, the plan in §27, and tests whose stored hashes were computed by another implementation and copied into the test database. **Not done:** a run against a copy of a real database (none is available to the agent). The default count is unchanged on purpose | NOT_STARTED — the runtime's PBKDF2 limit has to be verified first (§27) |
| Added: call-signal integrity and false announcements (§19.3 #11–#19) | Done — `0ec858c`, `84ceec5`, `d247d39`, `feb3600` | NOT_STARTED |
| Added: in-app updater repair, Android 1.0.75 (§19.4 #24–#27) | Not a server item. Android: done on the branch (`c5eed26`, `4b3f2a1`, `8a506c8`); not run on a device; not released | Not applicable |
| Added (third turn): other users' e-mail addresses hidden (§19.5 #44) | Done — `e0f3b5a` | Not changed; outside this work |

**Owner decisions, 2026-11-10 (second turn).** Given as answers to two structured questions; the owner's free-text wording was not kept, so none is quoted. (1) *Merge:* the Phase 1 branch goes to `main` only when **all** of Phase 1 is finished (answer `all_phase1_then_merge`). No pull request and no merge before that; this also keeps 1.0.75 from phones until then. (2) *Updates stay optional:* “Not now” is kept; nothing is forced. (3) *What had happened with earlier updates:* the answer was “Downloaded, then an error”. The exact message and the Android version were not given; ask for both if it happens again. Still unanswered from the first turn: other users' e-mail addresses in `/users` and `/friends` responses, and §19.3 #23.

**What “all of Phase 1” still needs (2026-11-10, after the second turn).** *Worker:* everything — items 1–5, the call-signal findings, rate limiting, the password guards. It needs a session on `nchat-friends`, and first a way to run Worker tests. *Rust:* the rest of item 7 (listed in the table) and item 6's sequence and cursor, which is a design decision before it is code. *Android:* nothing is required by Phase 1 itself; `handleGroupEvent` not matching `group-call:participant-left` (§24 #18) is a known client bug outside it.

**Next precise task (as of 2026-11-10):** port the same checks to the Worker in `nchat-friends`, test-first: `worker/src/routes/groups.ts`, `status.ts`, `calls.ts`, `groupCalls.ts`, `friends.ts`, then `media.ts` and the realtime room rule. `server/tests/authz.rs` is the specification — each test is one request and the answer it must get. This needs a session on that repository and, first, a way to run Worker tests (there is none). Decisions to get from the owner before or alongside: whether other users' e-mail addresses stay in `/users` and `/friends` responses, whether to fix §19.3 #23, and merging the Phase 1 branch. *Update after the second turn:* unchanged — the Worker is the next task, and it is now also what unblocks the merge; `server/tests/auth_hardening.rs` joins `authz.rs` as specification. In this repository the next contained step is the client address behind a proxy (`ratelimit::client_key`, `ConnectInfo`, a trusted-proxy count), test-first.

**Owner decisions, 2026-11-10 (third turn).** Given as answers to four structured questions; the chosen options were kept, the owner's own wording was not, so none is quoted. (1) *Which server the app uses:* the Cloudflare Worker (option `workers_dev`). The Rust server in this repository is therefore not what the published app talks to. (2) *What happens next:* finish the small remaining parts of Phase 1 in this repository, then merge (option `small_then_merge`). This replaces decision (1) of the second turn and ADR 017: “Phase 1” now means this repository only, `nchat-friends` is outside this work until the owner asks for it, and the sequence, cursor and missed-event recovery of item 6 move to Phase 3. (3) *Other users' e-mail addresses:* hide them (option `hide`). (4) *§19.3 #23:* fix it (option `fix`).

**Phase 1 after the third turn (2026-11-10).** In this repository Phase 1 is finished as the owner defined it. Rust: items 1–5, 7 and 8 and the added rows are done, each with the limits its section states; item 6's first half was reviewed (§19.4) and its second half belongs to Phase 3. Android: the updater repair, 1.0.75. Pull request #89 carries all of it to `main`; merging it publishes 1.0.75 and deploys no server. **Not part of it and still open:** the whole Worker, which is the server the app's users are on — as it was last read, in the first two turns and not since: public media, open realtime rooms, the authorization gaps of §19.1 and §19.3, no rate limiting, e-mail addresses in profiles; and the “Not fixed” lists of §19.3, §19.4 and §19.5.

**Next precise task (as of 2026-11-10, after the third turn):** the owner decides. The largest remaining risk for the app's users is the Worker: a session on `nchat-friends`, first a way to run Worker tests, then the same checks, with `server/tests/authz.rs`, `auth_hardening.rs` and `phase1_remainder.rs` as the specification. In this repository the next contained steps are small and listed under §19.5, “Not fixed”: the file of a message deleted for everyone, the unbounded fields of the call routes and of `POST /status/mute`, an index on `media_attachments.file_path`. Otherwise Phase 2. Right after the merge: confirm on a phone that 1.0.74 offers 1.0.75 and that it installs — nothing about the updater has ever been tried on a device.

**Owner decisions, 2026-11-11.** After pull request #89 was merged the owner asked whether Phase 1 was completed, and it came out that the two sides had meant different things all along. The owner's product is the Android app with its Cloudflare backend — Worker, D1, R2 — and “the backend in this repository” had meant that to the owner; the agent had been fixing `server/`, the Rust backend, because it was the only backend code in this repository. The owner also said that `nchat-friends` is not the repository to work in, and that this had been said before. The decision, in the owner's words: “Ok then let's move the cloudflare here. Mention this into agent.md so that new agent perform this thing. And merge to main branch.” What follows from it is §0, ADR 026–029, and the task below. It replaces the third-turn reading in which “Phase 1” meant the Rust backend of this repository and could be called finished.

**Phase 1 as it stands on 2026-11-11.** On the backend the app uses — the Cloudflare backend, now `worker/` — Phase 1 has not been started: every row of the table above reads NOT_STARTED in its Cloudflare column, and that column is the one that counts. What exists is the same work on `server/`, which protects nobody (§19.3–§19.5, tests in `server/tests/`), and, in the app, the updater repair released as 1.0.75.

**Next precise task (2026-11-11) — Phase 1, critical security, in `worker/`.** Small commits, tests first: a test is pushed, seen failing in CI, then made to pass. Nothing here reaches a user until Cloudflare deploys it (§0 rule 6); say that to the owner before starting.

1. **A way to test the Cloudflare backend.** Update 2026-11-22: an initial local test harness and CI exist on `arena/6f85019d-nchat-kotlin`, not deployed (§19.6). Earlier: There is none. Add a test runner that runs the Worker against a local D1 database, R2 bucket and Durable Object — Vitest with `@cloudflare/vitest-pool-workers` is the usual choice; check that it works with the Wrangler in `worker/package.json` before settling on it, nothing was tried — with `migrations/0001`–`0005` applied to the test database. Add `.github/workflows/worker.yml`: on pushes and pull requests that touch `worker/**`, run `npm ci`, `npm run typecheck` and the tests. The first test signs up, signs in and reads `/users/me`.
2. **The two findings rated critical** (§19.1 #1, #2).
   - *Media is public.* `GET /media/file/*` has no sign-in check (`worker/src/routes/media.ts`, the one route there without `requireAuth`). What the answers should be: `server/tests/media.rs`, `authz.rs`, and the media tests of `phase1_remainder.rs`. The Android app already sends its token when it loads media (`network/MediaImages.kt`, `MediaFiles.kt`), so the app keeps working. A picture opened in a browser sends no token: ask the owner first whether anything but the Android app still has to open media (question 3 below).
   - *Any signed-in account can join any `dm:`, `group:` or `call:` room* (`worker/src/index.ts`, `/realtime/connect`: only a foreign `user:` room is refused), and the Durable Object passes on whatever a client sends (`durable-objects/RealtimeRoom.ts`). The Android app joins one room, `user:<its own id>`, and never sends anything over the socket (`network/NChatSocket.kt`). Allow that room only, and stop passing on what clients send.
3. **Who may do what:** group members (§19.1 #4), status privacy and views (#5, #6), reactions (#7), and every row of §19.3 whose Worker column says CONFIRMED. `server/tests/authz.rs` (45 tests) says what each answer should be.
4. **Sign-in and limits:** `worker/src` has no rate limit at all (§19.4 #28), and `GET /auth/check-email` tells anyone whether an address has an account. A Worker keeps nothing in memory between requests, so the counters of the Rust design do not carry over: choose between Cloudflare's rate-limiting binding and counters in D1 or a Durable Object, and write down why. Then CORS (`origin: '*'` in `index.ts`), the admin check (`routes/admin.ts` compares with a fixed e-mail address), text sizes, and other users' e-mail addresses in profiles, which the owner decided to hide (third turn, above).
5. **Record** each fix in §19 with its tests, the way §19.3–§19.5 do, and keep §0 true.

Not part of this task: any change in `server/`; the web client; deploying.

**Questions for the owner (2026-11-11), in this order.** Ask them in plain words; record the answers here.

1. *The sign-in secret.* Update: replaced on 2026-11-11; the app asked for sign-in again, confirming the new secret is live. Previously: When Cloudflare was first set up, was the ready-made `JWT_SECRET` from the setup guide pasted in, or a value of the owner's own? If the ready-made one, or if unsure: replace it now (§27). Put to the owner in the report of 2026-11-11; no answer yet. *2026-11-11, evening:* answered — the owner is not sure where the value came from. It is treated as public; the owner was advised to replace it and has not confirmed that it is done (below, and §27).
2. *Which backend version is live.* The owner confirmed on 2026-11-22 that Settings ▸ Sync check ▸ “Search (Find)” passes. The first build from this repository also succeeded on 2026-11-11 (§27); the Sync check is the owner’s app-side report, not a separate version identifier.
3. *Who else uses the backend.* Answered by the owner on 2026-11-22: only the Android app uses NChat; no other client was named.
4. *When to connect Cloudflare to this repository.* Recommended: now, before the first fix. The first green build then changes one known thing (username search), and it shows whether builds can succeed at all before security fixes depend on it. *2026-11-11, evening:* done by the owner that day (below).

**Owner actions and answers, 2026-11-11 (evening).** In the order they happened, all of it in the chat, the owner working in the Cloudflare dashboard on a phone.

1. Asked for the difference between the Rust backend and the Cloudflare one to be made clear, and for every setup step with its reason, and the reason for every step left out. Answered with the table of §0 in plain words.
2. Reported what the dashboard showed: the Worker's three secrets and one variable, the production branch `main`, and the second build project (§27).
3. Renamed the Worker to `nchat-kotlin`, and set the name back once the agent had said what the rename had done (§27, “The rename of 2026-11-11”).
4. Checked `PUBLIC_API_URL`, and that the app sends a message and a photo.
5. Connected the build to this repository with the settings of §27. Question 4 above is answered by that.
6. `JWT_SECRET`, question 1: initially unsure where the value came from. The owner subsequently replaced it on 2026-11-11; the app asked for sign-in again, confirming the new secret is live (§27).
7. Wrote “Go” for the first change under `worker/` to be merged — pull request #91.

At that time questions 2 and 3 were unanswered. Update 2026-11-22: question 2 is answered — Search (Find) passes. Question 3 was subsequently answered: only the Android app uses NChat.

**First steps for the next session (2026-11-11, evening).** Historical instructions: steps 1 and 2 are now complete (first build succeeded; owner replaced the secret and the app asked for sign-in). Question 2 is answered (Search passes); question 3 is answered (only the Android app). Original instructions, in order:

1. *Read the result of the first Cloudflare build.* The commands are in §27, “The first build from this repository”. Record the result in §27, in §36 and in §0 rule 6. If the build failed, getting the log from the owner and fixing the build comes before everything else: no fix reaches a user until a build is green.
2. *Ask whether `JWT_SECRET` has been replaced.* If not, say again, in two sentences, why and how (§27). If a user is locked out afterwards, prepare the reset by hand that §27 describes.
3. *Ask questions 2 and 3 above:* update: Search (Find) passes, per owner on 2026-11-22. The owner also confirmed only the Android app uses NChat.
4. *Then Phase 1, step 1:* a way to test `worker/`, and a workflow that runs it. Deploys are automatic now, so this is also what stands between a mistake and every user (§24 #38). Until it exists: run `npm run typecheck` and the dry-run bundle before every merge that touches `worker/`, and tell the owner that the merge is a deployment.

**Where the roadmap stands (2026-11-24).** Phase 0: done. Phase 1: deployed (rule 5). **Phase 9 was taken out of order by the owner on 2026-11-23**, together with the media compression of Phase 5 ("full E2EE + media compression like competitors"): pull request #98 was merged on 2026-11-24: the backend is deployed, the app is on the release page and is offered to nobody until the version bump, and the owner, who ran it on phones on 2026-11-25, reports that everything worked — the entries at the end of this file, the last one first. The owner has said that **Phase 2 comes next**, once that is handed over. Phases 3–8, 10 and 11 are untouched, except where an entry at the end says otherwise (the daily encrypted backup of Phase 11 is live).

**Phase 2 — Core account lifecycle:** phone/OTP or documented email verification, country/format validation, duplicate detection, expiry/resend/attempt limits, device/IP rate limits, default privacy/notification/security settings, session/device registry, logout/re-login, account deletion/export. Deliverable: tested complete lifecycle.

**Phase 3 — Core messaging:** durable event sequence, delivery/read receipts, pagination, offline queue, reconnect sync, multi-device ordering, deduplication, and network interruption tests. Deliverable: reliable 1:1 messaging.

**Phase 4 — Contacts/groups:** contact sync with permission, friend-request authorization, group roles/permissions, invite links, join approval, ownership transfer, server-enforced group authorization. Deliverable: complete social/group system.

**Phase 5 — Media/voice:** storage quota, MIME/extension validation, thumbnails, cancellation/retry, cleanup, encrypted attachment strategy, playback/seek/interruption tests. Deliverable: complete media workflow.

**Phase 6 — Notifications:** choose FCM/Web Push architecture, token registration/refresh/cleanup, notification preferences, grouping, deep links, dedupe, killed-app delivery tests. Deliverable: real push.

**Phase 7 — Calls:** prove actual media flow, TURN across NATs, background/full-screen incoming calls, Bluetooth routing, group video/SFU evaluation, call cleanup. Deliverable: verified calls.

**Phase 8 — Status/advanced messaging:** privacy audiences, viewer authorization, reactions/forward/edit/search/archive/pin/star with server sync where required, disappearing/view-once with TTL schema. Deliverable: advanced messaging set.

**Phase 9 — E2EE:** evaluate Signal Protocol/MLS; identity/device/prekeys, sessions, group sender keys, safety numbers, encrypted attachments/backups, multi-device key lifecycle, interoperability tests. Deliverable: security-reviewed E2EE, not a UI label.

**Phase 10 — UI/UX/performance:** Compose UI tests, accessibility, dark mode, tablet/foldable, low-end profiling, list/image/media optimizations, measured startup/frame/memory/battery. Deliverable: polished app.

**Phase 11 — Production readiness:** migration runner, backups/restore drill, monitoring/alerting, rate limits, deployment/rollback runbook, load tests, security review, release verification. Deliverable: production-readiness report with objective evidence.

Do not proceed to destructive DB operations, production deployment, secret rotation, key migration, or force pushes without explicit authorization.

---

## 34. Rollback procedures

1. **This Phase 0 change:** documentation-only. To roll back, `git revert <phase0-commit>` or restore the nine deleted `.md` files from the parent commit; no database, API, app code, or deployment state depends on them. Keep `agent.md` unless deliberately replacing it with a corrected version.
2. **Application code changes:** revert the specific commit on `arena/d8051bf9-nchat-kotlin`, push only to that branch, and run Android/Rust/worker checks. Never force-push or rewrite shared history.
3. **Database migrations:** take a SQLite-aware backup plus a media-directory snapshot before any migration; test on a copy; document forward-only limitations. `ALTER TABLE ADD COLUMN` has no automatic down-migration; rollback may require restoring the backup, never deleting/recreating production data.
4. **Cloudflare deployment:** use a known-good Workers Build deployment or redeploy the previous Git commit through the dashboard after authorization; verify `/health`, bindings, and `__BUILD_COMMIT__`. Do not retry an old deployment expecting a new branch/commit.
5. **APK release:** keep the same signing certificate for in-place updates; revert `version.json`/`app/build.gradle` together and republish a versioned release asset. A signing-key migration requires explicit user plan because existing installs cannot update across keys.
6. **Secret/session incidents:** rotate `JWT_SECRET` only with explicit authorization; understand that all existing access/refresh tokens become invalid. Preserve the demo signing key until a migration is coordinated.
7. **Local caches:** sign-out clears account-scoped JSON caches; if rolling back a cache format change, retain compatibility readers or restore from user backup. Never delete pending outbox data to resolve a migration error.
8. **Phase 1 Rust authorization changes (2026-11-10):** code only — no schema, data, configuration or client change. `git revert` the specific fix commit on `arena/56647832-nchat-kotlin` and push to that branch: `0ec858c` (groups), `84ceec5` then `feb3600` (call signalling; revert the later one first), `b647f5a` (status audience), `d247d39` (friends). The matching tests in `server/tests/authz.rs` will then fail, which is what they are for; change them in the same commit and say why. Nothing has to be restored in a database.
9. **Third Phase 1 turn (2026-11-10):** code and settings only — no schema or client change. The two code commits were pushed together and CI built only the later one, so take both back, later first: `git revert e0f3b5a`, then `git revert b15a73c`. The tests in `server/tests/phase1_remainder.rs` describe the behaviour being removed and will fail; remove the file in the same change and say why. Milder than a revert, by setting: `NCHAT_CORS_ORIGINS=*` gives open CORS again; very large values for `NCHAT_SEND_RATE`, `NCHAT_CONTACT_RATE` and `NCHAT_AUTH_ADDRESS_RATE` take the new budgets out of the way. `NCHAT_MEDIA_PUBLIC=1` switches every media check off by making all media public — that is not a rollback. The only data that turn writes is `users.is_admin`, at start-up, when `NCHAT_ADMIN_EMAIL` is set; `UPDATE users SET is_admin = 0` undoes it. For Android 1.0.75 see item 5: a release cannot be taken back from phones that installed it, only followed by a higher version.
10. **Move of the Cloudflare backend (2026-11-11):** `git revert 89f689d` removes `worker/` and the three `.gitignore` entries. Nothing that runs is affected, because Cloudflare does not build from this repository until the owner connects it (§27). If it has been connected by then, connect it to `nchat-friends` again first: a build from this repository without `worker/` fails. The live backend itself is taken back in the Cloudflare dashboard (Deployments → roll back), not in git.
11. **Deployments from this repository (since 2026-11-11, evening):** to take the *backend* back to what ran before a build: Cloudflare dashboard → the Worker `nchat-friends` → Deployments → roll back to the version before. Then revert, on `main`, the commit the build came from, or the next merge under `worker/` puts it back. Pull request #91 itself adds only `worker/README.md`; reverting it changes no code, and the revert is again a change under `worker/`, so Cloudflare builds once more. To stop Cloudflare building from this repository: the Worker → Settings → Builds → Disconnect; the running version keeps serving. Never undo anything by renaming, deleting or re-creating the Worker (§27).

---

## 35. Agent handover instructions

**First of all (added 2026-11-11):** read §0 at the top of this file and do what it says. It names the backend the app's users are on, the one repository to work in, and the next task. If anything further down disagrees with it, §0 is right.

**Before starting any future task:**

1. Read this entire `agent.md`.
2. Check `git log -1`, current branch, and the latest progress entries in Appendix E.
3. Verify the recorded implementation still exists by targeted source inspection; do not trust stale documentation.
4. Search this file and the source tree for an existing implementation before building anything.
5. Record task ownership: assigned task, relevant files, expected changes, dependencies, API contracts, database changes, testing requirements, and conflicts.
6. Use one primary status per feature from the allowed vocabulary. Update status only with evidence.
7. Coordinate edits to auth middleware, migrations, API types, message models, WebSocket handlers, navigation, and global state; one owner for integration.

**After finishing:**

1. Update the feature matrix, completed/partial/remaining/blocked sections, technical debt, and next task.
2. Record modified files, database/API changes, tests executed and actual results, unresolved problems, commit hash, and last verified date.
3. Append a chronological handover entry in the format: Task / Agent / Start commit / End commit / Files modified / Database changes / API changes / Tests executed / Test results / Known limitations / Remaining work / Next recommended task.
4. Never erase history. If documentation is wrong, correct it and explain why.
5. Maintain one central memory file; do not create a competing status document.
6. Never mark `COMPLETED` from a screen, button, HTTP 200, table, mock, local demo, or compile alone.

---

## 36. Verification and evidence log

| Date UTC | Check | Command / source | Actual result |
|---|---|---|---|
| 2026-11-22 | Partial Worker Phase 1 merge | Owner request; PR #92; merge commit `0ea52f9e32c806ffd1ccd720282bd76fd87d0743` | Merged 05:10:07 UTC after warning; `Workers Builds: nchat-friends` success at 05:10:56 UTC. Phase 1 remains incomplete. |
| 2026-11-22 | Realtime and media partial fixes | Runs `44987588982` / `44987645664`, `44987702740` / `44987775919`; local tests and Wrangler dry-run | Realtime test red then green; media authentication test red then green (red run also had a migration race); 17 local tests pass; dry-run 170.21 KiB. Signed-in strangers can still read media by key; not deployed. |
| 2026-11-22 | Backend clients | Owner report | Only the Android app uses NChat. |
| 2026-11-22 | Search (Find) Sync check | Owner report | The row passes in the Android app. |
| 2026-11-22 | Worker Phase 1 branch | GitHub Actions and local `npm ci`, `npm test`, `npm run typecheck`, `npx wrangler deploy --dry-run` | Test-first red `b475add` / `5dbd1a2`, green `e3266a1` / `c905e20`; full harness `fe69836` green run `44987058580`; group action tests `760b4d4` red run `44987158777`; `b46c874` green run `44987217804`, passes 13 tests locally and dry-run 170.50 KiB, no deployment (§19.6). |
| 2026-11-11 | First Cloudflare build | GitHub check runs on PR #91 merge `c2b3e7c53a432dc3d910db840afb2abe009d2236` | `Workers Builds: nchat-friends` success at 17:47:07 UTC |
| 2026-11-11 | Sign-in secret | Owner report | `JWT_SECRET` replaced; app requested sign-in again, indicating new secret is live. No secret recorded. |
| 2026-11-09 | Repository/branch state | `git status --short --branch`, `git log`, `git ls-remote` | Working branch active at `d87b703`; branch initially absent from origin; clean except transient `__pycache__` later removed |
| 2026-11-09 | Repository discovery | `gh api user/repos`, `gh api search/repositories?q=NChat user:cybereagle472` | Exactly two NChat repositories; no separate frontend repo |
| 2026-11-09 | Backend latest commit | fresh `git clone --depth 1` of `nchat-friends`; `git log -1`; `gh api branches` | `616a9e69407b072de29f640f35ea05c6f48b9768`, 11 branches |
| 2026-11-09 | Android latest CI | `gh api commits/d87b703.../check-runs`, `gh run list --workflow=build-apk.yaml` | `build` conclusion success at 08:20:56; run `42584666249` success |
| 2026-11-09 | Rust backend CI | `gh run list --workflow=backend.yml` | Last success `42491305703` on 2026-11-08 at `b6e5721...`; no run on current HEAD due path filter |
| 2026-11-09 | Cloudflare deployment CI | `gh api commits/616a9e6.../check-runs` | Both `Workers Builds: nchat-friends-deploy` and `nchat-friends` failed at 18:38; detailed dashboard logs unavailable |
| 2026-11-09 | Local Python tests | `python3 -m unittest discover -s .github/scripts -p 'test_*.py' -v` | Ran 7 tests in 0.001 s, OK |
| 2026-11-09 | Worker typecheck | `npm ci --prefix worker && npm run typecheck --prefix worker` | Exit 0; 64 packages installed |
| 2026-11-09 | Web frontend typecheck/build | `npm ci && npm run type-check && npm run build` | Exit 0; 1649 modules transformed; Vite build in 3.14 s; main JS 435.51 kB / 116.98 kB gzip |
| 2026-11-09 | Local toolchain | `command -v java gradle cargo rustc` | `java`, `gradle`, `cargo`, `rustc` not found; Python 3.11.2, Node 22.22.3, npm 10.9.8 available |
| 2026-11-09 | Source inspection | `find`, `wc -l`, `sed`, `grep`, Python route/table parsers | 136 Kotlin, 27 Rust, 9 project-owned Markdown files initially; Cloudflare 81 endpoints, Rust 72 route patterns; 22 schema tables; 73 Android API methods with `declineGroupCall` as only no-caller method |
| 2026-11-09 | Security re-verification | targeted reads of `worker/src/index.ts`, `media.ts`, `messages.ts`, `groups.ts`, `status.ts`, `groupCalls.ts`, `lib/*`, Rust corresponding files | Findings 1–10 and additional issues in §19 verified against current source |
| 2026-11-09 | Full Markdown end-to-end reading | all 9 `NChat-kotlin` project-owned `.md` files and all 11 `nchat-friends` project-owned `.md` files; SHA-256 of each concatenation | Main digest `b41168d674e049fc2d546df89913975131d91b5bc8162d6bb237de9c5385a742`; backend digest `dcb1b44a3ea0c2e6a8bce2945f5e0764a373f45ef30dc5a5dcc3f1f9c2fef3a6`; all 20 files read, none truncated |
| 2026-11-09 | Documentation consolidation | source-file verification after full reading; Appendix D ledger | Still-relevant technical, architecture, setup, API, plan, prior-agent, known-bug, development, deployment, legal/security content preserved; stale claims labelled; no dependency/vendor/legal files removed; backend files not deleted |
| 2026-11-09 | Backend stale-claim scan | `grep -RniE 'disappearing\|e2ee\|end.to.end\|two.step\|otp\|account deletion\|invite\|report' worker/src src`, service-file inventory, `package.json` | No disappearing/E2EE/two-step/OTP/account-deletion/report route or service; `src/services/` has 11 files, no `disappearingService`, `encryptionService`, or `pushNotificationService`; React 18.3.1; no Radix/ESLint dependencies |
| 2026-11-09 | Application code changes | `git status`/diff after this change | None: only `agent.md` added and nine project-owned `.md` files deleted; no schema/API/config/deployment/secret changes |
| 2026-11-09 | Phase 0 substantive commit | `git commit` on `arena/d8051bf9-nchat-kotlin` | `f45480678630810eff1a525469d83d1feca0021f`; 10 files changed, 1082 insertions, 2104 deletions; working tree clean after commit |
| 2026-11-10 | PR #87 checks | `gh pr checks 87 --watch` | Android `build` passed in 58 s; Rust `Build and test` passed in 1 m 3 s; PR mergeable |
| 2026-11-10 | Phase 0 on main | `gh pr merge 87 --merge`, `gh pr view 87`, `git ls-remote`, `git show origin/main:agent.md` | PR #87 merged at 2026-11-10 08:05:44 UTC as `a867fdd881740889ee153013323072c1ebb8ea79`; `agent.md` present on `main` (1083 lines); `agent.md` is the only project-owned Markdown file there; no direct push to `main` |
| 2026-11-10 | `main` head re-check | `git ls-remote origin main`, `gh pr view 88`, `gh run list --workflow backend.yml --branch main` | `main` is `ec0f86cd2899eac3fa3ad5885f3b8442a6e946cc` (PR #88, `agent.md` only). Rust backend run `42779970114` was green on `a867fdd` at 08:05:48Z, so the “not re-run on HEAD” statements elsewhere in this file were already out of date for the 18-test suite |
| 2026-11-10 | Phase 1: authorization suite, tests only (red by design) | push `22371ff`; Rust backend run `42790409920` | Failure. `authz` 15 passed / 27 failed; unit tests 15/15; `api` 9/9. `cargo test` stops at the first failing target, so `groups_status_calls` and `media` did not run. Log: `git show 2d80976:server/.ci/last-failure.log` |
| 2026-11-10 | Phase 1: fixes | push `ccd83fe`; Rust backend run `42791596474`, then one rerun of it | Success twice. Tests, `Cargo.toml` and workflow identical to the red commit |
| 2026-11-10 | Phase 1: guard test for status deletion | push `a5cd751`; Rust backend run `42792659202` | Success |
| 2026-11-10 | Phase 1: signal-envelope follow-up, tests only (red by design) | push `17c4c7f`; Rust backend run `42794405563` | Failure. `authz` 41 passed / 4 failed — exactly the two extended and two new signal tests; unit tests 16/16; `api` 9/9. Log: `git show 88c8413:server/.ci/last-failure.log` |
| 2026-11-10 | Phase 1: signal-envelope fix | push `a1d2398` (the fix is `feb3600`); Rust backend run `42794684951` | Success: Build success, Test success, failure-log step skipped. This is the evidence for the Phase 1 end commit |
| 2026-11-10 | Android APK workflow on the Phase 1 branch | `gh run list --branch arena/56647832-nchat-kotlin` | Success on every push: runs `42790409849`, `42791596578`, `42792659515`, `42794405898`, `42794684870`. No Android file was changed |
| 2026-11-10 | Rust format check | check-run annotations, `gh api repos/cybereagle472/NChat-kotlin/check-runs/<job id>/annotations` | “Process completed with exit code 1.” on `main` runs `42491305703` and `42779970114` and on every Phase 1 run checked: `cargo fmt --all -- --check` fails. The step is advisory; its diff cannot be read from the sandbox. Clippy's result cannot be observed at all |
| 2026-11-10 | Local Rust compile or test | `command -v cargo rustc` | No toolchain. The repository's Rust code was never compiled or tested locally. Before each push a tree-sitter syntax check was run on the changed files; it is not compile evidence |
| 2026-11-10 | Worker source re-read | fresh `git clone --depth 1` of `nchat-friends` (`616a9e69407b072de29f640f35ea05c6f48b9768`); reads of `worker/src/routes/{groups,status,calls,groupCalls,friends}.ts`, `worker/package.json` | The gaps fixed in Rust this turn are still open in the Worker, except where §19.3 says the Worker differs (#20, #22, #23). No test files and no test script exist there. Nothing was executed or changed |
| 2026-11-10 | Phase 1 application code changes | `git diff --stat ec0f86c..a1d2398` | 9 files changed, 2400 insertions, 55 deletions: `server/src/privacy.rs`, `server/src/routes/{calls,friends,group_calls,groups,media,mod,status}.rs`, `server/tests/authz.rs` (new, 2029 lines). Route table unchanged (72 `route(` lines); `server/schema.sql`, `app/` and `.github/` untouched |
| 2026-11-10 | Updater: which flag loads a file's certificates | AOSP source read through the GitHub contents API (`aosp-mirror/platform_frameworks_base`): `PackageManager.getPackageArchiveInfo`, `ApplicationPackageManager`, `PackageParser.generatePackageInfo` | Only `GET_SIGNATURES` collects a file's certificates at `android-7.0.0_r1`, `8.0.0_r1`, `9.0.0_r1`, `10.0.0_r1`, `13.0.0_r1`, `_r2` and `_r3`. Either flag does at `11.0.0_r1`, at `12.0.0_r1` and `12.1.0_r1` (there in `ApplicationPackageManager`), at `13.0.0_r16`, `_r30`, `_r41`, `_r52`, `_r67` and `_r84`, and at `14.0.0_r1`, `14.0.0_r75`, `15.0.0_r1` and `16.0.0_r3`. `PackageParser` at `9.0.0_r1`, `10.0.0_r1` and `13.0.0_r1` leaves `signingInfo` null when no certificates were collected. Tags between `13.0.0_r3` and `_r16` were not read. Source reading; no device; vendor builds not covered |
| 2026-11-10 | Updater: signer test alone (red by design) | push `6bc65dc`; APK run `42802241927` | Failure at “Run Android unit tests”: 58 tests, 1 failed — `UpdateSignerPolicyTest.asksForAnApkFilesCertificatesTheWayEveryAndroidReleaseLoadsThem` |
| 2026-11-10 | Updater: signer fix | push `5091dbb` (the fix is `c5eed26`); APK run `42802654826` | Success: unit tests, signed release build, release verification |
| 2026-11-10 | Updater: page behaviour, messages, version 1.0.75 | push `8a506c8`; APK run `42803934030` | Success; `verify_release_apk.py` accepted 1.0.75 / 83 with the pinned signer; the publish step was skipped (not `main`) |
| 2026-11-10 | Release-script tests | `python3 -m unittest` in `.github/scripts` | 7 tests OK, locally |
| 2026-11-10 | Sign-in: tests alone (red by design) | push `6eee8c6`; Rust run `42805222571` | Failure: `auth_hardening` 4 passed, 2 failed — “60 of 60 guesses were checked…” and “the 1 000-round hash is still stored”. The passing four include hashes computed by Python verifying in Rust. Unit tests 16/16, `api` 9/9; later targets did not run |
| 2026-11-10 | Sign-in: fix | push `2b30f1d` (the fix is `dd4b497`); Rust run `42805578387`; APK run `42805578589` | Both success. Rust: Build and Test steps success, failure-log step skipped |
| 2026-11-10 | Worker sign-in, read only | clone at `616a9e6`: case-insensitive search of `worker/src` and `worker/wrangler.toml` for rate-limit, throttle, “too many” and 429; read of `worker/src/lib/password.ts` | No match: no application-level limit. The password check reads the stored count and has no bound and no upgrade |
| 2026-11-10 | Device or emulator test of the updater | — | **Not done; not possible here.** Nothing about install behaviour is verified |
| 2026-11-10 | Code changes of the second turn | `git diff --stat e2709bd..2b30f1d` | 16 files, 955 insertions, 84 deletions: 7 Android source files, 3 Android test files, `app/build.gradle`, `version.json`, 4 Rust source files, `server/tests/auth_hardening.rs` |
| 2026-11-10 | Third turn: tests alone (red by design) | push `6335e5d` on top of `13b2be4` (settings the tests name; no behaviour change); Rust run `42854637982`; APK run `42854637927` | Rust: failure — `phase1_remainder` 2 passed, 22 failed; every earlier test file passed first (unit 20, `api` 9, `auth_hardening` 6, `authz` 45, `groups_status_calls` 4, `media` 5). “a wrong password took 867.266347ms, an unknown account took 335.818µs”. APK: success. Log: `git show b349c0b:server/.ci/last-failure.log` |
| 2026-11-10 | Third turn: reactions test alone (red by design) | push `899879f`; Rust run `42902301878`; APK run `42902301971` | Rust: failure — `phase1_remainder` 2 passed, 23 failed; the new test fails at `tests/phase1_remainder.rs:1737` (a reaction of 5,000 characters was answered 200). APK: success. Log: `git show 839542f:server/.ci/last-failure.log` |
| 2026-11-10 | Third turn: the code | push `e0f3b5a` (with `b15a73c`); Rust run `42903011159`; APK run `42903011165` | Both success on the first build of the code. Rust steps: Build success, Test success, failure-log step skipped. The tests are those of the red runs, unchanged |
| 2026-11-10 | Third turn: failure log removed | push `bef2644`; Rust run `42903567155`; APK run `42903567079` | Both success |
| 2026-11-10 | Pull request #89 | `gh pr create`; `gh pr checks 89`; `gh pr view 89 --json mergeable,mergeStateStatus` | Rust `Build and test` passed in 1 m 55 s (run `42904397920`, on the merge ref); Android `build` passed in 4 m 34 s (run `42903567079`); `MERGEABLE`, `CLEAN`, on `bef2644` |
| 2026-11-10 | Release check before the merge (§27, Android rule 13) | `git show origin/main:version.json`; `gh release list`; `gh release view nchat-v1.0.75`; `git diff --stat origin/main...HEAD -- app` | `main` is at 1.0.74 / 82 (`ec0f86c`); no release `nchat-v1.0.75` exists; the branch changes 10 files under `app/`, all of them the updater and the version, which is what `releaseNotes` describe |
| 2026-11-10 | Rust format and clippy on the third turn | check-run annotations of run `42903567155` | One “Process completed with exit code 1.”, as on `main`: the format step, by the inference of §24 #16. No second one, so clippy raised no error-level lint. Warnings cannot be read |
| 2026-11-10 | Local checks of the third turn | tree-sitter on every changed Rust file; reading | Syntax only. The changed files were read through as a compiler would read them, and tests were traced by hand against the code before the push; how many was not recorded. Nothing was compiled or run locally (no toolchain) |
| 2026-11-10 | Rust server outside CI | — | **Not done.** No real proxy, browser or client was pointed at the server; the address rule, CORS and the media headers are verified by tests that drive the router in-process |
| 2026-11-10 | Code changes of the third turn | `git diff --stat 76c9e40..bef2644` | 17 files, 2,880 insertions, 168 deletions: 16 files under `server/src` and the new `server/tests/phase1_remainder.rs` (1,794 lines). Route table unchanged (72 `.route(` lines); `server/schema.sql`, `app/` and `.github/` untouched |
| 2026-11-11 | Pull request #89 merged | `gh pr checks 89`; `gh pr merge 89 --merge`; `gh pr view 89 --json state,mergedAt,mergeCommit` | On its last head `bfeef11`: Rust `Build and test` passed (run `42907827548`, 2 m 2 s), Android `build` passed (run `42907816660`, 3 m 6 s). `MERGED` at 2026-11-11T13:29:08Z, merge commit `45d793a8219f17f7a2e14bbb9f8a1d7bcc749632` |
| 2026-11-11 | `main` after that merge; the release | `gh run list --branch main`; `gh run view`; `gh release view nchat-v1.0.75`; `curl -sI` on `apkUrl` | Rust run `43029539597` success (Build, Test). APK run `43029539594` success, with “Verify release APK version and signature” and “Publish latest release asset”. Release `nchat-v1.0.75` published 2026-11-11T13:33:51Z, marked latest, asset `nchat-ui-lab.apk` 31,131,359 bytes. The asset address answers 302 at `github.com`; the file itself cannot be fetched from the sandbox. Not installed on any device |
| 2026-11-11 | Both repositories are public | `gh repo view <repo> --json isPrivate` | `false` for `nchat-friends` and for `NChat-kotlin`; copying between them publishes nothing new |
| 2026-11-11 | The move | `git archive 616a9e6 worker \| tar -x`; per file `git hash-object` against `git ls-tree -r 616a9e6 worker` | 30 files identical, 0 different; `LICENSE` identical; every mode 100644; three guides left out on purpose. Commit `89f689d`: 32 files, 5,109 insertions |
| 2026-11-11 | No secret came along | `grep -n -i -E` for secret, token, key and password patterns over the moved files | Only code that reads `c.env.*`; no secret value. `wrangler.toml` holds identifiers (the D1 database id, the Worker's address), which were public before. `routes/admin.ts` holds one e-mail address, also public before |
| 2026-11-11 | The moved backend builds in its new place | in `worker/`: `npm ci`; `npm run typecheck`; `npx wrangler deploy --dry-run --outdir /tmp/worker-dry` | 64 packages installed; type-check exit 0 (TypeScript 5.9.3); dry run exit 0, 169.88 KiB (gzip 36.51 KiB), bindings `REALTIME`, `DB`, `MEDIA`, var `PUBLIC_API_URL` (Wrangler 3.114.17, which reports itself out of date). Local runs on Node 22.22.3; no CI covers `worker/` |
| 2026-11-11 | Cloudflare build results per commit | `gh api repos/cybereagle472/nchat-friends/commits/<sha>/check-runs` for the newest 40 commits of `main` | Both projects (`nchat-friends`, `nchat-friends-deploy`): failure on the 23 commits from `78af299` (2026-11-03 05:09 UTC) to `616a9e6`; success on the 17 before, newest `7916475` (05:03 UTC). The checks carry a build id and no log |
| 2026-11-11 | What the backend gained after the last green build | `git log 7916475..616a9e6 -- worker`; `git diff --stat` | One commit, `9011222`: `worker/src/routes/users.ts` +60 lines, the route `GET /users/search`. At `7916475` the path `/users/search` matches `GET /users/:id`, which answers 404 “Not found” for an id that names nobody (source reading) |
| 2026-11-11 | What the Android app needs from the backend here | `grep` in `app/src/main` | `GET /users/search` in `network/NChatApi.kt` (Find tab) and as the probe “Search (Find)” in `core/diagnostics/SyncCheck.kt`; the socket joins `room=user:$userId` and no other room (`network/NChatSocket.kt`) |
| 2026-11-11 | How the Cloudflare backend checks a token | reading `worker/src/middleware/auth.ts`, `lib/jwt.ts` | Signature and expiry only; the user id is taken from the token; nothing is looked up. Hence the question about `JWT_SECRET` in §27 |
| 2026-11-11 | **Not done / not possible** | — | No deployment and no Cloudflare access. The Actions variable `NCHAT_API_BASE` cannot be read (`gh api …/actions/variables` → 403), so that the app's address is the Worker's rests on the owner's word. The live backend was not called. Nothing ran on a device. No fix was made in `worker/` |
| 2026-11-11, evening | What the Cloudflare dashboard showed | the owner's messages in the chat; no agent saw the dashboard | Secrets `CF_TURN_KEY_API_TOKEN`, `CF_TURN_KEY_ID`, `JWT_SECRET`; variable `PUBLIC_API_URL`. The build was connected to `nchat-friends` with production branch `main`; a second build project, `nchat-friends-deploy`, is the old web client. After the owner's changes: the values in §27 |
| 2026-11-11, evening | The rename and the way back | the page-fetch tool on both addresses | About 16:30 UTC: `nchat-kotlin.usa66486.workers.dev/health` answered as the backend; `nchat-friends.usa66486.workers.dev/health` was not found. 16:37 UTC, the same two addresses once more: the same answers. Minutes later, with a new query string: `nchat-friends…/?check=…` → `{"ok":true,"service":"nchat-api"}`; `nchat-kotlin…/?check=…` → Cloudflare's page “There is nothing here yet”. 16:54 UTC: `nchat-friends…/?check=…` → the same answer again |
| 2026-11-11, evening | What a rename touches | reading `worker/src/routes/media.ts`, `messages.ts`, `groups.ts`; `app/…/data/ServiceLocator.kt`, `network/ApiClient.kt`, `data/repository/RemoteChatRepository.kt`, `RemoteProfileRepository.kt`, `StatusRepository.kt`, `core/update/AutoUpdater.kt` | An upload is answered with `PUBLIC_API_URL` + `/media/file/<key>`; the app stores and sends that address; the backend saves it as given. The app's address is fixed at build time. Only 401 and 403 from `/auth/refresh` clear the session. The updater reads `version.json` from GitHub, not from the backend |
| 2026-11-11, evening | No password change or reset exists | `grep` over `worker/src` and `app/src/main/java` | `routes/auth.ts`: `check-email`, `signup`, `login`, `refresh`, `logout`, `me`. No reset or change route in the backend, no such screen or call in the app |
| 2026-11-11, evening | Connecting started no build | GitHub check-runs of `main` at `420fa1b`, 16:54 UTC | One check, GitHub Actions `build`, success. No Cloudflare check |
| 2026-11-11, evening | `worker/` before its first deployment from here | in `worker/`, 17:29 UTC: `npm ci`; `npm run typecheck`; `npx wrangler deploy --dry-run --outdir /tmp/worker-dry` | exit 0; exit 0; exit 0 with 169.88 KiB (gzip 36.51 KiB), bindings `REALTIME`, `DB`, `MEDIA`, var `PUBLIC_API_URL` — the same as on the day of the move |
| 2026-11-11, evening | The live backend just before pull request #91 | the page-fetch tool, about 17:29 UTC | `/?check=…` → `{"ok":true,"service":"nchat-api"}`. `/users/search?q=a` without a token → `{"error":"Unauthorized"}`; the old and the new code both ask for sign-in first, so this does not show the version |
| 2026-11-11, evening | No Cloudflare check on the work branch | check-runs of `7bee103` on the work branch — it changes `worker/README.md` — at 17:30 and 17:32 UTC | Only GitHub Actions `build`, success. No Cloudflare check. That fits builds for other branches being off; it says nothing about whether builds work |
| 2026-11-11, evening | **Not known when this was written** | — | The result of the first Cloudflare build from this repository; it starts with the merge of pull request #91. Whether `JWT_SECRET` has been replaced. Which backend version was live before. Nothing ran on a device in an agent's sight: that the app worked after the rename is the owner's report |

**Current project health:** Android main build/CI green and PR #87 checks passed on the merged Phase 0 change; web/worker local typecheck/build green; Rust integration suite green on a recent prior commit but not re-run on HEAD; Cloudflare deployment blocked/failing; security status has multiple confirmed high-risk authorization gaps; no feature claims of full product completion; no known active Android compile regression; no production deployment performed; no destructive operation performed; `agent.md` is now available to future agents from `main`.

**Current project health — update 2026-11-10 (Phase 1 branch, not merged):** Rust backend — build and all tests green in CI on `a1d2398`, now including an authorization suite; the Rust authorization gaps of §19.1 #4–#7 and §19.3 #11–#22 are closed there, #23 and the residual risks are open. Cloudflare Worker (the reference backend, ADR 002) — unchanged: those gaps are still present there (§19.3 lists the three that take a different shape), as are public media and open realtime rooms, and its deployment still fails. Android — no change; APK workflow green on the branch. Rust format check red (advisory) on `main` and on the branch; clippy not observable. No deployment, schema change, secret change or destructive operation was performed.

**Current project health — update 2026-11-10, second Phase 1 turn (same branch, not merged):** Android — the in-app updater is repaired in source as 1.0.75 and CI is green (unit tests, signed release build, release verification), but **no update has been installed on a device in any recorded session**, so the feature stays `IMPLEMENTED_UNVERIFIED`; the published app is still 1.0.74, with the signer defect of §19.4 #24. Rust backend — build and tests green on `2b30f1d`; sign-in is limited per account and password hashes can be upgraded. Cloudflare Worker — unchanged, and now known to have no sign-in limit at all. Phase 1 is **not** complete, and by the owner's decision nothing is merged until it is. No deployment, release, schema change, secret change or destructive operation was performed.

**Current project health — update 2026-11-10, third Phase 1 turn (pull request #89):** Rust backend — build and all tests green on `bef2644` (94 integration and 26 unit tests by source count). Phase 1 is finished there as the owner defined it (§33): limits count against the real connection, CORS is closed by default, the admin is a stored role, other users' e-mail addresses are hidden, media opens by exact key through any place that mentions it. That server is deployed nowhere by this work, and the published app does not use it. Cloudflare Worker — not changed by this work, not read again in this turn, and outside it by the owner's decision: public media, open realtime rooms, the authorization gaps of §19.1 and §19.3 and no rate limiting were all there when it was last read, and that is the server the app's users are on. Android — 1.0.75, the updater repair, is what the merge of pull request #89 releases; it has still never been installed on a device in any recorded session. Rust format check still red (advisory). No deployment, schema change, secret change or destructive operation was performed.

**Current project health — 2026-11-11:** Android — 1.0.75 released from `main` (`45d793a`); never installed on a device in any recorded session. Cloudflare backend, the one the app uses — its code is now in this repository (`worker/`), unchanged; it type-checks and bundles. **None of Phase 1 exists in it:** media is public, realtime rooms are open, the authorization gaps of §19.1 and §19.3 stand, there is no rate limit, and whether its sign-in secret is a published value is an open question (§27). Cloudflare has taken no new build since 2026-11-03 and is not connected to this repository; both are the owner's to fix, and nobody has seen the build log. Rust backend — green, fixed, and used by nobody. No deployment, schema change, secret change or destructive operation was performed.

**Current project health — 2026-11-11, evening:** Cloudflare backend — up at its address. Its build is connected to this repository (owner's report), and the first build from here starts with the merge of pull request #91: **its result is not recorded here** (§27 says how to read it). Still nothing of Phase 1 in it, and its sign-in secret is treated as public until the owner confirms the replacement. Its address did not answer for some minutes that evening, while the Worker carried another name (§27). Android — 1.0.75, unchanged; the merge of pull request #91 publishes the same version once more (§24 #30). `server/` — untouched and unused.

---

# Appendix A — Consolidated historical source-document digest

This appendix records the provenance of information removed from separate Markdown files. Full verbatim source text remains in Git history at the parent commit. Stale statements are kept as historical context, not current truth.

### A.1 `ARCHITECTURE.md` → §§4, 5, 16, 30, 31

Historical rationale: Kotlin/Compose for frame-perfect UI, Rust/tokio for low-latency state, JSON boundary with one wire model, UI never talks HTTP directly, one backend source of truth, server owns ordering/unread, client owns presentation, no offline mode at that time. Preserved latency budget: `POST /messages` ~30 µs, `GET /messages?limit=50` ~90 µs, WS fan-out ~25 µs, cold start ~15 ms — explicitly an unmeasured early estimate. Historical claim of camelCase and in-memory repositories is **stale**: current source uses snake_case and remote repositories. Historical migration plan steps 1–4 are now implemented; offline queue, push, and WebRTC evolved separately.

### A.2 `PARITY.md` → §§18, 20, 21, 22, 32

A 1.0.14 audit against `nchat-friends` v2.0.0: 19/19 screens cloned, 120 feature points reviewed → 67 ✅, 14 🟡, 39 ❌; visual layer complete, behavior partially local, platform layer absent at that time. Preserve its per-screen findings (chat list, conversation, group chat, message actions, calls, status, Discover, groups, profile/settings, auth, app shell) as a historical baseline. Its 14–29 item four-phase UI/platform plan is superseded by current source and §33. Caveats: “1:1” meant layout/copy/palette/motion, not real data; several inert reference rows were intentionally mirrored. Do not use its ❌ labels as current status.

### A.3 `SECURITY.md` → §§9, 12, 15, 19, 26, 27, 34

Preserved security content: release HTTPS-only, debug HTTP only, TLS termination in front of Rust, `wss://` derived from HTTP root; build-time backend address and no runtime switcher; `SecurePrefs` AES-256-GCM with Android Keystore, legacy plaintext/type coercion, graceful degradation, sign-out clears tokens/session/socket; PBKDF2 100k byte-compatible; JWT HS256 with `JWT_SECRET`/`NCHAT_SECRET` and ephemeral development fallback; Rust auth throttling 10/300 s; upload cap 100 MB; path-traversal validation; private Rust media with conversation membership or signed expiring links; 404 for strangers; admin env gate; permissive CORS; request spans omit query strings; public demo APK signing key; no E2EE, no device list/2FA, historically device-local blocking, no certificate pinning. Deployment checklist: set persistent `JWT_SECRET`, `NCHAT_ADMIN_EMAIL`, `PUBLIC_API_URL`, upload/rate variables, `NCHAT_DATA_DIR` off web root; terminate TLS; back up database + media; configure `X-Forwarded-For`/`X-Real-IP`. Historical statement that blocking is device-local in Android remains partly true but Worker/Rust behavior differs (§19).

### A.4 `UPDATE_SETUP.md` → §§15, 27, 34

Preserved update-signing migration procedure, pinned fingerprint, versioned release tag/asset URL, direct download vs Android DownloadManager fallback, browser release-page fallback, `apkUrls` mirror constraints (up to three, same exact signed APK, verified package/version/signing), release publication delay warning, and “never uninstall to work around a signing error without protecting local-only data.” The current workflow uses a public demo key; migration to private signing requires explicit authorization.

### A.5 `docs/AUDIT-1.0.39.md` → §§10, 11, 20, 24, 28, 29

Preserved realtime inventory and 1.0.39 fixes: socket never exits, immediate/capped 8 s backoff, token-aware 401 handshake, foreground wake, reconnect catch-up, typing expiry 6 s, 3 s fallback poll only while socket down, visible connection pill, incremental event application, and open to-dos. Historical P3 claim that incoming calls never ring is stale; current `CallRepository`/`NChatApp` handle `call:incoming`. Historical P4 asks for `handleEvent` unit tests and API latency summary — still technical debt.

### A.6 `docs/BACKEND-WIRING.md` → §§8–14, 20, 24

Preserved rule: a route is wired only when a real user action or handled socket event reaches it; a screen is real only when server-backed. Preserved route-to-app map: auth/users/friends/messages/groups/status/privacy/media/calls and realtime events, including the deliberate `GET /groups/:id/members` no-caller decision and operator-only `/admin`. Preserved 1.0.40/1.0.41 call signaling/WebRTC notes, 1.0.43 local store/connectivity rules, 1.0.45 voice-note rules (`type=voice`, disk before network, never post `file://`, waveform in `thumbnail_url`), 1.0.46 message preview/delete/reply/reaction/forward rules, 1.0.47 authenticated media playback rules, 1.0.48 gesture ownership/upload progress, and 1.0.50 deliberately local drafts/starred/in-chat search. Some “fixed/uncalled” labels are stale after 1.0.74; current source and §8 govern.

### A.7 `docs/WHATSAPP-PARITY.md` → §§17, 18, 20, 21, 32

Preserved 1.0.48+ parity table and wave history: text/ticks/edited, reply, reactions, forward, delete, in-chat search, multi-select, starred, drafts, photo pager, voice speed, real waveform/scrub/lock/cancel, typing/recording, text formatting, pinned message, message info, camera, location, media index, disappearing/view-once marked missing/server-blocked; groups create/rename/roles/voice calls/mentions/private reply; chat list filters/archive/swipe/notifications/background call; wallpaper/storage; E2EE/multi-device/backup missing. Waves 1.0.49–1.0.68 preserved in §20. The “Next 1.0.57 group video” item is still not implemented.

### A.8 `eagle-x.md` → most sections and Appendices B/C

The former “whole story” document described intent, design system, version history, feature cost, build/sign/release contract, hard-won lessons, performance rules, reference component status, roadmap, and working agreement. Its header claimed version 1.0.68 and no tests/push/offline DB; those claims are stale. Still-binding content is preserved in §§4–17, §20, §24, §27, §30–32 and Appendices B/C. Historical deviations: Rust timestamps strictly increasing; realtime rooms process-local; media objects are files. Hard-won Compose/Kotlin/icon/verification lessons and performance rules are in Appendix C; exact palette and row anatomy in §17; working agreement in Appendix C. It also printed the public demo keystore password and told future agents to `git rm .ci/last-failure.log`; neither is carried forward as a secret or instruction. The password is already public but is deliberately omitted here, and the stale CI log is retained as a historical artifact rather than deleted; current GitHub Actions results are authoritative.

### A.9 `server/README.md` → §§4, 5, 7, 25–28, 34

Preserved run instructions, `0.0.0.0:8080`, `GET /health`, TLS proxy requirement, backup guidance, environment table, schema bootstrap warning (“`CREATE IF NOT EXISTS` is not a migration system”), WebSocket personal-room rule, process-local Hub limitation, private media default, and “no E2EE” statement.

### A.10 Backend repository documentation (all 11 files read; none deleted)

All 11 project-owned Markdown files in `cybereagle472/nchat-friends` were read end-to-end on 2026-11-09 and checked against the source. Their combined content digest for this audit was `dcb1b44a3ea0c2e6a8bce2945f5e0764a373f45ef30dc5a5dcc3f1f9c2fef3a6`; the nine main-repository source files’ combined digest was `b41168d674e049fc2d546df89913975131d91b5bc8162d6bb237de9c5385a742`. These files are outside the authorized `NChat-kotlin` deletion scope and remain intact. The separate MIT `LICENSE` is not Markdown and was also left untouched.

| Source | Still-relevant content preserved here | Current verification / caveat |
|---|---|---|
| `.github/ISSUE_TEMPLATE/bug_report.md` | bug report fields: steps, expected behavior, screenshots, device/OS/browser or APK version, context | Preserved in §29 reporting guidance |
| `.github/ISSUE_TEMPLATE/feature_request.md` | feature request fields: problem, proposed solution, alternatives, context | Preserved as reporting/planning guidance |
| `.github/PULL_REQUEST_TEMPLATE.md` | summary/type/test checklist, screenshots, typecheck/build/lint/backend-typecheck/manual gates | §28; **`npm run lint` gate is currently broken** because ESLint is not installed |
| `APP_DESCRIPTION.md` | user-facing product intent: 1:1/groups, text/photo/video/voice/docs, reactions/reply/forward/edit/delete, calls, 24 h status, friends, notifications, privacy, clean UI; project developed by Muhammad Nasir | Marketing claims of “disappearing messages”, “secure”, and always-available notifications are **not current source evidence**; see §§13, 15, 19, 21 |
| `CONTRIBUTING.md` | owner/author attribution; fork from `main`; setup with `.env.example`, `npm install`, `npm run dev`; service-layer rule; strict TypeScript; report device/browser; respectful conduct | Frontend service layer is verified; README badge claiming React 19 is stale |
| `README.md` | MIT license and owner attribution; high-level architecture; Cloudflare Workers/D1/R2/DO; setup guides; Capacitor Android wrapper; feature categories; development commands | React 19/Radix/shadcn, disappearing messages, real push, “production-grade”, and “fully self-hosted” claims are stale or unverified. Current package uses React 18.3.1 and no Radix runtime; source has no disappearing-message or E2EE implementation |
| `CLAUDE.md` | comprehensive project history: generated prototype origins, Supabase→Cloudflare migration, auth/session cache-first rebuild, messaging/voice/status/group/call/privacy/profile/performance work, 48 unused shadcn/Radix primitives removed, packages 306→173; offline-first IndexedDB queue, one WS per active room, service singletons, `types.ts`, Tailwind without component library; `VITE_API_URL`/VAPID/GIPHY and Worker secrets; Workers Builds settings; build-commit stamp; `-webkit-backdrop-filter` before standard; glass entrance animations on wrappers; Retry reruns historical commit; median.co wrapper is not this repo’s APK; `npm run lint` broken; `apk.yml` never run; live visual verification limits | React 19 and “all features live end-to-end” claims are stale; `gh run list --workflow=apk.yml` returned `[]`; Workers Builds currently fail at `616a9e6`. Preserved in §§2, 4, 5, 19, 24, 27, 28, 32 |
| `TESTING_CHECKLIST.md` | login/session sanity, groups, privacy, two-device voice/video calls, profile-preview journeys; expected-vs-actual and account/privacy-setting failure report | Fully preserved in §29; checklist execution evidence is absent |
| `worker/README.md` | Supabase→D1/Auth/Realtime/R2/Worker mapping; CLI setup, secrets, deploy, local dev, health/signup/`/users/me` smoke test; API surface; optional TURN/VAPID secrets | Its “only auth/profile services migrated” list is contradicted by all 11 current `src/services/*.ts` modules and App imports; referenced `disappearingService`, `encryptionService`, and `pushNotificationService` do not exist in current source. Preserved in §§4, 27 |
| `worker/SETUP_GUIDE.md` | prerequisites; install/login; D1/R2 creation; migration 0001/0002 scripts; secret generation; first deploy; `PUBLIC_API_URL` and `VITE_API_URL`; curl smoke tests; local `wrangler dev`; custom domain; dashboard data locations; troubleshooting; command cheat sheet | Branch-specific `arena/940244a7-nchat-friends` instruction is historical; migration scripts omit 0003–0005; `wrangler.dev` port 8787. Preserved in §§25–27 |
| `worker/DASHBOARD_SETUP_GUIDE.md` | dashboard-only D1/R2 creation, Workers Builds Git integration, `JWT_SECRET`, `PUBLIC_API_URL`, SQL console, bindings verification, `/health`, frontend wiring, deployment notes | Branch-specific `arena/940244a7-nchat-friends` instruction, “21 tables total” (actual union 22), and “only 0001/0002” are stale. It contains a ready-made static JWT secret example; the value is intentionally **not reproduced** here and must be treated as exposed. Preserved in §§15, 25, 27 |

**Preserved hard-won backend rules:** two Workers Builds projects (frontend root `/`, build `npm run build`; backend root `worker`, empty build command; both deploy `npx wrangler deploy`; production branch `main`); `npx wrangler preview` is not a deploy command; a Retry rebuilds the historical commit; `__BUILD_COMMIT__` in Settings → About verifies deployment freshness; production Lightning CSS drops the standard `backdrop-filter` if it is written before `-webkit-backdrop-filter`; entrance animations belong on a wrapper, never on the element with `backdrop-filter`; do not reintroduce shadcn/Radix primitives; third-party median.co wrapper screenshots are not evidence about this repository’s APK.

---

# Appendix B — Condensed version history

Version codes are from historical `eagle-x.md`; current manifest is 1.0.74 / code 82.

| Version | Code | Principal change |
|---|---|---|
| 1.0.1 | 62 | glass surfaces, empty states, avatar gradients, day separators, message state icons |
| 1.0.2 | 66 | Discover, status ring/viewer, History; tab-switch regression introduced |
| 1.0.3 | 70 | groups list/create/info/chat, group call overlay |
| 1.0.4 | 72 | voice recorder gesture, waveform, playback |
| 1.0.5 | 75 | message actions, reply/forward/copy/delete/react |
| 1.0.6 | 78 | audio/video call overlay, PiP-style minimize, controls |
| 1.0.7 | 82 | profile screens, image cropper, settings sections |
| 1.0.8 | 84 | update checker, version manifest, FileProvider install |
| 1.0.9 | 88 | forward dialog, status viewers, header actions |
| 1.0.10 | 90 | group call wiring, profile repository, cropper polish |
| 1.0.11 | 94 | settings profile pane |
| 1.0.12 | 20 | auth screen, profile setup, local session, logout |
| 1.0.13 | 21 | named group typing, sender avatars, tab-switch performance fix |
| 1.0.14 | 22 | layout sweep, call-history rows, shared gutters |
| 1.0.15 | 23 | resume marker, jump-to-latest, media viewer, edit, toasts |
| 1.0.16 | 24 | privacy/notifications/blocked settings panes |
| 1.0.17 | 25 | composer state hoisted, chat long-press menu |
| 1.0.18 | 26 | OkHttp transport, refresh rotation, realtime socket, remote repositories |
| 1.0.19 | 27 | deployed backend, demo data removed, attachments/status/privacy/avatar/call records |
| 1.0.20 | 28 | Coil renders media/avatars |
| 1.0.21 | 29 | backend address moved to Gradle config |
| 1.0.22 | 30 | security/privacy pass: Keystore, throttling, upload cap, path traversal, streaming |
| 1.0.23 | 31 | photo compression/thumbnails, chat cache, private Rust media, server switcher removed |
| 1.0.24 | 32 | crash report screen and diagnostic logging |
| 1.0.25 | 33 | defensive SharedPreferences type reads fix launch crash |
| 1.0.26 | 34 | ApiLog, Sync check, visible reload errors, profile photos wired |
| 1.0.27 | 35 | full Discover data, server user search, sent requests, account audit |
| 1.0.28 | 36 | status photo/viewers/mute and real group roster wired |
| 1.0.30 | 38 | real AAC voice messages and playback |
| 1.0.31 | 39 | non-destructive device-local blocking |
| 1.0.32 | 40 | synchronous token save fix, session-lost UI, settled-empty diagnosis |
| 1.0.33 | 41 | recover conversations from message history |
| 1.0.34 | 42 | account isolation for chat state |
| 1.0.35 | 43 | local/server history merge, optimistic reconciliation, retry/failure states |
| 1.0.36 | 44 | persistent outbox and group read events |
| 1.0.37 | 45 | UUID `client_message_id` fixes duplicate-send bug |
| 1.0.38 | 46 | friend graph retries/error UI, web media URL fallback, real video playback |
| 1.0.39 | 47 | resilient socket, reconnect resync, typing expiry, fallback poll, connection pill |
| 1.0.40 | 48 | real call signaling, status view recording, recording events, correct group typing sender |
| 1.0.41 | 49 | WebRTC media, offer/answer/ICE, TURN, real video surfaces, timeouts |
| 1.0.42 | 50 | friend graph cache and chat-list reconciliation |
| 1.0.43 | 51 | durable per-account message cache, NetworkMonitor, offline behavior |
| 1.0.44 | 52 | continuously mirrored chat/group lists and trust guards |
| 1.0.45 | 53 | real voice waveform, offline clip queue, correct `voice` type |
| 1.0.46 | 54 | kind-aware previews, replies, tombstone deletes, reactions/forwarding fixes |
| 1.0.47 | 55 | authenticated media playback, audio magic-number checks, duplicate icon fix |
| 1.0.48 | 56 | upload progress, one-owner gesture/seek behavior |
| 1.0.49 | 57 | swipe reply, double-tap ❤️, voice playback speed |
| 1.0.50 | 58 | in-chat search, multi-select, starred, drafts, photo pager |
| 1.0.51 | 59 | system notification channels, inline reply, deep link, POST_NOTIFICATIONS |
| 1.0.52 | 60 | text formatting, swipe archive/mark-read, archive sheet, filters, pinned message, message info |
| 1.0.53 | 61 | camera capture and location sharing |
| 1.0.54 | 62 | @mentions and private reply |
| 1.0.55 | 63 | storage manager and per-chat media/links/docs |
| 1.0.56/57 | 64/65 | group voice mesh, perfect negotiation, worker-aligned group-call events |
| 1.0.58 | 66 | FCM-less background foreground service |
| 1.0.59 | 67 | self-view black fix, screen-on call fix, disconnect timer fix |
| 1.0.60 | 68 | notification photos, event alerts, filter row, header truncation, update sheet, battery prompt |
| 1.0.61 | 69 | chat list two-line grid, group sender preview |
| 1.0.62 | 70 | notification deep links to exact message/call, unread badge race fix |
| 1.0.63 | 71 | background call ring, Decline receiver, missed-call ownership |
| 1.0.64 | 72 | full-screen update page, mention-aware notifications |
| 1.0.65 | 73 | chat wallpapers, group sender name once per run |
| 1.0.66 | 74 | Groups/Status list grid and empty states |
| 1.0.67 | 75 | emoji picker (~300 emoji, six groups) |
| 1.0.68 | 76 | complete status text/photo/video composer and viewer |
| 1.0.69 | — | release marker commit `d1be4f5d16`; subsequent QA/profile/onboarding work |
| 1.0.70–1.0.73 | — | release/QA iterations around profile setup, onboarding/chat relationships, APK signing, update flow; see §32 commits |
| 1.0.74 | 82 | system DownloadManager fallback for in-app APK update timeouts; current `version.json` |
| 1.0.75 | 83 | in-app update repair: signer lookup on Android 9/10/13, a look for a release when the app returns to the foreground, the install-permission step continues by itself, clearer failures. **On the Phase 1 branch only — not merged, not released** (2026-11-10) |

---

# Appendix C — Hard-won rules and working agreement

**Compose / Material 3:** `LinearProgressIndicator` requires the lambda `progress = { … }` overload; no `DropdownMenu(containerColor=…)`; no color parameters on `Slider`; avoid `animateDpAsState` on nullable `Dp`; `withTransform` is `DrawScope`-only; split chained `clip`/translucent `background`/`border`/`shadow` modifiers to avoid white stripes; never unmount the node that received a touch before the gesture completes.

**Icon names:** use `AutoAwesome` not `Sparkles`, `Email` not `AtSign`, `HowToReg` not `UserCheck`, `PersonRemove` not `UserMinus`, `Groups` not `Users`, `History` not `Schedule`. Known-good icons include `OpenWith`, `RotateRight`, `ZoomIn`, `ZoomOut`, `Close`, `Check`, `ChatBubble`, `Visibility`, `VisibilityOff`, `Info`, `CameraAlt`, `Logout`, `Mic`, `Call`, `Videocam`, `MoreVert`, `ArrowBack`.

**Kotlin:** do not name a private enum/state holder the same as a composable; after changing a composable signature grep every call site; unused imports are not errors but cleanup scripts must preserve `getValue`/`setValue` and `as` aliases; regex patch scripts must be checked for duplicated blocks and brace balance.

**Verification:** no reliable local Gradle build in this sandbox; a green GitHub Actions run is the source of truth. Tree-sitter can catch syntax/braces but not unresolved imports. `.ci/last-failure.log` is stale on green runs; CI bot `[skip ci]` pushes can require `git pull --rebase`.

**Rust CI (added 2026-11-10):** `backend.yml` runs only when `server/**` or the workflow changes. Its format and clippy steps are `continue-on-error`, so their step conclusion is always `success` — read the check-run annotations instead. On a red run the workflow commits `server/.ci/last-failure.log` to the branch with `[skip ci]`: `git pull --rebase` before the next push, read the log there, and delete it in the change that fixes the build. `cargo test` stops at the first failing test target, so a red run says nothing about the targets after it. A green run leaves no log that can be read from this sandbox.

**Test-first for authorization (added 2026-11-10):** push the test alone and let CI show it failing, then push the fix. A test that has never been seen to fail proves little, and here it is also the only way to learn that the code compiles. Read the client before trusting a fix: the first signal-relay fix protected the keys the server writes, while the Android client reads the same fact under other spellings (§19.3 #13).

**Toolchains and supply chain (added 2026-11-10, after an incident):** never download or run a compiler, formatter or package from an unofficial mirror to make up for a missing local toolchain — not even inside a home-made sandbox. On 2026-11-10 an agent that could not reach the official Rust hosts fetched a Rust toolchain from a third-party GitHub mirror whose origin could not be verified, and ran it on a throwaway project. The isolation it had built was not sound: the restricted account it used could have become `root`, and the environment held a GitHub token. An audit found no sign of misuse; everything was removed; nothing from that toolchain reached the repository; the owner was told and advised to reconnect GitHub so that the token is replaced. The rule: if the official source is unreachable, the tool is unavailable. Write the tests, check syntax with tree-sitter, and let CI compile (ADR 013).

**Updater (added 2026-11-10):** ask `getPackageArchiveInfo` with `GET_SIGNATURES | GET_SIGNING_CERTIFICATES` on Android 9+ — the new flag alone returns no signer on Android 9, 10 and early 13 (`signerLookupFlags`; do not “simplify” it). An update is carried out by the installed version, so a repair to the updater only helps from the following release. A notice on the update page is either a step or an error: never print a step in red. The update manifest goes live minutes before its APK.

**Platform behaviour without a device (added 2026-11-10):** read the platform's own source at the exact release tags (`aosp-mirror/platform_frameworks_base` through the GitHub contents API with `Accept: application/vnd.github.raw`), cite the tags, and say plainly that it is source reading. Vendor builds can differ.

**Tests that prove a limit (added 2026-11-10):** a test for “this expensive thing is refused” must assert the cheap decision first, so that a broken guard fails the test instead of running the expensive thing in CI. Do not make such a test fail on purpose.

**Rate-limit keys (added 2026-11-10):** nothing a client can write belongs in the only key of a limit. `X-Forwarded-For` is client-written unless a trusted proxy replaces it.

**Media keys (added 2026-11-10, third turn):** a media key is text, exactly as an upload returned it (`media_attachments.file_path`). The file system reads `a//b` and `a/./b` as `a/b`; never serve a file under a spelling the database does not hold. A check on what may be *stored* has to find a key the same way the read rule finds it (`instr` on both sides), or one of the two can be stepped around.

**Limits and what is already stored (added 2026-11-10, third turn):** a new limit on input also refuses the request that undoes older data — a reaction longer than 32 characters can no longer be taken back, because taking back sends the same text. When adding a limit, look at the undo path. And do not put a limit on sign-in input that sign-up did not have: accounts made before it would be locked out.

**Rust server internals (added 2026-11-10, third turn):** `Db::with` locks one pooled connection for the length of its closure. Never call `state.db.with`, or anything that does (`access::can_read`, `all_users_exist`), inside another `with`: it can wait on itself. Collect what is needed, leave the closure, then make the next call. Integration tests of one file run as threads of one process: do not call `std::env::set_var` in a test body — another thread may be reading the environment. `tests/phase1_remainder.rs` configures each server through `app_with(|state| …)`, and writes the one variable it needs once, before the first server is built (`name_an_admin_address`).

**Tests first when the tests need new settings (added 2026-11-10, third turn):** a tests-only commit has to compile, or CI shows a build error instead of failing tests. First a commit that adds the fields and builder methods the tests name and changes no behaviour (`13b2be4`), then the tests (`6335e5d`), then the code. `cargo test` stops at the first failing test file, so new tests belong in the file that sorts last, or the files after it are not run in the red run.

**When the sandbox is re-created in the middle of a task (added 2026-11-10, third turn):** it happened twice. Afterwards the files are as they were left, but the local branch points at the commit the session branched from and `/tmp` is empty, so `git status` shows every earlier commit of the session as uncommitted change. Recover with `git fetch origin <branch>` and `git reset FETCH_HEAD` — a mixed reset; never `--hard` and never `checkout`, both destroy the uncommitted work — then compare `git status` with what was uncommitted before. Settings made in `.git/config` during the session, such as the branch's upstream, are gone as well. Keep nothing that matters only in `/tmp`.

**Which backend, and where its code is (added 2026-11-11):** before any backend work, establish two things and say them to the owner in one plain sentence each: which backend the app's users are on, and whether its code is in the repository being worked in. If it is not, stop there. On 2026-11-10 this file already said that the Worker was the deployed backend and that its code was elsewhere; the work went into the Rust backend anyway, because it could be tested here, and the question was put to the owner late and as a multiple choice whose consequence the owner did not see. Three turns of fixes reached no user.

**Words (added 2026-11-11):** “the Rust server”, “the Worker”, “Phase 1 in this repository” told the owner nothing — the owner asked whether Rust has a built-in server. Say what the app talks to, where that thing's code is, and whether a change gets to users. A report that has to be explained afterwards was the wrong report.

**A guide never prints a usable secret (added 2026-11-11):** the old dashboard guide offered a ready-made `JWT_SECRET` to paste, in a public repository. Whoever followed it has a public secret. Tell the owner how to make a value; never supply one — not in a file, not in a chat.

**Green in GitHub is not live on Cloudflare (added 2026-11-11):** code on `main` and code that runs are two things. For 23 commits the old repository's `main` moved while every Cloudflare build failed. Before saying that something reached users, look at the Cloudflare check on the commit, and ask the owner to confirm in the app.

**Say what an action breaks, not only what to keep (added 2026-11-11, evening):** the setup instructions said twice that the Worker keeps its name. They did not say “do not rename it — the app stops working”. The owner renamed it, and the address the app uses did not answer until the name was back. When the owner is about to work in a console, name the few actions that do damage — rename, delete, re-create — and say what each one breaks.

**A question the owner cannot answer is the agent's wording problem (added 2026-11-11, evening):** “was the ready-made `JWT_SECRET` used?” went unanswered several times and was then misunderstood twice. What worked: first “nothing is broken”, then one picture — a lock that works, whose key a public guide had printed — then three plain cases to choose from. Every longer explanation before that made it worse.

**Count the cost of advice before giving it (added 2026-11-11, evening):** “replace the secret, everyone signs in once more” was said several times before anyone looked whether a forgotten password can be recovered. It cannot. Look up what an action costs the users first, and say it in the same breath as the advice.

**A probe needs a new address each time (added 2026-11-11, evening):** the page-fetch tool reaches the live backend, which `curl` in the sandbox cannot. A second fetch of the same address gave the earlier answer after the state had changed, and for a moment that looked like a rename that had not been undone; a fetch with a new query string showed the change. Whether the tool or Cloudflare was behind was not settled. A new query string on every probe, and the doubt does not arise.

**Ask for the settings before explaining the failure (added 2026-11-11, evening):** the agent named a likely cause for the failed builds — a work branch as production branch — before the owner had read the settings out. The branch was `main`. What the owner reports is the only view of the dashboard there is: ask for it first, and write it down as reported, with the date. That evening only part of it was written down, and the rest could not be put into this file afterwards.

**Performance/layout:** static backgrounds; tab switching is a composition swap; no per-row entrance animations or shadows; nav affordances ≤150 ms; stable keys and hoisted `LazyListState`; derived lists in `remember(data,key)`; one weighted flexible child per row; single-line tokens/ellipsis; fixed leading/trailing columns; ask what happens at 1.3× font scale on a 360 dp screen.

**Row anatomy:** three lines max; fixed 44–56 dp avatar and 28–32 dp trailing actions; `heightIn(min=…)`; shared 12/16 dp gutters and 8 dp spacing; exactly one shrinking child; never let time/duration/pill wrap.

**Working agreement:** fidelity to the reference where intentional; one version bump per batch; bump `app/build.gradle` and `version.json` together; push, wait for green CI, verify release asset; keep `agent.md` current in the same change that discovers a hard rule; never claim compilation without green CI.

---

# Appendix D — Source-document removal ledger

After verifying that still-relevant content is preserved above, these nine project-owned Markdown files in `NChat-kotlin` are removed by this Phase 0 change. They are recoverable from Git history. No dependency/vendor documentation, generated artifacts, third-party package docs, legal files, source code, configuration, database files, or images are deleted. Files outside this repository, including all `nchat-friends` Markdown files, are untouched.

| Removed file | Consolidated into |
|---|---|
| `ARCHITECTURE.md` | §§4, 5, 16, 30, 31; Appendix A.1 |
| `PARITY.md` | §§18, 20–22, 32; Appendix A.2 |
| `SECURITY.md` | §§9, 12, 15, 19, 26, 27, 34; Appendix A.3 |
| `UPDATE_SETUP.md` | §§15, 27, 34; Appendix A.4 |
| `docs/AUDIT-1.0.39.md` | §§10, 11, 20, 24, 28, 29; Appendix A.5 |
| `docs/BACKEND-WIRING.md` | §§8–14, 20, 24; Appendix A.6 |
| `docs/WHATSAPP-PARITY.md` | §§17, 18, 20–22, 32; Appendix A.7 |
| `eagle-x.md` | most sections; Appendices A.8, B, C |
| `server/README.md` | §§4, 5, 7, 25–28, 34; Appendix A.9 |

Legal/security/compliance-relevant content from `SECURITY.md`, `UPDATE_SETUP.md`, and backend setup guides is preserved above; the MIT `LICENSE` in `nchat-friends` is outside the authorized repository and remains intact.

---

# Appendix E — Chronological change and handover log

### 2026-11-09 — Phase 0 discovery and permanent memory

- **Task:** Inspect latest NChat repositories, map architecture/features/security, create `agent.md`, consolidate Markdown, produce competitor comparison and roadmap, establish verification baseline. No application code changes.
- **Agent:** Arena.ai Agent Mode.
- **Start commit:** `d87b70302fbacff185e8f5c829fce03ee3ef7595`.
- **End commit:** `f45480678630810eff1a525469d83d1feca0021f` (substantive Phase 0 commit; the following commit is metadata-only and records this hash in `agent.md`).
- **Files modified:** `agent.md` added; nine project-owned `.md` files removed (Appendix D); transient `.github/scripts/__pycache__` removed. No source/config/database/API/deployment changes.
- **Database changes:** none.
- **API changes:** none.
- **Tests executed:** Python APK-verification unit tests; Worker TypeScript typecheck; web frontend typecheck/build; GitHub check-run/workflow queries; source/route/schema parsers.
- **Test results:** Python 7/7 OK; Worker typecheck exit 0; frontend typecheck/build exit 0; Android main CI success; Rust CI success on prior commit, not HEAD; Cloudflare Workers Builds failed at backend main head.
- **Known limitations:** no local Java/Gradle/cargo; no Cloudflare dashboard logs; no real devices/emulator/FCM/TURN/staging DB; no production deployment or destructive operations; no E2E/manual/load/security regression tests executed.
- **Remaining work:** Phase 1–11 roadmap in §33.
- **Next recommended task:** With explicit go-ahead, create a local/staging authorization regression suite and begin Phase 1 with Cloudflare private media + WebSocket room authorization. Do not proceed with production changes, secret rotation, or deployment without authorization.

### 2026-11-10 — Phase 0 baseline merged to main

- **Task:** Make the permanent `agent.md` handover document available on `main` as requested, without switching to or directly pushing to `main`.
- **Agent:** Arena.ai Agent Mode.
- **Start commit:** `e2ca5c2685ae29d8e86a6d3011a0b7918262f768` (active session branch head after Phase 0).
- **End commit:** `a867fdd881740889ee153013323072c1ebb8ea79` (`main` merge commit for PR #87).
- **Files modified:** documentation-only `agent.md` metadata/evidence update on the session branch; the earlier nine Markdown removals are included in the merge. No source/config/database/API/deployment changes.
- **Database changes:** none.
- **API changes:** none.
- **Tests executed:** PR #87 Android APK workflow and Rust backend workflow checks; `git show origin/main:agent.md`; exact 36-section/one-status-per-feature verification retained from Phase 0.
- **Test results:** PR #87 Android `build` success (58 s); Rust `Build and test` success (1 m 3 s); PR `MERGED`; `agent.md` present on `main`; session branch still active and clean at its Phase 0 head.
- **Known limitations:** no local Java/Gradle/cargo; no Cloudflare dashboard logs; no real devices/emulator/FCM/TURN/staging DB; no production deployment or destructive operations; no E2E/manual/load/security regression tests executed.
- **Remaining work:** Phase 1–11 roadmap in §33.
- **Next recommended task:** Future agents should read `agent.md` from `main` (or the active session branch) completely, verify the latest commit, then proceed only with explicit authorization for Phase 1 security work.

### 2026-11-10 — Phase 1 (critical security), Rust backend half

- **Task:** Phase 1 of §33 on the Rust backend, after the owner's go-ahead: authorization regression tests first, shown failing in CI; then the fixes; then green CI; then this handover. Worker-side fixes, Android changes and workflow changes were out of scope.
- **Agent:** Arena.ai Agent Mode.
- **Start commit:** `ec0f86cd2899eac3fa3ad5885f3b8442a6e946cc` (`main` after PR #88).
- **End commit:** `a1d23985852abfe66e47f0004cb01c387625560f` on `arena/56647832-nchat-kotlin` — the last commit that touches `server/`; the commits after it change only `agent.md`. Not merged; no pull request opened.
- **Files modified:** `server/tests/authz.rs` (new, 45 tests); `server/src/privacy.rs`; `server/src/routes/{calls,friends,group_calls,groups,media,mod,status}.rs`; `agent.md`. The workflow committed `server/.ci/last-failure.log` twice (red runs); both copies were removed again.
- **Database changes:** none. `server/schema.sql` untouched; no migration.
- **API changes:** no route added, removed or renamed. Behaviour: the refusals listed in §8 (Phase 1 bullet) and §19.3, and `email` no longer appears in group member lists or group objects. Decisions taken: a status is visible under the stricter of its own audience and the author's account setting, never across a block, and to its author only when the audience cannot be evaluated (§9 item 11); a refused status view answers 404, not 403; a signal for a call that has ended answers 200 and is not relayed; a member removed from a group may still decline or leave a call they are in, but neither sends nor receives its signalling. All of this is deliberate drift from the Worker (ADR 002 note).
- **Tests executed:** GitHub Actions only — the Rust backend workflow (`cargo build --all-targets`, `cargo test`) and the Android APK workflow, on every push. Locally only a tree-sitter syntax check, which is not compile evidence.
- **Test results:** red by design on the two tests-only commits (`22371ff`: 27 of 42 `authz` tests failed; `17c4c7f`: 4 of 45), green after the fixes (`ccd83fe` run `42791596474`, `a5cd751` run `42792659202`, `a1d2398` run `42794684951`). At the end commit 63 tokio integration tests and 16 unit tests are defined and `cargo test` exits 0. APK workflow green on every push.
- **Known limitations:** the repository's Rust code was never compiled or tested locally; green CI logs cannot be read from the sandbox, so the pass counts of green runs come from the source, not from a log; the format check fails (advisory) on `main` and here, and clippy's result cannot be observed; the Worker was read, not executed; no device or end-to-end test. One process failure of this turn is recorded in Appendix C (toolchains and supply chain).
- **Remaining work:** the Worker half of Phase 1 (status table in §33); items 6–8; finding #23 and the residual risks in §19.3; merging the branch.
- **Next recommended task:** port the checks to the Worker in `nchat-friends`, test-first, with `server/tests/authz.rs` as the specification; get the owner's decisions on other users' e-mail addresses in API responses and on §19.3 #23.

### 2026-11-10 — Phase 1, second turn: in-app updater repair (Android 1.0.75) and sign-in hardening (Rust)

- **Task:** the owner's message concerned an in-app update system and a merge to `main` (its wording was not kept). Answered first: the work is in `NChat-kotlin` only; Phase 1 is not complete; an updater has existed since 1.0.8 and was found defective, so it is repaired rather than built a second time. Then the owner's decisions: merge only when all of Phase 1 is finished; updates stay optional (§33; ADR 016, 017). Work: repair the updater, then continue Phase 1 on the Rust backend.
- **Agent:** Arena.ai Agent Mode.
- **Start commit:** `e2709bd` on `arena/56647832-nchat-kotlin` (13 commits above `main`, `ec0f86c`).
- **End commit:** `2b30f1d9f0da08c54fa055efc1ce7c37d062fe0f` — the last commit that touches code; later commits change only `agent.md`. Not merged; no pull request — the owner tied both to the completion of Phase 1.
- **Files modified:** Android — `core/update/{AutoUpdater,ApkDownloader,UpdateSignerPolicy}.kt`, new `core/update/UpdateCheckPolicy.kt`, `feature/update/UpdateGate.kt`, `MainActivity.kt` (one call in `onResume`); tests `core/update/{ApkDownloaderTest,UpdateSignerPolicyTest}.kt` and new `UpdateCheckPolicyTest.kt`; `app/build.gradle`; `version.json`. Rust — `server/src/{password,lib,main}.rs`, `server/src/routes/auth.rs`, new `server/tests/auth_hardening.rs`. `agent.md`.
- **Database changes:** none. Password hashes are rewritten only if an operator raises `NCHAT_PBKDF2_ITERATIONS`, one account at a time, at sign-in.
- **API changes:** no route added, removed or renamed. `/auth/login` already answered 429 per claimed address; it now also answers 429 per account, whatever address the attempts claim to come from. New settings `NCHAT_AUTH_ACCOUNT_RATE` and `NCHAT_PBKDF2_ITERATIONS` (§26). Android: `versionCode` 83, `versionName` 1.0.75; nothing changed in how the app talks to the server.
- **Tests executed:** GitHub Actions only, both workflows on every push; `python3 -m unittest` for the release scripts, locally. Before pushing Rust, a tree-sitter syntax check (not compile evidence); nothing comparable for Kotlin.
- **Test results:** red by design on `6bc65dc` (Android, 1 of 58) and `6eee8c6` (Rust, 2 of 6 in `auth_hardening`); green on `5091dbb`, `8a506c8`, `6eee8c6` (Android) and on `2b30f1d` (both workflows). By source count: 67 Android JVM tests, 69 Rust integration tests, 20 Rust unit tests.
- **Known limitations:** nothing was installed or run on a phone or an emulator — the updater's defect was found by reading Android's source, and its repair is untested where it matters. The Compose changes in `UpdateGate.kt` have no test. 1.0.75 exists only on the branch: phones keep 1.0.74 until the merge, and the update to 1.0.75 is itself carried out by 1.0.74. The per-account sign-in limit can be used to keep someone from signing in on a new device for a few minutes. Green CI logs cannot be read from the sandbox; format and clippy results are not observable.
- **Remaining work:** §33, “What ‘all of Phase 1’ still needs”; the unfixed lists in §19.3 and §19.4.
- **Next recommended task:** the Worker half, in a session on `nchat-friends`, with `server/tests/authz.rs` and `server/tests/auth_hardening.rs` as the specification. If the owner reports another failed update, get the exact message and the Android version first.

### 2026-11-10 — Phase 1, third turn: the rest of item 7, e-mail addresses, shared media (Rust); pull request #89

- **Task:** after the owner's answers (§33, third turn): finish the small remaining parts of Phase 1 in this repository — the rest of item 7, hide other users' e-mail addresses, fix §19.3 #23 — then merge the branch. `nchat-friends` is outside this work.
- **Agent:** Arena.ai Agent Mode.
- **Start commit:** `76c9e40` on `arena/56647832-nchat-kotlin` (the `agent.md` commit of the second turn).
- **End commit:** `bef2644eaaabf6cfe337bae8e8481c9289689e80` — the last commit before this `agent.md` commit; it only removes a CI log. The last commit that changes code is `e0f3b5afbcb6a657c2c094848d586d813693ce57`. Pull request #89 to `main` was open with green checks when this entry was written; the merge follows this commit (`gh pr view 89`).
- **Files modified:** `server/src/{error,lib,main,models,ratelimit}.rs`; `server/src/routes/{mod,auth,admin,users,media,messages,groups,status,friends,calls,group_calls}.rs`; new `server/tests/phase1_remainder.rs` (25 tests); `agent.md`. The workflow committed `server/.ci/last-failure.log` twice (red runs); `bef2644` removed it. No Android file.
- **Database changes:** no schema change, no migration. `users.is_admin`, an existing column, is written at start-up when `NCHAT_ADMIN_EMAIL` is set.
- **API changes:** no route added, removed or renamed (72). New answers and removed fields: §8, third-turn bullet. New settings: `NCHAT_TRUSTED_PROXIES`, `NCHAT_AUTH_ADDRESS_RATE`, `NCHAT_SEND_RATE`, `NCHAT_CONTACT_RATE`, `NCHAT_CORS_ORIGINS`; `NCHAT_ADMIN_EMAIL` changed its meaning (§26, §27). All of it is deliberate drift from the Worker.
- **Tests executed:** GitHub Actions only — the Rust and the APK workflow on every push up to `bef2644`, and the Rust workflow once more for the pull request. Locally a tree-sitter syntax check of each changed Rust file, and reading (§36).
- **Test results:** red by design twice (`phase1_remainder`: 22 of 24 failed on `6335e5d`, 23 of 25 on `899879f`), green on the first build of the code: Rust runs `42903011159` (`e0f3b5a`), `42903567155` (`bef2644`), `42904397920` (pull request #89). APK workflow green on every push (`42854637927`, `42902301971`, `42903011165`, `42903567079`). By source count: 94 Rust integration tests, 26 Rust unit tests.
- **Known limitations:** the Rust server was never run outside CI, so the address rule, CORS and the media headers were not tried with a real proxy, browser or client. The published app uses the Worker, so none of this reaches its users. Six unit tests were never seen failing. The limits of each fix are in the last column of §19.5. The updater repair that the merge releases has never run on a device. Green CI logs cannot be read; the format step still fails (advisory).
- **Remaining work:** §19.5, “Not fixed”; the Worker, outside this work by the owner's decision; Phase 2 onward.
- **Next recommended task:** §33, “Next precise task (as of 2026-11-10, after the third turn)”.

### 2026-11-11 — Pull request #89 merged; the Cloudflare backend moves into this repository (pull request #90)

- **Task:** (1) merge the Phase 1 branch — done first thing, pull request #89. (2) After the owner's questions made clear that the app's backend is the Cloudflare one and that all work is to happen in this repository: “Ok then let's move the cloudflare here. Mention this into agent.md so that new agent perform this thing. And merge to main branch.”
- **Agent:** Arena.ai Agent Mode.
- **Start commit:** `45d793a8219f17f7a2e14bbb9f8a1d7bcc749632` (`main` after pull request #89), branch `arena/6151c100-nchat-kotlin`.
- **End commit:** `89f689da6ddc883bb15332d50f328cdb615091dd` — the move; the commit after it changes only `agent.md`. Pull request #90 was open when this entry was written and is merged after this commit (`gh pr view 90`).
- **Files modified:** new `worker/` (31 files: 30 copied unchanged from `nchat-friends@616a9e6`, and `worker/LICENSE`); `.gitignore` (three entries); `agent.md`. Nothing in `app/`, `server/` or `.github/`.
- **Database changes:** none. `worker/migrations/` came along as files; nothing was run against any database.
- **API changes:** none. No line of backend code was changed.
- **Tests executed:** in `worker/`, locally: `npm ci`, `npm run typecheck`, `npx wrangler deploy --dry-run`. A blob-id comparison of every moved file with its source. For pull request #90 the APK workflow, which is the only workflow that runs for it.
- **Test results:** type-check exit 0; dry run exit 0, 169.88 KiB; 30 of 30 files identical (§36).
- **Known limitations:** the move changes nothing for users. Cloudflare is still connected to `nchat-friends` and has failed every build since 2026-11-03; the reason is unknown. `worker/` has no CI and no tests. None of Phase 1 exists in `worker/`. Whether the live sign-in secret is the published one is unanswered. The merge of pull request #90 builds Android 1.0.75 once more and replaces the release's APK file with it (§24 #30).
- **Remaining work:** everything in §33, “Next precise task (2026-11-11)”; the owner's steps in §27; the four questions for the owner in §33.
- **Next recommended task:** §0 rule 5 — Phase 1 in `worker/`, starting with a way to test it.

### 2026-11-11, evening — Cloudflare connected to this repository; the rename; first deployment from here (pull request #91)

- **Task:** the owner's requests, in order: explain `server/` against `worker/` and what changes for the app; give the Cloudflare setup step by step with a reason for each step; then, with the steps done, “Go” for the first change.
- **Agent:** Arena.ai Agent Mode.
- **Start commit:** `420fa1bb69ed4b6401a75daae0c1b4e5e55777c5` (`main` after pull request #90), branch `arena/7cfa350c-nchat-kotlin`. The explanations and the owner's work in the dashboard happened before this branch existed, while the previous branch was merged and could only be read.
- **End commit:** `cc2bb619a748c38f6fa9b98623629c5cedec19c9` — `worker/README.md` (added in `7bee103d33fe`, four sentences corrected in this one); the commit after it changes only `agent.md`. Pull request #91 was open when this entry was written and is merged after this commit (`gh pr view 91`).
- **Files modified:** new `worker/README.md`; `agent.md`. No code.
- **Database changes:** none.
- **API changes:** none in the source. If the Cloudflare build that the merge starts succeeds, the live backend becomes what `main` has held since pull request #90 — as far as is known, the running build plus `GET /users/search`.
- **Changes on Cloudflare, made by the owner:** the Worker's build connected to this repository; watch path `worker/*`; builds for other branches asked to be off; the Worker renamed and renamed back (§27).
- **Tests executed:** in `worker/`: `npm ci`, `npm run typecheck`, `npx wrangler deploy --dry-run`. Probes of the live address with the page-fetch tool. The APK workflow on the branch.
- **Test results:** exit 0 three times, 169.88 KiB; the live backend answered before the merge; APK `build` green on `7bee103` (§36).
- **Known limitations:** the result of the first Cloudflare build is not in this file. No agent saw the dashboard or a build log. `JWT_SECRET` is treated as public and its replacement is not confirmed. `worker/` has no tests and no CI, while every merge under it now deploys. Why the old repository's builds failed is still unknown.
- **Remaining work:** §33, “First steps for the next session (2026-11-11, evening)”, then the Phase 1 task.
- **Next recommended task:** read the build result; ask about `JWT_SECRET`; then a way to test `worker/`.

---

### 2026-11-22 — Worker Phase 1 started, not finished

- **Owner request:** record successful first Cloudflare build and secret replacement; Phase 1 in `worker/`, tests first; do not work in `server/`; tell owner before every merge changing `worker/`.
- **Branch/start:** `arena/6f85019d-nchat-kotlin`, `c2b3e7c`. **Last code/test commit:** `3c4b044`; PR #92 was subsequently merged as `0ea52f9e32c806ffd1ccd720282bd76fd87d0743` at the owner’s request; Cloudflare check success at 05:10:56 UTC. No direct live-account operations.
- **Work and verification:** §19.6 and §36. `c542d74` harness; `b475add` red / `e3266a1` green for profile privacy; `5dbd1a2` red / `c905e20` green for group member-list privacy; `fe69836` real local R2 and Durable Object smoke test; `760b4d4` red / `b46c874` fixes outsider group leave and group message actions; `a887ab0` red / `7dcaafd` restricts realtime; `5669f84` red / `3c4b044` adds sign-in for media only, not per-file authorization. No production schema change or config change. PR #92 merged these changes and its Cloudflare check succeeded at 05:10:56 UTC.
- **Next:** the owner confirmed Search (Find) passes and only the Android app uses NChat; complete per-file media authorization and attachment checks test-first; realtime restriction is deployed through PR #92; then the remaining authorization, limits and hardening in §33, test-first. Address test-runner and dependency advisory limitations in §19.6. No claim that Phase 1 is complete.

# Appendix F — External public references

- OWASP Password Storage Cheat Sheet — PBKDF2-HMAC-SHA256 600,000 iterations: [1](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html).
- WhatsApp Safety and Security — E2EE, privacy controls, two-step verification: [1](https://faq.whatsapp.com/898107234497196).
- WhatsApp privacy settings, disappearing messages, groups/status controls: [1](https://faq.whatsapp.com/3307102709559968/?cms_platform=web), [2](https://faq.whatsapp.com/673193694148537), [5](https://faq.whatsapp.com/2779769622225319).
- WhatsApp multi-device E2EE engineering overview: [4](https://engineering.fb.com/2021/07/14/security/whatsapp-multi-device/).
- Signal safety numbers and disappearing messages: [2](https://support.signal.org/hc/en-us/articles/360007060632-What-is-a-safety-number-and-why-do-I-see-that-it-changed), [1](https://signal.org/blog/disappearing-messages/), [4](https://support.signal.org/hc/en-us/articles/360007320751-How-do-I-know-if-my-message-was-delivered-or-read).
- Telegram cloud vs secret chats, multi-device, 2-step verification: [2](https://telegram.org/faq), [1](https://core.telegram.org/tsi/e2ee-simple).
- Messenger default E2EE and secure storage: [1](https://about.fb.com/news/2024/03/end-to-end-encryption-on-messenger-explained/), [2](https://about.fb.com/news/2024/01/investing-in-privacy/).
- Discord DAVE E2EE A/V and role/channel permissions: [1](https://discord.com/blog/meet-dave-e2ee-for-audio-video), [3](https://docs.discord.com/developers/topics/voice-connections), [1](https://discord.com/community/permissions-on-discord-discord).
- WeChat friend discovery, Moments, group calls: [1](https://cs.help.wechat.com/hc/en-us/articles/11901073289999-Welcome-to-WeChat).

> End of `agent.md`. Future agents: append, do not erase. Correct stale entries with an explanation. Keep evidence honest.

### 19.7 Worker Phase 1 follow-up in progress (2026-11-22)

Branch `arena/50b35dbd-nchat-kotlin`, based on PR #92 merge `0ea52f9`; **none of the following has been merged or deployed**. PR #92's partial changes were deployed (Cloudflare check succeeded 2026-11-22 05:10:56 UTC). This is not completion of Phase 1. Tell the owner immediately before any future Worker-changing merge.

- Media audience/attachment checks: red `2a37b9c`, CI `44988858879`; green `9c786df`, `fe80df5`. Important limitations: substring-based references and old malicious references may leak files, avatar privacy is incomplete, and membership/write races need review. Live production still lets any signed-in user with a key read a file and can launder references.
- Reject refresh tokens as API/realtime access: red `09c9ed2`, CI `44988915943`; green `90bdedf`, CI `44988952832`. Existing access token format remains accepted.
- Status audience, blocks, expiry, viewing, viewer list and realtime notifications: red `bf956fd`, CI `44989023702`; green `a7657d3`, CI `44989097586`. Revisit races and performance.
- Call signal envelope, group member access, outsider leave/decline and late signals: red `f2c4126`, CI `44989156777`; green `f5cb63c`, CI `44989227882`. Group signalling permits current members (not just joined participants) for ringing; removal cannot cut peer-to-peer media already flowing. More edge tests and race review remain.
- Direct messaging requires friendship and no block for send, typing, recording and mark-read; outsider reactions and false stranger-unfriend events are refused: red `ac323ea`, CI `44989274419`; green `840e11c`, CI `44989347803`. Review concurrent membership/block changes and other direct and group operations.
- Password hash bounds and upgrade on successful login, and JWT expiry boundary: red `12563d0`, CI `44989382733`; green `d4c8a6b`, CI `44989440759` (38 tests and typecheck). The maximum accepted PBKDF2 count is currently 100,000, same as newly issued hashes; higher historical counts would be rejected. Verify Worker runtime limits and real hash formats before deployment, and plan stronger password hashing. No real database was inspected.

**Next:** complete tests-first authorization and signal edge cases; fix media access and historic references; implement shared sign-in/account/address and abuse limits (including sign-up), resolve account enumeration, CORS, admin role and input bounds; review privacy, races and durable write-before-broadcast behavior; verify CI, APK and compatibility. No Android device test or direct remote database/secret access has been performed. After all remaining work is ready, warn immediately before merging and verify Cloudflare deployment. An `agent.md` edit must be pushed immediately; this session can push only its working branch, not directly to `main`, so it reaches main via a PR.

**2026-11-22 continued — media precision.** Red tests `aa20e57` expose substring/lookalike historical references granting unrelated readers, percent-encoded local URLs bypassing attachment authorization, and profile/group avatars ignoring their audiences. Local tests failed on all three, as intended; CI pending. The fixes are not yet implemented or deployed.

Media precision red CI `44989739047`; fix `32617c6` checks configured origin and exact decoded local path, checks attachment access even for encoded keys, and restricts profile/group avatar files by privacy/current membership. Local 41 tests and typecheck pass; CI pending. Historic *exact* malicious references remain untrusted and can still grant access; references are still searched with coarse substring/percent candidate scans, potentially expensive, before exact comparison. URL compatibility and races need further review. Nothing deployed.

Media precision `32617c6` passed Worker CI `44989830809`. Sign-in/signup rate-limit red tests `dd2d1ba`: local tests expose no account budget, no per-address signup budget and no fail-closed behavior when Cloudflare's client address is missing; CI pending. A shared Durable Object counter using the existing binding is being evaluated; no live resources have been changed.

Credential-limit red CI `44989886094`; fix `d7bd5d1` uses a storage-transaction counter in the existing Durable Object class under separate hashed identities, with alarms to expire stored buckets. It uses Cloudflare's `CF-Connecting-IP` (not `X-Forwarded-For`), fails closed if absent, limits signup to 10/address/hour, login to 60/address/15 minutes and 10/account/15 minutes. Account budgets can temporarily deny legitimate sign-in if deliberately exhausted; fixed windows allow bursts at boundaries. The edge must supply a trustworthy address; deployments behind other proxies or Worker-to-Worker callers need separate verification. There are no extra D1 migrations or binding changes. Local 44 tests/typecheck passed; CI pending. Limits for other actions and enumeration still remain. Not deployed.

Entry-point red tests `05b2879` expose unverified-email admin access, wildcard CORS and the unauthenticated email-existence endpoint; all three failed locally as expected, CI pending. Android was searched for `/auth/check-email` and did not use it. The remaining signup response itself still discloses existing addresses; that needs a compatible product decision/design. No changes deployed.

Credential-limit fix `d7bd5d1` passed Worker CI `44989987782`. Entry-point red `05b2879` failed CI `44990032131`; fix `eefbd32` removes unused email-lookup route, removes wildcard CORS (Android does not need browser CORS), and requires `users.is_admin = 1` for admin stats. Local 47 tests/typecheck passed; CI pending. **Compatibility:** no admin role is automatically granted: existing users with `is_admin = 0` lose admin stats until the owner explicitly grants a verified existing account the role in D1; no remote change was made. Signup still returns 409 for existing email, so enumeration is reduced, not eliminated. Nothing deployed.

Entry-point fix `eefbd32` passed Worker CI `44990102675`. Persistence red `40106df` injects a delayed D1 write failure and proves DM send/edit can announce events before the write succeeds; local failure confirmed, CI pending. This addresses only write-before-event ordering, not Phase 3 replay/sequence guarantees.

Message ordering red `40106df` failed CI `44990171554`; green candidate `367f3b7` awaits successful DM insert/edit before broadcasting. Local 49 tests/typecheck passed; CI pending. Other event types still require audit. Nothing deployed.

Group removal red `09441b1` exposes the last admin bypassing leave rules via DELETE and false removal events to nonmembers. Both failed locally; CI pending. Nothing deployed.

Message ordering fix `367f3b7` passed Worker CI `44990242977`. Group removal red `09441b1` failed CI `44990292977`; fix `37946d1` checks actor and last-admin constraints atomically in DELETE and only announces a successful removal. Local 51 tests/typecheck passed; CI pending. `/leave` has a separate check/write race and DELETE of the last member can still leave an empty group: review both. Nothing deployed.

Group profile-photo red `5df689e` shows a member whose photo visibility is `nobody` has their avatar URL exposed in group payloads; local test fails, CI pending. Status payloads also need an independent privacy audit. Nothing deployed.

Group removal fix `37946d1` passed Worker CI `44990364049`. Group avatar red `5df689e` failed CI `44990398689`; fix `61bc20f` redacts group member photos per viewer in group list/detail/member responses and group projection events, preserving the owner's own view. Local 52 tests/typecheck passed; CI pending. Per-recipient projection adds D1 work for group events and is not load-tested; membership/privacy races and other projections, especially statuses, remain to review. Nothing deployed.

Status avatar privacy red `5bba695` tests feed, notifications and viewer lists; it fails locally on the first notification leak, CI pending. Nothing deployed.

Group avatar fix `61bc20f` passed Worker CI `44990491787`. Status avatar red `5bba695` failed CI `44990523302`; fix `3ac9d92` filters photos in status feed, status-new/view events and viewer list according to each viewer. Local 53 tests/typecheck passed; CI pending. High fan-out costs and privacy races need review. Nothing deployed.

Login-timing red `28e35ab` verifies that unknown accounts perform password work after rate limiting, using an isolated mock to avoid timing-based flaky tests; it failed locally, CI pending. Signup still discloses existing addresses. Nothing deployed.

Status avatar fix `3ac9d92` passed Worker CI `44990598593`. Login timing red `28e35ab` failed CI `44990629978`; fix `c6b4a1b` runs a fixed 100,000-round decoy hash for unknown accounts behind the credential limits. Local 54 tests/typecheck passed; CI pending. Different legacy hash work factors can still create timing differences; this is not a timing proof, and signup enumeration remains. Nothing deployed.

Input-bound red `79e8276` tests limits for message text/edit/reaction, status text, group name and profile bio. Local first assertion failed; CI pending. Wider input/streaming-size review remains. Nothing deployed.

Login timing fix `c6b4a1b` passed Worker CI `44990688131`. Input red `79e8276` failed CI `44990735973`; fix `8f2a54c` bounds common text/profile/group/status/message fields and member list lengths by UTF-8 bytes, with invalid DM text/reactions rejected. Local 55 tests/typecheck passed; CI pending. This does not yet cap request streams, uploads, signalling or all malformed values; review compatibility and remaining endpoints. Nothing deployed.

Privacy red `09d36f1` models D1's 100-parameter limit and invalid visibility values; local tests expose oversized batched queries and unknown visibility falling back to contacts. CI pending. Nothing deployed.

Input bounds `8f2a54c` passed Worker CI `44990833838`. Privacy red `09d36f1` failed CI `44990878586`; fix `a5d689c` chunks privacy and friendship lookups below 100 SQL bindings and treats unknown visibility values as hidden. Local 57 tests/typecheck passed; CI pending. The 100-binding constraint is modeled in a test double, not verified against live D1; many-recipient fan-out still needs load testing. Nothing deployed.

Group-call red `79dc99e` exposes removed participants keeping calls active/getting events and hidden caller photos in group-call payloads. Local failures confirmed, CI pending. Media already flowing peer-to-peer cannot be cut by the Worker. Nothing deployed.

Privacy scaling `a5d689c` passed Worker CI `44990945610`. Group-call red `79dc99e` failed CI `44990983766`; fix `d9f4ca7` excludes removed members from joined/ringing lists and shapes group-call photos per viewer. Local 59 tests/typecheck passed; CI pending. Membership and call-end concurrency, removed-member decline events, broader call routes and already-connected P2P media remain to review. Nothing deployed.

Group-call fix `d9f4ca7` passed Worker CI `44991060517`; local Wrangler dry-run bundled 185.53 KiB without touching Cloudflare (Wrangler 3.114.17 warns it is outdated). Latest substantive Worker suite: 59 tests and typecheck passed. **Phase 1 is not complete and this branch has not been merged or deployed.** Priority next: trusted provenance for old exact media references while retaining legitimate forwarding (requires a conservative migration/design, not just substring matching); finish remaining message/friend/group/call authorization and race tests; limits beyond credentials, JSON/stream/upload sizes; status/group call privacy and fail-closed cleanup; production `CF-Connecting-IP` trust and admin-role compatibility; verify real historical password hashes, load and Android compatibility. Signup still leaks account existence via its conflict response and fixing that completely requires a compatible signup/verification design. The `agent.md` updates were immediately pushed to this session branch; a PR is required to bring them to `main`.

**2026-11-22 continued — media provenance.** Red `b7b68e9` demonstrates that historical forged exact references grant private media access; tests also preserve uploader-authored historic shares and new legitimate forwarding. Local red confirmed, CI pending. Evaluating a trusted-reference D1 table with atomic new writes; a new migration would have to be applied by the owner before any deployment, and old forwards/group avatars without provable provenance would be denied rather than trusted. Nothing deployed.

Media provenance red `b7b68e9` failed Worker CI `44992585940`. Green candidate `142a494` adds `worker/migrations/0006_trusted_media_references.sql`; local 64 tests and typecheck passed, CI pending. New local-media shares are recorded with their message/status/avatar write in the same D1 batch, and reads require uploader-authored historical messages/statuses/profile avatars or an exact trusted record. Group avatars without provenance fail closed; old forwards by non-uploaders also fail closed because their legitimacy cannot be established. This **can hide legitimate old forwarded media and old group avatars**, even though uploader-owned/directly-shared media remains available. Users can re-share/re-set them if they still have access. Local lifecycle tests cover forwarding across messages, profiles, statuses and group avatars and reference cleanup. Remaining membership/authorization-to-write races and full legacy-data compatibility need review; no real data or device test.

**Deployment prerequisite:** the owner must apply migration 0006 to the existing production D1 *before* deploying the new Worker; code deployment does not apply migrations. Once ready, from this repository's `worker/` directory the exact command is `npx wrangler d1 execute nchat-db --remote --file=./migrations/0006_trusted_media_references.sql`. It adds the trusted-reference table/index and cleanup triggers, does not backfill untrusted references, and assumes migrations 0001–0005 exist. The agent has not run it or touched Cloudflare. Owner must verify/backup first, and must be told the compatibility impact before a deployment. Phase 1 remains incomplete, not merged, not deployed.

Media provenance fix `142a494` passed Worker CI `44992809054` (64 tests and typecheck). The migration/compatibility and remaining security caveats immediately above still apply; no deployment was made.

Request-body red `a333dc6` shows ignored oversized JSON and an oversized declared upload body are accepted. Local tests failed; CI pending. Android permits status media up to 48 MiB and chat attachments 24 MiB; any upload limit must preserve those paths. Nothing deployed.

Request-size red `a333dc6` failed Worker CI `44992900727`; fix `bc34b16` uses Hono body limits (256 KiB for normal requests, 50 MiB multipart upload), rejects files over 49 MiB and passes the File to R2 without making an extra array-buffer copy. Tests include an oversized chunked JSON stream and small R2 uploads. Local 67 tests/typecheck passed; CI pending. Android's 48 MiB status and 24 MiB chat bounds fit, but large real-device uploads and memory usage have not been tested. Hono's middleware trusts an available Content-Length, relying on Cloudflare's HTTP framing; verify proxy assumptions. Nothing deployed.

IPv6 rate-limit red `1ac1308` exposes a new per-address signup budget for each IPv6 address in the same /64. Local test failed; CI pending. Nothing deployed.

Request-size fix `bc34b16` passed Worker CI `44993015822`. IPv6 red `1ac1308` failed CI `44993063861`; fix `5f2ddfa` buckets IPv6 by /64, normalizes IPv4-mapped IPv6 and rejects malformed addresses. Local 71 tests/typecheck passed; CI pending. Users sharing a /64 also share an address budget; per-account budgets remain separate. The edge-header trust assumption remains. Nothing deployed.

Authenticated-action rate-limit red `bd81aba` tests shared per-user contact and send budgets; locally both tests failed. The send test seeds the same Durable Object counter concurrently rather than issuing 300 slow writes. CI pending. Nothing deployed.

Worker CI `44993161527` passed for IPv6 credential fix `5f2ddfa`. Authenticated-limit red `bd81aba` failed Worker CI `44993276332` on both expected 429 assertions, as intended. Implementation is in progress and not deployed; initial local runtime suite passed 73 tests, but typecheck exposed path parameter inference errors being corrected.

Authenticated action limits implemented on branch: send (direct/group messages, statuses, uploads) share 300 requests/account/minute; contact (friend requests, group creation/member-add, direct/group call start) share 30 requests/account/5 minutes. Counts include invalid, duplicate and retry requests; group member batches count as one request, not one per member. This is a fixed-window request limit, not a global bandwidth or signaling limit. The limiter fails closed if its Durable Object is unavailable; clients can receive 429 and account budgets are shared across devices. Local typecheck and all 73 tests passed; expanded route coverage also passed targeted tests. Production compatibility/load and CI pending; not deployed. Erroneous `worker/agent.md` in `d880294` was removed immediately in the implementation commit; this root file remains the engineering memory.

Authenticated limiter implementation `1d6b7de` passed Worker CI `44993492134` (typecheck and both test suites). It remains branch-only. The leave and other authorization check/write races and the per-member batching loophole remain unaddressed.

Group-departure tests ef078c9 failed locally: concurrent administrators both leave despite a remaining ordinary member, and removing the last member by DELETE leaves an empty group. CI pending; fix not yet implemented. This confirms the documented race; changes are branch-only.

Group departure red `ef078c9` failed Worker CI `44993575581` on both expected regressions, matching local results.

Group departure fix `924aaa9` uses a single guarded DELETE for leave, preserving a remaining administrator under concurrent departures, and transactionally cleans up group/messages only while no members exist, after successful leave or removal. Local 75 tests and typecheck passed; CI pending. Other group operations still have separate authorization/check-write races, including role changes, additions and explicit group deletion; this fix is not a general concurrency proof. Not deployed.

Group-departure fix `924aaa9` passed Worker CI `44993681704` (typecheck and 75 tests). It remains undeployed. Further review: group-call decline/leave use historical participant membership and can still broadcast to a removed caller; call start/join/end checks and writes are not atomic, and generic signaling is bounded only by the global 256 KiB body limit. These need tests and remediation; no claim that Phase 1 is complete.

Group call decline tests f543dfd fail locally: decline notifies a removed caller, and joined participants can send decline events. CI pending; fix not yet implemented. A removed-member decline is also checked after the non-ringing assertion; no deployment.

Group call decline regression `f543dfd` failed Worker CI `44993770525` on both assertions as expected.

Group-call decline fix af9d09e atomically transitions only active ringing participants who remain group members, and checks the caller's current membership before notifying. Normal declines still send one event; duplicate/non-ringing declines return 409. Full local typecheck and 77 tests passed, plus targeted valid/duplicate test; CI pending. Membership can still change between the recipient check and realtime broadcast; other call concurrency issues and already-established P2P connections remain. Not deployed.

Group-call decline fix `af9d09e` passed Worker CI `44993878826` (typecheck and all 78 tests). Branch is not merged or deployed. Remaining work includes group-call start/join/end concurrency, broader authorization/media check-write races, signaling abuse limits, account enumeration, real D1/PBKDF2 and Android/load verification, and a remediation report; migration 0006 requires owner backup/application before deployment.

Resumed Cloudflare backend Phase 1 on 2026-11-22. Concurrent group-call start regression 0d342cc failed locally: two simultaneous starts each create a different active call. Worker CI pending. All work remains branch-only and no Cloudflare operation was performed.

Concurrent-start red `0d342cc` passed Worker CI `44995961667` despite failing locally: the simultaneous-request test is timing-dependent. It is not reliable evidence of a fix. Making the interleaving deterministic before implementation; no deployment.

Deterministic replacement 1d70738 gates both call-start reads after they observe no existing call, forcing the race independently of scheduling. It fails locally as intended; CI pending. This test wraps D1 only for the first active-call query and executes the other SQL against local D1.

Deterministic concurrent-call-start red `1d70738` failed Worker CI `44996037307` with two 201 responses, as intended.

Group-call creation fix 60e88e3 conditionally inserts the active call and participants in one D1 batch; simultaneous losers join the winner or get 409 if it has already ended. Actor membership is rechecked by the write. Local typecheck and all 79 tests pass; Worker CI pending. This does not repair pre-existing duplicate active calls or solve join/end and realtime-notification races; production D1 and Android still untested. No new migration and nothing deployed.

Concurrent group-call creation fix `60e88e3` passed Worker CI `44996145287` (79 tests and typecheck). Remaining limitations from the preceding entry still apply; Phase 1 is incomplete, branch-only and not deployed.

Group-call join/leave deterministic race tests e48ee1b failed locally: joining after call end, ending after a new join, and joining after group removal all succeed incorrectly. The tests pause a specific D1 write after its checks, then issue a real competing request/write. Worker CI pending; no deployment.

Group-call join/leave red `e48ee1b` failed Worker CI `44996334507` on all three expected race assertions.

Group-call join/end fix 461b1b1 guards join with active call and current membership in its SQL write, and ends a call only if no current group member is joined at the time of the UPDATE; only the successful transition emits call-ended. Local 82 tests and typecheck pass; CI pending. Broadcast-versus-membership races, stale notifications and non-atomic event delivery still remain, as do other authorization races. Nothing deployed.

Group-call join/end fix `461b1b1` passed Worker CI `44996462340` (82 tests and typecheck). It is branch-only and not deployed; the preceding entry's limitations remain.

Group-role deterministic concurrency test 7ea7dd3 failed locally: two admins can simultaneously demote each other, leaving no admin. CI pending. Uses a write barrier after both authorization checks; no deployment.

Group role red `7ea7dd3` failed Worker CI `44996548743` with both concurrent demotions accepted, as expected.

Group role fix 0ac6a88 checks the actor is still admin in the UPDATE; a concurrently demoted actor receives 403 and a missing target receives 404. Local 83 tests and typecheck pass; Worker CI pending. Other group check/write paths are not yet addressed. No deployment.

Group role concurrency fix `0ac6a88` passed Worker CI `44996689141` (83 tests and typecheck). Nothing merged or deployed; Phase 1 remains incomplete.

Group member-add race regression fd37e0c failed locally: an admin demoted after the check can still add a member. Test pauses the D1 batch before writes and demotes the actor. CI pending; no deployment.

Group member-add race red `fd37e0c` failed Worker CI `44996909854` as expected.

Group member-add fix 6b16214 checks admin status in the same D1 transaction as guarded inserts, while preserving repeat additions. Local 85 tests and typecheck pass; CI pending. Group projections/broadcasts are still separate from membership changes, group batches count as one rate-limit action, and other group authorization races remain. Not deployed.

Group member-add fix `6b16214` passed Worker CI `44997047755` (85 tests and typecheck); branch-only, not deployed.

Group deletion authorization race 78d0310 failed locally: after an admin check, a demoted actor can still delete the group and its messages. Deterministic test pauses after member enumeration, then demotes the actor. CI pending; nothing deployed.

Group deletion authorization red `78d0310` failed Worker CI `44997126972` as expected. The implementation is still in progress and not deployed.

Group deletion fix afccff9 uses a single admin-guarded DELETE with D1 foreign-key cascades (Cloudflare documents D1 foreign-key enforcement: https://developers.cloudflare.com/d1/sql-api/foreign-keys/). Local tests verify related messages, members, read state, calls and participants disappear, and ordinary member notification still occurs. Local 87 tests and typecheck pass; CI pending. This assumes production's schema matches migrations 0001–0005 and has not been verified against a real D1 database; the member notification list is a pre-delete snapshot and can race membership changes. No deployment.

Group deletion fix `afccff9` passed Worker CI `44997260204` (87 tests and typecheck). Branch-only; not deployed. The production-schema assumption and notification race documented above remain.

Group metadata/avatar race tests 3603449 fail locally: a demoted admin can change group text or replace group avatar and its trusted media grants after the authorization check. Tests force the interleaving before the write/batch; CI pending. Nothing deployed.

Group update race red `3603449` failed Worker CI `44997650033` on both expected assertions; no deployment.

Group update authorization fix 92d8263 guards the metadata UPDATE and avatar-grant changes with current admin status in the same D1 batch. Both deterministic race tests pass; local 89 tests and typecheck pass; CI pending. Media readability can still change between its separate pre-check and write; concurrent metadata updates can overwrite each other's fields; realtime projections have separate races. Not deployed.

Group update authorization fix `92d8263` passed Worker CI `44997797582` (89 tests and typecheck); branch-only and not deployed. The preceding entry's caveats remain.

Group-message send race 8256585 failed locally for text and media: a member removed after the membership check can still persist and broadcast a message. Tests also require no orphaned trusted media reference. CI pending; no deployment.

Group-message send race `8256585` failed Worker CI `44997884082` on both text and media assertions as expected.

Group-message send fix b95de4c checks current membership in the INSERT, returns 403 without broadcast when the insert was skipped, and creates group-message media provenance only if the message row exists. Local 91 tests and typecheck pass; CI pending. Membership may still change before event delivery or on idempotent retry; attachment access can change after its pre-check; action routes need equivalent concurrency review. Not deployed.

Group-message send fix `b95de4c` passed Worker CI `44998044606` (91 tests and typecheck). Branch-only, not deployed; preceding caveats remain.

Group message action race tests 9a6760b failed locally: removed members can still delete-for-me, delete-for-everyone or react when removal occurs between check and write. Deterministic tests also expect no mutation or event. CI pending; no deployment.

Group message actions race `9a6760b` failed Worker CI `44998135873` on all three expected assertions.

Group-message action fix 0d0092a checks current membership in each update and suppresses events when it fails; author identity is rechecked for delete-for-everyone. Local 94 tests and typecheck pass; CI pending. Concurrent reaction/delete-for-me read-modify-write can still lose updates, and membership can change between write and event delivery. Not deployed.

Group-message action fix `0d0092a` passed Worker CI `44998282540` (94 tests and typecheck). It remains on the branch and is not deployed. Phase 1 remains incomplete: media-authorization/write races, other membership/event races, signaling abuse, account-enumeration and live D1/password/Android/load verification are among the outstanding work; owner must verify backup and apply migration 0006 before any deployment.

Call-signalling limiter regression 8843190 failed locally: direct and group signal routes have no shared per-account request budget. Tests use 600/minute (separate from send/contact) and an Android-shaped ICE payload; chosen limit requires real multi-party device/load validation. CI pending; no deployment.

Signal limiter red `8843190` failed Worker CI `44998624985` on the missing 429 as expected; no deployment.

Signal limiter fix 96db604 applies a shared 600 requests/account/minute fixed window across direct and group signal endpoints, separate from other budgets. Local typecheck and 95 tests pass; Worker CI pending. Chosen threshold is provisional: large mesh calls or multiple devices might hit it; no Android/device/load test, no per-call or global aggregate abuse protection, and the 256 KiB global JSON cap remains. No deployment.

Signalling limiter `96db604` passed Worker CI `44998779007` (95 tests and typecheck). Fixed-window thresholds and Android/load compatibility remain unverified. Branch-only; no deployment.

Group-call signalling participation tests 7fc673e fail locally: group members who never joined can send signaling, and ringing/declined/left members can receive it. Proposed stricter rule requires both participants joined and still in group; Android code joins server-side before opening the peer session, but real devices and races need testing. This is stricter than the Rust reference's membership-only rule. CI pending; no deployment.

Group-call signalling participation red `7fc673e` failed Worker CI `44998864619` as expected; no deployment.

Group-call signalling participant fix e24b114 checks both users' joined status and current group membership on the active call before forwarding. Local 97 tests and typecheck pass; CI pending. It is stricter than Rust's reference and requires Android device verification; membership/call state may still change after the check and before realtime delivery, and existing P2P connections cannot be terminated server-side. No deployment.

Group-call signalling participant fix `e24b114` passed Worker CI `44999016501` (97 tests and typecheck). Branch-only, not deployed. Device compatibility and delivery races remain as noted above. Phase 1 is incomplete; migration 0006 and a verified owner backup remain deployment prerequisites.

Direct-call state race tests 012e3f2 fail locally: stale answers can revive ended calls, simultaneous ends can overwrite outcomes, and duplicate answers can both be announced. Tests force writes after competing operations. CI pending; nothing deployed.

Direct-call state race red `012e3f2` failed Worker CI `45001069020` on all three expected assertions.

Direct-call state fix 26947fa guards the answer UPDATE on ringing/not-ended/callee, and guards end on still-open participant state; unsuccessful concurrent end does not overwrite or announce. Local 100 tests and typecheck pass; CI pending. Broadcast follows database commit and can still be delivered out of order relative to later transitions; signal delivery and block-status races remain. Nothing deployed.

Direct-call state fix `26947fa` passed Worker CI `45001241687` (100 tests and typecheck); branch-only and not deployed. The event ordering and block-race limitations noted above remain.

Contact initiation blocking race tests 3795bd8 fail locally: a newly blocked caller/requester can still persist and send a call or friend-request event if blocked between the check and insert. Deterministic barriers exercise both paths; CI pending; no deployment.

Contact initiation blocking race `3795bd8` failed Worker CI `45001324124` on both paths as expected.

Contact initiation block guard `dfd95a1` checks for blocks in the call and friend-request INSERT itself and avoids broadcasting when the write is skipped. Both deterministic races, ordinary call/request, and same-direction rejected-request upsert pass locally; the full suite passed 103 tests before the added upsert case, and all four targeted tests plus typecheck pass after it. CI pending. The block can still occur after the write and before event delivery. Review also found that an upsert preserves the existing request ID while the route returns/broadcasts a newly generated ID, and concurrent request/respond paths have further state races; these are not fixed by this change. Branch-only; not deployed.

Reopened friend-request ID regression test requires response and realtime event IDs to match the existing D1 row and be usable to accept it. It fails locally because the upsert preserves the old ID while the route returns a freshly generated ID; CI pending. This is branch-only and not deployed.

Friend-request ID fix `c59c6f0` uses the INSERT/UPSERT `RETURNING id` so both response and event carry the persisted row ID, including rejected-request reopen; a skipped blocked insert still returns 403. The regression and block-race tests pass, and the complete local suite passes 104 tests and typecheck. CI pending. Other concurrent friend-request/respond state races and post-commit event races remain; this fix is branch-only, not deployed.

Contact-block guard `dfd95a1` passed Worker CI `45001613606`. Reopened-request ID regression `c607a52` failed Worker CI `45001641701` as expected; its fix `c59c6f0` is awaiting CI. None is deployed.

Friend-response security tests demonstrate locally that acceptance can create a friendship despite a block, can recreate one after the request was cancelled, and a stale rejection can overwrite an accepted request. The latter two tests force deterministic write interleavings; CI pending. No fix or deployment yet.

Friend-response fix `07dddad` conditionally inserts the friendship and updates the pending request in one D1 batch only while neither party is blocked; rejection uses an equivalent conditional update. Cancelled/handled/blocked requests produce no friendship mutation or response event. Both block directions, a block inserted after the read, cancellation-before-batch and stale rejection are covered. All 108 local tests and typecheck pass; CI pending. Block or deletion after the batch can still race event delivery; request creation/upsert concurrency needs further review, as does D1 production verification. No deployment.

Friend-request persisted-ID fix `c59c6f0` passed Worker CI `45001749125`; friend-response race regression `c22f597` failed CI `45001795656` as expected. Both remain branch-only. Guarded-response fix `07dddad` CI is pending.

Friend-request creation race tests fail locally: a stale create can reset an accepted request to pending, and simultaneous opposite-direction requests can both become pending. Tests pause the write after checks. CI pending; no deployment.

Friend-request creation fix `8e2b3ee` guards the INSERT/UPSERT against current blocks, existing friendships, and pending/accepted requests in either direction, and only reopens rejected same-direction rows. Same-direction duplicates, opposite-direction concurrent creates, and a create racing acceptance are covered; ordinary rejected-request reopening remains tested. Local full suite passes 111 tests and typecheck; CI pending. Status/error classification and event delivery remain separate from the write and may race subsequent changes. Existing inconsistent historical rows are not repaired. Branch-only, not deployed.

Friend-response fix `07dddad` passed Worker CI `45001916066` (108 tests/typecheck). Friend-creation race red `11234eb` failed CI `45001967281` on both expected assertions. Its fix `8e2b3ee` awaits CI. No deployment.

Direct-message send authorization race tests fail locally in all four combinations: text/media sends can persist and broadcast when a block or unfriend happens after the initial authorization check. Tests pause the individual write or media batch and also check for orphan provenance. CI pending; no deployment.

Direct-message write fix `7f16059` requires a current friendship and no block in the INSERT, suppresses the event on a skipped write, and makes message media provenance conditional on the message row existing in the same batch. All four deterministic text/media block/unfriend races pass, as do existing messaging/media tests; local full suite passes 115 tests and typecheck. CI pending. Post-write event delivery can still race block/unfriend; media readability can change between its separate pre-check and write, and idempotent retry/action routes need further review. Branch-only, no deployment.

Friend-creation guard `8e2b3ee` passed Worker CI `45002084547` (111 tests/typecheck). Direct-message race red `d7a5b10` failed Worker CI `45002138230` as expected on all four cases; fix `7f16059` awaits CI. Nothing deployed.

Direct-message write guard `7f16059` passed Worker CI `45002256466` (115 tests and typecheck). CI reports GitHub Actions Node 20 action-runtime deprecation warnings for checkout/setup-node v4. The change is branch-only, not deployed; Phase 1 remains incomplete and migration 0006 plus verified backup remain prerequisites for a later deployment.

Direct-message action tests show locally that a blocked/unfriended participant can edit, delete for everyone or react and notify the other party; six red cases include deterministic unfriend-before-write races. A separate positive case preserves delete-for-me after blocking (local-only cleanup). Intended policy is to prevent peer-visible actions without current friendship or with a block, which changes post-unfriend/delete-for-everyone behavior and needs Android verification. CI pending; no deployment.

Direct-message action fix `c34c628` checks current friendship and absence of either block in the same UPDATE for edits, delete-for-everyone and reactions, and suppresses events when skipped. Local-only delete-for-me remains allowed after blocking; valid friend actions are tested. Full local suite passes 123 tests and typecheck; CI pending. This changes post-unfriend/delete-for-everyone behavior and requires Android verification. The event can still race a subsequent block/unfriend; read-modify-write reactions and other state races remain. Nothing deployed.

Direct-message action red `b4c1220` failed Worker CI `45003444249` as expected on all six unauthorized action cases; fix `c34c628` is awaiting CI. Branch-only; no deployment.

Media response security tests fail locally: uploads labelled HTML are served as active content, there is no nosniff header even on normal media, and unsafe filename extensions can make returned URLs unusable. Tests require active/unknown types as downloads, normal Android media and byte ranges to stay usable, and safe generated key suffixes. CI pending; no deployment.

Safe media serving fix `a3862ac` changes unsafe/unrecognized stored types to octet-stream with attachment disposition, retains common image and audio/video types for playback, adds nosniff and sandbox CSP, and restricts new filename extensions to 1–16 ASCII alphanumerics. Range responses and normal media types are covered locally, as are HTML/SVG/PDF downloads and unusual extensions; full local suite passes 126 tests and typecheck. CI pending. Type is still supplied by the uploader, not content-sniffed or malware-scanned; actual Android/browser playback and documents need device testing, and previously malformed stored keys are not repaired. No deployment.

Direct-message action guard `c34c628` passed Worker CI `45003589481` (123 tests/typecheck). Media response regression `30de9e3` failed CI `45003644048` on the three expected assertions; fix `a3862ac` awaits CI. Nothing deployed.

Status-view race tests fail locally when a block, unfriend, privacy change, expiry or deletion occurs after the audience check but before inserting the view: four still record/announce a view and deletion causes a foreign-key 500. Authorized repeat views remain idempotent. CI pending; no deployment.

Status-view guard `bf92f45` repeats current expiry, block, per-status audience and owner setting checks in the INSERT; duplicate authorized views remain idempotent. Tests cover block/unfriend/privacy/expiry/deletion races, repeat views, and a nonfriend when both audiences are everyone. All 133 local tests and typecheck passed; the realtime test runner also emitted an ENOTEMPTY temporary Durable Object directory cleanup error and a 10-second close timeout after passing, despite exiting successfully. CI pending. A change after the insert can still race the separate count increment or realtime notification; this does not make event delivery atomic. No deployment.

Safe media response fix `a3862ac` passed Worker CI `45003776489` (126 tests/typecheck). Status-view race red `deb9ee7` failed Worker CI `45003835607` as expected on five cases; fix `bf92f45` awaits CI. Nothing deployed.

Privacy-settings race `PATCH /privacy` tests fail locally for both existing and absent settings rows: simultaneous changes to different fields can overwrite a newly restricted status audience with stale defaults. Tests pause one upsert before the write and require the status to remain hidden. CI pending; no deployment.

Privacy update fix `6014edd` performs a field-specific SQL UPSERT using an explicit allowlist, so independent updates no longer restore stale/default values; absent rows use migration defaults. Both race tests and full local suite pass (135 tests plus typecheck), with a clean test-runner shutdown on this run; CI pending. Concurrent changes to the same field remain last-writer-wins, and reads/events can still race privacy changes. Branch-only; not deployed.

Status-view guard `bf92f45` passed Worker CI `45004017407` (133 tests/typecheck). Privacy-update regression `5a4b127` failed Worker CI `45004074074` on both expected cases; fix `6014edd` awaits CI. No deployment.

Read-receipt regression tests fail locally: a block or unfriend between the initial check and update still marks and announces a direct message as read. Deterministic write barriers cover both cases; the authorized idempotent path also passes. CI pending; no deployment.

Read-receipt fix `db4bda8` guards the read UPDATE with current friendship/no-block checks and uses `RETURNING id` so notifications name exactly the rows changed; an unauthorized skipped write returns 403, and authorized repeats stay idempotent. Local full suite passes 138 tests and typecheck; CI pending. Realtime delivery and the read-receipt privacy setting can still change after the write/check, and very large unread sets are not load-tested. No deployment.

Privacy update fix `6014edd` passed Worker CI `45004209775` (135 tests/typecheck). Read-receipt regression `5461536` failed Worker CI `45004255748` on both cases as expected; its fix `db4bda8` awaits CI. Branch-only; not deployed.

Group creation tests fail locally: an invalid initial member causes a 500 and leaves a group without members; a member disappearing between validation and member insertion also leaves an orphan group. The deterministic race test pauses the D1 member batch. CI pending; no deployment.

Group creation fix `17fb380` validates initial member IDs in chunks of 90 and inserts the group, avatar provenance and initial memberships in one D1 batch, so invalid/deleted members cannot leave an orphan group. Local 140 tests/typecheck passed; a member deleted after validation still triggers a foreign-key 500 but the group rolls back. Local realtime shutdown again emitted an intermittent ENOTEMPTY temp-DO cleanup error and close timeout despite a successful exit; real D1 transaction/schema and large-batch behavior remain unverified. CI pending; no deployment.

Read-receipt guard `db4bda8` passed Worker CI `45004411760` (138 tests/typecheck). Group-creation red `d039a03` failed Worker CI `45004470019` on both expected cases; fix `17fb380` awaits CI. No deployment.

Group member budget tests fail locally: creation and member-add can invite many distinct accounts while consuming only one contact request. Proposed separate provisional 256 distinct attempted member invitations/account/5 minutes, shared across both paths, with atomic all-or-nothing budget reservation and no charge for duplicate IDs or self. Existing 30-request contact budget remains. Android large-group and load compatibility must be checked; CI pending; no deployment.

Group-member limit `901ab45` adds an atomic weighted DO reservation: up to 256 distinct attempted invitees/account/5 minutes, shared between group creation and member addition, in addition to the existing contact request budget. Duplicate IDs and self are not charged; already-member attempts and failed writes are charged, and a rejected over-budget batch consumes no partial capacity. Tests cover both endpoints, cross-route sharing and concurrent weighted reservations. Full local suite passes 143 tests and typecheck, clean shutdown; CI pending. The limit is provisional, shares capacity across devices, uses a fixed window, and large Android groups and production load need testing. No deployment.

Atomic group creation `17fb380` passed Worker CI `45004648582` (140 tests/typecheck). Group-member budget regression `b3b9a32` failed Worker CI `45004701466` on both cases as expected; weighted-budget fix `901ab45` awaits CI. No deployment.

Weighted group-member budget `901ab45` passed Worker CI `45004897274` (143 tests/typecheck). Still branch-only, not deployed. Phase 1 remains incomplete: attachment authorization/write and event-delivery races, signup enumeration, production IP/admin/schema/password checks, Android/load validation and the remediation report remain. A verified backup and owner-applied migration 0006 are prerequisites before deployment; previous legitimate forwarded media/group avatars may be hidden. Do not merge until ready, and warn the owner immediately before any Worker-changing merge.

Direct-media forwarding revocation tests fail locally for three sources: group removal, original message deletion, and stricter status privacy after attachment authorization but before the direct-message batch. Each can still write a new message and trusted media grant. Tests pause the batch deterministically and require no event or recipient access. CI pending; no deployment.

Direct-message forwarding guard `9a58447` collects a precisely decoded current source candidate per local file, then rechecks file provenance, source visibility, friendship/blocks, expiry and current group membership in the direct-message INSERT's D1 statement; media-reference creation remains in the same batch and requires the inserted row. The three revocation races now pass, plus user/group-avatar revocations, trusted-source positive cases and alternate encoded URL spelling. Local full suite passes 153 tests and typecheck; CI pending. This guard currently covers **direct-message creation only**: group messages, status creation and profile/group avatar writes still have attachment-authorization/write races. If the chosen source disappears but another differently spelled valid source remains, the guard can fail closed and require a retry; query cost, D1 production behavior and Android compatibility remain untested. Database write and realtime delivery are still separate. No deployment.

Direct-media forwarding race red `70c9df7` failed Worker CI `45005517137` on all three expected cases; fix `9a58447` awaits CI. Branch-only; not deployed.

Cross-route media revocation tests fail locally for group message, status, profile avatar, group avatar and group creation: after the source-group membership is removed before the D1 batch, each still writes/announces a new share. Tests also protect existing avatar/provenance from destruction when a guarded update is refused. CI pending; no deployment.

Direct media guard `9a58447` passed Worker CI `45005875033` (153 tests/typecheck). Cross-route revocation red `26515a9` failed CI `45005945227` on all five cases as expected. Cross-route fix is still uncommitted: targeted tests pass, but the full local suite failed eight tests on the default 5-second timeout late in the shared-D1 suite (not assertion failures). As accumulated test data grows, media candidate scans and realtime fan-out can become slow; increasing a timeout alone is not a production performance verification. Two additional local tests also caught and now guard against clearing the only trusted avatar source during a repeated avatar update. Continue performance/test-stability review before committing; no deployment.

Cross-route media-write guard `f2c7dee` applies the D1 source-proof recheck to group messages, statuses, profile/group avatar updates and group creation; skipped writes also skip dependent grants and group members. Avatar provenance now keeps a repeated current-avatar grant while removing stale ones. The five revocation tests and two current-avatar regression tests pass; the full local suite passes 160 tests and typecheck after explicitly raising only the new shared-D1 media tests' timeout from 5 to 30 seconds. The preceding full run timed out on eight late tests; higher test timeouts are not a substitute for production query/fan-out load testing. CI pending. A single selected source means some valid concurrent/alternate sources can require retry; authorization, database and event delivery remain separate, and idempotent retries require further review. All branch-only; no deployment.

Cross-route media-write guard `f2c7dee` passed Worker CI `45006646569` (160 tests/typecheck). This does not resolve the acknowledged query-scale/Android/D1 testing, selected-proof retry caveat, idempotent retry or post-commit event races. Branch-only; not deployed.

Further avatar audit: `d25badd` adds locally red deterministic tests for a group name-only PATCH overwriting a concurrently changed avatar and for an owner being unable to read/reuse a non-uploader trusted avatar after setting profile-photo visibility to nobody. CI `45009022728` failed, but the runner logs could not be downloaded (EOF); local failures were the expected assertions. `b6c112a` fixes omitted group fields to preserve the value at write time and allows self access to trusted profile avatars in both candidate selection and write-time proof SQL, without exposing them to other viewers. Tests also cover repeated self-source avatar updates using alternate encoded URL spellings, rejection when either of two distinct message/group/status attachments loses its source, and an injected missing-duration fallback with both valid and revoked proofs. Fallback injection tests the route path, not a real historical D1 schema. Full local suite passed 169 tests and typecheck; cross-route plus new changes remain branch-only. CI for the fix pending. Identified same-field metadata writes remain last-writer-wins; event delivery and query/load issues remain unresolved. Production backup and migration 0006 are still prerequisites.

Avatar/metadata fixes `b6c112a` passed Worker CI `45009515003` (169 tests/typecheck); still branch-only and not deployed.

Status count atomicity: red test `b158a28` demonstrated that a failed counter UPDATE left a status_views row and retries never incremented view_count (local trigger injection failed as expected; CI `45009741403` failed). Fix `9f3cff7` batches the guarded view insert and a count increment conditional on that attempt's unique view ID. Trigger-injected count failure rolls back the view; retry succeeds, and five concurrent duplicate views count/announce once. Full local suite passed 171 tests and typecheck; CI pending. It does not repair previously inaccurate counts, and notifications are still separate from the D1 transaction, so event loss/order and subsequent authorization changes can race. Branch-only, no deployment.

Status view/count atomicity fix `9f3cff7` passed Worker CI `45010210161` (171 tests/typecheck). Existing inaccurate counts are not repaired; notifications remain outside the transaction. Branch-only and not deployed.

Concurrent message action tests `a0d77fb` reproduced four local lost-update failures (direct/group reactions and delete-for-me); Worker CI `45012252425` failed. Fix `a6a6d7a` atomically appends idempotent hides in SQLite while retaining participant/group-membership checks, and uses a bounded 8-attempt compare-and-swap on reactions with write-time authorization and 409 on sustained contention. Reaction keys use null-prototype objects so literal input like `__proto__` and `constructor` cannot crash/prototype-mutate the toggle. Tests cover four deterministic races, write-time removal/block/unfriend, repeat hide, toggle removal, special keys and retry exhaustion. Local full suite passed 179 tests and typecheck; CI pending. Reaction events still publish outside the DB write and can arrive out of order or be lost; HTTP response can also be stale after a later write. Toggle requests are not idempotent under client retries, and Android handling of a 409 under contention and load behavior are untested. Historical malformed JSON remains uncorrected. Branch-only; no deployment.

Concurrent message action fix `a6a6d7a` passed Worker CI `45012813505` (179 tests/typecheck). It remains branch-only; reaction event ordering, toggle retry semantics and Android/load behavior still require review.

Signup integrity work: red `5627f78` demonstrated locally that failures inserting privacy settings, notification settings or the initial session left a partially created user, and a concurrent duplicate signup returned 500; Worker CI `45040944262` failed (not yet verified which step from inaccessible logs). Fix `d26a746` signs tokens before the write, then atomically inserts the user, settings and session in one D1 batch, using conflict-safe email insertion and conditional dependent rows; the created user's RETURNING row avoids a separate post-commit profile read. Fault-injection and deterministic duplicate-race tests now pass; full local suite passed 183 tests and typecheck. CI pending. Signup still deliberately exposes existing emails via 409 and automatically signs in without proving email ownership; removing enumeration requires an account verification/confirmation flow compatible with Android rather than pretending a failure is an authenticated success. Token delivery can still fail after commit due to transport failure; no recovery mechanism was introduced. No production account or data changed; branch-only.

Signup atomicity fix `d26a746` passed Worker CI `45041607823` (183 tests/typecheck). Reaction limit regression `38c3afb` exposed four local failures and CI `45041716537` failed. Fix `e5d34b1` permits at most 64 distinct reactions per direct/group message, while allowing users to join or remove existing reactions; compare-and-swap rechecks the cap after conflicting writes. Worker CI `45042806566` passed, and the full local suite passed 187 tests and typecheck. A preceding full local run timed out on one unrelated five-second friend-request test under heavy shared-runtime slowdown; the retry passed after raising that test's timeout to 30 seconds. This is not a production load test; suite instability, growing shared-fixture data and media scans still need investigation. Branch-only; no deployment.

### Current Phase 1 security handover (2026-11-22)

- **Live:** only PR #92's partial profile/group, personal-room realtime and media sign-in/cache fixes. The remaining work described in the recent entries is on `arena/50b35dbd-nchat-kotlin` and is not live. A Worker-changing merge to main deploys to every user; warn the owner immediately before any such merge and verify the `Workers Builds: nchat-friends` check afterward.
- **Branch evidence:** Worker CI `45042806566` and 187 local tests/typecheck pass; tests are synthetic Miniflare/D1 and not a production security audit or device test. Branch fixes include media audience/provenance, group/status/DM authorization, call signalling, credential/action limits, token/password checks, safe media responses and write-time race guards. Details, tests and risks are in the chronological entries above.
- **Before deployment:** owner must verify a recoverable D1 backup and confirm schema migrations 0001–0005; then, from `worker/`, owner applies `npx wrangler d1 execute nchat-db --remote --file=./migrations/0006_trusted_media_references.sql`. No agent has run this command. The migration intentionally does not backfill unprovable old shares; some legitimate older forwards/group avatars may become unreadable. Test with representative data and agree an incident/rollback plan before deploying. Do not change the Worker name, resource identities or PUBLIC_API_URL. Owner must deliberately provision an admin role if needed; no account has been changed.
- **Open:** live client-IP/header behavior and abuse limits, actual production D1 schema/batch limits, PBKDF2 historical compatibility on a safe database copy, Android two-device/signup/media/voice/call/large-upload and 409 behavior, load/performance of media candidate scans and projection fan-out, dependency advisories, and post-write notification authorization/order/loss races. Existing wrong status counts are not repaired. Signup 409 exposes existing addresses; signup has no email ownership verification, which needs an Android-compatible account-lifecycle design rather than misleading success responses. Phase 3 owns durable event sequence and missed-event recovery. Direct/group reaction toggle retries are not idempotent.
- **No completion claim:** migration/backup confirmation, the owner-dependent checks, residual-risk decisions and post-deployment verification remain outstanding. Nothing has been merged, deployed, changed in Cloudflare or run against production by the agent during this branch.

### Continuation after owner confirmed no backup (2026-11-22)

Owner explicitly says no database backup is available. **Do not deploy, merge a Worker change into main, or apply migration 0006** until the owner has a verified restorable backup and has reviewed the migration/legacy-media consequences. Work below is branch-only.

- `worker/package.json`/lock now require Hono `^4.13.16`; resolved to 4.13.20. The previous deployed dependency range resolved 4.13.14, which npm flagged for moderate advisories including route-middleware bypass and routing issues. `npm audit --omit=dev` now reports zero vulnerabilities. This is a security-relevant runtime patch, typecheck and the 22 standard tests pass. Wrangler dry-run succeeds and confirms unchanged Worker/D1/R2/DO identities and `PUBLIC_API_URL`; no actual deploy was attempted.
- The full realtime run after the Hono update executed 164/165 tests successfully but one unrelated test exceeded Vitest's 5-second limit; on retry, a different slow media test exceeded the same limit. Both passed when run alone; no failed assertions. A preceding whole run also had a single unrelated timeout. These runs are not evidence of a clean full suite on the current Hono patch; CI is required. Do not call local suite green. The earlier `e5d34b1` full local suite on previous Hono passed 187 tests. Runtime production performance remains unmeasured.
- Full `npm audit` still reports 15 development-tree findings (3 moderate, 9 high, 3 critical) in old Workers Vitest pool/Wrangler/Vitest transitive dependencies; resolving them would require breaking major upgrades. They are not included in the deployed Worker bundle; evaluate and update the test/deploy toolchain separately with CI compatibility checks. Wrangler 3 dry-run warns that Wrangler 4 is available. No dependency force-fix was applied.
- Android compile could not be run because this clone has no `gradlew`; device tests and real Android compatibility remain open.
- No production credentials, database, bucket, Worker or user records were accessed or changed. The backup prerequisite remains unmet and Phase 1 is not complete/deployable.

The Hono patch commit `c6cd101` passed Worker CI `45048553572` (typecheck and the complete `npm test` suite) and Android APK CI `45048553578` (Android unit tests, signed APK build and signature/version checks). Thus Android compile/build and existing unit suite pass in CI; this is still not a multi-device runtime/compatibility test. The dry-run was successful; production dependency audit is clean. Full local realtime suite remains non-green because independent long-lived shared-D1 tests intermittently cross the 5-second timeout (164/165 passed in each latest run, with different single tests timing out; each timed-out case passes alone). Preserve that distinction; CI is green. Toolchain/dev audit and Wrangler 3 deprecation warning remain open.

Clean error handling follow-up: tests `5956785` reproduced four nonexistent-target FK violations (friend request, block, direct call, adding a group member) returning 500 locally and in Worker CI `45048978751`. Fix `505b525` makes the D1 write itself guard target existence and returns 404, validates group invitation IDs before charging/inserting, and rejects malformed IDs with 400. Regression tests and adjacent group-creation/member-race tests pass; Worker CI `45049123693` and APK CI `45049123694` pass. The deliberate concurrent-delete group-batch failure still rolls back atomically and currently returns generic 500, as recorded above.

CI now runs `npm audit --omit=dev` after install so production dependency vulnerabilities fail Worker CI. The gate passed on `47f183b` in Worker CI `45049494160`, alongside typecheck and all tests. No production dependency findings remain. Full development dependency audit remains separately recorded; no forced update has been made.

### Worker test-toolchain refresh and full verification (2026-11-22)

The Worker test toolchain has been refreshed on the branch: replace the deprecated `@cloudflare/vitest-pool-workers` with `@cloudflare/vitest-plugin` 1.9.0, update Workers types and Wrangler to current major releases, and use Vitest 4.1.12 with Vite 8.3.8. The plugin config now uses named D1/R2 bindings. Test fixture updates remove fixed IDs/emails and make profile-discovery assertions independent of account ordering; realtime tests apply migrations before each case. Vitest 5 was rejected because it attempted unsupported `node:inspector` in this Workers runtime; Vitest 4 is the verified choice.

Verification after a clean `npm ci` on Node 22: standard tests 22/22, realtime tests 169/169, `npm run typecheck`, full `npm audit` (zero vulnerabilities), `git diff --check`, and Wrangler deploy `--dry-run` all pass. The full realtime suite completed in about 112 seconds on the clean-install run. Expected stderr/console warnings are produced by deliberate fault-injection tests and binary media-body fixtures; no assertions failed. Dry run confirms the existing Worker, D1, R2, Durable Object and `PUBLIC_API_URL` bindings are unchanged. `.github/workflows/worker.yml` now audits the full dependency tree, including development tooling, instead of production-only dependencies. The changes were committed as `bfa699c` and pushed to `arena/50b35dbd-nchat-kotlin`. Worker CI `45051305179` passed clean install, full `npm audit`, typecheck and both test suites. GitHub reported its existing Node 20 action-runtime deprecation warning for checkout/setup-node v4; it did not fail the run.

This is branch-only. No Worker deploy, merge, remote D1 command or production data access occurred. Owner has no verified backup; do not merge a Worker-changing commit into main or apply migration 0006 until the owner verifies a recoverable backup and reviews the migration/schema prerequisites and legacy-media consequences. Phase 1 remains incomplete pending CI/review, production and Android compatibility checks, owner-dependent prerequisites, residual-risk decisions, and eventual authorized deployment verification.

### Owner authorization update (2026-11-22)

The owner now explicitly authorizes proceeding without a backup and accepts potential loss of their test accounts/data; this supersedes the prior backup-as-an-absolute-gate instruction. The owner has also been warned that merging Worker changes into `main` automatically deploys and that old forwarded media/group avatars may become inaccessible.

Execution status: after syncing this checkout to the pushed branch, `npx wrangler whoami` reports **not authenticated**. No production D1 query, migration, merge, or deployment was attempted. Therefore schema 0001–0005 and remote migration history could not be verified, and migration 0006 could not be applied. User authorization does not create Cloudflare credentials. To continue, the owner must authenticate Wrangler in an authorized environment (do not paste credentials into chat) or run the migration themselves after checking the remote migration list; then verify migration 0006 is applied before the Worker-changing merge. Phase 1 remains incomplete: production/deployment verification, residual-risk decisions and the open checks listed above have not been completed.

### Phase 1 deployed — PR #93 merged and built (2026-11-23)

- **What happened:** PR #93 (`arena/50b35dbd-nchat-kotlin` → `main`, “Complete Phase 1 Worker security remediation”) was merged on 2026-11-23 at 03:15:57 UTC as `b0cf659e615c2700542c8cea37bf5a825b9002be`. Checks on that commit: `Workers Builds: nchat-friends` success at 03:16:31 UTC (the deployment, §0 rule 6), `Typecheck and test` success at 03:16:42 UTC (npm ci, full `npm audit`, typecheck, standard + realtime suites), Android `build` success at 03:17:33 UTC. This supersedes every “branch-only, not deployed” statement above for the PR #93 content, and it supersedes the “do not deploy or merge” instruction of the 2026-11-22 continuation entry: the owner had authorized proceeding without a backup (Owner authorization update, 2026-11-22) and reported in the PR body that migration `0006_trusted_media_references.sql` was applied in the production D1 console before the merge. The PR body itself says the merge does **not** resolve all Phase 1 residual risks.
- **Live probes (page-fetch tool, 2026-11-23, unique query strings):** `GET /health?probe=…` → `{"ok":true}`; `GET /?probe=…` → `{"ok":true,"service":"nchat-api"}` (control, 200); `GET /auth/check-email?probe=…` → non-200 (the route was removed only in PR #93, `eefbd32`, so this is the marker that the #93 code is serving; it existed through PR #92 per §19.6); `GET /media/file/…` and `GET /users/search?q=…` without a token → non-200 (auth gates answering). These are unauthenticated probes only: they do not prove that a signed-in read of a real photo, a message send, or a call works.
- **What is still open before Phase 1 may be called finished (unchanged from the handover above, restated as the completion checklist):** (1) the owner's post-deploy app check on a device — sign-in, open a chat, send a message, open a photo (this also exercises the trusted-reference table, so a working photo confirms migration 0006), voice note, search, and whether any reaction under rapid retry shows the 409 the code can return; (2) residual-risk decisions: post-write notification authorization/order/loss races and reaction-toggle retry idempotency are known, documented, unfixed code residuals — fix them or accept them in writing; signup still discloses account existence via 409 and has no e-mail verification, which needs the Phase 2 account-lifecycle design; (3) environment checks nobody has been able to run: production behaviour of `CF-Connecting-IP` limits, load of the media candidate scans and per-viewer projection fan-out, PBKDF2 compatibility against real historical hashes, large-upload and two-device behaviour on Android; (4) no E2EE, no backup, no monitoring — Phase 9 and Phase 11 own those; they are not Phase 1 items.
- **State of the rest:** `server/` untouched and unused; Android unchanged by this merge (the APK workflow rebuilt 1.0.75 from `main`); no secret, Worker name, binding or `PUBLIC_API_URL` change; no agent ran anything against the live Cloudflare account. Nothing on a device has been seen by an agent. Section 0 rule 5 and the Phase 1 row of §18.1 were corrected in the same commit as this entry.

### Production incident on deploy day: DM send 403; friendship repair (2026-11-23)

- **Report (owner, same day):** after PR #93 deployed (03:16 UTC) the device check failed — photo and text sends answered **403 `Direct messaging is unavailable for this user`**; sign-out/sign-in worked. Whether other contacts also failed was not established; one conversation was described.
- **Cause:** Phase 1's send-time friendship requirement (§33 item 5, matching Rust `ensure_direct_access`) met legacy relationship data. `/friends/block` has always deleted the `friendships` row while leaving the `friend_requests` row `accepted`, and `/friends/unblock` restores neither — a state the Android app itself documents in `RemoteChatRepository` and `sendRequest` (“an older build's block deleted the `friendships` row while the accepted request stayed behind … an Add button that could only ever raise an error”). Such a pair fails `mayMessage` (403) **and** can never re-friend: `POST /friends/request` answered 409 “Already friends” while no friendship row existed. Conversations with users who simply never friended (the old Worker required no friendship to DM) fail identically but are recoverable in-app with a fresh friend request. The app keeps these threads visible by design (history peers), so users see the thread and then the refusal. This was exactly the class of “Android compatibility after deploy” risk the Phase 1 handover left open; it was not on a device until the owner reported it.
- **Fix (test-first, branch only):** red `319d651`, Worker CI `45116088222` failed as designed (accepted request + no friendship + no block → tapping Add must restore the row, after which a message must send 201). Green `8718981`, Worker CI `45116368501` success — 22 standard + 171 realtime tests, typecheck, full `npm audit`. `POST /friends/request` on an `accepted` request now inserts the missing `friendships` row when no block exists (the block check runs earlier on the same route), then returns the same 409 “Already friends” the app already treats as success + refresh. Blocked pairs are not repaired (403 stays).
- **Migration `0007_restore_friendships.sql`:** bulk-restores every accepted-without-friendship pair that has no block in either direction; blocked pairs are skipped and heal through the request path after an unblock. **Not applied — no agent has Cloudflare access.** Owner runs, from `worker/`: `npx wrangler d1 execute nchat-db --remote --file=./migrations/0007_restore_friendships.sql`. Safe to run after 0006; idempotent.
- **Still open:** the owner's re-check after the fix deploys; whether all contacts or one conversation failed; merging PR #94 (this fix) — a `worker/` merge deploys to every user, warn immediately before; APK CI on the branch; a backup still does not exist (backup steps were given to the owner in chat on 2026-11-23); the two accepted residuals from the Phase 1 sign-off (notification delivery races, reaction-toggle idempotency) are queued as fix-now per the owner's decision, after this incident.
### Incident follow-up fixes: block data, Find promotion, Unfriend, version 1.0.76 (2026-11-23)

- **Incident closed:** the owner ran the diagnostic + repair SQL in the D1 console (the shipped migration 0007 content) — it listed exactly the two deadlocked pairs, Kazmiinasir6 ↔ unpredictable546 and Kazmiinasir6 ↔ usa666 — then restarted the app and confirmed messages send again. PR #94's request-time self-heal had already deployed.
- **Branch `arena/df8926c6-nchat-kotlin` (from `36653b2`) carries three code fixes**, one per defect the incident exposed:
  1. **Worker root cause (the reason the pair was unrecoverable):** `/friends/block` now also deletes the pair's `friend_requests` row when it is `accepted` — pending requests are kept, so the block's 403 on respond still applies, and the app's local-only block (`RemoteFriendRepository.block` never calls the server route) is unaffected. Test-first: red `cc6a6a9`, CI `45127199523` failed as designed (accepted row survived the block batch, L1392); green `8b248dd`, CI `45127352014` passed — 22 standard + 172 realtime tests, typecheck, audit.
  2. **Android — Add is shown again to non-friend chat partners:** removed the chat-based promotion to `Friend` in `DiscoverScreen.resolve` (and the `chatIds` parameter plus `HomeScreen.chatPeerIds` plumbing). The server's graph is authoritative; the promotion hid the Add button exactly for pairs whose friendship row was gone, which is why nobody could heal from the app. The repair now surfaces as Add → tap → server self-heal (already deployed) or a fresh request.
  3. **Android — Unfriend is reachable at last:** the Friends-list `FriendCard` gained a fourth action, `Icons.Rounded.PersonRemove` "Unfriend", wired to the existing confirm dialog that nothing opened before (the dialog was dead code); `ProfileViewScreen`'s overflow menu gained a one-tap "Unfriend" item beside Block, offered only when the server graph says the relation is `Friend`.
- **Version bump (one per batch, owner's rule):** `app/build.gradle` `versionCode 84` / `versionName 1.0.76` and `version.json` moved together (`releaseTag nchat-v1.0.76`, fresh `apkUrl`, release notes describing Add/Unfriend/block repair). CI's `verify_release_apk.py` fails the build if APK and manifest disagree.
- **Limits, stated:** Compose UI has no unit-test coverage in this repo — CI compile + the APK workflow are the evidence; no device test was run (the owner verifies on hand). The destructive `DELETE FROM friendships` on server-side block is unchanged (deliberate; the app avoids that route and a product decision would be needed to soften it). A `worker/` merge deploys to everyone — merge is the owner's call, warned here.
### PR #95 merged and deployed (2026-11-23)

- **Merged:** `7512887` at 07:38:54Z — the owner's explicit instruction ("Please merge the pull request"), which is also the merge go for this batch's `worker/` change.
- **Deploy verified on the merge commit:** `Workers Builds: nchat-friends` success, `Typecheck and test` success, `build` success.
- **Live for every user now:** `/friends/block` clears the pair's accepted request, and #94's request-time self-heal stays in place. The app-side fixes (Add for non-friend chat peers, Unfriend on the Friends list and profile menu, version 1.0.76) reach users when the owner pushes the `nchat-v1.0.76` tag — releases remain the owner's action.
- **Queue:** the two accepted residuals from the Phase 1 sign-off (notification delivery races, reaction-toggle idempotency) are next, fix-now per the owner's standing decision.
### Phase 1 residuals fixed: reaction idempotency + post-write notification races (2026-11-23)

- **Owner decision executed:** the two accepted Phase 1 residuals from the 2026-11-23 sign-off, per the owner's standing "fix them now (test-first)" and this batch's instruction "Go and complete it then merge".
- **Reaction-toggle idempotency (direct + group):** red `73f7648`, backend CI `45137781843` failed as designed (a repeated `on:true` flipped the reaction off). Fix `7a20bd6`, backend CI `45139628466` and APK CI `45139628615` passed. Contract: `POST /messages/:id/reaction` and `POST /groups/messages/:id/reaction` accept an optional boolean `on` — desired state, so a retry after a lost response repeats the intent and is a no-op success instead of a flip; a non-boolean `on` is 400; without `on` the shipped toggle is unchanged for installed builds. The app sends `on` derived from the optimistic tap (`RemoteChatRepository.toggleReaction` → `NChatApi.reactToMessage/reactToGroupMessage`). No-op replies still run the route's authorization (DM `mayMessage`, group membership re-check per attempt).
- **Post-write notification races (the "authorization/order/loss" class):** red `e827b83`, backend CI `45142604416` failed as designed (a realtime-object failure raised out of the helper; a rejected delivery was silent). Two fixes: (1) `broadcastToRoom` now logs and swallows delivery failures — a committed write can never surface as a failed request, which is what made clients retry committed work and reorder events; this covers every fan-out (DM, group, status, friends, calls, typing). Rate limiting (`lib/rate-limit.ts`) and the WebSocket upgrade (`index.ts`) deliberately do NOT use this helper — those failures must still propagate. (2) Group deletion reads its recipient snapshot in the same `DB.batch` as the guarded `DELETE`, closing the documented "pre-delete snapshot" race where a member added in the window was cascaded away without being told. The demote-before-delete test gate moved from the standalone `SELECT user_id ...` statement to the existing `pauseBatch()` helper — same window (after route pre-checks, before the write), scenario unchanged.
- **Explicitly not closed (owned elsewhere, per the sign-off):** durable event sequencing and missed-event recovery are Phase 3's; the sub-request window between commit and fan-out needs that outbox; events racing a change committed inside that window can still be stale, but the write-time guards of PR #93 mean acting on them is refused (respond/accept paths re-check).
- **Version (one bump per batch):** `app/build.gradle` `versionCode 85` / `versionName 1.0.77` and `version.json` (`releaseTag nchat-v1.0.77`, fresh `apkUrl`, notes). On merge to main the build-apk workflow publishes release `nchat-v1.0.77` automatically (publish step runs on every main push) — the phone updater reads `version.json` and will offer 1.0.77.
- **Limits:** no device test (owner verifies on update); local suites at green time: 24 standard + 174 realtime, typecheck clean. Backend merge deploys to every user — owner pre-authorized this merge; `Workers Builds: nchat-friends` must be verified after.
### PR #96 merged and deployed; release nchat-v1.0.77 published (2026-11-23)

- **Merged:** `23cb145` at 09:03:39Z — owner's pre-authorization for this batch ("Go and complete it then merge").
- **Deploy verified on the merge commit:** `Workers Builds: nchat-friends` success, `Typecheck and test` success, `build` success.
- **Release:** `nchat-v1.0.77` published automatically at 09:08:19Z by the build-apk publish step (it runs on every push to main), APK asset `nchat-ui-lab.apk` uploaded and verified by `verify_release_apk.py` (versionCode 85, release key). The in-app updater reads `version.json` on main — now 85 — and offers the update on next app open/return.
- **Phase 1 residual status after this batch:** reaction-toggle idempotency and post-write notification loss/order races are closed (batch entry above, with the Phase 3 boundary). Still open from the sign-off: the owner's device check of 1.0.77 (reactions under rapid retry especially), signup enumeration → Phase 2, environment checks (CF-Connecting-IP limits, media-scan load, PBKDF2 historical hashes), and no backup yet — the automated daily D1 export is the next promised batch (owner setup must be dashboard taps only; the owner has no PC or terminal).
- **Queue:** automated daily backup export (dashboard-taps-only setup), then Phase 2 account-lifecycle design options for the owner to choose from.
### Daily D1 backup job (owner: Cloudflare-only; test-first) (2026-11-23)

- **Owner decisions captured:** off-Cloudflare delivery (Discord/Gmail) was offered and **declined for now** — owner chose "Cloudflare only for now". Requirements: a daily latest copy, old copies auto-deleted, files visible in the dashboard. The owner has no PC or terminal: every setup step must be dashboard taps. Storage worry (10 GB free tier) answered with gzip + 7 daily + 4 weekly retention ≈ tens of MB per month.
- **Red** `bdadd29` — backup.test.ts failed on the missing module, as designed.
- **Green:** `src/lib/backup.ts` — `buildDumpStatements` (schema + rows from `sqlite_master`, **one statement object per object** so trigger bodies with embedded semicolons never need text splitting; `d1_migrations` excluded — a restore target applies migrations itself), gzip via `CompressionStream`, `keysToDelete` (keep ages 0–6; beyond that only each ISO week's latest file through age 28; delete the rest; `latest.sql.gz`/`status.json` never candidates), `runBackup` (dated dump + `latest.sql.gz` + prune + `status.json` with success or error — **never throws**, a failed run is a status entry, not a crashed cron), `scheduled` handler attached to the default export beside `fetch`. `wrangler.toml` gains the `BACKUPS` binding (`nchat-backups`) and cron `17 3 * * *` (03:17 UTC). Tests: retention incl. year-boundary ISO weeks, dump **round-trip into an unmigrated `DB_RESTORE`** with nasty text (apostrophes, semicolons, quotes, newlines, emoji), runBackup end-to-end incl. prune and failure-status, cron wiring. Local: 30 standard + 174 realtime, typecheck clean.
- **Deploy precondition:** the R2 bucket `nchat-backups` must exist before this merges — the owner creates it with dashboard taps (R2 → Create bucket → `nchat-backups`). A binding to a missing bucket fails the deploy.
- **Restore story:** dumps are plain SQL usable by standard SQLite tools; Cloudflare Time Travel remains the separate 7-day in-account undo; the round-trip restore is proven in tests, not yet on production data.
### Backup upgraded to WhatsApp-style encryption (owner request, same day) (2026-11-23)

- Owner's requirement: "fully encrypted like Whatsapp" — the platform must NOT be able to read the backups; only the owner. **Model:** RSA-4096 (OAEP-SHA-256) keypair generated in the sandbox; PUBLIC key committed in `src/lib/backupPublicKey.ts`; **PRIVATE key delivered to the owner in the chat only — never committed, never configured on Cloudflare, exists nowhere else.** Each run mints a fresh AES-256-GCM key per object and wraps it with the public key; the object's own filename is the AEAD's additional data (a backup cannot be swapped into another day's slot undetected). Container `NCHB1`: magic | u16BE wrappedKeyLen | wrapped AES key | 12-byte IV | GCM ciphertext over the gzip bytes.
- Files are now `nchat-YYYY-MM-DD.sql.gz.enc` + `latest.sql.gz.enc` (encrypted independently so each verifies under its own name); `status.json` stays plaintext operational metadata (adds `encrypted: true`; error truncated to 300 chars) — timestamps and byte counts are not data.
- **Two real finds while testing:** (1) the first dump assembly joined statements without guaranteed `;` separators (sqlite_master DDL arrives bare) — the file would NOT have been engine-runnable; fixed with `assembleDump` (normalize each statement to end in `;`, join with newlines). (2) D1's `exec()` is line-naive — it rejects ANY multi-line statement — so it cannot be a restore path for real SQL scripts; restore = a real SQLite engine parsing the file as-is. Tests restore via the dump's own statement list after proving the file is byte-identical to it. Also: workerd's `unwrapKey` has an arity quirk → decrypt path uses RSA-OAEP `decrypt` + `importKey('raw')` (same math).
- Tests: test keypair = RSA-2048 (speed) with full encrypt/decrypt/tamper/AAD-swap/round-trip coverage; one test pins the committed production key (wraps to 512 bytes = 4096-bit). Red `3647c26` (6 failed as designed) → green: 32 standard + 174 realtime, typecheck clean.
- **Key custody (owner):** losing the private key = losing access to ALL saved backups; anyone given the key can read them. Nothing on Cloudflare can decrypt — that is the entire point of this design.
- **Keypair regenerated machine-written (same day, delivery hardening):** my first hand-transcription of the private half failed an integrity check (ASN.1 corruption — caught before the owner ever saw it). Regenerated with one script that writes BOTH halves with zero human copy: public → `src/lib/backupPublicKey.ts` (commit `d0dafd8`), private → **untracked** `nchat-backup-private-key.pem` at repo root (covered by `.gitignore` + `.git/info/exclude` — **never committed**). Verified: the private file derives exactly the committed public key (OpenSSL `createPublicKey`) and completes a WebCrypto encrypt/decrypt round-trip; public-SPKI fingerprint `0759416e71c4994a` (SHA-256, first 16 hex). The owner receives the private file through the workspace viewer and must store it off-device.
### PR #97 merged and deployed — daily encrypted D1 backup live (2026-11-23)

- Merge commit `84f29ad` (12:16:53Z); owner's go was given immediately after the standing deploy warning, and the owner had already created bucket `nchat-backups` (the deploy precondition).
- Merge-commit checks: **`Workers Builds: nchat-friends` success** (deploy verified), `build` success, `Typecheck and test` success. No version bump (worker-only batch): release `nchat-v1.0.77` with `nchat-ui-lab.apk` 31,131,359 B stands; this push only re-ran the workflows.
- Shipped: nightly cron `17 3 * * *` UTC (08:17 Karachi) → whole-DB dump → gzip → NCHB1 encryption (fresh AES-256-GCM per object wrapped with the owner-held RSA-4096 public key, filename as AEAD context) → `nchat-YYYY-MM-DD.sql.gz.enc` + `latest.sql.gz.enc` in `nchat-backups` → 7 daily + 4 weekly ISO retention → `status.json` plaintext ops metadata with `encrypted: true`. Private key exists only with the owner (untracked `nchat-backup-private-key.pem`, `.gitignore` + `.git/info/exclude` shielded, delivered verbatim and verified byte-for-byte in chat).
- First real run expected 2026-11-24 03:17 UTC; owner verifies in the dashboard: R2 → `nchat-backups` (dated file, `latest`, `status.json`).
- Off-Cloudflare copy consciously declined (Cloudflare-only decision, recorded in the batch entry above).
### E2EE Batch 1: server key infrastructure + owner quality contract (2026-11-23)

- **Owner decisions recorded:** (1) NO third-party FCM/push — own realtime only; off-app alerts deferred, delta-sync to compensate; scope = full E2EE + media compression "like competitors". (2) Standing quality contract, verbatim intent: nothing broke/errory/buggy/nonfunctional, no extra/useless code, no blocking code, no vulnerable code, no loopholes — "never ever" in the app. Enforced mechanically: red→green, full suite + typecheck every batch, minimal diffs, security review of all key/input code.
- **This batch (server half of Phase A):** `0008_e2ee_keys.sql` (`user_crypto_keys`; `one_time_prekeys` with strictly-increasing INTEGER ids — second-precision timestamps cannot order same-second inserts) + `routes/keys.ts` mounted at `/keys`, auth + `limitSend` on every endpoint. `POST /keys/register` upserts identity + signed prekey and **verifies the ECDSA signature server-side** (forged material rejected at the door); `POST /keys/prekeys` refills 1–100 with a **race-proof conditional-insert cap** at 100 unconsumed; `GET /keys/bundle/:userId` serves public material and pops exactly one OTK via **single-statement DELETE…RETURNING** (concurrent fetches can never receive the same key).
- **Wire contract locked by tests:** identity/signed-prekey = SPKI DER P-256 = exactly 91 bytes; signature = exactly 64 bytes (P1363 r||s — WebCrypto's native format; Android must convert DER→P1363 on upload in batch 2). Canonical-base64 + exact-length decode rejects all malformed key material; response shapes (200/201/400/401/404) pinned.
- **Bugs caught by our own process before shipping:** bound Uint8Arrays instead of canonical strings; a pop-order flake (timestamp ties + random UUID tie-break — full suite caught what standalone missed); a check-then-insert cap race (parallel refills could balloon storage — fixed with in-statement guards, invariant-tested); two drafting-debris blocks removed under the quality contract.
- Evidence: red `01e5ceb` (6 failed as designed) → green: **39 standard + 174 realtime, typecheck clean**, e2ee suite 7/7 across repeats. Next: Kotlin client keygen + register/refill wiring (Android KeyPairGenerator, private half in SecurePrefs, DER→P1363 conversion).
### E2EE Batch 2: Kotlin key foundation (2026-11-23)

- **Shipped `69cc71f` (CI backend + APK success).** `network/E2eeKeys.kt`: generates the account's P-256 identity + signed-prekey pairs, persists the private halves in `SecurePrefs` (`e2ee_keys`, AES-256-GCM under an Android Keystore key — same class as session tokens), registers only PUBLIC halves via `NChatApi.registerKeys`, converts Android's DER ECDSA signature to the wire's fixed-width P1363 (64 B) at the boundary; a conversion failure throws loudly (CrashLog) rather than publishing material that cannot decrypt. `sync()` is idempotent (same material re-registered) and never fails sign-in/launch (fire-and-forget with CancellationException rethrow). Wired through `ServiceLocator.syncE2eeKeys()` + `NChatApplication` adopt hook.
- Wire contract held: SPKI = exactly 91 B, signature = exactly 64 B — the server's Batch-1 strict checks pass from a real device build.

### E2EE Batch 3: sealed-message server contract + Double Ratchet core (2026-11-23)

- **Server half, red `030f3f4` → green `7b6f382` (backend CI success):** fail-closed message-type whitelist (`lib/input.ts`: `DIRECT_MESSAGE_TYPES` = text,e2ee,image,video,voice,document,location; `GROUP_MESSAGE_TYPES` = same minus `e2ee` — sealed groups wait for their phase; unknown/garbage types → 400 before any storage) on DM POST (`routes/messages.ts`) and group POST (`routes/groups.ts`). `GET /keys/prekeys` → `{remaining}`; refill response extended to `{ok, stored, ids:number[]}` via `RETURNING id` (prefix-aligned under cap truncation — a partial fill fits exactly the free slots). Sealed send = `type:'e2ee'` + opaque envelope JSON (server never parses content; edit path already refuses non-text). No schema change. Tests: `test/e2ee-messages.test.ts` (byte-for-byte envelope round-trip, idempotent retry, edit refused, type hardening, group e2ee refusal) + prekey status/ids cases.
- **App half, red `41f2449` → green `425891e` (backend + APK CI success,74 unit tests incl. 7 new):** `network/E2eeProtocol.kt` — X3DH over P-256 (initiate verifies the signed prekey against the peer identity first: bad signature = throw, never a downgrade) + Double Ratchet (root/chain KDFs as domain-separated HMAC-SHA256; skipped keys stashed with commit-on-success so tampered headers cannot corrupt state; per-session skipped map capped at 512), AES-256-GCM with the header as AAD, RFC-5869 HKDF pinned by the official A.1 vector, envelope JSON `{v,ik,dh,n,pn,otk?,ct}` (ik = sender identity SPKI — required for the responder's X3DH; otk only on the first message), session serialization with SHA-256 integrity (corrupt → null). `E2eeKeys` now shares the protocol's canonical DER↔P1363 helpers (no duplicate converters).
- **Android platform facts locked by this batch (rule 11):** JCA's KeyAgreement is `javax.crypto.KeyAgreement` on BOTH the JDK and Android — there is NO `java.security.KeyAgreement` anywhere (first CI red proved it); the portable flow is `init` → `doPhase(last=true)` → `generateSecret` (no `doFinal` on the platform class); android.jar also shadows the JDK for `java.*` in unit-test compilation. KDF/message-key invariants: one GCM nonce per message key (chain advances per message) — fixed nonce is safe by construction.
- **Bugs our own process caught before green:** inverted HMAC key/data in ratchet KDFs; `doFinal` misuse; test re-opening a message `openFirst` already consumed (now asserted as replay-rejected); misremembered RFC A.1 inputs (salt/info are sequential bytes, not repeats); negative-byte `%02x` sign-extension; expression-body `return`; private `Chain` exposed by internal members.
- **Next (B3 wiring, then B4+):** bundle fetch + prekey refill/OTK private storage in `E2eeKeys`, `NChatApi`/DTOs for the new endpoints, repository seal-on-send (capability = cached session/bundle existence so old peers keep plaintext) + decrypt-on-receive surfacing as text, session persistence in SecurePrefs. Then sender-keys groups (B4) → media + encryption (B5) → polish (B6).

### E2EE Batch 3 — correction and rework of the app half (2026-11-23)

**Does this reach users? No.** Everything below is on the session branch `arena/1eff4ead-nchat-kotlin` in pull request #98, which is open and must not be merged until every phase is done. Nothing was deployed and nothing was released. Nothing was run on a phone.

**Correction to the entry above.** The app half recorded there as green at `425891e` was not correct. Its tests passed, but they did not test the cases that matter, and the sentence "skipped keys stashed with commit-on-success so tampered headers cannot corrupt state" was false. Five defects, found by writing small probe tests against that code before building on it:

1. **One forged message could break a conversation for good.** A message carrying an unknown ratchet key changed the stored session before the message was authenticated. Anyone able to put a message into the conversation (the server, or the other account) could do it.
2. **A forged message counter made the phone derive keys without limit** — 6.6 seconds for a counter of five million, measured in the development sandbox; by extrapolation most of an hour for the largest value a counter can take.
3. **Messages were lost when opened out of order across a ratchet step.** The chat list opens the newest message first; the older messages of the previous chain then never opened.
4. **A session read back from storage sealed its next message under a different ratchet key** although nothing had arrived from the other side.
5. **A malformed public key raised an exception** instead of being refused.

Also superseded in that entry: the fixed GCM nonce, `otk` as a number that appears only on the first message, the cap of 512 skipped keys, and the envelope shape. The "Next" list there is replaced by the one at the end of this entry.

**What replaced it — red `11b54d0`, green `2903ee2`.**

- **Protocol (`network/E2eeProtocol.kt`, wire version 1; no build using it has shipped, so the format could still change freely).** The state machine now follows Signal's Double Ratchet step for step. `open` works on a copy of the session and adopts it only when the message authenticates. Forward jumps are capped at 2,000 keys. The handshake (`ik`, `ek`, `spk`, `otk`) rides on every message until the first reply arrives, so a lost first message cannot strand a session, and it binds both identity keys and both account ids into the session secret (a bundle replayed under another account produces nothing usable). Prekeys are named by a fingerprint of their public key, never by the server's row id — so the private half is stored before the public half is uploaded, with no change to the server or the schema. Every public key that comes from outside is checked to be a canonical P-256 point on the curve before any crypto provider touches it; the curve constants are checked against the platform's own in a test. Random 96-bit GCM nonce per message, plaintext padded to 128-byte blocks, header as associated data. Session blobs are versioned (`NCS1`) and checksummed.
- **Storage on the phone.** `network/E2eeStore.kt`: `FileSecretVault` (one file per entry, AES-256-GCM under a 256-bit key that `SecurePrefs` will hold, entry name bound into the encryption, temp-file-then-rename) and `E2eeStore` (up to four sessions per peer, a list of handshakes already accepted, the one-time prekey pool). `network/E2eeArchive.kt`: the phone's own copy of the content of every sealed message it sent or received, one append-only encrypted file per chat. This is required, not optional: a ratchet key opens a message exactly once and the server only holds the envelope, so without it a message would become unreadable the second time it is loaded.
- **`network/E2eeClient.kt`** — what the repository will call. `seal` returns null only for a peer who has never had keys (then plaintext is sent, so old app versions keep working); once a chat has been encrypted it never returns null again, it throws. `reveal` answers from the archive and goes through the ratchet once. Order of writes: archive, then session state, then spent one-time prekeys — interrupted anywhere, every message still opens. `batch { }` makes a whole page of history cost one disk sync.
- **Cloudflare backend, the one the app uses (`worker/`), no migration.** `POST /keys/register`: a different identity key deletes that account's one-time prekeys in the same transaction (their private halves are gone with the old installation). `POST /messages`: a message of type `e2ee` must carry `recipient_identity_key`; the server compares it with the recipient's registered key and answers `409 {"code":"identity_changed"}` when they differ — this is how a sender learns that the other person reinstalled. The key is compared, not stored, not echoed. `GET /keys/bundle/:userId`: only for the account itself or accounts that may message it; a refusal is the same 404 as "no keys". `decodeExact` and `mayMessage` moved to `lib/` unchanged. **When group encryption is built, the bundle rule must be widened to members of a shared group.**

**Evidence.**

- CI on `11b54d0` (tests only): `Cloudflare backend` failed at `npm test`; `Build NChat APK` failed at `compileDebugUnitTestKotlin` (unresolved references to the new API). The Kotlin red on CI is therefore a compile failure. The behavioural red is local: the five probes above failed against `425891e`.
- CI on `2903ee2`: `Cloudflare backend` success, `Build NChat APK` success (the steps "Run Android unit tests", "Build signed release APK" and "Verify release APK version and signature" passed; "Publish latest release asset" was skipped). The unit-test total should be 135 (74 − 7 replaced + 68 new); the count itself was not read from CI.
- Local: `worker/` — `npm run typecheck` clean, `npm test` 60 passed in 12 files and 174 realtime passed. With the tests of `11b54d0` and the routes of the commit before it, exactly 6 of the 14 new tests fail and the two edited test files pass, so those edits hide nothing. Kotlin — 68 tests pass (protocol 21, store 14, archive 9, client 24).
- **Mutation testing:** 14 deliberate defects in the client, store and archive (replayed handshake accepted, prekey forgotten before the session is stored, state saved although the archive write failed, fallback to plaintext, no lock, and so on) and 2 in the protocol. Every one is caught by a named test. One survived at first — it showed a comment that claimed more than the code did; both were corrected.

**A local Kotlin test harness now exists, with limits.** The sandbox has no JDK and no Android SDK. A JRE and a Kotlin compiler can be had from PyPI, which the sandbox may reach: `pip download jdk4py==17.0.9.2 kotlin-jupyter-kernel==0.12.0.139 --no-deps`, unzip both; the kernel's `-all.jar` contains `kotlinc` 1.9.10, kotlinx-serialization 1.6.2 and coroutines; `org.jetbrains.kotlin.cli.jvm.K2JVMCompiler` is the compiler's main class. A stand-in of about a hundred lines for JUnit's annotations, assertions and `TemporaryFolder` runs the tests. It lives outside the repository (`~/.local/jvmtools`) and is gone when the sandbox is. It compiles only files without `android.*` imports. It is **not** CI: the project uses Kotlin 1.9.22, CI compiles against `android.jar`, and the crypto provider is the JDK's, not Android's. It finds defects in minutes instead of one CI run each; CI stays the gate.

**Limits of the encryption as designed — the owner must know these before it is released:**

1. **No key verification between users yet.** The first key a contact presents is accepted, and so is a later change. This protects against a server that stores or leaks messages (the database, its daily backup, logs). It does **not** protect against a server that actively hands out false keys. Closing this needs safety numbers and a visible "security code changed" notice — not built, not yet scheduled.
2. **One phone per account.** An account has one identity key. Signing in on a second phone registers that phone's key; from then on the first phone cannot read new encrypted messages, and each phone registers its own key again on every launch, so they overwrite each other (from reading `E2eeKeys.sync`; not tested).
3. **Encrypted history stays on the phone that had it.** After a reinstall or on a new phone, earlier encrypted messages show as unreadable — the server only ever had the envelopes. There is no encrypted key backup.
4. **Nothing here has run on Android.** Every test runs on a desktop JVM. The Keystore path and Android's crypto provider are untested by any automated check.
5. **Already true before this work:** the conversation cache (`MessageStore`) and the outbox (`OutboxStore`, `filesDir/outbox.json`) keep message text as plain JSON in the app's private storage. Decrypted messages will land there too.

**Next — the wiring that makes any of this do something:** rework `E2eeKeys` (storage key in `SecurePrefs`, state scoped to the signed-in account, one-time prekeys stored then uploaded, use the protocol's own key generation instead of a second copy); `NChatApi.sendMessage` gains `recipient_identity_key` (the DTOs and three API calls for bundles and prekeys are drafted, uncommitted, never compiled by CI); `RemoteChatRepository` — seal in `sendMessage` and in the outbox replay (`deliver`), retire-and-reseal once on 409, `toModel` reveals, history pages wrapped in `batch`; `ServiceLocator`. To settle while doing it: **forwarding must go through the sealing path** (check every `api.sendMessage(` call site, or a sealed message's text leaves in the clear when forwarded); **editing** (the server refuses to edit type `e2ee`, so either sealed edits are added or Edit is hidden for encrypted messages); **sign-out** (existing practice wipes every local cache, which for encrypted chats means the history is unreadable after signing back in — the owner should confirm). Then B4 (groups), B5 (media), B6 (polish).

### An intermittent failure in the backend tests, found 2026-11-23 — fixed 2026-11-24 in `6da734a`

- **What happened.** On `a8816f1`, a commit that changes only this file, the `Cloudflare backend` check failed at `npm test`: `test/realtime/group-actions.test.ts > concurrent privacy settings updates > preserves independent privacy changes when a settings row is absent` got `429` from `POST /auth/signup` inside the helper `mediaAccount` (line 121). The same backend code had passed twice on `2903ee2`. Re-running the failed job on the same commit passed. **The check on that commit is green only on its second attempt.**
- **A mechanism that produces exactly this, confirmed to exist.** In that file the test `limits signups per connecting address even when emails and forwarded headers vary` uses up the signup limit (10 per hour) of a random address `2001:db8:<random>::1`. Every signup helper in the file picks its address at random from the same range, and in the realtime suite the limiter's state carries from one test to the next (checked with a throwaway test: ten signups from an address in one test, then one more in the next test, which got 429; a differently spelled address in the same /64 got 429 too). About a hundred tests follow it. A later signup that draws the used-up address fails — a fraction of a percent per run.
- **Not established:** that this is what happened in that run. The address the failing signup used is not in the logs an agent can read.
- **Not caused by the E2EE work:** that branch changes neither `routes/auth.ts`, the limiter, that test file, nor `vitest.realtime.config.ts`, and the file was last changed on `main` (`d33f490`).
- **The fix, applied in `6da734a` with the owner's agreement** (`worker/test/realtime/group-actions.test.ts`; test code only): give the exhausting test an address outside the helpers' range. The helpers always leave the fourth group zero, so `2001:db8:0:<random non-zero>::1` can never collide with them.
- **If it is ever seen again** (the mechanism above was confirmed, that it caused that one run was not): a single red `Cloudflare backend` run whose failure is a 429 on signup in `test/realtime/` is probably this. Read which test failed before believing or dismissing a red run; re-run once, and say in the report that it was a re-run.

### E2EE Batch 3, continued — encryption is connected to the app (2026-11-24)

**Does this reach users? No.** Pull request #98, branch `arena/1eff4ead-nchat-kotlin`, still open and still not to be merged until every phase is done. Nothing deployed, nothing released. **Nothing has run on a phone:** the Kotlin tests run on a JVM (in CI and locally); the part that connects encryption to the chat screens (`RemoteChatRepository`, `ServiceLocator`, `RemoteAuthRepository`) is covered by compilation and by reading only.

**What changed — red `6da734a`, green `2c3dc9a`.** Before this, the protocol, the storage and the client existed and nothing called them. Now a text or a shared position sent to one person is sealed on the phone when both ends have registered keys. Everything else is as before: groups, attachments, and a chat with somebody whose app has no keys.

**The rules the code follows — keep them when changing it.**

1. **When to seal is decided in one place, from what the phone knows.** `sendDirect` and `editDirect` in `RemoteChatRepository` hand the content to `SealedMessaging.sendSealed`. It seals whenever it can. It answers "send unsealed" (null) only when nothing was ever encrypted with that person **and** one of the two ends has no keys. Every other outcome is an exception, and an exception means the message was not sent — never that it is sent readable. The type the server reports for a stored row is not consulted: a server that passed an encrypted message off as an ordinary one would otherwise be handed its edited text in the clear.
2. **There is always an encryption layer.** `EndToEnd.messaging()` never returns "none". With nobody signed in, or with storage that cannot be read, it returns a stand-in that refuses to send and shows nothing. The repository's constructor parameter has no default for the same reason.
3. **One envelope, one place.** A new message is sealed for its `client_message_id`, an edit for the server id of the message it replaces; that id is authenticated with the envelope and not transmitted. The server can therefore not move an envelope into another row or pass one message off as the edit of another. The server requires a `client_message_id` on every sealed message.
4. **What a message replies to is inside the envelope.** For a sealed message the server stores no `reply_to`, and the app takes the link from the opened content only.
5. **Sealed once.** The envelope of a message stays in the session record until the server has it; a retry sends the same envelope. Sealing again on every attempt would use up a message number each time, and the receiving side refuses a message too far ahead of the last one it saw. Kept: 16 envelopes and 256 KB per contact.
6. **A sealed row never shows its envelope.** `toModel` opens it or puts a notice in its place (`E2eeText.CANNOT_SHOW`, `NEEDS_UPDATE`); `Message.unreadable` marks the notice, `Message.encrypted` marks a message that really was opened with the conversation's keys. Since `cca1025` the screen uses both: the lock beside the time, and the rule for "Not encrypted" (rule 14 in the next entry). *Until then this rule ended: nothing on screen uses those two fields yet.*
7. **One phone per account** (`E2eeKeys`). Signing in makes a phone the account's (`claim`). The phone it replaces finds out at its next check with the server — on launch, when realtime connects (at most every six hours), or when it needs keys to send — signs out, and says "This account was signed in on another phone". Since `fd38425` a phone that is connected is also told at once (rule 10 in the next entry); the checks named here remain, for a phone that was not connected at that moment. It keeps what it holds; signing in there again moves the account back. Without a sign-in a phone registers only when the server has no keys for the account. This replaces "every launch registers again", which made two phones overwrite each other.
8. **What ends the keys** (`EndToEnd`). *(Rewritten on 2026-11-25; until then every sign-out erased them — the entry "Log Out keeps the messages…" of 2026-11-25.)* Only erasing does: "Log out and erase" (`logOut(LogOut.Erase)`) erases keys and opened history at once and without the network, then asks the server (in `POST /auth/logout`) to withdraw the public keys. "Log Out" (`logOut(LogOut.Keep)`) and an expired session erase nothing and withdraw nothing: until somebody signs in nothing is opened or sealed, and the same account finds its keys and its history where they were. A different account signing in erases what the previous one left. Storage that cannot be read is never overwritten with new keys; "Log out and erase" is the way out of it.
9. **Private halves first.** Identity key, signed prekey and every one-time prekey are on the phone, synced to disk, before the server is told the public half.

**One deliberate difference from Signal's Double Ratchet — `E2eeProtocol.Gap`.** Signal's servers hand a device every message in order. NChat's server keeps the history and the app fetches what the screen needs: the newest message for the chat list, the newest page when a chat opens, older pages when the user scrolls back. After a week away the first message the phone sees can be thousands ahead of the last. Signal's algorithm stores one key per message passed over, which is why the previous version had to cap that at 2,000 and would have thrown the oldest away beyond it. Here a run of messages passed over is stored as its range plus the chain key at its start: a few bytes for any length, each message still opens exactly once, in any order. Largest jump 10,000 messages; 256 runs per session. **The price, stated:** while such a run is open, the keys of later messages in the same chain can be derived again from it, so those messages lose forward secrecy until the run is read or dropped. The phone keeps their content anyway (the sealed archive is what history is shown from), so nothing is exposed that was not already on the phone. This supersedes "the state machine now follows Signal's Double Ratchet step for step" and "forward jumps are capped at 2,000 keys" in the entry above.

**Server (`worker/`), no new migration.** `PATCH /messages/:id` replaces a sealed message's envelope with another envelope under the rules of sending (contact check first, then the recipient's identity key, `409 identity_changed`); readable text never replaces an envelope nor an envelope readable text. `POST /keys/prekeys` now requires `identity_public_key` and accepts prekeys only under the registered identity, checked again inside the insert. `GET /keys/prekeys` also returns `identity_public_key`. `POST /auth/logout` accepts `identity_public_key` and withdraws those keys when a live session of that account asks and they are still the registered ones. Sealed content may be 131,072 bytes (readable text still 65,536), so anything that may be sent in the clear also fits sealed. `/keys/*` answers `501 e2ee_unavailable` when migration 0008 has not been applied.

**Evidence.**

- CI on `6da734a` (tests only): `Cloudflare backend` failed at `npm test`; `Build NChat APK` failed compiling the unit tests (unresolved references to the API that did not exist yet). As before, the Kotlin red on CI is a compile failure.
- CI on `2c3dc9a`: `Cloudflare backend` success; `Build NChat APK` success on the first attempt, every step including "Run Android unit tests" and "Build signed release APK". This is the first time the code that touches Android (`ServiceLocator`, the repositories, `SecurePrefs`) was compiled with these changes; it cannot be compiled in the sandbox.
- Local: `worker/` typecheck clean; 78 tests in 13 files and 174 realtime. Kotlin: 125 (protocol 26, store 14, archive 13, client 39, keys 17, end-to-end 16).
- **Mutation testing, 83 deliberate defects** across the protocol, the client, the key lifecycle, the storage lifecycle and the server routes (seal ignoring the message id, a kept envelope reused for other content or for keys the contact no longer has, plaintext fallback when the stand-in refuses, registration without a sign-in, private halves stored after the upload, sign-out leaving files or the storage key, an unreadable storage key replaced by a new one, a consumed message key still derivable, a dead session withdrawing keys, text replacing an envelope, and so on). 81 are caught by a named test. Four of those were caught only after the tests were strengthened, which is what the exercise is for. One makes a test run without end instead of failing (removing the cap on a forward jump). One survives and is harmless: the order in which a re-sealed envelope sits among the kept ones.
- The flaky signup-limit test recorded below is fixed in `6da734a`.

**`tools/jvm-tests.sh` — the local Kotlin harness is now in the repository.** It downloads a JRE and `kotlinc` 1.9.10 from PyPI on first use and runs the E2EE test classes (six when this was written, eleven now; about a minute and a half for all of them, and `tools/jvm-tests.sh SomeTest` runs one). It compiles only files with no Android imports — the `MAIN` list at the top of the script: `E2eeProtocol`, `SecurityCode`, `E2eeAttachment`, `SealedMedia`, `E2eeGroup`, `E2eeStore`, `E2eeArchive`, `E2eeClient`, `E2eeKeys`, `EndToEnd`; keep them that way — Android glue belongs in `E2eeAndroid.kt`. `EncryptionMarksTest` is not among them: what it tests takes a `Message`, and `Models.kt` imports a Compose annotation, so it runs in CI. It is a development aid. CI is the gate.

**What the owner must know before this is released.** These replace the list in the entry above. **This list is itself replaced by the one in the next entry:** items 1 and 2 are no longer true as written.

1. **No key verification between users yet.** Unchanged: this protects against a server that stores or leaks messages, not one that hands out false keys.
2. **The app does not show which messages are encrypted.** Because chats with older apps stay unencrypted, the app accepts unencrypted messages in any chat. A compromised server could insert one into an encrypted chat and it would look like the others. The lock mark is therefore required work, not polish.
3. **One phone per account, and the update enforces it.** Somebody signed in on two phones today will find the second one to open the new version signed out, with the notice. The web client (the reference front end, if it is deployed for users — not checked) cannot open sealed messages at all and would show them as code.
4. **Attachments and group messages are not encrypted.** Photos, voice notes and files in an otherwise encrypted chat still reach the server readable.
5. **Encrypted history stays on the phone that had it**, and signing out erases it there. No encrypted key backup exists. *(From 2026-11-25: only "Log out and erase" erases it; "Log Out" keeps it. A backup of the history exists since batch 6.)*
6. **What the server still sees for a sealed message:** who wrote to whom and when, the length to the nearest 128 bytes, that it was edited or deleted, reactions, read state.
7. **Deleting a message does not remove its content from the phone's sealed archive** (an append-only file). The screen shows it as deleted; the bytes remain until sign-out *(from 2026-11-25: until "Log out and erase", or until another account signs in on the phone)*.
8. **On the phone** the conversation cache (`MessageStore`) and the outbox still hold message text as plain JSON in the app's private storage, decrypted messages included.
9. **A sign-in that could not register its keys** (no network at that moment) still takes the account over when it later connects, even if another phone signed in meanwhile. The newer phone is then signed out and has to sign in again.
10. **Nothing here has run on Android.** The Keystore path, Android's crypto provider, and everything a user would see are unverified by any automated check.

**Deploying, when the time comes.** Apply `worker/migrations/0008_e2ee_keys.sql` to the production D1 database, then deploy the Worker, then release the app. The order is the safe one but no longer a trap: a Worker without the tables answers 501 and apps carry on unencrypted; an app talking to the Worker deployed today gets 404 on `/keys/*` and does the same.

**Next.** (1) A realtime notice when an account's keys change, so the replaced phone signs out at once instead of at its next check. (2) Key verification: a security code two users can compare, and a notice in the chat when a contact's key changes. (3) The lock mark on encrypted messages (item 2 above). (4) Groups. (5) Attachments. (6) Removing deleted messages from the archive; key backup; session repair when a session can no longer be read. *(1), (2) and (3) are done — next entry, which also carries the list forward.*

### E2EE Batch 3, continued — whose keys: the takeover told at once, security codes, the notice when keys change, marks on messages (2026-11-24)

**Does this reach users? No.** Pull request #98, branch `arena/1eff4ead-nchat-kotlin`, still open and still not to be merged until every phase is done. Nothing deployed, nothing released. **Nothing has run on a phone**, and that now includes things a user looks at: the "Encryption" sheet, the notice under a chat's header, the lock and the words "Not encrypted" were compiled by CI and read. Nobody has seen them drawn.

**What changed — three pairs, tests first.**

| Tests only (red) | Made green by | What |
|---|---|---|
| `7f49df6` | `fd38425` | The server tells an account's connected phones at once when the account's keys are replaced. |
| `1bd9ff6` | `cca1025` | A security code two people can compare. A notice in the chat when a contact's keys change. Nothing is sent to a contact whose *verified* keys changed until the user has looked. A lock on sealed messages, "Not encrypted" on unsealed text. |
| `a793427` | `742d376` | "Not encrypted" on every kind of message, and also on a phone that has no session with the other person yet. |

These are the first three items of "Next" in the entry above, and the answer to its limits 1 and 2.

**The rules the code follows — keep them when changing it.** Numbered on from the entry above.

10. **The takeover is announced, and the announcement decides nothing.** When `POST /keys/register` stores an identity key different from the one registered before, the Worker sends `{type:'keys:changed'}` to that account's own realtime room (`user:<id>`). Not to contacts. Not on a first registration, not when the same identity registers again, not on a prekey upload. No key travels in it. The app answers by asking the server which keys are registered (`syncE2eeKeys()`, from `ServiceLocator.startKeyWatch`), and that answer is what signs the replaced phone out. A notice that is forged or repeated costs one request; one that is lost costs time, because the checks of rule 7 are still there.
11. **The security code** (`SecurityCode.of`). Built as Signal builds its safety number, on this app's keys. For each of the two people: the bytes `00 01`, the identity key (91 bytes, as registered), the account id; SHA-512 5,200 times over, the key appended each time; then six times five bytes of the result, each as a number modulo 100,000, five digits. The two halves, the smaller first, are the code: 60 digits, shown as twelve groups of five. Ordering the halves is what makes both phones show the same number. It changes when either key or either account changes. The digits are produced without `String.format`, which follows the phone's language and prints other numerals on some phones. A blank account id, or bytes that are not a P-256 key, are refused: no code rather than a code for the wrong thing. The expected value pinned in `SecurityCodeTest` was computed twice outside Kotlin (Node and Python), not copied from the code under test.
12. **Whose keys** (`E2eeClient`, kept per contact in the session record as `"t"`; read as `PeerSecurity`).
    - The first key a phone sees for a contact is taken on trust. `since` is this phone's clock at that moment and never moves afterwards.
    - A different key later is taken too — the session exists, the message is shown — but never silently: `changed` is set and stays until the user answers.
    - If the user had marked the old key as verified, the tick is dropped and the contact is `held`: sealing for them throws `E2eeText.CODE_CHANGED`, the message is not sent, and no key bundle is fetched, so refusing costs the contact none of their one-time prekeys. What arrives from them is still shown. The same holds when it is the server that reports the new keys (`409 identity_changed` on a send).
    - `acceptChange` clears the notice and the hold. `setVerified(true)` sets the tick and clears both: having compared the code is the most a user can say. `setVerified(false)` takes the tick away and releases nothing.
    - Every one of the three names the key the code on the screen was worked out for, and answers false — nothing changed — when that is no longer the contact's key, or when the answer could not be stored. A tick given while the keys change underneath does not land on the new ones.
    - A session record that cannot be read is told as a change (`key = null`, `changed`, `since = 0`), and the next key arrives flagged. Not knowing is not presented as nothing having happened.
    - What is learnt about a contact's key is written to stable storage before the unit of work ends, not merely written. The listener (`onSecurityChanged`) is called after the unit of work and outside the lock; a listener that throws costs no message.
13. **What the user is shown** (`EncryptionUi.kt`; the wording is in `EncryptionMarks.kt` so that it can be tested). In a one-to-one chat the ⋮ menu has "Encryption": a sentence saying what is protected (until `8aac473` it named attachments as not encrypted; a group has a sentence of its own and no code), the code, "Mark as verified" / "Remove tick", and "Accept" / "OK" when a change is waiting. While a change is unanswered a notice stays under the chat's header with "View code" and the same button. A message that was refused because of a hold is marked as failed, and the toast says "Message not sent — this contact's security code changed. Check the notice at the top of the chat, then send it again". Message info has a "Security" row.
14. **The lock and "Not encrypted"** (`unsealedMessageIds`, drawn in `MessageBubble` beside the time). A sealed message that this phone opened carries a lock. That alone would leave a *missing* lock as the only sign of a message the server slipped in, and nobody notices something missing. So the exception gets words. A message that reached the server readable is marked "Not encrypted" when either rule applies:
    - a sealed message stands before it in the conversation — one this phone opened, or one it holds no keys for. This rule needs only the rows: no clock that was right, and no session, which a phone does not have after a reinstall until the next message is exchanged;
    - it is dated at or after `since` (rule 12). This rule does not need a sealed message to be among the rows that are loaded.

    Every kind is marked. `cca1025` marked text and positions only, on the reasoning that attachments are not sealed anyway; that left a row of type image with a caption as a way to put words into an encrypted chat unmarked, and `742d376` removed the exception. Not marked: deleted messages and system lines; one's own messages that are still being sent or failed (the server has not seen them).

**Evidence.**

- CI, tests-only commits. `7f49df6`: `Cloudflare backend` failed at "Run npm test" (runs `45345225565`, `45345216121`); the APK workflow passed, the commit having no Kotlin in it. `1bd9ff6`: `Build NChat APK` run `45347722146` failed compiling the unit tests — unresolved references again. `a793427`: `Build NChat APK` run `45354870011` failed at "Run Android unit tests" with **231 tests completed, 2 failed**, the two it was written to fail (`EncryptionMarksTest.everyKindIsMarkedSoThatACaptionIsNoWayAroundIt`, `…sealedHistoryThisPhoneHoldsNoKeysForStillSetsTheMeasure`). That is the first Kotlin red on CI in this program that is a failed assertion and not a compile error.
- CI, green: `fd38425` (backend `45345721441`, `45345717335`; APK `45345717420`), `cca1025` (backend `45350912691`; APK `45350904811`), `742d376` (backend `45355405696`; APK `45355397773`). Every APK run on its first attempt, every step including "Run Android unit tests" and "Build signed release APK".
- Local, at `742d376`: `worker/` typecheck clean; 78 tests in 13 files and 177 realtime in 4 files (three of them new, `test/realtime/e2ee-takeover.test.ts`). Kotlin harness 154: protocol 26, security code 8, store 16, archive 13, client 56, keys 17, end-to-end 18. `EncryptionMarksTest`, 10 tests, runs in CI.
- **Mutation testing, 77 deliberate defects in this round.**
  - Worker, 3, on the condition for the notice (announced on a first registration too; announced when the same identity registers again; never announced): all caught.
  - Whose-keys rules, storage and the security code, 54 (a change not flagged; a tick passing on to new keys; a held contact still sent to; the answer applied to a key other than the one shown; fewer rounds of hashing; "mine first" instead of ordered; digits that follow the phone's language; any bytes accepted as a key; and so on): 53 caught by the tests of `cca1025`. The 54th — taking a tick away also releasing a hold — was not. Outside a unit of work the wrong value is thrown away with the cached record; inside one, alongside a message being opened, it would have been written. `a793427` adds that case to `verifyingReleasesAHeldContactToo`, and the defect is caught, both by the assertion inside the unit of work and by the one on what was stored.
  - `EncryptionMarks.kt` as of `742d376`, 20 (13 of the rule, 7 of the wording): marking text only, either rule removed, the rule of order made to wait for a session, an unopened sealed row not counted as sealed, a chat that was never encrypted called encrypted, a hold worded as an ordinary change: all caught.
- `.ci/last-failure.log` on the branch is the log of the last red run (`a793427`), not of the head: the workflow writes it only when a build fails.

**What the owner must know before this is released.** These replace the list in the entry above. **This list is itself replaced by the one in the next entry:** items 4, 6, 8 and 11 are no longer true as written.

1. **Verifying is something two people have to do.** The first keys a phone sees for a contact are taken on trust. Somebody who sat in between from the very first message is found out only when the two compare the code, side by side or read aloud on a call. There is no QR code to scan yet.
2. **Notices and marks exist inside the conversation only.** A change of a contact's keys is not shown in the chat list and raises no notification; a message that is not encrypted looks like any other in the chat list and in a notification.
3. **Signing out and in again, or reinstalling, gives an account new keys.** *(From 2026-11-25: "Log Out" and signing in again on the same phone keeps the keys, and no contact sees a change. New keys come with "Log out and erase", a reinstall, or another phone.)* Each contact then sees "security code changed" once, and a contact who had ticked "verified" cannot send until they accept. That is intended and it is what Signal does; it will be noticed.
4. **Until attachments are sealed, every photo, video, voice note and file in an encrypted chat says "Not encrypted"**, one's own included, and so does anything written on the website or with an older app. It is true of them.
5. **The history from before the first sealed message is not marked and never was protected.** The server holds it readable, can change it, and can add a row under an old date, which then sorts into that history and looks like the rest of it.
6. **A sealed message the server replaces with a readable row of the same id is shown as the server sends it**, marked like any other unsealed message. The phone still holds the original in its archive and does not yet prefer it. An honest server refuses that replacement (`PATCH /messages/:id`, envelope for envelope only); this is about one that is not.
7. **One phone per account.** The phone that was replaced signs out at once if it is connected, otherwise at its next check. The web client (the reference front end, if it is deployed for users — not checked) cannot open sealed messages and would show them as code.
8. **Attachments and group messages are not encrypted.**
9. **Encrypted history and the ticks stay on the phone that had them**, and signing out erases both *(from 2026-11-25: only "Log out and erase" does)*. No encrypted key backup exists.
10. **What the server still sees for a sealed message:** who wrote to whom and when, the length to the nearest 128 bytes, that it was edited or deleted, reactions, read state.
11. **Deleting a message does not remove its content from the phone's sealed archive.** The screen shows it as deleted; the bytes remain until sign-out *(from 2026-11-25: until "Log out and erase", or until another account signs in on the phone)*.
12. **On the phone** the conversation cache (`MessageStore`) and the outbox still hold message text as plain JSON in the app's private storage, decrypted messages included.
13. **A sign-in that could not register its keys** (no network at that moment) still takes the account over when it later connects, even if another phone signed in meanwhile.
14. **Nothing here has run on Android.** The Keystore path, Android's crypto provider, and every screen named above are unverified by anything but compilation and tests on a JVM.

**Deploying, when the time comes.** Unchanged, and still no migration beyond `worker/migrations/0008_e2ee_keys.sql`: apply it to the production D1 database, then deploy the Worker, then release the app.

**Next.** (1) Groups. (2) Attachments — which also ends limit 4. (3) The archive: removing deleted messages (limit 11), preferring the sealed original over a readable replacement (limit 6). (4) Key backup; session repair when a session can no longer be read. (5) The mark and the notice in the chat list and in notifications (limit 2); a QR code for the security code. (6) Sealing what the phone keeps at rest (limit 12). Then the review of the whole and the merge. *(1), (2) and (3) are done — next entry.*

### E2EE Batches 4 and 5 — files, groups, and what happens to a deleted message; media made smaller (2026-11-24)

**Does this reach users? No.** Pull request #98, branch `arena/1eff4ead-nchat-kotlin`, still open. Nothing deployed, nothing released. **Nothing has run on a phone.** Everything under "Android" below was compiled by CI and read; the encryption logic is tested on a JVM; the screens, the media loaders, the recorder and the video encoder have never run.

**What changed — six pairs, tests first.**

| Tests only (red) | Made green by | What |
|---|---|---|
| `72f8c32` | `8b86fbf` | Sealing of files (`E2eeAttachment`); the server keeps a sealed file for an audience it is told. |
| `a20282a` | `8aac473`, `6b60fc8` | Photos, videos, voice messages and documents to one person are sealed. Voice messages are recorded at half the size. |
| `76c255f` | `826736a` | A picked video is re-encoded before it is sent. |
| `02911d7` | `e7a5af8` | The chain a group message is sealed with (`E2eeGroup`); the server routes that keep chains and messages in step. |
| `73ae35d` | `bc7cfbb` | Group messages are sealed — texts, locations and files. |
| `9bba6d5` | `0ee7b00`, `23569a4` | A deleted message leaves the phone; a sealed message is not replaced by a readable row. |

With this, everything a conversation carries is sealed when it is encrypted: texts, locations, photos, videos, voice messages and documents, with one person and in a group.

**The rules the code follows — keep them when changing it.** Numbered on from the entry above.

15. **A file is sealed under a key of its own** (`E2eeAttachment`). `01 ‖ 7 random bytes ‖ chunks`; each chunk is AES-256-GCM over 64 KiB of the padded content under the nonce `prefix ‖ chunk number ‖ last-chunk flag`. The number keeps chunks from being swapped, repeated or left out; the flag keeps the file from being cut at a chunk boundary. The content is padded with zeros to a size bucket — sixteen sizes per doubling, integer arithmetic only — so the server learns a bucket, not a size. The reader does not recompute the bucket: it reads chunks until the input ends and keeps as many bytes as the pointer names. The pointer (address, key, size, type, name, duration, waveform, a thumbnail of at most 20 KB) travels inside the sealed message. Largest file: 44 MiB. The format is pinned by values computed twice outside Kotlin (Node, Python).
16. **Whether a file is sealed is settled before it is uploaded** (`SealedMessaging.willSeal`, `willSealGroup`). An upload is sealed or readable and cannot be changed afterwards. The answer follows the rule for messages: false only where nothing was ever encrypted and one end has no keys; every other outcome is an error, and then nothing is uploaded in any form.
17. **The server keeps a sealed file for the audience it is told** (`POST /media/upload` with `sealed_for_user` or `sealed_for_group`; migration 0009). It cannot read the message that carries the key, so it cannot tell from messages who may fetch the file, as it does for readable ones. Exactly one audience; it must be a contact without a block, or a group the uploader is in. Read by the uploader and that audience (a group's members at the time of asking) and nobody else. The name and type the phone sends are not kept. A sealed file is never a valid attachment of a readable message.
18. **A file's key never leaves the conversation it was sealed for.** Forwarding a sealed file opens it on the phone and queues it as a file of the phone's own; it is sealed anew for where it goes, or uploaded readable where that conversation is not encrypted. A file that reaches the queue readable for an encrypted conversation (a forwarded old photo) is fetched and sealed before it is sent: nothing readable is added to an encrypted conversation.
19. **Inside the app a sealed file is its address with the key in the fragment** (`SealedMedia`): `…/media/file/<id>#nchat-sealed:v1:<key>:<size>:<ending>`. Every screen takes one string for a file; the fragment is the part of an address that is not sent to a server. Three things follow. That string is never sent *as data*: `SealedMedia.strip` gives the address without the key, and `NChatApi.keepsNoFileKey` refuses any readable field that carries one — the last line of defence, not the mechanism. A sealed file is fetched only from this app's server under its media path (`SealedMedia.isOn`), whatever address the message names. And the opened copy is kept in `EndToEnd.mediaDirectory()`, inside what belongs to the account, so sign-out erases it with the keys; nothing is kept that did not open completely; 256 MB, least recently used first.
20. **For a sealed row, everything about it comes out of the envelope.** Kind, caption, file, name, duration, thumbnail, what it replies to. `media_url`, `thumbnail_url` and the other fields the server can put beside an envelope are not used (`toModel`), and for a sealed group message the server does not store them.
21. **Groups: one chain per member** (`E2eeGroup`). A message to a group is sealed once. Each member has, per group, a chain key that moves on with every message and an ECDSA P-256 signing key. An envelope is `{v, c: chain id, n: number, ct, sig}`. Group, sender, chain, number and what the envelope is for are authenticated and not transmitted. **The signature is checked before anything is derived:** every member holds the chain key, so without it any member could write as any other. What is handed to another member (`distribution`) opens every later message and none before. Messages open in any order, each once; runs passed over are kept as ranges, as in the one-to-one ratchet.
22. **The server keeps chains and messages in step** (`group_sender_keys`, `routes/groups.ts`). A chain is handed to each member as a sealed one-to-one envelope, stored for that member alone (`POST /groups/:id/keys`, `…/keys/fetch`). A sealed group message is accepted only when every other member who has keys holds its chain, and is refused (`409 roster_changed`) while somebody still holds it who has left or has registered other keys since. `GET /groups/:id/roster?chain=` says which of the two it is. The first envelope for a member stays; rows are deliberately not removed when a member leaves. `GET /keys/bundle/:userId` also answers for somebody in the same group, because handing over a chain takes a session.
23. **When a chain is handed on and when it is replaced** (`E2eeClient.sendGroupSealed`). Ordinarily a send is local work: no roster, nothing handed over. The roster is read when the phone has no chain yet, when the chain has carried 2,000 messages or is 30 days old, and when the server answers 409. Somebody joined: the chain is handed on to them, as it stands. Somebody left, or has other keys: a new chain, handed to everybody who is left. After a refusal the message is sealed anew — whoever was just handed the chain got it as it stands after the refused envelope. One retry; a second refusal is the caller's. The envelope that hands a chain over is sealed for "this chain of this group" and nothing else, under the keys the roster names: a key bundle for other keys is refused before a session is built on it. A member the user had verified, on new keys, stops the whole message (`MemberHeld`) before anybody is handed anything.
24. **No downgrade in a group.** A group counts as encrypted on a phone from the first message that phone seals or opens there (`E2eeStore.GroupRecord`; a record that cannot be read still counts). Before that, a message goes out readable when this phone or any member has no keys — sealing would shut that member out of their own group. After that nothing goes out readable; a member without keys is not handed the chain. A server that cannot keep sealed group messages (501, or 404 from an older deployment) means "as before" only where nothing was ever sealed in that group on the phone.
25. **An opened group message is kept under its sender.** A group's archive holds messages of many people, so the sender is part of the name an entry is kept under (`length:sender:id`). What was opened as one member's is never found again as another's, or as one's own.
26. **Deleted means gone from the phone too** (`E2eeArchive.remove`, `SealedMessaging.forget`, `SealedMediaStore.forget`). When a deletion is confirmed by the server, arrives as an event, or shows in a page as a deleted row, the archive file is written again without the message, its edits and one's own copy, and the opened copy of its file and its thumbnail are removed.
27. **What was opened sealed is not replaced by a readable row** (`SealedMessaging.kept`, `keptSealed` in the repository). An honest server refuses to put readable content where an envelope is. So for a readable row whose id this phone opened a sealed message under, the phone shows what it opened, and the row's own words are not used.
28. **Media is made smaller before it is sealed or sent** — the owner's scope, "like competitors".
    - *Photos* (unchanged, `MediaPreparer`): longest side 1,600 px, JPEG quality 85, location and camera data dropped. A camera photo of several megabytes becomes a few hundred kilobytes.
    - *Voice messages* (`VoiceRecorder`): AAC, mono, 32 kbit/s at 24 kHz — about 240 KB a minute, half of before. The previous setting (64 kbit/s, 44.1 kHz) is the fallback for a phone whose encoder refuses the new one.
    - *Videos* (`VideoPlan`, `VideoCompressor`): until now a video went out as the camera wrote it, and anything over 24 MB — a few seconds of 1080p — was refused. Now it is re-encoded with AndroidX Media3's `Transformer` (the phone's own hardware codecs): 720 lines at 1.8 Mbit/s, or 480 at 1.1, 480 at 0.7, 360 at 0.45 — the first that fits 24 MB with its sound. About 1 min 40 s at 720 lines, 5 min 30 s at the smallest. A file already at or under 2.4 Mbit/s goes as it is. Every failure sends the original when that is small enough, as before.
    - *Documents* are not touched; a video sent as a document goes exactly as it is.
    - *Text* is not compressed, on purpose: a sealed message is padded to 128 bytes, and compressing before sealing would let the length say something about the words.
    - *The app itself* is not shrunk: `minifyEnabled false`. Turning R8 on can break at run time in ways only a phone shows; it is listed under "Next".

**Evidence.**

- CI, tests-only commits, each red in the workflow it concerns: `72f8c32` (backend, APK), `a20282a` (APK), `76c255f` (APK), `02911d7` (backend, APK), `73ae35d` (APK), `9bba6d5` (APK). The Kotlin reds are compile failures: the APIs did not exist.
- CI, green on both workflows: `8b86fbf`, `6b60fc8`, `826736a`, `e7a5af8`, `bc7cfbb`, `0ee7b00` (APK runs `45363240237`, `45367136049`, `45368641070`, `45372729100`, `45376502069`, `45379532398`). `8aac473` failed in the unit-test compilation — a test of mine left a function open — and `6b60fc8` is the one-line repair; its main sources had compiled.
- Local: `worker/` typecheck clean; 100 tests in 17 files and 177 realtime. Kotlin harness (`tools/jvm-tests.sh`, now eleven classes): 235 — protocol 26, security code 8, files 15, sealed media 18, group chain 12, store 16, archive 17, client 62, group client 23, keys 17, end-to-end 21. (The message of `0ee7b00` says "end-to-end 22"; it is 21, and the total is right.) In CI only: `EncryptionMarksTest` 11, `VideoPlanTest` 8, `OutgoingMediaTest` 5.
- **Mutation testing in this round, by part:**
  | Part | Defects | Caught by the tests as they were | Caught after a case was added | Change nothing a test can observe |
  |---|---|---|---|---|
  | Sealed uploads on the server | 17 | 16 | 1 | – |
  | Sealing of files (`E2eeAttachment`, the payload) | 24 | 22 | 1 | 1 |
  | Sealed files in the app (`SealedMedia`, the store, `willSeal`, the media directory) | 38 | 31 | 4 | 3 |
  | Video plan | 16 | 15 | – | 1, which became a change of the rule |
  | Group routes on the server, key bundles for members | 33 | 31 | 2 | – |
  | Group chain (`E2eeGroup`) | 32 | 27 | 1 | 4 |
  | Group messages, deletion, kept originals (`E2eeClient`, `E2eeStore`, `E2eeArchive`) | 54 | 42 | 5 | 7 |
  | **In all** | **214** | **184** | **14** | **16** |

  The sixteen in the last column are each a second check behind a first one, or work the end of a unit of work does again; they are named in the commit messages (`8b86fbf`, `8aac473`, `826736a`, `e7a5af8`, `23569a4`).
- **What the mutations found that the tests had missed** — each is now a test: the stored type of a sealed upload; a pointer whose size is written as text; a cached copy that is no longer whole; a thumbnail kept in the file's place; that a chain's key is random at all; a message opened with the chain that arrived last instead of the one it names; a session built on a key bundle the roster did not name. And one finding that was not a test gap but a flaw: a group message, once opened, was found again under any sender's name (rule 25).

**What the owner must know before this is released.** These replace the list in the entry above.

1. **Nothing here has run on a phone.** This is the list's first item on purpose. Encryption, the screens, the recorder at its new setting, the video encoder, the image and file loaders: compiled and tested on a JVM, never run on Android. The next step is two phones, not more code.
2. **Verifying is something two people have to do.** The first keys a phone sees for a contact are taken on trust. There is no QR code to scan.
3. **In a group, who is a member is the server's word.** A phone hands its chain to the members the server names; every member sees them in the member list, but nothing proves who added them. A change of a member's keys is shown in the one-to-one chat with that member only — and only for contacts, since only they have such a chat.
4. **A group becomes encrypted when every member has keys, and not before.** One member on an old app keeps the whole group readable. Once it is encrypted, a member without keys cannot read it.
5. **A member who cannot open the envelope that handed them a chain reads nothing from that sender** until the sender makes a new chain (2,000 messages, 30 days, or a change of members). Nothing asks for it again.
6. **Notices and marks exist inside the conversation only**, not in the chat list or in notifications.
7. **Signing in again, or reinstalling, gives an account new keys.** Every contact sees "security code changed" once, and in every group the other members make new chains with their next message.
8. **One phone per account.** The web client cannot open sealed messages.
9. **Encrypted history stays on the phone that had it.** No backup.
10. **On the phone, in the app's private storage and not encrypted there:** the opened copies of files (up to 256 MB), the cache of conversations, and the queue of messages still to send — which now also holds the keys of files waiting to go. Android does not back the app up (`allowBackup` is false).
11. **Deleting is not forensic.** The archive file is rewritten without the message; the freed blocks of the phone's storage are not overwritten, and a copy outside the app is out of reach. The sealed file is removed from the server when its own sender deletes the message for everyone (`23569a4`); otherwise it stays there, unreadable.
12. **What the server still sees:** who writes to whom and when; sizes in buckets (128 bytes for a message, sixteen sizes per doubling for a file); in a group, which chain and number each message has and who was handed which chain when; that a message was edited or deleted; reactions; read state. Statuses, profile pictures and group names are not encrypted.
13. **A sign-in that could not register its keys** still takes the account over when it later connects.
14. **Video:** whether a given phone's encoder accepts these settings is known only on that phone. The fallback is the old behaviour, so the worst case is what the released app does today.

**Deploying, when the time comes.** Two migrations now, both additive: 0008 and 0009. The owner applies them in the D1 console — the statements, the check and the order of the steps are in the next entry. *Until 2026-11-24 this paragraph gave two `npx wrangler d1 execute` commands and said "then deploy the Worker". The owner has no PC and cannot run either (rule 8); a deployment is a merge.* A Worker without the tables answers 501 for what it cannot do yet, and the app then carries on as before in conversations that were never encrypted.

**Next.** (1) **Two phones.** *(There is no test backend, as this said until 2026-11-24: the owner has one backend. The order is in the next entry — SQL, merge, then the APK from the release page on two phones.)* Go through: sign-in, a chat, a photo, a voice message, a video, a group of three, removing a member, deleting a message, signing out. (2) A way for a member to ask for a chain again (limit 5). (3) Sealing what the phone keeps at rest (limit 10). (4) The mark in the chat list and in notifications; a QR code. (5) Key backup. (6) R8, and `targetSdk` (34 today). Then the review of the whole and the merge. *(2)–(6) are done, all but `targetSdk`, which was left where it is on purpose — the "E2EE Batch 6" entry.*

### E2EE: handed to the owner — SQL for the console instead of commands; where every part stands (2026-11-24)

**Does this reach users? No.** Documentation only. Pull request #98 is still open; nothing is merged or deployed.

**What went wrong, and the rule that changed.** The report that went with `6dc0967` told the owner to run two `npx wrangler d1 execute` commands and offered "deploy this branch with wrangler" as one of two ways forward. The owner has no PC and no terminal, only a phone and the Cloudflare dashboard, had said so on 2026-11-23, and had to say it again. Rule 8 at the top of this file now says it where every agent reads it.

**The SQL for the D1 console** (dashboard → D1 → `nchat-db` → Console). Seven statements, one at a time, in this order. They are migrations 0008 and 0009 without their comments and with `IF NOT EXISTS`:

    CREATE TABLE IF NOT EXISTS user_crypto_keys (
      user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
      identity_public_key TEXT NOT NULL,
      signed_prekey_public TEXT NOT NULL,
      signed_prekey_signature TEXT NOT NULL,
      updated_at TEXT NOT NULL DEFAULT (datetime('now'))
    );

    CREATE TABLE IF NOT EXISTS one_time_prekeys (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      public_key TEXT NOT NULL,
      created_at TEXT NOT NULL DEFAULT (datetime('now'))
    );

    CREATE INDEX IF NOT EXISTS idx_one_time_prekeys_by_user ON one_time_prekeys(user_id, id);

    CREATE TABLE IF NOT EXISTS group_sender_keys (
      group_id TEXT NOT NULL REFERENCES groups(id) ON DELETE CASCADE,
      sender_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      chain_id TEXT NOT NULL,
      recipient_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      recipient_identity_key TEXT NOT NULL,
      envelope TEXT NOT NULL,
      created_at TEXT NOT NULL DEFAULT (datetime('now')),
      PRIMARY KEY (group_id, sender_id, chain_id, recipient_id)
    );

    CREATE INDEX IF NOT EXISTS idx_group_sender_keys_by_recipient ON group_sender_keys(group_id, recipient_id);

    ALTER TABLE media_attachments ADD COLUMN sealed_for_user TEXT;

    ALTER TABLE media_attachments ADD COLUMN sealed_for_group TEXT;

**The check** — it must list four names: `user_crypto_keys`, `one_time_prekeys`, `group_sender_keys`, `media_attachments`:

    SELECT name FROM sqlite_master
    WHERE (type = 'table' AND name IN ('user_crypto_keys', 'one_time_prekeys', 'group_sender_keys'))
       OR (name = 'media_attachments' AND sql LIKE '%sealed_for_user%' AND sql LIKE '%sealed_for_group%');

**How this was verified** (in the Worker's test database, 2026-11-24; the test was not kept):
- Run one statement at a time on a database that has migrations 0001–0007, the seven statements give exactly the schema that the files 0008 and 0009 give (every row of `sqlite_master` compared).
- The check lists nothing before, three names after the first five statements, three after the sixth, four after the seventh.
- Run a second time, the five `CREATE`s do nothing and the two `ALTER`s answer `duplicate column name`; nothing changes.
- **It may be run before the deployment.** The code that is live today (`main` at `d33f490`) was run against a database that has 0008 and 0009: all its 206 tests pass (32 + 174), the backup round-trip among them. Every statement in that code names its columns, and the backup reads the schema from `sqlite_master`, so the new tables are in the nightly backup from the first night.
- Not known: whether the console takes several statements in one paste. One at a time works either way.

**The order proposed to the owner, 2026-11-24 — not yet answered.**
1. The owner runs the seven statements and the check.
2. The owner says "merge". The merge is the deployment of the backend (rule 6). **No version bump in it:** `version.json` stays at 85, so no installed app is offered an update (`AutoUpdater`: `remoteCode <= VERSION_CODE` → nothing). The APK workflow on `main` replaces the file of release `nchat-v1.0.77` with the new build. Check `Workers Builds: nchat-friends` on the merge commit.
3. The owner installs that APK on two phones from the release page and goes through: sign-in, a chat, a photo, a voice message, a video, a group of three, removing a member, deleting a message, signing out.
4. Then the version bump (86, 1.0.78) as a change of its own. That is the moment every user is offered the new app. Until then two builds are called 1.0.77; that is the price of testing before everybody is asked to update, and it ends with step 4.
5. Phase 2 (§33).

Going back, if step 3 goes wrong: the backend rolls back with a tap (dashboard → the Worker → Deployments). Two phones that have already exchanged sealed messages keep them only in the new app; the old app shows such a row as text it cannot read.

**Where every part of the E2EE programme stands.** "Built" means: code and tests on the branch, CI green. By rule 4 nothing here may be called finished, because none of it is deployed.

| Part | Batch | Built and tested | Live for users |
|---|---|---|---|
| Keys on the server and in the app | 1, 2 | yes | no |
| Messages to one person: texts, locations, edits | 3 | yes | no |
| Whose keys: one phone per account, security code, notice when keys change, lock and "Not encrypted" | 3 | yes | no |
| Group messages | 4 | yes | no |
| Photos, videos, voice messages, documents | 5 | yes | no |
| Media made smaller: photos (already), voice messages, videos | 5 | yes | no |
| A deleted message leaves the phone; a sealed message is not replaced by a readable one | 6 | yes | no |
| Backup of encrypted history (a reinstall loses it) | 6 | **no** | no |
| A QR code for the security code | 6 | **no** | no |
| Lock marks and key-change notices in the chat list and in notifications | 6 | **no** | no |
| Sealing what the phone itself keeps (cache, queue, opened files) | 6 | **no** | no |
| A way for a group member to ask again for a chain they could not open | 6 | **no** | no |
| A smaller app (R8); `targetSdk` above 34 | 6 | **no** | no |

*(2026-11-24, later: the last six rows of this table are out of date. All but `targetSdk` are built — the table in the next entry replaces this one.)*

**About the letters.** The owner speaks of phases by letter. That plan was given in a session before these entries; this file records only that "Phase A" was the key infrastructure (the Batch 1 entry). Do not guess what the other letters were: name the parts by what they are, as in the table.

### E2EE Batch 6 — the rest: a chain handed over again, what the phone keeps, marks outside the conversation, the QR code, the backup, a smaller app; and the app started in CI for the first time (2026-11-24)

**Does this reach users? No.** Pull request #98, branch `arena/1eff4ead-nchat-kotlin`, still open. Nothing merged, nothing deployed, nothing released. **No change to the database in this batch:** the seven statements of the entry above are still all the owner has to run. **Nothing has run on a phone** — but for the first time something has run on Android: see "What an emulator has shown" below, and what that does not cover.

The owner asked on 2026-11-24 what of the last part was done and what was left, and to finish what was left before testing on real phones. This entry is the answer. Five of the six parts are built. The sixth, `targetSdk`, was looked into and deliberately not changed: rule 40 says why, and it needs a decision of the owner's.

**What changed — tests first, as before.**

| Tests only (red) | Made green by | What |
|---|---|---|
| — | `4922811`, `261a79b` | The encryption tests also run on Android itself: emulators of Android 7 (API 24) and Android 14 (API 34), in a workflow of their own. |
| `eeee9b2`, `fff7318`, `cf9233d` | `e859cde`, `32a156c` | A group member who could not open the envelope that handed them a chain says so and is handed it once more. A defect of Batch 4 fixed on the way (rule 30). |
| `362c947` | `3ae8c8c` | What the phone keeps beside its keys — cached conversations, the lists with their previews, the queue of messages to send, drafts — is sealed for the account that is signed in. |
| `ceaef66`, `aa00f2b` | `9aa8e57` | The chat list, the Groups tab and notifications say what the conversation says about encryption. |
| `1fade2e` | `4d77463` | The security code can be scanned as a QR code instead of read out. |
| `c0884f2`, `ebddf5a`, `b65a6ab`, `462e541` | `442f710`, `f8ffca6` (tests and code), `c24e5d1`, `903a651` | A backup of the encrypted history: one file under a passphrase, Settings ▸ Chat backup. |
| `395d187`, `0af83df` | `5b79a88`, `43946f7` | The release leaves out what nothing uses: 32.1 MB → 22.8 MB. A check of every built APK holds it to that. |
| `1e17aa1` | `9516f1f`, `1aa098a`, `6739213` | The app is started on both emulators, built the way the release is built, and has to show its sign-in screen. |
| — | `a3f2d6c` | Two tests that could fail by chance (rule 39). |

**The rules the code follows — keep them when changing it.** Numbered on from the entry before last.

29. **A chain that did not open is handed over once more** (`POST /groups/:id/keys/again`, `E2eeClient.askGroupKeyAgain`). The first envelope that hands a member a chain is otherwise kept for good, so one that does not open on their phone (the session it was sealed on is gone there) shut them out until the sender made a new chain. Now that member says so: the server empties *their own* envelope, *for the keys they have now*, and nothing else — the row stays, so it is still known that they were to hold the chain, and a member who left with such a row still makes the chain stale. An emptied envelope is not handed out, counts as "does not hold the chain" (a message under that chain is refused with `409 roster_changed` until it has been handed over again), shows in the roster as `again: true`, and is the one envelope a later hand-over replaces, when it is for the same keys. The sender hands it over on a session started anew from the member's key bundle. The app asks once per chain while it runs; a second envelope that does not open either is not chased further. (Until the mutation pass of this entry the code also treated "opened, and held something else" as a case of its own. No honest sender produces that, nothing could test it, and it is gone: every envelope that does not yield the chain is asked about once.) No new table or column. **What it does not do:** a chain handed over again opens what is sent from then on, not the messages that were missed — the sender's chain only moves forward.
30. **An absent chain is looked for again when a later message arrives** (`Lacking.absentUpTo`). Batch 4 remembered "the server has no envelope for me" per chain for as long as the app ran. A member who was added to a group and opened it before the sender's next message was then never handed the chain on that run of the app, and read nothing from that sender until a restart. "Absent" is now remembered up to the message it was found absent at; a later message asks again.
31. **What the phone keeps is sealed for the account that is signed in** (`LocalSeal`, `LocalFiles`, the stores under `data/local/`). A file is `00 N C S` ‖ version ‖ key id ‖ sealed content; the sealing key and its id are derived (HKDF) from the account's storage key — the one the Android Keystore protects and signing out erases *(from 2026-11-25: "Log out and erase" erases it; "Log Out" keeps it, and what is sealed with it waits for the account)* — never that key itself, and the place a file is kept in is part of what is sealed, so one store's file does not open as another's. Reading answers one of five things: absent, readable (and whether it was still unsealed), locked (sealed for this account, the key cannot be had right now), foreign (another account's, or moved from another place), damaged. The rules: with nothing to seal with, nothing is written — never unsealed instead; a file left by 1.0.77 is read once and sealed; conversations that are never opened are sealed by a sweep at start-up, which also removes what an interrupted write left; a locked file is left exactly as it is; a foreign file counts as nothing and is replaced; a damaged queue of unsent messages is not written over. **Not sealed, on purpose:** the list of blocked contacts (it has to outlast a sign-out), voice messages waiting to be sent, the opened copies of sealed files (inside the account's directory, erased at sign-out), the wallpaper choice. *(From 2026-11-25: the first three outlast "Log Out" and an expired session, and are removed by "Log out and erase" and when a phone starts anew for an account — rules 47 and 48. The list of blocked contacts comes back from the server; a block that had never reached the server does not.)* File *names* still show which conversations there are.
32. **Outside the conversation the marks go by the date alone** (`EncryptionMarks.chatListMark`, `groupListMark`, `notificationBody`). A row of the chat list shows a lock when the chat is encrypted; where a contact's security code changed and was not looked at yet, that replaces the preview ("Security code changed", "… — messages are waiting", "Encryption keys could not be read"); a preview of words the server could read says "Not encrypted" first — in a chat that is encrypted, from the moment it became so on this phone. The Groups tab shows the same; a notification says "Not encrypted · …". A change of a contact's code while the app runs is announced once per change and the announcement is taken back when the chat is looked at; a change that was already there when the app started is on the row only. A group's date is never used for a chat with one person, nor the other way round.
33. **The security code can be scanned** (`SecurityCode.qrText`, `scanned`; `SecurityQr`). The QR code holds `NCHAT-SC1:` and the sixty digits — nothing the screen does not already show. Scanning answers one of three things: the same code (the chat is marked verified for the key on screen, exactly as the tick does), a different code (said in words; nothing is marked), not a security code at all. ZXing, with its own camera screen; no Google Play services.
34. **A backup is one file under a passphrase** (`E2eeBackup`, `EndToEnd.backUp` / `restore`, `ChatBackup`, Settings ▸ Chat backup). Signing out erases the keys messages were opened with and with them everything they opened; this is the way to keep it. *(From 2026-11-25: "Log out and erase" does that, and a phone that is new to the account never had them; "Log Out" keeps them. The backup is for a new phone and for after erasing.)* The file: `NCHATBK1` ‖ rounds ‖ salt ‖ account tag ‖ key check, then AES-256-GCM in pieces of 64 KiB. The key comes from the passphrase by PBKDF2-HMAC-SHA-256 — 600,000 rounds, written out in `E2eeBackup.stretch` because Android offers it only from version 8 — then HKDF over the heading. Every piece is sealed with its number and with whether it is the last: pieces cannot be swapped, left out, repeated, taken from another file, or cut off the end. The account tag turns another account's file away before the passphrase is tried; the key check tells a wrong passphrase from a damaged file; a file relabelled for another account opens under no passphrase. Spaces around a passphrase and the way a keyboard composes its letters are not part of it. A passphrase has at least ten characters, five of them different. What is inside the file is read as carefully as the outside (an unknown record, one that stops half way, a length of 2 GB: "damaged", never a crash). **In it:** for every chat every entry of the archive — what was said, and for a file the pointer and the key that opens it. **Not in it:** the account's keys (a backup brings back what was said, never the ability to read what arrives), and the files themselves, which stay on the server. It is written and read through the system's file picker: no storage permission, and the app never learns where the file went. A file is left behind only when it holds something.
35. **The archive names its chats, and restores in order** (`E2eeArchive.chats`, `entries`, `restore`). A chat's file is called by a hash of the chat, so the directory names nobody — and nothing but the chat led to its file. Each file now carries one sealed line that says which chat it is of; a file that has lost the line gets it back with the next message, and until then is *counted* as unreadable (the backup screen says "2 chats could not be read … and are not in the file") instead of being left out quietly. Restoring adds what is missing and replaces nothing the phone kept itself; what it brings back goes in *before* what the phone has kept since, because the entry of a message written last is its newest form and a backup is older than what came after it. A damaged file gives back what stands before the damage and says how much that was.
36. **After a restore everything kept as "can't be shown" is let go and fetched again** (`ChatRepository.historyRestored`). In the conversations in memory, in the copies on the phone, in the previews. *Everything* of an open conversation goes, not just the rows that could not be read: paging picks up below the oldest row a conversation holds, so rows taken out of the middle would never be asked for again. Only what has not reached the server yet stays.
37. **The release is shrunk — code that nothing uses is left out — and nothing else is done to it** (`app/proguard-rules.pro`, `minifyEnabled true`, `android.enableR8.fullMode=false`). No renaming (a crash report still names its class; whatever is stored under a class's name still finds it), no rewriting of what stays, the app's own code kept whole, `org.webrtc.**` kept whole (its native library calls back into it by name), resources not shrunk. `.github/scripts/release_contents.py` reads the classes every built APK defines and holds them to two lists: `REQUIRED` — one class for each way of being reached by name only (the manifest, a layout file, native code, a service file, a generated serializer) — and `UNUSED`, the icon families the app never draws. **When a library is added that is reached by name, add a class of it to `REQUIRED` and a rule to `proguard-rules.pro` in the same commit.** Switching shrinking off is one line: `minifyEnabled false`.
38. **The app is started in CI, built the way the release is built** (build type `smoke`; `.github/scripts/on_emulator.sh`, `app_start_check.py`). `smoke` takes everything `release` sets — the same code, the same shrinking — signed with the debug key and with the emulators' x86 code added; an address that leads nowhere is built in. After the encryption tests it is installed and launched on both emulators and has to stay up, leave no crash of its own in the log (Java, native, or "not responding") and show "Welcome Back" and "Sign In" in a window that is its own. The two questions the app asks through the system on a first run — may it notify, may it stay running in the background — are answered beforehand; they would be the window in front. **It gets no further than the sign-in screen:** behind it is the server, and there is one. (An emulator could be driven further against a backend started inside the CI job; that was not built.)
39. **A test that says "this is not in the sealed data" looks for something that cannot be there by chance.** Sealed bytes are as good as random. A test of the key store looked for `bob` in a few thousand characters of base64 and failed on the Android 14 emulator — three given letters are there about once in ninety runs. A test of the stores looked for `m1` in sealed bytes: about once in a hundred and fifty. Neither was a defect in the app, and both had been in the suite for days. Look for at least five characters, or for characters the encoding does not have; `LocalStoresTest.assertNothingReadable` refuses a shorter word.
40. **`targetSdk` stays at 34 until the owner has decided how messages arrive in the background.** Looked into on 2026-11-24 and deliberately not changed. Messages reach a closed app through `BackgroundSyncService`, a foreground service of type `dataSync` that holds the realtime connection — there is no third-party push. For an app that targets API 35 (Android 15) or later, Android lets `dataSync` services run for six hours in twenty-four, then calls `Service.onTimeout` and, if the service does not stop within seconds, ends the app with an error. So on a phone with Android 15 or later, raising `targetSdk` as the code stands would stop messages arriving after six hours without the app being opened, and crash it once a day. It is not a number to raise; it is a decision — another service type (`specialUse`, or `remoteMessaging`), or push — and it belongs with the push question already listed under Phase 2/6 in §33. Nothing forces it today: the app is not on Google Play, and Android installs apps that target 34 without complaint. (All of this is the Android 15 documentation as remembered — this session cannot reach it — and none of it was tried on a device: read it again before acting on it.) Two smaller things come with it when it is done: a newer build toolchain (`compileSdk` 35 is said to need Android Gradle Plugin 8.6 and Gradle 8.7; today 8.2.0 and 8.2; not tried), and the camera screen of the scanning library, which is the only screen that is not already drawn edge to edge (`MainActivity` calls `enableEdgeToEdge()`).

**What an emulator has shown — and what it has not.** At `6739213`, on Android 7 (API 24) and on Android 14 (API 34), in run `45442075648`:
- 286 tests of the encryption, 0 failed, on each. They run against Android's own cryptography, its Keystore and its file system — among them the three that exist only there (`KeystoreStorageDeviceTest`) and the backup's key derivation.
- The app, **shrunk as the release is**, started on each and showed its sign-in screen: "started; the first screen shows 'Welcome Back', 'Sign In'". In the two runs before the start check answered the battery question beforehand — one unshrunk (`45438081121`), one shrunk (`45440080896`) — the app had come up just as far: to that question.
- **Not shown, because it cannot be reached without the server:** everything behind sign-in. No chat, no sealed message between two installations, no photo, voice message, video or call, no camera, no notification, no file picker, no update over 1.0.77. An emulator is also not a phone: no real Keystore hardware, no vendor's battery saver, no real encoder.

The first launch found something at once, twice. *First:* the app was behind a window of the system — "Let app NChat stay connected in the background?" — on its first run, before anybody has signed in. That is how it was written (`ServiceLocator.maybeAskBatteryOnce`, once per version, long before this work), not a fault of this batch; whether a first-time user should meet that question before the sign-in screen is the owner's to say. *Second:* the flaky test of rule 39.

**Evidence.**

- CI at `6739213`, all three workflows green: backend `45442098594`, APK `45442075571` ("22.8 MB, 11712 classes; everything reached by name is there, nothing of the unused icon families is"), emulators `45442075648`. The run before shrinking, `45438081142`, failed at the new check exactly as meant: "32.1 MB, 31631 classes; 4 problem(s): shipped although not used: androidx.compose.material.icons.filled.AcUnitKt" — and named nothing as missing, which is what shows the `REQUIRED` list itself to be right.
- Tests-only commits seen red: `eeee9b2` (backend and APK, in CI), `362c947` (APK, in CI), `0af83df` (APK, in CI). `ceaef66`, `1fade2e`, `c0884f2`, `ebddf5a`, `462e541`, `1e17aa1`, `395d187` were seen red on the build machine before the code was written (unresolved names) and pushed together with it; a `[red]` head commit skips the emulators.
- Local, at the last commit of this entry: Kotlin harness (`tools/jvm-tests.sh`) 352 tests, 0 failed — it now also compiles the app's stores and models, with stand-ins for the three Android names they touch. `worker/`: typecheck clean, 105 tests in 17 files and 177 realtime. The scripts under `.github/scripts`: 39 tests.
- **Mutation testing in this round, by part:**

  | Part | Defects | Caught by the tests as they were | Caught after a case was added | Change nothing a test can observe |
  |---|---|---|---|---|
  | Sealing on the phone (`LocalSeal`, `LocalFiles`, the stores) | 46 | 40 | 5 | 1 |
  | Marks in the lists and in notifications | 32 | 30 | 1 | 1 |
  | The backup (`E2eeBackup`, the archive, `EndToEnd`, the screen's sentences) | 81 | 74 | 5 | 2 |
  | A chain handed over again — server | 18 | 15 | 2 | 1 |
  | A chain handed over again — app | 20 | 11 | 5 | 1, and 3 sat in code that was then removed |
  | **In all** | **197** | **170** | **18** | **6, and those 3** |

  Two footnotes. In the backup's row, the test of whole-record pieces was added while the pass was still running: a defect tried after it may have been caught by it rather than by "the tests as they were". And the pass over the chain handed over again was the last to be run — it had been built without one — and it is the row that looks worst, which is the reason to run one.

- **What the mutations found that the tests had missed** — each is now a test. *In the app's half of "hand the chain over again", nine changes of twenty went unnoticed.* The code was right, but one test passed for the wrong reason — it never let the phone meet the chain on a page first, so "nothing there yet" had no message to be absent up to — and three situations had no test: the same envelope met twice is not a second one; a chain that came after all is not asked about; an absent chain is asked for once for each new message, not on every page. Three of the nine sat in two branches no honest sender reaches; those were removed (`32a156c`). On the server: a member who asked again and then left, or registered other keys, still counts against the chain. *The serious one, in the backup:* with the piece number, or the "last piece" mark, taken out of a backup's sealing, every test still passed. A reordered or shortened file was turned down — but only because a record happened to be torn at the piece boundary; a file whose records end where its pieces end would have been accepted reordered, or cut short. The test now builds exactly that file (`piecesThatEndWhereRecordsEndAreStillHeldInTheirPlaces`). *Also:* a chat read after the account had signed out read as empty, and the backup would have been written to its end with one chat out of two; the count of unreadable chats could be dropped unnoticed; a group's date could be taken for a chat with one person. And one thing that was a wrong decision rather than a missing test: a backup whose content had all been read before a sign-out was refused — the worst moment to refuse one; it is now finished.
- Not covered by any test: `ChatBackup` (the file picker's streams), the backup screen itself, `historyRestored`, the QR picture and the camera, the marks as drawn, and what `RemoteChatRepository` does around all of it. They are compiled by CI and read.
- The emulator numbers above are those of `6739213`. The commits after it (`462e541` … `32a156c`) add tests and take one branch out of `E2eeClient`; their run is the one on the head of the pull request, and its numbers are in the pull request's text.

**What the owner must know before this is released.** This replaces the list in the entry before last.

1. **Nothing here has run on a phone.** The first item on purpose. Two emulators have run the encryption tests and have started the app as far as its sign-in screen; everything behind that screen runs for the first time on the owner's phones.
2. **The app is now shrunk, and that is part of what the phone test tests.** Every screen runs with library code left out that the build judged unused. It starts on both emulators; the rest is unproven. A fault from it looks like a crash that names a missing class or method. One line switches it off.
3. **Verifying is something two people have to do** — by reading sixty digits or by scanning. The camera has never been tried. The first keys a phone sees for a contact are taken on trust.
4. **In a group, who is a member is the server's word.** Unchanged.
5. **A group becomes encrypted when every member has keys, and not before.** Unchanged.
6. **A chain handed over again opens what is sent afterwards, not what was missed.**
7. **Signing in again, or reinstalling, gives an account new keys** — and without a backup the encrypted history is unreadable from then on. Every contact sees "security code changed" once.
8. **The backup is made by hand.** Nothing reminds anybody; a backup is as old as the day it was made, and what came later is not in it. The passphrase cannot be recovered by anybody. Whoever gets the file can try passphrases for as long as they like — the file is as safe as the passphrase is good. A backup made before a message was deleted still holds it. A restored file is believed like the phone's own memory, so only a file the user made themselves should be restored. Photos and files come back as long as the server still has them.
9. **Making the backup's key takes time**: between about three and thirteen seconds on the emulators, depending on the machine that ran them; unknown on a phone. The screen says so. If it is too slow on the owner's phones, it can be made about ten times faster with a hash written out by hand instead of Android's — not done without that reason.
10. **One phone per account.** The web client cannot open sealed messages.
11. **What the phone keeps is sealed — against a copy of the files, not against an unlocked phone.** Somebody who holds the phone unlocked, with the app signed in, reads what the owner reads. The exceptions are in rule 31.
12. **Deleting is not forensic.** Unchanged.
13. **What the server still sees:** who writes to whom and when; sizes in buckets; in a group, which chain and number each message has, who was handed which chain when, and now also that a member asked for a chain again; that a message was edited or deleted; reactions; read state. Statuses, profile pictures and group names are not encrypted.
14. **A sign-in that could not register its keys** still takes the account over when it later connects. Unchanged.
15. **Video:** whether a given phone's encoder accepts the settings is known only on that phone. Unchanged.
16. **`targetSdk` is still 34, on purpose** (rule 40). It costs nothing today and needs the owner's decision before it changes.

**Where every part of the E2EE programme stands.** "Built" means: code and tests on the branch, CI green. By rule 4 nothing here may be called finished, because none of it is deployed. This replaces the table in the entry above.

| Part | Batch | Built and tested | Live for users |
|---|---|---|---|
| Keys on the server and in the app | 1, 2 | yes | no |
| Messages to one person: texts, locations, edits | 3 | yes | no |
| Whose keys: one phone per account, security code, notice when keys change, lock and "Not encrypted" | 3 | yes | no |
| Group messages | 4 | yes | no |
| Photos, videos, voice messages, documents | 5 | yes | no |
| Media made smaller: photos (already), voice messages, videos | 5 | yes | no |
| A deleted message leaves the phone; a sealed message is not replaced by a readable one | 6 | yes | no |
| A way for a group member to ask again for a chain they could not open | 6 | yes | no |
| Sealing what the phone itself keeps | 6 | yes | no |
| Lock marks and key-change notices in the chat list and in notifications | 6 | yes | no |
| A QR code for the security code | 6 | yes — the camera never tried | no |
| Backup of encrypted history | 6 | yes — the screen and the file picker never run | no |
| A smaller app (R8) | 6 | yes — starts on two emulators; nothing behind sign-in has run shrunk | no |
| `targetSdk` above 34 | 6 | **not done, on purpose** (rule 40): it needs a decision about background delivery | no |

**Next.** Unchanged in its order, with more to look at in step 3:
1. The owner runs the seven statements and the check (the entry above). They may be run before the merge.
2. The owner says "merge". No version bump in it.
3. Two phones, from the release page: sign-in, a chat, a photo, a voice message, a video, **a call**, a group of three, removing a member, deleting a message, signing out. **And for this batch:** the update over 1.0.77 keeps its chats and drafts; the chat list shows locks; each phone scans the other's security code; a backup is saved, the phone signs out and in again, the backup is restored and the old messages are back.
4. The version bump (86, 1.0.78), as a change of its own.
5. Phase 2 (§33) — and with it the decision of rule 40.

### PR #98 merged and deployed — encryption is on the backend, the new app is on the release page and offered to nobody yet (2026-11-24)

**Does this reach users? The backend: yes, every user, since 18:29:40 UTC. The app: only somebody who downloads the file from the release page by hand.** `version.json` still says 85 / 1.0.77, so no installed app is offered an update. Until two people have the new app, no message is encrypted: the app that users have writes and reads readable messages as before, and the new backend takes them as before. **Nothing has run on a phone.** By rule 4 nothing here may be called finished.

**What the owner said and did (2026-11-24).**
- *"I ran the sqls and all were successful"* — the seven statements of the entry "E2EE: handed to the owner". Whether the check query was run, and what it listed, was not said. The database cannot be looked at from the sandbox; this is the owner's word.
- Asked whether to merge, in the words "merge", "pull request #98" and "the backend goes live", the owner did not understand the question. Asked again as "Do you want me to publish the new app now?", with what follows from each answer: **yes**. Rule 12 at the top of this file is new for that reason.
- Before the merge the owner had downloaded the APK from the release link and asked whether to install it over the installed app. That file was still the old build (31,131,359 bytes, built from `e01bdec` at 17:19:04 UTC); installing it changes nothing.

**What was done.** `gh pr merge 98 --merge`: merged 2026-11-24 18:28:53 UTC, merge commit `72c3d130eb352250778b07bd7cd500c5b61a8514`. Its tree is the branch's last commit (`fbd683a`) plus `NChat_Master_Prompt.txt`, which the owner had uploaded to `main` the same day (`e01bdec`).

**What the checks show**, all on `72c3d13`:

| Check | Result |
|---|---|
| `Workers Builds: nchat-friends` — this is the deployment of the backend | success, 18:29:40 UTC; build `054bf904-b28a-4404-a82f-6e34e2adbf2b`, version `62c060e2-0511-474b-aed9-e8ddcd63b541` |
| `Cloudflare backend` (typecheck and tests), run `45460009144` | green |
| `Build NChat APK`, run `45460009064` | green: unit tests; signature and version verified; 22.8 MB, 11,712 classes, nothing of the unused icon families; asset published |
| Release asset `nchat-ui-lab.apk` of `nchat-v1.0.77` | 23,939,247 bytes, updated 18:35:27 UTC (before: 31,131,359 bytes) |
| `Encryption tests on Android`, run `45460009340`, API 34 | green: 290 tests, 0 failed; the app starts and shows its sign-in screen |
| The same run, API 24 | **first attempt did not end and was cancelled; second attempt green**: 290 tests, 0 failed; the app starts and shows its sign-in screen. See below |

**The API 24 job that did not end — and what is not known about it.** In the first attempt the 290 tests passed on API 24 (the report step, which always runs, says so). Then the step "Run the tests on the emulator" went on for 32 minutes (18:34:01 to 19:05:52; it takes three to five) and was cancelled by hand. No "App start" line was written, so it stuck after the tests and before the app's start had been judged: in Gradle's clean-up, or in one of the `adb` commands of `on_emulator.sh`. Which one is **not known**: a cancelled job commits no log (the step that does runs on `failure()` only), and a job's log cannot be fetched from the sandbox. The second attempt (`gh run rerun 45460009340 --failed`) was green in 4 min 15 s. The same tree had passed on API 24 at `6739213`, `32a156c` and `1ac6b6d`. So: about one job in seven stuck, once, cause unknown. An emulator that stopped answering is the likeliest; an app that hangs when it starts on Android 7 is not excluded. `on_emulator.sh` puts no time limit on anything it runs — step 2 of "Next". **Found on 2026-11-25:** it was `adb install` that never returned, on the emulator of Android 7 and before the app was there at all — the next entry.

**Not checked, and why.**
- **The live backend was not called.** The sandbox reaches GitHub and nothing else. That Cloudflare built and deployed version `62c060e2…` is what its check-run says; that it answers is not known from here. The owner's first sign-in and first message are that check.
- **The database** — the owner's word, above.
- **The published file was not downloaded** (same reason). Its size and time are from the release API; what is in it, from the checks of the build that made it.
- **A phone.** The published APK is the first shrunk build (R8) anybody can install, and the first to seal the files of an installation that 1.0.77 wrote readable. Both were tested off a phone only.

**Two builds are called 1.0.77 until the version bump.** The new one has Settings ▸ Chat backup ("Keep encrypted messages when you sign in again"); the old one does not. The new file is about 23 MB, the old one about 30 MB.

**What the owner was told before testing** — each of these looks like a defect to somebody who does not expect it:
- **Two phones need two accounts.** One phone per account: the second phone to open the new app with the same account is signed out, with "This account was signed in on another phone".
- **Know the password before the sign-out test.** The backend has no password reset.
- **After signing in again, the encrypted messages from before show as "🔒 This message can't be shown on this phone"** — unless a backup was saved before and is restored after. That is the design (the keys never leave the phone), so the backup is tested before the sign-out.
- A chat shows a lock only when both phones have the new app and a message has been sent since; a chat with somebody on the old app looks as it always did.
- If the app stops: the next start shows "NChat stopped last time" with a "Copy report" button.

**Where the lettered phases come from.** `NChat_Master_Prompt.txt`, in the root of this repository on `main` since `e01bdec` (2026-11-24 17:17 UTC, uploaded by the owner). Its §6, "Complete user journey", has phases A–R: A onboarding · B registration · C login · D profile · E home · F contacts · G one-to-one messaging · H message actions · I groups · J media and files · K voice messages · L calls · M status · N search · O notifications · P privacy and security settings · Q end-to-end encryption · R logout and re-entry. Its §14, "Implementation order", has the numbered phases 0–11 — the ones of §33 here; end-to-end encryption is Phase 9 there and was taken ahead of 2–8 because the owner asked for it on 2026-11-23. Its §17 and §18 (honest reporting, definition of done) ask what rules 4 and 11 here ask. Read it when the owner speaks of a phase by its letter.

**Phase Q against what is built.** The owner asked on 2026-11-24 whether the lettered phases were complete. Phase Q is the only one this programme was about; A–P and R are the rest of the product and were never called complete (§18.1, §33).

| Phase Q asks for | State |
|---|---|
| Identity keys | built |
| Device keys | **no**: an account has one identity key and one phone; there is no key per device |
| Prekeys | built: one signed prekey; one-time prekeys, topped up. *(2026-11-27, pull request #101, merged that day: the signed prekey is replaced every week and the replaced ones are kept a month or more — the entry "The signed prekey is replaced every week…")* |
| Session establishment | built |
| Forward secrecy | built |
| Post-compromise security "where supported" | built between two people (a new key agreement with every change of direction). In a group: a new chain when somebody leaves, when a member's keys change, after 2,000 messages or after 30 days |
| Group encryption | built |
| Key rotation | **partly.** Message keys change with every message, chains as in the row above, a one-time prekey is used once. **The signed prekey is made once and never replaced** while the installation lives (`E2eeKeys`: `current() ?: create()`, and nothing renews it). Signal replaces it regularly. A session that starts when the one-time prekeys have run out rests on that one key. This was not in any list of limits before today. *(Built and merged on 2026-11-27, pull request #101 — the entry "The signed prekey is replaced every week…")* |
| Device linking | **not built** |
| Multi-device support | **not built** — one phone per account. The website cannot open sealed messages |
| Key verification; safety numbers | built: the security code as a number and as a QR code, the tick, the notice when a code changes, sending held when a verified code changes |
| Encrypted attachments | built |
| Secure local key storage | built: Android Keystore; what the phone keeps beside its keys is sealed |
| Recovery considerations | built as far as one phone goes: the history as a file under a passphrase. The account's keys are not in it; signing in again gives new keys, and every contact sees "security code changed" once |
| Backup encryption | built: the user's backup file (above), and the nightly backup of the database (PR #97) |
| Key deletion behaviour | built: signing out erases the keys and everything they opened, at once and without the network, and the server is told to stop handing the identity key out; a deleted message leaves the phone's archive. *(Changed on 2026-11-25, on pull request #100: that is now "Log out and erase"; "Log Out" keeps the keys and the messages on the phone for the same account — the entry "Log Out keeps the messages…" of 2026-11-25)* |

The file also says (§6, Phase Q): *"Do not claim E2EE is complete until the client encryption, server storage, key lifecycle and interoperability tests prove it."* By that measure, and by rule 4: **not complete.** Three things stand between: the two rows marked "not built", the signed prekey, and a run on phones. *(2026-11-27: the signed prekey is built and merged; the owner decided that one phone per account stays, so the two rows stay "not built" on purpose. What is still missing is a run on phones of everything that came after the owner's test of 2026-11-25.)*

**Where every part of the E2EE programme stands.** The table of the entry above, with its last column split in two: for every row, **backend deployed: yes; app published: yes, offered to nobody; seen working on a phone: no.** `targetSdk` above 34 is still not done, on purpose (rule 40).

**Next.**
1. **The owner, two phones, two accounts, the file from the release link:** the update over 1.0.77 keeps the sign-in, the chats and the drafts; sign-in; a chat (the lock appears); a photo, a voice message, a video, a call; each phone scans the other's security code; a group of three; removing a member; deleting a message; a backup saved; sign out and in again; the backup restored and the old messages back.
2. *(Done on 2026-11-25 — the next entry.)* **`on_emulator.sh`: a time limit on everything it runs,** and, when one runs out, what the emulator still answers (is it attached, what is in front, the log, the traces of an app that does not respond) written where the failure step commits it. A job that sticks must end red with a log, not run until somebody cancels it. Tests first, with an `adb` that never returns.
3. **The version bump** (86, 1.0.78: `app/build.gradle` and `version.json` together), as a change of its own, after the owner's test. That is the moment every user is offered the new app. *(Done on 2026-11-27 on the owner's word — after the owner's test of 2026-11-25, and before any test of what pull requests #100 and #101 brought; the entry "Pull request #101 merged and the backend deployed; version 1.0.78…".)*
4. *(Built and merged on 2026-11-27, pull request #101 — the entry "The signed prekey is replaced every week…".)* **The signed prekey replaced regularly** — tests first; the previous one kept for sessions that were started with it. Proposed to the owner as the next piece of work on encryption.
5. **More than one phone per account** (device keys, linking, multi-device): the owner's decision whether, and whether before or after Phase 2. It changes how every message is sealed — for each device of the other person and each other device of one's own — and so is a programme of its own, not a follow-up.
6. Phase 2 (§33), and with it the decision of rule 40.

### The half-hour job explained: `adb install` on the Android 7 emulator. The emulator job now ends by itself, says why, and leaves its log (2026-11-25)

**Does this reach users? No.** Only `.github/` and this file changed (pull request #99). The app and the backend are what the entry above describes: backend deployed, new app on the release page and offered to nobody, **nothing seen on a phone yet** (when this was written; the owner's test came the same day — the next entry).

**What was not known yesterday and is known now.** The Android 7 job hangs at `adb install -r app-smoke.apk` — the command with which the job puts the app on the emulator after the tests — about one time in five. It is **not the app hanging when it starts**: in every hang that was caught, the app was not on the emulator yet. The job of 2026-11-24 that ran for 32 minutes left no log, so that it was the same thing is a conclusion and not an observation: the same job, the same place (the tests passed, and nothing was said about the app's start), the same rate. What was counted:

| On 2026-11-25, with every command limited and reported | Android 7 (API 24) | Android 14 (API 34) |
|---|---|---|
| `adb install -r` as adb does it by default (the file sent down the connection) | **4 of 18 jobs never returned** — 2 of 10 ordinary runs (`45547855506`, `45548094138`), 2 of 7 drills in which the test run had been stopped | 0 of 18 |
| `adb install --no-streaming -r` (the file pushed first), commit `e110924` | **0 of 21** — all green, 290 tests passed and the app started in each | 0 of 21, the same |

At one hang in five, 21 jobs without one happen by chance less than once in a hundred times. That is strong, and it is not proof.

What the three reports that asked for it say (logs in commits `f02f04f`, `f76a03a`, `e22e5cc`; each hang looks the same): the emulator attached and idle (load 0.01); in front, the dialog the *tested* app had opened (below); no process of the app; the shell adb had started on the emulator asleep beside a `cmd` that had ended and was never collected; **not one line about an install in the log**; and at the second the command was stopped, the package manager failing to write to the connection it still held (`FastPrintWriter … PackageManagerService.onShellCommand`). As that reads: one side was waiting for the file, the other for the answer. **Why** Android 7's side of a streamed install ends up like that after packages have just been removed is not known, and was not looked into further: `--no-streaming` does not use that path.

**What was built.**

- **`.github/scripts/on_emulator.sh` waits for nothing without a limit.** Seconds, each settable through the environment (`NCHAT_…`): the whole run 1200; the test run 900; the install 120; `am start -W` 120; any other question to the emulator 60; the wait for the first screen 120; a question about an emulator that has gone silent 20; a command that does not end when told to is killed after 15. When a limit runs out the script names the command, **does not judge the app's start** from half of what the judge needs (when only the last question goes unanswered the judge would say "started" of an emulator that has just gone silent; there is a test for exactly that), asks what there is left to ask, writes it to the log the workflow commits, and fails. A test run that does not end is stopped and the app is started all the same.
- **The report** ("what the emulator still answers"): is it attached; has it started and for how long; what is in front; the app's processes, in all its builds (`com.nchat.app.debug` under test, `.smoke` for the start); which commands are in flight there (`cmd`, `pm`, `dex2oat`, a shell); what an app that did not respond left in `/data/anr`; of the log, the app's lines, any crash or "not responding", what was put on the screen, and the system's lines about packages; and what still runs on the build machine. For a test run that did not end, also **where Gradle and the test platform are**: stopping the run stops the command, not the Java process it forks for the build ("a single-use Daemon process will be forked") nor the test platform that one starts — seen on the runners; they are asked for their threads (`jstack`), of which the top of each stack that is in the build or talks to the emulator is kept. Each of these questions has its own limit, and after two in a row without an answer no more are asked.
- **Every run says what it measured**, in a notice "Emulator commands on Android API …": the slowest command of each kind against its limit. Over the 42 jobs on `e110924`: tests 59–155 s, install 0.7–3.9 s, launch 0.8–2.2 s, first screen 6.2–7.8 s, any other answer at most 2.7 s. The smallest margin is the test run's: 5.8 times.
- **`.github/workflows/android-device-tests.yaml`:** the step with the emulator has a limit of 50 minutes and the build step one of 20, and those *fail* the job; the job's own limit is 80, because a job stopped by its own limit is *cancelled* and a cancelled job commits no log — which is why nothing was left on 2026-11-24. `test_on_emulator.py` holds the arithmetic (the longest the script can take, plus the emulator's start, fits the step; the steps fit the job). The committed log begins with the run, the attempt and how the emulator step ended.
- **A failed job's log reaches the branch.** Three ways in which it silently did not, each shown by a test that runs the workflow's own step against a branch that has moved: two failed runs on the same Android version wrote the same file and the second commit stopped at a conflict (now the later log stays in the file, the earlier one in its commit: `git pull --rebase -X theirs`); the build job pushed without fetching, `|| true`, and was refused when an emulator job had committed first; and the build job's step stopped at a missing build log whenever the job failed before the build — at the tests of these scripts, which now write to the build log themselves. On 2026-11-25 twelve jobs failed within minutes of each other and all twelve logs arrived.
- **The fire drill.** Started by hand with a `drill`, the workflow sets `NCHAT_…` values for the script: `NCHAT_DRILL_STUCK=uiautomator` lets a command with that word go unanswered (it is not run; the script waits in its place); `NCHAT_TESTS_LIMIT=45` stops the real test run after 45 seconds. Such a run is meant to fail and to leave `.ci/device-tests-api<level>.log`. Both were done on real emulators before any real hang was caught: run `45540547458` (logs `a8c6ea7`, `c438f0e`) and run `45541977796` (`4a230d5`, `9c215dc`).

**Evidence.**

| What | Result |
|---|---|
| Tests of the scripts, `python3 -m unittest discover -s .github/scripts -p 'test_*.py'` | 71, all pass, locally and in "Build NChat APK" (39 before). 32 are new, in `test_on_emulator.py`: 28 run the script against stand-ins for `adb`, `gradle` and `jstack` that answer as the real ones do or never return; 4 run the two workflows' log-keeping steps as they are written |
| Red first | 13 of the first 14 failed against the script as it was: with an `adb` that never returns it waited at `adb install` for ever (commit `01cb274`). Later tests were each seen red before the change they are for |
| Single changes to the script, each run against the tests | 68, all caught. On the way 11 were not, and each of those showed a gap that has a test now — or, once, a line that did nothing and is gone. 9 more for the two workflow steps, all caught |
| What the drills changed | Android 7 has no `dumpsys activity lastanr`; the report had looked for one build of the app only; most of the log it kept was the emulator talking about itself; the first real thread dump was a hundred lines of Gradle's machinery per thread |
| The jobs of 2026-11-25 | 39 runs, 78 jobs. Every one that was not a drill and did not hang at the install was green; every hang ended by itself, red, in under nine minutes, with its log |
| The app, counted over the day | its start was judged in 72 jobs (34 on Android 7, 38 on Android 14) and in each it had started and showed "Welcome Back" / "Sign In"; the 290 encryption tests passed in each of the 64 test runs that were let finish |

**Something the logs showed about the app — not changed here.** While the *tests* ran, the system's dialog "let this app run in the background" (`RequestIgnoreBatteryOptimizations`) was in front on both emulators. Nobody had opened the app: `ServiceLocator.init` asks 2.5 seconds after the process starts, once per version code, whether or not there is a screen (`maybeAskBatteryOnce`). On a phone that means: after an update with a new version code, whatever starts the app's process first — a notification, the background service, the phone restarting — can put that dialog over what the user is doing — on the Android versions that let a process without a screen start one; which those are on a phone was not checked. It should be asked from the app's first screen. This is 1.0.77's behaviour, not something encryption brought; it was left alone because it would change the app the owner is about to test. For the owner's update over 1.0.77 nothing is asked: the version code is the same, and 1.0.77 has asked already (the question is in the app since 1.0.60). It belongs in the change that raises the version code.

**Not known, not done, and one slip.**
- Why the streamed install deadlocks on Android 7 (above).
- What the script does when the emulator is gone altogether — `adb devices` itself without an answer — is tested with stand-ins only; it was not seen on a runner. The same for a step that runs into its own limit: that it fails the job rather than cancels it is GitHub's documented behaviour, not something seen here.
- The thread dump keeps threads by the names of the packages in their stacks. A hang somewhere else would show an empty answer; the list of what still runs on the build machine would still name the process.
- Commit `a25ba8f` says "71 tests" in its message; there were 70 at that commit. 71 is the number now.
- The drill and hang logs were removed from the branch at the end; each is in the commit that wrote it (`git log --format=%h -- .ci/device-tests-api24.log`, then `git show <commit>:.ci/device-tests-api24.log`).

**Rules from this.**

41. **Nothing in CI waits without a limit, and the limit that ends a job has to fail it, not cancel it.** A cancelled job commits no log, and a job's own log cannot be read from where this project is worked on.
42. **A limit is a multiple of what was measured, and the measurement is written down by every run.** Change a limit together with the arithmetic in `test_on_emulator.py`, and look at the notices first.
43. **The steps that commit a failed job's log are code:** they are tested as they are written in the workflow, against a branch that has moved.
44. **Before trusting a safeguard, see it work: a fire drill.** `gh workflow run "Encryption tests on Android" --ref <branch> -f drill="NCHAT_DRILL_STUCK=uiautomator"`, or `-f drill="NCHAT_TESTS_LIMIT=45"`. Remove the logs it commits afterwards.
45. **On an emulator the app is installed with `adb install --no-streaming`.** Do not go back without counting: at least twenty Android 7 jobs.

**The owner.** Asked on 2026-11-24 whether to install the downloaded file over the installed app. The turn in which PR #98 was merged was interrupted, and whether its answer arrived is not known; the answer was given on 2026-11-25: download again (the earlier download was the old build), install over the installed app without removing it, what stays and what the automatic checks do and do not show, what to do if the app stops, and the things that look like defects and are not (two phones need two accounts; know the password before signing out; save a backup before signing out). Asked in the same message, in plain words, whether these notes and checks may be put into the project (PR #99).

**Next.**
1. *(Done by the owner on 2026-11-25 — the next entry.)* **The owner's test on two phones** — item 1 of the entry above; nothing replaces it.
2. **The version bump** (86 / 1.0.78, `app/build.gradle` and `version.json` together) after that test — and with it, the battery question asked from the first screen instead of from the start of the process (tests first).
3. **The signed prekey replaced regularly**; **more than one phone per account** — the owner's decision; **Phase 2** (§33) with the decision of rule 40. As in the entry above.

### The owner's test on phones: everything worked. Two things the owner asked about, answered and not changed (2026-11-25)

**Does this reach users? Nothing changed.** This entry records what the owner reported, what the owner asked, and what was answered. It is part of pull request #99, to which the owner said yes in the same message (*"Yes include your this progress in the project"*).

**What the owner reported**, in the owner's words: *"Everything worked as you said"*, *"the backup is working"*, *"other things worked as you said."* It is the first time the app that pull request #98 built ran on phones. What the owner had been asked to try: the update over the installed app; a text, a photo, a voice message, a video, a call; scanning the other phone's security code; a group of three, removing a member, deleting a message; saving a backup, signing out, signing in, restoring it.
**What is not known:** which phones and which Android versions; whether each of those was tried; how long anything took. Nothing was seen or measured by the agent. "Seen working on a phone" is therefore: **yes, by the owner's report, in those general words.** The first sign-in and the first message of that test were also the first check of the live backend after its deployment of 2026-11-24.

**What the owner asked — "just tell me these now first, don't edit yet".** Nothing in the app was changed.

1. **The QR code** — *"what's the purpose of that? It's not in our other competitors."* Answered: it is the optional check that the lock on a chat belongs to the other person's phone and to nobody in between; two people scan each other's code once, and almost nobody has to. **It is in the competitors:** WhatsApp shows the same thing under a contact's name ▸ Encryption, as a QR code and a 60-digit number, and calls it optional (its help page was read on 2026-11-25); Signal has it as the "safety number". The owner had not come across it there because it is a screen nobody is led to. It is also in the owner's own list for Phase Q ("key verification; safety numbers"). Offered: keep it where it is (recommended), or take it out.
2. **"🔒 This message can't be shown on this phone" after signing out and in** — *"that's not our competitors using… It will frustrate the users."* Answered: a sealed message opens only with a key that is on the phone; signing out erases that key on purpose; signing in makes a new one, and what was sealed before does not open with it — unless a backup was saved before and is restored after, which is what the owner then did. What the others do (their own pages, read on 2026-11-25): Telegram's ordinary chats come back after signing in because its servers keep them in a form the servers can open, and its end-to-end "secret chats" are lost at a log-out; WhatsApp has no sign-out, loses the history of a reinstalled phone that has no backup, and shows "Waiting for this message. This may take a while." where a message was sealed for the phone before.
   **The owner is right that it will frustrate users as it is,** and for a reason that is this app's own: it has a sign-out button, which the others in effect do not, and after signing in again it shows one locked line for every message it cannot open.

**What was proposed for the second — no decision yet.**
- **A. Signing out keeps the keys and the messages on the phone,** closed, for the same account; signing in again on that phone shows everything, with no backup and without the contacts seeing "security code changed". The sign-out that erases stays as a second choice ("sign out and erase this phone's messages"), for a phone that is given away. This is what the others amount to, since they never sign out. What it changes: rule "signing out erases the keys and everything they opened" (Phase Q, "key deletion behaviour") becomes the user's choice; what stays on the phone is protected by Android and by the Keystore, not by the password.
- **B. What cannot be opened is said once:** one notice in a chat in place of a line per message, with the way to restore a backup; and after signing in, one question whether to restore one.
- **C. A sign-out that erases asks first** whether to save a backup.
- **D. Later: a backup that makes itself,** as WhatsApp's does, so that a new phone has the history too. The larger piece of work.
- Not offered as a choice: storing messages so that the server can open them. It would make the history appear everywhere and would undo what the owner asked for on 2026-11-23.

Recommended to the owner: A and B before the update goes to every user; C with A; D afterwards.

**Next.**
1. *(Given on 2026-11-25: keep the QR code, keep the backup, build A and B — the entry "Log Out keeps the messages…".)* **The owner's answers:** the QR code — keep or take out; the sign-out — which of A to D.
2. *(Built the same day, on pull request #100 — the same entry.)* **Then build what was chosen, tests first** — A changes what `EndToEnd.signOut` does and what the server is told at sign-out, and needs the same care as the batches before it.
3. **Then the version bump** (86 / 1.0.78), with the battery question asked from the first screen (the entry above). That is the moment every user is offered the new app, so what frustrates has to be settled before it.
4. As before: the signed prekey replaced regularly; more than one phone per account; Phase 2 (§33).

### PR #99 merged — and the backend was deployed again, with the code it already had: a merge of 20 commits or more is a deployment (2026-11-25)

**Does this reach users?** The backend: **deployed again at 07:04:45 UTC, with the same code.** Nothing under `worker/` differs between this merge and the one before it, so what the backend does is what it did; an app that was open lost its live connection for a moment and took it up again by itself. The app: the release file was built again from the same code (23,939,247 bytes as before, another digest) and is offered to nobody — `version.json` says 85 / 1.0.77.

**What was done.** The owner said yes (*"Yes include your this progress in the project"*). `gh pr merge 99 --merge`: merged 2026-11-25 07:04:08 UTC, merge commit `64855e6bce3704b20e171d470f63a13d572a8680`. Five files: the two workflows, `on_emulator.sh`, its tests, this file.

**What the checks show**, all on `64855e6`:

| Check | Result |
|---|---|
| `Build NChat APK`, run `45565268967` | green: 71 script tests, unit tests, signature and version verified, 22.8 MB and 11,712 classes; the release file replaced at 07:06:26 UTC |
| `Encryption tests on Android`, run `45565268984` | green on Android 7 and 14: 290 tests, 0 failed; the app starts and shows its sign-in screen |
| `Workers Builds: nchat-friends` | **success — a build that was not expected:** build `791e46e6-16c6-456a-9e2c-c5285ada991e`, version `fd3f2b06-6df3-4ded-ad10-83c577523a3d` |

**The deployment that was not expected.** The owner had been told that this merge changes nothing in the backend, and these notes had said until now that a merge which touches nothing under `worker/` does not deploy. What `main` shows:

| Commit on `main` | Files under `worker/` | Commits it brought | `Workers Builds` |
|---|---|---|---|
| `b2c6873`, `0bca439`, `d33f490` (notes, pushed directly), `e01bdec` (the owner's upload) | 0 | 1 each | none |
| `23cb145` (#96), `84f29ad` (#97), `72c3d13` (#98) | 5, 7, 22 | — | a build each |
| `64855e6` (#99) | **0** | **30** — 11 of work and notes, 18 with which CI stored its failure logs, the merge | **a build** |

Cloudflare's page on build watch paths (read on 2026-11-25) says it: the path is not looked at, and the project is built, for a push with no changed files, with 3,000 or more, **or with 20 commits or more**. The six drills and four hangs of the day each left a commit or two on the branch, and that took the merge over the line.

**What it cost:** nothing that can be told from here — the same code was deployed, and the check is green. **What it could have cost** is the reason for the rule: a deployment the owner had not been told of. Rule 6 at the top of this file now says it, and how to count. Told to the owner in the next reply, with the request to send one message from a phone.

**Not checked:** that the backend answers after this deployment. As on 2026-11-24, it cannot be called from the sandbox; the check-run says built and deployed, and a message from the owner's phone is the check.

**For later, not done:** the workflows store their failure logs as commits on the branch that is being worked on. Storing them somewhere else — a branch of their own — would keep them out of what a merge brings, and out of the pull request.

**Next.** Unchanged: the owner's answers on the QR code and on what a sign-out does (the entry above), then what was chosen, then the version bump. *(The answers came the same day, and what was chosen is built — the next entry.)*

### Log Out keeps the messages on the phone; erasing is a choice of its own; one notice and one question for what a phone cannot show (2026-11-25)

**Does this reach users? Not yet.** *(Merged on 2026-11-27 — the next entry; what follows was written before.)* It is on pull request #100 and is not merged. When it is merged the release file is built again from it — the third app that calls itself 1.0.77 (85): the one users have (no encryption), the one the owner tested (encryption; every sign-out erases), and this one — and still no installed app is offered it until the version bump. Only the app changed. Nothing under `worker/` did, so the backend stays as it is, provided the merge brings fewer than 20 commits (rule 6; `git rev-list --count origin/main..HEAD` before asking). **Nothing of it has been seen on a phone, and no test runs its screens.**

**What the owner decided**, answering the entry "The owner's test on phones…": the QR code — keep it as it is; the backup — keep it as it is; and for what frustrates, in the owner's words, *"You can go for your suggestions"*. Those were A and B of that entry. C of that entry (the log-out that erases offers a backup first) is one button in A's dialog and is built with it. D (a backup that makes itself) is not built and was not asked for. The owner also asked: *"At last please tell me in details step by step with examples that how those features will work"* — the reply that goes with this entry does that, and every cost listed below is in it.

**What the user sees.**

*Two ways of leaving.* At the bottom of Settings, where "Log Out" was, there are two, and one line under them: "Log Out keeps your messages on this phone. Log out and erase is for when you give the phone away."

| | **Log Out** | **Log out and erase** |
|---|---|---|
| Asks first | "Log out?" — "Your messages stay on this phone, locked. Sign in to this account again and they are all here — no backup needed. If a different account signs in to NChat on this phone, they are erased." → *Log out* / *Cancel* | "Erase NChat from this phone?" — messages, files and encryption keys are erased; without a backup the encrypted messages cannot be read again, on this phone or any other; do this before giving the phone away; what was saved outside NChat is not touched → *Erase and log out* / *Save a backup first* (opens Settings ▸ Chat backup) / *Cancel* |
| The messages and the keys that open them | stay on the phone — the texts sealed, the opened copies of photos and files as they are (cost 1); nothing of them is shown, opened or used until somebody signs in | erased at once, without the network |
| The same account signs in on this phone again | everything is there: messages, opened photos and files, drafts, stars, pins, the archive. What was sent to it meanwhile opens. A message that was still waiting to be sent goes out. **No contact sees "security code changed".** No backup is needed | it starts anew with new keys: contacts see "security code changed" once, and earlier encrypted messages come back from a backup or not at all |
| A different account signs in on this phone | what the first one left is erased before anything is shown to the second | nothing was left |
| The server | this phone's session ends; its public keys stay the account's, so contacts go on sealing for this phone | the same, and it stops handing out this phone's public keys; in a chat that is already encrypted a contact then cannot send until the account has signed in somewhere again ("this contact can't receive encrypted messages right now (they may have erased NChat from their phone)") — which until today was so after every sign-out |

A session that ends without the user asking — it expired, or the account was moved to another phone — is treated like Log Out: nothing is erased. So is the button of the "Nothing loaded" banner.

*One notice.* A sealed message the phone has no key for used to be a line of its own, "🔒 This message can't be shown on this phone", once per message. Messages of that kind that follow one another are now **one notice** in the chat: "🔒 12 messages can't be shown on this phone" — "They were sent before you signed in on this phone. If you saved a backup, restore it to read them." — and the button *Restore backup*, which opens Settings ▸ Chat backup. Readable messages before, between and after stand where they stood. The notice is not a message: it cannot be selected, answered, forwarded or found by search.

*One question.* An account from before that signs in on a phone which held nothing of it is asked **once**, at the first such message the app meets: "Restore your messages?" → *Restore backup* / *Not now*. Nobody else is asked: not somebody who has just signed up, not somebody whose messages are all there, and not somebody who signs in on the phone that kept everything.

The backup itself is as it was. The line under its name now reads "For a new phone, or after erasing this one", and its first paragraph says that logging out alone needs no backup.

**The rules the code follows — keep them when changing it.** Numbered on from 45.

46. **An account leaves a phone in one of two ways, and the code has to say which:** `enum LogOut { Keep, Erase }`. `EndToEnd.logOut(how)` and `AuthRepository.logOut(how)` replaced the two `signOut()`; there is no leaving that names neither. Before either returns, and without the network, nothing of the account is shown, opened or sealed any more — not through `EndToEnd` and not through what it had handed out before. `Keep` leaves the storage key in the Keystore, everything under `files/e2ee` — the sealed history and, in the open, the opened copies of photos and files (`SealedMediaStore`, at most 256 MB) — the sealed stores (drafts, stars, pins, the archive) and the queue of messages waiting to be sent; its answer for the server is null, so `POST /auth/logout` goes without `identity_public_key` and the server withdraws nothing. **Nothing in `worker/` was changed for this:** the server already withdraws keys only when one is named (`worker/test/e2ee-lifecycle.test.ts` has both cases).
47. **`Erase` leaves nothing of the account on the phone, goes on past what will not go, and says so.** `EndToEnd` removes the storage key first — after that whatever survives on disk is noise — then its files. `LocalState.erase()` clears the four sealed stores and the queue and calls `PhoneFiles.erase`: everything in the cache directory (downloaded photos, clips and videos, camera captures, a recording that was being prepared) and `voice-out`, `blocked` and `cache` in the files directory. Each is tried whatever became of the one before; the answer is false when something stayed, and `ServiceLocator` writes that to the crash log. It leaves: a downloaded update, how the app is set up (sounds, the wallpaper), the crash log, and whatever was saved outside the app. **Data of an account that a later change keeps on the phone has to be added to `LocalState` or to `PhoneFiles`;** their tests list what goes and what stays.
48. **Whether a phone holds anything of an account is `EndToEnd`'s answer, given once, at sign-in.** `EndToEnd.signedIn(userId)` is true when the account starts anew here: a new phone, one it was erased from, one another account has used since. Then `AccountOnPhone.arrived` erases whatever is still lying there before anything is opened. False means its keys and history were here and are in use again. False is also the answer when the storage cannot be opened right now: that is not a new start, and nothing is erased or replaced for it.
49. **`AccountOnPhone` is the one place that says what is opened, what waits and what is erased** when an account arrives (`arrived`) and when it leaves (`left`). `RemoteAuthRepository` calls it for a sign-in, a sign-up, a log-out and a session that ended by itself — before the screens are told. A message that was waiting to be sent waits for its account, sealed, and goes out after the sign-in; `RemoteChatRepository` no longer clears that queue when a session ends. What is only a copy of what the server has (`MessageStore`, the list caches) is still cleared at every end of a session and fetched again.
50. **What makes a message part of the notice is `Message.lockedHere`:** `unreadable && !deleted && text == E2eeText.CANNOT_SHOW`. Not part of it: content this build does not know ("Update NChat to see this message"), a file that is gone, a deleted message — those say what is the matter with them one by one, and a backup changes nothing about them. `buildTimeline` (`ConversationTimeline.kt`, taken out of the screen so that it can be tested) makes one `TimelineItem.Locked` of such messages that follow one another, whoever wrote them. It stands under the day of its first message; what follows names its day and its sender again. Its key is `locked-<id of its newest message>` — never a message's own id — so the list keeps its place when older pages add to the notice from above. Whatever looks for a message among the rows uses `indexOfMessage`, which finds a message that is inside a notice at the notice.
51. **A page of messages that adds no row must not stop the loading of older ones.** The list asks for an older page when its top comes into view; a page that only makes the notice larger moves nothing, so a second trigger (`LaunchedEffect(chatId, oldestId)` in `ConversationScreen`, one frame later) asks again while the top is still in view. **What follows from it:** a stretch of messages the phone cannot show is fetched to its beginning once its notice is at the top of the screen — a hundred messages a request, one request after the other, until a page brings something readable, the history ends or a request fails. A chat of which a new phone can show nothing is fetched whole when it is opened. That is what lets the notice say how many there are and lets whatever is older be reached; it is also traffic nobody asked for (cost 7). *Read and compiled; run by no test.*
52. **The question is asked once and is written nowhere** (`RestoreOffer`, memory only). Armed by a sign-in — never a sign-up — that starts anew; raised by the first message `RemoteChatRepository.unseal` cannot open (`onCannotShow`); taken down by either button, by dismissing it, by a restore, and by leaving. If the app is closed before it was asked, it is not asked later; the notice in the chat says the same thing and leads to the same page.
53. **What the screens say about leaving, the notice and the question is text apart from the screens** — `LogOutText`, `RestoreText`, beside `BackupText` — with tests on the sentences: one way keeps and one erases, and neither may sound like the other; no sentence promises that a backup holds anything, because only the user knows what was saved and when.

**What it costs.** Each of these is in the reply to the owner.

1. **After Log Out the messages are still on the phone.** The texts are sealed with a key that is in Android's Keystore; the copies of photos, videos, voice messages and files that were opened lie unsealed in the app's own storage, as they do while somebody is signed in (rule 46). NChat shows nothing of either without a sign-in, other apps cannot read the app's storage, and Android's own backup does not take it (`allowBackup="false"`). That makes them as safe as the phone is; the account's password does not protect them. Whoever gives a phone away has to use "Log out and erase" — the line under the two buttons says so. This is the change to Phase Q's "key deletion behaviour": erasing is now the user's choice.
2. **What is sent to an account while it is logged out is sealed for the phone it logged out of.** There it opens after signing in. If the account signs in on another phone instead, those messages are in a notice there, and no backup made before holds them.
3. **"Log out and erase" also removes the phone's own list of blocked people.** The server keeps its own; a block that never reached the server is gone.
4. **When the phone's encryption storage cannot be opened at all**, every sealed message is in a notice that gives the wrong reason ("sent before you signed in on this phone"), and a restore answers "Encrypted chats can't be opened on this phone right now. Restart NChat and try again." That state is rare, and no notice of its own was built for it.
5. **In the list of chats**, the line under a chat's name still reads "🔒 This message can't be shown on this phone" when that is the chat's last message. Not changed.
6. **When the phone would not remove something while erasing, the user is not told;** it is written to the crash log. The keys go first, so what could stay behind is something the app keeps unsealed: a downloaded picture, a recording that was not sent, the names of blocked people.
7. **A chat of which the phone can show nothing is fetched whole when it is opened** (rule 51): 50 requests for 5,000 messages, one after the other, to count what cannot be read. Until this change nothing older was fetched unless the user scrolled up — a hundred lock lines filled the screen. *Read in the code, not measured:*
   - It goes on while the notice is among the first rows on the screen (`firstVisibleItemIndex <= 3`) and stops when the chat is left. In a chat where a screenful of readable messages has followed since, that is only when the user scrolls up to the notice.
   - While the app runs, a chat is not fetched twice: the place it got to is kept (`olderCursor`; a restore starts the open chats again, on purpose). The phone's own copy of a conversation holds its newest 300 messages (`MessageStore.MAX_MESSAGES`), so after the app was closed and started again, what is older than those is fetched again when the chat is opened in that state.
   - The backend sets no budget on reading: `GET /messages/with/:id`, `GET /groups/:id/messages` and `POST /groups/:id/keys/fetch` (one more request a page in a group, for the chains its messages were sealed with) carry none — read in `worker/src/routes`. What does count against the budget that sending uses (300 a minute) is asking a group member to hand a chain over once more: once per chain while the app runs, as it was before (`askGroupKeyAgain`).
   - No limit was built. One needs something to tap — a number of pages after which the notice stops counting and offers "look for earlier messages" — because readable messages can lie beyond the stretch (restored from an older backup) and must stay reachable. **To be decided with the owner and built before the version bump**, which is when users get this.

**Evidence.**

| What | Result |
|---|---|
| `tools/jvm-tests.sh` (plain JVM, about a minute) | 388 tests, 0 failures; 352 before. New files: `AccountOnPhoneTest` (everything a phone keeps for an account, through both ways of leaving and every way of arriving), `PhoneFilesTest`, `RestoreOfferTest`, `ConversationTimelineTest`, `LogOutTextTest`; more in `EndToEndTest`, `LocalStoresTest`, `EncryptionMarksTest`, `BackupTextTest`, and in `KeystoreStorageDeviceTest`, which runs on the emulators only |
| Red first | Seen on the plain JVM only: the tests of commits `195d958` and `d0b13b9` did not compile against the code as it was, because what they call did not exist. A `[red]` commit at the head fails the build job and skips the emulators, so both were pushed together with the code and CI never ran them alone. That the tests can fail is what the next row shows |
| One change at a time to the new code, each run against the tests | 105 runs over `EndToEnd.kt`, `AccountOnPhone.kt`, `LocalState.kt`, `LocalFiles.kt`, `PhoneFiles.kt`, `RestoreOffer.kt`, `ConversationTimeline.kt` — runs, not different changes: the five named below were run again after their tests were written, one that had not compiled was written again so that it does, and seven were repeated against `PhoneFiles` after it was rewritten. **In 96 runs a test failed** — in one of them that proved nothing, because the change did not compile; its second form was caught. **In 9 every test passed. 5 of those showed a gap, and each has a test now** (commit `2819894` for four of them) with which the same change is caught: an erasure that says nothing stayed when something did — twice, in `LocalState` and in `PhoneFiles`; a seal handed out for an account that is still open inside after the app was told that nobody is signed in; a notice known by the id of one of its messages; a question still up carried into the next sign-in. **4 change nothing that can be observed:** a second check for a blank account id (removed); the flag that keeps the unread marker from being placed twice (message ids are unique); disarming the question when it is raised (an answer disarms it too); the two "is it still there" checks around Kotlin's `deleteRecursively` (which already answers true for something that is gone) |
| `Build NChat APK` on `2819894`, run `45599606758` | green: the 71 tests of the CI scripts, the unit tests, the signed release build, its version and its signature; 22.8 MB, 11,767 classes (11,712 on `main`). Green before that on `ce1640a`, run `45581420117` |
| `Encryption tests on Android` on `2819894`, run `45599606823` | green on Android 7 and 14: 296 tests, 0 failed (290 on `main`); the app starts and shows "Welcome Back" / "Sign In". The tests took 77 s and 166 s of their 900. Green before that on `ce1640a`, run `45581420601`, with 295 |
| The commits with these notes, `a1602cf`, `36c6a81` and `1636963` | both workflows green on each: runs `45601485994` / `45601485913`, `45603337512` / `45603338161` and `45605300242` / `45605300262`; 296 tests on each emulator |
| The backend's tests | not run again: no file under `worker/` changed (105 and 177 on `main`) |

**Not checked, not built.**
- **Nothing was run on a phone, and no test opens a screen.** The two buttons and their dialogs, the notice, the question, the way from each of them to the backup page and back, select-all and search passing over the notice, and the second trigger of rule 51 are compiled, shrunk and part of the app that starts on the emulators — which shows its sign-in screen there and goes no further, because there is no backend to sign in to.
- **`RemoteAuthRepository` and `ServiceLocator` are run by no test.** What they call (`AccountOnPhone`, `LocalState`, `EndToEnd`, `RestoreOffer`) is; that they call it at the right moment — before the screens are told, for a session that ended by itself, at a restore — is read and compiled only. Also changed there and not tested: an app that starts with an e-mail address and no tokens (a session that had expired) now opens the sign-in screen instead of a home screen on which nothing loads.
- **The image loader after an erasure.** "Log out and erase" removes the loader's cache directory while the app is running. That it carries on was read in the loader's source (Coil 2.5.0 creates the directory again for every file it writes and drops an entry whose file is gone) and not run. The app's own Storage screen has long removed the same directory in the same way.
- **An update over the installed 1.0.77**, in either of its two builds: read, not run. An account that is signed in stays signed in and finds its keys. An account that had signed out under the build the owner tested has no keys on the phone; signing in starts anew, as it would have, and now asks the question at the first message it cannot show.
- **An account that moves to a second phone and comes back to the first.** Expected from the rules above and from `claim()` in `EndToEnd.signedIn`: the first phone kept everything and takes the account back; what was sealed for the second phone meanwhile is in a notice on the first; contacts see "security code changed" at each move. Not run through as one test, and not seen on phones.
- Not built: a notice of its own for storage that cannot be opened (cost 4); the line in the list of chats (cost 5); telling the user about an incomplete erasure (cost 6); a limit on how much of a history that cannot be shown is fetched (cost 7); a backup that makes itself.

**Next.**
1. *(The word came on 2026-11-27 and it is merged — the next entry.)* **The owner's word to put this into the project** (merge pull request #100), then **the owner's test on the phone** — the list is in the reply: log out and in again; a message sent to the account meanwhile; a message written without a network before logging out; erase with "Save a backup first", sign in, the question, restore; without restoring, one notice per stretch; a second account on the same phone sees nothing of the first.
2. **The owner's decision on cost 7** — a limit on how much of a history that cannot be shown is fetched to count it — and, if wanted, the limit, tests first.
3. **The version bump** (86 / 1.0.78, `app/build.gradle` and `version.json` together) — the moment every user is offered the new app — with the battery question asked from the first screen instead of from the start of the process (tests first; the entry "The half-hour job explained…").
4. As before: the signed prekey replaced regularly *(built and merged on 2026-11-27 — the entry "The signed prekey is replaced every week…")*; more than one phone per account — the owner's decision *(2026-11-27: one phone per account stays)*; Phase 2 (§33) with the decision of rule 40.

### PR #100 merged on the owner's word; the backend was not deployed this time. Three open things explained to the owner, with what WhatsApp, Signal and Telegram do (2026-11-27)

**Does this reach users? Only somebody who installs the release file by hand.** `main` now holds "Log Out keeps the messages…" (the entry above), and the release file was built again from it — the third app that calls itself 1.0.77 (85). `version.json` still says 85, so no installed app is offered it. Nothing under `worker/` changed and the backend was not deployed. **Nothing of it has been seen on a phone yet; the owner said "I'm ready" and tests now.** This entry itself changes one file, `agent.md`.

**The merge.**

| What | Result |
|---|---|
| The owner's word | To "Merge pull request #100?": *"Ok go ahead I'm ready"*. The two other questions of that reply were **not** answered: a limit for cost 7 of the entry above, and whether messages have gone through since the backend was deployed again on 2026-11-25 |
| Counted before asking and again before merging (rule 6) | 9 commits, none touching `worker/`; all checks green on the head `2df6a08` |
| `gh pr merge 100 --merge` | merged 2026-11-27 09:50:16 UTC, merge commit `27eb166900f977d8f82a49aa83aa948710d33be5` |
| `Build NChat APK` on `main`, run `45977032893` | green; 22.8 MB, 11,767 classes; the release asset was published |
| `Encryption tests on Android` on `main`, run `45977032917` | green: 296 tests, 0 failed on Android 7 and on Android 14; the app starts and shows "Welcome Back" / "Sign In" |
| Release `nchat-v1.0.77` | `nchat-ui-lab.apk`, 23,955,631 bytes, updated 2026-11-27 09:57:41 UTC (23,939,247 before) |
| **The backend** | **not deployed.** Eleven minutes after the merge the merge commit carries three checks, all from GitHub Actions, and no `Workers Builds: nchat-friends` (at the merge of #99 that check began 37 seconds after the merge); `worker.yml` did not run. Rule 6 held with 10 commits in the push |
| The backend, seen from outside (page-fetch tool, a new query string each time — the entry "Seen from outside") | `GET /health` → `{"ok":true}`, `GET /` → `{"ok":true,"service":"nchat-api"}`, at about 10:02 UTC. That it is up; not which version, and not that a message goes through. The tool answers "Failed to fetch page" for every answer that is not a success, so a route that wants a session cannot be told from one that does not exist |

**The sandbox fell back to the base commit again** between two turns (seen 2026-11-27 09:49 UTC; the first time was 2026-11-25): `HEAD` at `d33f490`, shallow, 136 files "modified". Nothing was lost — nothing was uncommitted. What brings it back: `git fetch origin <branch> && git reset --mixed FETCH_HEAD`, then `git fetch --unshallow origin main <branch>`. `/tmp` and `~/.local` do not survive it: keep nothing that matters only there.

**What the owner asked next:** *"what do you mean by three things are open and not part of this? How our competitors are doing these three things?"* — about the three lines at the end of the last reply. The answers, as given, with where each fact comes from, so that it need not be looked up twice.

**1. The question about the battery.**

- *What NChat does* (read in `ServiceLocator.maybeAskBatteryOnce`, `data/push/BatteryExemption.kt`, `data/push/BackgroundSyncService.kt`, `AndroidManifest.xml`; not tried on a phone): NChat uses no Google push — there is no Firebase and no Play Services in `app/build.gradle`. It keeps its own connection open in a foreground service (the quiet line "NChat · connected") and needs Android's battery exemption for that connection to survive the phone's sleep. It asks for the exemption 2.5 seconds after the app's **process** starts, once per version code, from the application and not from a screen, and writes "asked" **before** asking.
  - At a first start that is over the sign-in screen, before the user knows what the app is, with no sentence of the app's own.
  - If the process starts with no screen (Android restarting the service; the reply button of a notification), Android 10 and later do not let an app open a screen from the background: nobody sees the question, and it is not asked again until the next version. Rare, and then silent.
  - Somebody who said no is asked again after every update: "once" is once per version code.
- *Android's own guidance* (https://developer.android.com/training/monitoring-device-state/doze-standby, last updated 2026-10-22, fetched): "if your app requires messaging integration with a backend service, we strongly recommend you use FCM if possible, rather than maintaining your own persistent network connection"; in its table a chat app that can use FCM asking for the exemption is "Not Acceptable", one that "can't use FCM because of technical dependency on another messaging service" is "Acceptable". Google Play restricts the direct question to such cases. NChat is not on Google Play; if it ever goes there, this is a question Google asks.
- *WhatsApp:* Google's push (https://smsmobile24.com/how-to-fix-whatsapp-notifications-not-working/); its help tells people to take WhatsApp out of battery restrictions when notifications come late (https://onesol.io/blog/whatsapp-notifications-not-working). Secondary sources both.
- *Telegram:* Google's push where the phone has it, and two switches of its own in Settings ▸ Notifications and Sounds — "Keep-Alive Service: Relaunch app when shut down. Enable for reliable notifications." and "Background Connection: Keep a low-impact background connection to Telegram for reliable notifications." (Telegram's own strings: https://translations.telegram.org/pirate-en/android/settings/; https://www.needsomefun.net/stop-telegram-from-running-in-the-background/).
- *Signal:* Google's push when the phone has Play Services; without them it falls back to its own connection in a foreground service with a permanent "background connection enabled" notification, which its developers say uses more battery (https://www.reddit.com/r/signal/comments/couapr/, https://www.reddit.com/r/signal/comments/h0wgsb/). **That fallback is how NChat works all the time.**
- *Told to the owner:* the small fix is planned with the version bump — ask from the home screen after signing in, with one sentence before Android's question, and note "asked" only when it was shown. Google's push as the competitors use it is a decision of its own: a Firebase project, the backend sending the wake-up through Google, the own connection kept as the fallback; Google would then learn that and when something arrived for a phone, not what.

**2. One phone per account.**

- *What NChat does:* the server keeps one set of keys per account (`E2eeKeys`: "One phone per account"). Signing in on a second phone moves the account there; the first is told "this account is now in use on another phone" and — since pull request #100 — keeps its messages.
- *WhatsApp:* one main phone and up to four linked devices, linked by scanning a QR code with the main phone or with the phone number and a code; they work while the phone is offline and are logged out when the main phone has not been used for 14 days (https://www.techspot.com/downloads/6839-whatsapp-desktop.html, https://www.folk.app/articles/how-to-link-whatsapp-to-another-phone-without-switching-accounts, https://www.lilachbullock.com/whatsapp-business-web/). A newly linked device gets an encrypted copy of recent messages (https://itman.ae/2025/10/15/how-to-use-whatsapp-on-multiple-devices-phones/). Each message is encrypted once for every device — "client-fanout" in WhatsApp's whitepaper of 2021 (copy: https://vdocs.ro/doc/whatsapp-security-whitepaper-v4-preview-3md8dk2dq3).
- *Signal:* one main phone and up to five linked devices, linked by QR code; at linking the user chooses whether history goes across (the last 45 days of media); the phone has to connect at least every 30 days (https://www.itechguides.com/how-to-see-and-manage-linked-devices-in-signal/, https://www.theverge.com/tech/680712/signal-how-to-call-chat-username-privacy). Whether a second *phone* can be linked: the sources of 2025 say no, one of 2026 says yes for some versions — not settled here.
- *Telegram:* ordinary chats are kept on Telegram's servers and are not end-to-end encrypted, so any number of devices sign in and see everything; the end-to-end encrypted Secret Chats exist only on the device that started them and are lost at a log-out (https://telegram.org/faq).
- *Told to the owner:* NChat is where Telegram's Secret Chats are — bound to one device — with a backup file for moving. Linked devices are the largest piece of the encryption work that is left: keys per device on the server, every message sealed once per device, a screen for linking, SQL. The owner's decision, as before; not suggested before the version bump.

**3. The key that should be replaced regularly (the signed prekey).**

- *What NChat does* (read in `E2eeKeys`): the signed prekey is made once, together with the identity key, when an account's keys are made on a phone, and is never replaced; the one-time prekeys are refilled. **Since pull request #100 it lives longer:** until then every sign-out made new keys and with them a new signed prekey; "Log Out" now keeps them. **The backend needs no change for replacing it** — `POST /keys/register` with the same identity key and a new signed prekey leaves the one-time prekeys alone and announces nothing (`worker/src/routes/keys.ts`, the comment "Rotating only the signed prekey…"). ***Wrong in what follows from it, found the same day:** `register` is also the request that takes an account over, so a replacement sent through it can take an account back from the phone the user has just signed in on. The replacement got a route of its own on the backend — the next entry, rule 54.* In the app: make a new one on a schedule, register it, keep the one before for a while for messages already on their way (a handshake names the key it used, `spk`), then delete it.
- *What it is for:* if a phone's secret keys are copied one day, the old signed prekey helps to open the first messages of conversations that were begun with it and recorded earlier — when no one-time prekey was at hand. The X3DH specification: a new one "at some interval (e.g. once a week, or once a month)", the old private key kept "for some period of time" and then deleted; "Frequent replacement of signed prekeys mitigates this" (https://signal.org/docs/specifications/x3dh/). Nobody can read anything today because of it; it limits what a later theft reaches.
- *Signal:* its Android app replaces it every 2 days, will not send while its own is older than 14 days, and deletes old ones after 30 — `REFRESH_INTERVAL = 2.days`, `MAXIMUM_ALLOWED_SIGNED_PREKEY_AGE = 14.days` in `PreKeysSyncJob.kt`, `ARCHIVE_AGE` of 30 days in `PreKeyUtil.java` (github.com/signalapp/Signal-Android, branch `main`, read 2026-11-27).
- *WhatsApp:* "Signed Pre Key – A medium-term Curve25519 key pair, generated at install time, signed by the Identity Key, and rotated on a periodic timed basis" (its whitepaper; copy: https://docslib.org/doc/4876008/whatsapp-encryption-overview). How often is not said there.
- *Telegram:* no such key. In a Secret Chat the two phones replace the chat's key "once a key has been used to decrypt and encrypt more than 100 messages, or has been in use for more than one week" (https://core.telegram.org/api/end-to-end/pfs).
- *Told to the owner:* recommended next after the phone test, before or with the version bump — app only, tests first, weekly. *("App only" did not hold — the next entry.)*

**Not checked.** Nothing of pull request #100 on a phone (the owner's test is the first look). That a message goes through on the live backend. The competitors' facts are from the pages named, most of them not the companies' own; where the company's own page or code was read, it says so.

**Next.**
*(The owner answered the same day — the next entry: the battery question stays as it is, one phone per account stays, the signed prekey is to be replaced, the version is raised later. What follows was written before.)*
1. **The owner's test on the phone** (the list in the entry above) and **the owner's answers**: a limit for cost 7; whether messages go through; for the three things above — the small fix of the battery question (planned), replacing the signed prekey (recommended), linked devices and Google's push (the owner's decisions).
2. What the owner chose, tests first. Then **the version bump** (86 / 1.0.78, `app/build.gradle` and `version.json` together) with the battery question asked from the home screen.
3. As before: Phase 2 (§33) with the decision of rule 40.

### The signed prekey is replaced every week — built in the app and as one new route on the backend; on pull request #101, not merged (2026-11-27)

*(2026-11-27, later: the owner said "merge" and chose the version raise — the next entry. This line reaches `main` only with that merge, so where it is read on `main`, pull request #101 is merged.)*

**Does this reach users? Not yet. And when it is merged, the backend is deployed to every user.** It is on pull request #101. It changes the app **and one file of the backend**, `worker/src/routes/keys.ts`: one new route, 38 lines added and none changed, no change to the database, no SQL for the owner. A merge of #101 is therefore a deployment (rule 6) — of a route that no app in use calls. The release file would be built again and still be called 1.0.77 (85); no installed app is offered it until the version bump. **Nothing of it has been seen on a phone, and the new app and the real backend have never talked to each other on the new route.**

**A mistake to know about: the owner was told "app only", and it is not.** The entry above says under 3: *"The backend needs no change for replacing it"* and *"Told to the owner: … app only, tests first, weekly."* That was read from the backend's code and was wrong in what follows from it. `POST /keys/register` does accept a new signed prekey under the same identity key — but it is also the request that makes a phone the account's phone, whoever had the account before. A phone that asks "am I still this account's phone?", hears yes, and then sends a registration with its new key takes the account back if the user signed in on another phone between the question and the request. So replacing a key must not go through `register`, and the backend got a route that cannot move an account. **The plan was to stop and tell the owner before touching the backend. That was not done:** the route was built first and the owner was told in the reply that goes with this entry. Nothing is live; the merge is the owner's word, as always.

**What the owner said** (2026-11-27, after the reply of the entry above, which had three topics, competitors' facts, links and three questions): *"Listen i didn't understand what you said what you want and what should i do. Keep the battery option as it is. And one acc per phone is also ok for privacy 🔏 keep it as well as it is, and rotate the key is the work you have to do it to complete. And what are the 6 things i should test them in the the app I'm downloading in prvs/above link. First tell me 6 things to test then go for key rotation. Then we'll raise the version later after these things."*

| The owner's word | What follows |
|---|---|
| "i didn't understand what you said" | **Replies to the owner: first what the owner has to do, in numbered steps; then what was built in a few sentences with one example; at most one question, in the form of rule 12. No competitors, no links, no three topics at once** |
| "Keep the battery option as it is" | The battery question is **not** changed. The "small fix" of the entry above (ask from the home screen, with a sentence of the app's own) is **off the list** |
| "one acc per phone is also ok for privacy, keep it" | One phone per account **stays**. Linked devices are not to be proposed again |
| "rotate the key is the work you have to do" | This entry |
| "First tell me 6 things to test" | Below, as given |
| "we'll raise the version later after these things" | 86 / 1.0.78 **on the owner's word**, after the owner's test and after this |
| Not answered: a limit for cost 7 of the entry "Log Out keeps the messages…" | Not built |

**The six tests, as given to the owner.** Two phones: A with the new app (the file of release `nchat-v1.0.77`, installed over the old one, no uninstall), B a friend's phone with another account. Before starting, on A: Settings ▸ Chat backup ▸ save a backup under a passphrase of ten characters or more, and keep the file. The owner answers "1 ok" or "1 failed: what was on the screen", and names the phones and their Android versions.

1. Settings ▸ "Log Out" ▸ "Log out", sign in again → every chat and message is there; B shows no "security code changed".
2. A: "Log Out". B sends a message. A signs in → the message can be read.
3. A: airplane mode on, write to B, "Log Out", airplane mode off, sign in → the message goes out and B receives it.
4. "Log out and erase" ▸ "Save a backup first" ▸ save. Again "Log out and erase" ▸ "Erase and log out". Sign in → "Restore your messages?" ▸ "Restore backup", the file, the passphrase → the messages are back. (B shows "security code changed" — correct here.)
5. As 4, but "Not now" → in a chat **one** box "🔒 … messages can't be shown on this phone" with "Restore backup"; new messages work.
6. Last: "Log Out", then sign in with a **different** account → nothing of the first account is to be seen. (This removes the first account's messages from the phone; they come back only from its backup.)

These test pull request #100, which is in the file the owner downloads. **Nothing of this entry is in that file.**

**What the signed prekey is, and what replacing it does.** Each account has, on the server, a public key that everybody who writes to it *for the first time* seals with: the signed prekey. Until now a phone made it once and kept it for as long as the account stayed on the phone — longer since pull request #100, because "Log Out" keeps the keys. Whoever copies a phone's keys one day can open, with that one key, the first messages of every conversation that was begun in all that time and that somebody recorded on the way — when no one-time prekey was at hand. Now the phone makes a new one every week and has the server hand that out; the old one stays on the phone for a month or more and is then removed. **Nobody notices anything:** the identity key — what the security code is made of — does not change, so there is no "security code changed", and no chat is interrupted. A conversation that has begun no longer needs the signed prekey at all.

**The backend: `POST /keys/signed-prekey`.** Session required; the budget of the neighbouring key routes (`limitSend`); the same checks as a registration (P-256 SPKI of 91 bytes, a 64-byte signature that verifies against the identity key that comes with it — 400 otherwise). Then one statement: `UPDATE user_crypto_keys SET signed_prekey_public, signed_prekey_signature, updated_at … WHERE user_id = <the session's> AND identity_public_key = <the one sent> RETURNING user_id`. A row → `{ ok: true }`. No row → 409 with `code: 'identity_changed'` — another identity key is registered, or none — and nothing was written. Nothing is announced (`keys:changed` is for a change of identity), the one-time prekeys are not touched, `updated_at` is read nowhere. `POST /keys/register` is exactly as on `main`.

**The app.**
- **When.** `E2eeKeys.sync()` — on launch, after a sign-in, when realtime connects (at most every six hours), at once on `keys:changed`; `ServiceLocator.syncE2eeKeys`, not changed — ends with the replacement when it is due: the key is seven days old by the phone's clock, or its age is not known, or a replacement was begun and not finished.
- **How.** A new pair is made and signed by the identity key; stored, and in use for opening; only then sent. On the server's yes the phone writes down that this is the key now, and puts the one before on a list with the time.
- **What a first message does.** It names the signed prekey it was sealed for (`spk`, as before). `E2eeClient` used to be given the one signed prekey and compared; now it asks `E2eeKeys.signedPrekey(reference)`, which knows the key in use, the one waiting, and the replaced ones still kept.
- **Storage.** Two entries in the account's vault. `e2ee.keys` is the record every build has written — a flag and five fields — in the same form, naming the signed prekey the server hands out. `e2ee.spk` is new, JSON: `v` (1), `identity`, `prekey`, `since`, `next` (the one waiting, if any), `replaced` (newest first, each with the time it was replaced).
- **A phone that comes from an earlier build** has no `e2ee.spk`: its signed prekey is of unknown age and is replaced at the first look after the update.

**The rules the code follows — keep them when changing it.** Numbered on from 53.

54. **Replacing a signed prekey is never a registration — not as the way to do it and not as a fallback.** `register` makes the sender's keys the account's; between a phone's `status()` and its next request the user may have signed in elsewhere. The replacement has a request that the server carries out only for the identity key that is registered (`KeyDirectory.replaceSignedPrekey` → `POST /keys/signed-prekey`). **It is a route of its own and not a field on `/keys/register`,** and that is the point: a server that does not know a field ignores it and carries the request out — as a registration; a server that does not know a route answers "not found" and nothing happens. The first design was such a field (`only_if_registered`, commits `376a39e` and `1976569`, still in the history of #101); `05063e9` and `e034860` replaced it and put `/keys/register` back as on `main`. Tests: `replacingTheSignedPrekeyNeverTakesTheAccountBackFromAnotherPhone`, `aServerThatCannotReplaceSignedPrekeysIsLeftAsItIs`; on the backend `never undoes a sign-in on another phone that arrives at the same moment`.
55. **What the server answers, and what the phone does.** `Done` → written down (rule 57). `Unavailable` — HTTP 404, a backend older than the app — → nothing: the new key waits on the phone and the next look asks again; nothing is registered. `Refused` — 409 — → the phone asks `status()` once more: another identity key is registered → it stands down **now** (`onReplaced`, the user is told the account is on another phone), not at its next routine look; none, or its own after all → the sync ends as an error (`IOException`) and the next look sorts it out — an empty directory gets the keys back by the old rule. Any other status stays an error and is never taken for an answer (`Replacement.ofRefusal`).
56. **The new key is on the phone, and in use, before the server hears of it** ("Private halves first", rule 9 of the encryption rules, again): from the moment the server has it, senders are handed it. It is stored as `next`. **A key that is waiting is the one that is sent — never a new one per attempt,** or the phone would hold keys of which nobody knows whether the server ever handed them out.
57. **After the server's yes: first the record, then the list.** Stopped between the two, the list still says "waiting", the next look sends the same key again, the server stores what it already has and says yes. Stopped before both — the answer was lost — it is the same. At every moment the phone opens what is sealed for the key the server hands out and for the one before (`whicheverWriteIsCutOffTheReplacementEndsWhole` cuts every write off in turn).
58. **`e2ee.keys` keeps its form and names the key the server hands out.** A build without this change that is installed over this one — possible while several builds carry the same version code — finds an identity key and a signed prekey it can use. **`e2ee.spk` counts only when it is whole, of format 1 and written for the identity key of the record;** otherwise the record alone counts, with nothing replaced and an age nobody knows.
59. **Due: seven days by the phone's clock (`REPLACE_AFTER_MS`). A key whose age is not known is due** — one from a build that never wrote the time down (`since` 0), and one dated later than now (the clock was ahead when it was made, or is behind now). So a clock that is put back to before the key was made costs a replacement more. One that is put back by less delays the next replacement by as much, and no further.
60. **A replaced key is kept thirty days at the least (`KEEP_REPLACED_MS`), and a date alone never removes the key that was replaced last.** A replacement removes the keys that were replaced thirty days ago or longer, **except the first of them in the list** — the one replaced last of them, by position and not by date. With a replacement every week a key leaves the phone six weeks after it was replaced, and the phone holds six replaced ones; twelve at most (`MAX_REPLACED_KEPT`). **Why not simply "thirty days":** the time is the phone's clock. A phone that starts with its clock years behind — it happens when the battery ran flat — and gets the time from the network an hour later replaces its key at both looks, and by the dates the key that was in use that morning was "replaced years ago". Signal's Android app has the same exception (`PreKeyUtil.cleanSignedPreKeys`: "archive all but the youngest of those"; read through GitHub's API on 2026-11-27, the file last changed 2025-06-26). The first version of this work (`89e7454`) did not have it; `e921267` and `24a3110` brought it.
61. **A record that names a signed prekey the list does not know** cannot come from this build's own writes. If it is found: nothing either entry holds is given up, and nothing depends on a write that is still to come — the record's key stays in the record and counts as the one in use, of unknown age; the list's keys, the waiting one included, stay in the list and count as replaced just now; nothing counts as waiting. The next look then makes a new key and writes the whole list before the server hears of it. (`89e7454` kept the record's key in memory only; a record written again, or a write cut off, lost it. `24a3110`.)
62. **The identity key is not touched by any of this.** No `keys:changed`, no "security code changed", no held message, no new session: pinned from one end to the other in `EndToEndTest.replacingTheSignedPrekeyIsNoticedByNobodyAndCostsNoMessage`, and on the backend in `is not announced when a phone replaces its signed prekey`.
63. **The address and the field names are compared as text** (`contract/KeyRoutesTest`, plain JVM and Gradle, not on the emulators): every request the app makes under `/keys` is a route `worker/src/routes/keys.ts` has, and the replacement is sent under the names the backend reads. For this route a wrong address would not show: "not found" is what an older backend answers, and the app would then keep its key, quietly, for good.

**What it costs.**

1. **A first message that arrives after its key was removed does not open** — a message from somebody who has never written to this account before, which reaches the phone more than a month (with a replacement every week: more than six weeks) after the key it was sealed for was replaced. Whatever that person writes afterwards stays closed as well, **until the phone's owner writes to them**; then the chat works, and what was written before stays closed (`EndToEndTest.aFirstMessageThatArrivesAfterItsKeyWasRemovedDoesNotOpen…`). For that the message must have waited on the *sender's* phone for those weeks: a message that waits on the server is sealed for the key that is still in use when the phone comes back.
2. **The merge deploys the backend** (above).
3. **What a later theft of the phone's keys still reaches:** first messages sealed for the signed prekeys the phone holds — the one in use and up to six replaced ones, so about seven weeks back, where it was the whole time the account had been on the phone.
4. **One request a week more for each phone.** Against a backend that does not have the route yet: one request at every look, answered "not found".
5. **A waiting first message may be tried once more.** `ensureRegistered()` — the path of a message that waits for the keys to be registered — runs the same `sync()`. If the registration succeeds and the replacement right after it cannot reach the server, the sync ends as an error and the message is retried by the queue, although it could have gone. Weighed and left: the next attempt finds the keys registered.
6. **A wrong clock.** The key is replaced once more at the look that finds it dated later than now, and once more when the clock is right again. Rule 60 keeps the key that was in use. Twelve replacements at a clock that jumps every time would push the oldest kept key out early.

**Evidence.**

| What | Result |
|---|---|
| `tools/jvm-tests.sh` | **418 tests, 0 failures** (388 on `main`). `E2eeKeysTest` 17 → 41; one more each in `E2eeProtocolTest` and `E2eeClientTest`; two more in `EndToEndTest`; `contract/KeyRoutesTest` new, 2 |
| The backend's tests (`npm test`) | 112 + 178 = **290 passed** (282 on `main`): `test/e2ee-signed-prekey.test.ts` new, 7; one more in `test/realtime/e2ee-takeover.test.ts`. `npx tsc --noEmit` clean, `npm audit` 0 |
| Red first, backend | `05063e9`: the 7 new tests fail with 404 against the code as it was — which is also what shows that the backend in use answers "not found" on this address to a signed-in request |
| Red first, app | `64ed2e9`: does not compile against the code as it was (what it calls did not exist). `e921267`: four tests fail against `89e7454`, each at the sentence it is about. One more test was written between the two halves of `24a3110` and seen failing at "write 2" |
| One change at a time to the backend's route | 10 changes; in 9 a test failed. 1 changed nothing that can be seen: without the length check, malformed keys are refused by the signature check with the same 400 |
| One change at a time to the app's new code, each run against the tests | **Round 1: 64 changes** — 58 in `E2eeKeys.kt` (when a key is due; the order of storing, sending and writing down; what is kept and for how long; each answer of the server; how the two entries are read), one each in `E2eeClient.kt` and `EndToEnd.kt`, four on the address and the field names in `NChatApi.kt` and `worker/src/routes/keys.ts`. All compiled. **In 63 a test failed. In 1 every test passed, and it showed a gap:** a list of another format number was read as if it were format 1. The test damaged a list that was no longer in step with the record, so the list was passed over for another reason. `aDamagedListOfSignedPrekeysCostsTheReplacedOnesAndNothingElse` now takes the list as it stands on the phone and damages it in nineteen ways, one at a time. **Round 2: 12 changes to how the list is read** (two of them from round 1 again) — **in 11 a test failed**, the format number among them. **1 changed nothing that can be seen,** in either of the two forms it was tried in: a list without the key in use, read with a made-up key, no longer names the record's key, and rule 61 then goes by the record |
| CI on `137ff0e` — the same code, with the rewritten test of the damaged list | all three green: `Build NChat APK` `46002412394`, `Encryption tests on Android` `46002412550` (324 tests, 0 failed on Android 7 and on Android 14), `Cloudflare backend` `46002423401` |
| CI on `7daa1c5` — the same code, with the first version of this entry | all three green: `45996011926`, `45996011771`, `45996020482` |
| CI on `24a3110` — the code as it stands | `Build NChat APK` `45993132662`: green — the 71 tests of the CI scripts, the unit tests (with `KeyRoutesTest` under Gradle), the signed release build; 22.8 MB, 11,782 classes (11,767 on `main`). `Encryption tests on Android` `45993132745`: green on Android 7 and 14, **324 tests, 0 failed** on each (296 on `main`); the app starts and shows "Welcome Back" / "Sign In". `Cloudflare backend` `45993142215`: green |
| CI on `89e7454` — the first version | all three green: `45990126437`, `45990126349`, `45990134174` |

**Not checked, not built.**
- **Nothing ran on a phone.** Not the replacement, not an update from the installed build, not a week passing. In the tests a week passes because the test moves the clock.
- **The new app and the real backend have never met on this route.** `NChatApi.replaceSignedPrekey` and `ApiKeyDirectory.replaceSignedPrekey` are compiled by CI and run by no test; that a 404 and a 409 arrive as `ApiException` with that status is read in `ApiClient`. `KeyRoutesTest` compares text.
- **`ServiceLocator` is not changed and is run by no test.** That it calls `sync()` at the four moments named above is read.
- **An older build installed over this one** (rule 58): the form of the record is pinned by a test against the form `main` writes; the installation itself was not run.
- Not built, as before: a limit for cost 7 of the entry "Log Out keeps the messages…"; a notice of its own for storage that cannot be opened; telling the user about an incomplete erasure.

**Next.**
1. **The owner's six tests** on the file of release `nchat-v1.0.77`, and the answers.
2. **The owner's word on pull request #101** — "merge" puts the key replacement into the project **and updates the backend for every user** (rule 6: say so again when asking). Count first: `git rev-list --count origin/main..HEAD`.
3. After a merge: on the owner's phone, the first look of the new app replaces the key — nothing to see, and that is what to check: chats go on, no "security code changed" on the friend's phone.
4. **The version bump** (86 / 1.0.78, `app/build.gradle` and `version.json` together) **on the owner's word**. The battery question stays as it is.
5. As before: the limit for cost 7 when the owner answers; Phase 2 (§33) with the decision of rule 40. One phone per account stays.

*(2026-11-27, later: steps 2 and 4 have the owner's word; step 1, the owner's six tests, has not happened — the owner tests later. The next entry.)*

### The owner's word: merge, and raise the version — what pull requests #100 and #101 brought has not been tested by the owner, who will test it later (2026-11-27)

**Does this reach users? Yes — both parts, the same day.** (1) **The backend:** the merge of pull request #101 is a deployment to every user (rule 6) — one new route, no change to the database. (2) **The app:** the version is raised to 1.0.78 (86) right after it, as a change of its own (pull request #102); from the moment that is merged and built, every installed app shows "Update available" by itself. **This entry is committed before both merges.** `gh pr view 101 --json state,mergedAt,mergeCommit` says whether and when; the entry after this one has what was seen.

**What the owner said** (2026-11-27, to the reply that had the six tests, what was built, the admission about the backend, and the question whether to put the key replacement in now): *"Merge to main and write agent.md that these features untested by me I'll test them later. You just merge to main I'll update the app using inside built-in update."*

**One question was asked before anything was merged, and why.** The built-in update shows a version only when `version.json` on `main` names a higher version code than the installed app has (`AutoUpdater.checkForUpdate`: `remoteCode <= BuildConfig.VERSION_CODE` → nothing). A merge alone would have left the owner with Settings ▸ "Check for updates" ▸ "You are on the latest version." — and the owner had said how the update was to come. Raising the version offers the app to every user, and rule 13 leaves that to the owner's word; "we'll raise the version later" was the last word on it. So, in the form of rule 12, with what each answer leads to:

> *"I will merge now. One thing first: the built-in update only shows a new version if I also raise the version number to 1.0.78. Do you want that now?"*
>
> - **"Yes, raise to 1.0.78"** — *"About 40 minutes from now your app shows "Update available" → "Update now". Every other user's app shows it too: they get encryption, the new Log Out and the weekly key before you have tested the last two."*
> - "No, merge only" — *"The server is updated. In the app, "Check for updates" says "You are on the latest version" — on your phone too. You install from the download link to test. Other users get nothing until you say "raise the version"."*

**The owner chose "Yes, raise to 1.0.78".**

**Untested by the owner. The owner's word is that it is tested later.** Written here because the owner asked for it to be written. Do not write "tested", "verified" or "finished" for any row below until the owner has reported, and when the report comes, write it down in the owner's words.

| What | From | Seen on a phone by the owner |
|---|---|---|
| "Log Out" keeps the messages and the keys on the phone for the same account; signing in again shows the chats; contacts are told nothing | pull request #100 | **no** — tests 1, 2 and 3 |
| "Log out and erase" with "Save a backup first"; "Restore your messages?" after a sign-in that starts anew | #100 | **no** — test 4 |
| One notice "🔒 … messages can't be shown on this phone" with "Restore backup", instead of a line for every message | #100 | **no** — test 5 |
| Another account that signs in on the phone sees nothing of the first | #100 | **no** — test 6 |
| The signed prekey replaced every week — nothing to see: the chats go on, and the contact's phone shows no "security code changed" | #101 | **no** |
| The update itself: 1.0.78 installed over what the phone has, by the built-in update | the version raise | **no** |
| For comparison — end-to-end encryption as pull request #98 brought it (the build of 2026-11-24) | #98 | yes, on 2026-11-25: "everything worked"; no more is known of that test (the entry "The owner's test on phones…") |

The six tests are in the entry above, as they were given to the owner. They stay the list, with the two phones, the backup saved first, and the answers by number.

**What this means for whoever works here next.**
- **The app that every user is offered contains things nobody has seen on a phone** — not the owner, and no agent: an agent has no phone; the emulators of Android 7 and 14 run the tests and start the app as far as its sign-in screen. The status of E2EE stays `IMPLEMENTED_UNVERIFIED`, and by rule 4 none of this is called finished.
- **Do not wait for the owner's test before other work, and do not ask for it in every reply.** The owner said "later". When the owner reports — "1 ok", "3 failed: what was on the screen", the phones and their Android versions — write it here.
- **A failure the owner reports is a failure in the released app.** It is repaired in a next version (1.0.79), tests first. The version cannot be taken back: Android does not install a lower version code over a higher one.
- **The backend's new route can be taken back on its own.** The app reads "not found" as "not yet" and keeps its key (rule 55), so a rollback in the dashboard (the Worker ▸ Deployments) leaves the new app working.

**The order of the work,** each step looked at before the next: this commit → CI → the merge of #101 → the check `Workers Builds: nchat-friends` on the merge commit, the runs on `main`, the release file → the version raise as pull request #102 → CI → its merge → the release `nchat-v1.0.78` and its file, and `version.json` on `main`.

### Pull request #101 merged and the backend deployed; version 1.0.78 (86) — every installed app is offered the new one, before the owner has tested it (2026-11-27)

**Does this reach users? Yes, everybody.** **The backend:** since 15:55:17 UTC it has the route that replaces a signed prekey. **The app:** this entry is on the pull request that raises the version (#102). From its merge on, `version.json` on `main` names 86, and every installed app shows "Update available" by itself — at its next start, or at a return to the foreground six hours or more after its last look. **It is the first version users are offered since 1.0.77, so they get at once everything merged since then:** end-to-end encryption (pull request #98), "Log Out" that keeps the messages (#100), the signed prekey replaced every week (#101). The owner asked for it, and has not tested the last two (the entry above). **This entry is committed before the merge of #102:** `gh pr view 102 --json state,mergedAt,mergeCommit` says whether and when, and the entry after this one has what was seen of the release.

**Pull request #101 — what was done, and what the checks show.** `gh pr merge 101 --merge`, on the owner's word: merged 2026-11-27 15:54:25 UTC, merge commit `0b15f86902cfa8b982f62862d7ced924bad7520d`, 14 commits. Before it, all three workflows were green on the branch's head `24e283c` (runs `46027726452`, `46027726137`, `46027736293`).

| Check, on `0b15f86` | Result |
|---|---|
| `Workers Builds: nchat-friends` — this is the deployment of the backend | **success, 15:55:17 UTC**; build `adc754f6-e722-46dc-ae83-0738c3503565`, version `b8b023f2-0229-4036-bbe3-c78df0783ff5` |
| `Cloudflare backend` (type check and tests), run `46029010417` | green |
| `Build NChat APK`, run `46029010138` | green: the unit tests; signature and version verified; 22.8 MB, 11,782 classes |
| `Encryption tests on Android`, run `46029010399` | green on Android 7 and on Android 14: **324 tests, 0 failed** on each; the app starts and shows "Welcome Back" / "Sign In" |
| Release file `nchat-ui-lab.apk` of `nchat-v1.0.77` | built again: 23,959,727 bytes, 16:01:50 UTC — the build with #101, still called 1.0.77 (85), and the last under that number |
| The live backend, `GET /health` | `{"ok":true}` at about 15:58 UTC, through the page-fetch tool — the one thing of the backend that can be asked from the sandbox |

**Not known about the deployment:** that the new route answers on the live backend. It takes a signed-in request, and nothing is run against the live account (rule 8). Known: Cloudflare built and deployed the commit that has the route, and the backend answers. The first phone with the new app is the check — it replaces its key at its first look after the update, and there is nothing to see.

**The version raise — what changes.** Two files together (rule 13) and nothing else: `app/build.gradle` (`versionCode 86`, `versionName "1.0.78"`) and `version.json` (`versionCode`, `versionName`, `releaseTag` `nchat-v1.0.78`, `apkUrl` — the file of that release — and `releaseNotes`). The signing key and `signingCertSha256` are as they were.

**How it reaches a phone.** Read in the code. `app/…/core/update` has not changed since 2026-11-10, so the installed apps have this updater — the one that carried 1.0.75, 1.0.76 and 1.0.77.
1. `AutoUpdater.checkForUpdate` reads `version.json` from `main`. 86 is higher than 85 → the page "Update available" with "What's new" (the release notes), "Not now" and "Update now". Settings ▸ "Check for updates" finds the same.
2. "Update now" downloads the file at `apkUrl`, checks that it is NChat, that its version code is 86 and that it is signed with the key named by `signingCertSha256`, and hands it to Android's installer. The first update on a phone asks for "Allow from this source".
3. **For some minutes after the merge the manifest says 86 and the file is not there yet:** the build on `main` needs about seven minutes to publish release `nchat-v1.0.78`. A phone that looks in that time shows the page, and "Update now" answers "This update is not on the download server (HTTP 404). A new version can take a few minutes to appear there: please try again shortly." (`ApkDownloader`.) It was so at every release.
4. What the build on `main` checks before it publishes, CI has checked on the branch: the file's version code and name against `version.json`, the tag and the address against the version name, the signer against the pinned key (`.github/scripts/verify_release_apk.py`).

**The release notes** — in `version.json`, shown under "What's new" and on the release page — say what a user gets since 1.0.77 and what is not encrypted. Each sentence was checked against this file before it was written: what is sealed and what is not (the E2EE paragraph of §15; "What the server still sees" in the limits of Batch 6); when a chat and when a group becomes encrypted (every member — limit 4 of Batches 4 and 5); "Not encrypted" only in a chat that is encrypted (rule 14); the security code under the menu of a chat with one person ▸ "Encryption"; one phone per account; "Log Out" and "Log out and erase"; Settings ▸ "Chat backup"; no password reset; the weekly key; smaller videos and voice messages; the smaller app (the file: 31.1 MB → 24.0 MB). **They do not say that the encryption is complete or has been audited, and they say nothing about calls:** calls were not changed and are not among the things that are sealed.

**What every user gets with this version, at once.**

| What | From | Seen on a phone |
|---|---|---|
| End-to-end encryption: messages to one person and in a group, photos, videos, voice messages, documents, locations; the security code as a number and as a QR code; the notice when a contact's keys change; the lock and "Not encrypted"; one phone per account; the chat backup; what the phone keeps is sealed; smaller media; the app shrunk (R8) | pull request #98 | by the owner on 2026-11-25: "everything worked" — no more is known |
| Nothing in the app (the emulator job in CI) | #99 | — |
| "Log Out" keeps the messages and the keys; "Log out and erase"; one notice for what cannot be shown; "Restore your messages?" | #100 | **no** |
| The signed prekey replaced every week | #101 | **no** |

**What a user can meet and take for a defect** — said to the owner before the test of 2026-11-25, and true for every user from now on:
- A chat is encrypted only when both people have 1.0.78, a group only when every member has it. Until then it looks as it always did.
- One phone per account: the second phone that signs in signs the first one out ("This account was signed in on another phone").
- After "Log out and erase", or on another phone, the encrypted messages from before are one notice "🔒 … messages can't be shown on this phone" — unless a backup was saved before and is restored.
- There is no password reset.

**Not checked.**
- **No phone.** Not the built-in update from an installed 1.0.77 to 1.0.78. Not the first start after it: the sealing of what 1.0.77 left readable on the phone, the registration of the keys, the first replacement of the signed prekey. Nothing of #100 and #101. The emulators install the app on an empty device, never over an older one.
- **The published file was not downloaded.** Its size and time are from the release API; what is in it, from the checks of the build that made it.
- **The new route on the live backend** (above).

**Going back, if something is wrong.**
- **The backend:** in the dashboard, the Worker ▸ Deployments puts back the version before `b8b023f2…`. The new app goes on working (rule 55: "not found" is "not yet").
- **The app:** a version cannot be lowered. A repair is 1.0.79, tests first. Until it is there, `version.json` can be set back to 85 so that no further phone is offered 1.0.78; the phones that have it keep it. Only on the owner's word.

**Next.**
1. **The owner updates through the app** and says what happened. That is the first run of the built-in update to 1.0.78 and of everything above.
2. **The owner's six tests, later** — they are in the entry "The signed prekey is replaced every week…" — and the answers by number.
3. As before: the limit for cost 7 of "Log Out keeps the messages…" when the owner answers; Phase 2 (§33) with the decision of rule 40. One phone per account stays; the battery question stays.

### Version 1.0.78 (86) is published: pull request #102 merged — what the release shows, and what the owner was told (2026-11-27)

*(Preserved verbatim from open notes PR #103 and rolled into `main` on 2026-11-29 by the owner's instruction.)*

**Does this reach users? Yes: since 16:24:52 UTC every installed app can update to 1.0.78 from inside the app.** This entry itself is notes. It was originally written on pull request #103 (notes only, left open so merging would not trigger a rebuild of release `nchat-v1.0.78`).

**What was done.** `gh pr merge 102 --merge`, on the owner's word ("Yes, raise to 1.0.78"): merged 2026-11-27 16:18:34 UTC, merge commit `cbaf5005f202cc51d1aa6406a7d33418c5182995`, two commits (`9bfed15` the version, `e3d97e5` this file). Before it, on the head `e3d97e5`: `Build NChat APK` `46030804202` green — the release APK built there was 86 / 1.0.78 and passed the check against `version.json`; `Encryption tests on Android` `46030803981` green, 324 tests and 0 failed on Android 7 and on Android 14.

| Check, on `cbaf500` | Result |
|---|---|
| `Build NChat APK`, run `46032505649` | green: the backend's address is in the build; the unit tests; **the APK's version (86 / 1.0.78) and its signer verified against `version.json`**; 22.8 MB, 11,782 classes; published |
| `Encryption tests on Android`, run `46032505539` | green on Android 7 and on Android 14: **324 tests, 0 failed** on each; the app starts and shows "Welcome Back" / "Sign In" |
| `Workers Builds: nchat-friends` | **there is none: this merge did not deploy the backend** — as intended; nothing under `worker/`, three commits in the push |
| `version.json` on `main` | 86, 1.0.78, `nchat-v1.0.78`, the address of that release's file (read through GitHub's API) |
| Release `nchat-v1.0.78` | published 16:24:52 UTC; it is the one GitHub calls "latest". `nchat-ui-lab.apk`: 23,959,727 bytes, sha256 `da3f0267bd1321998e08888d8041efda5a8991c2d74b9bdc6573f8bf285dcfa7` (the digest GitHub gives) |
| The address in `apkUrl`, asked as the app asks it | answers 302, a redirect to GitHub's file host: the file is there. **The file itself was not downloaded** — the sandbox does not reach that host, nor the one that holds a run's artifacts |

**From 16:18:34 to 16:24:52 UTC** the manifest named 86 and the file was not there: six minutes, with the message quoted in the entry above for a phone that tried.

**Release `nchat-v1.0.77` stays** on the release page with its last file — the build with pull request #101 under the old number, 16:01:50 UTC. No app is pointed at it any more.

**The day in three lines** (2026-11-27, UTC): 09:50 pull request #100 merged, no deployment · 15:54 pull request #101 merged, the backend deployed at 15:55:17 · 16:18 pull request #102 merged, 1.0.78 published at 16:24:52.

**What the owner was told,** in the form of rule 12 — what to do first, no question:
1. Open NChat; the page "Update available" comes by itself; "Update now". If it does not come: Settings ▸ "Check for updates". If Android asks: "Allow from this source", then back.
2. The friend's phone needs 1.0.78 as well: a chat is encrypted only when both have it.
3. What was done: the merge, the backend updated (Cloudflare's check), the version raised and published, and that it is written here that the owner has not tested these features and tests them later.
4. What to know: every other user's app shows the same update, and they get encryption, the new "Log Out" and the weekly key at once; nobody has run this version on a phone, the owner's update is the first; a version cannot be taken back on a phone, a repair is 1.0.79.

**Not checked** — as in the entry above: no phone; the published file not downloaded; the new route not called on the live backend.

**Next.**
1. **The owner's update through the app, and what the owner says about it.** If the owner reports that no update is offered: `version.json` on `main` (86), the release and its file (above) are in place — then ask what Settings ▸ "Check for updates" says, word for word.
2. **The owner's six tests, later** — in the entry "The signed prekey is replaced every week…" — and the answers by number. Untested by the owner until then (the entry "The owner's word: merge, and raise the version…").
3. As before: the limit for cost 7 of "Log Out keeps the messages…" when the owner answers; Phase 2 (§33) with the decision of rule 40. One phone per account stays; the battery question stays.

### The owner asks: can a version be taken back, and can the repository be private? Answered; nothing changed (2026-11-28)

*(Preserved verbatim from open notes PR #103 and rolled into `main` on 2026-11-29 by the owner's instruction.)*

**Does this reach users? No.** Two questions answered and written down; this file only. Nothing deployed. Rule 14 at the top of this file was added with this entry.

**What the owner asked** (2026-11-28, to the reply that said "a version cannot be taken back on a phone"): *"What do you mean by no going back? Can't we just pull back the previous version again if latest version is having errors? And also tell me currently the repo is public anyone can access and steal my source code which i don't want never ever. So can i make it private? Will you be able to still edit in the private visibility?"*

**1. Taking a version back — what is possible and what is not.**

| Case | Possible | How |
|---|---|---|
| A phone that has not updated yet | **yes** | The version raise is reverted — `app/build.gradle` and `version.json` both back to 85 / 1.0.77; the build on `main` compares the two, so both. `version.json` then names 85, and an app of 85 or 86 is offered nothing (`remoteCode <= VERSION_CODE`). About a quarter of an hour with CI. On the owner's word |
| A phone that has 1.0.78, back to 1.0.77 | **no** | Android does not install a lower version code over a higher one. Only by uninstalling first, which removes the keys and the messages on that phone |
| The same phone, the way that works | **yes** | 1.0.79: the repair, or the faulty part taken out again. It comes through the same built-in update |
| A 1.0.79 that takes out everything since 1.0.77 | not sensibly | What 1.0.78 wrote on the phone is sealed, and what was exchanged since is sealed on the server; the code of 1.0.77 reads neither |
| The backend | **yes** | The dashboard, the Worker ▸ Deployments. The app goes on working (rule 55) |

**2. Making the repository private — what it would do today.**

- **It breaks the built-in update of every installed app** (rule 14). Read in `AutoUpdater.kt` (the two addresses; a status other than 200 is an error, and 404 is not tried again) and in `SettingsViewModel.checkForUpdates` (the message); the page that opens by itself stays quiet when a look fails. Nothing else in `app/`, `worker/` or the workflows reads the repository from outside (grep for `githubusercontent`, `releases/download`, `releases/latest`).
- **The agent's access should stay.** The token in the sandbox is an installation token of a GitHub App: the traffic API answers "Resource not accessible by integration". An installation is on the repository, whatever its visibility. **Not tried** — it cannot be tried without flipping the switch. If it failed, the owner would reconnect GitHub in Arena.
- **Cloudflare's deployments should stay.** Its Git integration: "Both private and public repositories are supported" (found by search on 2026-11-28, quoted from Cloudflare's guide for Pages; Workers Builds uses the same connection to GitHub). Not tried either: check `Workers Builds: nchat-friends` on the first merge that changes `worker/` after a switch.
- **GitHub Actions stops being free.** Free and without a limit for a public repository; for a private one the Free plan includes 2,000 minutes and 500 MB of stored artifacts a month, and a minute after that costs $0.006 (search, 2026-11-28; three pages that quote GitHub's billing documentation). **Measured:** the 41 runs created on 2026-11-27 took **322 minutes for 15 commits — about 21.5 minutes a commit** (the build 87, the two emulator jobs 223, the backend 12; each job rounded up to a minute). The free part is then about 93 commits a month, or six days like that one. Every build also stores the APK as an artifact — about 15 MB, kept 30 days — and 500 MB is 33 of those. **Not known:** whether the emulator jobs run as they do now on the machines a private repository is given.
- **It does not take back a copy that was already made.** The repository has 0 forks, 0 stars and 0 watchers (API, 2026-11-28 03:20 UTC). Who cloned it cannot be seen with this token (traffic: 403). The app itself is in every user's hands as a file that can be taken apart. Of the owner's public repositories none other is an NChat repository; `nchat-friends` is not among the public ones.
- **The signing key has been public as long as the repository.** `.github/nchat-demo-keystore.b64`, with its password in `build-apk.yaml` (§15: "not a secure production credential"). Whoever copied it can sign a file that Android accepts as an update of NChat on a phone that has NChat. The built-in update does not take such a file — it downloads only what `version.json` on `main` names — but a file sent to somebody and installed by hand would replace the app and read what it holds. Private hides the key from now on and does not make it secret again. A new key is a migration: an installed app takes only a file of the old signer; Android 9 and later know a change of key with proof of the old one, Android 7 and 8 do not. **A piece of work of its own. Said to the owner in one sentence on 2026-11-28; nothing decided.**
- **`worker/LICENSE` is the MIT licence:** it lets anybody copy and use the backend's code. It came with the code from the old repository. For an owner who wants the code to be nobody else's to use, that file says the opposite. **Not raised with the owner yet** — it belongs to the move to private.

**What the owner was told** (rule 12: the two answers first, one question):
1. "No going back": a phone that has not updated can be kept on 1.0.77; a phone that has 1.0.78 cannot be given the older one, because Android refuses and uninstalling deletes its messages and keys; a repair comes as 1.0.79 through the same update; the server can be put back with a tap.
2. **"Please do not switch it to private yet"** — yes it can be done, yes the agent can go on working there, but the update inside the app would stop for everybody, a repair included. Also: private does not take back copies; the automatic tests would have a monthly limit.
3. The order proposed: the app takes its updates from the owner's own server instead of from the repository → that goes out as 1.0.79 while the repository is still public → when the phones have it, the owner switches to private, with the taps given. And one sentence that the signing key is a separate job for later.
4. **The question: "Do you want me to start on this?"** Yes → the first step is built, tests first, and shown before anything reaches users. No → everything stays as today.

**Notes for whoever builds it — nothing here is decided.**
- **Where updates could come from.** *A — the Worker and R2:* the Worker answers the manifest and hands out the file from R2. Independent of GitHub, one repository. CI has to get the file there: a route on the Worker that takes it, behind a secret the owner sets once in GitHub and once in Cloudflare (the owner sets it; no agent asks for it or sees it — rule 8), or another way that needs no credential in CI. *B — a second, public repository with the manifest and the files only:* no source in it, but a second repository (rule 1), and publishing into it needs a token too. *C — the Worker fetches from the private repository with a read-only token:* a token that expires breaks the update without anybody noticing. **Not an option:** any token inside the app.
- **The app keeps every check it has** — the package, the version code, the signer — whoever serves the file. The manifest's `signingCertSha256` comes from the same place as the file and adds nothing against a server that lies; what counts is Android's own rule (same signer) and the comparison with the signer of the installed app.
- **Apps up to 1.0.78 go on asking GitHub.** A phone that has not taken 1.0.79 when the switch is flipped loses the built-in update and needs one installation by hand. So: 1.0.79 first, then wait, then the switch. The download count of the release's file helps to see how far the phones are (`gh api repos/cybereagle472/NChat-kotlin/releases/tags/nchat-v1.0.79`). The file of 1.0.78 had been downloaded 8 times by 2026-11-28 03:20 UTC.
- **CI on a private repository:** what runs on every push has to fit 2,000 minutes — the emulators on pull requests and `main` only, for instance — and the artifact has to be kept for a day, not thirty.
- **The switch itself** is the owner's: the repository's Settings ▸ General ▸ Danger Zone ▸ "Change visibility". It can be flipped back.

**Next.** The owner's answer. Until then the repository stays public and nothing is built. Before that, as in the entry above: the owner's update through the app, and the six tests later.

### Full codebase vs. `agent.md` audit, strict `$0` cost mandate (Rule 15), and mandatory agent pre-work protocol (Rule 16) merged to `main` (2026-11-29)

**Does this reach users? No.** This update changes `agent.md` only — zero changes to `app/`, `worker/`, `server/`, `version.json`, or workflows. Merged with `[skip ci]` (1 commit, 0 files under `worker/`) so neither `Workers Builds: nchat-friends` nor `Build NChat APK` runs, preserving the live `nchat-v1.0.78` release APK untouched while phones may be downloading it.

**What was done on the owner's instruction (2026-11-29):**
1. **Direct source-code audit against `agent.md` (`cbaf500` / `v1.0.78`):** Inspected `app/` (E2EE stack, repositories, CallRepository, Settings, Preferences, NChatTheme, BackgroundSyncService, NcNotifications, AutoUpdater, Manifest), `worker/` (`index.ts`, routes, `RealtimeRoom.ts`, `media-access.ts`, `password.ts`, `backup.ts`, migrations `0001`–`0009`), `server/` (drifted at `0005`), and `.github/workflows/`.
2. **Added Rules 14, 15, and 16 to §0:**
   - **Rule 14** rolled in from open PR #103 (keep repository public until the in-app updater no longer depends on GitHub URLs).
   - **Rule 15 (new):** Hard **$0.00/month cost mandate** — stay strictly inside Cloudflare Free (`Workers`, `D1`, `R2`, SQLite `Durable Objects`, `Realtime` 1 TB free egress), GitHub Actions free allowance, and direct APK distribution; warn upfront and propose `$0` alternatives before anything that could bill.
   - **Rule 16 (new):** Mandatory 6-step protocol for every future AI agent — (1) read current rules + verify live source code; (2) audit available Cloudflare/GitHub/Android assets and `$0` cost limits; (3) fact-check competitors against current reality; (4) explain clearly in plain words to the owner and ask questions to clear all doubts BEFORE editing; (5) plan structured, aligned, test-backed edits instead of blind edits; (6) never break anything existing and working.
3. **Added §0.1 and §0.2 at the top of `agent.md`** so future agents immediately see verified current state, exact Cloudflare/GitHub free-tier ceilings (including the `RealtimeRoom` missing WebSocket Hibernation duration risk), the six live code bugs/drifts found on 2026-11-29, the prioritized P0/P1/P2 roadmap, and the fact-checked late-2026 competitor table — without deleting historical §§1–36.
4. **Rolled in PR #103's two factual entries (2026-11-27 and 2026-11-28)** verbatim so `main` is the single complete source of truth (PR #103 is now superseded and can be closed by the owner whenever convenient).

**Not changed / not deployed:** No app code, no Worker code, no D1 migration, no version raise, no release asset replacement.

### The five screenshots of 2026-11-30: view-once cannot be screenshotted, and no screen shouts at the person using it

**Does this reach users? Not until the owner merges and a version is raised.** `app/` only: no `worker/` change, so no backend deployment; no `version.json` change, so no phone is offered anything new yet.

**The owner's five screenshots** (twelve hours after 1.0.80 went out) and what each one became:

1. **A screenshot of a view-once photo** (12:25). The dialog set `FLAG_SECURE` on its own window; the capture came out anyway. Now the flag goes on the **activity** window too while the viewer is open (`Step5ChatUi.kt`), Recents is told not to keep a picture of it (`setRecentsScreenshotEnabled(false)`, API 33+), Android 14's `ScreenCaptureCallback` makes the viewer say "Screenshots are blocked here" when someone tries, the server copy is burned on open and the burn is retried once if the request fails, and the temporary video file is deleted on close and swept on the next open. Nothing of the media is written to disk except that clip, and the media gallery already filters `viewOnce` out.
2. **A profile whose @line was the account UUID** (12:05). The line was `@<personId>` on call-log profiles and `@usa` (the title, squeezed) on chat profiles — neither is a handle. `readableHandle()` in `ProfileViewScreen.kt` now refuses blanks, UUIDs, ids, over-long strings, non-username characters and name-derived strings; both call sites pass the real handle from the friend graph, or nothing.
3. **The "1 message can't be shown on this phone" card** (7:45). The owner: *"this pop up is very frustrating… make it professional"*. It is now a small left-aligned bubble in WhatsApp's words — "Waiting for this message / This may take a while." plus one quiet "Restore backup" link (`RestoreText.kt`, `LockedNotice.kt`). No lock emoji, no red, no centred card, no bold.
4. **"Couldn't load your groups — timeout" in red over a readable list** (12:17). The bar is gone (`ChatsScreen.kt`); `reload()` keeps the reason for the log and retries twice on its own, 4 s then 12 s (`scheduleQuietRetry`), capped so a dead backend cannot become a loop. The orange "Nothing loaded from the server" banner on the home screen stays — it only appears when the app genuinely has nothing.
5. **"Couldn't load this voice message — the file is no longer on the server"** (7:46). The owner: *"like WhatsApp… say this media is no longer available, ask the other person to send again"*. A 404 now carries `gone = true` (`MediaFileException`), `MissingMedia` remembers the message id once, and the bubble says "Voice message no longer available / Ask the sender to send it again." in place of the player. Photos say the same inside the tile; video says it in the tile it should have played in. No toast anywhere for missing media.

**Pinned by tests:** `ChatUiRulesTest` gained five source-reading tests (one per screenshot) and `ConversationTimelineTest.theNoticeIsQuietAndSaysWhatIsHappening` replaces the old wording test. Python release tests 73/73 green; the Kotlin suite and two emulators are the CI answer.

**Not done, deliberately:** files still send without a preview; a video preview shows a tile, not a frame; on a phone whose built-in screenshot tool ignores `FLAG_SECURE` (some Chinese ROMs), the capture still happens — the flag is the platform's only mechanism, and the warning plus the immediate server burn is the honest best that can follow it.

### Round four of 2026-11-30: NChat's own tones, two sounds in an open chat, and the low-poly chat background

**Does this reach users? Not until the owner merges PR #116 and a version is raised.** `app/` only — no `worker/`, no `version.json`, no release. Still `1.0.80` / build `88`.

**The owner's three requests, and what each became.**

1. **The own-profile pages must look premium — on sign-up and in Settings.** The sign-up screen's centred avatar and its four caption lines were replaced by one *live preview card*: photo (with a gradient ring and camera badge), name, @handle and bio exactly as a friend meets them, updating as they type. The fields now warm up when the caret is inside them (rim, tint, label, icon), the error notice is a quiet neutral card with a violet icon instead of a red alarm (standing rule: no frustrating error surfaces), and the call to action gained depth. The Settings ▸ Profile page got the same language: an aurora band with the photo lifted onto its lower edge, then name, handle and bio centred beneath it, above the existing editable rows.
2. **The sounds must be NChat's own.** `res/raw/`: `ringtone_1.mp3` (600,960 B — the default ring), `ringtone_2.mp3`, `notification_1.mp3` (the default message tone), `notification_2.mp3`, `chat_incoming.mp3`, `chat_sent.mp3`. `SoundSettings` (`nchat_sounds`) stores the two choices plus the in-chat switch; `CallRingtone` (MediaPlayer, looping, respects silent/DND) rings the incoming-call screen and stops *before* the call is handed off; the `calls`, `events` and per-chat notification channels now carry the chosen tone and are **rebuilt** when the choice changes (`rebuildSoundChannels()`), because Android cannot change a channel's sound in place. The system default ringtone is no longer heard anywhere (`RingtoneManager` removed from `NcNotifications`).
3. **The two in-chat effects must be instant.** `ChatSounds` (SoundPool, preloaded in `ServiceLocator.init`) plays `chat_incoming` when the other side's message arrives *in the chat on screen* and `chat_sent` at the moment you press send (not when the store echoes the bubble back). The arrival effect ignores history loaded when the chat opens, and nothing plays while the screen is not `RESUMED`.
4. **The chat background.** The default is now the **low-poly mesh** the owner designed for `nchat-friends` (`src/components/LowPolyBackground.tsx`) — a seeded, deterministic field of ~64 facets in the app's violet/purple/fuchsia family, drifting over 55 s with a slow twinkle — painted by `feature/chats/ChatBackdrop.kt` with a **light** palette (white facets over lilac) and a **dark** one (indigo/violet, lower alphas). The three uploads ship as `drawable-nodpi/chat_theme_{birds,blossom,flowers}.webp` (405 KB, 275 KB, 669 KB): the two transparent paintings sit on a tinted base of their own with top/bottom veils and drop to a soft presence in dark mode; the opaque floral mosaic is cropped to fill and veiled (white in light, near-black in dark). The picker's preview *and* its tiles now draw the real backdrop instead of a colour swatch.

**Pinned by tests:** `ChatSoundAndBackdropTest` (nine source-reading tests: the six tone files exist, the call channel uses our ringtone and never the system's, a tone change rebuilds the channels, the call screen rings then stops on answer/leave, arrivals pop once and history is silent, the menu offers both tones and the switch, the default is the mesh with both palettes, the backdrop sits behind the messages). Python release suite 73/73 green.

**Not done, deliberately:** no per-chat custom tones; no wallpaper per conversation (one choice, as before); the mesh animates with the chat on screen only because the composable leaves with the screen — there is no fps governor beyond that.
### Usernames: unique, and changeable once every seven days (2026-11-30)

**Does this reach users? Not until PR #116 is merged and a version is raised.** `worker/` **and** `app/` — this is the first round in the PR that needs the backend deployed, because the week is enforced on the server (the owner chose that from three options: 7 days, old handle free immediately, enforced server-side).

**Why the server.** A week that reinstalling the app resets is not a rule. `PATCH /users/me` in `worker/src/routes/users.ts` now:
- validates the shape (`/^[a-z0-9_]{3,20}$/`, 400 otherwise),
- keeps uniqueness (409, unchanged),
- refuses a change inside seven days with **429** and `next_change_at` (the exact moment it lifts),
- does **not** treat sending back the handle you already have as a change (no 429, no spent week — answers 200 with the profile),
- and never spends the week on a refusal (taken / bad shape happen before the cooldown check).

There is **no migration**: `users.username_last_changed` has existed since `0001_init.sql`; it was written but never read. `GET /users/me` and `PATCH /users/me` now also return `username_change_allowed_at`, computed on the server, so no phone has to guess the date or trust its own clock.

**The app.** `UsernamePolicy` (`core/util/`) is the clock and the shape (sanitize, `isValid`, `allowedAt`, `canChange`, `formatDay`, `lockedMessage`); `UserProfile` carries both dates; `ProfileRepository.changeUsername` is **deliberately not optimistic** — it returns `Changed / Taken / TooSoon(allowedAt) / NotAllowed / Failed` so the screen can say why instead of showing a handle that snaps back. Settings ▸ Profile's Username row is no longer a lock: while the week runs it shows the date it lifts (*"You can change it again in 6 days, on 6 Dec 2026."*), and when it is open the pencil turns the row into a field with a debounced availability check, a spinner, a green tick or a quiet "Somebody already has this one." Sign-up caps the field at 20 characters so the server's 400 is never reached by ordinary typing.

**The clock starts with the first choice**, including the one made at sign-up — the literal "once every 7 days" the owner picked, and what TikTok does. If he wants the first change after sign-up to be free, it is one line in the Worker.

**Pinned by:** `worker/test/username-change.test.ts` (five D1 tests: first set + refusal + 8-days-later + uniqueness + no-op + shape + account that never had one) and two Kotlin suites — `UsernamePolicyTest` (arithmetic and wording) and `UsernameRulesTest` (the Worker rule, the payload key, the wiring, the absence of the read-only row, the existence of the Worker tests).
### Round five of 2026-11-30: the tones move to Notifications, and the mesh becomes the website's mesh

**Does this reach users? Not until a new PR is merged and 1.0.82 is raised.** `app/` only.

**The owner's two answers.** (1) Choosing the ringtone and the message tone now lives on **Settings ▸ Notifications** — *"Move the tone choices to this Notifications page"* — not in Chats: **Calls** gains a **Ringtone** row (Ring 1 / Ring 2, tap to hear), **Sound** gains a **Message tone** row (Tone 1 / Tone 2) and the **Sounds in chats** switch, and the whole Sounds section was removed from **Chats**, which is wallpaper only again. (2) *"Yes it's there but not exactly like it was in the nchat-friends"* — so `ChatBackdrop`'s mesh was rebuilt from `LowPolyBackground.tsx` rather than approximated: 10 × 8 jittered grid split by random diagonals (**160** facets, not 64), edge points un-jittered, mulberry32 with **seed 7** (the same mesh the website draws), the web's palette, base opacity 0.07–0.23 with peaks up to 0.4, each facet on its own 6–13 s clock with a 0–9 s delay (driven by `withFrameNanos`, not one global sine), 112% "slice" cover with the 55 s drift, and the **bottom fade 76% → 94%** applied as per-facet alpha, plus a clean white / deep-violet base instead of the app's body gradient.

**Not done, deliberately:** the missing-voice-note toast was left exactly as 1.0.81 has it (the screenshot that showed the old sentence was taken before the update); the third answer was "toast when I tap it", which is what ships.
### Round six of 2026-11-30: Settings that only say what matters, and a call that is allowed to exist

**Does this reach users? Not until a new PR is merged and 1.0.82 is raised.** `app/` only — no Worker change, no migration.

**Settings, cleaned to WhatsApp's shape.** The main page is now six rows and two quiet groups: *Account security · Privacy · Notifications*, then *Storage and data · Chats · Chat backup · Appearance*, then *Help · About · Check for updates*. **Language is gone** (English only; the row opened a "coming soon" toast, which is a dead row), and **Blocked users is gone from the main page** — it is now **Privacy ▸ Blocked contacts**, with the count on the row and its back button returning to Privacy. **Online status is no longer a second switch that could contradict Last seen**: the row is one decision, *"Last seen and online"*, and choosing *Nobody* turns the green dot off with it. **Notifications** keeps exactly three blocks — *Message notifications* (on/off, preview, sound, message tone, sounds in chats, vibrate), *Call notifications* (on/off, ringtone), *While the app is closed* (background delivery, battery) — instead of four blocks with a separate "Sound" one and the tone pickers scattered.

**The call that closed the app.** Three separate things were wrong, and they are all addressed:

1. **No foreground service.** The manifest had exactly one service, `BackgroundSyncService` with `foregroundServiceType="dataSync"`. A call holding the microphone is not a data sync: from Android 11 the "while in use" microphone grant can be withdrawn when the app leaves the screen, and Android 12+ may freeze or close a background process that is recording. That is a phone closing an app, not a crash — and it matches the report exactly ("no crash report appears"). New `CallService` runs with `foregroundServiceType="microphone|camera"` (plus the two `FOREGROUND_SERVICE_MICROPHONE/CAMERA` permissions), shows the ongoing-call notification with an **End** action that hangs up without opening the app, and is started and stopped by `ServiceLocator` following `callRepository.active` — so it cannot outlive the call.
2. **Native initialisation could kill the process.** `WebRtcFactory.ensure()` now checks the ABI actually has `libjingle_peerconnection_so.so` before calling into WebRTC, records a failed init in `CrashLog`, and `WebRtcEngine.create` is wrapped in `runCatching`, as are `dial()` and `answer()` (`safeCallLaunch`: close media, record, one calm sentence).
3. **Nothing recorded a death below Java.** New `core/diagnostics/ExitReasons` asks Android (`ApplicationExitInfo`, API 30+) why the process died last time — native crash, ANR, low memory, signal, with the time and the description — and hands it to `CrashLog` so the **existing** crash screen shows it on the next launch. If calls still die after this build, that screen will name the reason instead of saying nothing.

**And the "lagging":** the call screen now appears the instant the button is pressed (provisional `ActiveCall` with a blank id, hung up locally without a server call), instead of after the first WebRTC init of the session — which is seconds, and felt like a freeze. Audio also behaves like a phone now: `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE` (music stops, it does not play under the call) and `applyAudioRoute` chooses the **headset** when one is paired or plugged in (`setCommunicationDevice` on 12+, SCO on older) instead of always falling back to the earpiece.

**Pinned by:** `contract/SettingsShapeAndCallStabilityTest` (nine source-reading tests: no Language row, no Blocked row on the main page, Blocked inside Privacy and returning there, one Last-seen-and-online decision, exactly three notification blocks, the service declared with both types, the service following the call, `safeCallLaunch` on dial/answer, the ABI check, and `ExitReasons` being read at start-up).

**Not done, deliberately (next round):** the call screen itself is unchanged — no ringing/connecting polish, no group video (still `video = false` for groups, with the existing toast), no proximity screen-off for voice calls.
### Round seven of 2026-11-30: calling as a phone call — handover, busy, a thin line, and group video (1.0.82 / 90)

**This is 1.0.82 / build 90** — the release the owner tests. `app/` only: the worker needed no change, because `POST /calls/:id/signal` was always a generic passthrough (`calls.ts:131` — *"ICE candidates, renegotiation, etc."*) and does not validate `status`.

**1. Recovery instead of a hang-up.** A call that was live and lost its media path no longer ends after a timer expires: `onDisconnected`/`onFailed` (once `everConnected`) mark the call `reconnecting`, start `beginRecovery()` and only the 30 s grace ends it. `beginRecovery` sends an **ICE restart** — a fresh offer with new ICE credentials on the *same* peer connection (`WebRtcEngine.createRestartOffer`), spaced `0 / 2 / 4 / 8 / 15 s`, so the same audio and camera continue on a new path. Only the original offerer originates; the answerer sends `restart_request` through the same signal channel, so the two never renegotiate over each other. The callee answers a restart offer with `acceptRestartOffer` and relays it back as `sdp`.

**2. Handovers are seen as they happen.** `ConnectivityManager.registerDefaultNetworkCallback` in the repository: `onAvailable` triggers a restart before ICE has even decided it is disconnected; `onLost` clears the bandwidth reading. The screen is not touched on a mere handover — "Reconnecting…" belongs to ICE saying so, which it does a second later if the restart was needed.

**3. A thin line is managed, not ignored.** `NetworkCapabilities.linkUp/DownstreamBandwidthKbps` is read on every capabilities change; `linkLevel()` maps it to 0/1/2, `WebRtcEngine.applyVideoQuality` gives the camera a matching budget (1.4 Mbps full size → 400 kbps half → 120 kbps quarter), and the call screen says *"Weak connection — video is lighter"* once, under the timer, in `ActiveCall.weakNetwork`. A phone that reports no figures is treated as good rather than punished.

**4. Busy, like a telephone.** A second call while on a call (1:1 **or** group) is ended with `status: "busy"`, the caller's screen reads *"On another call"*, the history counts it as missed, and the person already talking gets one quiet line naming who tried. No second ringing screen on top of the call they are in.

**5. Audio and screen behaviour.** Audio focus is now `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE` (music stops, it does not play under the call). `applyAudioRoute` picks the **communication device**: loudspeaker when speaker is on, a paired/plugged headset when one exists (`setCommunicationDevice` on 12+, `startBluetoothSco` below), the earpiece only as a last resort. A voice call with the speaker off holds `PROXIMITY_SCREEN_OFF_WAKE_LOCK` (new `WAKE_LOCK` permission) so it blanks at the ear; a video call keeps the screen on; both release on exit.

**6. Group video is real.** `GroupCallSession` now owns **one** camera (`320×240@15`) shared by every peer connection — four peers cost four small encoders, not four 720p streams — attached before the offer is applied so no renegotiation is needed, with `flipCamera()` re-pointing the capturer. The repository surfaces `GroupCallUi.video`, `GroupCallUi.videos` (participant → track) and `groupLocalVideoTrack`; `GroupCallOverlay` draws a two-per-row tile grid with the participant's name, the avatar as the fallback before a frame arrives, our own mirrored camera in the corner, and a Camera button. The "Group video calls are coming" toast is gone; `ConversationScreen` starts a group video call as video.

**Pinned by** `contract/CallMaturityTest` (five source-reading tests over handover, busy, adaptive camera, screen behaviour, and group video) and the round-six `SettingsShapeAndCallStabilityTest`. Python release suite 73/73.

**Not done, deliberately:** group calls remain a peer-to-peer mesh, so they are sized for the small groups NChat has (about four people with video, more with voice); a bigger call needs a server-side mixer, which is a different piece of infrastructure rather than a setting. No call waiting (a second call while you are talking is told you are busy, which is what the request described).
### 1.0.83 — the foreground-service crash, and a phone that crashes inside WebRTC (2026-11-30)

**The owner's report, verbatim in effect.** TECNO KD7, Android 10: `RemoteServiceException: Context.startForegroundService() did not then call Service.startForeground(): com.nchat.app/.data.calls.CallService`. Samsung, Android 16: `ApplicationExitInfo` = **native crash**, detail `crash`, during a call.

**1. The foreground crash was self-inflicted, and is now structurally impossible.** 1.0.82 wrapped the *typed* `startForeground(id, notification, type)` in `runCatching` because Android can refuse the microphone/camera type. Refusal → swallowed → the mandatory call never happened → the system did exactly what it documents and killed the app. A guard around something mandatory is a delayed crash. The order is now inverted: `CallService.onCreate` claims the foreground immediately with **type 0** (needs no permission, cannot be refused for that reason), remembers that it did (`foregroundClaimed`), and stops itself if even that fails; `onStartCommand` then *upgrades* to `microphone` (plus `camera` for video) and falls back to type 0 on refusal. `CallService.start` refuses to request the service at all without `RECORD_AUDIO`, and `ServiceLocator` now makes **one** request per distinct call situation instead of one per state emission (mute/speaker/quality all republish `active`).

**2. A native death now changes the next call, instead of being a note in a log.** `CallSafeMode` (SharedPreferences) is switched on automatically when `ExitReasons` reports `REASON_CRASH_NATIVE` **and** `CallTrace` says a call was running. In that mode the shared `PeerConnectionFactory` is built with `SoftwareVideoEncoderFactory` — Samsung's hardware encoder aborting inside libwebrtc is the classic native crash — and the camera is **prepared but not capturing** until ICE is connected (`resumeDeferredCapture`), so a camera/EGL fault can only affect an established call, never the setup trying to establish one. Group sessions get `deferCapture` too. The switch is visible in **Settings ▸ About** as *"Call compatibility mode — On … Tap to reset."*, so it is a decision the owner can see and undo.

**3. The report now names the step.** `CallTrace` persists the last eight call steps (engine start with safe-mode flag, engine ready in N ms, offer created, call created on server, joining, media connected, camera capturing/deferred, service created/destroyed/type refused) with `commit()`, because a native crash erases everything held in memory. `ExitReasons` appends them: *"The call system was doing this, in order: …"*. The owner does not need `adb`.

**4. The release checks its own native libraries.** `.github/scripts/apk_native_alignment.py` reads the ELF program headers of every `lib/**/*.so` in the release APK and warns when a 64-bit library is not 16 KB page aligned — a documented native-crash source on Android 15/16 devices with 16 KB pages. Wired into `build-apk.yaml` after `release_contents.py`; informational (the WebRTC binaries are upstream), `--strict` available. Three Python tests pin the parser to real ELF headers.

**Pinned by** `contract/CallForegroundContractTest` (five source-reading tests: the claim before anything can fail, refusal as a downgrade, no service without the microphone, safe mode reaching the engine and the settings row, and the report naming steps). Python suite 76/76.

**Not done, deliberately (owner's decisions):** group calls stay a mesh; no SFU. The owner could not supply `adb logcat`, so the evidence is collected by the app itself instead — the next native report will name the step even without a cable.
### 1.0.84 — the same crash again, and the real reason (2026-11-30)

**The report that changed the diagnosis.** TECNO KD7, Android 10, 1.0.83: the *same*
`RemoteServiceException: startForegroundService() did not then call Service.startForeground()`. The
1.0.83 fix moved the claim into `onCreate` and made it unconditional — and it still fired, which
means the claim was not the problem. **The `startForegroundService()` call itself was.**

That exception exists only for services started with `startForegroundService()`. It has no analogue
for `startService()`. Every call in NChat is started or answered from a screen inside the app, so the
obligation was never actually needed — and on this vendor ROM it could not be met, twice.

**What changed.**
- `AppLifecycle` (new, `core/util`) tracks activity start/stop counts: `isVisible`.
- `CallService.start` uses **`startService()` while NChat is visible** — no five-second contract, so
  no way to break one — and `startForegroundService()` only for the hidden case (answering from a
  notification). The service still promotes itself in `onCreate`, so a visible start becomes a
  foreground call exactly as before.
- `claimForeground()` tries **three shapes** (manifest type · explicit none · microphone), records
  which was accepted into `CallTrace`, and **never stops the service**: `stopSelf()` before a claim
  is itself the exception, so 1.0.83's tidy-up was the crash, not the cure.
- A refused claim is **retried** in `onStartCommand`; `ServiceLocator` no longer stops the service in
  the same breath as starting it (400 ms hold, so a start cannot be left unfulfilled by a stop).
- `CrashLog` now appends `CallTrace` steps to **every** report, not only the exit-reason one — so the
  next report says which line was reached instead of just naming the exception.

**Why this is the fix rather than another guess.** The failing mechanism is now chosen away instead of
satisfied: with `startService()` there is no obligation to fulfil, and the platform has no code path
that can raise this exception for it. The fallback shapes and the retry cover the case where a
promotion itself is refused — which then costs the microphone type, not the process.

**Pinned by** `CallForegroundContractTest` (the claim before anything can fail, no stop-before-claim,
the visible path, all three shapes, `AppLifecycle` installed, steps in every report). Python 76/76.
### 1.0.85 — "This device can't make calls": a check that asked the wrong question (2026-12-01)

**The report.** 1.0.84 stopped closing, then refused to call: the toast *"This device can't make calls"*. The owner added the clue that made it obvious: **1.0.76–1.0.81 made calls fine.**

**The cause, in one line.** 1.0.82 added `nativeLibraryPresent()`: a check for `libjingle_peerconnection_so.so` inside `ApplicationInfo.nativeLibraryDir`. Since AGP 3.6 the default packaging keeps native libraries **packed inside the APK** (`extractNativeLibs="false"`, no split extraction), so `nativeLibraryDir` is empty on every real phone. The probe therefore answered *"no WebRTC"* on phones that had been calling for five releases, and `dial`/`answer`/group-call each showed that toast and stopped. Nothing else was wrong: the engine, the TURN path and the service were all fine.

**Why CI did not catch it.** The emulator jobs run instrumented tests, but no test ever asked the media engine to start — the suite covered the Keystore and the wire protocol. A green build said nothing about calling.

**The fix, deliberately small.**
- `nativeLibraryPresent()` now asks the only question that matters: **let the linker try**. `Class.forName("org.webrtc.PeerConnectionFactory", true, classLoader)` runs libwebrtc's static `System.loadLibrary`; success means usable, and a genuine failure is a catchable `UnsatisfiedLinkError`. A pre-extracted library (older packaging) still short-circuits, so nothing that used to work can stop working.
- **A video call that cannot build video becomes a voice call** with one quiet line — no dead end on a phone that can obviously talk.
- If even voice cannot start, the message stays honest **and** records the device, SDK and ABIs in the report, so the next one explains itself.
- **New instrumented test** `CallMediaEngineTest` (androidTest) starts the engine on a real Android runtime and asserts `ensure()` — it runs on both emulators, and it fails on exactly the build that shipped 1.0.84.

**Not touched:** ringing, tones, chat background, settings, notifications, the 1.0.84 foreground fix, group calls, safe mode.

**Pinned by** `CallForegroundContractTest.theMediaEngineIsProbedByLoadingItNotByLookingForAFile` (the probe loads, the old shape is gone, the fallback exists, the device test exists) plus the new on-device test. Python 76/76.
### 1.0.86 — remove the component, not another symptom (2026-12-01)

**What the reports say, read in order.**
| version | symptom | mechanism |
|---|---|---|
| 1.0.82 | app closed instantly on the call button | `startForegroundService` without a claim (claim was swallowed) |
| 1.0.83 | same | same |
| 1.0.84 | no close | — |
| 1.0.85 | "This device can't make calls" | probe looked for a file that is never extracted |
| 1.0.86 (now) | closes again, no toast | engine now starts, so the failure is after it |

**The decisive fact the owner gave me:** *1.0.76–1.0.81 called fine.* Those versions had **no foreground service at all**. Every version that added one died on this phone. The service was added in 1.0.82 for background survival on Android 11+, and it has cost three releases and two different platform exceptions — while the call path underneath was already working.

**What changed, and why it cannot regress the same way.**
- **`CallService` is deleted**, with its manifest entry and the two `FOREGROUND_SERVICE_*` permissions. The call path contains no `startForegroundService`, so the class of exception that killed 1.0.82/1.0.83 cannot be raised by a call.
- What the service actually provided is kept, in forms that own no platform contract: a **partial wake lock** for the duration of a live call (`holdCallWakeLock`/`releaseCallWakeLock`), and an **ongoing-call notification** with an End action posted directly through `NotificationManager` (`NcNotifications.showOngoingCall`).
- **Every media callback is guarded** (`WebRtcEngine.post`): the engine hands ICE/connection events to the repository on the main thread inside `runCatching`, so a throw in call-state handling is a recorded line instead of a looper crash.
- **The next report is one paste away:** `CrashReportScreen` now copies its text to the clipboard when shown.
- `AppLifecycle` went with the service (it existed only to choose between `startService` and `startForegroundService`).

**Honest status.** I still do not know which line killed 1.0.85 — the report was not in the message. What I have done is remove the one component with a record of killing this app on this phone, restore the mechanics the owner confirms worked, and make the evidence collection automatic (clipboard) so the next report is immediate. The engine is proven to start on Android by `CallMediaEngineTest` on both emulators.

**Pinned by** `contract/CallStartupSafetyTest` (no service, wake lock + notification instead, guarded callbacks, load-based probe, clipboard report) and the rewritten `SettingsShapeAndCallStabilityTest` call tests. Python 76/76.

### 1.0.87 — the order was the bug (2026-12-01)

**How the root cause was actually found.** The owner said, three times, that 1.0.76–1.0.81 called fine and it broke at 1.0.82. I had been reasoning about it instead of reading it. When I finally fetched the full history and diffed the call path `nchat-v1.0.81..HEAD`:

- `WebRtcEngine.kt` is **unchanged** in everything that builds media: same `PeerConnectionFactory` builder, same `EglBase.create()`, same hardware encoder factory, same audio device. So the engine was never the regression, and 1.0.85's probe "fix" (correct in itself) could not have been the whole story.
- `CallRepository.dial` **changed order**: 1.0.82 moved `_active.value = ActiveCall(...)` to *before* `WebRtcEngine.create(...)`, so the call overlay — a `SurfaceViewRenderer`, an EGL context read and a proximity `WakeLock` — composed while the native factories were still being built on a worker thread. 1.0.81 built the engine first and published the call second.
- 1.0.86 removed the foreground service and the app still ended, with **no Java report and an empty clipboard**. A Kotlin exception would have shown the crash screen (`CrashLog` handler is installed), so the process was ended by **native code or by the system** — exactly the shape of a compositor/EGL/camera fault, and exactly why the report was empty.

**What 1.0.87 changes.**
1. **1.0.81's order restored in `dial`**: engine on a worker → then publish the call, route audio, take focus. The overlay can no longer exist while native factories are being constructed.
2. **Android ≤ 10 starts conservative on the first call** (`CallSafeMode.enabled` returns true when `SDK_INT <= Q`, not only after a crash is detected): software video encoder, camera opened only after the line is live.
3. **A native death during a call now reports itself on Android 10** — `NChatApplication` turns `CallTrace` breadcrumbs into a crash report when the previous launch ended with a call running and no Java report. `ApplicationExitInfo` does not exist below API 30, which is why 1.0.86's report was empty on this phone.
4. **Actions storage** (`build-apk.yaml`): release artifact retention 3 days → 1, and no artifact upload on pull requests.
5. Kept from 1.0.86: no foreground service, wake lock, ongoing-call notification, guarded media callbacks, clipboard copy.

**Honest status.** The order regression is read from the diff, not guessed: it is the largest behavioural difference between the version that called and the version that closed. Whether the phone's EGL/compositor is what aborts cannot be proven from here — but if it is, this change removes it, and if it is not, the next launch now prints the step it died on (that is what 1.0.86 lacked).

### 1.0.88 — the report named the function; the fix is to stop calling it (2026-12-01)

**The evidence, at last.** The owner pasted the breadcrumbs from three deaths on the TECNO KD7 (Android 10):

```
13:11:06  dial: preparing Test 5 (video=true)
13:11:06  engine: start (video=true, safe=…        <- and nothing after it
```

Every one stops at `engine: start`, i.e. **inside `WebRtcFactory.ensure` / `WebRtcEngine` construction**, with no Java error anywhere. That rules out the 1.0.87 ordering hypothesis (the overlay is not involved at this point) and the foreground service (gone since 1.0.86). The process is ended by native code during media initialisation — and it happens for `video=false` as well as `video=true`.

**What that code was doing for a voice call.** `ensure()` unconditionally ran `EglBase.create()` and built `DefaultVideoEncoderFactory` + `DefaultVideoDecoderFactory` before creating the factory. An audio call needs none of the three: it needs the audio device and a peer connection. On this phone, building them is what ends the process.

**1.0.88**
- `ensure(context, softwareVideo, video)`: an **audio-only call initialises audio only** — no EGL, no camera, no codec factories. A video call gets them, as before.
- The factory is cached with its capability: audio-only serves later audio calls; a video call upgrades it once.
- Native steps are traced individually (`ensure: android globals`, `egl context`, `video codecs`, `building the factory`, `factory built`), so a failure names the exact call.
- **If a video call is what ends the app, that is remembered** (`CallSafeMode.disableVideo`) and video becomes a voice call with one quiet sentence — outgoing and incoming. A call that connects without a picture is a call; one that closes the app is not.

**Also noted from the reports:** all three traces say `safe=false`, so they predate 1.0.87's `SDK_INT <= Q` rule — 1.0.87's conservative path was never actually exercised on the phone. That is worth remembering before attributing anything to it.

### 1.0.89 — the trace narrowed to one line inside the library (2026-12-01)

**The report that settled it** (TECNO KD7, Android 10, version 1.0.88):

```
13:45:48  dial: preparing USA (video=false)
13:45:59  engine: start (video=false, safe=true)
13:46:00  ensure: android globals      <- and nothing after it
```

`ensure: android globals` is written immediately **before** `PeerConnectionFactory.initialize(...)`; the next step is written when it returns. So the process is ended *inside the library's own initialisation*, on a **voice** call, one second after start.

**Version archaeology, 75 → 88** (as the owner asked): `io.github.webrtc-sdk:android:150.7871.01`, `minSdk 24`, `abiFilters arm64-v8a/armeabi-v7a` and the packaging block are **identical** in every tag from 1.0.75 to 1.0.88. `ensure()`/`create()` are identical in 1.0.78 and 1.0.88. So the regression is not in our call code and not a dependency change — the same native binary is being loaded, and this phone ends the process inside it.

**1.0.89:** the library is pinned to **125.6422.07**, the generation that was current while Android 10 was, instead of the newest (150.x, current NDK toolchain, 16 KB alignment). Everything else is unchanged: audio-only initialisation for voice calls, per-step tracing, the video fallback, no foreground service, wake lock, notification, clipboard/breadcrumb reports. The trace also now records whether the library came from the APK or from disk.

**Open risk stated plainly:** if 150.x was not the cause, 125.x will not fix it either, and the next report will show it dying on the same line — but with the load source now recorded. The alternative lever (running the media library in its own process so an abort cannot close the app) is a much larger change and has not been attempted.

## Calls plan, stage 1 — measurement (2026-12-01)

Owner's decisions: stages **one at a time, merged only at the end**; background calls **reintroduced with no
setting**; group calls **need an SFU**; video **WhatsApp-style adaptive**; quality data **uploaded**.

**Stage 1 (this commit, unmerged).** A call is now measured while it runs and reported when it ends:

- `data/calls/CallQuality.kt` — `StatRow` (an Android-free row of a WebRTC snapshot), `CallQuality` (bitrates,
  loss, round trip, resolution, fps, codec, relay, bars, one-line summary) and `CallQualityReader`, a pure
  parser + delta calculator. Pure so it can be tested in the JVM job — see `calls/CallQualityReaderTest`.
- `WebRtcEngine.readStats` — one `getStats` snapshot on demand, converted to `StatRow`s. Nothing streams in
  the background; the call screen asks.
- `RemoteCallRepository.quality` — a `StateFlow` sampled every 2 s while the line is live, plus
  `stopQualityWatch()` which averages the samples and posts them to `/calls/quality` when the call ends.
  Reports only calls with at least two samples; the request runs on the app scope and its failure is a log line.
- `CallOverlay` — a three-bar chip with the one-line summary, tappable for loss/rtt/codec/fps. Colour never
  shouts: a poor line is short bars, not red text.
- Worker — `POST /calls/quality` (declared before the `/:id` routes, auth-required, participant-checked,
  every number clamped) and `migrations/0012_call_quality.sql`.

**Why it comes first:** every earlier "quality" decision in this project was made without a single number from
the line, which is exactly how four releases were spent guessing. Nothing in this stage changes call behaviour;
it only observes it.

## Calls plan, stage 2 — adaptive video and Opus tuning (2026-12-01, unmerged)

Owner's decisions unchanged: stages merged only at the end; video WhatsApp-style adaptive.

- `data/calls/VideoProfile.kt` — a four-rung ladder (180p/15 fps/200 kbps → 360p/24/450 → 540p/24/900 →
  720p/30/1400) expressed as an **encoder scale**, so changing rung costs no camera restart, and
  `CallQualityGovernor`, which walks it: **drop immediately, climb after three good samples** (6 s at the
  two-second sample rate). Unit-tested in `Calls/CallQualityGovernorTest`.
- `WebRtcEngine.applyVideoProfile` — sets `maxBitrateBps`, `scaleResolutionDownBy` and `maxFramerate` on the
  video sender in one step, and traces the rung. `applyVideoQuality(level)` remains as a thin adapter for the
  older reconnection path.
- `RemoteCallRepository` — the quality loop now feeds the governor, so the ladder is driven by measured loss,
  round trip and inbound bitrate rather than by a coarse network guess; `weakNetwork` follows the rung.
- `data/calls/OpusTuning.kt` — adds `useinbandfec=1;usedtx=1` to the Opus `fmtp` line of our own description
  before it is applied locally (FEC repairs a lost packet from the next one; DTX sends almost nothing during
  silence). Pure text, idempotent, and tested in `Calls/OpusTuningTest` — deliberately **no** change to native
  initialisation, which is the thing that closed this phone four times.

**Not done here, on purpose:** audio device module tuning (AEC/NS/AGC) and hardware echo cancellation. Both
touch the native init path; they belong in stage 3 with a device to test on, not in a text-only change.

## Calls plan, stage 3 — the call survives leaving the app (2026-12-01, unmerged)

Owner: reintroduce the foreground service **with no setting**, just make it work.

**`CallService` is back, under one rule: it is only requested once the line is live, and never through
`startForegroundService()`.** That rule is the whole design, because the two crashes on the owner's TECNO KD7
were `RemoteServiceException: startForegroundService() did not then call startForeground()` — an obligation
created at the moment of the tap and then broken.

- The single start site sits in `onConnected`, beside the wake lock: a call that never connects never has a
  service, so the failing state cannot be reached.
- `startService()` (no five-second promise). A refused background start is a caught exception and a trace line;
  the call continues, merely unprotected, and the plain notification still appears.
- `claimForeground()` tries manifest type → no type → microphone; a refusal is a trace line, never a `stopSelf()`.
  `onStartCommand` upgrades to `microphone|camera` (only permissions actually held) and returns `START_NOT_STICKY`
  so a killed process is not resurrected with a null intent for a call that is over.
- `closeMedia` stops the service before clearing the call, and `onDestroy` removes the notification.
- Manifest: the service plus `FOREGROUND_SERVICE_MICROPHONE`/`_CAMERA`, restored after 1.0.86 removed them.

**Contract tests now assert the invariant that actually matters** (replacing "there is no service"): no
`startForegroundService` anywhere, exactly one start site inside `onConnected`, claim before anything can fail,
refusal is traced not fatal, `START_NOT_STICKY`, and the notification released on destroy.

## Calls plan, stage 4 — the ceiling, and the road past it (2026-12-01, unmerged)

Owner chose **Cloudflare Realtime** for the SFU (8+ participants).

**The part that works today, with no new infrastructure.**
`data/calls/GroupCallPolicy`: eight participants maximum, video for at most **three**, chosen by
`sorted(participantIds).take(3)` so **every phone computes the same answer from the same roster** — no
negotiation, no disagreement, and if a sender leaves the next id takes the slot on the next roster update.
Audio is never rationed. The repository applies it at join (`canJoin`, `mayPublishVideo`) and says one quiet
sentence to somebody whose camera is being kept off; the worker refuses a ninth joiner with `409 {code:'full'}`,
and explicitly allows re-joining a call you are already in. Unit-tested in `Calls/GroupCallPolicyTest`.

**The part that needs the secrets.** `POST /group-calls/:id/sfu` creates a Cloudflare Realtime session
server-side (the app secret never reaches the phone) and answers `{provider:'cloudflare', appId, sessionId}`;
with no `CF_REALTIME_APP_ID`/`CF_REALTIME_APP_SECRET` it answers `{provider:'mesh', reason:'not configured'}`,
so group calls keep working exactly as they do now. The client asks for the answer above four participants and
traces which path the call took.

**Honest boundary:** the SFU *media* handshake (publish/subscribe over the session) is not written yet. It
cannot be written blind — the previous month is what happens when a native handshake is guessed at — so the
next step is: add the two worker secrets, run a three-person group call, and build the handshake against a
session that actually exists.

## SFU: the protocol, verified (2026-12-01)

Read from `cloudflare/cloudflare-docs` (`src/content/docs/realtime/sfu/`) via the GitHub API rather than from
memory — base `https://rtc.live.cloudflare.com/v1`, `Authorization: Bearer <app secret>`.

**Publish:** local `RTCPeerConnection`, `addTransceiver(track, {direction:'sendonly'})`, `createOffer`,
`setLocalDescription`, wait for candidates, note each transceiver's `mid` →
`POST /apps/{appId}/sessions/new` (no body) → `{sessionId, …}` →
`POST /sessions/{sessionId}/tracks/new` `{sessionDescription:{type:'offer',sdp}, tracks:[{location:'local', mid, trackName}]}`
→ apply the returned answer with `setRemoteDescription`. No `/renegotiate` for that answer.

**Subscribe:** second connection, `POST /sessions/new` → `POST /sessions/{sub}/tracks/new`
`{tracks:[{location:'remote', sessionId:<publisher>, trackName}]}` (no offer) → the response carries the SFU's
**offer** → `setRemoteDescription`, `createAnswer`, `setLocalDescription`, wait candidates →
`PUT /sessions/{sub}/renegotiate` `{sessionDescription:{type:'answer',sdp}}`.

Other operations: `PUT /tracks/update`, `PUT /tracks/close`, `GET /sessions/{id}`; `requiresImmediateRenegotiation`
must be turned around at once. Design choice: **two sessions per phone** (publisher sendonly + subscriber recvonly)
instead of one multi-directional session — one extra PeerConnection, and camera on/off never forces a renegotiation
of the whole call.

**Deployment reality:** the owner has no PC, so the worker now deploys itself — `.github/workflows/deploy-worker.yml`
runs `npm ci && npm run typecheck && wrangler deploy` on any push to `main` that touches `worker/**`, using the
`CLOUDFLARE_API_TOKEN`/`CLOUDFLARE_ACCOUNT_ID` repository secrets, and skips politely (a notice, not a red build)
until they exist. The publication directory was moved out of D1 into the call's Durable Object for the same reason:
there is no migration to apply by hand anywhere in stage 4.

## Stage 4b — proxy and directory (unmerged)

`POST /group-calls/:id/sfu/tracks|renegotiate|close` relay SDP to Cloudflare with the secret added server-side;
`POST …/sfu/publish` records `(call_id, user_id, session_id, tracks)` in `group_call_sfu` (migration 0013) and
broadcasts `group-call:published`; `GET …/sfu/publications` is the directory a subscriber reads. Every route
re-checks membership and that the call is live; bodies are capped at 256 KB.
Ceiling: `GroupCallPolicy.SFU_PARTICIPANTS = 15`, `MESH_PARTICIPANTS = 8`, gated by `SFU_MEDIA_READY = false`
(mirrored as `GROUP_CALL_CEILING` in the worker) — flip both when the phone's publish/subscribe loop is tested.

## Stage 4c — the phone speaks to the SFU (unmerged)

`data/calls/SfuGroupSession.kt`: two connections to one server — publish (`sendonly` transceiver, one offer,
`tracks/new`, apply the answer, announce) and receive (a second session, `tracks/new` with `{location:'remote',
sessionId, trackName}`, answer the SFU's offer, `PUT renegotiate`). Mids from the subscribe response map arriving
tracks to their owner by matching `sessionId` against the publications list, so `onTrack` can say *whose* audio
arrived. Negotiation is non-trickle (`GATHER_ONCE`, candidates inside the SDP) because there is no second channel
to trickle down; a 5 s gathering wait and 4 s SDP waits bound every step.

**Transport choice, in `joinGroupSession`:** at or below `MESH_PARTICIPANTS` nothing changes (mesh, video, all of
stage 2/3). Above it the repository asks `POST /sfu` once; a real session means the SFU path, `mesh` means the
call is genuinely full and the user is told so. SFU calls are **audio only** and say so once ("Voice only in a
call this size"): fifteen decoded cameras do not fit in a handset, and pretending otherwise is the kind of
promise this project already paid for.

Subscriptions are refreshed on a 3 s tick while the call is live (`SFU_REFRESH_MS`) — one small request, no new
event plumbing, and a missed `group-call:published` cannot leave somebody silent. Tear-down closes both sessions in
`leaveGroupCall` and on `group-call:ended`. `toggleGroupMic` mutes the SFU track as well as the mesh one.

Ceilings now follow the transport: worker `SFU_CEILING = 15` when both SFU secrets exist, `MESH_CEILING = 8`
otherwise; app `canJoin(n, viaSfu)` mirrors it.

## The owner's six decisions of 2026-12-03 (call tones, chat sounds, account lifecycle)

Asked and answered before any code was written:

1. **Call tones loop for as long as their state lasts** — all three, not just the ringback.
2. **Busy and offline are the server's word, not the phone's guess**: `POST /calls` now returns
   `reason: ringing | busy | offline`. `busy` = the callee already has a call in `ringing|answered`;
   `offline` = their personal `RealtimeRoom` holds no socket (`/online` on the Durable Object);
   anything else is `ringing`, even if the phone is asleep or on silent — that is a different thing.
3. **A friend who deletes their account keeps the chat**: read-only banner, composer disabled, no
   call/status/DP; it re-enables by itself if they ever return.
4. **Your own deletion keeps your messages for others**, shown only as a deleted account.
5. **Deleting your account wipes this phone** back to a fresh install.
6. **The sent whoosh plays when the server accepts the message**, never on the tap.

Built in this batch (not merged): `CallTonePlayer` (three tones, `res/raw` `ringingcall`,
`busyline`, `callingtone`, looked up **by name** so a missing file is silence plus a trace line and
never a compile failure), dial reasons in the repository with a 2.6 s tone before a busy/offline call
closes itself, tone stopped on answered / connected / finish / abort; chat sounds re-keyed to
`openedAt` + `CLOCK_GRACE_MS` (opening a chat is silent, paging history cannot masquerade as
arrivals) and the whoosh moved to the `Sending → Sent` transition; the two uploaded chat effects
replaced `chat_incoming`/`chat_sent`; the duplicate `deploy-worker.yml` removed.

**Still to do from the same message:** unregistered/deleted-friend state end to end (server flag,
banner, composer disabled, no call/status/DP), "not on NChat" for a username that does not exist,
"Delete account" in Settings replacing "Log out and erase" (the server endpoint already exists and
takes the password), and the same-account-keeps / different-account-wipes rule on login.

## Deleted and unregistered people (owner's decision 2026-12-03, server half — unmerged)

The old `POST /auth/delete-account` **hard-deleted the user row**, which cascaded away direct messages,
friendships and keys — so deleting *your* account erased *other people's* conversations with you. The
owner's decision is the opposite: your messages stay for others, shown as from a deleted account.

- **Tombstone, not erasure.** The row survives, scrubbed: `email` becomes `deleted+<id>@deleted.invalid`
  (unique and unusable), the password hash is replaced with one that verifies nothing, `full_name` is
  "Deleted account", and `username`, `avatar_url`, `bio` are cleared — the username is freed. Sessions,
  push subscriptions, crypto keys, one-time prekeys, group sender keys, statuses, group memberships,
  presence and media attachments are deleted; **messages and friendships are kept**.
- **Marker table** `deleted_accounts(user_id, deleted_at)` (migration 0014). The delete route creates it
  with `CREATE TABLE IF NOT EXISTS` before writing, so **the owner has nothing to run in the D1 console**;
  `isDeletedAccount`/`deletedAmong` in `worker/src/lib/deleted.ts` tolerate its absence anyway.
- **A deleted account cannot sign in**: `/auth/login` answers 403 "This account was deleted".
- **The flag is exposed** as `deleted: true` on `GET /users/:id` and on the friends list, and parsed by
  `UserDto.deleted` in the app.

**Still to do (app UI):** the conversation itself — banner ("This account was deleted"), composer closed,
call/status/DP suppressed, and the same treatment for a username that never existed ("not on NChat"),
plus re-checking on open so a chat recovers by itself if the account comes back.


---

## Addendum — verbatim PR #130 pre-restructure lines that differed from `f22a772e:agent.md` (2026-12-05)

*Exact lines 1–113 and 3869–3884 of the 3,884-line pre-restructure `agent.md` (`302806a9` / `ea1c6425`), fenced so historical `#` headings do not enter the document outline. Lines 114–3868 of that file equal lines 114–3868 of the primary verbatim block above.*

~~~~text
# agent.md — NChat permanent engineering memory

## 0. Direction — read this first (set by the owner on 2026-11-11)

This block outranks everything below it. Older text below may say that the Cloudflare backend is in `nchat-friends`, that the Worker is a “read-only reference”, that `nchat-friends` is “outside this work”, or that Phase 1 is “finished”. Where it does, this block is right and that text is history.

| Part | Where its code is | Do the app's users depend on it? |
|---|---|---|
| Android app | this repository, `app/` | Yes. **Released as 1.0.91 (99) on 2026-12-05** — `version.json` and `app/build.gradle` agree, release `nchat-v1.0.91` published 2026-12-05T06:04:59Z. This §0 block was refreshed to that version on 2026-12-05 (the 1.0.78 text it replaces is preserved in the chronological log). **No phone-test result for 1.0.90/1.0.91 is recorded in this file yet** — calling on the owner's TECNO KD7 (Android 10) remains the live risk area (the 1.0.82–1.0.89 entries and calls stages at the end of this file) |
| Cloudflare backend — Worker, D1 (database), R2 (files), Durable Object (live events) | this repository, `worker/`, since 2026-11-11 | Yes. It is the only backend the app talks to, and it runs on the owner's Cloudflare account |
| Rust backend | this repository, `server/` | **No.** It runs nowhere. It is a second implementation of the same API |

**Rules for every agent**

1. **Work only in this repository**, `cybereagle472/NChat-kotlin`. The owner has said so more than once. Do not propose work in `cybereagle472/nchat-friends`, do not send the owner there, and do not make anything depend on it. It holds the old web client and the old copy of the backend; the owner does not need it.
2. **“The backend” means `worker/`.** A change reaches the app's users only when it is in `worker/` *and* Cloudflare has deployed it. A change in `server/` reaches nobody.
3. **Put no effort into `server/` (Rust)** unless the owner asks for exactly that. On 2026-11-10 three turns of Phase 1 went into it and protected no user. Its tests are still worth reading: they describe, case by case, how `worker/` should answer.
4. **Say which part a piece of work touches, in plain words, before starting and when reporting.** The owner owns the product and is not a backend engineer. Say “the Cloudflare backend, the one your app uses”. Say first whether the work reaches users. Never call a phase finished unless it is finished in `worker/` and deployed.
5. **Phase 1 (critical security) in `worker/`: code deployed; owner's phone check reported; formal sign-off items remain.** PR #92 (partial: profile/group privacy, personal-room realtime, media sign-in) was merged 2026-11-22. The full remediation — per-file media authorization with trusted-reference provenance, status/DM/group/call authorization, credential and action rate limits, CORS removal, stored admin role, input and body-size bounds, safe media responses, write-time race guards, dependency refresh — was merged as PR #93 on 2026-11-23 (`b0cf659e615c2700542c8cea37bf5a825b9002be`); its `Workers Builds: nchat-friends` check succeeded at 03:16:31 UTC, so it is live. Migration 0006 was applied by the owner in the production D1 console, and live probes on 2026-11-23 found `/health` answering, `/auth/check-email` gone (the #93 marker), and media/search refusing without a token. The two accepted residuals — reaction-toggle idempotency and post-write notification races — were fixed the same day (entry “Phase 1 residuals fixed…”, 2026-11-23; PR #96). The owner reported on 2026-11-25, of the app PR #98 built, *“Everything worked as you said”* — sign-in, chat, photo, voice, video, call and backup/restore were the items asked to try; that is the owner's general report, not per-item evidence seen by an agent. **Before Phase 1 may be called finished:** the remaining environment checks in the 2026-11-23 entry (production `CF-Connecting-IP` limit behaviour, media-scan load, PBKDF2 compatibility against real historical hashes, large-upload behaviour on Android) and the Phase 2 account items (signup still discloses account existence via 409; no e-mail verification). Phase 2 (§33) is next after that sign-off. The owner replaced `JWT_SECRET` on 2026-11-11 (rules 6 and 9), confirmed Search (Find) passes on 2026-11-22, and confirmed only the Android app uses NChat (§33).
6. **A merge to `main` that changes a file under `worker/` is a deployment to every user.** Since the evening of 2026-11-11 Cloudflare builds the backend from this repository: the owner connected the Worker's build to `cybereagle472/NChat-kotlin` (branch `main`, root directory `worker`, deploy command `npx wrangler deploy`, watch path `worker/*`; §27, “Cloudflare connected to this repository”). Tell the owner so before merging anything that touches `worker/`. **And a merge that brings 20 commits or more deploys the backend whatever it changes** (learnt on 2026-11-25; the entry "PR #99 merged — and the backend was deployed again…" near the end of this file): Cloudflare does not look at the watch path for a push with 20 or more commits, with 3,000 or more changed files, or with none. Count before asking for a merge — `git rev-list --count origin/main..HEAD` — and the commits with which CI stores its failure logs count too. The result of a build is the check `Workers Builds: nchat-friends` on the commit. No agent has access to the Cloudflare account: an agent sees that check, never the build log. The first build from this repository succeeded: PR #91 merge commit `c2b3e7c`, check `Workers Builds: nchat-friends`, 2026-11-11 17:47:07 UTC (§27, §36). Verify the check after every deployment; a merge alone does not prove a later build succeeded. *Until that evening this rule said: deploying does not work; Cloudflare is connected to `nchat-friends`, and every build since 2026-11-03 05:09 UTC has failed.*
7. **Do not change these in `worker/wrangler.toml`** without the owner's explicit instruction: `name = "nchat-friends"` (the live Worker's name and with it its address — another name creates a second, empty backend), the D1 `database_name` and `database_id`, the R2 `bucket_name`, the Durable Object binding and its `[[migrations]]` tag, and `PUBLIC_API_URL`. **The same holds in the Cloudflare dashboard, and the owner has to be told in so many words:** on 2026-11-11 the owner renamed the Worker there to `nchat-kotlin`. The address changed with the name and the old address stopped answering, so the installed app had nothing to reach, until the name was set back (§27, “The rename of 2026-11-11”). The name is part of the address that is built into every installed app and stored in front of every media file. It says nothing about which repository the code is in.
8. **Run nothing against the live account** — no `wrangler deploy`, `wrangler d1 execute --remote`, `wrangler secret put`, `wrangler r2 …` — and never ask the owner for Cloudflare passwords or tokens. **The owner has no PC and no terminal: a phone and the Cloudflare dashboard, nothing else. Never hand the owner a `wrangler`, `npx` or any other terminal command, and never offer one as an option.** The owner can do two things: tap in the dashboard, and say "merge" (a merge to `main` is the deployment, rule 6). A change to the live database is applied by the owner in the dashboard's D1 console (D1 → `nchat-db` → Console): give the SQL itself in the chat, in code blocks, one statement per block, without comments, safe to run twice where SQL allows it (`IF NOT EXISTS`), then one check query and the result it must show. Say what it does, and whether it may be run before the deployment. *Until 2026-11-24 this rule ended "give the exact command and say what it does". Agents then gave `npx wrangler d1 execute …` for 0007, for 0008 and for 0009, although the owner had said on 2026-11-23 that there is no PC — it is recorded in the backup entries near the end of this file, where no agent reading the rules would look. The owner had to say it again each time.*
9. **The owner replaced `JWT_SECRET` on 2026-11-11.** The app subsequently asked for sign-in again, confirming the new secret is live according to the owner. Rotation signed existing users out; the backend has no password reset, so §27 describes the manual recovery for a user locked out. Never record the secret itself.

10. **Keep this block true.** When Cloudflare is connected to this repository, when a build succeeds, when Phase 1 lands in `worker/`, change the rules above in the same commit.

11. **The owner's security-design mandate (set 2026-11-23) — standing, for every agent.** The owner's instruction, quoted: *"Design the NChat app like it must survive all types of old/modern cyberthreats gracefully and professionally. It must be super protected as much as possible. Also it should work on latest Android versions too, without making problems in the future."* Treat it as a requirement on every piece of work, not an aspiration:
    - **Threat-driven by default:** every feature lands with its abuse cases considered (injection, broken authorization/IDOR, rate limits, secret handling, crypto misuse, replay, downgrade). Fail closed, validate at the boundary, least privilege, never trust client input.
    - **Never weaken the E2EE program** (Signal-protocol structure, P-256 primitives, private keys only on the device, the server never sees private key material or message content) for speed or convenience. Protocol math ships only with red→green tests.
    - **No security debt:** no known-vulnerable dependencies, no secrets in the repository, logs, or chat, no "temporary" auth bypasses, no untested crypto. Security debt counts as bugs under the owner's quality contract.
    - **Old and new Android, both:** keep `minSdk` (24) genuinely working — no API-33+-only cryptographic primitives without a tested fallback (this is exactly why P-256 was chosen over X25519, §15) — while keeping `targetSdk`/`compileSdk` current and adopting each new Android release's platform requirements promptly, so the app never becomes fragile or uninstallable on new OS versions and never accumulates deprecated-API debt.
    - **Future-proof the wire:** versioned envelope formats, algorithm agility (never hard-code a protocol so deeply it cannot be upgraded), additive-only database migrations, and a deprecation path for anything introduced.
    - **Verification bar for anything security-relevant:** red→green tests, full suite + typecheck, CI green, and an explicit security review of auth/crypto/input code before merge — the same standard used for the key-infrastructure batches of the E2EE program.

12. **Ask the owner in plain words, with an example of what each answer leads to** (the owner, 2026-11-24: *"I don't understand what you're asking… I'm confused ask me simply with examples"*). "Shall I merge pull request #98? The backend goes live" was not understood. "Do you want me to publish the new app now? Yes: in about ten minutes the new app is on the download link and you can install it on your two phones. No: nothing changes" was answered at once. The same holds for every explanation: say what the owner will see on the phone, in the words the screen uses. When the owner names a phase by a letter (A–R), it is a phase of `NChat_Master_Prompt.txt` §6, in the root of this repository. **And keep a reply short enough to act on** (the owner, 2026-11-27, about a reply with three topics, what the competitors do, links and three questions: *"Listen i didn't understand what you said what you want and what should i do"*): first what the owner has to do, as numbered steps; then what was done, in a few sentences with one example; at most one question. No comparison with other apps and no links unless the owner asks for them. The detail belongs in this file.

13. **The owner's standing decisions about the product — do not reopen them, and do not build against them** (each is the owner's word; the entry of that date has it).
    - **One phone per account stays** (2026-11-27: *"one acc per phone is also ok for privacy 🔏 keep it as well as it is"*). No linked devices, no multi-device.
    - **The battery question stays as it is** (2026-11-27: *"Keep the battery option as it is"*). The change planned for the version bump — asking from the home screen — is off.
    - **The version is raised when the owner says so, and only then** — `app/build.gradle` and `version.json` together; it is the moment every installed app is offered the new one, and a merge without it never shows in the built-in update ("You are on the latest version."). Every raise through **1.0.91 (99), released 2026-12-05**, was on the owner's word — including 1.0.78 (86) on 2026-11-27, said before PRs #100/#101 had been tested on a phone (*"these features untested by me I'll test them later"*). **The rule is unchanged: the next raise needs the owner's word again.**
    - **The QR code and the backup stay as they are; no backup that makes itself** (2026-11-25).

14. **The repository is private (since 2026-11-29) and current builds take updates from the owner's own backend, not from GitHub. Tell the owner so in so many words.** Builds with the Worker updater (the 1.0.79 plan, 2026-11-28) prefer `https://nchat-friends.usa66486.workers.dev/updates/version.json` and `/updates/download` (`worker/src/routes/updates.ts`, R2-backed; `app/.../UpdateEndpoints.kt`); the GitHub `raw.githubusercontent.com/.../version.json` and Releases URLs remain only as a legacy fallback. **Installs older than the Worker updater still ask GitHub alone: on a private repository GitHub answers “not found”, so those installs cannot check for updates (“Couldn't check for updates…”) and no repair can be sent to them through the app.** Do not rename the repository or the account, and do not change public/private visibility, without first checking what the updater addresses answer and telling the owner in plain words (the 2026-11-11 Worker rename, rule 7, is the model incident). What being private costs — GitHub Actions minutes — is in §0.1. The committed signing keystore (`.github/nchat-demo-keystore.b64`) predates the private switch; rotating/migrating it is still open (§0.2 item 6). Change this rule only in the commit that changes how updates are delivered.

15. **Strict $0.00 cost mandate — do not spend a penny right now (set by the owner on 2026-11-29).** The owner's instruction: *"cost because i don't wanna spend a penny right now."* Treat **$0/month out-of-pocket** as a hard engineering constraint across every design, architecture, backend, CI, and product decision until the owner explicitly approves a paid service:
    - **Design strictly inside our existing free-tier assets** (§0.1 below): Cloudflare Workers Free, D1 (`nchat-db`), R2 (`nchat-media`, `nchat-backups`), SQLite-backed Durable Objects (`RealtimeRoom`), Cloudflare Realtime TURN/SFU free allowance (1,000 GB/month shared egress), GitHub Actions free allowance, and direct APK distribution (no $25 Google Play fee, no Firebase/FCM, no Supabase, no paid email/SMS/push SaaS).
    - **Check cost & free-tier headroom before proposing any feature:** explicitly estimate D1 rows read/written, Worker 10 ms CPU ceiling, R2 storage/Class A/B ops, Durable Object duration (GB-s) & requests, TURN egress, and GitHub Actions minutes/artifact storage.
    - **Guard existing free-tier hot spots:** do not add polling loops, unnecessary D1 writes, orphaned R2 blobs, or heavy per-request CPU work on the Worker; `RealtimeRoom` now uses the **WebSocket Hibernation API** (`state.acceptWebSocket`, verified 2026-12-05) so idle sockets cost ~0 GB-s — do not regress to a held-open in-memory socket set; and keep CI inside the private-repo allowance (2,000 min/month + 500 MB artifacts, §0.1).
    - **Never introduce a paid dependency or surprise overage:** if an idea would exceed a free limit or require a credit card/paid tier, say so plainly upfront and present the `$0` alternative first.

16. **Mandatory pre-work & safe engineering protocol for every new AI agent (set by the owner on 2026-11-29).** Never jump straight into editing code blindly. Before modifying any file, every new AI agent MUST complete these six steps in order:
    1. **Analyze the goal and verify the live codebase first:** Read §0, §0.1, §0.2, the latest chronological entries at the end of `agent.md`, and `NChat_Master_Prompt.txt`. Then inspect the actual source files (`app/`, `worker/`, `worker/migrations/`, `.github/workflows/`, `version.json`, `app/build.gradle`) to verify real behavior — never trust stale comments or outdated earlier sections (§§1–36) without checking the code.
    2. **Audit available assets and $0 cost impact (Rule 15):** Check how the requested work fits our real Cloudflare stack (`nchat-friends` Worker, `nchat-db` D1, `nchat-media` / `nchat-backups` R2, `RealtimeRoom` DO, Realtime TURN), GitHub Actions limits, Android API 24–34 constraints, and public/private repo rules. Flag any limit or cost risk immediately.
    3. **Fact-check competitors (never guess from stale memory):** When designing, prioritizing, or comparing features, security, UX, or architecture, verify what the six target competitors (**WhatsApp, Signal, Telegram, Messenger, Discord, WeChat**) actually do *currently* via live fact-checking (not assumptions), and compare honestly against NChat's goals, security mandate (Rule 11), standing decisions (Rule 13), and `$0` budget (Rule 15).
    4. **Explain clearly to the owner and ask questions to clear all doubts BEFORE editing:** Summarize findings, options, tradeoffs, cost impact (`$0`), and what the user will see on the phone in plain, non-jargon words (Rule 12). Explicitly ask clarifying questions to resolve every ambiguity, product choice, or risk before writing code. Wait for the owner's answers whenever a product decision, UX choice, breaking change, deployment, or version raise is involved.
    5. **Engineer reliably, professionally, and cleanly — never blindly:** Once aligned with the owner, plan the exact file boundaries, architecture alignment, wire/DB compatibility (additive migrations only), and security threat model (Rule 11). Follow red → green test discipline, verify typecheck + unit + Worker + Android emulator checks, and keep code well-structured and aligned with existing conventions.
    6. **Never break anything that already exists and works:** Protect all live user data, installed apps (including the in-app updater and backward compatibility with older app versions), `wrangler.toml` production bindings (Rule 7), live D1 tables, published release APKs (do not casually overwrite a live release asset on `main` for doc-only changes — use `[skip ci]` on doc-only merges), and existing passing tests. Always report clearly what changed, whether it reaches users, what was verified on CI, and what still needs verification on real phones.

### 0.1 Current project snapshot, available assets & zero-cost budget (verified 2026-11-29)

*This snapshot is verified directly from the source code at `cbaf500` (`nchat-v1.0.78`), GitHub/CI metadata, and official Cloudflare/GitHub 2026 pricing documentation. It supersedes the older 2026-11-09/11 snapshot tables in §§1–26.* **Refreshed 2026-12-05 against `beb77d0` (1.0.91):** the version, migration, test-count, hibernation and updater rows below were re-verified that day; the free-tier limit figures are unchanged from the 2026-11-29 fact-check.

**Live release & build state (2026-11-29)**

| Surface | Current state | Verified evidence |
|---|---|---|
| **Android app (`app/`)** | `versionName "1.0.91"`, `versionCode 99`, release `nchat-v1.0.91` published 2026-12-05 — status custom-audience privacy, status flow/viewer, archived-chats entry, and the 1.0.90 call improvements (`version.json` release notes); `minSdk 24` / `targetSdk 34`, arm64/armv7 | `app/build.gradle`, `version.json`, `gh release view nchat-v1.0.91`; checks on `beb77d0`: `build`, `Typecheck and test`, `Emulator, API 34` and `Workers Builds: nchat-friends` all success. No phone-test result for 1.0.90/1.0.91 is recorded in this file yet |
| **Cloudflare Worker (`worker/`)** | Live on `nchat-friends.usa66486.workers.dev`; Hono `^4.13.20`; D1 migrations `0001`–`0012`, `0014`, `0015` — **0013 is burned**: the number was allocated in notes to an SFU table that was never built (the publications directory lives in the Durable Object; see the stage-4 entries at the end of this file), so do not reuse it; cron `*/5 * * * *` (status sweep) + `17 3 * * *` (nightly encrypted D1→R2 backup) | `worker/wrangler.toml`, `worker/package.json`, `worker/migrations/` (direct listing, 2026-12-05); **~280** Vitest `it/test` cases across **31** files in `worker/test/` (direct count, 2026-12-05) |
| **Android automated tests** | **616** JVM `@Test`s (`app/src/test`, 72 files) + **4** instrumented `@Test`s (`app/src/androidTest`, 2 files) + shared network suite on emulators | Direct source count 2026-12-05 (`grep -r @Test app/src/test app/src/androidTest`) |
| **Physical phone QA status** | Owner tested through PR #98 (*"everything worked"*, 2026-11-25) and reported the calling faults on the TECNO KD7 across 1.0.82–1.0.89 (entries at the end of this file). **No phone-test result for 1.0.90/1.0.91 is recorded in this file as of 2026-12-05** — that report is still the owner's to give | Chronological log: the 2026-11-25 entry; the 1.0.82–1.0.89 entries (2026-11-30/12-01) |
| **Legacy Rust backend (`server/`)** | Unused, deployed nowhere, drifted at migration `0005` (lacks `0006`–`0009`, E2EE routes, backups) | Rule 3: do not invest effort unless owner explicitly asks |

**Available infrastructure assets & strict `$0.00/month` free-tier limits (fact-checked 2026-11-29)**

| Asset | Exact binding / location | Free-tier limit (`$0/month`) | Engineering watch-outs & zero-cost risks |
|---|---|---|---|
| **Cloudflare Workers** | `nchat-friends` (`worker/src/index.ts`) | **100,000 req/day**; **10 ms CPU time / request**; 128 MB RAM; 50 subrequests/req; $0 egress | **10 ms CPU ceiling** is why `password.ts` is capped at 100k PBKDF2 rounds. Keep heavy crypto, media transcoding, and search indexing on-device (Android), never on the Worker. |
| **Cloudflare D1 (SQLite)** | `DB` → `nchat-db` (`6dc0888d-…`) | **5M rows read/day**; **100,000 rows written/day**; **5 GB storage** | **100k writes/day** is usually the first database bottleneck. Avoid chatty DB writes for ephemeral state (typing/recording stay DO-only; keep presence heartbeats disciplined; add missing indexes before tables grow). |
| **Cloudflare R2 (Object Storage)** | `MEDIA` (`nchat-media`) + `BACKUPS` (`nchat-backups`) | **10 GB storage/month** (shared across buckets); **1M Class A ops/mo** (writes/lists); **10M Class B ops/mo** (reads); **$0 egress** | **Storage creep risk:** expired 24h statuses and deleted messages currently leave R2 blobs behind (`media.ts` also lacks R2 rollback on unsealed D1 failure). Clean up orphaned/expired R2 objects to stay well under 10 GB. Good `$0` host for future self-hosted APK updates (zero egress!). |
| **Cloudflare Durable Objects** | `REALTIME` → `RealtimeRoom` (`new_sqlite_classes`) | **100,000 req/day**; **13,000 GB-s duration/day**; SQLite storage: 5M reads/day, 100k writes/day, 5 GB total | **Done (verified 2026-12-05):** `RealtimeRoom` uses the **WebSocket Hibernation API** (`state.acceptWebSocket` / `getWebSockets`, `worker/src/durable-objects/RealtimeRoom.ts`), so idle connections are held at the edge at ~0 GB-s instead of keeping the DO awake. Do not regress to a held-open in-memory socket set — at 128 MB per DO that burns ~460.8 GB-s/hour, and ~28 concurrent connected user-hours/day would hit the 13k GB-s free limit |
| **Cloudflare Realtime (TURN / SFU)** | Optional secrets `CF_TURN_KEY_ID`, `CF_TURN_KEY_API_TOKEN` (`/calls/turn-credentials`); SFU secrets `CF_REALTIME_APP_ID`, `CF_REALTIME_APP_SECRET` (`POST /group-calls/:id/sfu`) | **1,000 GB (1 TB)/month free egress** shared across TURN + SFU (`stun.cloudflare.com` free & unlimited; ingress free; $0.05/GB above 1 TB) | Prefer direct P2P via STUN whenever NAT allows so TURN egress stays well below 1 TB/mo. The group-call SFU path is built (`SfuGroupSession.kt`; stage-4 entries at the end of this file) and switches on only when both SFU secrets exist, mesh otherwise; whether those secrets are set in production cannot be known from the repo. TURN↔SFU traffic is not double-charged |
| **GitHub Actions CI** | `.github/workflows/` (`build-apk`, `android-device-tests`, `worker`, `backend`) | **Public repo:** unlimited free Linux minutes. **Private repo:** **2,000 min/month** + **500 MB** artifact storage ($0.006/min overage) | The repo **is private since 2026-11-29** (~21.5 min/commit, ~15 MB APK artifacts × 30 days). `paths:` filters gate the workflows; see the notes under this table for what a 2-core runner changed. |
| **Android distribution** | Direct APK via the Worker's own updater: `/updates/version.json` + `/updates/download` from R2 (`worker/src/routes/updates.ts`); GitHub `version.json` + Releases kept only as a legacy fallback | **$0** (no $25 Google Play Console fee, no Firebase/FCM) | **Live (verified 2026-12-05):** `UpdateEndpoints.kt` prefers the Worker/R2 addresses, so current builds keep updating with the repo private. Installs from before the Worker updater still ask GitHub alone and get “not found” while the repo is private (Rule 14). R2's $0 egress is what keeps this at $0 |
| **Excluded / Retired** | Supabase, Firebase/FCM, paid SMS/email APIs, `server/` (Rust) | Not used / `$0` spent | Do not introduce Supabase or paid SaaS without explicit owner approval. |

**CI on a private repository (learned the hard way, 2026-11-29).** The repo is now private, and a private repository gets a **2-core / 8 GB** Linux runner where a public one gets 4 cores. What that changed, and what not to redo:

- **`android-device-tests` API 34 must use `target: default`, not `google_apis`.** With the Google-APIs image the emulator never started on the 2-core runner: three separate runs each waited out the boot limit and reported `Timeout waiting for emulator to boot`, `0 tests`. The plain Android image boots in about a minute and runs the same **324** tests. Nothing in the app calls Play services, so the coverage is the same.
- **Do not raise `emulator-boot-timeout` to buy time.** `test_on_emulator.py::test_the_workflow_leaves_time_to_report` enforces the arithmetic — `on_emulator.sh`'s longest possible run + the boot limit + 5 minutes has to fit inside the step's 50-minute limit (and build + emulator + 10 minutes inside the job's 80). Raising the boot limit to 1200 s failed that test and turned `main`'s `build` red at `Test release verification`, even though the fix had already worked.
- **A failed emulator job leaves no log but what it commits.** The step `Say what this machine has` emits a run notice with cores, RAM, free disk and whether `/dev/kvm` is readable — that notice is what showed the runner is 2-core while KVM itself was fine.
- **`build-apk` does not run for every merge.** Its `paths:` filter covers `app/**`, the Gradle files, `version.json`, its own workflow and `.github/scripts/**`; a merge that only touches another workflow publishes no release. Re-publishing the same version is idempotent (R2 and the GitHub release asset are overwritten), so `gh workflow run build-apk.yaml --ref main` is the way to prove `main` green.
- **`git push` can be refused with "the tip of your current branch is behind" purely because the clone is shallow.** `git fetch --deepen=60 origin <branch> main` restores the ancestry and the push goes through; no history rewrite needed.

### 0.2 Verified source-code audit: what's done, live bugs/drift, remaining roadmap & late-2026 competitor benchmark (verified 2026-11-29; statuses re-verified 2026-12-05)

*Note on §§1–36 below: earlier sections reflect the 2026-11-09/11 Phase 0/1 baseline (e.g., claiming v1.0.74, "No E2EE", or Worker Phase 1 not started). Keep them intact for audit history, and always treat §0, §0.1, §0.2, and the chronological log (lines 1878+) as authoritative.*

**1. Verified implemented in code (`v1.0.78` / `cbaf500`, refreshed at `v1.0.91` / `beb77d0` on 2026-12-05)**
- **E2EE stack (~5,663 LOC in `app/.../network/E2ee*.kt`, `LocalSeal.kt`, `SealedMedia.kt`, `SecurityCode.kt`, plus `worker/src/routes/keys.ts` & migrations `0008`–`0009`):** 1:1 P-256 X3DH + Double Ratchet + AES-256-GCM + HKDF-SHA256; atomic OTK popping (`DELETE ... RETURNING`); weekly SPK rotation (`POST /keys/signed-prekey`); group Sender Keys with ECDSA P-256 signatures & member-removal rekeying; chunked streaming AES-GCM encrypted media (`sealed_for_user`/`sealed_for_group`); 60-digit safety numbers + ZXing QR verification; Android Keystore-backed `LocalSeal` for caches/outbox/drafts; `android:allowBackup="false"`; passphrase-encrypted local `.nchat` backup export/import (`E2eeBackup.kt`, PBKDF2 600k + chunked AES-GCM); two-mode Log Out (Keep vs. Erase) + collapsed locked-messages notice.
- **Messaging, calls, status & ops:** Text, compressed photos (`MediaPreparer`), Media3 hardware-transcoded videos (`VideoCompressor`), voice notes with waveforms/speed/HTTP-206 seeking, documents (49 MB), location sharing; replies, private group replies, forwarding, 15-min E2EE edits, delete-for-me/everyone, idempotent CAS reactions, in-chat search, chat media sheet, typing/recording indicators; local pin/star/archive/drafts/wallpapers & server group mute; `MessagingStyle` inline-reply notifications + `BackgroundSyncService` foreground WebSocket; 1:1 & mesh group WebRTC calls with Cloudflare TURN minting; 24h text/photo/video statuses (plaintext) with view tracking & muting; trusted media provenance (`0006`); nightly RSA-4096 + AES-GCM D1→R2 backups (`backup.ts`); in-app `SyncCheck` & signer-verified `AutoUpdater`. Since that snapshot, dark mode + Appearance pane, status custom audience (migration 0015), true delivered receipts (0010), the secret-gated SFU group-call path, deleted-account tombstones (0014) and the Worker/R2 updater have landed (log entries at the end of this file); the item statuses below were re-checked against code on 2026-12-05.

**2. Live bugs & code-vs-docs drift found by direct code inspection (2026-11-29)**
1. **FIXED (re-verified 2026-12-05):** the worker emits `"group-call:participant-left"` and Android now matches `left` as well as `leave` (`CallRepository.kt:2164`); `NChatApi.declineGroupCall` now has a caller, `dismissGroupInvite` (`CallRepository.kt:1552`).
2. **FIXED by server redesign (re-verified 2026-12-05):** `/friends/block` is now a WhatsApp-style pause — it inserts into `blocked_users` and does **not** delete the `friendships` row, and unblock removes the block row (`worker/src/routes/friends.ts:288-310`), so the *“unblocked — your chat is back”* toast (`SettingsScreen.kt:183`, `ProfileViewScreen.kt:198`) is accurate again. The contradiction recorded on 2026-11-29 described the older delete-the-friendship behaviour.
3. **FIXED (re-verified 2026-12-05):** Settings now exposes both missing controls — About (`SettingsPanes.kt:375`; `SettingsScreen.kt:134`) and Status (`SettingsScreen.kt:135`) — and both sync to the worker (`PreferencesRepository.kt:334-335`). All six worker privacy controls are wired in the app.
4. **MOSTLY FIXED (re-verified 2026-12-05):** Appearance is a real pane (System/Light/Dark + dark glass styles; dark schemes in `NcColor.kt`) and the Language row is gone. Help remains a stub: it shows a *“Help & FAQ coming soon”* toast (`SettingsScreen.kt:302`) instead of doing nothing, but there is still no help content.
5. **STILL OPEN (re-verified 2026-12-05):** `worker/package.json` `db:migrate:*` scripts still run only `0001`–`0002` while migrations now reach `0015` (with `0013` burned, §0.1); `0001_init.sql` still creates the unused `notifications` / `push_subscriptions` tables and the write-only `notification_settings`. Migrations reach production only through the owner's D1 console (Rule 8) — either fix the scripts to cover every file or delete them and say the console is the only way.
6. **MIXED (re-verified 2026-12-05):** true server-side `delivered_at` ticks **FIXED** — the worker stamps `delivered_at` on receipt (migration `0010`, `worker/src/routes/messages.ts:663-697`, degrading cleanly if the migration is unapplied) and the app derives `DeliveryState.Delivered` from it (`Models.kt:89-92`). Unsealed-upload R2 rollback **STILL OPEN** — `media.ts` still writes the R2 object before the D1 insert with no delete on failure. Signing key **STILL OPEN** — builds still use the committed `.github/nchat-demo-keystore.b64` (`build-apk.yaml:45`); the repo being private since 2026-11-29 lowers exposure but rotates nothing. `GET /users` **STILL OPEN in part** — it still returns the 100 newest profiles to any signed-in user (`users.ts:218-232`), though e-mail is now stripped from non-self profiles (`profilePublic`, `users.ts:33-36`). `worker/LICENSE` **FIXED** — it is now a Proprietary / All Rights Reserved licence, not MIT.

**3. Prioritized remaining work (respecting Rule 13 standing decisions & Rule 15 `$0` budget)**
- **P0 (statuses re-verified 2026-12-05):** DONE — (a) group-call `"participant-left"` bug + `declineGroupCall` wiring; (b) Block/Unblock behaviour vs UI copy (server pause redesign); (e) updater manifest/APK moved to Worker+R2 and the repo made private (signing-key migration still open, item 6); (f) privacy controls wired and dead Settings rows resolved (Help stub remains). STILL OPEN — (c) R2 rollback on unsealed upload failure + `db:migrate:*` scripts (item 5); (d) a phone-test report recorded for each release (none yet for 1.0.90/1.0.91); signing-key rotation (item 6).
- **P1 (Core reliability, cost protection, auth & safety):** (a) DONE: `RealtimeRoom` DO migrated to the **WebSocket Hibernation API** (verified 2026-12-05, §0.1); missed-event cursor still open; (b) R2 cleanup for expired statuses & deleted-for-everyone media (protect 10 GB R2 free tier); (c) Account lifecycle: password change/reset (carefully designed at `$0` cost), email verification, 2FA/passkeys, session list/revoke, self-service account deletion, generic signup error; (d) DONE: true server-side `delivered_at` receipts (migration 0010, §0.2 item 6); (e) Android `CallStyle` / full-screen incoming call UX; (f) Abuse reporting, admin moderation/suspension, group-add privacy, tighten `GET /users` enumeration; (g) DONE in code: dark mode (`NChatTheme.kt` dark schemes + Appearance pane); decide whether 24h Status should be E2EE.
- **P2 (Product parity & scale):** Disappearing messages, view-once media, polls, link previews, GIFs/stickers, group invite links, SFU group calls built and secret-gated (Cloudflare Realtime SFU within 1 TB free egress; a phone-tested SFU group call is still to be reported) + frame-level E2EE (SFrame/MLS), formal external security/crypto review.

[... lines 114–3868: identical to lines 114–3868 of the primary f22a772e:agent.md block above ...]


### §0 refreshed to match 1.0.91 and the private repository (2026-12-05)

**Does this reach users? No.** Documentation only: this entry and the §0/§0.1/§0.2 edits above it. No app code, no `worker/` code, no migration, no version raise, no deployment. Merging this branch does not deploy the backend (one commit, `agent.md` only — far under the 20-commit rule in §0 rule 6).

**Why:** the 2026-11-29 audit (§0.2) had become the top block's "current" truth while 1.0.79–1.0.91 shipped underneath it, and Rule 10 ("keep this block true") had lapsed: §0 still said 1.0.78, Rule 14 still said the repository must stay public, Rule 15 still described Hibernation as future work, and Rule 5 still listed the owner's phone check as outstanding after the owner reported everything worked on 2026-11-25.

**What changed:** the §0 table; Rules 5, 13 (version bullet), 14 (rewritten for the private repository + Worker/R2 updater, including the pre-Worker-updater installs that still ask GitHub alone) and 15 (hibernation bullet); §0.1 rows for app version (1.0.91/99, released 2026-12-05), worker migrations (0013 recorded as burned), test counts (616 JVM + 4 instrumented Android `@Test`s; ~280 worker cases in 31 files), phone-QA status, Durable Object hibernation, TURN/SFU gating and distribution; §0.2 items 1–6 and the P0/P1/P2 lists re-tagged FIXED / MOSTLY FIXED / MIXED / STILL OPEN with file:line evidence.

**Still open after this refresh:** R2 rollback on unsealed upload; `db:migrate:*` scripts (0001–0002 only); signing-keystore rotation; the `GET /users` 100-profile listing; the Help stub; a recorded phone test for 1.0.90/1.0.91; the Phase 1 formal sign-off environment checks; and the file split proposed in chat on 2026-12-05 (a short living `agent.md` plus an archive) — not done here, as its own piece of work needing the owner's go-ahead.

**Verified:** every FIXED claim by direct source inspection at `beb77d0` on 2026-12-05; release `nchat-v1.0.91` and its publish time (2026-12-05T06:04:59Z) via `gh release view`; repository visibility via `gh repo view` (`isPrivate: true`); checks on `beb77d0` (`Workers Builds: nchat-friends`, `build`, `Typecheck and test`, `Emulator, API 34`) all success. Nothing was run against the live Cloudflare account, and Supabase was not touched (retired, §0.1).

### AGENTS.md pointer added (2026-12-05)

**Does this reach users? No.** A root `AGENTS.md` was added on the same branch as the §0 refresh above. Many agent tools look for the standard uppercase `AGENTS.md` name first and do not discover this file's lowercase `agent.md` name, so agents were reading the old sections — or nothing — instead of §0. `AGENTS.md` contains no rules of its own: it points to §0/§0.1/§0.2 and to the latest entries at the end of this file, and says not to read all ~3,900 lines by default. This file was **not** renamed: its name is referenced throughout the log, and `agent.md` remains the single source of truth (§35 rule 5 unchanged).
~~~~
