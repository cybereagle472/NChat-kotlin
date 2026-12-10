import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { beforeEach, describe, expect, it } from 'vitest';
import { sweepStaleUploads } from '../src/lib/chunked-media';

/**
 * Chunked (resumable) media uploads — POST/PUT/GET/DELETE /media/chunked/*.
 *
 * A file travels as 1 MiB parts under `uploads/<session>/`. The server must
 * hold: a part can be retried or skipped on resume (status lists what arrived);
 * completion is refused until every part is present and the total matches the
 * declared size; the assembled object and its `media_attachments` row are
 * exactly what the single-shot `POST /media/upload` would have produced
 * (plain, `status_pending`, or sealed for an audience); sessions are private
 * to their owner; abandoned sessions are swept.
 */

beforeEach(async () => { await applyD1Migrations(env.DB, env.TEST_MIGRATIONS); });

const address = () => `2001:db8:${crypto.randomUUID().slice(0, 4)}::1`;

async function signup(name: string) {
  const response = await SELF.fetch('https://example.test/auth/signup', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'CF-Connecting-IP': address() },
    body: JSON.stringify({ email: `${name}-${crypto.randomUUID()}@example.test`, password: 'password123', full_name: name }),
  });
  expect(response.status).toBe(201);
  const body = await response.json() as { user: { id: string }; access_token: string };
  return { id: body.user.id, token: body.access_token };
}

type Account = { id: string; token: string };

async function becomeFriends(a: Account, b: Account) {
  await env.DB.prepare('INSERT INTO friendships (id, user1_id, user2_id) VALUES (?, ?, ?)')
    .bind(crypto.randomUUID(), a.id, b.id).run();
}

function json(method: string, path: string, token: string, body?: unknown) {
  return SELF.fetch(`https://example.test${path}`, {
    method,
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}`, 'CF-Connecting-IP': address() },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

function putPart(token: string, sessionId: string, part: number, bytes: Uint8Array) {
  return SELF.fetch(`https://example.test/media/chunked/${sessionId}/part/${part}`, {
    method: 'PUT',
    headers: { Authorization: `Bearer ${token}`, 'CF-Connecting-IP': address(), 'Content-Type': 'application/octet-stream' },
    body: bytes,
  });
}

const CHUNK = 1024 * 1024;

/** Deterministic bytes so assembly can be verified byte-for-byte. */
function payload(size: number): Uint8Array {
  return new Uint8Array(size).map((_, index) => (index * 7 + 3) & 0xff);
}

async function init(token: string, body: Record<string, unknown>) {
  const res = await json('POST', '/media/chunked/init', token, body);
  return res;
}

async function startUpload(account: Account, overrides: Record<string, unknown> = {}) {
  const bytes = payload(CHUNK + 12345);
  const res = await init(account.token, {
    file_name: 'clip.mp4', mime_type: 'video/mp4', file_size: bytes.length, ...overrides,
  });
  expect(res.status).toBe(201);
  const body = await res.json() as { upload_id: string; chunk_size: number };
  return { bytes, uploadId: body.upload_id, chunkSize: body.chunk_size };
}

describe('chunked media uploads', () => {
  it('round-trips a file larger than one chunk, parts accepted out of order', async () => {
    const a = await signup('a');
    const { bytes, uploadId, chunkSize } = await startUpload(a);
    expect(chunkSize).toBe(CHUNK);

    const part2 = bytes.subarray(CHUNK);
    const part1 = bytes.subarray(0, CHUNK);
    expect((await putPart(a.token, uploadId, 2, part2)).status).toBe(200);
    expect((await putPart(a.token, uploadId, 1, part1)).status).toBe(200);

    const statusRes = await json('GET', `/media/chunked/${uploadId}`, a.token);
    expect(statusRes.status).toBe(200);
    const status = await statusRes.json() as { received_parts: number[] };
    expect(status.received_parts).toEqual([1, 2]);

    const done = await json('POST', `/media/chunked/${uploadId}/complete`, a.token, {});
    expect(done.status).toBe(201);
    const media = await done.json() as { id: string; key: string; media_type: string; file_size: number };
    expect(media.media_type).toBe('video');
    expect(media.file_size).toBe(bytes.length);

    const object = await env.MEDIA.get(media.key);
    expect(object).not.toBeNull();
    const assembled = new Uint8Array(await object!.arrayBuffer());
    expect(assembled.length).toBe(bytes.length);
    expect(assembled).toEqual(bytes);

    // Session and parts are gone; the row is a normal attachment.
    expect((await json('GET', `/media/chunked/${uploadId}`, a.token)).status).toBe(404);
    expect(await env.MEDIA.get(`uploads/${uploadId}/1`)).toBeNull();
    const row = await env.DB.prepare('SELECT media_type FROM media_attachments WHERE id = ?').bind(media.id)
      .first<{ media_type: string }>();
    expect(row?.media_type).toBe('video');
  });

  it('status purpose completes as status_pending, like the single-shot upload', async () => {
    const a = await signup('a');
    const { bytes, uploadId } = await startUpload(a, { purpose: 'status' });
    await putPart(a.token, uploadId, 1, bytes.subarray(0, CHUNK));
    await putPart(a.token, uploadId, 2, bytes.subarray(CHUNK));
    const done = await json('POST', `/media/chunked/${uploadId}/complete`, a.token, {});
    expect(done.status).toBe(201);
    expect(((await done.json()) as { media_type: string }).media_type).toBe('status_pending');
  });

  it('sealed chunked upload keeps the audience: friend reads it, stranger does not', async () => {
    const a = await signup('a');
    const b = await signup('b');
    const stranger = await signup('stranger');
    await becomeFriends(a, b);

    const bytes = payload(CHUNK + 999);
    const res = await init(a.token, {
      file_name: 'sealed', mime_type: 'application/octet-stream', file_size: bytes.length,
      sealed_for_user: b.id,
    });
    expect(res.status).toBe(201);
    const { upload_id: uploadId } = await res.json() as { upload_id: string };
    await putPart(a.token, uploadId, 1, bytes.subarray(0, CHUNK));
    await putPart(a.token, uploadId, 2, bytes.subarray(CHUNK));

    const done = await json('POST', `/media/chunked/${uploadId}/complete`, a.token, {});
    expect(done.status).toBe(201);
    const media = await done.json() as { key: string; media_type: string };
    expect(media.media_type).toBe('sealed');

    const forFriend = await SELF.fetch(`https://example.test/media/file/${media.key}`, {
      headers: { Authorization: `Bearer ${b.token}`, 'CF-Connecting-IP': address() },
    });
    expect(forFriend.status).toBe(200);
    expect(new Uint8Array(await forFriend.arrayBuffer())).toEqual(bytes);

    const forStranger = await SELF.fetch(`https://example.test/media/file/${media.key}`, {
      headers: { Authorization: `Bearer ${stranger.token}`, 'CF-Connecting-IP': address() },
    });
    expect(forStranger.status).toBe(404);
  });

  it('init validation mirrors the single-shot upload', async () => {
    const a = await signup('a');
    const b = await signup('b');

    expect((await init(a.token, { file_name: 'x', mime_type: 'image/png', file_size: 0 })).status).toBe(400);
    expect((await init(a.token, { file_name: 'x', mime_type: 'image/png', file_size: 50 * 1024 * 1024 })).status).toBe(413);
    expect((await init(a.token, { file_name: 'x', mime_type: 'image/png', file_size: 10, purpose: 'bogus' })).status).toBe(400);
    // Sealed for yourself, or for somebody you may not write to, is refused at init.
    expect((await init(a.token, { file_name: 'x', mime_type: 'application/octet-stream', file_size: 10, sealed_for_user: a.id })).status).toBe(400);
    expect((await init(a.token, { file_name: 'x', mime_type: 'application/octet-stream', file_size: 10, sealed_for_user: b.id })).status).toBe(403);
  });

  it('completion refuses missing parts and size mismatches, and sessions are owner-only', async () => {
    const a = await signup('a');
    const b = await signup('b');
    const { bytes, uploadId } = await startUpload(a);

    // Only part 1 so far: completion must say what is missing, not assemble short.
    await putPart(a.token, uploadId, 1, bytes.subarray(0, CHUNK));
    const early = await json('POST', `/media/chunked/${uploadId}/complete`, a.token, {});
    expect(early.status).toBe(400);
    const earlyBody = await early.json() as { received_parts?: number[] };
    expect(earlyBody.received_parts).toEqual([1]);

    // Another account cannot see, add to, complete or abort this session.
    expect((await json('GET', `/media/chunked/${uploadId}`, b.token)).status).toBe(404);
    expect((await putPart(b.token, uploadId, 2, bytes.subarray(CHUNK))).status).toBe(404);
    expect((await json('POST', `/media/chunked/${uploadId}/complete`, b.token, {})).status).toBe(404);
    expect((await json('DELETE', `/media/chunked/${uploadId}`, b.token)).status).toBe(404);

    // A part larger than the chunk size is refused at upload time.
    expect((await putPart(a.token, uploadId, 2, payload(CHUNK + 1))).status).toBe(400);

    // The right part, but the wrong total (declared size disagrees): refused.
    await putPart(a.token, uploadId, 2, payload(100));
    expect((await json('POST', `/media/chunked/${uploadId}/complete`, a.token, {})).status).toBe(400);
  });

  it('abort removes the session and its parts', async () => {
    const a = await signup('a');
    const { bytes, uploadId } = await startUpload(a);
    await putPart(a.token, uploadId, 1, bytes.subarray(0, CHUNK));

    expect((await json('DELETE', `/media/chunked/${uploadId}`, a.token)).status).toBe(200);
    expect((await json('GET', `/media/chunked/${uploadId}`, a.token)).status).toBe(404);
    expect(await env.MEDIA.get(`uploads/${uploadId}/1`)).toBeNull();
  });

  it('sweep removes abandoned sessions and leaves fresh ones alone', async () => {
    const a = await signup('a');
    const stale = await startUpload(a);
    const fresh = await startUpload(a);
    await putPart(a.token, stale.uploadId, 1, payload(10));
    await env.DB.prepare("UPDATE media_uploads SET updated_at = datetime('now', '-25 hours') WHERE id = ?")
      .bind(stale.uploadId).run();

    const swept = await sweepStaleUploads(env);
    expect(swept).toBeGreaterThanOrEqual(1);
    expect((await json('GET', `/media/chunked/${stale.uploadId}`, a.token)).status).toBe(404);
    expect(await env.MEDIA.get(`uploads/${stale.uploadId}/1`)).toBeNull();
    expect((await json('GET', `/media/chunked/${fresh.uploadId}`, a.token)).status).toBe(200);
  });

  it('the single-shot upload still works exactly as before', async () => {
    const a = await signup('a');
    const bytes = payload(5000);
    const form = new FormData();
    form.set('file', new File([bytes], 'photo.png', { type: 'image/png' }));
    const res = await SELF.fetch('https://example.test/media/upload', {
      method: 'POST',
      headers: { Authorization: `Bearer ${a.token}`, 'CF-Connecting-IP': address() },
      body: form,
    });
    expect(res.status).toBe(201);
    const media = await res.json() as { key: string; media_type: string };
    expect(media.media_type).toBe('image');
    const object = await env.MEDIA.get(media.key);
    expect(new Uint8Array(await object!.arrayBuffer())).toEqual(bytes);
  });
});
