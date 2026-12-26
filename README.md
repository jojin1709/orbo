<p align="center">
  <img src="docs/assets/logo.svg" width="120" height="120" alt="Orbo Logo" />
</p>

<h1 align="center">Orbo</h1>

<p align="center"><em>Find anything, launch faster.</em></p>

<p align="center"><em>An original Android launcher — flat coral shapes, calm typography, and your most-used apps always within reach. Later to become part of a LineageOS-based OS.</em></p>

<p align="center">
  <a href="https://developer.android.com"><img src="https://img.shields.io/badge/Android-minSdk%2026-000000?style=flat-square&amp;logo=android&amp;logoColor=white" alt="Android minSdk 26"></a>
  <a href="https://kotlinlang.org"><img src="https://img.shields.io/badge/Kotlin-2.3.20-7F52FF?style=flat-square&amp;logo=kotlin&amp;logoColor=white" alt="Kotlin 2.3.20"></a>
  <a href="https://developer.android.com/compose"><img src="https://img.shields.io/badge/Jetpack%20Compose-BOM%202026.03.01-FF6B57?style=flat-square&amp;logo=jetpackcompose&amp;logoColor=black" alt="Jetpack Compose"></a>
  <a href="#privacy"><img src="https://img.shields.io/badge/Privacy-No%20INTERNET%20permission-000000?style=flat-square&amp;logo=adblock&amp;logoColor=white" alt="No INTERNET permission"></a>
  <a href="app/src/main/res/raw/manrope_ofl.txt"><img src="https://img.shields.io/badge/Font-Manrope%20OFL%201.1-30363d?style=flat-square" alt="Manrope font, OFL 1.1"></a>
  <br>
  <a href="https://github.com/jojin1709/orbo"><img src="https://img.shields.io/github/stars/jojin1709/orbo?style=social" alt="GitHub stars"></a>
  <a href="https://github.com/sponsors/jojin1709"><img src="https://img.shields.io/github/sponsors/jojin1709?style=social&amp;label=Sponsor" alt="GitHub Sponsors"></a>
</p>

<p align="center">Kotlin + Jetpack Compose · No analytics, ads, or Google Play services · Light &amp; dark · Local-only “most used”</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#design">Design</a> ·
  <a href="#build">Build</a> ·
  <a href="#privacy">Privacy</a> ·
  <a href="#status--roadmap">Status</a>
</p>

<p align="center">Made in India 🇮🇳 by <a href="https://github.com/jojin1709">JOJIN JOHN</a> · <a href="https://github.com/sponsors/jojin1709">❤️ Sponsor me</a></p>

<sub>Orbo is an original launcher. It is designed to look like itself — not stock Android, LineageOS, or iOS. It works as the default Home app and launches your real installed apps.</sub>

---

## Features

- **Home screen, minus the clutter** — a time-aware greeting and date up top, with your **most-used apps pinned at the bottom**.
- **Swipe up to search** — one upward swipe opens search across every installed app. Tap a result and it just launches.
- **Half-circle app dial** — a coral corner handle opens a half-circle dial of apps arranged on the arc. Big 48dp+ targets, no tiny icons.
- **Real Home app** — declares `MAIN` + `HOME` so Orbo can be set as the default launcher (Step C, in progress).
- **Private by construction** — **no `INTERNET` permission**, no analytics, no ads, no Google Play services. “Most used” is counted locally on-device, so nothing to ask permission for.
- **Light & dark, edge-to-edge** — true off-white/black themes with real system-bar insets. No fake status bars, ever.
- **One bundled font** — Manrope (variable, OFL) ships inside the app. No downloads at runtime.

<sub>Planned for v1, per <a href="PLAN.md">PLAN.md</a>: home screen, swipe-up search, half-circle dial, and basic settings (theme + set-as-default Home app). Widgets, folders, and icon packs are out of scope for v1.</sub>

---

## Screenshots

Current home screen (Step&nbsp;E) on the `orbo-test` emulator — cropped coral circles, greeting with on-device user name, the 8dp search bar (swipe up or tap for the full A–Z app search), Most Used tiles at the bottom, and the small Phone Settings shortcut, in light and dark.

| Light | Dark |
| :---: | :---: |
| <img src="docs/assets/screens/orbo-light.png" alt="Orbo light theme preview" width="100%" /> | <img src="docs/assets/screens/orbo-dark.png" alt="Orbo dark theme preview" width="100%" /> |
| **Light — `#F5F3EE` / `#000000`** | **Dark — `#000000` / `#F5F3EE`** |

Reference design mockups live in [`design/`](design/): [light & dark themes](design/Orbo%20Launcher%20Light%20and%20Dark%20Themes.png) and the [phone home screen](design/Minimalist%20Coral%20Smartphone%20UI%20Duo.png) (its lock-screen half is a later OS phase, not this app).

---

## Design

Three brand colors. Nothing else is decoration.

| Token | Value | Use |
| :--- | :--- | :--- |
| Off-white | `#F5F3EE` | Light background, dark-mode text |
| Black | `#000000` | Light text, dark background |
| Coral | `#FF6B57` | Large circles, corner handle, dial accents |

- **Flat** — large coral circle shapes cropped at the edges. No gradients, glow, blur, or stock-Material styling.
- **8dp corners** on the search bar and cards. No pills.
- **Manrope** everywhere, bundled with its [OFL licence](app/src/main/res/raw/manrope_ofl.txt).
- **Original icons only**, touch targets of at least **48dp**, light and dark mode.
- Coral is for big shapes — never body text on off-white (contrast first).

The full rules are in [`AGENTS.md`](AGENTS.md) and [`.opencode/skills/orbo-design/SKILL.md`](.opencode/skills/orbo-design/SKILL.md). Where a mockup and the written design disagree, the written design wins: no pill search, no YouTube branding, no fake status bar.

---

## Build

> This is a private repository — you'll need access to clone it.

**Prerequisites:** JDK 17+, Android SDK (API 36 platform + build-tools), Git.

```powershell
git clone https://github.com/jojin1709/orbo.git
cd orbo

# Point Gradle/SDK at your local SDK (never commit local.properties)
#   sdk.dir=<your-android-sdk-path>
.\gradlew.bat assembleDebug
```

The debug APK lands at `app\build\outputs\apk\debug\app-debug.apk`. Install it on a phone with `adb install -r app\build\outputs\apk\debug\app-debug.apk`.

On the author's machine everything lives on `E:` — SDK in `E:\dev\android-sdk`, Gradle cache in `E:\dev\gradle-home`, temp in `E:\dev\temp` (see `E:\dev\set-orbo-env.ps1`). Nothing is written to other drives.

| Layer | Tech |
| :--- | :--- |
| Language / UI | Kotlin 2.3.20 · Jetpack Compose (BOM 2026.03.01) |
| Components | Material 3 primitives, fully re-tokenized in Orbo colors/type/shapes |
| Build | Gradle 9.1.0 · Android Gradle Plugin 9.0.1 · `compile/targetSdk 36`, `minSdk 26` |
| Font | Manrope variable (bundled, SIL OFL 1.1) |

---

## Privacy

- **No `INTERNET` permission** — verified in the merged manifest (`aapt2 dump permissions` shows only AndroidX's own internal permission).
- **No analytics, ads, tracking, or Google Play services.** No accounts, no sync, nothing leaves the phone.
- **Permissions only when needed** — and Orbo keeps working when they're denied. “Most used” needs none at all (local on-device counting).
- The `orbo-design` accessibility rule is part of the build culture here: 48dp targets, content descriptions, and contrast checked numerically, not eyeballed.

---

## Status & Roadmap

| Step | What | State |
| :--- | :--- | :--- |
| 1 | Setup: rules, skills, subagents, SDK on `E:\dev` | ✅ Done |
| A | Scaffold `org.orbo.launcher` (minSdk 26), first debug build | ✅ Done |
| B | Theme tokens, bundled Manrope + OFL, light/dark, edge-to-edge, previews | ✅ Done |
| C | Home-app basics: greeting/date, real app list, launch intents | ✅ Done |
| D | Most-used row (local counting, bottom of home) | ✅ Done |
| E | Swipe up → search | ✅ Done |
| F | Half-circle dial from the coral corner handle | 🚧 Next |
| G | Basic settings (theme, set as default Home app, about) | ⏳ Planned |
| H | Review (UI match, accessibility, privacy), tests, on-device verification | ⏳ Planned |

Details and decisions live in [`PLAN.md`](PLAN.md). Work happens in small steps — each one builds, fixes, and commits before the next begins.

---

## Project Layout

```text
app/src/main/kotlin/org/orbo/launcher/
├── MainActivity.kt          # edge-to-edge entry point
└── ui/
    ├── theme/               # Color / Type (Manrope) / Theme tokens
    └── main/                # template screen (replaced by home UI in Step C)
design/                      # reference mockups
docs/assets/                 # logo + README screenshots
.opencode/skills/            # orbo-design + pinned Android skills
.opencode/agents/            # ui-designer · compose-dev · reviewer
```

---

## License & Policies

Orbo's own source licence has not been chosen yet (private repo — a `LICENSE` file will be added before any public release). The bundled **Manrope** font is under the [SIL Open Font License 1.1](app/src/main/res/raw/manrope_ofl.txt) © 2018 The Manrope Project Authors.

- [AGENTS.md](AGENTS.md) · [PLAN.md](PLAN.md) · [Manrope OFL](app/src/main/res/raw/manrope_ofl.txt)

<p align="center">
  <sub>Developed by <strong>JOJIN JOHN</strong> · Independent project, not affiliated with Google, LineageOS, or Apple.</sub>
</p>
