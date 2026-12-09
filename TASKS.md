# Yap — Tasks

Status: P0–P4 done · P5 server done, app FCM pending Firebase config · P6 done

## P0 — Spec
- [x] `docs/DESIGN.md` design system, screens, i18n, motion
- [x] `docs/PROTOCOL.md` REST + WS + DO topology
- [x] Confirm constraints: small user base, Cloudflare free tier, username auth, push yes

## P1 — Server (`server/`, TypeScript, Workers + DO) — done, e2e 25/25
- [x] `wrangler.toml`: `IndexDO`, `RoomDO`, `InboxDO` bindings + migrations (new_sqlite_classes)
- [x] `IndexDO`: users, PBKDF2 hashes, chats, members, devices, login throttle
- [x] `IndexDO` REST handlers: register, login, me, patch me, users/:username, chats, chat create (dm idempotent)
- [x] `RoomDO`: messages with per-chat `seq`, `(sender,cid)` dedupe, lastRead cursors, `messages?after`
- [x] `InboxDO`: WS accept (hibernation), send/typing/read routing, fanout, presence timers
- [x] JWT HS256 sign/verify via WebCrypto
- [x] FCM sender behind optional secrets
- [x] `server/test/e2e.mjs`: register 2 users → dm → ws send → ack + receive → typing → read → reconnect resend dedupe; must print PASS lines
- [x] `npx wrangler dev --local` clean start; test passes (verified on fresh copy, port 18791; 8787 held by zen-proxy on this machine)

## P2 — Android skeleton
- [x] Gradle: AGP 8.7.3, Kotlin 2.1.21, compose plugin, Room+KSP, OkHttp, serialization
- [x] M3 theme from `#545454`, light/dark, dynamic color toggle
- [x] Typography: system Roboto + YekanBakh (fa) — copy 4 weights from `E:\Dev\Designing\Material\fonts\YEKANBAKH`
- [x] Adaptive launcher icon from provided SVG (bg `#F5F5F5`, mark `#545454`, monochrome)
- [x] Locale plumbing: `AppCompatDelegate.setApplicationLocales`, `locales_config.xml`, 25 locales
- [x] Base `values/strings.xml` (~45 keys, no literals in Kotlin)
- [x] Translations: fa, ar, az, bn, de, es, fr, he, hi, id, it, ja, ko, ms, nl, pl, pt, ru, th, tr, uk, ur, vi, zh

## P3 — UI (fake data → real)
- [x] Auth screen (login/register toggle, errors)
- [x] Chats list + empty state + search FAB
- [x] New chat (username lookup)
- [x] Thread: bubbles, day dividers, composer, pending/failed, retry
- [x] Typing indicator + presence subtitle
- [x] Profile (own/other), Edit profile
- [x] Settings: theme, dynamic color, language picker, logout
- [x] Hand-rolled back stack, bottom nav (Chats · Settings)
- [x] Motion layer: `ui/motion/Motion.kt` springs, press scale + haptics, screen push/pop, bubble pop-in, badge spring, typing dots, send bounce, reduce-motion fallback

## P4 — Data + network
- [x] Room: `UserEntity`, `ChatEntity`, `MessageEntity`, `OutboxEntity`, `DraftEntity`
- [x] TokenStore (DataStore), HTTP client, error mapping
- [x] WS client: connect, hello, backoff, 4001 → logout, ping/pong
- [x] Sync: open chat → `after=lastSeq`; merge by seq; outbox retry with same `cid`
- [x] Inbox updates from WS (`msg`, `read`, `typing`, `presence`)
- [x] Read receipts sent when thread visible + scrolled to bottom

## P5 — Push
- [x] Server `POST /api/devices` registration + `DELETE`; app `Api.registerDevice` present
- [ ] Blocked: app FCM client needs Firebase project + `google-services.json` (server push sender already done)
- [ ] Optional: silence push when chat is open (after FCM)

## P6 — Verify
- [x] `./gradlew assembleDebug` green
- [x] Install on `emulator-5554`, 2 accounts (emulator + second AVD or same via logout)
- [x] E2E: register both → chat → live message → typing → read → kill app → reopen → history intact
- [x] RTL screenshot sanity (`fa`), LTR (`en`), dark + light
- [x] Offline send → reconnect → delivered once (dedupe)
- [x] Locale switch persists across restart
- [x] Screenshots into `screenshots/`

## Later (explicitly out of v1)
- images/attachments (R2), avatars, groups UI, edit/delete, search, Persian calendar, E2EE, voice notes, multi-device history sync
