package com.cairn.notes.data.repository

import com.cairn.notes.data.backup.BackupChecklistItem
import com.cairn.notes.data.backup.BackupCodec
import com.cairn.notes.data.backup.BackupDecryptionException
import com.cairn.notes.data.backup.BackupDocument
import com.cairn.notes.data.backup.BackupFormatException
import com.cairn.notes.data.backup.BackupFormatMismatchException
import com.cairn.notes.data.backup.BackupLimits
import com.cairn.notes.data.backup.BackupNote
import com.cairn.notes.data.backup.BackupSizeLimitException
import com.cairn.notes.data.backup.BackupValidator
import com.cairn.notes.data.backup.BackupVersionException
import com.cairn.notes.data.backup.MarkdownArchive
import com.cairn.notes.data.local.entity.ChecklistItemEntity
import com.cairn.notes.data.local.entity.LabelEntity
import com.cairn.notes.data.local.entity.NoteEntity
import com.cairn.notes.data.local.entity.NoteWithDetails
import com.cairn.notes.domain.repository.BackupError
import com.cairn.notes.domain.repository.BackupImportMode
import com.cairn.notes.domain.repository.ImportResult
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.UUID

internal interface BackupDatabaseGateway {
    suspend fun <T> inTransaction(block: suspend () -> T): T
    suspend fun getAllNotes(): List<NoteWithDetails>
    suspend fun getAllLabels(): List<LabelEntity>
    suspend fun findLabelByName(name: String): LabelEntity?
    suspend fun insertLabelIgnore(label: LabelEntity): Long
    suspend fun getNote(id: String): NoteWithDetails?
    suspend fun saveNoteDetails(
        note: NoteEntity,
        checklist: List<ChecklistItemEntity>,
        labelIds: List<String>,
    )
}

internal class BackupTransferProcessor(
    private val gateway: BackupDatabaseGateway,
    private val uuidGenerator: () -> String = { UUID.randomUUID().toString() },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    suspend fun exportSnapshot(): BackupDocument = gateway.inTransaction {
        val notes = gateway.getAllNotes().map { row ->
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
                        BackupChecklistItem(
                            text = item.text,
                            checked = item.isChecked,
                            order = index,
                        )
                    },
                labels = row.labels.map { it.name },
            )
        }
        val labels = gateway.getAllLabels().map { it.name }
        BackupDocument(exportedAt = clock(), notes = notes, labels = labels)
    }

    suspend fun buildEncryptedExport(
        passphrase: CharArray,
        limits: BackupLimits = BackupLimits.STANDARD,
    ): String {
        val document = exportSnapshot()
        return BackupCodec.encrypt(document, passphrase, limits = limits)
    }

    suspend fun buildPlaintextJsonExport(
        limits: BackupLimits = BackupLimits.STANDARD,
    ): String {
        val document = exportSnapshot()
        return BackupCodec.encodePlaintext(document, limits = limits)
    }

    suspend fun buildMarkdownZipExport(
        limits: BackupLimits = BackupLimits.STANDARD,
    ): ByteArray {
        val document = exportSnapshot()
        return MarkdownArchive.create(document, limits = limits)
    }

    suspend fun importBytes(
        bytes: ByteArray,
        mode: BackupImportMode,
        passphrase: CharArray?,
        limits: BackupLimits = BackupLimits.STANDARD,
    ): ImportResult {
        return try {
            if (bytes.size > limits.maxEncodedFileBytes) {
                throw BackupSizeLimitException("Backup file exceeds maximum supported size")
            }
            val document = when (mode) {
                BackupImportMode.ENCRYPTED -> {
                    if (isZip(bytes)) {
                        throw BackupFormatMismatchException(
                            "Expected encrypted backup, found ZIP archive",
                        )
                    }
                    if (passphrase == null || passphrase.isEmpty()) {
                        return ImportResult.Failure(BackupError.DECRYPTION_FAILED)
                    }
                    BackupCodec.decrypt(
                        envelopeJson = bytes.toString(StandardCharsets.UTF_8),
                        passphrase = passphrase,
                        limits = limits,
                    )
                }
                BackupImportMode.PLAINTEXT -> {
                    if (isZip(bytes)) {
                        MarkdownArchive.parse(bytes, limits)
                    } else {
                        val text = bytes.toString(StandardCharsets.UTF_8)
                        if (BackupCodec.looksEncrypted(text)) {
                            throw BackupFormatMismatchException(
                                "Selected file is an encrypted backup",
                            )
                        }
                        BackupCodec.decodePlaintext(text, limits)
                    }
                }
            }
            importDocument(document, limits)
        } catch (error: BackupDecryptionException) {
            ImportResult.Failure(BackupError.DECRYPTION_FAILED)
        } catch (error: BackupVersionException) {
            ImportResult.Failure(BackupError.UNSUPPORTED_VERSION)
        } catch (error: BackupSizeLimitException) {
            ImportResult.Failure(BackupError.SIZE_LIMIT_EXCEEDED)
        } catch (error: BackupFormatMismatchException) {
            ImportResult.Failure(BackupError.FORMAT_MISMATCH)
        } catch (error: BackupFormatException) {
            ImportResult.Failure(BackupError.INVALID_FORMAT)
        } catch (error: IOException) {
            ImportResult.Failure(BackupError.IO)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            ImportResult.Failure(BackupError.UNREADABLE)
        }
    }

    private fun isZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte()

    suspend fun importDocument(
        document: BackupDocument,
        limits: BackupLimits = BackupLimits.STANDARD,
    ): ImportResult.Success {
        BackupValidator.validateDocument(document, limits)

        var inserted = 0
        var updated = 0
        var skipped = 0
        var labelsCreated = 0

        // Single transaction for the entire write phase: any error rolls back
        // completely so the destination vault remains untouched.
        gateway.inTransaction {
            val labelIds = mutableMapOf<String, String>()

            suspend fun resolveLabel(name: String): String? {
                val clean = name.trim()
                if (clean.isBlank()) return null
                if (clean.length > limits.maxLabelChars) {
                    throw BackupSizeLimitException("Label exceeds ${limits.maxLabelChars} characters")
                }
                val key = clean.lowercase()
                labelIds[key]?.let { return it }
                val existing = gateway.findLabelByName(clean)
                if (existing != null) {
                    labelIds[key] = existing.id
                    return existing.id
                }
                val entity = LabelEntity(
                    id = uuidGenerator(),
                    name = clean,
                    createdAt = clock(),
                )
                gateway.insertLabelIgnore(entity)
                val created = gateway.findLabelByName(clean) ?: entity
                if (created.id == entity.id) labelsCreated++
                labelIds[key] = created.id
                return created.id
            }

            document.labels.forEach { resolveLabel(it) }

            document.notes.forEach { backup ->
                val title = backup.title
                val body = backup.body
                val checklist = backup.checklist
                    .sortedBy { it.order }
                    .filter { it.text.isNotBlank() }
                if (title.isBlank() && body.isBlank() && checklist.isEmpty()) {
                    skipped++
                    return@forEach
                }

                // Preserve canonical UUID from the backup so re-importing the
                // same file is idempotent; markdown-only archives without UUIDs
                // receive a fresh UUID.
                val noteId = canonicalUuidOrNull(backup.id) ?: uuidGenerator()
                val existing = gateway.getNote(noteId)
                if (existing != null && backup.updatedAt <= existing.note.updatedAt) {
                    skipped++
                    return@forEach
                }

                val now = clock()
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
                        id = uuidGenerator(),
                        noteId = noteId,
                        text = item.text,
                        isChecked = item.isCheckedCompat(),
                        sortOrder = index,
                    )
                }
                gateway.saveNoteDetails(entity, items, noteLabels)
                if (existing == null) inserted++ else updated++
            }
        }

        return ImportResult.Success(
            inserted = inserted,
            updated = updated,
            skipped = skipped,
            labels = labelsCreated,
        )
    }

    private fun BackupChecklistItem.isCheckedCompat(): Boolean = checked

    private fun canonicalUuidOrNull(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        val parsed = runCatching { UUID.fromString(value) }.getOrNull() ?: return null
        return parsed.toString().takeIf { it.equals(value, ignoreCase = true) }
    }
}
