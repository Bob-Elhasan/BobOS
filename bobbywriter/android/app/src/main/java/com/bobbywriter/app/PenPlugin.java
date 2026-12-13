package com.bobbywriter.app;

import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.util.HashSet;
import java.util.Set;

/**
 * Forwards stylus input the WebView does not turn into pointer events: key
 * events (some pencils send their side gestures as keys) and stylus button
 * presses. The web app listens for "penEvent" and maps them to commands.
 * Keys the user bound to a command are swallowed so the page never sees them.
 */
@CapacitorPlugin(name = "Pen")
public class PenPlugin extends Plugin {

    static PenPlugin instance;

    private final Set<Integer> captured = new HashSet<>();
    private int lastButtons = 0;
    private int lastTool = -1;

    @Override
    public void load() {
        instance = this;
    }

    @PluginMethod
    public void setCapture(PluginCall call) {
        JSArray codes = call.getArray("codes", new JSArray());
        synchronized (captured) {
            captured.clear();
            for (int i = 0; i < codes.length(); i++) {
                captured.add(codes.optInt(i));
            }
        }
        call.resolve();
    }

    private static String deviceName(InputDevice d) {
        return d == null ? "" : d.getName();
    }

    /** Returns true when the key is bound and must not reach the WebView. */
    boolean onKey(KeyEvent e) {
        int action = e.getAction();
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return false;
        int code = e.getKeyCode();
        JSObject d = new JSObject();
        d.put("kind", "key");
        d.put("action", action == KeyEvent.ACTION_DOWN ? "down" : "up");
        d.put("code", code);
        d.put("name", KeyEvent.keyCodeToString(code));
        d.put("repeat", e.getRepeatCount());
        d.put("stylus", (e.getSource() & InputDevice.SOURCE_STYLUS) == InputDevice.SOURCE_STYLUS);
        d.put("device", deviceName(e.getDevice()));
        notifyListeners("penEvent", d);
        synchronized (captured) {
            return captured.contains(code);
        }
    }

    /** Report stylus button changes and tool switches (pen tip, eraser end); never every move. */
    void onMotion(MotionEvent e) {
        int tool = e.getToolType(0);
        boolean stylusish = tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER;
        if (!stylusish) return;
        int masked = e.getActionMasked();
        int buttons = e.getButtonState();
        if (masked == MotionEvent.ACTION_BUTTON_PRESS || masked == MotionEvent.ACTION_BUTTON_RELEASE) {
            JSObject d = new JSObject();
            d.put("kind", "button");
            d.put("action", masked == MotionEvent.ACTION_BUTTON_PRESS ? "down" : "up");
            d.put("buttons", buttons);
            d.put("actionButton", e.getActionButton());
            d.put("tool", tool);
            d.put("device", deviceName(e.getDevice()));
            notifyListeners("penEvent", d);
        } else if (buttons != lastButtons) {
            // Some pens change the button state without a separate press event.
            JSObject d = new JSObject();
            d.put("kind", "button");
            d.put("action", (buttons & ~lastButtons) != 0 ? "down" : "up");
            d.put("buttons", buttons);
            d.put("actionButton", buttons ^ lastButtons);
            d.put("tool", tool);
            d.put("device", deviceName(e.getDevice()));
            notifyListeners("penEvent", d);
        }
        lastButtons = buttons;
        if (tool != lastTool) {
            JSObject d = new JSObject();
            d.put("kind", "tool");
            d.put("action", "down");
            d.put("tool", tool);
            d.put("device", deviceName(e.getDevice()));
            notifyListeners("penEvent", d);
            lastTool = tool;
        }
    }
}
