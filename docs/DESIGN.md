# Yap — Design System & App Spec

> Name is a placeholder. Rename = `sed -i 's/Yap/<Name>/g'` + package rename.

## 1. Stack

| Layer | Choice | Why |
|---|---|---|
| UI | Jetpack Compose + Material 3 | fast, one language |
| State | ViewModel + `StateFlow`, manual DI | no Hilt ceremony |
| Local DB | Room (messages, chats, drafts, outbox) | offline-first |
| Network | OkHttp WebSocket + `kotlinx.serialization` | one socket, tiny |
| Push | FCM | free, background delivery |
| Server | Cloudflare Workers + Durable Objects (SQLite) | free tier, no VPS |
| Auth | username + password → HS256 JWT (30d) | no SMS cost |

Min SDK 26, target/compile SDK 35, AGP 8.7.3, Kotlin 2.1.21.

## 2. Brand

Icon: four rounded corners forming a plus-shaped negative space, gray `#545454`.

- **Seed color** `#545454` → monochrome Material 3 scheme. Dynamic color on Android 12+ (opt-out in Settings).
- **Accent** none. Monochrome is the identity; links and errors are the only hue.
- Icon: adaptive, background `#F5F5F5`, foreground mark `#545454`, monochrome layer for themed icons.
- App name in launcher: `Yap`.

## 3. Color roles (fallback static scheme)

Light: `primary #545454`, `onPrimary #FFFFFF`, `primaryContainer #E4E4E4`, `onPrimaryContainer #1B1B1B`,
`surface #FBFBFB`, `onSurface #1B1B1B`, `surfaceVariant #E2E2E2`, `onSurfaceVariant #4A4A4A`,
`outline #8C8C8C`, `outlineVariant #D6D6D6`, `surfaceContainer #F2F2F2`, `surfaceContainerHigh #ECECEC`,
`error #BA1A1A`.

Dark: `primary #C9C9C9`, `onPrimary #2A2A2A`, `primaryContainer #454545`, `onPrimaryContainer #E6E6E6`,
`surface #131313`, `onSurface #E6E6E6`, `surfaceVariant #4A4A4A`, `onSurfaceVariant #C4C4C4`,
`outline #9A9A9A`, `outlineVariant #3F3F3F`, `surfaceContainer #1C1C1C`, `surfaceContainerHigh #262626`,
`error #FFB4AB`.

Chat bubbles:
- mine: `#4F4F4F` / dark `#3D3D3D`, text white, corner 18dp with 6dp on the "tail" side
- theirs: `surfaceContainerHigh`, text `onSurface`
- max width 78% of screen, 2dp gap inside a grouped run, 8dp between senders

## 4. Typography

Latin/default: Roboto (system font — zero assets).
Farsi (`fa`): **YekanBakh** from `E:\Dev\Designing\Material\fonts\YEKANBAKH`, weights regular 04 / medium 05 / bold 06 / heavy 07. Bundled as `res/font/yekan_*.ttf`.

| Token | Size/Line (default) | Size/Line (fa) | Use |
|---|---|---|---|
| displaySmall | 32/40 | 32/46 | auth headline |
| headlineSmall | 24/32 | 24/38 | screen titles |
| titleLarge | 20/28 | 20/34 | app bar |
| titleMedium | 16/24 | 16/30 | chat name, sections |
| bodyLarge | 16/24 | 16/30 | message text, inputs |
| bodyMedium | 14/20 | 14/26 | previews |
| labelMedium | 12/16 | 12/20 | timestamps |
| labelSmall | 11/16 | 11/18 | badges |

Family is chosen by app locale (`fa` → YekanBakh, else system). Line height ×1.15 for fa to fit descenders.

## 5. Shape & spacing

- radius: 8 (chips), 12 (fields, cards), 18 (bubbles), 999 (avatars, badges)
- grid: 4 · 8 · 12 · 16 · 24; screen padding 16
- lists: 72dp rows, 40dp avatar, hairline `outlineVariant` divider inset 72dp
- app bar 56dp, composer 52dp, bottom nav 80dp

## 6. Screens

1. **Auth** — logo mark, username/password, toggle Login / Create account, inline errors. No email, no phone.
2. **Chats** — top bar: avatar (own profile) + search icon; list sorted by `updatedAt`; unread pill; FAB hidden, new-chat = search screen. Empty state: "No chats yet — find someone by @username".
3. **New chat** — search by exact/like username, result row → open DM immediately.
4. **Thread** — header avatar + name + presence/typing subtitle, back; day dividers; bubbles; typing indicator; composer with send; failed send = retry icon.
5. **Profile** — avatar, `@username`, display name, member since, Message button, own profile adds Edit/Logout.
6. **Settings** — Appearance (System/Light/Dark, dynamic color switch), Language (system default + 25 overrides), Account (edit name, change password, logout), About.
7. **Edit profile** — display name, avatar (v1.1), save.

Navigation: hand-rolled back stack (`sealed Screen` + `BackHandler`), no nav library.
Bottom nav: Chats · Settings (2 items, labels always visible).

## 7. Motion — iOS feel

Every state change animates with a spring. Rules:

- **Springs, not tweens.** `IosSpring` = `dampingRatio 0.78, stiffness 380`. Press feedback = `dampingRatio 0.82, stiffness 900`. No overshoot (`dampingRatio 1`) only for layout moves that must not wobble.
- **Touch:** every button, icon button, chat row, list row, nav item scales to 0.96–0.985 on press and springs back on release. Haptic tap on press (`VIRTUAL_KEY`), confirm haptic on send.
- **Screens:** push = slide in from End (1/3 width) + fade 180ms on a spring; pop = reverse from 1/4. Bottom bar slides/fades in only on tab screens. Back gesture mirrors automatically in RTL.
- **Messages:** bubble enters with scale 0.92→1 + fade on a spring (420 stiffness), status text crossfades Pending → time. Typing indicator = three dots bouncing on a 900ms keyframe loop with 120ms stagger.
- **Lists:** rows reorder with `animateItem(placementSpec = spring)`. Unread badge springs in/out with scale.
- **Send button:** scales with composer state (0.92 idle → 1 enabled), press bounce, haptic confirm.
- **Dialogs/sheets:** Material 3 defaults (scale+fade) are already iOS-like; keep them.
- **Tab icons:** selection animates through the M3 indicator; labels never shift layout.
- **Reduce motion:** respect `ValueAnimator.areAnimatorsEnabled()` — all custom springs fall back to `snap()` when the OS disables animator duration. Never block input on animation.
- No decorative loops, no parallax, no auto-animating chrome. Motion only confirms a user action or explains a transition.

## 8. Localization

Android resources, one `values-<lang>/strings.xml` per locale. 25 locales:
`en` (default), `fa`, `ar`, `az`, `bn`, `de`, `es`, `fr`, `he`, `hi`, `id`, `it`, `ja`, `ko`, `ms`, `nl`, `pl`, `pt`, `ru`, `th`, `tr`, `uk`, `ur`, `vi`, `zh`.

- RTL: `fa`, `ar`, `he`, `ur` — full mirroring, bubbles align by `isMine` not by direction.
- Fonts: `fa` → YekanBakh; `ar`/`ur`/`he` → system.
- Numbers and times via locale-aware `NumberFormat` / `DateFormat`, never hardcoded `HH:mm`.
- Dates in Gregorian for v1 (Persian calendar = later task).
- Per-app language: `AppCompatDelegate.setApplicationLocales()` (`androidx.appcompat:appcompat` + `locales_config.xml`, Android 13 settings integration).
- All strings in resources; zero user-visible literals in Kotlin.

## 9. Data / offline

Room is the UI source of truth. Sync model: per-chat monotonic `seq`.
- open chat → `GET /chats/:id/messages?after=<lastSeq>`
- send → insert to `outbox` with `cid` (uuid), show as pending, retry with same `cid` (server dedupes)
- inbox → update `chats.lastMessage/unread` from WS events
- logout → wipe DB, clear token

## 10. Perf budgets

cold start < 1.2s on Pixel 8 Pro emulator; chat list 60fps scroll; APK < 6MB (YekanBakh ~1MB);
no main-thread IO; WS reconnect with backoff 1/2/4/8/30s + immediate on network available.
