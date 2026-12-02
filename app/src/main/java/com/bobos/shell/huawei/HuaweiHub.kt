package com.bobos.shell.huawei

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings

/**
 * Bob OS's bridge to Huawei's system packages.
 *
 * Third-party apps can't call Huawei's private services, but they can open any
 * screen a Huawei package exports. [shortcuts] are the screens Bob OS needs,
 * each with fallbacks because component names change between EMUI and
 * HarmonyOS versions. [scan] lists every Huawei package and exported screen on
 * the device, so new ones can be found and wired in.
 */
object HuaweiHub {

    data class Shortcut(val title: String, val why: String, val intents: List<Intent>)

    data class PackageEntry(
        val packageName: String,
        val label: String,
        val versionName: String,
        val isSystem: Boolean,
        val exportedActivities: List<String>,
    )

    private fun component(pkg: String, cls: String) =
        Intent().setComponent(ComponentName(pkg, cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun action(action: String, data: Uri? = null) =
        Intent(action).apply { if (data != null) setData(data) }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun shortcuts(context: Context): List<Shortcut> {
        val pkgUri = Uri.parse("package:${context.packageName}")
        return listOf(
            Shortcut(
                "App launch (keep Bob OS alive)",
                "Set Bob OS to Manage manually with all three toggles on, so Huawei's battery manager doesn't kill the shell.",
                listOf(
                    component("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                    component("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
                    component("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
                    action(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                ),
            ),
            Shortcut(
                "Ignore battery optimization",
                "Second layer of protection against background killing.",
                listOf(action(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri)),
            ),
            Shortcut(
                "Default apps (launcher)",
                "Where Bob OS is set as the home app.",
                listOf(action(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS), action(Settings.ACTION_HOME_SETTINGS)),
            ),
            Shortcut(
                "Keyboards",
                "Turn on Bob Keyboard here.",
                listOf(action(Settings.ACTION_INPUT_METHOD_SETTINGS)),
            ),
            Shortcut(
                "Physical keyboard settings",
                "Keep the physical layout on English (US); Bob Keyboard handles languages.",
                listOf(action("android.settings.HARD_KEYBOARD_SETTINGS"), action(Settings.ACTION_INPUT_METHOD_SETTINGS)),
            ),
            Shortcut(
                "Accessibility",
                "Bob OS shell overlays and global shortcuts run as an accessibility service.",
                listOf(action(Settings.ACTION_ACCESSIBILITY_SETTINGS)),
            ),
            Shortcut(
                "Usage access",
                "Feeds the app switcher's recent-apps list.",
                listOf(action(Settings.ACTION_USAGE_ACCESS_SETTINGS)),
            ),
            Shortcut(
                "Notification access",
                "Feeds the Bob OS notification center and badges.",
                listOf(action(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)),
            ),
            Shortcut(
                "Draw over other apps",
                "Needed for the taskbar and status bar overlays.",
                listOf(action(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri)),
            ),
            Shortcut(
                "Modify system settings",
                "Lets the control center change brightness and rotation.",
                listOf(action(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkgUri)),
            ),
            Shortcut(
                "Developer options",
                "USB debugging, wireless debugging (for Shizuku) and freeform switches.",
                listOf(action(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)),
            ),
            Shortcut(
                "Huawei Themes",
                "Restyles Huawei's own lock screen, icons and system font.",
                listOf(
                    context.packageManager.getLaunchIntentForPackage("com.huawei.android.thememanager")
                        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ?: component("com.huawei.android.thememanager", "com.huawei.android.thememanager.HwThemeManagerActivity"),
                ),
            ),
            Shortcut(
                "Huawei launcher settings",
                "Huawei's own home screen and gesture settings. Never disable this package: it also runs Recents.",
                listOf(
                    component("com.huawei.android.launcher", "com.huawei.android.launcher.settings.LauncherSettingsActivity"),
                    action(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:com.huawei.android.launcher")),
                ),
            ),
            Shortcut(
                "System navigation",
                "Choose gestures or three-key navigation.",
                listOf(
                    component("com.android.settings", "com.android.settings.Settings\$NavigationSettingsActivity"),
                    action(Settings.ACTION_SETTINGS),
                ),
            ),
        )
    }

    /** Opens the first intent in the list that resolves and starts. */
    fun open(context: Context, shortcut: Shortcut): Result<String> {
        val errors = mutableListOf<String>()
        for (intent in shortcut.intents) {
            val ok = runCatching { context.startActivity(intent) }
            if (ok.isSuccess) return Result.success(intent.component?.className ?: intent.action ?: "opened")
            errors += "${intent.component?.className ?: intent.action}: ${ok.exceptionOrNull()?.javaClass?.simpleName}"
        }
        return Result.failure(IllegalStateException(errors.joinToString("\n")))
    }

    fun openActivity(context: Context, pkg: String, cls: String): Result<Unit> = runCatching {
        context.startActivity(component(pkg, cls))
    }

    private val huaweiHints = listOf("huawei", "hihonor", "hmos", "harmony", "hwid", "hicloud", "petal", "hisuite", "android.notepad")

    fun isHuawei(pkg: String) = huaweiHints.any { pkg.contains(it, ignoreCase = true) }

    /** Lists installed packages. Huawei ones first; pass all=true for every system package too. */
    fun scan(context: Context, all: Boolean): List<PackageEntry> {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val packages = pm.getInstalledPackages(PackageManager.GET_ACTIVITIES)
        return packages.mapNotNull { p ->
            val app = p.applicationInfo ?: return@mapNotNull null
            val system = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (!isHuawei(p.packageName) && !(all && system)) return@mapNotNull null
            PackageEntry(
                packageName = p.packageName,
                label = app.loadLabel(pm).toString(),
                versionName = p.versionName ?: "",
                isSystem = system,
                exportedActivities = p.activities.orEmpty().filter { it.exported && it.permission == null }.map { it.name }.sorted(),
            )
        }.sortedWith(compareByDescending<PackageEntry> { isHuawei(it.packageName) }.thenBy { it.label.lowercase() })
    }
}
