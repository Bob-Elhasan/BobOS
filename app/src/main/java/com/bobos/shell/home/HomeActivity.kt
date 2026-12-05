package com.bobos.shell.home

import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bobos.shell.MainActivity
import com.bobos.shell.core.AppEntry
import com.bobos.shell.shell.BobShellService
import com.bobos.shell.ui.Bob
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Bob OS home: the desktop. Workspaces on top, your apps and widgets below, and
 * the launcher one keystroke away. Set it as the default home app in Huawei's
 * Default apps settings. Huawei's launcher stays installed: it still runs
 * system recents and gestures.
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
            // Android asks the user once to let Bob OS show widgets. If this
            // firmware has no such screen, say so instead of crashing.
            runCatching {
                @Suppress("DEPRECATION")
                startActivityForResult(
                    Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_BIND)
                        .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                        .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider),
                    REQ_BIND,
                )
            }.onFailure {
                widgetHost.deleteAppWidgetId(id)
                pendingWidget = null
                android.widget.Toast.makeText(this, "This tablet didn't let Bob OS add that widget.", android.widget.Toast.LENGTH_LONG).show()
            }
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
            // Home never closes: Back only dismisses what is open on it.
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
            cmd == "allapps" || cmd == "focus" -> state.openLauncher()
            cmd.startsWith("search:") -> state.openLauncher(cmd.removePrefix("search:"))
            cmd == "workspace" -> state.newWorkspace = true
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

    /** Home pressed while already home: close whatever is open, back to the desktop. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        state.dismissAll()
        handleDebug(intent)
    }
}

class HomeState {
    var launcher by mutableStateOf(false)
    var launcherSeed by mutableStateOf("")
    var newWorkspace by mutableStateOf(false)
    var customize by mutableStateOf(false)
    var widgets by mutableStateOf<List<PlacedWidget>>(emptyList())
    var editingWidget by mutableStateOf<Int?>(null)
    var pickWidget by mutableStateOf(false)
    var reload by mutableIntStateOf(0)

    val sheetOpen: Boolean get() = launcher || customize || pickWidget || newWorkspace

    fun openLauncher(seed: String = "") {
        launcherSeed = seed
        launcher = true
    }

    fun dismissAll() {
        launcher = false
        launcherSeed = ""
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
    val colors = MaterialTheme.colorScheme
    val desktopFocus = remember { FocusRequester() }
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

    val sheetOpen = state.sheetOpen
    LaunchedEffect(sheetOpen) {
        BobShellService.instance?.suppressDock(sheetOpen)
        // The desktop takes key focus back, so typing opens the launcher again.
        if (!sheetOpen) runCatching { desktopFocus.requestFocus() }
    }
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2200)
            toast = null
        }
    }

    val actions = remember {
        appActions(
            context,
            say = { toast = it },
            onChanged = { refreshLists(); state.reload++ },
            onOpened = { state.dismissAll() },
        )
    }
    val launchWorkspace: (Workspace) -> Unit = { w ->
        state.dismissAll()
        HomePrefs.launch(context, w) { toast = it }
    }

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(desktopFocus)
            .focusable()
            .pointerInput(Unit) {
                // Hold on empty desktop: customize.
                detectTapGestures(onLongPress = { state.customize = true })
            }
            .pointerInput(Unit) {
                // Swipe up on empty desktop: the launcher.
                var dragged = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragged = 0f },
                    onDragEnd = { if (dragged < -120f) state.openLauncher() },
                ) { _, amount -> dragged += amount }
            }
            .onPreviewKeyEvent { e ->
                // Only the bare desktop reacts to keys. Anything open handles its own.
                if (state.sheetOpen || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val cp = e.utf16CodePoint
                when {
                    e.key == Key.Escape -> { state.dismissAll(); true }
                    e.isCtrlPressed || e.isAltPressed || e.isMetaPressed -> false
                    // Type on the desktop to search: the first letter opens the launcher with it.
                    cp > 32 && !Character.isISOControl(cp) -> { state.openLauncher(String(Character.toChars(cp))); true }
                    e.key == Key.Spacebar || e.key == Key.Enter -> { state.openLauncher(); true }
                    else -> false
                }
            },
    ) {
        Desktop(
            state = state,
            apps = apps,
            favorites = favorites,
            workspaces = workspaces,
            actions = actions,
            onLaunchWorkspace = launchWorkspace,
            onDeleteWorkspace = { w ->
                HomePrefs.removeWorkspace(context, w.name)
                refreshLists()
                toast = "Deleted ${w.name}"
            },
        )

        AnimatedVisibility(
            visible = state.launcher,
            enter = fadeIn(tween(Bob.Motion.QUICK)) + scaleIn(tween(Bob.Motion.STANDARD), initialScale = 0.98f),
            exit = fadeOut(tween(Bob.Motion.QUICK)) + scaleOut(tween(Bob.Motion.QUICK), targetScale = 0.98f),
        ) {
            LauncherPanel(
                apps = apps,
                actions = actions,
                workspaces = workspaces,
                assistantName = com.bobos.shell.assistant.AssistantStore.provider(context).label,
                onWorkspace = launchWorkspace,
                onAsk = { ask ->
                    state.dismissAll()
                    BobShellService.instance?.openAssistant(ask) ?: com.bobos.shell.assistant.AssistantActivity.open(context, ask)
                },
                onClose = { state.dismissAll() },
                initialQuery = state.launcherSeed,
            )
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
            Box(Modifier.fillMaxSize().padding(bottom = DOCK_CLEARANCE + Bob.Space.lg), contentAlignment = Alignment.BottomCenter) {
                Text(
                    it,
                    Modifier
                        .clip(Bob.Shape.sm)
                        .background(colors.inverseSurface)
                        .padding(horizontal = Bob.Space.lg, vertical = Bob.Space.md),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inverseOnSurface,
                )
            }
        }
    }
}

/** Room left at the bottom of the desktop for the dock. */
private val DOCK_CLEARANCE = 104.dp

// ----------------------------------------------------------------- desktop

@Composable
private fun Desktop(
    state: HomeState,
    apps: List<AppEntry>,
    favorites: List<String>,
    workspaces: List<Workspace>,
    actions: AppActions,
    onLaunchWorkspace: (Workspace) -> Unit,
    onDeleteWorkspace: (Workspace) -> Unit,
) {
    val context = LocalContext.current
    val activity = context as HomeActivity
    val favApps = remember(favorites, apps) { favorites.mapNotNull { pkg -> apps.firstOrNull { it.packageName == pkg } } }
    val look = remember(state.reload) { HomePrefs.look(context) }

    @Composable
    fun AppsColumn(modifier: Modifier) {
        Column(modifier) {
            SectionTitle("Apps", action = "All apps") { state.openLauncher() }
            if (favApps.isEmpty()) {
                Text(
                    "Nothing here yet. Open All apps, then long-press or right-click an app and choose Add to desktop.",
                    style = MaterialTheme.typography.bodyLarge.copy(shadow = Bob.Wallpaper.shadow),
                    color = Bob.Wallpaper.textDim,
                )
            } else {
                LazyVerticalGrid(
                    columns = if (look.columns > 0) GridCells.Fixed(look.columns) else GridCells.Adaptive(minSize = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(Bob.Space.sm),
                    horizontalArrangement = Arrangement.spacedBy(Bob.Space.sm),
                ) {
                    items(favApps, key = { it.packageName + "/" + it.activity }) {
                        AppTile(it, actions, look.iconDp.dp, onWallpaper = true)
                    }
                }
            }
        }
    }

    @Composable
    fun WidgetsColumn(modifier: Modifier) {
        Column(modifier) {
            val editing = state.editingWidget != null
            SectionTitle(
                "Widgets",
                action = if (editing) "Done" else "Add widget",
                secondary = if (!editing && state.widgets.isNotEmpty()) "Edit" else null,
                onSecondary = { state.editingWidget = EDIT_ALL_WIDGETS },
            ) {
                if (editing) state.editingWidget = null else state.pickWidget = true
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

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(start = Bob.Space.xxxl, end = Bob.Space.xxxl, top = Bob.Space.xl, bottom = DOCK_CLEARANCE),
    ) {
        val landscape = maxWidth > maxHeight
        Column(Modifier.fillMaxSize()) {
            // One header line: the time, the way in to everything, and settings.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (look.clock != "hidden") Clock(large = look.clock == "large")
                Spacer(Modifier.weight(1f))
                SearchPill { state.openLauncher() }
                Spacer(Modifier.width(Bob.Space.md))
                RoundButton(Icons.Filled.Edit, "Customize home and dock") { state.customize = true }
                Spacer(Modifier.width(Bob.Space.md))
                RoundButton(Icons.Filled.Settings, "Bob OS settings") {
                    context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            Spacer(Modifier.height(Bob.Space.xl))

            if (look.showWorkspaces) {
                SectionTitle("Workspaces")
                WorkspaceRow(workspaces, onLaunchWorkspace, onDeleteWorkspace) { state.newWorkspace = true }
                Spacer(Modifier.height(Bob.Space.xl))
            }

            if (landscape) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    AppsColumn(Modifier.weight(0.42f).fillMaxHeight())
                    Spacer(Modifier.width(Bob.Space.xxxl))
                    WidgetsColumn(Modifier.weight(0.58f).fillMaxHeight())
                }
            } else {
                AppsColumn(Modifier.weight(0.5f).fillMaxWidth())
                Spacer(Modifier.height(Bob.Space.xl))
                WidgetsColumn(Modifier.weight(0.5f).fillMaxWidth())
            }
        }
    }
}

/** The home clock. Follows the system's 12 or 24 hour setting. */
@Composable
private fun Clock(large: Boolean) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            delay(1000L * (60 - (now.time / 1000 % 60)))
        }
    }
    val time = remember(now) {
        SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm", Locale.getDefault()).format(now)
    }
    val date = remember(now) { SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now) }
    val size = if (large) Bob.Type.CLOCK else Bob.Type.CLOCK_SMALL
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            time,
            color = Bob.Wallpaper.text,
            style = TextStyle(
                fontSize = size.sp,
                lineHeight = size.sp,
                fontWeight = FontWeight.Light,
                letterSpacing = (-1).sp,
                shadow = Bob.Wallpaper.shadow,
            ),
        )
        Spacer(Modifier.width(Bob.Space.lg))
        Text(
            date,
            Modifier.padding(bottom = if (large) Bob.Space.md else Bob.Space.sm),
            color = Bob.Wallpaper.textDim,
            style = MaterialTheme.typography.titleLarge.copy(shadow = Bob.Wallpaper.shadow),
        )
    }
}

/** The way in to the launcher for touch and pen. With a keyboard, just type. */
@Composable
private fun SearchPill(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .widthIn(min = 280.dp)
            .heightIn(min = Bob.Size.touch)
            .clip(CircleShape)
            .background(colors.surfaceContainer)
            .border(Bob.Size.stroke, colors.outlineVariant, CircleShape)
            .clickable(onClickLabel = "Search apps", onClick = onClick)
            .padding(horizontal = Bob.Space.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, null, Modifier.size(Bob.Size.iconSmall), tint = colors.onSurfaceVariant)
        Spacer(Modifier.width(Bob.Space.md))
        Text("Search apps", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(Bob.Size.touch)
            .clip(CircleShape)
            .background(colors.surfaceContainer)
            .border(Bob.Size.stroke, colors.outlineVariant, CircleShape)
            .clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, Modifier.size(Bob.Size.icon), tint = colors.onSurface) }
}

/** A section heading on the wallpaper, with one optional action. */
@Composable
private fun SectionTitle(
    title: String,
    action: String? = null,
    secondary: String? = null,
    onSecondary: () -> Unit = {},
    onAction: () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Bob.Size.touch).padding(bottom = Bob.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            color = Bob.Wallpaper.text,
            style = MaterialTheme.typography.titleLarge.copy(shadow = Bob.Wallpaper.shadow),
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        if (secondary != null) {
            androidx.compose.material3.OutlinedButton(onClick = onSecondary) { Text(secondary) }
            Spacer(Modifier.width(Bob.Space.sm))
        }
        if (action != null) FilledTonalButton(onClick = onAction) { Text(action) }
    }
}
