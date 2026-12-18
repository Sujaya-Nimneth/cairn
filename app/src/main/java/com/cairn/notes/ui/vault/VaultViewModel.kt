package com.cairn.notes.ui.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.notes.core.session.LockState
import com.cairn.notes.core.session.VaultError
import com.cairn.notes.core.session.VaultOutcome
import com.cairn.notes.core.session.VaultSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.crypto.Cipher
import javax.inject.Inject

@HiltViewModel
class VaultViewModel @Inject constructor(
    private val session: VaultSession,
) : ViewModel() {

    enum class ValidationError {
        TOO_SHORT,
        MISMATCH,
    }

    data class UiState(
        val isCreating: Boolean = false,
        val passphrase: String = "",
        val confirmation: String = "",
        val showPassphrase: Boolean = false,
        val loading: Boolean = false,
        val error: VaultError? = null,
        val validationError: ValidationError? = null,
        val biometricEnrolled: Boolean = false,
        val biometricSupported: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var lastLockState: LockState? = null

    init {
        viewModelScope.launch {
            session.state.collect { lock ->
                val returningToAuth = (lock == LockState.Locked || lock == LockState.NoVault) &&
                    lastLockState != lock
                lastLockState = lock
                _state.update { current ->
                    val base = if (returningToAuth) {
                        current.copy(
                            passphrase = "",
                            confirmation = "",
                            showPassphrase = false,
                            loading = false,
                            error = null,
                            validationError = null,
                        )
                    } else {
                        current
                    }
                    base.copy(
                        isCreating = lock == LockState.NoVault,
                        biometricEnrolled = session.biometricEnrolled(),
                        biometricSupported = session.biometricSupported(),
                    )
                }
            }
        }
    }

    fun onPassphraseChange(value: String) {
        _state.update {
            it.copy(passphrase = value, error = null, validationError = null)
        }
    }

    fun onConfirmationChange(value: String) {
        _state.update {
            it.copy(confirmation = value, error = null, validationError = null)
        }
    }

    fun togglePassphraseVisibility() {
        _state.update { it.copy(showPassphrase = !it.showPassphrase) }
    }

    fun submit() {
        val current = _state.value
        if (current.loading) return
        if (current.passphrase.length < 8) {
            _state.update { it.copy(validationError = ValidationError.TOO_SHORT) }
            return
        }
        if (current.isCreating && current.passphrase != current.confirmation) {
            _state.update { it.copy(validationError = ValidationError.MISMATCH) }
            return
        }

        _state.update {
            it.copy(loading = true, error = null, validationError = null)
        }
        viewModelScope.launch {
            val outcome = if (current.isCreating) {
                session.createVault(current.passphrase.toCharArray())
            } else {
                session.unlock(current.passphrase.toCharArray())
            }
            _state.update {
                when (outcome) {
                    VaultOutcome.Success -> it.copy(
                        loading = false,
                        passphrase = "",
                        confirmation = "",
                        showPassphrase = false,
                        error = null,
                        validationError = null,
                    )
                    is VaultOutcome.Failure -> if (outcome.error == VaultError.LOCKED) {
                        it.copy(
                            loading = false,
                            passphrase = "",
                            confirmation = "",
                            showPassphrase = false,
                            error = null,
                            validationError = null,
                        )
                    } else {
                        it.copy(
                            loading = false,
                            error = outcome.error,
                        )
                    }
                }
            }
        }
    }

    fun prepareBiometricCipher(): Cipher? = session.prepareBiometricUnlockCipher()

    fun onBiometricUnavailable() {
        _state.update { it.copy(error = VaultError.BIOMETRIC_UNAVAILABLE) }
        if (session.biometricEnrolled()) {
            viewModelScope.launch {
                session.disableBiometric()
                _state.update { it.copy(biometricEnrolled = false) }
            }
        }
    }

    fun onBiometricFailed() {
        _state.update { it.copy(error = VaultError.BIOMETRIC_FAILED) }
    }

    fun onBiometricSuccess(cipher: Cipher) {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, error = null, validationError = null) }
        viewModelScope.launch {
            val outcome = session.unlockWithBiometric(cipher)
            _state.update {
                when (outcome) {
                    VaultOutcome.Success -> it.copy(
                        loading = false,
                        passphrase = "",
                        confirmation = "",
                        showPassphrase = false,
                        error = null,
                        validationError = null,
                    )
                    is VaultOutcome.Failure -> if (outcome.error == VaultError.LOCKED) {
                        it.copy(
                            loading = false,
                            passphrase = "",
                            confirmation = "",
                            showPassphrase = false,
                            error = null,
                            validationError = null,
                        )
                    } else {
                        it.copy(loading = false, error = outcome.error)
                    }
                }
            }
        }
    }

    fun dismissError() {
        _state.update { it.copy(error = null, validationError = null) }
    }
}
