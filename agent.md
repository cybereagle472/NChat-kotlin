# agent.md — NChat permanent engineering memory

**Restructured 2026-12-05 into one flow: what was before → when → why → how it was fixed → where it stands now, from the start to today.** The previous version (3,884 lines, append-only) is preserved verbatim in this repository at `docs/agent-history-archive.md` (and in git history, `beb77d0:agent.md`, reached `main` at merge `302806a`) — nothing was deleted blindly; every incident, decision and rule below traces to it, and anything condensed can be read there word-for-word. This file supersedes the nine project-owned Markdown files consolidated on 2026-11-09 and remains the only project memory file (ADR-014).

**How to read this file (tiered — do not read it all by default):**

1. **Origin + one-page orientation** (immediately below), then **§0 Direction** — the owner's standing rules. §0 outranks everything else here. Always read both first.
2. **§1 Where things stand today** and **§2 What is still open** — the current snapshot. Read with §0.
3. **Part II — The story** — the chronological flow from the inherited project to today. Read the chapter(s) relevant to your task.
4. **Part III — How it works now** and **Part IV — Decisions** — reference. Consult when touching that area; verify against live code before trusting detail.

**Status vocabulary (exactly one primary status per feature):** `NOT_STARTED`, `DISCOVERED`, `IN_PROGRESS`, `PARTIALLY_IMPLEMENTED`, `IMPLEMENTED_UNVERIFIED`, `TESTING`, `BLOCKED`, `COMPLETED`, `DEPRECATED`. `COMPLETED` is used only with explicit test or CI evidence — never merely because a screen, route or table exists.

**Repository:** `cybereagle472/NChat-kotlin` (private since 2026-11-29). **App package:** `com.nchat.app`. **Verified by:** Arena.ai Agent Mode, re-checked against source at `beb77d0` / app 1.0.91 on 2026-12-05.

---
## How this file began — the Master Prompt origin (read this first, 30 seconds)

The chain of custody for everything in this repository is:

**Owner's NChat Master Prompt → first agent's audit → this file → every agent since.**

1. **The owner supplied the founding directive**: `NChat_Master_Prompt.txt` in the repo root (1,833 lines). It assigns the agent the whole engineering team at once — principal architect, full-stack/Android/backend/database/security/realtime/UI/QA engineers, project manager and documentation manager (§1) — under non-negotiable rules: preserve the existing project and its identity, never fake functionality, evidence before implementation, no destructive shortcuts, no fabricated completion (§2). Its first task order (§3) is: *discover and map the entire project before changing anything.*
2. **The first agent obeyed it literally (Phase 0, 2026-11-09).** It audited both repositories, mapped architecture/features/security, and then — exactly as the Prompt's §4 instructed ("CREATE THE PERMANENT PROJECT MEMORY FILE", with a prescribed 36-section contents list) — created this `agent.md`, consolidating nine existing Markdown files into one. That is why the old file's sections were numbered §§1–36: they are the Prompt's list, item for item.
3. **Every agent since has maintained this one file** as the living memory: findings, fixes, incidents and owner decisions were appended in date order until 2026-12-05, when it was restructured into the flow you are reading (verbatim previous version: `docs/agent-history-archive.md`).
4. **Authority order when sources disagree:** live code today → §0 below (owner's later decisions) → this file's story/reference → the Master Prompt (founding vision). The Prompt's phase letters A–R (§6 of the Prompt) are still how the owner names roadmap phases (§0 Rule 12), but the owner has repeatedly re-ordered actual work since — E2EE jumped the queue, for example (Chapter 5). Later owner words in §0 and Part II override the Prompt's original order.

## The whole project in one page — instant orientation for a new agent

| Question | Answer today (2026-12-05) |
|---|---|
| What is NChat? | A private messenger: native Android app (`com.nchat.app`, Kotlin/Jetpack Compose) with default end-to-end encryption, distributed by direct APK download + in-app updater. No Play Store, no FCM, no paid services. |
| Which backend do users depend on? | **Only `worker/`** — the Cloudflare Worker (`nchat-friends.usa66486.workers.dev`) with D1 (`nchat-db`), R2 (`nchat-media`, `nchat-backups`) and the `RealtimeRoom` Durable Object. A merge to `main` touching `worker/` deploys it to every user (§0 Rule 6). |
| What is `server/` (Rust)? | A second implementation deployed **nowhere**. Do not work on it unless the owner asks for exactly that; its tests are the written specification for how `worker/` should answer (§0 Rule 3). |
| Who is the owner and how do they work? | Product owner, **phone only — no PC, no terminal**. They act in the Cloudflare/GitHub phone UIs and by saying “merge”. Never hand them terminal commands; explain in plain words with examples (§0 Rules 8, 12). |
| What is current? | App **1.0.91 (99)**, released 2026-12-05. Repo **private**; updates come from the Worker's own `/updates/*` (R2), GitHub is legacy fallback. D1 migrations to **0015** (0013 burned). E2EE default since 1.0.78. Live risk: calling on Android 10 (TECNO KD7) and no phone report yet for 1.0.90/1.0.91. Full snapshot: §1. |
| What is the budget? | **$0/month hard ceiling** (§0 Rule 15): Cloudflare free tiers + GitHub Actions private allowance only. Estimate cost/headroom before proposing anything. |

**Your first five actions as a new agent:** (1) read §0 below; (2) read §1–§2; (3) read the Part II story chapter for your task; (4) verify everything against live code; (5) ask the owner plainly before any product, deployment or version decision (§0 Rule 16).

**Traps that have already burned agents — do not repeat them:** fixing `server/` instead of `worker/` (Chapter 2); merging `worker/` without warning that it deploys to everyone — including the ≥20-commit surprise (Chapter 6); changing the Worker name or `wrangler.toml` bindings, which *are* the app's address (Chapter 3); giving the phone-only owner terminal commands (Rule 8); reading the archive/middle history as current truth; calling anything “finished” without test/CI/phone evidence (Master Prompt §2.4).

---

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

---

## 1. Where things stand today (verified 2026-12-05 at `beb77d0` / 1.0.91)

| Surface | Current state | Evidence |
|---|---|---|
| **Android app (`app/`)** | `versionName "1.0.91"`, `versionCode 99`, release `nchat-v1.0.91` published 2026-12-05 — status custom-audience privacy, status flow/viewer, archived-chats entry, 1.0.90 call improvements (`version.json` notes); `minSdk 24` / `targetSdk 34` / `compileSdk 34`, arm64-v8a + armeabi-v7a | `app/build.gradle`, `version.json`, `gh release view nchat-v1.0.91`; checks on `beb77d0` (`build`, `Typecheck and test`, `Emulator, API 34`, `Workers Builds: nchat-friends`) all success |
| **Cloudflare backend (`worker/`)** | Live at `nchat-friends.usa66486.workers.dev`; Hono `^4.13.20`; D1 migrations `0001`–`0012`, `0014`, `0015` (**0013 is burned** — allocated in notes to an SFU table never built; the publications directory lives in the Durable Object; do not reuse the number); crons `*/5 * * * *` (status sweep) + `17 3 * * *` (nightly encrypted D1→R2 backup) | `worker/wrangler.toml`, `worker/package.json`, `worker/migrations/` listing 2026-12-05 |
| **Rust backend (`server/`)** | Deployed nowhere; drifted at migration `0005`. Its tests remain the written specification of how `worker/` should answer (§0 rule 3) | §0 rule 3 |
| **Tests** | Android: **616** JVM `@Test`s (72 files) + **4** instrumented (2 files). Worker: **~280** Vitest cases, 31 files. CI: `build-apk`, `android-device-tests` (emulators API 24/34), `worker` (typecheck+tests), `backend` (Rust) | Direct counts 2026-12-05; `.github/workflows/` |
| **Phone QA** | Owner tested through PR #98 (“everything worked”, 2026-11-25) and reported calling faults on the TECNO KD7 across 1.0.82–1.0.89. **No phone-test result for 1.0.90/1.0.91 is recorded yet** | Part II chapters 9–11 |

**Free-tier assets — the $0 ceiling every design must fit inside (§0 rule 15; fact-checked 2026-11-29, figures unchanged):**

| Asset | Binding | Free limit | Watch-out |
|---|---|---|---|
| Workers | `nchat-friends` | 100k req/day; **10 ms CPU**/request; 128 MB RAM; 50 subrequests | Heavy crypto/media/search stays on-device; PBKDF2 capped at 100k rounds for this reason |
| D1 `nchat-db` | `DB` | 5M rows read/day; **100k rows written/day**; 5 GB | Writes are usually the first bottleneck — no chatty writes for ephemeral state |
| R2 `nchat-media` + `nchat-backups` | `MEDIA`, `BACKUPS` | **10 GB storage shared**; 1M Class A + 10M Class B ops/month; $0 egress | Orphaned blobs (expired statuses, deleted messages, failed unsealed uploads) are the creep risk |
| Durable Objects | `REALTIME` → `RealtimeRoom` (SQLite) | 100k req/day; **13,000 GB-s/day**; 5M reads + 100k writes/day | **Done:** WebSocket Hibernation API (`state.acceptWebSocket`) — idle sockets ~0 GB-s. Never regress to a held-open in-memory set (~28 connected user-hours/day would exhaust the free tier) |
| Cloudflare Realtime TURN/SFU | optional secrets (Part III) | **1,000 GB/month egress** shared TURN+SFU; STUN free | Prefer P2P via STUN; SFU path switches on only when both SFU secrets exist |
| GitHub Actions | 4 workflows | Public: unlimited. **Private (current): 2,000 min/month + 500 MB artifacts** | ~21.5 min/commit measured 2026-11-27; `paths:` filters gate every workflow; private runners are 2-core (emulator API 34 must use `target: default` — §0.1 lessons, Part III) |
| Distribution | Worker+R2 updater (`/updates/*`) | $0 | GitHub Releases/`version.json` are legacy fallback only (Rule 14) |

Excluded/retired: Supabase, Firebase/FCM, paid email/SMS/push, Google Play ($25 fee) — none used, none to be introduced without the owner's explicit approval (§0 rule 15).

---

## 2. What is still open (re-verified against code 2026-12-05)

**Fix first (P0):**

0. **URGENT (owner-reported 2026-12-05) — calls always show “busy”, screen auto-closes with no hangup button.** Root causes verified in code (Chapter 13): the server busy check (`worker/src/routes/calls.ts:97`) counts **any** `ringing`/`answered` call row for the callee with **no expiry and no stale sweep**, so one forgotten call (app killed/switched mid-call — easy with two cloned instances on one phone) makes that person busy forever; and `POST /calls` still **inserts a ringing row + broadcasts `call:incoming` even when the answer is busy/offline** (`calls.ts:112,150`), manufacturing the next stale row. App side matches the report exactly: busy sets state `Ended` at once (`CallRepository.kt:855`), the Ended controls row renders nothing — no hangup button (`CallOverlay.kt:363`) — tone holds ≥2.6 s then auto-dismisses. **Fix spec (Chapter 13):** fresh-only busy check + stale-call sweep cron; no row/broadcast on busy/offline; busy screen stays (looping tone + hangup button) until the user hangs up — owner decision 2026-12-05 superseding the Dec-03 auto-close choice. Worker tests required (none exist for busy today). **Not yet implemented — needs owner go-ahead; a `worker/` merge deploys it to everyone.**
1. **R2 rollback on unsealed upload failure** — `worker/src/routes/media.ts` writes the R2 object before the D1 insert with no delete on failure; failed uploads orphan blobs against the 10 GB tier.
2. **`db:migrate:*` scripts cover only 0001–0002** (`worker/package.json`) while migrations reach 0015 — fix them to cover every file or delete them and state the D1-console process (Rule 8) is the only way. Related debt from 0001: unused `notifications` / `push_subscriptions` tables and write-only `notification_settings`.
3. **Signing-key rotation** — builds still use the committed `.github/nchat-demo-keystore.b64` (`build-apk.yaml:45`); the repo being private lowers exposure but rotates nothing. Any rotation breaks existing installs without a migration plan (ADR-012).
4. **A phone-test report per release** — none recorded for 1.0.90/1.0.91. Calling on Android 10 (TECNO KD7) remains the live risk area (Part II, chapter 9). The same report must cover the built-but-unverified pieces: an SFU group call (Chapter 10, when secrets exist), disappearing messages and view-once (0011), and polls — all in code and CI-tested, none yet owner-reported from a phone (Master Prompt §13/§18 evidence rule).

**Next (P1):**

5. Missed-event cursor / durable sequence for realtime recovery (Phase 3 design decision, deferred since 2026-11-10).
6. R2 cleanup jobs for expired statuses and deleted-for-everyone media.
7. Account lifecycle — **owner decided 2026-12-05: leave as-is.** No phone/OTP registration, password change/reset, e-mail verification, 2FA/passkeys, generic-signup-error change or session/device-list work is on the roadmap; a forgotten password remains manual recovery by the owner in D1 (Part III). Revisit only on the owner's new word. (Not part of this decision: self-service deletion already exists server-side as tombstone, migration 0014 — Chapter 10 — and its app-side conversation UI, banner/composer-off for a deleted friend and “not on NChat” for a username that never existed, remains to do.)
8. Tighten `GET /users` — still returns the 100 newest profiles to any signed-in user (`users.ts:218-232`); e-mail is already stripped for non-self profiles.
9. Abuse reporting, admin moderation/suspension UI, group-add privacy.
10. Decide whether 24-hour Status should be E2EE (today plaintext, server-enforced audiences).
11. Help row is still a “coming soon” toast (`SettingsScreen.kt:302`) — stub, not dead.
12. **Group completeness** (Master Prompt §6I): invite links, join requests/approval, ownership transfer, group announcements, finer permissions beyond admin/member, group-add permission, member search.
13. **Message/search completeness** (§6G/H/N): link previews, server-side message search with history/filters (today: user search on server, in-chat search local only), chat export, edit history.
14. **Report & moderation** (§6H/P): report user/message flows, admin moderation/suspension UI — beyond today's rate limits and block-as-pause.
15. **Media hardening** (§6J, beyond item 1): storage quotas, duplicate-upload handling, upload-cancellation completeness.
16. **Contact sync** (§6F): permission-based, privacy-preserving (hashed) matching at $0. No phone-number search — identity stays e-mail/username (item 7 decision).
17. **Onboarding completeness** (§6A): splash/welcome, privacy-policy and terms screens, permission-explanation audit. (Auth/profile-setup screens exist.)
18. **Production proof** (Master Prompt §§8, 12, 13, Phase 11 remainder): migration runner + staging-copy migration tests (item 2 covers the broken scripts), monitoring/alerting, audit logs, controlled load tests with measured figures, startup/battery/memory/network profiling, accessibility audit, tablet/foldable check.
19. **Security debt** (§9 Finding 8 + Phase 9 wording): raise PBKDF2 toward current guidance via the stored-prefix upgrade plan, tested on a copy of real hashes first — auth-adjacent, so owner go-ahead first (item 7's leave-as-is covers lifecycle *features*; this is transparent hardening, not a new login method); formal external security/crypto review (internal reviews are done, external is not).

**Later (P2):** disappearing messages and view-once exist in migration 0011 (verify phone behaviour end-to-end); polls landed (`worker/src/routes/polls.ts`); link previews, GIFs/stickers, group invite links; frame-level call E2EE (SFrame/MLS); formal external security/crypto review. **Future roadmap — owner kept these on 2026-12-05, do NOT build now:** multi-device / linked companions with device keys and sync (Master Prompt §6Q/§11), and real push notifications (FCM or equivalent: token registration/refresh/cleanup, killed-app wake, dedupe — §6O/Phase 6). Rule 13's “one phone per account stays” still governs today, and the $0 rule still gates both: neither starts without the owner's new word and a $0-compatible (or explicitly approved paid) plan. **Out of scope by owner decision (Rule 13, unchanged):** automatic cloud chat backups, home-screen battery prompt changes.

**Done and verified in code (do not redo):** group-call `participant-left` handling + `declineGroupCall` caller; block-as-pause redesign; all six privacy controls wired; Appearance/dark mode; true `delivered_at` receipts (0010); WebSocket Hibernation; Worker+R2 updater; Proprietary `worker/LICENSE`. Detail: Part II.

---
# Part II — The story so far: before → when → why → how fixed → status now

## Chapter 1 — Before 2026-11-09: the inherited project

**What was before.** Three codebases, two backends, one product that mostly worked but had never been audited end to end:

- **Android app** in this repository (`com.nchat.app`, Kotlin/Jetpack Compose, at 1.0.74/82 when first audited): chats, groups, statuses, 1:1 and mesh group calls, media, in-app updater reading `version.json` + GitHub Releases.
- **Cloudflare backend** (Hono Worker + D1 + R2 + Durable Object) living in a *different* repository, `cybereagle472/nchat-friends`, together with a React web client. The app talked only to this backend.
- **Rust backend** (`server/`, Axum/SQLite) in this repository: a second, wire-compatible implementation of the same API — deployed nowhere, but stricter: private media, personal-room-only realtime, friend/block checks on DMs, auth throttling.

**Why it mattered.** The two backends shared wire formats (snake_case JSON, JWT/PBKDF2 formats, event names) but not security posture: the Worker — the one users were on — had public media URLs, open realtime rooms, missing membership checks, no rate limits, and exposed other users' e-mail addresses (audit findings, Chapter 2). There was also **no end-to-end encryption** (server stored plaintext; TLS/Keystore were mistaken for E2EE in places), no password reset (a forgotten password meant a lost account), and the Android signing key was a committed public demo keystore.

**Status now.** The app is at 1.0.91 with default E2EE; the Worker lives in this repo and was hardened (Chapters 4–5); the Rust server is frozen as a test specification (§0 rule 3); the web client stayed behind in `nchat-friends` and is not worked on.

## Chapter 2 — 2026-11-09 to 11-10: Phase 0 audit, then Phase 1 on the wrong backend

**When / why.** 2026-11-09 (Phase 0, merged via PR #87) and 2026-11-10 (Phase 1, PR #89): the owner asked for a full discovery/audit and then critical-security fixes. This file was created by consolidating nine project Markdown files into one memory (ADR-014) — following the owner's **NChat Master Prompt** (`NChat_Master_Prompt.txt`, repo root), whose §3 ordered discover-first and whose §4 prescribed this file's original 36-section contents list. The Prompt remains the founding directive; this file is its living continuation.

**What was found (Phase 0).** A verified inventory: 22-table SQLite schema shared by both backends; 81 Worker endpoints vs 72 Rust route patterns; 73 Android API methods. The critical Worker gaps were: (1) `GET /media/file/*` public with immutable caching — anyone with a link could read anyone's photo; (2) any signed-in account could join any `dm:`/`group:`/`call:` realtime room and the Durable Object relayed arbitrary client frames; (3) missing membership checks on group/status/call routes; (4) no rate limiting and a public `/auth/check-email` account-existence oracle; (5) permissive CORS and a hardcoded admin e-mail.

**How it was fixed — and the mistake.** Phase 1 was implemented test-first (red → green in CI) **on the Rust backend**, because it was the backend in this repository and could be tested. Three turns on 2026-11-10 delivered, on Rust only: private media with trusted-reference provenance, fail-closed realtime rooms, group/status/DM/call authorization, hidden e-mail addresses, stored admin role, CORS allowlist, per-address and per-account rate budgets, input/body-size bounds, safe media responses — plus the Android updater repair (1.0.75). PR #89 merged 2026-11-11 (`45d793a`) and released 1.0.75.

**The lesson (now §0 rules 2–3).** All of that protected **no user**, because the app uses the Worker. The owner had meant “the backend” = the Cloudflare one all along. From 2026-11-11 the direction is fixed: work only in this repo, “the backend” means `worker/`, and `server/` gets no effort unless the owner asks for exactly that. The Rust tests were kept because they describe, case by case, how `worker/` should answer.

**Status now.** Rust side: frozen, drifted at migration 0005. Worker side: fixed for real in Chapter 4.

## Chapter 3 — 2026-11-11: one repository, Cloudflare connected, two accidents

**When / why.** 2026-11-11 (PRs #90, #91): the owner made the one-repository direction explicit, so the backend code was copied byte-for-byte from `nchat-friends@616a9e6` into `worker/` here (plain copy, source commit recorded — ADR-026/028; three stale guides were not carried over, ADR-029), and in the evening the owner connected Cloudflare's build to this repo from the phone dashboard (branch `main`, root `worker`, deploy `npx wrangler deploy`, watch path `worker/*` — ADR-031).

**Accident 1 — the Worker rename.** While connecting it, the owner renamed the Worker in the dashboard to `nchat-kotlin`. The Worker's name *is* its address (`nchat-friends.usa66486.workers.dev`), built into every installed app and stored in front of every media file — so the old address stopped answering and installed apps had nothing to reach, until the name was set back minutes later. **How fixed / standing rule:** name restored; §0 rule 7 now forbids changing the name, D1/R2 bindings, DO migration tag or `PUBLIC_API_URL` in `wrangler.toml` or the dashboard without the owner's explicit instruction, and requires saying so in so many words (ADR-030).

**Accident 2 — the sign-in secret.** The original `JWT_SECRET` came from a setup guide with a ready-made value and had to be treated as public. The owner replaced it the same evening; every token stopped verifying and the app asked for sign-in again, confirming the new secret is live. **Cost, learned late:** with no password reset in the product, rotation can lock users out permanently — manual recovery is by hand in the database (§0 rule 9; Part III rollback). No secret value is ever recorded in this file.

**First deployment from here.** PR #91 (`worker/README.md` only) merged as `c2b3e7c`; check `Workers Builds: nchat-friends` succeeded 2026-11-11 17:47 UTC — the first green Cloudflare build from this repository (before this, every build since 2026-11-03 05:09 UTC had failed, and the live backend was most likely the older build `7916475`). That check on a commit is still how deployment success is verified (§0 rule 6).

**Status now.** Cloudflare Workers Builds on `main` remains the deployment mechanism (verified again on `beb77d0`, 2026-12-05). The 20-commits rule was learned later (Chapter 6).

## Chapter 4 — 2026-11-22 to 11-23: Phase 1 actually lands in the Worker

**When / why.** 2026-11-22–23 (PRs #92, #93, #95, #96): port the Rust Phase 1 protections to `worker/` — the backend users are on — test-first, after the owner explicitly authorized proceeding **without a database backup** (accepting the risk to test data; a backup system came the same day, below). PR #92 (partial: profile/group privacy, personal-room realtime, media sign-in) merged 2026-11-22. The full remediation merged as PR #93 on 2026-11-23 (`b0cf659e`): per-file media authorization with trusted-reference provenance (migration 0006, applied by the owner in the D1 console), status/DM/group/call authorization, credential and action rate limits, CORS removal, stored admin role, input and body-size bounds, safe media responses (`nosniff`, non-media served as downloads), write-time race guards, dependency refresh. `/auth/check-email` was removed. Checks green 03:16 UTC; live probes confirmed `/health`, the missing route, and auth refusals.

**Incident on deploy day (2026-11-23) — DM sends answered 403.** *Before:* legacy data where a destructive block had deleted the `friendships` row but left the friend request `accepted`; Phase 1's new send-time friendship check met that data, so existing conversations failed with “Direct messaging is unavailable for this user”, and re-friending answered 409 “Already friends” with no friendship row to restore. *Why:* two individually correct changes (old block semantics + new authorization) composed into deadlocked accounts. *How fixed:* `POST /friends/request` now restores the missing friendship row when an accepted request exists and no block does (test-first, red `319d651` → green `8718981`); migration **0007** bulk-restored such pairs (owner ran it in the D1 console — exactly two deadlocked pairs found); follow-ups in PR #95 (block data, Find promotion, Unfriend) and release **1.0.76**. The two accepted residuals — reaction-toggle retry idempotency and post-write notification races — were fixed the same day (PR #96, release **1.0.77**).

**Backups (2026-11-23, PR #97).** *Before:* none — the deploy above had proceeded without one. *Why:* a merge to `main` is a deployment to every user; there must be a way back. *How:* nightly cron (`17 3 * * *`) dumps D1 to R2 (`nchat-backups`), upgraded the same day at the owner's request to WhatsApp-style encryption — RSA-4096-OAEP-wrapped AES-GCM; Cloudflare stores only ciphertext the owner can open. Off-Cloudflare delivery was offered and declined for now. A status-media expiry sweep runs every five minutes.

**Status now.** Phase 1 code is deployed and the residuals are fixed. The owner reported on 2026-11-25 that the PR #98 app “everything worked” on phones (sign-in, chat, photo, voice, video, call, backup/restore were the items asked to try). **Still open for formal sign-off:** production environment checks (real `CF-Connecting-IP` limit behaviour, media-scan load, PBKDF2 against real historical hashes, large uploads) and Phase 2 account items (signup existence disclosure, e-mail verification) — §0 rule 5.

## Chapter 5 — 2026-11-23 to 11-24: end-to-end encryption (PR #98)

**When / why.** Taken out of roadmap order by the owner on 2026-11-23 (“full E2EE + media compression like competitors”), under the standing security mandate (§0 rule 11): the server must never see message content or private keys. Six batches, test-first, red → green, merged as PR #98 on 2026-11-24 (backend deployed 18:29 UTC; app on the release page but offered to nobody until the version raise).

**How it was built.** Batch 1: server key infrastructure (migrations 0008–0009) + the owner's quality contract (no security debt; protocol math only with red→green tests). Batch 2: Kotlin key foundation. Batch 3: sealed-message contract + Double Ratchet core — including a correction/rework of the app half after review, then wiring encryption into the app, key-change notices, 60-digit safety numbers + QR verification. Batches 4–5: sealed media (chunked streaming AES-GCM, `sealed_for_user`/`sealed_for_group`), group Sender Keys with member-removal rekeying, deleted-message semantics, media compression. Batch 6: handover chains, on-device storage (`LocalSeal`, Keystore-backed; `android:allowBackup="false"`), passphrase-encrypted local `.nchat` backup (PBKDF2 600k + chunked AES-GCM), smaller app, and the first Android emulator CI job.

**Design choices that still bind.** 1:1 uses **P-256** X3DH + Double Ratchet + AES-256-GCM + HKDF-SHA256 — P-256 chosen over X25519 because minSdk 24 must genuinely work (§0 rule 11). One-time prekeys are popped atomically (`DELETE … RETURNING`). Private keys exist only on the device. Two operational lessons were baked in: database changes reach production only as SQL the owner pastes into the D1 console in code blocks (Rule 8 — agents had repeatedly handed a phone-only owner terminal commands), and an intermittent backend-test failure was chased down and fixed (`6da734a`) instead of being tolerated.

**Status now.** E2EE is default for 1:1 and groups since the 1.0.78 raise (Chapter 6) — the first version every installed app was offered with encryption. Owner's phone test 2026-11-25: “everything worked”, backup/restore included. Known accepted friction: after sign-out-and-back-in without a backup, old sealed messages show as locked on that phone (owner decision 2026-11-25: Log Out keeps messages/keys on the phone; erasing is a separate choice — Chapter 6).

## Chapter 6 — 2026-11-25 to 11-27: log-out choice, weekly prekey rotation, 1.0.78 — and the 20-commit lesson

**Log Out keeps vs erases (PR #100, owner decision 2026-11-25).** *Before:* signing out erased keys and messages, so signing back in showed a locked line per message — “will frustrate the users”, as the owner put it after seeing competitors never sign out. *How fixed:* two-mode Log Out (Keep: keys/messages stay closed on the phone for the same account; Erase: full wipe, its own explicit choice), plus one collapsed notice instead of a line per message. QR code and manual backup kept as they are (Rule 13).

**Weekly signed-prekey rotation (PR #101).** New `POST /keys/signed-prekey` route + app-side weekly replacement, so a compromised signed prekey expires. 

**The 20-commit deployment lesson (2026-11-25, PR #99).** *Before:* the team believed only merges touching `worker/*` deploy the backend. *What happened:* PR #99 (docs/CI only) merged with ≥20 commits — and Cloudflare deployed the backend anyway, with unchanged code. *Standing rule (§0 rule 6):* count commits before any merge (`git rev-list --count origin/main..HEAD`, CI failure-log commits included); ≥20 commits, ≥3,000 files, or no files bypasses the watch path entirely. Verify the `Workers Builds: nchat-friends` check after every deployment.

**1.0.78 (86), 2026-11-27.** On the owner's word (“Yes, raise to 1.0.78”) the version was raised **before PRs #100/#101 had been tested on a phone** (“these features untested by me I'll test them later”) — recorded honestly here because the same number 1.0.77 had previously been carried by four different builds. PR #101's merge deployed the backend (15:55 UTC, the prekey route); PR #102 published the release. 1.0.78 was the first version every installed app was offered since 1.0.77, and the first with E2EE.

**The private-repository question (2026-11-28).** The owner asked whether a bad version can be taken back (answer: rollback exists for the Worker via dashboard Deployments; for the app, a fixed newer version must be published — installed apps cannot be forced back) and whether the repo can go private (answer: yes, but the updater then breaks, because it read `version.json`/APKs from public GitHub URLs; private also caps Actions at 2,000 min/month). *How fixed:* Chapter 7.

---
## Chapter 7 — 2026-11-29: the strict audit, the $0 mandate, and the updater moves home

**When / why.** 2026-11-29: a full codebase-vs-`agent.md` audit under two new standing orders from the owner — **Rule 15 ($0.00/month, hard constraint)** and **Rule 16 (mandatory pre-work protocol: verify live code, audit cost, fact-check competitors, ask before editing, engineer test-first, break nothing)**. The audit's verified snapshot and bug list were written as §0.1/§0.2 (now §1/§2 above, re-verified 2026-12-05).

**What the audit found still open then** (statuses today in §2): group-call `participant-left` mismatch, block/unblock contradiction, two unwired privacy controls, dead Settings rows, migration scripts covering only 0001–0002, no true delivered ticks, unsealed-upload R2 rollback missing, public demo signing key, `GET /users` listing 100 profiles, MIT `worker/LICENSE`.

**How the updater / private-repo problem was fixed (1.0.79 plan, executed).** *Before:* every installed app asked public GitHub (`raw…/version.json`, Releases) whether an update existed — so making the repo private (the owner's explicit wish: “anyone can access and steal my source code… never ever”) would strand every phone. *How:* the Worker gained `/updates/version.json` + `/updates/download` backed by R2 (`app-releases/` prefix in the existing `MEDIA` bucket, secret-gated publish route for CI, signer pinned by SHA-256); the app's `UpdateEndpoints.kt` prefers those addresses and keeps GitHub only as legacy fallback. That went out as **1.0.79 while the repo was still public**; the owner then made the repo **private (2026-11-29)**. *Cost learned the hard way:* private repos get 2-core runners — the API 34 emulator would not boot on the Google-APIs image (three timed-out runs, `0 tests`), fixed by using the plain `target: default` image; raising `emulator-boot-timeout` was tried and reverted because a workflow-arithmetic test correctly caught that it broke the job's time budget. CI was slimmed with `paths:` filters. `worker/LICENSE` became Proprietary/All Rights Reserved.

**Status now.** Current builds update from the owner's own backend at $0 egress (Rule 14, rewritten 2026-12-05). Installs older than the Worker updater still ask GitHub alone and get “not found” while the repo is private — they cannot be repaired through the app. Signing-key rotation remains open (§2 item 3).

## Chapter 8 — 2026-11-30: everyday rounds — sounds, themes, usernames, settings

A sequence of owner-driven rounds (app-side unless noted), each merged only on the owner's word with a version raise:

- **View-once & quiet screens (five screenshots, 2026-11-30):** view-once media cannot be screenshotted by the receiving app's own screens (platform limits stated honestly); no screen “shouts” — locked/unavailable states say one calm sentence.
- **Own tones & chat background (round four):** NChat's own ring/call/chat sounds shipped as app resources; two distinct sounds inside an open chat (arrival vs sent-whoosh, the whoosh later re-keyed to server acceptance — Chapter 10); low-poly chat background themes.
- **Usernames (2026-11-30, `worker/` + app):** usernames are unique and changeable **once every seven days** (server-enforced via `username_last_changed`, exposed as `username_change_allowed_at`).
- **Settings rounds five–six:** tones moved under Notifications; Settings reduced to rows that do something (dead Appearance/Language rows resolved — Appearance became a real System/Light/Dark pane with dark glass styles; Help remains a stub, §2 item 11); the mesh background became the website's mesh.

**Status now.** All covered by §2's “done” list except the Help stub. These rounds set up the calling work that followed: the app could finally *make* a call from its own UI — and then, for five releases, could not survive doing so (Chapter 9).

## Chapter 9 — 2026-11-30 to 12-01: the calling saga, 1.0.82 → 1.0.89

**What was before.** 1.0.76–1.0.81 called fine on the owner's TECNO KD7 (Android 10) — **with no foreground service at all**. 1.0.82 (“calling as a phone call”: handover, busy line, thin in-call UI, group video) added a call foreground service, a native-library probe, and reordered call start. Five releases then failed on that one phone, each differently. The owner's reports — verbatim, with screenshots and clipboard traces — were the evidence at every step:

| Version | Symptom on the KD7 | Root cause (found by reading diffs + traces, not guessing) | How it was fixed |
|---|---|---|---|
| 1.0.82 | App closed instantly on the call button | `startForegroundService()` without the mandatory claim: the typed `startForeground(..., type)` was wrapped in `runCatching`, the system refused the mic/camera type, the refusal was swallowed, and Android killed the app for never calling `startForeground` | 1.0.83 inverted the order: claim foreground immediately with type 0 in `onCreate`, upgrade to mic/camera types after, fall back to type 0 |
| 1.0.83 | Same crash | Even the type-0 claim sat inside a `runCatching` whose own exception handling re-entered the failing path — a guard around something mandatory is a delayed crash | 1.0.84 removed the guard differently — and the app stopped closing but refused to call |
| 1.0.84 | Toast: “This device can't make calls” | 1.0.82's `nativeLibraryPresent()` probe looked for `libjingle_peerconnection_so.so` in `nativeLibraryDir` — empty on every real phone since AGP packs `.so` files inside the APK (`extractNativeLibs="false"`). The probe answered “no WebRTC” on phones that had called fine for five releases | 1.0.85 removed the probe; added instrumented `CallMediaEngineTest` (starts the engine on a real Android runtime, both emulators) |
| 1.0.85 | Closes again, no toast, empty clipboard | Engine now starts, so death is after it. Diffing `nchat-v1.0.81..HEAD` showed 1.0.82 had moved `_active.value = ActiveCall(...)` **before** `WebRtcEngine.create(...)`: the call overlay (SurfaceViewRenderer, EGL, WakeLock) composed while native factories were still building on a worker thread. No Java exception + empty report ⇒ native/system kill | 1.0.86 **deleted the foreground service entirely** (manifest entry + permissions) — the component with a record of killing this app on this phone — and restored 1.0.81's order (engine first, publish second); 1.0.87 added breadcrumb-to-crash-report on Android 10, where `ApplicationExitInfo` does not exist |
| 1.0.87 | Still dies inside `WebRtcFactory.ensure`, even audio-only | Traces from three deaths all stop at `engine: start` with `safe=false` (pre-dating the safe-mode rule). Version archaeology 1.0.75→1.0.88: WebRTC SDK, `minSdk`, ABIs, packaging and `ensure()/create()` are **identical** in every tag — the same native binary is loaded, and this phone ends the process inside it. The library had been bumped to 150.x (current NDK toolchain, 16 KB alignment) — wrong generation for an Android 10 phone | 1.0.88 stops calling the crashing init path for voice (audio-only init); **1.0.89 pins the library to 125.6422.07**, the generation current while Android 10 was |

**Why the saga lasted five releases (recorded honestly).** Two hypotheses (foreground service, then start order) were reasonable but wrong; what settled it was the owner's repeated fact — *1.0.76–1.0.81 called fine* — plus full-history diffs and clipboard breadcrumbs that finally named the function. The standing lesson is in the log: when the owner says “it worked before version X”, diff from X first and reason second.

**Status now.** No foreground service (removed in 1.0.86; the stage-3 work in Chapter 10 later restored one deliberately, with the type-0-claim-first pattern). Whether 1.0.89/1.0.90 calls complete on the KD7 is the owner's phone report to record (§2 item 4) — this file does not claim it.

## Chapter 10 — 2026-12-01 to 12-03: call quality stages, SFU group calls, and account lifecycle decisions

**Calls plan, stages 1–3 (2026-12-01).** Stage 1 measured first (call-quality rows: migration **0012** `call_quality` — counters/labels from WebRTC stats, never content or addresses). Stage 2: adaptive video profiles + Opus tuning. Stage 3: the call survives leaving the app (foreground service restored with the Chapter 9 lessons applied: claim first with type 0, then upgrade).

**Stage 4 — group-call ceiling and SFU (2026-12-01, verified against Cloudflare docs, not memory).** *Before:* mesh group calls (every phone sends to every phone) cap out around 8 participants. *How built, in stages:* 4a policy ceilings (mesh 8, SFU 15) + `POST /group-calls/:id/sfu` session minting server-side (app secret never reaches the phone; `{provider:'mesh', reason:'not configured'}` fallback keeps mesh working with no secrets set); 4b worker proxy routes (`/sfu/tracks|renegotiate|close`, 256 KB body cap, membership re-checked) + publications directory — first in D1 (the never-built migration 0013, now burned), then moved into the call's Durable Object so **no hand-applied migration is needed anywhere in stage 4**; 4c the phone speaks SFU (`SfuGroupSession.kt`: separate publish `sendonly` + subscribe `recvonly` sessions, non-trickle ICE, 3 s publication refresh; audio-only above the mesh ceiling, said plainly in the UI: “Voice only in a call this size”). Ceilings follow the secrets: worker `SFU_CEILING = 15` when both exist, else `MESH_CEILING = 8`; the app mirrors this in `GroupCallPolicy`. **Honest boundary:** whether the SFU secrets are set in production cannot be known from the repo; a phone-tested SFU group call is still to be reported (§2).

**Owner's six decisions (2026-12-03).** (1) Call tones loop while their state lasts (ringing/busy/ringback, looked up by name so a missing file is silence, never a crash). (2) Busy/offline is the server's word: `POST /calls` returns `reason: ringing|busy|offline` (busy = callee already in a call; offline = personal room holds no socket). (3–5) Deleted-account behaviour: a friend who deletes keeps the chat read-only (banner, composer closed, no call/status/DP) and it re-enables if they return; your own deletion keeps your messages for others as “Deleted account”; deleting wipes your own phone. (6) The sent-whoosh plays when the server accepts, never on tap.

**Deleted accounts, server half (2026-12-03, migration 0014).** *Before:* `POST /auth/delete-account` hard-deleted the user row, cascading away other people's conversations with you. *How fixed:* tombstone, not erasure — the row survives scrubbed (`deleted+<id>@deleted.invalid`, unusable password, name “Deleted account”, username freed); sessions/push/keys/statuses/memberships/media deleted; **messages and friendships kept**; `deleted_accounts` marker table (created by the route itself with `IF NOT EXISTS`, so the owner runs nothing by hand; helpers tolerate its absence); deleted accounts cannot sign in (403); `deleted: true` exposed on user/friend reads and parsed as `UserDto.deleted`. **Still to do (app UI):** the read-only conversation banner/composer-off treatment and “not on NChat” for a username that never existed (§2 item 7).

## Chapter 11 — 2026-12-05: 1.0.90/1.0.91 shipped; this file refreshed, then restructured

**Shipped.** 1.0.90 carried the call-quality/adaptive-media/background/group improvements; **1.0.91 (99) published 2026-12-05** (`nchat-v1.0.91`): status custom audiences enforced server-side (migration **0015** `status_audience`: All friends / My contacts except / Only share with), status composer + full-screen viewer, Archived entry reachable even when everything is archived. No phone-test result for 1.0.90/1.0.91 is recorded in this file yet (§2 item 4).

**Documentation flow this day.** (1) §0/§0.1/§0.2 were refreshed to 1.0.91 and the private repository (PR #130, commit `c68dd5a`) — the top block had lapsed from its own Rule 10. (2) A root **`AGENTS.md`** pointer was added (PR #130, `4512b14`) because many agent tools look for that standard uppercase name and missed this file's lowercase `agent.md`; it contains no rules, only directions to §0 + the latest entries. (3) **This restructure (2026-12-05):** the 3,884-line append-only file was rewritten into the flow you are reading — §0 rules verbatim, today's snapshot, still-open list, this story, how it works now, decisions — with the verbatim previous version preserved in the repo at `docs/agent-history-archive.md` (and in git, `beb77d0:agent.md`). The old instruction “read this entire file” (§35 of the old numbering) is replaced by the tiered reading guide at the top, and `AGENTS.md` was updated in the same commit to point at §0 + §1/§2 + the Part II chapter for the task. At the owner's request before merge, the front door at the top of this file (Master Prompt origin + whole-project-in-one-page) was added so a brand-new agent gets the entire project instantly, in order, without losing or skipping context. Supabase is retired and untouched throughout (§0 rule 15).

**Status now.** The next agent reads: `AGENTS.md` → §0 → §1/§2 → the story chapter for its task → Part III reference, verifying against code. Open work is §2. The file's own rule remains: keep the top true in the same commit as any change to reality.

---
## Chapter 12 — 2026-12-05: Master Prompt vs code — the explicit comparison recorded

**Does this reach users? No.** Documentation only. At the owner's request, the Master Prompt (`NChat_Master_Prompt.txt`) was compared section by section against the code on `main` at `885a78e`, and every Master Prompt requirement was marked ✅ done / 🟡 partial / 🔀 built differently by owner choice. The full table is **Appendix B**; the unfinished items (minus owner-denied ones) were added to §2 as roadmap items 12–19, and phone verification was widened (item 4).

**Owner's decisions recorded the same day (asked before editing, per Rule 16):** (1) multi-device and real push stay in the *future* roadmap — not denied forever, not built now, $0-gated; (2) the account system stays **email-only as-is** — no phone/OTP, password-reset or session-list work on the roadmap (item 7 rewritten accordingly); (3) all other remaining Prompt items enter the roadmap. **Verdict in one line:** built according to the Prompt's *method* almost fully, and its *core features* mostly — the gaps are account lifecycle (owner-declined), push/multi-device (owner-deferred), and production-proof depth (cursor, load tests, monitoring, external review).

---
## Chapter 13 — 2026-12-05: “Always busy” calling regression — analysis and urgent fix spec

**Owner's report (2026-12-05).** Audio and video calls show the busy screen (“line busy” red text, profile picture only, **no hangup button**, then it hangs up by itself) even when the other account is online and free. The owner is unsure whether every call is affected: the test used two accounts of the same phone (cloned app, account 1 calling account 2) — but the *same setup called and connected perfectly before*, so the owner suspects a calling-logic issue, not the same device. **Verdict: the owner is right. This is a calling-logic regression from the 2026-12-03 busy/offline feature (Chapter 10), with the same-phone test rig as an accelerant, not the cause.** Before Dec 03 there was no server busy check, so stale call rows were harmless and calls connected; after it, one stale row permanently blocks that person.

**Defect 1 — busy never expires (server).** `POST /calls` computes busy as: any row for the callee with `status IN ('ringing','answered')` (`worker/src/routes/calls.ts:97`) — **no time window**. Nothing ever expires old rows: the cron sweeps only statuses/media/backups (`worker/src/index.ts:89-94`), and the only status writers are answer (`calls.ts:187`) and explicit end (`calls.ts:267`). A call whose app was killed, switched away mid-ring, or lost to OEM battery-saving stays `ringing` (or `answered`) **forever**, and every later caller — anyone, not just the test account — is told “busy” (busy also outranks offline in the reason choice). Two cloned instances on one phone manufacture exactly such rows: switch/kill an instance mid-call and its row never ends.

**Defect 2 — a busy attempt creates the next stale row (server).** After computing `reason`, `POST /calls` **always inserts a new `ringing` row** (`calls.ts:112`) and **always broadcasts `call:incoming`** (`calls.ts:150`) — even when the reason is busy or offline. So a busy attempt rings the callee's phone anyway (on the same-phone rig: the second instance rings while the first shows busy), and if the caller swipes the confusing screen away during the tone instead of waiting for auto-end, that new row also stays `ringing` forever. Self-poisoning loop.

**Defect 3 — busy screen has no hangup button and auto-closes (app, by Dec-03 design — now reversed by the owner).** On reason `busy` the app plays the busy tone, sets state `Ended` with note “They're on another call” (`CallRepository.kt:855-866`), holds ≥2.6 s (`REASON_TONE_MS`, `CallRepository.kt:2120`), ends the call server-side, then auto-dismisses after 1.6 s (`scheduleDismiss`). The Ended controls row renders `Unit` — literally nothing (`CallOverlay.kt:363`) — hence no hangup button and the red note text (`CallOverlay.kt:262,408`). **Owner decision 2026-12-05: like WhatsApp, the busy line stays ringing (tone looping) until the user himself taps hangup.** This supersedes Chapter 10's “2.6 s tone before a busy/offline call closes itself”.

**Immediate unblock (no deploy needed, owner in D1 console — check first, then clean only if old rows appear):** run the check query in Appendix B's companion note at the end of this chapter's fix spec in §2 item 0 terms: `SELECT id, caller_id, receiver_id, status, created_at FROM calls WHERE status IN ('ringing','answered') ORDER BY created_at DESC LIMIT 20;` — any row older than a few minutes proves Defect 1 on production. Cleanup SQL (one statement per paste, safe to re-run): `UPDATE calls SET status='missed', ended_at=datetime('now') WHERE status='ringing' AND ended_at IS NULL AND created_at < datetime('now','-2 minutes');` and for stuck answered calls `UPDATE calls SET status='ended', ended_at=datetime('now') WHERE status='answered' AND ended_at IS NULL AND created_at < datetime('now','-24 hours');`

**Fix spec (next implementation, test-first; a `worker/` merge deploys it — warn the owner first per §0 Rule 6):** (S1) Busy check counts only fresh ringing rows (created within ~60 s; app ring timeout is 45 s) plus answered rows, and a cron sweep (with the 5-minute status sweep) ends stale `ringing` → `missed` and stale `answered` → `ended`. (S2) On busy/offline, `POST /calls` creates **no** ringing row and broadcasts **no** `call:incoming`; it returns the reason only (adjust app/history expectations accordingly). (S3) Worker Vitest: fresh ringing = busy; stale ringing = ringing; busy/offline attempt creates no row and sends no incoming; sweep ends stale rows. (A1) App: busy/offline presentation is **not** `Ended` — show note + looping tone + a hangup button; tap stops tone, ends server call, dismisses. (A2) Keep the existing callee-side busy behaviour (quiet toast + `endCall busy`, `CallRepository.kt:1904-1912`) — that side is correct. **Status: recorded urgent 2026-12-05; code fix not yet implemented.**

---
# Part III — How it works now (reference; verify against live code before relying on detail)

## Architecture and stack

```
Android UI (Compose, feature/*) → ViewModels (StateFlow) → repositories
  → ApiClient (OkHttp + kotlinx.serialization) / NChatSocket (WebSocket)
  → BuildConfig.NCHAT_API_BASE (one build-time address, ADR-003)
  → Cloudflare Worker (Hono) → D1 (SQLite) / R2 (media, backups, releases) / Durable Object RealtimeRoom
  → REST + events in personal room user:<id>
```

- **Android:** Kotlin/Jetpack Compose, single Activity, custom `NcNavigator` (no Navigation-Compose), `ServiceLocator` composition root, local JSON stores (chat/group/friend caches, `MessageStore` newest 300/chat, `OutboxStore`, drafts/stars/pins/archive/wallpaper — device-local by design, ADR-015). `RemoteChatRepository.kt` is the largest file and known decomposition debt. Permissions include mic/camera/notifications/install-packages/foreground-service-data-sync; English-only resources.
- **Worker:** TypeScript/Hono (`worker/src/`), routes in `routes/{auth,users,friends,groups,messages,keys,calls,groupCalls,status,media,privacy,admin,updates,polls}.ts`, shared logic in `lib/` (privacy, rate-limit, backup, deleted-account helpers), `durable-objects/RealtimeRoom.ts`. Mounted at `/auth /users /friends /groups /messages /keys /calls /group-calls /status /media /privacy /admin /updates /polls`, plus `GET /`, `GET /health`, `GET /realtime/connect`.
- **Rust (`server/`):** Axum/SQLite, wire-compatible, deployed nowhere (§0 rule 3). Read its tests as the authorization specification.
- **Design tokens (preserved):** brand gradient `#8B5CF6→#A855F7→#D946EF`; own bubble violet→purple; composer `#A855F7→#8B5CF6→#7C3AED` r28dp; incoming white/slate hairline; typing violet-500, read ticks sky-500, online dot `#22C55E`; glass `rgba(255,255,255,.22)` + blur; bubbles r16dp/6dp tail/max 300dp.

## Database (D1 `nchat-db`; same 22-table core schema on Rust)

Core tables: `users` (unique email/username, `is_admin`, `username_last_changed`), `sessions` (refresh rotation), `presence`, `friend_requests` (unique pair), `friendships`, `blocked_users`, `messages` (idempotency unique `(sender_id, client_message_id)`; JSON text for `deleted_for`/reactions), `groups`, `group_members` (admin/member, mute), `group_messages`, `calls`, `group_calls` + `group_call_participants`, `statuses` (24 h TTL) + `status_views` + `muted_statuses`, `privacy_settings` (6 controls), `media_attachments`, `group_read_state`. Legacy/unused from 0001: `notifications`, `push_subscriptions`, `notification_settings` (no routes use them — §2 item 2).

**Migrations (additive only; applied by the owner in the D1 console, Rule 8; there is no runner or applied-migrations table):**

| # | File | What it added |
|---|---|---|
| 0001 | `0001_init.sql` | Core tables (above) |
| 0002 | `0002_privacy_extra.sql` | `about_visibility`, `online_status_enabled` |
| 0003 | `0003_group_voice_duration.sql` | `group_messages.duration` |
| 0004 | `0004_group_read_state.sql` | `group_read_state` + indexes |
| 0005 | `0005_group_calls.sql` | `group_calls`, `group_call_participants` |
| 0006 | `0006_trusted_media_references.sql` | Trusted media references + cleanup triggers (Phase 1 media provenance) |
| 0007 | `0007_restore_friendships.sql` | Restores friendships an accepted request declares (deploy-day incident, Ch. 4) |
| 0008 | `0008_e2ee_keys.sql` | `user_crypto_keys`, `one_time_prekeys` |
| 0009 | `0009_e2ee_attachments_groups.sql` | Sealed-media columns; `group_sender_keys` |
| 0010 | `0010_message_delivered_at.sql` | `messages.delivered_at` + undelivered index (routes degrade cleanly until applied) |
| 0011 | `0011_step5_chat_features.sql` | Disappearing messages (`expires_at`), view-once (`view_once`/`viewed_at`), polls support |
| 0012 | `0012_call_quality.sql` | `call_quality` — one row per finished call (counters/labels only) |
| 0013 | **burned, never existed** | Allocated in notes to an SFU table that was never built (directory lives in the DO) — do not reuse |
| 0014 | `0014_deleted_accounts.sql` | `deleted_accounts` marker (tombstones, Ch. 10) |
| 0015 | `0015_status_custom_audience.sql` | `status_audience` (per-status except/only-share-with lists) |

## Auth, sessions, privacy

Email + password (min length 6; PBKDF2-HMAC-SHA256, stored `rounds:salt:key`, byte-compatible Worker/Rust; 100k rounds is the Worker CPU ceiling — raising needs the stored-prefix plan in the old §27, preserved in git). Sign-up/sign-in issue a session row + HS256 access JWT (15 min) + refresh JWT (30 days, single-use atomic rotation; replay → 401). Android serializes refresh through a mutex and retries once. `JWT_SECRET` rotation signs everyone out (Chapter 3). **No password reset/change, e-mail verification, OTP, 2FA or session UI yet** (§2 item 7) — a forgotten password today means manual recovery by the owner in D1. Rate limits: per-address + per-account credential budgets (429), send/contact budgets; `CF-Connecting-IP` is the client key on the Worker. Privacy: `applyPrivacy` redacts avatar/bio/last-seen/online per target settings (`everyone|contacts|nobody`) and friendship; read receipts suppressible; e-mail/`is_admin` only ever returned for the caller's own profile. Admin is the stored `users.is_admin` role (no hardcoded e-mail gate on the Worker anymore). CORS: none emitted by default.

## Realtime

One personal room per account: `GET /realtime/connect?room=user:<own id>&token=<jwt>` — any other room is refused (fail-closed, Phase 1). `RealtimeRoom` (Durable Object) uses the **WebSocket Hibernation API** (`state.acceptWebSocket`, auto `ping→pong` responses) so idle sockets cost ~0 GB-s; presence `/online` reads socket count from the DO. Events include `message:new|updated|edit|deleted|reaction|read`, `typing`, `recording`, `group-message:*`, `group:created|updated|deleted`, `group-typing/recording`, `call:incoming`, `group-call:participant-joined|left`, `group-call:published`, `status:new`. Android `NChatSocket`: short-lived token, renew-before-401, exponential backoff capped 8 s, `BackgroundSyncService` foreground socket (no FCM — ADR-006). **Known gap:** no durable event sequence/cursor — missed-event recovery is reconnect + REST resync (§2 item 5).

## Messages, E2EE, media

**Lifecycle:** optimistic local row (`DeliveryState.Sending`, `c-<UUID>` client id) + outbox entry before network → `POST /messages` (idempotency key) → server persists, then broadcasts → sender echo reconciles; failures retry via outbox (max 5, permanent refusals surfaced). Edits (15-min E2EE window), delete-for-me/everyone, replies/private replies, forwarding, CAS idempotent reactions, in-chat search. **Ticks:** Sent = server accepted; Delivered = `delivered_at` stamped on receipt (0010); Read = opened. Typing/recording are realtime-only, never D1 writes.

**E2EE (default since 1.0.78):** 1:1 P-256 X3DH + Double Ratchet + AES-256-GCM/HKDF-SHA256; weekly signed-prekey rotation (`POST /keys/signed-prekey`); group Sender Keys (ECDSA P-256 signatures, rekey on member removal); safety numbers (60-digit) + QR; key-change notices. Sealed media: chunked streaming AES-GCM (`sealed_for_user`/`sealed_for_group` blobs in R2). Local protection: Keystore-backed `LocalSeal` for caches/outbox/drafts, `allowBackup=false`, passphrase `.nchat` backup export/import. Server never holds private keys or plaintext content. Protocol changes ship only with red→green tests (§0 rule 11).

**Media:** photos EXIF-stripped, downscaled (1600px JPEG85, 320px thumb); video via Media3 hardware transcode; voice notes with waveform/seek (HTTP 206); documents to 49 MB. Worker `GET /media/file/*` is **private**: bearer + audience check (uploader, DM participants, group members, status audience incl. 0015 custom lists, avatar rules) with trusted-reference provenance (0006); range requests served (206). Stored addresses contain the host (`PUBLIC_API_URL` + key) — the host can never change without rewriting columns/caches (old §24 #35, still true). Unsealed-upload R2 rollback is still missing (§2 item 1). View-once (0011) is consumed on first successful read.

## Calls

1:1: WebRTC P2P, offer via `POST /calls` (returns server `reason: ringing|busy|offline`), answer/signal via `/calls/:id/*`, TURN minted at `GET /calls/turn-credentials` (Cloudflare Realtime; STUN preferred). Group: mesh ≤8 participants; above that, SFU path when `CF_REALTIME_APP_ID`/`CF_REALTIME_APP_SECRET` exist (ceiling 15, audio-only, publish/subscribe sessions via worker proxy, publications in the DO — Chapter 10). WebRTC library pinned to **125.6422.07** (Chapter 9). Call tones loop per state; whoosh on server accept. Finished calls write `call_quality` rows (0012). No frame-level E2EE (SFrame/MLS) yet — media is DTLS-SRTP.

## Status, notifications, updater, backups

**Status:** 24 h text/photo/video, plaintext, server-enforced audiences (privacy setting + optional per-status custom list, 0015) on feed/views/media; view tracking + muting. **Notifications:** local only (`MessagingStyle` inline reply, per-chat channels, mute-aware); no FCM/Web Push routes (VAPID vars exist unused); killed-app delivery relies on the foreground socket service. **Updater:** Worker `/updates/version.json` (manifest) + `/updates/download` (APK from R2 `app-releases/`), signer SHA-256 pinned (`429c0bb9…e67912`); GitHub fallback for old installs (Rule 14); updates always optional (ADR-016). **Backups:** nightly encrypted D1 dump → R2 `nchat-backups` (RSA-4096-OAEP + AES-GCM, 7 daily + 4 weekly rotation), plus in-app manual `.nchat` export; no automatic cloud chat backup (Rule 13).

## Configuration and secrets (never commit values)

Worker secrets: `JWT_SECRET` (required), `CF_TURN_KEY_ID`/`CF_TURN_KEY_API_TOKEN`, `CF_REALTIME_APP_ID`/`CF_REALTIME_APP_SECRET` (SFU; unset ⇒ mesh), release-publish secret for CI uploads. Worker vars: `PUBLIC_API_URL` (frozen, Rule 7). Bindings in `wrangler.toml` are frozen (Rule 7): `DB`→`nchat-db`, `MEDIA`→`nchat-media`, `BACKUPS`→`nchat-backups`, `REALTIME`→`RealtimeRoom` (tag `v1`). Android: `NCHAT_API_BASE` build-time (empty on `main` fails the release gate; on branches builds a MissingServer APK). Rust-only: `NCHAT_SECRET`, `NCHAT_DATA_DIR`, `NCHAT_CORS_ORIGINS`, `NCHAT_TRUSTED_PROXIES`, `NCHAT_ADMIN_EMAIL`, `NCHAT_PBKDF2_ITERATIONS`, `NCHAT_MEDIA_PUBLIC`. Signing: `.github/nchat-demo-keystore.b64` + demo password in workflow (open rotation, §2 item 3).

## Build, test, deploy, rollback

- **Deploy = merge to `main`** for `worker/` (Cloudflare Workers Builds; Rule 6 incl. the 20-commit trap). Verify the `Workers Builds: nchat-friends` check on the merge commit — agents see the check, never the build log. Agents never run `wrangler deploy`/remote D1/secret commands (Rule 8); DB changes are SQL blocks for the owner to paste in the D1 console, one statement per block, idempotent where possible, + one check query.
- **Android CI** (`build-apk.yaml`, path-filtered): JDK 17/Gradle 8.2/SDK 34 → Python release-verification tests (`.github/scripts/test_*.py`) → `:app:testDebugUnitTest` → `assembleRelease` → `apksigner verify` + `verify_release_apk.py` (package/version/tag/pinned cert) → on `main`: publish release + upload APK to Worker/R2 updater. Version bumps change `app/build.gradle` **and** `version.json` together, only on the owner's word (Rule 13). Doc-only merges: expect no checks (path filters) — do not mistake silence for failure, and do not raise emulator timeouts to buy time (workflow arithmetic is test-enforced).
- **Worker CI** (`worker.yml`): `npm ci`, `npm audit --omit=dev`, typecheck, Vitest (standard + realtime configs). Agents may run locally: `npm ci`, `npm run typecheck`, `npm test`, `wrangler deploy --dry-run`.
- **Emulator CI** (`android-device-tests.yaml`): API 24 + 34, `target: default` on private-repo 2-core runners; failures leave logs via the job's own commits/notices.
- **Rollback:** Worker — dashboard → Deployments → roll back to previous version (fastest; verify `/health` after). Code — `git revert` the specific commit on the work branch (never force-push shared history). DB — forward-only additive migrations; take a backup first, test on a copy; there is no automatic down-migration. APK — same signing cert always; revert version files together and publish a fixed newer version (installed apps cannot be forced back). Secrets — rotating `JWT_SECRET` invalidates all tokens (Chapter 3). Caches — sign-out clears account JSON caches; never delete pending outbox data to “fix” a sync bug.

---
# Part IV — Decisions (ADR 001–032, condensed; superseded ones say so)

| ADR | Decision | Status |
|---|---|---|
| 001 | Preserve the Kotlin/Compose project and package `com.nchat.app`; no template replacement | Standing |
| 002 | Two wire-compatible backends kept separate; drift resolved explicitly, never assumed fixed | Superseded in practice by 026/027 (Worker is the backend) |
| 003 | Backend address is build-time `BuildConfig.NCHAT_API_BASE`; no runtime server switcher | Standing |
| 004 | snake_case JSON, existing wrappers/status codes, `client_message_id` idempotency are the contract | Standing |
| 005 | Server DB is source of truth; local caches/outbox are fast copies | Standing |
| 006 | No FCM; foreground socket service instead | Standing (Rule 13: no FCM) |
| 007 | Media private by default with audience checks | Done on Worker (Phase 1) + Rust |
| 008 | 1:1 P2P+TURN; group mesh, SFU when secret-gated | Evolved: SFU path built (Ch. 10) |
| 009 | No E2EE until a protocol project | **Superseded** by the E2EE program (Ch. 5) |
| 010 | PBKDF2 100k retained (Worker CPU ceiling); stored-prefix upgrade path exists | Standing; raise only with the old-§27 plan |
| 011 | Static backgrounds, no tab cross-fade/heavy row animations | Standing (low-end devices) |
| 012 | Public demo signing key retained for update compatibility | Standing until a migration plan (§2 item 3) |
| 013 | CI is source of truth when local toolchains are unavailable | Standing |
| 014 | One central memory file (`agent.md`); no competing status docs | Standing (now via `AGENTS.md` pointer) |
| 015 | Drafts/stars/pins/archive/wallpaper are device-local by design | Standing |
| 016 | Updates stay optional; “Not now” kept (owner, 2026-11-10) | Standing |
| 017 | Merge Phase 1 branch only when all of Phase 1 finished (owner) | Superseded by 019, then by events (Ch. 2–4) |
| 018 | Sign-in limited per account as well as per address | Standing (Worker + Rust) |
| 019 | Phase 1 finished in this repo alone, then merged (owner, 2026-11-10) | Superseded by 026/027 |
| 020 | Other users' e-mail/admin flags are not sent (owner) | Standing (both backends) |
| 021 | Rate-limit client key is the connection peer; forwarding headers trusted only per stated proxy count | Standing (Rust design; Worker uses `CF-Connecting-IP`) |
| 022 | Admin is a stored role; `NCHAT_ADMIN_EMAIL` only assigns it at start-up | Standing |
| 023 | Media access = union over every place mentioning the file, under its exact key; store only addresses the sender can open | Standing (trusted references, 0006) |
| 024 | CORS closed unless origins listed | Standing (Worker emits none by default) |
| 025 | Non-media files served as downloads with `nosniff`, never inline with declared type | Standing |
| 026 | All work in `NChat-kotlin`; backend code lives in `worker/` (owner, 2026-11-11) | Standing (§0 rule 1) |
| 027 | The Worker is the backend; `server/` gets no work unless owner asks (2026-11-11) | Standing (§0 rules 2–3) |
| 028 | Backend move = plain copy with source commit recorded, not history import | Done (`616a9e6`) |
| 029 | Old `worker/` guides not carried over; this file is the one document | Standing |
| 030 | Worker keeps the name `nchat-friends` (owner, 2026-11-11) | Standing (§0 rule 7) |
| 031 | Cloudflare's own build deploys on merges to `main` touching `worker/**` | Standing (§0 rule 6, incl. 20-commit trap) |
| 032 | `worker/` has one short README next to `wrangler.toml` | Standing |

**Owner's standing product decisions** (do not reopen — §0 rule 13): one phone per account, no linked devices; battery prompt unchanged; version raised only on the owner's word; QR code and manual backup stay, no automatic cloud backup.

---

# Appendix — Milestones and evidence

**Version flow (release → what it proved):** 1.0.74 last pre-audit release → **1.0.75** updater repair + Rust Phase 1 (PR #89; protected no user — Ch. 2) → **1.0.76** deploy-day incident follow-ups → **1.0.77** Phase 1 residuals fixed (PR #96) → **1.0.78 (86)** first E2EE release offered to all (PRs #98/#100/#101/#102; raised untested on owner's word) → **1.0.79** Worker/R2 updater (repo then made private) → 1.0.80–81 everyday rounds → **1.0.82–1.0.89** calling saga (Ch. 9; WebRTC pinned 125.x at 1.0.89) → **1.0.90** call quality/adaptive/background/group work → **1.0.91 (99)** status audiences/flow + archived chats (2026-12-05). Full per-version detail lives in the git history of this file (see preservation note at the top).

**Evidence milestones (command → result):** Phase 0 baseline merged PR #87 (`a867fdd`, checks green); Rust Phase 1 red→green runs `42790409920` → `42794684951`; first Cloudflare build from this repo `c2b3e7c` success 2026-11-11 17:47 UTC; Worker Phase 1 PR #93 `b0cf659e` checks green 2026-11-23 03:16 UTC + live probes; incident fix red `319d651` → green `8718981`; PR #98 merged 2026-11-24 (backend 18:29 UTC); owner phone test “everything worked” 2026-11-25; PR #101 merge deployed backend + 1.0.78 released 2026-11-27; `gh release view nchat-v1.0.91` published 2026-12-05T06:04:59Z; checks on `beb77d0` all success; PR #130 merged 2026-12-05 (`302806a`, docs-only, no checks ran, backend not deployed). The exhaustive per-commit evidence log of the previous file version is in git history (`beb77d0:agent.md` §36) and is not repeated here.

**External references:** competitor facts in the previous §0.2 table (fact-checked 2026-11-29) are preserved in git history and must be re-verified live before any new comparison (§0 Rule 16.3) — they are deliberately not carried forward as current truth. Cloudflare Workers Builds / D1 / R2 / Durable Objects (Hibernation) / Realtime pricing and limits: official Cloudflare docs, re-check before relying on §1 figures for a new design.

## Appendix B — Master Prompt vs code on `main`: explicit comparison (2026-12-05)

Compared section by section against `NChat_Master_Prompt.txt` and the code at `885a78e` (app 1.0.91). Verdicts: ✅ done · 🟡 partial · 🔀 built differently by owner choice. **Owner decisions recorded 2026-12-05 (asked before editing):** multi-device + real push → future roadmap, not built now, $0-gated; account system → email-only, leave as-is (no phone/OTP, password-reset or session-list roadmap); all other unfinished items → §2 roadmap items 12–19.

| Master Prompt area | Verdict | Evidence / gap |
|---|---|---|
| §2 Non-negotiable rules | ✅ Followed | Preserve-project, evidence-first, no fabricated completion (status vocabulary, red→green) |
| §3 Discover & map first | ✅ Done | Phase 0 audit 2026-11-09 (archive: old §§1–8) |
| §4 Permanent memory file | ✅ Done, improved | Created per prescribed 36 sections; restructured to flow 2026-12-05 + verbatim archive |
| §5 Competitor parity (6 apps) | ✅ Analysed, selective | Matrix fact-checked 2026-11-29 (archive); owner/$0 priorities chose what was built. No channels/communities, bots, payments, servers — deliberately out |
| §6A Onboarding | 🟡 Partial | Auth/profile-setup screens exist; no splash/welcome, privacy-policy or terms screens → roadmap item 17 |
| §6B Registration (phone/OTP) | 🔀 Email-only by owner decision | Email+password, username choice + 7-day change, defaults ✓; OTP/phone ✗ declined for now (item 7) |
| §6C Login/sessions | ✅ Core | Sessions, 15-min access + rotating refresh ✓; device list UI ✗ (leave-as-is, item 7) |
| §6D Profile | ✅ Done | Photo/name/username/bio, all 6 privacy controls backend-enforced, block/mute ✓ |
| §6E Home screen | ✅ Done | Chat list, unread, previews, pin/archive/mute, groups, search, states ✓ |
| §6F Contacts/friends | 🟡 Mostly | Requests lifecycle, username search, deleted/not-found ✓; contact sync ✗ → item 16; phone search N/A (email identity) |
| §6G 1:1 messaging | ✅ Done | Idempotency, sent/delivered/read (0010), typing, reply/forward/edit/delete, reactions, media, offline queue/retry ✓; link previews ✗ → item 13 |
| §6H Advanced chat | 🟡 Mostly | Star/pin/quote/react/search-in-chat/archive/mute/clear ✓; edit history ✗, report ✗, export ✗ → items 13–14 |
| §6I Groups | 🟡 Core done | Server-enforced admin/member roles, add/remove/leave, mute, replies/reactions/media ✓; invite links, join requests, ownership transfer, announcements ✗ → item 12 |
| §6J Media/files | 🟡 Core done | Capture/gallery, compression, thumbnails, transcode, progress/retry, private audience access, cleanup ✓; quotas/duplicates ✗ → item 15; R2 rollback ✗ → item 1 |
| §6K Voice messages | ✅ Done | Record/pause/resume/cancel/preview, seek/speed/waveform, interruption handling ✓ |
| §6L Calls | 🟡 Built, unverified on phone | Lifecycle, TURN/STUN, busy/offline verdict, history, quality rows (0012), SFU path ✓; real-device verification incomplete (Ch. 9–10) → item 4 |
| §6M Status | ✅ Done | Text/photo/video, expiry, backend privacy incl. custom audiences (0015), viewers, mute ✓ |
| §6N Search | 🟡 Partial | User/username/conversation/in-chat ✓; server message search + history ✗ → item 13 |
| §6O Notifications | 🔀 Local-only by owner choice | Local notifications/channels/prefs/deep links ✓; FCM/push tokens/killed-app wake ✗ → future roadmap ($0-gated). Never claimed as push ✓ |
| §6P Privacy/security settings | 🟡 Mostly | Block, 6 controls, deletion tombstone ✓; group-add permission, session mgmt, 2-step, login alerts, report ✗ → items 7 (leave-as-is), 12, 14 |
| §6Q E2EE | ✅ Core, 🔀 single-device | P-256 X3DH + Double Ratchet, group sender keys, rotation, safety numbers/QR, sealed attachments, encrypted backup ✓; device keys/linking/multi-device ✗ → future roadmap |
| §6R Logout/re-entry | ✅ Done (owner's way) | Revoke/invalidate/disconnect ✓, Keep/Erase logout ✓, re-login sync ✓; second-device login ✗ by design |
| §7 Realtime | 🟡 Mostly | Fail-closed rooms, presence/typing/receipts, reconnect, Hibernation ✓; missed-event cursor ✗ → §2 item 5 |
| §8 Backend/database | 🟡 Mostly | Indexes/FK/unique/idempotency, additive migrations, encrypted backups + restore test ✓; migration runner ✗ → items 2, 18; audit logs ✗ → item 18 |
| §9 Security findings 1–10 | ✅ 8 fixed, 2 partial | 1 media ✓ 2 rooms ✓ 3 persist-then-broadcast ✓ (cursor remains) 4 groups ✓ 5 status ✓ 6 views ✓ 7 reactions ✓ 9 SFU built ✓; partial: 8 PBKDF2 100k (→ item 19), 10 migration scripts (→ item 2) |
| §10 Android quality | 🟡 Mostly | Dark+light ✓, offline startup, caches, deep links ✓; measured startup/battery/memory ✗, accessibility audit ✗, tablet/foldable ✗ → item 18 |
| §11 Offline/multi-device | ✅ / 🔀 | Offline-first tested ✓; multi-device ✗ owner-deferred → future roadmap |
| §12 Performance/scale | 🟡 Partial | Call quality measured, free-tier headroom tracked, no unevidenced capacity claims ✓; load tests ✗ → item 18 |
| §13 Testing | 🟡 Strong, incomplete | 616 unit + ~280 Worker + emulator suite + security scenario ✓; UI tests thin (4), performance tests ✗, OTP/multi-device journeys N/A by owner decisions → item 18 |
| §14 Phases 0–11 order | 🟡 Mostly in order | 0✅ 1✅ (env sign-off remains, §0 Rule 5) 2🔀 email-only 3✅ (cursor remains) 4✅ core 5✅ 6🔀 local-not-push 7🟡 built/unverified 8✅ 9✅ core (pulled early by owner) 10🟡 11🟡 (backups/restore/deploy/rollback ✓; monitoring/load ✗ → item 18) |
| §§15–20 Process/DoD/honest reporting | ✅ Followed | One memory file, handovers, evidence rule. One recorded exception: 1.0.78 raised before phone testing, on the owner's word (Ch. 6) |

**Remaining work from the Prompt (roadmap §2):** items 1–6, 8–19 as listed there, plus the $0-gated future pair (multi-device, real push). Account lifecycle (phone/OTP, password reset, e-mail verification, 2FA, session list) is **not** roadmap — owner decision 2026-12-05 to leave as-is (item 7).
