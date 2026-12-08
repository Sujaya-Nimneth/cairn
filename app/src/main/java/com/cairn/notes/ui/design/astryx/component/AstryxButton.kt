package com.cairn.notes.ui.design.astryx.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme
import com.cairn.notes.ui.design.astryx.token.AstryxControlSize

enum class AstryxButtonVariant {
    PRIMARY,
    SECONDARY,
    GHOST,
    DESTRUCTIVE,
}

/**
 * Astryx button: one primary action per view, secondary/ghost for the rest.
 * Labels describe the action. Exposes leading icon, trailing content, loading,
 * and width slots.
 */
@Composable
fun AstryxButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: AstryxButtonVariant = AstryxButtonVariant.SECONDARY,
    size: AstryxControlSize = AstryxControlSize.MEDIUM,
    enabled: Boolean = true,
    loading: Boolean = false,
    fillWidth: Boolean = false,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val shapes = AstryxTheme.shapes
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val baseBackground = when (variant) {
        AstryxButtonVariant.PRIMARY -> colors.accent
        AstryxButtonVariant.SECONDARY -> Color.Transparent
        AstryxButtonVariant.GHOST -> Color.Transparent
        AstryxButtonVariant.DESTRUCTIVE -> colors.error
    }
    val baseContent = when (variant) {
        AstryxButtonVariant.PRIMARY -> colors.onAccent
        AstryxButtonVariant.SECONDARY -> colors.textPrimary
        AstryxButtonVariant.GHOST -> colors.textPrimary
        AstryxButtonVariant.DESTRUCTIVE -> colors.onError
    }

    val background = when {
        !enabled -> colors.backgroundMuted
        pressed && (variant == AstryxButtonVariant.SECONDARY || variant == AstryxButtonVariant.GHOST) ->
            colors.overlayHover
        pressed -> lerp(baseBackground, baseContent, 0.08f)
        else -> baseBackground
    }
    val contentColor = if (enabled) baseContent else colors.textDisabled
    val shape: Shape = shapes.control
    val horizontalPadding = when (size) {
        AstryxControlSize.SMALL -> spacing.space3
        AstryxControlSize.MEDIUM -> spacing.space4
        AstryxControlSize.LARGE -> spacing.space5
    }
    val labelStyle = when (size) {
        AstryxControlSize.SMALL -> typography.supporting
        else -> typography.label
    }

    Row(
        modifier = modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = sizing.controlHeight(size))
            .clip(shape)
            .background(background, shape)
            .then(
                if (variant == AstryxButtonVariant.SECONDARY && enabled) {
                    Modifier.border(BorderStroke(sizing.border, colors.borderEmphasized), shape)
                } else {
                    Modifier
                },
            )
            .minimumInteractiveComponentSize()
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = contentColor),
                enabled = enabled && !loading,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = horizontalPadding, vertical = spacing.space1_5),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(sizing.iconMd),
                color = contentColor,
                strokeWidth = sizing.border * 2,
            )
        } else {
            leadingIcon?.invoke()
        }
        if (loading || leadingIcon != null) {
            Box(Modifier.size(spacing.space2))
        }
        Text(
            text = label,
            style = labelStyle,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        trailingContent?.let {
            Box(Modifier.size(spacing.space2))
            it()
        }
    }
}

/**
 * Icon-only button. A content description is mandatory for accessibility.
 */
@Composable
fun AstryxIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = false,
    destructive: Boolean = false,
    selected: Boolean = false,
) {
    val colors = AstryxTheme.colors
    val sizing = AstryxTheme.sizing
    val interactionSource = remember { MutableInteractionSource() }
    val background = when {
        !enabled -> Color.Transparent
        filled -> colors.accent
        selected -> colors.accentMuted
        else -> Color.Transparent
    }
    val tint = when {
        !enabled -> colors.iconDisabled
        destructive -> colors.error
        filled -> colors.onAccent
        selected -> colors.iconAccent
        else -> colors.iconPrimary
    }
    Box(
        modifier = modifier
            .size(sizing.touchTarget)
            .clip(CircleShape)
            .background(background, CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = tint, bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(sizing.iconLg),
        )
    }
}
