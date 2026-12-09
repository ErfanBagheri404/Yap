// IndexDO — single instance ("index"): users, password hashes, chats, chat_members,
// devices, login throttles, plus every REST handler.
import { DurableObject } from "cloudflare:workers";
import {
  hashPassword,
  verifyPassword,
  signJwt,
  json,
  newId,
  jwtSecret,
} from "./auth";
import { RoomDO } from "./room-do";

interface Env {
  JWT_SECRET?: string;
  [k: string]: any;
}

const USERNAME_RE = /^[a-z0-9_]{3,20}$/;
const LOGIN_WINDOW_MS = 15 * 60 * 1000;
const LOGIN_MAX_ATTEMPTS = 5;

interface UserRow {
  id: string;
  username: string;
  username_lower: string;
  display_name: string;
  avatar_key: string | null;
  created_at: number;
  last_seen_at: number | null;
  pw_hash: string;
  pw_salt: string;
  pw_iters: number;
}

export class IndexDO extends DurableObject<Env> {
  private sql: SqlStorage;

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS users (
         id TEXT PRIMARY KEY,
         username TEXT NOT NULL,
         username_lower TEXT NOT NULL UNIQUE,
         display_name TEXT NOT NULL,
         avatar_key TEXT,
         created_at INTEGER NOT NULL,
         last_seen_at INTEGER,
         pw_hash TEXT NOT NULL,
         pw_salt TEXT NOT NULL,
         pw_iters INTEGER NOT NULL
       )`,
    );
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS chats (
         id TEXT PRIMARY KEY,
         type TEXT NOT NULL,
         title TEXT,
         dm_key TEXT UNIQUE,
         created_at INTEGER NOT NULL,
         updated_at INTEGER NOT NULL,
         last_seq INTEGER NOT NULL DEFAULT 0,
         last_message TEXT
       )`,
    );
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS chat_members (
         chat_id TEXT NOT NULL,
         user_id TEXT NOT NULL,
         joined_at INTEGER NOT NULL,
         unread INTEGER NOT NULL DEFAULT 0,
         last_read_seq INTEGER NOT NULL DEFAULT 0,
         PRIMARY KEY (chat_id, user_id)
       )`,
    );
    this.sql.exec(`CREATE INDEX IF NOT EXISTS idx_chat_members_user ON chat_members (user_id)`);
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS devices (
         fcm_token TEXT PRIMARY KEY,
         user_id TEXT NOT NULL,
         platform TEXT NOT NULL,
         created_at INTEGER NOT NULL
       )`,
    );
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS login_attempts (
         username_lower TEXT NOT NULL,
         ts INTEGER NOT NULL
       )`,
    );
  }

  // ---------- helpers ----------

  private userRowById(id: string): UserRow | null {
    const rows = this.sql.exec(`SELECT * FROM users WHERE id = ?`, id).toArray() as UserRow[];
    return rows.length ? rows[0] : null;
  }

  private userRowByName(username: string): UserRow | null {
    const rows = this.sql
      .exec(`SELECT * FROM users WHERE username_lower = ?`, username.toLowerCase())
      .toArray() as UserRow[];
    return rows.length ? rows[0] : null;
  }

  private publicUser(row: UserRow) {
    return {
      id: row.id,
      username: row.username,
      displayName: row.display_name,
      ...(row.avatar_key ? { avatarKey: row.avatar_key } : {}),
      createdAt: row.created_at,
      ...(row.last_seen_at ? { lastSeenAt: row.last_seen_at } : {}),
    };
  }

  private async issueToken(userId: string): Promise<string> {
    return signJwt({ sub: userId, exp: Math.floor(Date.now() / 1000) + 30 * 24 * 3600 }, jwtSecret(this.env));
  }

  private isMember(chatId: string, userId: string): boolean {
    const rows = this.sql
      .exec(`SELECT 1 FROM chat_members WHERE chat_id = ? AND user_id = ?`, chatId, userId)
      .toArray();
    return rows.length > 0;
  }

  private chatById(chatId: string): any | null {
    const rows = this.sql.exec(`SELECT * FROM chats WHERE id = ?`, chatId).toArray() as any[];
    return rows.length ? rows[0] : null;
  }

  private membersOf(chatId: string): UserRow[] {
    return this.sql
      .exec(
        `SELECT u.* FROM chat_members cm JOIN users u ON u.id = cm.user_id WHERE cm.chat_id = ? ORDER BY u.username`,
        chatId,
      )
      .toArray() as UserRow[];
  }

  private chatJson(chat: any, viewerId: string): any {
    const meta = this.sql
      .exec(`SELECT unread, last_read_seq FROM chat_members WHERE chat_id = ? AND user_id = ?`, chat.id, viewerId)
      .toArray() as any[];
    return {
      id: chat.id,
      type: chat.type,
      ...(chat.title ? { title: chat.title } : {}),
      members: this.membersOf(chat.id).map((r) => this.publicUser(r)),
      ...(chat.last_message ? { lastMessage: JSON.parse(chat.last_message) } : {}),
      unread: meta.length ? meta[0].unread : 0,
      updatedAt: chat.updated_at,
      lastSeq: chat.last_seq,
    };
  }

  private createChat(type: "dm" | "group", memberIds: string[], title: string | null, dmKey: string | null): any {
    const id = newId("c_");
    const now = Date.now();
    this.sql.exec(
      `INSERT INTO chats (id, type, title, dm_key, created_at, updated_at, last_seq, last_message)
       VALUES (?, ?, ?, ?, ?, ?, 0, NULL)`,
      id,
      type,
      title,
      dmKey,
      now,
      now,
    );
    for (const uid of memberIds) {
      this.sql.exec(
        `INSERT INTO chat_members (chat_id, user_id, joined_at, unread, last_read_seq) VALUES (?, ?, ?, 0, 0)`,
        id,
        uid,
        now,
      );
    }
    return this.chatById(id);
  }

  // ---------- RPC surface (used by InboxDO / router) ----------

  bootstrap(userId: string): { user: any; memberships: { chat: string; members: string[] }[] } {
    const row = this.userRowById(userId);
    const chats = this.sql
      .exec(`SELECT chat_id FROM chat_members WHERE user_id = ?`, userId)
      .toArray() as any[];
    const memberships = chats.map((c) => ({
      chat: c.chat_id as string,
      members: (this.sql
        .exec(`SELECT user_id FROM chat_members WHERE chat_id = ?`, c.chat_id)
        .toArray() as any[]).map((m) => m.user_id as string),
    }));
    return { user: row ? this.publicUser(row) : null, memberships };
  }

  getUser(userId: string): any | null {
    const row = this.userRowById(userId);
    return row ? this.publicUser(row) : null;
  }

  getDevices(userId: string): string[] {
    return (this.sql
      .exec(`SELECT fcm_token FROM devices WHERE user_id = ?`, userId)
      .toArray() as any[]).map((d) => d.fcm_token as string);
  }

  removeDevice(fcmToken: string): void {
    this.sql.exec(`DELETE FROM devices WHERE fcm_token = ?`, fcmToken);
  }

  setLastSeen(userId: string, ts: number): void {
    this.sql.exec(`UPDATE users SET last_seen_at = ? WHERE id = ?`, ts, userId);
  }

  // Chat list metadata maintained on every accepted send.
  recordMessage(chatId: string, msg: { seq: number; id: string; from: string; text: string; ts: number; replyTo?: string }): void {
    const stored = { id: msg.id, seq: msg.seq, from: msg.from, text: msg.text, ts: msg.ts, ...(msg.replyTo ? { replyTo: msg.replyTo } : {}) };
    this.sql.exec(
      `UPDATE chats SET last_seq = ?, last_message = ?, updated_at = ? WHERE id = ?`,
      msg.seq,
      JSON.stringify(stored),
      msg.ts,
      chatId,
    );
    this.sql.exec(
      `UPDATE chat_members SET unread = unread + 1 WHERE chat_id = ? AND user_id != ?`,
      chatId,
      msg.from,
    );
  }

  setLastRead(chatId: string, userId: string, upTo: number, unread: number): void {
    this.sql.exec(
      `UPDATE chat_members
         SET last_read_seq = MAX(last_read_seq, ?), unread = ?
       WHERE chat_id = ? AND user_id = ?`,
      upTo,
      unread,
      chatId,
      userId,
    );
  }

  // ---------- REST handlers ----------

  async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);
    const path = url.pathname;
    const method = request.method;
    const userId = request.headers.get("x-yap-user") ?? "";
    try {
      if (method === "POST" && path === "/api/register") return await this.register(request);
      if (method === "POST" && path === "/api/login") return await this.login(request);
      if (path === "/api/me") {
        if (method === "GET") return this.getMe(userId);
        if (method === "PATCH") return await this.patchMe(request, userId);
      }
      if (path === "/api/chats") {
        if (method === "GET") return this.listChats(userId);
        if (method === "POST") return await this.createChatHandler(request, userId);
      }
      const msgMatch = path.match(/^\/api\/chats\/([^/]+)\/messages$/);
      if (msgMatch && method === "GET") return this.listMessages(msgMatch[1], url, userId);
      const readMatch = path.match(/^\/api\/chats\/([^/]+)\/read$/);
      if (readMatch && method === "POST") return await this.readChat(readMatch[1], request, userId);
      const userMatch = path.match(/^\/api\/users\/([^/]+)$/);
      if (userMatch && method === "GET") return this.getUserByName(decodeURIComponent(userMatch[1]));
      if (path === "/api/devices") {
        if (method === "POST") return await this.addDevice(request, userId);
        if (method === "DELETE") return await this.deleteDevice(request, userId);
      }
      return json({ error: "not_found" }, 404);
    } catch (err) {
      return json({ error: "internal", message: String(err) }, 500);
    }
  }

  private async register(request: Request): Promise<Response> {
    const body: any = await request.json().catch(() => null);
    const username = typeof body?.username === "string" ? body.username : "";
    const password = typeof body?.password === "string" ? body.password : "";
    let displayName = typeof body?.displayName === "string" ? body.displayName.trim() : "";
    if (!USERNAME_RE.test(username)) return json({ error: "invalid_username" }, 400);
    if (password.length < 8 || password.length > 72) return json({ error: "invalid_password" }, 400);
    if (!displayName) displayName = username;
    if (this.userRowByName(username)) return json({ error: "username_taken" }, 409);
    const pw = await hashPassword(password);
    const id = newId("u_");
    const now = Date.now();
    this.sql.exec(
      `INSERT INTO users (id, username, username_lower, display_name, avatar_key, created_at, last_seen_at, pw_hash, pw_salt, pw_iters)
       VALUES (?, ?, ?, ?, NULL, ?, NULL, ?, ?, ?)`,
      id,
      username,
      username.toLowerCase(),
      displayName,
      now,
      pw.hash,
      pw.salt,
      pw.iters,
    );
    const row = this.userRowById(id)!;
    return json({ token: await this.issueToken(id), user: this.publicUser(row) }, 201);
  }

  private async login(request: Request): Promise<Response> {
    const body: any = await request.json().catch(() => null);
    const username = typeof body?.username === "string" ? body.username : "";
    const password = typeof body?.password === "string" ? body.password : "";
    const lower = username.toLowerCase();
    const now = Date.now();
    const recent = this.sql
      .exec(`SELECT COUNT(*) AS n FROM login_attempts WHERE username_lower = ? AND ts > ?`, lower, now - LOGIN_WINDOW_MS)
      .toArray() as any[];
    if ((recent[0].n as number) >= LOGIN_MAX_ATTEMPTS) return json({ error: "rate_limited" }, 429);
    const row = this.userRowByName(username);
    const ok = row ? await verifyPassword(password, { hash: row.pw_hash, salt: row.pw_salt, iters: row.pw_iters }) : false;
    if (!ok) {
      this.sql.exec(`INSERT INTO login_attempts (username_lower, ts) VALUES (?, ?)`, lower, now);
      return json({ error: "invalid_credentials" }, 401);
    }
    this.sql.exec(`DELETE FROM login_attempts WHERE username_lower = ?`, lower);
    return json({ token: await this.issueToken(row!.id), user: this.publicUser(row!) });
  }

  private getMe(userId: string): Response {
    const row = this.userRowById(userId);
    if (!row) return json({ error: "unauthorized" }, 401);
    return json({ user: this.publicUser(row) });
  }

  private async patchMe(request: Request, userId: string): Promise<Response> {
    const row = this.userRowById(userId);
    if (!row) return json({ error: "unauthorized" }, 401);
    const body: any = await request.json().catch(() => null);
    if (body?.displayName !== undefined) {
      const name = String(body.displayName).trim();
      if (!name || name.length > 50) return json({ error: "invalid_display_name" }, 400);
      this.sql.exec(`UPDATE users SET display_name = ? WHERE id = ?`, name, userId);
    }
    if (body?.password !== undefined) {
      const current = String(body.currentPassword ?? "");
      const valid = await verifyPassword(current, { hash: row.pw_hash, salt: row.pw_salt, iters: row.pw_iters });
      if (!valid) return json({ error: "invalid_credentials" }, 401);
      const next = String(body.password);
      if (next.length < 8 || next.length > 72) return json({ error: "invalid_password" }, 400);
      const pw = await hashPassword(next);
      this.sql.exec(
        `UPDATE users SET pw_hash = ?, pw_salt = ?, pw_iters = ? WHERE id = ?`,
        pw.hash,
        pw.salt,
        pw.iters,
        userId,
      );
    }
    return json({ user: this.publicUser(this.userRowById(userId)!) });
  }

  private listChats(userId: string): Response {
    const rows = this.sql
      .exec(
        `SELECT c.* FROM chats c JOIN chat_members m ON m.chat_id = c.id
         WHERE m.user_id = ? ORDER BY c.updated_at DESC`,
        userId,
      )
      .toArray() as any[];
    return json({ chats: rows.map((c) => this.chatJson(c, userId)) });
  }

  private async createChatHandler(request: Request, userId: string): Promise<Response> {
    const body: any = await request.json().catch(() => null);
    if (body?.type === "dm") {
      const otherName = typeof body.username === "string" ? body.username : "";
      const other = this.userRowByName(otherName);
      if (!other) return json({ error: "user_not_found" }, 404);
      if (other.id === userId) return json({ error: "invalid_chat" }, 400);
      const dmKey = "dm:" + [userId, other.id].sort().join("|");
      const existing = this.sql.exec(`SELECT * FROM chats WHERE dm_key = ?`, dmKey).toArray() as any[];
      if (existing.length) return json({ chat: this.chatJson(existing[0], userId) }, 200);
      const chat = this.createChat("dm", [userId, other.id], null, dmKey);
      return json({ chat: this.chatJson(chat, userId) }, 201);
    }
    if (body?.type === "group") {
      const title = typeof body.title === "string" ? body.title.trim() : "";
      const names: string[] = Array.isArray(body.usernames) ? body.usernames.map(String) : [];
      if (!title || title.length > 50) return json({ error: "invalid_title" }, 400);
      if (names.length === 0 || names.length > 50) return json({ error: "invalid_members" }, 400);
      const memberIds = new Set<string>([userId]);
      for (const name of names) {
        const row = this.userRowByName(name);
        if (!row) return json({ error: "user_not_found", username: name }, 404);
        memberIds.add(row.id);
      }
      const chat = this.createChat("group", [...memberIds], title, null);
      return json({ chat: this.chatJson(chat, userId) }, 201);
    }
    return json({ error: "invalid_chat" }, 400);
  }

  private room(chatId: string) {
    return this.env.ROOM.get(this.env.ROOM.idFromName(chatId));
  }

  private async listMessages(chatId: string, url: URL, userId: string): Promise<Response> {
    if (!this.isMember(chatId, userId)) return json({ error: "not_member", code: "not_member" }, 403);
    const chat = this.chatById(chatId);
    if (!chat) return json({ error: "not_found" }, 404);
    const after = Math.max(0, parseInt(url.searchParams.get("after") ?? "0", 10) || 0);
    const limitRaw = parseInt(url.searchParams.get("limit") ?? "50", 10) || 50;
    const limit = Math.min(100, Math.max(1, limitRaw));
    const res = await (await this.room(chatId)).messages(after, limit);
    return json({
      messages: res.messages.map((m: any) => ({ ...m, chatId })),
      hasMore: res.hasMore,
    });
  }

  private async readChat(chatId: string, request: Request, userId: string): Promise<Response> {
    if (!this.isMember(chatId, userId)) return json({ error: "not_member", code: "not_member" }, 403);
    const chat = this.chatById(chatId);
    if (!chat) return json({ error: "not_found" }, 404);
    const body: any = await request.json().catch(() => null);
    const upTo = parseInt(String(body?.upTo ?? ""), 10);
    if (!Number.isFinite(upTo) || upTo < 0) return json({ error: "invalid_upTo" }, 400);
    const res = await (await this.room(chatId)).setRead(userId, upTo);
    this.setLastRead(chatId, userId, res.upTo, res.unread);
    return json({ upTo: res.upTo, unread: res.unread });
  }

  private getUserByName(username: string): Response {
    const row = this.sql
      .exec(`SELECT * FROM users WHERE username = ?`, username)
      .toArray() as UserRow[];
    if (!row.length) return json({ error: "not_found" }, 404);
    return json({ user: this.publicUser(row[0]) });
  }

  private async addDevice(request: Request, userId: string): Promise<Response> {
    const body: any = await request.json().catch(() => null);
    const token = typeof body?.fcmToken === "string" ? body.fcmToken.trim() : "";
    const platform = typeof body?.platform === "string" ? body.platform : "android";
    if (!token) return json({ error: "invalid_fcm_token" }, 400);
    this.sql.exec(
      `INSERT INTO devices (fcm_token, user_id, platform, created_at) VALUES (?, ?, ?, ?)
       ON CONFLICT(fcm_token) DO UPDATE SET user_id = excluded.user_id, platform = excluded.platform`,
      token,
      userId,
      platform,
      Date.now(),
    );
    return json({ ok: true }, 201);
  }

  private async deleteDevice(request: Request, userId: string): Promise<Response> {
    const body: any = await request.json().catch(() => null);
    const token = typeof body?.fcmToken === "string" ? body.fcmToken : "";
    if (!token) return json({ error: "invalid_fcm_token" }, 400);
    this.sql.exec(`DELETE FROM devices WHERE fcm_token = ? AND user_id = ?`, token, userId);
    return json({ ok: true });
  }
}
