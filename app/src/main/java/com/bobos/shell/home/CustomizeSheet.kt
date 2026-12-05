package com.bobos.shell.home

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.bobos.shell.MainActivity
import com.bobos.shell.shell.BobShellService
import com.bobos.shell.shell.DockHideMode
import com.bobos.shell.shell.DockPins
import com.bobos.shell.shell.ShellPrefs
import com.bobos.shell.ui.Bob
import com.bobos.shell.ui.BobCard
import com.bobos.shell.ui.BobPanel
import com.bobos.shell.ui.BobSectionLabel

private val Label: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurface
private val Secondary: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val Accent: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary

/**
 * Hold on empty home space to open this. Every change applies live:
 * the home screen behind and the dock update as you tap.
 */
@Composable
fun CustomizeSheet(onClose: () -> Unit) {
    val context = LocalContext.current
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = Bob.SCRIM_ALPHA))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = shown,
            enter = slideInVertically(
                spring(dampingRatio = Bob.Motion.springLand.damping, stiffness = Bob.Motion.springLand.stiffness),
            ) { it / 2 } + fadeIn(),
        ) {
            BobPanel(
                Modifier
                    .padding(start = Bob.Space.lg, end = Bob.Space.lg, bottom = Bob.Space.xl)
                    .widthIn(max = 860.dp)
                    .fillMaxWidth()
                    .heightIn(max = 820.dp)
                    // Taps inside the sheet don't close it.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Column(
                    Modifier
                        .padding(Bob.Space.xl)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Customize", color = Label, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = onClose) { Text("Done") }
                    }
                    Spacer(Modifier.height(Bob.Space.lg))

                    CustomizeOptions()

                    ActionRow("All Bob OS settings", Modifier.padding(horizontal = Bob.Space.sm)) {
                        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
        }
    }
}

/** A titled card of rows. Rows bring their own horizontal padding so their ripples fill the card. */
@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    BobSectionLabel(title)
    BobCard(Modifier.fillMaxWidth(), padding = Bob.Space.sm) { content() }
    Spacer(Modifier.height(Bob.Space.xl))
}

@Composable
private fun ActionRow(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = Bob.Size.touch)
            .clip(Bob.Shape.sm)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Bob.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Accent, style = MaterialTheme.typography.titleMedium)
    }
}

/** A labeled row of Material 3 segmented buttons. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun <T> Choice(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Bob.Size.row).padding(horizontal = Bob.Space.sm, vertical = Bob.Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        SingleChoiceSegmentedButtonRow {
            options.forEachIndexed { i, (value, text) ->
                SegmentedButton(
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                ) { Text(text, maxLines = 1) }
            }
        }
    }
}

/** Every home, dock and panel option. Used by the Customize sheet and by Bob OS Settings. */
@Composable
fun CustomizeOptions() {
    val context = LocalContext.current
    var look by remember { mutableStateOf(HomePrefs.look(context)) }
    var dockOn by remember { mutableStateOf(DockPins.isDockEnabled(context)) }
    var dockIcon by remember { mutableStateOf(DockPins.iconSizeDp(context)) }
    var dockWidth by remember { mutableStateOf(DockPins.widthFraction(context)) }
    var dockRecents by remember { mutableStateOf(DockPins.showRecents(context)) }
    var dockHide by remember { mutableStateOf(DockPins.hideMode(context)) }
    var dockWindows by remember { mutableStateOf(DockPins.opensInWindow(context)) }
    var panels by remember { mutableStateOf(ShellPrefs.bobPanels(context)) }
    var gestures by remember { mutableStateOf(ShellPrefs.bobGestures(context)) }
    var hideStatus by remember { mutableStateOf(ShellPrefs.hideStatusBar(context)) }

    fun saveLook(l: HomeLook) {
        look = l
        HomePrefs.setLook(context, l)
    }

    fun refreshDock() = BobShellService.instance?.syncDock()

    Column {
    Group("Wallpaper") {
        ActionRow("Change wallpaper") {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    Group("Home screen") {
        Choice("Clock", listOf("large" to "Large", "small" to "Small", "hidden" to "Hidden"), look.clock) { saveLook(look.copy(clock = it)) }
        Choice("Favorites columns", listOf(3, 4, 5, 6).map { it to "$it" }, look.columns) { saveLook(look.copy(columns = it)) }
        Choice("Icon size", listOf(56 to "Small", 68 to "Medium", 80 to "Large"), look.iconDp) { saveLook(look.copy(iconDp = it)) }
        Choice("Workspaces", listOf(true to "Show", false to "Hide"), look.showWorkspaces) { saveLook(look.copy(showWorkspaces = it)) }
    }

    Group("Dock") {
        Choice("Dock and bottom bar", listOf(true to "On", false to "Off"), dockOn) {
            dockOn = it; DockPins.setDockEnabled(context, it); refreshDock()
        }
        Choice("Icon size", listOf(44 to "S", 56 to "M", 64 to "L", 72 to "XL"), dockIcon) {
            dockIcon = it; DockPins.setIconSizeDp(context, it); refreshDock()
        }
        Choice("Width", listOf(0f to "Fit", 0.5f to "Half", 0.7f to "Wide", 0.9f to "Full"), dockWidth) {
            dockWidth = it; DockPins.setWidthFraction(context, it); refreshDock()
        }
        Choice("Recent apps", listOf(true to "Show", false to "Hide"), dockRecents) {
            dockRecents = it; DockPins.setShowRecents(context, it); refreshDock()
        }
        Choice("Hiding", DockHideMode.entries.map { it to it.label }, dockHide) {
            dockHide = it; DockPins.setHideMode(context, it); refreshDock()
        }
        Choice("Tap opens apps", listOf(false to "Full screen", true to "In a window"), dockWindows) {
            dockWindows = it; DockPins.setOpensInWindow(context, it)
        }
    }

    Group("Status bar") {
        Choice("Top status bar", listOf(false to "Show", true to "Hide"), hideStatus) {
            hideStatus = it; ShellPrefs.setHideStatusBar(context, it); BobShellService.instance?.applyStatusBar()
        }
        Text(
            if (com.bobos.shell.shell.Privileged.ready) "When hidden, the clock, battery and notifications are in Bob OS's bottom bar."
            else "Hiding needs Bob Power (Settings, Windows).",
            color = Secondary, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = Bob.Space.sm, end = Bob.Space.sm, bottom = Bob.Space.sm),
        )
    }

    Group("Gestures") {
        Choice("Bottom edge", listOf(true to "Bob OS gestures", false to "Huawei's"), gestures) {
            gestures = it; ShellPrefs.setBobGestures(context, it); BobShellService.instance?.syncEdges()
        }
    }

    Group("Notifications and controls") {
        Choice("Pull from top corners", listOf(true to "Bob OS panels", false to "Huawei's"), panels) {
            panels = it; ShellPrefs.setBobPanels(context, it); BobShellService.instance?.syncEdges()
        }
    }

    Group("Power features") {
        val st = remember { com.bobos.shell.shell.Privileged.state(context.packageManager) }
        Row(Modifier.fillMaxWidth().heightIn(min = Bob.Size.row).padding(horizontal = Bob.Space.sm, vertical = Bob.Space.xs), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Shizuku", color = Label, style = MaterialTheme.typography.bodyLarge)
                Text(st.label, color = Secondary, style = MaterialTheme.typography.bodySmall)
            }
            val action = when (st) {
                com.bobos.shell.shell.Privileged.State.NOT_INSTALLED -> "Get Shizuku"
                com.bobos.shell.shell.Privileged.State.NOT_RUNNING -> "Open Shizuku"
                com.bobos.shell.shell.Privileged.State.NO_PERMISSION -> "Allow"
                com.bobos.shell.shell.Privileged.State.READY -> null
            }
            if (action != null) {
                Button(
                    onClick = {
                        when (st) {
                            com.bobos.shell.shell.Privileged.State.NOT_INSTALLED -> context.startActivity(
                                Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/RikkaApps/Shizuku/releases/latest"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                            com.bobos.shell.shell.Privileged.State.NOT_RUNNING ->
                                context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                                    ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            else -> com.bobos.shell.shell.Privileged.requestPermission()
                        }
                    },
                ) { Text(action) }
            }
        }
    }

    }
}
