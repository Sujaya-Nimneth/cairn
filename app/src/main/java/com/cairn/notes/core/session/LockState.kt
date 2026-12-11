package com.cairn.notes.core.session

sealed interface LockState {
    data object Initializing : LockState
    data object NoVault : LockState
    data object Locked : LockState
    data object Unlocked : LockState
}

enum class VaultError {
    INCORRECT_PASSPHRASE,
    INVALID_VAULT,
    WEAK_PASSPHRASE,
    BIOMETRIC_UNAVAILABLE,
    BIOMETRIC_FAILED,
    STORAGE,
}

sealed interface VaultOutcome {
    data object Success : VaultOutcome
    data class Failure(val error: VaultError) : VaultOutcome
}
