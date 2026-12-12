import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { beforeEach, describe, expect, it } from 'vitest';
import { statusVisibleTo } from '../src/lib/privacy';

beforeEach(async () => { await applyD1Migrations(env.DB, env.TEST_MIGRATIONS); });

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

function authPost(token: string, path: string, body: unknown) {
  return SELF.fetch(`https://example.test${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}`, 'CF-Connecting-IP': ip() },
    body: JSON.stringify(body),
  });
}

describe('status creation hardening', () => {
  it('a retried client_id returns the original row instead of a duplicate', async () => {
    const { token } = await signup('idem');
    const clientId = `cid-${crypto.randomUUID().slice(0, 8)}`;
    const first = await authPost(token, '/status', {
      content_type: 'text', text_content: 'hello', client_id: clientId,
    });
    expect(first.status).toBe(201);
    const firstBody = (await first.json()) as { status: { id: string } };

    const second = await authPost(token, '/status', {
      content_type: 'text', text_content: 'hello', client_id: clientId,
    });
    expect(second.status).toBe(200);
    const secondBody = (await second.json()) as { status: { id: string }; replayed?: boolean };
    expect(secondBody.replayed).toBe(true);
    expect(secondBody.status.id).toBe(firstBody.status.id);

    const mine = await SELF.fetch('https://example.test/status/mine', {
      headers: { Authorization: `Bearer ${token}`, 'CF-Connecting-IP': ip() },
    });
    const list = (await mine.json()) as { statuses: unknown[] };
    expect(list.statuses).toHaveLength(1);
  });

  it('mine returns the ciphertext payload so the author can open their own status', async () => {
    const { token } = await signup('e2eemine');
    const created = await authPost(token, '/status', {
      content_type: 'text', e2ee_payload: 'ciphertext-blob', e2ee_key_id: 'kid-1',
    });
    expect(created.status).toBe(201);

    // The author's viewer decrypts e2ee_payload with the key saved on this device;
    // an answer without it renders an empty backdrop instead of the text.
    const mine = await SELF.fetch('https://example.test/status/mine', {
      headers: { Authorization: `Bearer ${token}`, 'CF-Connecting-IP': ip() },
    });
    const list = (await mine.json()) as { statuses: Array<{ e2ee_payload?: string; e2ee_key_id?: string }> };
    expect(list.statuses).toHaveLength(1);
    expect(list.statuses[0].e2ee_payload).toBe('ciphertext-blob');
    expect(list.statuses[0].e2ee_key_id).toBe('kid-1');
  });

  it('rejects a video that does not state its duration', async () => {
    const { token } = await signup('nodur');
    const r = await authPost(token, '/status', { content_type: 'video', caption: 'clip' });
    expect(r.status).toBe(400);
    const j = (await r.json()) as { error: string };
    expect(j.error).toMatch(/how long/i);
  });

  it('rejects an unknown content type', async () => {
    const { token } = await signup('badct');
    const r = await authPost(token, '/status', { content_type: 'banana', text_content: 'x' });
    expect(r.status).toBe(400);
    const j = (await r.json()) as { error: string };
    expect(j.error).toMatch(/content type/i);
  });

  it('delete removes the status and its audience rows', async () => {
    const { token, id } = await signup('delst');
    const created = await authPost(token, '/status', { content_type: 'text', text_content: 'bye' });
    expect(created.status).toBe(201);
    const { status } = (await created.json()) as { status: { id: string } };

    // Simulate a custom-audience row (the cleanup must not depend on how it got there).
    const guest = await signup('delguest');
    await env.DB.prepare('INSERT INTO status_audience (status_id, user_id) VALUES (?, ?)')
      .bind(status.id, guest.id).run();

    const del = await SELF.fetch(`https://example.test/status/${status.id}`, {
      method: 'DELETE',
      headers: { Authorization: `Bearer ${token}`, 'CF-Connecting-IP': ip() },
    });
    expect(del.status).toBe(200);

    const mine = await SELF.fetch('https://example.test/status/mine', {
      headers: { Authorization: `Bearer ${token}`, 'CF-Connecting-IP': ip() },
    });
    const list = (await mine.json()) as { statuses: unknown[] };
    expect(list.statuses).toHaveLength(0);

    const audience = await env.DB.prepare('SELECT COUNT(*) AS n FROM status_audience WHERE status_id = ?')
      .bind(status.id).first<{ n: number }>();
    expect(audience?.n ?? 0).toBe(0);
    void id;
  });
});

describe('statusVisibleTo — stricter of the two settings wins', () => {
  it('an everyone post still shows to friends of a default (contacts) account', async () => {
    const owner = await signup('visowner');
    const viewer = await signup('visviewer');
    await makeFriends(owner.id, viewer.id);

    // Default account-wide status_visibility is 'contacts'; per-post 'everyone'
    // is stricter-shared: friends must still see it (it used to hide from all).
    await expect(statusVisibleTo(env, owner.id, viewer.id, 'everyone')).resolves.toBe(true);
    await expect(statusVisibleTo(env, owner.id, viewer.id, 'contacts')).resolves.toBe(true);
  });

  it('an everyone post still hides from non-friends of a default account', async () => {
    const owner = await signup('visowner2');
    const viewer = await signup('visviewer2');
    await expect(statusVisibleTo(env, owner.id, viewer.id, 'everyone')).resolves.toBe(false);
  });

  it('a contacts post hides from a non-friend even when the account is public', async () => {
    const owner = await signup('visowner3');
    const viewer = await signup('visviewer3');
    await env.DB.prepare(
      "UPDATE privacy_settings SET status_visibility = 'everyone' WHERE user_id = ?"
    ).bind(owner.id).run();
    await expect(statusVisibleTo(env, owner.id, viewer.id, 'contacts')).resolves.toBe(false);
    await expect(statusVisibleTo(env, owner.id, viewer.id, 'everyone')).resolves.toBe(true);
  });
});
