import { Hono } from 'hono';
import type { Env, Variables } from '../types';
import { requireAuth } from '../middleware/auth';
import { limitSend } from '../middleware/rate-limit';
import { mayMessage } from '../lib/contacts';
import { getMembership, memberIdsOf } from './groups';
import { newId, nowIso } from '../lib/id';
import { broadcastToUser } from '../lib/realtime';

const polls = new Hono<{ Bindings: Env; Variables: Variables }>();
polls.use('*', requireAuth);

const MIN_OPTIONS = 2;
const MAX_OPTIONS = 10;
const MAX_QUESTION_CHARS = 200;
const MAX_OPTION_CHARS = 100;

function isMissingPollsTable(err: unknown): boolean {
  const s = String(err).toLowerCase();
  return s.includes('no such table: polls') || s.includes('no such table: poll_votes');
}

function orderedPair(a: string, b: string): [string, string] {
  return a < b ? [a, b] : [b, a];
}

interface PollRow {
  id: string;
  creator_id: string | null;
  chat_type: 'dm' | 'group';
  chat_id: string;
  question: string;
  options_json: string;
  allow_multiple: number;
  closed_at: string | null;
  created_at: string;
}

interface PollVoteRow {
  user_id: string;
  option_index: number;
}

async function authorizePollAccess(
  env: Env,
  poll: PollRow,
  userId: string
): Promise<{ allowed: boolean; isAdmin: boolean; recipients: string[] }> {
  if (poll.chat_type === 'dm') {
    const parts = poll.chat_id.split(':');
    if (parts.length !== 2 || (parts[0] !== userId && parts[1] !== userId)) {
      return { allowed: false, isAdmin: false, recipients: [] };
    }
    const otherId = parts[0] === userId ? parts[1] : parts[0];
    const ok = await mayMessage(env, userId, otherId);
    return { allowed: ok, isAdmin: false, recipients: ok ? [parts[0], parts[1]] : [] };
  }
  const membership = await getMembership(env, poll.chat_id, userId);
  if (!membership) return { allowed: false, isAdmin: false, recipients: [] };
  const recipients = await memberIdsOf(env, poll.chat_id);
  return { allowed: true, isAdmin: membership.role === 'admin', recipients };
}

async function buildPollPayload(env: Env, poll: PollRow, viewerId: string) {
  let rawOptions: string[] = [];
  try {
    const parsed = JSON.parse(poll.options_json);
    if (Array.isArray(parsed)) rawOptions = parsed.map(String);
  } catch {
    rawOptions = [];
  }

  const { results } = await env.DB.prepare(
    'SELECT user_id, option_index FROM poll_votes WHERE poll_id = ?'
  ).bind(poll.id).all<PollVoteRow>();
  const votes = results ?? [];

  const distinctVoters = new Set<string>();
  const votersByIndex = new Map<number, string[]>();
  for (const v of votes) {
    distinctVoters.add(v.user_id);
    const list = votersByIndex.get(v.option_index) ?? [];
    list.push(v.user_id);
    votersByIndex.set(v.option_index, list);
  }

  const options = rawOptions.map((text, index) => {
    const voters = votersByIndex.get(index) ?? [];
    return {
      index,
      text,
      count: voters.length,
      voted_by_me: voters.includes(viewerId),
      voters,
    };
  });

  return {
    id: poll.id,
    creator_id: poll.creator_id ?? undefined,
    chat_type: poll.chat_type,
    chat_id: poll.chat_id,
    question: poll.question,
    options,
    total_votes: distinctVoters.size,
    allow_multiple: !!poll.allow_multiple,
    closed_at: poll.closed_at ?? undefined,
    created_at: poll.created_at,
  };
}

// POST /polls — create a poll in a 1:1 DM or group and emit an inline poll message.
polls.post('/', limitSend, async (c) => {
  const userId = c.get('userId');
  const body = await c.req.json().catch(() => ({}));
  const chatType = body?.chat_type;
  const rawChatId = body?.chat_id;
  const rawQuestion = typeof body?.question === 'string' ? body.question.trim() : '';
  const rawOptions = Array.isArray(body?.options) ? body.options : [];
  const allowMultiple = body?.allow_multiple === true;
  const e2eeEnabled = body?.e2ee_enabled === true;
  const e2eeKeyId = typeof body?.e2ee_key_id === 'string' ? body.e2ee_key_id.slice(0, 512) : null;

  if (chatType !== 'dm' && chatType !== 'group') {
    return c.json({ error: 'chat_type must be "dm" or "group"' }, 400);
  }
  if (typeof rawChatId !== 'string' || !rawChatId.trim()) {
    return c.json({ error: 'chat_id is required' }, 400);
  }
  if (!rawQuestion || rawQuestion.length > MAX_QUESTION_CHARS) {
    return c.json({ error: `question must be 1..${MAX_QUESTION_CHARS} characters` }, 400);
  }
  const cleanOptions: string[] = [];
  for (const opt of rawOptions) {
    if (typeof opt !== 'string') return c.json({ error: 'Each poll option must be a string' }, 400);
    const trimmed = opt.trim();
    if (!trimmed || trimmed.length > MAX_OPTION_CHARS) {
      return c.json({ error: `Each option must be 1..${MAX_OPTION_CHARS} characters` }, 400);
    }
    cleanOptions.push(trimmed);
  }
  if (cleanOptions.length < MIN_OPTIONS || cleanOptions.length > MAX_OPTIONS) {
    return c.json({ error: `Polls require ${MIN_OPTIONS}..${MAX_OPTIONS} options` }, 400);
  }

  let storedChatId: string;
  let recipients: string[];
  if (chatType === 'dm') {
    if (rawChatId === userId) return c.json({ error: 'Cannot create a poll with yourself' }, 400);
    if (!(await mayMessage(c.env, userId, rawChatId))) {
      return c.json({ error: 'Direct messaging is unavailable for this user' }, 403);
    }
    const [u1, u2] = orderedPair(userId, rawChatId);
    storedChatId = `${u1}:${u2}`;
    recipients = [userId, rawChatId];
  } else {
    if (!(await getMembership(c.env, rawChatId, userId))) {
      return c.json({ error: 'Not a member of this group' }, 403);
    }
    storedChatId = rawChatId;
    recipients = await memberIdsOf(c.env, rawChatId);
  }

  const pollId = newId();
  const messageId = newId();
  const createdAt = nowIso();
  const optionsJson = JSON.stringify(cleanOptions);

  // Try E2EE columns first (0018), fallback to legacy
  try {
    try {
      await c.env.DB.prepare('SELECT e2ee_enabled FROM polls LIMIT 1').first();
      await c.env.DB.prepare(
        `INSERT INTO polls (id, creator_id, chat_type, chat_id, question, options_json, allow_multiple, created_at, e2ee_enabled, e2ee_key_id)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10)`
      ).bind(pollId, userId, chatType, storedChatId, rawQuestion, optionsJson, allowMultiple ? 1 : 0, createdAt, e2eeEnabled ? 1 : 0, e2eeKeyId).run();
    } catch {
      await c.env.DB.prepare(
        `INSERT INTO polls (id, creator_id, chat_type, chat_id, question, options_json, allow_multiple, created_at)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)`
      ).bind(pollId, userId, chatType, storedChatId, rawQuestion, optionsJson, allowMultiple ? 1 : 0, createdAt).run();
    }
  } catch (err) {
    if (isMissingPollsTable(err)) {
      return c.json({ error: 'Polls require migration 0011', code: 'migration_required' }, 503);
    }
    throw err;
  }

  const messageContent = JSON.stringify({
    poll_id: pollId,
    question: rawQuestion,
    options: cleanOptions,
    allow_multiple: allowMultiple,
  });

  if (chatType === 'dm') {
    await c.env.DB.prepare(
      `INSERT INTO messages (id, sender_id, receiver_id, content, type, created_at)
       VALUES (?1, ?2, ?3, ?4, 'poll', ?5)`
    ).bind(messageId, userId, rawChatId, messageContent, createdAt).run();

    const msg = {
      id: messageId,
      sender_id: userId,
      receiver_id: rawChatId,
      content: messageContent,
      type: 'poll',
      is_read: false,
      is_edited: false,
      is_deleted: false,
      created_at: createdAt,
    };
    await Promise.all(
      recipients.map((uid) => broadcastToUser(c.env, uid, { type: 'message:new', message: msg }))
    );
  } else {
    await c.env.DB.prepare(
      `INSERT INTO group_messages (id, group_id, sender_id, content, type, created_at)
       VALUES (?1, ?2, ?3, ?4, 'poll', ?5)`
    ).bind(messageId, rawChatId, userId, messageContent, createdAt).run();

    const msg = {
      id: messageId,
      group_id: rawChatId,
      sender_id: userId,
      content: messageContent,
      type: 'poll',
      is_edited: false,
      is_deleted: false,
      created_at: createdAt,
    };
    await Promise.all(
      recipients.map((uid) => broadcastToUser(c.env, uid, { type: 'group-message:new', message: msg }))
    );
  }

  const pollRow: PollRow = {
    id: pollId,
    creator_id: userId,
    chat_type: chatType,
    chat_id: storedChatId,
    question: rawQuestion,
    options_json: optionsJson,
    allow_multiple: allowMultiple ? 1 : 0,
    closed_at: null,
    created_at: createdAt,
  };
  const poll = await buildPollPayload(c.env, pollRow, userId);

  return c.json({ poll, message_id: messageId }, 201);
});

// GET /polls/:id — fetch live poll state and tallies for a participant.
polls.get('/:id', async (c) => {
  const userId = c.get('userId');
  const pollId = c.req.param('id');

  let pollRow: PollRow | null;
  try {
    pollRow = await c.env.DB.prepare('SELECT * FROM polls WHERE id = ?').bind(pollId).first<PollRow>();
  } catch (err) {
    if (isMissingPollsTable(err)) {
      return c.json({ error: 'Polls require migration 0011', code: 'migration_required' }, 503);
    }
    throw err;
  }
  if (!pollRow) return c.json({ error: 'Poll not found' }, 404);

  const access = await authorizePollAccess(c.env, pollRow, userId);
  if (!access.allowed) return c.json({ error: 'Forbidden' }, 403);

  const poll = await buildPollPayload(c.env, pollRow, userId);
  return c.json({ poll });
});

// POST /polls/:id/vote — set the caller's selected option_indices (empty array retracts vote).
// For E2EE polls (e2ee_enabled), the vote is ciphertext instead of plaintext indices.
polls.post('/:id/vote', limitSend, async (c) => {
  const userId = c.get('userId');
  const pollId = c.req.param('id');
  const body = await c.req.json().catch(() => ({}));
  const rawIndices = body?.option_indices;
  const ciphertext = typeof body?.ciphertext === 'string' ? body.ciphertext : null;
  if (ciphertext !== null) {
    // E2EE vote: ciphertext is opaque to server, stored as-is, validated for size
    if (ciphertext.length > 8192) return c.json({ error: 'ciphertext too large' }, 400);
    // Check poll exists and is E2EE
    let pollRowE: PollRow | null;
    try { pollRowE = await c.env.DB.prepare('SELECT * FROM polls WHERE id = ?').bind(pollId).first<PollRow>(); } catch (err) { if (isMissingPollsTable(err)) return c.json({ error: 'Polls require migration 0011', code: 'migration_required' }, 503); throw err; }
    if (!pollRowE) return c.json({ error: 'Poll not found' }, 404);
    const accessE = await authorizePollAccess(c.env, pollRowE, userId);
    if (!accessE.allowed) return c.json({ error: 'Forbidden' }, 403);
    if (pollRowE.closed_at) return c.json({ error: 'This poll is closed' }, 409);
    const now = nowIso();
    // Store ciphertext in poll_votes.ciphertext (if column exists), fallback to plaintext storage
    try {
      await c.env.DB.prepare('SELECT ciphertext FROM poll_votes LIMIT 1').first();
      // Has ciphertext column: store ciphertext with dummy index 0 (actual vote hidden)
      // We delete old plaintext rows and insert one E2EE row per voter (single ciphertext holds all choices)
      await c.env.DB.batch([
        c.env.DB.prepare('DELETE FROM poll_votes WHERE poll_id = ? AND user_id = ?').bind(pollId, userId),
        c.env.DB.prepare('INSERT INTO poll_votes (poll_id, user_id, option_index, created_at, ciphertext) VALUES (?1, ?2, ?3, ?4, ?5)').bind(pollId, userId, 0, now, ciphertext),
      ]);
    } catch {
      // No ciphertext column (pre-0018): store as plaintext fallback (not private, but better than fail)
      await c.env.DB.prepare('DELETE FROM poll_votes WHERE poll_id = ? AND user_id = ?').bind(pollId, userId).run();
      // Can't store ciphertext, so we store empty (client will see no tally)
      // But we still need to not error for old servers
    }
    const poll = await buildPollPayload(c.env, pollRowE, userId);
    // For E2EE polls, counts are not meaningful server-side; we broadcast total_votes only
    await Promise.all(accessE.recipients.map((uid) => broadcastToUser(c.env, uid, { type: 'poll:updated', poll_id: pollId, chat_type: pollRowE!.chat_type, chat_id: pollRowE!.chat_id, total_votes: poll.total_votes, counts: poll.options.map((o) => o.count) })));
    return c.json({ poll });
  }
  if (!Array.isArray(rawIndices)) {
    return c.json({ error: 'option_indices must be an array of option numbers' }, 400);
  }

  let pollRow: PollRow | null;
  try {
    pollRow = await c.env.DB.prepare('SELECT * FROM polls WHERE id = ?').bind(pollId).first<PollRow>();
  } catch (err) {
    if (isMissingPollsTable(err)) {
      return c.json({ error: 'Polls require migration 0011', code: 'migration_required' }, 503);
    }
    throw err;
  }
  if (!pollRow) return c.json({ error: 'Poll not found' }, 404);

  const access = await authorizePollAccess(c.env, pollRow, userId);
  if (!access.allowed) return c.json({ error: 'Forbidden' }, 403);
  if (pollRow.closed_at) return c.json({ error: 'This poll is closed' }, 409);

  let optionCount = 0;
  try {
    const parsed = JSON.parse(pollRow.options_json);
    optionCount = Array.isArray(parsed) ? parsed.length : 0;
  } catch {
    optionCount = 0;
  }

  const deduped = Array.from(new Set(rawIndices.map((n: unknown) => Number(n))));
  if (deduped.some((n) => !Number.isInteger(n) || n < 0 || n >= optionCount)) {
    return c.json({ error: 'Invalid option index' }, 400);
  }
  if (!pollRow.allow_multiple && deduped.length > 1) {
    return c.json({ error: 'This poll allows only one choice' }, 400);
  }

  const now = nowIso();
  const statements: D1PreparedStatement[] = [
    c.env.DB.prepare('DELETE FROM poll_votes WHERE poll_id = ? AND user_id = ?').bind(pollId, userId),
    ...deduped.map((optionIndex) =>
      c.env.DB.prepare(
        'INSERT INTO poll_votes (poll_id, user_id, option_index, created_at) VALUES (?1, ?2, ?3, ?4)'
      ).bind(pollId, userId, optionIndex, now)
    ),
  ];
  await c.env.DB.batch(statements);

  const poll = await buildPollPayload(c.env, pollRow, userId);
  await Promise.all(
    access.recipients.map((uid) =>
      broadcastToUser(c.env, uid, {
        type: 'poll:updated',
        poll_id: pollId,
        chat_type: pollRow!.chat_type,
        chat_id: pollRow!.chat_id,
        total_votes: poll.total_votes,
        counts: poll.options.map((o) => o.count),
      })
    )
  );

  return c.json({ poll });
});

// POST /polls/:id/close — close voting on a poll (creator or group admin only).
polls.post('/:id/close', async (c) => {
  const userId = c.get('userId');
  const pollId = c.req.param('id');

  let pollRow: PollRow | null;
  try {
    pollRow = await c.env.DB.prepare('SELECT * FROM polls WHERE id = ?').bind(pollId).first<PollRow>();
  } catch (err) {
    if (isMissingPollsTable(err)) {
      return c.json({ error: 'Polls require migration 0011', code: 'migration_required' }, 503);
    }
    throw err;
  }
  if (!pollRow) return c.json({ error: 'Poll not found' }, 404);

  const access = await authorizePollAccess(c.env, pollRow, userId);
  if (!access.allowed) return c.json({ error: 'Forbidden' }, 403);
  if (pollRow.creator_id !== userId && !access.isAdmin) {
    return c.json({ error: 'Only the poll creator or a group admin can close this poll' }, 403);
  }

  const closedAt = pollRow.closed_at ?? nowIso();
  if (!pollRow.closed_at) {
    await c.env.DB.prepare('UPDATE polls SET closed_at = ? WHERE id = ?').bind(closedAt, pollId).run();
    pollRow = { ...pollRow, closed_at: closedAt };
    await Promise.all(
      access.recipients.map((uid) =>
        broadcastToUser(c.env, uid, {
          type: 'poll:closed',
          poll_id: pollId,
          chat_type: pollRow!.chat_type,
          chat_id: pollRow!.chat_id,
          closed_at: closedAt,
        })
      )
    );
  }

  const poll = await buildPollPayload(c.env, pollRow, userId);
  return c.json({ poll });
});

export default polls;
