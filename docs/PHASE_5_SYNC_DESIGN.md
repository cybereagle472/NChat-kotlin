# Phase 5 — background sync, designed and not built

This is the written design only, as agreed: **no code, no schema change, no backend change**.
Phases 1–4 and 2b are implemented and tested; this document is what would come next if it were
approved, written now so the pieces that already exist (and the decisions inside them) are
consistent with it.

## What the problem is, precisely

Everything the app keeps is now durable and per account: chats, messages, the friend graph,
groups, drafts, stars, pins, the archive, the outbox, read marks, the own profile, avatars, the
call list, per-chat timers. What is still missing is the *seam* between "what this phone has"
and "what the server has":

1. **No cursor.** A refresh asks for the whole list and replaces it. On a large account that is
   one big answer every time the app comes forward, and there is no way to ask "what changed
   since the last time I spoke to you".
2. **No instruction on a diff.** Replacing a list is safe but expensive, and it is *not* safe for
   the stores that hold local-only fields (a draft typed on this phone, a star set here, a read
   mark, a message still in the outbox).
3. **No bounded retry.** A refresh that fails is simply retried on the next `refresh()`; there is
   no backoff, no ceiling, and nothing that survives a restart — so a phone in a tunnel either
   hammers or gives up depending on which screen is open.
4. **No owner-scoped purge on switch.** Erase is owner-scoped (each store takes an `ownerId`),
   but a *switch* — sign out without erase, sign in as somebody else — relies on every reader
   asking for the right owner. That works today because every store is keyed by owner; the
   design below makes that a rule with one test rather than a habit in twelve places.

Nothing in the current implementation depends on the fixes; they are refinements of cost and
robustness, not of correctness.

## The design

### 1. Cursors, per collection

Each collection gets one row of state, per account:

| collection | cursor | meaning |
| --- | --- | --- |
| chats | `updated_at` of the newest row seen | "give me chats changed after this" |
| groups | same | |
| call history | `created_at` of the newest row seen | |
| messages (per chat) | newest server id (already held as `olderCursor`) | paging already works |

The cursor is stored **beside the data it describes**, in the same sealed file, so they can never
disagree: a cursor without its data would skip rows, data without its cursor would re-fetch
everything.

The backend would need an optional `?since=` on `GET /chats`, `GET /groups`, `GET /calls`
returning rows with `updated_at > since` plus `deleted: [ids]`. **That is a backend change and is
not proposed here** — until it exists, the client-side half below is worth nothing, which is why
this phase is design-only.

### 2. Diff-apply, with the local-only fields protected

Applying a fetched list is not `_value = fetched`. The rule, for every collection:

```
for each fetched row:      upsert by id, server fields win, local-only fields kept
for each local row absent: if it is not local-only, remove it; if it is, keep it
```

"Local-only" is an explicit list, not a judgement made per call site:

| store | field | why it must never be overwritten by a refresh |
| --- | --- | --- |
| drafts | the text | typed here, not on the server |
| stars | starred ids | a per-phone preference today |
| pins / archive | ids | same |
| outbox | pending messages | the server has never seen them |
| read marks | last-read instant | a read the server has not been told about |
| avatars | stored bytes | keyed by URL; a refresh cannot invalidate the key |

Anything else — name, avatar URL, unread count, last message — is server-owned and may be
replaced. The already-shipped `unreadAfterLocalRead` is the model: the server's number, reduced
by what this phone knows, never increased by it.

### 3. Idempotent apply

Every apply is written so that applying the same payload twice changes nothing:

- upsert by id, never append;
- timestamps compared, not replaced (`if (row.updatedAt >= local.updatedAt)`);
- deleted ids removed by id, and removal of an already-absent id is a no-op;
- the cursor is written **after** the data, in the same file, so a crash between the two re-fetches
  rather than skips.

This matters because the three ways data arrives — the socket, a pull, and the retry of a pull
that appeared to fail — all deliver the same rows.

### 4. Bounded retry

One policy, in `core/util`, tested like `RetryPolicy` already is:

- exponential backoff: 2 s, 8 s, 30 s, 2 min, 10 min, then every 15 min;
- a cap of six attempts per collection per app run, and a persisted attempt count so a restart
  does not begin again at 2 s;
- retry is **only** for reads. Writes already have the outbox, with its own ceiling of five tries
  and an explicit failed state the row shows;
- a successful apply resets the count;
- while offline (`NetworkMonitor`), no attempt is made at all — the next online transition is the
  trigger, which is cheaper than a timer that fires into a tunnel.

### 5. Owner-scoped wipe, and the switch

`eraseLocalState` already removes every store for the leaving owner. A **switch** (no erase) must
not: the stores are keyed by owner, so the previous account's data stays sealed for it and is
unreadable to the new one. The rule to hold this: every store takes `ownerId` on every call and
none caches it; a single test enumerates the stores and asserts each one returns nothing for a
different owner. That test does not exist yet and is the first thing to write if this phase is
approved.

### 6. What is explicitly out of scope

- No E2EE change of any kind: cursors and diffs describe *metadata*; message bodies stay sealed
  and are opened only on this phone.
- No change to the outbox's guarantees, and no server-side migration.
- No change to what the user sees: this phase is invisible by design — the same screens, with
  less traffic and no empty lists.

## What would have to be approved first

1. `?since=` on the three list endpoints (backend), with `deleted` ids in the answer.
2. The local-only field list above, as a reviewable table rather than a code comment.
3. The retry ceiling (six per run, the ladder above) — a product decision about how long the app
   keeps trying before a list is simply "as of last time".

Until those are approved, nothing in this document is implemented, and the app keeps behaving
exactly as it does today.
