# Changelog

Format loosely follows [Keep a Changelog](https://keepachangelog.com/).
Orbo is pre-1.0 alpha; versions are tags (`v1-alpha`, …) on `master`.

## Unreleased (post-`v1-alpha` hardening, on `master`)

> The binaries attached to the `v1-alpha` release were built from commit
> `ac307a9` and **predate everything below**. Rebuild from `master` (or
> use the next tagged release) to get these fixes.

### Security

- **PC Link protocol v2:** commit-reveal pairing (`hello` carries only a
  SHA-256 commit; phone verifies `reveal` before `pair_ready`/showing the
  code), v1 rejected (`unsupported_version`), socket `orbo_link_v2`, NSD
  TXT `v=2`. Phone caps connections at 4 and accepts pairing only after
  the user taps “Pair new PC” (single-use window, one prompt at a time,
  max 5 attempts/minute).
- **Store catalog v2:** required rising `sequence`, UTC `expires`,
  per-app `signerSha256`, strict package-name validation; expired/replayed
  catalogs rejected per URL. Embedded production catalog public key
  (separate from the OS release key; private half offline) replaces the
  ephemeral test key. APK package name + signing-certificate SHA-256 are
  verified after download before the installer hand-off.
- **Installer:** pinned OS-release and catalog public keys as defaults
  (`--pubkey` still overrides); generic manifests (`products: []`) require
  an explicit matching `--product` at flash time; flash plan adds
  backup/stock-firmware, data-wipe (`fastboot -w`, not run), AVB/`vbmeta`,
  fastbootd, and developer/testing-build guidance; catalog replay state
  (`ORBO_INSTALLER_STATE_DIR`).
- **OS kit:** no privileged apps and no launcher overrides (stock
  Launcher/Recents + gesture nav preserved); QEMU ADB host forward bound
  to `127.0.0.1` only; `build-gsi.sh` labels `userdebug`/`eng` targets and
  manifests as developer/testing builds.
- **Files:** moves verify the copy's SHA-256 (and fail on a null output
  stream) before deleting the source. **Notes:** restored drafts are no
  longer overwritten on load; editor saves on `ON_STOP` as well as on the
  debounce timer.
- Release workflow: checkout pinned to a commit SHA, no `--clobber` on
  re-upload; new CI workflow (Gradle unit tests + `cargo test`).
- Added `THIRD_PARTY_NOTICES.md`, `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`,
  `SECURITY.md`, `PRIVACY.md`, issue/PR templates.

### Notes

- The sibling `orbo-os` repo (Stage 7a scripts/runbook) was deleted by the
  owner and is no longer online. The website is now published by GitHub
  Pages Actions from this repo (`website/`); no separate site repo
  (`orbo-site` was briefly recreated in error on 2027-01-01 and has been
  deleted again).

## v1-alpha

First tagged release (latest on GitHub at publish time): Orbo OS arm64 GSI
(`system.img`, LineageOS 22.2, `userdebug` developer build signed with
local development keys), signed manifest, `orbo-installer.exe`, the 8
Orbo APKs, source/kit bundles, and checksums. Built and cryptographically
verified; **not flashed or booted on hardware**. See the GitHub release
notes and `README.md`.
