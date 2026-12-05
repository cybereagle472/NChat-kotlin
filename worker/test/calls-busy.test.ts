import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { beforeEach, describe, expect, it } from 'vitest';
import { sweepStaleCalls } from '../src/lib/call-cleanup';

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

async function seedCall(callerId: string, receiverId: string, status: string, createdAt: Date): Promise<string> {
  const id = crypto.randomUUID();
  await env.DB.prepare(
    `INSERT INTO calls (id, caller_id, receiver_id, call_type, status, offer_sdp, created_at)
     VALUES (?, ?, ?, 'audio', ?, NULL, ?)`,
  ).bind(id, callerId, receiverId, status, createdAt.toISOString()).run();
  return id;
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

async function callRow(id: string) {
  return env.DB.prepare('SELECT status, ended_at FROM calls WHERE id = ?').bind(id)
    .first<{ status: string; ended_at: string | null }>();
}

async function ringingCountFor(userId: string): Promise<number> {
  const row = await env.DB.prepare(
    `SELECT COUNT(*) AS n FROM calls WHERE (caller_id = ? OR receiver_id = ?) AND status = 'ringing'`,
  ).bind(userId, userId).first<{ n: number }>();
  return row?.n ?? 0;
}

const minutesAgo = (m: number) => new Date(Date.now() - m * 60_000);
const hoursAgo = (h: number) => new Date(Date.now() - h * 60 * 60_000);

describe('POST /calls busy/offline reasons (2026-12-05 always-busy regression)', () => {
  it('fresh ringing call: caller is told busy, no new ringing row is created', async () => {
    const a = await makeUser('a');
    const b = await makeUser('b');
    const c = await makeUser('c');
    await seedCall(c.id, b.id, 'ringing', new Date());

    const body = await startCall(a.token, b.id);
    expect(body.reason).toBe('busy');
    expect(body.call.status).toBe('busy');
    const row = await callRow(body.call.id);
    expect(row?.status).toBe('busy');
    expect(row?.ended_at).not.toBeNull();
    // Only the seeded call is ringing: the busy attempt must not add another.
    expect(await ringingCountFor(b.id)).toBe(1);
  });

  it('stale ringing call no longer blocks: caller is not told busy', async () => {
    const a = await makeUser('a');
    const b = await makeUser('b');
    const c = await makeUser('c');
    await seedCall(c.id, b.id, 'ringing', minutesAgo(10));

    const body = await startCall(a.token, b.id);
    expect(body.reason).not.toBe('busy');
    expect(await ringingCountFor(b.id)).toBe(1); // still only the stale seed
  });

  it('fresh answered call: caller is told busy', async () => {
    const a = await makeUser('a');
    const b = await makeUser('b');
    const c = await makeUser('c');
    await seedCall(c.id, b.id, 'answered', minutesAgo(5));

    const body = await startCall(a.token, b.id);
    expect(body.reason).toBe('busy');
    expect(body.call.status).toBe('busy');
  });

  it('stale answered call no longer blocks: caller is not told busy', async () => {
    const a = await makeUser('a');
    const b = await makeUser('b');
    const c = await makeUser('c');
    await seedCall(c.id, b.id, 'answered', hoursAgo(7));

    const body = await startCall(a.token, b.id);
    expect(body.reason).not.toBe('busy');
  });

  it('offline callee (no socket, no live call): reason offline, call waits instead of ringing', async () => {
    const a = await makeUser('a');
    const b = await makeUser('b');

    const body = await startCall(a.token, b.id);
    expect(body.reason).toBe('offline');
    // 2026-12-05 follow-up: an offline attempt is parked as `waiting` (no ringing
    // row, nothing broadcast) and delivered the moment the callee comes online —
    // see calls-waiting.test.ts. It must never count as busy meanwhile.
    expect(body.call.status).toBe('waiting');
    const row = await callRow(body.call.id);
    expect(row?.status).toBe('waiting');
    expect(row?.ended_at).toBeNull();
    expect(await ringingCountFor(b.id)).toBe(0);
  });
});

describe('sweepStaleCalls', () => {
  it('ends stale ringing/answered rows and leaves fresh ones alone', async () => {
    const a = await makeUser('a');
    const b = await makeUser('b');
    const staleRinging = await seedCall(a.id, b.id, 'ringing', minutesAgo(3));
    const staleAnswered = await seedCall(a.id, b.id, 'answered', hoursAgo(13));
    const freshRinging = await seedCall(a.id, b.id, 'ringing', new Date());

    const swept = await sweepStaleCalls(env);
    expect(swept).toBeGreaterThanOrEqual(2);
    expect((await callRow(staleRinging))?.status).toBe('missed');
    expect((await callRow(staleAnswered))?.status).toBe('ended');
    expect((await callRow(freshRinging))?.status).toBe('ringing');
  });
});
