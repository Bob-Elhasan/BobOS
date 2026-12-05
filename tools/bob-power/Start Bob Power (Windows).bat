@echo off
rem Starts Bob Power on the tablet. Double-click this file.
rem It downloads Google's ADB tools next to this file the first time.
setlocal
title Start Bob Power
set "HERE=%~dp0"
set "ADB=%HERE%platform-tools\adb.exe"
set "OUT=%TEMP%\bob-power-output.txt"
echo.
echo   Start Bob Power
echo   ---------------
echo.

if exist "%ADB%" goto have_adb
echo   Downloading Google's ADB tools. This happens only once...
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; $ProgressPreference='SilentlyContinue'; [Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12; $zip=Join-Path $env:HERE 'platform-tools.zip'; Invoke-WebRequest -Uri 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip' -OutFile $zip; Expand-Archive -Path $zip -DestinationPath $env:HERE -Force; Remove-Item $zip"
if not exist "%ADB%" goto no_download

:have_adb
"%ADB%" start-server >nul 2>nul
echo   Plug the tablet into this computer with the USB cable.
echo.
echo   On the tablet: if it asks "Allow USB debugging?",
echo   tick "Always allow from this computer" and tap Allow.
echo.
echo   Waiting for the tablet...
"%ADB%" wait-for-device
if errorlevel 1 goto failed

"%ADB%" shell pm path com.bobos.shell > "%OUT%" 2>&1
findstr /c:"package:" "%OUT%" >nul
if errorlevel 1 goto no_bobos

echo   Found the tablet. Setting up...

rem a. Lets Bob OS keep USB debugging switched on. Fine if it fails.
"%ADB%" shell pm grant com.bobos.shell android.permission.WRITE_SECURE_SETTINGS >nul 2>nul

rem c. The tablet keeps listening for ADB on port 5555 until it restarts, so Bob OS
rem    can restart Bob Power by itself. This restarts the tablet's ADB service, which
rem    would stop Bob Power, so it runs before Bob Power is started.
set "SELF=0"
"%ADB%" tcpip 5555 > "%OUT%" 2>&1
findstr /i /c:"restarting" "%OUT%" >nul
if not errorlevel 1 set "SELF=1"
timeout /t 3 /nobreak >nul
"%ADB%" wait-for-device

rem b. Start Bob Power. Same command as BobPower.START_COMMAND in
rem    app/src/main/java/com/bobos/shell/power/BobPower.kt. Keep the two the same.
"%ADB%" shell "CP=$(pm path com.bobos.shell | head -1 | cut -d: -f2); CLASSPATH=$CP setsid app_process /system/bin --nice-name=bob_power com.bobos.shell.power.BobPowerServer >/dev/null 2>&1 </dev/null &"

rem d. Check that it is running.
timeout /t 2 /nobreak >nul
"%ADB%" shell "pidof bob_power >/dev/null && echo BOB_UP || (grep -qi ':A5B4 ' /proc/net/tcp /proc/net/tcp6 && echo BOB_UP)" > "%OUT%" 2>&1
findstr /c:"BOB_UP" "%OUT%" >nul
if errorlevel 1 goto failed

rem Open Bob OS's Windows settings on the tablet for the last step.
"%ADB%" shell am start -n com.bobos.shell/.MainActivity --ez skip_setup true --es page Windows >nul 2>nul

echo.
echo   ======================================
echo    Done. Bob Power is running.
echo   ======================================
echo.
if "%SELF%"=="1" (
  echo   Last step, on the tablet: tap "Let it restart itself",
  echo   tick "Always allow", then tap Allow.
  echo   After that it restarts itself until the tablet restarts.
) else (
  echo   Note: the tablet did not keep ADB on. If Bob Power stops,
  echo   run this file again.
)
echo.
echo   You can unplug the cable now.
goto finish

:no_download
echo.
echo   Could not download the ADB tools.
echo   Check the internet connection and try again.
goto finish

:no_bobos
echo.
echo   Bob OS is not installed on this tablet. Install it first, then try again.
goto finish

:failed
echo.
echo   Something went wrong. Bob Power is not running.
echo   Unplug the cable, plug it back in, and run this file again.
goto finish

:finish
echo.
pause
endlocal
