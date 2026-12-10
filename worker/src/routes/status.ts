import { Hono } from 'hono';
import type { Env, Variables } from '../types';
import { requireAuth } from '../middleware/auth';
import { limitSend } from '../middleware/rate-limit';
import { attachmentProofs, attachmentProofGuard, writeWithMediaReferences } from '../lib/media-access';
import { exceedsTextLimits } from '../lib/input';
import { deletedAmong, isDeletedAccount } from '../lib/deleted';
import { applyPrivacy, applyPrivacyToList, getFriendIdSet, getPrivacySettings, statusAudienceAllows, statusVisibleTo } from '../lib/privacy';
import { newId, nowIso } from '../lib/id';
import { broadcastToUser } from '../lib/realtime';
import { localMediaKey } from '../lib/media-access';
import { deleteUnreferencedMediaKeys } from '../lib/media-cleanup';

const status = new Hono<{ Bindings: Env; Variables: Variables }>();
status.use('*', requireAuth);

const STATUS_CONTENT_TYPES = new Set(['text', 'image', 'photo', 'video', 'audio']);
const STATUS_PRIVACIES = new Set(['contacts', 'everyone', 'nobody', 'contacts_except', 'only_share_with']);
const MAX_STATUS_DURATION_MS = 180_000;
const FANOUT_CHUNK = 20;
const NOT_DELETED = (ownerExpr: string) =>
  `NOT EXISTS (SELECT 1 FROM deleted_accounts da WHERE da.user_id = ${ownerExpr})`;

/** All current active (unblocked, non-deleted) friend ids for a user (order-independent friendships table). */
async function friendIdsOf(env: Env, userId: string): Promise<string[]> {
  const { results } = await env.DB.prepare(
    `SELECT CASE WHEN f.user1_id = ?1 THEN f.user2_id ELSE f.user1_id END as friend_id
     FROM friendships f
     WHERE (f.user1_id = ?1 OR f.user2_id = ?1)
       AND ${NOT_DELETED('CASE WHEN f.user1_id = ?1 THEN f.user2_id ELSE f.user1_id END')}
       AND NOT EXISTS (SELECT 1 FROM blocked_users b
         WHERE (b.user_id = f.user1_id AND b.blocked_user_id = f.user2_id)
            OR (b.user_id = f.user2_id AND b.blocked_user_id = f.user1_id))`
  )
    .bind(userId)
    .all<{ friend_id: string }>();
  return (results ?? []).map((r) => r.friend_id);
}

function hasInvalidStringField(body: Record<string, unknown>, fields: string[]): boolean {
  return fields.some((field) => body[field] !== undefined && body[field] !== null && typeof body[field] !== 'string');
}

status.post('/', limitSend, async (c) => {
  const userId = c.get('userId');
  const raw = await c.req.json().catch(() => null);
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return c.json({ error: 'Invalid status body' }, 400);
  const body = raw as Record<string, unknown>;
  if (hasInvalidStringField(body, [
    'text_content', 'caption', 'content_url', 'thumbnail_url', 'content_type',
    'background_color', 'font_style', 'privacy',
  ])) return c.json({ error: 'Invalid status field type' }, 400);
  if (exceedsTextLimits(body, {text_content:4096, caption:4096, content_url:2048, thumbnail_url:65536, content_type:64, background_color:512, font_style:512, privacy:64})) return c.json({ error: 'Status field too long' }, 400);

  const contentType = body.content_type ?? 'text';
  if (typeof contentType !== 'string' || !STATUS_CONTENT_TYPES.has(contentType)) {
    return c.json({ error: 'Unsupported status content_type' }, 400);
  }
  const duration = body.duration ?? null;
  if (duration !== null && (typeof duration !== 'number' || !Number.isFinite(duration) || duration < 0 || duration > MAX_STATUS_DURATION_MS)) {
    return c.json({ error: 'duration must be milliseconds between 0 and 180000' }, 400);
  }

  const privacy = body.privacy ?? 'contacts';
  if (typeof privacy !== 'string' || !STATUS_PRIVACIES.has(privacy)) {
    return c.json({ error: 'Unsupported status audience' }, 400);
  }
  if (body.audience_ids !== undefined && body.audience_ids !== null && !Array.isArray(body.audience_ids)) {
    return c.json({ error: 'audience_ids must be an array of friend ids' }, 400);
  }
  const rawAudience = (body.audience_ids as unknown[] | undefined) ?? [];
  if (rawAudience.some((id) => typeof id !== 'string' || !id || id.length > 128)) {
    return c.json({ error: 'Invalid audience id' }, 400);
  }
  const audienceIds = [...new Set(rawAudience as string[])];
  const customAudience = privacy === 'contacts_except' || privacy === 'only_share_with';
  if (audienceIds.length > 500 || (customAudience && audienceIds.length === 0)) {
    return c.json({ error: 'Choose at least one friend for a custom audience (maximum 500)' }, 400);
  }
  if (!customAudience && audienceIds.length > 0) return c.json({ error: 'audience_ids require a custom audience' }, 400);
  if (audienceIds.length > 0) {
    if (audienceIds.includes(userId)) return c.json({ error: 'Audience cannot include yourself' }, 400);
    const [friendSet, gone] = await Promise.all([
      getFriendIdSet(c.env, userId, audienceIds),
      deletedAmong(c.env, audienceIds),
    ]);
    if (audienceIds.some((id) => !friendSet.has(id) || gone.has(id))) {
      return c.json({ error: 'Audience can only include current friends' }, 400);
    }
  }

  const proofs = await attachmentProofs(c.env, userId, [body.content_url, body.thumbnail_url]);
  if (!proofs) return c.json({ error: 'Cannot attach this file' }, 403);
  const id = newId();
  const created_at = nowIso();
  const expires_at = new Date(Date.now() + 24 * 3600 * 1000).toISOString();

  const write = c.env.DB.prepare(
    `INSERT INTO statuses (id, user_id, content_type, content_url, text_content, background_color, font_style, thumbnail_url, duration, caption, privacy, created_at, expires_at)
     SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13
     WHERE ${attachmentProofGuard('?2', '?14', true)}`
  )
    .bind(
      id,
      userId,
      contentType,
      body.content_url ?? null,
      body.text_content ?? null,
      body.background_color ?? null,
      body.font_style ?? null,
      body.thumbnail_url ?? null,
      duration,
      body.caption ?? null,
      privacy,
      created_at,
      expires_at,
      JSON.stringify(proofs)
    );
  // Status row, media provenance/lifecycle promotion, and custom audience rows
  // commit in ONE D1 batch — even for text updates with zero media references.
  const audienceStatements = audienceIds.map((friendId) => c.env.DB.prepare(
    'INSERT INTO status_audience (status_id, user_id) VALUES (?, ?)'
  ).bind(id, friendId));
  const inserted = await writeWithMediaReferences(
    c.env, write, 'status', id, userId, [body.content_url, body.thumbnail_url], false, audienceStatements
  );
  if (!inserted.meta.changes) return c.json({ error: 'Cannot attach this file' }, 403);

  const row = await c.env.DB.prepare('SELECT * FROM statuses WHERE id = ?').bind(id).first();

  // Bounded fan-out after commit: one poster read, one settings read and one
  // friend-list read regardless of friend count. Every recipient here is an
  // active friend, so one applyPrivacy pass yields the exact redacted avatar.
  const [poster, ownerSettings, friendIds] = await Promise.all([
    c.env.DB.prepare('SELECT full_name, username, avatar_url FROM users WHERE id = ?')
      .bind(userId)
      .first<{ full_name: string; username: string | null; avatar_url: string | null }>(),
    getPrivacySettings(c.env, userId),
    friendIdsOf(c.env, userId),
  ]);
  const audienceSet = new Set(audienceIds);
  const recipients = friendIds.filter((friendId) =>
    statusAudienceAllows(privacy, ownerSettings.status_visibility, true, audienceSet.size, audienceSet.has(friendId))
  );
  const redacted = applyPrivacy(
    { id: userId, avatar_url: poster?.avatar_url ?? undefined },
    '__status_friend__',
    ownerSettings,
    true
  );
  for (let i = 0; i < recipients.length; i += FANOUT_CHUNK) {
    await Promise.allSettled(recipients.slice(i, i + FANOUT_CHUNK).map((friendId) => broadcastToUser(c.env, friendId, {
      type: 'status:new',
      status: { ...row, full_name: poster?.full_name, username: poster?.username, avatar_url: redacted.avatar_url }
    })));
  }

  return c.json({ status: row }, 201);
});

status.get('/mine', async (c) => {
  const userId = c.get('userId');
  const { results } = await c.env.DB.prepare(
    `SELECT s.id, s.user_id, s.content_type, s.content_url, s.text_content, s.background_color,
            s.font_style, s.thumbnail_url, s.duration, s.caption, s.privacy, s.created_at, s.expires_at,
            (SELECT COUNT(*) FROM status_views sv WHERE sv.status_id = s.id AND sv.viewer_id != s.user_id) as view_count
     FROM statuses s
     WHERE s.user_id = ? AND datetime(s.expires_at) > datetime('now')
     ORDER BY s.created_at ASC`
  )
    .bind(userId)
    .all();
  return c.json({ statuses: results ?? [] });
});

// Statuses from friends, grouped by user. Includes whether the current
// viewer has already seen each one, so the client doesn't need a second
// round trip just to render the unviewed/viewed ring around an avatar.
// Ordered oldest-first so a contact's multiple updates play back in the
// order they actually happened (WhatsApp-style) — the client re-sorts
// which *contact* appears first by most-recent activity separately.
status.get('/feed', async (c) => {
  const userId = c.get('userId');
  // Set-based exact audience filtering in SQL: one feed query plus one batched
  // privacy pass, independent of friend or status count (well under D1's 50-query cap).
  const { results } = await c.env.DB.prepare(
    `SELECT s.*, u.full_name, u.username, u.avatar_url,
       EXISTS(SELECT 1 FROM status_views sv WHERE sv.status_id = s.id AND sv.viewer_id = ?1) as viewed_by_me
     FROM statuses s
     JOIN users u ON u.id = s.user_id
     JOIN friendships f ON (f.user1_id = ?1 AND f.user2_id = s.user_id) OR (f.user2_id = ?1 AND f.user1_id = s.user_id)
     LEFT JOIN privacy_settings ps ON ps.user_id = s.user_id
     WHERE datetime(s.expires_at) > datetime('now')
       AND ${NOT_DELETED('s.user_id')}
       AND (
         (s.privacy = 'everyone' AND coalesce(ps.status_visibility, 'contacts') = 'everyone')
         OR (s.privacy = 'contacts' AND coalesce(ps.status_visibility, 'contacts') IN ('everyone', 'contacts'))
         OR (s.privacy = 'contacts_except' AND coalesce(ps.status_visibility, 'contacts') IN ('everyone', 'contacts')
           AND EXISTS (SELECT 1 FROM status_audience sa WHERE sa.status_id = s.id)
           AND NOT EXISTS (SELECT 1 FROM status_audience sa WHERE sa.status_id = s.id AND sa.user_id = ?1))
         OR (s.privacy = 'only_share_with' AND coalesce(ps.status_visibility, 'contacts') IN ('everyone', 'contacts')
           AND EXISTS (SELECT 1 FROM status_audience sa WHERE sa.status_id = s.id AND sa.user_id = ?1))
       )
       AND NOT EXISTS (SELECT 1 FROM blocked_users b WHERE (b.user_id = s.user_id AND b.blocked_user_id = ?1)
         OR (b.user_id = ?1 AND b.blocked_user_id = s.user_id))
       AND s.user_id NOT IN (SELECT muted_user_id FROM muted_statuses WHERE user_id = ?1)
     ORDER BY s.created_at ASC`
  )
    .bind(userId)
    .all<{ user_id: string; avatar_url: string | null; [key: string]: unknown }>();
  const rows = results ?? [];
  const profiles = await applyPrivacyToList(c.env, userId, rows.map(row => ({ id: row.user_id, avatar_url: row.avatar_url })));
  return c.json({ statuses: rows.map((row, i) => ({ ...row, avatar_url: profiles[i].avatar_url })) });
});

status.post('/:id/view', async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id');

  const liveStatusSql = `SELECT user_id, privacy FROM statuses s WHERE s.id = ?1 AND datetime(s.expires_at) > datetime('now') AND ${NOT_DELETED('s.user_id')}`;
  const statusRow = await c.env.DB.prepare(liveStatusSql)
    .bind(id)
    .first<{ user_id: string; privacy: string }>();
  if (!statusRow || !(await statusVisibleTo(c.env, statusRow.user_id, userId, statusRow.privacy, id))) return c.json({ error: 'Status not found' }, 404);

  // Viewing your own status is not a "view" — don't record it, don't count
  // it, and don't notify yourself.
  if (statusRow.user_id === userId) {
    return c.json({ success: true });
  }

  // Repeat the audience, block, tombstone and expiry checks in the write, because
  // the status may have changed since it was read above. Both audience settings
  // must independently permit the viewer, and custom lists fail closed when empty.
  const friendship = `EXISTS (SELECT 1 FROM friendships f WHERE
    (f.user1_id = s.user_id AND f.user2_id = ?3) OR (f.user1_id = ?3 AND f.user2_id = s.user_id))`;
  const viewId = newId();
  const viewWrite = c.env.DB.prepare(`INSERT OR IGNORE INTO status_views (id, status_id, viewer_id)
    SELECT ?1, s.id, ?3 FROM statuses s LEFT JOIN privacy_settings ps ON ps.user_id = s.user_id
    WHERE s.id = ?2 AND datetime(s.expires_at) > datetime('now')
      AND ${NOT_DELETED('s.user_id')}
      AND NOT EXISTS (SELECT 1 FROM blocked_users b WHERE
        (b.user_id = s.user_id AND b.blocked_user_id = ?3) OR (b.user_id = ?3 AND b.blocked_user_id = s.user_id))
      AND ((s.privacy = 'everyone' AND coalesce(ps.status_visibility, 'contacts') = 'everyone') OR
        (s.privacy = 'contacts' AND ${friendship}) OR
        (s.privacy = 'contacts_except' AND ${friendship}
          AND EXISTS (SELECT 1 FROM status_audience sa WHERE sa.status_id = s.id)
          AND NOT EXISTS (SELECT 1 FROM status_audience sa WHERE sa.status_id = s.id AND sa.user_id = ?3)) OR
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
    const current = await c.env.DB.prepare(liveStatusSql)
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
       AND ${NOT_DELETED('sv.viewer_id')}
     ORDER BY sv.viewed_at DESC`
  )
    .bind(id)
    .all<{ viewer_id: string; avatar_url: string | null; [key: string]: unknown }>();
  const rows = results ?? [];
  const profiles = await applyPrivacyToList(c.env, c.get('userId'), rows.map(row => ({ id: row.viewer_id, avatar_url: row.avatar_url })));
  return c.json({ views: rows.map((row, i) => ({ ...row, avatar_url: profiles[i].avatar_url })) });
});

status.delete('/:id', async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id');
  const row = await c.env.DB.prepare(
    'SELECT content_url, thumbnail_url, privacy FROM statuses WHERE id = ? AND user_id = ?'
  ).bind(id, userId).first<{ content_url: string | null; thumbnail_url: string | null; privacy: string }>();
  // Snapshot the permitted audience before DELETE cascades `status_audience` away, using the
  // exact same predicate as POST fan-out (owner settings + active unblocked friends + selection).
  const recipients: string[] = [];
  if (row) {
    const custom = row.privacy === 'contacts_except' || row.privacy === 'only_share_with';
    const [ownerSettings, friendIds, selected] = await Promise.all([
      getPrivacySettings(c.env, userId),
      friendIdsOf(c.env, userId),
      custom
        ? c.env.DB.prepare('SELECT user_id FROM status_audience WHERE status_id = ?').bind(id).all<{ user_id: string }>()
        : Promise.resolve({ results: [] as Array<{ user_id: string }> }),
    ]);
    const audienceSet = new Set((selected.results ?? []).map((r) => r.user_id));
    for (const friendId of friendIds) {
      if (statusAudienceAllows(row.privacy, ownerSettings.status_visibility, true, audienceSet.size, audienceSet.has(friendId))) {
        recipients.push(friendId);
      }
    }
  }
  const keys = row ? [row.content_url, row.thumbnail_url].map((address) => localMediaKey(c.env, address))
    .filter((parsed) => parsed.local && parsed.key).map((parsed) => parsed.key!) : [];
  const markLifecycle = keys.map((key) => c.env.DB.prepare(
    `UPDATE media_attachments SET media_type = 'status' WHERE file_path = ?1
     AND EXISTS (SELECT 1 FROM statuses WHERE id = ?2 AND user_id = ?3)`
  ).bind(key, id, userId));
  const writes = await c.env.DB.batch([
    ...markLifecycle,
    c.env.DB.prepare('DELETE FROM statuses WHERE id = ? AND user_id = ?').bind(id, userId),
  ]);
  const deleted = (writes[writes.length - 1]?.meta.changes ?? 0) > 0;
  if (keys.length) {
    await deleteUnreferencedMediaKeys(c.env, keys).catch((err) => {
      console.error('[status] post-delete liveness check failed; keeping R2 bytes for sweep:', String(err).slice(0, 200));
      return 0;
    });
  }
  if (deleted) {
    // After commit: tell the author (other devices / open viewer) and only permitted viewers.
    const targets = [userId, ...recipients];
    for (let i = 0; i < targets.length; i += FANOUT_CHUNK) {
      await Promise.allSettled(targets.slice(i, i + FANOUT_CHUNK).map((targetId) =>
        broadcastToUser(c.env, targetId, { type: 'status:deleted', id, user_id: userId })
      ));
    }
  }
  return c.json({ success: true });
});

// Mute/unmute a contact's status updates (hides them from /feed).
status.post('/mute', async (c) => {
  const userId = c.get('userId');
  const body = await c.req.json().catch(() => ({}));
  const mutedUserId = body?.muted_user_id;
  if (typeof mutedUserId !== 'string' || !mutedUserId || mutedUserId.length > 128) {
    return c.json({ error: 'Valid muted_user_id is required' }, 400);
  }
  if (mutedUserId === userId) return c.json({ error: 'Cannot mute yourself' }, 400);
  const target = await c.env.DB.prepare('SELECT id FROM users WHERE id = ?').bind(mutedUserId).first<{ id: string }>();
  if (!target || (await isDeletedAccount(c.env, mutedUserId))) return c.json({ error: 'User not found' }, 400);
  await c.env.DB.prepare('INSERT OR IGNORE INTO muted_statuses (user_id, muted_user_id) VALUES (?, ?)')
    .bind(userId, mutedUserId)
    .run();
  return c.json({ success: true });
});

status.delete('/mute/:mutedUserId', async (c) => {
  const userId = c.get('userId');
  const mutedUserId = c.req.param('mutedUserId');
  await c.env.DB.prepare('DELETE FROM muted_statuses WHERE user_id = ? AND muted_user_id = ?')
    .bind(userId, mutedUserId)
    .run();
  return c.json({ success: true });
});

status.get('/muted', async (c) => {
  const userId = c.get('userId');
  const { results } = await c.env.DB.prepare(
    `SELECT ms.muted_user_id FROM muted_statuses ms
     JOIN users u ON u.id = ms.muted_user_id
     WHERE ms.user_id = ?1 AND ${NOT_DELETED('ms.muted_user_id')}`
  )
    .bind(userId)
    .all<{ muted_user_id: string }>();
  return c.json({ muted: (results ?? []).map((r) => r.muted_user_id) });
});

export default status;
