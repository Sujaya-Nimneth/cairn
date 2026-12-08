package com.cairn.notes.ui.design.astryx.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme

/**
 * Astryx content container. Reserve cards for the note grid and modal
 * surfaces; settings and label lists should use dense rows instead.
 */
@Composable
fun AstryxCard(
    modifier: Modifier = Modifier,
    color: Color = AstryxTheme.colors.backgroundCard,
    contentColor: Color = AstryxTheme.colors.textPrimary,
    shape: Shape = AstryxTheme.shapes.card,
    bordered: Boolean = true,
    elevation: Dp = AstryxTheme.elevation.none,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val border = if (bordered) {
        BorderStroke(AstryxTheme.sizing.border, AstryxTheme.colors.border)
    } else {
        null
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = color,
            contentColor = contentColor,
            border = border,
            shadowElevation = elevation,
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = color,
            contentColor = contentColor,
            border = border,
            shadowElevation = elevation,
        ) {
            Column(content = content)
        }
    }
}
