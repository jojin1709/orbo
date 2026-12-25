# Orbo — PLAN (v1)

Status: **waiting for user's "go" — no app code yet.**
Step 1 (setup) is done and committed separately; this file is the plan for the app.

## Goal

An original Android launcher (later part of a LineageOS-based OS):
Kotlin + Jetpack Compose, `minSdk 26`, works as the default Home app,
launches real installed apps. No internet permission, analytics, ads, or
Google Play services. All work in `E:\orbo`, tooling/caches in `E:\dev`
(see `AGENTS.md`).

## Proposed defaults (confirm or change when you say "go")

- Package id: `org.orbo.launcher` (placeholder — say if you want another)
- `targetSdk`/`compileSdk`: 35+ (required by the `edge-to-edge` skill;
  `minSdk` stays 26)
- Toolchain versions (AGP / Kotlin / Compose): pinned from the
  `android create` template + version catalog at scaffold time, recorded here
  after Step A is built — not guessed in advance
- Font: one OFL-licensed font, name TBD by user (e.g. Inter) — bundled only
  after confirmation
- "Most-used apps": counted locally by Orbo itself (launch counter stored
  on-device). Deliberately avoids `PACKAGE_USAGE_STATS` special access.
  Works with zero permissions; if counting is off, fall back to a
  user-pinned order in Settings. (Alternative requiring usage-access
  permission can be discussed — privacy-first default is local counting.)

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

## Open questions for the "go"

1. Package id `org.orbo.launcher` OK?
2. Font choice (one open-licence font)?
3. Design images: `E:\orbo\design\` was empty at setup — drop images there
   and the `orbo-design` skill will be updated from them.
4. Most-used via local counting (proposed) OK?
5. Any connected device/emulator for Step C/H testing, or build-only for v1?
