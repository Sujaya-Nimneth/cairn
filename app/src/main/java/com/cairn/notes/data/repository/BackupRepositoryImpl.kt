package com.cairn.notes.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.cairn.notes.data.backup.BackupCodec
import com.cairn.notes.data.backup.BackupDecryptionException
import com.cairn.notes.data.backup.BackupDocument
import com.cairn.notes.data.backup.BackupFormatException
import com.cairn.notes.data.backup.BackupNote
import com.cairn.notes.data.backup.BackupVersionException
import com.cairn.notes.data.backup.MarkdownArchive
import com.cairn.notes.data.local.DatabaseProvider
import com.cairn.notes.data.local.entity.ChecklistItemEntity
import com.cairn.notes.data.local.entity.LabelEntity
import com.cairn.notes.data.local.entity.NoteEntity
import com.cairn.notes.domain.repository.BackupError
import com.cairn.notes.domain.repository.BackupRepository
import com.cairn.notes.domain.repository.ImportResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val databaseProvider: DatabaseProvider,
) : BackupRepository {

    private val noteDao get() = databaseProvider.requireDatabase().noteDao()
    private val labelDao get() = databaseProvider.requireDatabase().labelDao()

    override suspend fun exportEncrypted(uri: Uri, passphrase: CharArray): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val document = buildDocument()
                val encoded = BackupCodec.encrypt(document, passphrase)
                writeText(uri, encoded)
                Result.success(Unit)
            } catch (error: Throwable) {
                Result.failure(error)
            } finally {
                passphrase.fill('\u0000')
            }
        }

    override suspend fun exportJson(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val document = buildDocument()
            writeText(uri, BackupCodec.encodePlaintext(document))
        }
    }

    override suspend fun exportMarkdownZip(uri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val document = buildDocument()
                writeBytes(uri, MarkdownArchive.create(document))
            }
        }

    override suspend fun importBackup(
        uri: Uri,
        passphrase: CharArray?,
    ): ImportResult = withContext(Dispatchers.IO) {
        try {
            val bytes = readBytes(uri)
            val document = when {
                isZip(bytes) -> MarkdownArchive.parse(bytes)
                else -> {
                    val text = bytes.toString(StandardCharsets.UTF_8)
                    if (BackupCodec.looksEncrypted(text)) {
                        if (passphrase == null) {
                            return@withContext ImportResult.Failure(BackupError.DECRYPTION_FAILED)
                        }
                        BackupCodec.decrypt(text, passphrase)
                    } else {
                        BackupCodec.decodePlaintext(text)
                    }
                }
            }
            importDocument(document)
        } catch (error: BackupDecryptionException) {
            ImportResult.Failure(BackupError.DECRYPTION_FAILED)
        } catch (error: BackupVersionException) {
            ImportResult.Failure(BackupError.UNSUPPORTED_VERSION)
        } catch (error: BackupFormatException) {
            ImportResult.Failure(BackupError.INVALID_FORMAT)
        } catch (error: IOException) {
            ImportResult.Failure(BackupError.IO)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Throwable) {
            ImportResult.Failure(BackupError.UNREADABLE)
        } finally {
            passphrase?.fill('\u0000')
        }
    }

    private suspend fun buildDocument(): BackupDocument {
        val notes = noteDao.getAllNotes().map { row ->
            BackupNote(
                id = row.note.id,
                title = row.note.title,
                body = row.note.body,
                type = row.note.type,
                tint = row.note.colorIndex,
                pinned = row.note.isPinned,
                archived = row.note.isArchived,
                trashed = row.note.isTrashed,
                createdAt = row.note.createdAt,
                updatedAt = row.note.updatedAt,
                trashedAt = row.note.trashedAt,
                checklist = row.checklist
                    .sortedBy { it.sortOrder }
                    .mapIndexed { index, item ->
                        com.cairn.notes.data.backup.BackupChecklistItem(
                            text = item.text,
                            checked = item.isChecked,
                            order = index,
                        )
                    },
                labels = row.labels.map { it.name },
            )
        }
        val labels = labelDao.getAll().map { it.name }
        return BackupDocument(notes = notes, labels = labels)
    }

    private suspend fun importDocument(document: BackupDocument): ImportResult {
        var notesImported = 0
        var labelsCreated = 0

        // One transaction for the whole write phase: a failure part-way
        // through leaves the vault exactly as it was.
        databaseProvider.requireDatabase().withTransaction {
            val labelIds = mutableMapOf<String, String>()

            suspend fun resolveLabel(name: String): String? {
                val clean = name.trim().take(MAX_LABEL_LENGTH)
                if (clean.isBlank()) return null
                labelIds[clean.lowercase()]?.let { return it }
                val existing = labelDao.findByName(clean)
                if (existing != null) {
                    labelIds[clean.lowercase()] = existing.id
                    return existing.id
                }
                val entity = LabelEntity(
                    id = UUID.randomUUID().toString(),
                    name = clean,
                    createdAt = System.currentTimeMillis(),
                )
                labelDao.insertIgnore(entity)
                val created = labelDao.findByName(clean) ?: entity
                if (created.id == entity.id) labelsCreated++
                labelIds[clean.lowercase()] = created.id
                return created.id
            }

            document.labels.forEach { resolveLabel(it) }

            document.notes.take(MAX_NOTES).forEach { backup ->
                val title = backup.title.take(MAX_TITLE_LENGTH)
                val body = backup.body.take(MAX_BODY_LENGTH)
                val checklist = backup.checklist
                    .take(MAX_CHECKLIST_ITEMS)
                    .filter { it.text.isNotBlank() }
                if (title.isBlank() && body.isBlank() && checklist.isEmpty()) {
                    return@forEach
                }

                // Preserve a canonical UUID from the backup so re-importing
                // the same file is idempotent; markdown-only archives use
                // file-derived ids, so those get a fresh UUID.
                val noteId = canonicalUuidOrNull(backup.id) ?: UUID.randomUUID().toString()
                val existing = noteDao.getNote(noteId)
                if (existing != null && backup.updatedAt <= existing.note.updatedAt) {
                    // An equal or newer local copy wins; never regress a note.
                    return@forEach
                }

                val now = System.currentTimeMillis()
                val noteLabels = backup.labels
                    .mapNotNull { resolveLabel(it) }
                    .distinct()

                val entity = NoteEntity(
                    id = noteId,
                    title = title,
                    body = body,
                    type = if (backup.type == "CHECKLIST") "CHECKLIST" else "TEXT",
                    colorIndex = backup.tint.coerceIn(0, 9),
                    isPinned = backup.pinned,
                    isArchived = backup.archived,
                    isTrashed = backup.trashed,
                    createdAt = existing?.note?.createdAt ?: backup.createdAt,
                    updatedAt = backup.updatedAt,
                    trashedAt = if (backup.trashed) backup.trashedAt ?: now else null,
                )
                val items = checklist.mapIndexed { index, item ->
                    ChecklistItemEntity(
                        id = UUID.randomUUID().toString(),
                        noteId = noteId,
                        text = item.text.take(MAX_ITEM_LENGTH),
                        isChecked = item.checked,
                        sortOrder = index,
                    )
                }
                noteDao.saveDetails(entity, items, noteLabels)
                notesImported++
            }
        }

        return ImportResult.Success(notes = notesImported, labels = labelsCreated)
    }

    private fun canonicalUuidOrNull(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        val parsed = runCatching { UUID.fromString(value) }.getOrNull() ?: return null
        return parsed.toString().takeIf { it.equals(value, ignoreCase = true) }
    }

    private fun writeText(uri: Uri, text: String) {
        writeBytes(uri, text.toByteArray(StandardCharsets.UTF_8))
    }

    private fun writeBytes(uri: Uri, bytes: ByteArray) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
            output.write(bytes)
            output.flush()
        } ?: throw IOException("Unable to open output stream")
    }

    private fun readBytes(uri: Uri): ByteArray {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open input stream")
        input.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_BACKUP_BYTES) {
                    throw BackupFormatException("Backup file is too large")
                }
                output.write(buffer, 0, read)
            }
            return output.toByteArray()
        }
    }

    private fun isZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte()

    private companion object {
        const val MAX_BACKUP_BYTES = 50 * 1024 * 1024
        const val MAX_NOTES = 10_000
        const val MAX_TITLE_LENGTH = 512
        const val MAX_BODY_LENGTH = 1_000_000
        const val MAX_ITEM_LENGTH = 2_000
        const val MAX_CHECKLIST_ITEMS = 1_000
        const val MAX_LABEL_LENGTH = 64
    }
}
