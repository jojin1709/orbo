---
name: orbo-design
description: Orbo launcher visual design system. Use for any Orbo UI work — colors, shapes, typography, contrast, touch targets, light/dark mode. Original look; must not resemble stock Android, LineageOS, or iOS.
---

# Orbo design

Source of truth for Orbo's look. Created in Step 1 setup from the DESIGN
brief in `AGENTS.md`.

## Images — not available at creation

`E:\orbo\design\` did not exist / contained no images when this skill was
created (2026-12-25). The agent **cannot see any design images**.
When the user drops images into `E:\orbo\design\`, read them and update
this skill with what they show (layout, spacing, dial geometry, handle
placement) before implementing those screens. Until then, build only from
the tokens/rules below and state that images were missing.

## Tokens

| Token | Value | Use |
|---|---|---|
| Off-white | `#F5F3EE` | Light-mode background, dark-mode text |
| Black | `#000000` | Light-mode text, dark-mode background |
| Coral | `#FF6B57` | Large shapes, corner handle, half-circle dial accents |

- Corner radius: 8dp.
- Flat only: large coral circle shapes. No gradients, glow, blur, shadows
  used as decoration, or stock Material look/components styling.
- Typography: one open-licence font only (name confirmed in `PLAN.md`
  before bundling). No font switching per screen.
- Icons: original Orbo icons only. Never use stock Android / LineageOS /
  iOS icon sets or look-alikes.
- Light and dark mode both required, driven by the same three tokens.
  Dark-mode token mapping (proposed, verify contrast): background black,
  primary text off-white, coral unchanged for shapes.

## Layout rules (v1)

- Home: greeting + date prominent; most-used apps pinned at the bottom.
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
