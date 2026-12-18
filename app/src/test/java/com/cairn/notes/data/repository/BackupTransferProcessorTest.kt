package com.cairn.notes.data.repository

import com.cairn.notes.core.crypto.AesGcmCipher
import com.cairn.notes.core.crypto.CryptoAad
import com.cairn.notes.core.crypto.DefaultSecureRandomSource
import com.cairn.notes.core.crypto.KeyDerivation
import com.cairn.notes.data.backup.BackupCipher
import com.cairn.notes.data.backup.BackupCodec
import com.cairn.notes.data.backup.BackupDocument
import com.cairn.notes.data.backup.BackupKdf
import com.cairn.notes.data.backup.BackupLimits
import com.cairn.notes.data.backup.BackupSizeLimitException
import com.cairn.notes.data.backup.EncryptedBackupEnvelope
import com.cairn.notes.data.backup.MarkdownArchive
import com.cairn.notes.data.local.entity.ChecklistItemEntity
import com.cairn.notes.data.local.entity.LabelEntity
import com.cairn.notes.data.local.entity.NoteEntity
import com.cairn.notes.data.local.entity.NoteWithDetails
import com.cairn.notes.domain.repository.BackupError
import com.cairn.notes.domain.repository.BackupImportMode
import com.cairn.notes.domain.repository.ImportResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

class BackupTransferProcessorTest {

    @Test
    fun `encrypted json plaintext json and markdown zip restore all fields without truncation`() =
        runTest {
            val sourceDb = FakeBackupDatabaseGateway()
            val prefix64 = "project-category-shared-prefix-1234567890-abcdefghijklmnopqrstuv"
            assertEquals(64, prefix64.length)
            val labelA = LabelEntity(
                id = UUID.randomUUID().toString(),
                name = "${prefix64}-alpha",
                createdAt = 100L,
            )
            val labelB = LabelEntity(
                id = UUID.randomUUID().toString(),
                name = "${prefix64}-beta-\uD83D\uDD12",
                createdAt = 101L,
            )
            val labelUnused = LabelEntity(
                id = UUID.randomUUID().toString(),
                name = "unused-\u65E5\u672C\u8A9E",
                createdAt = 102L,
            )
            sourceDb.seedLabel(labelA)
            sourceDb.seedLabel(labelB)
            sourceDb.seedLabel(labelUnused)

            val longTitle = "Title \uD83D\uDCDD " + "x".repeat(600)
            val textNote = NoteEntity(
                id = UUID.randomUUID().toString(),
                title = longTitle,
                body = "Body line 1\n- [ ] raw markdown line\nEnd \u2728",
                type = "TEXT",
                colorIndex = 5,
                isPinned = true,
                isArchived = false,
                isTrashed = false,
                createdAt = 1_000L,
                updatedAt = 2_000L,
                trashedAt = null,
            )
            val checklistNote = NoteEntity(
                id = UUID.randomUUID().toString(),
                title = "Checklist",
                body = "",
                type = "CHECKLIST",
                colorIndex = 2,
                isPinned = false,
                isArchived = true,
                isTrashed = true,
                createdAt = 3_000L,
                updatedAt = 4_000L,
                trashedAt = 4_500L,
            )
            val items = listOf(
                ChecklistItemEntity(UUID.randomUUID().toString(), checklistNote.id, "First", false, 0),
                ChecklistItemEntity(UUID.randomUUID().toString(), checklistNote.id, "Second", true, 1),
                ChecklistItemEntity(UUID.randomUUID().toString(), checklistNote.id, "Third", false, 2),
            )
            sourceDb.seedNote(textNote, emptyList(), listOf(labelA.id, labelB.id))
            sourceDb.seedNote(checklistNote, items, listOf(labelB.id))

            val exporter = BackupTransferProcessor(sourceDb)
            val passphrase = "backup-passphrase-strong".toCharArray()
            val encryptedJson = exporter.buildEncryptedExport(passphrase.copyOf())
            val plaintextJson = exporter.buildPlaintextJsonExport()
            val markdownZip = exporter.buildMarkdownZipExport()

            val decodedDocs = listOf(
                BackupCodec.decrypt(encryptedJson, passphrase.copyOf()),
                BackupCodec.decodePlaintext(plaintextJson),
                MarkdownArchive.parse(markdownZip),
            )

            decodedDocs.forEach { doc ->
                val targetDb = FakeBackupDatabaseGateway()
                val importer = BackupTransferProcessor(targetDb)
                val result = importer.importDocument(doc)

                assertEquals(2, result.inserted)
                assertEquals(0, result.updated)
                assertEquals(0, result.skipped)
                assertEquals(3, result.labels)

                val restoredLabels = targetDb.getAllLabels().map { it.name }.toSet()
                assertEquals(
                    setOf(labelA.name, labelB.name, labelUnused.name),
                    restoredLabels,
                )

                val restoredText = targetDb.getNote(textNote.id)!!
                assertEquals(longTitle, restoredText.note.title)
                assertEquals(textNote.body, restoredText.note.body)
                assertEquals("TEXT", restoredText.note.type)
                assertEquals(5, restoredText.note.colorIndex)
                assertTrue(restoredText.note.isPinned)
                assertEquals(false, restoredText.note.isArchived)
                assertEquals(false, restoredText.note.isTrashed)
                assertEquals(1_000L, restoredText.note.createdAt)
                assertEquals(2_000L, restoredText.note.updatedAt)
                assertEquals(
                    setOf(labelA.name, labelB.name),
                    restoredText.labels.map { it.name }.toSet(),
                )

                val restoredChecklist = targetDb.getNote(checklistNote.id)!!
                assertEquals("CHECKLIST", restoredChecklist.note.type)
                assertEquals(2, restoredChecklist.note.colorIndex)
                assertEquals(true, restoredChecklist.note.isArchived)
                assertEquals(true, restoredChecklist.note.isTrashed)
                assertEquals(4_500L, restoredChecklist.note.trashedAt)
                assertEquals(
                    listOf("First" to false, "Second" to true, "Third" to false),
                    restoredChecklist.checklist.sortedBy { it.sortOrder }.map { it.text to it.isChecked },
                )

                // Re-importing the exact same document skips existing notes without duplicating.
                val repeatResult = importer.importDocument(doc)
                assertEquals(0, repeatResult.inserted)
                assertEquals(0, repeatResult.updated)
                assertEquals(2, repeatResult.skipped)
                assertEquals(2, targetDb.getAllNotes().size)
            }
        }

    @Test
    fun `newer local edits survive restore and failed transaction rolls back cleanly`() =
        runTest {
            val db = FakeBackupDatabaseGateway()
            val noteId = UUID.randomUUID().toString()
            db.seedNote(
                NoteEntity(
                    id = noteId,
                    title = "Local newer",
                    body = "Keep this",
                    type = "TEXT",
                    colorIndex = 1,
                    isPinned = false,
                    isArchived = false,
                    isTrashed = false,
                    createdAt = 100L,
                    updatedAt = 5_000L,
                    trashedAt = null,
                ),
                emptyList(),
                emptyList(),
            )

            val olderDoc = BackupDocument(
                notes = listOf(
                    com.cairn.notes.data.backup.BackupNote(
                        id = noteId,
                        title = "Stale backup",
                        body = "Old content",
                        type = "TEXT",
                        tint = 0,
                        pinned = false,
                        archived = false,
                        trashed = false,
                        createdAt = 100L,
                        updatedAt = 4_000L,
                    ),
                ),
            )
            val processor = BackupTransferProcessor(db)
            val firstImport = processor.importDocument(olderDoc)
            assertEquals(0, firstImport.inserted)
            assertEquals(0, firstImport.updated)
            assertEquals(1, firstImport.skipped)
            assertEquals("Local newer", db.getNote(noteId)!!.note.title)

            // Failed write mid-transaction rolls back completely.
            val newId = UUID.randomUUID().toString()
            val twoNoteDoc = BackupDocument(
                notes = listOf(
                    com.cairn.notes.data.backup.BackupNote(
                        id = newId,
                        title = "New note",
                        body = "Body",
                        type = "TEXT",
                        tint = 0,
                        pinned = false,
                        archived = false,
                        trashed = false,
                        createdAt = 6_000L,
                        updatedAt = 6_000L,
                    ),
                    com.cairn.notes.data.backup.BackupNote(
                        id = UUID.randomUUID().toString(),
                        title = "Fails on write",
                        body = "Body",
                        type = "TEXT",
                        tint = 0,
                        pinned = false,
                        archived = false,
                        trashed = false,
                        createdAt = 6_000L,
                        updatedAt = 6_000L,
                    ),
                ),
            )
            db.failOnSaveCount = 2
            var failed = false
            try {
                processor.importDocument(twoNoteDoc)
            } catch (_: IOException) {
                failed = true
            }
            assertTrue(failed)
            assertEquals(1, db.getAllNotes().size)
            assertEquals(null, db.getNote(newId))
        }

    @Test
    fun `legacy recovery allows importing previously generated oversized document`() = runTest {
        val db = FakeBackupDatabaseGateway()
        val processor = BackupTransferProcessor(db)
        val oversizedTitle = "x".repeat(BackupLimits.STANDARD.maxTitleChars + 50)
        val doc = BackupDocument(
            notes = listOf(
                com.cairn.notes.data.backup.BackupNote(
                    id = UUID.randomUUID().toString(),
                    title = oversizedTitle,
                    body = "Recovered",
                    type = "TEXT",
                    tint = 0,
                    pinned = false,
                    archived = false,
                    trashed = false,
                    createdAt = 10L,
                    updatedAt = 20L,
                ),
            ),
        )

        var rejected = false
        try {
            processor.importDocument(doc, BackupLimits.STANDARD)
        } catch (_: BackupSizeLimitException) {
            rejected = true
        }
        assertTrue(rejected)
        assertTrue(db.getAllNotes().isEmpty())

        val recovered = processor.importDocument(doc, BackupLimits.LEGACY_RECOVERY)
        assertEquals(1, recovered.inserted)
        assertEquals(oversizedTitle, db.getAllNotes().single().note.title)
    }

    @Test
    fun `explicit import modes reject mismatched formats invalid json and bad passphrases with zero changes`() =
        runTest {
            val db = FakeBackupDatabaseGateway()
            val processor = BackupTransferProcessor(db)
            val doc = BackupDocument(
                notes = listOf(
                    com.cairn.notes.data.backup.BackupNote(
                        id = UUID.randomUUID().toString(),
                        title = "Fixture note",
                        body = "Content",
                        type = "TEXT",
                        tint = 1,
                        pinned = false,
                        archived = false,
                        trashed = false,
                        createdAt = 100L,
                        updatedAt = 200L,
                    ),
                ),
                labels = listOf("fixture"),
            )
            val passphrase = "strong backup passphrase".toCharArray()
            val encryptedBytes = BackupCodec.encrypt(doc, passphrase.copyOf())
                .toByteArray(StandardCharsets.UTF_8)
            val plaintextBytes = BackupCodec.encodePlaintext(doc)
                .toByteArray(StandardCharsets.UTF_8)
            val zipBytes = MarkdownArchive.create(doc)

            // Mismatched formats fail without touching DB.
            assertEquals(
                ImportResult.Failure(BackupError.FORMAT_MISMATCH),
                processor.importBytes(plaintextBytes, BackupImportMode.ENCRYPTED, passphrase.copyOf()),
            )
            assertEquals(
                ImportResult.Failure(BackupError.FORMAT_MISMATCH),
                processor.importBytes(zipBytes, BackupImportMode.ENCRYPTED, passphrase.copyOf()),
            )
            assertEquals(
                ImportResult.Failure(BackupError.FORMAT_MISMATCH),
                processor.importBytes(encryptedBytes, BackupImportMode.PLAINTEXT, null),
            )
            assertEquals(
                ImportResult.Failure(BackupError.INVALID_FORMAT),
                processor.importBytes("{}".toByteArray(StandardCharsets.UTF_8), BackupImportMode.PLAINTEXT, null),
            )
            assertEquals(
                ImportResult.Failure(BackupError.DECRYPTION_FAILED),
                processor.importBytes(encryptedBytes, BackupImportMode.ENCRYPTED, "wrong pass".toCharArray()),
            )
            assertTrue(db.getAllNotes().isEmpty())
            assertTrue(db.getAllLabels().isEmpty())

            // Genuine v1 encrypted backup restores cleanly under ENCRYPTED mode.
            val json = Json { prettyPrint = true; encodeDefaults = true }
            val random = DefaultSecureRandomSource(SecureRandom())
            val salt = KeyDerivation.randomSalt(random)
            val key = KeyDerivation.deriveKey(passphrase.copyOf(), salt, KeyDerivation.DEFAULT_ITERATIONS)
            val blob = AesGcmCipher.encrypt(key, plaintextBytes, CryptoAad.BACKUP, random)
            key.fill(0)
            val v1Envelope = EncryptedBackupEnvelope(
                version = 1,
                kdf = BackupKdf(
                    algorithm = KeyDerivation.ALGORITHM,
                    iterations = KeyDerivation.DEFAULT_ITERATIONS,
                    salt = Base64.getEncoder().encodeToString(salt),
                ),
                cipher = BackupCipher(
                    algorithm = "AES-256-GCM",
                    iv = Base64.getEncoder().encodeToString(blob.copyOfRange(1, 1 + AesGcmCipher.IV_BYTES)),
                ),
                ciphertext = Base64.getEncoder().encodeToString(blob),
            )
            val v1Bytes = json.encodeToString(EncryptedBackupEnvelope.serializer(), v1Envelope)
                .toByteArray(StandardCharsets.UTF_8)
            val v1Result = processor.importBytes(v1Bytes, BackupImportMode.ENCRYPTED, passphrase.copyOf())
            assertTrue(v1Result is ImportResult.Success && v1Result.inserted == 1)
            assertEquals("Fixture note", db.getAllNotes().single().note.title)
        }

    private class FakeBackupDatabaseGateway : BackupDatabaseGateway {
        private var notes = linkedMapOf<String, NoteEntity>()
        private var checklists = linkedMapOf<String, List<ChecklistItemEntity>>()
        private var noteLabels = linkedMapOf<String, List<String>>()
        private var labels = linkedMapOf<String, LabelEntity>()
        var failOnSaveCount: Int? = null
        private var saveCount = 0

        fun seedLabel(label: LabelEntity) {
            labels[label.id] = label
        }

        fun seedNote(note: NoteEntity, items: List<ChecklistItemEntity>, labelIds: List<String>) {
            notes[note.id] = note
            checklists[note.id] = items
            noteLabels[note.id] = labelIds
        }

        override suspend fun <T> inTransaction(block: suspend () -> T): T {
            val notesSnapshot = LinkedHashMap(notes)
            val checklistsSnapshot = LinkedHashMap(checklists)
            val noteLabelsSnapshot = LinkedHashMap(noteLabels)
            val labelsSnapshot = LinkedHashMap(labels)
            return try {
                block()
            } catch (error: Throwable) {
                notes = notesSnapshot
                checklists = checklistsSnapshot
                noteLabels = noteLabelsSnapshot
                labels = labelsSnapshot
                throw error
            }
        }

        override suspend fun getAllNotes(): List<NoteWithDetails> =
            notes.values.sortedBy { it.createdAt }.map { toDetails(it) }

        override suspend fun getAllLabels(): List<LabelEntity> =
            labels.values.sortedBy { it.name.lowercase() }

        override suspend fun findLabelByName(name: String): LabelEntity? =
            labels.values.firstOrNull { it.name.equals(name, ignoreCase = true) }

        override suspend fun insertLabelIgnore(label: LabelEntity): Long {
            if (findLabelByName(label.name) != null) return -1L
            labels[label.id] = label
            return 1L
        }

        override suspend fun getNote(id: String): NoteWithDetails? =
            notes[id]?.let { toDetails(it) }

        override suspend fun saveNoteDetails(
            note: NoteEntity,
            checklist: List<ChecklistItemEntity>,
            labelIds: List<String>,
        ) {
            saveCount++
            if (failOnSaveCount == saveCount) {
                throw IOException("Simulated write failure")
            }
            notes[note.id] = note
            checklists[note.id] = checklist
            noteLabels[note.id] = labelIds
        }

        private fun toDetails(note: NoteEntity): NoteWithDetails {
            val items = checklists[note.id].orEmpty()
            val noteLabelEntities = noteLabels[note.id].orEmpty().mapNotNull { labels[it] }
            return NoteWithDetails(note = note, checklist = items, labels = noteLabelEntities)
        }
    }
}
