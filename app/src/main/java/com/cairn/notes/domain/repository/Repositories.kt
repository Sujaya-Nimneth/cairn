package com.cairn.notes.domain.repository

import android.net.Uri
import com.cairn.notes.domain.model.AppSettings
import com.cairn.notes.domain.model.AutoLockInterval
import com.cairn.notes.domain.model.DarkMode
import com.cairn.notes.domain.model.Label
import com.cairn.notes.domain.model.LabelSummary
import com.cairn.notes.domain.model.Note
import com.cairn.notes.domain.model.NoteDraft
import com.cairn.notes.domain.model.NoteFilter
import com.cairn.notes.domain.model.NoteTint
import com.cairn.notes.domain.model.ThemePreset
import com.cairn.notes.domain.model.BiometricMetadata
import com.cairn.notes.domain.model.VaultMetadata
import com.cairn.notes.domain.model.VaultMetadataLoadResult
import kotlinx.coroutines.flow.Flow

interface NotesRepository {
    fun observeNotes(filter: NoteFilter): Flow<List<Note>>
    fun observeNote(id: String): Flow<Note?>
    fun observeTrashCount(): Flow<Int>
    suspend fun getNote(id: String): Note?
    suspend fun saveNote(draft: NoteDraft): String
    suspend fun setPinned(id: String, pinned: Boolean)
    suspend fun setArchived(id: String, archived: Boolean)
    suspend fun trash(id: String)
    suspend fun restore(id: String)
    suspend fun deletePermanently(id: String)
    suspend fun emptyTrash()
    suspend fun updateTint(id: String, tint: NoteTint)
    suspend fun toggleChecklistItem(noteId: String, itemId: String)
    suspend fun addChecklistItem(noteId: String, text: String)
    suspend fun deleteChecklistItem(noteId: String, itemId: String)
    suspend fun reorderChecklist(noteId: String, orderedIds: List<String>)
    suspend fun setLabels(noteId: String, labelIds: Set<String>)
}

interface LabelsRepository {
    fun observeLabels(): Flow<List<LabelSummary>>
    suspend fun all(): List<Label>
    suspend fun create(name: String): Label?
    suspend fun rename(id: String, name: String): Boolean
    suspend fun delete(id: String)
    suspend fun getOrCreate(name: String): Label
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun current(): AppSettings
    suspend fun setThemePreset(preset: ThemePreset)
    suspend fun setDarkMode(mode: DarkMode)
    suspend fun setAutoLock(interval: AutoLockInterval)
    suspend fun setSecureWindow(enabled: Boolean)
    suspend fun setBiometricEnabled(enabled: Boolean)
}

/** Persistence for wrapped key material. Never stores plaintext keys. */
interface VaultMetadataStore {
    suspend fun loadVaultMetadataState(): VaultMetadataLoadResult
    suspend fun saveVaultMetadataIfAbsent(metadata: VaultMetadata): Boolean
    suspend fun saveVaultMetadata(metadata: VaultMetadata)
    suspend fun clearVaultMetadataIfMatches(metadata: VaultMetadata): Boolean
    suspend fun loadBiometricMetadata(): BiometricMetadata?
    suspend fun saveBiometricMetadata(metadata: BiometricMetadata)
    suspend fun clearBiometricMetadata()
    suspend fun clearAll()
}

enum class BackupError {
    UNREADABLE,
    INVALID_FORMAT,
    DECRYPTION_FAILED,
    UNSUPPORTED_VERSION,
    IO,
}

sealed interface ImportResult {
    data class Success(val notes: Int, val labels: Int) : ImportResult
    data class Failure(val error: BackupError) : ImportResult
}

interface BackupRepository {
    suspend fun exportEncrypted(uri: Uri, passphrase: CharArray): Result<Unit>
    suspend fun exportJson(uri: Uri): Result<Unit>
    suspend fun exportMarkdownZip(uri: Uri): Result<Unit>
    suspend fun importBackup(uri: Uri, passphrase: CharArray?): ImportResult
}
