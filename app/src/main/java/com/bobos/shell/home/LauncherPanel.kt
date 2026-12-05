package com.bobos.shell.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.bobos.shell.core.AppEntry
import com.bobos.shell.core.Snap
import com.bobos.shell.ui.Bob
import com.bobos.shell.ui.BobPanel

private val CELL = 116.dp

/**
 * The Bob OS launcher: one search field over every app. It is the same panel on
 * the home screen and over any app, and it is fully usable from the keyboard:
 * type to filter, arrows to move, Enter to open, Shift+Enter to open in a window,
 * Ctrl+Enter to ask the assistant, Esc to close.
 */
@Composable
fun LauncherPanel(
    apps: List<AppEntry>,
    actions: AppActions,
    workspaces: List<Workspace>,
    assistantName: String,
    onWorkspace: (Workspace) -> Unit,
    onAsk: (String) -> Unit,
    onClose: () -> Unit,
    initialQuery: String = "",
) {
    val colors = MaterialTheme.colorScheme
    // Key hints only make sense with a real keyboard attached.
    val keys = androidx.compose.ui.platform.LocalConfiguration.current.keyboard == android.content.res.Configuration.KEYBOARD_QWERTY
    var field by remember { mutableStateOf(TextFieldValue(initialQuery, TextRange(initialQuery.length))) }
    val query = field.text
    var selected by remember { mutableIntStateOf(0) }
    var columns by remember { mutableIntStateOf(6) }
    val focus = remember { FocusRequester() }
    val grid = rememberLazyGridState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val iconLook = remember(AppCatalog.version.intValue) { IconLookStore.get(context) }
    val shown = remember(query, apps, iconLook) {
        if (query.isNotBlank()) {
            // Search finds hidden apps too.
            AppCatalog.rank(apps, query)
        } else {
            val hidden = if (iconLook.drawerShowHidden) emptySet() else AppOverrides.hidden(context)
            val visible = AppCatalog.rank(apps, query).filterNot { it.packageName in hidden }
            if (iconLook.drawerSort == DrawerSort.RECENT) {
                val order = com.bobos.shell.shell.RecentApps.order(context).withIndex().associate { it.value to it.index }
                visible.sortedWith(compareBy<com.bobos.shell.core.AppEntry> { order[it.packageName] ?: Int.MAX_VALUE }.thenBy { it.label.lowercase() })
            } else {
                visible
            }
        }
    }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(query) { selected = 0 }
    LaunchedEffect(selected, shown.size) {
        // Keep the keyboard selection on screen.
        if (shown.isNotEmpty() && grid.layoutInfo.visibleItemsInfo.none { it.key == tileKey(shown[selected.coerceIn(0, shown.lastIndex)]) }) {
            grid.scrollToItem((selected.coerceIn(0, shown.lastIndex) + if (query.isBlank() && workspaces.isNotEmpty()) 1 else 0).coerceAtLeast(0))
        }
    }

    fun move(by: Int) {
        if (shown.isEmpty()) return
        selected = (selected + by).coerceIn(0, shown.lastIndex)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.scrim.copy(alpha = Bob.SCRIM_ALPHA))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
            .padding(horizontal = Bob.Space.xl, vertical = Bob.Space.xxxl),
        contentAlignment = Alignment.TopCenter,
    ) {
        BobPanel(
            Modifier
                .widthIn(max = 980.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                // Taps inside the panel must not fall through to the scrim.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = Bob.Space.xl),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Search, null, Modifier.size(Bob.Size.icon), tint = colors.onSurfaceVariant)
                    Spacer(Modifier.width(Bob.Space.lg))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text("Search apps", style = MaterialTheme.typography.titleLarge, color = colors.onSurfaceVariant, maxLines = 1)
                        }
                        BasicTextField(
                            value = field,
                            onValueChange = { field = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleLarge.copy(color = colors.onSurface),
                            cursorBrush = SolidColor(colors.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { shown.getOrNull(selected)?.let { actions.open(it, null) } }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focus)
                                .onPreviewKeyEvent { e ->
                                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (e.key) {
                                        Key.Escape, Key.Back -> {
                                            if (query.isNotEmpty() && e.key == Key.Escape) field = TextFieldValue("") else onClose()
                                            true
                                        }
                                        Key.DirectionDown -> { move(columns); true }
                                        Key.DirectionUp -> { move(-columns); true }
                                        Key.DirectionRight -> { move(1); true }
                                        Key.DirectionLeft -> { move(-1); true }
                                        Key.Tab -> { move(if (e.isShiftPressed) -1 else 1); true }
                                        Key.Enter, Key.NumPadEnter -> {
                                            val app = shown.getOrNull(selected)
                                            when {
                                                e.isCtrlPressed && query.isNotBlank() -> onAsk(query)
                                                app == null -> if (query.isNotBlank()) onAsk(query)
                                                e.isShiftPressed -> actions.open(app, Snap.CENTER)
                                                else -> actions.open(app, null)
                                            }
                                            true
                                        }
                                        else -> false
                                    }
                                },
                        )
                    }
                    if (keys) {
                        Spacer(Modifier.width(Bob.Space.lg))
                        KeyHint("Esc")
                    }
                }
                HorizontalDivider(color = colors.outlineVariant)

                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    columns = if (iconLook.drawerColumns > 0) iconLook.drawerColumns else (maxWidth / CELL).toInt().coerceAtLeast(3)
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = grid,
                        contentPadding = PaddingValues(Bob.Space.lg),
                        verticalArrangement = Arrangement.spacedBy(Bob.Space.xs),
                        horizontalArrangement = Arrangement.spacedBy(Bob.Space.xs),
                    ) {
                        if (query.isBlank() && workspaces.isNotEmpty()) {
                            item(key = "workspaces", span = { GridItemSpan(maxLineSpan) }) {
                                LazyRow(
                                    Modifier.padding(bottom = Bob.Space.md),
                                    horizontalArrangement = Arrangement.spacedBy(Bob.Space.sm),
                                    contentPadding = PaddingValues(horizontal = Bob.Space.xs),
                                ) {
                                    items(workspaces, key = { it.name }) { w ->
                                        AssistChip(onClick = { onWorkspace(w) }, label = { Text(w.name) })
                                    }
                                }
                            }
                        }
                        itemsIndexed(shown, key = { _, app -> tileKey(app) }) { i, app ->
                            AppTile(app, actions, Bob.Size.appIcon, onWallpaper = false, selected = i == selected)
                        }
                        if (shown.isEmpty()) {
                            item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    "No app is called \"$query\".",
                                    Modifier.padding(Bob.Space.lg),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = colors.outlineVariant)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Bob.Size.row).padding(horizontal = Bob.Space.xl),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Bob.Space.lg),
                ) {
                    if (query.isNotBlank()) {
                        Row(
                            Modifier
                                .clip(Bob.Shape.sm)
                                .clickable { onAsk(query) }
                                .heightIn(min = Bob.Size.touch)
                                .padding(horizontal = Bob.Space.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.AutoAwesome, null, Modifier.size(Bob.Size.iconSmall), tint = colors.primary)
                            Spacer(Modifier.width(Bob.Space.sm))
                            Text("Ask $assistantName", style = MaterialTheme.typography.labelLarge, color = colors.primary)
                            if (keys) {
                                Spacer(Modifier.width(Bob.Space.sm))
                                KeyHint("Ctrl")
                                Spacer(Modifier.width(Bob.Space.xs))
                                KeyHint("Enter")
                            }
                        }
                    } else {
                        Text("${apps.size} apps", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    Spacer(Modifier.weight(1f))
                    if (keys) {
                        KeyHint("Enter")
                        Text("Open", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        KeyHint("Shift")
                        KeyHint("Enter")
                        Text("In a window", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    } else {
                        Text("Hold an app for more", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun tileKey(app: AppEntry) = app.packageName + "/" + app.activity

/** A small key cap, used for keyboard hints. */
@Composable
fun KeyHint(label: String) {
    val colors = MaterialTheme.colorScheme
    Text(
        label,
        Modifier
            .clip(Bob.Shape.xs)
            .background(colors.surfaceContainerHighest)
            .padding(horizontal = Bob.Space.sm, vertical = Bob.Space.xxs),
        style = MaterialTheme.typography.labelSmall,
        color = colors.onSurfaceVariant,
    )
}
