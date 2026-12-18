package com.cairn.notes.data.local

import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cairn.notes.data.local.entity.ChecklistItemEntity
import com.cairn.notes.data.local.entity.LabelEntity
import com.cairn.notes.data.local.entity.NoteEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class CairnDatabaseMigrationTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val dek = ByteArray(32) { index -> (index + 17).toByte() }
    private val wrongDek = ByteArray(32) { index -> (index + 99).toByte() }

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        CairnDatabase::class.java,
        emptyList(),
        SupportOpenHelperFactory(dek.copyOf(), null, true),
    )

    private var activeProvider: DatabaseProvider? = null

    @Before
    fun setUp() {
        System.loadLibrary("sqlcipher")
        cleanupDbFiles()
    }

    @After
    fun tearDown() {
        activeProvider?.close()
        activeProvider = null
        cleanupDbFiles()
    }

    @Test
    fun migrateSchema1ToSchema2PreservesEncryptedDataIndexForeignKeysAndReopen() = runBlocking {
        // 1. Create and populate encrypted schema 1 database.
        migrationHelper.createDatabase(CairnDatabase.NAME, 1).apply {
            execSQL(
                """
                INSERT INTO notes (
                    id, title, body, type, colorIndex,
                    isPinned, isArchived, isTrashed, createdAt, updatedAt, trashedAt
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    "note-pinned",
                    "Pinned note",
                    "Markdown **body**",
                    "TEXT",
                    1,
                    1,
                    0,
                    0,
                    1_000L,
                    2_000L,
                    null,
                ),
            )
            execSQL(
                """
                INSERT INTO notes (
                    id, title, body, type, colorIndex,
                    isPinned, isArchived, isTrashed, createdAt, updatedAt, trashedAt
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    "note-checklist",
                    "Checklist note",
                    "",
                    "CHECKLIST",
                    7,
                    0,
                    0,
                    0,
                    1_100L,
                    3_000L,
                    null,
                ),
            )
            execSQL(
                """
                INSERT INTO notes (
                    id, title, body, type, colorIndex,
                    isPinned, isArchived, isTrashed, createdAt, updatedAt, trashedAt
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    "note-archived",
                    "Archived note",
                    "Stored away",
                    "TEXT",
                    2,
                    0,
                    1,
                    0,
                    1_200L,
                    2_500L,
                    null,
                ),
            )
            execSQL(
                """
                INSERT INTO notes (
                    id, title, body, type, colorIndex,
                    isPinned, isArchived, isTrashed, createdAt, updatedAt, trashedAt
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    "note-trashed",
                    "Trashed note",
                    "Disposable",
                    "TEXT",
                    0,
                    0,
                    0,
                    1,
                    1_300L,
                    2_600L,
                    2_600L,
                ),
            )
            execSQL(
                "INSERT INTO checklist_items (id, noteId, text, isChecked, sortOrder) VALUES (?, ?, ?, ?, ?)",
                arrayOf<Any?>("item-1", "note-checklist", "First task", 0, 0),
            )
            execSQL(
                "INSERT INTO checklist_items (id, noteId, text, isChecked, sortOrder) VALUES (?, ?, ?, ?, ?)",
                arrayOf<Any?>("item-2", "note-checklist", "Done task", 1, 1),
            )
            execSQL(
                "INSERT INTO labels (id, name, createdAt) VALUES (?, ?, ?)",
                arrayOf<Any?>("label-work", "Work", 1_000L),
            )
            execSQL(
                "INSERT INTO labels (id, name, createdAt) VALUES (?, ?, ?)",
                arrayOf<Any?>("label-personal", "Personal", 1_000L),
            )
            execSQL(
                "INSERT INTO note_label_cross_ref (noteId, labelId) VALUES (?, ?)",
                arrayOf<Any?>("note-pinned", "label-work"),
            )
            execSQL(
                "INSERT INTO note_label_cross_ref (noteId, labelId) VALUES (?, ?)",
                arrayOf<Any?>("note-checklist", "label-work"),
            )
            execSQL(
                "INSERT INTO note_label_cross_ref (noteId, labelId) VALUES (?, ?)",
                arrayOf<Any?>("note-checklist", "label-personal"),
            )
            close()
        }

        // 2. Migrate to schema 2 and validate schema + new composite index.
        val migratedDb = migrationHelper.runMigrationsAndValidate(
            CairnDatabase.NAME,
            2,
            true,
            CairnDatabase.MIGRATION_1_2,
        )
        val indexNames = buildList {
            migratedDb.query("PRAGMA index_list('notes')").use { cursor ->
                val nameCol = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    add(cursor.getString(nameCol))
                }
            }
        }
        assertTrue(
            "Expected schema 2 composite index, found $indexNames",
            indexNames.contains("index_notes_isTrashed_isArchived_isPinned_updatedAt"),
        )
        migratedDb.close()

        // 3. Reopen through DatabaseProvider and verify rows, ordering, and FK cascades.
        val provider = DatabaseProvider(context).also { activeProvider = it }
        provider.open(dek)
        val db = provider.requireDatabase()
        val noteDao = db.noteDao()

        val allNotes = noteDao.getAllNotes()
        assertEquals(4, allNotes.size)

        val activeVisible = noteDao.observeNotes(
            trashed = false,
            archived = false,
            query = "",
            colorIndex = null,
            type = null,
            labelId = null,
        ).first()
        // Pinned note comes first even though checklist note has a newer updatedAt.
        assertEquals(listOf("note-pinned", "note-checklist"), activeVisible.map { it.note.id })

        val checklist = activeVisible[1].checklist.sortedBy { it.sortOrder }
        assertEquals(listOf("First task", "Done task"), checklist.map { it.text })
        assertEquals(listOf(false, true), checklist.map { it.isChecked })

        // Verify CASCADE delete removes checklist_items and cross-refs without dropping labels.
        noteDao.deleteNote("note-checklist")
        assertNull(noteDao.getNote("note-checklist"))
        val remainingChecklistRows = db.openHelper.writableDatabase
            .query("SELECT COUNT(*) FROM checklist_items WHERE noteId = 'note-checklist'")
            .use { c ->
                assertTrue(c.moveToFirst())
                c.getInt(0)
            }
        assertEquals(0, remainingChecklistRows)
        val remainingCrossRefs = db.openHelper.writableDatabase
            .query("SELECT COUNT(*) FROM note_label_cross_ref WHERE noteId = 'note-checklist'")
            .use { c ->
                assertTrue(c.moveToFirst())
                c.getInt(0)
            }
        assertEquals(0, remainingCrossRefs)
        assertEquals(2, db.labelDao().getAll().size)

        // 4. Close and reopen to verify WAL persistence on SQLCipher.
        provider.close()
        assertFalse(provider.isOpen())
        provider.open(dek)
        assertEquals(3, provider.requireDatabase().noteDao().getAllNotes().size)
        assertNotNull(provider.requireDatabase().noteDao().getNote("note-pinned"))
        assertNotNull(provider.requireDatabase().noteDao().getNote("note-archived"))
        assertNotNull(provider.requireDatabase().noteDao().getNote("note-trashed"))
    }

    @Test
    fun databaseProviderZeroizesPassphraseOnCloseAndBadKeyAndSupportsReopen() = runBlocking {
        val provider = DatabaseProvider(context).also { activeProvider = it }
        provider.open(dek)
        assertTrue(provider.isOpen())

        val heldPassphrase = provider.activePassphraseForTest()
        assertNotNull(heldPassphrase)
        assertFalse(heldPassphrase!!.all { it == 0.toByte() })

        val db = provider.requireDatabase()
        db.labelDao().insertIgnore(LabelEntity(id = "lbl-1", name = "Vault", createdAt = 1_000L))
        db.noteDao().saveDetails(
            note = NoteEntity(
                id = "n-1",
                title = "Secret note",
                body = "Encrypted payload",
                type = "TEXT",
                colorIndex = 0,
                isPinned = false,
                isArchived = false,
                isTrashed = false,
                createdAt = 1_000L,
                updatedAt = 2_000L,
                trashedAt = null,
            ),
            checklist = listOf(
                ChecklistItemEntity(
                    id = "c-1",
                    noteId = "n-1",
                    text = "Check cipher",
                    isChecked = true,
                    sortOrder = 0,
                ),
            ),
            labelIds = listOf("lbl-1"),
        )

        // Pooled parallel readers work cleanly on the open instance.
        val readResults = coroutineScope {
            List(8) {
                async(Dispatchers.IO) {
                    provider.requireDatabase().noteDao().getAllNotes().size
                }
            }.awaitAll()
        }
        assertEquals(List(8) { 1 }, readResults)

        provider.close()
        assertFalse(provider.isOpen())
        assertNull(provider.activePassphraseForTest())
        assertTrue(
            "Expected provider-owned passphrase buffer to be zeroized after close",
            heldPassphrase.all { it == 0.toByte() },
        )

        try {
            provider.open(wrongDek)
            fail("Opening existing SQLCipher database with wrong DEK should fail")
        } catch (_: Throwable) {
            // Expected SQLCipher authentication/key failure.
        }
        assertFalse(provider.isOpen())
        assertNull(provider.activePassphraseForTest())

        provider.open(dek)
        assertTrue(provider.isOpen())
        val reopenedNote = provider.requireDatabase().noteDao().getNote("n-1")
        assertNotNull(reopenedNote)
        assertEquals("Secret note", reopenedNote!!.note.title)
        assertEquals(listOf("Vault"), reopenedNote.labels.map { it.name })
    }

    private fun cleanupDbFiles() {
        DatabaseProvider(context).deleteDatabaseFiles()
        listOf(
            CairnDatabase.NAME,
            "${CairnDatabase.NAME}-wal",
            "${CairnDatabase.NAME}-shm",
            "${CairnDatabase.NAME}-journal",
        ).forEach { name ->
            val path = context.getDatabasePath(name)
            if (path.exists()) path.delete()
        }
        val dbDir = context.getDatabasePath(CairnDatabase.NAME).parentFile
        dbDir?.listFiles()?.filter { it.name.startsWith("migration-test") }?.forEach(File::delete)
    }
}
