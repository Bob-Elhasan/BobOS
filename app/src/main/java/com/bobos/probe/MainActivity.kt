package com.bobos.probe

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import androidx.compose.ui.graphics.Canvas as GfxCanvas

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ProbeScreen(this) }
    }

    /** Asks the system for a refresh rate (0 = no request, let the system decide). */
    fun requestRefresh(hz: Float) {
        val lp = window.attributes
        lp.preferredRefreshRate = hz
        lp.preferredDisplayModeId = 0
        if (hz > 0f) {
            try {
                val d = display
                val cur = d?.mode
                val match = d?.supportedModes?.firstOrNull {
                    abs(it.refreshRate - hz) < 1f && cur != null &&
                        it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight
                }
                if (match != null) lp.preferredDisplayModeId = match.modeId
            } catch (t: Throwable) { /* the plain preferredRefreshRate request still stands */ }
        }
        window.attributes = lp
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
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { T(label, 14, if (enabled) Color(0xFF0B0F1A) else Dim, bold = true) }
}

// ---- The test scene -------------------------------------------------------------------------

/** The still backdrop: a gradient, like a wallpaper. */
private fun DrawScope.backdrop(w: Float, h: Float) {
    drawRect(
        Brush.linearGradient(listOf(Color(0xFF1B2A6B), Color(0xFF6B1B5A), Color(0xFF0E5A4A)), Offset.Zero, Offset(w, h)),
        size = Size(w, h),
    )
}

/** The moving things: stand-ins for icons and windows sliding around. */
private fun DrawScope.movers(phase: Float, w: Float, h: Float) {
    val cols = listOf(Color(0xFFFFB347), Color(0xFF47C2FF), Color(0xFFFF6B9A), Color(0xFF8CFF7A), Color(0xFFB07AFF))
    val m = minOf(w, h)
    for (i in 0 until 14) {
        val a = phase + i * 0.9f
        val cx = w * (0.5f + 0.42f * sin(a * 0.7f + i))
        val cy = h * (0.5f + 0.40f * cos(a * 0.5f + i * 1.3f))
        drawCircle(cols[i % cols.size].copy(alpha = 0.85f), radius = m * (0.10f + 0.05f * (i % 3)), center = Offset(cx, cy))
    }
}

private fun DrawScope.scene(phase: Float, w: Float, h: Float) {
    backdrop(w, h)
    movers(phase, w, h)
}

/** A glass panel's place on a screen of w x h pixels. */
private data class Slab(val x: Float, val y: Float, val w: Float, val h: Float, val corner: Int)

private fun slabs(w: Float, h: Float) = listOf(
    Slab(w * 0.20f, h * 0.86f, w * 0.60f, h * 0.10f, 36),   // dock
    Slab(w * 0.68f, h * 0.08f, w * 0.28f, h * 0.45f, 36),   // control center
    Slab(w * 0.30f, h * 0.10f, w * 0.36f, h * 0.07f, 28),   // search bar
)

/** Bakes the still backdrop once into a small, blurry picture. Returns it and how long it took. */
private fun bake(w: Int, h: Int): Pair<ImageBitmap, Long> {
    val t = System.nanoTime()
    val full = ImageBitmap(w, h)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, GfxCanvas(full), Size(w.toFloat(), h.toFloat())) {
        backdrop(w.toFloat(), h.toFloat())
    }
    var bmp: Bitmap = full.asAndroidBitmap()
    // Halving four times gives a smooth soft picture; one big jump would look blocky.
    repeat(4) { bmp = Bitmap.createScaledBitmap(bmp, max(1, bmp.width / 2), max(1, bmp.height / 2), true) }
    return bmp.asImageBitmap() to (System.nanoTime() - t) / 1_000_000
}

// ---- Screen ---------------------------------------------------------------------------------

@Composable
private fun ProbeScreen(activity: MainActivity) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val clipboard = LocalClipboardManager.current
    val report = remember { mutableStateListOf<Line>() }
    val frames = remember { mutableStateListOf<FrameStats>() }
    var phase by remember { mutableFloatStateOf(0f) }
    // 0 idle, 1 plain, 2 full-screen blur, 3 live glass panels, 4 baked frosted
    var mode by remember { mutableStateOf(0) }
    var testing by remember { mutableStateOf(false) }
    var ask120 by remember { mutableStateOf(true) }
    var baked by remember { mutableStateOf<ImageBitmap?>(null) }
    var bakeMs by remember { mutableStateOf(-1L) }
    var wallLine by remember { mutableStateOf("not tried yet") }
    var wallpaper by remember { mutableStateOf<ImageBitmap?>(null) }
    var glFps by remember { mutableFloatStateOf(0f) }
    var glError by remember { mutableStateOf<String?>(null) }

    fun modes(): List<Float> = try {
        activity.display?.supportedModes?.map { it.refreshRate }?.distinct()?.sorted() ?: emptyList()
    } catch (t: Throwable) { emptyList() }

    fun runChecks() {
        report.clear()
        report.addAll(Probe.run(context, activity.getSystemService(WindowManager::class.java), modes()))
    }

    fun readWallpaper() {
        try {
            val d = android.app.WallpaperManager.getInstance(context).peekDrawable()
            if (d == null) {
                wallLine = "peekDrawable returned null"
            } else {
                val scale = 600f / max(d.intrinsicWidth, 1)
                val bmp = d.toBitmap(600, max(1, (d.intrinsicHeight * scale).toInt()))
                wallpaper = bmp.asImageBitmap()
                wallLine = "read OK: ${d.intrinsicWidth}x${d.intrinsicHeight}"
            }
        } catch (t: Throwable) {
            wallLine = "FAILED: $t"
        }
    }

    val askStorage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) readWallpaper() else wallLine = "storage permission refused"
    }

    LaunchedEffect(Unit) { runChecks() }

    // The frame test: four scenes, 1 s warm-up + 3 s measured each.
    LaunchedEffect(testing) {
        if (!testing) return@LaunchedEffect
        frames.clear()
        val dm = activity.resources.displayMetrics
        val (b, ms) = bake(dm.widthPixels, dm.heightPixels)
        baked = b
        bakeMs = ms
        activity.requestRefresh(if (ask120) 120f else 0f)
        val names = listOf(
            1 to "1 Plain animation",
            2 to "2 Full-screen blur 60",
            3 to "3 Three live glass panels (blur 30)",
            4 to "4 Baked frosted wallpaper + animation",
        )
        for ((m, name) in names) {
            mode = m
            val deltas = ArrayList<Float>()
            var last = 0L
            var midHz = 0f
            val start = System.nanoTime()
            while (System.nanoTime() - start < 4_000_000_000L) {
                val now = withFrameNanos { it }
                phase = now / 1_000_000_000f
                val el = System.nanoTime() - start
                if (el > 1_000_000_000L && last != 0L) deltas.add((now - last) / 1_000_000f)
                if (midHz == 0f && el > 2_500_000_000L) midHz = try { activity.display?.refreshRate ?: 0f } catch (t: Throwable) { 0f }
                last = now
            }
            frames.add(frameStats(name, deltas, midHz))
        }
        activity.requestRefresh(0f)
        mode = 0
        testing = false
    }

    fun fullReport(): String = buildString {
        appendLine("BOB PROBE v2 REPORT")
        for (l in report) appendLine("[${l.status}] ${l.name}: ${l.detail}")
        appendLine("Wallpaper read: $wallLine")
        appendLine("GL refraction lens: ${if (glError != null) "FAIL $glError" else if (glFps > 0) "%.0f fps".format(glFps) else "no data"}")
        if (frames.isNotEmpty()) {
            appendLine("FRAME TEST (asked for ${if (ask120) "120Hz" else "nothing"}; bake of backdrop took $bakeMs ms)")
            for (f in frames) appendLine(f.line())
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        if (mode != 0) {
            TestScene(mode, { phase }, baked, density)
            Box(Modifier.align(Alignment.TopCenter).padding(24.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xCC000000)).padding(14.dp)) {
                T("Frame test $mode/4. Please don't touch the screen.", 16, bold = true)
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                T("Bob Probe v2", 28, bold = true)
                T("Nothing here is saved or sent anywhere. Everything stays on the tablet until you copy or share the report.", 13, Dim)

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn("Frame test: ask for 120 Hz (16 s)", !testing) { ask120 = true; testing = true }
                    Btn("Frame test: no request (16 s)", !testing) { ask120 = false; testing = true }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn("Read wallpaper") { askStorage.launch(Manifest.permission.READ_EXTERNAL_STORAGE) }
                    Btn("Re-run checks") { runChecks() }
                    Btn("Copy report") { clipboard.setText(AnnotatedString(fullReport())) }
                    Btn("Share report") {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, fullReport())
                        context.startActivity(Intent.createChooser(send, "Share Bob Probe report"))
                    }
                }

                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    T("Checks", 18, bold = true)
                    for (l in report) {
                        val c = when (l.status) {
                            "PASS" -> Color(0xFF6FE3A0); "FAIL" -> Color(0xFFFF7A7A)
                            "NO", "TODO" -> Color(0xFFFFC46B); else -> Dim
                        }
                        T("[${l.status}] ${l.name}: ${l.detail}", 12, c, mono = true)
                    }
                    T("Wallpaper read: $wallLine", 12, Dim, mono = true)
                }

                if (frames.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        T("Frame test (asked for ${if (ask120) "120 Hz" else "nothing"}; baking the backdrop took $bakeMs ms)", 16, bold = true)
                        for (f in frames) T(f.line(), 12, mono = true)
                    }
                }

                T("Look at these and tell me what you see", 18, bold = true)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Sample("1. Sharp") { Canvas(Modifier.fillMaxSize()) { scene(1.2f, size.width, size.height) } }
                    Sample("2. Live blur: soft and smeared?") {
                        Box(Modifier.fillMaxSize().graphicsLayer { renderEffect = BlurEffect(28f, 28f, TileMode.Clamp) }) {
                            Canvas(Modifier.fillMaxSize()) { scene(1.2f, size.width, size.height) }
                        }
                    }
                    Sample("3. Your wallpaper (after Read wallpaper)") {
                        val w = wallpaper
                        if (w != null) Canvas(Modifier.fillMaxSize()) {
                            drawImage(w, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Medium)
                        } else Box(Modifier.fillMaxSize().background(Panel))
                    }
                }
                T("Glass lens, drawn with OpenGL (the shader route that does work here). It should bend and soften the picture at its edges, with a bright rim.", 13, Dim)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(width = 420.dp, height = 280.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))) {
                        AndroidView(
                            factory = { ctx ->
                                GLSurfaceView(ctx).apply {
                                    setEGLContextClientVersion(2)
                                    var holder: LensRenderer? = null
                                    holder = LensRenderer(LensRenderer.makePicture()) { fps ->
                                        if (fps < 0f) glError = holder?.error ?: "setup failed" else glFps = fps
                                    }
                                    setRenderer(holder)
                                    renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                                    onResume()
                                }
                            },
                            onRelease = { it.onPause() },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    T(if (glError != null) "GL error: $glError" else "Lens running at ${"%.0f".format(glFps)} fps", 14, Dim)
                }

                T("Then set Bob Probe as your home app (Settings > Apps > Default apps > Home screen), press Home, and tell me what happens.", 13, Dim)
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
private fun TestScene(mode: Int, phase: () -> Float, baked: ImageBitmap?, density: Density) {
    val dm = LocalContext.current.resources.displayMetrics
    val w = dm.widthPixels.toFloat()
    val h = dm.heightPixels.toFloat()
    val glass = slabs(w, h)
    val tint = Color(0x22FFFFFF)
    val edge = Color(0x66FFFFFF)

    when (mode) {
        1 -> Canvas(Modifier.fillMaxSize()) { scene(phase(), w, h) }

        2 -> Box(Modifier.fillMaxSize().graphicsLayer { renderEffect = BlurEffect(60f, 60f, TileMode.Clamp) }) {
            Canvas(Modifier.fillMaxSize()) { scene(phase(), w, h) }
        }

        3 -> Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize()) { scene(phase(), w, h) }
            for (s in glass) {
                // Each panel draws its own patch of the scene, shifted into place, and blurs it live.
                Box(
                    Modifier
                        .offset { IntOffset(s.x.toInt(), s.y.toInt()) }
                        .size(with(density) { s.w.toDp() }, with(density) { s.h.toDp() })
                        .graphicsLayer {
                            renderEffect = BlurEffect(30f, 30f, TileMode.Clamp)
                            shape = RoundedCornerShape(s.corner.dp)
                            clip = true
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) { translate(-s.x, -s.y) { scene(phase(), w, h) } }
                }
                Box(
                    Modifier
                        .offset { IntOffset(s.x.toInt(), s.y.toInt()) }
                        .size(with(density) { s.w.toDp() }, with(density) { s.h.toDp() })
                        .clip(RoundedCornerShape(s.corner.dp))
                        .background(tint)
                        .border(1.dp, edge, RoundedCornerShape(s.corner.dp)),
                )
            }
        }

        4 -> Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize()) {
                if (baked != null) {
                    drawImage(baked, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Medium)
                }
                movers(phase(), w, h)
            }
            for (s in glass) {
                Box(
                    Modifier
                        .offset { IntOffset(s.x.toInt(), s.y.toInt()) }
                        .size(with(density) { s.w.toDp() }, with(density) { s.h.toDp() })
                        .clip(RoundedCornerShape(s.corner.dp))
                        .background(tint)
                        .border(1.dp, edge, RoundedCornerShape(s.corner.dp)),
                )
            }
        }
    }
}
