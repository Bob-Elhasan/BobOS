package com.bobos.pencil

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { LabScreen(this) }
    }

    /** Keys that arrive while this app is open, for devices that send keys but not through the service. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // When the listener is on it already logs every key; logging here too would double each line.
        if (!serviceEnabled(this) && event.isLoggable() && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            PencilLog.add("(in app) " + event.describe())
        }
        return super.dispatchKeyEvent(event)
    }
}

private val Bg = Color(0xFF0B0F1A)
private val Panel = Color(0xFF151B2B)
private val Accent = Color(0xFF7AA2FF)
private val Ink = Color(0xFFE8ECF6)
private val Dim = Color(0xFF8A94AD)

@Composable
private fun T(text: String, size: Int = 14, color: Color = Ink, bold: Boolean = false, mono: Boolean = false) {
    BasicText(
        text,
        style = TextStyle(
            color = color, fontSize = size.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
        ),
    )
}

@Composable
private fun Btn(label: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(12.dp)).background(Accent).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { T(label, 14, Color(0xFF0B0F1A), bold = true) }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

private fun serviceEnabled(c: Context): Boolean {
    val on = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    val me = ComponentName(c, PencilService::class.java).flattenToString()
    val short = ComponentName(c, PencilService::class.java).flattenToShortString()
    return on.split(':').any { it.equals(me, true) || it.equals(short, true) }
}

private fun launchableApps(c: Context): List<Pair<String, String>> {
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return c.packageManager.queryIntentActivities(i, 0)
        .map { it.loadLabel(c.packageManager).toString() to it.activityInfo.packageName }
        .distinctBy { it.second }.sortedBy { it.first.lowercase() }
}

@Composable
private fun LabScreen(activity: MainActivity) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var live by remember { mutableStateOf("Move the pencil over the pad, then touch it. Press the barrel button too.") }
    val notes = remember { mutableStateListOf<String>() }
    var serviceOn by remember { mutableStateOf(serviceEnabled(context)) }
    var devices by remember { mutableStateOf(PencilPad.devices()) }
    var bluetooth by remember { mutableStateOf<List<String>?>(null) }
    var choosingFor by remember { mutableStateOf<Int?>(null) }
    var pickingApp by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }

    var slideMode by remember { mutableStateOf(Mappings.slideMode(context)) }
    var presetNote by remember { mutableStateOf("") }
    var recording by remember { mutableStateOf<String?>(null) }
    var recResult by remember { mutableStateOf("") }

    // Teaching a gesture: for 5 seconds, whatever pencil keys arrive are named after it.
    fun record(gesture: String) {
        val start = SystemClock.uptimeMillis()
        recording = gesture
        Handler(Looper.getMainLooper()).postDelayed({
            val codes = PencilLog.hits.filter { it.timeMs >= start }.map { it.code }.distinct()
            if (codes.isEmpty()) {
                recResult = "$gesture: nothing arrived. Is the listener on, and is the pencil connected?"
            } else {
                codes.forEach { Mappings.setGesture(context, it, gesture) }
                recResult = "$gesture = key ${codes.joinToString(" + ")}" +
                    if (codes.size > 1) " (more than one key: do it again, or tell me which)" else ""
            }
            recording = null
            refresh++
        }, 5000)
    }

    // The pencil as a presentation clicker: top button for next, double-tap for previous.
    fun clickerPreset() {
        val top = PencilLog.seenKeys.keys.filter { Mappings.gesture(context, it) == "Top button" }
        val dbl = PencilLog.seenKeys.keys.filter { Mappings.gesture(context, it) == "Double-tap" }
        if (top.isEmpty() || dbl.isEmpty()) {
            presetNote = "Teach 'Top button' and 'Double-tap' first (step 3), then try again."
        } else {
            top.forEach { Mappings.set(context, it, "slide:next") }
            dbl.forEach { Mappings.set(context, it, "slide:prev") }
            presetNote = "Clicker is on: top button = next slide, double-tap = previous slide."
            refresh++
        }
    }

    fun note(s: String) { notes.add(0, s); while (notes.size > 60) notes.removeAt(notes.lastIndex) }

    fun listBluetooth() {
        bluetooth = try {
            val bm = context.getSystemService(BluetoothManager::class.java)
            val bonded = bm?.adapter?.bondedDevices ?: emptySet()
            if (bonded.isEmpty()) listOf("no paired Bluetooth devices") else bonded.map { "${it.name ?: "?"} type=${it.type} class=${it.bluetoothClass?.deviceClass}" }
        } catch (t: Throwable) { listOf("failed: $t") }
    }

    val askBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) listBluetooth() else bluetooth = listOf("Bluetooth permission refused")
    }

    fun fullReport(): String = buildString {
        appendLine("BOB PENCIL LAB REPORT")
        appendLine("Service enabled: $serviceOn")
        appendLine("-- input devices")
        devices.forEach { appendLine(it) }
        appendLine("-- bluetooth: ${bluetooth?.joinToString(" | ") ?: "not listed"}")
        appendLine("-- things noticed in the pad")
        notes.reversed().forEach { appendLine(it) }
        appendLine("-- taught gestures")
        PencilLog.seenKeys.keys.sorted().forEach { appendLine("key $it = ${Mappings.gesture(context, it).ifEmpty { "not taught" }}  action=${Mappings.label(context, Mappings.get(context, it))}") }
        appendLine("-- key events")
        PencilLog.lines.reversed().forEach { appendLine(it) }
    }

    Column(
        Modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        T("Bob Pencil Lab", 28, bold = true)
        T("Finds out what your pencil can actually tell an app, then lets you map what it does. Everything stays in memory on this tablet. Typed letters are never logged.", 13, Dim)

        Card {
            T("1. Turn on the pencil listener", 18, bold = true)
            T(
                if (serviceOn) "ON. Key events from any app will show up below." else
                    "OFF. Open Accessibility, find Bob Pencil Lab, turn it on. Android warns about accessibility services; this one only listens for non-typing keys and runs the actions you pick.",
                13, if (serviceOn) Color(0xFF6FE3A0) else Color(0xFFFFC46B),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn("Open Accessibility settings") { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                Btn("Check again") { serviceOn = serviceEnabled(context); refresh++ }
            }
        }

        Card {
            T("2. Pencil pad", 18, bold = true)
            T("Hover, touch, tilt, press the barrel button, squeeze or double-tap the pencil. Watch the line below.", 13, Dim)
            AndroidView(
                factory = { ctx -> PencilPad(ctx, { live = it }, { note(it) }) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 280.dp).clip(RoundedCornerShape(12.dp)),
            )
            T(live, 12, Accent, mono = true)
            for (n in notes.take(12)) T(n, 12, Ink, mono = true)
        }

        Card {
            T("3. Teach it your gestures", 18, bold = true)
            T("Tap a gesture, then do it with the pencil within 5 seconds. Leave the pencil connected and the listener on.", 13, Dim)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (g in listOf("Double-tap", "Squeeze", "Squeeze and hold", "Top button")) {
                    Btn(if (recording == g) "Do it now..." else "Record: $g") { if (recording == null) record(g) }
                }
            }
            if (recResult.isNotEmpty()) T(recResult, 13, Color(0xFF6FE3A0), mono = true)
        }

        Card {
            T("Slideshow clicker", 18, bold = true)
            T("Android doesn't let apps press arrow keys, so next and previous slide are sent as a swipe or a tap on the screen edges. Pick the one your slides app answers to.", 13, Dim)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn(if (slideMode == "swipe") "Style: swipe (selected)" else "Style: swipe") { Mappings.setSlideMode(context, "swipe"); slideMode = "swipe" }
                Btn(if (slideMode == "tap") "Style: tap edges (selected)" else "Style: tap edges") { Mappings.setSlideMode(context, "tap"); slideMode = "tap" }
                Btn("Turn pencil into a clicker") { clickerPreset() }
            }
            if (presetNote.isNotEmpty()) T(presetNote, 13, Color(0xFF6FE3A0))
        }

        Card {
            T("4. Pencil keys and what they do", 18, bold = true)
            val keys = PencilLog.seenKeys.keys.sorted()
            if (keys.isEmpty()) {
                T("No key events yet. Turn the listener on (step 1), then squeeze or double-tap the pencil.", 13, Dim)
            }
            for (code in keys) {
                var current by remember(code, refresh) { mutableStateOf(Mappings.get(context, code)) }
                val taught = Mappings.gesture(context, code)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.width(520.dp)) {
                        T("Key $code" + if (taught.isNotEmpty()) "  =  $taught" else "  (not taught yet)", 14, bold = true)
                        T("from ${PencilLog.seenKeys[code]}  ->  ${Mappings.label(context, current)}", 12, Dim)
                    }
                    Btn("Change") { choosingFor = code; pickingApp = false }
                    Btn("Test in 3 s") {
                        val a = Mappings.get(context, code)
                        Handler(Looper.getMainLooper()).postDelayed({ PencilService.instance?.let { Mappings.run(it, a) } }, 3000)
                    }
                }
                if (choosingFor == code) {
                    Column(Modifier.clip(RoundedCornerShape(12.dp)).background(Bg).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        fun pick(a: String) { Mappings.set(context, code, a); current = a; choosingFor = null; refresh++ }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Nothing") { pick("none") }; Btn("Open an app...") { pickingApp = true } }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((name, id) in Mappings.screenActions) Btn(name) { pick(id) } }
                        for (chunk in Mappings.globals.chunked(4)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((name, id) in chunk) Btn(name) { pick("g:$id") } }
                        }
                        if (pickingApp) {
                            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                                for ((label, pkg) in launchableApps(context)) {
                                    Box(Modifier.fillMaxWidth().clickable { pick("app:$pkg") }.padding(vertical = 8.dp)) { T(label, 14) }
                                }
                            }
                        }
                    }
                }
            }
            for (l in PencilLog.lines.take(10)) T(l, 11, Dim, mono = true)
        }

        Card {
            T("5. Devices", 18, bold = true)
            T("Does the pencil show up as its own input device? Look for a name with Pencil or Stylus, or stylus=true.", 13, Dim)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn("Refresh devices") { devices = PencilPad.devices() }
                Btn("List Bluetooth devices") { askBluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT) }
            }
            for (d in devices) T(d, 11, Ink, mono = true)
            bluetooth?.let { b -> T("Bluetooth:", 13, Dim, bold = true); for (x in b) T(x, 11, Ink, mono = true) }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("Copy report") { clipboard.setText(AnnotatedString(fullReport())) }
            Btn("Share report") {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, fullReport())
                context.startActivity(Intent.createChooser(send, "Share Bob Pencil Lab report"))
            }
        }
    }
}
