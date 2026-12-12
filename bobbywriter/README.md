# BobbyWriter

A note taking app, separate from Bob OS. One web codebase ships as:

- **PWA**: installable from any browser, works offline.
- **Android APK**: the same app wrapped with Capacitor (planned, see `docs/PLAN.md`).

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

Next: see `docs/PLAN.md`.
