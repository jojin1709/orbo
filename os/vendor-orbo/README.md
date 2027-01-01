# Orbo OS Stage 7b - `vendor/orbo` integration kit

**Status (2026-12-31; hardening update 2027-01-01): first real LineageOS 22.2 (`lineage_gsi_arm64`) GSI
built, cryptographically verified and published as the `v1-alpha` GitHub
release — not flashed or booted on physical hardware. The default target is
a `userdebug` developer/testing build (root over ADB possible; local
development keys; not for daily/secure use) — see the flash section below.
The 2027-01-01 hardening on `master` (no privileged apps/launcher overrides,
QEMU ADB bound to loopback, `build-gsi.sh` developer-build labeling) is
**not** in the shipped v1-alpha binaries; rebuild before use.** This
directory is the AOSP/LineageOS overlay layer for Stage 7b: the eight Orbo
apps as prebuilt imports, a GSI product makefile snippet, two static theme
RROs, a sample local manifest, a one-pass Ubuntu/Debian builder
(`build-gsi.sh`), an offline release key helper (`init-release-keys.ps1`) and
an experimental arm64 QEMU boot harness (`boot-arm64-qemu.ps1`).
The first v1-alpha `system.img` (2,454,011,904 bytes, SHA-256
`9f3d0a9872aea65f64ef4790ea8a66115ef8c881990e07661609c7d70c0025e8`) was built
on a temporary Azure Ubuntu 24.04 VM from `lineage-22.2` target
`lineage_gsi_arm64-trunk_staging-userdebug`; its offline-signed `orbo-os.json`
passed `orbo-installer verify` (exit 0). Four real-build fixes are backported
here (launcher dex stored uncompressed, no broken `remove-project` entries,
`lineage_gsi_arm64` target/product-mk defaults + `git-lfs` preflight, 200 GiB
`--skip-sync` disk gate). **No image has been flashed or booted on real
hardware, and no Quick Settings theme has been seen live.** The upstream
`qemu-system-aarch64` (TCG) harness is experimental: it reaches ANGLE/
SwiftShader RenderEngine startup, but SurfaceFlinger still aborts on the
stock ranchu HWC's goldfish-pipe dependency and the default Home/overlay
evidence has not been captured yet. The revised `build-gsi.sh` itself is
`bash -n`/usage/line-ending checked only on Windows; Windows static, `aapt2`
and signed-release checks pass 29/29 with 0 warnings (see
[Verification](#verification)).

The kit lives in the main [`orbo`](https://github.com/jojin1709/orbo)
repository at `os/vendor-orbo/`. Its former sibling `orbo-os` repo (Stage 7a
layer scripts + runbook) was deleted by the owner and is no longer online;
the 7b kit here is the shipped source.

## Contents

```text
os/vendor-orbo/
  Android.bp                         8 android_app_import + 2 runtime_resource_overlay modules
  orbo_gsi.mk                        PRODUCT_PACKAGES, ro.orbo.os.variant, ro.orbo.version
  overlay/OrboThemeOverlay/          static RRO for framework (target: android)
    AndroidManifest.xml              isStatic=true, priority=800, hasCode=false
    res/values/colors.xml            light tokens (#F5F3EE / #000000 / #FF6B57)
    res/values-night/colors.xml      dark tokens (#000000 / #F5F3EE / #FF6B57)
    res/values/dimens.xml            8dp dialog/corner radius overrides
    res/values/strings.xml           overlay label
  overlay/OrboSystemUiOverlay/       static RRO for SystemUI (target: com.android.systemui)
    AndroidManifest.xml              isStatic=true, priority=800, hasCode=false
    res/values/colors.xml            light SystemUI shell colour (#F5F3EE)
    res/values-night/colors.xml      dark SystemUI shell colour (#000000)
    res/values/dimens.xml            8dp QS/notification/sheet/dialog radii
    res/values/strings.xml           overlay label
  local_manifests/orbo_treble.xml    sample local manifest (vendor/orbo project, no remove-project)
  pack-apks.ps1                      build/stage APKs + privacy and static validation
  init-release-keys.ps1              creates offline release keys in E:\dev\orbo-keys (private keys never in git)
  keys/orbo-os-public.pem            public ECDSA P-256 key copied from E:\dev\orbo-keys (safe to commit)
  build-gsi.sh                       one-pass Linux GSI builder + manifest/sign wrapper (real-build fixes backported)
  boot-arm64-qemu.ps1                experimental free arm64 QEMU (TCG) boot/verify harness (not yet fully booting; see below)
  prebuilts/apk/.gitkeep             APKs are generated here and git-ignored
  .gitignore                         ignores prebuilts/apk/*.apk
  README.md                          this file
```

## Verification

Run on Windows (PowerShell 5.1, `aapt2`/`zipalign`/`apksigner` from the
`E:\dev\android-sdk` build-tools, `android.jar` from the SDK platform):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File E:\orbo\os\vendor-orbo\pack-apks.ps1 -SkipBuild
powershell -NoProfile -ExecutionPolicy Bypass -File E:\orbo\os\vendor-orbo\pack-apks.ps1 -CheckOnly
```

`-SkipBuild` reuses the Gradle debug APK outputs, copies them to
`prebuilts/apk/`, then validates. `-CheckOnly` validates the already staged
APKs without building or copying. Without either switch the script builds all
eight debug modules first (`:app:assembleDebug :notes:assembleDebug
:files:assembleDebug :gallery:assembleDebug :dialer:assembleDebug
:messages:assembleDebug :store:assembleDebug :link:assembleDebug`) and then
stages and validates. `-Variant release` uses the optional offline release
signing config (see [Offline release signing](#offline-release-signing)): with
`ORBO_KEYSTORE_PATH` and `ORBO_KEYSTORE_PASS` set it builds and stages signed
`*-release.apk` outputs. With both variables unset, release builds stay
unsigned (so CI/contributors can still compile) and `-Variant release` refuses
to stage a `*-release-unsigned.apk`.

**Result after the dex-packaging fix (2026-12-31, release, offline on
Windows):** `pack-apks.ps1 -Variant release -Offline` rebuilt and staged all
8 APKs and returned **29/29 checks passed, 0 failed, 0 warnings**. The
then-privileged launcher's `classes.dex` and `classes2.dex` are stored
uncompressed (`compressed == uncompressed length`); all 8 APKs keep the
release certificate matching the keystore and pass `apksigner verify`.
`pack-apks.ps1 -Variant release -CheckOnly` confirms the same summary.

**Earlier debug result (2026-12-30):** 29/29 checks passed with 1 warning
(the then-privileged launcher had compressed `.dex` entries before the
`packaging.dex.useLegacyPackaging = false` fix - see
[APK packaging caveats](#apk-packaging-caveats)). The default path was also
run (`pack-apks.ps1 -Offline`): Gradle reported `BUILD SUCCESSFUL` (tasks
up-to-date at the time), re-staged all 8 APKs and returned the same 29/29
result.

**Release signing result (2026-12-30, offline on Windows):**
`init-release-keys.ps1` created `E:\dev\orbo-keys\orbo-release.p12`
(PKCS12, alias `orbo-release`, RSA 4096, SHA256withRSA, 10000 days) plus the
ECDSA P-256 `orbo-os-private.pem` / `orbo-os-public.pem` pair and copied only
the public key to `os/vendor-orbo/keys/orbo-os-public.pem` (SPKI SHA-256
`AA:42:6C:F0:8E:AB:97:12:75:F0:95:EA:F8:AB:4F:0C:8A:A3:A2:A9:65:BF:E7:27:25:C6:EC:AD:14:E1:E5:5E`).
`pack-apks.ps1 -Variant release -Offline` (with `ORBO_KEYSTORE_PATH` and
`ORBO_KEYSTORE_PASS` set in the process) built all 8 modules, staged the 8
`*-release.apk` outputs and returned 29/29 checks, 1 warning (the launcher
had 2 compressed `.dex` entries; fixed on 2026-12-31 - see the result
above). All 8 staged APKs pass `apksigner verify
--verbose --print-certs` (v2 scheme; certificate SHA-256
`DB:04:91:E8:58:F7:8A:CD:F9:87:9D:5C:09:CC:D3:B4:57:07:BF:ED:E3:07:3E:5E:76:3C:F9:15:1A:AD:50:0C`,
matching the keystore) and `aapt2 dump permissions`. A manifest round-trip with
the generated PEM keys also passed: `CatalogTool sign`, `OrboOsManifest gen`
and `check`, and `orbo-installer verify` (all exit 0).
With the env vars unset, `:app:assembleRelease --offline` produced
`app-release-unsigned.apk`, `:app:assembleDebug --offline` succeeded, and
setting only one env var fails with an explicit message. These are local
development keys, not the production key ceremony.

### Real v1-alpha GSI build (2026-12-31, Azure Ubuntu 24.04)

The first actual LineageOS build ran on a temporary Azure Ubuntu 24.04 VM
from `lineage-22.2`, target `lineage_gsi_arm64-trunk_staging-userdebug`,
using release-signed Orbo APKs. It exposed four issues that are now fixed in
this repo:

- `OrboLauncher` (then a privileged prebuilt; no longer privileged — see
  [App replacement decisions](#app-replacement-decisions)) had compressed
  `.dex` entries, which
  Soong rejects; `app/build.gradle.kts` now sets `packaging.dex.useLegacyPackaging = false`.
- The four `remove-project` entries broke `lineage-22.2` Soong builds
  (missing `com_android_launcher3_flags_lib` and `Browser2` modules); they
  were removed from `local_manifests/orbo_treble.xml`.
- `git-lfs` was missing, leaving 130-byte LFS pointer files for
  `external/chromium-webview`; it is now a preflight requirement.
- Incremental resumes need `--skip-sync` to pass a lower disk gate; the
  fresh-sync gate stays 250 GiB and `--skip-sync` lowers it to 200 GiB.

Built image: `system.img` **2,454,011,904 bytes**, SHA-256
`9f3d0a9872aea65f64ef4790ea8a66115ef8c881990e07661609c7d70c0025e8`.
`CatalogTool sign` with the local offline ECDSA P-256 key produced
`orbo-os.json.sig`; `orbo-installer verify --manifest ... --sig ... --pubkey
os/vendor-orbo/keys/orbo-os-public.pem --image .../system.img` exited 0 with
`Manifest signature OK` and `Image OK`. **The image has not been flashed or
booted on hardware or an emulator.** The keys are local development keys,
not a production ceremony; image/manifest files stay outside git.

### `build-gsi.sh` static checks (Windows Git Bash only)

The revised script (real-build fixes backported) was checked on 2026-12-31
from Git Bash on Windows:

- `bash -n os/vendor-orbo/build-gsi.sh` exits 0;
- `build-gsi.sh --help` exits 0 and prints usage with the new defaults,
  `git-lfs` and the 200 GiB `--skip-sync` gate;
- the file is LF-only (0 CR bytes) and git records it as mode `100755`.

This is static validation of the revised script. The v1-alpha image was
built on Azure with these fixes, but **this revised script itself has not
been run end-to-end on Linux**, and it never flashes a device.

### `aapt2 dump permissions` result (only Store and Link have `INTERNET`)

| App (staged APK) | Package | `INTERNET` | `android.permission.*` declared |
| :--- | :--- | :--- | :--- |
| `OrboLauncher.apk` | `org.orbo.launcher` | no | none |
| `OrboNotes.apk` | `org.orbo.notes` | no | none |
| `OrboFiles.apk` | `org.orbo.files` | no | none |
| `OrboGallery.apk` | `org.orbo.gallery` | no | `READ_EXTERNAL_STORAGE` (maxSdkVersion 32), `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO` |
| `OrboDialer.apk` | `org.orbo.dialer` | no | `READ_CALL_LOG`, `READ_CONTACTS` |
| `OrboMessages.apk` | `org.orbo.messages` | no | `READ_SMS` |
| `OrboStore.apk` | `org.orbo.store` | **yes** | `INTERNET`, `REQUEST_INSTALL_PACKAGES` |
| `OrboLink.apk` | `org.orbo.link` | **yes** | `INTERNET` |

Each APK also declares its AndroidX auto-generated
`<package>.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`; that is not an
`android.permission.*` grant. The script fails if any app's `android.*`
permission set differs from this table or if `INTERNET` appears on any app
other than Store and Link.

### Other checks performed by `pack-apks.ps1`

- `zipalign -c -p 4` and `apksigner verify` pass on all 8 staged APKs;
  `lib/*.so` entries are stored uncompressed.
- Overlay XML files parse; both manifests have one `<overlay>`, `isStatic=true`,
  `priority=800`, `hasCode=false`, and the expected `package`, `targetPackage`.
- `aapt2 compile` + `aapt2 link --no-resource-deduping --no-resource-removal`
  succeed for both overlay directories against the SDK `android.jar`; the
  linked APK badging reports `overlay: targetPackage='android' priority='800'
  isStatic='true'` and `overlay: targetPackage='com.android.systemui'
  priority='800' isStatic='true'`. This validates the packages in isolation;
  it is **not** a Soong build or a runtime overlay test.
- Token checks: light background/surface `#F5F3EE`, dark background/surface
  `#000000`, accent `#FF6B57`, every colour literal is 6-digit hex, and all 11
  dimension overrides are `8dp`.
- `Android.bp` has 8 `android_app_import` blocks with `presigned: true`,
  `preprocessed: true`, `dex_preopt` disabled and no `certificate` override;
  **no app is privileged and the launcher declares no overrides** (the stock
  Launcher/Recents stays; see [App replacement decisions](#app-replacement-decisions));
  gallery overrides `Gallery2`, `Glimpse`;
  no Dialer, Messaging or DocumentsUI override; 2 product
  `runtime_resource_overlay` modules. `pack-apks.ps1` asserts both properties.
- `orbo_gsi.mk` lists all 8 apps + 2 overlays, sets
  `ro.orbo.os.variant=$(ORBO_OS_VARIANT)` (default `gsi`) and
  `ro.orbo.version=$(ORBO_VERSION)` (default `1.0`), and has no active
  `PRODUCT_ARTIFACT_PATH_REQUIREMENT_ALLOWED_LIST` entries.
- `local_manifests/orbo_treble.xml` has the `vendor/orbo` project and **no**
  `remove-project` entries (removing Trebuchet/Browser2/Gallery2/Music broke
  `lineage-22.2` Soong builds).

## GitHub Releases and the `v1-alpha` download

Pushing a version tag (`v*`) triggers
[`.github/workflows/release.yml`](../../.github/workflows/release.yml), which
checks out the tagged commit, builds a source archive and a `vendor-orbo` kit
archive, writes their SHA-256 checksums and creates (or updates) a GitHub
**release** for the tag. The workflow can also be started manually with an
existing tag (`workflow_dispatch`). It never builds or signs the huge GSI and
never has access to the offline signing keys.

The prebuilt v1-alpha files live **outside git** (GitHub's 2 GB per-asset limit
is why the raw 2.45 GB image is not uploaded) and are attached to the
`v1-alpha` release:

| Asset | Purpose |
| :--- | :--- |
| `system.img.gz` | gzip of the 2,454,011,904-byte arm64 GSI (`system.img`) |
| `orbo-os.json` | signed `orbo-os-image/v1` manifest |
| `orbo-os.json.sig` | detached ECDSA P-256 signature (96 bytes) |
| `orbo-os-public.pem` | public verification key (same as `keys/orbo-os-public.pem`) |
| `orbo-installer.exe` | Windows x64 `orbo-installer` 1.0.0 (verify/flash helper) |
| `orbo-v1-alpha-apks.zip` | the 8 release-signed Orbo APKs for optional sideloading |
| `SHA256SUMS-images-v1-alpha.txt` | checksums for the image/assets above |
| `orbo-os-1-alpha-source.tar.gz`, `orbo-vendor-orbo-1-alpha.zip`, `SHA256SUMS-1-alpha.txt` | source/kit bundles created by the tag workflow |

Download page: <https://github.com/jojin1709/orbo/releases/tag/v1-alpha>.

### Verify and flash v1-alpha (test devices only)

These are **alpha artifacts signed with local development keys**, and the
image is a `userdebug` **developer/testing build** (root over ADB is
possible; do not use it as a daily or security-sensitive device). They have
not been flashed or booted on physical hardware. Before flashing: **back up
your data and save your stock firmware**, use only an unlocked spare Treble
arm64 test device (never your daily phone), and keep a stock restore path.
Flashing replaces `system` and may require a data wipe (`fastboot -w` — the
installer does not run it); bootloader/AVB (`vbmeta`) state and fastbootd
mode vary by device, and dynamic-partition devices may need
`adb reboot fastboot` first. On Windows (with the downloaded files in
one folder; the new installer defaults to the pinned release key, so
`--pubkey` below is optional/for explicitness):

```powershell
# 1. Decompress system.img.gz with 7-Zip/gzip; system.img must be 2,454,011,904 bytes.
#    Expected SHA-256: 9f3d0a9872aea65f64ef4790ea8a66115ef8c881990e07661609c7d70c0025e8
.\orbo-installer.exe verify --manifest .\orbo-os.json --sig .\orbo-os.json.sig `
    --pubkey .\orbo-os-public.pem --image .\system.img

# 2. With the device unlocked and in fastboot mode, flash (typed FLASH confirmation):
#    The v1-alpha manifest is generic (products: []), so the current installer
#    requires an explicit --product matching `fastboot getvar product`:
.\orbo-installer.exe flash --image .\system.img --manifest .\orbo-os.json `
    --sig .\orbo-os.json.sig --pubkey .\orbo-os-public.pem `
    --product <device-product> --reboot
```

`orbo-installer flash` runs an offline `fastboot flash system`; it never
unlocks, wipes or erases, and it refuses an image whose signature/hash fails.
A generic manifest (`products: []`) is not tied to a device model — check the
GSI/partition compatibility of your test device first (and pass the matching
`--product` as above). The zip of APKs is
optional; the apps are already inside `system.img`.

## arm64 QEMU software-emulation harness (experimental)

`boot-arm64-qemu.ps1` is a Windows PowerShell 5.1 harness for booting the
v1-alpha GSI under free upstream `qemu-system-aarch64` in software TCG mode
(no paid emulator, KVM or physical device required). It launches QEMU with
`-M virt -cpu cortex-a72 -accel tcg,thread=multi`, VirtIO block devices for
`system`, derived `vendor`, `userdata` and `metadata`, a serial console
(TCP `127.0.0.1:<SerialPort>`, default `15557`, and `serial.log`) and a user
network host forward bound to **loopback only** (`127.0.0.1:5556` -> guest
ADB TCP `5555`; never exposed to the LAN — the guest is a root-capable
developer build). An isolated
ADB server (default port `15037`) is used so the user's normal ADB devices
(including unrelated emulators/phones) are not touched.

**Current status: experimental, not a verified boot.** The harness work so far
fixed a `mapper.orbo.so` symbol dependency, marked the custom AIDL allocator
v1/v2 binder as VINTF-stable so composer/SystemUI can call it, and got
SurfaceFlinger to load the mapper and initialize ANGLE/SwiftShader RenderEngine
(`OpenGL ES 3.2.0`). Two blockers remain before `sys.boot_completed=1`,
default Home, overlay and screenshot evidence can be captured:

- the stock ranchu HWC (`composer3-service.ranchu`) requires the emulator
  goldfish pipe / vsock host connection to discover a display, which upstream
  QEMU does not provide; SurfaceFlinger aborts with
  `Can't create AidlComposerClient, fallback to HIDL` (a minimal AIDL
  composer3 HWC stub is the next step);
- the guest needs a policy-routing rule (`ip rule add pref 1 from all lookup
  main`) for Android's unmarked host-forward replies to reach `10.0.2.15`;
  `virtio_net.ko` + `net_failover.ko` + `failover.ko` were added to the
  ramdisk and `eth0` comes up with `10.0.2.15/24`.

Usage once the companion images in `%ORBO_ARM64_VM%` (default
`E:\dev\orbo-arm64-vm`) exist:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\boot-arm64-qemu.ps1 -Fresh
# -NoLaunch verifies an already-running VM; -NoWait starts QEMU and returns;
# -StopAfter stops the harness QEMU after verification.
```

The script expects these **uncommitted companion images** (built locally from
the AOSP `android-35/default/arm64-v8a` SDK image plus the v1-alpha GSI; no
binaries/images are committed):

- `system-boot.img` — copy of the v1-alpha `system.img`.
- `kernel-Image` — gunzipped AOSP SDK `kernel-ranchu` (Linux 6.6.30 arm64).
- `ramdisk-orbo.cpio` — uncompressed stock AOSP arm64 ramdisk plus
  `first_stage_ramdisk/fstab.ranchu` (raw ext4 `vda`–`vdd`), `/adbkey.pub`
  and VirtIO modules (including `virtio_net`/`failover`/`net_failover`).
- `vendor-boot.img` — 512 MiB ext4 derived from the AOSP SDK vendor image with
  the Orbo graphics runtime: raw `fstab.ranchu`, `orbo-qemu.rc`,
  `orbo-gralloc.rc`, `orbo-graphics.xml`, AIDL allocator V2
  (`android.hardware.graphics.allocator-service.orbo`) and
  `mapper.orbo.so` (memfd-backed Gralloc5 for SwiftShader/ANGLE),
  `vulkan.swiftshader.so`, `vendor_service_contexts`, vendor `build.prop` and
  the embedded ADB public key; goldfish-only vendor services are overridden
  with `/system/bin/true`.
- `userdata.img` (2 GiB) and `metadata.img` (16 MiB) — blank ext4 images;
  `-Fresh` recreates both via WSL (`Ubuntu-24.04`, `/sbin/mke2fs`).
- `adb-home\adbkey` and `adbkey.pub` — local ADB key pair; the public key must
  match `/vendor/etc/orbo-adbkey.pub` in `vendor-boot.img`.

The harness verification path collects `getprop`, HOME resolution
(`cmd package resolve-activity --brief -a android.intent.action.MAIN -c
android.intent.category.HOME`), `cmd overlay list`, `pm list packages` and a
PNG screenshot to `E:\dev\temp\orbo-gsi-arm64-boot.png`, writing a report to
`E:\dev\temp\orbo-gsi-arm64-boot-report.txt`. It must not be described as
proving hardware or emulator boot until that report shows all checks PASS.
Known caveats: TCG boot is very slow (roughly 10 minutes to SurfaceFlinger on
a desktop CPU), SELinux is permissive because debugfs-added vendor files are
unlabeled (the custom allocator runs in the `init` domain), and the upstream
`virt` machine has no goldfish devices.

## Offline release signing (free, no network)

Everything needed is free and already local: JDK `keytool`/`java`, Gradle,
Android build-tools (`apksigner`, `zipalign`, `aapt2`), `CatalogTool.java` and
`orbo-installer`. No CA, paid signing service or network access is required.

### Keys (strictly outside the repository)

`init-release-keys.ps1` writes only under `E:\dev\orbo-keys\` (never inside
`E:\orbo` or `E:\dev\orbo-os`):

| File | Contents | Commit? |
| :--- | :--- | :--- |
| `E:\dev\orbo-keys\orbo-release.p12` | PKCS12 keystore, alias `orbo-release`, RSA 4096, SHA256withRSA, validity 10000 days (APK signing) | **No** |
| `E:\dev\orbo-keys\orbo-os-private.pem` | ECDSA P-256 PKCS#8 private key (`BEGIN PRIVATE KEY`, manifest signing via `CatalogTool`) | **No** |
| `E:\dev\orbo-keys\orbo-os-public.pem` | ECDSA P-256 SPKI public key (`BEGIN PUBLIC KEY`, `orbo-installer --pubkey`) | Public copy only |
| `os/vendor-orbo/keys/orbo-os-public.pem` | Public key copy made by the script | Yes |

The root `.gitignore` defensively ignores `*.jks`, `*.keystore`, `*.p12`,
`*.pfx`, `*.key`, `*-private.pem`, `*-private.der` and `orbo-keys/`.

Create the keys:

```powershell
# Either set a password for the current process (or CI secret store), or omit it
# and the script prompts twice with Read-Host -AsSecureString:
$env:ORBO_KEYSTORE_PASS = '<choose a password, min 6 chars - never commit it>'
powershell -NoProfile -ExecutionPolicy Bypass -File E:\orbo\os\vendor-orbo\init-release-keys.ps1
```

- The ECDSA keypair is generated with Java `KeyPairGenerator` (`secp256r1`) via
  `CatalogTool genkey ... .pem`; the script copies only `orbo-os-public.pem`
  into `os/vendor-orbo/keys/` and prints its SPKI DER SHA-256 fingerprint.
- The password is never written, printed or passed as a command-line value:
  `keytool` reads it through `-storepass:env ORBO_KEYSTORE_PASS`.
- Existing key files are never overwritten without `-Force`; rotation with
  `-Force` changes the signing identity and breaks update/signature continuity
  for anything signed with the old keys.

### Build and stage signed release APKs

```powershell
$env:ORBO_KEYSTORE_PATH = 'E:\dev\orbo-keys\orbo-release.p12'
$env:ORBO_KEYSTORE_PASS = '<your password>'
powershell -NoProfile -ExecutionPolicy Bypass -File E:\orbo\os\vendor-orbo\pack-apks.ps1 -Variant release -Offline
```

- The root `build.gradle.kts` applies a release signing config to every
  `com.android.application` module only when **both** env vars are set.
  Defaults: alias `orbo-release` (override with optional `ORBO_KEY_ALIAS`),
  key password = keystore password (override with optional `ORBO_KEY_PASSWORD`).
- With **neither** variable set, release builds stay unsigned (compile/CI
  friendly) and debug builds keep the standard debug signing config. With only
  one variable set, Gradle fails configuration with an explicit message.
  `pack-apks.ps1 -Variant release` refuses a `*-release-unsigned.apk` instead
  of staging it.
- `-Offline` uses the local Gradle cache; if a dependency is missing on a new
  machine, run the Gradle dependency warm-up once with network (not a signing
  requirement).

Manifest signing and verification with the same keypair:

```powershell
java tools/catalog/CatalogTool.java sign --catalog <manifest.json> `
    --key E:\dev\orbo-keys\orbo-os-private.pem --out <manifest.json>.sig
orbo-installer verify --manifest <manifest.json> --sig <manifest.json>.sig `
    --pubkey E:\orbo\os\vendor-orbo\keys\orbo-os-public.pem --image <system.img>
```

`CatalogTool` accepts unencrypted PKCS#8 PEM or raw DER (`genkey` writes PEM
when the output name ends in `.pem`, otherwise DER); `orbo-installer --pubkey`
accepts the SPKI PEM in `orbo-os-public.pem`. `build-gsi.sh --pubkey ...`
`--privkey ...` can use the same public/private files. The generated local
keys are development keys; replace the committed public key during the
production key ceremony.

## Using the kit on the Linux builder (Stage 7b)

The first real LineageOS 22.2 build (v1-alpha) ran on a temporary Azure
Ubuntu 24.04 VM; see [Real v1-alpha GSI build](#real-v1-alpha-gsi-build-2026-12-31-azure-ubuntu-2404).
The one-pass script
[`build-gsi.sh`](#one-pass-builder-build-gsish-real-build-fixes-backported)
has the four fixes backported from that build and automates manual steps 1,
3 and 4 below (including copying the already-staged APKs) and adds
SHA-256/size manifest packaging plus optional signing; manual step 2
(staging the APKs) is still a prerequisite. The revised script itself has
only been static-checked; the manual steps are kept for reference and
troubleshooting.

### One-pass builder: `build-gsi.sh` (real-build fixes backported)

Run on an Ubuntu 22.04/24.04 x86_64 host with the eight APKs already staged in
`os/vendor-orbo/prebuilts/apk/` (see manual step 2 below):

```bash
bash os/vendor-orbo/build-gsi.sh \
  --work-dir "$HOME/orbo-os-build" \
  --orbo-dir "$PWD" \
  --branch lineage-22.2 \
  --target lineage_gsi_arm64-trunk_staging-userdebug \
  --jobs "$(nproc)" \
  --pubkey /path/to/orbo-os-public.pem
# optional, signs orbo-os.json -> orbo-os.json.sig:
#   --privkey /path/to/orbo-os-private.pem
```

Without `--privkey` the manifest is left unsigned and the exact
`CatalogTool.java sign` command is printed.

Flags (run `build-gsi.sh --help` for the full list):

| Flag | Meaning / default |
| :--- | :--- |
| `--work-dir DIR` | Build tree and output root; default `$HOME/orbo-os-build` (`ORBO_WORK_DIR`); created if missing. |
| `--orbo-dir DIR` | Main orbo checkout holding `os/vendor-orbo`, `os/OrboOsManifest.java` and `tools/catalog/CatalogTool.java`; default the checkout the script lives in (`ORBO_DIR`). |
| `--branch BRANCH` | Manifest branch; default `lineage-22.2` (`ORBO_BRANCH`). |
| `--target TARGET` | Three-part lunch combo `<product>-<release>-<variant>`; default `lineage_gsi_arm64-trunk_staging-userdebug` (`ORBO_TARGET`). |
| `--jobs N`, `-j N` | Parallel jobs; default `nproc` (`ORBO_JOBS`). |
| `--pubkey FILE` | ECDSA P-256 public key file (PEM/DER/base64/SEC1) placed in the printed `orbo-installer verify`/`flash` commands. |
| `--privkey FILE` | Sign `orbo-os.json` with `CatalogTool.java sign` using an unencrypted PKCS#8 ECDSA P-256 key (PEM or DER). Omit for an unsigned manifest plus the exact signing command. |
| `--skip-sync` | Reuse a tree already synced in `--work-dir`: skip `repo init`/`repo sync` (lowers the free-disk gate from 250 GiB to 200 GiB), but still reinstall the local manifest (if `.repo` exists), copy the kit, inject the inherit line, build and package. |
| `--manifest-url`, `--product-mk`, `--out-dir`, `--name`, `--version`, `--product`, `--image-url`, `--notes` | Optional overrides: manifest repo (default `https://github.com/LineageOS/android.git`), target product makefile (default `vendor/lineage/build/target/product/lineage_gsi_arm64.mk`, env `ORBO_PRODUCT_MK`), output directory (default `<work-dir>/orbo-out`), manifest name/version (default `Orbo OS GSI` / `1.0`), fastboot product allowlist (repeatable; omit for a generic image), image URL and notes. |

What it does:

1. **Preflight (fails early):** Linux x86_64 (warns if not Ubuntu 22.04/24.04);
   free disk on `--work-dir` - fails below 250 GiB (200 GiB with
   `--skip-sync`), warns below 400 GiB; RAM - fails below 15 GiB `MemTotal`
   (~16 GB VM), warns below 30 GiB (~32 GB); commands `git repo python3 java
   zip curl bc bison flex gperf git-lfs` with Java 17 or newer; `libncurses5`
   (Ubuntu 24.04 does not package `libncurses5`, so `libncurses-dev` or
   `libncurses.so.6` is accepted there with a warning); and all 8 staged APKs
   present in `<orbo-dir>/os/vendor-orbo/prebuilts/apk/`.
2. **Sync:** runs `repo init -u <manifest-url> -b <branch> --depth=1 -g
   default,-darwin,-x86,-riscv64,-notdefault`, copies
   `local_manifests/orbo_treble.xml` to
   `.repo/local_manifests/orbo_treble.xml` and removes only the placeholder
   `vendor/orbo` `<project>` (and its unused `orbo` remote) from that copy
   (the manifest has no `remove-project` entries); then runs `repo sync -c
   -j<jobs> --force-sync --no-clone-bundle --no-tags`.
3. **Install kit:** copies `os/vendor-orbo/` (including the staged APKs) to
   `vendor/orbo/` in the tree.
4. **Inherit line:** resolves the target product makefile (`--product-mk` /
   `ORBO_PRODUCT_MK`, default
   `vendor/lineage/build/target/product/lineage_gsi_arm64.mk`) under
   `--work-dir` and appends
   `$(call inherit-product, vendor/orbo/orbo_gsi.mk)` once. Re-runs detect the
   line and leave the file unchanged.
5. **Build:** `source build/envsetup.sh`, `lunch "<target>"`, `m
   -j<jobs> systemimage`.
6. **Package:** locates `system.img` (`$ANDROID_PRODUCT_OUT/system.img`, then
   `system/system.img`, then the newest `out/target/product/*/system.img`),
   computes its SHA-256 and exact byte size, and runs `java
   os/OrboOsManifest.java gen` to write `<out-dir>/orbo-os.json` (refuses to
   overwrite an existing manifest or signature). With `--privkey` it signs via
   `java tools/catalog/CatalogTool.java sign --catalog ... --key ... --out
   <manifest>.sig`; otherwise the manifest stays unsigned and the exact signing
   command is printed. The key is read in place (never copied or logged); a key
   inside the orbo checkout or the `vendor/orbo` copy is rejected, and loose
   permissions produce a warning.
7. **Next steps printed, never run:** exact `orbo-installer verify --manifest
   ... --sig ... --pubkey ... --image ...` and `orbo-installer flash --image
   ... --manifest ... --sig ... --pubkey ... [--serial <serial>] [--reboot]`
   commands. The script never runs `orbo-installer`, `fastboot` or `adb`, never
   flashes and never touches a device.

Caveats: the target must be the three-part lunch combo used by lineage-22.2
(default `lineage_gsi_arm64-trunk_staging-userdebug`). The sample manifest
intentionally has no `remove-project` entries because removing
Trebuchet/Browser2/Gallery2/Music broke `lineage-22.2` Soong builds; stock
apps are handled by `vendor/orbo/Android.bp` overrides instead. `--skip-sync`
is the recommended way to rebuild an existing tree because the injected
inherit line modifies the tracked product makefile and because it lowers the
disk gate to 200 GiB for incremental resumes. Manifests are never overwritten:
move the old `orbo-os.json`/`.sig` or pass a fresh `--out-dir`.
Debug-staged APKs are only for local validation images; a release GSI needs
release-signed APKs.

### Manual steps (what the script automates)

1. **Get `vendor/orbo` into the tree.** Mirror this directory to the standalone
   repo named in `local_manifests/orbo_treble.xml` (the sample uses the
   placeholder `orbo-vendor` under `https://github.com/jojin1709/`), or copy
   `os/vendor-orbo/` to `vendor/orbo` in the tree and drop the `<project>`
   line. Copy the local manifest to `.repo/local_manifests/orbo_treble.xml`;
   it intentionally contains no `remove-project` entries.
2. **Stage the APKs.** Run `pack-apks.ps1` (debug builds for validation, or
   `-Variant release -Offline` with `ORBO_KEYSTORE_PATH`/`ORBO_KEYSTORE_PASS`
   set after `init-release-keys.ps1` for release-signed APKs) and copy
   `os/vendor-orbo/prebuilts/apk/Orbo*.apk` into
   `vendor/orbo/prebuilts/apk/` in the tree. **APKs, private keys and
   keystores are never committed.** `presigned: true` keeps each APK's
   existing signature, so the APK variant and signing key must match the
   image's trust policy (a release GSI needs release-signed APKs; debug-signed
   APKs are only for local validation builds).
3. **Inherit `orbo_gsi.mk`** from the GSI product makefile, after the stock
   product include, e.g.:
   ```makefile
   $(call inherit-product, vendor/orbo/orbo_gsi.mk)
   ```
   Override `ORBO_OS_VARIANT` / `ORBO_VERSION` before that line if needed.
4. **Build the GSI** with the normal LineageOS/AOSP flow on the Linux builder
   (Linux, >= 32 GB RAM, >= 400 GB free disk; see `os/PLAN.md`). A normal
   soong check can be run first with `m OrboLauncher OrboThemeOverlay
   OrboSystemUiOverlay` once the tree is synced.
5. **Verify on the booted build** (not done here):
   - `getprop ro.orbo.os.variant` / `getprop ro.orbo.version`;
   - `cmd overlay list | grep -i org.orbo` shows both overlays enabled
     (`[x]`), `adb shell dumpsys overlay` shows their idmap targets, and
     `idmap2 dump` shows mapped resources;
   - `pm list packages | grep org.orbo` lists all 8; `dumpsys package` confirms
     the installed permissions and `INTERNET` only on Store and Link;
   - Orbo Launcher is the resolved HOME app (or set the Home role);
   - light/dark system UI, dialogs and notifications use the tokens/8dp radius,
     and phone/SAF/intent regression checks from the 7a matrix still pass.

## Design decisions and caveats

### Two static RROs, not one dual-target RRO

An RRO package has a single `android:targetPackage`. One manifest with two
`<overlay>` targets is not supported, and Soong's `runtime_resource_overlay`
module has no target-package property (the target comes from the manifest).
The kit therefore ships two cooperating static overlays, both installed as
product overlays (Soong's default RRO partition, set explicitly with
`product_specific: true`):

- **`OrboThemeOverlay`** (`org.orbo.overlay.theme`, target `android`): maps
  the framework's `system_*` light/dark colours (background `#F5F3EE` /
  `#000000`, surface, containers, on-colours, outline, primary/secondary/
  tertiary accent `#FF6B57`), the DeviceDefault aliases
  (`accent_device_default*`, `background_device_default_*`) and 8dp framework
  dialog/tooltip/chooser radii. SystemUI reads these shared `system_*` values
  through the framework overlay.
- **`OrboSystemUiOverlay`** (`org.orbo.overlay.systemui`, target
  `com.android.systemui`): maps SystemUI-owned resources only -
  `system_bar_background_opaque` (`#F5F3EE` light / `#000000` dark) and 8dp
  radii (`qs_corner_radius`, `notification_corner_radius`,
  `bottom_sheet_corner_radius`, `global_actions_corner_radius`,
  two biometric dialog radii, `privacy_dialog_background_radius_large`).

Both manifests use `android:isStatic="true"` and `android:priority="800"`.
Resource names were checked against AOSP `main` values fetched on 2026-12-30
(framework `core/res/res/values/{colors,dimens,colors_device_defaults}.xml`
and SystemUI `packages/SystemUI/res/values/{colors,dimens}.xml`). Branch drift
is possible; an unknown name in an overlay is simply not mapped at runtime.

Caveats that need a booted build to settle:

- **`android:targetName` is omitted.** AOSP `main`'s framework and SystemUI
  values do not declare an `overlayable.xml` for these resources, so the
  attribute should not be present. If the chosen LineageOS branch defines an
  overlayable group covering them, the overlay must name it with
  `android:targetName` and satisfy its policy (for example `product`, or
  `signature` with a platform-signed overlay via `certificate: "platform"`).
- **Static manifest attributes vs OverlayConfig (Android 11+).** Manifest
  `isStatic`/`priority` work only while no `overlay/config/config.xml` exists
  for the overlay's partition. GSI release images ship a `system_ext` overlay
  config; product overlays are outside that config, but if the target product
  adds `product/overlay/config/config.xml`, configure both Orbo packages there
  instead (`<overlay package="org.orbo.overlay.theme" mutable="false"
  enabled="true" />`, same for `org.orbo.overlay.systemui`).
- **First-pass scope.** This is an SU1 skeleton (`os/ORBO-SYSTEMUI.md`), not
  full Quick Settings theming. It does not override SystemUI's
  `material_dynamic_*` palette names, tile styles/glyphs, layouts or fonts.
  The Material accent tone ramps (`system_accent1_*`, `accent2`, `accent3`)
  are also left at their stock values (the DeviceDefault aliases and primary
  roles are mapped to coral). Those remaining pieces need the live build and
  device pass, and no claim is made that the Quick Settings panel looks like
  Orbo yet.

### App replacement decisions

- **OrboLauncher**: a regular (non-privileged) product app with **no
  `overrides`** (updated 2027-01-01). The stock `Launcher3`/
  `Launcher3QuickStep`/`Trebuchet` stays in the product so Recents and
  gesture navigation keep working; overriding `Launcher3QuickStep` would
  remove Recents/gesture nav, which Orbo Launcher does not implement.
  Whether Orbo Launcher is the resolved HOME app on first boot still has to
  be checked on the built image; the (former) 7a layer script sets the HOME
  role explicitly. Note the shipped v1-alpha APK/image predate this change
  (it was privileged with launcher overrides then) — re-run `pack-apks.ps1`
  and rebuild the image before use.
- **OrboGallery**: `overrides: ["Gallery2", "Glimpse"]` as specified for 7b.
  This removes the stock gallery packages when they are part of the product;
  check image/video `VIEW` intents and any stock app that links to them on the
  booted build.
- **No `OrboDialer` override** (not `Dialer`, not `Messaging`): v1 Orbo
  Dialer is a zero-call-permission `ACTION_DIAL` pad and Orbo Messages is a
  read-only SMS viewer. They are installed alongside the system Phone/SMS
  apps as non-default-role apps. Making them default handlers is gated on the
  default-role review (decision 7-D6 in `os/PLAN.md`), so no system Dialer or
  Messaging override is declared.
- **No `OrboFiles` override** (`DocumentsUI` is not listed): Orbo Files is a
  SAF client, and Android's DocumentsUI/SAF picker is used by Files, Notes
  import/export, Gallery's fallback, Store/installer handoff and Link. Listing
  `DocumentsUI` in `overrides` would remove the picker from the product and
  break those flows; Orbo Files coexists with it.

### Privacy and manifests

- `INTERNET` is declared only by `org.orbo.store` and `org.orbo.link`; the other
  six APKs declare no `android.permission.INTERNET` (verified by `aapt2 dump
  permissions`). All eight imports use `presigned: true` + `preprocessed: true`
  so Soong does not merge, re-sign or otherwise modify the APK manifests.
- `preprocessed: true` avoids the Soong error for presigned APKs targeting
  SDK >= 30 and asks Soong's validation script to check alignment and stored
  JNI libraries. `dex_preopt: { enabled: false }` keeps prebuilt dex untouched.

### APK packaging caveats

- Soong's `check_prebuilt_presigned_apk.py` (run when `preprocessed: true`)
  requires `zipalign -c -p 4` and uncompressed `lib/*.so`; it also rejected
  the then-privileged `OrboLauncher` with `Contains compressed dex files and is
  privileged`. `app/build.gradle.kts` now sets
  `packaging { dex { useLegacyPackaging = false } }` (minSdk 26 / AGP 9.0.1),
  so both `classes.dex` and `classes2.dex` are stored uncompressed. Rebuilt
  release APKs verified `compressed == uncompressed length` for both entries,
  and `pack-apks.ps1` reports 29/29 with 0 warnings. This works whether or not
  the product sets `PRODUCT_UNCOMPRESS_PRIV_APPS_DEX := true`.
- Release signing is optional via `ORBO_KEYSTORE_PATH` / `ORBO_KEYSTORE_PASS`
  (see [Offline release signing](#offline-release-signing)). With the variables
  unset, release outputs are unsigned and `-Variant release` fails with a clear
  message instead of staging a `*-release-unsigned.apk`. Do not commit private
  keys or keystores; only the public key is tracked.

### `PRODUCT_ARTIFACT_PATH_REQUIREMENT_ALLOWED_LIST`

No entries are added. All apps are `product_specific` (all eight in
`product/app`; none is privileged) and the RROs default to the
product partition (`product/overlay`), which land under `system/product/...`
in a GSI - already covered by AOSP `gsi_release.mk`'s `system/product/%`
(alongside `system/system_ext/%`). Re-adding paths would fail modern
LineageOS builds on redundant allowed-list entries. If a custom product has a
stricter path check, add only the exact path it reports.

### Local manifest

`local_manifests/orbo_treble.xml` is a sample. Its `vendor/orbo` project is a
**placeholder**: `orbo-vendor` does not exist yet; mirror this kit there or
copy the directory into the tree and delete the `<project>` line.
`build-gsi.sh` copies the file into the tree and removes the placeholder
`<project>`/`orbo` remote from its copy before syncing (it copies the kit into
`vendor/orbo/` itself). It contains **no `remove-project` entries**: removing
`Trebuchet`, `Browser2`, `Gallery2` or `Music` on LineageOS 22.2 caused Soong
failures (missing `com_android_launcher3_flags_lib` and `Browser2` modules).
Stock apps are handled by `vendor/orbo/Android.bp` overrides instead.

## Not verified (do not claim)

- **The v1-alpha GSI has not been flashed or booted on real hardware, and the
  QEMU software-emulation boot is not yet complete.** Image size/SHA-256 and
  the detached ECDSA signature over `orbo-os.json` are verified
  (`orbo-installer verify` exit 0), and the files are downloadable from the
  `v1-alpha` GitHub release; runtime behavior on a booted device is still
  unverified: overlay enablement/idmap mapping, `targetName`/signature policy,
  default Home resolution, SystemUI colour and radius changes, dialogs,
  notifications, light/dark switching and app replacement have not been
  observed on a booted image. The QEMU harness reaches ANGLE/SwiftShader
  RenderEngine startup but SurfaceFlinger aborts on the stock ranchu HWC
  goldfish-pipe dependency, so the harness's HOME/overlay/screenshot checks
  have not passed yet.
- No real `fastboot` flash, unlock/rollback, fastbootd/dynamic-partition or
  A/B-slot validation has been done; AVB signing is not claimed.
- No Quick Settings restyle (tiles, glyphs, layout, font, Material dynamic
  palette) is implemented here.
- The production key ceremony (secure key custody/backup and replacing the
  committed development public key) is still pending. Release APKs and the
  v1-alpha manifest were signed with local development keys, not production
  releases; the GitHub release is an alpha download, not a production
  signing/HTTPS distribution ceremony.
- The revised `build-gsi.sh` itself has not been run end-to-end on Linux: the
  v1-alpha image was built on Azure using the backported fixes, but
  `repo init`/`repo sync`, `lunch`, Soong, `m systemimage`,
  `OrboOsManifest gen`, `CatalogTool sign` and the printed `orbo-installer`
  commands have not been executed through this revised script. Only
  `bash -n`, `--help`, argument-error exits, LF line endings and the git
  executable bit were checked on Windows Git Bash after the changes.
