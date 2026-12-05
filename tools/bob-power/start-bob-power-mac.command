#!/bin/bash
# Starts Bob Power on the tablet from a Mac. Double-click this file.
# It downloads Google's ADB tools next to this file the first time.

HERE="$(cd "$(dirname "$0")" && pwd)"
ADB="$HERE/platform-tools/adb"
clear
echo
echo "  Start Bob Power"
echo "  ---------------"
echo

finish() {
  echo
  read -r -p "  Press Enter to close this window." _
  exit "$1"
}

if [ ! -x "$ADB" ]; then
  echo "  Downloading Google's ADB tools. This happens only once..."
  if ! curl -fsSL -o "$HERE/platform-tools.zip" https://dl.google.com/android/repository/platform-tools-latest-darwin.zip \
    || ! unzip -oq "$HERE/platform-tools.zip" -d "$HERE"; then
    echo
    echo "  Could not download the ADB tools."
    echo "  Check the internet connection and try again."
    finish 1
  fi
  rm -f "$HERE/platform-tools.zip"
fi

"$ADB" start-server >/dev/null 2>&1
echo "  Plug the tablet into this Mac with the USB cable."
echo
echo "  On the tablet: if it asks \"Allow USB debugging?\","
echo "  tick \"Always allow from this computer\" and tap Allow."
echo
echo "  Waiting for the tablet..."
"$ADB" wait-for-device || { echo; echo "  Something went wrong. Unplug the cable, plug it back in, and try again."; finish 1; }

if ! "$ADB" shell pm path com.bobos.shell 2>/dev/null | grep -q "package:"; then
  echo
  echo "  Bob OS is not installed on this tablet. Install it first, then try again."
  finish 1
fi
echo "  Found the tablet. Setting up..."

# a. Lets Bob OS keep USB debugging switched on. Fine if it fails.
"$ADB" shell pm grant com.bobos.shell android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1

# c. The tablet keeps listening for ADB on port 5555 until it restarts, so Bob OS
#    can restart Bob Power by itself. This restarts the tablet's ADB service, which
#    would stop Bob Power, so it runs before Bob Power is started.
SELF=0
"$ADB" tcpip 5555 2>&1 | grep -qi "restarting" && SELF=1
sleep 3
"$ADB" wait-for-device

# b. Start Bob Power. Same command as BobPower.START_COMMAND in
#    app/src/main/java/com/bobos/shell/power/BobPower.kt. Keep the two the same.
"$ADB" shell 'CP=$(pm path com.bobos.shell | head -1 | cut -d: -f2); CLASSPATH=$CP setsid app_process /system/bin --nice-name=bob_power com.bobos.shell.power.BobPowerServer >/dev/null 2>&1 </dev/null &'

# d. Check that it is running.
sleep 2
if ! "$ADB" shell "pidof bob_power >/dev/null && echo BOB_UP || (grep -qi ':A5B4 ' /proc/net/tcp /proc/net/tcp6 && echo BOB_UP)" 2>/dev/null | grep -q BOB_UP; then
  echo
  echo "  Something went wrong. Bob Power is not running."
  echo "  Unplug the cable, plug it back in, and run this file again."
  finish 1
fi

# Open Bob OS's Windows settings on the tablet for the last step.
"$ADB" shell am start -n com.bobos.shell/.MainActivity --ez skip_setup true --es page Windows >/dev/null 2>&1

echo
echo "  ======================================"
echo "   Done. Bob Power is running."
echo "  ======================================"
echo
if [ "$SELF" = "1" ]; then
  echo "  Last step, on the tablet: tap \"Let it restart itself\","
  echo "  tick \"Always allow\", then tap Allow."
  echo "  After that it restarts itself until the tablet restarts."
else
  echo "  Note: the tablet did not keep ADB on. If Bob Power stops,"
  echo "  run this file again."
fi
echo
echo "  You can unplug the cable now."
finish 0
