package com.bobos.probe

import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.WindowManager
import androidx.annotation.RequiresApi

/** One line of the report: a check, how it went, and detail. */
data class Line(val name: String, val status: String, val detail: String)

object Probe {

    const val AGSL_SAMPLE = """
        uniform float2 size;
        half4 main(float2 p) {
            float2 uv = p / size;
            float d = distance(uv, float2(0.5, 0.5));
            half3 c = half3(uv.x, uv.y, 0.8 - d);
            return half4(c, 1.0);
        }
    """

    fun run(context: Context, windowManager: WindowManager, displayRefresh: List<Float>): List<Line> {
        val out = mutableListOf<Line>()
        out += device(displayRefresh)
        out += homeRole(context)
        out += blur()
        out += agsl()
        out += windowBlur(windowManager)
        out += wallpaper(context)
        out += widgets(context)
        out += apps(context)
        return out
    }

    private fun sysProp(key: String): String = try {
        val c = Class.forName("android.os.SystemProperties")
        c.getMethod("get", String::class.java, String::class.java).invoke(null, key, "") as String
    } catch (t: Throwable) { "" }

    private fun device(refresh: List<Float>): List<Line> {
        val out = mutableListOf<Line>()
        out += Line("Device", "INFO", "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        out += Line("Android", "INFO", "${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}")
        val os = try {
            val c = Class.forName("com.huawei.system.BuildEx")
            c.getMethod("getOsBrand").invoke(null) as? String ?: ""
        } catch (t: Throwable) { "" }
        val ver = sysProp("hw_sc.build.platform.version").ifEmpty { sysProp("ro.build.version.emui") }
        out += Line("Vendor OS", "INFO", "brand='$os' version='$ver'")
        out += Line("Refresh modes", "INFO", refresh.joinToString(", ") { "${"%.0f".format(it)}Hz" }.ifEmpty { "none reported" })
        return out
    }

    private fun homeRole(context: Context): List<Line> {
        val out = mutableListOf<Line>()
        try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val current = context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
            val pkg = current?.activityInfo?.packageName ?: "unknown"
            val homes = context.packageManager.queryIntentActivities(home, 0).map { it.activityInfo.packageName }.distinct()
            out += Line("Current home app", "INFO", pkg)
            out += Line("Home apps installed", "INFO", homes.joinToString(", "))
            out += Line(
                "Probe is default home", if (pkg == context.packageName) "PASS" else "TODO",
                if (pkg == context.packageName) "yes" else "not yet: set it in Settings > Apps > Default apps > Home screen, then reopen"
            )
        } catch (t: Throwable) {
            out += Line("Home role", "FAIL", t.toString())
        }
        return out
    }

    private fun blur(): List<Line> = try {
        RenderEffect.createBlurEffect(20f, 20f, Shader.TileMode.CLAMP)
        listOf(Line("RenderEffect blur (API 31)", "PASS", "created. Check the blur sample below really looks blurred."))
    } catch (t: Throwable) {
        listOf(Line("RenderEffect blur (API 31)", "FAIL", t.toString()))
    }

    private fun agsl(): List<Line> {
        if (Build.VERSION.SDK_INT < 33) {
            return listOf(Line("AGSL shaders (API 33)", "NO", "needs Android 13; this device is API ${Build.VERSION.SDK_INT}"))
        }
        return listOf(agslCompile())
    }

    @RequiresApi(33)
    private fun agslCompile(): Line = try {
        RuntimeShader(AGSL_SAMPLE)
        Line("AGSL shaders (API 33)", "PASS", "compiled")
    } catch (t: Throwable) {
        Line("AGSL shaders (API 33)", "FAIL", t.toString())
    }

    private fun windowBlur(wm: WindowManager): List<Line> = try {
        val on = wm.isCrossWindowBlurEnabled
        listOf(Line("Window blur-behind", if (on) "PASS" else "NO", "isCrossWindowBlurEnabled=$on"))
    } catch (t: Throwable) {
        listOf(Line("Window blur-behind", "FAIL", t.toString()))
    }

    private fun wallpaper(context: Context): List<Line> {
        val out = mutableListOf<Line>()
        try {
            val wm = WallpaperManager.getInstance(context)
            out += Line("Wallpaper supported", "INFO", "supported=${wm.isWallpaperSupported} setAllowed=${wm.isSetWallpaperAllowed}")
            val live = wm.wallpaperInfo
            out += Line("Live wallpaper", "INFO", live?.component?.flattenToShortString() ?: "none (static)")
            val colors = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            out += Line(
                "Wallpaper colors", if (colors != null) "PASS" else "NO",
                if (colors != null) "primary=${Integer.toHexString(colors.primaryColor.toArgb())}" else "not provided"
            )
            val d = wm.peekDrawable()
            out += Line(
                "Wallpaper image", if (d != null) "PASS" else "NO",
                if (d != null) "${d.intrinsicWidth}x${d.intrinsicHeight}" else "peekDrawable returned null (needs storage permission, or live wallpaper)"
            )
        } catch (t: Throwable) {
            out += Line("Wallpaper", "FAIL", t.toString())
        }
        return out
    }

    private fun widgets(context: Context): List<Line> = try {
        val n = AppWidgetManager.getInstance(context).installedProviders.size
        listOf(Line("Widget providers", if (n > 0) "PASS" else "NO", "$n installed"))
    } catch (t: Throwable) {
        listOf(Line("Widget providers", "FAIL", t.toString()))
    }

    private fun apps(context: Context): List<Line> = try {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val n = context.packageManager.queryIntentActivities(i, 0).size
        listOf(Line("Launchable apps visible", if (n > 3) "PASS" else "NO", "$n"))
    } catch (t: Throwable) {
        listOf(Line("Launchable apps visible", "FAIL", t.toString()))
    }
}

/** Result of one timed animation run. Hitches are counted against the run's own median frame time. */
data class FrameStats(
    val label: String, val frames: Int, val medianMs: Float, val hz: Float,
    val p95Ms: Float, val p99Ms: Float, val worstMs: Float, val hitches: Int, val displayHz: Float,
)

fun frameStats(label: String, deltasMs: List<Float>, displayHz: Float): FrameStats {
    if (deltasMs.isEmpty()) return FrameStats(label, 0, 0f, 0f, 0f, 0f, 0f, 0, displayHz)
    val sorted = deltasMs.sorted()
    fun pct(q: Float) = sorted[((sorted.size - 1) * q).toInt()]
    val median = pct(0.5f)
    return FrameStats(
        label, deltasMs.size, median, 1000f / median, pct(0.95f), pct(0.99f), sorted.last(),
        deltasMs.count { it > median * 1.5f }, displayHz,
    )
}

fun FrameStats.line(): String =
    "$label: ${"%.0f".format(hz)} fps (median ${"%.1f".format(medianMs)} ms), p95 ${"%.1f".format(p95Ms)}, " +
        "p99 ${"%.1f".format(p99Ms)}, worst ${"%.1f".format(worstMs)}, hitches $hitches/$frames, panel ${"%.0f".format(displayHz)}Hz"
