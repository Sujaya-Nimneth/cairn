package com.cairn.notes.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.cairn.notes.R
import com.cairn.notes.domain.model.LabelSummary
import com.cairn.notes.domain.model.NoteMode
import com.cairn.notes.ui.design.astryx.component.AstryxBadge
import com.cairn.notes.ui.design.astryx.component.AstryxDivider
import com.cairn.notes.ui.design.astryx.component.AstryxIconButton
import com.cairn.notes.ui.design.astryx.component.AstryxStatusDot
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme
import com.cairn.notes.ui.design.astryx.token.AstryxStatus

@Composable
fun DrawerContent(
    mode: NoteMode,
    selectedLabelId: String?,
    labels: List<LabelSummary>,
    trashCount: Int,
    onNavigateMode: (NoteMode) -> Unit,
    onSelectLabel: (String?) -> Unit,
    onManageLabels: () -> Unit,
    onSettings: () -> Unit,
    onLock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing

    LazyColumn(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = spacing.space4),
    ) {
        item {
            Column(
                modifier = Modifier.padding(
                    start = spacing.space4,
                    end = spacing.space4,
                    bottom = spacing.space4,
                ),
                verticalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.space2),
                ) {
                    Box(
                        modifier = Modifier
                            .size(sizing.controlMd)
                            .clip(CircleShape)
                            .background(colors.accentMuted, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(sizing.iconMd),
                        )
                    }
                    Text(
                        text = stringResource(R.string.app_name),
                        style = AstryxTheme.typography.heading3,
                        color = colors.textPrimary,
                    )
                }
                AstryxStatusDot(
                    status = AstryxStatus.SUCCESS,
                    label = stringResource(R.string.vault_status),
                )
            }
        }

        item {
            DrawerRow(
                icon = Icons.AutoMirrored.Outlined.Notes,
                label = stringResource(R.string.nav_all_notes),
                selected = mode == NoteMode.NOTES,
                onClick = { onNavigateMode(NoteMode.NOTES) },
            )
        }
        item {
            DrawerRow(
                icon = Icons.Outlined.Archive,
                label = stringResource(R.string.nav_archive),
                selected = mode == NoteMode.ARCHIVE,
                onClick = { onNavigateMode(NoteMode.ARCHIVE) },
            )
        }
        item {
            DrawerRow(
                icon = Icons.Outlined.Delete,
                label = stringResource(R.string.nav_trash),
                selected = mode == NoteMode.TRASH,
                badgeCount = trashCount,
                onClick = { onNavigateMode(NoteMode.TRASH) },
            )
        }

        item {
            AstryxDivider(
                modifier = Modifier.padding(
                    horizontal = spacing.space4,
                    vertical = spacing.space2,
                ),
            )
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = spacing.space4, end = spacing.space2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.nav_labels),
                    style = AstryxTheme.typography.heading6,
                    color = colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                AstryxIconButton(
                    icon = Icons.Outlined.Edit,
                    contentDescription = stringResource(R.string.nav_manage_labels),
                    onClick = onManageLabels,
                )
            }
        }

        if (labels.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.labels_empty_title),
                    style = AstryxTheme.typography.supporting,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(
                        horizontal = spacing.space4,
                        vertical = spacing.space2,
                    ),
                )
            }
        } else {
            items(items = labels, key = { it.label.id }) { summary ->
                DrawerRow(
                    icon = Icons.AutoMirrored.Outlined.Label,
                    label = summary.label.name,
                    selected = selectedLabelId == summary.label.id,
                    badgeCount = summary.noteCount,
                    onClick = {
                        onSelectLabel(
                            if (selectedLabelId == summary.label.id) null else summary.label.id,
                        )
                    },
                )
            }
        }

        item {
            AstryxDivider(
                modifier = Modifier.padding(
                    horizontal = spacing.space4,
                    vertical = spacing.space2,
                ),
            )
        }
        item {
            DrawerRow(
                icon = Icons.Outlined.Settings,
                label = stringResource(R.string.nav_settings),
                selected = false,
                onClick = onSettings,
            )
        }
        item {
            DrawerRow(
                icon = Icons.Outlined.Lock,
                label = stringResource(R.string.nav_lock),
                selected = false,
                onClick = onLock,
            )
        }
    }
}

@Composable
private fun DrawerRow(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    badgeCount: Int = 0,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val shapes = AstryxTheme.shapes
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography
    val interaction = remember { MutableInteractionSource() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.space2, vertical = spacing.space0_5)
            .clip(shapes.control)
            .background(if (selected) colors.accentMuted else colors.backgroundSurface)
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = colors.accent),
                role = androidx.compose.ui.semantics.Role.Button,
                onClick = onClick,
            )
            .heightIn(min = sizing.touchTarget)
            .padding(horizontal = spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.space3),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) colors.iconAccent else colors.iconSecondary,
            modifier = Modifier.size(sizing.iconMd),
        )
        Text(
            text = label,
            style = typography.label,
            color = if (selected) colors.textAccent else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (badgeCount > 0) {
            AstryxBadge(label = badgeCount.toString())
        }
    }
}

@Composable
fun NotesRail(
    mode: NoteMode,
    onNavigateMode: (NoteMode) -> Unit,
    onLabels: () -> Unit,
    onSettings: () -> Unit,
    onLock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing

    Surface(
        modifier = modifier
            .width(sizing.railWidth)
            .fillMaxHeight(),
        color = colors.backgroundSurface,
        contentColor = colors.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = spacing.space4, horizontal = spacing.space1),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.space1),
        ) {
            Box(
                modifier = Modifier
                    .size(sizing.controlMd)
                    .clip(CircleShape)
                    .background(colors.accentMuted, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(sizing.iconMd),
                )
            }
            Spacer(Modifier.size(spacing.space2))
            RailItem(
                icon = Icons.AutoMirrored.Outlined.Notes,
                label = stringResource(R.string.nav_all_notes),
                selected = mode == NoteMode.NOTES,
                onClick = { onNavigateMode(NoteMode.NOTES) },
            )
            RailItem(
                icon = Icons.Outlined.Archive,
                label = stringResource(R.string.nav_archive),
                selected = mode == NoteMode.ARCHIVE,
                onClick = { onNavigateMode(NoteMode.ARCHIVE) },
            )
            RailItem(
                icon = Icons.Outlined.Delete,
                label = stringResource(R.string.nav_trash),
                selected = mode == NoteMode.TRASH,
                onClick = { onNavigateMode(NoteMode.TRASH) },
            )
            RailItem(
                icon = Icons.AutoMirrored.Outlined.Label,
                label = stringResource(R.string.nav_labels),
                selected = false,
                onClick = onLabels,
            )
            RailItem(
                icon = Icons.Outlined.Settings,
                label = stringResource(R.string.nav_settings),
                selected = false,
                onClick = onSettings,
            )
            Spacer(Modifier.weight(1f))
            RailItem(
                icon = Icons.Outlined.Lock,
                label = stringResource(R.string.nav_lock),
                selected = false,
                onClick = onLock,
            )
        }
    }
}

@Composable
private fun RailItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val shapes = AstryxTheme.shapes
    val typography = AstryxTheme.typography
    val interaction = remember { MutableInteractionSource() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shapes.control)
            .background(if (selected) colors.accentMuted else colors.backgroundSurface)
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = colors.accent),
                role = androidx.compose.ui.semantics.Role.Button,
                onClick = onClick,
            )
            .padding(vertical = spacing.space2, horizontal = spacing.space1),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.space1),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) colors.iconAccent else colors.iconSecondary,
            modifier = Modifier.size(AstryxTheme.sizing.iconMd),
        )
        Text(
            text = label,
            style = typography.supporting,
            color = if (selected) colors.textAccent else colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
