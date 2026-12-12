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

## Status (v0.1)

Done: folders, #tags (English and Arabic), search, pin, trash and restore, Markdown with checklists, RTL via `dir="auto"`, offline shell, glass UI that collapses to one pane on narrow screens.

Next: see `docs/PLAN.md`.
