package com.cairn.notes.data.repository

import android.content.Context
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cairn.notes.data.local.CairnDatabase
import com.cairn.notes.data.local.DatabaseProvider
import com.cairn.notes.data.local.entity.ChecklistItemEntity
import com.cairn.notes.data.local.entity.LabelEntity
import com.cairn.notes.data.local.entity.NoteEntity
import com.cairn.notes.domain.model.NoteTint
import com.cairn.notes.domain.model.NoteType
import com.cairn.notes.domain.repository.BackupError
import com.cairn.notes.domain.repository.BackupImportMode
import com.cairn.notes.domain.repository.ExportResult
import com.cairn.notes.domain.repository.ImportResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64

@RunWith(AndroidJUnit4::class)
class BackupAndLabelsInstrumentedTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val primaryDek = ByteArray(32) { (it + 3).toByte() }
    private val restoreDek = ByteArray(32) { (it + 41).toByte() }

    private lateinit var provider: DatabaseProvider
    private lateinit var backupRepo: BackupRepositoryImpl
    private lateinit var labelsRepo: LabelsRepositoryImpl
    private lateinit var workDir: File

    @Before
    fun setUp() {
        System.loadLibrary("sqlcipher")
        cleanupDb()
        workDir = File(context.cacheDir, "instrumented-backup-test").apply {
            deleteRecursively()
            mkdirs()
        }
        provider = DatabaseProvider(context)
        backupRepo = BackupRepositoryImpl(context, provider)
        labelsRepo = LabelsRepositoryImpl(provider)
    }

    @After
    fun tearDown() {
        provider.close()
        cleanupDb()
        if (::workDir.isInitialized) {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun backupRoundTripsEncryptedJsonPlaintextJsonAndMarkdownZipOnRealSqlCipher() = runBlocking {
        provider.open(primaryDek)
        val longPrefix = "p".repeat(64)
        val labelAlpha = "${longPrefix}-alpha"
        val labelBeta = "${longPrefix}-beta"
        val db = provider.requireDatabase()
        db.labelDao().insertIgnore(LabelEntity(id = "lbl-a", name = labelAlpha, createdAt = 1_000L))
        db.labelDao().insertIgnore(LabelEntity(id = "lbl-b", name = labelBeta, createdAt = 1_001L))

        val textNoteId = "11111111-1111-4111-8111-111111111111"
        val checklistNoteId = "22222222-2222-4222-8222-222222222222"
        val trashedNoteId = "33333333-3333-4333-8333-333333333333"

        val originalNotes = listOf(
            Triple(
                NoteEntity(
                    id = textNoteId,
                    title = "Unicode Title 🔐日本語 — مرحبا",
                    body = "# Heading\n\nBody with emoji ✨ and line breaks.",
                    type = NoteType.TEXT.name,
                    colorIndex = NoteTint.TEAL.index,
                    isPinned = true,
                    isArchived = false,
                    isTrashed = false,
                    createdAt = 10_000L,
                    updatedAt = 20_000L,
                    trashedAt = null,
                ),
                emptyList(),
                listOf("lbl-a", "lbl-b"),
            ),
            Triple(
                NoteEntity(
                    id = checklistNoteId,
                    title = "Packing list",
                    body = "",
                    type = NoteType.CHECKLIST.name,
                    colorIndex = NoteTint.GREEN.index,
                    isPinned = false,
                    isArchived = true,
                    isTrashed = false,
                    createdAt = 11_000L,
                    updatedAt = 21_000L,
                    trashedAt = null,
                ),
                listOf(
                    ChecklistItemEntity("i-1", checklistNoteId, "Passport", isChecked = false, sortOrder = 0),
                    ChecklistItemEntity("i-2", checklistNoteId, "Charger", isChecked = true, sortOrder = 1),
                    ChecklistItemEntity("i-3", checklistNoteId, "Keys", isChecked = false, sortOrder = 2),
                ),
                listOf("lbl-b"),
            ),
            Triple(
                NoteEntity(
                    id = trashedNoteId,
                    title = "Old receipt",
                    body = "To discard later",
                    type = NoteType.TEXT.name,
                    colorIndex = NoteTint.RED.index,
                    isPinned = false,
                    isArchived = false,
                    isTrashed = true,
                    createdAt = 12_000L,
                    updatedAt = 22_000L,
                    trashedAt = 22_500L,
                ),
                emptyList(),
                emptyList(),
            ),
        )
        originalNotes.forEach { (note, items, lblIds) ->
            db.noteDao().saveDetails(note, items, lblIds)
        }

        val encFile = File(workDir, "vault.cairn")
        val jsonFile = File(workDir, "vault.json")
        val zipFile = File(workDir, "vault.zip")

        assertEquals(ExportResult.Success, backupRepo.exportEncrypted(Uri.fromFile(encFile), "strong-pass".toCharArray()))
        assertEquals(ExportResult.Success, backupRepo.exportJson(Uri.fromFile(jsonFile)))
        assertEquals(ExportResult.Success, backupRepo.exportMarkdownZip(Uri.fromFile(zipFile)))

        // Reset DB cleanly and import each export format into an empty vault.
        suspend fun resetAndOpenEmpty() {
            provider.close()
            cleanupDb()
            provider.open(restoreDek)
            assertEquals(0, provider.requireDatabase().noteDao().getAllNotes().size)
        }

        fun assertVaultRestored() = runBlocking {
            val restored = provider.requireDatabase().noteDao().getAllNotes().associateBy { it.note.id }
            assertEquals(3, restored.size)
            assertEquals(listOf(labelAlpha, labelBeta), provider.requireDatabase().labelDao().getAll().map { it.name }.sorted())

            val text = restored.getValue(textNoteId)
            assertEquals("Unicode Title 🔐日本語 — مرحبا", text.note.title)
            assertEquals("# Heading\n\nBody with emoji ✨ and line breaks.", text.note.body)
            assertEquals(NoteTint.TEAL.index, text.note.colorIndex)
            assertTrue(text.note.isPinned)
            assertFalse(text.note.isArchived)
            assertFalse(text.note.isTrashed)
            assertEquals(10_000L, text.note.createdAt)
            assertEquals(20_000L, text.note.updatedAt)
            assertEquals(setOf(labelAlpha, labelBeta), text.labels.map { it.name }.toSet())

            val checklist = restored.getValue(checklistNoteId)
            assertEquals(NoteType.CHECKLIST.name, checklist.note.type)
            assertEquals(NoteTint.GREEN.index, checklist.note.colorIndex)
            assertTrue(checklist.note.isArchived)
            assertEquals(
                listOf("Passport" to false, "Charger" to true, "Keys" to false),
                checklist.checklist.sortedBy { it.sortOrder }.map { it.text to it.isChecked },
            )
            assertEquals(listOf(labelBeta), checklist.labels.map { it.name })

            val trashed = restored.getValue(trashedNoteId)
            assertTrue(trashed.note.isTrashed)
            assertEquals(22_500L, trashed.note.trashedAt)
            assertEquals(NoteTint.RED.index, trashed.note.colorIndex)
        }

        resetAndOpenEmpty()
        assertEquals(
            ImportResult.Success(inserted = 3, updated = 0, skipped = 0, labels = 2),
            backupRepo.importBackup(Uri.fromFile(encFile), BackupImportMode.ENCRYPTED, "strong-pass".toCharArray()),
        )
        assertVaultRestored()

        resetAndOpenEmpty()
        assertEquals(
            ImportResult.Success(inserted = 3, updated = 0, skipped = 0, labels = 2),
            backupRepo.importBackup(Uri.fromFile(jsonFile), BackupImportMode.PLAINTEXT, passphrase = null),
        )
        assertVaultRestored()

        resetAndOpenEmpty()
        assertEquals(
            ImportResult.Success(inserted = 3, updated = 0, skipped = 0, labels = 2),
            backupRepo.importBackup(Uri.fromFile(zipFile), BackupImportMode.PLAINTEXT, passphrase = null),
        )
        assertVaultRestored()
    }

    @Test
    fun invalidOrTamperedImportLeavesDestinationVaultUnchanged() = runBlocking {
        provider.open(primaryDek)
        val db = provider.requireDatabase()
        db.labelDao().insertIgnore(LabelEntity(id = "l-existing", name = "Existing", createdAt = 500L))
        db.noteDao().saveDetails(
            note = NoteEntity(
                id = "n-existing",
                title = "Existing note",
                body = "Original intact content",
                type = NoteType.TEXT.name,
                colorIndex = 0,
                isPinned = false,
                isArchived = false,
                isTrashed = false,
                createdAt = 500L,
                updatedAt = 900L,
                trashedAt = null,
            ),
            checklist = emptyList(),
            labelIds = listOf("l-existing"),
        )

        val encFile = File(workDir, "valid.cairn")
        val jsonFile = File(workDir, "plain.json")
        assertEquals(ExportResult.Success, backupRepo.exportEncrypted(Uri.fromFile(encFile), "secret-pass".toCharArray()))
        assertEquals(ExportResult.Success, backupRepo.exportJson(Uri.fromFile(jsonFile)))

        // Tamper with a ciphertext byte inside the encrypted envelope while keeping valid Base64.
        val envelope = JSONObject(encFile.readText(StandardCharsets.UTF_8))
        val cipherBytes = Base64.getDecoder().decode(envelope.getString("ciphertext"))
        cipherBytes[cipherBytes.lastIndex] = (cipherBytes[cipherBytes.lastIndex].toInt() xor 0xFF).toByte()
        envelope.put("ciphertext", Base64.getEncoder().encodeToString(cipherBytes))
        val tamperedFile = File(workDir, "tampered.cairn").apply {
            writeText(envelope.toString(), StandardCharsets.UTF_8)
        }

        val emptyJsonFile = File(workDir, "empty-object.json").apply {
            writeText("{}", StandardCharsets.UTF_8)
        }

        // Plaintext JSON rejected when encrypted import mode is chosen.
        assertEquals(
            ImportResult.Failure(BackupError.FORMAT_MISMATCH),
            backupRepo.importBackup(Uri.fromFile(jsonFile), BackupImportMode.ENCRYPTED, "secret-pass".toCharArray()),
        )

        // Wrong password and tampered ciphertext rejected without mutating destination rows.
        assertEquals(
            ImportResult.Failure(BackupError.DECRYPTION_FAILED),
            backupRepo.importBackup(Uri.fromFile(encFile), BackupImportMode.ENCRYPTED, "wrong-pass".toCharArray()),
        )
        assertEquals(
            ImportResult.Failure(BackupError.DECRYPTION_FAILED),
            backupRepo.importBackup(Uri.fromFile(tamperedFile), BackupImportMode.ENCRYPTED, "secret-pass".toCharArray()),
        )

        // Empty JSON object rejected structurally.
        assertEquals(
            ImportResult.Failure(BackupError.INVALID_FORMAT),
            backupRepo.importBackup(Uri.fromFile(emptyJsonFile), BackupImportMode.PLAINTEXT, passphrase = null),
        )

        val notes = db.noteDao().getAllNotes()
        assertEquals(1, notes.size)
        assertEquals("Original intact content", notes.single().note.body)
        assertEquals(listOf("Existing"), db.labelDao().getAll().map { it.name })
    }

    @Test
    fun unavailableSafOrMissingDocumentUriReturnsActionableFailure() = runBlocking {
        provider.open(primaryDek)

        val missingAuthorityUri = Uri.parse("content://com.cairn.notes.unavailable.provider/doc/1")
        assertEquals(
            ExportResult.Failure(BackupError.IO),
            backupRepo.exportEncrypted(missingAuthorityUri, "secret-pass".toCharArray()),
        )

        val missingFileUri = Uri.fromFile(File(workDir, "does-not-exist.cairn"))
        assertEquals(
            ImportResult.Failure(BackupError.IO),
            backupRepo.importBackup(missingFileUri, BackupImportMode.ENCRYPTED, "secret-pass".toCharArray()),
        )
    }

    @Test
    fun concurrentDuplicateLabelCreationAndRenameAreAtomic() = runBlocking {
        provider.open(primaryDek)

        val created = coroutineScope {
            (0 until 12).map { index ->
                async(Dispatchers.IO) {
                    val candidate = if (index % 2 == 0) "Project Alpha" else "project alpha"
                    labelsRepo.create(candidate)
                }
            }.awaitAll()
        }

        val successes = created.filterNotNull()
        assertEquals("Only one concurrent duplicate label insert should succeed", 1, successes.size)
        assertEquals(1, labelsRepo.all().size)

        val second = labelsRepo.create("Second Label")
        assertNotNull(second)
        assertFalse(labelsRepo.rename(second!!.id, "PROJECT ALPHA"))
        assertEquals(2, labelsRepo.all().size)
    }

    private fun cleanupDb() {
        DatabaseProvider(context).deleteDatabaseFiles()
        listOf(
            CairnDatabase.NAME,
            "${CairnDatabase.NAME}-wal",
            "${CairnDatabase.NAME}-shm",
            "${CairnDatabase.NAME}-journal",
        ).forEach { name ->
            val file = context.getDatabasePath(name)
            if (file.exists()) file.delete()
        }
    }
}
