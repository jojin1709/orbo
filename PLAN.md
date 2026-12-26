# Orbo — PLAN (v1)

Status: **Steps A–H done (2026-12-26) — launcher v1 complete, emulator-verified.**
Step H: reviewer-agent pass (2 High fixed: HOME now resets navigation/search/
dial to root via `onNewIntent`; Most-Used tiles size adaptively so 4 fit
360dp screens), plus Medium fixes — backup disabled (`allowBackup=false`, so
launch history/greeting name never leave the device via cloud backup),
reset-most-used confirmation dialog, system-bar icon polarity follows the
in-app theme override, 48dp greeting/hint/dialog targets, greeting clock
refreshes every 30s, coral circle lowered so dark-mode greeting stays
readable, dial radius adapts to short screens, disabled apps filtered out,
icons load off the main thread, search scroll reset guarded for empty
results, radio/scrim/search semantics labels. Short 150–300ms animations
(search entry, dial tiles) read the system animator scale and run at 0ms
when animations are off (toggle exercised). Original coral-orbit adaptive
icon replaces the stock template icon (legacy WebPs removed). README now
lists only built features and an explicit not-tested list. Verified on
`orbo-test` light/dark with screenshots + clean logcat; real-phone,
TalkBack, rotation/font-scale, landscape, and pre-API-29 default-role
paths remain untested.
Design Kit extraction (2026-12-26): `:design-kit` Android library module
(`org.orbo.designkit`) created; colors, theme (light/dark, 8dp shapes),
Manrope font + OFL, animation-duration helper and the coral circle
background moved verbatim from the launcher. Launcher depends on it via
`implementation(project(":design-kit"))`. Verified identical before/after
home screenshots (light + dark) on `orbo-test`, search/settings/dial spot
checks, unit tests green, merged manifest still free of INTERNET. No
behavior change intended.
Step G: in-app Settings screen (gear button top-right on Home): theme
System/Light/Dark override persisted locally, greeting name edit, default
Home status + ROLE_HOME request flow, reset most-used (with confirmation),
Phone Settings moved here from Home, About (version + privacy statement).
Verified on `orbo-test`: theme override darkens Home while system stays
light (circle/tile colors follow the app theme), name edit reflects on
Home, reset clears tiles, Phone Settings opens system Settings, logcat clean.
Step F: half-circle app dial from a coral corner handle (88dp target,
inset above the navigation bar). Tap toggles it; dragging up-left from the
handle also opens it (a horizontal edge swipe has no upward component, so
system Back gestures don't trigger it). Tiles sit on a 190dp arc from the
handle focal point, 56dp targets, most-used apps (fallback: first apps
A–Z); outside-tap, Back, or launching a tile closes it. Verified on
`orbo-test` light + dark; screenshots in `test-shots/`; logcat clean.
Step E: swipe up (or tap the 8dp search bar) opens search with keyboard
auto-focused; results filter as you type (label/package, case-insensitive),
empty query shows all apps A–Z, no-results state, tap or keyboard Enter
(launches first result) opens an app, Back closes search (first Back hides
the keyboard, second closes), swipe down from the search bar closes too.
The long all-apps list was removed from Home — greeting/date, coral
circles, search bar, Most Used and the small Phone Settings text button
(black on light / off-white on dark) remain; with no launch history, all
apps are one tap/swipe away in search. Greeting name now sits on its own
line so long names wrap cleanly. Verified on `orbo-test` (see test-shots);
logcat free of Orbo crashes. Note: `pm query-activities` on this image
does not return Android Keyboard (AOSP), so Calendar is the first result.
Step D: most-used row at the bottom (local on-device launch counting, no
permissions; ordering unit-tested), large cropped coral circles behind the
home content (text readable in light + dark), optional on-device greeting
name set via a tap-the-greeting dialog (stored locally, never hardcoded),
Phone Settings reduced to a small text button. Verified on the `orbo-test`
emulator (API 36): launches counted, tiles launch apps, name persists across
reinstall, light/dark screenshots in `test-shots/` (gitignored), logcat
free of Orbo crashes. Emulator System UI ANRs occurred during first boot;
none were Orbo crashes.
Step C: HOME/DEFAULT intent-filter + singleTask, narrow `<queries>`
(MAIN/LAUNCHER, no broad package-query permission), real installed-app
list (PackageManager, self filtered) with launch intents, greeting+date,
empty state, “Phone Settings — switch launcher” button, root Back
consumed so Back never closes the launcher. Verified by build, unit
test, merged-manifest checks, and light/dark preview renders.
Not device-tested (no phone connected): actual HOME role choice,
app launching, icon loading, and Back behavior on hardware.
Step B: Orbo tokens (off-white/black/coral, 8dp shapes), Manrope variable
font bundled (`res/font/manrope_variable.ttf`, OFL in `res/raw/manrope_ofl.txt`),
light/dark schemes, edge-to-edge (already in template; Scaffold/top-bar
insets audited), light+dark previews rendered and viewed. Merged manifest
verified: no INTERNET permission. Not device-tested (no phone connected).
Step 1 (setup) is done and committed separately; this file is the plan for the app.

Confirmed by user: package `org.orbo.launcher`; font **Manrope** bundled in
the app with its OFL licence; most-used counted locally on-device, no extra
permissions; testing on the user's real phone over USB (no emulator); git
local name `Jojin John` (email unchanged).
Design rechecked before Step A: `design/` still has no images (only
README) — agent cannot view images that aren't there. Text wins over any
future images: 8dp search bar/cards (no pill), no YouTube branding, no fake
status bar, lock screen is a later OS phase (not this app).

## Goal

An original Android launcher (later part of a LineageOS-based OS):
Kotlin + Jetpack Compose, `minSdk 26`, works as the default Home app,
launches real installed apps. No internet permission, analytics, ads, or
Google Play services. All work in `E:\orbo`, tooling/caches in `E:\dev`
(see `AGENTS.md`).

## Proposed defaults (confirm or change when you say "go")

- Package id: `org.orbo.launcher` (confirmed by user)
- `targetSdk`/`compileSdk`: 36 (≥35 required by the `edge-to-edge` skill;
  `minSdk` stays 26). Step A note: template defaulted to 37, but the SDK
  repo ships that platform as `android-37.0` while AGP 9.0.1 looks up hash
  `android-37` (and is tested only to 36.1) — build failed on exactly that,
  so compile/target were set to 36. Revisit when AGP/platform naming settles.
- Toolchain versions (AGP / Kotlin / Compose): pinned from the
  `android create` template + version catalog at scaffold time, recorded here
  after Step A is built — not guessed in advance
- Font: **Manrope** — bundled in the app, OFL licence included (confirmed)
- "Most-used apps": counted locally by Orbo itself (launch counter stored
  on-device, no extra permissions — confirmed). Deliberately avoids
  `PACKAGE_USAGE_STATS` special access. Works with zero permissions.

## Steps (small; after each: build, fix, commit, show output)

### A. Scaffold
- `android create empty-activity` into `E:\orbo` (minSdk 26), package above,
  `local.properties` pointing at `E:\dev\android-sdk` (gitignored).
- Install only the compile platform/build-tools the template needs via
  `android sdk install`, into `E:\dev\android-sdk`.
- Build: `gradlew assembleDebug` with `GRADLE_USER_HOME=E:\dev\gradle-home`.
  Commit scaffold only.

### B. Theme + edge-to-edge
- Orbo tokens: `#F5F3EE` / `#000000` / `#FF6B57`, 8dp corners, flat large
  coral circles, no gradients/glow/blur, custom (non-stock-Material) shapes.
- Light + dark palettes from the same tokens; verify text/background
  contrast (coral not used for body text on off-white).
- Edge-to-edge + insets handling (skill shown in Step 1 report).
- Build + screenshot via `android preview`/emulator when available. Commit.

### C. Home app basics
- Manifest: `MAIN` + `HOME` + `DEFAULT` category so Orbo can be the default
  Home app; `<queries>` for launcher apps (`MAIN`/`LAUNCHER`).
- Home screen: greeting (time-aware), date, empty-state handling.
- App list from `PackageManager`; launch via launch intent; handle apps
  with no launch intent gracefully.
- Build + verify on emulator/device: set as Home app, press Home, launch
  two real installed apps. Commit.

### D. Most-used row (bottom of home)
- Local launch counter (on-device storage), most-used at the bottom,
  48dp+ targets, works with no permission granted. Commit.

### E. Swipe up → search
- Upward swipe gesture on home opens search; filters installed apps
  as you type; tap launches; back/empty query returns home. Commit.

### F. Half-circle dial
- Coral corner handle (48dp+ target); opens a half-circle dial of apps
  arranged on the arc; tap launches; dismiss by swipe/tap-outside/back.
  Commit.

### G. Basic settings
- Theme: Follow system / Light / Dark (persisted locally).
- "Set as default Home app" action (ROLE_HOME flow where available,
  falls back to system settings intent).
- About: Orbo version, no-ads/no-tracking statement. Commit.

### H. Verify + harden
- `reviewer` subagent pass: UI match vs `orbo-design`, accessibility
  (48dp, content descriptions, contrast, font scaling), privacy
  (manifest has no INTERNET, no analytics/ads/GMS), bugs.
- Tests per `testing-setup` skill (shown to user first): unit tests for
  search filtering / most-used ordering, Compose UI test for home.
- Final build output shown; install + set-as-default verified on a real
  emulator/device if one is connected (state honestly if none is).

## Resolved by user's "go"

1. Package id `org.orbo.launcher` — confirmed.
2. Font: Manrope, bundled with OFL licence.
3. Most-used: local on-device counting, no extra permissions.
4. Testing: real phone over USB, no emulator.
5. Design images: rechecked `design/` before Step A — still no images
   present (agent cannot view missing images). Text-over-image precedence
   rules are recorded in the `orbo-design` skill. Drop images into
   `design/` later and the skill will be updated from them.
