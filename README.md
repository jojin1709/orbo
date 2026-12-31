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
  <a href="#privacy"><img src="https://img.shields.io/badge/Privacy-Zero%20tracking-000000?style=flat-square&amp;logo=adblock&amp;logoColor=white" alt="Zero-tracking privacy"></a>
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

- **Home screen, minus the clutter** — a time-aware greeting (with your optional on-device name) and date over large cropped coral circles, with your **most-used apps at the bottom**. A staggered entrance, a slowly drifting coral circle, a bobbing search chevron and press-scale feedback add motion — and all of it turns off with the system animations setting.
- **Swipe up to search** — swipe up (the home lifts and fades with your finger) or tap the search bar: the full A–Z app list opens with **no keyboard**. Tap the field to raise the keyboard; results filter as you type with label matches highlighted, tap or hit Enter to launch, and Back (keyboard first) or swipe down on the field closes.
- **Half-circle app dial** — tap or drag the coral corner handle (bottom-right, above the nav bar) and apps fan out on an arc in 56dp tiles. Drag across the arc to highlight a tile (coral ring, slight scale, haptic tick, selected-app label chip) and release on it to launch; tap still works, and Back or tap-outside closes.
- **One icon family** — the launcher icon is a coral field with a cream orbit ring, black core and cream satellite (plus a monochrome layer for themed icons); the Orbo apps share the same coral-field / cream-glyph icon family.
- **Real Home app** — declares `MAIN` + `HOME` + `DEFAULT`, can be set as the default launcher from Orbo's own Settings (or system Settings), and Back never closes it.
- **Settings** (sliders button, top-right) — theme System/Light/Dark override, greeting name, default-Home status/request, reset most-used, Phone Settings shortcut, and About.
- **Private by construction** — **no `INTERNET` permission**, no analytics, no ads, no Google Play services. “Most used” is counted locally on-device, so nothing to ask permission for.
- **Light & dark, edge-to-edge** — true off-white/black themes with real system-bar insets and short (150–300 ms) animations that respect the system animations-off setting. No fake status bars, ever.
- **One bundled font** — Manrope (variable, OFL) ships inside the app. No downloads at runtime.
- **Original app icon** — coral orbit mark (adaptive icon), no stock artwork.

<sub>Built and verified on an emulator only — see <a href="#what-is-not-tested-yet">What is not tested yet</a>. Widgets, folders, and icon packs are out of scope for v1. All five core apps, **Orbo Store**, **PC Link (USB + LAN)** — the **Orbo Link** phone app plus the `orbo-link` desktop CLI — and the **Orbo Installer** CLI (`orbo-installer`: verification, verified downloads, app sideload, flash safety gates; real flashing untested) are shipped, and the zero-tracking **website** is live at <a href="https://jojin1709.github.io/orbo-site/">jojin1709.github.io/orbo-site</a> (source: `website/`). The OS image is still a proposal in <a href="ECOSYSTEM.md">ECOSYSTEM.md</a>; Stage 7a tooling (Orbo layer scripts + 7a runbook, emulator-verified only) is in <a href="https://github.com/jojin1709/orbo-os">orbo-os</a> — the first v1-alpha LineageOS 22.2 GSI `system.img` is built and cryptographically verified, but **not flashed or booted yet**.</sub>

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
| **Orbo Store** | `apps/store` (`org.orbo.store`) | Declares `INTERNET` (the other declared user is Orbo Link's local socket): loads a user-configured ECDSA-signed static catalog, verifies its signature with an embedded public key, verifies each APK's SHA-256 as it downloads, then hands off to the system installer. No analytics, accounts, ads, or GMS; signed catalog tooling at [`tools/catalog/CatalogTool.java`](tools/catalog/CatalogTool.java). See [`apps/store/PLAN.md`](apps/store/PLAN.md). |
| **Orbo Link** | `apps/link` (`org.orbo.link`) | Phone side of PC Link. Declares only `INTERNET`, solely for the direct LAN socket/NSD to a paired PC on your own network (no external endpoints, relay, or analytics). USB or LAN, pairs with a 6-digit code, inbox for texts/links/files. See [PC Link](#pc-link-shipped). |

---

## PC Link (shipped)

**Orbo Link** (`apps/link`, `org.orbo.link`) on the phone and **`orbo-link`** (`tools/pc-link`, Rust) on the PC. Two transports for the same encrypted stream: **USB** (via the user's own `adb forward`) and **LAN** (direct TCP on your own network, discovered over mDNS). No account, no cloud, no relay, no analytics; `allowBackup="false"`.

- **Permissions:** Orbo Link declares only `INTERNET`, because Android requires it for *any* TCP socket and NSD, even a LAN-only one. It is used solely for the direct link to a paired PC on your own network — **LAN/USB peer link only; no external endpoints, no relay, no analytics** (see the [Internet register](ECOSYSTEM.md#internet-register)). No storage permission (the file picker uses SAF) and no notification access.
- **How it connects:** both listeners exist only while the Orbo Link screen is open (or the system file picker is in front for “Send a file to PC”) and the PC Link switch is on. **USB:** the phone listens on an Android abstract local socket (`orbo_link_v1`), reached through `adb forward`. **LAN:** the phone listens on TCP port 47821 (or an ephemeral fallback) and advertises `_orbolink._tcp.` via Android NSD (TXT `v=1`, `id=<device_id>`); the phone shows `LAN: <ip>:<port>`. The desktop CLI finds it with a built-in mDNS browser (`orbo-link discover`, `--lan`; binds UDP 5353 with address reuse, joins `224.0.0.251` and queries from port 5353 on every active IPv4 interface, as Android NSD expects) or dials `--endpoint host:port` directly.
- **Pairing:** X25519 ECDH (ephemeral + static) → HKDF-SHA256 → ChaCha20-Poly1305. Both sides show the same 6-digit code; the PC asks you to type the phone's code, then the phone shows Approve / Reject. A pairing record stores only the other device's public key, name, and date. Pairing and sessions are identical on USB and LAN.
- **What it moves (v1):** one file at a time in each direction (≤ 200 MiB, SHA-256 verified, temp file + rename, never overwrites) and text/links (≤ 64 KiB) into the phone's private inbox. Notification mirroring and clipboard sync are not in v1.
- **Phone screen:** PC Link switch, LAN address while listening, pairing card, connected PC, “Send a file to PC” via the system file picker, paired PCs with Forget, inbox texts/links (Copy, Open only `http(s)` links, Delete) and received files (Open via FileProvider, Share, Delete).
- **Desktop CLI:** `orbo-link pair | peers | unpair <id|name> | status | push <text...> | send <file> | receive [--out DIR] | discover`; `--state-dir`/`ORBO_LINK_STATE`, `--adb`/`--serial`/`ORBO_ADB` for USB, `--lan` for LAN discovery, or `--endpoint host:port`.
- **Verified:** on the `orbo-test` emulator over USB and TCP end-to-end (pairing, status, push, files both ways; NSD register/unregister in logcat). On a physical Android 13 phone (`SM-A032F`, debug APK over wireless debugging) on the user's own Wi-Fi LAN: mDNS discovery from the desktop, wrong-code reject + real pairing/Approve, `status`, `push`, PC→phone files up to 3 MB and phone→PC 2 MB via the system picker (SHA-256 matched), duplicate naming, and NSD/TCP listener lifecycle on switch off/on and screen hide/show. **Not verified yet:** a physical USB cable, transfers larger than 3 MB end-to-end, IPv6 LAN, multicast-blocked networks, multiple phones at once, other Android versions/OEMs, and a Windows release build of `orbo-link`.
- Protocol: [`docs/PC_LINK_PROTOCOL.md`](docs/PC_LINK_PROTOCOL.md) · Plan: [`apps/link/PLAN.md`](apps/link/PLAN.md).

---

## Installer (shipped)

**`orbo-installer`** (`tools/installer`, Rust, single ~0.5 MB release `.exe`, no runtime to install) is the PC-side CLI: it verifies Orbo downloads, lists phones, sideloads Store packages over `adb`, and flashes Orbo OS system images with `fastboot` behind plain-language checks at every destructive step. It shells out to the `adb`/`fastboot`/`curl` you already have; it never bundles or downloads them.

- **Commands:** `verify` (SHA-256/size and ECDSA P-256 signatures over any file, or a signed `orbo-os-image/v1` manifest, optionally checking `--image`), `fetch <url> --out <file>` (download only what you name, verified by `--sha256` and/or a detached `--sig`/`--sig-url`), `catalog` (verify/list a Store catalog v1, local files or `--url`), `devices` (adb + fastboot devices with plain-language state hints), `sideload` (verify the signed catalog and the app's SHA-256 from a local `--apk` or a verified download, then `adb -s <serial> install -r`), `flash` (below).
- **Signatures:** the same scheme as the Store catalog — ECDSA P-256 / SHA256withECDSA over the exact raw file bytes, base64 ASN.1 DER `.sig`; public keys via `--pubkey` (SPKI DER, PEM, base64, or raw 65-byte SEC1 point). No private key is ever read, stored, or accepted. The repo carries only a throwaway test public key for fixtures; the production key is still pending, so `--pubkey` is always explicit.
- **Flash safety:** the image's SHA-256/size is verified against the signed manifest (or explicit `--sha256`/`--size`) **before any device command**; exactly one fastboot device (or `--serial`); `getvar product` must be readable and match the manifest's `products` allowlist (empty = any product, warned) or `--product`; `getvar unlocked` must be `yes` — the installer **never** unlocks, wipes, or bypasses a locked bootloader; the plan shows the release, image, hash, products, device, fastbootd/bootloader mode, slot if reported and the exact commands, with a fastbootd notice (`adb reboot fastboot`) when `is-userspace: no`; you must type `FLASH` unless you pass `--yes`; it runs only `fastboot -s <serial> flash system <image>` (success requires exit 0, a `Writing … system … OKAY` line and no `FAILED`) and runs `fastboot -s <serial> reboot` only with `--reboot` after success. It never erases, wipes, changes slots, or runs `flashing unlock`/`oem unlock`.
- **Internet optional, declared:** the network is touched only through the system `curl`, only when you pass a URL (`fetch`, `catalog --url`, `sideload --catalog-url`/without `--apk`, or an explicit manifest/image download). HTTPS is enforced on requests and redirects; plain `http://` only for loopback (`127.0.0.1`, `localhost`, `[::1]`). Downloads go to a temp file, are size-capped, verified before the file appears, never overwrite, and are deleted on failure. `verify`, `devices`, local `sideload`, and `flash` are fully offline. No telemetry, no update checks, no state files.
- **Verified:** `cargo test --offline` — 93 tests (63 library unit tests + 30 CLI integration tests): SHA-256/ECDSA vectors and failures, strict manifest/catalog parsing, URL/TLS rules, real `curl` against a loopback HTTP server for `catalog --url` and `fetch` (success/404/hash mismatch/`--max-bytes`/overwrite refusal), fake `adb`/`fastboot` `.cmd` tools recording exact arguments for `devices`, `sideload` and every `flash` gate (typed `FLASH` vs cancel/EOF, `--yes`, `--reboot`, locked bootloader, product mismatch, generic manifest, tampered image, failed flash, exit 0 without write confirmation, failed reboot). Real tools: `orbo-installer devices` with real `adb`/`fastboot` listed the physical phone over wireless debugging and `emulator-5554`; real `sideload` of `link-debug.apk` to `emulator-5554` succeeded from a local `--apk` and through the verified-download path (`--catalog-url` on a loopback server, real `curl`, SHA-256 checked, `adb install -r`, temp APK removed).
- **Not verified yet:** flashing any image on any device (needs an unlocked device + a Phase 7 image), fastbootd/dynamic partitions, A/B slots, real `getvar` output on physical hardware, production-key signing/pinning, non-Windows builds. Real `adb`/`fastboot` usage was on the emulator and wireless-debugging phone only. Plan and step log: [`tools/installer/PLAN.md`](tools/installer/PLAN.md).

---

## Website (published)

**Live at <https://jojin1709.github.io/orbo-site/>** — a static, zero-tracking project site on the same design tokens as the apps: self-hosted **Manrope** + OFL, original app icons, emulator screenshots with dummy data, light/dark themes (system default), and one optional script for the theme toggle. No analytics, cookies, beacons, ads, GMS, or third-party fonts/scripts/CSS/images — every resource is same-origin, and all content and navigation work with JavaScript disabled.

The source is `website/` in this repo; the published site is a copy of `website/` without `PLAN.md` in the separate public [`orbo-site`](https://github.com/jojin1709/orbo-site) repo, served by GitHub Pages from `main` root (free Pages cannot serve this private repo).

| Page | What it covers |
| :--- | :--- |
| `website/index.html` | Hero, what Orbo is, the eight shipped apps, screenshots, privacy summary, roadmap snapshot |
| `website/apps.html` | Launcher, Notes, Files, Gallery, Dialer, Messages, Store, and Orbo Link: description, permissions, status, screenshot |
| `website/privacy.html` | Permission table, full internet register, Store download rules, PC Link rules, what the site itself stores (nothing but an optional `orbo-theme` preference) |
| `website/roadmap.html` | Phase 0–7 build order with honest status, open/answered decisions, “not tested yet” list |
| `website/404.html` | Not-found page with the same navigation (uses `<base href="/orbo-site/">` for the project-site path) |

Preview locally from `E:\orbo` (any static server works), for example `node E:\dev\temp\site-serve.mjs E:\orbo\website 8123` or `python -m http.server 8123 --directory website` when Python is available; the site uses relative links so it works at a domain root or under `/orbo-site/`.

**To redeploy:** copy `website/` (everything except `PLAN.md`) into a clone of `orbo-site` and push to `main`; Pages rebuilds automatically. Plan and decisions: [`website/PLAN.md`](website/PLAN.md).

---

## Screenshots

Current home screen on the `orbo-test` emulator — cropped coral circles, the orbit brand mark, greeting with on-device user name, the 8dp search bar (swipe up or tap for the full A–Z app search, keyboard only after tapping the field), Most Used tiles at the bottom, the sliders Settings button (Phone Settings lives inside it), and the coral dial handle at bottom-right, in light and dark.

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

- **`INTERNET` only where declared** — the Launcher, Design Kit and all five core apps declare no `INTERNET` (verified in their merged manifests; `aapt2 dump permissions` shows only AndroidX's own internal permission). Two apps declare it, each for one job: **Orbo Store** (user-initiated catalog + APK downloads, signature/SHA-256 verified) and **Orbo Link** (Android requires it for any LAN socket; used only for the direct link to a paired PC on your own network, no external endpoints, relay, or analytics). The full list is the [Internet register](ECOSYSTEM.md#internet-register).
- **No analytics, ads, tracking, or Google Play services.** No accounts, no cloud sync; apart from Store downloads and the direct PC link, nothing leaves the phone.
- **Permissions only when needed** — and Orbo keeps working when they're denied. “Most used” needs none at all (local on-device counting); `INTERNET` is a normal install-time permission with no runtime prompt, while Gallery's media reads and Dialer/Messages' contacts/calls/SMS are requested at the moment of use with working denied states.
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
| P | PC Link — Orbo Link (`apps/link`; USB + LAN, declares only `INTERNET` for the local socket) + `orbo-link` CLI (`tools/pc-link`, Rust; USB via `adb forward`, LAN via mDNS/`--lan`/`--endpoint`) | ✅ Done (emulator-verified end-to-end over `adb forward` and TCP; LAN path verified on a physical Android 13 phone over Wi-Fi; physical USB cable pending) |
| I | Orbo Installer (`tools/installer`, Rust CLI `orbo-installer`: verify, fetch, catalog, devices, sideload, flash safety gates) | ✅ Done (93 tests; real `adb`/`curl` on the emulator; fake `fastboot` only — real flashing pending an unlocked device + a Phase 7 image) |
| O | Orbo OS Stage 7a toolkit — [`orbo-os`](https://github.com/jojin1709/orbo-os): layer scripts (signed catalog + `orbo-installer sideload` of the 8 apps + Orbo Launcher as default Home) and the 7a runbook. Stage 7b source-tree kit — [`os/vendor-orbo/`](os/vendor-orbo/): prebuilt APK `Android.bp` (presigned, privileged launcher, gallery overrides), `orbo_gsi.mk`, two static theme RROs, sample local manifest, `pack-apks.ps1` + README | 🔶 Tooling ready (7a emulator-verified only: 59/59 checks; 7b kit static/`aapt2` checks: 29/29, 0 warnings after the dex fix; runbook written; first v1-alpha LineageOS 22.2 GSI `system.img` built on Azure and cryptographically verified with `orbo-installer`, **not flashed or booted yet**, no Quick Settings theming live; still needs an unlockable spare device, flash/boot validation, production keys and hosting) |

Details and decisions live in [`PLAN.md`](PLAN.md), [`ECOSYSTEM.md`](ECOSYSTEM.md), and each app's `PLAN.md`. Work happens in small steps — each one builds, fixes, and commits before the next begins.

---

## What is not tested yet

Honest list — everything in Features was verified on the `orbo-test` **emulator** (API 36, x86_64, hardware graphics) with screenshots in `test-shots/` and a clean logcat scan. The following are **not** verified:

- **Real-phone QA beyond Dialer's dial pad and Orbo Link's LAN path** — OEM launchers/Settings intents, physical gesture-navigation (edge Back/Home beyond simulated swipes), real-finger launcher gestures (swipe-up search, dial drag-select, swipe-down close), and on-device role pickers vary by manufacturer.
- **TalkBack/screen-reader pass** — content descriptions exist, but no assistive-tech session has been run.
- **Rotation, process death, and font/display-size changes** — not exercised on device.
- **Launcher motion on a physical device** — the system animations-off path was exercised on `orbo-test` for launcher UX v2 (`animator_duration_scale 0`: search and dial open instantly, no ambient drift) and the Compose UI tests run with motion disabled; the real-time animations were only seen on the emulator, and the themed-icon (monochrome) layer has not been seen on a launcher that renders themed icons.
- **Android Studio** — installed under `E:\dev\android-studio` with config/cache/plugins/logs redirected to `E:\dev`, but never launched.
- **Notes, Files, Gallery, Dialer, Messages, and Store on a real phone** — among these only Dialer's dial pad has been phone-checked so far (no calls placed; contacts/call-log permissions denied); full real-phone QA is pending. Orbo Link is covered separately below. Gallery's video playback path has no dummy-video test yet, Dialer/Messages default roles, in-call UI, and SMS sending are not implemented in v1, and Store was tested only against a local signed catalog (no public hosting or production signing key yet).
- **Website** — the static site in `website/` is live at <https://jojin1709.github.io/orbo-site/>. It was verified locally in headless Chromium/Edge (via the Chrome DevTools Protocol): all five pages in light and dark at 1440px desktop and 390px mobile, plus a layout sweep of every page at 11 widths from 320px to 1440px; no external requests, no horizontal overflow, self-hosted Manrope loads, all images load, the decorative circles never sit under text, every visible control is at least 44px tall outside prose (nav/buttons/toggle are 48px), text/background contrast is at least 6.27:1, the theme toggle persists only `orbo-theme` and is hidden when scripts are off, and with JavaScript disabled every page follows the system colour scheme. The live deployment was also checked in headless Chromium (desktop/mobile, light/dark, toggle, no-JS, and the 404 page for a missing path). After the PC Link update (Orbo Link added as the eighth app, two declared-`INTERNET` apps, stale "publication pending" text removed, new icon/screenshot) it was re-verified locally — static audit PASS, a 22-job matrix over desktop/mobile/320px, light/dark and JS on/off with min contrast 6.57:1 and no console errors, plus visual spot checks — and republished; 29/29 published files (and the 404 path) were checked live for content match. It was updated and republished once more for the real-phone LAN verification (index hero note and roadmap snapshot, Orbo Link section on apps, roadmap phase 5 and untested list), re-verified locally with the same static audit and 22-job matrix (min contrast 6.57:1, no console errors), pushed to `orbo-site` (`6421d87`), and 29/29 published files plus 404 were byte-matched live. It has **not** been tested in Firefox, Safari, or on a physical phone, and there is no CI.
- **PC Link** — verified end-to-end on the `orbo-test` emulator with the `orbo-link` CLI over **USB** (`adb forward` to the abstract socket) and over **TCP** (`adb forward tcp:47821 tcp:47821` plus `--endpoint 127.0.0.1:47821`): wrong-code rejection, pairing + Approve, `status`, `push` text/link, PC→phone files (30 B and 150 KB, SHA-256 matched), phone→PC file through the real system file picker (140 KB, SHA-256 matched), duplicate-name inbox naming, opening a received file through FileProvider, Forget + unpair + re-pair, unpaired-PC refusal, switch off/on and screen hide/show listener + NSD re-registration, light/dark screenshots; Rust tests also cover hash/size mismatches, busy/reject paths, 200 MiB limit, filename rules, and mDNS query/response parsing (compression pointers, TXT, IPv4/IPv6 preference, malformed packets). `aapt2` shows `INTERNET` plus AndroidX's auto receiver permission only.

  **Verified on a physical phone over Wi-Fi** (`SM-A032F`, Android 13, debug APK installed via wireless debugging, phone and PC on the same LAN): `orbo-link discover` found `55359ac8136de375  Orbo Link SM-A032F  192.168.18.38:47821`; fresh-state pairing rejected a wrong code (nothing stored) and then paired with the right code + phone Approve; `status --lan` and `push --lan` worked; PC→phone `send --lan` moved a 56 B text file and a 3 MB random binary (SHA-256 matched in the phone inbox), and a duplicate name became `wifi-note (1).txt`; phone→PC `receive --lan` moved a 2 MB file through the real system file picker (SHA-256 matched); switch off/on and Home/relaunch unregistered/re-registered NSD and closed/reopened TCP 47821 (discovery and `status --lan` failed while off/hidden, then worked again); a fresh install showed PC Link off with an empty inbox. The discovery fix this needed: bind UDP 5353 with address reuse, join `224.0.0.251` on every active IPv4 interface and query from source port 5353 per interface (Android 13 NSD ignores ephemeral-source queries and answers multicast; the host's default multicast route is not Wi-Fi), using small raw `ws2_32`/`iphlpapi` FFI on Windows and `libc` on Unix instead of extra crates.

  **Not tested:** a physical USB cable (only emulator `adb forward`), transfers larger than 3 MB PC→phone / 2 MB phone→PC end-to-end, a multicast-blocked network or one where UDP 5353 cannot be shared (ephemeral-port fallback is code-reviewed only; `--endpoint host:port` bypasses discovery), an IPv6 LAN link, multiple phones advertising at once, other Android versions/OEMs, and desktop Windows release signing.
- **Orbo Installer** — v1 CLI shipped and tested (93 Rust unit/CLI tests under `tools/installer`), with real `adb`/`curl` checks on `emulator-5554` and a throwaway signed catalog (`sideload` of `link-debug.apk`, local and downloaded, both reported `Success`; `devices` listed the real phone over wireless debugging and the emulator). **Not tested:** an actual flash of any image on any device (no unlocked test device; the daily phone must not be unlocked; the v1-alpha GSI exists and is cryptographically verified but not yet flashed or booted on a device - [ECOSYSTEM.md](ECOSYSTEM.md) open decision #4), fastbootd/dynamic partitions, A/B slots, real `fastboot getvar` output on physical hardware (parsing is tested against documented output and a fake `fastboot`), production-key manifest signing or pinning (fixtures use a throwaway test key; `--pubkey` is explicit), public HTTPS hosting of a real catalog/manifest, and non-Windows builds. Details: [`tools/installer/PLAN.md`](tools/installer/PLAN.md).
- **OS** — the LineageOS GSI in [`ECOSYSTEM.md`](ECOSYSTEM.md) §7 is built and cryptographically verified but **not yet flashed or booted**: [`os/PLAN.md`](os/PLAN.md) and the manifest validation kit (`os/OrboOsManifest.java`: `gen` hashes an image and writes an `orbo-os-image/v1` manifest; `check` verifies it with `orbo-installer` and checks the image name/product without flashing) exist and passed 51/51 checks on the test image with a throwaway key. The Stage 7a toolkit lives in the sibling [`orbo-os`](https://github.com/jojin1709/orbo-os) repo: layer scripts prepare a signed Store v1 catalog from the debug APKs and install the 8 apps through `orbo-installer sideload` with Orbo Launcher as default Home, and `runbook/7a-prebuilt-gsi.md` is the full 7a procedure; the scripts passed 59/59 checks on `emulator-5554` only. The Stage 7b source-tree kit is in [`os/vendor-orbo/`](os/vendor-orbo/): prebuilt-APK `Android.bp` (all `presigned: true` + `preprocessed: true`), `orbo_gsi.mk`, two static theme RROs (`OrboThemeOverlay` for `android`, `OrboSystemUiOverlay` for `com.android.systemui`: light/dark `#F5F3EE` / `#000000` / `#FF6B57` tokens + 8dp radii), a local manifest with no `remove-project` entries and `pack-apks.ps1`, which rebuilt/staged the 8 release APKs and passed 29/29 static checks with 0 warnings after storing the launcher dex uncompressed: `aapt2 dump permissions` confirms `INTERNET` only on `OrboStore` and `OrboLink`, and both overlays compile+link in isolation with `aapt2`. **The first v1-alpha LineageOS 22.2 (`lineage_gsi_arm64`) `system.img` (2,454,011,904 bytes, SHA-256 `9f3d0a98…25e8`) was built on a temporary Azure Ubuntu 24.04 VM; its offline-signed `orbo-os.json` passed `orbo-installer verify` (exit 0). It has not been flashed or booted on hardware or an emulator, the RROs/default Home have never been observed live, and no Quick Settings theming is implemented or live.** Stage 7a (validate a prebuilt GSI) is blocked on an unlockable spare test device + GSI variant; flash/boot validation and production key ceremony/hosting remain pending.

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
apps/link/                   # Orbo Link PC Link phone app (USB + LAN; declares INTERNET for the local socket; see apps/link/PLAN.md)
tools/catalog/               # Offline Java catalog signing tool (no private keys in repo)
tools/pc-link/               # orbo-link desktop CLI (Rust; USB via adb forward, LAN via mDNS/--lan/--endpoint; see docs/PC_LINK_PROTOCOL.md)
tools/installer/             # orbo-installer PC CLI (Rust; verify/fetch/catalog/devices/sideload/flash; see tools/installer/PLAN.md)
os/                          # Phase 7 (OS/GSI) plan + manifest validation kit (OrboOsManifest.java; see os/PLAN.md); vendor-orbo/ Stage 7b source-tree kit (Android.bp, orbo_gsi.mk, 2 static RROs, local manifest, pack-apks.ps1); Stage 7a layer scripts + runbook live in the sibling orbo-os repo; v1-alpha system.img built and cryptographically verified (not flashed or booted)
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
