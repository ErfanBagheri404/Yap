# Yap

[![Release](https://github.com/ErfanBagheri404/Yap/actions/workflows/release.yml/badge.svg)](https://github.com/ErfanBagheri404/Yap/actions/workflows/release.yml)
[![Pages](https://github.com/ErfanBagheri404/Yap/actions/workflows/pages.yml/badge.svg)](https://github.com/ErfanBagheri404/Yap/actions/workflows/pages.yml)

A quiet, one-to-one Android messenger. No feed, no groups, no algorithm. English and Farsi, light and dark, built with Jetpack Compose.

[Live site](https://erfanbagheri404.github.io/Yap/) · [Latest release](https://github.com/ErfanBagheri404/Yap/releases/latest) · [Design spec](docs/DESIGN.md) · [Wire protocol](docs/PROTOCOL.md)

![Yap](screenshots/current.png)

## Stack

| Layer | Choice |
|---|---|
| App | Kotlin, Jetpack Compose, Material 3, Room, OkHttp WebSocket |
| Server | Cloudflare Workers, SQLite Durable Objects, WebCrypto |
| Transport | One JSON WebSocket per user + REST, offline-first outbox |
| Accounts | Username + password only. No email, no phone. |

The Android app is offline-first: Room is the source of truth, sends queue in an outbox, and reconnect catch-up fills gaps. The server keeps per-chat message sequence numbers, per-member read cursors, presence, and idempotent sends.

## Build the app

Requirements: JDK 17, Android SDK 36, build-tools 35.0.0.

```bash
export YAP_BASE_URL="https://your-worker.example.workers.dev"   # required; no URL is committed
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`YAP_BASE_URL` can also live in `~/.gradle/gradle.properties` or a root `local.properties` (`YAP_BASE_URL=...`). Local builds fall back to `http://10.0.2.2:8788` for the emulator; for a physical device run `adb reverse tcp:8788 tcp:8788`.

Optional version injection: `-PYAP_VERSION_NAME=1.2.3 -PYAP_VERSION_CODE=1002003`.

## Run the server

```bash
cd server
npm install
npx wrangler dev --local --port 8788
```

Set `JWT_SECRET` with `npx wrangler secret put JWT_SECRET` for production. Optional push: `FCM_PROJECT` and `FCM_SA`. See [server/README.md](server/README.md) and [docs/PROTOCOL.md](docs/PROTOCOL.md).

## Releases

Every push to `main` runs [`.github/workflows/release.yml`](.github/workflows/release.yml): it reads commit messages, bumps semver, builds the APK with the deployment URL from repository config, tags `vX.Y.Z`, and publishes a GitHub release with generated notes.

Conventional commit messages set the bump:

- `feat: ...` → minor
- `fix: ...`, everything else → patch
- `feat!: ...` or `BREAKING CHANGE:` → major

Repository configuration (**Settings → Secrets and variables → Actions**):

| Kind | Name | Required | Purpose |
|---|---|---|---|
| Variable | `YAP_BASE_URL` | yes | Worker URL compiled into `BuildConfig.BASE_URL` |
| Secret | `YAP_KEYSTORE_BASE64` | no | Base64 of the release keystore |
| Secret | `YAP_STORE_PASSWORD` | with keystore | Keystore password |
| Secret | `YAP_KEY_ALIAS` | with keystore | Key alias |
| Secret | `YAP_KEY_PASSWORD` | with keystore | Key password |

Without keystore secrets the workflow attaches a debug-signed APK so the build stays installable. For Play-style upgrades, add the four signing secrets.

The landing page in [`landing/`](landing/) deploys to GitHub Pages via [`.github/workflows/pages.yml`](.github/workflows/pages.yml).

## Layout

```
app/        Android client
server/     Cloudflare Worker + Durable Objects
landing/    static landing page (GitHub Pages)
docs/       design spec, protocol, screenshots
```

## Status

Working personal project, still in development. Not on the Play Store yet.
