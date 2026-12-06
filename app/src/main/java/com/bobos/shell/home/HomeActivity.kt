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
import androidx.compose.foundation.pager.rememberPagerState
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

    /** Puts a new widget in the first free space, starting on the page you're looking at. */
    private fun place(id: Int, info: android.appwidget.AppWidgetProviderInfo) {
        val look = DesktopStore.look(this)
        val (sw, sh) = WidgetStore.defaultSpan(info, resources.displayMetrics.density)
        val w = sw.coerceIn(1, look.columns)
        val h = sh.coerceIn(1, look.rows)
        val items = DesktopStore.load(this)
        val spot = DesktopStore.firstFree(items, look, w, h, state.page)
        pendingWidget = null
        state.pickWidget = false
        if (spot == null) {
            widgetHost.deleteAppWidgetId(id)
            android.widget.Toast.makeText(this, "No room for that widget. Make space or add a page.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        setItems(items + DesktopItem.Widget(id, spot.first, spot.second, spot.third, w, h))
        state.goToPage = spot.first
    }

    fun setItems(items: List<DesktopItem>) {
        DesktopStore.save(this, items)
        state.items = items
    }

    fun removeWidget(w: DesktopItem.Widget) {
        widgetHost.deleteAppWidgetId(w.id)
        setItems(DesktopStore.load(this).filter { it.key != w.key })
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
        state.items = DesktopStore.load(this)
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
            cmd == "edit" -> state.editing = true
            cmd == "assistant" -> com.bobos.shell.assistant.AssistantActivity.open(this)
        }
    }

    override fun onResume() {
        super.onResume()
        // If the shell was killed while it had the status bar emptied, give it back.
        com.bobos.shell.shell.ShellHealth.check(this)
        com.bobos.shell.shell.FullScreenApps.applyTo(this)
        if (com.bobos.shell.shell.ShellHealth.revive(this)) {
            android.widget.Toast.makeText(this, "Bob OS Shell was switched off. Turned it back on.", android.widget.Toast.LENGTH_SHORT).show()
        }
        state.items = DesktopStore.load(this)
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
    var items by mutableStateOf<List<DesktopItem>>(emptyList())
    /** Edit mode: widgets show move, resize and remove; the edit bar shows. */
    var editing by mutableStateOf(false)
    var pickWidget by mutableStateOf(false)
    var reload by mutableIntStateOf(0)
    /** Desktop page in view. */
    var page by mutableIntStateOf(0)
    /** Set to scroll the desktop to a page (after adding a widget there). */
    var goToPage by mutableStateOf<Int?>(null)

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
        editing = false
        pickWidget = false
    }
}

// ------------------------------------------------------------------ screen

@Composable
private fun Home(state: HomeState) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val desktopFocus = remember { FocusRequester() }
    var toast by remember { mutableStateOf<String?>(null) }

    val reload = state.reload
    val catalog = AppCatalog.version.intValue
    val apps = remember(reload, catalog) { AppCatalog.apps(context) }
    var workspaces by remember(reload) { mutableStateOf(HomePrefs.workspaces(context)) }
    val look = remember(reload) { DesktopStore.look(context) }

    fun refreshLists() {
        workspaces = HomePrefs.workspaces(context)
        state.items = DesktopStore.load(context)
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
    val gesture: (DesktopGesture) -> Unit = { g ->
        val shell = BobShellService.instance
        when (g) {
            DesktopGesture.NONE -> Unit
            DesktopGesture.APP_DRAWER, DesktopGesture.SEARCH -> state.openLauncher()
            DesktopGesture.NOTIFICATIONS -> shell?.togglePanel(com.bobos.shell.shell.PanelKind.NOTIFICATIONS)
            DesktopGesture.CONTROLS -> shell?.togglePanel(com.bobos.shell.shell.PanelKind.CONTROLS)
            DesktopGesture.LOCK -> shell?.perform(com.bobos.shell.shell.ShellAction.LOCK)
            DesktopGesture.ASSISTANT -> shell?.openAssistant() ?: com.bobos.shell.assistant.AssistantActivity.open(context)
            DesktopGesture.EDIT -> if (DesktopStore.look(context).locked) state.customize = true else state.editing = true
        }
        if (shell == null && g in setOf(DesktopGesture.NOTIFICATIONS, DesktopGesture.CONTROLS, DesktopGesture.LOCK)) {
            toast = "Turn on Bob OS Shell in Accessibility for this gesture"
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(desktopFocus)
            .focusable()
            .pointerInput(look) {
                // Swipe up or down on the desktop: the gestures chosen in Customize.
                var dragged = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragged = 0f },
                    onDragEnd = {
                        if (!state.editing) {
                            if (dragged < -120f) gesture(look.swipeUp)
                            if (dragged > 120f) gesture(look.swipeDown)
                        }
                    },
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
            look = look,
            apps = apps,
            workspaces = workspaces,
            actions = actions,
            onLaunchWorkspace = launchWorkspace,
            onDeleteWorkspace = { w ->
                HomePrefs.removeWorkspace(context, w.name)
                refreshLists()
                toast = "Deleted ${w.name}"
            },
            onGesture = gesture,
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
            WidgetPicker(onPick = { (context as HomeActivity).addWidget(it) }, onClose = { state.pickWidget = false })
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
            Box(
                Modifier.fillMaxSize().padding(bottom = com.bobos.shell.shell.TaskbarStrip.covered.value + Bob.Space.xxxl),
                contentAlignment = Alignment.BottomCenter,
            ) {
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

// ----------------------------------------------------------------- desktop

/**
 * A clean desktop: the clock and search on top (each optional), then pages of
 * your icons and widgets. Hold empty space to edit it.
 */
@Composable
private fun Desktop(
    state: HomeState,
    look: DesktopLook,
    apps: List<AppEntry>,
    workspaces: List<Workspace>,
    actions: AppActions,
    onLaunchWorkspace: (Workspace) -> Unit,
    onDeleteWorkspace: (Workspace) -> Unit,
    onGesture: (DesktopGesture) -> Unit,
) {
    val context = LocalContext.current
    val activity = context as HomeActivity
    // While editing, one blank page after the last, to move things onto.
    val pages = (DesktopStore.pageCount(state.items) + if (state.editing) 1 else 0).coerceAtMost(DesktopStore.MAX_PAGES)
    val pager = rememberPagerState { pages }
    LaunchedEffect(pager.currentPage) { state.page = pager.currentPage }
    LaunchedEffect(state.goToPage) {
        state.goToPage?.let { pager.animateScrollToPage(it) }
        state.goToPage = null
    }
    val bottom = com.bobos.shell.shell.TaskbarStrip.covered.value

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(start = Bob.Space.xl, end = Bob.Space.xl, top = Bob.Space.lg, bottom = bottom + Bob.Space.sm),
    ) {
        if (look.clock != "hidden" || look.search) {
            Row(Modifier.fillMaxWidth().padding(horizontal = Bob.Space.md), verticalAlignment = Alignment.CenterVertically) {
                if (look.clock != "hidden") Clock(large = look.clock == "large")
                Spacer(Modifier.weight(1f))
                if (look.search) SearchPill { state.openLauncher() }
            }
            Spacer(Modifier.height(Bob.Space.lg))
        }
        if (look.showWorkspaces) {
            Box(Modifier.padding(horizontal = Bob.Space.md)) {
                WorkspaceRow(workspaces, onLaunchWorkspace, onDeleteWorkspace) { state.newWorkspace = true }
            }
            Spacer(Modifier.height(Bob.Space.lg))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            DesktopPages(
                items = state.items,
                look = look,
                apps = apps,
                actions = actions,
                host = activity.widgetHost,
                editing = state.editing,
                pager = pager,
                onItems = { activity.setItems(it) },
                onEdit = { if (!look.locked) state.editing = true else state.customize = true },
                onRemoveWidget = { activity.removeWidget(it) },
                onEmptyTap = { state.editing = false },
                onDoubleTap = { if (!state.editing) onGesture(look.doubleTap) },
                onGesture = { if (!state.editing) onGesture(it) },
                modifier = Modifier.fillMaxSize(),
            )
            if (state.items.isEmpty() && !state.editing) {
                Text(
                    "Hold the desktop to add widgets.\nIn All apps, hold an app and tap Add to desktop.",
                    Modifier.align(Alignment.Center),
                    style = MaterialTheme.typography.titleMedium.copy(shadow = Bob.Wallpaper.shadow),
                    color = Bob.Wallpaper.text,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        if (look.pageDots && pages > 1) {
            PageDots(pages, pager.currentPage, Modifier.align(Alignment.CenterHorizontally).padding(vertical = Bob.Space.sm))
        }
        if (state.editing) {
            EditBar(
                onWidgets = { state.pickWidget = true },
                onApps = { state.openLauncher() },
                onWallpaper = {
                    runCatching {
                        context.startActivity(
                            Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                },
                onSettings = { state.customize = true },
                onDone = { state.editing = false },
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = Bob.Space.sm),
            )
        }
    }
}

/** Shown while editing the desktop: add things, change the look, finish. */
@Composable
private fun EditBar(
    onWidgets: () -> Unit,
    onApps: () -> Unit,
    onWallpaper: () -> Unit,
    onSettings: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .clip(CircleShape)
            .background(colors.surfaceContainer)
            .border(Bob.Size.stroke, colors.outlineVariant, CircleShape)
            .padding(horizontal = Bob.Space.md, vertical = Bob.Space.sm),
        horizontalArrangement = Arrangement.spacedBy(Bob.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.TextButton(onClick = onWidgets) { Text("Widgets") }
        androidx.compose.material3.TextButton(onClick = onApps) { Text("Apps") }
        androidx.compose.material3.TextButton(onClick = onWallpaper) { Text("Wallpaper") }
        androidx.compose.material3.TextButton(onClick = onSettings) { Text("Home settings") }
        FilledTonalButton(onClick = onDone) { Text("Done") }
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
