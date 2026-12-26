# Phase 5 — incremental sync: foundation built, transport not

**Status, in one line:** the *client-side* half of Phase 5 exists in the app as a tested, **dormant**
foundation. No request carries a cursor, no screen consumes any of it, and nothing about the app's
behaviour has changed. The backend half is not built and is not approved.

| piece | state |
| --- | --- |
| `core/util/SyncPolicy.kt` — when a retry may happen | implemented, tested, dormant |
| `core/util/SyncMerge.kt` — folding an answer into local rows | implemented, tested, dormant |
| `data/local/SyncStateStore.kt` — per-account cursor and retry state | implemented, tested, dormant |
| `PhoneFiles` — erasing that state with the account | implemented, tested |
| `?since=` on `GET /chats`, `GET /groups`, `GET /calls` | **not built** |
| Delta answers carrying `deleted: [ids]` | **not built** |
| Any wiring: a caller, a worker, a timer, a screen | **not built by design** |
| Android/Gradle compilation of the new code | **not verified in this environment** (see §7) |

The earlier version of this document described a design with no code behind it. This revision
describes what is now on disk, and marks everything else as a future requirement.

## What the problem is, precisely

Everything the app keeps is durable and per account: chats, messages, the friend graph, groups,
drafts, stars, pins, the archive, the outbox, read marks, the own profile, avatars, the call list,
per-chat timers. What was missing is the *seam* between "what this phone has" and "what the server
has":

1. **No cursor.** A refresh asks for the whole list and replaces it. On a large account that is one
   big answer every time the app comes forward, and there is no way to say "what changed since the
   last time I spoke to you".
2. **No instruction on a diff.** Replacing a list is safe but expensive, and it is *not* safe for the
   stores that hold local-only fields (a draft typed here, a star set here, a read mark, a message
   still in the outbox).
3. **No bounded retry.** A refresh that fails is retried by whichever screen asks next: no backoff,
   no ceiling, nothing that survives a restart.
4. **No owner-scoped purge on switch.** Erase is owner-scoped, but a *switch* — sign out without
   erase, sign in as somebody else — relies on every reader asking for the right owner.

Points 1 and 2 need the server and remain Phase 6. Points 3 and 4 are now decided, written and
tested in the three files above; they are still not *used* by anything.

## 1. Cursors, per collection

One row of state per collection, per account, as `SyncCursor(value: String, recordedAtMillis: Long)`:

| collection | cursor | meaning |
| --- | --- | --- |
| chats | `updated_at` of the newest row seen | "give me chats changed after this" |
| groups | same | |
| calls | `created_at` of the newest row seen | |
| messages (per chat) | newest server id (already held as `olderCursor`) | paging already works; **not** part of this store |

`recordedAtMillis` is the server instant the cursor describes, when the answer states one. It is
what lets a cursor that would move **backwards** be refused: with both instants known, an answer
that arrives late and describes an older window does not rewind the collection. When either instant
is unknown there is nothing to compare, so the cursor is taken and the newest *known* instant is
kept rather than lost.

### Where it lives: a separate sealed file

The cursor is **not** stored beside the data it describes. It lives in its own sealed file:

```
files/sync-state/<ownerId>.json          sealed for the place "sync-state:<ownerId>"
```

The sealing is the existing machinery, unchanged: `LocalFiles` + `LocalSeal`, with the place
authenticated as associated data. Another account's key cannot open the file; a file copied into
another place does not open; an owner id stored *inside* the file is checked again on read.

The earlier design argued for cursor-beside-data ("the same sealed file, so they can never
disagree"). That was abandoned for this phase because joining the two would change cache formats
that are already shipped and frozen. What replaces it is a weaker but honest contract.

### The two-file crash-recovery contract

The rows and the cursor are two sealed files, written one after the other. They cannot be committed
in one transaction, so the ordering is what makes an interrupted sync safe:

1. The caller fetches a page, applies it, and **writes the rows first**.
2. Only then does it record the success, passing the real result of that write as `dataWritten`.
3. `SyncStateStore` refuses to advance a cursor unless `dataWritten` is `true` — and when it is
   `false`, the attempt is recorded as a **failure** (cursor untouched, ladder one step further), so
   a fetch that never landed widens the backoff instead of retrying in a tight loop.

What a crash between the two writes therefore produces:

| crash after | state on disk | next sync |
| --- | --- | --- |
| rows written, cursor not | rows present, old cursor | asks for the same window again; re-applying is a no-op |
| nothing written | unchanged | asks for the same window again |

The dangerous order — a cursor ahead of the rows — is never written by this class: `advanceCursor`
and `recordSuccess` are the only two things that can move a cursor, and both are gated on the
caller's `dataWritten`. The cost of losing the state file is one full refresh, never a row. That is
also why it is written without `fsync` (`durable = false`): it is an optimisation, and the user's
data is elsewhere.

### What the backend would still need

An optional `?since=` on `GET /chats`, `GET /groups`, `GET /calls`, returning rows with
`updated_at > since` plus `deleted: [ids]`. **That is a backend change and is not proposed here.**
Until it exists, this store has nothing to write: no request in the app sends `since=`, and a
contract test fails if one starts to.

## 2. Diff-apply, with the local-only fields protected

`SyncMerge.apply(local, answer, keepLocalFields)` is pure Kotlin: no Android, no JSON, no network.
The answer is a sealed type, not a set of flags:

```kotlin
sealed interface SyncAnswer<out T> {
    val rows: List<T>
    val deletedIds: Set<String>

    data class Page<T>(rows, deletedIds) : SyncAnswer<T>   // "what changed since a cursor"
    data class Whole<T>(rows, deletedIds) : SyncAnswer<T>  // "the collection as it is now"
}
```

The distinction is the safety of every deletion, so it is a type rather than a `Boolean`: a caller
cannot say "whole" by accident at the one moment the mistake would be unrecoverable. A `Page` may
never remove a row — its tombstones are counted (`deletedIgnored`) and left for the next `Whole`
answer. Only a `Whole` honours `deletedIds`, and it does so after the rows are applied, so a row
that arrives and is buried in the same answer ends up gone rather than resurrected.

### The server owns the clock

A row is described by `SyncRecord`:

```kotlin
interface SyncRecord {
    val id: String
    val serverUpdatedAtMillis: Long?   // null = the server has never acknowledged this row
}
```

`serverUpdatedAtMillis` is, by contract, the instant the **server** recorded. A row this phone made
and the server has never acknowledged carries `null`; whatever number it has locally is this phone's
own clock and is therefore **never compared with the server's**. The rules, in order:

| local | incoming | outcome | counted as |
| --- | --- | --- | --- |
| absent | any | added | `added` |
| `serverUpdatedAtMillis == null` | any | server's content is taken; local-only fields survive through `keepLocalFields` | `updated` when something changed |
| stamped | `null` | local row stays (an unstamped server row cannot be shown to be newer) | `keptLocal` |
| stamped | provably older | local row stays | `keptNewer` |
| stamped | equal or newer | `keepLocalFields(existing, row)` decides the combination | `updated` when something changed |

Two consequences worth stating plainly: a phone whose clock runs fast can no longer refuse real
updates forever, and an optimistic local row must not be given a hand-made timestamp — it belongs in
the outbox, or its local-only fields must be restored by `keepLocalFields`.

Absence is not deletion: a row the answer does not mention is unchanged. Nothing filters the local
list by membership in the incoming one; the only removal is the tombstone loop.

Rows with a blank id are never merged and never dropped: an incoming blank id is ignored, and a local
one is carried through in place, untouched, rather than quietly disappearing.

The result keeps the caller's order — local order first, then whatever the answer added, in the order
it arrived — and `MergeOutcome` reports `added`, `updated`, `keptNewer`, `keptLocal`, `removed`,
`deletedIgnored`, plus `noChange` for idempotence.

### The local-only field list is still a requirement

`SyncMerge` provides the seam (`keepLocalFields: (existing, fromServer) -> T`); it does not know the
fields. The list below is the contract for the caller in Phase 6, and it is **not yet encoded
anywhere**:

| store | field | why it must never be overwritten by a refresh |
| --- | --- | --- |
| drafts | the text | typed here, not on the server |
| stars | starred ids | a per-phone preference today |
| pins / archive | ids | same |
| outbox | pending messages | the server has never seen them |
| read marks | last-read instant | a read the server has not been told about |
| avatars | stored bytes | keyed by URL; a refresh cannot invalidate the key |

Anything else — name, avatar URL, unread count, last message — is server-owned and may be replaced.
The already-shipped `unreadAfterLocalRead` is the model: the server's number, reduced by what this
phone knows, never increased by it.

## 3. Idempotent apply

Every apply is written so that applying the same payload twice changes nothing:

- upsert by id, never append;
- server instants compared, not replaced (see §2);
- deleted ids removed by id, and removal of an already-absent id is a no-op;
- the cursor is recorded **after** the rows, and only when the caller says they landed (§1).

This matters because the three ways data arrives — the socket, a pull, and the retry of a pull that
appeared to fail — all deliver the same rows.

## 4. Bounded retry

`SyncPolicy` is the whole policy; it is pure and has no timer of its own. A caller asks
`shouldAttempt(state, nowMillis, online, attemptsThisRun)` and reports back with `afterFailure`,
`afterSuccess` or `afterSkip`.

- **The ladder**: 2 s, 8 s, 30 s, 2 min, 10 min, then 15 min for every later failure. The array is
  private; `ladderMillis` is a copy, so no call site can flatten it for the rest.
- **A ceiling per run**: `MAX_PER_RUN = 6` attempts per collection per app run. It is deliberately
  *not* persisted — it stops one run spinning, and a new run is a new chance.
- **A count that survives a restart**: `failures` and the deadline are persisted in
  `SyncStateStore`, so killing the app does not turn a fifteen-minute wait back into two seconds.
- **A successful apply resets the ladder** and re-anchors the last attempt.
- **Offline means no attempt at all**: the next online transition is the trigger, which is cheaper
  than a timer that fires into a tunnel.
- **Retry is for reads only.** Writes already have the outbox, with its own ceiling and an explicit
  failed state the row shows.

### Which clock, and why it is not trusted

Deadlines are wall-clock instants, because they must be written to disk and read back by a later
process — a monotonic counter (`elapsedRealtime`) restarts at zero when the phone reboots. A wall
clock can be changed, so it is treated as evidence, not truth:

| situation | answer |
| --- | --- |
| clock moved back by more than `CLOCK_REWIND_TOLERANCE_MILLIS` (5 min) since the last attempt | try now; do not wait for a clock that no longer exists |
| a small rewind (an NTP correction, under 5 min) | ignore it; the ladder behaves as normal |
| deadline more than `MAX_WAIT_MILLIS` (24 h) away | do not believe it; try now |
| reboot | harmless: the count and the deadline are on disk, the RTC brings the clock back |
| the counter itself | a count, not a timestamp — it survives any clock at all |

A failure recorded after the clock was moved back re-anchors the deadline to the new clock, keeping
the ladder's depth.

## 5. Owner-scoped state, and erasing it

- **One file per owner**: `files/sync-state/<ownerId>.json`. Every operation takes an `ownerId`;
  nothing caches one.
- **The owner is inside the state**, and is checked on read as well as on write: a file holding
  another account's name is refused, not adopted.
- **An id that could leave the directory is refused**: blank, longer than 128 characters, `.`,
  `..`, or containing `/`, `\` or a control character. `SyncStateStore.isSafeOwner` is the rule, and
  it is checked before any path is built.
- **A missing, locked, foreign or damaged file means "no cursor"**, which means the caller falls
  back to exactly what the app does today: ask for the whole list. A store that guessed instead
  would skip rows silently.
- **Erased with the account**: `sync-state` is listed in `PhoneFiles.ACCOUNT_DIRECTORIES`, which is
  what `LocalState.erase()` → `PhoneFiles.erase(filesDir, cacheDir)` walks on "Log out and erase"
  (and when a new account takes over the phone). The whole directory goes, for every account at
  once. `SyncStateStore.clear(ownerId)` exists for a targeted purge but has no caller yet.

The "switch without erase" case is unchanged: the stores are keyed by owner, so a previous account's
state stays sealed for it and is unreadable to the new one. The test that enumerates every store and
asserts it returns nothing for a different owner **still does not exist** — it remains the first
thing to write when Phase 6 is approved.

## 6. Reading and writing state, in one place

| call | what it does |
| --- | --- |
| `load(ownerId)` / `cursorOf` / `attemptsOf` | the whole state, one cursor, one collection's retry state; empty means "start from the beginning" |
| `recordAttempt(ownerId, collection, attempts)` | records a failure or a skip; the cursor stays |
| `recordSuccess(ownerId, collection, cursor, cursorAtMillis, nowMillis, dataWritten)` | the **only** success path: advances the cursor, clears the ladder, stamps `lastSyncedAtMillis` — and refuses to advance when `dataWritten` is false |
| `advanceCursor(state, collection, cursor, dataWritten, cursorAtMillis)` | the same ordering rule as a pure function |
| `clear(ownerId)` | removes that account's file |

`dataWritten` has no default. That is deliberate: this class cannot check whether the rows landed,
so the responsibility is stated at every call site rather than hidden behind a convenient `true`.
`recordAttempt` and `recordSuccess` are read-modify-write under one lock, so two writers cannot lose
each other's collection.

## 7. What exists, what does not, and what cannot be claimed

**Implemented and tested** (JVM suite; the numbers below are a snapshot, not a contract):

| test class | cases | what it pins |
| --- | --- | --- |
| `SyncPolicyTest` | 17 | ladder, ceiling, persistence, offline, clock rewind, 24 h cap, re-anchoring |
| `SyncMergeTest` | 20 | upsert, ordering, stamps and `null`, page vs whole, tombstones, blank ids, local fields |
| `SyncStateStoreTest` | 26 | sealing, owner isolation and validation, corrupt/missing fallback, cursor regression, ordering, concurrency, layout compatibility |
| `Phase5FoundationContractTest` | 10 | no `since=`, no wiring, no migration, no new persisted field, one deletion path, erase coverage |
| `PhoneFilesTest` | 2 | `sync-state` is on the erase list, and a file the phone refuses to remove is reported |

**Not implemented, and not claimed:**

- **No active wiring.** Nothing constructs `SyncStateStore`, `SyncPolicy` or `SyncMerge`; the
  contract test asserts `ServiceLocator` never mentions them. There is no timer, no worker, no
  call site, and therefore no behaviour change of any kind.
- **No delta requests.** No request in the app sends `since=`, and none may until Phase 6.
- **No backend support.** No `?since=` and no `deleted` ids; no migration, no route change.
- **No Android compilation verification.** The JVM harness compiles the new sources against stubs
  (a minimal `Context`, `CrashLog`), so the `android.content.Context` constructor, R8/serialization
  keep rules and the real Gradle build have **not** been exercised here. That proof has to come from
  CI or a local Android build.
- **No runtime clock wiring.** `SyncPolicy` takes `nowMillis` from its caller; nothing supplies
  `System.currentTimeMillis` yet.
- **No local-only field mapping.** `keepLocalFields` is a parameter; the table in §2 is not in code.
- **No store-enumeration switch test** (§5).

## 8. What is explicitly out of scope

- No E2EE change of any kind: cursors and diffs describe *metadata*; message bodies stay sealed and
  are opened only on this phone.
- No change to the outbox's guarantees, and no server-side migration without separate approval.
- No change to what the user sees: this phase is invisible by design — the same screens, with less
  traffic and no empty lists.

## 9. What would still have to be approved

1. `?since=` on the three list endpoints (backend), with `deleted` ids in the answer.
2. Wiring the foundation into the refresh path — the first change that can alter behaviour, and the
   one that makes `dataWritten` and `keepLocalFields` real.
3. The local-only field list in §2, as a reviewable table encoded next to the merge, not a code
   comment.
4. The retry ceiling (six per run, the ladder above) — a product decision about how long the app
   keeps trying before a list is simply "as of last time".

Until all four are approved and built, the app keeps behaving exactly as it does today.
