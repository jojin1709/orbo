# Orbo Link (PC Link) — PLAN

Phase 5 of [`ECOSYSTEM.md`](../../ECOSYSTEM.md) (§8 PC Link). Phone side:
`apps/link` (Gradle `:link`, package `org.orbo.link`, label **Orbo Link**),
built on `:design-kit`. Desktop side: `tools/pc-link` (Rust crate /
binary `orbo-link`, the same toolchain as the future Installer). Shared
protocol: [`docs/PC_LINK_PROTOCOL.md`](../../docs/PC_LINK_PROTOCOL.md).
Small steps; each builds, tests, commits and pushes.

**Status (2026-12-29): Steps 1-8 done — USB + LAN phases shipped and emulator-verified; real-phone and physical-LAN verification pending.**

- Rust `cargo test`: 48 tests green (28 lib incl. 8 mDNS query/parser
  tests, 5 handshake, 13 ops, 2 cross-language protocol vectors). Kotlin JVM
  tests: 30 green (7 crypto, 6 vectors, 12 phone handshake/session flow
  tests, 5 LAN label/status tests).
- `:link:assembleDebug` builds `link-debug.apk`. Merged manifest and
  `aapt2 dump permissions`: only `android.permission.INTERNET` (inline
  justification “LAN/USB peer link only; no external endpoints, no relay,
  no analytics”) plus AndroidX's own non-exported receiver permission.
  `allowBackup="false"`; only the launcher Activity exported + non-exported
  FileProvider.
- **Step 8 (LAN phase) built:**
  - Phone: TCP listener on port 47821 (ephemeral fallback) alongside the
    USB abstract socket; `LanAdvertiser` registers Android NSD
    `_orbolink._tcp.` with TXT `v=1` and `id=<device_id>` while the
    listener is up and unregisters when it stops (failure only logged; TCP
    and USB keep working). UI shows `LAN: <ip>:<port>` under the PC Link
    status; footer explains the single `INTERNET` declaration. `LinkServer`
    now hands both transports to `LinkEngine` as a common `LinkConnection`.
  - Desktop: new dependency-free `lan` module (mDNS PTR query for
    `_orbolink._tcp.local` from an ephemeral UDP port to
    `224.0.0.251:5353`, parser for PTR/SRV/TXT/A/AAAA incl. compression
    pointers, IPv4-first address choice, malformed-packet safety),
    `orbo-link discover [--timeout S]`, `--lan` on all connecting commands,
    updated help. `--endpoint host:port` unchanged.
  - Bug found and fixed while testing long labels: `truncateCodePoints`
    reused a single Java stream after `count()`, so `sanitizeName` threw on
    any device name longer than 64 code points; now uses one `toArray()`
    pass, covered by `LanLabelTest`.
- **Emulator `orbo-test` (API 36) end-to-end, USB phase** (`adb forward`
  to `localabstract:orbo_link_v1`): pairing wrong-code reject (PC exit 1,
  nothing stored), pairing + Approve (phone stores only after `pair_finish`),
  `status`, `push` text and link into the inbox, `send` 30 B and 150 KB
  PC→phone (SHA-256 matched, inbox private files), phone→PC 140 KB through
  the real system file picker (`receive`, SHA-256 matched), duplicate names
  become `name (1)`/`name (2)`, received file opens via FileProvider, phone
  Forget + PC `unpair` + re-pair, unpaired-PC refusal from both sides, PC
  Link switch off/on restarts the listener, light/dark screenshots, clean
  logcat (no crashes, no `OrboLink` warnings).
- **Emulator end-to-end, LAN TCP path** (`adb forward tcp:47821
  tcp:47821` + `--endpoint 127.0.0.1:47821`): fresh state pairing
  wrong-code reject (exit 1, nothing stored) then correct code + Approve
  (`Paired with ...`, phone stores PC, PC stores phone); `status` (`Orbo Link
  1.0 on android`); `push` text into the inbox; `send` 30 B and 150 KB files
  (inbox copy `from-pc (3).txt` hash matched, big file saved as
  `from-pc-big (1).bin`); phone→PC 140 KB through the real system file
  picker (`receive`, SHA-256 matched); UI showed `LAN: 10.0.2.15:47821`;
  logcat `LAN service registered as Orbo Link Android SDK built for
  x86_64` / `LAN service unregistered` on switch off, Home, and
  re-registered on switch on / relaunch; connection refused while off or
  screen hidden; USB `status` still worked before and after. Clean logcat,
  no crashes or warnings. Screenshot: `E:\dev\temp\link-e2e\lan-top.png`.
- **Not verified yet:**
  - Any real phone, physical USB cable, or real phone ↔ PC pairing (only
    emulator `adb forward`).
  - **Real LAN discovery / mDNS between two devices on a physical Wi-Fi
    network.** Android NSD registered and unregistered on the emulator's
    virtual network, and the host CLI's mDNS query/parser is unit-tested
    (`discover --timeout 1` ran and returned “No Orbo Link phones found”),
    but the emulator's 10.0.2.x network is not reachable/browsable from the
    host, so `orbo-link discover`/`--lan` finding a real phone and then
    pairing/syncing over real LAN is untested. Multicast-blocked networks
    and NSD registration failure fallback are only code-reviewed.
  - Transfers larger than 150 KB end-to-end (200 MiB limit, hash/size
    mismatch, busy/reject are unit-tested); a release build; a physical
    IPv6 LAN link; multiple phones advertising at once (CLI `--lan` picks
    the first discovered).
  - Website update + `orbo-site` republish: done (2026-12-29) — Orbo Link
    added as the eighth app with icon and emulator screenshot, two declared
    `INTERNET` apps explained on index/privacy/apps, PC Link rules section,
    roadmap phase 5 Shipped + decision #2 answered, stale "site pending
    publication" text removed; static audit + 22-job headless-Edge matrix
    passed; `orbo-site` `main` pushed (`b87b41c`) and all 29 published files
    + 404 verified live. Details in `website/PLAN.md`.

## Decisions recorded (ECOSYSTEM open decision #2, 2026-12-29)

- **Notification scope:** v1 is **files + text/links only**. Notification
  mirroring is deferred; no notification-listener permission is requested.
- **Pairing crypto:** X25519 ECDH (ephemeral + static, RFC 7748) → HKDF-SHA256
  (RFC 5869) → ChaCha20-Poly1305 (RFC 8439). Pairing shows a 6-digit short
  authentication code on the phone; the PC displays the same code and asks
  the user to type it before the phone approval is accepted. Each side keeps
  a locally generated X25519 identity key; a pairing record stores only the
  peer's identity public key, name, and date. Nothing leaves the phone/PC
  except the direct link itself.

## Access model (hard rules)

- **Declared permission (LAN phase, 5b): only `INTERNET`.** Android gates
  every TCP socket and NSD behind it; the app declares
  `<uses-permission android:name="android.permission.INTERNET" />` with the
  inline justification “LAN/USB peer link only; no external endpoints, no
  relay, no analytics” and nothing else (merged-manifest check whitelists
  only that declaration plus AndroidX's auto non-exported-receiver
  permission). No storage, contacts, SMS, location or notification access.
  ECOSYSTEM's Internet register, README, and the website's privacy/roadmap
  pages were updated and `orbo-site` republished. No external endpoints, no
  relay, no cloud.
- **USB (5a):** an Android `LocalServerSocket` in the abstract namespace
  (`orbo_link_v1`), reached from the desktop CLI through the user's own
  `adb`: `adb forward tcp:127.0.0.1:<port> localabstract:orbo_link_v1`.
  (By itself USB needs no permission at all.)
- **LAN (5b):** a TCP listener on port 47821 (ephemeral fallback; IPv4 +
  IPv6) + Android NSD (`_orbolink._tcp.`, TXT `v=1`, `id=<device_id>`,
  instance `Orbo Link <phone name>` capped at 63 UTF-8 bytes). Desktop
  finds it with `discover` / `--lan` (mDNS PTR query to
  `224.0.0.251:5353` from an ephemeral port, unicast answers) or dials
  `--endpoint host:port`. Inbound connections must still pass the
  handshake; everything after it is end-to-end encrypted.
- **Lifecycle (both):** listeners, NSD registration and sessions exist only
  while the Orbo Link screen is open (or the system file picker is covering
  it during "Send a file to PC") and the PC Link switch is on; there is no
  background service, no boot receiver, no scanning.
- No analytics, ads, accounts, GMS, telemetry, auto-update or background
  scanning. Files are only transferred when the user asks on one side; they
  stay in app-private storage (phone) or the chosen output folder (PC).
- `android:allowBackup="false"`; only the launcher Activity is exported;
  the FileProvider used to open/share received files is not exported.
- Limits: text ≤ 64 KiB UTF-8; file ≤ 200 MiB; frame ≤ 128 KiB (64 KiB
  chunks); handshake frame ≤ 8 KiB; pairing approval times out after 120 s.

## Protocol summary (full spec in `docs/PC_LINK_PROTOCOL.md`)

- Framing: 4-byte big-endian length + payload. Handshake frames are JSON;
  after the handshake every frame is ChaCha20-Poly1305 ciphertext
  (AAD = `orbo-link/v1`, separate keys per direction, 12-byte nonce =
  4 zero bytes + 8-byte per-direction counter). Plaintext frame starts with
  a 1-byte kind: `0x01` JSON control message, `0x02` file chunk.
- Identity: per-device X25519 keypair; device id = first 8 bytes of
  SHA-256(`orbo-link/v1 device` ‖ public key), hex.
- Pairing: `hello` (PC identity, ephemeral key, nonce, name) →
  `pair_challenge` (phone identity, ephemeral key, nonce, name) → both derive
  the 6-digit code from the transcript hash and a pairing key from
  HKDF(ephemeral ‖ static shared secrets, salt = transcript). The user types
  the phone's code on the PC; the PC sends `pair_proof`
  (HMAC(pair_key, `pc-confirm`)); the phone verifies and, after the user
  taps Approve, sends `pair_confirm` (HMAC(pair_key, `phone-approve`)); the
  PC stores the phone and replies `pair_finish`; the phone stores the PC.
  Wrong code, rejection, or a mismatched transcript ends the connection.
- Session (already paired): both send `hello`; both derive session keys
  from HKDF(ephemeral ‖ static shared secrets, salt = transcript). First
  encrypted frame each way must be `{"t":"ready","v":1}`.
- Messages: `ping`/`pong`, `info`/`info_ok`, `text`/`text_ok` (PC → phone
  inbox), `file_offer` → `file_accept`/`file_reject` → binary chunks →
  `file_end` → `file_done`/`file_error` (receiver verifies size and SHA-256
  when supplied, writes to a temp file, renames only on success), `bye`,
  `error`. At most one outgoing and one incoming transfer at a time.

## Features (v1)

Phone (`apps/link`):
- **PC Link switch** (off by default, remembered in app-private prefs).
  On → USB + LAN listeners and NSD registration running, status “On —
  waiting for your PC” and `LAN: <ip>:<port>` while the LAN socket is up.
- **Pairing card:** PC name, 6-digit code, Approve / Reject. Paired PCs
  list with Forget.
- **Connected state:** PC name; “Send a file to PC” (SAF `OpenDocument`
  picker; name/size read, SHA-256 computed by streaming, offered, read
  again when the PC accepts, no copy kept); incoming files
  from the paired PC are accepted into the private inbox (sanitised name,
  never overwritten, max 200 MiB); incoming text/links are kept in the
  inbox.
- **Inbox:** received texts/links (copy, open link, delete) and files
  (open via FileProvider, share, delete), stored only on the phone.
- **Design:** Design Kit (`OrboTheme`, Manrope, off-white/black/coral,
  8dp corners, `OrboCircleBackground`), original adaptive icon (coral
  chain-link mark on off-white), 48dp+ targets, light and dark.

Desktop (`tools/pc-link`, Rust):
- Commands: `pair`, `peers`, `unpair`, `status`, `push`, `send`, `receive`,
  `discover`. USB transport via `adb forward` (`--adb`, `--serial`, or
  `ORBO_ADB` / `ANDROID_HOME`); LAN via mDNS discovery (`--lan`; `discover
  [--timeout S]` lists phones found on the local network) or
  `--endpoint host:port` for a direct connection (tests, or a typed
  address). State dir (identity + peers) defaults to the user's app-data
  folder; `--state-dir` / `ORBO_LINK_STATE` overrides.
- `receive` writes into `--out DIR` (default: current directory) with a
  sanitised name and no overwrite (adds `-1`, `-2`, …), prints the verified
  SHA-256, exits non-zero on failure. No config files are created outside
  the chosen state dir / output dir.

## Out of scope v1

Notification mirroring, clipboard sync, SMS/contacts access, cloud relay,
always-on background service, auto-saving files to public storage, tray GUI
(Installer phase or later), macOS/Linux GUI.

## Build steps (commit + push after each)

1. This PLAN (decisions #2 recorded).
2. Protocol spec + Rust crate core: framing, X25519/HKDF/ChaCha20-Poly1305
   primitives, handshake/pairing state machine, RFC test vectors, unit
   tests; build + test; commit.
3. Rust CLI: adb/direct transport, state store, all commands, protocol
   tests with an in-process phone simulator (pair, wrong code, rejection,
   session, text, files both ways, hash mismatch, unpaired rejection);
   build + test; commit.
4. Android `:link` module scaffold: Gradle wiring, manifest (no
   permissions), resources/icon/theme/strings, Kotlin crypto + framing with
   JVM tests matching the Rust test vectors, Design Kit UI shell; assemble +
   manifest permission check; commit.
5. Android link engine + UI: identity/pairings store, `LocalServerSocket`
   server, pairing approve/reject, inbox, SAF file send, file/text receive;
   JVM tests; assemble; install on `orbo-test`; logcat + screenshot checks;
   commit.
6. End-to-end on the emulator with the desktop CLI over `adb forward`:
   pair, wrong-code reject, status, push, send PC→phone, send phone→PC,
   SHA-256 verification, light/dark screenshots, clean logcat; commit.
7. Docs/status (README, ECOSYSTEM decision #2 + layout + roadmap status),
   final checks; commit + push.
8. LAN phase (5b): TCP listener + NSD advertise, `INTERNET` declaration
   with justification, desktop LAN discovery/pair, register + README/website
   updates, TCP-path test via `adb forward tcp:` (mDNS and real-phone LAN
   stated as not verified here); commit + push.

## Test data

Dummy text/links and generated dummy files in `E:\dev\temp` only; emulator
`orbo-test` only; no personal data, no real-phone checks without asking.
