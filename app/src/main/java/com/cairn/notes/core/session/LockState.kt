package com.cairn.notes.core.session

enum class VaultStorageError {
    UNREADABLE_STORAGE,
    CORRUPTED_METADATA,
    DATABASE_WITHOUT_METADATA,
}

enum class WipeTarget {
    PREFERENCES,
    BIOMETRIC_KEYS,
    DATABASE,
    CACHE,
    MARKER,
}

sealed interface LockState {
    data object Initializing : LockState
    data object NoVault : LockState
    data object Locked : LockState
    data object Unlocked : LockState
    data object Wiping : LockState
    data class WipeIncomplete(val failedTargets: Set<WipeTarget>) : LockState
    data class StorageError(val reason: VaultStorageError) : LockState
}

enum class VaultError {
    INCORRECT_PASSPHRASE,
    INVALID_VAULT,
    WEAK_PASSPHRASE,
    BIOMETRIC_UNAVAILABLE,
    BIOMETRIC_FAILED,
    STORAGE,
    LOCKED,
}

sealed interface VaultOutcome {
    data object Success : VaultOutcome
    data class Failure(val error: VaultError) : VaultOutcome
}
