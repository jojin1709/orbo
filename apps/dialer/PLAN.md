# Orbo Dialer — PLAN

New module `apps/dialer` (Gradle `:dialer`, package `org.orbo.dialer`),
built on `:design-kit`. Small steps; each builds, tests, commits and pushes.
**No `INTERNET` permission; `allowBackup="false"`.**

## Access model (hard rules)

- **No phone-call permission for v1.** Placing calls uses
  `Intent.ACTION_DIAL` with the system dialer/Telecom, so basic dialing and
  emergency numbers work with **zero permissions granted**. No `CALL_PHONE`,
  no `ANSWER_PHONE_CALLS`, no `MODIFY_PHONE_STATE`.
- **Contacts and call log are optional**, read-only, and requested at the
  moment the user opens those views:
  - API 33+ / all APIs: `READ_CONTACTS` and `READ_CALL_LOG` as needed.
  - Denied state keeps the dial pad fully usable and explains what is hidden.
- **No default-dialer / `ROLE_DIALER` claim in v1.** Becoming the default
  dialer brings platform obligations (incoming-call UI via `InCallService`,
  call notification, voicemail/MMS coordination) that require a dedicated
  review and real-SIM testing (ECOSYSTEM open decision #3). v1 is an
  unprivileged, privacy-first dialer.
- No analytics, no GMS, no network; original adaptive icon (coral handset arc).

## Features (v1)

- **Dial pad:** 0–9, `*`, `#`, backspace, clear; live number formatting;
  digits-only normalization; dial button launches `ACTION_DIAL` (chooser not
  forced — system default dialer handles the call).
- **Emergency dialing:** direct access to the pad with `ACTION_DIAL` (no
  permission needed); no fake emergency button that fails on a device.
- **Contacts (optional):** read-only list/search from `ContactsContract`
  when `READ_CONTACTS` is granted; tap a number to put it in the dial pad;
  denied state shows an explanation + "Allow contacts" button.
- **Call log (optional):** read-only recent calls from `CallLog.Calls` when
  `READ_CALL_LOG` is granted; tap to dial; denied state explains.
- Light/dark, Manrope, 8dp corners, `OrboCircleBackground`, 48dp+ targets,
  body text on on-background tokens.

## Out of scope v1

Default-dialer role / `InCallService`, answering calls in-app, call audio,
`CALL_PHONE` direct dial, contacts editing, voicemail, call blocking,
RCS/network anything.

## Data / implementation sketch

No database. `DialerRepository` (IO dispatcher):
- `queryContacts()` → `List<ContactEntry>` from `ContactsContract.CommonDataKinds.Phone`
- `queryCallLog()` → `List<CallEntry>` from `CallLog.Calls`
- both return empty list on permission denial or query failure (degraded, never crashes)
- pure helpers (unit-tested): `digitsOnly`, `formatNumber`, `filterContacts`,
  `filterCallLog`

UI state lives in `DialerRoot` + `DialerViewModel` (dialed digits, tab,
permission states, contacts/call-log lists).

## Build steps (commit + push after each)

1. This plan.
2. Scaffold: Gradle wiring, manifest (no INTERNET, no CALL_PHONE,
   `allowBackup=false`), original adaptive icon, theme/strings, data layer +
   pure helpers + unit tests. Build, unit tests, commit.
3. UI: dial pad + `ACTION_DIAL`, optional contacts / call log with
   permission-request & denied states. Emulator test (dummy numbers only,
   no calls placed), rotation, large font, light/dark, logcat; Launcher
   still lists Orbo Dialer. Commit.
4. Real-phone test on `SM-A032F` (with user's OK; no personal-content
   screenshots), docs/status update, final commit.

## Test data

No real contacts or call log are created or read for screenshots. Emulator
checks use dummy digit strings only; no calls are placed.
