import type { Env } from '../types';

/**
 * Chunked (resumable) media uploads — the shared constants, session shape and
 * part layout behind `POST /media/chunked/*` (routes/media.ts).
 *
 * Why chunked at all: a single-shot multipart upload restarts from zero on any
 * network hiccup, and holds the whole file in one request. WhatsApp-style
 * transfer sends fixed-size parts the phone can retry individually and resume
 * after a restart: the session row (`media_uploads`, migration 0016) remembers
 * what was declared, the parts themselves live in R2 under
 * `uploads/<session id>/<part number>`, and completion assembles them in order
 * into the final object — which then goes through exactly the same
 * `media_attachments` insert as a single-shot upload (plain, `status_pending`
 * or sealed), so nothing downstream can tell the two paths apart.
 *
 * Abandoned sessions (phone lost, upload cancelled mid-flight) are swept after
 * STALE_UPLOAD_MS by the 5-minute cron; the daily media cleanup is the backstop
 * for any part object whose session row is already gone.
 */

/** Parts are 1 MiB: large enough that request counts stay trivial, small enough that one retry is cheap. */
export const CHUNK_SIZE_BYTES = 1024 * 1024;

/** The same ceiling the single-shot upload has always had — chunking changes reliability, not policy. */
export const MAX_UPLOAD_BYTES = 49 * 1024 * 1024;

/** A session untouched this long is abandoned: its parts are deleted and the row removed. */
const STALE_UPLOAD_MS = 24 * 60 * 60_000;
const SWEEP_BATCH = 20;

export interface MediaUploadSession {
  id: string;
  user_id: string;
  object_key: string;
  file_name: string;
  mime_type: string;
  file_size: number;
  purpose: string | null;
  sealed_for_user: string | null;
  sealed_for_group: string | null;
  chunk_size: number;
  created_at: string;
  updated_at: string;
}

export interface ReceivedPart {
  part: number;
  size: number;
}

/** The R2 key one uploaded part lives under until completion assembles it. */
export function partKey(sessionId: string, part: number): string {
  return `uploads/${sessionId}/${part}`;
}

function partPrefix(sessionId: string): string {
  return `uploads/${sessionId}/`;
}

/** Every part that has arrived for a session, ascending — the resume view the client asks for. */
export async function listReceivedParts(env: Env, sessionId: string): Promise<ReceivedPart[]> {
  const prefix = partPrefix(sessionId);
  const listed = await env.MEDIA.list({ prefix, limit: 1000 });
  const parts: ReceivedPart[] = [];
  for (const object of listed.objects) {
    const part = Number(object.key.slice(prefix.length));
    if (Number.isInteger(part) && part >= 1) parts.push({ part, size: object.size });
  }
  return parts.sort((a, b) => a.part - b.part);
}

/** Delete every part object of a session (completion and abort both end here). */
export async function deleteSessionParts(env: Env, sessionId: string): Promise<void> {
  const parts = await listReceivedParts(env, sessionId);
  if (parts.length === 0) return;
  await env.MEDIA.delete(parts.map((part) => partKey(sessionId, part.part)));
}

/**
 * Remove sessions nobody has touched within STALE_UPLOAD_MS, parts first.
 * Runs on the 5-minute cron beside the call sweep; bounded per run so a
 * backlog can never outspend the free tier in one tick.
 */
export async function sweepStaleUploads(env: Env): Promise<number> {
  const stale = await env.DB.prepare(
    `SELECT id FROM media_uploads
     WHERE datetime(updated_at) < datetime('now', ?)
     ORDER BY updated_at ASC LIMIT ?`,
  )
    .bind(`-${STALE_UPLOAD_MS / 1000} seconds`, SWEEP_BATCH)
    .all<{ id: string }>();

  let swept = 0;
  for (const row of stale.results ?? []) {
    await deleteSessionParts(env, row.id);
    const deleted = await env.DB.prepare('DELETE FROM media_uploads WHERE id = ?').bind(row.id).run();
    if (deleted.meta.changes) swept += 1;
  }
  return swept;
}
