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
import androidx.compose.foundation.layout.Arrangement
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
import com.bobos.shell.shell.BarInApps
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

/** A number with minus and plus buttons. */
@Composable
private fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Bob.Size.row).padding(horizontal = Bob.Space.sm, vertical = Bob.Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        androidx.compose.material3.OutlinedIconButton(onClick = { onChange((value - 1).coerceIn(range)) }, enabled = value > range.first) {
            Text("−", style = MaterialTheme.typography.titleLarge)
        }
        Text(
            "$value", color = Label, style = MaterialTheme.typography.titleMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(Bob.Size.touch),
        )
        androidx.compose.material3.OutlinedIconButton(onClick = { onChange((value + 1).coerceIn(range)) }, enabled = value < range.last) {
            Text("+", style = MaterialTheme.typography.titleLarge)
        }
    }
}

/** A choice from a list too long for segmented buttons: tap to open a menu. */
@Composable
private fun Pick(label: String, selected: DesktopGesture, onSelect: (DesktopGesture) -> Unit) =
    Pick(label, DesktopGesture.entries.map { it to it.label }, selected, onSelect)

@Composable
private fun <T> Pick(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Bob.Size.row).padding(horizontal = Bob.Space.sm, vertical = Bob.Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Box {
            androidx.compose.material3.OutlinedButton(onClick = { open = true }) {
                Text(options.firstOrNull { it.first == selected }?.second ?: options.first().second)
            }
            androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (value, text) ->
                    androidx.compose.material3.DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onSelect(value) })
                }
            }
        }
    }
}

/** Every home, dock and panel option. Used by the Customize sheet and by Bob OS Settings. */
@Composable
fun CustomizeOptions() {
    val context = LocalContext.current
    var look by remember { mutableStateOf(DesktopStore.look(context)) }
    var dockOn by remember { mutableStateOf(DockPins.isDockEnabled(context)) }
    var barInApps by remember { mutableStateOf(DockPins.inApps(context)) }
    var dockWindows by remember { mutableStateOf(DockPins.opensInWindow(context)) }
    var panels by remember { mutableStateOf(ShellPrefs.bobPanels(context)) }
    var gestures by remember { mutableStateOf(ShellPrefs.bobGestures(context)) }
    var hideStatus by remember { mutableStateOf(ShellPrefs.hideStatusBar(context)) }

    fun saveLook(l: DesktopLook) {
        look = l
        DesktopStore.setLook(context, l)
        DesktopStore.fitToGrid(context)
    }

    fun refreshDock() = BobShellService.instance?.syncDock()

    var icons by remember { mutableStateOf(IconLookStore.get(context)) }
    val packs = remember { IconPacks.installed(context) }
    var hiddenDialog by remember { mutableStateOf(false) }
    if (hiddenDialog) HiddenAppsDialog { hiddenDialog = false }

    fun saveIcons(l: IconLook) {
        icons = l
        IconLookStore.set(context, l)
        AppCatalog.version.intValue++
    }

    Column {
    Group("Wallpaper") {
        ActionRow("Change wallpaper") {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    Group("Desktop grid") {
        Stepper("Columns", look.columns, 3..12) { saveLook(look.copy(columns = it)) }
        Stepper("Rows", look.rows, 2..9) { saveLook(look.copy(rows = it)) }
        Choice("Icon size", listOf(45 to "S", 60 to "M", 75 to "L", 90 to "XL"), look.iconPercent) { saveLook(look.copy(iconPercent = it)) }
        Choice("Icon labels", listOf(true to "Show", false to "Hide"), look.labels) { saveLook(look.copy(labels = it)) }
        Choice("Page dots", listOf(true to "Show", false to "Hide"), look.pageDots) { saveLook(look.copy(pageDots = it)) }
        Choice("Lock desktop", listOf(false to "Off", true to "On"), look.locked) { saveLook(look.copy(locked = it)) }
        Pick("Page effect", PageEffect.entries.map { it to it.label }, look.pageEffect) { saveLook(look.copy(pageEffect = it)) }
        Choice("Wallpaper moves with pages", listOf(true to "On", false to "Off"), look.wallpaperScroll) { saveLook(look.copy(wallpaperScroll = it)) }
        Text(
            "Lock desktop stops icons and widgets from being moved by accident.",
            color = Secondary, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = Bob.Space.sm, end = Bob.Space.sm, bottom = Bob.Space.sm),
        )
    }

    Group("Icons") {
        Pick("Shape", IconShape.entries.map { it to it.label }, icons.shape) { saveIcons(icons.copy(shape = it)) }
        Pick(
            "Icon pack",
            listOf<Pair<String?, String>>(null to "System icons") + packs.map { it.pkg to it.label },
            icons.pack,
        ) { saveIcons(icons.copy(pack = it)) }
        if (packs.isEmpty()) {
            Text(
                "Install any icon pack from the app store and it shows up here.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = Bob.Space.sm),
            )
        }
        Choice("Notification badges", BadgeStyle.entries.map { it to it.label }, icons.badges) { saveIcons(icons.copy(badges = it)) }
        Choice("Label size", listOf(11 to "S", 13 to "M", 15 to "L", 17 to "XL"), icons.labelSp) { saveIcons(icons.copy(labelSp = it)) }
        Choice("Label shadow", listOf(true to "On", false to "Off"), icons.labelShadow) { saveIcons(icons.copy(labelShadow = it)) }
        Choice("Label lines", listOf(1 to "One", 2 to "Two"), icons.labelLines) { saveIcons(icons.copy(labelLines = it)) }
        Text(
            "Hold any app and pick Edit name and icon to change just that one.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = Bob.Space.sm),
        )
    }

    Group("App drawer") {
        Pick("Columns", listOf(0 to "Fit to width") + (4..10).map { it to "$it" }, icons.drawerColumns) { saveIcons(icons.copy(drawerColumns = it)) }
        Choice("Sort", DrawerSort.entries.map { it to it.label }, icons.drawerSort) { saveIcons(icons.copy(drawerSort = it)) }
        Choice("Hidden apps", listOf(false to "Keep hidden", true to "Show all"), icons.drawerShowHidden) { saveIcons(icons.copy(drawerShowHidden = it)) }
        Row(Modifier.fillMaxWidth().padding(horizontal = Bob.Space.sm), horizontalArrangement = Arrangement.End) {
            androidx.compose.material3.OutlinedButton(onClick = { hiddenDialog = true }) { Text("Choose hidden apps") }
        }
    }

    Group("Top of the desktop") {
        Choice("Clock", listOf("large" to "Large", "small" to "Small", "hidden" to "Hidden"), look.clock) { saveLook(look.copy(clock = it)) }
        Choice("Search bar", listOf(true to "Show", false to "Hide"), look.search) { saveLook(look.copy(search = it)) }
        Choice("Workspaces", listOf(true to "Show", false to "Hide"), look.showWorkspaces) { saveLook(look.copy(showWorkspaces = it)) }
    }

    Group("Desktop gestures") {
        Pick("Swipe up", look.swipeUp) { saveLook(look.copy(swipeUp = it)) }
        Pick("Swipe down", look.swipeDown) { saveLook(look.copy(swipeDown = it)) }
        Pick("Double tap", look.doubleTap) { saveLook(look.copy(doubleTap = it)) }
        Pick("Pinch in", look.pinch) { saveLook(look.copy(pinch = it)) }
        Pick("Two fingers up", look.twoFingerUp) { saveLook(look.copy(twoFingerUp = it)) }
        Pick("Two fingers down", look.twoFingerDown) { saveLook(look.copy(twoFingerDown = it)) }
    }

    Group("Bottom bar") {
        Choice("Bottom bar", listOf(true to "On", false to "Off"), dockOn) {
            dockOn = it; DockPins.setDockEnabled(context, it); refreshDock()
        }
        Choice("Over apps", BarInApps.entries.map { it to it.label }, barInApps) {
            barInApps = it; DockPins.setInApps(context, it); refreshDock()
        }
        Choice("Tap opens apps", listOf(false to "Full screen", true to "In a window"), dockWindows) {
            dockWindows = it; DockPins.setOpensInWindow(context, it)
        }
        Text(
            "Pin apps: hold an app on Home or in Apps and tap Pin to bar. Hold an app on the bar to unpin or move it. " +
                "Auto-hide keeps apps truly full screen: swipe up from the bottom edge to bring the bar back for a few seconds. " +
                "Slim and Full always show, so they cover the bottom of the app.",
            color = Secondary, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = Bob.Space.sm, end = Bob.Space.sm, bottom = Bob.Space.sm),
        )
    }

    Group("Status bar") {
        Choice("Top status bar", listOf(false to "Show", true to "Hide"), hideStatus) {
            hideStatus = it; ShellPrefs.setHideStatusBar(context, it); BobShellService.instance?.applyStatusBar()
        }
        Text(
            if (com.bobos.shell.shell.Privileged.ready) "When hidden, the clock, battery and notifications are in Bob OS's bottom bar."
            else "Hidden on Bob OS's own screens. Other apps decide for themselves on Android 12; Bob Power can empty it everywhere.",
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

    Group("Staying on") {
        var keep by remember { mutableStateOf(ShellPrefs.keepShellOn(context)) }
        Choice("If Huawei turns Bob OS Shell off", listOf(true to "Turn it back on", false to "Leave it off"), keep) {
            keep = it; ShellPrefs.setKeepShellOn(context, it)
        }
        Text(
            if (com.bobos.shell.keyboard.KeyboardSetup.canWriteSecure(context)) "Bob OS checks each time you go Home."
            else "Needs the one-time permission grant from Bugjaeger or a computer. Without it, turn the shell on again in Accessibility.",
            color = Secondary, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = Bob.Space.sm, end = Bob.Space.sm, bottom = Bob.Space.sm),
        )
    }

    Group("Bob Power (optional extra)") {
        val ready = com.bobos.shell.shell.Privileged.ready
        Row(Modifier.fillMaxWidth().heightIn(min = Bob.Size.row).padding(horizontal = Bob.Space.sm, vertical = Bob.Space.xs), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (ready) "Running" else "Not running", color = Label, style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Not needed for Bob OS. Adds: moving windows that are already open, truly closing apps, and the exact list of open windows.",
                    color = Secondary, style = MaterialTheme.typography.bodySmall,
                )
            }
            if (!ready) {
                Button(onClick = {
                    context.startActivity(
                        Intent(context, com.bobos.shell.MainActivity::class.java)
                            .putExtra("skip_setup", true).putExtra("page", "Windows").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }) { Text("Set up") }
            }
        }
    }

    }
}
