---
name: orbo-design
description: Orbo launcher visual design system. Use for any Orbo UI work — colors, shapes, typography, contrast, touch targets, light/dark mode. Original look; must not resemble stock Android, LineageOS, or iOS.
---

# Orbo design

Source of truth for Orbo's look. Created in Step 1 setup from the DESIGN
brief in `AGENTS.md`.

## Images — viewed 2026-12-25 (now in `design/`)

Copied into `E:\orbo\design\`:
- `Orbo Launcher Light and Dark Themes.png` — light + dark window mockups.
- `Minimalist Coral Smartphone UI Duo.png` — phone lock screen + home screen.

What they show (apply only where DESIGN text below doesn't override):

- **Brand**: small filled coral circle + bold "Orbo" wordmark, top-left.
- **Greeting**: very large bold greeting ("Good morning, Jojin" /
  "Good afternoon!"), smaller muted subtitle beneath ("Find anything,
  launch faster." / date line). Name "Jojin" appears in the phone mockup.
- **Large coral semicircles cropped at screen edges** are the signature
  shape: bottom-left on the lock screen, top-right on home, plus a pale
  beige/greige secondary semicircle overlapping it. A tiny coral
  quarter-circle peeks at the bottom-right corner of the light/dark
  window mockups — consistent with the coral corner handle for the dial.
  NOTE: the secondary pale circle has no token in the brief; don't invent
  a 4th brand color without user approval — flag it.
- **Cards/tiles**: flat filled rounded squares/rectangles, light grey on
  off-white (light mode) / dark grey on black (dark mode), single-color
  icons (black in light, white in dark), label under each tile.
  Section headers ("Quick Access", "Most Used") bold at left with a
  muted "See all →" at right.
- **Most-used row**: black rounded-square tiles with white icons and
  labels under them (phone mockup). These are *real dynamically installed
  apps* in the real app — never hard-coded fake tiles.
- **Dark mode**: true black background, white text/icons, coral unchanged.

Mockup artifacts — **do not implement**:
- Desktop window chrome in the light/dark image (minimize/maximize/close
  buttons, ⌘K chip) — it's a desktop mockup, not phone UI.
- Weather ("24°C") on the phone home mockup — v1 has no location/weather
  (and no INTERNET permission); out of scope.
- Notification counts, torch/camera shortcuts, huge stacked clock and
  lock icon/"Swipe up to unlock" on the phone left image — that's the
  **lock screen, a later OS phase, not this app**.
- Phone frames, drawn status bars, battery % and the drawn gesture bar —
  never draw a fake status bar; use real system bars/insets.

### Where images and DESIGN text differ, the text wins

- Search bar and cards: **8dp corners, no pill shape** (even if a reference
  image shows a pill).
- **No YouTube branding** (no logo, red/white player chrome, or look-alike).
- **Don't draw a fake status bar** — use the real system bars (edge-to-edge
  insets), never a drawn imitation in the app UI.
- The lock screen in any reference is for the **later OS phase, not this
  app** — do not implement a lock screen in Orbo v1.

## Tokens

| Token | Value | Use |
|---|---|---|
| Off-white | `#F5F3EE` | Light-mode background, dark-mode text |
| Black | `#000000` | Light-mode text, dark-mode background |
| Coral | `#FF6B57` | Large shapes, corner handle, half-circle dial accents |

- Corner radius: 8dp.
- Flat only: large coral circle shapes. No gradients, glow, blur, shadows
  used as decoration, or stock Material look/components styling.
- Typography: **Manrope** (open licence) — bundled in the app with its OFL
  licence file included. No font switching per screen.
- Icons: original Orbo icons only. Never use stock Android / LineageOS /
  iOS icon sets or look-alikes.
- Light and dark mode both required, driven by the same three tokens.
  Dark-mode token mapping (proposed, verify contrast): background black,
  primary text off-white, coral unchanged for shapes.
- Derived functional neutrals (recorded 2026-12-26 in Step H review): warm
  surface greys derived from off-white/black for cards, dialogs and the
  secondary circle (`Color.kt`: light #ECE8E1 family / dark #262626 family),
  the standard Material error palette, and a 35% black scrim behind the
  dial. These are surfaces/states only — brand color stays the three tokens
  above; new colors need the same explicit recording before use.

## Layout rules (v1)

- Home: greeting + date prominent; most-used apps pinned at the bottom.
- Search bar: flat field with **8dp corners — never a pill** (the phone
  mockup's pill search is overridden by DESIGN text). Cards likewise 8dp.
- Swipe up on home opens search.
- Coral corner handle (minimum 48dp touch target) opens the half-circle
  app dial.
- Everything tappable is at least 48dp.

## Accessibility / contrast cautions

- Coral `#FF6B57` on off-white `#F5F3EE` is low contrast for text. Coral is
  for large filled shapes/handles, **not** body text on off-white. Verify
  every text/background pair numerically before calling it accessible;
  do not claim contrast passes without computing it.
- Keep greeting/date/text in black (light) or off-white (dark).
- Every icon-only control needs a content description.

## Anti-patterns (reject in review)

- Material default cards/buttons/typography scales that make Orbo look stock.
- Gradients, glow, blur, drop-shadow decoration.
- iOS-like tab bars, Android gesture pill copied as decoration, LineageOS
  motifs.
- Any color outside the three tokens without user approval.
