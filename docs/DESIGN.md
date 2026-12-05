# Bob OS design system

One language for every surface: home, launcher, dock, bar, panels, overview,
keyboard, assistant, settings. Polished Material 3. Source of truth in code:
`app/src/main/java/com/bobos/shell/ui/`.

## Principles

1. **One of everything.** One type scale, one corner scale, one spacing grid,
   one floating surface, one way to show selection. If two surfaces look
   different, one of them is wrong.
2. **Solid, calm surfaces.** Tonal Material fills with a hairline outline. No
   blur, no sheen, no translucent tints: they cost frames and break in light theme.
3. **Works in light and dark.** Colors are roles from the theme (wallpaper
   colors on Android 12, Bob blue otherwise), never literals. The only fixed
   color is text drawn straight on the wallpaper: white with a soft shadow.
4. **Keyboard first, touch equal.** Everything reachable by keys; every touch
   target at least 48dp.
5. **Motion explains, then gets out of the way.** Springs for things the hand
   drives, three durations for everything else.

## Tokens (`ui/Tokens.kt`, object `Bob`)

| Group | Values |
|---|---|
| `Bob.Space` | 2, 4, 8, 12, 16, 24, 32, 48 dp |
| `Bob.Radius` / `Bob.Shape` | xs 4 (chips, key hints), sm 8 (keys, fields), md 12 (tiles, rows), lg 16 (cards, groups), xl 28 (floating surfaces) |
| `Bob.Size` | touch 48, icon 20/24/32, app icon 36/48/60, row 56, bar 56, stroke 1 |
| `Bob.typography` | Material 3 roles, 12 to 48 sp. Body 14/16, titles 16/20, headlines 24 to 32 |
| `Bob.Motion` | QUICK 120 ms, STANDARD 220 ms, EMPHASIZED 360 ms; `spring`, `springQuick`, `springLand` |
| `Bob.Wallpaper` | text, dim text and shadow for labels on the wallpaper |

Rule: no literal color, radius or font size in feature code. Structural
dimensions (a pane width) may be literal.

## Surfaces

| Surface | Recipe | Used by |
|---|---|---|
| Floating | `surfaceContainer` fill, 1dp `outlineVariant`, radius xl. `BobPanel` (Compose), `BobSurfaceDrawable` (Views) | launcher, panels, sheets, dialogs, dock |
| Edge bar | same fill and outline, square corners | bottom bar |
| Group | `surfaceContainerHigh`, radius lg. `BobCard` | settings groups, panel sections |
| Control | `surfaceContainerHighest`, radius md or sm | tiles, keys, fields |
| Selected | `secondaryContainer` / `onSecondaryContainer` | list selection, pressed keys, latched modifiers |
| Accent | `primary` / `onPrimary` | the one main action: Enter key, primary buttons |
| Scrim | `scrim` at 32% | behind launcher, sheets, overview |

## Components (`ui/Components.kt`)

`BobPanel`, `BobCard`, `BobSectionLabel`, `BobRow`, `BobIconPlate`. Stock
Material 3 components (Button, Switch, Slider, TextField, chips) are used as
they come, without color or shape overrides.
