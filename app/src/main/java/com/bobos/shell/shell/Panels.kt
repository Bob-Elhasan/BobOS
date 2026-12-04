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
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.bobos.shell.home.AppCatalog
import com.bobos.shell.ui.BobGlass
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
private val PanelFill: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainer
private val CellFill: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerHighest
private val OnAccent: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimary

private val Accent: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
private val Rim: Brush
    @Composable @ReadOnlyComposable get() = SolidColor(MaterialTheme.colorScheme.outlineVariant)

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
    var current: PanelKind? = null
        private set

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
        if (BobGlass.crossWindowBlurEnabled(service)) {
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            lp.blurBehindRadius = (28 * service.resources.displayMetrics.density).toInt()
        }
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
        var kind by remember { mutableStateOf(current ?: PanelKind.NOTIFICATIONS) }
        LaunchedEffect(Unit) {
            while (true) {
                current?.let { kind = it }
                delay(120)
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (show) 0.32f else 0f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { hide() },
        ) {
            AnimatedVisibility(
                visible = show,
                enter = slideInVertically(spring(dampingRatio = 0.85f, stiffness = BobGlass.springSheet.stiffness)) { -it / 3 } + fadeIn(),
                exit = slideOutVertically(spring(stiffness = BobGlass.springSnappy.stiffness)) { -it / 3 } + fadeOut(),
                modifier = Modifier.align(if (kind == PanelKind.NOTIFICATIONS) Alignment.TopStart else Alignment.TopEnd),
            ) {
                val shape = RoundedCornerShape(28.dp)
                Box(
                    Modifier
                        .padding(top = 36.dp, start = 20.dp, end = 20.dp, bottom = 24.dp)
                        .width(if (kind == PanelKind.NOTIFICATIONS) 460.dp else 420.dp)
                        .clip(shape)
                        .background(PanelFill)
                        .border(1.dp, Rim, shape)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                        .padding(20.dp),
                ) {
                    if (kind == PanelKind.NOTIFICATIONS) NotificationCenter() else ControlCenter()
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
                    Text(SimpleDateFormat("EEEE", Locale.getDefault()).format(Date()), color = Secondary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text("Notifications", color = Label, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.015).em)
                }
                if (list.any { it.clearable }) {
                    Text(
                        "Clear all",
                        color = Label,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(RoundedCornerShape(BobGlass.Radius.SM.dp)).background(CellFill)
                            .clickable { BobNotificationService.dismissAll() }.padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            when {
                !connected -> EmptyState("Turn on Notification access for Bob OS to see notifications here.", "Turn on") {
                    hide()
                    service.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                list.isEmpty() -> EmptyState("No notifications", null) {}
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(list, key = { it.key }) { NotificationCard(it) }
                }
            }
        }
    }

    @Composable
    private fun EmptyState(text: String, action: String?, onAction: () -> Unit) {
        Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text, color = Secondary, fontSize = 16.sp)
            if (action != null) {
                Spacer(Modifier.height(14.dp))
                Text(
                    action, color = OnAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(BobGlass.Radius.SM.dp)).background(Accent).clickable(onClick = onAction)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
        }
    }

    @Composable
    private fun NotificationCard(n: BobNotification) {
        var dragX by remember { mutableFloatStateOf(0f) }
        var replying by remember { mutableStateOf<android.app.Notification.Action?>(null) }
        var reply by remember { mutableStateOf("") }
        val shape = RoundedCornerShape(BobGlass.Radius.MD.dp)
        Column(
            Modifier
                .offset { IntOffset(dragX.roundToInt(), 0) }
                .graphicsLayer { alpha = (1f - kotlin.math.abs(dragX) / 600f).coerceIn(0.2f, 1f) }
                .fillMaxWidth()
                .clip(shape)
                .background(CellFill)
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
                }
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppCatalog.icon(service, n.packageName)?.let { Image(it.asImageBitmap(), null, Modifier.size(20.dp)) }
                Spacer(Modifier.width(8.dp))
                Text(n.appLabel, color = Secondary, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1)
                Text(DateUtils.getRelativeTimeSpanString(n.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(), color = Secondary, fontSize = 12.sp)
            }
            Spacer(Modifier.height(6.dp))
            if (n.title.isNotBlank()) Text(n.title, color = Label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (n.text.isNotBlank()) Text(n.text, color = Label.copy(alpha = 0.85f), fontSize = 15.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (n.actions.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    n.actions.take(3).forEach { a ->
                        Text(
                            a.title?.toString().orEmpty(), color = Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            modifier = Modifier.clip(RoundedCornerShape(BobGlass.Radius.SM.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable {
                                    if (!a.remoteInputs.isNullOrEmpty()) replying = a else BobNotificationService.runAction(service, a)
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            replying?.let { action ->
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(BobGlass.Radius.SM.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(12.dp)) {
                        if (reply.isEmpty()) Text("Reply", color = Secondary, fontSize = 15.sp)
                        BasicTextField(reply, { reply = it }, textStyle = TextStyle(color = Label, fontSize = 15.sp), cursorBrush = SolidColor(Accent), modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Send", color = OnAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(BobGlass.Radius.SM.dp)).background(Accent)
                            .clickable {
                                BobNotificationService.runAction(service, action, reply)
                                replying = null
                                reply = ""
                            }.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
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

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Controls", color = Label, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.015).em, modifier = Modifier.weight(1f))
                Text("$battery%", color = Secondary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile(Icons.Filled.Wifi, "Wi-Fi", if (wifi) "On" else "Off", wifi, Modifier.weight(1f)) {
                    openPanel(Settings.Panel.ACTION_WIFI)
                }
                Tile(Icons.Filled.Bluetooth, "Bluetooth", if (bt) "On" else "Off", bt, Modifier.weight(1f)) {
                    openPanel(Settings.ACTION_BLUETOOTH_SETTINGS)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
        Row(
            modifier
                .height(72.dp)
                .clip(RoundedCornerShape(36.dp))
                .background(if (on) MaterialTheme.colorScheme.primaryContainer else CellFill)
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).background(if (on) Accent else MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = if (on) OnAccent else Label, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, color = Label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(state, color = Secondary, fontSize = 13.sp, maxLines = 1)
            }
        }
    }

    @Composable
    private fun SmallTile(icon: ImageVector, description: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
        Box(
            modifier
                .height(64.dp)
                .clip(RoundedCornerShape(32.dp))
                .background(if (on) Accent else CellFill)
                .clickable(onClickLabel = description, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, description, tint = if (on) OnAccent else Label, modifier = Modifier.size(24.dp)) }
    }

    @Composable
    private fun SliderRow(icon: ImageVector, value: Float, onChange: (Float) -> Unit) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(28.dp)).background(CellFill).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = Label, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Slider(
                value = value,
                onValueChange = onChange,
                colors = SliderDefaults.colors(),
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
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(BobGlass.Radius.MD.dp)).background(CellFill).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (artist.isNotBlank()) Text(artist, color = Secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            MediaButton(Icons.Filled.SkipPrevious, "Previous") { controller.transportControls.skipToPrevious() }
            MediaButton(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pause" else "Play") {
                if (playing) controller.transportControls.pause() else controller.transportControls.play()
            }
            MediaButton(Icons.Filled.SkipNext, "Next") { controller.transportControls.skipToNext() }
        }
    }

    @Composable
    private fun MediaButton(icon: ImageVector, description: String, onClick: () -> Unit) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(BobGlass.Radius.SM.dp)).clickable(onClickLabel = description, onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, description, tint = Label, modifier = Modifier.size(24.dp))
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
