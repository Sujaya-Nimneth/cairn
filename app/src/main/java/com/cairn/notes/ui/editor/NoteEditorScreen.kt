package com.cairn.notes.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.notes.R
import com.cairn.notes.domain.model.ChecklistItem
import com.cairn.notes.domain.model.Label
import com.cairn.notes.domain.model.NoteType
import com.cairn.notes.ui.components.CairnConfirmDialog
import com.cairn.notes.ui.design.astryx.component.AstryxButton
import com.cairn.notes.ui.design.astryx.component.AstryxButtonVariant
import com.cairn.notes.ui.design.astryx.component.AstryxChip
import com.cairn.notes.ui.design.astryx.component.AstryxDivider
import com.cairn.notes.ui.design.astryx.component.AstryxEmptyState
import com.cairn.notes.ui.design.astryx.component.AstryxIconButton
import com.cairn.notes.ui.design.astryx.component.AstryxSheet
import com.cairn.notes.ui.design.astryx.component.AstryxStatusDot
import com.cairn.notes.ui.design.astryx.component.AstryxTextInput
import com.cairn.notes.ui.design.astryx.component.AstryxTopBar
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme
import com.cairn.notes.ui.design.astryx.token.AstryxControlSize
import com.cairn.notes.ui.design.astryx.token.AstryxStatus
import com.cairn.notes.ui.notes.TintPickerSheet

@Composable
fun NoteEditorScreen(
    onBack: () -> Unit,
    viewModel: NoteEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography

    var showColorSheet by remember { mutableStateOf(false) }
    var showLabelSheet by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var exiting by remember { mutableStateOf(false) }

    val exit: () -> Unit = {
        if (!exiting) {
            exiting = true
            viewModel.saveThenExit(onBack)
        }
    }

    BackHandler { exit() }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.flushSave()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.saveFailed) {
        if (state.saveFailed) exiting = false
    }

    val subtitle = when (state.saveStatus) {
        NoteEditorViewModel.SaveStatus.IDLE -> stringResource(R.string.vault_status)
        NoteEditorViewModel.SaveStatus.DIRTY -> stringResource(R.string.editor_unsaved)
        NoteEditorViewModel.SaveStatus.SAVING -> stringResource(R.string.editor_saving)
        NoteEditorViewModel.SaveStatus.SAVED -> stringResource(R.string.editor_saved)
        NoteEditorViewModel.SaveStatus.FAILED -> stringResource(R.string.editor_save_failed)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.backgroundBody)
            .imePadding(),
    ) {
        AstryxTopBar(
            title = stringResource(
                if (state.persisted) R.string.editor_edit_title else R.string.editor_new_title,
            ),
            subtitle = subtitle,
            navigationIcon = {
                AstryxIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    onClick = exit,
                )
            },
            actions = {
                AstryxIconButton(
                    icon = Icons.Outlined.PushPin,
                    contentDescription = stringResource(
                        if (state.pinned) R.string.editor_unpin else R.string.editor_pin,
                    ),
                    onClick = viewModel::togglePin,
                    selected = state.pinned,
                )
                AstryxIconButton(
                    icon = Icons.Outlined.Palette,
                    contentDescription = stringResource(R.string.editor_color),
                    onClick = { showColorSheet = true },
                )
                AstryxIconButton(
                    icon = Icons.AutoMirrored.Outlined.Label,
                    contentDescription = stringResource(R.string.editor_labels),
                    onClick = { showLabelSheet = true },
                )
                Box {
                    AstryxIconButton(
                        icon = Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.editor_more),
                        onClick = { showMoreMenu = true },
                    )
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false },
                        containerColor = colors.backgroundPopover,
                        shape = AstryxTheme.shapes.card,
                        tonalElevation = AstryxTheme.elevation.none,
                        shadowElevation = AstryxTheme.elevation.med,
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(
                                        if (state.archived) {
                                            R.string.editor_unarchive
                                        } else {
                                            R.string.editor_archive
                                        },
                                    ),
                                    style = typography.label,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (state.archived) {
                                        Icons.Outlined.Unarchive
                                    } else {
                                        Icons.Outlined.Archive
                                    },
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                showMoreMenu = false
                                viewModel.archiveAndExit(onBack)
                            },
                            colors = MenuDefaults.itemColors(
                                textColor = colors.textPrimary,
                                leadingIconColor = colors.iconSecondary,
                            ),
                        )
                        if (state.persisted || state.hasContent) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.editor_delete),
                                        style = typography.label,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Delete,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    showDeleteDialog = true
                                },
                                colors = MenuDefaults.itemColors(
                                    textColor = colors.error,
                                    leadingIconColor = colors.error,
                                ),
                            )
                        }
                    }
                }
            },
        )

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
            state.missing -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    AstryxEmptyState(
                        icon = Icons.AutoMirrored.Outlined.Notes,
                        title = stringResource(R.string.editor_missing_title),
                        message = stringResource(R.string.editor_missing_message),
                        action = {
                            AstryxButton(
                                label = stringResource(R.string.common_back),
                                onClick = onBack,
                                variant = AstryxButtonVariant.PRIMARY,
                                size = AstryxControlSize.SMALL,
                            )
                        },
                    )
                }
            }
            else -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = sizing.editorMaxWidth)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = spacing.gutter, vertical = spacing.space3),
                    ) {
                        val selectedLabels = state.allLabels.filter {
                            it.id in state.selectedLabelIds
                        }
                        if (selectedLabels.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(spacing.space2),
                            ) {
                                selectedLabels.forEach { label ->
                                    AstryxChip(
                                        label = label.name,
                                        selected = true,
                                        onClick = { showLabelSheet = true },
                                    )
                                }
                            }
                            Spacer(Modifier.height(spacing.space3))
                        }

                        BasicTextField(
                            value = state.title,
                            onValueChange = viewModel::onTitleChange,
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            textStyle = typography.heading2.copy(color = colors.textPrimary),
                            cursorBrush = SolidColor(colors.accent),
                            decorationBox = { innerTextField ->
                                Box {
                                    if (state.title.isEmpty()) {
                                        Text(
                                            text = stringResource(R.string.editor_title_hint),
                                            style = typography.heading2,
                                            color = colors.textDisabled,
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )

                        Spacer(Modifier.height(spacing.space3))

                        if (state.type == NoteType.CHECKLIST) {
                            ChecklistEditor(
                                items = state.checklist,
                                onToggle = viewModel::toggleChecklistItem,
                                onTextChange = viewModel::updateChecklistText,
                                onRemove = viewModel::removeChecklistItem,
                                onMoveUp = { id -> viewModel.moveChecklistItem(id, -1) },
                                onMoveDown = { id -> viewModel.moveChecklistItem(id, 1) },
                                onAdd = viewModel::addChecklistItem,
                            )
                        } else {
                            BasicTextField(
                                value = state.body,
                                onValueChange = viewModel::onBodyChange,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = sizing.editorBodyMinHeight),
                                textStyle = typography.body.copy(color = colors.textPrimary),
                                cursorBrush = SolidColor(colors.accent),
                                decorationBox = { innerTextField ->
                                    Box {
                                        if (state.body.isEmpty()) {
                                            Text(
                                                text = stringResource(R.string.editor_body_hint),
                                                style = typography.body,
                                                color = colors.textDisabled,
                                            )
                                        }
                                        innerTextField()
                                    }
                                },
                            )
                        }

                        Spacer(Modifier.height(spacing.space8))
                        AstryxDivider()
                        Spacer(Modifier.height(spacing.space3))
                        AstryxStatusDot(
                            status = AstryxStatus.SUCCESS,
                            label = stringResource(R.string.vault_status),
                        )
                    }
                }
            }
        }
    }

    if (showColorSheet) {
        TintPickerSheet(
            selected = state.tint,
            allowClear = false,
            onSelect = { tint ->
                if (tint != null) viewModel.setTint(tint)
                showColorSheet = false
            },
            onDismiss = { showColorSheet = false },
        )
    }

    if (showLabelSheet) {
        LabelSheet(
            labels = state.allLabels,
            selectedIds = state.selectedLabelIds,
            error = state.labelError,
            onToggle = viewModel::toggleLabel,
            onAdd = viewModel::addLabel,
            onDismiss = {
                showLabelSheet = false
                viewModel.clearLabelError()
            },
        )
    }

    if (showDeleteDialog) {
        CairnConfirmDialog(
            title = stringResource(R.string.editor_delete_title),
            message = stringResource(R.string.editor_delete_message),
            confirmLabel = stringResource(R.string.editor_delete),
            onConfirm = {
                showDeleteDialog = false
                viewModel.trashAndExit(onBack)
            },
            onDismiss = { showDeleteDialog = false },
            destructive = true,
        )
    }
}

@Composable
private fun ChecklistEditor(
    items: List<ChecklistItem>,
    onToggle: (String) -> Unit,
    onTextChange: (String, String) -> Unit,
    onRemove: (String) -> Unit,
    onMoveUp: (String) -> Unit,
    onMoveDown: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val spacing = AstryxTheme.spacing

    Column(verticalArrangement = Arrangement.spacedBy(spacing.space1)) {
        items.forEachIndexed { index, item ->
            key(item.id) {
                ChecklistRow(
                    item = item,
                    canMoveUp = index > 0,
                    canMoveDown = index < items.lastIndex,
                    onToggle = { onToggle(item.id) },
                    onTextChange = { text -> onTextChange(item.id, text) },
                    onRemove = { onRemove(item.id) },
                    onMoveUp = { onMoveUp(item.id) },
                    onMoveDown = { onMoveDown(item.id) },
                )
            }
        }
        AstryxButton(
            label = stringResource(R.string.editor_add_item),
            onClick = onAdd,
            variant = AstryxButtonVariant.GHOST,
            size = AstryxControlSize.SMALL,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    tint = AstryxTheme.colors.iconPrimary,
                    modifier = Modifier.size(AstryxTheme.sizing.iconMd),
                )
            },
        )
    }
}

@Composable
private fun ChecklistRow(
    item: ChecklistItem,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggle: () -> Unit,
    onTextChange: (String) -> Unit,
    onRemove: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography
    val density = LocalDensity.current
    val dragThreshold = with(density) { sizing.touchTarget.toPx() }
    var accumulated by remember(item.id) { mutableStateOf(0f) }
    val toggleInteraction = remember { MutableInteractionSource() }
    val dragDescription = stringResource(R.string.editor_drag_item)
    val moveUpLabel = stringResource(R.string.editor_move_item_up)
    val moveDownLabel = stringResource(R.string.editor_move_item_down)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = sizing.touchTarget),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(sizing.touchTarget)
                .clip(CircleShape)
                .toggleable(
                    value = item.isChecked,
                    interactionSource = toggleInteraction,
                    indication = ripple(color = colors.accent, bounded = true),
                    role = Role.Checkbox,
                    onValueChange = { onToggle() },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (item.isChecked) {
                    Icons.Outlined.CheckCircle
                } else {
                    Icons.Outlined.RadioButtonUnchecked
                },
                contentDescription = null,
                tint = if (item.isChecked) colors.accent else colors.iconSecondary,
                modifier = Modifier.size(sizing.iconMd),
            )
        }

        BasicTextField(
            value = item.text,
            onValueChange = onTextChange,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = spacing.space1),
            textStyle = typography.body.copy(
                color = if (item.isChecked) colors.textDisabled else colors.textPrimary,
                textDecoration = if (item.isChecked) TextDecoration.LineThrough else null,
            ),
            cursorBrush = SolidColor(colors.accent),
            maxLines = 3,
            decorationBox = { innerTextField ->
                Box {
                    if (item.text.isEmpty()) {
                        Text(
                            text = stringResource(R.string.editor_checklist_hint),
                            style = typography.body,
                            color = colors.textSecondary,
                        )
                    }
                    innerTextField()
                }
            },
        )

        Box(
            modifier = Modifier
                .size(sizing.touchTarget)
                .pointerInput(item.id) {
                    detectDragGesturesAfterLongPress(
                        onDrag = { change, dragAmount ->
                            change.consume()
                            accumulated += dragAmount.y
                            if (accumulated > dragThreshold) {
                                onMoveDown()
                                accumulated = 0f
                            } else if (accumulated < -dragThreshold) {
                                onMoveUp()
                                accumulated = 0f
                            }
                        },
                        onDragEnd = { accumulated = 0f },
                        onDragCancel = { accumulated = 0f },
                    )
                }
                .semantics {
                    contentDescription = dragDescription
                    customActions = buildList {
                        if (canMoveUp) {
                            add(
                                CustomAccessibilityAction(moveUpLabel) {
                                    onMoveUp()
                                    true
                                },
                            )
                        }
                        if (canMoveDown) {
                            add(
                                CustomAccessibilityAction(moveDownLabel) {
                                    onMoveDown()
                                    true
                                },
                            )
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.DragHandle,
                contentDescription = null,
                tint = colors.iconSecondary,
                modifier = Modifier.size(sizing.iconMd),
            )
        }

        AstryxIconButton(
            icon = Icons.Outlined.Close,
            contentDescription = stringResource(R.string.editor_remove_item),
            onClick = onRemove,
        )
    }
}

@Composable
private fun LabelSheet(
    labels: List<Label>,
    selectedIds: Set<String>,
    error: NoteEditorViewModel.LabelError?,
    onToggle: (String) -> Unit,
    onAdd: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val shapes = AstryxTheme.shapes
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography
    var name by remember { mutableStateOf("") }

    val errorText = when (error) {
        NoteEditorViewModel.LabelError.INVALID -> stringResource(R.string.editor_label_invalid)
        NoteEditorViewModel.LabelError.DUPLICATE -> stringResource(R.string.editor_label_duplicate)
        null -> null
    }

    AstryxSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.editor_labels_title),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.space2),
        ) {
            AstryxTextInput(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.weight(1f),
                placeholder = stringResource(R.string.editor_new_label_hint),
                supportingText = errorText,
                isError = errorText != null,
                singleLine = true,
            )
            AstryxButton(
                label = stringResource(R.string.editor_add_label),
                onClick = {
                    if (name.isNotBlank()) {
                        onAdd(name)
                        name = ""
                    }
                },
                enabled = name.isNotBlank(),
                size = AstryxControlSize.SMALL,
            )
        }

        if (labels.isEmpty()) {
            Text(
                text = stringResource(R.string.editor_labels_none),
                style = typography.supporting,
                color = colors.textSecondary,
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = sizing.editorBodyMinHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.space1),
            ) {
                labels.forEach { label ->
                    val selected = label.id in selectedIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shapes.control)
                            .toggleable(
                                value = selected,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = ripple(color = colors.accent),
                                role = Role.Checkbox,
                                onValueChange = { onToggle(label.id) },
                            )
                            .heightIn(min = sizing.touchTarget)
                            .padding(horizontal = spacing.space2),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.space3),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Label,
                            contentDescription = null,
                            tint = colors.iconSecondary,
                            modifier = Modifier.size(sizing.iconMd),
                        )
                        Text(
                            text = label.name,
                            style = typography.label,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(sizing.iconMd),
                            )
                        }
                    }
                }
            }
        }
    }
}
