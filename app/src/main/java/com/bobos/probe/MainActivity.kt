package com.bobos.probe

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ProbeScreen(this) }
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
private fun Btn(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled) Accent else Panel)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { T(label, 15, if (enabled) Color(0xFF0B0F1A) else Dim, bold = true) }
}

/** Moving colored shapes: the scene the blur test draws, and the sample background. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.scene(phase: Float) {
    drawRect(Brush.linearGradient(listOf(Color(0xFF1B2A6B), Color(0xFF6B1B5A), Color(0xFF0E5A4A))))
    val cols = listOf(Color(0xFFFFB347), Color(0xFF47C2FF), Color(0xFFFF6B9A), Color(0xFF8CFF7A), Color(0xFFB07AFF))
    for (i in 0 until 14) {
        val a = phase + i * 0.9f
        val cx = size.width * (0.5f + 0.42f * sin(a * 0.7f + i))
        val cy = size.height * (0.5f + 0.40f * cos(a * 0.5f + i * 1.3f))
        drawCircle(cols[i % cols.size].copy(alpha = 0.85f), radius = size.minDimension * (0.10f + 0.05f * (i % 3)), center = Offset(cx, cy))
    }
}

@Composable
private fun ProbeScreen(activity: MainActivity) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val report = remember { mutableStateListOf<Line>() }
    val frames = remember { mutableStateListOf<FrameStats>() }
    var running by remember { mutableStateOf(false) }
    var phase by remember { mutableFloatStateOf(0f) }
    // 0 = idle, 1 = plain animation, 2 = animation under a large blur
    var mode by remember { mutableStateOf(0) }
    var testing by remember { mutableStateOf(false) }

    fun modes(): List<Float> = try {
        val d = if (Build.VERSION.SDK_INT >= 30) activity.display else @Suppress("DEPRECATION") activity.windowManager.defaultDisplay
        d?.supportedModes?.map { it.refreshRate }?.distinct()?.sorted() ?: emptyList()
    } catch (t: Throwable) { emptyList() }

    fun runChecks() {
        report.clear()
        report.addAll(Probe.run(context, activity.getSystemService(WindowManager::class.java), modes()))
    }

    LaunchedEffect(Unit) { runChecks() }

    // Frame test: runs the plain scene, then the blurred scene, 4 seconds each.
    LaunchedEffect(testing) {
        if (!testing) return@LaunchedEffect
        frames.clear()
        val hz = (try { activity.display?.refreshRate } catch (t: Throwable) { null }) ?: 60f
        val vsync = 1000f / hz
        for (m in listOf(1, 2)) {
            mode = m
            val deltas = ArrayList<Float>()
            var last = 0L
            val start = System.nanoTime()
            // Skip the first half second: the first frames after a change are never typical.
            while (System.nanoTime() - start < 4_500_000_000L) {
                val now = androidx.compose.runtime.withFrameNanos { it }
                phase = now / 1_000_000_000f
                if (last != 0L && System.nanoTime() - start > 500_000_000L) deltas.add((now - last) / 1_000_000f)
                last = now
            }
            frames.add(frameStats(if (m == 1) "Animation, no blur" else "Animation under big blur", deltas, vsync))
        }
        mode = 0
        testing = false
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        // The frame test scene covers the screen while it runs.
        if (mode != 0) {
            Box(Modifier.fillMaxSize().then(if (mode == 2) Modifier.graphicsLayer { renderEffect = BlurEffect(60f, 60f, TileMode.Clamp) } else Modifier)) {
                Canvas(Modifier.fillMaxSize()) { scene(phase) }
            }
            Box(Modifier.align(Alignment.TopCenter).padding(24.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xCC000000)).padding(16.dp)) {
                T(if (mode == 1) "Frame test 1/2: plain animation. Please don't touch the screen." else "Frame test 2/2: animation under blur. Please don't touch the screen.", 16, bold = true)
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                T("Bob Probe", 28, bold = true)
                T("Tells us what this tablet can really do before we design anything. Nothing here is saved or sent anywhere.", 14, Dim)

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn("Run frame test (10 s)", enabled = !testing) { testing = true }
                    Btn("Re-run checks") { runChecks() }
                    Btn("Copy report") { clipboard.setText(AnnotatedString(buildReport(report, frames))) }
                    Btn("Share report") {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, buildReport(report, frames))
                        context.startActivity(Intent.createChooser(send, "Share Bob Probe report"))
                    }
                }

                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    T("Checks", 18, bold = true)
                    for (l in report) {
                        val c = when (l.status) { "PASS" -> Color(0xFF6FE3A0); "FAIL" -> Color(0xFFFF7A7A); "NO" -> Color(0xFFFFC46B); "TODO" -> Color(0xFFFFC46B); else -> Dim }
                        T("[${l.status}] ${l.name}: ${l.detail}", 13, c, mono = true)
                    }
                }

                if (frames.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        T("Frame test", 18, bold = true)
                        for (f in frames) {
                            T("${f.label}: ${"%.0f".format(f.avgFps)} fps avg, p95 ${"%.1f".format(f.p95Ms)} ms, worst ${"%.1f".format(f.worstMs)} ms, dropped ${f.jank} of ${f.frames}", 13, mono = true)
                        }
                    }
                }

                T("Look at these and tell me what you see", 18, bold = true)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Sample("1. Sharp (no effect)") { Canvas(Modifier.fillMaxSize()) { scene(1.2f) } }
                    Sample("2. Blurred: should look soft and smeared") {
                        Box(Modifier.fillMaxSize().graphicsLayer { renderEffect = BlurEffect(28f, 28f, TileMode.Clamp) }) {
                            Canvas(Modifier.fillMaxSize()) { scene(1.2f) }
                        }
                    }
                    if (Build.VERSION.SDK_INT >= 33) {
                        Sample("3. Shader (API 33)") { ShaderSample() }
                    } else {
                        Sample("3. Shader: not available") { Box(Modifier.fillMaxSize().background(Panel)) }
                    }
                }
                T("Then set Bob Probe as your home app (Settings > Apps > Default apps > Home screen), press the home button, and tell me what happens.", 14, Dim)
            }
        }
    }
}

@Composable
private fun Sample(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(width = 220.dp, height = 150.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))) { content() }
        T(label, 12, Dim)
    }
}

@Composable
private fun ShaderSample() {
    if (Build.VERSION.SDK_INT >= 33) {
        val shader = remember { android.graphics.RuntimeShader(Probe.AGSL_SAMPLE) }
        Canvas(Modifier.fillMaxSize()) {
            shader.setFloatUniform("size", size.width, size.height)
            drawRect(ShaderBrush(shader))
        }
    }
}

private fun buildReport(report: List<Line>, frames: List<FrameStats>): String = buildString {
    appendLine("BOB PROBE REPORT")
    for (l in report) appendLine("[${l.status}] ${l.name}: ${l.detail}")
    if (frames.isNotEmpty()) {
        appendLine("FRAME TEST")
        for (f in frames) appendLine("${f.label}: ${"%.0f".format(f.avgFps)} fps avg, p95 ${"%.1f".format(f.p95Ms)} ms, worst ${"%.1f".format(f.worstMs)} ms, dropped ${f.jank}/${f.frames}")
    }
}
