package com.cairn.notes.data.backup

import kotlinx.serialization.Serializable

@Serializable
data class BackupDocument(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val exportedAt: Long = System.currentTimeMillis(),
    val app: String = "Cairn",
    val notes: List<BackupNote> = emptyList(),
    val labels: List<String> = emptyList(),
) {
    companion object {
        const val FORMAT = "cairn"
        const val VERSION = 1
    }
}

@Serializable
data class BackupNote(
    val id: String,
    val title: String,
    val body: String,
    val type: String,
    val tint: Int,
    val pinned: Boolean,
    val archived: Boolean,
    val trashed: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val trashedAt: Long? = null,
    val checklist: List<BackupChecklistItem> = emptyList(),
    val labels: List<String> = emptyList(),
)

@Serializable
data class BackupChecklistItem(
    val text: String,
    val checked: Boolean = false,
    val order: Int = 0,
)

@Serializable
data class EncryptedBackupEnvelope(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val kdf: BackupKdf,
    val cipher: BackupCipher,
    val ciphertext: String,
) {
    companion object {
        const val FORMAT = "cairn-backup"
        const val VERSION = 1
    }
}

@Serializable
data class BackupKdf(
    val algorithm: String,
    val iterations: Int,
    val salt: String,
)

@Serializable
data class BackupCipher(
    val algorithm: String,
    val iv: String,
)
