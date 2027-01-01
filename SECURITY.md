# Security policy

## Supported versions

Orbo is pre-1.0 alpha software. Security fixes are applied to `master`
and the latest tagged release on a best-effort basis; there is no LTS
branch. The current release is
[`v1-alpha`](https://github.com/jojin1709/orbo/releases/tag/v1-alpha)
(latest release; its binaries predate the protocol/catalog hardening on
`master` — prefer a `master` build for security-sensitive testing).

| Version | Supported |
| :--- | :--- |
| latest release (`v1-alpha`) | best effort |
| `master` (unreleased) | best effort |
| older tags | no |

## Reporting a vulnerability

**Do not open a public issue for a security problem.**

Report privately to the maintainer (`jojin1709`) via GitHub:

1. Preferred: the repository's **Security → Report a vulnerability**
   (private vulnerability reporting / draft advisory), if enabled; or
2. otherwise, contact the maintainer privately through their GitHub
   profile (<https://github.com/jojin1709>).

Please include: affected component/version/commit, a description and
reproduction steps, impact, and any suggested fix. Allow reasonable time
for a fix and coordinated disclosure before publishing details.

## Scope notes for reporters

- **Signing keys:** private keys are never in this repo and must never be
  committed (see `.gitignore`). Public keys pinned in code are the trust
  anchors and are worth auditing:
  - OS release public key — SPKI DER SHA-256
    `aa426cf08eab971275f095eaf8ab4f0c8aa3a2a965bfe72725c6ecad14e1e55e`
    (`tools/installer/src/trust.rs`, `os/vendor-orbo/keys/orbo-os-public.pem`).
  - Store catalog public key — SPKI DER SHA-256
    `98e427aabfc1130a57c504225eef3e9e7c99d476c2f2e17bb85ad3ff6fad51bb`
    (`CatalogSecurity.kt`, installer `trust.rs`).
  - These keys were generated locally (development/alpha keys, not a
    production key ceremony) — treat the release as test-device-only
    unless/until a `user` build with proper release keys ships.
- **Known alpha limitations** (documented, not vulnerabilities per se):
  the GSI is a `userdebug` developer build (ADB root possible), has not
  been flashed/booted on hardware, and the QEMU harness is experimental.
  See `README.md` “What is not tested yet” and
  `os/vendor-orbo/README.md`.
- PC Link (protocol v2) and the Store catalog (v2) are the security-critical
  surfaces: commit-reveal pairing + user-gated pairing, catalog expiry/
  sequence replay rejection, and APK package/signer-certificate checks.
  Reports there are especially welcome.
