# Contributing to Orbo

Thanks for your interest. Orbo is a GPL-3.0, privacy-first Android launcher,
core apps, desktop tools, and an experimental OS image. Please read
[`AGENTS.md`](AGENTS.md) (design/build rules) and
[`ECOSYSTEM.md`](ECOSYSTEM.md) (architecture + internet register) first —
they are the source of truth when a mockup or a pull request disagrees.

By participating you agree to the [Code of Conduct](CODE_OF_CONDUCT.md).

## Setup

- **Android apps:** JDK 17+, Android SDK (API 36 platform + build-tools), Git.
  ```powershell
  git clone https://github.com/jojin1709/orbo.git
  cd orbo
  # Point Gradle at your local SDK (never commit local.properties)
  .\gradlew.bat assembleDebug
  .\gradlew.bat testDebugUnitTest
  ```
  On the author's machine everything lives on `E:` (SDK/Gradle cache/temp via
  `E:\dev\set-orbo-env.ps1`, dot-sourced before Gradle); contributors can use
  any drive — just don't commit local paths or `local.properties`.
- **Rust tools** (`tools/installer`, `tools/pc-link`): a recent stable Rust.
  ```powershell
  cd tools\installer   # or tools\pc-link
  cargo test --offline   # or: cargo test
  ```
- **Catalog/OS tools:** Java 17 single-file tools under `tools/catalog/` and
  `os/` (no external deps), plus PowerShell scripts in `os/vendor-orbo/`.

CI (`.github/workflows/ci.yml`) runs the Gradle unit tests and
`cargo test --locked` for both Rust tools on every push/PR to `master`.

## Ground rules

1. **Never commit secrets or large binaries:** private keys, keystores,
   APKs, `system.img`/images, `.exe` builds, jars, or anything under a keys
   directory. Public keys for fixtures are fine; private halves stay offline.
2. **Privacy is a hard rule:** no analytics, ads, accounts, telemetry, or
   Google Play services. New network use must be declared in
   [`ECOSYSTEM.md`](ECOSYSTEM.md)'s internet register and justified — see
   [`PRIVACY.md`](PRIVACY.md). The only apps declaring `INTERNET` are Orbo
   Store (user-initiated catalog/APK downloads, signature + hash verified)
   and Orbo Link (direct LAN/USB link to a paired PC only).
3. **Design rules** (`AGENTS.md`): flat coral shapes, 8dp corners, Manrope,
   48dp+ touch targets, light/dark, no fake status bars, no pill search.
4. **Small, focused changes:** one concern per PR, with tests where the
   affected module has them (Kotlin JVM tests in `src/test`, Rust tests
   beside the code / in `tests/`). Describe what you verified — and what you
   did **not** test (no emulator/device/real flashing claims without running
   them).
5. **Docs:** update the relevant `PLAN.md`/README section and `ECOSYSTEM.md`
   when behaviour, protocol, or catalog formats change (current: PC Link
   protocol v2, Store catalog v2 — see `docs/PC_LINK_PROTOCOL.md`).
6. Keep comments concise and factual; don't claim a build was flashed,
   booted, or hardware-verified unless it actually was.

## Pull requests

- Branch from `master`; keep the diff reviewable.
- Fill in the PR template (what/why, tests run, anything not tested).
- Make sure CI is green. A maintainer may ask for changes; be kind and
  assume good intent (see the Code of Conduct).

## Reporting bugs / requesting features

Use the issue templates. For security problems, do **not** open a public
issue — follow [`SECURITY.md`](SECURITY.md).

## Licence of contributions

By submitting a contribution you agree it is licensed under
GPL-3.0-only (website content: CC BY 4.0), matching [`LICENSE`](LICENSE).
Third-party components must carry their notices — see
[`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
