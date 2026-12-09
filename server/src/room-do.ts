// RoomDO — one instance per chat (id = chatId).
// Owns messages (monotonic per-chat seq), (sender, cid) dedupe, per-member read cursors.
import { DurableObject } from "cloudflare:workers";
import { newId, json } from "./auth";

interface Env {
  [k: string]: any;
}

interface SentMessage {
  seq: number;
  id: string;
  ts: number;
  dup: boolean;
}

export class RoomDO extends DurableObject<Env> {
  private sql: SqlStorage;

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS messages (
         seq INTEGER PRIMARY KEY,
         id TEXT NOT NULL,
         cid TEXT NOT NULL,
         sender TEXT NOT NULL,
         text TEXT NOT NULL,
         ts INTEGER NOT NULL,
         reply_to TEXT,
         UNIQUE (sender, cid)
       )`,
    );
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS reads (
         user_id TEXT PRIMARY KEY,
         up_to INTEGER NOT NULL
       )`,
    );
  }

  // Idempotent on (senderId, cid): a repeat returns the original row.
  send(sender: string, cid: string, text: string, replyTo: string | null): SentMessage {
    const dup = this.sql
      .exec(`SELECT seq, id, ts FROM messages WHERE sender = ? AND cid = ?`, sender, cid)
      .toArray() as any[];
    if (dup.length > 0) return { seq: dup[0].seq, id: dup[0].id, ts: dup[0].ts, dup: true };
    const next = this.sql
      .exec(`SELECT IFNULL(MAX(seq), 0) + 1 AS n FROM messages`)
      .toArray() as any[];
    const seq = next[0].n as number;
    const id = newId("m_");
    const ts = Date.now();
    this.sql.exec(
      `INSERT INTO messages (seq, id, cid, sender, text, ts, reply_to) VALUES (?, ?, ?, ?, ?, ?, ?)`,
      seq,
      id,
      cid,
      sender,
      text,
      ts,
      replyTo,
    );
    return { seq, id, ts, dup: false };
  }

  messages(after: number, limit: number): { messages: any[]; hasMore: boolean } {
    const rows = this.sql
      .exec(
        `SELECT seq, id, cid, sender, text, ts, reply_to FROM messages WHERE seq > ? ORDER BY seq LIMIT ?`,
        after,
        limit + 1,
      )
      .toArray() as any[];
    const hasMore = rows.length > limit;
    const page = hasMore ? rows.slice(0, limit) : rows;
    return {
      messages: page.map((r) => ({
        id: r.id,
        seq: r.seq,
        from: r.sender,
        text: r.text,
        ts: r.ts,
        ...(r.reply_to ? { replyTo: r.reply_to } : {}),
      })),
      hasMore,
    };
  }

  // Monotonic cursor; returns exact unread count for this member.
  setRead(userId: string, upTo: number): { upTo: number; unread: number } {
    const cur = this.sql.exec(`SELECT up_to FROM reads WHERE user_id = ?`, userId).toArray() as any[];
    const next = Math.max(upTo, cur.length ? cur[0].up_to : 0);
    this.sql.exec(
      `INSERT INTO reads (user_id, up_to) VALUES (?, ?)
       ON CONFLICT(user_id) DO UPDATE SET up_to = excluded.up_to`,
      userId,
      next,
    );
    const cnt = this.sql
      .exec(`SELECT COUNT(*) AS n FROM messages WHERE seq > ? AND sender != ?`, next, userId)
      .toArray() as any[];
    return { upTo: next, unread: cnt[0].n as number };
  }
}
