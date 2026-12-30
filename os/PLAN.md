# Orbo OS (Phase 7) — PLAN

Phase 7 of [`ECOSYSTEM.md`](../ECOSYSTEM.md) (§7 OS — LineageOS GSI), the
last phase in the build order: a LineageOS-based system image with Orbo
preinstalled (Launcher as default Home, core apps present), updatable through
the Store/Installer path.

**Status (2026-12-30):** PLAN written, validation kit built + tested (steps
1–2), and the Stage 7b source-tree integration kit, one-pass Linux builder
script and offline release signing workflow added under
[`vendor-orbo/`](vendor-orbo/) (steps 4–6) — configuration, an offline
PKCS12/ECDSA signing setup (private keys outside the repo) and a
static/syntax-checked builder for a Linux AOSP/LineageOS builder. The kit is
checked statically plus locally signed release builds (29/29 checks for debug
and release APKs, `aapt2` compile/link + permission policy, signer certificate
matching the keystore); `build-gsi.sh` is only `bash -n`, help,
argument-exit, LF and executable-bit checked and has never been run on Linux.
The Stage 7a toolkit — layer scripts and the 7a runbook — lives in the sibling
public repo [`orbo-os`](https://github.com/jojin1709/orbo-os) and is verified
on the emulator only (59/59 checks; no real device). **Stage 7a is blocked on
open decision #4** (an unlockable spare test device and a chosen GSI); stage
7b additionally needs a Linux builder. No OS image has been built or flashed
yet, the `vendor-orbo` layer has not been compiled by Soong or applied on a
booted build, and nothing in Phase 7 is device-verified.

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
| 7-D5 | Production signing key for OS-image manifests (Installer v1 takes an explicit `--pubkey`; tests use a throwaway key) | Open — Store/OS key ceremony/custody pending; local offline helper + development public key exist, not production |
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
       --key E:\dev\orbo-keys\orbo-os-private.pem --out <manifest.json>.sig
   ```
   `os/vendor-orbo/init-release-keys.ps1` creates the ECDSA P-256 keypair
   under `E:\dev\orbo-keys\` (and copies only the public key to
   `os/vendor-orbo/keys/orbo-os-public.pem`). `CatalogTool` accepts
   unencrypted PKCS#8 PEM or DER private keys. Use a throwaway/development key
   for 7a; production key custody is decision 7-D5. `--pubkey` accepts the
   DER/PEM/base64/SEC1 public key file.
4. Pre-flight check (no device access):
   ```powershell
   java os/OrboOsManifest.java check --manifest <manifest.json> `
       --sig <manifest.json>.sig --pubkey E:\dev\orbo-keys\orbo-os-public.pem `
       --image <system.img> --product <fastboot product> `
       --installer <orbo-installer.exe>
   ```
5. Flash, type `FLASH` (or pass `--yes` after reading the plan), boot, and
   run the matrix:
   ```powershell
   orbo-installer flash --image <system.img> --manifest <manifest.json> `
       --sig <manifest.json>.sig --pubkey E:\dev\orbo-keys\orbo-os-public.pem `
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

### Stage 7b source-tree kit (`os/vendor-orbo/`)

**Source-tree configuration and a static-only builder script — no Soong/AOSP
build, image, manifest signing, flash or boot has happened.** The kit lives in
the main repo (not yet a standalone git project) and is documented in
[`vendor-orbo/README.md`](vendor-orbo/README.md).

- `Android.bp` — eight `android_app_import` modules (`OrboLauncher`,
  `OrboNotes`, `OrboFiles`, `OrboGallery`, `OrboDialer`, `OrboMessages`,
  `OrboStore`, `OrboLink`) with `presigned: true`, `preprocessed: true` and
  `dex_preopt` disabled so Soong keeps the APK manifests/signatures untouched
  (targetSdk 36 needs `preprocessed: true` with `presigned`). Launcher is
  `privileged: true` and overrides `Launcher3`, `Launcher3QuickStep`,
  `Trebuchet`; Gallery overrides `Gallery2`, `Glimpse`. No Dialer/Messaging
  override (v1 non-default-role apps, decision 7-D6) and no DocumentsUI
  override (Orbo Files is a SAF client and every picker depends on it). Two
  product `runtime_resource_overlay` modules: `OrboThemeOverlay` (target
  `android`) and `OrboSystemUiOverlay` (target `com.android.systemui`) — one
  RRO package can target only one package, so the theme is split in two.
- `overlay/OrboThemeOverlay/` — static (`isStatic=true`, `priority=800`)
  framework RRO: light/dark `system_*` colours mapped to `#F5F3EE` /
  `#000000` / `#FF6B57`, neutral surface tints from the design kit,
  DeviceDefault accent/background aliases, 8dp framework radii (`dimens.xml`).
- `overlay/OrboSystemUiOverlay/` — companion static SystemUI RRO:
  `system_bar_background_opaque` (`#F5F3EE` / `#000000`) and 8dp
  QS/notification/sheet/dialog radii. First-pass SU1 skeleton only: no
  Material dynamic palette names, tile glyphs, layout or font overrides, and
  no Quick Settings theming is claimed.
- `orbo_gsi.mk` — `PRODUCT_PACKAGES` (8 apps + 2 overlays), overridable
  `ORBO_OS_VARIANT ?= gsi` / `ORBO_VERSION ?= 1.0` feeding
  `ro.orbo.os.variant` / `ro.orbo.version` via `PRODUCT_PROPERTY_OVERRIDES`.
  No `PRODUCT_ARTIFACT_PATH_REQUIREMENT_ALLOWED_LIST` entries are added:
  everything is product-partition and already covered by AOSP
  `gsi_release.mk`'s `system/product/%` (redundant entries fail modern
  LineageOS builds); documented for custom products.
- `local_manifests/orbo_treble.xml` — sample local manifest with a placeholder
  `vendor/orbo` project (mirror this kit or copy it in manually) and exactly
  four `<remove-project>` entries for standalone bloat: `Browser2`,
  `Gallery2`, `Music`, `Trebuchet` (names checked against LineageOS 22.2
  manifest/snippets; confirm with `repo manifest` on the target branch).
- `pack-apks.ps1` — builds the eight Gradle modules (`:app`, `:notes`,
  `:files`, `:gallery`, `:dialer`, `:messages`, `:store`, `:link`) for the
  selected variant (debug default; release is signed only when
  `ORBO_KEYSTORE_PATH` and `ORBO_KEYSTORE_PASS` are both set, otherwise
  unsigned), copies them to `prebuilts/apk/Orbo*.apk` (git-ignored; no
  APKs/private keys in git), runs `aapt2 dump permissions` on all eight (fails
  unless `INTERNET` is present only on Store and Link and each app's
  `android.*` permission set matches policy), checks `zipalign`/`apksigner`/
  stored JNI libs, validates the BP/MK/XML/local-manifest statically and
  compile+links both overlays in isolation with `aapt2` against the SDK
  `android.jar`.
- `init-release-keys.ps1` + `keys/orbo-os-public.pem` — offline release signing
  helper: creates `E:\dev\orbo-keys\orbo-release.p12` (PKCS12, alias
  `orbo-release`, RSA 4096, SHA256withRSA, 10000 days; password from
  `ORBO_KEYSTORE_PASS` or secure prompt, never stored) and an ECDSA P-256
  `orbo-os-private.pem` / `orbo-os-public.pem` pair via `CatalogTool genkey`,
  copies only the public key into the kit and prints its SPKI SHA-256
  fingerprint. Root `.gitignore` blocks private key/keystore patterns; private
  keys stay outside `E:\orbo` and `E:\dev\orbo-os`. Root `build.gradle.kts`
  applies release signing to all 8 application modules only when both env vars
  are set (debug/unsigned fallback otherwise); `CatalogTool` accepts PKCS#8 PEM
  or DER keys.
- `build-gsi.sh` — one-pass Ubuntu 22.04/24.04 (Debian warns) x86_64 builder:
  preflight checks Linux x86_64, disk (fails below 250 GiB free, warns below
  400 GiB), RAM (fails below 15 GiB `MemTotal` ~16 GB VM, warns below 30 GiB
  ~32 GB), commands `git repo python3 java(17+) zip curl bc bison flex gperf`
  plus `libncurses5` (Ubuntu 24.04 has no `libncurses5` package; accepts
  `libncurses-dev`/`libncurses.so.6` with a warning), and all 8 staged APKs in
  `os/vendor-orbo/prebuilts/apk/`. Syncs shallow (`repo init --depth=1 -g
  default,-darwin,-x86,-riscv64,-notdefault`; `repo sync -c -j<jobs>
  --force-sync --no-clone-bundle --no-tags`), copies
  `local_manifests/orbo_treble.xml` to `.repo/local_manifests/` with only the
  placeholder `vendor/orbo` project/remote removed from the copy, and copies
  `os/vendor-orbo/` to `vendor/orbo/`. Finds the target `<product>.mk` (or
  `--product-mk`) and idempotently appends `$(call inherit-product,
  vendor/orbo/orbo_gsi.mk)`. Runs `source build/envsetup.sh`, `lunch
  "<target>"`, `m systemimage`; computes `system.img` SHA-256 + byte size and
  writes the `orbo-os-image/v1` manifest with `OrboOsManifest gen`; signs with
  `CatalogTool sign` only when `--privkey` is given (otherwise prints the exact
  signing command); prints exact `orbo-installer verify`/`flash` commands and
  never flashes. Flags: `--work-dir`, `--orbo-dir`, `--branch`, `--target`,
  `--jobs`, `--pubkey`, `--privkey`, `--skip-sync` (plus optional manifest/
  product overrides). **Static/syntax-checked only; never executed on Linux.**
- `README.md` — integration steps for the Linux builder (including
  `build-gsi.sh` flags, steps and static-only status), offline release signing
  workflow, decisions, caveats (`targetName`/overlayable and OverlayConfig
  static-overlay caveats, stored dex if `PRODUCT_UNCOMPRESS_PRIV_APPS_DEX :=
  true`, debug vs release-signed APKs) and the honest not-verified list.

## Internet

- **Runtime:** none. The OS adds no network use; updates go through
  Store/Installer (§4/§6).
- **Validation dev input:** downloading a prebuilt GSI or stock firmware is a
  user-initiated developer action on the PC, not app/OS behaviour; only
  user-named HTTPS URLs, verified before use. Nothing auto-downloads or
  checks.
- **Build (7b):** `repo sync` and toolchain downloads need internet — a
  declared dev-machine input, not shipped behaviour.
- **Release signing:** fully offline (JDK `keytool`, local ECDSA P-256 keys,
  Gradle/`apksigner`, `CatalogTool`, `orbo-installer`); no CA, paid service or
  network access is needed.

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
  [`ORBO-SYSTEMUI.md`](ORBO-SYSTEMUI.md); needs the Stage 7b build. Only the
  first-pass static resource-only RRO skeleton exists in `vendor-orbo/`
  (colours/8dp radii, never built or booted); no QS tiles, layout, font,
  Material dynamic palette or live SystemUI theming is implemented. (An app
  can only add its own optional QS tiles.)

## Build steps (commit + push after each)

1. ✅ This PLAN + ECOSYSTEM/README links (`09ece38`).
2. ✅ Validation kit `os/OrboOsManifest.java` (`gen` + `check`) + E2E test
   with a throwaway key against `CatalogTool` and `orbo-installer` on the
   test image (51/51 checks).
3. ✅ 7a layer scripts + runbook in the sibling `orbo-os` repo
   (`runbook/7a-prebuilt-gsi.md`), verified on the emulator only; once
   7-D1/7-D2 are answered, add the chosen GSI upstream source + checksum and
   device-specific unlock/restore notes.
4. ✅ Stage 7b source-tree kit `os/vendor-orbo/` (`Android.bp`, `orbo_gsi.mk`,
   two static RROs, sample local manifest, `pack-apks.ps1`, README) — static
   checks + `aapt2` permission/overlay checks only (29/29, 1 packaging
   warning); **not compiled by Soong or booted**. `orbo-os` links to it for 7b.
5. ✅ One-pass Linux GSI builder `os/vendor-orbo/build-gsi.sh` + README/PLAN
   update (`--work-dir`, `--orbo-dir`, `--branch`, `--target`, `--jobs`,
   `--pubkey`, `--privkey`, `--skip-sync`; preflight, shallow repo sync,
   local manifest + `vendor/orbo` copy, idempotent inherit-product line,
   `m systemimage`, `OrboOsManifest gen`, optional `CatalogTool sign`, exact
   `orbo-installer` verify/flash commands). Static checks only: `bash -n`,
   `--help`, invalid argument exits (2), LF line endings, git mode 100755;
   **never executed on Linux, no image built/signed/flashed**.
6. ✅ Offline release signing helper `os/vendor-orbo/init-release-keys.ps1` +
   committed development public key `keys/orbo-os-public.pem` + conditional
   Gradle release signing via `ORBO_KEYSTORE_PATH`/`ORBO_KEYSTORE_PASS`.
   Private keys live only in `E:\dev\orbo-keys\`. Verified locally on
   Windows/offline: `pack-apks.ps1 -Variant release -Offline` built and staged
   8 release-signed APKs and passed 29/29 checks; `apksigner verify` signer
   cert matches the keystore; `aapt2 dump permissions` passes; `CatalogTool`
   PEM sign + `OrboOsManifest check` + `orbo-installer verify` pass; unset-env
   release fallback stays unsigned and debug builds cleanly. Local development
   keys, not production.
7. 7a execution when an unlocked spare device exists: unlock (user), restore
   package ready, manifest, `check`, `flash`, boot, matrix, rollback; record
   results.
8. 7b once 7a passes and a builder exists: run `build-gsi.sh` on a Linux
   builder, stage release-signed APKs, build, sign with the offline production
   key, publish, boot, re-validate.

## Out of scope (7a / v1)

- Custom kernel or vendor modifications, device trees, an OTA update system,
  MicroG/GMS, production key ceremony (pending), public image hosting
  (pending), non-arm64 targets.

## Verified / not verified

**Verified (2026-12-29):** the validation kit (`os/OrboOsManifest.java`) on
the 4,096-byte test image with a throwaway key — `gen` + `CatalogTool sign` +
`check` against `orbo-installer` 1.0.0 release: 51/51 checks, including the
negative cases above. Links/status in `ECOSYSTEM.md` and `README.md`.

**Verified (2026-12-30, static only):** `os/vendor-orbo/pack-apks.ps1`
(`-SkipBuild`, `-CheckOnly`, and the full `-Offline` Gradle build path) passed
29/29 checks on Windows with 1 warning: `aapt2 dump permissions` confirms
`INTERNET` only on `OrboStore` and `OrboLink` (and the expected non-INTERNET
permission sets), `zipalign`/`apksigner`/stored JNI checks pass on all 8
debug APKs, both RRO manifests/resources compile+link in isolation with
`aapt2` against the SDK `android.jar` (`overlay: targetPackage='android'` and
`'com.android.systemui'`, `priority='800'`, `isStatic='true'`), and the BP/
MK/XML/local-manifest static checks pass. The warning is the privileged
launcher's compressed `.dex` entries (only a problem if a product sets
`PRODUCT_UNCOMPRESS_PRIV_APPS_DEX := true`).

**Verified (2026-12-30, Windows dev machine, offline):** `init-release-keys.ps1`
created `E:\dev\orbo-keys\orbo-release.p12` (PKCS12, alias `orbo-release`,
RSA 4096, SHA256withRSA, 10000 days; `keytool -list` exit 0) plus ECDSA P-256
`orbo-os-private.pem`/`orbo-os-public.pem` (Java `KeyPairGenerator` via
`CatalogTool genkey`), copied the public key to
`os/vendor-orbo/keys/orbo-os-public.pem` (SPKI SHA-256 fingerprint
`AA:42:6C:F0:8E:AB:97:12:75:F0:95:EA:F8:AB:4F:0C:8A:A3:A2:A9:65:BF:E7:27:25:C6:EC:AD:14:E1:E5:5E`),
refused overwrite without `-Force`, and refused a non-interactive run without
`ORBO_KEYSTORE_PASS`. Gradle release signing via env vars built signed release
APKs; with neither env var `:app:assembleRelease --offline` produced only
`app-release-unsigned.apk`, `:app:assembleDebug --offline` succeeded, and one
env var alone failed configuration clearly. `pack-apks.ps1 -Variant release
-Offline` passed 29/29 checks with 1 warning (launcher 2 compressed `.dex`);
all 8 staged release APKs pass `apksigner verify --verbose --print-certs`
(cert SHA-256
`DB:04:91:E8:58:F7:8A:CD:F9:87:9D:5C:09:CC:D3:B4:57:07:BF:ED:E3:07:3E:5E:76:3C:F9:15:1A:AD:50:0C`,
equal to the keystore certificate; v2 scheme) and `aapt2 dump permissions`.
Manifest round-trip with the generated PEM keys passed: `CatalogTool sign`,
`OrboOsManifest gen`/`check`, `orbo-installer verify` (exit 0). These are
local development keys, not the production key ceremony.

**Verified (2026-12-30, static only):** `os/vendor-orbo/build-gsi.sh` passes
`bash -n` under Git Bash 5.3.20 on Windows, `--help` exits 0, invalid
`--target`/`--jobs`, unknown option and missing option value exit 2, the file
is LF-only (0 CR bytes) and git records mode `100755`. **Not run on Linux:**
no `repo init`/`repo sync`, `lunch`, Soong, `m systemimage`, manifest
generation/signing, `orbo-installer` verification or flash has been executed
with it.

**Not verified (do not claim):** any GSI boot or flash, any real `fastboot`
interaction, unlock/rollback, fastbootd/dynamic partitions, A/B slots, Orbo
apps running on a GSI/LineageOS, the production signing key ceremony/custody,
public HTTPS hosting, any OS build. Soong has not parsed `vendor-orbo/Android.bp`, no
LineageOS/AOSP tree has compiled the layer, the RROs have never been enabled
or mapped at runtime, no default Home role or app override has been observed
on a built image, and no Quick Settings theming is implemented or seen live.
The validation kit has not been run on a real GSI image or with the production
public key. `build-gsi.sh` has never been run on Linux and no image has been
built, signed or flashed with it.
