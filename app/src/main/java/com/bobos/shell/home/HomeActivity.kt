package com.bobos.shell.home

import androidx.compose.runtime.ReadOnlyComposable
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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import com.bobos.shell.MainActivity
import com.bobos.shell.core.AppEntry
import com.bobos.shell.core.Snap
import com.bobos.shell.core.WindowLauncher
import com.bobos.shell.shell.BobShellService
import com.bobos.shell.shell.DockPins
import com.bobos.shell.ui.BobGlass
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Label: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurface
private val Secondary: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val GlassFill: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerHigh
private val ControlFill: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerHighest
/** Text drawn straight on the wallpaper: always white with a soft shadow, like every launcher. */
private val OnWallpaper = Color.White
private val OnWallpaperDim = Color(0xE6FFFFFF)
private val WallpaperShadow = androidx.compose.ui.graphics.Shadow(Color(0x66000000), androidx.compose.ui.geometry.Offset(0f, 1f), 8f)

private val OnAccent: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimary

private val Accent: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
private val Rim: Brush
    @Composable @ReadOnlyComposable get() = SolidColor(MaterialTheme.colorScheme.outlineVariant)

/**
 * Bob OS home screen. Set it as the default home app in Huawei's Default apps
 * settings. Huawei's launcher stays installed: it still runs system recents
 * and gestures.
 */
class HomeActivity : ComponentActivity() {

    private val state = HomeState()
    val widgetHost by lazy { BobWidgetHost(applicationContext) }
    private var pendingWidget: Pair<Int, android.appwidget.AppWidgetProviderInfo>? = null

    override fun onStart() {
        super.onStart()
        runCatching { widgetHost.startListening() }
    }

    override fun onStop() {
        super.onStop()
        runCatching { widgetHost.stopListening() }
    }

    /** Adds a widget: asks Android for permission to bind it, runs its setup screen if it has one, then places it. */
    fun addWidget(info: android.appwidget.AppWidgetProviderInfo) {
        val id = widgetHost.allocateAppWidgetId()
        pendingWidget = id to info
        if (widgetManager(this).bindAppWidgetIdIfAllowed(id, info.provider)) {
            configureOrPlace(id, info)
        } else {
            @Suppress("DEPRECATION")
            startActivityForResult(
                Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_BIND)
                    .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider),
                REQ_BIND,
            )
        }
    }

    private fun configureOrPlace(id: Int, info: android.appwidget.AppWidgetProviderInfo) {
        if (info.configure != null) {
            runCatching { widgetHost.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIGURE, null) }
                .onFailure { place(id, info) }
        } else {
            place(id, info)
        }
    }

    private fun place(id: Int, info: android.appwidget.AppWidgetProviderInfo) {
        val (w, h) = WidgetStore.defaultSpan(info, resources.displayMetrics.density)
        val list = WidgetStore.load(this)
        val (col, row) = WidgetStore.firstFree(list, w, h)
        val updated = list + PlacedWidget(id, col, row, w, h)
        WidgetStore.save(this, updated)
        state.widgets = updated
        state.pickWidget = false
        pendingWidget = null
    }

    fun updateWidget(w: PlacedWidget) {
        val updated = WidgetStore.load(this).map { if (it.id == w.id) w else it }
        WidgetStore.save(this, updated)
        state.widgets = updated
    }

    fun removeWidget(w: PlacedWidget) {
        widgetHost.deleteAppWidgetId(w.id)
        val updated = WidgetStore.load(this).filter { it.id != w.id }
        WidgetStore.save(this, updated)
        state.widgets = updated
        state.editingWidget = null
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val (id, info) = pendingWidget ?: return
        if (resultCode != RESULT_OK) {
            widgetHost.deleteAppWidgetId(id)
            pendingWidget = null
            return
        }
        when (requestCode) {
            REQ_BIND -> configureOrPlace(id, info)
            REQ_CONFIGURE -> place(id, info)
        }
    }

    companion object {
        private const val REQ_BIND = 11
        private const val REQ_CONFIGURE = 12
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            // Home never closes: Back only dismisses panels.
            override fun handleOnBackPressed() = state.dismissAll()
        })
        setContent {
            com.bobos.shell.ui.BobTheme { Home(state) }
        }
        state.widgets = WidgetStore.load(this)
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
            cmd == "customize" -> state.customize = true
            cmd == "widgets" -> state.pickWidget = true
            cmd == "assistant" -> com.bobos.shell.assistant.AssistantActivity.open(this)
        }
    }

    override fun onResume() {
        super.onResume()
        // If the shell was killed while it had the status bar emptied, give it back.
        com.bobos.shell.shell.ShellHealth.check(this)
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
    var customize by mutableStateOf(false)
    var widgets by mutableStateOf<List<PlacedWidget>>(emptyList())
    var editingWidget by mutableStateOf<Int?>(null)
    var pickWidget by mutableStateOf(false)
    var reload by mutableIntStateOf(0)
    var focusSearch by mutableIntStateOf(0)

    fun dismissAll() {
        query = ""
        allApps = false
        newWorkspace = false
        customize = false
        editingWidget = null
        pickWidget = false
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
    val catalog = AppCatalog.version.intValue
    val apps = remember(reload, catalog) { AppCatalog.apps(context) }
    var favorites by remember(reload) { mutableStateOf(HomePrefs.favorites(context)) }
    var workspaces by remember(reload) { mutableStateOf(HomePrefs.workspaces(context)) }

    fun refreshLists() {
        favorites = HomePrefs.favorites(context)
        workspaces = HomePrefs.workspaces(context)
    }

    LaunchedEffect(state.allApps) { activity.setWallpaperBlur(state.allApps) }
    val sheetOpen = state.allApps || state.customize || state.pickWidget || state.newWorkspace
    LaunchedEffect(sheetOpen) { BobShellService.instance?.suppressDock(sheetOpen) }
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
            val pkg = Shortcuts.find(context, app.packageName)?.owner ?: app.packageName
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
        },
        uninstall = { app ->
            if (Shortcuts.isShortcut(app.packageName)) {
                Shortcuts.remove(context, app.packageName)
                refreshLists()
                state.reload++
            } else {
                context.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}")))
            }
        },
        isFavorite = { app -> app.packageName in favorites },
        isDocked = { app -> DockPins.isPinned(context, app) },
    )

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // Hold on empty space: customize, like iOS and Nova.
                detectTapGestures(onLongPress = { state.customize = true })
            }
            .pointerInput(Unit) {
                // Swipe up on empty space: All apps.
                var dragged = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragged = 0f },
                    onDragEnd = { if (dragged < -120f) state.allApps = true },
                ) { _, amount -> dragged += amount }
            }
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
        HomeLayout(
            state = state,
            searchFocus = searchFocus,
            apps = apps,
            favorites = favorites,
            workspaces = workspaces,
            actions = actions,
            onLaunchWorkspace = { w -> HomePrefs.launch(context, w) { toast = it } },
            onDeleteWorkspace = { w ->
                HomePrefs.removeWorkspace(context, w.name)
                refreshLists()
            },
        )

        AnimatedVisibility(
            visible = state.allApps,
            enter = fadeIn(spring(stiffness = BobGlass.springDefault.stiffness)) + scaleIn(spring(stiffness = BobGlass.springDefault.stiffness), initialScale = 0.96f),
            exit = fadeOut(spring(stiffness = BobGlass.springSnappy.stiffness)) + scaleOut(spring(stiffness = BobGlass.springSnappy.stiffness), targetScale = 0.96f),
        ) {
            AllAppsPanel(apps, actions) { state.allApps = false }
        }

        if (state.pickWidget) {
            WidgetPicker(onPick = { activity.addWidget(it) }, onClose = { state.pickWidget = false })
        }

        if (state.customize) {
            CustomizeSheet(onClose = { state.customize = false; state.reload++ })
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
private fun Clock(large: Boolean = true) {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            delay(1000L * (60 - (now.time / 1000 % 60)))
        }
    }
    Column {
        Text(
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(now),
            color = OnWallpaper,
            style = TextStyle(shadow = WallpaperShadow),
            fontSize = if (large) 96.sp else 56.sp,
            lineHeight = if (large) 100.sp else 60.sp,
            fontWeight = FontWeight.Light,
            letterSpacing = (-0.03).em,
        )
        Text(
            SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now),
            color = OnWallpaperDim,
            style = TextStyle(shadow = WallpaperShadow),
            fontSize = 20.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** Glass circle with an icon: the only chrome on the home screen. */
@Composable
private fun GlassIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(GlassFill)
            .border(1.dp, Rim, androidx.compose.foundation.shape.CircleShape)
            .clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Icon(icon, description, tint = Label, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun HomeLayout(
    state: HomeState,
    searchFocus: FocusRequester,
    apps: List<AppEntry>,
    favorites: List<String>,
    workspaces: List<Workspace>,
    actions: AppActions,
    onLaunchWorkspace: (Workspace) -> Unit,
    onDeleteWorkspace: (Workspace) -> Unit,
) {
    val context = LocalContext.current
    val favApps = favorites.mapNotNull { pkg -> apps.firstOrNull { it.packageName == pkg } }
    val look = remember(state.reload) { HomePrefs.look(context) }

    @Composable
    fun LeftColumn(modifier: Modifier) {
        Column(modifier) {
            if (look.clock != "hidden") {
                Clock(large = look.clock == "large")
                Spacer(Modifier.height(36.dp))
            }
            SearchField(state, searchFocus) { results -> results.firstOrNull()?.let { actions.open(it, null) } }
            Spacer(Modifier.height(32.dp))
            if (state.query.isNotBlank()) {
                val results = remember(state.query) { AppCatalog.search(context, state.query) }
                val ask = state.query
                val who = com.bobos.shell.assistant.AssistantStore.provider(context).label
                SectionTitle("Ask $who", action = "Ask") {
                    state.query = ""
                    com.bobos.shell.shell.BobShellService.instance?.openAssistant(ask)
                        ?: com.bobos.shell.assistant.AssistantActivity.open(context, ask)
                }
                Spacer(Modifier.height(16.dp))
                SectionTitle("Results")
                AppGrid(results.take(20), actions, columns = look.columns, iconDp = look.iconDp)
            } else {
                SectionTitle("Favorites", action = "All apps") { state.allApps = true }
                if (favApps.isEmpty()) {
                    Text("Add apps from All apps: long-press, right-click or pen-press one.", color = OnWallpaperDim, fontSize = 15.sp, style = TextStyle(shadow = WallpaperShadow))
                } else {
                    AppGrid(favApps, actions, columns = look.columns, iconDp = look.iconDp)
                }
            }
        }
    }

    @Composable
    fun WorkspacesColumn(modifier: Modifier, @Suppress("UNUSED_PARAMETER") columns: Int) {
        val activity = context as HomeActivity
        Column(modifier) {
            if (look.showWorkspaces) {
                SectionTitle("Workspaces", action = "New") { state.newWorkspace = true }
                WorkspaceStrip(workspaces, onLaunchWorkspace, onDeleteWorkspace)
                Spacer(Modifier.height(24.dp))
            }
            SectionTitle("Widgets", action = if (state.editingWidget != null) "Done" else "Add widget") {
                if (state.editingWidget != null) state.editingWidget = null else state.pickWidget = true
            }
            WidgetBoard(
                host = activity.widgetHost,
                widgets = state.widgets,
                editing = state.editingWidget,
                onEdit = { state.editingWidget = it },
                onChange = { activity.updateWidget(it) },
                onRemove = { activity.removeWidget(it) },
                onAdd = { state.pickWidget = true },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }

    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxSize().statusBarsPadding().padding(start = 56.dp, end = 56.dp, top = 40.dp, bottom = 120.dp),
    ) {
        val landscape = maxWidth > maxHeight
        if (landscape) {
            Row(Modifier.fillMaxSize()) {
                LeftColumn(Modifier.weight(0.42f).fillMaxHeight())
                Spacer(Modifier.width(64.dp))
                WorkspacesColumn(Modifier.weight(0.58f).fillMaxHeight().padding(top = 76.dp), columns = 2)
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                LeftColumn(Modifier.weight(0.55f))
                Spacer(Modifier.height(24.dp))
                WorkspacesColumn(Modifier.weight(0.45f), columns = 2)
            }
        }
        Box(Modifier.align(Alignment.TopEnd)) {
            GlassIconButton(androidx.compose.material.icons.Icons.Filled.Settings, "Bob OS settings") {
                context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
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
        Text(title, color = OnWallpaper, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em, maxLines = 1, style = TextStyle(shadow = WallpaperShadow))
        Spacer(Modifier.weight(1f))
        if (action != null) {
            Text(
                action, color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(onClick = onAction).padding(horizontal = 14.dp, vertical = 7.dp),
            )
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
private fun AppGrid(apps: List<AppEntry>, actions: AppActions, columns: Int = 0, iconDp: Int = 68) {
    LazyVerticalGrid(
        columns = if (columns > 0) GridCells.Fixed(columns) else GridCells.Adaptive(minSize = 108.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(apps, key = { it.packageName + "/" + it.activity }) { AppIcon(it, actions, iconDp) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppIcon(app: AppEntry, actions: AppActions, iconDp: Int = 68) {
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
                Image(it.asImageBitmap(), app.label, Modifier.size(iconDp.dp).graphicsLayer { scaleX = scale; scaleY = scale })
            }
            Spacer(Modifier.height(8.dp))
            Text(app.label, color = OnWallpaper, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = TextStyle(shadow = WallpaperShadow), modifier = Modifier.padding(horizontal = 4.dp))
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
            DropdownMenuItem(
                text = { Text(if (Shortcuts.isShortcut(app.packageName)) "Remove shortcut" else "Uninstall") },
                onClick = { menu = false; actions.uninstall(app) },
            )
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

/** Where each snap position sits on screen, as fractions, for the layout preview. */
private fun snapFraction(snap: Snap): FloatArray = when (snap) {
    Snap.FULL -> floatArrayOf(0f, 0f, 1f, 1f)
    Snap.CENTER -> floatArrayOf(0.125f, 0.1f, 0.875f, 0.9f)
    Snap.LEFT -> floatArrayOf(0f, 0f, 0.5f, 1f)
    Snap.RIGHT -> floatArrayOf(0.5f, 0f, 1f, 1f)
    Snap.LEFT_TWO_THIRDS -> floatArrayOf(0f, 0f, 0.667f, 1f)
    Snap.RIGHT_THIRD -> floatArrayOf(0.667f, 0f, 1f, 1f)
    Snap.LEFT_THIRD -> floatArrayOf(0f, 0f, 0.333f, 1f)
    Snap.RIGHT_TWO_THIRDS -> floatArrayOf(0.333f, 0f, 1f, 1f)
    Snap.TOP_LEFT -> floatArrayOf(0f, 0f, 0.5f, 0.5f)
    Snap.TOP_RIGHT -> floatArrayOf(0.5f, 0f, 1f, 0.5f)
    Snap.BOTTOM_LEFT -> floatArrayOf(0f, 0.5f, 0.5f, 1f)
    Snap.BOTTOM_RIGHT -> floatArrayOf(0.5f, 0.5f, 1f, 1f)
}

/** A miniature of the screen with each app's window drawn where it will open. */
@Composable
private fun LayoutPreview(slots: List<Pair<String, Snap>>, modifier: Modifier) {
    val context = LocalContext.current
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val gap = 4.dp
        slots.forEach { (pkg, snap) ->
            val f = snapFraction(snap)
            val x = maxWidth * f[0]
            val y = maxHeight * f[1]
            val w = maxWidth * (f[2] - f[0])
            val h = maxHeight * (f[3] - f[1])
            Box(
                Modifier
                    .padding(start = x + gap / 2, top = y + gap / 2)
                    .size(w - gap, h - gap)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0x26FFFFFF))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) {
                AppCatalog.icon(context, pkg)?.let { Image(it.asImageBitmap(), null, Modifier.size(32.dp)) }
            }
        }
    }
}

/** Workspaces as a horizontal strip of layout cards. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkspaceStrip(list: List<Workspace>, onLaunch: (Workspace) -> Unit, onDelete: (Workspace) -> Unit) {
    val shape = RoundedCornerShape(BobGlass.Radius.LG.dp)
    if (list.isEmpty()) {
        Text("Save sets of apps that open together, side by side.", color = OnWallpaperDim, fontSize = 15.sp, style = TextStyle(shadow = WallpaperShadow))
        return
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        items(list, key = { it.name }) { w ->
            var menu by remember { mutableStateOf(false) }
            Box {
                Column(
                    Modifier
                        .width(300.dp)
                        .clip(shape)
                        .background(GlassFill)
                        .border(1.dp, Rim, shape)
                        .combinedClickable(onClick = { onLaunch(w) }, onLongClick = { menu = true })
                        .padding(12.dp),
                ) {
                    LayoutPreview(w.slots, Modifier.fillMaxWidth().aspectRatio(1.52f))
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(w.name, color = Label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("${w.slots.size} apps", color = Secondary, fontSize = 13.sp)
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Open") }, onClick = { menu = false; onLaunch(w) })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete(w) })
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkspaceGrid(
    list: List<Workspace>,
    columns: Int,
    onLaunch: (Workspace) -> Unit,
    onDelete: (Workspace) -> Unit,
    onNew: () -> Unit,
) {
    val shape = RoundedCornerShape(BobGlass.Radius.LG.dp)
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        items(list, key = { it.name }) { w ->
            var menu by remember { mutableStateOf(false) }
            val hover = remember { MutableInteractionSource() }
            val hovered by hover.collectIsHoveredAsState()
            val lift by animateFloatAsState(if (hovered) 1.02f else 1f, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium), label = "lift")
            Box {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer { scaleX = lift; scaleY = lift }
                        .clip(shape)
                        .background(GlassFill)
                        .border(1.dp, Rim, shape)
                        .hoverable(hover)
                        .combinedClickable(onClick = { onLaunch(w) }, onLongClick = { menu = true })
                        .padding(14.dp),
                ) {
                    LayoutPreview(w.slots, Modifier.fillMaxWidth().aspectRatio(1.52f))
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(w.name, color = Label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("${w.slots.size} apps", color = Secondary, fontSize = 13.sp)
                    }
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
                    .fillMaxWidth()
                    .aspectRatio(1.52f * 0.92f)
                    .clip(shape)
                    .border(1.5.dp, Color(0x40FFFFFF), shape)
                    .clickable(onClick = onNew),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Add, null, tint = Secondary, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("New workspace", color = Secondary, fontSize = 15.sp)
                }
            }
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
                    color = OnAccent,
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
