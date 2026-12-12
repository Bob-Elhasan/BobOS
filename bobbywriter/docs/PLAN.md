# BobbyWriter roadmap

## Architecture

One TypeScript codebase. Capacitor wraps it as the APK. This keeps the PWA and the APK identical and avoids a second implementation. It needs no Google Play services, which matters for the Huawei MatePad.

Data model: `Note`, `Folder` and `Notebook` carry `updatedAt` and `deletedAt` (tombstone). Sync is last-write-wins per item using those two fields.

## Milestones

1. **v0.1 (done)**: text, folders, tags, Markdown, checklists, RTL, search, trash, offline PWA.
2. **v0.2 (done)**: nested folders, notebooks, freeform ink pages, ink engine and gesture set.
3. **v0.3 (done, needs device testing)**: everything in the README status list: paged notebooks and PDF import, layers, text, images, stickers, ruler, zoom box, pixel eraser, favorites, pressure curve, shape fill and snap, lock, voice recording with ink replay, text recognition, Drive sync with encryption, backup file, Android APK build, mobile drawer.
4. **Next**:
   - Test on the MatePad: pen pressure and hover through the WebView, palm rejection, microphone permission, Drive sign-in through the system browser.
   - Bookmarks and an outline for long notebooks; drag to reorder pages in the thumbnail list.
   - Tilt response for pencil shading; an eraser that only hits one ink type.
   - Conflict view when two devices edit the same page between syncs (today the newer edit wins).
   - OCR for photos and imported PDFs, not only ink.

## Open questions

- Google Cloud OAuth clients need creating by Bob (Web client for the PWA, iOS-type client for the APK): steps in `docs/SYNC.md`.
- GitHub Pages must be switched to "GitHub Actions" as its source before the PWA deploys.
