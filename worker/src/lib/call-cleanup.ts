import type { Env } from '../types';
import { broadcastToRoom, userRoomId } from './realtime';

/**
 * Freshness windows for 1:1 call rows, and the sweep that ends stale ones.
 *
 * Why these exist (2026-12-05 "always busy" regression): the busy check in
 * `POST /calls` used to count *any* `ringing`/`answered` row for the callee,
 * with no time bound and no sweep. One call whose app was killed or switched
 * away mid-ring therefore made that person "busy" for every future caller,
 * forever. The windows below are the single source of truth shared by the
 * busy check (`freshCallCutoffs`) and the cron sweep (`sweepStaleCalls`):
 *
 * - A `ringing` row only proves "busy" for FRESH_RINGING_MS. The app's own
 *   ring timeout is 45 s, so 90 s leaves margin for clock/order effects
 *   while never letting an abandoned ring block anyone.
 * - An `answered` row proves "busy" for FRESH_ANSWERED_MS — long enough for
 *   any real conversation, short enough that a stuck row cannot block a
 *   person for days even before the sweep runs.
 * - The sweep ends `ringing` rows older than STALE_RINGING_MS as `missed`
 *   and `answered` rows older than STALE_ANSWERED_MS as `ended`, so stale
 *   rows are cleaned up (and history stays truthful) within one cron tick
 *   of crossing the threshold, independent of the busy windows.
 * - `waiting` rows (caller parked on "Calling…" while the callee is offline,
 *   see lib/call-delivery) are swept as `missed` after STALE_WAITING_MS —
 *   a safety net for callers who vanished mid-wait; a caller still watching
 *   the screen is told the call ended like any other.
 */
export const FRESH_RINGING_MS = 90_000;
export const FRESH_ANSWERED_MS = 6 * 60 * 60_000;
export const STALE_RINGING_MS = 2 * 60_000;
export const STALE_ANSWERED_MS = 12 * 60 * 60_000;
export const STALE_WAITING_MS = 12 * 60 * 60_000;

export interface FreshCallCutoffs {
  /** ISO instant: ringing rows created at/after this still count as busy. */
  ringingAfter: string;
  /** ISO instant: answered rows created at/after this still count as busy. */
  answeredAfter: string;
}

/** Cutoffs for the busy check, in the same ISO format `nowIso()` writes. */
export function freshCallCutoffs(now: Date = new Date()): FreshCallCutoffs {
  return {
    ringingAfter: new Date(now.getTime() - FRESH_RINGING_MS).toISOString(),
    answeredAfter: new Date(now.getTime() - FRESH_ANSWERED_MS).toISOString(),
  };
}

interface StaleCallRow {
  id: string;
  caller_id: string;
  receiver_id: string;
  status: string;
}

/**
 * End call rows whose phones never finished them (killed app, lost network,
 * abandoned ring). Runs on the 5-minute cron alongside the status sweep.
 * Returns how many rows were ended. Participants still looking at a stale
 * call screen are told it ended; offline participants simply miss an event
 * their next history refresh already reflects.
 */
export async function sweepStaleCalls(env: Env, now: Date = new Date()): Promise<number> {
  const ringingCutoff = new Date(now.getTime() - STALE_RINGING_MS).toISOString();
  const answeredCutoff = new Date(now.getTime() - STALE_ANSWERED_MS).toISOString();
  const waitingCutoff = new Date(now.getTime() - STALE_WAITING_MS).toISOString();

  const stale = await env.DB.prepare(
    `SELECT id, caller_id, receiver_id, status FROM calls
     WHERE ended_at IS NULL
       AND ((status = 'ringing' AND created_at < ?1) OR (status = 'answered' AND created_at < ?2)
         OR (status = 'waiting' AND created_at < ?3))
     ORDER BY created_at ASC LIMIT 100`,
  ).bind(ringingCutoff, answeredCutoff, waitingCutoff).all<StaleCallRow>();

  let swept = 0;
  for (const row of stale.results ?? []) {
    const terminal = row.status === 'answered' ? 'ended' : 'missed';
    const ended = await env.DB.prepare(
      `UPDATE calls SET status = ?, ended_at = datetime('now')
       WHERE id = ? AND ended_at IS NULL AND (caller_id = ? OR receiver_id = ?)`,
    ).bind(terminal, row.id, row.caller_id, row.receiver_id).run();
    if (!ended.meta.changes) continue;
    swept += 1;
    await broadcastToRoom(env, userRoomId(row.caller_id), { type: 'call:ended', callId: row.id, status: terminal });
    await broadcastToRoom(env, userRoomId(row.receiver_id), { type: 'call:ended', callId: row.id, status: terminal });
  }
  return swept;
}
