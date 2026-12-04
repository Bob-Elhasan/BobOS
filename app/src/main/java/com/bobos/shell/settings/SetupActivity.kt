package com.bobos.shell.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.ViewQuilt
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bobos.shell.home.HomeActivity
import com.bobos.shell.shell.Privileged
import com.bobos.shell.ui.BobTheme
import com.bobos.shell.ui.matchSystemBars

/**
 * First-run setup: one thing per screen, one button, a check when it's done.
 * Every step can be skipped and done later from Settings.
 */
class SetupActivity : ComponentActivity() {
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        matchSystemBars()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        matchSystemBars()
        setContent { BobTheme { Surface(Modifier.fillMaxSize()) { Setup { finishSetup() } } } }
    }

    private fun finishSetup() {
        SetupPrefs.markDone(this)
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}

object SetupPrefs {
    fun done(c: Context) = c.getSharedPreferences("bob_setup", Context.MODE_PRIVATE).getBoolean("done", false)
    fun markDone(c: Context) = c.getSharedPreferences("bob_setup", Context.MODE_PRIVATE).edit().putBoolean("done", true).apply()
}

private class Step(
    val icon: ImageVector,
    val title: String,
    val body: String,
    val action: String,
    val done: (Context) -> Boolean,
    val run: (Context) -> Unit,
)

private fun steps(): List<Step> = listOf(
    Step(
        Icons.Filled.Home, "Make Bob OS your home screen",
        "Your apps, workspaces and widgets on one calm screen. Huawei's launcher stays installed in the background.",
        "Choose home app", { Readiness.home(it) }, { openSystem(it, Settings.ACTION_HOME_SETTINGS) },
    ),
    Step(
        Icons.Filled.Accessibility, "Turn on Bob OS Shell",
        "Powers the dock, gestures, Notification and Control Center, and pen shortcuts. In the list, open Bob OS Shell and turn it on.",
        "Open Accessibility", { Readiness.shell() }, { openSystem(it, Settings.ACTION_ACCESSIBILITY_SETTINGS) },
    ),
    Step(
        Icons.Filled.Notifications, "Allow notification access",
        "So Bob OS's Notification Center, badges and media controls can show your notifications. They never leave the tablet.",
        "Allow", { Readiness.notifications(it) }, { openSystem(it, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
    ),
    Step(
        Icons.Filled.BatteryChargingFull, "Keep Bob OS running",
        "Huawei closes background apps to save battery. Allow Bob OS to keep running so the dock and gestures don't disappear.",
        "Allow", { Readiness.battery(it) }, { openSystem(it, Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, withPackage = true) },
    ),
    Step(
        Icons.Filled.Keyboard, "Use Bob Keyboard",
        "iPad layout, emoji, password suggestions, and one language for the screen and the magnetic keyboard.",
        "Set up keyboard",
        { Readiness.keyboardEnabled(it) && Readiness.keyboardSelected(it) },
        {
            if (Readiness.keyboardEnabled(it)) it.getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            else openSystem(it, Settings.ACTION_INPUT_METHOD_SETTINGS)
        },
    ),
    Step(
        Icons.Filled.ViewQuilt, "Windows like a PC (optional)",
        "With Shizuku, windows snap to halves and layouts, and the app switcher shows real open windows. You can do this later.",
        "Set up Shizuku",
        { Privileged.state(it.packageManager) == Privileged.State.READY },
        {
            when (Privileged.state(it.packageManager)) {
                Privileged.State.NOT_INSTALLED -> it.startActivity(
                    Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/RikkaApps/Shizuku/releases/latest")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                Privileged.State.NOT_RUNNING -> it.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                    ?.let { i -> it.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                else -> Privileged.requestPermission()
            }
        },
    ),
)

@Composable
private fun Setup(onFinish: () -> Unit) {
    val context = LocalContext.current
    val all = remember { steps() }
    var index by remember { mutableIntStateOf(-1) } // -1 = welcome
    val tick = rememberResumeTick()

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(48.dp)) {
        if (index >= 0) {
            LinearProgressIndicator(progress = { (index + 1f) / all.size }, modifier = Modifier.fillMaxWidth().clip(CircleShape))
            Text("Step ${index + 1} of ${all.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = index,
                transitionSpec = {
                    (slideInHorizontally(spring(stiffness = 400f)) { it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
                },
                label = "step",
            ) { i ->
                if (i < 0) {
                    Hero(Icons.Filled.RocketLaunch, "Welcome to Bob OS", "A few quick steps and your tablet works like a PC: windows, a real dock, and shortcuts for the keyboard and pen. Each step takes a few seconds.", done = false)
                } else {
                    val s = all[i]
                    val done = remember(tick, i) { s.done(context) }
                    Hero(s.icon, s.title, s.body, done)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            if (index >= 0) TextButton(onClick = { if (index < all.lastIndex) index++ else onFinish() }) { Text("Skip") } else Spacer(Modifier.width(1.dp))
            if (index < 0) {
                Button(onClick = { index = 0 }, modifier = Modifier.height(56.dp)) { Text("Get started", style = MaterialTheme.typography.titleMedium) }
            } else {
                val s = all[index]
                val done = remember(tick, index) { s.done(context) }
                if (done) {
                    Button(onClick = { if (index < all.lastIndex) index++ else onFinish() }, modifier = Modifier.height(56.dp)) {
                        Text(if (index < all.lastIndex) "Continue" else "Finish", style = MaterialTheme.typography.titleMedium)
                    }
                } else {
                    Button(onClick = { s.run(context) }, modifier = Modifier.height(56.dp)) { Text(s.action, style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
    }
}

@Composable
private fun Hero(icon: ImageVector, title: String, body: String, done: Boolean) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.widthIn(max = 640.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(120.dp).clip(CircleShape).background(if (done) c.primary else c.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(if (done) Icons.Filled.CheckCircle else icon, null, tint = if (done) c.onPrimary else c.onPrimaryContainer, modifier = Modifier.size(56.dp))
        }
        Spacer(Modifier.height(32.dp))
        Text(title, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center, color = c.onSurface)
        Spacer(Modifier.height(16.dp))
        Text(if (done) "Done." else body, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = c.onSurfaceVariant)
    }
}
