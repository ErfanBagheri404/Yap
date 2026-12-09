# Yap server

Cloudflare Workers + SQLite Durable Objects backend implementing [`docs/PROTOCOL.md`](../docs/PROTOCOL.md).

- `IndexDO` (single, `"index"`) — users, PBKDF2 hashes, chats, chat_members, devices, login throttle, all REST handlers.
- `RoomDO` (per chat) — messages with monotonic `seq`, `(sender, cid)` dedupe, per-member read cursors.
- `InboxDO` (per user) — hibernation WebSockets, cached membership, send/typing/read fanout (batches of 6), presence alarm, optional FCM push.

## Run (local)

```bash
cd server
npm install          # devDependency: wrangler only
npx wrangler dev --local --port 8787
```

No account/login is required for `--local`. First run creates local DO storage under `.wrangler/`.

## Test

With `wrangler dev --local --port 8787` running in another terminal:

```bash
node test/e2e.mjs
# or: BASE_URL=http://localhost:8787 npm test
```

Prints one `PASS <name>` line per assertion; exits non-zero on any failure.

## Deploy

```bash
cd server
npx wrangler secret put JWT_SECRET    # required in production
npx wrangler deploy
```

## Secrets / env

| Name | Required | Purpose |
|---|---|---|
| `JWT_SECRET` | production (dev fallback `dev-secret-do-not-deploy` is used only when unset, i.e. `wrangler dev`) | HS256 token signing |
| `FCM_PROJECT` | optional | GCP project id for FCM HTTP v1 push |
| `FCM_SA` | optional | service-account JSON string (with `private_key`); push is skipped silently when unset |

OAuth access tokens for FCM are cached in the receiving `InboxDO` storage for ~55 min; device tokens answered `UNREGISTERED` are pruned from `devices`.

## Protocol notes

- Passwords: PBKDF2-SHA256, 120k iterations, 16-byte per-user salt, WebCrypto only.
- Tokens: HS256 JWT `{sub, exp}`, 30 days. Bad/missing WS token → socket closed with `4001`.
- `send` is idempotent on `(sender, cid)`: repeat returns the same `ack` and never re-fans-out.
- No server-side heartbeats (every WS frame bills as a request on the free plan); clients ping every 25s.
- Presence goes offline 30s after the last socket closes (DO alarm, cancelled on reconnect).
