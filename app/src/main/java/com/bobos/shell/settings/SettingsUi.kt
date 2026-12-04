package com.bobos.shell.settings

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.ViewQuilt
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.bobos.shell.home.CustomizeOptions
import com.bobos.shell.home.HomeActivity
import com.bobos.shell.home.HomePrefs
import com.bobos.shell.shell.BobShellService
import com.bobos.shell.shell.DockPins
import com.bobos.shell.shell.Privileged

/** One page in Settings. [keywords] make it findable from search. */
class Page(
    val title: String,
    val icon: ImageVector,
    val keywords: String = "",
    val scrolls: Boolean = true,
    val content: @Composable () -> Unit,
)

class PageGroup(val title: String?, val pages: List<Page>)

/**
 * Bob OS Settings: Material 3 list-detail layout for tablets. Pages on the
 * left with search, the selected page on the right.
 */
@Composable
fun SettingsShell(groups: List<PageGroup>, initialPage: String? = null) {
    val all = groups.flatMap { it.pages }
    var selectedTitle by remember { mutableStateOf(initialPage?.takeIf { t -> all.any { it.title == t } } ?: all.first().title) }
    var query by remember { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val page = all.firstOrNull { it.title == selectedTitle } ?: all.first()

    Row(Modifier.fillMaxSize().background(colors.surface)) {
        Column(
            Modifier.width(400.dp).fillMaxHeight().background(colors.surfaceContainerLow).statusBarsPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
        ) {
            Header()
            Spacer(Modifier.height(16.dp))
            TextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search settings") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = colors.surfaceContainerHigh,
                    unfocusedContainerColor = colors.surfaceContainerHigh,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            val q = query.trim().lowercase()
            var any = false
            groups.forEach { g ->
                val pages = if (q.isEmpty()) g.pages else g.pages.filter { (it.title + " " + it.keywords).lowercase().contains(q) }
                if (pages.isEmpty()) return@forEach
                any = true
                if (g.title != null && q.isEmpty()) {
                    Text(g.title, style = MaterialTheme.typography.titleSmall, color = colors.primary, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp))
                }
                pages.forEach { p -> NavRow(p, p.title == page.title) { selectedTitle = p.title } }
            }
            if (!any) Text("No settings match “$query”.", color = colors.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        }
        Column(
            Modifier.weight(1f).fillMaxHeight().statusBarsPadding()
                .then(if (page.scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = 48.dp, vertical = 28.dp),
        ) {
            Text(page.title, style = MaterialTheme.typography.displaySmall, color = colors.onSurface)
            Spacer(Modifier.height(24.dp))
            Column(Modifier.fillMaxWidth().then(if (page.scrolls) Modifier else Modifier.weight(1f))) { page.content() }
        }
    }
}

@Composable
private fun Header() {
    val context = LocalContext.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "" }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val icon = remember { runCatching { context.packageManager.getApplicationIcon(context.packageName).toBitmap(160, 160) }.getOrNull() }
        icon?.let { Image(it.asImageBitmap(), null, Modifier.size(56.dp).clip(CircleShape)) }
        Spacer(Modifier.width(16.dp))
        Column {
            Text("Bob OS", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
            Text("Version $version", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Material navigation item: full-pill highlight when selected. */
@Composable
private fun NavRow(p: Page, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(28.dp))
            .background(if (selected) c.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(p.icon, null, tint = if (selected) c.onSecondaryContainer else c.onSurfaceVariant, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(
            p.title, style = MaterialTheme.typography.labelLarge,
            color = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

// ------------------------------------------------------------- shared pieces

/** A Material card holding a group of list items. */
@Composable
fun SettingsGroup(title: String? = null, footer: String? = null, content: @Composable () -> Unit) {
    if (title != null) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
    }
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) { Column(Modifier.padding(vertical = 6.dp)) { content() } }
    if (footer != null) {
        Text(footer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 8.dp, end = 16.dp))
    }
    Spacer(Modifier.height(28.dp))
}

/** A permission or feature with live status and one button that fixes it. */
@Composable
fun StatusRow(title: String, why: String, on: Boolean, action: String = "Turn on", actionable: Boolean = true, onFix: () -> Unit) {
    val c = MaterialTheme.colorScheme
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(why) },
        leadingContent = {
            Icon(if (on) Icons.Filled.CheckCircle else Icons.Filled.Warning, null, tint = if (on) c.primary else c.tertiary)
        },
        trailingContent = {
            when {
                on -> Text("On", color = c.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                !actionable -> Text(action, color = c.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                else -> Button(onClick = onFix) { Text(action) }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/** A setting with a switch. The whole row toggles. */
@Composable
fun SwitchRow(title: String, why: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = why?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable { onChange(!checked) },
    )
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

fun openSystem(context: Context, action: String, withPackage: Boolean = false) {
    val i = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (withPackage) i.data = Uri.parse("package:${context.packageName}")
    runCatching { context.startActivity(i) }
}

// -------------------------------------------------------------- status checks

/** Everything Bob OS needs, checked live. Shared by Settings and the setup assistant. */
object Readiness {
    fun shell() = BobShellService.running

    fun home(c: Context) = c.packageManager.resolveActivity(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY,
    )?.activityInfo?.packageName == c.packageName

    fun notifications(c: Context) = NotificationManagerCompat.getEnabledListenerPackages(c).contains(c.packageName)
    fun overlay(c: Context) = Settings.canDrawOverlays(c)
    fun writeSettings(c: Context) = Settings.System.canWrite(c)
    fun usage(c: Context) = c.getSystemService(AppOpsManager::class.java)
        .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED

    fun battery(c: Context) = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
    fun keyboardEnabled(c: Context) = c.getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == c.packageName }
    fun keyboardSelected(c: Context) = Settings.Secure.getString(c.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith(c.packageName) == true
}

// ---------------------------------------------------------------- pages

@Composable
fun PermissionsPage() {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    val r = remember(tick) {
        listOf(
            Readiness.shell(), Readiness.home(context), Readiness.notifications(context), Readiness.battery(context),
            Readiness.overlay(context), Readiness.writeSettings(context), Readiness.usage(context),
            Readiness.keyboardEnabled(context), Readiness.keyboardSelected(context),
        )
    }
    val missing = r.count { !it }
    if (missing > 0) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("$missing ${if (missing == 1) "item needs" else "items need"} your OK", style = MaterialTheme.typography.titleMedium)
                    Text("The setup assistant walks you through them one at a time.", style = MaterialTheme.typography.bodyMedium)
                }
                Button(onClick = { context.startActivity(Intent(context, SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
                    Text("Start setup")
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }
    SettingsGroup("Essential", footer = "Bob OS only reads what it needs to show its own screens. Nothing leaves the tablet.") {
        StatusRow("Bob OS Shell", "Dock, gestures, panels, pen and key shortcuts", r[0]) { openSystem(context, Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        StatusRow("Home app", "Bob OS Home as your home screen", r[1]) { openSystem(context, Settings.ACTION_HOME_SETTINGS) }
        StatusRow("Notification access", "Notification Center, badges, media controls", r[2]) { openSystem(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
        StatusRow("Battery", "Keeps the shell running in the background", r[3]) {
            openSystem(context, Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, withPackage = true)
        }
    }
    SettingsGroup("Features") {
        StatusRow("Draw over other apps", "Overlays on screens Huawei protects", r[4]) { openSystem(context, Settings.ACTION_MANAGE_OVERLAY_PERMISSION, withPackage = true) }
        StatusRow("Modify system settings", "Brightness and rotation lock in Control Center", r[5]) { openSystem(context, Settings.ACTION_MANAGE_WRITE_SETTINGS, withPackage = true) }
        StatusRow("Usage access", "Recent apps in the dock and switcher", r[6]) { openSystem(context, Settings.ACTION_USAGE_ACCESS_SETTINGS) }
        StatusRow(
            "Bob Keyboard", if (r[7]) "Select it as your keyboard" else "Turn it on in the keyboard list",
            r[7] && r[8], if (r[7]) "Select" else "Turn on",
        ) {
            if (r[7]) context.getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            else openSystem(context, Settings.ACTION_INPUT_METHOD_SETTINGS)
        }
    }
}

@Composable
fun WindowsPage() {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    var check by remember { mutableIntStateOf(0) }
    var ready by remember { mutableStateOf(Privileged.ready) }
    var backend by remember { mutableStateOf(Privileged.backend()) }
    // Re-check Bob Power off the main thread whenever the page shows or "Check again" is tapped.
    androidx.compose.runtime.LaunchedEffect(tick, check) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.bobos.shell.power.BobPower.refreshBlocking() }
        ready = Privileged.ready
        backend = Privileged.backend()
    }
    val c = MaterialTheme.colorScheme

    SettingsGroup("Power features") {
        StatusRow(
            "Bob Power",
            if (ready) "On, through ${backend ?: "Bob Power"}"
            else "Off since the tablet last restarted" + (com.bobos.shell.power.BobPower.lastError?.let { "\nDetails: $it" } ?: ""),
            ready, action = "Check again",
        ) { check++ }
    }

    if (!ready) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = c.secondaryContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(24.dp)) {
                Text("Start Bob Power", style = MaterialTheme.typography.titleLarge, color = c.onSecondaryContainer)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Needed once after every restart. Connect your phone's ADB app (or a computer) to the tablet, paste this command, then come back and tap Check again.",
                    style = MaterialTheme.typography.bodyMedium, color = c.onSecondaryContainer,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    com.bobos.shell.power.BobPower.START_COMMAND,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurface,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerLowest).padding(16.dp),
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Bob Power", com.bobos.shell.power.BobPower.START_COMMAND))
                        android.widget.Toast.makeText(context, "Copied. Paste it into your ADB app.", android.widget.Toast.LENGTH_SHORT).show()
                    }) { Text("Copy command") }
                    OutlinedButton(onClick = {
                        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Bob Power", com.bobos.shell.power.BobPower.PC_COMMAND))
                        android.widget.Toast.makeText(context, "Copied the computer version (adb shell).", android.widget.Toast.LENGTH_SHORT).show()
                    }) { Text("Copy for a computer") }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }

    SettingsGroup("What it unlocks") {
        listOf(
            "Snap to halves" to "Drag a window past the left or right edge",
            "Snap layouts" to "Drag a window to the top, or use the pen or a key",
            "Keep windows on screen" to "Windows pulled under the status bar or off an edge come back",
            "Real app switcher" to "Shows open windows and closes them for real",
            "Hide the status bar" to "Clock and icons move to Bob OS's bottom bar",
        ).forEach { (t, d) -> StatusRow(t, d, ready, action = "Needs Bob Power", actionable = false) {} }
    }

    val shizuku = remember(tick) { runCatching { context.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0); true }.getOrDefault(false) }
    SettingsGroup("Alternative", footer = "Bob OS also works with Shizuku if you already use it. Bob Power is preferred: it only answers Bob OS.") {
        ListItem(
            headlineContent = { Text("Shizuku") },
            supportingContent = { Text(if (shizuku) "Installed. Open it, start it, and allow Bob OS." else "Not installed") },
            trailingContent = {
                if (shizuku) {
                    OutlinedButton(onClick = {
                        context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                            ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        Privileged.requestPermission()
                    }) { Text("Open") }
                }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }

    var replaceRecents by remember { mutableStateOf(com.bobos.shell.shell.ShellPrefs.replaceRecents(context)) }
    SettingsGroup(
        "Overview and desktops",
        footer = "Overview: recents button, swipe up and hold, Alt+Tab (hold Alt, press Tab to move, let go to open), Logo+Tab or Ctrl+Up. " +
            "Desktops: tap one in the bar at the top of the overview, + adds one, drag a window onto a desktop to move it. " +
            "Ctrl+Logo+Left/Right switches desktops anywhere; in the overview use Ctrl+Left/Right or 1 to 9.",
    ) {
        SwitchRow(
            "Recents button opens the overview",
            "When Huawei's recents screen opens, Bob OS shows its own overview instead.",
            replaceRecents,
        ) {
            replaceRecents = it
            com.bobos.shell.shell.ShellPrefs.setReplaceRecents(context, it)
        }
    }
}

@Composable
fun SafetyPage() {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    var paused by remember(tick) { mutableStateOf(BobShellService.paused) }
    SettingsGroup(footer = "Turning the shell off hides every Bob OS overlay and stops its gestures and shortcuts at once. It stays off after a restart. The same switch is in Bob OS's notification.") {
        SwitchRow("Bob OS shell", if (paused) "Off (paused)" else "On", !paused) { on ->
            BobShellService.instance?.setPaused(!on)
            paused = !on
        }
    }
    SettingsGroup {
        ListItem(
            headlineContent = { Text("Open Bob OS Home") },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { context.startActivity(Intent(context, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
        )
    }
}

@Composable
fun HomeDockPage() {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    // Recreated after a reset so every control shows the defaults.
    androidx.compose.runtime.key(version) { CustomizeOptions() }
    OutlinedButton(onClick = {
        HomePrefs.resetLook(context)
        DockPins.resetLook(context)
        BobShellService.instance?.syncDock()
        version++
    }) { Text("Reset Home & Dock to defaults") }
    Text(
        "Keeps your favorites, pinned apps, workspaces and widgets.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
fun AboutPage(developer: Boolean, onDeveloper: (Boolean) -> Unit) {
    val context = LocalContext.current
    SettingsGroup {
        ListItem(
            headlineContent = { Text("Run setup again") },
            supportingContent = { Text("Walk through permissions, keyboard and power features") },
            leadingContent = { Icon(Icons.Filled.AutoAwesome, null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { context.startActivity(Intent(context, SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SwitchRow("Developer options", "Shows the labs: device, window, input and design tests", developer, onDeveloper)
    }
    SettingsGroup(footer = "Bob OS is based on Taskbar by Braden Farmer (Apache 2.0).") {
        ListItem(
            headlineContent = { Text("Made for HUAWEI MatePad 11.5 S (SLG-W09)") },
            supportingContent = { Text("HarmonyOS 4.3 · Android 12") },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

/** Builds the page list; lab screens come from MainActivity. Labs only with developer options on. */
fun bobOsPages(
    developer: Boolean,
    onDeveloper: (Boolean) -> Unit,
    deviceLab: @Composable () -> Unit,
    windowLab: @Composable () -> Unit,
    inputLab: @Composable () -> Unit,
    designLab: @Composable () -> Unit,
): List<PageGroup> = buildList {
    add(
        PageGroup(
            null,
            listOf(
                Page("Permissions", Icons.Filled.Security, "access setup notification accessibility battery overlay usage home") { PermissionsPage() },
                Page("Home & Dock", Icons.Filled.Dashboard, "wallpaper clock icons favorites dock width hiding recent gestures panels reset") { HomeDockPage() },
                Page("Windows", Icons.Filled.ViewQuilt, "snap shizuku layouts multitasking switcher") { WindowsPage() },
                Page("Keyboard", Icons.Filled.Keyboard, "layout language arabic emoji autofill capital typing") { KeyboardPage() },
                Page("Assistant", Icons.Filled.AutoAwesome, "claude gemini ai chat assistant api key model screen") { AssistantPage() },
                Page("Pen & Keys", Icons.Filled.Gesture, "pencil stylus shortcut gesture double tap button magnetic") { PenKeysPage() },
            ),
        ),
    )
    add(
        PageGroup(
            "System",
            listOf(
                Page("Huawei", Icons.Filled.Hub, "huawei app launch themes battery default navigation magnetic keyboard") { HuaweiPage(developer) },
                Page("Pause & Safety", Icons.Filled.PauseCircle, "pause disable stop safety") { SafetyPage() },
                Page("About", Icons.Filled.Info, "version developer setup licence") { AboutPage(developer, onDeveloper) },
            ),
        ),
    )
    if (developer) {
        add(
            PageGroup(
                "Developer",
                listOf(
                    Page("Device Lab", Icons.Filled.DeveloperBoard, scrolls = false) { deviceLab() },
                    Page("Window Lab", Icons.Filled.Apps, scrolls = false) { windowLab() },
                    Page("Input Lab", Icons.Filled.TouchApp, scrolls = false) { inputLab() },
                    Page("Design Lab", Icons.Filled.Brush, scrolls = false) { designLab() },
                ),
            ),
        )
    }
}
