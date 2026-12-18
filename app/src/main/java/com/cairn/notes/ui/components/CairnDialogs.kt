package com.cairn.notes.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.cairn.notes.R
import com.cairn.notes.ui.design.astryx.component.AstryxButton
import com.cairn.notes.ui.design.astryx.component.AstryxButtonVariant
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme
import com.cairn.notes.ui.design.astryx.token.AstryxControlSize

@Composable
fun CairnConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    extraContent: (@Composable () -> Unit)? = null,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val shapes = AstryxTheme.shapes
    val typography = AstryxTheme.typography

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundPopover,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        tonalElevation = AstryxTheme.elevation.none,
        shape = shapes.page,
        title = {
            Text(text = title, style = typography.heading4, color = colors.textPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.space3)) {
                Text(
                    text = message,
                    style = typography.body,
                    color = colors.textSecondary,
                )
                extraContent?.invoke()
            }
        },
        confirmButton = {
            AstryxButton(
                label = confirmLabel,
                onClick = onConfirm,
                enabled = confirmEnabled,
                variant = if (destructive) {
                    AstryxButtonVariant.DESTRUCTIVE
                } else {
                    AstryxButtonVariant.PRIMARY
                },
                size = AstryxControlSize.SMALL,
            )
        },
        dismissButton = {
            AstryxButton(
                label = stringResource(R.string.common_cancel),
                onClick = onDismiss,
                variant = AstryxButtonVariant.GHOST,
                size = AstryxControlSize.SMALL,
            )
        },
    )
}

@Composable
fun CairnNoticeDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
) {
    val colors = AstryxTheme.colors
    val shapes = AstryxTheme.shapes
    val typography = AstryxTheme.typography

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundPopover,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        tonalElevation = AstryxTheme.elevation.none,
        shape = shapes.page,
        title = {
            Text(text = title, style = typography.heading4, color = colors.textPrimary)
        },
        text = {
            Text(text = message, style = typography.body, color = colors.textSecondary)
        },
        confirmButton = {
            AstryxButton(
                label = confirmLabel,
                onClick = onDismiss,
                variant = AstryxButtonVariant.PRIMARY,
                size = AstryxControlSize.SMALL,
            )
        },
    )
}
