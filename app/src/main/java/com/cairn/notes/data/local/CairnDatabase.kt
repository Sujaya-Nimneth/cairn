package com.cairn.notes.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.cairn.notes.data.local.dao.LabelDao
import com.cairn.notes.data.local.dao.NoteDao
import com.cairn.notes.data.local.entity.ChecklistItemEntity
import com.cairn.notes.data.local.entity.LabelEntity
import com.cairn.notes.data.local.entity.NoteEntity
import com.cairn.notes.data.local.entity.NoteLabelCrossRef

@Database(
    entities = [
        NoteEntity::class,
        ChecklistItemEntity::class,
        LabelEntity::class,
        NoteLabelCrossRef::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class CairnDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
    abstract fun labelDao(): LabelDao

    companion object {
        const val NAME = "cairn.db"
    }
}
