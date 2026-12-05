package com.bobos.shell.shell

import android.app.ActivityManager
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AlignHorizontalLeft
import androidx.compose.material.icons.filled.AlignHorizontalRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.graphics.scale
import com.bobos.shell.home.AppCatalog
import com.bobos.shell.core.AppEntry
import com.bobos.shell.core.Snap
import com.bobos.shell.core.WindowLauncher
import com.bobos.shell.ui.BobGlass
import kotlin.math.abs
import kotlin.math.roundToInt

/** One window in the overview. */
private data class OvWindow(
    val app: AppEntry,
    val task: TaskWindow?,
    /** Where the window really is on screen (px). */
    val real: RectF,
    /** On screen when the overview opened, so it zooms out from its real place. */
    val shown: Boolean,
    val thumb: Bitmap?,
)

/**
 * Bob OS overview, modelled on macOS Mission Control: every window on the
 * current desktop zooms out into a tidy, same-scale layout, with the Desktops
 * bar along the top.
 *
 * - Tap a window to go to it; swipe it up to close it; long-press and drag it
 *   onto a desktop (or onto +) to move it there.
 * - Tap a desktop to switch to it; + adds one; hover or long-press shows its ×.
 * - Keys: arrows move, Enter opens, Delete closes, [ ] snap, Ctrl+←/→ or 1–9
 *   switch desktops, Esc leaves. Alt+Tab cycles while Alt is held.
 */
class AppSwitcher(private val service: BobShellService) {

    private val wm = service.getSystemService(WindowManager::class.java)
    private var view: ComposeView? = null
    private var host: ComposeOverlayHost? = null
    private var loading = false
    private var generation = 0

    val isShowing get() = view != null || loading

    // State the service can change while the overview is up (Alt+Tab).
    private val windows = mutableStateListOf<OvWindow>()
    private val others = mutableStateListOf<AppEntry>()
    private var selected by mutableIntStateOf(0)
    private var closing by mutableStateOf(false)
    private var desktopsVersion by mutableIntStateOf(0)
    private var screenShot: Bitmap? = null

    /** Alt+Tab mode: releasing Alt opens the selected window. */
    var cycling = false
        private set
    private var pendingSteps = 0
    private var commitWhenReady = false
    private var afterClose: (() -> Unit)? = null

    /** A window was moved to another desktop, so this one must be re-applied on close. */
    private var reapply = false

    fun toggle() = if (isShowing) dismiss() else show()

    /** Opens the overview. [cycle]: Alt+Tab mode, starting on the previous window. */
    fun show(cycle: Boolean = false, backwards: Boolean = false) {
        if (isShowing) return
        loading = true
        cycling = cycle
        commitWhenReady = false
        pendingSteps = if (cycle) (if (backwards) -1 else 1) else 0
        reapply = false
        var shot: Bitmap? = null
        var tasks: List<TaskWindow>? = null
        var parts = 0
        val power = Privileged.ready
        val needed = if (power) 2 else 1
        val gen = ++generation
        var built = false
        val finish = {
            if (!built && gen == generation) {
                built = true
                build(shot, tasks)
            }
        }
        val ready = {
            parts++
            if (parts >= needed) finish()
        }
        Thumbnails.captureScreen(service) { shot = it; ready() }
        if (power) Windows.list { tasks = it; ready() }
        // Never sit on "loading": show what we have if a helper is slow.
        android.os.Handler(service.mainLooper).postDelayed({ finish() }, 1500)
    }

    /** Alt+Tab pressed again while the overview is up. */
    fun step(delta: Int) {
        if (view == null) {
            pendingSteps += delta
            return
        }
        if (windows.isEmpty()) return
        selected = Math.floorMod(selected + delta, windows.size)
    }

    /** Alt released: open the selected window. */
    fun commit() {
        if (view == null) {
            commitWhenReady = true
            return
        }
        cycling = false
        windows.getOrNull(selected)?.let { open(it, null) } ?: dismiss()
    }

    private fun screen(): RectF = RectF(wm.currentWindowMetrics.bounds)

    private fun crop(shot: Bitmap, r: RectF, screen: RectF): Bitmap? = runCatching {
        val f = shot.width / screen.width()
        val l = (r.left * f).toInt().coerceIn(0, shot.width - 1)
        val t = (r.top * f).toInt().coerceIn(0, shot.height - 1)
        val rr = (r.right * f).toInt().coerceIn(l + 1, shot.width)
        val b = (r.bottom * f).toInt().coerceIn(t + 1, shot.height)
        Bitmap.createBitmap(shot, l, t, rr - l, b - t)
    }.getOrNull()

    private fun build(shot: Bitmap?, tasks: List<TaskWindow>?) {
        val c = service
        val full = screen()
        screenShot = shot
        val list = ArrayList<OvWindow>()
        val desk = Desktops.current
        val front = service.foregroundPkg
        if (tasks != null) {
            Desktops.sync(c, tasks)
            val mine = Desktops.packagesOn(c, desk).toSet()
            val live = tasks.filter { it.packageName != c.packageName && RecentApps.isLaunchable(c, it.packageName) }
                .distinctBy { it.packageName }
            live.filter { it.packageName in mine }.forEach { t ->
                val app = AppCatalog.find(c, t.packageName) ?: return@forEach
                // Only the part that is on screen (windows can hang off an edge).
                val r = if (t.bounds.isEmpty) RectF(full) else RectF(t.bounds).also { if (!it.intersect(full)) it.set(full) }
                val thumb = if (t.visible && shot != null) crop(shot, r, full) else Thumbnails.get(t.packageName)
                if (t.visible && thumb != null) Thumbnails.put(t.packageName, thumb)
                list += OvWindow(app, t, r, t.visible, thumb)
            }
        } else {
            val pkgs = Desktops.packagesOn(c, desk).reversed().ifEmpty {
                RecentApps.forDock(c, emptySet(), limit = 9).map { it.packageName }
            }
            pkgs.forEach { p ->
                val app = AppCatalog.find(c, p) ?: return@forEach
                val isFront = p == front
                val thumb = if (isFront && shot != null) crop(shot, full, full)?.also { Thumbnails.put(p, it) } else Thumbnails.get(p)
                list += OvWindow(app, null, RectF(full), isFront, thumb)
            }
            list.sortByDescending { it.app.packageName == front }
        }
        shot?.let { Desktops.all(c).getOrNull(desk)?.let { d -> Desktops.setThumb(d.id, it.scale(480, (480 * it.height / it.width.toFloat()).toInt())) } }

        val inWindows = list.map { it.app.packageName }.toSet()
        val elsewhere = Desktops.all(c).flatMapIndexed { i, d -> if (i == desk) emptyList() else d.windows.map { it.pkg } }.toSet()
        others.clear()
        others += RecentApps.forDock(c, inWindows + elsewhere, limit = 10)
        windows.clear()
        windows += list
        selected = if (windows.isEmpty()) 0 else Math.floorMod(pendingSteps, windows.size)
        pendingSteps = 0
        closing = false
        attach()
        loading = false
        if (commitWhenReady) commit()
    }

    private fun attach() {
        val h = ComposeOverlayHost()
        val v = ComposeView(service)
        h.attach(v)
        v.setContent { com.bobos.shell.ui.BobTheme { OverviewUi() } }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        if (BobGlass.crossWindowBlurEnabled(service)) {
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            lp.blurBehindRadius = (40 * service.resources.displayMetrics.density).toInt()
        }
        view = v
        host = h
        runCatching { wm.addView(v, lp) }.onFailure { hide() }
    }

    /** Removes the overview right away, no animation. */
    fun hide() {
        generation++
        view?.let { runCatching { wm.removeView(it) } }
        host?.destroy()
        view = null
        host = null
        loading = false
        cycling = false
        screenShot = null
    }

    /** Zooms back out of the overview, then runs [then]. */
    private fun dismiss(then: (() -> Unit)? = null) {
        if (view == null) {
            hide()
            then?.invoke()
            return
        }
        val redo = reapply
        afterClose = {
            // A window was moved to another desktop: re-show this one without it first.
            if (redo) Desktops.switchTo(service, Desktops.current, force = true, onDone = then) else then?.invoke()
        }
        closing = true
    }

    private fun finishClose() {
        val run = afterClose
        afterClose = null
        hide()
        run?.invoke()
    }

    private fun open(w: OvWindow, snap: Snap?) {
        val isFront = windows.firstOrNull() == w && w.shown
        dismiss {
            when {
                snap != null && w.task != null && Privileged.ready -> {
                    WindowLauncher.launchNormal(service, w.app)
                    Windows.resize(w.task.taskId, WindowLauncher.boundsFor(service, snap))
                }
                snap != null -> WindowLauncher.launchSnapped(service, w.app, snap)
                isFront && !reapply -> Unit
                else -> WindowLauncher.launchNormal(service, w.app)
            }
        }
    }

    private fun closeWindow(w: OvWindow) {
        w.task?.let { Windows.close(it) }
        RecentApps.forget(service, w.app.packageName)
        Thumbnails.forget(w.app.packageName)
        Desktops.forget(service, w.app.packageName)
        runCatching { service.getSystemService(ActivityManager::class.java).killBackgroundProcesses(w.app.packageName) }
        windows.remove(w)
        selected = selected.coerceAtMost((windows.size - 1).coerceAtLeast(0))
    }

    private fun switchDesktop(i: Int) {
        if (i !in 0 until Desktops.count(service)) return
        val again = reapply && i == Desktops.current
        reapply = false
        dismiss { Desktops.switchTo(service, i, force = again) }
    }

    private fun moveToDesktop(w: OvWindow, target: Int) {
        val to = if (target == -1) Desktops.add(service) else target
        if (to == Desktops.current) return
        Desktops.move(service, w.app.packageName, to)
        windows.remove(w)
        selected = selected.coerceAtMost((windows.size - 1).coerceAtLeast(0))
        reapply = true
        desktopsVersion++
    }

    /** Nearest window in a direction, for the arrow keys. */
    private fun neighbour(targets: List<RectF>, from: Int, dx: Int, dy: Int): Int {
        val a = targets.getOrNull(from) ?: return from
        var best = from
        var bestScore = Float.MAX_VALUE
        targets.forEachIndexed { i, r ->
            if (i == from) return@forEachIndexed
            val vx = r.centerX() - a.centerX()
            val vy = r.centerY() - a.centerY()
            val along = vx * dx + vy * dy
            if (along <= 1f) return@forEachIndexed
            val across = abs(vx * dy) + abs(vy * dx)
            val score = along + across * 2
            if (score < bestScore) {
                bestScore = score
                best = i
            }
        }
        return best
    }

    // ------------------------------------------------------------------ UI

    @Composable
    private fun OverviewUi() {
        val density = LocalDensity.current
        val progress = remember { Animatable(0f) }
        val focus = remember { FocusRequester() }
        val blur = BobGlass.crossWindowBlurEnabled(service)
        val tileBounds = remember { mutableStateMapOf<Int, Rect>() }
        var dragging by remember { mutableStateOf<OvWindow?>(null) }
        var dragOffset by remember { mutableStateOf(Offset.Zero) }
        var dropTarget by remember { mutableStateOf<Int?>(null) }

        LaunchedEffect(Unit) {
            runCatching { focus.requestFocus() }
            progress.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 420f))
        }
        LaunchedEffect(closing) {
            if (closing) {
                progress.animateTo(0f, spring(dampingRatio = 1f, stiffness = 650f))
                finishClose()
            }
        }

        val p = progress.value
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = (if (blur) 0.42f else 0.82f) * p))
                .focusRequester(focus)
                .focusable(),
        ) {
            val wPx = constraints.maxWidth.toFloat()
            val hPx = constraints.maxHeight.toFloat()
            val desktops = remember(desktopsVersion) { Desktops.all(service) }
            val current = Desktops.current
            val tileW = with(density) { 168.dp.toPx() }
            val tileH = tileW * hPx / wPx
            val barBottom = with(density) { 18.dp.toPx() + 22.dp.toPx() + 28.dp.toPx() } + tileH
            val bottomPad = with(density) { (if (others.isEmpty()) 32.dp else 112.dp).toPx() }
            val side = with(density) { 56.dp.toPx() }
            val area = RectF(side, barBottom, wPx - side, hPx - bottomPad)
            val gap = with(density) { 28.dp.toPx() }
            val label = with(density) { 40.dp.toPx() }
            val targets = remember(windows.toList(), wPx, hPx, others.isEmpty()) {
                Expose.layout(windows.map { it.real }, area, gap, label)
            }

            Box(
                Modifier
                    .fillMaxSize()
                    .onKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                        val digit = e.nativeKeyEvent.keyCode - android.view.KeyEvent.KEYCODE_1
                        when {
                            e.key == Key.Escape || e.key == Key.Back -> dismiss()
                            e.key == Key.Tab -> step(if (e.isShiftPressed) -1 else 1)
                            e.isCtrlPressed && e.key == Key.DirectionLeft -> switchDesktop(current - 1)
                            e.isCtrlPressed && e.key == Key.DirectionRight -> switchDesktop(current + 1)
                            e.key == Key.DirectionLeft -> selected = neighbour(targets, selected, -1, 0)
                            e.key == Key.DirectionRight -> selected = neighbour(targets, selected, 1, 0)
                            e.key == Key.DirectionUp -> selected = neighbour(targets, selected, 0, -1)
                            e.key == Key.DirectionDown -> selected = neighbour(targets, selected, 0, 1)
                            e.key == Key.Enter || e.key == Key.NumPadEnter || e.key == Key.Spacebar ->
                                windows.getOrNull(selected)?.let { open(it, null) }
                            e.key == Key.Delete || e.key == Key.Backspace -> windows.getOrNull(selected)?.let { closeWindow(it) }
                            e.key == Key.LeftBracket -> windows.getOrNull(selected)?.let { open(it, Snap.LEFT) }
                            e.key == Key.RightBracket -> windows.getOrNull(selected)?.let { open(it, Snap.RIGHT) }
                            digit in 0..8 && digit < desktops.size -> switchDesktop(digit)
                            else -> return@onKeyEvent false
                        }
                        true
                    }
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { dismiss() },
            ) {
                // Desktops bar.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 22.dp)
                        .graphicsLayer {
                            alpha = p
                            translationY = (1f - p) * -60f
                        },
                ) {
                    desktops.forEachIndexed { i, d ->
                        DesktopTile(
                            index = i,
                            desktop = d,
                            current = i == current,
                            highlighted = dropTarget == i,
                            canClose = desktops.size > 1,
                            widthDp = 168f,
                            aspect = hPx / wPx,
                            screen = RectF(0f, 0f, wPx, hPx),
                            onBounds = { tileBounds[i] = it },
                            onOpen = { switchDesktop(i) },
                            onClose = {
                                Desktops.remove(service, i)
                                tileBounds.clear()
                                desktopsVersion++
                            },
                        )
                    }
                    AddTile(
                        widthDp = 168f,
                        aspect = hPx / wPx,
                        highlighted = dropTarget == -1,
                        onBounds = { tileBounds[-1] = it },
                    ) {
                        val i = Desktops.add(service)
                        desktopsVersion++
                        switchDesktop(i)
                    }
                }

                if (windows.isEmpty() && p > 0.5f) {
                    Text(
                        "No windows on Desktop ${current + 1}",
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 18.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                // Windows.
                windows.forEachIndexed { i, w ->
                    val target = targets.getOrNull(i) ?: return@forEachIndexed
                    val isDragging = dragging == w
                    WindowCard(
                        w = w,
                        target = target,
                        progress = p,
                        selected = i == selected && !isDragging,
                        cyclingNow = cycling,
                        dragOffset = if (isDragging) dragOffset else Offset.Zero,
                        onHover = { selected = i },
                        onOpen = { open(w, null) },
                        onSnap = { open(w, it) },
                        onClose = { closeWindow(w) },
                        onDragStart = {
                            dragging = w
                            dragOffset = Offset.Zero
                        },
                        onDrag = { delta ->
                            dragOffset += delta
                            val at = Offset(target.centerX() + dragOffset.x, target.centerY() + dragOffset.y)
                            dropTarget = tileBounds.entries.firstOrNull { (_, r) -> r.contains(at.x.toInt(), at.y.toInt()) }?.key
                        },
                        onDragEnd = {
                            dropTarget?.let { moveToDesktop(w, it) }
                            dragging = null
                            dropTarget = null
                            dragOffset = Offset.Zero
                        },
                    )
                }

                // Other recent apps, not open on this desktop.
                if (others.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 24.dp)
                            .graphicsLayer {
                                alpha = p
                                translationY = (1f - p) * 60f
                            }
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                    ) {
                        Text("Recent", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        others.forEach { app ->
                            AppCatalog.icon(service, app.packageName)?.let { bmp ->
                                Image(
                                    bmp.asImageBitmap(),
                                    app.label,
                                    Modifier
                                        .size(44.dp)
                                        .clickable { dismiss { WindowLauncher.launchNormal(service, app) } },
                                )
                            }
                        }
                    }
                }

                // Close all on this desktop.
                if (windows.isNotEmpty() && !cycling) {
                    Text(
                        "Close all",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 24.dp, end = 24.dp)
                            .graphicsLayer { alpha = p }
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.14f))
                            .clickable {
                                windows.toList().forEach { closeWindow(it) }
                                dismiss()
                            }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                    )
                }
            }
        }
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    @Composable
    private fun WindowCard(
        w: OvWindow,
        target: RectF,
        progress: Float,
        selected: Boolean,
        cyclingNow: Boolean,
        dragOffset: Offset,
        onHover: () -> Unit,
        onOpen: () -> Unit,
        onSnap: (Snap) -> Unit,
        onClose: () -> Unit,
        onDragStart: () -> Unit,
        onDrag: (Offset) -> Unit,
        onDragEnd: () -> Unit,
    ) {
        val density = LocalDensity.current
        val hover = remember { MutableInteractionSource() }
        val hovered by hover.collectIsHoveredAsState()
        LaunchedEffect(hovered) { if (hovered) onHover() }
        var swipe by remember { mutableFloatStateOf(0f) }
        var justDragged by remember { mutableStateOf(false) }

        // Hidden windows fade in from slightly smaller; shown ones fly from their real place.
        val start = if (w.shown) w.real else RectF(target).apply { inset(width() * 0.06f, height() * 0.06f) }
        val l = lerp(start.left, target.left, progress) + dragOffset.x
        val t = lerp(start.top, target.top, progress) + dragOffset.y + swipe
        val wd = lerp(start.width(), target.width(), progress)
        val ht = lerp(start.height(), target.height(), progress)
        val dragging = dragOffset != Offset.Zero
        val radius = (12f * progress).dp
        val shape = RoundedCornerShape(radius)

        Box(
            Modifier
                .zIndex(if (dragging) 10f else if (selected) 2f else 1f)
                .offset { IntOffset(l.roundToInt(), t.roundToInt()) }
                .size(with(density) { wd.toDp() }, with(density) { (ht + 40.dp.toPx() * progress).toDp() })
                .graphicsLayer {
                    alpha = (if (w.shown) 1f else progress) * (1f + swipe / 700f).coerceIn(0.15f, 1f)
                    val s = if (dragging) 0.55f else 1f
                    scaleX = s
                    scaleY = s
                },
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(with(density) { ht.toDp() })
                    .shadow((14f * progress).dp, shape, clip = false)
                    .clip(shape)
                    .background(Color(0xFF1E2128))
                    .border(
                        if (selected) 3.dp else 0.5.dp,
                        if (selected) Color(BobGlass.ACCENT) else Color.White.copy(alpha = 0.12f * progress),
                        shape,
                    )
                    .hoverable(hover)
                    .pointerInput(w.app.packageName) {
                        detectVerticalDragGestures(
                            onDragEnd = { if (swipe < -150f) onClose() else swipe = 0f },
                            onDragCancel = { swipe = 0f },
                        ) { _, amount -> swipe = (swipe + amount).coerceAtMost(30f) }
                    }
                    .pointerInput(w.app.packageName) {
                        detectTapGestures(onTap = {
                            if (justDragged) justDragged = false else onOpen()
                        })
                    }
                    .pointerInput(w.app.packageName) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                justDragged = true
                                onDragStart()
                            },
                            onDragEnd = onDragEnd,
                            onDragCancel = onDragEnd,
                        ) { change, amount ->
                            change.consume()
                            onDrag(amount)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (w.thumb != null) {
                    Image(w.thumb.asImageBitmap(), w.app.label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    AppCatalog.icon(service, w.app.packageName)?.let { Image(it.asImageBitmap(), w.app.label, Modifier.size(64.dp)) }
                }
            }

            // Name under the window, with snap buttons when it's the one in focus.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer { alpha = ((progress - 0.6f) / 0.4f).coerceIn(0f, 1f) }
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xCC1E2128))
                    .padding(start = 10.dp, end = if (selected && !cyclingNow) 4.dp else 12.dp, top = 4.dp, bottom = 4.dp),
            ) {
                AppCatalog.icon(service, w.app.packageName)?.let { Image(it.asImageBitmap(), null, Modifier.size(20.dp)) }
                Spacer(Modifier.width(7.dp))
                Text(w.app.label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (selected && !cyclingNow) {
                    Spacer(Modifier.width(4.dp))
                    MiniAction(Icons.Filled.AlignHorizontalLeft, "Snap left") { onSnap(Snap.LEFT) }
                    MiniAction(Icons.Filled.AlignHorizontalRight, "Snap right") { onSnap(Snap.RIGHT) }
                    MiniAction(Icons.Filled.OpenInNew, "Open in a window") { onSnap(Snap.CENTER) }
                }
            }

            // Close button, top-left like macOS.
            if ((selected || hovered) && progress > 0.9f && !cyclingNow && !dragging) {
                Box(
                    Modifier
                        .offset((-10).dp, (-10).dp)
                        .size(28.dp)
                        .shadow(4.dp, CircleShape)
                        .clip(CircleShape)
                        .background(Color(0xFF3A3D44))
                        .clickable(onClickLabel = "Close ${w.app.label}") { onClose() },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Close, "Close", tint = Color.White, modifier = Modifier.size(16.dp)) }
            }
        }
    }

    @Composable
    private fun MiniAction(icon: ImageVector, description: String, onClick: () -> Unit) {
        Box(
            Modifier
                .size(30.dp)
                .clip(CircleShape)
                .clickable(onClickLabel = description) { onClick() },
            contentAlignment = Alignment.Center,
        ) { Icon(icon, description, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(17.dp)) }
    }

    @Composable
    private fun DesktopTile(
        index: Int,
        desktop: Desktop,
        current: Boolean,
        highlighted: Boolean,
        canClose: Boolean,
        widthDp: Float,
        aspect: Float,
        screen: RectF,
        onBounds: (Rect) -> Unit,
        onOpen: () -> Unit,
        onClose: () -> Unit,
    ) {
        val hover = remember { MutableInteractionSource() }
        val hovered by hover.collectIsHoveredAsState()
        var showClose by remember { mutableStateOf(false) }
        val shape = RoundedCornerShape(10.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                BoxWithConstraints(
                    Modifier
                        .width(widthDp.dp)
                        .height((widthDp * aspect).dp)
                        .onGloballyPositioned { c ->
                            val b = c.boundsInRoot()
                            onBounds(Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt()))
                        }
                        .shadow(6.dp, shape)
                        .clip(shape)
                        .background(Color(0xFF2A2D35))
                        .border(
                            when {
                                highlighted -> 3.dp
                                current -> 2.dp
                                else -> 0.5.dp
                            },
                            when {
                                highlighted -> Color(BobGlass.ACCENT)
                                current -> Color.White
                                else -> Color.White.copy(alpha = 0.2f)
                            },
                            shape,
                        )
                        .hoverable(hover)
                        .pointerInput(index) {
                            detectTapGestures(onTap = { onOpen() }, onLongPress = { showClose = true })
                        },
                ) {
                    val thumb = Desktops.thumb(desktop.id)
                    if (thumb != null) {
                        Image(thumb.asImageBitmap(), "Desktop ${index + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    } else {
                        // Miniature of where the desktop's windows sit.
                        val fx = constraints.maxWidth / screen.width()
                        val fy = constraints.maxHeight / screen.height()
                        val density = LocalDensity.current
                        desktop.windows.forEach { win ->
                            val r = win.bounds?.let { RectF(it) } ?: RectF(screen)
                            Box(
                                Modifier
                                    .offset { IntOffset((r.left * fx).toInt(), (r.top * fy).toInt()) }
                                    .size(with(density) { (r.width() * fx).toDp() }, with(density) { (r.height() * fy).toDp() })
                                    .padding(1.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(Color(0xFF3B3F49)),
                                contentAlignment = Alignment.Center,
                            ) {
                                AppCatalog.icon(service, win.pkg)?.let { Image(it.asImageBitmap(), null, Modifier.size(18.dp)) }
                            }
                        }
                    }
                }
                if ((hovered || showClose) && canClose) {
                    Box(
                        Modifier
                            .offset((-8).dp, (-8).dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF3A3D44))
                            .clickable(onClickLabel = "Remove Desktop ${index + 1}") { onClose() },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Close, "Remove desktop", tint = Color.White, modifier = Modifier.size(14.dp)) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Desktop ${index + 1}",
                color = if (current) Color.White else Color.White.copy(alpha = 0.75f),
                fontSize = 13.sp,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }

    @Composable
    private fun AddTile(widthDp: Float, aspect: Float, highlighted: Boolean, onBounds: (Rect) -> Unit, onAdd: () -> Unit) {
        val shape = RoundedCornerShape(10.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .width((widthDp * 0.5f).dp)
                    .height((widthDp * aspect).dp)
                    .onGloballyPositioned { c ->
                        val b = c.boundsInRoot()
                        onBounds(Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt()))
                    }
                    .clip(shape)
                    .background(Color.White.copy(alpha = if (highlighted) 0.3f else 0.12f))
                    .border(if (highlighted) 3.dp else 0.dp, Color(BobGlass.ACCENT), shape)
                    .clickable(onClickLabel = "Add a desktop") { onAdd() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Add, "Add a desktop", tint = Color.White, modifier = Modifier.size(28.dp)) }
            Spacer(Modifier.height(8.dp))
            Text("New", color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
        }
    }
}
