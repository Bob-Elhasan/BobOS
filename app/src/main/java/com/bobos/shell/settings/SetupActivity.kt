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
import androidx.compose.material.icons.filled.History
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
import com.bobos.shell.ui.Bob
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
        com.bobos.shell.power.BobPower.watch(this)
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
    private fun prefs(c: Context) = c.getSharedPreferences("bob_setup", Context.MODE_PRIVATE)
    fun done(c: Context) = prefs(c).getBoolean("done", false)
    fun markDone(c: Context) = prefs(c).edit().putBoolean("done", true).remove("step").apply()

    /** Where the user got to, so leaving for a system screen (or Huawei killing us there) resumes in place. */
    fun step(c: Context) = prefs(c).getInt("step", -1)
    fun setStep(c: Context, i: Int) = prefs(c).edit().putInt("step", i).apply()

    /** Steps Android can't check for us; the user says when they're done. */
    fun confirmed(c: Context, key: String) = prefs(c).getBoolean("ok_$key", false)
    fun setConfirmed(c: Context, key: String) = prefs(c).edit().putBoolean("ok_$key", true).apply()
}

/** Huawei's "App launch" list, where an app is allowed to auto-start and run in the background. */
private fun openAppLaunch(c: Context) {
    val tries = listOf(
        Intent().setClassName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        Intent().setClassName("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
        Intent().setClassName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${c.packageName}")),
    )
    for (i in tries) {
        if (runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}

private class Step(
    val icon: ImageVector,
    val title: String,
    val body: String,
    val action: String,
    val done: (Context) -> Boolean,
    val run: (Context) -> Unit,
    /** Set for steps that can't be checked: the user confirms them, stored under this key. */
    val manual: String? = null,
)

private fun steps(): List<Step> = listOf(
    Step(
        Icons.Filled.Home, "Make Bob OS your home screen",
        "Your apps, workspaces and widgets on one calm screen. Huawei's launcher stays installed in the background.",
        "Choose home app", { Readiness.home(it) }, { openSystem(it, Settings.ACTION_HOME_SETTINGS) },
    ),
    Step(
        Icons.Filled.Accessibility, "Turn on Bob OS Shell",
        "Powers the bottom bar, gestures, Notification and Control Center, and pen shortcuts. In the list, open Bob OS Shell and turn it on.",
        "Open Accessibility", { Readiness.shell() }, { openSystem(it, Settings.ACTION_ACCESSIBILITY_SETTINGS) },
    ),
    Step(
        Icons.Filled.Notifications, "Allow notification access",
        "So Bob OS's Notification Center, badges and media controls can show your notifications. They never leave the tablet.",
        "Allow", { Readiness.notifications(it) }, { openSystem(it, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
    ),
    Step(
        Icons.Filled.BatteryChargingFull, "Keep Bob OS running",
        "Huawei closes background apps to save battery. Allow Bob OS to keep running so the bottom bar and gestures don't disappear.",
        "Allow", { Readiness.battery(it) }, { openSystem(it, Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, withPackage = true) },
    ),
    Step(
        Icons.Filled.RocketLaunch, "Let Bob OS start on its own",
        "Huawei also decides which apps may start themselves. In App launch, find Bob OS, switch it to Manage manually, and turn on Auto-launch, Secondary launch and Run in background. Without this the bottom bar can vanish after a restart.",
        "Open App launch", { SetupPrefs.confirmed(it, "applaunch") }, { openAppLaunch(it) }, manual = "applaunch",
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
        Icons.Filled.Keyboard, "Show the keyboard with your keyboard cover",
        "Huawei hides on-screen keyboards while the keyboard cover is attached. In Physical keyboard, turn on Show virtual keyboard so Bob Keyboard can appear when you need emoji or the cover is folded back.",
        "Open Physical keyboard", { Readiness.imeWithCover(it) },
        { openSystem(it, "android.settings.HARD_KEYBOARD_SETTINGS") },
    ),
    Step(
        Icons.Filled.History, "Allow app history",
        "Lets the bottom bar and the app switcher show the apps you used recently, and lets the swipe along the bottom go back to the last one. Turn on Bob OS in the list.",
        "Allow", { Readiness.usage(it) }, { openSystem(it, Settings.ACTION_USAGE_ACCESS_SETTINGS) },
    ),
    Step(
        Icons.Filled.ViewQuilt, "Turn on app windows",
        "Lets Bob OS open apps in movable windows and snap them left or right. In Developer options, turn on Enable freeform windows, then restart the tablet. No developer options? Open About tablet and tap Build number seven times first.",
        "Open Developer options", { Readiness.freeform(it) },
        {
            val opened = runCatching {
                it.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            if (!opened) openSystem(it, Settings.ACTION_DEVICE_INFO_SETTINGS)
        },
    ),
)

@Composable
private fun Setup(onFinish: () -> Unit) {
    val context = LocalContext.current
    val all = remember { steps() }
    var index by remember { mutableIntStateOf(SetupPrefs.step(context).coerceIn(-1, all.lastIndex)) } // -1 = welcome
    var confirmTick by remember { mutableIntStateOf(0) }
    val tick = rememberResumeTick() + confirmTick
    fun go(i: Int) {
        index = i
        SetupPrefs.setStep(context, i)
    }
    // Back walks the steps instead of dropping out of setup half way.
    androidx.activity.compose.BackHandler(enabled = index >= 0) { go(index - 1) }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = com.bobos.shell.shell.TaskbarStrip.covered.value).padding(Bob.Space.xxxl)) {
        if (index >= 0) {
            LinearProgressIndicator(progress = { (index + 1f) / all.size }, modifier = Modifier.fillMaxWidth().clip(CircleShape))
            Text("Step ${index + 1} of ${all.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Bob.Space.sm))
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = index,
                transitionSpec = {
                    (slideInHorizontally(spring(dampingRatio = Bob.Motion.spring.damping, stiffness = Bob.Motion.spring.stiffness)) { it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
                },
                label = "step",
            ) { i ->
                if (i < 0) {
                    Hero(Icons.Filled.RocketLaunch, "Welcome to Bob OS", "A few quick steps and your tablet works like a PC: windows, a taskbar with your pinned apps, and shortcuts for the keyboard and pen. Each step takes a few seconds.", done = false)
                } else {
                    val s = all[i]
                    val done = remember(tick, i) { s.done(context) }
                    Hero(s.icon, s.title, s.body, done)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (index >= 0) {
                TextButton(onClick = { go(index - 1) }) { Text("Back") }
            }
            Spacer(Modifier.weight(1f))
            if (index < 0) {
                Button(onClick = { go(0) }, modifier = Modifier.height(Bob.Size.row)) { Text("Get started", style = MaterialTheme.typography.titleMedium) }
            } else {
                val s = all[index]
                val done = remember(tick, index) { s.done(context) }
                val last = index == all.lastIndex
                val next = { if (last) onFinish() else go(index + 1) }
                if (done) {
                    Button(onClick = next, modifier = Modifier.height(Bob.Size.row)) {
                        Text(if (last) "Finish" else "Continue", style = MaterialTheme.typography.titleMedium)
                    }
                } else {
                    TextButton(onClick = next) { Text(if (last) "Finish without this" else "Do this later") }
                    if (s.manual != null) {
                        Spacer(Modifier.width(Bob.Space.sm))
                        TextButton(onClick = {
                            SetupPrefs.setConfirmed(context, s.manual)
                            confirmTick++
                        }) { Text("I've done this") }
                    }
                    Spacer(Modifier.width(Bob.Space.sm))
                    Button(onClick = { s.run(context) }, modifier = Modifier.height(Bob.Size.row)) { Text(s.action, style = MaterialTheme.typography.titleMedium) }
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
            Icon(if (done) Icons.Filled.CheckCircle else icon, null, tint = if (done) c.onPrimary else c.onPrimaryContainer, modifier = Modifier.size(Bob.Size.appIconLarge))
        }
        Spacer(Modifier.height(Bob.Space.xxl))
        Text(title, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center, color = c.onSurface)
        Spacer(Modifier.height(Bob.Space.lg))
        if (done) {
            Text("Done", style = MaterialTheme.typography.titleMedium, color = c.primary)
            Spacer(Modifier.height(Bob.Space.sm))
        }
        Text(body, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = c.onSurfaceVariant)
    }
}
