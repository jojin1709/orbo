# Orbo Gallery — PLAN

New module `apps/gallery` (Gradle `:gallery`, package `org.orbo.gallery`),
built on `:design-kit`. Small steps; each step builds, emulator-tests
(`orbo-test` only, dummy media only), commits and pushes.
**Real phone is not touched.** No `INTERNET` permission; `allowBackup="false"`.

## Access model (hard rules)

- **MediaStore read-only**, with runtime media permission asked at the
  moment of need:
  - API 33+: `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`
  - API 26–32: `READ_EXTERNAL_STORAGE` (`maxSdkVersion="32"`)
- **Denied state works:** explains why, offers "Allow access" (system
  permission) **and** "Pick a folder" (SAF `ACTION_OPEN_DOCUMENT_TREE`
  fallback, zero permissions, folder-scoped browsing with persisted tree
  URI). Nothing crashes or shows an empty screen without explanation.
- No `INTERNET`, no `MANAGE_EXTERNAL_STORAGE`, no cloud, no analytics,
  no GMS. `android:allowBackup="false"`.
- Share / video open use `ACTION_SEND` / `ACTION_VIEW` with a temporary
  `FLAG_GRANT_READ_URI_PERMISSION` (MediaStore URI or SAF document URI).

## Features (v1)

- **Timeline:** photos and videos newest first, grouped by month
  (`December 2026`), thumbnails loaded off the main thread with bounded
  downsampling (`inSampleSize`) and an LRU cache; no external image loader.
- **Albums by folder:** grouped by `BUCKET_DISPLAY_NAME`, showing cover
  thumbnail + item count; tap opens that folder's media.
- **Viewer:** full-screen image decode (bounded to screen size) with
  previous/next navigation (tap zones / Back closes); video opens in the
  system player via `ACTION_VIEW` with read grant.
- **Share** the current item via system chooser.
- **Denied/fallback SAF folder browsing** with the same timeline/grid and
  viewer for files in the picked folder.
- Light/dark, Manrope, 8dp corners, `OrboCircleBackground`, original
  adaptive icon (coral frame mark), 48dp+ touch targets, body text uses
  on-background tokens.

## Out of scope v1

Edit/filters, delete, albums/favorites database, pinch-to-zoom, slideshow,
cloud sync, RCS/network anything. Deletion is deliberately excluded so the
app needs no media-write permission.

## Data / implementation sketch

No database. `GalleryRepository` (IO dispatcher):
- `queryMedia(resolver)` → `List<MediaItem>` from
  `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` and
  `MediaStore.Video.Media.EXTERNAL_CONTENT_URI` (id, uri, display name,
  bucket display name, date taken/added, mime, size, width, height, duration)
- `querySafFolder(treeUri, folderDocumentId)` → `List<MediaItem>` via
  `DocumentsContract` (image/video mime filter), for the denied fallback
- `loadThumbnail(item, maxDimension)` → bounded `Bitmap` via `ImageDecoder`
  or `BitmapFactory` with `inSampleSize`; LRU cache keyed by uri + size
- pure helpers (unit-tested): `groupByMonth`, `groupByAlbum`, `sortMediaItems`

UI state in `GalleryRoot` + `GalleryViewModel`: permission state, mode
(Timeline / Albums / SAF folder), folder stack, selected viewer item,
share/open helpers.

## Build steps (commit + push after each)

1. This plan.
2. Scaffold: Gradle wiring, manifest (media read + SAF fallback,
   `allowBackup=false`, no INTERNET), adaptive icon, theme/strings,
   data layer + pure helpers + unit tests. Build, unit tests, commit.
3. UI: permission flow + denied SAF fallback, timeline, albums, viewer,
   share. Full emulator test with dummy media (including permission
   denied → fallback), rotation, large font, light/dark, logcat;
   Launcher still lists Orbo Gallery. Commit.
4. Docs/status update (README, ECOSYSTEM) and final build/test/commit.

## Test data

Dummy generated images (coral/black geometric PNGs) and a tiny silent
dummy video if available, pushed only to the emulator under
`/storage/emulated/0/Pictures/OrboTestGallery/{AlbumA,AlbumB}/`.
No screenshots of personal content; no real phone.
