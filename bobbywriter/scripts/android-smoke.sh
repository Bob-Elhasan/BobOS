#!/usr/bin/env bash
# Install the APK on the CI emulator, start it, poke it with a finger and a
# stylus, and fail if the app crashed. logcat.txt and crash.txt are kept as
# an artifact either way.
set -u
APK="${1:-BobbyWriter.apk}"
PKG=com.bobbywriter.app

adb install -r "$APK" || exit 1
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" --ez bw_selftest true
sleep 30
adb shell input tap 540 960
sleep 2
adb shell input swipe 300 700 700 1100 400
sleep 2
adb shell input stylus tap 540 900 || true
adb shell input stylus swipe 200 800 800 820 500 || true
adb shell input keyevent 131 || true   # F1, goes through the pen key bridge
sleep 3
# Launcher shortcut links: Quick note (opens a page), then New task.
adb shell am start -W -a android.intent.action.VIEW -d "notebob://quick" "$PKG" || true
sleep 4
adb shell screencap -p /sdcard/quick.png && adb pull /sdcard/quick.png quick.png || true
adb shell am start -W -a android.intent.action.VIEW -d "notebob://task" "$PKG" || true
sleep 4
adb shell am start -W -a android.intent.action.VIEW -d "notebob://tasks" "$PKG" || true
sleep 2
echo "---- home screen widget registered ----"
adb shell dumpsys appwidget 2>/dev/null | grep -i "bobbywriter" | head -5 || true
adb shell cmd shortcut get-shortcuts --flags 2 "$PKG" 2>/dev/null | grep -o "id=[a-z_]*" | sort -u || true
adb shell screencap -p /sdcard/smoke.png && adb pull /sdcard/smoke.png smoke.png || true
# Handwriting self-test: download the English model and read one stroke.
for i in $(seq 1 45); do
  adb logcat -d -s BW-SELFTEST:* | grep -qE "OK|FAIL|CRASH" && break
  sleep 2
done
adb logcat -d > logcat.txt
echo "---- handwriting self-test ----"
grep "BW-SELFTEST" logcat.txt || echo "(no self-test output)"
grep -n -A60 "FATAL EXCEPTION" logcat.txt > crash.txt || true
echo "---- crash.txt ----"
cat crash.txt
echo "---- app log lines ----"
grep -E "Capacitor|chromium|$PKG|MlKit|mlkit" logcat.txt | tail -80
if grep -q "BW-SELFTEST.*CRASH" logcat.txt; then echo "HANDWRITING CRASHED"; exit 1; fi
if [ -s crash.txt ]; then echo "APP CRASHED"; exit 1; fi
if ! adb shell pidof "$PKG" >/dev/null; then echo "APP NOT RUNNING"; exit 1; fi
echo "App still running"
