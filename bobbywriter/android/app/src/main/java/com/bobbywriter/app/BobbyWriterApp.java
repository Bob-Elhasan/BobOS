package com.bobbywriter.app;

import android.app.Application;
import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

/**
 * Catches any crash, including ones in library start-up code that runs before
 * the first screen, and saves the stack trace. MainActivity shows it on the
 * next launch so it can be copied and reported.
 */
public class BobbyWriterApp extends Application {

    static final String CRASH_FILE = "last-crash.txt";

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                StringWriter sw = new StringWriter();
                error.printStackTrace(new PrintWriter(sw));
                String version = "?";
                try {
                    version = base.getPackageManager().getPackageInfo(base.getPackageName(), 0).versionName;
                } catch (Throwable ignored) {
                    // keep "?"
                }
                String text = "BobbyWriter " + version + " on Android " + android.os.Build.VERSION.SDK_INT
                    + " (" + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + ")\nThread: " + thread.getName() + "\n\n" + sw;
                File f = new File(base.getFilesDir(), CRASH_FILE);
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(text.getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {
                // Never let the crash reporter itself get in the way.
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }
}
