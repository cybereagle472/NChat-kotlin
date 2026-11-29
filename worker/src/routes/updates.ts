import { Hono } from 'hono';
import type { Context } from 'hono';
import type { Env, Variables } from '../types';
import { clientAddressBucket, consumeLimit } from '../lib/rate-limit';

/**
 * Self-hosted Android APK update delivery backed by Cloudflare R2 ($0 egress).
 *
 * Keeps NChat's in-app updater working independently of GitHub so the source
 * repository can be switched to Private without breaking installed apps.
 *
 * Storage layout inside the existing `MEDIA` R2 bucket (never overlaps with
 * `<userId>/<uuid>` user media and skipped by daily media-cleanup.ts):
 *   - `app-releases/latest.json`         — canonical update manifest (~2 KB)
 *   - `app-releases/nchat-<version>.apk` — ONLY the 1 latest signed APK (~24 MB)
 */
export const APP_RELEASE_PREFIX = 'app-releases/';
const MANIFEST_KEY = `${APP_RELEASE_PREFIX}latest.json`;
const APK_MIME = 'application/vnd.android.package-archive';
const MIN_SECRET_LENGTH = 16;
const MIN_APK_BYTES = 100_000;
const MAX_APK_BYTES = 64 * 1024 * 1024;
const VERSION_CODE_RE = /^[1-9]\d{0,8}$/;
const SAFE_LABEL_RE = /^[0-9A-Za-z._+-]{1,64}$/;
const SIGNER_RE = /^[0-9a-f]{64}$/;

interface StoredReleaseManifest {
  versionCode: number;
  versionName: string;
  releaseTag: string;
  apkUrl: string;
  apkUrls: string[];
  signingCertSha256: string;
  releaseNotes: string;
  apkSize: number;
  publishedAt: string;
}

const updates = new Hono<{ Bindings: Env; Variables: Variables }>();

function apkKeyFor(versionCode: number): string {
  return `${APP_RELEASE_PREFIX}nchat-${versionCode}.apk`;
}

function escapeHtml(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

/** Constant-time secret equality via SHA-256 digests (also hides secret length). */
async function secretMatches(provided: string, expected: string): Promise<boolean> {
  const enc = new TextEncoder();
  const [a, b] = await Promise.all([
    crypto.subtle.digest('SHA-256', enc.encode(provided)),
    crypto.subtle.digest('SHA-256', enc.encode(expected)),
  ]);
  const bytesA = new Uint8Array(a);
  const bytesB = new Uint8Array(b);
  let diff = 0;
  for (let i = 0; i < bytesA.length; i++) diff |= bytesA[i] ^ bytesB[i];
  return diff === 0;
}

/** Authorize CI release publish endpoints (fail closed when secret is missing/short). */
async function requireReleaseAuth(
  c: Context<{ Bindings: Env; Variables: Variables }>
): Promise<Response | null> {
  const expected = c.env.RELEASE_UPLOAD_SECRET?.trim() ?? '';
  if (expected.length < MIN_SECRET_LENGTH) {
    return c.json({ error: 'Release publishing is not configured' }, 503);
  }
  const ipBucket = clientAddressBucket(c.req.header('cf-connecting-ip'));
  if (ipBucket) {
    const allowed = await consumeLimit(c.env, 'release-publish', ipBucket, 20, 15 * 60_000);
    if (!allowed) return c.json({ error: 'Too many requests' }, 429);
  }
  const authHeader = c.req.header('authorization') ?? '';
  if (!authHeader.startsWith('Bearer ')) {
    return c.json({ error: 'Unauthorized' }, 401);
  }
  const token = authHeader.slice('Bearer '.length).trim();
  if (!token || !(await secretMatches(token, expected))) {
    return c.json({ error: 'Unauthorized' }, 401);
  }
  return null;
}

async function readManifest(env: Env): Promise<StoredReleaseManifest | null> {
  const obj = await env.MEDIA.get(MANIFEST_KEY);
  if (!obj) return null;
  try {
    return JSON.parse(await obj.text()) as StoredReleaseManifest;
  } catch {
    return null;
  }
}

function isValidHttpsUrl(raw: unknown): raw is string {
  if (typeof raw !== 'string' || raw.length === 0 || raw.length > 512) return false;
  try {
    const u = new URL(raw);
    return u.protocol === 'https:' && Boolean(u.host) && !u.username && !u.password;
  } catch {
    return false;
  }
}

/** Delete every APK under app-releases/ except the single newly published one. */
async function pruneOldReleaseApks(bucket: R2Bucket, keepApkKey: string): Promise<number> {
  const staleKeys: string[] = [];
  let cursor: string | undefined;
  do {
    const page = await bucket.list(
      cursor ? { prefix: APP_RELEASE_PREFIX, cursor } : { prefix: APP_RELEASE_PREFIX }
    );
    for (const obj of page.objects) {
      if (obj.key !== MANIFEST_KEY && obj.key !== keepApkKey) {
        staleKeys.push(obj.key);
      }
    }
    cursor = page.truncated ? page.cursor : undefined;
  } while (cursor);

  for (let i = 0; i < staleKeys.length; i += 100) {
    const chunk = staleKeys.slice(i, i + 100);
    if (chunk.length > 0) await bucket.delete(chunk);
  }
  return staleKeys.length;
}

// ── Public endpoints (no user login required) ───────────────────────────────

updates.get('/version.json', async (c) => {
  const manifest = await readManifest(c.env);
  if (!manifest) return c.json({ error: 'No release published yet' }, 404);

  const apiBase = c.env.PUBLIC_API_URL.replace(/\/+$/, '');
  const body = {
    versionCode: manifest.versionCode,
    versionName: manifest.versionName,
    releaseTag: manifest.releaseTag,
    apkUrl: `${apiBase}/updates/apk/${manifest.versionCode}`,
    apkUrls: Array.isArray(manifest.apkUrls) ? manifest.apkUrls : [],
    signingCertSha256: manifest.signingCertSha256,
    releaseNotes: manifest.releaseNotes,
  };
  return new Response(JSON.stringify(body), {
    status: 200,
    headers: {
      'content-type': 'application/json; charset=utf-8',
      'cache-control': 'no-cache, no-store',
      'x-content-type-options': 'nosniff',
    },
  });
});

async function resolveApkVersion(env: Env, raw: string): Promise<number | null> {
  if (raw === 'latest') {
    const manifest = await readManifest(env);
    return manifest ? manifest.versionCode : null;
  }
  if (!VERSION_CODE_RE.test(raw)) return null;
  return Number(raw);
}

updates.on(['GET', 'HEAD'], '/apk/:version', async (c) => {
  const versionCode = await resolveApkVersion(c.env, c.req.param('version'));
  if (!versionCode) return c.json({ error: 'Not found' }, 404);

  const key = apkKeyFor(versionCode);
  if (c.req.method === 'HEAD') {
    const head = await c.env.MEDIA.head(key);
    if (!head) return c.json({ error: 'Not found' }, 404);
    const headers = new Headers({
      'content-type': APK_MIME,
      'content-length': String(head.size),
      'content-disposition': `attachment; filename="nchat-${versionCode}.apk"`,
      'accept-ranges': 'bytes',
      'etag': head.httpEtag,
      'cache-control': 'public, max-age=300, no-transform',
      'x-content-type-options': 'nosniff',
    });
    return new Response(null, { status: 200, headers });
  }

  const object = await c.env.MEDIA.get(key, { range: c.req.raw.headers });
  if (!object) return c.json({ error: 'Not found' }, 404);

  const headers = new Headers({
    'content-type': APK_MIME,
    'content-disposition': `attachment; filename="nchat-${versionCode}.apk"`,
    'accept-ranges': 'bytes',
    'etag': object.httpEtag,
    'cache-control': 'public, max-age=300, no-transform',
    'x-content-type-options': 'nosniff',
  });

  const range = object.range;
  let status = 200;
  if (c.req.header('Range') && range && 'offset' in range) {
    const offset = range.offset ?? 0;
    const length = range.length ?? object.size - offset;
    headers.set('content-range', `bytes ${offset}-${offset + length - 1}/${object.size}`);
    headers.set('content-length', String(length));
    status = 206;
  } else {
    headers.set('content-length', String(object.size));
  }

  return new Response(object.body, { status, headers });
});

updates.get('/download', async (c) => {
  const manifest = await readManifest(c.env);
  const csp = "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'";
  if (!manifest) {
    return new Response(
      `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>NChat Download</title></head><body style="font-family:system-ui,sans-serif;max-width:520px;margin:48px auto;padding:0 16px;color:#111"><h1>NChat</h1><p>No app release has been published here yet. Please check back shortly.</p></body></html>`,
      {
        status: 404,
        headers: {
          'content-type': 'text/html; charset=utf-8',
          'content-security-policy': csp,
          'x-content-type-options': 'nosniff',
          'cache-control': 'no-cache, no-store',
        },
      }
    );
  }

  const sizeMb = (manifest.apkSize / (1024 * 1024)).toFixed(1);
  const html = `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title>Download NChat ${escapeHtml(manifest.versionName)}</title>
  <style>
    body{font-family:system-ui,-apple-system,sans-serif;max-width:560px;margin:32px auto;padding:0 16px;color:#111827;background:#f9fafb;line-height:1.5}
    .card{background:#fff;border:1px solid #e5e7eb;border-radius:16px;padding:24px;box-shadow:0 1px 3px rgba(0,0,0,.06)}
    h1{margin:0 0 4px;font-size:1.5rem}
    .meta{color:#4b5563;font-size:.9rem;margin:0 0 20px}
    .btn{display:inline-block;background:#0f766e;color:#fff;text-decoration:none;font-weight:600;padding:12px 20px;border-radius:10px}
    pre{white-space:pre-wrap;font-family:inherit;background:#f3f4f6;padding:14px;border-radius:10px;font-size:.92rem}
    .hash{font-family:ui-monospace,monospace;font-size:.78rem;word-break:break-all;color:#4b5563}
  </style>
</head>
<body>
  <div class="card">
    <h1>NChat ${escapeHtml(manifest.versionName)}</h1>
    <p class="meta">Version code ${manifest.versionCode} &middot; ${sizeMb} MB &middot; Android 7.0+</p>
    <p><a class="btn" href="/updates/apk/${manifest.versionCode}">Download NChat APK</a></p>
    <h2>What&rsquo;s new</h2>
    <pre>${escapeHtml(manifest.releaseNotes || 'Bug fixes and improvements.')}</pre>
    <p class="hash">Signing SHA-256: ${escapeHtml(manifest.signingCertSha256)}</p>
  </div>
</body>
</html>`;

  return new Response(html, {
    status: 200,
    headers: {
      'content-type': 'text/html; charset=utf-8',
      'content-security-policy': csp,
      'x-content-type-options': 'nosniff',
      'cache-control': 'no-cache, no-store',
    },
  });
});

// ── CI release publish endpoints (Bearer RELEASE_UPLOAD_SECRET) ─────────────

updates.put('/release/apk/:versionCode', async (c) => {
  const denied = await requireReleaseAuth(c);
  if (denied) return denied;

  const rawCode = c.req.param('versionCode');
  if (!VERSION_CODE_RE.test(rawCode)) {
    return c.json({ error: 'Invalid versionCode' }, 400);
  }
  const versionCode = Number(rawCode);

  const declaredLength = c.req.header('content-length');
  if (declaredLength !== undefined) {
    const parsedLength = Number(declaredLength);
    if (!Number.isFinite(parsedLength) || parsedLength < MIN_APK_BYTES) {
      return c.json({ error: 'APK file is too small' }, 400);
    }
    if (parsedLength > MAX_APK_BYTES) {
      return c.json({ error: 'APK file is too large' }, 413);
    }
  }

  const buf = await c.req.arrayBuffer();
  if (buf.byteLength < MIN_APK_BYTES) {
    return c.json({ error: 'APK file is too small' }, 400);
  }
  if (buf.byteLength > MAX_APK_BYTES) {
    return c.json({ error: 'APK file is too large' }, 413);
  }

  const bytes = new Uint8Array(buf);
  if (bytes[0] !== 0x50 || bytes[1] !== 0x4b || bytes[2] !== 0x03 || bytes[3] !== 0x04) {
    return c.json({ error: 'Uploaded file is not a valid APK archive' }, 400);
  }

  const key = apkKeyFor(versionCode);
  await c.env.MEDIA.put(key, buf, {
    httpMetadata: { contentType: APK_MIME },
  });

  return c.json({ ok: true, key, versionCode, size: buf.byteLength }, 201);
});

updates.put('/release/manifest', async (c) => {
  const denied = await requireReleaseAuth(c);
  if (denied) return denied;

  let body: Record<string, unknown>;
  try {
    body = await c.req.json<Record<string, unknown>>();
  } catch {
    return c.json({ error: 'Invalid JSON body' }, 400);
  }

  const versionCode = body.versionCode;
  if (typeof versionCode !== 'number' || !Number.isInteger(versionCode) || versionCode < 1 || versionCode > 999_999_999) {
    return c.json({ error: 'Invalid versionCode' }, 400);
  }
  const versionName = typeof body.versionName === 'string' ? body.versionName.trim() : '';
  if (!SAFE_LABEL_RE.test(versionName)) {
    return c.json({ error: 'Invalid versionName' }, 400);
  }
  const releaseTag = typeof body.releaseTag === 'string' ? body.releaseTag.trim() : '';
  if (!SAFE_LABEL_RE.test(releaseTag)) {
    return c.json({ error: 'Invalid releaseTag' }, 400);
  }
  const signer = typeof body.signingCertSha256 === 'string'
    ? body.signingCertSha256.replace(/:/g, '').trim().toLowerCase()
    : '';
  if (!SIGNER_RE.test(signer)) {
    return c.json({ error: 'Invalid signingCertSha256' }, 400);
  }
  const releaseNotes = typeof body.releaseNotes === 'string' ? body.releaseNotes.slice(0, 16_000) : '';
  const rawFallbacks = Array.isArray(body.apkUrls) ? body.apkUrls : [];
  const apkUrls = rawFallbacks.filter(isValidHttpsUrl).slice(0, 3);

  const apkKey = apkKeyFor(versionCode);
  const apkMeta = await c.env.MEDIA.head(apkKey);
  if (!apkMeta) {
    return c.json({ error: 'APK for this versionCode must be uploaded before publishing the manifest' }, 409);
  }

  const apiBase = c.env.PUBLIC_API_URL.replace(/\/+$/, '');
  const apkUrl = `${apiBase}/updates/apk/${versionCode}`;
  const manifest: StoredReleaseManifest = {
    versionCode,
    versionName,
    releaseTag,
    apkUrl,
    apkUrls,
    signingCertSha256: signer,
    releaseNotes,
    apkSize: apkMeta.size,
    publishedAt: new Date().toISOString(),
  };

  await c.env.MEDIA.put(MANIFEST_KEY, JSON.stringify(manifest), {
    httpMetadata: { contentType: 'application/json; charset=utf-8' },
  });

  // Owner rule: keep ONLY the 1 latest APK in R2 so storage stays ~24 MB forever.
  const prunedApks = await pruneOldReleaseApks(c.env.MEDIA, apkKey);

  return c.json({ ok: true, versionCode, versionName, apkUrl, prunedApks }, 200);
});

export default updates;
