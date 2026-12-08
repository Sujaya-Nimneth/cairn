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
    private const val VERSION: Byte = 1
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
            blob[0] = VERSION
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
        require(blob[0] == VERSION) { "Unsupported ciphertext version" }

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
    val VAULT_KEY: ByteArray = "cairn:vault-key:v1".toByteArray(StandardCharsets.UTF_8)
    val BACKUP: ByteArray = "cairn:backup:v1".toByteArray(StandardCharsets.UTF_8)
    val BIOMETRIC: ByteArray = "cairn:biometric:v1".toByteArray(StandardCharsets.UTF_8)
}
