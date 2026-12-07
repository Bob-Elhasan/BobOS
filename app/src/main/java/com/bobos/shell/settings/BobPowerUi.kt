package com.bobos.shell.settings

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.bobos.shell.power.BobPower
import com.bobos.shell.power.SelfStart
import com.bobos.shell.shell.Privileged
import com.bobos.shell.ui.Bob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val HELPER_APP = "moe.shizuku.privileged.api"

/** The steps for the computer, the same as tools/bob-power/README.md. */
private val COMPUTER_STEPS = listOf(
    "On the tablet open Settings, then About tablet. Tap Build number 7 times.",
    "Go to Settings, then System & updates, then Developer options. Turn on USB debugging and Allow ADB debugging in charge only mode.",
    "Plug the tablet into your computer with the USB-C cable.",
    "On the computer, open github.com/Bob-Elhasan/BobOS/releases/latest, download Bob-Power-for-your-computer.zip and unzip it. Double-click \"Start Bob Power (Windows)\", or \"start-bob-power-mac\" on a Mac.",
    "When the tablet asks \"Allow USB debugging?\", tick Always allow from this computer and tap Allow.",
    "When the computer says Done, tap Let it restart itself here, tick Always allow and tap Allow. You can unplug the cable.",
)

private fun copy(context: Context, text: String, toast: String) {
    val cm = context.getSystemService(android.content.ClipboardManager::class.java)
    cm.setPrimaryClip(android.content.ClipData.newPlainText("Bob Power", text))
    android.widget.Toast.makeText(context, toast, android.widget.Toast.LENGTH_SHORT).show()
}

/**
 * Bob Power on the Windows page: one plain status line, one button that starts it
 * (through the tablet's own ADB, see [SelfStart]), and the computer steps.
 */
@Composable
fun BobPowerSection() {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    val scope = rememberCoroutineScope()
    var check by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<SelfStart.Status?>(null) }
    var portOpen by remember { mutableStateOf(false) }
    var keyAllowed by remember { mutableStateOf(SelfStart.keyAllowed(context)) }
    var otherHelper by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var howTo by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }

    // Re-checked off the main thread while the page is open.
    LaunchedEffect(tick, check) {
        while (true) {
            val s = withContext(Dispatchers.IO) { SelfStart.statusBlocking(context) }
            portOpen = s == SelfStart.Status.CAN_RESTART || (s == SelfStart.Status.RUNNING && withContext(Dispatchers.IO) { SelfStart.portOpen() })
            otherHelper = s != SelfStart.Status.RUNNING && Privileged.ready
            keyAllowed = SelfStart.keyAllowed(context)
            status = s
            delay(4_000)
        }
    }

    val running = status == SelfStart.Status.RUNNING
    val waitHint = "If the tablet asks \"Allow USB debugging?\", tick Always allow and tap Allow."

    fun run(block: (Context) -> SelfStart.Result) {
        if (working) return
        working = true
        message = "Starting. $waitHint"
        scope.launch {
            val r = withContext(Dispatchers.IO) { block(context) }
            message = r.message
            working = false
            check++
        }
    }

    val statusText = when {
        status == null -> "Checking..."
        otherHelper -> "Not running, but your other helper app is doing its job."
        else -> status!!.label
    }

    SettingsGroup(
        "Bob Power",
        footer = "Bob Power lets Bob OS hide the status bar, snap and close windows, and show the real list of open windows.",
    ) {
        StatusRow(
            "Bob Power", statusText, running,
            action = if (working) "Starting..." else "Start Bob Power",
            actionable = !working && status != null,
        ) { run { SelfStart.tryStart(it, interactive = true) } }
        if (running && portOpen) {
            StatusRow(
                "Restarts itself if it stops",
                if (keyAllowed) "Until the tablet restarts" else "Tap, then on the tablet tick Always allow and tap Allow",
                keyAllowed,
                action = "Let it restart itself",
                actionable = !working,
            ) { run { SelfStart.allowSelfRestart(it) } }
        }
        if (keyAllowed) {
            val survives = SelfStart.survivesRestart(context)
            StatusRow(
                "Starts by itself after a restart",
                when (survives) {
                    true -> "Yes. No computer needed, as long as USB debugging stays on"
                    false -> "Not on this tablet: Huawei blocked it. Needs your computer after each restart"
                    null -> "Checked the next time Bob Power runs"
                },
                survives == true,
                action = if (survives == false) "No" else "",
                actionable = false,
            ) {}
        }
        message?.let {
            Text(
                it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = Bob.Space.lg, vertical = Bob.Space.sm),
            )
        }
        HorizontalDivider(Modifier.padding(horizontal = Bob.Space.lg))
        ListItem(
            headlineContent = { Text("How to set up with your computer") },
            supportingContent = {
                Text(
                    if (SelfStart.survivesRestart(context) == true) "Needed only once" else "Needed once after each restart of the tablet",
                )
            },
            leadingContent = { Icon(Icons.Filled.Usb, null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { howTo = true },
        )
    }

    SettingsGroup {
        ListItem(
            headlineContent = { Text("Advanced") },
            supportingContent = { Text("Commands and other helper apps, for people who already use them") },
            trailingContent = { Icon(if (advanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { advanced = !advanced },
        )
        if (advanced) {
            HorizontalDivider(Modifier.padding(horizontal = Bob.Space.lg))
            ListItem(
                headlineContent = { Text("Command for an ADB app on the tablet") },
                trailingContent = {
                    OutlinedButton(onClick = { copy(context, BobPower.START_COMMAND, "Copied") }) { Text("Copy") }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            val installed = remember(tick) { runCatching { context.packageManager.getPackageInfo(HELPER_APP, 0); true }.getOrDefault(false) }
            if (installed) {
                ListItem(
                    headlineContent = { Text("Another helper app") },
                    supportingContent = { Text("Bob OS can also use the helper app you already have. Open it, start it, and allow Bob OS.") },
                    trailingContent = {
                        OutlinedButton(onClick = {
                            context.packageManager.getLaunchIntentForPackage(HELPER_APP)
                                ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            Privileged.requestPermission()
                        }) { Text("Open") }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
            BobPower.lastError?.takeIf { !running }?.let {
                ListItem(
                    headlineContent = { Text("Details") },
                    supportingContent = { Text(it) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }

    if (howTo) ComputerSteps { howTo = false }
}

/** The same steps as the README next to the computer scripts, plus the raw command. */
@Composable
private fun ComputerSteps(onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set up with your computer") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Bob.Space.md)) {
                Text("You need a Windows PC or a Mac and a USB-C cable.", style = MaterialTheme.typography.bodyMedium)
                COMPUTER_STEPS.forEachIndexed { i, s ->
                    Row {
                        Text("${i + 1}.", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = Bob.Space.sm))
                        Text(s, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(
                    "After the tablet restarts, plug it in and run the file again.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Bob.Space.xs))
                Text(
                    "Already use ADB? Copy the command instead of running the file.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Bob.Space.sm)) {
                    OutlinedButton(onClick = { copy(context, BobPower.WINDOWS_COMMAND, "Copied the Windows command") }) { Text("Copy command (Windows)") }
                    OutlinedButton(onClick = { copy(context, BobPower.PC_COMMAND, "Copied the Mac command") }) { Text("Copy command (Mac)") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
