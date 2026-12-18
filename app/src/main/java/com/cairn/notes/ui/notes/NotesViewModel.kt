package com.cairn.notes.ui.notes

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.notes.core.session.VaultSaveCoordinator
import com.cairn.notes.core.session.VaultSession
import com.cairn.notes.domain.model.LabelSummary
import com.cairn.notes.domain.model.Note
import com.cairn.notes.domain.model.NoteFilter
import com.cairn.notes.domain.model.NoteMode
import com.cairn.notes.domain.model.NoteTint
import com.cairn.notes.domain.model.NoteType
import com.cairn.notes.domain.repository.LabelsRepository
import com.cairn.notes.domain.repository.NotesRepository
import com.cairn.notes.ui.navigation.Destinations
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class NotesViewModel @Inject constructor(
    private val notesRepository: NotesRepository,
    private val labelsRepository: LabelsRepository,
    private val vaultSession: VaultSession,
    private val saveCoordinator: VaultSaveCoordinator,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val mode: NoteMode = runCatching {
        NoteMode.valueOf(savedStateHandle[Destinations.ARG_MODE] ?: NoteMode.NOTES.name)
    }.getOrDefault(NoteMode.NOTES)

    data class UiState(
        val mode: NoteMode,
        val notes: List<Note> = emptyList(),
        val labels: List<LabelSummary> = emptyList(),
        val searchQuery: String = "",
        val filter: NoteFilter,
        val isGridView: Boolean = true,
        val trashCount: Int = 0,
        val loading: Boolean = true,
        val showEmptyTrashDialog: Boolean = false,
        val interruptedSaveNotice: Boolean = false,
    )

    private val _state = MutableStateFlow(
        UiState(mode = mode, filter = NoteFilter(mode = mode)),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            _state
                .map { it.filter }
                .distinctUntilChanged()
                .flatMapLatest { notesRepository.observeNotes(it) }
                .collect { notes ->
                    _state.update { it.copy(notes = notes, loading = false) }
                }
        }
        viewModelScope.launch {
            labelsRepository.observeLabels().collect { labels ->
                _state.update { it.copy(labels = labels) }
            }
        }
        viewModelScope.launch {
            notesRepository.observeTrashCount().collect { count ->
                _state.update { it.copy(trashCount = count) }
            }
        }
        viewModelScope.launch {
            saveCoordinator.interruptedSaveNotice.collect { noticed ->
                _state.update { it.copy(interruptedSaveNotice = noticed) }
            }
        }
    }

    fun onSearchChange(value: String) {
        _state.update { it.copy(searchQuery = value) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(200)
            _state.update { it.copy(filter = it.filter.copy(query = value)) }
        }
    }

    fun toggleType(type: NoteType) {
        _state.update { current ->
            current.copy(
                filter = current.filter.copy(
                    type = if (current.filter.type == type) null else type,
                ),
            )
        }
    }

    fun selectTint(tint: NoteTint?) {
        _state.update { current ->
            current.copy(
                filter = current.filter.copy(
                    tint = if (current.filter.tint == tint) null else tint,
                ),
            )
        }
    }

    fun selectLabel(labelId: String?) {
        _state.update { current ->
            current.copy(
                filter = current.filter.copy(
                    labelId = if (current.filter.labelId == labelId) null else labelId,
                ),
            )
        }
    }

    fun clearFilters() {
        _state.update { current ->
            current.copy(
                filter = current.filter.copy(
                    query = current.searchQuery,
                    tint = null,
                    labelId = null,
                    type = null,
                ),
            )
        }
    }

    fun clearAllFilters() {
        searchJob?.cancel()
        _state.update { current ->
            current.copy(
                searchQuery = "",
                filter = current.filter.copy(
                    query = "",
                    tint = null,
                    labelId = null,
                    type = null,
                ),
            )
        }
    }

    fun toggleViewMode() {
        _state.update { it.copy(isGridView = !it.isGridView) }
    }

    fun requestEmptyTrash() {
        _state.update { it.copy(showEmptyTrashDialog = true) }
    }

    fun dismissEmptyTrash() {
        _state.update { it.copy(showEmptyTrashDialog = false) }
    }

    fun emptyTrash() {
        _state.update { it.copy(showEmptyTrashDialog = false) }
        viewModelScope.launch { notesRepository.emptyTrash() }
    }

    fun restore(noteId: String) {
        viewModelScope.launch { notesRepository.restore(noteId) }
    }

    fun deleteForever(noteId: String) {
        viewModelScope.launch { notesRepository.deletePermanently(noteId) }
    }

    fun lockVault() {
        vaultSession.lock()
    }

    fun dismissInterruptedSaveNotice() {
        saveCoordinator.acknowledgeInterruptedSave()
    }
}
