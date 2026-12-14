import { Hono } from 'hono';
import type { Env, Variables } from '../types';
import { requireAuth } from '../middleware/auth';
import { limitSend, limitContact, limitStatus } from '../middleware/rate-limit';
import { attachmentProofs, attachmentProofGuard, writeWithMediaReferences } from '../lib/media-access';
import { exceedsTextLimits } from '../lib/input';
import { applyPrivacyToList, areFriends, getAudienceSets, statusVisibleTo } from '../lib/privacy';
import { newId, nowIso } from '../lib/id';
import { broadcastToUser } from '../lib/realtime';
import { localMediaKey } from '../lib/media-access';
import { deleteUnreferencedMediaKeys } from '../lib/media-cleanup';

const status = new Hono<{ Bindings: Env; Variables: Variables }>();
status.use('*', requireAuth);

/** All current active (unblocked) friend ids for a user (order-independent friendships table). */
async function friendIdsOf(env: Env, userId: string): Promise<string[]> {
  const { results } = await env.DB.prepare(
    `SELECT CASE WHEN f.user1_id = ?1 THEN f.user2_id ELSE f.user1_id END as friend_id
     FROM friendships f
     WHERE (f.user1_id = ?1 OR f.user2_id = ?1)
       AND NOT EXISTS (SELECT 1 FROM blocked_users b
         WHERE (b.user_id = f.user1_id AND b.blocked_user_id = f.user2_id)
            OR (b.user_id = f.user2_id AND b.blocked_user_id = f.user1_id))`
  )
    .bind(userId)
    .all<{ friend_id: string }>();
  return (results ?? []).map((r) => r.friend_id);
}

/** Never expose the legacy key-derived identifier; it contains key material. */
function stripStatusKeyId<T extends Record<string, unknown>>(row: T): Omit<T, 'e2ee_key_id'> {
  const safe: Record<string, unknown> = { ...row };
  delete safe.e2ee_key_id;
  return safe as Omit<T, 'e2ee_key_id'>;
}

status.post('/', limitSend, async (c) => {
  const userId = c.get('userId');
  const body = await c.req.json().catch(() => ({}));
  // Idempotency: a retry of the same logical post (timeout after commit, the
  // composer's Retry button) re-sends the same client_id and receives the row
  // that already exists instead of creating a second status.
  let hasClientIdColumn = false;
  try { await c.env.DB.prepare('SELECT client_id FROM statuses LIMIT 1').first(); hasClientIdColumn = true; } catch { hasClientIdColumn = false; }
  const clientId = hasClientIdColumn && typeof body.client_id === 'string' && /^[A-Za-z0-9_-]{8,64}$/.test(body.client_id)
    ? body.client_id : null;
  if (clientId) {
    const existing = await c.env.DB.prepare('SELECT * FROM statuses WHERE user_id = ? AND client_id = ?')
      .bind(userId, clientId).first();
    if (existing) return c.json({ status: stripStatusKeyId(existing), replayed: true }, 200);
  }
  // E2EE fields: e2ee_payload is ciphertext (caption + media pointers) encrypted with per-status key
  if (exceedsTextLimits(body, {text_content:4096, caption:4096, content_url:2048, thumbnail_url:65536, content_type:512, background_color:512, font_style:512, privacy:512, e2ee_payload:131072, e2ee_key_id:512, client_id:64})) return c.json({ error: 'Status field too long' }, 400);
  const e2eePayload = typeof body.e2ee_payload === 'string' ? body.e2ee_payload : null;
  // Older clients may still send e2ee_key_id. It is a fragment of the content
  // key, so keep the field only for request-size compatibility and never store it.
  if (e2eePayload && e2eePayload.length > 131072) return c.json({ error: 'e2ee_payload too large' }, 400);
  const privacy = body.privacy ?? 'contacts';
  const contentType = String(body.content_type ?? 'text');
  if (!['text', 'image', 'photo', 'video', 'audio'].includes(contentType)) {
    return c.json({ error: 'Unsupported content type' }, 400);
  }
  const audienceIds: string[] = Array.isArray(body.audience_ids)
    ? [...new Set((body.audience_ids as unknown[]).filter((id): id is string => typeof id === 'string' && id.length > 0))]
    : [];
  if (privacy !== 'contacts' && privacy !== 'everyone' && privacy !== 'nobody' && privacy !== 'contacts_except' && privacy !== 'only_share_with') {
    return c.json({ error: 'Unsupported status audience' }, 400);
  }
  if (audienceIds.length > 500 || ((privacy === 'contacts_except' || privacy === 'only_share_with') && audienceIds.length === 0)) {
    return c.json({ error: 'Choose at least one friend for a custom audience (maximum 500)' }, 400);
  }
  if (privacy !== 'contacts_except' && privacy !== 'only_share_with' && audienceIds.length > 0) return c.json({ error: 'audience_ids require a custom audience' }, 400);
  if (audienceIds.length > 0) {
    const friends = await Promise.all(audienceIds.map((friendId: string) => areFriends(c.env, userId, friendId)));
    if (friends.some((isFriend: boolean) => !isFriend)) return c.json({ error: 'Audience can only include current friends' }, 400);
  }
  const proofs = await attachmentProofs(c.env, userId, [body.content_url, body.thumbnail_url]);
  if (!proofs) return c.json({ error: 'Cannot attach this file' }, 403);
  // Duration enforcement — client already gates, server is the source of truth.
  // A video must state its length: skipping duration used to skip the 20s cap.
  const rawDuration = body.duration;
  const durationNum = rawDuration == null ? null : Number(rawDuration);
  if (contentType === 'video' && durationNum == null) {
    return c.json({ error: 'A video status must say how long it is' }, 400);
  }
  if (durationNum != null) {
    if (!Number.isFinite(durationNum) || durationNum < 0 || durationNum > 180_000) {
      return c.json({ error: 'Invalid duration' }, 400);
    }
    if (contentType === 'video' && durationNum > 20_000) {
      return c.json({ error: 'Video status must be 20 seconds or less' }, 400);
    }
    if (contentType === 'audio' && durationNum > 30_000) {
      return c.json({ error: 'Voice status must be 30 seconds or less' }, 400);
    }
  }
  const id = newId();
  const created_at = nowIso();
  const expires_at = new Date(Date.now() + 24 * 3600 * 1000).toISOString();

  // Try E2EE columns first (migration 0018); fall back to legacy insert if not present
  let write: D1PreparedStatement;
  const e2eeInsert = `INSERT INTO statuses (id, user_id, content_type, content_url, text_content, background_color, font_style, thumbnail_url, duration, caption, privacy, created_at, expires_at, e2ee_payload, e2ee_key_id)
     SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?15, ?16
     WHERE ${attachmentProofGuard('?2', '?14', true)}`;
  const legacyInsert = `INSERT INTO statuses (id, user_id, content_type, content_url, text_content, background_color, font_style, thumbnail_url, duration, caption, privacy, created_at, expires_at)
     SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13
     WHERE ${attachmentProofGuard('?2', '?14', true)}`;
  const baseBind = [
      id,
      userId,
      contentType,
      body.content_url ?? null,
      body.text_content ?? null,
      body.background_color ?? null,
      body.font_style ?? null,
      body.thumbnail_url ?? null,
      body.duration ?? null,
      body.caption ?? null,
      privacy,
      created_at,
      expires_at,
  ] as unknown[];
  // Choose insert based on whether E2EE columns exist (0018)
  let hasE2ee = false;
  try { await c.env.DB.prepare('SELECT e2ee_payload FROM statuses LIMIT 1').first(); hasE2ee = true; } catch { hasE2ee = false; }
  if (hasE2ee) {
    write = c.env.DB.prepare(e2eeInsert).bind(...baseBind, JSON.stringify(proofs), e2eePayload, null);
  } else {
    write = c.env.DB.prepare(legacyInsert).bind(...baseBind, JSON.stringify(proofs));
  }
  // The status row, its custom-audience rows and the idempotency key commit in
  // ONE transaction: a failure after the insert can no longer leave a posted
  // status nobody can see (and a retry no longer duplicates it).
  const audienceWrites = audienceIds.map((friendId: string) => c.env.DB.prepare(
    'INSERT INTO status_audience (status_id, user_id) VALUES (?, ?)'
  ).bind(id, friendId));
  const clientWrite = clientId
    ? c.env.DB.prepare('UPDATE statuses SET client_id = ? WHERE id = ?').bind(clientId, id)
    : null;
  let inserted: D1Result;
  try {
    inserted = await writeWithMediaReferences(
      c.env, write, 'status', id, userId, [body.content_url, body.thumbnail_url],
      false, [...audienceWrites, ...(clientWrite ? [clientWrite] : [])]
    );
  } catch (error) {
    // The unique (user_id, client_id) index rejected a concurrent duplicate:
    // that batch rolled back entirely, so the winner's row is the only one.
    if (clientId) {
      const existing = await c.env.DB.prepare('SELECT * FROM statuses WHERE user_id = ? AND client_id = ?')
        .bind(userId, clientId).first();
      if (existing) return c.json({ status: stripStatusKeyId(existing), replayed: true }, 200);
    }
    throw error;
  }
  if (!inserted.meta.changes) return c.json({ error: 'Cannot attach this file' }, 403);

  const row = await c.env.DB.prepare('SELECT * FROM statuses WHERE id = ?').bind(id).first<Record<string, unknown>>();
  if (!row) throw new Error('Inserted status row could not be read');
  const publicRow = stripStatusKeyId(row);

  // Let every friend's open app know a new status just went up — this is
  // what makes the "recent updates" list (and the ring around an avatar)
  // appear live instead of only after the next manual refresh.
  const poster = await c.env.DB.prepare('SELECT full_name, username, avatar_url FROM users WHERE id = ?')
    .bind(userId)
    .first<{ full_name: string; username: string | null; avatar_url: string | null }>();

  const friendIds = await friendIdsOf(c.env, userId);
  const visibility = await Promise.all(friendIds.map((friendId) => statusVisibleTo(c.env, userId, friendId, privacy, id)));
  await Promise.all(
    friendIds.filter((_, index) => visibility[index]).map(async (friendId) => {
      const [profile] = await applyPrivacyToList(c.env, friendId, [{ id: userId, avatar_url: poster?.avatar_url }]);
      return broadcastToUser(c.env, friendId, {
        type: 'status:new',
        status: { ...publicRow, full_name: poster?.full_name, username: poster?.username, avatar_url: profile.avatar_url }
      });
    })
  );

  return c.json({ status: publicRow }, 201);
});

status.get('/mine', async (c) => {
  const userId = c.get('userId');
  // The author's own rows carry no plaintext for an E2EE status — the text lives
  // only in e2ee_payload. Without that column in this answer the author's own
  // viewer had nothing to decrypt and showed an empty backdrop.
  const mineQuery = (e2ee: boolean) =>
    `SELECT s.id, s.user_id, s.content_type, s.content_url, s.text_content, s.background_color,
            s.font_style, s.thumbnail_url, s.duration, s.caption, s.privacy, s.created_at, s.expires_at${e2ee ? `,
            s.e2ee_payload` : ''},
            (SELECT COUNT(*) FROM status_views sv WHERE sv.status_id = s.id AND sv.viewer_id != s.user_id) as view_count
     FROM statuses s
     WHERE s.user_id = ? AND datetime(s.expires_at) > datetime('now')
     ORDER BY s.created_at ASC`;
  let results: unknown[] | null;
  try {
    results = (await c.env.DB.prepare(mineQuery(true)).bind(userId).all()).results ?? [];
  } catch {
    // A database that predates migration 0018 has no e2ee columns — its rows
    // are plaintext, so the narrower answer is still complete.
    results = (await c.env.DB.prepare(mineQuery(false)).bind(userId).all()).results ?? [];
  }
  return c.json({ statuses: results });
});

// Statuses from friends, grouped by user. Includes whether the current
// viewer has already seen each one, so the client doesn't need a second
// round trip just to render the unviewed/viewed ring around an avatar.
// Ordered oldest-first so a contact's multiple updates play back in the
// order they actually happened (WhatsApp-style) — the client re-sorts
// which *contact* appears first by most-recent activity separately.
/** One feed page (Phase C): 50 statuses, oldest first, `created_at|id` cursor. */
const FEED_PAGE_SIZE = 50;

status.get('/feed', async (c) => {
  const userId = c.get('userId');
  // Cursor pagination (Phase C): `?cursor=<created_at>|<id>` returns the next
  // page in the same oldest-first order (ties broken by id, so the range is
  // stable). A client that sends no cursor gets the full list exactly as
  // before — the parameter is additive for older builds.
  const cursor = c.req.query('cursor');
  // Present (even empty) = paginated: empty is the first page, anything else
  // must be `<created_at>|<id>` from the previous response. Absent = the full
  // list, exactly as before the cursor existed.
  const paginated = cursor !== undefined;
  let cursorTime: string | null = null;
  let cursorId: string | null = null;
  if (paginated && cursor !== '') {
    const cut = cursor.indexOf('|');
    if (cut <= 0 || cut === cursor.length - 1) return c.json({ error: 'Invalid cursor' }, 400);
    cursorTime = cursor.slice(0, cut);
    cursorId = cursor.slice(cut + 1);
  }
  const cursorClause = cursorTime === null ? '' : 'AND (s.created_at > ? OR (s.created_at = ? AND s.id > ?))';
  const limitClause = paginated ? `LIMIT ${FEED_PAGE_SIZE + 1}` : '';
  const { results } = await c.env.DB.prepare(
    `SELECT s.*, u.full_name, u.username, u.avatar_url,
       EXISTS(SELECT 1 FROM status_views sv WHERE sv.status_id = s.id AND sv.viewer_id = ?) as viewed_by_me
     FROM statuses s
     JOIN users u ON u.id = s.user_id
     JOIN friendships f ON (f.user1_id = ? AND f.user2_id = s.user_id) OR (f.user2_id = ? AND f.user1_id = s.user_id)
     LEFT JOIN privacy_settings ps ON ps.user_id = s.user_id
     WHERE datetime(s.expires_at) > datetime('now')
       AND s.privacy IN ('everyone', 'contacts', 'contacts_except', 'only_share_with')
       AND coalesce(ps.status_visibility, 'contacts') IN ('everyone', 'contacts')
       AND NOT EXISTS (SELECT 1 FROM blocked_users b WHERE (b.user_id = s.user_id AND b.blocked_user_id = ?)
         OR (b.user_id = ? AND b.blocked_user_id = s.user_id))
       AND s.user_id NOT IN (SELECT muted_user_id FROM muted_statuses WHERE user_id = ?)
       ${cursorClause}
     ORDER BY s.created_at ASC, s.id ASC
     ${limitClause}`
  )
    .bind(...[
      userId, userId, userId, userId, userId, userId,
      ...(cursorTime === null ? [] : [cursorTime, cursorTime, cursorId]),
    ])
    .all<{ user_id: string; avatar_url: string | null; privacy: string; id: string; created_at: string; [key: string]: unknown }>();
  let candidates = results ?? [];
  let nextCursor: string | null = null;
  if (paginated) {
    if (candidates.length > FEED_PAGE_SIZE) {
      candidates = candidates.slice(0, FEED_PAGE_SIZE);
      const last = candidates[candidates.length - 1];
      nextCursor = `${last.created_at}|${last.id}`;
    }
  }
  // Visibility in bulk (Phase C): the query above already guarantees friendship,
  // no block and the account-wide gate for every candidate — what is left is
  // the per-post custom audience, fetched in one query for the whole page
  // instead of one query per status (the old per-row N+1).
  const custom = candidates.filter((row) => row.privacy === 'contacts_except' || row.privacy === 'only_share_with');
  const audienceByStatus = custom.length > 0
    ? await getAudienceSets(c.env, custom.map((row) => String(row.id)))
    : new Map<string, Set<string>>();
  const rows = candidates.filter((row) => {
    const privacy = String(row.privacy);
    if (privacy !== 'contacts_except' && privacy !== 'only_share_with') return true;
    const listed = audienceByStatus.get(String(row.id));
    if (!listed || listed.size === 0) return false;
    return privacy === 'contacts_except' ? !listed.has(userId) : listed.has(userId);
  });
  const profiles = await applyPrivacyToList(c.env, userId, rows.map(row => ({ id: row.user_id, avatar_url: row.avatar_url })));
  return c.json({ statuses: rows.map((row, i) => ({ ...stripStatusKeyId(row), avatar_url: profiles[i].avatar_url })), nextCursor });
});

status.post('/:id/view', limitStatus, async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id');

  const statusRow = await c.env.DB.prepare("SELECT user_id, privacy FROM statuses WHERE id = ? AND datetime(expires_at) > datetime('now')")
    .bind(id)
    .first<{ user_id: string; privacy: string }>();
  if (!statusRow || !(await statusVisibleTo(c.env, statusRow.user_id, userId, statusRow.privacy, id))) return c.json({ error: 'Status not found' }, 404);

  // Viewing your own status is not a "view" — don't record it, don't count
  // it, and don't notify yourself.
  if (statusRow.user_id === userId) {
    return c.json({ success: true });
  }
  // Read receipts govern status views both ways (WhatsApp's rule): if either
  // side has them turned off, the view is not recorded at all — the eye counter
  // never moves behind the reader's back.
  const receiptsOn = async (uid: string) => {
    const row = await c.env.DB.prepare('SELECT read_receipts FROM privacy_settings WHERE user_id = ?')
      .bind(uid).first<{ read_receipts: number | null }>();
    return row == null || Number(row.read_receipts ?? 1) !== 0;
  };
  if (!(await receiptsOn(statusRow.user_id)) || !(await receiptsOn(userId))) {
    return c.json({ success: true });
  }

  // Repeat the audience, block and expiry checks in the write, because the
  // status may have changed since it was read above. Both audience settings
  // must independently permit the viewer.
  const friendship = `EXISTS (SELECT 1 FROM friendships f WHERE
    (f.user1_id = s.user_id AND f.user2_id = ?3) OR (f.user1_id = ?3 AND f.user2_id = s.user_id))`;
  const viewId = newId();
  const viewWrite = c.env.DB.prepare(`INSERT OR IGNORE INTO status_views (id, status_id, viewer_id)
    SELECT ?1, s.id, ?3 FROM statuses s LEFT JOIN privacy_settings ps ON ps.user_id = s.user_id
    WHERE s.id = ?2 AND datetime(s.expires_at) > datetime('now')
      AND NOT EXISTS (SELECT 1 FROM blocked_users b WHERE
        (b.user_id = s.user_id AND b.blocked_user_id = ?3) OR (b.user_id = ?3 AND b.blocked_user_id = s.user_id))
      AND ((s.privacy = 'everyone') OR
        (s.privacy = 'contacts' AND ${friendship}) OR
        (s.privacy = 'contacts_except' AND ${friendship} AND NOT EXISTS
          (SELECT 1 FROM status_audience sa WHERE sa.status_id = s.id AND sa.user_id = ?3)) OR
        (s.privacy = 'only_share_with' AND ${friendship} AND EXISTS
          (SELECT 1 FROM status_audience sa WHERE sa.status_id = s.id AND sa.user_id = ?3)))
      AND (coalesce(ps.status_visibility, 'contacts') = 'everyone' OR
        (coalesce(ps.status_visibility, 'contacts') = 'contacts' AND ${friendship}))`)
    .bind(viewId, id, userId);
  // Increment only for the row inserted by this attempt. Keeping both writes
  // in one D1 transaction prevents a failed counter update from consuming the
  // unique view and making all subsequent retries silently skip the count.
  const countWrite = c.env.DB.prepare(`UPDATE statuses SET view_count = view_count + 1 WHERE id = ?1
    AND EXISTS (SELECT 1 FROM status_views WHERE id = ?2 AND status_id = ?1 AND viewer_id = ?3)`)
    .bind(id, viewId, userId);
  const [inserted] = await c.env.DB.batch([viewWrite, countWrite]);

  if (!inserted.meta.changes) {
    // A duplicate is successful only while the current status is still visible.
    const current = await c.env.DB.prepare("SELECT user_id, privacy FROM statuses WHERE id = ? AND datetime(expires_at) > datetime('now')")
      .bind(id).first<{ user_id: string; privacy: string }>();
    if (!current || !(await statusVisibleTo(c.env, current.user_id, userId, current.privacy, id))) return c.json({ error: 'Status not found' }, 404);
    return c.json({ success: true });
  }

  if (inserted.meta.changes > 0) {
    // Tell the status owner so their viewer list / view count updates live
    // while they're looking at it.
    const viewer = await c.env.DB.prepare('SELECT full_name, username, avatar_url FROM users WHERE id = ?')
      .bind(userId)
      .first<{ full_name: string; username: string | null; avatar_url: string | null }>();
    const [profile] = await applyPrivacyToList(c.env, statusRow.user_id, [{ id: userId, ...viewer }]);
    await broadcastToUser(c.env, statusRow.user_id, {
      type: 'status:view',
      status_id: id,
      viewer_id: userId,
      viewer_profile: viewer ? profile : undefined
    });
  }

  return c.json({ success: true });
});

status.get('/:id/views', async (c) => {
  const id = c.req.param('id');
  const owned = await c.env.DB.prepare('SELECT 1 FROM statuses WHERE id = ? AND user_id = ?').bind(id, c.get('userId')).first();
  if (!owned) return c.json({ error: 'Status not found' }, 404);
  const { results } = await c.env.DB.prepare(
    `SELECT sv.*, u.full_name, u.username, u.avatar_url FROM status_views sv
     JOIN users u ON u.id = sv.viewer_id
     JOIN statuses s ON s.id = sv.status_id
     WHERE sv.status_id = ? AND sv.viewer_id != s.user_id
     ORDER BY sv.viewed_at DESC`
  )
    .bind(id)
    .all<{ viewer_id: string; avatar_url: string | null; [key: string]: unknown }>();
  const rows = results ?? [];
  const profiles = await applyPrivacyToList(c.env, c.get('userId'), rows.map(row => ({ id: row.viewer_id, avatar_url: row.avatar_url })));
  return c.json({ views: rows.map((row, i) => ({ ...row, avatar_url: profiles[i].avatar_url })) });
});

status.delete('/:id', limitStatus, async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id');
  const row = await c.env.DB.prepare(
    'SELECT content_url, thumbnail_url, privacy FROM statuses WHERE id = ? AND user_id = ?'
  ).bind(id, userId).first<{ content_url: string | null; thumbnail_url: string | null; privacy: string }>();
  // Keep deletion idempotent and non-enumerating, but a missing or foreign
  // status must be a true no-op: it must not touch rows keyed by a guessed id.
  if (!row) return c.json({ success: true, media_cleanup_pending: false });

  const keys = [row.content_url, row.thumbnail_url].map((address) => localMediaKey(c.env, address))
    .filter((parsed) => parsed.local && parsed.key).map((parsed) => parsed.key!);
  const markLifecycle = keys.map((key) => c.env.DB.prepare(
    `UPDATE media_attachments SET media_type = 'status' WHERE file_path = ?1
     AND EXISTS (SELECT 1 FROM statuses WHERE id = ?2 AND user_id = ?3)`
  ).bind(key, id, userId));
  // Compute the audience while the audience rows still exist, so every device
  // that could see this status learns it is gone instead of keeping a ghost.
  const friendIds = await friendIdsOf(c.env, userId);
  const visibility = await Promise.all(friendIds.map((friendId) => statusVisibleTo(c.env, userId, friendId, row.privacy, id)));
  await c.env.DB.batch([
    ...markLifecycle,
    // Scope both child deletes to the still-owned parent and run them before
    // deleting that parent. This is defense-in-depth if the handler changes.
    c.env.DB.prepare(
      'DELETE FROM status_audience WHERE status_id = ? AND EXISTS (SELECT 1 FROM statuses WHERE id = ? AND user_id = ?)'
    ).bind(id, id, userId),
    c.env.DB.prepare(
      'DELETE FROM status_views WHERE status_id = ? AND EXISTS (SELECT 1 FROM statuses WHERE id = ? AND user_id = ?)'
    ).bind(id, id, userId),
    c.env.DB.prepare('DELETE FROM statuses WHERE id = ? AND user_id = ?').bind(id, userId),
  ]);
  let mediaCleanupPending = false;
  if (keys.length) {
    try {
      await deleteUnreferencedMediaKeys(c.env, keys);
    } catch (error) {
      // The D1 marker committed with the delete, so the frequent cleanup sweep
      // can retry the R2/D1 removal. A transient R2 error must not suppress the
      // deletion event or make the client believe the committed delete failed.
      mediaCleanupPending = true;
      console.error(`[status] deferred media cleanup after deleting status ${id}`, error);
    }
  }
  await Promise.all([
    // The author's other devices drop it too.
    broadcastToUser(c.env, userId, { type: 'status:deleted', status_id: id }),
    ...friendIds
      .filter((_, index) => visibility[index])
      .map((friendId) => broadcastToUser(c.env, friendId, { type: 'status:deleted', status_id: id })),
  ]);
  return c.json({ success: true, media_cleanup_pending: mediaCleanupPending });
});

// Mute/unmute a contact's status updates (hides them from /feed).
status.post('/mute', limitContact, async (c) => {
  const userId = c.get('userId');
  const { muted_user_id } = await c.req.json().catch(() => ({}));
  if (!muted_user_id) return c.json({ error: 'muted_user_id is required' }, 400);
  await c.env.DB.prepare('INSERT OR IGNORE INTO muted_statuses (user_id, muted_user_id) VALUES (?, ?)')
    .bind(userId, muted_user_id)
    .run();
  return c.json({ success: true });
});

status.delete('/mute/:mutedUserId', limitContact, async (c) => {
  const userId = c.get('userId');
  const mutedUserId = c.req.param('mutedUserId');
  await c.env.DB.prepare('DELETE FROM muted_statuses WHERE user_id = ? AND muted_user_id = ?')
    .bind(userId, mutedUserId)
    .run();
  return c.json({ success: true });
});

status.get('/muted', async (c) => {
  const userId = c.get('userId');
  const { results } = await c.env.DB.prepare('SELECT muted_user_id FROM muted_statuses WHERE user_id = ?')
    .bind(userId)
    .all<{ muted_user_id: string }>();
  return c.json({ muted: (results ?? []).map((r) => r.muted_user_id) });
});

// Muted authors' statuses, for the screen's "Muted updates" section (WhatsApp's
// list): hidden from /feed by the main query's NOT IN, but still readable and
// unmute-able from the viewer. Every privacy, block and friendship rule of
// /feed applies — only the mute filter is flipped.
status.get('/muted-feed', async (c) => {
  const userId = c.get('userId');
  const { results } = await c.env.DB.prepare(
    `SELECT s.*, u.full_name, u.username, u.avatar_url,
       EXISTS(SELECT 1 FROM status_views sv WHERE sv.status_id = s.id AND sv.viewer_id = ?) as viewed_by_me
     FROM statuses s
     JOIN users u ON u.id = s.user_id
     JOIN friendships f ON (f.user1_id = ? AND f.user2_id = s.user_id) OR (f.user2_id = ? AND f.user1_id = s.user_id)
     LEFT JOIN privacy_settings ps ON ps.user_id = s.user_id
     WHERE datetime(s.expires_at) > datetime('now')
       AND s.privacy IN ('everyone', 'contacts', 'contacts_except', 'only_share_with')
       AND coalesce(ps.status_visibility, 'contacts') IN ('everyone', 'contacts')
       AND NOT EXISTS (SELECT 1 FROM blocked_users b WHERE (b.user_id = s.user_id AND b.blocked_user_id = ?)
         OR (b.user_id = ? AND b.blocked_user_id = s.user_id))
       AND s.user_id IN (SELECT muted_user_id FROM muted_statuses WHERE user_id = ?)
     ORDER BY s.created_at ASC`
  )
    .bind(userId, userId, userId, userId, userId, userId)
    .all<{ user_id: string; avatar_url: string | null; [key: string]: unknown }>();
  const candidates = results ?? [];
  // Same bulk visibility as /feed (Phase C): friendship, blocks and the
  // account-wide gate are already guaranteed by the query — only the
  // per-post custom audience needs checking, in one query for the page.
  const custom = candidates.filter((row) => row.privacy === 'contacts_except' || row.privacy === 'only_share_with');
  const audienceByStatus = custom.length > 0
    ? await getAudienceSets(c.env, custom.map((row) => String(row.id)))
    : new Map<string, Set<string>>();
  const rows = candidates.filter((row) => {
    const privacy = String(row.privacy);
    if (privacy !== 'contacts_except' && privacy !== 'only_share_with') return true;
    const listed = audienceByStatus.get(String(row.id));
    if (!listed || listed.size === 0) return false;
    return privacy === 'contacts_except' ? !listed.has(userId) : listed.has(userId);
  });
  const profiles = await applyPrivacyToList(c.env, userId, rows.map(row => ({ id: row.user_id, avatar_url: row.avatar_url })));
  return c.json({ statuses: rows.map((row, i) => ({ ...stripStatusKeyId(row), avatar_url: profiles[i].avatar_url })) });
});

export default status;
