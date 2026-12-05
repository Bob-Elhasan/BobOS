package com.bobos.shell.home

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import com.bobos.shell.ui.Bob
import com.bobos.shell.ui.BobCard
import com.bobos.shell.ui.BobPanel
import kotlin.math.roundToInt

private val Label: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurface
private val Secondary: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val OnAccent: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimary
private val Accent: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary

/** State layer over a selected widget (Material 3 uses 12% for selection). */
private const val SELECTION_ALPHA = 0.12f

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
                        .padding(Bob.Space.sm)
                        .clip(Bob.Shape.xl)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(Bob.Size.stroke, MaterialTheme.colorScheme.outlineVariant, Bob.Shape.xl)
                        .clickable(role = Role.Button, onClick = onAdd),
                    contentAlignment = Alignment.Center,
                ) { Text("Add a widget: calendar, notes, weather, music…", color = Secondary, style = MaterialTheme.typography.bodyLarge) }
            }
            widgets.forEach { w ->
                val info: AppWidgetProviderInfo? = manager.getAppWidgetInfo(w.id)
                if (info == null) {
                    // The app that owned this widget is gone. Say so and offer to remove it,
                    // instead of leaving a hole nobody can select.
                    key(w.id) {
                        Column(
                            Modifier
                                .offset(cell * w.col, cell * w.row)
                                .size(cell * w.w, cell * w.h)
                                .padding(Bob.Space.sm)
                                .clip(Bob.Shape.xl)
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .border(Bob.Size.stroke, MaterialTheme.colorScheme.outlineVariant, Bob.Shape.xl)
                                .clickable(role = Role.Button) { onRemove(w) }
                                .padding(Bob.Space.md),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                        ) {
                            Text("Widget unavailable", style = MaterialTheme.typography.titleSmall, color = Label)
                            Text("Its app was removed. Tap to clear.", style = MaterialTheme.typography.bodySmall, color = Secondary)
                        }
                    }
                    return@forEach
                }
                key(w.id) {
                    var dx by remember { mutableFloatStateOf(0f) }
                    var dy by remember { mutableFloatStateOf(0f) }
                    var dw by remember { mutableFloatStateOf(0f) }
                    var dh by remember { mutableFloatStateOf(0f) }
                    val selected = editing == w.id || editing == EDIT_ALL_WIDGETS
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
                            .padding(Bob.Space.sm),
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                host.createView(ctx, w.id, info).also { v ->
                                    (v as? BobWidgetHostView)?.onLongPress = { onEdit(w.id) }
                                }
                            },
                            update = { v -> v.applySize((cell * w.w).value.toInt(), (cell * w.h).value.toInt()) },
                            modifier = Modifier.fillMaxSize().clip(Bob.Shape.xl),
                        )
                        if (selected) {
                            // Selection: move by dragging the body.
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .clip(Bob.Shape.xl)
                                    .background(Accent.copy(alpha = SELECTION_ALPHA))
                                    .border(Bob.Space.xxs, Accent, Bob.Shape.xl)
                                    .pointerInput(w) {
                                        detectDragGestures(
                                            onDragEnd = {
                                                val col = (w.col + dx / cellPx).roundToInt().coerceIn(0, WidgetStore.COLUMNS - w.w)
                                                val row = (w.row + dy / cellPx).roundToInt().coerceAtLeast(0)
                                                dx = 0f
                                                dy = 0f
                                                onChange(w.copy(col = col, row = row))
                                            },
                                            onDragCancel = {
                                                dx = 0f
                                                dy = 0f
                                            },
                                        ) { change, drag ->
                                            change.consume()
                                            dx += drag.x
                                            dy += drag.y
                                        }
                                    },
                            )
                            // Remove: a 48dp target around a smaller round plate that sits on the corner.
                            Box(
                                Modifier.align(Alignment.TopStart).offset(-Bob.Space.lg, -Bob.Space.lg).size(Bob.Size.touch).clip(CircleShape)
                                    .clickable(role = Role.Button) { onRemove(w) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier.size(Bob.Size.iconLarge).clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                        .border(Bob.Size.stroke, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Filled.Close, "Remove widget", tint = Label, modifier = Modifier.size(Bob.Size.iconSmall)) }
                            }
                            // Resize from the corner.
                            Box(
                                Modifier.align(Alignment.BottomEnd).offset(Bob.Space.lg, Bob.Space.lg).size(Bob.Size.touch)
                                    .pointerInput(w) {
                                        detectDragGestures(
                                            onDragEnd = {
                                                val nw = (w.w + dw / cellPx).roundToInt().coerceIn(1, WidgetStore.COLUMNS - w.col)
                                                val nh = (w.h + dh / cellPx).roundToInt().coerceIn(1, 8)
                                                dw = 0f
                                                dh = 0f
                                                onChange(w.copy(w = nw, h = nh))
                                            },
                                            onDragCancel = {
                                                dw = 0f
                                                dh = 0f
                                            },
                                        ) { change, drag ->
                                            change.consume()
                                            dw += drag.x
                                            dh += drag.y
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(Modifier.size(Bob.Size.iconLarge).clip(CircleShape).background(Accent), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.OpenInFull, "Resize widget", tint = OnAccent, modifier = Modifier.size(Bob.Size.iconSmall))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Passed as `editing` to show move, resize and remove on every widget at once. */
const val EDIT_ALL_WIDGETS = Int.MIN_VALUE

/** Picker listing every widget installed apps offer, with previews. */
@Composable
fun WidgetPicker(onPick: (AppWidgetProviderInfo) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val pm = context.packageManager
    val providers = remember {
        widgetManager(context).installedProviders.sortedBy { it.loadLabel(pm).lowercase() }
    }
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = Bob.SCRIM_ALPHA))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        BobPanel(
            Modifier.fillMaxWidth(0.82f).fillMaxHeight(0.84f)
                // Taps inside the picker don't close it.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(Modifier.padding(Bob.Space.xl)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Add widget", color = Label, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text("Done") }
                }
                Spacer(Modifier.height(Bob.Space.lg))
                if (providers.isEmpty()) {
                    Text("No apps on this tablet offer widgets.", color = Secondary, style = MaterialTheme.typography.bodyLarge)
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(220.dp),
                    horizontalArrangement = Arrangement.spacedBy(Bob.Space.lg),
                    verticalArrangement = Arrangement.spacedBy(Bob.Space.lg),
                ) {
                    items(providers, key = { it.provider.flattenToString() }) { info ->
                        val preview = remember(info) {
                            runCatching { (info.loadPreviewImage(context, 0) ?: info.loadIcon(context, 0))?.toBitmap(360, 240) }.getOrNull()
                        }
                        val (cw, ch) = remember(info) { WidgetStore.defaultSpan(info, context.resources.displayMetrics.density) }
                        BobCard(
                            Modifier.clip(Bob.Shape.lg).clickable(role = Role.Button) { onPick(info) },
                            padding = Bob.Space.md,
                        ) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(1.5f).clip(Bob.Shape.md)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                contentAlignment = Alignment.Center,
                            ) {
                                preview?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(Bob.Space.sm)) }
                            }
                            Spacer(Modifier.height(Bob.Space.sm))
                            Text(
                                info.loadLabel(pm), color = Label, style = MaterialTheme.typography.titleMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Row {
                                Text(
                                    runCatching { pm.getApplicationLabel(pm.getApplicationInfo(info.provider.packageName, 0)).toString() }.getOrDefault(""),
                                    color = Secondary, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                )
                                Text("$cw×$ch", color = Secondary, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
