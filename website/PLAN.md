# Orbo Website — PLAN

Phase 4 of [`ECOSYSTEM.md`](../ECOSYSTEM.md), section 5. Static site source
lives in `website/` inside this repo. **Status (2026-12-29): all steps done.**
Built and verified locally, then published to GitHub Pages and verified
live — originally via a separate public `orbo-site` repo, **now (2027-01-01)
via GitHub Pages Actions from this repo** at
<https://jojin1709.github.io/orbo/> (`.github/workflows/pages.yml`). **Updated 2026-12-29** for the
Installer v1 CLI (status wording on the home, roadmap and apps pages, plus a
new Installer section and internet-register row on the privacy page) and
republished. **Updated 2026-12-30** for the Stage 7a OS toolkit in the new
public `orbo-os` repo (layer scripts + 7a runbook, emulator-verified only; no
GSI flashed or built) on `index.html` and `roadmap.html`, and republished.
**Updated 2026-12-30 (later):** Launcher UX v2 + icon family sync - new
launcher screenshots, coral/cream app icon SVGs, launcher copy on `apps.html`
and alt text on `index.html`, republished (`bd29240`).

## Decision gates (answered 2026-12-28)

1. **Public channel (ECOSYSTEM open decision #1):** GitHub Pages cannot serve
   the private `orbo` repo on a free plan. **Decided (2026-12-28):** a small
   public `orbo-site` repo holding only the published site (copy of `website/`
   without `PLAN.md`), Pages from `main` root, no custom domain for now.
   **Superseded (2027-01-01):** this repo is public and the owner wants
   everything in `jojin1709/orbo` only — the site is published by Pages
   Actions from `website/` here; no separate site repo.
2. **Licence (ECOSYSTEM open decision #5):** **Decided:** GPL-3.0 for the
   Orbo source code; CC BY 4.0 for website content. `LICENSE` files record
   both; publishing to `orbo-site` still happens only in the final gated
   step after local verification.

## Hard rules (non-negotiable)

- **Zero tracking:** no analytics, no cookies, no beacons, no ads, no
  third-party fonts/scripts/CSS/images/CDNs, no social embeds. Everything
  (Manrope, CSS, JS, SVG, screenshots) is served from the same origin.
- JS is optional and minimal: system theme is the default via
  `prefers-color-scheme`; small local script only for the theme toggle
  (stores one preference in browser `localStorage`, never sent anywhere).
  All content and navigation work with JS disabled.
- No cookies and no `localStorage` other than the optional theme preference.
- No fake URLs or promises: **no public releases exist yet**, so download
  CTAs say so and point to the status/roadmap page; repo links are omitted
  while the code repo is private.
- Content is honest: every "shipped" claim matches README/ECOSYSTEM, with
  the emulator-only status and "not tested yet" list stated plainly.

## Design (matches the apps)

- Tokens: off-white `#F5F3EE`, black `#000000`, coral `#FF6B57`; derived
  warm surface greys only (`#ECE8E1` light family / `#262626` dark family,
  same as the app), no other brand colours.
- Manrope variable font, self-hosted (`assets/fonts/manrope_variable.ttf`,
  164 KB) with its OFL 1.1 licence beside it.
- Flat design: cropped large coral circles as the signature shape; no
  gradients, glow, blur, decorative shadows, or stock framework look.
- 8px corners, no pills (status tags use 8px corners too).
- Light + dark themes, responsive from 320px phones to desktop (max-width
  content column with fluid type via `clamp()`).
- Original inline SVG icons per app, drawn for Orbo (no icon packs, no
  stock Android/LineageOS/iOS artwork); screenshots are existing emulator
  captures with dummy data only.
- Accessibility: semantic landmarks, skip link, visible `:focus-visible`
  outline, 48px minimum tap targets, labelled controls, `prefers-reduced-
  motion` honoured, and text/background pairs numerically checked (coral
  never used for body text on off-white).

## Pages (v1)

| File | Purpose |
| :--- | :--- |
| `index.html` | Home: hero (logo, wordmark, tagline, status), what Orbo is, app overview cards, screenshots, privacy summary, roadmap snapshot |
| `apps.html` | Every shipped component (Launcher, Notes, Files, Gallery, Dialer, Messages, Store, Orbo Link) with icon, description, permissions, status |
| `privacy.html` | Zero-tracking rules, permission table, full internet register, what the website itself stores (theme preference only) |
| `roadmap.html` | Phase 0–7 build order with live status, open decisions, "not tested yet" list |
| `404.html` | Friendly not-found page |

Shared: inline SVG logo, footer (licence note, independent-project note),
theme toggle, no external resource requests.

## Structure

```text
website/
├── PLAN.md
├── index.html / apps.html / privacy.html / roadmap.html / 404.html
├── .nojekyll
└── assets/
    ├── css/orbo.css          # tokens, themes, layout, components
    ├── js/orbo.js            # theme toggle only (no dependencies; no year script)
    ├── fonts/manrope_variable.ttf + manrope_ofl.txt
    ├── logo.svg
    ├── icons/*.svg           # original inline-style app icons
    └── screens/*.png         # selected emulator screenshots (dummy data)
```

Screens used (all 1080×2400 emulator captures with dummy data, copied
unchanged): `launcher-light` and `launcher-dark` (home), `notes-light`,
`files-browse`, `gallery-timeline`, `dialer-pad`, `messages-empty` (no SMS
content), `store-catalog` (local signed test catalog with a dummy app), and
`link-light` (Orbo Link with PC Link on, the LAN address, a paired test PC,
and dummy inbox items). `notes-dark` was captured but not used on the site.
The home page shows the nine screenshots; each app row on `apps.html` shows
its own.

## Build steps (commit + push after each)

1. **This PLAN.**
2. **Scaffold + home page:** folder structure, tokens/CSS, self-hosted
   Manrope + OFL, logo, header/footer/theme toggle, `index.html`, local
   server check. Commit + push.
3. **Content pages + assets:** `apps.html`, `privacy.html`, `roadmap.html`,
   `404.html`, app icons, selected screenshots. Commit + push.
4. **Verification + polish:** local 200-check on every page/asset, grep for
   external requests, headless-browser screenshots (desktop + mobile, light
   + dark), overflow/contrast/tap-target checks, no-JS check, docs update
   (README + ECOSYSTEM status). Commit + push.
5. **Publish (separate, gated on decisions #1 and #5 — both answered):**
   create public `orbo-site` repo, push site (without PLAN.md), enable
   GitHub Pages, verify live URL. **Done 2026-12-29:**
   <https://jojin1709.github.io/orbo-site/>. **Superseded 2027-01-01:** to
   redeploy now, push `website/**` changes to `master` in this repo — the
   Pages Actions workflow redeploys automatically (artifact excludes
   `PLAN.md`); live at <https://jojin1709.github.io/orbo/>.
6. **Post-publish layout polish (2026-12-29):** a width sweep (320–1440px,
   5 pages) found the hero and page-head coral circles could sit under text
   at some widths. Fixed in `assets/css/orbo.css`: below 900px the hero
   circles sit in a band under the copy, the page-head dot stays in the
   top-right corner above the heading, and above 900px the heading column
   leaves room for the circle; the wider heading sizes were trimmed so the
   hero stays clear of the circles. Re-verified: 31-job matrix (light/dark,
   desktop/mobile, JS on/off, contrast ≥ 6.27:1) all pass, 55-job width
   sweep has zero text/circle overlaps, overflow, small controls or broken
   images, 28/28 files 200. README's `docs/assets/screens/orbo-light.png`
   was replaced with an actual light-theme capture. Republished to
   `orbo-site`.
7. **PC Link update (2026-12-29):** after PC Link's LAN phase shipped,
   updated the site so it matches README/ECOSYSTEM: `index.html` now says
   eight apps (Orbo Link card, screenshot, 9 shots in the gallery, stats
   "2 Orbo apps with declared INTERNET" with the Store/LAN-socket wording,
   roadmap snapshot with Installer + OS as next, stale "website is being
   prepared" text removed); `apps.html` adds the Orbo Link row (icon,
   `link-light.png`, USB + LAN, `INTERNET` local-socket-only note) and
   changes Store's "only app with INTERNET" tags; `privacy.html` adds the
   Orbo Link permission row, updates the internet register (PC Link shipped,
   `INTERNET` for the local socket only), the stats, and adds a "PC Link"
   rules section; `roadmap.html` marks phase 5 Shipped (emulator-verified
   over USB + TCP, real-phone/physical-LAN pending), answers decision #2,
   and adds PC Link to the "not tested yet" list. New original icon
   `assets/icons/link.svg` (coral interlocking rings) and `link-light.png`
   (the LAN-phase emulator capture). Verification: static audit PASS
   (5 pages, 0 problems, no external refs); 22-job headless-Edge matrix
   (desktop 1440 / mobile 390 / narrow 320, light/dark, JS on/off, toggle,
   contrast) all pass with no overflow, no external requests, font loaded,
   no broken images, no small controls, no circle overlaps, console errors
   none, min contrast 6.57:1; visual spot checks of the new sections.
   Republished to `orbo-site` and live content verified.
8. **Real-phone LAN verification sync (2026-12-29):** after Orbo Link's LAN
   path was verified end-to-end on a physical Android 13 phone over Wi-Fi
   (`SM-A032F`), updated the status wording without touching the privacy
   rules or layout: `index.html` hero note and ecosystem lede now say the
   LAN path was also checked on a physical phone; the roadmap snapshot card
   notes it and that a physical USB cable is still untested; `apps.html`
   lede + new Orbo Link bullet “Verified phone↔PC on real Wi-Fi” (mDNS
   discovery, pairing, status, text push, files both ways up to 3 MB,
   SHA-256 matched; USB emulator-verified, physical cable untested);
   `roadmap.html` lede, phase 5 status (LAN-verified on a physical Android
   13 phone), real-phone QA bullet, and PC Link “not tested yet” bullet
   rewritten with the remaining gaps. Verification: static audit PASS
   (5 pages, 0 problems, no external refs); 22-job headless-Edge matrix
   (1440/390/320, light/dark, JS on/off, toggle) all pass — no overflow,
   no external requests, font loaded, no broken images, no small controls,
   no circle overlaps, no console errors; visual check of the Orbo Link
   section. Republished to `orbo-site` (`6421d87`) and all 29 published
   files + 404 behaviour byte-matched live at
   <https://jojin1709.github.io/orbo-site/>.
9. **Installer CLI status sync (2026-12-29):** after `tools/installer` v1
   shipped (93 tests; real `adb`/`curl` on the emulator; fake `fastboot`
   only, real flashing untested), updated `index.html` (roadmap lede,
   shipped card, OS-only “Next” card), `roadmap.html` (meta description,
   lede, phase 6 row now “CLI shipped” with the real-flashing caveat, split
   the “not tested yet” Installer/OS bullet into Installer + OS bullets),
   `apps.html` (Keep reading card), and `privacy.html` (internet-register
   installer row rewritten from planned to shipped; new “The Installer”
   section with download/verify/sideload/flash rules; Store lede now says
   the one Orbo *app* that talks to an external server). No layout/CSS
   changes. Verification: static audit PASS (5 pages, 0 problems, no
   external refs); 14-job headless-Edge matrix (1440/390/320, light/dark,
   JS off, contrast on privacy/index/roadmap) all pass — no overflow, no
   external requests, font loaded, no broken images, no small controls, no
   overlaps, no console errors, min contrast 6.57:1; visual check of the
   new privacy section. Republished to `orbo-site` (`6728e3c`) and all 29
   published files + 404 behaviour verified byte-matched live at
   <https://jojin1709.github.io/orbo-site/>.
10. **Stage 7a OS toolkit sync (2026-12-30):** the new public `orbo-os` repo
    holds the Stage 7a layer scripts (signed Store catalog + 8/8
    `orbo-installer sideload`, Orbo Launcher as default Home) and the 7a
    runbook; the layer scripts passed 59/59 checks on the `orbo-test`
    emulator only and no GSI has been flashed or built. Updated
    `index.html` (the “OS image” roadmap card reports the Stage 7a tooling
    and its emulator-only status) and `roadmap.html` (phase 7 row notes the
    `orbo-os` tooling, decision 4 card and the “not tested yet” OS bullet
    updated, “Last updated” date). No layout/CSS changes and no new assets.
    verified locally: static audit PASS (5 pages, 0 problems); 23-job
    headless-Edge matrix (1440/390/320, light/dark, JS off, toggle, contrast;
    20 audited jobs + 3 viewport shots) with no overflow, no external
    requests, font loaded, no broken images, no small controls, no overlaps,
    no console errors, min contrast 6.57:1; visual check of the updated OS
    card. Republished to `orbo-site` (`edd2ac4`) and all 29 published files +
    404 behaviour verified byte-matched live at
    <https://jojin1709.github.io/orbo-site/>.
11. **Launcher UX v2 + icon family sync (2026-12-30):** new launcher
    screenshot pair (`assets/screens/launcher-light.png` /
    `launcher-dark.png`) from the `orbo-test` emulator showing the orbit brand
    mark, the sliders Settings button and three Most Used tiles; all eight
    app icon SVGs (`assets/icons/*.svg`) moved to the coral-field / cream-glyph
    family (the launcher icon adds the black orbit core and satellite);
    `apps.html` launcher copy now describes motion, search opening with no
    keyboard until the field is tapped, drag-to-select in the dial and the
    icon family; `index.html` alt text updated. No layout/CSS changes.
    Verified locally: static audit PASS (5 pages, 0 problems); 14-job
    headless-Edge matrix over `index.html` + `apps.html` (1440/390/320,
    light/dark, toggle, contrast; 11 audited jobs + 3 viewport shots) with no
    overflow, no external requests, font loaded, no broken images, no small
    controls, no overlaps, no console errors, min contrast 6.57:1; visual
    check of the launcher row and screenshots section. Republished to
    `orbo-site` (`bd29240`) and all 29 published files + 404 behaviour
    verified byte-matched live at <https://jojin1709.github.io/orbo-site/>.

12. **v1-alpha + hardening sync (2027-01-01):** `v1-alpha` is the latest
    GitHub release (normal, not pre-release); its binaries predate the
    `master` hardening (PC Link protocol v2 commit-reveal + “Pair new PC”
    gate/cap/rate-limit, Store catalog v2 + APK signer checks + pinned
    catalog/OS keys, 96 installer tests, launcher no longer privileged/
    overriding, QEMU ADB loopback). Updated `index.html` (roadmap lede,
    shipped card, OS card now “v1-alpha built”), `apps.html` (Store v2 +
    signer bullets, Orbo Link v2/gate bullet + honest v1-verified/v2-
    unit-tested note), `privacy.html` (Store v2/sequence/expiry/signer,
    PC Link v2 gate, Installer replay-state + pinned-key + generic-manifest
    `--product` flash wording), `roadmap.html` (phases 3/5/6/7, decisions
    1/4, not-tested bullets, Downloads now links v1-alpha, date). The owner
    deleted the `orbo-os` and `orbo-site` repos; `orbo-os` stays deleted
    (references reworded as former/historical). Correction (same day): a
    separate `orbo-site` repo was briefly recreated in error to publish
    this update; per the owner's "everything in `orbo` only" instruction it
    has been deleted again (verified gone), and the site now publishes from this repo via
    `.github/workflows/pages.yml` at <https://jojin1709.github.io/orbo/>
    (`404.html` base updated to `/orbo/`). No layout/CSS changes beyond
    that base fix.

## Out of scope (v1)

CMS, blog, analytics, contact forms, newsletter, accounts, e-commerce,
donations checkout, live catalog/Store integration, public catalog hosting,
custom domain, i18n. (Public APK/OS downloads exist as the `v1-alpha`
GitHub release; the Store signing keypair is generated offline with its
public half pinned — custody/rotation and hosting remain ahead.)
