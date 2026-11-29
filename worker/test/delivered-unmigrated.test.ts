import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { describe, expect, it } from 'vitest';

/**
 * Deploying Worker code does not apply migration 0010 automatically: the owner
 * runs the 1-line SQL in Cloudflare D1 Console afterwards. Between deploy and
 * migration, sending, reading, marking read, and POST /messages/delivered must
 * all keep working with zero 500 errors.
 */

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

describe('a server whose database has not been given migration 0010', () => {
  it('handles messages, mark-read, and POST /messages/delivered gracefully without 500s', async () => {
    await applyD1Migrations(env.DB, env.TEST_MIGRATIONS);
    await env.DB.batch([
      env.DB.prepare('DROP INDEX IF EXISTS idx_messages_undelivered'),
      env.DB.prepare('ALTER TABLE messages DROP COLUMN delivered_at'),
    ]);

    const [alice, bob] = await Promise.all([signup('alice'), signup('bob')]);
    await env.DB.prepare('INSERT INTO friendships (id, user1_id, user2_id) VALUES (?, ?, ?)')
      .bind(crypto.randomUUID(), alice.id, bob.id)
      .run();

    const sent = await SELF.fetch('https://example.test/messages', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${alice.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({ receiver_id: bob.id, content: 'Pre-migration hello', type: 'text' }),
    });
    expect(sent.status).toBe(201);

    const ack = await SELF.fetch('https://example.test/messages/delivered', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${bob.token}` },
      body: JSON.stringify({ sender_id: alice.id }),
    });
    expect(ack.status).toBe(200);
    expect(await ack.json()).toMatchObject({ success: true, delivered_count: 0, unsupported: true });

    const read = await SELF.fetch('https://example.test/messages/mark-read', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${bob.token}` },
      body: JSON.stringify({ sender_id: alice.id }),
    });
    expect(read.status).toBe(200);
    expect(await read.json()).toEqual({ success: true });
  });
});
