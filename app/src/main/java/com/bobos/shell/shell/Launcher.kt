package com.bobos.shell.shell

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import com.bobos.shell.home.AppCatalog
import com.bobos.shell.home.HomePrefs
import com.bobos.shell.home.LauncherPanel
import com.bobos.shell.home.appActions

/**
 * The launcher over any app: the same panel the home screen shows, drawn by the
 * shell service so it opens in place, without leaving what you are doing.
 */
class Launcher(private val service: AccessibilityService) {

    private val wm = service.getSystemService(WindowManager::class.java)
    private var view: android.view.View? = null
    private var host: ComposeOverlayHost? = null

    val showing: Boolean get() = view != null

    fun toggle() {
        if (showing) hide() else show()
    }

    fun show(seed: String = "") {
        if (view != null) return
        val h = ComposeOverlayHost()
        val compose = ComposeView(service)
        val v = object : android.widget.FrameLayout(service) {
            // Back closes the launcher even when no text field has focus.
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                    if (super.dispatchKeyEvent(event)) return true
                    if (event.action == KeyEvent.ACTION_UP) hide()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        v.addView(compose)
        h.attach(v)
        fun say(text: String) = Toast.makeText(service, text, Toast.LENGTH_SHORT).show()
        compose.setContent {
            com.bobos.shell.ui.BobTheme {
                val catalog = AppCatalog.version.intValue
                val apps = remember(catalog) { AppCatalog.apps(service) }
                val workspaces = remember { HomePrefs.workspaces(service) }
                val actions = remember { appActions(service, say = ::say, onChanged = {}, onOpened = { hide() }) }
                LauncherPanel(
                    apps = apps,
                    actions = actions,
                    workspaces = workspaces,
                    assistantName = com.bobos.shell.assistant.AssistantStore.provider(service).label,
                    onWorkspace = { w ->
                        hide()
                        HomePrefs.launch(service, w) { say(it) }
                    },
                    onAsk = { ask ->
                        hide()
                        (service as? BobShellService)?.openAssistant(ask)
                    },
                    onClose = { hide() },
                    initialQuery = seed,
                )
            }
        }
        // Focusable on purpose: the search field needs the keyboard.
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        lp.windowAnimations = android.R.style.Animation_Dialog
        if (runCatching { wm.addView(v, lp) }.isSuccess) {
            view = v
            host = h
        } else {
            h.destroy()
        }
    }

    fun hide() {
        val v = view ?: return
        val h = host
        view = null
        host = null
        runCatching { wm.removeView(v) }
        h?.destroy()
    }
}
