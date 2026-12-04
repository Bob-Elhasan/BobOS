package com.bobos.shell.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardAlt
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.bobos.shell.huawei.HuaweiHub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Huawei: the Huawei settings Bob OS depends on, grouped by what they're for,
 * in plain words. The raw screen explorer is only shown with developer options.
 */
@Composable
fun HuaweiPage(developer: Boolean) {
    val context = LocalContext.current
    val shortcuts = remember { HuaweiHub.shortcuts(context).associateBy { it.title } }
    var problem by remember { mutableStateOf<String?>(null) }

    @Composable
    fun Row(key: String, title: String, why: String, icon: ImageVector) {
        val s = shortcuts[key] ?: return
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(why) },
            leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
            trailingContent = { Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable {
                problem = HuaweiHub.open(context, s).exceptionOrNull()?.let { "Huawei didn't open “$title” on this firmware. Look for it in Huawei Settings." }
            },
        )
    }

    @Composable
    fun Divider() = HorizontalDivider(Modifier.padding(horizontal = 16.dp))

    problem?.let {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp).clickable { problem = null },
        ) { Text(it, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(20.dp)) }
    }

    SettingsGroup(
        "Keep Bob OS running",
        footer = "In App launch, set Bob OS to Manage manually and turn on all three switches. Huawei otherwise closes the shell to save battery, and the dock and gestures disappear.",
    ) {
        Row("App launch (keep Bob OS alive)", "App launch", "Stop Huawei from closing Bob OS in the background", Icons.Filled.PowerSettingsNew)
        Divider()
        Row("Ignore battery optimization", "Battery optimization", "Let Bob OS run without being paused", Icons.Filled.BatteryChargingFull)
    }

    SettingsGroup("Home, keyboard and navigation") {
        Row("Default apps (launcher)", "Default apps", "Choose Bob OS Home as the home screen", Icons.Filled.Home)
        Divider()
        Row("Keyboards", "Keyboards", "Turn on and choose Bob Keyboard", Icons.Filled.Keyboard)
        Divider()
        Row("Physical keyboard settings", "Magnetic keyboard", "Keep its layout on English (US); Bob Keyboard handles languages", Icons.Filled.KeyboardAlt)
        Divider()
        Row("System navigation", "System navigation", "Gestures or three buttons", Icons.Filled.Navigation)
    }

    SettingsGroup(
        "Huawei's own look",
        footer = "Never disable Huawei's launcher: HarmonyOS still uses it for its own Recents and gestures.",
    ) {
        Row("Huawei Themes", "Themes", "Huawei's lock screen, icons and system font", Icons.Filled.Palette)
        Divider()
        Row("Huawei launcher settings", "Huawei launcher", "Huawei's home screen and gesture options", Icons.Filled.Widgets)
    }

    SettingsGroup("Advanced") {
        Row("Accessibility", "Accessibility", "Where Bob OS Shell is turned on", Icons.Filled.Accessibility)
        Divider()
        Row("Developer options", "Developer options", "USB and wireless debugging, for Shizuku", Icons.Filled.Code)
    }

    if (developer) HuaweiExplorer()
}

/** Every exported screen in Huawei's packages, searchable. Developer options only. */
@Composable
private fun HuaweiExplorer() {
    val context = LocalContext.current
    var packages by remember { mutableStateOf<List<HuaweiHub.PackageEntry>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { packages = withContext(Dispatchers.IO) { HuaweiHub.scan(context, all = false) } }

    Text("Huawei screen explorer", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
    OutlinedTextField(
        value = query, onValueChange = { query = it },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        placeholder = { Text("Search ${packages.size} Huawei apps") },
        singleLine = true, shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(12.dp))
    val q = query.trim().lowercase()
    SettingsGroup(footer = "Opens screens Huawei apps make available to other apps. Some are blocked by Huawei.") {
        packages.filter { q.isEmpty() || it.label.lowercase().contains(q) || it.packageName.contains(q) }.forEach { p ->
            val expanded = open == p.packageName
            ListItem(
                headlineContent = { Text(p.label) },
                supportingContent = { Text("${p.exportedActivities.size} screens · ${p.packageName}") },
                trailingContent = { Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { open = if (expanded) null else p.packageName },
            )
            AnimatedVisibility(expanded) {
                Column(Modifier.padding(start = 24.dp)) {
                    p.exportedActivities.forEach { a ->
                        Text(
                            a.removePrefix(p.packageName),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().clickable { HuaweiHub.openActivity(context, p.packageName, a) }.padding(vertical = 8.dp, horizontal = 16.dp),
                        )
                    }
                }
            }
        }
    }
}
