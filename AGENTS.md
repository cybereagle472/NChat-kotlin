# AGENTS.md — start here

This repository's single source of truth is **`agent.md`** (lowercase, repo root): the permanent engineering memory for NChat. This `AGENTS.md` exists because many agent tools look for the standard uppercase name first. It contains no rules of its own — everything below is a pointer into `agent.md`.

**Before changing anything:**

1. Read `agent.md` **§0 Direction** (top of the file, Rules 1–16). It outranks everything else in that file.
2. Read **§1 Where things stand today** and **§2 What is still open** (immediately after §0), then **Chapter 18** (the active permission-gated recovery ledger: which package is approved, which files it may touch, and whether merge / D1 SQL / version raise have separate owner approval).
3. Read the **Part II story chapter** relevant to your task (Chapters 1–18 run oldest to newest; Chapters 17–18 explain the Dec 10 history split between `main` at `f22a772e` / `1.0.109` and PRs #130–#153), and consult **Part III reference** / **Part IV decisions** for the area you are touching. Historical append-only snapshots (`f22a772e:agent.md` verbatim, plus PR #130's pre-restructure §0 refresh and tail) are preserved in `docs/agent-history-archive.md` — consult that archive only when investigating history, never as current truth.
4. Verify claims against the live code (`app/`, `worker/`, `worker/migrations/`, `.github/workflows/`, `version.json`, `app/build.gradle`) before trusting older detail. Work built on the PR #132–#153 line is **not** in `main` unless Chapter 18 says it has been recovered and merged.
5. Follow `agent.md` §0 and ADR-033/034: work only in this repository; “the backend” means `worker/`; a merge to `main` that touches `worker/` — or brings ≥20 commits — deploys to every user; ask the owner's permission per work package before editing, separately before merging, before any live D1 SQL, and before any version raise; strict $0 budget; plain-language short replies to the phone-only owner with at most one question and no terminal commands.

Do not read all of `agent.md` by default — the tiered order above replaces the old “read the entire file” instruction. If anything here disagrees with `agent.md` §0, `agent.md` §0 wins.
