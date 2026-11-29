import { env, SELF } from 'cloudflare:test';
import { describe, expect, it } from 'vitest';
import { RealtimeRoom } from '../../src/durable-objects/RealtimeRoom';
import { signJWT } from '../../src/lib/jwt';

const secret = 'local-tests-only-not-a-production-secret';

async function connect(room: string, token: string) {
  const query = new URLSearchParams({ room, token });
  return SELF.fetch(`https://example.test/realtime/connect?${query}`, {
    headers: { Upgrade: 'websocket' },
  });
}

describe('RealtimeRoom WebSocket Hibernation', () => {
  it('registers sockets via state.acceptWebSocket and broadcasts via state.getWebSockets without keeping in-memory state', async () => {
    const hibernatedSockets: WebSocket[] = [];
    const sent: string[] = [];
    let autoResponsePair: WebSocketRequestResponsePair | null = null;

    const fakeState = {
      acceptWebSocket(ws: WebSocket) {
        hibernatedSockets.push(ws);
      },
      getWebSockets() {
        return hibernatedSockets;
      },
      setWebSocketAutoResponse(pair: WebSocketRequestResponsePair) {
        autoResponsePair = pair;
      },
    } as unknown as DurableObjectState;

    const room = new RealtimeRoom(fakeState);
    expect(autoResponsePair).not.toBeNull();
    expect((autoResponsePair as unknown as { request: string; response: string }).request).toBe('ping');
    expect((autoResponsePair as unknown as { request: string; response: string }).response).toBe('pong');

    // Upgrade registers a socket through the Hibernation API (never calling legacy ws.accept()).
    const upgrade = await room.fetch(new Request('https://do/connect', { headers: { Upgrade: 'websocket' } }));
    expect(upgrade.status).toBe(101);
    expect(hibernatedSockets).toHaveLength(1);
    upgrade.webSocket?.accept();
    upgrade.webSocket?.close(1000, 'test done');

    // Simulate waking up in a brand-new RealtimeRoom instance after hibernation:
    // the instance has zero in-memory socket references, yet broadcasts to whatever
    // state.getWebSockets() restores from Cloudflare's edge.
    const fakeRestoredSocket = {
      readyState: 1,
      send(payload: string) { sent.push(payload); },
      close() {},
    } as unknown as WebSocket;
    hibernatedSockets.splice(0, hibernatedSockets.length, fakeRestoredSocket);

    const wokenRoom = new RealtimeRoom(fakeState);
    const res = await wokenRoom.fetch(new Request('https://do/broadcast', {
      method: 'POST',
      body: '{"type":"message:new","id":"after-hibernation"}',
    }));
    expect(res.status).toBe(200);
    expect(sent).toEqual(['{"type":"message:new","id":"after-hibernation"}']);

    // Hibernation handler methods exist on the class so workerd can invoke them on wake.
    expect(typeof wokenRoom.webSocketMessage).toBe('function');
    expect(typeof wokenRoom.webSocketClose).toBe('function');
    expect(typeof wokenRoom.webSocketError).toBe('function');
  });

  it('delivers broadcasts across multiple sockets, handles socket close cleanly, and answers ping with pong', async () => {
    const id = crypto.randomUUID();
    const token = await signJWT({ sub: id }, secret, 900);
    const room = `user:${id}`;

    const first = await connect(room, token);
    const second = await connect(room, token);
    expect(first.status).toBe(101);
    expect(second.status).toBe(101);

    const ws1 = first.webSocket!;
    const ws2 = second.webSocket!;
    ws1.accept();
    ws2.accept();

    // Auto-response ping/pong (handled by the edge without waking the Durable Object).
    const pong = new Promise<string>((resolve) => {
      ws1.addEventListener('message', (event) => resolve(String(event.data)), { once: true });
    });
    ws1.send('ping');
    expect(await pong).toBe('pong');

    // Both sockets receive server broadcasts.
    const stub = env.REALTIME.get(env.REALTIME.idFromName(room));
    const got1 = new Promise<string>((resolve) => ws1.addEventListener('message', (e) => resolve(String(e.data)), { once: true }));
    const got2 = new Promise<string>((resolve) => ws2.addEventListener('message', (e) => resolve(String(e.data)), { once: true }));
    expect((await stub.fetch('https://internal/broadcast', { method: 'POST', body: '{"type":"hello","n":1}' })).status).toBe(200);
    expect(await got1).toBe('{"type":"hello","n":1}');
    expect(await got2).toBe('{"type":"hello","n":1}');

    // Closing the first socket leaves the second socket working cleanly.
    const closed = new Promise<void>((resolve) => ws1.addEventListener('close', () => resolve(), { once: true }));
    ws1.close(1000, 'bye');
    await closed;

    const got2Again = new Promise<string>((resolve) => ws2.addEventListener('message', (e) => resolve(String(e.data)), { once: true }));
    expect((await stub.fetch('https://internal/broadcast', { method: 'POST', body: '{"type":"hello","n":2}' })).status).toBe(200);
    expect(await got2Again).toBe('{"type":"hello","n":2}');

    ws2.close(1000, 'finished');
  });

  it('keeps /limit rate limiting working on the hibernatable Durable Object class', async () => {
    const stub = env.REALTIME.get(env.REALTIME.idFromName(`rate:hibernation-${crypto.randomUUID()}`));
    const hit = () => stub.fetch('https://internal/limit', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ limit: 2, window: 60_000 }),
    });
    expect((await hit()).status).toBe(204);
    expect((await hit()).status).toBe(204);
    expect((await hit()).status).toBe(429);
  });
});
