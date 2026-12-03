# Bob Glass design system (v0.1)

Bob OS's visual language: closer to iOS Liquid Glass than Material 3, with tighter corners than iOS. Built for one screen: SLG-W09, 1560 x 981 dp landscape (981 x 1560 portrait), 287 dpi, up to 144 Hz, Android 12 (API 31).

Status: draft. Values marked **tune** get finalized in the Design Lab on the tablet.

## 1. Principles

1. **Glass is chrome, not content.** Bars, docks, panels and controls float as glass. Reading surfaces (settings lists, notification text, keyboard keys) sit on solid or near-solid layers.
2. **Tight, not bubbly.** Corners are smaller than iOS. No capsule buttons. Capsules are only for switches, sliders and the search field.
3. **Everything springs.** No fixed-duration animations on anything you can touch. Motion starts from the current value and can be grabbed mid-flight.
4. **Anchored.** Panels grow from what opened them and leave the same way.
5. **Own identity.** Inspired by iOS, never copied: no SF Pro, no SF Symbols, no Apple wallpapers (licensing, and Bob OS should look like itself).

## 2. Layout

| Token | Value | Notes |
|---|---|---|
| Base unit | 4 dp | All spacing is a multiple of 4 |
| Screen margin | 24 dp | Landscape and portrait |
| Gutter | 16 dp | Between cards and columns |
| Status bar | 32 dp | Bob OS overlay, over Huawei's bar |
| Taskbar | 56 dp tall, floating 10 dp above the bottom edge | Glass, full width minus 2 x 24 dp margins |
| Dock (tablet posture) | 76 dp tall, centered, width fits content | Icons 52 dp |
| Start menu | 720 x 560 dp | Anchored to its taskbar button |
| Control center | 400 dp wide, height fits | Top right, anchored to status bar icons |
| Notification center | 440 dp wide, full height minus status bar | Top left, anchored to the clock |
| App switcher | Full screen scrim, cards 360 x 240 dp (landscape aspect) | Grid of 4 columns in landscape, 2 in portrait |
| Window snap gap | 8 dp | Between snapped windows and screen edges |

Touch targets: minimum 44 dp (Apple guideline), 48 dp preferred for pen-free use.

## 3. Shape: "not too rounded"

| Token | Radius | Used for |
|---|---|---|
| `radius.xs` | 4 dp | Keyboard keys, small chips, checkboxes |
| `radius.sm` | 8 dp | Buttons, text fields, list rows |
| `radius.md` | 12 dp | Cards, app switcher cards, notification cards |
| `radius.lg` | 16 dp | Panels: start menu, control center, notification center |
| `radius.xl` | 20 dp | Taskbar, dock |
| `radius.full` | 50% | Switch tracks, sliders, search field only |

Concentric rule: a child's radius = parent radius - padding between them, floor 4 dp. Example: a 16 dp panel with 8 dp padding holds 8 dp tiles.

App icons: rounded square ("squircle-ish") at 22% of icon size, so a 52 dp icon is about 11 dp. Bob OS draws a mask over legacy icons; adaptive icons use the same mask.

## 4. Materials

Four materials. Each is built from the same layers, top to bottom:

1. **Rim light:** 1 dp stroke, linear gradient from top-left white at 40% to bottom-right white at 6% (dark mode). Reads as light catching the edge.
2. **Specular sheen:** a vertical gradient over the top 40% of the surface, white 8% to 0%.
3. **Tint:** fill color (see table).
4. **Backdrop blur:** what's behind, blurred.
5. **Shadow:** soft drop shadow, black, 24 dp blur, 8 dp y offset, opacity per table.

| Material | Blur | Tint (dark) | Tint (light) | Shadow | Used for |
|---|---|---|---|---|---|
| `glass.clear` | 30 dp **tune** | white 8% | white 45% | 18% | Taskbar, dock, floating buttons, window caption controls |
| `glass.regular` | 40 dp **tune** | `#1C1F26` at 55% | white 65% | 24% | Start menu, control center, app switcher cards |
| `glass.thick` | 50 dp **tune** | `#14161B` at 75% | `#F4F5F7` at 82% | 28% | Notification center, status bar dropdowns, lock cover panels |
| `solid` | none | `#14161B` | `#F4F5F7` | 0 | Settings, keyboard, long text |

Rules:
- Never stack glass on glass. A control on a glass panel is a tinted fill (white 10% dark / black 5% light), not another blurred layer.
- Scrim for modal surfaces (app switcher, start menu in tablet posture): black 35% plus 20 dp blur behind.
- **Platform limits (Android 12):**
  - Inside Bob OS screens: blur with `RenderEffect.createBlurEffect` (API 31). Works.
  - Over other apps (taskbar, status bar, panels): `WindowManager.LayoutParams.blurBehindRadius` / `setBackgroundBlurRadius` (API 31). Works only if `WindowManager.isCrossWindowBlurEnabled()` is true; Huawei may disable it. **Design Lab tests this.**
  - Fallback when cross-window blur is off: tint opacity +25 points (for example `glass.regular` 55% becomes 80%) and keep rim and sheen. Still reads as glass.
  - True refraction (lensing) needs AGSL (API 33): **not available**. Bob OS can fake it only over its own wallpaper with an OpenGL shader, later.
- Huawei's battery saver and the system's reduced-transparency equivalent: Bob OS has its own **Reduce transparency** setting that switches every material to `solid`.

## 5. Color

| Token | Dark | Light | Notes |
|---|---|---|---|
| `accent` | `#3D8BFF` | `#1F6FEB` | Bob blue. Optional: follow wallpaper (Palette API) |
| `label.primary` | white 96% | black 90% | |
| `label.secondary` | white 64% | black 60% | |
| `label.tertiary` | white 40% | black 38% | Disabled, hints |
| `separator` | white 10% | black 10% | Only where no other grouping works |
| `fill.control` | white 10% | black 5% | Buttons on glass |
| `fill.pressed` | white 18% | black 10% | |
| `positive` | `#34C77B` | `#1F9D5C` | |
| `warning` | `#FFB454` | `#B86E00` | |
| `destructive` | `#FF5A5F` | `#D93036` | |

Text over glass: one step heavier weight than the same text on solid, plus 0.01 em tracking (vibrancy rule). Minimum contrast 4.5:1 measured against the worst case (white app content behind `glass.clear`).

Default theme: dark. Light theme shipped, follows the system setting if chosen.

## 6. Typography

Font: the system font (HarmonyOS Sans on this tablet). It matches Huawei apps, ships tuned hinting, and needs no license.

| Style | Size / line (sp) | Weight | Tracking |
|---|---|---|---|
| Large title | 34 / 40 | Bold | -0.02 em |
| Title | 26 / 32 | Semibold | -0.015 em |
| Headline | 20 / 26 | Semibold | -0.01 em |
| Body | 16 / 22 | Regular | 0 |
| Callout | 15 / 20 | Regular | 0 |
| Footnote | 13 / 18 | Regular | +0.005 em |
| Caption | 12 / 16 | Medium | +0.01 em |
| Clock (status bar) | 15 / 20 | Semibold | tabular figures |
| Clock (lock cover) | 96 / 100 | Light | -0.03 em, tabular figures |

All sizes in sp so they scale with the user's font size.

## 7. Icons

Material Symbols Rounded (Apache 2.0), weight 400, optical size matching use (20, 24). Not SF Symbols. Filled variant only for selected states.

## 8. Motion

Springs everywhere, defined like Apple (damping ratio + response), converted for Android: `stiffness = (2π / response)²`, mass 1.

| Token | Damping | Response | Android stiffness | Used for |
|---|---|---|---|---|
| `spring.default` | 1.0 | 0.35 s | 322 | Panels opening and closing, selection |
| `spring.snappy` | 1.0 | 0.25 s | 632 | Button press, toggles, small state changes |
| `spring.move` | 1.0 | 0.40 s | 247 | Windows moving and snapping, dock reflow |
| `spring.momentum` | 0.8 | 0.35 s | 322 | After a flick or drag release only |
| `spring.sheet` | 0.8 | 0.30 s | 439 | Notification center, control center pulled by gesture |

Rules:
- Press feedback on touch-down: scale 0.97 with `spring.snappy`.
- Drags track 1:1, keep the grab offset, and hand release velocity to the spring.
- Flick targets use momentum projection: `current + (v / 1000) * 0.998 / (1 - 0.998)`, then snap to the nearest target.
- Edges rubber-band: `(x * d * 0.55) / (d + 0.55 * |x|)`.
- Glass materializes: on enter, blur 0 to full and scale 0.96 to 1 together; reverse on exit.
- Frame budget at 144 Hz: about 6.9 ms. Animate only transform, alpha and blur radius. No layout during animation.
- Android "Remove animations" (animator scale 0): cross-fade 150 ms instead of springs.

## 9. Haptics

Use `HapticFeedbackConstants` only at causal moments: `CLOCK_TICK` on snap points, `CONFIRM` on window snap and commit, `REJECT` on blocked actions, `KEYBOARD_TAP` for keys. No haptics on hover or plain scrolling.

## 10. Components

| Component | Material | Radius | Sizes | States |
|---|---|---|---|---|
| Taskbar | `glass.clear` | `xl` | 56 dp | default, pen hover (icon lifts 2 dp), running (2 dp accent dot), active (accent dot + `fill.control` behind icon), attention (badge), dragging |
| Dock | `glass.clear` | `xl` | 76 dp, icons 52 | same as taskbar, plus magnify on pen hover (1.15x, `spring.snappy`) |
| Button, primary | accent fill | `sm` | 36 / 44 dp tall | default, pressed (accent 85%), focused (2 dp accent ring offset 2 dp), disabled (40%), loading (spinner replaces label) |
| Button, glass | `fill.control` | `sm` | 36 / 44 dp | default, pressed (`fill.pressed`), focused, disabled |
| Control center tile | `fill.control` on `glass.regular` | `md` | 1x1 = 88 dp, 2x1 = 184 dp | off, on (accent fill, white glyph), pressed, unavailable (tertiary label, tap explains why) |
| Slider (brightness, volume) | `fill.control` track, white fill | `full` | 44 dp tall | idle, dragging (expands 4 dp, `spring.snappy`), at limit (rubber-band) |
| Notification card | `glass.regular` inside `glass.thick` panel is not allowed: use `fill.control` cards | `md` | width of panel | collapsed, expanded, swiping (follows finger, dismiss past 40% or by velocity), grouped stack |
| App switcher card | `glass.regular` frame, live thumbnail | `md` | 360 x 240 | default, focused (keyboard: accent ring), dragging up to close (fades + shrinks), closing |
| Window caption (Bob OS controls) | `glass.clear` | `sm` | 32 dp | default, hover, pressed; buttons: snap menu, minimize, maximize/restore, close |
| Search field | `fill.control` | `full` | 40 dp | empty (placeholder "Search apps, settings and files"), typing, results |
| Switch | track `full` | `full` | 51 x 31 dp | off, on, pressed (thumb widens), disabled |
| Keyboard key | iPad style: letter keys `#5B5C61`, function keys `#3A3B3F`, board `#1B1C1F` (85% with blur), 1 dp bottom shadow | 5 dp | 56 dp tall, 7 dp gaps | default, pressed (lighter, on touch-down), modifier active (white key, dark label), trackpad (space hold: caps dim) |

## 11. Responsive (two postures, one device)

| Posture | Shell |
|---|---|
| Tablet, portrait (981 x 1560 dp) | Dock bottom, 5-column home grid, panels full width minus margins |
| Tablet, landscape (1560 x 981 dp) | Dock bottom, 8-column home grid, side panels |
| Desk (keyboard attached) | Taskbar replaces dock, windows enabled, start menu, keyboard shortcuts shown in tooltips |

Posture change: dock morphs into taskbar (shared element, `spring.move`).

## 12. Edge cases

- Long app names: one line, ellipsis, full name on pen hover tooltip.
- Many running apps: taskbar scrolls horizontally; overflow shows a "+N" chip opening the switcher.
- No notifications: notification center shows "No notifications" and the date, nothing else.
- Permission missing (usage, notifications, accessibility): the affected surface shows one line on why and a "Turn on" button.
- Cross-window blur off: automatic fallback tints (section 4), no warning shown to the user.
- FLAG_SECURE apps: switcher card shows the app icon on `glass.regular` instead of a thumbnail.
- Very bright wallpapers or white app content behind glass: tint auto-raises until text contrast is 4.5:1.

## 13. Accessibility

- Every icon-only control has a content description.
- Full keyboard navigation: Tab / Shift+Tab, arrows in grids, Enter to open, Esc to close any panel.
- Focus ring: 2 dp accent, 2 dp offset, always visible for keyboard focus.
- Reduce transparency (Bob OS setting): all materials become `solid`.
- Animator scale 0: springs become 150 ms cross-fades.
- Font scale up to 1.3 without clipping; above that, panels scroll.

## 14. Open items

1. Is cross-window blur enabled on HarmonyOS 4.3? (Design Lab test.)
2. Final blur radii and tint opacities over real apps and wallpapers.
3. Whether light theme ships in v1 or later.
4. Wallpaper-based accent: on or off by default.
