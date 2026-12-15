import { Hono } from 'hono';
import type { Env, Variables } from '../types';
import { requireAuth } from '../middleware/auth';
import { limitSend } from '../middleware/rate-limit';
import { attachmentProofs, attachmentProofGuard, localMediaKey, writeWithMediaReferences } from '../lib/media-access';
import { decodeExact, exceedsTextLimits, DIRECT_MESSAGE_TYPES, SEALED_CONTENT_BYTES, SPKI_BYTES, TEXT_CONTENT_BYTES } from '../lib/input';
import { mayMessage } from '../lib/contacts';
import { registeredIdentityKey } from '../lib/keys';
import { newId, nowIso } from '../lib/id';
import { broadcastToUser } from '../lib/realtime';
import { getPresenceMap, withPresence } from '../lib/presence';
import { applyPrivacyToList, getPrivacySettings, getPrivacySettingsMap } from '../lib/privacy';

const messages = new Hono<{ Bindings: Env; Variables: Variables }>();
messages.use('*', requireAuth);

/** A sealed message or edit named an identity key the recipient does not (or no longer) have. */
const IDENTITY_CHANGED = { error: 'The recipient has registered different keys', code: 'identity_changed' };

/** Migration 0010 adds messages.delivered_at; degrade cleanly until applied. */
function isMissingDeliveredColumn(err: unknown): boolean {
  return String(err).toLowerCase().includes('no such column: delivered_at');
}

/** Migration 0011 adds disappearing_settings + messages.(expires_at, view_once, viewed_at). */
function isMissingStep5Schema(err: unknown): boolean {
  const s = String(err).toLowerCase();
  return (
    s.includes('no such table: disappearing_settings') ||
    s.includes('no such column: expires_at') ||
    s.includes('no such column: view_once') ||
    s.includes('no such column: viewed_at') ||
    s.includes('no such column: status_ref') ||
    s.includes('no such column: status_type') ||
    s.includes('no column named expires_at') ||
    s.includes('no column named view_once') ||
    s.includes('no column named viewed_at') ||
    s.includes('no column named status_ref') ||
    s.includes('no column named status_type')
  );
}

const ALLOWED_DISAPPEARING_TTLS = new Set([0, 86400, 604800, 2592000, 7776000]);
const VIEW_ONCE_ALLOWED_TYPES = new Set(['image', 'video', 'e2ee']);

function orderedPair(a: string, b: string): [string, string] {
  return a < b ? [a, b] : [b, a];
}

async function getDisappearingTtl(env: Env, userA: string, userB: string): Promise<number> {
  const [u1, u2] = orderedPair(userA, userB);
  try {
    const row = await env.DB.prepare(
      'SELECT ttl_seconds FROM disappearing_settings WHERE user1_id = ? AND user2_id = ?'
    ).bind(u1, u2).first<{ ttl_seconds: number }>();
    return row?.ttl_seconds ?? 0;
  } catch (err) {
    if (isMissingStep5Schema(err)) return 0;
    throw err;
  }
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function messageJson(row: any) {
  const viewOnce = !!row.view_once;
  const viewedAt = row.viewed_at ?? undefined;
  // Once a view-once message has been opened, media URLs are never returned again.
  const openedViewOnce = viewOnce && !!viewedAt;
  return {
    id: row.id,
    sender_id: row.sender_id,
    receiver_id: row.receiver_id,
    content: openedViewOnce ? '' : row.content,
    type: row.type,
    media_url: openedViewOnce ? undefined : (row.media_url ?? undefined),
    thumbnail_url: openedViewOnce ? undefined : (row.thumbnail_url ?? undefined),
    fileName: row.file_name ?? undefined,
    fileSize: row.file_size ?? undefined,
    duration: row.duration ?? undefined,
    client_message_id: row.client_message_id ?? undefined,
    reply_to: row.reply_to ?? undefined,
    status_ref: row.status_ref ?? undefined,
    status_type: row.status_type ?? undefined,
    delivered_at: row.delivered_at ?? undefined,
    expires_at: row.expires_at ?? undefined,
    view_once: viewOnce || undefined,
    viewed_at: viewedAt,
    is_read: !!row.is_read,
    is_edited: !!row.is_edited,
    edited_at: row.edited_at ?? undefined,
    is_deleted: !!row.is_deleted,
    deleted_for: row.deleted_for ? JSON.parse(row.deleted_for) : undefined,
    reactions: row.reactions ? JSON.parse(row.reactions) : undefined,
    created_at: row.created_at,
  };
}

// Fan out a message-related event to both participants' personal realtime
// rooms. A single WebSocket per logged-in user (connected to their own
// `user:<id>` room) is enough to receive every conversation's events —
// no need for the client to join one room per contact.
async function broadcastToParticipants(env: Env, userA: string, userB: string, payload: unknown) {
  await Promise.all([broadcastToUser(env, userA, payload), broadcastToUser(env, userB, payload)]);
}

/** Direct contact is allowed only for accepted friends without a block. */
// Use within a messages UPDATE so contact authorization is checked at the
// write, not only before it. Local-only delete-for-me remains available.
const messageContactGuard = `EXISTS (SELECT 1 FROM friendships f WHERE
  (f.user1_id = messages.sender_id AND f.user2_id = messages.receiver_id) OR
  (f.user1_id = messages.receiver_id AND f.user2_id = messages.sender_id))
  AND NOT EXISTS (SELECT 1 FROM blocked_users b WHERE
    (b.user_id = messages.sender_id AND b.blocked_user_id = messages.receiver_id) OR
    (b.user_id = messages.receiver_id AND b.blocked_user_id = messages.sender_id))`;

// GET /messages/with/:otherId — conversation history with another user.
// Supports ?limit= (default/max 200) and ?before= (ISO timestamp) for
// infinite-scroll pagination; always returns oldest-first.
messages.get('/with/:otherId', async (c) => {
  const userId = c.get('userId');
  const otherId = c.req.param('otherId');
  const limit = Math.min(Math.max(Number(c.req.query('limit')) || 200, 1), 200);
  const before = c.req.query('before');

  let sql = `SELECT * FROM messages WHERE (sender_id = ? AND receiver_id = ?) OR (sender_id = ? AND receiver_id = ?)`;
  const binds: unknown[] = [userId, otherId, otherId, userId];
  if (before) {
    sql += ' AND created_at < ?';
    binds.push(before);
  }
  sql += ' ORDER BY created_at DESC LIMIT ?';
  binds.push(limit);

  const { results } = await c.env.DB.prepare(sql)
    .bind(...binds)
    .all();

  // If the other person has turned off read receipts, don't show them that
  // *you've* read their messages, as one-directional as the Settings
  // screen describes it ("Show when you've read messages").
  const otherSettings = await getPrivacySettings(c.env, otherId);

  const now = nowIso();
  const msgs = (results ?? [])
    .map(messageJson)
    .filter((m) => !(m.deleted_for ?? []).includes(userId))
    .filter((m) => !m.expires_at || m.expires_at > now)
    .map((m) => (m.sender_id === userId && !otherSettings.read_receipts ? { ...m, is_read: false } : m))
    .reverse();

  return c.json({ messages: msgs });
});

// GET /messages/disappearing/:otherId — current disappearing-messages timer for a 1:1 chat.
messages.get('/disappearing/:otherId', async (c) => {
  const userId = c.get('userId');
  const otherId = c.req.param('otherId');
  if (!otherId || otherId === userId) return c.json({ error: 'Invalid chat peer' }, 400);
  if (!(await mayMessage(c.env, userId, otherId))) {
    return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);
  }
  const [u1, u2] = orderedPair(userId, otherId);
  try {
    const row = await c.env.DB.prepare(
      'SELECT ttl_seconds, updated_by, updated_at FROM disappearing_settings WHERE user1_id = ? AND user2_id = ?'
    ).bind(u1, u2).first<{ ttl_seconds: number; updated_by: string | null; updated_at: string | null }>();
    return c.json({
      ttl_seconds: row?.ttl_seconds ?? 0,
      updated_by: row?.updated_by ?? undefined,
      updated_at: row?.updated_at ?? undefined,
    });
  } catch (err) {
    if (isMissingStep5Schema(err)) return c.json({ ttl_seconds: 0 });
    throw err;
  }
});

// PUT /messages/disappearing/:otherId — set disappearing-messages timer (0 = Off, 24h, 7d, 30d, 90d).
messages.put('/disappearing/:otherId', async (c) => {
  const userId = c.get('userId');
  const otherId = c.req.param('otherId');
  if (!otherId || otherId === userId) return c.json({ error: 'Invalid chat peer' }, 400);
  if (!(await mayMessage(c.env, userId, otherId))) {
    return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);
  }
  const body = await c.req.json().catch(() => ({}));
  const ttl = Number(body?.ttl_seconds);
  if (!Number.isInteger(ttl) || !ALLOWED_DISAPPEARING_TTLS.has(ttl)) {
    return c.json({ error: 'ttl_seconds must be one of 0, 86400, 604800, 2592000, 7776000' }, 400);
  }
  const [u1, u2] = orderedPair(userId, otherId);
  const updatedAt = nowIso();
  try {
    await c.env.DB.prepare(
      `INSERT INTO disappearing_settings (user1_id, user2_id, ttl_seconds, updated_by, updated_at)
       VALUES (?1, ?2, ?3, ?4, ?5)
       ON CONFLICT(user1_id, user2_id) DO UPDATE SET
         ttl_seconds = excluded.ttl_seconds,
         updated_by = excluded.updated_by,
         updated_at = excluded.updated_at`
    ).bind(u1, u2, ttl, userId, updatedAt).run();
  } catch (err) {
    if (isMissingStep5Schema(err)) {
      return c.json({ error: 'Disappearing messages require migration 0011', code: 'migration_required' }, 503);
    }
    throw err;
  }

  await broadcastToParticipants(c.env, userId, otherId, {
    type: 'disappearing:updated',
    user1_id: u1,
    user2_id: u2,
    ttl_seconds: ttl,
    updated_by: userId,
    updated_at: updatedAt,
  });

  return c.json({ ttl_seconds: ttl, updated_by: userId, updated_at: updatedAt });
});

// GET /messages/chats — chat list: active (unblocked) friends + last message + unread count
messages.get('/chats', async (c) => {
  const userId = c.get('userId');
  const { results: friendRows } = await c.env.DB.prepare(
    `SELECT u.* FROM friendships f
     JOIN users u ON u.id = (CASE WHEN f.user1_id = ?1 THEN f.user2_id ELSE f.user1_id END)
     WHERE (f.user1_id = ?1 OR f.user2_id = ?1)
       AND NOT EXISTS (SELECT 1 FROM blocked_users b
         WHERE (b.user_id = f.user1_id AND b.blocked_user_id = f.user2_id)
            OR (b.user_id = f.user2_id AND b.blocked_user_id = f.user1_id))`
  )
    .bind(userId)
    .all();

  const chats = [];
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const rows = (friendRows ?? []) as any[];
  const presenceMap = await getPresenceMap(c.env, rows.map((u) => u.id));
  const profiles = await applyPrivacyToList(
    c.env,
    userId,
    rows.map((u) =>
      withPresence(
        { id: u.id, full_name: u.full_name, username: u.username, avatar_url: u.avatar_url },
        presenceMap.get(u.id)
      )
    )
  );
  const now = nowIso();
  /*
   * Last message and unread count for every friend — in batches, not one round trip each.
   *
   * This loop used to `await` two D1 queries per friend: 100 friends meant 200 sequential
   * trips to the database inside this single request, and the chat list waited for all of
   * them before answering (the "one item at a time" checkout). The SQL is unchanged — the
   * same statements, the same rows — they now travel to D1 in batches of 50 friends, so the
   * whole list costs a handful of trips no matter how many contacts exist.
   */
  const BATCH_ROWS = 50;
  const lastByPeer = new Map<string, Record<string, unknown> | null>();
  const unreadByPeer = new Map<string, number>();
  const runBatch = (slice: typeof rows, step5: boolean) => {
    // Exclude expired disappearing messages from chat preview & unread count.
    const lastSql = step5
      ? `SELECT * FROM messages
         WHERE ((sender_id = ?1 AND receiver_id = ?2) OR (sender_id = ?2 AND receiver_id = ?1))
           AND (expires_at IS NULL OR expires_at > ?3)
         ORDER BY created_at DESC LIMIT 1`
      : `SELECT * FROM messages WHERE (sender_id = ? AND receiver_id = ?) OR (sender_id = ? AND receiver_id = ?)
         ORDER BY created_at DESC LIMIT 1`;
    const unreadSql = step5
      ? `SELECT COUNT(*) as n FROM messages
         WHERE sender_id = ?1 AND receiver_id = ?2 AND is_read = 0
           AND (expires_at IS NULL OR expires_at > ?3)`
      : `SELECT COUNT(*) as n FROM messages WHERE sender_id = ? AND receiver_id = ? AND is_read = 0`;
    const stmts = [
      ...slice.map((u) =>
        step5
          ? c.env.DB.prepare(lastSql).bind(userId, u.id, now)
          : c.env.DB.prepare(lastSql).bind(userId, u.id, u.id, userId)
      ),
      ...slice.map((u) =>
        step5
          ? c.env.DB.prepare(unreadSql).bind(u.id, userId, now)
          : c.env.DB.prepare(unreadSql).bind(u.id, userId)
      ),
    ];
    return c.env.DB.batch(stmts);
  };
  for (let start = 0; start < rows.length; start += BATCH_ROWS) {
    const slice = rows.slice(start, start + BATCH_ROWS);
    let results: Awaited<ReturnType<typeof runBatch>>;
    try {
      results = await runBatch(slice, true);
    } catch (err) {
      // A deployment whose migrations are behind: same list, without the step-5 columns.
      if (!isMissingStep5Schema(err)) throw err;
      results = await runBatch(slice, false);
    }
    slice.forEach((u, idx) => {
      const lastRow = results[idx]?.results?.[0] as Record<string, unknown> | undefined;
      lastByPeer.set(u.id, lastRow ?? null);
      const unreadRow = results[slice.length + idx]?.results?.[0] as { n?: number } | undefined;
      unreadByPeer.set(u.id, Number(unreadRow?.n ?? 0));
    });
  }
  // The read-receipt privacy check (below) used to ask per friend too; one batched lookup
  // covers every friend whose newest message is ours and already read.
  const receiptPeers = rows
    .filter((u) => {
      const last = lastByPeer.get(u.id);
      return !!last && last.sender_id === userId && last.is_read;
    })
    .map((u) => u.id);
  const receiptSettings: Map<string, { read_receipts: number }> =
    receiptPeers.length > 0 ? await getPrivacySettingsMap(c.env, receiptPeers) : new Map();
  for (let i = 0; i < rows.length; i++) {
    const u = rows[i];
    const last = lastByPeer.get(u.id) ?? null;
    const unreadCount = unreadByPeer.get(u.id) ?? 0;
    let lastMessage = last ? messageJson(last) : undefined;
    if (lastMessage && lastMessage.sender_id === userId && lastMessage.is_read) {
      const theirSettings = receiptSettings.get(u.id);
      if (theirSettings && !theirSettings.read_receipts) lastMessage = { ...lastMessage, is_read: false };
    }
    chats.push({
      user_id: u.id,
      status: 'accepted',
      profile: profiles[i],
      lastMessage,
      unreadCount,
    });
  }
  // Most recent conversation first.
  chats.sort((a, b) => {
    const at = a.lastMessage?.created_at ?? '';
    const bt = b.lastMessage?.created_at ?? '';
    return bt.localeCompare(at);
  });
  return c.json({ chats });
});

messages.post('/', limitSend, async (c) => {
  const userId = c.get('userId');
  const body = await c.req.json().catch(() => ({}));
  const { receiver_id, content = '', type = 'text', client_message_id } = body;
  if ((body.content != null && typeof body.content !== 'string') || body.content === null || exceedsTextLimits(body, {receiver_id:512, content: type === 'e2ee' ? SEALED_CONTENT_BYTES : TEXT_CONTENT_BYTES, type:512, client_message_id:512, media_url:2048, thumbnail_url:65536, fileName:512, fileSize:512, duration:512, reply_to:512, status_ref:512, status_type:32, recipient_identity_key:512})) return c.json({ error: 'Invalid or oversized message' }, 400);
  if (typeof receiver_id !== 'string' || !receiver_id) return c.json({ error: 'receiver_id is required' }, 400);
  // A status quote names the update it answers and what kind it is — nothing else.
  if (body.status_ref != null && (typeof body.status_ref !== 'string' || !body.status_ref)) return c.json({ error: 'Invalid or oversized message' }, 400);
  if (body.status_type != null && !['text', 'image', 'video'].includes(body.status_type as string)) return c.json({ error: 'Unknown status type' }, 400);
  if (typeof type !== 'string' || !DIRECT_MESSAGE_TYPES.has(type)) return c.json({ error: 'Unknown message type' }, 400);
  const viewOnce = body.view_once === true;
  if (viewOnce && !VIEW_ONCE_ALLOWED_TYPES.has(type)) {
    return c.json({ error: 'View-once is only supported for photos and videos' }, 400);
  }
  // A sealed message must say which identity key it was sealed for (public
  // material only). It is compared below, never stored and never echoed.
  const sealedFor = type === 'e2ee' ? body.recipient_identity_key : null;
  if (type === 'e2ee' && !decodeExact(sealedFor, SPKI_BYTES)) return c.json({ error: 'Sealed messages must name the recipient identity key' }, 400);
  // The envelope is bound to this id; without it the recipient cannot open it.
  if (type === 'e2ee' && (typeof client_message_id !== 'string' || !client_message_id)) return c.json({ error: 'Sealed messages must carry a client_message_id' }, 400);
  if (receiver_id === userId) return c.json({ error: 'Cannot message yourself' }, 400);
  if (!(await mayMessage(c.env, userId, receiver_id))) return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);
  // Idempotent retry support must run before attachment proofs: a successful
  // view-once send permanently reserves its asset, so a safe retry no longer
  // has ordinary upload permission to prove but must still return the original.
  if (client_message_id) {
    const existing = await c.env.DB.prepare('SELECT * FROM messages WHERE sender_id = ? AND client_message_id = ?')
      .bind(userId, client_message_id)
      .first();
    if (existing) return c.json({ message: messageJson(existing) });
  }

  const mediaProofs = await attachmentProofs(c.env, userId, [body.media_url, body.thumbnail_url]);
  if (!mediaProofs) return c.json({ error: 'Cannot attach this file' }, 403);

  // Sealed for an identity key the recipient no longer has (reinstall, new
  // phone) or never had: nobody could ever open it. Refuse instead of storing
  // it, so the sender starts a new session and seals again. This runs after
  // the contact check above — a stranger gets the 403 and learns nothing
  // about key state — and after the idempotent replay, so a message already
  // stored is still acknowledged.
  if (type === 'e2ee' && (await registeredIdentityKey(c.env, receiver_id)) !== sealedFor) return c.json(IDENTITY_CHANGED, 409);

  const id = newId();
  const created_at = nowIso();
  const ttlSeconds = await getDisappearingTtl(c.env, userId, receiver_id);
  const expires_at = ttlSeconds > 0
    ? new Date(Date.now() + ttlSeconds * 1000).toISOString()
    : null;

  // Every field of the row we're about to insert is already known here —
  // there's no DB-generated column (defaults are all 0/null for a brand
  // new message) — so build the response/broadcast payload straight from
  // those values instead of writing the row and then reading it back out
  // of D1 a second time. Publish only after the database write succeeds.
  const msg = messageJson({
    id,
    sender_id: userId,
    receiver_id,
    content,
    type,
    media_url: body.media_url ?? null,
    thumbnail_url: body.thumbnail_url ?? null,
    file_name: body.fileName ?? null,
    file_size: body.fileSize ?? null,
    duration: body.duration ?? null,
    client_message_id: client_message_id ?? null,
    reply_to: body.reply_to ?? null,
    status_ref: body.status_ref ?? null,
    status_type: body.status_type ?? null,
    expires_at,
    view_once: viewOnce ? 1 : 0,
    viewed_at: null,
    is_read: 0,
    is_edited: 0,
    edited_at: null,
    is_deleted: 0,
    deleted_for: null,
    reactions: null,
    created_at,
  });

  let inserted: D1Result;
  try {
    const write = c.env.DB.prepare(
      `INSERT INTO messages (id, sender_id, receiver_id, content, type, media_url, thumbnail_url, file_name, file_size, duration, client_message_id, reply_to, status_ref, status_type, expires_at, view_once, created_at)
       SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16, ?17
       WHERE EXISTS (SELECT 1 FROM friendships f WHERE
         (f.user1_id = ?2 AND f.user2_id = ?3) OR (f.user1_id = ?3 AND f.user2_id = ?2))
       AND NOT EXISTS (SELECT 1 FROM blocked_users b WHERE
         (b.user_id = ?2 AND b.blocked_user_id = ?3) OR (b.user_id = ?3 AND b.blocked_user_id = ?2))
       AND ${attachmentProofGuard('?2', '?18')}`
    ).bind(
      id,
      userId,
      receiver_id,
      content,
      type,
      body.media_url ?? null,
      body.thumbnail_url ?? null,
      body.fileName ?? null,
      body.fileSize ?? null,
      body.duration ?? null,
      client_message_id ?? null,
      body.reply_to ?? null,
      body.status_ref ?? null,
      body.status_type ?? null,
      expires_at,
      viewOnce ? 1 : 0,
      created_at,
      JSON.stringify(mediaProofs)
    );
    inserted = await writeWithMediaReferences(c.env, write, 'message', id, userId, [body.media_url, body.thumbnail_url], viewOnce);
  } catch (err) {
    if (!isMissingStep5Schema(err)) throw err;
    const legacyWrite = c.env.DB.prepare(
      `INSERT INTO messages (id, sender_id, receiver_id, content, type, media_url, thumbnail_url, file_name, file_size, duration, client_message_id, reply_to, created_at)
       SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13
       WHERE EXISTS (SELECT 1 FROM friendships f WHERE
         (f.user1_id = ?2 AND f.user2_id = ?3) OR (f.user1_id = ?3 AND f.user2_id = ?2))
       AND NOT EXISTS (SELECT 1 FROM blocked_users b WHERE
         (b.user_id = ?2 AND b.blocked_user_id = ?3) OR (b.user_id = ?3 AND b.blocked_user_id = ?2))
       AND ${attachmentProofGuard('?2', '?14')}`
    ).bind(
      id,
      userId,
      receiver_id,
      content,
      type,
      body.media_url ?? null,
      body.thumbnail_url ?? null,
      body.fileName ?? null,
      body.fileSize ?? null,
      body.duration ?? null,
      client_message_id ?? null,
      body.reply_to ?? null,
      created_at,
      JSON.stringify(mediaProofs)
    );
    inserted = await writeWithMediaReferences(c.env, legacyWrite, 'message', id, userId, [body.media_url, body.thumbnail_url], viewOnce);
  }
  if (!inserted.meta.changes) return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);
  // Fan out only after the row is durable.
  await broadcastToParticipants(c.env, userId, receiver_id, { type: 'message:new', message: msg });

  return c.json({ message: msg }, 201);
});

// POST /messages/:id/view-once — recipient opens a view-once photo/video once.
// Atomically wipes media URLs + marks viewed_at, removes unreferenced R2 blobs,
// and broadcasts message:view-once-opened to both participants.
messages.post('/:id/view-once', async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id');

  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const row = await c.env.DB.prepare('SELECT * FROM messages WHERE id = ?').bind(id).first<any>();
  if (!row || (row.sender_id !== userId && row.receiver_id !== userId)) {
    return c.json({ error: 'Message not found' }, 404);
  }
  if (row.receiver_id !== userId) {
    return c.json({ error: 'Only the recipient can open a view-once message' }, 403);
  }
  if (!row.view_once) {
    return c.json({ error: 'This message is not view-once' }, 400);
  }
  if (row.viewed_at) {
    const acknowledgement = await c.req.json().catch(() => ({}));
    if (acknowledgement.downloaded === true) return c.json({ ok: true, id, viewed_at: row.viewed_at });
    return c.json({ error: 'This view-once media has already been opened', viewed_at: row.viewed_at }, 410);
  }

  const viewedAt = nowIso();
  const candidateKeys = new Set<string>();
  for (const addr of [row.media_url, row.thumbnail_url]) {
    const parsed = localMediaKey(c.env, addr);
    if (parsed.local && parsed.key) candidateKeys.add(parsed.key);
  }
  try {
    const claim = c.env.DB.prepare(
      `UPDATE messages
       SET viewed_at = ?1, media_url = NULL, thumbnail_url = NULL, content = ''
       WHERE id = ?2 AND receiver_id = ?3 AND view_once = 1 AND viewed_at IS NULL`
    ).bind(viewedAt, id, userId);
    const revoke = [...candidateKeys].map((key) => c.env.DB.prepare(
      `UPDATE media_attachments SET media_type = 'view_once_consumed', sealed_for_user = NULL,
         sealed_for_group = NULL, created_at = '2000-01-01 00:00:00'
       WHERE file_path = ?1 AND EXISTS (SELECT 1 FROM messages WHERE id = ?2 AND viewed_at = ?3)`
    ).bind(key, id, viewedAt));
    const results = await c.env.DB.batch([claim, ...revoke]);
    if (!results[0].meta.changes) {
      return c.json({ error: 'This view-once media has already been opened' }, 410);
    }
  } catch (err) {
    if (isMissingStep5Schema(err)) {
      return c.json({ error: 'View-once media requires migration 0011', code: 'migration_required' }, 503);
    }
    throw err;
  }

  // Clean up R2 blobs if no other live row references them.
  for (const key of candidateKeys) {
    await c.env.DB.prepare('DELETE FROM media_references WHERE owner_type = ? AND owner_id = ? AND file_path = ?')
      .bind('message', id, key).run().catch(() => undefined);
    const stillUsed = await c.env.DB.prepare(
      'SELECT 1 FROM media_references WHERE file_path = ? LIMIT 1'
    ).bind(key).first().catch(() => null);
    if (!stillUsed) {
      await c.env.MEDIA.delete(key).catch(() => undefined);
      await c.env.DB.prepare('DELETE FROM media_attachments WHERE file_path = ?').bind(key).run().catch(() => undefined);
    }
  }

  await broadcastToParticipants(c.env, row.sender_id, row.receiver_id, {
    type: 'message:view-once-opened',
    id,
    sender_id: row.sender_id,
    receiver_id: row.receiver_id,
    viewed_at: viewedAt,
  });

  return c.json({ ok: true, id, viewed_at: viewedAt });
});

messages.patch('/:id', async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id');
  const body = await c.req.json().catch(() => null);
  const content = body?.content;
  const sealedFor = body?.recipient_identity_key;
  if (typeof content !== 'string' || exceedsTextLimits({ content }, { content: SEALED_CONTENT_BYTES })) return c.json({ error: 'Invalid or oversized content' }, 400);
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const row = await c.env.DB.prepare('SELECT * FROM messages WHERE id = ? AND sender_id = ?').bind(id, userId).first<any>();
  if (!row) return c.json({ error: 'Message not found' }, 404);
  if (row.type !== 'text' && row.type !== 'e2ee') return c.json({ error: 'Only text messages can be edited' }, 400);
  if (row.type === 'text' && exceedsTextLimits({ content }, { content: TEXT_CONTENT_BYTES })) return c.json({ error: 'Invalid or oversized content' }, 400);
  // A sealed message stays sealed. Its envelope is replaced by another
  // envelope, which — exactly as when sending — names the identity key it was
  // sealed for. Readable text can never take the place of an envelope, nor an
  // envelope the place of text.
  const sealed = row.type === 'e2ee';
  if (sealed && !decodeExact(sealedFor, SPKI_BYTES)) {
    return c.json({ error: 'An encrypted message can only be replaced by an encrypted one' }, 400);
  }
  if (!sealed && sealedFor !== undefined) {
    return c.json({ error: 'This message was sent unencrypted and cannot be replaced by an encrypted one' }, 400);
  }

  const fifteenMinutes = 15 * 60 * 1000;
  if (Date.now() - new Date(row.created_at).getTime() > fifteenMinutes) {
    return c.json({ error: 'Messages can only be edited within 15 minutes' }, 400);
  }
  if (sealed) {
    // Same order as sending: the contact check first, so somebody who may no
    // longer message the recipient learns nothing about their keys.
    if (!(await mayMessage(c.env, userId, row.receiver_id))) return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);
    if ((await registeredIdentityKey(c.env, row.receiver_id)) !== sealedFor) return c.json(IDENTITY_CHANGED, 409);
  }

  // `row` already has every column (it was a `SELECT *`), so the updated
  // row can be built in memory instead of writing then reading it back a
  // second time. Publish only after the update succeeds.
  const edited_at = nowIso();
  const updatedMsg = messageJson({ ...row, content, is_edited: 1, edited_at });

  const updated = await c.env.DB.prepare(`UPDATE messages SET content = ?, is_edited = 1, edited_at = ? WHERE id = ? AND sender_id = ? AND ${messageContactGuard}`)
    .bind(content, edited_at, id, userId).run();
  if (!updated.meta.changes) return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);
  await broadcastToParticipants(c.env, userId, row.receiver_id, { type: 'message:edit', message: updatedMsg });
  return c.json({ message: updatedMsg });
});

// DELETE /messages/:id — delete for everyone (sender only)
messages.delete('/:id', async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id');
  const row = await c.env.DB.prepare('SELECT * FROM messages WHERE id = ? AND sender_id = ?').bind(id, userId).first<{
    receiver_id: string;
  }>();
  if (!row) return c.json({ error: 'Message not found' }, 404);

  const updated = await c.env.DB.prepare(`UPDATE messages SET is_deleted = 1, content = '' WHERE id = ? AND sender_id = ? AND ${messageContactGuard}`).bind(id, userId).run();
  if (!updated.meta.changes) return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);
  await broadcastToParticipants(c.env, userId, row.receiver_id, {
    type: 'message:delete',
    messageId: id,
    sender_id: userId,
    receiver_id: row.receiver_id,
  });
  return c.json({ success: true });
});

// POST /messages/:id/delete-for-me — hide a message for the requester only.
messages.post('/:id/delete-for-me', async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id');
  // Mutate the current array in the same write, not a stale pre-read. Local
  // hiding remains permitted after blocking, but only to a message participant.
  const updated = await c.env.DB.prepare(`UPDATE messages SET deleted_for = CASE
    WHEN EXISTS (SELECT 1 FROM json_each(coalesce(deleted_for, '[]')) WHERE value = ?1) THEN deleted_for
    ELSE json_insert(coalesce(deleted_for, '[]'), '$[#]', ?1) END
    WHERE id = ?2 AND (sender_id = ?1 OR receiver_id = ?1)`).bind(userId, id).run();
  if (!updated.meta.changes) return c.json({ error: 'Message not found' }, 404);
  return c.json({ success: true });
});

messages.post('/:id/reaction', async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id');
  const { emoji, on } = await c.req.json().catch(() => ({}));
  if (typeof emoji !== 'string' || !emoji || exceedsTextLimits({emoji}, {emoji:32})) return c.json({ error: 'Invalid reaction' }, 400);
  // `on` states the result the caller wants. With it, a retry of a request
  // whose response was lost repeats the same intent instead of toggling back
  // (the Phase 1 residual: reaction retries were not idempotent). Without it,
  // the shipped toggle contract is unchanged for older app builds.
  if (on !== undefined && typeof on !== 'boolean') return c.json({ error: 'Invalid reaction' }, 400);
  // Compare-and-swap the entire JSON object. Recompute a toggle after a
  // conflicting write rather than overwriting another participant's reaction.
  for (let attempt = 0; attempt < 8; attempt++) {
    const row = await c.env.DB.prepare('SELECT reactions, sender_id, receiver_id FROM messages WHERE id = ? AND (sender_id = ? OR receiver_id = ?)').bind(id, userId, userId).first<{
      reactions: string | null;
      sender_id: string;
      receiver_id: string;
    }>();
    if (!row) return c.json({ error: 'Message not found' }, 404);

    // Emoji is user input; a null prototype makes keys such as "constructor"
    // and "__proto__" ordinary reaction keys rather than object properties.
    const reactions: Record<string, string[]> = Object.assign(Object.create(null), row.reactions ? JSON.parse(row.reactions) : {});
    if (!Object.hasOwn(reactions, emoji) && Object.keys(reactions).length >= 64) {
      const otherId = row.sender_id === userId ? row.receiver_id : row.sender_id;
      if (!(await mayMessage(c.env, userId, otherId))) return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);
      return c.json({ error: 'This message has too many different reactions' }, 400);
    }
    const list = reactions[emoji] ?? [];
    const present = list.includes(userId);
    if (on !== undefined && present === on) {
      // Already in the requested state: a repeated request must succeed as a
      // no-op. Authorization still applies — this is a read of the pair's data.
      const otherId = row.sender_id === userId ? row.receiver_id : row.sender_id;
      if (!(await mayMessage(c.env, userId, otherId))) return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);
      return c.json({ reactions });
    }
    const remove = on === undefined ? present : !on;
    reactions[emoji] = remove ? list.filter((u) => u !== userId) : [...list, userId];
    if (reactions[emoji].length === 0) delete reactions[emoji];

    const updated = await c.env.DB.prepare(`UPDATE messages SET reactions = ?1 WHERE id = ?2 AND (sender_id = ?3 OR receiver_id = ?3)
      AND reactions IS ?4 AND ${messageContactGuard}`).bind(JSON.stringify(reactions), id, userId, row.reactions).run();
    if (updated.meta.changes) {
      await broadcastToParticipants(c.env, row.sender_id, row.receiver_id, {
        type: 'message:reaction', messageId: id, reactions,
        sender_id: row.sender_id, receiver_id: row.receiver_id,
      });
      return c.json({ reactions });
    }
    const otherId = row.sender_id === userId ? row.receiver_id : row.sender_id;
    if (!(await mayMessage(c.env, userId, otherId))) return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);
  }
  return c.json({ error: 'Reaction changed concurrently; retry' }, 409);
});

messages.post('/delivered', async (c) => {
  const userId = c.get('userId');
  const { sender_id } = await c.req.json().catch(() => ({}));
  if (typeof sender_id !== 'string' || !sender_id) return c.json({ error: 'sender_id is required' }, 400);
  if (sender_id === userId) return c.json({ error: 'Cannot message yourself' }, 400);
  if (!(await mayMessage(c.env, userId, sender_id))) return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);

  const deliveredAt = nowIso();
  let messageIds: string[] = [];
  try {
    const { results } = await c.env.DB.prepare(
      `UPDATE messages SET delivered_at = ?1
       WHERE sender_id = ?2 AND receiver_id = ?3
         AND delivered_at IS NULL AND is_read = 0 AND is_deleted = 0
         AND ${messageContactGuard}
       RETURNING id`
    ).bind(deliveredAt, sender_id, userId).all<{ id: string }>();
    messageIds = (results ?? []).map((r) => r.id);
  } catch (err) {
    if (isMissingDeliveredColumn(err)) {
      return c.json({ success: true, delivered_count: 0, unsupported: true });
    }
    throw err;
  }

  if (messageIds.length === 0 && !(await mayMessage(c.env, userId, sender_id))) {
    return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);
  }

  if (messageIds.length > 0) {
    await broadcastToUser(c.env, sender_id, {
      type: 'message:delivered',
      receiver_id: userId,
      message_ids: messageIds,
      delivered_at: deliveredAt,
    });
  }

  return c.json({
    success: true,
    delivered_count: messageIds.length,
    delivered_at: messageIds.length > 0 ? deliveredAt : undefined,
  });
});

messages.post('/mark-read', async (c) => {
  const userId = c.get('userId');
  const { sender_id } = await c.req.json().catch(() => ({}));
  if (typeof sender_id !== 'string' || !sender_id) return c.json({ error: 'sender_id is required' }, 400);
  if (sender_id === userId) return c.json({ error: 'Cannot message yourself' }, 400);
  if (!(await mayMessage(c.env, userId, sender_id))) return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);

  // Identify exactly the rows changed by this authorized write. A separate
  // pre-read can race both new messages and a block/unfriend.
  const now = nowIso();
  let messageIds: string[] = [];
  try {
    const { results } = await c.env.DB.prepare(
      `UPDATE messages SET is_read = 1, delivered_at = COALESCE(delivered_at, ?1)
       WHERE sender_id = ?2 AND receiver_id = ?3 AND is_read = 0 AND ${messageContactGuard}
       RETURNING id`
    ).bind(now, sender_id, userId).all<{ id: string }>();
    messageIds = (results ?? []).map((r) => r.id);
  } catch (err) {
    if (!isMissingDeliveredColumn(err)) throw err;
    const { results } = await c.env.DB.prepare(
      `UPDATE messages SET is_read = 1 WHERE sender_id = ? AND receiver_id = ? AND is_read = 0 AND ${messageContactGuard} RETURNING id`
    ).bind(sender_id, userId).all<{ id: string }>();
    messageIds = (results ?? []).map((r) => r.id);
  }
  if (messageIds.length === 0 && !(await mayMessage(c.env, userId, sender_id))) {
    return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);
  }

  if (messageIds.length > 0) {
    // The reader's (userId's) own Read Receipts setting controls whether the
    // sender gets told their messages were read — same rule enforced for
    // the regular history fetch in GET /with/:otherId.
    const readerSettings = await getPrivacySettings(c.env, userId);
    if (readerSettings.read_receipts) {
      // Let the sender's open chat / device know their messages were read.
      await broadcastToUser(c.env, sender_id, { type: 'message:read', reader_id: userId, message_ids: messageIds });
    }
  }

  return c.json({ success: true });
});

// POST /messages/typing — ephemeral typing indicator, no DB write at all.
// Just fans out "I am/am not typing" straight into the receiver's personal
// realtime room so an open chat window updates instantly.
messages.post('/typing', async (c) => {
  const userId = c.get('userId');
  const { receiver_id, is_typing } = await c.req.json().catch(() => ({}));
  if (typeof receiver_id !== 'string' || !receiver_id) return c.json({ error: 'receiver_id is required' }, 400);
  if (receiver_id === userId) return c.json({ error: 'Cannot message yourself' }, 400);
  if (!(await mayMessage(c.env, userId, receiver_id))) return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);

  await broadcastToUser(c.env, receiver_id, {
    type: 'typing',
    sender_id: userId,
    is_typing: !!is_typing,
  });

  return c.json({ success: true });
});

// POST /messages/recording — ephemeral "recording a voice message"
// indicator. Mirrors /messages/typing exactly but as its own event type, so
// a client can show a distinct "recording audio..." state (with a mic icon)
// instead of the plain typing dots — same as WhatsApp distinguishes the two.
messages.post('/recording', async (c) => {
  const userId = c.get('userId');
  const { receiver_id, is_recording } = await c.req.json().catch(() => ({}));
  if (typeof receiver_id !== 'string' || !receiver_id) return c.json({ error: 'receiver_id is required' }, 400);
  if (receiver_id === userId) return c.json({ error: 'Cannot message yourself' }, 400);
  if (!(await mayMessage(c.env, userId, receiver_id))) return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);

  await broadcastToUser(c.env, receiver_id, {
    type: 'recording',
    sender_id: userId,
    is_recording: !!is_recording,
  });

  return c.json({ success: true });
});

export default messages;
