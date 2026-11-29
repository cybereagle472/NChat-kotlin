import { applyD1Migrations, env } from 'cloudflare:test';
import { beforeEach, describe, expect, it } from 'vitest';
import app from '../src/index';
import { runMediaCleanup } from '../src/lib/media-cleanup';
import type { Env } from '../src/types';

const SECRET = 'super-secret-release-token-2026-nchat';
const SIGNER = '429c0bb9664496faaa275638852d4e6b366bfb203c4e5c6d6b60101106e67912';
const BASE_URL = 'https://example.test';

function makeEnv(secret: string | null = SECRET): Env {
  return {
    ...env,
    PUBLIC_API_URL: BASE_URL,
    RELEASE_UPLOAD_SECRET: secret ?? undefined,
  };
}

function makeFakeApk(tag: string, size = 120_000): Uint8Array {
  const bytes = new Uint8Array(size);
  // Standard ZIP / APK local file header signature: PK\x03\x04
  bytes[0] = 0x50;
  bytes[1] = 0x4b;
  bytes[2] = 0x03;
  bytes[3] = 0x04;
  const encoded = new TextEncoder().encode(tag);
  bytes.set(encoded, 4);
  return bytes;
}

async function clearMediaBucket() {
  let cursor: string | undefined;
  do {
    const page = await env.MEDIA.list(cursor ? { cursor } : {});
    if (page.objects.length > 0) await env.MEDIA.delete(page.objects.map((o) => o.key));
    cursor = page.truncated ? page.cursor : undefined;
  } while (cursor);
}

beforeEach(async () => {
  await applyD1Migrations(env.DB, env.TEST_MIGRATIONS);
  await clearMediaBucket();
});

describe('self-hosted app updates on Cloudflare Worker + R2', () => {
  it('fails closed when RELEASE_UPLOAD_SECRET is unset or too short and rejects unauthorized publishes', async () => {
    const apk = makeFakeApk('v87');

    // Missing secret -> 503
    const unconfigured = await app.fetch(
      new Request(`${BASE_URL}/updates/release/apk/87`, {
        method: 'PUT',
        headers: { Authorization: `Bearer ${SECRET}` },
        body: apk,
      }),
      makeEnv(null)
    );
    expect(unconfigured.status).toBe(503);

    // Too-short secret -> 503
    const weakSecret = await app.fetch(
      new Request(`${BASE_URL}/updates/release/apk/87`, {
        method: 'PUT',
        headers: { Authorization: 'Bearer short' },
        body: apk,
      }),
      makeEnv('short')
    );
    expect(weakSecret.status).toBe(503);

    // Wrong token -> 401
    const wrongToken = await app.fetch(
      new Request(`${BASE_URL}/updates/release/apk/87`, {
        method: 'PUT',
        headers: { Authorization: 'Bearer wrong-token-value-123456' },
        body: apk,
      }),
      makeEnv()
    );
    expect(wrongToken.status).toBe(401);

    // Missing token -> 401
    const noToken = await app.fetch(
      new Request(`${BASE_URL}/updates/release/manifest`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({}),
      }),
      makeEnv()
    );
    expect(noToken.status).toBe(401);
  });

  it('validates APK format/size and requires APK upload before manifest publish', async () => {
    const testEnv = makeEnv();

    // Non-ZIP payload rejected -> 400
    const badMagic = await app.fetch(
      new Request(`${BASE_URL}/updates/release/apk/87`, {
        method: 'PUT',
        headers: { Authorization: `Bearer ${SECRET}` },
        body: new Uint8Array(120_000),
      }),
      testEnv
    );
    expect(badMagic.status).toBe(400);

    // Too-small APK rejected -> 400
    const tiny = makeFakeApk('tiny', 1024);
    const tooSmall = await app.fetch(
      new Request(`${BASE_URL}/updates/release/apk/87`, {
        method: 'PUT',
        headers: { Authorization: `Bearer ${SECRET}` },
        body: tiny,
      }),
      testEnv
    );
    expect(tooSmall.status).toBe(400);

    // Publishing manifest before uploading APK -> 409 Conflict
    const missingApk = await app.fetch(
      new Request(`${BASE_URL}/updates/release/manifest`, {
        method: 'PUT',
        headers: {
          Authorization: `Bearer ${SECRET}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          versionCode: 87,
          versionName: '1.0.79',
          releaseTag: 'nchat-v1.0.79',
          signingCertSha256: SIGNER,
          releaseNotes: 'Test notes',
        }),
      }),
      testEnv
    );
    expect(missingApk.status).toBe(409);

    // No manifest published yet -> 404
    const noRelease = await app.fetch(new Request(`${BASE_URL}/updates/version.json`), testEnv);
    expect(noRelease.status).toBe(404);
  });

  it('publishes an APK + manifest, serves version.json, HEAD/GET/Range APK downloads, XSS-safe download page, and keeps ONLY 1 latest APK', async () => {
    const testEnv = makeEnv();
    const apk87 = makeFakeApk('apk-v87', 120_000);

    // 1. Upload v87 APK
    const up87 = await app.fetch(
      new Request(`${BASE_URL}/updates/release/apk/87`, {
        method: 'PUT',
        headers: { Authorization: `Bearer ${SECRET}` },
        body: apk87,
      }),
      testEnv
    );
    expect(up87.status).toBe(201);

    // 2. Publish v87 manifest (with HTML chars in release notes to verify XSS escaping)
    const pub87 = await app.fetch(
      new Request(`${BASE_URL}/updates/release/manifest`, {
        method: 'PUT',
        headers: {
          Authorization: `Bearer ${SECRET}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          versionCode: 87,
          versionName: '1.0.79',
          releaseTag: 'nchat-v1.0.79',
          signingCertSha256: SIGNER.toUpperCase(),
          releaseNotes: 'Fix <script>alert(1)</script> & bugs',
        }),
      }),
      testEnv
    );
    expect(pub87.status).toBe(200);
    const pub87Json = await pub87.json<{ ok: boolean; apkUrl: string; prunedApks: number }>();
    expect(pub87Json.ok).toBe(true);
    expect(pub87Json.apkUrl).toBe(`${BASE_URL}/updates/apk/87`);
    expect(pub87Json.prunedApks).toBe(0);

    // 3. GET /updates/version.json
    const manifestRes = await app.fetch(new Request(`${BASE_URL}/updates/version.json`), testEnv);
    expect(manifestRes.status).toBe(200);
    expect(manifestRes.headers.get('cache-control')).toContain('no-store');
    const manifest = await manifestRes.json<{
      versionCode: number;
      versionName: string;
      releaseTag: string;
      apkUrl: string;
      apkUrls: string[];
      signingCertSha256: string;
      releaseNotes: string;
    }>();
    expect(manifest.versionCode).toBe(87);
    expect(manifest.versionName).toBe('1.0.79');
    expect(manifest.apkUrl).toBe(`${BASE_URL}/updates/apk/87`);
    expect(manifest.signingCertSha256).toBe(SIGNER);

    // 4. HEAD + GET + Range 206 on /updates/apk/87 and /updates/apk/latest
    const headRes = await app.fetch(new Request(`${BASE_URL}/updates/apk/87`, { method: 'HEAD' }), testEnv);
    expect(headRes.status).toBe(200);
    expect(headRes.headers.get('content-length')).toBe('120000');
    expect(headRes.headers.get('accept-ranges')).toBe('bytes');
    expect(headRes.headers.get('content-type')).toBe('application/vnd.android.package-archive');

    const fullRes = await app.fetch(new Request(`${BASE_URL}/updates/apk/latest`), testEnv);
    expect(fullRes.status).toBe(200);
    expect(fullRes.headers.get('content-length')).toBe('120000');
    const downloaded = new Uint8Array(await fullRes.arrayBuffer());
    expect(downloaded.byteLength).toBe(120_000);
    expect(downloaded[0]).toBe(0x50);
    expect(downloaded[1]).toBe(0x4b);

    const rangeRes = await app.fetch(
      new Request(`${BASE_URL}/updates/apk/87`, { headers: { Range: 'bytes=0-99' } }),
      testEnv
    );
    expect(rangeRes.status).toBe(206);
    expect(rangeRes.headers.get('content-range')).toBe('bytes 0-99/120000');
    expect((await rangeRes.arrayBuffer()).byteLength).toBe(100);

    // 5. GET /updates/download renders XSS-escaped HTML download page with strict CSP
    const pageRes = await app.fetch(new Request(`${BASE_URL}/updates/download`), testEnv);
    expect(pageRes.status).toBe(200);
    expect(pageRes.headers.get('content-security-policy')).toContain("default-src 'none'");
    const html = await pageRes.text();
    expect(html).toContain('NChat 1.0.79');
    expect(html).toContain('/updates/apk/87');
    expect(html).not.toContain('<script>alert(1)</script>');
    expect(html).toContain('&lt;script&gt;alert(1)&lt;/script&gt;');

    // 6. Publish v88 -> MUST automatically delete v87 APK so ONLY 1 latest APK remains!
    const apk88 = makeFakeApk('apk-v88', 125_000);
    const up88 = await app.fetch(
      new Request(`${BASE_URL}/updates/release/apk/88`, {
        method: 'PUT',
        headers: { Authorization: `Bearer ${SECRET}` },
        body: apk88,
      }),
      testEnv
    );
    expect(up88.status).toBe(201);

    const pub88 = await app.fetch(
      new Request(`${BASE_URL}/updates/release/manifest`, {
        method: 'PUT',
        headers: {
          Authorization: `Bearer ${SECRET}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          versionCode: 88,
          versionName: '1.0.80',
          releaseTag: 'nchat-v1.0.80',
          signingCertSha256: SIGNER,
          releaseNotes: 'Next release',
        }),
      }),
      testEnv
    );
    expect(pub88.status).toBe(200);
    const pub88Json = await pub88.json<{ ok: boolean; prunedApks: number }>();
    expect(pub88Json.prunedApks).toBe(1);

    // Only latest.json and nchat-88.apk remain in R2 — nchat-87.apk is gone!
    const listed = await env.MEDIA.list({ prefix: 'app-releases/' });
    expect(listed.objects.map((o) => o.key).sort()).toEqual([
      'app-releases/latest.json',
      'app-releases/nchat-88.apk',
    ]);
    expect((await app.fetch(new Request(`${BASE_URL}/updates/apk/87`), testEnv)).status).toBe(404);
    expect((await app.fetch(new Request(`${BASE_URL}/updates/apk/88`), testEnv)).status).toBe(200);

    // 7. Chat media endpoint MUST NOT serve app-releases/* blobs (isolation check)
    const unauthMedia = await app.fetch(
      new Request(`${BASE_URL}/media/file/app-releases/nchat-88.apk`),
      testEnv
    );
    expect(unauthMedia.status).toBe(401);

    // 8. Daily R2 cleanup MUST NEVER delete app-releases/* even 40 days in the future!
    const futureNow = new Date(Date.now() + 40 * 86_400_000);
    const cleanup = await runMediaCleanup(testEnv, futureNow);
    expect(cleanup.ok).toBe(true);
    if (!cleanup.ok) throw new Error(cleanup.error);
    expect(cleanup.r2GhostsDeleted).toBe(0);
    expect(await env.MEDIA.head('app-releases/latest.json')).not.toBeNull();
    expect(await env.MEDIA.head('app-releases/nchat-88.apk')).not.toBeNull();
  });
});
