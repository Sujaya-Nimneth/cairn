package com.cairn.notes.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.cairn.notes.data.local.entity.LabelEntity
import com.cairn.notes.data.local.entity.LabelWithCount
import kotlinx.coroutines.flow.Flow

@Dao
interface LabelDao {

    @Query("SELECT * FROM labels ORDER BY name COLLATE NOCASE ASC")
    fun observeLabels(): Flow<List<LabelEntity>>

    @Query(
        """
        SELECT l.*, COUNT(DISTINCT CASE WHEN n.isTrashed = 0 THEN n.id END) AS noteCount
        FROM labels l
        LEFT JOIN note_label_cross_ref nl ON nl.labelId = l.id
        LEFT JOIN notes n ON n.id = nl.noteId
        GROUP BY l.id
        ORDER BY l.name COLLATE NOCASE ASC
        """,
    )
    fun observeLabelCounts(): Flow<List<LabelWithCount>>

    @Query("SELECT * FROM labels ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAll(): List<LabelEntity>

    @Query("SELECT * FROM labels WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findByName(name: String): LabelEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(label: LabelEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(label: LabelEntity): Long

    @Query("UPDATE labels SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Query("DELETE FROM labels WHERE id = :id")
    suspend fun delete(id: String)
}
