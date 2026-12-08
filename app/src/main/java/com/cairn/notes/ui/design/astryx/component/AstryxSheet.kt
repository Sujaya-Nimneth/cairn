package com.cairn.notes.ui.design.astryx.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme

/**
 * Astryx bottom sheet for pickers, label selection, and backup prompts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AstryxSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val shapes = AstryxTheme.shapes
    val typography = AstryxTheme.typography

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        containerColor = colors.backgroundSurface,
        contentColor = colors.textPrimary,
        scrimColor = colors.overlay,
        shape = shapes.sheet,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = spacing.space2)
                    .size(width = spacing.space8, height = spacing.space1)
                    .clip(shapes.full)
                    .background(colors.borderEmphasized, shapes.full),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = spacing.space4)
                .padding(bottom = spacing.space6),
            verticalArrangement = Arrangement.spacedBy(spacing.space3),
        ) {
            if (title != null) {
                Text(
                    text = title,
                    style = typography.heading4,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(top = spacing.space1),
                )
            }
            content()
        }
    }
}
