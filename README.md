<p align="center">
  <img src="docs/assets/logo.svg" width="120" height="120" alt="Orbo Logo" />
</p>

<h1 align="center">Orbo</h1>

<p align="center"><em>Find anything, launch faster.</em></p>

<p align="center"><em>An original Android launcher — flat coral shapes, calm typography, and your most-used apps always within reach. Also the launcher in the Orbo OS v1-alpha LineageOS-based GSI.</em></p>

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
  <a href="#download-v1-alpha">Download</a> ·
  <a href="#website-published">Website</a> ·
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

## Download (v1-alpha)

The first Orbo OS arm64 GSI is published as the **latest** GitHub release: **[Orbo OS v1-alpha](https://github.com/jojin1709/orbo/releases/tag/v1-alpha)** (alpha).

> **Asset note:** the binaries attached to `v1-alpha` were built from commit `ac307a9`, before the security-hardening fixes now on `master` (PC Link protocol v2 pairing gate, Store catalog v2 + APK signer verification, pinned installer keys, launcher no longer privileged/overriding stock Home, QEMU ADB bound to loopback, Files/Notes fixes). They are alpha, test-device-only builds; rebuild from `master` (or use the next tagged release) to get those fixes.

| Asset | What it is |
| :--- | :--- |
| `system.img.gz` | gzip of the 2,454,011,904-byte LineageOS 22.2 arm64 GSI `system.img` (SHA-256 `9f3d0a9872aea65f64ef4790ea8a66115ef8c881990e07661609c7d70c0025e8`; raw `system.img` exceeds GitHub's 2 GB asset limit) |
| `orbo-os.json`, `orbo-os.json.sig`, `orbo-os-public.pem` | signed `orbo-os-image/v1` manifest, detached ECDSA P-256 signature, public verification key |
| `orbo-installer.exe` | Windows x64 `orbo-installer` 1.0.0 (`verify`, `fetch`, `catalog`, `devices`, `sideload`, `flash`) |
| `orbo-v1-alpha-apks.zip` | the 8 release-signed Orbo APKs for optional sideload (they are already inside `system.img`) |
| `orbo-os-1-alpha-source.tar.gz`, `orbo-vendor-orbo-1-alpha.zip`, `SHA256SUMS-*.txt` | source archive, `vendor-orbo` kit archive, and checksums |

```powershell
# After decompressing system.img.gz -> system.img:
.\orbo-installer.exe verify --manifest .\orbo-os.json --sig .\orbo-os.json.sig `
    --pubkey .\orbo-os-public.pem --image .\system.img
# With an unlocked test device in fastboot mode (asks you to type FLASH):
.\orbo-installer.exe flash --image .\system.img --manifest .\orbo-os.json `
    --sig .\orbo-os.json.sig --pubkey .\orbo-os-public.pem --reboot
```

**Alpha / test devices only.** The manifest and APKs are signed with **local development keys** (not a production key ceremony), the image is a `userdebug` **developer/testing build** (root over ADB is possible; it is not a daily or security-sensitive build), and the image has **not been flashed or booted on physical hardware**. The experimental QEMU TCG harness does not finish booting yet (SurfaceFlinger aborts on the stock ranchu HWC; see `os/vendor-orbo/README.md`). `orbo-installer flash` itself has only been tested against a fake `fastboot`. Before flashing a spare, unlocked, Treble arm64 test device: **back up your data and save your stock firmware**; flashing replaces `system` and may require a data wipe (`fastboot -w`), the bootloader/AVB (`vbmeta`) state and fastbootd mode vary by device, and the installer never unlocks, wipes, or bypasses verification itself. Keep a stock firmware restore path and never use your daily phone.

---

## Features

- **Home screen, minus the clutter** — a time-aware greeting (with your optional on-device name) and date over large cropped coral circles, with your **most-used apps at the bottom**. A staggered entrance, a slowly drifting coral circle, a bobbing search chevron and press-scale feedback add motion — and all of it turns off with the system animations setting.
- **Swipe up to search** — swipe up (the home lifts and fades with your finger) or tap the search bar: the full A–Z app list opens with **no keyboard**. Tap the field to raise the keyboard; results filter as you type with label matches highlighted, tap or hit Enter to launch, and Back (keyboard first) or swipe down on the field closes.
- **Half-circle app dial** — tap or drag the coral corner handle (bottom-right, above the nav bar) and apps fan out on an arc in 56dp tiles. Drag across the arc to highlight a tile (coral ring, slight scale, haptic tick, selected-app label chip) and release on it to launch; tap still works, and Back or tap-outside closes.
- **One icon family** — the launcher icon is a coral field with a cream orbit ring, black core and cream satellite (plus a monochrome layer for themed icons); the Orbo apps share the same coral-field / cream-glyph icon family.
- **Real Home app** — declares `MAIN` + `HOME` + `DEFAULT`, can be set as the default launcher from Orbo's own Settings (or system Settings), and Back never closes it.
- **Settings** (sliders button, top-right) — theme System/Light/Dark override, greeting name, default-Home status/request, reset most-used, Phone Settings shortcut, and About.
- **Private by construction** (launcher) — **no `INTERNET` permission**, no analytics, no ads, no Google Play services. “Most used” is counted locally on-device, so nothing to ask permission for. (Only Orbo Store and Orbo Link declare `INTERNET` — see [Core apps](#core-apps-shipped).)
- **Light & dark, edge-to-edge** — true off-white/black themes with real system-bar insets and short (150–300 ms) animations that respect the system animations-off setting. No fake status bars, ever.
- **One bundled font** — Manrope (variable, OFL) ships inside the app. No downloads at runtime.
- **Original app icon** — coral orbit mark (adaptive icon), no stock artwork.

<sub>Built and verified on an emulator only — see <a href="#what-is-not-tested-yet">What is not tested yet</a>. Widgets, folders, and icon packs are out of scope for v1. All five core apps, **Orbo Store**, **PC Link (USB + LAN)** — the **Orbo Link** phone app plus the `orbo-link` desktop CLI — and the **Orbo Installer** CLI (`orbo-installer`: verification, verified downloads, app sideload, flash safety gates; real flashing untested) are shipped, and the zero-tracking **website** is live at <a href="https://jojin1709.github.io/orbo/">jojin1709.github.io/orbo</a> (source: `website/` in this repo, published by GitHub Pages Actions — no separate site repo). The first **v1-alpha Orbo OS GSI** (LineageOS 22.2, arm64) is built, cryptographically verified and downloadable from the <a href="https://github.com/jojin1709/orbo/releases/tag/v1-alpha">v1-alpha GitHub release</a> (latest release; local development keys), but **not flashed or booted on physical hardware yet** — the experimental QEMU TCG harness reaches ANGLE/SwiftShader RenderEngine startup and still aborts in SurfaceFlinger on the stock ranchu HWC. The Stage 7a sibling repo `orbo-os` was deleted by the owner and is no longer online (its layer scripts/runbook are not published; the shipped kit here is `os/vendor-orbo/`); details in <a href="os/PLAN.md">os/PLAN.md</a> and <a href="os/vendor-orbo/README.md">os/vendor-orbo/README.md</a>.</sub>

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
| **Orbo Store** | `apps/store` (`org.orbo.store`) | Declares `INTERNET` (the other declared user is Orbo Link's local socket): loads a user-configured catalog format **v2** (ECDSA-signed; required rising `sequence`, UTC `expires` date, per-app `signerSha256` and strict package names), verifies its signature with the **embedded pinned production catalog public key** (separate from the OS release key; private half held offline and never in the repo), rejects expired/replayed catalogs per URL, checks each APK's SHA-256 while downloading, then verifies the APK's package name and signing-certificate SHA-256 before handing off to the system installer. No analytics, accounts, ads, or GMS; catalog tooling at [`tools/catalog/CatalogTool.java`](tools/catalog/CatalogTool.java). See [`apps/store/PLAN.md`](apps/store/PLAN.md). |
| **Orbo Link** | `apps/link` (`org.orbo.link`) | Phone side of PC Link (protocol **v2**). Declares only `INTERNET`, solely for the direct LAN socket/NSD to a paired PC on your own network (no external endpoints, relay, or analytics). USB or LAN; pairing only after you tap “Pair new PC”, then a 6-digit code; inbox for texts/links/files. See [PC Link](#pc-link-shipped). |

---

## PC Link (shipped)

**Orbo Link** (`apps/link`, `org.orbo.link`) on the phone and **`orbo-link`** (`tools/pc-link`, Rust) on the PC. Two transports for the same encrypted stream: **USB** (via the user's own `adb forward`) and **LAN** (direct TCP on your own network, discovered over mDNS). No account, no cloud, no relay, no analytics; `allowBackup="false"`.

- **Permissions:** Orbo Link declares only `INTERNET`, because Android requires it for *any* TCP socket and NSD, even a LAN-only one. It is used solely for the direct link to a paired PC on your own network — **LAN/USB peer link only; no external endpoints, no relay, no analytics** (see the [Internet register](ECOSYSTEM.md#internet-register)). No storage permission (the file picker uses SAF) and no notification access.
- **How it connects:** both listeners exist only while the Orbo Link screen is open (or the system file picker is in front for “Send a file to PC”) and the PC Link switch is on. The phone accepts at most 4 concurrent connections. **USB:** the phone listens on an Android abstract local socket (`orbo_link_v2`), reached through `adb forward`. **LAN:** the phone listens on TCP port 47821 (or an ephemeral fallback) and advertises `_orbolink._tcp.` via Android NSD (TXT `v=2`, `id=<device_id>`); the phone shows `LAN: <ip>:<port>`. The desktop CLI finds it with a built-in mDNS browser (`orbo-link discover`, `--lan`; binds UDP 5353 with address reuse, joins `224.0.0.251` and queries from port 5353 on every active IPv4 interface, as Android NSD expects) or dials `--endpoint host:port` directly.
- **Pairing (protocol v2, commit-reveal):** X25519 ECDH (ephemeral + static) → HKDF-SHA256 → ChaCha20-Poly1305. The PC's pairing `hello` carries only `commit = SHA-256("orbo-link/v2 commit" || id || eph || nonce)`, the phone answers `pair_challenge`, the PC sends `reveal`, and the phone verifies the commit before sending `pair_ready` and showing a 6-digit code — an active man-in-the-middle can no longer grind its key share to force both codes to match. Both sides show the same code; the PC asks you to type the phone's code, then the phone shows Approve / Reject. **The phone only accepts pairing after you tap “Pair new PC”** (a single-use window; one prompt at a time, max 5 attempts per minute; unsolicited LAN connections get `pairing_not_open` / `pairing_busy` / `rate_limited`). Pairing records store only the other device's public key, name, and date. Protocol v1 peers are rejected with `unsupported_version`. Pairing and sessions are identical on USB and LAN.
- **What it moves (v1):** one file at a time in each direction (≤ 200 MiB, SHA-256 verified, temp file + rename, never overwrites) and text/links (≤ 64 KiB) into the phone's private inbox. Notification mirroring and clipboard sync are not in v1.
- **Phone screen:** PC Link switch, LAN address while listening, “Pair new PC” button (required before any pairing prompt), pairing card, connected PC, “Send a file to PC” via the system file picker, paired PCs with Forget, inbox texts/links (Copy, Open only `http(s)` links, Delete) and received files (Open via FileProvider, Share, Delete).
- **Desktop CLI:** `orbo-link pair | peers | unpair <id|name> | status | push <text...> | send <file> | receive [--out DIR] | discover`; `--state-dir`/`ORBO_LINK_STATE`, `--adb`/`--serial`/`ORBO_ADB` for USB, `--lan` for LAN discovery, or `--endpoint host:port`.
- **Verified:** on the `orbo-test` emulator over USB and TCP end-to-end (pairing, status, push, files both ways; NSD register/unregister in logcat). On a physical Android 13 phone (`SM-A032F`, debug APK over wireless debugging) on the user's own Wi-Fi LAN, **before protocol v2 and the pairing gate were added**: mDNS discovery from the desktop, wrong-code reject + real pairing/Approve, `status`, `push`, PC→phone files up to 3 MB and phone→PC 2 MB via the system picker (SHA-256 matched), duplicate naming, and NSD/TCP listener lifecycle on switch off/on and screen hide/show. Protocol v2 commit-reveal, the “Pair new PC” gate, connection cap and rate limit are covered by updated Rust tests (30 unit + 6 handshake + 13 ops + 2 vectors) and link unit tests, **not yet re-run on a physical phone**. **Not verified yet:** a physical USB cable, transfers larger than 3 MB end-to-end, IPv6 LAN, multicast-blocked networks, multiple phones at once, other Android versions/OEMs, and a Windows release build of `orbo-link`.
- Protocol: [`docs/PC_LINK_PROTOCOL.md`](docs/PC_LINK_PROTOCOL.md) (protocol v2) · Plan: [`apps/link/PLAN.md`](apps/link/PLAN.md). The `v1-alpha` release APK still speaks v1 and is rejected (`unsupported_version`) by a v2 CLI — rebuild the app from `master` for both ends.

---

## Installer (shipped)

**`orbo-installer`** (`tools/installer`, Rust, single ~0.5 MB release `.exe`, no runtime to install) is the PC-side CLI: it verifies Orbo downloads, lists phones, sideloads Store packages over `adb`, and flashes Orbo OS system images with `fastboot` behind plain-language checks at every destructive step. It shells out to the `adb`/`fastboot`/`curl` you already have; it never bundles or downloads them.

- **Commands:** `verify` (SHA-256/size and ECDSA P-256 signatures over any file, or a signed `orbo-os-image/v1` manifest, optionally checking `--image`), `fetch <url> --out <file>` (download only what you name, verified by `--sha256` and/or a detached `--sig`/`--sig-url`), `catalog` (verify/list a Store catalog **v2**, local files or `--url` with per-URL replay protection), `devices` (adb + fastboot devices with plain-language state hints), `sideload` (verify the signed v2 catalog and the app's SHA-256 from a local `--apk` or a verified download, then `adb -s <serial> install -r`), `flash` (below).
- **Signatures & pinned keys:** ECDSA P-256 / SHA256withECDSA over the exact raw file bytes, base64 ASN.1 DER `.sig`. Two separate keys are embedded in the binary and used by default: the **OS release key** (SHA-256 `aa426cf08eab971275f095eaf8ab4f0c8aa3a2a965bfe72725c6ecad14e1e55e`, fingerprint `aa426cf0…e55e`) for `verify --manifest`/`--sig`, `fetch` with a signature and `flash --manifest`; and the **catalog key** (SHA-256 `98e427aabfc1130a57c504225eef3e9e7c99d476c2f2e17bb85ad3ff6fad51bb`, fingerprint `98e427aa…51bb`) for `catalog`, downloaded catalogs and `sideload`. The private halves are held offline outside the repo; the repo carries only throwaway test public keys for fixtures. `--pubkey` (SPKI DER, PEM, base64, or raw 65-byte SEC1 point) still overrides the pinned key for tests/custom keys. No private key is ever read, stored, or accepted.
- **Flash safety:** the image's SHA-256/size is verified against the signed manifest (or explicit `--sha256`/`--size`) **before any device command**; exactly one fastboot device (or `--serial`); `getvar product` must be readable and match the manifest's `products` allowlist or `--product` — a **generic manifest (`products: []`) now requires an explicit `--product <device product>`** that matches the connected device, and `--product` may accompany any manifest but must match; `getvar unlocked` must be `yes` — the installer **never** unlocks, wipes, or bypasses a locked bootloader. The plan states backup/stock-firmware guidance, warns that flashing replaces the system partition and may need a data wipe (`fastboot -w` — the installer does **not** run it), that bootloader/AVB `vbmeta` state varies by device, that fastbootd (`adb reboot fastboot`, shown when `is-userspace: no`) may be required for the system partition, and that this is a developer/testing build not validated on hardware. It shows the release, image, hash, products, device, mode, slot if reported and the exact commands; you must type `FLASH` unless you pass `--yes`; it runs only `fastboot -s <serial> flash system <image>` (success requires exit 0, a `Writing … system … OKAY` line and no `FAILED`) and runs `fastboot -s <serial> reboot` only with `--reboot` after success. It never erases, wipes, changes slots, or runs `flashing unlock`/`oem unlock`.
- **Internet optional, declared:** the network is touched only through the system `curl`, only when you pass a URL (`fetch`, `catalog --url`, `sideload --catalog-url`/without `--apk`, or an explicit manifest/image download). HTTPS is enforced on requests and redirects; plain `http://` only for loopback (`127.0.0.1`, `localhost`, `[::1]`). Downloads go to a temp file, are size-capped, verified before the file appears, never overwrite, and are deleted on failure. `verify`, `devices`, local `sideload`, and `flash` are fully offline. No telemetry and no update checks. The only state is the catalog replay high-water mark: `catalog --url` persists the last accepted sequence per URL in `catalog-sequence.json` under `ORBO_INSTALLER_STATE_DIR` (or `%LOCALAPPDATA%\orbo-installer`, `$XDG_STATE_HOME/orbo-installer`, `~/.local/state/orbo-installer`), updated only after signature, v2 structure, expiry and sequence checks pass.
- **Verified:** `cargo test --offline` — 96 tests (66 library unit tests + 1 main test + 29 CLI integration tests): SHA-256/ECDSA vectors and failures, manifest/catalog **v2** parsing (required `sequence`, `expires`, `signerSha256`, strict package names, expiry/replay rejection), URL/TLS rules, real `curl` against a loopback HTTP server for `catalog --url` (including replay refusal via the isolated state dir) and `fetch` (success/404/hash mismatch/`--max-bytes`/overwrite refusal), pinned-key defaults rejecting fixtures signed by the throwaway test key, fake `adb`/`fastboot` `.cmd` tools recording exact arguments for `devices`, `sideload` and every `flash` gate (typed `FLASH` vs cancel/EOF, `--yes`, `--reboot`, locked bootloader, product mismatch, generic manifest requiring `--product`, tampered image, failed flash, exit 0 without write confirmation, failed reboot). Real tools (earlier build, before the v2/pinning changes): `orbo-installer devices` with real `adb`/`fastboot` listed the physical phone over wireless debugging and `emulator-5554`; real `sideload` of `link-debug.apk` to `emulator-5554` succeeded from a local `--apk` and through the verified-download path (`--catalog-url` on a loopback server, real `curl`, SHA-256 checked, `adb install -r`, temp APK removed).
- **Not verified yet:** flashing any image on any device (needs an unlocked device + a Phase 7 image), fastbootd/dynamic partitions, A/B slots, real `getvar` output on physical hardware, non-Windows builds, and production key custody/rotation (the embedded release/catalog public keys are tested against fixtures in unit tests; real `adb`/`sideload` flows have not been re-run with the pinned-key binary). Real `adb`/`fastboot` usage was on the emulator and wireless-debugging phone only. Plan and step log: [`tools/installer/PLAN.md`](tools/installer/PLAN.md).

---

## Website (published)

**Live at <https://jojin1709.github.io/orbo/>** — a static, zero-tracking project site on the same design tokens as the apps: self-hosted **Manrope** + OFL, original app icons, emulator screenshots with dummy data, light/dark themes (system default), and one optional script for the theme toggle. No analytics, cookies, beacons, ads, GMS, or third-party fonts/scripts/CSS/images — every resource is same-origin, and all content and navigation work with JavaScript disabled.

The source is `website/` in **this** repo; GitHub Pages serves it from this repository via the Actions workflow [`.github/workflows/pages.yml`](.github/workflows/pages.yml) (artifact = `website/` minus `PLAN.md`). No separate site repository is used — the former `orbo-site` repo was deleted by the owner (it was briefly recreated in error on 2027-01-01 and has been deleted again; verified gone).

| Page | What it covers |
| :--- | :--- |
| `website/index.html` | Hero, what Orbo is, the eight shipped apps, screenshots, privacy summary, roadmap snapshot |
| `website/apps.html` | Launcher, Notes, Files, Gallery, Dialer, Messages, Store, and Orbo Link: description, permissions, status, screenshot |
| `website/privacy.html` | Permission table, full internet register, Store download rules, PC Link rules, what the site itself stores (nothing but an optional `orbo-theme` preference) |
| `website/roadmap.html` | Phase 0–7 build order with honest status, open/answered decisions, “not tested yet” list |
| `website/404.html` | Not-found page with the same navigation (uses `<base href="/orbo/">` for the project-site path) |

Preview locally from `E:\orbo` (any static server works), for example `node E:\dev\temp\site-serve.mjs E:\orbo\website 8123` or `python -m http.server 8123 --directory website` when Python is available; the site uses relative links so it works at a domain root or under `/orbo/`.

**To redeploy:** push `website/` changes to `master` in this repo — the Pages Actions workflow (`.github/workflows/pages.yml`, triggered on `website/**`) redeploys automatically with `PLAN.md` excluded. Plan and decisions: [`website/PLAN.md`](website/PLAN.md).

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

Public repository — anyone can clone and build it (see [Contributing](CONTRIBUTING.md) for the full contributor setup).

**Prerequisites:** JDK 17+, Android SDK (API 36 platform + build-tools), Git; for the desktop tools, a recent stable Rust (`cargo`).

```powershell
git clone https://github.com/jojin1709/orbo.git
cd orbo

# Point Gradle/SDK at your local SDK (never commit local.properties)
#   sdk.dir=<your-android-sdk-path>
.\gradlew.bat assembleDebug          # launcher APK -> app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat testDebugUnitTest      # all module unit tests

# Desktop CLIs (optional):
cd tools\installer;  cargo test      # orbo-installer (verify/fetch/catalog/devices/sideload/flash)
cd ..\pc-link;         cargo test      # orbo-link (PC Link CLI)
```

Install the launcher APK on a phone with `adb install -r app\build\outputs\apk\debug\app-debug.apk`. CI (`.github/workflows/ci.yml`) runs the Gradle unit tests and `cargo test --locked` for both Rust tools on every push/PR to `master`; the OS kit (`os/vendor-orbo/pack-apks.ps1`, `build-gsi.sh`) and catalog tool (`tools/catalog/CatalogTool.java`) have their own checks — see `os/vendor-orbo/README.md`.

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

- **`INTERNET` only where declared** — the Launcher, Design Kit and all five core apps declare no `INTERNET` (verified in their merged manifests; `aapt2 dump permissions` shows only AndroidX's own internal permission). Two apps declare it, each for one job: **Orbo Store** (user-initiated catalog + APK downloads: catalog signature against the embedded catalog key, SHA-256, APK package and signer-certificate SHA-256 verified) and **Orbo Link** (Android requires it for any LAN socket; used only for the direct link to a paired PC on your own network, no external endpoints, relay, or analytics). The full list is the [Internet register](ECOSYSTEM.md#internet-register).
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
| S | Orbo Store (`apps/store` + `tools/catalog`, catalog **v2** with sequence/expiry/signer SHA-256, pinned catalog key, SHA-256 download + APK package/signer verification, replay protection) | ✅ Done (UI/load emulator-verified earlier; v2 catalog, signer and replay checks covered by unit tests, not yet re-run on an emulator) |
| W | Website (`website/`, static zero-tracking site, GPL-3.0 code / CC BY 4.0 content) | ✅ Published at <https://jojin1709.github.io/orbo/> (GitHub Pages Actions from `website/` in this repo; no separate site repo) |
| P | PC Link **protocol v2** — Orbo Link (`apps/link`; USB + LAN, declares only `INTERNET` for the local socket) + `orbo-link` CLI (`tools/pc-link`, Rust; USB via `adb forward`, LAN via mDNS/`--lan`/`--endpoint`); commit-reveal pairing, “Pair new PC” gate, connection cap + pairing rate limit | ✅ Done (v1 emulator + physical Android 13 phone verified over Wi-Fi; protocol v2/gating covered by Rust + link unit tests, not yet re-run on a phone; physical USB cable pending) |
| I | Orbo Installer (`tools/installer`, Rust CLI `orbo-installer`: verify, fetch, catalog v2, devices, sideload, flash safety gates; embedded pinned OS/catalog keys, generic-manifest `--product` gate, backup/wipe/fastbootd/AVB guidance) | ✅ Done (96 tests; real `adb`/`curl` on the emulator with an earlier build; fake `fastboot` only — real flashing pending an unlocked device + a Phase 7 image) |
| O | Orbo OS Stage 7a toolkit — sibling `orbo-os` repo (layer scripts + 7a runbook) **deleted by the owner, no longer online** (historical emulator-only results below). Stage 7b source-tree kit — [`os/vendor-orbo/`](os/vendor-orbo/): prebuilt APK `Android.bp` (presigned/preprocessed, **no privileged apps and no launcher overrides** — stock Launcher/Recents kept, gallery overrides only), `orbo_gsi.mk`, two static theme RROs, sample local manifest, `pack-apks.ps1` + README; `build-gsi.sh` labels `userdebug`/`eng` targets as developer/testing builds; QEMU harness forwards ADB on `127.0.0.1` only | 🔶 Tooling ready (7a emulator-verified only: 59/59 checks; 7b kit static/`aapt2` checks: 29/29, 0 warnings after the dex fix — launcher-override removal validated only by static checks so far; 7a runbook formerly in the deleted `orbo-os` repo; first v1-alpha LineageOS 22.2 GSI `system.img` built on Azure and cryptographically verified with `orbo-installer`, **not flashed or booted yet**, no Quick Settings theming live; still needs an unlockable spare device, flash/boot validation, a `user` build with proper release keys and hosting) |

Details and decisions live in [`PLAN.md`](PLAN.md), [`ECOSYSTEM.md`](ECOSYSTEM.md), and each app's `PLAN.md`. Work happens in small steps — each one builds, fixes, and commits before the next begins.

---

## What is not tested yet

Honest list — everything in Features was verified on the `orbo-test` **emulator** (API 36, x86_64, hardware graphics) with screenshots in `test-shots/` and a clean logcat scan. The following are **not** verified:

- **Real-phone QA beyond Dialer's dial pad and Orbo Link's LAN path** — OEM launchers/Settings intents, physical gesture-navigation (edge Back/Home beyond simulated swipes), real-finger launcher gestures (swipe-up search, dial drag-select, swipe-down close), and on-device role pickers vary by manufacturer.
- **TalkBack/screen-reader pass** — content descriptions exist, but no assistive-tech session has been run.
- **Rotation, process death, and font/display-size changes** — not exercised on device.
- **Launcher motion on a physical device** — the system animations-off path was exercised on `orbo-test` for launcher UX v2 (`animator_duration_scale 0`: search and dial open instantly, no ambient drift) and the Compose UI tests run with motion disabled; the real-time animations were only seen on the emulator, and the themed-icon (monochrome) layer has not been seen on a launcher that renders themed icons.
- **Android Studio** — installed under `E:\dev\android-studio` with config/cache/plugins/logs redirected to `E:\dev`, but never launched.
- **Notes, Files, Gallery, Dialer, Messages, and Store on a real phone** — among these only Dialer's dial pad has been phone-checked so far (no calls placed; contacts/call-log permissions denied); full real-phone QA is pending. Orbo Link is covered separately below. Gallery's video playback path has no dummy-video test yet, Dialer/Messages default roles, in-call UI, and SMS sending are not implemented in v1, and Store was tested on the emulator only against a local signed catalog; catalog v2, replay/expiry rejection and APK package/signer verification are unit-tested but not yet exercised end-to-end on a device, the catalog public key is pinned in the app with its private half offline, and no public catalog is hosted yet. Files moves and Notes draft restore/ON_STOP save were changed after the emulator pass and are covered only by compilation (no device test of those two paths yet).
- **Website** — the static site in `website/` is live at <https://jojin1709.github.io/orbo/> (GitHub Pages Actions from this repo; earlier deployments used a separate `orbo-site` repo, now deleted/not used). It was verified locally in headless Chromium/Edge (via the Chrome DevTools Protocol): all five pages in light and dark at 1440px desktop and 390px mobile, plus a layout sweep of every page at 11 widths from 320px to 1440px; no external requests, no horizontal overflow, self-hosted Manrope loads, all images load, the decorative circles never sit under text, every visible control is at least 44px tall outside prose (nav/buttons/toggle are 48px), text/background contrast is at least 6.27:1, the theme toggle persists only `orbo-theme` and is hidden when scripts are off, and with JavaScript disabled every page follows the system colour scheme. The live deployment was also checked in headless Chromium (desktop/mobile, light/dark, toggle, no-JS, and the 404 page for a missing path). After the PC Link update (Orbo Link added as the eighth app, two declared-`INTERNET` apps, stale "publication pending" text removed, new icon/screenshot) it was re-verified locally — static audit PASS, a 22-job matrix over desktop/mobile/320px, light/dark and JS on/off with min contrast 6.57:1 and no console errors, plus visual spot checks — and republished; 29/29 published files (and the 404 path) were checked live for content match. It was updated and republished once more for the real-phone LAN verification (index hero note and roadmap snapshot, Orbo Link section on apps, roadmap phase 5 and untested list), re-verified locally with the same static audit and 22-job matrix (min contrast 6.57:1, no console errors), pushed to the former `orbo-site` repo (`6421d87`), and 29/29 published files plus 404 were byte-matched live. The site has since moved to GitHub Pages Actions from this repo (`website/`, `PLAN.md` excluded; Pages workflow verified deploying and live at <https://jojin1709.github.io/orbo/>, with `/orbo/PLAN.md` correctly 404). It has **not** been tested in Firefox, Safari, or on a physical phone. CI (`.github/workflows/ci.yml`) runs the Gradle unit tests and `cargo test` for both Rust tools on push/PR, and `.github/workflows/pages.yml` redeploys the site on `website/**` changes.
- **PC Link (protocol v1 verification)** — verified end-to-end on the `orbo-test` emulator with the `orbo-link` CLI over **USB** (`adb forward` to the abstract socket) and over **TCP** (`adb forward tcp:47821 tcp:47821` plus `--endpoint 127.0.0.1:47821`): wrong-code rejection, pairing + Approve, `status`, `push` text/link, PC→phone files (30 B and 150 KB, SHA-256 matched), phone→PC file through the real system file picker (140 KB, SHA-256 matched), duplicate-name inbox naming, opening a received file through FileProvider, Forget + unpair + re-pair, unpaired-PC refusal, switch off/on and screen hide/show listener + NSD re-registration, light/dark screenshots; Rust tests also cover hash/size mismatches, busy/reject paths, 200 MiB limit, filename rules, and mDNS query/response parsing (compression pointers, TXT, IPv4/IPv6 preference, malformed packets). `aapt2` shows `INTERNET` plus AndroidX's auto receiver permission only. All of the above was the **v1** build (abstract socket `orbo_link_v1`, pairing without the “Pair new PC” gate); protocol v2 is unit-tested only so far — see the PC Link section above.

  **Verified on a physical phone over Wi-Fi** (`SM-A032F`, Android 13, debug APK installed via wireless debugging, phone and PC on the same LAN): `orbo-link discover` found `55359ac8136de375  Orbo Link SM-A032F  192.168.18.38:47821`; fresh-state pairing rejected a wrong code (nothing stored) and then paired with the right code + phone Approve; `status --lan` and `push --lan` worked; PC→phone `send --lan` moved a 56 B text file and a 3 MB random binary (SHA-256 matched in the phone inbox), and a duplicate name became `wifi-note (1).txt`; phone→PC `receive --lan` moved a 2 MB file through the real system file picker (SHA-256 matched); switch off/on and Home/relaunch unregistered/re-registered NSD and closed/reopened TCP 47821 (discovery and `status --lan` failed while off/hidden, then worked again); a fresh install showed PC Link off with an empty inbox. The discovery fix this needed: bind UDP 5353 with address reuse, join `224.0.0.251` on every active IPv4 interface and query from source port 5353 per interface (Android 13 NSD ignores ephemeral-source queries and answers multicast; the host's default multicast route is not Wi-Fi), using small raw `ws2_32`/`iphlpapi` FFI on Windows and `libc` on Unix instead of extra crates.

  **Not tested:** protocol v2 pairing/gate/rate-limit on a physical phone or emulator (unit-tested only; the v1-alpha APK still speaks v1 and needs a rebuild from `master`), a physical USB cable (only emulator `adb forward`), transfers larger than 3 MB PC→phone / 2 MB phone→PC end-to-end, a multicast-blocked network or one where UDP 5353 cannot be shared (ephemeral-port fallback is code-reviewed only; `--endpoint host:port` bypasses discovery), an IPv6 LAN link, multiple phones advertising at once, other Android versions/OEMs, and desktop Windows release signing.
- **Orbo Installer** — CLI shipped and tested (96 Rust unit/CLI tests under `tools/installer`), with real `adb`/`curl` checks on `emulator-5554` and a throwaway signed catalog run with an earlier build (`sideload` of `link-debug.apk`, local and downloaded, both reported `Success`; `devices` listed the real phone over wireless debugging and the emulator). The pinned release/catalog keys, catalog v2 + replay state, and generic-manifest `--product` gate are covered by unit/CLI tests and the pinned keys have not yet been exercised against a real device flow. **Not tested:** an actual flash of any image on any device (no unlocked test device; the daily phone must not be unlocked; the v1-alpha GSI exists and is cryptographically verified but not yet flashed or booted on a device - [ECOSYSTEM.md](ECOSYSTEM.md) open decision #4), fastbootd/dynamic partitions, A/B slots, real `fastboot getvar` output on physical hardware (parsing is tested against documented output and a fake `fastboot`), key custody/rotation (fixtures use a throwaway test key; `--pubkey` overrides the pinned default), public HTTPS hosting of a real catalog/manifest, and non-Windows builds. Details: [`tools/installer/PLAN.md`](tools/installer/PLAN.md).
- **OS** — the LineageOS GSI in [`ECOSYSTEM.md`](ECOSYSTEM.md) §7 is built and cryptographically verified but **not yet flashed or booted**: [`os/PLAN.md`](os/PLAN.md) and the manifest validation kit (`os/OrboOsManifest.java`: `gen` hashes an image and writes an `orbo-os-image/v1` manifest; `check` verifies it with `orbo-installer` and checks the image name/product without flashing) exist and passed 51/51 checks on the test image with a throwaway key. The Stage 7a toolkit previously lived in the sibling `orbo-os` repo (layer scripts + `runbook/7a-prebuilt-gsi.md`); that repo was deleted by the owner and is no longer online, so those scripts/runbook are not available from GitHub (they passed 59/59 checks on `emulator-5554` only, historically, and predated catalog v2/protocol v2). The Stage 7b source-tree kit is in [`os/vendor-orbo/`](os/vendor-orbo/): prebuilt-APK `Android.bp` (all `presigned: true` + `preprocessed: true`; **no privileged apps and no launcher overrides** — the stock Launcher/Recents and gesture navigation stay in place, Orbo Launcher is a normal Home option; gallery overrides `Gallery2`/`Glimpse`), `orbo_gsi.mk`, two static theme RROs (`OrboThemeOverlay` for `android`, `OrboSystemUiOverlay` for `com.android.systemui`: light/dark `#F5F3EE` / `#000000` / `#FF6B57` tokens + 8dp radii), a local manifest with no `remove-project` entries and `pack-apks.ps1`, which rebuilt/staged the 8 release APKs and passed 29/29 static checks with 0 warnings after storing the launcher dex uncompressed. The launcher override/privileged removal is reflected in `Android.bp` and `pack-apks.ps1` checks (the shipped v1-alpha APK/image predate it; re-run `pack-apks.ps1` and rebuild the image before use): `aapt2 dump permissions` confirms `INTERNET` only on `OrboStore` and `OrboLink`, and both overlays compile+link in isolation with `aapt2`. The default build target is a `userdebug` **developer/testing build** (root over ADB possible; signed with local development keys), not a `user` production build; `build-gsi.sh` warns and labels it that way, and `boot-arm64-qemu.ps1` binds its ADB forward to `127.0.0.1` only. **The first v1-alpha LineageOS 22.2 (`lineage_gsi_arm64`) `system.img` (2,454,011,904 bytes, SHA-256 `9f3d0a98…25e8`) was built on a temporary Azure Ubuntu 24.04 VM; its offline-signed `orbo-os.json` passed `orbo-installer verify` (exit 0). It has not been flashed or booted on hardware or an emulator, the RROs/default Home have never been observed live, and no Quick Settings theming is implemented or live.** Stage 7a (validate a prebuilt GSI) is blocked on an unlockable spare test device + GSI variant; flash/boot validation, a `user` build with its own release keys (SELinux enforcing, no ADB root), key custody/rotation, third-party source/notice compliance for any redistribution (see [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)) and hosting remain pending.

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
os/                          # Phase 7 (OS/GSI) plan + manifest validation kit (OrboOsManifest.java; see os/PLAN.md); vendor-orbo/ Stage 7b source-tree kit (Android.bp, orbo_gsi.mk, 2 static RROs, local manifest, pack-apks.ps1); Stage 7a sibling repo orbo-os deleted by owner (not online); v1-alpha system.img built and cryptographically verified (not flashed or booted)
docs/PC_LINK_PROTOCOL.md     # PC Link v2 protocol specification (commit-reveal pairing, gate, v1 rejected)
website/                     # Static zero-tracking site source (live: jojin1709.github.io/orbo via Pages Actions from this repo; see website/PLAN.md)
design/                      # reference mockups
docs/assets/                 # logo + README screenshots
LICENSE                      # GPL-3.0 source licence (website content: website/LICENSE, CC BY 4.0)
CONTRIBUTING.md              # how to build/test/contribute (also CODE_OF_CONDUCT.md, SECURITY.md, PRIVACY.md, CHANGELOG.md)
THIRD_PARTY_NOTICES.md       # AOSP/LineageOS/kernel/crate licences + GPL source obligations
.opencode/skills/            # orbo-design + pinned Android skills
.opencode/agents/            # ui-designer · compose-dev · reviewer
```

---

## License & Policies

Orbo's source code is licensed under the **GNU General Public License, version 3 (GPL-3.0)** — see [`LICENSE`](LICENSE). Website content in `website/` (text, screenshots, logo, icons) is licensed under **CC BY 4.0**; the site's stylesheet and script are code under GPL-3.0 — see [`website/LICENSE`](website/LICENSE). The bundled **Manrope** font is under the [SIL Open Font License 1.1](design-kit/src/main/res/raw/manrope_ofl.txt) © 2018 The Manrope Project Authors. The OS image and desktop tools include third-party software (AOSP/LineageOS Apache-2.0, Linux kernel GPL-2.0, Rust crates, AndroidX, etc.): see [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) for notices and GPL/LGPL source-availability obligations before redistributing the image.

- [AGENTS.md](AGENTS.md) · [PLAN.md](PLAN.md) · [LICENSE](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md) · [Website licence](website/LICENSE) · [Manrope OFL](design-kit/src/main/res/raw/manrope_ofl.txt)
- Community: [Contributing](CONTRIBUTING.md) · [Code of Conduct](CODE_OF_CONDUCT.md) · [Security policy](SECURITY.md) · [Privacy](PRIVACY.md) · [Changelog](CHANGELOG.md) · [Sponsor](https://github.com/sponsors/jojin1709)

<p align="center">
  <sub>Developed by <strong>JOJIN JOHN</strong> · Independent project, not affiliated with Google, LineageOS, or Apple.</sub>
</p>
