package com.cairn.notes.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.notes.R
import com.cairn.notes.domain.model.Note
import com.cairn.notes.domain.model.NoteMode
import com.cairn.notes.domain.model.NoteType
import com.cairn.notes.ui.components.CairnConfirmDialog
import com.cairn.notes.ui.components.CairnNoticeDialog
import com.cairn.notes.ui.design.astryx.component.AstryxSectionHeader
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme
import kotlinx.coroutines.launch

@Composable
fun NotesScreen(
    mode: NoteMode,
    onOpenNote: (String) -> Unit,
    onNewNote: (NoteType) -> Unit,
    onOpenLabels: () -> Unit,
    onOpenSettings: () -> Unit,
    onNavigateMode: (NoteMode) -> Unit,
    viewModel: NotesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    var showColorSheet by remember { mutableStateOf(false) }
    var fabExpanded by remember { mutableStateOf(false) }
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }

    val navigateMode: (NoteMode) -> Unit = { newMode ->
        scope.launch { drawerState.close() }
        if (newMode != state.mode) onNavigateMode(newMode)
    }
    val selectLabel: (String?) -> Unit = { labelId ->
        viewModel.selectLabel(labelId)
        scope.launch { drawerState.close() }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.backgroundBody),
    ) {
        val expanded = maxWidth >= sizing.expandedBreakpoint
        if (expanded) {
            Row(modifier = Modifier.fillMaxSize()) {
                NotesRail(
                    mode = state.mode,
                    onNavigateMode = navigateMode,
                    onLabels = onOpenLabels,
                    onSettings = onOpenSettings,
                    onLock = viewModel::lockVault,
                )
                NotesContent(
                    state = state,
                    onMenu = null,
                    onOpenNote = onOpenNote,
                    onNewNote = onNewNote,
                    onSearchChange = viewModel::onSearchChange,
                    onToggleView = viewModel::toggleViewMode,
                    onToggleType = viewModel::toggleType,
                    onSelectLabel = selectLabel,
                    onClearFilters = viewModel::clearFilters,
                    onClearAllFilters = viewModel::clearAllFilters,
                    onOpenColor = { showColorSheet = true },
                    onLock = viewModel::lockVault,
                    onEmptyTrash = viewModel::requestEmptyTrash,
                    onRestore = viewModel::restore,
                    onDeleteForever = { pendingDeleteId = it },
                    fabExpanded = fabExpanded,
                    onToggleFab = { fabExpanded = !fabExpanded },
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                scrimColor = colors.overlay,
                drawerContent = {
                    ModalDrawerSheet(
                        modifier = Modifier.width(sizing.drawerWidth),
                        drawerShape = AstryxTheme.shapes.page,
                        drawerContainerColor = colors.backgroundSurface,
                        drawerContentColor = colors.textPrimary,
                        drawerTonalElevation = AstryxTheme.elevation.none,
                    ) {
                        DrawerContent(
                            mode = state.mode,
                            selectedLabelId = state.filter.labelId,
                            labels = state.labels,
                            trashCount = state.trashCount,
                            onNavigateMode = navigateMode,
                            onSelectLabel = selectLabel,
                            onManageLabels = {
                                scope.launch { drawerState.close() }
                                onOpenLabels()
                            },
                            onSettings = {
                                scope.launch { drawerState.close() }
                                onOpenSettings()
                            },
                            onLock = viewModel::lockVault,
                        )
                    }
                },
            ) {
                NotesContent(
                    state = state,
                    onMenu = { scope.launch { drawerState.open() } },
                    onOpenNote = onOpenNote,
                    onNewNote = onNewNote,
                    onSearchChange = viewModel::onSearchChange,
                    onToggleView = viewModel::toggleViewMode,
                    onToggleType = viewModel::toggleType,
                    onSelectLabel = selectLabel,
                    onClearFilters = viewModel::clearFilters,
                    onClearAllFilters = viewModel::clearAllFilters,
                    onOpenColor = { showColorSheet = true },
                    onLock = viewModel::lockVault,
                    onEmptyTrash = viewModel::requestEmptyTrash,
                    onRestore = viewModel::restore,
                    onDeleteForever = { pendingDeleteId = it },
                    fabExpanded = fabExpanded,
                    onToggleFab = { fabExpanded = !fabExpanded },
                )
            }
        }
    }

    if (showColorSheet) {
        TintPickerSheet(
            selected = state.filter.tint,
            allowClear = true,
            onSelect = { tint ->
                viewModel.selectTint(tint)
                showColorSheet = false
            },
            onDismiss = { showColorSheet = false },
        )
    }

    if (state.showEmptyTrashDialog) {
        CairnConfirmDialog(
            title = stringResource(R.string.notes_empty_trash_title),
            message = stringResource(R.string.notes_empty_trash_message),
            confirmLabel = stringResource(R.string.notes_empty_trash),
            onConfirm = viewModel::emptyTrash,
            onDismiss = viewModel::dismissEmptyTrash,
            destructive = true,
        )
    }

    pendingDeleteId?.let { noteId ->
        CairnConfirmDialog(
            title = stringResource(R.string.notes_delete_forever_title),
            message = stringResource(R.string.notes_delete_forever_message),
            confirmLabel = stringResource(R.string.notes_delete_forever),
            onConfirm = {
                viewModel.deleteForever(noteId)
                pendingDeleteId = null
            },
            onDismiss = { pendingDeleteId = null },
            destructive = true,
        )
    }

    if (state.interruptedSaveNotice) {
        CairnNoticeDialog(
            title = stringResource(R.string.notes_interrupted_save_title),
            message = stringResource(R.string.notes_interrupted_save_message),
            confirmLabel = stringResource(R.string.common_ok),
            onDismiss = viewModel::dismissInterruptedSaveNotice,
        )
    }
}

@Composable
private fun NotesContent(
    state: NotesViewModel.UiState,
    onMenu: (() -> Unit)?,
    onOpenNote: (String) -> Unit,
    onNewNote: (NoteType) -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleView: () -> Unit,
    onToggleType: (NoteType) -> Unit,
    onSelectLabel: (String?) -> Unit,
    onClearFilters: () -> Unit,
    onClearAllFilters: () -> Unit,
    onOpenColor: () -> Unit,
    onLock: () -> Unit,
    onEmptyTrash: () -> Unit,
    onRestore: (String) -> Unit,
    onDeleteForever: (String) -> Unit,
    fabExpanded: Boolean,
    onToggleFab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography
    val title = when (state.mode) {
        NoteMode.NOTES -> stringResource(R.string.app_name)
        NoteMode.ARCHIVE -> stringResource(R.string.nav_archive)
        NoteMode.TRASH -> stringResource(R.string.nav_trash)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val columns = when {
            maxWidth >= sizing.gridFourBreakpoint -> 4
            maxWidth >= sizing.gridThreeBreakpoint -> 3
            else -> 2
        }

        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                NotesTopBar(
                    title = title,
                    mode = state.mode,
                    isGridView = state.isGridView,
                    onMenu = onMenu,
                    onToggleView = onToggleView,
                    onLock = onLock,
                    onEmptyTrash = onEmptyTrash,
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = spacing.gutter,
                            end = spacing.gutter,
                            top = spacing.space1,
                            bottom = spacing.space2,
                        ),
                    verticalArrangement = Arrangement.spacedBy(spacing.space2),
                ) {
                    QuickCaptureBar(
                        query = state.searchQuery,
                        onQueryChange = onSearchChange,
                        onTakeNote = { onNewNote(NoteType.TEXT) },
                        onNewChecklist = { onNewNote(NoteType.CHECKLIST) },
                        showCapture = state.mode == NoteMode.NOTES,
                    )
                    NotesFilterBar(
                        type = state.filter.type,
                        tint = state.filter.tint,
                        labelId = state.filter.labelId,
                        labels = state.labels,
                        showClear = state.filter.tint != null ||
                            state.filter.type != null ||
                            state.filter.labelId != null,
                        onToggleType = onToggleType,
                        onOpenColor = onOpenColor,
                        onSelectLabel = { onSelectLabel(it) },
                        onClear = onClearFilters,
                    )
                }

                Box(modifier = Modifier.weight(1f)) {
                    when {
                        state.loading -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(color = colors.accent)
                            }
                        }
                        state.notes.isEmpty() -> {
                            NotesEmptyState(
                                mode = state.mode,
                                isFiltering = state.filter.isActive,
                                onNewNote = { onNewNote(NoteType.TEXT) },
                                onClearFilters = onClearAllFilters,
                            )
                        }
                        state.isGridView -> {
                            NotesGrid(
                                notes = state.notes,
                                mode = state.mode,
                                columns = columns,
                                onOpenNote = onOpenNote,
                                onRestore = onRestore,
                                onDeleteForever = onDeleteForever,
                            )
                        }
                        else -> {
                            NotesList(
                                notes = state.notes,
                                mode = state.mode,
                                onOpenNote = onOpenNote,
                                onRestore = onRestore,
                                onDeleteForever = onDeleteForever,
                            )
                        }
                    }
                }
            }

            if (state.mode == NoteMode.NOTES) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = spacing.gutter, bottom = spacing.space6),
                ) {
                    NotesFab(
                        expanded = fabExpanded,
                        onToggle = onToggleFab,
                        onNewText = {
                            onToggleFab()
                            onNewNote(NoteType.TEXT)
                        },
                        onNewChecklist = {
                            onToggleFab()
                            onNewNote(NoteType.CHECKLIST)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun NotesGrid(
    notes: List<Note>,
    mode: NoteMode,
    columns: Int,
    onOpenNote: (String) -> Unit,
    onRestore: (String) -> Unit,
    onDeleteForever: (String) -> Unit,
) {
    val spacing = AstryxTheme.spacing
    val pinned = notes.filter { it.isPinned }
    val others = notes.filterNot { it.isPinned }

    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(columns),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = spacing.gutter,
            end = spacing.gutter,
            top = spacing.space1,
            bottom = spacing.space12,
        ),
        horizontalArrangement = Arrangement.spacedBy(spacing.space2),
        verticalItemSpacing = spacing.space2,
    ) {
        if (pinned.isNotEmpty()) {
            item(span = StaggeredGridItemSpan.FullLine) {
                AstryxSectionHeader(title = stringResource(R.string.notes_section_pinned))
            }
            items(items = pinned, key = { it.id }) { note ->
                NoteCard(
                    note = note,
                    mode = mode,
                    onClick = { onOpenNote(note.id) },
                    onRestore = { onRestore(note.id) },
                    onDeleteForever = { onDeleteForever(note.id) },
                )
            }
        }
        if (others.isNotEmpty()) {
            if (pinned.isNotEmpty()) {
                item(span = StaggeredGridItemSpan.FullLine) {
                    AstryxSectionHeader(title = stringResource(R.string.notes_section_others))
                }
            }
            items(items = others, key = { it.id }) { note ->
                NoteCard(
                    note = note,
                    mode = mode,
                    onClick = { onOpenNote(note.id) },
                    onRestore = { onRestore(note.id) },
                    onDeleteForever = { onDeleteForever(note.id) },
                )
            }
        }
    }
}

@Composable
private fun NotesList(
    notes: List<Note>,
    mode: NoteMode,
    onOpenNote: (String) -> Unit,
    onRestore: (String) -> Unit,
    onDeleteForever: (String) -> Unit,
) {
    val spacing = AstryxTheme.spacing
    val pinned = notes.filter { it.isPinned }
    val others = notes.filterNot { it.isPinned }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = spacing.gutter,
            end = spacing.gutter,
            top = spacing.space1,
            bottom = spacing.space12,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.space2),
    ) {
        if (pinned.isNotEmpty()) {
            item { AstryxSectionHeader(title = stringResource(R.string.notes_section_pinned)) }
            items(items = pinned, key = { it.id }) { note ->
                NoteCard(
                    note = note,
                    mode = mode,
                    onClick = { onOpenNote(note.id) },
                    onRestore = { onRestore(note.id) },
                    onDeleteForever = { onDeleteForever(note.id) },
                    compact = true,
                )
            }
        }
        if (others.isNotEmpty()) {
            if (pinned.isNotEmpty()) {
                item { AstryxSectionHeader(title = stringResource(R.string.notes_section_others)) }
            }
            items(items = others, key = { it.id }) { note ->
                NoteCard(
                    note = note,
                    mode = mode,
                    onClick = { onOpenNote(note.id) },
                    onRestore = { onRestore(note.id) },
                    onDeleteForever = { onDeleteForever(note.id) },
                    compact = true,
                )
            }
        }
    }
}
