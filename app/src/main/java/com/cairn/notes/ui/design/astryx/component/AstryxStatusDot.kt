package com.cairn.notes.ui.design.astryx.component

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme
import com.cairn.notes.ui.design.astryx.token.AstryxStatus

/**
 * Small status dot. Always pair with a visible text label; color alone never
 * carries meaning. Used for "Local only · Encrypted" style indicators.
 */
@Composable
fun AstryxStatusDot(
    status: AstryxStatus,
    label: String,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    pulsing: Boolean = false,
    labelColor: androidx.compose.ui.graphics.Color = AstryxTheme.colors.textSecondary,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val typography = AstryxTheme.typography

    val dotColor = if (status == AstryxStatus.NEUTRAL) colors.textDisabled else colors.statusFill(status)
    val alpha = if (pulsing) {
        val transition = rememberInfiniteTransition(label = "status-pulse")
        val value by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "status-pulse-alpha",
        )
        value
    } else {
        1f
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.space1_5),
    ) {
        Box(
            modifier = Modifier
                .size(spacing.space2)
                .alpha(alpha)
                .clip(CircleShape)
                .background(dotColor, CircleShape)
                .semantics {
                    if (!showLabel) contentDescription = label
                },
        )
        if (showLabel) {
            Text(
                text = label,
                style = typography.supporting,
                color = labelColor,
            )
        }
    }
}
