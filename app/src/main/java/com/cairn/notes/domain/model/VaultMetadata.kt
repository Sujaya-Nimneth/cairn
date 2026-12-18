package com.cairn.notes.domain.model

/**
 * Non-secret material needed to verify and unwrap the vault key.
 * All byte arrays are ciphertext or public KDF parameters.
 */
data class VaultMetadata(
    val version: Int,
    val kdfAlgorithm: String,
    val iterations: Int,
    val salt: ByteArray,
    val wrappedDek: ByteArray,
    val createdAt: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VaultMetadata) return false
        return version == other.version &&
            kdfAlgorithm == other.kdfAlgorithm &&
            iterations == other.iterations &&
            salt.contentEquals(other.salt) &&
            wrappedDek.contentEquals(other.wrappedDek) &&
            createdAt == other.createdAt
    }

    override fun hashCode(): Int {
        var result = version
        result = 31 * result + kdfAlgorithm.hashCode()
        result = 31 * result + iterations
        result = 31 * result + salt.contentHashCode()
        result = 31 * result + wrappedDek.contentHashCode()
        result = 31 * result + createdAt.hashCode()
        return result
    }
}

/** Biometric-wrapped DEK, protected by an Android Keystore auth-per-use key. */
data class BiometricMetadata(
    val alias: String,
    val iv: ByteArray,
    val wrappedDek: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BiometricMetadata) return false
        return alias == other.alias &&
            iv.contentEquals(other.iv) &&
            wrappedDek.contentEquals(other.wrappedDek)
    }

    override fun hashCode(): Int {
        var result = alias.hashCode()
        result = 31 * result + iv.contentHashCode()
        result = 31 * result + wrappedDek.contentHashCode()
        return result
    }
}

sealed interface VaultMetadataLoadResult {
    data object Missing : VaultMetadataLoadResult
    data class Valid(val metadata: VaultMetadata) : VaultMetadataLoadResult
    data class Incomplete(val reason: String) : VaultMetadataLoadResult
    data class Unreadable(val cause: Throwable) : VaultMetadataLoadResult
}
