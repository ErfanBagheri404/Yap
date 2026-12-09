# Yap — Wire Protocol v1

Base URL: `https://<worker>.workers.dev`. All REST is JSON, UTF-8, `Authorization: Bearer <jwt>`.
IDs: `u_<12 hex>` users, `c_<12 hex>` chats, `m_<12 hex>` messages. Times: unix ms.

## 1. Auth

`POST /api/register` `{username, password, displayName}` → `201 {token, user}`
`POST /api/login` `{username, password}` → `200 {token, user}`
`GET /api/me` → `{user}`
`PATCH /api/me` `{displayName?, password?, currentPassword?}` → `{user}`

- username: `^[a-z0-9_]{3,20}$`, globally unique, case-insensitive, immutable.
- password: 8–72 chars. Stored as PBKDF2-SHA256 (WebCrypto), 120k iterations, per-user 16B salt.
- token: HS256 JWT, claims `{sub, exp}`, 30 days. Secret = Worker secret `JWT_SECRET`.
- failed logins: 5 per username per 15 min → `429`.

`user` = `{id, username, displayName, avatarKey?, createdAt, lastSeenAt?}`

## 2. REST

`GET /api/chats` → `{chats:[Chat]}`
`POST /api/chats` `{type:"dm", username}` or `{type:"group", title, usernames[]}` → `{chat}` (dm idempotent)
`GET /api/chats/:id/messages?after=<seq>&limit=50` → `{messages:[Message], hasMore}`
`POST /api/chats/:id/read` `{upTo:seq}` (fallback when WS down)
`GET /api/users/:username` → `{user, online}` (exact match only)
`POST /api/devices` `{fcmToken, platform:"android"}` ; `DELETE /api/devices` `{fcmToken}`

`Chat` = `{id, type:"dm"|"group", title?, members:[User], lastMessage?:Message, unread:int, updatedAt, lastSeq}`
`Message` = `{id, chatId, seq, from, text, ts, replyTo?}`

Unread = count of messages with `seq > myLastReadSeq` and `from != me`.

## 3. WebSocket

`wss://<worker>/api/ws?token=<jwt>` — one socket per app process. Server routes to that user's `InboxDO`.

Client → server (JSON text frames):

```json
{"t":"send","cid":"<uuid>","chat":"c_..","text":"...","replyTo":null}
{"t":"typing","chat":"c_..","on":true}
{"t":"read","chat":"c_..","upTo":1245}
{"t":"ping"}
```

Server → client:

```json
{"t":"hello","serverTime":1765000000000,"user":{...}}
{"t":"ack","cid":"<uuid>","chat":"c_..","seq":1246,"id":"m_..","ts":1765000000123}
{"t":"msg","chat":"c_..","id":"m_..","seq":1246,"from":"u_..","text":"hi","ts":..,"replyTo":null}
{"t":"typing","chat":"c_..","user":"u_..","on":true}
{"t":"read","chat":"c_..","user":"u_..","upTo":1245}
{"t":"presence","user":"u_..","online":true}
{"t":"pong"}
{"t":"error","cid?":"...","code":"not_member|too_long|rate_limited","message":"..."}
```

Rules:
- `send` is idempotent on `(senderId, cid)`; re-send after reconnect is safe. Max text 4096 codepoints, trimmed, empty rejected.
- `ack` always before any `msg` echo to other members. Sender's own message is not echoed back (`msg` is for other members only).
- `typing` throttled client-side to one event per 3s; server relays without storing; client auto-clears after 5s.
- `read` updates the member cursor in `RoomDO`, then relays to other members.
- `presence` on connect, and `online:false` 30s after the last socket closes.
- server closes with code `4001` = bad token (client must re-login), `1008` = policy.
- client ping every 25s; no pong in 10s → reconnect with backoff 1/2/4/8/30s.

## 4. Cloudflare layout

Three SQLite Durable Object classes:

| DO | instance id | holds |
|---|---|---|
| `IndexDO` | `"index"` | users, password hashes, chats, chat_members, devices, login throttles |
| `RoomDO` | chatId | messages (seq monotonic per chat), per-member lastReadSeq, dedupe on (sender,cid) |
| `InboxDO` | userId | live sockets (hibernation API), chat-membership cache, FCM tokens cache |

Send path: `WS → InboxDO → RoomDO.send() → InboxDO.deliver()` for each other member (RPC) → socket or FCM.
Typing path: `InboxDO` checks cached membership, relays directly to member InboxDOs (no RoomDO hit).
Presence: InboxDO connect/disconnect → notify rooms the user belongs to (cached list).

Limits to respect:
- Free plan: 100k requests/day, 13k GB-s/day, 5GB total storage. **Every WS message counts as a request**; typing throttle matters.
- Max 6 simultaneous outgoing subrequests per request → fanout to ≤6 inboxes per event; >6 members fan out in sequential batches.
- Use `state.acceptWebSocket()` (hibernation) so idle sockets do not bill duration.
- `crypto.subtle` only (no bcrypt/argon2 libs in Workers).

## 5. Push

FCM HTTP v1, optional at runtime. Config: Worker secret `FCM_SA` (service-account JSON), `FCM_PROJECT`.
Access token cached in InboxDO storage for 55 min; RS256 JWT signed with WebCrypto.
Data-only payload `{type:"msg", chatId, messageId}` + `notification {title: displayName, body: text}`.
Device token registered via `POST /api/devices`, pruned on FCM `UNREGISTERED`.
No FCM configured → server skips push silently (client still syncs on open).
