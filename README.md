<p align="center">
  <img src="docs/assets/logo.svg" width="120" height="120" alt="Orbo Logo" />
</p>

<h1 align="center">Orbo</h1>

<p align="center"><em>Find anything, launch faster.</em></p>

<p align="center"><em>An original Android launcher — flat coral shapes, calm typography, and your most-used apps always within reach. Later to become part of a LineageOS-based OS.</em></p>

<p align="center">
  <a href="https://developer.android.com"><img src="https://img.shields.io/badge/Android-minSdk%2026-000000?style=flat-square&amp;logo=android&amp;logoColor=white" alt="Android minSdk 26"></a>
  <a href="https://kotlinlang.org"><img src="https://img.shields.io/badge/Kotlin-2.3.20-7F52FF?style=flat-square&amp;logo=kotlin&amp;logoColor=white" alt="Kotlin 2.3.20"></a>
  <a href="https://developer.android.com/compose"><img src="https://img.shields.io/badge/Jetpack%20Compose-BOM%202026.03.01-FF6B57?style=flat-square&amp;logo=jetpackcompose&amp;logoColor=black" alt="Jetpack Compose"></a>
  <a href="#privacy"><img src="https://img.shields.io/badge/Privacy-No%20INTERNET%20permission-000000?style=flat-square&amp;logo=adblock&amp;logoColor=white" alt="No INTERNET permission"></a>
  <a href="design-kit/src/main/res/raw/manrope_ofl.txt"><img src="https://img.shields.io/badge/Font-Manrope%20OFL%201.1-30363d?style=flat-square" alt="Manrope font, OFL 1.1"></a>
  <br>
  <a href="https://github.com/jojin1709/orbo"><img src="https://img.shields.io/github/stars/jojin1709/orbo?style=social" alt="GitHub stars"></a>
  <a href="https://github.com/sponsors/jojin1709"><img src="https://img.shields.io/github/sponsors/jojin1709?style=social&amp;label=Sponsor" alt="GitHub Sponsors"></a>
</p>

<p align="center">Kotlin + Jetpack Compose · No analytics, ads, or Google Play services · Light &amp; dark · Local-only “most used”</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#design">Design</a> ·
  <a href="#build">Build</a> ·
  <a href="#privacy">Privacy</a> ·
  <a href="#status--roadmap">Status</a>
</p>

<p align="center">Made in India 🇮🇳 by <a href="https://github.com/jojin1709">JOJIN JOHN</a> · <a href="https://github.com/sponsors/jojin1709">❤️ Sponsor me</a></p>

<sub>Orbo is an original launcher. It is designed to look like itself — not stock Android, LineageOS, or iOS. It works as the default Home app and launches your real installed apps.</sub>

---

## Features

- **Home screen, minus the clutter** — a time-aware greeting (with your optional on-device name) and date over large cropped coral circles, with your **most-used apps at the bottom**.
- **Swipe up to search** — swipe up or tap the 8dp search bar: keyboard opens automatically, results filter as you type, tap or hit Enter to launch, Back/swipe-down closes. Empty query shows every installed app A–Z.
- **Half-circle app dial** — tap or drag the coral corner handle (bottom-right, above the nav bar) and apps fan out on an arc. 56dp tiles, Back or tap-outside closes.
- **Real Home app** — declares `MAIN` + `HOME` + `DEFAULT`, can be set as the default launcher from Orbo's own Settings (or system Settings), and Back never closes it.
- **Settings** (gear button, top-right) — theme System/Light/Dark override, greeting name, default-Home status/request, reset most-used, Phone Settings shortcut, and About.
- **Private by construction** — **no `INTERNET` permission**, no analytics, no ads, no Google Play services. “Most used” is counted locally on-device, so nothing to ask permission for.
- **Light & dark, edge-to-edge** — true off-white/black themes with real system-bar insets and short (150–300 ms) animations that respect the system animations-off setting. No fake status bars, ever.
- **One bundled font** — Manrope (variable, OFL) ships inside the app. No downloads at runtime.
- **Original app icon** — coral orbit mark (adaptive icon), no stock artwork.

<sub>Built and verified on an emulator only — see <a href="#what-is-not-tested-yet">What is not tested yet</a>. Widgets, folders, and icon packs are out of scope for v1. All five core apps, **Orbo Store**, and **PC Link (USB phase)** — the **Orbo Link** phone app plus the `orbo-link` desktop CLI — are shipped, and the zero-tracking **website** is live at <a href="https://jojin1709.github.io/orbo-site/">jojin1709.github.io/orbo-site</a> (source: `website/`). The wider ecosystem (PC Link LAN phase, Installer, OS…) is a proposal in <a href="ECOSYSTEM.md">ECOSYSTEM.md</a>.</sub>

---

## Core apps (shipped)

All core apps are separate APKs on `:design-kit`, with **no `INTERNET` permission** and `allowBackup="false"`. Each is built and emulator-verified (`orbo-test`); real-phone verification is still pending.

| App | Module / package | What it does |
| :--- | :--- | :--- |
| **Orbo Notes** | `apps/notes` (`org.orbo.notes`) | Local Room storage; create/edit with auto-save, search, pin, delete with undo, SAF JSON export/import with bounded input limits. See [`apps/notes/PLAN.md`](apps/notes/PLAN.md). |
| **Orbo Files** | `apps/files` (`org.orbo.files`) | SAF folder-picker-only access (zero permissions); browse, open with system viewer, current-folder search, sort, new folder, rename, verified copy/move that never overwrites, share, delete with confirmation. See [`apps/files/PLAN.md`](apps/files/PLAN.md). |
| **Orbo Gallery** | `apps/gallery` (`org.orbo.gallery`) | Local photos/videos timeline grouped by month, albums by folder, full-screen image viewer with prev/next and share, video open via system player. Media-read permission asked only when needed, with a zero-permission SAF folder fallback when denied. See [`apps/gallery/PLAN.md`](apps/gallery/PLAN.md). |
| **Orbo Dialer** | `apps/dialer` (`org.orbo.dialer`) | Zero-permission dial pad via `ACTION_DIAL` with live number formatting; optional read-only contacts and call log requested at need with working denied states. No `CALL_PHONE`, no default-dialer role claim in v1. See [`apps/dialer/PLAN.md`](apps/dialer/PLAN.md). |
| **Orbo Messages** | `apps/messages` (`org.orbo.messages`) | Read-only SMS conversations and threads in Orbo design, with search and `ACTION_SENDTO` reply hand-off to your default SMS app. `READ_SMS` requested at need with a working denied state; no `SEND_SMS`, no default-SMS role claim in v1. See [`apps/messages/PLAN.md`](apps/messages/PLAN.md). |
| **Orbo Store** | `apps/store` (`org.orbo.store`) | The only Orbo app with declared `INTERNET`: loads a user-configured ECDSA-signed static catalog, verifies its signature with an embedded public key, verifies each APK's SHA-256 as it downloads, then hands off to the system installer. No analytics, accounts, ads, or GMS; signed catalog tooling at [`tools/catalog/CatalogTool.java`](tools/catalog/CatalogTool.java). See [`apps/store/PLAN.md`](apps/store/PLAN.md). |

---

## PC Link (USB phase shipped)

**Orbo Link** (`apps/link`, `org.orbo.link`) on the phone and **`orbo-link`** (`tools/pc-link`, Rust) on the PC. This first phase is **USB-only with zero Android permissions** — no `INTERNET`, no storage permission, no notification access, `allowBackup="false"`.

- **How it connects:** the phone listens on an Android abstract local socket (`orbo_link_v1`) only while the Orbo Link screen is open and the PC Link switch is on, and the PC reaches it through the user's own `adb forward`. The listener is kept alive while the system file picker is in front for “Send a file to PC” and closes again when you leave Orbo Link.
- **Pairing:** X25519 ECDH (ephemeral + static) → HKDF-SHA256 → ChaCha20-Poly1305. Both sides show the same 6-digit code; the PC asks you to type the phone's code, then the phone shows Approve / Reject. A pairing record stores only the other device's public key, name, and date.
- **What it moves (v1):** one file at a time in each direction (≤ 200 MiB, SHA-256 verified, temp file + rename, never overwrites) and text/links (≤ 64 KiB) into the phone's private inbox. Notification mirroring and clipboard sync are not in v1.
- **Phone screen:** PC Link switch, pairing card, connected PC, “Send a file to PC” via the system file picker (no permission needed), paired PCs with Forget, inbox texts/links (Copy, Open only `http(s)` links, Delete) and received files (Open via FileProvider, Share, Delete).
- **Desktop CLI:** `orbo-link pair | peers | unpair <id|name> | status | push <text...> | send <file> | receive [--out DIR]`; `--state-dir`/`ORBO_LINK_STATE`, `--adb`/`--serial`/`ORBO_ADB` for USB, or `--endpoint host:port`.
- **Not yet:** the **LAN phase** (TCP + NSD `_orbolink._tcp`, which would declare `INTERNET` with the justification in [`ECOSYSTEM.md`](ECOSYSTEM.md)) is not built, so the Store is still the only Orbo app with `INTERNET`.
- Protocol: [`docs/PC_LINK_PROTOCOL.md`](docs/PC_LINK_PROTOCOL.md) · Plan: [`apps/link/PLAN.md`](apps/link/PLAN.md).

---

## Website (published)

**Live at <https://jojin1709.github.io/orbo-site/>** — a static, zero-tracking project site on the same design tokens as the apps: self-hosted **Manrope** + OFL, original app icons, emulator screenshots with dummy data, light/dark themes (system default), and one optional script for the theme toggle. No analytics, cookies, beacons, ads, GMS, or third-party fonts/scripts/CSS/images — every resource is same-origin, and all content and navigation work with JavaScript disabled.

The source is `website/` in this repo; the published site is a copy of `website/` without `PLAN.md` in the separate public [`orbo-site`](https://github.com/jojin1709/orbo-site) repo, served by GitHub Pages from `main` root (free Pages cannot serve this private repo).

| Page | What it covers |
| :--- | :--- |
| `website/index.html` | Hero, what Orbo is, the seven shipped apps, screenshots, privacy summary, roadmap snapshot |
| `website/apps.html` | Launcher, Notes, Files, Gallery, Dialer, Messages, and Store: description, permissions, status, screenshot |
| `website/privacy.html` | Permission table, full internet register, Store download rules, what the site itself stores (nothing but an optional `orbo-theme` preference) |
| `website/roadmap.html` | Phase 0–7 build order with honest status, open/answered decisions, “not tested yet” list |
| `website/404.html` | Not-found page with the same navigation (uses `<base href="/orbo-site/">` for the project-site path) |

Preview locally from `E:\orbo` (any static server works), for example `node E:\dev\temp\site-serve.mjs E:\orbo\website 8123` or `python -m http.server 8123 --directory website` when Python is available; the site uses relative links so it works at a domain root or under `/orbo-site/`.

**To redeploy:** copy `website/` (everything except `PLAN.md`) into a clone of `orbo-site` and push to `main`; Pages rebuilds automatically. Plan and decisions: [`website/PLAN.md`](website/PLAN.md).

---

## Screenshots

Current home screen on the `orbo-test` emulator — cropped coral circles, greeting with on-device user name, the 8dp search bar (swipe up or tap for the full A–Z app search), Most Used tiles at the bottom, gear button for Settings (Phone Settings lives inside it), and the coral dial handle at bottom-right, in light and dark.

| Light | Dark |
| :---: | :---: |
| <img src="docs/assets/screens/orbo-light.png" alt="Orbo light theme preview" width="100%" /> | <img src="docs/assets/screens/orbo-dark.png" alt="Orbo dark theme preview" width="100%" /> |
| **Light — `#F5F3EE` / `#000000`** | **Dark — `#000000` / `#F5F3EE`** |

Reference design mockups live in [`design/`](design/): [light & dark themes](design/Orbo%20Launcher%20Light%20and%20Dark%20Themes.png) and the [phone home screen](design/Minimalist%20Coral%20Smartphone%20UI%20Duo.png) (its lock-screen half is a later OS phase, not this app).

---

## Design

Three brand colors. Nothing else is decoration.

| Token | Value | Use |
| :--- | :--- | :--- |
| Off-white | `#F5F3EE` | Light background, dark-mode text |
| Black | `#000000` | Light text, dark background |
| Coral | `#FF6B57` | Large circles, corner handle, dial accents |

- **Flat** — large coral circle shapes cropped at the edges. No gradients, glow, blur, or stock-Material styling.
- **8dp corners** on the search bar and cards. No pills.
- **Manrope** everywhere, bundled with its [OFL licence](design-kit/src/main/res/raw/manrope_ofl.txt).
- **Original icons only**, touch targets of at least **48dp**, light and dark mode.
- Coral is for big shapes — never body text on off-white (contrast first).

The full rules are in [`AGENTS.md`](AGENTS.md) and [`.opencode/skills/orbo-design/SKILL.md`](.opencode/skills/orbo-design/SKILL.md). Where a mockup and the written design disagree, the written design wins: no pill search, no YouTube branding, no fake status bar.

---

## Build

> This is a private repository — you'll need access to clone it.

**Prerequisites:** JDK 17+, Android SDK (API 36 platform + build-tools), Git.

```powershell
git clone https://github.com/jojin1709/orbo.git
cd orbo

# Point Gradle/SDK at your local SDK (never commit local.properties)
#   sdk.dir=<your-android-sdk-path>
.\gradlew.bat assembleDebug
```

The debug APK lands at `app\build\outputs\apk\debug\app-debug.apk`. Install it on a phone with `adb install -r app\build\outputs\apk\debug\app-debug.apk`.

On the author's machine everything lives on `E:` — SDK in `E:\dev\android-sdk`, Gradle cache in `E:\dev\gradle-home`, temp in `E:\dev\temp` (see `E:\dev\set-orbo-env.ps1`). Nothing is written to other drives.

| Layer | Tech |
| :--- | :--- |
| Language / UI | Kotlin 2.3.20 · Jetpack Compose (BOM 2026.03.01) |
| Components | Material 3 primitives, fully re-tokenized in Orbo colors/type/shapes |
| Build | Gradle 9.1.0 · Android Gradle Plugin 9.0.1 · `compile/targetSdk 36`, `minSdk 26` |
| Font | Manrope variable (bundled, SIL OFL 1.1) |
| Design system | `:design-kit` Android library — tokens, theme, Manrope, coral circles (see `ECOSYSTEM.md`) |

---

## Privacy

- **No `INTERNET` permission** — verified in the merged manifest (`aapt2 dump permissions` shows only AndroidX's own internal permission).
- **No analytics, ads, tracking, or Google Play services.** No accounts, no sync, nothing leaves the phone.
- **Permissions only when needed** — and Orbo keeps working when they're denied. “Most used” needs none at all (local on-device counting).
- Accessibility basics are built in: 48dp+ targets, content descriptions on icon-only controls, and coral reserved for large shapes — body text is always black on off-white (light) or off-white on black (dark).

---

## Status & Roadmap

| Step | What | State |
| :--- | :--- | :--- |
| 1 | Setup: rules, skills, subagents, SDK on `E:\dev` | ✅ Done |
| A | Scaffold `org.orbo.launcher` (minSdk 26), first debug build | ✅ Done |
| B | Theme tokens, bundled Manrope + OFL, light/dark, edge-to-edge, previews | ✅ Done |
| C | Home-app basics: greeting/date, real app list, launch intents | ✅ Done |
| D | Most-used row (local counting, bottom of home) | ✅ Done |
| E | Swipe up → search | ✅ Done |
| F | Half-circle dial from the coral corner handle | ✅ Done |
| G | Basic settings (theme, set as default Home app, about) | ✅ Done |
| H | Review (UI match, accessibility, privacy), tests, on-device verification | ✅ Done |
| DK | `:design-kit` module: tokens, theme, Manrope + OFL, coral circle background | ✅ Done |
| N | Orbo Notes (`apps/notes`, Room, SAF export/import, import hardening) | ✅ Done (emulator-verified) |
| F | Orbo Files (`apps/files`, SAF-only, verified copy/move, no permissions) | ✅ Done (emulator-verified) |
| G | Orbo Gallery (`apps/gallery`, MediaStore timeline/albums, SAF denied fallback) | ✅ Done (emulator-verified) |
| D | Orbo Dialer (`apps/dialer`, zero-permission `ACTION_DIAL` pad, optional contacts/recents) | ✅ Done (emulator + phone pad verified) |
| M | Orbo Messages (`apps/messages`, read-only SMS viewer, `ACTION_SENDTO` reply) | ✅ Done (emulator-verified) |
| S | Orbo Store (`apps/store` + `tools/catalog`, signed catalog, SHA-256 verified download) | ✅ Done (emulator-verified against local catalog) |
| W | Website (`website/`, static zero-tracking site, GPL-3.0 code / CC BY 4.0 content) | ✅ Published at <https://jojin1709.github.io/orbo-site/> (source `website/`, public `orbo-site` Pages repo) |
| P | PC Link USB phase — Orbo Link (`apps/link`, zero permissions) + `orbo-link` CLI (`tools/pc-link`, Rust) | ✅ Done (emulator-verified end-to-end over `adb forward`; LAN phase pending) |

Details and decisions live in [`PLAN.md`](PLAN.md), [`ECOSYSTEM.md`](ECOSYSTEM.md), and each app's `PLAN.md`. Work happens in small steps — each one builds, fixes, and commits before the next begins.

---

## What is not tested yet

Honest list — everything in Features was verified on the `orbo-test` **emulator** (API 36, x86_64, hardware graphics) with screenshots in `test-shots/` and a clean logcat scan. The following are **not** verified:

- **No real phone yet** — OEM launchers/Settings intents, physical gesture-navigation (edge Back/Home beyond simulated swipes), and on-device role pickers vary by manufacturer.
- **TalkBack/screen-reader pass** — content descriptions exist, but no assistive-tech session has been run.
- **Rotation, process death, and font/display-size changes** — not exercised on device.
- **Animations-off toggle** — the code reads the system animator scale and uses 0 ms when it's off; the toggle itself wasn't flipped during testing.
- **Android Studio** — installed under `E:\dev\android-studio` with config/cache/plugins/logs redirected to `E:\dev`, but never launched.
- **Notes, Files, Gallery, Dialer, Messages, and Store on a real phone** — only Dialer's dial pad has been phone-checked so far (no calls placed; contacts/call-log permissions denied); full real-phone QA is pending. Gallery's video playback path has no dummy-video test yet, Dialer/Messages default roles, in-call UI, and SMS sending are not implemented in v1, and Store was tested only against a local signed catalog (no public hosting or production signing key yet).
- **Website** — the static site in `website/` is live at <https://jojin1709.github.io/orbo-site/>. It was verified locally in headless Chromium/Edge (via the Chrome DevTools Protocol): all five pages in light and dark at 1440px desktop and 390px mobile, plus a layout sweep of every page at 11 widths from 320px to 1440px; 28/28 files return 200, no external requests, no horizontal overflow, self-hosted Manrope loads, all images load, the decorative circles never sit under text, every visible control is at least 44px tall outside prose (nav/buttons/toggle are 48px), text/background contrast is at least 6.27:1, the theme toggle persists only `orbo-theme` and is hidden when scripts are off, and with JavaScript disabled every page follows the system colour scheme. The live deployment was also checked in headless Chromium (desktop/mobile, light/dark, toggle, no-JS, and the 404 page for a missing path). It has **not** been tested in Firefox, Safari, or on a physical phone, and there is no CI.
- **PC Link (USB phase)** — verified end-to-end on the `orbo-test` emulator with the `orbo-link` CLI over `adb forward`: wrong-code rejection, pairing + Approve, `status`, `push` text/link, PC→phone files (30 B and 150 KB, SHA-256 matched), phone→PC file through the real system file picker (140 KB, SHA-256 matched), duplicate-name inbox naming, opening a received file through FileProvider, Forget + unpair + re-pair, unpaired-PC refusal, switch off/on listener restart, and light/dark screenshots; Rust tests also cover hash/size mismatches, busy/reject paths, 200 MiB limit and filename rules. **Not tested:** a real phone or a physical USB cable (only emulator `adb forward`), a physical-phone pairing ceremony, transfers larger than 150 KB end-to-end, desktop Windows release signing, and the **LAN phase** (TCP + NSD + `INTERNET` permission), which is not built.
- **Installer and OS** in [`ECOSYSTEM.md`](ECOSYSTEM.md) are plans, not built software.

---

## Project Layout

```text
app/src/main/kotlin/org/orbo/launcher/
├── MainActivity.kt          # edge-to-edge entry point, theme/name/counts state
├── Navigation.kt            # Main + Settings destinations (root Back guard)
├── data/                    # app list query, launch counts, greeting name, theme pref
└── ui/
    ├── theme/               # Color / Type (Manrope) / Theme tokens / Animation
    ├── main/                # home, search, most-used, half-circle dial
    └── settings/            # theme, name, default Home, reset, Phone Settings, About
design-kit/                  # shared design system module (tokens/theme/font/components)
apps/notes/                  # Orbo Notes app (Room, local-only; see apps/notes/PLAN.md)
apps/files/                  # Orbo Files app (SAF-only; see apps/files/PLAN.md)
apps/gallery/                # Orbo Gallery app (MediaStore + SAF fallback; see apps/gallery/PLAN.md)
apps/dialer/                 # Orbo Dialer app (ACTION_DIAL + optional contacts/recents; see apps/dialer/PLAN.md)
apps/messages/               # Orbo Messages app (read-only SMS viewer; see apps/messages/PLAN.md)
apps/store/                  # Orbo Store client (declared INTERNET; see apps/store/PLAN.md)
apps/link/                   # Orbo Link PC Link phone app (USB phase, zero permissions; see apps/link/PLAN.md)
tools/catalog/               # Offline Java catalog signing tool (no private keys in repo)
tools/pc-link/               # orbo-link desktop CLI (Rust; USB via adb forward; see docs/PC_LINK_PROTOCOL.md)
docs/PC_LINK_PROTOCOL.md     # PC Link v1 protocol specification
website/                     # Static zero-tracking site source (live: jojin1709.github.io/orbo-site; see website/PLAN.md)
design/                      # reference mockups
docs/assets/                 # logo + README screenshots
LICENSE                      # GPL-3.0 source licence (website content: website/LICENSE, CC BY 4.0)
.opencode/skills/            # orbo-design + pinned Android skills
.opencode/agents/            # ui-designer · compose-dev · reviewer
```

---

## License & Policies

Orbo's source code is licensed under the **GNU General Public License, version 3 (GPL-3.0)** — see [`LICENSE`](LICENSE). Website content in `website/` (text, screenshots, logo, icons) is licensed under **CC BY 4.0**; the site's stylesheet and script are code under GPL-3.0 — see [`website/LICENSE`](website/LICENSE). The bundled **Manrope** font is under the [SIL Open Font License 1.1](design-kit/src/main/res/raw/manrope_ofl.txt) © 2018 The Manrope Project Authors.

- [AGENTS.md](AGENTS.md) · [PLAN.md](PLAN.md) · [LICENSE](LICENSE) · [Website licence](website/LICENSE) · [Manrope OFL](design-kit/src/main/res/raw/manrope_ofl.txt)

<p align="center">
  <sub>Developed by <strong>JOJIN JOHN</strong> · Independent project, not affiliated with Google, LineageOS, or Apple.</sub>
</p>
