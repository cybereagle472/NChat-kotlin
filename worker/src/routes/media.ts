import { Hono } from 'hono';
import type { Env, Variables } from '../types';
import { requireAuth } from '../middleware/auth';
import { limitSend } from '../middleware/rate-limit';
import { newId } from '../lib/id';
import { canReadMedia, localMediaKey } from '../lib/media-access';
import { mayMessage } from '../lib/contacts';
import { nowIso } from '../lib/id';
import { broadcastToUser } from '../lib/realtime';
import { deleteUnreferencedMediaKeys } from '../lib/media-cleanup';
import { CHUNK_SIZE_BYTES, MAX_UPLOAD_BYTES, deleteSessionParts, listReceivedParts, partKey } from '../lib/chunked-media';
import type { MediaUploadSession } from '../lib/chunked-media';

const media = new Hono<{ Bindings: Env; Variables: Variables }>();

function mediaTypeFromMime(mime: string): 'image' | 'video' | 'audio' | 'document' {
  if (mime.startsWith('image/')) return 'image';
  if (mime.startsWith('video/')) return 'video';
  if (mime.startsWith('audio/')) return 'audio';
  return 'document';
}

// Do not serve executable user-provided documents under the API origin.
// Preserve ordinary image/audio/video types for Android playback and seeking.
function safeResponseType(stored: string | null): { type: string; inline: boolean } {
  const type = (stored ?? '').split(';', 1)[0].trim().toLowerCase();
  const safeImage = new Set(['image/jpeg', 'image/jpg', 'image/png', 'image/gif', 'image/webp', 'image/bmp', 'image/avif', 'image/heic', 'image/heif']);
  const safeAudioVideo = /^(audio|video)\/[a-z0-9][a-z0-9!#$&^_.+\-]*$/.test(type);
  return safeImage.has(type) || safeAudioVideo ? { type, inline: true } : { type: 'application/octet-stream', inline: false };
}

/** An upload that cannot proceed, carrying the HTTP shape the route answers with. */
class UploadRefusal extends Error {
  constructor(
    public status: number,
    message: string,
    public code?: string,
  ) {
    super(message);
  }
}

interface UploadMeta {
  fileName: string;
  mimeType: string;
  size: number;
  purpose: string | null;
  sealedForUser: string | null;
  sealedForGroup: string | null;
}

type ParsedUploadFields = Pick<UploadMeta, 'purpose' | 'sealedForUser' | 'sealedForGroup'>;

/**
 * The audience rules both upload paths share — the single-shot multipart
 * `POST /upload` and the chunked `POST /chunked/init` — so a file can never be
 * admitted under one path and refused under the other. Throws UploadRefusal
 * with the exact answers the single-shot route has always given.
 */
async function parseUploadFields(
  env: Env,
  userId: string,
  fields: ParsedUploadFields,
): Promise<ParsedUploadFields> {
  const { purpose, sealedForUser, sealedForGroup } = fields;
  if (sealedForUser !== null || sealedForGroup !== null) {
    const audience = sealedForUser !== null ? sealedForUser : sealedForGroup;
    if (sealedForUser !== null && sealedForGroup !== null) throw new UploadRefusal(400, 'A sealed file has one audience');
    if (typeof audience !== 'string' || !audience || audience.length > 512) throw new UploadRefusal(400, 'Invalid audience');
    if (sealedForUser !== null && audience === userId) throw new UploadRefusal(400, 'Cannot seal a file for yourself');
    const allowed = sealedForUser !== null
      ? await mayMessage(env, userId, audience)
      : !!(await env.DB.prepare('SELECT 1 FROM group_members WHERE group_id = ? AND user_id = ?').bind(audience, userId).first());
    if (!allowed) throw new UploadRefusal(403, 'Cannot send files to this audience');
    return { purpose: null, sealedForUser, sealedForGroup };
  }
  // E2EE purposes: profile avatar, status (E2EE), etc. — all treated as generic E2EE media
  // (ciphertext blobs; key distribution via /e2ee/* envelopes). Status legacy 'status' kept.
  const E2EE_PURPOSES = new Set(['status', 'profile', 'status_e2ee', 'profile_e2ee', 'e2ee']);
  if (purpose !== null && !E2EE_PURPOSES.has(purpose)) throw new UploadRefusal(400, 'Invalid media purpose');
  // Normalize legacy E2EE purposes to canonical for storage (all map to media_type handling)
  const normalized = purpose === 'profile_e2ee' || purpose === 'status_e2ee' || purpose === 'e2ee' ? 'e2ee' : purpose;
  return { purpose: normalized, sealedForUser: null, sealedForGroup: null };
}

/** Remove an upload object only when D1 confirms it has no attachment row. */
async function removeUntrackedMediaObject(env: Env, key: string): Promise<void> {
  try {
    const tracked = await env.DB.prepare('SELECT 1 FROM media_attachments WHERE file_path = ?')
      .bind(key).first();
    if (tracked) return;
  } catch (error) {
    // If D1 cannot confirm the object is untracked, leave it for the bounded
    // orphan sweep rather than risk deleting a row that committed ambiguously.
    console.error('[media] could not verify attachment after a failed upload insert', error);
    return;
  }
  try {
    await env.MEDIA.delete(key);
  } catch (error) {
    // Preserve the original insert error; the daily R2 ghost sweep is the backstop.
    console.error('[media] could not roll back untracked R2 upload object', error);
  }
}

/**
 * Put the object in R2 and record it in `media_attachments` — the one ending
 * both upload paths share. A failed insert is compensated when D1 confirms no
 * row was committed; a database whose schema predates the audience columns
 * still answers 501 for sealed uploads.
 */
async function storeMediaObject(
  env: Env,
  userId: string,
  key: string,
  body: Blob | ArrayBuffer | ReadableStream<Uint8Array>,
  meta: UploadMeta,
): Promise<{ id: string; key: string; media_type: string; file_name: string; file_size: number }> {
  const sealed = meta.sealedForUser !== null || meta.sealedForGroup !== null;
  await env.MEDIA.put(key, body, {
    httpMetadata: { contentType: sealed ? 'application/octet-stream' : meta.mimeType || 'application/octet-stream' },
  });
  const id = newId();
  try {
    if (sealed) {
      // Nothing the phone says about the file is kept: not its name, not its type.
      await env.DB.prepare(
        `INSERT INTO media_attachments (id, uploader_id, file_path, file_name, file_size, mime_type, media_type, sealed_for_user, sealed_for_group)
         VALUES (?, ?, ?, 'sealed', ?, 'application/octet-stream', 'sealed', ?, ?)`,
      )
        .bind(id, userId, key, meta.size, meta.sealedForUser, meta.sealedForGroup)
        .run();
      return { id, key, media_type: 'sealed', file_name: 'sealed', file_size: meta.size };
    }
    // Status uploads have a distinct lifecycle: uploader access ends with the status,
    // unlike an ordinary unreferenced chat upload which the uploader may still inspect.
    // A status upload is not yet an active status reference. Keep it in a
    // one-way pending state so it can be attached by its owner, then the atomic
    // status-write reference batch promotes it to 'status'. Once promoted it can
    // never fall back to ordinary uploader-owned media after deletion/expiry.
    const media_type = meta.purpose === 'status' ? 'status_pending' : meta.purpose === 'e2ee' ? 'e2ee' : mediaTypeFromMime(meta.mimeType || '');
    await env.DB.prepare(
      `INSERT INTO media_attachments (id, uploader_id, file_path, file_name, file_size, mime_type, media_type)
       VALUES (?, ?, ?, ?, ?, ?, ?)`,
    )
      .bind(id, userId, key, meta.fileName, meta.size, meta.mimeType, media_type)
      .run();
    return { id, key, media_type, file_name: meta.fileName, file_size: meta.size };
  } catch (err) {
    await removeUntrackedMediaObject(env, key);
    if (sealed) {
      // The database has not been given the audience columns (migration 0009).
      if (/sealed_for_(user|group)/.test(String(err))) {
        throw new UploadRefusal(501, 'Sealed files are not available on this server yet', 'e2ee_unavailable');
      }
    }
    throw err;
  }
}

/** The response both upload paths answer with on success. */
function uploadResponse(c: { env: Env }, stored: { id: string; key: string; media_type: string; file_name: string; file_size: number }) {
  return { ...stored, url: `${c.env.PUBLIC_API_URL}/media/file/${stored.key}` };
}

function refusalResponse(c: { json: (body: unknown, status?: number) => Response }, err: UploadRefusal) {
  return c.json({ error: err.message, code: err.code }, err.status);
}

// POST /media/upload — multipart/form-data with a "file" field.
// Replaces supabase.storage.from('chat-media').upload(...)
media.post('/upload', requireAuth, limitSend, async (c) => {
  const userId = c.get('userId');
  const form = await c.req.formData();
  const file = form.get('file');
  if (!(file instanceof File)) return c.json({ error: 'file is required (multipart/form-data)' }, 400);
  if (file.size > MAX_UPLOAD_BYTES) return c.json({ error: 'File too large' }, 413);

  // A sealed file — an attachment of an encrypted conversation. The server
  // cannot read the message that carries its key, so the uploader names the
  // audience here: one person, or one group.
  const field = (name: string) => {
    const value = form.get(name);
    return typeof value === 'string' ? value : null;
  };
  let parsed: ParsedUploadFields;
  try {
    parsed = await parseUploadFields(c.env, userId, {
      purpose: field('purpose'),
      sealedForUser: field('sealed_for_user'),
      sealedForGroup: field('sealed_for_group'),
    });
  } catch (err) {
    if (err instanceof UploadRefusal) return refusalResponse(c, err);
    throw err;
  }
  const sealed = parsed.sealedForUser !== null || parsed.sealedForGroup !== null;
  const suffix = file.name.includes('.') ? file.name.split('.').pop() ?? '' : '';
  const ext = !sealed && /^[a-zA-Z0-9]{1,16}$/.test(suffix) ? suffix : '';
  const key = `${userId}/${newId()}${ext ? `.${ext}` : ''}`;
  try {
    const stored = await storeMediaObject(c.env, userId, key, file, {
      fileName: file.name,
      mimeType: file.type,
      size: file.size,
      ...parsed,
    });
    return c.json(uploadResponse(c, stored), 201);
  } catch (err) {
    if (err instanceof UploadRefusal) return refusalResponse(c, err);
    throw err;
  }
});

// ---------------------------------------------------------------------------
// Chunked (resumable) uploads — POST /media/chunked/*
//
// The same file, sent as 1 MiB parts a phone can retry and resume instead of
// restarting from zero (see lib/chunked-media). Init validates exactly like
// the single-shot upload above; completion assembles the parts into the final
// object through the same storeMediaObject ending, so plain, status-pending
// and sealed files behave identically however they arrived.
// ---------------------------------------------------------------------------

async function getUploadSession(env: Env, id: string, userId: string): Promise<MediaUploadSession | null> {
  return env.DB.prepare('SELECT * FROM media_uploads WHERE id = ? AND user_id = ?')
    .bind(id, userId)
    .first<MediaUploadSession>();
}

/**
 * Concatenate part bodies into one stream, in order, without buffering the
 * file in memory. R2 only accepts streams of known length, so the parts are
 * written into a FixedLengthStream sized by the already-validated total —
 * completion checked every part's size against the declared file size before
 * assembling, so the count is exact by construction.
 */
function assembleParts(bodies: R2ObjectBody[], totalBytes: number): ReadableStream<Uint8Array> {
  const fixed = new FixedLengthStream(totalBytes);
  const writer = fixed.writable.getWriter();
  void (async () => {
    try {
      for (const body of bodies) {
        const reader = body.body.getReader();
        for (;;) {
          const { done, value } = await reader.read();
          if (done) break;
          await writer.write(value);
        }
      }
      await writer.close();
    } catch (err) {
      await writer.abort(err instanceof Error ? err : new Error(String(err))).catch(() => undefined);
    }
  })();
  return fixed.readable;
}

media.post('/chunked/init', requireAuth, limitSend, async (c) => {
  const userId = c.get('userId');
  const body = await c.req.json().catch(() => ({}));
  const fileSize = body.file_size;
  if (typeof fileSize !== 'number' || !Number.isInteger(fileSize) || fileSize < 1) {
    return c.json({ error: 'file_size is required' }, 400);
  }
  if (fileSize > MAX_UPLOAD_BYTES) return c.json({ error: 'File too large' }, 413);
  const fileName = typeof body.file_name === 'string' && body.file_name ? body.file_name.slice(0, 255) : 'file';
  const mimeType = typeof body.mime_type === 'string' ? body.mime_type.slice(0, 128) : 'application/octet-stream';
  const optField = (value: unknown): string | null | undefined =>
    value === undefined || value === null ? null : typeof value === 'string' ? value : undefined;
  const purpose = optField(body.purpose);
  const sealedForUser = optField(body.sealed_for_user);
  const sealedForGroup = optField(body.sealed_for_group);
  if (purpose === undefined) return c.json({ error: 'Invalid media purpose' }, 400);
  if (sealedForUser === undefined || sealedForGroup === undefined) return c.json({ error: 'Invalid audience' }, 400);

  let parsed: ParsedUploadFields;
  try {
    parsed = await parseUploadFields(c.env, userId, { purpose, sealedForUser, sealedForGroup });
  } catch (err) {
    if (err instanceof UploadRefusal) return refusalResponse(c, err);
    throw err;
  }

  const sealed = parsed.sealedForUser !== null || parsed.sealedForGroup !== null;
  const suffix = fileName.includes('.') ? fileName.split('.').pop() ?? '' : '';
  const ext = !sealed && /^[a-zA-Z0-9]{1,16}$/.test(suffix) ? suffix : '';
  const id = newId();
  const key = `${userId}/${newId()}${ext ? `.${ext}` : ''}`;
  await c.env.DB.prepare(
    `INSERT INTO media_uploads (id, user_id, object_key, file_name, mime_type, file_size, purpose, sealed_for_user, sealed_for_group, chunk_size)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
  )
    .bind(id, userId, key, fileName, mimeType, fileSize, parsed.purpose, parsed.sealedForUser, parsed.sealedForGroup, CHUNK_SIZE_BYTES)
    .run();
  return c.json({ upload_id: id, chunk_size: CHUNK_SIZE_BYTES, file_size: fileSize }, 201);
});

media.put('/chunked/:id/part/:n', requireAuth, async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id')!;
  const part = Number(c.req.param('n'));
  if (!Number.isInteger(part) || part < 1 || part > 10000) return c.json({ error: 'Invalid part number' }, 400);
  const session = await getUploadSession(c.env, id, userId);
  if (!session) return c.json({ error: 'Upload not found' }, 404);
  const declared = Number(c.req.header('content-length') ?? '0');
  if (declared > session.chunk_size) return c.json({ error: 'Part too large' }, 400);
  const bytes = await c.req.arrayBuffer();
  if (bytes.byteLength === 0 || bytes.byteLength > session.chunk_size) return c.json({ error: 'Part too large' }, 400);
  await c.env.MEDIA.put(partKey(id, part), bytes);
  await c.env.DB.prepare("UPDATE media_uploads SET updated_at = datetime('now') WHERE id = ?").bind(id).run();
  return c.json({ part, size: bytes.byteLength });
});

media.get('/chunked/:id', requireAuth, async (c) => {
  const session = await getUploadSession(c.env, c.req.param('id')!, c.get('userId'));
  if (!session) return c.json({ error: 'Upload not found' }, 404);
  const parts = await listReceivedParts(c.env, session.id);
  return c.json({
    upload_id: session.id,
    chunk_size: session.chunk_size,
    file_size: session.file_size,
    received_parts: parts.map((part) => part.part),
  });
});

media.post('/chunked/:id/complete', requireAuth, async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id')!;
  const session = await getUploadSession(c.env, id, userId);
  if (!session) return c.json({ error: 'Upload not found' }, 404);

  const parts = await listReceivedParts(c.env, id);
  const received = parts.map((part) => part.part);
  const refusal = (error: string) => c.json({ error, received_parts: received }, 400);
  // Contiguous from 1, each part within the chunk size, totalling the declared
  // size — checked from the R2 listing before a single byte is assembled, so a
  // short or wrong upload is refused without writing anything.
  if (parts.length === 0 || parts.some((part, index) => part.part !== index + 1)) return refusal('Parts are missing');
  if (parts.some((part) => part.size > session.chunk_size)) return refusal('A part is larger than the chunk size');
  if (parts.reduce((sum, part) => sum + part.size, 0) !== session.file_size) {
    return refusal('The uploaded parts do not add up to the file size');
  }

  const bodies: R2ObjectBody[] = [];
  for (const part of parts) {
    const object = await c.env.MEDIA.get(partKey(id, part.part));
    if (!object) return refusal('A part has gone missing');
    bodies.push(object);
  }

  let stored: Awaited<ReturnType<typeof storeMediaObject>>;
  try {
    stored = await storeMediaObject(c.env, userId, session.object_key, assembleParts(bodies, session.file_size), {
      fileName: session.file_name,
      mimeType: session.mime_type,
      size: session.file_size,
      purpose: session.purpose,
      sealedForUser: session.sealed_for_user,
      sealedForGroup: session.sealed_for_group,
    });
  } catch (err) {
    if (err instanceof UploadRefusal) return refusalResponse(c, err);
    throw err;
  }

  await deleteSessionParts(c.env, id);
  await c.env.DB.prepare('DELETE FROM media_uploads WHERE id = ? AND user_id = ?').bind(id, userId).run();
  return c.json(uploadResponse(c, stored), 201);
});

media.delete('/chunked/:id', requireAuth, async (c) => {
  const userId = c.get('userId');
  const id = c.req.param('id')!;
  const session = await getUploadSession(c.env, id, userId);
  if (!session) return c.json({ error: 'Upload not found' }, 404);
  await deleteSessionParts(c.env, id);
  await c.env.DB.prepare('DELETE FROM media_uploads WHERE id = ? AND user_id = ?').bind(id, userId).run();
  return c.json({ success: true });
});

// GET /media/file/:key — signed-in users must be in the file's audience.
//
// Serves byte-range requests (HTTP 206 Partial Content), which this used to
// skip entirely — every request got the whole object back with a plain 200,
// no `Accept-Ranges` header at all. That silently breaks exactly the kind
// of seeking a voice-message/video scrubber depends on: a browser can only
// jump to an unbuffered position in an <audio>/<video> element by asking the
// server for that specific byte range. Without Accept-Ranges advertising
// support for that, the browser has no choice but to treat the file as
// unseekable until the *entire* thing has downloaded, which is exactly why
// this looked fine on whichever side already had the file fully buffered
// (e.g. the sender, moments after uploading it) and broken/unresponsive on
// whichever side was still fetching it fresh — nothing to do with being the
// sender or receiver specifically, just whichever side's copy wasn't fully
// downloaded yet. R2 natively understands a `Range` header passed straight
// through, so this is mostly just relaying it and shaping the response per
// the HTTP spec (206 + Content-Range on a successful range request).
media.get('/file/*', requireAuth, async (c) => {
  const key = c.req.path.replace(/^\/media\/file\//, '');
  const userId = c.get('userId');

  // View-once is consumed by the first successful media read, not by a later
  // UI callback. Claim before returning bytes so a second device or raw URL
  // fetch cannot replay the same blob. The app's POST callback is only an ack.
  const candidates = await c.env.DB.prepare(
    `SELECT id, sender_id, receiver_id, media_url, thumbnail_url FROM messages
     WHERE view_once = 1 AND viewed_at IS NULL
       AND (instr(coalesce(media_url, ''), ?1) > 0 OR instr(coalesce(thumbnail_url, ''), ?1) > 0)`
  ).bind(key).all<{ id: string; sender_id: string; receiver_id: string; media_url: string | null; thumbnail_url: string | null }>();
  const oneTime = (candidates.results ?? []).find((row) =>
    [row.media_url, row.thumbnail_url].some((address) => localMediaKey(c.env, address).key === key)
  );
  if (oneTime) {
    if (oneTime.receiver_id !== userId) return c.json({ error: 'Not found' }, 404);
    const viewedAt = nowIso();
    // Consume every asset named by this message, not only the URL this request
    // happened to fetch (which may be the thumbnail). Claiming the message and
    // revoking all its attachments in one D1 batch makes concurrent reads lose
    // atomically; cleanup below then purges every now-unreferenced R2 object.
    const candidateKeys = [...new Set([oneTime.media_url, oneTime.thumbnail_url]
      .map((address) => localMediaKey(c.env, address))
      .filter((parsed) => parsed.local && parsed.key)
      .map((parsed) => parsed.key!))];
    const statements = [c.env.DB.prepare(
      `UPDATE messages SET viewed_at = ?1, media_url = NULL, thumbnail_url = NULL, content = ''
       WHERE id = ?2 AND receiver_id = ?3 AND view_once = 1 AND viewed_at IS NULL`
    ).bind(viewedAt, oneTime.id, userId), ...candidateKeys.map((candidateKey) => c.env.DB.prepare(
      `UPDATE media_attachments SET media_type = 'view_once_consumed', sealed_for_user = NULL,
         sealed_for_group = NULL, created_at = '2000-01-01 00:00:00'
       WHERE file_path = ?1`
    ).bind(candidateKey))];
    const claimed = await c.env.DB.batch(statements);
    if (!claimed[0].meta.changes) return c.json({ error: 'This view-once media has already been opened' }, 410);

    const object = await c.env.MEDIA.get(key);
    if (!object) {
      await deleteUnreferencedMediaKeys(c.env, candidateKeys);
      return c.json({ error: 'This view-once media is no longer available' }, 410);
    }
    const headers = new Headers();
    object.writeHttpMetadata(headers);
    const served = safeResponseType(headers.get('content-type'));
    headers.set('content-type', served.type);
    headers.set('x-content-type-options', 'nosniff');
    headers.set('content-security-policy', "sandbox; default-src 'none'");
    headers.set('cache-control', 'private, no-store');
    headers.set('accept-ranges', 'none');
    const bytes = await object.arrayBuffer();
    await deleteUnreferencedMediaKeys(c.env, candidateKeys);
    const opened = { type: 'message:view-once-opened', id: oneTime.id, sender_id: oneTime.sender_id, receiver_id: oneTime.receiver_id, viewed_at: viewedAt };
    await Promise.all([
      broadcastToUser(c.env, oneTime.sender_id, opened),
      broadcastToUser(c.env, oneTime.receiver_id, opened),
    ]);
    return new Response(bytes, { headers });
  }

  if (!(await canReadMedia(c.env, userId, key))) return c.json({ error: 'Not found' }, 404);
  const object = await c.env.MEDIA.get(key, { range: c.req.raw.headers });
  if (!object) return c.json({ error: 'Not found' }, 404);

  const headers = new Headers();
  object.writeHttpMetadata(headers);
  const served = safeResponseType(headers.get('content-type'));
  headers.set('content-type', served.type);
  if (served.inline) headers.delete('content-disposition');
  else headers.set('content-disposition', 'attachment');
  headers.set('x-content-type-options', 'nosniff');
  headers.set('content-security-policy', "sandbox; default-src 'none'");
  headers.set('etag', object.httpEtag);
  headers.set('cache-control', 'private, no-store');
  headers.set('accept-ranges', 'bytes');

  const range = object.range;
  let status = 200;
  if (c.req.header('Range') && range && 'offset' in range) {
    const offset = range.offset ?? 0;
    const length = range.length ?? object.size - offset;
    headers.set('content-range', `bytes ${offset}-${offset + length - 1}/${object.size}`);
    status = 206;
  }

  return new Response(object.body, { headers, status });
});

media.delete('/file/*', requireAuth, async (c) => {
  const userId = c.get('userId');
  const key = c.req.path.replace(/^\/media\/file\//, '');
  const owned = await c.env.DB.prepare('SELECT id FROM media_attachments WHERE file_path = ? AND uploader_id = ?')
    .bind(key, userId)
    .first();
  if (!owned) return c.json({ error: 'Not found' }, 404);
  await c.env.MEDIA.delete(key);
  await c.env.DB.prepare('DELETE FROM media_attachments WHERE file_path = ?').bind(key).run();
  return c.json({ success: true });
});

export default media;
