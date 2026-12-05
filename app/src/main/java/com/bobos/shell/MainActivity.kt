package com.bobos.shell

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bobos.shell.ui.Bob
import com.bobos.shell.ui.BobCard
import com.bobos.shell.ui.matchSystemBars
import com.bobos.shell.core.AppEntry
import com.bobos.shell.lab.DeviceReport
import com.bobos.shell.lab.InputProbeView
import com.bobos.shell.core.WindowLauncher
import com.bobos.shell.shell.BobShellService
import com.bobos.shell.shell.DockPins
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        matchSystemBars()
        com.bobos.shell.power.BobPower.watch(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.getBooleanExtra("bob_selftest", false) == true) {
            // Offline check used by the build pipeline; it sends nothing.
            Thread { com.bobos.shell.assistant.AssistantSelfTest.run() }.start()
        }
        // First launch: the setup assistant walks through everything Bob OS needs.
        if (!com.bobos.shell.settings.SetupPrefs.done(this) && intent?.getBooleanExtra("skip_setup", false) != true) {
            startActivity(android.content.Intent(this, com.bobos.shell.settings.SetupActivity::class.java))
        }
        enableEdgeToEdge()
        matchSystemBars()
        setContent {
            com.bobos.shell.ui.BobTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    BobOsHub()
                }
            }
        }
    }
}

/** Shared input log so the report can include it. */
object InputLog {
    val lines = mutableStateListOf<String>()
    fun add(line: String) {
        lines.add(0, line)
        if (lines.size > 300) lines.removeAt(lines.size - 1)
    }
}


@Composable
private fun BobOsHub() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("bob_settings", Context.MODE_PRIVATE) }
    var developer by remember { mutableStateOf(prefs.getBoolean("developer", false)) }
    val activity = context as? android.app.Activity
    com.bobos.shell.settings.SettingsShell(
        initialPage = activity?.intent?.getStringExtra("page"),
        groups = com.bobos.shell.settings.bobOsPages(
            developer = developer,
            onDeveloper = {
                developer = it
                prefs.edit().putBoolean("developer", it).apply()
            },
            deviceLab = { DeviceLab() },
            windowLab = { WindowLab() },
            inputLab = { InputLab() },
        ),
    )
}

@Composable
private fun Header(@Suppress("UNUSED_PARAMETER") title: String, subtitle: String) {
    // The Settings shell shows the page title; pages only add their one-line description.
    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = Bob.Space.lg))
}

private fun copy(context: Context, label: String, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied to the clipboard.", Toast.LENGTH_LONG).show()
}

// ------------------------------------------------------------------ Device Lab

@Composable
private fun DeviceLab() {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val sections = remember(refresh) { DeviceReport.collect(context) }
    Column {
        Header("Device Lab", "Everything Bob OS needs to know about this tablet. Copy the report to share it.")
        Row(horizontalArrangement = Arrangement.spacedBy(Bob.Space.md)) {
            Button(onClick = { copy(context, "Bob OS report", DeviceReport.asText(DeviceReport.collect(context), InputLog.lines.take(80))) }) {
                Text("Copy full report")
            }
            OutlinedButton(onClick = { refresh++ }) { Text("Refresh") }
        }
        Spacer(Modifier.height(Bob.Space.lg))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(Bob.Space.md)) {
            items(sections) { s ->
                BobCard(Modifier.fillMaxWidth()) {
                    Text(s.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(Bob.Space.sm))
                    s.rows.forEach { (k, v) ->
                        Row(Modifier.padding(vertical = Bob.Space.xxs)) {
                            Text(k, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(280.dp))
                            Text(v, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Window Lab

@Composable
private fun WindowLab() {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Pick an app, then try each launch mode.") }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { WindowLauncher.launchableApps(context) } }

    Column {
        Header("Window Lab", "Tests whether real windows (PC mode) and side-by-side launching work on this firmware.")
        var dockOn by remember { mutableStateOf(DockPins.isDockEnabled(context)) }
        var pinTick by remember { mutableIntStateOf(0) }
        Row(horizontalArrangement = Arrangement.spacedBy(Bob.Space.md)) {
            Button(onClick = {
                dockOn = !dockOn
                DockPins.setDockEnabled(context, dockOn)
                val shell = BobShellService.instance
                status = if (shell == null) {
                    "Turn on 'Bob OS Shell' in Accessibility first (Pen & Keys has a button)."
                } else {
                    shell.syncDock()
                    if (dockOn) "Dock is on. Pin apps below, then launch windows from the dock, not from this page." else "Dock hidden."
                }
            }) { Text(if (dockOn) "Hide test dock" else "Show test dock") }
            var hideMode by remember { mutableStateOf(DockPins.hideMode(context)) }
            var inWindow by remember { mutableStateOf(DockPins.opensInWindow(context)) }
            com.bobos.shell.shell.DockHideMode.entries.forEach { m ->
                FilterChip(selected = hideMode == m, onClick = {
                    hideMode = m
                    DockPins.setHideMode(context, m)
                    BobShellService.instance?.syncDock()
                }, label = { Text(m.label) })
            }
            FilterChip(selected = inWindow, onClick = {
                inWindow = !inWindow
                DockPins.setOpensInWindow(context, inWindow)
            }, label = { Text(if (inWindow) "Dock opens windows" else "Dock opens full screen") })
            OutlinedButton(onClick = {
                status = WindowLauncher.enableFreeformSettings(context).fold(
                    { "Freeform settings written. Reboot the tablet, then try 'Window'." },
                    { "Not allowed yet. On a PC run: adb shell pm grant com.bobos.shell android.permission.WRITE_SECURE_SETTINGS" },
                )
            }) { Text("Enable freeform settings") }
        }
        Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = Bob.Space.md))
        OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Search apps") }, singleLine = true)
        Spacer(Modifier.height(Bob.Space.sm))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(Bob.Space.sm)) {
            items(apps.filter { it.label.contains(query, ignoreCase = true) }) { app ->
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, Bob.Shape.md).padding(Bob.Space.md),
                    horizontalArrangement = Arrangement.spacedBy(Bob.Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(app.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(app.packageName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val pinned = remember(pinTick) { DockPins.isPinned(context, app) }
                    OutlinedButton(onClick = {
                        DockPins.toggle(context, app)
                        pinTick++
                        BobShellService.instance?.syncDock()
                    }) { Text(if (pinned) "Unpin" else "Pin to dock") }
                    OutlinedButton(onClick = {
                        status = WindowLauncher.launchNormal(context, app).fold({ "Opened ${app.label} normally" }, { "Failed: ${it.message}" })
                    }) { Text("Normal") }
                    OutlinedButton(onClick = {
                        status = WindowLauncher.launchAdjacent(context, app).fold(
                            { "Asked for ${app.label} side by side. Did it split the screen?" }, { "Failed: ${it.message}" },
                        )
                    }) { Text("Side by side") }
                    Button(onClick = {
                        val m = context.resources.displayMetrics
                        val w = m.widthPixels
                        val h = m.heightPixels
                        val bounds = Rect(w / 6, h / 8, w * 5 / 6, h * 7 / 8)
                        status = WindowLauncher.launchFreeform(context, app, bounds).fold(
                            { "$it. Did ${app.label} open as a resizable window?" }, { "Failed: ${it.message}" },
                        )
                    }) { Text("Window") }
                }
            }
        }
    }
}

// ------------------------------------------------------------------- Input Lab

@Composable
private fun InputLab() {
    val context = LocalContext.current
    Column {
        Header("Input Lab", "Finds the key codes of the Smart Magnetic Keyboard and what the M-Pencil reports.")
        Row(horizontalArrangement = Arrangement.spacedBy(Bob.Space.md)) {
            Button(onClick = { copy(context, "Bob OS input log", InputLog.lines.reversed().joinToString("\n")) }) { Text("Copy log") }
            OutlinedButton(onClick = { InputLog.lines.clear() }) { Text("Clear") }
        }
        Spacer(Modifier.height(Bob.Space.md))
        AndroidView(
            factory = { ctx -> InputProbeView(ctx) { InputLog.add(it) } },
            modifier = Modifier.fillMaxWidth().height(260.dp),
        )
        Spacer(Modifier.height(Bob.Space.md))
        LazyColumn(Modifier.fillMaxHeight()) {
            items(InputLog.lines) { line ->
                Text(line, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(vertical = Bob.Space.xxs))
            }
        }
    }
}
