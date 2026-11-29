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

async function sendDirect(token: string, receiverId: string, content: string) {
  const res = await SELF.fetch('https://example.test/messages', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${token}`,
      'CF-Connecting-IP': ip(),
    },
    body: JSON.stringify({ receiver_id: receiverId, content, type: 'text' }),
  });
  expect(res.status).toBe(201);
  return ((await res.json()) as { message: { id: string; delivered_at?: string; is_read: boolean } }).message;
}

beforeEach(async () => {
  await applyD1Migrations(env.DB, env.TEST_MIGRATIONS);
});

describe('direct message delivery receipts', () => {
  it('starts undelivered, stamps delivered_at on POST /messages/delivered, and stays idempotent', async () => {
    const [alice, bob] = await Promise.all([signup('alice'), signup('bob')]);
    await makeFriends(alice.id, bob.id);

    const m1 = await sendDirect(alice.token, bob.id, 'Hello Bob');
    const m2 = await sendDirect(alice.token, bob.id, 'Are you there?');
    expect(m1.delivered_at).toBeUndefined();
    expect(m1.is_read).toBe(false);

    // Bob's device acknowledges receipt (before opening the chat).
    const ack1 = await SELF.fetch('https://example.test/messages/delivered', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${bob.token}` },
      body: JSON.stringify({ sender_id: alice.id }),
    });
    expect(ack1.status).toBe(200);
    const ack1Body = (await ack1.json()) as { success: boolean; delivered_count: number; delivered_at?: string };
    expect(ack1Body.success).toBe(true);
    expect(ack1Body.delivered_count).toBe(2);
    expect(typeof ack1Body.delivered_at).toBe('string');

    // Second acknowledgement is a clean no-op.
    const ack2 = await SELF.fetch('https://example.test/messages/delivered', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${bob.token}` },
      body: JSON.stringify({ sender_id: alice.id }),
    });
    expect(ack2.status).toBe(200);
    expect((await ack2.json()) as { delivered_count: number }).toMatchObject({ success: true, delivered_count: 0 });

    // Alice sees delivered_at on both messages in history and chat list, while is_read stays false.
    const historyRes = await SELF.fetch(`https://example.test/messages/with/${bob.id}`, {
      headers: { Authorization: `Bearer ${alice.token}` },
    });
    expect(historyRes.status).toBe(200);
    const history = (await historyRes.json()) as { messages: Array<{ id: string; delivered_at?: string; is_read: boolean }> };
    const got1 = history.messages.find((m) => m.id === m1.id);
    const got2 = history.messages.find((m) => m.id === m2.id);
    expect(got1?.delivered_at).toBeTruthy();
    expect(got1?.is_read).toBe(false);
    expect(got2?.delivered_at).toBeTruthy();
    expect(got2?.is_read).toBe(false);

    const chatsRes = await SELF.fetch('https://example.test/messages/chats', {
      headers: { Authorization: `Bearer ${alice.token}` },
    });
    expect(chatsRes.status).toBe(200);
    const chats = (await chatsRes.json()) as { chats: Array<{ user_id: string; lastMessage?: { delivered_at?: string; is_read: boolean } }> };
    const bobChat = chats.chats.find((c) => c.user_id === bob.id);
    expect(bobChat?.lastMessage?.delivered_at).toBeTruthy();
    expect(bobChat?.lastMessage?.is_read).toBe(false);
  });

  it('fills delivered_at on mark-read and preserves delivered_at when read receipts are disabled', async () => {
    const [alice, bob] = await Promise.all([signup('alice'), signup('bob')]);
    await makeFriends(alice.id, bob.id);

    // Bob disables read receipts.
    const privRes = await SELF.fetch('https://example.test/privacy', {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${bob.token}` },
      body: JSON.stringify({ read_receipts: false }),
    });
    expect(privRes.status).toBe(200);

    const sent = await sendDirect(alice.token, bob.id, 'Secret check');
    expect(sent.delivered_at).toBeUndefined();

    // Bob opens the chat directly (mark-read without a prior /delivered call).
    const readRes = await SELF.fetch('https://example.test/messages/mark-read', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${bob.token}` },
      body: JSON.stringify({ sender_id: alice.id }),
    });
    expect(readRes.status).toBe(200);

    // Alice still sees delivered_at (2 grey ticks) while is_read remains masked to false!
    const historyRes = await SELF.fetch(`https://example.test/messages/with/${bob.id}`, {
      headers: { Authorization: `Bearer ${alice.token}` },
    });
    const history = (await historyRes.json()) as { messages: Array<{ id: string; delivered_at?: string; is_read: boolean }> };
    const row = history.messages.find((m) => m.id === sent.id);
    expect(row?.delivered_at).toBeTruthy();
    expect(row?.is_read).toBe(false);
  });

  it('rejects delivery acknowledgements from non-friends or blocked users', async () => {
    const [alice, stranger] = await Promise.all([signup('alice'), signup('stranger')]);
    const res = await SELF.fetch('https://example.test/messages/delivered', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${stranger.token}` },
      body: JSON.stringify({ sender_id: alice.id }),
    });
    expect(res.status).toBe(403);
  });
});
