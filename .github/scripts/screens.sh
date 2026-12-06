#!/usr/bin/env bash
# Runs on the CI emulator: installs Bob OS on a simulated SLG-W09 and
# screenshots every main surface into screens/.
set -u
PKG=com.bobos.shell
OUT=screens
mkdir -p "$OUT"

shot() {
  sleep "${2:-2}"
  adb exec-out screencap -p > "$OUT/$1.png"
  echo "captured $1"
}

# Match the tablet: the emulator skin is 2800x1840; density 287 like SLG-W09.
adb shell wm density 287
adb shell wm size
adb shell settings put system user_rotation 0
adb shell settings put system accelerometer_rotation 0

adb install -r -g BobOS-debug.apk

# Sample data: first launcher apps on the emulator become pins, favorites and a workspace.
mapfile -t APPS < <(adb shell cmd package query-activities --components -a android.intent.action.MAIN -c android.intent.category.LAUNCHER \
  | tr -d '\r' | grep '/' | grep -v "$PKG" | head -8)
echo "apps: ${APPS[*]}"

pins=""
favs=""
for c in "${APPS[@]:0:5}"; do
  p="${c%%/*}"; a="${c#*/}"; [[ "$a" == .* ]] && a="$p$a"
  label="${p##*.}"
  pins+="${label}|${p}|${a}&#10;"
  favs+="${p},"
done
p0="${APPS[0]%%/*}"; p1="${APPS[1]%%/*}"; p2="${APPS[2]%%/*}"

cat > bob_dock.xml <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="pins">${pins}</string>
</map>
XML
cat > bob_home.xml <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="favorites">${favs%,}</string>
    <string name="workspaces">[{&quot;name&quot;:&quot;Writing&quot;,&quot;slots&quot;:[{&quot;pkg&quot;:&quot;${p0}&quot;,&quot;snap&quot;:&quot;LEFT_TWO_THIRDS&quot;},{&quot;pkg&quot;:&quot;${p1}&quot;,&quot;snap&quot;:&quot;RIGHT_THIRD&quot;}]},{&quot;name&quot;:&quot;Research&quot;,&quot;slots&quot;:[{&quot;pkg&quot;:&quot;${p0}&quot;,&quot;snap&quot;:&quot;LEFT&quot;},{&quot;pkg&quot;:&quot;${p1}&quot;,&quot;snap&quot;:&quot;TOP_RIGHT&quot;},{&quot;pkg&quot;:&quot;${p2}&quot;,&quot;snap&quot;:&quot;BOTTOM_RIGHT&quot;}]}]</string>
</map>
XML

adb shell am force-stop $PKG
for f in bob_dock.xml bob_home.xml; do
  adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs && cat > shared_prefs/$f'" < "$f"
done

# Shell service, keyboard and home app, as on the tablet.
adb shell settings put secure enabled_accessibility_services $PKG/$PKG.shell.BobShellService
adb shell settings put secure accessibility_enabled 1
adb shell ime enable $PKG/.keyboard.BobKeyboardService
adb shell ime set $PKG/.keyboard.BobKeyboardService
adb shell cmd package set-home-activity $PKG/.home.HomeActivity
adb shell cmd notification allow_listener $PKG/$PKG.shell.BobNotificationService
adb shell appops set $PKG WRITE_SETTINGS allow
adb shell "cmd notification post -S bigtext -t 'Mona' chat1 'Can you send the slides before 3? I will review them on the train.'" >/dev/null
adb shell "cmd notification post -S bigtext -t 'Build passed' ci1 'Bob OS build 25 is ready to install.'" >/dev/null
adb shell settings put global enable_freeform_support 1

# Open a few apps so recents and previews exist.
for c in "${APPS[@]:0:3}"; do
  adb shell am start -n "$c" >/dev/null 2>&1
  sleep 4
done

adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell input keyevent KEYCODE_HOME
shot 01-home 4

adb shell input keyevent KEYCODE_BACK
adb shell am start -n $PKG/.home.HomeActivity --es bob_debug allapps
shot 02-all-apps 5

adb shell am start -n $PKG/.home.HomeActivity --es bob_debug search:se
shot 03-search 5

adb shell am start -n $PKG/.home.HomeActivity --es bob_debug workspace
shot 04-new-workspace 5

adb shell input keyevent KEYCODE_HOME
adb shell am broadcast -a com.bobos.shell.SWITCHER -p $PKG
shot 05-switcher 6
adb shell am broadcast -a com.bobos.shell.SWITCHER -p $PKG >/dev/null 2>&1
sleep 3

adb shell input keyevent KEYCODE_HOME
adb shell am broadcast -a com.bobos.shell.PANEL -p $PKG --es kind notifications >/dev/null
shot 09-notifications 4
adb shell am broadcast -a com.bobos.shell.PANEL -p $PKG --es kind notifications >/dev/null
sleep 2
adb shell am broadcast -a com.bobos.shell.PANEL -p $PKG --es kind controls >/dev/null
shot 10-controls 4
adb shell am broadcast -a com.bobos.shell.PANEL -p $PKG --es kind controls >/dev/null
sleep 2

adb shell input keyevent KEYCODE_HOME
adb shell am start -n $PKG/.home.HomeActivity --es bob_debug customize
shot 11-customize 4
adb shell input keyevent KEYCODE_BACK
# Desktop edit mode: grid dots, widget handles, the edit bar.
adb shell am start -n $PKG/.home.HomeActivity --es bob_debug edit
shot 12b-desktop-edit 3
adb shell input keyevent KEYCODE_BACK

# Keyboard: focus the Bob OS keyboard test field via the settings app's keyboard page.
adb shell input keyevent KEYCODE_HOME
adb shell am start -n $PKG/.home.HomeActivity --es bob_debug focus
shot 06-keyboard 6
adb shell input tap 382 1775
shot 12-emoji 4

adb shell am start -n $PKG/.MainActivity
shot 07-setup 6
adb shell am start -n $PKG/.MainActivity --ez skip_setup true
shot 18-settings 5
adb shell input tap 300 470
shot 17-settings-home-dock 4

# Portrait.
adb shell input keyevent KEYCODE_HOME
adb shell settings put system user_rotation 1
adb shell wm size 1840x2800
shot 08-home-portrait 6
adb shell wm size reset
adb shell settings put system user_rotation 0
sleep 3

adb logcat -d -b crash > "$OUT/crash.txt" 2>/dev/null
adb logcat -d | grep -iE "bobos|AndroidRuntime" | tail -300 > "$OUT/bobos-log.txt" 2>/dev/null
adb shell dumpsys accessibility | grep -iE "enabled|bobos" | head -20 > "$OUT/accessibility.txt"
adb shell settings get secure default_input_method > "$OUT/ime.txt"
ls -la "$OUT"

adb shell appwidget grantbind --package $PKG --user 0 >/dev/null 2>&1
adb shell am start -n $PKG/.home.HomeActivity --es bob_debug widgets
shot 15-widget-picker 5
adb shell input tap 600 520
shot 16-widget-placed 6
adb shell input keyevent KEYCODE_HOME
adb shell am broadcast -a com.bobos.shell.FLYOUT -p $PKG >/dev/null
shot 14-snap-layouts 4
adb shell input tap 200 1700
adb shell input keyevent KEYCODE_HOME

# Bob Power: start the built-in helper exactly as a user would, then test it.
adb shell 'CP=$(pm path com.bobos.shell | head -1 | cut -d: -f2); CLASSPATH=$CP setsid app_process /system/bin --nice-name=bob_power com.bobos.shell.power.BobPowerServer >/dev/null 2>&1 </dev/null &'
sleep 6
adb shell ps -A | grep -i bob_power > "$OUT/power.txt" 2>&1
adb shell cat /data/local/tmp/bob_power.log >> "$OUT/power.txt" 2>&1
echo "== listening sockets" >> "$OUT/power.txt"
adb shell "netstat -ltn 2>/dev/null || ss -ltn" | grep -E "42420|Proto|State" >> "$OUT/power.txt" 2>&1
echo "== shell-side ping" >> "$OUT/power.txt"
# A caller without the key must get nothing useful back.
adb shell 'printf "HELLO abc\nAUTH wrong\nPING\n" | nc -w 2 127.0.0.1 42420' >> "$OUT/power.txt" 2>&1
adb shell ls -l /sdcard/Android/data/com.bobos.shell/files/ >> "$OUT/power.txt" 2>&1
adb shell am broadcast -a com.bobos.shell.POWER_TEST -p $PKG >/dev/null
sleep 8
echo "== app log" >> "$OUT/power.txt"
adb logcat -d | grep -iE "BobOS|avc.*bob|avc.*42420" | tail -25 >> "$OUT/power.txt" 2>&1
adb shell am start -n $PKG/.MainActivity --ez skip_setup true --es page Windows
shot 21-bob-power 6

# Over an app the bar auto-hides; a swipe up from the bottom edge brings it back.
adb shell am start -n com.android.settings/.Settings >/dev/null
shot 20-bottom-bar 6
SIZE=$(adb shell wm size | tail -1 | sed 's/.*: //')
W=${SIZE%x*}; H=${SIZE#*x}
# Bob OS's strip sits just above the system edge: aim at its middle (bottom offset + 14dp).
D=$(adb shell wm density | tail -1 | grep -o '[0-9]*$')
Y=$((H - (20 + 14) * D / 160))
adb shell input swipe $((W/2)) $Y $((W/2)) $((Y-220)) 180
shot 20b-bar-peek 1
{
  echo "== size $SIZE density $(adb shell wm density | tail -1)"
  echo "== nav mode $(adb shell settings get secure navigation_mode)"
  echo "== bob overlays"
  adb shell dumpsys window windows | grep -E "Window #|mFrame=|mAttrs=" | grep -B1 -A1 -i "bobos" | head -60
} >> "$OUT/statusbar.txt" 2>&1
echo "== status bar policy: $(adb shell settings get global policy_control)" >> "$OUT/statusbar.txt"
adb shell input keyevent KEYCODE_HOME

# Overview (Mission Control style) with real windows and the Desktops bar.
adb shell am start --windowingMode 5 -n com.android.contacts/.activities.PeopleActivity >/dev/null 2>&1
sleep 2
adb shell am start --windowingMode 5 -n com.android.settings/.Settings >/dev/null 2>&1
sleep 3
for T in $(adb shell am stack list | grep -E "taskId=[0-9]+: com.android.(settings|contacts)" | sed -E 's/.*taskId=([0-9]+): ([a-z.]+).*/\1:\2/'); do
  ID=${T%%:*}; P=${T#*:}
  if [ "$P" = "com.android.settings" ]; then adb shell am task resize $ID 1420 120 2740 1700; else adb shell am task resize $ID 60 120 1380 1500; fi
done
sleep 2
adb shell am broadcast -a com.bobos.shell.SWITCHER -p $PKG >/dev/null
shot 22-overview 6
adb shell am broadcast -a com.bobos.shell.SWITCHER -p $PKG >/dev/null
sleep 2
adb shell input keyevent KEYCODE_HOME

# ---- Dark mode: the same main screens again.
adb shell input keyevent KEYCODE_HOME
adb shell cmd uimode night yes
sleep 4
adb shell input keyevent KEYCODE_HOME
shot dark-01-home 4
adb shell am broadcast -a com.bobos.shell.PANEL -p $PKG --es kind notifications >/dev/null
shot dark-02-notifications 4
adb shell am broadcast -a com.bobos.shell.PANEL -p $PKG --es kind notifications >/dev/null
sleep 2
adb shell am broadcast -a com.bobos.shell.PANEL -p $PKG --es kind controls >/dev/null
shot dark-03-controls 4
adb shell am broadcast -a com.bobos.shell.PANEL -p $PKG --es kind controls >/dev/null
sleep 2
adb shell am broadcast -a com.bobos.shell.SWITCHER -p $PKG >/dev/null
shot dark-04-switcher 5
adb shell am broadcast -a com.bobos.shell.SWITCHER -p $PKG >/dev/null
sleep 2
adb shell am start -n $PKG/.home.HomeActivity --es bob_debug focus
shot dark-05-keyboard 6
adb shell input keyevent KEYCODE_BACK
adb shell am start -n $PKG/.MainActivity
shot dark-06-setup 5
adb shell am start -n $PKG/.MainActivity --ez skip_setup true
shot dark-07-settings 5
adb shell am start -n $PKG/.MainActivity --ez skip_setup true --es page Huawei
shot dark-08-huawei 4
adb shell am start -n $PKG/.MainActivity --ez skip_setup true --es page Assistant
shot dark-10-assistant-settings 4
adb shell am start -n $PKG/.home.HomeActivity --es bob_debug search:notes
shot dark-11-home-ask 4
adb shell am start -n $PKG/.home.HomeActivity --es bob_debug assistant
shot dark-12-assistant 5
adb shell input keyevent KEYCODE_BACK
adb shell am start -n $PKG/.home.HomeActivity --es bob_debug customize
shot dark-09-customize 5
adb shell input keyevent KEYCODE_BACK
adb shell cmd uimode night no

# ---- Recon: window-management commands available to the shell user (Shizuku runs as this user).
R="$OUT/recon.txt"
{
  echo "== am help (task/stack)"; adb shell am help 2>&1 | grep -iE -A3 "task |stack " | head -80
  echo "== freeform setting"; adb shell settings put global enable_freeform_support 1; adb shell settings get global enable_freeform_support
  echo "== launch settings freeform"; adb shell am start --windowingMode 5 -n com.android.settings/.Settings 2>&1
  sleep 4
  echo "== recents dump"; adb shell dumpsys activity recents 2>&1 | grep -E "Recent #|taskId|mBounds|windowingMode|realActivity" | head -40
  echo "== activities dump"; adb shell dumpsys activity activities 2>&1 | grep -E "Task id|bounds|mode=|realActivity|ActivityRecord" | head -40
} > "$R" 2>&1
TID=$(adb shell dumpsys activity recents | grep -m1 -oE "taskId=[0-9]+" | cut -d= -f2)
{
  echo "== first task id: $TID"
  echo "== am task resize"; adb shell am task resize $TID 100 100 1400 900 2>&1
  echo "== cmd activity task resize"; adb shell cmd activity task resize $TID 100 100 1400 900 2>&1
  echo "== am stack list"; adb shell am stack list 2>&1 | head -20
  echo "== statusbar help"; adb shell cmd statusbar help 2>&1 | head -60
  echo "== disable clock+icons"; adb shell cmd statusbar send-disable-flag clock system-icons notification-icons 2>&1
} >> "$R" 2>&1
adb exec-out screencap -p > "$OUT/13-freeform-recon.png"
adb shell input keyevent KEYCODE_HOME
sleep 2
adb exec-out screencap -p > "$OUT/19-statusbar-disabled.png"
adb shell cmd statusbar send-disable-flag none >/dev/null 2>&1
cp "$R" "$OUT/recon.png.txt" 2>/dev/null

# The launcher over an app, then typing into it from a hardware keyboard.
adb shell am start -n com.android.settings/.Settings >/dev/null
sleep 3
adb shell am broadcast -a com.bobos.shell.LAUNCHER -p $PKG >/dev/null
shot 22-launcher-over-app 4
adb shell input text "set"
shot 23-launcher-typed 3
adb shell input keyevent KEYCODE_ESCAPE
adb shell input keyevent KEYCODE_ESCAPE
adb shell input keyevent KEYCODE_HOME

# Typing on the bare desktop opens the launcher with what was typed.
sleep 2
adb shell input text "c"
shot 24-home-type-to-search 3
adb shell input keyevent KEYCODE_HOME

# Light theme: every surface has to stay readable.
adb shell cmd uimode night no
sleep 3
adb shell input keyevent KEYCODE_HOME
shot 25-light-home 5
adb shell am start -n $PKG/.home.HomeActivity --es bob_debug allapps
shot 26-light-launcher 4
adb shell input keyevent KEYCODE_HOME
adb shell am broadcast -a com.bobos.shell.PANEL -p $PKG --es kind controls >/dev/null
shot 27-light-controls 4
adb shell am broadcast -a com.bobos.shell.PANEL -p $PKG --es kind controls >/dev/null
adb shell am start -n $PKG/.MainActivity --ez skip_setup true
shot 28-light-settings 5
adb shell input keyevent KEYCODE_HOME
adb shell cmd uimode night yes
sleep 2

# ---------------------------------------------------------------- pass / fail
# The shrunk build is what goes on the tablet: it must start, open its main
# screens and keep the Claude SDK working, with nothing crashing on the way.
adb logcat -d -b crash > "$OUT/crash.txt" 2>/dev/null
adb logcat -c
adb install -r -g BobOS.apk
adb shell am start -n $PKG/.home.HomeActivity >/dev/null
shot 30-release-home 6
adb shell am start -n $PKG/.MainActivity --ez skip_setup true --ez bob_selftest true >/dev/null
shot 31-release-settings 6
adb logcat -d -b crash > "$OUT/crash-release.txt" 2>/dev/null
adb logcat -d -s BobSelfTest > "$OUT/selftest.txt" 2>/dev/null

fail=0
if grep -q "$PKG" "$OUT/crash.txt"; then echo "FAIL: Bob OS crashed during the screen run"; grep -B2 -A25 "$PKG" "$OUT/crash.txt" | head -80; fail=1; fi
if grep -q "$PKG" "$OUT/crash-release.txt"; then echo "FAIL: the release build crashed"; head -80 "$OUT/crash-release.txt"; fail=1; fi
if ! grep -q "BobSelfTest: OK" "$OUT/selftest.txt"; then echo "FAIL: Claude SDK self-test did not pass in the release build"; cat "$OUT/selftest.txt"; fail=1; fi
if ! grep -q "$PKG" "$OUT/accessibility.txt"; then echo "FAIL: the shell service was not enabled"; fail=1; fi
echo "result: $([ $fail = 0 ] && echo PASS || echo FAIL)" | tee "$OUT/result.txt"
exit $fail
