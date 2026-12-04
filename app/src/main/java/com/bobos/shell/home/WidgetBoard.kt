package com.bobos.shell.home

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.material3.MaterialTheme
import android.appwidget.AppWidgetProviderInfo
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import com.bobos.shell.ui.BobGlass
import kotlin.math.roundToInt

private val Label: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurface
private val Secondary: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val OnAccent: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimary

private val Accent: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary

/**
 * Home widget board: a 6-column grid. Hold a widget to select it, then drag
 * it to move, drag the corner handle to resize, or tap ✕ to remove.
 */
@Composable
fun WidgetBoard(
    host: BobWidgetHost,
    widgets: List<PlacedWidget>,
    editing: Int?,
    onEdit: (Int?) -> Unit,
    onChange: (PlacedWidget) -> Unit,
    onRemove: (PlacedWidget) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val manager = remember { widgetManager(context) }
    val density = LocalDensity.current

    BoxWithConstraints(modifier.verticalScroll(rememberScrollState())) {
        val cell = maxWidth / WidgetStore.COLUMNS
        val cellPx = with(density) { cell.toPx() }
        val rows = (widgets.maxOfOrNull { it.row + it.h } ?: 0).coerceAtLeast(2)
        Box(Modifier.fillMaxWidth().height(cell * (rows + if (editing != null) 1 else 0))) {
            if (widgets.isEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(cell * 2)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(BobGlass.Radius.LG.dp))
                        .border(1.5.dp, Color(0x40FFFFFF), RoundedCornerShape(BobGlass.Radius.LG.dp))
                        .clickable(onClick = onAdd),
                    contentAlignment = Alignment.Center,
                ) { Text("Add a widget: calendar, notes, weather, music…", color = Secondary, fontSize = 15.sp) }
            }
            widgets.forEach { w ->
                val info: AppWidgetProviderInfo = manager.getAppWidgetInfo(w.id) ?: return@forEach
                key(w.id) {
                    var dx by remember { mutableFloatStateOf(0f) }
                    var dy by remember { mutableFloatStateOf(0f) }
                    var dw by remember { mutableFloatStateOf(0f) }
                    var dh by remember { mutableFloatStateOf(0f) }
                    val selected = editing == w.id
                    val widthDp = cell * w.w + with(density) { dw.toDp() }
                    val heightDp = cell * w.h + with(density) { dh.toDp() }
                    Box(
                        Modifier
                            .offset(cell * w.col, cell * w.row)
                            .graphicsLayer {
                                translationX = dx
                                translationY = dy
                                if (selected) {
                                    scaleX = 1.01f
                                    scaleY = 1.01f
                                }
                            }
                            .size(widthDp, heightDp)
                            .padding(6.dp),
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                host.createView(ctx, w.id, info).also { v ->
                                    (v as? BobWidgetHostView)?.onLongPress = { onEdit(w.id) }
                                }
                            },
                            update = { v -> v.applySize((cell * w.w).value.toInt(), (cell * w.h).value.toInt()) },
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(BobGlass.Radius.LG.dp)),
                        )
                        if (selected) {
                            // Selection: move by dragging the body.
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(BobGlass.Radius.LG.dp))
                                    .background(Color(0x223D8BFF))
                                    .border(2.dp, Accent, RoundedCornerShape(BobGlass.Radius.LG.dp))
                                    .pointerInput(w) {
                                        detectDragGestures(
                                            onDragEnd = {
                                                val col = (w.col + dx / cellPx).roundToInt().coerceIn(0, WidgetStore.COLUMNS - w.w)
                                                val row = (w.row + dy / cellPx).roundToInt().coerceAtLeast(0)
                                                dx = 0f
                                                dy = 0f
                                                onChange(w.copy(col = col, row = row))
                                            },
                                        ) { change, drag ->
                                            change.consume()
                                            dx += drag.x
                                            dy += drag.y
                                        }
                                    },
                            )
                            // Remove.
                            Box(
                                Modifier.align(Alignment.TopStart).offset((-8).dp, (-8).dp).size(32.dp).clip(CircleShape)
                                    .background(Color(0xFF3A3B3F)).clickable { onRemove(w) },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Filled.Close, "Remove widget", tint = OnAccent, modifier = Modifier.size(18.dp)) }
                            // Resize from the corner.
                            Box(
                                Modifier.align(Alignment.BottomEnd).offset(8.dp, 8.dp).size(36.dp).clip(CircleShape)
                                    .background(Accent)
                                    .pointerInput(w) {
                                        detectDragGestures(
                                            onDragEnd = {
                                                val nw = (w.w + dw / cellPx).roundToInt().coerceIn(1, WidgetStore.COLUMNS - w.col)
                                                val nh = (w.h + dh / cellPx).roundToInt().coerceIn(1, 8)
                                                dw = 0f
                                                dh = 0f
                                                onChange(w.copy(w = nw, h = nh))
                                            },
                                        ) { change, drag ->
                                            change.consume()
                                            dw += drag.x
                                            dh += drag.y
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Filled.OpenInFull, "Resize widget", tint = OnAccent, modifier = Modifier.size(18.dp)) }
                        }
                    }
                }
            }
        }
    }
}

/** Glass picker listing every widget installed apps offer, with previews. */
@Composable
fun WidgetPicker(onPick: (AppWidgetProviderInfo) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val pm = context.packageManager
    val providers = remember {
        widgetManager(context).installedProviders.sortedBy { it.loadLabel(pm).lowercase() }
    }
    val shape = RoundedCornerShape(BobGlass.Radius.LG.dp)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.fillMaxWidth(0.82f).fillMaxHeight(0.84f).clip(shape).background(Color(0xF014161B))
                .border(1.dp, Brush.linearGradient(listOf(Color(0x59FFFFFF), Color(0x0DFFFFFF))), shape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(28.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Add widget", color = Label, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("Done", color = Accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onClose).padding(8.dp))
            }
            Spacer(Modifier.height(18.dp))
            if (providers.isEmpty()) Text("No apps on this tablet offer widgets.", color = Secondary, fontSize = 16.sp)
            LazyVerticalGrid(
                columns = GridCells.Adaptive(220.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(providers, key = { it.provider.flattenToString() }) { info ->
                    val preview = remember(info) {
                        runCatching { (info.loadPreviewImage(context, 0) ?: info.loadIcon(context, 0))?.toBitmap(360, 240) }.getOrNull()
                    }
                    val (cw, ch) = remember(info) { WidgetStore.defaultSpan(info, context.resources.displayMetrics.density) }
                    Column(
                        Modifier.clip(RoundedCornerShape(BobGlass.Radius.MD.dp)).background(Color(0x14FFFFFF))
                            .clickable { onPick(info) }.padding(12.dp),
                    ) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(BobGlass.Radius.SM.dp)).background(Color(0x0DFFFFFF)), contentAlignment = Alignment.Center) {
                            preview?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(8.dp)) }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(info.loadLabel(pm), color = Label, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row {
                            Text(
                                runCatching { pm.getApplicationLabel(pm.getApplicationInfo(info.provider.packageName, 0)).toString() }.getOrDefault(""),
                                color = Secondary, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f),
                            )
                            Text("$cw×$ch", color = Secondary, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}
