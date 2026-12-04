package com.bobos.shell.ui

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.bobos.shell.shell.BlurMode
import com.bobos.shell.shell.BobShellService
import com.bobos.shell.shell.GlassTestSettings

private val Secondary: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant

/** Busy, colorful stand-in for wallpaper and app content behind glass. */
private fun DrawScope.drawBackdrop(full: Size) {
    drawRect(Brush.linearGradient(listOf(Color(0xFF1B2A4A), Color(0xFF3A1F4F)), Offset.Zero, Offset(full.width, full.height)))
    drawCircle(Color(0xFF3D8BFF), radius = full.height * 0.35f, center = Offset(full.width * 0.25f, full.height * 0.35f))
    drawCircle(Color(0xFFFF7A59), radius = full.height * 0.28f, center = Offset(full.width * 0.7f, full.height * 0.3f))
    drawCircle(Color(0xFF34C77B), radius = full.height * 0.25f, center = Offset(full.width * 0.55f, full.height * 0.85f))
    // White "text lines", the worst case for legibility through glass.
    for (i in 0 until 9) {
        val y = full.height * (0.12f + i * 0.09f)
        drawRect(Color.White.copy(alpha = 0.85f), topLeft = Offset(full.width * 0.06f, y), size = Size(full.width * (0.3f + (i % 3) * 0.1f), full.height * 0.025f))
    }
}

@Composable
fun DesignLab() {
    val context = LocalContext.current
    val crossBlur = remember { BobGlass.crossWindowBlurEnabled(context) }
    var blur by remember { mutableFloatStateOf(BobGlass.regular.blurDp) }
    var tintAlpha by remember { mutableFloatStateOf(((BobGlass.regular.tint ushr 24) / 255f)) }
    var tintRgb by remember { mutableStateOf(BobGlass.regular.tint and 0x00FFFFFF) }
    var corner by remember { mutableFloatStateOf(BobGlass.Radius.LG) }
    var mode by remember { mutableStateOf(BlurMode.PANEL) }
    var status by remember { mutableStateOf("") }

    fun currentTint(): Int = ((tintAlpha * 255).toInt() shl 24) or tintRgb

    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Design Lab", fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.015).em)
        Text("Tune Bob Glass on this screen, then test it over real apps.", color = Secondary)
        Text(
            if (crossBlur) "Blur behind overlays: enabled on this firmware" else "Blur behind overlays: disabled by the firmware (fallback tint will be used)",
            color = if (crossBlur) Color(0xFF34C77B) else Color(0xFFFFB454),
            fontWeight = FontWeight.SemiBold,
        )

        // ---------------------------------------------------------- preview
        val fullW = 720.dp
        val fullH = 380.dp
        val cardX = 150.dp
        val cardY = 70.dp
        val cardW = 420.dp
        val cardH = 220.dp
        val shape = RoundedCornerShape(corner.dp)
        val density = LocalDensity.current
        Box(Modifier.size(fullW, fullH).clip(RoundedCornerShape(12.dp))) {
            Canvas(Modifier.fillMaxSize()) { drawBackdrop(size) }
            Box(Modifier.offset(cardX, cardY).size(cardW, cardH).clip(shape)) {
                if (mode != BlurMode.NONE) {
                    Canvas(Modifier.fillMaxSize().blur(blur.dp, BlurredEdgeTreatment(shape))) {
                        val full = with(density) { Size(fullW.toPx(), fullH.toPx()) }
                        translate(-cardX.toPx(), -cardY.toPx()) { drawBackdrop(full) }
                    }
                } else {
                    Canvas(Modifier.fillMaxSize()) {
                        val full = with(density) { Size(fullW.toPx(), fullH.toPx()) }
                        translate(-cardX.toPx(), -cardY.toPx()) { drawBackdrop(full) }
                    }
                }
                val alpha = if (mode == BlurMode.NONE) (tintAlpha + 0.25f).coerceAtMost(0.94f) else tintAlpha
                Box(
                    Modifier.fillMaxSize()
                        .background(Color(tintRgb or 0xFF000000.toInt()).copy(alpha = alpha))
                        .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.08f), 0.4f to Color.Transparent))
                        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.4f), Color.White.copy(alpha = 0.06f))), shape)
                        .padding(20.dp),
                ) {
                    Column {
                        Text("Control center", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em, color = Color(0xF5FFFFFF))
                        Spacer(Modifier.height(4.dp))
                        Text("Glass over busy content. Body text must stay readable.", fontSize = 15.sp, color = Secondary, letterSpacing = 0.01.em)
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Wi-Fi", "Bluetooth", "Rotation").forEachIndexed { i, label ->
                                val inner = (corner - 8f).coerceAtLeast(4f)
                                Box(
                                    Modifier.size(width = 112.dp, height = 56.dp)
                                        .background(if (i == 0) Color(BobGlass.ACCENT) else Color.White.copy(alpha = 0.10f), RoundedCornerShape(inner.dp))
                                        .padding(12.dp),
                                ) { Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White) }
                            }
                        }
                    }
                }
            }
        }

        // --------------------------------------------------------- controls
        Text("Material preset", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BobGlass.materials.forEach { m ->
                FilterChip(selected = false, onClick = {
                    blur = m.blurDp
                    tintAlpha = (m.tint ushr 24) / 255f
                    tintRgb = m.tint and 0x00FFFFFF
                }, label = { Text(m.name) })
            }
        }
        Text("Blur mode over apps", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BlurMode.entries.forEach { b ->
                FilterChip(selected = mode == b, onClick = { mode = b }, label = { Text(b.label) })
            }
        }
        LabeledSlider("Blur", "${blur.toInt()} dp", blur, 0f..80f) { blur = it }
        LabeledSlider("Tint opacity", "${(tintAlpha * 100).toInt()}%", tintAlpha, 0f..1f) { tintAlpha = it }
        LabeledSlider("Corner radius", "${corner.toInt()} dp", corner, 4f..28f) { corner = it }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = {
                val shell = BobShellService.instance
                status = if (shell == null) {
                    "Turn on 'Bob OS Shell' in Accessibility first."
                } else {
                    shell.showGlass(GlassTestSettings(blur, currentTint(), corner, mode))
                    "Panel shown. Switch to other apps and drag it over text, photos and white pages."
                }
            }) { Text("Show over apps") }
            OutlinedButton(onClick = { BobShellService.instance?.hideGlass(); status = "Panel hidden." }) { Text("Hide panel") }
        }
        if (status.isNotEmpty()) Text(status, color = Color(BobGlass.ACCENT))
        Text(
            "Current values: blur ${blur.toInt()} dp, tint #${Integer.toHexString(currentTint()).uppercase()}, corner ${corner.toInt()} dp, ${mode.label}. " +
                "Send these to Claude once it looks right.",
            color = Secondary,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun LabeledSlider(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.width(140.dp).padding(top = 12.dp))
        Slider(value = v, onValueChange = onChange, valueRange = range, modifier = Modifier.width(420.dp))
        Text(value, modifier = Modifier.padding(start = 12.dp, top = 12.dp), color = Secondary)
    }
}
