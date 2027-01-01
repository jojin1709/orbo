# Orbo OS (Phase 7) — PLAN

Phase 7 of [`ECOSYSTEM.md`](../ECOSYSTEM.md) (§7 OS — LineageOS GSI), the
last phase in the build order: a LineageOS-based system image with Orbo
preinstalled (Launcher as default Home, core apps present), updatable through
the Store/Installer path.

**Status (2026-12-31):** first real LineageOS 22.2 (`lineage_gsi_arm64`)
GSI build completed on the temporary Azure Ubuntu 24.04 builder (steps 1–6
plus the first 7b image build): the v1-alpha `system.img` is **built,
cryptographically verified and published as a GitHub release**
(`v1-alpha`), **not flashed or booted on real hardware**. `system.img` is
`2,454,011,904` bytes with SHA-256
`9f3d0a9872aea65f64ef4790ea8a66115ef8c881990e07661609c7d70c0025e8`;
the offline-signed `orbo-os.json` manifest passes `orbo-installer verify`
(exit 0: ECDSA P-256 / SHA-256 signature OK, image hash/size OK). Downloadable
assets (`system.img.gz`, manifest, signature, public key, installer, APK zip,
checksums) are attached to
<https://github.com/jojin1709/orbo/releases/tag/v1-alpha>; the tag-triggered
`.github/workflows/release.yml` also publishes source/kit bundles. Four
real-build fixes were backported into `app/build.gradle.kts`,
`local_manifests/orbo_treble.xml` and `build-gsi.sh` (uncompressed launcher
dex, no broken remove-project entries, lineage_gsi_arm64 target/product-mk
defaults + `git-lfs` preflight + 200 GiB `--skip-sync` disk gate). The kit is
also validated statically (release `pack-apks.ps1`: 29/29 checks, 0 warnings).
An experimental upstream arm64 `qemu-system-aarch64` TCG harness
(`os/vendor-orbo/boot-arm64-qemu.ps1`) reaches ANGLE/SwiftShader RenderEngine
startup but does not complete boot yet: SurfaceFlinger aborts because the
stock ranchu HWC needs the emulator goldfish pipe missing from upstream QEMU.
**No image has been flashed or booted on physical hardware**, the
RROs/default Home have not been observed at runtime on a booted image, and
nothing in Phase 7 is device-verified. Stage 7a is still blocked on an
unlockable spare test device; production key ceremony remains pending.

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
| 7-D3 | Linux builder machine or explicitly accepted cloud builder (≥32 GB RAM, ≥400 GB free disk; see below) for 7b | Met for v1-alpha — temporary Azure Ubuntu 24.04 VM built the first image; recreate for future builds |
| 7-D4 | Orbo integration for 7b: prebuilt signed APKs vs built from source | Prebuilt release-signed APKs used for v1-alpha; final policy still deferred |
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

The 7a layer tooling and full step-by-step procedure formerly lived in the
sibling public repo `orbo-os`, which the owner deleted (2027-01-01): it is no
longer online, and those scripts/runbook are not available from GitHub. For
the record they were:

- `layer/New-OrboLayerCatalog.ps1` — builds a validation layer package from
  this repo's debug APKs (8 APKs as `<package>.apk` + `apps.tsv`) and a signed
  Store catalog via `tools/catalog/CatalogTool.java` (the scripts predate
  catalog v2; a rerun would need a v2/pinned-key update).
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

## 7b - full source build (first build done, v1-alpha release published; hardware flash/boot pending)

- **Builder:** Linux (Ubuntu 22.04/24.04), ≥32 GB RAM, ≥400 GB free disk,
  JDK 17 + `repo` + `git-lfs` + the device/GSI branch. WSL2 on this laptop is
  not the answer (no RAM/disk headroom); v1-alpha used a temporary Azure
  Ubuntu 24.04 VM.
- **Tree:** LineageOS `lineage-22.2` at
  `lineage_gsi_arm64-trunk_staging-userdebug`; device/vendor/DTBO blobs as
  required by the device.
- **Orbo integration:** Launcher + core apps (+ Store, Link) preinstalled as
  prebuilt-signed apps or built from source (7-D4); Launcher as default Home;
  no GMS; platform and release signing keys kept offline in the build
  environment, never in git.
- **Output:** raw partition image + `orbo-os-image/v1` manifest signed with
  the offline key; publishing over HTTPS still pending hosting/keys.
- Re-run the full 7a matrix on the built image before claiming it works.

**First build (v1-alpha, 2026-12-31):** built on Azure Ubuntu 24.04:
`system.img` is `2,454,011,904` bytes, SHA-256
`9f3d0a9872aea65f64ef4790ea8a66115ef8c881990e07661609c7d70c0025e8`;
the offline-signed `orbo-os.json` manifest passed `orbo-installer verify`
(exit 0). **Not flashed or booted on physical hardware**; the experimental
upstream QEMU TCG harness has not completed boot (see Verified / not verified).
Published as GitHub release `v1-alpha` with downloadable image/manifest/
signature/public key/installer/APK zip assets. Local development signing key,
not production.

### Stage 7b source-tree kit (`os/vendor-orbo/`)

**Source-tree integration kit with real-build fixes backported; the first
LineageOS 22.2 GSI build completed on Azure and its image/manifest passed
cryptographic verification and was published as the `v1-alpha` GitHub
release — not flashed or booted on physical hardware.** The kit lives in
the main repo (not yet a standalone git project) and is documented in
[`vendor-orbo/README.md`](vendor-orbo/README.md).

- `Android.bp` — eight `android_app_import` modules (`OrboLauncher`,
  `OrboNotes`, `OrboFiles`, `OrboGallery`, `OrboDialer`, `OrboMessages`,
  `OrboStore`, `OrboLink`) with `presigned: true`, `preprocessed: true` and
  `dex_preopt` disabled so Soong keeps the APK manifests/signatures untouched
  (targetSdk 36 needs `preprocessed: true` with `presigned`). **No app is
  privileged and Orbo Launcher declares no overrides** (updated 2027-01-01):
  the stock `Launcher3`/`Launcher3QuickStep`/`Trebuchet` stays in the product
  so Recents and gesture navigation keep working, and Orbo Launcher is a
  normal Home option the user (or the 7a layer step) selects. Gallery
  overrides `Gallery2`, `Glimpse`. No Dialer/Messaging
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
  `vendor/orbo` project (mirror this kit or copy it in manually) and **no**
  `<remove-project>` entries: removing `Trebuchet`, `Browser2`, `Gallery2` or
  `Music` on LineageOS 22.2 broke Soong builds (missing
  `com_android_launcher3_flags_lib` and `Browser2` modules). Stock apps are
  handled by `vendor/orbo/Android.bp` overrides instead. `pack-apks.ps1`
  validates the manifest has one `vendor/orbo` project and zero remove-project
  entries.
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
- `build-gsi.sh` — one-pass Ubuntu 22.04/24.04 (Debian warns) x86_64 builder,
  with four fixes backported from the first real LineageOS 22.2 build:
  preflight checks Linux x86_64, disk (fails below 250 GiB free, or 200 GiB
  with `--skip-sync`; warns below 400 GiB), RAM (fails below 15 GiB `MemTotal`
  ~16 GB VM, warns below 30 GiB ~32 GB), commands `git repo python3 java(17+)
  zip curl bc bison flex gperf git-lfs` plus `libncurses5` (Ubuntu 24.04 has
  no `libncurses5` package; accepts `libncurses-dev`/`libncurses.so.6` with a
  warning), and all 8 staged APKs in `os/vendor-orbo/prebuilts/apk/`. Defaults
  to branch `lineage-22.2`, target
  `lineage_gsi_arm64-trunk_staging-userdebug` and product makefile
  `vendor/lineage/build/target/product/lineage_gsi_arm64.mk` (override with
  `--product-mk` / `ORBO_PRODUCT_MK`). Syncs shallow (`repo init --depth=1 -g
  default,-darwin,-x86,-riscv64,-notdefault`; `repo sync -c -j<jobs>
  --force-sync --no-clone-bundle --no-tags`), copies
  `local_manifests/orbo_treble.xml` to `.repo/local_manifests/` with only the
  placeholder `vendor/orbo` project/remote removed from the copy (no
  remove-project entries), and copies `os/vendor-orbo/` to `vendor/orbo/`.
  Resolves the target product makefile and idempotently appends `$(call
  inherit-product, vendor/orbo/orbo_gsi.mk)`. Runs `source build/envsetup.sh`,
  `lunch "<target>"`, `m systemimage`; computes `system.img` SHA-256 + byte
  size and writes the `orbo-os-image/v1` manifest with `OrboOsManifest gen`;
  signs with `CatalogTool sign` only when `--privkey` is given (otherwise
  prints the exact signing command); prints exact `orbo-installer
  verify`/`flash` commands and never flashes. Flags: `--work-dir`,
  `--orbo-dir`, `--branch`, `--target`, `--jobs`, `--pubkey`, `--privkey`,
  `--skip-sync` (plus optional manifest/product overrides). **Revised script
  is `bash -n`/help/argument/LF checked only; the v1-alpha build used these
  fixes on Azure.**
- `boot-arm64-qemu.ps1` — experimental free upstream `qemu-system-aarch64`
  TCG boot/verify harness for Windows (VirtIO block/gpu/keyboard/tablet/net,
  serial TCP console + `serial.log`, ADB host forward `5556 -> 5555`,
  isolated ADB server `15037`, `-Fresh` blank ext4 images via WSL, `-NoLaunch`
  / `-NoWait` / `-StopAfter`). The companion derived images live outside git in
  `E:\dev\orbo-arm64-vm` and are documented in the kit README. **Not yet a
  verified boot:** mapper loading, VINTF-stable allocator binder, `virtio_net`
  and ANGLE/SwiftShader RenderEngine startup work, but SurfaceFlinger still
  aborts because the stock ranchu composer3 HAL needs the emulator goldfish
  pipe; ADB policy route (`ip rule ... lookup main`) is also still to add.
- GitHub release packaging — `.github/workflows/release.yml` runs on `v*` tag
  push (or `workflow_dispatch` for an existing tag), builds source/kit archives
  plus SHA-256 sums and creates a GitHub release. The `v1-alpha`
  release has `system.img.gz`, `orbo-os.json`, `orbo-os.json.sig`,
  `orbo-os-public.pem`, `orbo-installer.exe` (Windows x64 1.0.0), the 8-APK
  zip and checksums uploaded separately; no image/signing keys in git.
- `README.md` — integration steps for the Linux builder (including
  `build-gsi.sh` flags, steps, real-build fixes and static-check status),
  offline release signing workflow, GitHub Releases/download/flash steps,
  experimental QEMU harness, decisions, caveats
  (`targetName`/overlayable and OverlayConfig static-overlay caveats,
  uncompressed dex fix + 0-warning APK validation, debug vs release-signed
  APKs) and the honest not-verified list.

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
  (colours/8dp radii; built into the v1-alpha image but never booted); no QS
  tiles, layout, font,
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
   checks + `aapt2` permission/overlay checks (originally 29/29 with 1
   packaging warning; after the 2026-12-31 dex fix **29/29, 0 warnings**).
   The kit was then included in the v1-alpha LineageOS 22.2 build (compiled by
   Soong into `system.img`, verified cryptographically; **never flashed or
   booted**). `orbo-os` links to it for 7b.
5. ✅ One-pass Linux GSI builder `os/vendor-orbo/build-gsi.sh` + README/PLAN
   update (`--work-dir`, `--orbo-dir`, `--branch`, `--target`, `--jobs`,
   `--pubkey`, `--privkey`, `--skip-sync`; preflight, shallow repo sync,
   local manifest + `vendor/orbo` copy, idempotent inherit-product line,
   `m systemimage`, `OrboOsManifest gen`, optional `CatalogTool sign`, exact
   `orbo-installer` verify/flash commands). Static checks: `bash -n`,
   `--help`, invalid argument exits (2), LF line endings, git mode 100755.
   The first real build (v1-alpha) ran on Azure with these fixes and produced
   a signed+verified manifest/image; the revised script itself was not run
   end-to-end on Linux and **nothing has been flashed or booted**.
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
8. 7b: first LineageOS 22.2 (`lineage_gsi_arm64`) build done on a temporary
   Azure Ubuntu 24.04 VM — release-signed APKs staged, `system.img` built,
   manifest signed with the offline development key and verified with
   `orbo-installer` (exit 0); published as the `v1-alpha` GitHub release
   through `.github/workflows/release.yml` (source/kit bundles) plus separately
   uploaded image/manifest/signature/public key/installer/APK assets.
   **Remaining:** complete the experimental QEMU composer3 HWC + ADB policy
   route so the software-emulated boot evidence passes, flash/boot on an
   unlocked test device, re-run the 7a validation matrix on the booted image,
   switch to the production key ceremony and production HTTPS distribution.
   Four real-build fixes are backported to the repo (stored launcher dex, no
   remove-project entries, `lineage_gsi_arm64` target/product-mk + `git-lfs`,
   200 GiB `--skip-sync` gate).

## Out of scope (7a / v1)

- Custom kernel or vendor modifications, device trees, an OTA update system,
  MicroG/GMS, production key ceremony (pending), production HTTPS image
  hosting (the alpha `v1-alpha` GitHub release uses local development keys
  and is not the final hosting ceremony), non-arm64 targets.

## Verified / not verified

**Verified (2026-12-29):** the validation kit (`os/OrboOsManifest.java`) on
the 4,096-byte test image with a throwaway key — `gen` + `CatalogTool sign` +
`check` against `orbo-installer` 1.0.0 release: 51/51 checks, including the
negative cases above. Links/status in `ECOSYSTEM.md` and `README.md`.

**Verified (2026-12-31, real build):** LineageOS 22.2
(`lineage_gsi_arm64-trunk_staging-userdebug`) built on Azure Ubuntu 24.04
produced `system.img` of **2,454,011,904 bytes**, SHA-256
`9f3d0a9872aea65f64ef4790ea8a66115ef8c881990e07661609c7d70c0025e8`
(compressed `system.img.gz` 1,233,770,889 bytes). `CatalogTool sign` with the
offline P-256 key produced `orbo-os.json.sig` (96 bytes); `orbo-installer
verify --manifest ... --sig ... --pubkey os/vendor-orbo/keys/orbo-os-public.pem
--image .../system.img` exited 0 with `Manifest signature OK (ECDSA P-256 /
SHA-256)` and `Image OK`. Built with release-signed APKs staged by the
packaging fix below. **Published as the `v1-alpha` GitHub release** with
`system.img.gz`, manifest, signature, public key, Windows `orbo-installer.exe`
1.0.0, the 8-APK zip and checksums attached outside git; `.github/workflows/
release.yml` publishes source/kit archives on `v*` tags. **Not flashed or
booted on physical hardware**; the experimental upstream QEMU TCG harness is
not yet a completed boot (see below). No real `fastboot` run. Local originals
stay outside git in `E:\dev\orbo-releases\v1-alpha\`.

**Verified (2026-12-31, Windows dev machine, release APKs):** after adding
`packaging.dex.useLegacyPackaging = false` to `app/build.gradle.kts`,
`pack-apks.ps1 -Variant release -Offline` rebuilt/staged all 8 APKs and
reported **29/29 checks passed, 0 warnings** (rechecked with `-CheckOnly`).
`OrboLauncher.apk` stores `classes.dex` (14,142,848 bytes) and `classes2.dex`
(7,519,796 bytes) uncompressed; all 8 pass `apksigner verify` with the
release certificate matching the keystore and the `aapt2` permission policy.
`local_manifests/orbo_treble.xml` has one `vendor/orbo` project and zero
`remove-project` entries.

**Earlier verification (2026-12-30, static only):** `os/vendor-orbo/pack-apks.ps1`
(`-SkipBuild`, `-CheckOnly`, and the full `-Offline` Gradle build path) passed
29/29 checks on Windows with 1 warning (fixed 2026-12-31 above):
`aapt2 dump permissions` confirms
`INTERNET` only on `OrboStore` and `OrboLink` (and the expected non-INTERNET
permission sets), `zipalign`/`apksigner`/stored JNI checks pass on all 8
debug APKs, both RRO manifests/resources compile+link in isolation with
`aapt2` against the SDK `android.jar` (`overlay: targetPackage='android'` and
`'com.android.systemui'`, `priority='800'`, `isStatic='true'`), and the BP/
MK/XML/local-manifest static checks pass. The warning was the privileged
launcher's compressed `.dex` entries (fixed 2026-12-31 by storing dex
uncompressed; the real build rejected them).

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
-Offline` passed 29/29 checks with 1 warning (launcher 2 compressed `.dex`;
fixed 2026-12-31, now 0 warnings);
all 8 staged release APKs pass `apksigner verify --verbose --print-certs`
(cert SHA-256
`DB:04:91:E8:58:F7:8A:CD:F9:87:9D:5C:09:CC:D3:B4:57:07:BF:ED:E3:07:3E:5E:76:3C:F9:15:1A:AD:50:0C`,
equal to the keystore certificate; v2 scheme) and `aapt2 dump permissions`.
Manifest round-trip with the generated PEM keys passed: `CatalogTool sign`,
`OrboOsManifest gen`/`check`, `orbo-installer verify` (exit 0). These are
local development keys, not the production key ceremony.

**Verified (2026-12-30/31, static only):** revised `os/vendor-orbo/build-gsi.sh`
passes `bash -n` under Git Bash on Windows, `--help` exits 0 with the new
defaults/`git-lfs`/200 GiB `--skip-sync` gate, and the file is LF-only (0 CR
bytes) with git mode `100755`. **The revised script itself was not run
end-to-end on Linux:** the v1-alpha image was built on Azure with the
backported fixes, but no `repo init`/`repo sync`, `lunch`, Soong,
`m systemimage`, manifest generation/signing, `orbo-installer` verification
or flash has been executed *through this revised script*.

**Not verified (do not claim):** any GSI flash or boot on physical hardware,
any completed GSI boot in the experimental upstream QEMU TCG harness, any real
`fastboot` interaction, unlock/rollback, fastbootd/dynamic partitions, A/B
slots, Orbo apps running on a GSI/LineageOS, RRO enablement/idmap mapping or
default Home/app overrides at runtime, production signing key ceremony/custody,
production HTTPS hosting, AVB signing. The v1-alpha image and its manifest are
cryptographically verified and downloadable from the `v1-alpha` GitHub
release (local development keys); runtime behavior on a booted image is
still unverified. The QEMU harness reaches ANGLE/SwiftShader RenderEngine
startup, but SurfaceFlinger aborts on the stock ranchu composer3 HAL's missing
goldfish pipe and no Home/overlay/screenshot checks have passed. No Quick
Settings theming is implemented or seen live. The validation kit has not been
run with the production public key.
