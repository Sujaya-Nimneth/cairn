package com.cairn.notes.ui.design.astryx.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme

/**
 * Filter/selection chip. Controlled: selection is owned by the caller.
 */
@Composable
fun AstryxChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val shapes = AstryxTheme.shapes
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography
    val interactionSource = remember { MutableInteractionSource() }

    val background = when {
        !enabled -> colors.backgroundMuted
        selected -> colors.accentMuted
        else -> colors.backgroundSurface
    }
    val contentColor = when {
        !enabled -> colors.textDisabled
        selected -> colors.textAccent
        else -> colors.textSecondary
    }
    val borderColor = when {
        !enabled -> colors.border
        selected -> colors.accent
        else -> colors.borderEmphasized
    }

    Row(
        modifier = modifier
            .heightIn(min = sizing.controlSm)
            .clip(shapes.full)
            .background(background, shapes.full)
            .border(BorderStroke(sizing.border, borderColor), shapes.full)
            .minimumInteractiveComponentSize()
            .toggleable(
                value = selected,
                interactionSource = interactionSource,
                indication = ripple(color = contentColor, bounded = true),
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onClick() },
            )
            .padding(horizontal = spacing.space3, vertical = spacing.space1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.space1_5),
    ) {
        leadingIcon?.let {
            Box(Modifier.size(sizing.iconSm)) { it() }
        }
        Text(
            text = label,
            style = typography.supporting,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
