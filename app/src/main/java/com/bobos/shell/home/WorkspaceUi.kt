package com.bobos.shell.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bobos.shell.core.AppEntry
import com.bobos.shell.core.Snap
import com.bobos.shell.core.WindowLauncher
import com.bobos.shell.ui.Bob
import com.bobos.shell.ui.BobPanel

private val CARD_WIDTH = 264.dp
private const val SCREEN_RATIO = 1.52f

/** A miniature of the screen with each app's window drawn where it will open. */
@Composable
fun LayoutPreview(slots: List<Pair<String, Snap>>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.clip(Bob.Shape.sm).background(colors.surfaceContainerLowest)) {
        val gap = Bob.Space.xs
        slots.forEach { (pkg, snap) ->
            val f = WindowLauncher.fraction(snap)
            Box(
                Modifier
                    .padding(start = maxWidth * f[0] + gap / 2, top = maxHeight * f[1] + gap / 2)
                    .size(maxWidth * (f[2] - f[0]) - gap, maxHeight * (f[3] - f[1]) - gap)
                    .clip(Bob.Shape.xs)
                    .background(colors.surfaceContainerHighest)
                    .border(Bob.Size.stroke, colors.outlineVariant, Bob.Shape.xs),
                contentAlignment = Alignment.Center,
            ) {
                val icon = remember(pkg) { AppCatalog.icon(context, pkg) }
                icon?.let { Image(it.asImageBitmap(), null, Modifier.size(Bob.Size.iconLarge)) }
            }
        }
    }
}

/** Workspaces: the row at the top of the desktop. One tap opens a whole working setup. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WorkspaceRow(list: List<Workspace>, onLaunch: (Workspace) -> Unit, onDelete: (Workspace) -> Unit, onNew: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Bob.Space.lg)) {
        items(list, key = { it.name }) { w ->
            var menu by remember { mutableStateOf(false) }
            Box {
                Column(
                    Modifier
                        .width(CARD_WIDTH)
                        .clip(Bob.Shape.lg)
                        .background(colors.surfaceContainer)
                        .border(Bob.Size.stroke, colors.outlineVariant, Bob.Shape.lg)
                        .pointerInput(w.name) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                        menu = true
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            }
                        }
                        .combinedClickable(onClick = { onLaunch(w) }, onLongClick = { menu = true })
                        .padding(Bob.Space.md),
                ) {
                    LayoutPreview(w.slots, Modifier.fillMaxWidth().aspectRatio(SCREEN_RATIO))
                    Spacer(Modifier.height(Bob.Space.md))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            w.name,
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (w.slots.size == 1) "1 app" else "${w.slots.size} apps",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Open") }, onClick = { menu = false; onLaunch(w) })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete(w) })
                }
            }
        }
        item(key = "\u0000new") {
            Column(
                Modifier
                    .width(if (list.isEmpty()) 360.dp else 168.dp)
                    .clip(Bob.Shape.lg)
                    .background(colors.surfaceContainer.copy(alpha = 0.72f))
                    .border(Bob.Size.stroke, colors.outlineVariant, Bob.Shape.lg)
                    .clickable(onClick = onNew)
                    .padding(Bob.Space.md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Same height as a workspace card, so the row has one baseline.
                Box(Modifier.width(CARD_WIDTH - Bob.Space.md * 2).aspectRatio(SCREEN_RATIO), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.Add, null, Modifier.size(Bob.Size.iconLarge), tint = colors.onSurfaceVariant)
                        if (list.isEmpty()) {
                            Spacer(Modifier.height(Bob.Space.sm))
                            Text(
                                "Save apps that open together, side by side.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(Bob.Space.md))
                Text("New workspace", style = MaterialTheme.typography.titleMedium, color = colors.onSurface, maxLines = 1)
            }
        }
    }
}

@Composable
fun NewWorkspaceDialog(apps: List<AppEntry>, onDismiss: () -> Unit, onSave: (Workspace) -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var name by remember { mutableStateOf("") }
    var layout by remember { mutableStateOf(WorkspaceLayout.HALVES) }
    var picks by remember { mutableStateOf(mapOf<Int, AppEntry>()) }
    var picking by remember { mutableStateOf<Int?>(0) }
    var filter by remember { mutableStateOf("") }
    val ready = name.isNotBlank() && picks.size == layout.snaps.size

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.scrim.copy(alpha = Bob.SCRIM_ALPHA))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        BobPanel(
            Modifier
                .width(760.dp)
                .heightIn(max = 780.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(Modifier.padding(Bob.Space.xl)) {
                Text("New workspace", style = MaterialTheme.typography.headlineSmall, color = colors.onSurface)
                Text("Apps that open together, each in its own place.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(Bob.Space.lg))
                Row(horizontalArrangement = Arrangement.spacedBy(Bob.Space.xl)) {
                    Column(Modifier.weight(1f)) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Name") },
                            placeholder = { Text("Writing") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(Bob.Space.lg))
                        Text("Layout", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Bob.Space.sm)) {
                            items(WorkspaceLayout.entries.toList()) { l ->
                                FilterChip(
                                    selected = l == layout,
                                    onClick = {
                                        layout = l
                                        picks = picks.filterKeys { it < l.snaps.size }
                                        picking = (0 until l.snaps.size).firstOrNull { it !in picks }
                                    },
                                    label = { Text(l.label) },
                                )
                            }
                        }
                        Spacer(Modifier.height(Bob.Space.sm))
                        layout.snaps.forEachIndexed { i, snap ->
                            val app = picks[i]
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = Bob.Space.xxs)
                                    .heightIn(min = Bob.Size.touch)
                                    .clip(Bob.Shape.md)
                                    .background(if (picking == i) colors.secondaryContainer else colors.surfaceContainerHigh)
                                    .clickable { picking = i; filter = "" }
                                    .padding(horizontal = Bob.Space.md),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(snap.label, Modifier.width(132.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                                if (app != null) {
                                    val icon = remember(app.packageName) { AppCatalog.icon(context, app.packageName) }
                                    icon?.let { Image(it.asImageBitmap(), null, Modifier.size(Bob.Size.icon)) }
                                    Spacer(Modifier.width(Bob.Space.sm))
                                    Text(app.label, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                } else {
                                    Text("Choose an app", style = MaterialTheme.typography.bodyLarge, color = colors.primary)
                                }
                            }
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        LayoutPreview(
                            layout.snaps.mapIndexed { i, s -> (picks[i]?.packageName ?: "") to s },
                            Modifier.fillMaxWidth().aspectRatio(SCREEN_RATIO),
                        )
                        Spacer(Modifier.height(Bob.Space.md))
                        val slot = picking
                        if (slot != null && slot < layout.snaps.size) {
                            OutlinedTextField(
                                value = filter,
                                onValueChange = { filter = it },
                                label = { Text("App for ${layout.snaps[slot].label.lowercase()}") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val list = remember(filter, apps) { AppCatalog.rank(apps, filter) }
                            LazyColumn(Modifier.heightIn(max = 240.dp)) {
                                items(list, key = { it.packageName + "/" + it.activity }) { a ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = Bob.Size.touch)
                                            .clip(Bob.Shape.sm)
                                            .clickable {
                                                picks = picks + (slot to a)
                                                filter = ""
                                                picking = (0 until layout.snaps.size).firstOrNull { it !in picks && it != slot }
                                            }
                                            .padding(horizontal = Bob.Space.sm),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val icon = remember(a.packageName) { AppCatalog.icon(context, a.packageName) }
                                        icon?.let { Image(it.asImageBitmap(), null, Modifier.size(Bob.Size.icon)) }
                                        Spacer(Modifier.width(Bob.Space.md))
                                        Text(a.label, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(Bob.Space.lg))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!ready) {
                        Text(
                            if (name.isBlank()) "Give it a name." else "Choose an app for every place.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(Bob.Space.sm))
                    Button(
                        enabled = ready,
                        onClick = { onSave(Workspace(name.trim(), layout.snaps.mapIndexed { i, s -> picks.getValue(i).packageName to s })) },
                    ) { Text("Save workspace") }
                }
            }
        }
    }
}
