package com.cairn.notes.core.crypto

import java.security.SecureRandom

/** Injectable randomness so crypto tests can be deterministic when needed. */
fun interface SecureRandomSource {
    fun nextBytes(size: Int): ByteArray
}

class DefaultSecureRandomSource(
    private val random: SecureRandom = SecureRandom(),
) : SecureRandomSource {
    override fun nextBytes(size: Int): ByteArray = ByteArray(size).also(random::nextBytes)
}
