package com.cairn.notes.ui.labels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.notes.domain.model.LabelSummary
import com.cairn.notes.domain.repository.LabelsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LabelsViewModel @Inject constructor(
    private val labelsRepository: LabelsRepository,
) : ViewModel() {

    data class UiState(
        val labels: List<LabelSummary> = emptyList(),
        val loading: Boolean = true,
        val newName: String = "",
        val createError: Boolean = false,
        val editing: LabelSummary? = null,
        val renameName: String = "",
        val renameError: Boolean = false,
        val deleting: LabelSummary? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            labelsRepository.observeLabels().collect { labels ->
                _state.update { it.copy(labels = labels, loading = false) }
            }
        }
    }

    fun onNewNameChange(value: String) {
        _state.update { it.copy(newName = value, createError = false) }
    }

    fun create() {
        val name = _state.value.newName
        if (name.isBlank()) {
            _state.update { it.copy(createError = true) }
            return
        }
        viewModelScope.launch {
            val created = labelsRepository.create(name)
            _state.update {
                if (created == null) {
                    it.copy(createError = true)
                } else {
                    it.copy(newName = "", createError = false)
                }
            }
        }
    }

    fun startRename(summary: LabelSummary) {
        _state.update {
            it.copy(editing = summary, renameName = summary.label.name, renameError = false)
        }
    }

    fun onRenameChange(value: String) {
        _state.update { it.copy(renameName = value, renameError = false) }
    }

    fun cancelRename() {
        _state.update { it.copy(editing = null, renameName = "", renameError = false) }
    }

    fun confirmRename() {
        val editing = _state.value.editing ?: return
        val name = _state.value.renameName
        if (name.isBlank()) {
            _state.update { it.copy(renameError = true) }
            return
        }
        viewModelScope.launch {
            val renamed = labelsRepository.rename(editing.label.id, name)
            _state.update {
                if (renamed) {
                    it.copy(editing = null, renameName = "", renameError = false)
                } else {
                    it.copy(renameError = true)
                }
            }
        }
    }

    fun requestDelete(summary: LabelSummary) {
        _state.update { it.copy(deleting = summary) }
    }

    fun cancelDelete() {
        _state.update { it.copy(deleting = null) }
    }

    fun confirmDelete() {
        val deleting = _state.value.deleting ?: return
        viewModelScope.launch {
            labelsRepository.delete(deleting.label.id)
            _state.update { it.copy(deleting = null) }
        }
    }
}
