package com.bobos.shell.shell

import android.app.ActivityManager
import android.graphics.PixelFormat
import android.view.WindowManager
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlignHorizontalLeft
import androidx.compose.material.icons.filled.AlignHorizontalRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.bobos.shell.home.AppCatalog
import com.bobos.shell.lab.AppEntry
import com.bobos.shell.lab.Snap
import com.bobos.shell.lab.WindowLauncher
import com.bobos.shell.ui.BobGlass
import kotlin.math.roundToInt

/**
 * Bob OS app switcher: a full-screen glass grid of recently used apps with
 * previews. Works with finger, pen, mouse and keyboard:
 * arrows move, Enter opens, Delete closes, [ and ] snap left or right, Esc leaves.
 */
class AppSwitcher(private val service: BobShellService) {

    private val wm = service.getSystemService(WindowManager::class.java)
    private var view: ComposeView? = null
    private var host: ComposeOverlayHost? = null

    val isShowing get() = view != null

    fun toggle() = if (isShowing) hide() else show()

    /** Real open windows by package, when Shizuku is on. */
    private var tasks: Map<String, TaskWindow> = emptyMap()

    fun show() {
        if (view != null) return
        if (Privileged.ready) {
            Windows.list { list ->
                val open = list.filter { RecentApps.isLaunchable(service, it.packageName) }.distinctBy { it.packageName }
                tasks = open.associateBy { it.packageName }
                val apps = open.mapNotNull { com.bobos.shell.home.AppCatalog.find(service, it.packageName) }
                showWith(apps.ifEmpty { RecentApps.forDock(service, emptySet(), limit = 16) })
            }
        } else {
            tasks = emptyMap()
            showWith(RecentApps.forDock(service, emptySet(), limit = 16))
        }
    }

    private fun showWith(apps: List<AppEntry>) {
        if (view != null) return
        val h = ComposeOverlayHost()
        val v = ComposeView(service)
        h.attach(v)
        v.setContent { com.bobos.shell.ui.BobTheme { SwitcherUi(apps) } }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        if (BobGlass.crossWindowBlurEnabled(service)) {
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            lp.blurBehindRadius = (36 * service.resources.displayMetrics.density).toInt()
        }
        view = v
        host = h
        wm.addView(v, lp)
    }

    fun hide() {
        view?.let { runCatching { wm.removeView(it) } }
        host?.destroy()
        view = null
        host = null
    }

    private fun open(app: AppEntry, snap: Snap?) {
        hide()
        if (snap == null) WindowLauncher.launchNormal(service, app) else WindowLauncher.launchSnapped(service, app, snap)
    }

    private fun close(app: AppEntry) {
        tasks[app.packageName]?.let { Windows.close(it) }
        RecentApps.forget(service, app.packageName)
        Thumbnails.forget(app.packageName)
        runCatching { service.getSystemService(ActivityManager::class.java).killBackgroundProcesses(app.packageName) }
    }

    @Composable
    private fun SwitcherUi(initial: List<AppEntry>) {
        var apps by remember { mutableStateOf(initial) }
        var selected by remember { mutableIntStateOf(if (initial.size > 1) 1 else 0) }
        val focus = remember { FocusRequester() }
        val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
        val columns = if (landscape) 4 else 2
        val blur = BobGlass.crossWindowBlurEnabled(service)

        LaunchedEffect(Unit) { focus.requestFocus() }

        fun closeAt(i: Int) {
            val app = apps.getOrNull(i) ?: return
            close(app)
            apps = apps.filterIndexed { j, _ -> j != i }
            selected = selected.coerceAtMost((apps.size - 1).coerceAtLeast(0))
            if (apps.isEmpty()) hide()
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (blur) 0.35f else 0.78f))
                .focusRequester(focus)
                .focusable()
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (e.key) {
                        Key.Escape, Key.Back -> hide()
                        Key.DirectionRight, Key.Tab -> selected = (selected + 1).coerceAtMost(apps.lastIndex)
                        Key.DirectionLeft -> selected = (selected - 1).coerceAtLeast(0)
                        Key.DirectionDown -> selected = (selected + columns).coerceAtMost(apps.lastIndex)
                        Key.DirectionUp -> selected = (selected - columns).coerceAtLeast(0)
                        Key.Enter, Key.NumPadEnter, Key.Spacebar -> apps.getOrNull(selected)?.let { open(it, null) }
                        Key.Delete, Key.Backspace -> closeAt(selected)
                        Key.LeftBracket -> apps.getOrNull(selected)?.let { open(it, Snap.LEFT) }
                        Key.RightBracket -> apps.getOrNull(selected)?.let { open(it, Snap.RIGHT) }
                        else -> return@onKeyEvent false
                    }
                    true
                }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { hide() },
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 36.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Open apps", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.015).em)
                    Spacer(Modifier.weight(1f))
                    GlassButton("Clear all") {
                        apps.forEach { close(it) }
                        hide()
                    }
                }
                Spacer(Modifier.height(24.dp))
                if (apps.isEmpty()) {
                    Text("No recent apps yet. Apps you open appear here.", color = Color.White.copy(alpha = 0.7f), fontSize = 17.sp)
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    itemsIndexed(apps, key = { _, a -> a.packageName }) { i, app ->
                        SwitcherCard(
                            app = app,
                            selected = i == selected,
                            onOpen = { open(app, null) },
                            onSnap = { open(app, it) },
                            onClose = { closeAt(i) },
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun SwitcherCard(app: AppEntry, selected: Boolean, onOpen: () -> Unit, onSnap: (Snap) -> Unit, onClose: () -> Unit) {
        var dragY by remember { mutableFloatStateOf(0f) }
        val y by animateFloatAsState(dragY, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow), label = "drag")
        val scale by animateFloatAsState(if (selected) 1.03f else 1f, spring(dampingRatio = 1f, stiffness = BobGlass.springSnappy.stiffness), label = "scale")
        val shape = RoundedCornerShape(BobGlass.Radius.MD.dp)

        Column(
            Modifier
                .offset { IntOffset(0, y.roundToInt()) }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    alpha = (1f + dragY / 600f).coerceIn(0.2f, 1f)
                }
                .pointerInput(app.packageName) {
                    detectVerticalDragGestures(
                        onDragEnd = { if (dragY < -160f) onClose() else dragY = 0f },
                        onDragCancel = { dragY = 0f },
                    ) { _, amount -> dragY = (dragY + amount).coerceAtMost(40f) }
                },
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.52f)
                    .clip(shape)
                    .background(Color(0xFF1C1F26))
                    .border(if (selected) 2.dp else 1.dp, if (selected) Color(BobGlass.ACCENT) else Color.White.copy(alpha = 0.14f), shape)
                    .clickable { onOpen() },
                contentAlignment = Alignment.Center,
            ) {
                val thumb = Thumbnails.get(app.packageName)
                if (thumb != null) {
                    Image(thumb.asImageBitmap(), app.label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    AppCatalog.icon(service, app.packageName)?.let { Image(it.asImageBitmap(), app.label, Modifier.size(72.dp)) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                AppCatalog.icon(service, app.packageName)?.let {
                    Image(it.asImageBitmap(), null, Modifier.size(22.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    app.label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).clickable { onOpen() },
                )
                IconAction(Icons.Filled.AlignHorizontalLeft, "Snap left") { onSnap(Snap.LEFT) }
                IconAction(Icons.Filled.AlignHorizontalRight, "Snap right") { onSnap(Snap.RIGHT) }
                IconAction(Icons.Filled.OpenInNew, "Open in a window") { onSnap(Snap.CENTER) }
                IconAction(Icons.Filled.Close, "Close app") { onClose() }
            }
        }
    }

    /** 40 dp icon button (44 dp hit area with the row's spacing). */
    @Composable
    private fun IconAction(icon: ImageVector, description: String, onClick: () -> Unit) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(BobGlass.Radius.SM.dp))
                .clickable(onClickLabel = description) { onClick() },
            contentAlignment = Alignment.Center,
        ) { Icon(icon, description, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(20.dp)) }
    }

    @Composable
    private fun GlassButton(label: String, onClick: () -> Unit) {
        Box(
            Modifier
                .clip(RoundedCornerShape(BobGlass.Radius.SM.dp))
                .background(Color.White.copy(alpha = 0.12f))
                .clickable { onClick() }
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) { Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
    }
}
