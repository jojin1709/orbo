# Orbo — project rules

Orbo is an original Android launcher that will later become part of a
LineageOS-based OS. It must not look like Android (stock), LineageOS, or iOS.

## Disk rule (hard rule)

- Work only in `E:\orbo`.
- Put everything else under `E:\dev`:
  - Android SDK: `E:\dev\android-sdk` (`ANDROID_HOME` / `ANDROID_SDK_ROOT`)
  - Android CLI: `E:\dev\android-cli\android.exe` (always pass `--sdk=E:\dev\android-sdk`)
  - Gradle cache: `E:\dev\gradle-home` (`GRADLE_USER_HOME`)
  - `ANDROID_USER_HOME`: `E:\dev\android-user-home`
  - Temp files: `E:\dev\temp` (`TEMP` / `TMP`)
  - Downloads: `E:\dev\downloads`
  - Env helper: `E:\dev\set-orbo-env.ps1` (dot-source it in each PowerShell session)
- Don't write to other drives. If a tool forces a write outside `E:\`, stop and tell the user.
- Don't delete or format anything. Removing an empty directory just created by setup is the only exception.
- Git (2.56.1) and JDK 17.0.21.1 already exist on C: and are used read-only/execute-only;
  nothing new is written there by this project. Ask before installing portable copies on E:.

## Docs (don't guess commands)

- OpenCode: https://opencode.ai/docs (agents: /docs/agents/, skills: /docs/skills/)
- Android agents/CLI: https://developer.android.com/tools/agents
  (CLI download, `android skills list/add --long --project`, `android sdk ...`)
- Use `android docs search` / official docs instead of guessing APIs.

## Skills

Only these skills may be used. No other third-party skills.

| Skill | Location | Purpose |
|---|---|---|
| `orbo-design` | `.opencode/skills/orbo-design/` | Orbo visual design (this project) |
| `edge-to-edge` | `.opencode/skills/edge-to-edge/` | System bars / insets / IME. NOTE: requires targetSdk 35+ |
| `jetpack-compose-performance` | `.opencode/skills/jetpack-compose-performance/` | Compose performance |
| `adaptive` | `.opencode/skills/adaptive/` | Adaptive UI across sizes/devices |
| `testing-setup` | `.opencode/skills/testing-setup/` | Test strategy/infrastructure |

Show each skill to the user before using it. (Shown in the Step 1 setup report; not yet applied to code.)

Subagents live in `.opencode/agents/`: `ui-designer`, `compose-dev`, `reviewer`.

## Design

- Colors: off-white `#F5F3EE`, black `#000000`, coral `#FF6B57`.
- Flat design, large coral circle shapes, 8dp corner radius.
- One open-licence font only: **Manrope** — bundled in the app, with its
  OFL licence file included in the repo/app.
- Original icons only — no stock/Android/iOS icon sets.
- No gradients, glow, blur, or stock Material look.
- Light and dark mode.
- Touch targets at least 48dp.
- Coral is for large shapes/handles; do not use it for body text on off-white
  until contrast is verified (see `orbo-design` skill).

## App (v1 scope only)

- Kotlin + Jetpack Compose, `minSdk 26`.
- Home screen: greeting, date, most-used apps at the bottom.
- Swipe up to open search.
- Half-circle app dial opened from a coral corner handle.
- Basic settings.
- Must work as the default Home app and launch real installed apps.

Out of scope for v1: widgets, folders, icon packs, cloud sync, accounts,
anything not listed above.

## Rules

- No `INTERNET` permission, no analytics, no ads, no Google Play services.
- Ask permissions only when needed, and the app must work if denied.
- Small steps. After each step: build, fix errors, commit.
- Never say something works unless you ran it. Show the output.
- `PLAN.md` first; wait for the user's "go" before writing app code.
