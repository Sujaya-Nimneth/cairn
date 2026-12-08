package com.cairn.notes.data.repository

import com.cairn.notes.core.crypto.VaultLockedException

/**
 * Room flows can race a vault lock: the database closes while a collector is
 * still active. Those emissions are expected and should collapse to an empty
 * UI rather than crash the process.
 */
internal fun Throwable.isDatabaseClosed(): Boolean {
    if (this is VaultLockedException) return true
    return generateSequence(this) { it.cause }.any { cause ->
        val message = cause.message ?: return@any false
        message.contains("closed", ignoreCase = true) ||
            message.contains("not open", ignoreCase = true)
    }
}
