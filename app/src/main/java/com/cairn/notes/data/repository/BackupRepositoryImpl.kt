package com.cairn.notes.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.cairn.notes.data.backup.BackupCodec
import com.cairn.notes.data.backup.BackupDecryptionException
import com.cairn.notes.data.backup.BackupFormatException
import com.cairn.notes.data.backup.BackupFormatMismatchException
import com.cairn.notes.data.backup.BackupLimits
import com.cairn.notes.data.backup.BackupSizeLimitException
import com.cairn.notes.data.backup.BackupVersionException
import com.cairn.notes.data.backup.MarkdownArchive
import com.cairn.notes.data.local.DatabaseProvider
import com.cairn.notes.data.local.entity.ChecklistItemEntity
import com.cairn.notes.data.local.entity.LabelEntity
import com.cairn.notes.data.local.entity.NoteEntity
import com.cairn.notes.data.local.entity.NoteWithDetails
import com.cairn.notes.domain.repository.BackupError
import com.cairn.notes.domain.repository.BackupImportMode
import com.cairn.notes.domain.repository.BackupRepository
import com.cairn.notes.domain.repository.ExportResult
import com.cairn.notes.domain.repository.ImportResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupRepositoryImpl @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val databaseProvider: DatabaseProvider,
) : BackupRepository {

    private val gateway = object : BackupDatabaseGateway {
        private val db get() = databaseProvider.requireDatabase()
        private val noteDao get() = db.noteDao()
        private val labelDao get() = db.labelDao()

        override suspend fun <T> inTransaction(block: suspend () -> T): T =
            db.withTransaction { block() }

        override suspend fun getAllNotes(): List<NoteWithDetails> = noteDao.getAllNotes()
        override suspend fun getAllLabels(): List<LabelEntity> = labelDao.getAll()
        override suspend fun findLabelByName(name: String): LabelEntity? = labelDao.findByName(name)
        override suspend fun insertLabelIgnore(label: LabelEntity): Long = labelDao.insertIgnore(label)
        override suspend fun getNote(id: String): NoteWithDetails? = noteDao.getNote(id)
        override suspend fun saveNoteDetails(
            note: NoteEntity,
            checklist: List<ChecklistItemEntity>,
            labelIds: List<String>,
        ) = noteDao.saveDetails(note, checklist, labelIds)
    }

    private val processor = BackupTransferProcessor(gateway)

    override suspend fun exportEncrypted(uri: Uri, passphrase: CharArray): ExportResult =
        withContext(Dispatchers.IO) {
            try {
                // Preflight build and size-limit checks before opening output URI.
                val encoded = processor.buildEncryptedExport(passphrase, BackupLimits.STANDARD)
                writeText(uri, encoded)
                ExportResult.Success
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: BackupSizeLimitException) {
                ExportResult.Failure(BackupError.SIZE_LIMIT_EXCEEDED)
            } catch (error: IOException) {
                ExportResult.Failure(BackupError.IO)
            } catch (error: Throwable) {
                ExportResult.Failure(BackupError.UNREADABLE)
            } finally {
                passphrase.fill('\u0000')
            }
        }

    override suspend fun exportJson(uri: Uri): ExportResult = withContext(Dispatchers.IO) {
        try {
            val encoded = processor.buildPlaintextJsonExport(BackupLimits.STANDARD)
            writeText(uri, encoded)
            ExportResult.Success
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: BackupSizeLimitException) {
            ExportResult.Failure(BackupError.SIZE_LIMIT_EXCEEDED)
        } catch (error: IOException) {
            ExportResult.Failure(BackupError.IO)
        } catch (error: Throwable) {
            ExportResult.Failure(BackupError.UNREADABLE)
        }
    }

    override suspend fun exportMarkdownZip(uri: Uri): ExportResult = withContext(Dispatchers.IO) {
        try {
            val bytes = processor.buildMarkdownZipExport(BackupLimits.STANDARD)
            writeBytes(uri, bytes)
            ExportResult.Success
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: BackupSizeLimitException) {
            ExportResult.Failure(BackupError.SIZE_LIMIT_EXCEEDED)
        } catch (error: IOException) {
            ExportResult.Failure(BackupError.IO)
        } catch (error: Throwable) {
            ExportResult.Failure(BackupError.UNREADABLE)
        }
    }

    override suspend fun importBackup(
        uri: Uri,
        mode: BackupImportMode,
        passphrase: CharArray?,
        allowOversizedRecovery: Boolean,
    ): ImportResult = withContext(Dispatchers.IO) {
        val limits = if (allowOversizedRecovery) {
            BackupLimits.LEGACY_RECOVERY
        } else {
            BackupLimits.STANDARD
        }
        try {
            val bytes = readBytes(uri, limits.maxEncodedFileBytes)
            val document = when (mode) {
                BackupImportMode.ENCRYPTED -> {
                    if (isZip(bytes)) {
                        throw BackupFormatMismatchException("Expected encrypted backup, found ZIP archive")
                    }
                    if (passphrase == null || passphrase.isEmpty()) {
                        return@withContext ImportResult.Failure(BackupError.DECRYPTION_FAILED)
                    }
                    val text = bytes.toString(StandardCharsets.UTF_8)
                    BackupCodec.decrypt(text, passphrase, limits)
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
            processor.importDocument(document, limits)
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
        } finally {
            passphrase?.fill('\u0000')
        }
    }

    private fun writeText(uri: Uri, text: String) {
        writeBytes(uri, text.toByteArray(StandardCharsets.UTF_8))
    }

    private fun writeBytes(uri: Uri, bytes: ByteArray) {
        (context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("Unable to open output stream")).use { output ->
            output.write(bytes)
            output.flush()
        }
    }

    private fun readBytes(uri: Uri, maxBytes: Int): ByteArray {
        (context.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open input stream")).use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    throw BackupSizeLimitException("Backup file exceeds maximum supported size")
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
}
