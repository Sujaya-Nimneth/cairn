package com.cairn.notes.data.repository

import com.cairn.notes.data.local.DatabaseProvider
import com.cairn.notes.data.local.toDomain
import com.cairn.notes.data.local.toEntity
import com.cairn.notes.domain.model.Note
import com.cairn.notes.domain.model.NoteDraft
import com.cairn.notes.domain.model.NoteFilter
import com.cairn.notes.domain.model.NoteMode
import com.cairn.notes.domain.model.NoteTint
import com.cairn.notes.domain.policy.NoteOrdering
import com.cairn.notes.domain.repository.NotesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotesRepositoryImpl @Inject constructor(
    private val databaseProvider: DatabaseProvider,
) : NotesRepository {

    private val dao get() = databaseProvider.requireDatabase().noteDao()

    override fun observeNotes(filter: NoteFilter): Flow<List<Note>> {
        val trashed = filter.mode == NoteMode.TRASH
        val archived: Boolean? = when (filter.mode) {
            NoteMode.NOTES -> false
            NoteMode.ARCHIVE -> true
            NoteMode.TRASH -> null
        }
        return dao.observeNotes(
            trashed = trashed,
            archived = archived,
            query = filter.query.trim().escapeLikeWildcards(),
            colorIndex = filter.tint?.index,
            type = filter.type?.name,
            labelId = filter.labelId,
        )
            .map { rows -> rows.map { it.toDomain() } }
            .catch { error ->
                if (error.isDatabaseClosed()) emit(emptyList()) else throw error
            }
    }

    override fun observeNote(id: String): Flow<Note?> =
        dao.observeNote(id)
            .map { it?.toDomain() }
            .catch { error ->
                if (error.isDatabaseClosed()) emit(null) else throw error
            }

    override fun observeTrashCount(): Flow<Int> =
        dao.observeTrashCount().catch { error ->
            if (error.isDatabaseClosed()) emit(0) else throw error
        }

    override suspend fun getNote(id: String): Note? = dao.getNote(id)?.toDomain()

    override suspend fun saveNote(draft: NoteDraft): String {
        val existing = dao.getNote(draft.id)
        val now = System.currentTimeMillis()
        val createdAt = existing?.note?.createdAt ?: draft.createdAt
        val entity = draft.toEntity(
            createdAt = createdAt,
            updatedAt = now,
            isTrashed = existing?.note?.isTrashed ?: false,
            trashedAt = existing?.note?.trashedAt,
        )
        val checklist = draft.checklist
            .filter { it.text.isNotBlank() }
            .mapIndexed { index, item -> item.toEntity(draft.id, index) }
        dao.saveDetails(entity, checklist, draft.labelIds.toList())
        return draft.id
    }

    override suspend fun setPinned(id: String, pinned: Boolean) {
        dao.setPinned(id, pinned, System.currentTimeMillis())
    }

    override suspend fun setArchived(id: String, archived: Boolean) {
        dao.setArchived(id, archived, System.currentTimeMillis())
    }

    override suspend fun trash(id: String) {
        dao.trash(id, System.currentTimeMillis())
    }

    override suspend fun restore(id: String) {
        dao.restore(id, System.currentTimeMillis())
    }

    override suspend fun deletePermanently(id: String) {
        dao.deleteNote(id)
    }

    override suspend fun emptyTrash() {
        dao.deleteAllTrashed()
    }

    override suspend fun updateTint(id: String, tint: NoteTint) {
        dao.setTint(id, tint.index, System.currentTimeMillis())
    }

    override suspend fun toggleChecklistItem(noteId: String, itemId: String) {
        val note = dao.getNote(noteId) ?: return
        val items = note.checklist.map { it.toDomain() }
        val toggled = items.map {
            if (it.id == itemId) it.copy(isChecked = !it.isChecked) else it
        }
        val ordered = NoteOrdering.completedLast(toggled)
        dao.replaceChecklist(noteId, ordered.map { it.toEntity(noteId) })
        dao.touch(noteId, System.currentTimeMillis())
    }

    override suspend fun addChecklistItem(noteId: String, text: String) {
        if (text.isBlank()) return
        val note = dao.getNote(noteId) ?: return
        val items = note.checklist.map { it.toDomain() }
        val newItem = com.cairn.notes.domain.model.ChecklistItem(
            text = text.trim(),
            sortOrder = items.size,
        )
        dao.replaceChecklist(
            noteId,
            (items + newItem).mapIndexed { index, item -> item.toEntity(noteId, index) },
        )
        dao.touch(noteId, System.currentTimeMillis())
    }

    override suspend fun deleteChecklistItem(noteId: String, itemId: String) {
        val note = dao.getNote(noteId) ?: return
        val remaining = note.checklist
            .map { it.toDomain() }
            .filterNot { it.id == itemId }
        dao.replaceChecklist(
            noteId,
            remaining.mapIndexed { index, item -> item.toEntity(noteId, index) },
        )
        dao.touch(noteId, System.currentTimeMillis())
    }

    override suspend fun reorderChecklist(noteId: String, orderedIds: List<String>) {
        val note = dao.getNote(noteId) ?: return
        val items = note.checklist.map { it.toDomain() }
        val ordered = NoteOrdering.applyOrder(items, orderedIds)
        dao.replaceChecklist(noteId, ordered.map { it.toEntity(noteId) })
        dao.touch(noteId, System.currentTimeMillis())
    }

    override suspend fun setLabels(noteId: String, labelIds: Set<String>) {
        dao.replaceLabels(noteId, labelIds)
        dao.touch(noteId, System.currentTimeMillis())
    }
}

private fun String.escapeLikeWildcards(): String =
    replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
