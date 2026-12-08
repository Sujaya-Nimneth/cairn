package com.cairn.notes.core.session

import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyPermanentlyInvalidatedException
import com.cairn.notes.core.crypto.AesGcmCipher
import com.cairn.notes.core.crypto.BiometricVaultKey
import com.cairn.notes.core.crypto.VaultCrypto
import com.cairn.notes.core.crypto.VaultKeyStore
import com.cairn.notes.data.local.CairnDatabase
import com.cairn.notes.data.local.DatabaseProvider
import com.cairn.notes.domain.model.AppSettings
import com.cairn.notes.domain.model.AutoLockInterval
import com.cairn.notes.domain.model.BiometricMetadata
import com.cairn.notes.domain.model.VaultMetadata
import com.cairn.notes.domain.repository.SettingsRepository
import com.cairn.notes.domain.repository.VaultMetadataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-wide vault state machine. Owns the only path that opens the
 * SQLCipher database and the only path that clears key material.
 */
@Singleton
class VaultSession @Inject constructor(
    @ApplicationContext private val context: Context,
    private val metadataStore: VaultMetadataStore,
    private val settingsRepository: SettingsRepository,
    private val databaseProvider: DatabaseProvider,
    private val keyStore: VaultKeyStore,
    private val biometricVaultKey: BiometricVaultKey,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow<LockState>(LockState.Initializing)
    val state: StateFlow<LockState> = _state.asStateFlow()

    @Volatile
    private var currentSettings = AppSettings()

    private var autoLockJob: Job? = null
    private var backgroundedAt: Long? = null
    private var lastMetadata: VaultMetadata? = null
    private var biometricMetadata: BiometricMetadata? = null

    @Volatile
    private var externalFlowDepth = 0
    private var externalFlowTimeoutJob: Job? = null

    init {
        scope.launch {
            settingsRepository.settings
                .catch { emit(AppSettings()) }
                .collect { currentSettings = it }
        }
    }

    suspend fun initialize() {
        if (_state.value != LockState.Initializing) return
        val metadata = runCatching { metadataStore.loadVaultMetadata() }.getOrNull()
        lastMetadata = metadata

        val storedBiometric = runCatching { metadataStore.loadBiometricMetadata() }.getOrNull()
        biometricMetadata = if (storedBiometric != null && biometricVaultKey.hasKey()) {
            storedBiometric
        } else {
            if (storedBiometric != null) {
                runCatching { metadataStore.clearBiometricMetadata() }
            }
            null
        }

        _state.value = if (metadata == null) LockState.NoVault else LockState.Locked
    }

    suspend fun createVault(passphrase: CharArray): VaultOutcome = withContext(Dispatchers.Default) {
        try {
            val created = try {
                VaultCrypto.create(passphrase)
            } catch (error: IllegalArgumentException) {
                return@withContext VaultOutcome.Failure(VaultError.INVALID_VAULT)
            }
            try {
                metadataStore.saveVaultMetadata(created.metadata)
                openWithDek(created.dek)
                lastMetadata = created.metadata
                biometricMetadata = null
                VaultOutcome.Success
            } catch (error: Throwable) {
                VaultOutcome.Failure(VaultError.STORAGE)
            } finally {
                created.dek.fill(0)
            }
        } finally {
            passphrase.fill('\u0000')
        }
    }

    suspend fun unlock(passphrase: CharArray): VaultOutcome = withContext(Dispatchers.Default) {
        try {
            val metadata = lastMetadata
                ?: runCatching { metadataStore.loadVaultMetadata() }.getOrNull()
                ?: return@withContext VaultOutcome.Failure(VaultError.INVALID_VAULT)
            val dek = try {
                VaultCrypto.unlock(passphrase, metadata)
            } catch (error: GeneralSecurityException) {
                return@withContext VaultOutcome.Failure(VaultError.INCORRECT_PASSPHRASE)
            } catch (error: IllegalArgumentException) {
                return@withContext VaultOutcome.Failure(VaultError.INVALID_VAULT)
            }
            try {
                openWithDek(dek)
                lastMetadata = metadata
                VaultOutcome.Success
            } catch (error: Throwable) {
                VaultOutcome.Failure(VaultError.STORAGE)
            } finally {
                dek.fill(0)
            }
        } finally {
            passphrase.fill('\u0000')
        }
    }

    fun lock() {
        if (_state.value != LockState.Unlocked) return
        // Remove the unlocked UI before closing the database so no screen
        // initiates new queries during the teardown.
        _state.value = if (lastMetadata != null) LockState.Locked else LockState.NoVault
        lockInternal()
    }

    /**
     * Keeps the vault unlocked while the user is in a system-owned surface
     * (SAF picker, biometric prompt). A hard timeout prevents an indefinite
     * unlock if the flow never returns.
     */
    @Synchronized
    fun beginExternalFlow() {
        externalFlowDepth++
        autoLockJob?.cancel()
        autoLockJob = null
        externalFlowTimeoutJob?.cancel()
        externalFlowTimeoutJob = scope.launch {
            delay(EXTERNAL_FLOW_TIMEOUT_MS)
            val shouldLock = synchronized(this@VaultSession) {
                if (externalFlowDepth > 0) {
                    externalFlowDepth = 0
                    true
                } else {
                    false
                }
            }
            if (shouldLock) lock()
        }
    }

    @Synchronized
    fun endExternalFlow() {
        externalFlowDepth = (externalFlowDepth - 1).coerceAtLeast(0)
        if (externalFlowDepth == 0) {
            externalFlowTimeoutJob?.cancel()
            externalFlowTimeoutJob = null
            backgroundedAt = null
            autoLockJob?.cancel()
            autoLockJob = null
        }
    }

    fun onAppBackgrounded() {
        if (_state.value != LockState.Unlocked) return
        if (externalFlowDepth > 0) return
        backgroundedAt = SystemClock.elapsedRealtime()
        val interval = currentSettings.autoLock
        if (interval == AutoLockInterval.IMMEDIATELY) {
            lock()
            return
        }
        autoLockJob?.cancel()
        autoLockJob = scope.launch {
            delay(interval.millis)
            if (_state.value == LockState.Unlocked &&
                AutoLockPolicy.shouldLock(interval, backgroundedAt, SystemClock.elapsedRealtime())
            ) {
                lock()
            }
        }
    }

    fun onAppForegrounded() {
        if (_state.value != LockState.Unlocked) return
        if (externalFlowDepth > 0) return
        autoLockJob?.cancel()
        autoLockJob = null
        val since = backgroundedAt
        backgroundedAt = null
        if (AutoLockPolicy.shouldLock(
                interval = currentSettings.autoLock,
                backgroundedAt = since,
                now = SystemClock.elapsedRealtime(),
            )
        ) {
            lock()
        }
    }

    fun onScreenOff() {
        if (_state.value == LockState.Unlocked) lock()
    }

    fun biometricSupported(): Boolean = BiometricVaultKey.canAuthenticate(context)

    fun biometricEnrolled(): Boolean = biometricMetadata != null && biometricVaultKey.hasKey()

    /**
     * Creates a fresh auth-per-use Keystore key and returns the encrypt cipher
     * to hand to BiometricPrompt. Re-enrolling invalidates any previous key.
     */
    fun prepareBiometricEnrollmentCipher(): Cipher? = try {
        biometricVaultKey.createKey()
        biometricVaultKey.prepareEncryptCipher()
    } catch (error: GeneralSecurityException) {
        null
    }

    fun prepareBiometricUnlockCipher(): Cipher? {
        val metadata = biometricMetadata ?: return null
        return try {
            biometricVaultKey.prepareDecryptCipher(metadata.iv)
        } catch (error: KeyPermanentlyInvalidatedException) {
            null
        } catch (error: GeneralSecurityException) {
            null
        } catch (error: IllegalStateException) {
            null
        }
    }

    suspend fun enableBiometric(cipher: Cipher): Boolean = withContext(Dispatchers.Default) {
        if (_state.value != LockState.Unlocked) return@withContext false
        try {
            val wrapped = keyStore.withKey { dek ->
                biometricVaultKey.wrapDek(cipher, dek)
            }
            metadataStore.saveBiometricMetadata(wrapped)
            biometricMetadata = wrapped
            settingsRepository.setBiometricEnabled(true)
            true
        } catch (error: Throwable) {
            runCatching { biometricVaultKey.deleteKey() }
            false
        }
    }

    suspend fun unlockWithBiometric(cipher: Cipher): VaultOutcome = withContext(Dispatchers.Default) {
        val metadata = biometricMetadata
            ?: return@withContext VaultOutcome.Failure(VaultError.BIOMETRIC_UNAVAILABLE)
        val dek = try {
            biometricVaultKey.unwrapDek(cipher, metadata)
        } catch (error: Throwable) {
            return@withContext VaultOutcome.Failure(VaultError.BIOMETRIC_FAILED)
        }
        try {
            openWithDek(dek)
            VaultOutcome.Success
        } catch (error: Throwable) {
            VaultOutcome.Failure(VaultError.STORAGE)
        } finally {
            dek.fill(0)
        }
    }

    suspend fun disableBiometric() = withContext(Dispatchers.IO) {
        runCatching { biometricVaultKey.deleteKey() }
        runCatching { metadataStore.clearBiometricMetadata() }
        biometricMetadata = null
        runCatching { settingsRepository.setBiometricEnabled(false) }
    }

    suspend fun wipeAllData(): Boolean = withContext(Dispatchers.IO) {
        lockInternal()
        val metadataCleared = runCatching { metadataStore.clearAll() }.isSuccess
        runCatching { biometricVaultKey.deleteKey() }
        deleteDatabaseFiles()
        runCatching { context.cacheDir?.deleteRecursively() }
        lastMetadata = null
        biometricMetadata = null
        if (metadataCleared) {
            _state.value = LockState.NoVault
            true
        } else {
            // The database is closed and keys are gone, so do not leave the
            // UI in an unlocked state with no usable vault.
            _state.value = LockState.Locked
            false
        }
    }

    private suspend fun openWithDek(dek: ByteArray) {
        require(dek.size == AesGcmCipher.KEY_BYTES)
        withContext(Dispatchers.IO) {
            databaseProvider.open(dek)
        }
        keyStore.install(dek)
        backgroundedAt = null
        autoLockJob?.cancel()
        autoLockJob = null
        _state.value = LockState.Unlocked
    }

    private fun lockInternal() {
        autoLockJob?.cancel()
        autoLockJob = null
        externalFlowTimeoutJob?.cancel()
        externalFlowTimeoutJob = null
        externalFlowDepth = 0
        backgroundedAt = null
        runCatching { databaseProvider.close() }
        keyStore.clear()
    }

    private fun deleteDatabaseFiles() {
        val database = context.getDatabasePath(CairnDatabase.NAME)
        listOf(
            database,
            File("${database.path}-wal"),
            File("${database.path}-shm"),
            File("${database.path}-journal"),
        ).forEach { file ->
            if (file.exists()) file.delete()
        }
    }

    private companion object {
        const val EXTERNAL_FLOW_TIMEOUT_MS = 120_000L
    }
}
