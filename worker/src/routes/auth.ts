import { Hono } from 'hono';
import type { Env, Variables } from '../types';
import { hashPassword, verifyPassword, passwordNeedsUpgrade } from '../lib/password';
import { signJWT, verifyJWT } from '../lib/jwt';
import { newId, nowIso } from '../lib/id';
import { isDeletedAccount } from '../lib/deleted';
import { requireAuth } from '../middleware/auth';
import { clientAddressBucket, consumeLimit } from '../lib/rate-limit';
import { decodeExact, SPKI_BYTES } from '../lib/input';
import { withdrawIdentityKey } from '../lib/keys';
import { localMediaKey } from '../lib/media-access';
import { deleteUnreferencedMediaKeys } from '../lib/media-cleanup';

const auth = new Hono<{ Bindings: Env; Variables: Variables }>();

const ACCESS_TTL_SECONDS = 15 * 60; // 15 minutes
const REFRESH_TTL_DAYS = 30;
const MAX_PASSWORD_LENGTH = 1024;
const MAX_USER_AGENT_LENGTH = 160;
// Fixed decoy: perform the normal PBKDF2 work even when no account exists.
const DECOY_HASH = '100000:00000000000000000000000000000000:0000000000000000000000000000000000000000000000000000000000000000';

function sanitizeUserAgent(raw: string | undefined): string | null {
  if (!raw) return null;
  const cleaned = raw.replace(/[\u0000-\u001f\u007f]+/g, ' ').trim();
  if (!cleaned) return null;
  return cleaned.slice(0, MAX_USER_AGENT_LENGTH);
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function userPublic(row: any) {
  return {
    id: row.id,
    email: row.email,
    full_name: row.full_name,
    username: row.username ?? undefined,
    avatar_url: row.avatar_url ?? undefined,
    bio: row.bio ?? undefined,
    is_admin: !!row.is_admin,
    created_at: row.created_at,
  };
}

// Refresh tokens rotate on every use (see /refresh below), and the access
// token they back is refreshed proactively every ~14 minutes while the app
// is open (see lib/apiClient.ts's scheduleProactiveRefresh) — so a single
// long-lived session can otherwise generate dozens of session rows a day,
// forever, with nothing ever deleting them. There's no Cron Trigger wired
// up for a scheduled sweep, so instead this piggybacks a cheap, bounded
// cleanup onto every token issuance (signup/login/refresh all call this):
// delete any session row that's actually expired. Combined with /refresh
// and /logout now deleting the row they're replacing/ending outright
// (instead of just flagging it revoked_at forever), the table naturally
// stays sized to roughly "one row per currently-active session" rather
// than accumulating every session anyone has ever had.
async function sweepExpiredSessions(env: Env): Promise<void> {
  try {
    await env.DB.prepare("DELETE FROM sessions WHERE expires_at < datetime('now')").run();
  } catch {
    /* best-effort housekeeping — never let this block an actual auth call */
  }
}

async function issueTokens(env: Env, userId: string, userAgent: string | null = null) {
  const sid = newId();
  const expiresAt = new Date(Date.now() + REFRESH_TTL_DAYS * 86400 * 1000).toISOString();
  await env.DB.prepare('INSERT INTO sessions (id, user_id, expires_at, user_agent) VALUES (?, ?, ?, ?)')
    .bind(sid, userId, expiresAt, userAgent)
    .run();
  // Awaited (not fire-and-forget): Workers can tear down the execution
  // context as soon as the response is sent, which would silently cancel
  // a detached promise here.
  await sweepExpiredSessions(env);
  const access_token = await signJWT({ sub: userId }, env.JWT_SECRET, ACCESS_TTL_SECONDS);
  const refresh_token = await signJWT({ sub: userId, sid }, env.JWT_SECRET, REFRESH_TTL_DAYS * 86400);
  return { access_token, refresh_token, expires_in: ACCESS_TTL_SECONDS };
}

const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

auth.post('/signup', async (c) => {
  const body = await c.req.json().catch(() => ({}));
  const email = typeof body.email === 'string' ? body.email.trim().toLowerCase() : '';
  const password = typeof body.password === 'string' ? body.password : '';
  // full_name/username/avatar are collected later by the Profile Setup screen —
  // signup itself only needs an email + password, matching the existing UI.
  const full_name = typeof body.full_name === 'string' ? body.full_name.trim() : '';

  if (!email || !password || email.length > 254 || password.length > 1024 || full_name.length > 200) {
    return c.json({ error: 'Invalid email, password, or name' }, 400);
  }
  if (!EMAIL_RE.test(email)) {
    return c.json({ error: 'Please enter a valid email address' }, 400);
  }
  if (password.length < 6) {
    return c.json({ error: 'Password must be at least 6 characters' }, 400);
  }

  const ip = clientAddressBucket(c.req.header('CF-Connecting-IP'));
  if (!ip) return c.json({ error: 'Client address unavailable' }, 503);
  if (!(await consumeLimit(c.env, 'signup-ip', ip, 10, 60 * 60 * 1000))) return c.json({ error: 'Too many attempts' }, 429);

  const existing = await c.env.DB.prepare('SELECT id FROM users WHERE email = ?').bind(email).first();
  if (existing) return c.json({ error: 'Email is already registered' }, 409);

  const id = newId(), sid = newId();
  const password_hash = await hashPassword(password);
  const expiresAt = new Date(Date.now() + REFRESH_TTL_DAYS * 86400 * 1000).toISOString();
  const userAgent = sanitizeUserAgent(c.req.header('User-Agent'));
  // Prepare the tokens before committing so signing errors cannot leave a
  // newly registered account without a usable signup response.
  const tokens = {
    access_token: await signJWT({ sub: id }, c.env.JWT_SECRET, ACCESS_TTL_SECONDS),
    refresh_token: await signJWT({ sub: id, sid }, c.env.JWT_SECRET, REFRESH_TTL_DAYS * 86400),
    expires_in: ACCESS_TTL_SECONDS,
  };
  // The email may have been taken after the lookup. The dependent rows must
  // only be inserted for this newly generated user id, in the same D1 batch.
  // An error in settings or session creation rolls the account back as well.
  const [created] = await c.env.DB.batch([
    c.env.DB.prepare(`INSERT INTO users (id, email, password_hash, full_name) VALUES (?1, ?2, ?3, ?4)
      ON CONFLICT(email) DO NOTHING RETURNING *`).bind(id, email, password_hash, full_name),
    c.env.DB.prepare('INSERT INTO privacy_settings (user_id) SELECT id FROM users WHERE id = ?').bind(id),
    c.env.DB.prepare('INSERT INTO notification_settings (user_id) SELECT id FROM users WHERE id = ?').bind(id),
    c.env.DB.prepare('INSERT INTO sessions (id, user_id, expires_at, user_agent) SELECT ?1, id, ?3, ?4 FROM users WHERE id = ?2').bind(sid, id, expiresAt, userAgent),
  ]);
  if (!created.meta.changes) return c.json({ error: 'Email is already registered' }, 409);
  await sweepExpiredSessions(c.env);
  return c.json({ user: userPublic(created.results[0]), ...tokens }, 201);
});

auth.post('/login', async (c) => {
  const body = await c.req.json().catch(() => ({}));
  const email = typeof body.email === 'string' ? body.email.trim().toLowerCase() : '';
  const password = typeof body.password === 'string' ? body.password : '';

  if (!email || email.length > 254 || !password || password.length > 1024) return c.json({ error: 'Invalid email or password' }, 400);
  const ip = clientAddressBucket(c.req.header('CF-Connecting-IP'));
  if (!ip) return c.json({ error: 'Client address unavailable' }, 503);
  if (!(await consumeLimit(c.env, 'login-ip', ip, 60, 15 * 60 * 1000)) ||
      !(await consumeLimit(c.env, 'login-account', email, 10, 15 * 60 * 1000))) return c.json({ error: 'Too many attempts' }, 429);

  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const row = await c.env.DB.prepare('SELECT * FROM users WHERE email = ?').bind(email).first<any>();
  const valid = await verifyPassword(password, row?.password_hash ?? DECOY_HASH);
  if (!row || !valid) {
    return c.json({ error: 'Invalid email or password' }, 401);
  }
  if (await isDeletedAccount(c.env, row.id)) {
    return c.json({ error: 'This account was deleted' }, 403);
  }

  if (passwordNeedsUpgrade(row.password_hash)) {
    const upgraded = await hashPassword(password);
    // Do not overwrite a concurrent password change.
    await c.env.DB.prepare('UPDATE users SET password_hash = ? WHERE id = ? AND password_hash = ?')
      .bind(upgraded, row.id, row.password_hash).run();
  }
  const tokens = await issueTokens(c.env, row.id, sanitizeUserAgent(c.req.header('User-Agent')));
  return c.json({ user: userPublic(row), ...tokens });
});

auth.post('/refresh', async (c) => {
  const { refresh_token } = await c.req.json().catch(() => ({ refresh_token: null }));
  if (!refresh_token) return c.json({ error: 'refresh_token is required' }, 400);

  const payload = await verifyJWT<{ sub: string; sid: string }>(refresh_token, c.env.JWT_SECRET);
  if (!payload) return c.json({ error: 'Invalid or expired refresh token' }, 401);

  // Rotate: the used refresh token is single-use, so there's nothing worth
  // keeping its row around for — delete it outright rather than just
  // flagging it revoked_at forever, which otherwise means the sessions
  // table grows by one permanent row on every single refresh (happening
  // every ~14 minutes for as long as anyone keeps the app open). Folding
  // the old "look it up, then separately delete it" into one atomic
  // DELETE also closes a small race: if this same (single-use) refresh
  // token were ever replayed twice at nearly the same instant, checking
  // `changes` here guarantees at most one of the two calls can ever
  // succeed, instead of both reading "still valid" before either delete
  // lands and both going on to mint their own session.
  const result = await c.env.DB.prepare('DELETE FROM sessions WHERE id = ? AND user_id = ?')
    .bind(payload.sid, payload.sub)
    .run();
  if (!result.meta.changes) return c.json({ error: 'Session has been revoked' }, 401);

  const tokens = await issueTokens(c.env, payload.sub, sanitizeUserAgent(c.req.header('User-Agent')));
  return c.json(tokens);
});

auth.post('/logout', async (c) => {
  const body = await c.req.json().catch(() => null);
  const refresh_token = body?.refresh_token;
  if (typeof refresh_token === 'string' && refresh_token) {
    const payload = await verifyJWT<{ sid: string }>(refresh_token, c.env.JWT_SECRET);
    if (payload?.sid) {
      // An explicit sign-out ends this session for good — delete its row
      // rather than leaving a revoked one behind forever.
      const ended = await c.env.DB.prepare('DELETE FROM sessions WHERE id = ? RETURNING user_id')
        .bind(payload.sid).first<{ user_id: string }>();
      // Signing out erases the phone's private keys. Naming its identity key
      // here withdraws the public half too, so senders are told instead of
      // sealing messages nobody can open. Only a session that was still alive
      // may do this, and only for the keys it names (see withdrawIdentityKey).
      const identity = body.identity_public_key;
      if (ended && typeof identity === 'string' && decodeExact(identity, SPKI_BYTES)) {
        // Signing out has happened either way; it must not fail over this.
        await withdrawIdentityKey(c.env, ended.user_id, identity).catch(() => false);
      }
    }
  }
  return c.json({ success: true });
});

auth.get('/me', requireAuth, async (c) => {
  const row = await c.env.DB.prepare('SELECT * FROM users WHERE id = ?').bind(c.get('userId')).first();
  if (!row) return c.json({ error: 'Not found' }, 404);
  return c.json({ user: userPublic(row) });
});

auth.post('/change-password', requireAuth, async (c) => {
  const userId = c.get('userId');
  const body = await c.req.json().catch(() => ({}));
  const currentPassword = typeof body.current_password === 'string' ? body.current_password : '';
  const newPassword = typeof body.new_password === 'string' ? body.new_password : '';

  if (!currentPassword || !newPassword) {
    return c.json({ error: 'Current password and new password are required' }, 400);
  }
  if (newPassword.length < 6) {
    return c.json({ error: 'New password must be at least 6 characters' }, 400);
  }
  if (newPassword.length > MAX_PASSWORD_LENGTH) {
    return c.json({ error: 'Password is too long' }, 400);
  }

  if (!(await consumeLimit(c.env, 'change-password-user', userId, 10, 15 * 60 * 1000))) {
    return c.json({ error: 'Too many attempts' }, 429);
  }
  const ip = clientAddressBucket(c.req.header('CF-Connecting-IP'));
  if (ip && !(await consumeLimit(c.env, 'change-password-ip', ip, 30, 15 * 60 * 1000))) {
    return c.json({ error: 'Too many attempts' }, 429);
  }

  const user = await c.env.DB.prepare('SELECT id, password_hash FROM users WHERE id = ?')
    .bind(userId)
    .first<{ id: string; password_hash: string }>();
  if (!user) return c.json({ error: 'Account not found' }, 404);

  const valid = currentPassword.length <= MAX_PASSWORD_LENGTH && (await verifyPassword(currentPassword, user.password_hash));
  if (!valid) return c.json({ error: 'Current password is incorrect' }, 401);

  const nextHash = await hashPassword(newPassword);
  const sid = newId();
  const expiresAt = new Date(Date.now() + REFRESH_TTL_DAYS * 86400 * 1000).toISOString();
  const userAgent = sanitizeUserAgent(c.req.header('User-Agent'));
  const access_token = await signJWT({ sub: userId }, c.env.JWT_SECRET, ACCESS_TTL_SECONDS);
  const refresh_token = await signJWT({ sub: userId, sid }, c.env.JWT_SECRET, REFRESH_TTL_DAYS * 86400);

  await c.env.DB.batch([
    c.env.DB.prepare('UPDATE users SET password_hash = ?1 WHERE id = ?2').bind(nextHash, userId),
    c.env.DB.prepare('DELETE FROM sessions WHERE user_id = ?1').bind(userId),
    c.env.DB.prepare('INSERT INTO sessions (id, user_id, expires_at, user_agent) VALUES (?1, ?2, ?3, ?4)').bind(
      sid,
      userId,
      expiresAt,
      userAgent
    ),
  ]);
  await sweepExpiredSessions(c.env);

  return c.json({ success: true, access_token, refresh_token, expires_in: ACCESS_TTL_SECONDS });
});

async function listUserSessions(env: Env, userId: string, refreshToken: unknown) {
  let currentSid: string | null = null;
  if (typeof refreshToken === 'string' && refreshToken) {
    const payload = await verifyJWT<{ sub: string; sid?: string }>(refreshToken, env.JWT_SECRET);
    if (payload && payload.sub === userId && typeof payload.sid === 'string' && payload.sid) {
      currentSid = payload.sid;
    }
  }
  const { results } = await env.DB.prepare(
    `SELECT id, created_at, expires_at, user_agent
     FROM sessions
     WHERE user_id = ?1 AND revoked_at IS NULL AND datetime(expires_at) > datetime('now')
     ORDER BY created_at DESC`
  )
    .bind(userId)
    .all<{ id: string; created_at: string; expires_at: string; user_agent: string | null }>();

  return (results ?? []).map((row) => ({
    id: row.id,
    created_at: row.created_at,
    expires_at: row.expires_at,
    user_agent: row.user_agent ?? null,
    is_current: currentSid !== null && row.id === currentSid,
  }));
}

auth.get('/sessions', requireAuth, async (c) => {
  const sessions = await listUserSessions(c.env, c.get('userId'), null);
  return c.json({ sessions });
});

auth.post('/sessions', requireAuth, async (c) => {
  const body = await c.req.json().catch(() => ({}));
  const sessions = await listUserSessions(c.env, c.get('userId'), body?.refresh_token);
  return c.json({ sessions });
});

auth.post('/sessions/revoke-others', requireAuth, async (c) => {
  const userId = c.get('userId');
  const body = await c.req.json().catch(() => ({}));
  const refreshToken = body?.refresh_token;
  if (typeof refreshToken !== 'string' || !refreshToken) {
    return c.json({ error: 'refresh_token is required' }, 400);
  }
  const payload = await verifyJWT<{ sub: string; sid?: string }>(refreshToken, c.env.JWT_SECRET);
  if (!payload || payload.sub !== userId || typeof payload.sid !== 'string' || !payload.sid) {
    return c.json({ error: 'Invalid current session' }, 400);
  }
  const active = await c.env.DB.prepare(
    "SELECT id FROM sessions WHERE id = ?1 AND user_id = ?2 AND revoked_at IS NULL AND datetime(expires_at) > datetime('now')"
  )
    .bind(payload.sid, userId)
    .first();
  if (!active) return c.json({ error: 'Current session is no longer active' }, 401);

  const { results } = await c.env.DB.prepare('DELETE FROM sessions WHERE user_id = ?1 AND id != ?2 RETURNING id')
    .bind(userId, payload.sid)
    .all<{ id: string }>();

  return c.json({ success: true, revoked: (results ?? []).length });
});

auth.delete('/sessions/:id', requireAuth, async (c) => {
  const userId = c.get('userId');
  const sessionId = c.req.param('id');
  if (!sessionId) return c.json({ error: 'Session id is required' }, 400);
  const { results } = await c.env.DB.prepare('DELETE FROM sessions WHERE id = ?1 AND user_id = ?2 RETURNING id')
    .bind(sessionId, userId)
    .all<{ id: string }>();
  if (!results || results.length === 0) return c.json({ error: 'Session not found' }, 404);
  return c.json({ success: true });
});

auth.post('/delete-account', requireAuth, async (c) => {
  const userId = c.get('userId');
  const body = await c.req.json().catch(() => ({}));
  const password = typeof body.password === 'string' ? body.password : '';
  if (!password) return c.json({ error: 'Password is required' }, 400);

  if (!(await consumeLimit(c.env, 'delete-account-user', userId, 5, 15 * 60 * 1000))) {
    return c.json({ error: 'Too many attempts' }, 429);
  }
  const ip = clientAddressBucket(c.req.header('CF-Connecting-IP'));
  if (ip && !(await consumeLimit(c.env, 'delete-account-ip', ip, 15, 15 * 60 * 1000))) {
    return c.json({ error: 'Too many attempts' }, 429);
  }

  const user = await c.env.DB.prepare('SELECT id, password_hash, avatar_url FROM users WHERE id = ?')
    .bind(userId)
    .first<{ id: string; password_hash: string; avatar_url: string | null }>();
  if (!user) return c.json({ error: 'Account not found' }, 404);

  const valid = password.length <= MAX_PASSWORD_LENGTH && (await verifyPassword(password, user.password_hash));
  if (!valid) return c.json({ error: 'Password is incorrect' }, 401);

  // Resolve every group created by this user: transfer ownership to another
  // member (preferring an existing admin) or remove the group if nobody else is in it.
  const { results: createdGroups } = await c.env.DB.prepare('SELECT id, avatar_url FROM groups WHERE created_by = ?')
    .bind(userId)
    .all<{ id: string; avatar_url: string | null }>();

  const statements: D1PreparedStatement[] = [];
  const preservedMediaKeys = new Set<string>();

  for (const group of createdGroups ?? []) {
    const nextOwner = await c.env.DB.prepare(
      `SELECT user_id FROM group_members
       WHERE group_id = ?1 AND user_id != ?2
       ORDER BY CASE WHEN role = 'admin' THEN 0 ELSE 1 END, joined_at ASC
       LIMIT 1`
    )
      .bind(group.id, userId)
      .first<{ user_id: string }>();

    if (nextOwner) {
      statements.push(
        c.env.DB.prepare("UPDATE groups SET created_by = ?1, updated_at = datetime('now') WHERE id = ?2").bind(
          nextOwner.user_id,
          group.id
        ),
        c.env.DB.prepare("UPDATE group_members SET role = 'admin' WHERE group_id = ?1 AND user_id = ?2").bind(
          group.id,
          nextOwner.user_id
        )
      );
      const avatarKey = localMediaKey(c.env, group.avatar_url).key;
      if (avatarKey) {
        preservedMediaKeys.add(avatarKey);
        statements.push(
          c.env.DB.prepare('UPDATE media_attachments SET uploader_id = ?1 WHERE file_path = ?2 AND uploader_id = ?3').bind(
            nextOwner.user_id,
            avatarKey,
            userId
          )
        );
      }
    } else {
      statements.push(
        c.env.DB.prepare('DELETE FROM group_call_participants WHERE call_id IN (SELECT id FROM group_calls WHERE group_id = ?1)').bind(group.id),
        c.env.DB.prepare('DELETE FROM group_calls WHERE group_id = ?1').bind(group.id),
        c.env.DB.prepare('DELETE FROM group_messages WHERE group_id = ?1').bind(group.id),
        c.env.DB.prepare('DELETE FROM groups WHERE id = ?1').bind(group.id)
      );
    }
  }

  // Collect candidate R2 keys before the tombstone batch; liveness is decided
  // AFTER own statuses, avatar and solo groups are gone, and media_attachments
  // provenance is kept for anything a surviving chat, group or friend still reads.
  const candidateKeys = new Set<string>();
  const addCandidate = (address: unknown) => {
    const key = localMediaKey(c.env, address).key;
    if (key) candidateKeys.add(key);
  };
  addCandidate(user.avatar_url);
  const [{ results: uploads }, { results: ownStatuses }, sealedToUser] = await Promise.all([
    c.env.DB.prepare('SELECT file_path FROM media_attachments WHERE uploader_id = ?')
      .bind(userId)
      .all<{ file_path: string }>(),
    c.env.DB.prepare('SELECT content_url, thumbnail_url FROM statuses WHERE user_id = ?')
      .bind(userId)
      .all<{ content_url: string | null; thumbnail_url: string | null }>(),
    c.env.DB.prepare('SELECT file_path FROM media_attachments WHERE sealed_for_user = ?')
      .bind(userId)
      .all<{ file_path: string }>()
      .catch(() => ({ results: [] as Array<{ file_path: string }> })),
  ]);
  for (const r of uploads ?? []) if (r.file_path && !preservedMediaKeys.has(r.file_path)) candidateKeys.add(r.file_path);
  for (const r of sealedToUser.results ?? []) if (r.file_path) candidateKeys.add(r.file_path);
  for (const r of ownStatuses ?? []) {
    addCandidate(r.content_url);
    addCandidate(r.thumbnail_url);
  }

  /*
   * Deletion is a tombstone, not an erasure of other people's history (owner, 2026-12-03).
   *
   * The account stops existing in every way that matters — no sign-in, no keys, no sessions, no
   * statuses, no group memberships, no profile, no number to call — but the row stays, scrubbed,
   * because other people's conversations point at it. Erasing the row used to cascade their
   * messages away: deleting your account must not delete somebody else's chat.
   *
   * The marker table must exist before this runs; without it we refuse rather than quietly
   * hard-delete, which is what the previous version of this route did.
   */
  const marker = await c.env.DB.prepare(
    'CREATE TABLE IF NOT EXISTS deleted_accounts (user_id TEXT PRIMARY KEY, deleted_at TEXT NOT NULL)'
  )
    .bind()
    .run()
    .catch(() => null);
  if (!marker) {
    return c.json({ error: 'Deletion is not available yet — try again shortly' }, 503);
  }

  statements.push(
    c.env.DB.prepare(
      'INSERT INTO deleted_accounts (user_id, deleted_at) VALUES (?1, ?2) ON CONFLICT(user_id) DO NOTHING'
    ).bind(userId, nowIso())

    // Everything that could act as this person goes.
    ,
    c.env.DB.prepare('DELETE FROM sessions WHERE user_id = ?1').bind(userId),
    c.env.DB.prepare('DELETE FROM push_subscriptions WHERE user_id = ?1').bind(userId),
    c.env.DB.prepare('DELETE FROM user_crypto_keys WHERE user_id = ?1').bind(userId),
    c.env.DB.prepare('DELETE FROM one_time_prekeys WHERE user_id = ?1').bind(userId),
    c.env.DB.prepare('DELETE FROM group_sender_keys WHERE sender_id = ?1 OR recipient_id = ?1').bind(userId),
    c.env.DB.prepare('DELETE FROM statuses WHERE user_id = ?1').bind(userId),
    c.env.DB.prepare('DELETE FROM status_views WHERE viewer_id = ?1').bind(userId),
    c.env.DB.prepare('DELETE FROM group_members WHERE user_id = ?1').bind(userId),
    c.env.DB.prepare('DELETE FROM group_call_participants WHERE user_id = ?1').bind(userId),
    c.env.DB.prepare('DELETE FROM presence WHERE user_id = ?1').bind(userId),
    c.env.DB.prepare('UPDATE notifications SET actor_id = NULL WHERE actor_id = ?1').bind(userId),

    // The row itself: a tombstone with nothing personal left in it. `email` is unique and not
    // null, so it gets a value nobody can sign in with; the password hash is replaced by one
    // that verifies nothing; the username is freed for whoever wants it next.
    c.env.DB.prepare(
      `UPDATE users SET email = ?2, password_hash = ?3, full_name = 'Deleted account',
         username = NULL, avatar_url = NULL, bio = NULL, is_admin = 0
       WHERE id = ?1`
    ).bind(userId, `deleted+${userId}@deleted.invalid`, await hashPassword(newId() + newId()))
  );

  await c.env.DB.batch(statements);

  // Best-effort exact cleanup now that own statuses/avatar/solo groups are gone:
  // deletes unattached uploads, status-only media and dead-audience sealed blobs;
  // keeps chat-attached media and blobs sealed for surviving friends/groups.
  // Anything left behind on an R2/liveness error is retried by scheduled cleanup.
  await deleteUnreferencedMediaKeys(c.env, candidateKeys).catch((err) => {
    console.error('[auth] post-tombstone media cleanup deferred:', String(err).slice(0, 200));
    return 0;
  });

  return c.json({ success: true });
});



export default auth;
