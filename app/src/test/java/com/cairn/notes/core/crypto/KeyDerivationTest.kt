package com.cairn.notes.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class KeyDerivationTest {

    private val salt = ByteArray(KeyDerivation.SALT_BYTES) { (it + 1).toByte() }
    private val otherSalt = ByteArray(KeyDerivation.SALT_BYTES) { (it + 2).toByte() }
    private val passphrase = "correct horse battery staple".toCharArray()
    private val iterations = 1_000

    @Test
    fun `derivation is deterministic for the same salt and passphrase`() {
        val first = KeyDerivation.deriveKey(passphrase, salt, iterations)
        val second = KeyDerivation.deriveKey(passphrase, salt, iterations)
        try {
            assertArrayEquals(first, second)
            assertEquals(32, first.size)
        } finally {
            first.fill(0)
            second.fill(0)
        }
    }

    @Test
    fun `different salts produce different keys`() {
        val first = KeyDerivation.deriveKey(passphrase, salt, iterations)
        val second = KeyDerivation.deriveKey(passphrase, otherSalt, iterations)
        try {
            assertFalse(first.contentEquals(second))
        } finally {
            first.fill(0)
            second.fill(0)
        }
    }

    @Test
    fun `different passphrases produce different keys`() {
        val first = KeyDerivation.deriveKey(passphrase, salt, iterations)
        val second = KeyDerivation.deriveKey("different passphrase".toCharArray(), salt, iterations)
        try {
            assertFalse(first.contentEquals(second))
        } finally {
            first.fill(0)
            second.fill(0)
        }
    }

    @Test
    fun `production iteration floor is 600000`() {
        assertEquals(600_000, KeyDerivation.DEFAULT_ITERATIONS)
        assertTrue(KeyDerivation.DEFAULT_ITERATIONS >= 600_000)
    }

    @Test
    fun `random salt is 256 bits and unique`() {
        val random = DefaultSecureRandomSource(SecureRandom())
        val first = KeyDerivation.randomSalt(random)
        val second = KeyDerivation.randomSalt(random)
        assertEquals(32, first.size)
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun `empty passphrase is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            KeyDerivation.deriveKey(CharArray(0), salt, iterations)
        }
    }

    @Test
    fun `short salt is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            KeyDerivation.deriveKey(passphrase, ByteArray(8), iterations)
        }
    }

    @Test
    fun `non-positive iteration count is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            KeyDerivation.deriveKey(passphrase, salt, 0)
        }
    }
}
