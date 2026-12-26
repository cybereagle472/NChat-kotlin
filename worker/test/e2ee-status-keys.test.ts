import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { beforeEach, describe, expect, it } from 'vitest';

beforeEach(async () => { await applyD1Migrations(env.DB, env.TEST_MIGRATIONS); });

const ip = () => `2001:db8:${crypto.randomUUID().slice(0, 4)}::1`;

async function signup(name: string) {
  const response = await SELF.fetch('https://example.test/auth/signup', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'CF-Connecting-IP': ip() },
    body: JSON.stringify({
      email: `${name}-${crypto.randomUUID()}@example.test`,
      password: 'password123',
      full_name: name,
    }),
  });
  expect(response.status).toBe(201);
  const body = await response.json() as { user: { id: string }; access_token: string };
  return { id: body.user.id, token: body.access_token };
}

type Account = Awaited<ReturnType<typeof signup>>;

async function makeFriends(a: Account, b: Account) {
  await env.DB.prepare('INSERT INTO friendships (id, user1_id, user2_id) VALUES (?, ?, ?)')
    .bind(crypto.randomUUID(), a.id, b.id).run();
}

function b64(bytes: Uint8Array): string {
  return btoa(String.fromCharCode(...bytes));
}

async function registerIdentity(userId: string, fill: number) {
  // The route under test compares the registered public-key bytes exactly; the
  // envelope validator checks the SPKI size/encoding. Cryptographic signing is
  // covered by the dedicated /keys/register tests.
  const identity = b64(new Uint8Array(91).fill(fill));
  await env.DB.prepare(
    `INSERT INTO user_crypto_keys (user_id, identity_public_key, signed_prekey_public, signed_prekey_signature)
     VALUES (?, ?, ?, ?)`
  ).bind(userId, identity, identity, b64(new Uint8Array(64).fill(fill))).run();
  return identity;
}

function request(method: string, path: string, token: string, body?: unknown) {
  return SELF.fetch(`https://example.test${path}`, {
    method,
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}`, 'CF-Connecting-IP': ip() },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

const envelope = JSON.stringify({ v: 1, ct: 'opaque-ciphertext' });

describe('status key-envelope visibility', () => {
  it('distributes and serves keys only while the current custom audience can see the status', async () => {
    const [owner, bob, carol] = await Promise.all([signup('owner'), signup('bob'), signup('carol')]);
    await Promise.all([makeFriends(owner, bob), makeFriends(owner, carol)]);
    const bobIdentity = await registerIdentity(bob.id, 3);
    const carolIdentity = await registerIdentity(carol.id, 4);

    const created = await request('POST', '/status', owner.token, {
      content_type: 'text',
      e2ee_payload: 'opaque-status-payload',
      privacy: 'only_share_with',
      audience_ids: [bob.id],
    });
    expect(created.status).toBe(201);
    const statusId = String(((await created.json()) as { status: { id: string } }).status.id);

    const distributed = await request('POST', '/e2ee/status-keys', owner.token, {
      status_id: statusId,
      keys: [
        { recipient_id: bob.id, recipient_identity_key: bobIdentity, envelope },
        { recipient_id: carol.id, recipient_identity_key: carolIdentity, envelope },
      ],
    });
    expect(distributed.status).toBe(200);
    expect((await distributed.json() as { skipped: number }).skipped).toBe(1);
    const recipients = await env.DB.prepare(
      'SELECT recipient_id FROM status_key_envelopes WHERE status_id = ? ORDER BY recipient_id'
    ).bind(statusId).all<{ recipient_id: string }>();
    expect((recipients.results ?? []).map((row) => row.recipient_id)).toEqual([bob.id]);

    expect((await request('GET', `/e2ee/status-keys/${statusId}`, bob.token)).status).toBe(200);
    expect((await request('GET', `/e2ee/status-keys/${statusId}`, carol.token)).status).toBe(404);

    // Removing Bob and adding Carol changes who may receive a key on a later
    // fetch. An envelope already stored for Bob must not bypass current privacy.
    await env.DB.prepare('DELETE FROM status_audience WHERE status_id = ? AND user_id = ?').bind(statusId, bob.id).run();
    await env.DB.prepare('INSERT INTO status_audience (status_id, user_id) VALUES (?, ?)').bind(statusId, carol.id).run();
    expect((await request('GET', `/e2ee/status-keys/${statusId}`, bob.token)).status).toBe(404);
    const bobBatch = await request('POST', '/e2ee/status-keys/fetch', bob.token, { status_ids: [statusId] });
    expect((await bobBatch.json() as { keys: unknown[] }).keys).toHaveLength(0);

    const carolDistribution = await request('POST', '/e2ee/status-keys', owner.token, {
      status_id: statusId,
      keys: [{ recipient_id: carol.id, recipient_identity_key: carolIdentity, envelope }],
    });
    expect(carolDistribution.status).toBe(200);
    const carolBatch = await request('POST', '/e2ee/status-keys/fetch', carol.token, { status_ids: [statusId] });
    const keys = await carolBatch.json() as { keys: Array<{ status_id: string; envelope: string }> };
    expect(keys.keys).toEqual([{ status_id: statusId, envelope }]);

    await env.DB.prepare("UPDATE statuses SET expires_at = datetime('now', '-1 second') WHERE id = ?").bind(statusId).run();
    expect((await request('GET', `/e2ee/status-keys/${statusId}`, carol.token)).status).toBe(404);
    const expiredBatch = await request('POST', '/e2ee/status-keys/fetch', carol.token, { status_ids: [statusId] });
    expect((await expiredBatch.json() as { keys: unknown[] }).keys).toHaveLength(0);
  }, 30000);

  it('reports identity_changed only for visible recipients whose registered key rotated', async () => {
    const [owner, bob, carol] = await Promise.all([signup('owner'), signup('bob'), signup('carol')]);
    await Promise.all([makeFriends(owner, bob), makeFriends(owner, carol)]);
    const oldBobIdentity = b64(new Uint8Array(91).fill(8));
    await registerIdentity(bob.id, 9);
    const oldCarolIdentity = b64(new Uint8Array(91).fill(10));
    await registerIdentity(carol.id, 11);

    const created = await request('POST', '/status', owner.token, {
      content_type: 'text',
      e2ee_payload: 'opaque-status-payload',
      privacy: 'only_share_with',
      audience_ids: [bob.id],
    });
    expect(created.status).toBe(201);
    const statusId = String(((await created.json()) as { status: { id: string } }).status.id);

    const distributed = await request('POST', '/e2ee/status-keys', owner.token, {
      status_id: statusId,
      keys: [
        { recipient_id: bob.id, recipient_identity_key: oldBobIdentity, envelope },
        { recipient_id: carol.id, recipient_identity_key: oldCarolIdentity, envelope },
      ],
    });
    expect(distributed.status).toBe(200);
    const body = await distributed.json() as { success: boolean; skipped: number; identity_changed: string[] };
    expect(body.success).toBe(true);
    expect(body.skipped).toBe(2);
    // Carol is not in the status audience, so only Bob is surfaced for re-seal.
    expect(body.identity_changed).toEqual([bob.id]);
  }, 30000);
});
