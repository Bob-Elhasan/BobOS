package com.bobos.shell.shell

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.bobos.shell.InputLog
import com.bobos.shell.MainActivity

/**
 * Bob OS Shell service.
 *
 * Sees key events from every app before the app does, which is how Bob OS
 * catches M-Pencil Pro gestures and keyboard keys system-wide. This is also
 * the service that will host the shell's overlays (taskbar, status bar,
 * switcher) in later builds.
 */
class BobShellService : AccessibilityService() {

    private val consumed = HashSet<Int>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        InputLog.add("SHELL service connected")
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_DOWN) {
            InputLog.add(
                "GLOBAL ${Bindings.describe(code)} (code=$code, scan=${event.scanCode}, meta=0x${Integer.toHexString(event.metaState)}, device=${event.device?.name})",
            )
        }
        val action = Bindings.get(this, code)
        if (action == ShellAction.NONE) return false

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) run(action)
                consumed += code
                return true
            }
            KeyEvent.ACTION_UP -> return consumed.remove(code)
        }
        return false
    }

    private fun run(action: ShellAction) {
        InputLog.add("SHELL action: ${action.label}")
        when (action) {
            ShellAction.NONE -> Unit
            ShellAction.OPEN_BOB_OS -> startActivity(
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
            else -> action.globalAction?.let { performGlobalAction(it) }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    companion object {
        @Volatile
        var running: Boolean = false
            private set
    }
}
