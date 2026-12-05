package com.bobos.shell.shell

import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.material3.MaterialTheme
import android.accessibilityservice.AccessibilityService
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateUtils
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AirplanemodeActive
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.bobos.shell.home.AppCatalog
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import com.bobos.shell.ui.Bob
import com.bobos.shell.ui.BobCard
import com.bobos.shell.ui.BobPanel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class PanelKind { NOTIFICATIONS, CONTROLS }

private val Label: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurface
private val Secondary: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val CellFill: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerHighest
private val OnAccent: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimary
private val Accent: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary

/** Panel widths: structural, sized for a tablet in landscape. */
private val NotificationsWidth = 460.dp
private val ControlsWidth = 420.dp

/** Control tiles: a large two-line toggle, a compact icon toggle, and the round plate inside the large one. */
private val TileHeight = 72.dp
private val SmallTileHeight = 64.dp
private val TilePlate = 40.dp

/**
 * Bob OS Notification Center (top-left) and Control Center (top-right),
 * drawn over everything by the shell service. Tap outside, Back or the same
 * trigger closes them.
 */
class Panels(private val service: AccessibilityService) {

    private val wm = service.getSystemService(WindowManager::class.java)
    private var view: ComposeView? = null
    private var host: ComposeOverlayHost? = null
    private val visible = mutableStateOf(false)
    private val shown = mutableStateOf<PanelKind?>(null)
    var current: PanelKind?
        get() = shown.value
        private set(value) { shown.value = value }

    fun toggle(kind: PanelKind) {
        if (current == kind) hide() else show(kind)
    }

    fun show(kind: PanelKind) {
        if (view != null) {
            current = kind
            return
        }
        current = kind
        val h = ComposeOverlayHost()
        val v = ComposeView(service)
        h.attach(v)
        v.setContent { com.bobos.shell.ui.BobTheme { PanelRoot() } }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        view = v
        host = h
        wm.addView(v, lp)
        visible.value = true
    }

    fun hide() {
        if (view == null) return
        visible.value = false
        current = null
        val v = view
        val h = host
        view = null
        host = null
        // Let the slide-out finish, then remove the window.
        Handler(Looper.getMainLooper()).postDelayed({
            v?.let { runCatching { wm.removeView(it) } }
            h?.destroy()
        }, 260)
    }

    @Composable
    private fun PanelRoot() {
        val show by visible
        // Keeps the last panel while it slides out (current is already null then).
        var kind by remember { mutableStateOf(shown.value ?: PanelKind.NOTIFICATIONS) }
        shown.value?.let { if (kind != it) kind = it }
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = if (show) Bob.SCRIM_ALPHA else 0f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { hide() },
        ) {
            AnimatedVisibility(
                visible = show,
                enter = slideInVertically(spring(dampingRatio = Bob.Motion.springLand.damping, stiffness = Bob.Motion.springLand.stiffness)) { -it / 3 } + fadeIn(),
                exit = slideOutVertically(spring(dampingRatio = Bob.Motion.springQuick.damping, stiffness = Bob.Motion.springQuick.stiffness)) { -it / 3 } + fadeOut(),
                modifier = Modifier.align(if (kind == PanelKind.NOTIFICATIONS) Alignment.TopStart else Alignment.TopEnd),
            ) {
                BobPanel(
                    Modifier
                        .padding(top = Bob.Space.xxl + Bob.Space.xs, start = Bob.Space.xl, end = Bob.Space.xl, bottom = Bob.Space.xl)
                        .width(if (kind == PanelKind.NOTIFICATIONS) NotificationsWidth else ControlsWidth)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                ) {
                    Box(Modifier.padding(Bob.Space.xl)) {
                        if (kind == PanelKind.NOTIFICATIONS) NotificationCenter() else ControlCenter()
                    }
                }
            }
        }
    }

    // ------------------------------------------------------- notifications

    @Composable
    private fun NotificationCenter() {
        val list by BobNotificationService.items
        val connected = BobNotificationService.instance != null
        Column(Modifier.fillMaxHeight(0.9f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(SimpleDateFormat("EEEE", Locale.getDefault()).format(Date()), color = Secondary, style = MaterialTheme.typography.titleMedium)
                    Text("Notifications", color = Label, style = MaterialTheme.typography.headlineMedium)
                }
                if (list.any { it.clearable }) {
                    FilledTonalButton(onClick = { BobNotificationService.dismissAll() }) { Text("Clear all") }
                }
            }
            Spacer(Modifier.height(Bob.Space.lg))
            when {
                !connected -> EmptyState("Turn on Notification access for Bob OS to see notifications here.", "Turn on") {
                    hide()
                    service.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                list.isEmpty() -> EmptyState("No notifications", null) {}
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(Bob.Space.md)) {
                    items(list, key = { it.key }) { NotificationCard(it) }
                }
            }
        }
    }

    @Composable
    private fun EmptyState(text: String, action: String?, onAction: () -> Unit) {
        Column(Modifier.fillMaxWidth().padding(vertical = Bob.Space.xxxl), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text, color = Secondary, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            if (action != null) {
                Spacer(Modifier.height(Bob.Space.lg))
                Button(onClick = onAction) { Text(action) }
            }
        }
    }

    @Composable
    private fun NotificationCard(n: BobNotification) {
        var dragX by remember { mutableFloatStateOf(0f) }
        var replying by remember { mutableStateOf<android.app.Notification.Action?>(null) }
        var reply by remember { mutableStateOf("") }
        BobCard(
            Modifier
                .offset { IntOffset(dragX.roundToInt(), 0) }
                .graphicsLayer { alpha = (1f - kotlin.math.abs(dragX) / 600f).coerceIn(0.2f, 1f) }
                .fillMaxWidth()
                .clip(Bob.Shape.lg)
                .pointerInput(n.key) {
                    if (n.clearable) {
                        detectHorizontalDragGestures(
                            onDragEnd = { if (kotlin.math.abs(dragX) > 180f) BobNotificationService.dismiss(n) else dragX = 0f },
                            onDragCancel = { dragX = 0f },
                        ) { _, amount -> dragX += amount }
                    }
                }
                .clickable {
                    hide()
                    BobNotificationService.open(service, n)
                },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppCatalog.icon(service, n.packageName)?.let { Image(it.asImageBitmap(), null, Modifier.size(Bob.Size.iconSmall)) }
                Spacer(Modifier.width(Bob.Space.sm))
                Text(n.appLabel, color = Secondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1)
                Text(
                    DateUtils.getRelativeTimeSpanString(n.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                    color = Secondary, style = MaterialTheme.typography.labelSmall,
                )
            }
            Spacer(Modifier.height(Bob.Space.sm))
            if (n.title.isNotBlank()) Text(n.title, color = Label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (n.text.isNotBlank()) Text(n.text, color = Secondary, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (n.actions.isNotEmpty()) {
                Spacer(Modifier.height(Bob.Space.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(Bob.Space.sm)) {
                    n.actions.take(3).forEach { a ->
                        TextButton(onClick = {
                            if (!a.remoteInputs.isNullOrEmpty()) replying = a else BobNotificationService.runAction(service, a)
                        }) { Text(a.title?.toString().orEmpty(), maxLines = 1) }
                    }
                }
            }
            replying?.let { action ->
                Spacer(Modifier.height(Bob.Space.sm))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.weight(1f).heightIn(min = Bob.Size.touch).clip(Bob.Shape.sm).background(CellFill).padding(horizontal = Bob.Space.md),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (reply.isEmpty()) Text("Reply", color = Secondary, style = MaterialTheme.typography.bodyLarge)
                        BasicTextField(
                            reply, { reply = it },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Label),
                            cursorBrush = SolidColor(Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.width(Bob.Space.sm))
                    Button(onClick = {
                        BobNotificationService.runAction(service, action, reply)
                        replying = null
                        reply = ""
                    }) { Text("Send") }
                }
            }
        }
    }

    // ------------------------------------------------------------ controls

    @Composable
    private fun ControlCenter() {
        val ctx = service
        var tick by remember { mutableIntStateOf(0) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(1000)
                tick++
            }
        }
        val wifi = remember(tick) { runCatching { ctx.getSystemService(WifiManager::class.java).isWifiEnabled }.getOrDefault(false) }
        val bt = remember(tick) { runCatching { ctx.getSystemService(BluetoothManager::class.java).adapter?.isEnabled == true }.getOrDefault(false) }
        val airplane = remember(tick) { Settings.Global.getInt(ctx.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1 }
        val rotationLocked = remember(tick) { Settings.System.getInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 0 }
        val dnd = remember(tick) { BobNotificationService.isDndOn() }
        val battery = remember(tick) { ctx.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }

        Column(verticalArrangement = Arrangement.spacedBy(Bob.Space.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Controls", color = Label, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                Text("$battery%", color = Secondary, style = MaterialTheme.typography.titleMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Bob.Space.md)) {
                Tile(Icons.Filled.Wifi, "Wi-Fi", if (wifi) "On" else "Off", wifi, Modifier.weight(1f)) {
                    openPanel(Settings.Panel.ACTION_WIFI)
                }
                Tile(Icons.Filled.Bluetooth, "Bluetooth", if (bt) "On" else "Off", bt, Modifier.weight(1f)) {
                    openPanel(Settings.ACTION_BLUETOOTH_SETTINGS)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Bob.Space.md)) {
                SmallTile(Icons.Filled.AirplanemodeActive, "Airplane mode", airplane, Modifier.weight(1f)) { openPanel(Settings.ACTION_AIRPLANE_MODE_SETTINGS) }
                SmallTile(Icons.Filled.DarkMode, "Do not disturb", dnd, Modifier.weight(1f)) {
                    BobNotificationService.setDnd(!dnd)
                    tick++
                }
                SmallTile(Icons.Filled.ScreenRotation, "Rotation lock", rotationLocked, Modifier.weight(1f)) {
                    if (Settings.System.canWrite(ctx)) {
                        Settings.System.putInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (rotationLocked) 1 else 0)
                        tick++
                    } else {
                        openPanel(Settings.ACTION_MANAGE_WRITE_SETTINGS, withPackage = true)
                    }
                }
                SmallTile(Icons.Filled.FlashlightOn, "Flashlight", Torch.on, Modifier.weight(1f)) {
                    Torch.toggle(ctx)
                    tick++
                }
            }
            BrightnessSlider()
            VolumeSlider()
            MediaCard(tick)
            Row(horizontalArrangement = Arrangement.spacedBy(Bob.Space.md)) {
                SmallTile(Icons.Filled.Screenshot, "Screenshot", false, Modifier.weight(1f)) {
                    hide()
                    Handler(Looper.getMainLooper()).postDelayed({ service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) }, 450)
                }
                SmallTile(Icons.Filled.Tune, "Huawei controls", false, Modifier.weight(1f)) {
                    hide()
                    service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
                }
                SmallTile(Icons.Filled.Settings, "Settings", false, Modifier.weight(1f)) { openPanel(Settings.ACTION_SETTINGS) }
            }
        }
    }

    private fun openPanel(action: String, withPackage: Boolean = false) {
        hide()
        val i = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (withPackage) i.data = android.net.Uri.parse("package:${service.packageName}")
        runCatching { service.startActivity(i) }
    }

    @Composable
    private fun Tile(icon: ImageVector, title: String, state: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
        val colors = MaterialTheme.colorScheme
        Row(
            modifier
                .height(TileHeight)
                .clip(Bob.Shape.xl)
                .background(if (on) colors.primaryContainer else CellFill)
                .clickable(onClick = onClick)
                .padding(horizontal = Bob.Space.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(TilePlate).clip(CircleShape).background(if (on) Accent else colors.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = if (on) OnAccent else Label, modifier = Modifier.size(Bob.Size.icon)) }
            Spacer(Modifier.width(Bob.Space.md))
            Column {
                Text(title, color = if (on) colors.onPrimaryContainer else Label, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(state, color = if (on) colors.onPrimaryContainer else Secondary, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
    }

    @Composable
    private fun SmallTile(icon: ImageVector, description: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
        Box(
            modifier
                .height(SmallTileHeight)
                .clip(Bob.Shape.xl)
                .background(if (on) Accent else CellFill)
                .clickable(onClickLabel = description, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, description, tint = if (on) OnAccent else Label, modifier = Modifier.size(Bob.Size.icon)) }
    }

    @Composable
    private fun SliderRow(icon: ImageVector, value: Float, onChange: (Float) -> Unit) {
        Row(
            Modifier.fillMaxWidth().height(Bob.Size.row).clip(Bob.Shape.xl).background(CellFill).padding(horizontal = Bob.Space.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = Label, modifier = Modifier.size(Bob.Size.icon))
            Spacer(Modifier.width(Bob.Space.md))
            Slider(
                value = value,
                onValueChange = onChange,
                modifier = Modifier.weight(1f),
            )
        }
    }

    @Composable
    private fun BrightnessSlider() {
        val cr = service.contentResolver
        var value by remember { mutableFloatStateOf(Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f) }
        SliderRow(Icons.Filled.BrightnessHigh, value) { v ->
            value = v
            if (Settings.System.canWrite(service)) {
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (v * 255).roundToInt().coerceIn(1, 255))
            }
        }
    }

    @Composable
    private fun VolumeSlider() {
        val audio = service.getSystemService(AudioManager::class.java)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        var value by remember { mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()) }
        SliderRow(Icons.Filled.VolumeUp, value) { v ->
            value = v
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max).roundToInt(), 0)
        }
    }

    @Composable
    private fun MediaCard(tick: Int) {
        val controller = remember(tick) { BobNotificationService.media(service) } ?: return
        val meta = controller.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return
        val artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        val playing = controller.playbackState?.state == PlaybackState.STATE_PLAYING
        BobCard(Modifier.fillMaxWidth(), padding = Bob.Space.md) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(start = Bob.Space.xs)) {
                    Text(title, color = Label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (artist.isNotBlank()) Text(artist, color = Secondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                MediaButton(Icons.Filled.SkipPrevious, "Previous") { controller.transportControls.skipToPrevious() }
                MediaButton(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pause" else "Play") {
                    if (playing) controller.transportControls.pause() else controller.transportControls.play()
                }
                MediaButton(Icons.Filled.SkipNext, "Next") { controller.transportControls.skipToNext() }
            }
        }
    }

    @Composable
    private fun MediaButton(icon: ImageVector, description: String, onClick: () -> Unit) {
        Box(
            Modifier.size(Bob.Size.touch).clip(CircleShape).clickable(onClickLabel = description, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, description, tint = Label, modifier = Modifier.size(Bob.Size.icon))
        }
    }
}

/** Flashlight through the camera service (no permission needed). */
object Torch {
    var on = false
        private set

    fun toggle(context: Context) {
        runCatching {
            val cm = context.getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: return
            cm.setTorchMode(id, !on)
            on = !on
        }
    }
}
