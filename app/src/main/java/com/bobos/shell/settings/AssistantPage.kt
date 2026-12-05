package com.bobos.shell.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.bobos.shell.assistant.AssistantActivity
import com.bobos.shell.assistant.AssistantStore
import com.bobos.shell.assistant.Provider
import com.bobos.shell.ui.Bob

/** Settings > Assistant: which assistant, keys, models, screen and control. */
@Composable
fun AssistantPage() {
    val context = LocalContext.current
    rememberResumeTick()
    var provider by remember { mutableStateOf(AssistantStore.provider(context)) }
    var claudeModel by remember { mutableStateOf(AssistantStore.claudeModel(context)) }
    var geminiModel by remember { mutableStateOf(AssistantStore.geminiModel(context)) }
    var share by remember { mutableStateOf(AssistantStore.shareScreen(context)) }
    var control by remember { mutableStateOf(AssistantStore.allowControl(context)) }
    var tick by remember { mutableStateOf(0) }

    SettingsGroup(
        footer = "Open it from the sparkle button in the dock or the bottom bar, from Home search, or assign it to a pen gesture or key in Pen & Keys.",
    ) {
        ListItem(
            headlineContent = { Text("Try the assistant") },
            supportingContent = { Text("Opens as a panel on the right, over your apps.") },
            trailingContent = { Button(onClick = { AssistantActivity.open(context) }) { Text("Open") } },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }

    SettingsGroup("Assistant") {
        Provider.entries.forEach { p ->
            val connected = remember(tick) { AssistantStore.apiKey(context, p) != null }
            ListItem(
                headlineContent = { Text(p.label) },
                supportingContent = { Text(if (connected) "Connected with your API key" else "Not connected: open the assistant and paste a key") },
                leadingContent = { RadioButton(selected = provider == p, onClick = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    provider = p
                    AssistantStore.setProvider(context, p)
                },
            )
        }
    }

    SettingsGroup("Claude model", footer = "Opus is the most capable. Sonnet and Haiku answer faster and cost less per question.") {
        AssistantStore.claudeModels.forEach { (id, label) ->
            ListItem(
                headlineContent = { Text(label) },
                leadingContent = { RadioButton(selected = claudeModel == id, onClick = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    claudeModel = id
                    AssistantStore.setClaudeModel(context, id)
                },
            )
        }
    }

    SettingsGroup("Gemini model", footer = "Any model name from Google AI Studio, for example gemini-pro-latest or gemini-flash-latest.") {
        Column(Modifier.padding(horizontal = Bob.Space.lg, vertical = Bob.Space.sm)) {
            OutlinedTextField(
                value = geminiModel,
                onValueChange = {
                    geminiModel = it
                    AssistantStore.setGeminiModel(context, it)
                },
                singleLine = true,
                label = { Text("Model") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    SettingsGroup("Privacy and control") {
        SwitchRow(
            "Attach the screen",
            "Takes a picture of the screen when you open the assistant. You can remove it before sending.",
            share,
        ) {
            share = it
            AssistantStore.setShareScreen(context, it)
        }
        SwitchRow(
            "Let the assistant use the tablet",
            "Open apps, place and close windows, open panels and links. Window control needs Bob Power.",
            control,
        ) {
            control = it
            AssistantStore.setAllowControl(context, it)
        }
    }

    SettingsGroup("Keys") {
        Provider.entries.forEach { p ->
            val connected = remember(tick) { AssistantStore.apiKey(context, p) != null }
            if (connected) {
                ListItem(
                    headlineContent = { Text("Remove ${p.label} key") },
                    supportingContent = { Text("Deletes it from this tablet.") },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        AssistantStore.setApiKey(context, p, null)
                        tick++
                    },
                )
            }
        }
    }
}
