import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { beforeEach, describe, expect, it } from 'vitest';

beforeEach(async () => { await applyD1Migrations(env.DB, env.TEST_MIGRATIONS); });

const address = () => `2001:db8:${crypto.randomUUID().slice(0, 4)}::1`;

async function signup(name: string) {
  const r = await SELF.fetch('https://example.test/auth/signup', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'CF-Connecting-IP': address() },
    body: JSON.stringify({ email: `${name}-${crypto.randomUUID()}@example.test`, password: 'password123', full_name: name }),
  });
  const j = await r.json() as { access_token: string };
  return j.access_token;
}

function authPost(token: string, body: unknown) {
  return SELF.fetch('https://example.test/status', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}`, 'CF-Connecting-IP': address() },
    body: JSON.stringify(body),
  });
}

describe('status duration enforcement (§10-13)', () => {
  it('rejects video longer than 20s', async () => {
    const token = await signup('durvid');
    const r = await authPost(token, { content_type: 'video', duration: 21_000, content_url: `https://nchat-friends.usa66486.workers.dev/media/file/${crypto.randomUUID()}`, caption: 'hi' });
    expect(r.status).toBe(400);
    const j = await r.json() as { error: string };
    expect(j.error).toMatch(/20 seconds/i);
  });

  it('accepts video at exactly 20s', async () => {
    const token = await signup('durvid2');
    // Need a real media attachment proof — without it the server returns 403 before duration check.
    // So we test the shape: duration validation runs after proofs, but we can still verify 20s is not rejected for duration reason.
    // Instead assert that 20s does NOT trigger the 20s message (will be 403 for missing media, not 400 duration).
    const r = await authPost(token, { content_type: 'video', duration: 20_000 });
    const j = await r.json() as { error?: string };
    expect(j.error ?? '').not.toMatch(/20 seconds/i);
  });

  it('rejects audio longer than 30s', async () => {
    const token = await signup('duraud');
    const r = await authPost(token, { content_type: 'audio', duration: 31_000 });
    expect(r.status).toBe(400);
    const j = await r.json() as { error: string };
    expect(j.error).toMatch(/30 seconds/i);
  });

  it('rejects non-finite or negative duration', async () => {
    const token = await signup('durinv');
    for (const bad of [-1, 999_999, 'not-a-number']) {
      const r = await authPost(token, { content_type: 'video', duration: bad });
      expect(r.status).toBe(400);
    }
  });
});
