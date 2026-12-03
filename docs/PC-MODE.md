# Bob OS PC mode plan

Goal: use the tablet as a PC with mouse, keyboard, pen or finger, with real freeform windows (confirmed working, see `research/device-measurements.md`).

## Surfaces

| Surface | What it does |
|---|---|
| **Dock** | One glass bar, bottom center. Left: All Apps button. Middle: pinned apps. Right of a thin divider: recently opened apps not already pinned (max 6). Running apps show a dot; the focused app a wider bar. |
| **All Apps** | Glass panel rising from the All Apps button: search field focused on open (type to filter), recent apps row, alphabetical grid with letter index. Esc or click outside closes it. |
| **Context menu** | Right-click (mouse), long-press (finger or pen) on any app: Open in window / Open full screen / Pin or Unpin / App info. |
| **App switcher** | Keyboard chord, pen gesture or dock button: grid of open apps with thumbnails. |

## Input model: one behavior, three pointers

| Action | Mouse | Pen | Finger |
|---|---|---|---|
| Highlight | Hover | Hover (pen reports hover) | Touch-down |
| Open | Click | Tap | Tap |
| Menu | Right-click | Long-press, or pen button if it reports one | Long-press |
| Scroll lists | Wheel | Drag | Drag |
| Reorder dock | Drag | Drag | Drag |

The pen is treated as a finger with hover. Mouse hover shows tooltips with the app name; touch never needs hover.

## Tightness rules

- Dock height 56 dp, icons 40 dp, 6 dp gaps; tooltip after 400 ms of hover.
- Every interaction responds on pointer-down; panels open with `spring.default`.
- Opening All Apps to first result: one keystroke (Logo or a bound key), type, Enter.
- No animation blocks input: panels can be dismissed mid-animation.

## Data sources

- Pinned apps: saved in Bob OS.
- Recent apps: `UsageStatsManager` (Usage access permission).
- Running apps: usage events plus window events from the shell service; real task list later through Shizuku.

## Build order

1. Dock v2 (All Apps button, pinned, recents divider, context menu, mouse hover and right-click).
2. All Apps panel with type-to-search.
3. App switcher.
4. Window controls (snap, restore) through Shizuku.
