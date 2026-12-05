package com.bobos.shell.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.bobos.shell.core.AppEntry
import com.bobos.shell.core.Snap
import com.bobos.shell.core.WindowLauncher
import com.bobos.shell.shell.BobShellService
import com.bobos.shell.shell.DockPins
import com.bobos.shell.ui.Bob

/** Everything an app icon can do, shared by the home screen and the launcher. */
class AppActions(
    val open: (AppEntry, Snap?) -> Unit,
    val toggleFavorite: (AppEntry) -> Unit,
    val toggleDock: (AppEntry) -> Unit,
    val info: (AppEntry) -> Unit,
    val uninstall: (AppEntry) -> Unit,
    val isFavorite: (AppEntry) -> Boolean,
    val isDocked: (AppEntry) -> Boolean,
)

/**
 * The standard actions. [onOpened] runs after an app was started (close the launcher),
 * [onChanged] after favorites, pins or shortcuts changed, [say] shows a short message.
 */
fun appActions(context: Context, say: (String) -> Unit, onChanged: () -> Unit, onOpened: () -> Unit) = AppActions(
    open = { app, snap ->
        val r = if (snap == null) WindowLauncher.launchNormal(context, app).map { "" } else WindowLauncher.launchSnapped(context, app, snap)
        r.onFailure { say("Couldn't open ${app.label}") }
        onOpened()
    },
    toggleFavorite = { app ->
        HomePrefs.toggleFavorite(context, app.packageName)
        say(if (HomePrefs.isFavorite(context, app.packageName)) "Added ${app.label} to the desktop" else "Removed ${app.label} from the desktop")
        onChanged()
    },
    toggleDock = { app ->
        DockPins.toggle(context, app)
        BobShellService.instance?.syncDock()
        say(if (DockPins.isPinned(context, app)) "Pinned ${app.label} to the bar" else "Unpinned ${app.label}")
        onChanged()
    },
    info = { app ->
        val pkg = Shortcuts.find(context, app.packageName)?.owner ?: app.packageName
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        onOpened()
    },
    uninstall = { app ->
        if (Shortcuts.isShortcut(app.packageName)) {
            Shortcuts.remove(context, app.packageName)
            onChanged()
        } else {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            onOpened()
        }
    },
    isFavorite = { app -> HomePrefs.isFavorite(context, app.packageName) },
    isDocked = { app -> DockPins.isPinned(context, app) },
)

/**
 * One app: icon over its name. Tap opens it; long-press, right-click or pen-press opens
 * the menu. [onWallpaper] draws the label for the desktop; otherwise for a panel.
 * [selected] is the keyboard selection in the launcher.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppTile(
    app: AppEntry,
    actions: AppActions,
    iconSize: Dp,
    onWallpaper: Boolean,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    extra: List<Pair<String, () -> Unit>> = emptyList(),
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val plate = when {
        selected -> colors.secondaryContainer
        hovered -> if (onWallpaper) Color.White.copy(alpha = 0.14f) else colors.surfaceContainerHighest
        else -> Color.Transparent
    }

    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(Bob.Shape.md)
                .background(plate)
                .then(if (selected) Modifier.border(Bob.Size.stroke, colors.primary, Bob.Shape.md) else Modifier)
                .hoverable(hover)
                .pointerInput(app.packageName) {
                    // Right mouse button opens the menu.
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                menu = true
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
                .combinedClickable(onClick = { actions.open(app, null) }, onLongClick = { menu = true })
                .padding(vertical = Bob.Space.md, horizontal = Bob.Space.xs),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val icon = remember(app.packageName, AppCatalog.version.intValue) { AppCatalog.icon(context, app.packageName) }
            val iconLook = remember(AppCatalog.version.intValue) { IconLookStore.get(context) }
            Box {
                if (icon != null) {
                    Image(icon.asImageBitmap(), null, Modifier.size(iconSize))
                } else {
                    Box(Modifier.size(iconSize).clip(Bob.Shape.md).background(colors.surfaceContainerHighest))
                }
                IconBadge(app.packageName, iconLook.badges, iconSize, Modifier.align(Alignment.TopEnd))
            }
            Spacer(Modifier.height(Bob.Space.sm))
            AppLabel(
                app.label, iconLook, onWallpaper = onWallpaper && !selected,
                color = if (selected) colors.onSecondaryContainer else androidx.compose.ui.graphics.Color.Unspecified,
            )
        }
        AppMenu(app, actions, menu, onDismiss = { menu = false }, extra = extra)
    }
}

@Composable
fun AppMenu(
    app: AppEntry,
    actions: AppActions,
    expanded: Boolean,
    onDismiss: () -> Unit,
    extra: List<Pair<String, () -> Unit>> = emptyList(),
) {
    val context = LocalContext.current
    var editApp by remember { mutableStateOf(false) }
    if (editApp) EditAppDialog(app) { editApp = false }
    val quick = remember(app.packageName, expanded) { if (expanded) AppShortcuts.forApp(context, app.packageName) else emptyList() }
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        @Composable
        fun item(label: String, run: () -> Unit) = DropdownMenuItem(text = { Text(label) }, onClick = { onDismiss(); run() })
        if (quick.isNotEmpty()) {
            quick.forEach { s -> item(AppShortcuts.label(s)) { AppShortcuts.start(context, s) } }
            HorizontalDivider()
        }
        item("Open") { actions.open(app, null) }
        item("Open in a window") { actions.open(app, Snap.CENTER) }
        item("Open on the left") { actions.open(app, Snap.LEFT) }
        item("Open on the right") { actions.open(app, Snap.RIGHT) }
        HorizontalDivider()
        item(if (actions.isFavorite(app)) "Remove from desktop" else "Add to desktop") { actions.toggleFavorite(app) }
        item(if (actions.isDocked(app)) "Unpin from bar" else "Pin to bar") { actions.toggleDock(app) }
        extra.forEach { (label, run) -> item(label, run) }
        if (!Shortcuts.isShortcut(app.packageName)) {
            item("Edit name and icon") { editApp = true }
            val hidden = AppOverrides.isHidden(context, app.packageName)
            item(if (hidden) "Show in All apps" else "Hide from All apps") { AppOverrides.setHidden(context, app.packageName, !hidden) }
        }
        HorizontalDivider()
        item("App info") { actions.info(app) }
        item(if (Shortcuts.isShortcut(app.packageName)) "Remove shortcut" else "Uninstall") { actions.uninstall(app) }
    }
}
