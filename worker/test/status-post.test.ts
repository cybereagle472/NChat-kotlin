import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { runExpiredStatusCleanup } from '../src/lib/media-cleanup';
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

  it('keeps the ciphertext but never stores or returns the status key fragment', async () => {
    const author = await signup('e2eemine');
    const viewer = await signup('e2eviewer');
    await makeFriends(author.id, viewer.id);
    const clientId = `cid-${crypto.randomUUID().slice(0, 8)}`;
    const fragment = 'A'.repeat(32);
    const created = await authPost(author.token, '/status', {
      content_type: 'text', e2ee_payload: 'ciphertext-blob', e2ee_key_id: fragment, client_id: clientId,
    });
    expect(created.status).toBe(201);
    const createdBody = await created.json() as { status: Record<string, unknown> };
    expect(createdBody.status.e2ee_payload).toBe('ciphertext-blob');
    expect('e2ee_key_id' in createdBody.status).toBe(false);
    expect(JSON.stringify(createdBody)).not.toContain(fragment);

    const createdId = String(createdBody.status.id);
    const stored = await env.DB.prepare('SELECT e2ee_key_id FROM statuses WHERE id = ?')
      .bind(createdId).first<{ e2ee_key_id: string | null }>();
    expect(stored?.e2ee_key_id).toBeNull();

    // Simulate a pre-fix row: legacy responses and idempotent replays must also
    // remove the fragment, even though older versions stored it in D1.
    await env.DB.prepare('UPDATE statuses SET e2ee_key_id = ? WHERE id = ?').bind(fragment, createdId).run();
    const replay = await authPost(author.token, '/status', {
      content_type: 'text', e2ee_payload: 'ciphertext-blob', e2ee_key_id: fragment, client_id: clientId,
    });
    expect(replay.status).toBe(200);
    const replayBody = await replay.json() as { status: Record<string, unknown> };
    expect('e2ee_key_id' in replayBody.status).toBe(false);
    expect(JSON.stringify(replayBody)).not.toContain(fragment);

    // The author can still decrypt the payload; no key-derived field is returned.
    const mine = await SELF.fetch('https://example.test/status/mine', {
      headers: { Authorization: `Bearer ${author.token}`, 'CF-Connecting-IP': ip() },
    });
    const mineBody = await mine.json() as { statuses: Array<Record<string, unknown>> };
    expect(mineBody.statuses).toHaveLength(1);
    expect(mineBody.statuses[0].e2ee_payload).toBe('ciphertext-blob');
    expect('e2ee_key_id' in mineBody.statuses[0]).toBe(false);

    const feed = await SELF.fetch('https://example.test/status/feed', {
      headers: { Authorization: `Bearer ${viewer.token}`, 'CF-Connecting-IP': ip() },
    });
    const feedBody = await feed.json() as { statuses: Array<Record<string, unknown>> };
    expect(feedBody.statuses).toHaveLength(1);
    expect('e2ee_key_id' in feedBody.statuses[0]).toBe(false);
    expect(JSON.stringify(feedBody)).not.toContain(fragment);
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

  it('a non-owner delete cannot clear a custom audience or its view history', async () => {
    for (const privacy of ['only_share_with', 'contacts_except'] as const) {
      const owner = await signup(`del-owner-${privacy}`);
      const viewer = await signup(`del-viewer-${privacy}`);
      const selected = privacy === 'only_share_with' ? viewer : await signup(`del-selected-${privacy}`);
      const attacker = await signup(`del-attacker-${privacy}`);
      await makeFriends(owner.id, viewer.id);
      if (selected.id !== viewer.id) await makeFriends(owner.id, selected.id);

      const created = await authPost(owner.token, '/status', {
        content_type: 'text',
        text_content: 'keep my audience and views',
        privacy,
        audience_ids: [selected.id],
      });
      expect(created.status).toBe(201);
      const { status } = await created.json() as { status: { id: string } };
      const statusId = status.id;

      const viewed = await authPost(viewer.token, `/status/${statusId}/view`, {});
      expect(viewed.status).toBe(200);

      const deletion = await SELF.fetch(`https://example.test/status/${statusId}`, {
        method: 'DELETE',
        headers: { Authorization: `Bearer ${attacker.token}`, 'CF-Connecting-IP': ip() },
      });
      expect(deletion.status).toBe(200);
      await expect(deletion.json()).resolves.toMatchObject({ success: true, media_cleanup_pending: false });

      expect(await env.DB.prepare('SELECT 1 FROM statuses WHERE id = ?').bind(statusId).first()).not.toBeNull();
      expect(await env.DB.prepare('SELECT COUNT(*) AS n FROM status_audience WHERE status_id = ?').bind(statusId)
        .first<{ n: number }>()).toMatchObject({ n: 1 });
      expect(await env.DB.prepare('SELECT COUNT(*) AS n FROM status_views WHERE status_id = ?').bind(statusId)
        .first<{ n: number }>()).toMatchObject({ n: 1 });
      expect(await statusVisibleTo(env, owner.id, viewer.id, privacy, statusId)).toBe(true);
      if (privacy === 'contacts_except') {
        expect(await statusVisibleTo(env, owner.id, selected.id, privacy, statusId)).toBe(false);
      }
    }
  });

  it('reports pending media cleanup after the status delete commits, then the sweep retries it', async () => {
    const owner = await signup('delmedia');
    const mediaKey = `status-cleanup/${crypto.randomUUID()}.jpg`;
    await env.MEDIA.put(mediaKey, 'private status bytes');
    await env.DB.prepare(
      `INSERT INTO media_attachments (id, uploader_id, file_path, file_name, file_size, mime_type, media_type)
       VALUES (?, ?, ?, 'status.jpg', 20, 'image/jpeg', 'image')`
    ).bind(crypto.randomUUID(), owner.id, mediaKey).run();

    const created = await authPost(owner.token, '/status', {
      content_type: 'image', content_url: `https://example.test/media/file/${mediaKey}`,
    });
    expect(created.status).toBe(201);
    const { status } = await created.json() as { status: { id: string } };

    const failedDelete = vi.spyOn(env.MEDIA, 'delete').mockRejectedValueOnce(new Error('temporary R2 outage'));
    let deletion: Response;
    try {
      deletion = await SELF.fetch(`https://example.test/status/${status.id}`, {
        method: 'DELETE',
        headers: { Authorization: `Bearer ${owner.token}`, 'CF-Connecting-IP': ip() },
      });
    } finally {
      failedDelete.mockRestore();
    }

    expect(deletion!.status).toBe(200);
    await expect(deletion!.json()).resolves.toMatchObject({ success: true, media_cleanup_pending: true });
    await expect(env.DB.prepare('SELECT 1 FROM statuses WHERE id = ?').bind(status.id).first()).resolves.toBeNull();
    await expect(env.DB.prepare('SELECT media_type FROM media_attachments WHERE file_path = ?').bind(mediaKey)
      .first<{ media_type: string }>()).resolves.toMatchObject({ media_type: 'status' });
    expect(await env.MEDIA.head(mediaKey)).not.toBeNull();

    await runExpiredStatusCleanup(env);
    expect(await env.MEDIA.head(mediaKey)).toBeNull();
    await expect(env.DB.prepare('SELECT 1 FROM media_attachments WHERE file_path = ?').bind(mediaKey).first()).resolves.toBeNull();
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
