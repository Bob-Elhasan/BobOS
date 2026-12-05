# Bob OS

A PC-style shell for the Huawei MatePad 11.5 S (SLG-W09, HarmonyOS 4.3). No root and no Google services needed.

What it gives the tablet:

- **Desktop home**: workspaces (app layouts you launch in one tap), favorite apps, widgets.
- **Launcher**: press Logo or Alt+Space anywhere, type, Enter. Works over any app.
- **Dock and bar**: pinned and running apps, clock, notifications, Control Center.
- **Windows**: freeform windows with snapping (halves, thirds, quarters), an overview with desktops, and keyboard shortcuts. Needs Bob Power, a small helper started once per restart over wireless ADB.
- **Bob Keyboard**: English and Arabic, on screen and for the magnetic keyboard.
- **Assistant**: Claude or Gemini with your own API key. It can open apps and arrange windows, and asks before closing anything.

## Install on the tablet

1. On the tablet, open **https://github.com/Bob-Elhasan/BobOS/releases/latest** and download `BobOS.apk`.
2. Allow your browser to install unknown apps when asked. If HarmonyOS blocks it, turn off **Pure Mode** in Settings.
3. Open Bob OS and follow the setup steps. Each one can be done later from Settings.

Every push to `main` builds a new APK and replaces the `latest` release.

## Build

```
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

The release build is shrunk with R8 (about 6 MB). CI runs the unit tests, builds release and debug, and takes screenshots on an emulator for every push.

## Docs

- `docs/DESIGN.md`: the design system (tokens, components, rules).
- `docs/PC-MODE.md`: how the shell behaves and its keyboard shortcuts.
- `docs/COMPATIBILITY.md`: what works on Huawei and what does not.
- `docs/BOB-OS-SPEC.md`: the original plan, kept for history.

Bob OS started as a fork of [Taskbar](https://github.com/farmerbb/Taskbar) by Braden Farmer (Apache License 2.0, see `LICENSE` and `NOTICE`).
