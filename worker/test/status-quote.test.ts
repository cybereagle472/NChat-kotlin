import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { beforeEach, describe, expect, it } from 'vitest';

const ip = () => `2001:db8:${crypto.randomUUID().slice(0, 4)}::1`;

async function signup(name: string) {
  const res = await SELF.fetch('https://example.test/auth/signup', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'CF-Connecting-IP': ip() },
    body: JSON.stringify({
      email: `${name}-${crypto.randomUUID()}@example.test`,
      password: 'password123',
      full_name: name,
    }),
  });
  expect(res.status).toBe(201);
  const body = (await res.json()) as { user: { id: string }; access_token: string };
  return { id: body.user.id, token: body.access_token };
}

async function makeFriends(a: string, b: string) {
  await env.DB.prepare('INSERT INTO friendships (id, user1_id, user2_id) VALUES (?, ?, ?)')
    .bind(crypto.randomUUID(), a, b)
    .run();
}

async function sendWithQuote(token: string, receiverId: string, content: string, extra: Record<string, unknown>) {
  const res = await SELF.fetch('https://example.test/messages', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${token}`,
      'CF-Connecting-IP': ip(),
    },
    body: JSON.stringify({ receiver_id: receiverId, content, type: 'text', ...extra }),
  });
  return res;
}

beforeEach(async () => {
  await applyD1Migrations(env.DB, env.TEST_MIGRATIONS);
});

describe('status quotes on direct messages', () => {
  it('stores status_ref/status_type and hands them back on the message', async () => {
    const [alice, bob] = await Promise.all([signup('alice'), signup('bob')]);
    await makeFriends(alice.id, bob.id);

    const res = await sendWithQuote(alice.token, bob.id, 'Nice status!', {
      status_ref: 'status-123',
      status_type: 'video',
    });
    expect(res.status).toBe(201);
    const body = (await res.json()) as {
      message: { id: string; status_ref?: string; status_type?: string };
    };
    // The quote rides the message both ways: the wire answer (what the sender's
    // device reconciles with) and the stored row (what history fetches return).
    expect(body.message.status_ref).toBe('status-123');
    expect(body.message.status_type).toBe('video');
    const row = (await env.DB.prepare('SELECT status_ref, status_type FROM messages WHERE id = ?')
      .bind(body.message.id)
      .first()) as { status_ref: string; status_type: string } | null;
    expect(row).toEqual({ status_ref: 'status-123', status_type: 'video' });
  });

  it('a plain message carries no quote', async () => {
    const [alice, bob] = await Promise.all([signup('alice'), signup('bob')]);
    await makeFriends(alice.id, bob.id);

    const res = await sendWithQuote(alice.token, bob.id, 'Hello', {});
    expect(res.status).toBe(201);
    const body = (await res.json()) as { message: { status_ref?: string; status_type?: string } };
    expect(body.message.status_ref).toBeUndefined();
    expect(body.message.status_type).toBeUndefined();
  });

  it('rejects a status quote whose kind it does not know', async () => {
    const [alice, bob] = await Promise.all([signup('alice'), signup('bob')]);
    await makeFriends(alice.id, bob.id);

    const res = await sendWithQuote(alice.token, bob.id, 'Nice status!', {
      status_ref: 'status-123',
      status_type: 'audio',
    });
    expect(res.status).toBe(400);
  });
});
