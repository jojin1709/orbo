# Third-party notices

Orbo's own source code in this repository is licensed under the GNU General
Public License v3.0 (see [LICENSE](LICENSE)). The Orbo OS image and the
desktop tools also contain or build on third-party software with their own
licenses. This file summarizes them; it is not a substitute for the full
license texts shipped by each project.

## Orbo OS `system.img` (LineageOS / AOSP GSI build)

The `system.img` published with Orbo releases is built with the LineageOS
22.2 (Android 15) build system from the target recorded in the release
manifest (for `v1-alpha`: `lineage_gsi_arm64-trunk_staging-userdebug`).
It is a **developer/testing build** signed with local development keys.

The image is a combined distribution containing, among others:

- **Android Open Source Project (AOSP)** — Apache License 2.0
  (<https://source.android.com/docs/setup/about/licenses>).
- **LineageOS** — Apache License 2.0 and other licenses per component; see
  the LineageOS source tree and its `NOTICE` files
  (<https://github.com/LineageOS/android>).
- **Linux kernel** — GNU General Public License v2.0 only, with the
  Android/Linux kernel `COPYING` and any vendor-specific terms. The kernel
  binary in the image is covered by GPL-2.0 and carries the corresponding
  source-availability obligation.
- **Other bundled components** (e.g. toolchains runtime libraries,
  WebView/Chromium, BoringSSL, SQLite, ICU, libc, media codecs) under
  Apache-2.0, BSD-style, MIT, LGPL, and other licenses, with their notices
  present in the image's `/system/etc/NOTICE*` and component directories.

### Corresponding source and redistribution obligations

If you redistribute the image or a device firmware built from it, GPL,
LGPL, and Apache-2.0 terms require that you:

1. provide the complete corresponding source for GPL/LGPL components
   (including the exact Linux kernel source and build configuration used
   for the image, and the Orbo modifications in `os/vendor-orbo` and the
   apps in this repository), or a written offer valid for at least three
   years as required by GPLv2/GPLv3;
2. keep the copyright, license, and NOTICE files for AOSP/LineageOS and
   other components intact;
3. do not add restrictions on the GPL-licensed parts beyond what those
   licenses allow.

LineageOS/AOSP tree sources are fetched by `os/vendor-orbo/build-gsi.sh` from
the public LineageOS manifest for branch `lineage-22.2`; the Orbo-specific
overlay, product makefile, build script, manifest tool and Android apps are in
this repository (tag `v1-alpha` / commit recorded in the release manifest).
Some GSI trees also include vendor/device blobs whose licenses come from the
device vendor; verify those before commercial redistribution.

## Orbo Android apps

The APKs in `app/` and `apps/*` are built from this repository (GPL-3.0)
using open-source libraries, including:

- Kotlin standard library and kotlinx.coroutines — Apache-2.0
- AndroidX / Jetpack (Compose, Activity, Lifecycle, Room, Core) — Apache-2.0
- Google Material Components — Apache-2.0
- Android Gradle Plugin / Gradle — Apache-2.0

Their license and NOTICE files are merged into the APK where the libraries
provide them.

## Orbo Installer and Orbo Link desktop CLI (Rust)

`tools/installer` and `tools/pc-link` are GPL-3.0-only and link against
crates from crates.io under permissive licenses (MIT, Apache-2.0,
BSD-2-Clause/BSD-3-Clause), including `p256`, `sha2`, `serde`, `serde_json`,
`base64`, `hex`, `x25519-dalek`, `chacha20poly1305`, `hkdf`, `hmac`,
`rand_core`, and their transitive dependencies. Exact versions are pinned in
each tool's `Cargo.lock`; run `cargo metadata` or `cargo tree` in the tool
directory for the full dependency list and license fields.

## Trademarks

Android is a trademark of Google LLC. LineageOS is a trademark of the
LineageOS project. Orbo is not affiliated with or endorsed by Google or the
LineageOS project.
