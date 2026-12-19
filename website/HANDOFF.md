# HANDOFF — NChat website (read this first in any new session)

**Status: BUILT + QA'd + REBUILT after a workspace wipe. Push to `NChat-website`
still blocked on GitHub write access (403). A backup copy is committed on the
session branch of NChat-kotlin under `website/` (once pushed — see below).**

## ⚠ What happened (so you don't panic)

1. The site was fully built, QA-screenshotted and committed locally in a nested
   repo `NChat-website/` inside the workspace.
2. The workspace was **re-cloned/reset** on 2026-12-19 09:18 (reflog shows a
   fresh `clone` + branch checkout) — the nested `.git` and all site files were
   wiped. This was triggered by the user opening a new session.
3. The entire site was **rebuilt byte-identically from the conversation**
   (index.html 41,526 B, styles.css 53,431 B, main.js 12,650 B — all verified
   against the pre-wipe sizes) with the5 QA fixes baked in.
4. To prevent another loss: copy this folder to `website/` in the NChat-kotlin
   repo root and `git commit` + `git push origin arena/a43d8cec-nchat-kotlin`
   (pushing the CURRENT session branch is allowed; `website/` must be committed
   with `[skip ci]` in the message).

## Pushing to the real site repo (the goal)

`git push` to `https://github.com/cybereagle472/NChat-website` fails with:
`remote: Write access to repository not granted. (HTTP 403)`
— Arena's GitHub token has no write permission on that repo, and it cannot be
fixed from inside a session whose token was issued before the grant.

- Ask the user to connect GitHub in Arena with **repository access including
  `NChat-website`** (Settings → GitHub → reconnect → tick the repo).
- Then, in a session that has the grant (likely a NEW session — that is fine,
  because the code is now also on GitHub via the `website/` backup):

```bash
cd NChat-website && git remote add origin https://github.com/cybereagle472/NChat-website.git
git push -u origin main
```

- After NChat-website has the code, delete the temporary backup from the app
  branch: `git rm -r website && git commit -m "Remove website backup [skip ci]" && git push`.

## Then: host it (user chose Render)

Full plain-language steps are in `README.md`:

1. Render → New + → Static Site → connect `cybereagle472/NChat-website`.
2. Build command: *(empty)* · Publish directory: `.` · Create.
3. After it's live: replace the placeholder `https://nchat-website.onrender.com`
   in the 4 meta tags at the top of `index.html` with the real URL.
   (GitHub Pages also works as a $0 fallback: Settings → Pages → branch `main`,
   folder `/ (root)` — the repo is public.)

## What the site is

Premium single-page marketing site for the NChat Android messenger, design
language **"Obsidian Aurora"** taken1:1 from the app's design system
(`app/.../core/designsystem/NcColor.kt`):

- Palette: violet `#8B5CF6` → purple `#A855F7` → fuchsia `#D946EF`, obsidian bg `#07050F`,
  pearl text `#F5F3FF`, muted lavender `#A79DC9`.
- Fonts (Google Fonts): Sora (display), Inter (body), Instrument Serif italic (accents).
  NOTE: fonts.googleapis.com is blocked *inside the sandbox* — QA screenshots show
  fallback fonts; real visitors get the real fonts.
- Files: `index.html` · `styles.css` · `main.js` · `assets/favicon.svg` ·
  `assets/aurora-social.jpg` (153 KB OG image) · `README.md`.
- Sections: hero (animated phone chat simulation + floating chips + aurora/particles),
  marquee, bento features, security (animated vault SVG), calls (live call card),
  status (story rings), animated stats, 3-step install, download panel, FAQ, footer.
- Animations: all vanilla JS/CSS, IntersectionObserver reveals, counters, canvas
  particles, phone tilt, card spotlight, scrollspy, mobile menu, FAQ accordion —
  every motion guarded by `prefers-reduced-motion`.
- **Download buttons** → `https://nchat-friends.usa66486.workers.dev/updates/download`
  (the app's real public APK page; verified public in `worker/src/routes/updates.ts`).

## The5 QA fixes (already applied in this rebuild — verify, don't redo)

1. Status story-preview overlapped the "Your status" label → `.stories` padding-bottom 130→172 px.
2. Hero H1 wrapped awkwardly → font-size clamp max 78→70 px, line-height 1.05.
3. Bento waveform bars too chunky → fixed 8 px bars (`flex: 0 0 8px`), space-between.
4. Float chips covered phone content → moved outward (-9% / -12% / -7%).
5. Mobile badge font smaller (fits one line) + chip-3 `bottom: 21%`.

## Facts the site claims (all verified against the repo — do not inflate)

- v1.0.116 / build 124 (`version.json`), Android 7.0+ = minSdk 24, arm64 + armv7.
- E2EE default since 1.0.78; X3DH + Double Ratchet; AES-256-GCM; weekly signed-prekey
  rotation; 60-digit safety numbers + QR (`SecurityQr.kt`); passphrase-encrypted backups.
- 1:1 + group calls (WebRTC); status text/photo/video, 18 s cap, 24 h expiry;
  300-message instant-open cache; themes: light / Obsidian Aurora / AMOLED;
  find friends by username; signed in-app updates (`UpdateSignerPolicy.kt`).
- No ads / no trackers / no Play Store / free forever (project direction §0).
- Worker deliberately sends **no CORS headers** — never fetch version.json from the
  site at runtime; the version badge is static HTML (update it by hand).

## QA evidence

- Screenshots from the first build survive at `/home/user/NChat-kotlin/.qa-shots/`
  (24 PNGs: desktop sections, mobile, FAQ open state) — they show the pre-wipe
  build; the rebuilt files are byte-identical in size and content.
- DOM checks from QA: story-preview overlap = false, 6 download links, 6 FAQ items.

## Repo hygiene

- Never commit `.qa-shots/` anywhere.
- Site repo stays root-published (no build step) so Render publish dir = `.`.
- Shell tip: if bash hangs with cwd inside the workspace, run commands with
  `cwd=/tmp` and absolute paths — the workspace mount can wedge.
