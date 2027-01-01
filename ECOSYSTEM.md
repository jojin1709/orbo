# Orbo Ecosystem

Status: **proposal + live status (updated 2027-01-01).** Shipped so far:
Launcher v1, `:design-kit`, **all five core apps** — **Notes**, **Files**,
**Gallery**, **Dialer**, **Messages** — the **Store client + catalog
signing tool** (`apps/store`, `tools/catalog`), the **static website**
(`website/`, published at <https://jojin1709.github.io/orbo/> by GitHub
Pages Actions from this repo — no separate site repo),
and **PC Link** (USB + LAN, protocol v2) — the **Orbo
Link** phone app (`apps/link`, declares only `INTERNET` for the local
socket) plus the **`orbo-link`** desktop CLI (`tools/pc-link`, Rust). All
apps emulator-verified; PC Link's LAN path was also verified end-to-end on
a physical Android 13 phone (`SM-A032F`) over Wi-Fi, while full real-phone
QA stays pending (Dialer's dial pad was also checked on `SM-A032F`, no
calls placed). **Installer v1** (`tools/installer`, Rust CLI
`orbo-installer`) is shipped: offline verification, signed OS-image
manifests, verified downloads, device listing, `sideload` (verified on the
emulator with real `adb` and `curl`, local and downloaded APKs) and `flash`
with safety gates (verified with fake `fastboot` only — real flashing is not
claimed and awaits an unlocked device + a Phase 7 image). OS (Phase 7) is
still a proposal below, in dependency order; [`os/PLAN.md`](os/PLAN.md) and
the manifest validation kit (`os/OrboOsManifest.java`, tested against
`orbo-installer` on the test image) exist, and the Stage 7a toolkit (Orbo
layer scripts + 7a runbook, verified on the emulator only) lives in the
sibling public `orbo-os` repo (deleted by the owner 2027-01-01; no longer online). The
first v1-alpha LineageOS 22.2 GSI `system.img` is built and cryptographically
verified (`orbo-installer verify` exit 0), but **not flashed or booted yet**.
Licences decided: GPL-3.0 for source
code, CC BY 4.0 for website content.

Orbo is a full ecosystem, not only a launcher: a phone home screen, a set of
core apps, a design system shared by all of them, a store for updates, a
website, a PC installer, a local-only PC link, and eventually an OS image
(LineageOS GSI) with Orbo built in.

## Non-negotiables (every component)

- **Zero tracking:** no analytics, ads, crash-telemetry beacons, fingerprinting,
  accounts, or cloud relay. Diagnostics stay on-device and are exported only
  manually by the user.
- **No Google Play services dependency** in any Orbo component.
- **Permissions only when needed**, and every app must keep working when a
  permission is denied (degraded, not broken).
- **Internet only where declared below**, only ever user-initiated, and only
  to the declared endpoint. Anything needing internet must say why — see the
  register under [Internet register](#internet-register).
- **Offline signing keys never enter any repo.** Release artifacts are
  checksummed (SHA-256 at minimum) and signed; the Store/Installer verify
  before installing anything.
- Small steps: propose → build → fix → commit → show output. (Same rule as
  `AGENTS.md`, applied ecosystem-wide.)

## This laptop — measured 2026-12-25

| Spec | Value |
| :--- | :--- |
| CPU | Intel i5-12500H — 12 physical / 16 logical cores |
| RAM | 15.6 GB |
| OS | Windows 11 Home 64-bit (`wsl.exe` present; no Linux distro assumed) |
| Disk free | `E:` 235.1 GB · `C:` 43.3 GB |

Verdicts below ("buildable here") mean *compile and package* on this machine.
Device testing always needs the phone over USB — compilation is never claimed
as proof something works on hardware.

## Ecosystem map

```mermaid
flowchart TD
    DK["Design Kit<br/>(shared tokens + components)"] --> L["Launcher"]
    DK --> CORE["Core apps<br/>Files · Gallery · Notes · Dialer · Messages"]
    DK --> STORE["Store (client)"]
    L --> OS["Orbo OS<br/>(LineageOS GSI + preinstalled Orbo)"]
    CORE --> OS
    STORE --> OS
    CAT["Signed catalog + APKs<br/>(static hosting)"] --> STORE
    CAT --> WEB["Website<br/>(downloads, docs, releases)"]
    WEB --> INST["Installer (PC tool)"]
    CAT --> INST
    OS --> INST
    LINK["PC Link (local-only)"] -. "USB / LAN, no cloud" .-> L
    LINK -.-> CORE
```

## Summary

| # | Component | Tech (proposed) | Internet at runtime? | Buildable on this laptop? |
| :--- | :--- | :--- | :--- | :--- |
| 1 | Launcher | Kotlin + Jetpack Compose (exists) | **No** | ✅ Yes — already building |
| 2 | Design Kit | Android library module + tokens | **No** | ✅ Yes |
| 3 | Core apps | Kotlin + Compose, separate APKs | **No** (see per-app notes) | ✅ Yes (compile); role/device tests need phone |
| 4 | Store | Android client + static signed catalog | **Yes — declared below** | ✅ Yes (client + catalog tooling) |
| 5 | Website | Static HTML/CSS (GitHub Pages) | **Yes — it is a website** | ✅ Yes (trivial) |
| 6 | Installer | Rust CLI for Windows (built: `tools/installer`, `orbo-installer`; library portable) | **Optional, user-initiated only** | ✅ Yes — built; verify/download/sideload verified (real `curl` loopback + emulator `adb`); `flash` verified with fake `fastboot` only, real flashing untested |
| 7 | OS (LineageOS GSI) | AOSP/LineageOS tree, Linux build | No (build sync needs internet) | ✅ First v1-alpha LineageOS 22.2 `system.img` built on Azure and cryptographically verified (`orbo-installer verify` exit 0), **not flashed or booted**; PLAN + manifest kit + Stage 7b kit in `os/`; Stage 7a layer scripts + runbook formerly in `orbo-os` (deleted by owner; emulator-verified only, historically); device validation gated on decision #4 |
| 8 | PC Link | Android app (`apps/link`) + Rust CLI (`tools/pc-link`) | **No external internet** (`INTERNET` declared solely for the local LAN socket) | ✅ Yes - emulator-verified end-to-end over `adb forward` and TCP; LAN path (mDNS discovery, pairing, transfers) verified on a physical Android 13 phone over Wi-Fi; physical USB cable pending |

**Build order:** Design Kit extraction → Launcher v1 finish (Steps D–H) →
core apps → Store (catalog format first) → Website → PC Link → Installer →
OS (prebuilt-GSI validation first, full source build last, on a Linux builder).

Why this order: every user-facing app shares the Design Kit, so it comes
first; the Launcher is the proof of the kit and the default-home entry point
everything else hangs off; the Store needs signed release artifacts to exist
before it has anything to distribute; the Installer needs artifacts (Store
packages / OS images) before flashing them means anything; the OS is last
because it only packages and hardens what already works as standalone APKs.

---

## 1. Launcher

- **Purpose:** the default Home app. Greeting/date, most-used apps at the
  bottom, swipe-up search, half-circle app dial from a coral corner handle,
  basic settings. Current state: Steps A–H done — launcher v1 complete
  and emulator-verified (scaffold, theme, HOME role + real app
  list/launch, root-Back guard, phone-Settings shortcut, most-used row
  with local counting, on-device greeting name, swipe-up search replacing
  the home app list, half-circle app dial, in-app Settings with theme
  override/default-Home/reset/about, reviewer fixes, short animations,
  original icon). Real-phone verification still pending; see README's
  not-tested list.
- **Tech:** Kotlin + Jetpack Compose, `minSdk 26`, `compile/targetSdk 36`,
  AGP 9.0.1 / Gradle 9.1.0 / Kotlin 2.3.20 (pinned in
  `gradle/libs.versions.toml`), Manrope variable font bundled (OFL).
- **Dependencies:** Android SDK + JDK 17 (on `E:\dev`); narrow `<queries>`
  visibility (MAIN/LAUNCHER) — never the broad package-query permission.
- **Build order:** first app; in progress. Steps D–H complete v1.
- **Internet:** none. No `INTERNET` permission (verified in merged manifest).
- **Buildable here:** ✅ Proven — `assembleDebug` + previews + unit tests run
  on this laptop today.

## 2. Design Kit

- **Purpose:** the single source of Orbo's look — color/shape/type tokens,
  `OrboTheme` (light/dark), the bundled Manrope font, and shared components
  (8dp search bar, app tiles/rows, section headers, empty states, coral
  circle decorations). Every Orbo app and the OS preinstalled apps must look
  like one family.
- **Status (2026-12-27):** `:design-kit` module shipped
  (`org.orbo.designkit`); colors, theme, Manrope + OFL, shape tokens,
  animation helper and `OrboCircleBackground` moved verbatim from the
  Launcher, which now depends on it. Notes and Files also consume it.
  Before/after emulator screenshots (light/dark) were identical; no behavior
  change. Remaining kit work (shared search bar/app-row components) follows
  the rule of two in the migration proposal below.
- **Tech:** Android library module (`:design-kit`, proposed below) +
  token/design documentation. Compose UI only; no app logic, no navigation,
  no data layer.
- **Dependencies:** Compose BOM + Material 3 primitives (re-tokenized, never
  stock-looking), the Manrope TTF + OFL text.
- **Build order:** **0 — before any second app.** Extracted from the Launcher
  once, then all apps consume it.
- **Internet:** none at runtime. (Build-time dependency downloads on the dev
  machine are a build input, not app behavior.)
- **Buildable here:** ✅ Yes — an Android library is lighter than an app.

### Proposal: moving theme/components into a shared module

*Proposal only — nothing has been moved.*

```text
:design-kit                    (new Android library, namespace org.orbo.designkit)
├── ui/theme/                  Color.kt · Type.kt (Manrope) · Theme.kt · Shapes
├── ui/components/             OrboSearchBar · AppTile/AppRow · SectionHeader
│                              EmptyState · CoralCircleBackground (added when
│                              a second app actually needs them — rule of two)
├── res/font/                  manrope_variable.ttf (moved from launcher)
└── res/raw/                   manrope_ofl.txt (moved from launcher)

:app (launcher)  ── implementation(project(":design-kit"))
:files :gallery :notes :dialer :messages :store ── implementation(project(":design-kit"))
```

Migration steps (each its own commit, build + preview-render compare after
each, exactly like Step B):

1. Create empty `:design-kit` library; `settings.gradle.kts` gains
   `include(":design-kit")`; no behavior change.
2. Move `Color.kt`, `Type.kt`, `Theme.kt`, the font and OFL file *verbatim*;
   launcher depends on the module. Build + light/dark previews must match
   Step B/C renders pixel-for-pixel in structure (same tokens, same text).
3. Extract shared components into the kit only when the Launcher (Step E/F)
   and a core app both need them — search bar, app row/tile, section header
   are the expected first three. One-off screen code stays in its app.
4. Core apps are scaffolded against the kit from day one; nothing app-specific
   (package lists, usage counters, navigation graphs) enters the kit.
5. OS phase: the same module is built inside the LineageOS tree (source
   inclusion or prebuilt AAR — decision at OS time), so preinstalled apps use
   identical tokens. Kit versioning starts as "in-repo, version = app
   version"; a published versioned artifact is only introduced if/when apps
   live in separate repos.

Kit guardrails: public API = tokens + theme + components (stable, reviewed by
the `reviewer` agent for design match); internal implementations may change
freely. No AndroidX version may be pinned inside the kit that conflicts with
an app's catalog — versions stay in the shared `libs.versions.toml`.

## 3. Core apps

Five separate Android apps (separate packages, separately installable,
separately removable — the OS image preinstalls them, the Store can update
them). All: Kotlin + Compose, `minSdk 26`, consuming the Design Kit,
**no internet permission** unless declared, permissions asked at the moment
of need with a working denied-state.

### 3a. Files

- **Purpose:** browse local storage (internal + SD), copy/move, share-out via
  system intents.
- **Tech:** Compose + Storage Access Framework/MediaStore; no storage
  permission blanket — user picks folders (SAF), so it works with zero
  permissions granted.
- **Dependencies:** Design Kit. Build order: first core app (no sensitive
  roles).
- **Internet:** none.
- **Buildable here:** ✅ shipped as `apps/files` (`org.orbo.files`,
  2026-12-27): SAF `OpenDocumentTree` only, zero permissions,
  `allowBackup=false`; browse/open/search/sort/new folder/rename/verified
  copy+move/share/delete-with-confirmation. Emulator-verified on `orbo-test`;
  real-phone test pending.

### 3b. Gallery

- **Purpose:** local photos/videos timeline, albums by folder, viewer.
- **Tech:** Compose + MediaStore queries, sampled thumbnails (Coil-style
  loading hand-rolled or a core-safe image loader — decision at build time;
  no analytics regardless).
- **Dependencies:** Design Kit. Build order: with Files.
- **Internet:** none — no cloud albums, no photo backup.
- **Buildable here:** ✅ shipped as `apps/gallery` (`org.orbo.gallery`,
  2026-12-27): MediaStore timeline grouped by month, albums by folder,
  bounded thumbnail/full-image decode with LRU cache, viewer with prev/next
  and share, video opened via system player; media-read permission asked at
  need with a zero-permission SAF folder fallback when denied;
  `allowBackup=false`. Emulator-verified on `orbo-test` with dummy images;
  real-phone and video-playback tests pending.

### 3c. Notes

- **Purpose:** plain local notes (list, edit, search, pin), export/import as
  plain files.
- **Tech:** Compose + Room (SQLite) or DataStore; text-only v1.
- **Dependencies:** Design Kit. Build order: with Files (self-contained).
- **Internet:** none — no sync, no accounts. Sync is explicitly *not* v1;
  if ever added it needs a new internet declaration + user opt-in design.
- **Status (2026-12-26):** built as `:notes` (`apps/notes`,
  `org.orbo.notes`) using `:design-kit`; local Room storage, SAF JSON
  export/import, no permissions, `allowBackup=false`. Emulator-verified
  (create/edit/search/pin/delete-undo/restart/export-import/rotation/
  large-font/light-dark); real-phone test pending.
- **Buildable here:** ✅ yes, fully testable with unit tests off-device.

### 3d. Dialer

- **Purpose:** place/receive calls, contacts, call log, emergency dialing.
- **Tech:** Compose + Telecom/RoleManager (`ROLE_DIALER` request flow),
  `TelecomManager`/in-call service APIs.
- **Dependencies:** Design Kit, phone app state permissions. Build order:
  after Files/Gallery/Notes — role-gated, needs careful permission design.
- **Internet:** none (cellular telephony is the carrier network, not the
  internet; no VoIP in v1).
- **Permissions:** v1 ships as `apps/dialer` (`org.orbo.dialer`,
  2026-12-28): **zero-call-permission** dial pad using `ACTION_DIAL`
  (emergency numbers work with no grants), plus optional read-only
  `READ_CONTACTS` / `READ_CALL_LOG` requested only when those views are
  opened, with working denied states and `allowBackup=false`. The
  `ROLE_DIALER` default-app flow and `InCallService` are deliberately **not**
  claimed in v1 — see open decision #3.
- **Buildable here:** ✅ shipped; pad verified on emulator and `SM-A032F`
  (no calls placed, personal read permissions left denied); role flows and
  call audio remain untested.

### 3e. Messages

- **Purpose:** SMS/MMS conversations, send/receive, notifications.
- **Tech:** Compose + Telephony APIs + RoleManager (`ROLE_SMS` request flow).
  Becoming the default SMS app carries platform obligations (respond to
  deliveries, handle MMS APN config) — that's the main cost.
- **Dependencies:** Design Kit, default-SMS role. Build order: last core app,
  after Dialer patterns exist.
- **Internet:** **none for SMS/MMS** (carrier network). RCS is explicitly
  out of v1: RCS needs internet endpoints and a Google/Jibe-stack dependency
  that conflicts with the no-GMS/no-tracking rules. If RCS is ever proposed,
  it must be a separate, declared, opt-in component with its own review.
- **Buildable here:** ✅ shipped as `apps/messages` (`org.orbo.messages`,
  2026-12-28): read-only SMS conversations/threads, search, and
  `ACTION_SENDTO` reply hand-off to the existing default SMS app;
  `READ_SMS` requested at need with a working denied state;
  no `SEND_SMS`, no `RECEIVE_SMS`, no `INTERNET`, `allowBackup=false`.
  The `ROLE_SMS` default-app flow is not claimed in v1 (open decision #3).
  Emulator-verified with no SMS content; real-SIM testing pending.

## 4. Store

- **Purpose:** distributes and updates Orbo core apps (and later, curated
  third-party FOSS apps) without Google Play.
- **Tech:** Android client (Kotlin + Compose, Design Kit) over a **static
  signed catalog, format v2**: one JSON listing `version: 2`, a required
  rising `sequence` (>= 1), `updated`, a UTC `expires` date (inclusive; expired
  catalogs are rejected), and per-app `package`, `name`, `versionName`,
  `apkUrl`, `sha256`, required `signerSha256` (APK signing-certificate
  SHA-256), `permissions` and `notes`. Package names must be valid Android
  package ids before they are used in file names. No accounts, no server
  database, no recommendation engine in v1. A small signed-catalog
  *generator* (repo tooling) produces the catalog from release artifacts; the
  signing key stays offline and is separate from the OS release key.
- **Dependencies:** signed releases of §1/§3 (and §7 images), catalog format
  spec, hosting (Website/releases). Build order: **after** the Launcher and
  at least the first core apps have signed releases; catalog format is
  designed before the client.
- **Internet: YES — declared.** Why: fetching the catalog and APK updates is
  the Store's entire job; those bytes don't exist on the phone. Rules that
  keep it zero-tracking: downloads go only to the catalog's declared URLs,
  only when the user taps update/install, no analytics/beacons, no account,
  hash + signature verified before the system installer is invoked, and the
  catalog itself is signed so a compromised mirror can't push malware.
- **Buildable here:** ✅ shipped as `apps/store` (`org.orbo.store`) +
  `tools/catalog/CatalogTool.java`: **catalog v2** (ECDSA P-256 /
  SHA256withECDSA over raw catalog bytes), offline generator/signer/verifier
  with APK v2/v3 signing-block certificate extraction (auto-fills
  `signerSha256` when not supplied in `apps.tsv`) and sequence/expiry defaults,
  and a Compose client with user-configurable catalog URL, signature
  verification against the **embedded production catalog public key** (SPKI
  DER SHA-256 `98e427aabfc1130a57c504225eef3e9e7c99d476c2f2e17bb85ad3ff6fad51bb`,
  separate from the OS release key; tests override with a throwaway fixture
  key), expiry + per-URL rising-sequence replay rejection persisted in
  SharedPreferences, bounded download, streaming SHA-256 check, APK package
  name + signing-certificate SHA-256 verification via
  `PackageManager.getPackageArchiveInfo` before the system-installer hand-off
  via FileProvider. Declares `INTERNET` (+ `REQUEST_INSTALL_PACKAGES`); the
  other Orbo app with `INTERNET` is Orbo Link, solely for its local LAN socket
  (§8). `allowBackup=false`; release network config requires HTTPS (debug-only
  cleartext for `10.0.2.2` local testing). The catalog private key was
  generated offline and stays outside the repo; a public catalog host is
  still pending. Emulator-verified against a local signed catalog (v1 flow);
  catalog v2, replay/expiry and APK signer checks are unit-tested, not yet
  re-run on an emulator or real phone.

## 5. Website

- **Purpose:** project home — downloads, release notes, design/ecosystem
  docs, install guides (including “switch back to your old launcher”),
  sponsor/support links.
- **Tech:** static HTML/CSS with at most tiny dependency-free JS, hosted on
  GitHub Pages (same pattern as the author's other project sites).
- **Dependencies:** release artifacts + catalog (§4). Build order: a minimal
  site can exist early; download pages only once releases exist.
- **Internet: YES by definition** — it is a website. Zero-tracking rules for
  the site itself: no analytics, no cookies, no third-party fonts/scripts
  (self-host everything, Manrope included), no social-media trackers.
- **Buildable here:** ✅ trivially (static files). **Hosting (updated
  2027-01-01):** GitHub Pages Actions from this repo
  (`.github/workflows/pages.yml` publishes `website/` minus `PLAN.md` on
  pushes touching `website/**`); no separate site repository. (Originally
  decided 2026-12-28 as a separate public `orbo-site` repo when this repo
  was private; superseded — the owner deleted `orbo-site` and wants
  everything in this repo.) Content licence: CC BY 4.0 (site
  CSS/JS are code under GPL-3.0).
- **Status (2026-12-29):** built as `website/` — `index.html`,
  `apps.html`, `privacy.html`, `roadmap.html`, `404.html`; self-hosted
  Manrope + OFL; original SVG icons from the app vector drawables; emulator
  screenshots with dummy data; light/dark themes with system default and an
  optional `orbo-theme` toggle; no analytics, cookies, beacons, ads, GMS, or
  third-party requests; content and navigation work with JavaScript off.
  **Published at <https://jojin1709.github.io/orbo/>** (GitHub Pages
  Actions from this repo, artifact = `website/` without `PLAN.md`,
  HTTPS enforced; earlier deployments used a separate `orbo-site` repo).
  Verified locally in headless Chromium/Edge (1440px
  + 390px, light + dark, JS on + off, plus a layout sweep of all five pages
  at 11 widths from 320px to 1440px): all pages and files return 200
  under the `/orbo/` prefix, zero external requests, no horizontal
  overflow, all images load, decorative circles never sit under text,
  contrast ≥ 6.27:1, no console errors; the live deployment was checked the
  same way plus its 404 page. **Updated and republished 2026-12-29** after
  the PC Link LAN phase: Orbo Link added as the eighth app (icon, emulator
  screenshot, page section), the two declared-`INTERNET` apps explained
  (Store + Orbo Link local socket), a PC Link rules section on privacy,
  roadmap phase 5 marked shipped and decision #2 answered, and stale
  “site pending publication” text removed; re-verified (static audit PASS,
  22-job headless-Edge matrix incl. 320px, min contrast 6.57:1, no console
  errors) and 29/29 published files + 404 verified live. **Updated and
  republished again 2026-12-29** for the real-phone LAN verification (index
  hero note/roadmap snapshot, Orbo Link section on apps, roadmap phase 5 +
  “not tested yet” list), re-verified with the same 22-job matrix (min
  contrast 6.57:1, no console errors) and 29/29 published files + 404
  verified live (`orbo-site` `6421d87`). **Firefox, Safari, and
  physical-phone checks of this website are not done.** CI
  (`.github/workflows/ci.yml`) now runs the app/tool unit tests; the static
  site itself has no build step. Updated again 2027-01-01 for v1-alpha +
  the protocol/catalog hardening (see `website/PLAN.md` item 12), and
  moved to GitHub Pages Actions publishing from this repo (no separate
  site repo; the briefly recreated `orbo-site` is being deleted again).

## 6. Installer

- **Purpose:** the PC-side tool a user runs once: verify and flash the Orbo
  OS image (GSI) via fastboot, or sideload Store packages, with plain-language
  warnings and checks at every destructive step.
- **Tech (built):** Rust CLI for Windows first (`tools/installer`, binary
  `orbo-installer`, single ~0.5 MB release executable, no runtime to
  install; the library is portable Rust; shells out to `adb`/`fastboot`/
  `curl` which the user provides), SHA-256 + ECDSA P-256 (SHA256withECDSA
  over the exact raw file bytes, base64 ASN.1 DER — the same scheme as the
  Store catalog) verification built in. Commands: `verify`, `fetch`,
  `catalog`, `devices`, `sideload`, `flash`. A GUI is a later phase only if
  the CLI proves insufficient.
- **Dependencies:** Store release artifacts + OS images (§4, §7), `adb`/
  `fastboot` binaries. Build order: after Store/OS artifacts exist to install.
- **Internet: OPTIONAL — declared.** Why: only to *download* an image/catalog
  the user explicitly asked for. Implemented with the system `curl`, invoked
  only by `fetch <url>`, `catalog --url`, `sideload` with `--catalog-url` or
  without `--apk`, or an explicit download of a manifest/image. HTTPS is
  enforced (curl `--proto =https --proto-redir =https`); plain `http://` is
  accepted only for loopback hosts (`127.0.0.1`, `localhost`, `[::1]`) for
  local servers/tests. Downloads are size-capped (catalog/manifest 1 MiB,
  signature 4 KiB, APK 100 MB, default 8 GiB), streamed to a temp file,
  hash- and/or signature-verified before the file appears, never overwrite,
  and temp files are deleted on failure. Verifying, `devices`, sideloading a
  local APK and flashing a local file are fully offline; no telemetry, no
  update checks, no background or automatic network access. The only state is
  the catalog replay high-water mark: `catalog --url` records the last
  accepted sequence per URL in `catalog-sequence.json` under
  `ORBO_INSTALLER_STATE_DIR` (or `%LOCALAPPDATA%\orbo-installer`,
  `$XDG_STATE_HOME/orbo-installer`, `~/.local/state/orbo-installer`), advanced
  only after signature + v2 structure + expiry + sequence checks pass.
- **Buildable here:** ✅ shipped as `tools/installer` (`orbo-installer`
  1.0.0; dependencies `p256`, `sha2`, `serde`, `serde_json`, `base64`,
  `hex`). Flashing can only be tested with a device + unlocked bootloader,
  and is never claimed without that.
- **Status (2027-01-01):** **CLI shipped; verified with unit/CLI tests,
  real `adb`/`curl` on the emulator (earlier build) and a fake `fastboot`;
  real flashing is NOT verified.** **Pinned keys:** the binary embeds the OS
  release public key (SPKI DER SHA-256
  `aa426cf08eab971275f095eaf8ab4f0c8aa3a2a965bfe72725c6ecad14e1e55e`) as the
  default for `verify --manifest`/`--sig`, `fetch` with a signature, and
  `flash --manifest`; and the Store catalog public key (SHA-256
  `98e427aabfc1130a57c504225eef3e9e7c99d476c2f2e17bb85ad3ff6fad51bb`) for
  `catalog`, downloaded catalogs and `sideload`. `--pubkey` overrides either.
  The private halves stay offline outside the repo; fixtures use a throwaway
  test key and the pinned defaults reject them.
  - `verify` — streaming SHA-256 + exact-size checks and detached ECDSA
    P-256 signatures over any file; signed `orbo-os-image/v1` manifest
    (`format`, `name`, `version`, `imageName` plain file name, `sha256`,
    `size`, optional `products` fastboot-product allowlist, `imageUrl`,
    `notes`; unknown fields rejected, size caps enforced); `--image` checks an
    image against the manifest.
  - `fetch` — explicit download verified by `--sha256` and/or a detached
    signature (`--sig` local or `--sig-url`; pinned release key by default),
    `--size`/`--max-bytes` caps, temp file + verify + rename, refuses to
    overwrite an existing file.
  - `catalog` — verifies and lists a Store catalog **v2** (same format and
    strict rules as `apps/store` + `tools/catalog`: required `sequence`,
    `expires`, valid package names and `signerSha256`), from local files or a
    URL (`--url`; signature from `--sig-url` or `<url>.sig`; rejects expired
    catalogs and a sequence not greater than the last accepted one for that
    URL, storing the high-water mark only after all checks pass).
  - `devices` — lists `adb` and `fastboot` devices with plain-language state
    and next-step hints (e.g. `unauthorized` → accept the USB debugging
    prompt). Tools resolve from `--adb`/`--fastboot`, `ORBO_ADB`/
    `ORBO_FASTBOOT`, `ANDROID_HOME`/`ANDROID_SDK_ROOT` `platform-tools/`,
    then PATH; a missing tool is reported, never downloaded.
  - `sideload` — verifies the signed catalog and the chosen app's SHA-256
    (local `--apk` must match, or `apkUrl` is downloaded to an `.apk` temp
    file capped at 100 MB), selects exactly one usable `adb` device
    (`--serial`; refuses `unauthorized`/`offline`/ambiguous with hints),
    runs `adb -s <serial> install -r <apk>`, deletes a downloaded APK
    afterwards, and reports adb failures with hints (success only when adb
    exits 0 and prints `Success`).
  - `flash` — verifies the image (signed manifest, or explicit `--sha256`
    with optional `--size`/`--product`) **before any device command**;
    requires exactly one fastboot device (`--serial`); `getvar product` must
    be readable and match the manifest's `products` allowlist or `--product`
    — a **generic manifest (`products: []`) requires `--product <product>`**
    and `--product` is accepted with any manifest only if it matches the
    device; `getvar unlocked` must be `yes` (the installer never unlocks,
    wipes, or bypasses a locked bootloader); shows a plain-language plan
    (release, image, hash, products, device, fastbootd/bootloader mode, slot
    when reported, exact commands, backup/stock-firmware guidance, the
    possibility of a data wipe with `fastboot -w` (not run by the installer),
    the AVB/`vbmeta` caveat, developer/testing-build and no-hardware-validation
    warnings, and a fastbootd notice when `is-userspace: no`) and requires
    typing `FLASH` unless `--yes` is given; runs only
    `fastboot -s <serial> flash system <image>`, accepts success only on
    exit 0 + a `Writing ... system ... OKAY` line + no `FAILED`, and runs
    `fastboot -s <serial> reboot` only with `--reboot` and only after
    success. Never erases, wipes, changes slots, or runs
    `flashing unlock`/`oem unlock`.
  - **Verified:** `cargo test --offline` — 67 unit tests (66 library + 1
    main) + 29 CLI integration tests = 96 (see `tools/installer/PLAN.md` for
    the breakdown): SHA-256 vectors; ECDSA P-256 accept/tamper/wrong-key/
    malformed; key inputs as SPKI DER, PEM, base64 and raw SEC1; strict
    manifest and catalog v2 parsing (required sequence/expires/signerSha256,
    package-name rules, expiry/replay rejection, per-URL state map); URL
    rules; curl TLS flags and size caps; download cleanup on
    hash/size/signature/cap failure; real `curl` against a loopback HTTP
    server for `catalog --url` (first accept then replay rejection with an
    isolated state dir) and `fetch` (success, 404, mismatch, `--max-bytes`,
    overwrite refusal); pinned-key defaults rejecting fixtures signed by the
    throwaway test key; adb/fastboot/getvar parsing including a real wireless
    serial that contains spaces; device selection; sideload with a mocked
    runner and with fake `adb` `.cmd` tools; every `flash` gate and failure
    path with a fake `fastboot` `.cmd` tool recording exact arguments (typed
    `FLASH` vs cancel/EOF, `--yes`, `--reboot`, locked bootloader, product
    mismatch, generic manifest refused without `--product` then proceeding
    with matching `--product`, tampered image, failed flash, exit 0 without
    write confirmation, failed reboot, usage errors). Cross-language fixtures
    are signed with `tools/catalog/CatalogTool.java` and the throwaway test
    key (private half stayed outside git). Release build:
    `orbo-installer.exe` 0.54 MB, runs standalone.
  - **Real-tool checks (2026-12-29):** `orbo-installer devices` against the
    real `adb`/`fastboot` listed the physical phone over wireless debugging
    (`adb-R9ZT601N1ST-Fn8cmg (2)._adb-tls-connect._tcp`, model SM-A032F) and
    `emulator-5554`, and reported no fastboot devices with a hint. Real
    `sideload` of `link-debug.apk` (15,710,035 bytes) to `emulator-5554`
    through a throwaway signed catalog succeeded both from a local `--apk`
    and through the download path (`--catalog-url` on a loopback server,
    downloaded by real `curl`, SHA-256 verified, installed with
    `adb install -r`, temp APK removed; the emulator's `lastUpdateTime`
    advanced each time, to 22:47:25 and 22:49:02). That real check caught
    and fixed a bug: downloaded APKs now use an `.apk` temp name because adb
    refuses other extensions.
  - **Not verified (do not claim):** an actual flash of any image on any
    device (no unlocked test device; the daily phone must not be unlocked;
    no Phase 7 GSI exists yet — open decision #4), fastbootd /
    dynamic-partition flashing, A/B slot behaviour, real `fastboot getvar`
    output on a physical device (parsing is tested against documented
    fastboot output and the fake tool), bootloader unlock procedures,
    hardware other than the emulator and the real phone over wireless adb,
    key custody/rotation or a real-device flow with the pinned keys (the
    embedded keys are tested against fixtures; `--pubkey` overrides), public
    HTTPS hosting of a real catalog/manifest, and any non-Windows build/run
    (the library is portable Rust but only Windows was built and executed).
    The earlier real-tool checks above (2026-12-29) ran before the v2/pinned-key
    changes. Full step log: [`tools/installer/PLAN.md`](tools/installer/PLAN.md).

## 7. OS — LineageOS GSI

- **Purpose:** the end state — a LineageOS-based system image with Orbo
  preinstalled (Launcher as default Home, core apps present), updatable
  through the Store/Installer path.
- **Tech:** AOSP/LineageOS build system on Linux (repo sync + `brunch`/GSI
  targets, Treble `arm64` dynamically-partitioned variants as applicable),
  Orbo components integrated as (priv-)apps built from source or
  prebuilt-signed, platform signing keys kept offline in the build
  environment — never in git.
- **Dependencies:** everything above (apps must exist and be stable as
  standalone APKs first), a chosen target device/GSI variant, vendor/DTBO
  blobs per device.
- **Build order:** **last, in two phases.**
  1. *Validate with a prebuilt GSI:* flash a stock prebuilt LineageOS GSI on
     a test device, sideload Orbo APKs, verify roles/permissions/defaults.
     No source build — proves device compatibility cheaply.
  2. *Full source build:* only once phase 1 passes and a proper Linux
     builder exists (below).
- **Internet:** none at runtime (updates flow through §4/§6). The *build*
  needs internet (repo sync) — that's a dev-machine input, not app behavior.
  No GMS in the image; MicroG or similar is a separate, user-installed,
  explicitly-declared choice, never bundled silently.
- **Buildable here:** ❌ **Not a full build on this laptop.** A LineageOS
  sync + out tree + ccache typically needs ~250–400 GB (this laptop has
  235 GB free on `E:` and 43 GB on `C:`), builds are designed for a Linux
  host (WSL2 on Windows 11 Home adds its own disk/RAM overhead), and image
  linking prefers 32 GB RAM (16 GB is marginal and swap-thrashing-prone).
  The 12-core CPU is fine; disk and RAM are the walls. Editing/patching
  Orbo's product integration and building individual Orbo modules is fine
  here; the full image build belongs on a Linux machine/CI-class builder
  with ≥32 GB RAM and ≥400 GB free disk, or a cloud builder whose cost is
  accepted explicitly. Never claim a GSI works without flashing it.
- **Status (2026-12-31):** first v1-alpha LineageOS 22.2
  (`lineage_gsi_arm64-trunk_staging-userdebug`) GSI built on a temporary
  Azure Ubuntu 24.04 VM: `system.img` 2,454,011,904 bytes, SHA-256
  `9f3d0a9872aea65f64ef4790ea8a66115ef8c881990e07661609c7d70c0025e8`;
  offline-signed `orbo-os.json` passed `orbo-installer verify` (exit 0,
  ECDSA P-256). **Not flashed or booted on hardware or an emulator.** Earlier
  (2026-12-30): [`os/PLAN.md`](os/PLAN.md) written — two stages
  (7a prebuilt-GSI validation on a spare unlockable device, then 7b full
  source build on a Linux builder), decision gates, manifest/signing flow and
  validation matrix. Validation kit `os/OrboOsManifest.java` (`gen` +
  `check`) built and tested end-to-end with a throwaway key: `CatalogTool`
  signs the generated manifest, `orbo-installer` verifies it and the dummy
  test image (`Manifest signature OK`, `Image OK`, `Pre-flight OK`), and the
  product/name/tamper/usage gates behave (51/51 checks; see the plan).
- **Stage 7a toolkit — `orbo-os` (former public sibling repo, deleted by the
  owner 2027-01-01; no longer online):** `layer/New-OrboLayerCatalog.ps1` prepares a
  validation layer package from this repo's debug APKs (8 APKs +
  `apps.tsv` + signed Store catalog via `CatalogTool`; these sibling scripts
  predate catalog v2 and the separate catalog key), and
  `layer/Install-OrboLayer.ps1` installs the eight packages through
  `orbo-installer sideload` in order (catalog signature + APK SHA-256
  verified; local folder or catalog URL), then grants and verifies Orbo
  Launcher as the default Home app. `runbook/7a-prebuilt-gsi.md` is the full
  7a procedure (device facts, GSI check, throwaway keys, manifest
  `gen`/sign/`check`, `orbo-installer flash`, layer apply, validation matrix,
  rollback, result-log template). **Verified on the `orbo-test` emulator only
  — 59/59 checks** (8/8 sideloads, default Home role + HOME intent, network
  loopback mode, `-Build` path, and negative cases such as wrong key,
  tampered catalog/APK, wrong serial, missing launcher).
  **No device flash or boot yet; 7a is blocked on open decision #4.**
- **Stage 7b source-tree kit — `os/vendor-orbo/` (real-build fixes backported):**
  `Android.bp` imports the eight prebuilt APKs (`presigned: true`,
  `preprocessed: true`; **no privileged apps and no launcher overrides** —
  the stock Launcher3/Launcher3QuickStep/Trebuchet stays so Recents and
  gesture navigation work, and Orbo Launcher is a normal Home option;
  gallery overrides Gallery2/Glimpse; no Dialer/Messaging/DocumentsUI
  overrides), plus `orbo_gsi.mk` (`PRODUCT_PACKAGES`, `ro.orbo.os.variant`,
  `ro.orbo.version`), two cooperating static RROs (`OrboThemeOverlay` for
  `android`, `OrboSystemUiOverlay` for `com.android.systemui`: `#F5F3EE` /
  `#000000` / `#FF6B57` colour tokens + 8dp radii), a sample local manifest
  (placeholder `vendor/orbo` project, **no `remove-project` entries** — the
  old four broke lineage-22.2 Soong builds) and `pack-apks.ps1`
  (build/stage + `aapt2` permission policy: `INTERNET` only on Store and Link,
  plus static/overlay checks: 29/29, 0 warnings after storing launcher dex
  uncompressed; the Android.bp checks now assert no privileged app and no
  launcher override). `build-gsi.sh` defaults to
  `lineage_gsi_arm64-trunk_staging-userdebug` / `lineage_gsi_arm64.mk`,
  explicitly warns/labels `userdebug`/`eng` targets as **developer/testing
  builds** (root over ADB possible, local development keys, not for daily or
  secure use), and the QEMU harness binds its ADB host forward to `127.0.0.1`
  only. `build-gsi.sh` requires `git-lfs`, and lowers the disk gate to 200
  GiB with `--skip-sync`. **The v1-alpha `system.img` is built and
  cryptographically verified; it has not been booted, so runtime overlays/
  default Home are unverified; no Quick Settings theming yet. The v1-alpha
  binaries predate the launcher-override/privileged removal, and no `user`
  build with its own release keys has been produced yet.** See
  [`os/vendor-orbo/README.md`](os/vendor-orbo/README.md).

## 8. PC Link (local-only)

- **Purpose:** phone ↔ user's own PC, with no cloud in the middle: send
  files over USB/Wi-Fi, push text/links to the phone, see phone notifications
  on the PC (scope decision when built; files first).
- **Tech (built):** small Android companion app (`apps/link`, Kotlin +
  Compose on `:design-kit`) + desktop CLI (`tools/pc-link`, Rust — same
  toolchain as the Installer; tray GUI is out of v1). Two transports for
  the same encrypted byte stream: **USB** via the user's own `adb forward`
  to the phone's abstract local socket (`orbo_link_v2`), and **LAN** via a
  TCP listener on port 47821 advertised with Android NSD as
  `_orbolink._tcp.` (TXT `v=2`, `id=<device_id>`) and found from the PC
  with a small built-in mDNS query (`orbo-link discover`, `--lan`) or
  dialled directly with `--endpoint host:port`. Pairing (protocol **v2**)
  uses X25519 ECDH (ephemeral + static) → HKDF-SHA256 → ChaCha20-Poly1305
  with a commit-reveal hello: the PC's pairing hello carries only the
  SHA-256 commit; the phone replies `pair_challenge`, verifies the PC's
  `reveal`, and only then sends `pair_ready`/shows the 6-digit code; the PC
  user types the phone's code and the phone user taps Approve. The phone
  only accepts pairing after the user taps “Pair new PC” (single-use window,
  one prompt at a time, max 5 attempts/minute), and caps connections at 4.
  Each device keeps a local X25519 identity and a pairing record stores only
  the peer's public key, name, and date. Protocol v1 peers are rejected
  (`unsupported_version`). Spec:
  [`docs/PC_LINK_PROTOCOL.md`](docs/PC_LINK_PROTOCOL.md) (§8 LAN details).
- **Dependencies:** Design Kit for the phone UI; a versioned, documented
  local protocol shared by both sides. Build order: after core apps; USB
  phase can precede the Store/Installer.
- **Internet: NO external internet — `INTERNET` declared for the local
  socket only.** The LAN transport talks only to the paired PC on the user's
  own network. Android gates *any* TCP socket and NSD behind `INTERNET`
  (even LAN-only), so `apps/link` declares
  `<uses-permission android:name="android.permission.INTERNET" />` with the
  inline justification “LAN/USB peer link only; no external endpoints, no
  relay, no analytics”. No external endpoints, no relay, no cloud, no
  account, no analytics; undirected inbound connections still have to pass
  the handshake (paired keys or the 6-digit-code pairing flow). The
  merged-manifest check whitelists only that one declaration (plus AndroidX's
  auto non-exported-receiver permission). The Store is no longer the only
  Orbo app with `INTERNET`: it is Store (catalog/updates) and Orbo Link
  (local LAN socket only).
- **Status (2026-12-29):** **USB + LAN phases shipped; emulator-verified
  over USB and TCP, and the LAN path verified end-to-end on a real Android 13
  phone over Wi-Fi; physical USB cable pending.**
  - `apps/link` (`org.orbo.link`, label “Orbo Link”): declares only
    `INTERNET` (+ AndroidX's auto receiver permission), `allowBackup="false"`,
    only the launcher Activity exported + a non-exported FileProvider. PC
    Link switch (off by default, remembered); USB + LAN listeners, NSD
    registration and sessions exist only while the screen is open and the
    switch is on (kept up while the system file picker is covering the
    screen for “Send a file to PC”); UI shows “LAN: <ip>:<port>” while the
    LAN listener is up; pairing card with code + Approve/Reject gated on the
    PC proof; connected state; SAF `OpenDocument` file send; inbox for
    texts/links (Copy, Open only `http(s)`, Delete) and received files (Open
    via FileProvider, Share, Delete; sanitised names, temp file + hash/size
    verification + rename, never overwritten). Design Kit UI (Manrope,
    off-white/black/coral, 8dp corners, original adaptive icon, light/dark).
  - `tools/pc-link` (`orbo-link`, Rust): `pair`, `peers`, `unpair`,
    `status`, `push`, `send`, `receive`, `discover`; USB via `adb forward`
    (`--adb`, `--serial`, `ORBO_ADB`, `ANDROID_HOME`), LAN via mDNS
    discovery (`--lan`, `discover`) or direct `--endpoint host:port`; state
    dir `--state-dir`/`ORBO_LINK_STATE`. Scope v1: files (≤ 200 MiB) and
    text/links (≤ 64 KiB); notification mirroring and clipboard sync are out
    (open decision #2: no notification-listener permission).
  - **Verified on the emulator and in tests:** Rust `cargo test` — 30 lib
    (incl. 9 mDNS packet/parser/interface tests) + 6 handshake + 13 ops + 2
    protocol-vector tests (v2 commit-reveal, gate refusals and v1 rejection
    added); Kotlin JVM tests — crypto + cross-language vector + phone flow +
    LAN label/status tests (plus the v2 pairing-gate unit tests);
    emulator `orbo-test` (v1 build, before protocol v2)
    end-to-end against the real CLI over `adb forward` (USB) and over TCP
    (`adb forward tcp:47821 tcp:47821` + `--endpoint 127.0.0.1:47821`):
    wrong-code reject, pair + Approve over both transports, `status`, `push`
    text/link, PC→phone files (30 B + 150 KB, SHA-256 matched), phone→PC file
    through the real system picker (140 KB, SHA-256 matched), duplicate-name
    inbox naming, FileProvider open, phone Forget + PC unpair + re-pair,
    unpaired-PC refusal, switch off/on and screen hide/show listener + NSD
    re-registration, light/dark screenshots, clean logcat. `aapt2` shows
    `INTERNET` + AndroidX's auto permission only.
  - **Verified on a real phone (SM-A032F, Android 13, debug APK installed
    over wireless debugging, phone and PC on the user's own Wi-Fi LAN):**
    desktop `orbo-link discover` found the phone via mDNS
    (`55359ac8136de375  Orbo Link SM-A032F  192.168.18.38:47821`) after the
    desktop browser was fixed to bind UDP 5353 with address reuse (shared
    with other local mDNS software), join `224.0.0.251` on every active IPv4
    interface and send the PTR query from source port 5353 on each interface
    — Android 13 NSD ignores queries from ephemeral source ports and answers
    multicast, and the host's default multicast route is not Wi-Fi. Fresh
    state pairing: wrong code rejected (PC exit 1, nothing stored), then
    correct code + phone Approve (`peers` lists id, name, date only);
    `status --lan`; `push --lan` text into the phone inbox; PC→phone
    `send --lan` text file (56 B) and 3 MB random binary (SHA-256 matched in
    the phone inbox via `run-as`), duplicate name became `wifi-note (1).txt`;
    phone→PC 2 MB file through the real system file picker (`receive --lan`,
    SHA-256 matched); PC Link switch off/on and Home/relaunch unregistered
    and re-registered NSD and closed/reopened TCP 47821 (discovery and
    `status --lan` failed while off/hidden and worked again after); fresh
    install showed PC Link off with an empty inbox; no crash observed.
  - **Not verified:** protocol v2 commit-reveal, the “Pair new PC” gate,
    connection cap and pairing rate limit on a physical phone or emulator
    (v2 is covered by Rust/Kotlin unit tests only; the v1-alpha APK speaks v1
    and is rejected by a v2 CLI), a physical USB cable (emulator `adb forward`
    only), transfers larger than 3 MB PC→phone / 2 MB phone→PC end-to-end (the
    200 MiB limit, hash/size mismatch and busy/reject paths are unit-tested),
    a network that blocks multicast or where UDP 5353 cannot be shared (the
    ephemeral-port fallback is code-reviewed; `--endpoint host:port` bypasses
    discovery), an IPv6 LAN link, multiple phones advertising at once (the
    CLI's `--lan` picks the first match), other Android versions/OEMs, and
    Windows release signing/installer for `orbo-link`. See
    [`apps/link/PLAN.md`](apps/link/PLAN.md) for the step log.

---

## Internet register

Every component, its runtime internet use, and why. Anything not listed here
must not touch the network.

| Component | Uses internet at runtime? | Why / hard limit |
| :--- | :--- | :--- |
| Launcher | **No** — no `INTERNET` permission | — |
| Design Kit | **No** | Library; apps decide |
| Files / Gallery / Notes | **No** — no `INTERNET` permission | Local storage only |
| Dialer | **No** | Cellular calls; no VoIP in v1 |
| Messages | **No** for SMS/MMS | RCS excluded from v1 (would need declared internet + endpoints) |
| Store | **Yes** | Fetch signed catalog + APK updates, user-initiated, declared URLs only, verified before install |
| Website | **Yes** | It is hosted publicly (GitHub Pages); site itself: no analytics/cookies/trackers or third-party requests |
| Installer | **Optional** | Only the system `curl`, only when the user passes a URL to `fetch`/`catalog --url`/`sideload` or downloads a catalog/manifest they named; HTTPS enforced (loopback `http://` only for local servers/tests); hash/signature verified before use; local verify/sideload/flash fully offline; no telemetry, no automatic checks |
| OS (GSI) | **No** | Updates via Store/Installer; no GMS bundled |
| PC Link | **No external internet** (`INTERNET` declared for the local socket only) | USB + LAN shipped: `INTERNET` is required by Android for the LAN TCP/NSD socket and is used solely for the direct link to the paired PC on the user's own network - no external endpoints, no relay, no cloud, no analytics |

## Build order (dependency-driven)

| Phase | Ships | Needs |
| :--- | :--- | :--- |
| 0 | Design Kit extraction from Launcher | Launcher tokens (Step B) |
| 1 | Launcher v1 (Steps D–H) | Phase 0 |
| 2 | Core apps: Notes + Files + Gallery + Dialer + Messages (all done) | Phase 0 (+ device for role apps) |
| 3 | Store: catalog format **v2** → generator → client (done; pinned catalog key, expiry/sequence/replay checks, APK signer verification); public catalog hosting pending | Signed releases from phases 1–2 |
| 4 | Website — built locally, published by GitHub Pages Actions from `website/` in this repo (https://jojin1709.github.io/orbo/) | Release artifacts from phase 3 |
| 5 | PC Link: USB + LAN, **protocol v2** commit-reveal pairing + “Pair new PC” gate/rate limit (shipped: `apps/link` + `tools/pc-link`; v1 emulator-verified USB/TCP and LAN on a real Android 13 phone over Wi-Fi, v2 unit-tested; physical USB cable pending) | Phase 0 (phone UI), protocol spec |
| 6 | Installer: `tools/installer` CLI shipped (verify, fetch, catalog v2, devices, sideload, flash with safety gates; pinned release/catalog keys, replay state, generic-manifest `--product` gate, backup/wipe/AVB/fastbootd guidance); verified with 96 tests + real `adb`/`curl` on emulator (earlier build) + fake `fastboot`; **real flashing pending** an unlocked device + a Phase 7 image | Phase 3 artifacts, phase 7 images |
| 7 | OS: PLAN + manifest validation kit (`os/`, tested with `orbo-installer` on the test image); Stage 7a layer scripts + runbook formerly in `orbo-os` (deleted by owner; emulator-verified only, 59/59 checks historically; predate catalog v2); Stage 7b kit has real-build fixes backported (29/29, 0 warnings; launcher now non-privileged with no launcher overrides, `userdebug` labeled developer/testing build, QEMU ADB loopback-only); **first v1-alpha LineageOS 22.2 `system.img` built on Azure and cryptographically verified, not flashed or booted**; Stage 7a device validation blocked on an unlockable spare device (decision #4); a `user` build with release keys, key custody/rotation and hosting pending | Phases 0–3 stable; §7 hardware gate |

## Open decisions (gate each before building that component)

1. ~~Store/Website public channel~~ **Answered (2026-12-28), superseded
   2027-01-01:** originally a separate public `orbo-site` Pages repo; the
   owner deleted it and the site is now published by GitHub Pages Actions
   from this repo at <https://jojin1709.github.io/orbo/> (no separate site
   repo).
   Public hosting of signed release artifacts/catalogs is still pending;
   the Store catalog keypair was generated offline and its public half is
   pinned in Store + installer (key custody/rotation and hosting pending).
2. ~~PC Link notification scope and pairing crypto choice~~ **Answered
   (2026-12-29):** v1 is **files + text/links only** (notification mirroring
   deferred; no notification-listener permission); pairing uses **X25519
   ECDH (ephemeral + static) → HKDF-SHA256 → ChaCha20-Poly1305** with a
   6-digit short authentication code shown on the phone and typed on the
   PC, per-device X25519 identity keys, and pairing records storing only the
   peer's public key, name, and date. Recorded in `apps/link/PLAN.md` and
   `docs/PC_LINK_PROTOCOL.md`. Protocol v2 adds commit-reveal pairing, a
   user-opened “Pair new PC” pairing gate, a 4-connection cap and pairing
   rate limiting; USB + LAN phases shipped (v1 emulator- and real-phone-
   verified; v2 unit-tested only so far).
3. Dialer/Messages role obligations review (default-app responsibilities)
   before those apps are declared default-capable. — **Open**
4. GSI target device(s), variant, and builder machine (≥32 GB RAM, ≥400 GB
   disk, Linux) for phase 7; until then, prebuilt-GSI validation only. Stage
   7a tooling (layer scripts + runbook) is ready in
   `orbo-os` (deleted by owner; emulator-verified only historically) —
   and the Stage 7b kit is in `os/vendor-orbo/`; the v1-alpha image was built
   on a temporary Azure VM and cryptographically verified, but still open:
   the spare unlockable device for flash/boot validation, the GSI variant,
   and a permanent builder. — **Open**
5. ~~Orbo source licence~~ **Answered (2026-12-28):** GPL-3.0 for Orbo source
   code, CC BY 4.0 for website content — both recorded in `LICENSE` /
   `website/LICENSE`.
