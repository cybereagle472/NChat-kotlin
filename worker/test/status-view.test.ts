import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { beforeEach, describe, expect, it } from 'vitest';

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

async function postStatus(token: string): Promise<string> {
  const r = await authPost(token, '/status', { content_type: 'text', text_content: 'hello' });
  expect(r.status).toBe(201);
  const b = (await r.json()) as { status: { id: string } };
  return b.status.id;
}

async function viewCount(statusId: string): Promise<number> {
  const row = await env.DB.prepare('SELECT COUNT(*) as n FROM status_views WHERE status_id = ?')
    .bind(statusId).first<{ n: number }>();
  return Number(row?.n ?? 0);
}

async function setReceipts(userId: string, value: number) {
  await env.DB.prepare(
    `INSERT INTO privacy_settings (user_id, read_receipts) VALUES (?, ?)
     ON CONFLICT(user_id) DO UPDATE SET read_receipts = excluded.read_receipts`
  ).bind(userId, value).run();
}

// Read receipts govern status views both ways: the eye counter must never
// move when either side has them off (WhatsApp's rule, owner decision 5A).
describe('status views honour read receipts', () => {
  it('records a friend view when both sides have receipts on', async () => {
    const author = await signup('vauthor');
    const viewer = await signup('vviewer');
    await makeFriends(author.id, viewer.id);
    const sid = await postStatus(author.token);

    const r = await authPost(viewer.token, `/status/${sid}/view`, {});
    expect(r.status).toBe(200);
    expect(await viewCount(sid)).toBe(1);
  });

  it('records nothing when the viewer has receipts off', async () => {
    const author = await signup('vauthor2');
    const viewer = await signup('vviewer2');
    await makeFriends(author.id, viewer.id);
    await setReceipts(viewer.id, 0);
    const sid = await postStatus(author.token);

    const r = await authPost(viewer.token, `/status/${sid}/view`, {});
    expect(r.status).toBe(200);
    expect(await viewCount(sid)).toBe(0);
  });

  it('records nothing when the author has receipts off', async () => {
    const author = await signup('vauthor3');
    const viewer = await signup('vviewer3');
    await makeFriends(author.id, viewer.id);
    await setReceipts(author.id, 0);
    const sid = await postStatus(author.token);

    const r = await authPost(viewer.token, `/status/${sid}/view`, {});
    expect(r.status).toBe(200);
    expect(await viewCount(sid)).toBe(0);
  });

  it('never records your own tap on your own status', async () => {
    const author = await signup('vself');
    const sid = await postStatus(author.token);

    const r = await authPost(author.token, `/status/${sid}/view`, {});
    expect(r.status).toBe(200);
    expect(await viewCount(sid)).toBe(0);
  });
});
