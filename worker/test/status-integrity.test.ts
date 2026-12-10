import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { beforeAll, describe, expect, it } from 'vitest';
import app from '../src/index';
import type { Env } from '../src/types';

const ip = () => `2001:db8:${crypto.randomUUID().slice(0, 4)}::1`;
const DAY_MS = 86_400_000;

async function signup(name: string) {
  const res = await SELF.fetch('https://example.test/auth/signup', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'CF-Connecting-IP': ip() },
    body: JSON.stringify({ email: `${name}-${crypto.randomUUID()}@example.test`, password: 'password123', full_name: name }),
  });
  expect(res.status).toBe(201);
  const body = (await res.json()) as { user: { id: string }; access_token: string };
  return { id: body.user.id, token: body.access_token };
}

async function befriend(a: string, b: string) {
  await env.DB.prepare('INSERT INTO friendships (id, user1_id, user2_id) VALUES (?, ?, ?)')
    .bind(crypto.randomUUID(), a, b).run();
}

async function markDeleted(userId: string) {
  await env.DB.prepare('INSERT OR IGNORE INTO deleted_accounts (user_id, deleted_at) VALUES (?, ?)')
    .bind(userId, new Date().toISOString()).run();
}

function countedEnv(counter: { invocations: number }) {
  const tick = () => { counter.invocations += 1; };
  const real = new WeakMap<object, D1PreparedStatement>();
  const wrap = (stmt: D1PreparedStatement): D1PreparedStatement => {
    const w: Partial<D1PreparedStatement> = {
      bind: (...args: unknown[]) => {
        const bound = stmt.bind(...args);
        const next = wrap(bound);
        real.set(next, bound);
        return next;
      },
      run: async () => { tick(); return (real.get(w as object) ?? stmt).run(); },
      all: async <T = unknown>() => { tick(); return (real.get(w as object) ?? stmt).all<T>(); },
      first: async <T = unknown>(col?: string) => {
        tick();
        const s = real.get(w as object) ?? stmt;
        return (col === undefined ? s.first<T>() : s.first<T>(col)) as Promise<T>;
      },
      raw: async <T = unknown>() => { tick(); return (real.get(w as object) ?? stmt).raw<T>(); },
    };
    real.set(w as object, stmt);
    return w as D1PreparedStatement;
  };
  const bindings = {
    ...env,
    DB: {
      prepare: (sql: string) => wrap(env.DB.prepare(sql)),
      batch: async (stmts: D1PreparedStatement[]) => { tick(); return env.DB.batch(stmts.map((s) => real.get(s) ?? s)); },
      exec: (sql: string) => env.DB.exec(sql),
      dump: () => env.DB.dump(),
    },
  } as unknown as Env;
  return bindings;
}

function authHeaders(token: string, json = true): Record<string, string> {
  return {
    Authorization: `Bearer ${token}`,
    'CF-Connecting-IP': ip(),
    ...(json ? { 'Content-Type': 'application/json' } : {}),
  };
}

async function uploadStatusImage(token: string) {
  const form = new FormData();
  form.set('file', new File([new Uint8Array([0xff, 0xd8, 0xff, 0xd9])], 's.jpg', { type: 'image/jpeg' }));
  form.set('purpose', 'status');
  const res = await SELF.fetch('https://example.test/media/upload', {
    method: 'POST', headers: authHeaders(token, false), body: form,
  });
  expect(res.status).toBe(201);
  return (await res.json()) as { key: string; url: string };
}

beforeAll(async () => {
  await applyD1Migrations(env.DB, env.TEST_MIGRATIONS);
});

describe('WP-02 Status integrity, bounded queries and tombstones', () => {
  it('commits the status row and its custom audience atomically (real D1 mid-batch SQL error leaves no orphan)', async () => {
    const [owner, excluded] = await Promise.all([signup('atomic-owner'), signup('atomic-excluded')]);
    await befriend(owner.id, excluded.id);
    const real = new WeakMap<object, { sql: string; args: unknown[] }>();
    const wrap = (sql: string, args: unknown[]): D1PreparedStatement => {
      const w = {
        bind: (...next: unknown[]) => wrap(sql, next),
        run: () => env.DB.prepare(sql).bind(...args).run(),
        all: <T = unknown>() => env.DB.prepare(sql).bind(...args).all<T>(),
        first: <T = unknown>(col?: string) => (col === undefined
          ? env.DB.prepare(sql).bind(...args).first<T>()
          : env.DB.prepare(sql).bind(...args).first<T>(col)) as Promise<T>,
        raw: <T = unknown>() => env.DB.prepare(sql).bind(...args).raw<T>(),
      } as unknown as D1PreparedStatement;
      real.set(w, { sql, args });
      return w;
    };
    const failingEnv = {
      ...env,
      DB: {
        prepare: (sql: string) => wrap(sql, []),
        batch: (stmts: D1PreparedStatement[]) => env.DB.batch(stmts.map((s) => {
          const meta = real.get(s);
          if (meta && /INSERT INTO status_audience/i.test(meta.sql)) {
            return env.DB.prepare('INSERT INTO status_audience (status_id, wp02_no_such_column) VALUES (?, ?)').bind(...meta.args);
          }
          return meta ? env.DB.prepare(meta.sql).bind(...meta.args) : s;
        })),
        exec: (sql: string) => env.DB.exec(sql),
        dump: () => env.DB.dump(),
      },
    } as unknown as Env;
    const res = await app.request('https://example.test/status', {
      method: 'POST',
      headers: authHeaders(owner.token),
      body: JSON.stringify({
        content_type: 'text', text_content: 'Must not half-post',
        privacy: 'contacts_except', audience_ids: [excluded.id],
      }),
    }, failingEnv);
    expect(res.status).toBeGreaterThanOrEqual(500);
    const row = await env.DB.prepare('SELECT COUNT(*) AS n FROM statuses WHERE user_id = ?')
      .bind(owner.id).first<{ n: number }>();
    expect(row?.n).toBe(0);
    const aud = await env.DB.prepare('SELECT COUNT(*) AS n FROM status_audience WHERE status_id IN (SELECT id FROM statuses WHERE user_id = ?)')
      .bind(owner.id).first<{ n: number }>();
    expect(aud?.n).toBe(0);
  });

  it('keeps exact custom-audience visibility (fail-closed on empty legacy audience) in bounded D1 queries', async () => {
    const owner = await signup('scale-owner');
    const friends = await Promise.all(Array.from({ length: 35 }, (_, i) => signup(`scale-f-${i}`)));
    await env.DB.batch(friends.map((f) => env.DB.prepare('INSERT INTO friendships (id, user1_id, user2_id) VALUES (?, ?, ?)')
      .bind(crypto.randomUUID(), owner.id, f.id)));

    const expires = new Date(Date.now() + DAY_MS).toISOString();
    const mk = (id: string, privacy: string, audience: string[] = []) => [
      env.DB.prepare(`INSERT INTO statuses (id, user_id, content_type, text_content, privacy, expires_at)
        VALUES (?, ?, 'text', ?, ?, ?)`).bind(id, owner.id, `post-${id}`, privacy, expires),
      ...audience.map((uid) => env.DB.prepare('INSERT INTO status_audience (status_id, user_id) VALUES (?, ?)').bind(id, uid)),
    ];
    await env.DB.batch([
      ...mk('st-contacts', 'contacts'),
      ...mk('st-only-0-5', 'only_share_with', [friends[0].id, friends[5].id]),
      ...mk('st-except-1', 'contacts_except', [friends[1].id]),
      ...mk('st-except-empty', 'contacts_except'),
      ...mk('st-only-empty', 'only_share_with'),
      ...mk('st-except-2', 'contacts_except', [friends[2].id]),
      ...mk('st-only-3', 'only_share_with', [friends[3].id]),
      ...mk('st-except-4', 'contacts_except', [friends[4].id]),
    ]);

    for (const [idx, expected] of [
      [0, ['st-contacts', 'st-only-0-5', 'st-except-1', 'st-except-2', 'st-except-4']],
      [1, ['st-contacts', 'st-except-2', 'st-except-4']],
      [2, ['st-contacts', 'st-except-1', 'st-except-4']],
    ] as const) {
      const counter = { invocations: 0 };
      const res = await app.request('https://example.test/status/feed', {
        headers: authHeaders(friends[idx].token, false),
      }, countedEnv(counter));
      expect(res.status).toBe(200);
      const body = (await res.json()) as { statuses: Array<{ id: string }> };
      expect(body.statuses.map((s) => s.id).sort()).toEqual([...expected].sort());
      expect(counter.invocations).toBeLessThanOrEqual(8);
    }

    const postCounter = { invocations: 0 };
    const post = await app.request('https://example.test/status', {
      method: 'POST',
      headers: authHeaders(owner.token),
      body: JSON.stringify({
        content_type: 'text', text_content: 'Thirty chosen friends',
        privacy: 'only_share_with', audience_ids: friends.slice(0, 30).map((f) => f.id),
      }),
    }, countedEnv(postCounter));
    expect(post.status).toBe(201);
    expect(postCounter.invocations).toBeLessThanOrEqual(25);
  });

  it('accepts 1.0.109 status shapes and rejects invalid content_type, duration and field types', async () => {
    const owner = await signup('shape-owner');
    const post = (payload: unknown) => SELF.fetch('https://example.test/status', {
      method: 'POST', headers: authHeaders(owner.token), body: JSON.stringify(payload),
    });

    expect((await post({ content_type: 'text', text_content: 'hello' })).status).toBe(201);
    const img = await uploadStatusImage(owner.token);
    const vid = await uploadStatusImage(owner.token);
    expect((await post({ content_type: 'image', content_url: img.url, duration: 0 })).status).toBe(201);
    expect((await post({ content_type: 'video', content_url: vid.url, duration: 18_000 })).status).toBe(201);

    for (const bad of [
      { content_type: 'html', text_content: 'x' },
      { content_type: { kind: 'text' }, text_content: 'x' },
      { content_type: 'text', text_content: 'x', duration: -1 },
      { content_type: 'video', content_url: vid.url, duration: '5000' },
      { content_type: 'video', content_url: vid.url, duration: 180_001 },
      { content_type: 'text', text_content: 'x', caption: { bad: true } },
    ]) {
      const res = await post(bad);
      expect(res.status, JSON.stringify(bad)).toBe(400);
    }
  });

  it('validates mute targets and hides tombstoned accounts from feed, views, mute list, audience and status media', async () => {
    const [viewer, gone, live] = await Promise.all([signup('mute-v'), signup('mute-gone'), signup('mute-live')]);
    await Promise.all([befriend(viewer.id, gone.id), befriend(viewer.id, live.id)]);

    const mute = (target: unknown) => SELF.fetch('https://example.test/status/mute', {
      method: 'POST', headers: authHeaders(viewer.token), body: JSON.stringify({ muted_user_id: target }),
    });
    expect((await mute(viewer.id)).status).toBe(400);
    expect((await mute('no-such-user')).status).toBe(400);
    expect((await mute({ id: live.id })).status).toBe(400);
    expect((await mute(live.id)).status).toBe(200);
    expect((await mute(live.id)).status).toBe(200);

    const img = await uploadStatusImage(gone.token);
    const goneStatus = await SELF.fetch('https://example.test/status', {
      method: 'POST', headers: authHeaders(gone.token),
      body: JSON.stringify({ content_type: 'image', content_url: img.url, privacy: 'contacts' }),
    });
    expect(goneStatus.status).toBe(201);
    const { status: posted } = (await goneStatus.json()) as { status: { id: string } };

    // Tombstone the poster, plus one legacy muted row pointing at a now-deleted account.
    await markDeleted(gone.id);
    await env.DB.prepare('INSERT OR IGNORE INTO muted_statuses (user_id, muted_user_id) VALUES (?, ?)')
      .bind(viewer.id, gone.id).run();

    expect((await mute(gone.id)).status).toBe(400);
    const muted = await SELF.fetch('https://example.test/status/muted', { headers: authHeaders(viewer.token, false) });
    expect(((await muted.json()) as { muted: string[] }).muted).toEqual([live.id]);

    const feed = await SELF.fetch('https://example.test/status/feed', { headers: authHeaders(viewer.token, false) });
    const feedIds = ((await feed.json()) as { statuses: Array<{ id: string }> }).statuses.map((s) => s.id);
    expect(feedIds).not.toContain(posted.id);

    const view = await SELF.fetch(`https://example.test/status/${posted.id}/view`, {
      method: 'POST', headers: authHeaders(viewer.token),
    });
    expect(view.status).toBe(404);
    const mediaRead = await SELF.fetch(`https://example.test/media/file/${img.key}`, { headers: authHeaders(viewer.token, false) });
    expect(mediaRead.status).toBe(404);

    const custom = await SELF.fetch('https://example.test/status', {
      method: 'POST', headers: authHeaders(viewer.token),
      body: JSON.stringify({ content_type: 'text', text_content: 'x', privacy: 'only_share_with', audience_ids: [live.id, gone.id] }),
    });
    expect(custom.status).toBe(400);
  });

  it('emits status:deleted after commit only to the owner and permitted audience', async () => {
    const [owner, allowed, excluded] = await Promise.all([
      signup('sdel-owner'), signup('sdel-allowed'), signup('sdel-excluded'),
    ]);
    await Promise.all([befriend(owner.id, allowed.id), befriend(owner.id, excluded.id)]);

    const inbox = async (user: { id: string; token: string }) => {
      const res = await SELF.fetch(`https://example.test/realtime/connect?${new URLSearchParams({ room: `user:${user.id}`, token: user.token })}`, {
        headers: { Upgrade: 'websocket' },
      });
      expect(res.status).toBe(101);
      const socket = res.webSocket!;
      socket.accept();
      const events: Array<{ type?: string; id?: string; user_id?: string }> = [];
      const waiters = new Map<string, () => void>();
      socket.addEventListener('message', (event) => {
        const text = String(event.data);
        waiters.get(text)?.();
        try { events.push(JSON.parse(text)); } catch { /* raw marker */ }
      });
      return {
        events,
        close: () => socket.close(1000, 'done'),
        async flush() {
          const marker = crypto.randomUUID();
          const done = new Promise<void>((resolve) => waiters.set(marker, resolve));
          await env.REALTIME.get(env.REALTIME.idFromName(`user:${user.id}`))
            .fetch('https://internal/broadcast', { method: 'POST', body: marker });
          await done;
          waiters.delete(marker);
        },
      };
    };

    const [ownerBox, allowedBox, excludedBox] = await Promise.all([inbox(owner), inbox(allowed), inbox(excluded)]);
    try {
      for (const payload of [
        { content_type: 'text', text_content: 'only allowed', privacy: 'only_share_with', audience_ids: [allowed.id] },
        { content_type: 'text', text_content: 'all but excluded', privacy: 'contacts_except', audience_ids: [excluded.id] },
      ]) {
        const created = await SELF.fetch('https://example.test/status', {
          method: 'POST', headers: authHeaders(owner.token), body: JSON.stringify(payload),
        });
        expect(created.status).toBe(201);
        const { status } = (await created.json()) as { status: { id: string } };
        await Promise.all([ownerBox.flush(), allowedBox.flush(), excludedBox.flush()]);
        ownerBox.events.length = 0; allowedBox.events.length = 0; excludedBox.events.length = 0;

        const removed = await SELF.fetch(`https://example.test/status/${status.id}`, {
          method: 'DELETE', headers: authHeaders(owner.token, false),
        });
        expect(removed.status).toBe(200);
        await Promise.all([ownerBox.flush(), allowedBox.flush(), excludedBox.flush()]);

        const deletedFor = (box: { events: Array<{ type?: string; id?: string; user_id?: string }> }) =>
          box.events.filter((e) => e.type === 'status:deleted' && e.id === status.id);
        expect(deletedFor(ownerBox)).toEqual([{ type: 'status:deleted', id: status.id, user_id: owner.id }]);
        expect(deletedFor(allowedBox)).toEqual([{ type: 'status:deleted', id: status.id, user_id: owner.id }]);
        expect(deletedFor(excludedBox)).toEqual([]);
      }
    } finally {
      ownerBox.close(); allowedBox.close(); excludedBox.close();
    }
  });
});
