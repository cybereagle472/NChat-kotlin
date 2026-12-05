import type { Env } from '../types';
import { localMediaKey } from './media-access';
import { APP_RELEASE_PREFIX } from '../routes/updates';

/**
 * Daily R2 media & expired-status cleanup — protects Cloudflare's 10 GB R2
 * free tier and keeps D1 (and daily backups) lean at $0 cost.
 *
 * Deletion rules (owner-approved 2026-11-29):
 *  1. Expired `statuses` rows (`expires_at <= now`) are removed from D1
 *     (cascades `status_views` and triggers `cleanup_status_media_refs`).
 *  2. Unreferenced non-sealed `media_attachments` (expired status media,
 *     replaced user/group avatars, media from deleted messages/groups, and
 *     abandoned uploads) are deleted from R2 + D1 once at least 24 hours old.
 *     Live references are decoded with `localMediaKey()` across all 5 live
 *     tables (`messages`, `group_messages`, `statuses`, `users`, `groups`) so
 *     percent-encoded URLs and forwarded copies are never deleted prematurely.
 *  3. Encrypted E2EE attachments (`media_type = 'sealed'` or `sealed_for_*`)
 *     are deleted from R2 + D1 once older than 30 days (Signal/WhatsApp
 *     retention window — the server cannot inspect encrypted message bodies
 *     to reference-count them, and phones cache downloaded files locally),
 *     or after 24 hours if their `sealed_for_group` target group no longer
 *     exists.
 *  4. Untracked R2 blobs (e.g. from a crashed upload before D1 insert) older
 *     than 24 hours with no `media_attachments` row or live reference are
 *     removed from R2.
 *
 * Deletions happen R2-first, D1-second, and are capped per run so a large
 * backlog never exceeds Workers Free CPU or subrequest limits.
 */

const HOUR_MS = 3_600_000;
const DAY_MS = 24 * HOUR_MS;
const UNREFERENCED_GRACE_MS = 24 * HOUR_MS;
const SEALED_RETENTION_MS = 30 * DAY_MS;
const DEFAULT_MAX_DELETES = 500;
const R2_DELETE_CHUNK = 100;
const D1_PARAM_CHUNK = 90;
const MAX_R2_LIST_PAGES = 10;

export interface MediaCleanupOptions {
  maxDeletes?: number;
}

export type MediaCleanupResult =
  | {
      ok: true;
      expiredStatusesDeleted: number;
      expiredMessagesDeleted: number;
      unreferencedDeleted: number;
      expiredSealedDeleted: number;
      r2GhostsDeleted: number;
    }
  | {
      ok: false;
      error: string;
    };

function sqliteUtc(ms: number): string {
  return new Date(ms).toISOString().slice(0, 19).replace('T', ' ');
}

function addLiveAddress(env: Env, liveKeys: Set<string>, address: unknown): void {
  const parsed = localMediaKey(env, address);
  if (parsed.local && parsed.key) liveKeys.add(parsed.key);
}

/** Collect every local R2 key still referenced by an active D1 record,
 *  along with the set of currently existing group IDs. */
async function collectLiveReferences(
  env: Env,
  nowIso: string
): Promise<{ liveKeys: Set<string>; liveGroupIds: Set<string> }> {
  const liveKeys = new Set<string>();
  const liveGroupIds = new Set<string>();
  const [dmRows, groupRows, statusRows, userRows, groupTableRows] = await Promise.all([
    env.DB.prepare(
      `SELECT media_url, thumbnail_url FROM messages
       WHERE is_deleted = 0 AND (media_url IS NOT NULL OR thumbnail_url IS NOT NULL)`
    ).all<{ media_url: string | null; thumbnail_url: string | null }>(),
    env.DB.prepare(
      `SELECT media_url, thumbnail_url FROM group_messages
       WHERE is_deleted = 0 AND (media_url IS NOT NULL OR thumbnail_url IS NOT NULL)`
    ).all<{ media_url: string | null; thumbnail_url: string | null }>(),
    env.DB.prepare(
      `SELECT content_url, thumbnail_url FROM statuses
       WHERE datetime(expires_at) > datetime(?1)
         AND (content_url IS NOT NULL OR thumbnail_url IS NOT NULL)`
    ).bind(nowIso).all<{ content_url: string | null; thumbnail_url: string | null }>(),
    env.DB.prepare(
      `SELECT avatar_url FROM users WHERE avatar_url IS NOT NULL`
    ).all<{ avatar_url: string | null }>(),
    env.DB.prepare(
      `SELECT id, avatar_url FROM groups`
    ).all<{ id: string; avatar_url: string | null }>(),
  ]);

  for (const row of dmRows.results ?? []) {
    addLiveAddress(env, liveKeys, row.media_url);
    addLiveAddress(env, liveKeys, row.thumbnail_url);
  }
  for (const row of groupRows.results ?? []) {
    addLiveAddress(env, liveKeys, row.media_url);
    addLiveAddress(env, liveKeys, row.thumbnail_url);
  }
  for (const row of statusRows.results ?? []) {
    addLiveAddress(env, liveKeys, row.content_url);
    addLiveAddress(env, liveKeys, row.thumbnail_url);
  }
  for (const row of userRows.results ?? []) {
    addLiveAddress(env, liveKeys, row.avatar_url);
  }
  for (const row of groupTableRows.results ?? []) {
    liveGroupIds.add(row.id);
    addLiveAddress(env, liveKeys, row.avatar_url);
  }
  return { liveKeys, liveGroupIds };
}

async function deleteR2Keys(bucket: R2Bucket, keys: string[]): Promise<void> {
  for (let i = 0; i < keys.length; i += R2_DELETE_CHUNK) {
    const chunk = keys.slice(i, i + R2_DELETE_CHUNK);
    if (chunk.length > 0) await bucket.delete(chunk);
  }
}

async function deleteAttachmentRows(db: D1Database, filePaths: string[]): Promise<void> {
  for (let i = 0; i < filePaths.length; i += D1_PARAM_CHUNK) {
    const chunk = filePaths.slice(i, i + D1_PARAM_CHUNK);
    const placeholders = chunk.map(() => '?').join(',');
    await db.prepare(`DELETE FROM media_attachments WHERE file_path IN (${placeholders})`)
      .bind(...chunk)
      .run();
  }
}

/** Immediately purge media that lost its status reference, while preserving a file still used elsewhere. */
export async function deleteUnreferencedMediaKeys(env: Env, candidates: Iterable<string>, now: Date = new Date()): Promise<number> {
  const keys = [...new Set(candidates)].filter(Boolean);
  if (!keys.length) return 0;
  const { liveKeys } = await collectLiveReferences(env, now.toISOString());
  const dead = keys.filter((key) => !liveKeys.has(key));
  if (!dead.length) return 0;
  await deleteR2Keys(env.MEDIA, dead);
  await deleteAttachmentRows(env.DB, dead);
  return dead.length;
}

/** Frequent small sweep: enforce status media's hard 24-hour lifetime without running the full daily R2 orphan scan. */
export async function runExpiredStatusCleanup(env: Env, now: Date = new Date(), maxDeletes = 500): Promise<number> {
  const nowIso = now.toISOString();
  const rows = await env.DB.prepare(
    `SELECT content_url, thumbnail_url FROM statuses WHERE datetime(expires_at) <= datetime(?1)`
  ).bind(nowIso).all<{ content_url: string | null; thumbnail_url: string | null }>();
  const candidates = new Set<string>();
  for (const row of rows.results ?? []) {
    for (const address of [row.content_url, row.thumbnail_url]) {
      const parsed = localMediaKey(env, address);
      if (parsed.local && parsed.key) candidates.add(parsed.key);
    }
  }

  // Mark old untagged status uploads before dropping their status rows. If R2 is
  // temporarily unavailable, the marker makes the next short sweep retry them.
  const keys = [...candidates];
  for (let i = 0; i < keys.length; i += D1_PARAM_CHUNK) {
    const chunk = keys.slice(i, i + D1_PARAM_CHUNK);
    const placeholders = chunk.map(() => '?').join(',');
    await env.DB.prepare(`UPDATE media_attachments SET media_type = 'status' WHERE file_path IN (${placeholders})`)
      .bind(...chunk).run();
  }
  const deletedRows = await env.DB.prepare(
    `DELETE FROM statuses WHERE datetime(expires_at) <= datetime(?1) RETURNING id`
  ).bind(nowIso).all<{ id: string }>();

  const { liveKeys } = await collectLiveReferences(env, nowIso);
  // Consumed view-once assets are tagged and timestamped before any R2 delete.
  // Include them in this frequent retry sweep so an R2 outage cannot leave an
  // opened file waiting for the broader daily cleanup pass.
  const tracked = await env.DB.prepare(
    "SELECT file_path FROM media_attachments WHERE media_type IN ('status', 'view_once_consumed')"
  ).all<{ file_path: string }>();
  for (const row of tracked.results ?? []) candidates.add(row.file_path);
  const dead = [...candidates].filter((key) => !liveKeys.has(key)).slice(0, Math.max(0, maxDeletes));
  if (dead.length) {
    await deleteR2Keys(env.MEDIA, dead);
    await deleteAttachmentRows(env.DB, dead);
  }
  return (deletedRows.results ?? []).length;
}

export async function runMediaCleanup(
  env: Env,
  now: Date = new Date(),
  options: MediaCleanupOptions = {}
): Promise<MediaCleanupResult> {
  try {
    const nowMs = now.getTime();
    const nowIso = now.toISOString();
    const graceCutoff = sqliteUtc(nowMs - UNREFERENCED_GRACE_MS);
    const sealedCutoff = sqliteUtc(nowMs - SEALED_RETENTION_MS);
    let remaining = Math.max(0, options.maxDeletes ?? DEFAULT_MAX_DELETES);

    // Capture media keys before deleting expired status rows so those private R2
    // objects can be purged immediately rather than waiting for the generic grace window.
    const expiredStatusRows = await env.DB.prepare(
      `SELECT content_url, thumbnail_url FROM statuses WHERE datetime(expires_at) <= datetime(?1)`
    ).bind(nowIso).all<{ content_url: string | null; thumbnail_url: string | null }>();
    const expiredStatusKeys = new Set<string>();
    for (const row of expiredStatusRows.results ?? []) {
      for (const address of [row.content_url, row.thumbnail_url]) {
        const parsed = localMediaKey(env, address);
        if (parsed.local && parsed.key) expiredStatusKeys.add(parsed.key);
      }
    }

    // 1. Remove expired statuses from D1 (cascades status_views + trusted_media_references).
    // RETURNING id counts deleted statuses accurately instead of including cascaded child rows.
    const statusResult = await env.DB.prepare(
      `DELETE FROM statuses WHERE datetime(expires_at) <= datetime(?1) RETURNING id`
    ).bind(nowIso).all<{ id: string }>();
    const expiredStatusesDeleted = (statusResult.results ?? []).length;

    // 1b. Remove expired disappearing messages from D1 so their unreferenced R2 media
    // blobs are reclaimed on the same pass (gracefully skipped pre-migration 0011).
    let expiredMessagesDeleted = 0;
    try {
      const msgResult = await env.DB.prepare(
        `DELETE FROM messages WHERE expires_at IS NOT NULL AND datetime(expires_at) <= datetime(?1) RETURNING id`
      ).bind(nowIso).all<{ id: string }>();
      expiredMessagesDeleted = (msgResult.results ?? []).length;
    } catch (err) {
      if (!String(err).toLowerCase().includes('no such column: expires_at')) throw err;
    }

    // 2. Gather live references across all active tables before deciding any R2 deletion.
    const { liveKeys, liveGroupIds } = await collectLiveReferences(env, nowIso);
    const expiredStatusMedia = [...expiredStatusKeys].filter((key) => !liveKeys.has(key)).slice(0, remaining);
    const expiredStatusMediaDeleted = expiredStatusMedia.length;
    if (expiredStatusMedia.length) {
      await deleteR2Keys(env.MEDIA, expiredStatusMedia);
      await deleteAttachmentRows(env.DB, expiredStatusMedia);
      for (const key of expiredStatusMedia) liveKeys.delete(key);
      remaining -= expiredStatusMedia.length;
    }

    // 3. Inspect tracked media_attachments rows (SELECT * remains compatible pre- and post-migration 0009).
    const { results: attachments } = await env.DB.prepare(
      `SELECT *, datetime(created_at) AS created_utc FROM media_attachments`
    ).all<{
      file_path: string;
      media_type: string;
      sealed_for_user?: string | null;
      sealed_for_group?: string | null;
      created_utc: string | null;
    }>();

    const trackedKeys = new Set<string>();
    const expiredSealedPaths: string[] = [];
    const unreferencedPaths: string[] = [];

    for (const row of attachments ?? []) {
      trackedKeys.add(row.file_path);
      if (remaining <= 0) continue;
      const created = row.created_utc;
      if (!created) continue;

      const isSealed =
        row.media_type === 'sealed' ||
        Boolean(row.sealed_for_user) ||
        Boolean(row.sealed_for_group);

      if (isSealed) {
        if (created <= sealedCutoff) {
          expiredSealedPaths.push(row.file_path);
          remaining--;
        } else if (
          row.sealed_for_group &&
          !liveGroupIds.has(row.sealed_for_group) &&
          created <= graceCutoff
        ) {
          unreferencedPaths.push(row.file_path);
          remaining--;
        }
      } else if (!liveKeys.has(row.file_path) && (row.media_type === 'status' || created <= graceCutoff)) {
        // Status assets have a hard 24-hour lifetime; once unreferenced they do
        // not inherit the generic abandoned-upload grace period.
        unreferencedPaths.push(row.file_path);
        remaining--;
      }
    }

    // 4. Delete dead tracked files: R2 first (idempotent), then D1 rows.
    const trackedToDelete = [...expiredSealedPaths, ...unreferencedPaths];
    if (trackedToDelete.length > 0) {
      await deleteR2Keys(env.MEDIA, trackedToDelete);
      await deleteAttachmentRows(env.DB, trackedToDelete);
    }

    // 5. Sweep untracked R2 ghosts older than 24h (e.g. crashed uploads before D1 insert).
    const ghostKeys: string[] = [];
    if (remaining > 0) {
      let cursor: string | undefined;
      let pages = 0;
      do {
        const page = await env.MEDIA.list(cursor ? { cursor } : {});
        pages++;
        for (const obj of page.objects) {
          if (remaining <= 0) break;
          if (obj.key.startsWith(APP_RELEASE_PREFIX)) continue;
          if (trackedKeys.has(obj.key) || liveKeys.has(obj.key)) continue;
          if (obj.uploaded.getTime() <= nowMs - UNREFERENCED_GRACE_MS) {
            ghostKeys.push(obj.key);
            remaining--;
          }
        }
        cursor = page.truncated && remaining > 0 && pages < MAX_R2_LIST_PAGES ? page.cursor : undefined;
      } while (cursor);

      if (ghostKeys.length > 0) {
        await deleteR2Keys(env.MEDIA, ghostKeys);
      }
    }

    return {
      ok: true,
      expiredStatusesDeleted,
      expiredMessagesDeleted,
      unreferencedDeleted: unreferencedPaths.length + expiredStatusMediaDeleted,
      expiredSealedDeleted: expiredSealedPaths.length,
      r2GhostsDeleted: ghostKeys.length,
    };
  } catch (error) {
    const message = (error instanceof Error ? error.message : String(error)).slice(0, 300);
    console.error('[media-cleanup] failed:', message);
    return { ok: false, error: message };
  }
}
