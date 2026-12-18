package com.cairn.notes.core.crypto

import com.cairn.notes.domain.model.VaultMetadata

/**
 * Vault creation, unlock, and re-wrap. The passphrase-derived KEK only exists
 * inside these calls; the DEK is returned to the caller (and installed in
 * [VaultKeyStore] by the session) and must be zero-filled on lock.
 */
object VaultCrypto {

    const val VERSION = 2
    const val MIN_PASSPHRASE_LENGTH = 8
    const val MAX_ITERATIONS = 5_000_000
    private const val VERSION_V1 = 1

    data class CreatedVault(
        val metadata: VaultMetadata,
        val dek: ByteArray,
    )

    fun create(
        passphrase: CharArray,
        random: SecureRandomSource = DefaultSecureRandomSource(),
        iterations: Int = KeyDerivation.DEFAULT_ITERATIONS,
        now: Long = System.currentTimeMillis(),
    ): CreatedVault {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) {
            "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters"
        }
        require(iterations in KeyDerivation.DEFAULT_ITERATIONS..MAX_ITERATIONS) {
            "KDF iterations must be between ${KeyDerivation.DEFAULT_ITERATIONS} and $MAX_ITERATIONS"
        }

        val dek = random.nextBytes(AesGcmCipher.KEY_BYTES)
        require(dek.size == AesGcmCipher.KEY_BYTES)
        val metadata = wrap(passphrase, dek, random, iterations, now)
        return CreatedVault(metadata, dek)
    }

    /**
     * Unwraps the DEK. Throws [javax.crypto.AEADBadTagException] for a wrong
     * passphrase or tampered metadata.
     */
    fun unlock(passphrase: CharArray, metadata: VaultMetadata): ByteArray {
        validate(metadata)
        val kek = KeyDerivation.deriveKey(
            passphrase = passphrase,
            salt = metadata.salt,
            iterations = metadata.iterations,
        )
        return try {
            val dek = AesGcmCipher.decrypt(kek, metadata.wrappedDek, aadFor(metadata))
            require(dek.size == AesGcmCipher.KEY_BYTES) { "Invalid vault key length" }
            dek
        } finally {
            kek.fill(0)
        }
    }

    fun rewrap(
        passphrase: CharArray,
        dek: ByteArray,
        random: SecureRandomSource = DefaultSecureRandomSource(),
        iterations: Int = KeyDerivation.DEFAULT_ITERATIONS,
        now: Long = System.currentTimeMillis(),
    ): VaultMetadata {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) {
            "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters"
        }
        require(dek.size == AesGcmCipher.KEY_BYTES)
        require(iterations in KeyDerivation.DEFAULT_ITERATIONS..MAX_ITERATIONS) {
            "KDF iterations must be between ${KeyDerivation.DEFAULT_ITERATIONS} and $MAX_ITERATIONS"
        }
        return wrap(passphrase, dek, random, iterations, now)
    }

    fun validate(metadata: VaultMetadata) {
        require(metadata.version == VERSION || metadata.version == VERSION_V1) {
            "Unsupported vault version"
        }
        require(metadata.kdfAlgorithm == KeyDerivation.ALGORITHM) {
            "Unsupported KDF algorithm"
        }
        require(metadata.iterations in KeyDerivation.DEFAULT_ITERATIONS..MAX_ITERATIONS) {
            "KDF iteration count is outside the supported bounds"
        }
        require(metadata.salt.size == KeyDerivation.SALT_BYTES) { "Invalid KDF salt" }
        require(metadata.wrappedDek.size > 1 + AesGcmCipher.IV_BYTES + AesGcmCipher.TAG_BITS / 8) {
            "Wrapped vault key is truncated"
        }
        require(metadata.wrappedDek[0] == AesGcmCipher.BLOB_VERSION) {
            "Unsupported wrapped vault key cipher version"
        }
    }

    private fun wrap(
        passphrase: CharArray,
        dek: ByteArray,
        random: SecureRandomSource,
        iterations: Int,
        now: Long,
    ): VaultMetadata {
        val salt = KeyDerivation.randomSalt(random)
        val kek = KeyDerivation.deriveKey(passphrase, salt, iterations)
        return try {
            VaultMetadata(
                version = VERSION,
                kdfAlgorithm = KeyDerivation.ALGORITHM,
                iterations = iterations,
                salt = salt,
                wrappedDek = AesGcmCipher.encrypt(
                    kek,
                    dek,
                    CryptoAad.vaultKeyV2(
                        version = VERSION,
                        kdfAlgorithm = KeyDerivation.ALGORITHM,
                        iterations = iterations,
                        salt = salt,
                    ),
                ),
                createdAt = now,
            )
        } finally {
            kek.fill(0)
        }
    }

    private fun aadFor(metadata: VaultMetadata): ByteArray = when (metadata.version) {
        VERSION_V1 -> CryptoAad.VAULT_KEY
        VERSION -> CryptoAad.vaultKeyV2(
            version = metadata.version,
            kdfAlgorithm = metadata.kdfAlgorithm,
            iterations = metadata.iterations,
            salt = metadata.salt,
        )
        else -> throw IllegalArgumentException("Unsupported vault version")
    }
}
