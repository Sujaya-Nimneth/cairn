package com.cairn.notes.core.crypto

import java.nio.charset.StandardCharsets
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM with a fresh 96-bit IV per operation and caller-supplied AAD.
 *
 * Blob format: version(1) ‖ IV(12) ‖ ciphertext ‖ tag(16). The version byte
 * allows a future algorithm migration; GCM authenticates the ciphertext and
 * AAD, so tampering fails closed.
 */
object AesGcmCipher {

    const val KEY_BYTES = 32
    const val IV_BYTES = 12
    const val TAG_BITS = 128
    internal const val BLOB_VERSION: Byte = 1
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun encrypt(
        key: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray,
        random: SecureRandomSource = DefaultSecureRandomSource(),
    ): ByteArray {
        require(key.size == KEY_BYTES) { "AES-256 requires a 32-byte key" }
        val iv = random.nextBytes(IV_BYTES)
        require(iv.size == IV_BYTES)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(TAG_BITS, iv),
        )
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)

        return ByteArray(1 + IV_BYTES + ciphertext.size).also { blob ->
            blob[0] = BLOB_VERSION
            iv.copyInto(blob, destinationOffset = 1)
            ciphertext.copyInto(blob, destinationOffset = 1 + IV_BYTES)
        }
    }

    fun decrypt(
        key: ByteArray,
        blob: ByteArray,
        aad: ByteArray,
    ): ByteArray {
        require(key.size == KEY_BYTES) { "AES-256 requires a 32-byte key" }
        require(blob.size > 1 + IV_BYTES + TAG_BITS / 8) { "Ciphertext blob is truncated" }
        require(blob[0] == BLOB_VERSION) { "Unsupported ciphertext version" }

        val iv = blob.copyOfRange(1, 1 + IV_BYTES)
        val ciphertext = blob.copyOfRange(1 + IV_BYTES, blob.size)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(TAG_BITS, iv),
        )
        cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    fun encryptString(
        key: ByteArray,
        plaintext: String,
        aad: ByteArray,
        random: SecureRandomSource = DefaultSecureRandomSource(),
    ): ByteArray = encrypt(key, plaintext.toByteArray(StandardCharsets.UTF_8), aad, random)

    fun decryptString(
        key: ByteArray,
        blob: ByteArray,
        aad: ByteArray,
    ): String = decrypt(key, blob, aad).toString(StandardCharsets.UTF_8)
}

object CryptoAad {
    /** Version 1 AAD, kept so existing vaults and backups still open. */
    val VAULT_KEY: ByteArray = "cairn:vault-key:v1".toByteArray(StandardCharsets.UTF_8)
    val BACKUP: ByteArray = "cairn:backup:v1".toByteArray(StandardCharsets.UTF_8)
    val BIOMETRIC: ByteArray = "cairn:biometric:v1".toByteArray(StandardCharsets.UTF_8)

    /**
     * Version 2 binds the KDF parameters to the wrapped vault key. Tampering
     * with the salt, iteration count, or algorithm now fails authentication
     * instead of merely deriving a different key.
     */
    fun vaultKeyV2(
        version: Int,
        kdfAlgorithm: String,
        iterations: Int,
        salt: ByteArray,
    ): ByteArray = "cairn:vault-key:v2|$version|$kdfAlgorithm|$iterations|${base64(salt)}"
        .toByteArray(StandardCharsets.UTF_8)

    /** Version 2 binds the envelope's KDF and cipher metadata to the blob. */
    fun backupV2(
        kdfAlgorithm: String,
        iterations: Int,
        salt: ByteArray,
        cipherAlgorithm: String,
    ): ByteArray =
        "cairn:backup:v2|$kdfAlgorithm|$iterations|${base64(salt)}|$cipherAlgorithm"
            .toByteArray(StandardCharsets.UTF_8)

    private fun base64(bytes: ByteArray): String =
        java.util.Base64.getEncoder().encodeToString(bytes)
}
