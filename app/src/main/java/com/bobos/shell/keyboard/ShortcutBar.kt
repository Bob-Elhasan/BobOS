package com.bobos.shell.keyboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** iPad-style shortcut bar above the keys. */
@Composable
fun ShortcutBar(
    language: String,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onPaste: () -> Unit,
    onLanguage: () -> Unit,
    onCut: () -> Unit,
    onCopy: () -> Unit,
    onSelectAll: () -> Unit,
    onSwitchKeyboard: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BarIcon(Icons.Filled.Undo, "Undo", onUndo)
        BarIcon(Icons.Filled.Redo, "Redo", onRedo)
        BarIcon(Icons.Filled.ContentPaste, "Paste", onPaste)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Text(
                language,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onLanguage).padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
        BarIcon(Icons.Filled.ContentCut, "Cut", onCut)
        BarIcon(Icons.Filled.ContentCopy, "Copy", onCopy)
        BarIcon(Icons.Filled.SelectAll, "Select all", onSelectAll)
        Spacer(Modifier.size(8.dp))
        BarIcon(Icons.Filled.Keyboard, "Switch keyboard", onSwitchKeyboard)
    }
}

@Composable
private fun BarIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp)) }
}
