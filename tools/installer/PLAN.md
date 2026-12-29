# Orbo Installer (Phase 6) — PLAN

Phase 6 of [`ECOSYSTEM.md`](../../ECOSYSTEM.md) (§6 Installer). A Rust CLI
(`orbo-installer`, crate in `tools/installer`) for the user's PC: verify
artifacts, sideload Store packages over `adb`, download an image or catalog
only when the user asks, and flash an Orbo OS image with `fastboot` behind
plain-language checks at every destructive step. Windows first (same
toolchain and conventions as `tools/pc-link`); the library is portable Rust.
Small steps; each builds, tests, commits and pushes.

**Status (2026-12-29):** PLAN written — implementation starts at step 2.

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
orbo-installer catalog  --catalog <catalog.json> --sig <catalog.json.sig> --pubkey <key>
orbo-installer catalog  --url <https://…/catalog.json> [--sig-url <url>] --pubkey <key>
                        [--list] [--package <pkg>]
orbo-installer fetch    <url> --out <file> [--sha256 <hex>] [--size <bytes>]
                        [--sig-url <url> | --sig <file>] [--pubkey <key>]
                        [--max-bytes <n>]
orbo-installer devices  [--adb <path>] [--fastboot <path>]
orbo-installer sideload --catalog <catalog.json> --sig <file.sig> --pubkey <key>
                        --package <pkg> [--apk <file>] [--serial <serial>]
                        [--adb <path>]
orbo-installer sideload --catalog-url <https://…/catalog.json> --sig-url <url>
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
`catalog --list` prints the entries; `--package` selects one.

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

1. This PLAN.
2. Crate scaffold + verification core (`verify` for files and manifests):
   SHA-256, ECDSA P-256, key parsing, OS manifest format, fixtures/tests.
3. Process runner + downloader (curl, URL rules, caps, temp+rename) +
   catalog parsing/verification + `fetch` / `catalog` commands + tests
   (mock runner, real curl loopback).
4. `devices` + `sideload` (adb parsing/selection, catalog entry lookup, APK
   hash check, install) + tests and a safe emulator sideload check.
5. `flash` (fastboot parsing/getvar, product/unlock/confirmation gates,
   fake-fastboot CLI E2E) + tests.
6. Docs/status: ECOSYSTEM §6/§7, README, Internet register note if wording
   changes, website roadmap + verification/republish, PLAN status.
7. Final checks and honest untested list.
