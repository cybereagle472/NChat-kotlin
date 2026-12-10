import { Hono } from 'hono';
import type { Env, Variables } from '../types';
import { requireAuth } from '../middleware/auth';
import { limitContact, limitSignal } from '../middleware/rate-limit';
import { newId, nowIso } from '../lib/id';
import { signalPayload } from '../lib/signalling';
import { broadcastToRoom, userRoomId } from '../lib/realtime';
import { applyPrivacy, getPrivacySettings, areFriends, callerProfileFor } from '../lib/privacy';
import { freshCallCutoffs } from '../lib/call-cleanup';

const calls = new Hono<{ Bindings: Env; Variables: Variables }>();
calls.use('*', requireAuth);

interface CallRow {
  id: string;
  caller_id: string;
  receiver_id: string;
  call_type: string;
  status: string;
  duration: number | null;
  created_at: string;
  ended_at: string | null;
}

async function getCallOr404(env: Env, id: string) {
  return env.DB.prepare('SELECT * FROM calls WHERE id = ?').bind(id).first<CallRow>();
}

/** Only the two people on the call may act on it. */
function isParticipant(call: Pick<CallRow, 'caller_id' | 'receiver_id'>, userId: string): boolean {
  return call.caller_id === userId || call.receiver_id === userId;
}

// Mints a short-lived Cloudflare Realtime TURN credential for the calling
// client's RTCPeerConnection. The long-lived TURN key (CF_TURN_KEY_API_TOKEN)
// must never reach the browser, which is exactly why this exists as a
// server-side endpoint instead of baking a static credential into the
// client bundle. If no TURN key is configured yet, this responds with
// `iceServers: null` rather than an error so the client can fall back to
// its built-in free STUN/TURN list without the call attempt failing.
calls.get('/turn-credentials', async (c) => {
  const keyId = c.env.CF_TURN_KEY_ID;
  const apiToken = c.env.CF_TURN_KEY_API_TOKEN;
  if (!keyId || !apiToken) {
    return c.json({ iceServers: null });
  }

  try {
    const res = await fetch(`https://rtc.live.cloudflare.com/v1/turn/keys/${keyId}/credentials/generate-ice-servers`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${apiToken}`,
        'Content-Type': 'application/json',
      },
      // Comfortably longer than the longest call anyone's likely to have —
      // the credential only needs to outlive this one call, not be reused.
      body: JSON.stringify({ ttl: 7200 }),
    });
    if (!res.ok) {
      return c.json({ iceServers: null });
    }
    const data = await res.json<{ iceServers?: unknown }>();
    return c.json({ iceServers: data.iceServers ?? null });
  } catch {
    return c.json({ iceServers: null });
  }
});

calls.post('/', limitContact, async (c) => {
  const userId = c.get('userId');
  const body = await c.req.json().catch(() => ({}));
  const receiver_id = body.receiver_id as string;
  const call_type = body.call_type as string;
  const offer_sdp = body.offer_sdp;
  const e2ee_offer = typeof body.e2ee_offer === 'string' ? body.e2ee_offer : null;
  if (typeof receiver_id !== 'string' || !receiver_id || typeof call_type !== 'string' || !call_type) return c.json({ error: 'receiver_id and call_type are required' }, 400);
  if (call_type !== 'audio' && call_type !== 'video') return c.json({ error: 'call_type must be audio or video' }, 400);
  if (receiver_id === userId) return c.json({ error: 'Cannot call yourself' }, 400);

  const blocked = await c.env.DB.prepare(
    'SELECT 1 FROM blocked_users WHERE (user_id = ? AND blocked_user_id = ?) OR (user_id = ? AND blocked_user_id = ?)'
  )
    .bind(userId, receiver_id, receiver_id, userId)
    .first();
  if (blocked) return c.json({ error: 'Cannot call this user' }, 403);

  /*
   * Why this call will (or will not) ring, decided here rather than guessed on the phone.
   *
   * `busy` is a fact: they are already in a call. `offline` is a fact too — their personal realtime
   * room holds no socket, so nothing can reach the phone. Everything else is `ringing`, even if they
   * are asleep or the phone is on silent: that is a different thing, and the app must not tell the
   * caller "offline" when somebody simply did not pick up.
   */
  // Freshness windows (lib/call-cleanup): only a *recent* ringing/answered row
  // proves "busy". Without them, one abandoned call row blocked this person
  // forever — the 2026-12-05 always-busy regression.
  const cutoffs = freshCallCutoffs();
  const [roomOnline, busyRow] = await Promise.all([
    c.env.REALTIME
      .get(c.env.REALTIME.idFromName(userRoomId(receiver_id)))
      .fetch('https://realtime.internal/online', { method: 'POST' })
      .then((response) => response.json() as Promise<{ sockets?: number }>)
      .catch(() => ({ sockets: 1 })),
    c.env.DB.prepare(
      `SELECT 1 AS busy FROM calls
       WHERE (caller_id = ?1 OR receiver_id = ?1)
         AND ((status = 'ringing' AND created_at >= ?2) OR (status = 'answered' AND created_at >= ?3))`
    )
      .bind(receiver_id, cutoffs.ringingAfter, cutoffs.answeredAfter)
      .first<{ busy: number }>(),
  ]);
  const reason: 'busy' | 'offline' | 'ringing' = busyRow
    ? 'busy'
    : (roomOnline.sockets ?? 1) > 0
      ? 'ringing'
      : 'offline';

  const id = newId();
  const created_at = nowIso();
  // What each answer leaves behind:
  // - `ringing`: a live row; the callee's phone is ringing now.
  // - `busy`: recorded already-finished (`busy` + ended_at) — truthful in call
  //   history, and not a live row that would keep the callee "busy".
  // - `waiting` (callee offline): parked, not ringing. The moment the callee's
  //   realtime room gains a socket, lib/call-delivery flips it to `ringing`
  //   (or `busy`) and tells both sides — the caller watches a quiet "Calling…"
  //   screen meanwhile, exactly like WhatsApp. A waiting row never counts as
  //   busy for anyone, and history hides it until it resolves.
  const rowStatus = reason === 'ringing' ? 'ringing' : reason === 'busy' ? 'busy' : 'waiting';
  // Try E2EE offer column first (0018), fallback to legacy
  let inserted;
  try {
    await c.env.DB.prepare('SELECT e2ee_offer FROM calls LIMIT 1').first();
    inserted = await c.env.DB.prepare(
      `INSERT INTO calls (id, caller_id, receiver_id, call_type, status, offer_sdp, e2ee_offer, created_at, ended_at)
       SELECT ?1, ?2, ?3, ?4, ?7, ?5, ?9, ?6, ?8
       WHERE NOT EXISTS (SELECT 1 FROM blocked_users WHERE (user_id = ?2 AND blocked_user_id = ?3) OR (user_id = ?3 AND blocked_user_id = ?2))
         AND EXISTS (SELECT 1 FROM users WHERE id = ?3)`
    ).bind(id, userId, receiver_id, call_type, offer_sdp ? JSON.stringify(offer_sdp) : null, created_at, rowStatus, reason === 'ringing' || reason === 'offline' ? null : created_at, e2ee_offer).run();
  } catch {
    inserted = await c.env.DB.prepare(
      `INSERT INTO calls (id, caller_id, receiver_id, call_type, status, offer_sdp, created_at, ended_at)
       SELECT ?1, ?2, ?3, ?4, ?7, ?5, ?6, ?8
       WHERE NOT EXISTS (SELECT 1 FROM blocked_users WHERE (user_id = ?2 AND blocked_user_id = ?3) OR (user_id = ?3 AND blocked_user_id = ?2))
         AND EXISTS (SELECT 1 FROM users WHERE id = ?3)`
    ).bind(id, userId, receiver_id, call_type, offer_sdp ? JSON.stringify(offer_sdp) : null, created_at, rowStatus, reason === 'ringing' || reason === 'offline' ? null : created_at).run();
  }
  if (!inserted.meta.changes) {
    const receiver = await c.env.DB.prepare('SELECT 1 FROM users WHERE id = ?').bind(receiver_id).first();
    return receiver
      ? c.json({ error: 'Cannot call this user' }, 403)
      : c.json({ error: 'User not found' }, 404);
  }

  // Ring the callee over their personal realtime room — only for a real ring.
  // Busy/offline attempts must not raise an incoming-call screen on a phone
  // the caller was just told is busy or unreachable. (An offline attempt is
  // parked as `waiting` instead and delivered by lib/call-delivery when the
  // callee comes online.) The caller profile the incoming screen may show is
  // the caller's privacy-filtered one — callerProfileFor is shared with that
  // delivery path so both rings show exactly the same thing.
  if (reason === 'ringing') {
    const callerProfile = await callerProfileFor(c.env, userId, receiver_id);
    await broadcastToRoom(c.env, userRoomId(receiver_id), {
      type: 'call:incoming',
      call: { id, caller_id: userId, receiver_id, call_type, status: 'ringing', created_at, offer_sdp, e2ee_offer, caller_profile: callerProfile },
    });
  }

  return c.json(
    { call: { id, caller_id: userId, receiver_id, call_type, status: rowStatus, created_at }, reason },
    201
  );
});

// Generic signaling passthrough (ICE candidates, renegotiation, etc.) — the
// Worker doesn't need to understand the payload shape, just forward it to
// whichever of the two participants didn't send it.
calls.post('/:id/signal', limitSignal, async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id')!;
  const body = await c.req.json().catch(() => ({}));
  const call = await getCallOr404(c.env, id);
  if (!call) return c.json({ error: 'Call not found' }, 404);
  if (!isParticipant(call, userId)) return c.json({ error: 'Not authorized' }, 403);

  if (call.ended_at || ['ended', 'declined', 'missed'].includes(call.status)) return c.json({ success: true });
  const otherId = call.caller_id === userId ? call.receiver_id : call.caller_id;
  await broadcastToRoom(c.env, userRoomId(otherId), { ...signalPayload(body), type: 'call:signal', callId: id, from: userId });
  return c.json({ success: true });
});

calls.post('/:id/answer', async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id');
  const body = await c.req.json().catch(() => ({}));
  const answer_sdp = body.answer_sdp;
  const e2ee_answer = typeof body.e2ee_answer === 'string' ? body.e2ee_answer : null;
  const call = await getCallOr404(c.env, id);
  if (!call) return c.json({ error: 'Call not found' }, 404);
  if (call.receiver_id !== userId) return c.json({ error: 'Only the callee can answer' }, 403);
  if (call.status !== 'ringing') return c.json({ error: 'Call is no longer ringing' }, 409);

  let answered;
  try {
    await c.env.DB.prepare('SELECT e2ee_answer FROM calls LIMIT 1').first();
    answered = await c.env.DB.prepare("UPDATE calls SET status = 'answered', answer_sdp = ?, e2ee_answer = ? WHERE id = ? AND receiver_id = ? AND status = 'ringing' AND ended_at IS NULL")
      .bind(JSON.stringify(answer_sdp ?? null), e2ee_answer, id, userId).run();
  } catch {
    answered = await c.env.DB.prepare("UPDATE calls SET status = 'answered', answer_sdp = ? WHERE id = ? AND receiver_id = ? AND status = 'ringing' AND ended_at IS NULL")
      .bind(JSON.stringify(answer_sdp ?? null), id, userId).run();
  }
  if (!answered.meta.changes) return c.json({ error: 'Call is no longer ringing' }, 409);
  await broadcastToRoom(c.env, userRoomId(call.caller_id), { type: 'call:answered', callId: id, answer_sdp, e2ee_answer });
  return c.json({ success: true });
});

// What the media did on a finished call.
//
// Deliberately first among the `/calls/...` POSTs and registered before any `/:id/...` route, so a
// request for `/calls/quality` can never be read as a call whose id is the word "quality".
//
// The body comes from the phone's own WebRTC statistics: bitrates, loss, round trip, resolution,
// codec, whether TURN had to relay, plus the device label and network kind. Nothing identifying
// about the other person is stored, and every number is clamped to a sane range so a broken client
// cannot write nonsense. A failure here must never disturb a call, so even a malformed body is
// answered with success.
calls.post('/quality', limitSignal, async (c) => {
  const userId = c.get('userId');
  const body = await c.req.json().catch(() => ({}));
  const clamp = (value: unknown, min: number, max: number) => {
    const n = Number(value);
    if (!Number.isFinite(n)) return min;
    return Math.max(min, Math.min(max, Math.round(n)));
  };
  const text = (value: unknown, max: number) =>
    typeof value === 'string' ? value.slice(0, max) : null;

  const callType = body.call_type === 'video' ? 'video' : 'audio';
  const callId = text(body.call_id, 64);
  // Only accept a call id this user actually took part in, when one is given.
  if (callId) {
    const call = await getCallOr404(c.env, callId);
    if (!call || !isParticipant(call, userId)) {
      return c.json({ success: true });
    }
  }

  await c.env.DB.prepare(
    `INSERT INTO call_quality (
       id, user_id, call_id, call_type, duration_seconds, codec, relay,
       out_kbps, in_kbps, loss_percent, rtt_ms, width, height, fps,
       network, device, sdk_int, created_at
     ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, datetime('now'))`
  )
    .bind(
      newId(),
      userId,
      callId,
      callType,
      clamp(body.duration_seconds, 0, 24 * 60 * 60),
      text(body.codec, 32),
      body.relay === true ? 1 : 0,
      clamp(body.out_kbps, 0, 100_000),
      clamp(body.in_kbps, 0, 100_000),
      clamp(body.loss_percent, 0, 100),
      clamp(body.rtt_ms, 0, 60_000),
      clamp(body.width, 0, 8_192),
      clamp(body.height, 0, 8_192),
      clamp(body.fps, 0, 240),
      text(body.network, 32),
      text(body.device, 64),
      clamp(body.sdk_int, 0, 100)
    )
    .run();

  return c.json({ success: true });
});

calls.post('/:id/end', async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id');
  const { status = 'ended', duration } = await c.req.json().catch(() => ({}));
  const call = await getCallOr404(c.env, id);
  if (!call) return c.json({ error: 'Call not found' }, 404);
  if (!isParticipant(call, userId)) return c.json({ error: 'Not authorized' }, 403);
  // Don't let a stale/duplicate "end" request overwrite an already-finished call's outcome.
  if (call.ended_at) return c.json({ success: true });

  const ended = await c.env.DB.prepare("UPDATE calls SET status = ?, duration = ?, ended_at = datetime('now') WHERE id = ? AND ended_at IS NULL AND (caller_id = ? OR receiver_id = ?)")
    .bind(status, duration ?? null, id, userId, userId)
    .run();
  if (!ended.meta.changes) return c.json({ success: true });

  const otherId = call.caller_id === userId ? call.receiver_id : call.caller_id;
  await broadcastToRoom(c.env, userRoomId(otherId), { type: 'call:ended', callId: id, status });
  return c.json({ success: true });
});

calls.get('/history', async (c) => {
  const userId = c.get('userId');
  const limit = Math.min(Math.max(Number(c.req.query('limit')) || 50, 1), 200);
  // Waiting (parked, callee-offline) calls stay out of history until they are
  // delivered (ringing) or end — a caller still watching "Calling…" has no
  // finished call to list yet, and older apps would not know the status.
  const { results } = await c.env.DB.prepare(
    `SELECT cl.*, u.id as other_id, u.full_name, u.avatar_url FROM calls cl
     JOIN users u ON u.id = (CASE WHEN cl.caller_id = ? THEN cl.receiver_id ELSE cl.caller_id END)
     WHERE (cl.caller_id = ? OR cl.receiver_id = ?) AND cl.status != 'waiting'
     ORDER BY cl.created_at DESC LIMIT ?`
  )
    .bind(userId, userId, userId, limit)
    .all();

  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const rows = (results ?? []) as any[];
  const otherIds = [...new Set(rows.map((r) => r.other_id))];
  const [settingsEntries, friendEntries] = await Promise.all([
    Promise.all(otherIds.map(async (id) => [id, await getPrivacySettings(c.env, id)] as const)),
    Promise.all(otherIds.map(async (id) => [id, await areFriends(c.env, userId, id)] as const)),
  ]);
  const settingsMap = new Map(settingsEntries);
  const friendMap = new Map(friendEntries);

  const history = rows.map((r) => {
    const settings = settingsMap.get(r.other_id);
    const otherProfile = settings
      ? applyPrivacy({ id: r.other_id, full_name: r.full_name, avatar_url: r.avatar_url ?? undefined }, userId, settings, !!friendMap.get(r.other_id))
      : { id: r.other_id, full_name: r.full_name, avatar_url: r.avatar_url ?? undefined };
    const { other_id, full_name, avatar_url, ...rest } = r;
    void other_id;
    void full_name;
    void avatar_url;
    return { ...rest, other_profile: otherProfile };
  });

  return c.json({ history });
});

export default calls;
