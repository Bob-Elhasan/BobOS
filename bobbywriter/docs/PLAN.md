# BobbyWriter roadmap

## Architecture

One TypeScript codebase. Capacitor wraps it as the APK. This keeps the PWA and the APK identical and avoids a second implementation. It needs no Google Play services, which matters for the Huawei MatePad.

Data model: `Note` and `Folder` carry `updatedAt` and `deletedAt` (tombstone). Sync is last-write-wins per item using those two fields.

## Milestones

1. **v0.1 (done)**: text, folders, tags, Markdown, checklists, RTL, search, trash, offline PWA.
2. **v0.2 Backup and sync**: Google Drive `appDataFolder` (hidden app folder, narrow `drive.appdata` scope). Push and pull JSON per item, merge by `updatedAt`, tombstones win ties. Manual JSON export and import as a fallback.
3. **v0.3 Handwriting**: pointer-event canvas with pressure, eraser, undo, palm rejection (`pointerType === "pen"`). Store strokes as vector JSON on the note, render to SVG. Needs a note `attachments` field.
4. **v0.4 Voice recording**: `MediaRecorder` to Opus, stored as a blob attachment, playback in the note. Sync as separate Drive files so note JSON stays small.
5. **v0.5 OCR**: Tesseract.js with `eng` and `ara` models, run in a worker, on photos and on handwriting renders. Result is inserted as editable text. Models are downloaded once and cached.
6. **v0.6 APK**: Capacitor Android project, native file and microphone permissions, back button handling, app icon, GitHub Actions build and release (same pattern as Bob OS).

## Open questions

- Google Cloud OAuth client needs creating by Bob (Web client for the PWA, Android client for the APK). Sign-in inside a Capacitor WebView needs a system browser redirect.
- Where the APK is published (GitHub release, like Bob OS).
- Whether to encrypt notes before upload to Drive (recommended: optional passphrase, AES-GCM).
