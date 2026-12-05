# AGENTS.md — start here

This repository's single source of truth is **`agent.md`** (lowercase, repo root): the permanent engineering memory for NChat. This `AGENTS.md` exists because many agent tools look for the standard uppercase name first. It contains no rules of its own — everything below is a pointer into `agent.md`.

**Before changing anything:**

1. Read `agent.md` **§0 Direction** (top of the file). It outranks everything else in that file.
2. Read **§1 Where things stand today** and **§2 What is still open** (immediately after §0).
3. Read the **Part II story chapter** relevant to your task (chapters run from the inherited project to today, newest last), and consult **Part III reference** / **Part IV decisions** for the area you are touching. Historical detail is preserved verbatim in `docs/agent-history-archive.md` (the pre-restructure file) — consult it only when investigating history, never as current truth.
4. Verify claims against the live code (`app/`, `worker/`, `worker/migrations/`, `.github/workflows/`, `version.json`, `app/build.gradle`) before trusting older detail.
5. Follow `agent.md` §0, in particular: work only in this repository; “the backend” means `worker/`; a merge to `main` that touches `worker/` deploys to every user; the $0 budget; and plain-language replies to the owner.

Do not read all of `agent.md` by default — the tiered order above replaces the old “read the entire file” instruction. If anything here disagrees with `agent.md` §0, `agent.md` §0 wins.
