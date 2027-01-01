# Orbo System UI (Quick Settings, shade, status bar) - design + feasibility

**Status (2026-12-31): design note plus a first-pass static RRO skeleton
(included in the built+verified v1-alpha image, never booted). No Quick
Settings layout, tile glyph, font, blur removal or live SystemUI theming is
implemented or verified.** Written after a
request to restyle the Android Quick Settings panel "in our style" and to
customise everything that still looks stock. The only code-side piece is the
resource-only `OrboThemeOverlay` + `OrboSystemUiOverlay` token/radius skeleton
in [`vendor-orbo/`](vendor-orbo/) (static checks only; see its README).

## Short answer

The Quick Settings panel, notification shade, status bar, lock screen and
volume dialog are **System UI** - they are drawn by `com.android.systemui`,
which is part of the Android system image, not an app. No launcher (Orbo or
any other) can change how they look on Android. On the stock Android 16
`orbo-test` emulator they will keep the stock Material look no matter what is
installed.

What an ordinary app *can* do is small:

- Add its own **Quick Settings tiles** (via `TileService`, permission
  `BIND_QUICK_SETTINGS_TILE`), which the user can optionally add from the
  panel's edit screen. They sit in the stock panel and do not restyle it.
- Draw its own content in its own theme (already true for every Orbo app).
- Keep edge-to-edge bars transparent so the Orbo background shows behind the
  status-bar icons (already true for Orbo Launcher).

Full Orbo styling of the panel is therefore an **OS feature**, the same
category as the Google-free OS itself: it needs the Stage 7b build (see
[`PLAN.md`](PLAN.md)) and a device to test on. Neither exists yet.

## What an Orbo OS build (Stage 7b) would theme

Implemented in the LineageOS source tree (Stage 7b) as a SystemUI resource
overlay / themed resources, then verified only on a real running build:

| Surface | Orbo treatment |
| :--- | :--- |
| Quick Settings panel | Off-white `#F5F3EE` (light) / true black `#000000` (dark) sheet, **8dp corners**, no pills, no blur or glow; coral `#FF6B57` only for active/enabled tiles and the brightness track |
| QS tiles (label + state) | Original Orbo glyphs (Wi-Fi, Bluetooth, torch, airplane, DND, rotation, cast, location, hotspot, battery saver, ...), drawn as flat vector paths; on/off state shown by the coral tile fill with off-white/black icon (contrast checked), not by stock Material You shapes |
| Brightness slider | Flat coral fill on a warm-grey track, 8dp corners, 48dp touch height |
| Tile grid / layout | Same 3x2 (or 4-column on tablets) structure users expect, so muscle memory and accessibility services keep working; labels in Manrope (font bundled into SystemUI) |
| Date / clock header | Manrope ExtraBold, matching the launcher greeting typography |
| Status bar | Coral battery accents, off-white/black icons following the light/dark theme, original signal/Wi-Fi/battery glyphs |
| Notification cards / shade | 8dp cards on the warm-grey surface family, coral accent for the active/primary action, no elevation shadows beyond what is needed for separation |
| Lock screen / volume / power menu | Same tokens (off-white/black, coral accent, 8dp), Manrope clock, no blur |
| System animations | Short (90-300 ms), no ambient loops; honour the system animator scale as the launcher does |

Non-negotiables for this work:

- **Accessibility first**: contrast ratios checked numerically in both themes
  (text and state indicators must stay readable, not just on-brand);
  touch targets >= 48dp; no state conveyed by colour alone (on/off also has
  an icon/label cue).
- **Flat, no effects**: no gradients, glow, glass blur or decorative shadows.
- **Light + dark** are both first-class themes, switched by the system theme
  (not a separate Orbo setting inside SystemUI).
- **No functional changes**: tile behaviour, notifications, lock screen
  security and emergency features stay stock. The theming is visual only.
- **Open source**: changes are patches/overlays on the LineageOS tree, kept
  in the repo (not bundled Google or stock OEM assets).

## Staged plan (after Stage 7b exists)

| Step | What | Needs | Verifiable now? |
| :--- | :--- | :--- | :--- |
| SU0 | **Token audit + SystemUI theme spec** - map every SystemUI colour/corner/font resource to Orbo tokens or "leave stock for safety"; list every glyph to redraw | Nothing new | Design only, partly doable now |
| SU1 | **SystemUI resource overlay** - colour tokens, 8dp shapes, Manrope font, light/dark; no layout changes yet. First-pass static skeleton only: framework `system_*` tokens + SystemUI shell colour and 8dp radius dimens in `vendor-orbo/overlay/` (`aapt2` compile/link check; no Material dynamic palette, font, blur or layout work yet) | Stage 7b source tree + Linux builder + a device/GSI that boots | Static compile/link only, never applied |
| SU2 | **QS panel + tiles** - original glyph set, coral active state, flat brightness slider, no blur | SU1 | No |
| SU3 | **Status bar + shade + lock screen** - icons, notification cards, volume; accessibility + contrast review | SU1/SU2 | No |
| SU4 | **Device pass** - screenshot matrix (light/dark, QS collapsed/expanded, edit mode, lock screen, notifications, RTL), TalkBack smoke test, contrast script, regressions | A booting Orbo OS on real hardware | No |
| SU5 | **Optional Orbo tiles** (app-level, works on stock Android too) - e.g. a tile to open the app dial or search; user-added from the QS edit screen | Decided separately | Yes, on `orbo-test` |

## Honest status

- **Only the static RRO skeleton exists** (`vendor-orbo/overlay/`: framework
  `system_*` colour tokens, `system_bar_background_opaque`, 8dp radii; checked
  with `aapt2 compile`/`link` in isolation and built into the v1-alpha GSI,
  **never booted, enabled on a device or seen live**). SU0-SU5 remain
  otherwise unimplemented: no QS
  tile glyphs/states, layout, Manrope font, blur removal, lock-screen or
  volume work, and no Material dynamic palette overrides. On the current
  stock Android 16 emulator the Quick Settings panel stays stock.
- **Blocked** on a booted v1-alpha/device pass (the first Stage 7b image was
  built on Azure) - see
  [`PLAN.md`](PLAN.md) decisions 7-D1/7-D2 (the former sibling `orbo-os`
  repo was deleted by the owner and is no longer online).
- An app-level Quick Settings tile (SU5) is the only piece that could be
  built and verified on `orbo-test` today; it would not change the panel's
  look. Decide whether that is worth doing in the meantime.
