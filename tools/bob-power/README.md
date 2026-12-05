# Start Bob Power

Bob Power lets Bob OS hide the status bar, snap and close windows, and show
the real list of open windows. It needs your computer once after each time
the tablet restarts. In between, Bob OS restarts it by itself.

You need: the tablet, a computer (Windows or Mac), and a USB-C cable.

1. **Turn on Developer options.** On the tablet open Settings, then About tablet.
   Tap **Build number** 7 times. Enter your PIN if asked.
2. **Turn on USB debugging.** Go back to Settings, then System & updates,
   then Developer options. Turn on **USB debugging** and
   **Allow ADB debugging in charge only mode**.
3. **Plug the tablet into your computer** with the USB-C cable.
4. **Run the file on your computer.**
   Windows: double-click `Start Bob Power (Windows).bat`.
   Mac: double-click `start-bob-power-mac.command`.
   The first time it downloads Google's ADB tools. That takes a minute.
5. **Tap Allow on the tablet.** When it asks "Allow USB debugging?", tick
   **Always allow from this computer** and tap **Allow**.
6. **Let it restart itself.** When the computer says "Done", Bob OS opens on
   the tablet. Tap **Let it restart itself**, tick **Always allow**, and tap
   **Allow**. You can unplug the cable.

After the tablet restarts, do steps 3 to 5 again.

## If it gets stuck

- **It keeps saying "Waiting for the tablet".** Unplug and plug the cable back
  in. On Windows, if it still waits, install Huawei HiSuite from
  consumer.huawei.com (it brings the USB driver), then run the file again.
- **The Mac says the file can't be opened.** Right-click it, choose Open, then
  Open again. If it says you don't have permission, open Terminal, type
  `bash ` (with a space), drag the file into the window, and press Return.
