import { applyD1Migrations, env } from 'cloudflare:test';
import { beforeEach, describe, expect, it } from 'vitest';
import app from '../src/index';
import { runExpiredStatusCleanup, runMediaCleanup } from '../src/lib/media-cleanup';
import type { Env } from '../src/types';

const BASE_URL = 'https://example.test';
const DAY_MS = 86_400_000;

function isoAt(ms: number): string {
  return new Date(ms).toISOString();
}

function sqliteTimestamp(ms: number): string {
  // Matches SQLite datetime('now') format: YYYY-MM-DD HH:MM:SS
  return new Date(ms).toISOString().slice(0, 19).replace('T', ' ');
}

async function seedUser(id: string, avatarUrl: string | null = null) {
  await env.DB.prepare(
    `INSERT INTO users (id, email, password_hash, full_name, avatar_url)
     VALUES (?, ?, 'hash', ?, ?)`
  )
    .bind(id, `${id}@example.test`, `User ${id}`, avatarUrl)
    .run();
}

async function seedAttachment(opts: {
  key: string;
  uploaderId: string;
  mediaType?: string;
  createdAtMs: number;
  sealedForUser?: string | null;
  sealedForGroup?: string | null;
}) {
  await env.MEDIA.put(opts.key, `bytes:${opts.key}`);
  await env.DB.prepare(
    `INSERT INTO media_attachments
     (id, uploader_id, file_path, file_name, file_size, mime_type, media_type, sealed_for_user, sealed_for_group, created_at)
     VALUES (?, ?, ?, 'file.bin', 12, 'application/octet-stream', ?, ?, ?, ?)`
  )
    .bind(
      crypto.randomUUID(),
      opts.uploaderId,
      opts.key,
      opts.mediaType ?? 'image',
      opts.sealedForUser ?? null,
      opts.sealedForGroup ?? null,
      sqliteTimestamp(opts.createdAtMs)
    )
    .run();
}

async function clearMediaBucket() {
  let cursor: string | undefined;
  do {
    const page = await env.MEDIA.list(cursor ? { cursor } : {});
    if (page.objects.length > 0) await env.MEDIA.delete(page.objects.map((o) => o.key));
    cursor = page.truncated ? page.cursor : undefined;
  } while (cursor);
}

async function resetDbTables() {
  await env.DB.batch([
    env.DB.prepare('DELETE FROM status_views'),
    env.DB.prepare('DELETE FROM statuses'),
    env.DB.prepare('DELETE FROM messages'),
    env.DB.prepare('DELETE FROM group_messages'),
    env.DB.prepare('DELETE FROM group_members'),
    env.DB.prepare('DELETE FROM groups'),
    env.DB.prepare('DELETE FROM trusted_media_references'),
    env.DB.prepare('DELETE FROM media_attachments'),
    env.DB.prepare('DELETE FROM users'),
  ]);
}

beforeEach(async () => {
  await applyD1Migrations(env.DB, env.TEST_MIGRATIONS);
  await resetDbTables();
  await clearMediaBucket();
});

describe('daily R2 media and expired status cleanup', () => {
  it('physically removes expired status media in the frequent expiry sweep, preserving other live references', async () => {
    const owner = 'status-expiry-owner';
    const now = Date.now();
    await seedUser(owner);
    const expiredKey = `${owner}/expired-now.jpg`;
    const stillSharedKey = `${owner}/shared.jpg`;
    const consumedViewOnceKey = `${owner}/consumed-view-once.jpg`;
    await seedAttachment({ key: expiredKey, uploaderId: owner, createdAtMs: now - 60_000 });
    await seedAttachment({ key: stillSharedKey, uploaderId: owner, createdAtMs: now - 60_000 });
    await seedAttachment({ key: consumedViewOnceKey, uploaderId: owner, mediaType: 'view_once_consumed', createdAtMs: now - 60_000 });
    await env.DB.prepare(
      `INSERT INTO statuses (id, user_id, content_type, content_url, expires_at) VALUES (?, ?, 'image', ?, ?), (?, ?, 'image', ?, ?)`
    ).bind(
      'status-expired-now', owner, `${BASE_URL}/media/file/${expiredKey}`, isoAt(now - 1000),
      'status-live-shared', owner, `${BASE_URL}/media/file/${stillSharedKey}`, isoAt(now + DAY_MS)
    ).run();
    await env.DB.prepare('INSERT INTO messages (id, sender_id, receiver_id, media_url) VALUES (?, ?, ?, ?)')
      .bind('status-media-live-message', owner, owner, `${BASE_URL}/media/file/${stillSharedKey}`).run();

    expect(await runExpiredStatusCleanup(env, new Date(now))).toBe(1);
    expect(await env.MEDIA.head(expiredKey)).toBeNull();
    expect(await env.DB.prepare('SELECT 1 FROM media_attachments WHERE file_path = ?').bind(expiredKey).first()).toBeNull();
    expect(await env.MEDIA.head(consumedViewOnceKey)).toBeNull();
    expect(await env.DB.prepare('SELECT 1 FROM media_attachments WHERE file_path = ?').bind(consumedViewOnceKey).first()).toBeNull();
    expect(await env.MEDIA.head(stillSharedKey)).not.toBeNull();
    expect(await env.DB.prepare('SELECT 1 FROM statuses WHERE id = ?').bind('status-live-shared').first()).not.toBeNull();
  });

  it('deletes expired statuses, replaced avatars, deleted-message media, abandoned uploads (>24h), and sealed E2EE blobs (>30d) while preserving every live file', async () => {
    const nowMs = Date.UTC(2026, 10, 29, 3, 17, 0);
    const old2d = nowMs - 2 * DAY_MS;
    const old45d = nowMs - 45 * DAY_MS;
    const fresh2h = nowMs - 2 * 3_600_000;
    const sealed29d = nowMs - 29 * DAY_MS;
    const sealed31d = nowMs - 31 * DAY_MS;

    const alice = 'u-alice';
    const bob = 'u-bob';
    const currentAvatarKey = `${alice}/avatar-live.jpg`;
    const replacedAvatarKey = `${alice}/avatar-old.jpg`;
    const groupAvatarKey = `${alice}/group-live.jpg`;
    const oldGroupAvatarKey = `${alice}/group-old.jpg`;
    const liveDmKey = `${alice}/dm-live.jpg`;
    const encodedDmKey = `${alice}/dm encoded file.jpg`;
    const deletedDmKey = `${alice}/dm-deleted.jpg`;
    const forwardedKey = `${alice}/forwarded-shared.jpg`;
    const liveGroupKey = `${alice}/gmsg-live.jpg`;
    const deletedGroupKey = `${alice}/gmsg-deleted.jpg`;
    const liveStatusKey = `${alice}/status-live.jpg`;
    const expiredStatusKey = `${alice}/status-expired.jpg`;
    const abandonedOldKey = `${alice}/abandoned-old.jpg`;
    const inFlightFreshKey = `${alice}/in-flight-fresh.jpg`;
    const sealedKeepKey = `${alice}/sealed-29d`;
    const sealedLiveGroupKey = `${alice}/sealed-group-live-29d`;
    const sealedDeletedGroupKey = `${alice}/sealed-group-deleted-2d`;
    const sealedExpireKey = `${alice}/sealed-31d`;

    await seedUser(alice, `${BASE_URL}/media/file/${currentAvatarKey}`);
    await seedUser(bob, null);

    await env.DB.prepare('INSERT INTO groups (id, name, avatar_url, created_by) VALUES (?, ?, ?, ?)')
      .bind('g-1', 'Friends', `${BASE_URL}/media/file/${groupAvatarKey}`, alice)
      .run();

    // Seed all attachments + R2 blobs.
    for (const [key, createdAtMs] of [
      [currentAvatarKey, old45d],
      [replacedAvatarKey, old2d],
      [groupAvatarKey, old45d],
      [oldGroupAvatarKey, old2d],
      [liveDmKey, old45d],
      [encodedDmKey, old45d],
      [deletedDmKey, old2d],
      [forwardedKey, old2d],
      [liveGroupKey, old45d],
      [deletedGroupKey, old2d],
      [liveStatusKey, old2d],
      [expiredStatusKey, old2d],
      [abandonedOldKey, old2d],
      [inFlightFreshKey, fresh2h],
    ] as const) {
      await seedAttachment({ key, uploaderId: alice, createdAtMs });
    }
    await seedAttachment({ key: sealedKeepKey, uploaderId: alice, mediaType: 'sealed', createdAtMs: sealed29d, sealedForUser: bob });
    await seedAttachment({ key: sealedLiveGroupKey, uploaderId: alice, mediaType: 'sealed', createdAtMs: sealed29d, sealedForGroup: 'g-1' });
    await seedAttachment({ key: sealedDeletedGroupKey, uploaderId: alice, mediaType: 'sealed', createdAtMs: old2d, sealedForGroup: 'g-deleted' });
    await seedAttachment({ key: sealedExpireKey, uploaderId: alice, mediaType: 'sealed', createdAtMs: sealed31d, sealedForUser: bob });

    // Live DM message, percent-encoded DM message, deleted DM message, and forwarded file (1 deleted + 1 live).
    await env.DB.prepare(
      `INSERT INTO messages (id, sender_id, receiver_id, content, type, media_url, is_deleted) VALUES
       ('m-live', ?, ?, '', 'image', ?, 0),
       ('m-encoded', ?, ?, '', 'image', ?, 0),
       ('m-del', ?, ?, '', 'image', ?, 1),
       ('m-fwd-del', ?, ?, '', 'image', ?, 1),
       ('m-fwd-live', ?, ?, '', 'image', ?, 0)`
    )
      .bind(
        alice, bob, `${BASE_URL}/media/file/${liveDmKey}`,
        alice, bob, `${BASE_URL}/media/file/${alice}/dm%20encoded%20file.jpg`,
        alice, bob, `${BASE_URL}/media/file/${deletedDmKey}`,
        alice, bob, `${BASE_URL}/media/file/${forwardedKey}`,
        alice, bob, `${BASE_URL}/media/file/${forwardedKey}`,
      )
      .run();

    // Live & deleted group messages.
    await env.DB.prepare(
      `INSERT INTO group_messages (id, group_id, sender_id, content, type, media_url, is_deleted) VALUES
       ('gm-live', 'g-1', ?, '', 'image', ?, 0),
       ('gm-del', 'g-1', ?, '', 'image', ?, 1)`
    )
      .bind(
        alice, `${BASE_URL}/media/file/${liveGroupKey}`,
        alice, `${BASE_URL}/media/file/${deletedGroupKey}`,
      )
      .run();

    // Live & expired statuses + view on expired status.
    await env.DB.prepare(
      `INSERT INTO statuses (id, user_id, content_type, content_url, created_at, expires_at) VALUES
       ('s-live', ?, 'image', ?, ?, ?),
       ('s-exp', ?, 'image', ?, ?, ?)`
    )
      .bind(
        alice, `${BASE_URL}/media/file/${liveStatusKey}`, isoAt(fresh2h), isoAt(nowMs + 12 * 3_600_000),
        alice, `${BASE_URL}/media/file/${expiredStatusKey}`, isoAt(old2d), isoAt(nowMs - 3_600_000),
      )
      .run();
    await env.DB.prepare('INSERT INTO status_views (id, status_id, viewer_id) VALUES (?, ?, ?)')
      .bind('sv-1', 's-exp', bob)
      .run();

    const result = await runMediaCleanup(env, new Date(nowMs));
    expect(result.ok).toBe(true);
    if (!result.ok) throw new Error(result.error);
    expect(result.expiredStatusesDeleted).toBe(1);
    expect(result.unreferencedDeleted).toBe(7); // replacedAvatar, oldGroupAvatar, deletedDm, deletedGroup, expiredStatus, abandonedOld, sealedDeletedGroup
    expect(result.expiredSealedDeleted).toBe(1); // sealedExpireKey

    // Expired status + cascaded view removed; live status kept.
    expect(await env.DB.prepare("SELECT id FROM statuses WHERE id = 's-exp'").first()).toBeNull();
    expect(await env.DB.prepare("SELECT id FROM status_views WHERE id = 'sv-1'").first()).toBeNull();
    expect(await env.DB.prepare("SELECT id FROM statuses WHERE id = 's-live'").first()).not.toBeNull();

    // Every dead file is gone from BOTH R2 and media_attachments.
    for (const dead of [
      replacedAvatarKey,
      oldGroupAvatarKey,
      deletedDmKey,
      deletedGroupKey,
      expiredStatusKey,
      abandonedOldKey,
      sealedDeletedGroupKey,
      sealedExpireKey,
    ]) {
      expect(await env.MEDIA.get(dead), `R2 should delete ${dead}`).toBeNull();
      expect(
        await env.DB.prepare('SELECT 1 FROM media_attachments WHERE file_path = ?').bind(dead).first(),
        `D1 should delete ${dead}`
      ).toBeNull();
    }

    // Every live, forwarded, in-flight (<24h), and recent E2EE (<=30d) file is untouched.
    for (const keep of [
      currentAvatarKey,
      groupAvatarKey,
      liveDmKey,
      encodedDmKey,
      forwardedKey,
      liveGroupKey,
      liveStatusKey,
      inFlightFreshKey,
      sealedKeepKey,
      sealedLiveGroupKey,
    ]) {
      expect(await env.MEDIA.get(keep), `R2 must preserve ${keep}`).not.toBeNull();
      expect(
        await env.DB.prepare('SELECT 1 FROM media_attachments WHERE file_path = ?').bind(keep).first(),
        `D1 must preserve ${keep}`
      ).not.toBeNull();
    }
  });

  it('cleans up untracked R2 ghosts older than 24h while keeping fresh untracked uploads and respecting maxDeletes cap', async () => {
    const nowMs = Date.UTC(2026, 10, 29, 3, 17, 0);
    const alice = 'u-ghost';
    await seedUser(alice);

    // Seed 3 old dead attachments and 1 untracked R2 ghost (uploaded right now in Miniflare,
    // so advance `now` by 2 days to simulate an aged ghost).
    const futureNow = new Date(Date.now() + 2 * DAY_MS);
    await env.MEDIA.put('ghost/old-untracked.bin', 'orphan');
    for (let i = 0; i < 3; i++) {
      await seedAttachment({ key: `${alice}/dead-${i}.jpg`, uploaderId: alice, createdAtMs: nowMs - 5 * DAY_MS });
    }

    // Cap at 2 deletes per run: first run removes 2, second run finishes the remaining 2 (including ghost).
    const first = await runMediaCleanup(env, futureNow, { maxDeletes: 2 });
    expect(first.ok).toBe(true);
    if (!first.ok) throw new Error(first.error);
    expect(first.unreferencedDeleted + first.expiredSealedDeleted + first.r2GhostsDeleted).toBe(2);

    const second = await runMediaCleanup(env, futureNow, { maxDeletes: 10 });
    expect(second.ok).toBe(true);
    if (!second.ok) throw new Error(second.error);
    expect(second.unreferencedDeleted + second.expiredSealedDeleted + second.r2GhostsDeleted).toBe(2);
    expect(second.r2GhostsDeleted).toBe(1);
    expect(await env.MEDIA.get('ghost/old-untracked.bin')).toBeNull();

    // Fresh untracked blob (<24h old) is NOT touched.
    await env.MEDIA.put('ghost/fresh-untracked.bin', 'uploading');
    const freshCheck = await runMediaCleanup(env, new Date());
    expect(freshCheck.ok).toBe(true);
    expect(await env.MEDIA.get('ghost/fresh-untracked.bin')).not.toBeNull();
  });

  it('runs cleanup before daily backup in scheduled() and still completes backup if cleanup fails', async () => {
    const alice = 'u-cron';
    await seedUser(alice);
    const oldMs = Date.now() - 3 * DAY_MS;
    await seedAttachment({ key: `${alice}/cron-dead.jpg`, uploaderId: alice, createdAtMs: oldMs });

    const scheduled = (app as unknown as {
      scheduled: (event: ScheduledController, env: Env) => Promise<unknown>;
    }).scheduled;

    // Normal run: both cleanup and backup succeed.
    await scheduled({ cron: '17 3 * * *' } as ScheduledController, env);
    expect(await env.MEDIA.get(`${alice}/cron-dead.jpg`)).toBeNull();
    expect(await env.BACKUPS.get('latest.sql.gz.enc')).not.toBeNull();

    // Fault isolation: broken MEDIA binding must NOT prevent the daily backup from succeeding.
    await env.BACKUPS.delete('latest.sql.gz.enc');
    const brokenMediaEnv = {
      ...env,
      MEDIA: {
        list: () => Promise.reject(new Error('R2 temporary outage')),
        delete: () => Promise.reject(new Error('R2 temporary outage')),
      },
    } as unknown as Env;
    await scheduled({ cron: '17 3 * * *' } as ScheduledController, brokenMediaEnv);
    expect(await env.BACKUPS.get('latest.sql.gz.enc')).not.toBeNull();
  });
});
