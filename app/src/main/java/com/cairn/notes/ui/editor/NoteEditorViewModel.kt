package com.cairn.notes.ui.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.notes.core.crypto.VaultLockedException
import com.cairn.notes.domain.model.ChecklistItem
import com.cairn.notes.domain.model.Label
import com.cairn.notes.domain.model.NoteDraft
import com.cairn.notes.domain.model.NoteTint
import com.cairn.notes.domain.model.NoteType
import com.cairn.notes.domain.policy.NoteOrdering
import com.cairn.notes.domain.repository.LabelsRepository
import com.cairn.notes.domain.repository.NotesRepository
import com.cairn.notes.ui.navigation.Destinations
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class NoteEditorViewModel @Inject constructor(
    private val notesRepository: NotesRepository,
    private val labelsRepository: LabelsRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    enum class LabelError {
        INVALID,
        DUPLICATE,
    }

    private val noteIdArg: String =
        savedStateHandle[Destinations.ARG_NOTE_ID] ?: Destinations.NEW_NOTE_ID
    private val initialType: NoteType = runCatching {
        NoteType.valueOf(savedStateHandle[Destinations.ARG_TYPE] ?: NoteType.TEXT.name)
    }.getOrDefault(NoteType.TEXT)
    private val isNew: Boolean = noteIdArg == Destinations.NEW_NOTE_ID
    private val noteId: String = if (isNew) {
        savedStateHandle.get<String>("generatedNoteId") ?: UUID.randomUUID().toString().also {
            savedStateHandle["generatedNoteId"] = it
        }
    } else {
        noteIdArg
    }

    data class UiState(
        val noteId: String,
        val loading: Boolean,
        val missing: Boolean = false,
        val title: String = "",
        val body: String = "",
        val type: NoteType = NoteType.TEXT,
        val tint: NoteTint = NoteTint.DEFAULT,
        val pinned: Boolean = false,
        val archived: Boolean = false,
        val isTrashed: Boolean = false,
        val checklist: List<ChecklistItem> = emptyList(),
        val selectedLabelIds: Set<String> = emptySet(),
        val allLabels: List<Label> = emptyList(),
        val labelError: LabelError? = null,
        val saving: Boolean = false,
        val saveFailed: Boolean = false,
        val persisted: Boolean = false,
        val createdAt: Long = System.currentTimeMillis(),
    ) {
        val hasContent: Boolean
            get() = title.isNotBlank() ||
                body.isNotBlank() ||
                checklist.any { it.text.isNotBlank() }
    }

    private val _state = MutableStateFlow(
        UiState(
            noteId = noteId,
            loading = !isNew,
            type = initialType,
            checklist = if (initialType == NoteType.CHECKLIST) {
                listOf(ChecklistItem())
            } else {
                emptyList()
            },
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val saveMutex = Mutex()
    private var debounceJob: Job? = null
    private var editRevision = 0L
    private var savedRevision = 0L

    init {
        viewModelScope.launch {
            labelsRepository.observeLabels().collect { summaries ->
                _state.update { current ->
                    current.copy(allLabels = summaries.map { it.label })
                }
            }
        }
        if (!isNew) {
            viewModelScope.launch { load() }
        }
    }

    private suspend fun load() {
        val note = runCatching { notesRepository.getNote(noteIdArg) }.getOrNull()
        if (note == null) {
            _state.update { it.copy(loading = false, missing = true) }
            return
        }
        _state.update {
            it.copy(
                loading = false,
                title = note.title,
                body = note.body,
                type = note.type,
                tint = note.tint,
                pinned = note.isPinned,
                archived = note.isArchived,
                isTrashed = note.isTrashed,
                checklist = if (note.type == NoteType.CHECKLIST) {
                    note.checklist.ifEmpty { listOf(ChecklistItem()) }
                } else {
                    emptyList()
                },
                selectedLabelIds = note.labels.map { label -> label.id }.toSet(),
                persisted = true,
                createdAt = note.createdAt,
            )
        }
    }

    fun onTitleChange(value: String) {
        _state.update { it.copy(title = value) }
        markEdited()
    }

    fun onBodyChange(value: String) {
        _state.update { it.copy(body = value) }
        markEdited()
    }

    fun togglePin() {
        _state.update { it.copy(pinned = !it.pinned) }
        markEdited()
    }

    fun setTint(tint: NoteTint) {
        _state.update { it.copy(tint = tint) }
        markEdited()
    }

    fun toggleLabel(labelId: String) {
        _state.update { current ->
            val selected = current.selectedLabelIds
            current.copy(
                selectedLabelIds = if (labelId in selected) {
                    selected - labelId
                } else {
                    selected + labelId
                },
                labelError = null,
            )
        }
        markEdited()
    }

    fun addLabel(name: String) {
        val clean = name.trim()
        if (clean.isBlank()) {
            _state.update { it.copy(labelError = LabelError.INVALID) }
            return
        }
        viewModelScope.launch {
            val created = labelsRepository.create(clean)
            val label = created ?: labelsRepository.all()
                .firstOrNull { it.name.equals(clean, ignoreCase = true) }
            if (label == null) {
                _state.update { it.copy(labelError = LabelError.DUPLICATE) }
            } else {
                _state.update {
                    it.copy(
                        selectedLabelIds = it.selectedLabelIds + label.id,
                        labelError = null,
                    )
                }
                markEdited()
            }
        }
    }

    fun clearLabelError() {
        _state.update { it.copy(labelError = null) }
    }

    fun updateChecklistText(itemId: String, text: String) {
        _state.update { current ->
            current.copy(
                checklist = current.checklist.map {
                    if (it.id == itemId) it.copy(text = text) else it
                },
            )
        }
        markEdited()
    }

    fun toggleChecklistItem(itemId: String) {
        _state.update { current ->
            val toggled = current.checklist.map {
                if (it.id == itemId) it.copy(isChecked = !it.isChecked) else it
            }
            current.copy(checklist = NoteOrdering.completedLast(toggled))
        }
        markEdited()
    }

    fun addChecklistItem() {
        _state.update { current ->
            current.copy(
                checklist = current.checklist + ChecklistItem(sortOrder = current.checklist.size),
            )
        }
        markEdited()
    }

    fun removeChecklistItem(itemId: String) {
        _state.update { current ->
            val remaining = current.checklist.filterNot { it.id == itemId }
                .mapIndexed { index, item -> item.copy(sortOrder = index) }
            current.copy(
                checklist = remaining.ifEmpty { listOf(ChecklistItem()) },
            )
        }
        markEdited()
    }

    fun moveChecklistItem(itemId: String, direction: Int) {
        _state.update { current ->
            val index = current.checklist.indexOfFirst { it.id == itemId }
            val target = index + direction
            if (index < 0 || target !in current.checklist.indices) {
                current
            } else {
                current.copy(
                    checklist = NoteOrdering.reorder(current.checklist, index, target),
                )
            }
        }
        markEdited()
    }

    fun saveThenExit(onDone: () -> Unit) {
        viewModelScope.launch {
            cancelPendingSave()
            if (saveNow()) onDone()
        }
    }

    fun archiveAndExit(onDone: () -> Unit) {
        viewModelScope.launch {
            cancelPendingSave()
            if (!saveNow()) return@launch
            val target = !_state.value.archived
            if (_state.value.persisted || _state.value.hasContent) {
                notesRepository.setArchived(noteId, target)
            }
            onDone()
        }
    }

    fun trashAndExit(onDone: () -> Unit) {
        viewModelScope.launch {
            cancelPendingSave()
            if (!saveNow()) return@launch
            if (_state.value.persisted || _state.value.hasContent) {
                notesRepository.trash(noteId)
            }
            onDone()
        }
    }

    /**
     * Persists pending edits immediately, bypassing the debounce window.
     * Called when the app leaves the foreground so a vault lock cannot race
     * the 450 ms debounce and drop the last keystrokes.
     */
    fun flushSave() {
        cancelPendingSave()
        if (!hasUnsavedChanges()) return
        viewModelScope.launch { saveNow() }
    }

    private fun markEdited() {
        editRevision++
        scheduleSave()
    }

    private fun scheduleSave() {
        debounceJob?.cancel()
        debounceJob = viewModelScope.launch {
            delay(SAVE_DEBOUNCE_MS)
            saveNow()
        }
    }

    private fun cancelPendingSave() {
        debounceJob?.cancel()
        debounceJob = null
    }

    private fun hasUnsavedChanges(): Boolean {
        val current = _state.value
        if (current.loading || current.missing || current.isTrashed) return false
        if (!current.persisted) return current.hasContent
        return editRevision > savedRevision
    }

    override fun onCleared() {
        cancelPendingSave()
        if (!hasUnsavedChanges()) return
        // viewModelScope is cancelled before onCleared runs, so use a short
        // non-cancellable scope. If the vault locked first the DB is closed
        // and saveNow fails closed on VaultLockedException.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            saveNow()
        }
    }

    private suspend fun saveNow(): Boolean = saveMutex.withLock {
        val current = _state.value
        if (current.loading || current.missing || current.isTrashed) return@withLock true
        if (!current.hasContent && !current.persisted) return@withLock true

        val revision = editRevision
        _state.update { it.copy(saving = true, saveFailed = false) }
        val checklist = current.checklist
            .filter { it.text.isNotBlank() }
            .mapIndexed { index, item -> item.copy(sortOrder = index) }
        val draft = NoteDraft(
            id = noteId,
            title = current.title,
            body = current.body,
            type = current.type,
            tint = current.tint,
            isPinned = current.pinned,
            isArchived = current.archived,
            checklist = checklist,
            labelIds = current.selectedLabelIds,
            createdAt = current.createdAt,
            existing = current.persisted,
        )
        try {
            notesRepository.saveNote(draft)
            savedRevision = maxOf(savedRevision, revision)
            _state.update { it.copy(saving = false, persisted = true) }
            true
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: VaultLockedException) {
            // The vault locked while the debounce was pending; fail closed
            // without overwriting the UI with a spurious save error.
            _state.update { it.copy(saving = false) }
            false
        } catch (error: Throwable) {
            _state.update { it.copy(saving = false, saveFailed = true) }
            false
        }
    }

    private companion object {
        const val SAVE_DEBOUNCE_MS = 450L
    }
}
