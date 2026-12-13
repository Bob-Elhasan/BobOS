# BobbyWriter

A note taking app, separate from Bob OS. One web codebase ships as:

- **PWA**: installable from any browser, works offline.
- **Android APK**: the same app wrapped with Capacitor (see "Android APK" below).

Local first: notes live in IndexedDB on the device. Sync and backup go through the user's own Google Drive.

## Run

```
cd bobbywriter
npm install
npm run dev      # dev server
npm test         # unit tests
npm run build    # typecheck + production build into dist/
```

## Status (v0.3)

- **Organization**: nested folders, notebooks with colors and cover styles, loose pages anywhere, move, rename, pin (with a Pinned view), trash and restore, `#tags` in text notes. On phones the side panel opens from the ☰ button.
- **Pages**: Markdown text notes with checklists and RTL, and ink pages in three layouts, switchable any time from ⋯ (content moves with its page, and undo reverts a switch):
  - **Infinite canvas**: no edges, pan anywhere.
  - **Pages**: separate sheets, scrolling vertically or horizontally, each with its own format and template.
  - **Endless page**: one page-wide column that grows as you write, always keeping half a page of room below. PDF export cuts it into pages of its format.
- **Page formats**: A3, A4, A5, A6, B5, US Letter, Legal, Tabloid, Executive, index card, square, tablet 3:2 and 16:10, slide 16:9, phone, or a custom size in mm; portrait or landscape; templates blank, ruled, grid, dots, Cornell, music staff, week planner, to-do, isometric. The New page dialog remembers your last choice. **PDF import** to annotate.
- **Ink**: 14 inks, pressure and speed response with an adjustable pressure curve, smoothing, 22 colors plus custom, a favorites bar, shapes (auto-recognize, fill, snap), stroke and pixel erasers, lasso (move, scale, copy, cut, paste, duplicate, recolor, clean up shapes, bring to front, move to layer), layers (show, hide, lock, reorder), text boxes, images, stickers, ruler (snap a pen to its edge, rotate with two fingers), zoom box for small writing, laser pointer, page lock, PNG and PDF export.
- **Gestures**: pen hover, pen barrel or eraser end erases, circle and hold to select, hold at the end of a line to straighten it, two-finger tap undo, three-finger tap redo, pinch zoom, palm rejection.
- **Voice**: record on any page (🎙), recordings list with seek, rename, save and delete. On ink pages playback replays the writing in time with the audio.
- **Text recognition**: ＋, Recognize text reads handwriting (the browser's handwriting API when present, otherwise Tesseract with English and Arabic). The result can be copied, inserted as a text box, turned into a note, or saved so search finds the page.
- **Search** covers text notes, page titles, text boxes, recognized handwriting and recording names.
- **Sync and backup**: Settings (⚙): Google Drive sync through the hidden app folder, optional end-to-end encryption passphrase, auto sync, and a one-file backup export and import. Setup steps: `docs/SYNC.md`.

## Android APK

The APK is the same web app wrapped with [Capacitor](https://capacitorjs.com) 9. The Android project lives in `android/` and is committed; `npx cap sync android` copies the built web app into it. It needs no Google Play services, so it runs on the Huawei MatePad 11.5 S (HarmonyOS 4.3).

- **How it is built**: GitHub Actions (`.github/workflows/bobbywriter-apk.yml`) runs on every push to `main` or `claude/**` that touches `bobbywriter/`, and on demand from the Actions tab. It runs the tests, builds the web app, syncs it into `android/` and runs `./gradlew assembleRelease`. Every build is signed with one fixed BobbyWriter key kept in the Actions cache, so a new APK installs as an update over the old one.
- **Where to download**: each run attaches `BobbyWriter.apk` as a workflow artifact. Builds from `main` are also published to the GitHub release tagged `bobbywriter-latest` (open the repository's Releases page on the tablet and download `BobbyWriter.apk`). That release is never marked "latest", so the Bob OS release the tablet updates from stays untouched.
- **Native bits**: `src/native.ts` wraps file saving (share sheet), the back button, opening links in the system browser and the `com.bobbywriter.app:` OAuth redirect. The app asks for the microphone (voice notes) when it is first used.
- **Local build** (needs Node 24 and the Android SDK): `npm run build && npx cap sync android && cd android && ./gradlew assembleRelease`. Without the CI key variables the release APK is signed with the debug key.

## PWA hosting

`.github/workflows/bobbywriter-pages.yml` builds the PWA on every push to `main` that touches `bobbywriter/` and deploys `dist/` to GitHub Pages. One-time setup by the repository owner: Settings, Pages, Source: **GitHub Actions**.

Next: see `docs/PLAN.md`.
