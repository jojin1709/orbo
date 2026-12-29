# Orbo Installer (Phase 6) — PLAN

Phase 6 of [`ECOSYSTEM.md`](../../ECOSYSTEM.md) (§6 Installer). A Rust CLI
(`orbo-installer`, crate in `tools/installer`) for the user's PC: verify
artifacts, sideload Store packages over `adb`, download an image or catalog
only when the user asks, and flash an Orbo OS image with `fastboot` behind
plain-language checks at every destructive step. Windows first (same
toolchain and conventions as `tools/pc-link`); the library is portable Rust.
Small steps; each builds, tests, commits and pushes.

**Status (2026-12-29):** v1 implemented — steps 1–5 done (`orbo-installer`
1.0.0, release binary 0.54 MB, 93 tests passing: 63 library unit tests + 30
CLI integration tests). Verified with real `adb` and `curl` on the
`orbo-test` emulator and with fake `fastboot`; **real flashing is NOT
verified** (needs an unlocked device + a Phase 7 image). Step 6 docs and
website in progress; see [Step log](#step-log) and
[Verified / not verified](#verified--not-verified).

## Scope (v1)

- **Verify** — SHA-256 (streaming) and detached ECDSA P-256 /
  SHA256withECDSA signatures; signed OS-image manifests.
- **Catalog** — verify/list a Store catalog (local files or an explicit URL)
  using the same v1 catalog format as `apps/store` / `tools/catalog`.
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
   command line) or a raw 65-byte uncompressed SEC1 point. There is no
   production key yet (Store's is the ephemeral test key), so v1 takes
   `--pubkey` explicitly; a release build will pin the production public key.
   The Installer never needs or accepts a private key.
2. **Store catalog v1 is reused verbatim** (`catalog.json` +
   `catalog.json.sig`): `version`, `updated`, `apps[]` with `package`,
   `name`, `versionName`, `apkUrl`, `sha256`, `permissions`, `notes`; strict
   validation (version 1, non-empty package, URL scheme rules, valid
   sha256). Signed bytes are the raw file bytes, exactly like
   `CatalogSecurity.kt`.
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
   any product — valid for a generic GSI, and printed loudly); `imageUrl` and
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
   8 GiB. No telemetry, update checks, or background access; no state files
   are written outside the files the user asks to create/download.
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
   and, if the manifest lists `products`, match; `fastboot getvar unlocked`
   must be `yes`; the device must already be in fastboot/fastbootd (the
   Installer never runs `fastboot flashing unlock` / `oem unlock` and never
   attempts to bypass a locked bootloader); the user sees image name/hash,
   device product/serial, slot/userspace state and what will be overwritten
   and must type `FLASH` unless `--yes`. If `is-userspace` is `no` (still in
   the bootloader), a notice explains that dynamic-partition devices may need
   `adb reboot fastboot` (fastbootd) first. Only `flash system` is performed;
   `--reboot` runs `fastboot reboot` after a successful flash. Any failed
   check or non-zero fastboot exit is an error, never a success message.
9. **No runtime state.** The Installer keeps no config, cache, or history;
   it writes only files the user asked for (downloaded files, output dirs
   none else) and its temp download files, which are removed on failure.

## Internet: optional, declared

Per ECOSYSTEM §6 and the Internet register: the Installer uses the network
only to download an image/catalog the user explicitly asked for. Verifying
and flashing local files is fully offline. It never phones home, never
auto-updates, never checks for anything on its own, and sends no identifiers.
Every download is hash- and/or signature-verified before use.

## Commands

```
orbo-installer verify   --file <path> [--sha256 <hex>] [--size <bytes>]
                        [--sig <path> --pubkey <key>]
orbo-installer verify   --manifest <orbo-os.json> --sig <file.sig> --pubkey <key>
                        [--image <path>]
orbo-installer catalog  --catalog <catalog.json> --sig <catalog.json.sig> --pubkey <key>
orbo-installer catalog  --url <https://…/catalog.json> [--sig-url <url>] --pubkey <key>
                        [--package <pkg>]
orbo-installer fetch    <url> --out <file> [--sha256 <hex>] [--size <bytes>]
                        [--sig-url <url> | --sig <file>] [--pubkey <key>]
                        [--max-bytes <n>] [--curl <path>]
orbo-installer devices  [--adb <path>] [--fastboot <path>]
orbo-installer sideload --catalog <catalog.json> --sig <file.sig> --pubkey <key>
                        --package <pkg> [--apk <file>] [--serial <serial>]
                        [--adb <path>] [--curl <path>]
orbo-installer sideload --catalog-url <https://…/catalog.json> [--sig-url <url>]
                        --pubkey <key> --package <pkg> [--apk <file>]
                        [--serial <serial>] [--adb <path>] [--curl <path>]
orbo-installer flash    --image <path> --manifest <orbo-os.json> --sig <file.sig>
                        --pubkey <key> [--serial <serial>] [--fastboot <path>]
                        [--yes] [--reboot]
orbo-installer flash    --image <path> --sha256 <hex> [--size <bytes>]
                        [--product <expected>] [--serial <serial>]
                        [--fastboot <path>] [--yes] [--reboot]
```

`--pubkey` accepts a path to a DER/PEM/base64 text public key, or the base64
string itself. `--sig`/`--sig-url` are UTF-8 base64 text. `verify --file
--sig --pubkey` checks a detached signature directly over any file.
`verify --manifest` checks the manifest signature and prints its fields.
`catalog` lists the entries by default; `--package` shows one. With `--url`,
the signature comes from `--sig-url` or defaults to `<url>.sig`. `--curl`
defaults to `ORBO_CURL` or `curl` on PATH.

Implementation notes (2026-12-29):

- A catalog v1 entry carries `sha256` but no file size, so `sideload` checks
  the APK's SHA-256 only (and caps any download at 100 MB).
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
- `--product` is only valid in the `--sha256` mode; with `--manifest` the
  manifest's `products` list is the allowlist. `--size` with a manifest is
  rejected because the manifest already carries the size.
- `devices` tolerates one missing/unrunnable tool (prints the reason and
  still lists the other); it exits 1 only when neither tool can run.
  `sideload`/`flash` failures exit 1; usage errors exit 2.

Typical OS flow (signing key ceremony/GSI still pending):

```
orbo-installer fetch https://host/orbo-os.json --out orbo-os.json \
    --sig-url https://host/orbo-os.json.sig --pubkey orbo-release.pub
orbo-installer fetch https://host/orbo-os-0.1-system.img --out orbo-os-0.1-system.img \
    --sha256 <hash from manifest>
orbo-installer flash --image orbo-os-0.1-system.img --manifest orbo-os.json \
    --sig orbo-os.json.sig --pubkey orbo-release.pub
```

## Test strategy

- Rust unit tests for SHA-256/hex, SPKI/base64/PEM key parsing, ECDSA
  verification (valid, tampered bytes, wrong key, malformed signature),
  manifest/catalog strict parsing, URL rules, size caps, tool output parsing
  (adb/fastboot/getvar), device selection, flash safety gates, sideload
  planning.
- Cross-language fixtures: generated with `tools/catalog/CatalogTool.java`
  (same code path as Store) using a throwaway test key whose **public** half
  and signed fixtures are committed under `tests/fixtures/`; the private half
  stays outside the repo in `E:\dev\temp\installer-test-keys\`.
- Command layer runs through a `Runner` trait so library tests never spawn
  processes; CLI integration tests use fake `adb`/`fastboot`/`curl` `.cmd`
  scripts on Windows (recording args, emitting realistic output) plus the
  real `curl.exe` against a local loopback HTTP server for `fetch`.
- Real-device checks that are safe now: `orbo-installer devices` against the
  running `orbo-test` emulator; a real `sideload` of a local APK to the
  emulator through a signed test catalog (non-destructive `adb install -r`).
- **Never claimed without running:** actual flashing/flashing a GSI on any
  device, bootloader unlock, fastbootd dynamic partitions, production-key
  signatures. Those need an unlocked device and a Phase 7 image
  (ECOSYSTEM open decision #4).

## Out of scope v1

GUI; bootloader unlocking; owning/bundling `adb`/`fastboot`/`curl`; building
OS images (Phase 7); production signing key ceremony / pinning; flashing
super partitions, A/B slot switching, `fastboot update` zip packages; backup
or restore; Linux/macOS packaging (source builds, Windows is the verified
target); automatic catalog subscriptions or update checks.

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

**Verified (2026-12-29):**

- `cargo test --offline` in `tools/installer`: **93 passed, 0 failed** — 63
  library unit tests, 1 bin test, 7 `cli_fetch_catalog`, 5 `cli_verify`,
  7 `cli_devices_sideload`, 10 `cli_flash` (all CLI mock-tool tests are
  `#[cfg(windows)]` `.cmd` scripts).
- `orbo-installer devices` with real `adb`/`fastboot`
  (`E:\dev\android-sdk\platform-tools`): listed
  `adb-R9ZT601N1ST-Fn8cmg (2)._adb-tls-connect._tcp (SM A032F)` and
  `emulator-5554 (Android SDK built for x86 64)`, no fastboot devices + hint.
- Real `sideload` on `emulator-5554` (see step 4): local APK and downloaded
  APK paths both `Success`.
- Release binary `E:\dev\temp\installer-target\release\orbo-installer.exe`
  (0.54 MB) runs `--version` and `verify --manifest --image` on fixtures.

**Not verified (do not claim):**

- Flashing any image on any device; real `fastboot flash`; fastbootd /
  dynamic partitions; A/B slots; real `fastboot getvar` output on physical
  hardware (parse tests use documented output + fake tool).
- Bootloader unlock (out of scope; never attempted) and any device with a
  locked bootloader.
- Production-key signing/pinning (fixtures use the throwaway test key;
  `--pubkey` is explicit; no pinned production key yet).
- Real HTTPS download from a public host (only loopback HTTP + real curl was
  run; HTTPS enforcement is asserted on the curl argument list).
- Non-Windows build/run (source is portable Rust; only Windows was built).
- The phone's real `adb install` (phone was only listed, never modified).
