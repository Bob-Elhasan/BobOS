package com.bobos.shell.shell

import android.content.Context
import android.graphics.PixelFormat
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.bobos.shell.home.AppCatalog
import com.bobos.shell.core.Snap
import com.bobos.shell.core.WindowLauncher
import com.bobos.shell.ui.Bob
import com.bobos.shell.ui.BobPanel

/**
 * Windows 11 Snap Layouts: a floating panel at the top of the screen. Each
 * miniature screen is a layout; tap the zone where this window should go.
 */
class SnapFlyout(private val context: Context) {

    private val wm = context.getSystemService(WindowManager::class.java)
    private var view: ComposeView? = null
    private var host: ComposeOverlayHost? = null

    /** Layouts as rows of zones, like Windows 11. */
    private val layouts: List<List<Snap>> = listOf(
        listOf(Snap.LEFT, Snap.RIGHT),
        listOf(Snap.LEFT_TWO_THIRDS, Snap.RIGHT_THIRD),
        listOf(Snap.LEFT_THIRD, Snap.RIGHT_TWO_THIRDS),
        listOf(Snap.LEFT, Snap.TOP_RIGHT, Snap.BOTTOM_RIGHT),
        listOf(Snap.TOP_LEFT, Snap.TOP_RIGHT, Snap.BOTTOM_LEFT, Snap.BOTTOM_RIGHT),
        listOf(Snap.FULL),
    )

    val showing: Boolean get() = view != null

    fun show(task: TaskWindow) {
        hide()
        val h = ComposeOverlayHost()
        val v = ComposeView(context)
        h.attach(v)
        v.setContent { com.bobos.shell.ui.BobTheme { Flyout(task) } }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        view = v
        host = h
        runCatching { wm.addView(v, lp) }
    }

    fun hide() {
        view?.let { runCatching { wm.removeView(it) } }
        host?.destroy()
        view = null
        host = null
    }

    private fun place(task: TaskWindow, snap: Snap) {
        hide()
        if (task.taskId < 0) {
            AppCatalog.find(context, task.packageName)?.let { WindowLauncher.launchSnapped(context, it, snap) }
            return
        }
        Windows.resize(task.taskId, WindowLauncher.boundsFor(context, snap))
    }

    @Composable
    private fun Flyout(task: TaskWindow) {
        Box(
            Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { hide() },
            contentAlignment = Alignment.TopCenter,
        ) {
            BobPanel(
                Modifier
                    .padding(top = Bob.Space.xxxl)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Column(Modifier.padding(Bob.Space.lg)) {
                    // The header is exactly as wide as the row of tiles under it.
                    val tilesWidth = TileWidth * layouts.size + TileGap * (layouts.size - 1)
                    Row(Modifier.width(tilesWidth), verticalAlignment = Alignment.CenterVertically) {
                        AppCatalog.icon(context, task.packageName)?.let { Image(it.asImageBitmap(), null, Modifier.size(Bob.Size.icon)) }
                        Spacer(Modifier.width(Bob.Space.md))
                        Text("Snap layouts", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = { hide(); if (task.taskId < 0) WindowOps.softClose(context, task.packageName) else Windows.close(task) },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text("Close window") }
                    }
                    Spacer(Modifier.height(Bob.Space.md))
                    Row(horizontalArrangement = Arrangement.spacedBy(TileGap)) {
                        layouts.forEach { zones -> LayoutTile(zones) { place(task, it) } }
                    }
                }
            }
        }
    }

    /** A miniature screen; each zone is tappable. */
    @Composable
    private fun LayoutTile(zones: List<Snap>, onPick: (Snap) -> Unit) {
        BoxWithConstraints(
            Modifier.size(width = TileWidth, height = TileHeight).clip(Bob.Shape.sm).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(Bob.Space.xxs),
        ) {
            zones.forEach { snap ->
                val f = WindowLauncher.fraction(snap)
                val gap = Bob.Space.xs
                Box(
                    Modifier
                        .padding(start = maxWidth * f[0] + gap / 2, top = maxHeight * f[1] + gap / 2)
                        .size(maxWidth * (f[2] - f[0]) - gap, maxHeight * (f[3] - f[1]) - gap)
                        .clip(Bob.Shape.xs)
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .clickable { onPick(snap) },
                )
            }
        }
    }

    private companion object {
        /** A miniature of the screen. Structural: six of these must fit side by side on a tablet. */
        val TileWidth = 120.dp
        val TileHeight = 80.dp
        val TileGap = Bob.Space.lg
    }
}
