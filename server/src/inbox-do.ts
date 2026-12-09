// InboxDO — one instance per user (id = userId).
// Hibernation WebSockets, cached chat membership, send/typing/read routing, fanout, presence.
import { DurableObject } from "cloudflare:workers";
import { json } from "./auth";
import { sendPush, configured } from "./fcm";

interface Env {
  JWT_SECRET?: string;
  FCM_PROJECT?: string;
  FCM_SA?: string;
  INDEX: DurableObjectNamespace;
  ROOM: DurableObjectNamespace;
  INBOX: DurableObjectNamespace;
}

const OFFLINE_DELAY_MS = 30_000;
const TYPING_THROTTLE_MS = 3_000;
const SEND_RATE_WINDOW_MS = 10_000;
const SEND_RATE_MAX = 30;
const MAX_TEXT = 4096;

// Free plan: max 6 simultaneous outgoing subrequests per request → batches of 6.
async function fanout(env: Env, ids: string[], frame: Record<string, unknown>): Promise<void> {
  const unique = [...new Set(ids)];
  for (let i = 0; i < unique.length; i += 6) {
    const batch = unique.slice(i, i + 6);
    await Promise.all(
      batch.map((id) => env.INBOX.get(env.INBOX.idFromName(id)).deliver(frame, id).catch((err) => console.log("fanout_fail", frame.t, id, String(err)))),
    );
  }
}

export class InboxDO extends DurableObject<Env> {
  private sql: SqlStorage;
  private uid: string | null = null;
  private cache: Map<string, string[]> | null = null;
  private ready: Promise<void> = Promise.resolve();
  private typingLast = new Map<string, number>();
  private sendWindowStart = 0;
  private sendCount = 0;

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec(`CREATE TABLE IF NOT EXISTS kv (key TEXT PRIMARY KEY, val TEXT NOT NULL)`);
  }

  private index() {
    return this.env.INDEX.get(this.env.INDEX.idFromName("index"));
  }

  private writeKv(key: string, val: string): void {
    this.sql.exec(
      `INSERT INTO kv (key, val) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET val = excluded.val`,
      key,
      val,
    );
  }

  private readKv(key: string): string | null {
    const rows = this.sql.exec(`SELECT val FROM kv WHERE key = ?`, key).toArray() as any[];
    return rows.length ? (rows[0].val as string) : null;
  }

  private async uidOf(): Promise<string | null> {
    if (this.uid) return this.uid;
    const stored = this.readKv("uid");
    if (stored) this.uid = stored;
    return this.uid;
  }

  private async memberships(): Promise<Map<string, string[]>> {
    if (this.cache) return this.cache;
    const uid = await this.uidOf();
    if (!uid) return new Map();
    const boot = await this.index().bootstrap(uid);
    this.cache = new Map(boot.memberships.map((m: any) => [m.chat as string, m.members as string[]]));
    return this.cache;
  }

  private async membersOf(chat: string): Promise<string[] | null> {
    const hit = (await this.memberships()).get(chat);
    if (hit) return hit;
    // Chat may be newer than our cache (or we are not a member) — refresh once.
    this.cache = null;
    return (await this.memberships()).get(chat) ?? null;
  }

  // ---------- fetch / hibernation handlers ----------

  async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);
    if (url.pathname !== "/api/ws") return json({ error: "not_found" }, 404);
    if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") {
      return json({ error: "expected_websocket" }, 426);
    }
    const pair = new WebSocketPair();
    const client = pair[0];
    const server = pair[1];

    if (request.headers.get("x-yap-bad-token")) {
      // Accept only to deliver the protocol close code. Close AFTER the 101 lands:
      // a close frame sent mid-handshake is dropped and the client hangs.
      this.ctx.acceptWebSocket(server);
      setTimeout(() => {
        try {
          server.close(4001, "bad token");
        } catch {}
      }, 100);
      return new Response(null, { status: 101, webSocket: client } as ResponseInit);
    }

    const userId = request.headers.get("x-yap-user");
    if (!userId) {
      this.ctx.acceptWebSocket(server);
      setTimeout(() => {
        try {
          server.close(4001, "bad token");
        } catch {}
      }, 100);
      return new Response(null, { status: 101, webSocket: client } as ResponseInit);
    }

    this.uid = userId;
    this.writeKv("uid", userId);
    this.ctx.acceptWebSocket(server);
    void this.ctx.storage.deleteAlarm().catch(() => {});
    // Gate event handlers so `hello` is always the first frame the client sees.
    this.ready = this.onConnect(server, userId).catch((err) => {
      server.close(1008, `bootstrap failed: ${String(err)}`);
    });
    await this.ready;
    return new Response(null, { status: 101, webSocket: client } as ResponseInit);
  }

  private async onConnect(server: WebSocket, userId: string): Promise<void> {
    const boot = await this.index().bootstrap(userId);
    if (!boot.user) {
      server.close(4001, "unknown user");
      return;
    }
    server.send(JSON.stringify({ t: "hello", serverTime: Date.now(), user: boot.user }));
    const uid = await this.uidOf();
    const others = new Set<string>();
    for (const m of boot.memberships) for (const id of m.members) if (id !== uid) others.add(id);
    if (others.size) await fanout(this.env, [...others], { t: "presence", user: userId, online: true });
  }

  async webSocketMessage(ws: WebSocket, message: string | ArrayBuffer): Promise<void> {
    await this.ready;
    let frame: any;
    try {
      frame = JSON.parse(typeof message === "string" ? message : new TextDecoder().decode(message));
    } catch {
      return; // malformed — ignore
    }
    const uid = await this.uidOf();
    if (!uid) {
      ws.close(4001, "bad token");
      return;
    }
    try {
      switch (frame?.t) {
        case "ping":
          ws.send(JSON.stringify({ t: "pong" }));
          return;
        case "send":
          await this.onSend(uid, frame, ws);
          return;
        case "typing":
          await this.onTyping(uid, frame);
          return;
        case "read":
          await this.onRead(uid, frame);
          return;
        default:
          return;
      }
    } catch (err) {
      ws.send(JSON.stringify({ t: "error", cid: frame?.cid, code: "rate_limited", message: String(err) }));
    }
  }

  async webSocketClose(ws: WebSocket, code: number): Promise<void> {
    const remaining = this.ctx.getWebSockets().filter((s) => s !== ws);
    if (remaining.length === 0) {
      // Offline only 30s after the LAST socket closes (alarm; cancelled on reconnect).
      void this.ctx.storage.setAlarm(Date.now() + OFFLINE_DELAY_MS).catch(() => {});
    }
  }

  async alarm(): Promise<void> {
    if (this.ctx.getWebSockets().length > 0) return; // reconnected within the window
    const uid = await this.uidOf();
    if (!uid) return;
    await this.index().setLastSeen(uid, Date.now());
    const others = new Set<string>();
    for (const [, members] of await this.memberships()) {
      for (const id of members) if (id !== uid) others.add(id);
    }
    if (others.size) await fanout(this.env, [...others], { t: "presence", user: uid, online: false });
  }

  // ---------- RPC surface ----------

  /** Push a frame to every live socket of this user; FCM only for `msg` with no sockets. */
  async deliver(frame: Record<string, any>, uid: string): Promise<void> {
    const socks = this.ctx.getWebSockets();
    console.log("deliver", frame.t, uid, socks.length);
    if (socks.length > 0) {
      const data = JSON.stringify(frame);
      for (const ws of socks) {
        try {
          ws.send(data);
          console.log("sent", frame.t, uid, ws.readyState);
        } catch (e) {
          console.log("send_fail", frame.t, uid, String(e));
        }
      }
      return;
    }
    if (frame.t === "msg" && (await configured(this.env))) {
      const devices = await this.index().getDevices(uid);
      if (!devices.length) return;
      const sender = await this.index().getUser(frame.from);
      for (const device of devices) {
        const res = await sendPush(this.env, this.ctx.storage, device, {
          data: { type: "msg", chatId: String(frame.chat), messageId: String(frame.id) },
          notification: { title: sender?.displayName ?? "Yap", body: String(frame.text ?? "") },
        });
        if (res === "unregistered") await this.index().removeDevice(device).catch(() => {});
      }
    }
  }

  async isOnline(): Promise<boolean> {
    return this.ctx.getWebSockets().length > 0;
  }

  // ---------- frame handlers ----------

  private error(ws: WebSocket, code: string, message: string, cid?: string): void {
    ws.send(JSON.stringify({ t: "error", ...(cid ? { cid } : {}), code, message }));
  }

  private async onSend(uid: string, frame: any, ws: WebSocket): Promise<void> {
    const cid = typeof frame.cid === "string" ? frame.cid : "";
    const chat = typeof frame.chat === "string" ? frame.chat : "";
    const text = typeof frame.text === "string" ? frame.text.trim() : "";
    const replyTo = typeof frame.replyTo === "string" ? frame.replyTo : null;
    if (!cid || !chat) return this.error(ws, "too_long", "missing cid or chat", cid || undefined);

    const now = Date.now();
    if (now - this.sendWindowStart > SEND_RATE_WINDOW_MS) {
      this.sendWindowStart = now;
      this.sendCount = 0;
    }
    if (++this.sendCount > SEND_RATE_MAX) return this.error(ws, "rate_limited", "too many messages", cid);

    if ([...text].length === 0 || [...text].length > MAX_TEXT) {
      return this.error(ws, "too_long", "text must be 1-4096 characters", cid);
    }

    const members = await this.membersOf(chat);
    if (!members || !members.includes(uid)) return this.error(ws, "not_member", "not a member of this chat", cid);

    const res = await this.env.ROOM.get(this.env.ROOM.idFromName(chat)).send(uid, cid, text, replyTo);
    const ack = { t: "ack", cid, chat, seq: res.seq, id: res.id, ts: res.ts };
    for (const s of this.ctx.getWebSockets()) {
      try {
        s.send(JSON.stringify(ack));
      } catch {
        /* dying socket */
      }
    }
    if (res.dup) return; // idempotent resend: same seq, no duplicate, no re-fanout

    await this.index().recordMessage(chat, {
      seq: res.seq,
      id: res.id,
      from: uid,
      text,
      ts: res.ts,
      ...(replyTo ? { replyTo } : {}),
    });

    const msg: Record<string, unknown> = {
      t: "msg",
      chat,
      id: res.id,
      seq: res.seq,
      from: uid,
      text,
      ts: res.ts,
      ...(replyTo ? { replyTo } : {}),
    };
    await fanout(this.env, members.filter((m) => m !== uid), msg);
  }

  private async onTyping(uid: string, frame: any): Promise<void> {
    const chat = typeof frame.chat === "string" ? frame.chat : "";
    if (!chat) return;
    const now = Date.now();
    const last = this.typingLast.get(chat) ?? 0;
    if (now - last < TYPING_THROTTLE_MS) return; // server-side throttle, relay without storage
    this.typingLast.set(chat, now);
    const members = await this.membersOf(chat);
    if (!members || !members.includes(uid)) return;
    await fanout(
      this.env,
      members.filter((m) => m !== uid),
      { t: "typing", chat, user: uid, on: Boolean(frame.on) },
    );
  }

  private async onRead(uid: string, frame: any): Promise<void> {
    const chat = typeof frame.chat === "string" ? frame.chat : "";
    const upTo = Number(frame.upTo);
    if (!chat || !Number.isFinite(upTo) || upTo < 0) return;
    const members = await this.membersOf(chat);
    if (!members || !members.includes(uid)) return;
    const res = await this.env.ROOM.get(this.env.ROOM.idFromName(chat)).setRead(uid, Math.floor(upTo));
    await this.index().setLastRead(chat, uid, res.upTo, res.unread);
    await fanout(
      this.env,
      members.filter((m) => m !== uid),
      { t: "read", chat, user: uid, upTo: res.upTo },
    );
  }
}
