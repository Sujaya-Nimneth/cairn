package com.cairn.notes.core.crypto

import java.io.Closeable

class VaultLockedException : IllegalStateException("Vault is locked")

/**
 * Process-wide holder for the unwrapped DEK.
 *
 * The store keeps its own copy; callers receive copies that they must
 * zero-fill. [clear] overwrites the canonical array and drops the reference.
 */
class VaultKeyStore : Closeable {

    private var key: ByteArray? = null

    @Synchronized
    fun install(dek: ByteArray) {
        require(dek.size == AesGcmCipher.KEY_BYTES) { "DEK must be 256 bits" }
        key?.fill(0)
        key = dek.copyOf()
    }

    @Synchronized
    fun isUnlocked(): Boolean = key != null

    @Synchronized
    fun requireKey(): ByteArray {
        val current = key ?: throw VaultLockedException()
        return current.copyOf()
    }

    /** Copies the key, runs [block], and zero-fills the copy in all cases. */
    @Synchronized
    fun <T> withKey(block: (ByteArray) -> T): T {
        val copy = requireKey()
        return try {
            block(copy)
        } finally {
            copy.fill(0)
        }
    }

    @Synchronized
    fun clear() {
        key?.fill(0)
        key = null
    }

    override fun close() = clear()

    /** Test-only view of the canonical array so zeroization is observable. */
    internal fun canonicalKeyForTest(): ByteArray? = key
}
