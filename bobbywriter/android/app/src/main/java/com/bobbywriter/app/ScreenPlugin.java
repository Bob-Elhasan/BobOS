package com.bobbywriter.app;

import android.app.Activity;
import android.view.View;
import android.view.Window;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/** Full screen (immersive) mode and the real system bar sizes, for the web layout. */
@CapacitorPlugin(name = "NoteBobScreen")
public class ScreenPlugin extends Plugin {

    @PluginMethod
    public void setImmersive(PluginCall call) {
        final boolean on = Boolean.TRUE.equals(call.getBoolean("on", true));
        final Activity act = getActivity();
        if (act == null) { call.resolve(); return; }
        act.runOnUiThread(() -> {
            try {
                Window w = act.getWindow();
                WindowInsetsControllerCompat c = WindowCompat.getInsetsController(w, w.getDecorView());
                c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                if (on) c.hide(WindowInsetsCompat.Type.systemBars());
                else c.show(WindowInsetsCompat.Type.systemBars());
            } catch (Exception ignored) { }
            call.resolve();
        });
    }

    /** Space the status bar, navigation bar and camera cutout take right now, in CSS pixels. */
    @PluginMethod
    public void insets(PluginCall call) {
        final Activity act = getActivity();
        if (act == null) { call.resolve(new JSObject()); return; }
        act.runOnUiThread(() -> {
            JSObject r = new JSObject();
            try {
                View v = act.getWindow().getDecorView();
                WindowInsetsCompat wi = ViewCompat.getRootWindowInsets(v);
                float d = act.getResources().getDisplayMetrics().density;
                if (wi != null) {
                    Insets i = wi.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                    r.put("top", i.top / d);
                    r.put("bottom", i.bottom / d);
                    r.put("left", i.left / d);
                    r.put("right", i.right / d);
                }
            } catch (Exception ignored) { }
            call.resolve(r);
        });
    }
}
