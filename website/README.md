# NChat — Official Website 🌌

The premium landing page for **NChat**, a private messenger for Android with
end-to-end encryption on by default.

- **Design:** "Obsidian Aurora" — the same glassmorphism language as the NChat app
  (deep obsidian surfaces, violet → purple → fuchsia aurora gradients, frosted-glass cards).
- **Stack:** Plain HTML, CSS and JavaScript. No build step, no frameworks, no dependencies.
- **Animations:** aurora orbs, particles, phone chat simulation, scroll reveals,
  animated counters, spotlight cards, story rings, FAQ accordion — all vanilla,
  all respecting `prefers-reduced-motion`.

## Files

| File | Purpose |
|------|---------|
| `index.html` | The whole single-page site |
| `styles.css` | All styling (design tokens at the top) |
| `main.js` | All interactions and animations |
| `assets/favicon.svg` | App-icon replica (chat bubble on violet) |
| `assets/aurora-social.jpg` | Social-share (Open Graph) artwork |

---

## 🚀 Deploy on Render (recommended — the owner's choice)

Render hosts this for **free** as a *Static Site*.

### Steps (works from a phone too)

1. Put this repository on GitHub (it is `cybereagle472/NChat-website`).
2. Open **[render.com](https://render.com)** → sign in with GitHub → **New +** → **Static Site**.
3. Connect the `NChat-website` repository and click **Connect**.
4. Fill in:
   - **Name:** `nchat-website` (this becomes your URL: `https://nchat-website.onrender.com`)
   - **Build Command:** *(leave it empty)*
   - **Publish Directory:** `.`
5. Click **Create Static Site**. Render builds and publishes in seconds.
6. Done — your site is live. 🎉

### After it is live — two tiny fixes

1. **Share preview:** in `index.html`, replace every `https://nchat-website.onrender.com`
   with your real Render URL (there are 4 meta tags near the top: `og:image`, `og:url`,
   `twitter:image`).
2. **Version badge:** the site shows `v1.0.116` in two places (hero badge and the
   download panel). Update both when a new app version ships.

## ⬇️ The Download button

Every **Download** button points at the app's real, public download page:

```
https://nchat-friends.usa66486.workers.dev/updates/download
```

That page is served by the NChat backend from R2 and always shows the latest
signed APK with its release notes. To change the target, search-and-replace that
URL in `index.html` (it appears in the nav, hero, download panel, final CTA and footer).

## 🅰️ Alternative: GitHub Pages (also $0)

If you ever prefer GitHub Pages instead of Render:

1. In the GitHub app: open the `NChat-website` repository → **Settings → Pages**.
2. **Source:** Deploy from a branch → **Branch:** `main` → **Folder:** `/ (root)` → **Save**.
3. The site appears at `https://cybereagle472.github.io/NChat-website/`
   (a public repository is required for Pages on the Free plan — this repo is public ✓).

## 🎨 Design reference — matching the app

Colours are lifted straight from the app's design system
(`app/.../core/designsystem/NcColor.kt`):

| Token | Value |
|-------|-------|
| Brand violet | `#8B5CF6` |
| Purple | `#A855F7` |
| Fuchsia | `#D946EF` |
| Obsidian background | `#07050F` |
| Obsidian panel | `#110A26` |
| Pearl text | `#F5F3FF` |
| Frosted lilac | `#DDD6FE` |
| Muted lavender | `#A79DC9` |

Fonts: **Sora** (display), **Inter** (body), **Instrument Serif** italic (accents).

## ✅ Fact-check — where every claim comes from

The site only states things that are true of the app today:

- Version badge `v1.0.116 · build 124` — `version.json` / `app/build.gradle`
- Android 7.0+ (minSdk 24), arm64 + 32-bit — `app/build.gradle`
- E2EE by default (since 1.0.78), X3DH + Double Ratchet, AES-256-GCM,
  weekly signed-prekey rotation, safety numbers + QR — `agent.md` Part III
- Group calls / WebRTC — `agent.md` chapters 9–10
- 18-second video status, 24 h expiry — status release notes + `agent.md` ch. 18
- 300-message instant-open cache — `agent.md` one-page orientation
- No ads / no trackers / no Play Store / free forever — project direction §0
- Signed updates verified in-app — `UpdateSignerPolicy.kt`
