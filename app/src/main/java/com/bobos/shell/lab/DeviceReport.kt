package com.bobos.shell.lab

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.InputDevice
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.core.app.NotificationManagerCompat

data class ReportSection(val title: String, val rows: List<Pair<String, String>>)

/** Collects everything the research said must be measured on the tablet. */
object DeviceReport {

    fun collect(context: Context): List<ReportSection> = listOf(
        platform(),
        display(context),
        inputDevices(context),
        windowing(context),
        permissions(context),
    )

    fun asText(sections: List<ReportSection>, extra: List<String> = emptyList()): String = buildString {
        appendLine("Bob OS Device Lab report")
        sections.forEach { s ->
            appendLine()
            appendLine("## ${s.title}")
            s.rows.forEach { (k, v) -> appendLine("$k: $v") }
        }
        if (extra.isNotEmpty()) {
            appendLine()
            appendLine("## Input log")
            extra.forEach { appendLine(it) }
        }
    }

    private fun platform() = ReportSection(
        "Platform",
        listOf(
            "Model" to Build.MODEL,
            "Manufacturer" to Build.MANUFACTURER,
            "Device" to Build.DEVICE,
            "Android release" to Build.VERSION.RELEASE,
            "API level" to Build.VERSION.SDK_INT.toString(),
            "Security patch" to Build.VERSION.SECURITY_PATCH,
            "Build" to Build.DISPLAY,
            "HarmonyOS version" to prop("hw_sc.build.platform.version"),
            "EMUI/OS prop" to prop("ro.build.version.emui"),
            "Huawei build" to prop("ro.huawei.build.display.id"),
        ),
    )

    private fun display(context: Context): ReportSection {
        val dm = context.resources.displayMetrics
        val cfg = context.resources.configuration
        val wm = context.getSystemService(WindowManager::class.java)
        val bounds = wm.maximumWindowMetrics.bounds
        @Suppress("DEPRECATION")
        val disp = wm.defaultDisplay
        val modes = disp.supportedModes.joinToString { "${it.physicalWidth}x${it.physicalHeight}@${"%.0f".format(it.refreshRate)}" }
        return ReportSection(
            "Display",
            listOf(
                "Max window (px)" to "${bounds.width()} x ${bounds.height()}",
                "densityDpi" to dm.densityDpi.toString(),
                "density" to dm.density.toString(),
                "screenWidthDp x screenHeightDp" to "${cfg.screenWidthDp} x ${cfg.screenHeightDp}",
                "smallestScreenWidthDp" to cfg.smallestScreenWidthDp.toString(),
                "Font scale" to cfg.fontScale.toString(),
                "Refresh rate now" to "%.1f".format(disp.refreshRate),
                "Supported modes" to modes,
                "System density prop" to prop("ro.sf.lcd_density"),
            ),
        )
    }

    private fun inputDevices(context: Context): ReportSection {
        val cfg = context.resources.configuration
        val rows = mutableListOf(
            "Config keyboard" to when (cfg.keyboard) {
                Configuration.KEYBOARD_QWERTY -> "QWERTY"
                Configuration.KEYBOARD_NOKEYS -> "none"
                Configuration.KEYBOARD_12KEY -> "12-key"
                else -> cfg.keyboard.toString()
            },
            "Hard keyboard hidden" to when (cfg.hardKeyboardHidden) {
                Configuration.HARDKEYBOARDHIDDEN_NO -> "no (attached)"
                Configuration.HARDKEYBOARDHIDDEN_YES -> "yes"
                else -> "undefined"
            },
            "Default input method" to (Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: "?"),
        )
        InputDevice.getDeviceIds().forEach { id ->
            val d = InputDevice.getDevice(id) ?: return@forEach
            val kinds = buildList {
                if (d.supportsSource(InputDevice.SOURCE_KEYBOARD)) add("keyboard")
                if (d.supportsSource(InputDevice.SOURCE_STYLUS)) add("stylus")
                if (d.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)) add("touchscreen")
                if (d.supportsSource(InputDevice.SOURCE_MOUSE)) add("mouse")
                if (d.supportsSource(InputDevice.SOURCE_BLUETOOTH_STYLUS)) add("bt-stylus")
            }
            val kbType = when (d.keyboardType) {
                InputDevice.KEYBOARD_TYPE_ALPHABETIC -> "alphabetic"
                InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC -> "non-alphabetic"
                else -> "none"
            }
            rows += "Device $id" to "${d.name} | ${kinds.joinToString("+")} | kb=$kbType | external=${d.isExternal} | vendor=${d.vendorId} product=${d.productId}"
        }
        return ReportSection("Input devices", rows)
    }

    private fun windowing(context: Context): ReportSection {
        val cr = context.contentResolver
        val pm = context.packageManager
        val home = pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
        return ReportSection(
            "Windowing and navigation",
            listOf(
                "enable_freeform_support" to (Settings.Global.getString(cr, "enable_freeform_support") ?: "unset"),
                "force_resizable_activities" to (Settings.Global.getString(cr, "force_resizable_activities") ?: "unset"),
                "Freeform feature flag" to pm.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT).toString(),
                "Picture-in-picture feature" to pm.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE).toString(),
                "navigation_mode (secure)" to (Settings.Secure.getString(cr, "navigation_mode") ?: "unset"),
                "Huawei navigationbar_is_min" to (Settings.Global.getString(cr, "navigationbar_is_min") ?: "unset"),
                "Huawei secure_gesture_navigation" to (Settings.Secure.getString(cr, "secure_gesture_navigation") ?: "unset"),
                "Current home app" to (home?.activityInfo?.packageName ?: "?"),
                "Shizuku installed" to isInstalled(pm, "moe.shizuku.privileged.api").toString(),
                "Wireless debugging setting" to (Settings.Global.getString(cr, "adb_wifi_enabled") ?: "unset"),
            ),
        )
    }

    private fun permissions(context: Context): ReportSection {
        val pkg = context.packageName
        val appOps = context.getSystemService(AppOpsManager::class.java)
        val usage = appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), pkg) == AppOpsManager.MODE_ALLOWED
        val power = context.getSystemService(PowerManager::class.java)
        val imm = context.getSystemService(InputMethodManager::class.java)
        val keyboardEnabled = imm.enabledInputMethodList.any { it.packageName == pkg }
        return ReportSection(
            "Bob OS permissions",
            listOf(
                "Usage access" to usage.toString(),
                "Notification access" to NotificationManagerCompat.getEnabledListenerPackages(context).contains(pkg).toString(),
                "Draw over apps" to Settings.canDrawOverlays(context).toString(),
                "Modify system settings" to Settings.System.canWrite(context).toString(),
                "WRITE_SECURE_SETTINGS (ADB grant)" to (context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED).toString(),
                "Battery optimization ignored" to power.isIgnoringBatteryOptimizations(pkg).toString(),
                "Bob Keyboard enabled" to keyboardEnabled.toString(),
            ),
        )
    }

    fun isInstalled(pm: PackageManager, pkg: String): Boolean = try {
        pm.getPackageInfo(pkg, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun prop(name: String): String = try {
        val p = Runtime.getRuntime().exec(arrayOf("getprop", name))
        p.inputStream.bufferedReader().readText().trim().ifEmpty { "unset" }
    } catch (e: Exception) {
        "error: ${e.javaClass.simpleName}"
    }
}
