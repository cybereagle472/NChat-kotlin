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

async function insertStatus(id: string, authorId: string, createdAt: string, privacy = 'contacts') {
  await env.DB.prepare(
    `INSERT INTO statuses (id, user_id, content_type, text_content, privacy, created_at, expires_at)
     VALUES (?, ?, 'text', ?, ?, ?, datetime('now', '+24 hours'))`
  ).bind(id, authorId, `t-${id}`, privacy, createdAt).run();
}

function headers(token: string) {
  return { Authorization: `Bearer ${token}`, 'CF-Connecting-IP': ip() };
}

// Phase C: the feed pages with a created_at|id cursor (bounded requests) and
// custom audiences are checked in bulk — one query for the page, never one
// per status. A client that sends no cursor keeps the old full-list answer.
describe('status feed cursor paging and bulk visibility', () => {
  it('pages oldest-first and still answers a cursorless client with everything', async () => {
    const author = await signup('feedauthor');
    const viewer = await signup('feedviewer');
    await makeFriends(author.id, viewer.id);
    const base = Date.parse('2026-12-11T00:00:00Z');
    for (let i = 0; i < 60; i++) {
      await insertStatus(`st-${String(i).padStart(3, '0')}`, author.id, new Date(base + i * 60_000).toISOString());
    }

    const full = await SELF.fetch('https://example.test/status/feed', { headers: headers(viewer.token) });
    const fullBody = (await full.json()) as { statuses: { id: string }[]; nextCursor: string | null };
    expect(fullBody.statuses).toHaveLength(60);
    expect(fullBody.nextCursor).toBeNull();

    const page1 = await SELF.fetch('https://example.test/status/feed?cursor=', { headers: headers(viewer.token) });
    const page1Body = (await page1.json()) as { statuses: { id: string }[]; nextCursor: string | null };
    expect(page1Body.statuses).toHaveLength(50);
    expect(page1Body.nextCursor).toBeTruthy();

    const page2 = await SELF.fetch(
      `https://example.test/status/feed?cursor=${encodeURIComponent(page1Body.nextCursor as string)}`,
      { headers: headers(viewer.token) }
    );
    const page2Body = (await page2.json()) as { statuses: { id: string }[]; nextCursor: string | null };
    expect(page2Body.statuses).toHaveLength(10);
    expect(page2Body.nextCursor).toBeNull();

    // The pages walk the same list the cursorless answer gives: same order,
    // nothing repeated, nothing dropped.
    const paged = [...page1Body.statuses, ...page2Body.statuses].map((s) => s.id);
    expect(paged).toEqual(fullBody.statuses.map((s) => s.id));
    expect(paged[0]).toBe('st-000');
    expect(paged[59]).toBe('st-059');
  });

  it('rejects a malformed cursor instead of guessing', async () => {
    const viewer = await signup('feedbadcursor');
    const res = await SELF.fetch('https://example.test/status/feed?cursor=nonsense', { headers: headers(viewer.token) });
    expect(res.status).toBe(400);
  });

  it('filters custom audiences through the bulk path', async () => {
    const author = await signup('feedaudience');
    const viewer = await signup('feedaudienceviewer');
    const other = await signup('feedaudienceother');
    await makeFriends(author.id, viewer.id);
    await makeFriends(author.id, other.id);
    const at = new Date(Date.parse('2026-12-11T00:00:00Z')).toISOString();

    await insertStatus('aud-in', author.id, at, 'only_share_with');
    await insertStatus('aud-except-viewer', author.id, at, 'contacts_except');
    await insertStatus('aud-except-other', author.id, at, 'contacts_except');
    await env.DB.prepare('INSERT INTO status_audience (status_id, user_id) VALUES (?, ?)').bind('aud-in', viewer.id).run();
    await env.DB.prepare('INSERT INTO status_audience (status_id, user_id) VALUES (?, ?)').bind('aud-except-viewer', viewer.id).run();
    await env.DB.prepare('INSERT INTO status_audience (status_id, user_id) VALUES (?, ?)').bind('aud-except-other', other.id).run();

    const res = await SELF.fetch('https://example.test/status/feed', { headers: headers(viewer.token) });
    const body = (await res.json()) as { statuses: { id: string }[] };
    const ids = body.statuses.map((s) => s.id).sort();
    // Listed for the viewer, excluded but not the excluded one, and the
    // exception aimed at somebody else — all as before the batching.
    expect(ids).toEqual(['aud-except-other', 'aud-in']);
  });
});
