package com.bobos.shell.home

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewConfiguration
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** A widget on the home board: position and size in grid cells. */
data class PlacedWidget(val id: Int, val col: Int, val row: Int, val w: Int, val h: Int)

/** Saved widget layout. */
object WidgetStore {
    private const val FILE = "bob_home"
    private const val KEY = "widgets"
    const val HOST_ID = 1024
    const val COLUMNS = 6

    fun load(context: Context): List<PlacedWidget> = runCatching {
        val arr = JSONArray(context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PlacedWidget(o.getInt("id"), o.getInt("col"), o.getInt("row"), o.getInt("w"), o.getInt("h"))
        }
    }.getOrDefault(emptyList())

    fun save(context: Context, list: List<PlacedWidget>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("col", it.col).put("row", it.row).put("w", it.w).put("h", it.h)) }
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    /** First free spot for a w×h widget, scanning rows top to bottom. */
    fun firstFree(list: List<PlacedWidget>, w: Int, h: Int): Pair<Int, Int> {
        var row = 0
        while (true) {
            for (col in 0..(COLUMNS - w)) {
                val clash = list.any { o -> col < o.col + o.w && col + w > o.col && row < o.row + o.h && row + h > o.row }
                if (!clash) return col to row
            }
            row++
        }
    }

    /** Cells a provider wants by default (about 74 dp per cell, as Android suggests). */
    fun defaultSpan(info: AppWidgetProviderInfo, density: Float): Pair<Int, Int> {
        fun cells(px: Int) = ((px / density + 30) / 100).toInt().coerceIn(1, COLUMNS)
        return cells(info.minWidth).coerceAtLeast(2) to cells(info.minHeight).coerceAtLeast(1)
    }
}

/**
 * Widget view that lets the home screen detect a long press even when the
 * widget's own buttons would otherwise take the touch, like launchers do.
 */
class BobWidgetHostView(context: Context) : AppWidgetHostView(context) {
    var onLongPress: (() -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())
    private var downX = 0f
    private var downY = 0f
    private var fired = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPress = Runnable {
        fired = true
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        onLongPress?.invoke()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fired = false
                downX = ev.x
                downY = ev.y
                handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop) handler.removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(longPress)
        }
        return fired
    }
}

class BobWidgetHost(context: Context) : AppWidgetHost(context, WidgetStore.HOST_ID) {
    override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
        BobWidgetHostView(context)
}

/** Tells the widget how big it is now, in dp, so it can lay itself out. */
fun AppWidgetHostView.applySize(widthDp: Int, heightDp: Int) {
    runCatching {
        updateAppWidgetSize(Bundle(), widthDp, heightDp, widthDp, heightDp)
    }
}

fun widgetManager(context: Context): AppWidgetManager = AppWidgetManager.getInstance(context)
