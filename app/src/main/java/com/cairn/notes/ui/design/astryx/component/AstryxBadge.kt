package com.cairn.notes.ui.design.astryx.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme
import com.cairn.notes.ui.design.astryx.token.AstryxStatus

/**
 * Badge for counts and enumerated states only. Privacy/encryption status uses
 * [AstryxStatusDot] with inline text instead.
 */
@Composable
fun AstryxBadge(
    label: String,
    modifier: Modifier = Modifier,
    variant: AstryxStatus = AstryxStatus.NEUTRAL,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val shapes = AstryxTheme.shapes
    val typography = AstryxTheme.typography

    val background = if (variant == AstryxStatus.NEUTRAL) {
        colors.backgroundMuted
    } else {
        colors.statusFill(variant)
    }
    val content = if (variant == AstryxStatus.NEUTRAL) {
        colors.textSecondary
    } else {
        colors.statusOn(variant)
    }

    Row(
        modifier = modifier
            .clip(shapes.full)
            .background(background, shapes.full)
            .padding(horizontal = spacing.space2, vertical = spacing.space0_5),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.space1),
    ) {
        leadingIcon?.let {
            Box(Modifier.size(spacing.space3)) { it() }
        }
        Text(
            text = label,
            style = typography.supporting,
            color = content,
            maxLines = 1,
        )
    }
}

@Composable
fun AstryxCountBadge(count: Int, modifier: Modifier = Modifier) {
    AstryxBadge(label = count.toString(), modifier = modifier)
}
