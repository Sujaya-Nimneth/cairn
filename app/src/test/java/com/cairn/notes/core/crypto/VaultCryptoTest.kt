package com.cairn.notes.core.crypto

import com.cairn.notes.domain.model.VaultMetadata
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.AEADBadTagException

class VaultCryptoTest {

    private val random = DefaultSecureRandomSource(SecureRandom())
    private val passphrase = "correct horse battery staple".toCharArray()

    @Test
    fun `created vault unlocks to the same DEK`() {
        val created = VaultCrypto.create(passphrase.copyOf(), random)
        try {
            val unlocked = VaultCrypto.unlock(passphrase.copyOf(), created.metadata)
            try {
                assertArrayEquals(created.dek, unlocked)
                assertTrue(created.metadata.salt.size == 32)
                assertTrue(created.metadata.iterations >= 600_000)
                assertEquals(VaultCrypto.VERSION, created.metadata.version)
            } finally {
                unlocked.fill(0)
            }
        } finally {
            created.dek.fill(0)
        }
    }

    @Test
    fun `wrong passphrase fails closed`() {
        val created = VaultCrypto.create(passphrase.copyOf(), random)
        try {
            assertThrows(AEADBadTagException::class.java) {
                VaultCrypto.unlock("wrong passphrase".toCharArray(), created.metadata)
            }
        } finally {
            created.dek.fill(0)
        }
    }

    @Test
    fun `tampered wrapped key fails closed`() {
        val created = VaultCrypto.create(passphrase.copyOf(), random)
        try {
            val tampered = created.metadata.copy(
                wrappedDek = created.metadata.wrappedDek.copyOf().also {
                    it[it.lastIndex - 1] = (it[it.lastIndex - 1].toInt() xor 0x01).toByte()
                },
            )
            assertThrows(AEADBadTagException::class.java) {
                VaultCrypto.unlock(passphrase.copyOf(), tampered)
            }
        } finally {
            created.dek.fill(0)
        }
    }

    @Test
    fun `rewrap changes the passphrase without changing the DEK`() {
        val created = VaultCrypto.create(passphrase.copyOf(), random)
        try {
            val newPassphrase = "a different long passphrase".toCharArray()
            val rewrapped = VaultCrypto.rewrap(newPassphrase.copyOf(), created.dek, random)
            val unlocked = VaultCrypto.unlock(newPassphrase.copyOf(), rewrapped)
            try {
                assertArrayEquals(created.dek, unlocked)
            } finally {
                unlocked.fill(0)
            }
            assertThrows(AEADBadTagException::class.java) {
                VaultCrypto.unlock(passphrase.copyOf(), rewrapped)
            }
        } finally {
            created.dek.fill(0)
        }
    }

    @Test
    fun `version 1 vaults still unlock`() {
        val salt = KeyDerivation.randomSalt(random)
        val kek = KeyDerivation.deriveKey(
            passphrase.copyOf(),
            salt,
            KeyDerivation.DEFAULT_ITERATIONS,
        )
        val dek = random.nextBytes(AesGcmCipher.KEY_BYTES)
        val wrapped = AesGcmCipher.encrypt(kek, dek, CryptoAad.VAULT_KEY, random)
        kek.fill(0)
        try {
            val metadata = VaultMetadata(
                version = 1,
                kdfAlgorithm = KeyDerivation.ALGORITHM,
                iterations = KeyDerivation.DEFAULT_ITERATIONS,
                salt = salt,
                wrappedDek = wrapped,
                createdAt = 0,
            )
            val unlocked = VaultCrypto.unlock(passphrase.copyOf(), metadata)
            try {
                assertArrayEquals(dek, unlocked)
            } finally {
                unlocked.fill(0)
            }
        } finally {
            dek.fill(0)
        }
    }

    @Test
    fun `short passphrases are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            VaultCrypto.create("short".toCharArray(), random)
        }
    }

    @Test
    fun `downgraded iteration counts are rejected`() {
        val created = VaultCrypto.create(passphrase.copyOf(), random)
        try {
            val downgraded = created.metadata.copy(iterations = 1_000)
            assertThrows(IllegalArgumentException::class.java) {
                VaultCrypto.unlock(passphrase.copyOf(), downgraded)
            }
            assertFalse(downgraded.iterations >= KeyDerivation.DEFAULT_ITERATIONS)
        } finally {
            created.dek.fill(0)
        }
    }

    @Test
    fun `excessive iteration counts and unsupported versions are rejected`() {
        val created = VaultCrypto.create(passphrase.copyOf(), random)
        try {
            val excessive = created.metadata.copy(iterations = VaultCrypto.MAX_ITERATIONS + 1)
            assertThrows(IllegalArgumentException::class.java) {
                VaultCrypto.unlock(passphrase.copyOf(), excessive)
            }

            val badVersion = created.metadata.copy(version = 99)
            assertThrows(IllegalArgumentException::class.java) {
                VaultCrypto.unlock(passphrase.copyOf(), badVersion)
            }

            val badBlobVersion = created.metadata.copy(
                wrappedDek = created.metadata.wrappedDek.copyOf().also { it[0] = 9 },
            )
            assertThrows(IllegalArgumentException::class.java) {
                VaultCrypto.unlock(passphrase.copyOf(), badBlobVersion)
            }
        } finally {
            created.dek.fill(0)
        }
    }

    @Test
    fun `salt is unique per vault`() {
        val first = VaultCrypto.create(passphrase.copyOf(), random)
        val second = VaultCrypto.create(passphrase.copyOf(), random)
        try {
            assertFalse(first.metadata.salt.contentEquals(second.metadata.salt))
            assertFalse(first.metadata.wrappedDek.contentEquals(second.metadata.wrappedDek))
        } finally {
            first.dek.fill(0)
            second.dek.fill(0)
        }
    }
}
