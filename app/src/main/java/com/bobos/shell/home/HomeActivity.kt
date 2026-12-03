package com.bobos.shell.home

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.bobos.shell.MainActivity
import com.bobos.shell.lab.AppEntry
import com.bobos.shell.lab.Snap
import com.bobos.shell.lab.WindowLauncher
import com.bobos.shell.shell.BobShellService
import com.bobos.shell.shell.DockPins
import com.bobos.shell.ui.BobGlass
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Label = Color(0xF5FFFFFF)
private val Secondary = Color(0xA3FFFFFF)
private val GlassFill = Color(0x8C1C1F26)
private val ControlFill = Color(0x1FFFFFFF)
private val Accent = Color(BobGlass.ACCENT)
private val Rim = Brush.linearGradient(listOf(Color(0x66FFFFFF), Color(0x0FFFFFFF)))

/**
 * Bob OS home screen. Set it as the default home app in Huawei's Default apps
 * settings. Huawei's launcher stays installed: it still runs system recents
 * and gestures.
 */
class HomeActivity : ComponentActivity() {

    private val state = HomeState()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            // Home never closes: Back only dismisses panels.
            override fun handleOnBackPressed() = state.dismissAll()
        })
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Accent)) { Home(state) }
        }
        handleDebug(intent)
    }

    /**
     * Debug builds only: lets the cloud emulator open panels for screenshots,
     * e.g. `am start -n com.bobos.shell/.home.HomeActivity --es bob_debug allapps`.
     */
    private fun handleDebug(intent: Intent?) {
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val cmd = intent?.getStringExtra("bob_debug") ?: return
        if (!debuggable) return
        state.dismissAll()
        when {
            cmd == "allapps" -> state.allApps = true
            cmd == "workspace" -> state.newWorkspace = true
            cmd.startsWith("search:") -> state.query = cmd.removePrefix("search:")
            cmd == "focus" -> state.focusSearch++
        }
    }

    override fun onResume() {
        super.onResume()
        state.reload++
    }

    /** Home pressed while already home: close panels, like iOS. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        state.dismissAll()
        handleDebug(intent)
    }

    /** Blur the wallpaper behind All Apps when the firmware allows it. */
    fun setWallpaperBlur(on: Boolean) {
        if (!BobGlass.crossWindowBlurEnabled(this)) return
        runCatching {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = if (on) (40 * resources.displayMetrics.density).toInt() else 0 }
        }
    }
}

class HomeState {
    var query by mutableStateOf("")
    var allApps by mutableStateOf(false)
    var newWorkspace by mutableStateOf(false)
    var reload by mutableIntStateOf(0)
    var focusSearch by mutableIntStateOf(0)

    fun dismissAll() {
        query = ""
        allApps = false
        newWorkspace = false
    }
}

// ------------------------------------------------------------------ screen

@Composable
private fun Home(state: HomeState) {
    val context = LocalContext.current
    val activity = context as HomeActivity
    val searchFocus = remember { FocusRequester() }
    var toast by remember { mutableStateOf<String?>(null) }

    val reload = state.reload
    val apps = remember(reload) { AppCatalog.apps(context, reload = true) }
    var favorites by remember(reload) { mutableStateOf(HomePrefs.favorites(context)) }
    var workspaces by remember(reload) { mutableStateOf(HomePrefs.workspaces(context)) }

    fun refreshLists() {
        favorites = HomePrefs.favorites(context)
        workspaces = HomePrefs.workspaces(context)
    }

    LaunchedEffect(state.allApps) { activity.setWallpaperBlur(state.allApps) }
    LaunchedEffect(state.focusSearch) { if (state.focusSearch > 0) runCatching { searchFocus.requestFocus() } }
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2200)
            toast = null
        }
    }

    val actions = AppActions(
        open = { app, snap ->
            val r = if (snap == null) WindowLauncher.launchNormal(context, app).map { "" } else WindowLauncher.launchSnapped(context, app, snap)
            r.onFailure { toast = "Couldn't open ${app.label}" }
            state.dismissAll()
        },
        toggleFavorite = { app ->
            HomePrefs.toggleFavorite(context, app.packageName)
            refreshLists()
        },
        toggleDock = { app ->
            DockPins.toggle(context, app)
            BobShellService.instance?.syncDock()
            toast = if (DockPins.isPinned(context, app)) "Pinned ${app.label} to the dock" else "Unpinned ${app.label}"
        },
        info = { app ->
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}")))
        },
        uninstall = { app ->
            context.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}")))
        },
        isFavorite = { app -> app.packageName in favorites },
        isDocked = { app -> DockPins.isPinned(context, app) },
    )

    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { e ->
                // Type anywhere on home to search, like Spotlight.
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (e.key == Key.Escape) {
                    state.dismissAll()
                    return@onPreviewKeyEvent true
                }
                val cp = e.utf16CodePoint
                if (!e.isCtrlPressed && state.query.isEmpty() && cp > 32 && !state.newWorkspace) {
                    state.query = String(Character.toChars(cp))
                    searchFocus.requestFocus()
                    return@onPreviewKeyEvent true
                }
                false
            },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(start = 40.dp, end = 40.dp, top = 28.dp, bottom = 110.dp),
        ) {
            TopBar(onSwitcher = { BobShellService.instance?.toggleSwitcher() ?: run { toast = "Turn on Bob OS Shell in Accessibility" } })
            Spacer(Modifier.height(28.dp))
            SearchField(state, searchFocus) { results ->
                results.firstOrNull()?.let { actions.open(it, null) }
            }
            Spacer(Modifier.height(28.dp))

            if (state.query.isNotBlank()) {
                val results = remember(state.query, reload) { AppCatalog.search(context, state.query) }
                SectionTitle("Results")
                AppGrid(results.take(24), actions)
            } else {
                SectionTitle("Workspaces", action = "New workspace") { state.newWorkspace = true }
                WorkspaceRow(
                    workspaces,
                    onLaunch = { w -> HomePrefs.launch(context, w) { toast = it } },
                    onDelete = { w ->
                        HomePrefs.removeWorkspace(context, w.name)
                        refreshLists()
                    },
                    onNew = { state.newWorkspace = true },
                )
                Spacer(Modifier.height(24.dp))
                SectionTitle("Favorites", action = "All apps") { state.allApps = true }
                val favApps = favorites.mapNotNull { pkg -> apps.firstOrNull { it.packageName == pkg } }
                if (favApps.isEmpty()) {
                    Text(
                        "Open All apps and long-press, right-click or pen-press an app to add it here.",
                        color = Secondary,
                        fontSize = 15.sp,
                    )
                } else {
                    AppGrid(favApps, actions)
                }
            }
        }

        AnimatedVisibility(
            visible = state.allApps,
            enter = fadeIn(spring(stiffness = BobGlass.springDefault.stiffness)) + scaleIn(spring(stiffness = BobGlass.springDefault.stiffness), initialScale = 0.96f),
            exit = fadeOut(spring(stiffness = BobGlass.springSnappy.stiffness)) + scaleOut(spring(stiffness = BobGlass.springSnappy.stiffness), targetScale = 0.96f),
        ) {
            AllAppsPanel(apps, actions) { state.allApps = false }
        }

        if (state.newWorkspace) {
            NewWorkspaceDialog(apps, onDismiss = { state.newWorkspace = false }) { w ->
                HomePrefs.addWorkspace(context, w)
                refreshLists()
                state.newWorkspace = false
                toast = "Saved ${w.name}"
            }
        }

        toast?.let {
            Box(Modifier.fillMaxSize().padding(bottom = 120.dp), contentAlignment = Alignment.BottomCenter) {
                Text(
                    it,
                    color = Label,
                    modifier = Modifier.clip(RoundedCornerShape(BobGlass.Radius.SM.dp)).background(Color(0xE61C1F26)).padding(horizontal = 18.dp, vertical = 12.dp),
                )
            }
        }
    }
}

// --------------------------------------------------------------- top bar

@Composable
private fun TopBar(onSwitcher: () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            delay(1000L * (60 - (now.time / 1000 % 60)))
        }
    }
    Row(verticalAlignment = Alignment.Bottom) {
        Column {
            Text(
                SimpleDateFormat("HH:mm", Locale.getDefault()).format(now),
                color = Label,
                fontSize = 64.sp,
                fontWeight = FontWeight.Light,
                letterSpacing = (-0.03).em,
            )
            Text(
                SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now),
                color = Secondary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        Spacer(Modifier.weight(1f))
        GlassPill("App switcher", onSwitcher)
        Spacer(Modifier.width(10.dp))
        GlassPill("Bob OS settings") {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

@Composable
private fun GlassPill(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(BobGlass.Radius.SM.dp))
            .background(GlassFill)
            .border(1.dp, Rim, RoundedCornerShape(BobGlass.Radius.SM.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) { Text(label, color = Label, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false) }
}

@Composable
private fun SectionTitle(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Label, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em, maxLines = 1)
        Spacer(Modifier.weight(1f))
        if (action != null) {
            Text(action, color = Accent, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clickable(onClick = onAction).padding(6.dp))
        }
    }
}

// ---------------------------------------------------------------- search

@Composable
private fun SearchField(state: HomeState, focus: FocusRequester, onSubmit: (List<AppEntry>) -> Unit) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(50)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .widthIn(max = 620.dp)
                .fillMaxWidth()
                .clip(shape)
                .background(GlassFill)
                .border(1.dp, Rim, shape)
                .padding(horizontal = 22.dp, vertical = 14.dp),
        ) {
            if (state.query.isEmpty()) Text("Search apps", color = Secondary, fontSize = 17.sp, maxLines = 1)
            BasicTextField(
                value = state.query,
                onValueChange = { state.query = it },
                singleLine = true,
                textStyle = TextStyle(color = Label, fontSize = 17.sp),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onSubmit(AppCatalog.search(context, state.query)) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) {
                            val results = AppCatalog.search(context, state.query)
                            if (e.isShiftPressed) {
                                results.firstOrNull()?.let { WindowLauncher.launchSnapped(context, it, Snap.CENTER) }
                                state.dismissAll()
                            } else {
                                onSubmit(results)
                            }
                            true
                        } else {
                            false
                        }
                    },
            )
        }
    }
}

// ------------------------------------------------------------- app icons

private class AppActions(
    val open: (AppEntry, Snap?) -> Unit,
    val toggleFavorite: (AppEntry) -> Unit,
    val toggleDock: (AppEntry) -> Unit,
    val info: (AppEntry) -> Unit,
    val uninstall: (AppEntry) -> Unit,
    val isFavorite: (AppEntry) -> Boolean,
    val isDocked: (AppEntry) -> Boolean,
)

@Composable
private fun AppGrid(apps: List<AppEntry>, actions: AppActions) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 108.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(apps, key = { it.packageName + "/" + it.activity }) { AppIcon(it, actions) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppIcon(app: AppEntry, actions: AppActions) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (hovered) 1.08f else 1f, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium), label = "hover")

    Box {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(BobGlass.Radius.MD.dp))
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
                .padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppCatalog.icon(context, app.packageName)?.let {
                Image(it.asImageBitmap(), app.label, Modifier.size(60.dp).graphicsLayer { scaleX = scale; scaleY = scale })
            }
            Spacer(Modifier.height(8.dp))
            Text(app.label, color = Label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 4.dp))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Open") }, onClick = { menu = false; actions.open(app, null) })
            DropdownMenuItem(text = { Text("Open in a window") }, onClick = { menu = false; actions.open(app, Snap.CENTER) })
            DropdownMenuItem(text = { Text("Snap left") }, onClick = { menu = false; actions.open(app, Snap.LEFT) })
            DropdownMenuItem(text = { Text("Snap right") }, onClick = { menu = false; actions.open(app, Snap.RIGHT) })
            DropdownMenuItem(
                text = { Text(if (actions.isFavorite(app)) "Remove from Favorites" else "Add to Favorites") },
                onClick = { menu = false; actions.toggleFavorite(app) },
            )
            DropdownMenuItem(
                text = { Text(if (actions.isDocked(app)) "Unpin from dock" else "Pin to dock") },
                onClick = { menu = false; actions.toggleDock(app) },
            )
            DropdownMenuItem(text = { Text("App info") }, onClick = { menu = false; actions.info(app) })
            DropdownMenuItem(text = { Text("Uninstall") }, onClick = { menu = false; actions.uninstall(app) })
        }
    }
}

// -------------------------------------------------------------- all apps

@Composable
private fun AllAppsPanel(apps: List<AppEntry>, actions: AppActions, onClose: () -> Unit) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val shape = RoundedCornerShape(BobGlass.Radius.LG.dp)
    val shown = remember(filter, apps) { if (filter.isBlank()) apps else AppCatalog.search(context, filter) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth(0.86f)
                .fillMaxHeight(0.84f)
                .clip(shape)
                .background(Color(0xBF14161B))
                .border(1.dp, Rim, shape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(28.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("All apps", color = Label, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.015).em)
                Spacer(Modifier.width(20.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(ControlFill)
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                ) {
                    if (filter.isEmpty()) Text("Search ${apps.size} apps", color = Secondary, fontSize = 16.sp, maxLines = 1)
                    BasicTextField(
                        value = filter,
                        onValueChange = { filter = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Label, fontSize = 16.sp),
                        cursorBrush = SolidColor(Accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { shown.firstOrNull()?.let { actions.open(it, null) } }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                Spacer(Modifier.width(16.dp))
                Text("Done", color = Accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onClose).padding(8.dp))
            }
            Spacer(Modifier.height(20.dp))
            AppGrid(shown, actions)
        }
    }
}

// ------------------------------------------------------------ workspaces

@Composable
private fun WorkspaceRow(list: List<Workspace>, onLaunch: (Workspace) -> Unit, onDelete: (Workspace) -> Unit, onNew: () -> Unit) {
    val context = LocalContext.current
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(list, key = { it.name }) { w ->
            var menu by remember { mutableStateOf(false) }
            Box {
                Column(
                    Modifier
                        .width(220.dp)
                        .clip(RoundedCornerShape(BobGlass.Radius.MD.dp))
                        .background(GlassFill)
                        .border(1.dp, Rim, RoundedCornerShape(BobGlass.Radius.MD.dp))
                        .combinedClickableCompat(onClick = { onLaunch(w) }, onLongClick = { menu = true })
                        .padding(14.dp),
                ) {
                    Text(w.name, color = Label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        w.slots.forEach { (pkg, _) ->
                            AppCatalog.icon(context, pkg)?.let { Image(it.asImageBitmap(), null, Modifier.size(28.dp)) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("${w.slots.size} windows", color = Secondary, fontSize = 12.sp)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Open") }, onClick = { menu = false; onLaunch(w) })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete(w) })
                }
            }
        }
        item {
            Box(
                Modifier
                    .width(160.dp)
                    .heightIn(min = 94.dp)
                    .clip(RoundedCornerShape(BobGlass.Radius.MD.dp))
                    .border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(BobGlass.Radius.MD.dp))
                    .clickable(onClick = onNew)
                    .padding(14.dp),
                contentAlignment = Alignment.Center,
            ) { Text("+ New workspace", color = Secondary, fontSize = 15.sp) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLongClick: () -> Unit) =
    this.combinedClickable(onClick = onClick, onLongClick = onLongClick)

@Composable
private fun NewWorkspaceDialog(apps: List<AppEntry>, onDismiss: () -> Unit, onSave: (Workspace) -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var layout by remember { mutableStateOf(WorkspaceLayout.HALVES) }
    val picks = remember { mutableStateOf(mapOf<Int, AppEntry>()) }
    var picking by remember { mutableStateOf<Int?>(null) }
    var filter by remember { mutableStateOf("") }
    val shape = RoundedCornerShape(BobGlass.Radius.LG.dp)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(720.dp)
                .heightIn(max = 760.dp)
                .clip(shape)
                .background(Color(0xF014161B))
                .border(1.dp, Rim, shape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(28.dp),
        ) {
            Text("New workspace", color = Label, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Text("Apps that open together, each in its own window.", color = Secondary, fontSize = 15.sp)
            Spacer(Modifier.height(18.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(BobGlass.Radius.SM.dp)).background(ControlFill).padding(14.dp)) {
                if (name.isEmpty()) Text("Name, for example Writing", color = Secondary, fontSize = 16.sp)
                BasicTextField(name, { name = it }, singleLine = true, textStyle = TextStyle(color = Label, fontSize = 16.sp), cursorBrush = SolidColor(Accent), modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(16.dp))
            Text("Layout", color = Label, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(WorkspaceLayout.entries.toList()) { l ->
                    val selected = l == layout
                    Text(
                        l.label,
                        color = if (selected) Color.White else Label,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(BobGlass.Radius.SM.dp))
                            .background(if (selected) Accent else ControlFill)
                            .clickable { layout = l; picks.value = picks.value.filterKeys { it < l.snaps.size } }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            layout.snaps.forEachIndexed { i, snap ->
                val app = picks.value[i]
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(BobGlass.Radius.SM.dp))
                        .background(if (picking == i) Color(0x333D8BFF) else ControlFill)
                        .clickable { picking = i; filter = "" }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(snap.label, color = Secondary, fontSize = 14.sp, modifier = Modifier.width(150.dp))
                    if (app != null) {
                        AppCatalog.icon(context, app.packageName)?.let { Image(it.asImageBitmap(), null, Modifier.size(24.dp)) }
                        Spacer(Modifier.width(8.dp))
                        Text(app.label, color = Label, fontSize = 15.sp)
                    } else {
                        Text("Choose app", color = Accent, fontSize = 15.sp)
                    }
                }
            }
            picking?.let { slot ->
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(ControlFill).padding(horizontal = 16.dp, vertical = 10.dp)) {
                    if (filter.isEmpty()) Text("Search apps", color = Secondary, fontSize = 15.sp)
                    BasicTextField(filter, { filter = it }, singleLine = true, textStyle = TextStyle(color = Label, fontSize = 15.sp), cursorBrush = SolidColor(Accent), modifier = Modifier.fillMaxWidth())
                }
                val list = remember(filter) { if (filter.isBlank()) apps else AppCatalog.search(context, filter) }
                LazyColumn(Modifier.heightIn(max = 220.dp)) {
                    items(list, key = { it.packageName + "/" + it.activity }) { a ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                picks.value = picks.value + (slot to a)
                                picking = null
                            }.padding(vertical = 8.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppCatalog.icon(context, a.packageName)?.let { Image(it.asImageBitmap(), null, Modifier.size(24.dp)) }
                            Spacer(Modifier.width(10.dp))
                            Text(a.label, color = Label, fontSize = 15.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row {
                Spacer(Modifier.weight(1f))
                Text("Cancel", color = Secondary, fontSize = 16.sp, modifier = Modifier.clickable(onClick = onDismiss).padding(10.dp))
                Spacer(Modifier.width(8.dp))
                val ready = name.isNotBlank() && picks.value.size == layout.snaps.size
                Text(
                    "Save workspace",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(BobGlass.Radius.SM.dp))
                        .background(if (ready) Accent else Accent.copy(alpha = 0.35f))
                        .clickable(enabled = ready) {
                            onSave(Workspace(name.trim(), layout.snaps.mapIndexed { i, s -> picks.value.getValue(i).packageName to s }))
                        }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
        }
    }
}
