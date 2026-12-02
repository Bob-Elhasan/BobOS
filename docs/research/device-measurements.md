# SLG-W09 measured facts

From the Bob OS Device Lab on the owner's tablet, 2026-12-02. These replace the estimates in `device-research.md`.

| Item | Measured |
|---|---|
| Build | SLG-W09 4.3.0.130(C185E5R2P2), HarmonyOS 4.3.0, EmotionUI_15.0.0 |
| Android base | 12, **API 31**, security patch 2021-10-05 |
| Display | 2800 x 1840 px, densityDpi **287** (system prop says 400, so a display-size setting or Huawei override is active), **1560 x 981 dp** landscape, smallest width 1025 dp |
| Refresh | 30 / 60 / 90 / 120 / 144 Hz modes; 120 Hz at report time |
| Keyboard | "HUAWEI Magnetic Keyboard", external, vendor 4817 (0x12D1 Huawei), product 4274 (0x10B2), alphabetic |
| Pen (touch) | "huawei,ts_pen": keyboard + stylus + touchscreen source on the panel itself |
| Pen (wireless) | "HUAWEI M-Pencil Pro Mouse": keyboard + mouse HID, external, product 4261 (0x10A5). The Pro's buttons and gestures likely arrive here as key events |
| Freeform | `FEATURE_FREEFORM_WINDOW_MANAGEMENT` = **true**; `force_resizable_activities` = 1 (already set); `enable_freeform_support` unset |
| Navigation | `navigation_mode` 201 (Huawei value), gesture navigation on |
| Home app | com.huawei.android.launcher |
| Default IME | Gboard |

## Design consequences

- Layout canvas is 1560 x 981 dp landscape / 981 x 1560 dp portrait at the current display size. Still read `screenWidthDp` at runtime, since the user can change display size.
- Target 120/144 Hz: animations and overlays must hold frame time under ~7 ms.
- The freeform feature flag is declared, which is the best possible sign for real PC-mode windows. Remaining step: set `enable_freeform_support` (needs WRITE_SECURE_SETTINGS) and run the Window Lab test.
- The M-Pencil Pro registers as its own keyboard/mouse device, so its quick button, pinch and double-tap may be readable as key events. Confirm in Input Lab.

## Input Lab results (2026-12-02)

- **Pen tip** (`huawei,ts_pen`): pressure 0 to 1, tilt (about 0.1 to 0.7 rad), orientation, hover enter/exit. `AXIS_DISTANCE` stays 0 (no hover height). Buttons 0.
- **Pen gestures** (`HUAWEI M-Pencil Pro Mouse`) arrive as Huawei key codes: 718 (scan 190, NumLock meta), 791 (scan 753), 793 (scan 755), 794 (scan 756). Which gesture is which is still to be confirmed.
- **Keyboard** (`HUAWEI Magnetic Keyboard`): standard Linux scan codes for letters, digits, punctuation, Esc, Tab, Caps, Shift L/R, Alt L/R, Enter, Backspace, arrows. NumLock meta (0x200000) is always on. One Huawei key: code 745 (scan 204). No Ctrl, Meta (Logo) or function-row events were captured; either not pressed or consumed by HarmonyOS.
- **Finger touches** report pressure above 1 (up to about 8): never use finger pressure for logic.

## Freeform windows: WORKING (2026-12-03)

- `pm grant ... WRITE_SECURE_SETTINGS` returns exit 0 from the shell user (uid 2000) but HarmonyOS silently leaves `granted=false`. Do not rely on ADB permission grants; run privileged commands as the shell user (Shizuku) instead.
- `settings put global enable_freeform_support 1` from the shell works. After a reboot, Window Lab's freeform launch (`setLaunchWindowingMode(5)` through HiddenApiBypass plus `setLaunchBounds`) opened Gmail as a **real AOSP freeform window** at the requested bounds (center, 2/3 width, 3/4 height) with a caption bar (maximize, close).
- PC mode can therefore use real windows. Still to confirm: drag to move, edge resize, multiple windows at once, and whether the setting survives later reboots.
- Owner test results: windows **move** by the caption bar; **maximize** works but there is no way back to a window; edge **resize** barely works (thin AOSP resize handles); **side by side** (`FLAG_ACTIVITY_LAUNCH_ADJACENT`) does nothing; only **one window** stayed visible, probably because each launch came from the full-screen Bob OS page, which covered the previous window. The dock overlay (build 8) tests launching from an overlay instead.
- Consequences: Bob OS must provide its own restore, snap and resize (task control through Shizuku as the shell user). "Side by side" in PC mode means two windows snapped to halves, not Android split screen.
