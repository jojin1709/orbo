# Orbo Files — PLAN

New module `apps/files` (Gradle `:files`, package `org.orbo.files`),
built on `:design-kit`. Plan first; implementation follows in working
steps, each built, emulator-tested, committed and pushed.
**Real phone is not touched** (emulator `orbo-test` only; dummy files only).

## Access model (hard rules)

- **System folder picker (SAF `OpenDocumentTree`) only.** No storage
  permissions, no broad file access, no `MANAGE_EXTERNAL_STORAGE`.
- **No `INTERNET` permission** (or any other permission) in the manifest.
- `android:allowBackup="false"`.
- Tree URI + persistable grant are taken from the picker result; the
  chosen tree URI is stored in app-private prefs so the folder survives
  restart. If the grant is revoked, listing fails soft and the user is
  asked to choose a folder again.
- Copy/move destinations are chosen with the same tree picker.

## Features

- Browse folders (stack navigation, Back pops a folder, root Back exits).
- Open files with the system viewer (ACTION_VIEW, read grant).
- Search **current folder** by name (recursive search is out of scope v1).
- Sort: Name A–Z / Size (largest first) / Date (newest first), folders first.
- New folder (name dialog), Rename (name dialog).
- Copy / Move to a picked destination folder:
  - **never overwrite** — existing names get `name (1).ext`, `name (2).ext`…
  - copy is streamed, then **verified by size** against the source;
  - move deletes the original **only after** a verified copy;
  - a failed verification deletes the partial copy, original untouched;
  - cancelling the destination picker changes nothing.
- Share (ACTION_SEND chooser with read grant).
- Delete **with confirmation dialog** (shows the name; Cancel keeps it).
- Rename/new-folder name conflicts are refused or uniquified, never
  silently overwritten.

## Data / implementation sketch

No database. `FilesRepository` wraps `DocumentsContract` +
`ContentResolver` (IO dispatcher):

- list children of a document id (name, mime, size, modified, isDir)
- single-doc queries (display name for breadcrumbs)
- `createDocument` (folder/file), `renameDocument` fallback to
  `DISPLAY_NAME` update, `deleteDocument`
- stream copy with size verification + cleanup-on-failure
- pure helpers (unit-tested): `uniqueName`, `sortEntries`, `filterEntries`

UI state lives in the root composable + `FilesViewModel`
(tree uri, folder stack, entries, query, sort mode, refresh signal).

## Design

Reuse `:design-kit` (colors, Manrope, light/dark, 8dp shapes,
`OrboCircleBackground`, animation helper). Original adaptive icon
(coral folder). 48dp+ targets; body text uses on-background colors
(contrast-verified tokens). A component moves into `:design-kit` only
if both Launcher and Files use it — none planned beyond the already
shared background/theme (Files' search field differs in context, its
file rows are Files-specific).

## Build steps (commit + push after each)

1. This plan.
2. Scaffold: Gradle wiring, manifest, icon, SAF tree pick/persist,
   browse/open/search/sort, new folder, rename. Build, unit tests,
   emulator smoke with dummy folder. Commit.
3. Copy/move (verified, never-overwrite), share, delete-confirmation.
   Full test: every operation, name conflicts, cancelled move, large
   folder (300 files), rotation, large font, light/dark, logcat.
   Launcher still builds and lists Orbo Files. Commit.

## Test data

Dummy tree pushed to the emulator only:
`Download/OrboTest/{hello.txt, SubFolder/inner.txt, BigFolder/file-000…299.txt}`.
No test touches the real phone; no screenshots of personal content
(emulator dummy files only).
