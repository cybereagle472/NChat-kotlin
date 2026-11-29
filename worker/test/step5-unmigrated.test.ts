import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { describe, expect, it } from 'vitest';
import { runMediaCleanup } from '../src/lib/media-cleanup';

/**
 * Between deploying Step 5 Worker code and running 0011_step5_chat_features.sql
 * in Cloudflare D1 Console, regular messaging, chat list, disappearing GET, and
 * daily cleanup must keep working with zero 500s, while Step 5 write routes
 * return clean 503 migration_required responses.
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

describe('a server whose database has not been given migration 0011', () => {
  it('keeps messaging + cron healthy and returns clean 503 for Step 5 writes', async () => {
    await applyD1Migrations(env.DB, env.TEST_MIGRATIONS);
    await env.DB.batch([
      env.DB.prepare('DROP TABLE IF EXISTS poll_votes'),
      env.DB.prepare('DROP TABLE IF EXISTS polls'),
      env.DB.prepare('DROP TABLE IF EXISTS disappearing_settings'),
      env.DB.prepare('DROP INDEX IF EXISTS idx_messages_expires_at'),
      env.DB.prepare('ALTER TABLE messages DROP COLUMN viewed_at'),
      env.DB.prepare('ALTER TABLE messages DROP COLUMN view_once'),
      env.DB.prepare('ALTER TABLE messages DROP COLUMN expires_at'),
    ]);

    const [alice, bob] = await Promise.all([signup('alice'), signup('bob')]);
    await env.DB.prepare('INSERT INTO friendships (id, user1_id, user2_id) VALUES (?, ?, ?)')
      .bind(crypto.randomUUID(), alice.id, bob.id)
      .run();

    // Regular message send & chat list succeed with zero 500s.
    const sent = await SELF.fetch('https://example.test/messages', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${alice.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({ receiver_id: bob.id, content: 'Pre-0011 hi', type: 'text' }),
    });
    expect(sent.status).toBe(201);

    const chats = await SELF.fetch('https://example.test/messages/chats', {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(chats.status).toBe(200);

    // GET disappearing degrades to 0; PUT returns 503 migration_required.
    const getDis = await SELF.fetch(`https://example.test/messages/disappearing/${bob.id}`, {
      headers: { Authorization: `Bearer ${alice.token}` },
    });
    expect(getDis.status).toBe(200);
    expect(((await getDis.json()) as { ttl_seconds: number }).ttl_seconds).toBe(0);

    const putDis = await SELF.fetch(`https://example.test/messages/disappearing/${bob.id}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}` },
      body: JSON.stringify({ ttl_seconds: 86400 }),
    });
    expect(putDis.status).toBe(503);

    // POST /polls returns 503 migration_required.
    const poll = await SELF.fetch('https://example.test/polls', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${alice.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({
        chat_type: 'dm',
        chat_id: bob.id,
        question: 'Coffee?',
        options: ['Yes', 'No'],
      }),
    });
    expect(poll.status).toBe(503);

    // Daily cron cleanup succeeds cleanly pre-0011.
    const cleanup = await runMediaCleanup(env);
    expect(cleanup.ok).toBe(true);
  });
});
