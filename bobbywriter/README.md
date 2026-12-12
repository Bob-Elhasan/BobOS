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

## Status (v0.2)

- **Organization**: nested folders, notebooks (colored covers, ordered pages), loose pages anywhere, move, rename, pin, trash and restore, search, `#tags` in text notes.
- **Pages**: Markdown text notes with checklists and RTL, and **freeform ink pages** (infinite canvas, pan and zoom, ruled, grid, dot or blank paper in four colors).
- **Ink**: 14 inks (ballpoint, fineliner, fountain, brush, calligraphy, pencil, marker, highlighter, neon, rainbow, gradient, chalk, spray, watercolor), pressure and speed response, smoothing, 22 colors plus custom, shapes, stroke eraser, lasso with move, scale, copy, cut, paste, duplicate, recolor and bring to front, laser pointer, PNG export.
- **Gestures**: pen hover cursor, pen barrel button or eraser end erases, circle and hold to select, hold at the end of a line to straighten it, two-finger tap undo, three-finger tap redo, pinch zoom, one-finger pan, palm rejection.

## Android APK

The APK is the same web app wrapped with [Capacitor](https://capacitorjs.com) 9. The Android project lives in `android/` and is committed; `npx cap sync android` copies the built web app into it. It needs no Google Play services, so it runs on the Huawei MatePad 11.5 S (HarmonyOS 4.3).

- **How it is built**: GitHub Actions (`.github/workflows/bobbywriter-apk.yml`) runs on every push to `main` or `claude/**` that touches `bobbywriter/`, and on demand from the Actions tab. It runs the tests, builds the web app, syncs it into `android/` and runs `./gradlew assembleRelease`. Every build is signed with one fixed BobbyWriter key kept in the Actions cache, so a new APK installs as an update over the old one.
- **Where to download**: each run attaches `BobbyWriter.apk` as a workflow artifact. Builds from `main` are also published to the GitHub release tagged `bobbywriter-latest` (open the repository's Releases page on the tablet and download `BobbyWriter.apk`). That release is never marked "latest", so the Bob OS release the tablet updates from stays untouched.
- **Native bits**: `src/native.ts` wraps file saving (share sheet), the back button, opening links in the system browser and the `com.bobbywriter.app:` OAuth redirect. The app asks for the microphone (voice notes) when it is first used.
- **Local build** (needs Node 24 and the Android SDK): `npm run build && npx cap sync android && cd android && ./gradlew assembleRelease`. Without the CI key variables the release APK is signed with the debug key.

## PWA hosting

`.github/workflows/bobbywriter-pages.yml` builds the PWA on every push to `main` that touches `bobbywriter/` and deploys `dist/` to GitHub Pages. One-time setup by the repository owner: Settings, Pages, Source: **GitHub Actions**.

Next: see `docs/PLAN.md`.
