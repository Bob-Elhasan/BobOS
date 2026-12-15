package com.bobbywriter.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Home screen widget: today's and overdue tasks (sent by the app through WidgetPlugin),
 * plus Quick note and New task, which open notebob:// links in the app.
 * The list is filtered by date here, so it stays right across midnight without the app.
 */
public class TodayWidget extends AppWidgetProvider {

    static final String PREFS = "notebob_widget";
    static final String KEY = "tasks";
    private static final int[] ROWS = { R.id.row1, R.id.row2, R.id.row3, R.id.row4, R.id.row5 };
    private static final int[] TITLES = { R.id.title1, R.id.title2, R.id.title3, R.id.title4, R.id.title5 };
    private static final int[] METAS = { R.id.meta1, R.id.meta2, R.id.meta3, R.id.meta4, R.id.meta5 };

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        for (int id : ids) draw(ctx, mgr, id);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context ctx, AppWidgetManager mgr, int id, Bundle options) {
        draw(ctx, mgr, id);
    }

    /** Redraw every placed widget (after the app sends new tasks). */
    static void refreshAll(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, TodayWidget.class));
        for (int id : ids) draw(ctx, mgr, id);
    }

    private static PendingIntent link(Context ctx, String url, int code) {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        i.setClass(ctx, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static void draw(Context ctx, AppWidgetManager mgr, int id) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget_today);
        v.setOnClickPendingIntent(R.id.w_quick, link(ctx, "notebob://quick", 1));
        v.setOnClickPendingIntent(R.id.w_task, link(ctx, "notebob://task", 2));
        v.setOnClickPendingIntent(R.id.w_list, link(ctx, "notebob://tasks", 3));
        v.setOnClickPendingIntent(R.id.w_head, link(ctx, "notebob://tasks", 3));

        // How many rows fit: the widget's current height, less the head and the buttons.
        Bundle o = mgr.getAppWidgetOptions(id);
        int h = o != null ? o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110) : 110;
        int fit = Math.max(1, Math.min(ROWS.length, (h - 32 - 22 - 48 - 6) / 36));

        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        List<JSONObject> due = new ArrayList<>();
        try {
            SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray a = new JSONArray(p.getString(KEY, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject t = a.getJSONObject(i);
                if (t.optString("d").compareTo(today) <= 0) due.add(t);
            }
        } catch (Exception ignored) { }
        // Overdue first, then by time; tasks without a time after timed ones.
        due.sort((x, y) -> {
            int c = x.optString("d").compareTo(y.optString("d"));
            if (c != 0) return c;
            String hx = x.optString("h"), hy = y.optString("h");
            if (hx.isEmpty() != hy.isEmpty()) return hx.isEmpty() ? 1 : -1;
            c = hx.compareTo(hy);
            return c != 0 ? c : y.optInt("p") - x.optInt("p");
        });

        int n = due.size();
        v.setTextViewText(R.id.w_count, n == 0 ? "" : String.valueOf(n));
        v.setTextViewText(R.id.w_label, "Today");
        v.setViewVisibility(R.id.w_empty, n == 0 ? View.VISIBLE : View.GONE);
        for (int i = 0; i < ROWS.length; i++) {
            if (i < n && i < fit) {
                JSONObject t = due.get(i);
                boolean late = t.optString("d").compareTo(today) < 0;
                v.setViewVisibility(ROWS[i], View.VISIBLE);
                v.setTextViewText(TITLES[i], t.optString("t"));
                String hh = t.optString("h");
                v.setTextViewText(METAS[i], late ? "Overdue" : hh.isEmpty() ? "" : hh);
                v.setTextColor(METAS[i], ctx.getColor(late ? R.color.w_late : R.color.w_dim));
            } else {
                v.setViewVisibility(ROWS[i], View.GONE);
            }
        }
        if (n > fit) {
            v.setTextViewText(TITLES[fit - 1], (n - fit + 1) + " more tasks");
            v.setTextViewText(METAS[fit - 1], "");
        }
        mgr.updateAppWidget(id, v);
    }
}
