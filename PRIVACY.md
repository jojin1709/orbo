# Privacy policy (project summary)

Orbo is local-first software: Android apps, two desktop CLIs, and a project
website. **There is no Orbo server, account system, analytics, ads, crash
telemetry, or tracking anywhere in this project**, and nothing phones home.
This file summarises what each part does; the authoritative per-component
list is the [Internet register in `ECOSYSTEM.md`](ECOSYSTEM.md#internet-register).

## Android apps

- **No `INTERNET` permission** — Launcher (Design Kit), Notes, Files,
  Gallery, Dialer, Messages. All data stays on the device (local databases
  and app-private storage). “Most used” is counted locally; nothing is
  uploaded or shared.
- **Orbo Store** declares `INTERNET` (+ `REQUEST_INSTALL_PACKAGES`) solely
  for user-initiated downloads: it fetches the catalog and APKs only from
  the catalog URL you configure / the signed catalog's declared URLs, only
  when you tap Refresh/Download, and verifies the catalog signature
  (pinned catalog key), catalog freshness (v2 `sequence`/`expires`),
  APK SHA-256, and the APK's package + signing-certificate SHA-256 before
  the system installer is invoked. No accounts, recommendations, beacons.
- **Orbo Link** declares `INTERNET` solely because Android requires it for
  any TCP/NSD socket. It is used only for the direct encrypted link to a
  paired PC on your own network (USB via `adb forward`, or LAN). No
  external endpoints, relay, cloud, or analytics. Pairing happens only
  after you tap “Pair new PC” on the phone. Files/texts received are kept
  in the phone inbox (app-private storage).
- Permissions for contacts, call log, SMS, and media are requested **at
  the moment of use** with working denied states; the apps keep working
  (degraded) when denied. No `CALL_PHONE`/`SEND_SMS` in v1.
- `allowBackup="false"` on the apps: nothing is backed up to a cloud
  account by configuration.

## Desktop tools (`orbo-installer`, `orbo-link`)

- **Offline by default.** Network access happens only through your system
  `curl` (installer) or your own `adb`/LAN connection (link CLI), only for
  URLs/actions you explicitly specify. HTTPS is enforced (loopback
  `http://` only for local servers/tests). No telemetry, update checks, or
  background requests.
- The installer's only persistent state is the catalog replay high-water
  mark (`catalog-sequence.json` under its state dir) for `catalog --url`.
- `orbo-link` stores its identity/pairings in a local state dir you choose
  (`--state-dir` / `ORBO_LINK_STATE`).

## Website (GitHub Pages)

The static site in `website/`, published at
<https://jojin1709.github.io/orbo/> by GitHub Pages Actions from this
repository, is served by GitHub Pages:

- No analytics, cookies, beacons, ads, third-party fonts/scripts/images,
  or social-media trackers. Every resource is same-origin.
- The only browser storage is an optional `orbo-theme` preference in
  `localStorage` for the light/dark toggle. It never leaves your device.
- As with any GitHub Pages site, GitHub sees standard web-server requests
  (IP address, user agent, requested path) under GitHub's own privacy
  terms; the site code itself sends nothing to the project.

## Releases and this repository

Release assets are downloaded from GitHub, so GitHub sees normal download
requests. Cloning/building locally sends nothing to the project. No
personal data is collected by the project through any channel.

## Questions

Open an issue (without private data) or, for anything sensitive, follow
[`SECURITY.md`](SECURITY.md). Policy changes will be committed here with
the release they apply to.
