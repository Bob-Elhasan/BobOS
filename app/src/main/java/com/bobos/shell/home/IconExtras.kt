package com.bobos.shell.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.bobos.shell.core.AppEntry
import com.bobos.shell.shell.BobNotificationService
import com.bobos.shell.ui.Bob

/** Unread notifications per app, from Bob OS's notification access. */
@Composable
fun badgeCount(pkg: String): Int = BobNotificationService.items.value.count { it.packageName == pkg }

/** A dot or count on the icon's top-right corner, per the badge setting. */
@Composable
fun IconBadge(pkg: String, style: BadgeStyle, iconSize: Dp, modifier: Modifier = Modifier) =
    CountBadge(if (style == BadgeStyle.OFF) 0 else badgeCount(pkg), style, iconSize, modifier)

@Composable
fun CountBadge(count: Int, style: BadgeStyle, iconSize: Dp, modifier: Modifier = Modifier) {
    if (style == BadgeStyle.OFF || count <= 0) return
    val colors = MaterialTheme.colorScheme
    if (style == BadgeStyle.DOT) {
        Box(modifier.size(iconSize * 0.22f).clip(CircleShape).background(colors.error).border(Bob.Size.stroke, colors.surface, CircleShape))
    } else {
        Box(
            modifier
                .heightIn(min = iconSize * 0.3f)
                .widthIn(min = iconSize * 0.3f)
                .clip(CircleShape)
                .background(colors.error)
                .padding(horizontal = Bob.Space.xs),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (count > 99) "99+" else "$count", color = colors.onError, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

/** An app's name under its icon, in the label style chosen in Customize. */
@Composable
fun AppLabel(text: String, look: IconLook, onWallpaper: Boolean, color: Color = Color.Unspecified, modifier: Modifier = Modifier) {
    val base = MaterialTheme.typography.bodySmall.copy(fontSize = look.labelSp.sp, lineHeight = (look.labelSp + 3).sp)
    Text(
        text,
        modifier,
        color = if (color != Color.Unspecified) color else if (onWallpaper) Bob.Wallpaper.text else MaterialTheme.colorScheme.onSurface,
        style = if (onWallpaper && look.labelShadow) base.copy(shadow = Bob.Wallpaper.shadow) else base,
        maxLines = look.labelLines,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
    )
}

/** Rename an app and pick its icon from any installed icon pack. */
@Composable
fun EditAppDialog(app: AppEntry, onDone: () -> Unit) {
    val context = LocalContext.current
    val original = remember {
        runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(app.packageName, 0)).toString() }.getOrNull()
    }
    var name by remember { mutableStateOf(AppOverrides.label(context, app.packageName) ?: app.label) }
    val packs = remember { IconPacks.installed(context) }
    var pack by remember { mutableStateOf(packs.firstOrNull()) }
    var choosePack by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(AppOverrides.icon(context, app.packageName)) }
    val names = remember(pack) { pack?.let { IconPacks.names(context, it.pkg) }.orEmpty() }
    var swipe by remember { mutableStateOf(AppOverrides.swipeUp(context, app.packageName)) }
    var chooseSwipe by remember { mutableStateOf(false) }
    val others = remember { AppCatalog.apps(context).filter { it.packageName != app.packageName } }

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Edit ${app.label}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Bob.Space.md)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Swipe up on the icon", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Box {
                        OutlinedButton(onClick = { chooseSwipe = true }) {
                            Text(swipe?.let { s -> others.firstOrNull { it.packageName == s }?.label } ?: "Does nothing")
                        }
                        DropdownMenu(chooseSwipe, { chooseSwipe = false }, Modifier.heightIn(max = 360.dp)) {
                            DropdownMenuItem(text = { Text("Does nothing") }, onClick = { swipe = null; chooseSwipe = false })
                            others.forEach { o ->
                                DropdownMenuItem(text = { Text("Opens ${o.label}") }, onClick = { swipe = o.packageName; chooseSwipe = false })
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Bob.Space.sm)) {
                    Text("Icon", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { chosen = null }) { Text(if (chosen == null) "Default ✓" else "Default") }
                    if (packs.isNotEmpty()) {
                        Box {
                            OutlinedButton(onClick = { choosePack = true }) { Text(pack?.label ?: "Icon pack") }
                            DropdownMenu(choosePack, { choosePack = false }) {
                                packs.forEach { p -> DropdownMenuItem(text = { Text(p.label) }, onClick = { pack = p; choosePack = false }) }
                            }
                        }
                    }
                }
                if (packs.isEmpty()) {
                    Text(
                        "To pick a different icon, install an icon pack from the app store, then come back here.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    OutlinedTextField(filter, { filter = it }, label = { Text("Find an icon") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    val shown = remember(names, filter) { names.filter { it.contains(filter.trim().lowercase().replace(' ', '_')) }.take(240) }
                    LazyVerticalGrid(GridCells.Adaptive(64.dp), Modifier.heightIn(max = 300.dp)) {
                        items(shown, key = { it }) { n ->
                            val ref = "${pack!!.pkg}/$n"
                            val bmp = remember(ref) { IconPacks.drawable(context, pack!!.pkg, n)?.toBitmap(128, 128) }
                            Box(
                                Modifier.padding(Bob.Space.xs).size(56.dp).clip(Bob.Shape.md)
                                    .then(if (chosen == ref) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
                                    .clickable { chosen = ref },
                                contentAlignment = Alignment.Center,
                            ) { bmp?.let { Image(it.asImageBitmap(), n, Modifier.size(44.dp)) } }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                AppOverrides.setLabel(context, app.packageName, name.trim().takeIf { it.isNotEmpty() && it != original })
                AppOverrides.setIcon(context, app.packageName, chosen)
                AppOverrides.setSwipeUp(context, app.packageName, swipe)
                onDone()
            }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = {
                AppOverrides.setLabel(context, app.packageName, null)
                AppOverrides.setIcon(context, app.packageName, null)
                AppOverrides.setSwipeUp(context, app.packageName, null)
                onDone()
            }) { Text("Reset") }
        },
    )
}

/** Tick apps to hide them from All apps. They still open from search. */
@Composable
fun HiddenAppsDialog(onDone: () -> Unit) {
    val context = LocalContext.current
    val apps = remember { AppCatalog.apps(context).filterNot { Shortcuts.isShortcut(it.packageName) } }
    var hidden by remember { mutableStateOf(AppOverrides.hidden(context)) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Hidden apps") },
        text = {
            Column {
                Text(
                    "Hidden apps don't show in All apps, but still come up when you search.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Bob.Space.sm))
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(apps, key = { it.packageName + "/" + it.activity }) { app ->
                        val on = app.packageName in hidden
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                AppOverrides.setHidden(context, app.packageName, !on)
                                hidden = AppOverrides.hidden(context)
                            }.padding(vertical = Bob.Space.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val icon = remember(app.packageName) { AppCatalog.icon(context, app.packageName) }
                            icon?.let { Image(it.asImageBitmap(), null, Modifier.size(Bob.Size.icon + Bob.Space.sm)) }
                            Spacer(Modifier.size(Bob.Space.md))
                            Text(app.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            Checkbox(on, onCheckedChange = null)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Done") } },
    )
}
