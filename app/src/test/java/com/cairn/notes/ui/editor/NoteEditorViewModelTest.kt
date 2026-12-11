package com.cairn.notes.ui.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.cairn.notes.domain.model.Label
import com.cairn.notes.domain.model.LabelSummary
import com.cairn.notes.domain.model.Note
import com.cairn.notes.domain.model.NoteDraft
import com.cairn.notes.domain.model.NoteFilter
import com.cairn.notes.domain.model.NoteTint
import com.cairn.notes.domain.repository.LabelsRepository
import com.cairn.notes.domain.repository.NotesRepository
import com.cairn.notes.ui.navigation.Destinations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class NoteEditorViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var store: ViewModelStore

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        store = ViewModelStore()
    }

    @After
    fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun `flushSave persists pending edits without waiting for the debounce`() =
        runTest(dispatcher.scheduler) {
            val notes = FakeNotesRepository()
            val viewModel = createViewModel(notes)

            viewModel.onTitleChange("Unsaved title")
            viewModel.flushSave()
            advanceUntilIdle()

            assertEquals(1, notes.saved.size)
            assertEquals("Unsaved title", notes.saved.single().title)
        }

    @Test
    fun `edits still save after the debounce window`() = runTest(dispatcher.scheduler) {
        val notes = FakeNotesRepository()
        val viewModel = createViewModel(notes)

        viewModel.onTitleChange("Debounced title")
        advanceTimeBy(449)
        runCurrent()
        assertTrue(notes.saved.isEmpty())

        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, notes.saved.size)
        assertEquals("Debounced title", notes.saved.single().title)
    }

    @Test
    fun `onCleared flushes unsaved edits on a non-cancelled scope`() =
        runTest(dispatcher.scheduler) {
            val notes = FakeNotesRepository()
            val viewModel = createViewModel(notes)

            viewModel.onTitleChange("Saved on clear")
            // The debounce has not fired; clearing cancels viewModelScope and
            // must fall back to the dedicated IO scope.
            store.clear()

            assertTrue(notes.saveLatch.await(5, TimeUnit.SECONDS))
            assertEquals("Saved on clear", notes.saved.single().title)
        }

    @Test
    fun `flushSave is a no-op when nothing changed`() = runTest(dispatcher.scheduler) {
        val notes = FakeNotesRepository()
        val viewModel = createViewModel(notes)

        viewModel.flushSave()
        advanceUntilIdle()

        assertTrue(notes.saved.isEmpty())
    }

    private fun createViewModel(notes: NotesRepository): NoteEditorViewModel {
        val viewModel = NoteEditorViewModel(
            notesRepository = notes,
            labelsRepository = FakeLabelsRepository(),
            savedStateHandle = SavedStateHandle(
                mapOf(Destinations.ARG_NOTE_ID to Destinations.NEW_NOTE_ID),
            ),
        )
        store.put("editor", viewModel)
        return viewModel
    }

    private class FakeNotesRepository : NotesRepository {
        val saved = mutableListOf<NoteDraft>()
        val saveLatch = CountDownLatch(1)

        override suspend fun saveNote(draft: NoteDraft): String {
            synchronized(saved) { saved += draft }
            saveLatch.countDown()
            return draft.id
        }

        override fun observeNotes(filter: NoteFilter): Flow<List<Note>> =
            MutableStateFlow(emptyList())

        override fun observeNote(id: String): Flow<Note?> = MutableStateFlow(null)

        override fun observeTrashCount(): Flow<Int> = MutableStateFlow(0)

        override suspend fun getNote(id: String): Note? = null

        override suspend fun setPinned(id: String, pinned: Boolean) = Unit

        override suspend fun setArchived(id: String, archived: Boolean) = Unit

        override suspend fun trash(id: String) = Unit

        override suspend fun restore(id: String) = Unit

        override suspend fun deletePermanently(id: String) = Unit

        override suspend fun emptyTrash() = Unit

        override suspend fun updateTint(id: String, tint: NoteTint) = Unit

        override suspend fun toggleChecklistItem(noteId: String, itemId: String) = Unit

        override suspend fun addChecklistItem(noteId: String, text: String) = Unit

        override suspend fun deleteChecklistItem(noteId: String, itemId: String) = Unit

        override suspend fun reorderChecklist(noteId: String, orderedIds: List<String>) = Unit

        override suspend fun setLabels(noteId: String, labelIds: Set<String>) = Unit
    }

    private class FakeLabelsRepository : LabelsRepository {
        override fun observeLabels(): Flow<List<LabelSummary>> = MutableStateFlow(emptyList())

        override suspend fun all(): List<Label> = emptyList()

        override suspend fun create(name: String): Label? = null

        override suspend fun rename(id: String, name: String): Boolean = false

        override suspend fun delete(id: String) = Unit

        override suspend fun getOrCreate(name: String): Label = Label(name = name)
    }
}
