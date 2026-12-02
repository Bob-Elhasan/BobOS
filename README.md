# Bob OS

A desktop-style launcher for the Huawei MatePad (SLG-W09, HarmonyOS 3/4), with a taskbar, a start menu, keyboard shortcuts and freeform window support.

Bob OS is a fork of [Taskbar](https://github.com/farmerbb/Taskbar) by Braden Farmer, licensed under the Apache License 2.0 (see `LICENSE` and `NOTICE`). The Taskbar fork lives in `legacy/taskbar` as a reference build; its original README is `legacy/taskbar/UPSTREAM-TASKBAR-README.md`. The Bob OS app is in `app/`, and the plan is in `docs/BOB-OS-SPEC.md`.

## Install on the tablet

1. On the tablet, open **https://github.com/Bob-Elhasan/BobOS/releases/latest** and download `BobOS.apk` (the Bob OS app). `BobOS-Taskbar-legacy.apk` is the older Taskbar-based build.
2. Allow your browser to install unknown apps when asked. If HarmonyOS blocks it, turn off **Pure Mode** in Settings.
3. Open Bob OS. Use **Huawei Hub** for setup screens, **Device Lab** to copy a device report, and **Keyboard** to turn on Bob Keyboard.

Every push to `main` builds a new APK automatically and replaces the `latest` release.

## Optional: freeform windows (needs a PC with ADB, no root)

```
adb shell settings put global enable_freeform_support 1
adb shell settings put global force_resizable_activities 1
adb reboot
```

Whether Huawei's firmware honors these settings is untested.
