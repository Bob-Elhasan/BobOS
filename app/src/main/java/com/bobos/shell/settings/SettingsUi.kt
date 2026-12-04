package com.bobos.shell.settings

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.material3.MaterialTheme
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.ViewQuilt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.bobos.shell.home.CustomizeOptions
import com.bobos.shell.home.HomeActivity
import com.bobos.shell.shell.BobShellService
import com.bobos.shell.shell.Privileged
import com.bobos.shell.ui.BobGlass

private val Bg: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surface
private val Cell: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainer
private val Label: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurface
private val Secondary: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val OnAccent: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimary

private val Accent: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
private val Positive = Color(0xFF34C77B)

/** One row in the sidebar. */
class Page(val title: String, val icon: ImageVector, val tint: Color, val scrolls: Boolean = true, val content: @Composable () -> Unit)

class PageGroup(val pages: List<Page>)

/**
 * Bob OS Settings, iPadOS style: grouped sidebar with colored icon tiles on
 * the left, the selected page on the right.
 */
@Composable
fun SettingsShell(groups: List<PageGroup>) {
    val all = groups.flatMap { it.pages }
    var selected by remember { mutableStateOf(all.first()) }
    Row(Modifier.fillMaxSize().background(Bg)) {
        Column(
            Modifier.width(380.dp).fillMaxHeight().background(Color(0xFF0A0C10)).statusBarsPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
        ) {
            Header()
            Spacer(Modifier.height(22.dp))
            groups.forEach { g ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(BobGlass.Radius.MD.dp)).background(Cell)) {
                    g.pages.forEachIndexed { i, p ->
                        SidebarRow(p, p == selected) { selected = p }
                        if (i < g.pages.lastIndex) Box(Modifier.padding(start = 60.dp).fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
        val page = selected
        Column(
            Modifier.weight(1f).fillMaxHeight().statusBarsPadding()
                .then(if (page.scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = 48.dp, vertical = 32.dp),
        ) {
            Text(page.title, color = Label, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em)
            Spacer(Modifier.height(24.dp))
            Column(Modifier.fillMaxWidth().then(if (page.scrolls) Modifier else Modifier.weight(1f))) { page.content() }
        }
    }
}

@Composable
private fun Header() {
    val context = LocalContext.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "" }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(BobGlass.Radius.MD.dp)).background(Cell).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val icon = remember { runCatching { context.packageManager.getApplicationIcon(context.packageName).toBitmap(160, 160) }.getOrNull() }
        icon?.let { Image(it.asImageBitmap(), null, Modifier.size(60.dp).clip(RoundedCornerShape(14.dp))) }
        Spacer(Modifier.width(14.dp))
        Column {
            Text("Bob OS", color = Label, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Text("Version $version · MatePad 11.5 S", color = Secondary, fontSize = 14.sp)
        }
    }
}

@Composable
private fun SidebarRow(p: Page, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(if (selected) Accent else Color.Transparent).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(if (selected) Color.White.copy(alpha = 0.22f) else p.tint), contentAlignment = Alignment.Center) {
            Icon(p.icon, null, tint = OnAccent, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(14.dp))
        Text(p.title, color = Label, fontSize = 17.sp, modifier = Modifier.weight(1f))
        if (!selected) Icon(Icons.Filled.ChevronRight, null, tint = Color(0x4DFFFFFF), modifier = Modifier.size(20.dp))
    }
}

// ------------------------------------------------------------- shared pieces

@Composable
fun SettingsGroup(title: String? = null, footer: String? = null, content: @Composable () -> Unit) {
    if (title != null) {
        Text(title.uppercase(), color = Secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.04.em, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(BobGlass.Radius.MD.dp)).background(Cell)) { content() }
    if (footer != null) Text(footer, color = Secondary, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp))
    Spacer(Modifier.height(28.dp))
}

/** A permission or feature with live status and a button that fixes it. */
@Composable
fun StatusRow(title: String, why: String, on: Boolean, action: String = "Turn on", actionable: Boolean = true, onFix: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(if (on) Positive else Color(0xFFFFB454)))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Label, fontSize = 17.sp)
            Text(why, color = Secondary, fontSize = 14.sp)
        }
        if (on) {
            Text("On", color = Secondary, fontSize = 15.sp)
        } else if (!actionable) {
            Text(action, color = Secondary, fontSize = 15.sp)
        } else {
            Text(
                action, color = OnAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(BobGlass.Radius.SM.dp)).background(Accent).clickable(onClick = onFix)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

/** Re-reads state whenever the user comes back from a system settings screen. */
@Composable
fun rememberResumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return tick
}

private fun open(context: Context, action: String, withPackage: Boolean = false) {
    val i = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (withPackage) i.data = Uri.parse("package:${context.packageName}")
    runCatching { context.startActivity(i) }
}

// ---------------------------------------------------------------- pages

@Composable
fun PermissionsPage() {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    val pkg = context.packageName
    val pm = context.packageManager
    val home = remember(tick) {
        pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == pkg
    }
    val listener = remember(tick) { NotificationManagerCompat.getEnabledListenerPackages(context).contains(pkg) }
    val overlay = remember(tick) { Settings.canDrawOverlays(context) }
    val write = remember(tick) { Settings.System.canWrite(context) }
    val usage = remember(tick) {
        context.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), pkg) == AppOpsManager.MODE_ALLOWED
    }
    val battery = remember(tick) { context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(pkg) }
    val imm = context.getSystemService(InputMethodManager::class.java)
    val kbEnabled = remember(tick) { imm.enabledInputMethodList.any { it.packageName == pkg } }
    val kbSelected = remember(tick) { Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith(pkg) == true }

    SettingsGroup("Essential", footer = "Bob OS only reads what it needs to show its own screens. Nothing leaves the tablet.") {
        StatusRow("Bob OS Shell", "Dock, gestures, panels, pen and key shortcuts", BobShellService.running) { open(context, Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        StatusRow("Home app", "Bob OS Home as your home screen", home) { open(context, Settings.ACTION_HOME_SETTINGS) }
        StatusRow("Notification access", "Notification Center, badges, media controls", listener) { open(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
        StatusRow("Battery", "Keeps the shell running in the background", battery) {
            open(context, Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, withPackage = true)
        }
    }
    SettingsGroup("Features") {
        StatusRow("Draw over other apps", "Overlays on screens Huawei protects", overlay) { open(context, Settings.ACTION_MANAGE_OVERLAY_PERMISSION, withPackage = true) }
        StatusRow("Modify system settings", "Brightness and rotation lock in Control Center", write) { open(context, Settings.ACTION_MANAGE_WRITE_SETTINGS, withPackage = true) }
        StatusRow("Usage access", "Recent apps in the dock and switcher", usage) { open(context, Settings.ACTION_USAGE_ACCESS_SETTINGS) }
        StatusRow("Bob Keyboard", if (kbEnabled) "Turned on; select it as your keyboard" else "Turn it on in the keyboard list", kbEnabled && kbSelected, if (kbEnabled) "Select" else "Turn on") {
            if (kbEnabled) imm.showInputMethodPicker() else open(context, Settings.ACTION_INPUT_METHOD_SETTINGS)
        }
    }
}

@Composable
fun WindowsPage() {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    val state = remember(tick) { Privileged.state(context.packageManager) }
    SettingsGroup(
        "Shizuku",
        footer = "Shizuku runs Bob OS's window commands as the debugging user, without root. After each restart, start it again from the Shizuku app (wireless debugging) or with your ADB app.",
    ) {
        StatusRow(
            "Power features", state.label, state == Privileged.State.READY,
            action = when (state) {
                Privileged.State.NOT_INSTALLED -> "Get Shizuku"
                Privileged.State.NOT_RUNNING -> "Open Shizuku"
                else -> "Allow"
            },
        ) {
            when (state) {
                Privileged.State.NOT_INSTALLED -> context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/RikkaApps/Shizuku/releases/latest")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                Privileged.State.NOT_RUNNING -> context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                    ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                else -> Privileged.requestPermission()
            }
        }
    }
    SettingsGroup("What it unlocks") {
        listOf(
            "Snap to halves" to "Drag a window past the left or right edge",
            "Snap layouts" to "Drag a window to the top, or use the pen or a key",
            "Keep windows on screen" to "Windows pulled off the edge come back",
            "Real app switcher" to "Shows open windows and closes them for real",
        ).forEach { (t, d) -> StatusRow(t, d, state == Privileged.State.READY, action = "Needs Shizuku", actionable = false) {} }
    }
}

@Composable
fun SafetyPage() {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    val paused = remember(tick) { BobShellService.paused }
    SettingsGroup(footer = "Pause hides every Bob OS overlay and turns off its gestures and shortcuts at once. It stays paused after a restart. The same switch is in Bob OS's notification.") {
        StatusRow("Bob OS shell", if (paused) "Paused" else "Running", !paused, action = "Resume") {
            BobShellService.instance?.setPaused(false)
        }
        if (!paused) {
            Row(Modifier.fillMaxWidth().clickable { BobShellService.instance?.setPaused(true) }.padding(16.dp)) {
                Text("Pause Bob OS", color = Color(0xFFFF6B6B), fontSize = 17.sp)
            }
        }
    }
    SettingsGroup {
        Row(Modifier.fillMaxWidth().clickable {
            context.startActivity(Intent(context, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.padding(16.dp)) { Text("Open Bob OS Home", color = Accent, fontSize = 17.sp) }
    }
}

@Composable
fun HomeDockPage() {
    // Same options as holding on the home screen.
    CustomizeOptions()
}

/** Builds the sidebar from Bob OS's pages; lab screens are passed in by MainActivity. */
fun bobOsPages(
    keyboard: @Composable () -> Unit,
    penKeys: @Composable () -> Unit,
    huawei: @Composable () -> Unit,
    deviceLab: @Composable () -> Unit,
    windowLab: @Composable () -> Unit,
    inputLab: @Composable () -> Unit,
    designLab: @Composable () -> Unit,
): List<PageGroup> = listOf(
    PageGroup(
        listOf(
            Page("Permissions", Icons.Filled.Lock, Color(0xFF34C77B)) { PermissionsPage() },
            Page("Home & Dock", Icons.Filled.Dashboard, Color(0xFF3D8BFF)) { HomeDockPage() },
            Page("Windows", Icons.Filled.ViewQuilt, Color(0xFF7A5CFF)) { WindowsPage() },
        ),
    ),
    PageGroup(
        listOf(
            Page("Keyboard", Icons.Filled.Keyboard, Color(0xFF6B7280)) { keyboard() },
            Page("Pen & Keys", Icons.Filled.Gesture, Color(0xFFFF8A3D), scrolls = false) { penKeys() },
            Page("Huawei", Icons.Filled.Hub, Color(0xFFE5484D), scrolls = false) { huawei() },
            Page("Pause & Safety", Icons.Filled.PauseCircle, Color(0xFF8E8E93)) { SafetyPage() },
        ),
    ),
    PageGroup(
        listOf(
            Page("Device Lab", Icons.Filled.DeveloperBoard, Color(0xFF3A3B3F), scrolls = false) { deviceLab() },
            Page("Window Lab", Icons.Filled.Apps, Color(0xFF3A3B3F), scrolls = false) { windowLab() },
            Page("Input Lab", Icons.Filled.TouchApp, Color(0xFF3A3B3F), scrolls = false) { inputLab() },
            Page("Design Lab", Icons.Filled.Brush, Color(0xFF3A3B3F), scrolls = false) { designLab() },
        ),
    ),
)
