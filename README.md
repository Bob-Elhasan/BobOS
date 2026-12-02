# Bob OS

A desktop-style launcher for the Huawei MatePad (SLG-W09, HarmonyOS 3/4), with a taskbar, a start menu, keyboard shortcuts and freeform window support.

Bob OS is a fork of [Taskbar](https://github.com/farmerbb/Taskbar) by Braden Farmer, licensed under the Apache License 2.0 (see `LICENSE` and `NOTICE`). The original README is kept in `UPSTREAM-TASKBAR-README.md`.

## Install on the tablet

1. On the tablet, open **https://github.com/Bob-Elhasan/BobOS/releases/latest** and download `BobOS.apk`.
2. Allow your browser to install unknown apps when asked. If HarmonyOS blocks it, turn off **Pure Mode** in Settings.
3. Open Bob OS and follow its setup steps, then pick it under Settings → Apps → Default apps → Launcher.

Every push to `main` builds a new APK automatically and replaces the `latest` release.

## Optional: freeform windows (needs a PC with ADB, no root)

```
adb shell settings put global enable_freeform_support 1
adb shell settings put global force_resizable_activities 1
adb reboot
```

Whether Huawei's firmware honors these settings is untested.
