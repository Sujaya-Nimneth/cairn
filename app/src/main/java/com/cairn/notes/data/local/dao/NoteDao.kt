package com.cairn.notes.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.cairn.notes.data.local.entity.ChecklistItemEntity
import com.cairn.notes.data.local.entity.NoteEntity
import com.cairn.notes.data.local.entity.NoteLabelCrossRef
import com.cairn.notes.data.local.entity.NoteWithDetails
import kotlinx.coroutines.flow.Flow

@Dao
abstract class NoteDao {

    @Transaction
    @Query(
        """
        SELECT n.* FROM notes n
        WHERE n.isTrashed = :trashed
          AND (:archived IS NULL OR n.isArchived = :archived)
          AND (
            :query = ''
            OR LOWER(n.title) LIKE '%' || LOWER(:query) || '%' ESCAPE '\'
            OR LOWER(n.body) LIKE '%' || LOWER(:query) || '%' ESCAPE '\'
            OR EXISTS (
              SELECT 1 FROM checklist_items c
              WHERE c.noteId = n.id
                AND LOWER(c.text) LIKE '%' || LOWER(:query) || '%' ESCAPE '\'
            )
            OR EXISTS (
              SELECT 1 FROM note_label_cross_ref nl
              JOIN labels l ON l.id = nl.labelId
              WHERE nl.noteId = n.id
                AND LOWER(l.name) LIKE '%' || LOWER(:query) || '%' ESCAPE '\'
            )
          )
          AND (:colorIndex IS NULL OR n.colorIndex = :colorIndex)
          AND (:type IS NULL OR n.type = :type)
          AND (
            :labelId IS NULL
            OR EXISTS (
              SELECT 1 FROM note_label_cross_ref x
              WHERE x.noteId = n.id AND x.labelId = :labelId
            )
          )
        ORDER BY n.isPinned DESC, n.updatedAt DESC
        """,
    )
    abstract fun observeNotes(
        trashed: Boolean,
        archived: Boolean?,
        query: String,
        colorIndex: Int?,
        type: String?,
        labelId: String?,
    ): Flow<List<NoteWithDetails>>

    @Transaction
    @Query("SELECT * FROM notes WHERE id = :id")
    abstract fun observeNote(id: String): Flow<NoteWithDetails?>

    @Transaction
    @Query("SELECT * FROM notes WHERE id = :id")
    abstract suspend fun getNote(id: String): NoteWithDetails?

    @Transaction
    @Query("SELECT * FROM notes ORDER BY createdAt ASC")
    abstract suspend fun getAllNotes(): List<NoteWithDetails>

    @Query("SELECT COUNT(*) FROM notes WHERE isTrashed = 1")
    abstract fun observeTrashCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertNote(note: NoteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertChecklist(items: List<ChecklistItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertRefs(refs: List<NoteLabelCrossRef>)

    @Query("DELETE FROM checklist_items WHERE noteId = :noteId")
    abstract suspend fun clearChecklist(noteId: String)

    @Query("DELETE FROM note_label_cross_ref WHERE noteId = :noteId")
    abstract suspend fun clearLabels(noteId: String)

    @Query("UPDATE notes SET updatedAt = :now WHERE id = :id")
    abstract suspend fun touch(id: String, now: Long)

    @Query("UPDATE notes SET isPinned = :pinned, updatedAt = :now WHERE id = :id")
    abstract suspend fun setPinned(id: String, pinned: Boolean, now: Long)

    @Query("UPDATE notes SET isArchived = :archived, updatedAt = :now WHERE id = :id")
    abstract suspend fun setArchived(id: String, archived: Boolean, now: Long)

    @Query(
        "UPDATE notes SET isTrashed = 1, isArchived = 0, trashedAt = :now, updatedAt = :now " +
            "WHERE id = :id",
    )
    abstract suspend fun trash(id: String, now: Long)

    @Query(
        "UPDATE notes SET isTrashed = 0, trashedAt = NULL, updatedAt = :now WHERE id = :id",
    )
    abstract suspend fun restore(id: String, now: Long)

    @Query("UPDATE notes SET colorIndex = :colorIndex, updatedAt = :now WHERE id = :id")
    abstract suspend fun setTint(id: String, colorIndex: Int, now: Long)

    @Query("DELETE FROM notes WHERE id = :id")
    abstract suspend fun deleteNote(id: String)

    @Query("DELETE FROM notes WHERE isTrashed = 1")
    abstract suspend fun deleteAllTrashed()

    @Transaction
    open suspend fun saveDetails(
        note: NoteEntity,
        checklist: List<ChecklistItemEntity>,
        labelIds: List<String>,
    ) {
        upsertNote(note)
        clearChecklist(note.id)
        if (checklist.isNotEmpty()) upsertChecklist(checklist)
        clearLabels(note.id)
        if (labelIds.isNotEmpty()) {
            insertRefs(labelIds.distinct().map { NoteLabelCrossRef(note.id, it) })
        }
    }

    @Transaction
    open suspend fun replaceChecklist(noteId: String, items: List<ChecklistItemEntity>) {
        clearChecklist(noteId)
        if (items.isNotEmpty()) upsertChecklist(items)
    }

    @Transaction
    open suspend fun replaceLabels(noteId: String, labelIds: Set<String>) {
        clearLabels(noteId)
        if (labelIds.isNotEmpty()) {
            insertRefs(labelIds.map { NoteLabelCrossRef(noteId, it) })
        }
    }
}
