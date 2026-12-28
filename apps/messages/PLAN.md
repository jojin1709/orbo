# Orbo Messages — PLAN

New module `apps/messages` (Gradle `:messages`, package
`org.orbo.messages`), built on `:design-kit`. Small steps; each builds,
tests, commits and pushes. **No `INTERNET` permission;
`allowBackup="false"`.**

## Access model (hard rules)

- **Read-only SMS viewer in v1.** `READ_SMS` is requested at the moment the
  user opens the app; denial shows a clear explanation and the app remains
  usable (no crash, no empty screen without explanation).
- **No `SEND_SMS`, `RECEIVE_SMS`, `READ_MMS`, or contacts permission.**
  Replying uses `Intent.ACTION_SENDTO` with an `smsto:` URI to hand off to
  the user's existing default SMS app — no send permission, no duplicate
  SMS service.
- **No default-SMS / `ROLE_SMS` claim in v1.** Becoming the default SMS app
  carries platform obligations (SMS/MMS receivers, compose activity,
  headless send service, MMS APN handling) that require dedicated review
  and real-SIM testing (ECOSYSTEM open decision #3).
- No analytics, no GMS, no network; original adaptive icon (coral speech
  arc). No cloud backup (`allowBackup="false"`).

## Features (v1)

- **Conversations list:** grouped by `thread_id` from `Telephony.Sms`,
  showing address, latest snippet, timestamp and unread count; newest
  conversation first.
- **Thread view:** messages in chronological order, outgoing vs incoming
  distinguished by alignment/card color; timestamps.
- **Search:** filters conversations by address/snippet (current list, no
  full-text index in v1).
- **Reply:** `ACTION_SENDTO` (`smsto:<address>`) to the system default SMS
  app; graceful message if none exists.
- **Denied state:** explains `READ_SMS` and offers "Allow SMS access" plus
  the hand-off option; body text always readable in light/dark.

## Out of scope v1

`ROLE_SMS` / default-app receivers, sending inside Orbo Messages, MMS
attachments, RCS (explicitly excluded ecosystem-wide), contacts lookup,
notifications, message deletion/editing.

## Data / implementation sketch

No database. `MessagesRepository` (IO dispatcher):
- `queryConversations()` → `List<Conversation>` from `Telephony.Sms.CONTENT_URI`
  (address, body, date, type, read, thread_id), grouped by thread
- `queryThread(threadId)` → `List<SmsMessage>` ordered by date ASC
- returns empty list on permission denial or query failure (degraded)
- pure helpers (unit-tested): `snippet`, `groupConversations`,
  `sortConversations`, `filterConversations`

UI state in `MessagesRoot` + `MessagesViewModel` (permission state,
conversations, selected thread, query, refresh signal).

## Build steps (commit + push after each)

1. This plan.
2. Scaffold: Gradle wiring, manifest (`READ_SMS` only, no INTERNET,
   `allowBackup=false`), original adaptive icon, theme/strings, data layer +
   pure helpers + unit tests. Build, unit tests, commit.
3. UI: permission/denied state, conversations, thread, search, reply
   hand-off. Emulator test (no real SMS read/sent in screenshots),
   rotation, large font, light/dark, logcat; Launcher still lists Orbo
   Messages. Commit.
4. Real-phone check (only with user's OK; no personal-content screenshots),
   docs/status update, final commit.

## Test data

No real SMS messages are created, read for screenshots, or sent. Emulator
checks verify permission flow and UI states only; no real-phone SMS content
is captured.
