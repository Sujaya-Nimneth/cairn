package com.cairn.notes.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultKeyStoreTest {

    private val dek = ByteArray(32) { (it + 3).toByte() }

    @Test
    fun `install makes the key available`() {
        val store = VaultKeyStore()
        store.install(dek)
        assertTrue(store.isUnlocked())
        val copy = store.requireKey()
        try {
            assertArrayEquals(dek, copy)
            assertNotSame(dek, copy)
        } finally {
            copy.fill(0)
        }
    }

    @Test
    fun `clear zeroizes the canonical key and locks`() {
        val store = VaultKeyStore()
        store.install(dek)
        store.clear()

        assertFalse(store.isUnlocked())
        val canonical = store.canonicalKeyForTest()
        // The canonical array is retained (zeroed) only for this assertion;
        // the reference is dropped by clear() in production.
        assertTrue(canonical == null || canonical.all { it == 0.toByte() })
        assertThrows(VaultLockedException::class.java) { store.requireKey() }
    }

    @Test
    fun `withKey wipes the working copy after the block`() {
        val store = VaultKeyStore()
        store.install(dek)
        var captured: ByteArray? = null
        val result = store.withKey { key ->
            captured = key
            assertArrayEquals(dek, key)
            key.size
        }
        assertTrue(result == 32)
        assertTrue(captured!!.all { it == 0.toByte() })
        assertFalse(store.canonicalKeyForTest()!!.all { it == 0.toByte() })
    }

    @Test
    fun `reinstall zeroizes the previous key`() {
        val store = VaultKeyStore()
        store.install(dek)
        val firstCanonical = store.canonicalKeyForTest()!!
        store.install(ByteArray(32) { 9 })
        assertTrue(firstCanonical.all { it == 0.toByte() })
    }

    @Test
    fun `wrong key length is rejected`() {
        val store = VaultKeyStore()
        assertThrows(IllegalArgumentException::class.java) {
            store.install(ByteArray(16))
        }
    }

    @Test
    fun `locked store throws`() {
        val store = VaultKeyStore()
        assertThrows(VaultLockedException::class.java) { store.requireKey() }
        assertThrows(VaultLockedException::class.java) { store.withKey { it.size } }
    }
}
