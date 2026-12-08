package com.cairn.notes.ui.design.astryx.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme

@Composable
fun AstryxDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = AstryxTheme.sizing.border,
        color = AstryxTheme.colors.border,
    )
}

@Composable
fun AstryxSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val typography = AstryxTheme.typography
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.space4, vertical = spacing.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = typography.heading6,
            color = colors.textSecondary,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke(this)
    }
}

@Composable
fun AstryxSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = AstryxTheme.colors
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = colors.onAccent,
            checkedTrackColor = colors.accent,
            checkedBorderColor = colors.accent,
            checkedIconColor = colors.onAccent,
            uncheckedThumbColor = colors.textSecondary,
            uncheckedTrackColor = colors.backgroundMuted,
            uncheckedBorderColor = colors.borderEmphasized,
            uncheckedIconColor = colors.textSecondary,
            disabledCheckedThumbColor = colors.textDisabled,
            disabledCheckedTrackColor = colors.backgroundMuted,
            disabledCheckedBorderColor = colors.border,
            disabledUncheckedThumbColor = colors.textDisabled,
            disabledUncheckedTrackColor = colors.backgroundMuted,
            disabledUncheckedBorderColor = colors.border,
        ),
    )
}

@Composable
fun AstryxEmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val typography = AstryxTheme.typography
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.space8, vertical = spacing.space12),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.space3),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.iconSecondary,
            modifier = Modifier.size(AstryxTheme.sizing.iconXl),
        )
        Text(
            text = title,
            style = typography.heading4,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = message,
            style = typography.body,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
        )
        action?.invoke()
    }
}
