package com.cairn.notes.ui.design.astryx.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme

/**
 * Astryx app bar. Handles the status-bar inset itself; the title truncates
 * rather than pushing actions off-screen.
 */
@Composable
fun AstryxTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.backgroundBody,
        contentColor = colors.textPrimary,
    ) {
        Row(
            modifier = Modifier
                .statusBarsPadding()
                .heightIn(min = sizing.topBar)
                .padding(
                    start = if (navigationIcon != null) spacing.space1 else spacing.space4,
                    end = spacing.space2,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.space1),
        ) {
            navigationIcon?.invoke()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = spacing.space2),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = title,
                    style = typography.heading4,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = typography.supporting,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.space0_5),
                content = actions,
            )
        }
    }
}
