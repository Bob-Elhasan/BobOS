# Bob OS developer spec (v0.1)

Target: one device only. HUAWEI MatePad 11.5 S 2026, model SLG-W09.
Source facts: `docs/research/device-research.md`. Anything marked **TBD(test N)** waits on the numbered on-device test in that report.

## 0. Fixed platform facts

| Item | Value | Status |
|---|---|---|
| Panel | 11.5" IPS, 2800 x 1840 px, ~1.52:1, 30 to 144 Hz | Sourced |
| OS | HarmonyOS 4.3 on an AOSP Android 12 base | Sourced (single forum source plus Geekbench) |
| API level | 31 or 32 | TBD(test 1) |
| Density | Not published | TBD(test 2) |
| Google services | None. No Firebase, no Play Billing, no GMS APIs | Sourced |
| Keyboard | Smart Magnetic Keyboard TGR-KB11, Logo key, no trackpad | Sourced; keycodes TBD(test 5) |
| Pens | M-Pencil Pro, 3rd gen, 2nd gen | Sourced; event profile TBD(test 8) |
| System recents | Owned by `com.huawei.android.launcher`. Never disable it | Sourced |

Build settings: `minSdk 31`, `targetSdk` = the measured API level, `compileSdk 34`. Drop everything below API 31.

## 1. Breaking Taskbar down

Taskbar is one module with a 2,248-line `U.java` god class, 1,895-line `TaskbarController`, many build flavors (androidx86, lib, playstore, compat-28 to compat-34) and Java preference screens. Bob OS keeps the proven mechanics and rebuilds everything else.

### 1.1 What survives, and where it moves

| Taskbar source | Keep | New home |
|---|---|---|
| `U.java` freeform launch (`setLaunchWindowingMode`, `setLaunchBounds`, helper activity) | Logic only | `:core:windowing` (Kotlin, rewritten) |
| `FreeformHackHelper`, `InvisibleActivityFreeform` | Logic only | `:core:windowing` |
| `UIHostService` / `UIController` overlay hosting | Pattern only | `:core:overlay` (Compose overlay host) |
| `NotificationCountService` | Yes | `:core:system` |
| Blacklist, icon pack loading, backup JSON | Logic only | `:core:apps`, `:feature:settings` |
| `TaskbarController`, `StartMenuController`, `DashboardController` | No. Rebuilt in Compose | `:feature:pcmode`, `:feature:startmenu` |
| All fragments, preference XML | No. Rebuilt in Compose | `:feature:settings` |
| Flavors androidx86, lib, playstore, nonplaystore, compat-* | Deleted | n/a |

### 1.2 Target modules

```
:app                  Single APK. HomeActivity, DI wiring, manifest.
:core:device          Device profile: dp canvas, insets, keyboard attached, orientation, refresh rate.
:core:apps            App catalog, launcher shortcuts, icon packs, hidden apps, categories.
:core:system          Usage stats, notification listener, battery/whitelist checks, permissions state.
:core:privilege       Privilege tiers: Baseline, AdbGranted, Shizuku. One interface, three impls.
:core:windowing       Launch modes: fullscreen, split pair, freeform. Capability probe.
:core:input           Key chord engine, pen event engine, accessibility key filter bridge.
:core:overlay         Service-hosted Compose windows with lifecycle owners.
:core:design          Tokens, typography, components.
:feature:home         Nova-class home screen, dock, drawer, folders, widgets, gestures.
:feature:switcher     The app switcher.
:feature:pcmode       Taskbar, start menu, window controls, workspace layouts.
:feature:pen          Pen hover, quick note, pen actions.
:feature:settings     All settings, backup/restore, onboarding and permission wizard.
```

Stack: Kotlin, Jetpack Compose (Material 3), Hilt or manual DI, Room for layouts, DataStore for prefs, Coroutines/Flow. No Google Play Services dependencies. HiddenApiBypass and Shizuku-API are the only privileged libraries.

### 1.3 Migration order

1. Freeze Taskbar as `legacy/` reference, out of the build.
2. Create the module skeleton and `:core:device`.
3. Port windowing logic, then run the capability probe (section 6.1) on the tablet.
4. Build `:feature:home` first, since it makes Bob OS usable as a daily launcher.
5. Switcher, then PC mode, then pen.

## 2. Layout

### 2.1 Canvas

Never hardcode pixels. Read `screenWidthDp` / `screenHeightDp` from `:core:device`. Width depends on the density, which stays **TBD(test 2)**, so the layout is driven by the measured dp width:

| Density (to confirm) | Landscape dp | Portrait dp |
|---|---|---|
| 280 | 1600 x 1051 | 1051 x 1600 |
| 320 | 1400 x 920 | 920 x 1400 |
| 360 | 1244 x 818 | 818 x 1244 |

### 2.2 Three device postures

| Posture | Trigger | Shell |
|---|---|---|
| Tablet portrait | No keyboard, portrait | Home grid + dock. Switcher on gesture |
| Tablet landscape | No keyboard, landscape | Home grid + dock. Optional slim taskbar |
| Desk | Keyboard attached (TBD(test 7) signal) | PC mode: taskbar, start menu, windowed or split launching |

Posture changes animate in under one transition; the user can pin any posture.

### 2.3 Grid

Grid is computed, not chosen from presets: `columns = floor(usableWidthDp / cellTargetDp)` with `cellTargetDp` user-adjustable. Defaults to tune on device. Users can override rows and columns like Nova.

## 3. Design tokens (`:core:design`)

| Token group | Rule |
|---|---|
| Color | Material You dynamic color is not guaranteed on HarmonyOS. Ship a Bob OS palette with light, dark and wallpaper-extracted (Palette API) schemes |
| Type | One family, 5 sizes: display, title, body, label, caption. Scale with the user's font scale |
| Radius | Small (chips, keys), medium (cards, windows), large (sheets, switcher tiles) |
| Elevation | Overlay surfaces use blur only if measured at 144 Hz without jank (test 4); otherwise tonal elevation |
| Motion | Standard and emphasized easing; durations short enough to finish within a few frames at 144 Hz |

Exact values get set after the first build runs on the device. No numbers are invented here.

## 4. Home (`:feature:home`), Nova Prime parity

Must ship (Nova free plus Prime):

- Desktop grid, multiple pages, dock with its own grid, infinite scroll option, page transitions (10+ effects).
- App drawer: vertical, horizontal or list; tabs and folders in the drawer; search across apps, shortcuts and settings.
- Folders: styles, previews, swipe-to-open.
- Icons: icon packs, per-icon edit, icon size, label options, adaptive shape.
- Gestures: swipe up/down, two-finger swipe, pinch in/out, double tap, rotate; icon and folder swipe actions.
- Badges: dot, numeric and dynamic, from `NotificationListenerService`.
- Hide apps, rename apps.
- Widgets: free resize, overlap, widget stacks.
- Backup/restore to file; import a Nova backup if the format allows (open item).
- Fully ad-free and offline. No accounts.

Bob OS extras: posture-aware layouts (section 2.2), keyboard search from anywhere on home (type to search), pen hover highlights.

## 5. App switcher (`:feature:switcher`)

Huawei recents stays reachable via `GLOBAL_ACTION_RECENTS`. Bob OS adds its own switcher as a `TYPE_ACCESSIBILITY_OVERLAY`.

### 5.1 Triggers

| Trigger | Channel |
|---|---|
| Keyboard chord (default Alt+Tab style; exact chord TBD(test 6)) | Accessibility key filter |
| Edge swipe strip | Accessibility overlay strip; position TBD(test 3) |
| Taskbar button | PC mode |
| Pen double-tap, if keycode 718 arrives | Accessibility key filter, TBD(test 8) |

### 5.2 Features by privilege tier

| Feature | Baseline | AdbGranted | Shizuku |
|---|---|---|---|
| Recent app list | UsageStats events | Same | Real task list (`getRecentTasks`) |
| Thumbnails | `takeScreenshot` when leaving an app (rate-limited, no FLAG_SECURE apps) | Same | Real task snapshots |
| Switch | Relaunch intent | Same | `startActivityFromRecents` |
| Close | Remove from list only | Same | `removeTask` |
| Kill | `killBackgroundProcesses` | Same | `forceStopPackage` |

Features shared by all tiers: grid and list views, type-to-filter, keyboard navigation (arrows, Enter, Delete closes), pinned apps, app pairs (launch two apps adjacent), "clear all" excluding pinned.

### 5.3 States

Loading (icons first, thumbnails stream in), empty ("No recent apps" plus a button to open the start menu), permission missing (one-line reason and a "Grant access" button into the wizard), Shizuku down (banner: "Power features paused until Shizuku restarts", button opens Shizuku).

## 6. PC mode (`:feature:pcmode`)

### 6.1 Capability probe

At first run and after each boot, `:core:windowing` records:

- `freeformSupported`: `enable_freeform_support` set and a test launch lands in windowing mode 5. Result TBD(test 10).
- `splitSupported`: `FLAG_ACTIVITY_LAUNCH_ADJACENT` produces a split. TBD(test 11).
- `externalDisplay`: a secondary display is present. TBD(test 17).

PC mode adapts to the result. No fake windows: if real freeform fails, Bob OS does not simulate a desktop.

### 6.2 Components

| Component | Freeform available | Freeform unavailable |
|---|---|---|
| Taskbar | Running apps, pinned apps, clock, notification count, quick toggles | Same |
| Start menu | Search-first, categories, recent files later | Same |
| Window launch | Freeform with saved bounds per app; snap layouts (halves, quarters, 2/3 + 1/3) | Fullscreen or split pair |
| Window controls | Maximize, snap, close via Shizuku | Not available |
| Workspaces | Saved sets of apps and bounds | Saved app pairs |

### 6.3 Interaction states (taskbar icon)

Default, hover (pen hover or physical hover if available), pressed, focused (keyboard ring), running (indicator), active (stronger indicator), attention (notification badge), disabled (app uninstalled).

## 7. Keyboard (`:core:input`)

- One chord registry. Every action in Bob OS is bindable.
- Defaults avoid chords HarmonyOS reserves. The reserved list is **TBD(test 6)**; known Huawei chords include Logo+arrows, Logo+Shift+S and Logo+/.
- Provide `onProvideKeyboardShortcuts` so Bob OS shortcuts appear in any system helper that does show.
- Keyboard attach switches posture to Desk (section 2.2).
- Home and start menu: type to search, arrows to move, Enter to open, Shift+Enter to open in split, Ctrl+Enter to open in a window (when freeform exists).

## 8. Pen (`:feature:pen`)

Only standard MotionEvent data is available to an APK. Pen Kit is HarmonyOS NEXT only.

- Hover over icons: highlight and show label/tooltip (if `ACTION_HOVER_*` arrives, test 8).
- Long-press with pen: same as finger long-press, but opens the context menu at the pen tip.
- Quick note: pen down on an empty home area opens a canvas widget (pressure, tilt if reported, eraser end if `TOOL_TYPE_ERASER`).
- Double-tap (if keycode 718 or similar arrives): bindable action, default "open switcher".
- Palm rejection inside Bob OS canvases: ignore `TOOL_TYPE_FINGER` while a stylus is in proximity.

## 9. Onboarding and permissions

Wizard order, each step skippable with a one-line reason shown:

1. Set as default launcher.
2. Usage access.
3. Notification access.
4. Accessibility service (switcher, key filter, overlays).
5. Battery: App launch set to manual with all toggles on, battery optimization off.
6. Optional, with a PC: ADB grants (`WRITE_SECURE_SETTINGS`, freeform settings).
7. Optional: Shizuku.

Each permission's state is shown live in Settings, with the feature it unlocks.

## 10. Edge cases

- Shizuku stops after reboot: all features fall back to Baseline without errors.
- Accessibility service killed by the power manager: detect on resume and prompt.
- Keyboard detaches mid-session: return to tablet posture and keep open windows.
- App uninstalled while pinned: remove from dock, taskbar and pairs.
- Very long app labels: one line with ellipsis on home; two lines in the drawer.
- FLAG_SECURE apps: icon-only switcher tile.
- Huawei launcher update resets default launcher: detect and prompt.

## 11. Accessibility

Content descriptions on every icon and control, full keyboard navigation with visible focus, TalkBack order follows visual order, minimum 48 dp touch targets, contrast checked in both schemes.

## 12. Open items

1. Run on-device tests 1, 2, 5 to 8, 10, 11 and 17 from the research report. Tests 10, 11 and 17 decide what PC mode is.
2. Keyboard transport (NearLink vs pogo) and the attach signal.
3. Whether Nova backups can be imported legally and technically.
4. Push access to GitHub so CI can build APKs.
