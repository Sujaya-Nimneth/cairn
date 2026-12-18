package com.cairn.notes.ui.notes

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import com.cairn.notes.R
import com.cairn.notes.domain.model.LabelSummary
import com.cairn.notes.domain.model.Note
import com.cairn.notes.domain.model.NoteMode
import com.cairn.notes.domain.model.NoteTint
import com.cairn.notes.domain.model.NoteType
import com.cairn.notes.ui.design.astryx.component.AstryxButton
import com.cairn.notes.ui.design.astryx.component.AstryxButtonVariant
import com.cairn.notes.ui.design.astryx.component.AstryxCard
import com.cairn.notes.ui.design.astryx.component.AstryxChip
import com.cairn.notes.ui.design.astryx.component.AstryxDivider
import com.cairn.notes.ui.design.astryx.component.AstryxEmptyState
import com.cairn.notes.ui.design.astryx.component.AstryxIconButton
import com.cairn.notes.ui.design.astryx.component.AstryxSheet
import com.cairn.notes.ui.design.astryx.component.AstryxTopBar
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme
import com.cairn.notes.ui.design.astryx.token.AstryxControlSize

@StringRes
fun NoteTint.labelRes(): Int = when (this) {
    NoteTint.DEFAULT -> R.string.tint_default
    NoteTint.BLUE -> R.string.tint_blue
    NoteTint.GREEN -> R.string.tint_green
    NoteTint.YELLOW -> R.string.tint_yellow
    NoteTint.ORANGE -> R.string.tint_orange
    NoteTint.PINK -> R.string.tint_pink
    NoteTint.PURPLE -> R.string.tint_purple
    NoteTint.TEAL -> R.string.tint_teal
    NoteTint.GRAY -> R.string.tint_gray
    NoteTint.RED -> R.string.tint_red
}

@Composable
fun NotesTopBar(
    title: String,
    mode: NoteMode,
    isGridView: Boolean,
    onMenu: (() -> Unit)?,
    onToggleView: () -> Unit,
    onLock: () -> Unit,
    onEmptyTrash: () -> Unit,
) {
    AstryxTopBar(
        title = title,
        navigationIcon = if (onMenu != null) {
            {
                AstryxIconButton(
                    icon = Icons.Outlined.Menu,
                    contentDescription = stringResource(R.string.nav_open_menu),
                    onClick = onMenu,
                )
            }
        } else {
            null
        },
        actions = {
            if (mode == NoteMode.TRASH) {
                AstryxIconButton(
                    icon = Icons.Outlined.DeleteSweep,
                    contentDescription = stringResource(R.string.notes_empty_trash),
                    onClick = onEmptyTrash,
                )
            }
            AstryxIconButton(
                icon = if (isGridView) Icons.Outlined.ViewAgenda else Icons.Outlined.GridView,
                contentDescription = stringResource(
                    if (isGridView) R.string.notes_view_list else R.string.notes_view_grid,
                ),
                onClick = onToggleView,
            )
            AstryxIconButton(
                icon = Icons.Outlined.Lock,
                contentDescription = stringResource(R.string.nav_lock),
                onClick = onLock,
            )
        },
    )
}

@Composable
fun QuickCaptureBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onTakeNote: () -> Unit,
    onNewChecklist: () -> Unit,
    showCapture: Boolean = true,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val shapes = AstryxTheme.shapes
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography
    val captureInteraction = remember { MutableInteractionSource() }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shapes.card,
        color = colors.backgroundSurface,
        contentColor = colors.textPrimary,
        border = BorderStroke(sizing.border, colors.border),
        shadowElevation = AstryxTheme.elevation.low,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = sizing.controlLg)
                    .padding(start = spacing.space3, end = spacing.space1),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = colors.iconSecondary,
                    modifier = Modifier.size(sizing.iconMd),
                )
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    textStyle = typography.body.copy(color = colors.textPrimary),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    decorationBox = { innerTextField ->
                        Box {
                            if (query.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.notes_search_hint),
                                    style = typography.body,
                                    color = colors.textSecondary,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                if (query.isNotEmpty()) {
                    AstryxIconButton(
                        icon = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.notes_filter_clear),
                        onClick = { onQueryChange("") },
                    )
                }
            }
            if (showCapture) {
                AstryxDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = sizing.controlLg)
                        .clickable(
                            interactionSource = captureInteraction,
                            indication = ripple(color = colors.accent),
                            role = Role.Button,
                            onClick = onTakeNote,
                        )
                        .padding(start = spacing.space4, end = spacing.space1),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.space2),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        tint = colors.iconSecondary,
                        modifier = Modifier.size(sizing.iconMd),
                    )
                    Text(
                        text = stringResource(R.string.notes_take_a_note),
                        style = typography.body,
                        color = colors.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    AstryxIconButton(
                        icon = Icons.Outlined.Checklist,
                        contentDescription = stringResource(R.string.notes_new_checklist),
                        onClick = onNewChecklist,
                    )
                }
            }
        }
    }
}

@Composable
fun NotesFilterBar(
    type: NoteType?,
    tint: NoteTint?,
    labelId: String?,
    labels: List<LabelSummary>,
    showClear: Boolean,
    onToggleType: (NoteType) -> Unit,
    onOpenColor: () -> Unit,
    onSelectLabel: (String) -> Unit,
    onClear: () -> Unit,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = spacing.space4),
        horizontalArrangement = Arrangement.spacedBy(spacing.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AstryxChip(
            label = stringResource(R.string.notes_filter_text),
            selected = type == NoteType.TEXT,
            onClick = { onToggleType(NoteType.TEXT) },
        )
        AstryxChip(
            label = stringResource(R.string.notes_filter_checklist),
            selected = type == NoteType.CHECKLIST,
            onClick = { onToggleType(NoteType.CHECKLIST) },
        )
        AstryxChip(
            label = stringResource(R.string.notes_filter_color),
            selected = tint != null,
            onClick = onOpenColor,
            leadingIcon = {
                if (tint != null) {
                    Box(
                        modifier = Modifier
                            .size(sizing.iconSm)
                            .clip(CircleShape)
                            .background(colors.noteSurface(tint), CircleShape)
                            .border(
                                BorderStroke(sizing.border, colors.borderEmphasized),
                                CircleShape,
                            ),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Palette,
                        contentDescription = null,
                        tint = colors.iconSecondary,
                        modifier = Modifier.size(sizing.iconSm),
                    )
                }
            },
        )
        labels.forEach { summary ->
            AstryxChip(
                label = summary.label.name,
                selected = labelId == summary.label.id,
                onClick = { onSelectLabel(summary.label.id) },
            )
        }
        if (showClear) {
            AstryxChip(
                label = stringResource(R.string.notes_filter_clear),
                selected = false,
                onClick = onClear,
            )
        }
    }
}

@Composable
fun TintPickerSheet(
    selected: NoteTint?,
    allowClear: Boolean,
    onSelect: (NoteTint?) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val shapes = AstryxTheme.shapes
    val sizing = AstryxTheme.sizing

    AstryxSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.editor_color_title),
    ) {
        NoteTint.entries.chunked(5).forEach { rowTints ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                rowTints.forEach { tint ->
                    val isSelected = selected == tint
                    val description = stringResource(tint.labelRes())
                    Box(
                        modifier = Modifier
                            .size(sizing.controlLg)
                            .clip(CircleShape)
                            .background(colors.noteSurface(tint), CircleShape)
                            .border(
                                BorderStroke(
                                    if (isSelected) sizing.focusRing else sizing.border,
                                    if (isSelected) colors.accent else colors.borderEmphasized,
                                ),
                                CircleShape,
                            )
                            .clickable {
                                onSelect(if (isSelected && allowClear) null else tint)
                            }
                            .semantics { contentDescription = description },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = colors.textPrimary,
                                modifier = Modifier.size(sizing.iconMd),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NoteCard(
    note: Note,
    mode: NoteMode,
    onClick: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
    compact: Boolean = false,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography

    AstryxCard(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = sizing.noteMinHeight),
        color = colors.noteSurface(note.tint),
        onClick = if (mode == NoteMode.TRASH) null else onClick,
    ) {
        Column(
            modifier = Modifier.padding(spacing.space3),
            verticalArrangement = Arrangement.spacedBy(spacing.space1_5),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                if (note.title.isNotBlank()) {
                    Text(
                        text = note.title,
                        style = typography.heading5,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (note.isPinned) {
                    Icon(
                        imageVector = Icons.Outlined.PushPin,
                        contentDescription = stringResource(R.string.notes_pinned_badge),
                        tint = colors.iconSecondary,
                        modifier = Modifier
                            .padding(start = spacing.space1)
                            .size(sizing.iconSm),
                    )
                }
            }

            when (note.type) {
                NoteType.TEXT -> {
                    if (note.body.isNotBlank()) {
                        val preview = remember(note.id, note.updatedAt, note.body) {
                            note.preview
                        }
                        Text(
                            text = preview,
                            style = typography.supporting,
                            color = colors.textSecondary,
                            maxLines = if (compact) 3 else 8,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                NoteType.CHECKLIST -> ChecklistPreview(note = note, compact = compact)
            }

            if (note.labels.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.space1),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Label,
                        contentDescription = null,
                        tint = colors.iconSecondary,
                        modifier = Modifier.size(sizing.iconSm),
                    )
                    Text(
                        text = note.labels.take(3).joinToString(" · ") { it.name },
                        style = typography.supporting,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (note.type == NoteType.CHECKLIST && note.checklistCount > 0) {
                Text(
                    text = stringResource(
                        R.string.notes_checklist_progress,
                        note.checkedCount,
                        note.checklistCount,
                    ),
                    style = typography.supporting,
                    color = colors.textSecondary,
                )
            }

            if (mode == NoteMode.TRASH) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.space1, Alignment.End),
                ) {
                    AstryxIconButton(
                        icon = Icons.Outlined.RestoreFromTrash,
                        contentDescription = stringResource(R.string.notes_restore),
                        onClick = onRestore,
                    )
                    AstryxIconButton(
                        icon = Icons.Outlined.DeleteForever,
                        contentDescription = stringResource(R.string.notes_delete_forever),
                        onClick = onDeleteForever,
                        destructive = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChecklistPreview(note: Note, compact: Boolean) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography
    val items = note.checklist.sortedBy { it.sortOrder }
    val visible = items.take(if (compact) 3 else 6)

    Column(verticalArrangement = Arrangement.spacedBy(spacing.space1)) {
        visible.forEach { item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.space1_5),
            ) {
                Icon(
                    imageVector = if (item.isChecked) {
                        Icons.Outlined.CheckCircle
                    } else {
                        Icons.Outlined.RadioButtonUnchecked
                    },
                    contentDescription = null,
                    tint = if (item.isChecked) colors.iconDisabled else colors.iconSecondary,
                    modifier = Modifier.size(sizing.iconSm),
                )
                Text(
                    text = item.text,
                    style = typography.supporting,
                    color = if (item.isChecked) colors.textDisabled else colors.textSecondary,
                    textDecoration = if (item.isChecked) TextDecoration.LineThrough else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (items.size > visible.size) {
            val remaining = items.size - visible.size
            Text(
                text = pluralStringResource(R.plurals.notes_more_items, remaining, remaining),
                style = typography.supporting,
                color = colors.textSecondary,
            )
        }
    }
}

@Composable
fun NotesFab(
    expanded: Boolean,
    onToggle: () -> Unit,
    onNewText: () -> Unit,
    onNewChecklist: () -> Unit,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 45f else 0f,
        label = "notes-fab-rotation",
    )

    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(spacing.space2),
    ) {
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                AstryxButton(
                    label = stringResource(R.string.notes_new_checklist),
                    onClick = onNewChecklist,
                    variant = AstryxButtonVariant.SECONDARY,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Checklist,
                            contentDescription = null,
                            tint = colors.iconPrimary,
                            modifier = Modifier.size(sizing.iconMd),
                        )
                    },
                )
                AstryxButton(
                    label = stringResource(R.string.notes_new_text),
                    onClick = onNewText,
                    variant = AstryxButtonVariant.SECONDARY,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Description,
                            contentDescription = null,
                            tint = colors.iconPrimary,
                            modifier = Modifier.size(sizing.iconMd),
                        )
                    },
                )
            }
        }
        Surface(
            onClick = onToggle,
            modifier = Modifier.size(sizing.fab),
            shape = CircleShape,
            color = colors.accent,
            contentColor = colors.onAccent,
            shadowElevation = AstryxTheme.elevation.med,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = stringResource(R.string.notes_new_note),
                    tint = colors.onAccent,
                    modifier = Modifier
                        .size(sizing.iconLg)
                        .graphicsLayer { rotationZ = rotation },
                )
            }
        }
    }
}

@Composable
fun NotesEmptyState(
    mode: NoteMode,
    isFiltering: Boolean,
    onNewNote: () -> Unit,
    onClearFilters: () -> Unit,
) {
    val title: String
    val message: String
    val icon = when (mode) {
        NoteMode.NOTES -> Icons.AutoMirrored.Outlined.Notes
        NoteMode.ARCHIVE -> Icons.Outlined.Archive
        NoteMode.TRASH -> Icons.Outlined.Delete
    }

    when {
        isFiltering -> {
            title = stringResource(R.string.notes_search_empty_title)
            message = stringResource(R.string.notes_search_empty_message)
        }
        mode == NoteMode.NOTES -> {
            title = stringResource(R.string.notes_empty_title)
            message = stringResource(R.string.notes_empty_message)
        }
        mode == NoteMode.ARCHIVE -> {
            title = stringResource(R.string.notes_archive_empty_title)
            message = stringResource(R.string.notes_archive_empty_message)
        }
        else -> {
            title = stringResource(R.string.notes_trash_empty_title)
            message = stringResource(R.string.notes_trash_empty_message)
        }
    }

    AstryxEmptyState(
        icon = icon,
        title = title,
        message = message,
        action = when {
            isFiltering -> {
                {
                    AstryxButton(
                        label = stringResource(R.string.notes_filter_clear),
                        onClick = onClearFilters,
                        variant = AstryxButtonVariant.PRIMARY,
                        size = AstryxControlSize.SMALL,
                    )
                }
            }
            mode == NoteMode.NOTES -> {
                {
                    AstryxButton(
                        label = stringResource(R.string.notes_new_note),
                        onClick = onNewNote,
                        variant = AstryxButtonVariant.PRIMARY,
                        size = AstryxControlSize.SMALL,
                    )
                }
            }
            else -> null
        },
    )
}
