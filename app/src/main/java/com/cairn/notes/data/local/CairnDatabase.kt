package com.cairn.notes.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
    version = 2,
    exportSchema = true,
)
abstract class CairnDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
    abstract fun labelDao(): LabelDao

    companion object {
        const val NAME = "cairn.db"

        /**
         * Adds the composite list-query index. Kept as a real migration so
         * pre-release installs with schema 1 keep their notes.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "`index_notes_isTrashed_isArchived_isPinned_updatedAt` " +
                        "ON `notes` (`isTrashed`, `isArchived`, `isPinned`, `updatedAt`)",
                )
            }
        }
    }
}
