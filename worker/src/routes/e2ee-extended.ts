import { Hono } from 'hono';
import type { Env, Variables } from '../types';
import { requireAuth } from '../middleware/auth';
import { limitSend } from '../middleware/rate-limit';
import { mayMessage } from '../lib/contacts';
import { getMembership } from './groups';
import { registeredIdentityKey } from '../lib/keys';
import { broadcastToUser } from '../lib/realtime';
import { e2eeTableExists, e2eeUnavailableResponse, validateEnvelopeList } from '../lib/e2ee-envelopes';
import { areFriends, statusVisibleTo, statusVisibleToMany, statusVisibleToUsers } from '../lib/privacy';

const e2eeExt = new Hono<{ Bindings: Env; Variables: Variables }>();
e2eeExt.use('*', requireAuth);

// ── Helpers ────────────────────────────────────────────────────────────────

async function isAllowedForProfile(env: Env, ownerId: string, recipientId: string): Promise<boolean> {
  // Profile keys are distributable to friends or those who may message (existing contact rule)
  // For 'everyone' visibility, any authenticated user could request, but we limit to friends
  // to bound abuse — the client will request for its current friends.
  return (await mayMessage(env, ownerId, recipientId)) || (await areFriends(env, ownerId, recipientId));
}

async function isCallParticipant(env: Env, callId: string, userId: string): Promise<boolean> {
  const row = await env.DB.prepare('SELECT caller_id, receiver_id FROM calls WHERE id = ?').bind(callId).first<{ caller_id: string; receiver_id: string }>();
  if (!row) return false;
  return row.caller_id === userId || row.receiver_id === userId;
}

async function isGroupCallParticipant(env: Env, groupCallId: string, userId: string): Promise<boolean> {
  const row = await env.DB.prepare('SELECT 1 FROM group_call_participants WHERE group_call_id = ? AND user_id = ?').bind(groupCallId, userId).first();
  return !!row;
}

// ── Profile picture E2EE ─────────────────────────────────────────────────
/**
 * POST /e2ee/profile-keys — hand profile decryption key to recipients.
 * Body: { keys: [{recipient_id, envelope, recipient_identity_key}] }
 * The envelope is the profile key sealed via pairwise Double Ratchet.
 * Owner is the authenticated user. Rate-limited, privacy-checked.
 */
e2eeExt.post('/profile-keys', limitSend, async (c) => {
  const ownerId = c.get('userId');
  if (!(await e2eeTableExists(c.env, 'profile_key_envelopes'))) return e2eeUnavailableResponse(c);
  let keys: ReturnType<typeof validateEnvelopeList>;
  try {
    const body = await c.req.json().catch(() => ({}));
    keys = validateEnvelopeList(body.keys);
  } catch (e) {
    return c.json({ error: (e as Error).message || 'Invalid key list' }, 400);
  }
  // Check each recipient is allowed to see this profile (friend / contact)
  for (const k of keys) {
    if (!(await isAllowedForProfile(c.env, ownerId, k.recipient_id))) {
      return c.json({ error: `Cannot share profile key with ${k.recipient_id}` }, 403);
    }
  }
  // Verify each recipient_identity_key matches current registered key (prevent stale distribution)
  for (const k of keys) {
    const current = await registeredIdentityKey(c.env, k.recipient_id);
    if (current !== k.recipient_identity_key) {
      return c.json({ error: 'Recipient keys have changed', code: 'identity_changed' }, 409);
    }
  }
  try {
    await c.env.DB.batch(
      keys.map((k) =>
        c.env.DB.prepare(
          `INSERT INTO profile_key_envelopes (owner_id, recipient_id, envelope, recipient_identity_key)
           VALUES (?, ?, ?, ?)
           ON CONFLICT(owner_id, recipient_id) DO UPDATE SET envelope = excluded.envelope, recipient_identity_key = excluded.recipient_identity_key, created_at = datetime('now')`
        ).bind(ownerId, k.recipient_id, k.envelope, k.recipient_identity_key)
      )
    );
  } catch (e) {
    const msg = String(e).toLowerCase();
    if (msg.includes('no such table')) return e2eeUnavailableResponse(c);
    throw e;
  }
  return c.json({ success: true });
});

/**
 * GET /e2ee/profile-keys/:ownerId — fetch my envelope for that owner's profile key
 * (the key to decrypt their avatar). 404 if none, or if not allowed to see profile.
 */
e2eeExt.get('/profile-keys/:ownerId', async (c) => {
  const viewerId = c.get('userId');
  const ownerId = c.req.param('ownerId')!;
  if (!(await e2eeTableExists(c.env, 'profile_key_envelopes'))) return e2eeUnavailableResponse(c);
  // Privacy: must be allowed to see profile (friend check is in isAllowedForProfile, but we also
  // need to check that the envelope was actually created for this viewer)
  const row = await c.env.DB.prepare(
    'SELECT envelope, recipient_identity_key FROM profile_key_envelopes WHERE owner_id = ? AND recipient_id = ?'
  )
    .bind(ownerId, viewerId)
    .first<{ envelope: string; recipient_identity_key: string }>();
  if (!row) return c.json({ error: 'No profile key for this user' }, 404);
  // Verify it was sealed for our current identity
  const current = await registeredIdentityKey(c.env, viewerId);
  if (current !== row.recipient_identity_key) {
    return c.json({ error: 'Profile key was sealed for a different identity', code: 'identity_changed' }, 409);
  }
  return c.json({ owner_id: ownerId, envelope: row.envelope, recipient_identity_key: row.recipient_identity_key });
});

// ── Status E2EE ──────────────────────────────────────────────────────────
/**
 * POST /e2ee/status-keys — hand status decryption key to recipients
 * Body: { status_id, keys: [...] }
 * Only the status owner may distribute.
 */
e2eeExt.post('/status-keys', limitSend, async (c) => {
  const ownerId = c.get('userId');
  if (!(await e2eeTableExists(c.env, 'status_key_envelopes'))) return e2eeUnavailableResponse(c);
  const body = await c.req.json().catch(() => ({}));
  const statusId = body.status_id;
  if (typeof statusId !== 'string' || !statusId) return c.json({ error: 'status_id is required' }, 400);
  // Refuse new key hand-offs for expired/deleted statuses.
  const status = await c.env.DB.prepare(
    "SELECT user_id, privacy FROM statuses WHERE id = ? AND datetime(expires_at) > datetime('now')"
  ).bind(statusId).first<{ user_id: string; privacy: string }>();
  if (!status) return c.json({ error: 'Status not found' }, 404);
  if (status.user_id !== ownerId) return c.json({ error: 'Not status owner' }, 403);
  let keys: ReturnType<typeof validateEnvelopeList>;
  try {
    keys = validateEnvelopeList(body.keys);
  } catch (e) {
    return c.json({ error: (e as Error).message || 'Invalid key list' }, 400);
  }
  // Check the complete current status policy (including account privacy,
  // blocks, friendship and per-status custom audience) before storing any key.
  // Recipients who became ineligible or rotated identities are skipped; valid
  // recipients in the same bounded batch still receive their envelopes.
  const visibleRecipients = await statusVisibleToUsers(
    c.env, ownerId, keys.map((key) => key.recipient_id), status.privacy, statusId
  );
  const currentIdentities = await Promise.all(keys.map((key) => registeredIdentityKey(c.env, key.recipient_id)));
  const valid: typeof keys = [];
  const identityChanged: string[] = [];
  for (let index = 0; index < keys.length; index++) {
    const key = keys[index];
    if (!visibleRecipients.has(key.recipient_id)) continue;
    if (currentIdentities[index] !== key.recipient_identity_key) {
      identityChanged.push(key.recipient_id);
      continue;
    }
    valid.push(key);
  }
  const skipped = keys.length - valid.length;
  if (valid.length > 0) {
    try {
      await c.env.DB.batch(
        valid.map((k) =>
          c.env.DB.prepare(
            `INSERT INTO status_key_envelopes (status_id, owner_id, recipient_id, envelope, recipient_identity_key)
             VALUES (?, ?, ?, ?, ?)
             ON CONFLICT(status_id, recipient_id) DO UPDATE SET envelope = excluded.envelope, recipient_identity_key = excluded.recipient_identity_key`
          ).bind(statusId, ownerId, k.recipient_id, k.envelope, k.recipient_identity_key)
        )
      );
    } catch (e) {
      const msg = String(e).toLowerCase();
      if (msg.includes('no such table')) return e2eeUnavailableResponse(c);
      throw e;
    }
    // Wake eligible recipients whose apps are already open so a status:new that
    // arrived ahead of its key decrypts immediately instead of waiting on a timer.
    await Promise.allSettled(
      valid.map((k) => broadcastToUser(c.env, k.recipient_id, { type: 'status:keys-ready', status_id: statusId }))
    );
  }
  return c.json({ success: true, skipped, identity_changed: identityChanged });
});

e2eeExt.get('/status-keys/:statusId', async (c) => {
  const viewerId = c.get('userId');
  const statusId = c.req.param('statusId')!;
  if (!(await e2eeTableExists(c.env, 'status_key_envelopes'))) return e2eeUnavailableResponse(c);
  const status = await c.env.DB.prepare(
    "SELECT user_id, privacy FROM statuses WHERE id = ? AND datetime(expires_at) > datetime('now')"
  ).bind(statusId).first<{ user_id: string; privacy: string }>();
  if (!status || !(await statusVisibleTo(c.env, status.user_id, viewerId, status.privacy, statusId))) {
    return c.json({ error: 'No key for this status' }, 404);
  }
  const row = await c.env.DB.prepare(
    'SELECT envelope, recipient_identity_key FROM status_key_envelopes WHERE status_id = ? AND recipient_id = ?'
  )
    .bind(statusId, viewerId)
    .first<{ envelope: string; recipient_identity_key: string }>();
  if (!row) return c.json({ error: 'No key for this status' }, 404);
  const current = await registeredIdentityKey(c.env, viewerId);
  if (current !== row.recipient_identity_key) return c.json({ error: 'Status key for different identity', code: 'identity_changed' }, 409);
  return c.json({ status_id: statusId, envelope: row.envelope });
});

// Batch fetch for feed efficiency: POST /e2ee/status-keys/fetch { status_ids: [] }
e2eeExt.post('/status-keys/fetch', async (c) => {
  const viewerId = c.get('userId');
  if (!(await e2eeTableExists(c.env, 'status_key_envelopes'))) return e2eeUnavailableResponse(c);
  const body = await c.req.json().catch(() => ({}));
  const ids: unknown = body.status_ids;
  if (!Array.isArray(ids) || ids.length === 0 || ids.length > 100) return c.json({ error: 'status_ids must be array 1..100' }, 400);
  if (ids.some((id) => typeof id !== 'string' || !id)) return c.json({ error: 'Invalid status_ids' }, 400);
  const requestedIds = [...new Set(ids as string[])];
  const statusRows = (await c.env.DB.prepare(
    `SELECT id, user_id, privacy FROM statuses
     WHERE id IN (${requestedIds.map(() => '?').join(',')}) AND datetime(expires_at) > datetime('now')`
  ).bind(...requestedIds).all<{ id: string; user_id: string; privacy: string }>()).results ?? [];
  const visibleIds = await statusVisibleToMany(c.env, viewerId, statusRows);
  const authorizedIds = requestedIds.filter((id) => visibleIds.has(id));
  if (authorizedIds.length === 0) return c.json({ keys: [] });
  const current = (await registeredIdentityKey(c.env, viewerId)) ?? '';
  const results = await c.env.DB.batch(
    authorizedIds.map((sid) =>
      c.env.DB.prepare(
        `SELECT status_id, envelope FROM status_key_envelopes WHERE status_id = ? AND recipient_id = ? AND recipient_identity_key = ?`
      ).bind(sid, viewerId, current)
    )
  );
  const keys = results.flatMap((r) => r.results as unknown as Array<{ status_id: string; envelope: string }>);
  return c.json({ keys });
});

// ── Poll E2EE (private votes) ────────────────────────────────────────────
e2eeExt.post('/poll-keys', limitSend, async (c) => {
  const senderId = c.get('userId');
  if (!(await e2eeTableExists(c.env, 'poll_key_envelopes'))) return e2eeUnavailableResponse(c);
  const body = await c.req.json().catch(() => ({}));
  const pollId = body.poll_id;
  if (typeof pollId !== 'string' || !pollId) return c.json({ error: 'poll_id required' }, 400);
  const poll = await c.env.DB.prepare('SELECT chat_type, chat_id FROM polls WHERE id = ?').bind(pollId).first<{ chat_type: string; chat_id: string }>();
  if (!poll) return c.json({ error: 'Poll not found' }, 404);
  // Check sender is participant (DM or group member)
  let allowed = false;
  if (poll.chat_type === 'dm') {
    const parts = poll.chat_id.split(':');
    allowed = parts.includes(senderId);
  } else {
    const mem = await getMembership(c.env, poll.chat_id, senderId);
    allowed = !!mem;
  }
  if (!allowed) return c.json({ error: 'Not poll participant' }, 403);
  let keys: ReturnType<typeof validateEnvelopeList>;
  try {
    keys = validateEnvelopeList(body.keys);
  } catch (e) {
    return c.json({ error: (e as Error).message }, 400);
  }
  for (const k of keys) {
    const cur = await registeredIdentityKey(c.env, k.recipient_id);
    if (cur !== k.recipient_identity_key) return c.json({ error: 'Recipient keys changed', code: 'identity_changed' }, 409);
  }
  await c.env.DB.batch(
    keys.map((k) =>
      c.env.DB.prepare(
        `INSERT INTO poll_key_envelopes (poll_id, recipient_id, envelope, recipient_identity_key)
         VALUES (?, ?, ?, ?) ON CONFLICT(poll_id, recipient_id) DO UPDATE SET envelope=excluded.envelope, recipient_identity_key=excluded.recipient_identity_key`
      ).bind(pollId, k.recipient_id, k.envelope, k.recipient_identity_key)
    )
  );
  return c.json({ success: true });
});

e2eeExt.get('/poll-keys/:pollId', async (c) => {
  const viewerId = c.get('userId');
  const pollId = c.req.param('pollId')!;
  if (!(await e2eeTableExists(c.env, 'poll_key_envelopes'))) return e2eeUnavailableResponse(c);
  const row = await c.env.DB.prepare('SELECT envelope, recipient_identity_key FROM poll_key_envelopes WHERE poll_id = ? AND recipient_id = ?').bind(pollId, viewerId).first<{ envelope: string; recipient_identity_key: string }>();
  if (!row) return c.json({ error: 'No poll key' }, 404);
  const cur = await registeredIdentityKey(c.env, viewerId);
  if (cur !== row.recipient_identity_key) return c.json({ error: 'Poll key for different identity', code: 'identity_changed' }, 409);
  return c.json({ poll_id: pollId, envelope: row.envelope });
});

// ── Calls E2EE (signalling + SFrame) ─────────────────────────────────────
e2eeExt.post('/call-keys', limitSend, async (c) => {
  const senderId = c.get('userId');
  if (!(await e2eeTableExists(c.env, 'call_e2ee_envelopes'))) return e2eeUnavailableResponse(c);
  const body = await c.req.json().catch(() => ({}));
  const callId = body.call_id as string;
  const kind = body.kind as string;
  if (typeof callId !== 'string' || !callId || !['offer','answer','ice','sframe_key'].includes(kind)) return c.json({ error: 'Invalid call_id or kind' }, 400);
  if (!(await isCallParticipant(c.env, callId, senderId))) return c.json({ error: 'Not call participant' }, 403);
  let keys: ReturnType<typeof validateEnvelopeList>;
  try { keys = validateEnvelopeList(body.keys); } catch (e) { return c.json({ error: (e as Error).message }, 400); }
  for (const k of keys) {
    const cur = await registeredIdentityKey(c.env, k.recipient_id);
    if (cur !== k.recipient_identity_key) return c.json({ error: 'Recipient keys changed', code: 'identity_changed' }, 409);
  }
  await c.env.DB.batch(
    keys.map((k) =>
      c.env.DB.prepare(
        `INSERT INTO call_e2ee_envelopes (call_id, sender_id, recipient_id, kind, envelope, recipient_identity_key)
         VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT(call_id, sender_id, recipient_id, kind) DO UPDATE SET envelope=excluded.envelope, recipient_identity_key=excluded.recipient_identity_key`
      ).bind(callId, senderId, k.recipient_id, kind, k.envelope, k.recipient_identity_key)
    )
  );
  return c.json({ success: true });
});

e2eeExt.get('/call-keys/:callId/:kind', async (c) => {
  const viewerId = c.get('userId');
  const callId = c.req.param('callId')!;
  const kind = c.req.param('kind')!;
  if (!['offer','answer','ice','sframe_key'].includes(kind)) return c.json({ error: 'Invalid kind' }, 400);
  if (!(await e2eeTableExists(c.env, 'call_e2ee_envelopes'))) return e2eeUnavailableResponse(c);
  const cur = (await registeredIdentityKey(c.env, viewerId)) ?? '';
  const { results } = await c.env.DB.prepare(
    `SELECT sender_id, envelope FROM call_e2ee_envelopes WHERE call_id = ? AND recipient_id = ? AND kind = ? AND recipient_identity_key = ?`
  ).bind(callId, viewerId, kind, cur).all<{ sender_id: string; envelope: string }>();
  return c.json({ call_id: callId, kind, keys: results ?? [] });
});

// Group call E2EE
e2eeExt.post('/group-call-keys', limitSend, async (c) => {
  const senderId = c.get('userId');
  if (!(await e2eeTableExists(c.env, 'group_call_e2ee_envelopes'))) return e2eeUnavailableResponse(c);
  const body = await c.req.json().catch(() => ({}));
  const groupCallId = body.group_call_id as string;
  const kind = body.kind as string;
  if (typeof groupCallId !== 'string' || !groupCallId || !['offer','answer','ice','sframe_key'].includes(kind)) return c.json({ error: 'Invalid group_call_id or kind' }, 400);
  if (!(await isGroupCallParticipant(c.env, groupCallId, senderId))) return c.json({ error: 'Not group call participant' }, 403);
  let keys: ReturnType<typeof validateEnvelopeList>;
  try { keys = validateEnvelopeList(body.keys); } catch (e) { return c.json({ error: (e as Error).message }, 400); }
  for (const k of keys) {
    const cur = await registeredIdentityKey(c.env, k.recipient_id);
    if (cur !== k.recipient_identity_key) return c.json({ error: 'Recipient keys changed', code: 'identity_changed' }, 409);
  }
  await c.env.DB.batch(
    keys.map((k) =>
      c.env.DB.prepare(
        `INSERT INTO group_call_e2ee_envelopes (group_call_id, sender_id, recipient_id, kind, envelope, recipient_identity_key)
         VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT(group_call_id, sender_id, recipient_id, kind) DO UPDATE SET envelope=excluded.envelope, recipient_identity_key=excluded.recipient_identity_key`
      ).bind(groupCallId, senderId, k.recipient_id, kind, k.envelope, k.recipient_identity_key)
    )
  );
  return c.json({ success: true });
});

e2eeExt.get('/group-call-keys/:groupCallId/:kind', async (c) => {
  const viewerId = c.get('userId');
  const groupCallId = c.req.param('groupCallId')!;
  const kind = c.req.param('kind')!;
  if (!['offer','answer','ice','sframe_key'].includes(kind)) return c.json({ error: 'Invalid kind' }, 400);
  if (!(await e2eeTableExists(c.env, 'group_call_e2ee_envelopes'))) return e2eeUnavailableResponse(c);
  const cur = (await registeredIdentityKey(c.env, viewerId)) ?? '';
  const { results } = await c.env.DB.prepare(
    `SELECT sender_id, envelope FROM group_call_e2ee_envelopes WHERE group_call_id = ? AND recipient_id = ? AND kind = ? AND recipient_identity_key = ?`
  ).bind(groupCallId, viewerId, kind, cur).all<{ sender_id: string; envelope: string }>();
  return c.json({ group_call_id: groupCallId, kind, keys: results ?? [] });
});

export default e2eeExt;
