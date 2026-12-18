package com.cairn.notes.core.session

import kotlinx.coroutines.flow.StateFlow

/**
 * Coordinates pending editor writes with vault lock teardown so the UI can
 * unmount immediately while a bounded flush commits in-flight edits before
 * SQLCipher closes.
 */
interface VaultSaveCoordinator {
    val interruptedSaveNotice: StateFlow<Boolean>
    fun currentUnlockEpoch(): Long?
    fun isSessionEpochActive(expectedUnlockEpoch: Long): Boolean
    fun registerPendingFlush(expectedUnlockEpoch: Long, flush: suspend () -> Boolean): () -> Unit
    fun recordInterruptedSave()
    fun acknowledgeInterruptedSave()
}
