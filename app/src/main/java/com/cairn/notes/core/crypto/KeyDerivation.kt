package com.cairn.notes.core.crypto

import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PBKDF2-HMAC-SHA256 key derivation.
 *
 * 600,000 iterations is the OWASP 2023 floor for PBKDF2-HMAC-SHA256 and is
 * enforced for production vaults. The KDF is versioned in [VaultMetadata] so an
 * Argon2id migration can be added without changing the on-disk envelope.
 */
object KeyDerivation {

    const val ALGORITHM = "PBKDF2WithHmacSHA256"
    const val DEFAULT_ITERATIONS = 600_000
    const val SALT_BYTES = 32
    const val KEY_BITS = 256

    /**
     * Derives a 32-byte key. The caller owns the returned array and must
     * zero-fill it after use. [PBEKeySpec.clearPassword] clears the internal
     * copy of the passphrase; the caller still owns [passphrase].
     */
    fun deriveKey(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int = DEFAULT_ITERATIONS,
    ): ByteArray {
        require(passphrase.isNotEmpty()) { "Passphrase must not be empty" }
        require(salt.size >= 16) { "Salt must be at least 128 bits" }
        require(iterations > 0) { "Iterations must be positive" }

        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM)
                .generateSecret(spec)
                .encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun randomSalt(random: SecureRandomSource): ByteArray = random.nextBytes(SALT_BYTES)
}
