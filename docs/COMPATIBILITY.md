# Bob OS compatibility guarantee

Bob OS sits on top of HarmonyOS. It must never break what HarmonyOS already does. Every feature is checked against this list before it ships.

## What Bob OS never does

| Never | Why |
|---|---|
| Disable, hide or uninstall Huawei packages (`com.huawei.android.launcher`, SystemUI, systemmanager) | Huawei's launcher also runs Recents and gestures |
| Replace or block Huawei's notification shade, lock screen or Settings | Notifications and security stay Huawei's; Bob OS only reads notifications to show its own views |
| Lock or force screen orientation | Apps and HarmonyOS keep full control of rotation |
| Take focus with an overlay | Overlays use `FLAG_NOT_FOCUSABLE`, so typing and Back always go to the app |
| Take touches outside an overlay's own bounds | No full-screen invisible layers |
| Consume a key that isn't bound | Unbound keys return `false` and reach the app untouched |
| Sit on the gesture bar | The dock rests above the system gesture inset |
| Change system settings silently | Freeform and other settings change only when the user taps a button |

## Safety switches

- **Pause notification:** while the shell runs, a silent notification shows "Bob OS shell running" with a **Pause** button. Pause hides every overlay and stops all key bindings immediately; the state survives restarts. Resume brings it back.
- **Accessibility off:** turning off "Bob OS Shell" in Accessibility removes every overlay and binding.
- **Keyboard fallback:** the keyboard's ⌨ button opens the input method picker, so Gboard or Huawei's keyboard is always one tap away.
- **Uninstall:** removing Bob OS returns the tablet exactly to stock.

## Regression checklist (run on the tablet after each build)

1. Notifications arrive, the shade opens, and actions (reply, dismiss) work, with the shell running and the dock shown.
2. Rotation: apps rotate normally; the dock returns to bottom center above the gesture bar.
3. Gestures: swipe up for home, swipe and hold for Recents, side swipe for Back all work with the dock shown.
4. Typing: Bob Keyboard and Gboard both type in Chrome, Gmail and Settings search; physical keyboard types normally when no binding is set.
5. Lock and unlock, fingerprint/PIN unaffected.
6. Huawei floating windows and split screen still work.
7. Pause from the notification: dock disappears and pen gestures return to Huawei's default behavior.
8. Reboot: shell restarts in the same paused or running state.
