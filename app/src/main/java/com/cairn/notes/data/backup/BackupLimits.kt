package com.cairn.notes.data.backup

class BackupSizeLimitException(message: String) : Exception(message)
class BackupFormatMismatchException(message: String) : Exception(message)

/**
 * Shared resource bounds enforced identically on export and import.
 */
data class BackupLimits(
    val maxNotes: Int,
    val maxArchiveOverheadEntries: Int,
    val maxTotalLabels: Int,
    val maxLabelsPerNote: Int,
    val maxTitleChars: Int,
    val maxBodyChars: Int,
    val maxChecklistItems: Int,
    val maxChecklistItemChars: Int,
    val maxLabelChars: Int,
    val maxPlaintextJsonBytes: Int,
    val maxEncodedFileBytes: Int,
    val maxArchiveManifestBytes: Int,
    val maxArchiveEntryBytes: Int,
    val maxArchiveDecompressedBytes: Int,
) {
    val maxArchiveEntries: Int get() = maxNotes + maxArchiveOverheadEntries

    companion object {
        val STANDARD = BackupLimits(
            maxNotes = 10_000,
            maxArchiveOverheadEntries = 2,
            maxTotalLabels = 10_000,
            maxLabelsPerNote = 256,
            maxTitleChars = 4_096,
            maxBodyChars = 1_000_000,
            maxChecklistItems = 1_000,
            maxChecklistItemChars = 4_096,
            maxLabelChars = 256,
            maxPlaintextJsonBytes = 32 * 1024 * 1024,
            maxEncodedFileBytes = 50 * 1024 * 1024,
            maxArchiveManifestBytes = 32 * 1024 * 1024,
            maxArchiveEntryBytes = 8 * 1024 * 1024,
            maxArchiveDecompressedBytes = 64 * 1024 * 1024,
        )

        /**
         * Bounded recovery path for archives generated before strict export
         * preflight limits existed.
         */
        val LEGACY_RECOVERY = BackupLimits(
            maxNotes = 50_000,
            maxArchiveOverheadEntries = 2,
            maxTotalLabels = 50_000,
            maxLabelsPerNote = 1_000,
            maxTitleChars = 32_768,
            maxBodyChars = 4_000_000,
            maxChecklistItems = 5_000,
            maxChecklistItemChars = 16_384,
            maxLabelChars = 1_024,
            maxPlaintextJsonBytes = 64 * 1024 * 1024,
            maxEncodedFileBytes = 100 * 1024 * 1024,
            maxArchiveManifestBytes = 64 * 1024 * 1024,
            maxArchiveEntryBytes = 16 * 1024 * 1024,
            maxArchiveDecompressedBytes = 128 * 1024 * 1024,
        )
    }
}

object BackupValidator {

    fun validateDocument(
        document: BackupDocument,
        limits: BackupLimits = BackupLimits.STANDARD,
    ) {
        if (document.notes.size > limits.maxNotes) {
            throw BackupSizeLimitException(
                "Backup has ${document.notes.size} notes; maximum supported is ${limits.maxNotes}",
            )
        }

        val distinctLabels = linkedSetOf<String>()
        document.labels.forEach { raw ->
            val trimmed = raw.trim()
            if (trimmed.length > limits.maxLabelChars) {
                throw BackupSizeLimitException(
                    "Label exceeds ${limits.maxLabelChars} characters",
                )
            }
            if (trimmed.isNotEmpty()) {
                distinctLabels += trimmed.lowercase()
            }
        }

        document.notes.forEach { note ->
            if (note.title.length > limits.maxTitleChars) {
                throw BackupSizeLimitException(
                    "Note title exceeds ${limits.maxTitleChars} characters",
                )
            }
            if (note.body.length > limits.maxBodyChars) {
                throw BackupSizeLimitException(
                    "Note body exceeds ${limits.maxBodyChars} characters",
                )
            }
            if (note.checklist.size > limits.maxChecklistItems) {
                throw BackupSizeLimitException(
                    "Checklist exceeds ${limits.maxChecklistItems} items",
                )
            }
            note.checklist.forEach { item ->
                if (item.text.length > limits.maxChecklistItemChars) {
                    throw BackupSizeLimitException(
                        "Checklist item exceeds ${limits.maxChecklistItemChars} characters",
                    )
                }
            }
            if (note.labels.size > limits.maxLabelsPerNote) {
                throw BackupSizeLimitException(
                    "Note exceeds ${limits.maxLabelsPerNote} labels",
                )
            }
            note.labels.forEach { raw ->
                val trimmed = raw.trim()
                if (trimmed.length > limits.maxLabelChars) {
                    throw BackupSizeLimitException(
                        "Label exceeds ${limits.maxLabelChars} characters",
                    )
                }
                if (trimmed.isNotEmpty()) {
                    distinctLabels += trimmed.lowercase()
                }
            }
        }

        if (distinctLabels.size > limits.maxTotalLabels) {
            throw BackupSizeLimitException(
                "Backup has ${distinctLabels.size} labels; maximum supported is ${limits.maxTotalLabels}",
            )
        }
    }
}
