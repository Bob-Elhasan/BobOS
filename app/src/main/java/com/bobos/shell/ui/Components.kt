package com.bobos.shell.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp

/**
 * Bob OS component kit. Feature code composes screens from these and from
 * stock Material 3 components; it does not restyle surfaces by hand.
 */

/** A floating surface: panels, sheets, menus, the launcher. Solid tonal fill, hairline outline, soft shadow. */
@Composable
fun BobPanel(
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = Bob.Shape.xl,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(Bob.Size.stroke, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = Bob.Space.sm,
        content = content,
    )
}

/** A group of related rows or content inside a page or panel. */
@Composable
fun BobCard(
    modifier: Modifier = Modifier,
    padding: Dp = Bob.Space.lg,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .clip(Bob.Shape.lg)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(padding),
        content = content,
    )
}

/** Small caps-free label above a group. */
@Composable
fun BobSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(horizontal = Bob.Space.lg, vertical = Bob.Space.sm),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** One row: optional leading icon, title, optional supporting line, optional trailing control. */
@Composable
fun BobRow(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    icon: ImageVector? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val fill = if (selected) colors.secondaryContainer else Color.Transparent
    val content = if (selected) colors.onSecondaryContainer else colors.onSurface
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = Bob.Size.row)
            .clip(Bob.Shape.md)
            .background(fill)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = Bob.Space.lg, vertical = Bob.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Bob.Space.lg),
    ) {
        val alpha = if (enabled) 1f else Bob.DISABLED_ALPHA
        if (icon != null) {
            Icon(icon, null, Modifier.size(Bob.Size.icon), tint = (if (selected) content else colors.onSurfaceVariant).copy(alpha = alpha))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = content.copy(alpha = alpha), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (supporting != null) {
                Text(supporting, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant.copy(alpha = alpha))
            }
        }
        if (trailing != null) Box { trailing() }
    }
}

/** A round, 48dp icon button on a tonal plate; [active] fills it with the accent. */
@Composable
fun BobIconPlate(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .size(Bob.Size.touch)
            .clip(Bob.Shape.md)
            .background(if (active) colors.primary else colors.surfaceContainerHighest)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(Bob.Size.icon), tint = if (active) colors.onPrimary else colors.onSurface)
    }
}
