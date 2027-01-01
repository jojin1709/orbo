# Orbo Store — PLAN

New module `apps/store` (Gradle `:store`, package `org.orbo.store`),
built on `:design-kit`, plus a dependency-free Java catalog-signing tool
under `tools/catalog/`. Small steps; each builds, tests, commits and pushes.
**Offline signing keys never enter the repo.**

## Access model (hard rules)

- **Declared `INTERNET`** (since 2026-12-29 one of two Orbo apps with it; the
  other is Orbo Link, which uses it only for its local LAN socket). Why: fetching the
  signed catalog and APK updates is the Store's entire job. Rules:
  - No analytics, beacons, accounts, crash telemetry, or GMS.
  - Downloads happen **only** when the user taps Refresh / Download.
  - URLs come only from the configured catalog URL and the signed catalog's
    `apkUrl` entries; HTTP redirects are not followed automatically.
  - Catalog signature is verified with the embedded public key **before**
    any catalog entry is trusted; APK SHA-256 is verified **before** the
    system installer is invoked. Every install requires explicit user
    confirmation in the Android installer.
- `REQUEST_INSTALL_PACKAGES` is used only for the final installer hand-off;
  denial shows an explanation and a settings shortcut (degraded, not broken).
- `android:allowBackup="false"`. No contacts/SMS/media/storage permissions.
- Catalog URL is user-configurable (and persisted locally), so no public
  hosting decision is forced yet (ECOSYSTEM open decision #1).

## Catalog format (v2)

`catalog.json` is UTF-8 JSON; the detached signature `catalog.json.sig` is
base64 ECDSA-SHA256 over the **exact raw bytes** of `catalog.json`:

```json
{
  "version": 2,
  "sequence": 7,
  "updated": "2027-01-01",
  "expires": "2099-12-31",
  "apps": [
    {
      "package": "org.orbo.notes",
      "name": "Orbo Notes",
      "versionName": "1.0",
      "apkUrl": "https://host/path/notes-1.0.apk",
      "sha256": "<64 lowercase hex chars>",
      "signerSha256": "<64 lowercase hex chars>",
      "permissions": ["none"],
      "notes": "Local notes"
    }
  ]
}
```

- `version` must be 2. `sequence` is required (integer >= 1, strictly rising
  per catalog URL). `expires` is required (`YYYY-MM-DD` UTC, inclusive;
  expired catalogs are rejected). `updated` is kept for display.
- Per app: `package` must be a valid Android package id (2+ dot-separated
  `[A-Za-z][A-Za-z0-9_]*` segments, <= 255 chars) — it is used in file names,
  so traversal-shaped values are rejected before any I/O. `signerSha256` is
  required (APK signing-certificate SHA-256). Duplicate packages rejected.
- Replay protection: the client persists, per catalog URL, the last accepted
  `sequence` in SharedPreferences and advances it **only after signature +
  parse + freshness (expiry/sequence) checks pass**; a sequence <= the stored
  one for that URL is rejected (`catalog_rejected`).
- APK verification: after the streaming SHA-256 check, the downloaded APK's
  package name and signing-certificate SHA-256 are verified via
  `PackageManager.getPackageArchiveInfo` (`GET_SIGNING_CERTIFICATES` on
  API 28+, `GET_SIGNATURES` fallback) against the catalog's `package` and
  `signerSha256`; mismatch → file deleted, `apk_rejected`, never handed to
  the installer.
- Signing: ECDSA P-256 / SHA256withECDSA (available on all supported
  Android API 26+). The **production catalog public key** (X.509 SPKI DER
  base64, SHA-256 `98e427aabfc1130a57c504225eef3e9e7c99d476c2f2e17bb85ad3ff6fad51bb`)
  is embedded in the client (`CatalogSecurity.kt`), separate from the OS
  release key; its private half was generated offline and stays outside the
  repo (`E:\dev\orbo-keys\catalog-private.pem`), never committed. Tests
  override the key with a throwaway fixture key and assert the production
  key rejects fixture signatures. There is no public catalog host yet.
- `tools/installer` shares the same v2 format, equality of strict rules,
  pinned catalog key default, expiry checks, and per-URL sequence replay
  state (`catalog-sequence.json`, `ORBO_INSTALLER_STATE_DIR` override).
- `tools/catalog/CatalogTool.java` (Java 17 single-file source, no external
  deps): `genkey`, `build` (v2; `--sequence` auto previous+1 or explicit,
  `--expires` default today+30 UTC days; `apps.tsv` 6th column
  `signerSha256` or auto-derived from the APK v2/v3/v3.1 signing block),
  `sign`, `verify` (structure/expiry/package checks, optional `--today`).

## Features (v1 app, catalog v2)

- **Catalog URL setting:** user-editable URL (default blank / build-time
  placeholder), persisted in app-private prefs; "Load catalog" fetches
  `catalog.json` + `catalog.json.sig`, verifies the signature against the
  embedded catalog key, parses v2, enforces expiry/sequence freshness, and
  displays entries.
- **App list:** name, package, version, permission notes; shows locally
  installed version (via `PackageManager`) when present.
- **Download & install:** user-initiated bounded stream download to app-private
  cache (max 100 MB), streaming SHA-256 verification against the catalog,
  then APK package + signing-certificate SHA-256 verification, then
  `ACTION_INSTALL_PACKAGE` hand-off via `FileProvider` with read grant.
  Mismatched hash/certificate → delete partial file, show error, never install.
- **Failure states:** invalid signature, catalog rejected (expired/replayed/
  unsafe), APK rejected (package/certificate/hash mismatch), network error,
  bad catalog JSON, install permission denied — all shown clearly, no crash.
- Light/dark, Manrope, 8dp corners, `OrboCircleBackground`, original
  adaptive icon (coral download mark), 48dp+ targets.

## Out of scope v1

Auto-update checks in background, delta patches, third-party curated catalog,
app removal, in-app installer UI, public catalog hosting (keypair generated
offline + public key pinned; custody/rotation still to do), licence choice.
Unit-tested only for the v2/replay/signer paths so far — an end-to-end
emulator/phone run against a v2 catalog served locally is still pending
(the earlier emulator pass was the v1 flow).

## Build steps (commit + push after each)

1. This plan.
2. `tools/catalog/CatalogTool.java` + unit-style self-test with an ephemeral
   key in `E:\dev\temp` (never committed), commit.
3. Store scaffold + pure helpers (catalog parse, canonical bytes, sha256,
   signature verify) + JVM unit tests (using a generated test keypair whose
   **public** key is committed), commit.
4. Store UI + HTTP client + verified download + installer hand-off; emulator
   test against a localhost catalog served from `http://10.0.2.2:<port>`
   with an ephemeral test key and a dummy APK (no real installs left on the
   device), rotation, large font, light/dark, logcat; Launcher still lists
   Orbo Store. Commit.
5. Docs/status update, final build/test/commit.

## Test data

Ephemeral ECDSA key, generated catalog, signature, and a dummy APK live only
in `E:\dev\temp` (never in the repo). No real phone storage or personal apps
are touched by store tests.
