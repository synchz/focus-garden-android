package org.synchz.focusgarden.feature.focus

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val DISABLED_ALPHA = 0.38f

/** Filled button for the main action. At least 56dp high. */
@Composable
internal fun PrimaryAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(
            minWidth = FocusSpacing.minTouchTarget,
            minHeight = FocusSpacing.primaryActionHeight,
        ),
    ) { Text(text = text, style = MaterialTheme.typography.labelLarge) }
}

/** Outlined button for a secondary action. At least 48dp high. */
@Composable
internal fun SecondaryAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) {
                MaterialTheme.colorScheme.outline
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
            },
        ),
        modifier = modifier.defaultMinSize(
            minWidth = FocusSpacing.minTouchTarget,
            minHeight = FocusSpacing.minTouchTarget,
        ),
    ) { Text(text = text, style = MaterialTheme.typography.labelLarge) }
}

/** Filled error colored button for an action that throws something away. The label says so. */
@Composable
internal fun DestructiveAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
        ),
        modifier = modifier.defaultMinSize(
            minWidth = FocusSpacing.minTouchTarget,
            minHeight = FocusSpacing.minTouchTarget,
        ),
    ) { Text(text = text, style = MaterialTheme.typography.labelLarge) }
}

/** Text only button, used for the safe choice in the dialog and for dismissing a notice. */
@Composable
internal fun QuietAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier.defaultMinSize(
            minWidth = FocusSpacing.minTouchTarget,
            minHeight = FocusSpacing.minTouchTarget,
        ),
    ) { Text(text = text, style = MaterialTheme.typography.labelLarge) }
}

/**
 * One length choice. A single choice group item (radio button role) with a state description.
 * Selection is shown by a check mark, a filled background and a bold label, not by color alone.
 */
@Composable
internal fun PresetChip(
    label: String,
    spokenLabel: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialTheme.shapes.large
    val container = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    val content = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val stateText = stringResource(
        if (selected) R.string.focus_preset_state_selected else R.string.focus_preset_state_not_selected,
    )
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = FocusSpacing.minTouchTarget, minHeight = FocusSpacing.minTouchTarget)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(shape)
            .background(container, shape)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = shape,
            )
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics {
                // "25 minutes" instead of the abbreviation on the chip.
                contentDescription = spokenLabel
                stateDescription = stateText
            }
            .padding(horizontal = FocusSpacing.md, vertical = FocusSpacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FocusSpacing.sm),
        ) {
            if (selected) CheckMark(color = content)
            Text(
                text = label,
                color = content,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun CheckMark(color: Color) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.12f
        drawLine(color, Offset(w * 0.15f, h * 0.55f), Offset(w * 0.4f, h * 0.8f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.4f, h * 0.8f), Offset(w * 0.85f, h * 0.25f), stroke, StrokeCap.Round)
    }
}
