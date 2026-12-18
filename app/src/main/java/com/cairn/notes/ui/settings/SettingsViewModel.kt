package com.cairn.notes.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.notes.core.session.VaultError
import com.cairn.notes.core.session.VaultOutcome
import com.cairn.notes.core.session.VaultSession
import com.cairn.notes.domain.model.AppSettings
import com.cairn.notes.domain.model.AutoLockInterval
import com.cairn.notes.domain.model.DarkMode
import com.cairn.notes.domain.model.ThemePreset
import com.cairn.notes.domain.repository.BackupError
import com.cairn.notes.domain.repository.BackupImportMode
import com.cairn.notes.domain.repository.BackupRepository
import com.cairn.notes.domain.repository.ExportResult
import com.cairn.notes.domain.repository.ImportResult
import com.cairn.notes.domain.repository.SettingsRepository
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
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val vaultSession: VaultSession,
    private val backupRepository: BackupRepository,
) : ViewModel() {

    sealed interface Message {
        data object ExportSuccess : Message
        data object ExportTooLarge : Message
        data object ExportFailed : Message
        data class ImportSuccess(
            val inserted: Int,
            val updated: Int,
            val skipped: Int,
            val labels: Int,
        ) : Message
        data object DecryptFailed : Message
        data object FormatMismatch : Message
        data object InvalidBackup : Message
        data object UnsupportedVersion : Message
        data object ImportTooLarge : Message
        data object ImportIo : Message
        data object ImportFailed : Message
        data object FilePickerUnavailable : Message
        data object BiometricFailed : Message
        data object PassphraseChanged : Message
        data object PassphraseTooShort : Message
        data object CurrentPassphraseIncorrect : Message
        data object PassphraseChangeFailed : Message
    }

    data class PendingOversizedImport(
        val uri: Uri,
        val mode: BackupImportMode,
    )

    data class UiState(
        val settings: AppSettings = AppSettings(),
        val biometricSupported: Boolean = false,
        val biometricEnrolled: Boolean = false,
        val working: Boolean = false,
        val message: Message? = null,
        val showWipeDialog: Boolean = false,
        val pendingOversizedImport: PendingOversizedImport? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _state.update { it.copy(settings = settings) }
            }
        }
        refreshBiometric()
    }

    private fun refreshBiometric() {
        _state.update {
            it.copy(
                biometricSupported = vaultSession.biometricSupported(),
                biometricEnrolled = vaultSession.biometricEnrolled(),
            )
        }
    }

    fun setThemePreset(preset: ThemePreset) {
        viewModelScope.launch { settingsRepository.setThemePreset(preset) }
    }

    fun setDarkMode(mode: DarkMode) {
        viewModelScope.launch { settingsRepository.setDarkMode(mode) }
    }

    fun setAutoLock(interval: AutoLockInterval) {
        viewModelScope.launch { settingsRepository.setAutoLock(interval) }
    }

    fun setSecureWindow(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setSecureWindow(enabled) }
    }

    fun prepareBiometricEnrollmentCipher(): Cipher? =
        vaultSession.prepareBiometricEnrollmentCipher()

    fun onBiometricEnrollmentSuccess(cipher: Cipher) {
        viewModelScope.launch {
            val enabled = vaultSession.enableBiometric(cipher)
            refreshBiometric()
            if (!enabled) {
                _state.update { it.copy(message = Message.BiometricFailed) }
            }
        }
    }

    fun onBiometricEnrollmentFailed() {
        // Discard only the staged key; a previously enrolled key stays valid.
        vaultSession.cancelBiometricEnrollment()
        refreshBiometric()
        _state.update { it.copy(message = Message.BiometricFailed) }
    }

    fun onBiometricUnavailable() {
        _state.update { it.copy(message = Message.BiometricFailed) }
    }

    fun disableBiometric() {
        viewModelScope.launch {
            vaultSession.disableBiometric()
            refreshBiometric()
        }
    }

    fun lockNow() {
        vaultSession.lock()
    }

    fun changePassphrase(current: String, new: String) {
        if (_state.value.working) return
        _state.update { it.copy(working = true, message = null) }
        viewModelScope.launch {
            val outcome = vaultSession.changePassphrase(
                currentPassphrase = current.toCharArray(),
                newPassphrase = new.toCharArray(),
            )
            val message = when (outcome) {
                VaultOutcome.Success -> Message.PassphraseChanged
                is VaultOutcome.Failure -> when (outcome.error) {
                    VaultError.INCORRECT_PASSPHRASE -> Message.CurrentPassphraseIncorrect
                    VaultError.WEAK_PASSPHRASE -> Message.PassphraseTooShort
                    else -> Message.PassphraseChangeFailed
                }
            }
            _state.update { it.copy(working = false, message = message) }
        }
    }

    fun beginExternalFlow() {
        vaultSession.beginExternalFlow()
    }

    fun endExternalFlow() {
        vaultSession.endExternalFlow()
    }

    fun onFilePickerUnavailable() {
        vaultSession.endExternalFlow()
        _state.update {
            it.copy(working = false, message = Message.FilePickerUnavailable)
        }
    }

    fun exportEncrypted(uri: Uri, passphrase: String) {
        viewModelScope.launch {
            _state.update { it.copy(working = true, message = null) }
            val result = backupRepository.exportEncrypted(uri, passphrase.toCharArray())
            _state.update { it.copy(working = false, message = result.toMessage()) }
        }
    }

    fun exportJson(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(working = true, message = null) }
            val result = backupRepository.exportJson(uri)
            _state.update { it.copy(working = false, message = result.toMessage()) }
        }
    }

    fun exportMarkdown(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(working = true, message = null) }
            val result = backupRepository.exportMarkdownZip(uri)
            _state.update { it.copy(working = false, message = result.toMessage()) }
        }
    }

    fun importEncrypted(uri: Uri, passphrase: String, allowOversizedRecovery: Boolean = false) {
        viewModelScope.launch {
            _state.update { it.copy(working = true, message = null, pendingOversizedImport = null) }
            val result = backupRepository.importBackup(
                uri = uri,
                mode = BackupImportMode.ENCRYPTED,
                passphrase = passphrase.toCharArray(),
                allowOversizedRecovery = allowOversizedRecovery,
            )
            val oversized = !allowOversizedRecovery &&
                result is ImportResult.Failure &&
                result.error == BackupError.SIZE_LIMIT_EXCEEDED
            _state.update {
                it.copy(
                    working = false,
                    message = result.toMessage(),
                    pendingOversizedImport = if (oversized) {
                        PendingOversizedImport(uri, BackupImportMode.ENCRYPTED)
                    } else {
                        null
                    },
                )
            }
        }
    }

    fun importPlaintext(uri: Uri, allowOversizedRecovery: Boolean = false) {
        viewModelScope.launch {
            _state.update { it.copy(working = true, message = null, pendingOversizedImport = null) }
            val result = backupRepository.importBackup(
                uri = uri,
                mode = BackupImportMode.PLAINTEXT,
                passphrase = null,
                allowOversizedRecovery = allowOversizedRecovery,
            )
            val oversized = !allowOversizedRecovery &&
                result is ImportResult.Failure &&
                result.error == BackupError.SIZE_LIMIT_EXCEEDED
            _state.update {
                it.copy(
                    working = false,
                    message = result.toMessage(),
                    pendingOversizedImport = if (oversized) {
                        PendingOversizedImport(uri, BackupImportMode.PLAINTEXT)
                    } else {
                        null
                    },
                )
            }
        }
    }

    fun confirmOversizedRecovery(passphrase: String?) {
        val pending = _state.value.pendingOversizedImport ?: return
        _state.update { it.copy(pendingOversizedImport = null) }
        when (pending.mode) {
            BackupImportMode.ENCRYPTED ->
                importEncrypted(pending.uri, passphrase.orEmpty(), allowOversizedRecovery = true)
            BackupImportMode.PLAINTEXT ->
                importPlaintext(pending.uri, allowOversizedRecovery = true)
        }
    }

    fun dismissOversizedRecovery() {
        _state.update { it.copy(pendingOversizedImport = null) }
    }

    fun requestWipe() {
        _state.update { it.copy(showWipeDialog = true) }
    }

    fun cancelWipe() {
        _state.update { it.copy(showWipeDialog = false) }
    }

    fun wipe(confirmation: String) {
        if (confirmation != "WIPE") return
        _state.update { it.copy(showWipeDialog = false, working = true, message = null) }
        vaultSession.startWipe()
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun ExportResult.toMessage(): Message = when (this) {
        ExportResult.Success -> Message.ExportSuccess
        is ExportResult.Failure -> when (error) {
            BackupError.SIZE_LIMIT_EXCEEDED -> Message.ExportTooLarge
            else -> Message.ExportFailed
        }
    }

    private fun ImportResult.toMessage(): Message = when (this) {
        is ImportResult.Success -> Message.ImportSuccess(inserted, updated, skipped, labels)
        is ImportResult.Failure -> when (error) {
            BackupError.DECRYPTION_FAILED -> Message.DecryptFailed
            BackupError.FORMAT_MISMATCH -> Message.FormatMismatch
            BackupError.INVALID_FORMAT -> Message.InvalidBackup
            BackupError.UNSUPPORTED_VERSION -> Message.UnsupportedVersion
            BackupError.SIZE_LIMIT_EXCEEDED -> Message.ImportTooLarge
            BackupError.IO -> Message.ImportIo
            BackupError.UNREADABLE -> Message.ImportFailed
        }
    }
}
