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

## Catalog format (v1)

`catalog.json` is UTF-8 JSON; the detached signature `catalog.json.sig` is
base64 ECDSA-SHA256 over the **exact raw bytes** of `catalog.json`:

```json
{
  "version": 1,
  "updated": "2026-12-28",
  "apps": [
    {
      "package": "org.orbo.notes",
      "name": "Orbo Notes",
      "versionName": "1.0",
      "apkUrl": "https://host/path/notes-1.0.apk",
      "sha256": "<64 lowercase hex chars>",
      "permissions": ["none"],
      "notes": "Local notes"
    }
  ]
}
```

- Signing: ECDSA P-256 / SHA256withECDSA (available on all supported
  Android API 26+). Public key (X.509 DER base64) is embedded in the client;
  private key is generated offline with `CatalogTool genkey` and stored
  outside the repo (e.g. `E:\dev\orbo-keys\`), never committed.
- `tools/catalog/CatalogTool.java` (Java 17 single-file source, no external
  deps): `genkey`, `build`, `sign`, `verify`.

## Features (v1)

- **Catalog URL setting:** user-editable URL (default blank / build-time
  placeholder), persisted in app-private prefs; "Load catalog" fetches
  `catalog.json` + `catalog.json.sig`, verifies the signature, parses and
  displays entries.
- **App list:** name, package, version, permission notes; shows locally
  installed version (via `PackageManager`) when present.
- **Download & install:** user-initiated bounded stream download to app-private
  cache (max 100 MB), streaming SHA-256 verification against the catalog,
  then `ACTION_INSTALL_PACKAGE` hand-off via `FileProvider` with read grant.
  Mismatched hash → delete partial file, show error, never install.
- **Failure states:** invalid signature, hash mismatch, network error,
  bad catalog JSON, install permission denied — all shown clearly, no crash.
- Light/dark, Manrope, 8dp corners, `OrboCircleBackground`, original
  adaptive icon (coral download mark), 48dp+ targets.

## Out of scope v1

Auto-update checks in background, delta patches, third-party curated catalog,
app removal, in-app installer UI, public hosting/key ceremony, licence choice.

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
