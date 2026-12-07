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
import androidx.compose.ui.layout.ContentScale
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
                            runCatching {
                                val d = info.loadPreviewImage(context, 0) ?: info.loadIcon(context, 0)
                                // Keep the picture's own shape: forcing 360x240 stretched every preview.
                                d?.let {
                                    val w = it.intrinsicWidth.takeIf { v -> v > 0 } ?: 360
                                    val h = it.intrinsicHeight.takeIf { v -> v > 0 } ?: 240
                                    val k = minOf(1f, 480f / maxOf(w, h))
                                    it.toBitmap((w * k).toInt().coerceAtLeast(1), (h * k).toInt().coerceAtLeast(1))
                                }
                            }.getOrNull()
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
                                preview?.let {
                                    Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(Bob.Space.md), contentScale = ContentScale.Fit)
                                }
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
