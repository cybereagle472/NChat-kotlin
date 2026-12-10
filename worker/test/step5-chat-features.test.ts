import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { beforeAll, describe, expect, it } from 'vitest';
import app from '../src/index';
import { runMediaCleanup } from '../src/lib/media-cleanup';
import type { Env } from '../src/types';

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

async function befriend(a: string, b: string) {
  await env.DB.prepare('INSERT INTO friendships (id, user1_id, user2_id) VALUES (?, ?, ?)')
    .bind(crypto.randomUUID(), a, b)
    .run();
}

async function uploadImage(token: string, purpose?: 'status') {
  const form = new FormData();
  form.append('file', new Blob([new Uint8Array([0xff, 0xd8, 0xff, 0xd9])], { type: 'image/jpeg' }), 'pic.jpg');
  if (purpose) form.append('purpose', purpose);
  form.append('type', 'image');
  const res = await SELF.fetch('https://example.test/media/upload', {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'CF-Connecting-IP': ip() },
    body: form,
  });
  expect(res.status).toBe(201);
  return (await res.json()) as { url: string; key: string };
}

beforeAll(async () => {
  await applyD1Migrations(env.DB, env.TEST_MIGRATIONS);
});

describe('Step 5: Disappearing Messages', () => {
  it('sets disappearing timer, stamps expires_at, filters expired messages, and cleans them up in cron', async () => {
    const [alice, bob, stranger] = await Promise.all([signup('alice'), signup('bob'), signup('stranger')]);
    await befriend(alice.id, bob.id);

    // Default timer is 0 (Off).
    const initial = await SELF.fetch(`https://example.test/messages/disappearing/${bob.id}`, {
      headers: { Authorization: `Bearer ${alice.token}` },
    });
    expect(initial.status).toBe(200);
    expect(((await initial.json()) as { ttl_seconds: number }).ttl_seconds).toBe(0);

    // Invalid TTL rejected with 400; stranger rejected with 403.
    const badTtl = await SELF.fetch(`https://example.test/messages/disappearing/${bob.id}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}` },
      body: JSON.stringify({ ttl_seconds: 999 }),
    });
    expect(badTtl.status).toBe(400);

    const forbidden = await SELF.fetch(`https://example.test/messages/disappearing/${bob.id}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${stranger.token}` },
      body: JSON.stringify({ ttl_seconds: 86400 }),
    });
    expect(forbidden.status).toBe(403);

    // Enable 24h disappearing messages.
    const enable = await SELF.fetch(`https://example.test/messages/disappearing/${bob.id}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}` },
      body: JSON.stringify({ ttl_seconds: 86400 }),
    });
    expect(enable.status).toBe(200);
    const enableBody = (await enable.json()) as { ttl_seconds: number; updated_by: string };
    expect(enableBody.ttl_seconds).toBe(86400);
    expect(enableBody.updated_by).toBe(alice.id);

    // Peer sees the same timer regardless of user ID ordering.
    const bobView = await SELF.fetch(`https://example.test/messages/disappearing/${alice.id}`, {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(bobView.status).toBe(200);
    expect(((await bobView.json()) as { ttl_seconds: number }).ttl_seconds).toBe(86400);

    // Sending a message now stamps expires_at ~24h ahead.
    const sendRes = await SELF.fetch('https://example.test/messages', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${alice.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({ receiver_id: bob.id, content: 'Vanishes tomorrow', type: 'text' }),
    });
    expect(sendRes.status).toBe(201);
    const { message } = (await sendRes.json()) as { message: { id: string; expires_at?: string } };
    expect(message.expires_at).toBeTruthy();

    // Simulate expiry by backdating expires_at.
    await env.DB.prepare('UPDATE messages SET expires_at = ? WHERE id = ?')
      .bind('2020-01-01T00:00:00.000Z', message.id)
      .run();

    // Expired message is immediately hidden from history AND chat list.
    const history = await SELF.fetch(`https://example.test/messages/with/${alice.id}`, {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(history.status).toBe(200);
    const histBody = (await history.json()) as { messages: Array<{ id: string }> };
    expect(histBody.messages.find((m) => m.id === message.id)).toBeUndefined();

    const chatsRes = await SELF.fetch('https://example.test/messages/chats', {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    const chatsBody = (await chatsRes.json()) as {
      chats: Array<{ user_id: string; lastMessage?: { id: string }; unreadCount: number }>;
    };
    const aliceChat = chatsBody.chats.find((c) => c.user_id === alice.id);
    expect(aliceChat?.lastMessage).toBeUndefined();
    expect(aliceChat?.unreadCount).toBe(0);

    // Daily cleanup purges expired messages from D1.
    const cleanup = await runMediaCleanup(env);
    expect(cleanup.ok).toBe(true);
    if (cleanup.ok) {
      expect(cleanup.expiredMessagesDeleted).toBeGreaterThanOrEqual(1);
    }
    const stillThere = await env.DB.prepare('SELECT id FROM messages WHERE id = ?').bind(message.id).first();
    expect(stillThere).toBeNull();
  });
});

describe('Status audience validation', () => {
  it('accepts only the supported per-update audience values', async () => {
    const owner = await signup('status-audience');
    const invalid = await SELF.fetch('https://example.test/status', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${owner.token}`, 'CF-Connecting-IP': ip() },
      body: JSON.stringify({ content_type: 'text', text_content: 'Not posted', privacy: 'selected_contacts' }),
    });
    expect(invalid.status).toBe(400);

    const valid = await SELF.fetch('https://example.test/status', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${owner.token}`, 'CF-Connecting-IP': ip() },
      body: JSON.stringify({ content_type: 'text', text_content: 'Friends only', privacy: 'contacts' }),
    });
    expect(valid.status).toBe(201);
    const { status } = await valid.json() as { status: { privacy: string } };
    expect(status.privacy).toBe('contacts');
  });
});

describe('Step 5: View-Once Photos & Videos', () => {
  it('consumes the full-size asset as well when the thumbnail is the first URL fetched', async () => {
    const [alice, bob] = await Promise.all([signup('alice'), signup('bob')]);
    await befriend(alice.id, bob.id);
    const media = await uploadImage(alice.token);
    const thumbnail = await uploadImage(alice.token);
    const sent = await SELF.fetch('https://example.test/messages', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}`, 'CF-Connecting-IP': ip() },
      body: JSON.stringify({
        receiver_id: bob.id, content: '', type: 'image', media_url: media.url,
        thumbnail_url: thumbnail.url, view_once: true,
      }),
    });
    expect(sent.status).toBe(201);

    const first = await SELF.fetch(`https://example.test/media/file/${thumbnail.key}`, {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(first.status).toBe(200);
    await first.arrayBuffer();
    expect(await env.MEDIA.head(thumbnail.key)).toBeNull();
    expect(await env.MEDIA.head(media.key)).toBeNull();
    const remainingAttachments = await env.DB.prepare('SELECT file_path FROM media_attachments WHERE file_path IN (?, ?)')
      .bind(thumbnail.key, media.key).all();
    expect(remainingAttachments.results).toHaveLength(0);

    const replayFullSize = await SELF.fetch(`https://example.test/media/file/${media.key}`, {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(replayFullSize.status).toBe(404);
  });

  it('never grants an uploader direct access to an orphaned status asset', async () => {
    const owner = await signup('status-owner');
    const uploaded = await uploadImage(owner.token, 'status');
    const posted = await SELF.fetch('https://example.test/status', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${owner.token}`, 'CF-Connecting-IP': ip() },
      body: JSON.stringify({ content_type: 'image', content_url: uploaded.url, privacy: 'contacts' }),
    });
    expect(posted.status).toBe(201);
    const { status } = await posted.json() as { status: { id: string } };

    const liveRead = await SELF.fetch(`https://example.test/media/file/${uploaded.key}`, {
      headers: { Authorization: `Bearer ${owner.token}` },
    });
    expect(liveRead.status).toBe(200);
    await liveRead.arrayBuffer();

    // Model the failure window where the status row is gone but R2/attachment
    // cleanup did not complete. Authorization must fail closed independently.
    await env.DB.prepare('DELETE FROM statuses WHERE id = ?').bind(status.id).run();
    expect(await env.MEDIA.head(uploaded.key)).not.toBeNull();
    expect(await env.DB.prepare('SELECT 1 FROM media_attachments WHERE file_path = ?').bind(uploaded.key).first()).not.toBeNull();
    const orphanRead = await SELF.fetch(`https://example.test/media/file/${uploaded.key}`, {
      headers: { Authorization: `Bearer ${owner.token}` },
    });
    expect(orphanRead.status).toBe(404);
  });

  it('allows recipient to open once, wipes DB media + R2 blob, and rejects sender or second open', async () => {
    const [alice, bob, stranger] = await Promise.all([signup('alice'), signup('bob'), signup('stranger')]);
    await befriend(alice.id, bob.id);

    // Plain text cannot be view-once.
    const badText = await SELF.fetch('https://example.test/messages', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${alice.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({ receiver_id: bob.id, content: 'Nope', type: 'text', view_once: true }),
    });
    expect(badText.status).toBe(400);

    // Upload image & send as view-once.
    const uploaded = await uploadImage(alice.token);
    expect(await env.MEDIA.head(uploaded.key)).not.toBeNull();

    const sent = await SELF.fetch('https://example.test/messages', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${alice.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({
        receiver_id: bob.id,
        content: 'Secret pic',
        type: 'image',
        media_url: uploaded.url,
        view_once: true,
      }),
    });
    expect(sent.status).toBe(201);
    const { message } = (await sent.json()) as {
      message: { id: string; view_once?: boolean; viewed_at?: string; media_url?: string };
    };
    expect(message.view_once).toBe(true);
    expect(message.viewed_at).toBeUndefined();
    expect(message.media_url).toBe(uploaded.url);

    // The same R2 object cannot be given a second, durable message reference
    // that would keep it alive after this one-time message is consumed.
    const reuse = await SELF.fetch('https://example.test/messages', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}`, 'CF-Connecting-IP': ip() },
      body: JSON.stringify({ receiver_id: bob.id, content: 'Reuse attempt', type: 'image', media_url: uploaded.url }),
    });
    expect(reuse.status).toBe(403);

    // Sender cannot open their own view-once media (403); stranger gets 404.
    const senderOpen = await SELF.fetch(`https://example.test/messages/${message.id}/view-once`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${alice.token}` },
    });
    expect(senderOpen.status).toBe(403);

    const strangerOpen = await SELF.fetch(`https://example.test/messages/${message.id}/view-once`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${stranger.token}` },
    });
    expect(strangerOpen.status).toBe(404);

    // The media URL itself is single-use and recipient-only: the first authorized
    // read claims it, strips message URLs, revokes the sealed audience, and deletes R2.
    const senderRead = await SELF.fetch(`https://example.test/media/file/${uploaded.key}`, {
      headers: { Authorization: `Bearer ${alice.token}` },
    });
    expect(senderRead.status).toBe(404);
    const firstRead = await SELF.fetch(`https://example.test/media/file/${uploaded.key}`, {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(firstRead.status).toBe(200);
    expect(new Uint8Array(await firstRead.arrayBuffer())).toEqual(new Uint8Array([0xff, 0xd8, 0xff, 0xd9]));
    const replay = await SELF.fetch(`https://example.test/media/file/${uploaded.key}`, {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(replay.status).toBe(404);

    // App confirms its successful local copy; endpoint is now an idempotent acknowledgement.
    const bobOpen = await SELF.fetch(`https://example.test/messages/${message.id}/view-once`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${bob.token}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ downloaded: true }),
    });
    expect(bobOpen.status).toBe(200);
    const openedBody = (await bobOpen.json()) as { ok: boolean; viewed_at: string };
    expect(openedBody.ok).toBe(true);
    expect(openedBody.viewed_at).toBeTruthy();

    // R2 object is wiped!
    expect(await env.MEDIA.head(uploaded.key)).toBeNull();

    // Second open returns 410 Gone!
    const secondOpen = await SELF.fetch(`https://example.test/messages/${message.id}/view-once`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(secondOpen.status).toBe(410);

    // History returns view_once=true, viewed_at set, media_url stripped.
    const history = await SELF.fetch(`https://example.test/messages/with/${alice.id}`, {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    const histBody = (await history.json()) as {
      messages: Array<{ id: string; view_once?: boolean; viewed_at?: string; media_url?: string }>;
    };
    const found = histBody.messages.find((m) => m.id === message.id);
    expect(found?.view_once).toBe(true);
    expect(found?.viewed_at).toBeTruthy();
    expect(found?.media_url).toBeUndefined();
  });
});

describe('Step 5: Polls (DMs and Groups)', () => {
  it('creates DM poll, emits inline poll message, enforces single-choice voting, and closes poll', async () => {
    const [alice, bob, stranger] = await Promise.all([signup('alice'), signup('bob'), signup('stranger')]);
    await befriend(alice.id, bob.id);

    // Reject <2 options.
    const bad = await SELF.fetch('https://example.test/polls', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${alice.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({ chat_type: 'dm', chat_id: bob.id, question: 'Lunch?', options: ['Pizza'] }),
    });
    expect(bad.status).toBe(400);

    // Create single-choice DM poll.
    const createRes = await SELF.fetch('https://example.test/polls', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${alice.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({
        chat_type: 'dm',
        chat_id: bob.id,
        question: 'Dinner tonight?',
        options: ['Biryani', 'Burgers', 'Sushi'],
        allow_multiple: false,
      }),
    });
    expect(createRes.status).toBe(201);
    const created = (await createRes.json()) as {
      poll: { id: string; question: string; options: Array<{ text: string; count: number }> };
      message_id: string;
    };
    expect(created.poll.question).toBe('Dinner tonight?');
    expect(created.poll.options).toHaveLength(3);

    // Inline poll message appears in DM history.
    const dmHistory = await SELF.fetch(`https://example.test/messages/with/${alice.id}`, {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    const dmMsgs = ((await dmHistory.json()) as { messages: Array<{ id: string; type: string }> }).messages;
    expect(dmMsgs.find((m) => m.id === created.message_id)?.type).toBe('poll');

    // Stranger cannot view or vote.
    expect(
      (await SELF.fetch(`https://example.test/polls/${created.poll.id}`, {
        headers: { Authorization: `Bearer ${stranger.token}` },
      })).status
    ).toBe(403);

    // Single-choice rejects multiple options.
    const multiReject = await SELF.fetch(`https://example.test/polls/${created.poll.id}/vote`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${bob.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({ option_indices: [0, 1] }),
    });
    expect(multiReject.status).toBe(400);

    // Bob votes option 0, Alice votes option 2, then Bob switches to option 2.
    const v1 = await SELF.fetch(`https://example.test/polls/${created.poll.id}/vote`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${bob.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({ option_indices: [0] }),
    });
    expect(v1.status).toBe(200);
    expect(((await v1.json()) as { poll: { total_votes: number; options: Array<{ count: number; voted_by_me: boolean }> } }).poll.options[0]).toMatchObject({
      count: 1,
      voted_by_me: true,
    });

    await SELF.fetch(`https://example.test/polls/${created.poll.id}/vote`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${alice.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({ option_indices: [2] }),
    });

    const vSwitch = await SELF.fetch(`https://example.test/polls/${created.poll.id}/vote`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${bob.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({ option_indices: [2] }),
    });
    const switched = (await vSwitch.json()) as {
      poll: { total_votes: number; options: Array<{ count: number }> };
    };
    expect(switched.poll.total_votes).toBe(2);
    expect(switched.poll.options[0].count).toBe(0);
    expect(switched.poll.options[2].count).toBe(2);

    // Non-creator cannot close a DM poll.
    const bobClose = await SELF.fetch(`https://example.test/polls/${created.poll.id}/close`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(bobClose.status).toBe(403);

    // Creator closes poll -> further votes return 409.
    const aliceClose = await SELF.fetch(`https://example.test/polls/${created.poll.id}/close`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${alice.token}` },
    });
    expect(aliceClose.status).toBe(200);
    expect(((await aliceClose.json()) as { poll: { closed_at?: string } }).poll.closed_at).toBeTruthy();

    const afterClose = await SELF.fetch(`https://example.test/polls/${created.poll.id}/vote`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${bob.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({ option_indices: [1] }),
    });
    expect(afterClose.status).toBe(409);
  });

  it('supports multi-choice polls inside groups and lets group admins close them', async () => {
    const [admin, member] = await Promise.all([signup('admin'), signup('member')]);
    await befriend(admin.id, member.id);

    const groupRes = await SELF.fetch('https://example.test/groups', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${admin.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({ name: 'Weekend Trip', memberIds: [member.id] }),
    });
    expect(groupRes.status).toBe(201);
    const { group } = (await groupRes.json()) as { group: { id: string } };

    // Member creates multi-choice poll.
    const pollRes = await SELF.fetch('https://example.test/polls', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${member.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({
        chat_type: 'group',
        chat_id: group.id,
        question: 'Which days work?',
        options: ['Friday', 'Saturday', 'Sunday'],
        allow_multiple: true,
      }),
    });
    expect(pollRes.status).toBe(201);
    const { poll } = (await pollRes.json()) as { poll: { id: string; allow_multiple: boolean } };
    expect(poll.allow_multiple).toBe(true);

    // Admin votes for multiple days (Saturday + Sunday).
    const voteRes = await SELF.fetch(`https://example.test/polls/${poll.id}/vote`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${admin.token}`,
        'CF-Connecting-IP': ip(),
      },
      body: JSON.stringify({ option_indices: [1, 2] }),
    });
    expect(voteRes.status).toBe(200);
    const voted = (await voteRes.json()) as {
      poll: { total_votes: number; options: Array<{ count: number; voted_by_me: boolean }> };
    };
    expect(voted.poll.total_votes).toBe(1);
    expect(voted.poll.options[1].count).toBe(1);
    expect(voted.poll.options[2].count).toBe(1);

    // Group admin can close a member's poll.
    const closeRes = await SELF.fetch(`https://example.test/polls/${poll.id}/close`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${admin.token}` },
    });
    expect(closeRes.status).toBe(200);
  });
});

describe('WP-02 view-once live-reference safety', () => {
  async function sendImage(sender: { id: string; token: string }, receiverId: string, url: string, viewOnce: boolean) {
    const res = await SELF.fetch('https://example.test/messages', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${sender.token}`, 'CF-Connecting-IP': ip() },
      body: JSON.stringify({ receiver_id: receiverId, content: '', type: 'image', media_url: url, view_once: viewOnce }),
    });
    expect(res.status).toBe(201);
    return ((await res.json()) as { message: { id: string } }).message.id;
  }

  it('keeps an upload readable when an earlier normal message still references it (GET consume and ack consume)', async () => {
    const [alice, bob] = await Promise.all([signup('vo-share-a'), signup('vo-share-b')]);
    await befriend(alice.id, bob.id);

    // Pair 1: consumed by first GET of the media URL.
    const pic = await uploadImage(alice.token);
    await sendImage(alice, bob.id, pic.url, false);
    const voGetId = await sendImage(alice, bob.id, pic.url, true);
    const first = await SELF.fetch(`https://example.test/media/file/${pic.key}`, {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(first.status).toBe(200);
    await first.arrayBuffer();
    const replayAck = await SELF.fetch(`https://example.test/messages/${voGetId}/view-once`, {
      method: 'POST', headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(replayAck.status).toBe(410);
    const normalRead = await SELF.fetch(`https://example.test/media/file/${pic.key}`, {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(normalRead.status).toBe(200);
    expect(new Uint8Array(await normalRead.arrayBuffer())).toEqual(new Uint8Array([0xff, 0xd8, 0xff, 0xd9]));
    expect(await env.MEDIA.head(pic.key)).not.toBeNull();

    // Pair 2: consumed through the explicit ack endpoint first.
    const pic2 = await uploadImage(alice.token);
    await sendImage(alice, bob.id, pic2.url, false);
    const voAckId = await sendImage(alice, bob.id, pic2.url, true);
    const ack = await SELF.fetch(`https://example.test/messages/${voAckId}/view-once`, {
      method: 'POST', headers: { Authorization: `Bearer ${bob.token}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ downloaded: true }),
    });
    expect(ack.status).toBe(200);
    expect(await env.MEDIA.head(pic2.key)).not.toBeNull();
    const normalRead2 = await SELF.fetch(`https://example.test/media/file/${pic2.key}`, {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(normalRead2.status).toBe(200);
    await normalRead2.arrayBuffer();
  });

  it('fails closed on R2 deletion when the post-claim liveness check errors', async () => {
    const [alice, bob] = await Promise.all([signup('vo-err-a'), signup('vo-err-b')]);
    await befriend(alice.id, bob.id);
    const pic = await uploadImage(alice.token);
    const voId = await sendImage(alice, bob.id, pic.url, true);

    let claimCommitted = false;
    const real = new WeakMap<object, D1PreparedStatement>();
    const wrap = (stmt: D1PreparedStatement, sql: string): D1PreparedStatement => {
      const w: Partial<D1PreparedStatement> = {
        bind: (...args: unknown[]) => {
          const bound = stmt.bind(...args);
          const next = wrap(bound, sql);
          real.set(next, bound);
          return next;
        },
        run: () => (real.get(w as object) ?? stmt).run(),
        first: <T = unknown>(col?: string) => {
          const s = real.get(w as object) ?? stmt;
          return (col === undefined ? s.first<T>() : s.first<T>(col)) as Promise<T>;
        },
        all: async <T = unknown>() => {
          if (claimCommitted && /FROM messages[\s\S]*instr/i.test(sql)) throw new Error('injected liveness outage');
          return (real.get(w as object) ?? stmt).all<T>();
        },
        raw: <T = unknown>() => (real.get(w as object) ?? stmt).raw<T>(),
      };
      real.set(w as object, stmt);
      return w as D1PreparedStatement;
    };
    const flakyEnv = {
      ...env,
      DB: {
        prepare: (sql: string) => wrap(env.DB.prepare(sql), sql),
        batch: async (stmts: D1PreparedStatement[]) => {
          const out = await env.DB.batch(stmts.map((s) => real.get(s) ?? s));
          claimCommitted = true;
          return out;
        },
        exec: (sql: string) => env.DB.exec(sql),
        dump: () => env.DB.dump(),
      },
    } as unknown as Env;

    const ack = await app.request(`https://example.test/messages/${voId}/view-once`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${bob.token}`, 'Content-Type': 'application/json', 'CF-Connecting-IP': ip() },
      body: JSON.stringify({ downloaded: true }),
    }, flakyEnv);
    expect(ack.status).toBe(200);
    const claimed = await env.DB.prepare('SELECT viewed_at, media_url FROM messages WHERE id = ?')
      .bind(voId).first<{ viewed_at: string | null; media_url: string | null }>();
    expect(claimed?.viewed_at).toBeTruthy();
    expect(claimed?.media_url).toBeNull();
    // Claim succeeded, but an unreadable liveness check must never be read as "no references".
    expect(await env.MEDIA.head(pic.key)).not.toBeNull();
  });
});
