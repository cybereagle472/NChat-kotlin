import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { beforeEach, describe, expect, it } from 'vitest';

/**
 * The owner's rule of 2026-11-30: a username is **unique**, and it may be **changed once every
 * seven days** — enforced here, on the server, because a week that reinstalling the app can reset
 * is not a rule. These tests are the rule: first set is free and starts the clock, a second change
 * inside the week is refused with the date it becomes possible, a week later it goes through, and
 * a handle somebody else holds is never accepted.
 */

const ip = () => `2001:db8:${crypto.randomUUID().slice(0, 4)}::1`;

async function signup(name: string) {
  const email = `${name}-${crypto.randomUUID()}@example.test`;
  const res = await SELF.fetch('https://example.test/auth/signup', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'CF-Connecting-IP': ip(),
      'User-Agent': 'NChat-Android/1.0.80',
    },
    body: JSON.stringify({ email, password: 'password123', full_name: name }),
  });
  expect(res.status).toBe(201);
  const body = (await res.json()) as { user: { id: string }; access_token: string };
  return { id: body.user.id, token: body.access_token };
}

function setUsername(token: string, username: string) {
  return SELF.fetch('https://example.test/users/me', {
    method: 'PATCH',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({ username }),
  });
}

const DAY = 24 * 60 * 60 * 1000;

/**
 * Handles are globally unique and this suite runs against one database for the whole file, so every
 * test names its own: `alice` here and `alice` there are two different people, and a handle from an
 * earlier test is still taken (which is the rule working).
 */
const fresh = (name: string) => `${name}_${crypto.randomUUID().replace(/-/g, '').slice(0, 8)}`;

beforeEach(async () => {
  await applyD1Migrations(env.DB, env.TEST_MIGRATIONS);
});

describe('username: unique, and changeable once a week', () => {
  it('accepts the first choice, refuses a second one inside the week, and allows it after', async () => {
    const alice = await signup('alice');
    const firstHandle = fresh('alice');
    const secondHandle = fresh('alice');

    const first = await setUsername(alice.token, firstHandle);
    expect(first.status).toBe(200);
    const firstBody = (await first.json()) as {
      profile: { username: string; username_change_allowed_at: string };
    };
    expect(firstBody.profile.username).toBe(firstHandle);
    // The payload tells the app exactly when the pencil may come back, so no phone has to guess.
    const allowedAt = Date.parse(firstBody.profile.username_change_allowed_at);
    expect(allowedAt - Date.now()).toBeGreaterThan(6.9 * DAY);
    expect(allowedAt - Date.now()).toBeLessThan(7.1 * DAY);

    const tooSoon = await setUsername(alice.token, secondHandle);
    expect(tooSoon.status).toBe(429);
    const tooSoonBody = (await tooSoon.json()) as { error: string; next_change_at: string };
    expect(tooSoonBody.next_change_at).toBe(firstBody.profile.username_change_allowed_at);
    expect(tooSoonBody.error).toContain('7 days');

    // The handle did not move.
    const me = await SELF.fetch('https://example.test/users/me', {
      headers: { Authorization: `Bearer ${alice.token}` },
    });
    expect(((await me.json()) as { profile: { username: string } }).profile.username).toBe(firstHandle);

    // Eight days later the same request succeeds.
    await env.DB.prepare('UPDATE users SET username_last_changed = ? WHERE id = ?')
      .bind(new Date(Date.now() - 8 * DAY).toISOString(), alice.id)
      .run();
    const later = await setUsername(alice.token, secondHandle);
    expect(later.status).toBe(200);
    expect(((await later.json()) as { profile: { username: string } }).profile.username).toBe(secondHandle);
  });

  it('never accepts a handle somebody else holds', async () => {
    const alice = await signup('alice');
    const bob = await signup('bob');
    const bobsHandle = fresh('bob');
    const alicesHandle = fresh('alice');
    expect((await setUsername(bob.token, bobsHandle)).status).toBe(200);

    const taken = await setUsername(alice.token, bobsHandle);
    expect(taken.status).toBe(409);
    expect(((await taken.json()) as { error: string }).error).toBe('Username already taken');

    // And the week is not spent by a refusal.
    expect((await setUsername(alice.token, alicesHandle)).status).toBe(200);
  });

  it('does not treat saving the same handle as a change', async () => {
    const alice = await signup('alice');
    const handle = fresh('alice');
    expect((await setUsername(alice.token, handle)).status).toBe(200);
    // The Settings screen sends the whole field; pressing Save on an untouched handle is a no-op,
    // not a 429 for the next seven days.
    const same = await setUsername(alice.token, handle);
    expect(same.status).toBe(200);
    expect(((await same.json()) as { profile: { username: string } }).profile.username).toBe(handle);
  });

  it('refuses handles that do not fit the shape', async () => {
    const alice = await signup('alice');
    const handle = fresh('alice');
    expect((await setUsername(alice.token, 'ab')).status).toBe(400);
    expect((await setUsername(alice.token, 'has space')).status).toBe(400);
    expect((await setUsername(alice.token, 'no-dashes')).status).toBe(400);
    expect((await setUsername(alice.token, 'x'.repeat(21))).status).toBe(400);
    // A refused shape does not spend the week either.
    expect((await setUsername(alice.token, handle)).status).toBe(200);
  });

  it('files the first handle without a cooldown for accounts that never had one', async () => {
    const alice = await signup('alice');
    await env.DB.prepare('UPDATE users SET username = NULL, username_last_changed = NULL WHERE id = ?')
      .bind(alice.id)
      .run();
    const first = await setUsername(alice.token, fresh('alice'));
    expect(first.status).toBe(200);
    const me = await SELF.fetch('https://example.test/users/me', {
      headers: { Authorization: `Bearer ${alice.token}` },
    });
    const body = (await me.json()) as { profile: { username_change_allowed_at: string } };
    expect(body.profile.username_change_allowed_at).toBeTruthy();
  });
});
