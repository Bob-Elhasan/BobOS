package com.bobos.shell.shell

import android.content.Context
import android.graphics.PixelFormat
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bobos.shell.home.AppCatalog
import com.bobos.shell.core.Snap
import com.bobos.shell.core.WindowLauncher
import com.bobos.shell.ui.BobGlass

/**
 * Windows 11 Snap Layouts: a glass flyout at the top of the screen. Each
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
        Windows.resize(task.taskId, WindowLauncher.boundsFor(context, snap))
    }

    @Composable
    private fun Flyout(task: TaskWindow) {
        val shape = RoundedCornerShape(BobGlass.Radius.LG.dp)
        Box(
            Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { hide() },
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier
                    .padding(top = 48.dp)
                    .clip(shape)
                    .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh)
                    
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppCatalog.icon(context, task.packageName)?.let { Image(it.asImageBitmap(), null, Modifier.size(22.dp)) }
                    Spacer(Modifier.width(10.dp))
                    Text("Snap layouts", color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(120.dp))
                    Text(
                        "Close window", color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(RoundedCornerShape(BobGlass.Radius.SM.dp)).clickable { hide(); Windows.close(task) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    layouts.forEach { zones -> LayoutTile(zones) { place(task, it) } }
                }
            }
        }
    }

    /** A miniature screen; each zone is tappable and lights up blue on hover. */
    @Composable
    private fun LayoutTile(zones: List<Snap>, onPick: (Snap) -> Unit) {
        BoxWithConstraints(
            Modifier.size(width = 120.dp, height = 79.dp).clip(RoundedCornerShape(BobGlass.Radius.SM.dp)).background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow).padding(3.dp),
        ) {
            zones.forEach { snap ->
                val f = WindowLauncher.fraction(snap)
                val gap = 3.dp
                Box(
                    Modifier
                        .padding(start = maxWidth * f[0] + gap / 2, top = maxHeight * f[1] + gap / 2)
                        .size(maxWidth * (f[2] - f[0]) - gap, maxHeight * (f[3] - f[1]) - gap)
                        .clip(RoundedCornerShape(5.dp))
                        .background(androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer)
                        .clickable { onPick(snap) },
                )
            }
        }
    }
}
