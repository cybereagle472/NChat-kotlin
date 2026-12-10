import { applyD1Migrations, env, SELF } from 'cloudflare:test';
import { beforeEach, describe, expect, it } from 'vitest';

const ip = () => `2001:db8:${crypto.randomUUID().slice(0, 4)}::1`;

async function signup(name: string, password = 'password123', userAgent = 'NChat-Android/1.0.78') {
  const email = `${name}-${crypto.randomUUID()}@example.test`;
  const res = await SELF.fetch('https://example.test/auth/signup', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'CF-Connecting-IP': ip(),
      'User-Agent': userAgent,
    },
    body: JSON.stringify({ email, password, full_name: name }),
  });
  expect(res.status).toBe(201);
  const body = (await res.json()) as {
    user: { id: string; email: string };
    access_token: string;
    refresh_token: string;
  };
  return { id: body.user.id, email, token: body.access_token, refresh: body.refresh_token };
}

async function login(email: string, password: string, userAgent = 'NChat-Android/1.0.78') {
  const res = await SELF.fetch('https://example.test/auth/login', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'CF-Connecting-IP': ip(),
      'User-Agent': userAgent,
    },
    body: JSON.stringify({ email, password }),
  });
  return res;
}

beforeEach(async () => {
  await applyD1Migrations(env.DB, env.TEST_MIGRATIONS);
});

describe('account safety lifecycle', () => {
  it('changes password, rotates credentials, and revokes all prior sessions', async () => {
    const alice = await signup('alice', 'old-secret-1', 'Pixel 8 / NChat');
    const secondLogin = await login(alice.email, 'old-secret-1', 'Galaxy S24 / NChat');
    expect(secondLogin.status).toBe(200);
    const second = (await secondLogin.json()) as { access_token: string; refresh_token: string };

    // Wrong current password is rejected.
    const bad = await SELF.fetch('https://example.test/auth/change-password', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}` },
      body: JSON.stringify({ current_password: 'wrong-password', new_password: 'new-secret-2' }),
    });
    expect(bad.status).toBe(401);

    // Too-short new password is rejected.
    const short = await SELF.fetch('https://example.test/auth/change-password', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}` },
      body: JSON.stringify({ current_password: 'old-secret-1', new_password: '123' }),
    });
    expect(short.status).toBe(400);

    // Valid password change returns fresh tokens and kills old sessions.
    const ok = await SELF.fetch('https://example.test/auth/change-password', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${alice.token}`,
        'User-Agent': 'Pixel 8 / NChat',
      },
      body: JSON.stringify({ current_password: 'old-secret-1', new_password: 'new-secret-2' }),
    });
    expect(ok.status).toBe(200);
    const rotated = (await ok.json()) as { success: boolean; access_token: string; refresh_token: string };
    expect(rotated.success).toBe(true);
    expect(rotated.access_token).toBeTruthy();
    expect(rotated.refresh_token).toBeTruthy();

    // Both prior refresh tokens are now revoked.
    for (const oldRefresh of [alice.refresh, second.refresh_token]) {
      const r = await SELF.fetch('https://example.test/auth/refresh', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ refresh_token: oldRefresh }),
      });
      expect(r.status).toBe(401);
    }

    // Old password cannot sign in; new password can.
    expect((await login(alice.email, 'old-secret-1')).status).toBe(401);
    expect((await login(alice.email, 'new-secret-2')).status).toBe(200);
  });

  it('lists active sessions with user_agent, marks current, and revokes single or other sessions', async () => {
    const alice = await signup('alice', 'password123', 'Device One');
    const bob = await signup('bob', 'password123', 'Bob Device');
    const l2 = await (await login(alice.email, 'password123', 'Device Two')).json() as { refresh_token: string };
    const l3 = await (await login(alice.email, 'password123', 'Device Three')).json() as { refresh_token: string };

    // POST /auth/sessions marks only the matching refresh token as is_current.
    const listRes = await SELF.fetch('https://example.test/auth/sessions', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}` },
      body: JSON.stringify({ refresh_token: alice.refresh }),
    });
    expect(listRes.status).toBe(200);
    const { sessions } = (await listRes.json()) as {
      sessions: Array<{ id: string; user_agent: string | null; is_current: boolean }>;
    };
    expect(sessions).toHaveLength(3);
    expect(sessions.filter((s) => s.is_current)).toHaveLength(1);
    expect(sessions.find((s) => s.is_current)?.user_agent).toBe('Device One');

    // Bob cannot delete Alice's session.
    const otherSession = sessions.find((s) => !s.is_current)!;
    const bobDel = await SELF.fetch(`https://example.test/auth/sessions/${otherSession.id}`, {
      method: 'DELETE',
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(bobDel.status).toBe(404);

    // Alice deletes one specific session.
    const aliceDel = await SELF.fetch(`https://example.test/auth/sessions/${otherSession.id}`, {
      method: 'DELETE',
      headers: { Authorization: `Bearer ${alice.token}` },
    });
    expect(aliceDel.status).toBe(200);

    // Alice revokes all remaining other sessions while keeping her current one.
    const revokeOthers = await SELF.fetch('https://example.test/auth/sessions/revoke-others', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}` },
      body: JSON.stringify({ refresh_token: alice.refresh }),
    });
    expect(revokeOthers.status).toBe(200);
    expect(await revokeOthers.json()).toEqual({ success: true, revoked: 1 });

    // Both l2 and l3 refresh tokens fail now, while alice.refresh still refreshes cleanly.
    for (const stale of [l2.refresh_token, l3.refresh_token]) {
      const r = await SELF.fetch('https://example.test/auth/refresh', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ refresh_token: stale }),
      });
      expect(r.status).toBe(401);
    }
    const stillAlive = await SELF.fetch('https://example.test/auth/refresh', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refresh_token: alice.refresh }),
    });
    expect(stillAlive.status).toBe(200);
  });

  it('tombstones an account, keeps the history of the people who knew them, transfers shared groups, and removes owned R2 media', async () => {
    const [alice, bob] = await Promise.all([signup('alice', 'delete-me-1'), signup('bob', 'bob-pass-1')]);
    await env.DB.prepare('INSERT INTO friendships (id, user1_id, user2_id) VALUES (?, ?, ?)')
      .bind(crypto.randomUUID(), alice.id, bob.id)
      .run();

    // Direct message + uploaded R2 media attachment.
    const form = new FormData();
    form.set('file', new File(['hello-bytes'], 'note.txt', { type: 'text/plain' }));
    const uploadRes = await SELF.fetch('https://example.test/media/upload', {
      method: 'POST',
      headers: { Authorization: `Bearer ${alice.token}`, 'CF-Connecting-IP': ip() },
      body: form,
    });
    expect(uploadRes.status).toBe(201);
    const uploaded = (await uploadRes.json()) as { key: string; url: string };
    expect(await env.MEDIA.head(uploaded.key)).not.toBeNull();

    await SELF.fetch('https://example.test/messages', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}`, 'CF-Connecting-IP': ip() },
      body: JSON.stringify({ receiver_id: bob.id, content: 'Bye soon', type: 'text' }),
    });

    // Shared group created by Alice with Bob as a member + a group message + a group call.
    const sharedGroupId = crypto.randomUUID();
    const soloGroupId = crypto.randomUUID();
    const callId = crypto.randomUUID();
    const groupCallId = crypto.randomUUID();
    const bobStatusId = crypto.randomUUID();
    await env.DB.batch([
      env.DB.prepare('INSERT INTO groups (id, name, created_by) VALUES (?, ?, ?)').bind(sharedGroupId, 'Shared', alice.id),
      env.DB.prepare("INSERT INTO group_members (id, group_id, user_id, role) VALUES (?, ?, ?, 'admin')").bind(crypto.randomUUID(), sharedGroupId, alice.id),
      env.DB.prepare("INSERT INTO group_members (id, group_id, user_id, role) VALUES (?, ?, ?, 'member')").bind(crypto.randomUUID(), sharedGroupId, bob.id),
      env.DB.prepare('INSERT INTO group_messages (id, group_id, sender_id, content) VALUES (?, ?, ?, ?)').bind(crypto.randomUUID(), sharedGroupId, alice.id, 'From Alice'),
      env.DB.prepare('INSERT INTO groups (id, name, created_by) VALUES (?, ?, ?)').bind(soloGroupId, 'Solo', alice.id),
      env.DB.prepare("INSERT INTO group_members (id, group_id, user_id, role) VALUES (?, ?, ?, 'admin')").bind(crypto.randomUUID(), soloGroupId, alice.id),
      env.DB.prepare('INSERT INTO calls (id, caller_id, receiver_id, call_type, status) VALUES (?, ?, ?, ?, ?)').bind(callId, alice.id, bob.id, 'audio', 'ended'),
      env.DB.prepare("INSERT INTO group_calls (id, group_id, caller_id, call_type, status, created_at) VALUES (?, ?, ?, ?, ?, datetime('now'))").bind(groupCallId, sharedGroupId, alice.id, 'audio', 'ended'),
      env.DB.prepare('INSERT INTO group_call_participants (call_id, user_id) VALUES (?, ?)').bind(groupCallId, alice.id),
      env.DB.prepare('INSERT INTO group_call_participants (call_id, user_id) VALUES (?, ?)').bind(groupCallId, bob.id),
      env.DB.prepare("INSERT INTO statuses (id, user_id, content_type, text_content, expires_at) VALUES (?, ?, 'text', ?, datetime('now', '+1 day'))").bind(bobStatusId, bob.id, 'Bob status'),
      env.DB.prepare('INSERT INTO status_views (id, status_id, viewer_id) VALUES (?, ?, ?)').bind(crypto.randomUUID(), bobStatusId, alice.id),
      env.DB.prepare("INSERT INTO notifications (id, user_id, actor_id, type, payload) VALUES (?, ?, ?, 'message', '{}')").bind(crypto.randomUUID(), bob.id, alice.id),
    ]);

    // Wrong password must fail without deleting anything.
    const wrong = await SELF.fetch('https://example.test/auth/delete-account', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}` },
      body: JSON.stringify({ password: 'not-my-password' }),
    });
    expect(wrong.status).toBe(401);

    // Correct password deletes account completely.
    const deleted = await SELF.fetch('https://example.test/auth/delete-account', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}` },
      body: JSON.stringify({ password: 'delete-me-1' }),
    });
    expect(deleted.status).toBe(200);
    expect(await deleted.json()).toEqual({ success: true });

    // The account is a tombstone: the row stays so a friend's conversation still resolves, but
    // nothing personal is left in it and there is no way back in (owner, 2026-12-03).
    const tombstone = await env.DB
      .prepare('SELECT full_name, username, avatar_url, bio, email FROM users WHERE id = ?')
      .bind(alice.id)
      .first<{ full_name: string; username: string | null; avatar_url: string | null; bio: string | null; email: string }>();
    expect(tombstone?.full_name).toBe('Deleted account');
    expect(tombstone?.username).toBeNull();
    expect(tombstone?.avatar_url).toBeNull();
    expect(tombstone?.bio).toBeNull();
    expect(tombstone?.email).not.toBe(alice.email);
    expect(
      await env.DB.prepare('SELECT 1 AS gone FROM deleted_accounts WHERE user_id = ?').bind(alice.id).first()
    ).not.toBeNull();

    // Everything that could act as Alice is gone.
    expect(await env.DB.prepare('SELECT id FROM sessions WHERE user_id = ?').bind(alice.id).first()).toBeNull();
    expect(await env.DB.prepare('SELECT user_id FROM user_crypto_keys WHERE user_id = ?').bind(alice.id).first()).toBeNull();
    expect(await env.DB.prepare('SELECT id FROM statuses WHERE user_id = ?').bind(alice.id).first()).toBeNull();

    // Her own solo group and her upload go.
    expect(await env.DB.prepare('SELECT id FROM groups WHERE id = ?').bind(soloGroupId).first()).toBeNull();
    expect(await env.MEDIA.head(uploaded.key)).toBeNull();

    // But the message she sent Bob survives: deleting your account must not delete somebody
    // else's history with you.
    const kept = await env.DB
      .prepare('SELECT content FROM messages WHERE sender_id = ? AND receiver_id = ?')
      .bind(alice.id, bob.id)
      .first<{ content: string }>();
    expect(kept?.content).toBe('Bye soon');

    // Shared group survived and ownership transferred to Bob as admin.
    const sharedGroup = await env.DB.prepare('SELECT created_by FROM groups WHERE id = ?').bind(sharedGroupId).first<{ created_by: string }>();
    expect(sharedGroup?.created_by).toBe(bob.id);
    const bobRole = await env.DB.prepare('SELECT role FROM group_members WHERE group_id = ? AND user_id = ?')
      .bind(sharedGroupId, bob.id)
      .first<{ role: string }>();
    expect(bobRole?.role).toBe('admin');

    // Notification for Bob kept intact with actor_id cleared.
    const notif = await env.DB.prepare('SELECT actor_id FROM notifications WHERE user_id = ?').bind(bob.id).first<{ actor_id: string | null }>();
    expect(notif?.actor_id).toBeNull();

    // Signing in as Alice now fails.
    expect((await login(alice.email, 'delete-me-1')).status).toBe(401);
  });

  it('keeps chat-attached and sealed-for-friend media readable after account deletion while removing unshared and status-only uploads', async () => {
    const [alice, bob] = await Promise.all([signup('media-del-alice', 'alice-pass-1'), signup('media-del-bob', 'bob-pass-1')]);
    await env.DB.prepare('INSERT INTO friendships (id, user1_id, user2_id) VALUES (?, ?, ?)')
      .bind(crypto.randomUUID(), alice.id, bob.id).run();

    const upload = async (token: string, bytes: string, name: string, extra?: Record<string, string>) => {
      const form = new FormData();
      form.set('file', new File([bytes], name, { type: 'image/jpeg' }));
      for (const [k, v] of Object.entries(extra ?? {})) form.set(k, v);
      const res = await SELF.fetch('https://example.test/media/upload', {
        method: 'POST', headers: { Authorization: `Bearer ${token}`, 'CF-Connecting-IP': ip() }, body: form,
      });
      expect(res.status).toBe(201);
      return (await res.json()) as { key: string; url: string };
    };

    const chatPhoto = await upload(alice.token, 'kept-chat-photo', 'chat.jpg');
    const sent = await SELF.fetch('https://example.test/messages', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}`, 'CF-Connecting-IP': ip() },
      body: JSON.stringify({ receiver_id: bob.id, type: 'image', content: '', media_url: chatPhoto.url }),
    });
    expect(sent.status).toBe(201);

    const sealedForBob = await upload(alice.token, 'sealed-for-bob', 'sealed.bin', { sealed_for_user: bob.id });
    const soloGroupId = crypto.randomUUID();
    await env.DB.batch([
      env.DB.prepare('INSERT INTO groups (id, name, created_by) VALUES (?, ?, ?)').bind(soloGroupId, 'Solo gone', alice.id),
      env.DB.prepare("INSERT INTO group_members (id, group_id, user_id, role) VALUES (?, ?, ?, 'admin')").bind(crypto.randomUUID(), soloGroupId, alice.id),
    ]);
    const sealedToSolo = await upload(alice.token, 'sealed-to-solo-group', 'solo.bin', { sealed_for_group: soloGroupId });
    const unattached = await upload(alice.token, 'never-attached', 'spare.jpg');
    const statusOnly = await upload(alice.token, 'status-only', 'status.jpg', { purpose: 'status' });
    const posted = await SELF.fetch('https://example.test/status', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}`, 'CF-Connecting-IP': ip() },
      body: JSON.stringify({ content_type: 'image', content_url: statusOnly.url, privacy: 'contacts' }),
    });
    expect(posted.status).toBe(201);

    const deleted = await SELF.fetch('https://example.test/auth/delete-account', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${alice.token}`, 'CF-Connecting-IP': ip() },
      body: JSON.stringify({ password: 'alice-pass-1' }),
    });
    expect(deleted.status).toBe(200);

    // Kept-chat media and media sealed for Bob remain readable by Bob.
    const readChat = await SELF.fetch(`https://example.test/media/file/${chatPhoto.key}`, {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(readChat.status).toBe(200);
    expect(await readChat.text()).toBe('kept-chat-photo');
    const readSealed = await SELF.fetch(`https://example.test/media/file/${sealedForBob.key}`, {
      headers: { Authorization: `Bearer ${bob.token}` },
    });
    expect(readSealed.status).toBe(200);
    expect(await readSealed.text()).toBe('sealed-for-bob');
    expect(await env.DB.prepare('SELECT 1 FROM media_attachments WHERE file_path = ?').bind(chatPhoto.key).first()).not.toBeNull();
    expect(await env.DB.prepare('SELECT 1 FROM media_attachments WHERE file_path = ?').bind(sealedForBob.key).first()).not.toBeNull();

    // Unattached uploads, her expired-with-account Status media, and sealed blobs for her deleted solo group go.
    for (const gone of [unattached.key, statusOnly.key, sealedToSolo.key]) {
      expect(await env.MEDIA.head(gone), gone).toBeNull();
      expect(await env.DB.prepare('SELECT 1 FROM media_attachments WHERE file_path = ?').bind(gone).first(), gone).toBeNull();
    }
  });
});
