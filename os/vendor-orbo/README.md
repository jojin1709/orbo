# Orbo OS Stage 7b - `vendor/orbo` integration kit

**Status (2026-12-30): source-tree configuration only.** This directory is the
AOSP/LineageOS overlay layer for Stage 7b: the eight Orbo apps as prebuilt
imports, a GSI product makefile snippet, two static theme RROs and a sample
local manifest. **Nothing here has been compiled by Soong, built into an image,
flashed or booted, and no Quick Settings theme has been seen live.** The only
verification is static plus `aapt2` checks on the Windows dev machine (see
[Verification](#verification)).

The kit lives in the main [`orbo`](https://github.com/jojin1709/orbo)
repository at `os/vendor-orbo/`. Its sibling
[`orbo-os`](https://github.com/jojin1709/orbo-os) repo points here for 7b while
keeping the Stage 7a layer scripts and runbook.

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
  local_manifests/orbo_treble.xml    sample local manifest (vendor/orbo project + 4 remove-project)
  pack-apks.ps1                      build/stage APKs + privacy and static validation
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
eight modules first (`:app:assembleDebug :notes:assembleDebug :files:assembleDebug
:gallery:assembleDebug :dialer:assembleDebug :messages:assembleDebug
:store:assembleDebug :link:assembleDebug`) and then stages and validates.
`-Variant release` requires already-signed `*-release.apk` outputs (there is no
release signing config in the Gradle project yet; keys stay offline).

**Result:** 29/29 checks pass, 1 warning (privileged launcher has compressed
`.dex` entries - see [APK packaging caveats](#apk-packaging-caveats)). The
default path was also run (`pack-apks.ps1 -Offline`): Gradle reported
`BUILD SUCCESSFUL` (tasks up-to-date at the time), re-staged all 8 APKs and
returned the same 29/29 result.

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
  launcher is `privileged: true` and overrides `Launcher3`,
  `Launcher3QuickStep`, `Trebuchet`; gallery overrides `Gallery2`, `Glimpse`;
  no Dialer, Messaging or DocumentsUI override; 2 product
  `runtime_resource_overlay` modules.
- `orbo_gsi.mk` lists all 8 apps + 2 overlays, sets
  `ro.orbo.os.variant=$(ORBO_OS_VARIANT)` (default `gsi`) and
  `ro.orbo.version=$(ORBO_VERSION)` (default `1.0`), and has no active
  `PRODUCT_ARTIFACT_PATH_REQUIREMENT_ALLOWED_LIST` entries.
- `local_manifests/orbo_treble.xml` has the `vendor/orbo` project and exactly
  four `remove-project` entries: `platform/packages/apps/Browser2`,
  `LineageOS/android_packages_apps_Gallery2`, `platform/packages/apps/Music`,
  `LineageOS/android_packages_apps_Trebuchet`.

## Using the kit on the Linux builder (Stage 7b)

None of these steps has been run on an AOSP/LineageOS tree here.

1. **Get `vendor/orbo` into the tree.** Mirror this directory to the standalone
   repo named in `local_manifests/orbo_treble.xml` (the sample uses the
   placeholder `orbo-vendor` under `https://github.com/jojin1709/`), or copy
   `os/vendor-orbo/` to `vendor/orbo` in the tree and drop the `<project>`
   line. Copy the local manifest to `.repo/local_manifests/orbo_treble.xml`.
   Check the four `remove-project` names with `repo manifest` on the chosen
   branch before syncing; `repo` fails on unknown `remove-project` entries.
2. **Stage the APKs.** Run `pack-apks.ps1` (debug builds for validation, or
   signed release APKs for a release image) and copy
   `os/vendor-orbo/prebuilts/apk/Orbo*.apk` into
   `vendor/orbo/prebuilts/apk/` in the tree. **APKs, keys and keystores are
   never committed.** `presigned: true` keeps each APK's existing signature,
   so the APK variant and signing key must match the image's trust policy
   (a release GSI needs release-signed APKs; debug-signed APKs are only for
   local validation builds).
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

- **OrboLauncher**: `privileged: true`, `overrides: ["Launcher3",
  "Launcher3QuickStep", "Trebuchet"]`. `Launcher3`/`Launcher3QuickStep` are
  inert on a tree that does not define those modules; `Trebuchet` is removed
  in the sample manifest. Whether Orbo Launcher is automatically the resolved
  HOME app on first boot still has to be checked on the built image; the 7a
  layer script sets the HOME role explicitly.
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
  requires `zipalign -c -p 4`, uncompressed `lib/*.so`, and - only when the
  product sets `PRODUCT_UNCOMPRESS_PRIV_APPS_DEX := true` - uncompressed `.dex`
  for privileged apps. Current Gradle debug APKs pass alignment and stored JNI
  checks, but `OrboLauncher.apk` has compressed `.dex` entries (minSdk 26
  default packaging). `pack-apks.ps1` reports this as a warning. If the chosen
  product enables `PRODUCT_UNCOMPRESS_PRIV_APPS_DEX`, either store dex
  uncompressed in the launcher APK (Gradle packaging option / minSdk 28
  build) or leave that product flag off; untested here.
- The Gradle project has no release signing config. `-Variant release` fails
  with a clear message until signed `*-release.apk` outputs exist. Do not
  commit keys.

### `PRODUCT_ARTIFACT_PATH_REQUIREMENT_ALLOWED_LIST`

No entries are added. All apps are `product_specific` (privileged launcher in
`product/priv-app`, others in `product/app`) and the RROs default to the
product partition (`product/overlay`), which land under `system/product/...`
in a GSI - already covered by AOSP `gsi_release.mk`'s `system/product/%`
(alongside `system/system_ext/%`). Re-adding paths would fail modern
LineageOS builds on redundant allowed-list entries. If a custom product has a
stricter path check, add only the exact path it reports.

### Local manifest

`local_manifests/orbo_treble.xml` is a sample. Its `vendor/orbo` project is a
**placeholder**: `orbo-vendor` does not exist yet; mirror this kit there or
copy the directory into the tree and delete the `<project>` line. The four
`remove-project` names were checked against the LineageOS 22.2 default
manifest (`packages/apps/Trebuchet`, `platform/packages/apps/Browser2`,
`platform/packages/apps/Music`) and `snippets/lineage.xml`
(`LineageOS/android_packages_apps_Gallery2`). They remove only standalone
stock bloat and must be confirmed with `repo manifest` on the target branch.

## Not verified (do not claim)

- No Soong/Blueprint parse, AOSP/LineageOS build, GSI image, AVB signing or
  flashing has been done. Blueprint syntax is validated only by the script's
  static block parser and by following AOSP `android_app_import` /
  `runtime_resource_overlay` property definitions.
- No device has booted this layer: overlay enablement/idmap mapping,
  `targetName`/signature policy, default Home resolution, SystemUI colour and
  radius changes, dialogs, notifications, light/dark switching and app
  replacement are all untested at runtime.
- No Quick Settings restyle (tiles, glyphs, layout, font, Material dynamic
  palette) is implemented here.
- Release-signed APKs, the production key ceremony and public image hosting
  are still pending.
