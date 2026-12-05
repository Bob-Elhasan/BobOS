# Bob OS PC mode

Goal: use the tablet as a PC with mouse, keyboard, pen or finger, with real freeform windows.

## Surfaces

| Surface | What it does |
|---|---|
| **Desktop** | Home screen: clock, search, workspaces, favorite apps, widgets. Typing on the bare desktop starts a search. |
| **Launcher** | Search and launch over any app. Arrows or Tab move, Enter opens, Shift+Enter opens in a window, Ctrl+Enter asks the assistant, Esc closes. |
| **Dock / bar** | Apps button, pinned apps, running apps, clock, notifications, Control Center. 56 dp tall. |
| **Overview** | Open windows with live previews and desktops along the top. |
| **Panels** | Notifications and Control Center, sliding in from the right. |
| **App menu** | Right-click or long-press any app: open in window, open full screen, pin, app info. |

## Keyboard

Logo is the key with the four squares or the Huawei logo. Ctrl+Alt works in its place on keyboards that keep Logo for themselves.

| Keys | Action |
|---|---|
| Logo, or Alt+Space | Launcher |
| Logo+Left / Right | Snap to that side. Again for a third, then two thirds |
| Logo+Up | Maximize, or back to a window |
| Logo+Down | Center |
| Logo+Q | Close the window |
| Alt+Tab, Logo+Tab | Overview |
| Ctrl+Logo+Left / Right | Previous or next desktop |
| Logo+A / Logo+N | Control Center / Notifications |
| Esc | Close the launcher or a panel |

Moving, snapping and closing windows needs Bob Power (Settings > Windows). A window reopens at the size and place it was last left.

## Input model: one behavior, three pointers

| Action | Mouse | Pen | Finger |
|---|---|---|---|
| Open | Click | Tap | Tap |
| Menu | Right-click | Long-press | Long-press |
| Scroll | Wheel | Drag | Drag |

## Not built yet

- Bob OS's own title bar and resize handles on windows. This needs measurements from the real tablet first.
- External display support.
