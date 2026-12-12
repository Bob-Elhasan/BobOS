# BobbyWriter roadmap

## Architecture

One TypeScript codebase. Capacitor wraps it as the APK. This keeps the PWA and the APK identical and avoids a second implementation. It needs no Google Play services, which matters for the Huawei MatePad.

Data model: `Note` and `Folder` carry `updatedAt` and `deletedAt` (tombstone). Sync is last-write-wins per item using those two fields.

## Milestones

1. **v0.1 (done)**: text, folders, tags, Markdown, checklists, RTL, search, trash, offline PWA.
1b. **v0.2 (done)**: nested folders, notebooks, freeform ink pages, ink engine and gesture set (see README).
2. **v0.2 Backup and sync**: Google Drive `appDataFolder` (hidden app folder, narrow `drive.appdata` scope). Push and pull JSON per item, merge by `updatedAt`, tombstones win ties. Manual JSON export and import as a fallback.
3. **v0.3 Ink round two** (backlog from GoodNotes, Notewise, Notein, Samsung Notes, Xournal++, Rnote, Saber):
   - Pixel eraser (split strokes), and an eraser that only hits one ink type.
   - Text boxes, sticky notes, images and stickers as page objects; handwriting to text.
   - Ruler and protractor, shape recognition after drawing, snap to grid, fill for shapes.
   - Zoom box (write in a magnified strip), and pressure curve and tilt response settings.
   - Paged mode: A4 or custom sheets, PDF import and annotate, page thumbnails strip, reorder pages by drag.
   - Layers, lock, bookmarks and outline, templates (Cornell, planner, music staff), favorite pens bar.
   - Notebook covers, page search inside handwriting once OCR lands.
4. **v0.4 Voice recording**: `MediaRecorder` to Opus, stored as a blob attachment, playback in the note. Sync as separate Drive files so note JSON stays small.
5. **v0.5 OCR**: Tesseract.js with `eng` and `ara` models, run in a worker, on photos and on handwriting renders. Result is inserted as editable text. Models are downloaded once and cached.
6. **v0.6 APK**: Capacitor Android project, native file and microphone permissions, back button handling, app icon, GitHub Actions build and release (same pattern as Bob OS).

## Open questions

- Google Cloud OAuth client needs creating by Bob (Web client for the PWA, Android client for the APK). Sign-in inside a Capacitor WebView needs a system browser redirect.
- Where the APK is published (GitHub release, like Bob OS).
- Whether to encrypt notes before upload to Drive (recommended: optional passphrase, AES-GCM).
