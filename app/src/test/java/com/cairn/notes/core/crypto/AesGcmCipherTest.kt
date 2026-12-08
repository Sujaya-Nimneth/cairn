package com.cairn.notes.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import javax.crypto.AEADBadTagException
import java.security.SecureRandom

class AesGcmCipherTest {

    private val random = DefaultSecureRandomSource(SecureRandom())
    private val key = ByteArray(32) { (it + 1).toByte() }
    private val otherKey = ByteArray(32) { (it + 9).toByte() }
    private val aad = CryptoAad.VAULT_KEY
    private val plaintext = "vault secret payload".toByteArray()

    @Test
    fun `encrypt then decrypt round trips`() {
        val blob = AesGcmCipher.encrypt(key, plaintext, aad, random)
        val decrypted = AesGcmCipher.decrypt(key, blob, aad)
        try {
            assertArrayEquals(plaintext, decrypted)
        } finally {
            decrypted.fill(0)
        }
    }

    @Test
    fun `blob carries version and a 96-bit IV`() {
        val blob = AesGcmCipher.encrypt(key, plaintext, aad, random)
        assertEquals(1, blob[0].toInt())
        assertEquals(1 + 12 + plaintext.size + 16, blob.size)
    }

    @Test
    fun `every encryption uses a fresh IV`() {
        val first = AesGcmCipher.encrypt(key, plaintext, aad, random)
        val second = AesGcmCipher.encrypt(key, plaintext, aad, random)
        val firstIv = first.copyOfRange(1, 13)
        val secondIv = second.copyOfRange(1, 13)
        assertFalse(firstIv.contentEquals(secondIv))
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun `tampered ciphertext fails authentication`() {
        val blob = AesGcmCipher.encrypt(key, plaintext, aad, random)
        blob[blob.lastIndex - 1] = (blob[blob.lastIndex - 1].toInt() xor 0x01).toByte()
        assertThrows(AEADBadTagException::class.java) {
            AesGcmCipher.decrypt(key, blob, aad)
        }
    }

    @Test
    fun `tampered IV fails authentication`() {
        val blob = AesGcmCipher.encrypt(key, plaintext, aad, random)
        blob[5] = (blob[5].toInt() xor 0x01).toByte()
        assertThrows(AEADBadTagException::class.java) {
            AesGcmCipher.decrypt(key, blob, aad)
        }
    }

    @Test
    fun `wrong AAD fails authentication`() {
        val blob = AesGcmCipher.encrypt(key, plaintext, aad, random)
        assertThrows(AEADBadTagException::class.java) {
            AesGcmCipher.decrypt(key, blob, CryptoAad.BACKUP)
        }
    }

    @Test
    fun `wrong key fails authentication`() {
        val blob = AesGcmCipher.encrypt(key, plaintext, aad, random)
        assertThrows(AEADBadTagException::class.java) {
            AesGcmCipher.decrypt(otherKey, blob, aad)
        }
    }

    @Test
    fun `truncated blob is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            AesGcmCipher.decrypt(key, ByteArray(10), aad)
        }
    }

    @Test
    fun `unsupported version is rejected`() {
        val blob = AesGcmCipher.encrypt(key, plaintext, aad, random)
        blob[0] = 2
        assertThrows(IllegalArgumentException::class.java) {
            AesGcmCipher.decrypt(key, blob, aad)
        }
    }

    @Test
    fun `non-256-bit keys are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            AesGcmCipher.encrypt(ByteArray(16), plaintext, aad, random)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AesGcmCipher.decrypt(ByteArray(16), ByteArray(64), aad)
        }
    }
}
