# Orbo Notes — PLAN

New module `apps/notes` (Gradle `:notes`, package `org.orbo.notes`),
built on `:design-kit`. Short plan first; implementation follows in
working steps, each built, emulator-tested, committed and pushed.

**Status: Steps 1–3 done (2026-12-26).** Room storage, list/create/edit
with auto-save, search, pin, delete-with-undo (editor + swipe; swipe
restore fixed by keying items with a restore signal), SAF JSON
export/import round-trip, original icon. Verified on `orbo-test`
(create/edit/search/pin/delete-undo/restart/export/import/rotation/
large-font/light-dark, logcat clean); screenshots in `test-shots/`
(gitignored). Launcher still builds and lists Orbo Notes. No INTERNET
or any other permission; `allowBackup=false`. Real-phone testing not
done for Notes (phone untouched).

Versions: Room **2.8.5** (`androidx.room:room-runtime/room-ktx`, compiler
via KSP), KSP **2.3.16** (supports Kotlin 2.3.20). Kotlin/Compose/AGP
pin from the root version catalog. `minSdk 26`, `compile/targetSdk 36`.

## Scope (this build)

- Notes list: title, body preview, updated date; **pinned first**, then
  most recently updated. Search field filters title+body as you type.
- Create (coral + button), edit screen (title + body fields).
- **Auto-save**: edits save to Room debounced (~400 ms after typing stops);
  no save button. Opening/closing the editor never loses typed text.
  A brand-new note left completely blank is discarded on Back.
- Pin/unpin from list item and editor.
- Delete with **undo** (Snackbar, both swipe-on-list and editor delete).
- Empty states: no notes yet; no search matches.
- **Export** all notes to one JSON file and **import** a JSON file via the
  system picker (SAF `CreateDocument`/`OpenDocument`) — no permissions
  needed or declared. Import merges as new notes (ids regenerated,
  pin/timestamps preserved); malformed entries are skipped.

## Data

Room, local SQLite only (`org.orbo.notes` private storage):

```text
NoteEntity: id (PK autogenerate), title, body, pinned,
            createdAt (epoch ms), updatedAt (epoch ms)
DAO:        observe all (pinned DESC, updatedAt DESC), by id,
            insert, update, delete, insert-with-id (undo restore)
```

Domain `Note` mirrors the entity; JSON export shape:
`{"app":"orbo-notes","version":1,"notes":[{title,body,pinned,createdAt,updatedAt}]}`.

## Privacy / permissions

- **No `INTERNET`, no other permissions at all** in the manifest.
- `android:allowBackup="false"` — notes never leave the device via backup.
- SAF picker grants are temporary URI grants from the system UI; nothing
  is uploaded anywhere. No analytics/ads/accounts/GMS.

## Design

Reuse `:design-kit`: Orbo colors, Manrope, light/dark schemes, 8dp shapes,
`OrboCircleBackground` behind the list, `orboDurationMs` animations.
Original adaptive icon (coral note mark). 48dp+ touch targets everywhere;
body text black-on-off-white / off-white-on-black (contrast-verified in
Step H). A component moves into `:design-kit` only if both apps use it —
none is expected to move for Notes yet (its search field/editor differ
from the launcher's); the circle background is already shared.

## Build steps (commit + push after each)

1. This plan.
2. Module scaffold: Gradle wiring (`settings`, catalog: Room/KSP),
   manifest (no permissions, `allowBackup=false`, icon), Room data layer,
   list + editor with create/edit/auto-save/empty state. Build, unit
   tests, emulator smoke (create a note). Commit.
3. Search, pin, delete-with-undo, export/import, icon polish. Full
   emulator test: create, edit, search, pin, delete/undo, restart keeps
   notes, export/import round-trip, rotation, large font, light/dark,
   logcat. Confirm launcher still builds and lists Notes. Commit.

## Test notes

- Emulator `orbo-test` (API 36) only, with timeouts on adb/install.
  **Real phone is not touched** (still attached via Wi-Fi — ignored).
- Export/import is driven through the system picker UI on the emulator;
  downloads/files it writes stay on the emulator, assertions are on the
  resulting notes list, nothing is committed from the device.
- Screenshots saved under `E:\orbo\test-shots\` (gitignored) as usual.
