import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { beforeEach, describe, expect, it } from 'vitest';
import { sweepStaleCalls } from '../src/lib/call-cleanup';
import { deliverWaitingCalls } from '../src/lib/call-delivery';

beforeEach(async () => {
  await applyD1Migrations(env.DB, env.TEST_MIGRATIONS);
});

async function makeUser(label: string): Promise<{ id: string; token: string }> {
  const email = `${label}-${crypto.randomUUID()}@example.test`;
  const headers = { 'Content-Type': 'application/json', 'CF-Connecting-IP': `2001:db8:${crypto.randomUUID().slice(0, 4)}::1` };
  const signup = await SELF.fetch('https://example.test/auth/signup', {
    method: 'POST', headers, body: JSON.stringify({ email, password: 'password123' }),
  });
  expect(signup.status).toBe(201);
  const login = await SELF.fetch('https://example.test/auth/login', {
    method: 'POST', headers, body: JSON.stringify({ email, password: 'password123' }),
  });
  expect(login.status).toBe(200);
  const session = await login.json() as { access_token: string; user: { id: string } };
  return { id: session.user.id, token: session.access_token };
}

async function startCall(token: string, receiverId: string) {
  const res = await SELF.fetch('https://example.test/calls', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${token}`,
      'CF-Connecting-IP': `2001:db8:${crypto.randomUUID().slice(0, 4)}::1`,
    },
    body: JSON.stringify({ receiver_id: receiverId, call_type: 'audio', offer_sdp: { type: 'offer', sdp: 'x' } }),
  });
  expect(res.status).toBe(201);
  return res.json() as Promise<{ call: { id: string; status: string }; reason: string }>;
}

async function seedCall(
  callerId: string, receiverId: string, status: string, createdAt: Date,
  endedAt: string | null = null,
): Promise<string> {
  const id = crypto.randomUUID();
  await env.DB.prepare(
    `INSERT INTO calls (id, caller_id, receiver_id, call_type, status, offer_sdp, created_at, ended_at)
     VALUES (?, ?, ?, 'audio', ?, ?, ?, ?)`,
  ).bind(id, callerId, receiverId, status, JSON.stringify({ type: 'offer', sdp: 'x' }), createdAt.toISOString(), endedAt).run();
  return id;
}

async function callRow(id: string) {
  return env.DB.prepare('SELECT status, ended_at, created_at FROM calls WHERE id = ?').bind(id)
    .first<{ status: string; ended_at: string | null; created_at: string }>();
}

type SocketEvent = Record<string, unknown> & { type?: string; callId?: string; call?: { id?: string } };

async function connectSocket(userId: string, token: string) {
  const query = new URLSearchParams({ room: `user:${userId}`, token });
  const res = await SELF.fetch(`https://example.test/realtime/connect?${query}`, {
    headers: { Upgrade: 'websocket' },
  });
  expect(res.status).toBe(101);
  const ws = res.webSocket!;
  ws.accept();
  const messages: SocketEvent[] = [];
  ws.addEventListener('message', (event) => {
    try {
      messages.push(JSON.parse(String(event.data)) as SocketEvent);
    } catch {
      // Non-JSON frames are not part of this contract.
    }
  });
  return { ws, messages };
}

async function waitFor(predicate: () => boolean, timeoutMs = 4_000): Promise<void> {
  const start = Date.now();
  while (!predicate()) {
    if (Date.now() - start > timeoutMs) throw new Error('timed out waiting for realtime event');
    await new Promise((resolve) => setTimeout(resolve, 25));
  }
}

const minutesAgo = (m: number) => new Date(Date.now() - m * 60_000);
const hoursAgo = (h: number) => new Date(Date.now() - h * 60 * 60_000);

describe('offline calls wait, then ring when the callee comes online (owner 2026-12-05)', () => {
  it('offline attempt: waiting row (not ringing, not finished), and waiting does not make the callee busy', async () => {
    const a = await makeUser('a');
    const b = await makeUser('b');
    const c = await makeUser('c');

    const first = await startCall(a.token, b.id);
    expect(first.reason).toBe('offline');
    expect(first.call.status).toBe('waiting');
    const row = await callRow(first.call.id);
    expect(row?.status).toBe('waiting');
    expect(row?.ended_at).toBeNull();

    // A second caller must also be told "offline", never "busy", while B is away.
    const second = await startCall(c.token, b.id);
    expect(second.reason).toBe('offline');
  });

  it('deliverWaitingCalls flips a waiting call to ringing and tells both sides', async () => {
    const a = await makeUser('a');
    const b = await makeUser('b');
    const aSocket = await connectSocket(a.id, a.token);
    const bSocket = await connectSocket(b.id, b.token);
    const waitingId = await seedCall(a.id, b.id, 'waiting', minutesAgo(5));

    const delivered = await deliverWaitingCalls(env, b.id);
    expect(delivered).toBe(1);

    const row = await callRow(waitingId);
    expect(row?.status).toBe('ringing');
    expect(row?.ended_at).toBeNull();
    // Ringing starts now, not when the caller first tapped call.
    expect(new Date(row!.created_at).getTime()).toBeGreaterThan(minutesAgo(1).getTime());

    await waitFor(() => bSocket.messages.some((m) => m.type === 'call:incoming' && m.call?.id === waitingId));
    const incoming = bSocket.messages.find((m) => m.type === 'call:incoming')!;
    expect((incoming.call as { offer_sdp?: { sdp?: string } }).offer_sdp?.sdp).toBe('x');

    await waitFor(() => aSocket.messages.some((m) => m.type === 'call:ringing' && m.callId === waitingId));
  });

  it('deliverWaitingCalls tells the waiting caller "busy" when the callee is now in a call', async () => {
    const a = await makeUser('a');
    const b = await makeUser('b');
    const c = await makeUser('c');
    await seedCall(c.id, b.id, 'answered', minutesAgo(2));
    const waitingId = await seedCall(a.id, b.id, 'waiting', minutesAgo(6));
    const aSocket = await connectSocket(a.id, a.token);
    const bSocket = await connectSocket(b.id, b.token);

    await deliverWaitingCalls(env, b.id);

    const row = await callRow(waitingId);
    expect(row?.status).toBe('busy');
    expect(row?.ended_at).not.toBeNull();
    await waitFor(() => aSocket.messages.some((m) => m.type === 'call:busy' && m.callId === waitingId));
    expect(bSocket.messages.some((m) => m.type === 'call:incoming')).toBe(false);
  });

  it('two waiting callers: the first delivered rings, the second is told busy', async () => {
    const a = await makeUser('a');
    const b = await makeUser('b');
    const c = await makeUser('c');
    const firstId = await seedCall(a.id, b.id, 'waiting', minutesAgo(10));
    const secondId = await seedCall(c.id, b.id, 'waiting', minutesAgo(5));
    const aSocket = await connectSocket(a.id, a.token);
    const cSocket = await connectSocket(c.id, c.token);
    await connectSocket(b.id, b.token);

    await deliverWaitingCalls(env, b.id);

    expect((await callRow(firstId))?.status).toBe('ringing');
    expect((await callRow(secondId))?.status).toBe('busy');
    await waitFor(() => aSocket.messages.some((m) => m.type === 'call:ringing' && m.callId === firstId));
    await waitFor(() => cSocket.messages.some((m) => m.type === 'call:busy' && m.callId === secondId));
  });

  it('delivery ignores other users and already-finished calls', async () => {
    const a = await makeUser('a');
    const b = await makeUser('b');
    const c = await makeUser('c');
    const waitingForB = await seedCall(a.id, b.id, 'waiting', minutesAgo(3));
    const finishedForB = await seedCall(a.id, b.id, 'waiting', minutesAgo(3), new Date().toISOString());
    await env.DB.prepare("UPDATE calls SET status = 'missed' WHERE id = ?").bind(finishedForB).run();

    await deliverWaitingCalls(env, c.id);
    expect((await callRow(waitingForB))?.status).toBe('waiting');

    await deliverWaitingCalls(env, b.id);
    expect((await callRow(waitingForB))?.status).toBe('ringing');
    expect((await callRow(finishedForB))?.status).toBe('missed');
  });

  it('end to end: caller waits on "Calling…", callee opens the app, both sides update', async () => {
    const a = await makeUser('a');
    const b = await makeUser('b');
    const aSocket = await connectSocket(a.id, a.token);

    // B is offline: A gets a waiting call and hears nothing yet.
    const placed = await startCall(a.token, b.id);
    expect(placed.reason).toBe('offline');
    expect((await callRow(placed.call.id))?.status).toBe('waiting');
    expect(aSocket.messages.some((m) => m.type === 'call:ringing')).toBe(false);

    // B opens the app: the socket connect itself delivers the waiting call.
    const bSocket = await connectSocket(b.id, b.token);
    await waitFor(() => bSocket.messages.some((m) => m.type === 'call:incoming' && m.call?.id === placed.call.id));
    await waitFor(() => aSocket.messages.some((m) => m.type === 'call:ringing' && m.callId === placed.call.id));
    expect((await callRow(placed.call.id))?.status).toBe('ringing');
  });

  it('sweep ends stale waiting rows as missed and leaves fresh ones waiting', async () => {
    const a = await makeUser('a');
    const b = await makeUser('b');
    const staleWaiting = await seedCall(a.id, b.id, 'waiting', hoursAgo(13));
    const freshWaiting = await seedCall(a.id, b.id, 'waiting', hoursAgo(1));

    await sweepStaleCalls(env);

    const stale = await callRow(staleWaiting);
    expect(stale?.status).toBe('missed');
    expect(stale?.ended_at).not.toBeNull();
    expect((await callRow(freshWaiting))?.status).toBe('waiting');
  });

  it('call history hides waiting rows until the call is delivered or ends', async () => {
    const a = await makeUser('a');
    const b = await makeUser('b');
    const waitingId = await seedCall(a.id, b.id, 'waiting', minutesAgo(1));
    const endedId = await seedCall(a.id, b.id, 'missed', hoursAgo(2), hoursAgo(2).toISOString());

    const res = await SELF.fetch('https://example.test/calls/history?limit=10', {
      headers: { Authorization: `Bearer ${a.token}` },
    });
    expect(res.status).toBe(200);
    const body = await res.json() as { history: Array<{ id: string }> };
    const ids = body.history.map((h) => h.id);
    expect(ids).toContain(endedId);
    expect(ids).not.toContain(waitingId);
  });
});
