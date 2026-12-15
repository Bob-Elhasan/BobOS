package com.bobbywriter.app;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/** The web app sends its open tasks here; the home screen widget reads them. */
@CapacitorPlugin(name = "NoteBobWidget")
public class WidgetPlugin extends Plugin {

    @PluginMethod
    public void update(PluginCall call) {
        String json = call.getString("tasks", "[]");
        Context ctx = getContext();
        ctx.getSharedPreferences(TodayWidget.PREFS, Context.MODE_PRIVATE).edit().putString(TodayWidget.KEY, json).apply();
        TodayWidget.refreshAll(ctx);
        call.resolve();
    }

    /** Ask the launcher to place the widget. Some launchers (HarmonyOS among them) don't offer this. */
    @PluginMethod
    public void pin(PluginCall call) {
        Context ctx = getContext();
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        boolean ok = false;
        try {
            if (mgr.isRequestPinAppWidgetSupported()) ok = mgr.requestPinAppWidget(new ComponentName(ctx, TodayWidget.class), null, null);
        } catch (Exception ignored) { }
        JSObject r = new JSObject();
        r.put("requested", ok);
        r.put("placed", mgr.getAppWidgetIds(new ComponentName(ctx, TodayWidget.class)).length);
        call.resolve(r);
    }
}
