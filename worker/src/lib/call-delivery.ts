import type { Env } from '../types';
import { nowIso } from './id';
import { freshCallCutoffs } from './call-cleanup';
import { callerProfileFor } from './privacy';
import { broadcastToRoom, userRoomId } from './realtime';

/**
 * Delivery of parked ("waiting") 1:1 calls — the server half of WhatsApp-style
 * calling an offline person (owner request 2026-12-05).
 *
 * When `POST /calls` finds the callee offline (their personal realtime room
 * holds no socket), the attempt is parked as a `waiting` row instead of being
 * dropped: the caller stays on a quiet "Calling…" screen. The moment the
 * callee's room gains a socket — their app connecting, which the realtime
 * Durable Object sees before anything else — `deliverWaitingCalls` runs:
 *
 * - callee free  → the row flips to `ringing` (created_at reset to now, so the
 *   freshness windows and the 45 s ring clock start at the ring, not at the
 *   tap), the callee gets the normal `call:incoming` (stored offer + the same
 *   privacy-filtered caller profile `POST /calls` sends), and the caller gets
 *   `call:ringing` so their screen switches to ringing + ringback at once.
 * - callee busy  → the row finishes as `busy` and the caller gets `call:busy`
 *   (their screen shows the busy line until they hang up, like a direct busy).
 *
 * Rows are resolved oldest-first and every flip is a guarded UPDATE
 * (`status = 'waiting' AND ended_at IS NULL`), so a caller who hung up while
 * waiting, a duplicate delivery, or a second caller resolved in the same pass
 * (the first flip makes the callee freshly ringing, so the rest resolve as
 * busy) can never double-ring anyone. A waiting row never counts as busy for
 * anyone (`POST /calls` only counts fresh ringing/answered rows) and history
 * hides it until it resolves; the cron sweep ends abandoned ones as missed
 * (lib/call-cleanup).
 */

interface WaitingCallRow {
  id: string;
  caller_id: string;
  receiver_id: string;
  call_type: string;
  offer_sdp: string | null;
  created_at: string;
}

/** Enough for everyone who called while this person was away; more wait for the next connect. */
const MAX_DELIVERIES_PER_CONNECT = 10;

/**
 * Resolve every parked call for `receiverId` whose phone is reachable right
 * now. Called by the realtime room when a user room gains a socket; safe to
 * call any time (no waiting rows → one indexed SELECT). Returns how many
 * waiting calls were resolved (flipped to ringing or finished as busy).
 */
export async function deliverWaitingCalls(env: Env, receiverId: string): Promise<number> {
  const waiting = await env.DB.prepare(
    `SELECT id, caller_id, receiver_id, call_type, offer_sdp, created_at FROM calls
     WHERE receiver_id = ? AND status = 'waiting' AND ended_at IS NULL
     ORDER BY created_at ASC LIMIT ?`,
  )
    .bind(receiverId, MAX_DELIVERIES_PER_CONNECT)
    .all<WaitingCallRow>();

  let resolved = 0;
  for (const row of waiting.results ?? []) {
    // Same busy test as POST /calls, same shared windows (lib/call-cleanup):
    // a fresh ringing/answered row for this person means they are on a call.
    // Rows flipped earlier in this very loop already count — first caller
    // rings, everyone after them is told busy.
    const cutoffs = freshCallCutoffs();
    const busyRow = await env.DB.prepare(
      `SELECT 1 AS busy FROM calls
       WHERE (caller_id = ?1 OR receiver_id = ?1)
         AND ((status = 'ringing' AND created_at >= ?2) OR (status = 'answered' AND created_at >= ?3))`,
    )
      .bind(receiverId, cutoffs.ringingAfter, cutoffs.answeredAfter)
      .first<{ busy: number }>();

    if (busyRow) {
      const ended = await env.DB.prepare(
        `UPDATE calls SET status = 'busy', ended_at = ?
         WHERE id = ? AND status = 'waiting' AND ended_at IS NULL`,
      )
        .bind(nowIso(), row.id)
        .run();
      if (!ended.meta.changes) continue;
      resolved += 1;
      await broadcastToRoom(env, userRoomId(row.caller_id), { type: 'call:busy', callId: row.id });
      continue;
    }

    // Ringing starts now: created_at moves to the flip moment so the busy
    // windows, the stale sweep and history all see a call that began ringing
    // just now, however long the caller waited.
    const ringingSince = nowIso();
    const flipped = await env.DB.prepare(
      `UPDATE calls SET status = 'ringing', created_at = ?
       WHERE id = ? AND status = 'waiting' AND ended_at IS NULL`,
    )
      .bind(ringingSince, row.id)
      .run();
    if (!flipped.meta.changes) continue;
    resolved += 1;

    // The offer was stored as JSON text by POST /calls; hand it back as the
    // object the callee's incoming handler expects. Unparseable means the
    // callee gets an offer-less ring (their screen already handles that)
    // rather than no ring at all.
    let offerSdp: unknown = null;
    if (row.offer_sdp) {
      try {
        offerSdp = JSON.parse(row.offer_sdp);
      } catch {
        offerSdp = null;
      }
    }

    const callerProfile = await callerProfileFor(env, row.caller_id, row.receiver_id);
    await broadcastToRoom(env, userRoomId(row.receiver_id), {
      type: 'call:incoming',
      call: {
        id: row.id,
        caller_id: row.caller_id,
        receiver_id: row.receiver_id,
        call_type: row.call_type,
        status: 'ringing',
        created_at: ringingSince,
        offer_sdp: offerSdp,
        caller_profile: callerProfile,
      },
    });
    await broadcastToRoom(env, userRoomId(row.caller_id), { type: 'call:ringing', callId: row.id });
  }
  return resolved;
}
