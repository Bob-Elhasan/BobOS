package com.bobos.shell.settings

import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bobos.shell.keyboard.KeyboardPrefs
import com.bobos.shell.keyboard.KeyboardWords
import com.bobos.shell.keyboard.Language
import com.bobos.shell.shell.BobShellService
import com.bobos.shell.shell.Bindings
import com.bobos.shell.shell.ShellAction
import com.bobos.shell.ui.Bob

// ------------------------------------------------------------------ Keyboard

@Composable
fun KeyboardPage() {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    val enabled = remember(tick) { Readiness.keyboardEnabled(context) }
    val selected = remember(tick) { Readiness.keyboardSelected(context) }
    var layout by remember { mutableStateOf(KeyboardPrefs.layout(context)) }
    var languages by remember { mutableStateOf(KeyboardPrefs.languages(context)) }
    var autocap by remember { mutableStateOf(KeyboardPrefs.flag(context, "autocap")) }
    var doubleSpace by remember { mutableStateOf(KeyboardPrefs.flag(context, "double_space")) }
    var suggestions by remember { mutableStateOf(KeyboardPrefs.flag(context, KeyboardPrefs.SUGGESTIONS)) }
    var autocorrect by remember { mutableStateOf(KeyboardPrefs.flag(context, KeyboardPrefs.AUTOCORRECT)) }
    var haptics by remember { mutableStateOf(KeyboardPrefs.flag(context, KeyboardPrefs.HAPTICS)) }
    var confirmForget by remember { mutableStateOf(false) }

    SettingsGroup("Bob Keyboard") {
        val oneTap = com.bobos.shell.keyboard.KeyboardSetup.canDoItForYou(context)
        StatusRow(
            "Use Bob Keyboard",
            when {
                oneTap -> "Tap Use it: Bob OS turns it on and makes it your keyboard"
                !enabled -> "Turn it on in the keyboard list first"
                else -> "Choose it as the keyboard you type with"
            },
            enabled && selected, if (oneTap) "Use it" else if (enabled) "Select" else "Turn on",
        ) {
            if (oneTap && com.bobos.shell.keyboard.KeyboardSetup.makeDefault(context)) {
                android.widget.Toast.makeText(context, "Bob Keyboard is now your keyboard", android.widget.Toast.LENGTH_SHORT).show()
            } else if (enabled) {
                context.getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            } else {
                openSystem(context, Settings.ACTION_INPUT_METHOD_SETTINGS)
            }
        }
    }

    SettingsGroup("Layout", footer = "Changes apply the next time the keyboard opens.") {
        Row(Modifier.fillMaxWidth().padding(Bob.Space.md), horizontalArrangement = Arrangement.spacedBy(Bob.Space.lg)) {
            LayoutChoice("iPad", "Globe, emoji, wide space bar", layout == "ipad", Modifier.weight(1f), pc = false) {
                layout = "ipad"; KeyboardPrefs.setLayout(context, "ipad")
            }
            LayoutChoice("PC", "Esc, Ctrl, Alt and arrow keys", layout == "pc", Modifier.weight(1f), pc = true) {
                layout = "pc"; KeyboardPrefs.setLayout(context, "pc")
            }
        }
    }

    SettingsGroup("Languages", footer = "Switch with the globe key, Ctrl+Space or Alt+Shift, on screen and on the magnetic keyboard.") {
        Language.entries.forEachIndexed { i, lang ->
            SwitchRow(lang.displayName, if (lang == Language.ENGLISH) "QWERTY" else "Arabic (101) layout", lang in languages) { on ->
                val next = if (on) languages + lang else languages - lang
                if (next.isNotEmpty()) {
                    languages = next
                    KeyboardPrefs.setLanguages(context, next)
                }
            }
            if (i < Language.entries.lastIndex) HorizontalDivider(Modifier.padding(horizontal = Bob.Space.lg))
        }
    }

    SettingsGroup("Typing", footer = "Changes apply the next time you tap a text field.") {
        SwitchRow("Suggestions", "Words to finish what you are typing, and what may come next, in the bar above the keys", suggestions) {
            suggestions = it; KeyboardPrefs.setFlag(context, KeyboardPrefs.SUGGESTIONS, it)
            // Autocorrect works on the word being suggested for, so it goes off with suggestions.
            if (!it) { autocorrect = false; KeyboardPrefs.setFlag(context, KeyboardPrefs.AUTOCORRECT, false) }
        }
        HorizontalDivider(Modifier.padding(horizontal = Bob.Space.lg))
        SwitchRow("Autocorrect", "Fixes clear typos when you press space. Backspace right after brings your word back", autocorrect) {
            autocorrect = it; KeyboardPrefs.setFlag(context, KeyboardPrefs.AUTOCORRECT, it)
            if (it) { suggestions = true; KeyboardPrefs.setFlag(context, KeyboardPrefs.SUGGESTIONS, true) }
        }
        HorizontalDivider(Modifier.padding(horizontal = Bob.Space.lg))
        SwitchRow("Capital letters automatically", "At the start of sentences, when the app asks for it", autocap) {
            autocap = it; KeyboardPrefs.setFlag(context, "autocap", it)
        }
        HorizontalDivider(Modifier.padding(horizontal = Bob.Space.lg))
        SwitchRow("Double-space for a period", "Two quick spaces type “. ”", doubleSpace) {
            doubleSpace = it; KeyboardPrefs.setFlag(context, "double_space", it)
        }
        HorizontalDivider(Modifier.padding(horizontal = Bob.Space.lg))
        SwitchRow("Key vibration", "A light tick on every key", haptics) {
            haptics = it; KeyboardPrefs.setFlag(context, KeyboardPrefs.HAPTICS, it)
        }
    }

    SettingsGroup("Learned words", footer = "The keyboard remembers words you type so it can suggest them. They stay on this tablet, and nothing is learned in password fields.") {
        ListItem(
            headlineContent = { Text("Forget learned words") },
            supportingContent = { Text("Go back to the built-in dictionary") },
            trailingContent = { Button(onClick = { confirmForget = true }) { Text("Forget") } },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Forget learned words?") },
            text = { Text("Every word and word pair the keyboard has learned from your typing is removed. This cannot be undone.") },
            confirmButton = {
                Button(onClick = {
                    KeyboardWords.forget(context)
                    confirmForget = false
                }) { Text("Forget") }
            },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Cancel") } },
        )
    }

    SettingsGroup("Passwords", footer = "Password managers that support it (for example NordPass) show their suggestions inside the keyboard bar. Choose your password manager as the autofill service.") {
        ListItem(
            headlineContent = { Text("Autofill service") },
            supportingContent = { Text("Pick NordPass, not Huawei Password Vault") },
            trailingContent = {
                Button(onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).setData(android.net.Uri.parse("package:com.nordpass.android.app.password.manager"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }.onFailure { openSystem(context, Settings.ACTION_SETTINGS) }
                }) { Text("Choose") }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

/** Selectable card with a tiny drawing of the layout. */
@Composable
private fun LayoutChoice(title: String, detail: String, selected: Boolean, modifier: Modifier, pc: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(Bob.Shape.lg)
            .background(if (selected) c.secondaryContainer else c.surface)
            .then(if (selected) Modifier.border(Bob.Space.xxs, c.primary, Bob.Shape.lg) else Modifier)
            .clickable(onClick = onClick)
            .padding(Bob.Space.lg),
    ) {
        val key = c.onSurfaceVariant.copy(alpha = Bob.DISABLED_ALPHA)
        val fn = c.primary.copy(alpha = 0.55f)
        Canvas(Modifier.fillMaxWidth().height(96.dp)) {
            val rows = 5
            val gap = Bob.Space.xs.toPx()
            val h = (size.height - gap * (rows - 1)) / rows
            for (r in 0 until rows) {
                val y = r * (h + gap)
                val keys = if (r == 4) (if (pc) 9 else 6) else 12
                val w = (size.width - gap * (keys - 1)) / keys
                for (k in 0 until keys) {
                    val isSpace = r == 4 && k == (if (pc) 4 else 2)
                    val x = k * (w + gap)
                    val ww = if (isSpace) w * 1.6f else w
                    val isFn = (r == 4 && !isSpace) || k == 0 || k == keys - 1
                    drawRoundRect(if (isFn) fn else key, Offset(x, y), Size(ww, h), CornerRadius(Bob.Radius.xs.toPx()))
                }
            }
        }
        Spacer(Modifier.height(Bob.Space.md))
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = onClick)
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
        }
    }
}

// ---------------------------------------------------------------- Pen & Keys

@Composable
fun PenKeysPage() {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    var refresh by remember { mutableIntStateOf(0) }
    val shortcuts = remember(tick, refresh) { Bindings.learned(context) }
    var learning by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Bindings.Learned?>(null) }
    val shellOn = remember(tick) { BobShellService.running }

    if (!shellOn) {
        SettingsGroup {
            StatusRow("Bob OS Shell", "Needed to catch pen gestures and keys in every app", false) {
                openSystem(context, Settings.ACTION_ACCESSIBILITY_SETTINGS)
            }
        }
    }

    Button(onClick = { learning = true }, enabled = shellOn) { Text("Add a pen gesture or key") }
    Text(
        "Do the gesture or press the key, then choose what it does. Every action is undone by doing it again.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = Bob.Space.sm, bottom = Bob.Space.xl),
    )

    SettingsGroup("Your shortcuts") {
        shortcuts.forEachIndexed { i, s ->
            ListItem(
                headlineContent = { Text(s.name) },
                supportingContent = { Text(s.action.label) },
                trailingContent = {
                    Row {
                        IconButton(onClick = { editing = s }) { Icon(Icons.Filled.Edit, "Change") }
                        IconButton(onClick = { Bindings.forget(context, s.code); refresh++ }) { Icon(Icons.Filled.Delete, "Remove") }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { editing = s },
            )
            if (i < shortcuts.lastIndex) HorizontalDivider(Modifier.padding(horizontal = Bob.Space.lg))
        }
    }

    if (learning) {
        LearnDialog(
            onLearned = { code ->
                learning = false
                editing = Bindings.Learned(code, Bindings.name(context, code), Bindings.get(context, code))
            },
            onCancel = { learning = false },
        )
    }
    editing?.let { s ->
        EditDialog(
            shortcut = s,
            onSave = { name, action ->
                Bindings.setName(context, s.code, name)
                Bindings.set(context, s.code, action)
                editing = null
                refresh++
            },
            onCancel = { editing = null },
        )
    }
}

/** Waits for the next pen gesture or key, captured by the shell service. */
@Composable
private fun LearnDialog(onLearned: (Int) -> Unit, onCancel: () -> Unit) {
    DisposableEffect(Unit) {
        BobShellService.learner = { code -> onLearned(code) }
        onDispose { BobShellService.learner = null }
    }
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { CircularProgressIndicator(Modifier.size(Bob.Size.iconLarge)) },
        title = { Text("Do it now") },
        text = { Text("Double-tap or squeeze the pen, press its button, or press a key on the magnetic keyboard.") },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun EditDialog(shortcut: Bindings.Learned, onSave: (String, ShellAction) -> Unit, onCancel: () -> Unit) {
    var name by remember { mutableStateOf(shortcut.name) }
    var action by remember { mutableStateOf(shortcut.action) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Shortcut") },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(Bob.Space.md))
                Text("What it does", style = MaterialTheme.typography.titleSmall)
                Column(Modifier.height(360.dp).verticalScroll(rememberScrollState())) {
                    ShellAction.entries.forEach { a ->
                        Row(
                            Modifier.fillMaxWidth().clip(Bob.Shape.md).clickable { action = a }.padding(vertical = Bob.Space.xxs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = a == action, onClick = { action = a })
                            Text(a.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onSave(name.ifBlank { shortcut.name }, action) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}
