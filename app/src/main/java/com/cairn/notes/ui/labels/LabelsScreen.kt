package com.cairn.notes.ui.labels

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.notes.R
import com.cairn.notes.ui.components.CairnConfirmDialog
import com.cairn.notes.ui.design.astryx.component.AstryxButton
import com.cairn.notes.ui.design.astryx.component.AstryxButtonVariant
import com.cairn.notes.ui.design.astryx.component.AstryxDivider
import com.cairn.notes.ui.design.astryx.component.AstryxEmptyState
import com.cairn.notes.ui.design.astryx.component.AstryxIconButton
import com.cairn.notes.ui.design.astryx.component.AstryxTextInput
import com.cairn.notes.ui.design.astryx.component.AstryxTopBar
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme
import com.cairn.notes.ui.design.astryx.token.AstryxControlSize

@Composable
fun LabelsScreen(
    onBack: () -> Unit,
    viewModel: LabelsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.backgroundBody),
    ) {
        AstryxTopBar(
            title = stringResource(R.string.labels_title),
            navigationIcon = {
                AstryxIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    onClick = onBack,
                )
            },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.gutter, vertical = spacing.space2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.space2),
        ) {
            AstryxTextInput(
                value = state.newName,
                onValueChange = viewModel::onNewNameChange,
                modifier = Modifier.weight(1f),
                placeholder = stringResource(R.string.labels_create_hint),
                supportingText = if (state.createError) {
                    stringResource(R.string.labels_create_error)
                } else {
                    null
                },
                isError = state.createError,
                singleLine = true,
            )
            AstryxButton(
                label = stringResource(R.string.labels_create_action),
                onClick = viewModel::create,
                variant = AstryxButtonVariant.PRIMARY,
                size = AstryxControlSize.SMALL,
                enabled = state.newName.isNotBlank(),
            )
        }

        when {
            state.loading -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = colors.accent)
                }
            }
            state.labels.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    AstryxEmptyState(
                        icon = Icons.AutoMirrored.Outlined.Label,
                        title = stringResource(R.string.labels_empty_title),
                        message = stringResource(R.string.labels_empty_message),
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = spacing.gutter,
                        end = spacing.gutter,
                        bottom = spacing.space8,
                    ),
                ) {
                    itemsIndexed(
                        items = state.labels,
                        key = { _, summary -> summary.label.id },
                    ) { index, summary ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = sizing.touchTarget)
                                .padding(vertical = spacing.space1),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.space3),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Label,
                                contentDescription = null,
                                tint = colors.iconSecondary,
                                modifier = Modifier.size(sizing.iconMd),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = summary.label.name,
                                    style = typography.label,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.labels_note_count,
                                        summary.noteCount,
                                        summary.noteCount,
                                    ),
                                    style = typography.supporting,
                                    color = colors.textSecondary,
                                )
                            }
                            AstryxIconButton(
                                icon = Icons.Outlined.Edit,
                                contentDescription = stringResource(R.string.labels_edit),
                                onClick = { viewModel.startRename(summary) },
                            )
                            AstryxIconButton(
                                icon = Icons.Outlined.Delete,
                                contentDescription = stringResource(R.string.labels_delete_action),
                                onClick = { viewModel.requestDelete(summary) },
                                destructive = true,
                            )
                        }
                        if (index < state.labels.lastIndex) {
                            AstryxDivider()
                        }
                    }
                }
            }
        }
    }

    state.editing?.let { summary ->
        CairnConfirmDialog(
            title = stringResource(R.string.labels_rename_title),
            message = summary.label.name,
            confirmLabel = stringResource(R.string.labels_rename_action),
            onConfirm = viewModel::confirmRename,
            onDismiss = viewModel::cancelRename,
            confirmEnabled = state.renameName.isNotBlank(),
            extraContent = {
                AstryxTextInput(
                    value = state.renameName,
                    onValueChange = viewModel::onRenameChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.labels_rename_title),
                    supportingText = if (state.renameError) {
                        stringResource(R.string.labels_duplicate)
                    } else {
                        null
                    },
                    isError = state.renameError,
                    singleLine = true,
                )
            },
        )
    }

    state.deleting?.let { summary ->
        CairnConfirmDialog(
            title = stringResource(R.string.labels_delete_title),
            message = stringResource(R.string.labels_delete_message_named, summary.label.name),
            confirmLabel = stringResource(R.string.labels_delete_action),
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::cancelDelete,
            destructive = true,
        )
    }
}
