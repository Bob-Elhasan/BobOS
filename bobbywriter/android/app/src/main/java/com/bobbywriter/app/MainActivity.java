package com.bobbywriter.app;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import android.view.KeyEvent;
import android.view.MotionEvent;
import androidx.activity.EdgeToEdge;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        registerPlugin(PenPlugin.class);
        registerPlugin(InkRecognizerPlugin.class);
        registerPlugin(WidgetPlugin.class);
        registerPlugin(ScreenPlugin.class);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        showLastCrash();
        if (getIntent() != null && getIntent().getBooleanExtra("bw_selftest", false)) InkRecognizerPlugin.selfTest(this);
    }

    /** If the app crashed last time, show what happened so it can be copied and reported. */
    private void showLastCrash() {
        File f = new File(getFilesDir(), BobbyWriterApp.CRASH_FILE);
        if (!f.exists()) return;
        String text;
        try {
            text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            text = "Could not read the crash report: " + e;
        }
        f.delete();
        final String report = text;
        new AlertDialog.Builder(this)
            .setTitle("NoteBob closed unexpectedly last time")
            .setMessage(report.length() > 4000 ? report.substring(0, 4000) + "\n…" : report)
            .setPositiveButton("Copy report", (d, w) -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("BobbyWriter crash", report));
            })
            .setNegativeButton("Close", null)
            .show();
    }

    // Pencil gestures that arrive as keys or stylus buttons go to PenPlugin first.

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        PenPlugin pen = PenPlugin.instance;
        if (pen != null && pen.onKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        PenPlugin pen = PenPlugin.instance;
        if (pen != null) pen.onMotion(event);
        return super.dispatchTouchEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        PenPlugin pen = PenPlugin.instance;
        if (pen != null) pen.onMotion(event);
        return super.dispatchGenericMotionEvent(event);
    }
}
