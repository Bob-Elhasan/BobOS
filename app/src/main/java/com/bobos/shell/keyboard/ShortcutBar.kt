package com.bobos.shell.keyboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import com.bobos.shell.ui.Bob
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * One word offered in the bar.
 *
 * [correction]: space will replace what was typed with this word, so it is emphasized.
 * [asTyped]: the literal typed word, shown in quotes; tapping it keeps it.
 */
data class StripItem(val word: String, val correction: Boolean = false, val asTyped: Boolean = false)

/**
 * iPad-style shortcut bar above the keys. The centre shows up to three word
 * suggestions in fixed slots (left, middle, right; the middle one is the main
 * one), or the language name when there is nothing to suggest. [showCentre] is
 * false while password manager chips sit over the centre.
 */
@Composable
fun ShortcutBar(
    language: String,
    suggestions: List<StripItem?>,
    showCentre: Boolean,
    onSuggestion: (StripItem) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onPaste: () -> Unit,
    onLanguage: () -> Unit,
    onCut: () -> Unit,
    onCopy: () -> Unit,
    onSelectAll: () -> Unit,
    onSwitchKeyboard: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(Bob.Size.touch).padding(horizontal = Bob.Space.sm), verticalAlignment = Alignment.CenterVertically) {
        BarIcon(Icons.Filled.Undo, "Undo", onUndo)
        BarIcon(Icons.Filled.Redo, "Redo", onRedo)
        BarIcon(Icons.Filled.ContentPaste, "Paste", onPaste)
        Box(Modifier.weight(1f).fillMaxHeight().padding(horizontal = Bob.Space.sm), contentAlignment = Alignment.Center) {
            when {
                !showCentre -> Unit
                suggestions.any { it != null } -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    suggestions.forEachIndexed { i, item ->
                        if (i > 0) {
                            Box(Modifier.width(Bob.Size.stroke).height(Bob.Space.xl).background(MaterialTheme.colorScheme.outlineVariant))
                        }
                        SuggestionCell(item, main = i == suggestions.size / 2, Modifier.weight(1f), onSuggestion)
                    }
                }
                else -> Text(
                    language,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(Bob.Shape.sm).clickable(onClick = onLanguage).padding(horizontal = Bob.Space.lg, vertical = Bob.Space.md),
                )
            }
        }
        BarIcon(Icons.Filled.ContentCut, "Cut", onCut)
        BarIcon(Icons.Filled.ContentCopy, "Copy", onCopy)
        BarIcon(Icons.Filled.SelectAll, "Select all", onSelectAll)
        Spacer(Modifier.size(Bob.Space.sm))
        BarIcon(Icons.Filled.Keyboard, "Switch keyboard", onSwitchKeyboard)
    }
}

/** One suggestion slot, as tall as the bar. An empty slot keeps its place so the middle stays in the middle. */
@Composable
private fun SuggestionCell(item: StripItem?, main: Boolean, modifier: Modifier, onPick: (StripItem) -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.fillMaxHeight().clip(Bob.Shape.sm)
            .then(if (item != null) Modifier.clickable { onPick(item) } else Modifier)
            .padding(horizontal = Bob.Space.sm),
        contentAlignment = Alignment.Center,
    ) {
        if (item != null) {
            Text(
                if (item.asTyped) "“${item.word}”" else item.word,
                color = when {
                    item.correction -> c.primary
                    main -> c.onSurface
                    else -> c.onSurfaceVariant
                },
                style = if (main) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                fontWeight = if (item.correction) FontWeight.SemiBold else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BarIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(Bob.Size.touch).clip(Bob.Shape.sm).clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(Bob.Size.icon)) }
}
