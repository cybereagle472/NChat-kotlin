import type { Env } from '../types';

export type PrivacyOption = 'everyone' | 'contacts' | 'nobody';

export interface PrivacySettingsRow {
  user_id: string;
  last_seen_visibility: PrivacyOption;
  profile_photo_visibility: PrivacyOption;
  about_visibility: PrivacyOption;
  status_visibility: PrivacyOption;
  read_receipts: number;
  online_status_enabled: number;
}

const DEFAULTS: Omit<PrivacySettingsRow, 'user_id'> = {
  last_seen_visibility: 'everyone',
  profile_photo_visibility: 'everyone',
  about_visibility: 'everyone',
  status_visibility: 'contacts',
  read_receipts: 1,
  online_status_enabled: 1,
};

function withDefaults(userId: string, row?: Partial<PrivacySettingsRow> | null): PrivacySettingsRow {
  return { user_id: userId, ...DEFAULTS, ...(row ?? {}) };
}

/** Fetch one user's privacy settings, falling back to defaults if no row exists yet. */
export async function getPrivacySettings(env: Env, userId: string): Promise<PrivacySettingsRow> {
  const row = await env.DB.prepare('SELECT * FROM privacy_settings WHERE user_id = ?')
    .bind(userId)
    .first<PrivacySettingsRow>();
  return withDefaults(userId, row);
}

/** Batch-fetch privacy settings for many users in a single query. */
export async function getPrivacySettingsMap(env: Env, userIds: string[]): Promise<Map<string, PrivacySettingsRow>> {
  const map = new Map<string, PrivacySettingsRow>();
  const ids = [...new Set(userIds)].filter(Boolean);
  if (ids.length === 0) return map;

  const found = new Set<string>();
  // D1 limits bound parameters; keep each query comfortably below that limit.
  for (let i = 0; i < ids.length; i += 90) {
    const chunk = ids.slice(i, i + 90);
    const placeholders = chunk.map(() => '?').join(',');
    const { results } = await env.DB.prepare(`SELECT * FROM privacy_settings WHERE user_id IN (${placeholders})`)
      .bind(...chunk).all<PrivacySettingsRow>();
    (results ?? []).forEach((r) => {
      map.set(r.user_id, withDefaults(r.user_id, r));
      found.add(r.user_id);
    });
  }
  // Anyone without a row yet (e.g. created before privacy_settings existed) still gets defaults.
  ids.filter((id) => !found.has(id)).forEach((id) => map.set(id, withDefaults(id)));
  return map;
}

/**
 * Batch: which users each custom-audience status lists — one query per chunk
 * instead of one per status (Phase C: the feed used to ask this per row).
 * An empty or missing set means the status lists nobody.
 */
export async function getAudienceSets(env: Env, statusIds: string[]): Promise<Map<string, Set<string>>> {
  const map = new Map<string, Set<string>>();
  const ids = [...new Set(statusIds)].filter(Boolean);
  if (ids.length === 0) return map;
  for (let i = 0; i < ids.length; i += 90) {
    const chunk = ids.slice(i, i + 90);
    const placeholders = chunk.map(() => '?').join(',');
    const { results } = await env.DB.prepare(
      `SELECT status_id, user_id FROM status_audience WHERE status_id IN (${placeholders})`
    ).bind(...chunk).all<{ status_id: string; user_id: string }>();
    for (const r of results ?? []) {
      if (!map.has(r.status_id)) map.set(r.status_id, new Set());
      map.get(r.status_id)!.add(r.user_id);
    }
  }
  return map;
}

export async function upsertPrivacySettings(
  env: Env,
  userId: string,
  updates: Partial<Omit<PrivacySettingsRow, 'user_id'>>
): Promise<PrivacySettingsRow> {
  // Only named, validated fields are updated on conflict. Reading all fields
  // first and writing the snapshot back can undo another device's privacy change.
  const allowed: (keyof Omit<PrivacySettingsRow, 'user_id'>)[] = [
    'last_seen_visibility', 'profile_photo_visibility', 'about_visibility',
    'status_visibility', 'read_receipts', 'online_status_enabled',
  ];
  const keys = allowed.filter(key => updates[key] !== undefined);
  if (keys.length === 0) return getPrivacySettings(env, userId);
  const columns = keys.join(', ');
  const placeholders = keys.map(() => '?').join(', ');
  const assignments = keys.map(key => `${key} = excluded.${key}`).join(', ');
  await env.DB.prepare(
    `INSERT INTO privacy_settings (user_id, ${columns}) VALUES (?, ${placeholders})
     ON CONFLICT(user_id) DO UPDATE SET ${assignments}`
  ).bind(userId, ...keys.map(key => updates[key])).run();
  return getPrivacySettings(env, userId);
}

/** Are these two users active (unblocked) friends? (self always counts as "yes" so self-checks never get redacted.) */
export async function areFriends(env: Env, a: string, b: string): Promise<boolean> {
  if (a === b) return true;
  const row = await env.DB.prepare(
    `SELECT 1 FROM friendships f
     WHERE ((f.user1_id = ?1 AND f.user2_id = ?2) OR (f.user1_id = ?2 AND f.user2_id = ?1))
       AND NOT EXISTS (SELECT 1 FROM blocked_users blk
         WHERE (blk.user_id = ?1 AND blk.blocked_user_id = ?2)
            OR (blk.user_id = ?2 AND blk.blocked_user_id = ?1))
     LIMIT 1`
  )
    .bind(a, b)
    .first();
  return !!row;
}

/** Batch version of areFriends: who, among `otherIds`, is an active (unblocked) friend of `userId`? */
export async function getFriendIdSet(env: Env, userId: string, otherIds: string[]): Promise<Set<string>> {
  const ids = [...new Set(otherIds)].filter((id) => id && id !== userId);
  const set = new Set<string>();
  if (ids.length === 0) return set;
  for (let i = 0; i < ids.length; i += 49) {
    const chunk = ids.slice(i, i + 49);
    const placeholders = chunk.map(() => '?').join(',');
    const { results } = await env.DB.prepare(
      `SELECT f.user1_id, f.user2_id FROM friendships f
       WHERE ((f.user1_id = ? AND f.user2_id IN (${placeholders}))
          OR  (f.user2_id = ? AND f.user1_id IN (${placeholders})))
         AND NOT EXISTS (SELECT 1 FROM blocked_users blk
           WHERE (blk.user_id = f.user1_id AND blk.blocked_user_id = f.user2_id)
              OR (blk.user_id = f.user2_id AND blk.blocked_user_id = f.user1_id))`
    )
      .bind(userId, ...chunk, userId, ...chunk)
      .all<{ user1_id: string; user2_id: string }>();
    (results ?? []).forEach((r) => set.add(r.user1_id === userId ? r.user2_id : r.user1_id));
  }
  return set;
}

export function isVisible(setting: PrivacyOption, isSelf: boolean, isFriend: boolean): boolean {
  if (isSelf) return true;
  if (setting === 'everyone') return true;
  if (setting === 'nobody') return false;
  return setting === 'contacts' && isFriend;
}

/**
 * Redact the presence/photo/about fields of a profile-shaped object
 * according to the *target's* (the profile owner's) privacy settings, from
 * `viewerId`'s point of view. Safe to call with viewerId === the profile's
 * own id (never redacts your own profile from yourself).
 */
export function applyPrivacy<
  T extends { id: string; avatar_url?: unknown; bio?: unknown; is_online?: unknown; last_seen?: unknown }
>(profile: T, viewerId: string, settings: PrivacySettingsRow, isFriend: boolean): T {
  const isSelf = profile.id === viewerId;
  const result = { ...profile };

  if (!isVisible(settings.profile_photo_visibility, isSelf, isFriend)) {
    result.avatar_url = undefined;
  }
  if (!isVisible(settings.about_visibility, isSelf, isFriend)) {
    result.bio = undefined;
  }
  if (!isVisible(settings.last_seen_visibility, isSelf, isFriend)) {
    result.last_seen = undefined;
  }
  if (!isSelf && !settings.online_status_enabled) {
    result.is_online = false;
  }
  return result;
}

/**
 * The caller profile an incoming-call screen may show for `callerId`, as seen by
 * `receiverId` — the caller's own privacy settings decide (the same
 * "contacts"/"nobody" rules as everywhere else), not just a bare caller_id.
 * Shared by `POST /calls` (immediate ring) and waiting-call delivery
 * (`lib/call-delivery`) so the two paths can never disagree about what the
 * callee is allowed to see.
 */
export async function callerProfileFor(
  env: Env,
  callerId: string,
  receiverId: string,
): Promise<{ id: string; full_name: unknown; avatar_url?: unknown } | undefined> {
  const [caller, settings, isFriend] = await Promise.all([
    env.DB.prepare('SELECT * FROM users WHERE id = ?').bind(callerId).first(),
    getPrivacySettings(env, callerId),
    areFriends(env, callerId, receiverId),
  ]);
  if (!caller) return undefined;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const row = caller as any;
  return applyPrivacy(
    { id: callerId, full_name: row.full_name, avatar_url: row.avatar_url ?? undefined },
    receiverId,
    settings,
    isFriend,
  );
}

/** Batch-apply applyPrivacy() to a list of other users' profiles for one viewer. */
export async function applyPrivacyToList<
  T extends { id: string; avatar_url?: unknown; bio?: unknown; is_online?: unknown; last_seen?: unknown }
>(env: Env, viewerId: string, profiles: T[]): Promise<T[]> {
  const ids = profiles.map((p) => p.id).filter((id) => id !== viewerId);
  if (ids.length === 0) return profiles;
  const [settingsMap, friendSet] = await Promise.all([
    getPrivacySettingsMap(env, ids),
    getFriendIdSet(env, viewerId, ids),
  ]);
  return profiles.map((p) => {
    if (p.id === viewerId) return p;
    const settings = settingsMap.get(p.id) ?? withDefaults(p.id);
    return applyPrivacy(p, viewerId, settings, friendSet.has(p.id));
  });
}

/** Status audiences fail closed for unknown options and respect blocks in both directions. */
export async function statusVisibleTo(
  env: Env, ownerId: string, viewerId: string, privacy: string, statusId?: string
): Promise<boolean> {
  if (ownerId === viewerId) return true;
  const [blocked, friends, settings] = await Promise.all([
    env.DB.prepare('SELECT 1 FROM blocked_users WHERE (user_id = ? AND blocked_user_id = ?) OR (user_id = ? AND blocked_user_id = ?) LIMIT 1')
      .bind(ownerId, viewerId, viewerId, ownerId).first(),
    areFriends(env, ownerId, viewerId),
    getPrivacySettings(env, ownerId),
  ]);
  const settingAllows = settings.status_visibility === 'everyone' ||
    (settings.status_visibility === 'contacts' && friends);
  if (blocked || !settingAllows) return false;
  // The account-wide setting above is the stricter-of-two gate (everyone = anyone,
  // contacts = accepted friends, nobody = no one). A per-post 'everyone' therefore
  // still shows to whoever that gate allowed — never to nobody, which is what the
  // old `settings.status_visibility === 'everyone'` check did to default accounts.
  if (privacy === 'everyone') return true;
  if (privacy === 'contacts') return friends;
  if (!friends || (privacy !== 'contacts_except' && privacy !== 'only_share_with') || !statusId) return false;
  const audience = await env.DB.prepare(
    'SELECT COUNT(*) AS total, MAX(CASE WHEN user_id = ? THEN 1 ELSE 0 END) AS selected FROM status_audience WHERE status_id = ?'
  ).bind(viewerId, statusId).first<{ total: number; selected: number | null }>();
  if (!audience || audience.total === 0) return false;
  return privacy === 'contacts_except' ? !audience.selected : !!audience.selected;
}
