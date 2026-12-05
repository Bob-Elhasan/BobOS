package com.bobos.shell.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Dialog
import com.bobos.shell.core.AppEntry
import com.bobos.shell.ui.Bob
import com.bobos.shell.ui.BobPanel
import kotlin.math.abs

/** Up to four app icons in a 2×2 preview on a soft plate. */
@Composable
fun FolderPreview(apps: List<AppEntry>, size: Dp) {
    val context = LocalContext.current
    Box(
        Modifier.size(size).clip(Bob.Shape.lg).background(Color.White.copy(alpha = 0.22f)).padding(size * 0.12f),
    ) {
        val mini = (size * 0.76f) / 2
        apps.take(4).forEachIndexed { i, app ->
            val icon = remember(app.packageName, AppCatalog.version.intValue) { AppCatalog.icon(context, app.packageName) }
            icon?.let {
                Image(it.asImageBitmap(), null, Modifier.offset(mini * (i % 2), mini * (i / 2)).size(mini).padding(size * 0.02f))
            }
        }
    }
}

/** A folder on the grid. Tap opens it; hold for its menu; hold and drag to move it. */
@Composable
fun DesktopFolder(
    folder: DesktopItem.Folder,
    apps: List<AppEntry>,
    look: DesktopLook,
    cellW: Dp,
    cellH: Dp,
    locked: Boolean,
    page: Int,
    onOpen: () -> Unit,
    onDrop: (Float, Float) -> Unit,
    onMovePage: (Int) -> Unit,
    onUngroup: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val slop = LocalViewConfiguration.current.touchSlop
    var menu by remember { mutableStateOf(false) }
    var dx by remember { mutableFloatStateOf(0f) }
    var dy by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val iconSize = min(cellW, if (look.labels) cellH * 0.66f else cellH) * (look.iconPercent / 100f)
    val iconLook = remember(AppCatalog.version.intValue) { IconLookStore.get(context) }
    val badges = apps.sumOf { badgeCount(it.packageName) }

    Box(
        Modifier
            .offset(cellW * folder.col, cellH * folder.row)
            .size(cellW, cellH)
            .graphicsLayer {
                translationX = dx
                translationY = dy
                if (dragging) {
                    scaleX = 1.12f
                    scaleY = 1.12f
                    alpha = 0.9f
                }
            }
            .pointerInput(folder.key) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) {
                            menu = true
                            e.changes.forEach { it.consume() }
                        }
                    }
                }
            }
            .pointerInput(folder.key) { detectTapGestures(onTap = { onOpen() }, onLongPress = { }) }
            .pointerInput(folder, locked) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { menu = true },
                    onDrag = { change, amount ->
                        if (locked) return@detectDragGesturesAfterLongPress
                        change.consume()
                        dx += amount.x
                        dy += amount.y
                        if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                            dragging = true
                            menu = false
                        }
                    },
                    onDragEnd = {
                        if (dragging) onDrop(dx, dy)
                        dx = 0f
                        dy = 0f
                        dragging = false
                    },
                    onDragCancel = {
                        dx = 0f
                        dy = 0f
                        dragging = false
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box {
                FolderPreview(apps, iconSize)
                // The folder shows the total for the apps inside.
                CountBadge(badges, iconLook.badges, iconSize, Modifier.align(Alignment.TopEnd))
            }
            if (look.labels) {
                Spacer(Modifier.height(Bob.Space.xs))
                AppLabel(folder.name, iconLook, onWallpaper = true, modifier = Modifier.padding(horizontal = Bob.Space.xs))
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Open") }, onClick = { menu = false; onOpen() })
            if (page > 0) DropdownMenuItem(text = { Text("Move to page $page") }, onClick = { menu = false; onMovePage(page - 1) })
            if (page < DesktopStore.MAX_PAGES - 1) {
                DropdownMenuItem(text = { Text("Move to page ${page + 2}") }, onClick = { menu = false; onMovePage(page + 1) })
            }
            DropdownMenuItem(text = { Text("Take all apps out") }, onClick = { menu = false; onUngroup() })
            DropdownMenuItem(text = { Text("Remove folder and its apps") }, onClick = { menu = false; onRemove() })
        }
    }
}

/** An open folder: rename it at the top, apps below. */
@Composable
fun FolderPopup(
    folder: DesktopItem.Folder,
    apps: List<AppEntry>,
    actions: AppActions,
    onRename: (String) -> Unit,
    onTakeOut: (String) -> Unit,
    onMove: (String, Int) -> Unit,
    onClose: () -> Unit,
) {
    var name by remember(folder.id) { mutableStateOf(folder.name) }
    val closing = {
        if (name.isNotBlank() && name != folder.name) onRename(name.trim())
        onClose()
    }
    Dialog(onDismissRequest = closing) {
        BobPanel(
            Modifier.widthIn(max = 560.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(Modifier.padding(Bob.Space.xl)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        name, { name = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.headlineSmall.copy(
                            color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Start,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = closing) { Text("Done") }
                }
                Text(
                    "Tap the name to rename. Hold an app for more.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Bob.Space.md))
                LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.heightIn(max = 460.dp)) {
                    items(apps, key = { it.packageName }) { app ->
                        val i = folder.apps.indexOf(app.packageName)
                        AppTile(
                            app,
                            AppActions(
                                open = { a, snap -> actions.open(a, snap); onClose() },
                                toggleFavorite = actions.toggleFavorite,
                                toggleDock = actions.toggleDock,
                                info = actions.info,
                                uninstall = actions.uninstall,
                                isFavorite = actions.isFavorite,
                                isDocked = actions.isDocked,
                            ),
                            Bob.Size.appIcon,
                            onWallpaper = false,
                            extra = buildList {
                                add("Take out of folder" to { onTakeOut(app.packageName) })
                                if (i > 0) add("Move earlier" to { onMove(app.packageName, -1) })
                                if (i < folder.apps.lastIndex) add("Move later" to { onMove(app.packageName, 1) })
                            },
                        )
                    }
                }
            }
        }
    }
}
