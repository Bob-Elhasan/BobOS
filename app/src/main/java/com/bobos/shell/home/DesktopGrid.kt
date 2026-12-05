package com.bobos.shell.home

import android.appwidget.AppWidgetProviderInfo
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.viewinterop.AndroidView
import com.bobos.shell.core.AppEntry
import com.bobos.shell.ui.Bob
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The desktop: pages of a grid holding app icons and widgets, anywhere you put
 * them. Hold an icon for its menu, or hold and drag to move it (off the side of
 * the page to move it to the next one). Hold a widget or empty space to edit:
 * every widget then shows move, resize and remove.
 */
@Composable
fun DesktopPages(
    items: List<DesktopItem>,
    look: DesktopLook,
    apps: List<AppEntry>,
    actions: AppActions,
    host: BobWidgetHost,
    editing: Boolean,
    pager: PagerState,
    onItems: (List<DesktopItem>) -> Unit,
    onEdit: () -> Unit,
    onRemoveWidget: (DesktopItem.Widget) -> Unit,
    onEmptyTap: () -> Unit,
    onDoubleTap: () -> Unit,
    onGesture: (DesktopGesture) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val byPkg = remember(apps) { apps.associateBy { it.packageName } }
    val view = androidx.compose.ui.platform.LocalView.current
    val context = LocalContext.current

    // The wallpaper slides a little as you change pages.
    androidx.compose.runtime.LaunchedEffect(look.wallpaperScroll, pager.pageCount) {
        val wm = android.app.WallpaperManager.getInstance(context)
        val n = pager.pageCount
        androidx.compose.runtime.snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }.collect { pos ->
            val token = view.windowToken ?: return@collect
            runCatching {
                if (look.wallpaperScroll && n > 1) {
                    wm.setWallpaperOffsetSteps(1f / (n - 1), 0f)
                    wm.setWallpaperOffsets(token, (pos / (n - 1)).coerceIn(0f, 1f), 0.5f)
                } else {
                    wm.setWallpaperOffsetSteps(0f, 0f)
                    wm.setWallpaperOffsets(token, 0.5f, 0.5f)
                }
            }
        }
    }

    HorizontalPager(
        state = pager,
        modifier = modifier.pointerInput(look.pinch, look.twoFingerUp, look.twoFingerDown) {
            multiFingerGestures(onPinch = { onGesture(look.pinch) }, onTwoFinger = { up -> onGesture(if (up) look.twoFingerUp else look.twoFingerDown) })
        },
        beyondViewportPageCount = 1,
        key = { it },
    ) { page ->
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                // How far this page is from the centre: 0 = showing, ±1 = one page off.
                val off = (pager.currentPage - page) + pager.currentPageOffsetFraction
                pageEffect(look.pageEffect, off.coerceIn(-1f, 1f))
            },
        ) {
        DesktopPage(
            page = page,
            items = items,
            look = look,
            byPkg = byPkg,
            actions = actions,
            host = host,
            editing = editing,
            pageCount = pager.pageCount,
            onItems = onItems,
            onEdit = onEdit,
            onRemoveWidget = onRemoveWidget,
            onEmptyTap = onEmptyTap,
            onDoubleTap = onDoubleTap,
            pager = pager,
        )
        }
    }
}

/** Transforms a page [off] pages from the centre (-1..1) for the chosen effect. */
private fun androidx.compose.ui.graphics.GraphicsLayerScope.pageEffect(effect: PageEffect, off: Float) {
    val a = abs(off)
    when (effect) {
        PageEffect.SLIDE -> Unit
        PageEffect.CUBE -> {
            cameraDistance = 12f * density
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (off > 0) 1f else 0f, 0.5f)
            rotationY = -90f * off
        }
        PageEffect.STACK -> if (off > 0) {
            // The page leaving to the left stays put and shrinks under the next one.
            translationX = size.width * off
            val s = 1f - 0.2f * a
            scaleX = s
            scaleY = s
            alpha = 1f - a
        }
        PageEffect.ZOOM -> {
            val s = 1f - 0.25f * a
            scaleX = s
            scaleY = s
            alpha = 1f - 0.5f * a
        }
        PageEffect.FADE -> {
            translationX = size.width * off
            alpha = 1f - a
        }
        PageEffect.TILT -> {
            cameraDistance = 12f * density
            rotationY = -25f * off
            val s = 1f - 0.1f * a
            scaleX = s
            scaleY = s
        }
    }
}

/**
 * Pinch in and two-finger swipes on the desktop. One finger is left alone for
 * paging, taps and dragging icons; only a second finger starts these.
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.multiFingerGestures(
    onPinch: () -> Unit,
    onTwoFinger: (up: Boolean) -> Unit,
) {
    val threshold = 72.dp.toPx()
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
        var startSpan = 0f
        var startY = 0f
        var fired = false
        while (true) {
            val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            val down = e.changes.filter { it.pressed }
            if (down.isEmpty()) break
            if (down.size < 2 || fired) continue
            val a = down[0].position
            val b = down[1].position
            val span = (a - b).getDistance()
            val y = (a.y + b.y) / 2
            if (startSpan == 0f) {
                startSpan = span
                startY = y
                continue
            }
            when {
                span < startSpan * 0.65f -> { fired = true; onPinch() }
                abs(y - startY) > threshold && abs(span - startSpan) < threshold -> { fired = true; onTwoFinger(y < startY) }
            }
            if (fired) e.changes.forEach { it.consume() }
        }
    }
}

@Composable
private fun DesktopPage(
    page: Int,
    items: List<DesktopItem>,
    look: DesktopLook,
    byPkg: Map<String, AppEntry>,
    actions: AppActions,
    host: BobWidgetHost,
    editing: Boolean,
    pageCount: Int,
    onItems: (List<DesktopItem>) -> Unit,
    onEdit: () -> Unit,
    onRemoveWidget: (DesktopItem.Widget) -> Unit,
    onEmptyTap: () -> Unit,
    onDoubleTap: () -> Unit,
    pager: PagerState,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val onPage = items.filter { it.page == page }
    val gridColor = Bob.Wallpaper.textDim
    var openFolder by remember { mutableStateOf<String?>(null) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cellW = maxWidth / look.columns
        val cellH = maxHeight / look.rows
        val cellWpx = with(density) { cellW.toPx() }
        val cellHpx = with(density) { cellH.toPx() }

        fun hit(o: Offset): Boolean = onPage.any { i ->
            o.x >= i.col * cellWpx && o.x < (i.col + i.w) * cellWpx && o.y >= i.row * cellHpx && o.y < (i.row + i.h) * cellHpx
        }

        /** Drops [item] dragged by (dx, dy): to a free cell, a swap with another icon, or the next/previous page. */
        fun drop(item: DesktopItem, dx: Float, dy: Float) {
            val x = item.col * cellWpx + dx
            val fx = x / cellWpx
            val fy = (item.row * cellHpx + dy) / cellHpx
            var col = fx.roundToInt()
            var row = fy.roundToInt().coerceIn(0, look.rows - item.h)
            // Let go near the middle of another icon: folder. Near its edge: swap.
            val centered = abs(fx - fx.roundToInt()) < 0.3f && abs(fy - fy.roundToInt()) < 0.3f
            var target = page
            val widthPx = cellWpx * look.columns
            when {
                x < -cellWpx / 2 && page > 0 -> { target = page - 1; col = look.columns - item.w }
                x + item.w * cellWpx > widthPx + cellWpx / 2 && page < DesktopStore.MAX_PAGES - 1 -> { target = page + 1; col = 0 }
            }
            col = col.coerceIn(0, look.columns - item.w)
            val others = items.filter { it.key != item.key }
            var moved = item.moved(target, col, row)
            val clash = others.filter { it.overlaps(moved) }
            val one = clash.singleOrNull()
            val result = when {
                clash.isEmpty() -> others + moved
                item is DesktopItem.App && one is DesktopItem.App && target == page && centered -> Folders.make(items, item, one)
                item is DesktopItem.App && one is DesktopItem.Folder && target == page && centered -> Folders.add(items, item, one)
                // Two icons (or an icon and a folder): swap them.
                item.w == 1 && item.h == 1 && one != null && one.w == 1 && one.h == 1 && target == page ->
                    others.map { if (it.key == one.key) it.moved(item.page, item.col, item.row) else it } + moved
                target != page -> {
                    // Next page is busy there: first free spot on it instead.
                    val spot = DesktopStore.firstFree(others, look, item.w, item.h, target) ?: return
                    moved = item.moved(spot.first, spot.second, spot.third)
                    others + moved
                }
                else -> return
            }
            onItems(result)
            if (moved.page != page) scope.launch { pager.animateScrollToPage(moved.page) }
        }

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(onPage, cellWpx, cellHpx) {
                    detectTapGestures(
                        onLongPress = { if (!hit(it)) onEdit() },
                        onDoubleTap = { if (!hit(it)) onDoubleTap() },
                        onTap = { if (!hit(it)) onEmptyTap() },
                    )
                },
        ) {
            if (editing) {
                // Faint cell grid while editing, so you can see where things will land.
                Canvas(Modifier.fillMaxSize()) {
                    val dot = 2.dp.toPx()
                    for (c in 0..look.columns) for (r in 0..look.rows) {
                        drawCircle(gridColor.copy(alpha = 0.45f), dot, Offset(c * cellWpx, r * cellHpx))
                    }
                }
            }
            onPage.forEach { item ->
                key(item.key) {
                    when (item) {
                        is DesktopItem.App -> {
                            val app = byPkg[item.pkg]
                            if (app != null) {
                                DesktopIcon(
                                    app = app, item = item, look = look, actions = actions,
                                    cellW = cellW, cellH = cellH, locked = look.locked, page = page, pageCount = pageCount,
                                    onDrop = { dx, dy -> drop(item, dx, dy) },
                                    onMovePage = { to ->
                                        val spot = DesktopStore.firstFree(items.filter { it.key != item.key }, look, 1, 1, to)
                                        if (spot != null) {
                                            onItems(items.map { if (it.key == item.key) item.moved(spot.first, spot.second, spot.third) else it })
                                            scope.launch { pager.animateScrollToPage(spot.first) }
                                        }
                                    },
                                )
                            }
                        }
                        is DesktopItem.Folder -> {
                            val inside = item.apps.mapNotNull { byPkg[it] }
                            if (inside.isNotEmpty()) {
                                DesktopFolder(
                                    folder = item, apps = inside, look = look, cellW = cellW, cellH = cellH,
                                    locked = look.locked, page = page,
                                    onOpen = { openFolder = item.id },
                                    onDrop = { dx, dy -> drop(item, dx, dy) },
                                    onMovePage = { to ->
                                        val spot = DesktopStore.firstFree(items.filter { it.key != item.key }, look, 1, 1, to)
                                        if (spot != null) {
                                            onItems(items.map { if (it.key == item.key) item.moved(spot.first, spot.second, spot.third) else it })
                                            scope.launch { pager.animateScrollToPage(spot.first) }
                                        }
                                    },
                                    onUngroup = { onItems(Folders.ungroup(items, item, look)) },
                                    onRemove = { onItems(items.filter { it.key != item.key }) },
                                )
                            }
                        }
                        is DesktopItem.Widget -> DesktopWidget(
                            item = item, host = host, cellW = cellW, cellH = cellH, cellWpx = cellWpx, cellHpx = cellHpx,
                            look = look, editing = editing,
                            onEdit = onEdit,
                            onMove = { dx, dy -> drop(item, dx, dy) },
                            onResize = { w, h ->
                                val resized = item.copy(w = w, h = h)
                                if (items.none { it.key != item.key && it.overlaps(resized) }) {
                                    onItems(items.map { if (it.key == item.key) resized else it })
                                }
                            },
                            onRemove = { onRemoveWidget(item) },
                        )
                    }
                }
            }
        }
        val folder = onPage.firstOrNull { it is DesktopItem.Folder && it.id == openFolder } as DesktopItem.Folder?
        if (folder != null) {
            FolderPopup(
                folder = folder,
                apps = folder.apps.mapNotNull { byPkg[it] },
                actions = actions,
                onRename = { n -> onItems(items.map { if (it.key == folder.key) folder.copy(name = n) else it }) },
                onTakeOut = { pkg ->
                    val after = Folders.takeOut(items, folder, pkg, look)
                    onItems(after)
                    if (after.none { it.key == folder.key }) openFolder = null
                },
                onMove = { pkg, by ->
                    val l = folder.apps.toMutableList()
                    val i = l.indexOf(pkg)
                    val j = (i + by).coerceIn(0, l.lastIndex)
                    l.removeAt(i)
                    l.add(j, pkg)
                    onItems(items.map { if (it.key == folder.key) folder.copy(apps = l) else it })
                },
                onClose = { openFolder = null },
            )
        }
    }
}

/** One app icon on the grid. */
@Composable
private fun DesktopIcon(
    app: AppEntry,
    item: DesktopItem.App,
    look: DesktopLook,
    actions: AppActions,
    cellW: Dp,
    cellH: Dp,
    locked: Boolean,
    page: Int,
    pageCount: Int,
    onDrop: (Float, Float) -> Unit,
    onMovePage: (Int) -> Unit,
) {
    val context = LocalContext.current
    val slop = LocalViewConfiguration.current.touchSlop
    var menu by remember { mutableStateOf(false) }
    var dx by remember { mutableFloatStateOf(0f) }
    var dy by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val iconSize = min(cellW, if (look.labels) cellH * 0.66f else cellH) * (look.iconPercent / 100f)
    val icon = remember(app.packageName, AppCatalog.version.intValue) { AppCatalog.icon(context, app.packageName) }
    val iconLook = remember(AppCatalog.version.intValue) { IconLookStore.get(context) }
    val swipeTo = remember(app.packageName, AppCatalog.version.intValue) { AppOverrides.swipeUp(context, app.packageName) }
    val swipeSlop = with(LocalDensity.current) { 48.dp.toPx() }

    Box(
        Modifier
            .offset(cellW * item.col, cellH * item.row)
            .then(
                if (swipeTo == null) Modifier else Modifier.pointerInput(swipeTo) {
                    // Swipe up on this icon opens the app chosen in Edit.
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onVerticalDrag = { change, amount -> total += amount; change.consume() },
                        onDragEnd = { if (total < -swipeSlop) AppCatalog.find(context, swipeTo)?.let { actions.open(it, null) } },
                    )
                },
            )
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
            .pointerInput(app.packageName) {
                // Right mouse button or pen button: the menu.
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
            .pointerInput(app.packageName, locked) {
                detectTapGestures(onTap = { actions.open(app, null) }, onLongPress = { })
            }
            .pointerInput(app.packageName, locked, item) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        menu = true
                        dragging = false
                    },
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
                if (icon != null) Image(icon.asImageBitmap(), app.label, Modifier.size(iconSize))
                else Box(Modifier.size(iconSize).clip(Bob.Shape.md).background(MaterialTheme.colorScheme.surfaceContainerHighest))
                IconBadge(app.packageName, iconLook.badges, iconSize, Modifier.align(Alignment.TopEnd))
            }
            if (look.labels) {
                Spacer(Modifier.height(Bob.Space.xs))
                AppLabel(app.label, iconLook, onWallpaper = true, modifier = Modifier.padding(horizontal = Bob.Space.xs))
            }
        }
        AppMenu(
            app, actions, menu, onDismiss = { menu = false },
            extra = buildList {
                if (page > 0) add("Move to page $page" to { onMovePage(page - 1) })
                if (page < DesktopStore.MAX_PAGES - 1) add("Move to page ${page + 2}" to { onMovePage(page + 1) })
            },
        )
    }
}

/** One widget on the grid. In edit mode: drag to move, corner to resize, ✕ to remove. */
@Composable
private fun DesktopWidget(
    item: DesktopItem.Widget,
    host: BobWidgetHost,
    cellW: Dp,
    cellH: Dp,
    cellWpx: Float,
    cellHpx: Float,
    look: DesktopLook,
    editing: Boolean,
    onEdit: () -> Unit,
    onMove: (Float, Float) -> Unit,
    onResize: (Int, Int) -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val info: AppWidgetProviderInfo? = remember(item.id) { widgetManager(context).getAppWidgetInfo(item.id) }
    var dx by remember { mutableFloatStateOf(0f) }
    var dy by remember { mutableFloatStateOf(0f) }
    var dw by remember { mutableFloatStateOf(0f) }
    var dh by remember { mutableFloatStateOf(0f) }
    val accent = MaterialTheme.colorScheme.primary
    val width = cellW * item.w + with(density) { dw.toDp() }
    val height = cellH * item.h + with(density) { dh.toDp() }

    Box(
        Modifier
            .offset(cellW * item.col, cellH * item.row)
            .graphicsLayer {
                translationX = dx
                translationY = dy
            }
            .size(width, height)
            .padding(Bob.Space.xs),
    ) {
        if (info == null) {
            // Its app is gone: say so, and let a tap clear it.
            Column(
                Modifier.fillMaxSize().clip(Bob.Shape.lg).background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable(role = Role.Button, onClick = onRemove).padding(Bob.Space.md),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("Widget unavailable", style = MaterialTheme.typography.titleSmall)
                Text("Its app was removed. Tap to clear.", style = MaterialTheme.typography.bodySmall)
            }
            return@Box
        }
        AndroidView(
            factory = { ctx ->
                host.createView(ctx, item.id, info).also { v -> (v as? BobWidgetHostView)?.onLongPress = onEdit }
            },
            update = { v -> v.applySize((cellW * item.w).value.toInt(), (cellH * item.h).value.toInt()) },
            modifier = Modifier.fillMaxSize().clip(Bob.Shape.lg),
        )
        if (editing && !look.locked) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(Bob.Shape.lg)
                    .background(accent.copy(alpha = 0.12f))
                    .border(Bob.Space.xxs, accent, Bob.Shape.lg)
                    .pointerInput(item) {
                        detectDragGestures(
                            onDragEnd = {
                                onMove(dx, dy)
                                dx = 0f
                                dy = 0f
                            },
                            onDragCancel = { dx = 0f; dy = 0f },
                        ) { change, drag ->
                            change.consume()
                            dx += drag.x
                            dy += drag.y
                        }
                    },
            )
            Box(
                Modifier.align(Alignment.TopStart).offset(-Bob.Space.md, -Bob.Space.md).size(Bob.Size.touch).clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(Bob.Size.iconLarge).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .border(Bob.Size.stroke, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Close, "Remove widget", Modifier.size(Bob.Size.iconSmall)) }
            }
            Box(
                Modifier.align(Alignment.BottomEnd).offset(Bob.Space.md, Bob.Space.md).size(Bob.Size.touch)
                    .pointerInput(item) {
                        detectDragGestures(
                            onDragEnd = {
                                val nw = (item.w + dw / cellWpx).roundToInt().coerceIn(1, look.columns - item.col)
                                val nh = (item.h + dh / cellHpx).roundToInt().coerceIn(1, look.rows - item.row)
                                dw = 0f
                                dh = 0f
                                onResize(nw, nh)
                            },
                            onDragCancel = { dw = 0f; dh = 0f },
                        ) { change, drag ->
                            change.consume()
                            dw += drag.x
                            dh += drag.y
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(Bob.Size.iconLarge).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.OpenInFull, "Resize widget", Modifier.size(Bob.Size.iconSmall), tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
    }
}

/** Page dots under the grid. */
@Composable
fun PageDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    if (count <= 1) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Bob.Space.sm), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            Box(
                Modifier
                    .size(if (i == current) Bob.Space.sm else Bob.Space.xs + Bob.Space.xxs)
                    .clip(CircleShape)
                    .background(if (i == current) Bob.Wallpaper.text else Bob.Wallpaper.textDim),
            )
        }
    }
}
