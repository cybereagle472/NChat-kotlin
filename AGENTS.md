# AGENTS.md — start here

This repository's single source of truth is **`agent.md`** (lowercase, repo root): the permanent engineering memory for NChat. This `AGENTS.md` exists because many agent tools look for the standard uppercase name first. It contains no rules of its own — everything below is a pointer into `agent.md`.

**Before changing anything:**

1. Read `agent.md` **§0, §0.1 and §0.2** (top of the file, roughly the first 145 lines). They outrank everything else in that file.
2. Read the **latest dated entries at the end** of `agent.md`. The file is append-only, so the newest work is at the bottom.
3. Read §§1–36 and the middle of the chronological log only when investigating history. Do not read all ~3,900 lines by default.
4. Verify claims against the live code (`app/`, `worker/`, `worker/migrations/`, `.github/workflows/`, `version.json`, `app/build.gradle`) before trusting older sections.
5. Follow `agent.md` §0, in particular: work only in this repository; “the backend” means `worker/`; a merge to `main` that touches `worker/` deploys to every user; the $0 budget; and plain-language replies to the owner.

If anything here disagrees with `agent.md` §0, `agent.md` §0 wins.
