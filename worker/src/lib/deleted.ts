import type { Env } from '../types';

/**
 * Deleted accounts.
 *
 * A deletion keeps a scrubbed `users` row (see `POST /auth/delete-account`), because other people's
 * conversations point at it — deleting your account must not delete somebody else's history. These
 * two helpers are how the rest of the backend tells "gone" apart from "never existed", which are
 * two different sentences to show the person who was talking to them.
 *
 * Both are tolerant of a database where the marker table has not been created yet: the answer is
 * "no" rather than a 500 on every profile request.
 */

export async function isDeletedAccount(env: Env, userId: string): Promise<boolean> {
  if (!userId) return false;
  const row = await env.DB.prepare('SELECT 1 AS gone FROM deleted_accounts WHERE user_id = ?')
    .bind(userId)
    .first<{ gone: number }>()
    .catch(() => null);
  return !!row;
}

/** The subset of [ids] that has been deleted, in one query. */
export async function deletedAmong(env: Env, ids: string[]): Promise<Set<string>> {
  const unique = [...new Set(ids.filter(Boolean))];
  if (unique.length === 0) return new Set();
  const placeholders = unique.map((_, index) => `?${index + 1}`).join(', ');
  const rows = await env.DB.prepare(
    `SELECT user_id FROM deleted_accounts WHERE user_id IN (${placeholders})`
  )
    .bind(...unique)
    .all<{ user_id: string }>()
    .catch(() => null);
  return new Set((rows?.results ?? []).map((row) => row.user_id));
}
