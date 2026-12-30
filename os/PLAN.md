# Orbo OS (Phase 7) — PLAN

Phase 7 of [`ECOSYSTEM.md`](../ECOSYSTEM.md) (§7 OS — LineageOS GSI), the
last phase in the build order: a LineageOS-based system image with Orbo
preinstalled (Launcher as default Home, core apps present), updatable through
the Store/Installer path.

**Status (2026-12-30):** PLAN written and validation kit built + tested
(steps 1–2). The Stage 7a toolkit — layer scripts and the 7a runbook — lives in
the sibling public repo [`orbo-os`](https://github.com/jojin1709/orbo-os) and
is verified on the emulator only (59/59 checks; no real device). **Stage 7a is
blocked on open decision #4** (an unlockable spare test device and a chosen
GSI); stage 7b additionally needs a Linux builder. No OS image has been built
or flashed yet, and nothing in Phase 7 is device-verified.

## Two stages

1. **7a — Validate with a prebuilt GSI (no source build).** Flash a stock
   prebuilt LineageOS GSI on a spare, flashable test device with
   `orbo-installer flash` (this is also the first real flashing verification
   for the Installer), then sideload the Orbo APKs and run the matrix below.
   Proves device compatibility and the Orbo app story cheaply, without
   building Android.
2. **7b — Full source build (only after 7a passes and a builder exists).**
   LineageOS tree for the target, Orbo apps integrated, GSI built and signed,
   published, and re-validated with the same matrix.

Never claim a GSI works without flashing it and booting it.

## Decision gates

| # | Decision | State |
| :--- | :--- | :--- |
| 7-D1 | Spare test device that may be unlocked and wiped (never the daily `SM-A032F`); Treble arm64; unlockable bootloader | **Open** — ECOSYSTEM #4 |
| 7-D2 | Prebuilt GSI variant for 7a (arm64; A/B vs A-only; dynamic partitions / vndklite as the device requires) | **Open** — depends on 7-D1 |
| 7-D3 | Linux builder machine or explicitly accepted cloud builder (≥32 GB RAM, ≥400 GB free disk; see below) for 7b | **Open** — ECOSYSTEM #4 |
| 7-D4 | Orbo integration for 7b: prebuilt signed APKs vs built from source | Deferred until 7a passes |
| 7-D5 | Production signing key for OS-image manifests (Installer v1 takes an explicit `--pubkey`; tests use a throwaway key) | Open — Store/OS key ceremony pending |
| 7-D6 | Dialer/Messages default-role obligations review before declaring them default-capable | Open — ECOSYSTEM #3; 7a only records current behaviour |

## Why a full build wants ≥32 GB RAM and ≥400 GB disk

These numbers are for **7b only**. Stage 7a needs a spare phone, a PC,
`adb`/`fastboot` and `orbo-installer` — no build machine at all.

- **Disk (~400 GB free):** a LineageOS/AOSP `repo sync` tree for one target
  is tens of GB of git data plus ~50–100 GB of checked-out source and
  prebuilts; `out/` (build intermediates, images, symbols, unstripped
  binaries) commonly adds 100 GB+; `ccache` adds tens of GB more. Running out
  of disk mid-build corrupts the build, and cleaning up a half-built tree is
  painful. This laptop has 235 GB free on `E:` and 43 GB on `C:` — short of
  the ~250–400 GB rule of thumb, even before WSL overhead.
- **RAM (≥32 GB):** Soong/Ninja run many C++/Rust compiles and links in
  parallel; linking large binaries (ART, `system_server`, `libLLVM`, images)
  takes several GB per link job. With 16 GB the build falls into swap and
  thrashes; 32 GB is the practical minimum for reasonable parallelism. A
  cloud builder whose cost is accepted explicitly is the alternative.

## 7a — prebuilt-GSI validation

The 7a layer tooling and full step-by-step procedure live in the sibling
public repo [`orbo-os`](https://github.com/jojin1709/orbo-os):

- `layer/New-OrboLayerCatalog.ps1` — builds a validation layer package from
  this repo's debug APKs (8 APKs as `<package>.apk` + `apps.tsv`) and a signed
  Store v1 catalog via `tools/catalog/CatalogTool.java`.
- `layer/Install-OrboLayer.ps1` — installs each package through
  `orbo-installer sideload` (catalog signature + APK SHA-256 verified, local
  `-ApkDir` or catalog URL), stops at the first failure, grants Orbo Launcher
  the default Home role and verifies the role holder + HOME intent.
- `runbook/7a-prebuilt-gsi.md` — exact commands, safety checks, validation
  matrix, rollback and result-log template.

Verified on the `orbo-test` emulator only (59/59 checks, 2026-12-30: 8/8
sideloads, default Home, network loopback mode, negative cases); a real
device still has to run the runbook.

### Device criteria

- A spare device you are willing to unlock and wipe. **Never the daily
  phone.**
- Bootloader unlockable through the OEM's official procedure. You do the
  unlock yourself; `orbo-installer` never unlocks, wipes, or bypasses a lock.
- Treble arm64 device supported by the chosen stock LineageOS GSI, ideally
  with dynamic partitions (fastbootd, `is-userspace: yes`) and A/B slots.
- Stock firmware/restore package available **before** flashing anything, and
  the device-specific restore procedure understood.
- Record during setup: `fastboot getvar product`, `current-slot`,
  `is-userspace`, `unlocked`, plus model and build.

### Safety and rollback

- Charge the device; back up anything on it (unlock and flash wipe data).
- The image must verify against a signed `orbo-os-image/v1` manifest (or
  explicit `--sha256`) **before the device is touched**; the Installer runs
  only `fastboot flash system`; typed `FLASH` confirmation unless `--yes`;
  `--reboot` only after success.
- If a flash fails or the GSI does not boot, restore the stock image and
  record the failure — never report success without a booted device.
- No image is left on the daily phone; no attempt to flash the emulator.

### Manifest and signing flow (uses Installer v1)

1. Obtain the stock prebuilt GSI image for the chosen variant (user-named
   URL; verify the upstream SHA-256). The Installer flashes a raw `.img`;
   decompress `.xz`/`.gz` archives first.
2. Generate a manifest with the validation kit (step 2):
   ```powershell
   java os/OrboOsManifest.java gen --image <system.img> `
       --name "<release name>" --version "<version>" `
       --product <fastboot product> --notes "<notes>" --out <manifest.json>
   ```
3. Sign it with the offline key (never in the repo):
   ```powershell
   java tools/catalog/CatalogTool.java sign --catalog <manifest.json> `
       --key <key.der> --out <manifest.json>.sig
   ```
   Use a throwaway validation key for 7a; the production key is decision
   7-D5. `--pubkey` accepts the DER/PEM/base64/SEC1 public key file.
4. Pre-flight check (no device access):
   ```powershell
   java os/OrboOsManifest.java check --manifest <manifest.json> `
       --sig <manifest.json>.sig --pubkey <key.pub> --image <system.img> `
       --product <fastboot product> --installer <orbo-installer.exe>
   ```
5. Flash, type `FLASH` (or pass `--yes` after reading the plan), boot, and
   run the matrix:
   ```powershell
   orbo-installer flash --image <system.img> --manifest <manifest.json> `
       --sig <manifest.json>.sig --pubkey <key.pub> `
       [--serial <serial>] [--reboot]
   ```

### Validation matrix (record device, build, hashes and exact results)

- **Boot:** boots to the system home screen with no boot loop.
- **Install Orbo apps** (signed catalog + `orbo-installer sideload`, or
  `adb install -r` of debug/release builds): Launcher, Notes, Files,
  Gallery, Dialer, Messages, Store, Link.
- **Launcher:** set as default Home (ROLE_HOME), Home button returns to Orbo,
  search/swipe-up, dial and settings work.
- **Core apps:** open and basic function (create a note, list files, view a
  photo, dial pad opens, read SMS); permission-denied fallbacks (Gallery
  media → SAF, Store package-install permission off).
- **Store:** verify a signed catalog, download and hand off an APK (needs a
  signed catalog + key; production key and hosting are still pending).
- **PC Link:** USB (`adb forward`) and LAN (`--lan`/`--endpoint`) pairing,
  text push, small file transfer.
- **Privacy:** no GMS/Play services; no analytics; Launcher/core apps declare
  no `INTERNET`.
- **Rollback:** restoring stock firmware is verified.

## 7b — full source build (later)

- **Builder:** Linux (e.g. Ubuntu 22.04+ or equivalent), ≥32 GB RAM,
  ≥400 GB free disk, JDK + `repo` + the device/GSI branch. WSL2 on this
  laptop is not the answer (no RAM/disk headroom).
- **Tree:** LineageOS branch for the target/GSI; device/vendor/DTBO blobs as
  required by the device.
- **Orbo integration:** Launcher + core apps (+ Store, Link) preinstalled as
  prebuilt-signed apps or built from source (7-D4); Launcher as default Home;
  no GMS; platform and release signing keys kept offline in the build
  environment, never in git.
- **Output:** raw partition image + `orbo-os-image/v1` manifest signed with
  the production key; publishing over HTTPS still pending hosting/keys.
- Re-run the full 7a matrix on the built image before claiming it works.

## Internet

- **Runtime:** none. The OS adds no network use; updates go through
  Store/Installer (§4/§6).
- **Validation dev input:** downloading a prebuilt GSI or stock firmware is a
  user-initiated developer action on the PC, not app/OS behaviour; only
  user-named HTTPS URLs, verified before use. Nothing auto-downloads or
  checks.
- **Build (7b):** `repo sync` and toolchain downloads need internet — a
  declared dev-machine input, not shipped behaviour.

## Validation kit (`os/`)

`os/OrboOsManifest.java` (JDK 17 single-file source launch, no build step):

- `gen` — streams the image for SHA-256 + size, validates every field
  against the `orbo-os-image/v1` rules (name/version lengths, plain image
  file name, product syntax + no duplicates, HTTPS-only/loopback URL, notes
  ≤4096 characters), refuses to overwrite an existing manifest, and writes
  the JSON. It never signs and never reads a private key.
- `check` — runs `orbo-installer verify --manifest --sig --pubkey --image`
  (the authoritative signature/format/hash/size check) and adds the
  pre-flight gates: `imageName` must equal the image file name, optional
  `--product` must be allowed by the manifest (empty `products` = generic,
  warned), then prints the exact `orbo-installer flash` command. It never
  flashes and never holds a key.

Signing stays with `tools/catalog/CatalogTool.java sign` (the same ECDSA
P-256 / SHA256withECDSA scheme as the Store catalog).

**Tested (step 2, 2026-12-29, temp files only):** generated a throwaway
ECDSA P-256 keypair with `CatalogTool genkey`; `gen` on the 4,096-byte
`dummy-system.img` fixture produced a manifest with two products, an HTTPS
`imageUrl` and escaped name/notes; `CatalogTool sign` produced the `.sig`;
`check` against the release `orbo-installer.exe` reported `Manifest signature
OK`, `Image OK` and `Pre-flight OK` (exit 0) — with the DER public key file,
with the base64 key string, and with paths containing spaces. Negative
checks behaved as specified: product not in the allowlist, mismatched image
file name, tampered image (`SHA-256 mismatch`), manifest edited after
signing, generic-manifest warnings, overwrite refusal, invalid image name /
non-loopback `http://` / duplicate products / bad product / blank name /
missing or empty image / 201-byte name / 4,097-char notes, missing installer,
and usage errors (exit 2). 51/51 checks passed. Not yet run on a real GSI or
with the production key.

## Proposed, not implemented (explicitly out of 7a)

- **Orbo Services (Play-compatible layer, microG-style):** feasibility note
  and staged plan in [`ORBO-SERVICES.md`](ORBO-SERVICES.md). Needs the Stage
  7b OS build (signature spoofing + privileged system app), Google's
  proprietary Play Store / YouTube APKs installed by the user, and changes the
  "no GMS by default" promise; nothing implemented.
- **Orbo System UI (Quick Settings, shade, status bar, lock screen):** the
  Quick Settings panel is SystemUI, part of the OS image, so the launcher
  cannot restyle it on stock Android. Design note and staged plan in
  [`ORBO-SYSTEMUI.md`](ORBO-SYSTEMUI.md); needs the Stage 7b build; nothing
  implemented. (An app can only add its own optional QS tiles.)

## Build steps (commit + push after each)

1. ✅ This PLAN + ECOSYSTEM/README links (`09ece38`).
2. ✅ Validation kit `os/OrboOsManifest.java` (`gen` + `check`) + E2E test
   with a throwaway key against `CatalogTool` and `orbo-installer` on the
   test image (51/51 checks).
3. ✅ 7a layer scripts + runbook in the sibling `orbo-os` repo
   (`runbook/7a-prebuilt-gsi.md`), verified on the emulator only; once
   7-D1/7-D2 are answered, add the chosen GSI upstream source + checksum and
   device-specific unlock/restore notes.
4. 7a execution when an unlocked spare device exists: unlock (user), restore
   package ready, manifest, `check`, `flash`, boot, matrix, rollback; record
   results.
5. 7b once 7a passes and a builder exists: build, integrate, sign, publish,
   re-validate.

## Out of scope (7a / v1)

- Custom kernel or vendor modifications, device trees, an OTA update system,
  MicroG/GMS, production key ceremony (pending), public image hosting
  (pending), non-arm64 targets.

## Verified / not verified

**Verified (2026-12-29):** the validation kit (`os/OrboOsManifest.java`) on
the 4,096-byte test image with a throwaway key — `gen` + `CatalogTool sign` +
`check` against `orbo-installer` 1.0.0 release: 51/51 checks, including the
negative cases above. Links/status in `ECOSYSTEM.md` and `README.md`.

**Not verified (do not claim):** any GSI boot or flash, any real `fastboot`
interaction, unlock/rollback, fastbootd/dynamic partitions, A/B slots, Orbo
apps running on a GSI/LineageOS, the production signing key, public HTTPS
hosting, any OS build. The kit has not been run on a real GSI image or with
the production public key.
