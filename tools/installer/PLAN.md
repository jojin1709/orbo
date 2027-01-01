# Orbo Installer (Phase 6) — PLAN

Phase 6 of [`ECOSYSTEM.md`](../../ECOSYSTEM.md) (§6 Installer). A Rust CLI
(`orbo-installer`, crate in `tools/installer`) for the user's PC: verify
artifacts, sideload Store packages over `adb`, download an image or catalog
only when the user asks, and flash an Orbo OS image with `fastboot` behind
plain-language checks at every destructive step. Windows first (same
toolchain and conventions as `tools/pc-link`); the library is portable Rust.
Small steps; each builds, tests, commits and pushes.

**Status (2027-01-01):** v1 implemented — steps 1–6 done (`orbo-installer`
1.0.0, release binary 0.54 MB, **96 tests passing**: 66 library unit tests +
1 bin test + 29 CLI integration tests). Verified with real `adb` and `curl`
on the `orbo-test` emulator (earlier build) and with fake `fastboot`;
**real flashing is NOT verified** (needs an unlocked device + a Phase 7
image). Review-fix hardening (pinned keys, catalog v2 + replay state,
generic-manifest `--product` gate, expanded flash guidance) is on `master`;
see [Step log](#step-log) and [Verified / not verified](#verified--not-verified).

## Scope (v1)

- **Verify** — SHA-256 (streaming) and detached ECDSA P-256 /
  SHA256withECDSA signatures; signed OS-image manifests. The OS release
  public key is pinned by default; `--pubkey` overrides.
- **Catalog** — verify/list a Store catalog **v2** (local files or an
  explicit URL) using the same format as `apps/store` / `tools/catalog`
  (required rising `sequence`, `expires`, per-app `signerSha256`, strict
  package names; URL catalogs reject expired/replayed sequences via a
  persisted per-URL high-water mark). Catalog signature defaults to the
  pinned catalog key; `--pubkey` overrides.
- **Fetch** — explicit download of a file the user names (HTTPS only;
  loopback HTTP for local servers/tests), verify SHA-256 and/or signature
  before the file appears at its destination; never overwrite.
- **Devices** — list `adb` and `fastboot` devices with plain-language state
  and next-step hints.
- **Sideload** — verify a signed Store catalog + the chosen app's SHA-256
  (local `--apk` or downloaded from the catalog's `apkUrl`), then
  `adb -s <serial> install -r <apk>`.
- **Flash** — verify the OS image against a signed `orbo-os-image/v1`
  manifest (or an explicit `--sha256`), require a fastboot device whose
  bootloader is unlocked and whose product matches the manifest's allowlist,
  show exactly what will happen, require typing `FLASH` (unless `--yes`), run
  `fastboot -s <serial> flash system <image>`, optional `--reboot`.

## Decisions recorded (2026-12-29)

1. **Cryptography matches the Store.** SHA-256 lowercase hex; detached
   ECDSA P-256 / SHA256withECDSA signature in ASN.1 DER, stored base64
   (`<file>.sig`, text). The signature covers the **exact raw bytes** of the
   file (catalog or manifest). Public keys are X.509 SubjectPublicKeyInfo DER
   (accepted as a `.der` file, PEM, base64 text, or a base64 string on the
   command line) or a raw 65-byte uncompressed SEC1 point.
   **Updated (2027-01-01):** two separate public keys are embedded in the
   binary and used by default — the **OS release key** (SPKI DER SHA-256
   `aa426cf08eab971275f095eaf8ab4f0c8aa3a2a965bfe72725c6ecad14e1e55e`) for
   `verify --manifest`/`--sig`, `fetch` with a signature and
   `flash --manifest`, and the **Store catalog key** (SPKI DER SHA-256
   `98e427aabfc1130a57c504225eef3e9e7c99d476c2f2e17bb85ad3ff6fad51bb`) for
   `catalog`, downloaded catalogs and `sideload`. The private halves are held
   offline outside the repo; fixtures use a regenerated throwaway test key
   (public half committed, private half at
   `E:\dev\orbo-keys\fixture-test-private.pem`). `--pubkey` still overrides
   for tests/custom keys; the default pinned keys reject the fixtures. The
   Installer never needs or accepts a private key.
2. **Store catalog v2** (`catalog.json` + `catalog.json.sig`; updated
   2027-01-01 from v1): `version` (must be 2), `sequence` (rising integer >= 1),
   `updated`, `expires` (`YYYY-MM-DD` UTC, inclusive; expired rejected),
   `apps[]` with `package` (valid Android package id — 2+ dot-separated
   `[A-Za-z][A-Za-z0-9_]*` segments, <= 255 chars), `name`, `versionName`,
   `apkUrl`, `sha256`, required `signerSha256` (64 lowercase hex), `permissions`,
   `notes`; duplicates rejected. Signed bytes are the raw file bytes, exactly
   like `CatalogSecurity.kt`. URL catalogs (`catalog --url`) persist the last
   accepted sequence per URL and reject `sequence <= last`; local `--catalog`
   only checks structure/expiry.
3. **OS image manifest `orbo-os-image/v1`** (UTF-8 JSON, signed with a
   detached `.sig` the same way):
   ```json
   {
     "format": "orbo-os-image/v1",
     "name": "Orbo OS 0.1 preview (GSI)",
     "version": "0.1",
     "imageName": "orbo-os-0.1-system.img",
     "sha256": "<64 lowercase hex>",
     "size": 123456789,
     "products": [],
     "imageUrl": "https://example.invalid/orbo-os-0.1-system.img",
     "notes": "Raw system partition image; flash in fastboot/fastbootd."
   }
   ```
   `format`, `name`, `version`, `imageName`, `sha256`, `size` are required;
   `products` is an optional fastboot `product` allowlist (empty/absent means
   a generic image, and now **requires an explicit `--product <device product>`**
   at flash time that must match the connected device); `imageUrl` and
   `notes` are optional. Unknown fields are rejected so a future format
   change cannot be silently misread. `tools/catalog/CatalogTool.java sign`
   can sign any file, including manifests.
4. **Downloads are explicit and verified.** The only network access is a
   command the user ran with a URL (`fetch <url>`, `catalog --url <url>`,
   `sideload --catalog-url <url>`) or an `apkUrl`/`imageUrl` from a catalog
   or manifest the user chose. Transport is the system `curl` executable
   (`--curl` / `ORBO_CURL`, default `curl` on PATH; standard on Windows 10+)
   with TLS enforced: `--proto =https --proto-redir =https`; plain `http://`
   is accepted only for loopback hosts (`127.0.0.1`, `localhost`, `[::1]`)
   for local catalogs/tests. Streams to a temp file next to the destination,
   verifies size/hash/signature, then renames; never overwrites an existing
   destination; deletes the temp file on any failure. Caps: catalog and
   manifest 1 MiB, signature 4 KiB, APK 100 MB (same as Store), image
   8 GiB. No telemetry, update checks, or background access. The only state
   file is the catalog replay high-water map `catalog-sequence.json` under
   `ORBO_INSTALLER_STATE_DIR` (else `%LOCALAPPDATA%\orbo-installer`,
   `$XDG_STATE_HOME/orbo-installer`, `~/.local/state/orbo-installer`), written
   only for accepted URL catalogs.
5. **Tools.** `adb`/`fastboot` resolve from `--adb`/`--fastboot`, then
   `ORBO_ADB`/`ORBO_FASTBOOT`, then `ANDROID_HOME`/`ANDROID_SDK_ROOT`
   `platform-tools/`, then PATH. `curl` resolves from `--curl`, `ORBO_CURL`,
   then PATH. A missing tool is a clear error naming the flag; nothing is
   installed or downloaded automatically.
6. **Device selection is never ambiguous.** If `--serial` is given it must
   appear in the device list; otherwise exactly one usable device must be
   present (zero → hints to connect / enable USB debugging; several → list
   them and ask for `--serial`). `unauthorized` / `offline` states are
   reported with the action needed and never selected.
7. **Sideload safety.** The catalog signature and the selected APK's SHA-256
   are always verified before `adb install -r`; a local `--apk` is only
   accepted if its hash matches the catalog entry. A downloaded APK is
   deleted if verification fails. adb's own output/exit status is shown; a
   failed install is reported as failed.
8. **Flash safety (every check is a hard stop unless noted).** Image
   SHA-256/size must match the signed manifest (or explicit `--sha256`);
   exactly one fastboot device; `fastboot getvar product` must be readable
   and match the manifest's `products` allowlist or `--product` — a generic
   manifest (`products: []`) is refused unless `--product` is given, and
   `--product` with any manifest must match the device; `fastboot getvar
   unlocked` must be `yes`; the device must already be in fastboot/fastbootd
   (the Installer never runs `fastboot flashing unlock` / `oem unlock` and
   never attempts to bypass a locked bootloader); the user sees image
   name/hash, device product/serial, slot/userspace state, backup and
   stock-firmware guidance, the possible need for a data wipe
   (`fastboot -w`, which the installer does not run), the AVB/`vbmeta`
   caveat, a developer/testing-build + no-hardware-validation warning, and
   must type `FLASH` unless `--yes`. If `is-userspace` is `no` (still in
   the bootloader), a notice explains that dynamic-partition devices may need
   `adb reboot fastboot` (fastbootd) first. Only `flash system` is performed;
   `--reboot` runs `fastboot reboot` after a successful flash. Any failed
   check or non-zero fastboot exit is an error, never a success message.
9. **Minimal runtime state.** The Installer keeps no config, cache, or
   history; it writes only files the user asked for (downloaded files), its
   temp download files (removed on failure), and — for `catalog --url` only —
   the per-URL accepted-sequence map `catalog-sequence.json` used to reject
   catalog replays.

## Internet: optional, declared

Per ECOSYSTEM §6 and the Internet register: the Installer uses the network
only to download an image/catalog the user explicitly asked for. Verifying
and flashing local files is fully offline. It never phones home, never
auto-updates, never checks for anything on its own, and sends no identifiers.
Every download is hash- and/or signature-verified before use.

## Commands

```
orbo-installer verify   --file <path> [--sha256 <hex>] [--size <bytes>]
                        [--sig <path> [--pubkey <key>]]
orbo-installer verify   --manifest <orbo-os.json> --sig <file.sig> [--pubkey <key>]
                        [--image <path>]
orbo-installer catalog  --catalog <catalog.json> --sig <catalog.json.sig> [--pubkey <key>]
orbo-installer catalog  --url <https://…/catalog.json> [--sig-url <url>] [--pubkey <key>]
                        [--package <pkg>]
orbo-installer fetch    <url> --out <file> [--sha256 <hex>] [--size <bytes>]
                        [--sig-url <url> | --sig <file>] [--pubkey <key>]
                        [--max-bytes <n>] [--curl <path>]
orbo-installer devices  [--adb <path>] [--fastboot <path>]
orbo-installer sideload --catalog <catalog.json> --sig <file.sig> [--pubkey <key>]
                        --package <pkg> [--apk <file>] [--serial <serial>]
                        [--adb <path>] [--curl <path>]
orbo-installer sideload --catalog-url <https://…/catalog.json> [--sig-url <url>]
                        [--pubkey <key>] --package <pkg> [--apk <file>]
                        [--serial <serial>] [--adb <path>] [--curl <path>]
orbo-installer flash    --image <path> --manifest <orbo-os.json> --sig <file.sig>
                        [--pubkey <key>] [--product <device product>]
                        [--serial <serial>] [--fastboot <path>]
                        [--yes] [--reboot]
orbo-installer flash    --image <path> --sha256 <hex> [--size <bytes>]
                        [--product <expected>] [--serial <serial>]
                        [--fastboot <path>] [--yes] [--reboot]
```

`--pubkey` is optional: without it the pinned release key (manifest/verify/
fetch/flash) or pinned catalog key (catalog/sideload) is used. It accepts a
path to a DER/PEM/base64 text public key, or the base64 string itself, and
overrides the pinned default for tests/custom keys. `--sig`/`--sig-url` are
UTF-8 base64 text. `verify --file --sig` checks a detached signature directly
over any file. `verify --manifest` checks the manifest signature and prints
its fields. `catalog` lists the entries by default (with sequence/expires);
`--package` shows one. With `--url`, the signature comes from `--sig-url` or
defaults to `<url>.sig`, and the accepted sequence is stored per URL. `--curl`
defaults to `ORBO_CURL` or `curl` on PATH.

Implementation notes (2027-01-01):

- A catalog v2 entry carries `sha256` and required `signerSha256` but still no
  file size, so `sideload` checks the APK's SHA-256 only (and caps any
  download at 100 MB).
- Downloaded APKs are saved to a temp file whose name ends in `.apk`
  (`orbo-installer-<pid>-<nanos>-<n>.apk`), because real `adb install`
  rejects other extensions; it is deleted when `sideload` returns. Other
  temp downloads are hidden `.part` files. Both are removed on failure.
- `adb devices` (tab-separated) is authoritative for serial + state because
  a wireless-debugging serial can contain spaces; `adb devices -l` is only
  used to add model/product names. `fastboot getvar` values are read from
  combined stdout/stderr (`name: value`); `product` and `unlocked` are
  required, `is-userspace` and `current-slot` are best-effort.
- `flash` accepts success only when fastboot exits 0, prints a
  `Writing … system … OKAY` line, and prints no `FAILED`.
- `--product` is allowed with any manifest (sha256 or signed manifest) and
  must match the connected device's product. A generic manifest
  (`products: []`) requires an explicit `--product`; a manifest with a
  `products` list requires the device to match that list (or the explicit
  `--product`, which must also match the device). `--size` with a manifest
  is rejected because the manifest already carries the size.
- `catalog --url` replay state lives in `catalog-sequence.json` under
  `ORBO_INSTALLER_STATE_DIR` (else platform state dirs above); it is updated
  only after signature + v2 structure + expiry + sequence checks pass. Tests
  set the env var to an isolated temp directory.
- `devices` tolerates one missing/unrunnable tool (prints the reason and
  still lists the other); it exits 1 only when neither tool can run.
  `sideload`/`flash` failures exit 1; usage errors exit 2.

Typical OS flow (the release/catalog public keys are pinned; replace
`<device product>` with the value from `fastboot getvar product`; back up
your data and save the stock firmware first):

```
orbo-installer fetch https://host/orbo-os.json --out orbo-os.json \
    --sig-url https://host/orbo-os.json.sig
orbo-installer fetch https://host/orbo-os-0.1-system.img --out orbo-os-0.1-system.img \
    --sha256 <hash from manifest>
orbo-installer verify --manifest orbo-os.json --sig orbo-os.json.sig \
    --image orbo-os-0.1-system.img
orbo-installer flash --image orbo-os-0.1-system.img --manifest orbo-os.json \
    --sig orbo-os.json.sig --product <device product>
```

## Test strategy

- Rust unit tests for SHA-256/hex, SPKI/base64/PEM key parsing, ECDSA
  verification (valid, tampered bytes, wrong key, malformed signature),
  manifest/catalog strict parsing, URL rules, size caps, tool output parsing
  (adb/fastboot/getvar), device selection, flash safety gates, sideload
  planning.
- Cross-language fixtures: generated with `tools/catalog/CatalogTool.java`
  (same code path as Store) using a regenerated throwaway test key whose
  **public** half and signed fixtures are committed under `tests/fixtures/`;
  the private half stays outside the repo at
  `E:\dev\orbo-keys\fixture-test-private.pem`. Tests that omit `--pubkey`
  assert the pinned default keys reject these fixtures.
- Command layer runs through a `Runner` trait so library tests never spawn
  processes; CLI integration tests use fake `adb`/`fastboot`/`curl` `.cmd`
  scripts on Windows (recording args, emitting realistic output) plus the
  real `curl.exe` against a local loopback HTTP server for `fetch`.
- Real-device checks that are safe now: `orbo-installer devices` against the
  running `orbo-test` emulator; a real `sideload` of a local APK to the
  emulator through a signed test catalog (non-destructive `adb install -r`).
- **Never claimed without running:** actual flashing/flashing a GSI on any
  device, bootloader unlock, fastbootd dynamic partitions, real-device flows
  with the pinned keys. Those need an unlocked device and a Phase 7 image
  (ECOSYSTEM open decision #4).

## Out of scope v1

GUI; bootloader unlocking; owning/bundling `adb`/`fastboot`/`curl`; building
OS images (Phase 7); key custody/rotation or revocation lists (public keys are
pinned; private keys stay offline); flashing super partitions, A/B slot
switching, `fastboot update` zip packages; backup or restore of user data;
Linux/macOS packaging (source builds, Windows is the verified target);
automatic catalog subscriptions or update checks.

## Build steps (commit + push after each)

1. ✅ This PLAN (`7929118`).
2. ✅ Crate scaffold + verification core (`verify` for files and manifests):
   SHA-256, ECDSA P-256, key parsing, OS manifest format, fixtures/tests
   (`7f41107`).
3. ✅ Process runner + downloader (curl, URL rules, caps, temp+rename) +
   catalog parsing/verification + `fetch` / `catalog` commands + tests
   (mock runner, real curl loopback) (`ee3f582`).
4. ✅ `devices` + `sideload` (adb parsing/selection, catalog entry lookup, APK
   hash check, install) + tests and safe emulator sideload checks
   (`ae37b95`).
5. ✅ `flash` (fastboot parsing/getvar, product/unlock/confirmation gates,
   fake-fastboot CLI E2E) + tests (`c94ba4b`).
6. ✅ Docs/status: ECOSYSTEM §6/§7, README, Internet register note if wording
   changes, website roadmap + verification/republish, PLAN status
   (`e5dbb07`; site `6728e3c`).
7. Final checks and honest untested list.

## Step log

- **Step 1 (`7929118`)** — PLAN: scope, `orbo-os-image/v1` manifest,
  download rules, flash safety gates, test strategy.
- **Step 2 (`7f41107`)** — `src/{verify,manifest,urlcheck}.rs`, `verify`
  command, fixtures signed with `tools/catalog/CatalogTool.java` using a
  throwaway key (`test-public.{der,b64,pem,sec1}`, `os-manifest.json[.sig]`,
  `catalog.json[.sig]`, `dummy-system.img`, `org.orbo.demo-1.0.apk`; the
  private half stayed in `E:\dev\temp\installer-test-keys\`, never in git).
  19 tests at that point.
- **Step 3 (`ee3f582`)** — `src/{runner,catalog,fetch}.rs`, `fetch` and
  `catalog` commands; real `curl.exe` against an in-test loopback HTTP server
  (one test-server hang was fixed by ending header reads on the blank line).
  44 tests.
- **Step 4 (`ae37b95`)** — `src/{devices,sideload}.rs`, `devices` and
  `sideload` commands, `download_verified_to_temp`. Real checks on
  `emulator-5554`: `devices` with real adb/fastboot (phone over wireless
  debugging + emulator listed); `sideload` of `link-debug.apk` with real
  `adb install -r` through a throwaway signed catalog, first from a local
  `--apk` (`lastUpdateTime` → 22:47:25) and then via `--catalog-url` on a
  loopback server with real `curl` and a verified 15.7 MB download
  (`lastUpdateTime` → 22:49:02, no temp files left). The download-path run
  caught a real bug: adb rejects a temp file not ending in `.apk`, fixed by
  naming APK temp files `orbo-installer-…apk` and asserting it in tests.
  69 tests.
- **Step 5 (`c94ba4b`)** — `src/flash.rs`, `flash` command,
  `os-manifest-generic.json[.sig]` fixture (no product restriction). Unit
  tests + fake `fastboot.cmd` CLI tests. 93 tests. Release build:
  `orbo-installer.exe` 0.54 MB (`opt-level = "s"`, LTO, stripped).
- **Review-fix hardening (2027-01-01, uncommitted in the worktree until the
  hardening commit)** — `trust.rs` adds the pinned OS release key (default
  for manifest/verify/download signature/flash) and pinned Store catalog key
  (catalog/sideload); catalog parser upgraded to v2 with `sequence`,
  `expires`, `signerSha256`, package-name validation and per-URL replay state
  (`catalog-sequence.json` under the state dir, `ORBO_INSTALLER_STATE_DIR`
  override); generic manifests (`products: []`) now require an explicit
  matching `--product`, and `--product` is allowed with any manifest if it
  matches; flash plan text/help adds backup/stock-firmware guidance, data
  wipe (`fastboot -w`, not run), AVB/`vbmeta` caveat, fastbootd note and
  developer/testing-build warning; fixtures re-signed with a regenerated
  throwaway key. Tests updated to 96 passing.
- **Step 6 (`e5dbb07`, site `6728e3c`)** — docs/website update: ECOSYSTEM
  (§6 status, summary + build-order rows, Internet register, phase table),
  README (Installer section, roadmap row, not-tested-yet list, layout),
  website (`index.html` roadmap lede/shipped card/Next card now OS-only,
  `roadmap.html` meta/lede/phase 6 row/not-tested bullets, `apps.html`
  keep-reading card, `privacy.html` Installer internet-register row +
  new “The Installer” section), `website/PLAN.md` item 9.
  Verification: `site-static-check.mjs` PASS (5 pages, 0 problems, no
  external refs); 14-job headless-Edge matrix (privacy/index/roadmap/apps
  at 1440/390/320, light/dark, JS off, contrast) PASS — no overflow, no
  external requests, font loaded, no broken images, no small controls, no
  overlaps, no console errors, min contrast 6.57:1; visual check of the new
  privacy section. `site-http-live.mjs` PASS: all 29 published files +
  404 behaviour byte-matched live at
  <https://jojin1709.github.io/orbo-site/> (attempt 2, after Pages deploy).

## Verified / not verified

**Verified (2027-01-01):**

- `cargo test --offline` in `tools/installer`: **96 passed, 0 failed** — 66
  library unit tests, 1 bin test, 7 `cli_fetch_catalog`, 5 `cli_verify`,
  7 `cli_devices_sideload`, 10 `cli_flash` (all CLI mock-tool tests are
  `#[cfg(windows)]` `.cmd` scripts). Includes catalog v2 parsing/expiry/
  replay state, pinned key defaults rejecting the fixture key, generic
  manifest requiring `--product`, and flash-plan guidance assertions.
- `orbo-installer verify --manifest E:\dev\orbo-releases\v1-alpha\orbo-os.json
  --sig ...sig` passes with the pinned release key default (no `--pubkey`).
- Earlier real-tool checks (2026-12-29, before the v2/pinned-key changes):
  `orbo-installer devices` with real `adb`/`fastboot`
  (`E:\dev\android-sdk\platform-tools`) listed
  `adb-R9ZT601N1ST-Fn8cmg (2)._adb-tls-connect._tcp (SM A032F)` and
  `emulator-5554 (Android SDK built for x86 64)`, no fastboot devices + hint;
  real `sideload` on `emulator-5554` local APK and downloaded APK paths both
  `Success`; release binary
  `E:\dev\temp\installer-target\release\orbo-installer.exe` (0.54 MB) ran
  `--version` and `verify --manifest --image` on fixtures.

**Not verified (do not claim):**

- Flashing any image on any device; real `fastboot flash`; fastbootd /
  dynamic partitions; A/B slots; real `fastboot getvar` output on physical
  hardware (parse tests use documented output + fake tool); any real-device
  flow with the new pinned-key/v2 binary.
- Bootloader unlock (out of scope; never attempted) and any device with a
  locked bootloader.
- Key custody/rotation/revocation or a real production signing ceremony
  (pinned public keys are tested against fixtures; fixture private key is a
  throwaway outside the repo; `--pubkey` overrides).
- Real HTTPS download from a public host (only loopback HTTP + real curl was
  run; HTTPS enforcement is asserted on the curl argument list).
- Non-Windows build/run (source is portable Rust; only Windows was built).
- The phone's real `adb install` (phone was only listed, never modified).
