/**
 * RealtimeRoom — one Durable Object instance per "room" (a user's personal
 * event channel `user:<id>`, or a rate-limit bucket `rate:...`).
 *
 * Uses Cloudflare's WebSocket Hibernation API (`state.acceptWebSocket` /
 * `state.getWebSockets`) so idle connections are held at the edge at 0 GB-s
 * instead of keeping the Durable Object awake 24/7. Protocol-level WebSocket
 * pings (OkHttp `pingInterval`) and text `"ping"` frames (via auto-response)
 * are answered at the edge without waking the object; only real broadcasts
 * wake it for a few milliseconds.
 */
import type { Env } from '../types';
import { deliverWaitingCalls } from '../lib/call-delivery';

/** A publication older than this belongs to a call that has ended, however the process died. */
const SFU_PUBLICATION_TTL_MS = 15 * 60 * 1000;

export class RealtimeRoom {
  constructor(private state: DurableObjectState, private env?: Env) {
    // Answer text keepalive pings at the edge without waking the Durable Object.
    this.state.setWebSocketAutoResponse(new WebSocketRequestResponsePair('ping', 'pong'));
  }

  // Rate-limit objects use this same deployed class under separate names.
  // Storage transactions serialize concurrent requests even across isolates.
  async alarm(): Promise<void> {
    await this.state.storage.transaction(async tx => {
      const bucket = await tx.get<{ expires: number }>('rate');
      if (bucket && bucket.expires > Date.now()) await tx.setAlarm(bucket.expires);
      else await tx.delete('rate');
    });
  }

  async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);

    // --- the SFU publication directory ---------------------------------------------------------
    //
    // Who is publishing what, for the length of one call. It lives here rather than in D1 for two
    // reasons: this object is already deployed and already warm while the call's signalling flows
    // through it, and a call's directory is exactly as temporary as the call.
    //
    // No media and no content: a session id the SFU issued, a user id, and the track names that are
    // always "audio" or "video".
    // How many live sockets this room has. Used by the dial route to answer "are they even
    // reachable?" — the difference between a phone that is ringing and a phone that is off.
    if (url.pathname === '/online' && request.method === 'POST') {
      return Response.json({ sockets: this.state.getWebSockets().length });
    }

    if (url.pathname === '/sfu/publish' && request.method === 'POST') {
      const data = (await request.json().catch(() => ({}))) as {
        user_id?: string;
        session_id?: string;
        tracks?: string;
      };
      if (!data.user_id || !data.session_id) return new Response('bad publication', { status: 400 });
      await this.state.storage.put(`sfu:${data.user_id}`, {
        user_id: data.user_id,
        session_id: data.session_id,
        tracks: data.tracks ?? '',
        at: Date.now(),
      });
      return new Response('ok');
    }

    if (url.pathname === '/sfu/publications' && request.method === 'POST') {
      const data = (await request.json().catch(() => ({}))) as { exclude?: string };
      const stored = await this.state.storage.list<{
        user_id: string;
        session_id: string;
        tracks: string;
        at: number;
      }>({ prefix: 'sfu:' });
      const now = Date.now();
      const publications = [...stored.values()]
        .filter((entry) => entry.user_id !== data.exclude && now - entry.at < SFU_PUBLICATION_TTL_MS)
        .map((entry) => ({
          user_id: entry.user_id,
          session_id: entry.session_id,
          tracks: entry.tracks.split(',').filter(Boolean),
        }));
      return Response.json({ publications });
    }

    if (url.pathname === '/sfu/forget' && request.method === 'POST') {
      const data = (await request.json().catch(() => ({}))) as { user_id?: string };
      if (data.user_id) await this.state.storage.delete(`sfu:${data.user_id}`);
      return new Response('ok');
    }

    if (url.pathname === '/limit' && request.method === 'POST') {
      const data = await request.json() as { limit: number; window: number; cost?: number };
      const cost = data.cost ?? 1;
      if (!Number.isInteger(data.limit) || data.limit < 1 || data.limit > 1000 ||
          !Number.isInteger(data.window) || data.window < 1000 || data.window > 86400000 ||
          !Number.isInteger(cost) || cost < 1 || cost > 1000) return new Response('bad limit', { status: 400 });
      const allowed = await this.state.storage.transaction(async tx => {
        const now = Date.now();
        let bucket = await tx.get<{ count: number; expires: number }>('rate');
        if (!bucket || bucket.expires <= now) bucket = { count: 0, expires: now + data.window };
        if (bucket.count + cost > data.limit) return false;
        bucket.count += cost;
        await tx.put('rate', bucket);
        await tx.setAlarm(bucket.expires);
        return true;
      });
      return new Response(null, { status: allowed ? 204 : 429 });
    }

    // Internal call from a Worker route: broadcast a JSON payload to every
    // hibernated or active WebSocket currently connected to this room.
    if (url.pathname === '/broadcast' && request.method === 'POST') {
      const payload = await request.text();
      this.broadcast(payload);
      return new Response('ok');
    }

    // Client WebSocket upgrade (Hibernation API).
    if (request.headers.get('Upgrade')?.toLowerCase() !== 'websocket') {
      return new Response('Expected websocket', { status: 426 });
    }

    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);
    this.state.acceptWebSocket(server);

    // A caller may be parked on "Calling…" waiting for this person (they were
    // offline when the call was placed). Now that this room holds a socket, the
    // phone is reachable: deliver any waiting calls (flip to ringing, or tell
    // the caller busy) — see lib/call-delivery. Best-effort and guarded: a
    // failure here must never refuse the connection itself, and non-user rooms
    // (rate-limit buckets, group/call rooms) never look at calls.
    const roomName = this.state.id?.name;
    if (this.env?.DB && roomName?.startsWith('user:')) {
      const userId = roomName.slice('user:'.length);
      await deliverWaitingCalls(this.env, userId).catch((err) =>
        console.error('[realtime] waiting-call delivery failed:', err),
      );
    }

    return new Response(null, { status: 101, webSocket: client });
  }

  async webSocketMessage(_ws: WebSocket, _message: string | ArrayBuffer): Promise<void> {
    // Clients receive server-generated events only; never relay client input.
  }

  async webSocketClose(ws: WebSocket, code: number, reason: string, _wasClean: boolean): Promise<void> {
    // Complete the RFC 6455 close handshake with a valid close code so the
    // hibernated socket is released cleanly (1005/1006 cannot be passed to close()).
    const safeCode = code === 1000 || (code >= 3000 && code <= 4999) ? code : 1000;
    try {
      ws.close(safeCode, reason);
    } catch {
      try {
        ws.close(1000);
      } catch {
        // Already closed.
      }
    }
  }

  async webSocketError(ws: WebSocket, _error: unknown): Promise<void> {
    try {
      ws.close(1011, 'socket error');
    } catch {
      try {
        ws.close(1000);
      } catch {
        // Already closed.
      }
    }
  }

  private broadcast(payload: string) {
    for (const ws of this.state.getWebSockets()) {
      try {
        ws.send(payload);
      } catch {
        try {
          ws.close(1011, 'send failed');
        } catch {
          try {
            ws.close(1000);
          } catch {
            // Already closed.
          }
        }
      }
    }
  }
}
