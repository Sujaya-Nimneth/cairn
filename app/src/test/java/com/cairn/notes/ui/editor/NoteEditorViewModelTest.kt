package com.cairn.notes.ui.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.cairn.notes.core.crypto.BiometricVaultKey
import com.cairn.notes.core.crypto.CryptoAad
import com.cairn.notes.core.crypto.EnrollmentCipher
import com.cairn.notes.core.crypto.VaultKeyStore
import com.cairn.notes.core.session.LockState
import com.cairn.notes.core.session.VaultDatabaseProvider
import com.cairn.notes.core.session.VaultOutcome
import com.cairn.notes.core.session.VaultSaveCoordinator
import com.cairn.notes.core.session.VaultSession
import com.cairn.notes.core.session.WipeMarkerStore
import com.cairn.notes.domain.model.AppSettings
import com.cairn.notes.domain.model.AutoLockInterval
import com.cairn.notes.domain.model.BiometricMetadata
import com.cairn.notes.domain.model.DarkMode
import com.cairn.notes.domain.model.Label
import com.cairn.notes.domain.model.LabelSummary
import com.cairn.notes.domain.model.Note
import com.cairn.notes.domain.model.NoteDraft
import com.cairn.notes.domain.model.NoteFilter
import com.cairn.notes.domain.model.NoteTint
import com.cairn.notes.domain.model.NoteType
import com.cairn.notes.domain.model.ThemePreset
import com.cairn.notes.domain.model.VaultMetadata
import com.cairn.notes.domain.model.VaultMetadataLoadResult
import com.cairn.notes.domain.repository.LabelsRepository
import com.cairn.notes.domain.repository.NotesRepository
import com.cairn.notes.domain.repository.SettingsRepository
import com.cairn.notes.domain.repository.VaultMetadataStore
import com.cairn.notes.ui.navigation.Destinations
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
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

    @Test
    fun `opening existing note and pressing back or archive or trash skips content save`() =
        runTest(dispatcher.scheduler) {
            val existing = Note(
                id = "note-123",
                title = "Original",
                body = "Body",
                type = NoteType.TEXT,
                createdAt = 1_000L,
                updatedAt = 2_000L,
            )
            val notes = FakeNotesRepository().apply { loadedNote = existing }
            val vm1 = createViewModel(notes, noteId = existing.id)
            advanceUntilIdle()
            assertEquals(NoteEditorViewModel.SaveStatus.SAVED, vm1.state.value.saveStatus)

            var exited = false
            vm1.saveThenExit { exited = true }
            advanceUntilIdle()
            assertTrue(exited)
            assertTrue(notes.saved.isEmpty())

            // Archive without content edit still invokes setArchived without touching content save.
            var archivedExited = false
            vm1.archiveAndExit { archivedExited = true }
            advanceUntilIdle()
            assertTrue(archivedExited)
            assertTrue(notes.saved.isEmpty())
            assertEquals(listOf("note-123" to true), notes.archivedCalls)

            // Trash without content edit still invokes trash without touching content save.
            var trashedExited = false
            vm1.trashAndExit { trashedExited = true }
            advanceUntilIdle()
            assertTrue(trashedExited)
            assertTrue(notes.saved.isEmpty())
            assertEquals(listOf("note-123"), notes.trashedCalls)
        }

    @Test
    fun `status tracks dirty saving and saved accurately across debounce and fast typing`() =
        runTest(dispatcher.scheduler) {
            val firstSaveGate = CompletableDeferred<Unit>()
            val secondSaveGate = CompletableDeferred<Unit>()
            val notes = FakeNotesRepository().apply {
                gateQueue += firstSaveGate
                gateQueue += secondSaveGate
            }
            val vm = createViewModel(notes)

            assertEquals(NoteEditorViewModel.SaveStatus.IDLE, vm.state.value.saveStatus)
            vm.onBodyChange("First")
            assertEquals(NoteEditorViewModel.SaveStatus.DIRTY, vm.state.value.saveStatus)

            advanceTimeBy(450)
            runCurrent()
            // First save is paused inside saveNote -> status must be SAVING.
            assertEquals(NoteEditorViewModel.SaveStatus.SAVING, vm.state.value.saveStatus)

            // User types again while first save is still running.
            vm.onBodyChange("First and Second")
            runCurrent()

            firstSaveGate.complete(Unit)
            runCurrent()
            // After first save finishes, second edit is still uncommitted so status must NOT be SAVED.
            assertEquals(1, notes.saved.size)
            assertEquals(NoteEditorViewModel.SaveStatus.SAVING, vm.state.value.saveStatus)

            secondSaveGate.complete(Unit)
            advanceUntilIdle()

            assertEquals(2, notes.saved.size)
            assertEquals("First", notes.saved[0].body)
            assertEquals("First and Second", notes.saved[1].body)
            assertEquals(NoteEditorViewModel.SaveStatus.SAVED, vm.state.value.saveStatus)
        }

    @Test
    fun `storage failure surfaces failed status and blocks exit`() =
        runTest(dispatcher.scheduler) {
            val notes = FakeNotesRepository().apply {
                failNextSave = IOException("disk full")
            }
            val vm = createViewModel(notes)
            vm.onTitleChange("Important")

            var exited = false
            vm.saveThenExit { exited = true }
            advanceUntilIdle()

            assertFalse(exited)
            assertEquals(NoteEditorViewModel.SaveStatus.FAILED, vm.state.value.saveStatus)
            assertTrue(vm.state.value.saveFailed)
            assertFalse(vm.state.value.saving)
        }

    @Test
    fun `stale session epoch prevents late write into a later session`() =
        runTest(dispatcher.scheduler) {
            val notes = FakeNotesRepository()
            val coordinator = FakeSaveCoordinator(epoch = 1L)
            val vm = createViewModel(notes, saveCoordinator = coordinator)
            vm.onTitleChange("Draft from old session")

            // Simulate lock + reopen incrementing epoch to 2.
            coordinator.activeEpoch = 2L
            coordinator.isActive = false

            var exited = false
            vm.saveThenExit { exited = true }
            advanceUntilIdle()

            assertFalse(exited)
            assertTrue(notes.saved.isEmpty())
        }

    @Test
    fun `screen off within 450 ms flushes editor edit through VaultSession teardown`() =
        runTest(dispatcher.scheduler) {
            val session = createRealSession()
            session.initialize()
            assertEquals(
                VaultOutcome.Success,
                session.createVault("correct horse battery staple".toCharArray()),
            )

            val notes = FakeNotesRepository()
            val vm = createViewModel(notes, saveCoordinator = session)
            vm.onBodyChange("Typed within debounce")
            assertEquals(NoteEditorViewModel.SaveStatus.DIRTY, vm.state.value.saveStatus)
            assertTrue(notes.saved.isEmpty())

            session.onScreenOff()
            assertEquals(LockState.Locked, session.state.value)
            advanceUntilIdle()
            session.awaitTeardownForTest()

            assertEquals(1, notes.saved.size)
            assertEquals("Typed within debounce", notes.saved.single().body)
            assertFalse(session.interruptedSaveNotice.value)
        }

    private fun createRealSession(): VaultSession = VaultSession(
        metadataStore = object : VaultMetadataStore {
            var vault: VaultMetadata? = null
            var bio: BiometricMetadata? = null
            override suspend fun loadVaultMetadataState() =
                vault?.let { VaultMetadataLoadResult.Valid(it) } ?: VaultMetadataLoadResult.Missing
            override suspend fun saveVaultMetadataIfAbsent(metadata: VaultMetadata): Boolean {
                if (vault != null) return false
                vault = metadata
                return true
            }
            override suspend fun saveVaultMetadata(metadata: VaultMetadata) { vault = metadata }
            override suspend fun clearVaultMetadataIfMatches(metadata: VaultMetadata) = false
            override suspend fun loadBiometricMetadata() = bio
            override suspend fun saveBiometricMetadata(metadata: BiometricMetadata) { bio = metadata }
            override suspend fun clearBiometricMetadata() { bio = null }
            override suspend fun clearAll() { vault = null; bio = null }
        },
        settingsRepository = object : SettingsRepository {
            private val flow = MutableStateFlow(AppSettings())
            override val settings: Flow<AppSettings> = flow
            override suspend fun current() = flow.value
            override suspend fun setThemePreset(preset: ThemePreset) = Unit
            override suspend fun setDarkMode(mode: DarkMode) = Unit
            override suspend fun setAutoLock(interval: AutoLockInterval) = Unit
            override suspend fun setSecureWindow(enabled: Boolean) = Unit
            override suspend fun setBiometricEnabled(enabled: Boolean) = Unit
        },
        databaseProvider = object : VaultDatabaseProvider {
            var open = false
            var files = false
            override fun open(dek: ByteArray) { open = true; files = true }
            override fun close() { open = false }
            override fun isOpen() = open
            override fun hasDatabaseFiles() = files
            override fun deleteDatabaseFiles() = true.also { files = false }
            override fun deleteCache() = true
        },
        keyStore = VaultKeyStore(),
        biometricVaultKey = object : BiometricVaultKey {
            override fun isSupported() = false
            override fun hasKey(alias: String) = false
            override fun prepareEnrollmentCipher(activeAlias: String?): EnrollmentCipher = error("unused")
            override fun prepareDecryptCipher(alias: String, iv: ByteArray): Cipher = error("unused")
            override fun wrapDek(cipher: Cipher, dek: ByteArray, alias: String) = error("unused")
            override fun unwrapDek(cipher: Cipher, metadata: BiometricMetadata) = error("unused")
            override fun deleteKey(alias: String) = Unit
            override fun deleteAllKeys() = true
        },
        wipeMarkerStore = object : WipeMarkerStore {
            override fun isWipePending() = false
            override fun markWipeStarted() = Unit
            override fun clearWipeMarker() = true
        },
        elapsedRealtime = { 0L },
        ioDispatcher = dispatcher,
        timerDispatcher = dispatcher,
        defaultDispatcher = dispatcher,
    )

    private fun createViewModel(
        notes: NotesRepository,
        noteId: String = Destinations.NEW_NOTE_ID,
        saveCoordinator: VaultSaveCoordinator = FakeSaveCoordinator(),
    ): NoteEditorViewModel {
        val viewModel = NoteEditorViewModel(
            notesRepository = notes,
            labelsRepository = FakeLabelsRepository(),
            saveCoordinator = saveCoordinator,
            savedStateHandle = SavedStateHandle(
                mapOf(Destinations.ARG_NOTE_ID to noteId),
            ),
        )
        store.put("editor-$noteId", viewModel)
        return viewModel
    }

    private class FakeSaveCoordinator(
        epoch: Long? = 1L,
    ) : VaultSaveCoordinator {
        var activeEpoch: Long? = epoch
        var isActive: Boolean = true
        override val interruptedSaveNotice = MutableStateFlow(false)
        override fun currentUnlockEpoch(): Long? = activeEpoch
        override fun isSessionEpochActive(expectedUnlockEpoch: Long): Boolean =
            isActive && activeEpoch == expectedUnlockEpoch

        override fun registerPendingFlush(
            expectedUnlockEpoch: Long,
            flush: suspend () -> Boolean,
        ): () -> Unit = {}

        override fun recordInterruptedSave() {
            interruptedSaveNotice.value = true
        }

        override fun acknowledgeInterruptedSave() {
            interruptedSaveNotice.value = false
        }
    }

    private class FakeNotesRepository : NotesRepository {
        val saved = mutableListOf<NoteDraft>()
        val archivedCalls = mutableListOf<Pair<String, Boolean>>()
        val trashedCalls = mutableListOf<String>()
        val saveLatch = CountDownLatch(1)
        val gateQueue = ArrayDeque<CompletableDeferred<Unit>>()
        var loadedNote: Note? = null
        var failNextSave: Throwable? = null

        override suspend fun saveNote(draft: NoteDraft): String {
            gateQueue.removeFirstOrNull()?.await()
            failNextSave?.let { err ->
                failNextSave = null
                throw err
            }
            synchronized(saved) { saved += draft }
            saveLatch.countDown()
            return draft.id
        }

        override fun observeNotes(filter: NoteFilter): Flow<List<Note>> =
            MutableStateFlow(emptyList())

        override fun observeNote(id: String): Flow<Note?> = MutableStateFlow(null)

        override fun observeTrashCount(): Flow<Int> = MutableStateFlow(0)

        override suspend fun getNote(id: String): Note? = loadedNote?.takeIf { it.id == id }

        override suspend fun setPinned(id: String, pinned: Boolean) = Unit

        override suspend fun setArchived(id: String, archived: Boolean) {
            archivedCalls += id to archived
        }

        override suspend fun trash(id: String) {
            trashedCalls += id
        }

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
